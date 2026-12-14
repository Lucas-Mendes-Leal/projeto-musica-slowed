import { act, fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type {
  AndroidBridgeGlobalScope,
  SlowCoreAndroidBridge,
} from '../../src/android/androidBridge';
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
      screen.getByRole('heading', { name: 'Bolha Flutuante' }),
    ).toBeInTheDocument();
    expect(screen.getByText('Bolha desligada')).toBeInTheDocument();
    expect(
      screen.getByText(/Troca efeitos e velocidade por cima de qualquer player/),
    ).toBeInTheDocument();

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

  it('chave de aparecer sozinha respeita permissao, atualiza pela ponte e desliga', () => {
    let autoEnabled = false;
    let grantOnClick = false;
    const bridge: SlowCoreAndroidBridge = {
      openFloatingBubble: vi.fn(() => true),
      isFloatingBubbleRunning: vi.fn(() => false),
      isFloatingBubbleAutoShowEnabled: vi.fn(() => autoEnabled),
      setFloatingBubbleAutoShow: vi.fn((next: boolean) => {
        if (next && !grantOnClick) {
          return false;
        }
        autoEnabled = next;
        return autoEnabled;
      }),
    };

    render(<FloatingBubbleCard bridge={bridge} />);
    const toggle = screen.getByRole('switch', {
      name: /Mostrar bolha ao minimizar com música/i,
    });
    expect(toggle).toHaveAttribute('aria-checked', 'false');
    expect(toggle).toHaveTextContent('Desligado');

    // Sem permissão: ponte recusa e a chave volta para desligada
    fireEvent.click(toggle);
    expect(bridge.setFloatingBubbleAutoShow).toHaveBeenCalledWith(true);
    expect(toggle).toHaveAttribute('aria-checked', 'false');

    // Usuário liberou nas Configurações: app avisa pela ponte global
    autoEnabled = true;
    act(() => {
      (globalThis as unknown as AndroidBridgeGlobalScope).__SLOWCORE_BUBBLE_UPDATED__?.();
    });
    expect(toggle).toHaveAttribute('aria-checked', 'true');
    expect(toggle).toHaveTextContent('Ligado');

    // Desliga normalmente e pode ligar direto quando já tem permissão
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-checked', 'false');

    grantOnClick = true;
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-checked', 'true');
  });
});
