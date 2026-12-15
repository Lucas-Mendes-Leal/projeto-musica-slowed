import type {
  AndroidBridgeGlobalScope,
  SlowCoreAndroidBridge,
} from '../android/androidBridge.js';
import {
  KNOWN_AUDIO_EXTENSION_REGEX,
  normalizeComparisonText,
} from '../shared/textFormat.js';

export const LYRICS_STORAGE_VERSION = 1;
export const DEFAULT_LRCLIB_BASE_URL = 'https://lrclib.net';
export const LYRICS_USER_AGENT = 'SlowCoreStudio/1.0 (local-personal-audio-player)';
export const LYRICS_RATE_LIMIT_MS = 1_000;
export const LYRICS_OFFSET_STEP_SECONDS = 0.5;
export const LYRICS_OFFSET_MIN_SECONDS = -60;
export const LYRICS_OFFSET_MAX_SECONDS = 60;

export type LyricsSourceKind =
  | 'cache'
  | 'embedded'
  | 'youtube-subtitles'
  | 'imported-lrc'
  | 'manual'
  | 'lrclib'
  | 'custom-provider'
  | 'youtube-music'
  | 'youtube-auto-captions'
  | 'kugou'
  | 'letras'
  | 'ai-aligned'
  | 'ai-transcribed';

export interface LyricsLine {
  readonly timeSeconds: number;
  readonly text: string;
}

export interface ParsedLyrics {
  readonly synced: boolean;
  readonly lines: readonly LyricsLine[];
  readonly plainText: string;
  readonly offsetTagSeconds: number;
}

export interface EmbeddedLyricsData {
  readonly syncedLyrics: string | null;
  readonly plainLyrics: string | null;
}

export interface LyricsCandidate {
  readonly id: string;
  readonly trackName: string;
  readonly artistName: string;
  readonly albumName?: string;
  readonly durationSeconds: number;
  readonly syncedLyrics: string | null;
  readonly plainLyrics: string | null;
  readonly source: LyricsSourceKind;
}

export interface LyricsSearchResult {
  readonly ok: boolean;
  readonly candidates: readonly LyricsCandidate[];
  readonly error?: string;
}

export interface StoredLyricsRecord {
  readonly version: typeof LYRICS_STORAGE_VERSION;
  readonly trackKey: string;
  readonly title: string;
  readonly artist: string;
  readonly durationSeconds: number;
  readonly syncedLyrics: string | null;
  readonly plainLyrics: string | null;
  readonly source: LyricsSourceKind;
  readonly offsetSeconds: number;
  readonly useDurationRatio: boolean;
  readonly savedAtMs: number;
}

export interface LyricsSettings {
  readonly autoFetchOnDownload: boolean;
  readonly providerBaseUrl: string;
}

export const DEFAULT_LYRICS_SETTINGS: LyricsSettings = Object.freeze({
  autoFetchOnDownload: false,
  providerBaseUrl: DEFAULT_LRCLIB_BASE_URL,
});

export interface LyricsProvider {
  readonly name: string;
  search(query: {
    readonly trackName: string;
    readonly artistName: string;
    /** Etapa 15.2: chave da faixa (`yt-<videoId>`) libera YouTube Music e legenda automática. */
    readonly trackKey?: string;
    readonly durationSeconds?: number;
  }): Promise<LyricsSearchResult>;
}

const BRACKET_NOISE_REGEX =
  /[\(\[\{]\s*(?:official(?:\s+(?:music\s+)?(?:video|audio|lyric\s*video|visualizer))?|v[ií]deo\s*clipe(?:\s+oficial)?|clipe(?:\s+oficial)?|v[ií]deo\s+oficial|[aá]udio\s+oficial|lyric\s*video|visualizer|hd|4k|8k|hq|remaster(?:ed|izada?)?|(?:(?:ultra|super)\s+)?slowed(?:\s*(?:\+|and|&|e)?\s*reverb)?|reverb|sped\s*up(?:\s+[^\)\]\}]*)?|speed\s*up(?:\s+[^\)\]\}]*)?|nightcore|daycore|muffled|tiktok(?:\s+version)?|(?:0?\.[5-9]\d*|1\.[1-5]\d*)x|8d(?:\s+audio)?|bass\s*boost(?:ed)?|live(?:\s+(?:at|in|from|session)[^\)\]\}]*)?|ao\s+vivo(?:\s+[^\)\]\}]*)?|ac[uú]stic[oa](?:\s+[^\)\]\}]*)?|dvd(?:\s+[^\)\]\}]*)?|est[uú]dio(?:\s+[^\)\]\}]*)?|sessions?(?:\s+[^\)\]\}]*)?|prod\.?(?:\s+by)?\s+[^\)\]\}]*|(?:[^\)\]\}]*\b)?remix(?:\b[^\)\]\}]*)?|radio\s+edit|extended(?:\s+(?:mix|version))?|vers[aã]o\s+[^\)\]\}]*|com\s+letra|letra(?:\s+oficial)?|instrumental|karaoke|legendado|tradu[cç][aã]o|explicit|clean(?:\s+version)?)\s*[\)\]\}]/gi;
const BRACKET_FEAT_REGEX =
  /[\(\[\{]\s*(?:feat\.?|ft\.?|featuring|part\.?|participa[cç][aã]o(?:\s+(?:de|especial(?:\s+de)?))?)\s+[^\)\]\}]+\s*[\)\]\}]/gi;
const TRAILING_NOISE_REGEX =
  /\s*(?:-|–|—|\|)\s*(?:official(?:\s+(?:music\s+)?(?:video|audio|lyric\s*video|visualizer))?|v[ií]deo\s*clipe(?:\s+oficial)?|clipe(?:\s+oficial)?|v[ií]deo\s+oficial|[aá]udio\s+oficial|lyric\s*video|visualizer|legendado|tradu[cç][aã]o|ao\s+vivo|ac[uú]stic[oa]|dvd(?:\s+[^|\-–—]+)?|(?:(?:ultra|super)\s+)?slowed(?:\s*(?:\+|and|&|e)?\s*reverb)?|reverb|sped\s*up|speed\s*up|nightcore|daycore|muffled|tiktok(?:\s+version)?|remix|radio\s+edit|extended(?:\s+(?:mix|version))?|com\s+letra|letra(?:\s+oficial)?|instrumental|karaoke|8d(?:\s+audio)?|hd|4k|8k|hq|lyrics?)\s*$/gi;
const TRAILING_FEAT_REGEX =
  /\s+(?:feat\.?|ft\.?|featuring|part\.?|participa[cç][aã]o(?:\s+(?:de|especial(?:\s+de)?))?)\s+.+$/gi;
const SPEED_VARIANT_TAG_REGEX =
  /(?:\b(?:(?:ultra|super)\s+)?slowed(?:\s*(?:\+|and|&|e)?\s*reverb)?\b|\bsped\s*up\b|\bspeed\s*up\b|\bnightcore\b|\bdaycore\b|\btiktok(?:\s+version)?\b|[\(\[\{]\s*(?:0?\.[5-9]\d*|1\.[1-5]\d*)x\s*[\)\]\}])/i;
const ARTIST_COLLAB_SPLIT_REGEX =
  /\s*[,;\/+&]\s*|\s+(?:x|vs\.?|feat\.?|ft\.?|featuring|part\.?|participa[cç][aã]o(?:\s+(?:de|especial(?:\s+de)?))?)\s+/i;
