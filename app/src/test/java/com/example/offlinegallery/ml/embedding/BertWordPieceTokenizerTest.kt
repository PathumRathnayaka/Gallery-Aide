package com.example.offlinegallery.ml.embedding

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class BertWordPieceTokenizerTest {

    private val sampleTokenizerJson = """
        {
          "normalizer": {
            "lowercase": true,
            "strip_accents": true
          },
          "model": {
            "unk_token": "[UNK]",
            "vocab": {
              "[PAD]": 0,
              "[UNK]": 100,
              "[CLS]": 101,
              "[SEP]": 102,
              "a": 1037,
              "man": 2158,
              "hold": 2907,
              "##ing": 2075,
              "camera": 4950,
              "cafe": 7668,
              ".": 1012
            }
          }
        }
    """.trimIndent()

    @Test
    fun `tokenizes lowercased accented text with WordPiece subwords and CLS SEP bounds`() {
        val tokenizer = BertWordPieceTokenizer.fromJsonString(sampleTokenizerJson)
        val encoded = tokenizer.tokenize("Man holding Café camera.")

        // [CLS], man, hold, ##ing, cafe, camera, ., [SEP]
        assertArrayEquals(
            longArrayOf(101L, 2158L, 2907L, 2075L, 7668L, 4950L, 1012L, 102L),
            encoded.inputIds
        )
        assertArrayEquals(LongArray(8) { 1L }, encoded.attentionMask)
        assertArrayEquals(LongArray(8) { 0L }, encoded.tokenTypeIds)
    }

    @Test
    fun `falls back to UNK and respects maxLength truncation`() {
        val tokenizer = BertWordPieceTokenizer.fromJsonString(sampleTokenizerJson, maxLength = 4)
        val encoded = tokenizer.tokenize("unknownword camera man")

        // [CLS], [UNK], camera, [SEP]
        assertArrayEquals(longArrayOf(101L, 100L, 4950L, 102L), encoded.inputIds)
    }
}
