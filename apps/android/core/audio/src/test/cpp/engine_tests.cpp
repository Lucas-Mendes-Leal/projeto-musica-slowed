// N4.1b · "sem efeito = original": sem nenhum efeito ligado, o motor tem que devolver exatamente
// as amostras que recebeu (ADR 014, classe "Idêntico"). Roda no PC, sem Android.
// Uso: engine_tests [pasta com WAV PCM 16 bits estéreo]  (ex.: data/audio-reference/signals-pcm16)
#include <algorithm>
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
    CHECK(engine.maxOutputFrames(1000) == 1000, "sem mudar a velocidade, a saída tem o mesmo tamanho");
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
    if (argc > 1) {
        const fs::path dir = argv[1];
        const int files = fs::is_directory(dir) ? testSignalFiles(dir) : 0;
        CHECK(files > 0, "nenhum WAV PCM 16 bits em %s (rode npm run signals no audio-reference)", argv[1]);
        std::printf("Sinais de teste conferidos: %d arquivos\n", files);
    }
    std::printf("%d conferências, %d falhas\n", g_checks, g_failures);
    return g_failures == 0 ? 0 : 1;
}
