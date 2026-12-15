import { act, renderHook, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { chooseBestLyricsCandidates, type LyricsCandidate } from '../../src/local-studio/lyrics';
import { useTrackLyrics } from '../../src/local-studio/useTrackLyrics';

type Scope = {
  SlowCoreAndroid?: Record<string, unknown>;
  __SLOWCORE_LYRICS_SEARCH_RESULT__?: (id: string, json: string) => void;
};
const scope = globalThis as unknown as Scope;

const candidates: LyricsCandidate[] = [
  {
    id: 'auto-abcDEF12345',
    trackName: 'Canção Inventada',
    artistName: 'Banda Falsa',
    durationSeconds: 200,
    syncedLyrics: '[00:01.00]linha aproximada',
    plainLyrics: null,
    source: 'youtube-auto-captions',
  },
  {
    id: 'ytm-abcDEF12345',
    trackName: 'Canção Inventada',
    artistName: 'Banda Falsa',
    durationSeconds: 200,
    syncedLyrics: null,
    plainLyrics: 'linha exata',
    source: 'youtube-music',
  },
];

afterEach(() => {
  delete scope.SlowCoreAndroid;
  delete scope.__SLOWCORE_LYRICS_SEARCH_RESULT__;
});

describe('letra em várias fontes (Etapa 15.3)', () => {
  it('põe a legenda automática abaixo de qualquer letra exata', () => {
    const ranked = chooseBestLyricsCandidates(candidates, {
      trackName: 'Canção Inventada',
      artistName: 'Banda Falsa',
      durationSeconds: 200,
    });
    expect(ranked.map((c) => c.source)).toEqual(['youtube-music', 'youtube-auto-captions']);
  });

  it('KuGou com tempo fica acima da letra sem tempo, mas censurado fica abaixo (Etapa 15.5)', () => {
    const kugou = (id: string, synced: string): LyricsCandidate => ({
      id,
      trackName: 'Canção Inventada',
      artistName: 'Banda Falsa',
      durationSeconds: 200,
      syncedLyrics: synced,
      plainLyrics: null,
      source: 'kugou',
    });
    const target = { trackName: 'Canção Inventada', artistName: 'Banda Falsa', durationSeconds: 200 };
    const clean = chooseBestLyricsCandidates([...candidates, kugou('k1', '[00:10.00]linha com tempo')], target);
    expect(clean.map((c) => c.source)).toEqual(['kugou', 'youtube-music', 'youtube-auto-captions']);
    const censored = chooseBestLyricsCandidates([...candidates, kugou('k2', '[00:10.00]que p***a')], target);
    expect(censored.map((c) => c.source)[0]).toBe('youtube-music');
  });

  it('faixa do YouTube faz uma busca em cadeia só e salva a letra exata', async () => {
    const saved: string[] = [];
    const requestLyricsChainSearch = vi.fn((id: string, _trackKey: string) => {
      queueMicrotask(() =>
        scope.__SLOWCORE_LYRICS_SEARCH_RESULT__?.(id, JSON.stringify({ ok: true, candidates })),
      );
      return true;
    });
    const requestLyricsSearch = vi.fn(() => true);
    scope.SlowCoreAndroid = {
      loadLyricsJson: () => '',
      saveLyricsJson: (_key: string, json: string) => {
        saved.push(json);
        return true;
      },
      requestLyricsSearch,
      requestLyricsChainSearch,
    };

    const { result } = renderHook(() =>
      useTrackLyrics({
        trackKey: 'yt-abcDEF12345',
        rawTitle: 'Banda Falsa - Canção Inventada (Clipe Oficial)',
        rawAuthor: 'Canal Qualquer',
        trackDurationSeconds: 200,
        embeddedLyrics: null,
      }),
    );

    await waitFor(() => expect(result.current.record?.source).toBe('youtube-music'));
    await act(async () => {});
    expect(requestLyricsChainSearch).toHaveBeenCalledTimes(1);
    expect(requestLyricsChainSearch.mock.calls[0]?.[1]).toBe('yt-abcDEF12345');
    expect(requestLyricsSearch).not.toHaveBeenCalled();
    expect(result.current.candidates.map((c) => c.source)).toEqual([
      'youtube-music',
      'youtube-auto-captions',
    ]);
    expect(saved.length).toBe(1);
  });
});
