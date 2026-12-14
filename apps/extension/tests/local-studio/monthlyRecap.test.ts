import { describe, expect, it } from 'vitest';
import {
  parseMonthlyHistoryJson,
  type MonthlyHistorySnapshot,
  type PersonalPlaylistTrack,
} from '../../src/android/androidBridge';
import {
  computeMonthlyRecap,
  exportMonthlyRecapPngBase64,
  formatDurationPtBr,
  listAvailableRecapMonths,
  renderMonthlyRecapCanvas,
  truncateCanvasText,
} from '../../src/local-studio/monthlyRecap';

function makeTrack(id: string, title: string, author: string): PersonalPlaylistTrack {
  return {
    id,
    title,
    author,
    durationSeconds: 200,
    sourceUrl: `https://www.youtube.com/watch?v=${id}`,
    videoId: id,
    fileName: `${id}.opus`,
    mimeType: 'audio/ogg',
    sizeBytes: 1_000_000,
    addedAtMs: 1_000,
    audioUrl: `https://appassets.androidplatform.net/playlist/${id}.opus`,
    thumbnailUrl: '',
    audioBitrateKbps: 160,
  };
}

describe('monthlyRecap.ts (Etapa 14.6)', () => {
  it('sanitiza JSON corrompido, datas impossíveis (2026-02-30) e valores negativos/NaN', () => {
    expect(parseMonthlyHistoryJson(null).buckets).toEqual([]);
    expect(parseMonthlyHistoryJson('{quebrado').buckets).toEqual([]);
    expect(parseMonthlyHistoryJson('[]').buckets).toEqual([]);

    const parsed = parseMonthlyHistoryJson(
      JSON.stringify({
        version: 1,
        startedAtMs: 1_765_000_000_000,
        buckets: [
          // Data impossível -> deve ser rejeitada
          {
            dateKey: '2026-02-30',
            trackId: 't-bad-date',
            listenedSeconds: 120,
            playCount: 1,
          },
          // Segundos zerados e 0 plays -> rejeitada
          {
            dateKey: '2026-12-05',
            trackId: 't-empty',
            listenedSeconds: -50,
            playCount: 0,
          },
          // Válida
          {
            dateKey: '2026-12-05',
            trackId: 't-ok',
            trackTitle: 'Brisa Inventada',
            trackAuthor: 'Banda Exemplo',
            effectId: 'slowed-reverb',
            effectLabel: 'Slowed + Reverb',
            listenedSeconds: 320,
            playCount: 2,
          },
        ],
      }),
    );

    expect(parsed.buckets.length).toBe(1);
    expect(parsed.buckets[0]!.trackId).toBe('t-ok');
  });

  it('respeita data de início do histórico e ignora meses/dias anteriores', () => {
    const startDec10 = new Date(2026, 11, 10, 9, 0, 0).getTime();
    const nowDec13 = new Date(2026, 11, 13, 21, 0, 0).getTime();

    const snapshot: MonthlyHistorySnapshot = {
      version: 1,
      startedAtMs: startDec10,
      buckets: [
        // Balde antes do início do histórico (09/12 e Novembro) não pode entrar
        {
          dateKey: '2026-11-28',
          monthKey: '2026-11',
          trackId: 't-stray-nov',
          trackTitle: 'Fantasma Novembro',
          trackAuthor: 'Banda A',
          effectId: 'original',
          effectLabel: 'Original (sem efeito)',
          listenedSeconds: 500,
          playCount: 2,
          updatedAtMs: startDec10,
        },
        {
          dateKey: '2026-12-09',
          monthKey: '2026-12',
          trackId: 't-stray-day9',
          trackTitle: 'Fantasma Dia 9',
          trackAuthor: 'Banda A',
          effectId: 'original',
          effectLabel: 'Original (sem efeito)',
          listenedSeconds: 400,
          playCount: 1,
          updatedAtMs: startDec10,
        },
        {
          dateKey: '2026-12-10',
          monthKey: '2026-12',
          trackId: 't-valid',
          trackTitle: 'Luz Sintética',
          trackAuthor: 'Banda B',
          effectId: 'nightcore',
          effectLabel: 'Nightcore',
          listenedSeconds: 180,
          playCount: 1,
          updatedAtMs: nowDec13,
        },
      ],
    };

    const months = listAvailableRecapMonths(snapshot, nowDec13);
    expect(months).toEqual(['2026-12']);
    expect(months).not.toContain('2026-11');

    const decSummary = computeMonthlyRecap(snapshot, '2026-12');
    expect(decSummary.totalListenedSeconds).toBe(180);
    expect(decSummary.totalPlays).toBe(1);
    expect(decSummary.trackingStartedLabelPtBr).toBe('10/12/2026');
  });

  it('unifica artistas com ruído (- Topic, VEVO, feat.), preserva música excluída e calcula dia recorde', () => {
    const startDec01 = new Date(2026, 11, 1, 8, 0, 0).getTime();
    const snapshot: MonthlyHistorySnapshot = {
      version: 1,
      startedAtMs: startDec01,
      buckets: [
        {
          dateKey: '2026-12-02',
          monthKey: '2026-12',
          trackId: 't-a1',
          trackTitle: 'Banda Fictícia - Brisa Um ft. Outro (Official Video)',
          trackAuthor: 'Canal Reup Qualquer',
          effectId: 'slowed-reverb',
          effectLabel: 'Slowed + Reverb',
          listenedSeconds: 3600,
          playCount: 10,
          updatedAtMs: startDec01 + 1000,
        },
        {
          dateKey: '2026-12-03',
          monthKey: '2026-12',
          trackId: 't-deleted', // já excluída da playlist, deve permanecer no histórico
          trackTitle: 'Brisa Dois',
          trackAuthor: 'Banda Fictícia - Topic',
          effectId: 'slowed-reverb+rain',
          effectLabel: 'Slowed + Reverb + Chuva',
          listenedSeconds: 1800,
          playCount: 5,
          updatedAtMs: startDec01 + 2000,
        },
        {
          dateKey: '2026-12-03',
          monthKey: '2026-12',
          trackId: 't-other',
          trackTitle: 'Horizonte Calmo',
          trackAuthor: 'CantoraDemoVEVO',
          effectId: 'lofi',
          effectLabel: 'Lo-Fi',
          listenedSeconds: 2400,
          playCount: 6,
          updatedAtMs: startDec01 + 3000,
        },
      ],
    };

    // Passa só t-a1 nos tracks disponíveis (t-deleted foi excluída)
    const recap = computeMonthlyRecap(snapshot, '2026-12', [
      makeTrack('t-a1', 'Banda Fictícia - Brisa Um ft. Outro (Official Video)', 'Canal Reup Qualquer'),
    ]);

    expect(recap.hasData).toBe(true);
    expect(recap.totalListenedSeconds).toBe(7800);
    expect(formatDurationPtBr(recap.totalListenedSeconds)).toBe('2 h 10 min');
    expect(recap.totalPlays).toBe(21);
    expect(recap.uniqueTracksCount).toBe(3);
    // "Banda Fictícia" de t-a1 + "Banda Fictícia - Topic" de t-deleted devem somar (5400 s), ficando #1
    expect(recap.uniqueArtistsCount).toBe(2);
    expect(recap.topArtists[0]!.artistName).toBe('Banda Fictícia');
    expect(recap.topArtists[0]!.listenedSeconds).toBe(5400);
    expect(recap.topArtists[0]!.uniqueTracksCount).toBe(2);
    // Dia recorde: 03/12 teve 1800 + 2400 = 4200 s (> 3600 s de 02/12)
    expect(recap.peakDay?.dateKey).toBe('2026-12-03');
    expect(recap.peakDay?.labelPtBr).toBe('03/12/2026');
    expect(recap.peakDay?.listenedSeconds).toBe(4200);
    expect(recap.favoriteEffect?.effectId).toBe('slowed-reverb');
    expect(recap.favoriteEffect?.sharePercent).toBe(46);
  });

  it('corta textos longos no canvas sem vazar margem e gera PNG válido', () => {
    const drawnTexts: string[] = [];
    const fakeCtx = {
      font: '',
      fillStyle: '',
      strokeStyle: '',
      lineWidth: 1,
      createLinearGradient: () => ({ addColorStop: () => undefined }),
      createRadialGradient: () => ({ addColorStop: () => undefined }),
      fillRect: () => undefined,
      beginPath: () => undefined,
      closePath: () => undefined,
      roundRect: () => undefined,
      fill: () => undefined,
      stroke: () => undefined,
      measureText: (txt: string) => ({ width: txt.length * 14 }),
      fillText: (txt: string) => {
        drawnTexts.push(txt);
      },
    } as unknown as CanvasRenderingContext2D;

    const clipped = truncateCanvasText(
      fakeCtx,
      'Título Fictício Extremamente Longo Para Testar Quebra Com Reticências',
      180,
    );
    expect(clipped.endsWith('…')).toBe(true);
    expect(fakeCtx.measureText(clipped).width).toBeLessThanOrEqual(180);

    const summary = computeMonthlyRecap(
      {
        version: 1,
        startedAtMs: new Date(2026, 11, 2, 10, 0, 0).getTime(),
        buckets: [
          {
            dateKey: '2026-12-05',
            monthKey: '2026-12',
            trackId: 't-long',
            trackTitle: 'Música Sintética Com Nome Muito Comprido Para Validar Corte Real',
            trackAuthor: 'Artista Fictício',
            effectId: 'slowed-reverb',
            effectLabel: 'Slowed + Reverb',
            listenedSeconds: 900,
            playCount: 4,
            updatedAtMs: 1000,
          },
        ],
      },
      '2026-12',
    );

    const fakeCanvas = {
      width: 0,
      height: 0,
      getContext: (kind: string) => (kind === '2d' ? fakeCtx : null),
      toDataURL: () => 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=',
    } as unknown as HTMLCanvasElement;

    expect(renderMonthlyRecapCanvas(fakeCanvas, summary)).toBe(true);
    expect(fakeCanvas.width).toBe(1080);
    expect(fakeCanvas.height).toBe(1350);
    expect(drawnTexts.some((t) => t.includes('Dezembro de 2026'))).toBe(true);
    expect(drawnTexts.some((t) => t.includes('Slowed + Reverb'))).toBe(true);
    expect(drawnTexts.some((t) => t.endsWith('…'))).toBe(true);

    const exported = exportMonthlyRecapPngBase64(summary, () => fakeCanvas);
    expect(exported.ok).toBe(true);
    expect(exported.fileName).toBe('slowcore-retrospectiva-2026-12.png');

    // Contexto ausente deve retornar erro limpo em vez de lançar exceção
    const broken = exportMonthlyRecapPngBase64(summary, () => null);
    expect(broken.ok).toBe(false);
  });
});
