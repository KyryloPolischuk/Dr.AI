package com.tacmed.ai.domain.ai

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File

/**
 * Indicates whether Tier 3 inference executes on a real on-device MediaPipe GenAI model
 * or via the symptom-agnostic local RAG fallback when no .task/.bin weight file is installed.
 */
enum class InferenceBackendMode {
    MEDIAPIPE_ON_DEVICE_LLM,
    GROUNDED_LOCAL_RAG_FALLBACK
}

/**
 * Status snapshot for local model diagnostics.
 */
data class LocalLlmStatus(
    val backendMode: InferenceBackendMode,
    val activeModelPath: String?,
    val activeModelName: String?,
    val statusDescriptionUk: String
)

/**
 * Abstraction for Tier 3 token-streaming local inference (enables deterministic JVM unit testing).
 */
interface LocalLlmRuntime {
    fun currentBackendMode(): InferenceBackendMode
    fun streamResponse(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        clinicalState: CasualtyClinicalState,
        conversationHistory: List<ConversationTurn> = emptyList()
    ): Flow<String>
}

/**
 * Tier 3 On-Device Quantized LLM Engine backed by MediaPipe GenAI ([LlmInference]).
 *
 * 100% OFFLINE:
 * - Automatically scans `context.getExternalFilesDir("models")`
 *   (`/sdcard/Android/data/com.tacmed.ai/files/models/`) and `context.filesDir/models/`
 *   on initialization for any `.task`, `.bin`, or `.litertlm` MediaPipe weight file.
 * - Feeds the model: (a) strict Ukrainian clinical prompt + universal `[WIDGET_*]` tag rules,
 *   (b) active patient context ("Інша особа" vs "Мій профіль"), (c) recent conversation turns,
 *   and (d) top-2 retrieved RAG chunks from `tccc_knowledge_uk.json`.
 * - Contains ZERO hardcoded symptom-specific branches and ZERO hardcoded clarifying widgets.
 */
