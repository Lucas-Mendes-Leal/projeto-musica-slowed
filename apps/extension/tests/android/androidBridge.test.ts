import { describe, expect, it, vi } from 'vitest';
import {
  DEFAULT_PLAYLIST_COLOR,
  DEFAULT_YOUTUBE_ACCOUNT_STATUS,
  EMPTY_CHANNEL_RELEASES_SNAPSHOT,
  FAVORITES_PLAYLIST_COLOR,
  IDLE_YOUTUBE_DOWNLOAD_STATUS,
  arrayBufferToBase64,
  getAndroidBridge,
  parseChannelReleasesJson,
  parseBackupExportResponseJson,
  parseBackupPreviewJson,
  parseBackupRestoreResultJson,
  parseLocalScreen,
  parsePersonalPlaylistJson,
  parsePlaylistsJson,
  parseSavedRadiosJson,
  parseYouTubeAccountStatusJson,
  parseYoutubeDownloadStatusJson,
  youtubeDownloadBusyLabel,
  registerAndroidMediaControl,
  saveJsonWithFallback,
  saveWavWithFallback,
  unregisterAndroidMediaControl,
  type AndroidBridgeGlobalScope,
  type SlowCoreAndroidBridge,
} from '../../src/android/androidBridge.js';
import {
  createAndroidPlaybackSync,
  NEXT_TRACK_GRACE_MS,
} from '../../src/android/androidPlaybackControl.js';
import { createPlaybackDetailsReporter } from '../../src/android/playbackDetails.js';

