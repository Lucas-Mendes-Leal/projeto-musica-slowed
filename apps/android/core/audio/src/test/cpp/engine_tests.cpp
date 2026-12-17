// Testes do núcleo do motor no PC, sem Android (ADR 014).
//  - N4.1b · "sem efeito = original": em 1x e sem efeitos, sai exatamente o que entrou.
//  - N4.2a · velocidade e tom: a mesma conta do Chromium, em blocos de qualquer tamanho, com a
//    duração e a frequência certas e igual às renderizações do Chrome (--stages).
// Uso: engine_tests [pasta com WAV PCM 16 bits] [--stages <pasta stages do Chrome> --signals <pasta
//      dos sinais em float>]  (ex.: data/audio-reference/signals-pcm16,
//      data/audio-reference/web/<navegador>/stages e data/audio-reference/signals)
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <string>
#include <vector>

#include "engine.h"

namespace fs = std::filesystem;
using slowcore::Engine;
using slowcore::EngineConfig;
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
    for (size_t block : {size_t(1), size_t(7), size_t(441), size_t(8191), size_t(8192), size_t(8193), size_t(65536)}) {
        const auto out = run(in, 2, block);
        const size_t at = firstDiff(in, out);
        CHECK(at == SIZE_MAX, "estéreo, bloco %zu: amostra %zu entrou %d e saiu %d", block, at, in[at], out[at]);
    }
}

static void testEveryValueMono() {
    std::vector<int16_t> in;
    for (int n = -32768; n <= 32767; ++n) in.push_back(static_cast<int16_t>(n));
    const auto out = run(in, 1, 1000);
    bool ok = out.size() == in.size() * 2;
    size_t bad = 0;
    for (size_t i = 0; ok && i < in.size(); ++i) {
        if (out[2 * i] != in[i] || out[2 * i + 1] != in[i]) {
            ok = false;
            bad = i;
        }
    }
    CHECK(ok, "mono: quadro %zu não saiu igual nos dois lados", bad);
}

static void testResetAndSmallBuffers() {
    const auto in = everyValueStereo();
    // pular para outro ponto (reset) no meio não muda nada sem efeito
    CHECK(firstDiff(in, run(in, 2, 4096, 48000.f, 8192, true)) == SIZE_MAX, "reset no meio mudou a saída");
    // bloco interno pequeno: o motor divide sozinho
    CHECK(firstDiff(in, run(in, 2, 50000, 44100.f, 256)) == SIZE_MAX, "bloco interno de 256 mudou a saída");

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
    CHECK(firstDiff(in16, runEngineSpeed(in16, 1.f, 0.f, 441)) == SIZE_MAX, "1x pelo caminho novo mudou o som");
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
        const size_t at = firstDiff(expected, out);
        CHECK(at == SIZE_MAX, "%s: amostra %zu mudou", entry.path().string().c_str(), at);
        std::printf("  %s (%d Hz, %zu quadros): %s\n", entry.path().filename().string().c_str(), wav.rate,
                    wav.samples.size() / wav.channels, at == SIZE_MAX ? "igual" : "DIFERENTE");
    }
    return files;
}

int main(int argc, char **argv) {
    testEveryValueStereo();
    testEveryValueMono();
    testResetAndSmallBuffers();
    testConversions();
    testRateFormula();
    testSpeedBlocksAndLength();
    testDurationAndFrequency();
    testSpeedChangeAndReset();
    std::string pcm16, stages, signals;
    for (int i = 1; i < argc; ++i) {
        const std::string a = argv[i];
        if (a == "--stages" && i + 1 < argc) stages = argv[++i];
        else if (a == "--signals" && i + 1 < argc) signals = argv[++i];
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
    }
    std::printf("%d conferências, %d falhas\n", g_checks, g_failures);
    return g_failures == 0 ? 0 : 1;
}
