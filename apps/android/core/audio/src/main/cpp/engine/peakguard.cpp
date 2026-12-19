#include "peakguard.h"

#include <algorithm>
#include <cmath>

#if defined(__aarch64__)
#include <arm_neon.h>
#elif defined(__SSE__) || defined(_M_X64)
#include <xmmintrin.h>
#endif

namespace slowcore {

namespace {
// Quatro números de uma vez, com as instruções do celular, do PC ou sem nenhuma: as mesmas contas na mesma
// ordem, então o resultado é igual nos três. A trava faz isto a cada quadro com som alto, e o
// compilador sozinho gastava quase tudo arrumando os dados.
#if defined(__aarch64__)
using Four = float32x4_t;
inline Four zeros() { return vdupq_n_f32(0); }
inline Four load(const float *p) { return vld1q_f32(p); }
inline Four loadMirrored(const float *p) {
    const Four v = vrev64q_f32(vld1q_f32(p));
    return vextq_f32(v, v, 2);
}
inline Four add(Four a, Four b) { return vaddq_f32(a, b); }
inline Four sub(Four a, Four b) { return vsubq_f32(a, b); }
inline Four mul(Four a, Four b) { return vmulq_f32(a, b); }
inline void store(float *p, Four v) { vst1q_f32(p, v); }
#elif defined(__SSE__) || defined(_M_X64)
using Four = __m128;
inline Four zeros() { return _mm_setzero_ps(); }
inline Four load(const float *p) { return _mm_loadu_ps(p); }
inline Four loadMirrored(const float *p) {
    const Four v = _mm_loadu_ps(p);
    return _mm_shuffle_ps(v, v, _MM_SHUFFLE(0, 1, 2, 3));
}
inline Four add(Four a, Four b) { return _mm_add_ps(a, b); }
inline Four sub(Four a, Four b) { return _mm_sub_ps(a, b); }
inline Four mul(Four a, Four b) { return _mm_mul_ps(a, b); }
inline void store(float *p, Four v) { _mm_storeu_ps(p, v); }
#else
struct Four { float v[4]; };
inline Four zeros() { return {{0, 0, 0, 0}}; }
inline Four load(const float *p) { return {{p[0], p[1], p[2], p[3]}}; }
inline Four loadMirrored(const float *p) { return {{p[3], p[2], p[1], p[0]}}; }
inline Four add(Four a, Four b) { for (int i = 0; i < 4; ++i) a.v[i] += b.v[i]; return a; }
inline Four sub(Four a, Four b) { for (int i = 0; i < 4; ++i) a.v[i] -= b.v[i]; return a; }
inline Four mul(Four a, Four b) { for (int i = 0; i < 4; ++i) a.v[i] *= b.v[i]; return a; }
inline void store(float *p, Four v) { for (int i = 0; i < 4; ++i) p[i] = v.v[i]; }
#endif
inline float magnitude(Four x) {
    float v[4];
    store(v, x);
    return std::fabs((v[0] + v[1]) + (v[2] + v[3]));
}
}  // namespace

PeakGuard::PeakGuard(float sampleRate)
    : ceiling_(static_cast<float>(std::pow(10.0, kCeilingDb / 20))),
      release_(static_cast<float>(1.0 - std::exp(-1.0 / (kReleaseSeconds * sampleRate)))) {
    constexpr double kPi = 3.141592653589793;
    constexpr int kHalf = static_cast<int>(kTaps) / 2;
    // seno cardinal com janela de Hann nos pontos a 1/4, 1/2 e 3/4 do caminho; a soma dos pesos é 1
    std::array<std::array<double, kTaps>, 3> h{};
    double most = 1;
    for (size_t p = 0; p < h.size(); ++p) {
        double sum = 0, absSum = 0;
        for (int k = 0; k < static_cast<int>(kTaps); ++k) {
            const double t = (k - kHalf + 1) - (static_cast<double>(p) + 1) / 4;
            h[p][k] = std::sin(kPi * t) / (kPi * t) * (0.5 + 0.5 * std::cos(kPi * t / kHalf));
            sum += h[p][k];
        }
        for (double &v : h[p]) {
            v /= sum;
            absSum += std::fabs(v);
        }
        most = std::max(most, absSum);
    }
    for (size_t k = 0; k < kTaps / 2; ++k) {
        const double near = h[0][k], mirrored = h[0][kTaps - 1 - k];
        middle_[k] = static_cast<float>(h[1][k]);
        even_[k] = static_cast<float>((near + mirrored) / 2);
        odd_[k] = static_cast<float>((near - mirrored) / 2);
    }
    quiet_ = static_cast<float>(ceiling_ / most * 0.9999);
    reset();
}

void PeakGuard::reset() {
    for (auto &r : ring_) r.fill(0.0f);
    need_.fill(1.0f);
    ramp_.fill(1.0f);
    rampSum_ = kRampFrames;
    envelope_ = lowest_ = 1;
    at_ = loudLeft_ = lowestLeft_ = rampLeft_ = 0;
    zeroRun_ = kRing;
}

/**
 * O maior valor entre as duas amostras do meio de `x` (com a primeira delas junto). O ponto do meio pesa igual
 * os dois lados, e o de 1/4 é o espelho do de 3/4: somando e subtraindo as amostras espelhadas, metade das
 * contas some (dos dois pontos espelhados, o maior é |E| + |O|).
 */
float PeakGuard::peakBetween(const float *x) const {
    constexpr size_t kPairs = kTaps / 2;
    Four m = zeros(), e = zeros(), o = zeros();
    for (size_t k = 0; k < kPairs; k += 4) {
        const Four a = load(x + k), b = loadMirrored(x + kTaps - 4 - k);
        const Four sum = add(a, b), diff = sub(a, b);
        m = add(m, mul(load(&middle_[k]), sum));
        e = add(e, mul(load(&even_[k]), sum));
        o = add(o, mul(load(&odd_[k]), diff));
    }
    return std::max({std::fabs(x[kPairs - 1]), magnitude(m), magnitude(e) + magnitude(o)});
}

/** O menor volume pedido nos últimos 66 quadros; só procura de novo quando o menor de todos sai da janela. */
void PeakGuard::updateLowest(float need) {
    need_[at_ & kMask] = need;
    if (need < 1.0f && need <= lowest_) {
        lowest_ = need;
        lowestLeft_ = kHoldFrames;
    } else if (lowestLeft_ > 0 && --lowestLeft_ == 0) {
        lowest_ = 1.0f;
        for (size_t age = 0; age < kHoldFrames; ++age) {
            const float v = need_[(at_ - age) & kMask];
            if (v < lowest_) {
                lowest_ = v;
                lowestLeft_ = kHoldFrames - age;
            }
        }
    }
}

/** Desce na hora, volta em ~50 ms e passa pela média de 64 quadros: o volume nunca dá um salto. */
float PeakGuard::nextGain(float need) {
    updateLowest(need);
    if (lowestLeft_ == 0 && envelope_ == 1.0f && rampLeft_ == 0) return 1.0f;
    envelope_ = lowest_ < envelope_ ? lowest_ : std::min(lowest_, envelope_ + (1.0001f - envelope_) * release_);
    float &oldest = ramp_[at_ % kRampFrames];
    // somar e tirar não acumula erro: 64 números float cabem inteiros num double
    rampSum_ += static_cast<double>(envelope_) - oldest;
    oldest = envelope_;
    // só para quando a média inteira já é 1
    if (envelope_ < 1.0f) rampLeft_ = kRampFrames;
    else if (rampLeft_ > 0) --rampLeft_;
    return static_cast<float>(rampSum_ / kRampFrames);
}

void PeakGuard::processAll(float *s, size_t frames) {
    for (size_t i = 0; i < frames; ++i, s += 2) {
        const size_t w = at_ & kMask;
        const float loudest = std::max(std::fabs(s[0]), std::fabs(s[1]));
        zeroRun_ = loudest == 0.0f ? std::min(zeroRun_ + 1, kRing) : 0;
        if (loudest > quiet_) loudLeft_ = kTaps;
        for (size_t c = 0; c < 2; ++c) ring_[c][w] = ring_[c][w + kRing] = s[c];
        float need = 1.0f;
        if (loudLeft_ > 0) {
            --loudLeft_;
            const size_t first = w + kRing + 1 - kTaps;
            const float peak = std::max(peakBetween(&ring_[0][first]), peakBetween(&ring_[1][first]));
            if (peak > ceiling_) need = ceiling_ / peak;
        }
        const float g = nextGain(need);
        const size_t out = (at_ - kDelayFrames) & kMask;
        s[0] = ring_[0][out] * g;
        s[1] = ring_[1][out] * g;
        ++at_;
    }
}

void PeakGuard::process(float *stereo, size_t frames) {
    if (resting() && std::all_of(stereo, stereo + frames * 2, [](float v) { return v == 0.0f; })) return;
    processAll(stereo, frames);
}

}  // namespace slowcore
