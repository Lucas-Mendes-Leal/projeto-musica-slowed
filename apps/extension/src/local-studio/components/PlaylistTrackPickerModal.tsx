import { Check, Plus, Search, X } from 'lucide-react';
import { useMemo, useState } from 'react';
import type { PersonalPlaylistTrack } from '../../android/androidBridge';
import { TrackThumbnail, normalizePlaylistSearch } from './PlaylistDownloadBox';

export interface PlaylistTrackPickerModalProps {
  readonly playlistName: string;
  readonly allTracks: readonly PersonalPlaylistTrack[];
  readonly existingTrackIds: readonly string[];
  onConfirm(selectedTrackIds: readonly string[]): void;
  onClose(): void;
}

/** Painel para marcar e adicionar várias músicas do aparelho de uma vez em uma playlist (Etapa 12.4). */
export function PlaylistTrackPickerModal({
  playlistName,
  allTracks,
  existingTrackIds,
  onConfirm,
  onClose,
}: PlaylistTrackPickerModalProps) {
  const [query, setQuery] = useState('');
  const [selectedSet, setSelectedSet] = useState<ReadonlySet<string>>(() => new Set());

  const existingSet = useMemo(() => new Set(existingTrackIds), [existingTrackIds]);

  const availableTracks = useMemo(
    () => allTracks.filter((track) => !existingSet.has(track.id)),
    [allTracks, existingSet],
  );

  const normalizedQuery = normalizePlaylistSearch(query);
  const filteredAvailable = useMemo(() => {
    if (!normalizedQuery) return availableTracks;
    return availableTracks.filter((track) =>
      normalizePlaylistSearch(`${track.title} ${track.author}`).includes(normalizedQuery),
    );
  }, [availableTracks, normalizedQuery]);

  const selectedIdsInOrder = useMemo(
    () => availableTracks.filter((track) => selectedSet.has(track.id)).map((track) => track.id),
    [availableTracks, selectedSet],
  );

  function toggleTrack(trackId: string) {
    setSelectedSet((prev) => {
      const next = new Set(prev);
      if (next.has(trackId)) {
        next.delete(trackId);
      } else {
        next.add(trackId);
      }
      return next;
    });
  }

  function handleSelectVisible() {
    setSelectedSet((prev) => {
      const next = new Set(prev);
      for (const track of filteredAvailable) {
        next.add(track.id);
      }
      return next;
    });
  }

  function handleClearSelection() {
    setSelectedSet(new Set());
  }

  return (
    <section
      aria-label={`Adicionar músicas em ${playlistName}`}
      className="space-y-3 rounded-2xl border border-violet-500/50 bg-studio-bg/90 p-3.5 sm:p-4"
    >
      <div className="flex items-center justify-between gap-2">
        <div>
          <h3 className="text-sm font-semibold text-gray-100">
            Adicionar músicas em {playlistName}
          </h3>
          <p className="text-xs text-gray-400">
            Marque quantas músicas quiser para incluir nesta playlist.
          </p>
        </div>
        <button
          type="button"
          onClick={onClose}
          aria-label="Fechar seleção de músicas"
          className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-studio-border bg-studio-card text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </button>
      </div>

      {availableTracks.length === 0 ? (
        <p className="rounded-xl border border-dashed border-studio-border py-5 text-center text-xs text-gray-400">
          Todas as músicas do aparelho já estão nesta playlist.
        </p>
      ) : (
        <>
          <div className="relative">
            <Search
              className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-gray-400"
              aria-hidden="true"
            />
            <input
              type="search"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              aria-label="Buscar músicas para adicionar"
              placeholder="Buscar por nome ou canal..."
              className="min-h-[44px] w-full rounded-xl border border-studio-border bg-studio-card pl-9 pr-3 text-xs text-gray-100 placeholder:text-gray-500 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
            />
          </div>

          {filteredAvailable.length > 0 && (
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
              <span className="text-gray-400">
                {selectedIdsInOrder.length}{' '}
                {selectedIdsInOrder.length === 1 ? 'marcada' : 'marcadas'}
              </span>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={handleSelectVisible}
                  className="min-h-[36px] rounded-lg border border-studio-border bg-studio-card px-2.5 text-[11px] font-medium text-gray-200 hover:border-violet-500/60"
                >
                  Selecionar visíveis
                </button>
                {selectedIdsInOrder.length > 0 && (
                  <button
                    type="button"
                    onClick={handleClearSelection}
                    className="min-h-[36px] rounded-lg border border-studio-border bg-studio-card px-2.5 text-[11px] font-medium text-gray-300 hover:text-white"
                  >
                    Limpar seleção
                  </button>
                )}
              </div>
            </div>
          )}

          {filteredAvailable.length === 0 ? (
            <p className="py-4 text-center text-xs text-gray-400">
              Nenhuma música disponível encontrada para "{query.trim()}".
            </p>
          ) : (
            <ul className="max-h-64 space-y-1.5 overflow-y-auto pr-0.5" aria-label="Músicas disponíveis">
              {filteredAvailable.map((track) => {
                const checked = selectedSet.has(track.id);
                return (
                  <li key={track.id}>
                    <label
                      className={`flex min-h-[48px] cursor-pointer items-center gap-2.5 rounded-xl border px-2.5 py-1.5 transition ${
                        checked
                          ? 'border-violet-400 bg-violet-500/15'
                          : 'border-studio-border/60 bg-studio-card/70 hover:border-violet-500/40'
                      }`}
                    >
                      <input
                        type="checkbox"
                        checked={checked}
                        onChange={() => toggleTrack(track.id)}
                        className="sr-only"
                      />
                      <span
                        aria-hidden="true"
                        className={`flex h-5 w-5 shrink-0 items-center justify-center rounded-md border ${
                          checked
                            ? 'border-violet-400 bg-violet-600 text-white'
                            : 'border-gray-500 bg-studio-bg text-transparent'
                        }`}
                      >
                        <Check className="h-3.5 w-3.5" />
                      </span>
                      <TrackThumbnail track={track} sizeClassName="h-9 w-9" />
                      <div className="min-w-0 flex-1">
                        <p className="truncate text-xs font-semibold text-gray-100">
                          {track.title}
                        </p>
                        <p className="truncate text-[11px] text-gray-400">
                          {track.author || (track.videoId ? 'YouTube' : 'Arquivo do celular')}
                        </p>
                      </div>
                    </label>
                  </li>
                );
              })}
            </ul>
          )}
        </>
      )}

      <div className="flex flex-wrap items-center justify-end gap-2 pt-1">
        <button
          type="button"
          onClick={onClose}
          className="min-h-[44px] rounded-xl border border-studio-border px-4 text-xs font-medium text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
        >
          Cancelar
        </button>
        <button
          type="button"
          disabled={selectedIdsInOrder.length === 0}
          onClick={() => onConfirm(selectedIdsInOrder)}
          className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-violet-600 px-4 text-xs font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-40"
        >
          <Plus className="h-4 w-4" aria-hidden="true" />
          <span>Adicionar ({selectedIdsInOrder.length})</span>
        </button>
      </div>
    </section>
  );
}
