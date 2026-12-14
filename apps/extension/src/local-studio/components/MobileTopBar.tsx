import { AudioLines, Layers, Settings2 } from 'lucide-react';
import { useEffect, useState } from 'react';
import {
  getAndroidBridge,
  type AndroidBridgeGlobalScope,
  type SlowCoreAndroidBridge,
} from '../../android/androidBridge';

interface MobileTopBarProps {
  readonly title: string;
  readonly subtitle?: string;
  readonly bridge?: SlowCoreAndroidBridge | null;
}

/**
 * Cabeçalho compacto do shell mobile Android com acesso em 1 toque à Bolha Flutuante
 * (ligar/desligar) e painel rápido de opções da Bolha (Etapa D1.1).
 */
export function MobileTopBar({ title, subtitle, bridge }: MobileTopBarProps) {
  const androidBridge = bridge === undefined ? getAndroidBridge() : bridge;
  const [running, setRunning] = useState(false);
  const [autoShow, setAutoShow] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);

  useEffect(() => {
    if (!androidBridge) return undefined;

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
    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const prev = scope.__SLOWCORE_BUBBLE_UPDATED__;
    const listener = () => {
      refresh();
      prev?.();
    };
    scope.__SLOWCORE_BUBBLE_UPDATED__ = listener;
    document.addEventListener('visibilitychange', refresh);
    window.addEventListener('focus', refresh);
    return () => {
      if (scope.__SLOWCORE_BUBBLE_UPDATED__ === listener) {
        if (prev) {
          scope.__SLOWCORE_BUBBLE_UPDATED__ = prev;
        } else {
          delete scope.__SLOWCORE_BUBBLE_UPDATED__;
        }
      }
      document.removeEventListener('visibilitychange', refresh);
      window.removeEventListener('focus', refresh);
    };
  }, [androidBridge]);

  if (!androidBridge?.openFloatingBubble) {
    return null;
  }

  function handleToggleBubble(): void {
    if (!androidBridge) return;
    if (running && androidBridge.closeFloatingBubble) {
      androidBridge.closeFloatingBubble();
      setRunning(false);
      return;
    }
    androidBridge.openFloatingBubble?.();
  }

  return (
    <header className="sticky top-0 z-30 border-b border-studio-border bg-studio-bg/95 backdrop-blur">
      <div className="mx-auto flex max-w-5xl items-center justify-between gap-3 px-4 py-2.5 sm:px-6">
        <div className="flex min-w-0 items-center gap-2.5">
          <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-violet-500/15 text-violet-300 ring-1 ring-violet-500/30">
            <AudioLines className="h-4 w-4" aria-hidden="true" />
          </div>
          <div className="min-w-0">
            <h1 className="truncate text-sm font-bold tracking-tight text-gray-100">
              {title}
            </h1>
            {subtitle && (
              <p className="truncate text-[11px] text-gray-400">{subtitle}</p>
            )}
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-1.5">
          <button
            type="button"
            aria-pressed={running}
            onClick={handleToggleBubble}
            aria-label={running ? 'Desligar Bolha Flutuante' : 'Ligar Bolha Flutuante'}
            className={`inline-flex min-h-[40px] items-center gap-1.5 rounded-full border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
              running
                ? 'border-violet-500/70 bg-violet-500/20 text-violet-100'
                : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/50'
            }`}
          >
            <span
              className={`h-2 w-2 rounded-full ${
                running
                  ? 'bg-emerald-400 shadow-[0_0_8px_rgba(16,185,129,0.75)]'
                  : 'bg-gray-500'
              }`}
              aria-hidden="true"
            />
            <Layers className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Bolha</span>
            <span className="sr-only">{running ? 'ON' : 'OFF'}</span>
          </button>

          {(androidBridge.openFloatingBubbleOptions ||
            androidBridge.setFloatingBubbleAutoShow) && (
            <button
              type="button"
              aria-expanded={menuOpen}
              aria-label="Opções da Bolha Flutuante"
              onClick={() => setMenuOpen((open) => !open)}
              className="inline-flex h-10 w-10 items-center justify-center rounded-full border border-studio-border bg-studio-card text-gray-300 transition hover:border-violet-500/50 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              <Settings2 className="h-4 w-4" aria-hidden="true" />
            </button>
          )}
        </div>
      </div>

      {menuOpen && (
        <div className="mx-auto max-w-5xl border-t border-studio-border bg-studio-card px-4 py-3 sm:px-6">
          <div className="flex flex-wrap items-center justify-between gap-2 pb-2">
            <span className="text-xs font-semibold text-gray-200">
              Bolha Flutuante:{' '}
              <span className={running ? 'text-emerald-300' : 'text-gray-400'}>
                {running ? 'Ligada' : 'Desligada'}
              </span>
            </span>
            <button
              type="button"
              onClick={() => {
                handleToggleBubble();
                setMenuOpen(false);
              }}
              className="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl bg-violet-600 px-3 text-xs font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              {running ? 'Fechar Bolha' : 'Mostrar Bolha'}
            </button>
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
              className={`flex min-h-[44px] w-full items-center justify-between gap-3 rounded-xl border px-3 py-2 text-left text-xs transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                autoShow
                  ? 'border-violet-500/60 bg-violet-500/10 text-gray-100'
                  : 'border-studio-border bg-studio-bg text-gray-200'
              }`}
            >
              <span className="font-medium">Mostrar ao sair com música</span>
              <span
                className={`rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                  autoShow ? 'bg-violet-500/25 text-violet-200' : 'bg-white/5 text-gray-400'
                }`}
              >
                {autoShow ? 'Ligado' : 'Desligado'}
              </span>
            </button>
          )}

          {androidBridge.openFloatingBubbleOptions && (
            <button
              type="button"
              onClick={() => {
                setMenuOpen(false);
                androidBridge.openFloatingBubbleOptions?.();
              }}
              className="mt-2 flex min-h-[44px] w-full items-center justify-center gap-2 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-semibold text-gray-200 transition hover:border-violet-500/50 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              <Settings2 className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Opções avançadas</span>
            </button>
          )}
        </div>
      )}
    </header>
  );
}
