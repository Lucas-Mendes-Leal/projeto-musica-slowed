/**
 * Fase 10 — "Repetir música" e "Repetir trecho".
 * Funções puras usadas pela extensão (YouTube / YouTube Music), pela gaveta do celular
 * e pelo Arquivo Local. Tempos sempre em segundos da música original.
 */

export interface LoopSection {
  readonly start: number;
  readonly end: number;
}

export interface LoopState {
  /** Ao acabar, a música recomeça do zero (sem pular para o próximo vídeo). */
  readonly repeatTrack: boolean;
  /** Trecho marcado (ex.: 0:10 – 0:30); `null` quando nada foi marcado. */
  readonly section: LoopSection | null;
  /** O trecho só repete quando está ligado; marcado e desligado, ele fica guardado. */
  readonly sectionActive: boolean;
}

export type LoopPoint = 'start' | 'end';

export const EMPTY_LOOP_STATE: LoopState = Object.freeze({
  repeatTrack: false,
  section: null,
  sectionActive: false,
});

/** Trecho mínimo: menos que isso vira um "gaguejo" e não uma repetição. */
export const MIN_SECTION_SECONDS = 1;

/** Folga antes do fim do trecho: o relógio do player anda aos saltos. */
export const SECTION_END_MARGIN_SECONDS = 0.05;

function isFiniteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

function knownDuration(duration: number | undefined): number | null {
  return isFiniteNumber(duration) && duration > 0 ? duration : null;
}

/**
 * Arruma um trecho digitado ou marcado: troca início e fim se vierem invertidos, mantém
 * dentro da música e garante pelo menos 1 s. Devolve `null` se não der para formar um trecho.
 */
export function normalizeSection(
  start: number,
  end: number,
  duration?: number,
): LoopSection | null {
  if (!isFiniteNumber(start) || !isFiniteNumber(end)) {
    return null;
  }
  const total = knownDuration(duration);
  if (total !== null && total < MIN_SECTION_SECONDS) {
    return null;
  }

  let a = Math.min(start, end);
  let b = Math.max(start, end);
  a = Math.max(0, a);
  b = Math.max(0, b);
  if (total !== null) {
    a = Math.min(a, total);
    b = Math.min(b, total);
  }

  if (b - a < MIN_SECTION_SECONDS) {
    b = a + MIN_SECTION_SECONDS;
    if (total !== null && b > total) {
      b = total;
      a = Math.max(0, total - MIN_SECTION_SECONDS);
    }
  }

  return { start: roundMs(a), end: roundMs(b) };
}

function roundMs(value: number): number {
  return Math.round(value * 1000) / 1000;
}

/**
 * Hora de voltar ao início do trecho? Sim quando a música chegou no fim do trecho
 * (ou passou dele, por exemplo arrastando a barra). Antes do início, toca normal.
 */
export function shouldJumpToSectionStart(
  currentTime: number,
  section: LoopSection | null,
): boolean {
  if (!section || !isFiniteNumber(currentTime)) {
    return false;
  }
  return currentTime >= section.end - SECTION_END_MARGIN_SECONDS;
}

/** O tempo está fora do trecho (antes do início ou depois do fim)? */
export function isOutsideSection(currentTime: number, section: LoopSection | null): boolean {
  if (!section || !isFiniteNumber(currentTime)) {
    return false;
  }
  return currentTime < section.start || shouldJumpToSectionStart(currentTime, section);
}

/**
 * Marca o início ou o fim do trecho com o tempo atual da música.
 * - Marcar o início sem fim (ou depois do fim antigo) leva o fim para o final da música.
 * - Marcar o fim sem início usa o começo da música e liga a repetição do trecho.
 */
export function applyLoopPoint(
  state: LoopState,
  point: LoopPoint,
  time: number,
  duration?: number,
): LoopState {
  if (!isFiniteNumber(time)) {
    return state;
  }
  const total = knownDuration(duration);
  const current = state.section;

  if (point === 'start') {
    const fallbackEnd = total ?? time + MIN_SECTION_SECONDS;
    const end = current && current.end > time ? current.end : fallbackEnd;
    const section = normalizeSection(time, end, duration);
    return section ? { ...state, section } : state;
  }

  const start = current ? current.start : 0;
  const section = normalizeSection(start, time, duration);
  return section ? { ...state, section, sectionActive: true } : state;
}

/** Texto que o campo de início/fim mostra para o trecho atual ("" sem trecho). */
export function formatSectionPoint(state: LoopState, point: LoopPoint): string {
  if (!state.section) return '';
  return formatClock(point === 'start' ? state.section.start : state.section.end);
}

