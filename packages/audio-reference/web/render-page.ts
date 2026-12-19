/**
 * Página da N1.2: roda o MESMO renderizador offline da extensão (offlineRenderer.ts +
 * audioGraph.ts) dentro do Chrome sem tela, com os sinais de teste, e devolve cada
 * resultado para o script do Node por HTTP. Não normaliza: guarda a saída do jeito que o
 * motor entrega (é o que o player toca).
 */
import { renderAudioOffline } from '../../../apps/extension/src/audio/offlineRenderer';
import {
  EQ_FREQUENCIES,
  PAN_8D_DEPTH,
  computeGraphParameters,
  createSaturationCurve,
} from '../../../apps/extension/src/audio/audioGraph';
import {
  TEXTURE_CONFIG,
  createStereoBuffer,
  generateHissSamples,
} from '../../../apps/extension/src/audio/textureNoise';
import {
  createImpulseResponseBuffer,
  generateImpulseResponseChannels,
  type ActiveReverbRoomType,
} from '../../../apps/extension/src/audio/impulseResponse';
import { loadRainTexture, setRainTextureUrlResolver } from '../../../apps/extension/src/audio/rainTextures';
import { createCrossfadeGuard, createPeakGuard } from '../../../apps/extension/src/audio/peakGuard';
import { generateSignal, type TestSignalId } from '../src/signals';
import type { AudioSettings } from '@slowcore/audio-presets';

interface Job {
  key: string;
  signal: TestSignalId;
  sampleRate: number;
  settings?: Partial<AudioSettings>;
  /** Etapa isolada (N4.2 em diante): um nó sozinho em vez da cadeia toda. */
  stage?: 'speed' | 'filters' | 'saturation' | 'ir' | 'convolver' | 'reverb' | 'pan8d' | 'tape' | 'hiss' | 'meter' | 'limiter' | 'crossfade' | 'master' | 'texture';
  params?: Record<string, number | string>;
  /** Silêncio somado depois do sinal (N4.8a), para a fonte não acabar antes da cauda. */
  padSeconds?: number;
}

interface FilterParams {
  hp: number;
  lp: number;
  bass: number;
  mid: number;
  treble: number;
}

/**
 * N4.3: só os 5 BiquadFilterNode do motor web, configurados como o AudioGraphController faz
 * (mesmas constantes e a mesma correção dos ajustes por computeGraphParameters), em 1x.
 */
/** N4.5a: a resposta ao impulso da sala, gerada aqui no Chrome (sem normalizar). */
function renderImpulseResponse(sampleRate: number, room: ActiveReverbRoomType): AudioBuffer {
  const [left, right] = generateImpulseResponseChannels(room, sampleRate);
  const out = new AudioBuffer({ length: left.length, numberOfChannels: 2, sampleRate });
  out.getChannelData(0).set(left);
  out.getChannelData(1).set(right);
  return out;
}

/**
 * N4.7a: só o estágio final do motor web (createPeakGuard: compressor → ganho → trava de pico), com a
 * entrada multiplicada por `gain` (um GainNode) para passar do limite.
 */
