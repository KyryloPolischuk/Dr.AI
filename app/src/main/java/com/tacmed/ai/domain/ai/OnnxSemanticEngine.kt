package com.tacmed.ai.domain.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.LongBuffer
import kotlin.math.sqrt

/**
 * Indicates whether semantic classification runs via the on-device quantized ONNX neural network
 * (`multilingual-e5-small` int8) or via the offline TF-IDF fallback when `.onnx` weights are not
 * yet sideloaded on the device.
 */
enum class InferenceBackendMode {
    ONNX_SEMANTIC_NEURAL,
    TFIDF_FALLBACK
}

/**
 * Diagnostic status snapshot for the on-device semantic model.
 */
data class SemanticModelStatus(
    val backendMode: InferenceBackendMode,
    val activeModelPath: String?,
    val activeModelName: String?,
    val statusDescriptionUk: String
)

/**
 * Semantic nearest-neighbor + Out-of-Domain evaluation result for a user query.
 */
data class SemanticMatchResult(
    val bestProtocolId: String?,
    val bestMedicalScore: Float,
    val bestNonMedicalAnchorId: String?,
    val bestNonMedicalScore: Float,
    val isOutOfDomain: Boolean,
    val rankedProtocolScores: List<Pair<String, Float>>,
    val alternativeProtocolIds: List<Pair<String, Float>> = emptyList(),
    val latencyMs: Double,
    val backendMode: InferenceBackendMode
)

/**
 * Runtime abstraction enabling deterministic JVM unit testing of semantic routing & OOD filtering.
 */
interface SemanticSearchRuntime {
    fun currentBackendMode(): InferenceBackendMode
    fun isReady(): Boolean
    suspend fun search(queryUk: String, topK: Int = 3): SemanticMatchResult?
}

@Serializable
data class ProtocolVectorEntry(
    val id: String,
    val vector: List<Float>
)

@Serializable
data class NegativeAnchorEntry(
    val id: String,
    val domain: String = "",
    val textUk: String = "",
    val vector: List<Float>
)

@Serializable
data class ProtocolEmbeddingsIndex(
    val model: String = "",
    val dimension: Int = 384,
    val protocols: List<ProtocolVectorEntry>,
    val negativeAnchors: List<NegativeAnchorEntry>
) {
    fun toProtocolVectors(): List<Pair<String, FloatArray>> =
        protocols.map { it.id to it.vector.toFloatArray() }

    fun toNegativeAnchorVectors(): List<Pair<String, FloatArray>> =
        negativeAnchors.map { it.id to it.vector.toFloatArray() }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun parseJson(rawJson: String): ProtocolEmbeddingsIndex =
            json.decodeFromString<ProtocolEmbeddingsIndex>(rawJson)
    }
}

/**
 * Pure-Kotlin vector math, Mean Pooling, L2 normalization, and strict Out-of-Domain scoring
 * shared between production ONNX inference and JVM unit tests.
 */
object SemanticVectorMath {
    const val EMBEDDING_DIM = 384
    const val DEFAULT_MEDICAL_THRESHOLD: Float = 0.78f
    const val DEFAULT_NEGATIVE_MARGIN: Float = 0.015f
    const val ALTERNATIVE_SCORE_MARGIN: Float = 0.06f
    const val MAX_ALTERNATIVES: Int = 3

    fun dotProduct(a: FloatArray, b: FloatArray): Float {
        val len = minOf(a.size, b.size)
        var sum = 0f
        for (i in 0 until len) {
            sum += a[i] * b[i]
        }
        return sum
    }

    fun l2Normalize(vec: FloatArray): FloatArray {
        var normSq = 0f
        for (v in vec) {
            normSq += v * v
        }
        val norm = sqrt(normSq)
        if (norm <= 1e-12f) return vec.copyOf()
        val normalized = FloatArray(vec.size)
        for (i in vec.indices) {
            normalized[i] = vec[i] / norm
        }
        return normalized
    }

    /**
     * Computes attention-masked Mean Pooling over [hiddenState] `[seqLen, dim]` and returns
     * an L2-normalized `FloatArray(dim)`.
     */
    fun meanPoolAndNormalize(hiddenState: Array<FloatArray>, attentionMask: LongArray): FloatArray {
        if (hiddenState.isEmpty()) return FloatArray(EMBEDDING_DIM)
        val dim = hiddenState[0].size
        val summed = FloatArray(dim)
        var validTokens = 0f

        val seqLen = minOf(hiddenState.size, attentionMask.size)
        for (t in 0 until seqLen) {
            if (attentionMask[t] <= 0L) continue
            validTokens += 1f
            val tokenVec = hiddenState[t]
            val limit = minOf(dim, tokenVec.size)
            for (d in 0 until limit) {
                summed[d] += tokenVec[d]
            }
        }

        val denom = validTokens.coerceAtLeast(1e-9f)
        for (d in 0 until dim) {
            summed[d] /= denom
        }
        return l2Normalize(summed)
    }

