#include "reverb.h"

#include <algorithm>
#include <cmath>
#include <cstring>

#include "signalsmith-linear/fft.h"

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
            for (size_t k = 1; k < bins; ++k) acc[k] += xs[k] * h[k];
        }
        fft.ifft(acc.data(), time.data());
        const size_t at = blockTime + start;
        for (size_t i = 0; i < 2 * block; ++i) ring[(at + i) & ringMask] += time[i];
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
    for (size_t i = 0; i < frames; ++i) {
        const float *x = history_.data() + i;
        float sum = 0.f;
        for (size_t m = 0; m < kDirectTaps; ++m) sum += direct_[m] * x[m];
        float &future = ring_[(time_ + i) & ringMask_];
        out[i] = sum + future;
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

Reverb::Reverb(float sampleRate) : sampleRate_(sampleRate) {
    highPass_ = biquad::highpass(biquad::normalize(kHighPassHz, sampleRate / 2.0), kHighPassQ);
}

void Reverb::setRoom(ReverbRoom room) {
    if (room == room_) return;
    room_ = room;
    if (room == ReverbRoom::None) return;
    const ImpulseResponse ir = reverb::generate(room, sampleRate_);
    const float scale = reverb::normalizationScale(ir);
    conv_[0].init(ir.left.data(), ir.length(), scale);
    conv_[1].init(ir.right.data(), ir.length(), scale);
    for (auto &f : hp_)
        for (auto &c : f) c.reset();
    quantumPos_ = 0;
}

void Reverb::setWet(double wet) {
    // como `computeGraphParameters`: a conta em double e o GainNode guarda em float
    const double angle = wet * 3.141592653589793 * 0.5;
    dryGain_ = wet > 0 ? static_cast<float>(std::cos(angle)) : 1.f;
    wetGain_ = wet > 0 ? static_cast<float>(std::sin(angle)) : 0.f;
}

void Reverb::process(float *stereo, size_t frames) {
    if (room_ == ReverbRoom::None || wetGain_ == 0.f) return;
    if (wet_.size() < frames * 2) {
        wet_.resize(frames * 2);
        channel_.resize(frames);
        convOut_.resize(frames);
    }
    for (size_t i = 0; i < frames * 2; ++i) wet_[i] = stereo[i] * wetGain_;
    // os dois passa-altas, com a limpeza de números minúsculos a cada 128 quadros, como o Chromium
    size_t done = 0;
    while (done < frames) {
        const size_t n = std::min(frames - done, FilterChain::kQuantum - quantumPos_);
        for (auto &f : hp_)
            for (size_t c = 0; c < 2; ++c) f[c].process(highPass_, wet_.data() + done * 2 + c, n, 2);
        done += n;
        quantumPos_ += n;
        if (quantumPos_ == FilterChain::kQuantum) {
            for (auto &f : hp_)
                for (auto &c : f) c.flushDenormals();
            quantumPos_ = 0;
        }
    }
    // seco + molhado, canal a canal (a convolução trabalha com um canal contínuo)
    for (size_t c = 0; c < 2; ++c) {
        for (size_t i = 0; i < frames; ++i) channel_[i] = wet_[i * 2 + c];
        conv_[c].process(channel_.data(), convOut_.data(), frames);
        for (size_t i = 0; i < frames; ++i) stereo[i * 2 + c] = stereo[i * 2 + c] * dryGain_ + convOut_[i];
    }
}

void Reverb::reset() {
    conv_[0].reset();
    conv_[1].reset();
    for (auto &f : hp_)
        for (auto &c : f) c.reset();
    quantumPos_ = 0;
}

}  // namespace slowcore
