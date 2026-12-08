import { describe, expect, it } from 'vitest';
import {
  BANDCAMP_ORIGINS,
  SOUNDCLOUD_ORIGINS,
  canUseTabCaptureOnUrl,
  detectBuiltInPlatform,
  detectDrmRestrictedSite,
  detectSupportedPlatform,
  filterOptionalGrantedOrigins,
  formatPlatformDisplayName,
  formatTabCaptureServiceLabel,
  getSitePermissionRequest,
} from '../../src/shared/siteSupport.js';

describe('siteSupport helpers', () => {
  it('identifica YouTube embutido, SoundCloud e Bandcamp, rejeitando DRM e URLs invalidas', () => {
    expect(detectBuiltInPlatform('https://www.youtube.com/watch?v=1')).toBe('youtube');
    expect(detectBuiltInPlatform('https://m.youtube.com/watch?v=2')).toBe('youtube-mobile');
    expect(detectBuiltInPlatform('https://music.youtube.com/watch?v=3')).toBe('youtube-music');
    expect(detectBuiltInPlatform('https://soundcloud.com/artista/som')).toBeNull();

    expect(detectSupportedPlatform('https://soundcloud.com/artista/som')).toBe('soundcloud');
    expect(detectSupportedPlatform('https://m.soundcloud.com/artista/som')).toBe('soundcloud');
    expect(detectSupportedPlatform('https://bandcamp.com/')).toBe('bandcamp');
    expect(detectSupportedPlatform('https://artista.bandcamp.com/track/demo')).toBe(
      'bandcamp',
    );
    expect(detectSupportedPlatform('https://www.google.com/')).toBeNull();
    expect(detectSupportedPlatform('https://open.spotify.com/track/abc')).toBeNull();
    expect(detectSupportedPlatform('chrome://extensions')).toBeNull();
  });

  it('detecta plataformas protegidas por DRM (Spotify, Apple Music, TIDAL, Deezer, Amazon)', () => {
    expect(detectDrmRestrictedSite('https://open.spotify.com/track/123')?.serviceName).toBe(
      'Spotify Web',
    );
    expect(detectDrmRestrictedSite('https://music.apple.com/br/album/123')?.serviceName).toBe(
      'Apple Music',
    );
    expect(detectDrmRestrictedSite('https://listen.tidal.com/track/123')?.serviceName).toBe(
      'TIDAL',
    );
    expect(detectDrmRestrictedSite('https://www.deezer.com/br/track/123')?.serviceName).toBe(
      'Deezer',
    );
    expect(
      detectDrmRestrictedSite('https://music.amazon.com.br/albums/123')?.serviceName,
    ).toBe('Amazon Music');
    expect(detectDrmRestrictedSite('https://soundcloud.com/artista/faixa')).toBeNull();
  });

  it('gera pedidos de permissao opcionais apenas fora do YouTube e fora de DRM', () => {
    expect(getSitePermissionRequest('https://www.youtube.com/watch?v=1')).toBeNull();
    expect(getSitePermissionRequest('https://open.spotify.com/album/1')).toBeNull();
    expect(getSitePermissionRequest('chrome://extensions')).toBeNull();

    expect(getSitePermissionRequest('https://soundcloud.com/a/b')).toEqual({
      label: 'SoundCloud',
      origins: SOUNDCLOUD_ORIGINS,
      platformHint: 'soundcloud',
    });

    expect(getSitePermissionRequest('https://meu-artista.bandcamp.com/album/x')).toEqual({
      label: 'Bandcamp',
      origins: BANDCAMP_ORIGINS,
      platformHint: 'bandcamp',
    });

    expect(getSitePermissionRequest('https://radio.exemplo.org/ao-vivo')).toEqual({
      label: 'radio.exemplo.org',
      origins: ['https://radio.exemplo.org/*'],
      platformHint: 'html5',
    });
  });

  it('filtra origens extras concedidas e formata nomes das plataformas', () => {
    expect(
      filterOptionalGrantedOrigins([
        'https://www.youtube.com/*',
        'https://music.youtube.com/*',
        'https://soundcloud.com/*',
        'https://soundcloud.com/*',
        'https://bandcamp.com/*',
      ]),
    ).toEqual(['https://soundcloud.com/*', 'https://bandcamp.com/*']);

    expect(formatPlatformDisplayName('soundcloud')).toBe('SoundCloud');
    expect(formatPlatformDisplayName('bandcamp')).toBe('Bandcamp');
    expect(formatPlatformDisplayName('html5')).toBe('Player HTML5');
    expect(formatPlatformDisplayName('tab-capture')).toBe('Modo Compatibilidade');
    expect(formatPlatformDisplayName(null)).toBe('Site não suportado');

    expect(canUseTabCaptureOnUrl('https://open.spotify.com/track/1')).toBe(true);
    expect(canUseTabCaptureOnUrl('https://chromewebstore.google.com/detail/xyz')).toBe(
      false,
    );
    expect(canUseTabCaptureOnUrl('chrome://extensions')).toBe(false);
    expect(canUseTabCaptureOnUrl(undefined)).toBe(false);

    expect(formatTabCaptureServiceLabel('https://open.spotify.com/track/1')).toBe(
      'Spotify Web',
    );
    expect(formatTabCaptureServiceLabel('https://www.radio.org/live')).toBe('radio.org');
  });
});
