import { clampAudioSettings, type AudioSettings } from '@slowcore/audio-presets';
import {
  createImpulseResponseBuffer,
  type ActiveReverbRoomType,
} from './impulseResponse.js';
import {
  RAIN_LEVEL_CONFIG,
  computeRainGain,
  getLoadedRainTexture,
  loadRainTexture,
  smoothMusicLoudness,
  type RainTextureKind,
} from './rainTextures.js';
import { TEXTURE_CONFIG, createStereoBuffer, generateHissSamples } from './textureNoise.js';

export const EQ_FREQUENCIES = {
  highPassQ: 0.707,
  reverbHighPassHz: 190,
  reverbHighPassQ: 0.707,
  lowShelfHz: 110,
  midPeakingHz: 1000,
  midQ: 1.0,
  highShelfHz: 6500,
  lowPassQ: 0.707,
} as const;

export const LIMITER_CONFIG = {
  threshold: -1.5,
  knee: 3,
  ratio: 18,
  attack: 0.003,
  release: 0.15,
} as const;

export const PAN_8D_DEPTH = 0.85;

export interface AudioGraphParameters {
  readonly settings: AudioSettings;
  readonly isBypassed: boolean;
  readonly bypassGain: number;
  readonly activeGain: number;
  readonly dryGain: number;
  readonly wetGain: number;
  readonly reverbActive: boolean;
  readonly lowPassQ: number;
  readonly saturationActive: boolean;
  readonly pan8dDepth: number;
  readonly playbackRate: number;
  readonly preservePitch: boolean;
  readonly detuneCents: number;
  /** Etapa 6.4: oscilação de fita (0–1), ganho do chiado e níveis da chuva/tempestade (0 = desligado). */
  readonly wowFlutter: number;
  readonly tapeHissGain: number;
  readonly rainLevel: number;
  readonly stormLevel: number;
}

interface RainLayer {
  readonly gain: GainNode;
  source: AudioBufferSourceNode | null;
}

/** Mede o volume da música (filtro K aproximado) para a chuva acompanhar. Só ao vivo. */
interface LoudnessMeter {
  readonly highPass: BiquadFilterNode;
  readonly shelf: BiquadFilterNode;
  readonly analyser: AnalyserNode;
  readonly sink: GainNode;
  readonly samples: Float32Array<ArrayBuffer>;
  timer: ReturnType<typeof setInterval> | null;
}

interface TextureNodes {
  readonly delay: DelayNode;
  readonly wowOscillator: OscillatorNode;
  readonly wowDepth: GainNode;
  readonly flutterOscillator: OscillatorNode;
  readonly flutterDepth: GainNode;
  readonly hissSource: AudioBufferSourceNode;
  readonly hissHighPass: BiquadFilterNode;
  readonly hissLowPass: BiquadFilterNode;
  readonly hissGain: GainNode;
}

export function computeLowPassQ(lowPassHz: number): number {
  if (!Number.isFinite(lowPassHz) || lowPassHz >= 1000) {
    return EQ_FREQUENCIES.lowPassQ;
  }
  const safeHz = Math.max(400, lowPassHz);
  const t = (1000 - safeHz) / 600;
  return Math.round((EQ_FREQUENCIES.lowPassQ + t * (2.6 - EQ_FREQUENCIES.lowPassQ)) * 1000) / 1000;
}

export function createSaturationCurve(
  amount: number,
  samples: number = 1024,
): Float32Array<ArrayBuffer> | null {
  if (!Number.isFinite(amount) || amount <= 0) {
    return null;
  }
  const safeSamples = Math.max(16, Math.round(samples));
  const clamped = Math.min(1, Math.max(0, amount));
  const drive = 1 + clamped * 8;
  const norm = Math.tanh(drive);
  const curve = new Float32Array(safeSamples);

  for (let i = 0; i < safeSamples; i++) {
    const x = (i * 2) / (safeSamples - 1) - 1;
    curve[i] = Math.tanh(x * drive) / norm;
  }

  return curve;
}

