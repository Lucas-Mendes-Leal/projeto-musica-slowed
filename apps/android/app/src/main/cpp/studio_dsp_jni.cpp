// Ponte JNI do motor nativo (com.slowcore.studio.dsp.StudioDsp).
#include <jni.h>

#include <new>

#include "studio_dsp.h"

namespace {
slowcore::StudioProcessor *from(jlong handle) { return reinterpret_cast<slowcore::StudioProcessor *>(handle); }
}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_slowcore_studio_dsp_StudioDsp_nativeCreate(
    JNIEnv *, jclass, jint sampleRate, jint channels, jint maxFrames, jint blockMs, jint intervalMs) {
    if (sampleRate < 8000 || sampleRate > 192000 || channels < 1 || channels > 2) return 0;
    if (blockMs < 0 || blockMs > 500 || intervalMs < 0 || intervalMs > blockMs) return 0;
    auto *processor = new (std::nothrow) slowcore::StudioProcessor(sampleRate, channels, maxFrames, blockMs, intervalMs);
    return reinterpret_cast<jlong>(processor);
}

JNIEXPORT void JNICALL
Java_com_slowcore_studio_dsp_StudioDsp_nativeRelease(JNIEnv *, jclass, jlong handle) {
    delete from(handle);
}

JNIEXPORT void JNICALL
Java_com_slowcore_studio_dsp_StudioDsp_nativeSetPitch(JNIEnv *, jclass, jlong handle, jfloat semitones) {
    if (handle != 0) from(handle)->setPitchSemitones(semitones);
}

JNIEXPORT void JNICALL
Java_com_slowcore_studio_dsp_StudioDsp_nativeSetGainDb(JNIEnv *, jclass, jlong handle, jfloat gainDb) {
    if (handle != 0) from(handle)->setGainDb(gainDb);
}

JNIEXPORT void JNICALL
Java_com_slowcore_studio_dsp_StudioDsp_nativeSetLowPassHz(JNIEnv *, jclass, jlong handle, jfloat hz) {
    if (handle != 0) from(handle)->setLowPassHz(hz);
}

JNIEXPORT jint JNICALL
Java_com_slowcore_studio_dsp_StudioDsp_nativeLatencyFrames(JNIEnv *, jclass, jlong handle) {
    return handle == 0 ? 0 : from(handle)->latencyFrames();
}

JNIEXPORT jint JNICALL
Java_com_slowcore_studio_dsp_StudioDsp_nativeProcess(JNIEnv *env, jclass, jlong handle, jshortArray buffer, jint length) {
    if (handle == 0 || buffer == nullptr) return 0;
    auto *processor = from(handle);
    const jsize size = env->GetArrayLength(buffer);
    if (length < 0 || length > size) return 0;
    const int frames = length / processor->channels();
    auto *samples = static_cast<jshort *>(env->GetPrimitiveArrayCritical(buffer, nullptr));
    if (samples == nullptr) return 0;
    processor->process(reinterpret_cast<int16_t *>(samples), frames);
    env->ReleasePrimitiveArrayCritical(buffer, samples, 0);
    return frames * processor->channels();
}

}  // extern "C"
