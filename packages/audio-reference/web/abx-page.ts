/**
 * N4.8d: a página do teste cego. O som antigo sai do motor real da extensão (`renderAudioOffline`), aqui no
 * Chrome; o novo, do motor C++ do app nativo, que o servidor local (`scripts/abx.mjs`) roda no PC com os mesmos
 * ajustes e a mesma entrada. Os dois saem alinhados e com o mesmo volume.
 */
import { OFFICIAL_PRESETS, buildPresetCombinations } from '@slowcore/audio-presets';
import { computeGraphParameters } from '../../../apps/extension/src/audio/audioGraph';
import { renderAudioOffline } from '../../../apps/extension/src/audio/offlineRenderer';
import { loadRainTexture, measureLoudnessLufs, setRainTextureUrlResolver } from '../../../apps/extension/src/audio/rainTextures';
import { ABX_ROUNDS, createAbxSession, loopCut, scoreAbx, type AbxSession, type AbxSide } from '../src/abx';
import { integratedLoudness, nullTest } from '../src/meter';
import type { StereoChannels } from '../src/signals';
import { settingsRow } from './settings-row';

type Sound = AbxSide | 'X';

const LOOP_SECONDS = 20;
const PRE_SECONDS = 4; // toca antes do trecho, para o eco já estar cheio
const EDGE_SECONDS = 0.01;
const SWITCH_SECONDS = 0.02;
/** O atraso da trava extra do app nativo (`PeakGuard::kDelayFrames`): os dois sons saem juntos. */
const NATIVE_DELAY_FRAMES = 88;

setRainTextureUrlResolver((path: string) => `/${path}`);

const $ = <T extends HTMLElement>(id: string): T => document.getElementById(id) as T;
const file = $<HTMLInputElement>('arquivo');
const speed = $<HTMLSelectElement>('velocidade');
const ambience = $<HTMLSelectElement>('ambiente');
const start = $<HTMLInputElement>('inicio');
const begin = $<HTMLButtonElement>('comecar');
const combos = buildPresetCombinations();
const labelOf = (id: string) => OFFICIAL_PRESETS.find((p) => p.id === id)?.label ?? id;

let ctx: AudioContext | null = null;
let song: AudioBuffer | null = null;
let sounds: { old: AudioBuffer; native: AudioBuffer; residualDb: number } | null = null;
let session: AbxSession | null = null;
let answers: AbxSide[] = [];
let heard = new Set<Sound>();
let deck: { sources: AudioBufferSourceNode[]; gains: Record<Sound, GainNode> } | null = null;

const say = (text: string, error = false) => {
  $('aviso').textContent = text;
  $('aviso').classList.toggle('erro', error);
};
const clock = (s: number) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
const show = (id: string) => {
  for (const s of ['preparo', 'teste', 'fim']) $(s).hidden = s !== id;
};

function comboNow() {
  return combos.find((c) => c.speedId === speed.value && (c.ambienceId ?? '') === ambience.value);
}
/** Quantos segundos da música viram um segundo de som. */
function speedRate(): number {
  const p = computeGraphParameters(comboNow()?.settings ?? {});
  return p.playbackRate * 2 ** (p.detuneCents / 1200);
}
function refresh() {
  const silent = speed.value === 'normal' && ambience.value === '';
  begin.disabled = !song || silent;
  $('trecho').hidden = !song;
  if (song) {
    start.max = String(Math.max(0, Math.floor(song.duration - LOOP_SECONDS * speedRate() - 1)));
    $('inicio-texto').textContent = clock(Number(start.value));
  }
  if (silent) say('Escolha um efeito: no Normal, os dois apps tocam a própria música, sem mudar nada.');
  else if ($('aviso').textContent?.startsWith('Escolha um efeito')) say('');
}

function audio(): AudioContext {
  if (!ctx) {
    ctx = new AudioContext();
    if (ctx.sampleRate !== 44100 && ctx.sampleRate !== 48000) {
      void ctx.close();
      ctx = new AudioContext({ sampleRate: 48000 });
    }
  }
  return ctx;
}

const stereo = (b: AudioBuffer): StereoChannels => [b.getChannelData(0), b.getChannelData(b.numberOfChannels > 1 ? 1 : 0)];
function interleave([l, r]: StereoChannels): Float32Array<ArrayBuffer> {
  const out = new Float32Array(l.length * 2);
  for (let i = 0; i < l.length; i++) {
    out[2 * i] = l[i] ?? 0;
    out[2 * i + 1] = r[i] ?? 0;
  }
  return out;
}
async function post(path: string, body: BodyInit): Promise<Response> {
  const res = await fetch(path, { method: 'POST', body });
  if (!res.ok) throw new Error(await res.text());
  return res;
}

