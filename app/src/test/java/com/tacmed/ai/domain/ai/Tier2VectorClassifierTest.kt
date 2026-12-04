package com.tacmed.ai.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class Tier2VectorClassifierTest {

    private lateinit var documents: List<RagProtocolDocument>
    private lateinit var classifier: Tier2VectorClassifier

    @Before
    fun setUp() {
        val ragFile = resolveRagJsonFile()
        documents = RagKnowledgeLoader.parseJson(ragFile.readText(Charsets.UTF_8))
        classifier = Tier2VectorClassifier(documents)
    }

    @Test
    fun ragKnowledgeBase_loadsAtLeast62UkrainianProtocols() {
        assertEquals(62, documents.size)
        assertEquals(62, classifier.indexedProtocolCount())
        assertTrue(documents.all { it.titleUk.isNotBlank() && it.stepsUk.isNotEmpty() })
        val withFlows = documents.count { it.clarificationFlow != null }
        assertTrue("Expected interactive clarification flows in RAG KB", withFlows >= 25)
    }

    @Test
    fun limbBruiseQuery_classifiesToContusionNotRenalColic() {
        val result = classifier.classify("біль у руці і видимий синяк")
        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("urgent_bruise_contusion_hematoma", result.bestMatch?.document?.id)
        assertFalse(result.bestMatch!!.document.isTraumaProtocol())
    }

    @Test
    fun muscleBackPainQuery_classifiesToMuscleJointBackProtocol() {
        val result = classifier.classify("потягнув спину, тягне м'язи попереку після тренування")
        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("urgent_muscle_joint_back_pain", result.bestMatch?.document?.id)
    }

    @Test
    fun vomitingQuery_classifiesConfidentlyAsNonTraumaProtocol() {
        val result = classifier.classify("у мене сильна блювота і нудота, підозра на отруєння")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("urgent_vomiting_nausea_poisoning", result.bestMatch?.document?.id)
        assertFalse(result.bestMatch!!.document.isTraumaProtocol())
    }

    @Test
    fun highFeverQuery_classifiesConfidentlyAsNonTraumaProtocol() {
        val result = classifier.classify("висока температура, гарячка і мене сильно знобить")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("urgent_high_fever", result.bestMatch?.document?.id)
        assertFalse(result.bestMatch!!.document.isTraumaProtocol())
    }

    @Test
    fun headacheQuery_classifiesConfidentlyAsNonTraumaProtocol() {
        val result = classifier.classify("сильно болить голова, пульсує у скронях, схоже на мігрень")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("urgent_headache_migraine", result.bestMatch?.document?.id)
        assertFalse(result.bestMatch!!.document.isTraumaProtocol())
    }

    @Test
    fun abdominalPainQuery_classifiesConfidentlyAsNonTraumaProtocol() {
        val result = classifier.classify("гострий біль у животі, різі в правому боці")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("urgent_abdominal_pain", result.bestMatch?.document?.id)
        assertFalse(result.bestMatch!!.document.isTraumaProtocol())
    }

    @Test
    fun allergyQuery_classifiesConfidentlyAsNonTraumaProtocol() {
        val result = classifier.classify("алергічна реакція, висип і набряк після укусу оси")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("urgent_allergic_reaction_anaphylaxis", result.bestMatch?.document?.id)
        assertFalse(result.bestMatch!!.document.isTraumaProtocol())
    }

    @Test
    fun minorCutQuery_classifiesConfidentlyAsNonTraumaProtocol() {
        val result = classifier.classify("порізав палець, як правильно обробити невелику рану")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("urgent_cuts_minor_wounds", result.bestMatch?.document?.id)
        assertFalse(result.bestMatch!!.document.isTraumaProtocol())
    }

    @Test
    fun burnsQuery_classifiesConfidentlyToBurnsProtocol() {
        val result = classifier.classify("термічний опік руки від полум'я, з'явилися пухирі")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("tccc_burns_management", result.bestMatch?.document?.id)
    }

    @Test
    fun fractureQuery_classifiesConfidentlyToFractureImmobilization() {
        val result = classifier.classify("відкритий перелом ноги, як правильно накласти шину")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("tccc_fracture_immobilization", result.bestMatch?.document?.id)
    }

    @Test
    fun junctionalPackingQuery_classifiesConfidentlyToWoundPacking() {
        val result = classifier.classify("глибока вузлова рана в паху, як зробити тампонування гемостатичним бинтом")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("tccc_junctional_wound_packing", result.bestMatch?.document?.id)
    }

    @Test
    fun hypothermiaQuery_classifiesConfidentlyToHypothermiaProtocol() {
        val result = classifier.classify("сильне переохолодження, поранений тремтить, як застосувати термоковдру")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("tccc_hypothermia_prevention", result.bestMatch?.document?.id)
    }

    @Test
    fun concussionQuery_classifiesConfidentlyToTbiProtocol() {
        val result = classifier.classify("контузія після вибуху, дзвін у вухах та нудота")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("tccc_tbi_concussion", result.bestMatch?.document?.id)
    }

    @Test
    fun diabeticHypoglycemiaQuery_classifiesConfidentlyToDiabetesProtocol() {
        val result = classifier.classify("у пацієнта з цукровим діабетом низький цукор та тремтіння рук після інсуліну")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("emergency_diabetic_hypoglycemia", result.bestMatch?.document?.id)
    }

    @Test
    fun analgesiaQuery_classifiesConfidentlyToCwmpAnalgesia() {
        val result = classifier.classify("яке знеболювальне з аптечки IFAK CWMP дозволено від сильного болю")

        assertTrue("Expected confident Tier 2 match, score=${result.bestMatch?.similarityScore}", result.isConfidentMatch)
        assertEquals("tccc_cwmp_analgesia", result.bestMatch?.document?.id)
    }

    @Test
    fun ambiguousOrUnrelatedSymptoms_fallBelowThresholdToEscalateToTier3() {
        val result = classifier.classify("незвична сонливість після нічного чергування та легка втома в очах")

        assertFalse(
            "Expected fallback to Tier 3, but got confident match ${result.bestMatch?.document?.id} (${result.bestMatch?.similarityScore})",
            result.isConfidentMatch
        )
        assertNotNull(result.topCandidates)
    }

    private fun resolveRagJsonFile(): File {
        val candidates = listOf(
            File("src/main/assets/rag/tccc_knowledge_uk.json"),
            File("app/src/main/assets/rag/tccc_knowledge_uk.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate tccc_knowledge_uk.json from working dir: ${File(".").absolutePath}")
    }
}
