import { clampAudioSettings, type AudioSettings } from '@slowcore/audio-presets';
import {
  createImpulseResponseBuffer,
  type ActiveReverbRoomType,
} from './impulseResponse.js';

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
  };
}

function setAudioParam(param: AudioParam, value: number, currentTime: number): void {
  param.value = value;
  if (typeof param.setValueAtTime === 'function') {
    param.setValueAtTime(value, currentTime);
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
  private currentParameters: AudioGraphParameters;
  private lastSaturationAmount = -1;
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
  }

  applySettings(rawSettings: Partial<AudioSettings>): AudioGraphParameters {
    const params = computeGraphParameters(rawSettings);
    this.currentParameters = params;

    if (this.disposed) {
      return params;
    }

    const now = Number.isFinite(this.context.currentTime) ? this.context.currentTime : 0;
    const { settings } = params;

    setAudioParam(this.bypassGainNode.gain, params.bypassGain, now);
    setAudioParam(this.activeGainNode.gain, params.activeGain, now);

    setAudioParam(this.highPassFilter.frequency, settings.highPassHz, now);
    setAudioParam(this.lowShelfFilter.gain, settings.bassBoostDb, now);
    setAudioParam(this.midPeakingFilter.gain, settings.midGainDb, now);
    setAudioParam(this.highShelfFilter.gain, settings.trebleGainDb, now);
    setAudioParam(this.lowPassFilter.frequency, settings.lowPassHz, now);
    setAudioParam(this.lowPassFilter.Q, params.lowPassQ, now);

    const effectiveSaturation = params.saturationActive ? settings.saturation : 0;
    if (effectiveSaturation !== this.lastSaturationAmount) {
      this.lastSaturationAmount = effectiveSaturation;
      this.waveShaperNode.curve = createSaturationCurve(effectiveSaturation);
    }

    setAudioParam(this.dryGainNode.gain, params.dryGain, now);
    setAudioParam(this.wetGainNode.gain, params.wetGain, now);

    if (params.reverbActive && settings.reverbRoom !== 'none') {
      const irBuffer = this.getOrCreateImpulseBuffer(settings.reverbRoom);
      if (this.convolverNode.buffer !== irBuffer) {
        this.convolverNode.buffer = irBuffer;
      }
    }

    setAudioParam(this.lfoOscillator.frequency, settings.pan8dRateHz, now);
    setAudioParam(this.lfoDepthGain.gain, params.pan8dDepth, now);

    return params;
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
