package com.tacmed.ai.domain.ai

import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Ranked protocol candidate produced by the offline Tier 2 Vector Similarity Classifier.
 */
data class Tier2ProtocolCandidate(
    val document: RagProtocolDocument,
    val similarityScore: Double
)

/**
 * Classification result returned by Tier 2 with top ranked candidates and measured latency.
 */
data class Tier2ClassificationResult(
    val bestMatch: Tier2ProtocolCandidate?,
    val topCandidates: List<Tier2ProtocolCandidate>,
    val isConfidentMatch: Boolean,
    val threshold: Double,
    val latencyMs: Double
)

/**
 * Tier 2 Local Vector Similarity Classifier (100% offline, zero external ML binaries).
 *
 * Combines Ukrainian word tokens, 5-char morphological stems, and character 3-grams/4-grams
 * weighted with TF-IDF and L2-normalized for exact cosine similarity.
 * Dual-field scoring (Title+Keywords vs Full Document) provides strong recall across
 * Ukrainian inflections (e.g., "опік" / "опіки" / "обпікся", "перелом" / "зламана нога").
 */
class Tier2VectorClassifier(
    private val documents: List<RagProtocolDocument>,
    private val matchThreshold: Double = DEFAULT_MATCH_THRESHOLD
) {
    private val idfWeights: Map<String, Double>
    private val headerVectors: List<Map<String, Double>>
    private val bodyVectors: List<Map<String, Double>>

    init {
        val headerFeaturesPerDoc = documents.map { doc ->
            extractFeatures(
                text = buildString {
                    append(doc.titleUk).append(' ')
                    append(doc.keywordsUk.joinToString(" "))
                }
            )
        }
        val bodyFeaturesPerDoc = documents.map { doc ->
            extractFeatures(
                text = buildString {
                    append(doc.titleUk).append(' ')
                    append(doc.keywordsUk.joinToString(" ")).append(' ')
                    append(doc.summaryUk).append(' ')
                    append(doc.stepsUk.joinToString(" ")).append(' ')
                    append(doc.contraindicationsUk)
                }
            )
        }

        val docCount = documents.size.coerceAtLeast(1)
        val documentFrequency = mutableMapOf<String, Int>()
        bodyFeaturesPerDoc.forEach { featureMap ->
            featureMap.keys.forEach { feature ->
                documentFrequency[feature] = (documentFrequency[feature] ?: 0) + 1
            }
        }

        idfWeights = documentFrequency.mapValues { (_, df) ->
            ln((docCount + 1.0) / (df + 1.0)) + 1.0
        }

        headerVectors = headerFeaturesPerDoc.map { toNormalizedTfIdf(it) }
        bodyVectors = bodyFeaturesPerDoc.map { toNormalizedTfIdf(it) }
    }

    /**
     * Classifies a Ukrainian query against the local TCCC RAG vector index.
     */
    fun classify(queryUk: String, topK: Int = 3): Tier2ClassificationResult {
        val startNs = System.nanoTime()
        if (documents.isEmpty() || queryUk.isBlank()) {
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            return Tier2ClassificationResult(
                bestMatch = null,
                topCandidates = emptyList(),
                isConfidentMatch = false,
                threshold = matchThreshold,
                latencyMs = elapsedMs
            )
        }

        val queryVector = toNormalizedTfIdf(extractFeatures(queryUk))
        if (queryVector.isEmpty()) {
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            return Tier2ClassificationResult(
                bestMatch = null,
                topCandidates = emptyList(),
                isConfidentMatch = false,
                threshold = matchThreshold,
                latencyMs = elapsedMs
            )
        }

        val ranked = documents.indices.map { idx ->
            val headerScore = cosineSimilarity(queryVector, headerVectors[idx])
            val bodyScore = cosineSimilarity(queryVector, bodyVectors[idx])
            // Preserve crisp title/keyword alignment while letting full-body context boost recall
            val combinedScore = maxOf(headerScore, 0.75 * headerScore + 0.25 * bodyScore).coerceIn(0.0, 1.0)
            Tier2ProtocolCandidate(
                document = documents[idx],
                similarityScore = combinedScore
            )
        }.sortedByDescending { it.similarityScore }

        val topCandidates = ranked.take(topK.coerceAtLeast(1))
        val best = topCandidates.firstOrNull()
        val confident = best != null && best.similarityScore >= matchThreshold
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        return Tier2ClassificationResult(
            bestMatch = best,
            topCandidates = topCandidates,
            isConfidentMatch = confident,
            threshold = matchThreshold,
            latencyMs = elapsedMs
        )
    }

    /**
     * Returns the total number of indexed Ukrainian RAG protocols.
     */
    fun indexedProtocolCount(): Int = documents.size

    private fun extractFeatures(text: String): Map<String, Double> {
        val counts = mutableMapOf<String, Double>()
        val normalized = text.lowercase()
        val tokens = TOKEN_REGEX.findAll(normalized)
            .map { it.value }
            .filter { it.length >= 2 && it !in UKRAINIAN_STOP_WORDS }
            .toList()

        for (token in tokens) {
            // Exact word token (highest signal)
            val wordKey = "w:$token"
            counts[wordKey] = (counts[wordKey] ?: 0.0) + 2.5

            // Ukrainian morphological prefix stem (handles case/plural inflections cleanly)
            if (token.length >= 5) {
                val stem5 = "s5:${token.substring(0, 5)}"
                counts[stem5] = (counts[stem5] ?: 0.0) + 1.8
            }
            if (token.length >= 4) {
                val stem4 = "s4:${token.substring(0, 4)}"
                counts[stem4] = (counts[stem4] ?: 0.0) + 1.2
            }

            // Character 3-grams and 4-grams for typo tolerance & Slavic inflection robustness
            val padded = "_${token}_"
            if (padded.length >= 3) {
                for (i in 0..padded.length - 3) {
                    val g3 = "g3:${padded.substring(i, i + 3)}"
                    counts[g3] = (counts[g3] ?: 0.0) + 0.45
                }
            }
            if (padded.length >= 4) {
                for (i in 0..padded.length - 4) {
                    val g4 = "g4:${padded.substring(i, i + 4)}"
                    counts[g4] = (counts[g4] ?: 0.0) + 0.65
                }
            }
        }
        return counts
    }

    private fun toNormalizedTfIdf(rawCounts: Map<String, Double>): Map<String, Double> {
        if (rawCounts.isEmpty()) return emptyMap()
        val weighted = HashMap<String, Double>(rawCounts.size)
        var normSq = 0.0
        for ((feature, tf) in rawCounts) {
            val idf = idfWeights[feature] ?: 1.0
            val w = (1.0 + ln(tf)) * idf
            weighted[feature] = w
            normSq += w * w
        }
        val norm = sqrt(normSq)
        if (norm == 0.0) return emptyMap()
        return weighted.mapValues { (_, value) -> value / norm }
    }

    private fun cosineSimilarity(v1: Map<String, Double>, v2: Map<String, Double>): Double {
        val (smaller, larger) = if (v1.size <= v2.size) v1 to v2 else v2 to v1
        var dot = 0.0
        for ((key, value) in smaller) {
            val other = larger[key]
            if (other != null) {
                dot += value * other
            }
        }
        return dot
    }

    companion object {
        const val DEFAULT_MATCH_THRESHOLD: Double = 0.22

        private val TOKEN_REGEX = Regex("[\\p{L}\\p{Nd}]+")

        private val UKRAINIAN_STOP_WORDS = setOf(
            "і", "й", "та", "або", "чи", "що", "як", "це", "на", "у", "в", "з", "зі", "із",
            "до", "від", "для", "про", "при", "по", "за", "під", "над", "не", "ні", "так",
            "але", "щоб", "якщо", "коли", "де", "хто", "його", "її", "їх", "він", "вона", "вони",
            "є", "було", "буде", "можна", "треба", "робити", "мене", "мені", "дуже", "потрібно",
            "який", "яка", "яке", "які", "правильно", "зробити", "дати", "допомогти", "поранений",
            "пацієнта", "людини", "людина", "сильно", "почалася", "почалась", "почався", "вже"
        )
    }
}
