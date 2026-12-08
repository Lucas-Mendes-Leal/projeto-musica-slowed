import { Layers, Settings2 } from 'lucide-react';
import { useEffect, useState } from 'react';
import {
  getAndroidBridge,
  type SlowCoreAndroidBridge,
} from '../../android/androidBridge';

interface FloatingBubbleCardProps {
  /** Para testes; por padrão usa a ponte do APK Android. */
  readonly bridge?: SlowCoreAndroidBridge | null;
}

/**
 * Card "Bolha sobre outros apps" (docs/design.md 6.4). Só aparece dentro do APK
 * Android, onde existe a ponte nativa para abrir a Bolha Flutuante.
 */
export function FloatingBubbleCard({ bridge }: FloatingBubbleCardProps) {
  const androidBridge = bridge === undefined ? getAndroidBridge() : bridge;
  const [running, setRunning] = useState(false);

  useEffect(() => {
    if (!androidBridge?.isFloatingBubbleRunning) {
      return undefined;
    }
    const refresh = () => {
      try {
        setRunning(Boolean(androidBridge.isFloatingBubbleRunning?.()));
      } catch {
        setRunning(false);
      }
    };
    refresh();
    // A Bolha pode ser fechada pela notificação enquanto esta aba está aberta
    document.addEventListener('visibilitychange', refresh);
    return () => document.removeEventListener('visibilitychange', refresh);
  }, [androidBridge]);

  if (!androidBridge?.openFloatingBubble) {
    return null;
  }

  return (
    <section
      aria-labelledby="floating-bubble-title"
      className="rounded-2xl border border-studio-border bg-studio-card p-4"
    >
      <div className="flex items-start gap-3">
        <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-violet-500/15 text-violet-300">
          <Layers className="h-5 w-5" aria-hidden="true" />
        </div>
        <div className="min-w-0 flex-1">
          <h2
            id="floating-bubble-title"
            className="text-sm font-semibold text-gray-100"
          >
            Bolha sobre outros apps
          </h2>
          <p className="mt-1 text-xs text-gray-400">
            Abre uma bolinha por cima do YouTube, Spotify e outros apps com
            Reverb (eco), Graves e EQ. A velocidade do Slowed/Nightcore só
            funciona aqui dentro do SlowCore.
          </p>
          <p className="mt-1 text-xs font-semibold" aria-live="polite">
            {running ? (
              <span className="text-emerald-300">Bolha ligada</span>
            ) : (
              <span className="text-gray-500">Bolha desligada</span>
            )}
          </p>
        </div>
      </div>

      <div className="mt-3 flex flex-wrap gap-2">
        <button
          type="button"
          onClick={() => androidBridge.openFloatingBubble?.()}
          className="inline-flex min-h-[44px] flex-1 items-center justify-center gap-2 rounded-xl bg-violet-600 px-4 text-sm font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
        >
          <Layers className="h-4 w-4" aria-hidden="true" />
          <span>{running ? 'Abrir controles da Bolha' : 'Mostrar Bolha Flutuante'}</span>
        </button>
        {androidBridge.openFloatingBubbleOptions && (
          <button
            type="button"
            onClick={() => androidBridge.openFloatingBubbleOptions?.()}
            className="inline-flex min-h-[44px] items-center justify-center gap-2 rounded-xl border border-studio-border px-4 text-sm text-gray-200 transition hover:border-violet-500/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
          >
            <Settings2 className="h-4 w-4" aria-hidden="true" />
            <span>Opções avançadas</span>
          </button>
        )}
      </div>
    </section>
  );
}
