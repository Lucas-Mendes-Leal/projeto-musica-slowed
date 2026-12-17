// Bancada da N0.3 (app nativo): cadeia "mais pesada" do motor de som para medir custo.
// NÃO é o motor final: serve só para medir tempo por bloco, denormais e ordem da cadeia.
// Ordem igual ao motor web: velocidade (na fonte) -> filtros -> saturação 2x -> reverb
// (dry/wet, convolução) -> 8D -> wow/flutter -> chiado + chuva -> compressor -> limitador.
#pragma once
#include <cstddef>
#include <cstdint>
#include <vector>
#include <complex>
#include <memory>

namespace bench {

enum class FftKind { Signalsmith, Naive };

struct ChainConfig {
    float sampleRate = 48000.f;
    float rate = 0.8f;            // playbackRate * 2^(detune/1200)
    float irSeconds = 3.0f;       // duração da resposta ao impulso (reverb longo)
    int partition = 512;          // tamanho do bloco da convolução particionada
    FftKind fft = FftKind::Signalsmith;
    bool reverb = true;
    bool textures = true;
};

class Chain {
public:
    explicit Chain(const ChainConfig &cfg);
    ~Chain();
    // Lê da fonte estéreo intercalada (srcFrames quadros) com a velocidade da config e escreve
    // outFrames quadros estéreo intercalados em out. Retorna quantos quadros da fonte foram consumidos.
    size_t process(const float *src, size_t srcFrames, double &readPos, float *out, size_t outFrames);
    // Versão "efeitos só": entrada já na velocidade certa (para o processador do Media3)
    void processEffects(float *inOut, size_t frames);
    float peakOut() const { return peak_; }
    void setRate(float rate);
private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
    float peak_ = 0.f;
};

// Liga o "flush-to-zero" (zera números minúsculos) na thread atual. Retorna o valor antigo.
uint64_t enableFlushToZero(bool on);

} // namespace bench
