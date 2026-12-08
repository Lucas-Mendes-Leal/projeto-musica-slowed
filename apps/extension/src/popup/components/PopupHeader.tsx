import type { AudioSettings } from '@slowcore/audio-presets';
import { AudioLines, FolderOpen, Power, Radio, ShieldAlert, TriangleAlert } from 'lucide-react';
import type { TabMediaStatus } from '../../shared/messages';
import { formatPlatformDisplayName } from '../../shared/siteSupport';

interface PopupHeaderProps {
  readonly tabStatus: TabMediaStatus;
  readonly settings: AudioSettings;
  readonly busy: boolean;
  readonly onTogglePower: () => void;
  readonly onOpenLocalFile: () => void;
}

export function PopupHeader({
  tabStatus,
  settings,
  busy,
  onTogglePower,
  onOpenLocalFile,
}: PopupHeaderProps) {
  const isEffectOn = settings.enabled && settings.presetId !== 'normal';
  const platformLabel = `Conectado: ${formatPlatformDisplayName(tabStatus.platform)}`;

  return (
    <header className="border-b border-studio-border bg-studio-card/90 px-4 py-3">
      <div className="flex items-center justify-between gap-2">
        <div className="flex min-w-0 items-center gap-2">
          <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-violet-500/20 text-violet-300 ring-1 ring-violet-500/40">
            <AudioLines className="h-4 w-4" aria-hidden="true" />
          </div>
          <div className="min-w-0">
            <h1 className="truncate text-sm font-semibold tracking-tight text-gray-100">
              SlowCore Studio
            </h1>
            <p className="truncate text-[11px] text-gray-400">
              {isEffectOn
                ? `${settings.speed.toFixed(2)}x · Proteção ativa`
                : 'Som original'}
            </p>
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-1.5">
          <button
            type="button"
            onClick={onOpenLocalFile}
            className="inline-flex items-center gap-1.5 rounded-lg border border-studio-border bg-studio-bg px-2 py-1.5 text-xs font-medium text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
          >
            <FolderOpen className="h-3.5 w-3.5 shrink-0 text-violet-300" aria-hidden="true" />
            <span>Arquivo local</span>
          </button>

          <button
            type="button"
            onClick={onTogglePower}
            disabled={busy}
            aria-pressed={isEffectOn}
            className={`inline-flex items-center gap-1 rounded-lg border px-2 py-1.5 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:opacity-50 ${
              isEffectOn
                ? 'border-violet-500 bg-violet-600/25 text-violet-100 hover:bg-violet-600/35'
                : 'border-studio-border bg-studio-bg text-gray-300 hover:border-gray-500 hover:text-white'
            }`}
          >
            <Power className="h-3.5 w-3.5" aria-hidden="true" />
            <span>{isEffectOn ? 'Ativo' : 'Desligado'}</span>
          </button>
        </div>
      </div>

      <div className="mt-2.5 flex items-center justify-between gap-2 text-xs">
        {!tabStatus.supported ? (
          tabStatus.drmRestricted ? (
            <div className="flex min-w-0 items-center gap-1.5 text-amber-300">
              <ShieldAlert className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              <span className="truncate">
                Protegido por DRM ({tabStatus.drmRestricted.serviceName})
              </span>
            </div>
          ) : tabStatus.optionalSite ? (
            <div className="flex min-w-0 items-center gap-1.5 text-cyan-200">
              <Radio className="h-3.5 w-3.5 shrink-0 text-cyan-400" aria-hidden="true" />
              <span className="truncate">
                {tabStatus.optionalSite.label} ·{' '}
                {tabStatus.optionalSite.granted
                  ? 'Aguardando player na página'
                  : 'Permissão opcional'}
              </span>
            </div>
          ) : (
            <div className="flex min-w-0 items-center gap-1.5 text-gray-400">
              <Radio className="h-3.5 w-3.5 shrink-0 text-gray-500" aria-hidden="true" />
              <span className="truncate">Aba fora do YouTube / players ativos</span>
            </div>
          )
        ) : tabStatus.adPlaying ? (
          <div className="flex min-w-0 items-center gap-1.5 text-amber-300">
            <TriangleAlert className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            <span className="truncate">
              Anúncio em reprodução · efeito pausado temporariamente
            </span>
          </div>
        ) : tabStatus.platform === 'tab-capture' ? (
          <div className="flex min-w-0 items-center gap-1.5 text-amber-200">
            <Radio className="h-3.5 w-3.5 shrink-0 text-amber-300" aria-hidden="true" />
            <span className="truncate font-medium">
              Modo Compatibilidade
              {(tabStatus.tabCapture?.serviceLabel ?? tabStatus.trackTitle)
                ? ` · ${tabStatus.tabCapture?.serviceLabel ?? tabStatus.trackTitle}`
                : ''}
            </span>
            <span className="shrink-0 rounded-full border border-amber-400/40 bg-amber-500/15 px-1.5 py-0.5 text-[10px] font-semibold text-amber-200">
              Beta
            </span>
          </div>
        ) : (
          <div className="flex min-w-0 items-center gap-1.5 text-emerald-300">
            <Radio className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            <span className="shrink-0 font-medium">{platformLabel}</span>
            {tabStatus.trackTitle && (
              <span
                className="truncate text-gray-400"
                title={tabStatus.trackTitle}
              >
                · {tabStatus.trackTitle}
              </span>
            )}
          </div>
        )}

        {tabStatus.supported && tabStatus.rememberedForVideo && (
          <span className="shrink-0 rounded-full border border-violet-500/40 bg-violet-500/15 px-2 py-0.5 text-[10px] font-medium text-violet-200">
            Salvo nesta música
          </span>
        )}
      </div>
    </header>
  );
}
