#include "varispeed.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace slowcore {

double Varispeed::rateFor(float speed, float detuneCents) {
    // Chromium: final = sample_rate_factor(1) * playbackRate; final *= pow(2, detune / 1200)
    double rate = 1.0 * static_cast<double>(speed);
    rate *= std::pow(2.0, static_cast<double>(detuneCents / 1200.0f));
    if (!(rate >= kMinRate)) rate = kMinRate;  // também pega NaN
    if (rate > kMaxRate) rate = kMaxRate;
    return rate;
}

Varispeed::Varispeed(size_t capacityFrames) : capacity_(std::max<size_t>(capacityFrames, 4)) {
    hist_.assign(capacity_ * 2, 0.0f);
}

void Varispeed::setRate(double rate) {
    if (!(rate >= kMinRate)) rate = kMinRate;
    if (rate > kMaxRate) rate = kMaxRate;
    rate_ = rate;
}

void Varispeed::reset() {
    histStart_ = 0;
    histFrames_ = 0;
    readPos_ = 0.0;
}

size_t Varispeed::freeFrames() const { return capacity_ - histFrames_; }

float *Varispeed::inputSlot(size_t frames) {
    if (frames > freeFrames()) compact();
    return hist_.data() + histFrames_ * 2;
}

void Varispeed::commit(size_t frames) { histFrames_ += std::min(frames, capacity_ - histFrames_); }

void Varispeed::compact() {
    // Guarda a partir de um quadro antes da leitura (a extrapolação do fim usa o anterior).
    const uint64_t read = static_cast<uint64_t>(readPos_);
    const uint64_t keepFrom = read > 0 ? read - 1 : 0;
    if (keepFrom <= histStart_) return;
    const size_t drop = static_cast<size_t>(std::min<uint64_t>(keepFrom - histStart_, histFrames_));
    if (drop == 0) return;
    std::memmove(hist_.data(), hist_.data() + drop * 2, (histFrames_ - drop) * 2 * sizeof(float));
    histFrames_ -= drop;
    histStart_ += drop;
}

size_t Varispeed::render(float *out, size_t maxFrames, bool endOfStream) {
    const uint64_t end = histStart_ + histFrames_;
    const float *src = hist_.data();
    size_t written = 0;
    while (written < maxFrames) {
        if (!(readPos_ < static_cast<double>(end))) break;  // passou do fim do que chegou
        const uint64_t i1 = static_cast<uint64_t>(readPos_);
        const double f = readPos_ - static_cast<double>(i1);
        uint64_t i2 = i1 + 1;
        if (i2 >= end) {
            // Sem a próxima amostra: só dá para seguir se ela não muda o resultado (posição
            // exata, f = 0) ou se o fluxo acabou (aí o Chromium usa a mesma amostra).
            if (!endOfStream && f != 0.0) break;
            i2 = i1;
        }
        const size_t a = static_cast<size_t>(i1 - histStart_);
        const size_t b = static_cast<size_t>(i2 - histStart_);
        for (size_t c = 0; c < 2; ++c) {
            double sample;
            if (a == b && i1 >= 1 && i1 > histStart_) {
                // fim do fluxo: extrapola a partir das duas últimas amostras
                const double s1 = src[(a - 1) * 2 + c];
                const double s2 = src[a * 2 + c];
                sample = s2 + (s2 - s1) * f;
            } else {
                const double s1 = src[a * 2 + c];
                const double s2 = src[b * 2 + c];
                sample = (1.0 - f) * s1 + f * s2;
            }
            out[written * 2 + c] = static_cast<float>(sample);
        }
        ++written;
        readPos_ += rate_;
    }
    compact();
    return written;
}

size_t Varispeed::pendingOutputFrames(size_t extraInputFrames) const {
    const double end = static_cast<double>(histStart_ + histFrames_ + extraInputFrames);
    if (!(readPos_ < end)) return 0;
    return static_cast<size_t>(std::ceil((end - readPos_) / rate_)) + 1;
}

}  // namespace slowcore
