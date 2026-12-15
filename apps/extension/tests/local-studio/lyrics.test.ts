import { describe, expect, it, vi } from 'vitest';
import {
  DEFAULT_LRCLIB_BASE_URL,
  chooseBestLyricsCandidates,
  cleanLyricsArtistName,
  cleanLyricsTrackTitle,
  collapseRepeatedSubtitleLrc,
  convertVttOrSrtToLrc,
  createAndroidBridgeLyricsProvider,
  createRateLimitedLyricsProvider,
  extractEmbeddedLyricsFromArrayBuffer,
  extractPrimaryArtistName,
  findActiveLyricsLineIndex,
  hasSpeedVariantTag,
  mapLyricsLineToTrackTime,
  mapLyricsTime,
  parseLrc,
  parseStoredLyricsJson,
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

  it('limpa títulos em português, DVD, acústico, remix e canais brasileiros sem apagar nomes legítimos (B1)', () => {
    expect(
      cleanLyricsTrackTitle('Banda Aurora - Noite de Verão (Ao Vivo) [Videoclipe Oficial].mp3'),
    ).toEqual({
      title: 'Noite de Verão',
      inferredArtist: 'Banda Aurora',
    });
    expect(
      cleanLyricsTrackTitle('Cantor Alfa - Chuva Fina (Acústico) [DVD Turnê Sul] (Prod. Produtor Demo)'),
    ).toEqual({
      title: 'Chuva Fina',
      inferredArtist: 'Cantor Alfa',
    });
    expect(
      cleanLyricsTrackTitle('Banda Aurora - Vento Calmo (DJ Teste Remix) [Ultra Slowed + Reverb]'),
    ).toEqual({
      title: 'Vento Calmo',
      inferredArtist: 'Banda Aurora',
    });
    expect(
      cleanLyricsTrackTitle('Cantor Alfa - Brisa do Mar Participação Cantora Beta - Videoclipe Oficial'),
    ).toEqual({
      title: 'Brisa do Mar',
      inferredArtist: 'Cantor Alfa',
    });
    expect(
      cleanLyricsTrackTitle('Lua Nova (Participação Especial de Convidado) [Com Letra]'),
    ).toEqual({
      title: 'Lua Nova',
      inferredArtist: null,
    });

    expect(cleanLyricsArtistName('Banda Aurora Canal Oficial')).toBe('Banda Aurora');
    expect(cleanLyricsArtistName('Produtora Sul Oficial - Topic')).toBe('Produtora Sul');
    expect(cleanLyricsArtistName('Estúdio Fictício Records')).toBe('Estúdio Fictício');
    expect(cleanLyricsArtistName('Cantor Alfa Músicas')).toBe('Cantor Alfa');
    expect(cleanLyricsArtistName('Oficial')).toBe('Oficial');
  });

  it('detecta tags de velocidade e extrai artista principal sem quebrar duplas com "e" (B1)', () => {
    expect(hasSpeedVariantTag('Brisa Fictícia (Ultra Slowed + Reverb)')).toBe(true);
    expect(hasSpeedVariantTag('Horizonte - Sped Up [TikTok Version]')).toBe(true);
    expect(hasSpeedVariantTag('Batida Noturna (0.85x)')).toBe(true);
    expect(hasSpeedVariantTag('Noite de Verão (Ao Vivo) [DJ Teste Remix]')).toBe(false);
    expect(hasSpeedVariantTag('Chuva Fina (Acústico)')).toBe(false);

    expect(extractPrimaryArtistName('Cantor Alfa, Cantora Beta')).toBe('Cantor Alfa');
    expect(extractPrimaryArtistName('Cantor Alfa & Cantora Beta')).toBe('Cantor Alfa');
    expect(extractPrimaryArtistName('MC Norte x DJ Sul')).toBe('MC Norte');
    expect(extractPrimaryArtistName('Cantor Alfa feat. Convidado')).toBe('Cantor Alfa');
    expect(extractPrimaryArtistName('Cantor Alfa part. Cantora Beta')).toBe('Cantor Alfa');
    expect(extractPrimaryArtistName('Banda Sol e Mar')).toBe('Banda Sol e Mar');
    expect(extractPrimaryArtistName('DJ X')).toBe('DJ X');
  });

  it('ignora penalidade de duração em faixas slowed e prioriza artista principal em parcerias (B1)', () => {
    // Arquivo já desacelerado (235 s) contra faixa original (180 s, diff = 55 s > 45 s):
    // sem ignoreDurationPenalty, o candidato parcial de 235 s venceria pela diferença de 0 s.
    const candidatesSpeed = [
      {
        id: 'wrong-partial-235',
        trackName: 'Vento Calmo',
        artistName: 'Outro Artista & Banda Aurora',
        durationSeconds: 235,
        syncedLyrics: '[00:05.00]Versão errada',
        plainLyrics: null,
        source: 'lrclib' as const,
      },
      {
        id: 'exact-orig-180',
        trackName: 'Vento Calmo',
        artistName: 'Banda Aurora',
        durationSeconds: 180,
        syncedLyrics: '[00:04.00]Verso original',
        plainLyrics: null,
        source: 'lrclib' as const,
      },
    ];
    const rankedSpeed = chooseBestLyricsCandidates(candidatesSpeed, {
      trackName: 'Vento Calmo',
      artistName: 'Banda Aurora',
      durationSeconds: 235,
      ignoreDurationPenalty: true,
    });
    expect(rankedSpeed[0]?.id).toBe('exact-orig-180');

    // Parceria: prioriza candidato do artista principal sobre faixa homônima de terceiro
    const rankedCollab = chooseBestLyricsCandidates(
      [
        {
          id: 'homonimo-terceiro',
          trackName: 'Chuva Fina',
          artistName: 'Terceiro Desconhecido',
          durationSeconds: 190,
          syncedLyrics: '[00:05.00]Outra letra',
          plainLyrics: null,
          source: 'lrclib' as const,
        },
        {
          id: 'artista-principal',
          trackName: 'Chuva Fina',
          artistName: 'Cantor Alfa',
          durationSeconds: 190,
          syncedLyrics: '[00:05.00]Letra certa',
          plainLyrics: null,
          source: 'lrclib' as const,
        },
      ],
      {
        trackName: 'Chuva Fina',
        artistName: 'Cantor Alfa & Cantora Beta',
        durationSeconds: 190,
      },
    );
    expect(rankedCollab[0]?.id).toBe('artista-principal');
  });
});

