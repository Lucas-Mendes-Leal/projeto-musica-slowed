import { Layers, Settings2 } from 'lucide-react';
import { useEffect, useState } from 'react';
import {
  getAndroidBridge,
  type AndroidBridgeGlobalScope,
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
  const [autoShow, setAutoShow] = useState(false);

  useEffect(() => {
    if (!androidBridge) {
      return undefined;
    }
    const refresh = () => {
      try {
        setRunning(Boolean(androidBridge.isFloatingBubbleRunning?.()));
      } catch {
        setRunning(false);
      }
      try {
        setAutoShow(Boolean(androidBridge.isFloatingBubbleAutoShowEnabled?.()));
      } catch {
        setAutoShow(false);
      }
    };
    refresh();
    // A Bolha pode ser fechada pela notificação ou ter a permissão alterada nas Configurações
    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    scope.__SLOWCORE_BUBBLE_UPDATED__ = refresh;
    document.addEventListener('visibilitychange', refresh);
    window.addEventListener('focus', refresh);
    return () => {
      if (scope.__SLOWCORE_BUBBLE_UPDATED__ === refresh) {
        delete scope.__SLOWCORE_BUBBLE_UPDATED__;
      }
      document.removeEventListener('visibilitychange', refresh);
      window.removeEventListener('focus', refresh);
    };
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
            Bolha Flutuante
          </h2>
          <p className="mt-1 text-xs text-gray-400">
            Troca velocidade (Slowed, Nightcore, Sped Up) e ambientes do
            SlowCore com o app minimizado, e também aplica Reverb (eco), Graves
            e EQ por cima de outros apps (YouTube, Spotify etc.).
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

      {androidBridge.setFloatingBubbleAutoShow && (
        <button
          type="button"
          role="switch"
          aria-checked={autoShow}
          onClick={() => {
            const saved = Boolean(androidBridge.setFloatingBubbleAutoShow?.(!autoShow));
            setAutoShow(saved);
          }}
          className={`mt-3 flex min-h-[44px] w-full items-center justify-between gap-3 rounded-xl border px-3 py-2 text-left transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
            autoShow
              ? 'border-violet-500/60 bg-violet-500/10 text-gray-100'
              : 'border-studio-border bg-studio-bg/60 text-gray-200 hover:border-violet-500/40'
          }`}
        >
          <span className="min-w-0 flex-1">
            <span className="block text-xs font-semibold">
              Mostrar a Bolha ao sair do app com música
            </span>
            <span className="mt-0.5 block text-[11px] text-gray-400">
              Abre sozinha ao sair com música tocando (exceto YouTube) e fecha ao voltar.
            </span>
          </span>
          <span
            className={`shrink-0 rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
              autoShow
                ? 'bg-violet-500/25 text-violet-200'
                : 'bg-white/5 text-gray-400'
            }`}
          >
            {autoShow ? 'Ligado' : 'Desligado'}
          </span>
        </button>
      )}
    </section>
  );
}
