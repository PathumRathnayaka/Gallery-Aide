package com.example.offlinegallery.ml.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Bundled Latin recognition. Each bitmap stays alive until the ML Kit task completes. */
class OfflineTextRecognizer @Inject constructor() {
    private val clientDelegate = lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val client by clientDelegate

    suspend fun recognize(bitmap: Bitmap): String = try {
        suspendCoroutine { continuation ->
            client.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                if (task.isSuccessful) continuation.resume(task.result.text)
                else continuation.resumeWithException(task.exception ?: IllegalStateException("OCR failed"))
            }
        }
    } finally {
        if (!bitmap.isRecycled) bitmap.recycle()
    }

    fun close() {
        if (clientDelegate.isInitialized()) client.close()
    }
}

object OcrText {
    const val MAX_STORED_CHARS = 12_000
    private val whitespace = Regex("""\s+""")
    private val tokens = Regex("""[\p{L}\p{N}]+""")

    fun clean(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .replace(whitespace, " ").trim().take(MAX_STORED_CHARS).trim()

    /** Same token boundaries and case folding for stored text and exact phrase queries. */
    fun normalized(text: String): String = tokens.findAll(Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT)).joinToString(" ") { it.value }
}
