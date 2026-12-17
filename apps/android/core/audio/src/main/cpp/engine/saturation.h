// SlowCore Nativo · saturação (N4.4): o WaveShaperNode do motor web, com a mesma curva
// (`createSaturationCurve` em apps/extension/src/audio/audioGraph.ts) e a mesma superamostragem 2x
// do Chromium (UpSampler + DownSampler, filtros de 128 pontos somados na mesma ordem).
// Referências: third_party/blink/renderer/modules/webaudio/wave_shaper_handler.cc,
// platform/audio/up_sampler.cc, down_sampler.cc e direct_convolver.cc (licença BSD do Chromium).
//
// Como os filtros de subir e descer a taxa têm memória curta (128 amostras), a conta é feita amostra
// a amostra: o resultado é o mesmo do Chromium em blocos de qualquer tamanho.
#pragma once

#include <cstddef>
#include <vector>

namespace slowcore {

class Saturator {
public:
    static constexpr size_t kCurveSize = 1024;  // createSaturationCurve(amount, 1024)
    static constexpr size_t kTaps = 128;        // UpSampler e DownSampler (núcleo reduzido)

    /** createSaturationCurve: tanh(x · drive) / tanh(drive), drive = 1 + 8 · amount. */
    static void makeCurve(double amount, float *curve);
    /** Leitura da curva como o Chromium (índice em float, interpolação linear). */
    static float curveValue(float x, const float *curve);

    explicit Saturator(size_t maxBlockFrames);

    /**
     * Quanto saturar (0 = desligado, som intacto; até 1). Trocar no meio cruza o som de antes com o
     * de agora (constante de 15 ms), sem estalo; o motor web troca a curva na hora.
     */
    void setAmount(double amount, float sampleRate);
    double amount() const { return to_; }
    bool idle() const { return to_ <= 0.0 && !fading_; }

    /** Satura estéreo intercalado, no lugar (blocos maiores que maxBlockFrames vão em partes). */
    void process(float *stereo, size_t frames);

    /** Zera a memória e vai direto ao valor pedido (começo do fluxo ou pulo). */
    void reset();

private:
    static constexpr size_t kHistX = 2 * kTaps;  // entrada guardada: dá para refazer a memória toda
    static constexpr size_t kHistOdd = kTaps;

    struct Channel {
        std::vector<float> x;    // [kHistX de memória][bloco]
        std::vector<float> odd;  // amostras do meio (entre duas da entrada), antes da curva
    };

    void path(Channel &ch, size_t frames, const float *curve, float *out);
    void rebuildOddHistory(Channel &ch);

    size_t maxBlock_;
    float upKernel_[kTaps];    // invertido, pronto para a soma na ordem do Chromium
    float downKernel_[kTaps];  // idem
    float curveFrom_[kCurveSize];
    float curveTo_[kCurveSize];
    double from_ = 0.0, to_ = 0.0;
    bool fading_ = false;
    double fade_ = 1.0, fadeStep_ = 0.0;
    bool oddValid_ = false;  // a memória das amostras do meio está em dia
    Channel ch_[2];
    std::vector<float> in_, a_, b_, c_;
};

}  // namespace slowcore
