#include "studio_dsp.h"

#include <algorithm>
#include <cmath>

namespace slowcore {

namespace {
constexpr float kMinSemitones = -12.0f;
constexpr float kMaxSemitones = 12.0f;
constexpr float kBypassSemitones = 0.01f;
constexpr float kMinGainDb = -12.0f;
constexpr float kMaxGainDb = 12.0f;
constexpr float kCeilingDb = -1.0f;
constexpr float kReleaseMs = 80.0f;
// Acima disto o Stretch trata o som como ruído (chimbal, "s"), sem o brilho metálico (5C.4.4)
constexpr float kTonalityLimitHz = 8000.0f;

float dbToLinear(float db) { return std::pow(10.0f, db / 20.0f); }
}  // namespace

void PeakLimiter::setup(float sampleRate, float ceilingDb, float releaseMs) {
    ceiling_ = dbToLinear(ceilingDb);
    releaseCoef_ = std::exp(-1.0f / (releaseMs * 0.001f * sampleRate));
    gain_ = 1.0f;
}

void PeakLimiter::process(float **channels, int numChannels, int frames) {
    for (int i = 0; i < frames; ++i) {
        float peak = 0.0f;
        for (int c = 0; c < numChannels; ++c) peak = std::max(peak, std::fabs(channels[c][i]));
        const float target = peak > ceiling_ ? ceiling_ / peak : 1.0f;
        // ataque instantâneo; volta devagar (sem "bombar")
        gain_ = target < gain_ ? target : target + (gain_ - target) * releaseCoef_;
        for (int c = 0; c < numChannels; ++c) channels[c][i] *= gain_;
    }
}

StudioProcessor::StudioProcessor(int sampleRate, int channels, int maxFrames, int blockMs, int intervalMs)
    : sampleRate_(sampleRate), channels_(channels), maxFrames_(std::max(64, maxFrames)) {
    if (blockMs > 0 && intervalMs > 0 && intervalMs < blockMs) {
        // blocos próprios (ex.: 60/15 ms): menos atraso, cálculo dividido entre os blocos
        stretch_.configure(channels_, sampleRate_ * blockMs / 1000, sampleRate_ * intervalMs / 1000, true);
    } else {
        // preset "mais barato" do Signalsmith: blocos de 100 ms, cabe folgado num celular simples
        stretch_.presetCheaper(channels_, static_cast<float>(sampleRate_));
    }
    limiter_.setup(static_cast<float>(sampleRate_), kCeilingDb, kReleaseMs);
    input_.assign(channels_, std::vector<float>(maxFrames_));
    output_.assign(channels_, std::vector<float>(maxFrames_));
    for (int c = 0; c < channels_; ++c) {
        inputPtrs_.push_back(input_[c].data());
        outputPtrs_.push_back(output_[c].data());
    }
}

void LowPass::setup(float sampleRate, float cutoffHz) {
    const float nyquist = sampleRate * 0.5f;
    const float fc = std::min(std::max(cutoffHz, 20.0f), nyquist * 0.95f);
    const float w0 = 2.0f * static_cast<float>(M_PI) * fc / sampleRate;
    const float alpha = std::sin(w0) / (2.0f * 0.70710678f);
    const float cosw = std::cos(w0);
    const float a0 = 1.0f + alpha;
    b0_ = (1.0f - cosw) * 0.5f / a0;
    b1_ = (1.0f - cosw) / a0;
    b2_ = b0_;
    a1_ = -2.0f * cosw / a0;
    a2_ = (1.0f - alpha) / a0;
}

void LowPass::reset() {
    z1_[0] = z1_[1] = z2_[0] = z2_[1] = 0.0f;
}

void LowPass::process(float **channels, int numChannels, int frames) {
    for (int c = 0; c < numChannels && c < 2; ++c) {
        float *x = channels[c];
        float z1 = z1_[c], z2 = z2_[c];
        for (int i = 0; i < frames; ++i) {
            const float in = x[i];
            const float out = b0_ * in + z1;  // forma direta II transposta
            z1 = b1_ * in - a1_ * out + z2;
            z2 = b2_ * in - a2_ * out;
            x[i] = out;
        }
        z1_[c] = z1;
        z2_[c] = z2;
    }
}

void StudioProcessor::setLowPassHz(float hz) {
    targetLowPassHz_.store(std::isfinite(hz) && hz > 0.0f ? hz : 0.0f);
}

void StudioProcessor::setPitchSemitones(float semitones) {
    if (!std::isfinite(semitones)) semitones = 0.0f;
    targetSemitones_.store(std::clamp(semitones, kMinSemitones, kMaxSemitones));
}

void StudioProcessor::setGainDb(float gainDb) {
    if (!std::isfinite(gainDb)) gainDb = 0.0f;
    targetGainDb_.store(std::clamp(gainDb, kMinGainDb, kMaxGainDb));
}

int StudioProcessor::latencyFrames() const {
    return stretchActive_ ? stretch_.inputLatency() + stretch_.outputLatency() : 0;
}

int StudioProcessor::process(int16_t *interleaved, int frames) {
    int done = 0;
    while (done < frames) {
        const int chunk = std::min(frames - done, maxFrames_);
        processChunk(interleaved + static_cast<size_t>(done) * channels_, chunk);
        done += chunk;
    }
    return frames;
}

void StudioProcessor::processChunk(int16_t *interleaved, int frames) {
    constexpr float kScale = 1.0f / 32768.0f;
    for (int i = 0; i < frames; ++i) {
        for (int c = 0; c < channels_; ++c) input_[c][i] = interleaved[i * channels_ + c] * kScale;
    }

    const float semitones = targetSemitones_.load();
    const bool wantStretch = std::fabs(semitones) >= kBypassSemitones;
    if (wantStretch && !stretchActive_) stretch_.reset();  // religado: começa limpo
    stretchActive_ = wantStretch;
    float **source = inputPtrs_.data();
    if (stretchActive_) {
        if (semitones != appliedSemitones_) {
            stretch_.setTransposeSemitones(semitones, kTonalityLimitHz / static_cast<float>(sampleRate_));
            appliedSemitones_ = semitones;
        }
        stretch_.process(inputPtrs_.data(), frames, outputPtrs_.data(), frames);
        source = outputPtrs_.data();
    }

    const float lowPassHz = targetLowPassHz_.load();
    if (lowPassHz != appliedLowPassHz_) {
        if (lowPassHz > 0.0f) lowPass_.setup(static_cast<float>(sampleRate_), lowPassHz);
        if (appliedLowPassHz_ <= 0.0f) lowPass_.reset();  // religado: começa sem resto antigo
        appliedLowPassHz_ = lowPassHz;
    }
    if (appliedLowPassHz_ > 0.0f) lowPass_.process(source, channels_, frames);

    // ganho em rampa dentro do bloco (sem estalo ao mudar o volume)
    const float targetGain = dbToLinear(targetGainDb_.load());
    const float step = (targetGain - currentGain_) / static_cast<float>(frames);
    for (int i = 0; i < frames; ++i) {
        const float g = currentGain_ + step * static_cast<float>(i + 1);
        for (int c = 0; c < channels_; ++c) source[c][i] *= g;
    }
    currentGain_ = targetGain;

    limiter_.process(source, channels_, frames);

    for (int i = 0; i < frames; ++i) {
        for (int c = 0; c < channels_; ++c) {
            const float v = std::clamp(source[c][i] * 32768.0f, -32768.0f, 32767.0f);
            interleaved[i * channels_ + c] = static_cast<int16_t>(std::lrint(v));
        }
    }
}

}  // namespace slowcore
