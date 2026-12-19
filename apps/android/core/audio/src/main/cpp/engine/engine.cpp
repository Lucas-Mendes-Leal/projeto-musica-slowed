#include "engine.h"

#include <algorithm>
#include <cmath>
#include <limits>

#if defined(__SSE__) || defined(_M_X64) || (defined(_M_IX86_FP) && _M_IX86_FP >= 1)
#include <xmmintrin.h>
#define SLOWCORE_HAS_SSE 1
#endif

namespace slowcore {

int16_t toInt16(float x) {
    float y = std::nearbyint(x * 32768.0f);
    if (y > 32767.0f) y = 32767.0f;
    if (y < -32768.0f) y = -32768.0f;
    return static_cast<int16_t>(y);
}

static EngineConfig sanitize(EngineConfig c) {
    if (c.inputChannels < 1) c.inputChannels = 1;
    if (c.inputChannels > 2) c.inputChannels = 2;
    if (c.maxBlockFrames == 0) c.maxBlockFrames = 8192;
    return c;
}

namespace {
// Os filtros deslizam recalculando os coeficientes a cada 16 quadros (o ganho, a cada quadro).
constexpr size_t kGlideFrames = 16;
// Perto o bastante do alvo: pula para o valor exato (o Chromium faz o mesmo no setTargetAtTime),
// e daí em diante o som é igual ao do filtro parado.
constexpr double kSnapRelative = 1e-5;
constexpr double kSnapGain = 1e-5;
constexpr double kSnapInputGain = 1e-6;

bool near(double v, double target) { return std::fabs(v - target) <= kSnapRelative * std::max(1.0, std::fabs(target)); }

float glide(float v, float target, double step) {
    const double next = v + (static_cast<double>(target) - v) * step;
    return near(next, target) ? target : static_cast<float>(next);
}
}  // namespace

Engine::Engine(const EngineConfig &config)
    : config_(sanitize(config)), speed_(config_.maxBlockFrames + 8), filters_(config_.sampleRate),
      saturator_(config_.maxBlockFrames), reverb_(config_.sampleRate, config_.maxBlockFrames),
      pan_(config_.sampleRate), tape_(config_.sampleRate), hiss_(config_.sampleRate),
      meter_(config_.sampleRate), rain_(config_.sampleRate), limiter_(config_.sampleRate),
      peakGuard_(config_.sampleRate) {
    const double tau = kSmoothSeconds * config_.sampleRate;
    gainStep_ = 1.0 - std::exp(-1.0 / tau);
    inputGainStep_ = 1.0 - std::exp(-1.0 / (kInputGainSeconds * config_.sampleRate));
    filterStep_ = 1.0 - std::exp(-static_cast<double>(kGlideFrames) / tau);
    work_.assign(config_.maxBlockFrames * 2, 0.0f);
    dry_.assign(config_.maxBlockFrames * 2, 0.0f);
}

void Engine::setEffects(bool active, const FilterSettings &filters, double saturation, ReverbRoom reverbRoom,
                        double reverbWet, bool pan8d, double pan8dRateHz, double wowFlutter, double tapeHiss,
                        double rainLevel, double stormLevel) {
    const bool wasSilent = !target_.active && activeGain_ == 0.0;
    target_.active = active;
    target_.filters = filters;
    target_.saturation = saturation;
    target_.reverbRoom = reverbRoom;
    target_.reverbWet = reverbWet;
    target_.pan8d = pan8d;
    target_.pan8dRateHz = pan8dRateHz;
    target_.wowFlutter = wowFlutter;
    target_.tapeHiss = tapeHiss;
    pan_.set(pan8dRateHz, target_.panDepth());
    // o chiado some (deslizando) com os efeitos desligados; a fita fica como está enquanto o som some
    hiss_.setLevel(active ? tapeHiss : 0.0);
    if (active) tape_.setAmount(wowFlutter);
    // a chuva some (deslizando) com os efeitos desligados, como no motor web
    target_.rainLevel = rainLevel;
    target_.stormLevel = stormLevel;
    rain_.setLevels(active ? rainLevel : 0.0, active ? stormLevel : 0.0);
    rain_.follow(meter_);
    // desligando, a saturação fica como está enquanto o som efeitado some
    if (active) saturator_.setAmount(saturation, config_.sampleRate);
    // o reverb faz como o motor web: sem reverb, seco a 1 e molhado a 0 (a cauda que já soa continua)
    if (target_.reverbOn()) reverb_.setRoom(reverbRoom);
    reverb_.setWet(target_.reverbOn() ? reverbWet : 0.0);
    if (active && wasSilent) {
        reverb_.snap();
        pan_.snap();
        tape_.snap();
    }
    if (active && wasSilent) {
        // os efeitos estavam parados: começam do zero já nos ajustes novos (só o ganho desliza)
        current_ = filters;
        filters_.set(current_);
        filters_.reset();
        saturator_.reset();
    }
}

bool Engine::filtersSettled() const {
    const FilterSettings &a = current_, &b = target_.filters;
    return a.highPassHz == b.highPassHz && a.lowPassHz == b.lowPassHz && a.bassBoostDb == b.bassBoostDb &&
           a.midGainDb == b.midGainDb && a.trebleGainDb == b.trebleGainDb;
}

void Engine::glideFilters() {
    const FilterSettings &t = target_.filters;
    current_.highPassHz = glide(current_.highPassHz, t.highPassHz, filterStep_);
    current_.lowPassHz = glide(current_.lowPassHz, t.lowPassHz, filterStep_);
    current_.bassBoostDb = glide(current_.bassBoostDb, t.bassBoostDb, filterStep_);
    current_.midGainDb = glide(current_.midGainDb, t.midGainDb, filterStep_);
    current_.trebleGainDb = glide(current_.trebleGainDb, t.trebleGainDb, filterStep_);
    filters_.set(current_);
}

void Engine::applyEffects(float *w, size_t frames) {
    const bool withDry = applyEffectsPath(w, frames);
    // o chiado de fita e a chuva entram no fim, como no motor web (direto no limitador, fora do liga/desliga);
    // o medidor ouve o caminho dos efeitos antes deles, e a chuva muda exatamente no quadro de cada medida
    for (size_t at = 0; at < frames;) {
        float *part = w + at * 2;
        size_t n = frames - at;
        const bool metering = rain_.wanted() && !meter_.fixed();
        if (metering) {
            n = std::min(n, meter_.framesToNextMeasure());
            meter_.process(part, n);
        }
        hiss_.add(part, n);
        rain_.add(part, n);
        // a medida feita no fim deste trecho vale a partir do próximo quadro
        if (metering && meter_.takeUpdate()) rain_.follow(meter_);
        at += n;
    }
    // o limitador (N4.7a) só pega o caminho dos efeitos; o som original passa por fora, como o "bypass" do
    // motor web, que vai direto para a saída
    limiter_.process(w, frames);
    // N4.8c: entre as amostras, nada acima de −1 dBTP (onde o motor web pode passar)
    if (peakGuardOn_) peakGuard_.process(w, frames);
    if (withDry) {
        for (size_t i = 0; i < frames * 2; ++i) w[i] += dry_[i];
    }
}


void Engine::setRainTexture(RainKind kind, std::shared_ptr<const RainTexture> texture) {
    rain_.setTexture(kind, std::move(texture));
    rain_.follow(meter_);
}

void Engine::setFixedMusicLoudness(double lufs) {
    if (!std::isfinite(lufs)) return;
    meter_.setFixed(std::clamp(lufs, rain::kMinMusicLufs, rain::kMaxMusicLufs));
    rain_.follow(meter_);
}

double Engine::musicLoudness() const {
    return meter_.measured() ? meter_.lufs() : std::numeric_limits<double>::quiet_NaN();
}

bool Engine::applyEffectsPath(float *w, size_t frames) {
    const double wantGain = target_.active ? 1.0 : 0.0;
    if (activeGain_ == 0.0 && wantGain == 0.0) {
        // desligado: o som original passa intacto (por fora do limitador); no caminho dos efeitos só fica a
        // cauda do reverb que ainda soa; a fita só guarda o som
        tape_.feed(w, frames);
        std::copy(w, w + frames * 2, dry_.data());
        std::fill(w, w + frames * 2, 0.0f);
        if (!reverb_.idle()) {
            reverb_.process(w, frames);
            pan_.process(w, frames);  // a cauda passa pelo 8D, como no motor web
        } else {
            pan_.advance(frames);
        }
        return true;
    }
    const bool crossfade = activeGain_ != wantGain;
    if (crossfade) std::copy(w, w + frames * 2, dry_.data());
    // fita (wow/flutter): o atraso que ondula, antes dos filtros
    tape_.process(w, frames);
    // filtros, deslizando em sub-blocos enquanto não chegam ao alvo
    for (size_t at = 0; at < frames;) {
        size_t n = frames - at;
        if (!filtersSettled()) {
            glideFilters();
            n = std::min(n, kGlideFrames);
        }
        filters_.process(w + at * 2, n);
        at += n;
    }
    // sempre: parada, a saturação só guarda as últimas amostras (para ligar depois sem estalo)
    saturator_.process(w, frames);
    // troca liga/desliga: o som efeitado entra no reverb já com o seu ganho, então a cauda continua
    // depois de desligar (como o ganho "ativo" do motor web, que fica antes do reverb)
    double g = activeGain_;
    if (crossfade) {
        for (size_t i = 0; i < frames; ++i) {
            g += (wantGain - g) * gainStep_;
            if (std::fabs(g - wantGain) < kSnapGain) g = wantGain;
            const float wet = static_cast<float>(g);
            w[2 * i] = w[2 * i] * wet;
            w[2 * i + 1] = w[2 * i + 1] * wet;
        }
    }
    reverb_.process(w, frames);
    pan_.process(w, frames);
    if (crossfade) {
        // o mesmo deslize de novo, agora para o som original (somado depois do limitador)
        double h = activeGain_;
        for (size_t i = 0; i < frames; ++i) {
            h += (wantGain - h) * gainStep_;
            if (std::fabs(h - wantGain) < kSnapGain) h = wantGain;
            const float dryGain = static_cast<float>(1.0 - h);
            dry_[2 * i] *= dryGain;
            dry_[2 * i + 1] *= dryGain;
        }
    }
    activeGain_ = g;
    return crossfade;
}

void Engine::snapToTarget() {
    activeGain_ = target_.active ? 1.0 : 0.0;
    current_ = target_.filters;
    filters_.set(current_);
    filters_.reset();
    saturator_.setAmount(target_.active ? target_.saturation : 0.0, config_.sampleRate);
    saturator_.reset();
    if (target_.reverbOn()) reverb_.setRoom(target_.reverbRoom);
    reverb_.setWet(target_.reverbOn() ? target_.reverbWet : 0.0);
    reverb_.snap();
    reverb_.reset();
    pan_.set(target_.pan8dRateHz, target_.panDepth());
    pan_.snap();
    pan_.reset();
    tape_.setAmount(target_.active ? target_.wowFlutter : 0.0);
    tape_.snap();
    tape_.reset();
    hiss_.setLevel(target_.active ? target_.tapeHiss : 0.0);
    hiss_.snap();
    rain_.setLevels(target_.active ? target_.rainLevel : 0.0, target_.active ? target_.stormLevel : 0.0);
    rain_.follow(meter_);
    rain_.snap();
}

void Engine::setSpeed(float speed, float detuneCents) { speed_.setRate(Varispeed::rateFor(speed, detuneCents)); }

size_t Engine::maxOutputFrames(size_t inputFrames) const { return speed_.pendingOutputFrames(inputFrames) + 1; }

template <typename Out>
size_t Engine::drainTo(Out *out, size_t outCapacityFrames, bool endOfStream) {
    size_t written = 0;
    while (written < outCapacityFrames) {
        float *w = work_.data();
        const size_t n = speed_.render(w, std::min(outCapacityFrames - written, config_.maxBlockFrames), endOfStream);
        if (n == 0) break;
        // 2) filtros (N4.3) e, depois, os demais efeitos da cadeia, no bloco w[0 .. n)
        applyEffects(w, n);
        // 3) a trava do volume geral (N4.7c1, só na saída em 16 bits) e a conversão
        emit(w, n, out + written * 2);
        written += n;
    }
    return written;
}

void Engine::guardToInt16(float *w, size_t frames, int16_t *out) const {
    // o último passo do tocador antigo antes da saída
    if (masterGuardOn_) masterGuard_.process(w, frames);
    for (size_t i = 0; i < frames * 2; ++i) out[i] = toInt16(w[i]);
}

template <typename In>
void Engine::pushInput(const In *src, size_t frames) {
    // 1) entrada → float estéreo, direto na fila da velocidade
    const size_t channels = static_cast<size_t>(config_.inputChannels);
    float *w = speed_.inputSlot(frames);
    if (channels == 2) {
        for (size_t i = 0; i < frames * 2; ++i) w[i] = toFloat(src[i]);
    } else {
        for (size_t i = 0; i < frames; ++i) {
            const float v = toFloat(src[i]);
            w[2 * i] = v;
            w[2 * i + 1] = v;
        }
    }
    applyInputGain(w, frames);
    speed_.commit(frames);
}

template <typename In, typename Out>
size_t Engine::processTo(const In *in, size_t inputFrames, Out *out, size_t outCapacityFrames, size_t *consumedOut) {
    const size_t channels = static_cast<size_t>(config_.inputChannels);
    size_t consumed = 0;
    size_t written = 0;
    for (;;) {
        written += drainTo(out + written * 2, outCapacityFrames - written, false);
        if (consumed == inputFrames) break;
        const size_t frames = std::min({inputFrames - consumed, speed_.freeFrames(), config_.maxBlockFrames});
        if (frames == 0) break;  // saída cheia e entrada guardada no limite
        pushInput(in + consumed * channels, frames);
        consumed += frames;
    }
    if (consumedOut) *consumedOut = consumed;
    return written;
}

size_t Engine::process(const int16_t *in, size_t inputFrames, int16_t *out, size_t outCapacityFrames) {
    return processTo(in, inputFrames, out, outCapacityFrames, nullptr);
}

size_t Engine::processFloat(const int16_t *in, size_t inputFrames, float *out, size_t outCapacityFrames) {
    return processTo(in, inputFrames, out, outCapacityFrames, nullptr);
}

size_t Engine::finishFloat(float *out, size_t outCapacityFrames) { return drainTo(out, outCapacityFrames, true); }

size_t Engine::tailFloat(float *out, size_t frames) {
    for (size_t done = 0; done < frames;) {
        const size_t n = std::min(frames - done, config_.maxBlockFrames);
        float *w = work_.data();
        std::fill(w, w + n * 2, 0.0f);
        applyEffects(w, n);
        std::copy(w, w + n * 2, out + done * 2);
        done += n;
    }
    return frames;
}

size_t Engine::processFloatInput(const float *in, size_t inputFrames, float *out, size_t outCapacityFrames) {
    return processTo(in, inputFrames, out, outCapacityFrames, nullptr);
}

size_t Engine::pullFloat(const int16_t *in, size_t inputFrames, size_t &consumed, float *out, size_t frames) {
    const size_t channels = static_cast<size_t>(config_.inputChannels);
    consumed = 0;
    size_t written = 0;
    for (;;) {
        written += drainTo(out + written * 2, frames - written, false);
        if (written == frames || consumed == inputFrames) break;
        // só o que falta (mais um pouco para a leitura entre amostras): a entrada que sobra fica para depois
        const size_t frames2 = std::min({inputFrames - consumed, speed_.freeFrames(), config_.maxBlockFrames, kPullChunk});
        if (frames2 == 0) break;
        pushInput(in + consumed * channels, frames2);
        consumed += frames2;
    }
    return written;
}

void Engine::setInputGain(float gain, bool immediate, double glideSeconds) {
    if (!(gain >= 0.0f) || !std::isfinite(gain)) gain = 1.0f;
    if (!(glideSeconds > 0.0) || !std::isfinite(glideSeconds)) glideSeconds = kInputGainSeconds;
    inputGainStep_ = 1.0 - std::exp(-1.0 / (glideSeconds * config_.sampleRate));
    inputGainTarget_ = gain;
    if (immediate) inputGain_ = gain;
}

void Engine::applyInputGain(float *w, size_t frames) {
    if (inputGain_ == inputGainTarget_) {
        if (inputGain_ == 1.0f) return;  // em 1, nem multiplica: o som sai igual bit a bit
        for (size_t i = 0; i < frames * 2; ++i) w[i] *= inputGain_;
        return;
    }
    double g = inputGain_;
    const double target = inputGainTarget_;
    for (size_t i = 0; i < frames; ++i) {
        g += (target - g) * inputGainStep_;
        if (std::fabs(g - target) < kSnapInputGain * std::max(1.0, target)) g = target;
        const float f = static_cast<float>(g);
        w[2 * i] *= f;
        w[2 * i + 1] *= f;
    }
    inputGain_ = static_cast<float>(g);
}

size_t Engine::finish(int16_t *out, size_t outCapacityFrames) { return drainTo(out, outCapacityFrames, true); }

void Engine::reset() {
    speed_.reset();
    limiter_.reset();  // pulou: o atraso de 6 ms do limitador não guarda o som de antes
    peakGuard_.reset();
    snapToTarget();  // pulou: começa direto nos ajustes atuais, sem deslizar
    std::fill(work_.begin(), work_.end(), 0.0f);
}

ScopedFlushToZero::ScopedFlushToZero() {
#if defined(__aarch64__)
    uint64_t fpcr;
    asm volatile("mrs %0, fpcr" : "=r"(fpcr));
    saved_ = fpcr;
    asm volatile("msr fpcr, %0" : : "r"(fpcr | (1ull << 24)));
#elif defined(SLOWCORE_HAS_SSE)
    saved_ = _mm_getcsr();
    _mm_setcsr(static_cast<unsigned int>(saved_) | 0x8040u);  // FTZ + DAZ
#endif
}

ScopedFlushToZero::~ScopedFlushToZero() {
#if defined(__aarch64__)
    asm volatile("msr fpcr, %0" : : "r"(saved_));
#elif defined(SLOWCORE_HAS_SSE)
    _mm_setcsr(static_cast<unsigned int>(saved_));
#endif
}

}  // namespace slowcore
