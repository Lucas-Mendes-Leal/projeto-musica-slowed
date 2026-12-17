// Bancada da N0.3. Ver bench_chain.h. Código próprio (MIT do projeto); FFT da Signalsmith (MIT).
#include "bench_chain.h"
#include "signalsmith-linear/fft.h"
#include <cmath>
#include <algorithm>

namespace bench {

namespace {
constexpr double kPi = 3.14159265358979323846;

struct Rng {
    uint32_t s = 0x534c4f57u;
    float next() { s ^= s << 13; s ^= s >> 17; s ^= s << 5; return (s / 4294967296.0f) * 2.f - 1.f; }
};

// Biquad com coeficientes em double e estado em double (como o Chromium), saída em float.
struct Biquad {
    double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    double x1[2] = {0, 0}, x2[2] = {0, 0}, y1[2] = {0, 0}, y2[2] = {0, 0};
    void set(double b0_, double b1_, double b2_, double a0, double a1_, double a2_) {
        b0 = b0_ / a0; b1 = b1_ / a0; b2 = b2_ / a0; a1 = a1_ / a0; a2 = a2_ / a0;
    }
    // Fórmulas do Audio EQ Cookbook
    void lowpass(double fs, double f, double q) {
        double w = 2 * kPi * f / fs, c = std::cos(w), al = std::sin(w) / (2 * q);
        set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al);
    }
    void highpass(double fs, double f, double q) {
        double w = 2 * kPi * f / fs, c = std::cos(w), al = std::sin(w) / (2 * q);
        set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al);
    }
    void bandpass(double fs, double f, double q) {
        double w = 2 * kPi * f / fs, c = std::cos(w), al = std::sin(w) / (2 * q);
        set(al, 0, -al, 1 + al, -2 * c, 1 - al);
    }
    void peaking(double fs, double f, double q, double db) {
        double A = std::pow(10, db / 40), w = 2 * kPi * f / fs, c = std::cos(w), al = std::sin(w) / (2 * q);
        set(1 + al * A, -2 * c, 1 - al * A, 1 + al / A, -2 * c, 1 - al / A);
    }
    void shelf(double fs, double f, double db, bool high) {
        double A = std::pow(10, db / 40), w = 2 * kPi * f / fs, c = std::cos(w), s = std::sin(w);
        double al = s / 2 * std::sqrt(2.0), k = 2 * std::sqrt(A) * al;
        if (!high) set(A * ((A + 1) - (A - 1) * c + k), 2 * A * ((A - 1) - (A + 1) * c), A * ((A + 1) - (A - 1) * c - k),
                       (A + 1) + (A - 1) * c + k, -2 * ((A - 1) + (A + 1) * c), (A + 1) + (A - 1) * c - k);
        else set(A * ((A + 1) + (A - 1) * c + k), -2 * A * ((A - 1) + (A + 1) * c), A * ((A + 1) + (A - 1) * c - k),
                 (A + 1) - (A - 1) * c + k, 2 * ((A - 1) - (A + 1) * c), (A + 1) - (A - 1) * c - k);
    }
    inline float run(int ch, float xin) {
        double x = xin;
        double y = b0 * x + b1 * x1[ch] + b2 * x2[ch] - a1 * y1[ch] - a2 * y2[ch];
        x2[ch] = x1[ch]; x1[ch] = x; y2[ch] = y1[ch]; y1[ch] = y;
        return (float)y;
    }
};

// FFT ingênua (radix-2 iterativa, complexa) — o mesmo algoritmo da versão Kotlin, para comparar linguagens.
struct NaiveFft {
    size_t n = 0; std::vector<double> cosT, sinT; std::vector<size_t> rev;
    void resize(size_t size) {
        n = size; cosT.resize(n / 2); sinT.resize(n / 2); rev.resize(n);
        for (size_t i = 0; i < n / 2; ++i) { cosT[i] = std::cos(2 * kPi * i / n); sinT[i] = -std::sin(2 * kPi * i / n); }
        size_t bits = 0; while ((size_t(1) << bits) < n) ++bits;
        for (size_t i = 0; i < n; ++i) { size_t r = 0; for (size_t b = 0; b < bits; ++b) if (i & (size_t(1) << b)) r |= size_t(1) << (bits - 1 - b); rev[i] = r; }
    }
    void run(float *re, float *im, bool inverse) {
        for (size_t i = 0; i < n; ++i) if (rev[i] > i) { std::swap(re[i], re[rev[i]]); std::swap(im[i], im[rev[i]]); }
        for (size_t len = 2; len <= n; len <<= 1) {
            size_t step = n / len;
            for (size_t i = 0; i < n; i += len) {
                for (size_t j = 0; j < len / 2; ++j) {
                    float wr = (float)cosT[j * step], wi = (float)(inverse ? -sinT[j * step] : sinT[j * step]);
                    size_t a = i + j, b = a + len / 2;
                    float tr = re[b] * wr - im[b] * wi, ti = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - tr; im[b] = im[a] - ti; re[a] += tr; im[a] += ti;
                }
            }
        }
    }
};

