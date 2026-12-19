// N4.8d — teste cego ABX: abre uma página no Chrome deste PC em que a mesma música toca pelo motor do app atual
// (o da extensão, na própria página) e pelo do app nativo (o C++, rodado aqui). Nada sai do PC: o servidor só
// atende em 127.0.0.1, a música temporária é apagada depois de usada e o resultado fica em
// data/audio-reference/abx/resultados.json (fora do Git), sem o nome da música.
// Uso: npm run abx --workspace=@slowcore/audio-reference [-- --exe <engine_tests>] [--port 0] [--no-open]
import { execFile, execFileSync, spawn } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';
import { encodeWavFloat32 } from '../dist/index.js';

const pkg = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const root = resolve(pkg, '../..');
const work = join(root, 'data', 'audio-reference', 'abx');
const args = process.argv.slice(2);
const opt = (name, def) => { const i = args.indexOf(`--${name}`); return i >= 0 ? args[i + 1] : def; };

/** O `engine_tests` deste PC, compilado de novo quando o código do motor muda. */
function nativeEngine() {
  const audio = join(root, 'apps/android/core/audio/src');
  const dir = join(work, 'engine');
  const name = process.platform === 'win32' ? 'Release/engine_tests.exe' : 'engine_tests';
  const exe = join(dir, name);
  const sources = [join(audio, 'main/cpp/engine'), join(audio, 'test/cpp')].flatMap((d) => readdirSync(d).map((f) => join(d, f)));
  const newest = Math.max(...sources.map((f) => statSync(f).mtimeMs));
  if (existsSync(exe) && statSync(exe).mtimeMs > newest) return exe;
  console.log('Compilando o motor do app nativo (só na primeira vez ou quando ele muda)...');
  const sdk = join(process.env.LOCALAPPDATA ?? '', 'Android/Sdk/cmake/3.22.1/bin/cmake.exe');
  const cmake = existsSync(sdk) ? sdk : 'cmake';
  const run = (a) => execFileSync(cmake, a, { stdio: ['ignore', 'ignore', 'inherit'] });
  run(['-S', join(audio, 'test/cpp'), '-B', dir, '-DCMAKE_BUILD_TYPE=Release']);
  // do zero: o projeto do Visual Studio pode refazer só parte dos arquivos quando muda um .h
  run(['--build', dir, '--config', 'Release', '--clean-first']);
  return exe;
}
const exe = resolve(opt('exe', null) ?? nativeEngine());
const header = readFileSync(join(pkg, 'reference/full-settings.tsv'), 'utf8').split(/\r?\n/, 1)[0];
const bundle = await build({ entryPoints: [join(pkg, 'web/abx-page.ts')], bundle: true, write: false, format: 'iife', target: 'es2022', logLevel: 'error' });
const page = { '/': ['text/html; charset=utf-8', readFileSync(join(pkg, 'web/abx.html'))], '/page.js': ['text/javascript; charset=utf-8', bundle.outputFiles[0].contents] };
const textures = join(root, 'apps/extension/public/textures');

/** Amostras float intercaladas (do pedido) → WAV, como o `engine_tests` lê. */
function writeWav(path, bytes, rate) {
  const x = new Float32Array(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength));
  const left = new Float32Array(x.length / 2), right = new Float32Array(x.length / 2);
  for (let i = 0; i < left.length; i++) { left[i] = x[2 * i]; right[i] = x[2 * i + 1]; }
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, encodeWavFloat32([left, right], rate));
}

