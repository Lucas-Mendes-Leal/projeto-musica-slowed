import { render, screen } from '@testing-library/react';
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import { PlayerBackdrop } from '../../src/local-studio/components/PlayerBackdrop';
import { PLAYER_VISUAL_STORAGE_KEY } from '../../src/local-studio/playerVisual/playerVisualSettings';

beforeAll(() => {
  // o jsdom não desenha em canvas; o desenho em si é conferido no celular
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);
});

afterEach(() => {
  window.localStorage.removeItem(PLAYER_VISUAL_STORAGE_KEY);
});

describe('PlayerBackdrop', () => {
  it('sem escolha salva, mostra o fundo de antes, parado', () => {
    render(<PlayerBackdrop isPlaying thumbnailUrl={null} />);
    const backdrop = screen.getByTestId('player-backdrop');
    expect(backdrop.dataset.background).toBe('classic');
    expect(backdrop.dataset.animating).toBe('false');
    expect(backdrop.getAttribute('aria-hidden')).toBe('true');
    expect(backdrop.className).toContain('pointer-events-none');
  });

  it('usa a escolha salva no aparelho', () => {
    window.localStorage.setItem(PLAYER_VISUAL_STORAGE_KEY, JSON.stringify({ background: 'palette' }));
    render(<PlayerBackdrop isPlaying={false} thumbnailUrl={null} />);
    expect(screen.getByTestId('player-backdrop').dataset.background).toBe('palette');
  });

  it('o fundo animado só anda com a música tocando', () => {
    const { rerender } = render(<PlayerBackdrop background="palette" isPlaying={false} thumbnailUrl={null} />);
    const backdrop = screen.getByTestId('player-backdrop');
    expect(backdrop.dataset.animating).toBe('false');
    rerender(<PlayerBackdrop background="palette" isPlaying thumbnailUrl={null} />);
    expect(backdrop.dataset.animating).toBe('true');
    rerender(<PlayerBackdrop background="palette" isPlaying={false} thumbnailUrl={null} />);
    expect(backdrop.dataset.animating).toBe('false');
  });

  it('sem capa, usa as cores do tema', () => {
    render(<PlayerBackdrop background="palette" isPlaying thumbnailUrl={null} />);
    const backdrop = screen.getByTestId('player-backdrop');
    expect(backdrop.dataset.palette).toBe('default');
    expect(backdrop.style.getPropertyValue('--pv-accent')).toBe('#8b5cf6');
  });
});
