import type {
  AmbiencePresetId,
  AudioSettings,
  CustomPreset,
  PresetId,
} from '@slowcore/audio-presets';
import type { DrmRestrictedInfo, SitePermissionRequest } from './siteSupport.js';
import type { LoopPoint, LoopState } from './loopRange.js';

export type SupportedPlatform =
  | 'youtube'
  | 'youtube-mobile'
  | 'youtube-music'
  | 'soundcloud'
  | 'bandcamp'
  | 'html5'
  | 'tab-capture';

export const COMMAND_TOGGLE_EFFECT = 'toggle-effect';
export const COMMAND_CYCLE_QUICK_PRESET = 'cycle-quick-preset';

export interface OptionalSiteStatus extends SitePermissionRequest {
  readonly granted: boolean;
}

export interface TabCaptureInfo {
  readonly active: boolean;
  readonly available: boolean;
  readonly tabId: number | null;
  readonly speedControlActive: boolean;
  readonly trackedMediaCount: number;
  readonly serviceLabel: string | null;
}

export interface TabMediaStatus {
  readonly supported: boolean;
  readonly platform: SupportedPlatform | null;
  readonly videoKey: string | null;
  readonly trackTitle: string | null;
  readonly hasVideoElement: boolean;
  readonly adPlaying: boolean;
  readonly audioContextState: AudioContextState | 'uninitialized';
  readonly rememberedForVideo: boolean;
  readonly settings: AudioSettings;
  /** Etapa 10.9: neste site só velocidade e tom funcionam (o som não é liberado para efeitos). */
  readonly effectsLimited?: boolean;
  readonly tabUrl?: string | null;
  readonly drmRestricted?: DrmRestrictedInfo | null;
  readonly optionalSite?: OptionalSiteStatus | null;
  readonly tabCapture?: TabCaptureInfo | null;
  /** Fase 10: "Repetir música" / "Repetir trecho" desta aba. */
  readonly loop?: LoopState | null;
  /** Fase 10: tempo atual e duração (s) do vídeo, para os campos do trecho. */
  readonly currentTime?: number | null;
  readonly duration?: number | null;
}

export interface RememberedVideoEntry {
  readonly videoKey: string;
  readonly title?: string;
  readonly settings: AudioSettings;
  readonly updatedAt: number;
  /** Fase 10: repetição lembrada junto (fora de `settings` para não misturar com presets). */
  readonly loop?: LoopState;
}

export interface ExtensionStorageState {
  readonly activeSettings: AudioSettings;
  readonly lastActivePresetId: Exclude<PresetId, 'normal'>;
  /** Fase 6: ambiente da última mistura ligada (volta junto no atalho Ligar). */
  readonly lastActiveAmbienceId?: AmbiencePresetId | null;
  /** Fase 7: segundo ambiente da última mistura ligada (atalho Ligar). */
  readonly lastActiveSecondAmbienceId?: AmbiencePresetId | null;
  readonly activeCustomPresetId?: string | null;
  readonly perVideoSettings: Record<string, RememberedVideoEntry>;
  readonly customPresets: CustomPreset[];
}

export type ContentMessage =
  | { readonly type: 'GET_TAB_STATUS' }
  | {
      readonly type: 'APPLY_SETTINGS';
      readonly settings: AudioSettings;
      readonly rememberedForVideo?: boolean;
    }
  | { readonly type: 'TOGGLE_EFFECT' }
  | { readonly type: 'SET_LOOP'; readonly loop: LoopState }
  | { readonly type: 'MARK_LOOP_POINT'; readonly point: LoopPoint };

