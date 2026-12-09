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

StudioProcessor::StudioProcessor(int sampleRate, int channels, int maxFrames)
    : sampleRate_(sampleRate), channels_(channels), maxFrames_(std::max(64, maxFrames)) {
    // preset "mais barato" do Signalsmith: blocos de 100 ms, cabe folgado num celular simples
    stretch_.presetCheaper(channels_, static_cast<float>(sampleRate_));
    limiter_.setup(static_cast<float>(sampleRate_), kCeilingDb, kReleaseMs);
    input_.assign(channels_, std::vector<float>(maxFrames_));
    output_.assign(channels_, std::vector<float>(maxFrames_));
    for (int c = 0; c < channels_; ++c) {
        inputPtrs_.push_back(input_[c].data());
        outputPtrs_.push_back(output_[c].data());
    }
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
            stretch_.setTransposeSemitones(semitones);
            appliedSemitones_ = semitones;
        }
        stretch_.process(inputPtrs_.data(), frames, outputPtrs_.data(), frames);
        source = outputPtrs_.data();
    }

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
