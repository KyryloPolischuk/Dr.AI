package com.tacmed.ai.domain.ai

import android.content.Context
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.RecommendedWidget
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Distinguishes combat/life-threatening trauma protocols (which warrant M.A.R.C.H.)
 * from everyday/general urgent medical conditions (e.g., vomiting, fever, headache, allergy).
 */
enum class ProtocolCategory {
    COMBAT_TRAUMA,
    GENERAL_URGENT
}

/**
 * Structured Ukrainian TCCC / emergency & urgent first-aid protocol entry stored offline in assets/rag.
 */
@Serializable
data class RagProtocolDocument(
    val id: String,
    val category: String = "COMBAT_TRAUMA",
    val marchStage: String,
    val titleUk: String,
    val keywordsUk: List<String>,
    val summaryUk: String,
    val stepsUk: List<String>,
    val contraindicationsUk: String,
    val recommendedWidget: String = "NONE"
) {
    fun resolvedCategory(): ProtocolCategory =
        runCatching { ProtocolCategory.valueOf(category) }.getOrDefault(ProtocolCategory.COMBAT_TRAUMA)

    fun isTraumaProtocol(): Boolean = resolvedCategory() == ProtocolCategory.COMBAT_TRAUMA

    fun resolvedMarchStage(): MarchStage =
        runCatching { MarchStage.valueOf(marchStage) }.getOrDefault(MarchStage.CIRCULATION)

    fun resolvedWidget(): RecommendedWidget =
        runCatching { RecommendedWidget.valueOf(recommendedWidget) }.getOrDefault(RecommendedWidget.NONE)

    /**
     * Renders a clean, calm, natural Ukrainian clinical response without technical jargon.
     */
    fun formatUkrainianProtocol(): String = buildString {
        append(titleUk)
        append("\n\n")
        append(summaryUk)
        append("\n\nЩо робити зараз:\n")
        stepsUk.forEach { step ->
            append(step)
            append("\n")
        }
        if (contraindicationsUk.isNotBlank()) {
            append("\nВажливо: ")
            append(contraindicationsUk)
        }
    }.trim()
}

/**
 * Offline loader for the Ukrainian medical RAG knowledge base.
 */
object RagKnowledgeLoader {
    private const val ASSET_PATH = "rag/tccc_knowledge_uk.json"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun loadFromAssets(context: Context): List<RagProtocolDocument> {
        val raw = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseJson(raw)
    }

    fun parseJson(rawJson: String): List<RagProtocolDocument> {
        return json.decodeFromString<List<RagProtocolDocument>>(rawJson)
    }
}
