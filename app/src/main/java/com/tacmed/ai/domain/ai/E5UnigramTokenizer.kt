package com.tacmed.ai.domain.ai

import android.content.Context
import java.io.InputStream
import java.text.Normalizer

/**
 * Tokenized tensor inputs ready for ONNX Runtime (`multilingual-e5-small`).
 */
data class TokenizedInput(
    val inputIds: LongArray,
    val attentionMask: LongArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TokenizedInput) return false
        return inputIds.contentEquals(other.inputIds) && attentionMask.contentEquals(other.attentionMask)
    }

    override fun hashCode(): Int {
        var result = inputIds.contentHashCode()
        result = 31 * result + attentionMask.contentHashCode()
        return result
    }
}

/**
 * Pure-Kotlin Unigram / SentencePiece tokenizer for `Xenova/multilingual-e5-small`.
 *
 * Parses Hugging Face `tokenizer.json` (`model.vocab` + `model.unk_id`) via a zero-bloat
 * streaming JSON scanner (handling all 250,002 XLM-R Unigram entries cleanly on mobile),
 * applies Metaspace (`▁`, U+2581) normalization, runs Viterbi maximum-likelihood subword
 * segmentation, wraps with `<s>` (0) and `</s>` (2), and caps sequence length at [MAX_SEQ_LENGTH] (128).
 */
