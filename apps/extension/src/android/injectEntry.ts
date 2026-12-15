import {
  clampAudioSettings,
  isAmbiencePresetId,
  isOfficialPresetId,
  type AmbiencePresetId,
  type AudioSettings,
  type CustomPreset,
  type OfficialPresetId,
  type PresetId,
} from '@slowcore/audio-presets';
import {
  mixBaseForCustom,
  selectPresetForBubble,
  toggleAmbienceForCurrent,
  toggleAmbienceWithoutSpeed,
  selectPresetKeepingAmbience,
} from '../shared/presetSelection.js';
import { computeToggledSettings } from '../background/storage.js';
import { FloatingOverlayController } from '../content/floatingOverlay.js';
import { MediaController } from '../content/mediaController.js';
import { MediaLoopController } from '../content/loopController.js';
import { EMPTY_LOOP_STATE, isLoopEngaged } from '../shared/loopRange.js';
import {
  YouTubeSessionObserver,
  type YouTubeSessionSnapshot,
} from '../content/youtubeObserver.js';
import type { TabMediaStatus } from '../shared/messages.js';
import {
  getAndroidBridge,
  parseYoutubeDownloadStatusJson,
  type AndroidBridgeGlobalScope,
} from './androidBridge.js';
import { createAndroidPlaybackSync } from './androidPlaybackControl.js';
import { buildEffectState, serializeEffectState } from './effectState.js';
import { AndroidLocalStorageStore, type AndroidStorageState } from './androidStorage.js';
import { getSiteMediaHook, SITE_MEDIA_EVENT } from './siteMediaHook.js';
import { autoplayFirstResult, consumeHandoff, HandoffResumeTracker } from './handoffPreset.js';
import { readYouTubeMusicQueue } from './youtubeMusicQueue.js';
import {
  EMPTY_SLEEP_TIMER_STATE,
  parseSleepTimerJson,
  type SleepTimerState,
} from '../local-studio/sleepTimer.js';

interface AndroidInjectedWindow extends Window {
  __SLOWCORE_ANDROID_INJECTED__?: boolean;
}

function extractYouTubeVideoId(rawUrl: string): string | null {
  try {
    const parsed = new URL(rawUrl);
    const v = parsed.searchParams.get('v');
    if (v) return v;
    const parts = parsed.pathname.split('/').filter(Boolean);
    if (
      parts.length >= 2 &&
      ['shorts', 'embed', 'live', 'v'].includes(parts[0]!.toLowerCase())
    ) {
      return parts[1] ?? null;
    }
    if (parsed.hostname === 'youtu.be' && parts[0]) {
      return parts[0];
    }
    return null;
  } catch {
    return null;
  }
}

function bootstrapAndroidYouTubeInjector(): void {
  const win = window as AndroidInjectedWindow;
  if (win.__SLOWCORE_ANDROID_INJECTED__) {
    return;
  }
  win.__SLOWCORE_ANDROID_INJECTED__ = true;

  // O app pode entrar antes de a página existir: sem <body> não há o que vigiar nem onde pôr o
  // botão, e o gancho do SoundCloud talvez ainda não tenha rodado (Etapa 10.9).
  if (document.body) {
    startAndroidInjector(win);
  } else {
    document.addEventListener('DOMContentLoaded', () => startAndroidInjector(win), {
      once: true,
    });
  }
}