/** Resumo do botão "Trecho": "Escolher", "0:10–0:30 · ligado" ou "0:10–0:30 · desligado". */
export function formatSectionSummary(state: LoopState): string {
  if (!state.section) return 'Escolher';
  const range = `${formatSectionPoint(state, 'start')}–${formatSectionPoint(state, 'end')}`;
  return state.sectionActive ? `${range} · ligado` : `${range} · desligado`;
}

/**
 * A pessoa digitou um tempo no campo de início ou fim. Devolve o estado novo, ou `null`
 * quando não há nada a mudar (texto igual, vazio ou inválido) e o campo deve voltar ao valor
 * de antes. Digitar não liga a repetição sozinho; só "Marcar fim" e o botão ligam.
 */
export function applyTypedLoopTime(
  state: LoopState,
  point: LoopPoint,
  text: string,
  duration?: number,
): LoopState | null {
  const trimmed = text.trim();
  // o campo mostra só segundos inteiros: sem mudança, não arredonda o que foi marcado
  if (trimmed === '' || trimmed === formatSectionPoint(state, point)) {
    return null;
  }
  const seconds = parseClock(trimmed);
  if (seconds === null) {
    return null;
  }
  const next = applyLoopPoint(state, point, seconds, duration);
  if (
    next.section?.start === state.section?.start &&
    next.section?.end === state.section?.end
  ) {
    return null;
  }
  return { ...next, sectionActive: state.sectionActive && next.section !== null };
}

/** 65.4 → "1:05"; 3725 → "1:02:05". Valores inválidos viram "0:00". */
export function formatClock(seconds: number): string {
  const total = isFiniteNumber(seconds) && seconds > 0 ? Math.floor(seconds) : 0;
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const ss = String(s).padStart(2, '0');
  if (h > 0) {
    return `${h}:${String(m).padStart(2, '0')}:${ss}`;
  }
  return `${m}:${ss}`;
}

/**
 * Lê o que a pessoa digitou: "65", "1:05", "1:05,5", "1:02:05".
 * Devolve `null` se não for um tempo válido.
 */
export function parseClock(text: string): number | null {
  const cleaned = text.trim().replace(',', '.');
  if (cleaned === '') {
    return null;
  }
  const parts = cleaned.split(':');
  if (parts.length > 3) {
    return null;
  }
  let total = 0;
  for (let i = 0; i < parts.length; i += 1) {
    const part = parts[i] ?? '';
    const isLast = i === parts.length - 1;
    const pattern = isLast ? /^\d+(\.\d+)?$/ : /^\d+$/;
    if (!pattern.test(part)) {
      return null;
    }
    const value = Number(part);
    if (i > 0 && value >= 60) {
      return null;
    }
    total = total * 60 + value;
  }
  return Number.isFinite(total) ? total : null;
}

/** Valida o que veio do armazenamento ou de uma mensagem; qualquer coisa estranha vira "desligado". */
export function sanitizeLoopState(raw: unknown): LoopState {
  if (!raw || typeof raw !== 'object') {
    return EMPTY_LOOP_STATE;
  }
  const candidate = raw as Record<string, unknown>;
  const repeatTrack = candidate.repeatTrack === true;

  let section: LoopSection | null = null;
  const rawSection = candidate.section;
  if (rawSection && typeof rawSection === 'object') {
    const { start, end } = rawSection as Record<string, unknown>;
    if (isFiniteNumber(start) && isFiniteNumber(end)) {
      section = normalizeSection(start, end);
    }
  }

  const sectionActive = section !== null && candidate.sectionActive === true;
  return { repeatTrack, section, sectionActive };
}

/**
 * O que guardar no "Lembrar música": só quando há algo (repetir ligado ou trecho marcado).
 * Devolve `undefined` para não gravar estado vazio.
 */
export function loopForStorage(raw: unknown): LoopState | undefined {
  const state = sanitizeLoopState(raw);
  return state.repeatTrack || state.section !== null ? state : undefined;
}

/** Algo para repetir está ligado (música inteira ou trecho)? */
export function isLoopEngaged(state: LoopState): boolean {
  return state.repeatTrack || (state.sectionActive && state.section !== null);
}

export function loopStatesEqual(a: LoopState, b: LoopState): boolean {
  return (
    a.repeatTrack === b.repeatTrack &&
    a.sectionActive === b.sectionActive &&
    a.section?.start === b.section?.start &&
    a.section?.end === b.section?.end
  );
}
