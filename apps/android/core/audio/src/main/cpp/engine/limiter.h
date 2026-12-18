// SlowCore Nativo · limitador (N4.7a): o estágio final do motor web (`createPeakGuard` em
// apps/extension/src/audio/peakGuard.ts): DynamicsCompressorNode (limiar −4 dBFS, joelho 0, razão 20,
// ataque 1 ms, soltura 150 ms, 6 ms de antecipação) → ganho que desfaz o ganho automático do
// compressor e divide por 4 → trava de pico (WaveShaper sem sobreamostragem: reta até −3 dBFS, depois
// tanh até o teto de −1,5 dBFS).
//
// O compressor é o DynamicsCompressor do Chromium
// (third_party/blink/renderer/platform/audio/dynamics_compressor.cc, Chrome 159), com a mesma conta
// em float, as mesmas fatias de 32 quadros alinhadas ao começo do fluxo e o mesmo atraso. Licença:
//
//   Copyright (C) 2011 Google Inc. All rights reserved.
//
//   Redistribution and use in source and binary forms, with or without modification, are permitted
//   provided that the following conditions are met:
//   1. Redistributions of source code must retain the above copyright notice, this list of
//      conditions and the following disclaimer.
//   2. Redistributions in binary form must reproduce the above copyright notice, this list of
//      conditions and the following disclaimer in the documentation and/or other materials provided
//      with the distribution.
//   3. Neither the name of Apple Computer, Inc. ("Apple") nor the names of its contributors may be
//      used to endorse or promote products derived from this software without specific prior
//      written permission.
//
//   THIS SOFTWARE IS PROVIDED BY APPLE AND ITS CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED
//   WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS
//   FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL APPLE OR ITS CONTRIBUTORS BE LIABLE FOR
//   ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
//   LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
//   INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
//   OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE,
//   EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
#pragma once

#include <cstddef>
#include <vector>

namespace slowcore {

/** O DynamicsCompressor do Chromium, estéreo, com os ajustes fixos (k-rate). */
class Compressor {
public:
    struct Settings {
        float thresholdDb = -4.0f;
        float kneeDb = 0.0f;
        float ratio = 20.0f;
        float attackSeconds = 0.001f;
        float releaseSeconds = 0.15f;
    };

    explicit Compressor(float sampleRate) : Compressor(sampleRate, Settings{}) {}
    Compressor(float sampleRate, Settings settings);

    /** Comprime estéreo intercalado, no lugar (6 ms de atraso, como no Chromium). */
    void process(float *stereo, size_t frames);
    /** Volta ao começo do fluxo (como um nó novo). */
    void reset();
    /** Parado: só zeros guardados e o estado parado; com entrada zero a saída é zero (e o estado quase não muda). */
    bool resting() const { return resting_; }
    /** Anda o relógio das fatias de 32 quadros sem processar (só quando [resting]). */
    void skip(size_t frames);

    /** Ganho automático do Chromium: (1 / curva(1)) elevado a 0,6. */
    float postGain() const { return postGain_; }
    /** Atraso em quadros. */
    unsigned latencyFrames() const { return preDelayFrames_; }

private:
    static constexpr unsigned kMaxPreDelayFrames = 1024;
    static constexpr unsigned kMask = kMaxPreDelayFrames - 1;
    static constexpr unsigned kDivisionFrames = 32;
    static constexpr float kRestingStep = 1e-6f;

    float kneeCurve(float x, float k) const;
    float saturate(float x, float k) const;
    float kAtSlope(float desiredSlope) const;
    void startDivision();

    float sampleRate_;
    Settings s_;
    // curva estática
    float linearThreshold_ = 0, dbKneeThreshold_ = 0, kneeThreshold_ = 0, dbYKneeThreshold_ = 0, slope_ = 0, k_ = 0;
    float postGain_ = 1;
    // soltura adaptativa (polinômio do Chromium) e ataque
    float a_ = 0, b_ = 0, c_ = 0, d_ = 0, e_ = 0, attackFrames_ = 0, satReleaseFrames_ = 0;
    unsigned preDelayFrames_ = 0;
    // estado
    std::vector<float> delay_[2];
    unsigned readIndex_ = 0, writeIndex_ = 0;
    float detectorAverage_ = 0, compressorGain_ = 1, dbMaxAttackDiff_ = -1;
    // a fatia de 32 quadros em andamento
    unsigned divisionLeft_ = 0;
    float envelopeRate_ = 0, scaledDesiredGain_ = 0;
    // repouso
    bool resting_ = false;
    size_t zeroRun_ = 0;
    float lastDetector_ = -1, lastGain_ = -1;  // no fim da fatia anterior
};

/** O estágio final inteiro: compressor → ganho → trava de pico. */
class Limiter {
public:
    static constexpr double kThresholdDb = -4.0;
    static constexpr double kRatio = 20.0;
    static constexpr double kKneeDb = -3.0;     // PEAK_GUARD_CONFIG.kneeDb
    static constexpr double kCeilingDb = -1.5;  // PEAK_GUARD_CONFIG.ceilingDb
    static constexpr double kInputRange = 4.0;  // PEAK_GUARD_CONFIG.inputRange
    static constexpr size_t kCurveSize = 8193;

    explicit Limiter(float sampleRate);

    /** Limita estéreo intercalado, no lugar; parado e com silêncio na entrada, pula a conta (a saída é zero). */
    void process(float *stereo, size_t frames);
    /** O mesmo, sempre fazendo a conta (a referência dos testes). */
    void processAll(float *stereo, size_t frames);
    void reset();
    /** Só zeros guardados e o estado parado: com entrada zero, a saída é zero. */
    bool resting() const { return compressor_.resting(); }

    /** `peakGuardValue`: a curva aplicada a um valor (conta em double, como no TypeScript). */
    static double guardValue(double x, double kneeDb = kKneeDb, double ceilingDb = kCeilingDb);
    /** `compressorMakeupDb`: o ganho automático que o motor web desfaz. */
    static double makeupDb() { return -0.6 * (kThresholdDb * (1.0 - 1.0 / kRatio)); }
    /** Leitura da tabela como o WaveShaper do Chromium (índice em float, interpolação linear). */
    static float curveValue(float x, const float *curve, size_t size);

    const Compressor &compressor() const { return compressor_; }

private:
    Compressor compressor_;
    float trim_;
    std::vector<float> curve_;
};

/**
 * N4.7c1: a trava do volume geral do tocador antigo (`createCrossfadeGuard` em peakGuard.ts), no fim de
 * tudo: ganho de 1/4 → a mesma tabela de 8193 pontos, reta até −1,45 dBFS e tanh até o teto de −1,1 dBFS.
 * Sem compressor (cada faixa já sai limitada). Abaixo do joelho o som passa idêntico; acima (o som
 * original alto, ou duas faixas somadas no crossfade) arredonda sem passar do teto.
 */
class MasterGuard {
public:
    static constexpr double kKneeDb = -1.45;     // CROSSFADE_GUARD_CONFIG.kneeDb
    static constexpr double kCeilingDb = -1.1;   // CROSSFADE_GUARD_CONFIG.ceilingDb

    MasterGuard();
    /** Estéreo intercalado, no lugar; sem estado (cada amostra sozinha, como o WaveShaper sem sobreamostragem). */
    void process(float *stereo, size_t frames) const;

private:
    float trim_;
    std::vector<float> curve_;
};

}  // namespace slowcore
