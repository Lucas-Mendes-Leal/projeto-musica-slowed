#include "filters.h"

#include <algorithm>
#include <cfloat>
#include <cmath>

namespace slowcore {

namespace {
constexpr double kPi = 3.141592653589793238462643383279502884;
constexpr double kLn10 = 2.302585092994045684017991454684364208;

// Chromium: pow10(x) = fdlibm::expf(x * ln10) — a exponencial é a de float.
double pow10f(double x) { return static_cast<double>(std::exp(static_cast<float>(x * kLn10))); }

double clamp01(double v) { return std::min(1.0, std::max(0.0, v)); }

BiquadCoefficients normalized(double b0, double b1, double b2, double a0, double a1, double a2) {
    const double inv = 1 / a0;
    BiquadCoefficients c;
    c.b0 = b0 * inv;
    c.b1 = b1 * inv;
    c.b2 = b2 * inv;
    c.a1 = a1 * inv;
    c.a2 = a2 * inv;
    return c;
}
}  // namespace

namespace biquad {

BiquadCoefficients lowpass(double cutoff, double resonance) {
    cutoff = clamp01(cutoff);
    if (cutoff == 1) return normalized(1, 0, 0, 1, 0, 0);
    if (!(cutoff > 0)) return normalized(0, 0, 0, 1, 0, 0);
    resonance = pow10f(resonance / 20);
    const double theta = kPi * cutoff;
    const double alpha = std::sin(theta) / (2 * resonance);
    const double cosw = std::cos(theta);
    const double beta = (1 - cosw) / 2;
    return normalized(beta, 2 * beta, beta, 1 + alpha, -2 * cosw, 1 - alpha);
}

BiquadCoefficients highpass(double cutoff, double resonance) {
    cutoff = clamp01(cutoff);
    if (cutoff == 1) return normalized(0, 0, 0, 1, 0, 0);
    if (!(cutoff > 0)) return normalized(1, 0, 0, 1, 0, 0);
    resonance = pow10f(resonance / 20);
    const double theta = kPi * cutoff;
    const double alpha = std::sin(theta) / (2 * resonance);
    const double cosw = std::cos(theta);
    const double beta = (1 + cosw) / 2;
    return normalized(beta, -2 * beta, beta, 1 + alpha, -2 * cosw, 1 - alpha);
}

BiquadCoefficients lowShelf(double frequency, double dbGain) {
    frequency = clamp01(frequency);
    const double a = pow10f(dbGain / 40);
    if (frequency == 1) return normalized(a * a, 0, 0, 1, 0, 0);
    if (!(frequency > 0)) return normalized(1, 0, 0, 1, 0, 0);
    const double w0 = kPi * frequency;
    const double s = 1;
    const double alpha = 0.5 * std::sin(w0) * std::sqrt((a + 1 / a) * (1 / s - 1) + 2);
    const double k = std::cos(w0);
    const double k2 = 2 * std::sqrt(a) * alpha;
    const double aPlusOne = a + 1;
    const double aMinusOne = a - 1;
    return normalized(a * (aPlusOne - aMinusOne * k + k2), 2 * a * (aMinusOne - aPlusOne * k),
                      a * (aPlusOne - aMinusOne * k - k2), aPlusOne + aMinusOne * k + k2,
                      -2 * (aMinusOne + aPlusOne * k), aPlusOne + aMinusOne * k - k2);
}

BiquadCoefficients highShelf(double frequency, double dbGain) {
    frequency = clamp01(frequency);
    const double a = pow10f(dbGain / 40);
    if (frequency == 1) return normalized(1, 0, 0, 1, 0, 0);
    if (!(frequency > 0)) return normalized(a * a, 0, 0, 1, 0, 0);
    const double w0 = kPi * frequency;
    const double s = 1;
    const double alpha = 0.5 * std::sin(w0) * std::sqrt((a + 1 / a) * (1 / s - 1) + 2);
    const double k = std::cos(w0);
    const double k2 = 2 * std::sqrt(a) * alpha;
    const double aPlusOne = a + 1;
    const double aMinusOne = a - 1;
    return normalized(a * (aPlusOne + aMinusOne * k + k2), -2 * a * (aMinusOne + aPlusOne * k),
                      a * (aPlusOne + aMinusOne * k - k2), aPlusOne - aMinusOne * k + k2,
                      2 * (aMinusOne - aPlusOne * k), aPlusOne - aMinusOne * k - k2);
}

BiquadCoefficients peaking(double frequency, double q, double dbGain) {
    frequency = clamp01(frequency);
    q = std::max(0.0, q);
    const double a = pow10f(dbGain / 40);
    if (!(frequency > 0 && frequency < 1)) return normalized(1, 0, 0, 1, 0, 0);
    if (!(q > 0)) return normalized(a * a, 0, 0, 1, 0, 0);
    const double w0 = kPi * frequency;
    const double alpha = std::sin(w0) / (2 * q);
    const double k = std::cos(w0);
    return normalized(1 + alpha * a, -2 * k, 1 - alpha * a, 1 + alpha / a, -2 * k, 1 - alpha / a);
}

double normalize(float hz, double nyquist) { return static_cast<double>(hz) / nyquist; }

}  // namespace biquad

void Biquad::process(const BiquadCoefficients &c, float *data, size_t frames, size_t stride) {
    double x1 = x1_, x2 = x2_, y1 = y1_, y2 = y2_;
    const double b0 = c.b0, b1 = c.b1, b2 = c.b2, a1 = c.a1, a2 = c.a2;
    for (size_t k = 0; k < frames; ++k) {
        float *p = data + k * stride;
        const float x = *p;
        float y = static_cast<float>(b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2);
        // O Chromium renderiza com "flush to zero" ligado no processador: resultado minúsculo
        // (denormal) vira zero na hora. Fazemos igual (e evita a lentidão desses números).
        if (std::fabs(y) < FLT_MIN) y = 0.f;
        *p = y;
        x2 = x1;
        x1 = x;
        y2 = y1;
        y1 = y;
    }
    x1_ = x1;
    x2_ = x2;
    y1_ = y1;
    y2_ = y2;
}

void Biquad::flushDenormals() {
    auto flush = [](double v) { return std::fabs(static_cast<float>(v)) < FLT_MIN ? 0.0 : v; };
    x1_ = flush(x1_);
    x2_ = flush(x2_);
    y1_ = flush(y1_);
    y2_ = flush(y2_);
}

float FilterChain::lowPassQFor(float lowPassHz) {
    const double base = 0.707;  // EQ_FREQUENCIES.lowPassQ
    const double hz = static_cast<double>(lowPassHz);
    if (!std::isfinite(hz) || hz >= 1000) return static_cast<float>(base);
    const double safeHz = std::max(400.0, hz);
    const double t = (1000 - safeHz) / 600;
    // Math.round do JavaScript: arredonda o meio para cima
    return static_cast<float>(std::floor((base + t * (2.6 - base)) * 1000 + 0.5) / 1000);
}

FilterChain::FilterChain(float sampleRate) : nyquist_(0.5 * static_cast<double>(sampleRate)) { set(FilterSettings{}); }

void FilterChain::set(const FilterSettings &s) {
    settings_ = s;
    coefs_[0] = biquad::highpass(biquad::normalize(s.highPassHz, nyquist_), kHighPassQ);
    coefs_[1] = biquad::lowShelf(biquad::normalize(kLowShelfHz, nyquist_), s.bassBoostDb);
    coefs_[2] = biquad::peaking(biquad::normalize(kMidPeakingHz, nyquist_), kMidQ, s.midGainDb);
    coefs_[3] = biquad::highShelf(biquad::normalize(kHighShelfHz, nyquist_), s.trebleGainDb);
    coefs_[4] = biquad::lowpass(biquad::normalize(s.lowPassHz, nyquist_), lowPassQFor(s.lowPassHz));
}

void FilterChain::process(float *stereo, size_t frames) {
    while (frames > 0) {
        const size_t n = std::min(frames, kQuantum - quantumPos_);
        for (int f = 0; f < kFilters; ++f) {
            state_[f][0].process(coefs_[f], stereo, n, 2);
            state_[f][1].process(coefs_[f], stereo + 1, n, 2);
        }
        quantumPos_ += n;
        if (quantumPos_ == kQuantum) {
            quantumPos_ = 0;
            for (auto &filter : state_)
                for (auto &channel : filter) channel.flushDenormals();
        }
        stereo += n * 2;
        frames -= n;
    }
}

void FilterChain::reset() {
    for (auto &filter : state_)
        for (auto &channel : filter) channel.reset();
    quantumPos_ = 0;
}

}  // namespace slowcore