export function computeGraphParameters(
  rawSettings: Partial<AudioSettings>,
): AudioGraphParameters {
  const settings = clampAudioSettings(rawSettings);
  const isBypassed = !settings.enabled || settings.presetId === 'normal';

  const bypassGain = isBypassed ? 1 : 0;
  const activeGain = isBypassed ? 0 : 1;

  const reverbActive =
    !isBypassed && settings.reverbRoom !== 'none' && settings.reverbWet > 0;

  let dryGain = 1;
  let wetGain = 0;
  if (reverbActive) {
    const angle = settings.reverbWet * Math.PI * 0.5;
    dryGain = Math.cos(angle);
    wetGain = Math.sin(angle);
  }

  return {
    settings,
    isBypassed,
    bypassGain,
    activeGain,
    dryGain,
    wetGain,
    reverbActive,
    lowPassQ: isBypassed
      ? EQ_FREQUENCIES.lowPassQ
      : computeLowPassQ(settings.lowPassHz),
    saturationActive: !isBypassed && settings.saturation > 0,
    pan8dDepth: !isBypassed && settings.pan8dEnabled ? PAN_8D_DEPTH : 0,
    playbackRate: isBypassed ? 1 : settings.speed,
    preservePitch: isBypassed ? true : settings.preservePitch,
    detuneCents: isBypassed ? 0 : settings.pitchSemitones * 100,
    wowFlutter: isBypassed ? 0 : settings.wowFlutter ?? 0,
    tapeHissGain: isBypassed ? 0 : (settings.tapeHiss ?? 0) * TEXTURE_CONFIG.tapeHissMaxGain,
    rainLevel: isBypassed ? 0 : settings.rainLevel ?? 0,
    stormLevel: isBypassed ? 0 : settings.stormLevel ?? 0,
  };
}

export const LIVE_PARAM_SMOOTH_TIME_CONSTANT = 0.015;

function setAudioParam(param: AudioParam, value: number, currentTime: number): void {
  param.value = value;
  if (typeof param.setValueAtTime === 'function') {
    param.setValueAtTime(value, currentTime);
  }
}

/** Suaviza trocas de parâmetros ao vivo (~15 ms) para evitar degraus e estalos audíveis. */
function smoothAudioParam(
  param: AudioParam,
  value: number,
  currentTime: number,
  timeConstant = LIVE_PARAM_SMOOTH_TIME_CONSTANT,
): void {
  if (typeof param.cancelScheduledValues === 'function') {
    param.cancelScheduledValues(currentTime);
  }
  if (typeof param.setTargetAtTime === 'function') {
    param.setTargetAtTime(value, currentTime, timeConstant);
  } else {
    setAudioParam(param, value, currentTime);
  }
}

/** Muda o volume do ruído em ~50 ms, sem estalo ao pausar/voltar. */
function glideAudioParam(param: AudioParam, value: number, currentTime: number): void {
  if (typeof param.setTargetAtTime === 'function') {
    param.setTargetAtTime(value, currentTime, 0.05);
  } else {
    param.value = value;
  }
}

export class AudioGraphController {
  private readonly context: BaseAudioContext;
  private readonly sourceNode: AudioNode;
  private readonly outputNode: AudioNode;

  private readonly bypassGainNode: GainNode;
  private readonly activeGainNode: GainNode;
  private readonly highPassFilter: BiquadFilterNode;
  private readonly lowShelfFilter: BiquadFilterNode;
  private readonly midPeakingFilter: BiquadFilterNode;
  private readonly highShelfFilter: BiquadFilterNode;
  private readonly lowPassFilter: BiquadFilterNode;
  private readonly waveShaperNode: WaveShaperNode;
  private readonly dryGainNode: GainNode;
  private readonly wetGainNode: GainNode;
  private readonly reverbHighPassFilter1: BiquadFilterNode;
  private readonly reverbHighPassFilter2: BiquadFilterNode;
  private readonly convolverNode: ConvolverNode;
  private readonly stereoPannerNode: StereoPannerNode;
  private readonly lfoOscillator: OscillatorNode;
  private readonly lfoDepthGain: GainNode;
  private readonly limiterNode: DynamicsCompressorNode;

