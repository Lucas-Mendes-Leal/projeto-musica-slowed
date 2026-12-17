// Camada JNI fina do motor: cria, processa um bloco, zera e libera. Nada de lógica de som aqui.
#include <jni.h>

#include "engine.h"

using slowcore::Engine;
using slowcore::EngineConfig;

extern "C" JNIEXPORT jlong JNICALL
Java_com_slowcore_core_audio_NativeEngine_create(JNIEnv *, jobject, jfloat sampleRate, jint inputChannels,
                                                 jint maxBlockFrames) {
    EngineConfig config;
    config.sampleRate = sampleRate;
    config.inputChannels = inputChannels;
    config.maxBlockFrames = static_cast<size_t>(maxBlockFrames);
    return reinterpret_cast<jlong>(new Engine(config));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_process(JNIEnv *env, jobject, jlong handle, jobject input, jint inputBytes,
                                                  jobject output, jint outputCapacityBytes) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    auto *in = static_cast<const int16_t *>(env->GetDirectBufferAddress(input));
    auto *out = static_cast<int16_t *>(env->GetDirectBufferAddress(output));
    if (engine == nullptr || in == nullptr || out == nullptr) return 0;
    const size_t channels = static_cast<size_t>(engine->config().inputChannels);
    const size_t inFrames = static_cast<size_t>(inputBytes) / (2 * channels);
    const size_t outCapFrames = static_cast<size_t>(outputCapacityBytes) / 4;
    slowcore::ScopedFlushToZero ftz;
    const size_t written = engine->process(in, inFrames, out, outCapFrames);
    return static_cast<jint>(written * 4);
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_reset(JNIEnv *, jobject, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine != nullptr) engine->reset();
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_release(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Engine *>(handle);
}
