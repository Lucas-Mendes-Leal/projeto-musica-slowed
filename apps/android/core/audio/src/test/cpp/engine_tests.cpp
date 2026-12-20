// Testes do núcleo do motor no PC, sem Android (ADR 014).
//  - N4.1b · "sem efeito = original": em 1x e sem efeitos, sai exatamente o que entrou.
//  - N4.2a · velocidade e tom: a mesma conta do Chromium, em blocos de qualquer tamanho, com a
//    duração e a frequência certas e igual às renderizações do Chrome (--stages).
//  - N4.5a · reverb: a resposta ao impulso das 4 salas igual à gerada no Chrome e a mesma escala do
//    ConvolverNode (normalize = true).
//  - N4.5b · reverb: a convolução sem atraso igual à conta direta em qualquer tamanho de bloco; contra o
//    ConvolverNode e o caminho do reverb do Chrome, resíduo ≤ −60 dB, RT60 ±5% e seco/molhado ±0,1 dB.
//  - N4.6c · chuva: volume igual ao do motor web (valores do próprio rainTextures.ts), filtros do medidor
//    contra o Chrome, medida a cada 200 ms, conversão de taxa do loop, chuva no motor (entra depois da
//    primeira medida, segue a música, some no Normal).
//  - N4.6b · fita: wow/flutter e chiado contra o Chrome; desvio de afinação e nível do chiado medidos;
//    liga e desliga sem estalo e, desligada, igual ao som sem fita.
//  - N4.6a · 8D: contra o StereoPanner + oscilador do Chrome; ritmo e lado medidos no som; liga e
//    desliga sem estalo e, desligado, o som igual ao sem 8D.
//  - N4.5c · reverb no motor: igual às peças separadas; trocar de sala deixa a cauda antiga terminar;
//    trocas de sala e quantidade sem estalo; no Normal a cauda acaba sozinha e o som volta ao original.
//  - N4.4 · saturação: igual ao Chrome (WaveShaper 2x), harmônicos ímpares, igual em qualquer bloco
//    e troca ao vivo sem estalo.
//  - N4.3b · filtros no motor: ligados desde o começo = filtros puros; trocar ao vivo desliza sem
//    estalo e chega ao preset novo; desligado = original.
//  - N4.3a · filtros: ganho certo por faixa, igual em blocos de qualquer tamanho e igual às
//    renderizações do Chrome só com os 5 BiquadFilterNode (--stages).
// Uso: engine_tests [pasta com WAV PCM 16 bits] [--stages <pasta stages do Chrome> --signals <pasta
//      dos sinais em float>]  (ex.: data/audio-reference/signals-pcm16,
//      data/audio-reference/web/<navegador>/stages e data/audio-reference/signals)
//      engine_tests --dump <full-settings.tsv> <stages> <signals> [i/n]: só toca a cadeia inteira e manda o
//      som pela saída padrão (N4.8b, usado pelo compare-device.mjs no celular e no PC)
//      engine_tests --peaks <os mesmos>: só o pico de cada gravação, sem a trava extra de pico verdadeiro, como o
//      Chrome; --peaks-guard: com ela, como no app (N4.8c, usados pelo true-peak-stress.mjs)
//      engine_tests --dump-guard <os mesmos>: o --dump com a trava extra, como no app (N4.8d, usado pelo abx.mjs)
#include <algorithm>
#include <functional>
#include <cctype>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstdio>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <limits>
#include <map>
#include <memory>
#include <stdexcept>
#include <string>
#include <type_traits>
#include <vector>
#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#endif

#include "crossfade.h"
#include "engine.h"
#include "filters.h"
#include "pan8d.h"
#include "peakguard.h"
#include "tape.h"
#include "rain.h"
#include "reverb.h"
#include "reverb_ir.h"
#include "saturation.h"

namespace fs = std::filesystem;
using slowcore::Engine;
using slowcore::EngineConfig;
using slowcore::FilterChain;
using slowcore::FilterSettings;
using slowcore::Saturator;
using slowcore::Varispeed;

static int g_failures = 0;
static int g_checks = 0;

#define CHECK(cond, ...)                                  \
    do {                                                  \
        ++g_checks;                                       \
        if (!(cond)) {                                    \
            ++g_failures;                                 \
            std::printf("FALHOU %s:%d: ", __FILE__, __LINE__); \
            std::printf(__VA_ARGS__);                     \
            std::printf("\n");                            \
        }                                                 \
    } while (0)

// Passa `in` pelo motor em blocos do tamanho dado e devolve a saída estéreo.
static std::vector<int16_t> run(const std::vector<int16_t> &in, int channels, size_t block, float rate = 44100.f,
                                size_t maxBlock = 8192, bool resetHalfway = false) {
    EngineConfig cfg;
    cfg.sampleRate = rate;
    cfg.inputChannels = channels;
    cfg.maxBlockFrames = maxBlock;
    Engine engine(cfg);
    const size_t frames = in.size() / static_cast<size_t>(channels);
    std::vector<int16_t> out(frames * 2, 0x5A5A);
    size_t done = 0;
    while (done < frames) {
        if (resetHalfway && done >= frames / 2 && done < frames / 2 + block) engine.reset();
        const size_t n = std::min(block, frames - done);
        slowcore::ScopedFlushToZero ftz;
        const size_t written = engine.process(in.data() + done * channels, n, out.data() + done * 2, n);
        CHECK(written == n, "bloco de %zu quadros devolveu %zu", n, written);
        done += n;
    }
    return out;
}

static size_t firstDiff(const std::vector<int16_t> &a, const std::vector<int16_t> &b) {
    if (a.size() != b.size()) return 0;
    for (size_t i = 0; i < a.size(); ++i)
        if (a[i] != b[i]) return i;
    return SIZE_MAX;
}

// N4.7c1: o motor termina na trava do volume geral (como o tocador antigo). Sem efeito, a saída é a
// entrada passada só pela trava: igual abaixo de −1,45 dBFS, arredondada acima.
static void guardFloat(std::vector<float> &w) {
    static const slowcore::MasterGuard guard;
    guard.process(w.data(), w.size() / 2);
}

static std::vector<int16_t> guardedInt16(const std::vector<int16_t> &in) {
    std::vector<float> w(in.size());
    for (size_t i = 0; i < in.size(); ++i) w[i] = slowcore::toFloat(in[i]);
    if (w.size() % 2) w.push_back(0.0f);
    guardFloat(w);
    std::vector<int16_t> out(in.size());
    for (size_t i = 0; i < in.size(); ++i) out[i] = slowcore::toInt16(w[i]);
    return out;
}

// Todos os 65.536 valores de 16 bits, nos dois canais (o direito ao contrário).
static std::vector<int16_t> everyValueStereo() {
    std::vector<int16_t> v;
    v.reserve(65536 * 2);
    for (int n = -32768; n <= 32767; ++n) {
        v.push_back(static_cast<int16_t>(n));
        v.push_back(static_cast<int16_t>(-1 - n));
    }
    return v;
}

static void testEveryValueStereo() {
    const auto in = everyValueStereo();
    const auto want = guardedInt16(in);
    size_t changed = 0;
    for (size_t i = 0; i < in.size(); ++i) changed += in[i] != want[i];
    const double knee = std::pow(10.0, slowcore::MasterGuard::kKneeDb / 20.0) * 32768.0;
    size_t aboveKnee = 0;
    for (int16_t v : in) aboveKnee += std::abs(int(v)) > knee;
    CHECK(changed > 0 && changed <= aboveKnee, "a trava mudou %zu amostras (acima do joelho: %zu)", changed, aboveKnee);
    for (size_t block : {size_t(1), size_t(7), size_t(441), size_t(8191), size_t(8192), size_t(8193), size_t(65536)}) {
        const auto out = run(in, 2, block);
        const size_t at = firstDiff(want, out);
        CHECK(at == SIZE_MAX, "estéreo, bloco %zu: amostra %zu entrou %d e saiu %d (esperado %d)", block, at, in[at], out[at],
              want[at]);
    }
}

static void testEveryValueMono() {
    std::vector<int16_t> in;
    for (int n = -32768; n <= 32767; ++n) in.push_back(static_cast<int16_t>(n));
    const auto out = run(in, 1, 1000);
    const auto want = guardedInt16(in);
    bool ok = out.size() == in.size() * 2;
    size_t bad = 0;
    for (size_t i = 0; ok && i < in.size(); ++i) {
        if (out[2 * i] != want[i] || out[2 * i + 1] != want[i]) {
            ok = false;
            bad = i;
        }
    }
    CHECK(ok, "mono: quadro %zu não saiu igual nos dois lados", bad);
}

static void testResetAndSmallBuffers() {
    const auto in = everyValueStereo();
    const auto want = guardedInt16(in);
    // pular para outro ponto (reset) no meio não muda nada sem efeito
    CHECK(firstDiff(want, run(in, 2, 4096, 48000.f, 8192, true)) == SIZE_MAX, "reset no meio mudou a saída");
    // bloco interno pequeno: o motor divide sozinho
    CHECK(firstDiff(want, run(in, 2, 50000, 44100.f, 256)) == SIZE_MAX, "bloco interno de 256 mudou a saída");

    // saída menor que a entrada: escreve só o que cabe e não passa do fim
    EngineConfig cfg;
    Engine engine(cfg);
    std::vector<int16_t> src(100 * 2, 1234), dst(60 * 2 + 2, 0x5A5A);
    const size_t written = engine.process(src.data(), 100, dst.data(), 60);
    CHECK(written == 60, "capacidade 60 devolveu %zu", written);
    CHECK(dst[120] == 0x5A5A && dst[121] == 0x5A5A, "escreveu depois do fim da saída");
    // o que não coube não se perde: sai na chamada seguinte
    std::vector<int16_t> rest(100 * 2, 0);
    const size_t more = engine.process(nullptr, 0, rest.data(), 100);
    CHECK(more == 40 && rest[0] == 1234 && rest[79] == 1234, "o resto saiu %zu quadros", more);
    CHECK(engine.maxOutputFrames(1000) >= 1000 && engine.maxOutputFrames(1000) <= 1003,
          "em 1x, a saída cabe no tamanho da entrada (%zu)", engine.maxOutputFrames(1000));
}

static void testConversions() {
    CHECK(slowcore::toInt16(1.0f) == 32767, "1.0 vira 32767");
    CHECK(slowcore::toInt16(-1.0f) == -32768, "-1.0 vira -32768");
    CHECK(slowcore::toInt16(4.0f) == 32767 && slowcore::toInt16(-4.0f) == -32768, "acima do limite trava");
    CHECK(slowcore::toInt16(1.5f / 32768.f) == 2 && slowcore::toInt16(0.5f / 32768.f) == 0, "empate vai para o par");
    CHECK(slowcore::toInt16(1.0e-30f) == 0, "número minúsculo vira zero");
}

// ---- WAV PCM 16 bits (gerados por npm run signals no pacote audio-reference) ----
struct Wav {
    int channels = 0;
    int rate = 0;
    std::vector<int16_t> samples;
};

static bool readWav16(const fs::path &path, Wav &wav) {
    std::ifstream f(path, std::ios::binary);
    std::vector<char> b((std::istreambuf_iterator<char>(f)), std::istreambuf_iterator<char>());
    auto u16 = [&](size_t at) { return static_cast<uint16_t>(static_cast<uint8_t>(b[at]) | (static_cast<uint8_t>(b[at + 1]) << 8)); };
    auto u32 = [&](size_t at) { return static_cast<uint32_t>(u16(at)) | (static_cast<uint32_t>(u16(at + 2)) << 16); };
    if (b.size() < 44 || std::memcmp(b.data(), "RIFF", 4) != 0 || std::memcmp(b.data() + 8, "WAVE", 4) != 0) return false;
    size_t at = 12;
    bool fmtOk = false;
    while (at + 8 <= b.size()) {
        const uint32_t size = u32(at + 4);
        if (std::memcmp(b.data() + at, "fmt ", 4) == 0) {
            fmtOk = u16(at + 8) == 1 && u16(at + 22) == 16;
            wav.channels = u16(at + 10);
            wav.rate = static_cast<int>(u32(at + 12));
        } else if (std::memcmp(b.data() + at, "data", 4) == 0 && fmtOk) {
            const size_t n = std::min<size_t>(size, b.size() - at - 8) / 2;
            wav.samples.resize(n);
            std::memcpy(wav.samples.data(), b.data() + at + 8, n * 2);  // little-endian, como o PC e o celular
            return wav.channels >= 1 && wav.channels <= 2;
        }
        at += 8 + size + (size & 1);
    }
    return false;
}

// WAV em float 32 bits (formato 3), como os sinais e as renderizações do Chrome.
struct WavF {
    int channels = 0;
    int rate = 0;
    std::vector<float> samples;
};

static bool readWavFloat(const fs::path &path, WavF &wav) {
    std::ifstream f(path, std::ios::binary);
    std::vector<char> b((std::istreambuf_iterator<char>(f)), std::istreambuf_iterator<char>());
    auto u16 = [&](size_t at) { return static_cast<uint16_t>(static_cast<uint8_t>(b[at]) | (static_cast<uint8_t>(b[at + 1]) << 8)); };
    auto u32 = [&](size_t at) { return static_cast<uint32_t>(u16(at)) | (static_cast<uint32_t>(u16(at + 2)) << 16); };
    if (b.size() < 44 || std::memcmp(b.data(), "RIFF", 4) != 0 || std::memcmp(b.data() + 8, "WAVE", 4) != 0) return false;
    size_t at = 12;
    bool fmtOk = false;
    while (at + 8 <= b.size()) {
        const uint32_t size = u32(at + 4);
        if (std::memcmp(b.data() + at, "fmt ", 4) == 0) {
            fmtOk = u16(at + 8) == 3 && u16(at + 22) == 32;
            wav.channels = u16(at + 10);
            wav.rate = static_cast<int>(u32(at + 12));
        } else if (std::memcmp(b.data() + at, "data", 4) == 0 && fmtOk) {
            const size_t n = std::min<size_t>(size, b.size() - at - 8) / 4;
            wav.samples.resize(n);
            std::memcpy(wav.samples.data(), b.data() + at + 8, n * 4);
            return wav.channels == 2;
        }
        at += 8 + size + (size & 1);
    }
    return false;
}

// ---------------- N4.2a · velocidade e tom ----------------

// Quantos quadros o Chromium gera: soma a taxa a cada quadro até passar do fim.
static size_t expectedFrames(size_t inputFrames, double rate) {
    size_t n = 0;
    for (double pos = 0.0; pos < static_cast<double>(inputFrames); pos += rate) ++n;
    return n;
}

// Passa float estéreo pela velocidade em blocos de entrada do tamanho dado (até o fim do fluxo).
static std::vector<float> runSpeed(const std::vector<float> &in, double rate, size_t block,
                                   size_t outBlock = 4096) {
    const size_t frames = in.size() / 2;
    Varispeed vs(std::max<size_t>(block, 1) + 8);
    vs.setRate(rate);
    std::vector<float> out;
    std::vector<float> tmp(outBlock * 2);
    size_t done = 0;
    auto drain = [&](bool end) {
        for (;;) {
            const size_t n = vs.render(tmp.data(), outBlock, end);
            if (n == 0) break;
            out.insert(out.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(n * 2));
        }
    };
    while (done < frames) {
        const size_t n = std::min({block, frames - done, vs.freeFrames()});
        std::memcpy(vs.inputSlot(n), in.data() + done * 2, n * 2 * sizeof(float));
        vs.commit(n);
        done += n;
        drain(false);
    }
    drain(true);
    return out;
}

