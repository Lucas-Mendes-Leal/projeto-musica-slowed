// SlowCore Nativo · motor de som (Fase 18, ADR 014).
// C++17 puro: nada de Android, nada de JNI e nenhuma alocação durante o processamento.
// O mesmo código compila no app (NDK) e no PC (MSVC/CMake) para os testes de som.
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

#include "filters.h"
#include "pan8d.h"
#include "limiter.h"
#include "peakguard.h"
#include "rain.h"
#include "tape.h"
#include "reverb.h"
#include "saturation.h"
#include "varispeed.h"

namespace slowcore {

struct EngineConfig {
    float sampleRate = 44100.f;
    /** Canais da entrada: 1 (mono) ou 2 (estéreo). A saída é sempre estéreo. */
    int inputChannels = 2;
    /** Maior bloco processado de uma vez; blocos maiores são divididos. */
    size_t maxBlockFrames = 8192;
};

/**
 * A cadeia do motor, na ordem do motor web (ADR 014). Por enquanto:
 *  1. velocidade e tom (N4.2a, igual ao Chromium; em 1x a saída é a própria entrada);
 *  2. o wow/flutter da fita (N4.6b),
 *  3. os 5 filtros (N4.3),
 *  4. a saturação (N4.4),
 *  5. o reverb (N4.5) e
 *  6. o 8D (N4.6a), só com os efeitos ligados, como o caminho "ativo" do motor web. Desligado
 *     (preset Normal), o som passa sem tocar neles; só a cauda do reverb que ainda soa continua até o fim;
 *  7. o chiado de fita (N4.6b) e
 *  8. a chuva e a tempestade (N4.6c), somados no fim, como no motor web; o volume da chuva segue o
 *     da música medido na saída dos efeitos;
 *  9. o limitador (N4.7a) e a trava extra de pico verdadeiro (N4.8c, que o motor web não tem).
 * A entrada em 16 bits vira float, passa pela cadeia e volta a 16 bits. Mono vira estéreo com o
 * mesmo som nos dois lados, como no Web Audio.
 */
class Engine {
public:
    explicit Engine(const EngineConfig &config);

    const EngineConfig &config() const { return config_; }

    /** Velocidade (1 = normal) e tom em cents, como o playbackRate e o detune do motor web. */
    void setSpeed(float speed, float detuneCents);

    /**
     * N4.7b: o ganho da entrada (o `inputGain` do tocador do app antigo, com o "mesmo volume" da faixa).
     * `immediate` troca na hora (começo da faixa); senão desliza como um `setTargetAtTime` com a constante
     * `glideSeconds` (30 ms ao ligar/desligar, como o app antigo). Em 1 o som não muda nem no último bit.
     */
    void setInputGain(float gain, bool immediate, double glideSeconds = kInputGainSeconds);
    /**
     * N4.7c1: a trava do volume geral no fim de tudo (ligada por padrão, como no tocador antigo). Os testes
     * que comparam o motor com as gravações do Chrome de uma etapa só (sem o tocador) desligam.
     */
    void setMasterGuard(bool on) { masterGuardOn_ = on; }
    /**
     * N4.8c: a trava extra de pico verdadeiro no caminho dos efeitos (ligada por padrão). O motor web não tem
     * esta etapa: os testes que comparam a cadeia inteira com o Chrome desligam (e o atraso dela some junto).
     */
    void setPeakGuard(bool on) { peakGuardOn_ = on; }
    static constexpr double kInputGainSeconds = 0.03;  // o setTargetAtTime(…, 0.03) do syncInputGain do tocador antigo
    float inputGain() const { return inputGain_; }
    double rate() const { return speed_.rate(); }

