// SlowCore Nativo · motor de som (Fase 18, ADR 014).
// C++17 puro: nada de Android, nada de JNI e nenhuma alocação durante o processamento.
// O mesmo código compila no app (NDK) e no PC (MSVC/CMake) para os testes de som.
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace slowcore {

struct EngineConfig {
    float sampleRate = 44100.f;
    /** Canais da entrada: 1 (mono) ou 2 (estéreo). A saída é sempre estéreo. */
    int inputChannels = 2;
    /** Maior bloco processado de uma vez; blocos maiores são divididos. */
    size_t maxBlockFrames = 8192;
};

/**
 * N4.1a: a cadeia ainda não tem efeitos. A entrada em 16 bits vira float, passa pela cadeia e
 * volta a 16 bits; sem efeito, a saída é igual à entrada, amostra por amostra (mono vira
 * estéreo com o mesmo som nos dois lados, como no Web Audio). Os efeitos entram a partir da N4.2.
 */
class Engine {
public:
    explicit Engine(const EngineConfig &config);

    const EngineConfig &config() const { return config_; }

    /** Quadros de saída que cabem com segurança para `inputFrames` de entrada. */
    size_t maxOutputFrames(size_t inputFrames) const;

    /**
     * Processa PCM 16 bits intercalado. Escreve estéreo intercalado em `out` e devolve os quadros
     * escritos (no máximo `outCapacityFrames`).
     */
    size_t process(const int16_t *in, size_t inputFrames, int16_t *out, size_t outCapacityFrames);

    /** Ao pular para outro ponto da música: zera caudas e linhas de atraso. */
    void reset();

private:
    EngineConfig config_;
    std::vector<float> work_;  // estéreo intercalado, alocado uma vez
};

/** 16 bits → float em [-1, 1). */
inline float toFloat(int16_t s) { return static_cast<float>(s) * (1.0f / 32768.0f); }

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
