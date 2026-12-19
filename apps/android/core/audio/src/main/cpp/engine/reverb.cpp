#include "reverb.h"

#include <algorithm>
#include <cmath>
#include <cstring>

#include "signalsmith-linear/fft.h"
#include "simd.h"

namespace slowcore {

namespace {
constexpr size_t kChunk = Convolver::kDirectTaps;  // os blocos começam em múltiplos de 128

struct StagePlan {
    size_t block, start, end;
};

size_t nextPow2(size_t n) {
    size_t p = 1;
    while (p < n) p <<= 1;
    return p;
}

// acc += x · h, de `from` até `n` (N4.9): 4 por vez. Um a um, o `std::complex` fazia desta conta a mais cara
// do motor. As mesmas multiplicações e somas, na mesma ordem: o resultado é igual bit a bit. (Duas partes
// por volta ficou mais lento nos núcleos pequenos: trechos de memória demais ao mesmo tempo.)
void addProducts(std::complex<float> *acc, const std::complex<float> *x, const std::complex<float> *h, size_t from, size_t n) {
    float *a = reinterpret_cast<float *>(acc);
    const float *xf = reinterpret_cast<const float *>(x), *hf = reinterpret_cast<const float *>(h);
    size_t k = from;
    for (; k + 4 <= n; k += 4) {
        simd::Four ar, ai, xr, xi, hr, hi;
        simd::loadPairs(a + 2 * k, ar, ai);
        simd::loadPairs(xf + 2 * k, xr, xi);
        simd::loadPairs(hf + 2 * k, hr, hi);
        ar = simd::add(ar, simd::sub(simd::mul(xr, hr), simd::mul(xi, hi)));
        ai = simd::add(ai, simd::add(simd::mul(xr, hi), simd::mul(xi, hr)));
        simd::storePairs(a + 2 * k, ar, ai);
    }
    for (; k < n; ++k) {
        const float xr = xf[2 * k], xi = xf[2 * k + 1], hr = hf[2 * k], hi = hf[2 * k + 1];
        a[2 * k] += xr * hr - xi * hi;
        a[2 * k + 1] += xr * hi + xi * hr;
    }
}

// `Vectors` × 4 amostras de saída do começo da resposta, cada uma somando as 128 parcelas na mesma ordem de
// sempre. Várias ao mesmo tempo: num núcleo pequeno, cada soma espera a anterior da mesma amostra.
template <size_t Vectors>
void directBlock(const float *taps, const float *x, float *out) {
    simd::Four sum[Vectors];
    for (auto &v : sum) v = simd::zeros();
    for (size_t m = 0; m < Convolver::kDirectTaps; ++m) {
        const simd::Four t = simd::splat(taps[m]);
        for (size_t v = 0; v < Vectors; ++v) sum[v] = simd::add(sum[v], simd::mul(t, simd::load(x + m + 4 * v)));
    }
    for (size_t v = 0; v < Vectors; ++v) simd::store(out + 4 * v, sum[v]);
}
}  // namespace

// Um trecho da resposta [start, end) em partes de `block` amostras (convolução particionada uniforme,
// soma-com-sobreposição). A parte p multiplica o espectro do bloco de entrada de p blocos atrás.
struct Convolver::Stage {
    using Complex = std::complex<float>;
    size_t block = 0, start = 0, parts = 0, bins = 0;
    signalsmith::linear::RealFFT<float> fft;
    std::vector<Complex> spectra;   // parts × bins: a resposta (com escala/N)
    std::vector<Complex> history;   // parts × bins: os espectros dos últimos blocos de entrada
    std::vector<Complex> acc;
    std::vector<float> input, time;
    size_t filled = 0, newest = 0;

