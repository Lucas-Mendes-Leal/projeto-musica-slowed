/**
 * Utilitários compartilhados de formatação de texto, duração e capas.
 * Mantido propositalmente livre de dependências React/DOM para preservar o
 * tree-shaking e a divisão de chunks lazy do Estúdio Local.
 */

export const AUDIO_EXTENSION_REGEX = /\.[A-Za-z0-9]{2,5}$/;
export const KNOWN_AUDIO_EXTENSION_REGEX =
  /\.(mp3|wav|flac|ogg|oga|m4a|aac|opus|webm)$/i;

/** Remove a extensão de áudio no final do nome de arquivo, preservando fallback. */
export function stripAudioExtension(name: string): string {
  return name.replace(AUDIO_EXTENSION_REGEX, '') || name;
}

/** Remove acentos/diacríticos preservando a estrutura original da string. */
export function stripDiacritics(value: string): string {
  return value.normalize('NFD').replace(/[\u0300-\u036f]/g, '');
}

/** Normaliza texto para buscas insensíveis a maiúsculas e acentos. */
export function normalizeSearchText(value: string): string {
  return stripDiacritics(value).toLowerCase().trim();
}

/** Normaliza texto para comparação flexível entre títulos/artistas (apenas alfanumérico). */
export function normalizeComparisonText(value: string): string {
  return stripDiacritics(value)
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

export interface FormatMinutesSecondsOptions {
  readonly round?: boolean;
  readonly invalidLabel?: string;
  readonly treatZeroAsInvalid?: boolean;
  readonly padMinutes?: boolean;
}

/** Formata segundos em `MM:SS` (ou `M:SS`), com política configurável para inválidos. */
export function formatMinutesSeconds(
  seconds: number,
  options?: FormatMinutesSecondsOptions,
): string {
  if (
    !Number.isFinite(seconds) ||
    seconds < 0 ||
    (options?.treatZeroAsInvalid && seconds === 0)
  ) {
    return options?.invalidLabel ?? '00:00';
  }
  const total = options?.round ? Math.round(seconds) : Math.floor(seconds);
  const mins = Math.floor(total / 60);
  const secs = total % 60;
  const mm = options?.padMinutes === false ? String(mins) : String(mins).padStart(2, '0');
  const ss = String(secs).padStart(2, '0');
  return `${mm}:${ss}`;
}

/** Resolve a URL da capa da faixa priorizando a miniatura salva e caindo para o YouTube. */
export function resolveTrackThumbnailUrl(
  thumbnailUrl?: string | null,
  videoId?: string | null,
): string {
  if (thumbnailUrl) return thumbnailUrl;
  if (videoId) return `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`;
  return '';
}
