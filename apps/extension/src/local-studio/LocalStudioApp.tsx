import {
  lazy,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type ComponentProps,
  type DragEvent,
} from 'react';
import {
  AUDIO_LIMITS,
  bubbleAmbienceLabel,
  clampAudioSettings,
  combineAmbiencesForBubble,
  combinePresets,
  computeAutoSettings,
  getPresetById,
  isAmbiencePresetId,
  isOfficialPresetId,
  isSpeedCustomPreset,
  isSpeedPresetId,
  mixAmbienceIntoSettings,
  toggleAmbienceSelection,
  toggleCustomAmbience,
  type AmbiencePresetId,
  type AudioSettings,
  type CustomPreset,
  type CustomPresetFamily,
  type OfficialPresetId,
  type PresetId,
  type SpectralProfile,
  stripAmbienceTags,
} from '@slowcore/audio-presets';
import {
  mixLabelForCurrent,
  selectPresetForBubble,
  selectPresetKeepingAmbience,
  mixBaseForCustom,
  toggleAmbienceForCurrent,
  toggleAmbienceWithoutSpeed,
} from '../shared/presetSelection';
import {
  ArrowLeftRight,
  AudioLines,
  CheckCircle2,
  Download,
  FileAudio,
  FileText,
  Pause,
  Play,
  Radio,
  ShieldCheck,
  Sparkles,
  Upload,
  Volume2,
} from 'lucide-react';
import {
  getAndroidBridge,
  parseLocalScreen,
  parsePersonalPlaylistJson,
  registerAndroidMediaControl,
  unregisterAndroidMediaControl,
  type AndroidBridgeGlobalScope,
  type BackupRestoreResult,
  type ChannelReleaseItem,
  type LocalStudioScreen,
  type PersonalPlaylistTrack,
  type PlaylistEffectConfig,
  type ReleaseVideoPayload,
  type SavedRadioTrack,
  type SavedRadioTrackOpenPayload,
  type TrackRadioPayload,
} from '../android/androidBridge.js';
import { createPlaybackDetailsReporter } from '../android/playbackDetails.js';
import { createEffectStateReporter } from '../android/effectState.js';
import { createPlayHistoryTracker, type ActiveEffectDescriptor } from './playHistoryTracker';
import { adjustBpmHalfDouble } from '../audio/bpmEstimator.js';
import { calculateRenderedFrameCount } from '../audio/renderedDuration.js';
import { computeNormalizationGainDb } from '../audio/rainTextures.js';
import {
  createRuntimePopupBridge,
  isErrorResponse,
  isStateAndTabResponse,
  isStateOnlyResponse,
  type PopupBridge,
} from '../popup/api';
import { CustomPresetsSection } from '../popup/components/CustomPresetsSection';
import { ManualControls } from '../popup/components/ManualControls';
import { PresetGrid } from '../popup/components/PresetGrid';
import { LoopControls } from '../popup/components/LoopControls';
import {
  EMPTY_LOOP_STATE,
  applyLoopPoint,
  isLoopEngaged,
  type LoopPoint,
  type LoopState,
} from '../shared/loopRange';
import {
  MAX_PREPARED_DURATION_SECONDS,
  PRELOAD_LEAD_SECONDS,
  createBrowserLocalStudioAdapter,
  sanitizeCrossfadeConfig,
  type CrossfadeConfig,
  type LocalPlayerController,
  type LocalPlayerState,
  type LocalStudioAudioAdapter,
  type PreparedTransitionEvent,
} from './localPlayer';
import {
  RESTART_TRACK_AFTER_SECONDS,
  buildExportFilename,
  decodeFileAndExtractLyrics,
  loadCrossfadeConfig,
  loadLoudnessNormEnabled,
  saveCrossfadeConfig,
  saveLoudnessNormEnabled,
  trackToLazyQueueItem,
  type PreparedQueueItem,
} from './localStudioHelpers';
import { formatMinutesSeconds, stripAudioExtension } from '../shared/textFormat';

export { buildExportFilename };
import {
  buildTrackAnalysisKey,
  resolveTrackAnalysis,
  type CachedTrackAnalysis,
} from './trackAnalysisCache';
import { FloatingBubbleCard } from './components/FloatingBubbleCard';
import { MobilePlayerView } from './components/MobilePlayerView';
import { LyricsNowLine } from './components/LyricsNowLine';
import { useTrackLyrics } from './useTrackLyrics';
import { MobileStudioView } from './components/MobileStudioView';
import { MobileTopBar } from './components/MobileTopBar';
import { PersonalPlaylistCard } from './components/PersonalPlaylistCard';
import { PlaylistMiniPlayer } from './components/PlaylistMiniPlayer';
import { PlaylistQueuePanel } from './components/PlaylistQueuePanel';
import { PlaylistsShortcutCard } from './components/PlaylistsShortcutCard';
import {
  PlaylistsView,
  type PlayPlaylistTracksOptions,
} from './components/PlaylistsView';
import { PresetJsonTools } from './components/PresetJsonTools';
import { LazyPanelBoundary } from './components/LazyPanelBoundary';
import { SleepTimerControl } from './components/SleepTimerControl';
import type { EmbeddedLyricsData } from './lyrics';

const LazyLyricsPanel = lazy(() =>
  import('./components/LyricsPanel').then((m) => ({ default: m.LyricsPanel })),
);
import {
  EMPTY_SLEEP_TIMER_STATE,
  SLEEP_TIMER_FADE_SECONDS,
  SLEEP_TIMER_MAX_MINUTES,
  SLEEP_TIMER_MIN_MINUTES,
  parseSleepTimerJson,
  type SleepTimerState,
} from './sleepTimer';
import { WaveformView } from './components/WaveformView';
import {
  createPlayerProgressStore,
  usePlayerCurrentTime,
  type PlayerProgressStore,
} from './playerProgressStore';
import {
  EMPTY_QUEUE,
  appendToQueue,
  createQueueItems,
  getCurrentItem,
  hasNext,
  hasPrevious,
  isQueueShuffled,
  moveItem,
  removeItem,
  replaceQueue,
  resolveQueueItemFile,
  selectIndex,
  shuffleQueue,
  unshuffleQueue,
  type PlaylistQueueState,
  type QueueItem,
} from './playlistQueue';
import {
  PLAYBACK_RESUME_SAVE_INTERVAL_MS,
  buildPlaybackResumeSnapshot,
  buildRestoredQueueState,
  clampResumePosition,
  resolvePlaybackResume,
  serializeStableResumeKey,
  type PlaybackResumeEffect,
} from './playbackResume';

interface LocalStudioAppProps {
  readonly audioAdapter?: LocalStudioAudioAdapter;
  readonly bridge?: PopupBridge;
}

type ProcessingMode = 'auto' | 'manual';

function LiveWaveformView({
  progressStore,
  ...props
}: Omit<ComponentProps<typeof WaveformView>, 'currentTime'> & {
  readonly progressStore: PlayerProgressStore;
}) {
  const currentTime = usePlayerCurrentTime(progressStore);
  return <WaveformView {...props} currentTime={currentTime} />;
}

type WithoutCurrentTime<T> = T extends unknown ? Omit<T, 'currentTime'> : never;

function LiveLyricsPanel({
  progressStore,
  ...props
}: WithoutCurrentTime<ComponentProps<typeof LazyLyricsPanel>> & {
  readonly progressStore: PlayerProgressStore;
}) {
  const currentTime = usePlayerCurrentTime(progressStore);
  return (
    <LazyPanelBoundary label="letra">
      <LazyLyricsPanel {...(props as ComponentProps<typeof LazyLyricsPanel>)} currentTime={currentTime} />
    </LazyPanelBoundary>
  );
}

