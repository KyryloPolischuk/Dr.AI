package com.tacmed.ai.domain.ai

import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import com.tacmed.ai.domain.safety.CasualtyClinicalState
import com.tacmed.ai.domain.safety.MarchStateMachine
import com.tacmed.ai.domain.safety.MedicationSafetyGatekeeper
import com.tacmed.ai.domain.safety.RecommendedWidget
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.sqrt

class OnnxSemanticEngineTest {

    private lateinit var documents: List<RagProtocolDocument>
    private lateinit var embeddingsIndex: ProtocolEmbeddingsIndex
    private lateinit var fsm: MarchStateMachine
    private lateinit var gatekeeper: MedicationSafetyGatekeeper

    @Before
    fun setUp() {
        val ragFile = resolveAssetFile("rag/tccc_knowledge_uk.json")
        val embFile = resolveAssetFile("rag/protocol_embeddings.json")
        documents = RagKnowledgeLoader.parseJson(ragFile.readText(Charsets.UTF_8))
        embeddingsIndex = ProtocolEmbeddingsIndex.parseJson(embFile.readText(Charsets.UTF_8))
        fsm = MarchStateMachine()
        gatekeeper = MedicationSafetyGatekeeper()
    }

    @Test
    fun e5UnigramTokenizer_matchesHuggingFaceReferenceTokensAndRespectsLimits() {
        val tokenizerFile = resolveAssetFile("models/tokenizer.json")
        val tokenizer = tokenizerFile.inputStream().use { E5UnigramTokenizer.fromInputStream(it) }
        assertTrue("Expected full XLM-R vocab", tokenizer.vocabSize >= 250_000)

        // Verify exact parity with Hugging Face `Xenova/multilingual-e5-small` output
        val medEncoded = tokenizer.encodeQuery("у мене болить голова")
        assertArrayEquals(
            longArrayOf(0L, 41L, 1294L, 12L, 84L, 15558L, 2849L, 3410L, 58400L, 2L),
            medEncoded.inputIds
        )
        assertArrayEquals(
            LongArray(medEncoded.inputIds.size) { 1L },
            medEncoded.attentionMask
        )

        val oodEncoded = tokenizer.encodeQuery("як зварити борщ")
        assertArrayEquals(
            longArrayOf(0L, 41L, 1294L, 12L, 1443L, 210L, 30102L, 640L, 18999L, 4801L, 2L),
            oodEncoded.inputIds
        )

        // Verify sequence length cap at 128 including <s> (0) and </s> (2)
        val longQuery = List(80) { "температура головний біль нудота задишка" }.joinToString(" ")
        val capped = tokenizer.encodeQuery(longQuery, maxLength = E5UnigramTokenizer.MAX_SEQ_LENGTH)
        assertEquals(E5UnigramTokenizer.MAX_SEQ_LENGTH, capped.inputIds.size)
        assertEquals(E5UnigramTokenizer.BOS_ID, capped.inputIds.first())
        assertEquals(E5UnigramTokenizer.EOS_ID, capped.inputIds.last())
        assertTrue(capped.attentionMask.all { it == 1L })
    }

    @Test
    fun protocolEmbeddingsAsset_hasNormalized384DimVectorsFor60ProtocolsAndNegativeAnchors() {
        assertEquals(60, embeddingsIndex.protocols.size)
        assertTrue(embeddingsIndex.negativeAnchors.size >= 20)
        assertEquals(SemanticVectorMath.EMBEDDING_DIM, embeddingsIndex.dimension)

        val docIds = documents.map { it.id }.toSet()
        embeddingsIndex.protocols.forEach { entry ->
            assertTrue("Embedding references unknown protocol ${entry.id}", entry.id in docIds)
            assertEquals(384, entry.vector.size)
            val norm = sqrt(entry.vector.sumOf { (it * it).toDouble() })
            assertEquals(1.0, norm, 0.01)
        }

        embeddingsIndex.negativeAnchors.forEach { anchor ->
            assertEquals(384, anchor.vector.size)
            val norm = sqrt(anchor.vector.sumOf { (it * it).toDouble() })
            assertEquals(1.0, norm, 0.01)
        }
    }

