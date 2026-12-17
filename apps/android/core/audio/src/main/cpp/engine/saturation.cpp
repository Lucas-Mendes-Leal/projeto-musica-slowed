#include "saturation.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace slowcore {

namespace {
constexpr double kPi = 3.141592653589793238462643383279502884;
constexpr double kTwoPi = 2 * kPi;
constexpr double kSmoothSeconds = 0.015;  // LIVE_PARAM_SMOOTH_TIME_CONSTANT do motor web
constexpr double kSnap = 1e-5;

// UpSampler::MakeKernel: sinc deslocado meia amostra com janela de Blackman.
void upKernel(float *k, size_t n) {
    const double alpha = 0.16, a0 = 0.5 * (1.0 - alpha), a1 = 0.5, a2 = 0.5 * alpha;
    const int half = static_cast<int>(n) / 2;
    const double offset = -0.5;
    for (int i = 0; i < static_cast<int>(n); ++i) {
        const double s = kPi * (i - half - offset);
        const double sinc = !s ? 1.0 : std::sin(s) / s;
        const double x = (i - offset) / static_cast<double>(n);
        const double window = a0 - a1 * std::cos(kTwoPi * x) + a2 * std::cos(kTwoPi * 2.0 * x);
        k[i] = static_cast<float>(sinc * window);
    }
}

// DownSampler::MakeReducedKernel: meia-banda de 256 pontos, só os termos ímpares.
void downKernel(float *k, size_t size) {
    const double alpha = 0.16, a0 = 0.5 * (1.0 - alpha), a1 = 0.5, a2 = 0.5 * alpha;
    const int n = static_cast<int>(size);
    const int half = n / 2;
    const double scale = 0.5;
    for (int i = 1; i < n; i += 2) {
        const double s = scale * kPi * (i - half);
        double sinc = !s ? 1.0 : std::sin(s) / s;
        sinc *= scale;
        const double x = static_cast<double>(i) / n;
        const double window = a0 - a1 * std::cos(kTwoPi * x) + a2 * std::cos(kTwoPi * 2.0 * x);
        k[(i - 1) / 2] = static_cast<float>(sinc * window);
    }
}

// Convolução direta do Chromium (vector_math::Conv): out[i] = Σ_m src[i+m] · rev[m], somando m em
// ordem, em float. O laço por fora em m deixa o compilador fazer várias saídas de uma vez sem mudar
// a ordem de cada soma.
void conv(const float *src, const float *rev, size_t taps, float *out, size_t frames) {
    std::fill(out, out + frames, 0.0f);
    for (size_t m = 0; m < taps; ++m) {
        const float k = rev[m];
        const float *s = src + m;
        for (size_t i = 0; i < frames; ++i) out[i] = out[i] + s[i] * k;
    }
}
}  // namespace

void Saturator::makeCurve(double amount, float *curve) {
    const double clamped = std::min(1.0, std::max(0.0, amount));
    const double drive = 1 + clamped * 8;
    const double norm = std::tanh(drive);
    const size_t n = kCurveSize;
    for (size_t i = 0; i < n; ++i) {
        const double x = static_cast<double>(i * 2) / static_cast<double>(n - 1) - 1;
        curve[i] = static_cast<float>(std::tanh(x * drive) / norm);
    }
}

float Saturator::curveValue(float x, const float *curve) {
    const float maxIndex = static_cast<float>(kCurveSize - 1);
    float v = (x + 1.0f) * (0.5f * maxIndex);
    v = std::min(maxIndex, std::max(0.0f, v));  // o NaN vira 0, como o índice preso do Chromium
    const int i1 = static_cast<int>(v);
    const int i2 = std::min(i1 + 1, static_cast<int>(kCurveSize - 1));
    const float f = v - static_cast<float>(i1);
    const float d = f * (curve[i2] - curve[i1]);
    return d + curve[i1];
}

Saturator::Saturator(size_t maxBlockFrames) : maxBlock_(std::max<size_t>(maxBlockFrames, 1)) {
    float k[kTaps];
    upKernel(k, kTaps);
    for (size_t m = 0; m < kTaps; ++m) upKernel_[m] = k[kTaps - 1 - m];
    downKernel(k, 2 * kTaps);
    for (size_t m = 0; m < kTaps; ++m) downKernel_[m] = k[kTaps - 1 - m];
    for (auto &ch : ch_) {
        ch.x.assign(kHistX + maxBlock_, 0.0f);
        ch.odd.assign(kHistOdd + maxBlock_, 0.0f);
    }
    in_.assign(maxBlock_, 0.0f);
    a_.assign(maxBlock_, 0.0f);
    b_.assign(maxBlock_, 0.0f);
    c_.assign(kHistOdd + maxBlock_, 0.0f);
}

