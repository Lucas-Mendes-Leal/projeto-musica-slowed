import { computeToggledSettings } from '../background/storage.js';
import type {
  BackgroundMessage,
  ContentMessage,
  ResolvedVideoSettingsResponse,
  TabMediaStatus,
} from '../shared/messages.js';
import { MediaController } from './mediaController.js';
import {
  YouTubeSessionObserver,
  type YouTubeSessionSnapshot,
} from './youtubeObserver.js';

const mediaController = new MediaController();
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
let gestureHooked = false;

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
  };
}

async function resolveAndApplyForTrack(videoKey: string | null): Promise<void> {
  try {
    const message: BackgroundMessage = {
      type: 'RESOLVE_VIDEO_SETTINGS',
      videoKey,
    };
    const response = (await chrome.runtime.sendMessage(
      message,
    )) as ResolvedVideoSettingsResponse | undefined;

    if (response && response.settings) {
      rememberedForVideo = Boolean(response.rememberedForVideo);
      mediaController.applySettings(response.settings);
      if (mediaController.getStatus().audioContextState === 'suspended') {
        registerGestureResume();
      }
    }
  } catch {
    // Extensao recarregada ou worker dormindo momentaneamente
  }
}

const sessionObserver = new YouTubeSessionObserver({
  onStateChange(snapshot) {
    const videoKeyChanged = snapshot.videoKey !== lastResolvedVideoKey;
    latestSnapshot = snapshot;

    mediaController.attachTarget(snapshot.videoElement);
    mediaController.setAdPlaying(snapshot.adPlaying);

    if (videoKeyChanged) {
      lastResolvedVideoKey = snapshot.videoKey;
      void resolveAndApplyForTrack(snapshot.videoKey);
    }
  },
});

chrome.runtime.onMessage.addListener(
  (message: ContentMessage, _sender, sendResponse) => {
    switch (message.type) {
      case 'GET_TAB_STATUS': {
        sessionObserver.refresh();
        sendResponse(buildTabStatus());
        return false;
      }

      case 'APPLY_SETTINGS': {
        if (typeof message.rememberedForVideo === 'boolean') {
          rememberedForVideo = message.rememberedForVideo;
        }
        mediaController.applySettings(message.settings);
        if (mediaController.getStatus().audioContextState === 'suspended') {
          registerGestureResume();
        }
        sendResponse(buildTabStatus());
        return false;
      }

      case 'TOGGLE_EFFECT': {
        const current = mediaController.getStatus().settings;
        const next = computeToggledSettings(current, 'slowed-reverb');
        mediaController.applySettings(next);
        if (mediaController.getStatus().audioContextState === 'suspended') {
          registerGestureResume();
        }
        sendResponse(buildTabStatus());
        return false;
      }
    }
  },
);

sessionObserver.start();
void resolveAndApplyForTrack(latestSnapshot.videoKey);