// Mesmo caminho do app: 16 bits → motor (process + finish) → 16 bits.
static std::vector<int16_t> runEngineSpeed(const std::vector<int16_t> &in, float speed, float cents, size_t block,
                                           float sampleRate = 44100.f) {
    EngineConfig cfg;
    cfg.sampleRate = sampleRate;
    Engine engine(cfg);
    engine.setSpeed(speed, cents);
    const size_t frames = in.size() / 2;
    std::vector<int16_t> out;
    std::vector<int16_t> tmp;
    size_t done = 0;
    while (done < frames) {
        const size_t n = std::min(block, frames - done);
        tmp.assign(engine.maxOutputFrames(n) * 2, 0);
        const size_t w = engine.process(in.data() + done * 2, n, tmp.data(), tmp.size() / 2);
        out.insert(out.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
        done += n;
    }
    tmp.assign(16 * 2, 0);
    const size_t w = engine.finish(tmp.data(), 16);
    out.insert(out.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
    return out;
}

static std::vector<int16_t> sineInt16(double hz, size_t frames, double sampleRate = 44100.0, double amp = 0.5) {
    std::vector<int16_t> v(frames * 2);
    const double pi = std::acos(-1.0);
    for (size_t i = 0; i < frames; ++i) {
        const auto s = static_cast<int16_t>(std::lround(amp * 32767.0 * std::sin(2.0 * pi * hz * static_cast<double>(i) / sampleRate)));
        v[2 * i] = s;
        v[2 * i + 1] = static_cast<int16_t>(-s);
    }
    return v;
}

// Música de mentira, sem padrão: ruído com semente fixa (para conferir blocos e reset).
static std::vector<int16_t> noiseInt16(size_t frames) {
    std::vector<int16_t> v(frames * 2);
    uint32_t x = 2463534242u;
    for (auto &s : v) {
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        s = static_cast<int16_t>(static_cast<int32_t>(x >> 16) - 32768);
    }
    return v;
}

// Frequência pelo tempo entre subidas por zero (com interpolação), no canal esquerdo.
static double measureHz(const std::vector<int16_t> &v, double sampleRate) {
    const size_t frames = v.size() / 2;
    double first = -1, last = -1;
    int crossings = 0;
    for (size_t i = frames / 10; i + 1 < frames - frames / 10; ++i) {
        const double a = v[2 * i], b = v[2 * (i + 1)];
        if (a < 0 && b >= 0) {
            const double t = static_cast<double>(i) + (-a) / (b - a);
            if (first < 0) first = t;
            else ++crossings;
            last = t;
        }
    }
    return crossings > 0 ? crossings * sampleRate / (last - first) : 0.0;
}

static void testRateFormula() {
    CHECK(Varispeed::rateFor(1.f, 0.f) == 1.0, "1x sem tom tem que dar 1 exato");
    CHECK(Varispeed::rateFor(0.85f, 0.f) == static_cast<double>(0.85f), "a velocidade entra como float (AudioParam)");
    CHECK(Varispeed::rateFor(1.f, -1200.f) == 0.5 && Varispeed::rateFor(1.f, 1200.f) == 2.0, "uma oitava = metade/dobro");
    CHECK(std::fabs(Varispeed::rateFor(1.f, -300.f) - std::pow(2.0, -0.25)) < 1e-15, "-3 semitons");
    CHECK(Varispeed::rateFor(0.1f, 0.f) == Varispeed::kMinRate && Varispeed::rateFor(9.f, 0.f) == Varispeed::kMaxRate,
          "a taxa fica dentro dos limites");
    CHECK(Varispeed::rateFor(NAN, 0.f) == Varispeed::kMinRate, "valor inválido não passa");
}

static void testSpeedBlocksAndLength() {
    const auto in16 = noiseInt16(30000);
    for (float speed : {0.5f, 0.85f, 1.28f, 1.5f}) {
        for (float cents : {0.f, -300.f, 700.f}) {
            const double rate = Varispeed::rateFor(speed, cents);
            const auto whole = runEngineSpeed(in16, speed, cents, in16.size());
            CHECK(whole.size() / 2 == expectedFrames(30000, rate), "%.2fx %+.0f cents: %zu quadros, esperado %zu", speed,
                  cents, whole.size() / 2, expectedFrames(30000, rate));
            for (size_t block : {size_t(1), size_t(7), size_t(128), size_t(441), size_t(8191), size_t(8193)}) {
                const auto out = runEngineSpeed(in16, speed, cents, block);
                const size_t at = firstDiff(whole, out);
                CHECK(at == SIZE_MAX, "%.2fx %+.0f cents, bloco %zu: difere na amostra %zu", speed, cents, block, at);
            }
        }
    }
    // em 1x continua sendo o original, também pelo caminho com fim de fluxo
    CHECK(firstDiff(guardedInt16(in16), runEngineSpeed(in16, 1.f, 0.f, 441)) == SIZE_MAX, "1x pelo caminho novo mudou o som");
}

static void testDurationAndFrequency() {
    const size_t frames = 44100 * 4;
    const auto tone = sineInt16(440.0, frames);
    struct Case { float speed, cents; } cases[] = {{0.85f, 0}, {0.68f, 0}, {1.28f, 0}, {1.f, -300}, {1.f, 700}, {0.8f, -200}};
    for (const auto &c : cases) {
        const double rate = Varispeed::rateFor(c.speed, c.cents);
        const auto out = runEngineSpeed(tone, c.speed, c.cents, 4096);
        const double seconds = static_cast<double>(out.size() / 2) / 44100.0;
        const double wantSeconds = 4.0 / rate;
        CHECK(std::fabs(seconds - wantSeconds) < 1.0 / 44100.0 * 2, "%.2fx %+.0f: durou %.5f s, esperado %.5f s",
              c.speed, c.cents, seconds, wantSeconds);
        const double hz = measureHz(out, 44100.0);
        CHECK(std::fabs(hz - 440.0 * rate) < 0.02, "%.2fx %+.0f: %.3f Hz, esperado %.3f Hz", c.speed, c.cents, hz,
              440.0 * rate);
        std::printf("  %.2fx %+5.0f cents: %.3f s (esperado %.3f), %.3f Hz (esperado %.3f)\n", c.speed, c.cents,
                    seconds, wantSeconds, hz, 440.0 * rate);
    }
}

static void testSpeedChangeAndReset() {
    // trocar a velocidade no meio não pode dar estalo: o tom só muda de altura, sem pulo na onda
    const auto tone = sineInt16(440.0, 44100);
    EngineConfig cfg;
    Engine engine(cfg);
    std::vector<int16_t> out, tmp;
    const size_t block = 441;
    for (size_t done = 0; done < 44100; done += block) {
        if (done == 22050 - 50) engine.setSpeed(0.85f, 0.f);
        if (done == 33075 - 75) engine.setSpeed(1.28f, -300.f);
        tmp.assign(engine.maxOutputFrames(block) * 2, 0);
        const size_t w = engine.process(tone.data() + done * 2, block, tmp.data(), tmp.size() / 2);
        out.insert(out.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
    }
    // maior passo possível do seno de 440 Hz, meia escala, no ritmo mais rápido do teste (1,28x −3 semitons
    // = 1,076x): 2π·473,6/44100·16384 ≈ 1106. Um estalo passaria de muitos milhares.
    int maxStep = 0;
    for (size_t i = 2; i < out.size(); i += 2) maxStep = std::max(maxStep, std::abs(out[i] - out[i - 2]));
    CHECK(maxStep <= 1110, "trocar a velocidade deu um pulo de %d na onda", maxStep);

    // pular para outro ponto (reset) em 0,85x: igual a um motor novo a partir dali
    const auto noise = noiseInt16(20000);
    std::vector<int16_t> second(noise.begin() + 20000, noise.end());
    Engine a(cfg);
    a.setSpeed(0.85f, 0.f);
    tmp.assign(a.maxOutputFrames(10000) * 2, 0);
    a.process(noise.data(), 10000, tmp.data(), tmp.size() / 2);
    a.reset();
    std::vector<int16_t> afterReset;
    tmp.assign(a.maxOutputFrames(10000) * 2, 0);
    size_t w = a.process(second.data(), 10000, tmp.data(), tmp.size() / 2);
    afterReset.insert(afterReset.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
    w = a.finish(tmp.data(), 16);
    afterReset.insert(afterReset.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
    CHECK(firstDiff(afterReset, runEngineSpeed(second, 0.85f, 0.f, 10000)) == SIZE_MAX, "reset em 0,85x deixou resto");
}

// Compara com as renderizações do Chrome só com o AudioBufferSourceNode (npm run reference:web -- --set stages).
static int testChromeStages(const fs::path &stagesDir, const fs::path &signalsDir) {
    int files = 0, identical = 0;
    double worst = 0.0;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        if (paramsDir.parent_path().filename() != "speed") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        float speed = 0, cents = 0;
        if (std::sscanf(paramsDir.filename().string().c_str(), "speed%f_cents%f", &speed, &cents) != 2) continue;
        WavF chrome, input;
        const fs::path inputPath = signalsDir / rateDir / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(inputPath, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), inputPath.string().c_str());
            continue;
        }
        ++files;
        const double rate = Varispeed::rateFor(speed, cents);
        const auto ours = runSpeed(input.samples, rate, 441);
        const size_t n = ours.size() / 2;
        const size_t want = expectedFrames(input.samples.size() / 2, rate);
        CHECK(n == want, "%s: %zu quadros, esperado %zu", entry.path().string().c_str(), n, want);
        size_t diffs = 0;
        double maxDiff = 0.0;
        for (size_t i = 0; i < chrome.samples.size(); ++i) {
            const double ref = chrome.samples[i];
            const double got = i < ours.size() ? ours[i] : 0.0;
            const double d = std::fabs(ref - got);
            if (d != 0.0) ++diffs;
            maxDiff = std::max(maxDiff, d);
        }
        worst = std::max(worst, maxDiff);
        if (diffs == 0) ++identical;
        else std::printf("  quase igual: %s/%s (%zu amostras, máx. %.3g)\n", paramsDir.filename().string().c_str(),
                         entry.path().filename().string().c_str(), diffs, maxDiff);
        // igual ao Chrome: no máximo o último bit do float (a potência de 2 pode arredondar diferente)
        CHECK(maxDiff <= 1e-6, "%s: diferença máxima %.3g em %zu amostras", entry.path().string().c_str(), maxDiff, diffs);
    }
    std::printf("Chrome (só velocidade e tom): %d arquivos, %d idênticos bit a bit, maior diferença %.3g\n", files,
                identical, worst);
    return files;
}

// ---------------- N4.3a · filtros ----------------

static FilterSettings filters(float hp, float lp, float bass, float mid, float treble) {
    FilterSettings f;
    f.highPassHz = hp;
    f.lowPassHz = lp;
    f.bassBoostDb = bass;
    f.midGainDb = mid;
    f.trebleGainDb = treble;
    return f;
}

static const FilterSettings kNeutral = filters(20, 20000, 0, 0, 0);

// Passa float estéreo pelos filtros em blocos do tamanho dado.
static std::vector<float> runFilters(std::vector<float> data, const FilterSettings &f, size_t block,
                                     float sampleRate = 44100.f) {
    FilterChain chain(sampleRate);
    chain.set(f);
    for (size_t at = 0; at < data.size() / 2; at += block)
        chain.process(data.data() + at * 2, std::min(block, data.size() / 2 - at));
    return data;
}

// Ganho (dB) de um seno puro depois de 1 s para o filtro assentar.
static double gainDb(const FilterSettings &f, double hz, float sampleRate = 44100.f) {
    const size_t frames = static_cast<size_t>(sampleRate) * 2;
    std::vector<float> in(frames * 2);
    for (size_t i = 0; i < frames; ++i)
        in[i * 2] = in[i * 2 + 1] = static_cast<float>(0.25 * std::sin(2 * 3.141592653589793 * hz * i / sampleRate));
    const auto out = runFilters(in, f, 512, sampleRate);
    double a = 0, b = 0;
    for (size_t i = frames / 2; i < frames; ++i) {
        a += static_cast<double>(in[i * 2]) * in[i * 2];
        b += static_cast<double>(out[i * 2]) * out[i * 2];
    }
    return 10 * std::log10(b / a);
}

static void testLowPassQ() {
    CHECK(FilterChain::lowPassQFor(20000.f) == 0.707f, "Q acima de 1 kHz");
    CHECK(FilterChain::lowPassQFor(1000.f) == 0.707f, "Q em 1 kHz");
    CHECK(FilterChain::lowPassQFor(400.f) == 2.6f, "Q em 400 Hz");
    CHECK(FilterChain::lowPassQFor(100.f) == 2.6f, "Q abaixo de 400 Hz");
    // computeLowPassQ(950) = round((0.707 + (50/600)*1.893)*1000)/1000 = 0.865
    CHECK(FilterChain::lowPassQFor(950.f) == 0.865f, "Q em 950 Hz: %.4f", FilterChain::lowPassQFor(950.f));
    CHECK(FilterChain::lowPassQFor(520.f) == 2.221f, "Q em 520 Hz: %.4f", FilterChain::lowPassQFor(520.f));
}

// No Web Audio o Q do passa-alta e do passa-baixa é em dB (no corte o ganho é o próprio Q em dB),
// diferente do Q "comum" em que o corte fica em -3 dB.
static void testBandGains() {
    struct Case {
        const char *name;
        FilterSettings f;
        double hz, minDb, maxDb;
    };
    const Case cases[] = {
        {"neutro em 1 kHz", kNeutral, 1000, -0.05, 0.05},
        {"neutro em 100 Hz (leve calombo do passa-alta em 20 Hz)", kNeutral, 100, 0.0, 0.3},
        {"neutro em 10 kHz", kNeutral, 10000, -0.1, 0.1},
        {"graves +10 em 40 Hz", filters(20, 20000, 10, 0, 0), 40, 9.5, 11.2},
        {"graves +10 em 5 kHz (não mexe)", filters(20, 20000, 10, 0, 0), 5000, -0.1, 0.2},
        {"graves -6 em 40 Hz", filters(20, 20000, -6, 0, 0), 40, -6.1, -4.5},
        {"médios +6 em 1 kHz", filters(20, 20000, 0, 6, 0), 1000, 5.9, 6.1},
        {"médios -6 em 1 kHz", filters(20, 20000, 0, -6, 0), 1000, -6.1, -5.9},
        {"médios +6 em 100 Hz (quase nada)", filters(20, 20000, 0, 6, 0), 100, -0.1, 0.4},
        {"agudos +6 em 15 kHz", filters(20, 20000, 0, 0, 6), 15000, 5.5, 6.5},
        {"agudos -6 em 15 kHz", filters(20, 20000, 0, 0, -6), 15000, -6.1, -5.0},
        {"agudos +6 em 200 Hz (não mexe)", filters(20, 20000, 0, 0, 6), 200, -0.1, 0.1},
        {"passa-alta 1200 no corte (Q 0,707 dB = +0,71 dB)", filters(1200, 20000, 0, 0, 0), 1200, 0.6, 0.8},
        {"passa-alta 1200 em 100 Hz", filters(1200, 20000, 0, 0, 0), 100, -60, -40},
        {"passa-baixa 14 kHz no corte (+0,71 dB)", filters(20, 14000, 0, 0, 0), 14000, 0.6, 0.8},
        {"passa-baixa 400 em 4 kHz", filters(20, 400, 0, 0, 0), 4000, -60, -30},
        {"passa-baixa 400 no corte (Q 2,6 dB = +2,6 dB)", filters(20, 400, 0, 0, 0), 400, 2.5, 2.7},
        {"Nightcore: anti-chiado em 18 kHz", filters(20, 16000, 1, 0.5f, 1.5f), 18000, -12, -2},
    };
    for (const auto &c : cases) {
        const double g = gainDb(c.f, c.hz);
        CHECK(g >= c.minDb && g <= c.maxDb, "%s: %.2f dB (esperado %.1f a %.1f)", c.name, g, c.minDb, c.maxDb);
    }
    // 48 kHz: o corte fica na mesma frequência em Hz
    const double g48 = gainDb(filters(20, 14000, 0, 0, 0), 14000, 48000.f);
    CHECK(g48 >= 0.6 && g48 <= 0.8, "passa-baixa 14 kHz a 48 kHz: %.2f dB", g48);
}

static void testFilterBlocksAndReset() {
    std::vector<float> in;
    for (int16_t s : noiseInt16(44100)) in.push_back(s / 32768.f);
    std::vector<float> stereo;
    for (size_t i = 0; i + 1 < in.size(); i += 2) {
        stereo.push_back(in[i]);
        stereo.push_back(in[i + 1]);
    }
    const auto f = filters(120, 4500, 1.5f, 0.5f, -2.5f);
    const auto whole = runFilters(stereo, f, stereo.size() / 2);
    for (size_t block : {1u, 7u, 128u, 441u, 1000u}) {
        const auto got = runFilters(stereo, f, block);
        CHECK(std::memcmp(got.data(), whole.data(), got.size() * sizeof(float)) == 0, "blocos de %zu mudaram o som", block);
    }
    // canais separados: o esquerdo não vaza para o direito
    std::vector<float> left(stereo.size(), 0.f);
    for (size_t i = 0; i < left.size(); i += 2) left[i] = stereo[i];
    const auto onlyLeft = runFilters(left, f, 256);
    bool silentRight = true;
    for (size_t i = 1; i < onlyLeft.size(); i += 2) silentRight = silentRight && onlyLeft[i] == 0.f;
    CHECK(silentRight, "o canal esquerdo vazou para o direito");
    // reset: depois de zerar, o mesmo trecho sai como se fosse o começo
    FilterChain chain(44100.f);
    chain.set(f);
    std::vector<float> a = stereo;
    chain.process(a.data(), 300);
    chain.reset();
    std::vector<float> b = stereo;
    chain.process(b.data(), b.size() / 2);
    CHECK(std::memcmp(b.data(), whole.data(), b.size() * sizeof(float)) == 0, "reset deixou resto");
    // silêncio depois de som: some de vez (sem números minúsculos que deixam o processador lento)
    std::vector<float> tail(44100 * 2 * 4, 0.f);
    std::copy(stereo.begin(), stereo.begin() + 2000, tail.begin());
    const auto out = runFilters(tail, f, 512);
    CHECK(out[out.size() - 2] == 0.f && out.back() == 0.f, "o silêncio não voltou a zero: %g", out.back());
}

// ---------------- N4.3b · filtros ao vivo no motor ----------------

// Seno estéreo em 16 bits, passando pelo motor em blocos; `at` troca os efeitos no quadro dado.
struct EffectChange {
    size_t frame;
    bool active;
    FilterSettings f;
    double sat = 0.0;
    slowcore::ReverbRoom room = slowcore::ReverbRoom::None;
    double wet = 0.0;
    bool pan8d = false;
    double panRate = 0.14;
    double wow = 0.0;
    double hiss = 0.0;
    double rain = 0.0;
};

static std::vector<int16_t> runEngineEffects(const std::vector<int16_t> &in, const std::vector<EffectChange> &changes,
                                             size_t block, float rate = 44100.f) {
    EngineConfig cfg;
    cfg.sampleRate = rate;
    cfg.inputChannels = 2;
    cfg.maxBlockFrames = 4096;
    Engine engine(cfg);
    size_t next = 0;
    if (!changes.empty() && changes[0].frame == 0) {
        engine.setEffects(changes[0].active, changes[0].f, changes[0].sat, changes[0].room, changes[0].wet, changes[0].pan8d,
                         changes[0].panRate, changes[0].wow, changes[0].hiss,
                         changes[0].rain);
        engine.reset();  // como o processador faz ao abrir o fluxo: começa direto nos ajustes
        next = 1;
    }
    std::vector<int16_t> out;
    std::vector<int16_t> tmp(block * 2 + 64);
    const size_t frames = in.size() / 2;
    for (size_t at = 0; at < frames;) {
        size_t n = std::min(block, frames - at);
        if (next < changes.size() && changes[next].frame > at) n = std::min(n, changes[next].frame - at);
        if (next < changes.size() && changes[next].frame == at) {
            const auto &ch = changes[next];
            engine.setEffects(ch.active, ch.f, ch.sat, ch.room, ch.wet, ch.pan8d, ch.panRate, ch.wow, ch.hiss, ch.rain);
            ++next;
            continue;
        }
        const size_t w = engine.process(in.data() + at * 2, n, tmp.data(), block + 32);
        out.insert(out.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
        at += n;
    }
    return out;
}

static std::vector<int16_t> sineStereo(double hz, size_t frames, double amp = 0.5) {
    return sineInt16(hz, frames, 44100.0, amp);  // já estéreo (o direito com o sinal invertido)
}

static double rmsDb(const std::vector<int16_t> &v, size_t fromFrame, size_t toFrame) {
    double e = 0;
    for (size_t i = fromFrame; i < toFrame; ++i) e += static_cast<double>(v[i * 2]) * v[i * 2];
    return 10 * std::log10(e / static_cast<double>(toFrame - fromFrame) + 1e-30);
}

// O estágio final do motor (o limitador da N4.7a e a trava extra da N4.8c), aplicado às peças soltas em blocos de 333
static void limitAll(std::vector<float> &w, float rate = 44100.f) {
    slowcore::Limiter limiter(rate);
    slowcore::PeakGuard guard(rate);
    for (size_t at = 0; at < w.size() / 2; at += 333) {
        const size_t n = std::min<size_t>(333, w.size() / 2 - at);
        limiter.processAll(w.data() + at * 2, n);
        guard.processAll(w.data() + at * 2, n);
    }
}

static void testEngineFiltersFromStart() {
    std::vector<int16_t> noise = noiseInt16(44100);
    const auto f = filters(120, 4500, 1.5f, 0.5f, -2.5f);
    const auto got = runEngineEffects(noise, {{0, true, f}}, 1000);
    std::vector<float> fl(noise.size());
    for (size_t i = 0; i < noise.size(); ++i) fl[i] = slowcore::toFloat(noise[i]);
    auto filtered = runFilters(fl, f, 333);
    limitAll(filtered);
    guardFloat(filtered);
    std::vector<int16_t> want(filtered.size());
    for (size_t i = 0; i < filtered.size(); ++i) want[i] = slowcore::toInt16(filtered[i]);
    CHECK(firstDiff(got, want) == SIZE_MAX, "ligado desde o começo não deu igual aos filtros puros (amostra %zu)",
          firstDiff(got, want));
    // desligado desde o começo: igual à entrada
    const auto off = runEngineEffects(noise, {{0, false, f}}, 1000);
    CHECK(firstDiff(off, guardedInt16(noise)) == SIZE_MAX, "desligado mudou o som");
}

// "Curvatura" (segunda diferença) dividida pelo pico local: num seno de 1 kHz é (2π·1000/44100)² ≈ 0,0203
// em qualquer volume; um estalo (salto ou quebra) faz ela disparar.
template <typename Sample>
static double worstCurvature(const std::vector<Sample> &v, size_t from, size_t to) {
    const size_t frames = v.size() / 2;
    to = std::min(to, frames - 1);
    double worst = 0;
    for (size_t i = std::max<size_t>(from, 1); i < to; ++i) {
        double peak = std::is_integral<Sample>::value ? 1.0 : 1.0 / 32768;
        for (size_t k = i > 220 ? i - 220 : 0; k < std::min(frames, i + 220); ++k) peak = std::max(peak, std::fabs(double(v[k * 2])));
        const double d2 = std::fabs(double(v[(i + 1) * 2]) - 2.0 * v[i * 2] + v[(i - 1) * 2]);
        worst = std::max(worst, d2 / peak);
    }
    return worst;
}

static void testEngineLiveChanges() {
    const size_t sec = 44100;
    // −12 dBFS: com o ganho do Rádio em 1 kHz fica abaixo do limiar do limitador (−4 dBFS)
    const auto in = sineStereo(1000, sec * 4, 0.25);
    const double natural = worstCurvature(in, 1000, 3000);
    const auto nightcore = filters(20, 16000, 1, 0.5f, 1.5f);
    const auto radio = filters(380, 3000, -5.5f, 4, -4.5f);
    const std::vector<EffectChange> changes = {
        {sec + 11, true, nightcore}, {sec * 2 + 37, true, radio}, {sec * 3 + 5, false, radio}};
    const size_t around[] = {sec + 11, sec * 2 + 37, sec * 3 + 5};
    for (size_t block : {64u, 1024u, 4096u}) {
        const auto out = runEngineEffects(in, changes, block);
        CHECK(out.size() == in.size(), "blocos de %zu: tamanho mudou", block);
        for (size_t at : around) {
            const double c = worstCurvature(out, at - 200, at + 4000);
            CHECK(c <= natural * 1.5, "blocos de %zu, troca em %zu: curvatura %.4f (seno: %.4f) — estalo", block, at, c,
                  natural);
        }
        // chega aos ganhos do preset novo (medido no fim de cada trecho) e volta ao original
        const double ref = rmsDb(in, 0, sec);
        const double nc = rmsDb(out, sec + sec / 2, sec * 2) - ref;
        const double rd = rmsDb(out, sec * 2 + sec / 2, sec * 3) - ref;
        CHECK(std::fabs(nc - gainDb(nightcore, 1000)) < 0.05, "Nightcore em 1 kHz: %.2f dB, esperado %.2f", nc,
              gainDb(nightcore, 1000));
        CHECK(std::fabs(rd - gainDb(radio, 1000)) < 0.05, "Rádio em 1 kHz: %.2f dB, esperado %.2f", rd, gainDb(radio, 1000));
        const size_t back = sec * 3 + sec / 2;
        CHECK(firstDiff(std::vector<int16_t>(out.begin() + back * 2, out.end()),
                        std::vector<int16_t>(in.begin() + back * 2, in.end())) == SIZE_MAX,
              "blocos de %zu: depois de desligar não voltou ao original", block);
        if (block == 1024u)
            std::printf("Trocas ao vivo: curvatura máx. %.4f (seno puro %.4f); Nightcore %.2f dB e Rádio %.2f dB em 1 kHz\n",
                        std::max({worstCurvature(out, around[0] - 200, around[0] + 4000),
                                  worstCurvature(out, around[1] - 200, around[1] + 4000),
                                  worstCurvature(out, around[2] - 200, around[2] + 4000)}),
                        natural, nc, rd);
    }
    // troca seca (sem deslizar), do original para o Rádio já filtrando: o teste tem que acusar
    std::vector<float> fl(in.size());
    for (size_t i = 0; i < in.size(); ++i) fl[i] = slowcore::toFloat(in[i]);
    const auto filtered = runFilters(fl, radio, 512);
    std::vector<int16_t> abrupt(in.begin(), in.begin() + (sec + 11) * 2);
    for (size_t i = (sec + 11) * 2; i < in.size(); ++i) abrupt.push_back(slowcore::toInt16(filtered[i]));
    const double c = worstCurvature(abrupt, sec - 200, sec + 4000);
    CHECK(c > natural * 3, "o teste de estalo não enxergou a troca seca (%.4f)", c);
}

// ---------------- N4.5c · reverb no motor, ao vivo ----------------

static void testEngineReverbFromStart() {
    using namespace slowcore;
    const size_t sec = 44100;
    const auto in = noiseInt16(sec * 4);
    const auto f = filters(20, 18000, 2, 0, 0.5f);
    for (size_t block : {100u, 1024u, 4096u}) {
        const auto out = runEngineEffects(in, {{0, true, f, 0.0, ReverbRoom::Hall, 0.42}}, block);
        // as peças separadas: filtros → reverb, em float
        std::vector<float> fl(in.size());
        for (size_t i = 0; i < in.size(); ++i) fl[i] = toFloat(in[i]);
        auto w = runFilters(fl, f, 777);
        Reverb rv(44100.f, 4096);
        rv.setRoom(ReverbRoom::Hall);
        rv.setWet(0.42);
        rv.snap();
        for (size_t at = 0; at < w.size() / 2; at += 333) rv.process(w.data() + at * 2, std::min<size_t>(333, w.size() / 2 - at));
        limitAll(w);
        guardFloat(w);
        size_t diffs = 0;
        for (size_t i = 0; i < out.size() && i < w.size(); ++i) diffs += out[i] != toInt16(w[i]);
        CHECK(out.size() == in.size() && diffs == 0, "motor com reverb (blocos de %zu): %zu amostras diferentes das peças", block,
              diffs);
    }
}

static void testReverbRoomSwitchKeepsTail() {
    using namespace slowcore;
    const size_t sec = 44100, frames = sec * 4;
    std::vector<float> one(frames * 2, 0.f), two(frames * 2, 0.f);
    one[(sec / 10) * 2] = one[(sec / 10) * 2 + 1] = 0.5f;  // impulso em 0,1 s
    two = one;
    two[(sec / 2) * 2] = two[(sec / 2) * 2 + 1] = 0.5f;    // e outro em 0,5 s
    auto run = [&](const std::vector<float> &x, bool switchRoom, bool onlySecond) {
        std::vector<float> y = x;
        if (onlySecond) y[(sec / 10) * 2] = y[(sec / 10) * 2 + 1] = 0.f;
        Reverb rv(44100.f, 512);
        rv.setRoom(onlySecond ? ReverbRoom::Room : ReverbRoom::Hall);
        rv.setWet(1.0);
        rv.snap();
        for (size_t at = 0; at < frames; at += 300) {
            if (switchRoom && at == 300 * 44) rv.setRoom(ReverbRoom::Room);  // em ~0,3 s
            rv.process(y.data() + at * 2, std::min<size_t>(300, frames - at));
        }
        return y;
    };
    // só o primeiro impulso: trocar de sala depois dele não muda nada (a cauda do salão segue igual)
    CHECK(run(one, true, false) == run(one, false, false), "trocar de sala cortou ou mudou a cauda da sala antiga");
    // com o segundo impulso: sai a cauda do salão + a sala nova respondendo ao impulso novo
    const auto both = run(two, true, false), hallOnly = run(one, false, false), roomOnly = run(two, false, true);
    double err = 0, peak = 0;
    for (size_t i = (sec / 2) * 2; i < both.size(); ++i) {
        err = std::max(err, std::fabs(double(both[i]) - hallOnly[i] - roomOnly[i]));
        peak = std::max(peak, std::fabs(double(roomOnly[i])));
    }
    CHECK(peak > 0 && err / peak < 1e-5, "depois da troca, a sala nova não respondeu certo (erro %.3g do pico)", err / peak);
}

static void testEngineReverbLive() {
    using namespace slowcore;
    const size_t sec = 44100;
    const auto in = sineStereo(440, sec * 10, 0.4);
    const auto f = filters(20, 18000, 0, 0, 0);
    const std::vector<EffectChange> changes = {{0, true, f, 0.0, ReverbRoom::Hall, 0.36},
                                               {sec * 3 + 11, true, f, 0.0, ReverbRoom::Cathedral, 0.52},
                                               {sec * 4 + 37, true, f, 0.0, ReverbRoom::Room, 0.18},
                                               {sec * 5 + 5, false, f}};
    const size_t around[] = {sec * 3 + 11, sec * 4 + 37, sec * 5 + 5};
    for (size_t block : {64u, 1024u, 4096u}) {
        const auto out = runEngineEffects(in, changes, block);
        CHECK(out.size() == in.size(), "blocos de %zu: tamanho mudou", block);
        double worstRatio = 0;
        for (size_t at : around) {
            // a troca contra o som logo depois dela (o reverb da sala nova ainda crescendo, sem troca)
            const double c = worstCurvature(out, at - 200, at + 2000), after = worstCurvature(out, at + 4000, at + 15000);
            worstRatio = std::max(worstRatio, c / after);
            CHECK(c <= after * 1.5, "blocos de %zu, troca em %zu: curvatura %.4f, logo depois %.4f — estalo", block, at, c, after);
        }
        // no Normal: o som original volta e a cauda do reverb continua soando e some sozinha (medida de
        // 0,3 a 0,6 s depois da troca, quando o caminho dos efeitos já desligou de todo)
        std::vector<int16_t> diff(in.size());
        for (size_t i = 0; i < in.size(); ++i) diff[i] = static_cast<int16_t>(out[i] - in[i]);
        const double ref = rmsDb(in, 0, sec), tail = rmsDb(diff, sec * 5 + sec * 3 / 10, sec * 5 + sec * 6 / 10) - ref,
                     later = rmsDb(diff, sec * 7, sec * 7 + sec / 2) - ref;
        CHECK(tail > -45, "blocos de %zu: a cauda sumiu ao trocar para o Normal (%.1f dB)", block, tail);
        CHECK(later < tail - 10, "blocos de %zu: a cauda não está caindo (%.1f dB → %.1f dB)", block, tail, later);
        const size_t back = sec * 9 + sec / 2;  // depois da cauda mais longa (catedral, desde 4 s)
        CHECK(firstDiff(std::vector<int16_t>(out.begin() + back * 2, out.end()),
                        std::vector<int16_t>(in.begin() + back * 2, in.end())) == SIZE_MAX,
              "blocos de %zu: depois da cauda não voltou ao original", block);
        if (block == 1024u)
            std::printf("Reverb ao vivo: troca/depois até %.2f; cauda no Normal %.1f dB, 2 s depois %.1f dB, depois igual ao original\n",
                        worstRatio, tail, later);
    }
}

// ---------------- N4.4 · saturação ----------------

static std::vector<float> runSaturation(std::vector<float> data, double amount, size_t block, float rate = 44100.f) {
    Saturator sat(4096);
    sat.setAmount(amount, rate);
    sat.reset();
    for (size_t at = 0; at < data.size() / 2; at += block)
        sat.process(data.data() + at * 2, std::min(block, data.size() / 2 - at));
    return data;
}

// Amplitude (pico) de um harmônico pela correlação com seno e cosseno, no canal esquerdo.
static double harmonic(const std::vector<float> &v, double hz, double rate, size_t from, size_t to) {
    double s = 0, c = 0;
    for (size_t i = from; i < to; ++i) {
        const double ph = 2 * 3.141592653589793 * hz * i / rate;
        s += v[i * 2] * std::sin(ph);
        c += v[i * 2] * std::cos(ph);
    }
    return 2 * std::sqrt(s * s + c * c) / static_cast<double>(to - from);
}

static void testSaturationCurveAndHarmonics() {
    float curve[Saturator::kCurveSize];
    Saturator::makeCurve(0.45, curve);
    CHECK(curve[0] == -1.0f && curve[Saturator::kCurveSize - 1] == 1.0f, "a curva vai de -1 a 1");
    CHECK(std::fabs(Saturator::curveValue(0.f, curve)) < 2e-3f, "a curva passa perto do zero no meio");
    CHECK(Saturator::curveValue(5.f, curve) == 1.0f && Saturator::curveValue(-5.f, curve) == -1.0f, "fora de [-1,1] prende nas pontas");
    // 1 kHz a 0,5: a saturação cria harmônicos ímpares (3 kHz, 5 kHz) e quase nenhum par
    std::vector<float> in(44100 * 2);
    for (size_t i = 0; i < in.size() / 2; ++i) in[2 * i] = in[2 * i + 1] = static_cast<float>(0.5 * std::sin(2 * 3.141592653589793 * 1000 * i / 44100.0));
    for (double amount : {0.1, 0.45, 1.0}) {
        const auto out = runSaturation(in, amount, 512);
        const double h1 = harmonic(out, 1000, 44100, 4410, 44100), h2 = harmonic(out, 2000, 44100, 4410, 44100);
        const double h3 = harmonic(out, 3000, 44100, 4410, 44100), h5 = harmonic(out, 5000, 44100, 4410, 44100);
        const double thd3 = 20 * std::log10(h3 / h1), even = 20 * std::log10(h2 / h1 + 1e-12);
        std::printf("Saturação %.2f em 1 kHz: fundamental %.3f, 3º harmônico %.1f dB, 5º %.1f dB, 2º %.1f dB\n", amount, h1,
                    thd3, 20 * std::log10(h5 / h1), even);
        CHECK(thd3 > -60 && even < -80, "saturação %.2f: 3º harmônico %.1f dB, 2º %.1f dB", amount, thd3, even);
    }
    // mais saturação, mais harmônico
    const double a = harmonic(runSaturation(in, 0.1, 512), 3000, 44100, 4410, 44100);
    const double b = harmonic(runSaturation(in, 1.0, 512), 3000, 44100, 4410, 44100);
    CHECK(b > a * 3, "mais saturação deveria dar mais 3º harmônico (%.4f → %.4f)", a, b);
}

static void testSaturationBlocksAndLive() {
    std::vector<float> noise;
    for (int16_t s : noiseInt16(30000)) noise.push_back(s / 65536.f);
    const auto whole = runSaturation(noise, 0.42, noise.size() / 2);
    for (size_t block : {1u, 7u, 128u, 441u, 4096u}) {
        const auto got = runSaturation(noise, 0.42, block);
        CHECK(std::memcmp(got.data(), whole.data(), got.size() * sizeof(float)) == 0, "saturação em blocos de %zu mudou o som", block);
    }
    // zero = som intacto
    const auto off = runSaturation(noise, 0.0, 333);
    CHECK(std::memcmp(off.data(), noise.data(), off.size() * sizeof(float)) == 0, "saturação 0 mudou o som");
    // troca ao vivo 0 → 0,45 → 1 → 0 num seno de 1 kHz: sem estalo e termina igual à entrada
    const size_t sec = 44100;
    const auto in = sineStereo(1000, sec * 4);
    const double natural = worstCurvature(in, 1000, 3000);
    EngineConfig cfg;
    cfg.maxBlockFrames = 4096;
    for (size_t block : {64u, 1024u}) {
        Engine engine(cfg);
        const auto flat = filters(20, 20000, 0, 0, 0);
        engine.setEffects(true, flat, 0.0);
        engine.reset();
        std::vector<int16_t> out, tmp(block * 2 + 64);
        const size_t changes[] = {sec + 11, sec * 2 + 37, sec * 3 + 5};
        const double amounts[] = {0.45, 1.0, 0.0};
        size_t next = 0;
        for (size_t at = 0; at < in.size() / 2;) {
            size_t n = std::min(block, in.size() / 2 - at);
            if (next < 3 && changes[next] > at) n = std::min(n, changes[next] - at);
            if (next < 3 && changes[next] == at) {
                engine.setEffects(true, flat, amounts[next++]);
                continue;
            }
            const size_t w = engine.process(in.data() + at * 2, n, tmp.data(), block + 32);
            out.insert(out.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
            at += n;
        }
        // referência: a curvatura do próprio som parado depois de cada troca (o seno saturado tem
        // "cantos" naturais); a troca não pode passar disso (+10 %)
        for (size_t k = 0; k < 3; ++k) {
            const size_t at = changes[k];
            const double steady = std::max(worstCurvature(out, at - 8000, at - 4000), worstCurvature(out, at + 8000, at + 12000));
            const double atChange = worstCurvature(out, at - 200, at + 4000);
            CHECK(atChange <= steady * 1.1 + 1e-9, "blocos de %zu, troca para %.2f: curvatura %.4f (parado %.4f) — estalo", block,
                  amounts[k], atChange, steady);
            if (block == 1024u)
                std::printf("Saturação ao vivo → %.2f: curvatura na troca %.4f, parado %.4f (seno puro %.4f)\n", amounts[k], atChange,
                            steady, natural);
        }
    }
}

// Compara com as renderizações do Chrome só com a saturação (npm run reference:web -- --set stages).
static int testChromeSaturation(const fs::path &stagesDir) {
    int files = 0, identical = 0;
    double worst = 0.0;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        if (paramsDir.parent_path().filename() != "saturation") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        const std::string name = paramsDir.filename().string();
        if (name.rfind("sat", 0) != 0) continue;
        const double amount = std::stod(name.substr(3));
        WavF chrome, input;
        const fs::path chromeInput = stagesDir / rateDir / "speed" / "speed1_cents0" / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(chromeInput, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), chromeInput.string().c_str());
            continue;
        }
        input.samples.resize(chrome.samples.size());
        ++files;
        const auto ours = runSaturation(input.samples, amount, 441, static_cast<float>(input.rate));
        size_t diffs = 0;
        double maxDiff = 0.0;
        for (size_t i = 0; i < chrome.samples.size(); ++i) {
            const double d = std::fabs(static_cast<double>(chrome.samples[i]) - ours[i]);
            if (d != 0.0) ++diffs;
            maxDiff = std::max(maxDiff, d);
        }
        worst = std::max(worst, maxDiff);
        if (diffs == 0) ++identical;
        else std::printf("  quase igual: %s/%s (%zu amostras, máx. %.3g)\n", name.c_str(), entry.path().filename().string().c_str(),
                         diffs, maxDiff);
        CHECK(maxDiff <= 1e-6, "%s: diferença máxima %.3g em %zu amostras", entry.path().string().c_str(), maxDiff, diffs);
    }
    std::printf("Chrome (só saturação): %d arquivos, %d idênticos bit a bit, maior diferença %.3g\n", files, identical, worst);
    // a soma tem que ser na ordem do Chromium: fora dela quase nada sai idêntico (só abaixo de 1e-6)
    CHECK(identical * 10 >= files * 9, "só %d de %d idênticos ao Chrome (a ordem da soma mudou?)", identical, files);
    return files;
}

// ---------------- N4.5a · resposta ao impulso do reverb ----------------

static void testImpulseResponseBasics() {
    using namespace slowcore;
    const auto ir = reverb::generate(ReverbRoom::Hall, 44100.f);
    CHECK(ir.length() == 105840, "hall a 44,1 kHz: %zu amostras (2,4 s)", ir.length());
    size_t firstNonZero = 0;
    while (firstNonZero < ir.length() && ir.left[firstNonZero] == 0.f && ir.right[firstNonZero] == 0.f) ++firstNonZero;
    CHECK(firstNonZero == 970, "pré-atraso do hall: começa em %zu (22 ms = 970)", firstNonZero);
    float peak = 0;
    for (size_t i = 0; i < ir.length(); ++i) peak = std::max({peak, std::fabs(ir.left[i]), std::fabs(ir.right[i])});
    CHECK(std::fabs(peak - 0.5f) < 1e-6f, "pico da resposta %.7f (esperado 0,5)", peak);
    // a mesma semente dá a mesma resposta; outra semente, outra
    const auto again = reverb::generate(ReverbRoom::Hall, 44100.f);
    CHECK(again.left == ir.left && again.right == ir.right, "a resposta mudou com a mesma semente");
    CHECK(reverb::generate(ReverbRoom::Hall, 44100.f, 1).left != ir.left, "outra semente deu a mesma resposta");
    CHECK(reverb::generate(ReverbRoom::None, 44100.f).length() == 0, "sala None deveria ser vazia");
    // a escala do Chromium a 48 kHz é 44100/48000 da escala a 44,1 kHz para a mesma potência
    auto copy = ir;
    copy.sampleRate = 48000.f;
    const double ratio = reverb::normalizationScale(copy) / reverb::normalizationScale(ir);
    CHECK(std::fabs(ratio - 44100.0 / 48000.0) < 1e-6, "escala por taxa: %.7f", ratio);
}

static int testChromeImpulseResponses(const fs::path &stagesDir, const fs::path &signalsDir) {
    using namespace slowcore;
    int files = 0, identical = 0;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().filename() != "impulse.wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        const std::string stage = paramsDir.parent_path().filename().string();
        if (stage != "ir" && stage != "convolver") continue;
        const std::string name = paramsDir.filename().string();
        const ReverbRoom room = reverb::roomFromName(name.substr(4).c_str());
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        WavF chrome;
        if (!readWavFloat(entry.path(), chrome)) {
            CHECK(false, "não consegui ler %s", entry.path().string().c_str());
            continue;
        }
        const auto ir = reverb::generate(room, static_cast<float>(chrome.rate));
        ++files;
        if (stage == "ir") {
            // a resposta gerada no Chrome, amostra a amostra
            CHECK(chrome.samples.size() == ir.length() * 2, "%s: %zu quadros, esperado %zu", entry.path().string().c_str(),
                  chrome.samples.size() / 2, ir.length());
            size_t diffs = 0;
            double maxDiff = 0;
            for (size_t i = 0; i < ir.length() && i * 2 + 1 < chrome.samples.size(); ++i) {
                const double dl = std::fabs(double(chrome.samples[2 * i]) - ir.left[i]);
                const double dr = std::fabs(double(chrome.samples[2 * i + 1]) - ir.right[i]);
                diffs += (dl != 0) + (dr != 0);
                maxDiff = std::max({maxDiff, dl, dr});
            }
            if (diffs == 0) ++identical;
            std::printf("Resposta ao impulso %s %s Hz: %zu amostras, %s (máx. %.3g)\n", name.c_str(), rateDir.c_str(),
                        ir.length(), diffs == 0 ? "idêntica ao Chrome" : "QUASE igual", maxDiff);
            CHECK(maxDiff <= 1e-7, "%s: diferença máxima %.3g em %zu amostras", entry.path().string().c_str(), maxDiff, diffs);
        } else {
            // ConvolverNode com um impulso de 0,5: sai a própria resposta × 0,5 × escala, a partir do impulso
            WavF input;
            if (!readWavFloat(signalsDir / rateDir / "impulse.wav", input)) {
                CHECK(false, "não consegui ler o impulso de %s", rateDir.c_str());
                continue;
            }
            size_t at = 0;
            while (at * 2 < input.samples.size() && input.samples[at * 2] == 0.f) ++at;
            const double amp = input.samples[at * 2];
            const double want = amp * reverb::normalizationScale(ir);
            double num = 0, den = 0, peak = 0, err = 0;
            for (size_t i = 0; i < ir.length() && (at + i) * 2 + 1 < chrome.samples.size(); ++i) {
                for (int c = 0; c < 2; ++c) {
                    const double r = c == 0 ? ir.left[i] : ir.right[i];
                    const double y = chrome.samples[(at + i) * 2 + c];
                    num += y * r;
                    den += r * r;
                    peak = std::max(peak, std::fabs(y));
                    err = std::max(err, std::fabs(y - want * r));
                }
            }
            const double got = num / den;
            const double residualDb = 20 * std::log10(err / peak);
            std::printf("ConvolverNode %s %s Hz: escala %.9g (nossa %.9g, diferença %.2g), resíduo %.1f dB do pico\n",
                        name.c_str(), rateDir.c_str(), got / amp, want / amp, got / want - 1, residualDb);
            CHECK(std::fabs(got / want - 1) < 1e-6, "%s: escala do Chrome %.7g, nossa %.7g", entry.path().string().c_str(), got,
                  want);
            CHECK(residualDb < -90, "%s: resíduo %.1f dB", entry.path().string().c_str(), residualDb);
        }
    }
    return files;
}

