import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { MobilePlayerView } from '../../src/local-studio/components/MobilePlayerView';
import { EMPTY_LOOP_STATE } from '../../src/shared/loopRange';
import { EMPTY_SLEEP_TIMER_STATE } from '../../src/local-studio/sleepTimer';

function baseProps() {
  return {
    hasTrack: true,
    trackTitle: 'Midnight Drift',
    trackAuthor: 'Noite de Chuva',
    thumbnailUrl: null,
    activeEffectLabel: 'Slowed + Reverb · 0.85x',
    compareOriginal: false,
    decoding: false,
    isPlaying: false,
    canPrevious: true,
    canNext: true,
    isShuffled: false,
    canShuffle: true,
    loop: EMPTY_LOOP_STATE,
    duration: 180,
    sleepTimer: EMPTY_SLEEP_TIMER_STATE,
    queueCount: 3,
    waveformNode: <div data-testid="waveform-slot">Waveform</div>,
    lyricsNode: <div data-testid="lyrics-slot">Letra teste</div>,
    queueNode: <div data-testid="queue-slot">Fila teste</div>,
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
    onOpenRadio: vi.fn(),
    onLyricsVisibilityChange: vi.fn(),
  };
}

describe('MobilePlayerView', () => {
  it('exibe estado vazio enxuto sem música e dispara Abrir Playlists / Escolher do celular', async () => {
    const user = userEvent.setup();
    const props = { ...baseProps(), hasTrack: false };
    render(<MobilePlayerView {...props} />);

    expect(screen.getByText('Nenhuma música tocando')).toBeInTheDocument();
    expect(screen.queryByText(/PC/i)).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Abrir Playlists' }));
    await user.click(screen.getByRole('button', { name: 'Escolher do celular' }));
    expect(props.onOpenPlaylists).toHaveBeenCalledTimes(1);
    expect(props.onPickFile).toHaveBeenCalledTimes(1);
  });

  it('mostra 5 controles clássicos, atalho Estúdio e barra Letra | Fila | Mais com Timer dentro de Mais', async () => {
    const user = userEvent.setup();
    const props = baseProps();
    render(<MobilePlayerView {...props} />);

    expect(screen.getByRole('heading', { name: 'Midnight Drift' })).toBeInTheDocument();
    expect(screen.getByText('Noite de Chuva')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Abrir Estúdio' }));
    expect(props.onOpenEditor).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('button', { name: 'Tocar' }));
    await user.click(screen.getByRole('button', { name: 'Anterior' }));
    await user.click(screen.getByRole('button', { name: 'Próxima' }));
    await user.click(screen.getByRole('button', { name: 'Ativar aleatório' }));
    await user.click(screen.getByRole('button', { name: 'Repetir música' }));
    expect(props.onTogglePlay).toHaveBeenCalledTimes(1);
    expect(props.onPrevious).toHaveBeenCalledTimes(1);
    expect(props.onNext).toHaveBeenCalledTimes(1);
    expect(props.onToggleShuffle).toHaveBeenCalledTimes(1);
    expect(props.onToggleRepeatTrack).toHaveBeenCalledTimes(1);

    // Timer e Trecho não poluem a tela principal do Player
    expect(screen.queryByRole('button', { name: /Timer para dormir/i })).not.toBeInTheDocument();

    // Abre Letra
    await user.click(screen.getByRole('button', { name: 'Letra' }));
    expect(screen.getByTestId('lyrics-slot')).toBeInTheDocument();
    expect(props.onLyricsVisibilityChange).toHaveBeenLastCalledWith(true);

    // Troca para Fila
    await user.click(screen.getByRole('button', { name: 'Fila (3)' }));
    expect(screen.getByTestId('queue-slot')).toBeInTheDocument();
    expect(screen.queryByTestId('lyrics-slot')).not.toBeInTheDocument();

    // Troca para Mais -> exibe Timer para dormir, Trecho, Rádio e Trocar arquivo
    await user.click(screen.getByRole('button', { name: 'Mais' }));
    expect(screen.getByRole('button', { name: /Timer para dormir/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Trecho/i })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Rádio desta música' }));
    await user.click(screen.getByRole('button', { name: 'Trocar arquivo' }));
    expect(props.onOpenRadio).toHaveBeenCalledTimes(1);
    expect(props.onPickFile).toHaveBeenCalledTimes(1);
  });

  it('rola suavemente Letra e Mais para a área visível ao abrir no celular', async () => {
    const originalScrollIntoView = HTMLElement.prototype.scrollIntoView;
    const scrollSpy = vi.fn();
    HTMLElement.prototype.scrollIntoView = scrollSpy;
    try {
      const user = userEvent.setup();
      render(<MobilePlayerView {...baseProps()} />);

      await user.click(screen.getByRole('button', { name: 'Letra' }));
      await new Promise((resolve) => setTimeout(resolve, 70));
      expect(scrollSpy).toHaveBeenLastCalledWith({ behavior: 'smooth', block: 'start' });

      await user.click(screen.getByRole('button', { name: 'Mais' }));
      await new Promise((resolve) => setTimeout(resolve, 70));
      expect(scrollSpy).toHaveBeenLastCalledWith({ behavior: 'smooth', block: 'nearest' });
    } finally {
      HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
    }
  });
});
