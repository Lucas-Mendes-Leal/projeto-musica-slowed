import {
  FileText,
  FolderOpen,
  Minus,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  Settings2,
  Trash2,
} from 'lucide-react';
import { useEffect, useMemo, useRef, useState, type ChangeEvent, type FormEvent } from 'react';
import { getAndroidBridge } from '../../android/androidBridge.js';
import {
  DEFAULT_LRCLIB_BASE_URL,
  LYRICS_OFFSET_MAX_SECONDS,
  LYRICS_OFFSET_MIN_SECONDS,
  LYRICS_OFFSET_STEP_SECONDS,
  LYRICS_STORAGE_VERSION,
  chooseBestLyricsCandidates,
  cleanLyricsArtistName,
  cleanLyricsTrackTitle,
  convertVttOrSrtToLrc,
  createAndroidBridgeLyricsProvider,
  createLrclibProvider,
  createRateLimitedLyricsProvider,
  deleteLyricsCacheFallback,
  extractPrimaryArtistName,
  findActiveLyricsLineIndex,
  hasSpeedVariantTag,
  loadLyricsCacheFallback,
  loadLyricsSettingsFallback,
  mapLyricsLineToTrackTime,
  mapLyricsTime,
  parseLrc,
  parseLyricsSettingsJson,
  parseStoredLyricsJson,
  sanitizeLyricsProviderBaseUrl,
  saveLyricsCacheFallback,
  saveLyricsSettingsFallback,
  type EmbeddedLyricsData,
  type LyricsCandidate,
  type LyricsProvider,
  type LyricsSettings,
  type LyricsSourceKind,
  type StoredLyricsRecord,
} from '../lyrics';

interface LyricsPanelProps {
  readonly trackKey: string;
  readonly rawTitle: string;
  readonly rawAuthor?: string | null;
  readonly trackDurationSeconds: number;
  readonly currentTime: number;
  readonly embeddedLyrics: EmbeddedLyricsData | null;
  readonly providerOverride?: LyricsProvider;
  readonly onSeek: (seconds: number) => void;
}

function sourceLabel(source: LyricsSourceKind): string {
  switch (source) {
    case 'embedded':
      return 'Tag do áudio (offline)';
    case 'youtube-subtitles':
      return 'Legenda do vídeo (offline)';
    case 'imported-lrc':
      return 'Arquivo .lrc (offline)';
    case 'manual':
      return 'Manual (offline)';
    case 'custom-provider':
      return 'Provedor próprio';
    case 'lrclib':
      return 'LRCLIB (salva no aparelho)';
    case 'cache':
    default:
      return 'Salva no aparelho';
  }
}