  private readonly irCache = new Map<ActiveReverbRoomType, AudioBuffer>();
  /** Etapa 6.4: nós de fita/chuva, criados só quando um preset usa textura. */
  private texture: TextureNodes | null = null;
  /** Ruído (chiado/chuva) só toca com a música tocando: o vídeo pausado silencia a textura. */
  private sourcePlaying = true;
  /** Etapa 6.4: chuva e tempestade gravadas (uma camada por tipo, criada sob demanda). */
  private readonly rainLayers = new Map<RainTextureKind, RainLayer>();
  private meter: LoudnessMeter | null = null;
  /** Volume atual da música (LUFS); ao vivo vem do medidor, na exportação de setMusicLoudness. */
  private musicLufs: number = RAIN_LEVEL_CONFIG.initialMusicLufs;
  /** Ao vivo: false até a primeira medida (a chuva espera em silêncio, sem chutar o volume). */
  private musicMeasured = false;
  /** Volume do player (0–1, mudo = 0). A chuva acompanha na hora. */
  private sourceVolume = 1;
  private currentParameters: AudioGraphParameters;
  private lastSaturationAmount = -1;
  private initialized = false;
  private disposed = false;

  constructor(
    context: BaseAudioContext,
    sourceNode: AudioNode,
    destination?: AudioNode,
    initialSettings: Partial<AudioSettings> = {},
  ) {
    this.context = context;
    this.sourceNode = sourceNode;
    this.outputNode = destination ?? context.destination;

    const now = Number.isFinite(context.currentTime) ? context.currentTime : 0;

    this.bypassGainNode = context.createGain();
    this.activeGainNode = context.createGain();

    this.highPassFilter = context.createBiquadFilter();
    this.highPassFilter.type = 'highpass';
    setAudioParam(this.highPassFilter.Q, EQ_FREQUENCIES.highPassQ, now);

    this.lowShelfFilter = context.createBiquadFilter();
    this.lowShelfFilter.type = 'lowshelf';
    setAudioParam(this.lowShelfFilter.frequency, EQ_FREQUENCIES.lowShelfHz, now);

    this.midPeakingFilter = context.createBiquadFilter();
    this.midPeakingFilter.type = 'peaking';
    setAudioParam(this.midPeakingFilter.frequency, EQ_FREQUENCIES.midPeakingHz, now);
    setAudioParam(this.midPeakingFilter.Q, EQ_FREQUENCIES.midQ, now);

    this.highShelfFilter = context.createBiquadFilter();
    this.highShelfFilter.type = 'highshelf';
    setAudioParam(this.highShelfFilter.frequency, EQ_FREQUENCIES.highShelfHz, now);

    this.lowPassFilter = context.createBiquadFilter();
    this.lowPassFilter.type = 'lowpass';
    setAudioParam(this.lowPassFilter.Q, EQ_FREQUENCIES.lowPassQ, now);

    this.waveShaperNode = context.createWaveShaper();
    this.waveShaperNode.oversample = '2x';

    this.dryGainNode = context.createGain();
    this.wetGainNode = context.createGain();
    this.reverbHighPassFilter1 = context.createBiquadFilter();
    this.reverbHighPassFilter1.type = 'highpass';
    setAudioParam(
      this.reverbHighPassFilter1.frequency,
      EQ_FREQUENCIES.reverbHighPassHz,
      now,
    );
    setAudioParam(this.reverbHighPassFilter1.Q, EQ_FREQUENCIES.reverbHighPassQ, now);

    this.reverbHighPassFilter2 = context.createBiquadFilter();
    this.reverbHighPassFilter2.type = 'highpass';
    setAudioParam(
      this.reverbHighPassFilter2.frequency,
      EQ_FREQUENCIES.reverbHighPassHz,
      now,
    );
    setAudioParam(this.reverbHighPassFilter2.Q, EQ_FREQUENCIES.reverbHighPassQ, now);

    this.convolverNode = context.createConvolver();

    this.stereoPannerNode = context.createStereoPanner();
    this.lfoOscillator = context.createOscillator();
    this.lfoOscillator.type = 'sine';
    this.lfoDepthGain = context.createGain();

    this.limiterNode = context.createDynamicsCompressor();
    setAudioParam(this.limiterNode.threshold, LIMITER_CONFIG.threshold, now);
    setAudioParam(this.limiterNode.knee, LIMITER_CONFIG.knee, now);
    setAudioParam(this.limiterNode.ratio, LIMITER_CONFIG.ratio, now);
    setAudioParam(this.limiterNode.attack, LIMITER_CONFIG.attack, now);
    setAudioParam(this.limiterNode.release, LIMITER_CONFIG.release, now);

    // Conexao paralela: caminho limpo (bypass) e cadeia DSP (active)
    this.sourceNode.connect(this.bypassGainNode);
    this.bypassGainNode.connect(this.outputNode);

    this.sourceNode.connect(this.activeGainNode);
    this.activeGainNode.connect(this.highPassFilter);
    this.highPassFilter.connect(this.lowShelfFilter);
    this.lowShelfFilter.connect(this.midPeakingFilter);
    this.midPeakingFilter.connect(this.highShelfFilter);
    this.highShelfFilter.connect(this.lowPassFilter);
    this.lowPassFilter.connect(this.waveShaperNode);

    this.waveShaperNode.connect(this.dryGainNode);
    this.dryGainNode.connect(this.stereoPannerNode);

    // Filtra subgraves antes do reverb para manter o bumbo limpo e definido
    this.waveShaperNode.connect(this.wetGainNode);
    this.wetGainNode.connect(this.reverbHighPassFilter1);
    this.reverbHighPassFilter1.connect(this.reverbHighPassFilter2);
    this.reverbHighPassFilter2.connect(this.convolverNode);
    this.convolverNode.connect(this.stereoPannerNode);

    this.lfoOscillator.connect(this.lfoDepthGain);
    this.lfoDepthGain.connect(this.stereoPannerNode.pan);

    this.stereoPannerNode.connect(this.limiterNode);
    this.limiterNode.connect(this.outputNode);

    try {
      this.lfoOscillator.start(0);
    } catch {
      // Ignora em mocks sem estado de start ou caso ja iniciado
    }

    this.currentParameters = computeGraphParameters(initialSettings);
    this.applySettings(initialSettings);
    this.initialized = true;
  }

