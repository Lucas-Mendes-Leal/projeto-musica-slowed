#include "tape.h"

#include <algorithm>
#include <cmath>

namespace slowcore {

namespace {
constexpr double kPi = 3.141592653589793;
constexpr size_t kQuantum = 128;

double glide(double current, double target, double step, double snapBelow) {
    const double next = current + (target - current) * step;
    return std::fabs(next - target) < snapBelow ? target : next;
}

double stepFor(double seconds, float sampleRate) {
    return 1.0 - std::exp(-1.0 / (seconds * static_cast<double>(sampleRate)));
}
}  // namespace

// ---------------- wow/flutter ----------------

Tape::Tape(float sampleRate) : sampleRate_(sampleRate), step_(stepFor(kSmoothSeconds, sampleRate)) {
    // BufferLengthForDelay do Chromium: um bloco de 128 + o atraso máximo arredondado para cima
    const size_t length = kQuantum + static_cast<size_t>(std::ceil(kMaxDelaySeconds * sampleRate));
    left_.assign(length, 0.0f);
    right_.assign(length, 0.0f);
}

void Tape::setAmount(double wowFlutter, bool keepDelay) {
    if (wowFlutter > 0 || keepDelay) {
        depthTarget_ = wowFlutter;
        mixTarget_ = 1.0;
    } else {
        mixTarget_ = 0.0;  // a profundidade fica enquanto o atraso sai do caminho
    }
}

void Tape::snap() {
    mix_ = mixTarget_;
    if (mixTarget_ > 0) depth_ = depthTarget_;
}

void Tape::reset() {
    std::fill(left_.begin(), left_.end(), 0.0f);
    std::fill(right_.begin(), right_.end(), 0.0f);
    write_ = 0;
    wowPhase_ = flutterPhase_ = 0.0;
}

void Tape::feed(const float *stereo, size_t frames) {
    const size_t length = left_.size();
    for (size_t i = 0; i < frames; ++i) {
        left_[write_] = stereo[2 * i];
        right_[write_] = stereo[2 * i + 1];
        if (++write_ == length) write_ = 0;
    }
}

float Tape::readDelayed(const std::vector<float> &ring, size_t index1, size_t index2, float factor) {
    const float s1 = ring[index1], s2 = ring[index2];
    return s1 + factor * (s2 - s1);
}

void Tape::process(float *stereo, size_t frames) {
    if (mix_ == 0.0 && mixTarget_ == 0.0) {
        feed(stereo, frames);
        return;
    }
    const size_t length = left_.size();
    const float bufferLength = static_cast<float>(length);
    const float maxDelay = static_cast<float>(kMaxDelaySeconds);
    for (size_t i = 0; i < frames; ++i) {
        const float inL = stereo[2 * i], inR = stereo[2 * i + 1];
        left_[write_] = inL;
        right_[write_] = inR;
        if (mix_ != mixTarget_) mix_ = glide(mix_, mixTarget_, step_, 1e-5);
        if (depth_ != depthTarget_) depth_ = glide(depth_, depthTarget_, step_, 1e-7);
        // delayTime do motor web: 0,012 + seno lento × (wow × 4,6 ms) + seno rápido × (wow × 0,073 ms),
        // cada nó em float, somados na ordem em que foram ligados
        const float wow = static_cast<float>(std::sin(2 * kPi * wowPhase_)) *
                          static_cast<float>(depth_ * kWowDepthSeconds);
        const float flutter = static_cast<float>(std::sin(2 * kPi * flutterPhase_)) *
                              static_cast<float>(depth_ * kFlutterDepthSeconds);
        const float delayTime = std::clamp(static_cast<float>(kBaseDelaySeconds) + wow + flutter, 0.0f, maxDelay);
        wowPhase_ += kWowHz / sampleRate_;
        if (wowPhase_ >= 1.0) wowPhase_ -= 1.0;
        flutterPhase_ += kFlutterHz / sampleRate_;
        if (flutterPhase_ >= 1.0) flutterPhase_ -= 1.0;
        // Delay::ProcessARateVector (SSE2/NEON): tudo em float
        const float desired = delayTime * sampleRate_;
        float readPosition = static_cast<float>(write_) + (bufferLength - desired);
        if (readPosition >= bufferLength) readPosition -= bufferLength;
        size_t index1 = static_cast<size_t>(static_cast<int>(readPosition));
        if (index1 >= length) index1 -= length;
        size_t index2 = index1 + 1;
        if (index2 >= length) index2 -= length;
        const float factor = readPosition - static_cast<float>(index1);
        const float outL = readDelayed(left_, index1, index2, factor);
        const float outR = readDelayed(right_, index1, index2, factor);
        if (++write_ == length) write_ = 0;
        if (mix_ == 1.0) {
            stereo[2 * i] = outL;
            stereo[2 * i + 1] = outR;
        } else {
            const float d = static_cast<float>(mix_), u = static_cast<float>(1.0 - mix_);
            stereo[2 * i] = inL * u + outL * d;
            stereo[2 * i + 1] = inR * u + outR * d;
        }
    }
}

// ---------------- chiado ----------------

TapeHiss::TapeHiss(float sampleRate)
    : loopFrames_(std::max<size_t>(1, static_cast<size_t>(std::llround(sampleRate * kLoopSeconds)))),
      nyquist_(0.5 * static_cast<double>(sampleRate)),
      step_(stepFor(kGlideSeconds, sampleRate)) {
    // BiquadFilterNode com o Q padrão (1, em dB no passa-alta e no passa-baixa)
    highPass_ = biquad::highpass(biquad::normalize(kHighPassHz, nyquist_), 1.0);
    lowPass_ = biquad::lowpass(biquad::normalize(kLowPassHz, nyquist_), 1.0);
    noise_.assign(kQuantum * 2, 0.0f);
}

double TapeHiss::nextRandom(uint32_t &state) {
    state += 0x6d2b79f5u;
    uint32_t t = state;
    t = (t ^ (t >> 15)) * (t | 1u);
    t ^= t + (t ^ (t >> 7)) * (t | 61u);
    return static_cast<double>(t ^ (t >> 14)) / 4294967296.0;
}

void TapeHiss::setLevel(double tapeHiss) { target_ = std::max(0.0, tapeHiss) * kMaxGain; }

void TapeHiss::snap() { gain_ = target_; }

void TapeHiss::fill(float *noise, size_t frames) {
    for (size_t i = 0; i < frames; ++i) {
        // generateHissSamples: esquerda e direita sorteadas em seguida, × 0,43; o loop recomeça igual
        noise[2 * i] = static_cast<float>((nextRandom(state_) * 2 - 1) * 0.43);
        noise[2 * i + 1] = static_cast<float>((nextRandom(state_) * 2 - 1) * 0.43);
        if (++position_ == loopFrames_) {
            position_ = 0;
            state_ = kSeed;
        }
    }
}

void TapeHiss::add(float *stereo, size_t frames) {
    if (idle()) return;
    for (size_t at = 0; at < frames;) {
        // em pedaços que não passam do fim de um bloco de 128 (o Chromium limpa os filtros ali)
        const size_t n = std::min(frames - at, kQuantum - quantumAt_);
        float *noise = noise_.data();
        fill(noise, n);
        for (int c = 0; c < 2; ++c) {
            hp_[c].process(highPass_, noise + c, n, 2);
            lp_[c].process(lowPass_, noise + c, n, 2);
        }
        float *out = stereo + at * 2;
        if (gain_ == target_) {
            const float g = static_cast<float>(gain_);
            for (size_t i = 0; i < n * 2; ++i) out[i] += noise[i] * g;
        } else {
            for (size_t i = 0; i < n; ++i) {
                gain_ = glide(gain_, target_, step_, 1e-9);
                const float g = static_cast<float>(gain_);
                out[2 * i] += noise[2 * i] * g;
                out[2 * i + 1] += noise[2 * i + 1] * g;
            }
        }
        quantumAt_ += n;
        if (quantumAt_ == kQuantum) {
            quantumAt_ = 0;
            for (int c = 0; c < 2; ++c) {
                hp_[c].flushDenormals();
                lp_[c].flushDenormals();
            }
        }
        at += n;
    }
}

}  // namespace slowcore
