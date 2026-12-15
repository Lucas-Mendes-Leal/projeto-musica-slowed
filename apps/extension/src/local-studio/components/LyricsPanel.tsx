import {
  FileText,
  FolderOpen,
  LocateFixed,
  Minus,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  Settings2,
  Trash2,
} from 'lucide-react';
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent,
} from 'react';
import { PcAiLyricsRow } from './PcAiLyricsRow';
import { getAndroidBridge } from '../../android/androidBridge.js';
import {
  DEFAULT_LRCLIB_BASE_URL,
  LYRICS_OFFSET_MAX_SECONDS,
  LYRICS_OFFSET_MIN_SECONDS,
  LYRICS_OFFSET_STEP_SECONDS,
  LYRICS_STORAGE_VERSION,
  convertVttOrSrtToLrc,
  letrasSearchUrl,
  mapLyricsLineToTrackTime,
  parseLrc,
  pickLyricsFromLetras,
  sanitizeLyricsProviderBaseUrl,
  saveLyricsSettingsFallback,
  type LyricsSettings,
  type LyricsSourceKind,
} from '../lyrics';
import {
  findActiveLineForTrackTime,
  loadLyricsSettings,
  useTrackLyrics,
  type TrackLyricsController,
  type TrackLyricsParams,
} from '../useTrackLyrics';

/** Tempo máximo de uma rolagem suave feita pelo app (Etapa 16.2). */
export const LYRICS_AUTO_SCROLL_GUARD_MS = 1200;
/** Quanto o dedo precisa andar na caixa da letra para contar como rolagem da pessoa. */
const LYRICS_TOUCH_SCROLL_THRESHOLD_PX = 8;

/** Posição de rolagem que deixa a linha no meio da caixa. */
export function centeredLyricsScrollTop(
  lineOffsetTop: number,
  lineHeight: number,
  boxHeight: number,
): number {
  return Math.max(0, Math.round(lineOffsetTop - (boxHeight - lineHeight) / 2));
}

interface LyricsPanelCommonProps {
  readonly currentTime: number;
  readonly onSeek: (seconds: number) => void;
}

/**
 * Com `controller`, usa a letra já carregada por `useTrackLyrics` (Etapa 16.1: a mesma
 * letra serve à linha atual do Player). Sem ele, o painel carrega a letra sozinho.
 */
export type LyricsPanelProps = LyricsPanelCommonProps &
  (
    | { readonly controller: TrackLyricsController }
    | (Omit<TrackLyricsParams, 'enabled'> & { readonly controller?: undefined })
  );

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
    case 'youtube-music':
      return 'YouTube Music (letra sem tempo)';
    case 'youtube-auto-captions':
      return 'Legenda automática do YouTube (aproximada)';
    case 'kugou':
      return 'KuGou (com tempo)';
    case 'letras':
      return 'Letras.mus.br (letra sem tempo)';
    case 'ai-aligned':
      return 'Sincronizada por IA no PC (pode ter erros)';
    case 'ai-transcribed':
      return 'Gerada por IA no PC (pode ter erros)';
    case 'cache':
    default:
      return 'Salva no aparelho';
  }
}

export function LyricsPanel(props: LyricsPanelProps) {
  if (props.controller) {
    return (
      <LyricsPanelView
        controller={props.controller}
        currentTime={props.currentTime}
        onSeek={props.onSeek}
      />
    );
  }
  return <StandaloneLyricsPanel {...props} />;
}

function StandaloneLyricsPanel({
  currentTime,
  onSeek,
  controller: _unused,
  ...params
}: LyricsPanelCommonProps & Omit<TrackLyricsParams, 'enabled'> & { readonly controller?: undefined }) {
  const controller = useTrackLyrics(params);
  return <LyricsPanelView controller={controller} currentTime={currentTime} onSeek={onSeek} />;
}