export type BackgroundMessage =
  | { readonly type: 'GET_STATE' }
  | {
      readonly type: 'SET_GLOBAL_SETTINGS';
      readonly settings: Partial<AudioSettings>;
      readonly activeCustomPresetId?: string | null;
    }
  | { readonly type: 'TOGGLE_ACTIVE_TAB' }
  | { readonly type: 'CYCLE_QUICK_PRESET' }
  | {
      readonly type: 'REMEMBER_FOR_VIDEO';
      readonly videoKey: string;
      readonly settings: Partial<AudioSettings>;
      readonly title?: string;
      /** Repetição a lembrar junto; sem o campo, mantém a que já estava lembrada. */
      readonly loop?: LoopState;
    }
  | {
      readonly type: 'REMEMBER_LOOP_FOR_VIDEO';
      readonly videoKey: string;
      readonly loop: LoopState;
    }
  | { readonly type: 'SET_TAB_LOOP'; readonly loop: LoopState }
  | { readonly type: 'MARK_TAB_LOOP_POINT'; readonly point: LoopPoint }
  | {
      readonly type: 'FORGET_FOR_VIDEO';
      readonly videoKey: string;
    }
  | {
      readonly type: 'SAVE_CUSTOM_PRESET';
      readonly preset: CustomPreset;
    }
  | {
      readonly type: 'DELETE_CUSTOM_PRESET';
      readonly id: string;
    }
  | {
      readonly type: 'IMPORT_CUSTOM_PRESETS';
      readonly rawJson: string;
    }
  | {
      readonly type: 'RESOLVE_VIDEO_SETTINGS';
      readonly videoKey: string | null;
    }
  | {
      readonly type: 'ACTIVATE_OPTIONAL_SITE';
      readonly origins: readonly string[];
    }
  | { readonly type: 'SYNC_OPTIONAL_SITES' }
  | { readonly type: 'OPEN_LOCAL_STUDIO' }
  | {
      readonly type: 'START_TAB_CAPTURE';
      readonly tabId?: number;
      readonly streamId?: string;
    }
  | { readonly type: 'STOP_TAB_CAPTURE' }
  | { readonly type: 'TAB_CAPTURE_ENDED'; readonly tabId: number };

export type OffscreenMessage =
  | {
      readonly target: 'offscreen';
      readonly type: 'OFFSCREEN_START_CAPTURE';
      readonly tabId: number;
      readonly streamId: string;
      readonly settings: AudioSettings;
    }
  | {
      readonly target: 'offscreen';
      readonly type: 'OFFSCREEN_APPLY_SETTINGS';
      readonly settings: AudioSettings;
    }
  | {
      readonly target: 'offscreen';
      readonly type: 'OFFSCREEN_STOP_CAPTURE';
    }
  | {
      readonly target: 'offscreen';
      readonly type: 'OFFSCREEN_GET_STATUS';
    };

export interface OffscreenStatusResponse {
  readonly active: boolean;
  readonly tabId: number | null;
  readonly audioContextState: AudioContextState | 'uninitialized';
  readonly settings: AudioSettings;
}

export interface OffscreenErrorResponse {
  readonly error: string;
}

export type OffscreenResponse = OffscreenStatusResponse | OffscreenErrorResponse;

export interface ActionOkResponse {
  readonly ok: true;
}

export interface ResolvedVideoSettingsResponse {
  readonly settings: AudioSettings;
  readonly rememberedForVideo: boolean;
  /** Fase 10: repetição lembrada para esta música (só quando `rememberedForVideo`). */
  readonly loop?: LoopState;
}

export interface StateAndTabResponse {
  readonly state: ExtensionStorageState;
  readonly tabStatus: TabMediaStatus;
}

export interface StateOnlyResponse {
  readonly state: ExtensionStorageState;
}

export interface ImportPresetsResponse {
  readonly state: ExtensionStorageState;
  readonly importedCount: number;
}

export interface ErrorResponse {
  readonly error: string;
}

export type BackgroundResponse =
  | StateAndTabResponse
  | StateOnlyResponse
  | ImportPresetsResponse
  | ResolvedVideoSettingsResponse
  | ActionOkResponse
  | ErrorResponse;
