import {
  clampAudioSettings,
  type AmbiencePresetId,
  type AudioSettings,
  type CustomPreset,
  type OfficialPresetId,
  type PresetId,
} from '@slowcore/audio-presets';
import {
  mixBaseForCustom,
  toggleAmbienceForCurrent,
  selectPresetKeepingAmbience,
} from '../shared/presetSelection.js';
import { computeToggledSettings } from '../background/storage.js';
import type {
  BackgroundMessage,
  ContentMessage,
  ExtensionStorageState,
  ResolvedVideoSettingsResponse,
  TabMediaStatus,
} from '../shared/messages.js';
import { getWebExtensionApi } from '../shared/webExtensionApi.js';
import {
  FloatingOverlayController,
  shouldShowFloatingOverlay,
} from './floatingOverlay.js';
import { MediaController } from './mediaController.js';
import { MediaLoopController } from './loopController.js';
import { EMPTY_LOOP_STATE } from '../shared/loopRange.js';
import {
  YouTubeSessionObserver,
  type YouTubeSessionSnapshot,
} from './youtubeObserver.js';

const mediaController = new MediaController();
const loopController = new MediaLoopController();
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
let lastActivePresetId: Exclude<PresetId, 'normal'> = 'slowed-reverb';
let lastActiveAmbienceId: AmbiencePresetId | null = null;
let lastActiveSecondAmbienceId: AmbiencePresetId | null = null;
let gestureHooked = false;
let manualPersistTimer: ReturnType<typeof setTimeout> | null = null;

function updateLastActivePreset(settings: AudioSettings): void {
  if (settings.enabled && settings.presetId !== 'normal') {
    lastActivePresetId = settings.presetId;
    lastActiveAmbienceId = settings.ambienceId ?? null;
    lastActiveSecondAmbienceId = settings.secondAmbienceId ?? null;
  }
}

function sendBackgroundMessage(message: BackgroundMessage): void {
  try {
    void Promise.resolve(getWebExtensionApi().runtime.sendMessage(message)).catch(
      () => undefined,
    );
  } catch {
    // Extensao recarregada ou worker dormindo momentaneamente
  }
}