    /**
     * Efeitos ligados (um preset) ou desligados (Normal) e os ajustes dos filtros. Como o
     * `setTargetAtTime` do motor web, tudo desliza até o novo valor (constante de 15 ms): ligar e
     * desligar cruzam o som original com o filtrado, sem estalo.
     */
    void setEffects(bool active, const FilterSettings &filters, double saturation = 0.0,
                    ReverbRoom reverbRoom = ReverbRoom::None, double reverbWet = 0.0, bool pan8d = false,
                    double pan8dRateHz = 0.14, double wowFlutter = 0.0, double tapeHiss = 0.0,
                    double rainLevel = 0.0, double stormLevel = 0.0);

    /** Loop de chuva ou tempestade já na taxa do motor (nulo = nenhum). Barato: só guarda o ponteiro. */
    void setRainTexture(RainKind kind, std::shared_ptr<const RainTexture> texture);

    /**
     * Exportação: a chuva segue um volume fixo da música (o da música inteira), como o `renderAudioOffline`
     * do motor web, em vez do medidor ao vivo.
     */
    void setFixedMusicLoudness(double lufs);
    /** Volume da música medido para a chuva (LUFS aproximado) ou NaN antes da primeira medida. */
    double musicLoudness() const;
    /** Ganho atual de uma camada de chuva (testes e diagnóstico). */
    double rainGain(RainKind kind) const { return rain_.gain(kind); }
    bool effectsActive() const { return target_.active; }

    /** Quadros de saída que cabem com segurança para `inputFrames` de entrada (no ritmo atual). */
    size_t maxOutputFrames(size_t inputFrames) const;

    /**
     * Processa PCM 16 bits intercalado. Escreve estéreo intercalado em `out` e devolve os quadros
     * escritos (no máximo `outCapacityFrames`). Com a capacidade de `maxOutputFrames`, nada se perde;
     * se faltar espaço, o que não coube sai na próxima chamada (até o limite do que o motor guarda).
     */
    size_t process(const int16_t *in, size_t inputFrames, int16_t *out, size_t outCapacityFrames);

    /** Fim do fluxo: entrega as últimas amostras que esperavam a próxima entrada. */
    size_t finish(int16_t *out, size_t outCapacityFrames);

    /**
     * N4.7c2: o mesmo que `process`/`finish`, mas a saída fica em float estéreo e antes da trava do volume
     * geral: é o que cada faixa entrega para a mistura da passagem suave ([Crossfade]).
     */
    size_t processFloat(const int16_t *in, size_t inputFrames, float *out, size_t outCapacityFrames);
    size_t finishFloat(float *out, size_t outCapacityFrames);
    /**
     * N4.8a: entrada em float (intercalada, com os canais da configuração), como a do Chrome; saída em float
     * antes da trava. Para comparar a cadeia inteira com o motor web sem o arredondamento de 16 bits.
     */
    size_t processFloatInput(const float *in, size_t inputFrames, float *out, size_t outCapacityFrames);
    /**
     * Depois do fim da música: o que os efeitos ainda soam com a entrada em silêncio (a cauda do reverb, o
     * chiado, a chuva), como o grafo do motor web continua depois que a fonte acaba. Sempre `frames` quadros.
     */
    size_t tailFloat(float *out, size_t frames);
    /**
     * Entrega exatamente `frames` quadros (float, antes da trava), lendo de `in` só o que precisar; `consumed`
     * diz quantos quadros de entrada foram usados. Menos que `frames` só quando a entrada acaba.
     */
    size_t pullFloat(const int16_t *in, size_t inputFrames, size_t &consumed, float *out, size_t frames);
    /** A trava do volume geral (se ligada) e a conversão para 16 bits de um bloco em float. */
    void guardToInt16(float *w, size_t frames, int16_t *out) const;

    /** Posição de leitura na entrada, em quadros desde o último reset (para o mapa de posição). */
    double readPosition() const { return speed_.readPosition(); }

    /** Ao pular para outro ponto da música: zera caudas, linhas de atraso e a leitura. */
    void reset();