let busy = false;
async function renderNative(body, rate) {
  const end = body.indexOf(10);
  const row = body.subarray(0, end).toString();
  if (!/^abx\/song\tsong\t[\w\t.+-]+$/.test(row)) throw new Error('Ajustes inválidos.');
  if (busy) throw new Error('Já estou preparando um teste. Espere terminar.');
  busy = true;
  const dir = join(work, 'temp');
  try {
    writeWav(join(dir, String(rate), 'song.wav'), body.subarray(end + 1), rate);
    const tsv = join(dir, 'settings.tsv');
    writeFileSync(tsv, `${header}\n${row}\n`);
    const out = await new Promise((ok, fail) => {
      execFile(exe, ['--dump-guard', tsv, join(work, 'texturas'), dir], { encoding: 'buffer', maxBuffer: 256 * 1024 * 1024 }, (e, stdout) =>
        e ? fail(new Error(`O motor nativo parou: ${stdout.subarray(0, 300).toString() || e.message}`)) : ok(stdout));
    });
    const line = out.indexOf(10);
    const frames = Number(out.subarray(0, line).toString().split('\t')[2]);
    const sound = out.subarray(line + 1, line + 1 + frames * 8);
    if (!frames || sound.length !== frames * 8) throw new Error('O motor nativo devolveu um som incompleto.');
    return sound;
  } finally {
    rmSync(dir, { recursive: true, force: true });
    busy = false;
  }
}

function saveResult(body) {
  const { speed, ambience, correct, rounds, residualDb, detected } = JSON.parse(body.toString());
  const file = join(work, 'resultados.json');
  const list = existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : [];
  list.push({ date: new Date().toISOString(), speed, ambience, correct, rounds, residualDb, detected });
  writeFileSync(file, `${JSON.stringify(list, null, 1)}\n`);
}

let origin = '';
const server = createServer((req, res) => {
  const chunks = [];
  req.on('data', (c) => chunks.push(c));
  req.on('end', async () => {
    const reply = (code, type, data) => { res.writeHead(code, { 'content-type': type, 'cache-control': 'no-store' }); res.end(data); };
    try {
      // só a própria página: outro site aberto no navegador não consegue usar este servidor
      if (`http://${req.headers.host}` !== origin || (req.method === 'POST' && req.headers.origin !== origin)) return reply(403, 'text/plain', 'negado');
      const url = new URL(req.url, origin);
      const body = Buffer.concat(chunks);
      const rate = Number(url.searchParams.get('rate'));
      if (req.method === 'GET' && page[url.pathname]) return reply(200, ...page[url.pathname]);
      const texture = /^\/textures\/([\w-]+\.ogg)$/.exec(url.pathname);
      if (req.method === 'GET' && texture && existsSync(join(textures, texture[1]))) return reply(200, 'audio/ogg', readFileSync(join(textures, texture[1])));
      if (req.method === 'POST' && url.pathname === '/result') { saveResult(body); return reply(200, 'text/plain', 'ok'); }
      if (req.method === 'POST' && (rate === 44100 || rate === 48000)) {
        const kind = url.searchParams.get('kind');
        if (url.pathname === '/texture' && (kind === 'rain' || kind === 'storm')) {
          writeWav(join(work, 'texturas', String(rate), 'texture', `kind${kind}`, 'music.wav'), body, rate);
          return reply(200, 'text/plain', 'ok');
        }
        if (url.pathname === '/native') return reply(200, 'application/octet-stream', await renderNative(body, rate));
      }
      return reply(404, 'text/plain', 'não existe');
    } catch (e) {
      return reply(500, 'text/plain; charset=utf-8', e instanceof Error ? e.message : String(e));
    }
  });
});
mkdirSync(work, { recursive: true });
rmSync(join(work, 'temp'), { recursive: true, force: true }); // sobra de um preparo interrompido
await new Promise((ok, fail) => { server.on('error', fail); server.listen(Number(opt('port', '0')), '127.0.0.1', ok); });
origin = `http://127.0.0.1:${server.address().port}`;
console.log(`Teste cego em ${origin}\nDeixe esta janela aberta durante o teste. Para encerrar: Ctrl+C.`);
if (!args.includes('--no-open')) {
  const chrome = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
  if (existsSync(chrome)) spawn(chrome, [origin], { detached: true, stdio: 'ignore' }).unref();
  else console.log('Não achei o Chrome: abra o endereço acima nele.');
}
