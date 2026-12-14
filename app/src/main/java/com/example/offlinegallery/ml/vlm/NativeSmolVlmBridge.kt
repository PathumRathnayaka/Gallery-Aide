package com.example.offlinegallery.ml.vlm

/** JNI bridge binding Kotlin to `app/src/main/cpp/smolvlm_jni.cpp` (llama.cpp + mtmd). */
internal class NativeSmolVlmBridge {

    fun loadNativeLibrary() {
        System.loadLibrary("smolvlm_jni")
    }

    external fun nativeInit(modelPath: String, mmprojPath: String, nThreads: Int): Long

    external fun nativeCaptionRgb(
        handlePtr: Long,
        rgbBytes: ByteArray,
        width: Int,
        height: Int,
        prompt: String,
        temperature: Float,
        maxTokens: Int
    ): String

    external fun nativeRelease(handlePtr: Long)
}