const LRC_TIMESTAMP_REGEX = /\[(\d{1,3}):(\d{1,2})(?:[.,](\d{1,3}))?\]/g;
const LRC_OFFSET_TAG_REGEX = /^\[offset:\s*([+-]?\d+)\s*\]$/i;
const LRC_INLINE_WORD_TIME_REGEX = /<\d{1,3}:\d{1,2}(?:[.,]\d{1,3})?>/g;
const VTT_SRT_TIMING_REGEX =
  /^\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3}).*$/;

export function cleanLyricsArtistName(rawArtist: string | null | undefined): string {
  if (!rawArtist) return '';
  let clean = rawArtist.trim();
  for (let pass = 0; pass < 2; pass += 1) {
    const before = clean;
    clean = clean.replace(/\s*-\s*topic$/i, '').trim();
    clean = clean.replace(/\s*(?:vevo|canal\s+oficial|oficial|official)$/i, '').trim();
    clean = clean.replace(/\s+(?:records|m[uú]sicas?|music|tv)$/i, '').trim();
    if (!clean) {
      clean = before;
      break;
    }
    if (clean === before) break;
  }
  return clean.replace(/\s+/g, ' ').trim();
}

/** Detecta se o título bruto indica versão desacelerada/acelerada (slowed, sped up, nightcore, etc.). */
export function hasSpeedVariantTag(rawTitle: string | null | undefined): boolean {
  if (!rawTitle) return false;
  return SPEED_VARIANT_TAG_REGEX.test(rawTitle);
}

/** Extrai o artista principal antes de marcadores de parceria (sem quebrar nomes com " e "). */
export function extractPrimaryArtistName(rawArtist: string | null | undefined): string {
  const cleaned = cleanLyricsArtistName(rawArtist);
  if (!cleaned) return '';
  const primary = cleaned.split(ARTIST_COLLAB_SPLIT_REGEX)[0]?.trim() ?? '';
  return primary || cleaned;
}

export function cleanLyricsTrackTitle(rawTitle: string | null | undefined): {
  readonly title: string;
  readonly inferredArtist: string | null;
} {
  if (!rawTitle) return { title: '', inferredArtist: null };
  let clean = rawTitle.trim().replace(KNOWN_AUDIO_EXTENSION_REGEX, '').trim();
  clean = clean.replace(/_/g, ' ');
  for (let pass = 0; pass < 3; pass += 1) {
    clean = clean.replace(BRACKET_NOISE_REGEX, ' ').trim();
    clean = clean.replace(BRACKET_FEAT_REGEX, ' ').trim();
    clean = clean.replace(TRAILING_NOISE_REGEX, ' ').trim();
    clean = clean.replace(TRAILING_FEAT_REGEX, ' ').trim();
  }
  clean = clean.replace(/\s+/g, ' ').trim();

  const sepMatch = /^(.{2,60}?)\s+(?:-|–|—)\s+(.{2,})$/.exec(clean);
  if (sepMatch) {
    const artist = cleanLyricsArtistName(sepMatch[1]!);
    const track = sepMatch[2]!
      .replace(BRACKET_FEAT_REGEX, ' ')
      .replace(TRAILING_FEAT_REGEX, ' ')
      .replace(/\s+/g, ' ')
      .trim();
    if (artist && track) {
      return { title: track, inferredArtist: artist };
    }
  }
  return { title: clean, inferredArtist: null };
}

function parseLrcTimestampSeconds(
  minsRaw: string,
  secsRaw: string,
  fracRaw: string | undefined,
): number | null {
  const mins = Number(minsRaw);
  const secs = Number(secsRaw);
  if (!Number.isFinite(mins) || !Number.isFinite(secs) || secs >= 60) {
    return null;
  }
  let frac = 0;
  if (fracRaw && fracRaw.length > 0) {
    const num = Number(fracRaw);
    if (!Number.isFinite(num)) return null;
    if (fracRaw.length === 1) frac = num / 10;
    else if (fracRaw.length === 2) frac = num / 100;
    else frac = num / 1000;
  }
  return mins * 60 + secs + frac;
}

export function parseLrc(raw: string | null | undefined): ParsedLyrics {
  if (typeof raw !== 'string' || !raw.trim()) {
    return { synced: false, lines: [], plainText: '', offsetTagSeconds: 0 };
  }

  const normalized = raw.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const rawLines = normalized.split('\n');
  const timedLines: LyricsLine[] = [];
  const plainFallback: string[] = [];
  let offsetTagSeconds = 0;

  for (const line of rawLines) {
    const trimmed = line.trim();
    if (!trimmed) continue;

    const offsetMatch = LRC_OFFSET_TAG_REGEX.exec(trimmed);
    if (offsetMatch) {
      const ms = Number(offsetMatch[1]);
      if (Number.isFinite(ms)) {
        offsetTagSeconds = ms / 1000;
      }
      continue;
    }

    LRC_TIMESTAMP_REGEX.lastIndex = 0;
    const timestamps: number[] = [];
    let match: RegExpExecArray | null;
    while ((match = LRC_TIMESTAMP_REGEX.exec(trimmed)) !== null) {
      const timeSec = parseLrcTimestampSeconds(match[1]!, match[2]!, match[3]);
      if (timeSec !== null) {
        timestamps.push(timeSec);
      }
    }

    if (timestamps.length > 0) {
      const text = trimmed
        .replace(LRC_TIMESTAMP_REGEX, '')
        .replace(LRC_INLINE_WORD_TIME_REGEX, '')
        .replace(/\s+/g, ' ')
        .trim();
      for (const timeSeconds of timestamps) {
        timedLines.push({ timeSeconds, text });
      }
      if (text) {
        plainFallback.push(text);
      }
      continue;
    }

    // Ignora metadados [ti:...], [ar:...], etc.
    if (/^\[[a-z]{1,8}:.*\]$/i.test(trimmed)) {
      continue;
    }

    plainFallback.push(trimmed);
  }

  if (timedLines.length > 0) {
    timedLines.sort((a, b) => a.timeSeconds - b.timeSeconds);
    return {
      synced: true,
      lines: timedLines,
      plainText: timedLines
        .map((entry) => entry.text)
        .filter((t) => t.length > 0)
        .join('\n'),
      offsetTagSeconds,
    };
  }

  return {
    synced: false,
    lines: [],
    plainText: plainFallback.join('\n'),
    offsetTagSeconds: 0,
  };
}

function formatLrcTimeTag(seconds: number): string {
  const safeMs = Math.max(0, Math.round(seconds * 1000));
  const mins = Math.floor(safeMs / 60_000);
  const secs = Math.floor((safeMs % 60_000) / 1000);
  const centis = Math.floor((safeMs % 1000) / 10);
  return `[${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}.${String(centis).padStart(2, '0')}]`;
}

/** Pedaços de legenda separados por até isso contam como a mesma frase ainda na tela. */
const SUBTITLE_CONTINUITY_GAP_MS = 400;
/** Para letras antigas já salvas: linhas iguais com até isso de distância são karaokê. */
const SAVED_SUBTITLE_REPEAT_GAP_SECONDS = 1.5;
const ZERO_WIDTH_REGEX = /[\u200B-\u200D\u2060\uFEFF]/g;

interface SubtitleCue {
  readonly startMs: number;
  readonly endMs: number;
  readonly lines: readonly string[];
}

function vttTimeToMs(
  hoursRaw: string | undefined,
  minsRaw: string,
  secsRaw: string,
  msRaw: string,
): number {
  const ms =
    msRaw.length === 1
      ? Number(msRaw) * 100
      : msRaw.length === 2
        ? Number(msRaw) * 10
        : Number(msRaw.slice(0, 3));
  return (Number(hoursRaw || 0) * 3600 + Number(minsRaw) * 60 + Number(secsRaw)) * 1000 + ms;
}

