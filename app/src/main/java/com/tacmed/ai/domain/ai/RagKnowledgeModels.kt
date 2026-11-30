package com.tacmed.ai.domain.ai

import android.content.Context
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.RecommendedWidget
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Structured Ukrainian TCCC / emergency first-aid protocol entry stored offline in assets/rag.
 */
@Serializable
data class RagProtocolDocument(
    val id: String,
    val marchStage: String,
    val titleUk: String,
    val keywordsUk: List<String>,
    val summaryUk: String,
    val stepsUk: List<String>,
    val contraindicationsUk: String,
    val recommendedWidget: String = "NONE"
) {
    fun resolvedMarchStage(): MarchStage =
        runCatching { MarchStage.valueOf(marchStage) }.getOrDefault(MarchStage.CIRCULATION)

    fun resolvedWidget(): RecommendedWidget =
        runCatching { RecommendedWidget.valueOf(recommendedWidget) }.getOrDefault(RecommendedWidget.NONE)

    /**
     * Renders a concise, structured Ukrainian clinical protocol response.
     */
    fun formatUkrainianProtocol(): String = buildString {
        append("📋 ")
        append(titleUk)
        append("\n\n")
        append(summaryUk)
        append("\n\nАлгоритм дій:\n")
        stepsUk.forEach { step ->
            append(step)
            append("\n")
        }
        append("\n⚠️ Протипоказання та застереження:\n")
        append(contraindicationsUk)
    }.trim()
}

/**
 * Offline loader for the Ukrainian TCCC RAG knowledge base.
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
