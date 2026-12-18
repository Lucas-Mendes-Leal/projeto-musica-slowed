#include "pan8d.h"

#include <algorithm>
#include <cmath>

namespace slowcore {

namespace {
constexpr double kPi = 3.141592653589793;
constexpr double kPiOverTwo = kPi / 2;
constexpr double kSnap = 1e-5;

double glide(double current, double target, double step) {
    const double next = current + (target - current) * step;
    return std::fabs(next - target) < kSnap ? target : next;
}
}  // namespace

Pan8D::Pan8D(float sampleRate)
    : sampleRate_(sampleRate), step_(1.0 - std::exp(-1.0 / (kSmoothSeconds * static_cast<double>(sampleRate)))) {}

void Pan8D::set(double rateHz, double depth) {
    rateTarget_ = rateHz;
    depthTarget_ = depth;
}

void Pan8D::snap() {
    rate_ = rateTarget_;
    depth_ = depthTarget_;
}

void Pan8D::reset() { phase_ = 0.0; }

void Pan8D::advance(size_t frames) {
    for (size_t i = 0; i < frames && (rate_ != rateTarget_ || depth_ != depthTarget_); ++i) {
        rate_ = glide(rate_, rateTarget_, step_);
        depth_ = glide(depth_, depthTarget_, step_);
    }
    phase_ = std::fmod(phase_ + static_cast<double>(frames) * rate_ / sampleRate_, 1.0);
}

void Pan8D::process(float *stereo, size_t frames) {
    const bool gliding = rate_ != rateTarget_ || depth_ != depthTarget_;
    if (!gliding && depth_ == 0.0) {
        // parado no centro: o som passa igual; o oscilador continua andando
        phase_ = std::fmod(phase_ + static_cast<double>(frames) * rate_ / sampleRate_, 1.0);
        return;
    }
    for (size_t i = 0; i < frames; ++i) {
        if (gliding) {
            rate_ = glide(rate_, rateTarget_, step_);
            depth_ = glide(depth_, depthTarget_, step_);
        }
        // oscilador (float) × ganho (float) = valor do pan, como os nós do Web Audio
        const float lfo = static_cast<float>(std::sin(2 * kPi * phase_));
        const float panValue = lfo * static_cast<float>(depth_);
        phase_ += rate_ / sampleRate_;
        if (phase_ >= 1.0) phase_ -= 1.0;
        const double pan = std::clamp(static_cast<double>(panValue), -1.0, 1.0);
        const double radian = (pan <= 0 ? pan + 1 : pan) * kPiOverTwo;
        const double gainL = std::cos(radian), gainR = std::sin(radian);
        const float inL = stereo[2 * i], inR = stereo[2 * i + 1];
        if (pan <= 0) {
            stereo[2 * i] = static_cast<float>(inL + inR * gainL);
            stereo[2 * i + 1] = static_cast<float>(inR * gainR);
        } else {
            stereo[2 * i] = static_cast<float>(inL * gainL);
            stereo[2 * i + 1] = static_cast<float>(inR + inL * gainR);
        }
    }
}

}  // namespace slowcore
