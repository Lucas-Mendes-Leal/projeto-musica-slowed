import type { CustomPreset } from '@slowcore/audio-presets';
import { Trash2, X } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import {
  DEFAULT_PLAYLIST_COLOR,
  PLAYLIST_MAX_NAME_LENGTH,
  PLAYLIST_PALETTE_COLORS,
  type PersonalPlaylistTrack,
  type PlaylistEffectConfig,
  type SavePlaylistPayload,
  type UserPlaylistCollection,
} from '../../android/androidBridge';
import { TrackThumbnail } from './PlaylistDownloadBox';
import { PlaylistEffectPicker } from './PlaylistEffectPicker';

export interface PlaylistFormModalProps {
  readonly editing: UserPlaylistCollection | null;
  readonly tracksWithCover: readonly PersonalPlaylistTrack[];
  readonly customPresets: readonly CustomPreset[];
  onSave(payload: SavePlaylistPayload): boolean;
  onDelete(playlist: UserPlaylistCollection): void;
  onClose(): void;
}

export function PlaylistFormModal({
  editing,
  tracksWithCover,
  customPresets,
  onSave,
  onDelete,
  onClose,
}: PlaylistFormModalProps) {
  const [draftName, setDraftName] = useState(editing?.name ?? '');
  const [draftColor, setDraftColor] = useState(editing?.color ?? DEFAULT_PLAYLIST_COLOR);
  const [draftCoverTrackId, setDraftCoverTrackId] = useState(editing?.coverTrackId ?? '');
  const [draftEffect, setDraftEffect] = useState<PlaylistEffectConfig | null>(
    editing?.effect ?? null,
  );
  const [draftError, setDraftError] = useState<string | null>(null);
  const [confirmDeletePlaylist, setConfirmDeletePlaylist] = useState(false);

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const cleanName = draftName.trim().replace(/\s+/g, ' ').slice(0, PLAYLIST_MAX_NAME_LENGTH);
    if (!cleanName) {
      setDraftError('Digite um nome para a playlist.');
      return;
    }
    const saved = onSave({
      id: editing?.id ?? null,
      name: cleanName,
      color: draftColor,
      coverTrackId: draftCoverTrackId,
      effect: draftEffect,
    });
    if (!saved) {
      setDraftError('Não foi possível salvar a playlist agora.');
    }
  }

  return (
    <section
      aria-labelledby="playlist-editor-title"
      className="space-y-4 rounded-2xl border border-violet-500/50 bg-studio-card p-4 sm:p-5"
    >
      <div className="flex items-center justify-between gap-2">
        <h2 id="playlist-editor-title" className="text-sm font-semibold text-gray-100 sm:text-base">
          {editing ? `Editar ${editing.name}` : 'Nova playlist'}
        </h2>
        <button
          type="button"
          onClick={onClose}
          aria-label="Fechar edição da playlist"
          className="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </button>
      </div>

      <form onSubmit={handleSubmit} className="space-y-4">
        <div>
          <label htmlFor="playlist-name-input" className="mb-1.5 block text-xs font-medium text-gray-300">
            Nome da playlist
          </label>
          <input
            id="playlist-name-input"
            type="text"
            maxLength={PLAYLIST_MAX_NAME_LENGTH}
            value={draftName}
            onChange={(e) => {
              setDraftName(e.target.value);
              if (draftError) setDraftError(null);
            }}
            placeholder="Ex.: Treino, Madrugada, Favoritas..."
            className="min-h-[44px] w-full rounded-xl border border-studio-border bg-studio-bg px-3 text-sm text-gray-100 placeholder:text-gray-500 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
          />
        </div>

        <div>
          <p className="mb-1.5 text-xs font-medium text-gray-300">Cor do cartão</p>
          <div className="flex flex-wrap gap-2" role="group" aria-label="Cor da playlist">
            {PLAYLIST_PALETTE_COLORS.map((hex) => {
              const selected = draftColor.toUpperCase() === hex.toUpperCase();
              return (
                <button
                  key={hex}
                  type="button"
                  aria-label={`Cor ${hex}`}
                  aria-pressed={selected}
                  onClick={() => setDraftColor(hex)}
                  className={`h-11 w-11 rounded-xl border-2 transition focus:outline-none focus-visible:ring-2 focus-visible:ring-white ${
                    selected ? 'scale-105 border-white' : 'border-transparent opacity-80 hover:opacity-100'
                  }`}
                  style={{ backgroundColor: hex }}
                />
              );
            })}
          </div>
        </div>

        <div>
          <p className="mb-1.5 text-xs font-medium text-gray-300">Capa</p>
          <div className="flex flex-wrap gap-2" role="group" aria-label="Capa da playlist">
            <button
              type="button"
              aria-pressed={draftCoverTrackId === ''}
              onClick={() => setDraftCoverTrackId('')}
              className={`min-h-[44px] rounded-xl border px-3 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                draftCoverTrackId === ''
                  ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                  : 'border-studio-border bg-studio-bg text-gray-300 hover:border-violet-500/50'
              }`}
            >
              Automática (músicas)
            </button>

            {tracksWithCover.map((track) => {
              const selected = draftCoverTrackId === track.id;
              return (
                <button
                  key={track.id}
                  type="button"
                  aria-label={`Usar capa de ${track.title}`}
                  aria-pressed={selected}
                  onClick={() => setDraftCoverTrackId(track.id)}
                  className={`inline-flex min-h-[44px] items-center gap-2 rounded-xl border px-2 py-1 text-xs transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                    selected
                      ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                      : 'border-studio-border bg-studio-bg text-gray-300 hover:border-violet-500/50'
                  }`}
                >
                  <TrackThumbnail track={track} sizeClassName="h-8 w-8" />
                  <span className="max-w-[120px] truncate">{track.title}</span>
                </button>
              );
            })}
          </div>
        </div>

        <PlaylistEffectPicker
          value={draftEffect}
          customPresets={customPresets}
          onChange={setDraftEffect}
        />

        {draftError && (
          <p role="alert" className="text-xs text-rose-300">
            {draftError}
          </p>
        )}

        <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
          {editing && !editing.isFavorites ? (
            confirmDeletePlaylist ? (
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-xs text-rose-200">
                  Apagar só a playlist? As músicas continuam no aparelho.
                </span>
                <button
                  type="button"
                  onClick={() => onDelete(editing)}
                  className="min-h-[44px] rounded-xl bg-rose-600 px-3 text-xs font-semibold text-white hover:bg-rose-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
                >
                  Confirmar exclusão
                </button>
                <button
                  type="button"
                  onClick={() => setConfirmDeletePlaylist(false)}
                  className="min-h-[44px] rounded-xl border border-studio-border px-3 text-xs text-gray-300 hover:text-white"
                >
                  Cancelar
                </button>
              </div>
            ) : (
              <button
                type="button"
                onClick={() => setConfirmDeletePlaylist(true)}
                className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl border border-rose-500/40 bg-rose-500/10 px-3 text-xs font-semibold text-rose-200 hover:bg-rose-500/20 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
              >
                <Trash2 className="h-4 w-4" aria-hidden="true" />
                <span>Excluir playlist</span>
              </button>
            )
          ) : (
            <span />
          )}

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={onClose}
              className="min-h-[44px] rounded-xl border border-studio-border px-4 text-xs font-medium text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              Cancelar
            </button>
            <button
              type="submit"
              className="min-h-[44px] rounded-xl bg-violet-600 px-4 text-xs font-semibold text-white hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
            >
              Salvar playlist
            </button>
          </div>
        </div>
      </form>
    </section>
  );
}
