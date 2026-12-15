import { useEffect, type ReactNode } from 'react';

interface BottomSheetProps {
  label: string;
  onClose: () => void;
  children: ReactNode;
}

/**
 * Janela que sobe de baixo (D6.2), no mesmo estilo da folha de ações da música:
 * fundo escurecido, alça no topo, sempre visível e perto do dedo. Tocar fora ou
 * apertar Esc fecha.
 */
export function BottomSheet({ label, onClose, children }: BottomSheetProps) {
  useEffect(() => {
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape') onClose();
    }
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [onClose]);

  return (
    <div
      onClick={onClose}
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/60 backdrop-blur-[2px]"
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-label={label}
        onClick={(event) => event.stopPropagation()}
        className="max-h-[88vh] w-full max-w-lg overflow-y-auto overscroll-contain rounded-t-3xl border-t border-studio-border bg-studio-card px-4 pb-6 pt-3 shadow-2xl"
      >
        <div className="mx-auto mb-3 h-1 w-10 rounded-full bg-gray-600" aria-hidden="true" />
        {children}
      </div>
    </div>
  );
}
