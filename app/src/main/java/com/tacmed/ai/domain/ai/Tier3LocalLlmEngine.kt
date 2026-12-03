package com.tacmed.ai.domain.ai

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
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
                conversationHistory = conversationHistory,
                modelFileName = modelFile.name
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

    /**
     * Asynchronously pre-warms the on-device MediaPipe LLM on [Dispatchers.IO] during app startup
     * (Splash Screen / Application init) so the model is already loaded in RAM before the first query.
     */
    fun prewarmAsync(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            val modelFile = findValidModelFile(activeModelPath)
            if (modelFile == null) {
                logDebug("Pre-warm skipped: no local .task/.bin model file found.")
                return@launch
            }
            val startMs = System.currentTimeMillis()
            logDebug("Pre-warming local LLM on CPU: ${modelFile.name} (${formatSizeMb(modelFile.length())})")
            runCatching {
                getOrCreateInference(modelFile)
            }.onSuccess {
                val elapsedMs = System.currentTimeMillis() - startMs
                logDebug("Pre-warm finished (${modelFile.name}) in ${elapsedMs} ms.")
            }.onFailure { error ->
                logDebug("Pre-warm failed (${modelFile.name}): ${error.localizedMessage}")
            }
        }
    }

    fun releaseModel() {
        synchronized(modelLock) {
            runCatching { llmInference?.close() }
            llmInference = null
            activeModelPath = null
        }
    }

    private fun streamFromMediaPipe(modelFile: File, promptUk: String): Flow<String> = callbackFlow {
        var session: LlmInferenceSession? = null
        val accumulated = StringBuilder()
        var stoppedByGuard = false
        var pendingBackslash = false

        try {
            val engine = getOrCreateInference(modelFile)
            val sessionOptions = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(0.4f)
                .setTopK(40)
                .setTopP(0.9f)
                .build()
            session = LlmInferenceSession.createFromOptions(engine, sessionOptions)
            val templateLabel = if (isQwenModelName(modelFile.name)) "Qwen ChatML" else "Plain/Gemma"
            logDebug("Sending $templateLabel prompt (${promptUk.length} chars) to ${modelFile.name}:\n$promptUk")
            session.addQueryChunk(promptUk)

            session.generateResponseAsync { partialResult, done ->
                if (!stoppedByGuard && !partialResult.isNullOrEmpty()) {
                    var rawPiece = if (pendingBackslash) {
                        pendingBackslash = false
                        "\\$partialResult"
                    } else {
                        partialResult
                    }

                    // Hold a trailing '\' until the next chunk so split "\\n" sequences decode cleanly
                    if (!done && rawPiece.endsWith("\\") && !rawPiece.endsWith("\\\\")) {
                        pendingBackslash = true
                        rawPiece = rawPiece.dropLast(1)
                    }

                    val hitStopToken = rawPiece.contains("<|im_end|>") || rawPiece.contains("<|endoftext|>")
                    val cleanedChunk = cleanModelOutputChunk(rawPiece)
                    if (cleanedChunk.isNotEmpty()) {
                        val candidateText = accumulated.toString() + cleanedChunk
                        if (detectRepetitionLoop(candidateText)) {
                            stoppedByGuard = true
                            logDebug(
                                "Repetition loop detected (3+ word sequence x5). " +
                                    "Preserving valid text (${accumulated.length} chars): $accumulated"
                            )
                            close()
                            return@generateResponseAsync
                        }
                        accumulated.append(cleanedChunk)
                        trySend(cleanedChunk)
                    }
                    if (hitStopToken) {
                        stoppedByGuard = true
                        logDebug("Stop token received (${accumulated.length} chars): $accumulated")
                        close()
                        return@generateResponseAsync
                    }
                }
                if (done) {
                    if (pendingBackslash && !stoppedByGuard) {
                        pendingBackslash = false
                        accumulated.append("\\")
                        trySend("\\")
                    }
                    logDebug("Raw LLM output (${accumulated.length} chars): $accumulated")
                    close()
                }
            }
        } catch (e: Exception) {
            logDebug("MediaPipe inference error (${modelFile.name}): ${e.localizedMessage}")
            trySend(
                "Не вдалося запустити локальну модель (${modelFile.name}): ${e.localizedMessage ?: "помилка ініціалізації"}. " +
                    "Опишіть ключові симптоми ще раз або скористайтеся екстреними підказками."
            )
            close()
        }
        awaitClose {
            runCatching { session?.close() }
        }
    }.flowOn(Dispatchers.IO)

    private fun getOrCreateInference(modelFile: File): LlmInference {
        synchronized(modelLock) {
            val existing = llmInference
            if (existing != null && activeModelPath == modelFile.absolutePath) {
                return existing
            }
            runCatching { existing?.close() }
            // LiteRT CPU backend with maxTokens=1024 (counts both Cyrillic prompt + output tokens)
            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile.absolutePath)
                .setMaxTokens(MAX_TOTAL_TOKENS)
                .setMaxTopK(40)
                .setPreferredBackend(LlmInference.Backend.CPU)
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
     * Auto-detects the model family from [modelFileName]:
     * - Qwen (filename contains "qwen", case-insensitive): wraps in official Qwen ChatML
     *   (`<|im_start|>system ... <|im_end|><|im_start|>user ... <|im_end|><|im_start|>assistant`).
     * - Gemma / other `.task` bundles: sends a clean plain-text prompt (since Gemma `.task`
     *   applies its own internal turn template).
     */
    internal fun buildUkrainianSystemPrompt(
        queryUk: String,
        ragContext: List<RagProtocolDocument>,
        profile: MedicalProfileEntity?,
        clinicalState: CasualtyClinicalState,
        conversationHistory: List<ConversationTurn> = emptyList(),
        modelFileName: String = ""
    ): String {
        val systemInstruction = buildString {
            appendLine("Ти — Dr. AI, асистент першої допомоги. Відповідай ТІЛЬКИ українською: коротка оцінка і 3 чіткі кроки дій.")
            appendLine("Пиши звичайним текстом без зірочок Markdown (ніколи не використовуй ** для жирного шрифту).")
            appendLine("Не рекомендуй НПЗЗ (Ібупрофен, Аспірин) при кровотечі.")
            appendLine("Якщо потрібне уточнення, у кінці додай [WIDGET_TITLE]: <питання> і [WIDGET_OPTIONS]: <А> | <Б> | <В> (або [WIDGET_SLIDER]: <назва> | <мін> | <макс> | <од>).")
            append("Коли даних достатньо — не додавай [WIDGET_*].")
        }

        val userPayload = buildString {
            if (profile != null) {
                val details = buildList {
                    if (profile.allergies.isNotBlank()) add("алергії: ${profile.allergies}")
                    if (profile.specialDiagnoses.isNotBlank()) add("діагнози: ${profile.specialDiagnoses}")
                }
                if (details.isNotEmpty()) {
                    appendLine("Профіль: ${details.joinToString("; ")}.")
                }
            }

            if (clinicalState.hasMassiveHemorrhage == true || clinicalState.hasPenetratingTorsoTrauma == true) {
                appendLine("Стан: кровотеча=${formatTriStateUk(clinicalState.hasMassiveHemorrhage)}, травма тулуба=${formatTriStateUk(clinicalState.hasPenetratingTorsoTrauma)}.")
            }

            // Compact top RAG hint so input tokens leave generous room for streaming inside maxTokens=1024
            ragContext.firstOrNull()?.let { doc ->
                appendLine("Довідка: ${doc.titleUk} — ${doc.summaryUk.take(MAX_RAG_SNIPPET_CHARS)}")
            }

            val recentHistory = conversationHistory.takeLast(MAX_HISTORY_TURNS)
            if (recentHistory.isNotEmpty()) {
                appendLine("Діалог:")
                recentHistory.forEach { turn ->
                    val speaker = if (turn.isUser) "Пацієнт" else "Dr. AI"
                    appendLine("$speaker: ${turn.textUk.take(MAX_TURN_CHARS)}")
                }
            }

            append("Запит: ").append(queryUk.trim())
        }

        return if (isQwenModelName(modelFileName)) {
            buildString {
                appendLine("<|im_start|>system")
                appendLine(systemInstruction)
                appendLine("<|im_end|>")
                appendLine("<|im_start|>user")
                appendLine(userPayload)
                appendLine("<|im_end|>")
                append("<|im_start|>assistant\n")
            }
        } else {
            buildString {
                appendLine(systemInstruction)
                append(userPayload)
            }
        }
    }

    internal fun isQwenModelName(fileName: String): Boolean =
        fileName.contains("qwen", ignoreCase = true)

    /**
     * Cleans raw MediaPipe/BPE output artifacts before displaying in UI:
     * - Strips special control tags (`<|im_end|>`, `<|endoftext|>`, `<|im_start|>`, `<end_of_turn>`)
     * - Converts literal `"\\n"` sequences and BPE newline marker `"Ċ"` to actual newlines `"\n"`
     * - Replaces stray BPE space marker `"Ġ"` with `" "`
     * - Strips Unicode replacement glyphs (``), C1 controls, and broken UTF-8/BPE mojibake sequences
     */
    internal fun cleanModelOutputChunk(rawChunk: String): String {
        if (rawChunk.isEmpty()) return ""
        return rawChunk
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .replace("<|im_start|>", "")
            .replace("<end_of_turn>", "")
            .replace("\\n", "\n")
            .replace("Ġ", " ")
            .replace("Ċ", "\n")
            .replace("\uFFFD", "")
            .replace(MOJIBAKE_SEQUENCE_REGEX, "")
            .replace(STRAY_BPE_ARTIFACT_REGEX, "")
    }

    /**
     * Conservative repetition guard: triggers ONLY when the exact same 3+ word sequence
     * repeats 5 or more consecutive times, preserving all valid text emitted before the loop.
     */
    internal fun detectRepetitionLoop(text: String): Boolean {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < MIN_REPEAT_NGRAM_WORDS * MIN_CONSECUTIVE_REPEATS) return false
        for (ngramSize in MIN_REPEAT_NGRAM_WORDS..MAX_REPEAT_NGRAM_WORDS) {
            val window = ngramSize * MIN_CONSECUTIVE_REPEATS
            if (words.size < window) continue
            val start = words.size - window
            val pattern = words.subList(start, start + ngramSize).map { it.lowercase() }
            var repeated = true
            for (rep in 1 until MIN_CONSECUTIVE_REPEATS) {
                val offset = start + rep * ngramSize
                for (i in 0 until ngramSize) {
                    if (words[offset + i].lowercase() != pattern[i]) {
                        repeated = false
                        break
                    }
                }
                if (!repeated) break
            }
            if (repeated) return true
        }
        return false
    }

    private fun logDebug(message: String) {
        runCatching { Log.d(LOG_TAG, message) }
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
        private const val LOG_TAG = "DrAI_LLM"
        private const val MAX_TOTAL_TOKENS = 1024
        private const val MAX_RAG_SNIPPET_CHARS = 100
        private const val MAX_HISTORY_TURNS = 2
        private const val MAX_TURN_CHARS = 90
        private const val MIN_REPEAT_NGRAM_WORDS = 3
        private const val MAX_REPEAT_NGRAM_WORDS = 5
        private const val MIN_CONSECUTIVE_REPEATS = 5
        private val SUPPORTED_EXTENSIONS = listOf(".task", ".bin", ".litertlm")
        // Matches broken UTF-8 decoded as Latin-1/Windows-1252 mojibake sequences (e.g. "Ð°", "Ñ‚", "â€")
        private val MOJIBAKE_SEQUENCE_REGEX = Regex("[ÐÑÂÃÄÅÆÇÈÉÊËÌÍÎÏâ][\u0080-\u00BF\u0100-\u024F€‚ƒ„…†‡ˆ‰Š‹ŒŽ‘’“”•–—˜™š›œžŸ¡-¿]+")
        // Matches C1 control characters and GPT-2 byte-level BPE Latin-Extended artifacts (outside Ukrainian Cyrillic)
        private val STRAY_BPE_ARTIFACT_REGEX = Regex("[\u0080-\u009F\u0100-\u017F]")
    }
}