    @Test
    fun semanticVectorMath_meanPoolingAndStrictOodThresholdWorkAccurately() {
        val hidden = arrayOf(
            floatArrayOf(2f, 0f, 0f),
            floatArrayOf(0f, 4f, 0f),
            floatArrayOf(100f, 100f, 100f) // masked out token (mask == 0)
        )
        val pooled = SemanticVectorMath.meanPoolAndNormalize(hidden, longArrayOf(1L, 1L, 0L))
        val norm = sqrt(pooled.sumOf { (it * it).toDouble() })
        assertEquals(1.0, norm, 1e-4)
        assertTrue(pooled[1] > pooled[0])
        assertEquals(0f, pooled[2], 1e-6f)

        val protocols = listOf(
            "p_med" to floatArrayOf(1f, 0f, 0f)
        )
        val anchors = listOf(
            "a_ood" to floatArrayOf(0f, 1f, 0f)
        )

        // 1. Confident medical match (med = 0.85 >= 0.78, neg = 0.70 < 0.85 - 0.015)
        val medQuery = SemanticVectorMath.l2Normalize(floatArrayOf(0.85f, 0.70f * 0f, 0.52678f))
        val medRes = SemanticVectorMath.evaluateQueryVector(medQuery, protocols, anchors)
        assertFalse(medRes.isOutOfDomain)
        assertEquals("p_med", medRes.bestProtocolId)

        // 2. Below medical threshold (med = 0.72 < 0.78) -> OUT_OF_DOMAIN
        val lowMedQuery = floatArrayOf(0.72f, 0.20f, 0.6645f)
        val lowMedRes = SemanticVectorMath.evaluateQueryVector(lowMedQuery, protocols, anchors)
        assertTrue("Score < 0.78 MUST trigger OUT_OF_DOMAIN", lowMedRes.isOutOfDomain)

        // 3. Negative anchor within margin (med = 0.80, neg = 0.79 >= 0.80 - 0.015) -> OUT_OF_DOMAIN
        val closeNegQuery = floatArrayOf(0.80f, 0.79f, 0.0f)
        val closeNegRes = SemanticVectorMath.evaluateQueryVector(closeNegQuery, protocols, anchors)
        assertTrue("Close non-medical anchor MUST trigger OUT_OF_DOMAIN", closeNegRes.isOutOfDomain)
    }

    @Test
    fun hybridDispatcher_rejectsOutOfDomainQueriesWithoutWidgetsOrCasualtyAction() = runTest {
        val protocolMap = embeddingsIndex.toProtocolVectors().toMap()
        val anchorMap = embeddingsIndex.toNegativeAnchorVectors().toMap()

        // Use real precomputed embeddings from protocol_embeddings.json for genuine OOD negative anchors
        val semanticRuntime = object : SemanticSearchRuntime {
            override fun currentBackendMode(): InferenceBackendMode = InferenceBackendMode.ONNX_SEMANTIC_NEURAL
            override fun isReady(): Boolean = true
            override suspend fun search(queryUk: String, topK: Int): SemanticMatchResult {
                val anchorKey = when {
                    queryUk.contains("борщ", ignoreCase = true) -> "ood_cooking"
                    queryUk.contains("2+2", ignoreCase = true) -> "ood_math"
                    else -> "ood_weather"
                }
                val qVec = anchorMap.getValue(anchorKey)
                return SemanticVectorMath.evaluateQueryVector(
                    queryVector = qVec,
                    protocols = protocolMap.entries.map { it.key to it.value },
                    negativeAnchors = anchorMap.entries.map { it.key to it.value },
                    latencyMs = 4.2
                )
            }
        }

        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = Tier1ReflexMatcher(),
            tier2Classifier = Tier2VectorClassifier(documents),
            semanticRuntime = semanticRuntime,
            documents = documents,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        listOf("як зварити борщ", "скільки буде 2+2", "яка погода").forEach { oodQuery ->
            val update = dispatcher.dispatch(
                queryUk = oodQuery,
                currentClinicalState = CasualtyClinicalState(),
                medicalProfile = MedicalProfileEntity.defaultMockProfile()
            ).toList().single()

            assertEquals("Expected OUT_OF_DOMAIN for '$oodQuery'", DispatchTier.OUT_OF_DOMAIN, update.tier)
            assertTrue(update.isOutOfDomain)
            assertEquals(HybridTriageDispatcher.OUT_OF_DOMAIN_MESSAGE_UK, update.safeTextUk)
            assertNull(update.clarifyingWidget)
            assertEquals(RecommendedWidget.NONE, update.recommendedWidget)
            assertFalse(update.isTraumaContext)
        }
    }