// Convolução particionada uniforme (overlap-save), um canal, sem cruzamento (como o Chromium com IR estéreo).
struct Convolver {
    size_t B = 512, N = 1024, P = 0, bins = 0, pos = 0, head = 0;
    FftKind kind;
    signalsmith::linear::RealFFT<float> fft;
    NaiveFft naive;
    std::vector<std::complex<float>> irSpec, fdl, acc, tmp;
    std::vector<float> inBuf, timeBuf, outBuf, re, im;
    void init(const std::vector<float> &ir, size_t block, FftKind k) {
        kind = k; B = block; N = 2 * B; P = (ir.size() + B - 1) / B;
        bins = (k == FftKind::Signalsmith) ? N / 2 : N;
        fft.resize(N); naive.resize(N);
        irSpec.assign(P * bins, {0, 0}); fdl.assign(P * bins, {0, 0}); acc.assign(bins, {0, 0}); tmp.assign(bins, {0, 0});
        inBuf.assign(N, 0.f); timeBuf.assign(N, 0.f); outBuf.assign(B, 0.f); re.assign(N, 0.f); im.assign(N, 0.f);
        for (size_t p = 0; p < P; ++p) {
            std::fill(timeBuf.begin(), timeBuf.end(), 0.f);
            for (size_t i = 0; i < B && p * B + i < ir.size(); ++i) timeBuf[i] = ir[p * B + i];
            forward(timeBuf.data(), &irSpec[p * bins]);
        }
        pos = 0; head = 0;
    }
    void forward(const float *t, std::complex<float> *out) {
        if (kind == FftKind::Signalsmith) { fft.fft(t, out); return; }
        for (size_t i = 0; i < N; ++i) { re[i] = t[i]; im[i] = 0.f; }
        naive.run(re.data(), im.data(), false);
        for (size_t i = 0; i < N; ++i) out[i] = {re[i], im[i]};
    }
    void inverse(const std::complex<float> *in, float *t) {
        if (kind == FftKind::Signalsmith) { fft.ifft(in, t); for (size_t i = 0; i < N; ++i) t[i] *= 1.f / N; return; }
        for (size_t i = 0; i < N; ++i) { re[i] = in[i].real(); im[i] = in[i].imag(); }
        naive.run(re.data(), im.data(), true);
        for (size_t i = 0; i < N; ++i) t[i] = re[i] / N;
    }
    // Processa uma amostra; a saída tem B amostras de atraso (aceitável na bancada).
    inline float run(float x) {
        inBuf[B + pos] = x;
        float y = outBuf[pos];
        if (++pos == B) { block(); pos = 0; }
        return y;
    }
    void block() {
        head = (head + P - 1) % P;
        forward(inBuf.data(), &fdl[head * bins]);
        std::fill(acc.begin(), acc.end(), std::complex<float>(0, 0));
        for (size_t p = 0; p < P; ++p) {
            const std::complex<float> *x = &fdl[((head + p) % P) * bins];
            const std::complex<float> *h = &irSpec[p * bins];
            if (kind == FftKind::Signalsmith) {
                // bin 0 guarda DC (real) e Nyquist (imag) juntos
                acc[0] += std::complex<float>(x[0].real() * h[0].real(), x[0].imag() * h[0].imag());
                for (size_t k = 1; k < bins; ++k) acc[k] += x[k] * h[k];
            } else {
                for (size_t k = 0; k < bins; ++k) acc[k] += x[k] * h[k];
            }
        }
        inverse(acc.data(), timeBuf.data());
        for (size_t i = 0; i < B; ++i) outBuf[i] = timeBuf[B + i];
        std::copy(inBuf.begin() + B, inBuf.end(), inBuf.begin());
    }
};

