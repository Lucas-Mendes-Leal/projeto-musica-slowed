// N4.8c — o pico verdadeiro (entre as amostras) do motor nativo com sons agressivos, em todas as combinações
// de efeito da N1 (presets e misturas de 1 e 2 ambientes). "real": o que o app pode receber de um arquivo
// (amostras até 0 dBFS); os outros passam disso e são só teoria.
// Mede cada som duas vezes: sem a trava extra de pico verdadeiro, como o motor web (`engine_tests --peaks`), e com
// ela, como o app nativo toca (`--peaks-guard`). Roda em prioridade baixa e guarda cada parte em data/audio-reference/stress/, para
// poder parar e continuar (apague a pasta para medir de novo). Resumo: reference/true-peak-stress.json.
// Uso: node scripts/true-peak-stress.mjs --exe <engine_tests> --stages <pasta stages do Chrome> [--jobs 2]
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { encodeWavFloat32, generateSignal, integratedLoudness, truePeakDb } from '../dist/index.js';

os.setPriority(os.constants.priority.PRIORITY_LOW); // os programas abertos daqui herdam
const pkg = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const root = resolve(pkg, '../..');
const work = join(root, 'data', 'audio-reference', 'stress');
const arg = (name, fallback) => {
  const i = process.argv.indexOf(`--${name}`);
  return i > 0 ? process.argv[i + 1] : fallback;
};
const exe = arg('exe'), stages = arg('stages');
const jobs = Number(arg('jobs', '2'));
if (!exe || !stages) {
  console.error('Uso: node scripts/true-peak-stress.mjs --exe <engine_tests> --stages <pasta stages do Chrome>');
  process.exit(1);
}
const LIMIT = -1;
const RATE = 44100;
const FRAMES = 12 * RATE; // o tamanho dos sinais "music" da N1

const samplePeak = (ch) => ch.reduce((m, x) => x.reduce((a, v) => Math.max(a, Math.abs(v)), m), 0);
const gain = (ch, g) => ch.map((x) => x.map((v) => v * g));
/** O sinal da N1 repetido até 12 s, com o pico das amostras em 0 dBFS. */
const full = (id) => {
  const ch = generateSignal(id, RATE).channels.map((x) => Float32Array.from({ length: FRAMES }, (_, i) => x[i % x.length]));
  return gain(ch, 1 / samplePeak(ch));
};
/** 12 dB a mais e cortado em 0 dBFS: pior que qualquer música "esmagada" de verdade. */
const crushed = (id) => gain(full(id), 4).map((x) => x.map((v) => Math.max(-1, Math.min(1, v))));
/** Um quarto da taxa, com as amostras longe do topo da onda: o pico fica 3 dB acima delas. */
const between = () => [0, 1].map(() => Float32Array.from({ length: FRAMES }, (_, i) => (i % 4 < 2 ? 1 : -1)));
const signals = [
  { id: 'drums-0', label: 'Bateria no máximo do arquivo', real: true, make: () => full('drums') },
  { id: 'drums-crushed', label: 'Bateria esmagada no máximo', real: true, make: () => crushed('drums') },
  { id: 'music-crushed', label: 'Música esmagada no máximo', real: true, make: () => crushed('music') },
  { id: 'noise-crushed', label: 'Ruído esmagado no máximo', real: true, make: () => crushed('pink-noise') },
  { id: 'between', label: 'Tom agudo feito para enganar o medidor', real: true, make: between },
  { id: 'drums-6', label: 'Bateria, 2 vezes acima do máximo', real: false, make: () => gain(full('drums'), 2) },
  { id: 'drums-12', label: 'Bateria, 4 vezes acima do máximo', real: false, make: () => gain(full('drums'), 4) },
  { id: 'noise-12', label: 'Ruído, 4 vezes acima do máximo', real: false, make: () => gain(full('pink-noise'), 4) },
];

const [header, ...lines] = readFileSync(join(pkg, 'reference/full-settings.tsv'), 'utf8').split(/\r?\n/).filter(Boolean);
const lufsAt = header.split('\t').indexOf('musicLufs');
/** Uma linha por combinação de efeito (as do sinal "music" a 44,1 kHz; o Normal não tem limitador). */
const combos = lines.map((l) => l.split('\t')).filter((c) => /^44100\/(?!normal\/).*\/music$/.test(c[0]));