describe('androidBridge', () => {
  it('converte ArrayBuffer vazio, curto e grande (>64 kB) para Base64 sem estourar pilha', () => {
    expect(arrayBufferToBase64(new ArrayBuffer(0))).toBe('');

    const small = new TextEncoder().encode('SlowCore').buffer;
    expect(arrayBufferToBase64(small)).toBe(btoa('SlowCore'));

    // 96 kB > limite padrao de argumentos de String.fromCharCode(...bytes)
    const largeBytes = new Uint8Array(96 * 1024);
    for (let i = 0; i < largeBytes.length; i += 1) {
      largeBytes[i] = i & 0xff;
    }
    const largeB64 = arrayBufferToBase64(largeBytes.buffer);
    const decoded = atob(largeB64);
    expect(decoded.length).toBe(largeBytes.length);
    expect(decoded.charCodeAt(0)).toBe(0);
    expect(decoded.charCodeAt(65535)).toBe(255);
  });

  it('usa SlowCoreAndroid quando disponivel e cai para navegador se ausente ou falhar', () => {
    expect(getAndroidBridge({})).toBeNull();

    const saveWavFile = vi.fn(() => true);
    const saveJsonFile = vi.fn(() => true);
    const bridge: SlowCoreAndroidBridge = { saveWavFile, saveJsonFile };
    expect(getAndroidBridge({ SlowCoreAndroid: bridge })).toBe(bridge);

    const browserWavFallback = vi.fn();
    const wavBytes = new Uint8Array([82, 73, 70, 70]).buffer;
    expect(saveWavWithFallback(wavBytes, 'faixa.wav', browserWavFallback, bridge)).toBe(
      'android',
    );
    expect(saveWavFile).toHaveBeenCalledWith(btoa('RIFF'), 'faixa.wav');
    expect(browserWavFallback).not.toHaveBeenCalled();

    // Bridge falhando ou ausente aciona fallback navegador
    const failingBridge: SlowCoreAndroidBridge = { saveWavFile: () => false };
    expect(
      saveWavWithFallback(wavBytes, 'faixa.wav', browserWavFallback, failingBridge),
    ).toBe('browser');
    expect(browserWavFallback).toHaveBeenCalledTimes(1);

    const browserJsonFallback = vi.fn();
    expect(
      saveJsonWithFallback('{"ok":true}', 'presets.json', browserJsonFallback, bridge),
    ).toBe('android');
    expect(saveJsonFile).toHaveBeenCalledWith('{"ok":true}', 'presets.json');
    expect(browserJsonFallback).not.toHaveBeenCalled();

    expect(
      saveJsonWithFallback('{"ok":true}', 'presets.json', browserJsonFallback, null),
    ).toBe('browser');
    expect(browserJsonFallback).toHaveBeenCalledTimes(1);
  });

  it('sincroniza estado de reproducao com SlowCoreAndroid e responde a comandos MediaSession', () => {
    const notifyPlaybackState = vi.fn();
    const switchTab = vi.fn();
    const scope: AndroidBridgeGlobalScope = {
      SlowCoreAndroid: { notifyPlaybackState, switchTab },
    };

    const customControl = {
      play: vi.fn(() => true),
      pause: vi.fn(() => true),
      toggle: vi.fn(() => true),
      stop: vi.fn(() => true),
    };
    registerAndroidMediaControl(customControl, scope);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__).toBe(customControl);
    unregisterAndroidMediaControl(customControl, scope);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__).toBeUndefined();

    const listeners = new Map<string, Set<() => void>>();
    const media = {
      paused: true,
      ended: false,
      currentTime: 25,
      play: vi.fn(() => {
        media.paused = false;
        for (const cb of listeners.get('play') ?? []) cb();
        return Promise.resolve();
      }),
      pause: vi.fn(() => {
        media.paused = true;
        for (const cb of listeners.get('pause') ?? []) cb();
      }),
      addEventListener: vi.fn((type: string, cb: () => void) => {
        let set = listeners.get(type);
        if (!set) {
          set = new Set();
          listeners.set(type, set);
        }
        set.add(cb);
      }),
      removeEventListener: vi.fn((type: string, cb: () => void) => {
        listeners.get(type)?.delete(cb);
      }),
    };

    const sync = createAndroidPlaybackSync(scope);
    sync.updateMedia(media as unknown as HTMLMediaElement, 'Som Lo-Fi', false);
    expect(notifyPlaybackState).not.toHaveBeenCalled();

    // MediaSession envia comando play -> play() dispara evento play -> notifica Android
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.play()).toBe(true);
    expect(notifyPlaybackState).toHaveBeenCalledWith(true, 'Som Lo-Fi');

    // Toggle pausa preservando o titulo para Retomar na tela bloqueada
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.toggle()).toBe(true);
    expect(notifyPlaybackState).toHaveBeenCalledWith(false, 'Som Lo-Fi');

    // Stop zera tempo e limpa notificacao
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.stop()).toBe(true);
    expect(media.currentTime).toBe(0);
    expect(notifyPlaybackState).toHaveBeenLastCalledWith(false, '');

    // Troca de aba via bridge aceita 'web'
    getAndroidBridge(scope)?.switchTab?.('web');
    expect(switchTab).toHaveBeenCalledWith('web');

    sync.dispose();
    expect(scope.__SLOWCORE_ANDROID_CONTROL__).toBeUndefined();
  });

  it('faz parse seguro do JSON da Minha Playlist e do status de download', () => {
    expect(parsePersonalPlaylistJson('')).toEqual([]);
    expect(parsePersonalPlaylistJson('invalido')).toEqual([]);
    expect(
      parsePersonalPlaylistJson(
        JSON.stringify([
          {
            id: 'yt-1',
            title: 'Teste',
            fileName: 'yt_1.m4a',
            audioUrl: 'https://appassets.androidplatform.net/playlist/yt_1.m4a',
            thumbnailUrl: 'https://appassets.androidplatform.net/playlist/thumb_1.jpg',
            durationSeconds: 120.4,
            audioBitrateKbps: 128.6,
          },
          { id: 'incompleta' },
        ]),
      ),
    ).toEqual([
      {
        id: 'yt-1',
        title: 'Teste',
        author: '',
        durationSeconds: 120,
        sourceUrl: '',
        videoId: '',
        fileName: 'yt_1.m4a',
        mimeType: 'audio/mp4',
        sizeBytes: 0,
        addedAtMs: 0,
        audioUrl: 'https://appassets.androidplatform.net/playlist/yt_1.m4a',
        thumbnailUrl: 'https://appassets.androidplatform.net/playlist/thumb_1.jpg',
        audioBitrateKbps: 129,
      },
    ]);

    expect(parseYoutubeDownloadStatusJson('invalido')).toEqual(
      IDLE_YOUTUBE_DOWNLOAD_STATUS,
    );
    expect(
      parseYoutubeDownloadStatusJson(
        JSON.stringify({
          stage: 'DOWNLOADING',
          progressPercent: 150,
          etaSeconds: 12,
          message: 'Baixando...',
          busy: true,
        }),
      ),
    ).toMatchObject({
      stage: 'DOWNLOADING',
      progressPercent: 100,
      etaSeconds: 12,
      message: 'Baixando...',
      busy: true,
    });

    expect(parseYouTubeAccountStatusJson('')).toEqual(DEFAULT_YOUTUBE_ACCOUNT_STATUS);
    expect(parseYouTubeAccountStatusJson('invalido')).toEqual(
      DEFAULT_YOUTUBE_ACCOUNT_STATUS,
    );
    expect(
      parseYouTubeAccountStatusJson(
        JSON.stringify({ loggedIn: true, useAccount: false }),
      ),
    ).toEqual({ loggedIn: true, useAccount: false });
  });
});

