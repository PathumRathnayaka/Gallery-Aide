package com.example.offlinegallery.ui.detail

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.floor

internal data class CropBounds(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
)

/** Decodes oriented photos and writes a new JPEG without modifying the source. */
internal object PhotoCropStore {
    private const val PREVIEW_PIXELS = 2_000_000L
    private const val EXPORT_PIXELS = 16_000_000L

    fun preview(context: Context, uri: Uri): Bitmap = decode(context, uri, PREVIEW_PIXELS)

    fun save(context: Context, source: Uri, bounds: CropBounds, destination: Uri?): Uri {
        val bitmap = decode(context, source, EXPORT_PIXELS)
        var cropped: Bitmap? = null
        var output: Uri? = destination
        val resolver = context.contentResolver
        try {
            val left = floor(bounds.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val top = floor(bounds.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
            val right = ceil(bounds.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
            val bottom = ceil(bounds.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
            val cropBitmap = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
            cropped = cropBitmap
            if (output == null) {
                check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { "A destination is required on this Android version." }
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "Gallery_crop_${System.currentTimeMillis()}.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Gallery Aide")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                output = resolver.insert(
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    values
                ) ?: throw IOException("Could not create the cropped photo.")
            }
            val target = checkNotNull(output)
            resolver.openOutputStream(target, "w")?.use { stream ->
                if (!cropBitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)) {
                    throw IOException("Could not encode the cropped photo.")
                }
            } ?: throw IOException("Could not open the cropped photo for writing.")
            if (destination == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(target, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            }
            return target
        } catch (e: Exception) {
            if (destination == null && output != null) runCatching { resolver.delete(output, null, null) }
            throw e
        } finally {
            if (cropped !== bitmap) cropped?.recycle()
            bitmap.recycle()
        }
    }

    private fun decode(context: Context, uri: Uri, maxPixels: Long): Bitmap {
        val resolver = context.contentResolver
        val dimensions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, dimensions) }
            ?: throw IOException("Could not open the photo.")
        require(dimensions.outWidth > 0 && dimensions.outHeight > 0) { "Unsupported image format." }
        var sample = 1
        while ((dimensions.outWidth / sample).toLong() * (dimensions.outHeight / sample) > maxPixels) {
            sample *= 2
        }
        val orientation = resolver.openInputStream(uri)?.use {
            runCatching { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
                .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IOException("Could not decode the photo.")
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(270f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }
}
