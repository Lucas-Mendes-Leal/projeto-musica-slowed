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
  readonly size?: 'sm' | 'lg';
}

export function PlaylistCover({
  tracks,
  coverTrackId,
  tracksById,
  color,
  isFavorites = false,
  isAll = false,
  size = 'sm',
}: PlaylistCoverProps) {
  const sizeClass =
    size === 'lg' ? 'aspect-square w-full rounded-xl' : 'h-14 w-14 shrink-0 rounded-xl';
  const iconSizeClass = size === 'lg' ? 'h-10 w-10' : 'h-6 w-6';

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
        className={`${sizeClass} border border-studio-border bg-studio-bg object-cover`}
      />
    );
  }

  if (collageUrls.length > 1) {
    return (
      <div
        className={`grid ${sizeClass} grid-cols-2 grid-rows-2 overflow-hidden border border-studio-border bg-studio-bg`}
      >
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

  const fallbackStyle = isAll
    ? {
        background: 'linear-gradient(135deg, #4C1D95 0%, #8B5CF6 60%, #06B6D4 100%)',
        borderColor: 'rgba(139, 92, 246, 0.55)',
      }
    : isFavorites
      ? {
          background: 'linear-gradient(135deg, #831843 0%, #EC4899 100%)',
          borderColor: 'rgba(236, 72, 153, 0.55)',
        }
      : {
          background: `linear-gradient(135deg, ${color}D9 0%, ${color}40 100%)`,
          borderColor: `${color}88`,
        };

  return (
    <div
      className={`flex ${sizeClass} items-center justify-center border text-white`}
      style={fallbackStyle}
    >
      {isFavorites ? (
        <Heart className={iconSizeClass} aria-hidden="true" />
      ) : isAll ? (
        <Library className={iconSizeClass} aria-hidden="true" />
      ) : (
        <ListMusic className={iconSizeClass} aria-hidden="true" />
      )}
    </div>
  );
}
