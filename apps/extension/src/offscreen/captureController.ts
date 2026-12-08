import { clampAudioSettings, getPresetById, type AudioSettings } from '@slowcore/audio-presets';
import { AudioGraphController } from '../audio/audioGraph.js';
import type { OffscreenStatusResponse } from '../shared/messages.js';

export interface OffscreenAudioTrackLike {
  stop(): void;
  addEventListener?(type: 'ended', listener: () => void): void;
  removeEventListener?(type: 'ended', listener: () => void): void;
}

export interface OffscreenMediaStreamLike {
  getAudioTracks(): OffscreenAudioTrackLike[];
  getTracks(): OffscreenAudioTrackLike[];
}

export interface OffscreenAudioContextLike extends BaseAudioContext {
  readonly state: AudioContextState;
  resume(): Promise<void>;
  close?(): Promise<void>;
  createMediaStreamSource(stream: MediaStream): MediaStreamAudioSourceNode;
}

export interface OffscreenCaptureControllerDeps {
  readonly getTabAudioStream?: (streamId: string) => Promise<OffscreenMediaStreamLike>;
  readonly createAudioContext?: () => OffscreenAudioContextLike;
  readonly onCaptureEnded?: (tabId: number) => void | Promise<void>;
}

interface CaptureSession {
  readonly tabId: number;
  readonly stream: OffscreenMediaStreamLike;
  readonly context: OffscreenAudioContextLike;
  readonly sourceNode: MediaStreamAudioSourceNode;
  readonly graphController: AudioGraphController;
  readonly cleanups: Array<() => void>;
}

async function defaultGetTabAudioStream(
  streamId: string,
): Promise<OffscreenMediaStreamLike> {
  if (
    typeof navigator === 'undefined' ||
    !navigator.mediaDevices ||
    typeof navigator.mediaDevices.getUserMedia !== 'function'
  ) {
    throw new Error('Captura de mídia indisponível no documento offscreen.');
  }

  const constraints = {
    audio: {
      mandatory: {
        chromeMediaSource: 'tab',
        chromeMediaSourceId: streamId,
      },
    },
    video: false,
  } as unknown as MediaStreamConstraints;

  return (await navigator.mediaDevices.getUserMedia(
    constraints,
  )) as unknown as OffscreenMediaStreamLike;
}

function defaultCreateAudioContext(): OffscreenAudioContextLike {
  return new AudioContext() as unknown as OffscreenAudioContextLike;
}

export class OffscreenCaptureController {
  private readonly getTabAudioStream: (
    streamId: string,
  ) => Promise<OffscreenMediaStreamLike>;
  private readonly createAudioContext: () => OffscreenAudioContextLike;
  private readonly onCaptureEnded?: (tabId: number) => void | Promise<void>;

  private session: CaptureSession | null = null;
  private currentSettings: AudioSettings = getPresetById('normal').settings;

  constructor(deps: OffscreenCaptureControllerDeps = {}) {
    this.getTabAudioStream = deps.getTabAudioStream ?? defaultGetTabAudioStream;
    this.createAudioContext = deps.createAudioContext ?? defaultCreateAudioContext;
    this.onCaptureEnded = deps.onCaptureEnded;
  }

  async startCapture(
    tabId: number,
    streamId: string,
    rawSettings: Partial<AudioSettings>,
  ): Promise<OffscreenStatusResponse> {
    await this.stopCapture();

    const settings = clampAudioSettings(rawSettings);
    this.currentSettings = settings;

    const stream = await this.getTabAudioStream(streamId);
    const audioTracks = stream.getAudioTracks();
    if (audioTracks.length === 0) {
      for (const track of stream.getTracks()) {
        try {
          track.stop();
        } catch {
          // Ignora falha ao parar track vazia
        }
      }
      throw new Error('Nenhuma faixa de áudio encontrada na captura da aba.');
    }

    const context = this.createAudioContext();
    if (context.state === 'suspended') {
      await context.resume().catch(() => undefined);
    }

    const sourceNode = context.createMediaStreamSource(stream as unknown as MediaStream);
    const graphController = new AudioGraphController(
      context,
      sourceNode,
      context.destination,
      settings,
    );

    const session: CaptureSession = {
      tabId,
      stream,
      context,
      sourceNode,
      graphController,
      cleanups: [],
    };
    this.session = session;

    for (const track of audioTracks) {
      if (typeof track.addEventListener !== 'function') {
        continue;
      }
      const handleEnded = () => {
        if (this.session !== session) {
          return;
        }
        void this.stopCapture().finally(() => {
          void this.onCaptureEnded?.(tabId);
        });
      };
      track.addEventListener('ended', handleEnded);
      session.cleanups.push(() => {
        track.removeEventListener?.('ended', handleEnded);
      });
    }

    return this.getStatus();
  }

  applySettings(rawSettings: Partial<AudioSettings>): OffscreenStatusResponse {
    const settings = clampAudioSettings(rawSettings);
    this.currentSettings = settings;

    if (this.session) {
      this.session.graphController.applySettings(settings);
      if (this.session.context.state === 'suspended') {
        void this.session.context.resume().catch(() => undefined);
      }
    }

    return this.getStatus();
  }

  async stopCapture(): Promise<OffscreenStatusResponse> {
    const active = this.session;
    this.session = null;

    if (active) {
      for (const cleanup of active.cleanups) {
        try {
          cleanup();
        } catch {
          // Ignora erro ao remover listener
        }
      }

      active.graphController.dispose();

      try {
        active.sourceNode.disconnect();
      } catch {
        // Ignora caso ja desconectado
      }

      for (const track of active.stream.getTracks()) {
        try {
          track.stop();
        } catch {
          // Ignora erro ao encerrar track
        }
      }

      if (typeof active.context.close === 'function') {
        await active.context.close().catch(() => undefined);
      }
    }

    return this.getStatus();
  }

  getStatus(): OffscreenStatusResponse {
    if (!this.session) {
      return {
        active: false,
        tabId: null,
        audioContextState: 'uninitialized',
        settings: { ...this.currentSettings },
      };
    }

    return {
      active: true,
      tabId: this.session.tabId,
      audioContextState: this.session.context.state,
      settings: this.session.graphController.getSettings(),
    };
  }
}
