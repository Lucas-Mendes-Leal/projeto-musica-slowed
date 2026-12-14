import { describe, expect, it, vi } from 'vitest';
import {
  DEFAULT_LRCLIB_BASE_URL,
  chooseBestLyricsCandidates,
  cleanLyricsArtistName,
  cleanLyricsTrackTitle,
  convertVttOrSrtToLrc,
  createRateLimitedLyricsProvider,
  extractEmbeddedLyricsFromArrayBuffer,
  findActiveLyricsLineIndex,
  mapLyricsLineToTrackTime,
  mapLyricsTime,
  parseLrc,
  sanitizeLyricsProviderBaseUrl,
  type LyricsProvider,
} from '../../src/local-studio/lyrics';

function buildSyntheticId3UsltBuffer(lyricsText: string): ArrayBuffer {
  const payload = new TextEncoder().encode(lyricsText);
  // Header: encoding (0x03 UTF-8) + lang "por" + desc "\0" + text
  const frameSize = 1 + 3 + 1 + payload.length;
  const totalTagSize = 10 + frameSize;
  const out = new Uint8Array(10 + totalTagSize);
  out.set([0x49, 0x44, 0x33, 0x03, 0x00, 0x00], 0); // ID3v2.3
  out[6] = (totalTagSize >> 21) & 0x7f;
  out[7] = (totalTagSize >> 14) & 0x7f;
  out[8] = (totalTagSize >> 7) & 0x7f;
  out[9] = totalTagSize & 0x7f;

  // USLT frame
  out.set([0x55, 0x53, 0x4c, 0x54], 10);
  out[14] = (frameSize >>> 24) & 0xff;
  out[15] = (frameSize >>> 16) & 0xff;
  out[16] = (frameSize >>> 8) & 0xff;
  out[17] = frameSize & 0xff;
  out[20] = 0x03; // UTF-8
  out.set([0x70, 0x6f, 0x72, 0x00], 21); // "por" + empty desc \0
  out.set(payload, 25);
  return out.buffer;
}

function buildSyntheticMp4LyricsBuffer(lyricsText: string): ArrayBuffer {
  const textBytes = new TextEncoder().encode(lyricsText);
  const dataSize = 16 + textBytes.length;
  const lyrAtomSize = 8 + dataSize;
  const totalSize = 8 + lyrAtomSize;
  const out = new Uint8Array(totalSize);
  out.set([0x00, 0x00, 0x00, 0x08, 0x66, 0x74, 0x79, 0x70], 0); // ftyp

  const writeU32 = (pos: number, val: number) => {
    out[pos] = (val >>> 24) & 0xff;
    out[pos + 1] = (val >>> 16) & 0xff;
    out[pos + 2] = (val >>> 8) & 0xff;
    out[pos + 3] = val & 0xff;
  };
  writeU32(8, lyrAtomSize);
  out.set([0xa9, 0x6c, 0x79, 0x72], 12); // ©lyr
  writeU32(16, dataSize);
  out.set([0x64, 0x61, 0x74, 0x61], 20); // data
  out.set(textBytes, 32);
  return out.buffer;
}

function buildSyntheticFlacVorbisBuffer(fieldText: string): ArrayBuffer {
  const vendor = new TextEncoder().encode('test');
  const comment = new TextEncoder().encode(fieldText);
  const blockLen = 4 + vendor.length + 4 + 4 + comment.length;
  const out = new Uint8Array(4 + 4 + blockLen);
  out.set([0x66, 0x4c, 0x61, 0x43], 0); // fLaC
  out[4] = 0x84; // last block + type 4 (VORBIS_COMMENT)
  out[5] = (blockLen >> 16) & 0xff;
  out[6] = (blockLen >> 8) & 0xff;
  out[7] = blockLen & 0xff;
  const writeLE = (pos: number, val: number) => {
    out[pos] = val & 0xff;
    out[pos + 1] = (val >>> 8) & 0xff;
    out[pos + 2] = (val >>> 16) & 0xff;
    out[pos + 3] = (val >>> 24) & 0xff;
  };
  let p = 8;
  writeLE(p, vendor.length);
  p += 4;
  out.set(vendor, p);
  p += vendor.length;
  writeLE(p, 1);
  p += 4;
  writeLE(p, comment.length);
  p += 4;
  out.set(comment, p);
  return out.buffer;
}