    /**
     * Evaluates cosine similarity against all medical protocol vectors and non-medical negative anchors,
     * applying the strict Out-of-Domain filter BEFORE returning any medical recommendation:
     * `isOutOfDomain = (bestMedicalScore < medicalThreshold) || (bestNonMedicalScore >= bestMedicalScore - negativeMargin)`
     */
    fun evaluateQueryVector(
        queryVector: FloatArray,
        protocols: List<Pair<String, FloatArray>>,
        negativeAnchors: List<Pair<String, FloatArray>>,
        medicalThreshold: Float = DEFAULT_MEDICAL_THRESHOLD,
        negativeMargin: Float = DEFAULT_NEGATIVE_MARGIN,
        alternativeMargin: Float = ALTERNATIVE_SCORE_MARGIN,
        maxAlternatives: Int = MAX_ALTERNATIVES,
        topK: Int = 4,
        latencyMs: Double = 0.0
    ): SemanticMatchResult {
        val rankedProtocols = protocols
            .map { (id, vec) -> id to dotProduct(queryVector, vec) }
            .sortedByDescending { it.second }

        val bestProtocol = rankedProtocols.firstOrNull()
        val bestMedicalScore = bestProtocol?.second ?: 0f

        var bestNegId: String? = null
        var bestNegScore = Float.NEGATIVE_INFINITY
        for ((anchorId, vec) in negativeAnchors) {
            val score = dotProduct(queryVector, vec)
            if (score > bestNegScore) {
                bestNegScore = score
                bestNegId = anchorId
            }
        }
        val resolvedNegScore = if (bestNegScore == Float.NEGATIVE_INFINITY) 0f else bestNegScore

        val isOutOfDomain = bestProtocol == null ||
            bestMedicalScore < medicalThreshold ||
            resolvedNegScore >= bestMedicalScore - negativeMargin

        val alternativeProtocolIds = if (!isOutOfDomain && bestProtocol != null) {
            rankedProtocols
                .drop(1)
                .filter { (_, score) ->
                    score >= medicalThreshold && (bestMedicalScore - score) <= alternativeMargin
                }
                .take(maxAlternatives)
        } else {
            emptyList()
        }

        return SemanticMatchResult(
            bestProtocolId = bestProtocol?.first,
            bestMedicalScore = bestMedicalScore,
            bestNonMedicalAnchorId = bestNegId,
            bestNonMedicalScore = resolvedNegScore,
            isOutOfDomain = isOutOfDomain,
            rankedProtocolScores = rankedProtocols.take(topK.coerceAtLeast(1)),
            alternativeProtocolIds = alternativeProtocolIds,
            latencyMs = latencyMs,
            backendMode = InferenceBackendMode.ONNX_SEMANTIC_NEURAL
        )
    }
}

/**
 * Fast, 100% offline On-Device Semantic Neural Network powered by ONNX Runtime (`1.19.2`) and
 * quantized `Xenova/multilingual-e5-small` (`model_quantized.onnx`).
 *
 * Looks for `model_quantized.onnx` (or any `.onnx` weight file) in:
 * 1. Explicit custom SAF path (if imported from Settings)
 * 2. `context.getExternalFilesDir("models")` (`/sdcard/Android/data/com.tacmed.ai/files/models/`)
 * 3. `context.filesDir/models/`
 * 4. Bundled `assets/models/model_quantized.onnx` (copied once into `filesDir/models/` if present)
 *
 * When no `.onnx` file is present on disk yet, returns `null` from [search] so
 * [HybridTriageDispatcher] gracefully falls back to TF-IDF (`Tier2VectorClassifier`) without crashing.
 */