async function prepare() {
  const combo = comboNow();
  if (!song || !combo) return;
  const rate = song.sampleRate;
  const params = computeGraphParameters(combo.settings);
  const ratio = speedRate();
  const from = Number(start.value);
  const pre = Math.min(PRE_SECONDS, from / ratio);
  const firstFrame = Math.round((from - pre * ratio) * rate);
  const frames = Math.min(song.length - firstFrame, Math.ceil((pre + LOOP_SECONDS) * ratio * rate) + rate);
  const loop = Math.min(LOOP_SECONDS, frames / rate / ratio - pre - 0.1);
  if (loop < 5) throw new Error('A música é curta demais: o teste precisa de pelo menos 5 segundos.');

  const input = new AudioBuffer({ length: frames, numberOfChannels: 2, sampleRate: rate });
  stereo(song).forEach((x, c) => input.getChannelData(c).set(x.subarray(firstFrame, firstFrame + frames)));
  const old = (await renderAudioOffline(input, combo.settings, { normalize: false })).renderedBuffer;

  for (const [kind, level] of [['rain', params.rainLevel], ['storm', params.stormLevel]] as const) {
    if (level <= 0) continue;
    const texture = await loadRainTexture(new OfflineAudioContext(2, 1, rate), kind);
    if (!texture || texture.sampleRate !== rate) throw new Error('Não consegui carregar o som da chuva.');
    await post(`/texture?rate=${rate}&kind=${kind}`, interleave(stereo(texture)));
  }
  const wantsRain = params.rainLevel > 0 || params.stormLevel > 0;
  const row = settingsRow(
    { key: 'abx/song', signal: 'song', rate, frames: old.length, hasWav: false, presetId: combo.speedId, ambiences: combo.ambienceId ? [combo.ambienceId] : [] },
    params,
    wantsRain ? measureLoudnessLufs(stereo(input), rate) : Number.NaN,
  );
  const body = new Blob([row, '\n', interleave(stereo(input))]);
  const raw = new Float32Array(await (await post(`/native?rate=${rate}`, body)).arrayBuffer());
  if (raw.length !== old.length * 2) throw new Error('O motor nativo devolveu um som de outro tamanho.');
  const native: StereoChannels = [new Float32Array(old.length), new Float32Array(old.length)];
  for (let i = 0; i < old.length; i++) {
    native[0][i] = raw[2 * i] ?? 0;
    native[1][i] = raw[2 * i + 1] ?? 0;
  }

  const at = Math.round(pre * rate);
  const length = Math.floor(loop * rate);
  const edge = Math.round(EDGE_SECONDS * rate);
  const a = loopCut(stereo(old), at, length, edge);
  const b = loopCut(native, at + NATIVE_DELAY_FRAMES, length, edge);
  const lufs = [integratedLoudness(a, rate), integratedLoudness(b, rate)] as const;
  if (!lufs.every((v) => Number.isFinite(v) && v > -60)) throw new Error('Esse trecho está quase em silêncio. Escolha outro.');
  const match = 10 ** ((lufs[0] - lufs[1]) / 20);
  for (const x of b) for (let i = 0; i < x.length; i++) x[i] = (x[i] ?? 0) * match;
  const toBuffer = (ch: StereoChannels) => {
    const buffer = new AudioBuffer({ length, numberOfChannels: 2, sampleRate: rate });
    ch.forEach((x, c) => buffer.getChannelData(c).set(x));
    return buffer;
  };
  sounds = { old: toBuffer(a), native: toBuffer(b), residualDb: nullTest(a, b).residualDb };
}

function stopDeck() {
  deck?.sources.forEach((s) => s.stop());
  deck = null;
}

/** Os três sons tocam juntos, em repetição, e só um tem volume: trocar não muda o ponto da música. */
function startDeck() {
  if (!sounds || !session) return;
  stopDeck();
  const out = audio();
  const of = (side: AbxSide) => (side === session!.nativeSide ? sounds!.native : sounds!.old);
  const at = out.currentTime + 0.05;
  const buffers: Record<Sound, AudioBuffer> = { A: of('A'), B: of('B'), X: of(session.x[answers.length] ?? 'A') };
  const gains = {} as Record<Sound, GainNode>;
  const sources = (['A', 'B', 'X'] as const).map((name) => {
    const source = new AudioBufferSourceNode(out, { buffer: buffers[name], loop: true });
    const gain = new GainNode(out, { gain: 0 });
    source.connect(gain).connect(out.destination);
    source.start(at);
    gains[name] = gain;
    return source;
  });
  deck = { sources, gains };
}

/** Sempre cala tudo por um instante antes de tocar o outro: a troca soa igual, seja qual for o X. */
function listen(sound: Sound) {
  if (!deck) return;
  const now = audio().currentTime;
  for (const name of ['A', 'B', 'X'] as const) {
    const g = deck.gains[name].gain;
    g.cancelAndHoldAtTime(now);
    g.linearRampToValueAtTime(0, now + SWITCH_SECONDS);
    if (name === sound) g.linearRampToValueAtTime(1, now + 2 * SWITCH_SECONDS);
    $(`som-${name}`).setAttribute('aria-pressed', String(name === sound));
  }
  heard.add(sound);
  const ready = heard.has('X');
  $<HTMLButtonElement>('e-A').disabled = !ready;
  $<HTMLButtonElement>('e-B').disabled = !ready;
  void setPaused(false);
}

