import { AUDIO_LIMITS } from '@slowcore/audio-presets';
import {
  ArrowLeftRight,
  CheckCircle2,
  Download,
  ListMusic,
  SlidersHorizontal,
  Sparkles,
  Upload,
  Volume2,
} from 'lucide-react';
import { useState, type ReactNode } from 'react';

type StudioTab = 'presets' | 'adjust' | 'export';

export interface MobileStudioViewProps {
  readonly hasTrack: boolean;
  readonly decoding: boolean;
  readonly exporting: boolean;
  readonly exportStatus: string | null;
  readonly activeEffectLabel: string;
  readonly estimatedOutputDurationLabel: string;
  readonly mode: 'auto' | 'manual';
  readonly autoExplanation: string;
  readonly detectedBpm: number | null;
  readonly effectiveBpm: number | null;
  readonly bpmInput: string;
  readonly compareOriginal: boolean;
  readonly loudnessNormEnabled: boolean;
  readonly loudnessLabel: string;
  readonly presetSectionNode: ReactNode;
  readonly manualControlsNode: ReactNode;
  readonly jsonToolsNode: ReactNode;
  readonly hasMiniPlayer: boolean;
  readonly onModeSwitch: (mode: 'auto' | 'manual') => void;
  readonly onBpmFactor: (factor: 0.5 | 2) => void;
  readonly onManualBpmInput: (value: string) => void;
  readonly onToggleCompare: () => void;
  readonly onToggleLoudness: () => void;
  readonly onExportWav: () => void;
  readonly onPickFile: () => void;
  readonly onOpenPlaylists: () => void;
}

/**
 * Aba Estúdio organizada em 3 sub-abas limpas (`Presets`, `Ajuste`, `Exportar`) para o
 * shell mobile Android (Etapa D2.2 — Opção A).
 */
