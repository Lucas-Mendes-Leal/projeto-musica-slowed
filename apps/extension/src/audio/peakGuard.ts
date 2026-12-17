/**
 * Trava de pico no fim da cadeia (pendência 18.P1).
 *
 * O `DynamicsCompressorNode` usado como limitador não segura picos: ele tem ataque, razão
 * finita e ganho automático (~+0,4 dB). Medido no Chrome, várias misturas saíam acima de
 * 0 dBFS (até +1,9 dBFS), o que o aparelho corta como distorção.
 *
 * O estágio final agora é: compressor (limiar -4 dBFS, joelho 0, razão 20, sem o ganho
 * automático) → trava fixa (WaveShaper, sem sobreamostragem, sem atraso):
 * - abaixo de -3 dBFS o som passa **idêntico** (a curva é a reta y = x);
 * - acima, arredonda suavemente (tanh) e nunca passa do teto de -1,5 dBFS.
 * Juntos deixam o pico verdadeiro (entre as amostras) abaixo de -1 dBTP em todas as
 * misturas, também com entrada 12 dB alta demais (medido no Chrome, referência N1.2).
 * Sobreamostrar a curva (4x) foi testado e é pior: o filtro de volta passa do teto.
 * Um ganho de 1/4 antes da curva deixa entrar até +12 dBFS sem bater no fim da curva.
 */
export const PEAK_GUARD_CONFIG = {
  kneeDb: -3,
  ceilingDb: -1.5,
  /** Quanto a entrada pode passar de 0 dBFS (4 = +12 dB) antes de ficar presa no teto. */
  inputRange: 4,
  curveLength: 8193,
  oversample: 'none' as OverSampleType,
} as const;

const dbToLinear = (db: number) => Math.pow(10, db / 20);

/**
 * Trava da soma no crossfade do Arquivo Local: cada faixa já sai travada em -1,5 dBFS,
 * então esta só começa logo acima disso (uma faixa sozinha passa idêntica) e só age
 * quando as duas faixas somadas passam do ponto.
 */
export const CROSSFADE_GUARD_CONFIG = { kneeDb: -1.45, ceilingDb: -1.1 } as const;

/** A curva da trava aplicada a um valor (mesma conta da tabela do WaveShaper). */
export function peakGuardValue(
  x: number,
  kneeDb: number = PEAK_GUARD_CONFIG.kneeDb,
  ceilingDb: number = PEAK_GUARD_CONFIG.ceilingDb,
): number {
  const knee = dbToLinear(kneeDb);
  const ceiling = dbToLinear(ceilingDb);
  const a = Math.abs(x);
  if (a <= knee) return x;
  const span = ceiling - knee;
  const y = knee + span * Math.tanh((a - knee) / span);
  return x < 0 ? -y : y;
}

const curveCache = new Map<string, Float32Array<ArrayBuffer>>();

/** Tabela do WaveShaper: entrada de -1 a 1 = sinal de -inputRange a +inputRange. */
export function createPeakGuardCurve(
  kneeDb: number = PEAK_GUARD_CONFIG.kneeDb,
  ceilingDb: number = PEAK_GUARD_CONFIG.ceilingDb,
): Float32Array<ArrayBuffer> {
  const key = `${kneeDb}/${ceilingDb}`;
  const cached = curveCache.get(key);
  if (cached) return cached;
  const { curveLength, inputRange } = PEAK_GUARD_CONFIG;
  const curve = new Float32Array(curveLength);
  const middle = (curveLength - 1) / 2;
  for (let i = 0; i < curveLength; i++) {
    curve[i] = peakGuardValue(((i - middle) / middle) * inputRange, kneeDb, ceilingDb);
  }
  curveCache.set(key, curve);
  return curve;
}

/**
 * Compressor do fim da cadeia, usado como limitador (com 6 ms de antecipação no Chromium).
 * Joelho 0 e razão máxima (20) para segurar a maior parte do pico de forma suave; a trava
 * acima só pega o resto.
 */
export const LIMITER_CONFIG = {
  threshold: -4,
  knee: 0,
  ratio: 20,
  attack: 0.001,
  release: 0.15,
} as const;

/**
 * Ganho automático que o `DynamicsCompressorNode` do Chromium soma por conta própria
 * (DynamicsCompressorKernel: curva em 0 dBFS elevada a 0,6). Com joelho 0, a curva em
 * 0 dBFS é limiar × (1 − 1/razão). Desfazemos esse ganho logo depois, senão ele empurra o
 * pico de volta para cima.
 */
export function compressorMakeupDb(
  threshold: number = LIMITER_CONFIG.threshold,
  ratio: number = LIMITER_CONFIG.ratio,
): number {
  const curveAtFullScaleDb = threshold * (1 - 1 / ratio);
  return -0.6 * curveAtFullScaleDb;
}

export interface PeakGuardNodes {
  /** Entrada do estágio final (o compressor). */
  readonly input: DynamicsCompressorNode;
  /** Ganho que desfaz o ganho automático do compressor e já divide por `inputRange`. */
  readonly trim: GainNode;
  readonly output: WaveShaperNode;
}

/** Estágio final de proteção: compressor → ajuste de ganho → trava de pico. */
export function createPeakGuard(context: BaseAudioContext): PeakGuardNodes {
  const now = Number.isFinite(context.currentTime) ? context.currentTime : 0;
  const set = (param: AudioParam, value: number) => {
    param.value = value;
    param.setValueAtTime?.(value, now);
  };
  const input = context.createDynamicsCompressor();
  set(input.threshold, LIMITER_CONFIG.threshold);
  set(input.knee, LIMITER_CONFIG.knee);
  set(input.ratio, LIMITER_CONFIG.ratio);
  set(input.attack, LIMITER_CONFIG.attack);
  set(input.release, LIMITER_CONFIG.release);
  const trim = context.createGain();
  set(trim.gain, Math.pow(10, -compressorMakeupDb() / 20) / PEAK_GUARD_CONFIG.inputRange);
  const output = context.createWaveShaper();
  output.curve = createPeakGuardCurve();
  output.oversample = PEAK_GUARD_CONFIG.oversample;
  input.connect(trim);
  trim.connect(output);
  return { input, trim, output };
}

export interface CrossfadeGuardNodes {
  readonly input: GainNode;
  readonly output: WaveShaperNode;
}

/** Trava da soma do crossfade (sem compressor: cada faixa já foi limitada). */
export function createCrossfadeGuard(context: BaseAudioContext): CrossfadeGuardNodes {
  const input = context.createGain();
  const gain = 1 / PEAK_GUARD_CONFIG.inputRange;
  input.gain.value = gain;
  input.gain.setValueAtTime?.(gain, Number.isFinite(context.currentTime) ? context.currentTime : 0);
  const output = context.createWaveShaper();
  output.curve = createPeakGuardCurve(CROSSFADE_GUARD_CONFIG.kneeDb, CROSSFADE_GUARD_CONFIG.ceilingDb);
  output.oversample = 'none';
  input.connect(output);
  return { input, output };
}
