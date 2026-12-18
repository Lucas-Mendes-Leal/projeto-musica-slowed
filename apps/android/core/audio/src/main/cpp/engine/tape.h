// SlowCore Nativo · fita (N4.6b), como o motor web (`textureNoise.ts` e `createTextureNodes` em
// `audioGraph.ts`):
//  - wow/flutter: um atraso de 12 ms que oscila com dois senos (0,55 Hz × 4,6 ms e 6,5 Hz × 0,073 ms,
//    vezes `wowFlutter`), na entrada da cadeia de efeitos. A leitura é a do `DelayNode` do Chromium
//    na versão vetorizada, a que roda no PC (delay_sse2.cc) e no celular (delay_neon.cc), licença BSD:
//    tempo, posição de leitura e interpolação linear em float.
//  - chiado: ruído com a mesma semente e o mesmo sorteio do motor web, em loop de 8 s, passa-alta
//    1,5 kHz e passa-baixa 7 kHz (os biquads do Chromium, Q 1) e ganho `tapeHiss` × 0,012.
//
// Diferenças de propósito (para não estalar): ligar ou desligar o wow/flutter cruza o som sem
// atraso com o atrasado (15 ms), e a profundidade desliza; o motor web encaixa o atraso de vez e
// muda a profundidade na hora. O chiado desliza como no motor web (50 ms).
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

#include "filters.h"

namespace slowcore {

class Tape {
public:
    static constexpr double kBaseDelaySeconds = 0.012;
    static constexpr double kMaxDelaySeconds = 0.05;  // createDelay(0.05)
    static constexpr double kWowHz = 0.55, kWowDepthSeconds = 0.0046;
    static constexpr double kFlutterHz = 6.5, kFlutterDepthSeconds = 0.000073;
    static constexpr double kSmoothSeconds = 0.015;

    explicit Tape(float sampleRate);

    /**
     * Quanto ondular (0 a 1). 0 tira o atraso do caminho (cruzando o som), mais que 0 encaixa.
     * `keepDelay` deixa o atraso de 12 ms mesmo com 0, como o motor web depois de criar a fita (testes).
     */
    void setAmount(double wowFlutter, bool keepDelay = false);
    void snap();
    /** Estéreo intercalado, no lugar. Sem wow/flutter (e já sem cruzar), não mexe no som. */
    void process(float *stereo, size_t frames);
    /** Efeitos parados: só guarda o som, para ligar depois já com o atraso cheio. */
    void feed(const float *stereo, size_t frames);
    /** Pulo: zera o atraso e volta os osciladores ao começo. */
    void reset();

private:
    static float readDelayed(const std::vector<float> &ring, size_t index1, size_t index2, float factor);

    float sampleRate_;
    double step_;
    std::vector<float> left_, right_;  // linha de atraso (128 + 0,05 s, como o Chromium)
    size_t write_ = 0;
    double wowPhase_ = 0.0, flutterPhase_ = 0.0;  // em voltas
    double depth_ = 0.0, depthTarget_ = 0.0;      // wowFlutter
    double mix_ = 0.0, mixTarget_ = 0.0;          // 0 = sem atraso, 1 = atrasado
};

class TapeHiss {
public:
    static constexpr double kMaxGain = 0.012;  // tapeHissMaxGain
    static constexpr float kHighPassHz = 1500.f, kLowPassHz = 7000.f;
    static constexpr double kLoopSeconds = 8.0;
    static constexpr uint32_t kSeed = 0x5eed;
    static constexpr double kGlideSeconds = 0.05;  // glideAudioParam do motor web

    explicit TapeHiss(float sampleRate);

    /** tapeHiss de 0 a 1 (0 = sem chiado). Desliza até lá. */
    void setLevel(double tapeHiss);
    void snap();
    /** Soma o chiado ao estéreo intercalado. Sem chiado (e já parado), não faz nada. */
    void add(float *stereo, size_t frames);
    bool idle() const { return gain_ == 0.0 && target_ == 0.0; }

    /** O sorteio do motor web (`createSeededRandom`), de 0 a 1. */
    static double nextRandom(uint32_t &state);

private:
    void fill(float *noise, size_t frames);

    size_t loopFrames_;
    double nyquist_, step_;
    BiquadCoefficients highPass_, lowPass_;
    Biquad hp_[2], lp_[2];
    uint32_t state_ = kSeed;
    size_t position_ = 0;    // quadro dentro do loop
    size_t quantumAt_ = 0;   // quadro dentro do bloco de 128 do Web Audio
    double gain_ = 0.0, target_ = 0.0;
    std::vector<float> noise_;
};

}  // namespace slowcore