// FIR meia-banda simples para a saturação 2x (o Chromium usa filtros próprios; aqui só o custo importa)
struct HalfBand {
    std::vector<float> h, z[2]; size_t idx[2] = {0, 0};
    void init(int taps) {
        h.resize(taps);
        for (int i = 0; i < taps; ++i) {
            double m = i - (taps - 1) / 2.0;
            double s = (m == 0) ? 0.5 : std::sin(kPi * m / 2) / (kPi * m);
            double w = 0.42 - 0.5 * std::cos(2 * kPi * i / (taps - 1)) + 0.08 * std::cos(4 * kPi * i / (taps - 1));
            h[i] = (float)(s * w);
        }
        for (auto &zz : z) zz.assign(taps * 2, 0.f);
    }
    inline float run(int ch, float x) {
        size_t n = h.size(); auto &zz = z[ch];
        idx[ch] = (idx[ch] + n - 1) % n; zz[idx[ch]] = x; zz[idx[ch] + n] = x;
        const float *p = &zz[idx[ch]]; float acc = 0;
        for (size_t i = 0; i < n; ++i) acc += p[i] * h[i];
        return acc;
    }
};
} // namespace

struct Chain::Impl {
    ChainConfig cfg;
    Biquad hp, ls, pk, hs, lp, revHp1, revHp2, hissBp, rainLp;
    HalfBand up, down;
    std::vector<float> curve;
    Convolver conv[2];
    float wet = 0.35f;
    double lfoPhase = 0, wowPhase = 0, flutterPhase = 0;
    std::vector<float> delay[2]; size_t dPos = 0;
    Rng rng;
    // compressor estilo Chromium (atraso de 6 ms, detector de pico ligado nos 2 canais)
    std::vector<float> look[2]; size_t lPos = 0, lLen = 0;
    float env = 0.f, compGain = 1.f;
    // limitador final de pico (-1 dBFS)
    float limGain = 1.f;

    explicit Impl(const ChainConfig &c) : cfg(c) {
        double fs = c.sampleRate;
        hp.highpass(fs, 40, 0.707); ls.shelf(fs, 150, 4, false); pk.peaking(fs, 1000, 0.8, -2);
        hs.shelf(fs, 6000, -3, true); lp.lowpass(fs, 9000, 0.707);
        revHp1.highpass(fs, 200, 0.707); revHp2.highpass(fs, 200, 0.707);
        hissBp.bandpass(fs, 5000, 0.7); rainLp.lowpass(fs, 3000, 0.707);
        up.init(48); down.init(48);
        curve.resize(4096);
        for (size_t i = 0; i < curve.size(); ++i) { double x = 2.0 * i / (curve.size() - 1) - 1; curve[i] = (float)std::tanh(1.8 * x) / std::tanh(1.8); }
        if (c.reverb) {
            size_t len = (size_t)(c.irSeconds * c.sampleRate);
            for (int ch = 0; ch < 2; ++ch) {
                std::vector<float> ir(len);
                Rng r; r.s ^= 0x9e3779b9u * (ch + 1);
                double decay = 6.9 / (c.irSeconds * c.sampleRate);
                for (size_t i = 0; i < len; ++i) ir[i] = r.next() * (float)std::exp(-decay * i) * 0.02f;
                conv[ch].init(ir, (size_t)c.partition, c.fft);
            }
        }
        for (auto &d : delay) d.assign(4096, 0.f);
        lLen = (size_t)(0.006 * fs);
        for (auto &l : look) l.assign(lLen, 0.f);
    }

    inline float shape(float x) {
        float p = (x + 1.f) * 0.5f * (curve.size() - 1);
        if (p <= 0) return curve.front();
        if (p >= curve.size() - 1) return curve.back();
        size_t i = (size_t)p; float f = p - i;
        return curve[i] + (curve[i + 1] - curve[i]) * f;
    }

