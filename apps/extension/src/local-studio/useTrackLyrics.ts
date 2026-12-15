import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { getAndroidBridge } from '../android/androidBridge.js';
import {
  LYRICS_STORAGE_VERSION,
  chooseBestLyricsCandidates,
  cleanLyricsArtistName,
  cleanLyricsTrackTitle,
  createAndroidBridgeLyricsProvider,
  createLrclibProvider,
  createRateLimitedLyricsProvider,
  deleteLyricsCacheFallback,
  extractPrimaryArtistName,
  findActiveLyricsLineIndex,
  hasSpeedVariantTag,
  loadLyricsCacheFallback,
  loadLyricsSettingsFallback,
  mapLyricsTime,
  parseLrc,
  parseLyricsSettingsJson,
  parseStoredLyricsJson,
  saveLyricsCacheFallback,
  type EmbeddedLyricsData,
  type LyricsCandidate,
  type LyricsProvider,
  type LyricsSettings,
  type ParsedLyrics,
  type StoredLyricsRecord,
} from './lyrics';

/**
 * Etapa 16.1: carregamento da letra (cache → letra embutida → busca online) fora do
 * `LyricsPanel`, para a mesma letra servir à aba Letra e à linha atual no Player.
 */
export interface TrackLyricsParams {
  readonly trackKey: string;
  readonly rawTitle: string;
  readonly rawAuthor?: string | null;
  readonly trackDurationSeconds: number;
  readonly embeddedLyrics: EmbeddedLyricsData | null;
  readonly providerOverride?: LyricsProvider;
  /** Falso enquanto não há música (ou a duração ainda não é conhecida): nada é carregado. */
  readonly enabled?: boolean;
}

export interface TrackLyricsController {
  readonly trackKey: string;
  readonly rawTitle: string;
  readonly trackDurationSeconds: number;
  /** Título limpo para busca (sem "slowed", "(Ao Vivo)" etc.). */
  readonly queryTitle: string;
  /** Artista limpo para busca (pode ser vazio). */
  readonly queryArtist: string;
  readonly record: StoredLyricsRecord | null;
  readonly parsedLyrics: ParsedLyrics;
  readonly candidates: readonly LyricsCandidate[];
  readonly searching: boolean;
  readonly searchError: string | null;
  persistRecord(next: StoredLyricsRecord): void;
  deleteRecord(): void;
  search(titleQuery: string, artistQuery: string, autoSelectFirst: boolean): Promise<void>;
  candidateToRecord(candidate: LyricsCandidate): StoredLyricsRecord;
}

export function loadLyricsSettings(): LyricsSettings {
  const android = getAndroidBridge();
  if (android?.getLyricsSettingsJson) {
    return parseLyricsSettingsJson(android.getLyricsSettingsJson());
  }
  return loadLyricsSettingsFallback();
}

function loadStoredForTrack(key: string): StoredLyricsRecord | null {
  const android = getAndroidBridge();
  if (android?.loadLyricsJson) {
    return parseStoredLyricsJson(android.loadLyricsJson(key));
  }
  return loadLyricsCacheFallback(key);
}

function saveStoredRecord(next: StoredLyricsRecord): void {
  const android = getAndroidBridge();
  if (android?.saveLyricsJson) {
    android.saveLyricsJson(next.trackKey, JSON.stringify(next));
  } else {
    saveLyricsCacheFallback(next);
  }
}

function deleteStoredRecord(key: string): void {
  const android = getAndroidBridge();
  if (android?.deleteLyrics) {
    android.deleteLyrics(key);
  } else {
    deleteLyricsCacheFallback(key);
  }
}

/**
 * Índice da linha sincronizada que está tocando em `currentTime` (tempo do áudio),
 * respeitando o atraso salvo, a tag `[offset:]` e a proporção de duração.
 * Devolve -1 se a letra não for sincronizada ou se nenhuma linha começou ainda.
 */
export function findActiveLineForTrackTime(
  record: StoredLyricsRecord | null,
  parsed: ParsedLyrics,
  currentTime: number,
  trackDurationSeconds: number,
): number {
  if (!record || !parsed.synced || parsed.lines.length === 0) return -1;
  const mapped = mapLyricsTime(currentTime, {
    offsetSeconds: record.offsetSeconds,
    offsetTagSeconds: parsed.offsetTagSeconds,
    trackDurationSeconds,
    lyricsDurationSeconds: record.durationSeconds,
    useDurationRatio: record.useDurationRatio,
  });
  return findActiveLyricsLineIndex(parsed.lines, mapped);
}