export function LocalStudioApp({
  audioAdapter: providedAdapter,
  bridge: providedBridge,
}: LocalStudioAppProps) {
  const bridge = useMemo(
    () => providedBridge ?? createRuntimePopupBridge(),
    [providedBridge],
  );
  const adapter = useMemo(
    () => providedAdapter ?? createBrowserLocalStudioAdapter(),
    [providedAdapter],
  );
  const playerRef = useRef<LocalPlayerController | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const addFilesInputRef = useRef<HTMLInputElement | null>(null);
  const loadTokenRef = useRef(0);
  const loadAbortControllerRef = useRef<AbortController | null>(null);
  const preloadAbortControllerRef = useRef<AbortController | null>(null);
  const queueRef = useRef<PlaylistQueueState>(EMPTY_QUEUE);
  const preparedNextRef = useRef<PreparedQueueItem | null>(null);
  const preparingItemIdRef = useRef<string | null>(null);
  const preloadTriggerRef = useRef<(state: LocalPlayerState) => void>(() => undefined);
  const preparedTransitionRef = useRef<(event: PreparedTransitionEvent) => void>(
    () => undefined,
  );
  const advanceOnEndRef = useRef<() => void>(() => undefined);
  const detailsReporterRef = useRef(
    createPlaybackDetailsReporter((json) => getAndroidBridge()?.notifyPlaybackDetails?.(json)),
  );
  const skipTrackRef = useRef<(direction: -1 | 1) => boolean>(() => false);
  // Fase 10: "Repetir música" / "Repetir trecho" (ref para o fim da faixa e a notificação)
  const loopRef = useRef<LoopState>(EMPTY_LOOP_STATE);
  const [loopState, setLoopState] = useState<LoopState>(EMPTY_LOOP_STATE);
  const updateLoopRef = useRef<(next: LoopState) => void>(() => undefined);
  // Fase 11: a Bolha troca o efeito e recebe o retrato atual sem recriar o controle
  const effectReporterRef = useRef(
    createEffectStateReporter((json) => getAndroidBridge()?.notifyEffectState?.(json)),
  );
  const activeTrackMetaRef = useRef<{ readonly title: string; readonly author: string }>({
    title: '',
    author: '',
  });
  const playHistoryTrackerRef = useRef(
    createPlayHistoryTracker(
      (trackId) => {
        getAndroidBridge()?.recordTrackPlay?.(trackId);
      },
      {
        onListeningFlush: (event) => {
          const meta = activeTrackMetaRef.current;
          const payload = {
            trackId: event.trackId,
            title: meta.title,
            author: meta.author,
            effectId: event.effectId,
            effectLabel: event.effectLabel,
            listenedSeconds: event.listenedSeconds,
            incrementPlayCount: event.incrementPlayCount,
          };
          const android = getAndroidBridge();
          if (android?.recordListeningJson) {
            android.recordListeningJson(JSON.stringify(payload));
          } else {
            void import('./monthlyRecap')
              .then((m) => m.recordListeningFallback(payload))
              .catch(() => undefined);
          }
        },
      },
    ),
  );
  const setPresetRef = useRef<(id: string) => boolean>(() => false);
  const toggleAmbienceRef = useRef<(id: string) => boolean>(() => false);
  const [activeScreen, setActiveScreen] = useState<LocalStudioScreen>(() =>
    parseLocalScreen(getAndroidBridge()?.getLocalScreen?.()),
  );
  const [queue, setQueueState] = useState<PlaylistQueueState>(EMPTY_QUEUE);

  const [fileName, setFileName] = useState<string | null>(null);
  const [activeTrackAuthor, setActiveTrackAuthor] = useState<string | null>(null);
  const [activeTrackThumbnail, setActiveTrackThumbnail] = useState<string | null>(null);
  const [activeTrackVideoId, setActiveTrackVideoId] = useState<string | null>(null);
  const [audioBuffer, setAudioBuffer] = useState<AudioBuffer | null>(null);
  const [waveformPeaks, setWaveformPeaks] = useState<number[]>([]);
  const [detectedBpm, setDetectedBpm] = useState<number | null>(null);
  const [effectiveBpm, setEffectiveBpm] = useState<number | null>(null);
  const [spectralProfile, setSpectralProfile] = useState<SpectralProfile | null>(null);
  const [activeTrackLoudnessLufs, setActiveTrackLoudnessLufs] = useState<number | null>(null);
  const [activeTrackPeakLinear, setActiveTrackPeakLinear] = useState<number | null>(null);
  const [activeLyricsTrackKey, setActiveLyricsTrackKey] = useState<string>('');
  const [embeddedLyrics, setEmbeddedLyrics] = useState<EmbeddedLyricsData | null>(null);
  const [lyricsOpen, setLyricsOpen] = useState<boolean>(false);
  const [bpmInput, setBpmInput] = useState<string>('');

  const [mode, setMode] = useState<ProcessingMode>('auto');
  const [selectedAutoPreset, setSelectedAutoPreset] =
    useState<OfficialPresetId>('slowed-reverb');
  const [manualSettings, setManualSettings] = useState<AudioSettings>(
    getPresetById('slowed-reverb').settings,
  );
  /** Fase 6: ambiente misturado no modo Automático (no Manual ele mora em manualSettings). */
  const [autoAmbienceId, setAutoAmbienceId] = useState<AmbiencePresetId | null>(null);
  const [autoSecondAmbienceId, setAutoSecondAmbienceId] = useState<AmbiencePresetId | null>(
    null,
  );
  const [manualExpanded, setManualExpanded] = useState(true);
  const [customPresets, setCustomPresets] = useState<CustomPreset[]>([]);
  const [activeCustomPresetId, setActiveCustomPresetId] = useState<string | null>(null);
  const [editingPresetId, setEditingPresetId] = useState<string | null>(null);

  type StructuralPlayerState = Omit<LocalPlayerState, 'currentTime'>;
  const progressStoreRef = useRef<PlayerProgressStore | null>(null);
  if (!progressStoreRef.current) {
    progressStoreRef.current = createPlayerProgressStore(0);
  }
  const progressStore = progressStoreRef.current;

  const [playerState, setPlayerState] = useState<StructuralPlayerState>({
    isPlaying: false,
    duration: 0,
    compareOriginal: false,
  });
  const [documentHidden, setDocumentHidden] = useState<boolean>(
    () => typeof document !== 'undefined' && document.visibilityState === 'hidden',
  );
  const playbackMetaRef = useRef<{
    hasBuffer: boolean;
    artist: string | null;
    artworkUrl: string | null;
    canNext: boolean;
  }>({
    hasBuffer: false,
    artist: null,
    artworkUrl: null,
    canNext: false,
  });
  const [crossfade, setCrossfade] = useState<CrossfadeConfig>(loadCrossfadeConfig);
  const crossfadeRef = useRef(crossfade);
  const [loudnessNormEnabled, setLoudnessNormEnabled] = useState<boolean>(
    loadLoudnessNormEnabled,
  );
  const loudnessNormRef = useRef(loudnessNormEnabled);
  const [sleepTimer, setSleepTimer] = useState<SleepTimerState>(() =>
    parseSleepTimerJson(getAndroidBridge()?.getSleepTimerJson?.()),
  );
  const sleepTimerRef = useRef<SleepTimerState>(sleepTimer);
  sleepTimerRef.current = sleepTimer;
  const fallbackSleepTimersRef = useRef<{
    fadeTimer: ReturnType<typeof setTimeout> | null;
    stopTimer: ReturnType<typeof setTimeout> | null;
  }>({ fadeTimer: null, stopTimer: null });
  const resumeReadyRef = useRef(false);
  const restoringTargetRef = useRef<{
    readonly itemId: string;
    readonly positionSeconds: number;
  } | null>(null);
  const wasPlayingRef = useRef(false);
  const lastResumeSaveAtMsRef = useRef(0);
  const lastResumeSavedKeyRef = useRef<string | null>(null);
  const persistResumeRef = useRef<(force?: boolean) => void>(() => undefined);
  const effectSnapshotRef = useRef<PlaybackResumeEffect>({
    mode: 'auto',
    selectedAutoPreset: 'slowed-reverb',
    autoAmbienceId: null,
    autoSecondAmbienceId: null,
    manualSettings: getPresetById('slowed-reverb').settings,
    activeCustomPresetId: null,
  });
  effectSnapshotRef.current = {
    mode,
    selectedAutoPreset,
    autoAmbienceId,
    autoSecondAmbienceId,
    manualSettings,
    activeCustomPresetId,
  };

  const [dragActive, setDragActive] = useState(false);
  const [decoding, setDecoding] = useState(false);
  const [exporting, setExporting] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [exportStatus, setExportStatus] = useState<string | null>(null);

  const autoRecommendation = useMemo(
    () => computeAutoSettings(selectedAutoPreset, effectiveBpm, spectralProfile),
    [selectedAutoPreset, effectiveBpm, spectralProfile],
  );

  const activeSettings: AudioSettings =
    mode === 'auto'
      ? autoAmbienceId !== null
        ? mixAmbienceIntoSettings(
            autoRecommendation.settings,
            autoAmbienceId,
            autoSecondAmbienceId,
          )
        : autoRecommendation.settings
      : manualSettings;

  const estimatedOutputDuration = useMemo(() => {
    if (!audioBuffer) return 0;
    return calculateRenderedFrameCount(
      audioBuffer.length,
      audioBuffer.sampleRate,
      activeSettings,
    ).durationSeconds;
  }, [audioBuffer, activeSettings]);

  useEffect(() => {
    const player = adapter.createPlayer();
    playerRef.current = player;
    player.setLoop?.(loopRef.current);
    player.setCrossfade?.(crossfadeRef.current);
    player.setLoudnessNormalization?.(loudnessNormRef.current);
    const unsubscribe = player.onStateChange((next) => {
      progressStore.setCurrentTime(next.currentTime);
      setPlayerState((prev) =>
        prev.isPlaying === next.isPlaying &&
        prev.duration === next.duration &&
        prev.compareOriginal === next.compareOriginal &&
        prev.playbackRate === next.playbackRate
          ? prev
          : {
              isPlaying: next.isPlaying,
              duration: next.duration,
              compareOriginal: next.compareOriginal,
              playbackRate: next.playbackRate,
            },
      );
      if (playbackMetaRef.current.hasBuffer) {
        detailsReporterRef.current.report({
          playing: next.isPlaying,
          positionSeconds: next.currentTime,
          durationSeconds: next.duration,
          speed: next.playbackRate ?? 1,
          artist: playbackMetaRef.current.artist,
          artworkUrl: playbackMetaRef.current.artworkUrl,
          canNext: playbackMetaRef.current.canNext,
          canPrevious: true,
        });
      }
      playHistoryTrackerRef.current.onPlayerState(next);
      preloadTriggerRef.current(next);
      const wasPlaying = wasPlayingRef.current;
      wasPlayingRef.current = next.isPlaying;
      if (wasPlaying && !next.isPlaying) {
        persistResumeRef.current(true);
      } else if (
        next.isPlaying &&
        Date.now() - lastResumeSaveAtMsRef.current >= PLAYBACK_RESUME_SAVE_INTERVAL_MS
      ) {
        persistResumeRef.current(false);
      }
    });
    const unsubscribeEnded = player.onEnded?.(() => {
      advanceOnEndRef.current();
    });
    const unsubscribePrepared = player.onPreparedTransition?.((event) => {
      preparedTransitionRef.current(event);
    });
    return () => {
      unsubscribe();
      unsubscribeEnded?.();
      unsubscribePrepared?.();
      loadAbortControllerRef.current?.abort();
      loadAbortControllerRef.current = null;
      preloadAbortControllerRef.current?.abort();
      preloadAbortControllerRef.current = null;
      preparedNextRef.current = null;
      preparingItemIdRef.current = null;
      player.dispose();
      playerRef.current = null;
    };
  }, [adapter]);

  useEffect(() => {
    crossfadeRef.current = crossfade;
    playerRef.current?.setCrossfade?.(crossfade);
    saveCrossfadeConfig(crossfade);
  }, [crossfade]);

  useEffect(() => {
    loudnessNormRef.current = loudnessNormEnabled;
    playerRef.current?.setLoudnessNormalization?.(loudnessNormEnabled);
    saveLoudnessNormEnabled(loudnessNormEnabled);
  }, [loudnessNormEnabled]);

  useEffect(() => {
    playerRef.current?.applySettings(activeSettings);
  }, [activeSettings]);

  useEffect(() => {
    getAndroidBridge()?.notifyPlaybackState?.(
      playerState.isPlaying,
      stripAudioExtension(fileName ?? ''),
    );
  }, [playerState.isPlaying, fileName]);

  // Etapa 10.8: barrinha de tempo, capa e próxima/anterior na notificação do app
  const canPlayNext = hasNext(queue);
  playbackMetaRef.current = {
    hasBuffer: Boolean(audioBuffer),
    artist: activeTrackAuthor,
    artworkUrl: activeTrackThumbnail,
    canNext: canPlayNext,
  };
  useEffect(() => {
    if (!audioBuffer) return;
    detailsReporterRef.current.report({
      playing: playerState.isPlaying,
      positionSeconds: progressStore.getCurrentTime(),
      durationSeconds: playerState.duration,
      speed: playerState.playbackRate ?? 1,
      artist: activeTrackAuthor,
      artworkUrl: activeTrackThumbnail,
      canNext: canPlayNext,
      canPrevious: true,
    });
  }, [
    playerState,
    audioBuffer,
    fileName,
    activeTrackAuthor,
    activeTrackThumbnail,
    canPlayNext,
    progressStore,
  ]);

  useEffect(() => {
    playerRef.current?.setHighFrequencyProgress?.(
      !documentHidden && activeScreen === 'studio' && Boolean(audioBuffer),
    );
  }, [documentHidden, activeScreen, audioBuffer]);

  // B3: quando o teclado virtual abrir no celular, centraliza campos digitáveis focados
  // (sem mexer em sliders/botões para evitar pulo da tela ao arrastar controles).
  useEffect(() => {
    if (typeof document === 'undefined') return;
    let timerId: ReturnType<typeof setTimeout> | null = null;
    const onFocusIn = (event: FocusEvent) => {
      const target = event.target;
      if (!(target instanceof HTMLElement)) return;
      const tag = target.tagName;
      if (tag === 'INPUT') {
        const inputType = ((target as HTMLInputElement).type || 'text').toLowerCase();
        if (
          inputType === 'range' ||
          inputType === 'checkbox' ||
          inputType === 'radio' ||
          inputType === 'file' ||
          inputType === 'button' ||
          inputType === 'submit'
        ) {
          return;
        }
      } else if (tag !== 'TEXTAREA') {
        return;
      }
      if (timerId !== null) clearTimeout(timerId);
      timerId = setTimeout(() => {
        timerId = null;
        if (document.activeElement === target && typeof target.scrollIntoView === 'function') {
          target.scrollIntoView({ block: 'center', behavior: 'smooth' });
        }
      }, 220);
    };
    document.addEventListener('focusin', onFocusIn);
    return () => {
      if (timerId !== null) clearTimeout(timerId);
      document.removeEventListener('focusin', onFocusIn);
    };
  }, []);

  useEffect(() => {
    const control = {
      play: () => {
        const player = playerRef.current;
        if (!player) return false;
        void player.play().catch(() => undefined);
        return true;
      },
      pause: () => {
        const player = playerRef.current;
        if (!player) return false;
        player.pause();
        return true;
      },
      toggle: () => {
        const player = playerRef.current;
        if (!player) return false;
        if (player.getState().isPlaying) {
          player.pause();
        } else {
          void player.play().catch(() => undefined);
        }
        return true;
      },
      stop: () => {
        const player = playerRef.current;
        if (!player) return false;
        player.pause();
        player.seek(0);
        getAndroidBridge()?.notifyPlaybackState?.(false, '');
        return true;
      },
      // Fase 10: botão Repetir da notificação — desliga a repetição ou liga "Repetir música"
      toggleRepeat: () => {
        if (!playerRef.current) return false;
        const loop = loopRef.current;
        updateLoopRef.current(
          isLoopEngaged(loop)
            ? { ...loop, repeatTrack: false, sectionActive: false }
            : { ...loop, repeatTrack: true },
        );
        return true;
      },
      seekTo: (seconds: number) => {
        const player = playerRef.current;
        if (!player || !Number.isFinite(seconds)) return false;
        player.seek(seconds);
        return true;
      },
      next: () => skipTrackRef.current(1),
      previous: () => skipTrackRef.current(-1),
      setPreset: (id: string) => setPresetRef.current(id),
      toggleAmbience: (id: string) => toggleAmbienceRef.current(id),
      sleepStop: (fadeSeconds = SLEEP_TIMER_FADE_SECONDS) =>
        playerRef.current?.sleepStop?.(fadeSeconds) ?? false,
      sleepCancel: () => playerRef.current?.cancelSleepFade?.() ?? false,
      setDuck: (gainFactor: number) => playerRef.current?.setDuck?.(gainFactor) ?? false,
    };
    registerAndroidMediaControl(control);
    return () => {
      unregisterAndroidMediaControl(control);
    };
  }, []);

  useEffect(() => {
    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const prev = scope.__SLOWCORE_SLEEP_TIMER_UPDATED__;
    const refreshSleep = () => {
      const next = parseSleepTimerJson(getAndroidBridge()?.getSleepTimerJson?.());
      sleepTimerRef.current = next;
      setSleepTimer(next);
    };
    scope.__SLOWCORE_SLEEP_TIMER_UPDATED__ = () => {
      refreshSleep();
      prev?.();
    };
    refreshSleep();
    return () => {
      getAndroidBridge()?.notifyPlaybackState?.(false, '');
      if (prev) {
        scope.__SLOWCORE_SLEEP_TIMER_UPDATED__ = prev;
      } else {
        delete scope.__SLOWCORE_SLEEP_TIMER_UPDATED__;
      }
      if (fallbackSleepTimersRef.current.fadeTimer !== null) {
        clearTimeout(fallbackSleepTimersRef.current.fadeTimer);
        fallbackSleepTimersRef.current.fadeTimer = null;
      }
      if (fallbackSleepTimersRef.current.stopTimer !== null) {
        clearTimeout(fallbackSleepTimersRef.current.stopTimer);
        fallbackSleepTimersRef.current.stopTimer = null;
      }
    };
  }, []);

  // Fase 10: a notificação mostra "Repetir: ligado/desligado" (manda de novo ao voltar a tocar)
  const loopEngaged = isLoopEngaged(loopState);
  useEffect(() => {
    getAndroidBridge()?.notifyRepeatState?.(loopEngaged);
  }, [loopEngaged, playerState.isPlaying]);

  useEffect(() => {
    let active = true;
    void bridge
      .send({ type: 'GET_STATE' })
      .then((res) => {
        if (!active || isErrorResponse(res)) return;
        if (isStateAndTabResponse(res) || isStateOnlyResponse(res)) {
          setCustomPresets(res.state.customPresets);
        }
      })
      .catch(() => undefined);
    return () => {
      active = false;
    };
  }, [bridge]);

  const editingPreset =
    editingPresetId !== null
      ? customPresets.find((p) => p.id === editingPresetId) ?? null
      : null;

  const activeCustomPreset =
    mode === 'manual' &&
    manualSettings.enabled &&
    manualSettings.presetId === 'custom' &&
    activeCustomPresetId !== null
      ? customPresets.find((p) => p.id === activeCustomPresetId) ?? null
      : null;
  // Etapa 7.7: personalizado salvo de Slowed/Nightcore recebe ambiente; Nenhum volta a ele
  const customMixBase = mixBaseForCustom(activeSettings, activeCustomPreset);

  // Fase 11 & 14.6: informa à Bolha e ao rastreador de retrospectiva o efeito atual
  useEffect(() => {
    effectReporterRef.current.report(activeSettings, {
      effectsLimited: false,
      customBase: customMixBase,
    });
    const nextEffect: ActiveEffectDescriptor =
      !activeSettings.enabled ||
      playerState.compareOriginal ||
      activeSettings.presetId === 'normal'
        ? { effectId: 'original', effectLabel: 'Original (sem efeito)' }
        : (() => {
            const ambiences = [
              activeSettings.ambienceId,
              activeSettings.secondAmbienceId,
            ].filter((id): id is NonNullable<typeof id> => Boolean(id));
            const baseId =
              activeSettings.presetId === 'custom'
                ? `custom:${activeCustomPreset?.id ?? 'manual'}`
                : activeSettings.presetId;
            const effectId = [baseId, ...ambiences].join('+');
            const labelFromMix = mixLabelForCurrent(
              activeSettings,
              activeCustomPreset?.name ?? null,
              customMixBase,
            );
            const fallbackLabel =
              activeSettings.presetId === 'custom'
                ? activeCustomPreset?.name ?? 'Personalizado'
                : getPresetById(activeSettings.presetId).shortLabel;
            return {
              effectId,
              effectLabel: labelFromMix || fallbackLabel,
            };
          })();
    playHistoryTrackerRef.current.setActiveEffect(nextEffect);
  }, [activeSettings, activeCustomPreset, customMixBase, playerState.compareOriginal]);

  useEffect(() => {
    if (playerState.isPlaying) {
      effectReporterRef.current.resend();
    }
  }, [playerState.isPlaying]);

  // Fase 12: alterna entre Arquivo Local e Playlists sem recriar o tocador nem parar a música
  useEffect(() => {
    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const prev = scope.__SLOWCORE_SET_LOCAL_SCREEN__;
    const listener = (screen: LocalStudioScreen) => {
      setActiveScreen(parseLocalScreen(screen));
      prev?.(screen);
    };
    scope.__SLOWCORE_SET_LOCAL_SCREEN__ = listener;
    return () => {
      if (scope.__SLOWCORE_SET_LOCAL_SCREEN__ === listener) {
        if (prev) {
          scope.__SLOWCORE_SET_LOCAL_SCREEN__ = prev;
        } else {
          delete scope.__SLOWCORE_SET_LOCAL_SCREEN__;
        }
      }
    };
  }, []);

  function setQueue(next: PlaylistQueueState): void {
    queueRef.current = next;
    setQueueState(next);
    const expectedNext = hasNext(next) ? (next.items[next.currentIndex + 1] ?? null) : null;
    if (preparingItemIdRef.current && preparingItemIdRef.current !== expectedNext?.id) {
      preloadAbortControllerRef.current?.abort();
      preloadAbortControllerRef.current = null;
      preparingItemIdRef.current = null;
    }
    if (preparedNextRef.current && preparedNextRef.current.itemId !== expectedNext?.id) {
      preparedNextRef.current = null;
      playerRef.current?.prepareNext?.(null);
    }
    if (playerRef.current) {
      preloadTriggerRef.current(playerRef.current.getState());
    }
  }

  function applyLoadedTrackState(
    source: File | QueueItem,
    resolvedFileName: string,
    decoded: AudioBuffer,
    analysis: CachedTrackAnalysis,
    options?: {
      readonly preserveLoopSection?: boolean;
      readonly lyricsTrackKey?: string;
      readonly embeddedLyrics?: EmbeddedLyricsData | null;
    },
  ): void {
    setFileName(resolvedFileName);
    if (source instanceof File) {
      playHistoryTrackerRef.current.setActiveTrack(null);
      activeTrackMetaRef.current = { title: '', author: '' };
      setActiveTrackAuthor(null);
      setActiveTrackThumbnail(null);
      setActiveTrackVideoId(null);
    } else {
      playHistoryTrackerRef.current.setActiveTrack(source.trackId ?? null);
      activeTrackMetaRef.current = {
        title: stripAudioExtension(resolvedFileName),
        author: source.author ?? '',
      };
      setActiveTrackAuthor(source.author ?? null);
      setActiveTrackThumbnail(source.thumbnailUrl ?? null);
      setActiveTrackVideoId(source.videoId ?? null);
    }
    setActiveLyricsTrackKey(
      options?.lyricsTrackKey ??
        (source instanceof File
          ? `local:${resolvedFileName}:${decoded.length}`
          : source.trackId ?? `local:${resolvedFileName}:${decoded.length}`),
    );
    setEmbeddedLyrics(options?.embeddedLyrics ?? null);
    setAudioBuffer(decoded);
    setWaveformPeaks([...analysis.waveformPeaks]);
    setDetectedBpm(analysis.bpm);
    setEffectiveBpm(analysis.bpm);
    setSpectralProfile(analysis.spectral);
    setActiveTrackLoudnessLufs(analysis.loudnessLufs);
    setActiveTrackPeakLinear(analysis.peakLinear ?? null);
    setBpmInput(analysis.bpm !== null ? String(analysis.bpm) : '');

    // o trecho marcado era da faixa anterior; "Repetir música" continua
    if (!options?.preserveLoopSection && loopRef.current.section) {
      updateLoop({ ...loopRef.current, section: null, sectionActive: false });
    }
  }

  async function preloadNextQueueItem(nextItem: QueueItem): Promise<void> {
    const isSleepEndArmed = (): boolean => sleepTimerRef.current.mode === 'end-of-track';
    preloadAbortControllerRef.current?.abort();
    const controller =
      typeof AbortController !== 'undefined' ? new AbortController() : null;
    preloadAbortControllerRef.current = controller;
    preparingItemIdRef.current = nextItem.id;
    try {
      const file = await resolveQueueItemFile(nextItem, controller?.signal);
      if (controller?.signal.aborted) return;
      const stillNext =
        hasNext(queueRef.current) &&
        queueRef.current.items[queueRef.current.currentIndex + 1]?.id === nextItem.id;
      if (!stillNext || isLoopEngaged(loopRef.current) || isSleepEndArmed()) return;

      const { decoded, embeddedLyrics: extractedEmbedded } =
        await decodeFileAndExtractLyrics(file, adapter, controller?.signal);
      if (controller?.signal.aborted) return;
      const stillNextAfterDecode =
        hasNext(queueRef.current) &&
        queueRef.current.items[queueRef.current.currentIndex + 1]?.id === nextItem.id;
      if (
        !stillNextAfterDecode ||
        isLoopEngaged(loopRef.current) ||
        isSleepEndArmed() ||
        !Number.isFinite(decoded.duration) ||
        decoded.duration <= 0 ||
        decoded.duration > MAX_PREPARED_DURATION_SECONDS
      ) {
        return;
      }

      const analysisKey = buildTrackAnalysisKey(nextItem, file);
      const analysis = resolveTrackAnalysis(analysisKey, decoded, adapter, 100);
      preparedNextRef.current = {
        itemId: nextItem.id,
        fileName: file.name,
        buffer: decoded,
        analysis,
        embeddedLyrics: extractedEmbedded,
      };
      playerRef.current?.prepareNext?.({
        id: nextItem.id,
        buffer: decoded,
        loudnessLufs: analysis.loudnessLufs,
        peakLinear: analysis.peakLinear ?? null,
      });
    } catch {
      // Se falhar ou for abortado o pre-carregamento, o fluxo normal em onEnded continua funcionando
    } finally {
      if (preloadAbortControllerRef.current === controller) {
        preloadAbortControllerRef.current = null;
      }
      if (preparingItemIdRef.current === nextItem.id) {
        preparingItemIdRef.current = null;
      }
    }
  }

  preloadTriggerRef.current = (state) => {
    if (
      !state.isPlaying ||
      isLoopEngaged(loopRef.current) ||
      sleepTimerRef.current.mode === 'end-of-track' ||
      !hasNext(queueRef.current)
    ) {
      return;
    }
    if (!Number.isFinite(state.duration) || state.duration <= 0) {
      return;
    }
    const rate = Math.max(0.25, state.playbackRate ?? 1);
    const remainingRealSeconds = Math.max(0, (state.duration - state.currentTime) / rate);
    if (remainingRealSeconds > PRELOAD_LEAD_SECONDS) {
      return;
    }
    const nextItem = queueRef.current.items[queueRef.current.currentIndex + 1];
    if (
      !nextItem ||
      preparedNextRef.current?.itemId === nextItem.id ||
      preparingItemIdRef.current === nextItem.id
    ) {
      return;
    }
    void preloadNextQueueItem(nextItem);
  };

  preparedTransitionRef.current = ({ id }) => {
    const prepared = preparedNextRef.current;
    if (!prepared || prepared.itemId !== id) return;
    const idx = queueRef.current.items.findIndex((item) => item.id === id);
    if (idx < 0) return;
    const item = queueRef.current.items[idx]!;
    preparedNextRef.current = null;
    setQueue(selectIndex(queueRef.current, idx));
    applyLoadedTrackState(item, prepared.fileName, prepared.buffer, prepared.analysis, {
      embeddedLyrics: prepared.embeddedLyrics,
    });
  };

  async function loadAudioFile(
    source: File | QueueItem,
    autoPlay = false,
    options?: {
      readonly initialPositionSeconds?: number;
      readonly preserveLoopSection?: boolean;
      readonly silentOnError?: boolean;
    },
  ): Promise<void> {
    const token = ++loadTokenRef.current;
    loadAbortControllerRef.current?.abort();
    const controller =
      typeof AbortController !== 'undefined' ? new AbortController() : null;
    loadAbortControllerRef.current = controller;

    const prepared =
      !(source instanceof File) && preparedNextRef.current?.itemId === source.id
        ? preparedNextRef.current
        : null;
    setDecoding(!prepared);
    setLoadError(null);
    setExportStatus(null);
    try {
      let resolvedFileName: string;
      let decoded: AudioBuffer;
      let analysis: CachedTrackAnalysis;
      let extractedEmbedded: EmbeddedLyricsData | null = null;
      let lyricsTrackKey =
        !(source instanceof File) && source.trackId ? source.trackId : '';
      if (prepared) {
        preparedNextRef.current = null;
        resolvedFileName = prepared.fileName;
        decoded = prepared.buffer;
        analysis = prepared.analysis;
        extractedEmbedded = prepared.embeddedLyrics;
      } else {
        const file =
          source instanceof File
            ? source
            : await resolveQueueItemFile(source, controller?.signal);
        if (token !== loadTokenRef.current || controller?.signal.aborted) return;
        const result = await decodeFileAndExtractLyrics(file, adapter, controller?.signal);
        if (token !== loadTokenRef.current || controller?.signal.aborted) return;
        decoded = result.decoded;
        extractedEmbedded = result.embeddedLyrics;
        resolvedFileName = file.name;
        const analysisKey = buildTrackAnalysisKey(source, file);
        analysis = resolveTrackAnalysis(analysisKey, decoded, adapter, 100);
        if (!lyricsTrackKey) {
          lyricsTrackKey = analysisKey ?? '';
        }
      }

      if (token !== loadTokenRef.current || controller?.signal.aborted) return;
      applyLoadedTrackState(source, resolvedFileName, decoded, analysis, {
        preserveLoopSection: options?.preserveLoopSection,
        lyricsTrackKey: lyricsTrackKey || undefined,
        embeddedLyrics: extractedEmbedded,
      });
      const player = playerRef.current;
      if (player) {
        player.loadBuffer(decoded, analysis.loudnessLufs, analysis.peakLinear ?? null);
        player.setCompareOriginal(false);
        const startPos = clampResumePosition(
          options?.initialPositionSeconds ?? 0,
          decoded.duration,
        );
        if (startPos > 0) {
          player.seek(startPos);
        }
        restoringTargetRef.current = null;
        if (autoPlay) {
          await player.play().catch(() => undefined);
        }
      } else {
        restoringTargetRef.current = null;
      }
    } catch {
      if (token !== loadTokenRef.current || controller?.signal.aborted) return;
      restoringTargetRef.current = null;
      if (options?.silentOnError) {
        setQueue(EMPTY_QUEUE);
        clearResumeSnapshot();
      } else {
        setLoadError(
          'Não foi possível abrir este arquivo de áudio. Verifique se é um MP3, WAV ou FLAC válido.',
        );
      }
    } finally {
      if (loadAbortControllerRef.current === controller) {
        loadAbortControllerRef.current = null;
      }
      if (token === loadTokenRef.current) {
        setDecoding(false);
      }
    }
  }

  function clearResumeSnapshot(): void {
    lastResumeSavedKeyRef.current = null;
    getAndroidBridge()?.clearPlaybackResume?.();
  }

  function persistResumeSnapshot(force = false): void {
    if (!resumeReadyRef.current) return;
    const android = getAndroidBridge();
    if (!android?.savePlaybackResumeJson) return;
    const currentItem = getCurrentItem(queueRef.current);
    const pendingRestore = restoringTargetRef.current;
    const positionSeconds =
      pendingRestore && currentItem && pendingRestore.itemId === currentItem.id
        ? pendingRestore.positionSeconds
        : (playerRef.current?.getCurrentTime() ?? 0);
    const snapshot = buildPlaybackResumeSnapshot({
      queue: queueRef.current,
      positionSeconds,
      loopState: loopRef.current,
      effect: effectSnapshotRef.current,
    });
    if (!snapshot) return;
    const key = serializeStableResumeKey(snapshot);
    if (!force && lastResumeSavedKeyRef.current === key) {
      return;
    }
    if (android.savePlaybackResumeJson(JSON.stringify(snapshot))) {
      lastResumeSavedKeyRef.current = key;
      lastResumeSaveAtMsRef.current = Date.now();
    }
  }
  persistResumeRef.current = persistResumeSnapshot;

  useEffect(() => {
    if (!playerState.isPlaying) return;
    const timer = setInterval(() => {
      persistResumeRef.current(false);
    }, PLAYBACK_RESUME_SAVE_INTERVAL_MS);
    return () => clearInterval(timer);
  }, [playerState.isPlaying]);

  useEffect(() => {
    if (!resumeReadyRef.current) return;
    const currentItem = getCurrentItem(queueRef.current);
    if (!currentItem?.trackId) return;
    persistResumeRef.current(false);
  }, [
    queue,
    loopState,
    mode,
    selectedAutoPreset,
    autoAmbienceId,
    autoSecondAmbienceId,
    manualSettings,
    activeCustomPresetId,
  ]);

  useEffect(() => {
    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const prevFlush = scope.__SLOWCORE_FLUSH_RESUME__;
    const flushNow = () => {
      persistResumeRef.current(true);
      playHistoryTrackerRef.current.flush();
    };
    const onPageHide = () => {
      flushNow();
    };
    const onVisibilityChange = () => {
      if (typeof document === 'undefined') return;
      const hidden = document.visibilityState === 'hidden';
      setDocumentHidden(hidden);
      if (hidden) {
        flushNow();
      }
    };
    scope.__SLOWCORE_FLUSH_RESUME__ = () => {
      flushNow();
      prevFlush?.();
    };
    if (typeof window !== 'undefined') {
      window.addEventListener('pagehide', onPageHide);
    }
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', onVisibilityChange);
    }
    return () => {
      if (typeof window !== 'undefined') {
        window.removeEventListener('pagehide', onPageHide);
      }
      if (typeof document !== 'undefined') {
        document.removeEventListener('visibilitychange', onVisibilityChange);
      }
      if (prevFlush) {
        scope.__SLOWCORE_FLUSH_RESUME__ = prevFlush;
      } else {
        delete scope.__SLOWCORE_FLUSH_RESUME__;
      }
    };
  }, []);

  useEffect(() => {
    const android = getAndroidBridge();
    const rawResume = android?.loadPlaybackResumeJson?.();
    if (!rawResume) {
      resumeReadyRef.current = true;
      return;
    }
    const availableTracks = parsePersonalPlaylistJson(android?.getPersonalPlaylistJson?.());
    const resolved = resolvePlaybackResume(rawResume, availableTracks);
    if (!resolved) {
      clearResumeSnapshot();
      resumeReadyRef.current = true;
      return;
    }

    const restoredQueue = buildRestoredQueueState(resolved, (track, uniqueKey) =>
      trackToLazyQueueItem(track, uniqueKey),
    );
    const currentItem = getCurrentItem(restoredQueue);
    if (!currentItem) {
      clearResumeSnapshot();
      resumeReadyRef.current = true;
      return;
    }

    effectSnapshotRef.current = resolved.effect;
    setMode(resolved.effect.mode);
    setSelectedAutoPreset(resolved.effect.selectedAutoPreset);
    setAutoAmbienceId(resolved.effect.autoAmbienceId);
    setAutoSecondAmbienceId(resolved.effect.autoSecondAmbienceId);
    setManualSettings(resolved.effect.manualSettings);
    setActiveCustomPresetId(resolved.effect.activeCustomPresetId);

    const restoredLoop: LoopState = {
      repeatTrack: resolved.repeatTrack,
      section: resolved.loopSection,
      sectionActive: resolved.loopSectionActive,
    };
    loopRef.current = restoredLoop;
    setLoopState(restoredLoop);
    playerRef.current?.setLoop?.(restoredLoop);

    restoringTargetRef.current = {
      itemId: currentItem.id,
      positionSeconds: resolved.positionSeconds,
    };
    if (!resolved.prunedMissingTracks && !resolved.currentTrackReplaced) {
      const baseline = buildPlaybackResumeSnapshot({
        queue: restoredQueue,
        positionSeconds: resolved.positionSeconds,
        loopState: restoredLoop,
        effect: resolved.effect,
      });
      if (baseline) {
        lastResumeSavedKeyRef.current = serializeStableResumeKey(baseline);
      }
    }

    setQueue(restoredQueue);
    resumeReadyRef.current = true;
    if (resolved.prunedMissingTracks || resolved.currentTrackReplaced) {
      persistResumeSnapshot(true);
    }

    void loadAudioFile(currentItem, false, {
      initialPositionSeconds: resolved.positionSeconds,
      preserveLoopSection: !resolved.currentTrackReplaced,
      silentOnError: true,
    });
    // Apenas na inicialização do app (adaptador novo); nunca retoma tocando sozinho.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [adapter]);

  /** Substitui a fila pelas faixas escolhidas e carrega a primeira. */
  function startQueue(files: FileList | readonly File[]): void {
    const items = createQueueItems(files);
    if (items.length === 0) {
      setLoadError(
        'Nenhum arquivo de áudio reconhecido. Use MP3, WAV, FLAC, OGG ou M4A.',
      );
      return;
    }
    resumeReadyRef.current = true;
    restoringTargetRef.current = null;
    clearResumeSnapshot();
    const next = replaceQueue(items);
    setQueue(next);
    void loadAudioFile(items[0]!);
  }

  /** Acrescenta faixas no fim da fila sem interromper a faixa atual. */
  function addToQueue(files: FileList | readonly File[]): void {
    if (queueRef.current.items.length === 0) {
      startQueue(files);
      return;
    }
    const items = createQueueItems(files);
    if (items.length === 0) {
      setLoadError(
        'Nenhum arquivo de áudio reconhecido. Use MP3, WAV, FLAC, OGG ou M4A.',
      );
      return;
    }
    setQueue(appendToQueue(queueRef.current, items));
  }

  /** Carrega a faixa da posicao indicada mantendo o preset ativo. */
  function playQueueIndex(index: number, autoPlay: boolean): void {
    const next = selectIndex(queueRef.current, index);
    const item = getCurrentItem(next);
    if (!item || next === queueRef.current) return;
    restoringTargetRef.current = null;
    setQueue(next);
    void loadAudioFile(item, autoPlay);
  }

  function applyPlaylistEffect(effect: PlaylistEffectConfig | null): void {
    if (!effect) return;
    let compatibleAmbiences: AmbiencePresetId[] = [];
    for (const candidate of effect.ambiences) {
      if (!compatibleAmbiences.includes(candidate)) {
        const res = toggleAmbienceSelection(compatibleAmbiences, candidate);
        if (res.ok) {
          compatibleAmbiences = res.ids;
        }
      }
    }

    if (effect.presetId === 'custom') {
      const saved = customPresets.find((preset) => preset.id === effect.customPresetId);
      if (!saved) return;
      handleApplyCustomPreset(saved);
      if (compatibleAmbiences.length > 0 && isSpeedCustomPreset(saved)) {
        const base = clampAudioSettings({
          ...saved.settings,
          presetId: 'custom',
          enabled: true,
        });
        let mixed = base;
        for (const amb of compatibleAmbiences) {
          mixed = toggleCustomAmbience(mixed, base, amb) ?? mixed;
        }
        setManualSettings(mixed);
      }
      return;
    }

    if (effect.presetId === 'normal' && compatibleAmbiences.length > 0) {
      handleSelectPreset('normal');
      setManualSettings(
        combineAmbiencesForBubble(
          compatibleAmbiences[0]!,
          compatibleAmbiences[1] ?? null,
        ),
      );
      return;
    }

    handleSelectPreset(effect.presetId);
    if (effect.presetId === 'normal' || !isSpeedPresetId(effect.presetId)) {
      setAutoAmbienceId(null);
      setAutoSecondAmbienceId(null);
      if (mode === 'manual' && effect.presetId !== 'normal') {
        setManualSettings(getPresetById(effect.presetId).settings);
      }
      return;
    }

    const first = compatibleAmbiences[0] ?? null;
    const second = compatibleAmbiences[1] ?? null;
    setAutoAmbienceId(first);
    setAutoSecondAmbienceId(second);
    if (mode === 'manual') {
      setManualSettings(combinePresets(effect.presetId, first, second));
    }
  }

  function handlePlayPersonalPlaylist(
    tracks: readonly PersonalPlaylistTrack[],
    startIndex: number,
    options?: PlayPlaylistTracksOptions,
  ): void {
    if (tracks.length === 0) return;
    resumeReadyRef.current = true;
    restoringTargetRef.current = null;
    if (options?.effect !== undefined) {
      applyPlaylistEffect(options.effect);
    }
    const stamp = Date.now();
    const items = tracks.map((track, idx) => trackToLazyQueueItem(track, `${stamp}-${idx}`));
    const next = options?.shuffle
      ? shuffleQueue(replaceQueue(items), { keepCurrentFirst: false })
      : selectIndex(
          replaceQueue(items),
          Math.min(Math.max(0, startIndex), items.length - 1),
        );
    setQueue(next);
    const selected = getCurrentItem(next);
    if (selected) {
      void loadAudioFile(selected, true);
    }
  }

  function handleToggleQueueShuffle(): void {
    const current = queueRef.current;
    if (current.items.length <= 1) return;
    setQueue(
      isQueueShuffled(current)
        ? unshuffleQueue(current)
        : shuffleQueue(current, { keepCurrentFirst: true }),
    );
  }

  function handleAddPersonalTrackToQueue(track: PersonalPlaylistTrack): void {
    resumeReadyRef.current = true;
    const item = trackToLazyQueueItem(track);
    if (queueRef.current.items.length === 0) {
      restoringTargetRef.current = null;
      const next = replaceQueue([item]);
      setQueue(next);
      void loadAudioFile(item, false);
      return;
    }
    setQueue(appendToQueue(queueRef.current, [item]));
  }

  function updateLoop(next: LoopState): void {
    loopRef.current = next;
    setLoopState(next);
    playerRef.current?.setLoop?.(next);
    if (isLoopEngaged(next)) {
      preloadAbortControllerRef.current?.abort();
      preloadAbortControllerRef.current = null;
      preparingItemIdRef.current = null;
      if (preparedNextRef.current) {
        preparedNextRef.current = null;
        playerRef.current?.prepareNext?.(null);
      }
    } else if (playerRef.current) {
      preloadTriggerRef.current(playerRef.current.getState());
    }
  }
  updateLoopRef.current = updateLoop;

  function handleMarkLoopPoint(point: LoopPoint): void {
    const player = playerRef.current;
    if (!player) return;
    const { duration } = player.getState();
    updateLoop(
      applyLoopPoint(loopRef.current, point, player.getCurrentTime(), duration > 0 ? duration : undefined),
    );
  }

  advanceOnEndRef.current = () => {
    // Etapa 14.4: "Fim desta música" pausa ao acabar sem passar para a próxima
    if (sleepTimerRef.current.mode === 'end-of-track') {
      playerRef.current?.pause();
      if (getAndroidBridge()?.notifyTrackEnded) {
        getAndroidBridge()?.notifyTrackEnded?.();
      } else {
        sleepTimerRef.current = EMPTY_SLEEP_TIMER_STATE;
        setSleepTimer(EMPTY_SLEEP_TIMER_STATE);
      }
      return;
    }
    // repetindo, a faixa não acaba de verdade: a fila não avança
    if (isLoopEngaged(loopRef.current)) return;
    const current = queueRef.current;
    if (hasNext(current)) {
      playQueueIndex(current.currentIndex + 1, true);
    }
  };

  function clearFallbackSleepTimers(): void {
    if (fallbackSleepTimersRef.current.fadeTimer !== null) {
      clearTimeout(fallbackSleepTimersRef.current.fadeTimer);
      fallbackSleepTimersRef.current.fadeTimer = null;
    }
    if (fallbackSleepTimersRef.current.stopTimer !== null) {
      clearTimeout(fallbackSleepTimersRef.current.stopTimer);
      fallbackSleepTimersRef.current.stopTimer = null;
    }
  }

  function handleStartSleepMinutes(minutes: number): void {
    const clean = Math.round(minutes);
    if (clean < SLEEP_TIMER_MIN_MINUTES || clean > SLEEP_TIMER_MAX_MINUTES) return;
    clearFallbackSleepTimers();
    playerRef.current?.cancelSleepFade?.();
    const android = getAndroidBridge();
    if (android?.startSleepTimerMinutes) {
      android.startSleepTimerMinutes(clean);
      const next = parseSleepTimerJson(android.getSleepTimerJson?.());
      sleepTimerRef.current = next;
      setSleepTimer(next);
      return;
    }
    const totalDurationMs = clean * 60_000;
    const nowMs = Date.now();
    const nextState: SleepTimerState = {
      mode: 'duration',
      active: true,
      remainingMs: totalDurationMs,
      totalDurationMs,
      fadeStarted: false,
      updatedAtMs: nowMs,
    };
    sleepTimerRef.current = nextState;
    setSleepTimer(nextState);
    const fadeLeadMs = Math.min(totalDurationMs, SLEEP_TIMER_FADE_SECONDS * 1000);
    const fadeDelayMs = Math.max(0, totalDurationMs - fadeLeadMs);
    fallbackSleepTimersRef.current.fadeTimer = setTimeout(() => {
      const fadingState: SleepTimerState = {
        ...nextState,
        remainingMs: fadeLeadMs,
        fadeStarted: true,
        updatedAtMs: Date.now(),
      };
      sleepTimerRef.current = fadingState;
      setSleepTimer(fadingState);
      playerRef.current?.sleepStop?.(Math.ceil(fadeLeadMs / 1000));
    }, fadeDelayMs);
    fallbackSleepTimersRef.current.stopTimer = setTimeout(() => {
      clearFallbackSleepTimers();
      playerRef.current?.pause();
      sleepTimerRef.current = EMPTY_SLEEP_TIMER_STATE;
      setSleepTimer(EMPTY_SLEEP_TIMER_STATE);
    }, totalDurationMs);
  }

  function handleStartSleepEndOfTrack(): void {
    clearFallbackSleepTimers();
    playerRef.current?.cancelSleepFade?.();
    if (isLoopEngaged(loopRef.current)) {
      updateLoop({ ...loopRef.current, repeatTrack: false, sectionActive: false });
    }
    if (preparedNextRef.current || preparingItemIdRef.current) {
      preloadAbortControllerRef.current?.abort();
      preloadAbortControllerRef.current = null;
      preparingItemIdRef.current = null;
      preparedNextRef.current = null;
      playerRef.current?.prepareNext?.(null);
    }
    const android = getAndroidBridge();
    if (android?.startSleepTimerEndOfTrack) {
      android.startSleepTimerEndOfTrack();
      const next = parseSleepTimerJson(android.getSleepTimerJson?.());
      sleepTimerRef.current = next;
      setSleepTimer(next);
      return;
    }
    const nextState: SleepTimerState = {
      mode: 'end-of-track',
      active: true,
      remainingMs: 0,
      totalDurationMs: 0,
      fadeStarted: false,
      updatedAtMs: Date.now(),
    };
    sleepTimerRef.current = nextState;
    setSleepTimer(nextState);
  }

  function handleCancelSleepTimer(): void {
    clearFallbackSleepTimers();
    playerRef.current?.cancelSleepFade?.();
    const android = getAndroidBridge();
    if (android?.cancelSleepTimer) {
      android.cancelSleepTimer();
      const next = parseSleepTimerJson(android.getSleepTimerJson?.());
      sleepTimerRef.current = next;
      setSleepTimer(next);
      return;
    }
    sleepTimerRef.current = EMPTY_SLEEP_TIMER_STATE;
    setSleepTimer(EMPTY_SLEEP_TIMER_STATE);
  }

  function handleBackupRestored(result: BackupRestoreResult): void {
    void bridge
      .send({ type: 'GET_STATE' })
      .then((res) => {
        if (!isErrorResponse(res) && (isStateOnlyResponse(res) || isStateAndTabResponse(res))) {
          setCustomPresets(res.state.customPresets);
        }
      })
      .catch(() => undefined);
    if (result.studioPreferences) {
      setLoudnessNormEnabled(result.studioPreferences.loudnessNormEnabled);
      setCrossfade(sanitizeCrossfadeConfig(result.studioPreferences.crossfade));
    }
  }

  /** Próxima/anterior da notificação: sempre tocam. "Anterior" no meio da faixa volta ao começo. */
  skipTrackRef.current = (direction) => {
    const player = playerRef.current;
    const current = queueRef.current;
    if (!player) return false;
    if (direction === 1) {
      if (!hasNext(current)) return false;
      playQueueIndex(current.currentIndex + 1, true);
      return true;
    }
    if (player.getCurrentTime() > RESTART_TRACK_AFTER_SECONDS || !hasPrevious(current)) {
      player.seek(0);
      return true;
    }
    playQueueIndex(current.currentIndex - 1, true);
    return true;
  };

  function handleQueueNext(): void {
    playQueueIndex(queueRef.current.currentIndex + 1, playerState.isPlaying);
  }

  function handleQueuePrevious(): void {
    playQueueIndex(queueRef.current.currentIndex - 1, playerState.isPlaying);
  }

  function handleQueueSelect(index: number): void {
    if (index === queueRef.current.currentIndex) {
      handleTogglePlay();
      return;
    }
    playQueueIndex(index, true);
  }

  function handleQueueMove(index: number, direction: -1 | 1): void {
    setQueue(moveItem(queueRef.current, index, direction));
  }

  function handleQueueRemove(index: number): void {
    if (index === queueRef.current.currentIndex) return;
    setQueue(removeItem(queueRef.current, index));
  }

  function handleFileChange(event: ChangeEvent<HTMLInputElement>) {
    const files = event.target.files ? Array.from(event.target.files) : [];
    event.target.value = '';
    if (files.length > 0) {
      startQueue(files);
    }
  }

  function handleAddFilesChange(event: ChangeEvent<HTMLInputElement>) {
    const files = event.target.files ? Array.from(event.target.files) : [];
    event.target.value = '';
    if (files.length > 0) {
      addToQueue(files);
    }
  }

  function handleDrop(event: DragEvent<HTMLDivElement>) {
    event.preventDefault();
    setDragActive(false);
    if (event.dataTransfer.files.length > 0) {
      startQueue(event.dataTransfer.files);
    }
  }

  function handleBpmFactor(factor: 0.5 | 2) {
    const baseBpm = effectiveBpm ?? 120;
    const nextBpm = adjustBpmHalfDouble(baseBpm, factor);
    setEffectiveBpm(nextBpm);
    setBpmInput(String(nextBpm));
  }

  function handleManualBpmInput(rawValue: string) {
    setBpmInput(rawValue);
    const parsed = Number(rawValue);
    if (
      Number.isFinite(parsed) &&
      parsed >= AUDIO_LIMITS.bpm.min &&
      parsed <= AUDIO_LIMITS.bpm.max
    ) {
      setEffectiveBpm(Math.round(parsed));
    }
  }

  function handleSelectPreset(presetId: OfficialPresetId) {
    setExportStatus(null);
    setActiveCustomPresetId(null);
    setEditingPresetId(null);
    setSelectedAutoPreset(presetId);
    // Fase 6: trocar de velocidade mantém o ambiente misturado
    const next = selectPresetKeepingAmbience(activeSettings, presetId);
    setAutoAmbienceId(next.ambienceId ?? null);
    setAutoSecondAmbienceId(next.secondAmbienceId ?? null);
    if (presetId === 'normal') {
      setMode('manual');
      setManualSettings(getPresetById('normal').settings);
      return;
    }
    if (mode === 'manual') {
      setManualSettings(next);
    }
  }

  function handleSelectAmbience(ambienceId: AmbiencePresetId | null): boolean {
    // Fase 7: liga/desliga o ambiente (até 2); chip bloqueado não muda nada
    const next = toggleAmbienceForCurrent(activeSettings, ambienceId, customMixBase);
    if (next === null) {
      return false;
    }
    setExportStatus(null);
    if (mode === 'auto') {
      // no Automático a velocidade continua vindo do BPM; só os ambientes mudam
      setAutoAmbienceId(next.ambienceId ?? null);
      setAutoSecondAmbienceId(next.secondAmbienceId ?? null);
    } else {
      setManualSettings(next);
    }
    return true;
  }

  /** Bolha: aplica uma mistura pronta (só ambientes, ou velocidade + ambientes) no modo manual. */
  function applyBubbleMix(next: AudioSettings) {
    setExportStatus(null);
    setActiveCustomPresetId(null);
    setEditingPresetId(null);
    setAutoAmbienceId(null);
    setAutoSecondAmbienceId(null);
    setMode('manual');
    setManualSettings(next);
  }

  setPresetRef.current = (id) => {
    if (!isOfficialPresetId(id)) return false;
    // Bolha: Normal com ambiente fica só com o ambiente; velocidade sobre só ambientes mistura
    const bubbleMix = selectPresetForBubble(activeSettings, id, customMixBase);
    if (bubbleMix) {
      setSelectedAutoPreset(id);
      applyBubbleMix(bubbleMix);
      return true;
    }
    handleSelectPreset(id);
    return true;
  };

  toggleAmbienceRef.current = (id) => {
    if (!isAmbiencePresetId(id)) return false;
    if (handleSelectAmbience(id)) return true;
    // Bolha: ambiente também vale sem velocidade (1 ou 2 ambientes sozinhos)
    const withoutSpeed = toggleAmbienceWithoutSpeed(activeSettings, id);
    if (!withoutSpeed) return false;
    applyBubbleMix(withoutSpeed);
    return true;
  };

  function handleSelectCustom() {
    setExportStatus(null);
    setActiveCustomPresetId(null);
    setEditingPresetId(null);
    setManualExpanded(true);
    const next = clampAudioSettings({
      ...activeSettings,
      presetId: 'custom',
      enabled: true,
    });
    setMode('manual');
    setManualSettings(next);
  }

  function handleManualControlChange(patch: Partial<AudioSettings>) {
    setExportStatus(null);
    const base = activeSettings;
    setMode('manual');
    if (!editingPresetId) {
      setActiveCustomPresetId(null);
    }
    setManualSettings(
      clampAudioSettings({
        ...base,
        ...patch,
        presetId: 'custom',
        enabled: true,
      }),
    );
  }

  function handleResetManual() {
    setActiveCustomPresetId(null);
    setEditingPresetId(null);
    setMode('manual');
    setManualSettings(getPresetById('normal').settings);
  }

  function handleModeSwitch(nextMode: ProcessingMode) {
    setExportStatus(null);
    if (nextMode === 'auto') {
      setActiveCustomPresetId(null);
      setEditingPresetId(null);
      if (selectedAutoPreset === 'normal') {
        setSelectedAutoPreset('slowed-reverb');
      }
      setMode('auto');
    } else {
      setManualSettings(activeSettings);
      setMode('manual');
    }
  }

  async function handleSaveCustomPreset(
    name: string,
    family: CustomPresetFamily,
    existingId?: string,
  ): Promise<boolean> {
    const existing = existingId
      ? customPresets.find((p) => p.id === existingId)
      : undefined;
    const savedSettings = clampAudioSettings(
      stripAmbienceTags({ ...activeSettings, presetId: 'custom', enabled: true }),
    );
    const preset: CustomPreset = {
      id:
        existing?.id ??
        (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
          ? `custom-${crypto.randomUUID()}`
          : `custom-${Date.now()}`),
      name,
      family,
      createdAt: existing?.createdAt ?? new Date().toISOString(),
      settings: savedSettings,
    };

    try {
      const res = await bridge.send({ type: 'SAVE_CUSTOM_PRESET', preset });
      if (isErrorResponse(res)) {
        return false;
      }
      if (isStateOnlyResponse(res) || isStateAndTabResponse(res)) {
        setCustomPresets(res.state.customPresets);
      } else {
        setCustomPresets((prev) =>
          existing
            ? prev.map((p) => (p.id === preset.id ? preset : p))
            : [...prev, preset],
        );
      }
      setEditingPresetId(null);
      setMode('manual');
      setManualSettings(savedSettings);
      setActiveCustomPresetId(preset.id);
      return true;
    } catch {
      return false;
    }
  }

  function handleApplyCustomPreset(preset: CustomPreset): void {
    setExportStatus(null);
    setEditingPresetId(null);
    setMode('manual');
    setManualSettings(
      clampAudioSettings({
        ...preset.settings,
        presetId: 'custom',
        enabled: true,
      }),
    );
    setActiveCustomPresetId(preset.id);
  }

  function handleStartEditCustomPreset(preset: CustomPreset): void {
    setExportStatus(null);
    setEditingPresetId(preset.id);
    setActiveCustomPresetId(preset.id);
    setManualExpanded(true);
    setMode('manual');
    setManualSettings(
      clampAudioSettings({
        ...preset.settings,
        presetId: 'custom',
        enabled: true,
      }),
    );
  }

  function handleDeleteCustomPreset(id: string): void {
    if (editingPresetId === id) {
      setEditingPresetId(null);
    }
    if (activeCustomPresetId === id) {
      setActiveCustomPresetId(null);
    }
    void bridge
      .send({ type: 'DELETE_CUSTOM_PRESET', id })
      .then((res) => {
        if (!isErrorResponse(res) && (isStateOnlyResponse(res) || isStateAndTabResponse(res))) {
          setCustomPresets(res.state.customPresets);
        }
      })
      .catch(() => undefined);
  }

  function handleTogglePlay() {
    const player = playerRef.current;
    if (!player || !audioBuffer) return;
    if (playerState.isPlaying) {
      player.pause();
    } else {
      void player.play();
    }
  }

  function handleToggleCompare() {
    const player = playerRef.current;
    if (!player) return;
    player.setCompareOriginal(!playerState.compareOriginal);
  }

  async function handleExportWav() {
    if (!audioBuffer || !fileName) return;
    setExporting(true);
    setExportStatus(null);
    setLoadError(null);
    try {
      const result = await adapter.exportWav(audioBuffer, activeSettings);
      const outputName = buildExportFilename(
        fileName,
        activeSettings.presetId,
        activeSettings.ambienceId ?? null,
        activeSettings.secondAmbienceId ?? null,
      );
      adapter.downloadWav(result.wavBuffer, outputName);
      setExportStatus(
        `Arquivo "${outputName}" baixado com sucesso (${Math.round(result.durationSeconds)} s · normalizado em -1 dBTP).`,
      );
    } catch {
      setLoadError('Não foi possível exportar o áudio transformado agora.');
    } finally {
      setExporting(false);
    }
  }

  function getActiveHandoffEffect(): {
    readonly presetId: OfficialPresetId | null;
    readonly ambienceId: AmbiencePresetId | null;
    readonly secondAmbienceId: AmbiencePresetId | null;
  } {
    const presetId =
      activeSettings.enabled &&
      activeSettings.presetId !== 'normal' &&
      activeSettings.presetId !== 'custom' &&
      isOfficialPresetId(activeSettings.presetId)
        ? activeSettings.presetId
        : null;
    const ambienceId =
      presetId && isSpeedPresetId(presetId) ? (activeSettings.ambienceId ?? null) : null;
    const secondAmbienceId =
      presetId && isSpeedPresetId(presetId) ? (activeSettings.secondAmbienceId ?? null) : null;
    return { presetId, ambienceId, secondAmbienceId };
  }

  function handleOpenTrackRadio(target: {
    readonly videoId?: string | null;
    readonly title: string;
    readonly author?: string | null;
  }): void {
    const android = getAndroidBridge();
    if (!android?.openTrackRadio) return;

    const payload: TrackRadioPayload = {
      videoId: target.videoId || null,
      title: target.title,
      author: target.author || null,
      ...getActiveHandoffEffect(),
    };
    android.openTrackRadio(JSON.stringify(payload));
  }

  function handleOpenRelease(release: ChannelReleaseItem): void {
    const android = getAndroidBridge();
    if (!android?.openReleaseVideo) return;
    const payload: ReleaseVideoPayload = {
      videoId: release.videoId,
      ...getActiveHandoffEffect(),
    };
    android.openReleaseVideo(JSON.stringify(payload));
  }

  function handleOpenSavedRadioTrack(track: SavedRadioTrack): void {
    const android = getAndroidBridge();
    if (!android?.openSavedRadioTrack) return;
    const payload: SavedRadioTrackOpenPayload = {
      videoId: track.videoId || null,
      title: track.title,
      artist: track.artist || null,
      ...getActiveHandoffEffect(),
    };
    android.openSavedRadioTrack(JSON.stringify(payload));
  }

  function openPlaylistsScreen(): void {
    setActiveScreen('playlists');
    getAndroidBridge()?.switchTab?.('playlists');
  }

  function openStudioScreen(): void {
    setActiveScreen('studio');
    getAndroidBridge()?.switchTab?.('local');
  }

  function openEditorScreen(): void {
    setActiveScreen('editor');
    getAndroidBridge()?.switchTab?.('studio');
  }

  const loudnessLabel = !loudnessNormEnabled
    ? 'Mesmo volume: Desligado'
    : activeTrackLoudnessLufs === null
      ? 'Mesmo volume: Ligado'
      : (() => {
          const db =
            Math.round(
              computeNormalizationGainDb(
                activeTrackLoudnessLufs,
                activeTrackPeakLinear,
              ) * 10,
            ) / 10;
          return `Mesmo volume: ${db > 0 ? '+' : ''}${db.toFixed(1)} dB`;
        })();

  const isAndroidMobileShell = typeof getAndroidBridge()?.openFloatingBubble === 'function';

  // Etapa 16.1: no celular a letra é carregada uma vez e serve à aba Letra e à
  // linha atual do Player. Espera a duração para calcular a proporção da letra.
  const mobileLyrics = useTrackLyrics({
    trackKey: fileName ? activeLyricsTrackKey || `local:${fileName}` : '',
    rawTitle: fileName ? stripAudioExtension(fileName) : '',
    rawAuthor: activeTrackAuthor,
    trackDurationSeconds: playerState.duration,
    embeddedLyrics,
    enabled: isAndroidMobileShell && Boolean(fileName) && playerState.duration > 0,
  });

  const activeMixLabel =
    activeSettings.presetId === 'normal' &&
    activeSettings.enabled &&
    activeSettings.ambienceId
      ? bubbleAmbienceLabel(
          activeSettings.ambienceId,
          activeSettings.secondAmbienceId ?? null,
        )
      : mixLabelForCurrent(
          activeSettings,
          activeCustomPreset?.name ?? null,
          customMixBase,
        );
  const baseEffectName = !activeSettings.enabled
    ? getPresetById('normal').shortLabel
    : activeSettings.presetId === 'custom'
      ? activeCustomPreset?.name ?? 'Personalizado'
      : getPresetById(activeSettings.presetId).shortLabel;
  const activeEffectLabel = `${activeMixLabel || baseEffectName} · ${(activeSettings.enabled ? activeSettings.speed : 1).toFixed(2)}x`;
  const miniPlayerTrack =
    audioBuffer && fileName
      ? {
          title: stripAudioExtension(fileName),
          author: activeTrackAuthor,
          thumbnailUrl: activeTrackThumbnail,
        }
      : null;

  const queueIsShuffled = isQueueShuffled(queue);
  const hasAndroidRadio = typeof getAndroidBridge()?.openTrackRadio === 'function';
  const currentRadioAction =
    hasAndroidRadio && fileName
      ? () =>
          handleOpenTrackRadio({
            videoId: activeTrackVideoId,
            title: stripAudioExtension(fileName),
            author: activeTrackAuthor,
          })
      : undefined;

  if (activeScreen === 'playlists') {
    const playlistsView = (
      <PlaylistsView
        busy={decoding}
        hideHeader={isAndroidMobileShell}
        customPresets={customPresets}
        nowPlaying={miniPlayerTrack}
        isPlaying={playerState.isPlaying}
        hasNext={canPlayNext}
        activeEffectLabel={activeEffectLabel}
        isShuffled={queueIsShuffled}
        canShuffle={queue.items.length > 1}
        progressStore={progressStore}
        durationSeconds={playerState.duration}
        onPlayTracks={handlePlayPersonalPlaylist}
        onAddTrackToQueue={handleAddPersonalTrackToQueue}
        onTogglePlay={handleTogglePlay}
        onNext={handleQueueNext}
        onOpenStudio={openStudioScreen}
        onToggleShuffle={handleToggleQueueShuffle}
        onOpenRadio={
          hasAndroidRadio
            ? (track) =>
                handleOpenTrackRadio({
                  videoId: track.videoId,
                  title: track.title,
                  author: track.author,
                })
            : undefined
        }
        onOpenCurrentRadio={currentRadioAction}
        onOpenRelease={
          typeof getAndroidBridge()?.openReleaseVideo === 'function'
            ? handleOpenRelease
            : undefined
        }
        onOpenSavedRadioTrack={
          typeof getAndroidBridge()?.openSavedRadioTrack === 'function'
            ? handleOpenSavedRadioTrack
            : undefined
        }
        studioPreferences={{ loudnessNormEnabled, crossfade }}
        onBackupRestored={handleBackupRestored}
      />
    );
    if (isAndroidMobileShell) {
      return (
        <div className="min-h-screen bg-studio-bg text-gray-100">
          <MobileTopBar title="Playlists" />
          {playlistsView}
        </div>
      );
    }
    return playlistsView;
  }

  const fileInputs = (
    <>
      <input
        ref={fileInputRef}
        type="file"
        multiple
        accept=".mp3,.wav,.flac,.ogg,.m4a,audio/*"
        onChange={handleFileChange}
        className="hidden"
        aria-label="Selecionar arquivo de áudio local"
      />
      <input
        ref={addFilesInputRef}
        type="file"
        multiple
        accept=".mp3,.wav,.flac,.ogg,.m4a,audio/*"
        onChange={handleAddFilesChange}
        className="hidden"
        aria-label="Adicionar músicas à fila"
      />
    </>
  );

  const presetSectionBlock = (
    <div className="rounded-2xl border border-studio-border bg-studio-card/70 p-4 space-y-4">
      <PresetGrid
        activeSettings={activeSettings}
        onSelectPreset={handleSelectPreset}
        onSelectCustom={handleSelectCustom}
        onSelectAmbience={handleSelectAmbience}
        isCustomPresetActive={Boolean(activeCustomPreset)}
        activeCustomPresetName={activeCustomPreset?.name ?? null}
        customMixBase={customMixBase}
        columnsClassName="grid-cols-2 sm:grid-cols-3"
      />

      <CustomPresetsSection
        showRememberButton={false}
        customPresets={customPresets}
        currentSettings={activeSettings}
        activeCustomPresetId={activeCustomPreset?.id ?? null}
        editingPreset={editingPreset}
        onSaveCustomPreset={handleSaveCustomPreset}
        onApplyCustomPreset={handleApplyCustomPreset}
        onStartEditCustomPreset={handleStartEditCustomPreset}
        onCancelEditCustomPreset={() => setEditingPresetId(null)}
        onDeleteCustomPreset={handleDeleteCustomPreset}
      />
    </div>
  );

  const manualControlsBlock = (
    <ManualControls
      settings={activeSettings}
      onChange={handleManualControlChange}
      onReset={handleResetManual}
      defaultExpanded={true}
      expanded={manualExpanded}
      onExpandedChange={setManualExpanded}
    />
  );

  const editorGrid = (
    <div className="grid gap-6 lg:grid-cols-12">
      <div className="space-y-4 lg:col-span-7">
        <section className="space-y-3 rounded-2xl border border-studio-border bg-studio-card p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-xs font-semibold uppercase tracking-wider text-gray-400">
              Modo de processamento
            </h2>

            <div className="inline-flex max-w-full flex-wrap rounded-xl border border-studio-border bg-studio-bg p-1 text-xs">
              <button
                type="button"
                aria-pressed={mode === 'auto'}
                onClick={() => handleModeSwitch('auto')}
                className={`rounded-lg px-3 py-1 font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                  mode === 'auto'
                    ? 'bg-violet-600 text-white'
                    : 'text-gray-300 hover:text-white'
                }`}
              >
                Automático (recomendado)
              </button>
              <button
                type="button"
                aria-pressed={mode === 'manual'}
                onClick={() => handleModeSwitch('manual')}
                className={`rounded-lg px-3 py-1 font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 ${
                  mode === 'manual'
                    ? 'bg-cyan-600 text-white'
                    : 'text-gray-300 hover:text-white'
                }`}
              >
                Manual
              </button>
            </div>
          </div>

          {mode === 'auto' ? (
            <div className="flex items-start gap-2.5 rounded-xl border border-violet-500/30 bg-violet-500/10 px-3.5 py-2.5 text-xs text-violet-100">
              <Sparkles
                className="mt-0.5 h-4 w-4 shrink-0 text-violet-300"
                aria-hidden="true"
              />
              <p>{autoRecommendation.explanation}</p>
            </div>
          ) : (
            <p className="rounded-xl border border-studio-border bg-studio-bg px-3.5 py-2.5 text-xs text-gray-300">
              Modo Manual ativo: os sliders abaixo determinam velocidade,
              tom, eco e equalização diretamente.
            </p>
          )}
        </section>

        {presetSectionBlock}
      </div>

      <div className="lg:col-span-5">{manualControlsBlock}</div>
    </div>
  );

  if (activeScreen === 'editor') {
    const estimatedDurationLabel =
      audioBuffer && estimatedOutputDuration > 0
        ? formatMinutesSeconds(estimatedOutputDuration, { round: true })
        : '';
    return (
      <div className="min-h-screen bg-studio-bg text-gray-100">
        <MobileTopBar
          title="Estúdio"
          subtitle={fileName ? stripAudioExtension(fileName) : undefined}
        />
        <MobileStudioView
          hasTrack={Boolean(audioBuffer)}
          decoding={decoding}
          exporting={exporting}
          exportStatus={exportStatus}
          activeEffectLabel={activeEffectLabel}
          estimatedOutputDurationLabel={estimatedDurationLabel}
          mode={mode}
          autoExplanation={autoRecommendation.explanation}
          detectedBpm={detectedBpm}
          effectiveBpm={effectiveBpm}
          bpmInput={bpmInput}
          compareOriginal={playerState.compareOriginal}
          loudnessNormEnabled={loudnessNormEnabled}
          loudnessLabel={loudnessLabel}
          presetSectionNode={presetSectionBlock}
          manualControlsNode={manualControlsBlock}
          jsonToolsNode={
            <PresetJsonTools
              bridge={bridge}
              onCustomPresetsChange={setCustomPresets}
            />
          }
          hasMiniPlayer={Boolean(miniPlayerTrack)}
          onModeSwitch={handleModeSwitch}
          onBpmFactor={handleBpmFactor}
          onManualBpmInput={handleManualBpmInput}
          onToggleCompare={handleToggleCompare}
          onToggleLoudness={() => setLoudnessNormEnabled((prev) => !prev)}
          onExportWav={() => void handleExportWav()}
          onPickFile={() => fileInputRef.current?.click()}
          onOpenPlaylists={openPlaylistsScreen}
        />
        {fileInputs}
        <PlaylistMiniPlayer
          track={miniPlayerTrack}
          isPlaying={playerState.isPlaying}
          hasNext={canPlayNext}
          effectLabel={activeEffectLabel}
          isShuffled={queueIsShuffled}
          canShuffle={queue.items.length > 1}
          progressStore={progressStore}
          durationSeconds={playerState.duration}
          onTogglePlay={handleTogglePlay}
          onNext={handleQueueNext}
          onOpenStudio={openStudioScreen}
          onToggleShuffle={handleToggleQueueShuffle}
          onOpenRadio={currentRadioAction}
        />
      </div>
    );
  }

  if (activeScreen === 'studio' && isAndroidMobileShell) {
    return (
      <div className="min-h-screen bg-studio-bg text-gray-100">
        <MobileTopBar title="Player" />
        {loadError && (
          <div
            role="alert"
            className="mx-auto mt-3 max-w-md px-4"
          >
            <div className="rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-3 text-sm text-rose-200">
              {loadError}
            </div>
          </div>
        )}
        <MobilePlayerView
          hasTrack={Boolean(audioBuffer)}
          trackTitle={fileName ? stripAudioExtension(fileName) : ''}
          trackAuthor={activeTrackAuthor}
          thumbnailUrl={activeTrackThumbnail}
          activeEffectLabel={activeEffectLabel}
          compareOriginal={playerState.compareOriginal}
          decoding={decoding}
          isPlaying={playerState.isPlaying}
          canPrevious={queue.currentIndex > 0}
          canNext={canPlayNext}
          isShuffled={queueIsShuffled}
          canShuffle={queue.items.length > 1}
          loop={loopState}
          duration={playerState.duration}
          sleepTimer={sleepTimer}
          queueCount={queue.items.length}
          waveformNode={
            <LiveWaveformView
              progressStore={progressStore}
              peaks={waveformPeaks}
              duration={playerState.duration}
              estimatedOutputDuration={estimatedOutputDuration}
              onSeek={(secs) => playerRef.current?.seek(secs)}
              loopRegion={
                loopState.section
                  ? { ...loopState.section, active: loopState.sectionActive }
                  : null
              }
            />
          }
          lyricsNode={
            fileName ? (
              <LiveLyricsPanel
                progressStore={progressStore}
                controller={mobileLyrics}
                onSeek={(secs) => playerRef.current?.seek(secs)}
              />
            ) : null
          }
          renderLyricsNowLine={(openLyrics) => (
            <LyricsNowLine
              record={mobileLyrics.record}
              parsedLyrics={mobileLyrics.parsedLyrics}
              trackDurationSeconds={mobileLyrics.trackDurationSeconds}
              progressStore={progressStore}
              onOpen={openLyrics}
            />
          )}
          queueNode={
            queue.items.length > 0 ? (
              <PlaylistQueuePanel
                hideTransport
                queue={queue}
                isPlaying={playerState.isPlaying}
                speedLabel={`${(activeSettings.enabled ? activeSettings.speed : 1).toFixed(2)}x`}
                busy={decoding}
                isShuffled={queueIsShuffled}
                onTogglePlay={handleTogglePlay}
                onPrevious={handleQueuePrevious}
                onNext={handleQueueNext}
                onSelect={handleQueueSelect}
                onMove={handleQueueMove}
                onRemove={handleQueueRemove}
                onAddClick={() => addFilesInputRef.current?.click()}
                onDropFiles={addToQueue}
                onToggleShuffle={handleToggleQueueShuffle}
                crossfade={crossfade}
                loopEngaged={isLoopEngaged(loopState)}
                onCrossfadeChange={setCrossfade}
              />
            ) : null
          }
          onTogglePlay={handleTogglePlay}
          onPrevious={handleQueuePrevious}
          onNext={handleQueueNext}
          onToggleShuffle={handleToggleQueueShuffle}
          onToggleRepeatTrack={() =>
            updateLoop({ ...loopState, repeatTrack: !loopState.repeatTrack })
          }
          onLoopChange={updateLoop}
          onMarkLoopPoint={handleMarkLoopPoint}
          onStartSleepMinutes={handleStartSleepMinutes}
          onStartSleepEndOfTrack={handleStartSleepEndOfTrack}
          onCancelSleepTimer={handleCancelSleepTimer}
          onOpenEditor={openEditorScreen}
          onOpenPlaylists={openPlaylistsScreen}
          onPickFile={() => fileInputRef.current?.click()}
          onOpenRadio={currentRadioAction}
          onLyricsVisibilityChange={setLyricsOpen}
        />
        {fileInputs}
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-studio-bg text-gray-100">
      <header className="border-b border-studio-border bg-studio-card/90">
          <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-4 px-4 py-4 sm:px-6">
            <div className="flex items-center gap-3">
              <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-violet-500/20 text-violet-300 ring-1 ring-violet-500/40">
                <AudioLines className="h-5 w-5" aria-hidden="true" />
              </div>
              <div>
                <h1 className="text-base font-semibold tracking-tight text-gray-100 sm:text-lg">
                  SlowCore Studio · Arquivo Local
                </h1>
                <p className="inline-flex items-center gap-1.5 text-xs text-emerald-300">
                  <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>100% no seu PC — nenhum arquivo sai do navegador</span>
                </p>
              </div>
            </div>

            <PresetJsonTools
              bridge={bridge}
              onCustomPresetsChange={setCustomPresets}
            />
          </div>
        </header>

      <main className="mx-auto max-w-5xl space-y-6 px-4 py-6 sm:px-6">
        {loadError && (
          <div
            role="alert"
            className="rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-3 text-sm text-rose-200"
          >
            {loadError}
          </div>
        )}

        {/* Dropzone ou painel da faixa */}
        {!audioBuffer ? (
          <div
            onDragOver={(e) => {
              e.preventDefault();
              setDragActive(true);
            }}
            onDragLeave={() => setDragActive(false)}
            onDrop={handleDrop}
            className={`flex flex-col items-center justify-center rounded-2xl border-2 border-dashed p-10 text-center transition ${
              dragActive
                ? 'border-violet-400 bg-violet-500/10'
                : 'border-studio-border bg-studio-card/70 hover:border-violet-500/60'
            }`}
          >
            <div className="mb-3 flex h-12 w-12 items-center justify-center rounded-full bg-violet-500/15 text-violet-300">
              <Upload className="h-6 w-6" aria-hidden="true" />
            </div>
            <p className="text-sm font-semibold text-gray-100 sm:text-base">
              Arraste sua música (.mp3, .wav, .flac) aqui
            </p>
            <p className="mt-1 text-xs text-gray-400">
              Detectamos o ritmo (BPM) e aplicamos Slowed + Reverb, Nightcore ou
              Sped Up localmente.
            </p>
            <p className="mt-1 text-xs text-gray-500">
              Pode escolher várias músicas de uma vez para montar uma fila.
            </p>
            <button
              type="button"
              disabled={decoding}
              onClick={() => fileInputRef.current?.click()}
              className="mt-5 inline-flex items-center gap-2 rounded-xl bg-violet-600 px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-50"
            >
              <FileAudio className="h-4 w-4" aria-hidden="true" />
              <span>
                {decoding ? 'Analisando áudio...' : 'Escolher arquivo do PC'}
              </span>
            </button>
          </div>
        ) : (
          <section className="space-y-4 rounded-2xl border border-studio-border bg-studio-card p-4 sm:p-5">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="flex min-w-0 items-center gap-3">
                {activeTrackThumbnail ? (
                  <img
                    src={activeTrackThumbnail}
                    alt={`Capa de ${fileName ?? 'faixa'}`}
                    className="h-12 w-12 shrink-0 rounded-xl border border-studio-border object-cover bg-studio-bg"
                  />
                ) : null}
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    {!activeTrackThumbnail && (
                      <FileAudio
                        className="h-4 w-4 shrink-0 text-violet-300"
                        aria-hidden="true"
                      />
                    )}
                    <h2
                      className="truncate text-sm font-semibold text-gray-100 sm:text-base"
                      title={fileName ?? undefined}
                    >
                      {fileName}
                    </h2>
                  </div>
                  {activeTrackAuthor && (
                    <p className="mt-0.5 truncate text-xs font-medium text-violet-200">
                      Canal: {activeTrackAuthor}
                    </p>
                  )}
                  <p className="mt-0.5 text-xs text-gray-400">
                    Taxa: {(audioBuffer.sampleRate / 1000).toFixed(1)} kHz ·{' '}
                    {audioBuffer.numberOfChannels} canais
                  </p>
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <div className="flex flex-wrap items-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 py-1.5 text-xs">
                  <span className="text-gray-400">Ritmo:</span>
                  <strong className="text-cyan-200">
                    {effectiveBpm !== null ? `~${effectiveBpm} BPM` : 'Não detectado'}
                  </strong>
                  {detectedBpm !== null && effectiveBpm === detectedBpm && (
                    <span className="text-[11px] text-gray-500">(auto)</span>
                  )}
                  <button
                    type="button"
                    onClick={() => handleBpmFactor(0.5)}
                    aria-label="Dividir BPM por 2"
                    className="ml-1 rounded border border-studio-border px-1.5 py-0.5 text-[11px] font-semibold text-gray-200 hover:border-violet-400 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
                  >
                    ÷2
                  </button>
                  <button
                    type="button"
                    onClick={() => handleBpmFactor(2)}
                    aria-label="Multiplicar BPM por 2"
                    className="rounded border border-studio-border px-1.5 py-0.5 text-[11px] font-semibold text-gray-200 hover:border-violet-400 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
                  >
                    ×2
                  </button>
                  <input
                    type="number"
                    min={AUDIO_LIMITS.bpm.min}
                    max={AUDIO_LIMITS.bpm.max}
                    value={bpmInput}
                    onChange={(e) => handleManualBpmInput(e.target.value)}
                    aria-label="Ajustar BPM manualmente"
                    placeholder="BPM"
                    className="ml-1 w-14 rounded border border-studio-border bg-studio-card px-1.5 py-0.5 text-center text-[11px] text-gray-100 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
                  />
                </div>

                <button
                  type="button"
                  disabled={decoding}
                  onClick={() => fileInputRef.current?.click()}
                  className="rounded-xl border border-studio-border bg-studio-bg px-3 py-1.5 text-xs font-medium text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
                >
                  Trocar arquivo
                </button>
              </div>
            </div>

            <LiveWaveformView
              progressStore={progressStore}
              peaks={waveformPeaks}
              duration={playerState.duration}
              estimatedOutputDuration={estimatedOutputDuration}
              onSeek={(secs) => playerRef.current?.seek(secs)}
              loopRegion={
                loopState.section
                  ? { ...loopState.section, active: loopState.sectionActive }
                  : null
              }
            />

            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={handleTogglePlay}
                  className="inline-flex items-center gap-2 rounded-xl bg-violet-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  {playerState.isPlaying ? (
                    <>
                      <Pause className="h-4 w-4" aria-hidden="true" />
                      <span>Pausar</span>
                    </>
                  ) : (
                    <>
                      <Play className="h-4 w-4" aria-hidden="true" />
                      <span>Tocar</span>
                    </>
                  )}
                </button>

                <button
                  type="button"
                  onClick={handleToggleCompare}
                  aria-pressed={playerState.compareOriginal}
                  className={`inline-flex items-center gap-2 rounded-xl border px-3.5 py-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 ${
                    playerState.compareOriginal
                      ? 'border-amber-400 bg-amber-500/15 text-amber-100'
                      : 'border-studio-border bg-studio-bg text-gray-200 hover:border-cyan-400/60'
                  }`}
                >
                  <ArrowLeftRight className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>
                    {playerState.compareOriginal
                      ? 'Ouvindo: original'
                      : 'Ouvindo: com efeito'}
                  </span>
                </button>

                <button
                  type="button"
                  onClick={() => setLoudnessNormEnabled((prev) => !prev)}
                  aria-pressed={loudnessNormEnabled}
                  aria-label="Mesmo volume em todas"
                  title="Deixa todas as músicas no mesmo volume, sem estourar."
                  className={`inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border px-3 py-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400 ${
                    loudnessNormEnabled
                      ? 'border-emerald-400/70 bg-emerald-500/15 text-emerald-100'
                      : 'border-studio-border bg-studio-bg text-gray-300 hover:border-emerald-400/50 hover:text-white'
                  }`}
                >
                  <Volume2 className="h-3.5 w-3.5 text-emerald-300" aria-hidden="true" />
                  <span>{loudnessLabel}</span>
                </button>

                {currentRadioAction && (
                  <button
                    type="button"
                    onClick={currentRadioAction}
                    className="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border border-studio-border bg-studio-bg px-3 py-2 text-xs font-semibold text-gray-200 transition hover:border-cyan-400/60 hover:text-cyan-200 focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400"
                  >
                    <Radio className="h-3.5 w-3.5 text-cyan-300" aria-hidden="true" />
                    <span>Rádio desta música</span>
                  </button>
                )}

                <SleepTimerControl
                  state={sleepTimer}
                  onStartMinutes={handleStartSleepMinutes}
                  onStartEndOfTrack={handleStartSleepEndOfTrack}
                  onCancel={handleCancelSleepTimer}
                />

                <button
                  type="button"
                  aria-pressed={lyricsOpen}
                  onClick={() => setLyricsOpen((prev) => !prev)}
                  className={`inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border px-3 py-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 ${
                    lyricsOpen
                      ? 'border-violet-400 bg-violet-600/20 text-violet-100'
                      : 'border-studio-border bg-studio-bg text-gray-200 hover:border-violet-500/60 hover:text-white'
                  }`}
                >
                  <FileText className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
                  <span>Letra</span>
                </button>
              </div>

              <button
                type="button"
                disabled={exporting}
                onClick={() => void handleExportWav()}
                className="inline-flex w-full items-center justify-center gap-2 rounded-xl bg-emerald-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-emerald-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400 disabled:opacity-50 sm:w-auto"
              >
                <Download className="h-4 w-4" aria-hidden="true" />
                <span>
                  {exporting
                    ? 'Preparando o arquivo...'
                    : 'Baixar versão pronta (.WAV)'}
                </span>
              </button>
            </div>

            <LoopControls
              loop={loopState}
              duration={playerState.duration > 0 ? playerState.duration : null}
              onChange={updateLoop}
              onMarkPoint={handleMarkLoopPoint}
            />

            {lyricsOpen && fileName && (
              <LiveLyricsPanel
                progressStore={progressStore}
                trackKey={activeLyricsTrackKey || `local:${fileName}`}
                rawTitle={stripAudioExtension(fileName)}
                rawAuthor={activeTrackAuthor}
                trackDurationSeconds={playerState.duration}
                embeddedLyrics={embeddedLyrics}
                onSeek={(secs) => playerRef.current?.seek(secs)}
              />
            )}

            {exportStatus && (
              <div
                role="status"
                className="flex items-center gap-2 rounded-xl border border-emerald-500/40 bg-emerald-500/10 px-3 py-2 text-xs text-emerald-200"
              >
                <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden="true" />
                <span>{exportStatus}</span>
              </div>
            )}

            {queue.items.length > 0 && (
              <PlaylistQueuePanel
                queue={queue}
                isPlaying={playerState.isPlaying}
                speedLabel={`${(activeSettings.enabled ? activeSettings.speed : 1).toFixed(2)}x`}
                busy={decoding}
                isShuffled={queueIsShuffled}
                onTogglePlay={handleTogglePlay}
                onPrevious={handleQueuePrevious}
                onNext={handleQueueNext}
                onSelect={handleQueueSelect}
                onMove={handleQueueMove}
                onRemove={handleQueueRemove}
                onAddClick={() => addFilesInputRef.current?.click()}
                onDropFiles={addToQueue}
                onToggleShuffle={handleToggleQueueShuffle}
                crossfade={crossfade}
                loopEngaged={isLoopEngaged(loopState)}
                onCrossfadeChange={setCrossfade}
              />
            )}
          </section>
        )}

        {/* Atalho para a aba Playlists (ou card completo em APKs antigos) */}
        {getAndroidBridge()?.getPlaylistsJson ? (
          <PlaylistsShortcutCard onOpenPlaylists={openPlaylistsScreen} />
        ) : (
          <PersonalPlaylistCard
            busy={decoding}
            onPlayTracks={handlePlayPersonalPlaylist}
            onAddTrackToQueue={handleAddPersonalTrackToQueue}
          />
        )}

        {fileInputs}

        {editorGrid}
        {/* Bolha Flutuante (fallback caso renderizado sem barra mobile) */}
        <FloatingBubbleCard />
      </main>

      <footer className="mt-8 border-t border-studio-border bg-studio-card/60">
        <div className="mx-auto flex max-w-5xl flex-wrap items-center justify-between gap-2 px-4 py-3 text-xs text-gray-400 sm:px-6">
          <span className="inline-flex items-center gap-1.5">
            <ShieldCheck
              className="h-3.5 w-3.5 shrink-0 text-emerald-400"
              aria-hidden="true"
            />
            <span>Proteção contra estouro e normalização (-1 dBTP) ativas</span>
          </span>
          <span>Processamento offline no navegador · Sem envio para servidores</span>
        </div>
      </footer>
    </div>
  );
}

export default LocalStudioApp;