    /** Constante de tempo das trocas ao vivo (LIVE_PARAM_SMOOTH_TIME_CONSTANT do motor web). */
    static constexpr double kSmoothSeconds = 0.015;
    /** `pullFloat` entrega a entrada à velocidade em pedaços deste tamanho. */
    static constexpr size_t kPullChunk = 64;

private:
    struct Effects {
        bool active = false;
        FilterSettings filters;
        double saturation = 0.0;
        ReverbRoom reverbRoom = ReverbRoom::None;
        double reverbWet = 0.0;
        bool pan8d = false;
        double pan8dRateHz = 0.14;
        double wowFlutter = 0.0;
        double tapeHiss = 0.0;
        double rainLevel = 0.0;
        double stormLevel = 0.0;
        /** Como `reverbActive` do motor web: efeitos ligados, com sala e quantidade. */
        bool reverbOn() const { return active && reverbRoom != ReverbRoom::None && reverbWet > 0; }
        /** pan8dDepth do motor web: 0,85 com os efeitos e o 8D ligados, senão 0. */
        double panDepth() const { return active && pan8d ? Pan8D::kDepth : 0.0; }
    };

    template <typename Out>
    size_t drainTo(Out *out, size_t outCapacityFrames, bool endOfStream);
    template <typename In, typename Out>
    size_t processTo(const In *in, size_t inputFrames, Out *out, size_t outCapacityFrames, size_t *consumedOut);
    template <typename In>
    void pushInput(const In *src, size_t frames);
    void emit(float *w, size_t frames, int16_t *dst) const { guardToInt16(w, frames, dst); }
    void emit(const float *w, size_t frames, float *dst) const { std::copy(w, w + frames * 2, dst); }
    void applyInputGain(float *w, size_t frames);
    void applyEffects(float *w, size_t frames);
    /** O caminho dos efeitos em `w`; devolve true quando `dry_` tem a parte do som original a somar. */
    bool applyEffectsPath(float *w, size_t frames);
    void snapToTarget();
    bool filtersSettled() const;
    void glideFilters();

    EngineConfig config_;
    Varispeed speed_;
    FilterChain filters_;
    Saturator saturator_;
    Reverb reverb_;
    Pan8D pan_;
    Tape tape_;
    TapeHiss hiss_;
    LoudnessMeter meter_;
    RainLayers rain_;
    Limiter limiter_;
    PeakGuard peakGuard_;
    bool peakGuardOn_ = true;
    MasterGuard masterGuard_;
    bool masterGuardOn_ = true;
    Effects target_;
    FilterSettings current_;   // ajustes dos filtros neste instante (deslizando até target_)
    float inputGain_ = 1.0f;        // ganho da entrada neste instante
    float inputGainTarget_ = 1.0f;
    double inputGainStep_;          // por quadro
    double activeGain_ = 0.0;  // 0 = só o som original, 1 = só o filtrado
    double gainStep_;          // por quadro
    double filterStep_;        // por sub-bloco de kGlideFrames
    std::vector<float> work_;  // estéreo intercalado, alocado uma vez
    std::vector<float> dry_;   // o som original (desligado ou na troca), somado depois do limitador
};

/** 16 bits → float em [-1, 1). */
inline float toFloat(int16_t s) { return static_cast<float>(s) * (1.0f / 32768.0f); }
inline float toFloat(float s) { return s; }

/** float → 16 bits, arredondando para o mais próximo e travando nos limites. */
int16_t toInt16(float x);

/**
 * Liga o "flush-to-zero" (números minúsculos viram zero, o que evita travar o processador na
 * cauda do reverb) enquanto o objeto existe, e restaura o estado anterior ao sair.
 */
class ScopedFlushToZero {
public:
    ScopedFlushToZero();
    ~ScopedFlushToZero();
    ScopedFlushToZero(const ScopedFlushToZero &) = delete;
    ScopedFlushToZero &operator=(const ScopedFlushToZero &) = delete;

private:
    uint64_t saved_ = 0;
};

}  // namespace slowcore