class E5UnigramTokenizer private constructor(
    private val pieceToId: Map<String, Int>,
    private val scores: FloatArray,
    private val unkId: Int,
    private val maxPieceLength: Int
) {
    val vocabSize: Int
        get() = scores.size

    fun encodeQuery(queryUk: String, maxLength: Int = MAX_SEQ_LENGTH): TokenizedInput {
        val trimmed = queryUk.trim()
        val prefixed = if (trimmed.startsWith(QUERY_PREFIX, ignoreCase = true)) {
            trimmed
        } else {
            "$QUERY_PREFIX$trimmed"
        }
        return encode(prefixed, maxLength = maxLength)
    }

    fun encodePassage(passageUk: String, maxLength: Int = MAX_SEQ_LENGTH): TokenizedInput {
        val trimmed = passageUk.trim()
        val prefixed = if (trimmed.startsWith(PASSAGE_PREFIX, ignoreCase = true)) {
            trimmed
        } else {
            "$PASSAGE_PREFIX$trimmed"
        }
        return encode(prefixed, maxLength = maxLength)
    }

    fun encode(text: String, maxLength: Int = MAX_SEQ_LENGTH): TokenizedInput {
        val effectiveMax = maxLength.coerceIn(2, MAX_SEQ_LENGTH)
        val contentLimit = effectiveMax - 2

        val normalized = normalizeAndMetaspace(text)
        val contentIds = if (normalized.isEmpty()) {
            IntArray(0)
        } else {
            viterbiEncode(normalized)
        }

        val keptCount = minOf(contentIds.size, contentLimit)
        val totalLen = keptCount + 2
        val inputIds = LongArray(totalLen)
        val attentionMask = LongArray(totalLen) { 1L }

        inputIds[0] = BOS_ID
        for (i in 0 until keptCount) {
            inputIds[i + 1] = contentIds[i].toLong()
        }
        inputIds[totalLen - 1] = EOS_ID

        return TokenizedInput(inputIds = inputIds, attentionMask = attentionMask)
    }

    /**
     * Normalizes Unicode (NFKC) and whitespace matching Hugging Face `Precompiled` + `Replace` +
     * `Metaspace(replacement='▁', add_prefix_space=True)`.
     */
    internal fun normalizeAndMetaspace(raw: String): String {
        if (raw.isEmpty()) return ""
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        val collapsed = WHITESPACE_REGEX.replace(nfkc.trim(), " ")
        if (collapsed.isEmpty()) return ""
        val sb = StringBuilder(collapsed.length + 1)
        sb.append(METASPACE)
        for (ch in collapsed) {
            sb.append(if (ch == ' ') METASPACE else ch)
        }
        return sb.toString()
    }

    /**
     * Viterbi dynamic-programming Unigram segmentation maximizing sum of log-probabilities.
     * Collapses consecutive unknown single-character fallbacks into a single [unkId],
     * matching Hugging Face / SentencePiece behavior.
     */
    private fun viterbiEncode(text: String): IntArray {
        val n = text.length
        val bestScore = FloatArray(n + 1) { Float.NEGATIVE_INFINITY }
        val backPtr = IntArray(n + 1) { -1 }
        val chosenId = IntArray(n + 1) { unkId }
        bestScore[0] = 0f

        for (start in 0 until n) {
            val baseScore = bestScore[start]
            if (baseScore == Float.NEGATIVE_INFINITY) continue

            val maxEnd = minOf(n, start + maxPieceLength)
            var matchedAny = false

            for (end in (start + 1)..maxEnd) {
                val sub = text.substring(start, end)
                val id = pieceToId[sub]
                if (id != null) {
                    matchedAny = true
                    val candidate = baseScore + scores[id]
                    if (candidate > bestScore[end]) {
                        bestScore[end] = candidate
                        backPtr[end] = start
                        chosenId[end] = id
                    }
                }
            }

            // Guarantee progress with <unk> on unseen characters (step 1 char or surrogate pair)
            val fallbackEnd = if (Character.isHighSurrogate(text[start]) && start + 1 < n && Character.isLowSurrogate(text[start + 1])) {
                start + 2
            } else {
                start + 1
            }
            if (!matchedAny || bestScore[fallbackEnd] == Float.NEGATIVE_INFINITY) {
                val candidate = baseScore + UNK_SCORE_PENALTY
                if (candidate > bestScore[fallbackEnd]) {
                    bestScore[fallbackEnd] = candidate
                    backPtr[fallbackEnd] = start
                    chosenId[fallbackEnd] = unkId
                }
            }
        }

        // Backtrack from n -> 0
        val reversed = ArrayList<Int>(n / 2 + 2)
        var pos = n
        while (pos > 0) {
            val prev = backPtr[pos]
            if (prev < 0) {
                reversed.add(unkId)
                pos -= 1
            } else {
                reversed.add(chosenId[pos])
                pos = prev
            }
        }

        // Reverse and collapse consecutive unkId tokens (SentencePiece convention)
        val result = ArrayList<Int>(reversed.size)
        for (i in reversed.size - 1 downTo 0) {
            val tokenId = reversed[i]
            if (tokenId == unkId && result.lastOrNull() == unkId) {
                continue
            }
            result.add(tokenId)
        }
        return result.toIntArray()
    }

    companion object {
        const val DEFAULT_ASSET_PATH = "models/tokenizer.json"
        const val MAX_SEQ_LENGTH = 128
        const val BOS_ID = 0L
        const val PAD_ID = 1L
        const val EOS_ID = 2L
        const val DEFAULT_UNK_ID = 3
        private const val QUERY_PREFIX = "query: "
        private const val PASSAGE_PREFIX = "passage: "
        private const val METASPACE = '\u2581'
        private const val UNK_SCORE_PENALTY = -100.0f
        private val WHITESPACE_REGEX = Regex("\\s+")

        fun fromAssets(context: Context, assetPath: String = DEFAULT_ASSET_PATH): E5UnigramTokenizer {
            context.assets.open(assetPath).use { stream ->
                return fromInputStream(stream)
            }
        }

        fun fromJsonString(rawJson: String): E5UnigramTokenizer {
            return fromCharSequence(rawJson)
        }

        fun fromInputStream(inputStream: InputStream): E5UnigramTokenizer {
            val text = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return fromCharSequence(text)
        }

        /**
         * Streaming single-pass scanner for Hugging Face `tokenizer.json` extracting:
         * - `model.unk_id` (defaults to 3)
         * - `model.vocab` array of `[piece, score]` pairs
         * without allocating an AST for 250k+ vocab entries.
         */
        private fun fromCharSequence(json: CharSequence): E5UnigramTokenizer {
            val len = json.length
            val pieces = ArrayList<String>(250_005)
            val scoresList = ArrayList<Float>(250_005)
            var unkId = DEFAULT_UNK_ID

            // Locate top-level `"model"` block
            val modelIdx = findKeyOutsideStrings(json, "model", 0, len)
            require(modelIdx >= 0) { "Invalid tokenizer.json: missing 'model' object" }

            // Check optional `unk_id` inside `"model"`
            val unkIdx = findKeyOutsideStrings(json, "unk_id", modelIdx, len)
            val vocabKeyIdx = findKeyOutsideStrings(json, "vocab", modelIdx, len)
            require(vocabKeyIdx >= 0) { "Invalid tokenizer.json: missing 'model.vocab' array" }

            if (unkIdx in (modelIdx + 1) until vocabKeyIdx) {
                var p = skipWs(json, unkIdx)
                if (p < len && json[p] == ':') {
                    p = skipWs(json, p + 1)
                    val parsed = parseNumberToken(json, p)
                    if (parsed != null) {
                        unkId = parsed.first.toIntOrNull() ?: DEFAULT_UNK_ID
                    }
                }
            }

            // Advance to opening '[' of `model.vocab`
            var cursor = skipWs(json, vocabKeyIdx)
            require(cursor < len && json[cursor] == ':') { "Malformed tokenizer.json near 'vocab'" }
            cursor = skipWs(json, cursor + 1)
            require(cursor < len && json[cursor] == '[') { "Expected '[' for 'model.vocab'" }
            cursor++

            val pieceMap = HashMap<String, Int>(262_144)
            var maxPieceLen = 1

            while (cursor < len) {
                cursor = skipWs(json, cursor)
                if (cursor >= len) break
                val ch = json[cursor]
                if (ch == ']') break
                if (ch == ',') {
                    cursor++
                    continue
                }
                if (ch != '[') {
                    cursor++
                    continue
                }
                cursor++ // skip '[' of [piece, score]
                cursor = skipWs(json, cursor)
                require(cursor < len && json[cursor] == '"') { "Expected piece string in vocab at index $cursor" }

                val (piece, afterStringIdx) = readJsonString(json, cursor)
                cursor = skipWs(json, afterStringIdx)
                require(cursor < len && json[cursor] == ',') { "Expected ',' after vocab piece at index $cursor" }
                cursor = skipWs(json, cursor + 1)

                val scoreParsed = parseNumberToken(json, cursor)
                require(scoreParsed != null) { "Expected numeric score in vocab at index $cursor" }
                val score = scoreParsed.first.toFloatOrNull() ?: 0f
                cursor = skipWs(json, scoreParsed.second)
                if (cursor < len && json[cursor] == ']') {
                    cursor++
                }

                val tokenId = pieces.size
                pieces.add(piece)
                scoresList.add(score)
                pieceMap[piece] = tokenId
                if (!piece.startsWith("<") && piece.length > maxPieceLen) {
                    maxPieceLen = piece.length
                }
            }

            return E5UnigramTokenizer(
                pieceToId = pieceMap,
                scores = scoresList.toFloatArray(),
                unkId = unkId,
                maxPieceLength = maxPieceLen
            )
        }

        private fun findKeyOutsideStrings(json: CharSequence, key: String, fromIndex: Int, len: Int): Int {
            var i = fromIndex
            while (i < len) {
                val c = json[i]
                if (c == '"') {
                    val (parsed, nextIdx) = readJsonString(json, i)
                    val afterWs = skipWs(json, nextIdx)
                    if (parsed == key && afterWs < len && json[afterWs] == ':') {
                        return nextIdx
                    }
                    i = nextIdx
                } else {
                    i++
                }
            }
            return -1
        }

        private fun skipWs(cs: CharSequence, start: Int): Int {
            var i = start
            val n = cs.length
            while (i < n && cs[i].isWhitespace()) i++
            return i
        }

        private fun readJsonString(cs: CharSequence, quoteStart: Int): Pair<String, Int> {
            val n = cs.length
            var i = quoteStart + 1
            // Fast path when no escapes exist
            var scan = i
            while (scan < n) {
                val c = cs[scan]
                if (c == '"') {
                    return cs.subSequence(i, scan).toString() to (scan + 1)
                }
                if (c == '\\') break
                scan++
            }

            val sb = StringBuilder()
            sb.append(cs, i, scan)
            i = scan
            while (i < n) {
                val c = cs[i++]
                if (c == '"') {
                    return sb.toString() to i
                }
                if (c == '\\' && i < n) {
                    when (val esc = cs[i++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 <= n) {
                                val hex = cs.subSequence(i, i + 4).toString().toIntOrNull(16) ?: 0
                                sb.append(hex.toChar())
                                i += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString() to i
        }

        private fun parseNumberToken(cs: CharSequence, start: Int): Pair<String, Int>? {
            val n = cs.length
            var i = start
            while (i < n) {
                val c = cs[i]
                if ((c in '0'..'9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    i++
                } else {
                    break
                }
            }
            return if (i > start) cs.subSequence(start, i).toString() to i else null
        }
    }
}
