#include "rain.h"

#include <algorithm>
#include <cmath>

namespace slowcore {

namespace {
constexpr double kPi = 3.141592653589793;
constexpr size_t kQuantum = 128;
constexpr size_t kTaps = 64;      // pontos do filtro de interpolação
constexpr size_t kPhases = 1024;  // posições entre duas amostras (erro de tempo < 1/2048 amostra)
}  // namespace

namespace rain {

double computeGain(double textureLufs, double level, double musicLufs) {
    if (!std::isfinite(level) || level <= 0) return 0.0;
    const double music = std::min(kMaxMusicLufs, std::max(kMinMusicLufs, std::isfinite(musicLufs) ? musicLufs : kInitialMusicLufs));
    const double offset = kOffsetLuAtHalf + 20 * std::log10(level / 0.5);
    const double gainDb = music + offset - textureLufs;
    return std::min(kMaxGain, std::pow(10.0, gainDb / 20));
}

double smooth(bool hasPrevious, double previous, double measured, double stepSeconds) {
    if (!hasPrevious || !std::isfinite(previous)) return measured;
    const double tau = measured > previous ? kRiseSeconds : kFallSeconds;
    return previous + (1 - std::exp(-stepSeconds / tau)) * (measured - previous);
}

std::shared_ptr<const RainTexture> makeTexture(const int16_t *pcm, size_t frames, int channels, double inRate,
                                               double outRate, double lufs) {
    auto texture = std::make_shared<RainTexture>();
    texture->lufs = lufs;
    if (pcm == nullptr || frames == 0 || channels < 1 || inRate <= 0 || outRate <= 0) return texture;
    const auto sample = [&](size_t frame, int c) { return pcm[frame * channels + (channels > 1 ? c : 0)]; };
    if (inRate == outRate) {
        texture->frames = frames;
        texture->pcm.resize(frames * 2);
        for (size_t i = 0; i < frames; ++i) {
            texture->pcm[2 * i] = sample(i, 0);
            texture->pcm[2 * i + 1] = sample(i, 1);
        }
        return texture;
    }
    // sinc com janela de Blackman, corte um pouco abaixo da metade da taxa menor; o loop é circular,
    // então a emenda continua sem degrau
    const double ratio = inRate / outRate;
    const double cutoff = 0.5 * std::min(1.0, outRate / inRate) * 0.95;  // ciclos por amostra de entrada
    std::vector<float> table(kPhases * kTaps);
    for (size_t p = 0; p < kPhases; ++p) {
        const double frac = static_cast<double>(p) / kPhases;
        double sum = 0;
        for (size_t k = 0; k < kTaps; ++k) {
            const double t = static_cast<double>(k) - (kTaps / 2 - 1) - frac;  // distância até a posição lida
            const double x = 2 * cutoff * t;
            const double sinc = x == 0 ? 1.0 : std::sin(kPi * x) / (kPi * x);
            const double w = (t + kTaps / 2.0) / kTaps;  // 0 a 1 ao longo da janela
            const double blackman = 0.42 - 0.5 * std::cos(2 * kPi * w) + 0.08 * std::cos(4 * kPi * w);
            const double h = sinc * std::max(0.0, blackman);
            table[p * kTaps + k] = static_cast<float>(h);
            sum += h;
        }
        for (size_t k = 0; k < kTaps; ++k) table[p * kTaps + k] = static_cast<float>(table[p * kTaps + k] / sum);
    }
    const size_t outFrames = static_cast<size_t>(std::llround(static_cast<double>(frames) / ratio));
    texture->frames = outFrames;
    texture->pcm.resize(outFrames * 2);
    for (size_t n = 0; n < outFrames; ++n) {
        const double position = static_cast<double>(n) * ratio;
        const auto base = static_cast<size_t>(position);
        const auto phase = std::min(kPhases - 1, static_cast<size_t>((position - static_cast<double>(base)) * kPhases + 0.5));
        const float *h = table.data() + phase * kTaps;
        for (int c = 0; c < 2; ++c) {
            double acc = 0;
            for (size_t k = 0; k < kTaps; ++k) {
                const size_t at = (base + frames + k - (kTaps / 2 - 1)) % frames;
                acc += h[k] * sample(at, c);
            }
            const double rounded = std::floor(acc + 0.5);
            texture->pcm[2 * n + c] = static_cast<int16_t>(std::clamp(rounded, -32768.0, 32767.0));
        }
    }
    return texture;
}

}  // namespace rain

// ---------------- medidor ----------------

LoudnessMeter::LoudnessMeter(float sampleRate)
    : window_(rain::kMeterWindow, 0.0f),
      scratch_(kQuantum * 2),
      interval_(static_cast<size_t>(std::llround(rain::kMeterIntervalSeconds * sampleRate))) {
    const double nyquist = 0.5 * static_cast<double>(sampleRate);
    highPass_ = biquad::highpass(biquad::normalize(38.f, nyquist), 0.5);  // Q 0,5 (em dB no passa-alta)
    shelf_ = biquad::highShelf(biquad::normalize(1500.f, nyquist), 4.0);
}

void LoudnessMeter::filter(const float *stereo, size_t frames, float *mono) {
    for (size_t at = 0; at < frames;) {
        const size_t n = std::min({frames - at, kQuantum - quantumAt_, kQuantum});
        float *s = scratch_.data();
        std::copy(stereo + at * 2, stereo + (at + n) * 2, s);
        for (int c = 0; c < 2; ++c) {
            hp_[c].process(highPass_, s + c, n, 2);
            hs_[c].process(shelf_, s + c, n, 2);
        }
        for (size_t i = 0; i < n; ++i) mono[at + i] = 0.5f * (s[2 * i] + s[2 * i + 1]);
        quantumAt_ += n;
        if (quantumAt_ == kQuantum) {
            quantumAt_ = 0;
            for (int c = 0; c < 2; ++c) {
                hp_[c].flushDenormals();
                hs_[c].flushDenormals();
            }
        }
        at += n;
    }
}

void LoudnessMeter::process(const float *stereo, size_t frames) {
    float mono[kQuantum];
    for (size_t at = 0; at < frames;) {
        const size_t n = std::min({frames - at, kQuantum, interval_ - sinceMeasure_});
        filter(stereo + at * 2, n, mono);
        for (size_t i = 0; i < n; ++i) {
            window_[windowAt_] = mono[i];
            if (++windowAt_ == window_.size()) windowAt_ = 0;
        }
        sinceMeasure_ += n;
        if (sinceMeasure_ == interval_) {
            sinceMeasure_ = 0;
            measure();
        }
        at += n;
    }
}

void LoudnessMeter::measure() {
    double sum = 0;
    for (const float v : window_) sum += static_cast<double>(v) * v;
    const double power = sum / static_cast<double>(window_.size());
    if (power < 1e-9) return;  // silêncio: fica a última medida
    // mono somado dos 2 canais ≈ +3 dB (o LUFS soma os canais)
    const double measuredNow = -0.691 + 10 * std::log10(2 * power);
    lufs_ = rain::smooth(measured_, lufs_, measuredNow, rain::kMeterIntervalSeconds);
    measured_ = true;
    updated_ = true;
}

// ---------------- camadas ----------------

RainLayers::RainLayers(float sampleRate)
    : step_(1.0 - std::exp(-1.0 / (rain::kGlideSeconds * static_cast<double>(sampleRate)))) {}

void RainLayers::setTexture(RainKind kind, std::shared_ptr<const RainTexture> texture) {
    Layer &layer = layers_[static_cast<int>(kind)];
    layer.texture = std::move(texture);
    layer.position = 0;
}

void RainLayers::setLevels(double rainLevel, double stormLevel) {
    layers_[0].level = rainLevel;
    layers_[1].level = stormLevel;
    if (rainLevel > 0 || stormLevel > 0) wanted_ = true;
}

void RainLayers::follow(const LoudnessMeter &meter) {
    const double lufs[2] = {rain::kRainLufs, rain::kStormLufs};
    for (int k = 0; k < 2; ++k) {
        Layer &layer = layers_[k];
        layer.target = meter.measured() ? rain::computeGain(lufs[k], layer.level, meter.lufs()) : 0.0;
    }
}

void RainLayers::snap() {
    for (Layer &layer : layers_) layer.gain = layer.target;
}

void RainLayers::add(float *stereo, size_t frames) {
    constexpr float kScale = 1.0f / 32768.0f;
    for (Layer &layer : layers_) {
        if (!layer.texture || layer.texture->frames == 0) continue;
        const RainTexture &t = *layer.texture;
        if (layer.gain == 0.0 && layer.target == 0.0) {
            layer.position = (layer.position + frames) % t.frames;  // o loop segue andando, como no motor web
            continue;
        }
        for (size_t i = 0; i < frames; ++i) {
            if (layer.gain != layer.target) {
                layer.gain += (layer.target - layer.gain) * step_;
                if (std::fabs(layer.gain - layer.target) < 1e-7) layer.gain = layer.target;
            }
            const float g = static_cast<float>(layer.gain) * kScale;
            stereo[2 * i] += static_cast<float>(t.pcm[2 * layer.position]) * g;
            stereo[2 * i + 1] += static_cast<float>(t.pcm[2 * layer.position + 1]) * g;
            if (++layer.position == t.frames) layer.position = 0;
        }
    }
}

}  // namespace slowcore
