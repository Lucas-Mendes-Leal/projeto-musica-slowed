// SlowCore Nativo · reverb (N4.5b): convolução sem atraso com a resposta ao impulso da sala e o caminho
// molhado do motor web (`audioGraph.ts`): seco × cos(ângulo) + convolução(2 passa-altas em 190 Hz(sin(ângulo) × x)),
// ângulo = quantidade × π/2. Um canal da resposta para cada canal do som, sem cruzamento, como o
// `ConvolverNode` do Chromium com resposta estéreo.
//
// A convolução é particionada e não uniforme (ADR 014): as primeiras 128 amostras da resposta são
// calculadas direto (sem atraso) e o resto em blocos de 128, 1024 e 8192 pela FFT da Signalsmith (MIT).
// Um bloco de tamanho B só começa a valer B amostras depois do seu começo na resposta, então o
// resultado dele fica pronto antes de ser preciso: o som não atrasa e o custo fica baixo.
#pragma once

#include <complex>
#include <cstddef>
#include <memory>
#include <vector>

#include "filters.h"
#include "reverb_ir.h"

namespace slowcore {

/** Convolução de um canal, sem atraso, com blocos de qualquer tamanho. */
class Convolver {
public:
    static constexpr size_t kDirectTaps = 128;

    Convolver();
    ~Convolver();
    Convolver(const Convolver &) = delete;
    Convolver &operator=(const Convolver &) = delete;

    /** Prepara para a resposta `ir` (já com a escala aplicada aqui: `scale`). Aloca memória. */
    void init(const float *ir, size_t length, float scale);
    /** out[n] = Σ ir[m]·scale·in[n−m]. `in` e `out` não podem ser o mesmo lugar. */
    void process(const float *in, float *out, size_t frames);
    /** Esquece o som de antes (silêncio na entrada desde sempre). */
    void reset();
    size_t length() const { return length_; }

private:
    struct Stage;
    void processChunk(const float *in, float *out, size_t frames);

    size_t length_ = 0;
    std::vector<float> direct_;   // as primeiras 128 amostras da resposta, invertidas
    std::vector<float> history_;  // 127 amostras de antes + o pedaço atual
    std::vector<std::unique_ptr<Stage>> stages_;
    std::vector<float> ring_;     // saída futura somada pelos blocos (tamanho potência de 2)
    size_t ringMask_ = 0;
    size_t time_ = 0;             // amostras desde o reset
};

/** O reverb do motor web: sala, quantidade e os dois passa-altas do caminho molhado. */
class Reverb {
public:
    static constexpr float kHighPassHz = 190.f;
    static constexpr float kHighPassQ = 0.707f;

    explicit Reverb(float sampleRate);

    /** Troca a sala (gera a resposta e prepara a convolução: aloca, fora do áudio de preferência). */
    void setRoom(ReverbRoom room);
    /** Quantidade de 0 a 1 (`reverbWet`): seco = cos(q·π/2), molhado = sin(q·π/2). */
    void setWet(double wet);
    ReverbRoom room() const { return room_; }
    /** Estéreo intercalado, no lugar: seco + molhado. Sem sala ou com quantidade 0, só o seco. */
    void process(float *stereo, size_t frames);
    void reset();

private:
    float sampleRate_;
    ReverbRoom room_ = ReverbRoom::None;
    float dryGain_ = 1.f, wetGain_ = 0.f;
    BiquadCoefficients highPass_;
    Biquad hp_[2][2];  // [filtro][canal]
    size_t quantumPos_ = 0;
    Convolver conv_[2];
    std::vector<float> wet_, channel_, convOut_;
};

}  // namespace slowcore
