/**
 * Página da N1.2: roda o MESMO renderizador offline da extensão (offlineRenderer.ts +
 * audioGraph.ts) dentro do Chrome sem tela, com os sinais de teste, e devolve cada
 * resultado para o script do Node por HTTP. Não normaliza: guarda a saída do jeito que o
 * motor entrega (é o que o player toca).
 */
import { renderAudioOffline } from '../../../apps/extension/src/audio/offlineRenderer';
import { setRainTextureUrlResolver } from '../../../apps/extension/src/audio/rainTextures';
import { generateSignal, type TestSignalId } from '../src/signals';
import type { AudioSettings } from '@slowcore/audio-presets';

interface Job {
  key: string;
  signal: TestSignalId;
  sampleRate: number;
  settings?: Partial<AudioSettings>;
  /** Etapa isolada (N4.2 em diante): um nó sozinho em vez da cadeia toda. */
  stage?: 'speed';
  params?: { speed: number; cents: number };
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

setRainTextureUrlResolver((path) => `/${path}`);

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
    const ctx = new OfflineAudioContext(2, s.channels[0].length, job.sampleRate);
    const input = ctx.createBuffer(2, s.channels[0].length, job.sampleRate);
    input.copyToChannel(s.channels[0], 0);
    input.copyToChannel(s.channels[1], 1);
    const t0 = performance.now();
    const out =
      job.stage === 'speed' && job.params
        ? await renderSpeedStage(input, job.params.speed, job.params.cents)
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
