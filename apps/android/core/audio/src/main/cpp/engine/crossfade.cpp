#include "crossfade.h"

#include <algorithm>

namespace slowcore {

Crossfade::Crossfade(Engine &incoming, const int16_t *head, size_t headFrames, double rampFrames)
    : incoming_(incoming),
      head_(head),
      headFrames_(head ? headFrames : 0),
      channels_(static_cast<size_t>(incoming.config().inputChannels)),
      rampFrames_(rampFrames > 0.0 ? rampFrames : 0.0) {}

size_t Crossfade::pullHead(float *out, size_t frames) {
    size_t used = 0;
    const size_t got = incoming_.pullFloat(head_ + consumed_ * channels_, headFrames_ - consumed_, used, out, frames);
    consumed_ += used;
    std::fill(out + got * 2, out + frames * 2, 0.0f);
    return got;
}

size_t Crossfade::feedHead(size_t frames, float *out, size_t outCapacityFrames) {
    const size_t n = std::min(frames, headFrames_ - consumed_);
    const size_t written = incoming_.processFloat(head_ + consumed_ * channels_, n, out, outCapacityFrames);
    consumed_ += n;
    return written;
}

float Crossfade::incomingGain() const {
    if (elapsed_ >= rampFrames_) return 1.0f;
    return static_cast<float>(elapsed_ / rampFrames_);
}

void Crossfade::mixFloat(const float *outgoing, const float *incoming, size_t frames, float *out) {
    for (size_t i = 0; i < frames; ++i) {
        // como o linearRampToValueAtTime: o valor em cada quadro é a reta entre o começo e o fim
        const double x = elapsed_ >= rampFrames_ ? 1.0 : elapsed_ / rampFrames_;
        const float up = static_cast<float>(x);
        const float down = static_cast<float>(1.0 - x);
        for (size_t c = 0; c < 2; ++c) {
            const float b = incoming[2 * i + c] * up;
            out[2 * i + c] = outgoing ? outgoing[2 * i + c] * down + b : b;
        }
        elapsed_ += 1.0;
    }
    guard_.process(out, frames);
}

void Crossfade::mix(const float *outgoing, const float *incoming, size_t frames, int16_t *out) {
    if (work_.size() < frames * 2) work_.resize(frames * 2);  // só cresce (blocos do mesmo tamanho não alocam)
    float *w = work_.data();
    mixFloat(outgoing, incoming, frames, w);
    for (size_t i = 0; i < frames * 2; ++i) out[i] = toInt16(w[i]);
}

}  // namespace slowcore