// ---------------- N4.5b · convolução e reverb ----------------

static std::vector<float> runConvolver(const std::vector<float> &ir, float scale, const std::vector<float> &in,
                                      const std::vector<size_t> &blocks) {
    slowcore::Convolver conv;
    conv.init(ir.data(), ir.size(), scale);
    std::vector<float> out(in.size());
    size_t pos = 0, b = 0;
    while (pos < in.size()) {
        const size_t n = std::min(blocks[b++ % blocks.size()], in.size() - pos);
        conv.process(in.data() + pos, out.data() + pos, n);
        pos += n;
    }
    return out;
}

static void testConvolverExact() {
    // resposta e entrada pseudoaleatórias; a conta direta em double é a verdade
    uint32_t seed = 12345;
    auto rnd = [&seed]() {
        seed = seed * 1664525u + 1013904223u;
        return static_cast<float>(seed >> 8) / 8388608.f - 1.f;
    };
    for (size_t irLen : {size_t(1), size_t(100), size_t(128), size_t(129), size_t(2048), size_t(2049), size_t(20000)}) {
        std::vector<float> ir(irLen), in(irLen + 30000);
        for (auto &v : ir) v = rnd() * 0.3f;
        for (auto &v : in) v = rnd() * 0.5f;
        std::vector<double> want(in.size(), 0.0);
        for (size_t n = 0; n < in.size(); ++n) {
            double sum = 0.0;
            for (size_t m = 0; m < irLen && m <= n; ++m) sum += double(ir[m]) * in[n - m];
            want[n] = sum * 0.7;
        }
        double peak = 0;
        for (double v : want) peak = std::max(peak, std::fabs(v));
        for (const auto &blocks : {std::vector<size_t>{1, 7, 100, 513, 4096}, std::vector<size_t>{128}, std::vector<size_t>{1000}}) {
            const auto got = runConvolver(ir, 0.7f, in, blocks);
            double err = 0;
            for (size_t n = 0; n < in.size(); ++n) err = std::max(err, std::fabs(got[n] - want[n]));
            CHECK(err / peak < 1e-5, "convolução com resposta de %zu, blocos de %zu: erro %.3g do pico", irLen, blocks[0],
                  err / peak);
        }
    }
    // N4.9: as instruções de 4 em 4 somam na mesma ordem da conta um a um, então dá igual bit a bit, em
    // qualquer tamanho de bloco (o começo da resposta; os blocos maiores são conferidos contra o Chrome)
    {
        const size_t taps = slowcore::Convolver::kDirectTaps;
        std::vector<float> ir(taps), in(5000), want(in.size());
        for (auto &v : ir) v = rnd() * 0.3f;
        for (auto &v : in) v = rnd() * 0.5f;
        for (size_t n = 0; n < in.size(); ++n) {
            float sum = 0.f;
            for (size_t m = taps; m-- > 0;) {
                const float tap = ir[m] * 0.7f;
                sum += tap * (n >= m ? in[n - m] : 0.f);
            }
            want[n] = sum;
        }
        for (const auto &blocks : {std::vector<size_t>{1, 2, 3, 5, 15, 17, 21, 64}, std::vector<size_t>{128}, std::vector<size_t>{1152}})
            CHECK(runConvolver(ir, 0.7f, in, blocks) == want, "convolução de 4 em 4 diferente da conta um a um (blocos de %zu)", blocks[0]);
    }
    // reset: depois dele, o mesmo que começar do zero
    std::vector<float> ir(20000), in(40000);
    for (auto &v : ir) v = rnd() * 0.3f;
    for (auto &v : in) v = rnd() * 0.5f;
    slowcore::Convolver conv;
    conv.init(ir.data(), ir.size(), 1.f);
    std::vector<float> a(in.size()), b(in.size());
    conv.process(in.data(), a.data(), 12345);
    conv.reset();
    conv.process(in.data(), a.data(), in.size());
    b = runConvolver(ir, 1.f, in, {in.size()});
    CHECK(a == b, "depois do reset a convolução não recomeçou do zero");
}

// Tempo de queda: integral de Schroeder da cauda e reta entre −5 e −25 dB (T20 × 3).
static double rt60(const std::vector<float> &stereo, size_t from, double rate) {
    std::vector<double> edc(stereo.size() / 2 - from, 0.0);
    double acc = 0;
    for (size_t i = edc.size(); i-- > 0;) {
        const double l = stereo[(from + i) * 2], r = stereo[(from + i) * 2 + 1];
        acc += l * l + r * r;
        edc[i] = acc;
    }
    if (acc <= 0) return 0;
    double t5 = -1, t25 = -1;
    for (size_t i = 0; i < edc.size(); ++i) {
        const double db = 10 * std::log10(edc[i] / edc[0] + 1e-300);
        if (t5 < 0 && db <= -5) t5 = i / rate;
        if (t25 < 0 && db <= -25) { t25 = i / rate; break; }
    }
    return (t25 - t5) * 3.0;
}

