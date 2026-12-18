// SlowCore Nativo · passagem suave entre faixas (N4.7c2): a mistura do `checkCrossfadeTrigger` do tocador do
// Arquivo Local (apps/extension/src/local-studio/localPlayer.ts). A faixa que sai desce em linha reta de 1 a 0
// e a que entra sobe de 0 a 1 no mesmo tempo (linearRampToValueAtTime), cada uma pelo seu próprio motor, e a
// soma passa pela trava do volume geral (createCrossfadeGuard).
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

#include "engine.h"

namespace slowcore {

class Crossfade {
public:
    /**
     * `incoming` é o motor da faixa que entra, alimentado pelo começo dela já decodificado (`head`, 16 bits
     * intercalado com os canais do motor). `rampFrames` é a duração das rampas em quadros de saída.
     */
    Crossfade(Engine &incoming, const int16_t *head, size_t headFrames, double rampFrames);

    /** Puxa `frames` quadros da faixa que entra, lendo o começo dela; o que faltar (o começo acabou) sai em zero. */
    size_t pullHead(float *out, size_t frames);

    /**
     * Soma um bloco: `outgoing` (a faixa que sai, antes da trava; nulo = já acabou) × a rampa que desce,
     * `incoming` × a rampa que sobe, e a trava do volume geral → 16 bits. Anda `frames` quadros nas rampas.
     */
    void mix(const float *outgoing, const float *incoming, size_t frames, int16_t *out);
    /** O mesmo, com a saída em float (depois da trava), para comparar com o Chrome. */
    void mixFloat(const float *outgoing, const float *incoming, size_t frames, float *out);

    /**
     * Entrega ao motor da faixa que entra os próximos `frames` quadros do começo inteiros (sem limite de saída),
     * com a saída em float em `out` (cabem `maxOutputFrames`). Para alcançar o ponto em que o Media3 já está.
     */
    size_t feedHead(size_t frames, float *out, size_t outCapacityFrames);

    /** Quadros do começo já entregues ao motor da faixa que entra. */
    size_t headConsumed() const { return consumed_; }
    size_t headFrames() const { return headFrames_; }
    bool rampDone() const { return elapsed_ >= rampFrames_; }
    /** Ganho da faixa que entra no próximo quadro (a que sai tem 1 − este). */
    float incomingGain() const;

private:
    Engine &incoming_;
    const int16_t *head_;
    size_t headFrames_;
    size_t channels_;
    double rampFrames_;
    double elapsed_ = 0.0;
    size_t consumed_ = 0;
    MasterGuard guard_;
    std::vector<float> work_;
};

}  // namespace slowcore