function cleanSubtitleLine(raw: string): string {
  // Tags somem sem virar espaço: o karaokê do YouTube corta palavras no meio com elas.
  return raw
    .replace(/<[^>]+>|\{\\[^}]+\}/g, '')
    .replace(ZERO_WIDTH_REGEX, '')
    .replace(/&nbsp;/g, ' ')
    .replace(/&amp;/g, '&')
    .replace(/&apos;|&#39;/g, "'")
    .replace(/&quot;/g, '"')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/\s+/g, ' ')
    .trim();
}

/** Chave de comparação: só letras e números, sem maiúsculas, espaços ou pontuação. */
export function subtitleComparisonKey(text: string): string {
  const key = text.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
  return key || text.replace(/\s+/g, '');
}

function parseSubtitleCues(raw: string): SubtitleCue[] {
  const lines = raw.replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n');
  const cues: SubtitleCue[] = [];
  let i = 0;
  while (i < lines.length) {
    const match = VTT_SRT_TIMING_REGEX.exec(lines[i]!.trim());
    if (!match) {
      i += 1;
      continue;
    }
    const startMs = vttTimeToMs(match[1], match[2]!, match[3]!, match[4]!);
    const endMs = Math.max(startMs, vttTimeToMs(match[5], match[6]!, match[7]!, match[8]!));
    i += 1;

    // O texto termina numa linha vazia de verdade. Linhas só com espaço fazem parte do
    // pedaço (o YouTube usa isso nas legendas automáticas).
    const payload: string[] = [];
    while (
      i < lines.length &&
      lines[i]! !== '' &&
      !VTT_SRT_TIMING_REGEX.test(lines[i]!.trim())
    ) {
      payload.push(lines[i]!);
      i += 1;
    }
    // Número de bloco SRT colado no próximo tempo (separador com espaços).
    const stoppedAtTimestamp = i < lines.length && lines[i]! !== '';
    if (stoppedAtTimestamp && payload.length > 0 && /^\d+$/.test(payload[payload.length - 1]!.trim())) {
      payload.pop();
    }

    const textLines = payload
      .map(cleanSubtitleLine)
      .filter((clean) => clean.length > 0 && !/^NOTE\b/i.test(clean));
    if (textLines.length > 0) {
      cues.push({ startMs, endMs, lines: textLines });
    }
  }
  return cues;
}

/** Quantas linhas do começo do pedaço atual repetem o fim do pedaço anterior. */
function rollingOverlap(previous: readonly string[], current: readonly string[]): number {
  const max = Math.min(previous.length, current.length);
  for (let size = max; size >= 1; size -= 1) {
    let same = true;
    for (let k = 0; k < size; k += 1) {
      if (previous[previous.length - size + k] !== current[k]) {
        same = false;
        break;
      }
    }
    if (same) return size;
  }
  return 0;
}

/**
 * Converte legenda (VTT/SRT) em LRC sem repetir frases. Espelha o conversor do app
 * Android (`YouTubeSubtitleParser.kt`): remove o eco da legenda "rolante", junta os quadros
 * da legenda "karaokê" e ignora pedaços de transição; refrões que voltam depois de um
 * intervalo continuam aparecendo.
 */
export function convertVttOrSrtToLrc(raw: string): string {
  if (!raw.trim()) return '';
  const out: string[] = [];
  let previousKeys: string[] = [];
  const shownUntilMs = new Map<string, number>();
  const extendShown = (key: string, endMs: number): void => {
    const current = shownUntilMs.get(key);
    if (current === undefined || endMs > current) shownUntilMs.set(key, endMs);
  };

  for (const cue of parseSubtitleCues(raw)) {
    const keys = cue.lines.map(subtitleComparisonKey);
    const overlap = rollingOverlap(previousKeys, keys);
    previousKeys = keys;

    for (const key of keys.slice(0, overlap)) extendShown(key, cue.endMs);
    if (overlap > 0) extendShown(keys.join(''), cue.endMs);

    const freshLines = cue.lines.slice(overlap);
    if (freshLines.length === 0) continue;
    const text = freshLines.join(' ').trim();
    const key = subtitleComparisonKey(text);

    const shownUntil = shownUntilMs.get(key);
    if (
      overlap === 0 &&
      shownUntil !== undefined &&
      cue.startMs <= shownUntil + SUBTITLE_CONTINUITY_GAP_MS
    ) {
      extendShown(key, cue.endMs);
      continue;
    }

    out.push(`${formatLrcTimeTag(cue.startMs / 1000)}${text}`);
    shownUntilMs.set(key, cue.endMs);
  }

  return out.join('\n');
}

/**
 * Conserta letras de legenda já salvas por versões antigas, que repetiam a mesma frase
 * várias vezes seguidas (quadros do karaokê). Junta linhas seguidas com a mesma frase e
 * pouca distância no tempo, mantendo a primeira hora e a grafia com menos espaços (as
 * versões antigas trocavam tags por espaço e partiam palavras).
 */
export function collapseRepeatedSubtitleLrc(lrc: string): string {
  const lines = lrc.replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n');
  const out: { tag: string; text: string; key: string; lastSeconds: number }[] = [];
  const passthrough: string[] = [];
  const timed = /^\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\](.*)$/;
  let changed = false;

  for (const line of lines) {
    const match = timed.exec(line.trim());
    if (!match) {
      if (line.trim()) passthrough.push(line);
      continue;
    }
    const seconds = parseLrcTimestampSeconds(match[1]!, match[2]!, match[3]);
    const text = match[4]!.replace(ZERO_WIDTH_REGEX, '').replace(/\s+/g, ' ').trim();
    if (seconds === null) {
      passthrough.push(line);
      continue;
    }
    const key = subtitleComparisonKey(text);
    const last = out[out.length - 1];
    if (
      last &&
      key &&
      last.key === key &&
      seconds - last.lastSeconds <= SAVED_SUBTITLE_REPEAT_GAP_SECONDS
    ) {
      changed = true;
      last.lastSeconds = seconds;
      if (text.split(' ').length < last.text.split(' ').length) last.text = text;
      continue;
    }
    if (text !== match[4]) changed = true;
    out.push({ tag: line.trim().slice(0, line.trim().indexOf(']') + 1), text, key, lastSeconds: seconds });
  }

  if (!changed) return lrc;
  return [...passthrough, ...out.map((entry) => `${entry.tag}${entry.text}`)].join('\n');
}

const CENSORED_WORD_REGEX = /\p{L}\*|\*\*/u;

/** Letra com palavrões trocados por `*` (o KuGou faz isso). */
export function isCensoredLyrics(text: string): boolean {
  return CENSORED_WORD_REGEX.test(text);
}

