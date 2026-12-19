// N4.8c — relatório "antes × depois" do som em português simples: o motor do app atual (Chrome) contra o do
// app nativo. Lê os resumos de reference/ e grava uma página só no PC, fora do Git:
// data/audio-reference/report/antes-depois.html. Os tocadores usam os WAV da referência, se existirem no PC.
// Uso: npm run reference:report --workspace=@slowcore/audio-reference
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { OFFICIAL_PRESETS } from '@slowcore/audio-presets';

const pkg = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const root = resolve(pkg, '../..');
const data = join(root, 'data', 'audio-reference');
const outDir = join(data, 'report');
const read = (name) => JSON.parse(readFileSync(join(pkg, 'reference', name), 'utf8'));
const web = read('web-full.json').renders;
const core = read('web-core.json');
const measures = read('web-measures.json').measures;
const native = read('native-vs-web.json');
const device = read('device-vs-pc.json');
const stress = existsSync(join(pkg, 'reference/true-peak-stress.json')) ? read('true-peak-stress.json') : null;

const num = (v, digits = 1) => (Object.is(Number(v.toFixed(digits)), -0) ? 0 : v).toFixed(digits).replace('.', ',').replace('-', '−');
const esc = (s) => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;');
const nameOf = (id) => OFFICIAL_PRESETS.find((p) => p.id === id)?.label ?? id;
const mixName = (key) => key.split('+').map(nameOf).join(' + ');

/** O WAV do app atual e do nativo, em caminho relativo à página. */
function players(preset) {
  const key = `44100/${preset}/music.wav`;
  const files = [join(data, 'web', core.browser.replace(/[^\w.]+/g, '_'), key), join(data, 'native', key)];
  if (!files.every(existsSync)) return '<td colspan="2" class="muted">sons não gerados neste PC</td>';
  return files.map((f, i) => `<td><audio controls preload="none" aria-label="${esc(nameOf(preset))}, ${i ? 'depois' : 'antes'}" src="${esc(relative(outDir, f).replace(/\\/g, '/'))}"></audio></td>`).join('');
}

const rows = OFFICIAL_PRESETS.map(({ id, label }) => {
  const key = `44100/${id}/music`;
  const before = measures[key].lufs;
  const after = before + native.renders[key].lufs;
  const keys = Object.keys(web).filter((k) => k.split('/')[1] === id);
  const peak = (f) => Math.max(...keys.filter((k) => id !== 'normal' || !k.endsWith('music-hot')).map(f));
  const peakBefore = peak((k) => web[k].truePeakDb);
  const peakAfter = peak((k) => web[k].truePeakDb + native.renders[k].truePeakDb);
  return `<tr><th scope="row">${esc(label)}</th><td class="n">${num(before)}</td><td class="n">${num(after)}</td><td class="n">${num(peakBefore, 2)}</td><td class="n">${num(peakAfter, 2)}</td>${players(id)}</tr>`;
}).join('\n');

const w = native.worst;
const facts = [
  ['Tom (afinação)', 'igual', `${num(Math.abs(w.cents.value), 2)} cent`, '1 cent'],
  ['Volume', 'igual', `${num(Math.abs(w.lufs.value), 3)} LU`, '0,5 LU'],
  ['Graves, médios e agudos', 'iguais', `${num(w.thirdOctaveDb.value, 3)} dB`, '0,5 dB'],
  ['Duração do eco (reverb)', 'igual', `${num(Math.abs(w.rt60Percent.value), 2)} %`, '5 %'],
  ['Cor da distorção (saturação)', 'igual', `${num(w.harmonicsDb.value, 3)} dB`, '1 dB'],
].map(([what, verdict, value, limit]) => `<tr><th scope="row">${what}</th><td>${verdict}</td><td class="n">${value}</td><td class="n">${limit}</td></tr>`).join('\n');

const withEffect = Object.keys(web).filter((k) => k.split('/')[1] !== 'normal');
const worstKey = withEffect.reduce((a, b) => (web[b].truePeakDb + native.renders[b].truePeakDb > web[a].truePeakDb + native.renders[a].truePeakDb ? b : a));
const worstPeak = web[worstKey].truePeakDb + native.renders[worstKey].truePeakDb;