  private isOfflineContext(): boolean {
    if (typeof OfflineAudioContext !== 'undefined' && this.context instanceof OfflineAudioContext) {
      return true;
    }
    return (
      typeof (this.context as { startRendering?: unknown }).startRendering === 'function'
    );
  }

  applySettings(rawSettings: Partial<AudioSettings>): AudioGraphParameters {
    const params = computeGraphParameters(rawSettings);
    this.currentParameters = params;

    if (this.disposed) {
      return params;
    }

    const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
    const { settings } = params;
    const applyParam = this.initialized && !this.isOfflineContext() ? smoothAudioParam : setAudioParam;

    applyParam(this.bypassGainNode.gain, params.bypassGain, now);
    applyParam(this.activeGainNode.gain, params.activeGain, now);

    applyParam(this.highPassFilter.frequency, settings.highPassHz, now);
    applyParam(this.lowShelfFilter.gain, settings.bassBoostDb, now);
    applyParam(this.midPeakingFilter.gain, settings.midGainDb, now);
    applyParam(this.highShelfFilter.gain, settings.trebleGainDb, now);
    applyParam(this.lowPassFilter.frequency, settings.lowPassHz, now);
    applyParam(this.lowPassFilter.Q, params.lowPassQ, now);

    const effectiveSaturation = params.saturationActive ? settings.saturation : 0;
    if (effectiveSaturation !== this.lastSaturationAmount) {
      this.lastSaturationAmount = effectiveSaturation;
      this.waveShaperNode.curve = createSaturationCurve(effectiveSaturation);
    }

    applyParam(this.dryGainNode.gain, params.dryGain, now);
    applyParam(this.wetGainNode.gain, params.wetGain, now);

    if (params.reverbActive && settings.reverbRoom !== 'none') {
      const irBuffer = this.getOrCreateImpulseBuffer(settings.reverbRoom);
      if (this.convolverNode.buffer !== irBuffer) {
        this.convolverNode.buffer = irBuffer;
      }
    }

    applyParam(this.lfoOscillator.frequency, settings.pan8dRateHz, now);
    applyParam(this.lfoDepthGain.gain, params.pan8dDepth, now);

    const needsTape = params.wowFlutter > 0 || params.tapeHissGain > 0;
    if (!this.texture && needsTape) {
      this.texture = this.createTextureNodes(now);
    }
    for (const kind of ['rain', 'storm'] as const) {
      if (!this.rainLayers.has(kind) && this.rainLevelOf(kind) > 0) {
        this.createRainLayer(kind, now);
      }
    }
    this.applyTextureLevels(now);

    return params;
  }