export function chooseBestLyricsCandidates(
  candidates: readonly LyricsCandidate[],
  target: {
    readonly trackName: string;
    readonly artistName?: string | null;
    readonly durationSeconds?: number;
    readonly ignoreDurationPenalty?: boolean;
  },
): LyricsCandidate[] {
  const targetTitleNorm = normalizeComparisonText(target.trackName);
  const targetArtistNorm = normalizeComparisonText(target.artistName ?? '');
  const targetPrimaryArtistNorm = normalizeComparisonText(
    extractPrimaryArtistName(target.artistName ?? ''),
  );
  const targetDuration =
    typeof target.durationSeconds === 'number' &&
    Number.isFinite(target.durationSeconds) &&
    target.durationSeconds > 0
      ? target.durationSeconds
      : 0;

  const scoreCandidate = (cand: LyricsCandidate): number => {
    let score = cand.syncedLyrics ? 100 : 10;
    // Etapa 15.3: legenda automática tem tempo, mas o texto é aproximado; fica abaixo de
    // qualquer letra exata (com ou sem tempo) e segue como alternativa.
    if (cand.source === 'youtube-auto-captions') score -= 95;
    // Etapa 15.5: KuGou tem tempo, mas fica logo abaixo do LRCLIB; se veio censurado
    // (palavrões com `*`), fica abaixo da letra exata sem tempo.
    if (cand.source === 'kugou') {
      score -= isCensoredLyrics(cand.syncedLyrics ?? cand.plainLyrics ?? '') ? 95 : 5;
    }
    const candTitleNorm = normalizeComparisonText(cand.trackName);
    const candArtistNorm = normalizeComparisonText(cand.artistName);

    if (targetTitleNorm && candTitleNorm === targetTitleNorm) {
      score += 50;
    } else if (
      targetTitleNorm &&
      (candTitleNorm.includes(targetTitleNorm) || targetTitleNorm.includes(candTitleNorm))
    ) {
      score += 25;
    }

    if (targetArtistNorm && candArtistNorm) {
      if (candArtistNorm === targetArtistNorm) {
        score += 35;
      } else if (
        targetPrimaryArtistNorm &&
        targetPrimaryArtistNorm !== targetArtistNorm &&
        (candArtistNorm === targetPrimaryArtistNorm ||
          candArtistNorm.includes(targetPrimaryArtistNorm) ||
          targetPrimaryArtistNorm.includes(candArtistNorm))
      ) {
        score += 28;
      } else if (
        candArtistNorm.includes(targetArtistNorm) ||
        targetArtistNorm.includes(candArtistNorm)
      ) {
        score += 20;
      }
    }

    if (targetDuration > 0 && cand.durationSeconds > 0) {
      const diff = Math.abs(cand.durationSeconds - targetDuration);
      if (target.ignoreDurationPenalty) {
        if (diff <= 5) score += 8;
      } else {
        if (diff <= 2) score += 30;
        else if (diff <= 5) score += 18;
        else if (diff <= 15) score += 6;
        else if (diff > 45) score -= 25;
      }
    }
    return score;
  };

  return [...candidates].sort((a, b) => scoreCandidate(b) - scoreCandidate(a));
}

function durationScaleFactor(options: {
  readonly trackDurationSeconds?: number;
  readonly lyricsDurationSeconds?: number;
  readonly useDurationRatio?: boolean;
}): number {
  if (
    !options.useDurationRatio ||
    !options.trackDurationSeconds ||
    !options.lyricsDurationSeconds ||
    !Number.isFinite(options.trackDurationSeconds) ||
    !Number.isFinite(options.lyricsDurationSeconds) ||
    options.trackDurationSeconds <= 1 ||
    options.lyricsDurationSeconds <= 1
  ) {
    return 1;
  }
  const ratio = options.lyricsDurationSeconds / options.trackDurationSeconds;
  return Math.min(2, Math.max(0.5, ratio));
}

export function mapLyricsTime(
  trackTimeSeconds: number,
  options: {
    readonly offsetSeconds?: number;
    readonly offsetTagSeconds?: number;
    readonly trackDurationSeconds?: number;
    readonly lyricsDurationSeconds?: number;
    readonly useDurationRatio?: boolean;
  } = {},
): number {
  const safeTime = Number.isFinite(trackTimeSeconds) && trackTimeSeconds > 0 ? trackTimeSeconds : 0;
  const ratio = durationScaleFactor(options);
  const offset =
    (Number.isFinite(options.offsetSeconds) ? options.offsetSeconds! : 0) +
    (Number.isFinite(options.offsetTagSeconds) ? options.offsetTagSeconds! : 0);
  return Math.max(0, safeTime * ratio + offset);
}

export function mapLyricsLineToTrackTime(
  lineTimeSeconds: number,
  options: {
    readonly offsetSeconds?: number;
    readonly offsetTagSeconds?: number;
    readonly trackDurationSeconds?: number;
    readonly lyricsDurationSeconds?: number;
    readonly useDurationRatio?: boolean;
  } = {},
): number {
  const safeLine = Number.isFinite(lineTimeSeconds) && lineTimeSeconds > 0 ? lineTimeSeconds : 0;
  const ratio = durationScaleFactor(options);
  const offset =
    (Number.isFinite(options.offsetSeconds) ? options.offsetSeconds! : 0) +
    (Number.isFinite(options.offsetTagSeconds) ? options.offsetTagSeconds! : 0);
  const trackTime = (safeLine - offset) / ratio;
  if (!Number.isFinite(trackTime) || trackTime <= 0) return 0;
  if (
    options.trackDurationSeconds &&
    Number.isFinite(options.trackDurationSeconds) &&
    options.trackDurationSeconds > 0
  ) {
    return Math.min(options.trackDurationSeconds, trackTime);
  }
  return trackTime;
}

export function findActiveLyricsLineIndex(
  lines: readonly LyricsLine[],
  mappedTimeSeconds: number,
): number {
  if (lines.length === 0 || !Number.isFinite(mappedTimeSeconds)) return -1;
  let activeIdx = -1;
  for (let i = 0; i < lines.length; i += 1) {
    if (lines[i]!.timeSeconds <= mappedTimeSeconds + 0.05) {
      activeIdx = i;
    } else {
      break;
    }
  }
  return activeIdx;
}

function readSynchsafeInt(bytes: Uint8Array, offset: number): number {
  return (
    ((bytes[offset]! & 0x7f) << 21) |
    ((bytes[offset + 1]! & 0x7f) << 14) |
    ((bytes[offset + 2]! & 0x7f) << 7) |
    (bytes[offset + 3]! & 0x7f)
  );
}

function readUint32BE(bytes: Uint8Array, offset: number): number {
  return (
    ((bytes[offset]! << 24) |
      (bytes[offset + 1]! << 16) |
      (bytes[offset + 2]! << 8) |
      bytes[offset + 3]!) >>>
    0
  );
}

function readUint32LE(bytes: Uint8Array, offset: number): number {
  return (
    (bytes[offset]! |
      (bytes[offset + 1]! << 8) |
      (bytes[offset + 2]! << 16) |
      (bytes[offset + 3]! << 24)) >>>
    0
  );
}

function decodeId3Text(bytes: Uint8Array, encodingByte: number): string {
  const cleanZero = (s: string) => s.replace(/\u0000+$/g, '').trim();
  if (encodingByte === 1 || encodingByte === 2) {
    if (bytes.length < 2) return '';
    const isLE = encodingByte === 1 && bytes[0] === 0xff && bytes[1] === 0xfe;
    const isBE = encodingByte === 1 && bytes[0] === 0xfe && bytes[1] === 0xff;
    const slice = isLE || isBE ? bytes.subarray(2) : bytes;
    const decoder = new TextDecoder(encodingByte === 2 || isBE ? 'utf-16be' : 'utf-16le');
    return cleanZero(decoder.decode(slice));
  }
  return cleanZero(new TextDecoder('utf-8').decode(bytes));
}

function skipNullTerminatedString(
  bytes: Uint8Array,
  start: number,
  isWide: boolean,
): number {
  let pos = start;
  if (isWide) {
    while (pos + 1 < bytes.length) {
      if (bytes[pos] === 0 && bytes[pos + 1] === 0) return pos + 2;
      pos += 2;
    }
    return bytes.length;
  }
  while (pos < bytes.length) {
    if (bytes[pos] === 0) return pos + 1;
    pos += 1;
  }
  return bytes.length;
}

