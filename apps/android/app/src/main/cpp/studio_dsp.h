// SlowCore Studio — motor nativo da Camada B (Etapa 5C.3).
// Tom ao vivo (Signalsmith Stretch, MIT), ganho e limiter de proteção auditiva.
// Processa blocos PCM 16 bits intercalados, no mesmo ritmo da entrada (só tom, sem mudar o tempo).
#pragma once

#include <atomic>
#include <cstdint>
#include <vector>

#include "signalsmith-stretch/signalsmith-stretch.h"

namespace slowcore {

/** Limiter de pico com ataque instantâneo: a saída nunca passa do teto. */
class PeakLimiter {
public:
    void setup(float sampleRate, float ceilingDb, float releaseMs);
    void process(float **channels, int numChannels, int frames);
    float ceiling() const { return ceiling_; }

private:
    float ceiling_ = 0.891f;  // -1 dBFS
    float releaseCoef_ = 0.999f;
    float gain_ = 1.0f;
};

class StudioProcessor {
public:
    StudioProcessor(int sampleRate, int channels, int maxFrames);

    /** Tom em semitons, de -12 a +12. Perto de 0 o Stretch é desligado (passagem limpa). */
    void setPitchSemitones(float semitones);
    /** Ganho de saída em dB (ajuste de volume), de -12 a +12. O limiter garante o teto. */
    void setGainDb(float gainDb);

    /** Processa no lugar. Retorna os quadros escritos (sempre igual a frames). */
    int process(int16_t *interleaved, int frames);

    /** Atraso extra do Stretch, em quadros (0 quando o tom está em 0). */
    int latencyFrames() const;
    int sampleRate() const { return sampleRate_; }
    int channels() const { return channels_; }

private:
    void processChunk(int16_t *interleaved, int frames);

    const int sampleRate_;
    const int channels_;
    const int maxFrames_;
    std::atomic<float> targetSemitones_{0.0f};
    std::atomic<float> targetGainDb_{0.0f};
    float appliedSemitones_ = 0.0f;
    std::atomic<bool> stretchActive_{false};
    float currentGain_ = 1.0f;

    signalsmith::stretch::SignalsmithStretch<float> stretch_;
    PeakLimiter limiter_;
    std::vector<std::vector<float>> input_;
    std::vector<std::vector<float>> output_;
    std::vector<float *> inputPtrs_;
    std::vector<float *> outputPtrs_;
};

}  // namespace slowcore