struct ReverbCompare {
    double residualDb, peak;
};

static ReverbCompare compareTo(const std::vector<float> &chrome, const std::vector<float> &ours) {
    double peak = 0, err = 0;
    for (size_t i = 0; i < chrome.size() && i < ours.size(); ++i) {
        peak = std::max(peak, std::fabs(double(chrome[i])));
        err = std::max(err, std::fabs(double(chrome[i]) - ours[i]));
    }
    return {20 * std::log10(err / peak + 1e-300), peak};
}

static int testChromeReverb(const fs::path &stagesDir, const fs::path &signalsDir) {
    using namespace slowcore;
    int files = 0;
    double worst = -400, worstRt = 0, worstMix = 0;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        const std::string stage = paramsDir.parent_path().filename().string();
        if (stage != "convolver" && stage != "reverb") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        const std::string name = paramsDir.filename().string();
        const size_t wetAt = name.find("_wet");
        const ReverbRoom room = reverb::roomFromName(name.substr(4, wetAt == std::string::npos ? std::string::npos : wetAt - 4).c_str());
        const double wet = wetAt == std::string::npos ? 1.0 : std::stod(name.substr(wetAt + 4));
        WavF chrome, input;
        // a entrada exata do Chrome é a renderização de velocidade 1 (o sinal é gerado na página)
        fs::path inPath = stagesDir / rateDir / "speed" / "speed1_cents0" / entry.path().filename();
        if (!fs::exists(inPath)) inPath = signalsDir / rateDir / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(inPath, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), inPath.string().c_str());
            continue;
        }
        input.samples.resize(chrome.samples.size());
        ++files;
        std::vector<float> ours = input.samples;
        if (stage == "convolver") {
            // o ConvolverNode sozinho: só o molhado, sem passa-altas
            const ImpulseResponse ir = reverb::generate(room, static_cast<float>(input.rate));
            const float scale = reverb::normalizationScale(ir);
            const size_t frames = ours.size() / 2;
            std::vector<float> ch(frames), out(frames);
            for (int c = 0; c < 2; ++c) {
                for (size_t i = 0; i < frames; ++i) ch[i] = input.samples[i * 2 + c];
                Convolver conv;
                conv.init(c == 0 ? ir.left.data() : ir.right.data(), ir.length(), scale);
                for (size_t pos = 0; pos < frames; pos += 441) conv.process(ch.data() + pos, out.data() + pos, std::min<size_t>(441, frames - pos));
                for (size_t i = 0; i < frames; ++i) ours[i * 2 + c] = out[i];
            }
        } else {
            Reverb rv(static_cast<float>(input.rate), 441);
            rv.setRoom(room);
            rv.setWet(wet);
            rv.snap();
            for (size_t pos = 0; pos < ours.size() / 2; pos += 441)
                rv.process(ours.data() + pos * 2, std::min<size_t>(441, ours.size() / 2 - pos));
        }
        const auto cmp = compareTo(chrome.samples, ours);
        worst = std::max(worst, cmp.residualDb);
        CHECK(cmp.residualDb <= -60, "%s: resíduo %.1f dB do pico", entry.path().string().c_str(), cmp.residualDb);
        const std::string sig = entry.path().stem().string();
        if (sig == "impulse") {
            // a cauda começa depois do impulso (o seco é uma amostra só, em 0,1 s)
            const size_t at = static_cast<size_t>(std::lround(0.1 * input.rate)) + 1;
            const double rc = rt60(chrome.samples, at, input.rate), ro = rt60(ours, at, input.rate);
            worstRt = std::max(worstRt, std::fabs(ro / rc - 1));
            CHECK(std::fabs(ro / rc - 1) <= 0.05, "%s: RT60 %.3f s, Chrome %.3f s", entry.path().string().c_str(), ro, rc);
            double ec = 0, eo = 0;
            for (size_t i = at * 2; i < chrome.samples.size(); ++i) {
                ec += double(chrome.samples[i]) * chrome.samples[i];
                eo += double(ours[i]) * ours[i];
            }
            const double mixDb = 10 * std::log10(eo / ec);
            worstMix = std::max(worstMix, std::fabs(mixDb));
            CHECK(std::fabs(mixDb) <= 0.1, "%s: molhado %.3f dB diferente do Chrome", entry.path().string().c_str(), mixDb);
            std::printf("Reverb %s %s Hz (%s): RT60 %.3f s (Chrome %.3f s), molhado %+.4f dB, resíduo %.1f dB\n", name.c_str(),
                        rateDir.c_str(), stage.c_str(), ro, rc, mixDb, cmp.residualDb);
        }
    }
    std::printf("Chrome (reverb): %d arquivos, resíduo máx. %.1f dB do pico, RT60 até %.2f%%, molhado até %.4f dB\n", files,
                worst, worstRt * 100, worstMix);
    return files;
}

static void testReverbCost() {
    using namespace slowcore;
    const float rate = 48000.f;
    const size_t frames = static_cast<size_t>(rate) * 60, block = 1024;
    std::vector<float> data(frames * 2);
    uint32_t seed = 7;
    for (auto &v : data) {
        seed = seed * 1664525u + 1013904223u;
        v = (static_cast<float>(seed >> 8) / 8388608.f - 1.f) * 0.3f;
    }
    for (ReverbRoom room : {ReverbRoom::Room, ReverbRoom::Cathedral}) {
        Reverb rv(rate, block);
        rv.setRoom(room);
        rv.setWet(0.5);
        rv.snap();
        auto work = data;
        std::vector<double> ms;
        const auto t0 = std::chrono::steady_clock::now();
        for (size_t pos = 0; pos < frames; pos += block) {
            const auto b0 = std::chrono::steady_clock::now();
            rv.process(work.data() + pos * 2, std::min(block, frames - pos));
            ms.push_back(std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - b0).count());
        }
        const double total = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
        const double blockMs = total * 1000 / ms.size();
        const double first = ms[0];
        std::vector<double> rest(ms.begin() + 1, ms.end());
        std::sort(rest.begin(), rest.end());
        std::printf("Custo do reverb (%s, 48 kHz, blocos de 1024 = 21,3 ms): média %.3f ms, 99%% até %.3f ms, pior %.3f ms "
                    "(1º bloco %.3f ms), %.2f%% de um núcleo do PC\n",
                    room == ReverbRoom::Room ? "sala" : "catedral", blockMs, rest[rest.size() * 99 / 100], rest.back(), first,
                    total / 60 * 100);
        CHECK(total < 60.0 * 0.2, "reverb lento demais no PC: %.1f s para 60 s de som", total);
    }
}

// ---------------- N4.6a · 8D ----------------

static int testChromePan8d(const fs::path &stagesDir) {
    using namespace slowcore;
    int files = 0, identical = 0;
    double worst = -400;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        if (paramsDir.parent_path().filename() != "pan8d") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        const double rate = std::stod(paramsDir.filename().string().substr(4));
        WavF chrome, input;
        const fs::path inPath = stagesDir / rateDir / "speed" / "speed1_cents0" / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(inPath, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), inPath.string().c_str());
            continue;
        }
        input.samples.resize(chrome.samples.size());
        ++files;
        Pan8D pan(static_cast<float>(input.rate));
        pan.set(rate, Pan8D::kDepth);
        pan.snap();
        auto ours = input.samples;
        for (size_t at = 0; at < ours.size() / 2; at += 441) pan.process(ours.data() + at * 2, std::min<size_t>(441, ours.size() / 2 - at));
        const auto cmp = compareTo(chrome.samples, ours);
        if (chrome.samples == ours) ++identical;
        worst = std::max(worst, cmp.residualDb);
        CHECK(cmp.residualDb <= -90, "%s: resíduo %.1f dB do pico", entry.path().string().c_str(), cmp.residualDb);
    }
    std::printf("Chrome (8D): %d arquivos, %d idênticos bit a bit, resíduo máx. %.1f dB do pico\n", files, identical, worst);
    return files;
}

static void testPan8dMovement() {
    using namespace slowcore;
    const double rate = 0.4, sr = 44100;
    const size_t frames = static_cast<size_t>(sr * 6);
    std::vector<float> x(frames * 2);
    for (size_t i = 0; i < frames; ++i) x[2 * i] = x[2 * i + 1] = static_cast<float>(0.3 * std::sin(2 * 3.141592653589793 * 1000 * i / sr));
    Pan8D pan(static_cast<float>(sr));
    pan.set(rate, Pan8D::kDepth);
    pan.snap();
    for (size_t at = 0; at < frames; at += 1000) pan.process(x.data() + at * 2, std::min<size_t>(1000, frames - at));
    // equilíbrio direita − esquerda (dB) em janelas de 441 quadros (10 ms, 10 ciclos do tom)
    std::vector<double> bal;
    for (size_t w = 0; w + 441 <= frames; w += 441) {
        double l = 0, r = 0;
        for (size_t i = w; i < w + 441; ++i) {
            l += double(x[2 * i]) * x[2 * i];
            r += double(x[2 * i + 1]) * x[2 * i + 1];
        }
        bal.push_back(10 * std::log10(r / l));
    }
    const double most = *std::max_element(bal.begin(), bal.end()), least = *std::min_element(bal.begin(), bal.end());
    const double want = 20 * std::log10((1 + std::sin(0.85 * 3.141592653589793 / 2)) / std::cos(0.85 * 3.141592653589793 / 2));
    CHECK(std::fabs(most - want) < 0.3 && std::fabs(least + want) < 0.3, "8D: lados %.2f e %.2f dB, esperado ±%.2f dB", most, least, want);
    // começa no centro indo para a direita; meia volta (1,25 s) depois cruza o centro de novo
    const size_t firstRight = static_cast<size_t>(std::max_element(bal.begin(), bal.begin() + 250) - bal.begin());
    const double tRight = firstRight * 441 / sr;
    CHECK(std::fabs(tRight - 0.625) < 0.03, "8D: lado direito no máximo em %.3f s, esperado 0,625 s (ritmo 0,4 Hz)", tRight);
    size_t crossings = 0;
    for (size_t k = 1; k < bal.size(); ++k) crossings += (bal[k - 1] > 0) != (bal[k] > 0);
    CHECK(crossings == 4, "8D: cruzou o centro %zu vezes em 6 s (esperado 4, a 0,4 Hz)", crossings);
    std::printf("8D a 0,4 Hz: lados %+.2f e %+.2f dB (esperado ±%.2f), direita no máximo em %.3f s, %zu cruzamentos em 6 s\n", most,
                least, want, tRight, crossings);
}

static void testEngine8dLive() {
    using namespace slowcore;
    const size_t sec = 44100;
    const auto in = sineStereo(440, sec * 5, 0.4);
    const auto f = filters(20, 18000, 0, 0, 0);
    const std::vector<EffectChange> changes = {{0, true, f},
                                               {sec + 11, true, f, 0.0, ReverbRoom::None, 0.0, true, 0.4},
                                               {sec * 3 + 5, true, f}};
    const auto plain = runEngineEffects(in, {{0, true, f}}, 1024);
    for (size_t block : {64u, 1024u, 4096u}) {
        const auto out = runEngineEffects(in, changes, block);
        for (size_t at : {sec + 11, sec * 3 + 5}) {
            const double c = worstCurvature(out, at - 200, at + 2000), after = worstCurvature(out, at + 4000, at + 15000);
            CHECK(c <= after * 1.5, "8D, blocos de %zu, troca em %zu: curvatura %.4f, logo depois %.4f — estalo", block, at, c, after);
        }
        // ligado, os lados mudam; desligado de novo (depois do deslize), igual ao som sem 8D
        CHECK(firstDiff(out, plain) < (sec + 11 + 2000) * 2, "8D, blocos de %zu: o 8D não mexeu no som", block);
        const size_t back = sec * 3 + sec / 2;
        CHECK(firstDiff(std::vector<int16_t>(out.begin() + back * 2, out.end()),
                        std::vector<int16_t>(plain.begin() + back * 2, plain.end())) == SIZE_MAX,
              "8D, blocos de %zu: desligado não voltou ao som sem 8D", block);
    }
}

// ---------------- N4.6c · chuva ----------------

// N5.3b: arrastar um controle do ajuste fino manda um valor novo a cada 60 ms. O som não pode dar estalo em nenhum.
// Em float: com o som quase mudo num dos lados (8D, corte de graves), o passo de 16 bits já pareceria um estalo.
static void testEngineDragging() {
    using slowcore::ReverbRoom;
    const size_t sec = 44100, block = 882, every = 3;  // 60 ms, em blocos de 20 ms
    const auto in = sineStereo(440, sec * 3, 0.2);
    const double natural = worstCurvature(in, 1000, 3000);
    struct Drag {
        const char *name;
        std::function<void(Engine &, double)> set;  // 0 a 1: onde o dedo está
        double allowed;                             // quanto a onda pode curvar a mais que o seno (grave reforçado, harmônicos)
    };
    const FilterSettings flat = filters(20, 20000, 0, 0, 0);
    const auto fx = [](Engine &e, const FilterSettings &f, double sat, ReverbRoom room, double wet, bool pan, double rate) {
        e.setEffects(true, f, sat, room, wet, pan, rate);
    };
    const std::vector<Drag> drags = {
        {"velocidade", [&](Engine &e, double t) { fx(e, flat, 0, ReverbRoom::None, 0, false, 0.14); e.setSpeed(float(0.5 + t), 0.f); }, 2.6},
        {"eco", [&](Engine &e, double t) { fx(e, flat, 0, ReverbRoom::Hall, 0.8 * t, false, 0.14); }, 1.5},
        {"graves", [&](Engine &e, double t) { fx(e, filters(20, 20000, float(-6 + 16 * t), 0, 0), 0, ReverbRoom::None, 0, false, 0.14); }, 1.5},
        {"médios", [&](Engine &e, double t) { fx(e, filters(20, 20000, 0, float(-6 + 12 * t), 0), 0, ReverbRoom::None, 0, false, 0.14); }, 1.5},
        {"abafar agudos", [&](Engine &e, double t) { fx(e, filters(20, float(400 + 19600 * t), 0, 0, 0), 0, ReverbRoom::None, 0, false, 0.14); }, 1.5},
        {"corte de graves", [&](Engine &e, double t) { fx(e, filters(float(20 + 1180 * t), 20000, 0, 0, 0), 0, ReverbRoom::None, 0, false, 0.14); }, 1.5},
        {"rotação 8D", [&](Engine &e, double t) { fx(e, flat, 0, ReverbRoom::None, 0, true, 0.05 + 0.35 * t); }, 1.5},
    };
    std::printf("Arrastar um controle (curvatura / seno puro):");
    for (const auto &d : drags) {
        Engine engine{EngineConfig{}};
        std::vector<float> out, tmp;
        size_t n = 0;
        for (size_t at = 0; at < sec * 3; at += block, ++n) {
            const double t = double(at) / double(sec * 3);
            if (n % every == 0) d.set(engine, t < 0.5 ? 2 * t : 2 - 2 * t);  // vai até o fim e volta
            const size_t frames = std::min(block, sec * 3 - at);
            tmp.assign(engine.maxOutputFrames(frames) * 2, 0.f);
            const size_t w = engine.processFloat(in.data() + at * 2, frames, tmp.data(), tmp.size() / 2);
            out.insert(out.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
        }
        const double c = worstCurvature(out, 400, out.size() / 2 - 400);
        std::printf(" %s %.2f", d.name, c / natural);
        CHECK(c <= natural * d.allowed, "arrastar %s: curvatura %.4f (seno: %.4f) — estalo", d.name, c, natural);
    }
    std::printf("\n");
}

static void testRainGainEqualsWeb() {
    using namespace slowcore;
    // computeRainGain e smoothMusicLoudness do motor web, rodados no próprio rainTextures.ts (vite-node)
    struct Case {
        double textureLufs, level, music, gain;
    };
    const Case cases[] = {
        {-20.0, 0.5, -16, 0.31622776601683794}, {-20.0, 1, -10, 1.0},
        {-20.0, 0.25, -30, 0.031547867224009658}, {-24.0, 0.5, -14, 0.63095734448019325},
        {-24.0, 1, -6, 1.0},  {-24.0, 1, -2, 1.0},
        {-20.0, 0.5, -50, 0.019952623149688799}, {-20.0, 0, -14, 0.0},
        {-24.0, 0.7, std::nan(""), 0.70166212707818110},
    };
    double worst = 0;
    for (const auto &c : cases) {
        const double g = rain::computeGain(c.textureLufs, c.level, c.music);
        const double err = std::fabs(g - c.gain) / std::max(1e-12, c.gain);
        worst = std::max(worst, err);
        CHECK(err < 1e-14 || (c.gain == 0 && g == 0), "chuva: ganho %.17g, o motor web dá %.17g (nível %g, música %g)", g, c.gain,
              c.level, c.music);
    }
    CHECK(std::fabs(rain::smooth(true, -16, -10, 0.2) - -15.538698078319815) < 1e-12, "chuva: média ao subir diferente do motor web");
    CHECK(std::fabs(rain::smooth(true, -16, -25, 0.2) - -17.990792952357356) < 1e-12, "chuva: média ao descer diferente do motor web");
    CHECK(rain::smooth(false, 0, -9, 0.2) == -9, "chuva: a primeira medida devia valer direto");
    std::printf("Chuva: ganho igual ao do motor web em %zu casos (erro máx. %.1e)\n", std::size(cases), worst);
}

static int testChromeMeter(const fs::path &stagesDir) {
    using namespace slowcore;
    int files = 0, identical = 0;
    double worst = 0;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        if (paramsDir.parent_path().filename() != "meter") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        WavF chrome, input;
        const fs::path inPath = stagesDir / rateDir / "speed" / "speed1_cents0" / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(inPath, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), inPath.string().c_str());
            continue;
        }
        ++files;
        const size_t frames = chrome.samples.size() / 2;
        input.samples.resize(frames * 2);
        LoudnessMeter meter(static_cast<float>(input.rate));
        std::vector<float> mono(frames);
        for (size_t at = 0; at < frames; at += 300) meter.filter(input.samples.data() + at * 2, std::min<size_t>(300, frames - at), mono.data() + at);
        double diff = 0;
        for (size_t i = 0; i < frames; ++i) diff = std::max(diff, double(std::fabs(mono[i] - chrome.samples[2 * i])));
        if (diff == 0) ++identical;
        worst = std::max(worst, diff);
        CHECK(diff <= 1e-7, "%s: medidor diferente do Chrome (máx. %.3g)", entry.path().string().c_str(), diff);
    }
    std::printf("Chrome (medidor da chuva): %d arquivos, %d idênticos bit a bit (máx. %.3g)\n", files, identical, worst);
    return files;
}

static void testLoudnessMeter() {
    using namespace slowcore;
    const float sr = 44100;
    const size_t interval = 8820;
    // tom de 1 kHz: a primeira medida sai em 200 ms exatos, com a janela meio vazia (como o AnalyserNode)
    const size_t frames = static_cast<size_t>(sr * 12);
    std::vector<float> x(frames * 2);
    auto amp = [&](size_t i) { return i < sr * 6 ? 0.1 : (i < sr * 9 ? 0.4 : 0.1); };  // +12 dB e volta
    for (size_t i = 0; i < frames; ++i) x[2 * i] = x[2 * i + 1] = static_cast<float>(amp(i) * std::sin(2 * 3.141592653589793 * 1000 * i / sr));
    LoudnessMeter meter(sr), reference(sr);
    std::vector<float> mono(frames);
    reference.filter(x.data(), frames, mono.data());
    auto windowLufs = [&](size_t end) {
        double sum = 0;
        for (size_t i = end >= 16384 ? end - 16384 : 0; i < end; ++i) sum += double(mono[i]) * mono[i];
        return -0.691 + 10 * std::log10(2 * sum / 16384);
    };
    meter.process(x.data(), interval - 1);
    CHECK(!meter.measured(), "medidor: mediu antes de 200 ms");
    meter.process(x.data() + (interval - 1) * 2, 1);
    CHECK(meter.measured() && std::fabs(meter.lufs() - windowLufs(interval)) < 1e-9, "medidor: primeira medida %.4f, esperado %.4f",
          meter.lufs(), windowLufs(interval));
    double expected = windowLufs(interval);
    std::vector<double> track;  // valor a cada medida
    for (size_t at = interval; at + interval <= frames; at += interval) {
        meter.process(x.data() + at * 2, interval);
        expected = rain::smooth(true, expected, windowLufs(at + interval), 0.2);
        track.push_back(meter.lufs());
    }
    CHECK(std::fabs(meter.lufs() - expected) < 1e-9, "medidor: valor %.4f, a conta dá %.4f", meter.lufs(), expected);
    // sobe devagar (2,5 s: 1 s depois do degrau de +12 dB, ~1/3 do caminho) e desce rápido (0,8 s: ~70 % em 1 s)
    const double step = 20 * std::log10(4.0);
    const double quiet = track[static_cast<size_t>(5.8 / 0.2)], loud = track[static_cast<size_t>(8.8 / 0.2)];
    const double up1s = track[static_cast<size_t>(7.0 / 0.2) - 1] - quiet, down1s = loud - track[static_cast<size_t>(10.0 / 0.2) - 1];
    CHECK(up1s > 0.25 * step && up1s < 0.45 * step, "medidor: subiu %.1f de %.1f dB em 1 s (devia ser ~1/3)", up1s, step);
    CHECK(down1s > 0.6 * (loud - quiet), "medidor: desceu %.1f de %.1f dB em 1 s (devia ser ~70 %%)", down1s, loud - quiet);
    std::printf("Medidor: tom em %.1f e %.1f LUFS; em 1 s sobe %.1f dB e desce %.1f dB\n", quiet, loud, up1s, down1s);
}