function parseId3EmbeddedLyrics(bytes: Uint8Array): EmbeddedLyricsData | null {
  if (
    bytes.length < 10 ||
    bytes[0] !== 0x49 ||
    bytes[1] !== 0x44 ||
    bytes[2] !== 0x33
  ) {
    return null;
  }
  const versionMajor = bytes[3]!;
  if (versionMajor < 3 || versionMajor > 4) return null;
  const tagSize = readSynchsafeInt(bytes, 6);
  const tagEnd = Math.min(bytes.length, 10 + tagSize);

  let pos = 10;
  // Pula cabeçalho estendido se existir (bit 6 de flags)
  if ((bytes[5]! & 0x40) !== 0 && pos + 4 <= tagEnd) {
    const extSize =
      versionMajor === 4 ? readSynchsafeInt(bytes, pos) : readUint32BE(bytes, pos);
    pos += Math.max(4, extSize);
  }

  let plainLyrics: string | null = null;
  let syncedLyrics: string | null = null;

  while (pos + 10 <= tagEnd) {
    const frameId = String.fromCharCode(
      bytes[pos]!,
      bytes[pos + 1]!,
      bytes[pos + 2]!,
      bytes[pos + 3]!,
    );
    if (frameId === '\u0000\u0000\u0000\u0000') break;
    const frameSize =
      versionMajor === 4 ? readSynchsafeInt(bytes, pos + 4) : readUint32BE(bytes, pos + 4);
    const dataStart = pos + 10;
    const dataEnd = Math.min(tagEnd, dataStart + frameSize);
    if (frameSize <= 0 || dataStart >= tagEnd) break;

    if (frameId === 'USLT' && frameSize > 5 && !plainLyrics) {
      const encoding = bytes[dataStart]!;
      const isWide = encoding === 1 || encoding === 2;
      const textStart = skipNullTerminatedString(bytes, dataStart + 4, isWide);
      const text = decodeId3Text(bytes.subarray(textStart, dataEnd), encoding);
      if (text) plainLyrics = text;
    } else if (frameId === 'SYLT' && frameSize > 7 && !syncedLyrics) {
      const encoding = bytes[dataStart]!;
      const timestampFormat = bytes[dataStart + 4]!;
      const isWide = encoding === 1 || encoding === 2;
      let cursor = skipNullTerminatedString(bytes, dataStart + 6, isWide);
      if (timestampFormat === 2) {
        const lrcLines: string[] = [];
        while (cursor < dataEnd) {
          const textEnd = skipNullTerminatedString(bytes, cursor, isWide);
          const rawEnd = isWide
            ? Math.max(cursor, textEnd - 2)
            : Math.max(cursor, textEnd - 1);
          const lineText = decodeId3Text(bytes.subarray(cursor, rawEnd), encoding);
          if (textEnd + 4 > dataEnd) break;
          const timeMs = readUint32BE(bytes, textEnd);
          cursor = textEnd + 4;
          if (lineText) {
            lrcLines.push(`${formatLrcTimeTag(timeMs / 1000)}${lineText}`);
          }
        }
        if (lrcLines.length > 0) {
          syncedLyrics = lrcLines.join('\n');
        }
      }
    }

    pos = dataEnd;
    if (plainLyrics && syncedLyrics) break;
  }

  if (plainLyrics && !syncedLyrics && parseLrc(plainLyrics).synced) {
    syncedLyrics = plainLyrics;
  }
  return syncedLyrics || plainLyrics ? { syncedLyrics, plainLyrics } : null;
}

function parseMp4EmbeddedLyrics(bytes: Uint8Array): EmbeddedLyricsData | null {
  if (bytes.length < 16) return null;
  const ftyp = String.fromCharCode(bytes[4]!, bytes[5]!, bytes[6]!, bytes[7]!);
  if (ftyp !== 'ftyp') return null;

  const decoder = new TextDecoder('utf-8');
  // Procura átomo ©lyr (A9 6C 79 72) e lê payload `data` interno
  for (let i = 4; i + 24 <= bytes.length; i += 1) {
    if (
      bytes[i] === 0xa9 &&
      bytes[i + 1] === 0x6c &&
      bytes[i + 2] === 0x79 &&
      bytes[i + 3] === 0x72
    ) {
      const atomSize = readUint32BE(bytes, i - 4);
      if (atomSize < 24 || i - 4 + atomSize > bytes.length) continue;
      const atomEnd = i - 4 + atomSize;
      let cursor = i + 4;
      while (cursor + 16 <= atomEnd) {
        const childSize = readUint32BE(bytes, cursor);
        if (childSize < 16 || cursor + childSize > atomEnd) break;
        const childName = String.fromCharCode(
          bytes[cursor + 4]!,
          bytes[cursor + 5]!,
          bytes[cursor + 6]!,
          bytes[cursor + 7]!,
        );
        if (childName === 'data') {
          const text = decoder
            .decode(bytes.subarray(cursor + 16, cursor + childSize))
            .replace(/\u0000+$/g, '')
            .trim();
          if (text) {
            const parsed = parseLrc(text);
            return parsed.synced
              ? { syncedLyrics: text, plainLyrics: parsed.plainText || text }
              : { syncedLyrics: null, plainLyrics: text };
          }
        }
        cursor += childSize;
      }
    }
  }
  return null;
}

function parseVorbisCommentLyrics(bytes: Uint8Array): EmbeddedLyricsData | null {
  if (bytes.length < 24) return null;
  const head = String.fromCharCode(bytes[0]!, bytes[1]!, bytes[2]!, bytes[3]!);
  if (head !== 'fLaC' && head !== 'OggS') return null;

  const decoder = new TextDecoder('utf-8');
  let offset = head === 'fLaC' ? 4 : 0;

  if (head === 'fLaC') {
    while (offset + 4 <= bytes.length) {
      const headerByte = bytes[offset]!;
      const isLast = (headerByte & 0x80) !== 0;
      const blockType = headerByte & 0x7f;
      const len =
        (bytes[offset + 1]! << 16) | (bytes[offset + 2]! << 8) | bytes[offset + 3]!;
      const blockStart = offset + 4;
      const blockEnd = Math.min(bytes.length, blockStart + len);
      if (blockType === 4) {
        const res = readVorbisCommentBlock(bytes, blockStart, blockEnd, decoder);
        if (res) return res;
      }
      offset = blockEnd;
      if (isLast) break;
    }
    return null;
  }

  // OGG Opus/Vorbis: procura marcador OpusTags ou \x03vorbis dentro do cabeçalho inicial
  const scanLimit = Math.min(bytes.length, 64 * 1024);
  for (let i = 0; i + 16 <= scanLimit; i += 1) {
    if (
      bytes[i] === 0x4f &&
      bytes[i + 1] === 0x70 &&
      bytes[i + 2] === 0x75 &&
      bytes[i + 3] === 0x73 &&
      bytes[i + 4] === 0x54 &&
      bytes[i + 5] === 0x61 &&
      bytes[i + 6] === 0x67 &&
      bytes[i + 7] === 0x73
    ) {
      return readVorbisCommentBlock(bytes, i + 8, scanLimit, decoder);
    }
    if (
      bytes[i] === 0x03 &&
      bytes[i + 1] === 0x76 &&
      bytes[i + 2] === 0x6f &&
      bytes[i + 3] === 0x72 &&
      bytes[i + 4] === 0x62 &&
      bytes[i + 5] === 0x69 &&
      bytes[i + 6] === 0x73
    ) {
      return readVorbisCommentBlock(bytes, i + 7, scanLimit, decoder);
    }
  }
  return null;
}

