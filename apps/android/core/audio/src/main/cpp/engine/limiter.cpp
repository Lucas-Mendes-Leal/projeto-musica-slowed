// SlowCore Nativo · limitador (N4.7a). Ver limiter.h (inclusive a licença do Chromium).
#include "limiter.h"

#include <algorithm>
#include <cfloat>
#include <cmath>

namespace slowcore {

namespace {

constexpr float kPiOverTwoFloat = 1.57079632679489661923f;
constexpr float kPreDelaySeconds = 0.006f;
constexpr float kSatReleaseTime = 0.0025f;

// Zonas de soltura 0 → 1 e o polinômio que passa por elas (os números do Chromium)
constexpr float kReleaseZone1 = 0.09f;
constexpr float kReleaseZone2 = 0.16f;
constexpr float kReleaseZone3 = 0.42f;
constexpr float kReleaseZone4 = 0.98f;
constexpr float kABase = 0.9999999999999998f * kReleaseZone1 + 1.8432219684323923e-16f * kReleaseZone2 -
                         1.9373394351676423e-16f * kReleaseZone3 + 8.824516011816245e-18f * kReleaseZone4;
constexpr float kBBase = -1.5788320352845888f * kReleaseZone1 + 2.3305837032074286f * kReleaseZone2 -
                         0.9141194204840429f * kReleaseZone3 + 0.1623677525612032f * kReleaseZone4;
constexpr float kCBase = 0.5334142869106424f * kReleaseZone1 - 1.272736789213631f * kReleaseZone2 +
                         0.9258856042207512f * kReleaseZone3 - 0.18656310191776226f * kReleaseZone4;
constexpr float kDBase = 0.08783463138207234f * kReleaseZone1 - 0.1694162967925622f * kReleaseZone2 +
                         0.08588057951595272f * kReleaseZone3 - 0.00429891410546283f * kReleaseZone4;
constexpr float kEBase = -0.042416883008123074f * kReleaseZone1 + 0.1115693827987602f * kReleaseZone2 -
                         0.09764676325265872f * kReleaseZone3 + 0.028494263462021576f * kReleaseZone4;

// audio_utilities do Chromium (funções float da biblioteca C)
float decibelsToLinear(float db) { return powf(10.0f, 0.05f * db); }
float linearToDecibels(float linear) { return 20.0f * log10f(linear); }
// fdlibm::powf e fdlibm::asinf do Chromium: a conta em double arredondada para float
float fdPowf(float x, float y) { return static_cast<float>(std::pow(static_cast<double>(x), static_cast<double>(y))); }
float fdAsinf(double x) { return static_cast<float>(std::asin(x)); }
float ensureFinite(float x, float fallback) { return std::isfinite(x) ? x : fallback; }
float flushDenormal(float x) { return std::fabs(x) < FLT_MIN ? 0.0f : x; }

}  // namespace

Compressor::Compressor(float sampleRate, Settings settings) : sampleRate_(sampleRate), s_(settings) {
    // UpdateStaticCurveParameters
    linearThreshold_ = decibelsToLinear(s_.thresholdDb);
    slope_ = 1 / s_.ratio;
    k_ = kAtSlope(1 / s_.ratio);
    dbKneeThreshold_ = s_.thresholdDb + s_.kneeDb;
    kneeThreshold_ = decibelsToLinear(dbKneeThreshold_);
    dbYKneeThreshold_ = linearToDecibels(kneeCurve(kneeThreshold_, k_));
    postGain_ = fdPowf(1 / saturate(1, k_), 0.6f);
    attackFrames_ = std::max(0.001f, s_.attackSeconds) * sampleRate_;
    const float releaseFrames = sampleRate_ * s_.releaseSeconds;
    a_ = releaseFrames * kABase;
    b_ = releaseFrames * kBBase;
    c_ = releaseFrames * kCBase;
    d_ = releaseFrames * kDBase;
    e_ = releaseFrames * kEBase;
    satReleaseFrames_ = kSatReleaseTime * sampleRate_;
    preDelayFrames_ = std::min(static_cast<unsigned>(kPreDelaySeconds * sampleRate_), kMaxPreDelayFrames - 1);
    delay_[0].assign(kMaxPreDelayFrames, 0.0f);
    delay_[1].assign(kMaxPreDelayFrames, 0.0f);
    reset();
}

void Compressor::reset() {
    detectorAverage_ = 0;
    compressorGain_ = 1;
    dbMaxAttackDiff_ = -1;
    std::fill(delay_[0].begin(), delay_[0].end(), 0.0f);
    std::fill(delay_[1].begin(), delay_[1].end(), 0.0f);
    readIndex_ = 0;
    writeIndex_ = preDelayFrames_;
    divisionLeft_ = 0;
    resting_ = false;
    zeroRun_ = 0;
    lastDetector_ = -1;
    lastGain_ = -1;
}

float Compressor::kneeCurve(float x, float k) const {
    if (x < linearThreshold_) return x;
    return linearThreshold_ + (1 - static_cast<float>(std::exp(static_cast<double>(-k * (x - linearThreshold_))))) / k;
}

float Compressor::saturate(float x, float k) const {
    if (x < kneeThreshold_) return kneeCurve(x, k);
    const float dbX = linearToDecibels(x);
    const float dbY = dbYKneeThreshold_ + slope_ * (dbX - dbKneeThreshold_);
    return decibelsToLinear(dbY);
}

float Compressor::kAtSlope(float desiredSlope) const {
    const float dbX = s_.thresholdDb + s_.kneeDb;
    const float x = decibelsToLinear(dbX);
    float x2 = 1;
    float dbX2 = 0;
    if (!(x < linearThreshold_)) {
        x2 = static_cast<float>(x * 1.001);
        dbX2 = linearToDecibels(x2);
    }
    float minK = 0.1f;
    float maxK = 10000;
    float k = 5;
    float slope = 1;
    for (int i = 0; i < 15; ++i) {
        if (!(x < linearThreshold_)) {
            const float dbY = linearToDecibels(kneeCurve(x, k));
            const float dbY2 = linearToDecibels(kneeCurve(x2, k));
            slope = (dbY2 - dbY) / (dbX2 - dbX);
        }
        if (slope < desiredSlope) {
            maxK = k;
        } else {
            minK = k;
        }
        k = sqrtf(minK * maxK);
    }
    return k;
}

void Compressor::startDivision() {
    detectorAverage_ = ensureFinite(detectorAverage_, 1);
    const float desiredGain = detectorAverage_;
    const float scaledDesiredGain = fdAsinf(desiredGain) / kPiOverTwoFloat;
    float envelopeRate = 0.0f;
    const bool isReleasing = scaledDesiredGain > compressorGain_;
    float dbCompressionDiff = 0.0f;
    if (scaledDesiredGain == 0) {
        dbCompressionDiff = isReleasing ? -1.0f : 1.0f;
    } else {
        dbCompressionDiff = linearToDecibels(compressorGain_ / scaledDesiredGain);
    }
    if (isReleasing) {
        dbMaxAttackDiff_ = -1;
        dbCompressionDiff = ensureFinite(dbCompressionDiff, -1);
        float x = dbCompressionDiff;
        x = std::min(0.0f, std::max(-12.0f, x));
        x = 0.25f * (x + 12);
        const float x2 = x * x;
        const float x3 = x2 * x;
        const float x4 = x2 * x2;
        const float calcReleaseFrames = a_ + b_ * x + c_ * x2 + d_ * x3 + e_ * x4;
        constexpr float kDbSpacing = 5;
        const float dbPerFrame = kDbSpacing / calcReleaseFrames;
        envelopeRate = decibelsToLinear(dbPerFrame);
    } else {
        dbCompressionDiff = ensureFinite(dbCompressionDiff, 1);
        if (dbMaxAttackDiff_ == -1 || dbMaxAttackDiff_ < dbCompressionDiff) dbMaxAttackDiff_ = dbCompressionDiff;
        const float dbEffAttenDiff = std::max(0.5f, dbMaxAttackDiff_);
        const float x = 0.25f / dbEffAttenDiff;
        envelopeRate = 1 - fdPowf(x, 1 / attackFrames_);
    }
    envelopeRate_ = envelopeRate;
    scaledDesiredGain_ = scaledDesiredGain;
    divisionLeft_ = kDivisionFrames;
}

void Compressor::process(float *stereo, size_t frames) {
    size_t at = 0;
    while (at < frames) {
        if (divisionLeft_ == 0) startDivision();
        const size_t n = std::min<size_t>(divisionLeft_, frames - at);
        float detector = detectorAverage_;
        float gain = compressorGain_;
        bool allZero = true;
        for (size_t f = 0; f < n; ++f) {
            float *p = stereo + (at + f) * 2;
            float input = 0;
            for (int j = 0; j < 2; ++j) {
                const float v = p[j];
                delay_[j][writeIndex_] = v;
                const float a = v > 0 ? v : -v;
                if (input < a) input = a;
            }
            if (input != 0.0f) allZero = false;
            const float absInput = input;
            const float shaped = saturate(absInput, k_);
            const float attenuation = absInput <= 0.0001f ? 1 : shaped / absInput;
            const float dbAttenuation = std::max(2.0f, -linearToDecibels(attenuation));
            const float dbPerFrame = dbAttenuation / satReleaseFrames_;
            const float satReleaseRate = decibelsToLinear(dbPerFrame) - 1;
            const bool isRelease = attenuation > detector;
            const float rate = isRelease ? satReleaseRate : 1;
            detector += (attenuation - detector) * rate;
            detector = std::min(1.0f, detector);
            detector = ensureFinite(detector, 1);
            if (envelopeRate_ < 1) {
                gain += (scaledDesiredGain_ - gain) * envelopeRate_;
            } else {
                gain *= envelopeRate_;
                gain = std::min(1.0f, gain);
            }
            const float postWarp = static_cast<float>(std::sin(static_cast<double>(kPiOverTwoFloat * gain)));
            const float totalGain = postGain_ * postWarp;
            p[0] = delay_[0][readIndex_] * totalGain;
            p[1] = delay_[1][readIndex_] * totalGain;
            readIndex_ = (readIndex_ + 1) & kMask;
            writeIndex_ = (writeIndex_ + 1) & kMask;
        }
        divisionLeft_ -= static_cast<unsigned>(n);
        // fim da fatia de 32: o Chromium zera os números minúsculos (denormais) do estado
        if (divisionLeft_ == 0) {
            detector = flushDenormal(detector);
            gain = flushDenormal(gain);
        }
        detectorAverage_ = detector;
        compressorGain_ = gain;
        // repouso: o atraso só tem zeros e o estado parou de mudar (em float o detector para pouco antes de 1
        // e o ganho fica em ~0,9966, não em 1); daí em diante, com silêncio, a saída é zero e pular a conta
        // muda o estado em menos de 1e-6
        zeroRun_ = allZero ? zeroRun_ + n : 0;
        if (divisionLeft_ == 0) {
            const bool still = std::fabs(detector - lastDetector_) <= kRestingStep && std::fabs(gain - lastGain_) <= kRestingStep;
            resting_ = zeroRun_ >= kMaxPreDelayFrames && still;
            lastDetector_ = detector;
            lastGain_ = gain;
        } else if (!allZero) {
            resting_ = false;
        }
        at += n;
    }
}

void Compressor::skip(size_t frames) {
    // em repouso, cada quadro só anda os índices do atraso (que só tem zeros) e o relógio das fatias
    readIndex_ = static_cast<unsigned>((readIndex_ + frames) & kMask);
    writeIndex_ = static_cast<unsigned>((writeIndex_ + frames) & kMask);
    const size_t phase = (kDivisionFrames - divisionLeft_) % kDivisionFrames;
    const size_t next = (phase + frames) % kDivisionFrames;
    divisionLeft_ = next == 0 ? 0 : static_cast<unsigned>(kDivisionFrames - next);
    zeroRun_ += frames;
}

// ---------------------------------------------------------------------------------------------

Limiter::Limiter(float sampleRate) : compressor_(sampleRate), curve_(kCurveSize) {
    // ganho que desfaz o ganho automático e já divide por inputRange (um GainNode: valor em float)
    trim_ = static_cast<float>(std::pow(10.0, -makeupDb() / 20.0) / kInputRange);
    const double middle = (kCurveSize - 1) / 2.0;
    for (size_t i = 0; i < kCurveSize; ++i) {
        curve_[i] = static_cast<float>(guardValue(((static_cast<double>(i) - middle) / middle) * kInputRange));
    }
}

double Limiter::guardValue(double x, double kneeDb, double ceilingDb) {
    const double knee = std::pow(10.0, kneeDb / 20.0);
    const double ceiling = std::pow(10.0, ceilingDb / 20.0);
    const double a = std::fabs(x);
    if (a <= knee) return x;
    const double span = ceiling - knee;
    const double y = knee + span * std::tanh((a - knee) / span);
    return x < 0 ? -y : y;
}

float Limiter::curveValue(float x, const float *curve, size_t size) {
    const float maxIndex = static_cast<float>(size - 1);
    float v = (x + 1.0f) * (0.5f * maxIndex);
    v = std::min(maxIndex, std::max(0.0f, v));
    const int i1 = static_cast<int>(v);
    const int i2 = std::min(i1 + 1, static_cast<int>(size - 1));
    const float f = v - static_cast<float>(i1);
    const float d = f * (curve[i2] - curve[i1]);
    return d + curve[i1];
}

void Limiter::process(float *stereo, size_t frames) {
    if (compressor_.resting()) {
        bool silent = true;
        for (size_t i = 0; i < frames * 2 && silent; ++i) silent = stereo[i] == 0.0f;
        if (silent) {
            compressor_.skip(frames);  // parado e sem som: a saída é zero (a curva leva 0 a 0) e nada muda
            return;
        }
    }
    processAll(stereo, frames);
}

void Limiter::processAll(float *stereo, size_t frames) {
    compressor_.process(stereo, frames);
    const float *curve = curve_.data();
    for (size_t i = 0; i < frames * 2; ++i) stereo[i] = curveValue(stereo[i] * trim_, curve, kCurveSize);
}

void Limiter::reset() { compressor_.reset(); }

MasterGuard::MasterGuard() : curve_(Limiter::kCurveSize) {
    trim_ = static_cast<float>(1.0 / Limiter::kInputRange);  // o GainNode de entrada: 1/4 em float
    const double middle = (Limiter::kCurveSize - 1) / 2.0;
    for (size_t i = 0; i < Limiter::kCurveSize; ++i) {
        const double x = ((static_cast<double>(i) - middle) / middle) * Limiter::kInputRange;
        curve_[i] = static_cast<float>(Limiter::guardValue(x, kKneeDb, kCeilingDb));
    }
}

void MasterGuard::process(float *stereo, size_t frames) const {
    const float *curve = curve_.data();
    for (size_t i = 0; i < frames * 2; ++i) stereo[i] = Limiter::curveValue(stereo[i] * trim_, curve, Limiter::kCurveSize);
}

}  // namespace slowcore
