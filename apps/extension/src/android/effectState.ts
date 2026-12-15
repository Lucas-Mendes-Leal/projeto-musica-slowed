import {
  AMBIENCE_PRESET_IDS,
  getAmbienceChipStatus,
  getCustomSelectedAmbiences,
  getSelectedAmbiences,
  type AmbiencePresetId,
  type AudioSettings,
  type PresetId,
} from '@slowcore/audio-presets';
import { ambiencesWithoutSpeed, canMixAmbiences } from '../shared/presetSelection.js';
import { LIMITED_EFFECTS_NOTICE } from '../shared/siteSupport.js';

/** Personalizado salvo que não é de velocidade: não recebe ambiente. */
export const MIX_REQUIRES_SPEED_REASON =
  'Este personalizado não aceita ambiente. Escolha Normal ou uma velocidade.';

export interface EffectStateOptions {
  readonly effectsLimited?: boolean;
  readonly customBase?: AudioSettings | null;
}

/**
 * Fase 11 (Etapa 11.1): resumo do efeito atual da página para a Bolha Flutuante
 * (velocidade/preset atual, ambientes ligados e ambientes bloqueados com motivo).
 */
export interface EffectStateSnapshot {
  readonly presetId: PresetId;
  readonly enabled: boolean;
  readonly speed: number;
  readonly ambiences: readonly AmbiencePresetId[];
  readonly blockedAmbiences: Readonly<Record<string, string>>;
  readonly effectsLimited: boolean;
}

/** Monta o retrato do efeito atual usando as mesmas regras de mistura de `@slowcore/audio-presets`. */
export function buildEffectState(
  settings: AudioSettings,
  options: EffectStateOptions = {},
): EffectStateSnapshot {
  const effectsLimited = Boolean(options.effectsLimited);
  const customBase = options.customBase ?? null;
  const enabled = Boolean(settings.enabled);
  const withoutSpeed = effectsLimited ? [] : ambiencesWithoutSpeed(settings);
  // Só ambientes (sem velocidade) aparecem como Normal + os ambientes marcados
  const presetId: PresetId = enabled && withoutSpeed.length === 0 ? settings.presetId : 'normal';
  const speed = !enabled
    ? 1
    : Number.isFinite(settings.speed) && settings.speed > 0
      ? Math.round(settings.speed * 100) / 100
      : 1;

  const ambiences: AmbiencePresetId[] =
    effectsLimited || !enabled
      ? []
      : withoutSpeed.length > 0
        ? withoutSpeed
        : settings.presetId === 'custom'
        ? customBase
          ? (getCustomSelectedAmbiences(settings, customBase) ?? [])
          : []
        : getSelectedAmbiences(settings);

  const blockedAmbiences: Record<string, string> = {};
  if (effectsLimited) {
    for (const id of AMBIENCE_PRESET_IDS) {
      blockedAmbiences[id] = LIMITED_EFFECTS_NOTICE;
    }
  } else if (settings.enabled && settings.presetId === 'custom' && !canMixAmbiences(settings, customBase)) {
    for (const id of AMBIENCE_PRESET_IDS) {
      blockedAmbiences[id] = MIX_REQUIRES_SPEED_REASON;
    }
  } else {
    for (const id of AMBIENCE_PRESET_IDS) {
      const chip = getAmbienceChipStatus(ambiences, id);
      if (chip.disabled && chip.reason) {
        blockedAmbiences[id] = chip.reason;
      }
    }
  }

  return {
    presetId,
    enabled,
    speed,
    ambiences,
    blockedAmbiences,
    effectsLimited,
  };
}

export function serializeEffectState(snapshot: EffectStateSnapshot): string {
  return JSON.stringify(snapshot);
}

/** Evita reenviar o mesmo JSON de efeito quando nada mudou, mas permite reenvio ao retomar a reprodução. */
export function createEffectStateReporter(send: (json: string) => void): {
  report(settings: AudioSettings, options?: EffectStateOptions): string;
  resend(): void;
} {
  let lastJson: string | null = null;

  return {
    report(settings, options) {
      const json = serializeEffectState(buildEffectState(settings, options));
      if (json !== lastJson) {
        lastJson = json;
        send(json);
      }
      return json;
    },
    resend() {
      if (lastJson !== null) {
        send(lastJson);
      }
    },
  };
}
