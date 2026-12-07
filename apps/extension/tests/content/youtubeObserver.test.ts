import { describe, expect, it, vi } from 'vitest';
import {
  YouTubeSessionObserver,
  buildVideoKey,
  cleanTrackTitle,
  detectSupportedPlatform,
  extractYouTubeVideoId,
  findPrimaryVideoElement,
  isYouTubeAdPlaying,
} from '../../src/content/youtubeObserver.js';

describe('youtubeObserver helpers', () => {
  it('detecta plataforma suportada e rejeita outros sites', () => {
    expect(detectSupportedPlatform('https://www.youtube.com/watch?v=abc')).toBe(
      'youtube',
    );
    expect(detectSupportedPlatform('https://youtube.com/shorts/xyz')).toBe('youtube');
    expect(detectSupportedPlatform('https://music.youtube.com/watch?v=123')).toBe(
      'youtube-music',
    );
    expect(detectSupportedPlatform('https://open.spotify.com/track/123')).toBeNull();
    expect(detectSupportedPlatform('https://www.google.com/')).toBeNull();
    expect(detectSupportedPlatform('invalido')).toBeNull();
  });

  it('extrai videoId de watch, shorts, live e fallback do YouTube Music', () => {
    expect(extractYouTubeVideoId('https://www.youtube.com/watch?v=dQw4w9WgXcQ')).toBe(
      'dQw4w9WgXcQ',
    );
    expect(extractYouTubeVideoId('https://www.youtube.com/shorts/shortId99')).toBe(
      'shortId99',
    );
    expect(extractYouTubeVideoId('https://www.youtube.com/live/liveId77?feature=share')).toBe(
      'liveId77',
    );
    expect(
      extractYouTubeVideoId(
        'https://music.youtube.com/playlist?list=PL123',
        '/watch?v=ytmTrack55&list=PL123',
      ),
    ).toBe('ytmTrack55');
    expect(extractYouTubeVideoId('https://www.youtube.com/')).toBeNull();

    expect(buildVideoKey('dQw4w9WgXcQ')).toBe('youtube:dQw4w9WgXcQ');
    expect(buildVideoKey(null)).toBeNull();
  });

  it('limpa sufixo do titulo e detecta anuncios e elemento de video no DOM', () => {
    expect(cleanTrackTitle('Lo-Fi Beats - YouTube')).toBe('Lo-Fi Beats');
    expect(cleanTrackTitle('Midnight City - YouTube Music')).toBe('Midnight City');
    expect(cleanTrackTitle(' - YouTube ')).toBeNull();

    const fakeVideo = { tagName: 'VIDEO' } as unknown as HTMLVideoElement;
    const fakeDocWithAd = {
      title: 'Musica - YouTube',
      querySelector: vi.fn((selector: string) => {
        if (selector.includes('ad-showing')) {
          return {};
        }
        if (selector.includes('html5-main-video')) {
          return fakeVideo;
        }
        return null;
      }),
    } as unknown as Document;

    expect(isYouTubeAdPlaying(fakeDocWithAd)).toBe(true);
    expect(findPrimaryVideoElement(fakeDocWithAd)).toBe(fakeVideo);

    const fakeDocClean = {
      querySelector: vi.fn(() => null),
    } as unknown as Document;
    expect(isYouTubeAdPlaying(fakeDocClean)).toBe(false);
  });
});

describe('YouTubeSessionObserver', () => {
  it('emite snapshots apenas quando ha mudanca e atualiza em navegacao SPA', () => {
    const winListeners = new Map<string, Set<() => void>>();
    let currentHref = 'https://www.youtube.com/watch?v=videoA';
    let adActive = false;
    const videoEl = { tagName: 'VIDEO' } as unknown as HTMLVideoElement;

    const fakeWin = {
      get location() {
        return { href: currentHref };
      },
      addEventListener: vi.fn((type: string, cb: () => void) => {
        let set = winListeners.get(type);
        if (!set) {
          set = new Set();
          winListeners.set(type, set);
        }
        set.add(cb);
      }),
      removeEventListener: vi.fn((type: string, cb: () => void) => {
        winListeners.get(type)?.delete(cb);
      }),
    } as unknown as Window;

    const fakeDoc = {
      title: 'Faixa A - YouTube',
      documentElement: null,
      querySelector: vi.fn((selector: string) => {
        if (selector.includes('ad-showing')) {
          return adActive ? {} : null;
        }
        if (selector.includes('#movie_player')) {
          return videoEl;
        }
        return null;
      }),
    } as unknown as Document;

    const changes: Array<{ videoKey: string | null; adPlaying: boolean; trackTitle: string | null }> = [];

    const observer = new YouTubeSessionObserver({
      doc: fakeDoc,
      win: fakeWin,
      onStateChange(snapshot) {
        changes.push({
          videoKey: snapshot.videoKey,
          adPlaying: snapshot.adPlaying,
          trackTitle: snapshot.trackTitle,
        });
      },
    });

    observer.start();
    expect(changes).toHaveLength(1);
    expect(changes[0]).toEqual({
      videoKey: 'youtube:videoA',
      adPlaying: false,
      trackTitle: 'Faixa A',
    });

    // Refresh sem alteracoes nao duplica evento
    observer.refresh();
    expect(changes).toHaveLength(1);

    // Simula troca de musica SPA + anuncio
    currentHref = 'https://www.youtube.com/watch?v=videoB';
    (fakeDoc as { title: string }).title = 'Faixa B - YouTube';
    adActive = true;
    observer.refresh();

    expect(changes).toHaveLength(2);
    expect(changes[1]).toEqual({
      videoKey: 'youtube:videoB',
      adPlaying: true,
      trackTitle: 'Faixa B',
    });

    observer.stop();
    expect(winListeners.get('yt-navigate-finish')?.size ?? 0).toBe(0);
  });
});
