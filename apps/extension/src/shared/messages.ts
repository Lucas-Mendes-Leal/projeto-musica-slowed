import type { AudioSettings, CustomPreset, PresetId } from '@slowcore/audio-presets';
import type { DrmRestrictedInfo, SitePermissionRequest } from './siteSupport.js';

export type SupportedPlatform =
  | 'youtube'
  | 'youtube-mobile'
  | 'youtube-music'
  | 'soundcloud'
  | 'bandcamp'
  | 'html5';

export const COMMAND_TOGGLE_EFFECT = 'toggle-effect';
export const COMMAND_CYCLE_QUICK_PRESET = 'cycle-quick-preset';

export interface OptionalSiteStatus extends SitePermissionRequest {
  readonly granted: boolean;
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
  readonly tabUrl?: string | null;
  readonly drmRestricted?: DrmRestrictedInfo | null;
  readonly optionalSite?: OptionalSiteStatus | null;
}

export interface RememberedVideoEntry {
  readonly videoKey: string;
  readonly title?: string;
  readonly settings: AudioSettings;
  readonly updatedAt: number;
}

export interface ExtensionStorageState {
  readonly activeSettings: AudioSettings;
  readonly lastActivePresetId: Exclude<PresetId, 'normal'>;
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
  | { readonly type: 'TOGGLE_EFFECT' };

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
    }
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
  | { readonly type: 'OPEN_LOCAL_STUDIO' };

export interface ActionOkResponse {
  readonly ok: true;
}

export interface ResolvedVideoSettingsResponse {
  readonly settings: AudioSettings;
  readonly rememberedForVideo: boolean;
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
