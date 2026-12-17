import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { WaveformView, waveformRatioFromX } from '../../src/local-studio/components/WaveformView';

// O jsdom não tem PointerEvent: sem isto, clientX e pointerId se perdem no evento.
if (typeof window.PointerEvent === 'undefined') {
  class TestPointerEvent extends MouseEvent {
    readonly pointerId: number;
    constructor(type: string, init: PointerEventInit = {}) {
      super(type, init);
      this.pointerId = init.pointerId ?? 0;
    }
  }
  // @ts-expect-error -- polyfill só para os testes
  window.PointerEvent = TestPointerEvent;
}

// Barra de 324 px a partir de x=0: barrinhas entre 12 e 312 (300 px úteis).
function mockRect(element: HTMLElement) {
  element.getBoundingClientRect = () =>
    ({ left: 0, top: 0, right: 324, bottom: 80, width: 324, height: 80, x: 0, y: 0 }) as DOMRect;
}

function renderWaveform(onSeek = vi.fn(), currentTime = 90) {
  render(
    <WaveformView
      peaks={[0.2, 0.5, 0.8]}
      currentTime={currentTime}
      duration={300}
      estimatedOutputDuration={300}
      onSeek={onSeek}
    />,
  );
  const slider = screen.getByRole('slider', { name: 'Posição da música' });
  mockRect(slider);
  return { slider, onSeek };
}

describe('WaveformView · arrastar para mudar a posição', () => {
  it('mede só a área das barrinhas e volta ao começo perto da borda', () => {
    expect(waveformRatioFromX(0, 0, 324)).toBe(0); // margem esquerda
    expect(waveformRatioFromX(18, 0, 324)).toBe(0); // primeira barrinha
    expect(waveformRatioFromX(162, 0, 324)).toBeCloseTo(0.5);
    expect(waveformRatioFromX(324, 0, 324)).toBe(1);
  });

  it('acompanha o dedo enquanto arrasta e só muda a música ao soltar', () => {
    const { slider, onSeek } = renderWaveform();
    fireEvent.pointerDown(slider, { pointerId: 1, clientX: 162 });
    expect(slider).toHaveAttribute('data-dragging', 'true');
    expect(slider).toHaveAttribute('aria-valuenow', '150');

    fireEvent.pointerMove(slider, { pointerId: 1, clientX: 87 });
    expect(slider).toHaveAttribute('aria-valuenow', '75');
    expect(onSeek).not.toHaveBeenCalled();

    fireEvent.pointerMove(slider, { pointerId: 1, clientX: 2 });
    fireEvent.pointerUp(slider, { pointerId: 1, clientX: 2 });
    fireEvent.click(slider, { clientX: 2 });
    expect(onSeek).toHaveBeenCalledTimes(1);
    expect(onSeek).toHaveBeenCalledWith(0);
    expect(slider).toHaveAttribute('data-dragging', 'false');
    expect(slider).toHaveAttribute('aria-valuenow', '90');
  });

  it('desiste sem mudar a música quando a tela rola', () => {
    const { slider, onSeek } = renderWaveform();
    fireEvent.pointerDown(slider, { pointerId: 3, clientX: 250 });
    fireEvent.pointerCancel(slider, { pointerId: 3 });
    expect(onSeek).not.toHaveBeenCalled();
    expect(slider).toHaveAttribute('aria-valuenow', '90');
  });

  it('um toque simples continua funcionando', () => {
    const { slider, onSeek } = renderWaveform();
    fireEvent.click(slider, { clientX: 162 });
    expect(onSeek).toHaveBeenCalledWith(150);
  });
});
