#include <jni.h>
#include <whisper.h>
#include <string>
#include <vector>
#include <algorithm>
#include <atomic>
#include <chrono>

namespace {
using Clock = std::chrono::steady_clock;
struct Session {
    whisper_context* ctx;
    std::atomic<bool> cancelled{false};
    std::atomic<int> progress{0};
    Clock::time_point deadline;
    explicit Session(whisper_context* context) : ctx(context) {}
};
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_purv_ai_WhisperCppEngine_load(JNIEnv* env, jobject, jstring file) {
    const char* path = env->GetStringUTFChars(file, nullptr);
    if (!path) return 0;
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    auto ctx = whisper_init_from_file_with_params(path, params);
    env->ReleaseStringUTFChars(file, path);
    return ctx ? reinterpret_cast<jlong>(new Session(ctx)) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_purv_ai_WhisperCppEngine_abort(JNIEnv*, jobject, jlong ptr) {
    reinterpret_cast<Session*>(ptr)->cancelled = true;
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_purv_ai_WhisperCppEngine_progress(JNIEnv*, jobject, jlong ptr) {
    return reinterpret_cast<Session*>(ptr)->progress.load();
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_purv_ai_WhisperCppEngine_infer(JNIEnv* env, jobject, jlong ptr, jshortArray pcm, jint n) {
    auto session = reinterpret_cast<Session*>(ptr);
    if (!session || session->cancelled) return nullptr;
    auto ctx = session->ctx;
    session->deadline = Clock::now() + std::chrono::minutes(3);
    session->progress = 0;
    if (!ctx || n <= 0 || n > 480000 || n > env->GetArrayLength(pcm)) return nullptr;
    std::vector<jshort> input(n);
    env->GetShortArrayRegion(pcm, 0, n, input.data());
    std::vector<float> data(std::max(17600, int(n)));
    for (int i=0; i<n; ++i) data[i] = input[i] / 32768.f;
    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = 3;
    params.greedy.best_of = 1;
    params.temperature_inc = 0.0f;
    params.abort_callback_user_data = session;
    params.abort_callback = [](void* user) {
        auto state = static_cast<Session*>(user);
        return state->cancelled.load() || Clock::now() >= state->deadline;
    };
    params.progress_callback_user_data = session;
    params.progress_callback = [](whisper_context*, whisper_state*, int percent, void* user) {
        static_cast<Session*>(user)->progress = percent;
    };
    params.language = "auto";
    params.translate = false;
    params.no_context = true;
    params.print_progress = params.print_realtime = params.print_timestamps = params.print_special = false;
    int status = whisper_full(ctx, params, data.data(), data.size());
    if (Clock::now() >= session->deadline) {
        env->ThrowNew(env->FindClass("java/util/concurrent/TimeoutException"), "Whisper block timed out");
        return nullptr;
    }
    if (status || session->cancelled) return nullptr;
    std::string text;
    for (int i=0; i<whisper_full_n_segments(ctx); ++i) text += whisper_full_get_segment_text(ctx, i);
    auto result = env->NewByteArray(text.size());
    if (result) env->SetByteArrayRegion(result, 0, text.size(), reinterpret_cast<const jbyte*>(text.data()));
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_purv_ai_WhisperCppEngine_unload(JNIEnv*, jobject, jlong ptr) {
    auto session = reinterpret_cast<Session*>(ptr);
    whisper_free(session->ctx);
    delete session;
}