function readVorbisCommentBlock(
  bytes: Uint8Array,
  start: number,
  end: number,
  decoder: TextDecoder,
): EmbeddedLyricsData | null {
  if (start + 8 > end) return null;
  const vendorLen = readUint32LE(bytes, start);
  let pos = start + 4 + vendorLen;
  if (pos + 4 > end) return null;
  const count = readUint32LE(bytes, pos);
  pos += 4;

  let syncedLyrics: string | null = null;
  let plainLyrics: string | null = null;
  for (let i = 0; i < count && i < 200 && pos + 4 <= end; i += 1) {
    const entryLen = readUint32LE(bytes, pos);
    pos += 4;
    if (entryLen > 128_000 || pos + entryLen > end) break;
    const entry = decoder.decode(bytes.subarray(pos, pos + entryLen));
    pos += entryLen;
    const eqIdx = entry.indexOf('=');
    if (eqIdx <= 0) continue;
    const key = entry.slice(0, eqIdx).trim().toUpperCase();
    const val = entry.slice(eqIdx + 1).trim();
    if (!val) continue;
    if (key === 'LYRICS' || key === 'SYNCEDLYRICS') {
      if (parseLrc(val).synced) {
        syncedLyrics = val;
      } else if (!plainLyrics) {
        plainLyrics = val;
      }
    } else if (key === 'UNSYNCEDLYRICS' || key === 'USLT') {
      if (!plainLyrics) {
        plainLyrics = val;
      }
    }
  }
  return syncedLyrics || plainLyrics ? { syncedLyrics, plainLyrics } : null;
}

export function extractEmbeddedLyricsFromArrayBuffer(
  buffer: ArrayBuffer,
): EmbeddedLyricsData | null {
  try {
    const bytes = new Uint8Array(buffer);
    return (
      parseId3EmbeddedLyrics(bytes) ??
      parseMp4EmbeddedLyrics(bytes) ??
      parseVorbisCommentLyrics(bytes)
    );
  } catch {
    return null;
  }
}

export function sanitizeLyricsProviderBaseUrl(raw: string | null | undefined): string {
  const clean = (raw ?? '').trim().replace(/\/+$/, '');
  if (!clean || clean.length > 256) return DEFAULT_LRCLIB_BASE_URL;
  try {
    const url = new URL(clean);
    const allowed =
      url.protocol === 'https:' ||
      (url.protocol === 'http:' &&
        (url.hostname === 'localhost' || url.hostname === '127.0.0.1'));
    return allowed ? url.origin + url.pathname.replace(/\/+$/, '') : DEFAULT_LRCLIB_BASE_URL;
  } catch {
    return DEFAULT_LRCLIB_BASE_URL;
  }
}

export function parseLyricsSettingsJson(
  raw: string | null | undefined,
): LyricsSettings {
  if (!raw) return DEFAULT_LYRICS_SETTINGS;
  try {
    const parsed = JSON.parse(raw) as Partial<LyricsSettings>;
    return {
      autoFetchOnDownload: Boolean(parsed.autoFetchOnDownload),
      providerBaseUrl: sanitizeLyricsProviderBaseUrl(parsed.providerBaseUrl),
    };
  } catch {
    return DEFAULT_LYRICS_SETTINGS;
  }
}

export function parseStoredLyricsJson(
  raw: string | null | undefined,
): StoredLyricsRecord | null {
  if (typeof raw !== 'string' || !raw.trim()) return null;
  let obj: Record<string, unknown>;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object') return null;
    obj = parsed as Record<string, unknown>;
  } catch {
    return null;
  }
  if (obj.version !== LYRICS_STORAGE_VERSION) return null;
  const rawSynced =
    typeof obj.syncedLyrics === 'string' && obj.syncedLyrics.trim()
      ? obj.syncedLyrics
      : null;
  const syncedLyrics =
    rawSynced && obj.source === 'youtube-subtitles'
      ? collapseRepeatedSubtitleLrc(rawSynced)
      : rawSynced;
  const plainLyrics =
    typeof obj.plainLyrics === 'string' && obj.plainLyrics.trim()
      ? obj.plainLyrics
      : null;
  if (!syncedLyrics && !plainLyrics) return null;

  const offsetRaw = typeof obj.offsetSeconds === 'number' ? obj.offsetSeconds : 0;
  const offsetSeconds = Number.isFinite(offsetRaw)
    ? Math.min(LYRICS_OFFSET_MAX_SECONDS, Math.max(LYRICS_OFFSET_MIN_SECONDS, offsetRaw))
    : 0;

  return {
    version: LYRICS_STORAGE_VERSION,
    trackKey: typeof obj.trackKey === 'string' ? obj.trackKey : '',
    title: typeof obj.title === 'string' ? obj.title : '',
    artist: typeof obj.artist === 'string' ? obj.artist : '',
    durationSeconds:
      typeof obj.durationSeconds === 'number' &&
      Number.isFinite(obj.durationSeconds) &&
      obj.durationSeconds > 0
        ? Math.round(obj.durationSeconds)
        : 0,
    syncedLyrics,
    plainLyrics,
    source: (typeof obj.source === 'string' ? obj.source : 'cache') as LyricsSourceKind,
    offsetSeconds: Math.round(offsetSeconds * 10) / 10,
    useDurationRatio: Boolean(obj.useDurationRatio),
    savedAtMs:
      typeof obj.savedAtMs === 'number' && Number.isFinite(obj.savedAtMs)
        ? Math.floor(obj.savedAtMs)
        : 0,
  };
}

export function createLrclibProvider(options: {
  readonly baseUrl?: string;
  readonly fetchFn?: typeof fetch;
} = {}): LyricsProvider {
  const safeBase = sanitizeLyricsProviderBaseUrl(options.baseUrl);
  const fetcher = options.fetchFn ?? globalThis.fetch;
  const source: LyricsSourceKind =
    safeBase === DEFAULT_LRCLIB_BASE_URL ? 'lrclib' : 'custom-provider';

  return {
    name: source,
    async search({ trackName, artistName }) {
      const cleanTrack = trackName.trim();
      if (!cleanTrack) {
        return {
          ok: false,
          candidates: [],
          error: 'Digite o nome da música para buscar a letra.',
        };
      }
      if (typeof fetcher !== 'function') {
        return {
          ok: false,
          candidates: [],
          error: 'Busca online indisponível neste ambiente.',
        };
      }
      const params = new URLSearchParams({ track_name: cleanTrack });
      const cleanArtist = artistName.trim();
      if (cleanArtist) {
        params.set('artist_name', cleanArtist);
      }
      try {
        const res = await fetcher(`${safeBase}/api/search?${params.toString()}`, {
          headers: {
            Accept: 'application/json',
            'User-Agent': LYRICS_USER_AGENT,
          },
        });
        if (!res.ok) {
          return {
            ok: false,
            candidates: [],
            error: `Serviço de letras indisponível (HTTP ${res.status}).`,
          };
        }
        const data: unknown = await res.json();
        if (!Array.isArray(data)) {
          return { ok: false, candidates: [], error: 'Resposta inválida do provedor.' };
        }
        const candidates: LyricsCandidate[] = [];
        for (let i = 0; i < data.length && candidates.length < 15; i += 1) {
          const item = data[i] as Record<string, unknown> | undefined;
          if (!item || typeof item !== 'object') continue;
          const synced =
            typeof item.syncedLyrics === 'string' && item.syncedLyrics.trim()
              ? item.syncedLyrics.trim()
              : null;
          const plain =
            typeof item.plainLyrics === 'string' && item.plainLyrics.trim()
              ? item.plainLyrics.trim()
              : null;
          if (!synced && !plain) continue;
          const tName =
            typeof item.trackName === 'string'
              ? item.trackName.trim()
              : typeof item.name === 'string'
                ? item.name.trim()
                : '';
          if (!tName) continue;
          candidates.push({
            id: String(item.id ?? `cand-${i}`),
            trackName: tName,
            artistName: typeof item.artistName === 'string' ? item.artistName.trim() : '',
            albumName: typeof item.albumName === 'string' ? item.albumName.trim() : '',
            durationSeconds:
              typeof item.duration === 'number' && Number.isFinite(item.duration)
                ? Math.max(0, Math.round(item.duration))
                : 0,
            syncedLyrics: synced,
            plainLyrics: plain,
            source,
          });
        }
        return { ok: true, candidates };
      } catch {
        return {
          ok: false,
          candidates: [],
          error: 'Sem conexão com o serviço de letras agora.',
        };
      }
    },
  };
}

