// JNI da bancada N0.3: mede a cadeia em blocos e expõe um processador em fluxo para o Media3.
#include <jni.h>
#include <chrono>
#include <cmath>
#include <vector>
#include "bench_chain.h"

using namespace bench;

namespace {
struct Stream {
    Chain chain;
    std::vector<float> pending;   // estéreo intercalado
    std::vector<float> out;
    double readPos = 0;
    float rate = 1.f;
    explicit Stream(const ChainConfig &c) : chain(c), rate(c.rate) {}
};
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_slowcore_bench_NativeChain_benchBlocks(JNIEnv *env, jclass, jfloatArray jsrc, jfloat sampleRate,
        jfloat rate, jfloat irSeconds, jint partition, jboolean naiveFft, jboolean reverb, jboolean textures,
        jboolean ftz, jint block, jint totalBlocks) {
    jsize n = env->GetArrayLength(jsrc);
    std::vector<float> src(n);
    env->GetFloatArrayRegion(jsrc, 0, n, src.data());
    ChainConfig cfg;
    cfg.sampleRate = sampleRate; cfg.rate = rate; cfg.irSeconds = irSeconds; cfg.partition = partition;
    cfg.fft = naiveFft ? FftKind::Naive : FftKind::Signalsmith; cfg.reverb = reverb; cfg.textures = textures;
    uint64_t old = enableFlushToZero(ftz);
    Chain chain(cfg);
    std::vector<float> out(2 * block);
    std::vector<double> times(totalBlocks + 1);
    double readPos = 0;
    for (int b = 0; b < totalBlocks; ++b) {
        auto t0 = std::chrono::steady_clock::now();
        chain.process(src.data(), n / 2, readPos, out.data(), block);
        auto t1 = std::chrono::steady_clock::now();
        times[b] = std::chrono::duration<double, std::milli>(t1 - t0).count();
    }
    times[totalBlocks] = chain.peakOut();
#if defined(__aarch64__)
    asm volatile("msr fpcr, %0" : : "r"(old));
#endif
    jdoubleArray res = env->NewDoubleArray(totalBlocks + 1);
    env->SetDoubleArrayRegion(res, 0, totalBlocks + 1, times.data());
    return res;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_slowcore_bench_NativeChain_createStream(JNIEnv *, jclass, jfloat sampleRate, jfloat rate,
        jfloat irSeconds, jint partition, jboolean reverb, jboolean textures) {
    ChainConfig cfg;
    cfg.sampleRate = sampleRate; cfg.rate = rate; cfg.irSeconds = irSeconds; cfg.partition = partition;
    cfg.reverb = reverb; cfg.textures = textures;
    return reinterpret_cast<jlong>(new Stream(cfg));
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_bench_NativeChain_releaseStream(JNIEnv *, jclass, jlong h) {
    delete reinterpret_cast<Stream *>(h);
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_bench_NativeChain_setStreamRate(JNIEnv *, jclass, jlong h, jfloat rate) {
    auto *s = reinterpret_cast<Stream *>(h);
    s->rate = rate; s->chain.setRate(rate);
}

extern "C" JNIEXPORT void JNICALL
Java_com_slowcore_bench_NativeChain_resetStream(JNIEnv *, jclass, jlong h) {
    auto *s = reinterpret_cast<Stream *>(h);
    s->pending.clear(); s->readPos = 0;
}

// Entrada: PCM 16 bits estéreo intercalado (direct ByteBuffer). Saída: PCM 16 bits no direct ByteBuffer de saída.
// Retorna quantos bytes foram escritos. Velocidade primeiro (interpolação linear), depois os efeitos.
extern "C" JNIEXPORT jint JNICALL
Java_com_slowcore_bench_NativeChain_processStream(JNIEnv *env, jclass, jlong h, jobject inBuf, jint inPos,
        jint inBytes, jobject outBuf, jint outCapacity, jboolean ftz) {
    auto *s = reinterpret_cast<Stream *>(h);
    uint64_t old = enableFlushToZero(ftz);
    const int16_t *in = reinterpret_cast<const int16_t *>(static_cast<uint8_t *>(env->GetDirectBufferAddress(inBuf)) + inPos);
    size_t inSamples = (size_t)inBytes / 2;
    size_t base = s->pending.size();
    s->pending.resize(base + inSamples);
    for (size_t i = 0; i < inSamples; ++i) s->pending[base + i] = in[i] / 32768.f;
    size_t frames = s->pending.size() / 2;
    double avail = (double)frames - 1.0 - s->readPos;
    size_t produce = avail > 0 ? (size_t)std::ceil(avail / s->rate) : 0;
    size_t maxOut = (size_t)outCapacity / 4;
    if (produce > maxOut) produce = maxOut;
    s->out.resize(produce * 2);
    s->chain.process(s->pending.data(), frames, s->readPos, s->out.data(), produce);
    size_t drop = (size_t)s->readPos;
    if (drop > frames) drop = frames;
    s->pending.erase(s->pending.begin(), s->pending.begin() + drop * 2);
    s->readPos -= (double)drop;
    int16_t *o = static_cast<int16_t *>(env->GetDirectBufferAddress(outBuf));
    for (size_t i = 0; i < produce * 2; ++i) {
        float v = s->out[i] * 32767.f;
        o[i] = (int16_t)(v > 32767.f ? 32767 : (v < -32768.f ? -32768 : v));
    }
#if defined(__aarch64__)
    asm volatile("msr fpcr, %0" : : "r"(old));
#endif
    return (jint)(produce * 4);
}
