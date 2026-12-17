// SlowCore Nativo · velocidade e tom juntos ("varispeed"), N4.2a.
// A mesma conta do AudioBufferSourceNode do Chromium (playbackRate + detune), que é o que o motor
// web usa: posição de leitura em double, interpolação linear entre duas amostras e, nas últimas
// amostras do fluxo, extrapolação a partir das duas anteriores. Funciona em blocos de qualquer
// tamanho e dá o mesmo resultado que processar tudo de uma vez.
// Referência: third_party/blink/renderer/modules/webaudio/audio_buffer_source_handler.cc
// (ComputePlaybackRate e ProcessInterpolatedPath), licença BSD do Chromium.
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace slowcore {

class Varispeed {
public:
    /** Limites de segurança da taxa (o catálogo vai de ~0,33 a ~2,25). */
    static constexpr double kMinRate = 0.25;
    static constexpr double kMaxRate = 4.0;

    /**
     * Taxa de leitura igual à do Chromium: velocidade × 2^(cents / 1200). A divisão por 1200 é
     * feita em float, como lá (os dois valores vêm de AudioParam, que são float).
     */
    static double rateFor(float speed, float detuneCents);

    /** `capacityFrames`: quantos quadros estéreo de entrada cabem esperando para serem lidos. */
    explicit Varispeed(size_t capacityFrames);

    void setRate(double rate);
    double rate() const { return rate_; }

    /** Volta ao começo: esquece a entrada guardada e a posição de leitura. */
    void reset();

    /** Espaço livre (em quadros) para receber entrada agora. */
    size_t freeFrames() const;

    /**
     * Devolve onde escrever `frames` quadros estéreo intercalados de entrada (no máximo
     * `freeFrames()`); depois de escrever, chame `commit(frames)`.
     */
    float *inputSlot(size_t frames);
    void commit(size_t frames);

    /**
     * Gera até `maxFrames` quadros de saída com a entrada que já chegou. Quando `endOfStream` é
     * verdadeiro não vem mais entrada: gera também as últimas amostras (com extrapolação) até a
     * posição de leitura passar do fim, como o Chromium.
     */
    size_t render(float *out, size_t maxFrames, bool endOfStream);

    /** Quantos quadros de saída ainda dá para gerar se chegarem mais `extraInputFrames`. */
    size_t pendingOutputFrames(size_t extraInputFrames) const;

    /** Posição de leitura, em quadros de entrada desde o último reset. */
    double readPosition() const { return readPos_; }

    /** Quadros de entrada recebidos desde o último reset. */
    uint64_t inputFrames() const { return histStart_ + histFrames_; }

private:
    void compact();

    std::vector<float> hist_;  // entrada estéreo intercalada ainda necessária
    size_t capacity_ = 0;      // em quadros
    uint64_t histStart_ = 0;   // índice absoluto do primeiro quadro em hist_
    size_t histFrames_ = 0;
    double readPos_ = 0.0;     // índice absoluto de leitura (igual ao virtual_read_index do Chromium)
    double rate_ = 1.0;
};

}  // namespace slowcore