export function LyricsPanel({
  trackKey,
  rawTitle,
  rawAuthor,
  trackDurationSeconds,
  currentTime,
  embeddedLyrics,
  providerOverride,
  onSeek,
}: LyricsPanelProps) {
  const cleaned = useMemo(() => cleanLyricsTrackTitle(rawTitle), [rawTitle]);
  const isSpeedVariant = useMemo(() => hasSpeedVariantTag(rawTitle), [rawTitle]);
  const cleanedArtist = useMemo(
    () => cleaned.inferredArtist || cleanLyricsArtistName(rawAuthor) || '',
    [rawAuthor, cleaned.inferredArtist],
  );

  const [record, setRecord] = useState<StoredLyricsRecord | null>(null);
  const [candidates, setCandidates] = useState<readonly LyricsCandidate[]>([]);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [showAlternatives, setShowAlternatives] = useState(false);
  const [showManualEditor, setShowManualEditor] = useState(false);
  const [showSettings, setShowSettings] = useState(false);
  const [manualText, setManualText] = useState('');
  const [searchTitleInput, setSearchTitleInput] = useState(cleaned.title || rawTitle);
  const [searchArtistInput, setSearchArtistInput] = useState(cleanedArtist);
  const [settings, setSettings] = useState<LyricsSettings>(() => {
    const android = getAndroidBridge();
    if (android?.getLyricsSettingsJson) {
      return parseLyricsSettingsJson(android.getLyricsSettingsJson());
    }
    return loadLyricsSettingsFallback();
  });
  const [providerUrlInput, setProviderUrlInput] = useState(settings.providerBaseUrl);

  const importInputRef = useRef<HTMLInputElement | null>(null);
  const searchTokenRef = useRef(0);

  function loadStoredForTrack(key: string): StoredLyricsRecord | null {
    const android = getAndroidBridge();
    if (android?.loadLyricsJson) {
      return parseStoredLyricsJson(android.loadLyricsJson(key));
    }
    return loadLyricsCacheFallback(key);
  }

  function persistRecord(next: StoredLyricsRecord): void {
    const android = getAndroidBridge();
    if (android?.saveLyricsJson) {
      android.saveLyricsJson(next.trackKey, JSON.stringify(next));
    } else {
      saveLyricsCacheFallback(next);
    }
    setRecord(next);
  }

  function deleteRecordForTrack(key: string): void {
    const android = getAndroidBridge();
    if (android?.deleteLyrics) {
      android.deleteLyrics(key);
    } else {
      deleteLyricsCacheFallback(key);
    }
    setRecord(null);
  }

  function resolveActiveProvider(baseUrl: string): LyricsProvider {
    if (providerOverride) return providerOverride;
    const android = getAndroidBridge();
    if (android?.requestLyricsSearch) {
      return createRateLimitedLyricsProvider(createAndroidBridgeLyricsProvider(android));
    }
    return createRateLimitedLyricsProvider(createLrclibProvider({ baseUrl }));
  }

  function candidateToRecord(cand: LyricsCandidate): StoredLyricsRecord {
    const shouldUseRatio =
      isSpeedVariant &&
      trackDurationSeconds > 1 &&
      cand.durationSeconds > 1 &&
      Math.abs(cand.durationSeconds - trackDurationSeconds) / cand.durationSeconds >= 0.08;
    return {
      version: LYRICS_STORAGE_VERSION,
      trackKey,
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
  }

  async function runOnlineSearch(
    titleQuery: string,
    artistQuery: string,
    autoSelectFirst: boolean,
  ): Promise<void> {
    const token = ++searchTokenRef.current;
    setSearching(true);
    setSearchError(null);
    const provider = resolveActiveProvider(settings.providerBaseUrl);
    const rankingTarget = {
      trackName: titleQuery,
      artistName: artistQuery,
      durationSeconds: trackDurationSeconds,
      ignoreDurationPenalty: isSpeedVariant,
    };

    let res = await provider.search({
      trackName: titleQuery,
      artistName: artistQuery,
    });
    if (token !== searchTokenRef.current) return;

    let ranked = res.ok ? chooseBestLyricsCandidates(res.candidates, rankingTarget) : [];

    const trimmedArtist = artistQuery.trim();
    if (res.ok && ranked.length === 0 && trimmedArtist.length > 0) {
      const primaryArtist = extractPrimaryArtistName(trimmedArtist);
      if (primaryArtist && primaryArtist.toLowerCase() !== trimmedArtist.toLowerCase()) {
        res = await provider.search({
          trackName: titleQuery,
          artistName: primaryArtist,
        });
        if (token !== searchTokenRef.current) return;
        if (res.ok) {
          ranked = chooseBestLyricsCandidates(res.candidates, rankingTarget);
        }
      }
    }

    if (res.ok && ranked.length === 0 && trimmedArtist.length > 0) {
      res = await provider.search({
        trackName: titleQuery,
        artistName: '',
      });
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
  }

  useEffect(() => {
    searchTokenRef.current += 1;
    setCandidates([]);
    setSearchError(null);
    setShowAlternatives(false);
    setShowManualEditor(false);
    setSearchTitleInput(cleaned.title || rawTitle);
    setSearchArtistInput(cleanedArtist);

    // Camada 1: cache salvo no aparelho
    const cached = loadStoredForTrack(trackKey);
    if (cached) {
      setRecord(cached);
      return;
    }

    // Camada 1b: letra embutida nas tags do arquivo (USLT/SYLT/©lyr/LYRICS)
    if (embeddedLyrics && (embeddedLyrics.syncedLyrics || embeddedLyrics.plainLyrics)) {
      const fromTag: StoredLyricsRecord = {
        version: LYRICS_STORAGE_VERSION,
        trackKey,
        title: cleaned.title || rawTitle,
        artist: cleanedArtist,
        durationSeconds: Math.round(trackDurationSeconds),
        syncedLyrics: embeddedLyrics.syncedLyrics,
        plainLyrics: embeddedLyrics.plainLyrics,
        source: 'embedded',
        offsetSeconds: 0,
        useDurationRatio: false,
        savedAtMs: Date.now(),
      };
      persistRecord(fromTag);
      return;
    }

    setRecord(null);
    const queryTitle = cleaned.title || rawTitle;
    if (queryTitle.trim()) {
      void runOnlineSearch(queryTitle, cleanedArtist, true);
    }
    // Executa quando muda a faixa aberta; alterações manuais salvam no cache
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [trackKey, embeddedLyrics]);

  const parsedLyrics = useMemo(() => {
    const raw = record?.syncedLyrics || record?.plainLyrics || '';
    return parseLrc(raw);
  }, [record]);

  const mappedTimeSeconds = useMemo(
    () =>
      mapLyricsTime(currentTime, {
        offsetSeconds: record?.offsetSeconds ?? 0,
        offsetTagSeconds: parsedLyrics.offsetTagSeconds,
        trackDurationSeconds,
        lyricsDurationSeconds: record?.durationSeconds ?? 0,
        useDurationRatio: record?.useDurationRatio ?? false,
      }),
    [currentTime, record, parsedLyrics.offsetTagSeconds, trackDurationSeconds],
  );

  const activeLineIndex = useMemo(() => {
    if (!parsedLyrics.synced) return -1;
    return findActiveLyricsLineIndex(parsedLyrics.lines, mappedTimeSeconds);
  }, [parsedLyrics.synced, parsedLyrics.lines, mappedTimeSeconds]);

  function handleOffsetDelta(delta: number): void {
    if (!record) return;
    const nextOffset = Math.min(
      LYRICS_OFFSET_MAX_SECONDS,
      Math.max(LYRICS_OFFSET_MIN_SECONDS, Math.round((record.offsetSeconds + delta) * 10) / 10),
    );
    persistRecord({ ...record, offsetSeconds: nextOffset, savedAtMs: Date.now() });
  }

  function handleResetOffset(): void {
    if (!record) return;
    persistRecord({ ...record, offsetSeconds: 0, savedAtMs: Date.now() });
  }

  function handleToggleDurationRatio(): void {
    if (!record) return;
    persistRecord({
      ...record,
      useDurationRatio: !record.useDurationRatio,
      savedAtMs: Date.now(),
    });
  }

  function handleManualSave(event: FormEvent): void {
    event.preventDefault();
    const trimmed = manualText.trim();
    if (!trimmed) return;
    const parsed = parseLrc(trimmed);
    persistRecord({
      version: LYRICS_STORAGE_VERSION,
      trackKey,
      title: cleaned.title || rawTitle,
      artist: cleanedArtist,
      durationSeconds: Math.round(trackDurationSeconds),
      syncedLyrics: parsed.synced ? trimmed : null,
      plainLyrics: parsed.synced ? parsed.plainText || trimmed : trimmed,
      source: 'manual',
      offsetSeconds: 0,
      useDurationRatio: false,
      savedAtMs: Date.now(),
    });
    setShowManualEditor(false);
  }

  async function handleImportFile(event: ChangeEvent<HTMLInputElement>): Promise<void> {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    const rawText = await file.text().catch(() => '');
    if (!rawText.trim()) return;
    const lowerName = file.name.toLowerCase();
    const normalizedText =
      lowerName.endsWith('.vtt') || lowerName.endsWith('.srt')
        ? convertVttOrSrtToLrc(rawText) || rawText
        : rawText;
    const parsed = parseLrc(normalizedText);
    persistRecord({
      version: LYRICS_STORAGE_VERSION,
      trackKey,
      title: cleaned.title || rawTitle,
      artist: cleanedArtist,
      durationSeconds: Math.round(trackDurationSeconds),
      syncedLyrics: parsed.synced ? normalizedText : null,
      plainLyrics: parsed.synced ? parsed.plainText || normalizedText : normalizedText,
      source: 'imported-lrc',
      offsetSeconds: 0,
      useDurationRatio: false,
      savedAtMs: Date.now(),
    });
    setShowManualEditor(false);
    setShowAlternatives(false);
  }

  function persistSettings(next: LyricsSettings): void {
    const android = getAndroidBridge();
    if (android?.setLyricsSettingsJson) {
      android.setLyricsSettingsJson(JSON.stringify(next));
    } else {
      saveLyricsSettingsFallback(next);
    }
    setSettings(next);
    setProviderUrlInput(next.providerBaseUrl);
  }

  function handleSaveProviderUrl(event: FormEvent): void {
    event.preventDefault();
    persistSettings({
      ...settings,
      providerBaseUrl: sanitizeLyricsProviderBaseUrl(providerUrlInput),
    });
  }

  function handleCustomSearchSubmit(event: FormEvent): void {
    event.preventDefault();
    const titleQuery = searchTitleInput.trim();
    if (!titleQuery) return;
    void runOnlineSearch(titleQuery, searchArtistInput.trim(), false);
  }

  return (
    <section
      aria-label="Letra da música"
      className="space-y-3 rounded-2xl border border-studio-border bg-studio-bg/70 p-4"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <FileText className="h-4 w-4 text-violet-300" aria-hidden="true" />
          <h3 className="text-sm font-semibold text-gray-100">Letra da música</h3>
          {record && (
            <span className="rounded-full border border-violet-500/40 bg-violet-500/15 px-2.5 py-0.5 text-[11px] font-medium text-violet-200">
              {sourceLabel(record.source)}
            </span>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-1.5">
          <button
            type="button"
            onClick={() => {
              setShowAlternatives((prev) => {
                const next = !prev;
                if (next && candidates.length === 0 && !searching) {
                  void runOnlineSearch(
                    searchTitleInput.trim() || cleaned.title || rawTitle,
                    searchArtistInput.trim(),
                    false,
                  );
                }
                return next;
              });
            }}
            className="min-h-[36px] rounded-xl border border-studio-border bg-studio-card px-2.5 text-xs font-medium text-gray-200 hover:border-violet-500/60 hover:text-white"
          >
            {record ? 'Não é esta' : 'Buscar letra'}
          </button>

          <button
            type="button"
            onClick={() => importInputRef.current?.click()}
            className="inline-flex min-h-[36px] items-center gap-1 rounded-xl border border-studio-border bg-studio-card px-2.5 text-xs font-medium text-gray-200 hover:border-cyan-400/60 hover:text-white"
          >
            <FolderOpen className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Importar .lrc</span>
          </button>

          <button
            type="button"
            onClick={() => {
              setManualText(record?.syncedLyrics || record?.plainLyrics || '');
              setShowManualEditor((prev) => !prev);
            }}
            className="inline-flex min-h-[36px] items-center gap-1 rounded-xl border border-studio-border bg-studio-card px-2.5 text-xs font-medium text-gray-200 hover:border-violet-500/60 hover:text-white"
          >
            <Pencil className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Colar / editar</span>
          </button>

          <button
            type="button"
            onClick={() => setShowSettings((prev) => !prev)}
            aria-label="Opções de letra"
            className="inline-flex min-h-[36px] items-center gap-1 rounded-xl border border-studio-border bg-studio-card px-2.5 text-xs font-medium text-gray-300 hover:border-cyan-400/60 hover:text-white"
          >
            <Settings2 className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Opções</span>
          </button>

          {record && (
            <button
              type="button"
              onClick={() => deleteRecordForTrack(trackKey)}
              aria-label="Apagar letra"
              className="inline-flex min-h-[36px] items-center gap-1 rounded-xl border border-rose-500/40 bg-rose-500/10 px-2.5 text-xs font-medium text-rose-200 hover:bg-rose-500/20"
            >
              <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
            </button>
          )}
        </div>
      </div>

      <input
        ref={importInputRef}
        type="file"
        accept=".lrc,.txt,.vtt,.srt"
        aria-label="Importar arquivo de letra (.lrc, .txt, .vtt ou .srt)"
        onChange={(e) => void handleImportFile(e)}
        className="sr-only"
      />

      {showSettings && (
        <div className="space-y-3 rounded-xl border border-studio-border bg-studio-card p-3 text-xs">
          <label className="flex cursor-pointer items-center gap-2 text-gray-200">
            <input
              type="checkbox"
              checked={settings.autoFetchOnDownload}
              onChange={(e) =>
                persistSettings({ ...settings, autoFetchOnDownload: e.target.checked })
              }
              className="h-4 w-4 rounded border-studio-border bg-studio-bg text-violet-500"
            />
            <span>Buscar letra automaticamente ao baixar música</span>
          </label>

          <form onSubmit={handleSaveProviderUrl} className="flex flex-wrap items-center gap-2">
            <input
              type="url"
              value={providerUrlInput}
              onChange={(e) => setProviderUrlInput(e.target.value)}
              aria-label="Endereço do provedor de letras"
              placeholder={DEFAULT_LRCLIB_BASE_URL}
              className="min-h-[38px] flex-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 text-xs text-gray-100"
            />
            <button
              type="submit"
              className="min-h-[38px] rounded-lg border border-studio-border bg-studio-bg px-3 font-semibold text-gray-200 hover:border-cyan-400/60"
            >
              Salvar opções
            </button>
            <button
              type="button"
              onClick={() =>
                persistSettings({
                  ...settings,
                  providerBaseUrl: DEFAULT_LRCLIB_BASE_URL,
                })
              }
              className="min-h-[38px] rounded-lg border border-studio-border bg-studio-bg px-2.5 text-gray-300 hover:text-white"
            >
              Padrão
            </button>
          </form>

          <p className="text-[11px] text-gray-400">
            Na busca online, enviamos apenas o nome da música e do artista. A letra fica salva no aparelho para abrir sem internet.
          </p>
        </div>
      )}

      {showAlternatives && (
        <div className="space-y-2.5 rounded-xl border border-studio-border bg-studio-card p-3">
          <form onSubmit={handleCustomSearchSubmit} className="flex flex-wrap gap-2">
            <input
              type="text"
              value={searchTitleInput}
              onChange={(e) => setSearchTitleInput(e.target.value)}
              placeholder="Nome da música"
              aria-label="Nome da música para buscar letra"
              className="min-h-[38px] flex-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 text-xs text-gray-100"
            />
            <input
              type="text"
              value={searchArtistInput}
              onChange={(e) => setSearchArtistInput(e.target.value)}
              placeholder="Artista (opcional)"
              aria-label="Artista para buscar letra"
              className="min-h-[38px] flex-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 text-xs text-gray-100"
            />
            <button
              type="submit"
              disabled={searching}
              className="inline-flex min-h-[38px] items-center gap-1 rounded-lg bg-violet-600 px-3 text-xs font-semibold text-white hover:bg-violet-500 disabled:opacity-50"
            >
              <Search className="h-3.5 w-3.5" aria-hidden="true" />
              <span>{searching ? 'Buscando...' : 'Buscar'}</span>
            </button>
          </form>

          {candidates.length > 0 && (
            <ul className="max-h-44 space-y-1.5 overflow-y-auto">
              {candidates.map((cand) => (
                <li key={cand.id}>
                  <button
                    type="button"
                    onClick={() => {
                      persistRecord(candidateToRecord(cand));
                      setShowAlternatives(false);
                    }}
                    className="flex w-full items-center justify-between gap-2 rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-left text-xs hover:border-violet-400"
                  >
                    <div className="min-w-0">
                      <p className="truncate font-semibold text-gray-100">{cand.trackName}</p>
                      <p className="truncate text-[11px] text-gray-400">
                        {cand.artistName || 'Artista desconhecido'}
                        {cand.durationSeconds > 0 ? ` · ${Math.floor(cand.durationSeconds / 60)}:${String(cand.durationSeconds % 60).padStart(2, '0')}` : ''}
                      </p>
                    </div>
                    <span className="shrink-0 rounded-full bg-violet-500/20 px-2 py-0.5 text-[10px] font-semibold text-violet-200">
                      {cand.syncedLyrics ? 'Sincronizada' : 'Texto'}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      {showManualEditor && (
        <form onSubmit={handleManualSave} className="space-y-2 rounded-xl border border-studio-border bg-studio-card p-3">
          <textarea
            rows={5}
            value={manualText}
            onChange={(e) => setManualText(e.target.value)}
            placeholder="Cole a letra ou formato .lrc ([00:12.50]Verso...)"
            aria-label="Texto da letra para salvar offline"
            className="w-full rounded-lg border border-studio-border bg-studio-bg p-2.5 text-xs text-gray-100"
          />
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setShowManualEditor(false)}
              className="min-h-[38px] rounded-lg border border-studio-border px-3 text-xs text-gray-300"
            >
              Cancelar
            </button>
            <button
              type="submit"
              className="min-h-[38px] rounded-lg bg-violet-600 px-3 text-xs font-semibold text-white hover:bg-violet-500"
            >
              Salvar no aparelho
            </button>
          </div>
        </form>
      )}

      {record && parsedLyrics.synced && (
        <div className="flex flex-wrap items-center gap-2 rounded-xl border border-studio-border bg-studio-card/70 px-3 py-2 text-xs">
          <button
            type="button"
            onClick={() => handleOffsetDelta(-LYRICS_OFFSET_STEP_SECONDS)}
            className="inline-flex min-h-[34px] items-center gap-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 text-gray-200 hover:border-cyan-400"
          >
            <Minus className="h-3 w-3" aria-hidden="true" />
            <span>Adiantar (-0,5 s)</span>
          </button>

          <button
            type="button"
            onClick={() => handleOffsetDelta(LYRICS_OFFSET_STEP_SECONDS)}
            className="inline-flex min-h-[34px] items-center gap-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 text-gray-200 hover:border-cyan-400"
          >
            <Plus className="h-3 w-3" aria-hidden="true" />
            <span>Atrasar (+0,5 s)</span>
          </button>

          {record.offsetSeconds !== 0 && (
            <button
              type="button"
              onClick={handleResetOffset}
              className="inline-flex min-h-[34px] items-center gap-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 text-cyan-200"
            >
              <RefreshCw className="h-3 w-3" aria-hidden="true" />
              <span>{`${record.offsetSeconds > 0 ? '+' : ''}${record.offsetSeconds.toFixed(1)} s · Zerar`}</span>
            </button>
          )}

          {record.durationSeconds > 0 && trackDurationSeconds > 0 && (
            <button
              type="button"
              aria-pressed={record.useDurationRatio}
              onClick={handleToggleDurationRatio}
              className={`min-h-[34px] rounded-lg border px-2.5 font-medium ${
                record.useDurationRatio
                  ? 'border-cyan-400 bg-cyan-500/20 text-cyan-100'
                  : 'border-studio-border bg-studio-bg text-gray-300'
              }`}
            >
              Ajustar duração (áudio já lento)
            </button>
          )}
        </div>
      )}

      {searching && !record && (
        <p className="py-4 text-center text-xs text-gray-400">
          Procurando letra para “{searchTitleInput}”...
        </p>
      )}

      {searchError && !record && !searching && (
        <p className="rounded-xl border border-amber-500/30 bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
          {searchError}
        </p>
      )}

      {record && parsedLyrics.synced && (
        <div
          aria-label="Linhas sincronizadas"
          className="max-h-72 space-y-1 overflow-y-auto pr-1"
        >
          {parsedLyrics.lines.map((line, index) => {
            const isActive = index === activeLineIndex;
            return (
              <button
                key={`${index}-${line.timeSeconds}`}
                type="button"
                aria-current={isActive ? 'true' : undefined}
                onClick={() =>
                  onSeek(
                    mapLyricsLineToTrackTime(line.timeSeconds, {
                      offsetSeconds: record.offsetSeconds,
                      offsetTagSeconds: parsedLyrics.offsetTagSeconds,
                      trackDurationSeconds,
                      lyricsDurationSeconds: record.durationSeconds,
                      useDurationRatio: record.useDurationRatio,
                    }),
                  )
                }
                className={`block w-full rounded-xl px-3 py-2 text-left text-sm transition ${
                  isActive
                    ? 'bg-violet-600/25 font-semibold text-white ring-1 ring-violet-400/70'
                    : 'text-gray-300 hover:bg-white/5 hover:text-white'
                }`}
              >
                {line.text || '♪'}
              </button>
            );
          })}
        </div>
      )}

      {record && !parsedLyrics.synced && (
        <div className="max-h-72 overflow-y-auto whitespace-pre-line rounded-xl bg-studio-card/50 p-3 text-sm leading-relaxed text-gray-200">
          {parsedLyrics.plainText}
        </div>
      )}
    </section>
  );
}