const YOUTUBE_TRACK_KEY_REGEX = /^yt-[A-Za-z0-9_-]{11}$/;

export function useTrackLyrics({
  trackKey,
  rawTitle,
  rawAuthor,
  trackDurationSeconds,
  embeddedLyrics,
  providerOverride,
  enabled = true,
}: TrackLyricsParams): TrackLyricsController {
  const cleaned = useMemo(() => cleanLyricsTrackTitle(rawTitle), [rawTitle]);
  const isSpeedVariant = useMemo(() => hasSpeedVariantTag(rawTitle), [rawTitle]);
  const queryArtist = useMemo(
    () => cleaned.inferredArtist || cleanLyricsArtistName(rawAuthor) || '',
    [rawAuthor, cleaned.inferredArtist],
  );
  const queryTitle = cleaned.title || rawTitle;

  // A letra fica guardada junto com a faixa a que pertence.
  const [loaded, setLoaded] = useState<{
    readonly key: string;
    readonly record: StoredLyricsRecord | null;
  }>({ key: '', record: null });
  const [candidates, setCandidates] = useState<readonly LyricsCandidate[]>([]);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const searchTokenRef = useRef(0);

  // Valores mais recentes para as funções assíncronas (evita closures antigas).
  const latestRef = useRef({
    trackKey,
    trackDurationSeconds,
    isSpeedVariant,
    providerOverride,
  });
  latestRef.current = { trackKey, trackDurationSeconds, isSpeedVariant, providerOverride };

  const persistRecord = useCallback((next: StoredLyricsRecord): void => {
    saveStoredRecord(next);
    setLoaded({ key: latestRef.current.trackKey, record: next });
  }, []);

  const deleteRecord = useCallback((): void => {
    const key = latestRef.current.trackKey;
    deleteStoredRecord(key);
    setLoaded({ key, record: null });
  }, []);

  const candidateToRecord = useCallback((cand: LyricsCandidate): StoredLyricsRecord => {
    const { trackKey: key, trackDurationSeconds: duration, isSpeedVariant: speedVariant } =
      latestRef.current;
    const shouldUseRatio =
      speedVariant &&
      duration > 1 &&
      cand.durationSeconds > 1 &&
      Math.abs(cand.durationSeconds - duration) / cand.durationSeconds >= 0.08;
    return {
      version: LYRICS_STORAGE_VERSION,
      trackKey: key,
      title: cand.trackName,
      artist: cand.artistName,
      durationSeconds: cand.durationSeconds,
      syncedLyrics: cand.syncedLyrics,
      plainLyrics: cand.plainLyrics,
      source: cand.source,
      offsetSeconds: 0,
      useDurationRatio: shouldUseRatio,
      savedAtMs: Date.now(),
    };
  }, []);

  const search = useCallback(
    async (titleQuery: string, artistQuery: string, autoSelectFirst: boolean): Promise<void> => {
      const token = ++searchTokenRef.current;
      setSearching(true);
      setSearchError(null);
      const latest = latestRef.current;
      let provider: LyricsProvider;
      if (latest.providerOverride) {
        provider = latest.providerOverride;
      } else {
        const android = getAndroidBridge();
        provider = android?.requestLyricsSearch
          ? createRateLimitedLyricsProvider(createAndroidBridgeLyricsProvider(android))
          : createRateLimitedLyricsProvider(
              createLrclibProvider({ baseUrl: loadLyricsSettings().providerBaseUrl }),
            );
      }
      const rankingTarget = {
        trackName: titleQuery,
        artistName: artistQuery,
        durationSeconds: latest.trackDurationSeconds,
        ignoreDurationPenalty: latest.isSpeedVariant,
      };

      // Etapa 15.3: faixas do YouTube vão para a busca em cadeia do app (LRCLIB, YouTube Music
      // e legenda automática), que já tenta outras formas sozinha; repetir custaria ~20 s.
      const chainTrackKey = YOUTUBE_TRACK_KEY_REGEX.test(latest.trackKey) ? latest.trackKey : undefined;
      const usesChain =
        Boolean(chainTrackKey) &&
        !latest.providerOverride &&
        typeof getAndroidBridge()?.requestLyricsChainSearch === 'function';

      let res = await provider.search(
        chainTrackKey
          ? {
              trackName: titleQuery,
              artistName: artistQuery,
              trackKey: chainTrackKey,
              durationSeconds: latest.trackDurationSeconds,
            }
          : { trackName: titleQuery, artistName: artistQuery },
      );
      if (token !== searchTokenRef.current) return;

      let ranked = res.ok ? chooseBestLyricsCandidates(res.candidates, rankingTarget) : [];

      const trimmedArtist = usesChain ? '' : artistQuery.trim();
      if (res.ok && ranked.length === 0 && trimmedArtist.length > 0) {
        const primaryArtist = extractPrimaryArtistName(trimmedArtist);
        if (primaryArtist && primaryArtist.toLowerCase() !== trimmedArtist.toLowerCase()) {
          res = await provider.search({ trackName: titleQuery, artistName: primaryArtist });
          if (token !== searchTokenRef.current) return;
          if (res.ok) {
            ranked = chooseBestLyricsCandidates(res.candidates, rankingTarget);
          }
        }
      }

      if (res.ok && ranked.length === 0 && trimmedArtist.length > 0) {
        res = await provider.search({ trackName: titleQuery, artistName: '' });
        if (token !== searchTokenRef.current) return;
        if (res.ok) {
          ranked = chooseBestLyricsCandidates(res.candidates, rankingTarget);
        }
      }

      setSearching(false);

      if (!res.ok) {
        setSearchError(res.error ?? 'Não foi possível buscar a letra agora.');
        setCandidates([]);
        return;
      }

      setCandidates(ranked);

      if (ranked.length === 0) {
        setSearchError('Nenhuma letra encontrada para este título.');
        return;
      }
      if (autoSelectFirst) {
        persistRecord(candidateToRecord(ranked[0]!));
      }
    },
    [candidateToRecord, persistRecord],
  );

  useEffect(() => {
    searchTokenRef.current += 1;
    setCandidates([]);
    setSearchError(null);
    setSearching(false);

    if (!enabled || !trackKey) {
      setLoaded({ key: '', record: null });
      return;
    }

    // Camada 1: cache salvo no aparelho
    const cached = loadStoredForTrack(trackKey);
    if (cached) {
      setLoaded({ key: trackKey, record: cached });
      return;
    }

    // Camada 1b: letra embutida nas tags do arquivo (USLT/SYLT/©lyr/LYRICS)
    if (embeddedLyrics && (embeddedLyrics.syncedLyrics || embeddedLyrics.plainLyrics)) {
      persistRecord({
        version: LYRICS_STORAGE_VERSION,
        trackKey,
        title: queryTitle,
        artist: queryArtist,
        durationSeconds: Math.round(trackDurationSeconds),
        syncedLyrics: embeddedLyrics.syncedLyrics,
        plainLyrics: embeddedLyrics.plainLyrics,
        source: 'embedded',
        offsetSeconds: 0,
        useDurationRatio: false,
        savedAtMs: Date.now(),
      });
      return;
    }

    // Camada 2: busca online
    setLoaded({ key: trackKey, record: null });
    if (queryTitle.trim()) {
      void search(queryTitle, queryArtist, true);
    }
    // Executa quando muda a faixa aberta; alterações manuais salvam no cache
    // eslint-disable-next-line react-hooks/exhaustive-deps
    // Compara a letra embutida pelo conteúdo, não pelo objeto.
  }, [trackKey, embeddedLyrics?.syncedLyrics, embeddedLyrics?.plainLyrics, enabled]);

  // Nunca devolve a letra da faixa anterior no instante da troca de música.
  const currentRecord = loaded.key === trackKey ? loaded.record : null;
  const parsedLyrics = useMemo(
    () => parseLrc(currentRecord?.syncedLyrics || currentRecord?.plainLyrics || ''),
    [currentRecord],
  );

  return useMemo(
    () => ({
      trackKey,
      rawTitle,
      trackDurationSeconds,
      queryTitle,
      queryArtist,
      record: currentRecord,
      parsedLyrics,
      candidates,
      searching,
      searchError,
      persistRecord,
      deleteRecord,
      search,
      candidateToRecord,
    }),
    [
      trackKey,
      rawTitle,
      trackDurationSeconds,
      queryTitle,
      queryArtist,
      currentRecord,
      parsedLyrics,
      candidates,
      searching,
      searchError,
      persistRecord,
      deleteRecord,
      search,
      candidateToRecord,
    ],
  );
}