static void testRainTextureResample() {
    using namespace slowcore;
    // 1 s de tom de 1 kHz a 48 kHz (loop exato) → 44,1 kHz: mesma frequência, mesmo nível, emenda contínua
    std::vector<int16_t> in(48000 * 2);
    for (size_t i = 0; i < 48000; ++i) in[2 * i] = in[2 * i + 1] = static_cast<int16_t>(std::lround(16000 * std::sin(2 * 3.141592653589793 * 1000 * i / 48000.0)));
    const auto t = rain::makeTexture(in.data(), 48000, 2, 48000, 44100, -20);
    CHECK(t->frames == 44100, "chuva 48→44,1 kHz: %zu quadros (esperado 44100)", t->frames);
    double err = 0;
    for (size_t n = 0; n < t->frames; ++n) {
        const double ideal = 16000 * std::sin(2 * 3.141592653589793 * 1000 * n / 44100.0);
        err = std::max(err, std::fabs(t->pcm[2 * n] - ideal));
        CHECK(t->pcm[2 * n] == t->pcm[2 * n + 1], "chuva: os lados ficaram diferentes no quadro %zu", n);
        if (t->pcm[2 * n] != t->pcm[2 * n + 1]) break;
    }
    const double errDb = 20 * std::log10(err / 16000);
    CHECK(errDb < -70, "chuva 48→44,1 kHz: erro %.1f dB do pico (devia ficar abaixo de −70)", errDb);
    // mesma taxa: cópia; mono vira os dois lados
    std::vector<int16_t> mono = {1, -2, 3, -4};
    const auto same = rain::makeTexture(mono.data(), 4, 1, 44100, 44100, -24);
    CHECK(same->frames == 4 && same->pcm[0] == 1 && same->pcm[1] == 1 && same->pcm[7] == -4, "chuva: cópia na mesma taxa errada");
    std::printf("Chuva 48→44,1 kHz: tom de 1 kHz com erro de %.1f dB do pico, emenda do loop contínua\n", errDb);
}

static void testEngineRain() {
    using namespace slowcore;
    const size_t sec = 44100;
    // loop de "chuva" de teste: ruído fixo de 1,5 s (passa pela emenda várias vezes)
    std::vector<int16_t> noise(sec * 3 / 2 * 2);
    uint32_t seed = 12345;
    for (auto &v : noise) v = static_cast<int16_t>(static_cast<int>(TapeHiss::nextRandom(seed) * 20000) - 10000);
    const auto texture = rain::makeTexture(noise.data(), noise.size() / 2, 2, 44100, 44100, rain::kRainLufs);
    // os dois lados iguais: o medidor mistura os lados em mono, como o AnalyserNode (lados em oposição de
    // fase se cancelam e contam como silêncio, lá e aqui)
    std::vector<int16_t> in(sec * 8 * 2);
    for (size_t i = 0; i < sec * 8; ++i) in[2 * i] = in[2 * i + 1] = static_cast<int16_t>(std::lround(0.3 * 32767 * std::sin(2 * 3.141592653589793 * 440 * i / 44100.0)));
    const auto f = filters(20, 18000, 0, 0, 0);
    std::vector<double> gains, lufs;  // por bloco de 1024
    auto run = [&](bool withRain, bool record) {
        EngineConfig config;
        config.sampleRate = 44100;
        config.inputChannels = 2;
        config.maxBlockFrames = 1024;
        Engine engine(config);
        engine.setEffects(true, f, 0, ReverbRoom::None, 0, false, 0.14, 0, 0, withRain ? 0.5 : 0.0);
        engine.setRainTexture(RainKind::Rain, texture);
        engine.reset();
        std::vector<int16_t> out(in.size() + 4096 * 2);
        size_t written = 0;
        for (size_t at = 0; at < sec * 8; at += 1024) {
            if (at >= sec * 5 && at < sec * 5 + 1024) engine.setEffects(false, f, 0, ReverbRoom::None, 0, false, 0.14, 0, 0, 0.5);
            written += engine.process(in.data() + at * 2, std::min<size_t>(1024, sec * 8 - at), out.data() + written * 2, 4096);
            if (record) {
                gains.push_back(engine.rainGain(RainKind::Rain));
                lufs.push_back(engine.musicLoudness());
            }
        }
        out.resize(written * 2);
        return out;
    };
    const auto wet = run(true, true), dry = run(false, false);
    // antes da primeira medida (200 ms), sem chuva
    const size_t early = firstDiff(std::vector<int16_t>(wet.begin(), wet.begin() + 8820 * 2), std::vector<int16_t>(dry.begin(), dry.begin() + 8820 * 2));
    CHECK(early == SIZE_MAX, "chuva no motor: entrou antes da primeira medida (quadro %zu)", early / 2);
    // aos 4 s, o ganho é o do motor web para o volume medido
    const size_t at4 = sec * 4 / 1024;
    const double music = lufs[at4], g = gains[at4], want = rain::computeGain(rain::kRainLufs, 0.5, music);
    CHECK(std::isfinite(music) && std::fabs(g - want) < want * 0.02, "chuva no motor: ganho %.4f com a música em %.1f LUFS (esperado %.4f)", g,
          music, want);
    // a chuva soma ruído de verdade: entre 1 e 4 s a diferença tem o nível do loop × ganho
    double power = 0, loopPower = 0;
    for (size_t i = sec * 2 * 2; i < sec * 4 * 2; ++i) {
        const double d = (double(wet[i]) - dry[i]) / 32768.0;
        power += d * d;
    }
    for (const int16_t v : texture->pcm) loopPower += (v / 32768.0) * (v / 32768.0);
    const double gotDb = 10 * std::log10(power / (sec * 2 * 2)), loopDb = 10 * std::log10(loopPower / texture->pcm.size());
    CHECK(std::fabs(gotDb - (loopDb + 20 * std::log10(want))) < 0.5, "chuva no motor: nível %.1f dB, esperado %.1f dB", gotDb,
          loopDb + 20 * std::log10(want));
    // no Normal (efeitos desligados) a chuva some: 1 s depois, o som é o mesmo sem chuva
    CHECK(firstDiff(std::vector<int16_t>(wet.begin() + sec * 6 * 2, wet.end()), std::vector<int16_t>(dry.begin() + sec * 6 * 2, dry.end())) ==
              SIZE_MAX,
          "chuva no motor: continuou depois do Normal");
    std::printf("Chuva no motor: música em %.1f LUFS, ganho %.4f (motor web: %.4f), nível %.1f dB; some no Normal\n", music, g, want, gotDb);
}

// ---------------- N4.6b · fita ----------------

/** "wow0.25" → 0.25 (o nome da pasta dos parâmetros de uma etapa). */
static double paramValue(const std::string &dir) {
    size_t at = 0;
    while (at < dir.size() && std::isalpha(static_cast<unsigned char>(dir[at]))) ++at;
    return std::stod(dir.substr(at));
}

/** O wow/flutter com a conta exata (double, seno direto, sem arredondar a posição de leitura). */
static std::vector<float> exactTape(const std::vector<float> &x, double sr, double wow) {
    using slowcore::Tape;
    const size_t frames = x.size() / 2;
    std::vector<float> out(x.size());
    for (size_t i = 0; i < frames; ++i) {
        const double t = i / sr;
        const double d = Tape::kBaseDelaySeconds + std::sin(2 * 3.141592653589793 * Tape::kWowHz * t) * wow * Tape::kWowDepthSeconds +
                         std::sin(2 * 3.141592653589793 * Tape::kFlutterHz * t) * wow * Tape::kFlutterDepthSeconds;
        const double pos = static_cast<double>(i) - d * sr;
        const double k = std::floor(pos), f = pos - k;
        for (size_t c = 0; c < 2; ++c) {
            const long a = static_cast<long>(k);
            const double s1 = a >= 0 ? x[a * 2 + c] : 0.0, s2 = a + 1 >= 0 ? x[(a + 1) * 2 + c] : 0.0;
            out[i * 2 + c] = static_cast<float>(s1 + f * (s2 - s1));
        }
    }
    return out;
}

static int testChromeTape(const fs::path &stagesDir) {
    using namespace slowcore;
    int files = 0, hissFiles = 0, hissIdentical = 0;
    double worst = -400, hissWorst = 0, chromeOwn = -400, oursExact = -400;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        const std::string stage = paramsDir.parent_path().filename().string();
        if (stage != "tape" && stage != "hiss") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        const double value = paramValue(paramsDir.filename().string());
        WavF chrome, input;
        const fs::path inPath = stagesDir / rateDir / "speed" / "speed1_cents0" / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(inPath, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), inPath.string().c_str());
            continue;
        }
        input.samples.resize(chrome.samples.size());
        const size_t frames = chrome.samples.size() / 2;
        if (stage == "tape") {
            ++files;
            Tape tape(static_cast<float>(input.rate));
            tape.setAmount(value, true);
            tape.snap();
            auto ours = input.samples;
            for (size_t at = 0; at < frames; at += 300) tape.process(ours.data() + at * 2, std::min<size_t>(300, frames - at));
            const auto cmp = compareTo(chrome.samples, ours);
            worst = std::max(worst, cmp.residualDb);
            if (value == 0) {
                // atraso parado em 12 ms: a mesma conta do Chromium, só arredondamentos
                CHECK(cmp.residualDb <= -90, "%s: resíduo %.1f dB do pico", entry.path().string().c_str(), cmp.residualDb);
            } else {
                // ondulando, o Chromium lê o seno de uma tabela em float e acha a posição em float (passos de
                // 2,4e-4 amostra); a diferença tem de ficar no tamanho do erro do próprio Chrome contra a conta exata
                // (dois arredondamentos do mesmo tamanho somados dão +3 dB; o nosso erro contra a conta exata não pode
                // passar o do Chrome)
                const auto exact = exactTape(input.samples, input.rate, value);
                const double own = compareTo(chrome.samples, exact).residualDb;
                const double mine = compareTo(exact, ours).residualDb;
                chromeOwn = std::max(chromeOwn, own);
                oursExact = std::max(oursExact, mine - own);
                CHECK(cmp.residualDb <= own + 4 && mine <= own + 0.5 && cmp.residualDb <= -60,
                      "%s: resíduo %.1f dB do pico; contra a conta exata, o Chrome %.1f dB e nós %.1f dB",
                      entry.path().string().c_str(), cmp.residualDb, own, mine);
            }
        } else {
            ++hissFiles;
            TapeHiss hiss(static_cast<float>(input.rate));
            hiss.setLevel(value);
            hiss.snap();
            std::vector<float> ours(chrome.samples.size(), 0.0f);
            for (size_t at = 0; at < frames; at += 300) hiss.add(ours.data() + at * 2, std::min<size_t>(300, frames - at));
            double diff = 0;
            for (size_t i = 0; i < ours.size(); ++i) diff = std::max(diff, double(std::fabs(ours[i] - chrome.samples[i])));
            if (diff == 0) ++hissIdentical;
            hissWorst = std::max(hissWorst, diff);
            CHECK(diff <= 1e-7, "%s: chiado diferente do Chrome (máx. %.3g)", entry.path().string().c_str(), diff);
            CHECK(frames > static_cast<size_t>(input.rate * TapeHiss::kLoopSeconds), "%s: curto demais para passar pelo fim do loop",
                  entry.path().string().c_str());
        }
    }
    std::printf("Chrome (fita): %d arquivos de wow/flutter, resíduo máx. %.1f dB do pico (o Chrome contra a conta exata: até "
                "%.1f dB; nós, no pior caso %+.1f dB do erro do Chrome); %d de chiado, %d idênticos bit a bit (máx. %.3g)\n",
                files, worst, chromeOwn, oursExact, hissFiles, hissIdentical, hissWorst);
    return files + hissFiles;
}

static void testTapePitchAndHiss() {
    using namespace slowcore;
    const double sr = 44100;
    const size_t frames = static_cast<size_t>(sr * 4);
    std::vector<float> x(frames * 2);
    for (size_t i = 0; i < frames; ++i) x[2 * i] = x[2 * i + 1] = static_cast<float>(0.5 * std::sin(2 * 3.141592653589793 * 1000 * i / sr));
    Tape tape(static_cast<float>(sr));
    tape.setAmount(1.0);
    tape.snap();
    for (size_t at = 0; at < frames; at += 512) tape.process(x.data() + at * 2, std::min<size_t>(512, frames - at));
    // frequência de cada ciclo (entre subidas pelo zero), depois de a linha de atraso encher
    std::vector<double> ups;
    for (size_t i = static_cast<size_t>(sr * 0.05); i + 1 < frames; ++i) {
        const double a = x[2 * i], b = x[2 * i + 2];
        if (a < 0 && b >= 0) ups.push_back(static_cast<double>(i) + a / (a - b));
    }
    double most = -1, least = 1;
    for (size_t k = 1; k < ups.size(); ++k) {
        const double dev = sr / (ups[k] - ups[k - 1]) / 1000 - 1;
        most = std::max(most, dev);
        least = std::min(least, dev);
    }
    // média em 2 voltas inteiras do wow (o atraso volta ao mesmo ponto)
    size_t last = 0;
    while (last + 1 < ups.size() && ups[last + 1] - ups.front() <= 2 / Tape::kWowHz * sr) ++last;
    const double mean = last * sr / (ups[last] - ups.front());
    // conta: wow 2π·0,55·4,6 ms = 1,59 %, flutter 2π·6,5·0,073 ms = 0,30 %
    CHECK(most > 0.0159 && most < 0.0195 && least < -0.0159 && least > -0.0195,
          "fita: afinação de %+.2f %% a %+.2f %% (esperado ±1,59 %% a ±1,89 %%)", least * 100, most * 100);
    CHECK(std::fabs(mean - 1000) < 0.5, "fita: frequência média %.3f Hz (esperado 1000)", mean);
    std::printf("Fita com wow/flutter 1: afinação de %+.2f %% a %+.2f %% (conta: até ±1,89 %%), média %.3f Hz\n", least * 100,
                most * 100, mean);

    // chiado do preset Fita Cassete (0,45): baixinho, só nos agudos
    TapeHiss hiss(static_cast<float>(sr));
    hiss.setLevel(0.45);
    hiss.snap();
    std::vector<float> h(frames * 2, 0.0f);
    hiss.add(h.data(), frames);
    double power = 0, low = 0;
    Biquad lp[2];
    const auto c = biquad::lowpass(biquad::normalize(500.f, sr / 2), 0.0);
    auto l = h;
    lp[0].process(c, l.data(), frames, 2);
    lp[1].process(c, l.data() + 1, frames, 2);
    for (size_t i = 0; i < frames * 2; ++i) {
        power += double(h[i]) * h[i];
        low += double(l[i]) * l[i];
    }
    const double rmsDb = 10 * std::log10(power / (frames * 2)), lowDb = 10 * std::log10(low / power);
    CHECK(rmsDb > -63 && rmsDb < -58, "chiado 0,45: %.1f dBFS (esperado perto de −60)", rmsDb);
    CHECK(lowDb < -20, "chiado 0,45: graves abaixo de 500 Hz a %.1f dB do total (devia ser quase nada)", lowDb);
    std::printf("Chiado 0,45: %.1f dBFS; abaixo de 500 Hz, %.1f dB do total\n", rmsDb, lowDb);
}

static void testEngineTapeLive() {
    using namespace slowcore;
    const size_t sec = 44100;
    const auto in = sineStereo(440, sec * 5, 0.4);
    const auto f = filters(20, 18000, 0, 0, 0);
    const auto plain = runEngineEffects(in, {{0, true, f}}, 1024);
    EffectChange tapeOn{sec + 11, true, f};
    tapeOn.wow = 1.0;
    const std::vector<EffectChange> changes = {{0, true, f}, tapeOn, {sec * 3 + 5, true, f}};
    for (size_t block : {64u, 1024u, 4096u}) {
        const auto out = runEngineEffects(in, changes, block);
        for (size_t at : {sec + 11, sec * 3 + 5}) {
            const double c = worstCurvature(out, at - 200, at + 3000), after = worstCurvature(out, at + 4000, at + 15000);
            CHECK(c <= after * 1.5, "fita, blocos de %zu, troca em %zu: curvatura %.4f, logo depois %.4f — estalo", block, at, c, after);
        }
        CHECK(firstDiff(out, plain) < (sec + 11 + 2000) * 2, "fita, blocos de %zu: o wow/flutter não mexeu no som", block);
        // desligada, o som volta a ser o sem fita: os filtros (estado em float, como no Chromium) lembram o
        // som de antes só no arredondamento, perto de 1e-5, então no máximo 1 no último bit dos 16
        int most = 0;
        for (size_t i = (sec * 3 + sec / 4) * 2; i < out.size(); ++i) most = std::max(most, std::abs(int(out[i]) - int(plain[i])));
        CHECK(most <= 1, "fita, blocos de %zu: desligada não voltou ao som sem fita (diferença de %d)", block, most);
    }
    // chiado: entra com o preset, some (deslizando) no Normal
    EffectChange hissOn{sec, true, f};
    hissOn.hiss = 1.0;
    EffectChange hissBypassed{sec * 3, false, f};  // efeitos desligados: o chiado some mesmo com o valor guardado
    hissBypassed.hiss = 1.0;
    const auto withHiss = runEngineEffects(in, {{0, true, f}, hissOn, hissBypassed}, 1024);
    const auto noHiss = runEngineEffects(in, {{0, true, f}, {sec * 3, false, f}}, 1024);
    CHECK(firstDiff(std::vector<int16_t>(withHiss.begin(), withHiss.begin() + sec * 2),
                    std::vector<int16_t>(noHiss.begin(), noHiss.begin() + sec * 2)) == SIZE_MAX,
          "chiado: mudou o som antes de ligar");
    double power = 0;
    for (size_t i = sec * 2 * 3 / 2; i < sec * 2 * 2; ++i) {
        const double d = (double(withHiss[i]) - noHiss[i]) / 32768.0;
        power += d * d;
    }
    const double hissDb = 10 * std::log10(power / (sec));
    CHECK(hissDb > -56 && hissDb < -51, "chiado 1 no motor: %.1f dBFS (esperado perto de −53)", hissDb);
    CHECK(firstDiff(std::vector<int16_t>(withHiss.begin() + sec * 4 * 2, withHiss.end()),
                    std::vector<int16_t>(noHiss.begin() + sec * 4 * 2, noHiss.end())) == SIZE_MAX,
          "chiado: continuou depois do Normal");
    std::printf("Chiado 1 no motor: %.1f dBFS; some no Normal\n", hissDb);
}

// Compara com as renderizações do Chrome só com os 5 filtros (npm run reference:web -- --set stages).
static int testChromeFilters(const fs::path &stagesDir, const fs::path &signalsDir) {
    int files = 0, identical = 0;
    double worst = 0.0;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        if (paramsDir.parent_path().filename() != "filters") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        FilterSettings f;
        if (std::sscanf(paramsDir.filename().string().c_str(), "hp%f_lp%f_bass%f_mid%f_treble%f", &f.highPassHz,
                        &f.lowPassHz, &f.bassBoostDb, &f.midGainDb, &f.trebleGainDb) != 5)
            continue;
        WavF chrome, input;
        // Entrada: o mesmo sinal que o Chrome gerou (a renderização em 1x), cortado no tamanho do arquivo.
        const fs::path inputPath = signalsDir / rateDir / entry.path().filename();
        const fs::path chromeInput = stagesDir / rateDir / "speed" / "speed1_cents0" / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(inputPath, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), inputPath.string().c_str());
            continue;
        }
        WavF same;
        if (readWavFloat(chromeInput, same) && same.samples.size() >= input.samples.size()) {
            same.samples.resize(input.samples.size());
            input.samples = same.samples;
        } else {
            CHECK(false, "falta a renderização em 1x de %s", chromeInput.string().c_str());
            continue;
        }
        ++files;
        const auto ours = runFilters(input.samples, f, 441, static_cast<float>(input.rate));
        CHECK(ours.size() == chrome.samples.size(), "%s: %zu amostras, esperado %zu", entry.path().string().c_str(),
              ours.size(), chrome.samples.size());
        size_t diffs = 0;
        double maxDiff = 0.0;
        for (size_t i = 0; i < chrome.samples.size() && i < ours.size(); ++i) {
            const double d = std::fabs(static_cast<double>(chrome.samples[i]) - ours[i]);
            if (d != 0.0) ++diffs;
            maxDiff = std::max(maxDiff, d);
        }
        worst = std::max(worst, maxDiff);
        if (diffs == 0) ++identical;
        else std::printf("  quase igual: %s/%s (%zu amostras, máx. %.3g)\n", paramsDir.filename().string().c_str(),
                         entry.path().filename().string().c_str(), diffs, maxDiff);
        // seno e cosseno de bibliotecas diferentes podem errar o último bit dos coeficientes
        CHECK(maxDiff <= 1e-6, "%s: diferença máxima %.3g em %zu amostras", entry.path().string().c_str(), maxDiff, diffs);
    }
    std::printf("Chrome (só filtros): %d arquivos, %d idênticos bit a bit, maior diferença %.3g\n", files, identical,
                worst);
    CHECK(identical * 10 >= files * 9, "só %d de %d idênticos ao Chrome", identical, files);
    return files;
}