async function setPaused(paused: boolean) {
  await (paused ? audio().suspend() : audio().resume());
  $('pausa').textContent = paused ? 'Continuar' : 'Pausar';
}

function nextRound() {
  heard = new Set();
  $('rodada').textContent = `Rodada ${answers.length + 1} de ${ABX_ROUNDS}`;
  $<HTMLProgressElement>('progresso').value = answers.length;
  startDeck();
  listen('A');
}

async function finish() {
  if (!session || !sounds) return;
  stopDeck();
  const score = scoreAbx(session, answers);
  const combo = comboNow();
  const pct = (score.chance * 100).toLocaleString('pt-BR', { maximumFractionDigits: 1 });
  $('veredito').textContent = score.detected ? 'Você percebeu diferença' : 'Você não percebeu diferença';
  $('placar').textContent = `${score.correct} de ${score.rounds} acertos`;
  $('explica').textContent = score.detected
    ? `Só no palpite, um resultado assim ou melhor sai em ${pct} % das vezes. Anote o que você ouviu de diferente: vamos procurar a causa.`
    : `No palpite, um resultado assim ou melhor sai em ${pct} % das vezes. A partir de 12 acertos, contaria como diferença percebida.`;
  $('detalhes').textContent = `O ${session.nativeSide} era o app nativo. Diferença medida entre os dois sons: ${Number.isFinite(sounds.residualDb) ? `${sounds.residualDb.toFixed(0).replace('-', '−')} dB` : 'nenhuma'}.`;
  show('fim');
  $('veredito').focus();
  try {
    await post('/result', JSON.stringify({ speed: combo?.speedId, ambience: combo?.ambienceId ?? null, correct: score.correct, rounds: score.rounds, residualDb: sounds.residualDb, detected: score.detected }));
    say('Resultado guardado no seu PC, sem o nome da música.');
  } catch {
    say('Não consegui guardar o resultado. Anote os acertos antes de fechar.', true);
  }
}

function answer(side: AbxSide) {
  if ($('teste').hidden || !heard.has('X')) return;
  answers.push(side);
  if (answers.length < ABX_ROUNDS) nextRound();
  else void finish();
}

for (const p of combos.filter((c) => !c.ambienceId)) speed.add(new Option(labelOf(p.speedId), p.speedId));
ambience.add(new Option('Nenhum', ''));
for (const id of new Set(combos.map((c) => c.ambienceId).filter((v): v is NonNullable<typeof v> => !!v))) ambience.add(new Option(labelOf(id), id));
speed.value = 'slowed-reverb';

file.addEventListener('change', async () => {
  song = null;
  refresh();
  const chosen = file.files?.[0];
  if (!chosen) return;
  say('Abrindo a música…');
  try {
    song = await audio().decodeAudioData(await chosen.arrayBuffer());
    refresh();
    start.value = String(Math.floor(Number(start.max) / 3));
    say('');
  } catch {
    say('Não consegui abrir esse arquivo. Tente outra música em MP3, M4A, FLAC ou WAV.', true);
  }
  refresh();
});
for (const el of [speed, ambience, start]) el.addEventListener('input', refresh);
begin.addEventListener('click', async () => {
  begin.disabled = true;
  say('Tocando o trecho pelos dois motores. Leva alguns segundos…');
  try {
    await prepare();
    session = createAbxSession(() => (crypto.getRandomValues(new Uint32Array(1))[0] ?? 0) / 2 ** 32);
    answers = [];
    say('');
    show('teste');
    nextRound();
    $('rodada').focus();
  } catch (e) {
    say(e instanceof Error ? e.message : String(e), true);
  }
  refresh();
});
for (const s of ['A', 'B', 'X'] as const) $(`som-${s}`).addEventListener('click', () => listen(s));
for (const s of ['A', 'B'] as const) $(`e-${s}`).addEventListener('click', () => answer(s));
$('pausa').addEventListener('click', () => void setPaused(audio().state === 'running'));
$('de-novo').addEventListener('click', () => { say(''); show('preparo'); refresh(); });
document.addEventListener('keydown', (e) => {
  if ($('teste').hidden || e.repeat || e.ctrlKey || e.altKey || e.metaKey) return;
  const sound = ({ 1: 'A', 2: 'B', 3: 'X' } as Record<string, Sound>)[e.key];
  if (sound) listen(sound);
  else if (e.key === ' ' && !(e.target instanceof HTMLButtonElement)) {
    e.preventDefault();
    void setPaused(audio().state === 'running');
  }
});
refresh();
