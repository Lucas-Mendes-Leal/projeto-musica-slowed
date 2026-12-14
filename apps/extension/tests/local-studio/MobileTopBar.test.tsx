import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import type {
  AndroidBridgeGlobalScope,
  SlowCoreAndroidBridge,
} from '../../src/android/androidBridge';
import { MobileTopBar } from '../../src/local-studio/components/MobileTopBar';

describe('MobileTopBar', () => {
  it('não renderiza fora do APK Android quando openFloatingBubble está ausente', () => {
    const { container } = render(<MobileTopBar title="Player" bridge={{}} />);
    expect(container).toBeEmptyDOMElement();
  });

  it('alterna Bolha Flutuante em 1 toque e atualiza quando __SLOWCORE_BUBBLE_UPDATED__ dispara', async () => {
    const user = userEvent.setup();
    let running = false;
    let autoShow = false;
    const openFloatingBubble = vi.fn(() => {
      running = true;
      return true;
    });
    const closeFloatingBubble = vi.fn(() => {
      running = false;
      return true;
    });
    const openFloatingBubbleOptions = vi.fn(() => true);
    const setFloatingBubbleAutoShow = vi.fn((enabled: boolean) => {
      autoShow = enabled;
      return autoShow;
    });

    const bridge: SlowCoreAndroidBridge = {
      openFloatingBubble,
      closeFloatingBubble,
      openFloatingBubbleOptions,
      isFloatingBubbleRunning: () => running,
      isFloatingBubbleAutoShowEnabled: () => autoShow,
      setFloatingBubbleAutoShow,
    };

    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const prev = vi.fn();
    scope.__SLOWCORE_BUBBLE_UPDATED__ = prev;

    render(<MobileTopBar title="Player" subtitle="Minha Faixa" bridge={bridge} />);

    expect(screen.getByRole('heading', { name: 'Player' })).toBeInTheDocument();
    expect(screen.getByText('Minha Faixa')).toBeInTheDocument();

    const bubbleBtn = screen.getByRole('button', { name: 'Ligar Bolha Flutuante' });
    expect(bubbleBtn).toHaveAttribute('aria-pressed', 'false');

    await user.click(bubbleBtn);
    expect(openFloatingBubble).toHaveBeenCalledTimes(1);

    act(() => {
      scope.__SLOWCORE_BUBBLE_UPDATED__?.();
    });
    expect(prev).toHaveBeenCalledTimes(1);

    const activeBtn = screen.getByRole('button', { name: 'Desligar Bolha Flutuante' });
    expect(activeBtn).toHaveAttribute('aria-pressed', 'true');

    await user.click(activeBtn);
    expect(closeFloatingBubble).toHaveBeenCalledTimes(1);
    expect(screen.getByRole('button', { name: 'Ligar Bolha Flutuante' })).toHaveAttribute(
      'aria-pressed',
      'false',
    );

    await user.click(screen.getByRole('button', { name: 'Opções da Bolha Flutuante' }));
    const autoSwitch = screen.getByRole('switch', { name: /Mostrar ao sair com música/i });
    await user.click(autoSwitch);
    expect(setFloatingBubbleAutoShow).toHaveBeenCalledWith(true);

    await user.click(screen.getByRole('button', { name: 'Opções avançadas' }));
    expect(openFloatingBubbleOptions).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole('button', { name: 'Opções avançadas' })).not.toBeInTheDocument();

    delete scope.__SLOWCORE_BUBBLE_UPDATED__;
  });
});