    void init(const float *ir, size_t from, size_t to, size_t blockSize, float gain) {
        block = blockSize;
        start = from;
        parts = (to - from + block - 1) / block;
        bins = block;  // FFT real de 2·block: block valores complexos (o 0 leva a frequência 0 e a de Nyquist)
        fft.resize(2 * block);
        spectra.assign(parts * bins, Complex(0, 0));
        history.assign(parts * bins, Complex(0, 0));
        acc.assign(bins, Complex(0, 0));
        input.assign(block, 0.f);
        time.assign(2 * block, 0.f);
        for (size_t p = 0; p < parts; ++p) {
            std::fill(time.begin(), time.end(), 0.f);
            for (size_t i = 0; i < block && from + p * block + i < to; ++i) time[i] = ir[from + p * block + i] * gain;
            fft.fft(time.data(), &spectra[p * bins]);
        }
        reset();
    }

    void reset() {
        std::fill(history.begin(), history.end(), Complex(0, 0));
        std::fill(input.begin(), input.end(), 0.f);
        filled = 0;
        newest = 0;
    }

    // Um bloco de entrada completo, que começou em `blockTime`: soma o resultado no anel de saída.
    void run(size_t blockTime, float *ring, size_t ringMask) {
        newest = (newest + parts - 1) % parts;
        std::fill(time.begin(), time.end(), 0.f);
        std::memcpy(time.data(), input.data(), block * sizeof(float));
        Complex *x = &history[newest * bins];
        fft.fft(time.data(), x);
        std::fill(acc.begin(), acc.end(), Complex(0, 0));
        for (size_t p = 0; p < parts; ++p) {
            const Complex *xs = &history[((newest + p) % parts) * bins];
            const Complex *h = &spectra[p * bins];
            // valor 0: frequência 0 na parte real e Nyquist na imaginária, multiplicadas em separado
            acc[0] += Complex(xs[0].real() * h[0].real(), xs[0].imag() * h[0].imag());
            addProducts(acc.data(), xs, h, 1, bins);
        }
        fft.ifft(acc.data(), time.data());
        // o anel dá a volta no máximo uma vez: dois trechos seguidos
        const size_t at = (blockTime + start) & ringMask;
        const size_t first = std::min(2 * block, ringMask + 1 - at);
        for (size_t i = 0; i < first; ++i) ring[at + i] += time[i];
        for (size_t i = first; i < 2 * block; ++i) ring[i - first] += time[i];
        filled = 0;
    }
};

Convolver::Convolver() = default;
Convolver::~Convolver() = default;

void Convolver::init(const float *ir, size_t length, float scale) {
    length_ = length;
    direct_.assign(kDirectTaps, 0.f);
    for (size_t m = 0; m < kDirectTaps && m < length; ++m) direct_[kDirectTaps - 1 - m] = ir[m] * scale;
    history_.assign(2 * kChunk, 0.f);
    stages_.clear();
    // Cada bloco começa pelo menos um bloco depois do início da resposta: nunca atrasa o som.
    const StagePlan plan[] = {{128, 128, 2048}, {1024, 2048, 16384}, {8192, 16384, static_cast<size_t>(-1)}};
    size_t ringNeed = 2 * kChunk;
    for (const auto &s : plan) {
        if (s.start >= length) break;
        auto stage = std::make_unique<Stage>();
        // a IFFT da Signalsmith não divide por N: a divisão vai junto na resposta
        stage->init(ir, s.start, std::min(s.end, length), s.block, scale / static_cast<float>(2 * s.block));
        ringNeed = std::max(ringNeed, s.start + 2 * s.block + kChunk);
        stages_.push_back(std::move(stage));
    }
    ring_.assign(nextPow2(ringNeed), 0.f);
    ringMask_ = ring_.size() - 1;
    reset();
}

void Convolver::reset() {
    std::fill(history_.begin(), history_.end(), 0.f);
    std::fill(ring_.begin(), ring_.end(), 0.f);
    for (auto &s : stages_) s->reset();
    time_ = 0;
}

void Convolver::process(const float *in, float *out, size_t frames) {
    while (frames > 0) {
        // pedaços que não passam de um múltiplo de 128: os blocos fecham sempre no fim de um pedaço
        const size_t n = std::min(frames, kChunk - (time_ % kChunk));
        processChunk(in, out, n);
        in += n;
        out += n;
        frames -= n;
    }
}

void Convolver::processChunk(const float *in, float *out, size_t frames) {
    // começo da resposta direto: history_[0..126] = as 127 amostras anteriores
    std::memcpy(history_.data() + kDirectTaps - 1, in, frames * sizeof(float));
    size_t done = 0;
    for (; done + 16 <= frames; done += 16) directBlock<4>(direct_.data(), history_.data() + done, out + done);
    for (; done + 4 <= frames; done += 4) directBlock<1>(direct_.data(), history_.data() + done, out + done);
    for (; done < frames; ++done) {
        const float *x = history_.data() + done;
        float sum = 0.f;
        for (size_t m = 0; m < kDirectTaps; ++m) sum += direct_[m] * x[m];
        out[done] = sum;
    }
    for (size_t i = 0; i < frames; ++i) {
        float &future = ring_[(time_ + i) & ringMask_];
        out[i] += future;
        future = 0.f;
    }
    std::memmove(history_.data(), history_.data() + frames, (kDirectTaps - 1) * sizeof(float));
    for (auto &s : stages_) {
        std::memcpy(s->input.data() + s->filled, in, frames * sizeof(float));
        s->filled += frames;
        if (s->filled == s->block) s->run(time_ + frames - s->block, ring_.data(), ringMask_);
    }
    time_ += frames;
}

// ---------------- Reverb ----------------

namespace {
constexpr double kSnap = 1e-5;
// depois de tanto silêncio na entrada, a convolução já soltou tudo (resposta + o maior bloco, 2 vezes)
size_t quietAfter(size_t irLength) { return irLength + 2 * 8192 + 2 * kChunk; }

double glide(double current, double target, double step) {
    const double next = current + (target - current) * step;
    return std::fabs(next - target) < kSnap ? target : next;
}
}  // namespace

struct Reverb::Room {
    Convolver conv[2];
    size_t silent = 0;  // quadros seguidos de entrada zero
    size_t quiet = 0;   // a partir de quantos quadros de silêncio a cauda acabou
    bool ringing() const { return silent < quiet; }
};

Reverb::Reverb(float sampleRate, size_t maxBlockFrames)
    : sampleRate_(sampleRate), maxBlock_(std::max<size_t>(1, maxBlockFrames)) {
    highPass_ = biquad::highpass(biquad::normalize(kHighPassHz, sampleRate / 2.0), kHighPassQ);
    step_ = 1.0 - std::exp(-1.0 / (kSmoothSeconds * sampleRate));
    wetBuf_.assign(maxBlock_ * 2, 0.f);
    channel_.assign(maxBlock_, 0.f);
    convOut_.assign(maxBlock_, 0.f);
    zeros_.assign(maxBlock_, 0.f);
}

Reverb::~Reverb() = default;

Reverb::Room *Reverb::roomFor(ReverbRoom room) const {
    const int i = static_cast<int>(room) - 1;
    return i >= 0 && i < 4 ? rooms_[i].get() : nullptr;
}

void Reverb::setRoom(ReverbRoom room) {
    room_ = room;
    const int i = static_cast<int>(room) - 1;
    if (i < 0 || i >= 4 || rooms_[i]) return;
    auto r = std::make_unique<Room>();
    const ImpulseResponse ir = reverb::generate(room, sampleRate_);
    const float scale = reverb::normalizationScale(ir);
    r->conv[0].init(ir.left.data(), ir.length(), scale);
    r->conv[1].init(ir.right.data(), ir.length(), scale);
    r->quiet = quietAfter(ir.length());
    r->silent = r->quiet;  // nova: nada tocando
    rooms_[i] = std::move(r);
}

void Reverb::setWet(double wet) {
    // como `computeGraphParameters`: a conta em double; o GainNode guarda em float (na hora de usar)
    const double angle = wet * 3.141592653589793 * 0.5;
    dryTarget_ = wet > 0 ? std::cos(angle) : 1.0;
    wetTarget_ = wet > 0 ? std::sin(angle) : 0.0;
}

void Reverb::snap() {
    dry_ = dryTarget_;
    wet_ = wetTarget_;
}

bool Reverb::idle() const {
    if (dry_ != 1.0 || dryTarget_ != 1.0 || wet_ != 0.0 || wetTarget_ != 0.0) return false;
    for (const auto &r : rooms_)
        if (r && r->ringing()) return false;
    return true;
}

void Reverb::process(float *stereo, size_t frames) {
    if (frames > maxBlock_) {
        for (size_t at = 0; at < frames; at += maxBlock_) process(stereo + at * 2, std::min(maxBlock_, frames - at));
        return;
    }
    if (idle()) return;
    Room *active = roomFor(room_);
    // ganhos: parados, o valor exato do motor web; deslizando, amostra a amostra
    bool anyWet = false;
    if (dry_ == dryTarget_ && wet_ == wetTarget_) {
        const float d = static_cast<float>(dry_), w = static_cast<float>(wet_);
        anyWet = w != 0.f;
        for (size_t i = 0; i < frames * 2; ++i) {
            wetBuf_[i] = stereo[i] * w;
            stereo[i] = stereo[i] * d;
        }
    } else {
        for (size_t i = 0; i < frames; ++i) {
            dry_ = glide(dry_, dryTarget_, step_);
            wet_ = glide(wet_, wetTarget_, step_);
            const float d = static_cast<float>(dry_), w = static_cast<float>(wet_);
            anyWet = anyWet || w != 0.f;
            for (size_t c = 0; c < 2; ++c) {
                wetBuf_[i * 2 + c] = stereo[i * 2 + c] * w;
                stereo[i * 2 + c] = stereo[i * 2 + c] * d;
            }
        }
    }
    if (active == nullptr) anyWet = false;  // sem sala: o molhado não tem para onde ir
    if (anyWet) {
        // os dois passa-altas, com a limpeza de números minúsculos a cada 128 quadros, como o Chromium
        size_t done = 0;
        while (done < frames) {
            const size_t n = std::min(frames - done, FilterChain::kQuantum - quantumPos_);
            for (auto &f : hp_)
                for (size_t c = 0; c < 2; ++c) f[c].process(highPass_, wetBuf_.data() + done * 2 + c, n, 2);
            done += n;
            quantumPos_ += n;
            if (quantumPos_ == FilterChain::kQuantum) {
                for (auto &f : hp_)
                    for (auto &c : f) c.flushDenormals();
                quantumPos_ = 0;
            }
        }
    }
    for (auto &rp : rooms_) {
        Room *r = rp.get();
        if (r == nullptr) continue;
        const bool feeds = anyWet && r == active;
        if (!feeds && !r->ringing()) continue;
        r->silent = feeds ? 0 : r->silent + frames;
        for (size_t c = 0; c < 2; ++c) {
            const float *in = zeros_.data();
            if (feeds) {
                for (size_t i = 0; i < frames; ++i) channel_[i] = wetBuf_[i * 2 + c];
                in = channel_.data();
            }
            r->conv[c].process(in, convOut_.data(), frames);
            for (size_t i = 0; i < frames; ++i) stereo[i * 2 + c] += convOut_[i];
        }
    }
}

void Reverb::reset() {
    for (auto &r : rooms_) {
        if (!r) continue;
        r->conv[0].reset();
        r->conv[1].reset();
        r->silent = r->quiet;
    }
    for (auto &f : hp_)
        for (auto &c : f) c.reset();
    quantumPos_ = 0;
}

}  // namespace slowcore