class OnnxSemanticEngine(
    private val context: Context
) : SemanticSearchRuntime {

    @Volatile
    private var activeModelPath: String? = null

    @Volatile
    private var ortEnvironment: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    @Volatile
    private var tokenizer: E5UnigramTokenizer? = null

    @Volatile
    private var protocolVectors: List<Pair<String, FloatArray>> = emptyList()

    @Volatile
    private var negativeAnchorVectors: List<Pair<String, FloatArray>> = emptyList()

    private val modelLock = Any()
    private val assetsLock = Any()

    init {
        ensureModelsDirectories()
        resolveAndInspectModel(null)
    }

    fun resolveAndInspectModel(customModelPath: String? = null): SemanticModelStatus {
        val candidate = findValidModelFile(customModelPath)
        return if (candidate != null) {
            activeModelPath = candidate.absolutePath
            SemanticModelStatus(
                backendMode = InferenceBackendMode.ONNX_SEMANTIC_NEURAL,
                activeModelPath = candidate.absolutePath,
                activeModelName = candidate.name,
                statusDescriptionUk = "Активна нейронна модель ONNX: ${candidate.name} (${formatSizeMb(candidate.length())})"
            )
        } else {
            releaseModel()
            SemanticModelStatus(
                backendMode = InferenceBackendMode.TFIDF_FALLBACK,
                activeModelPath = null,
                activeModelName = null,
                statusDescriptionUk = "Файл model_quantized.onnx не знайдено — працює легкий офлайн TF-IDF пошук."
            )
        }
    }

    override fun currentBackendMode(): InferenceBackendMode {
        val found = findValidModelFile(activeModelPath)
        return if (found != null) {
            activeModelPath = found.absolutePath
            InferenceBackendMode.ONNX_SEMANTIC_NEURAL
        } else {
            InferenceBackendMode.TFIDF_FALLBACK
        }
    }

    override fun isReady(): Boolean =
        ortSession != null && tokenizer != null && protocolVectors.isNotEmpty()

    /**
     * Pre-warms tokenizer, precomputed protocol embeddings, and ONNX Runtime CPU session
     * asynchronously on [Dispatchers.IO] during application startup / splash screen.
     */
    fun prewarmAsync(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            runCatching {
                ensureEmbeddingsAndTokenizerLoaded()
                val modelFile = findValidModelFile(activeModelPath) ?: copyBundledAssetModelIfPresent()
                if (modelFile == null) {
                    logDebug("Pre-warm: no .onnx file installed yet; TF-IDF fallback will remain active.")
                    return@launch
                }
                getOrCreateSession(modelFile)
                val elapsed = System.currentTimeMillis() - startMs
                logDebug("Pre-warmed ONNX semantic engine (${modelFile.name}) in $elapsed ms.")
            }.onFailure { err ->
                logDebug("Pre-warm failed: ${err.localizedMessage}")
            }
        }
    }

    override suspend fun search(queryUk: String, topK: Int): SemanticMatchResult? = withContext(Dispatchers.IO) {
        if (queryUk.isBlank()) return@withContext null

        val modelFile = findValidModelFile(activeModelPath) ?: copyBundledAssetModelIfPresent()
            ?: return@withContext null

        val startNs = System.nanoTime()
        runCatching {
            ensureEmbeddingsAndTokenizerLoaded()
            val tok = tokenizer ?: return@withContext null
            if (protocolVectors.isEmpty()) return@withContext null

            val session = getOrCreateSession(modelFile)
            val env = ortEnvironment ?: OrtEnvironment.getEnvironment()

            val encoded = tok.encodeQuery(queryUk, E5UnigramTokenizer.MAX_SEQ_LENGTH)
            val seqLen = encoded.inputIds.size.toLong()
            val shape = longArrayOf(1L, seqLen)

            val queryVector = OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.inputIds), shape).use { idsTensor ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(encoded.attentionMask), shape).use { maskTensor ->
                    val inputNames = session.inputNames
                    var typeIdsTensor: OnnxTensor? = null
                    try {
                        val feeds = LinkedHashMap<String, OnnxTensor>(3)
                        feeds["input_ids"] = idsTensor
                        feeds["attention_mask"] = maskTensor
                        if (inputNames.contains("token_type_ids")) {
                            val zeros = LongArray(encoded.inputIds.size)
                            typeIdsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(zeros), shape)
                            feeds["token_type_ids"] = typeIdsTensor
                        }

                        session.run(feeds).use { result ->
                            val rawOutput = result[0].value
                            @Suppress("UNCHECKED_CAST")
                            val batchHidden = rawOutput as Array<Array<FloatArray>>
                            SemanticVectorMath.meanPoolAndNormalize(batchHidden[0], encoded.attentionMask)
                        }
                    } finally {
                        typeIdsTensor?.close()
                    }
                }
            }

            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            val match = SemanticVectorMath.evaluateQueryVector(
                queryVector = queryVector,
                protocols = protocolVectors,
                negativeAnchors = negativeAnchorVectors,
                topK = topK,
                latencyMs = elapsedMs
            )
            logDebug(
                "Query='${queryUk.take(40)}' -> med=${"%.4f".format(match.bestMedicalScore)} (${match.bestProtocolId}), " +
                    "neg=${"%.4f".format(match.bestNonMedicalScore)} (${match.bestNonMedicalAnchorId}), " +
                    "OOD=${match.isOutOfDomain} in ${"%.1f".format(elapsedMs)} ms"
            )
            match
        }.onFailure { err ->
            logDebug("ONNX inference error: ${err.localizedMessage}")
        }.getOrNull()
    }

    fun releaseModel() {
        synchronized(modelLock) {
            runCatching { ortSession?.close() }
            ortSession = null
            activeModelPath = null
        }
    }

    private fun ensureEmbeddingsAndTokenizerLoaded() {
        if (tokenizer != null && protocolVectors.isNotEmpty()) return
        synchronized(assetsLock) {
            if (tokenizer == null) {
                tokenizer = E5UnigramTokenizer.fromAssets(context, E5UnigramTokenizer.DEFAULT_ASSET_PATH)
            }
            if (protocolVectors.isEmpty()) {
                val rawEmbeddings = context.assets.open(EMBEDDINGS_ASSET_PATH)
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                val index = ProtocolEmbeddingsIndex.parseJson(rawEmbeddings)
                protocolVectors = index.toProtocolVectors()
                negativeAnchorVectors = index.toNegativeAnchorVectors()
            }
        }
    }

    private fun getOrCreateSession(modelFile: File): OrtSession {
        synchronized(modelLock) {
            val existing = ortSession
            if (existing != null && activeModelPath == modelFile.absolutePath) {
                return existing
            }
            runCatching { existing?.close() }
            val env = ortEnvironment ?: OrtEnvironment.getEnvironment().also { ortEnvironment = it }
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            }
            val session = env.createSession(modelFile.absolutePath, opts)
            ortSession = session
            activeModelPath = modelFile.absolutePath
            return session
        }
    }

    private fun copyBundledAssetModelIfPresent(): File? {
        val assetModels = runCatching { context.assets.list(MODELS_DIR_NAME)?.toList().orEmpty() }
            .getOrDefault(emptyList())
        if (!assetModels.contains(DEFAULT_MODEL_FILENAME)) return null

        val targetDir = File(context.filesDir, MODELS_DIR_NAME).apply { mkdirs() }
        val targetFile = File(targetDir, DEFAULT_MODEL_FILENAME)
        if (!isValidOnnxFile(targetFile)) {
            context.assets.open("$MODELS_DIR_NAME/$DEFAULT_MODEL_FILENAME").use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
        }
        return if (isValidOnnxFile(targetFile)) targetFile else null
    }

    private fun ensureModelsDirectories() {
        runCatching { context.getExternalFilesDir(MODELS_DIR_NAME)?.mkdirs() }
        runCatching { File(context.filesDir, MODELS_DIR_NAME).mkdirs() }
    }

    private fun findValidModelFile(customPath: String?): File? {
        if (!customPath.isNullOrBlank()) {
            val explicitFile = File(customPath)
            if (isValidOnnxFile(explicitFile)) return explicitFile
        }

        val searchDirs = listOfNotNull(
            runCatching { context.getExternalFilesDir(MODELS_DIR_NAME) }.getOrNull(),
            File(context.filesDir, MODELS_DIR_NAME)
        )

        for (dir in searchDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val preferred = File(dir, DEFAULT_MODEL_FILENAME)
            if (isValidOnnxFile(preferred)) return preferred

            val fallback = dir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.firstOrNull { isValidOnnxFile(it) }
            if (fallback != null) return fallback
        }
        return null
    }

    private fun isValidOnnxFile(file: File): Boolean =
        file.exists() &&
            file.isFile &&
            file.length() > 1024L &&
            file.name.endsWith(".onnx", ignoreCase = true)

    private fun formatSizeMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return "%.1f МБ".format(mb)
    }

    private fun logDebug(message: String) {
        runCatching { Log.d(LOG_TAG, message) }
    }

    companion object {
        const val MODELS_DIR_NAME = "models"
        const val DEFAULT_MODEL_FILENAME = "model_quantized.onnx"
        const val EMBEDDINGS_ASSET_PATH = "rag/protocol_embeddings.json"
        private const val LOG_TAG = "DrAI_ONNX"
    }
}
