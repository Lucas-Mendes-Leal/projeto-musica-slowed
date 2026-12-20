// @vitest-environment jsdom
import { Profiler } from 'react';
import { act, cleanup, render, renderHook, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LyricsNowLine } from '../../src/local-studio/components/LyricsNowLine';
import { LyricsPanel } from '../../src/local-studio/components/LyricsPanel';
import { MobilePlayerView } from '../../src/local-studio/components/MobilePlayerView';
import {
  LYRICS_STORAGE_VERSION,
  parseLrc,
  saveLyricsCacheFallback,
  type LyricsProvider,
  type StoredLyricsRecord,
} from '../../src/local-studio/lyrics';
import { createPlayerProgressStore } from '../../src/local-studio/playerProgressStore';
import { EMPTY_SLEEP_TIMER_STATE } from '../../src/local-studio/sleepTimer';
import {
  findActiveLineForTrackTime,
  useTrackLyrics,
} from '../../src/local-studio/useTrackLyrics';
import { EMPTY_LOOP_STATE } from '../../src/shared/loopRange';

const SYNCED = '[00:10.00]Primeira linha\n[00:20.00]Segunda linha\n[00:30.00]Terceira linha';

function makeRecord(overrides: Partial<StoredLyricsRecord> = {}): StoredLyricsRecord {
  return {
    version: LYRICS_STORAGE_VERSION,
    trackKey: 'local:faixa-teste',
    title: 'Faixa Teste',
    artist: 'Artista Teste',
    durationSeconds: 100,
    syncedLyrics: SYNCED,
    plainLyrics: null,
    source: 'lrclib',
    offsetSeconds: 0,
    useDurationRatio: false,
    savedAtMs: 1,
    ...overrides,
  };
}

function silentProvider(): LyricsProvider {
  return {
    name: 'mock',
    search: vi.fn(async () => ({ ok: true, candidates: [] })),
  };
}

beforeEach(() => {
  localStorage.clear();
});

afterEach(() => {
  cleanup();
  localStorage.clear();
});

describe('findActiveLineForTrackTime (Etapa 16.1)', () => {
  it('respeita o atraso salvo e a proporção de duração', () => {
    const parsed = parseLrc(SYNCED);
    expect(findActiveLineForTrackTime(makeRecord(), parsed, 5, 100)).toBe(-1);
    expect(findActiveLineForTrackTime(makeRecord(), parsed, 21, 100)).toBe(1);
    // Adiantar +2 s: aos 19 s a letra já está na linha de 20 s... (19 + 2 = 21)
    expect(findActiveLineForTrackTime(makeRecord({ offsetSeconds: 2 }), parsed, 19, 100)).toBe(1);
    // Áudio lento com o dobro da duração: 42 s do áudio = 21 s da letra
    expect(
      findActiveLineForTrackTime(makeRecord({ useDurationRatio: true }), parsed, 42, 200),
    ).toBe(1);
  });

  it('devolve -1 para letra sem tempo ou sem registro', () => {
    expect(findActiveLineForTrackTime(null, parseLrc(SYNCED), 21, 100)).toBe(-1);
    const plain = makeRecord({ syncedLyrics: null, plainLyrics: 'Só texto' });
    expect(findActiveLineForTrackTime(plain, parseLrc('Só texto'), 21, 100)).toBe(-1);
  });
});