  /**
   * Exportação WAV: informa o volume da música (LUFS) de uma vez, já que lá não dá para medir
   * enquanto toca. Ao vivo o medidor faz isso sozinho.
   */
  setMusicLoudness(lufs: number): void {
    if (!Number.isFinite(lufs)) return;
    this.musicLufs = lufs;
    if (!this.disposed) {
      const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
      this.applyTextureLevels(now);
    }
  }

  private rainLevelOf(kind: RainTextureKind): number {
    return kind === 'rain' ? this.currentParameters.rainLevel : this.currentParameters.stormLevel;
  }

  /** Cria a camada de chuva; o loop gravado entra assim que terminar de carregar. */
  private createRainLayer(kind: RainTextureKind, now: number): void {
    const gain = this.context.createGain();
    setAudioParam(gain.gain, 0, now);
    gain.connect(this.limiterNode);
    const layer: RainLayer = { gain, source: null };
    this.rainLayers.set(kind, layer);

    const attach = (buffer: AudioBuffer | null) => {
      if (!buffer || this.disposed || layer.source) return;
      const source = this.context.createBufferSource();
      source.buffer = buffer;
      source.loop = true;
      source.connect(gain);
      try {
        source.start(0);
      } catch {
        // Ja iniciado
      }
      layer.source = source;
    };
    const ready = getLoadedRainTexture(kind);
    if (ready) {
      attach(ready);
    } else {
      void loadRainTexture(this.context, kind).then(attach);
    }
    this.ensureLoudnessMeter(now);
  }

  /**
   * Volume do player (o controle de volume do YouTube, 0–1; mudo = 0). O áudio do vídeo já
   * chega com esse volume, então a chuva acompanha na hora e o medidor desconta o volume para
   * não confundir "usuário baixou o som" com "a música acalmou".
   */
  setSourceVolume(volume: number): void {
    const next = Number.isFinite(volume) ? Math.min(1, Math.max(0, volume)) : 1;
    if (next === this.sourceVolume) return;
    this.sourceVolume = next;
    if (!this.disposed) {
      const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
      this.applyRainLevels(now);
    }
  }

  /** Ao vivo, mede a música a cada 200 ms e ajusta a chuva (sobe devagar, desce rápido). */
  private ensureLoudnessMeter(now: number): void {
    if (this.meter || isOfflineContext(this.context) || typeof setInterval !== 'function') return;
    const ctx = this.context;
    if (typeof ctx.createAnalyser !== 'function') return;
    const highPass = ctx.createBiquadFilter();
    highPass.type = 'highpass';
    setAudioParam(highPass.frequency, 38, now);
    setAudioParam(highPass.Q, 0.5, now);
    const shelf = ctx.createBiquadFilter();
    shelf.type = 'highshelf';
    setAudioParam(shelf.frequency, 1500, now);
    setAudioParam(shelf.gain, 4, now);
    const analyser = ctx.createAnalyser();
    analyser.fftSize = RAIN_LEVEL_CONFIG.meterWindowSize;
    const sink = ctx.createGain();
    setAudioParam(sink.gain, 0, now);
    // Mede a música já com os efeitos (antes da chuva e do limiter)
    this.stereoPannerNode.connect(highPass);
    highPass.connect(shelf);
    shelf.connect(analyser);
    analyser.connect(sink);
    sink.connect(this.outputNode);

    const meter: LoudnessMeter = {
      highPass,
      shelf,
      analyser,
      sink,
      samples: new Float32Array(analyser.fftSize),
      timer: null,
    };
    const step = RAIN_LEVEL_CONFIG.meterIntervalMs / 1000;
    meter.timer = setInterval(() => {
      if (this.disposed || !this.sourcePlaying || this.sourceVolume < 0.01) return;
      analyser.getFloatTimeDomainData(meter.samples);
      let sum = 0;
      for (const v of meter.samples) sum += v * v;
      // desconta o volume do player: mede a música como se estivesse no volume máximo
      const power = sum / meter.samples.length / (this.sourceVolume * this.sourceVolume);
      if (power < 1e-9) return; // silêncio (pausa, fim): mantém a última medida
      // mono somado dos 2 canais ≈ +3 dB (LUFS soma os canais)
      const measured = -0.691 + 10 * Math.log10(2 * power);
      this.musicLufs = smoothMusicLoudness(
        this.musicMeasured ? this.musicLufs : null,
        measured,
        step,
      );
      this.musicMeasured = true;
      const t = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
      this.applyRainLevels(t);
    }, RAIN_LEVEL_CONFIG.meterIntervalMs);
    this.meter = meter;
  }

