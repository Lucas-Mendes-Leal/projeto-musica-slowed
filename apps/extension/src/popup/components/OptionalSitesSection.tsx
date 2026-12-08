import { useState } from 'react';
import { ChevronDown, Globe, ShieldAlert, Trash2 } from 'lucide-react';
import {
  BANDCAMP_ORIGINS,
  SOUNDCLOUD_ORIGINS,
} from '../../shared/siteSupport';

interface OptionalSitesSectionProps {
  readonly grantedOrigins: readonly string[];
  readonly busy: boolean;
  readonly onEnableSite: (origins: readonly string[], label: string) => Promise<void>;
  readonly onDisableSite: (origins: readonly string[], label: string) => Promise<void>;
}

const KNOWN_SITES: ReadonlyArray<{
  readonly id: string;
  readonly label: string;
  readonly origins: readonly string[];
}> = [
  { id: 'soundcloud', label: 'SoundCloud', origins: SOUNDCLOUD_ORIGINS },
  { id: 'bandcamp', label: 'Bandcamp', origins: BANDCAMP_ORIGINS },
];

export function OptionalSitesSection({
  grantedOrigins,
  busy,
  onEnableSite,
  onDisableSite,
}: OptionalSitesSectionProps) {
  const [open, setOpen] = useState(false);

  const knownOriginSet = new Set(KNOWN_SITES.flatMap((site) => site.origins));
  const customOrigins = grantedOrigins.filter((origin) => !knownOriginSet.has(origin));

  return (
    <section className="rounded-xl border border-studio-border bg-studio-card/70">
      <button
        type="button"
        onClick={() => setOpen((prev) => !prev)}
        aria-expanded={open}
        aria-controls="optional-sites-panel"
        className="flex w-full items-center justify-between gap-2 px-3 py-2 text-left text-xs font-medium text-gray-200 transition hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
      >
        <span className="inline-flex items-center gap-1.5">
          <Globe className="h-3.5 w-3.5 text-cyan-300" aria-hidden="true" />
          <span>Sites extras (SoundCloud, Bandcamp e HTML5)</span>
        </span>
        <ChevronDown
          className={`h-3.5 w-3.5 shrink-0 text-gray-400 transition-transform ${
            open ? 'rotate-180' : ''
          }`}
          aria-hidden="true"
        />
      </button>

      {open && (
        <div
          id="optional-sites-panel"
          className="space-y-2 border-t border-studio-border px-3 py-2.5 text-xs"
        >
          <p className="text-[11px] text-gray-400">
            Ative apenas nos players onde você deseja transformar áudio ao vivo,
            mantendo o acesso restrito por padrão.
          </p>

          <div className="space-y-1.5">
            {KNOWN_SITES.map((site) => {
              const isGranted = site.origins.every((origin) =>
                grantedOrigins.includes(origin),
              );
              return (
                <div
                  key={site.id}
                  className="flex items-center justify-between gap-2 rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5"
                >
                  <div className="min-w-0">
                    <div className="font-medium text-gray-100">{site.label}</div>
                    <div className="text-[10px] text-gray-400">
                      {isGranted ? 'Autorizado neste navegador' : 'Desativado por padrão'}
                    </div>
                  </div>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => {
                      if (isGranted) {
                        void onDisableSite(site.origins, site.label);
                      } else {
                        void onEnableSite(site.origins, site.label);
                      }
                    }}
                    className={`shrink-0 rounded-lg border px-2.5 py-1 text-[11px] font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 disabled:opacity-50 ${
                      isGranted
                        ? 'border-rose-500/40 bg-rose-500/10 text-rose-200 hover:bg-rose-500/20'
                        : 'border-cyan-500/50 bg-cyan-500/15 text-cyan-100 hover:bg-cyan-500/25'
                    }`}
                  >
                    {isGranted ? `Remover ${site.label}` : `Ativar ${site.label}`}
                  </button>
                </div>
              );
            })}

            {customOrigins.map((origin) => (
              <div
                key={origin}
                className="flex items-center justify-between gap-2 rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5"
              >
                <span className="truncate text-[11px] text-gray-200" title={origin}>
                  {origin}
                </span>
                <button
                  type="button"
                  disabled={busy}
                  aria-label={`Remover site ${origin}`}
                  onClick={() => void onDisableSite([origin], origin)}
                  className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-rose-500/40 bg-rose-500/10 px-2 py-1 text-[11px] text-rose-200 hover:bg-rose-500/20 disabled:opacity-50"
                >
                  <Trash2 className="h-3 w-3" aria-hidden="true" />
                  <span>Remover</span>
                </button>
              </div>
            ))}
          </div>

          <div className="flex items-start gap-1.5 rounded-lg border border-amber-500/30 bg-amber-500/10 px-2.5 py-2 text-[11px] text-amber-100">
            <ShieldAlert
              className="mt-0.5 h-3.5 w-3.5 shrink-0 text-amber-300"
              aria-hidden="true"
            />
            <span>
              Spotify Web, Apple Music, Deezer e TIDAL usam proteção DRM (Widevine). No
              Chrome e Edge para computador, você pode experimentar o{' '}
              <strong>Modo Compatibilidade (Beta)</strong> ao abrir a extensão nesses
              sites (sem quebra de DRM), ou usar a aba <strong>Arquivo local</strong>.
            </span>
          </div>
        </div>
      )}
    </section>
  );
}
