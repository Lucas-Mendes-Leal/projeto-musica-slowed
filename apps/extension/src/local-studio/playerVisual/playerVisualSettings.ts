/**
 * Fase 17 — escolha do visual do Player, salva no aparelho.
 *
 * Na 17.2 ainda não há tela para escolher: o padrão é `classic` (o fundo de antes). Para o teste
 * no celular, o fundo é trocado direto no armazenamento (`slowcore:player-visual:v1`).
 * A tela "Mais → Visual do Player" chega na 17.6.
 */

export const PLAYER_VISUAL_STORAGE_KEY = 'slowcore:player-visual:v1';

export const PLAYER_BACKGROUND_IDS = ['classic', 'palette'] as const;
export type PlayerBackgroundId = (typeof PLAYER_BACKGROUND_IDS)[number];

export interface PlayerVisualSettings {
  readonly background: PlayerBackgroundId;
  /**
   * Quadros por segundo dos fundos animados (5 a 30). No Android, cada quadro faz o WebView
   * redesenhar a tela inteira, então o gasto de bateria cresce quase em linha reta com este número.
   */
  readonly maxFps: number;
}

export const PLAYER_VISUAL_MIN_FPS = 5;
export const PLAYER_VISUAL_MAX_FPS = 30;

export const DEFAULT_PLAYER_VISUAL_SETTINGS: PlayerVisualSettings = { background: 'classic', maxFps: 20 };

export function sanitizePlayerVisualSettings(value: unknown): PlayerVisualSettings {
  if (!value || typeof value !== 'object') return DEFAULT_PLAYER_VISUAL_SETTINGS;
  const { background, maxFps } = value as { background?: unknown; maxFps?: unknown };
  return {
    background: PLAYER_BACKGROUND_IDS.includes(background as PlayerBackgroundId)
      ? (background as PlayerBackgroundId)
      : DEFAULT_PLAYER_VISUAL_SETTINGS.background,
    maxFps:
      typeof maxFps === 'number' && Number.isFinite(maxFps)
        ? Math.round(Math.min(PLAYER_VISUAL_MAX_FPS, Math.max(PLAYER_VISUAL_MIN_FPS, maxFps)))
        : DEFAULT_PLAYER_VISUAL_SETTINGS.maxFps,
  };
}

export function loadPlayerVisualSettings(storage: Pick<Storage, 'getItem'> | null = safeStorage()): PlayerVisualSettings {
  if (!storage) return DEFAULT_PLAYER_VISUAL_SETTINGS;
  try {
    const raw = storage.getItem(PLAYER_VISUAL_STORAGE_KEY);
    return raw ? sanitizePlayerVisualSettings(JSON.parse(raw)) : DEFAULT_PLAYER_VISUAL_SETTINGS;
  } catch {
    return DEFAULT_PLAYER_VISUAL_SETTINGS;
  }
}

export function savePlayerVisualSettings(
  settings: PlayerVisualSettings,
  storage: Pick<Storage, 'setItem'> | null = safeStorage(),
): void {
  if (!storage) return;
  try {
    storage.setItem(PLAYER_VISUAL_STORAGE_KEY, JSON.stringify(sanitizePlayerVisualSettings(settings)));
  } catch {
    // armazenamento cheio ou bloqueado: a escolha vale só até fechar o app
  }
}

function safeStorage(): Storage | null {
  try {
    return typeof window !== 'undefined' ? window.localStorage : null;
  } catch {
    return null;
  }
}
