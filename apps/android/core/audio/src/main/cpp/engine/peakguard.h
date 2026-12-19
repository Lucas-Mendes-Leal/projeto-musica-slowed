// SlowCore Nativo · trava extra de pico verdadeiro (N4.8c). O motor web não tem esta etapa: a trava dele
// segura as amostras em −1,5 dBFS, mas a onda que o aparelho refaz entre uma amostra e outra pode passar
// disso (+0,26 dBTP no pior caso medido). Aqui o limite da ADR 014 (−1 dBTP) vale para a onda inteira.
//
// Como funciona: calcula 3 pontos entre cada par de amostras (4x, como o medidor do BS.1770) e, quando um
// deles passa do teto, baixa o volume dos dois lados juntos. O som espera 88 quadros (2 ms), então o
// volume desce devagar e chega ao ponto certo antes do pico. Abaixo do teto o ganho é exatamente 1: sai o
// mesmo som, bit a bit, só atrasado.
#pragma once

#include <array>
#include <cstddef>

namespace slowcore {

class PeakGuard {
public:
    // um pouco abaixo de −1: sobra para a própria mudança de volume; é o teto da trava do volume geral
    static constexpr double kCeilingDb = -1.1;
    static constexpr double kReleaseSeconds = 0.05;
    static constexpr size_t kTaps = 48;        // pontos do filtro entre as amostras, os mesmos do medidor dos testes
    static constexpr size_t kRampFrames = 64;  // a descida do volume
    static constexpr size_t kDelayFrames = kTaps / 2 + kRampFrames;

    explicit PeakGuard(float sampleRate);

    /** Estéreo intercalado, no lugar, com [kDelayFrames] de atraso. No silêncio, sem nada guardado, pula a conta. */
    void process(float *stereo, size_t frames);
    /** O mesmo, sempre fazendo a conta (a referência dos testes). */
    void processAll(float *stereo, size_t frames);
    void reset();

    /** Só zeros guardados e o volume em 1: com entrada zero, a saída é zero. */
    bool resting() const { return zeroRun_ >= kRing && lowestLeft_ == 0 && rampLeft_ == 0 && envelope_ == 1.0f; }

private:
    static constexpr size_t kRing = 256, kMask = kRing - 1;
    // o volume fica baixo até a amostra dos dois lados do pico sair
    static constexpr size_t kHoldFrames = kRampFrames + 2;

    float peakBetween(const float *x) const;
    void updateLowest(float need);
    float nextGain(float need);

    float ceiling_, release_;
    float quiet_ = 0;  // com as 48 amostras abaixo disto, nenhum ponto entre elas chega ao teto
    // metade dos pesos: o ponto do meio, e a parte igual e a oposta dos pontos a 1/4 e 3/4
    std::array<float, kTaps / 2> middle_{}, even_{}, odd_{};
    // anel guardado duas vezes: as últimas 48 amostras estão sempre em sequência
    std::array<std::array<float, kRing * 2>, 2> ring_{};
    std::array<float, kRing> need_{};
    std::array<float, kRampFrames> ramp_{};
    double rampSum_ = kRampFrames;
    float envelope_ = 1, lowest_ = 1;
    size_t at_ = 0;
    size_t loudLeft_ = 0, lowestLeft_ = 0, rampLeft_ = 0, zeroRun_ = 0;
};

}  // namespace slowcore