async function renderLimiterStage(input: AudioBuffer, gain: number): Promise<AudioBuffer> {
  const ctx = new OfflineAudioContext(2, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const pre = ctx.createGain();
  pre.gain.value = gain;
  const guard = createPeakGuard(ctx);
  source.connect(pre);
  pre.connect(guard.input);
  guard.output.connect(ctx.destination);
  source.start(0);
  return ctx.startRendering();
}

/**
 * N4.7c1: só a trava do volume geral do tocador do Arquivo Local (createCrossfadeGuard: ganho de 1/4 →
 * WaveShaper com joelho −1,45 e teto −1,1 dBFS), com o sinal multiplicado por `gain` antes.
 */
async function renderMasterStage(input: AudioBuffer, gain: number): Promise<AudioBuffer> {
  const ctx = new OfflineAudioContext(2, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const pre = ctx.createGain();
  pre.gain.value = gain;
  const guard = createCrossfadeGuard(ctx);
  source.connect(pre);
  pre.connect(guard.input);
  guard.output.connect(ctx.destination);
  source.start(0);
  return ctx.startRendering();
}

/**
 * N4.7c2: a passagem suave do tocador do Arquivo Local (checkCrossfadeTrigger), só a mistura: a faixa A
 * toca inteira; `fade` segundos antes do fim dela a faixa B começa, o volume de A desce em linha reta de 1
 * a 0 e o de B sobe de 0 a 1 (linearRampToValueAtTime), e a soma passa pela trava do volume geral. As duas
 * faixas sem efeito (o motor de cada uma já foi conferido), multiplicadas por `gain` antes.
 */
async function renderCrossfadeStage(a: AudioBuffer, nextId: string, fade: number, gain: number): Promise<AudioBuffer> {
  const rate = a.sampleRate;
  const s = generateSignal(nextId as TestSignalId, rate);
  const fadeFrames = Math.round(fade * rate);
  const startFrame = a.length - fadeFrames;
  const ctx = new OfflineAudioContext(2, startFrame + s.channels[0].length, rate);
  const b = ctx.createBuffer(2, s.channels[0].length, rate);
  b.copyToChannel(s.channels[0], 0);
  b.copyToChannel(s.channels[1], 1);
  const guard = createCrossfadeGuard(ctx);
  guard.output.connect(ctx.destination);
  const t0 = startFrame / rate;
  const t1 = (startFrame + fadeFrames) / rate;
  const deck = (buffer: AudioBuffer, from: number, to: number, start: number) => {
    const source = ctx.createBufferSource();
    source.buffer = buffer;
    const pre = ctx.createGain();
    pre.gain.value = gain;
    const deckGain = ctx.createGain();
    deckGain.gain.value = from;
    deckGain.gain.setValueAtTime(from, t0);
    deckGain.gain.linearRampToValueAtTime(to, t1);
    source.connect(pre);
    pre.connect(deckGain);
    deckGain.connect(guard.input);
    source.start(start);
  };
  deck(a, 1, 0, 0);
  deck(b, 0, 1, t0);
  return ctx.startRendering();
}

/**
 * N4.6c: o que o AnalyserNode do medidor de chuva recebe (ensureLoudnessMeter): passa-alta 38 Hz (Q 0,5),
 * prateleira de agudos +4 dB em 1,5 kHz e a mistura dos 2 lados em mono (o destino de 1 canal faz a
 * mesma mistura "speakers" que o analisador).
 */
async function renderMeterStage(input: AudioBuffer): Promise<AudioBuffer> {
  const ctx = new OfflineAudioContext(1, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const highPass = ctx.createBiquadFilter();
  highPass.type = 'highpass';
  highPass.frequency.value = 38;
  highPass.Q.value = 0.5;
  const shelf = ctx.createBiquadFilter();
  shelf.type = 'highshelf';
  shelf.frequency.value = 1500;
  shelf.gain.value = 4;
  source.connect(highPass);
  highPass.connect(shelf);
  shelf.connect(ctx.destination);
  source.start(0);
  return ctx.startRendering();
}

/** N4.6b: o wow/flutter do motor web (createTextureNodes): DelayNode de 12 ms ondulando com 2 osciladores. */
async function renderTapeStage(input: AudioBuffer, wow: number): Promise<AudioBuffer> {
  const ctx = new OfflineAudioContext(2, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const delay = ctx.createDelay(0.05);
  delay.delayTime.value = TEXTURE_CONFIG.wowBaseDelaySeconds;
  const wowOscillator = ctx.createOscillator();
  wowOscillator.frequency.value = TEXTURE_CONFIG.wowRateHz;
  const wowDepth = ctx.createGain();
  wowDepth.gain.value = wow * TEXTURE_CONFIG.wowDepthSeconds;
  const flutterOscillator = ctx.createOscillator();
  flutterOscillator.frequency.value = TEXTURE_CONFIG.flutterRateHz;
  const flutterDepth = ctx.createGain();
  flutterDepth.gain.value = wow * TEXTURE_CONFIG.flutterDepthSeconds;
  wowOscillator.connect(wowDepth);
  wowDepth.connect(delay.delayTime);
  flutterOscillator.connect(flutterDepth);
  flutterDepth.connect(delay.delayTime);
  source.connect(delay);
  delay.connect(ctx.destination);
  for (const node of [wowOscillator, flutterOscillator, source]) node.start(0);
  return ctx.startRendering();
}

/** N4.6b: o chiado de fita do motor web, sozinho (loop de 8 s → passa-alta → passa-baixa → ganho). */
async function renderHissStage(length: number, sampleRate: number, level: number): Promise<AudioBuffer> {
  const ctx = new OfflineAudioContext(2, length, sampleRate);
  const hiss = ctx.createBufferSource();
  hiss.buffer = createStereoBuffer(ctx, generateHissSamples(Math.max(1, Math.round(sampleRate * TEXTURE_CONFIG.loopSeconds))));
  hiss.loop = true;
  const highPass = ctx.createBiquadFilter();
  highPass.type = 'highpass';
  highPass.frequency.value = TEXTURE_CONFIG.tapeHissHighPassHz;
  const lowPass = ctx.createBiquadFilter();
  lowPass.type = 'lowpass';
  lowPass.frequency.value = TEXTURE_CONFIG.tapeHissLowPassHz;
  const gain = ctx.createGain();
  gain.gain.value = level * TEXTURE_CONFIG.tapeHissMaxGain;
  hiss.connect(highPass);
  highPass.connect(lowPass);
  lowPass.connect(gain);
  gain.connect(ctx.destination);
  hiss.start(0);
  return ctx.startRendering();
}

/** N4.6a: o 8D do motor web (audioGraph.ts): oscilador senoidal → ganho 0,85 → pan do StereoPannerNode. */
async function renderPan8dStage(input: AudioBuffer, rateHz: number): Promise<AudioBuffer> {
  const ctx = new OfflineAudioContext(2, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const panner = ctx.createStereoPanner();
  const lfo = ctx.createOscillator();
  lfo.type = 'sine';
  lfo.frequency.value = rateHz;
  const depth = ctx.createGain();
  depth.gain.value = PAN_8D_DEPTH;
  lfo.connect(depth);
  depth.connect(panner.pan);
  source.connect(panner);
  panner.connect(ctx.destination);
  lfo.start(0);
  source.start(0);
  return ctx.startRendering();
}

/** N4.5b: o caminho do reverb do motor web (audioGraph.ts): seco × cos, molhado × sin → 2 passa-altas → convolução. */
async function renderReverbStage(input: AudioBuffer, room: ActiveReverbRoomType, wet: number): Promise<AudioBuffer> {
  const ctx = new OfflineAudioContext(2, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const angle = wet * Math.PI * 0.5;
  const dry = new GainNode(ctx, { gain: Math.cos(angle) });
  const wetGain = new GainNode(ctx, { gain: Math.sin(angle) });
  const hp1 = new BiquadFilterNode(ctx, { type: 'highpass', frequency: EQ_FREQUENCIES.reverbHighPassHz, Q: EQ_FREQUENCIES.reverbHighPassQ });
  const hp2 = new BiquadFilterNode(ctx, { type: 'highpass', frequency: EQ_FREQUENCIES.reverbHighPassHz, Q: EQ_FREQUENCIES.reverbHighPassQ });
  const convolver = ctx.createConvolver();
  convolver.buffer = createImpulseResponseBuffer(ctx, room);
  source.connect(dry);
  dry.connect(ctx.destination);
  source.connect(wetGain);
  wetGain.connect(hp1);
  hp1.connect(hp2);
  hp2.connect(convolver);
  convolver.connect(ctx.destination);
  source.start(0);
  return ctx.startRendering();
}

/** N4.5: só o ConvolverNode do motor web (mesma resposta ao impulso, normalize = true). */
async function renderConvolverStage(input: AudioBuffer, room: ActiveReverbRoomType): Promise<AudioBuffer> {
  const ctx = new OfflineAudioContext(2, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const convolver = ctx.createConvolver();
  convolver.buffer = createImpulseResponseBuffer(ctx, room);
  source.connect(convolver);
  convolver.connect(ctx.destination);
  source.start(0);
  return ctx.startRendering();
}

/** N4.4: só o WaveShaperNode do motor web (mesma curva, oversample 2x), em 1x. */
async function renderSaturationStage(input: AudioBuffer, amount: number): Promise<AudioBuffer> {
  const { settings } = computeGraphParameters({ enabled: true, presetId: 'custom', saturation: amount });
  const ctx = new OfflineAudioContext(2, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const shaper = ctx.createWaveShaper();
  shaper.curve = createSaturationCurve(settings.saturation);
  shaper.oversample = '2x';
  source.connect(shaper);
  shaper.connect(ctx.destination);
  source.start(0);
  return ctx.startRendering();
}

async function renderFiltersStage(input: AudioBuffer, f: FilterParams): Promise<AudioBuffer> {
  const { settings, lowPassQ } = computeGraphParameters({
    enabled: true,
    presetId: 'custom',
    highPassHz: f.hp,
    lowPassHz: f.lp,
    bassBoostDb: f.bass,
    midGainDb: f.mid,
    trebleGainDb: f.treble,
  });
  const ctx = new OfflineAudioContext(2, input.length, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  const biquad = (type: BiquadFilterType, frequency: number, q: number | null, gain: number | null): BiquadFilterNode => {
    const node = ctx.createBiquadFilter();
    node.type = type;
    node.frequency.setValueAtTime(frequency, 0);
    if (q !== null) node.Q.setValueAtTime(q, 0);
    if (gain !== null) node.gain.setValueAtTime(gain, 0);
    return node;
  };
  const chain = [
    biquad('highpass', settings.highPassHz, EQ_FREQUENCIES.highPassQ, null),
    biquad('lowshelf', EQ_FREQUENCIES.lowShelfHz, null, settings.bassBoostDb),
    biquad('peaking', EQ_FREQUENCIES.midPeakingHz, EQ_FREQUENCIES.midQ, settings.midGainDb),
    biquad('highshelf', EQ_FREQUENCIES.highShelfHz, null, settings.trebleGainDb),
    biquad('lowpass', settings.lowPassHz, lowPassQ, null),
  ];
  let last: AudioNode = source;
  for (const node of chain) {
    last.connect(node);
    last = node;
  }
  last.connect(ctx.destination);
  source.start(0);
  return ctx.startRendering();
}

/**
 * N4.2: só o AudioBufferSourceNode, com playbackRate + detune como o motor web usa (velocidade e
 * tom juntos, "varispeed"). A saída tem espaço de sobra no fim, para mostrar onde o som acaba.
 */
async function renderSpeedStage(input: AudioBuffer, speed: number, cents: number): Promise<AudioBuffer> {
  const rate = speed * Math.pow(2, cents / 1200);
  const frames = Math.ceil(input.length / rate) + 256;
  const ctx = new OfflineAudioContext(2, frames, input.sampleRate);
  const source = ctx.createBufferSource();
  source.buffer = input;
  source.playbackRate.value = speed;
  source.detune.value = cents;
  source.connect(ctx.destination);
  source.start(0);
  return ctx.startRendering();
}

const textureUrl = (path: string) => `/${path}`;
setRainTextureUrlResolver(textureUrl);

/**
 * N4.8a: o loop de chuva como o Chrome decodifica (decodeAudioData já converte para a taxa do contexto).
 * O teste da cadeia inteira usa este, para comparar o motor e não o decodificador do aparelho.
 */
async function renderTextureStage(rate: number, kind: 'rain' | 'storm'): Promise<AudioBuffer> {
  // o motor web guarda o loop na taxa em que decodificou primeiro: aqui cada taxa é decodificada de novo, e
  // as gravações seguintes também não herdam a desta etapa
  setRainTextureUrlResolver(textureUrl);
  const buffer = await loadRainTexture(new OfflineAudioContext(2, 1, rate), kind);
  setRainTextureUrlResolver(textureUrl);
  if (!buffer) throw new Error(`não deu para decodificar a textura ${kind}`);
  if (buffer.sampleRate !== rate) throw new Error(`textura ${kind} em ${buffer.sampleRate} Hz, esperado ${rate}`);
  return buffer;
}

async function run(): Promise<void> {
  const jobs = (await (await fetch('/jobs')).json()) as Job[];
  // versão completa do navegador (o userAgent só traz a principal)
  const uaData = (navigator as unknown as { userAgentData?: { getHighEntropyValues(h: string[]): Promise<{ fullVersionList?: { brand: string; version: string }[] }> } }).userAgentData;
  const list = uaData ? (await uaData.getHighEntropyValues(['fullVersionList'])).fullVersionList ?? [] : [];
  const brand =
    list.find((b) => /WebView/.test(b.brand)) ?? list.find((b) => /Chrom|Edge/.test(b.brand) && !/Not/.test(b.brand));
  await fetch('/hello', { method: 'POST', body: brand ? `${brand.brand} ${brand.version}` : navigator.userAgent });
  for (const job of jobs) {
    const s = generateSignal(job.signal, job.sampleRate);
    const padFrames = Math.round((job.padSeconds ?? 0) * job.sampleRate);
    const ctx = new OfflineAudioContext(2, s.channels[0].length + padFrames, job.sampleRate);
    const input = ctx.createBuffer(2, s.channels[0].length + padFrames, job.sampleRate);
    input.copyToChannel(s.channels[0], 0);
    input.copyToChannel(s.channels[1], 1);
    const t0 = performance.now();
    const out =
      job.stage === 'speed' && job.params
        ? await renderSpeedStage(input, Number(job.params.speed ?? 1), Number(job.params.cents ?? 0))
        : job.stage === 'filters' && job.params
          ? await renderFiltersStage(input, job.params as unknown as FilterParams)
          : job.stage === 'saturation' && job.params
            ? await renderSaturationStage(input, Number(job.params.sat ?? 0))
            : job.stage === 'ir' && job.params
              ? renderImpulseResponse(input.sampleRate, job.params.room as ActiveReverbRoomType)
              : job.stage === 'convolver' && job.params
                ? await renderConvolverStage(input, job.params.room as ActiveReverbRoomType)
                : job.stage === 'reverb' && job.params
                  ? await renderReverbStage(input, job.params.room as ActiveReverbRoomType, Number(job.params.wet))
                  : job.stage === 'pan8d' && job.params
                    ? await renderPan8dStage(input, Number(job.params.rate))
                    : job.stage === 'tape' && job.params
                      ? await renderTapeStage(input, Number(job.params.wow))
                      : job.stage === 'hiss' && job.params
                        ? await renderHissStage(input.length, input.sampleRate, Number(job.params.level))
                        : job.stage === 'meter'
                          ? await renderMeterStage(input)
                        : job.stage === 'limiter' && job.params
                          ? await renderLimiterStage(input, Number(job.params.gain))
                        : job.stage === 'crossfade' && job.params
                          ? await renderCrossfadeStage(input, String(job.params.next), Number(job.params.fade), Number(job.params.gain))
                        : job.stage === 'master' && job.params
                          ? await renderMasterStage(input, Number(job.params.gain))
                        : job.stage === 'texture' && job.params
                          ? await renderTextureStage(job.sampleRate, String(job.params.kind) as 'rain' | 'storm')
          : (await renderAudioOffline(input, { ...job.settings, enabled: true }, { normalize: false })).renderedBuffer;
    const ms = performance.now() - t0;
    const l = out.getChannelData(0);
    const r = out.numberOfChannels > 1 ? out.getChannelData(1) : l;
    const inter = new Float32Array(l.length * 2);
    for (let i = 0; i < l.length; i++) {
      inter[2 * i] = l[i] ?? 0;
      inter[2 * i + 1] = r[i] ?? 0;
    }
    await fetch(`/result?key=${encodeURIComponent(job.key)}&ms=${ms.toFixed(1)}&rate=${out.sampleRate}`, {
      method: 'POST',
      body: inter.buffer,
    });
  }
  await fetch('/done', { method: 'POST' });
}

run().catch((e: unknown) => {
  void fetch('/error', { method: 'POST', body: String(e instanceof Error ? e.stack ?? e.message : e) });
});
