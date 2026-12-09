import {
  combinePresets,
  getPresetById,
  isAmbiencePresetId,
  isOfficialPresetId,
  isSpeedPresetId,
  type AudioSettings,
} from '@slowcore/audio-presets';
import type { SlowCoreAndroidBridge } from './androidBridge.js';

/** Pedido da Bolha Flutuante para tocar a música no player do SlowCore (Etapa 5C.1). */
export interface HandoffRequest {
  settings: AudioSettings;
  /** Na página de busca, tocar sozinho o primeiro resultado. */
  autoplayFirstResult: boolean;
  /** Continuar deste ponto (s) se a duração do vídeo bater com expectedDurationSec. */
  resumeAtSec: number | null;
  expectedDurationSec: number | null;
}

function positiveNumber(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : null;
}

/**
 * Lê (uma única vez) o pedido guardado pelo app quando a Bolha abre a música no SlowCore.
 * Só aceita presets oficiais diferentes de "normal"; qualquer outro valor é ignorado.
 */
export function consumeHandoff(
  bridge: SlowCoreAndroidBridge | null,
  pageUrl: string = typeof location === 'undefined' ? '' : location.href,
): HandoffRequest | null {
  if (!bridge || typeof bridge.consumePendingHandoff !== 'function') {
    return null;
  }
  let parsed: unknown;
  try {
    const raw = bridge.consumePendingHandoff(pageUrl);
    if (typeof raw !== 'string' || raw.trim() === '') {
      return null;
    }
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== 'object') {
    return null;
  }
  const data = parsed as Record<string, unknown>;
  const presetId = typeof data.presetId === 'string' ? data.presetId.trim() : '';
  if (presetId === '' || presetId === 'normal' || !isOfficialPresetId(presetId)) {
    return null;
  }
  const resumeAtMs = positiveNumber(data.resumeAtMs);
  const expectedDurationMs = positiveNumber(data.expectedDurationMs);
  const canResume = resumeAtMs !== null && expectedDurationMs !== null && resumeAtMs < expectedDurationMs;
  // Etapa 6.5: ambiente escolhido na Bolha (ex.: Debaixo d'Água) vai junto com a velocidade.
  // Fase 8: até 2; par que não combina fica só com o primeiro (regra do pacote).
  const ambienceId = data.ambienceId;
  const secondAmbienceId = isAmbiencePresetId(data.secondAmbienceId) ? data.secondAmbienceId : null;
  const settings =
    isSpeedPresetId(presetId) && isAmbiencePresetId(ambienceId)
      ? combinePresets(presetId, ambienceId, secondAmbienceId)
      : getPresetById(presetId).settings;
  return {
    settings: { ...settings, enabled: true },
    autoplayFirstResult: data.autoplayFirstResult === true,
    resumeAtSec: canResume ? resumeAtMs / 1000 : null,
    expectedDurationSec: canResume ? expectedDurationMs / 1000 : null,
  };
}

/** Containers de anúncio/Shorts que nunca devem ser tocados automaticamente. */
const SKIPPED_CONTAINERS = [
  'ytm-promoted-sparkles-web-renderer',
  'ytm-promoted-video-renderer',
  'ytm-ad-slot-renderer',
  'ytm-companion-ad-renderer',
  'ytm-reel-shelf-renderer',
  'ytm-shorts-lockup-view-model',
].join(', ');

/** Primeiro resultado da página de busca do YouTube Music (/search) ou do YouTube (/results). */
export function findFirstResultLink(doc: Document, loc: Pick<Location, 'hostname' | 'pathname'>): HTMLAnchorElement | null {
  if (loc.hostname === 'music.youtube.com' && loc.pathname === '/search') {
    return doc.querySelector<HTMLAnchorElement>('ytmusic-tabbed-search-results-renderer a[href*="watch?v="]');
  }
  if (loc.hostname === 'm.youtube.com' && loc.pathname === '/results') {
    const links = doc.querySelectorAll<HTMLAnchorElement>('a[href*="/watch?v="]');
    for (const link of Array.from(links)) {
      if (!link.closest(SKIPPED_CONTAINERS)) {
        return link;
      }
    }
  }
  return null;
}

/** Página de vídeo/música aberta (a navegação interna do site já aconteceu). */
function isWatchPage(loc: Pick<Location, 'pathname'>): boolean {
  return loc.pathname === '/watch';
}

