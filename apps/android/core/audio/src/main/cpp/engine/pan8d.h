// SlowCore Nativo · 8D (N4.6a): o som passeia de um lado para o outro, como no motor web
// (`audioGraph.ts`): oscilador senoidal lento (`pan8dRateHz`) × profundidade (0,85 ligado, 0 desligado)
// no `pan` de um `StereoPannerNode`. A conta do panner é a do Chromium (stereo_panner.cc, licença BSD):
// ganho em double, e no som estéreo o lado que "sai" é somado ao outro, sem perder nada.
//
// O oscilador do Chromium lê uma tabela de seno com interpolação de 5 pontos nesses ritmos lentos; aqui
// é o seno direto (diferença na casa de 1e-7, inaudível). Começa em 0 (centro) e vai para a direita.
#pragma once

#include <cstddef>

namespace slowcore {

class Pan8D {
public:
    static constexpr double kDepth = 0.85;           // PAN_8D_DEPTH do motor web
    static constexpr double kSmoothSeconds = 0.015;  // LIVE_PARAM_SMOOTH_TIME_CONSTANT

    explicit Pan8D(float sampleRate);

    /** Ritmo do vai e vem (Hz) e profundidade (0 = parado no centro, kDepth = ligado). Deslizam até lá. */
    void set(double rateHz, double depth);
    /** Pula o deslize (começo da música ou pulo). */
    void snap();
    /** Estéreo intercalado, no lugar. Com profundidade 0 parada, não mexe no som (o oscilador segue). */
    void process(float *stereo, size_t frames);
    /** Sem som para mexer: só desliza os ajustes e anda o oscilador. */
    void advance(size_t frames);
    /** Volta o oscilador ao começo (centro), como um `OscillatorNode` novo. */
    void reset();
    bool idle() const { return depth_ == 0.0 && depthTarget_ == 0.0; }

private:
    double sampleRate_, step_;
    double rate_ = 0.14, rateTarget_ = 0.14, depth_ = 0.0, depthTarget_ = 0.0;
    double phase_ = 0.0;  // em voltas, de 0 a 1
};

}  // namespace slowcore