function LyricsPanelView({
  controller,
  currentTime,
  onSeek,
}: LyricsPanelCommonProps & { readonly controller: TrackLyricsController }) {
  const {
    trackKey,
    trackDurationSeconds,
    queryTitle,
    queryArtist,
    record,
    parsedLyrics,
    candidates,
    searching,
    searchError,
    persistRecord,
  } = controller;

  const [showAlternatives, setShowAlternatives] = useState(false);
  const [showManualEditor, setShowManualEditor] = useState(false);
  const [showSettings, setShowSettings] = useState(false);
  const [manualText, setManualText] = useState('');
  const [letrasPasteHint, setLetrasPasteHint] = useState(false);
  const [letrasOpen, setLetrasOpen] = useState(false);
  const [searchTitleInput, setSearchTitleInput] = useState(queryTitle);
  const [searchArtistInput, setSearchArtistInput] = useState(queryArtist);
  const [settings, setSettings] = useState<LyricsSettings>(loadLyricsSettings);
  const [providerUrlInput, setProviderUrlInput] = useState(settings.providerBaseUrl);

  const importInputRef = useRef<HTMLInputElement | null>(null);

  // Etapa 16.2: "Acompanhar" mantém a linha atual no meio da caixa de linhas.
  const [follow, setFollow] = useState(true);
  const linesBoxRef = useRef<HTMLDivElement | null>(null);
  const autoScrollingRef = useRef(false);
  const autoScrollTimerRef = useRef<number | null>(null);
  const touchStartYRef = useRef<number | null>(null);

  const finishAutoScroll = useCallback(() => {
    autoScrollingRef.current = false;
    if (autoScrollTimerRef.current !== null) {
      window.clearTimeout(autoScrollTimerRef.current);
      autoScrollTimerRef.current = null;
    }
  }, []);

  /** Rola só a caixa da letra (nunca a página) até a linha `index`. */
  const scrollBoxToLine = useCallback(
    (index: number) => {
      const box = linesBoxRef.current;
      if (!box) return;
      const line =
        index >= 0 ? box.querySelector<HTMLElement>(`[data-line-index="${index}"]`) : null;
      const top = line
        ? centeredLyricsScrollTop(line.offsetTop, line.offsetHeight, box.clientHeight)
        : 0;
      if (Math.abs(box.scrollTop - top) < 1) return;
      // Marca a rolagem como do app, para o evento de scroll não desligar o Acompanhar.
      autoScrollingRef.current = true;
      if (autoScrollTimerRef.current !== null) window.clearTimeout(autoScrollTimerRef.current);
      autoScrollTimerRef.current = window.setTimeout(finishAutoScroll, LYRICS_AUTO_SCROLL_GUARD_MS);
      if (typeof box.scrollTo === 'function') {
        box.scrollTo({ top, behavior: 'smooth' });
      } else {
        box.scrollTop = top;
      }
    },
    [finishAutoScroll],
  );

  /** A pessoa rolou a letra: o acompanhamento desliga sozinho. */
  const stopFollowingByUser = useCallback(() => {
    finishAutoScroll();
    setFollow(false);
  }, [finishAutoScroll]);

  useEffect(() => finishAutoScroll, [finishAutoScroll]);

  useEffect(() => {
    setFollow(true);
    setShowAlternatives(false);
    setShowManualEditor(false);
    setSearchTitleInput(queryTitle);
    setSearchArtistInput(queryArtist);
    // Só ao trocar de faixa
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [trackKey]);

  function runOnlineSearch(titleQuery: string, artistQuery: string, autoSelectFirst: boolean) {
    return controller.search(titleQuery, artistQuery, autoSelectFirst);
  }

  const activeLineIndex = findActiveLineForTrackTime(
    record,
    parsedLyrics,
    currentTime,
    trackDurationSeconds,
  );

  const hasSyncedLines = Boolean(record && parsedLyrics.synced);
  useEffect(() => {
    if (follow && hasSyncedLines) scrollBoxToLine(activeLineIndex);
  }, [follow, hasSyncedLines, activeLineIndex, scrollBoxToLine]);

  function handleFollowClick(): void {
    setFollow(true);
    scrollBoxToLine(activeLineIndex);
  }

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
      title: queryTitle,
      artist: queryArtist,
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

  // Etapa 15.6: o Letras.mus.br abre na frente do usuário; nada é copiado escondido.
  async function handleOpenLetras(): Promise<void> {
    const title = searchTitleInput.trim() || queryTitle;
    const artist = searchArtistInput.trim() || queryArtist;
    const pending = pickLyricsFromLetras(getAndroidBridge(), title, artist);
    if (!pending) {
      window.open(letrasSearchUrl(title, artist), '_blank', 'noopener,noreferrer');
      setManualText('');
      setLetrasPasteHint(true);
      setShowManualEditor(true);
      return;
    }
    setLetrasOpen(true);
    const picked = await pending.finally(() => setLetrasOpen(false));
    if (!picked) return;
    persistRecord({
      version: LYRICS_STORAGE_VERSION,
      trackKey,
      title: queryTitle,
      artist: queryArtist,
      durationSeconds: Math.round(trackDurationSeconds),
      syncedLyrics: null,
      plainLyrics: picked.text,
      source: 'letras',
      offsetSeconds: 0,
      useDurationRatio: false,
      savedAtMs: Date.now(),
    });
    setShowAlternatives(false);
  }

  // Etapa 15.4.2: letra que voltou da IA do Estúdio no PC.
  function handleAiLyrics(syncedLyrics: string, mode: 'aligned' | 'transcribed'): void {
    const parsed = parseLrc(syncedLyrics);
    persistRecord({
      version: LYRICS_STORAGE_VERSION,
      trackKey,
      title: queryTitle,
      artist: queryArtist,
      durationSeconds: Math.round(trackDurationSeconds),
      syncedLyrics,
      plainLyrics: parsed.plainText || syncedLyrics,
      source: mode === 'aligned' ? 'ai-aligned' : 'ai-transcribed',
      offsetSeconds: 0,
      useDurationRatio: false,
      savedAtMs: Date.now(),
    });
    setShowAlternatives(false);
  }

  const plainLyricsToAlign =
    record && !hasSyncedLines ? record.plainLyrics?.trim() || null : null;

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
      title: queryTitle,
      artist: queryArtist,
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
                    searchTitleInput.trim() || queryTitle,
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
              setLetrasPasteHint(false);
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
              onClick={() => controller.deleteRecord()}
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

      {!showAlternatives && plainLyricsToAlign && (
        <div className="rounded-xl border border-studio-border bg-studio-card p-3">
          <PcAiLyricsRow
            trackKey={trackKey}
            plainLyricsToAlign={plainLyricsToAlign}
            onLyrics={handleAiLyrics}
          />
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
                      persistRecord(controller.candidateToRecord(cand));
                      setShowAlternatives(false);
                    }}
                    className="flex w-full items-center justify-between gap-2 rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-left text-xs hover:border-violet-400"
                  >
                    <div className="min-w-0">
                      <p className="truncate font-semibold text-gray-100">{cand.trackName}</p>
                      <p className="truncate text-[11px] text-gray-400">
                        {cand.artistName || 'Artista desconhecido'}
                        {cand.durationSeconds > 0 ? ` · ${Math.floor(cand.durationSeconds / 60)}:${String(cand.durationSeconds % 60).padStart(2, '0')}` : ''}
                        {` · ${sourceLabel(cand.source)}`}
                      </p>
                    </div>
                    <span className="shrink-0 rounded-full bg-violet-500/20 px-2 py-0.5 text-[10px] font-semibold text-violet-200">
                      {cand.source === 'youtube-auto-captions'
                        ? 'Aproximada'
                        : cand.syncedLyrics
                          ? 'Sincronizada'
                          : 'Texto'}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}

          <div className="flex flex-wrap items-center justify-between gap-2 border-t border-studio-border pt-2.5">
            <p className="text-[11px] text-gray-400">Não achou? O Letras.mus.br tem muitas músicas brasileiras.</p>
            <button
              type="button"
              onClick={() => void handleOpenLetras()}
              disabled={letrasOpen}
              className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 text-xs font-medium text-gray-200 hover:border-violet-500/60 hover:text-white disabled:opacity-50"
            >
              <Search className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Procurar no Letras</span>
            </button>
          </div>

          <PcAiLyricsRow
            withDivider
            trackKey={trackKey}
            plainLyricsToAlign={plainLyricsToAlign}
            onLyrics={handleAiLyrics}
          />
        </div>
      )}

      {showManualEditor && (
        <form onSubmit={handleManualSave} className="space-y-2 rounded-xl border border-studio-border bg-studio-card p-3">
          {letrasPasteHint && (
            <p className="text-[11px] text-gray-300">
              Abrimos o Letras.mus.br numa aba nova. Copie a letra de lá e cole aqui.
            </p>
          )}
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
          {trackKey.startsWith('yt-') && (
            <span className="mt-1 block text-[11px] text-gray-500">
              Procurando em várias fontes. Pode levar até 30 segundos.
            </span>
          )}
        </p>
      )}

      {searchError && !record && !searching && (
        <p className="rounded-xl border border-amber-500/30 bg-amber-500/10 px-3 py-2 text-xs text-amber-200">
          {searchError}
        </p>
      )}

      {record && parsedLyrics.synced && (
        <div className="flex items-center justify-between gap-2">
          <p className="min-w-0 text-[11px] text-gray-400">
            {follow
              ? 'A letra segue a música.'
              : 'Rolagem livre. Toque em Acompanhar para voltar.'}
          </p>
          <button
            type="button"
            aria-pressed={follow}
            onClick={handleFollowClick}
            className={`inline-flex min-h-[44px] shrink-0 items-center gap-1.5 rounded-xl border px-3 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
              follow
                ? 'border-violet-400 bg-violet-500/20 text-violet-100'
                : 'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white'
            }`}
          >
            <LocateFixed className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Acompanhar</span>
          </button>
        </div>
      )}

      {record && parsedLyrics.synced && (
        <div
          ref={linesBoxRef}
          aria-label="Linhas sincronizadas"
          onWheel={stopFollowingByUser}
          onTouchStart={(event) => {
            touchStartYRef.current = event.touches[0]?.clientY ?? null;
          }}
          onTouchMove={(event) => {
            const startY = touchStartYRef.current;
            const y = event.touches[0]?.clientY;
            if (
              startY !== null &&
              y !== undefined &&
              Math.abs(y - startY) > LYRICS_TOUCH_SCROLL_THRESHOLD_PX
            ) {
              touchStartYRef.current = null;
              stopFollowingByUser();
            }
          }}
          onTouchEnd={() => {
            touchStartYRef.current = null;
          }}
          onScroll={() => {
            // Rolagem sem marca do app (barra de rolagem, teclado): foi a pessoa.
            if (!autoScrollingRef.current) stopFollowingByUser();
          }}
          className="relative max-h-72 space-y-1 overflow-y-auto overscroll-contain pr-1"
        >
          {parsedLyrics.lines.map((line, index) => {
            const isActive = index === activeLineIndex;
            return (
              <button
                key={`${index}-${line.timeSeconds}`}
                data-line-index={index}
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