export function createRateLimitedLyricsProvider(
  inner: LyricsProvider,
  options: {
    readonly minIntervalMs?: number;
    readonly nowFn?: () => number;
    readonly sleepFn?: (ms: number) => Promise<void>;
  } = {},
): LyricsProvider {
  const minIntervalMs = options.minIntervalMs ?? LYRICS_RATE_LIMIT_MS;
  const nowFn = options.nowFn ?? (() => Date.now());
  const sleepFn =
    options.sleepFn ?? ((ms: number) => new Promise((resolve) => setTimeout(resolve, ms)));

  let lastRequestMs = -minIntervalMs;
  let queueTail: Promise<unknown> = Promise.resolve();

  return {
    name: inner.name,
    search(query) {
      const run = queueTail.then(async () => {
        const elapsed = nowFn() - lastRequestMs;
        if (elapsed >= 0 && elapsed < minIntervalMs) {
          await sleepFn(minIntervalMs - elapsed);
        }
        lastRequestMs = nowFn();
        return inner.search(query);
      });
      queueTail = run.catch(() => undefined);
      return run;
    },
  };
}

export function parseLyricsSearchResultJson(
  raw: string | null | undefined,
): LyricsSearchResult {
  if (!raw) return { ok: false, candidates: [], error: 'Resposta vazia.' };
  try {
    const obj = JSON.parse(raw) as {
      ok?: unknown;
      candidates?: readonly Record<string, unknown>[];
      error?: unknown;
    };
    const candidates: LyricsCandidate[] = Array.isArray(obj.candidates)
      ? obj.candidates
          .filter((c) => c && typeof c === 'object' && typeof c.trackName === 'string')
          .map((c, idx) => ({
            id: String(c.id ?? `cand-${idx}`),
            trackName: String(c.trackName),
            artistName: typeof c.artistName === 'string' ? c.artistName : '',
            albumName: typeof c.albumName === 'string' ? c.albumName : '',
            durationSeconds:
              typeof c.durationSeconds === 'number' && Number.isFinite(c.durationSeconds)
                ? Math.max(0, Math.round(c.durationSeconds))
                : 0,
            syncedLyrics:
              typeof c.syncedLyrics === 'string' && c.syncedLyrics.trim()
                ? c.syncedLyrics
                : null,
            plainLyrics:
              typeof c.plainLyrics === 'string' && c.plainLyrics.trim()
                ? c.plainLyrics
                : null,
            source: (typeof c.source === 'string' ? c.source : 'lrclib') as LyricsSourceKind,
          }))
      : [];
    return {
      ok: Boolean(obj.ok),
      candidates,
      error: typeof obj.error === 'string' ? obj.error : undefined,
    };
  } catch {
    return { ok: false, candidates: [], error: 'Resposta inválida.' };
  }
}

const YOUTUBE_TRACK_KEY_REGEX = /^yt-[A-Za-z0-9_-]{11}$/;
/** Busca em cadeia: LRCLIB + YouTube Music + legenda automática (essa leva uns 15 a 30 s). */
export const LYRICS_CHAIN_TIMEOUT_MS = 60_000;

export function createAndroidBridgeLyricsProvider(
  bridge: SlowCoreAndroidBridge,
): LyricsProvider {
  let reqCounter = 0;
  return {
    name: 'android-bridge',
    search({ trackName, artistName, trackKey, durationSeconds }) {
      const requestId = `lyr-${Date.now().toString(36)}-${++reqCounter}`;
      // Etapa 15.2: faixas do YouTube usam a busca em cadeia, que pode baixar a legenda
      // automática do vídeo (uns 15 a 30 s no celular).
      const useChain =
        typeof bridge.requestLyricsChainSearch === 'function' &&
        typeof trackKey === 'string' &&
        YOUTUBE_TRACK_KEY_REGEX.test(trackKey);
      return new Promise<LyricsSearchResult>((resolve) => {
        const scope = globalThis as unknown as AndroidBridgeGlobalScope;
        const prev = scope.__SLOWCORE_LYRICS_SEARCH_RESULT__;
        const timer = setTimeout(() => {
          cleanup();
          resolve({
            ok: false,
            candidates: [],
            error: 'Tempo esgotado ao buscar letra.',
          });
        }, useChain ? LYRICS_CHAIN_TIMEOUT_MS : 12_000);

        const handler = (id: string, resultJson: string) => {
          if (id === requestId) {
            clearTimeout(timer);
            cleanup();
            resolve(parseLyricsSearchResultJson(resultJson));
            return;
          }
          prev?.(id, resultJson);
        };

        const cleanup = () => {
          if (scope.__SLOWCORE_LYRICS_SEARCH_RESULT__ === handler) {
            if (prev) {
              scope.__SLOWCORE_LYRICS_SEARCH_RESULT__ = prev;
            } else {
              delete scope.__SLOWCORE_LYRICS_SEARCH_RESULT__;
            }
          }
        };

        scope.__SLOWCORE_LYRICS_SEARCH_RESULT__ = handler;
        const launched = useChain
          ? bridge.requestLyricsChainSearch?.(
              requestId,
              trackKey!,
              trackName,
              artistName,
              Math.max(0, Math.round(durationSeconds ?? 0)),
            )
          : bridge.requestLyricsSearch?.(requestId, trackName, artistName);
        if (!launched) {
          clearTimeout(timer);
          cleanup();
          resolve({
            ok: false,
            candidates: [],
            error: 'Não foi possível iniciar a busca no aparelho.',
          });
        }
      });
    },
  };
}

const LYRICS_LOCAL_FALLBACK_PREFIX = 'slowcore:lyrics:v1:';
const LYRICS_SETTINGS_FALLBACK_KEY = 'slowcore:lyrics-settings:v1';

export function loadLyricsCacheFallback(trackKey: string): StoredLyricsRecord | null {
  try {
    if (typeof localStorage === 'undefined' || !trackKey) return null;
    return parseStoredLyricsJson(localStorage.getItem(`${LYRICS_LOCAL_FALLBACK_PREFIX}${trackKey}`));
  } catch {
    return null;
  }
}

export function saveLyricsCacheFallback(record: StoredLyricsRecord): void {
  try {
    if (typeof localStorage === 'undefined' || !record.trackKey) return;
    localStorage.setItem(
      `${LYRICS_LOCAL_FALLBACK_PREFIX}${record.trackKey}`,
      JSON.stringify(record),
    );
  } catch {
    // Ignore storage quota issues
  }
}

export function deleteLyricsCacheFallback(trackKey: string): void {
  try {
    if (typeof localStorage === 'undefined' || !trackKey) return;
    localStorage.removeItem(`${LYRICS_LOCAL_FALLBACK_PREFIX}${trackKey}`);
  } catch {
    // Ignore storage issues
  }
}