    void effects(float &l, float &r) {
        const float fs = cfg.sampleRate;
        float s[2] = {l, r};
        for (int ch = 0; ch < 2; ++ch) {
            float x = s[ch];
            x = hp.run(ch, x); x = ls.run(ch, x); x = pk.run(ch, x); x = hs.run(ch, x); x = lp.run(ch, x);
            // saturação com sobreamostragem 2x
            float a = shape(up.run(ch, x * 2.f)), b = shape(up.run(ch, 0.f));
            down.run(ch, a); x = down.run(ch, b) * 0.5f;
            if (cfg.reverb) {
                float w = conv[ch].run(revHp2.run(ch, revHp1.run(ch, x)));
                x = x * (1.f - wet) + w * wet * 4.f;
            }
            s[ch] = x;
        }
        // 8D: painel de potência igual movido por LFO
        float pan = (float)std::sin(lfoPhase); lfoPhase += 2 * kPi * 0.14 / fs;
        double ang = (pan + 1) * 0.25 * kPi;
        float gl = (float)std::cos(ang), gr = (float)std::sin(ang);
        float m = (s[0] + s[1]) * 0.5f; s[0] = s[0] * 0.5f + m * gl * 0.5f; s[1] = s[1] * 0.5f + m * gr * 0.5f;
        if (cfg.textures) {
            // wow/flutter: atraso modulado com interpolação linear
            double d = 0.003 * fs + 0.0015 * fs * std::sin(wowPhase) + 0.0002 * fs * std::sin(flutterPhase);
            wowPhase += 2 * kPi * 0.6 / fs; flutterPhase += 2 * kPi * 7.0 / fs;
            for (int ch = 0; ch < 2; ++ch) {
                delay[ch][dPos] = s[ch];
                double rp = (double)dPos - d; while (rp < 0) rp += delay[ch].size();
                size_t i0 = (size_t)rp; float f = (float)(rp - i0); size_t i1 = (i0 + 1) % delay[ch].size();
                s[ch] = delay[ch][i0] + (delay[ch][i1] - delay[ch][i0]) * f;
            }
            dPos = (dPos + 1) % delay[0].size();
            // chiado de fita e chuva
            float hiss = hissBp.run(0, rng.next()) * 0.01f;
            float rain = rainLp.run(0, rng.next()) * 0.02f + ((rng.next() > 0.9995f) ? rng.next() * 0.1f : 0.f);
            s[0] += hiss + rain; s[1] += hiss + rainLp.run(1, rng.next()) * 0.02f;
        }
        // compressor: limiar -1.5 dB, joelho 3, razão 18, ataque 3 ms, release 250 ms
        float in0 = s[0], in1 = s[1];
        float peakNow = std::max(std::fabs(in0), std::fabs(in1));
        float db = 20.f * std::log10(std::max(peakNow, 1e-9f));
        float over = db + 1.5f;
        float red = 0.f;
        if (over > 1.5f) red = over * (1.f - 1.f / 18.f);
        else if (over > -1.5f) red = (over + 1.5f) * (over + 1.5f) / 6.f * (1.f - 1.f / 18.f);
        float target = std::pow(10.f, -red / 20.f) * 1.047f;
        float coef = (target < compGain) ? 0.0069f : 0.0000833f;
        compGain += (target - compGain) * coef;
        float o0 = look[0][lPos] * compGain, o1 = look[1][lPos] * compGain;
        look[0][lPos] = in0; look[1][lPos] = in1; lPos = (lPos + 1) % lLen;
        // limitador final de pico a -1 dBFS
        float lim = 0.891f, a0 = std::max(std::fabs(o0), std::fabs(o1));
        float need = (a0 * limGain > lim) ? lim / a0 : 1.f;
        limGain = std::min(need, limGain + (1.f - limGain) * 0.0005f);
        l = o0 * limGain; r = o1 * limGain;
    }
};

Chain::Chain(const ChainConfig &cfg) : impl_(new Impl(cfg)) {}
Chain::~Chain() = default;

size_t Chain::process(const float *src, size_t srcFrames, double &readPos, float *out, size_t outFrames) {
    const double rate = impl_->cfg.rate;
    size_t start = (size_t)readPos;
    for (size_t i = 0; i < outFrames; ++i) {
        size_t i0 = (size_t)readPos; float f = (float)(readPos - i0);
        float l = 0, r = 0;
        if (i0 + 1 < srcFrames) {
            l = src[2 * i0] + (src[2 * i0 + 2] - src[2 * i0]) * f;
            r = src[2 * i0 + 1] + (src[2 * i0 + 3] - src[2 * i0 + 1]) * f;
        }
        readPos += rate;
        impl_->effects(l, r);
        out[2 * i] = l; out[2 * i + 1] = r;
        peak_ = std::max(peak_, std::max(std::fabs(l), std::fabs(r)));
    }
    return (size_t)readPos - start;
}

void Chain::setRate(float rate) { impl_->cfg.rate = rate; }

void Chain::processEffects(float *io, size_t frames) {
    for (size_t i = 0; i < frames; ++i) {
        impl_->effects(io[2 * i], io[2 * i + 1]);
        peak_ = std::max(peak_, std::max(std::fabs(io[2 * i]), std::fabs(io[2 * i + 1])));
    }
}

uint64_t enableFlushToZero(bool on) {
#if defined(__aarch64__)
    uint64_t fpcr; asm volatile("mrs %0, fpcr" : "=r"(fpcr));
    uint64_t next = on ? (fpcr | (uint64_t(1) << 24)) : (fpcr & ~(uint64_t(1) << 24));
    asm volatile("msr fpcr, %0" : : "r"(next));
    return fpcr;
#else
    (void)on; return 0;
#endif
}

} // namespace bench