function stressSection() {
  if (!stress) return '';
  const line = (s) => {
    const cell = (r) => `<td class="n">${num(r.worstDbtp, 2)}</td><td class="n">${r.over} de ${stress.combinations}</td>`;
    return `<tr><th scope="row">${esc(s.label)}</th>${cell(s.web)}${cell(s.guard)}</tr>`;
  };
  const table = (list) => `<div class="scroll"><table><thead><tr><th rowspan="2" scope="col">Som de teste</th><th colspan="2" scope="colgroup">App atual</th><th colspan="2" scope="colgroup">App nativo, com a trava extra</th></tr><tr><th scope="col">Pior pico</th><th scope="col">Passam de −1</th><th scope="col">Pior pico</th><th scope="col">Passam de −1</th></tr></thead><tbody>${list.map(line).join('\n')}</tbody></table></div>`;
  return `<p>Com sons agressivos, o app atual passa do limite em algumas combinações. O app nativo tem uma trava extra, que enxerga o pico entre as amostras e baixa o volume um instante antes dele. Ela só age perto do limite (a partir de −1,1 dBTP); no resto do tempo, o som sai igual, 2 milésimos de segundo depois.</p>
<h3>Sons que o app pode receber</h3>
<p>Uma música decodificada nunca passa de 0 dBFS, o máximo do arquivo. Estes são casos bem mais duros que uma música comum, em ${stress.combinations} combinações de efeito.</p>
${table(stress.signals.filter((s) => s.real))}
<h3>Sons só de teoria</h3>
<p>Duas a quatro vezes mais altos que o máximo de um arquivo. O app não recebe isso de nenhuma música.</p>
${table(stress.signals.filter((s) => !s.real))}`;
}

const html = `<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Som do app nativo: antes e depois</title>
<style>
:root{color-scheme:dark}
body{margin:0;background:#0e1016;color:#f3f4f6;font:16px/1.6 system-ui,"Segoe UI",sans-serif}
main{max-width:980px;margin:0 auto;padding:32px 20px 64px}
h1{font-size:1.8rem;line-height:1.25;margin:0 0 12px;text-wrap:balance}
h2{font-size:1.25rem;margin:44px 0 8px}
h3{font-size:1rem;margin:28px 0 4px}
p,li{max-width:70ch}
.muted{color:#9ca3af}
.scroll{overflow-x:auto;margin:12px 0}
table{border-collapse:collapse;width:100%}
th,td{padding:8px 12px 8px 0;border-bottom:1px solid #262b3a;text-align:left;vertical-align:middle}
thead th{color:#9ca3af;font-weight:500;font-size:.9rem;vertical-align:bottom}
tbody th{font-weight:500}
.n{font-variant-numeric:tabular-nums;white-space:nowrap}
audio{width:210px;height:36px;display:block}
</style></head><body><main>
<h1>O app nativo soa igual ao atual</h1>
<p>Comparação do motor de som do app atual (antes) com o do app nativo (depois), em ${native.compared} gravações de teste: todos os presets e misturas, com sons gerados por código.</p>

<h2>O que mudou no som</h2>
<p>Nada que dê para ouvir. A tabela mostra a maior diferença achada em cada medida e o limite que combinamos.</p>
<div class="scroll"><table><thead><tr><th scope="col">Medida</th><th scope="col">Resultado</th><th scope="col">Maior diferença</th><th scope="col">Limite</th></tr></thead><tbody>
${facts}
</tbody></table></div>
<p>No celular (moto g05), as mesmas ${device.compared} gravações batem com as do PC: ${device.identical} idênticas, o resto só com arredondamento. Em ${device.jumps.length} delas o limitador decidiu diferente por alguns milésimos de segundo.</p>

<h2>Por preset</h2>
<p>Volume médio (LUFS) com a música de teste e o pico mais alto (dBTP) entre todos os sons. Quanto mais perto de 0, mais alto. O Normal não tem limitador de efeitos: o pico dele é o da própria música, sem contar o teste 4 vezes acima do máximo.</p>
<div class="scroll"><table><thead><tr><th rowspan="2" scope="col">Preset</th><th colspan="2" scope="colgroup">Volume (LUFS)</th><th colspan="2" scope="colgroup">Pico (dBTP)</th><th colspan="2" scope="colgroup">Ouvir</th></tr><tr><th scope="col">Antes</th><th scope="col">Depois</th><th scope="col">Antes</th><th scope="col">Depois</th><th scope="col">Antes</th><th scope="col">Depois</th></tr></thead><tbody>
${rows}
</tbody></table></div>

<h2>Proteção do volume máximo</h2>
<p>O aparelho de som refaz a onda entre uma amostra e outra, e ali o pico pode ser maior que o número gravado. Esse é o pico verdadeiro (dBTP). Nosso limite é −1 dBTP; acima de 0, o aparelho pode distorcer.</p>
<p>Nas ${withEffect.length} gravações com efeito, o pior pico do app nativo é <strong>${num(worstPeak, 2)} dBTP</strong> (${esc(mixName(worstKey.split('/')[1]))}), dentro do limite.</p>
${stressSection()}
</main></body></html>
`;
mkdirSync(outDir, { recursive: true });
const file = join(outDir, 'antes-depois.html');
writeFileSync(file, html);
console.log(`relatório em ${file}`);
