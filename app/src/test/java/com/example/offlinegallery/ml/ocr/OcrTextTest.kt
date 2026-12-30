package com.example.offlinegallery.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTextTest {
    @Test
    fun normalizesWhitespaceAndBoundsStoredText() {
        assertEquals("Invoice 123", OcrText.clean("  Invoice\n  123  "))
        assertTrue(OcrText.clean("x".repeat(20_000)).length <= OcrText.MAX_STORED_CHARS)
    }

    @Test
    fun normalizesWordsAndNumbersForExactPhrases() {
        assertEquals("invoice 123 456", OcrText.normalized("INVOICE: 123-456"))
    }
}