describe('useTrackLyrics (Etapa 16.1)', () => {
  it('não carrega nada enquanto está desligado e carrega do cache ao ligar', () => {
    saveLyricsCacheFallback(makeRecord());
    const provider = silentProvider();
    const { result, rerender } = renderHook(
      ({ enabled }: { enabled: boolean }) =>
        useTrackLyrics({
          trackKey: 'local:faixa-teste',
          rawTitle: 'Faixa Teste',
          trackDurationSeconds: 100,
          embeddedLyrics: null,
          providerOverride: provider,
          enabled,
        }),
      { initialProps: { enabled: false } },
    );
    expect(result.current.record).toBeNull();

    rerender({ enabled: true });
    expect(result.current.record?.syncedLyrics).toBe(SYNCED);
    expect(result.current.parsedLyrics.synced).toBe(true);
    expect(provider.search).not.toHaveBeenCalled();
  });

  it('usa a letra embutida e busca online só quando não há outra', async () => {
    const provider = silentProvider();
    const { result } = renderHook(() =>
      useTrackLyrics({
        trackKey: 'local:embutida',
        rawTitle: 'Faixa Embutida',
        trackDurationSeconds: 100,
        embeddedLyrics: { syncedLyrics: SYNCED, plainLyrics: null },
        providerOverride: provider,
      }),
    );
    expect(result.current.record?.source).toBe('embedded');
    expect(provider.search).not.toHaveBeenCalled();

    const online = silentProvider();
    const { result: second } = renderHook(() =>
      useTrackLyrics({
        trackKey: 'local:sem-letra',
        rawTitle: 'Faixa Sem Letra',
        trackDurationSeconds: 100,
        embeddedLyrics: null,
        providerOverride: online,
      }),
    );
    await waitFor(() => expect(second.current.searchError).toBeTruthy());
    expect(online.search).toHaveBeenCalled();
    expect(second.current.record).toBeNull();
  });

  it('não mostra a letra da faixa anterior ao trocar de música', () => {
    saveLyricsCacheFallback(makeRecord());
    const { result, rerender } = renderHook(
      ({ trackKey }: { trackKey: string }) =>
        useTrackLyrics({
          trackKey,
          rawTitle: 'Faixa',
          trackDurationSeconds: 100,
          embeddedLyrics: null,
          providerOverride: silentProvider(),
        }),
      { initialProps: { trackKey: 'local:faixa-teste' } },
    );
    expect(result.current.record).not.toBeNull();
    rerender({ trackKey: 'local:outra' });
    expect(result.current.record).toBeNull();
  });
});

describe('LyricsNowLine (Etapa 16.1)', () => {
  it('mostra a linha atual e a próxima, e acompanha o tempo', () => {
    const store = createPlayerProgressStore(21);
    render(
      <LyricsNowLine
        record={makeRecord()}
        parsedLyrics={parseLrc(SYNCED)}
        trackDurationSeconds={100}
        progressStore={store}
        onOpen={() => {}}
      />,
    );
    expect(screen.getByText('Segunda linha')).toBeInTheDocument();
    expect(screen.getByText('Terceira linha')).toBeInTheDocument();
    // Sem o título "Letra": a frase atual é o destaque (texto grande)
    const now = screen.getByTestId('lyrics-now-line');
    expect(now).not.toHaveTextContent(/^Letra/i);
    expect(screen.getByText('Segunda linha')).toHaveClass('text-lg', 'font-bold');

    act(() => store.setCurrentTime(31));
    expect(screen.getByText('Terceira linha')).toBeInTheDocument();
    expect(screen.queryByText('Segunda linha')).not.toBeInTheDocument();
  });

  it('antes da primeira linha mostra ♪ e a primeira como próxima', () => {
    render(
      <LyricsNowLine
        record={makeRecord()}
        parsedLyrics={parseLrc(SYNCED)}
        trackDurationSeconds={100}
        progressStore={createPlayerProgressStore(2)}
        onOpen={() => {}}
      />,
    );
    expect(screen.getByText('♪')).toBeInTheDocument();
    expect(screen.getByText('Primeira linha')).toBeInTheDocument();
  });

  it('só re-renderiza quando a linha muda, não a cada atualização de tempo', () => {
    const store = createPlayerProgressStore(20.1);
    const onRender = vi.fn();
    render(
      <Profiler id="linha" onRender={onRender}>
        <LyricsNowLine
          record={makeRecord()}
          parsedLyrics={parseLrc(SYNCED)}
          trackDurationSeconds={100}
          progressStore={store}
          onOpen={() => {}}
        />
      </Profiler>,
    );
    const afterMount = onRender.mock.calls.length;
    act(() => {
      for (let t = 20.2; t < 29.9; t += 0.25) store.setCurrentTime(t);
    });
    expect(onRender.mock.calls.length).toBe(afterMount);
    act(() => store.setCurrentTime(30.5));
    expect(onRender.mock.calls.length).toBe(afterMount + 1);
  });

  it('não aparece sem letra sincronizada', () => {
    const { container } = render(
      <LyricsNowLine
        record={makeRecord({ syncedLyrics: null, plainLyrics: 'Só texto' })}
        parsedLyrics={parseLrc('Só texto')}
        trackDurationSeconds={100}
        progressStore={createPlayerProgressStore(21)}
        onOpen={() => {}}
      />,
    );
    expect(container).toBeEmptyDOMElement();
  });
});