/**
 * Espera a busca carregar e toca o primeiro resultado com um clique (navegação interna do site,
 * a página não recarrega). O site às vezes ainda não está pronto para o clique: confere se abriu,
 * clica de novo e, na última tentativa, abre o link direto. Desiste depois de timeoutMs e deixa
 * a busca aberta para o usuário.
 */
export function autoplayFirstResult(options: {
  doc: Document;
  loc: Pick<Location, 'hostname' | 'pathname'> & { assign?(url: string): void };
  timeoutMs?: number;
  intervalMs?: number;
  retryAfterMs?: number;
  maxClicks?: number;
}): Promise<boolean> {
  const { doc, loc, timeoutMs = 12_000, intervalMs = 400, retryAfterMs = 2_500, maxClicks = 3 } = options;
  return new Promise((resolve) => {
    const startedAt = Date.now();
    let clicks = 0;
    let lastClickAt = 0;
    const tick = (): void => {
      if (clicks > 0 && isWatchPage(loc)) {
        resolve(true);
        return;
      }
      const now = Date.now();
      const link = findFirstResultLink(doc, loc);
      if (link && (clicks === 0 || now - lastClickAt >= retryAfterMs)) {
        if (clicks >= maxClicks - 1 && typeof loc.assign === 'function') {
          loc.assign(link.href);
          resolve(true);
          return;
        }
        link.click();
        clicks += 1;
        lastClickAt = now;
      }
      if (now - startedAt >= timeoutMs) {
        resolve(false);
        return;
      }
      setTimeout(tick, intervalMs);
    };
    tick();
  });
}

/** Diferença máxima de duração (s) para considerar que é a mesma gravação. */
const DURATION_TOLERANCE_SEC = 4;

/**
 * Continua do ponto em que a música estava no outro app, mas só se a duração do vídeo bater
 * (versão diferente da faixa = começa do zero, para não cair num trecho errado).
 */
export function resumeIfSameTrack(
  video: Pick<HTMLMediaElement, 'duration' | 'currentTime'>,
  request: Pick<HandoffRequest, 'resumeAtSec' | 'expectedDurationSec'>,
): boolean {
  const { resumeAtSec, expectedDurationSec } = request;
  if (resumeAtSec === null || expectedDurationSec === null) return false;
  if (!Number.isFinite(video.duration) || video.duration <= 0) return false;
  if (Math.abs(video.duration - expectedDurationSec) > DURATION_TOLERANCE_SEC) return false;
  if (resumeAtSec >= video.duration) return false;
  video.currentTime = resumeAtSec;
  return true;
}

/** Quanto tempo esperar (anúncios incluídos) para retomar a música. */
const RESUME_WINDOW_MS = 120_000;

/**
 * Acompanha o primeiro vídeo aberto depois da Bolha e retoma a posição quando a música de verdade
 * começar: espera anúncios terminarem (sem login o YouTube Music toca um antes) e a duração ficar
 * disponível. Desiste se o usuário trocar de vídeo ou passar do tempo limite.
 */
export class HandoffResumeTracker {
  private videoKey: string | null = null;
  private done = false;
  private readonly deadline: number;

  constructor(
    private readonly request: Pick<HandoffRequest, 'resumeAtSec' | 'expectedDurationSec'>,
    private readonly now: () => number = () => Date.now(),
    windowMs = RESUME_WINDOW_MS,
  ) {
    this.deadline = now() + windowMs;
    if (request.resumeAtSec === null || request.expectedDurationSec === null) {
      this.done = true;
    }
  }

  get finished(): boolean {
    return this.done;
  }

  /** Chamar a cada mudança do player (troca de vídeo, anúncio, metadados carregados). */
  update(state: {
    videoKey: string | null;
    adPlaying: boolean;
    video: Pick<HTMLMediaElement, 'duration' | 'currentTime'> | null;
  }): boolean {
    if (this.done) return false;
    if (this.now() > this.deadline) {
      this.done = true;
      return false;
    }
    // Anúncio: ainda não é a música (nem a chave do vídeo dela, às vezes)
    if (state.adPlaying || !state.videoKey || !state.video) return false;
    if (this.videoKey === null) {
      this.videoKey = state.videoKey;
    } else if (state.videoKey !== this.videoKey) {
      this.done = true;
      return false;
    }
    if (resumeIfSameTrack(state.video, this.request)) {
      this.done = true;
      return true;
    }
    return false;
  }
}
