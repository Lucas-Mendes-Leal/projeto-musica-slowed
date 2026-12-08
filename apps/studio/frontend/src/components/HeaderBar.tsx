import { Disc3, Film, FolderKanban, Layers, ShieldCheck, Sliders, Sparkles } from 'lucide-react';
import type {
  DspCapabilities,
  GpuCapabilities,
  HealthResponse,
  StudioTabId,
} from '../types/studio.js';

interface HeaderBarProps {
  activeTab: StudioTabId;
  onSelectTab: (tab: StudioTabId) => void;
  health: HealthResponse | null;
  capabilities: DspCapabilities | null;
  gpuCapabilities?: GpuCapabilities | null;
  connectionError: string | null;
  activeJobsCount: number;
  customPresetsCount: number;
}

export function HeaderBar({
  activeTab,
  onSelectTab,
  health,
  capabilities,
  gpuCapabilities,
  connectionError,
  activeJobsCount,
  customPresetsCount,
}: HeaderBarProps) {
  const tabs: Array<{ id: StudioTabId; label: string; badge?: number; icon: typeof Disc3 }> = [
    { id: 'studio', label: 'Estúdio & Biblioteca', icon: Disc3 },
    { id: 'producer', label: 'Modo Produtor (GPU)', icon: Sparkles },
    { id: 'batch', label: 'Fila em Lote', badge: activeJobsCount, icon: FolderKanban },
    { id: 'video', label: 'Vídeo YouTube', icon: Film },
    { id: 'presets', label: 'Presets (JSON)', badge: customPresetsCount, icon: Sliders },
  ];

  return (
    <header className="border-b border-studio-border bg-studio-card/95 backdrop-blur">
      <div className="mx-auto flex max-w-7xl flex-col gap-3 px-4 py-4 sm:px-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex min-w-0 items-center gap-3">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-violet-500 to-cyan-500 text-white shadow-lg shadow-violet-950/40">
              <Layers className="h-5 w-5" aria-hidden="true" />
            </div>
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-2">
                <h1 className="text-lg font-bold tracking-tight text-white">SlowCore Studio</h1>
                <span className="inline-flex items-center gap-1 rounded-full border border-emerald-500/30 bg-emerald-500/10 px-2.5 py-0.5 text-xs font-medium text-emerald-300">
                  <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
                  100% no seu PC
                </span>
              </div>
              <p className="text-xs text-slate-400">
                Estúdio Web Local · Qualidade de estúdio (-14 LUFS) sem envio para nuvem
              </p>
            </div>
          </div>

          <div
            aria-live="polite"
            className={`inline-flex items-center gap-2 rounded-lg border px-3 py-1.5 text-xs font-medium ${
              connectionError
                ? 'border-rose-500/40 bg-rose-500/10 text-rose-200'
                : 'border-studio-border bg-studio-bg text-slate-200'
            }`}
          >
            <span
              aria-hidden="true"
              className={`h-2 w-2 rounded-full ${
                connectionError ? 'bg-rose-400' : health?.databaseReady ? 'bg-emerald-400' : 'bg-amber-400'
              }`}
            />
            {connectionError ? (
              <span>API desconectada: {connectionError}</span>
            ) : health ? (
              <span>
                API conectada ·{' '}
                {capabilities?.rubberbandAvailable
                  ? 'FFmpeg + Rubberband prontos'
                  : capabilities?.ffmpegAvailable
                    ? 'FFmpeg pronto'
                    : 'Modo básico'}
                {gpuCapabilities?.cudaAvailable && gpuCapabilities.deviceName
                  ? ` · ${gpuCapabilities.deviceName.replace(/^NVIDIA\s+GeForce\s+/i, '')} pronta`
                  : ''}
              </span>
            ) : (
              <span>Conectando ao servidor local...</span>
            )}
          </div>
        </div>

        <nav
          role="tablist"
          aria-label="Áreas principais do estúdio"
          className="flex flex-wrap gap-2"
        >
          {tabs.map((tab) => {
            const Icon = tab.icon;
            const selected = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={selected}
                onClick={() => onSelectTab(tab.id)}
                className={`inline-flex items-center gap-2 rounded-lg border px-3.5 py-2 text-sm font-medium transition ${
                  selected
                    ? 'border-violet-400/70 bg-violet-500/20 text-white'
                    : 'border-studio-border bg-studio-bg/70 text-slate-300 hover:border-slate-500 hover:text-white'
                }`}
              >
                <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                <span>{tab.label}</span>
                {typeof tab.badge === 'number' && tab.badge > 0 && (
                  <span className="rounded-full bg-slate-800 px-2 py-0.5 text-xs font-semibold text-slate-200">
                    {tab.badge}
                  </span>
                )}
              </button>
            );
          })}
        </nav>
      </div>
    </header>
  );
}