  private applyRainLevels(now: number): void {
    const waitingFirstMeasure = this.meter !== null && !this.musicMeasured;
    const noiseOn = this.sourcePlaying && !waitingFirstMeasure ? this.sourceVolume : 0;
    for (const [kind, layer] of this.rainLayers) {
      const target = computeRainGain(kind, this.rainLevelOf(kind), this.musicLufs) * noiseOn;
      glideAudioParam(layer.gain.gain, target, now);
    }
  }

  /**
   * Avisa se a música está tocando. Pausado, o chiado e a chuva somem (senão a chuva
   * continuaria com o vídeo parado). Não muda os outros efeitos.
   */
  setSourcePlaying(playing: boolean): void {
    if (this.sourcePlaying === playing) return;
    this.sourcePlaying = playing;
    if (!this.disposed) {
      const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
      this.applyTextureLevels(now);
    }
  }

  private applyTextureLevels(now: number): void {
    this.applyRainLevels(now);
    const texture = this.texture;
    if (!texture) return;
    const params = this.currentParameters;
    setAudioParam(texture.wowDepth.gain, params.wowFlutter * TEXTURE_CONFIG.wowDepthSeconds, now);
    setAudioParam(
      texture.flutterDepth.gain,
      params.wowFlutter * TEXTURE_CONFIG.flutterDepthSeconds,
      now,
    );
    const noiseOn = this.sourcePlaying ? 1 : 0;
    glideAudioParam(texture.hissGain.gain, params.tapeHissGain * noiseOn, now);
  }

  /**
   * Monta a fita (atraso oscilando na entrada da cadeia de efeitos) e o ruído gerado por código
   * (somado antes do limiter, que segura o pico final).
   */
  private createTextureNodes(now: number): TextureNodes {
    const ctx = this.context;

    const delay = ctx.createDelay(0.05);
    setAudioParam(delay.delayTime, TEXTURE_CONFIG.wowBaseDelaySeconds, now);
    const wowOscillator = ctx.createOscillator();
    wowOscillator.type = 'sine';
    setAudioParam(wowOscillator.frequency, TEXTURE_CONFIG.wowRateHz, now);
    const wowDepth = ctx.createGain();
    setAudioParam(wowDepth.gain, 0, now);
    const flutterOscillator = ctx.createOscillator();
    flutterOscillator.type = 'sine';
    setAudioParam(flutterOscillator.frequency, TEXTURE_CONFIG.flutterRateHz, now);
    const flutterDepth = ctx.createGain();
    setAudioParam(flutterDepth.gain, 0, now);
    wowOscillator.connect(wowDepth);
    wowDepth.connect(delay.delayTime);
    flutterOscillator.connect(flutterDepth);
    flutterDepth.connect(delay.delayTime);

    // Encaixa o atraso entre a entrada da cadeia e o primeiro filtro
    this.activeGainNode.disconnect(this.highPassFilter);
    this.activeGainNode.connect(delay);
    delay.connect(this.highPassFilter);

    const frames = Math.max(1, Math.round(ctx.sampleRate * TEXTURE_CONFIG.loopSeconds));

    const hissSource = ctx.createBufferSource();
    hissSource.buffer = createStereoBuffer(ctx, generateHissSamples(frames));
    hissSource.loop = true;
    const hissHighPass = ctx.createBiquadFilter();
    hissHighPass.type = 'highpass';
    setAudioParam(hissHighPass.frequency, TEXTURE_CONFIG.tapeHissHighPassHz, now);
    const hissLowPass = ctx.createBiquadFilter();
    hissLowPass.type = 'lowpass';
    setAudioParam(hissLowPass.frequency, TEXTURE_CONFIG.tapeHissLowPassHz, now);
    const hissGain = ctx.createGain();
    setAudioParam(hissGain.gain, 0, now);
    hissSource.connect(hissHighPass);
    hissHighPass.connect(hissLowPass);
    hissLowPass.connect(hissGain);
    hissGain.connect(this.limiterNode);

    for (const node of [wowOscillator, flutterOscillator, hissSource]) {
      try {
        node.start(0);
      } catch {
        // Ja iniciado
      }
    }

    return {
      delay,
      wowOscillator,
      wowDepth,
      flutterOscillator,
      flutterDepth,
      hissSource,
      hissHighPass,
      hissLowPass,
      hissGain,
    };
  }

