import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { PlaylistMiniPlayer } from '../../src/local-studio/components/PlaylistMiniPlayer';
import { createPlayerProgressStore } from '../../src/local-studio/playerProgressStore';

describe('PlaylistMiniPlayer', () => {
  it('exibe controles enxutos e abre Aleatório/Rádio sob demanda sem poluir a linha principal', async () => {
    const user = userEvent.setup();
    const onTogglePlay = vi.fn();
    const onNext = vi.fn();
    const onOpenStudio = vi.fn();
    const onToggleShuffle = vi.fn();
    const onOpenRadio = vi.fn();

    const { rerender } = render(
      <PlaylistMiniPlayer
        track={{ title: 'Midnight Drift', thumbnailUrl: '' }}
        isPlaying
        hasNext
        effectLabel="Slowed + Reverb · 0.85x"
        isShuffled={false}
        canShuffle
        onTogglePlay={onTogglePlay}
        onNext={onNext}
        onOpenStudio={onOpenStudio}
        onToggleShuffle={onToggleShuffle}
        onOpenRadio={onOpenRadio}
      />,
    );

    expect(screen.getByText('Midnight Drift')).toBeInTheDocument();
    expect(screen.getByText('Slowed + Reverb · 0.85x')).toBeInTheDocument();

    // Ações secundárias recolhidas inicialmente
    expect(screen.queryByRole('button', { name: 'Ativar aleatório' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Rádio desta música' })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Pausar' }));
    await user.click(screen.getByRole('button', { name: 'Próxima' }));
    await user.click(screen.getByRole('button', { name: /Abrir efeitos para Midnight Drift/i }));
    expect(onTogglePlay).toHaveBeenCalledTimes(1);
    expect(onNext).toHaveBeenCalledTimes(1);
    expect(onOpenStudio).toHaveBeenCalledTimes(1);

    const moreBtn = screen.getByRole('button', { name: 'Mais ações do tocador' });
    expect(moreBtn).toHaveAttribute('aria-expanded', 'false');
    await user.click(moreBtn);
    expect(moreBtn).toHaveAttribute('aria-expanded', 'true');

    await user.click(screen.getByRole('button', { name: 'Ativar aleatório' }));
    await user.click(screen.getByRole('button', { name: 'Rádio desta música' }));
    expect(onToggleShuffle).toHaveBeenCalledTimes(1);
    expect(onOpenRadio).toHaveBeenCalledTimes(1);

    rerender(
      <PlaylistMiniPlayer
        track={{ title: 'Midnight Drift', thumbnailUrl: '' }}
        isPlaying
        hasNext
        effectLabel="Slowed + Reverb · 0.85x"
        isShuffled
        canShuffle
        onTogglePlay={onTogglePlay}
        onNext={onNext}
        onOpenStudio={onOpenStudio}
        onToggleShuffle={onToggleShuffle}
        onOpenRadio={onOpenRadio}
      />,
    );

    expect(screen.getByText('Slowed + Reverb · 0.85x · Aleatório')).toBeInTheDocument();
  });

  it('atualiza a barra fina de progresso via progressStore sem re-renderizar o componente pai', () => {
    const progressStore = createPlayerProgressStore(30);
    let parentRenderCount = 0;

    function ParentHarness() {
      parentRenderCount += 1;
      return (
        <PlaylistMiniPlayer
          track={{ title: 'Brisa Noturna', thumbnailUrl: '' }}
          isPlaying
          hasNext={false}
          effectLabel="Slowed · 0.85x"
          progressStore={progressStore}
          durationSeconds={120}
          onTogglePlay={vi.fn()}
          onNext={vi.fn()}
          onOpenStudio={vi.fn()}
        />
      );
    }

    render(<ParentHarness />);
    const bar = screen.getByRole('progressbar', { name: 'Progresso da música' });
    expect(bar).toHaveAttribute('aria-valuenow', '25');
    expect(parentRenderCount).toBe(1);

    act(() => {
      progressStore.setCurrentTime(90);
    });

    expect(bar).toHaveAttribute('aria-valuenow', '75');
    expect(parentRenderCount).toBe(1);
  });
});
