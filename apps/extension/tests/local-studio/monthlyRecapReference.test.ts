/**
 * N5.5b: retrospectivas calculadas pelo app antigo para o app nativo conferir (`MonthlyRecapTest` em apps/android). O
 * teste refaz tudo com o código real e compara com `packages/audio-reference/reference/monthly-recap.json` (para
 * regravar: `npx vitest run monthlyRecapReference -u`). Os nomes são inventados.
 */
import { expect, it } from 'vitest';
import type { ListeningBucket, PersonalPlaylistTrack } from '../../src/android/androidBridge';
import { computeMonthlyRecap, formatDurationPtBr, listAvailableRecapMonths } from '../../src/local-studio/monthlyRecap';

/** [título, autor] como chegam dos downloads; vazio = só o da biblioteca vale. */
const SONGS: [string, string][] = [
  ['Banda Aurora - Brisa Um ft. Outro (Official Video)', 'Canal Reup'],
  ['Brisa Dois', 'Banda Aurora - Topic'],
  ['Ágata', 'BandaAuroraVEVO'],
  ['Horizonte Calmo', 'CantoraDemoVEVO'],
  ['horizonte', 'cantora demo'],
  ['Zelo', 'BANDA AURORA'],
  ['Água', ''],
  ['', ''],
  ['', 'Sem Título'],
  ['Наугад', 'Артист'],
  ['うみ', 'だれか'],
  ['Éter [slowed + reverb].m4a', 'Dupla Á & B'],
  ['  Bruma  ', '  Dupla A & B  '],
];
const EFFECTS: [string, string][] = [
  ['original', 'Original (sem efeito)'],
  ['slowed-reverb', 'Slowed + Reverb'],
  ['slowed-reverb+rain', 'Slowed + Reverb + Chuva'],
  ['custom:manual', 'Personalizado'],
];

// números sempre iguais, sem sorteio
function numbers(seed: number) {
  let x = seed;
  return (max: number) => {
    x = (x * 1103515245 + 12345) % 2147483648;
    return Math.floor((x / 2147483648) * max);
  };
}

function bucket(dateKey: string, song: number, effect: number, listenedSeconds: number, playCount: number): ListeningBucket {
  const [trackTitle, trackAuthor] = SONGS[song]!;
  const [effectId, effectLabel] = EFFECTS[effect]!;
  return { dateKey, monthKey: dateKey.slice(0, 7), trackId: `t${song}`, trackTitle, trackAuthor, effectId, effectLabel, listenedSeconds, playCount, updatedAtMs: 1 };
}

function many(seed: number, count: number, seconds: number): ListeningBucket[] {
  const next = numbers(seed);
  return Array.from({ length: count }, () => {
    const day = `2026-${String(10 + next(3)).padStart(2, '0')}-${String(1 + next(28)).padStart(2, '0')}`;
    return bucket(day, next(SONGS.length), next(EFFECTS.length), next(seconds), 1 + next(4));
  });
}

// meio-dia em UTC: o mesmo dia em quase todo fuso
const noon = (y: number, m: number, d: number) => Date.UTC(y, m - 1, d, 12);
const track = (id: string, title: string, author: string) => ({ id, title, author }) as PersonalPlaylistTrack;
const LIBRARY = [track('t7', 'Nome da Biblioteca', 'Banda da Biblioteca - Topic'), track('t6', 'Outro nome', 'Autor da Biblioteca')];

const SNAPSHOTS: [string, number, ListeningBucket[]][] = [
  ['vazio', 0, []],
  ['só o começo', noon(2026, 11, 20), []],
  ['sem data de começo', 0, many(1, 12, 900)],
  ['um mês cheio', noon(2026, 10, 1), many(2, 160, 2400)],
  ['começou no meio do mês', noon(2026, 11, 15), many(3, 120, 600)],
  ['empates', noon(2026, 10, 1), SONGS.flatMap((_, i) => [bucket('2026-12-03', i, i % 4, 60, 1), bucket('2026-12-05', i, (i + 1) % 4, 60, 1)])],
  ['só contagem', noon(2026, 10, 1), [bucket('2026-12-01', 1, 1, 0, 2)]],
  ['depois de hoje', noon(2026, 12, 1), [bucket('2027-02-10', 3, 0, 30, 1), bucket('2026-11-02', 3, 0, 30, 1)]],
];

it('gera as retrospectivas que o app nativo confere', async () => {
  const now = noon(2026, 12, 20);
  const cases = SNAPSHOTS.map(([name, startedAtMs, buckets]) => {
    const snapshot = { version: 1 as const, startedAtMs, buckets };
    const months = listAvailableRecapMonths(snapshot, now);
    const recaps = months.map((month) => {
      const r = computeMonthlyRecap(snapshot, month, LIBRARY);
      return {
        month, label: r.monthLabel, since: r.trackingStartedLabelPtBr, hasData: r.hasData,
        seconds: r.totalListenedSeconds, plays: r.totalPlays, tracks: r.uniqueTracksCount, artists: r.uniqueArtistsCount, days: r.uniqueDaysCount,
        topTracks: r.topTracks.map((t) => [t.title, t.listenedSeconds]),
        topArtists: r.topArtists.map((a) => [a.artistName, a.listenedSeconds]),
        effect: r.favoriteEffect && [r.favoriteEffect.effectLabel, r.favoriteEffect.listenedSeconds, r.favoriteEffect.sharePercent],
        peakDay: r.peakDay && [r.peakDay.labelPtBr, r.peakDay.listenedSeconds],
      };
    });
    return { name, snapshot, months, recaps };
  });
  const durations = [0, 1, 59, 60, 61, 119, 3599, 3600, 3660, 7199, 7800, 360000].map((s) => [s, formatDurationPtBr(s)]);
  const list = (items: unknown[]) => `[\n${items.map((x) => JSON.stringify(x)).join(',\n')}\n]`;
  const json = `{"now":${now},\n"library":${JSON.stringify(LIBRARY)},\n"durations":${JSON.stringify(durations)},\n"cases":${list(cases)}}\n`;
  await expect(json).toMatchFileSnapshot('../../../../packages/audio-reference/reference/monthly-recap.json');
});
