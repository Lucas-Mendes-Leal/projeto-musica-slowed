// @vitest-environment jsdom
import { cleanup, fireEvent, render, renderHook, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  LyricsPanel,
  centeredLyricsScrollTop,
} from '../../src/local-studio/components/LyricsPanel';
import {
  LYRICS_STORAGE_VERSION,
  saveLyricsCacheFallback,
  type LyricsProvider,
} from '../../src/local-studio/lyrics';
import { useTrackLyrics } from '../../src/local-studio/useTrackLyrics';

const SYNCED =
  '[00:10.00]Linha um\n[00:20.00]Linha dois\n[00:30.00]Linha três\n[00:40.00]Linha quatro';
const LINE_HEIGHT = 40;
const BOX_HEIGHT = 120;

const originalScrollTo = Element.prototype.scrollTo;
let scrollToSpy: ReturnType<typeof vi.fn>;

function lineIndexOf(el: Element): number | null {
  const raw = (el as HTMLElement).dataset?.lineIndex;
  return raw === undefined ? null : Number(raw);
}

beforeEach(() => {
  localStorage.clear();
  saveLyricsCacheFallback({
    version: LYRICS_STORAGE_VERSION,
    trackKey: 'local:acompanhar',
    title: 'Faixa',
    artist: '',
    durationSeconds: 100,
    syncedLyrics: SYNCED,
    plainLyrics: null,
    source: 'lrclib',
    offsetSeconds: 0,
    useDurationRatio: false,
    savedAtMs: 1,
  });
  scrollToSpy = vi.fn();
  Element.prototype.scrollTo = scrollToSpy as unknown as typeof Element.prototype.scrollTo;
  vi.spyOn(HTMLElement.prototype, 'offsetTop', 'get').mockImplementation(function (
    this: HTMLElement,
  ) {
    const index = lineIndexOf(this);
    return index === null ? 0 : index * LINE_HEIGHT;
  });
  vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockImplementation(function (
    this: HTMLElement,
  ) {
    return lineIndexOf(this) === null ? 0 : LINE_HEIGHT;
  });
  vi.spyOn(Element.prototype, 'clientHeight', 'get').mockImplementation(function (
    this: Element,
  ) {
    return this.getAttribute('aria-label') === 'Linhas sincronizadas' ? BOX_HEIGHT : 0;
  });
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  Element.prototype.scrollTo = originalScrollTo;
  localStorage.clear();
});

function useController() {
  const provider: LyricsProvider = {
    name: 'mock',
    search: vi.fn(async () => ({ ok: true, candidates: [] })),
  };
  return renderHook(() =>
    useTrackLyrics({
      trackKey: 'local:acompanhar',
      rawTitle: 'Faixa',
      trackDurationSeconds: 100,
      embeddedLyrics: null,
      providerOverride: provider,
    }),
  ).result.current;
}

function renderPanel(currentTime: number) {
  const controller = useController();
  const view = render(
    <LyricsPanel controller={controller} currentTime={currentTime} onSeek={() => {}} />,
  );
  return {
    ...view,
    setTime: (t: number) =>
      view.rerender(<LyricsPanel controller={controller} currentTime={t} onSeek={() => {}} />),
    box: () => screen.getByLabelText('Linhas sincronizadas'),
    followButton: () => screen.getByRole('button', { name: 'Acompanhar' }),
  };
}

describe('centeredLyricsScrollTop (Etapa 16.2)', () => {
  it('deixa a linha no meio da caixa e nunca passa do topo', () => {
    expect(centeredLyricsScrollTop(200, 40, 120)).toBe(160);
    expect(centeredLyricsScrollTop(10, 40, 120)).toBe(0);
  });
});

describe('Aba Letra — Acompanhar (Etapa 16.2)', () => {
  it('abre com Acompanhar ligado e centraliza a linha atual com rolagem suave', () => {
    const panel = renderPanel(31);
    expect(panel.followButton()).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByText('A letra segue a música.')).toBeInTheDocument();
    // Linha 2 (top 80): 80 - (120 - 40) / 2 = 40
    expect(scrollToSpy).toHaveBeenLastCalledWith({ top: 40, behavior: 'smooth' });
    // Rola a caixa, não a página
    expect(scrollToSpy.mock.contexts.at(-1)).toBe(panel.box());

    panel.setTime(41);
    expect(scrollToSpy).toHaveBeenLastCalledWith({ top: 80, behavior: 'smooth' });
  });

  it('a rolagem feita pelo app não desliga o Acompanhar', () => {
    const panel = renderPanel(31);
    expect(scrollToSpy).toHaveBeenCalled();
    fireEvent.scroll(panel.box());
    expect(panel.followButton()).toHaveAttribute('aria-pressed', 'true');
  });

  it('rolar com a roda desliga sozinho e tocar no botão volta para a linha atual', async () => {
    const user = userEvent.setup();
    const panel = renderPanel(31);
    fireEvent.wheel(panel.box());
    expect(panel.followButton()).toHaveAttribute('aria-pressed', 'false');
    expect(screen.getByText(/Rolagem livre/)).toBeInTheDocument();

    scrollToSpy.mockClear();
    panel.setTime(41);
    expect(scrollToSpy).not.toHaveBeenCalled();

    await user.click(panel.followButton());
    expect(panel.followButton()).toHaveAttribute('aria-pressed', 'true');
    expect(scrollToSpy).toHaveBeenLastCalledWith({ top: 80, behavior: 'smooth' });
  });

  it('arrastar o dedo na letra desliga; um toque parado não', () => {
    const panel = renderPanel(31);
    const box = panel.box();
    fireEvent.touchStart(box, { touches: [{ clientY: 100 }] });
    fireEvent.touchMove(box, { touches: [{ clientY: 104 }] });
    fireEvent.touchEnd(box);
    expect(panel.followButton()).toHaveAttribute('aria-pressed', 'true');

    fireEvent.touchStart(box, { touches: [{ clientY: 100 }] });
    fireEvent.touchMove(box, { touches: [{ clientY: 140 }] });
    expect(panel.followButton()).toHaveAttribute('aria-pressed', 'false');
  });

  it('rolagem que não veio do app (barra de rolagem ou teclado) desliga', () => {
    // Antes da primeira linha a caixa já está no topo: o app não rola nada.
    const panel = renderPanel(2);
    expect(scrollToSpy).not.toHaveBeenCalled();
    fireEvent.scroll(panel.box());
    expect(panel.followButton()).toHaveAttribute('aria-pressed', 'false');
  });
});