describe('botão Repetir da notificação (Fase 10)', () => {
  function createMedia() {
    const listeners = new Map<string, Set<() => void>>();
    const media = {
      paused: false,
      ended: false,
      currentTime: 0,
      play: vi.fn(() => Promise.resolve()),
      pause: vi.fn(),
      addEventListener: vi.fn((type: string, cb: () => void) => {
        let set = listeners.get(type);
        if (!set) {
          set = new Set();
          listeners.set(type, set);
        }
        set.add(cb);
      }),
      removeEventListener: vi.fn((type: string, cb: () => void) => {
        listeners.get(type)?.delete(cb);
      }),
    };
    return media as unknown as HTMLMediaElement;
  }

  it('expõe toggleRepeat só quando a página oferece repetir', () => {
    const scope: AndroidBridgeGlobalScope = { SlowCoreAndroid: {} };
    const plain = createAndroidPlaybackSync(scope);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.toggleRepeat).toBeUndefined();
    plain.dispose();

    const onToggleRepeat = vi.fn(() => true);
    const sync = createAndroidPlaybackSync(scope, { onToggleRepeat });
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.toggleRepeat?.()).toBe(true);
    expect(onToggleRepeat).toHaveBeenCalledTimes(1);
    sync.dispose();
  });

  it('avisa o app do estado de repetição sem repetir avisos iguais e reenvia ao voltar a tocar', () => {
    const notifyRepeatState = vi.fn();
    const notifyPlaybackState = vi.fn();
    const scope: AndroidBridgeGlobalScope = {
      SlowCoreAndroid: { notifyRepeatState, notifyPlaybackState },
    };
    const sync = createAndroidPlaybackSync(scope, { onToggleRepeat: () => true });

    sync.setRepeatState(false);
    sync.setRepeatState(true);
    sync.setRepeatState(true);
    expect(notifyRepeatState.mock.calls).toEqual([[false], [true]]);

    sync.updateMedia(createMedia(), 'Faixa', false);
    expect(notifyPlaybackState).toHaveBeenCalledWith(true, 'Faixa');
    expect(notifyRepeatState).toHaveBeenLastCalledWith(true);
    sync.dispose();
  });

  it('manda posição e capa para a barrinha e obedece ao seekTo, menos no anúncio', () => {
    const notifyPlaybackDetails = vi.fn();
    const scope: AndroidBridgeGlobalScope = {
      SlowCoreAndroid: { notifyPlaybackState: vi.fn(), notifyPlaybackDetails },
    };
    const media = Object.assign(createMedia(), { playbackRate: 0.85 });
    Object.defineProperty(media, 'duration', { value: 200 });
    const sync = createAndroidPlaybackSync(scope);
    sync.updateMedia(media, 'Faixa', false, 'https://i.ytimg.com/vi/x/hqdefault.jpg');
    expect(JSON.parse(notifyPlaybackDetails.mock.calls[0]![0])).toMatchObject({
      positionMs: 0,
      durationMs: 200000,
      speed: 0.85,
      playing: true,
      artworkUrl: 'https://i.ytimg.com/vi/x/hqdefault.jpg',
      canNext: false,
    });

    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.seekTo?.(90)).toBe(true);
    expect(media.currentTime).toBe(90);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.seekTo?.(999)).toBe(true);
    expect(media.currentTime).toBe(200);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.seekTo?.(Number.NaN)).toBe(false);

    sync.updateMedia(media, 'Faixa', true);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.seekTo?.(5)).toBe(false);
    sync.dispose();
  });
});

