import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { SlowCoreAndroidBridge } from '../../src/android/androidBridge';
import { FloatingBubbleCard } from '../../src/local-studio/components/FloatingBubbleCard';

describe('FloatingBubbleCard', () => {
  it('não aparece fora do APK Android (extensão no PC)', () => {
    const { container } = render(<FloatingBubbleCard bridge={null} />);
    expect(container).toBeEmptyDOMElement();
  });

  it('não aparece em APK antigo sem a ponte da Bolha', () => {
    const { container } = render(
      <FloatingBubbleCard bridge={{ switchTab: vi.fn() }} />,
    );
    expect(container).toBeEmptyDOMElement();
  });

  it('abre a Bolha e as opções avançadas pela ponte nativa', () => {
    const bridge: SlowCoreAndroidBridge = {
      openFloatingBubble: vi.fn(() => true),
      openFloatingBubbleOptions: vi.fn(() => true),
      isFloatingBubbleRunning: vi.fn(() => false),
    };
    render(<FloatingBubbleCard bridge={bridge} />);

    expect(
      screen.getByRole('heading', { name: 'Bolha sobre outros apps' }),
    ).toBeInTheDocument();
    expect(screen.getByText('Bolha desligada')).toBeInTheDocument();
    expect(screen.getByText(/velocidade do Slowed\/Nightcore só/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Mostrar Bolha Flutuante' }));
    expect(bridge.openFloatingBubble).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByRole('button', { name: 'Opções avançadas' }));
    expect(bridge.openFloatingBubbleOptions).toHaveBeenCalledTimes(1);
  });

  it('mostra o estado ligado ao voltar para a aba', () => {
    let running = false;
    const bridge: SlowCoreAndroidBridge = {
      openFloatingBubble: vi.fn(() => true),
      isFloatingBubbleRunning: vi.fn(() => running),
    };
    render(<FloatingBubbleCard bridge={bridge} />);
    expect(screen.getByText('Bolha desligada')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Opções avançadas' })).toBeNull();

    running = true;
    fireEvent(document, new Event('visibilitychange'));
    expect(screen.getByText('Bolha ligada')).toBeInTheDocument();
    expect(
      screen.getByRole('button', { name: 'Abrir controles da Bolha' }),
    ).toBeInTheDocument();
  });
});
