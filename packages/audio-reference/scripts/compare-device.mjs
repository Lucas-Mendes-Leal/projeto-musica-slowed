// N4.8b — a cadeia inteira do motor nativo no celular contra a mesma cadeia no PC, amostra a amostra.
// Roda `engine_tests --dump` nos dois ao mesmo tempo (as 1166 gravações da N1, os mesmos sinais e a mesma
// chuva) e compara o som que chega, sem gravar WAV. O resumo vai para reference/device-vs-pc.json.
// Antes: o executável do PC e o do celular compilados e, no celular, uma pasta com `engine_tests`,
// `full-settings.tsv`, `signals/` e `stages/<taxa>/texture/` (ver packages/audio-reference/README.md).
// Uso: node scripts/compare-device.mjs --pc <engine_tests do PC> --stages <pasta stages do Chrome>
//        [--adb <adb>] [--dir /data/local/tmp/slowcore-n48b] [--shards 3] [--only <trecho>]
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const pkg = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const root = resolve(pkg, '../..');
const arg = (name, fallback) => {
  const i = process.argv.indexOf(`--${name}`);
  return i > 0 ? process.argv[i + 1] : fallback;
};
const adb = arg('adb', 'adb');
const dir = arg('dir', '/data/local/tmp/slowcore-n48b');
const shards = Number(arg('shards', '3'));
const only = arg('only', '');
const pcExe = arg('pc');
const stages = arg('stages');
if (!pcExe || !stages || !/^[\w.+/-]*$/.test(only + dir)) {
  console.error('Uso: node scripts/compare-device.mjs --pc <engine_tests do PC> --stages <pasta stages do Chrome>');
  process.exit(1);
}

/** Lê a saída do `--dump`: uma linha de texto e, depois dela, as amostras. */
class DumpReader {
  constructor(name, child) {
    this.name = name;
    this.iterator = child.stdout[Symbol.asyncIterator]();
    this.rest = Buffer.alloc(0);
  }
  async more() {
    const { value, done } = await this.iterator.next();
    if (done) throw new Error(`${this.name}: a saída acabou antes da hora`);
    return value;
  }
  async line() {
    for (;;) {
      const at = this.rest.indexOf(10);
      if (at >= 0) {
        const text = this.rest.toString('utf8', 0, at);
        this.rest = this.rest.subarray(at + 1);
        return text.split('\t');
      }
      if (this.rest.length > 4096) throw new Error(`${this.name}: saída fora do formato`);
      this.rest = Buffer.concat([this.rest, await this.more()]);
    }
  }
  async samples(count) {
    const out = Buffer.alloc(count * 4);
    let have = 0;
    while (have < out.length) {
      if (this.rest.length === 0) this.rest = await this.more();
      const n = Math.min(out.length - have, this.rest.length);
      this.rest.copy(out, have, 0, n);
      this.rest = this.rest.subarray(n);
      have += n;
    }
    return new Float32Array(out.buffer, out.byteOffset, count);
  }
}

const r2 = (x) => Math.round(x * 100) / 100;
/** Diferença que já não é arredondamento: o limitador decidiu diferente numa fatia de 32 quadros. */
const JUMP = 1e-5;
/** Igual bit a bit = null; senão, em dB (o pico da diferença ÷ o pico do PC, e a energia). */
function compare(pc, device, rate) {
  let jumpFrom = -1, jumpTo = -1;
  let peak = 0, worst = 0, sum = 0, sumErr = 0, differing = 0, invalid = 0;
  for (let i = 0; i < pc.length; i++) {
    const a = pc[i], b = device[i];
    if (!Number.isFinite(a) || !Number.isFinite(b)) { invalid++; continue; }
    const e = Math.abs(a - b);
    if (e > 0) differing++;
    if (e > worst) worst = e;
    if (e > JUMP) {
      if (jumpFrom < 0) jumpFrom = i >> 1;
      jumpTo = i >> 1;
    }
    if (Math.abs(a) > peak) peak = Math.abs(a);
    sum += a * a;
    sumErr += e * e;
  }
  return {
    peakDb: worst > 0 ? r2(20 * Math.log10(worst / peak)) : null,
    energyDb: sumErr > 0 ? r2(10 * Math.log10(sumErr / sum)) : null,
    maxAbsDiff: Number(worst.toExponential(3)),
    differing: r2((100 * differing) / pc.length),
    ...(invalid ? { invalid } : {}),
    ...(jumpFrom >= 0 ? { jump: { frame: jumpFrom, ms: r2((1000 * (jumpTo - jumpFrom + 1)) / rate) } } : {}),
  };
}