void Saturator::setAmount(double amount, float sampleRate) {
    amount = std::min(1.0, std::max(0.0, amount));
    if (amount == to_) return;  // já está lá (ou indo para lá)
    // começa a cruzar do que toca agora (se já cruzava, parte do destino anterior)
    from_ = to_;
    std::memcpy(curveFrom_, curveTo_, sizeof(curveTo_));
    to_ = amount;
    if (to_ > 0.0) makeCurve(to_, curveTo_);
    fading_ = true;
    fade_ = 0.0;
    fadeStep_ = 1.0 - std::exp(-1.0 / (kSmoothSeconds * sampleRate));
}

void Saturator::reset() {
    for (auto &ch : ch_) {
        std::fill(ch.x.begin(), ch.x.end(), 0.0f);
        std::fill(ch.odd.begin(), ch.odd.end(), 0.0f);
    }
    oddValid_ = true;
    fading_ = false;
    fade_ = 1.0;
    from_ = to_;
}

// Refaz as últimas kTaps amostras do meio a partir da entrada guardada (a soma usa só kTaps entradas).
void Saturator::rebuildOddHistory(Channel &ch) {
    // odd[n0-128+j] usa x[n0-128+j-127 .. n0-128+j], que ficam a partir da posição 1 da memória
    conv(ch.x.data() + (kHistX - kHistOdd - (kTaps - 1)), upKernel_, kTaps, ch.odd.data(), kHistOdd);
}

// Um caminho completo (subir a taxa → curva → descer) para `frames` novas amostras já em ch.x.
void Saturator::path(Channel &ch, size_t frames, const float *curve, float *out) {
    // amostras do meio já curvadas, com a memória: c[j] = curva(odd[j]); o Chromium desce a taxa
    // usando a amostra do meio anterior (odd[n-1]), daí o deslocamento de uma posição.
    const size_t total = kHistOdd + frames;
    for (size_t j = 0; j < total; ++j) c_[j] = curveValue(ch.odd[j], curve);
    conv(c_.data(), downKernel_, kTaps, out, frames);
    // + 0,5 × a amostra da entrada curvada de 128 amostras atrás (o termo do meio da meia-banda)
    const float *x = ch.x.data() + kHistX - kTaps;
    for (size_t i = 0; i < frames; ++i) out[i] += 0.5f * curveValue(x[i], curve);
}

void Saturator::process(float *stereo, size_t frames) {
    while (frames > maxBlock_) {  // blocos maiores que a memória reservada: em partes
        process(stereo, maxBlock_);
        stereo += maxBlock_ * 2;
        frames -= maxBlock_;
    }
    if (frames == 0) return;
    const bool active = fading_ || to_ > 0.0;
    for (int c = 0; c < 2; ++c) {
        Channel &ch = ch_[c];
        float *x = ch.x.data() + kHistX;
        for (size_t i = 0; i < frames; ++i) x[i] = stereo[2 * i + c];
        if (active) {
            if (!oddValid_) rebuildOddHistory(ch);
            // amostras do meio novas (UpSampler, saídas ímpares): odd[n] = Σ x[n-127+m] · K
            conv(ch.x.data() + kHistX - (kTaps - 1), upKernel_, kTaps, ch.odd.data() + kHistOdd, frames);
            const bool fromOn = fading_ && from_ > 0.0;
            if (to_ > 0.0) path(ch, frames, curveTo_, a_.data());
            else std::copy(x, x + frames, a_.data());
            if (fading_) {
                if (fromOn) path(ch, frames, curveFrom_, b_.data());
                else std::copy(x, x + frames, b_.data());
                double g = fade_;
                for (size_t i = 0; i < frames; ++i) {
                    g += (1.0 - g) * fadeStep_;
                    if (1.0 - g < kSnap) g = 1.0;
                    const float w = static_cast<float>(g);
                    a_[i] = b_[i] * (1.0f - w) + a_[i] * w;
                }
                if (c == 1) {
                    fade_ = g;
                    if (g == 1.0) {
                        fading_ = false;
                        from_ = to_;
                    }
                }
            }
            for (size_t i = 0; i < frames; ++i) stereo[2 * i + c] = a_[i];
            // memória das amostras do meio: as últimas kHistOdd
            std::memmove(ch.odd.data(), ch.odd.data() + frames, kHistOdd * sizeof(float));
        }
        // memória da entrada: as últimas kHistX (sempre, para poder ligar sem estalo)
        std::memmove(ch.x.data(), ch.x.data() + frames, kHistX * sizeof(float));
    }
    oddValid_ = active;
}

}  // namespace slowcore
