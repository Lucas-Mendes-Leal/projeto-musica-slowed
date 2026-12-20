/**
 * N5.4c: legendas convertidas e letras embutidas lidas pelo app antigo, para o app nativo conferir (`LyricsImportTest` em
 * apps/android). Compara com `packages/audio-reference/reference/lyrics-files.json` (para regravar:
 * `npx vitest run lyricsFilesReference -u`). As frases são inventadas.
 */
import { expect, it } from 'vitest';
import { convertVttOrSrtToLrc, extractEmbeddedLyricsFromArrayBuffer } from '../../src/local-studio/lyrics';

const SUBTITLES: [string, string][] = [
  ['vtt', 'WEBVTT\nKind: captions\n\n00:01.000 --> 00:03.000\nPrimeira frase\n\n00:00:04.250 --> 00:00:06.000 align:start\nSegunda\nfrase\n'],
  ['srt do Windows', '1\r\n00:00:01,000 --> 00:00:02,000\r\n<i>Uma</i> frase\r\n\r\n2\r\n01:02:03,5 --> 01:02:04,55\r\n{\\an8}Outra &amp; mais\r\n'],
  ['rolante', 'WEBVTT\n\n00:01.000 --> 00:03.000\nUm\n\n00:03.000 --> 00:05.000\nUm\nDois\n\n00:05.000 --> 00:07.000\nDois\nTrês\n'],
  ['karaokê', 'WEBVTT\n\n00:01.000 --> 00:01.500\n<c>Can</c>tando\n\n00:01.500 --> 00:02.000\nCantando\n\n00:02.300 --> 00:03.000\ncantando!\n\n00:09.000 --> 00:10.000\nCantando\n'],
  ['comentários', 'WEBVTT\n\n00:01.000 --> 00:02.000\nNOTE só um aviso\nNotei você\n\n00:03.000 --> 00:04.000\nnote\n'],
  ['números colados', '1\n00:00:01,000 --> 00:00:02,000\nUm\n \n2\n00:00:03,000 --> 00:00:04,000\nDois\n'],
  ['fim antes do começo', '00:05.000 --> 00:04.000\nAo contrário\n'],
  ['linha só com espaço', '00:05.000 --> 00:06.000\n \nDepois do espaço\n'],
  ['não é legenda', 'Uma letra comum\nsem tempo'],
  ['vazia', ' \n '],
];

const utf8 = (text: string) => [...new TextEncoder().encode(text)];
const latin = (text: string) => [...text].map((c) => c.charCodeAt(0));
const utf16le = (text: string) => [...text].flatMap((c) => [c.charCodeAt(0) & 0xff, c.charCodeAt(0) >> 8]);
const utf16be = (text: string) => [...text].flatMap((c) => [c.charCodeAt(0) >> 8, c.charCodeAt(0) & 0xff]);
const be = (n: number) => [(n >>> 24) & 0xff, (n >>> 16) & 0xff, (n >>> 8) & 0xff, n & 0xff];
const le = (n: number) => be(n).reverse();
const safe = (n: number) => [(n >> 21) & 0x7f, (n >> 14) & 0x7f, (n >> 7) & 0x7f, n & 0x7f];

const frame = (id: string, body: number[], version = 3) => [...latin(id), ...(version === 4 ? safe : be)(body.length), 0, 0, ...body];
const id3 = (frames: number[], version = 3, extended: number[] = []) => {
  const body = [...extended, ...frames, ...Array<number>(20).fill(0)];
  return [...latin('ID3'), version, 0, extended.length ? 0x40 : 0, ...safe(body.length), ...body, 0xff, 0xfb, 1, 2, 3];
};
const uslt = (encoding: number, text: number[], wide = false) => [encoding, ...latin('por'), ...(wide ? [0xff, 0xfe, 65, 0, 0, 0] : [65, 0]), ...text];
const sylt = (format: number, lines: [string, number][]) => [3, ...latin('por'), format, 1, 0, ...lines.flatMap(([text, ms]) => [...utf8(text), 0, ...be(ms)])];
const cover = frame('APIC', Array<number>(300).fill(7));
const atom = (name: string, body: number[]) => [...be(body.length + 8), ...latin(name), ...body];
const m4a = (text: string) => [...atom('ftyp', latin('M4A ')), ...atom('moov', atom('udta', atom('\u00a9lyr', atom('data', [0, 0, 0, 1, 0, 0, 0, 0, ...utf8(text)]))))];
const comments = (items: string[]) => [...le(4), ...latin('demo'), ...le(items.length), ...items.flatMap((c) => [...le(utf8(c).length), ...utf8(c)])];
const flac = (items: string[]) => {
  const body = comments(items);
  return [...latin('fLaC'), 0, 0, 0, 34, ...Array<number>(34).fill(1), 0x84, ...be(body.length).slice(1), ...body];
};

