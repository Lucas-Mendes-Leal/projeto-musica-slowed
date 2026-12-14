import { Heart, Library, ListMusic } from 'lucide-react';
import { useMemo } from 'react';
import type { PersonalPlaylistTrack } from '../../android/androidBridge';
import { resolveTrackCoverUrl } from './PlaylistDownloadBox';

export interface PlaylistCoverProps {
  readonly tracks: readonly PersonalPlaylistTrack[];
  readonly coverTrackId?: string;
  readonly tracksById: ReadonlyMap<string, PersonalPlaylistTrack>;
  readonly color: string;
  readonly isFavorites?: boolean;
  readonly isAll?: boolean;
}

export function PlaylistCover({
  tracks,
  coverTrackId,
  tracksById,
  color,
  isFavorites = false,
  isAll = false,
}: PlaylistCoverProps) {
  const explicitUrl = coverTrackId
    ? (() => {
        const chosen = tracksById.get(coverTrackId);
        return chosen ? resolveTrackCoverUrl(chosen) : '';
      })()
    : '';

  const collageUrls = useMemo(() => {
    if (explicitUrl) return [explicitUrl];
    const urls: string[] = [];
    for (const track of tracks) {
      const url = resolveTrackCoverUrl(track);
      if (url && !urls.includes(url)) {
        urls.push(url);
        if (urls.length >= 4) break;
      }
    }
    return urls;
  }, [explicitUrl, tracks]);

  if (collageUrls.length === 1) {
    return (
      <img
        src={collageUrls[0]}
        alt=""
        loading="lazy"
        className="h-14 w-14 shrink-0 rounded-xl border border-studio-border object-cover bg-studio-bg"
      />
    );
  }

  if (collageUrls.length > 1) {
    return (
      <div className="grid h-14 w-14 shrink-0 grid-cols-2 grid-rows-2 overflow-hidden rounded-xl border border-studio-border bg-studio-bg">
        {[0, 1, 2, 3].map((slot) => {
          const url = collageUrls[slot];
          return url ? (
            <img key={slot} src={url} alt="" loading="lazy" className="h-full w-full object-cover" />
          ) : (
            <div key={slot} style={{ backgroundColor: `${color}24` }} />
          );
        })}
      </div>
    );
  }

  return (
    <div
      className="flex h-14 w-14 shrink-0 items-center justify-center rounded-xl border"
      style={{
        backgroundColor: `${color}22`,
        borderColor: `${color}66`,
        color,
      }}
    >
      {isFavorites ? (
        <Heart className="h-6 w-6" aria-hidden="true" />
      ) : isAll ? (
        <Library className="h-6 w-6" aria-hidden="true" />
      ) : (
        <ListMusic className="h-6 w-6" aria-hidden="true" />
      )}
    </div>
  );
}