const renders = {};
const started = Date.now();
let done = 0;
async function runShard(i) {
  const shard = `${i}/${shards}`;
  const env = only ? `SLOWCORE_FULL_ONLY=${only} ` : '';
  const device = spawn(adb, ['exec-out', `cd ${dir} && ${env}./engine_tests --dump full-settings.tsv stages signals ${shard}`], { stdio: ['ignore', 'pipe', 'inherit'] });
  const pc = spawn(pcExe, ['--dump', join(pkg, 'reference/full-settings.tsv'), stages, join(root, 'data/audio-reference/signals'), shard], {
    stdio: ['ignore', 'pipe', 'inherit'],
    env: { ...process.env, ...(only ? { SLOWCORE_FULL_ONLY: only } : {}) },
  });
  try {
    const a = new DumpReader('PC', pc), b = new DumpReader('celular', device);
    for (;;) {
      const [la, lb] = await Promise.all([a.line(), b.line()]);
      if (la.join() !== lb.join() || la[0] === 'erro') throw new Error(`o PC mandou "${la}" e o celular "${lb}"`);
      if (la[0] === 'fim') return;
      const count = Number(la[2]) * 2;
      const [x, y] = await Promise.all([a.samples(count), b.samples(count)]);
      renders[la[0]] = compare(x, y, Number(la[1]));
      if (++done % 100 === 0) console.log(`  ${done} gravações (${Math.round((Date.now() - started) / 1000)} s)`);
    }
  } finally {
    device.kill();
    pc.kill();
  }
}
await Promise.all(Array.from({ length: shards }, (_, i) => runShard(i)));

const keys = Object.keys(renders).sort();
const worstOf = (list, name) => list.reduce((acc, k) => {
  const v = renders[k][name];
  return v !== null && (acc.value === null || v > acc.value) ? { value: v, key: k } : acc;
}, { value: null, key: null });
const byPreset = {};
for (const g of [...new Set(keys.map((k) => k.split('/')[1]))].sort()) {
  const list = keys.filter((k) => k.split('/')[1] === g);
  byPreset[g] = { identical: list.filter((k) => renders[k].peakDb === null).length, of: list.length, peakDb: worstOf(list, 'peakDb').value, energyDb: worstOf(list, 'energyDb').value };
}
const summary = {
  description: 'N4.8b: a cadeia inteira do motor nativo no celular (ARM, NEON) contra a mesma cadeia no PC, nas gravações da N1. peakDb = pico da diferença ÷ pico do PC; energyDb = energia da diferença ÷ energia do som; null = igual bit a bit; differing = % de amostras diferentes; jump = trecho com diferença acima de 1e-5 (o limitador desempatou para o outro lado).',
  device: 'moto g05 (arm64-v8a, Android 15)',
  compared: keys.length,
  identical: keys.filter((k) => renders[k].peakDb === null).length,
  invalid: keys.filter((k) => renders[k].invalid).length,
  worst: { peakDb: worstOf(keys, 'peakDb'), energyDb: worstOf(keys, 'energyDb'), maxAbsDiff: worstOf(keys, 'maxAbsDiff') },
  jumps: keys.filter((k) => renders[k].jump),
  byPreset,
};
console.log(`${keys.length} gravações em ${Math.round((Date.now() - started) / 1000)} s; ${summary.identical} iguais bit a bit`);
console.log(JSON.stringify(summary.worst, null, 1));
const over = keys.filter((k) => renders[k].peakDb !== null && renders[k].peakDb > -120).sort((a, b) => renders[b].peakDb - renders[a].peakDb);
console.log(`${over.length} acima de -120 dB pelo pico`);
for (const k of over.slice(0, 30)) console.log(`  ${k} ${JSON.stringify(renders[k])}`);
if (!only) {
  // uma linha por gravação, para o arquivo no Git ficar pequeno e fácil de comparar
  const body = keys.map((k) => `  ${JSON.stringify(k)}: ${JSON.stringify(renders[k])}`).join(',\n');
  writeFileSync(join(pkg, 'reference/device-vs-pc.json'), `${JSON.stringify(summary, null, 1).slice(0, -2)},\n "renders": {\n${body}\n }\n}\n`);
}
