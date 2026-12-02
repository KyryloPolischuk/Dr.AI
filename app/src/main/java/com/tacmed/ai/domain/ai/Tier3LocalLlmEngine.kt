package com.tacmed.ai.domain.ai

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.MedicationDecision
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
 * Indicates whether Tier 3 inference executed on a sideloaded MediaPipe GenAI quantized model
 * or via the deterministic Offline Grounded RAG Streamer fallback.
 */
enum class InferenceBackendMode {
    MEDIAPIPE_ON_DEVICE_LLM,
    GROUNDED_LOCAL_RAG_FALLBACK
}

/**
 * Status snapshot exposed to the Settings diagnostics screen.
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
        clinicalState: CasualtyClinicalState
    ): Flow<String>
}

/**
 * Tier 3 On-Device Quantized LLM Engine backed by MediaPipe GenAI ([LlmInference]).
 *
 * 100% OFFLINE:
 * - Loads a local .task / .bin / .litertlm model imported via SAF into app-private storage.
 * - Uses strictly Ukrainian TCCC clinical system prompts grounded in Tier 2 RAG chunks and Room profile.
 * - Automatically falls back to the Offline Grounded RAG Streamer when no model weight file is present,
 *   streaming token-by-token through the exact same [Flow] pipeline so the app works 100% out of the box.
 */
