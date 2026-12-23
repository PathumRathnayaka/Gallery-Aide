package com.example.offlinegallery.ml.vlm

import android.graphics.Bitmap
import android.os.Process
import android.util.Log
import com.example.offlinegallery.data.modelmanager.ModelManifest
import com.example.offlinegallery.data.modelmanager.ModelStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local Vision-Language inference engine running quantized `SmolVLM-256M-Instruct` via JNI.
 * Resizes images to 384x384 RGB in memory, recycles temporary bitmaps immediately, and frees
 * native memory on [close] between micro-batches.
 */
@Singleton
class SmolVlmEngine @Inject constructor(
    private val storageManager: ModelStorageManager
) : ImageCaptioner {

    private val lock = Mutex()
    private val bridge = NativeSmolVlmBridge()
    private var nativeHandle: Long = 0L
    private var libraryLoaded = false

    private val modelSpec = ModelManifest.artifacts.first { it.id == "smolvlm_256m_q8" }
    private val mmprojSpec = ModelManifest.artifacts.first { it.id == "smolvlm_256m_mmproj" }

    override fun isModelAvailable(): Boolean =
        storageManager.isArtifactReady(modelSpec) && storageManager.isArtifactReady(mmprojSpec)

    override suspend fun generateCaption(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        val (rgbBytes, width, height) = bitmapToResizedRgb(bitmap, TARGET_INPUT_SIZE)
        lock.withLock {
            withBackgroundPriority {
                ensureLoaded()
                val raw = bridge.nativeCaptionRgb(
                    handlePtr = nativeHandle,
                    rgbBytes = rgbBytes,
                    width = width,
                    height = height,
                    prompt = CAPTION_PROMPT,
                    temperature = TEMPERATURE,
                    maxTokens = MAX_TOKENS
                )
                sanitizeCaption(raw)
            }
        }
    }

    override fun close() {
        val handle = nativeHandle
        if (handle != 0L) {
            bridge.nativeRelease(handle)
            nativeHandle = 0L
        }
    }

    private fun ensureLoaded() {
        if (nativeHandle != 0L) return

        check(isModelAvailable()) {
            "SmolVLM model and vision projector are not downloaded yet."
        }

        if (!libraryLoaded) {
            try {
                bridge.loadNativeLibrary()
                libraryLoaded = true
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Could not load libsmolvlm_jni.so for this device ABI", e)
                throw IllegalStateException(
                    "Native libsmolvlm_jni.so is missing for this device ABI. Rebuild and reinstall the APK with native libraries enabled.",
                    e
                )
            }
        }

        val modelPath = storageManager.getFinalFile(modelSpec).absolutePath
        val mmprojPath = storageManager.getFinalFile(mmprojSpec).absolutePath
        check(storageManager.getFinalFile(modelSpec).let { it.isFile && it.length() > 0L }) {
            "SmolVLM model file is missing or empty: $modelPath"
        }
        check(storageManager.getFinalFile(mmprojSpec).let { it.isFile && it.length() > 0L }) {
            "SmolVLM vision projector file is missing or empty: $mmprojPath"
        }
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 2)
        Log.i(TAG, "Loading SmolVLM model=$modelPath mmproj=$mmprojPath threads=$threads")
        try {
            nativeHandle = bridge.nativeInit(modelPath, mmprojPath, threads)
            check(nativeHandle != 0L) { "JNI initialization returned an empty SmolVLM handle." }
        } catch (e: Exception) {
            Log.e(TAG, "SmolVLM JNI initialization failed (model=$modelPath, mmproj=$mmprojPath)", e)
            throw e
        }
    }

    private inline fun <T> withBackgroundPriority(block: () -> T): T {
        val tid = Process.myTid()
        val previousPriority = Process.getThreadPriority(tid)
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        return try {
            block()
        } finally {
            Process.setThreadPriority(previousPriority)
        }
    }

    /** Resizes [source] to fit inside [targetSize]x[targetSize] RGB bytes and recycles any temporary copy. */
    private fun bitmapToResizedRgb(source: Bitmap, targetSize: Int): Triple<ByteArray, Int, Int> {
        val scale = minOf(
            targetSize.toFloat() / source.width.coerceAtLeast(1),
            targetSize.toFloat() / source.height.coerceAtLeast(1)
        )
        val outWidth = (source.width * scale).toInt().coerceIn(1, targetSize)
        val outHeight = (source.height * scale).toInt().coerceIn(1, targetSize)

        val resized = if (source.width == outWidth && source.height == outHeight &&
            source.config == Bitmap.Config.ARGB_8888
        ) {
            source
        } else {
            Bitmap.createScaledBitmap(source, outWidth, outHeight, true)
        }

        return try {
            val argb = IntArray(outWidth * outHeight)
            resized.getPixels(argb, 0, outWidth, 0, 0, outWidth, outHeight)
            val rgb = ByteArray(argb.size * 3)
            var outIdx = 0
            for (pixel in argb) {
                rgb[outIdx++] = ((pixel shr 16) and 0xFF).toByte()
                rgb[outIdx++] = ((pixel shr 8) and 0xFF).toByte()
                rgb[outIdx++] = (pixel and 0xFF).toByte()
            }
            Triple(rgb, outWidth, outHeight)
        } finally {
            if (resized !== source && !resized.isRecycled) {
                resized.recycle()
            }
        }
    }

    private fun sanitizeCaption(raw: String): String =
        raw.replace("<end_of_utterance>", "")
            .replace("<|im_end|>", "")
            .trim()
            .replace(WHITESPACE_REGEX, " ")

    companion object {
        const val TARGET_INPUT_SIZE = 384
        const val TEMPERATURE = 0.1f
        const val MAX_TOKENS = 64
        const val CAPTION_PROMPT =
            "Describe this photo in one clear, factual sentence. Mention the exact number of people if countable, what they are holding or doing, key objects (such as camera, motorcycle, car, phone), and the setting."

        private val WHITESPACE_REGEX = Regex("\\s+")
        private const val TAG = "SmolVlmEngine"
    }
}