function vttTime(ms: number): string {
  const pad = (n: number, size = 2) => String(n).padStart(size, '0');
  return `${pad(Math.floor(ms / 3_600_000))}:${pad(Math.floor(ms / 60_000) % 60)}:${pad(
    Math.floor(ms / 1000) % 60,
  )}.${pad(ms % 1000, 3)}`;
}

describe('legendas do YouTube sem frases repetidas', () => {
  it('remove o eco da legenda rolante automática', () => {
    const vtt = [
      'WEBVTT',
      'Kind: captions',
      '',
      '00:00:01.000 --> 00:00:03.000 align:start position:0%',
      ' ',
      'primeira<00:00:01.400><c> linha</c><00:00:01.800><c> falsa</c>',
      '',
      '00:00:03.000 --> 00:00:03.010 align:start position:0%',
      'primeira linha falsa',
      ' ',
      '',
      '00:00:03.010 --> 00:00:05.000 align:start position:0%',
      'primeira linha falsa',
      'segunda<00:00:03.500><c> frase</c><00:00:04.000><c> inventada</c>',
      '',
      '00:00:05.000 --> 00:00:05.010 align:start position:0%',
      'segunda frase inventada',
      ' ',
      '',
      '00:00:05.010 --> 00:00:07.000 align:start position:0%',
      'segunda frase inventada',
      'terceira<c> parte</c>',
    ].join('\n');

    expect(convertVttOrSrtToLrc(vtt)).toBe(
      '[00:01.00]primeira linha falsa\n[00:03.01]segunda frase inventada\n[00:05.01]terceira parte',
    );
  });

  it('junta os quadros do karaokê e mantém o refrão que volta depois', () => {
    const frames = [
      '<c.colorA>\u200B</c><c.colorB>re</c><c.colorA>frão de teste aqui</c>',
      '<c.colorB>refrão</c><c.colorA> de teste aqui</c>',
      '<c.colorB>refrão de tes</c><c.colorA>te aqui</c>',
      '<c.colorB>refrão de teste aqui</c>',
    ];
    const cues = ['WEBVTT', ''];
    let ms = 10_000;
    for (const frame of frames) {
      for (let copy = 0; copy < 2; copy += 1) {
        cues.push(`${vttTime(ms)} --> ${vttTime(ms + 300)} position:50%`, frame, '');
      }
      ms += 300;
    }
    cues.push(`${vttTime(12_000)} --> ${vttTime(14_000)}`, 'verso do meio', '');
    cues.push(`${vttTime(20_000)} --> ${vttTime(21_000)}`, 'refrão de teste aqui', '');

    expect(convertVttOrSrtToLrc(cues.join('\n'))).toBe(
      '[00:10.00]refrão de teste aqui\n[00:12.00]verso do meio\n[00:20.00]refrão de teste aqui',
    );
  });

  it('mantém linha que de fato se repete na legenda rolante', () => {
    const vtt = [
      'WEBVTT',
      '',
      '00:00:01.000 --> 00:00:02.000',
      'ei ei',
      '',
      '00:00:02.000 --> 00:00:03.000',
      'ei ei',
      'ei ei',
    ].join('\n');
    expect(convertVttOrSrtToLrc(vtt)).toBe('[00:01.00]ei ei\n[00:02.00]ei ei');
  });

  it('conserta letra antiga salva com a mesma frase repetida em sequência', () => {
    const oldLrc = [
      '[00:11.22]\u200B re frão de teste\u200B',
      '[00:11.32]\u200B refrão de tes te\u200B',
      '[00:11.52]\u200B refrão de teste\u200B',
      '[00:13.80]outro verso falso',
      '[00:13.99]outro  verso falso',
      '[00:40.00]refrão de teste',
    ].join('\n');
    expect(collapseRepeatedSubtitleLrc(oldLrc)).toBe(
      '[00:11.22]refrão de teste\n[00:13.80]outro verso falso\n[00:40.00]refrão de teste',
    );
    const clean = '[00:01.00]linha um\n[00:05.00]linha dois';
    expect(collapseRepeatedSubtitleLrc(clean)).toBe(clean);

    const record = parseStoredLyricsJson(
      JSON.stringify({
        version: 1,
        trackKey: 'yt-teste',
        syncedLyrics: oldLrc,
        source: 'youtube-subtitles',
      }),
    );
    expect(record?.syncedLyrics).toBe(
      '[00:11.22]refrão de teste\n[00:13.80]outro verso falso\n[00:40.00]refrão de teste',
    );
    const lrclib = parseStoredLyricsJson(
      JSON.stringify({ version: 1, trackKey: 'x', syncedLyrics: oldLrc, source: 'lrclib' }),
    );
    expect(lrclib?.syncedLyrics).toBe(oldLrc);
  });
});