static int testSignalFiles(const fs::path &dir) {
    int files = 0;
    for (const auto &entry : fs::recursive_directory_iterator(dir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        Wav wav;
        if (!readWav16(entry.path(), wav)) continue;  // só WAV PCM 16 bits
        ++files;
        const auto out = run(wav.samples, wav.channels, 4096, static_cast<float>(wav.rate));
        std::vector<int16_t> expected = wav.samples;
        if (wav.channels == 1) {
            expected.clear();
            for (int16_t s : wav.samples) {
                expected.push_back(s);
                expected.push_back(s);
            }
        }
        expected = guardedInt16(expected);
        const size_t at = firstDiff(expected, out);
        CHECK(at == SIZE_MAX, "%s: amostra %zu mudou", entry.path().string().c_str(), at);
        std::printf("  %s (%d Hz, %zu quadros): %s\n", entry.path().filename().string().c_str(), wav.rate,
                    wav.samples.size() / wav.channels, at == SIZE_MAX ? "igual" : "DIFERENTE");
    }
    return files;
}

// ---------------- N4.7b · ganho de entrada ("mesmo volume") ----------------

static void testEngineInputGain() {
    using namespace slowcore;
    const size_t sec = 44100;
    const auto in = sineStereo(1000, sec * 2, 0.25);
    EngineConfig cfg;
    cfg.sampleRate = 44100.f;
    cfg.inputChannels = 2;
    cfg.maxBlockFrames = 4096;
    auto run = [&](const std::function<void(Engine &, size_t)> &before) {
        Engine engine(cfg);
        std::vector<int16_t> out, tmp(4096 * 2 + 64);
        for (size_t at = 0; at < in.size() / 2; at += 1000) {
            before(engine, at);
            const size_t n = std::min<size_t>(1000, in.size() / 2 - at);
            const size_t w = engine.process(in.data() + at * 2, n, tmp.data(), 4096 + 32);
            out.insert(out.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
        }
        return out;
    };
    // na hora: no Normal sai exatamente a entrada × ganho (arredondada como o motor arredonda)
    const auto half = run([](Engine &e, size_t at) { if (at == 0) e.setInputGain(0.5f, true); });
    size_t diffs = 0;
    for (size_t i = 0; i < in.size(); ++i) diffs += half[i] != toInt16(toFloat(in[i]) * 0.5f);
    CHECK(half.size() == in.size() && diffs == 0, "ganho 0,5 na hora: %zu amostras diferentes", diffs);
    // em 1 (pedido de novo), nada muda nem no último bit
    const auto one = run([](Engine &e, size_t at) { if (at == 0) e.setInputGain(1.0f, true); });
    CHECK(firstDiff(one, in) == SIZE_MAX, "ganho 1 mudou o som");
    // deslizando: pedido no quadro 44000 (meio de bloco não importa: vale do próximo bloco), constante de 30 ms
    const auto glide = run([](Engine &e, size_t at) { if (at == 44000) e.setInputGain(2.0f, false); });
    const double before = rmsDb(glide, 30000, 44000) - rmsDb(in, 30000, 44000);
    const double after = rmsDb(glide, 44000 + 4410 * 2, 44000 + 4410 * 4) - rmsDb(in, 44000 + 4410 * 2, 44000 + 4410 * 4);
    // em 30 ms (1323 quadros) o ganho anda 63 % do caminho: 1 + 0,632 = 1,632 (amplitude do seno no pico do trecho)
    double peak30 = 0;
    for (size_t i = 44000 + 1323 - 22; i < 44000 + 1323 + 22; ++i) peak30 = std::max(peak30, std::fabs(double(glide[i * 2])));
    const double g30 = peak30 / (0.25 * 32767);
    const double natural = worstCurvature(in, 1000, 3000);
    const double c = worstCurvature(glide, 43000, 50000);
    CHECK(std::fabs(before) < 0.01, "antes de pedir, o ganho mudou (%.3f dB)", before);
    CHECK(std::fabs(after - 6.0206) < 0.01, "depois de deslizar, %.3f dB (esperado +6,02)", after);
    CHECK(std::fabs(g30 - 1.632) < 0.03, "em 30 ms o ganho era %.3f (esperado ~1,632)", g30);
    CHECK(c <= natural * 1.5, "estalo ao deslizar: curvatura %.4f (seno %.4f)", c, natural);
    // a medida que chega com a música tocando: constante de 1 s (63 % do caminho em 1 s, 95 % em 3 s)
    const auto in4 = sineStereo(1000, sec * 4, 0.25);
    Engine slow(cfg);
    std::vector<int16_t> late, tmp(4096 * 2 + 64);
    for (size_t at = 0; at < in4.size() / 2; at += 1000) {
        if (at == 0) slow.setInputGain(0.5f, false, 1.0);
        const size_t n = std::min<size_t>(1000, in4.size() / 2 - at);
        const size_t w = slow.process(in4.data() + at * 2, n, tmp.data(), 4096 + 32);
        late.insert(late.end(), tmp.begin(), tmp.begin() + static_cast<std::ptrdiff_t>(w * 2));
    }
    auto ampAt = [&](size_t frame) {
        double p = 0;
        for (size_t i = frame - 22; i < frame + 22; ++i) p = std::max(p, std::fabs(double(late[i * 2])));
        return p / (0.25 * 32767);
    };
    const double g1 = ampAt(sec), g3 = ampAt(sec * 3);
    const double cl = worstCurvature(late, 1000, sec * 3);
    CHECK(std::fabs(g1 - (1 - 0.5 * 0.632)) < 0.01, "constante de 1 s: em 1 s o ganho era %.3f (esperado ~0,684)", g1);
    CHECK(std::fabs(g3 - (1 - 0.5 * 0.950)) < 0.01, "constante de 1 s: em 3 s o ganho era %.3f (esperado ~0,525)", g3);
    CHECK(cl <= natural * 1.5, "estalo na passagem lenta: curvatura %.4f", cl);
    std::printf("Ganho de entrada: 0,5 na hora igual bit a bit; 1 não muda nada; deslizando para 2: %.2f dB depois, "
                "%.3f em 30 ms, curvatura %.4f (seno %.4f); devagar para 0,5: %.3f em 1 s e %.3f em 3 s\n",
                after, g30, c, natural, g1, g3);
}

// ---------------- N4.7a · limitador ----------------

// Pico verdadeiro (dBTP) como no BS.1770-4, anexo 2: 4x com um filtro de 48 pontos por fase (seno
// cardinal com janela de Hann), o maior valor absoluto das amostras e dos pontos entre elas.
// `gated`: só olha entre as amostras perto das altas (acima de metade do pico), como o medidor do audio-reference.
static double truePeakDb(const std::vector<float> &stereo, bool gated = false) {
    constexpr int kPhases = 4, kHalf = 24;
    static double h[kPhases][2 * kHalf];
    static bool ready = false;
    if (!ready) {
        for (int p = 0; p < kPhases; ++p) {
            for (int k = 0; k < 2 * kHalf; ++k) {
                const double t = (k - kHalf + 1) - p / double(kPhases);  // distância à amostra k
                const double sinc = t == 0 ? 1.0 : std::sin(3.141592653589793 * t) / (3.141592653589793 * t);
                const double win = 0.5 + 0.5 * std::cos(3.141592653589793 * t / kHalf);
                h[p][k] = sinc * win;
            }
        }
        ready = true;
    }
    const size_t frames = stereo.size() / 2;
    double peak = 0;
    for (const float v : stereo) peak = std::max(peak, std::fabs(double(v)));
    const double gate = gated ? peak * 0.5 : 0;
    for (int c = 0; c < 2; ++c) {
        for (size_t n = 0; n < frames; ++n) {
            if (gated && std::fabs(stereo[n * 2 + c]) < gate && (n + 1 >= frames || std::fabs(stereo[n * 2 + 2 + c]) < gate)) continue;
            for (int p = 1; p < kPhases; ++p) {
                double y = 0;
                for (int k = 0; k < 2 * kHalf; ++k) {
                    const long long i = static_cast<long long>(n) + k - kHalf + 1;
                    if (i >= 0 && i < static_cast<long long>(frames)) y += h[p][k] * stereo[static_cast<size_t>(i) * 2 + c];
                }
                peak = std::max(peak, std::fabs(y));
            }
        }
    }
    return 20 * std::log10(peak + 1e-30);
}

static int testChromeLimiter(const fs::path &stagesDir) {
    using namespace slowcore;
    int files = 0, identical = 0;
    double worst = -400, worstTpChrome = -400, worstTpOurs = -400, worstPeak = -400;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        if (paramsDir.parent_path().filename() != "limiter") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        const float gain = std::stof(paramsDir.filename().string().substr(4));
        WavF chrome, input;
        const fs::path inPath = stagesDir / rateDir / "speed" / "speed1_cents0" / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(inPath, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), inPath.string().c_str());
            continue;
        }
        input.samples.resize(chrome.samples.size());
        ++files;
        auto ours = input.samples;
        for (auto &v : ours) v *= gain;  // o GainNode antes do limitador
        Limiter limiter(static_cast<float>(input.rate));
        for (size_t at = 0; at < ours.size() / 2; at += 441) limiter.process(ours.data() + at * 2, std::min<size_t>(441, ours.size() / 2 - at));
        const auto cmp = compareTo(chrome.samples, ours);
        if (chrome.samples == ours) ++identical;
        worst = std::max(worst, cmp.residualDb);
        const double tpChrome = truePeakDb(chrome.samples), tpOurs = truePeakDb(ours);
        worstTpChrome = std::max(worstTpChrome, tpChrome);
        worstTpOurs = std::max(worstTpOurs, tpOurs);
        double peak = 0;
        for (float v : ours) peak = std::max(peak, std::fabs(double(v)));
        worstPeak = std::max(worstPeak, 20 * std::log10(peak + 1e-30));
        CHECK(cmp.residualDb <= -90, "%s: resíduo %.1f dB do pico", entry.path().string().c_str(), cmp.residualDb);
        // a trava garante as amostras até −1,5 dBFS; o pico entre as amostras (dBTP) é o que o Chrome dá, só informado
        CHECK(peak <= 0.8414, "%s: pico %.2f dBFS acima do teto da trava", entry.path().string().c_str(), 20 * std::log10(peak));
    }
    std::printf("Chrome (limitador): %d arquivos, %d idênticos bit a bit, resíduo máx. %.1f dB do pico; pico máx. %.2f dBFS; "
                "pico verdadeiro máx. %.2f dBTP (Chrome: %.2f dBTP)\n",
                files, identical, worst, worstPeak, worstTpOurs, worstTpChrome);
    return files;
}

// N4.7c1: a trava do volume geral (createCrossfadeGuard) contra o Chrome; sem estado, então tem que sair igual
static int testChromeMaster(const fs::path &stagesDir) {
    using namespace slowcore;
    int files = 0, identical = 0, untouched = 0;
    double worst = -400, worstPeak = -400;
    const MasterGuard guard;
    const double knee = std::pow(10.0, MasterGuard::kKneeDb / 20.0), ceiling = std::pow(10.0, MasterGuard::kCeilingDb / 20.0);
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        if (paramsDir.parent_path().filename() != "master") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        const float gain = std::stof(paramsDir.filename().string().substr(4));
        WavF chrome, input;
        const fs::path inPath = stagesDir / rateDir / "speed" / "speed1_cents0" / entry.path().filename();
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(inPath, input)) {
            CHECK(false, "não consegui ler %s ou %s", entry.path().string().c_str(), inPath.string().c_str());
            continue;
        }
        input.samples.resize(chrome.samples.size());
        ++files;
        auto ours = input.samples;
        double inPeak = 0;
        for (auto &v : ours) {
            v *= gain;  // o GainNode antes da trava
            inPeak = std::max(inPeak, std::fabs(double(v)));
        }
        const auto before = ours;
        guard.process(ours.data(), ours.size() / 2);
        const auto cmp = compareTo(chrome.samples, ours);
        if (chrome.samples == ours) ++identical;
        worst = std::max(worst, cmp.residualDb);
        double peak = 0;
        for (float v : ours) peak = std::max(peak, std::fabs(double(v)));
        worstPeak = std::max(worstPeak, 20 * std::log10(peak + 1e-30));
        CHECK(chrome.samples == ours, "%s: diferente do Chrome (resíduo %.1f dB do pico)", entry.path().string().c_str(), cmp.residualDb);
        CHECK(peak <= ceiling, "%s: pico %.3f dBFS acima do teto", entry.path().string().c_str(), 20 * std::log10(peak));
        if (inPeak <= knee) {
            // abaixo do joelho a curva é a reta: só o arredondamento do índice em float (como no Chrome), < −130 dBFS
            ++untouched;
            double d = 0;
            for (size_t i = 0; i < ours.size(); ++i) d = std::max(d, std::fabs(double(ours[i]) - before[i]));
            CHECK(d <= 3e-7, "%s: abaixo do joelho o som mudou %.3g", entry.path().string().c_str(), d);
        }
    }
    std::printf("Chrome (trava do volume geral): %d arquivos, %d idênticos bit a bit, resíduo máx. %.1f dB do pico; "
                "pico máx. %.2f dBFS; %d abaixo do joelho saíram iguais à entrada (até 3e-7)\n",
                files, identical, worst, worstPeak, untouched);
    return files;
}

static void testEngineMasterGuard() {
    using namespace slowcore;
    const int sr = 44100;
    EngineConfig cfg;
    cfg.sampleRate = sr;
    cfg.inputChannels = 2;
    cfg.maxBlockFrames = 4096;
    auto run = [&](double amp, bool guardOn) {
        Engine e(cfg);
        e.setMasterGuard(guardOn);
        const auto in = sineStereo(1000, sr, amp);
        std::vector<int16_t> out(in.size() + 64);
        size_t w = 0;
        for (size_t at = 0; at < in.size() / 2; at += 1000) {
            const size_t n = std::min<size_t>(1000, in.size() / 2 - at);
            w += e.process(in.data() + at * 2, n, out.data() + w * 2, out.size() / 2 - w);
        }
        out.resize(w * 2);
        return std::make_pair(in, out);
    };
    // Normal (sem efeitos): o som original sai pela trava; abaixo do joelho, igual bit a bit
    const auto quiet = run(0.5, true);
    CHECK(quiet.first == quiet.second, "Normal a −6 dBFS mudou com a trava do volume geral");
    // a 0 dBFS a trava segura o pico no teto de −1,1 dBFS; desligada, passa igual
    const auto loud = run(32767.0 / 32768.0, true);
    const auto open = run(32767.0 / 32768.0, false);
    int peak = 0;
    for (int16_t v : loud.second) peak = std::max(peak, std::abs(int(v)));
    const double peakDb = 20 * std::log10(peak / 32768.0);
    CHECK(peakDb <= MasterGuard::kCeilingDb + 0.01, "Normal a 0 dBFS: pico %.2f dBFS acima do teto da trava", peakDb);
    CHECK(peakDb >= MasterGuard::kCeilingDb - 0.2, "Normal a 0 dBFS: a trava baixou demais (%.2f dBFS)", peakDb);
    CHECK(open.first == open.second, "com a trava desligada o Normal mudou");
    std::printf("Trava do volume geral no motor: −6 dBFS igual bit a bit; 0 dBFS sai com pico %.2f dBFS\n", peakDb);
}

// N4.7c2: a mistura da passagem suave contra o Chrome (duas faixas sem efeito, rampas lineares e a trava)
static int testChromeCrossfade(const fs::path &stagesDir, const fs::path &signalsDir) {
    using namespace slowcore;
    int files = 0, identical = 0;
    double worst = -400;
    EngineConfig cfg;
    for (const auto &entry : fs::recursive_directory_iterator(stagesDir)) {
        if (!entry.is_regular_file() || entry.path().extension() != ".wav") continue;
        const fs::path paramsDir = entry.path().parent_path();
        if (paramsDir.parent_path().filename() != "crossfade") continue;
        const std::string rateDir = paramsDir.parent_path().parent_path().filename().string();
        // next<B>_fade<F>_gain<G>
        const std::string name = paramsDir.filename().string();
        const size_t f = name.find("_fade"), g = name.find("_gain");
        const std::string next = name.substr(4, f - 4);
        const double fade = std::stod(name.substr(f + 5, g - f - 5));
        const float gain = std::stof(name.substr(g + 5));
        WavF chrome, a, b;
        const fs::path dir = stagesDir / rateDir / "speed" / "speed1_cents0";
        if (!readWavFloat(entry.path(), chrome) || !readWavFloat(dir / entry.path().filename(), a) ||
            !readWavFloat(dir / (next + ".wav"), b)) {
            CHECK(false, "não consegui ler %s ou as entradas", entry.path().string().c_str());
            continue;
        }
        // as entradas de 1x do Chrome têm uma sobra no fim: corta no tamanho do sinal
        WavF sa, sb;
        if (!readWavFloat(signalsDir / rateDir / entry.path().filename(), sa) || !readWavFloat(signalsDir / rateDir / (next + ".wav"), sb)) {
            CHECK(false, "não consegui ler os sinais de %s", entry.path().string().c_str());
            continue;
        }
        a.samples.resize(sa.samples.size());
        b.samples.resize(sb.samples.size());
        ++files;
        const size_t rampFrames = static_cast<size_t>(std::llround(fade * a.rate));
        const size_t start = a.samples.size() / 2 - rampFrames;
        const size_t total = start + b.samples.size() / 2;
        CHECK(chrome.samples.size() / 2 == total, "%s: %zu quadros, esperado %zu", entry.path().string().c_str(),
              chrome.samples.size() / 2, total);
        // antes da passagem: só A pela trava (o mesmo caminho da saída normal)
        std::vector<float> ours(total * 2);
        std::vector<float> w(a.samples.begin(), a.samples.begin() + static_cast<std::ptrdiff_t>(start * 2));
        for (auto &v : w) v *= gain;
        MasterGuard().process(w.data(), start);
        std::copy(w.begin(), w.end(), ours.begin());
        // a passagem e o resto de B, em blocos de 1000, pela mistura do motor (em 16 bits só no fim, para comparar em float)
        cfg.sampleRate = static_cast<float>(a.rate);
        Engine dummy(cfg);
        Crossfade xf(dummy, nullptr, 0, static_cast<double>(rampFrames));
        std::vector<float> fa, fb;
        for (size_t at = start; at < total; at += 1000) {
            const size_t n = std::min<size_t>(1000, total - at);
            fa.assign(n * 2, 0.0f);
            fb.assign(n * 2, 0.0f);
            for (size_t i = 0; i < n; ++i) {
                for (size_t c = 0; c < 2; ++c) {
                    const size_t ia = (at + i) * 2 + c, ib = (at + i - start) * 2 + c;
                    if (ia < a.samples.size()) fa[i * 2 + c] = a.samples[ia] * gain;
                    fb[i * 2 + c] = b.samples[ib] * gain;
                }
            }
            const bool aEnded = at >= a.samples.size() / 2;
            xf.mixFloat(aEnded ? nullptr : fa.data(), fb.data(), n, ours.data() + at * 2);
        }
        const auto cmp = compareTo(chrome.samples, ours);
        if (chrome.samples == ours) ++identical;
        worst = std::max(worst, cmp.residualDb);
        double peak = 0;
        for (float v : ours) peak = std::max(peak, std::fabs(double(v)));
        CHECK(cmp.residualDb <= -110, "%s: resíduo %.1f dB do pico", entry.path().string().c_str(), cmp.residualDb);
        CHECK(peak <= std::pow(10.0, MasterGuard::kCeilingDb / 20.0), "%s: pico acima do teto", entry.path().string().c_str());
    }
    std::printf("Chrome (passagem suave): %d arquivos, %d idênticos bit a bit, resíduo máx. %.1f dB do pico\n", files, identical,
                worst);
    return files;
}

// N4.7c2: a faixa que entra, puxada aos pedaços do começo dela, sai igual ao mesmo motor processando tudo de uma vez;
// a soma em 16 bits é a trava de A × (1 − x) + B × x
static void testEngineCrossfade() {
    using namespace slowcore;
    const size_t sec = 44100;
    EngineConfig cfg;
    cfg.maxBlockFrames = 4096;
    const auto headIn = noiseInt16(sec * 3);
    const auto f = filters(120, 9000, 3, -1, 1);
    auto setUp = [&](Engine &e) {
        e.setSpeed(0.85f, 0.0f);
        e.setEffects(true, f, 0.2, ReverbRoom::Hall, 0.35);
        e.reset();
    };
    // a referência: o motor de B processando o começo inteiro de uma vez, em float
    Engine whole(cfg);
    setUp(whole);
    std::vector<float> ref(sec * 4 * 2);
    const size_t refFrames = whole.processFloat(headIn.data(), headIn.size() / 2, ref.data(), ref.size() / 2);
    // pela passagem: blocos de tamanhos variados, puxando só o que cada bloco pede
    Engine incoming(cfg);
    setUp(incoming);
    Crossfade xf(incoming, headIn.data(), headIn.size() / 2, 2.0 * sec);
    std::vector<float> got, tmp;
    size_t blocks[] = {1, 7, 333, 1024, 4096, 4100, 50};
    for (size_t k = 0; got.size() / 2 < refFrames; ++k) {
        const size_t n = std::min(blocks[k % 7], refFrames - got.size() / 2);
        tmp.assign(n * 2, 0.0f);
        const size_t w = xf.pullHead(tmp.data(), n);
        CHECK(w == n, "puxar %zu quadros devolveu %zu antes do fim do começo", n, w);
        got.insert(got.end(), tmp.begin(), tmp.end());
    }
    size_t diffs = 0;
    for (size_t i = 0; i < got.size(); ++i) diffs += got[i] != ref[i];
    CHECK(diffs == 0, "puxar aos pedaços mudou o som da faixa que entra (%zu amostras)", diffs);
    CHECK(xf.headConsumed() <= headIn.size() / 2, "leu além do começo");
    // o começo acaba: o resto sai em zero e o pedido não passa do fim
    tmp.assign(sec * 2 * 2, 1.0f);
    const size_t last = xf.pullHead(tmp.data(), sec * 2);
    bool zeros = true;
    for (size_t i = last * 2; i < tmp.size(); ++i) zeros &= tmp[i] == 0.0f;
    CHECK(last < sec * 2 && zeros, "depois do fim do começo: %zu quadros e o resto %s", last, zeros ? "zero" : "com som");
    // a soma em 16 bits: rampa de 1000 quadros, A constante 0,5, B constante 0,3, sobre 1500 quadros
    Engine dummy(cfg);
    Crossfade mixOnly(dummy, nullptr, 0, 1000.0);
    std::vector<float> a(1500 * 2, 0.5f), b(1500 * 2, 0.3f);
    std::vector<int16_t> out(1500 * 2);
    mixOnly.mix(a.data(), b.data(), 700, out.data());
    mixOnly.mix(a.data(), b.data(), 800, out.data() + 1400);
    bool rampOk = true;
    const MasterGuard guard;
    for (size_t i = 0; i < 1500; ++i) {
        const double x = std::min(1.0, i / 1000.0);
        float v[2];
        v[0] = v[1] = 0.5f * static_cast<float>(1.0 - x) + 0.3f * static_cast<float>(x);
        guard.process(v, 1);
        rampOk &= out[2 * i] == toInt16(v[0]);
    }
    CHECK(rampOk, "a soma com as rampas não deu A × (1 − x) + B × x");
    CHECK(mixOnly.rampDone(), "a rampa não terminou depois de 1000 quadros");
    std::printf("Passagem suave no motor: a faixa que entra puxada em pedaços é igual bit a bit (%zu quadros); "
                "a soma segue as rampas\n", refFrames);
}

