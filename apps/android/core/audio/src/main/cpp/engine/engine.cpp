#include "engine.h"

#include <algorithm>
#include <cmath>

#if defined(__SSE__) || defined(_M_X64) || (defined(_M_IX86_FP) && _M_IX86_FP >= 1)
#include <xmmintrin.h>
#define SLOWCORE_HAS_SSE 1
#endif

namespace slowcore {

int16_t toInt16(float x) {
    float y = std::nearbyint(x * 32768.0f);
    if (y > 32767.0f) y = 32767.0f;
    if (y < -32768.0f) y = -32768.0f;
    return static_cast<int16_t>(y);
}

static EngineConfig sanitize(EngineConfig c) {
    if (c.inputChannels < 1) c.inputChannels = 1;
    if (c.inputChannels > 2) c.inputChannels = 2;
    if (c.maxBlockFrames == 0) c.maxBlockFrames = 8192;
    return c;
}

Engine::Engine(const EngineConfig &config)
    : config_(sanitize(config)), speed_(config_.maxBlockFrames + 8) {
    work_.assign(config_.maxBlockFrames * 2, 0.0f);
}

void Engine::setSpeed(float speed, float detuneCents) { speed_.setRate(Varispeed::rateFor(speed, detuneCents)); }

size_t Engine::maxOutputFrames(size_t inputFrames) const { return speed_.pendingOutputFrames(inputFrames) + 1; }

size_t Engine::drain(int16_t *out, size_t outCapacityFrames, bool endOfStream) {
    size_t written = 0;
    while (written < outCapacityFrames) {
        float *w = work_.data();
        const size_t n = speed_.render(w, std::min(outCapacityFrames - written, config_.maxBlockFrames), endOfStream);
        if (n == 0) break;
        // 2) demais efeitos da cadeia (N4.3 em diante), no bloco w[0 .. n)
        int16_t *dst = out + written * 2;
        for (size_t i = 0; i < n * 2; ++i) dst[i] = toInt16(w[i]);
        written += n;
    }
    return written;
}

size_t Engine::process(const int16_t *in, size_t inputFrames, int16_t *out, size_t outCapacityFrames) {
    const size_t channels = static_cast<size_t>(config_.inputChannels);
    size_t consumed = 0;
    size_t written = 0;
    for (;;) {
        written += drain(out + written * 2, outCapacityFrames - written, false);
        if (consumed == inputFrames) break;
        const size_t frames = std::min({inputFrames - consumed, speed_.freeFrames(), config_.maxBlockFrames});
        if (frames == 0) break;  // saída cheia e entrada guardada no limite
        // 1) entrada → float estéreo, direto na fila da velocidade
        const int16_t *src = in + consumed * channels;
        float *w = speed_.inputSlot(frames);
        if (channels == 2) {
            for (size_t i = 0; i < frames * 2; ++i) w[i] = toFloat(src[i]);
        } else {
            for (size_t i = 0; i < frames; ++i) {
                const float v = toFloat(src[i]);
                w[2 * i] = v;
                w[2 * i + 1] = v;
            }
        }
        speed_.commit(frames);
        consumed += frames;
    }
    return written;
}

size_t Engine::finish(int16_t *out, size_t outCapacityFrames) { return drain(out, outCapacityFrames, true); }

void Engine::reset() {
    speed_.reset();
    std::fill(work_.begin(), work_.end(), 0.0f);
}

ScopedFlushToZero::ScopedFlushToZero() {
#if defined(__aarch64__)
    uint64_t fpcr;
    asm volatile("mrs %0, fpcr" : "=r"(fpcr));
    saved_ = fpcr;
    asm volatile("msr fpcr, %0" : : "r"(fpcr | (1ull << 24)));
#elif defined(SLOWCORE_HAS_SSE)
    saved_ = _mm_getcsr();
    _mm_setcsr(static_cast<unsigned int>(saved_) | 0x8040u);  // FTZ + DAZ
#endif
}

ScopedFlushToZero::~ScopedFlushToZero() {
#if defined(__aarch64__)
    asm volatile("msr fpcr, %0" : : "r"(saved_));
#elif defined(SLOWCORE_HAS_SSE)
    _mm_setcsr(static_cast<unsigned int>(saved_));
#endif
}

}  // namespace slowcore