class Tier3LocalLlmEngine(
    private val context: Context,
    @Suppress("UNUSED_PARAMETER") private val gatekeeper: MedicationSafetyGatekeeper,
    private val fallbackTokenDelayMs: Long = 16L
) : LocalLlmRuntime {

    @Volatile
    private var activeModelPath: String? = null

    @Volatile
    private var llmInference: LlmInference? = null

    private val modelLock = Any()

    init {
        // Ensure app external/internal models directories exist and auto-detect any sideloaded model
        ensureModelsDirectories()
        resolveAndInspectModel(null)
    }

    /**
     * Scans explicit path, external app files dir (`getExternalFilesDir("models")`),
     * and internal app files dir (`filesDir/models/`) for a MediaPipe LLM weight file.
     */
    fun resolveAndInspectModel(customModelPath: String? = null): LocalLlmStatus {
        val candidate = findValidModelFile(customModelPath)
        return if (candidate != null) {
            activeModelPath = candidate.absolutePath
            LocalLlmStatus(
                backendMode = InferenceBackendMode.MEDIAPIPE_ON_DEVICE_LLM,
                activeModelPath = candidate.absolutePath,
                activeModelName = candidate.name,
                statusDescriptionUk = "Активна локальна модель MediaPipe LLM: ${candidate.name} (${formatSizeMb(candidate.length())})"
            )
        } else {
            releaseModel()
            LocalLlmStatus(
                backendMode = InferenceBackendMode.GROUNDED_LOCAL_RAG_FALLBACK,
                activeModelPath = null,
                activeModelName = null,
                statusDescriptionUk = "Локальні ваги моделі (.task / .bin) не знайдено — працює локальний RAG-режим (100% офлайн)."
            )
        }
    }

    override fun currentBackendMode(): InferenceBackendMode {
        val found = findValidModelFile(activeModelPath)
        if (found != null) {
            activeModelPath = found.absolutePath
            return InferenceBackendMode.MEDIAPIPE_ON_DEVICE_LLM
        }
        return InferenceBackendMode.GROUNDED_LOCAL_RAG_FALLBACK
    }

    override fun streamResponse(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        clinicalState: CasualtyClinicalState,
        conversationHistory: List<ConversationTurn>
    ): Flow<String> {
        val modelFile = findValidModelFile(activeModelPath)
        if (modelFile != null) {
            val promptUk = buildUkrainianSystemPrompt(
                queryUk = queryUk,
                ragContext = ragContext,
                profile = profile,
                clinicalState = clinicalState,
                conversationHistory = conversationHistory
            )
            return streamFromMediaPipe(modelFile, promptUk)
        }
        return streamGroundedLocalRagFallback(
            queryUk = queryUk,
            ragContext = ragContext,
            profile = profile,
            conversationHistory = conversationHistory
        )
    }

    fun releaseModel() {
        synchronized(modelLock) {
            runCatching { llmInference?.close() }
            llmInference = null
            activeModelPath = null
        }
    }

    private fun streamFromMediaPipe(modelFile: File, promptUk: String): Flow<String> = callbackFlow {
        try {
            val engine = getOrCreateInference(modelFile)
            engine.generateResponseAsync(promptUk) { partialResult, done ->
                if (!partialResult.isNullOrEmpty()) {
                    trySend(partialResult)
                }
                if (done) {
                    close()
                }
            }
        } catch (e: Exception) {
            trySend(
                "Не вдалося запустити локальну модель (${modelFile.name}): ${e.localizedMessage ?: "помилка ініціалізації"}. " +
                    "Опишіть ключові симптоми ще раз або скористайтеся екстреними підказками."
            )
            close()
        }
        awaitClose { /* MediaPipe native callback terminates on done=true */ }
    }.flowOn(Dispatchers.IO)

    private fun getOrCreateInference(modelFile: File): LlmInference {
        synchronized(modelLock) {
            val existing = llmInference
            if (existing != null && activeModelPath == modelFile.absolutePath) {
                return existing
            }
            runCatching { existing?.close() }
            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile.absolutePath)
                .setMaxTokens(1024)
                .setMaxTopK(32)
                .build()
            val created = LlmInference.createFromOptions(context.applicationContext, options)
            llmInference = created
            activeModelPath = modelFile.absolutePath
            return created
        }
    }

    private fun streamGroundedLocalRagFallback(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        conversationHistory: List<ConversationTurn>
    ): Flow<String> = flow {
        val composedUk = composeGroundedUkrainianResponse(
            queryUk = queryUk,
            ragContext = ragContext,
            profile = profile,
            conversationHistory = conversationHistory
        )
        val tokens = composedUk.split(Regex("(?<=\\s)"))
        for (token in tokens) {
            emit(token)
            if (fallbackTokenDelayMs > 0L) {
                delay(fallbackTokenDelayMs)
            }
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Symptom-agnostic local fallback used ONLY when no MediaPipe .task/.bin model file is installed.
     * Contains ZERO hardcoded symptom-specific branches and ZERO hardcoded clarifying widgets.
     */
    internal fun composeGroundedUkrainianResponse(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        conversationHistory: List<ConversationTurn>
    ): String {
        return buildString {
            val primary = ragContext.firstOrNull()
            if (primary != null) {
                append(primary.summaryUk)
                append("\n\nЩо робити зараз:\n")
                primary.stepsUk.forEach { step ->
                    append(step).append("\n")
                }
                if (primary.contraindicationsUk.isNotBlank()) {
                    append("\nВажливо: ").append(primary.contraindicationsUk)
                }
            } else {
                if (conversationHistory.isNotEmpty()) {
                    append("Зафіксовано ваше уточнення («").append(queryUk.trim()).append("»).\n\n")
                } else {
                    append("Щоб підібрати точний протокол першої допомоги, опишіть симптоми детальніше (що саме турбує, як давно почалося, чи є травма, кровотеча, гарячка або задишка).\n\n")
                }
                append("Базові кроки безпеки:\n")
                append("1. Переконайтеся, що людина у свідомості, дихає рівно та перебуває в безпечному місці.\n")
                append("2. При раптовому погіршенні, задишці, сильному болю, кровотечі або втраті свідомості негайно зателефонуйте 103.")
            }

            if (profile != null && (profile.allergies.isNotBlank() || profile.specialDiagnoses.isNotBlank())) {
                val contextParts = buildList {
                    if (profile.allergies.isNotBlank()) add("алергії: ${profile.allergies}")
                    if (profile.specialDiagnoses.isNotBlank()) add("діагнози: ${profile.specialDiagnoses}")
                }
                append("\n\nВрахуйте дані вашого профілю (${contextParts.joinToString("; ")}).")
            }
        }.trim()
    }

    /**
     * Builds the universal Ukrainian clinical prompt fed to the on-device MediaPipe LLM:
     * (a) Strict Ukrainian medical persona + universal [WIDGET_*] structured tag instructions,
     * (b) Active patient context ("Інша особа" vs "Мій профіль"),
     * (c) Recent multi-turn conversation history (last 6 turns),
     * (d) Top-2 retrieved Ukrainian RAG chunks from tccc_knowledge_uk.json.
     */
    internal fun buildUkrainianSystemPrompt(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        clinicalState: CasualtyClinicalState,
        conversationHistory: List<ConversationTurn> = emptyList()
    ): String = buildString {
        appendLine("Ти — Dr. AI, спокійний і точний офлайн-асистент тактичної та невідкладної медицини.")
        appendLine("СУВОРІ ПРАВИЛА ВІДПОВІДІ:")
        appendLine("1. Відповідай ВИКЛЮЧНО природною українською мовою: коротка оцінка стану → чіткі пронумеровані кроки дій.")
        appendLine("2. Не пиши технічних заголовків, не згадуй RAG, рівні диспетчера чи назву моделі.")
        appendLine("3. НІКОЛИ не рекомендуй НПЗЗ (Ібупрофен, Аспірин, Кеторолак) при кровотечі або підозрі на неї.")
        appendLine("4. Пероральні ліки CWMP/IFAK (Парацетамол, Мелоксикам) допустимі ЛИШЕ якщо людина у свідомості та без проникаючого поранення тулуба.")
        appendLine("5. Не нав'язуй бойовий протокол M.A.R.C.H. для звичайних нетравматичних скарг, якщо немає травми, кровотечі, шоку чи втрати свідомості.")
        appendLine()
        appendLine("ПРАВИЛО ІНТЕРАКТИВНИХ ВІДЖЕТІВ УТОЧНЕННЯ:")
        appendLine("Якщо для точного плану дій потрібно уточнити інформацію щодо конкретної скарги користувача, додай у САМОМУ КІНЦІ відповіді ОДИН із двох блоків:")
        appendLine("• Для вибору з 3–4 клінічно релевантних варіантів:")
        appendLine("[WIDGET_TITLE]: <коротке уточнювальне питання українською>")
        appendLine("[WIDGET_OPTIONS]: <Варіант 1> | <Варіант 2> | <Варіант 3> | <Варіант 4>")
        appendLine("• Або для числової шкали (наприклад, температура чи сила болю):")
        appendLine("[WIDGET_SLIDER]: <назва шкали українською> | <мін> | <макс> | <одиниця>")
        appendLine("Коли інформації вже достатньо для чіткого покрокового плану першої допомоги — НЕ додавай жодних тегів [WIDGET_*].")
        appendLine()

        // (b) Active Patient Context ("Інша особа" vs "Мій профіль")
        if (profile != null) {
            appendLine("Контекст пацієнта: МІЙ ПРОФІЛЬ (${profile.fullName}, ${profile.age} р.).")
            if (profile.allergies.isNotBlank()) {
                appendLine("- Алергії: ${profile.allergies}")
            }
            if (profile.specialDiagnoses.isNotBlank()) {
                appendLine("- Особливі діагнози: ${profile.specialDiagnoses}")
            }
            appendLine("Згадуй дані профілю лише тоді, коли це клінічно важливо для поточного звернення.")
        } else {
            appendLine("Контекст пацієнта: ІНША ОСОБА (не використовуй особисті дані власника телефона).")
        }

        if (clinicalState.hasMassiveHemorrhage == true ||
            clinicalState.hasPenetratingTorsoTrauma == true ||
            clinicalState.isConscious == false
        ) {
            appendLine("Активні критичні прапорці: кровотеча=${formatTriStateUk(clinicalState.hasMassiveHemorrhage)}, свідомість=${formatTriStateUk(clinicalState.isConscious)}, проникаюча травма тулуба=${formatTriStateUk(clinicalState.hasPenetratingTorsoTrauma)}.")
        }

        // (d) Top-2 retrieved Ukrainian RAG chunks
        if (ragContext.isNotEmpty()) {
            appendLine()
            appendLine("Релевантні протоколи з локальної бази знань:")
            ragContext.take(2).forEach { doc ->
                appendLine("• ${doc.titleUk}: ${doc.summaryUk} Кроки: ${doc.stepsUk.joinToString(" ")} Важливо: ${doc.contraindicationsUk}")
            }
        }

        // (c) Recent Conversation History (last 6 turns)
        val recentHistory = conversationHistory.takeLast(MAX_HISTORY_TURNS)
        if (recentHistory.isNotEmpty()) {
            appendLine()
            appendLine("Попередній діалог:")
            recentHistory.forEach { turn ->
                val speaker = if (turn.isUser) "Користувач" else "Dr. AI"
                appendLine("$speaker: ${turn.textUk.take(MAX_TURN_CHARS)}")
            }
        }

        appendLine()
        appendLine("Поточне повідомлення користувача: $queryUk")
        append("Відповідь Dr. AI українською:")
    }

    private fun ensureModelsDirectories() {
        runCatching { context.getExternalFilesDir(MODELS_DIR_NAME)?.mkdirs() }
        runCatching { File(context.filesDir, MODELS_DIR_NAME).mkdirs() }
    }

    private fun findValidModelFile(customPath: String?): File? {
        if (!customPath.isNullOrBlank()) {
            val explicitFile = File(customPath)
            if (isValidWeightFile(explicitFile)) return explicitFile
        }

        val searchDirs = listOfNotNull(
            runCatching { context.getExternalFilesDir(MODELS_DIR_NAME) }.getOrNull(),
            File(context.filesDir, MODELS_DIR_NAME)
        )

        for (dir in searchDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val match = dir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.firstOrNull { isValidWeightFile(it) }
            if (match != null) return match
        }
        return null
    }

    private fun isValidWeightFile(file: File): Boolean {
        return file.exists() &&
            file.isFile &&
            file.length() > 1024L &&
            SUPPORTED_EXTENSIONS.any { ext -> file.name.endsWith(ext, ignoreCase = true) }
    }

    private fun formatTriStateUk(value: Boolean?): String = when (value) {
        true -> "Так"
        false -> "Ні"
        null -> "Не оцінено"
    }

    private fun formatSizeMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return "%.1f МБ".format(mb)
    }

    companion object {
        const val MODELS_DIR_NAME = "models"
        private const val MAX_HISTORY_TURNS = 6
        private const val MAX_TURN_CHARS = 380
        private val SUPPORTED_EXTENSIONS = listOf(".task", ".bin", ".litertlm")
    }
}
