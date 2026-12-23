#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <chrono>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"

#define LOG_TAG "SmolVlmJni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

struct SmolVlmContext {
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    mtmd_context* mtmd = nullptr;

    ~SmolVlmContext() {
        if (mtmd) mtmd_free(mtmd);
        if (ctx) llama_free(ctx);
        if (model) llama_model_free(model);
    }
};

void throwJavaException(JNIEnv* env, const char* className, const std::string& message) {
    LOGE("%s: %s", className, message.c_str());
    jclass exClass = env->FindClass(className);
    if (exClass != nullptr) {
        env->ThrowNew(exClass, message.c_str());
    }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_example_offlinegallery_ml_vlm_NativeSmolVlmBridge_nativeInit(
    JNIEnv* env,
    jobject /* thiz */,
    jstring modelPathJ,
    jstring mmprojPathJ,
    jint nThreads
) {
    const char* modelPathC = env->GetStringUTFChars(modelPathJ, nullptr);
    const char* mmprojPathC = env->GetStringUTFChars(mmprojPathJ, nullptr);
    std::string modelPath(modelPathC ? modelPathC : "");
    std::string mmprojPath(mmprojPathC ? mmprojPathC : "");
    if (modelPathC) env->ReleaseStringUTFChars(modelPathJ, modelPathC);
    if (mmprojPathC) env->ReleaseStringUTFChars(mmprojPathJ, mmprojPathC);

    LOGI("Initializing SmolVLM model=%s mmproj=%s", modelPath.c_str(), mmprojPath.c_str());
    const auto initStart = std::chrono::steady_clock::now();
    llama_backend_init();

    auto handle = std::make_unique<SmolVlmContext>();

    llama_model_params modelParams = llama_model_default_params();
    handle->model = llama_model_load_from_file(modelPath.c_str(), modelParams);
    if (!handle->model) {
        throwJavaException(env, "java/lang/IllegalStateException",
                           "Failed to load SmolVLM GGUF model at " + modelPath);
        return 0;
    }

    llama_context_params ctxParams = llama_context_default_params();
    ctxParams.n_ctx = 2048;
    ctxParams.n_threads = std::max(1, static_cast<int>(nThreads));
    ctxParams.n_threads_batch = ctxParams.n_threads;

    handle->ctx = llama_init_from_model(handle->model, ctxParams);
    if (!handle->ctx) {
        throwJavaException(env, "java/lang/IllegalStateException",
                           "Failed to create llama_context for model at " + modelPath);
        return 0;
    }

    mtmd_context_params mtmdParams = mtmd_context_params_default();
    mtmdParams.use_gpu = false;
    mtmdParams.n_threads = ctxParams.n_threads;
    handle->mtmd = mtmd_init_from_file(mmprojPath.c_str(), handle->model, mtmdParams);
    if (!handle->mtmd) {
        throwJavaException(env, "java/lang/IllegalStateException",
                           "Failed to load mmproj vision projector at " + mmprojPath);
        return 0;
    }

    const auto initMs = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - initStart
    ).count();
    LOGI("SmolVLM initialized successfully in %lld ms", static_cast<long long>(initMs));

    return reinterpret_cast<jlong>(handle.release());
}