export function loadLyricsSettingsFallback(): LyricsSettings {
  try {
    if (typeof localStorage === 'undefined') return DEFAULT_LYRICS_SETTINGS;
    return parseLyricsSettingsJson(localStorage.getItem(LYRICS_SETTINGS_FALLBACK_KEY));
  } catch {
    return DEFAULT_LYRICS_SETTINGS;
  }
}

export function saveLyricsSettingsFallback(settings: LyricsSettings): void {
  try {
    if (typeof localStorage === 'undefined') return;
    localStorage.setItem(LYRICS_SETTINGS_FALLBACK_KEY, JSON.stringify(settings));
  } catch {
    // Ignore storage issues
  }
}

/** Etapa 15.6: busca do próprio site do Letras.mus.br (aberta na frente do usuário). */
export function letrasSearchUrl(trackName: string, artistName: string): string {
  const terms = `${trackName.trim()} ${artistName.trim()}`.trim().slice(0, 200);
  return terms ? `https://www.letras.mus.br/?q=${encodeURIComponent(terms)}` : 'https://www.letras.mus.br/';
}

export interface LetrasPickedLyrics {
  readonly title: string;
  readonly artist: string;
  readonly text: string;
}

interface LetrasPickerBridge {
  openLetrasLyricsPicker?(requestId: string, trackName: string, artistName: string): boolean;
}

interface LetrasPickerScope {
  __SLOWCORE_LETRAS_PICKED__?: (requestId: string, payloadJson: string | null) => void;
}

/**
 * Etapa 15.6 (APK): abre a tela do Letras e espera o usuário tocar em "Usar esta letra"
 * ou fechar. Devolve null quando a ponte não tem a tela (PC/navegador).
 */
export function pickLyricsFromLetras(
  bridge: LetrasPickerBridge | null | undefined,
  trackName: string,
  artistName: string,
): Promise<LetrasPickedLyrics | null> | null {
  if (typeof bridge?.openLetrasLyricsPicker !== 'function') return null;
  const scope = globalThis as unknown as LetrasPickerScope;
  const requestId = `letras-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
  return new Promise((resolve) => {
    const prev = scope.__SLOWCORE_LETRAS_PICKED__;
    const handler = (id: string, payloadJson: string | null): void => {
      if (id !== requestId) {
        prev?.(id, payloadJson);
        return;
      }
      if (scope.__SLOWCORE_LETRAS_PICKED__ === handler) {
        if (prev) scope.__SLOWCORE_LETRAS_PICKED__ = prev;
        else delete scope.__SLOWCORE_LETRAS_PICKED__;
      }
      resolve(parseLetrasPickedJson(payloadJson));
    };
    scope.__SLOWCORE_LETRAS_PICKED__ = handler;
    const opened = bridge.openLetrasLyricsPicker?.(requestId, trackName, artistName) === true;
    if (!opened) handler(requestId, null);
  });
}

export function parseLetrasPickedJson(payloadJson: string | null): LetrasPickedLyrics | null {
  if (!payloadJson) return null;
  try {
    const obj = JSON.parse(payloadJson) as Record<string, unknown>;
    const text = typeof obj.text === 'string' ? obj.text.trim() : '';
    if (!text) return null;
    return {
      title: typeof obj.title === 'string' ? obj.title.trim() : '',
      artist: typeof obj.artist === 'string' ? obj.artist.trim() : '',
      text,
    };
  } catch {
    return null;
  }
}

// ---------------------------------------------------------------------------
// Etapa 15.4.2: letra gerada pela IA do Estúdio no PC (ponte na rede de casa).

interface PcBridge {
  getPcBridgeStatusJson?(): string;
  pairPcBridge?(requestId: string, manualAddress: string, code: string): boolean;
  requestAiLyrics?(requestId: string, trackKey: string, plainLyrics: string, language: string): boolean;
}

type BridgeCallbackName = '__SLOWCORE_PC_BRIDGE_RESULT__' | '__SLOWCORE_AI_LYRICS_RESULT__';

export interface PcBridgeStatus {
  readonly available: boolean;
  readonly paired: boolean;
  readonly host: string;
}

export interface PcPairResult {
  readonly ok: boolean;
  readonly error?: string;
  readonly host?: string;
}

export interface AiLyricsResult {
  readonly ok: boolean;
  readonly error?: string;
  readonly needsPairing?: boolean;
  readonly mode?: 'aligned' | 'transcribed';
  readonly syncedLyrics?: string;
  readonly warnings?: readonly string[];
}

export function getPcBridgeStatus(bridge: PcBridge | null | undefined): PcBridgeStatus {
  if (typeof bridge?.requestAiLyrics !== 'function') return { available: false, paired: false, host: '' };
  try {
    const obj = JSON.parse(bridge.getPcBridgeStatusJson?.() || '{}') as Record<string, unknown>;
    return {
      available: true,
      paired: obj.paired === true,
      host: typeof obj.host === 'string' ? obj.host : '',
    };
  } catch {
    return { available: true, paired: false, host: '' };
  }
}

function callWithBridgeCallback(
  callbackName: BridgeCallbackName,
  start: (requestId: string) => boolean,
): Promise<Record<string, unknown>> {
  const scope = globalThis as unknown as Record<string, unknown>;
  const requestId = `pc-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
  return new Promise((resolve) => {
    const prev = scope[callbackName] as ((id: string, json: string) => void) | undefined;
    const handler = (id: string, json: string): void => {
      if (id !== requestId) {
        prev?.(id, json);
        return;
      }
      if (scope[callbackName] === handler) {
        if (prev) scope[callbackName] = prev;
        else delete scope[callbackName];
      }
      try {
        resolve(JSON.parse(json) as Record<string, unknown>);
      } catch {
        resolve({ ok: false, error: 'Resposta estranha do celular.' });
      }
    };
    scope[callbackName] = handler;
    if (!start(requestId)) handler(requestId, JSON.stringify({ ok: false, error: 'Recurso indisponível.' }));
  });
}

export async function pairWithPc(
  bridge: PcBridge,
  manualAddress: string,
  code: string,
): Promise<PcPairResult> {
  const obj = await callWithBridgeCallback('__SLOWCORE_PC_BRIDGE_RESULT__', (id) =>
    bridge.pairPcBridge?.(id, manualAddress.trim(), code.replace(/\D/g, '')) === true,
  );
  return {
    ok: obj.ok === true,
    error: typeof obj.error === 'string' ? obj.error : undefined,
    host: typeof obj.host === 'string' ? obj.host : undefined,
  };
}

export async function requestAiLyricsFromPc(
  bridge: PcBridge,
  trackKey: string,
  plainLyrics: string | null,
): Promise<AiLyricsResult> {
  const obj = await callWithBridgeCallback('__SLOWCORE_AI_LYRICS_RESULT__', (id) =>
    bridge.requestAiLyrics?.(id, trackKey, plainLyrics ?? '', '') === true,
  );
  if (obj.ok !== true) {
    return {
      ok: false,
      error: typeof obj.error === 'string' ? obj.error : 'O PC não conseguiu gerar a letra.',
      needsPairing: obj.needsPairing === true,
    };
  }
  const result = (obj.result ?? {}) as Record<string, unknown>;
  const synced = typeof result.syncedLyrics === 'string' ? result.syncedLyrics.trim() : '';
  if (!synced) return { ok: false, error: 'A IA não encontrou voz cantada nesta música.' };
  return {
    ok: true,
    mode: result.mode === 'aligned' ? 'aligned' : 'transcribed',
    syncedLyrics: synced,
    warnings: Array.isArray(result.warnings)
      ? result.warnings.filter((w): w is string => typeof w === 'string')
      : [],
  };
}
