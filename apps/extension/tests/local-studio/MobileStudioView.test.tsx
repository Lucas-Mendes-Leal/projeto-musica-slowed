import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { MobileStudioView } from '../../src/local-studio/components/MobileStudioView';

function baseProps() {
  return {
    hasTrack: true,
    decoding: false,
    exporting: false,
    exportStatus: null,
    activeEffectLabel: 'Slowed + Reverb · 0.85x',
    estimatedOutputDurationLabel: '03:20',
    mode: 'auto' as const,
    autoExplanation: 'Ritmo médio ajustado para 0.85x.',
    detectedBpm: 120,
    effectiveBpm: 120,
    bpmInput: '120',
    compareOriginal: false,
    loudnessNormEnabled: true,
    loudnessLabel: 'Mesmo volume: +1.5 dB',
    presetSectionNode: <div data-testid="presets-slot">Presets aqui</div>,
    manualControlsNode: <div data-testid="manual-slot">Sliders aqui</div>,
    jsonToolsNode: <div data-testid="json-slot">JSON aqui</div>,
    hasMiniPlayer: true,
    onModeSwitch: vi.fn(),
    onBpmFactor: vi.fn(),
    onManualBpmInput: vi.fn(),
    onToggleCompare: vi.fn(),
    onToggleLoudness: vi.fn(),
    onExportWav: vi.fn(),
    onPickFile: vi.fn(),
    onOpenPlaylists: vi.fn(),
  };
}

describe('MobileStudioView', () => {
  it('organiza Estúdio nas 3 sub-abas (Presets, Ajuste e Exportar) e aciona callbacks reais', async () => {
    const user = userEvent.setup();
    const props = baseProps();
    render(<MobileStudioView {...props} />);

    // Presets é a aba inicial
    expect(screen.getByRole('tab', { name: 'Presets' })).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByTestId('presets-slot')).toBeInTheDocument();
    expect(screen.queryByTestId('manual-slot')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Baixar versão pronta/i })).not.toBeInTheDocument();

    // Aba Ajuste: Modo + BPM + Sliders
    await user.click(screen.getByRole('tab', { name: 'Ajuste' }));
    expect(screen.getByRole('tab', { name: 'Ajuste' })).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByTestId('manual-slot')).toBeInTheDocument();
    expect(screen.getByText('~120 BPM')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Manual' }));
    await user.click(screen.getByRole('button', { name: 'Dividir BPM por 2' }));
    await user.click(screen.getByRole('button', { name: 'Multiplicar BPM por 2' }));
    expect(props.onModeSwitch).toHaveBeenCalledWith('manual');
    expect(props.onBpmFactor).toHaveBeenCalledWith(0.5);
    expect(props.onBpmFactor).toHaveBeenCalledWith(2);

    // Aba Exportar: Comparar A/B, Mesmo volume, WAV e JSON
    await user.click(screen.getByRole('tab', { name: 'Exportar' }));
    expect(screen.getByRole('tab', { name: 'Exportar' })).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByTestId('json-slot')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Comparar A\/B: COM EFEITO/i }));
    await user.click(screen.getByRole('button', { name: 'Mesmo volume em todas' }));
    await user.click(screen.getByRole('button', { name: /Baixar versão pronta/i }));
    expect(props.onToggleCompare).toHaveBeenCalledTimes(1);
    expect(props.onToggleLoudness).toHaveBeenCalledTimes(1);
    expect(props.onExportWav).toHaveBeenCalledTimes(1);
  });

  it('mostra atalho para carregar música e desabilita A/B e WAV quando não há faixa', async () => {
    const user = userEvent.setup();
    const props = { ...baseProps(), hasTrack: false };
    render(<MobileStudioView {...props} />);

    expect(screen.getByText('Sem música tocando')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Playlists' }));
    await user.click(screen.getByRole('button', { name: 'Celular' }));
    expect(props.onOpenPlaylists).toHaveBeenCalledTimes(1);
    expect(props.onPickFile).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('tab', { name: 'Exportar' }));
    expect(screen.getByRole('button', { name: /Comparar A\/B/i })).toBeDisabled();
    expect(screen.getByRole('button', { name: /Baixar versão pronta/i })).toBeDisabled();
  });
});
