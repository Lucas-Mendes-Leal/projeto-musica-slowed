/**
 * N5.4a: letras lidas pelo app antigo para o app nativo conferir (`LyricsTextTest` em apps/android). O teste refaz tudo
 * com o código real e compara com `packages/audio-reference/reference/lyrics.json` (para regravar:
 * `npx vitest run lyricsReference -u`). As frases são inventadas.
 */
import { expect, it } from 'vitest';
import {
  findActiveLyricsLineIndex,
  mapLyricsLineToTrackTime,
  mapLyricsTime,
  parseLrc,
  parseStoredLyricsJson,
} from '../../src/local-studio/lyrics';

const TEXTS: [string, string][] = [
  ['simples', '[00:10.00]Primeira linha\n[00:20.50]Segunda linha'],
  ['fora de ordem', '[00:20]Depois\n[00:10]Antes\n[00:10]Antes também'],
  ['vários tempos na linha', '[00:05.1][01:05.12][02:05.123]Refrão inventado'],
  ['tempo com vírgula', '[00:05,5]Vírgula'],
  ['minutos compridos', '[123:45.67]Muito longe'],
  ['segundos inválidos', '[00:60.00]Não vale\n[00:59.99]Vale'],
  ['só tempo inválido', '[00:75]Fica como texto'],
  ['metadados', '[ti:Música]\n[ar:Alguém]\n[al:Disco]\n[length: 3:20]\n[00:01.00]Começo'],
  ['ajuste positivo', '[offset:+500]\n[00:01.00]Linha'],
  ['ajuste negativo', '[OFFSET: -1250 ]\n[00:01.00]Linha'],
  ['ajuste sem tempo', '[offset:500]\nSó texto'],
  ['linha vazia com tempo', '[00:01.00]\n[00:02.00]   \n[00:03.00]Depois do silêncio'],
  ['tempo por palavra', '[00:01.00]<00:01.00>Uma <00:01.50>palavra  <00:02.00>por vez'],
  ['quebras do Windows', '[00:01.00]Um\r\n[00:02.00]Dois\r[00:03.00]Três\r\n'],
  ['espaços especiais', '\uFEFF[00:01.00]\u00A0Com\u00A0\u2003espaços\u3000largos\u00A0'],
  ['texto no meio dos tempos', '[00:01.00]Um [00:02.00]dois'],
  ['misturado', 'Sem tempo\n[00:02.00]Com tempo\nSem tempo de novo'],
  ['só texto', '  Um verso  \n\n Outro verso \n[Refrão]\nMais um'],
  ['colchetes que parecem metadado', '[Coro: todos]\nTexto\n[abc:def]'],
  ['emoji e acentos', '[00:01.00]Coração 💜 ção'],
  ['só espaços', ' \n\t\n '],
];

const base = {
  version: 1, trackKey: 'yt-abcdefghijk', title: 'Música', artist: 'Artista', durationSeconds: 180,
  syncedLyrics: '[00:01.00]Linha', plainLyrics: null, source: 'lrclib', offsetSeconds: 0, useDurationRatio: false, savedAtMs: 1000,
};
const KARAOKE = [
  '[00:01.00]Uma fra se cor tada', '[00:01.50]Uma frase cortada', '[00:02.40]uma frase, cortada!', '[00:09.00]Uma frase cortada',
  '[00:10.00]Outra\u200B  frase', '[ti:x]', '[00:75.00]Estranha', '[00:12:50]♪', '[00:13:00]♪',
].join('\n');
const STORED: [string, unknown][] = [
  ['completo', base],
  ['legenda repetida', { ...base, source: 'youtube-subtitles', syncedLyrics: KARAOKE }],
  ['legenda sem repetir', { ...base, source: 'youtube-subtitles', syncedLyrics: '[00:01.00]Um\r\n[00:02.00]Dois' }],
  ['repetida de outra fonte', { ...base, syncedLyrics: KARAOKE }],
  ['só texto', { ...base, syncedLyrics: null, plainLyrics: 'Um\nDois' }],
  ['tempo em branco', { ...base, syncedLyrics: ' \u00A0', plainLyrics: 'Um' }],
  ['sem letra', { ...base, syncedLyrics: null }],
  ['outra versão', { ...base, version: 2 }],
  ['sem campos', { version: 1, plainLyrics: 'Um' }],
  ['campos de outro tipo', { ...base, trackKey: 5, title: null, artist: [], durationSeconds: '180', source: 9, offsetSeconds: '1', savedAtMs: 'x' }],
  ['números quebrados', { ...base, durationSeconds: 180.5, offsetSeconds: 1.26, savedAtMs: 1000.9, useDurationRatio: true }],
  ['meio negativo', { ...base, offsetSeconds: -0.25, durationSeconds: -3 }],
  ['ajuste enorme', { ...base, offsetSeconds: 900 }],
];

const LINE_TIMES = [1, 5, 5, 10.5, 60, 61, 200];

it('gera as letras para o app nativo', async () => {
  const texts = TEXTS.map(([name, raw]) => ({ name, raw, parsed: parseLrc(raw) }));
  const stored = [
    ...STORED.map(([name, file]): [string, string] => [name, JSON.stringify(file)]),
    ['não é JSON', '{estragado'] as [string, string],
    ['lista', '[1]'] as [string, string],
    ['vazio', ''] as [string, string],
  ].map(([name, raw]) => ({ name, raw, record: parseStoredLyricsJson(raw) }));

  const lines = LINE_TIMES.map((timeSeconds) => ({ timeSeconds, text: '' }));
  const times = [0, 0.96, 4.9, 10.45, 59.5, 300].flatMap((t) =>
    [0, 0.5, -2, 60].flatMap((offset) =>
      [0, -0.5].flatMap((tag) =>
        ([[0, 0, true], [200, 0, true], [200, 180, false], [250, 200, true], [1000, 100, true], [50, 200, true], [1, 200, true], [200, 250, true], [12, 12, true]] as const).map(
          ([track, lyrics, ratio]) => {
            const options = {
              offsetSeconds: offset, offsetTagSeconds: tag, trackDurationSeconds: track, lyricsDurationSeconds: lyrics, useDurationRatio: ratio,
            };
            const mapped = mapLyricsTime(t, options);
            return { t, offset, tag, track, lyrics, ratio, mapped, back: mapLyricsLineToTrackTime(t, options), active: findActiveLyricsLineIndex(lines, mapped) };
          },
        ),
      ),
    ),
  );
  const list = (items: unknown[]) => `[\n${items.map((x) => JSON.stringify(x)).join(',\n')}\n]`;
  const json = `{"texts":${list(texts)},\n"stored":${list(stored)},\n"lineTimes":${JSON.stringify(LINE_TIMES)},\n"times":${list(times)}}\n`;
  await expect(json).toMatchFileSnapshot('../../../../packages/audio-reference/reference/lyrics.json');
});
