// SlowCore Nativo · filtros (N4.3a): os 5 BiquadFilterNode do motor web, na mesma ordem
// (passa-alta → graves → médios → agudos → passa-baixa), com a mesma conta do Chromium:
//  - coeficientes do "Audio EQ Cookbook" como o Chromium calcula (o Q do passa-alta e do
//    passa-baixa é em dB; a potência de 10 é feita em float, com expf);
//  - processamento em double guardando entrada e saída em float, estado zerado a cada bloco de
//    128 quadros quando fica minúsculo (denormal), como o Chromium faz entre um bloco e outro.
// Referências: third_party/blink/renderer/platform/audio/biquad.cc e
// modules/webaudio/biquad_filter_handler.cc (licença BSD do Chromium);
// constantes em apps/extension/src/audio/audioGraph.ts (EQ_FREQUENCIES, computeLowPassQ).
#pragma once

#include <cstddef>

namespace slowcore {

struct BiquadCoefficients {
    double b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0;
};

/** Fórmulas do Chromium. `cutoff`/`frequency` normalizados (0 a 1 = 0 a Nyquist). */
namespace biquad {
BiquadCoefficients lowpass(double cutoff, double resonanceDb);
BiquadCoefficients highpass(double cutoff, double resonanceDb);
BiquadCoefficients lowShelf(double frequency, double dbGain);
BiquadCoefficients highShelf(double frequency, double dbGain);
BiquadCoefficients peaking(double frequency, double q, double dbGain);
/** Hz (float, como o AudioParam) → frequência normalizada, como o Chromium. */
double normalize(float hz, double nyquist);
}  // namespace biquad

/** Um filtro de um canal (o Chromium tem um por canal). */
class Biquad {
public:
    /** Filtra `frames` amostras, de `stride` em `stride` (2 = um canal de um bloco estéreo). */
    void process(const BiquadCoefficients &c, float *data, size_t frames, size_t stride);
    /** Fim de um bloco de 128 quadros: estado minúsculo vira zero, como no Chromium. */
    void flushDenormals();
    void reset() { x1_ = x2_ = y1_ = y2_ = 0.0; }

private:
    double x1_ = 0.0, x2_ = 0.0, y1_ = 0.0, y2_ = 0.0;
};

/** Ajustes dos filtros, como em `AudioSettings` (já dentro dos limites do catálogo). */
struct FilterSettings {
    float highPassHz = 20.f;
    float lowPassHz = 20000.f;
    float bassBoostDb = 0.f;
    float midGainDb = 0.f;
    float trebleGainDb = 0.f;
};

class FilterChain {
public:
    // EQ_FREQUENCIES do motor web
    static constexpr float kHighPassQ = 0.707f;
    static constexpr float kLowShelfHz = 110.f;
    static constexpr float kMidPeakingHz = 1000.f;
    static constexpr float kMidQ = 1.0f;
    static constexpr float kHighShelfHz = 6500.f;
    static constexpr size_t kQuantum = 128;  // bloco do Web Audio

    /** computeLowPassQ do motor web: 0,707 acima de 1 kHz, subindo até 2,6 em 400 Hz. */
    static float lowPassQFor(float lowPassHz);

    explicit FilterChain(float sampleRate);

    void set(const FilterSettings &settings);
    const FilterSettings &settings() const { return settings_; }

    /** Filtra estéreo intercalado, no lugar. */
    void process(float *stereo, size_t frames);

    /** Ao pular para outro ponto: zera o estado e recomeça a contagem dos blocos de 128. */
    void reset();

private:
    static constexpr int kFilters = 5;
    double nyquist_;
    FilterSettings settings_;
    BiquadCoefficients coefs_[kFilters];
    Biquad state_[kFilters][2];
    size_t quantumPos_ = 0;
};

}  // namespace slowcore