class Tier3LocalLlmEngine(
    private val context: Context,
    private val gatekeeper: MedicationSafetyGatekeeper,
    private val fallbackTokenDelayMs: Long = 18L
) : LocalLlmRuntime {

    @Volatile
    private var activeModelPath: String? = null

    @Volatile
    private var llmInference: LlmInference? = null

    private val modelLock = Any()

    /**
     * Scans app-private models directory or an explicit custom path for a MediaPipe LLM weight file.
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
                statusDescriptionUk = "Ваги моделі (.task / .bin) не імпортовано — активний локальний RAG-синтез із потоковою генерацією (100% офлайн)."
            )
        }
    }

    override fun currentBackendMode(): InferenceBackendMode {
        return if (findValidModelFile(activeModelPath) != null) {
            InferenceBackendMode.MEDIAPIPE_ON_DEVICE_LLM
        } else {
            InferenceBackendMode.GROUNDED_LOCAL_RAG_FALLBACK
        }
    }

    /**
     * Streams Ukrainian clinical guidance token-by-token from MediaPipe [LlmInference] if loaded,
     * or via the Offline Grounded RAG Streamer fallback otherwise.
     */
    override fun streamResponse(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        clinicalState: CasualtyClinicalState
    ): Flow<String> {
        val modelFile = findValidModelFile(activeModelPath)
        if (modelFile != null) {
            val promptUk = buildUkrainianSystemPrompt(queryUk, ragContext, profile, clinicalState)
            return streamFromMediaPipe(modelFile, promptUk)
        }
        return streamGroundedLocalRagFallback(queryUk, ragContext, profile, clinicalState)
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
            // Gracefully emit an offline notice and complete cleanly rather than crashing in the field
            trySend(
                "⚠️ Не вдалося ініціалізувати локальні ваги MediaPipe (${modelFile.name}): ${e.localizedMessage ?: "помилка середовища"}. " +
                    "Використовуйте протоколи M.A.R.C.H. та локальну базу знань."
            )
            close()
        }
        awaitClose { /* MediaPipe callback completes naturally */ }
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
                .setMaxTokens(512)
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
        clinicalState: CasualtyClinicalState
    ): Flow<String> = flow {
        val composedUk = composeGroundedUkrainianResponse(
            queryUk = queryUk,
            ragContext = ragContext,
            profile = profile,
            clinicalState = clinicalState
        )
        // Stream word-by-word to preserve identical UX & Gatekeeper streaming pipeline
        val tokens = composedUk.split(Regex("(?<=\\s)"))
        for (token in tokens) {
            emit(token)
            if (fallbackTokenDelayMs > 0L) {
                delay(fallbackTokenDelayMs)
            }
        }
    }.flowOn(Dispatchers.Default)

    /**
     * Composes a clean, natural Ukrainian clinical response when no MediaPipe weight file is installed.
     * Avoids technical jargon, avoids dumping M.A.R.C.H. on everyday symptoms, and only references
     * personal profile details when clinically relevant.
     */
    internal fun composeGroundedUkrainianResponse(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        clinicalState: CasualtyClinicalState
    ): String {
        return buildString {
            if (ragContext.isNotEmpty()) {
                val primary = ragContext.first()
                append(primary.summaryUk)
                append("\n\nЩо робити зараз:\n")
                primary.stepsUk.take(4).forEach { step ->
                    append(step).append("\n")
                }
                if (primary.contraindicationsUk.isNotBlank()) {
                    append("\nВажливо: ").append(primary.contraindicationsUk)
                }
            } else {
                append("Щоб дати точний і безпечний план дій, уточніть, будь ласка, характер симптомів нижче.\n\n")
                append("Поки що базові кроки:\n")
                append("1. Переконайтеся, що людина перебуває у безпечному місці, у свідомості та дихає рівно.\n")
                append("2. Якщо є раптовий сильний біль, задишка, кровотеча або сплутаність свідомості — негайно зверніться по екстрену допомогу (103).\n")
                append("3. Оберіть найближчий варіант нижче або опишіть симптоми детальніше.")
            }

            val profileHint = buildRelevantProfileHint(queryUk, profile)
            if (profileHint != null) {
                append("\n\n").append(profileHint)
            }
        }.trim()
    }

    private fun buildRelevantProfileHint(
        queryUk: String,
        profile: MedicalProfileEntity?
    ): String? {
        if (profile == null) return null
        val q = queryUk.lowercase()
        val notes = mutableListOf<String>()

        val isMetabolicSymptom = listOf(
            "блювот", "нудот", "слабк", "памороч", "цукор", "діабет", "інсулін", "піт", "тремт", "температур", "зомл"
        ).any { q.contains(it) }
        if (isMetabolicSymptom && profile.specialDiagnoses.contains("діабет", ignoreCase = true)) {
            notes += "З огляду на ваш діагноз (${profile.specialDiagnoses}), перевірте рівень глюкози крові."
        }

        val isMedicationOrAllergyQuery = listOf(
            "лік", "таблет", "знебол", "антибіот", "препарат", "алергі", "висип", "набряк", "температур"
        ).any { q.contains(it) }
        if (isMedicationOrAllergyQuery && profile.allergies.isNotBlank()) {
            notes += "Врахуйте зафіксовані алергії профілю: ${profile.allergies}."
        }

        return notes.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    /**
     * Builds a strictly Ukrainian, TCCC-grounded prompt for the on-device MediaPipe LLM.
     */
    internal fun buildUkrainianSystemPrompt(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        clinicalState: CasualtyClinicalState
    ): String = buildString {
        appendLine("Ти — Dr. AI, офлайн-асистент тактичної медицини (TCCC) та невідкладної допомоги.")
        appendLine("СУВОРІ ПРАВИЛА:")
        appendLine("1. Відповідай ВИКЛЮЧНО українською мовою, стисло та покроково.")
        appendLine("2. Дотримуйся пріоритетів протоколу M.A.R.C.H.")
        appendLine("3. НІКОЛИ не рекомендуй НПЗЗ (Ібупрофен, Аспірин, Кеторолак) при кровотечі або підозрі на неї.")
        appendLine("4. Дозволяй CWMP/IFAK (Парацетамол, Мелоксикам) ЛИШЕ якщо поранений у свідомості та без проникаючого поранення тулуба.")
        appendLine()
        appendLine("Поточний стан пораненого:")
        appendLine("- Етап M.A.R.C.H.: ${clinicalState.currentStage.code} (${clinicalState.currentStage.titleUk})")
        appendLine("- Масивна кровотеча: ${formatTriStateUk(clinicalState.hasMassiveHemorrhage)}")
        appendLine("- Свідомість: ${formatTriStateUk(clinicalState.isConscious)}")
        appendLine("- Проникаюче поранення тулуба: ${formatTriStateUk(clinicalState.hasPenetratingTorsoTrauma)}")
        if (profile != null) {
            appendLine("- Алергії пацієнта: ${profile.allergies.ifBlank { "немає" }}")
            appendLine("- Діагнози пацієнта: ${profile.specialDiagnoses.ifBlank { "немає" }}")
        }
        if (ragContext.isNotEmpty()) {
            appendLine()
            appendLine("Контекст із локальної бази протоколів TCCC:")
            ragContext.take(2).forEach { doc ->
                appendLine("[${doc.titleUk}]: ${doc.summaryUk} Протипоказання: ${doc.contraindicationsUk}")
            }
        }
        appendLine()
        appendLine("Запит користувача: $queryUk")
        append("Відповідь українською:")
    }

    private fun findValidModelFile(customPath: String?): File? {
        if (!customPath.isNullOrBlank()) {
            val file = File(customPath)
            if (file.exists() && file.isFile && file.length() > 1024L) {
                return file
            }
        }
        val modelsDir = File(context.filesDir, MODELS_DIR_NAME)
        if (!modelsDir.exists() || !modelsDir.isDirectory) return null
        return modelsDir.listFiles()
            ?.firstOrNull { file ->
                file.isFile &&
                    file.length() > 1024L &&
                    SUPPORTED_EXTENSIONS.any { ext -> file.name.endsWith(ext, ignoreCase = true) }
            }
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
        private val SUPPORTED_EXTENSIONS = listOf(".task", ".bin", ".litertlm")
    }
}