export function MobileStudioView({
  hasTrack,
  decoding,
  exporting,
  exportStatus,
  activeEffectLabel,
  estimatedOutputDurationLabel,
  mode,
  autoExplanation,
  detectedBpm,
  effectiveBpm,
  bpmInput,
  compareOriginal,
  loudnessNormEnabled,
  loudnessLabel,
  presetSectionNode,
  manualControlsNode,
  jsonToolsNode,
  hasMiniPlayer,
  onModeSwitch,
  onBpmFactor,
  onManualBpmInput,
  onToggleCompare,
  onToggleLoudness,
  onExportWav,
  onPickFile,
  onOpenPlaylists,
}: MobileStudioViewProps) {
  const [tab, setTab] = useState<StudioTab>('presets');

  return (
    <main
      className={`mx-auto max-w-5xl space-y-4 px-4 py-4 sm:px-6 ${
        hasMiniPlayer ? 'pb-28' : ''
      }`}
    >
      {!hasTrack && (
        <section className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-studio-border bg-studio-card px-4 py-3">
          <div className="min-w-0">
            <h2 className="text-xs font-semibold text-gray-100">
              Sem música tocando
            </h2>
            <p className="text-[11px] text-gray-400">
              Escolha um som para testar os efeitos ao vivo.
            </p>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            <button
              type="button"
              onClick={onOpenPlaylists}
              className="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 text-xs font-semibold text-gray-200 transition hover:border-violet-500/60"
            >
              <ListMusic className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
              <span>Playlists</span>
            </button>
            <button
              type="button"
              disabled={decoding}
              onClick={onPickFile}
              className="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl bg-violet-600 px-3 text-xs font-semibold text-white transition hover:bg-violet-500 disabled:opacity-50"
            >
              <Upload className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Celular</span>
            </button>
          </div>
        </section>
      )}

      {/* Barra de 3 sub-abas do Estúdio */}
      <div
        role="tablist"
        aria-label="Seções do Estúdio"
        className="grid grid-cols-3 gap-1.5 rounded-2xl border border-studio-border bg-studio-card p-1.5"
      >
        {(
          [
            { id: 'presets', label: 'Presets' },
            { id: 'adjust', label: 'Ajuste' },
            { id: 'export', label: 'Exportar' },
          ] as const
        ).map((item) => {
          const active = tab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => setTab(item.id)}
              className={`min-h-[44px] rounded-xl px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                active
                  ? 'bg-violet-600 text-white shadow'
                  : 'text-gray-300 hover:bg-white/5 hover:text-white'
              }`}
            >
              {item.label}
            </button>
          );
        })}
      </div>

      {tab === 'presets' && <div className="space-y-4">{presetSectionNode}</div>}

      {tab === 'adjust' && (
        <div className="space-y-4">
          <section className="space-y-3 rounded-2xl border border-studio-border bg-studio-card p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-gray-400">
                <SlidersHorizontal className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
                <span>Modo de processamento</span>
              </h2>

              <div className="inline-flex rounded-xl border border-studio-border bg-studio-bg p-1 text-xs">
                <button
                  type="button"
                  aria-pressed={mode === 'auto'}
                  onClick={() => onModeSwitch('auto')}
                  className={`min-h-[36px] rounded-lg px-3 font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                    mode === 'auto'
                      ? 'bg-violet-600 text-white'
                      : 'text-gray-300 hover:text-white'
                  }`}
                >
                  Automático
                </button>
                <button
                  type="button"
                  aria-pressed={mode === 'manual'}
                  onClick={() => onModeSwitch('manual')}
                  className={`min-h-[36px] rounded-lg px-3 font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 ${
                    mode === 'manual'
                      ? 'bg-cyan-600 text-white'
                      : 'text-gray-300 hover:text-white'
                  }`}
                >
                  Manual
                </button>
              </div>
            </div>

            {mode === 'auto' ? (
              <div className="flex items-start gap-2.5 rounded-xl border border-violet-500/30 bg-violet-500/10 px-3.5 py-2.5 text-xs text-violet-100">
                <Sparkles
                  className="mt-0.5 h-4 w-4 shrink-0 text-violet-300"
                  aria-hidden="true"
                />
                <p>{autoExplanation}</p>
              </div>
            ) : (
              <p className="rounded-xl border border-studio-border bg-studio-bg px-3.5 py-2.5 text-xs text-gray-300">
                Os controles abaixo ajustam velocidade, eco e graves direto.
              </p>
            )}

            {hasTrack && (
              <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-studio-border bg-studio-bg px-3 py-2 text-xs">
                <div className="flex items-center gap-1.5">
                  <span className="text-gray-400">Ritmo:</span>
                  <strong className="text-cyan-200">
                    {effectiveBpm !== null ? `~${effectiveBpm} BPM` : 'Não detectado'}
                  </strong>
                  {detectedBpm !== null && effectiveBpm === detectedBpm && (
                    <span className="text-[11px] text-gray-500">(auto)</span>
                  )}
                </div>

                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => onBpmFactor(0.5)}
                    aria-label="Dividir BPM por 2"
                    className="min-h-[36px] min-w-[36px] rounded-lg border border-studio-border px-2 text-xs font-semibold text-gray-200 hover:border-violet-400 hover:text-white"
                  >
                    ÷2
                  </button>
                  <button
                    type="button"
                    onClick={() => onBpmFactor(2)}
                    aria-label="Multiplicar BPM por 2"
                    className="min-h-[36px] min-w-[36px] rounded-lg border border-studio-border px-2 text-xs font-semibold text-gray-200 hover:border-violet-400 hover:text-white"
                  >
                    ×2
                  </button>
                  <input
                    type="number"
                    min={AUDIO_LIMITS.bpm.min}
                    max={AUDIO_LIMITS.bpm.max}
                    value={bpmInput}
                    onChange={(e) => onManualBpmInput(e.target.value)}
                    aria-label="Ajustar BPM manualmente"
                    placeholder="BPM"
                    className="min-h-[36px] w-16 rounded-lg border border-studio-border bg-studio-card px-2 text-center text-xs text-gray-100 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
                  />
                </div>
              </div>
            )}
          </section>

          {manualControlsNode}
        </div>
      )}

      {tab === 'export' && (
        <div className="space-y-4">
          <section className="space-y-3 rounded-2xl border border-studio-border bg-studio-card p-4">
            <h2 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
              Comparar e volume
            </h2>

            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              <button
                type="button"
                disabled={!hasTrack}
                onClick={onToggleCompare}
                aria-pressed={compareOriginal}
                className={`inline-flex min-h-[44px] items-center justify-center gap-2 rounded-xl border px-3.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 disabled:opacity-45 ${
                  compareOriginal
                    ? 'border-amber-400 bg-amber-500/15 text-amber-100'
                    : 'border-studio-border bg-studio-bg text-gray-200 hover:border-cyan-400/60'
                }`}
              >
                <ArrowLeftRight className="h-3.5 w-3.5" aria-hidden="true" />
                <span>
                  {compareOriginal
                    ? 'Ouvindo: original'
                    : 'Ouvindo: com efeito'}
                </span>
              </button>

              <button
                type="button"
                onClick={onToggleLoudness}
                aria-pressed={loudnessNormEnabled}
                aria-label="Mesmo volume em todas"
                className={`inline-flex min-h-[44px] items-center justify-center gap-2 rounded-xl border px-3.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400 ${
                  loudnessNormEnabled
                    ? 'border-emerald-400/70 bg-emerald-500/15 text-emerald-100'
                    : 'border-studio-border bg-studio-bg text-gray-300 hover:border-emerald-400/50 hover:text-white'
                }`}
              >
                <Volume2 className="h-3.5 w-3.5 text-emerald-300" aria-hidden="true" />
                <span>{loudnessLabel}</span>
              </button>
            </div>
          </section>

          <section className="space-y-3 rounded-2xl border border-studio-border bg-studio-card p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
                Exportar áudio (.WAV)
              </h2>
              {hasTrack && (
                <span className="text-xs font-medium text-violet-300">
                  {activeEffectLabel}
                  {estimatedOutputDurationLabel
                    ? ` · ${estimatedOutputDurationLabel}`
                    : ''}
                </span>
              )}
            </div>

            <button
              type="button"
              disabled={!hasTrack || exporting}
              onClick={onExportWav}
              className="inline-flex min-h-[48px] w-full items-center justify-center gap-2 rounded-xl bg-emerald-600 px-4 text-sm font-semibold text-white transition hover:bg-emerald-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400 disabled:opacity-45"
            >
              <Download className="h-4 w-4" aria-hidden="true" />
              <span>
                {exporting ? 'Preparando o arquivo...' : 'Baixar versão pronta (.WAV)'}
              </span>
            </button>

            {exportStatus && (
              <div
                role="status"
                className="flex items-center gap-2 rounded-xl border border-emerald-500/40 bg-emerald-500/10 px-3 py-2 text-xs text-emerald-200"
              >
                <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden="true" />
                <span>{exportStatus}</span>
              </div>
            )}
          </section>

          <section className="space-y-2.5 rounded-2xl border border-studio-border bg-studio-card p-4">
            <div>
              <h2 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
                Seus presets em arquivo
              </h2>
              <p className="mt-1 text-xs text-gray-400">
                Guarde seus presets num arquivo ou abra um que já tem.
              </p>
            </div>
            {jsonToolsNode}
          </section>
        </div>
      )}
    </main>
  );
}
