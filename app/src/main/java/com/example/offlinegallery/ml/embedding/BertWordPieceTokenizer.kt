package com.example.offlinegallery.ml.embedding

import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale

/** Encoded token tensors ready for BERT / BGE ONNX inference. */
data class TokenizedInput(
    val inputIds: LongArray,
    val attentionMask: LongArray,
    val tokenTypeIds: LongArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TokenizedInput) return false
        return inputIds.contentEquals(other.inputIds) &&
            attentionMask.contentEquals(other.attentionMask) &&
            tokenTypeIds.contentEquals(other.tokenTypeIds)
    }

    override fun hashCode(): Int {
        var result = inputIds.contentHashCode()
        result = 31 * result + attentionMask.contentHashCode()
        result = 31 * result + tokenTypeIds.contentHashCode()
        return result
    }
}

/**
 * Pure-Kotlin BERT WordPiece tokenizer parsing Hugging Face `tokenizer.json` directly
 * so tokenization works identically across all Android ABIs and JVM unit tests.
 */
class BertWordPieceTokenizer private constructor(
    private val vocab: Map<String, Int>,
    private val clsId: Int,
    private val sepId: Int,
    private val unkId: Int,
    private val lowercase: Boolean,
    private val stripAccents: Boolean,
    private val maxLength: Int = DEFAULT_MAX_LENGTH
) {
    fun tokenize(text: String): TokenizedInput {
        val normalized = normalizeText(text)
        val basicTokens = preTokenize(normalized)

        val wordPieceIds = ArrayList<Int>(basicTokens.size * 2)
        val maxContentTokens = maxLength - 2

        for (word in basicTokens) {
            if (wordPieceIds.size >= maxContentTokens) break
            encodeWordPiece(word, wordPieceIds, maxContentTokens)
        }

        val seqLen = wordPieceIds.size + 2
        val inputIds = LongArray(seqLen)
        val attentionMask = LongArray(seqLen) { 1L }
        val tokenTypeIds = LongArray(seqLen) { 0L }

        inputIds[0] = clsId.toLong()
        for (i in wordPieceIds.indices) {
            inputIds[i + 1] = wordPieceIds[i].toLong()
        }
        inputIds[seqLen - 1] = sepId.toLong()

        return TokenizedInput(
            inputIds = inputIds,
            attentionMask = attentionMask,
            tokenTypeIds = tokenTypeIds
        )
    }

    private fun normalizeText(raw: String): String {
        var result = if (lowercase) raw.lowercase(Locale.ROOT) else raw
        if (stripAccents) {
            val decomposed = Normalizer.normalize(result, Normalizer.Form.NFD)
            val sb = StringBuilder(decomposed.length)
            for (ch in decomposed) {
                if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                    sb.append(ch)
                }
            }
            result = sb.toString()
        }
        return result
    }

    private fun preTokenize(text: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()

        for (ch in text) {
            when {
                ch.isWhitespace() || isControl(ch) -> {
                    if (current.isNotEmpty()) {
                        tokens.add(current.toString())
                        current.clear()
                    }
                }
                isPunctuation(ch) || isCjkChar(ch.code) -> {
                    if (current.isNotEmpty()) {
                        tokens.add(current.toString())
                        current.clear()
                    }
                    tokens.add(ch.toString())
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) {
            tokens.add(current.toString())
        }
        return tokens
    }

    private fun encodeWordPiece(word: String, output: MutableList<Int>, limit: Int) {
        if (word.length > MAX_INPUT_CHARS_PER_WORD) {
            output.add(unkId)
            return
        }

        val subTokens = ArrayList<Int>(4)
        var start = 0
        var isBad = false

        while (start < word.length) {
            var end = word.length
            var matchedId: Int? = null
            while (start < end) {
                val substr = word.substring(start, end)
                val candidate = if (start > 0) "##$substr" else substr
                val id = vocab[candidate]
                if (id != null) {
                    matchedId = id
                    break
                }
                end--
            }
            if (matchedId == null) {
                isBad = true
                break
            }
            subTokens.add(matchedId)
            start = end
        }

        if (isBad) {
            output.add(unkId)
        } else {
            for (id in subTokens) {
                if (output.size >= limit) break
                output.add(id)
            }
        }
    }

    private fun isControl(ch: Char): Boolean {
        if (ch == '\t' || ch == '\n' || ch == '\r') return false
        val type = Character.getType(ch)
        return type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt()
    }

    private fun isPunctuation(ch: Char): Boolean {
        val code = ch.code
        if ((code in 33..47) || (code in 58..64) || (code in 91..96) || (code in 123..126)) {
            return true
        }
        val type = Character.getType(ch)
        return type == Character.CONNECTOR_PUNCTUATION.toInt() ||
            type == Character.DASH_PUNCTUATION.toInt() ||
            type == Character.START_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.OTHER_PUNCTUATION.toInt()
    }

    private fun isCjkChar(cp: Int): Boolean =
        (cp in 0x4E00..0x9FFF) ||
            (cp in 0x3400..0x4DBF) ||
            (cp in 0x20000..0x2A6DF) ||
            (cp in 0x2A700..0x2B73F) ||
            (cp in 0x2B740..0x2B81F) ||
            (cp in 0x2B820..0x2CEAF) ||
            (cp in 0xF900..0xFAFF) ||
            (cp in 0x2F800..0x2FA1F)

    companion object {
        private const val DEFAULT_MAX_LENGTH = 512
        private const val MAX_INPUT_CHARS_PER_WORD = 100

        /** Parses a Hugging Face `tokenizer.json` file into a ready [BertWordPieceTokenizer]. */
        fun fromFile(tokenizerJsonFile: File, maxLength: Int = DEFAULT_MAX_LENGTH): BertWordPieceTokenizer =
            fromJsonString(tokenizerJsonFile.readText(), maxLength)

        /** Parses raw `tokenizer.json` contents into a [BertWordPieceTokenizer]. */
        fun fromJsonString(jsonContent: String, maxLength: Int = DEFAULT_MAX_LENGTH): BertWordPieceTokenizer {
            val root = JSONObject(jsonContent)
            val modelObj = root.getJSONObject("model")
            val vocabObj = modelObj.getJSONObject("vocab")

            val vocab = HashMap<String, Int>(vocabObj.length())
            val keys = vocabObj.keys()
            while (keys.hasNext()) {
                val token = keys.next()
                vocab[token] = vocabObj.getInt(token)
            }

            // Include special/added tokens if not already present in model.vocab
            val addedTokens = root.optJSONArray("added_tokens")
            if (addedTokens != null) {
                for (i in 0 until addedTokens.length()) {
                    val item = addedTokens.getJSONObject(i)
                    val content = item.optString("content")
                    if (content.isNotEmpty() && item.has("id")) {
                        vocab[content] = item.getInt("id")
                    }
                }
            }

            val normalizer = root.optJSONObject("normalizer")
            val lowercase = normalizer?.optBoolean("lowercase", true) ?: true
            val stripAccents = if (normalizer != null && !normalizer.isNull("strip_accents")) {
                normalizer.optBoolean("strip_accents", lowercase)
            } else {
                lowercase
            }

            val clsId = vocab["[CLS]"] ?: 101
            val sepId = vocab["[SEP]"] ?: 102
            val unkId = vocab[modelObj.optString("unk_token", "[UNK]")] ?: vocab["[UNK]"] ?: 100

            return BertWordPieceTokenizer(
                vocab = vocab,
                clsId = clsId,
                sepId = sepId,
                unkId = unkId,
                lowercase = lowercase,
                stripAccents = stripAccents,
                maxLength = maxLength
            )
        }
    }
}