describe('lyrics.ts (Etapa 14.5)', () => {
  it('limpa ruído do título e do nome do canal/artista', () => {
    expect(cleanLyricsTrackTitle('Banda Demo - Brisa Fictícia (Official Video) [HD] (slowed + reverb).m4a')).toEqual({
      title: 'Brisa Fictícia',
      inferredArtist: 'Banda Demo',
    });
    expect(cleanLyricsTrackTitle('Banda Demo - Brisa Fictícia ft. Convidado (Official Music Video).m4a')).toEqual({
      title: 'Brisa Fictícia',
      inferredArtist: 'Banda Demo',
    });
    expect(cleanLyricsTrackTitle('Brisa Fictícia (feat. Convidado) [Official Audio]')).toEqual({
      title: 'Brisa Fictícia',
      inferredArtist: null,
    });
    expect(cleanLyricsTrackTitle('Horizonte Sintético - Sped Up [4K]')).toEqual({
      title: 'Horizonte Sintético',
      inferredArtist: null,
    });
    expect(cleanLyricsArtistName('Canal Demo - Topic')).toBe('Canal Demo');
    expect(cleanLyricsArtistName('ArtistaVEVO')).toBe('Artista');
  });

  it('interpreta formato LRC, múltiplas marcas na linha, offset e ignora LRC inválido', () => {
    const parsed = parseLrc(
      '[offset:500]\n[ti:Faixa Inventada]\n[00:05.00][00:25.00]Refrão de exemplo\n[00:12.40]Verso intermediário',
    );
    expect(parsed.synced).toBe(true);
    expect(parsed.offsetTagSeconds).toBe(0.5);
    expect(parsed.lines).toEqual([
      { timeSeconds: 5, text: 'Refrão de exemplo' },
      { timeSeconds: 12.4, text: 'Verso intermediário' },
      { timeSeconds: 25, text: 'Refrão de exemplo' },
    ]);

    const invalid = parseLrc('[99:88.00]Segundo inválido virou texto\nLinha comum');
    expect(invalid.synced).toBe(false);
    expect(invalid.plainText).toContain('Linha comum');

    const vttLrc = convertVttOrSrtToLrc(
      'WEBVTT\n\n00:00:04.500 --> 00:00:07.000\nTexto de legenda sintética',
    );
    expect(vttLrc).toBe('[00:04.50]Texto de legenda sintética');
  });

  it('ranqueia candidatos e mapeia tempo com proporção para áudio já lento', () => {
    const ranked = chooseBestLyricsCandidates(
      [
        {
          id: 'plain-1',
          trackName: 'Som Fictício',
          artistName: 'Banda Demo',
          durationSeconds: 180,
          syncedLyrics: null,
          plainLyrics: 'Texto sem tempo',
          source: 'lrclib',
        },
        {
          id: 'sync-wrong-dur',
          trackName: 'Som Fictício',
          artistName: 'Banda Demo',
          durationSeconds: 290,
          syncedLyrics: '[00:05.00]Outro tempo',
          plainLyrics: null,
          source: 'lrclib',
        },
        {
          id: 'sync-exact',
          trackName: 'Som Fictício',
          artistName: 'Banda Demo',
          durationSeconds: 181,
          syncedLyrics: '[00:10.00]Linha certa',
          plainLyrics: null,
          source: 'lrclib',
        },
      ],
      { trackName: 'Som Fictício', artistName: 'Banda Demo', durationSeconds: 180 },
    );
    expect(ranked[0]?.id).toBe('sync-exact');

    // Música baixada já em Slowed (200 s em vez de 170 s): ajusta por proporção e volta no toque
    const mapped = mapLyricsTime(100, {
      trackDurationSeconds: 200,
      lyricsDurationSeconds: 170,
      useDurationRatio: true,
      offsetSeconds: 0.5,
    });
    expect(mapped).toBeCloseTo(85.5, 2);

    const seekPos = mapLyricsLineToTrackTime(85.5, {
      trackDurationSeconds: 200,
      lyricsDurationSeconds: 170,
      useDurationRatio: true,
      offsetSeconds: 0.5,
    });
    expect(seekPos).toBeCloseTo(100, 2);

    const lines = [
      { timeSeconds: 4, text: 'Linha A' },
      { timeSeconds: 12, text: 'Linha B' },
      { timeSeconds: 24, text: 'Linha C' },
    ];
    expect(findActiveLyricsLineIndex(lines, 15)).toBe(1);
  });

  it('lê letras embutidas offline de ID3v2, MP4 ©lyr e FLAC Vorbis e respeita 1 req/s', async () => {
    const id3Res = extractEmbeddedLyricsFromArrayBuffer(
      buildSyntheticId3UsltBuffer('[00:02.00]Letra dentro do MP3'),
    );
    expect(id3Res?.syncedLyrics).toBe('[00:02.00]Letra dentro do MP3');

    const mp4Res = extractEmbeddedLyricsFromArrayBuffer(
      buildSyntheticMp4LyricsBuffer('Verso embutido no M4A'),
    );
    expect(mp4Res?.plainLyrics).toBe('Verso embutido no M4A');

    const flacRes = extractEmbeddedLyricsFromArrayBuffer(
      buildSyntheticFlacVorbisBuffer('LYRICS=[00:08.00]Verso no FLAC'),
    );
    expect(flacRes?.syncedLyrics).toBe('[00:08.00]Verso no FLAC');

    expect(sanitizeLyricsProviderBaseUrl('http://inseguro.com')).toBe(DEFAULT_LRCLIB_BASE_URL);
    expect(sanitizeLyricsProviderBaseUrl('https://espelho.local/')).toBe('https://espelho.local');

    let clock = 5_000;
    const waits: number[] = [];
    const inner: LyricsProvider = {
      name: 'mock',
      search: vi.fn(async () => ({ ok: true, candidates: [] })),
    };
    const limited = createRateLimitedLyricsProvider(inner, {
      minIntervalMs: 1000,
      nowFn: () => clock,
      sleepFn: async (ms) => {
        waits.push(ms);
        clock += ms;
      },
    });
    await limited.search({ trackName: 'Um', artistName: 'A' });
    clock += 200;
    await limited.search({ trackName: 'Dois', artistName: 'A' });
    expect(waits).toEqual([800]);
  });
});
