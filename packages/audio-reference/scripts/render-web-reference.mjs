// N1.2 — referência "antes": renderiza os sinais de teste no motor web da extensão,
// dentro do Chrome (ou Edge) sem tela, e grava:
//  - os WAV (float 32) em data/audio-reference/web/<navegador>/ (fora do Git);
//  - o resumo (tamanho, pico, RMS, impressão digital) em reference/web-<conjunto>.json (vai para o Git).
// Uso: npm run reference:web --workspace=@slowcore/audio-reference [-- --set core|full|stages] [--browser caminho]
//      [--device]  → roda no WebView do celular ligado no cabo (N1.4), pela bancada
//                    tools/native-bench (WebReferenceActivity) e `adb reverse`.
import { createServer } from 'node:http';
import { spawn, execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync, existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';
import { OFFICIAL_PRESETS, SPEED_PRESET_IDS, buildPresetCombinations, buildPresetPairCombinations } from '@slowcore/audio-presets';
import { TEST_SIGNAL_IDS, encodeWavFloat32, truePeak } from '../dist/index.js';

const here = dirname(fileURLToPath(import.meta.url));
const pkg = resolve(here, '..');
const root = resolve(pkg, '../..');
const args = process.argv.slice(2);
const opt = (name, def) => { const i = args.indexOf(`--${name}`); return i >= 0 ? args[i + 1] : def; };
const set = opt('set', 'core');
const onDevice = args.includes('--device');
const adb = join(process.env.LOCALAPPDATA ?? '', 'Android', 'Sdk', 'platform-tools', 'adb.exe');
const browserPath = opt('browser', [
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
].find((p) => existsSync(p)));

// ---------- trabalhos ----------
const jobs = [];
const add = (key, signal, sampleRate, settings, saveWav) => jobs.push({ key, signal, sampleRate, settings, saveWav });
// Etapas isoladas (N4.2 em diante): um nó do Web Audio sozinho, para provar cada parte do motor nativo.
const addStage = (stage, signal, sampleRate, params) => {
  const name = Object.entries(params).map(([k, v]) => `${k}${v}`).join('_');
  jobs.push({ key: `stages/${sampleRate}/${stage}/${name}/${signal}`, signal, sampleRate, stage, params, saveWav: true });
};
if (set === 'stages') {
  // N4.2: velocidade e tom = AudioBufferSourceNode com playbackRate + detune (sem o resto da cadeia)
  const presetSpeeds = [...new Set(OFFICIAL_PRESETS.map((p) => p.settings.speed).filter((v) => v !== 1))];
  for (const speed of [1, ...presetSpeeds]) {
    const all = speed === 1 || speed === 0.85 || speed === 1.28; // Normal, Slowed e Nightcore: todos os sinais
    for (const sig of all ? TEST_SIGNAL_IDS : ['sine-440', 'sweep', 'music']) addStage('speed', sig, 44100, { speed, cents: 0 });
  }
  const extremes = [
    { speed: 0.5, cents: 0 }, { speed: 1.5, cents: 0 },
    { speed: 1, cents: -700 }, { speed: 1, cents: -300 }, { speed: 1, cents: -100 },
    { speed: 1, cents: 100 }, { speed: 1, cents: 700 },
    { speed: 0.8, cents: -200 }, { speed: 0.5, cents: -700 }, { speed: 1.5, cents: 700 },
  ];
  for (const p of extremes) for (const sig of ['sine-440', 'sweep', 'impulse', 'music']) addStage('speed', sig, 44100, p);
  for (const speed of [0.85, 1.28]) for (const sig of ['sine-1000', 'sweep', 'music']) addStage('speed', sig, 48000, { speed, cents: 0 });
  // 1x a 48 kHz: é a entrada exata que o Chrome usou (a varredura gerada no Chrome difere do arquivo no último bit)
  for (const sig of ['sweep', 'impulse', 'music']) addStage('speed', sig, 48000, { speed: 1, cents: 0 });

  // N4.3: só os 5 filtros (passa-alta, graves, médios, agudos e passa-baixa), como o motor web monta
  const filtersOf = (s) => ({ hp: s.highPassHz, lp: s.lowPassHz, bass: s.bassBoostDb, mid: s.midGainDb, treble: s.trebleGainDb });
  const seen = new Set();
  for (const p of OFFICIAL_PRESETS) {
    if (p.id === 'normal' || !p.settings.highPassHz) continue; // Normal não passa pelos filtros
    const f = filtersOf(p.settings);
    const name = JSON.stringify(f);
    if (seen.has(name)) continue;
    seen.add(name);
    for (const sig of ['sine-1000', 'sweep', 'pink-noise', 'impulse', 'music']) addStage('filters', sig, 44100, f);
  }
  const neutral = { hp: 20, lp: 20000, bass: 0, mid: 0, treble: 0 };
  const limits = [
    neutral,
    { ...neutral, hp: 1200 }, { ...neutral, lp: 400 }, { ...neutral, lp: 700 },
    { ...neutral, bass: 10 }, { ...neutral, bass: -6 }, { ...neutral, mid: 6 }, { ...neutral, mid: -6 },
    { ...neutral, treble: 6 }, { ...neutral, treble: -6 },
    { hp: 1200, lp: 400, bass: 10, mid: -6, treble: 6 },
  ];
  for (const f of limits) for (const sig of ['sweep', 'impulse', 'pink-noise', 'music-hot']) addStage('filters', sig, 44100, f);
  // N4.4: só a saturação (WaveShaperNode com a curva do motor web e oversample 2x)
  const satAmounts = [...new Set(OFFICIAL_PRESETS.map((p) => p.settings.saturation ?? 0).filter((a) => a > 0))];
  for (const a of [...satAmounts, 0.7, 1]) {
    for (const sig of ['sine-1000', 'sweep', 'impulse', 'pink-noise', 'music', 'music-hot']) addStage('saturation', sig, 44100, { sat: a });
  }
  for (const a of [0.22, 0.45]) for (const sig of ['sweep', 'impulse', 'music']) addStage('saturation', sig, 48000, { sat: a });

  // N4.5: a resposta ao impulso gerada no Chrome e o ConvolverNode sozinho (normalize = true)
  for (const room of ['room', 'hall', 'cathedral', 'dream']) {
    for (const rate of [44100, 48000]) addStage('ir', 'impulse', rate, { room });
    for (const sig of ['impulse', 'impulse-left', 'sweep', 'pink-noise', 'music']) addStage('convolver', sig, 44100, { room });
    for (const sig of ['impulse', 'music']) addStage('convolver', sig, 48000, { room });
  }
  // N4.7a: só o limitador (compressor → ganho → trava), com a entrada a 0, +6 e +12 dB
  for (const gain of [1, 2, 4]) {
    for (const sig of ['music', 'music-hot', 'drums', 'sweep', 'pink-noise']) addStage('limiter', sig, 44100, { gain });
  }
  for (const sig of ['music', 'sweep']) addStage('limiter', sig, 48000, { gain: 4 });
  // N4.7c1: só a trava do volume geral do tocador (ganho de 1/4 → curva com joelho −1,45 e teto −1,1 dBFS)
  for (const gain of [1, 2, 4]) {
    for (const sig of ['music', 'music-hot', 'drums', 'sweep', 'pink-noise']) addStage('master', sig, 44100, { gain });
  }
  for (const sig of ['music', 'sweep']) addStage('master', sig, 48000, { gain: 4 });
  // N4.7c2: a passagem suave (duas faixas sem efeito, rampas lineares e a trava do volume geral na soma)
  addStage('crossfade', 'music', 44100, { next: 'chord', fade: 4, gain: 1 });
  addStage('crossfade', 'music-hot', 44100, { next: 'drums', fade: 2, gain: 1 });
  addStage('crossfade', 'music', 44100, { next: 'music', fade: 3, gain: 2 });
  addStage('crossfade', 'sweep', 44100, { next: 'pink-noise', fade: 1.5, gain: 2 });
  addStage('crossfade', 'music', 48000, { next: 'sweep', fade: 4, gain: 2 });

  // N4.8a: os loops de chuva e tempestade como o Chrome decodifica (as gravações da N1 são todas a 44,1 kHz)
  // (e a 48 kHz, a taxa do arquivo, para conferir o decodificador do celular sem conversão: N4.8b)
  for (const rate of [44100, 48000]) for (const kind of ['rain', 'storm']) addStage('texture', 'music', rate, { kind });
  // N4.8a: a cadeia inteira com 10 s de silêncio depois do sinal. Quando a fonte acaba, o Chrome joga fora o
  // som que ainda estava dentro dos efeitos (o atraso da fita, os filtros); com o silêncio, a fonte segue
  // tocando e a cauda do motor nativo pode ser conferida amostra a amostra.
  for (const p of OFFICIAL_PRESETS) {
    for (const sig of ['music', 'impulse']) {
      jobs.push({ key: `stages/44100/padded/${p.id}/${sig}`, signal: sig, sampleRate: 44100, settings: p.settings, padSeconds: 10, saveWav: true });
    }
  }

  // N4.6c: os filtros do medidor de volume da chuva (passa-alta 38 Hz, prateleira +4 dB) e a média dos 2 lados
  for (const sig of ['music', 'pink-noise', 'sweep', 'drums']) addStage('meter', sig, 44100, { k: 1 });
  for (const sig of ['music', 'sweep']) addStage('meter', sig, 48000, { k: 1 });

  // N4.6b: a fita — o atraso que ondula (wow/flutter) e o chiado sozinho (o sinal só dá a duração)
  for (const wow of [0, 0.25, 0.5, 1]) {
    for (const sig of ['sine-1000', 'sweep', 'music']) addStage('tape', sig, 44100, { wow });
  }
  for (const sig of ['sweep', 'music']) addStage('tape', sig, 48000, { wow: 0.5 });
  for (const level of [0.45, 1]) {
    addStage('hiss', 'music', 44100, { level });
    addStage('hiss', 'music', 48000, { level });
  }

  // N4.6a: só o 8D (StereoPannerNode com o oscilador lento × 0,85 no pan), nos ritmos do catálogo
  for (const rate of [0.05, 0.14, 0.4]) {
    for (const sig of ['sine-1000', 'pink-noise', 'music', 'impulse-left']) addStage('pan8d', sig, 44100, { rate });
  }
  for (const sig of ['sweep', 'music']) addStage('pan8d', sig, 48000, { rate: 0.14 });

  // N4.5b: o caminho do reverb inteiro (seco cos, molhado sin → 2 passa-altas 190 Hz → ConvolverNode),
  // com as salas e quantidades dos presets
  for (const [room, wet] of [['hall', 0.36], ['hall', 0.42], ['cathedral', 0.52], ['room', 0.18], ['dream', 0.45], ['room', 0.05], ['cathedral', 1]]) {
    for (const sig of ['impulse', 'sweep', 'music']) addStage('reverb', sig, 44100, { room, wet });
  }
  for (const sig of ['impulse', 'music']) addStage('reverb', sig, 48000, { room: 'hall', wet: 0.42 });

  for (const id of ['slowed-reverb', 'nightcore', 'vintage-radio']) {
    const p = OFFICIAL_PRESETS.find((x) => x.id === id);
    for (const sig of ['sweep', 'impulse', 'music']) addStage('filters', sig, 48000, filtersOf(p.settings));
  }
} else {
// 1) Presets oficiais (Normal, velocidades e ambientes puros) × todos os sinais, a 44,1 kHz
for (const p of OFFICIAL_PRESETS) {
  for (const sig of TEST_SIGNAL_IDS) add(`44100/${p.id}/${sig}`, sig, 44100, p.settings, true);
}
// 2) Normal e velocidades × todos os sinais a 48 kHz
for (const id of ['normal', ...SPEED_PRESET_IDS]) {
  const p = OFFICIAL_PRESETS.find((x) => x.id === id);
  for (const sig of TEST_SIGNAL_IDS) add(`48000/${id}/${sig}`, sig, 48000, p.settings, true);
}
// 3) Misturas de 1 ambiente (velocidade × ambiente) com música, música +12 dB e impulso
for (const c of buildPresetCombinations()) {
  if (c.speedId === 'normal' || !c.ambienceId) continue;
  for (const sig of ['music', 'music-hot', 'impulse']) add(`44100/${c.speedId}+${c.ambienceId}/${sig}`, sig, 44100, c.settings, true);
}
// 4) Conjunto "full": misturas de 2 ambientes com música e música +12 dB (só resumo, sem WAV)
if (set === 'full') {
  for (const c of buildPresetPairCombinations()) {
    for (const sig of ['music', 'music-hot']) {
      add(`44100/${c.speedId}+${c.ambienceId}+${c.secondAmbienceId}/${sig}`, sig, 44100, c.settings, false);
    }
  }
}
}

// --only <trecho>: roda só os trabalhos cujo nome contém o trecho (para investigar)
const only = opt('only', null);
if (only) jobs.splice(0, jobs.length, ...jobs.filter((j) => j.key.includes(only)));

// ---------- página ----------
const bundle = await build({
  entryPoints: [join(pkg, 'web/render-page.ts')],
  bundle: true, write: false, format: 'iife', target: 'es2022', logLevel: 'error',
});
const js = bundle.outputFiles[0].text;
const html = '<!doctype html><meta charset="utf-8"><title>SlowCore referência web</title><script src="/page.js"></script>';
const textures = join(root, 'apps/extension/public/textures');

function fnv(bytes) {
  let h = 0x811c9dc5;
  for (const b of bytes) { h ^= b; h = Math.imul(h, 0x01000193) >>> 0; }
  return h.toString(16).padStart(8, '0');
}
const db = (x) => (x > 0 ? Math.round(2000 * Math.log10(x)) / 100 : -999);

const summary = {};
let browser = 'desconhecido';
let wavDir = null;
let finished;
const done = new Promise((ok, fail) => { finished = { ok, fail }; });
let count = 0;
const started = Date.now();

const server = createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  const chunks = [];
  req.on('data', (c) => chunks.push(c));
  req.on('end', () => {
    const body = Buffer.concat(chunks);
    if (url.pathname === '/') { res.setHeader('content-type', 'text/html'); res.end(html); return; }
    if (url.pathname === '/page.js') { res.setHeader('content-type', 'text/javascript'); res.end(js); return; }
    if (url.pathname.startsWith('/textures/')) { res.end(readFileSync(join(textures, url.pathname.slice(10)))); return; }
    if (url.pathname === '/jobs') { res.setHeader('content-type', 'application/json'); res.end(JSON.stringify(jobs)); return; }
    if (url.pathname === '/hello') {
      browser = body.toString().trim();
      wavDir = join(root, 'data', 'audio-reference', 'web', browser.replace(/[^\w.]+/g, '_'));
      console.log(`navegador: ${browser} — ${jobs.length} renderizações`);
      res.end(); return;
    }
    if (url.pathname === '/result') {
      const key = url.searchParams.get('key');
      const job = jobs.find((j) => j.key === key);
      const f = new Float32Array(body.buffer, body.byteOffset, body.byteLength / 4);
      const frames = f.length / 2;
      let peak = 0, sumL = 0, sumR = 0, bad = 0;
      for (let i = 0; i < frames; i++) {
        const l = f[2 * i], r = f[2 * i + 1];
        if (!Number.isFinite(l) || !Number.isFinite(r)) { bad++; continue; }
        peak = Math.max(peak, Math.abs(l), Math.abs(r));
        sumL += l * l; sumR += r * r;
      }
      const left = new Float32Array(frames), right = new Float32Array(frames);
      for (let i = 0; i < frames; i++) { left[i] = f[2 * i]; right[i] = f[2 * i + 1]; }
      summary[key] = {
        frames,
        seconds: Math.round((frames / job.sampleRate) * 1000) / 1000,
        samplePeakDb: db(peak),
        truePeakDb: bad ? null : db(truePeak([left, right])),
        rmsDb: [db(Math.sqrt(sumL / frames)), db(Math.sqrt(sumR / frames))],
        invalidSamples: bad,
        hash: fnv(body),
      };
      if (job.saveWav) {
        const file = join(wavDir, `${key}.wav`);
        mkdirSync(dirname(file), { recursive: true });
        writeFileSync(file, encodeWavFloat32([left, right], job.sampleRate));
      }
      if (++count % 50 === 0) console.log(`  ${count}/${jobs.length} (${Math.round((Date.now() - started) / 1000)} s)`);
      res.end(); return;
    }
    if (url.pathname === '/done') { res.end(); finished.ok(); return; }
    if (url.pathname === '/error') { res.end(); finished.fail(new Error(body.toString())); return; }
    res.statusCode = 404; res.end();
  });
});
await new Promise((ok) => server.listen(0, '127.0.0.1', ok));
const port = server.address().port;
let stop;
if (onDevice) {
  const run = (...a) => execFileSync(adb, a, { encoding: 'utf8' });
  run('reverse', `tcp:${port}`, `tcp:${port}`);
  run('shell', 'am', 'force-stop', 'com.slowcore.bench');
  run('shell', 'am', 'start', '-n', 'com.slowcore.bench/.WebReferenceActivity', '--es', 'url', `http://127.0.0.1:${port}/`);
  stop = () => {
    try { run('shell', 'am', 'force-stop', 'com.slowcore.bench'); run('reverse', '--remove', `tcp:${port}`); } catch { /* cabo solto */ }
  };
} else {
  const profile = mkdtempSync(join(tmpdir(), 'slowcore-ref-'));
  const chrome = spawn(browserPath, [
    '--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--mute-audio',
    '--autoplay-policy=no-user-gesture-required', `--user-data-dir=${profile}`, `http://127.0.0.1:${port}/`,
  ], { stdio: 'ignore' });
  stop = () => {
    chrome.kill();
    setTimeout(() => { try { rmSync(profile, { recursive: true, force: true }); } catch { /* o Chrome ainda pode estar fechando */ } }, 1500);
  };
}

try {
  await done;
} finally {
  stop();
  server.close();
}

const prefix = onDevice ? 'webview' : 'web';
const out = only ? join(root, 'data', 'audio-reference', `${prefix}-${set}-only.json`) : join(pkg, 'reference', `${prefix}-${set}.json`);
const sorted = Object.fromEntries(Object.keys(summary).sort().map((k) => [k, summary[k]]));
writeFileSync(out, JSON.stringify({
  description: set === 'stages'
    ? 'Etapas isoladas do motor web (N4.2 em diante): cada nó do Web Audio sozinho, para comparar com o motor nativo.'
    : onDevice
      ? 'Referência do motor web no WebView do celular (N1.4): mesma página da N1.2, saída do offlineRenderer sem normalizar.'
      : 'Referência "antes" do motor web (N1.2 do app nativo): saída do offlineRenderer da extensão, sem normalizar.',
  browser,
  set,
  renders: sorted,
}, null, 1) + '\n');
console.log(`pronto: ${count} renderizações em ${Math.round((Date.now() - started) / 1000)} s → ${out}`);
