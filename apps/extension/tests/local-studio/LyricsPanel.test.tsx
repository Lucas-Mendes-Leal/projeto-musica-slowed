// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LyricsPanel } from '../../src/local-studio/components/LyricsPanel';
import {
  loadLyricsCacheFallback,
  type LyricsProvider,
  type LyricsSearchResult,
} from '../../src/local-studio/lyrics';

describe('LyricsPanel.tsx (B1 — fallback e proporção automática)', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  it('tenta artista principal quando busca com parceria completa retorna vazio', async () => {
    const queries: Array<{ trackName: string; artistName: string }> = [];
    const provider: LyricsProvider = {
      name: 'mock',
      search: vi.fn(async (query): Promise<LyricsSearchResult> => {
        queries.push(query);
        if (query.artistName === 'Cantor Alfa') {
          return {
            ok: true,
            candidates: [
              {
                id: 'primary-hit',
                trackName: 'Chuva Fina',
                artistName: 'Cantor Alfa',
                durationSeconds: 180,
                syncedLyrics: '[00:05.00]Verso encontrado pelo artista principal',
                plainLyrics: null,
                source: 'lrclib',
              },
            ],
          };
        }
        return { ok: true, candidates: [] };
      }),
    };

    render(
      <LyricsPanel
        trackKey="local:chuva-fina-parceria"
        rawTitle="Cantor Alfa, Cantora Beta - Chuva Fina (Ao Vivo)"
        trackDurationSeconds={180}
        currentTime={6}
        embeddedLyrics={null}
        providerOverride={provider}
        onSeek={() => {}}
      />,
    );

    await waitFor(() => {
      expect(screen.getByText('Verso encontrado pelo artista principal')).toBeTruthy();
    });
    expect(queries).toEqual([
      { trackName: 'Chuva Fina', artistName: 'Cantor Alfa, Cantora Beta' },
      { trackName: 'Chuva Fina', artistName: 'Cantor Alfa' },
    ]);
  });

  it('preserva a pista do artista no ranqueamento mesmo no fallback sem artista', async () => {
    const queries: Array<{ trackName: string; artistName: string }> = [];
    const provider: LyricsProvider = {
      name: 'mock',
      search: vi.fn(async (query): Promise<LyricsSearchResult> => {
        queries.push(query);
        if (query.artistName === '') {
          return {
            ok: true,
            candidates: [
              {
                id: 'other-artist-1',
                trackName: 'Noite de Verão',
                artistName: 'Artista Desconhecido',
                durationSeconds: 200,
                syncedLyrics: '[00:03.00]Letra homônima errada',
                plainLyrics: null,
                source: 'lrclib',
              },
              {
                id: 'right-artist-2',
                trackName: 'Noite de Verão',
                artistName: 'Banda Aurora',
                durationSeconds: 200,
                syncedLyrics: '[00:03.00]Letra correta da Banda Aurora',
                plainLyrics: null,
                source: 'lrclib',
              },
            ],
          };
        }
        return { ok: true, candidates: [] };
      }),
    };

    render(
      <LyricsPanel
        trackKey="local:noite-verao-homonima"
        rawTitle="Noite de Verão (Videoclipe Oficial)"
        rawAuthor="Banda Aurora Oficial"
        trackDurationSeconds={200}
        currentTime={4}
        embeddedLyrics={null}
        providerOverride={provider}
        onSeek={() => {}}
      />,
    );

    await waitFor(() => {
      expect(screen.getByText('Letra correta da Banda Aurora')).toBeTruthy();
    });
    expect(queries).toEqual([
      { trackName: 'Noite de Verão', artistName: 'Banda Aurora' },
      { trackName: 'Noite de Verão', artistName: '' },
    ]);
  });

  it('ativa useDurationRatio automaticamente para faixa com tag Ultra Slowed e diferença >= 8%', async () => {
    const provider: LyricsProvider = {
      name: 'mock',
      search: vi.fn(async (): Promise<LyricsSearchResult> => ({
        ok: true,
        candidates: [
          {
            id: 'orig-180',
            trackName: 'Vento Calmo',
            artistName: 'Banda Aurora',
            durationSeconds: 180,
            syncedLyrics: '[00:10.00]Refrão ajustado proporcionalmente',
            plainLyrics: null,
            source: 'lrclib',
          },
        ],
      })),
    };

    render(
      <LyricsPanel
        trackKey="local:vento-calmo-ultra-slowed"
        rawTitle="Banda Aurora - Vento Calmo (Ultra Slowed + Reverb)"
        trackDurationSeconds={230}
        currentTime={14}
        embeddedLyrics={null}
        providerOverride={provider}
        onSeek={() => {}}
      />,
    );

    await waitFor(() => {
      expect(screen.getByText('Refrão ajustado proporcionalmente')).toBeTruthy();
    });
    const saved = loadLyricsCacheFallback('local:vento-calmo-ultra-slowed');
    expect(saved?.useDurationRatio).toBe(true);
  });
});