JNIEXPORT jstring JNICALL
Java_com_example_offlinegallery_ml_vlm_NativeSmolVlmBridge_nativeCaptionRgb(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handlePtr,
    jbyteArray rgbBytesJ,
    jint width,
    jint height,
    jstring promptJ,
    jfloat temperature,
    jint maxTokens
) {
    auto* handle = reinterpret_cast<SmolVlmContext*>(handlePtr);
    if (!handle || !handle->ctx || !handle->mtmd || !handle->model) {
        throwJavaException(env, "java/lang/IllegalStateException", "SmolVlmContext is not initialized.");
        return nullptr;
    }

    const char* promptC = env->GetStringUTFChars(promptJ, nullptr);
    std::string userPrompt(promptC ? promptC : "");
    if (promptC) env->ReleaseStringUTFChars(promptJ, promptC);

    jsize byteLen = env->GetArrayLength(rgbBytesJ);
    if (width <= 0 || height <= 0 ||
        static_cast<int64_t>(width) * static_cast<int64_t>(height) * 3 != byteLen) {
        throwJavaException(env, "java/lang/IllegalArgumentException",
                           "RGB image byte count does not match its dimensions.");
        return nullptr;
    }
    std::vector<unsigned char> rgb(static_cast<size_t>(byteLen));
    env->GetByteArrayRegion(rgbBytesJ, 0, byteLen, reinterpret_cast<jbyte*>(rgb.data()));

    // Clear KV cache so each image is captioned independently.
    llama_memory_clear(llama_get_memory(handle->ctx), true);

    mtmd_bitmap* bitmap = mtmd_bitmap_init(
        static_cast<uint32_t>(width),
        static_cast<uint32_t>(height),
        rgb.data()
    );
    if (!bitmap) {
        LOGE("mtmd_bitmap_init failed for %dx%d RGB image", width, height);
        throwJavaException(env, "java/lang/IllegalStateException", "Failed to create mtmd_bitmap.");
        return nullptr;
    }

    const char* mediaMarker = mtmd_default_marker();
    if (mediaMarker == nullptr) {
        mtmd_bitmap_free(bitmap);
        throwJavaException(env, "java/lang/IllegalStateException", "mtmd_default_marker returned null.");
        return nullptr;
    }
    const std::string formattedPrompt =
        "<|im_start|>User:" + std::string(mediaMarker) + userPrompt +
        "<end_of_utterance>\nAssistant:";

    mtmd_input_text inputText;
    inputText.text = formattedPrompt.c_str();
    inputText.add_special = true;
    inputText.parse_special = true;

    mtmd_input_chunks* chunks = mtmd_input_chunks_init();
    if (chunks == nullptr) {
        mtmd_bitmap_free(bitmap);
        throwJavaException(env, "java/lang/IllegalStateException", "Failed to allocate mtmd input chunks.");
        return nullptr;
    }
    const mtmd_bitmap* bitmaps[] = { bitmap };
    int32_t tokStatus = mtmd_tokenize(handle->mtmd, chunks, &inputText, bitmaps, 1);
    mtmd_bitmap_free(bitmap);

    if (tokStatus != 0) {
        mtmd_input_chunks_free(chunks);
        throwJavaException(env, "java/lang/IllegalStateException",
                           "mtmd_tokenize failed with status " + std::to_string(tokStatus) +
                           " using media marker " + mediaMarker);
        return nullptr;
    }

    llama_pos nPast = 0;
    const auto evalStart = std::chrono::steady_clock::now();
    int32_t evalStatus = mtmd_helper_eval_chunks(
        handle->mtmd,
        handle->ctx,
        chunks,
        0,
        0,
        2048,
        true,
        &nPast
    );
    mtmd_input_chunks_free(chunks);

    if (evalStatus != 0) {
        LOGE("mtmd_helper_eval_chunks failed with status %d", evalStatus);
        throwJavaException(env, "java/lang/IllegalStateException", "mtmd_helper_eval_chunks failed.");
        return nullptr;
    }
    const auto evalMs = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - evalStart
    ).count();
    LOGI("Vision+prompt eval completed in %lld ms (nPast=%d)", static_cast<long long>(evalMs), static_cast<int>(nPast));

    auto samplerParams = llama_sampler_chain_default_params();
    llama_sampler* sampler = llama_sampler_chain_init(samplerParams);
    if (!sampler) {
        throwJavaException(env, "java/lang/IllegalStateException", "Failed to allocate llama sampler chain.");
        return nullptr;
    }
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(42));

    const llama_vocab* vocab = llama_model_get_vocab(handle->model);
    std::string generated;

    for (int i = 0; i < maxTokens; ++i) {
        llama_token token = llama_sampler_sample(sampler, handle->ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) {
            break;
        }

        char piece[256];
        int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) {
            generated.append(piece, static_cast<size_t>(n));
        }

        llama_batch batch = llama_batch_get_one(&token, 1);
        if (llama_decode(handle->ctx, batch) != 0) {
            LOGE("llama_decode stopped early at token %d", i);
            break;
        }
    }

    llama_sampler_free(sampler);
    LOGI("Generated caption (%zu chars): %s", generated.size(), generated.c_str());
    return env->NewStringUTF(generated.c_str());
}

JNIEXPORT void JNICALL
Java_com_example_offlinegallery_ml_vlm_NativeSmolVlmBridge_nativeRelease(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handlePtr
) {
    auto* handle = reinterpret_cast<SmolVlmContext*>(handlePtr);
    delete handle;
}

} // extern "C"