function startAndroidInjector(win: AndroidInjectedWindow): void {
  const store = new AndroidLocalStorageStore();
  const androidBridge = getAndroidBridge();
  // Bolha Flutuante → "Slowed/Nightcore/Sped Up completo": vira o efeito ativo desta página,
  // toca o primeiro resultado da busca e continua do ponto em que a música estava
  const handoff = consumeHandoff(androidBridge);
  if (handoff) {
    store.setActiveSettings(handoff.settings);
    if (handoff.autoplayFirstResult) {
      void autoplayFirstResult({ doc: document, loc: window.location });
    }
  }
  const resumeTracker = handoff ? new HandoffResumeTracker(handoff) : null;
  const trackedResumeVideos = new WeakSet<HTMLMediaElement>();
  function updateResume(): void {
    if (!resumeTracker || resumeTracker.finished) return;
    const video = latestSnapshot.videoElement;
    resumeTracker.update({
      videoKey: latestSnapshot.videoKey,
      adPlaying: latestSnapshot.adPlaying,
      video,
    });
    if (video && !resumeTracker.finished && !trackedResumeVideos.has(video)) {
      // fim do anúncio e metadados da música chegam por eventos do próprio vídeo
      trackedResumeVideos.add(video);
      for (const type of ['loadedmetadata', 'durationchange', 'playing']) {
        video.addEventListener(type, updateResume);
      }
    }
  }
  const initialState = store.loadState();

  // Etapa 10.9: player escondido do SoundCloud (o gancho entra antes da página, pelo app)
  const siteMedia = getSiteMediaHook(win);

  const mediaController = new MediaController({
    initialSettings: initialState.activeSettings,
    // o WebView do APK libera áudio sem toque (autoplay do handoff da bolha)
    resumeOnlyAfterUserActivation: false,
    resolveSharedSource(media) {
      if (!siteMedia || siteMedia.getMedia() !== media) return null;
      return siteMedia.getSharedSource(media) ?? 'pending';
    },
  });
  mediaController.setRateOnlyMode(initialState.rateOnlyMode);
  const loopController = new MediaLoopController();
  const playbackSync = createAndroidPlaybackSync(undefined, {
    // Fase 10: botão Repetir da notificação
    onToggleRepeat() {
      const loop = loopController.getState();
      const next = isLoopEngaged(loop)
        ? { ...loop, repeatTrack: false, sectionActive: false }
        : { ...loop, repeatTrack: true };
      loopController.setLoop(next);
      persistLoopIfRemembered();
      syncOverlay();
      return true;
    },
    // Fase 11: troca de efeito pela Bolha Flutuante
    onSetPreset(id) {
      if (!isOfficialPresetId(id)) return false;
      if (mediaController.getStatus().effectsLimited && isAmbiencePresetId(id)) {
        return false;
      }
      if (mediaController.getStatus().effectsLimited) {
        applyPreset(id);
      } else {
        applyPresetFromBubble(id);
      }
      return true;
    },
    onToggleAmbience(id) {
      if (!isAmbiencePresetId(id)) return false;
      if (mediaController.getStatus().effectsLimited) return false;
      return applyAmbienceFromBubble(id);
    },
  });

  let latestSnapshot: YouTubeSessionSnapshot = {
    platform: null,
    videoId: null,
    videoKey: null,
    trackTitle: null,
    videoElement: null,
    adPlaying: false,
  };
  let rememberedForVideo = false;
  let lastResolvedVideoKey: string | null = null;
  let lastActivePresetId: Exclude<PresetId, 'normal'> = initialState.lastActivePresetId;
  let lastActiveAmbienceId: AmbiencePresetId | null = initialState.lastActiveAmbienceId ?? null;
  let lastActiveSecondAmbienceId: AmbiencePresetId | null =
    initialState.lastActiveSecondAmbienceId ?? null;

  function updateLastActivePreset(settings: AudioSettings): void {
    if (settings.enabled && settings.presetId !== 'normal') {
      lastActivePresetId = settings.presetId;
      lastActiveAmbienceId = settings.ambienceId ?? null;
      lastActiveSecondAmbienceId = settings.secondAmbienceId ?? null;
    }
  }

  function buildTabStatus(): TabMediaStatus {
    const mediaStatus = mediaController.getStatus();
    const playback = loopController.getPlayback();
    return {
      supported: latestSnapshot.platform !== null,
      platform: latestSnapshot.platform,
      videoKey: latestSnapshot.videoKey,
      trackTitle: latestSnapshot.trackTitle,
      hasVideoElement: mediaStatus.hasVideoElement,
      adPlaying: mediaStatus.adPlaying,
      audioContextState: mediaStatus.audioContextState,
      rememberedForVideo,
      settings: mediaStatus.settings,
      effectsLimited: mediaStatus.effectsLimited,
      loop: loopController.getState(),
      currentTime: playback?.currentTime ?? null,
      duration: playback?.duration ?? null,
    };
  }

  function applyPreset(presetId: OfficialPresetId): void {
    applySettings(selectPresetKeepingAmbience(mediaController.getStatus().settings, presetId));
  }

  function applyAmbience(ambienceId: AmbiencePresetId | null): boolean {
    // Etapa 7.7: personalizado salvo de Slowed/Nightcore também recebe ambiente
    const current = mediaController.getStatus().settings;
    const mixBase = mixBaseForCustom(current, overlay.getActiveCustomPreset());
    const next = toggleAmbienceForCurrent(current, ambienceId, mixBase);
    if (!next) {
      return false;
    }
    applySettings(next);
    return true;
  }

  /** Bolha: Normal com ambiente fica só com o ambiente; velocidade sobre só ambientes mistura. */
  function applyPresetFromBubble(presetId: OfficialPresetId): void {
    const current = mediaController.getStatus().settings;
    const mixBase = mixBaseForCustom(current, overlay.getActiveCustomPreset());
    const next = selectPresetForBubble(current, presetId, mixBase);
    if (next) {
      applySettings(next);
    } else {
      applyPreset(presetId);
    }
  }

  /** Bolha: ambiente também vale sem velocidade (1 ou 2 ambientes sozinhos). */
  function applyAmbienceFromBubble(ambienceId: AmbiencePresetId | null): boolean {
    if (applyAmbience(ambienceId)) {
      return true;
    }
    const next = toggleAmbienceWithoutSpeed(mediaController.getStatus().settings, ambienceId);
    if (!next) {
      return false;
    }
    applySettings(next);
    return true;
  }

  function applySettings(next: AudioSettings): void {
    updateLastActivePreset(next);
    rememberedForVideo = false;
    mediaController.applySettings(next);
    void mediaController.resumeIfSuspended();
    store.setActiveSettings(next);
    syncOverlay();
  }

  const overlay = new FloatingOverlayController({
    compatMode: {
      enabled: initialState.rateOnlyMode,
      onToggle(nextRateOnly) {
        store.setRateOnlyMode(nextRateOnly);
        win.location.reload();
      },
    },
    callbacks: {
      onSelectPreset: applyPreset,
      onSelectAmbience: applyAmbience,
      onApplyCustomPreset(preset: CustomPreset) {
        const next = clampAudioSettings({
          ...preset.settings,
          presetId: 'custom',
          enabled: true,
        });
        updateLastActivePreset(next);
        rememberedForVideo = false;
        mediaController.applySettings(next);
        void mediaController.resumeIfSuspended();
        syncSavedPresets(store.setActiveSettings(next, preset.id));
        syncOverlay();
      },
      onRequestCustomPresets() {
        syncSavedPresets(store.loadState());
      },
      onTogglePower() {
        const current = mediaController.getStatus().settings;
        const next = computeToggledSettings(
          current,
          lastActivePresetId,
          lastActiveAmbienceId,
          lastActiveSecondAmbienceId,
        );
        updateLastActivePreset(next);
        mediaController.applySettings(next);
        void mediaController.resumeIfSuspended();

        if (rememberedForVideo && latestSnapshot.videoKey) {
          store.rememberVideoSettings(
            latestSnapshot.videoKey,
            next,
            latestSnapshot.trackTitle ?? undefined,
          );
        } else {
          store.setActiveSettings(next);
        }
        syncOverlay();
      },
      onManualChange(patch) {
        const current = mediaController.getStatus().settings;
        const next = clampAudioSettings({
          ...current,
          ...patch,
          presetId: 'custom',
          enabled: true,
        });
        updateLastActivePreset(next);
        rememberedForVideo = false;
        mediaController.applySettings(next);
        void mediaController.resumeIfSuspended();
        store.setActiveSettings(next);
        syncOverlay();
      },
      onReset() {
        applyPreset('normal');
      },
      onToggleRemember() {
        const videoKey = latestSnapshot.videoKey;
        if (!videoKey) return;

        if (rememberedForVideo) {
          rememberedForVideo = false;
          store.forgetVideoSettings(videoKey);
        } else {
          const current = mediaController.getStatus().settings;
          rememberedForVideo = true;
          store.rememberVideoSettings(
            videoKey,
            current,
            latestSnapshot.trackTitle ?? undefined,
            undefined,
            loopController.getState(),
          );
        }
        syncOverlay();
      },
      onOpenLocalStudio() {
        getAndroidBridge()?.switchTab?.('local');
      },
      onLoopChange(loop) {
        loopController.setLoop(loop);
        persistLoopIfRemembered();
        syncOverlay();
      },
      onMarkLoopPoint(point) {
        loopController.markPoint(point);
        persistLoopIfRemembered();
        syncOverlay();
      },
      onDownloadToPlaylist: androidBridge?.startYoutubeAudioDownload
        ? (videoUrl, trackTitle) => {
            androidBridge.startYoutubeAudioDownload?.(videoUrl, trackTitle ?? '');
            syncDownloadButtonState();
          }
        : undefined,
      onAddDownloadedToPlaylist: androidBridge?.openAddToPlaylistDialog
        ? (videoUrl) => {
            androidBridge.openAddToPlaylistDialog?.(videoUrl);
          }
        : undefined,
      onSaveRadioQueue: androidBridge?.saveRadioQueue
        ? () => {
            const payload = readYouTubeMusicQueue(document, win);
            if (!payload) {
              return {
                ok: false,
                count: 0,
                message: 'Abra a fila “A seguir” no YT Music',
              };
            }
            const ok = Boolean(androidBridge.saveRadioQueue?.(JSON.stringify(payload)));
            return {
              ok,
              count: payload.tracks.length,
              message: ok ? undefined : 'Não foi possível guardar agora',
            };
          }
        : undefined,
      onStartSleepMinutes: androidBridge?.startSleepTimerMinutes
        ? (minutes) => {
            androidBridge.startSleepTimerMinutes?.(minutes);
            syncSleepTimerState();
          }
        : undefined,
      onStartSleepEndOfTrack: androidBridge?.startSleepTimerEndOfTrack
        ? () => {
            androidBridge.startSleepTimerEndOfTrack?.();
            syncSleepTimerState();
          }
        : undefined,
      onCancelSleepTimer: androidBridge?.cancelSleepTimer
        ? () => {
            androidBridge.cancelSleepTimer?.();
            syncSleepTimerState();
          }
        : undefined,
    },
  });

  let currentSleepTimer: SleepTimerState = EMPTY_SLEEP_TIMER_STATE;
  let sleepUiTicker: ReturnType<typeof setInterval> | null = null;

  function syncSleepTimerState(): void {
    const raw = androidBridge?.getSleepTimerJson?.();
    currentSleepTimer = parseSleepTimerJson(raw);
    overlay.setSleepTimerState(currentSleepTimer);
    if (currentSleepTimer.mode === 'duration') {
      if (sleepUiTicker === null) {
        sleepUiTicker = setInterval(() => {
          overlay.setSleepTimerState(currentSleepTimer);
        }, 1000);
      }
    } else if (sleepUiTicker !== null) {
      clearInterval(sleepUiTicker);
      sleepUiTicker = null;
    }
  }

  if (androidBridge?.getSleepTimerJson) {
    (globalThis as unknown as AndroidBridgeGlobalScope).__SLOWCORE_SLEEP_TIMER_UPDATED__ =
      () => {
        syncSleepTimerState();
      };
  }

  function syncDownloadButtonState(): void {
    if (!androidBridge?.startYoutubeAudioDownload) return;
    const href = win.location.href;
    const currentId = extractYouTubeVideoId(href);
    const status = parseYoutubeDownloadStatusJson(
      androidBridge.getYoutubeDownloadStatusJson?.(),
    );
    const statusId = status.sourceUrl ? extractYouTubeVideoId(status.sourceUrl) : null;
    const matchesCurrent = Boolean(currentId && statusId && currentId === statusId);
    const inPlaylist = Boolean(
      currentId && androidBridge.isYoutubeVideoInPlaylist?.(href),
    );

    if (status.busy) {
      if (matchesCurrent) {
        const label =
          status.stage === 'CONVERTING'
            ? 'Convertendo áudio...'
            : status.progressPercent > 0
              ? `Baixando áudio (${status.progressPercent}%)...`
              : 'Preparando download...';
        overlay.setDownloadState({ status: 'busy', label });
      } else {
        overlay.setDownloadState({
          status: 'busy',
          label: 'Outro download em andamento...',
        });
      }
      return;
    }

    if (inPlaylist) {
      const label =
        matchesCurrent && status.stage === 'DONE'
          ? '✓ Baixado com sucesso'
          : '✓ Já na Minha Playlist';
      overlay.setDownloadState({ status: 'done', label });
      return;
    }

    if (matchesCurrent && status.stage === 'ERROR') {
      overlay.setDownloadState({
        status: 'error',
        label: 'Erro ao baixar · Tentar novamente',
      });
      return;
    }

    overlay.setDownloadState({ status: 'idle' });
  }

  if (androidBridge?.startYoutubeAudioDownload) {
    (globalThis as unknown as AndroidBridgeGlobalScope).__SLOWCORE_PLAYLIST_UPDATED__ =
      () => {
        syncDownloadButtonState();
      };
  }

  function syncSavedPresets(state: AndroidStorageState): void {
    overlay.setCustomPresets(state.customPresets, state.activeCustomPresetId ?? null);
  }

  syncSavedPresets(initialState);

  /** Fase 10: com "Lembrar música" ligado, a repetição é guardada junto. */
  function persistLoopIfRemembered(): void {
    const videoKey = latestSnapshot.videoKey;
    if (rememberedForVideo && videoKey) {
      store.rememberVideoLoop(videoKey, loopController.getState());
    }
  }

  function syncOverlay(): void {
    const status = buildTabStatus();
    playbackSync.setRepeatState(isLoopEngaged(loopController.getState()));
    const customBase = mixBaseForCustom(status.settings, overlay.getActiveCustomPreset());
    playbackSync.setEffectState(
      serializeEffectState(
        buildEffectState(status.settings, {
          effectsLimited: Boolean(status.effectsLimited),
          customBase,
        }),
      ),
    );
    if (status.supported) {
      overlay.mount();
      overlay.update(status, { visible: true });
    } else {
      overlay.update(status, { visible: false });
    }
  }

  const observer = new YouTubeSessionObserver({
    getDetachedMedia: () => siteMedia?.getMedia() ?? null,
    onPageMutation: () => overlay.ensureAttached(),
    onStateChange(snapshot) {
      const videoKeyChanged = snapshot.videoKey !== lastResolvedVideoKey;
      latestSnapshot = snapshot;

      mediaController.attachTarget(snapshot.videoElement);
      mediaController.setAdPlaying(snapshot.adPlaying);
      loopController.attachTarget(snapshot.videoElement);
      loopController.setAdPlaying(snapshot.adPlaying);
      playbackSync.updateMedia(
        snapshot.videoElement,
        snapshot.trackTitle,
        snapshot.adPlaying,
        snapshot.videoId ? `https://i.ytimg.com/vi/${snapshot.videoId}/hqdefault.jpg` : null,
      );

      if (videoKeyChanged) {
        lastResolvedVideoKey = snapshot.videoKey;
        const resolved = store.resolveSettingsForVideo(snapshot.videoKey);
        rememberedForVideo = resolved.rememberedForVideo;
        updateLastActivePreset(resolved.settings);
        mediaController.applySettings(resolved.settings);
        // o YouTube reaproveita o mesmo <video>: cada música começa sem repetição,
        // a não ser a que foi lembrada com "Lembrar música"
        loopController.setLoop(resolved.loop ?? EMPTY_LOOP_STATE);
      }

      updateResume();
      syncOverlay();
      syncDownloadButtonState();
    },
  });

  observer.start();
  if (siteMedia) {
    win.addEventListener(SITE_MEDIA_EVENT, () => {
      observer.refresh();
      mediaController.refreshSource();
      syncOverlay();
    });
  }
  syncOverlay();
  syncDownloadButtonState();
  syncSleepTimerState();
}

bootstrapAndroidYouTubeInjector();