const EMBEDDED: [string, number[]][] = [
  ['mp3 só texto', id3([...cover, ...frame('USLT', uslt(3, utf8('Coração\nde mentira')))])],
  ['mp3 versão 4', id3(frame('USLT', uslt(3, utf8('Verso '.repeat(60))), 4), 4)],
  ['mp3 com tempo no texto', id3(frame('USLT', uslt(3, utf8('[00:02.00]Letra no MP3'))))],
  ['mp3 utf-16', id3(frame('USLT', uslt(1, [0xff, 0xfe, ...utf16le('Coração\n💜')], true)))],
  ['mp3 utf-16 ao contrário', id3(frame('USLT', uslt(1, [0xfe, 0xff, ...utf16be('Coração')], true)))],
  ['mp3 utf-16 sem marca', id3(frame('USLT', [2, ...latin('por'), 0, 0, ...utf16be('Coração')]))],
  ['mp3 com os tempos à parte', id3([...frame('USLT', uslt(3, utf8('Um\nDois'))), ...frame('SYLT', sylt(2, [['Um', 1000], ['', 1500], ['Dois', 62_345]]))])],
  ['mp3 com tempos em quadros', id3(frame('SYLT', sylt(1, [['Um', 1000]])))],
  ['mp3 com cabeçalho extra', id3(frame('USLT', uslt(3, utf8('Depois do extra'))), 3, [0, 0, 0, 10, 0, 0, 0, 0, 0, 0])],
  ['mp3 com texto vazio', id3([...frame('USLT', uslt(3, [0, 0])), ...frame('USLT', uslt(3, utf8('Segundo')))])],
  ['mp3 versão 2', id3(frame('USLT', uslt(3, utf8('Não lido'))), 2)],
  ['mp3 sem letra', id3(cover)],
  ['m4a', m4a('Coração no M4A\u0000')],
  ['m4a com tempo', m4a('[00:03.00]Um\n[00:05.00]Dois')],
  ['m4a vazio', m4a(' ')],
  ['flac com tempo e sem', flac(['TITLE=Nada', 'lyrics=[00:08.00]Com tempo', 'UNSYNCEDLYRICS=Sem tempo', 'USLT=Outra'])],
  ['flac sem tempo', flac(['Lyrics = Só texto = assim', 'SYNCEDLYRICS=Segunda', 'LYRICS='])],
  ['flac sem letra', flac(['TITLE=Nada', 'semigual'])],
  ['opus', [...latin('OggS'), ...Array<number>(30).fill(0), ...latin('OpusTags'), ...comments(['LYRICS=No Opus']), ...Array<number>(30).fill(9)]],
  ['ogg', [...latin('OggS'), ...Array<number>(30).fill(0), 3, ...latin('vorbis'), ...comments(['LYRICS=No Ogg']), ...Array<number>(30).fill(9)]],
  ['outro arquivo', latin('RIFF....WAVEfmt                 ')],
];

it('gera as letras de arquivo para o app nativo', async () => {
  const subtitles = SUBTITLES.map(([name, raw]) => ({ name, raw, lrc: convertVttOrSrtToLrc(raw) }));
  const embedded = EMBEDDED.map(([name, bytes]) => ({
    name, base64: btoa(String.fromCharCode(...bytes)), found: extractEmbeddedLyricsFromArrayBuffer(new Uint8Array(bytes).buffer),
  }));
  const list = (items: unknown[]) => `[\n${items.map((x) => JSON.stringify(x)).join(',\n')}\n]`;
  await expect(`{"subtitles":${list(subtitles)},\n"embedded":${list(embedded)}}\n`).toMatchFileSnapshot(
    '../../../../packages/audio-reference/reference/lyrics-files.json',
  );
});
