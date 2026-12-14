package com.example.offlinegallery.ml.vlm

import android.graphics.Bitmap

/** Interface for local vision-language caption generation from resized bitmaps. */
interface ImageCaptioner : AutoCloseable {
    fun isModelAvailable(): Boolean
    suspend fun generateCaption(bitmap: Bitmap): String
}