static void testLimiterBehaviour() {
    using namespace slowcore;
    const float sr = 44100;
    const size_t frames = 44100 * 2;
    Limiter probe(sr);
    const size_t lat = probe.compressor().latencyFrames();
    CHECK(lat == 264, "atraso do limitador: %zu quadros (Chromium: 264 em 44,1 kHz)", lat);
    // abaixo do limiar (−12 dBFS): o mesmo som, só atrasado 6 ms (o ganho automático é desfeito)
    std::vector<float> x(frames * 2);
    for (size_t i = 0; i < frames; ++i) x[2 * i] = x[2 * i + 1] = static_cast<float>(0.25 * std::sin(2 * 3.141592653589793 * 1000 * i / sr));
    auto y = x;
    Limiter quiet(sr);
    for (size_t at = 0; at < frames; at += 500) quiet.process(y.data() + at * 2, std::min<size_t>(500, frames - at));
    double worst = 0;
    for (size_t i = sr; i + lat < frames; ++i) worst = std::max(worst, std::fabs(double(y[(i + lat) * 2]) - x[i * 2]));
    const double quietDb = 20 * std::log10(worst / 0.25 + 1e-30);
    CHECK(quietDb < -50, "abaixo do limiar o som mudou: diferença %.1f dB", quietDb);
    // +6 dBFS: o pico cai para o teto (−1,5 dBFS) e o pico verdadeiro fica abaixo de −1 dBTP
    for (auto &v : x) v *= 8.0f;
    y = x;
    Limiter loud(sr);
    for (size_t at = 0; at < frames; at += 500) loud.process(y.data() + at * 2, std::min<size_t>(500, frames - at));
    double peak = 0;
    for (float v : y) peak = std::max(peak, std::fabs(double(v)));
    const double peakDb = 20 * std::log10(peak);
    const double tp = truePeakDb(y);
    CHECK(peakDb <= -1.5 + 1e-4, "seno a +6 dBFS saiu com pico %.2f dBFS", peakDb);
    CHECK(tp <= -1.0, "seno a +6 dBFS saiu com pico verdadeiro %.2f dBTP", tp);
    // parado: pular a conta (silêncio) dá o mesmo que fazer a conta; com som guardado no atraso de 6 ms, não pula
    // (som forte, 0,25 s de silêncio, som, 1 s de silêncio, som baixo com uma pausa de 700 quadros, som forte; os
    // silêncios começam no meio de um bloco. Com o som baixo o ganho já está parado: só o atraso guarda o som)
    std::vector<float> a(frames * 2, 0.0f);
    for (size_t i = 0; i < frames; ++i) {
        const bool sound = i < 10000 || (i >= 21025 && i < 30000) || (i >= 74100 && (i < 80000 || i >= 80700));
        const float v = i >= 74100 && i < 86000 ? x[2 * i] / 8 : x[2 * i];
        if (sound) a[2 * i] = a[2 * i + 1] = v;
    }
    auto b = a;
    Limiter full(sr), skipping(sr);
    size_t skipped = 0;
    for (size_t at = 0; at < frames; at += 300) {
        const size_t n = std::min<size_t>(300, frames - at);
        full.processAll(a.data() + at * 2, n);
        bool silent = true;
        for (size_t i = 0; i < n * 2; ++i) silent = silent && b[at * 2 + i] == 0.0f;
        if (skipping.resting() && silent) skipped += n;
        skipping.process(b.data() + at * 2, n);
    }
    double restDiff = 0;
    for (size_t i = 0; i < a.size(); ++i) restDiff = std::max(restDiff, std::fabs(double(a[i]) - b[i]));
    CHECK(skipped > frames / 4, "o limitador não descansou no silêncio (%zu quadros pulados)", skipped);
    CHECK(restDiff < 1e-6, "descansar mudou o som depois: %.3g", restDiff);
    std::printf("Limitador: atraso %zu quadros; abaixo do limiar diferença %.1f dB; seno a +6 dBFS sai com pico %.2f dBFS e "
                "%.2f dBTP; descansando no silêncio (%zu quadros) a diferença é %.1e\n",
                lat, quietDb, peakDb, tp, skipped, restDiff);
}

static void testEngineLimiter() {
    // o motor com graves +10 dB num ruído forte: o caminho dos efeitos sai limitado; desligado, o original
    using namespace slowcore;
    const size_t sec = 44100;
    std::vector<int16_t> in = noiseInt16(sec * 3);
    for (auto &v : in) v = static_cast<int16_t>(std::clamp(int(v) * 3, -32767, 32767));
    const auto f = filters(20, 18000, 10, 0, 0);
    const auto on = runEngineEffects(in, {{0, true, f}}, 1024);
    std::vector<float> fl(on.size());
    for (size_t i = 0; i < on.size(); ++i) fl[i] = toFloat(on[i]);
    const double tp = truePeakDb(fl);
    CHECK(tp <= -1.0, "motor com graves +10 dB: pico verdadeiro %.2f dBTP", tp);
    const auto off = runEngineEffects(in, {{0, false, f}}, 1024);
    CHECK(firstDiff(off, guardedInt16(in)) == SIZE_MAX, "desligado o limitador mexeu no som original");
    std::printf("Limitador no motor: ruído forte com graves +10 dB sai a %.2f dBTP; desligado, o som original intacto\n", tp);
}

// ---------------- N4.8c · trava extra de pico verdadeiro ----------------

static std::vector<float> guardPeaks(std::vector<float> w, float rate, size_t block) {
    slowcore::PeakGuard guard(rate);
    for (size_t at = 0; at < w.size() / 2; at += block) guard.process(w.data() + at * 2, std::min(block, w.size() / 2 - at));
    return w;
}

static void testPeakGuard() {
    using namespace slowcore;
    const size_t d = PeakGuard::kDelayFrames, frames = 44100 * 2;
    const double pi = 3.141592653589793;
    // abaixo do teto: o mesmo som, bit a bit, 88 quadros depois. O seno chega a 0,1 dB do teto (entra aos poucos: um
    // começo seco também passa do teto entre as amostras)
    std::vector<float> tone(frames * 2), noise(frames * 2);
    uint32_t seed = 99;
    for (size_t i = 0; i < frames; ++i) {
        for (size_t c = 0; c < 2; ++c) {
            tone[2 * i + c] = float(std::min(1.0, double(i) / 4410) * std::pow(10.0, -1.2 / 20) * std::sin(2 * pi * 997 * double(i) / 44100 + double(c)));
            noise[2 * i + c] = (TapeHiss::nextRandom(seed) * 2 - 1) * 0.35f;
        }
    }
    for (const auto &x : {tone, noise}) {
        for (size_t block : {1u, 77u, 1024u}) {
            const auto y = guardPeaks(x, 44100, block);
            size_t diffs = 0;
            for (size_t i = 0; i < frames * 2; ++i) diffs += y[i] != (i < d * 2 ? 0.0f : x[i - d * 2]);
            CHECK(diffs == 0, "trava extra abaixo do teto mudou o som (%zu amostras, blocos de %zu)", diffs, block);
        }
    }
    // feitos para enganar a trava das amostras: todas em −1,5 dBFS, e a onda entre elas bem acima
    const float top = float(std::pow(10.0, -1.5 / 20));
    double worst = -400, worstIn = -400;
    for (float rate : {44100.f, 48000.f}) {
        std::vector<std::vector<float>> hard;
        for (int kind = 0; kind < 6; ++kind) {
            std::vector<float> x(frames * 2);
            uint32_t r = 5;
            for (size_t i = 0; i < frames; ++i) {
                for (size_t c = 0; c < 2; ++c) {
                    float v = 0;
                    if (kind == 0) v = i % 4 < 2 ? top : -top;                                        // um quarto da taxa
                    else if (kind == 1) v = TapeHiss::nextRandom(r) < 0.5f ? top : -top;              // ruído de dois valores
                    else if (kind == 2) v = std::clamp(float(8 * std::sin(2 * pi * 5012 * double(i) / rate)), -top, top);
                    else if (kind == 3) v = i % 9000 < 40 ? (i % 4 < 2 ? top : -top) : 0.0f;          // estouros curtos no silêncio
                    else if (kind == 4) v = c == 0 ? (i % 4 < 2 ? top : -top) : 0.1f;                 // só de um lado
                    else if (i % 5000 < 32) {
                        // as duas amostras do meio baixas e as vizinhas todas a favor do pico entre elas
                        const int k = int(i % 5000) - 16;
                        const int far = k >= 0 ? k : -k - 1;
                        v = far == 0 ? 0.35f : (far % 2 ? -top : top);
                    }
                    x[2 * i + c] = v;
                }
            }
            hard.push_back(std::move(x));
        }
        for (size_t k = 0; k < hard.size(); ++k) {
            const auto y = guardPeaks(hard[k], rate, 441);
            const double in = truePeakDb(hard[k]), out = truePeakDb(y);
            CHECK(in > -1.0, "sinal difícil %zu: entra a %.2f dBTP, não testa a trava", k, in);
            CHECK(out <= -1.0, "sinal difícil %zu a %.0f Hz: saiu com %.3f dBTP", k, rate, out);
            // num pico sozinho o volume fica baixo até ele sair inteiro (−1,054; soltando antes da hora, −1,022)
            if (k == 5) CHECK(out <= -1.04, "pico sozinho saiu com %.3f dBTP: o volume voltou cedo demais", out);
            worst = std::max(worst, out);
            worstIn = std::max(worstIn, in);
            // os dois lados descem juntos: a relação entre eles não muda
            if (k == 4) {
                bool same = true;
                for (size_t i = d; i < frames; ++i) {
                    const double gl = double(y[2 * i]) / hard[k][2 * (i - d)], gr = double(y[2 * i + 1]) / hard[k][2 * (i - d) + 1];
                    same &= std::fabs(gl - gr) < 1e-5;
                }
                CHECK(same, "a trava extra baixou um lado só");
            }
            // o volume muda devagar: nunca mais que 1/64 do caminho por quadro
            double step = 0;
            for (size_t i = d + 1; i < frames; ++i) {
                const double x = hard[k][2 * (i - d)], before = hard[k][2 * (i - d - 1)];
                if (std::fabs(x) >= 0.05 && std::fabs(before) >= 0.05) step = std::max(step, std::fabs(y[2 * i] / x - y[2 * (i - 1)] / before));
            }
            CHECK(step <= 1.0 / PeakGuard::kRampFrames, "sinal difícil %zu: o volume saltou %.4f de um quadro para o outro", k, step);
            // blocos de outro tamanho e sem descansar no silêncio: o mesmo som
            auto all = hard[k];
            PeakGuard whole(rate);
            whole.processAll(all.data(), frames);
            CHECK(all == y, "sinal difícil %zu: o tamanho do bloco ou o descanso mudou o som", k);
        }
    }
    // depois de um pico, volta a ser idêntico; com a entrada em silêncio, descansa; depois de zerar, é como nova
    std::vector<float> burst(frames * 2);
    for (size_t i = 0; i < frames; ++i) burst[2 * i] = burst[2 * i + 1] = i < 2000 ? (i % 4 < 2 ? top : -top) : tone[2 * i] * 0.5f;
    const auto after = guardPeaks(burst, 44100, 300);
    size_t late = 0;
    for (size_t i = 44100 * 2; i < frames * 2; ++i) late += after[i] != burst[i - d * 2];
    CHECK(late == 0, "1 s depois do pico a trava extra ainda mexia no som (%zu amostras)", late);
    // som baixo que para de repente: os 88 quadros guardados ainda saem, com o silêncio em blocos pequenos
    for (size_t sound : {1000u, 1040u, 1100u}) {
        std::vector<float> cut(4000 * 2);
        for (size_t i = 0; i < sound * 2; ++i) cut[i] = tone[44100 + i] * 0.2f;
        const auto got = guardPeaks(cut, 44100, 20);
        size_t lost = 0;
        for (size_t i = d * 2; i < cut.size(); ++i) lost += got[i] != cut[i - d * 2];
        CHECK(lost == 0, "a trava extra descansou com som guardado (%zu amostras perdidas)", lost);
    }
    PeakGuard reused(44100);
    auto first = burst;
    reused.process(first.data(), 1000);
    CHECK(!reused.resting(), "com som guardado a trava extra diz que descansa");
    reused.reset();
    auto again = burst;
    reused.processAll(again.data(), frames);
    CHECK(again == after, "depois de zerar, a trava extra lembrou o som de antes");
    std::vector<float> silence(2 * 44100 * 2, 0.0f);
    reused.process(silence.data(), 2 * 44100);
    CHECK(reused.resting(), "a trava extra não descansou depois de 2 s de silêncio");
    // custo: agindo o tempo todo (o pior caso) e com som alto em que ela só confere
    PeakGuard cost(48000);
    std::vector<float> minute(48000 * 60 * 2);
    for (size_t i = 0; i < minute.size(); ++i) minute[i] = TapeHiss::nextRandom(seed) < 0.5f ? top : -top;
    const auto t0 = std::chrono::steady_clock::now();
    for (size_t at = 0; at < minute.size() / 2; at += 1024) cost.process(minute.data() + at * 2, std::min<size_t>(1024, minute.size() / 2 - at));
    const double busy = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    for (size_t i = 0; i < minute.size(); ++i) minute[i] = 0.85f * float(std::sin(double(i / 2) * 0.13));
    cost.reset();
    const auto t1 = std::chrono::steady_clock::now();
    for (size_t at = 0; at < minute.size() / 2; at += 1024) cost.process(minute.data() + at * 2, std::min<size_t>(1024, minute.size() / 2 - at));
    const double loud = std::chrono::duration<double>(std::chrono::steady_clock::now() - t1).count();
    std::printf("Trava extra: abaixo do teto, igual bit a bit (%zu quadros depois); sinais difíceis entram com até %.2f e saem com "
                "no máximo %.3f dBTP; custo %.2f%% de um núcleo só conferindo som alto, %.2f%% agindo o tempo todo\n",
                d, worstIn, worst, loud / 60 * 100, busy / 60 * 100);
}

/** N4.10c: o medidor de pico verdadeiro da exportação. */
static void testTruePeakMeter() {
    using namespace slowcore;
    // seno a 1/4 da taxa com as amostras a 45 graus: as amostras param em 0,707 e o som chega a 1
    std::vector<float> s(44100 * 2);
    for (size_t i = 0; i < s.size() / 2; ++i) {
        s[i * 2] = float(0.8 * std::sin(1.5707963267948966 * double(i) + 0.7853981633974483));
        s[i * 2 + 1] = s[i * 2] * 0.5f;
    }
    for (size_t chunk : {size_t(1), size_t(37), size_t(8192), s.size() / 2}) {
        TruePeakMeter m;
        for (size_t at = 0; at < s.size() / 2; at += chunk) m.add(s.data() + at * 2, std::min(chunk, s.size() / 2 - at));
        const float peak = m.finish();
        // o começo de repente do seno passa um pouco do valor dele
        CHECK(peak > 0.79f && peak < 0.9f, "pico verdadeiro em pedaços de %zu: %.4f", chunk, peak);
    }
    // o último quadro conta, e o silêncio é 0
    TruePeakMeter last, silent;
    const float one[4] = {0.f, 0.f, 0.f, -0.5f}, zero[4] = {};
    last.add(one, 2);
    silent.add(zero, 2);
    CHECK(std::fabs(last.finish() - 0.5f) < 1e-6f, "pico no último quadro");
    CHECK(silent.finish() == 0.0f, "pico do silêncio");
}

static void testEnginePeakGuard() {
    using namespace slowcore;
    const size_t sec = 44100;
    const size_t d = PeakGuard::kDelayFrames;
    // ligar e desligar os efeitos, trocar o 8D e pular, com um som que passa do limite sem a trava extra
    // (batidas secas de ruído 12 dB acima do máximo, como a entrada +12 dB da ADR 014)
    std::vector<float> in(sec * 6 * 2);
    uint32_t seed = 3;
    for (size_t i = 0; i < sec * 6; ++i) {
        const float v = TapeHiss::nextRandom(seed) < 0.5f ? 4.0f : -4.0f;
        in[2 * i] = in[2 * i + 1] = i % 11025 < 3000 ? v : 0.0f;
    }
    const auto f = filters(20, 18000, 0, 0, 0);
    auto run = [&](bool guardOn, bool live) {
        EngineConfig cfg;
        Engine e(cfg);
        e.setMasterGuard(false);
        e.setPeakGuard(guardOn);
        e.setEffects(true, f, 0, ReverbRoom::None, 0, true);
        e.reset();
        std::vector<float> out(in.size() + 64);
        size_t w = 0;
        for (size_t at = 0, n = 0; at < in.size() / 2; at += n) {
            n = std::min<size_t>(1000, in.size() / 2 - at);
            if (live && at == 2 * 44000) e.setEffects(true, f, 0.3, ReverbRoom::Hall, 0.3, false);
            if (live && at == 4 * 44000) e.reset();
            w += e.processFloatInput(in.data() + at * 2, n, out.data() + w * 2, out.size() / 2 - w);
        }
        out.resize(w * 2);
        return out;
    };
    const auto off = run(false, false), on = run(true, false);
    const double tpOff = truePeakDb(off, true), tpOn = truePeakDb(on, true);
    CHECK(tpOff > -1.0, "o som do teste não passa do limite sem a trava extra (%.2f dBTP)", tpOff);
    CHECK(tpOn <= -1.0, "motor com a trava extra: %.3f dBTP", tpOn);
    // no motor, é a trava solta aplicada depois do limitador
    CHECK(guardPeaks(off, 44100, 512) == on, "a trava extra no motor não deu igual à peça solta");
    const double tpLive = truePeakDb(run(true, true), true);
    CHECK(tpLive <= -1.0, "motor com trocas ao vivo e pulo: %.3f dBTP", tpLive);
    // pulou no meio do som: nada de antes sai depois
    Engine jumped{EngineConfig{}};
    jumped.setEffects(true, f);
    jumped.reset();
    std::vector<float> rest(4096 * 2, 0.0f), heard(8192 * 2);
    jumped.processFloatInput(in.data(), 2000, heard.data(), heard.size() / 2);
    jumped.reset();
    const size_t n = jumped.processFloatInput(rest.data(), 4096, heard.data(), heard.size() / 2);
    size_t leaked = 0;
    for (size_t i = 0; i < n * 2; ++i) leaked += heard[i] != 0.0f;
    CHECK(leaked == 0, "depois de pular ainda saiu o som de antes (%zu amostras)", leaked);
    // som comum com efeito: a trava não age, e o som do motor é o de antes, 88 quadros depois
    const auto music = noiseInt16(sec * 2);
    auto quiet = [&](bool guardOn) {
        Engine e{EngineConfig{}};
        e.setPeakGuard(guardOn);
        e.setEffects(true, filters(120, 4500, 1.5f, 0.5f, -2.5f), 0.2, ReverbRoom::Hall, 0.3);
        e.setInputGain(0.5f, true);
        e.reset();
        std::vector<int16_t> out(music.size() + 64);
        const size_t w = e.process(music.data(), music.size() / 2, out.data(), out.size() / 2);
        out.resize(w * 2);
        return out;
    };
    const auto plain = quiet(false), guarded = quiet(true);
    size_t diffs = plain.size() != guarded.size();
    for (size_t i = d * 2; i < guarded.size(); ++i) diffs += guarded[i] != plain[i - d * 2];
    CHECK(diffs == 0, "com som comum a trava extra mudou o som do motor (%zu amostras)", diffs);
    // Normal: o som original não passa por ela (nem atrasa)
    Engine normal{EngineConfig{}};
    std::vector<int16_t> same(music.size() + 64);
    const size_t w = normal.process(music.data(), music.size() / 2, same.data(), same.size() / 2);
    same.resize(w * 2);
    CHECK(same == guardedInt16(music), "no Normal a trava extra mexeu no som original");
    std::printf("Trava extra no motor: %.2f dBTP sem ela, %.2f com ela, %.2f com trocas ao vivo e pulo; som comum igual bit a bit\n",
                tpOff, tpOn, tpLive);
}

// ---------------- N4.8a · a cadeia inteira contra a referência da N1 ----------------

static void writeWavFloat(const fs::path &path, const std::vector<float> &stereo, int rate) {
    fs::create_directories(path.parent_path());
    std::ofstream f(path, std::ios::binary);
    auto u16 = [&](uint16_t v) { f.put(char(v & 0xff)); f.put(char(v >> 8)); };
    auto u32 = [&](uint32_t v) { u16(uint16_t(v & 0xffff)); u16(uint16_t(v >> 16)); };
    const uint32_t bytes = static_cast<uint32_t>(stereo.size() * 4);
    f.write("RIFF", 4); u32(36 + bytes); f.write("WAVE", 4);
    f.write("fmt ", 4); u32(16); u16(3); u16(2); u32(uint32_t(rate)); u32(uint32_t(rate) * 8); u16(8); u16(32);
    f.write("data", 4); u32(bytes);
    f.write(reinterpret_cast<const char *>(stereo.data()), bytes);
}

/** Uma linha de reference/full-settings.tsv (os ajustes que o motor web usou em cada gravação). */
struct FullRow {
    std::string key, signal, preset, room;
    int rate = 0, wav = 0;
    size_t frames = 0;
    bool bypass = false, pan8d = false;
    double speed = 1, cents = 0, hp = 20, lp = 20000, bass = 0, mid = 0, treble = 0, sat = 0, wet = 0, panRate = 0.14,
           wow = 0, hiss = 0, rain = 0, storm = 0, lufs = std::numeric_limits<double>::quiet_NaN();
};

