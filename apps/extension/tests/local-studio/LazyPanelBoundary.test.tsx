import { fireEvent, render, screen } from '@testing-library/react';
import { lazy } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { LazyPanelBoundary } from '../../src/local-studio/components/LazyPanelBoundary';

describe('LazyPanelBoundary (Etapa P3.3)', () => {
  it('exibe fallback de carregamento enquanto o chunk resolve e mostra o conteúdo final', async () => {
    let resolveChunk!: (mod: { default: () => JSX.Element }) => void;
    const DeferredPanel = lazy(
      () =>
        new Promise<{ default: () => JSX.Element }>((resolve) => {
          resolveChunk = resolve;
        }),
    );

    render(
      <LazyPanelBoundary label="retrospectiva">
        <DeferredPanel />
      </LazyPanelBoundary>,
    );

    expect(screen.getByRole('status')).toHaveTextContent('Carregando retrospectiva...');

    resolveChunk({
      default: () => <div>Resumo carregado sob demanda</div>,
    });

    expect(await screen.findByText('Resumo carregado sob demanda')).toBeInTheDocument();
  });

  it('captura falha de chunk/renderização sem quebrar o app e permite tentar novamente', () => {
    let shouldFail = true;
    function UnstableChunk() {
      if (shouldFail) {
        throw new Error('ChunkLoadError offline');
      }
      return <div>Painel recuperado após retry</div>;
    }

    const consoleErrorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    const onRetry = vi.fn();

    try {
      render(
        <LazyPanelBoundary label="letra" onRetry={onRetry}>
          <UnstableChunk />
        </LazyPanelBoundary>,
      );

      expect(screen.getByRole('alert')).toHaveTextContent('Não foi possível abrir letra agora.');

      shouldFail = false;
      fireEvent.click(screen.getByRole('button', { name: 'Tentar novamente' }));

      expect(onRetry).toHaveBeenCalledTimes(1);
      expect(screen.getByText('Painel recuperado após retry')).toBeInTheDocument();
    } finally {
      consoleErrorSpy.mockRestore();
    }
  });
});
