import { describe, expect, it, vi } from 'vitest';
import {
  YouTubeSessionObserver,
  buildVideoKey,
  cleanTrackTitle,
  detectSupportedPlatform,
  extractYouTubeVideoId,
  findPrimaryMediaElement,
  findPrimaryVideoElement,
  isYouTubeAdPlaying,
} from '../../src/content/youtubeObserver.js';

describe('youtubeObserver helpers', () => {
  it('detecta plataforma suportada (YouTube, SoundCloud, Bandcamp) e rejeita DRM/outros sites', () => {
    expect(detectSupportedPlatform('https://www.youtube.com/watch?v=abc')).toBe(
      'youtube',
    );
    expect(detectSupportedPlatform('https://youtube.com/shorts/xyz')).toBe('youtube');
    expect(detectSupportedPlatform('https://m.youtube.com/watch?v=mob1')).toBe(
      'youtube-mobile',
    );
    expect(detectSupportedPlatform('https://music.youtube.com/watch?v=123')).toBe(
      'youtube-music',
    );
    expect(detectSupportedPlatform('https://soundcloud.com/artista/faixa')).toBe(
      'soundcloud',
    );
    expect(detectSupportedPlatform('https://artista.bandcamp.com/track/demo')).toBe(
      'bandcamp',
    );
    expect(detectSupportedPlatform('https://open.spotify.com/track/123')).toBeNull();
    expect(detectSupportedPlatform('https://www.google.com/')).toBeNull();
    expect(detectSupportedPlatform('invalido')).toBeNull();
  });

  it('extrai videoId de watch, shorts, live e m.youtube.com', () => {
    expect(extractYouTubeVideoId('https://www.youtube.com/watch?v=dQw4w9WgXcQ')).toBe(
      'dQw4w9WgXcQ',
    );
    expect(extractYouTubeVideoId('https://m.youtube.com/watch?v=mobWatch1')).toBe(
      'mobWatch1',
    );
    expect(extractYouTubeVideoId('https://m.youtube.com/shorts/mobShort2')).toBe(
      'mobShort2',
    );
    expect(extractYouTubeVideoId('https://m.youtube.com/live/mobLive3')).toBe(
      'mobLive3',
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

    const fakeDocWithOverlayAd = {
      querySelector: vi.fn((selector: string) =>
        selector.includes('ytp-ad-player-overlay') ? {} : null,
      ),
    } as unknown as Document;
    expect(isYouTubeAdPlaying(fakeDocWithOverlayAd)).toBe(true);

    const fakeDocClean = {
      querySelector: vi.fn(() => null),
    } as unknown as Document;
    expect(isYouTubeAdPlaying(fakeDocClean)).toBe(false);
  });
});

describe('YouTubeSessionObserver', () => {
  it('reavalia estado em eventos fullscreenchange e remove listener ao parar', async () => {
    const docListeners = new Map<string, Set<() => void>>();
    const firstVideo = { tagName: 'VIDEO', id: 'v1' } as unknown as HTMLVideoElement;
    const fullscreenVideo = { tagName: 'VIDEO', id: 'v2' } as unknown as HTMLVideoElement;
    let activeVideo = firstVideo;

    const fakeWin = {
      location: { href: 'https://www.youtube.com/watch?v=fs123' },
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    } as unknown as Window;

    const fakeDoc = {
      title: 'Faixa Tela Cheia - YouTube',
      documentElement: null,
      addEventListener: vi.fn((type: string, cb: () => void) => {
        let set = docListeners.get(type);
        if (!set) {
          set = new Set();
          docListeners.set(type, set);
        }
        set.add(cb);
      }),
      removeEventListener: vi.fn((type: string, cb: () => void) => {
        docListeners.get(type)?.delete(cb);
      }),
      querySelector: vi.fn((selector: string) =>
        selector.includes('#movie_player') ? activeVideo : null,
      ),
    } as unknown as Document;

    const videos: Array<HTMLMediaElement | null> = [];
    const observer = new YouTubeSessionObserver({
      doc: fakeDoc,
      win: fakeWin,
      onStateChange(snapshot) {
        videos.push(snapshot.videoElement);
      },
    });

    observer.start();
    expect(videos).toEqual([firstVideo]);
    expect(docListeners.get('fullscreenchange')?.size).toBe(1);

    activeVideo = fullscreenVideo;
    for (const cb of docListeners.get('fullscreenchange') ?? []) {
      cb();
    }
    await Promise.resolve();
    expect(videos).toEqual([firstVideo, fullscreenVideo]);

    observer.stop();
    expect(docListeners.get('fullscreenchange')?.size ?? 0).toBe(0);
  });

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
    expect(winListeners.get('state-navigateend')?.size ?? 0).toBe(0);
  });

  it('suporta seletores mobile de m.youtube.com, state-navigateend e anuncio .ad-showing video', async () => {
    const winListeners = new Map<string, Set<() => void>>();
    let currentHref = 'https://m.youtube.com/watch?v=mobA';
    let adActive = false;
    const mobileVideo = { tagName: 'VIDEO', id: 'mobile-v' } as unknown as HTMLVideoElement;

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
      title: ' - YouTube',
      documentElement: null,
      querySelector: vi.fn((selector: string) => {
        if (selector.includes('.ad-showing video')) {
          return adActive ? {} : null;
        }
        if (selector.includes('ytm-player video.html5-main-video')) {
          return mobileVideo;
        }
        if (selector.includes('.slim-video-information-title')) {
          return { textContent: 'Musica no Celular' };
        }
        return null;
      }),
    } as unknown as Document;

    const snapshots: Array<{
      platform: string | null;
      videoKey: string | null;
      trackTitle: string | null;
      adPlaying: boolean;
      hasVideo: boolean;
    }> = [];

    const observer = new YouTubeSessionObserver({
      doc: fakeDoc,
      win: fakeWin,
      onStateChange(snapshot) {
        snapshots.push({
          platform: snapshot.platform,
          videoKey: snapshot.videoKey,
          trackTitle: snapshot.trackTitle,
          adPlaying: snapshot.adPlaying,
          hasVideo: snapshot.videoElement === mobileVideo,
        });
      },
    });

    observer.start();
    expect(snapshots[0]).toEqual({
      platform: 'youtube-mobile',
      videoKey: 'youtube:mobA',
      trackTitle: 'Musica no Celular',
      adPlaying: false,
      hasVideo: true,
    });
    expect(winListeners.get('state-navigateend')?.size).toBe(1);

    currentHref = 'https://m.youtube.com/watch?v=mobB';
    adActive = true;
    for (const cb of winListeners.get('state-navigateend') ?? []) {
      cb();
    }
    await Promise.resolve();

    expect(snapshots[1]).toEqual({
      platform: 'youtube-mobile',
      videoKey: 'youtube:mobB',
      trackTitle: 'Musica no Celular',
      adPlaying: true,
      hasVideo: true,
    });

    observer.stop();
    expect(winListeners.get('state-navigateend')?.size ?? 0).toBe(0);
  });

  it('acha o player fora da pagina e, pausado, ignora um <video> vazio', () => {
    const media = (over: object) =>
      ({ paused: true, ended: false, src: '', readyState: 0, ...over }) as HTMLMediaElement;
    const docWith = (list: HTMLMediaElement[]) =>
      ({
        querySelectorAll: () => list,
        querySelector: () => null,
      }) as unknown as Document;

    const detached = media({ paused: false, readyState: 4 });
    expect(findPrimaryMediaElement(docWith([]), 'soundcloud', detached)).toBe(detached);

    const emptyVideo = media({ src: 'https://artista.bandcamp.com/album/x' });
    const loadedAudio = media({ src: 'https://cdn.exemplo.org/a.mp3', readyState: 4 });
    expect(findPrimaryMediaElement(docWith([emptyVideo, loadedAudio]), 'bandcamp')).toBe(
      loadedAudio,
    );
  });

  it('detecta <audio> em SoundCloud, Bandcamp e player HTML5 generico via evento play', async () => {
    const audioPaused = {
      tagName: 'AUDIO',
      paused: true,
      ended: false,
      src: 'https://cdn.exemplo.org/a.mp3',
      readyState: 2,
    } as unknown as HTMLAudioElement;
    const audioPlaying = {
      tagName: 'AUDIO',
      paused: false,
      ended: false,
      src: 'https://cdn.exemplo.org/b.mp3',
      readyState: 4,
    } as unknown as HTMLAudioElement;

    const fakeBandcampDoc = {
      title: 'Album X | Bandcamp',
      querySelectorAll: vi.fn(() => [audioPaused, audioPlaying]),
      querySelector: vi.fn((selector: string) =>
        selector.includes('.trackTitle') ? { textContent: 'Faixa Indie' } : null,
      ),
    } as unknown as Document;

    expect(findPrimaryMediaElement(fakeBandcampDoc, 'bandcamp')).toBe(audioPlaying);

    const docListeners = new Map<string, Set<() => void>>();
    let currentHref = 'https://soundcloud.com/artista/som-lofi';
    let hasAudioOnPage = true;

    const fakeWin = {
      get location() {
        return { href: currentHref };
      },
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    } as unknown as Window;

    const fakeDoc = {
      title: 'Som Lo-Fi | SoundCloud',
      documentElement: null,
      addEventListener: vi.fn((type: string, cb: () => void) => {
        let set = docListeners.get(type);
        if (!set) {
          set = new Set();
          docListeners.set(type, set);
        }
        set.add(cb);
      }),
      removeEventListener: vi.fn((type: string, cb: () => void) => {
        docListeners.get(type)?.delete(cb);
      }),
      querySelectorAll: vi.fn(() => (hasAudioOnPage ? [audioPlaying] : [])),
      querySelector: vi.fn((selector: string) =>
        selector.includes('playbackSoundTitle') ? { textContent: 'Som Lo-Fi' } : null,
      ),
    } as unknown as Document;

    const events: Array<{
      platform: string | null;
      videoKey: string | null;
      trackTitle: string | null;
      adPlaying: boolean;
    }> = [];

    const observer = new YouTubeSessionObserver({
      doc: fakeDoc,
      win: fakeWin,
      onStateChange(snapshot) {
        events.push({
          platform: snapshot.platform,
          videoKey: snapshot.videoKey,
          trackTitle: snapshot.trackTitle,
          adPlaying: snapshot.adPlaying,
        });
      },
    });

    observer.start();
    expect(events[0]).toEqual({
      platform: 'soundcloud',
      videoKey: 'soundcloud:soundcloud.com/artista/som-lofi',
      trackTitle: 'Som Lo-Fi',
      adPlaying: false,
    });

    // Site generico com player HTML5 passa a ser detectado quando <audio> aparece/toca
    currentHref = 'https://radio.exemplo.org/live';
    (fakeDoc as { title: string }).title = 'Radio Web';
    hasAudioOnPage = false;
    observer.refresh();
    expect(events[1]?.platform).toBeNull();

    hasAudioOnPage = true;
    for (const cb of docListeners.get('play') ?? []) {
      cb();
    }
    await Promise.resolve();
    expect(events[2]).toEqual({
      platform: 'html5',
      videoKey: 'html5:radio.exemplo.org/live',
      trackTitle: 'Radio Web',
      adPlaying: false,
    });

    observer.stop();
  });
});