describe('barrinha de tempo (Etapa 10.8)', () => {
  it('só avisa quando muda algo ou a posição pula', () => {
    let now = 0;
    const send = vi.fn();
    const reporter = createPlaybackDetailsReporter(send, () => now);
    const base = { playing: true, durationSeconds: 100, speed: 0.5 };
    reporter.report({ ...base, positionSeconds: 10 });
    now = 4000;
    reporter.report({ ...base, positionSeconds: 12 }); // andou como esperado
    expect(send).toHaveBeenCalledTimes(1);
    reporter.report({ ...base, positionSeconds: 60 }); // pulou
    reporter.report({ ...base, positionSeconds: 60, playing: false }); // pausou
    now = 60000;
    reporter.report({ ...base, positionSeconds: 60, playing: false }); // pausado, parado
    expect(send).toHaveBeenCalledTimes(3);
    reporter.report({ ...base, positionSeconds: 0, durationSeconds: Infinity }); // ao vivo
    expect(JSON.parse(send.mock.calls[3]![0]).durationMs).toBe(0);
  });
});

describe('serviço de música entre faixas (Etapa 10.9)', () => {
  it('vídeo descarregado sem "pause" (YouTube ao sair do app) mostra pausado', () => {
    const notifyPlaybackState = vi.fn();
    const scope: AndroidBridgeGlobalScope = { SlowCoreAndroid: { notifyPlaybackState } };
    const media = Object.assign(new EventTarget(), {
      paused: false,
      ended: false,
      currentTime: 0,
    });
    const sync = createAndroidPlaybackSync(scope);
    sync.updateMedia(media as unknown as HTMLMediaElement, 'Faixa 1');
    media.paused = true;
    media.dispatchEvent(new Event('emptied'));
    expect(notifyPlaybackState).toHaveBeenLastCalledWith(false, 'Faixa 1');
    sync.dispose();
  });

  it('no fim da faixa espera a próxima; só fecha se nada tocar', () => {
    vi.useFakeTimers();
    try {
      const notifyPlaybackState = vi.fn();
      const scope: AndroidBridgeGlobalScope = { SlowCoreAndroid: { notifyPlaybackState } };
      const target = new EventTarget();
      const media = Object.assign(target, { paused: false, ended: false, currentTime: 0 });
      const sync = createAndroidPlaybackSync(scope);
      sync.updateMedia(media as unknown as HTMLMediaElement, 'Faixa 1');

      const finishTrack = () => {
        media.paused = true;
        media.ended = true;
        media.dispatchEvent(new Event('ended'));
      };
      finishTrack();
      expect(notifyPlaybackState).toHaveBeenLastCalledWith(false, 'Faixa 1');

      vi.advanceTimersByTime(NEXT_TRACK_GRACE_MS / 2);
      media.paused = false;
      media.ended = false;
      media.dispatchEvent(new Event('playing'));
      vi.advanceTimersByTime(NEXT_TRACK_GRACE_MS * 2);
      expect(notifyPlaybackState).toHaveBeenLastCalledWith(true, 'Faixa 1');

      finishTrack();
      vi.advanceTimersByTime(NEXT_TRACK_GRACE_MS);
      expect(notifyPlaybackState).toHaveBeenLastCalledWith(false, '');
      sync.dispose();
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('troca de efeito pela Bolha (Etapa 11.1)', () => {
  function createSimpleMedia() {
    const listeners = new Map<string, Set<() => void>>();
    const media = {
      paused: true,
      ended: false,
      currentTime: 0,
      play: vi.fn(() => {
        media.paused = false;
        for (const cb of listeners.get('play') ?? []) cb();
        return Promise.resolve();
      }),
      pause: vi.fn(),
      addEventListener: vi.fn((type: string, cb: () => void) => {
        let set = listeners.get(type);
        if (!set) {
          set = new Set();
          listeners.set(type, set);
        }
        set.add(cb);
      }),
      removeEventListener: vi.fn((type: string, cb: () => void) => {
        listeners.get(type)?.delete(cb);
      }),
    };
    return media as unknown as HTMLMediaElement;
  }

  it('expõe setPreset e toggleAmbience só quando configurados e encaminha resposta booleana', () => {
    const scope: AndroidBridgeGlobalScope = { SlowCoreAndroid: {} };
    const plain = createAndroidPlaybackSync(scope);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.setPreset).toBeUndefined();
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.toggleAmbience).toBeUndefined();
    plain.dispose();

    const onSetPreset = vi.fn((id: string) => id === 'nightcore');
    const onToggleAmbience = vi.fn((id: string) => id === 'rain');
    const sync = createAndroidPlaybackSync(scope, { onSetPreset, onToggleAmbience });

    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.setPreset?.('nightcore')).toBe(true);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.setPreset?.('invalido')).toBe(false);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.toggleAmbience?.('rain')).toBe(true);
    expect(scope.__SLOWCORE_ANDROID_CONTROL__?.toggleAmbience?.('invalido')).toBe(false);
    expect(onSetPreset).toHaveBeenCalledTimes(2);
    expect(onToggleAmbience).toHaveBeenCalledTimes(2);
    sync.dispose();
  });

  it('evita repetir JSON de efeito idêntico e reenvia ao começar a tocar', () => {
    const notifyEffectState = vi.fn();
    const notifyPlaybackState = vi.fn();
    const scope: AndroidBridgeGlobalScope = {
      SlowCoreAndroid: { notifyEffectState, notifyPlaybackState },
    };
    const sync = createAndroidPlaybackSync(scope);

    const jsonSlowed = JSON.stringify({ presetId: 'slowed-reverb', speed: 0.85 });
    const jsonNightcore = JSON.stringify({ presetId: 'nightcore', speed: 1.28 });

    sync.setEffectState(jsonSlowed);
    sync.setEffectState(jsonSlowed);
    sync.setEffectState(jsonNightcore);
    expect(notifyEffectState.mock.calls).toEqual([[jsonSlowed], [jsonNightcore]]);

    const media = createSimpleMedia();
    sync.updateMedia(media, 'Faixa', false);
    expect(notifyEffectState).toHaveBeenCalledTimes(2);

    void media.play();
    expect(notifyEffectState).toHaveBeenCalledTimes(3);
    expect(notifyEffectState).toHaveBeenLastCalledWith(jsonNightcore);
    sync.dispose();
  });
});

