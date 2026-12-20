// Runs the speech detector from the app's own native library on this phone, without the app.
// Build in Termux:  clang++ -O2 -rdynamic -o vad-check vad-check.cpp
// Run from a folder holding libpcwhisper.so, ggml-silero-v6.2.0.bin and jfk.wav (all from the app's APK).
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <malloc.h>
#include <vector>

struct ContextParams {
    int n_threads;
    bool use_gpu;
    int gpu_device;
};

static ContextParams (*defaultParams)();
static void* (*load)(const char*, ContextParams);
static bool (*detect)(void*, const float*, int);
static int (*probabilityCount)(void*);
static float* (*probabilities)(void*);
static void (*reset)(void*);
static void (*release)(void*);

static bool fillWithNaN = false;
static const int FRAME = 512;
static const float FROZEN_SCORE = 0.3487365f;

extern "C" __attribute__((visibility("default"))) int posix_memalign(void** out, size_t alignment, size_t size) {
    void* block = memalign(alignment, size);
    if (block == nullptr) {
        return 12;
    }
    if (fillWithNaN) {
        float* values = static_cast<float*>(block);
        for (size_t index = 0; index < size / sizeof(float); index++) {
            values[index] = NAN;
        }
    }
    *out = block;
    return 0;
}

static int checks = 0;
static int failures = 0;

static void expect(const char* what, bool ok) {
    checks++;
    if (!ok) {
        failures++;
        printf("FAILED %s\n", what);
    }
}

static int speechFrames(void* detector, const std::vector<float>& speech, bool* frozen) {
    int count = 0;
    int sameInARow = 0;
    float previous = -1;
    for (size_t start = 0; start + FRAME <= speech.size(); start += FRAME) {
        detect(detector, &speech[start], FRAME);
        float score = probabilities(detector)[probabilityCount(detector) - 1];
        sameInARow = score == previous ? sameInARow + 1 : 0;
        previous = score;
        if (score >= 0.5f) {
            count++;
        }
    }
    *frozen = sameInARow > 100 && fabsf(previous - FROZEN_SCORE) < 1e-6f;
    return count;
}

static void* newDetector(bool dirtyMemory, bool resetAfterLoading) {
    ContextParams params = defaultParams();
    params.use_gpu = false;
    params.n_threads = 1;
    fillWithNaN = dirtyMemory;
    void* detector = load("ggml-silero-v6.2.0.bin", params);
    fillWithNaN = false;
    if (resetAfterLoading) {
        reset(detector);
    }
    return detector;
}

int main() {
    void* library = dlopen("./libpcwhisper.so", RTLD_NOW);
    if (library == nullptr) {
        printf("%s\n", dlerror());
        return 2;
    }
    *(void**) &defaultParams = dlsym(library, "whisper_vad_default_context_params");
    *(void**) &load = dlsym(library, "whisper_vad_init_from_file_with_params");
    *(void**) &detect = dlsym(library, "whisper_vad_detect_speech_no_reset");
    *(void**) &probabilityCount = dlsym(library, "whisper_vad_n_probs");
    *(void**) &probabilities = dlsym(library, "whisper_vad_probs");
    *(void**) &reset = dlsym(library, "whisper_vad_reset_state");
    *(void**) &release = dlsym(library, "whisper_vad_free");

    FILE* file = fopen("jfk.wav", "rb");
    if (file == nullptr) {
        printf("jfk.wav missing\n");
        return 2;
    }
    fseek(file, 0, SEEK_END);
    long dataBytes = ftell(file) - 78;
    fseek(file, 78, SEEK_SET);
    std::vector<short> pcm(dataBytes / 2);
    fread(pcm.data(), 2, pcm.size(), file);
    fclose(file);
    std::vector<float> speech(3 * FRAME, 0.0f);
    for (short sample : pcm) {
        speech.push_back(sample / 32768.0f);
    }

    bool frozen = false;
    void* clean = newDetector(false, true);
    int cleanFrames = speechFrames(clean, speech, &frozen);
    release(clean);
    expect("a detector in clean memory hears the clip", cleanFrames > 200 && !frozen);

    void* dirty = newDetector(true, false);
    int dirtyFrames = speechFrames(dirty, speech, &frozen);
    release(dirty);
    expect("without a reset, leftover NaN freezes the detector at 0.3487365", dirtyFrames == 0 && frozen);

    void* fixed = newDetector(true, true);
    int fixedFrames = speechFrames(fixed, speech, &frozen);
    release(fixed);
    expect("with a reset after loading, the same memory scores like a clean detector", fixedFrames == cleanFrames && !frozen);

    printf("speech frames: clean %d, leftover memory %d, leftover memory then reset %d\n", cleanFrames, dirtyFrames, fixedFrames);
    printf("checks %d, failures %d\n", checks, failures);
    return failures == 0 ? 0 : 1;
}
