#include "reverb_ir.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace slowcore {
namespace reverb {

namespace {
constexpr uint32_t kRightSeedXor = 0x9e3779b9;
constexpr double kTargetPeak = 0.5;

const ReverbProfile kRoom{1.1, 3.2, 0.008, 0.35, 0.65};
const ReverbProfile kHall{2.4, 2.6, 0.022, 0.45, 0.85};
const ReverbProfile kCathedral{3.8, 2.1, 0.038, 0.55, 0.95};
const ReverbProfile kDream{3.2, 1.9, 0.03, 0.62, 1.0};

// Math.round do JavaScript para números positivos: arredonda o meio para cima.
double jsRound(double x) { return std::floor(x + 0.5); }

// createMulberry32: tudo em inteiros de 32 bits sem sinal (o Math.imul e o >>> 0 do JavaScript).
class Mulberry32 {
public:
    explicit Mulberry32(uint32_t seed) : state_(seed) {}
    double next() {
        state_ += 0x6d2b79f5u;
        uint32_t t = (state_ ^ (state_ >> 15)) * (1u | state_);
        t = (t + (t ^ (t >> 7)) * (61u | t)) ^ t;
        return static_cast<double>(t ^ (t >> 14)) / 4294967296.0;
    }

private:
    uint32_t state_;
};
// vector_math::Vsvesq do Chromium no PC (x86 com AVX, memória alinhada): blocos de 8 trilhas, depois
// um bloco de 4 (SSE) e o resto um a um; cada parte junta as trilhas em sequência e as partes se somam
// a partir de 0. Somar tudo em sequência muda a escala em ~8e-5; 8 trilhas dá a do Chrome.
float lanesSum(const float *x, size_t n, size_t lanes) {
    float acc[8] = {0, 0, 0, 0, 0, 0, 0, 0};
    for (size_t i = 0; i < n; i += lanes)
        for (size_t l = 0; l < lanes; ++l) acc[l] += x[i + l] * x[i + l];
    float sum = 0;
    for (size_t l = 0; l < lanes; ++l) sum += acc[l];
    return sum;
}

float sumOfSquares(const std::vector<float> &v) {
    const size_t n = v.size();
    const size_t avx = n >= 8 ? n / 8 * 8 : 0;
    const size_t sse = (n - avx) >= 4 ? 4 : 0;
    float sum = 0;
    if (avx > 0) sum += lanesSum(v.data(), avx, 8);
    if (sse > 0) sum += lanesSum(v.data() + avx, sse, 4);
    float scalar = 0;
    for (size_t i = avx + sse; i < n; ++i) scalar += v[i] * v[i];
    if (avx + sse < n) sum += scalar;
    return sum;
}
}  // namespace

const ReverbProfile &profile(ReverbRoom room) {
    switch (room) {
        case ReverbRoom::Room: return kRoom;
        case ReverbRoom::Cathedral: return kCathedral;
        case ReverbRoom::Dream: return kDream;
        case ReverbRoom::Hall:
        case ReverbRoom::None: break;
    }
    return kHall;
}

ReverbRoom roomFromName(const char *name) {
    if (name == nullptr) return ReverbRoom::None;
    if (std::strcmp(name, "room") == 0) return ReverbRoom::Room;
    if (std::strcmp(name, "hall") == 0) return ReverbRoom::Hall;
    if (std::strcmp(name, "cathedral") == 0) return ReverbRoom::Cathedral;
    if (std::strcmp(name, "dream") == 0) return ReverbRoom::Dream;
    return ReverbRoom::None;
}

ImpulseResponse generate(ReverbRoom room, float sampleRate, uint32_t seed) {
    ImpulseResponse ir;
    ir.sampleRate = sampleRate;
    if (room == ReverbRoom::None || !(sampleRate > 0)) return ir;
    const ReverbProfile &p = profile(room);
    const double rate = sampleRate;
    const long total = std::max(1L, static_cast<long>(jsRound(p.durationSeconds * rate)));
    const long preDelay = std::min(total - 1, std::max(0L, static_cast<long>(jsRound(p.preDelaySeconds * rate))));
    const long tail = std::max(1L, total - preDelay);
    ir.left.assign(static_cast<size_t>(total), 0.0f);
    ir.right.assign(static_cast<size_t>(total), 0.0f);

    Mulberry32 randLeft(seed), randRight(seed ^ kRightSeedXor);
    double lpLeft = 0, lpRight = 0;
    const double damping = p.damping, inputWeight = 1 - damping, width = p.stereoWidth;
    double maxAbs = 0;
    for (long i = preDelay; i < total; ++i) {
        const double progress = static_cast<double>(i - preDelay) / static_cast<double>(tail);
        const double envelope = std::pow(1 - progress, p.decay);
        const double whiteLeft = (randLeft.next() * 2 - 1) * envelope;
        const double whiteRight = (randRight.next() * 2 - 1) * envelope;
        lpLeft = lpLeft * damping + whiteLeft * inputWeight;
        lpRight = lpRight * damping + whiteRight * inputWeight;
        const double mid = 0.5 * (lpLeft + lpRight);
        const double side = 0.5 * (lpLeft - lpRight);
        const double outLeft = mid + side * width;
        const double outRight = mid - side * width;
        ir.left[static_cast<size_t>(i)] = static_cast<float>(outLeft);
        ir.right[static_cast<size_t>(i)] = static_cast<float>(outRight);
        maxAbs = std::max({maxAbs, std::fabs(outLeft), std::fabs(outRight)});
    }
    if (maxAbs > 0) {
        const double scale = kTargetPeak / maxAbs;
        for (long i = preDelay; i < total; ++i) {
            const size_t k = static_cast<size_t>(i);
            ir.left[k] = static_cast<float>(static_cast<double>(ir.left[k]) * scale);
            ir.right[k] = static_cast<float>(static_cast<double>(ir.right[k]) * scale);
        }
    }
    return ir;
}

float normalizationScale(const ImpulseResponse &ir) {
    constexpr float kGainCalibration = -58;
    constexpr float kGainCalibrationSampleRate = 44100;
    constexpr float kMinPower = 0.000125f;
    const size_t length = ir.length();
    if (length == 0) return 1.0f;
    float power = 0;
    for (const auto *channel : {&ir.left, &ir.right}) power += sumOfSquares(*channel);
    power = std::sqrt(power / static_cast<float>(2 * length));
    if (!std::isfinite(power) || power < kMinPower) power = kMinPower;
    float scale = 1 / power;
    scale *= std::pow(10.0f, kGainCalibration * 0.05f);
    if (ir.sampleRate > 0) scale *= kGainCalibrationSampleRate / ir.sampleRate;
    return scale;
}

}  // namespace reverb
}  // namespace slowcore