  getSettings(): AudioSettings {
    return { ...this.currentParameters.settings };
  }

  getParameters(): AudioGraphParameters {
    return {
      ...this.currentParameters,
      settings: { ...this.currentParameters.settings },
    };
  }

  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;

    try {
      this.lfoOscillator.stop();
    } catch {
      // Ignora caso LFO ja tenha parado
    }

    const texture = this.texture;
    this.texture = null;
    if (texture) {
      for (const node of [
        texture.wowOscillator,
        texture.flutterOscillator,
        texture.hissSource,
      ]) {
        try {
          node.stop();
        } catch {
          // Ja parado
        }
      }
      for (const node of Object.values(texture) as AudioNode[]) {
        try {
          node.disconnect();
        } catch {
          // Ignora erro ao desconectar no dispose
        }
      }
    }

    const meter = this.meter;
    this.meter = null;
    if (meter) {
      if (meter.timer !== null) clearInterval(meter.timer);
      for (const node of [meter.highPass, meter.shelf, meter.analyser, meter.sink]) {
        try {
          node.disconnect();
        } catch {
          // Ja desconectado
        }
      }
    }
    for (const layer of this.rainLayers.values()) {
      try {
        layer.source?.stop();
      } catch {
        // Ja parado
      }
      for (const node of [layer.source, layer.gain]) {
        try {
          node?.disconnect();
        } catch {
          // Ja desconectado
        }
      }
    }
    this.rainLayers.clear();

    const nodesToDisconnect: AudioNode[] = [
      this.bypassGainNode,
      this.activeGainNode,
      this.highPassFilter,
      this.lowShelfFilter,
      this.midPeakingFilter,
      this.highShelfFilter,
      this.lowPassFilter,
      this.waveShaperNode,
      this.dryGainNode,
      this.wetGainNode,
      this.reverbHighPassFilter1,
      this.reverbHighPassFilter2,
      this.convolverNode,
      this.lfoOscillator,
      this.lfoDepthGain,
      this.stereoPannerNode,
      this.limiterNode,
    ];

    try {
      this.sourceNode.disconnect(this.bypassGainNode);
    } catch {
      // Sem conexao ativa
    }
    try {
      this.sourceNode.disconnect(this.activeGainNode);
    } catch {
      // Sem conexao ativa
    }

    for (const node of nodesToDisconnect) {
      try {
        node.disconnect();
      } catch {
        // Ignora erro ao desconectar no dispose
      }
    }

    this.irCache.clear();
  }

  private getOrCreateImpulseBuffer(room: ActiveReverbRoomType): AudioBuffer {
    const cached = this.irCache.get(room);
    if (cached) {
      return cached;
    }
    const created = createImpulseResponseBuffer(this.context, room);
    this.irCache.set(room, created);
    return created;
  }
}

function isOfflineContext(context: BaseAudioContext): boolean {
  return typeof (context as Partial<OfflineAudioContext>).startRendering === 'function';
}

