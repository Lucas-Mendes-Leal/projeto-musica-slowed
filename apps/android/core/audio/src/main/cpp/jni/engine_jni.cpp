// Camada JNI fina do motor: cria, processa um bloco, zera e libera. Nada de lógica de som aqui.
#include <jni.h>

#include <limits>
#include <memory>

#include "crossfade.h"
#include "engine.h"

using slowcore::Crossfade;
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

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_finish(JNIEnv *env, jobject, jlong handle, jobject output,
                                                 jint outputCapacityBytes) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    auto *out = static_cast<int16_t *>(env->GetDirectBufferAddress(output));
    if (engine == nullptr || out == nullptr) return 0;
    slowcore::ScopedFlushToZero ftz;
    return static_cast<jint>(engine->finish(out, static_cast<size_t>(outputCapacityBytes) / 4) * 4);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_maxOutputBytes(JNIEnv *, jobject, jlong handle, jint inputBytes) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr) return 0;
    const size_t channels = static_cast<size_t>(engine->config().inputChannels);
    return static_cast<jint>(engine->maxOutputFrames(static_cast<size_t>(inputBytes) / (2 * channels)) * 4);
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_setSpeed(JNIEnv *, jobject, jlong handle, jfloat speed, jfloat detuneCents) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine != nullptr) engine->setSpeed(speed, detuneCents);
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_setInputGain(JNIEnv *, jobject, jlong handle, jfloat gain, jboolean immediate,
                                                       jdouble glideSeconds) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine != nullptr) engine->setInputGain(gain, immediate == JNI_TRUE, glideSeconds);
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_setEffects(JNIEnv *, jobject, jlong handle, jboolean active, jfloat highPassHz,
                                                     jfloat lowPassHz, jfloat bassBoostDb, jfloat midGainDb,
                                                     jfloat trebleGainDb, jdouble saturation, jint reverbRoom,
                                                     jdouble reverbWet, jboolean pan8d, jdouble pan8dRateHz,
                                                     jdouble wowFlutter, jdouble tapeHiss, jdouble rainLevel,
                                                     jdouble stormLevel) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr) return;
    slowcore::FilterSettings f;
    f.highPassHz = highPassHz;
    f.lowPassHz = lowPassHz;
    f.bassBoostDb = bassBoostDb;
    f.midGainDb = midGainDb;
    f.trebleGainDb = trebleGainDb;
    // 0 = sem reverb, 1 = sala, 2 = salão, 3 = catedral, 4 = sonho (EngineSettings.reverbRoomCode)
    const auto room = reverbRoom >= 1 && reverbRoom <= 4 ? static_cast<slowcore::ReverbRoom>(reverbRoom)
                                                         : slowcore::ReverbRoom::None;
    engine->setEffects(active == JNI_TRUE, f, saturation, room, reverbWet, pan8d == JNI_TRUE, pan8dRateHz, wowFlutter,
                       tapeHiss, rainLevel, stormLevel);
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_slowcore_core_audio_NativeEngine_readPosition(JNIEnv *, jobject, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    return engine != nullptr ? engine->readPosition() : 0.0;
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

// ---------------- N4.6c · chuva ----------------

using RainHandle = std::shared_ptr<const slowcore::RainTexture>;

extern "C" JNIEXPORT jlong JNICALL
Java_com_slowcore_core_audio_NativeEngine_createRainTexture(JNIEnv *env, jobject, jshortArray pcm, jint channels,
                                                            jint inRate, jint outRate, jdouble lufs) {
    if (pcm == nullptr) return 0;
    const jsize length = env->GetArrayLength(pcm);
    jshort *data = env->GetShortArrayElements(pcm, nullptr);
    if (data == nullptr) return 0;
    const size_t frames = channels > 0 ? static_cast<size_t>(length) / static_cast<size_t>(channels) : 0;
    auto texture = slowcore::rain::makeTexture(reinterpret_cast<const int16_t *>(data), frames, channels, inRate, outRate, lufs);
    env->ReleaseShortArrayElements(pcm, data, JNI_ABORT);
    return reinterpret_cast<jlong>(new RainHandle(std::move(texture)));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_rainTextureFrames(JNIEnv *, jobject, jlong texture) {
    auto *t = reinterpret_cast<RainHandle *>(texture);
    return t != nullptr && *t ? static_cast<jint>((*t)->frames) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_releaseRainTexture(JNIEnv *, jobject, jlong texture) {
    delete reinterpret_cast<RainHandle *>(texture);
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_setRainTexture(JNIEnv *, jobject, jlong handle, jint kind, jlong texture) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr || kind < 0 || kind > 1) return;
    auto *t = reinterpret_cast<RainHandle *>(texture);
    engine->setRainTexture(static_cast<slowcore::RainKind>(kind), t != nullptr ? *t : RainHandle());
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_slowcore_core_audio_NativeEngine_musicLoudness(JNIEnv *, jobject, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    return engine != nullptr ? engine->musicLoudness() : std::numeric_limits<double>::quiet_NaN();
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_slowcore_core_audio_NativeEngine_rainGain(JNIEnv *, jobject, jlong handle, jint kind) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr || kind < 0 || kind > 1) return 0.0;
    return engine->rainGain(static_cast<slowcore::RainKind>(kind));
}

// ---------- N4.10c: exportar ----------

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_setFixedMusicLoudness(JNIEnv *, jobject, jlong handle, jdouble lufs) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine != nullptr) engine->setFixedMusicLoudness(lufs);
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_tailFloat(JNIEnv *env, jobject, jlong handle, jobject output, jint frames) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    auto *out = static_cast<float *>(env->GetDirectBufferAddress(output));
    if (engine == nullptr || out == nullptr || frames <= 0) return;
    slowcore::ScopedFlushToZero ftz;
    engine->tailFloat(out, static_cast<size_t>(frames));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_peakGuardDelayFrames(JNIEnv *, jobject) {
    return static_cast<jint>(slowcore::PeakGuard::kDelayFrames);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_slowcore_core_audio_NativeEngine_truePeakCreate(JNIEnv *, jobject) {
    return reinterpret_cast<jlong>(new slowcore::TruePeakMeter());
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_truePeakAdd(JNIEnv *env, jobject, jlong meter, jobject stereo, jint offsetFrames,
                                                      jint frames) {
    auto *m = reinterpret_cast<slowcore::TruePeakMeter *>(meter);
    auto *in = static_cast<const float *>(env->GetDirectBufferAddress(stereo));
    if (m == nullptr || in == nullptr || frames <= 0) return;
    m->add(in + static_cast<size_t>(offsetFrames) * 2, static_cast<size_t>(frames));
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_slowcore_core_audio_NativeEngine_truePeakFinish(JNIEnv *, jobject, jlong meter) {
    auto *m = reinterpret_cast<slowcore::TruePeakMeter *>(meter);
    const float peak = m != nullptr ? m->finish() : 0.0f;
    delete m;
    return peak;
}

// ---------- N4.7c2: passagem suave ----------

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_processFloat(JNIEnv *env, jobject, jlong handle, jobject input, jint inputBytes,
                                                       jobject output, jint outputCapacityFrames) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    auto *in = static_cast<const int16_t *>(env->GetDirectBufferAddress(input));
    auto *out = static_cast<float *>(env->GetDirectBufferAddress(output));
    if (engine == nullptr || in == nullptr || out == nullptr) return 0;
    const size_t channels = static_cast<size_t>(engine->config().inputChannels);
    slowcore::ScopedFlushToZero ftz;
    return static_cast<jint>(engine->processFloat(in, static_cast<size_t>(inputBytes) / (2 * channels), out,
                                                  static_cast<size_t>(outputCapacityFrames)));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_finishFloat(JNIEnv *env, jobject, jlong handle, jobject output,
                                                      jint outputCapacityFrames) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    auto *out = static_cast<float *>(env->GetDirectBufferAddress(output));
    if (engine == nullptr || out == nullptr) return 0;
    slowcore::ScopedFlushToZero ftz;
    return static_cast<jint>(engine->finishFloat(out, static_cast<size_t>(outputCapacityFrames)));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_slowcore_core_audio_NativeEngine_crossfadeCreate(JNIEnv *env, jobject, jlong incoming, jobject head,
                                                          jint headFrames, jdouble rampFrames) {
    auto *engine = reinterpret_cast<Engine *>(incoming);
    auto *pcm = static_cast<const int16_t *>(env->GetDirectBufferAddress(head));
    if (engine == nullptr || pcm == nullptr) return 0;
    return reinterpret_cast<jlong>(new Crossfade(*engine, pcm, static_cast<size_t>(headFrames), rampFrames));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_crossfadePullHead(JNIEnv *env, jobject, jlong xf, jobject output, jint frames) {
    auto *c = reinterpret_cast<Crossfade *>(xf);
    auto *out = static_cast<float *>(env->GetDirectBufferAddress(output));
    if (c == nullptr || out == nullptr) return 0;
    slowcore::ScopedFlushToZero ftz;
    return static_cast<jint>(c->pullHead(out, static_cast<size_t>(frames)));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_core_audio_NativeEngine_crossfadeFeedHead(JNIEnv *env, jobject, jlong xf, jint frames, jobject output,
                                                            jint outputCapacityFrames) {
    auto *c = reinterpret_cast<Crossfade *>(xf);
    auto *out = static_cast<float *>(env->GetDirectBufferAddress(output));
    if (c == nullptr || out == nullptr) return 0;
    slowcore::ScopedFlushToZero ftz;
    return static_cast<jint>(c->feedHead(static_cast<size_t>(frames), out, static_cast<size_t>(outputCapacityFrames)));
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_crossfadeMix(JNIEnv *env, jobject, jlong xf, jobject outgoing, jobject incoming,
                                                       jint frames, jobject output) {
    auto *c = reinterpret_cast<Crossfade *>(xf);
    auto *a = outgoing ? static_cast<const float *>(env->GetDirectBufferAddress(outgoing)) : nullptr;
    auto *b = static_cast<const float *>(env->GetDirectBufferAddress(incoming));
    auto *out = static_cast<int16_t *>(env->GetDirectBufferAddress(output));
    if (c == nullptr || b == nullptr || out == nullptr) return;
    c->mix(a, b, static_cast<size_t>(frames), out);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_slowcore_core_audio_NativeEngine_crossfadeHeadConsumed(JNIEnv *, jobject, jlong xf) {
    auto *c = reinterpret_cast<Crossfade *>(xf);
    return c ? static_cast<jlong>(c->headConsumed()) : 0;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_slowcore_core_audio_NativeEngine_crossfadeRampDone(JNIEnv *, jobject, jlong xf) {
    auto *c = reinterpret_cast<Crossfade *>(xf);
    return c == nullptr || c->rampDone() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_core_audio_NativeEngine_crossfadeRelease(JNIEnv *, jobject, jlong xf) {
    delete reinterpret_cast<Crossfade *>(xf);
}
