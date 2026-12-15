import { fireEvent, render, screen } from '@testing-library/react';
import { ListMusic, Plus } from 'lucide-react';
import { describe, expect, it, vi } from 'vitest';
import { BottomSheet } from '../../src/local-studio/components/BottomSheet';
import { EmptyState } from '../../src/local-studio/components/EmptyState';

describe('EmptyState (D6.2)', () => {
  it('tela inteira mostra título, frase e botões que resolvem', () => {
    const onAdd = vi.fn();
    const onDevice = vi.fn();
    render(
      <EmptyState
        variant="screen"
        icon={ListMusic}
        title="Esta playlist está vazia"
        message="Escolha músicas que já estão no celular."
        actions={[
          { label: 'Adicionar músicas', icon: Plus, onClick: onAdd, primary: true },
          { label: 'Do celular', onClick: onDevice, disabled: true },
        ]}
      />,
    );
    expect(screen.getByRole('heading', { name: 'Esta playlist está vazia' })).toBeInTheDocument();
    expect(screen.getByText('Escolha músicas que já estão no celular.')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Adicionar músicas' }));
    expect(onAdd).toHaveBeenCalledTimes(1);
    expect(screen.getByRole('button', { name: 'Do celular' })).toBeDisabled();
  });

  it('lista vazia funciona sem título e sem botões', () => {
    render(<EmptyState icon={ListMusic} message="Nenhuma rádio salva ainda." />);
    expect(screen.getByText('Nenhuma rádio salva ainda.')).toBeInTheDocument();
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
  });
});

describe('BottomSheet (D6.2)', () => {
  it('abre como janela, fecha ao tocar fora ou no Esc e não fecha ao tocar dentro', () => {
    const onClose = vi.fn();
    render(
      <BottomSheet label="Nova playlist" onClose={onClose}>
        <button type="button">Salvar playlist</button>
      </BottomSheet>,
    );
    const dialog = screen.getByRole('dialog', { name: 'Nova playlist' });
    expect(dialog).toHaveAttribute('aria-modal', 'true');

    fireEvent.click(screen.getByRole('button', { name: 'Salvar playlist' }));
    expect(onClose).not.toHaveBeenCalled();

    fireEvent.click(dialog.parentElement!);
    expect(onClose).toHaveBeenCalledTimes(1);

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(2);
  });
});