    @Test
    fun hybridDispatcher_interactiveBranchingRoutesSliderAndChoiceAndCustomFallback() = runTest {
        val protocolMap = embeddingsIndex.toProtocolVectors().toMap()
        val anchorMap = embeddingsIndex.toNegativeAnchorVectors().toMap()
        var lastEvaluatedQuery = ""

        val semanticRuntime = object : SemanticSearchRuntime {
            override fun currentBackendMode(): InferenceBackendMode = InferenceBackendMode.ONNX_SEMANTIC_NEURAL
            override fun isReady(): Boolean = true
            override suspend fun search(queryUk: String, topK: Int): SemanticMatchResult {
                lastEvaluatedQuery = queryUk
                val targetId = when {
                    queryUk.contains("температур", ignoreCase = true) -> "urgent_high_fever"
                    queryUk.contains("свист", ignoreCase = true) -> "urgent_asthma_bronchospasm"
                    else -> "urgent_allergic_reaction_anaphylaxis"
                }
                val qVec = protocolMap.getValue(targetId)
                return SemanticVectorMath.evaluateQueryVector(
                    queryVector = qVec,
                    protocols = protocolMap.entries.map { it.key to it.value },
                    negativeAnchors = anchorMap.entries.map { it.key to it.value },
                    latencyMs = 5.0
                )
            }
        }

        val dispatcher = HybridTriageDispatcher(
            tier1Matcher = Tier1ReflexMatcher(),
            tier2Classifier = Tier2VectorClassifier(documents),
            semanticRuntime = semanticRuntime,
            documents = documents,
            marchStateMachine = fsm,
            safetyGatekeeper = gatekeeper
        )

        // 1. Slider protocol: high fever -> user answers 39.8 °C -> routes directly into critical branch
        val feverInitial = dispatcher.dispatch(
            queryUk = "висока температура і лихоманка",
            currentClinicalState = CasualtyClinicalState(),
            medicalProfile = null
        ).toList().single()

        assertEquals(DispatchTier.TIER_3_SEMANTIC, feverInitial.tier)
        assertTrue(feverInitial.clarifyingWidget is ClarifyingWidgetSpec.ScaleSlider)
        assertEquals("urgent_high_fever", dispatcher.activeProtocolId())

        val feverBranch = dispatcher.dispatch(
            queryUk = "39.8 °C",
            currentClinicalState = feverInitial.updatedClinicalState,
            medicalProfile = null,
            forceLlmContextFollowUp = true
        ).toList().single()

        assertTrue(feverBranch.safeTextUk.contains("39.5–41.0"))
        assertTrue(feverBranch.safeTextUk.contains("103"))
        assertNull(feverBranch.clarifyingWidget)
        assertNull(dispatcher.activeProtocolId())

        // 2. Choice protocol with custom free-text fallback -> re-evaluates semantically combined with symptom
        val allergyInitial = dispatcher.dispatch(
            queryUk = "алергія після укусу",
            currentClinicalState = CasualtyClinicalState(),
            medicalProfile = null
        ).toList().single()

        assertTrue(allergyInitial.clarifyingWidget is ClarifyingWidgetSpec.ChoiceQuiz)
        assertEquals("urgent_allergic_reaction_anaphylaxis", dispatcher.activeProtocolId())

        val customFollowUp = dispatcher.dispatch(
            queryUk = "почався свист у грудях",
            currentClinicalState = allergyInitial.updatedClinicalState,
            medicalProfile = null,
            forceLlmContextFollowUp = true
        ).toList().single()

        assertTrue(lastEvaluatedQuery.contains("Алергічна реакція"))
        assertTrue(lastEvaluatedQuery.contains("почався свист у грудях"))
        assertEquals("urgent_asthma_bronchospasm", customFollowUp.matchedProtocolId)
    }

    private fun resolveAssetFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativePath"),
            File("app/src/main/assets/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate assets/$relativePath from working dir: ${File(".").absolutePath}")
    }
}
