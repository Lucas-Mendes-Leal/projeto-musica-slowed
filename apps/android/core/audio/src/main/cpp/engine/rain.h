// SlowCore Nativo · chuva e tempestade (N4.6c), como o motor web (`rainTextures.ts` e as camadas de
// chuva em `audioGraph.ts`):
//  - as mesmas gravações CC0 (rain-calm.ogg a −20 LUFS, rain-storm.ogg a −24 LUFS), em loop, somadas no
//    fim da cadeia; quem decodifica é o Kotlin, aqui elas só são convertidas para a taxa da música;
//  - o volume acompanha a música: um medidor (passa-alta 38 Hz, prateleira +4 dB em 1,5 kHz, janela das
//    últimas 16384 amostras, uma medida a cada 200 ms de som, sobe devagar e desce rápido) e
//    `computeRainGain` (nível 0,5 = 14 LU abaixo da música, cada dobro do nível +6 dB, teto 1);
//  - a chuva só entra depois da primeira medida e desliza (50 ms) até o volume novo.
// O medidor mede o som que sai dos efeitos (antes do chiado e da chuva), como o motor web.
#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

#include "filters.h"

namespace slowcore {

enum class RainKind { Rain = 0, Storm = 1 };

/** Um loop já na taxa da música: estéreo intercalado em 16 bits (metade da memória do float). */
struct RainTexture {
    std::vector<int16_t> pcm;
    size_t frames = 0;
    double lufs = -20.0;  // volume do arquivo (RAIN_TEXTURES do motor web)
};

namespace rain {
constexpr double kOffsetLuAtHalf = -14.0;
constexpr double kInitialMusicLufs = -16.0;
constexpr double kMinMusicLufs = -40.0, kMaxMusicLufs = -6.0;
constexpr double kMeterIntervalSeconds = 0.2;
constexpr size_t kMeterWindow = 16384;
constexpr double kRiseSeconds = 2.5, kFallSeconds = 0.8;
constexpr double kMaxGain = 1.0;
constexpr double kGlideSeconds = 0.05;
constexpr double kRainLufs = -20.0, kStormLufs = -24.0;

/** computeRainGain do motor web. */
double computeGain(double textureLufs, double level, double musicLufs);
/** smoothMusicLoudness do motor web (sem medida anterior: vale a nova). */
double smooth(bool hasPrevious, double previous, double measured, double stepSeconds);
/**
 * Converte o loop decodificado (16 bits, 1 ou 2 canais) para estéreo na taxa da música, com um
 * filtro de interpolação (sinc com janela de Blackman, 64 pontos). Feito uma vez, fora do áudio.
 */
std::shared_ptr<const RainTexture> makeTexture(const int16_t *pcm, size_t frames, int channels, double inRate,
                                               double outRate, double lufs);
}  // namespace rain

/** O medidor de volume da música do motor web (`ensureLoudnessMeter`). */
class LoudnessMeter {
public:
    explicit LoudnessMeter(float sampleRate);

    /** Passa o som pelos filtros do medidor e devolve o mono (média dos 2 lados, como o AnalyserNode). */
    void filter(const float *stereo, size_t frames, float *mono);
    /** Mede: guarda as últimas 16384 amostras e, a cada 200 ms de som, atualiza o volume. */
    void process(const float *stereo, size_t frames);
    /** Quadros até a próxima medida (para a chuva mudar exatamente ali). */
    size_t framesToNextMeasure() const { return interval_ - sinceMeasure_; }
    bool measured() const { return measured_; }
    /**
     * Exportação (como o `renderAudioOffline` do motor web, que chama `setMusicLoudness` com o volume da
     * música inteira): o volume fica fixo e o medidor para de medir.
     */
    void setFixed(double lufs) {
        fixed_ = true;
        measured_ = true;
        updated_ = true;
        lufs_ = lufs;
    }
    bool fixed() const { return fixed_; }
    /** Volume da música agora (LUFS aproximado), já suavizado. */
    double lufs() const { return lufs_; }
    /** Avisa a cada medida nova (para a chuva seguir na hora). */
    bool takeUpdate() {
        const bool u = updated_;
        updated_ = false;
        return u;
    }

private:
    void measure();

    BiquadCoefficients highPass_, shelf_;
    Biquad hp_[2], hs_[2];
    size_t quantumAt_ = 0;
    std::vector<float> window_;  // anel com as últimas kMeterWindow amostras (começa em silêncio)
    std::vector<float> scratch_;
    size_t windowAt_ = 0;
    size_t interval_, sinceMeasure_ = 0;
    bool measured_ = false, updated_ = false, fixed_ = false;
    double lufs_ = rain::kInitialMusicLufs;
};

/** As duas camadas (chuva e tempestade) somadas no fim da cadeia. */
class RainLayers {
public:
    explicit RainLayers(float sampleRate);

    void setTexture(RainKind kind, std::shared_ptr<const RainTexture> texture);
    /** Níveis de 0 a 1 (0 = sem essa camada). */
    void setLevels(double rain, double storm);
    /** Algum nível já pediu chuva: o medidor passa a rodar sempre, como no motor web. */
    bool wanted() const { return wanted_; }
    /** Recalcula os volumes-alvo com a medida atual (antes da primeira medida, silêncio). */
    void follow(const LoudnessMeter &meter);
    void snap();
    void add(float *stereo, size_t frames);
    /** Ganho atual de uma camada (testes). */
    double gain(RainKind kind) const { return layers_[static_cast<int>(kind)].gain; }

private:
    struct Layer {
        std::shared_ptr<const RainTexture> texture;
        size_t position = 0;
        double level = 0.0, gain = 0.0, target = 0.0;
    };
    Layer layers_[2];
    double step_;
    bool wanted_ = false;
};

}  // namespace slowcore