function playerProps() {
  return {
    hasTrack: true,
    trackTitle: 'Faixa Teste',
    trackAuthor: null,
    thumbnailUrl: null,
    activeEffectLabel: 'Slowed + Reverb · 0.85x',
    compareOriginal: false,
    decoding: false,
    isPlaying: true,
    canPrevious: false,
    canNext: false,
    isShuffled: false,
    canShuffle: false,
    loop: EMPTY_LOOP_STATE,
    duration: 100,
    sleepTimer: EMPTY_SLEEP_TIMER_STATE,
    queueCount: 0,
    waveformNode: null,
    lyricsNode: <div data-testid="lyrics-slot">Letra completa</div>,
    queueNode: null,
    onTogglePlay: vi.fn(),
    onPrevious: vi.fn(),
    onNext: vi.fn(),
    onToggleShuffle: vi.fn(),
    onToggleRepeatTrack: vi.fn(),
    onLoopChange: vi.fn(),
    onMarkLoopPoint: vi.fn(),
    onStartSleepMinutes: vi.fn(),
    onStartSleepEndOfTrack: vi.fn(),
    onCancelSleepTimer: vi.fn(),
    onOpenEditor: vi.fn(),
    onOpenPlaylists: vi.fn(),
    onPickFile: vi.fn(),
  };
}

describe('MobilePlayerView + linha atual (Etapa 16.1)', () => {
  it('mostra a linha acima da barra Letra / Fila / Mais e o toque abre a aba Letra', async () => {
    const user = userEvent.setup();
    const store = createPlayerProgressStore(21);
    render(
      <MobilePlayerView
        {...playerProps()}
        renderLyricsNowLine={(openLyrics) => (
          <LyricsNowLine
            record={makeRecord()}
            parsedLyrics={parseLrc(SYNCED)}
            trackDurationSeconds={100}
            progressStore={store}
            onOpen={openLyrics}
          />
        )}
      />,
    );

    const nowLine = screen.getByTestId('lyrics-now-line');
    const lyricsTab = screen.getByRole('button', { name: 'Letra' });
    // A faixa vem antes da barra no documento
    expect(
      nowLine.compareDocumentPosition(lyricsTab) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(screen.queryByTestId('lyrics-slot')).not.toBeInTheDocument();

    await user.click(nowLine);
    expect(screen.getByTestId('lyrics-slot')).toBeInTheDocument();
    expect(lyricsTab).toHaveAttribute('aria-pressed', 'true');

    // Tocar de novo mantém a aba aberta
    await user.click(nowLine);
    expect(screen.getByTestId('lyrics-slot')).toBeInTheDocument();
  });
});

describe('LyricsPanel com letra compartilhada (Etapa 16.1)', () => {
  it('usa a letra já carregada sem buscar de novo', () => {
    saveLyricsCacheFallback(makeRecord());
    const provider = silentProvider();
    const { result } = renderHook(() =>
      useTrackLyrics({
        trackKey: 'local:faixa-teste',
        rawTitle: 'Faixa Teste',
        trackDurationSeconds: 100,
        embeddedLyrics: null,
        providerOverride: provider,
      }),
    );
    render(<LyricsPanel controller={result.current} currentTime={21} onSeek={() => {}} />);
    const active = screen.getByRole('button', { name: 'Segunda linha' });
    expect(active).toHaveAttribute('aria-current', 'true');
    expect(provider.search).not.toHaveBeenCalled();
  });
});
