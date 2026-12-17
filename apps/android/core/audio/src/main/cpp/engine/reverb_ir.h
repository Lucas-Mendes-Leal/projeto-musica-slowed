// SlowCore Nativo · resposta ao impulso do reverb (N4.5a): as 4 salas do motor web, geradas por
// código com a mesma semente e a mesma conta de `apps/extension/src/audio/impulseResponse.ts`
// (ruído mulberry32 → envelope → amortecimento → largura estéreo → pico 0,5), e a normalização que o
// `ConvolverNode` do Chromium aplica com `normalize = true` (third_party/blink/renderer/platform/audio/
// reverb.cc, licença BSD do Chromium).
#pragma once

#include <cstdint>
#include <vector>

namespace slowcore {

enum class ReverbRoom { None, Room, Hall, Cathedral, Dream };

struct ReverbProfile {
    double durationSeconds;
    double decay;
    double preDelaySeconds;
    double damping;
    double stereoWidth;
};

struct ImpulseResponse {
    std::vector<float> left, right;
    float sampleRate = 44100.f;
    size_t length() const { return left.size(); }
};

namespace reverb {

constexpr uint32_t kDefaultSeed = 0x534c4f57;

/** IMPULSE_RESPONSE_PROFILES do motor web (sala None não tem perfil). */
const ReverbProfile &profile(ReverbRoom room);

/** "room", "hall", "cathedral", "dream"; qualquer outro nome é None. */
ReverbRoom roomFromName(const char *name);

/** generateImpulseResponseChannels: a mesma resposta, amostra a amostra. */
ImpulseResponse generate(ReverbRoom room, float sampleRate, uint32_t seed = kDefaultSeed);

/**
 * CalculateNormalizationScale do Chromium: 1 / RMS de todos os canais × 10^(−58/20) × 44100/taxa.
 * A soma dos quadrados é feita em float e em 8 trilhas, como o Chromium no PC (AVX). No Android o
 * WebView soma em 4 (NEON); a escala muda ~1e-5 (0,0001 dB), inaudível.
 */
float normalizationScale(const ImpulseResponse &ir);

}  // namespace reverb
}  // namespace slowcore