const round = (v) => Math.round(v * 1000) / 1000;
const queue = [];
for (const s of signals) {
  const dir = join(work, s.id);
  mkdirSync(join(dir, '44100'), { recursive: true });
  const ch = s.make();
  const lufs = integratedLoudness(ch, RATE);
  s.input = { samplePeakDb: round(20 * Math.log10(samplePeak(ch))), truePeakDb: round(truePeakDb(ch)), lufs: round(lufs) };
  writeFileSync(join(dir, '44100', 'music.wav'), encodeWavFloat32(ch, RATE));
  // a chuva acompanha o volume da música: com o volume deste sinal
  s.tsv = [header, ...combos.map((c) => c.map((v, i) => (i === lufsAt && v !== '-' ? String(lufs) : v)).join('\t'))].join('\n') + '\n';
  for (let i = 0; i < jobs; i++) queue.push({ s, dir, shard: i });
}

/** `engine_tests --peaks` ou `--peaks-guard` numa parte das combinações: { chave: [pico verdadeiro, pico das amostras] }. */
function peaks(mode, tsv, dir, shard) {
  return new Promise((ok, fail) => {
    const child = spawn(exe, [mode, tsv, stages, dir, shard], { stdio: ['ignore', 'pipe', 'inherit'] });
    let text = '';
    child.stdout.on('data', (d) => { text += d; });
    child.on('error', fail);
    child.on('close', (code) => {
      const out = {};
      const rows = text.trim().split(/\r?\n/).map((l) => l.split('\t'));
      const end = rows.pop();
      for (const [key, tp, sp] of rows) out[key.split('/')[1]] = [Number(tp), Number(sp)];
      if (code !== 0 || end?.[0] !== 'fim' || Number(end[1]) !== rows.length) fail(new Error(`${dir} ${shard}: saída incompleta (código ${code})`));
      else ok(out);
    });
  });
}

const started = Date.now();
async function part({ s, dir, shard }) {
  const tsv = join(dir, `full-${shard}.tsv`);
  writeFileSync(tsv, s.tsv);
  for (const [field, mode, name] of [['web', '--peaks', 'peaks'], ['guard', '--peaks-guard', 'guard']]) {
    const file = join(dir, `${name}-${shard}-${jobs}.json`);
    if (!existsSync(file)) writeFileSync(file, JSON.stringify(await peaks(mode, tsv, dir, `${shard}/${jobs}`)));
    s[field] = { ...s[field], ...JSON.parse(readFileSync(file, 'utf8')) };
  }
  console.log(`${s.id} ${shard + 1}/${jobs} (${Math.round((Date.now() - started) / 1000)} s)`);
}
await Promise.all(Array.from({ length: jobs }, async () => {
  for (let next = queue.shift(); next; next = queue.shift()) await part(next);
}));

const summary = (list) => {
  const keys = Object.keys(list);
  if (keys.length !== combos.length) throw new Error(`${keys.length} combinações medidas, esperado ${combos.length}`);
  const worst = keys.reduce((a, b) => (list[b][0] > list[a][0] ? b : a));
  return { worstDbtp: round(list[worst][0]), worst, worstSampleDbfs: round(Math.max(...keys.map((k) => list[k][1]))), over: keys.filter((k) => list[k][0] > LIMIT).length, overZero: keys.filter((k) => list[k][0] > 0).length };
};
const result = {
  description: 'N4.8c: pico verdadeiro (dBTP) do caminho dos efeitos do motor nativo com sons agressivos, em todas as combinações de efeito da N1 (44,1 kHz). over = combinações acima de -1 dBTP; overZero = acima de 0 dBTP. web = sem a trava extra, igual ao motor web; guard = com a trava extra de pico verdadeiro, como o app nativo toca.',
  limitDbtp: LIMIT,
  combinations: combos.length,
  signals: signals.map((s) => ({ id: s.id, label: s.label, real: s.real, input: s.input, web: summary(s.web), guard: summary(s.guard) })),
};
writeFileSync(join(pkg, 'reference/true-peak-stress.json'), `${JSON.stringify(result, null, 1)}\n`);
console.table(result.signals.map((s) => ({ sinal: s.id, entra: s.input.truePeakDb, web: s.web.worstDbtp, 'web > -1': s.web.over, 'web > 0': s.web.overZero, pior: s.web.worst, trava: s.guard.worstDbtp, 'trava > -1': s.guard.over })));