function registerGestureResume(): void {
  if (gestureHooked) return;
  gestureHooked = true;

  const resumeHandler = () => {
    gestureHooked = false;
    void mediaController.resumeIfSuspended();
  };

  window.addEventListener('pointerdown', resumeHandler, { once: true, passive: true });
  window.addEventListener('keydown', resumeHandler, { once: true, passive: true });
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

function computeOverlayVisibility(): boolean {
  const isCoarsePointer =
    typeof window.matchMedia === 'function'
      ? window.matchMedia('(pointer: coarse)').matches
      : false;

  return shouldShowFloatingOverlay({
    platform: latestSnapshot.platform,
    viewportWidth: window.innerWidth,
    isCoarsePointer,
  });
}

function applyPresetFromOverlay(presetId: OfficialPresetId): void {
  const next = selectPresetKeepingAmbience(mediaController.getStatus().settings, presetId);
  applySettingsFromOverlay(next);
}

function applyAmbienceFromOverlay(ambienceId: AmbiencePresetId | null): void {
  // Etapa 7.7: personalizado salvo de Slowed/Nightcore também recebe ambiente (o background
  // mantém de qual personalizado veio, para Nenhum voltar a ele)
  const current = mediaController.getStatus().settings;
  const mixBase = mixBaseForCustom(current, floatingOverlay.getActiveCustomPreset());
  const next = toggleAmbienceForCurrent(current, ambienceId, mixBase);
  if (next) {
    applySettingsFromOverlay(next);
  }
}

function applySettingsFromOverlay(next: AudioSettings): void {
  updateLastActivePreset(next);
  rememberedForVideo = false;
  mediaController.applySettings(next);
  void mediaController.resumeIfSuspended();
  syncOverlay();
  sendBackgroundMessage({ type: 'SET_GLOBAL_SETTINGS', settings: next });
}

function readStateFromResponse(response: unknown): ExtensionStorageState | null {
  if (
    typeof response === 'object' &&
    response !== null &&
    'state' in response &&
    typeof (response as { state?: unknown }).state === 'object' &&
    (response as { state?: unknown }).state !== null
  ) {
    return (response as { state: ExtensionStorageState }).state;
  }
  return null;
}

function syncSavedPresetsFromState(state: ExtensionStorageState | null): void {
  if (!state || !Array.isArray(state.customPresets)) return;
  floatingOverlay.setCustomPresets(state.customPresets, state.activeCustomPresetId ?? null);
}

async function requestBackgroundState(message: BackgroundMessage): Promise<void> {
  try {
    const response: unknown = await getWebExtensionApi().runtime.sendMessage(message);
    syncSavedPresetsFromState(readStateFromResponse(response));
  } catch {
    // Extensao recarregada ou worker dormindo momentaneamente
  }
}

function applyCustomPresetFromOverlay(preset: CustomPreset): void {
  const next = clampAudioSettings({
    ...preset.settings,
    presetId: 'custom',
    enabled: true,
  });
  updateLastActivePreset(next);
  rememberedForVideo = false;
  mediaController.applySettings(next);
  void mediaController.resumeIfSuspended();
  syncOverlay();
  void requestBackgroundState({
    type: 'SET_GLOBAL_SETTINGS',
    settings: next,
    activeCustomPresetId: preset.id,
  });
}

const floatingOverlay = new FloatingOverlayController({
  callbacks: {
    onSelectPreset: applyPresetFromOverlay,
    onSelectAmbience: applyAmbienceFromOverlay,
    onApplyCustomPreset: applyCustomPresetFromOverlay,
    onRequestCustomPresets() {
      void requestBackgroundState({ type: 'GET_STATE' });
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
      syncOverlay();

      if (rememberedForVideo && latestSnapshot.videoKey) {
        sendBackgroundMessage({
          type: 'REMEMBER_FOR_VIDEO',
          videoKey: latestSnapshot.videoKey,
          settings: next,
          title: latestSnapshot.trackTitle ?? undefined,
        });
      } else {
        sendBackgroundMessage({ type: 'SET_GLOBAL_SETTINGS', settings: next });
      }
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
      syncOverlay();

      if (manualPersistTimer !== null) {
        clearTimeout(manualPersistTimer);
      }
      manualPersistTimer = setTimeout(() => {
        manualPersistTimer = null;
        sendBackgroundMessage({ type: 'SET_GLOBAL_SETTINGS', settings: next });
      }, 150);
    },
    onReset() {
      applyPresetFromOverlay('normal');
    },
    onToggleRemember() {
      const videoKey = latestSnapshot.videoKey;
      if (!videoKey) return;

      if (rememberedForVideo) {
        rememberedForVideo = false;
        syncOverlay();
        sendBackgroundMessage({ type: 'FORGET_FOR_VIDEO', videoKey });
      } else {
        const current = mediaController.getStatus().settings;
        rememberedForVideo = true;
        syncOverlay();
        sendBackgroundMessage({
          type: 'REMEMBER_FOR_VIDEO',
          videoKey,
          settings: current,
          title: latestSnapshot.trackTitle ?? undefined,
          loop: loopController.getState(),
        });
      }
    },
    onOpenLocalStudio() {
      sendBackgroundMessage({ type: 'OPEN_LOCAL_STUDIO' });
    },
    onLoopChange(loop) {
      loopController.setLoop(loop);
      syncOverlay();
      persistLoopIfRemembered();
    },
    onMarkLoopPoint(point) {
      loopController.markPoint(point);
      syncOverlay();
      persistLoopIfRemembered();
    },
  },
});

/** Fase 10: com "Lembrar música" ligado, a repetição é guardada junto. */
function persistLoopIfRemembered(): void {
  const videoKey = latestSnapshot.videoKey;
  if (!rememberedForVideo || !videoKey) return;
  sendBackgroundMessage({
    type: 'REMEMBER_LOOP_FOR_VIDEO',
    videoKey,
    loop: loopController.getState(),
  });
}

function syncOverlay(): void {
  const visible = computeOverlayVisibility();
  if (visible) {
    floatingOverlay.mount();
  }
  floatingOverlay.update(buildTabStatus(), { visible });
}

async function resolveAndApplyForTrack(videoKey: string | null): Promise<void> {
  try {
    const message: BackgroundMessage = {
      type: 'RESOLVE_VIDEO_SETTINGS',
      videoKey,
    };
    const response = (await getWebExtensionApi().runtime.sendMessage(
      message,
    )) as ResolvedVideoSettingsResponse | undefined;

    if (response && response.settings) {
      rememberedForVideo = Boolean(response.rememberedForVideo);
      // Fase 10: repetição lembrada volta junto (só se ainda for a mesma música)
      if (response.rememberedForVideo && videoKey === latestSnapshot.videoKey) {
        loopController.setLoop(response.loop ?? EMPTY_LOOP_STATE);
      }
      updateLastActivePreset(response.settings);
      mediaController.applySettings(response.settings);
      if (mediaController.getStatus().audioContextState === 'suspended') {
        registerGestureResume();
      }
      syncOverlay();
    }
  } catch {
    // Extensao recarregada ou worker dormindo momentaneamente
  }
}

const sessionObserver = new YouTubeSessionObserver({
  onPageMutation: () => floatingOverlay.ensureAttached(),
  onStateChange(snapshot) {
    const videoKeyChanged = snapshot.videoKey !== lastResolvedVideoKey;
    latestSnapshot = snapshot;

    mediaController.attachTarget(snapshot.videoElement);
    mediaController.setAdPlaying(snapshot.adPlaying);
    loopController.attachTarget(snapshot.videoElement);
    loopController.setAdPlaying(snapshot.adPlaying);
    if (videoKeyChanged) {
      // o YouTube reaproveita o mesmo <video>: o trecho da música anterior não vale aqui
      loopController.setLoop(EMPTY_LOOP_STATE);
    }
    syncOverlay();

    if (videoKeyChanged) {
      lastResolvedVideoKey = snapshot.videoKey;
      void resolveAndApplyForTrack(snapshot.videoKey);
    }
  },
});

const contentWin = window as Window & { __SLOWCORE_CONTENT_MOUNTED__?: boolean };

if (!contentWin.__SLOWCORE_CONTENT_MOUNTED__) {
  contentWin.__SLOWCORE_CONTENT_MOUNTED__ = true;

  getWebExtensionApi().runtime.onMessage.addListener(
    (message: ContentMessage, _sender, sendResponse) => {
      switch (message.type) {
        case 'GET_TAB_STATUS': {
          sessionObserver.refresh();
          syncOverlay();
          sendResponse(buildTabStatus());
          return false;
        }

        case 'APPLY_SETTINGS': {
          if (typeof message.rememberedForVideo === 'boolean') {
            rememberedForVideo = message.rememberedForVideo;
          }
          updateLastActivePreset(message.settings);
          mediaController.applySettings(message.settings);
          if (mediaController.getStatus().audioContextState === 'suspended') {
            registerGestureResume();
          }
          syncOverlay();
          sendResponse(buildTabStatus());
          return false;
        }

        case 'TOGGLE_EFFECT': {
          const current = mediaController.getStatus().settings;
          const next = computeToggledSettings(
            current,
            lastActivePresetId,
            lastActiveAmbienceId,
            lastActiveSecondAmbienceId,
          );
          updateLastActivePreset(next);
          mediaController.applySettings(next);
          if (mediaController.getStatus().audioContextState === 'suspended') {
            registerGestureResume();
          }
          syncOverlay();
          sendResponse(buildTabStatus());
          return false;
        }

        case 'SET_LOOP': {
          loopController.setLoop(message.loop);
          syncOverlay();
          sendResponse(buildTabStatus());
          return false;
        }

        case 'MARK_LOOP_POINT': {
          loopController.markPoint(message.point);
          syncOverlay();
          sendResponse(buildTabStatus());
          return false;
        }
      }
    },
  );

  window.addEventListener('resize', syncOverlay, { passive: true });
  sessionObserver.start();
  syncOverlay();
  void resolveAndApplyForTrack(latestSnapshot.videoKey);
}
