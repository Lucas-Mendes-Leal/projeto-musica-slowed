import { ListMusic } from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import {
  getAndroidBridge,
  parsePersonalPlaylistJson,
  parsePlaylistsJson,
  type AndroidBridgeGlobalScope,
  type SlowCoreAndroidBridge,
} from '../../android/androidBridge';

export interface PlaylistsShortcutCardProps {
  readonly bridge?: SlowCoreAndroidBridge | null;
  readonly onOpenPlaylists: () => void;
}

/** Atalho compacto exibido no Arquivo Local quando o app tem a aba Playlists (Etapa 12.3). */
export function PlaylistsShortcutCard({
  bridge,
  onOpenPlaylists,
}: PlaylistsShortcutCardProps) {
  const androidBridge = bridge === undefined ? getAndroidBridge() : bridge;
  const [counts, setCounts] = useState<{ tracks: number; playlists: number }>(() => ({
    tracks: androidBridge?.getPersonalPlaylistJson
      ? parsePersonalPlaylistJson(androidBridge.getPersonalPlaylistJson()).length
      : 0,
    playlists: androidBridge?.getPlaylistsJson
      ? parsePlaylistsJson(androidBridge.getPlaylistsJson()).length
      : 0,
  }));

  const refreshCounts = useCallback(() => {
    if (!androidBridge) return;
    setCounts({
      tracks: androidBridge.getPersonalPlaylistJson
        ? parsePersonalPlaylistJson(androidBridge.getPersonalPlaylistJson()).length
        : 0,
      playlists: androidBridge.getPlaylistsJson
        ? parsePlaylistsJson(androidBridge.getPlaylistsJson()).length
        : 0,
    });
  }, [androidBridge]);

  useEffect(() => {
    if (!androidBridge?.getPlaylistsJson) {
      return undefined;
    }
    refreshCounts();
    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const prevHook = scope.__SLOWCORE_PLAYLIST_UPDATED__;
    const listener = () => {
      refreshCounts();
      prevHook?.();
    };
    scope.__SLOWCORE_PLAYLIST_UPDATED__ = listener;
    document.addEventListener('visibilitychange', refreshCounts);
    return () => {
      document.removeEventListener('visibilitychange', refreshCounts);
      if (scope.__SLOWCORE_PLAYLIST_UPDATED__ === listener) {
        if (prevHook) {
          scope.__SLOWCORE_PLAYLIST_UPDATED__ = prevHook;
        } else {
          delete scope.__SLOWCORE_PLAYLIST_UPDATED__;
        }
      }
    };
  }, [androidBridge, refreshCounts]);

  if (!androidBridge?.getPlaylistsJson) {
    return null;
  }

  const trackLabel = counts.tracks === 1 ? '1 música salva' : `${counts.tracks} músicas salvas`;
  const playlistLabel = counts.playlists === 1 ? '1 playlist' : `${counts.playlists} playlists`;

  return (
    <section
      aria-labelledby="playlists-shortcut-title"
      className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-studio-border bg-studio-card p-4"
    >
      <div className="flex min-w-0 flex-1 items-center gap-3">
        <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-violet-500/15 text-violet-300">
          <ListMusic className="h-5 w-5" aria-hidden="true" />
        </div>
        <div className="min-w-0">
          <h2
            id="playlists-shortcut-title"
            className="text-sm font-semibold text-gray-100"
          >
            Suas Playlists Offline
          </h2>
          <p className="text-xs text-gray-400">
            {trackLabel} · {playlistLabel} — baixe por link e organize na aba Playlists.
          </p>
        </div>
      </div>

      <button
        type="button"
        onClick={onOpenPlaylists}
        className="inline-flex min-h-[44px] shrink-0 items-center justify-center gap-2 rounded-xl bg-violet-600 px-4 text-sm font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
      >
        <ListMusic className="h-4 w-4" aria-hidden="true" />
        <span>Abrir Playlists</span>
      </button>
    </section>
  );
}
