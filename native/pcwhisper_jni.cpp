#include <jni.h>

#include <sstream>
#include <string>
#include <vector>

#include "whisper.h"

namespace {

void throwIllegalState(JNIEnv* env, const char* message) {
    jclass exceptionClass = env->FindClass("java/lang/IllegalStateException");
    env->ThrowNew(exceptionClass, message);
}

}

extern "C" JNIEXPORT jlong JNICALL
Java_local_pcphone_WhisperEngine_nativeLoad(JNIEnv* env, jclass, jstring modelPath) {
    const char* path = env->GetStringUTFChars(modelPath, nullptr);
    whisper_context_params contextParams = whisper_context_default_params();
    contextParams.use_gpu = false;
    whisper_context* context = whisper_init_from_file_with_params(path, contextParams);
    env->ReleaseStringUTFChars(modelPath, path);
    if (context == nullptr) {
        throwIllegalState(env, "whisper could not load the model file");
        return 0;
    }
    return reinterpret_cast<jlong>(context);
}

static std::string mostLikelyAllowedLanguage(whisper_context* context, const float* samples, int sampleCount, int threads, const std::string& allowed) {
    if (allowed.empty() || whisper_pcm_to_mel(context, samples, sampleCount, threads) != 0) {
        return "auto";
    }
    std::vector<float> probabilities(whisper_lang_max_id() + 1, 0.0f);
    if (whisper_lang_auto_detect(context, 0, threads, probabilities.data()) < 0) {
        return "auto";
    }
    std::string best = "auto";
    float bestProbability = -1.0f;
    std::stringstream codes(allowed);
    std::string code;
    while (std::getline(codes, code, ',')) {
        int id = whisper_lang_id(code.c_str());
        if (id >= 0 && probabilities[id] > bestProbability) {
            bestProbability = probabilities[id];
            best = code;
        }
    }
    return best;
}

extern "C" JNIEXPORT jstring JNICALL
Java_local_pcphone_WhisperEngine_nativeTranscribe(JNIEnv* env, jclass, jlong handle, jfloatArray pcm, jint threads, jstring allowedLanguages) {
    whisper_context* context = reinterpret_cast<whisper_context*>(handle);
    if (context == nullptr) {
        throwIllegalState(env, "whisper engine is closed");
        return nullptr;
    }
    jsize sampleCount = env->GetArrayLength(pcm);
    jfloat* samples = env->GetFloatArrayElements(pcm, nullptr);
    const char* allowedChars = env->GetStringUTFChars(allowedLanguages, nullptr);
    std::string allowed(allowedChars);
    env->ReleaseStringUTFChars(allowedLanguages, allowedChars);
    std::string language = mostLikelyAllowedLanguage(context, samples, sampleCount, threads, allowed);
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads;
    params.language = language.c_str();
    params.translate = false;
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.no_context = true;
    params.single_segment = false;
    int status = whisper_full(context, params, samples, sampleCount);
    env->ReleaseFloatArrayElements(pcm, samples, JNI_ABORT);
    if (status != 0) {
        throwIllegalState(env, "whisper_full failed");
        return nullptr;
    }
    std::string text;
    int segmentCount = whisper_full_n_segments(context);
    for (int index = 0; index < segmentCount; index++) {
        text += whisper_full_get_segment_text(context, index);
    }
    std::string detected = whisper_lang_str(whisper_full_lang_id(context));
    std::string languageAndText = detected + "\t" + text;
    return env->NewStringUTF(languageAndText.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_local_pcphone_WhisperEngine_nativeFree(JNIEnv*, jclass, jlong handle) {
    whisper_context* context = reinterpret_cast<whisper_context*>(handle);
    if (context != nullptr) {
        whisper_free(context);
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_local_pcphone_WhisperVad_nativeLoad(JNIEnv* env, jclass, jstring modelPath) {
    const char* path = env->GetStringUTFChars(modelPath, nullptr);
    whisper_vad_context_params contextParams = whisper_vad_default_context_params();
    contextParams.use_gpu = false;
    contextParams.n_threads = 1;
    whisper_vad_context* context = whisper_vad_init_from_file_with_params(path, contextParams);
    env->ReleaseStringUTFChars(modelPath, path);
    if (context == nullptr) {
        throwIllegalState(env, "whisper could not load the voice activity model file");
        return 0;
    }
    return reinterpret_cast<jlong>(context);
}

extern "C" JNIEXPORT jfloat JNICALL
Java_local_pcphone_WhisperVad_nativeProbability(JNIEnv* env, jclass, jlong handle, jfloatArray frame) {
    whisper_vad_context* context = reinterpret_cast<whisper_vad_context*>(handle);
    if (context == nullptr) {
        throwIllegalState(env, "voice activity detector is closed");
        return 0;
    }
    jsize sampleCount = env->GetArrayLength(frame);
    jfloat* samples = env->GetFloatArrayElements(frame, nullptr);
    bool detected = whisper_vad_detect_speech_no_reset(context, samples, sampleCount);
    env->ReleaseFloatArrayElements(frame, samples, JNI_ABORT);
    int probabilityCount = whisper_vad_n_probs(context);
    if (!detected || probabilityCount < 1) {
        throwIllegalState(env, "voice activity detection failed");
        return 0;
    }
    return whisper_vad_probs(context)[probabilityCount - 1];
}

extern "C" JNIEXPORT void JNICALL
Java_local_pcphone_WhisperVad_nativeReset(JNIEnv*, jclass, jlong handle) {
    whisper_vad_context* context = reinterpret_cast<whisper_vad_context*>(handle);
    if (context != nullptr) {
        whisper_vad_reset_state(context);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_local_pcphone_WhisperVad_nativeFree(JNIEnv*, jclass, jlong handle) {
    whisper_vad_context* context = reinterpret_cast<whisper_vad_context*>(handle);
    if (context != nullptr) {
        whisper_vad_free(context);
    }
}