static std::vector<FullRow> readFullSettings(const fs::path &tsv) {
    std::ifstream f(tsv);
    std::string line;
    std::vector<FullRow> rows;
    std::vector<std::string> header;
    auto split = [](const std::string &l) {
        std::vector<std::string> out;
        size_t at = 0;
        for (;;) {
            const size_t t = l.find('\t', at);
            out.push_back(l.substr(at, t == std::string::npos ? std::string::npos : t - at));
            if (t == std::string::npos) break;
            at = t + 1;
        }
        return out;
    };
    while (std::getline(f, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (line.empty()) continue;
        if (header.empty()) {
            header = split(line);
            continue;
        }
        const auto c = split(line);
        auto get = [&](const char *name) -> const std::string & {
            for (size_t i = 0; i < header.size(); ++i)
                if (header[i] == name) return c.at(i);
            throw std::runtime_error(std::string("coluna ") + name);
        };
        auto num = [&](const char *name) { return std::stod(get(name)); };
        FullRow r;
        r.key = get("key");
        r.signal = get("signal");
        r.preset = get("preset");
        r.room = get("room");
        r.rate = std::stoi(get("rate"));
        r.frames = std::stoul(get("frames"));
        r.wav = std::stoi(get("wav"));
        r.bypass = get("bypass") == "1";
        r.pan8d = get("pan8d") == "1";
        r.speed = num("speed"); r.cents = num("cents");
        r.hp = num("highPassHz"); r.lp = num("lowPassHz");
        r.bass = num("bassDb"); r.mid = num("midDb"); r.treble = num("trebleDb");
        r.sat = num("saturation"); r.wet = num("wet"); r.panRate = num("pan8dRateHz");
        r.wow = num("wow"); r.hiss = num("hiss"); r.rain = num("rain"); r.storm = num("storm");
        if (get("musicLufs") != "-") r.lufs = num("musicLufs");
        rows.push_back(r);
    }
    return rows;
}

/** O loop de chuva como o Chrome decodificou (etapa "texture"), já na taxa das gravações. */
static std::shared_ptr<const slowcore::RainTexture> chromeTexture(const fs::path &stagesDir, int rate, const char *kind, double lufs) {
    WavF w;
    if (!readWavFloat(stagesDir / std::to_string(rate) / "texture" / (std::string("kind") + kind) / "music.wav", w)) return nullptr;
    std::vector<int16_t> pcm(w.samples.size());
    for (size_t i = 0; i < pcm.size(); ++i) pcm[i] = slowcore::toInt16(w.samples[i]);
    return slowcore::rain::makeTexture(pcm.data(), pcm.size() / 2, 2, rate, rate, lufs);
}

/** Toca uma gravação inteira do jeito do `renderAudioOffline`: sem a trava geral, chuva fixa, com a cauda. */
static std::vector<float> renderFull(const FullRow &r, const std::vector<float> &input,
                                     const std::shared_ptr<const slowcore::RainTexture> &rainTex,
                                     const std::shared_ptr<const slowcore::RainTexture> &stormTex, size_t *musicEnd = nullptr,
                                     bool peakGuard = false) {
    using namespace slowcore;
    EngineConfig cfg;
    cfg.sampleRate = float(r.rate);
    cfg.inputChannels = 2;
    Engine engine(cfg);
    engine.setMasterGuard(false);
    engine.setPeakGuard(peakGuard);  // o Chrome não tem a trava extra (N4.8c)
    engine.setSpeed(float(r.speed), float(r.cents));
    FilterSettings f;
    f.highPassHz = float(r.hp); f.lowPassHz = float(r.lp);
    f.bassBoostDb = float(r.bass); f.midGainDb = float(r.mid); f.trebleGainDb = float(r.treble);
    engine.setEffects(!r.bypass, f, r.sat, reverb::roomFromName(r.room.c_str()), r.wet, r.pan8d, r.panRate, r.wow, r.hiss, r.rain, r.storm);
    if (r.rain > 0) engine.setRainTexture(RainKind::Rain, rainTex);
    if (r.storm > 0) engine.setRainTexture(RainKind::Storm, stormTex);
    engine.reset();
    // como o `setMusicLoudness` logo no começo da exportação: a chuva sai do zero e sobe em 50 ms
    if (std::isfinite(r.lufs)) engine.setFixedMusicLoudness(r.lufs);
    std::vector<float> out(r.frames * 2 + 8192 * 2);
    size_t written = engine.processFloatInput(input.data(), input.size() / 2, out.data(), out.size() / 2);
    for (;;) {
        const size_t n = engine.finishFloat(out.data() + written * 2, out.size() / 2 - written);
        if (n == 0) break;
        written += n;
    }
    if (musicEnd) *musicEnd = written;
    if (std::getenv("SLOWCORE_FULL_DEBUG")) std::printf("%s: fim da música no quadro %zu de %zu\n", r.key.c_str(), written, r.frames);
    if (written < r.frames) engine.tailFloat(out.data() + written * 2, r.frames - written);
    out.resize(r.frames * 2);
    return out;
}

/**
 * As 554 gravações com WAV: o motor nativo contra o Chrome, amostra a amostra. As 612 misturas de 2
 * ambientes (só com o resumo na N1) também são tocadas e gravadas, para o medidor comparar o resumo.
 * Grava os WAV do nativo e `residuals.tsv` em `outDir` (fora do Git).
 */
static int testChromeFull(const fs::path &tsv, const fs::path &coreDir, const fs::path &stagesDir, const fs::path &signalsDir,
                          const fs::path &outDir) {
    using namespace slowcore;
    const auto rows = readFullSettings(tsv);
    CHECK(rows.size() == 1166, "full-settings.tsv com %zu linhas (esperado 1166)", rows.size());
    std::map<int, std::shared_ptr<const RainTexture>> rainTex, stormTex;
    std::map<std::string, std::vector<float>> signals;
    std::map<std::string, double> worstByPreset;
    std::ofstream res(outDir / "residuals.tsv");
    res << "key\tresidualDb\tmaxAbsDiff\ttailResidualDb\tmusicEndFrame\tfirstTailDiffFrame\n";
    int compared = 0, rendered = 0;
    double worst = -400;
    std::string worstKey;
    const char *only = std::getenv("SLOWCORE_FULL_ONLY");  // investigar: só as gravações com este trecho no nome
    for (const auto &r : rows) {
        if (only && r.key.find(only) == std::string::npos) continue;
        if (!rainTex.count(r.rate)) {
            rainTex[r.rate] = chromeTexture(stagesDir, r.rate, "rain", rain::kRainLufs);
            stormTex[r.rate] = chromeTexture(stagesDir, r.rate, "storm", rain::kStormLufs);
        }
        if ((r.rain > 0 && !rainTex[r.rate]) || (r.storm > 0 && !stormTex[r.rate])) {
            CHECK(false, "%s: falta a textura de chuva do Chrome (etapa texture)", r.key.c_str());
            continue;
        }
        const std::string sk = std::to_string(r.rate) + "/" + r.signal;
        if (!signals.count(sk)) {
            WavF s;
            if (!readWavFloat(signalsDir / std::to_string(r.rate) / (r.signal + ".wav"), s)) {
                CHECK(false, "não consegui ler o sinal %s", sk.c_str());
                continue;
            }
            signals[sk] = std::move(s.samples);
        }
        size_t musicEnd = 0;
        const auto ours = renderFull(r, signals[sk], rainTex[r.rate], stormTex[r.rate], &musicEnd);
        writeWavFloat(outDir / (r.key + ".wav"), ours, r.rate);
        ++rendered;
        bool finite = true;
        for (const float v : ours) finite = finite && std::isfinite(v);
        CHECK(finite, "%s: amostra inválida na saída do nativo", r.key.c_str());
        if (!r.wav) continue;
        WavF chrome;
        if (!readWavFloat(coreDir / (r.key + ".wav"), chrome)) {
            CHECK(false, "não consegui ler a gravação do Chrome %s", r.key.c_str());
            continue;
        }
        CHECK(chrome.samples.size() == ours.size(), "%s: %zu quadros no Chrome e %zu no nativo", r.key.c_str(), chrome.samples.size() / 2,
              ours.size() / 2);
        // a música e a cauda separadas: quando a fonte acaba, o Chrome joga fora o som que ainda estava dentro
        // dos efeitos (o atraso da fita, o do limitador); a cauda é conferida pelas gravações com silêncio no fim
        const size_t tailAt = 2 * musicEnd;
        double peak = 0, err = 0, errTail = 0;
        size_t firstTail = SIZE_MAX;
        for (size_t i = 0; i < chrome.samples.size() && i < ours.size(); ++i) {
            peak = std::max(peak, std::fabs(double(chrome.samples[i])));
            const double e = std::fabs(double(chrome.samples[i]) - ours[i]);
            if (i < tailAt) err = std::max(err, e);
            else errTail = std::max(errTail, e);
            if (i >= tailAt && e > 1e-4 && firstTail == SIZE_MAX) firstTail = i / 2;
        }
        const double db = 20 * std::log10(err / std::max(peak, 1e-12) + 1e-300);
        const double dbTail = 20 * std::log10(errTail / std::max(peak, 1e-12) + 1e-300);
        // limites (pico da diferença ÷ pico do Chrome): a fita tem o erro do próprio Chrome no atraso que oscila
        // (-60 dB, N4.6b) e a chuva/tempestade com a música alta passa pelo limitador, que aumenta diferenças
        // mínimas por instantes; o resto fica abaixo de -60 dB
        const double limit = (r.wow > 0 || r.rain > 0 || r.storm > 0) ? -50.0 : -60.0;
        CHECK(db <= limit, "%s: diferença para o Chrome durante a música %.1f dB (limite %.0f dB)", r.key.c_str(), db, limit);
        res << r.key << '\t' << db << '\t' << err << '\t' << dbTail << '\t' << musicEnd << '\t'
            << (firstTail == SIZE_MAX ? -1 : long(firstTail)) << '\n';
        const std::string group = r.preset + (r.key.find('+') != std::string::npos ? " + ambiente" : "") + " @" + std::to_string(r.rate);
        const auto it = worstByPreset.find(group);
        if (it == worstByPreset.end() || db > it->second) worstByPreset[group] = db;
        if (db > worst) {
            worst = db;
            worstKey = r.key;
        }
        ++compared;
    }
    // a cauda: as mesmas cadeias com 10 s de silêncio depois do sinal (a fonte do Chrome não acaba antes)
    int padded = 0;
    double worstPadded = -400, worstPlain = -400;
    std::string worstPlainKey;
    std::string worstPaddedKey;
    for (const auto &r : rows) {
        if (r.rate != 44100 || r.key.find('+') != std::string::npos || (r.signal != "music" && r.signal != "impulse")) continue;
        if (only && r.key.find(only) == std::string::npos) continue;
        WavF chrome, s;
        if (!readWavFloat(stagesDir / "44100" / "padded" / r.preset / (r.signal + ".wav"), chrome)) {
            CHECK(false, "falta a gravação do Chrome com silêncio no fim de %s", r.key.c_str());
            continue;
        }
        if (!readWavFloat(signalsDir / "44100" / (r.signal + ".wav"), s)) continue;
        // sem o silêncio: o fim da música e a cauda que o tocador soa depois (`tailFloat`) contra a fonte que segue
        // tocando silêncio no Chrome; a diferença é só o último quadro da leitura entre amostras
        const auto plain = renderFull(r, s.samples, rainTex[44100], stormTex[44100]);
        double plainPeak = 0, plainErr = 0;
        for (size_t i = 0; i < plain.size() && i < chrome.samples.size(); ++i) {
            plainPeak = std::max(plainPeak, std::fabs(double(chrome.samples[i])));
            plainErr = std::max(plainErr, std::fabs(double(chrome.samples[i]) - plain[i]));
        }
        const double plainDb = 20 * std::log10(plainErr / std::max(plainPeak, 1e-12) + 1e-300);
        if (plainDb > worstPlain) {
            worstPlain = plainDb;
            worstPlainKey = r.key;
        }
        s.samples.resize(s.samples.size() + 2 * 441000, 0.0f);
        const auto ours = renderFull(r, s.samples, rainTex[44100], stormTex[44100]);
        CHECK(chrome.samples.size() >= ours.size(), "%s com silêncio: o Chrome gravou menos que %zu quadros", r.key.c_str(), r.frames);
        double peak = 0, err = 0;
        for (size_t i = 0; i < ours.size() && i < chrome.samples.size(); ++i) {
            peak = std::max(peak, std::fabs(double(chrome.samples[i])));
            err = std::max(err, std::fabs(double(chrome.samples[i]) - ours[i]));
        }
        const double db = 20 * std::log10(err / std::max(peak, 1e-12) + 1e-300);
        const double paddedLimit = r.wow > 0 ? -55.0 : -85.0;
        CHECK(plainDb <= paddedLimit, "%s: a cauda do tocador difere %.1f dB da fonte do Chrome tocando silêncio (limite %.0f dB)",
              r.key.c_str(), plainDb, paddedLimit);
        CHECK(db <= paddedLimit, "%s com silêncio no fim: diferença para o Chrome %.1f dB (limite %.0f dB)", r.key.c_str(), db, paddedLimit);
        res << "padded/" << r.key << '\t' << db << '\t' << err << '\t' << plainDb << "\t\t\n";
        if (db > worstPadded) {
            worstPadded = db;
            worstPaddedKey = r.key;
        }
        ++padded;
    }
    std::printf("Cadeia inteira com silêncio no fim: %d gravações, pior diferença %.1f dB (%s); sem o silêncio, com a cauda "
                "do tocador: pior %.1f dB (%s)\n", padded, worstPadded, worstPaddedKey.c_str(), worstPlain, worstPlainKey.c_str());
    std::printf("Cadeia inteira (N4.8a): %d gravações tocadas, %d comparadas com o Chrome; pior diferença %.1f dB (%s)\n", rendered,
                compared, worst, worstKey.c_str());
    for (const auto &[k, v] : worstByPreset) std::printf("  %-28s pior %.1f dB\n", k.c_str(), v);
    return compared;
}

// ---------------- N4.8b · a mesma cadeia no celular e no PC ----------------

/**
 * Toca as gravações da cadeia inteira e manda o som pela saída padrão, sem gravar nada: para cada uma, uma
 * linha "chave<TAB>taxa<TAB>quadros" e as amostras float estéreo; no fim, "fim<TAB>quantas". O
 * `compare-device.mjs` roda este modo no celular e no PC ao mesmo tempo e compara amostra a amostra.
 * `shard` "i/n": só as gravações de índice i, i+n, i+2n... (para usar mais de um núcleo).
 * `peaksOnly` (N4.8c): em vez do som, só o pico verdadeiro (dBTP) e o das amostras (dBFS) de cada gravação;
 * `peakGuard`: com a trava extra de pico verdadeiro, como no app.
 */
static int dumpFull(const fs::path &tsv, const fs::path &stagesDir, const fs::path &signalsDir, const std::string &shard,
                    bool peaksOnly, bool peakGuard) {
    using namespace slowcore;
#ifdef _WIN32
    _setmode(_fileno(stdout), _O_BINARY);
#endif
    size_t index = 0, count = 1;
    if (!shard.empty()) {
        const size_t bar = shard.find('/');
        if (bar == std::string::npos) return 2;
        index = std::stoul(shard.substr(0, bar));
        count = std::stoul(shard.substr(bar + 1));
        if (count == 0 || index >= count) return 2;
    }
    const char *only = std::getenv("SLOWCORE_FULL_ONLY");
    std::map<std::string, std::shared_ptr<const RainTexture>> textures;
    std::map<std::string, std::vector<float>> signals;
    auto texture = [&](int rate, const char *kind, double lufs) {
        auto &t = textures[std::to_string(rate) + kind];
        if (!t) t = chromeTexture(stagesDir, rate, kind, lufs);
        return t;
    };
    const auto rows = readFullSettings(tsv);
    size_t sent = 0;
    for (size_t i = index; i < rows.size(); i += count) {
        const auto &r = rows[i];
        if (only && r.key.find(only) == std::string::npos) continue;
        const auto rainTex = r.rain > 0 ? texture(r.rate, "rain", rain::kRainLufs) : nullptr;
        const auto stormTex = r.storm > 0 ? texture(r.rate, "storm", rain::kStormLufs) : nullptr;
        auto &signal = signals[std::to_string(r.rate) + "/" + r.signal];
        if (signal.empty()) {
            WavF s;
            if (readWavFloat(signalsDir / std::to_string(r.rate) / (r.signal + ".wav"), s)) signal = std::move(s.samples);
        }
        if (signal.empty() || (r.rain > 0 && !rainTex) || (r.storm > 0 && !stormTex)) {
            std::printf("erro\tfalta o sinal ou a chuva de %s\n", r.key.c_str());
            return 1;
        }
        const auto out = renderFull(r, signal, rainTex, stormTex, nullptr, peakGuard);
        if (peaksOnly) {
            double peak = 0;
            for (const float v : out) peak = std::max(peak, std::fabs(double(v)));
            std::printf("%s\t%.4f\t%.4f\n", r.key.c_str(), truePeakDb(out, true), 20 * std::log10(peak + 1e-30));
            ++sent;
            continue;
        }
        std::printf("%s\t%d\t%zu\n", r.key.c_str(), r.rate, out.size() / 2);
        if (std::fwrite(out.data(), sizeof(float), out.size(), stdout) != out.size()) return 1;
        ++sent;
    }
    std::printf("fim\t%zu\n", sent);
    return 0;
}

int main(int argc, char **argv) {
    std::setvbuf(stdout, nullptr, _IONBF, 0);
    const std::string mode = argc >= 5 ? argv[1] : "";
    const bool withGuard = mode == "--peaks-guard" || mode == "--dump-guard";
    if (mode == "--dump" || mode == "--peaks" || withGuard)
        return dumpFull(argv[2], argv[3], argv[4], argc > 5 ? argv[5] : "", mode.rfind("--peaks", 0) == 0, withGuard);
    testEveryValueStereo();
    testEveryValueMono();
    testResetAndSmallBuffers();
    testConversions();
    testRateFormula();
    testSpeedBlocksAndLength();
    testDurationAndFrequency();
    testSpeedChangeAndReset();
    testLowPassQ();
    testBandGains();
    testFilterBlocksAndReset();
    testEngineFiltersFromStart();
    testEngineLiveChanges();
    testEngineDragging();
    testSaturationCurveAndHarmonics();
    testSaturationBlocksAndLive();
    testImpulseResponseBasics();
    testConvolverExact();
    testEngineReverbFromStart();
    testReverbRoomSwitchKeepsTail();
    testEngineReverbLive();
    testPan8dMovement();
    testEngine8dLive();
    testTapePitchAndHiss();
    testEngineTapeLive();
    testRainGainEqualsWeb();
    testLoudnessMeter();
    testRainTextureResample();
    testEngineRain();
    testLimiterBehaviour();
    testEngineLimiter();
    testPeakGuard();
    testEnginePeakGuard();
    testTruePeakMeter();
    testEngineInputGain();
    testEngineMasterGuard();
    testEngineCrossfade();
    testReverbCost();
    std::string pcm16, stages, signals, full, core, fullOut;
    for (int i = 1; i < argc; ++i) {
        const std::string a = argv[i];
        if (a == "--stages" && i + 1 < argc) stages = argv[++i];
        else if (a == "--signals" && i + 1 < argc) signals = argv[++i];
        else if (a == "--full" && i + 1 < argc) full = argv[++i];
        else if (a == "--core" && i + 1 < argc) core = argv[++i];
        else if (a == "--full-out" && i + 1 < argc) fullOut = argv[++i];
        else pcm16 = a;
    }
    if (!pcm16.empty()) {
        const int files = fs::is_directory(pcm16) ? testSignalFiles(pcm16) : 0;
        CHECK(files > 0, "nenhum WAV PCM 16 bits em %s (rode npm run signals no audio-reference)", pcm16.c_str());
        std::printf("Sinais de teste conferidos: %d arquivos\n", files);
    }
    if (!stages.empty()) {
        const int files = fs::is_directory(stages) && fs::is_directory(signals) ? testChromeStages(stages, signals) : 0;
        CHECK(files > 0, "nenhuma renderização do Chrome em %s (rode npm run reference:web -- --set stages)", stages.c_str());
        const int filterFiles = fs::is_directory(stages) && fs::is_directory(signals) ? testChromeFilters(stages, signals) : 0;
        CHECK(filterFiles > 0, "nenhuma renderização só com filtros em %s", stages.c_str());
        const int satFiles = fs::is_directory(stages) ? testChromeSaturation(stages) : 0;
        CHECK(satFiles > 0, "nenhuma renderização só com saturação em %s", stages.c_str());
        const int irFiles = fs::is_directory(stages) ? testChromeImpulseResponses(stages, signals) : 0;
        CHECK(irFiles > 0, "nenhuma resposta ao impulso do Chrome em %s", stages.c_str());
        const int reverbFiles = fs::is_directory(stages) ? testChromeReverb(stages, signals) : 0;
        CHECK(reverbFiles > 0, "nenhuma renderização do reverb do Chrome em %s", stages.c_str());
        const int panFiles = fs::is_directory(stages) ? testChromePan8d(stages) : 0;
        CHECK(panFiles > 0, "nenhuma renderização do 8D do Chrome em %s", stages.c_str());
        const int tapeFiles = fs::is_directory(stages) ? testChromeTape(stages) : 0;
        CHECK(tapeFiles > 0, "nenhuma renderização da fita do Chrome em %s", stages.c_str());
        const int meterFiles = fs::is_directory(stages) ? testChromeMeter(stages) : 0;
        CHECK(meterFiles > 0, "nenhuma renderização do medidor da chuva do Chrome em %s", stages.c_str());
        const int limiterFiles = fs::is_directory(stages) ? testChromeLimiter(stages) : 0;
        CHECK(limiterFiles > 0, "nenhuma renderização do limitador do Chrome em %s", stages.c_str());
        const int crossfadeFiles = fs::is_directory(stages) && fs::is_directory(signals) ? testChromeCrossfade(stages, signals) : 0;
        CHECK(crossfadeFiles > 0, "nenhuma renderização da passagem suave do Chrome em %s", stages.c_str());
        const int masterFiles = fs::is_directory(stages) ? testChromeMaster(stages) : 0;
        CHECK(masterFiles > 0, "nenhuma renderização da trava do volume geral do Chrome em %s", stages.c_str());
    }
    if (!full.empty()) {
        CHECK(!stages.empty() && !signals.empty() && !core.empty() && !fullOut.empty(),
              "--full precisa de --stages, --signals, --core e --full-out");
        if (!stages.empty() && !signals.empty() && !core.empty() && !fullOut.empty()) {
            fs::create_directories(fullOut);
            const int n = testChromeFull(full, core, stages, signals, fullOut);
            CHECK(n == 554 || std::getenv("SLOWCORE_FULL_ONLY"), "cadeia inteira: %d gravações comparadas (esperado 554)", n);
        }
    }
    std::printf("%d conferências, %d falhas\n", g_checks, g_failures);
    return g_failures == 0 ? 0 : 1;
}