describe('ponte de várias playlists (Etapa 12.2)', () => {
  it('valida playlists, cores, efeitos e referências em parsePlaylistsJson e parseLocalScreen', () => {
    expect(parseLocalScreen(undefined)).toBe('studio');
    expect(parseLocalScreen('outra')).toBe('studio');
    expect(parseLocalScreen('playlists')).toBe('playlists');
    expect(parseLocalScreen('editor')).toBe('editor');

    expect(parsePlaylistsJson('')).toEqual([]);
    expect(parsePlaylistsJson('invalido')).toEqual([]);

    const parsed = parsePlaylistsJson(
      JSON.stringify([
        {
          id: 'favorites',
          name: '',
          color: 'ruim',
          trackIds: ['yt-1', 'yt-1', ' ', 'yt-2'],
          effect: { presetId: 'custom', customPresetId: '' },
          createdAtMs: 100,
          updatedAtMs: 200,
        },
        {
          id: 'favorites',
          name: 'Duplicada',
        },
        {
          id: 'pl-1',
          name: '  ' + 'X'.repeat(70) + '  ',
          color: '#06b6d4',
          coverTrackId: 'yt-2',
          effect: {
            presetId: 'slowed-reverb',
            ambiences: ['bass-boost', 'rain', 'lofi', 'invalido'],
          },
          trackIds: ['yt-2', 'yt-3'],
          createdAtMs: 500,
          updatedAtMs: 600,
        },
        {
          id: 'pl-custom',
          name: 'Meu Mix',
          color: 'invalida',
          effect: {
            presetId: 'custom',
            customPresetId: 'custom-9',
            ambiences: ['rain'],
          },
        },
        { id: '', name: 'Sem ID' },
        { id: 'pl-sem-nome', name: '   ' },
      ]),
    );

    expect(parsed).toEqual([
      {
        id: 'favorites',
        name: 'Favoritas',
        color: FAVORITES_PLAYLIST_COLOR,
        coverTrackId: '',
        isFavorites: true,
        effect: null,
        trackIds: ['yt-1', 'yt-2'],
        createdAtMs: 100,
        updatedAtMs: 200,
      },
      {
        id: 'pl-1',
        name: 'X'.repeat(60),
        color: '#06B6D4',
        coverTrackId: 'yt-2',
        isFavorites: false,
        effect: {
          presetId: 'slowed-reverb',
          ambiences: ['bass-boost', 'rain'],
        },
        trackIds: ['yt-2', 'yt-3'],
        createdAtMs: 500,
        updatedAtMs: 600,
      },
      {
        id: 'pl-custom',
        name: 'Meu Mix',
        color: DEFAULT_PLAYLIST_COLOR,
        coverTrackId: '',
        isFavorites: false,
        effect: {
          presetId: 'custom',
          customPresetId: 'custom-9',
          ambiences: ['rain'],
        },
        trackIds: [],
        createdAtMs: 0,
        updatedAtMs: 0,
      },
    ]);
  });

  it('parseChannelReleasesJson lê lançamentos offline, deduplica videoId e trata JSON inválido', () => {
    expect(parseChannelReleasesJson('')).toEqual(EMPTY_CHANNEL_RELEASES_SNAPSHOT);
    expect(parseChannelReleasesJson('{quebrado')).toEqual(EMPTY_CHANNEL_RELEASES_SNAPSHOT);

    const parsed = parseChannelReleasesJson(
      JSON.stringify({
        updatedAtMs: 1_760_000_000_000,
        refreshIntervalHours: 12,
        channelCount: 3,
        refreshing: false,
        items: [
          {
            videoId: 'abc12345678',
            title: 'Novo Single',
            channelId: 'UC_aEa8K-EOJ3D6gOs7HcyNg',
            channelName: 'Canal Demo',
            publishedAtMs: 1_759_900_000_000,
          },
          {
            videoId: 'abc12345678',
            title: 'Duplicado',
          },
          {
            videoId: '',
            title: 'Sem ID',
          },
        ],
      }),
    );

    expect(parsed.updatedAtMs).toBe(1_760_000_000_000);
    expect(parsed.channelCount).toBe(3);
    expect(parsed.items).toEqual([
      {
        videoId: 'abc12345678',
        title: 'Novo Single',
        channelId: 'UC_aEa8K-EOJ3D6gOs7HcyNg',
        channelName: 'Canal Demo',
        publishedAtMs: 1_759_900_000_000,
        thumbnailUrl: 'https://i.ytimg.com/vi/abc12345678/hqdefault.jpg',
      },
    ]);
  });

  it('parseSavedRadiosJson lê rádios guardadas offline e ignora entradas inválidas', () => {
    expect(parseSavedRadiosJson('')).toEqual([]);
    expect(parseSavedRadiosJson('{quebrado')).toEqual([]);

    const parsed = parseSavedRadiosJson(
      JSON.stringify([
        {
          id: 'radio-1',
          name: 'Rádio · Tema Noturno',
          sourceUrl: 'https://music.youtube.com/watch?v=abc12345678&list=RDAMVMabc12345678',
          savedAtMs: 1_760_000_000_000,
          tracks: [
            {
              title: 'Faixa A',
              artist: 'Canal A',
              videoId: 'abc12345678',
              alreadyDownloaded: true,
            },
            {
              title: '',
              artist: 'Invalida',
            },
          ],
        },
        {
          id: 'radio-vazia',
          name: 'Vazia',
          tracks: [],
        },
      ]),
    );

    expect(parsed).toEqual([
      {
        id: 'radio-1',
        name: 'Rádio · Tema Noturno',
        sourceUrl: 'https://music.youtube.com/watch?v=abc12345678&list=RDAMVMabc12345678',
        savedAtMs: 1_760_000_000_000,
        tracks: [
          {
            title: 'Faixa A',
            artist: 'Canal A',
            videoId: 'abc12345678',
            thumbnailUrl: 'https://i.ytimg.com/vi/abc12345678/hqdefault.jpg',
            alreadyDownloaded: true,
          },
        ],
      },
    ]);
  });

  it('parses backup export, preview and restore responses safely (C3)', () => {
    expect(parseBackupExportResponseJson('')).toEqual({
      ok: false,
      error: 'Não foi possível exportar o backup.',
    });
    expect(
      parseBackupExportResponseJson(
        JSON.stringify({ ok: true, fileName: 'slowcore-backup-2026-12-14.json', sizeBytes: 4096 }),
      ),
    ).toEqual({
      ok: true,
      fileName: 'slowcore-backup-2026-12-14.json',
      sizeBytes: 4096,
      error: undefined,
    });

    expect(parseBackupPreviewJson('{quebrado').ok).toBe(false);
    const preview = parseBackupPreviewJson(
      JSON.stringify({
        ok: true,
        format: 'slowcore-studio-backup',
        schemaVersion: 1,
        playlistsCount: 3,
        customPresetsCount: 2,
        matchedLocalTracksCount: 5,
        catalogTracksCount: 6,
      }),
    );
    expect(preview).toMatchObject({
      ok: true,
      format: 'slowcore-studio-backup',
      schemaVersion: 1,
      playlistsCount: 3,
      customPresetsCount: 2,
      matchedLocalTracksCount: 5,
      catalogTracksCount: 6,
    });

    const restored = parseBackupRestoreResultJson(
      JSON.stringify({
        ok: true,
        mode: 'replace',
        playlistsRestored: 3,
        studioPreferences: {
          loudnessNormEnabled: false,
          crossfade: { enabled: true, durationSeconds: 99 },
        },
      }),
    );
    expect(restored).toMatchObject({
      ok: true,
      mode: 'replace',
      playlistsRestored: 3,
      studioPreferences: {
        loudnessNormEnabled: false,
        crossfade: { enabled: true, durationSeconds: 12 },
      },
    });
    expect(parseBackupRestoreResultJson('', 'replace')).toMatchObject({
      ok: false,
      mode: 'replace',
    });
  });
});

describe('youtubeDownloadBusyLabel', () => {
  const base = { ...IDLE_YOUTUBE_DOWNLOAD_STATUS, busy: true };

  it('mostra a fase real enquanto o áudio ainda não começou a chegar', () => {
    expect(youtubeDownloadBusyLabel({ ...base, stage: 'INITIALIZING', message: 'Preparando...' })).toBe(
      'Preparando download...',
    );
    expect(
      youtubeDownloadBusyLabel({ ...base, stage: 'EXTRACTING', message: 'Buscando o áudio no YouTube...' }),
    ).toBe('Buscando o áudio no YouTube...');
    expect(youtubeDownloadBusyLabel({ ...base, stage: 'EXTRACTING', message: '  ' })).toBe(
      'Preparando download...',
    );
  });

  it('mostra porcentagem e conversão quando o download anda', () => {
    expect(youtubeDownloadBusyLabel({ ...base, stage: 'DOWNLOADING', progressPercent: 42 })).toBe(
      'Baixando áudio (42%)...',
    );
    expect(youtubeDownloadBusyLabel({ ...base, stage: 'CONVERTING', progressPercent: 95 })).toBe(
      'Convertendo áudio...',
    );
  });
});
