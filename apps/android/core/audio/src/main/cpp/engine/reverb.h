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

/**
 * O reverb do motor web: sala, quantidade e os dois passa-altas do caminho molhado.
 *
 * Ao vivo (N4.5c): a quantidade (os ganhos seco e molhado) desliza até o valor novo com a constante de
 * 15 ms do motor web, e cada sala já usada guarda a sua convolução. Trocar de sala manda o som novo para
 * a sala nova e deixa a cauda da antiga terminar sozinha (o `ConvolverNode` corta a cauda ao trocar a
 * resposta; aqui não há corte nem estalo). Sem som molhado e sem cauda tocando, não faz conta nenhuma.
 */
class Reverb {
public:
    static constexpr float kHighPassHz = 190.f;
    static constexpr float kHighPassQ = 0.707f;
    static constexpr double kSmoothSeconds = 0.015;

    Reverb(float sampleRate, size_t maxBlockFrames);
    ~Reverb();

    /**
     * Sala onde entra o som daqui em diante. A primeira vez que uma sala é usada, gera a resposta e
     * prepara a convolução (aloca memória e leva alguns milissegundos); depois ela fica guardada.
     */
    void setRoom(ReverbRoom room);
    ReverbRoom room() const { return room_; }
    /** Quantidade de 0 a 1 (`reverbWet`): seco = cos(q·π/2), molhado = sin(q·π/2). Desliza até lá. */
    void setWet(double wet);
    /** Pula o deslize: os ganhos vão direto ao valor pedido (começo da música ou pulo). */
    void snap();
    /** Estéreo intercalado, no lugar: seco + molhado (+ caudas de salas anteriores). No máximo maxBlockFrames. */
    void process(float *stereo, size_t frames);
    /** Nada a fazer: só seco a 1 e nenhuma cauda tocando (`process` não mexe no som). */
    bool idle() const;
    /** Zera as caudas e os filtros (pulo na música). */
    void reset();

private:
    struct Room;
    Room *roomFor(ReverbRoom room) const;

    float sampleRate_;
    size_t maxBlock_;
    ReverbRoom room_ = ReverbRoom::None;
    std::unique_ptr<Room> rooms_[4];
    double dry_ = 1.0, wet_ = 0.0, dryTarget_ = 1.0, wetTarget_ = 0.0, step_;
    BiquadCoefficients highPass_;
    Biquad hp_[2][2];  // [filtro][canal]
    size_t quantumPos_ = 0;
    std::vector<float> wetBuf_, channel_, convOut_, zeros_;
};

}  // namespace slowcore
