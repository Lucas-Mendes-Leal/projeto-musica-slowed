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

Engine::Engine(const EngineConfig &config) : config_(config) {
    if (config_.inputChannels < 1) config_.inputChannels = 1;
    if (config_.inputChannels > 2) config_.inputChannels = 2;
    if (config_.maxBlockFrames == 0) config_.maxBlockFrames = 8192;
    work_.assign(config_.maxBlockFrames * 2, 0.0f);
}

size_t Engine::maxOutputFrames(size_t inputFrames) const { return inputFrames; }

size_t Engine::process(const int16_t *in, size_t inputFrames, int16_t *out, size_t outCapacityFrames) {
    const size_t channels = static_cast<size_t>(config_.inputChannels);
    const size_t total = std::min(inputFrames, outCapacityFrames);
    size_t done = 0;
    while (done < total) {
        const size_t frames = std::min(total - done, config_.maxBlockFrames);
        const int16_t *src = in + done * channels;
        float *w = work_.data();
        // 1) entrada → float estéreo
        if (channels == 2) {
            for (size_t i = 0; i < frames * 2; ++i) w[i] = toFloat(src[i]);
        } else {
            for (size_t i = 0; i < frames; ++i) {
                const float v = toFloat(src[i]);
                w[2 * i] = v;
                w[2 * i + 1] = v;
            }
        }
        // 2) cadeia de efeitos (N4.2 em diante)
        // 3) float → 16 bits
        int16_t *dst = out + done * 2;
        for (size_t i = 0; i < frames * 2; ++i) dst[i] = toInt16(w[i]);
        done += frames;
    }
    return done;
}

void Engine::reset() { std::fill(work_.begin(), work_.end(), 0.0f); }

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