describe('busca em cadeia pela ponte do Android (Etapa 15.2)', () => {
  function fakeBridge() {
    const scope = globalThis as unknown as {
      __SLOWCORE_LYRICS_SEARCH_RESULT__?: (id: string, json: string) => void;
    };
    const reply = (id: string) =>
      queueMicrotask(() =>
        scope.__SLOWCORE_LYRICS_SEARCH_RESULT__?.(
          id,
          JSON.stringify({
            ok: true,
            candidates: [
              {
                id: 'auto-abcDEF12345',
                trackName: 'Canção Inventada',
                artistName: 'Banda Falsa',
                durationSeconds: 200,
                syncedLyrics: '[00:01.00]linha aproximada',
                plainLyrics: null,
                source: 'youtube-auto-captions',
              },
            ],
          }),
        ),
      );
    return {
      requestLyricsSearch: vi.fn((id: string) => {
        reply(id);
        return true;
      }),
      requestLyricsChainSearch: vi.fn((id: string) => {
        reply(id);
        return true;
      }),
    };
  }

  it('usa a cadeia para faixa do YouTube e a busca simples para arquivo local', async () => {
    const bridge = fakeBridge();
    const provider = createAndroidBridgeLyricsProvider(bridge as never);

    const fromYoutube = await provider.search({
      trackName: 'Canção Inventada',
      artistName: 'Banda Falsa',
      trackKey: 'yt-abcDEF12345',
      durationSeconds: 199.6,
    });
    expect(bridge.requestLyricsChainSearch).toHaveBeenCalledWith(
      expect.any(String),
      'yt-abcDEF12345',
      'Canção Inventada',
      'Banda Falsa',
      200,
    );
    expect(fromYoutube.candidates[0]?.source).toBe('youtube-auto-captions');

    await provider.search({ trackName: 'Outra', artistName: '', trackKey: 'local:arquivo.mp3' });
    expect(bridge.requestLyricsSearch).toHaveBeenCalledTimes(1);
    expect(bridge.requestLyricsChainSearch).toHaveBeenCalledTimes(1);
  });
});
