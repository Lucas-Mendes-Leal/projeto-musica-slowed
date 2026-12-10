import type { ReverbRoomType } from '@slowcore/audio-presets';
import { Cpu, Download, Disc3, RefreshCw, Sliders, Sparkles, Wand2 } from 'lucide-react';
import { useEffect, useMemo, useState } from 'react';
import { studioClient } from '../api/studioClient.js';
import type {
  DemucsModelName,
  GpuCapabilities,
  LofiFitResponse,
  OutputFormat,
  ProducerRenderResponse,
  StemChannelSettings,
  StemSeparation,
  StyleCategory,
  StyleEngine,
  StylePresetInfo,
  StyleTransferResponse,
  TrackItem,
} from '../types/studio.js';
import { REVERB_LABELS_PT, formatSeconds } from '../utils/formatters.js';

interface ProducerModePanelProps {
  tracks: TrackItem[];
  selectedTrackId: string | null;
  gpuCapabilities: GpuCapabilities | null;
  styles: StylePresetInfo[];
  separations: StemSeparation[];
  onRefreshCapabilities: (probeAcestep?: boolean) => Promise<void>;
  onSeparated: (created: StemSeparation) => void;
  onRefreshJobs: () => Promise<void>;
}

type CategoryFilter = 'all' | StyleCategory;

const LOFI_STYLE_ID = 'lofi-chillhop';

const LOFI_FIT_STYLES: Record<LofiFitResponse['level'], string> = {
  boa: 'border-emerald-500/40 bg-emerald-500/10 text-emerald-200',
  media: 'border-amber-500/40 bg-amber-500/10 text-amber-200',
  dificil: 'border-rose-500/40 bg-rose-500/10 text-rose-200',
  instrumental: 'border-slate-500/40 bg-slate-500/10 text-slate-200',
};

// Limite do ACE-Step 1.5 por geração (o backend aceita até 600 s).
const FULL_SONG_MAX_SECONDS = 600;

const CATEGORY_TABS: Array<{ id: CategoryFilter; label: string }> = [
  { id: 'all', label: 'Todos (9)' },
  { id: 'acustico', label: 'Acústico' },
  { id: 'eletronico', label: 'Eletrônico' },
  { id: 'urbano', label: 'Urbano' },
  { id: 'atmosferico', label: 'Atmosférico' },
];

const MIX_SHORTCUTS: Array<{ id: string; label: string; styleId?: string }> = [
  { id: 'slowed-producer', label: 'Slowed + Reverb Produtor', styleId: 'slowed-producer' },
  { id: 'phonk-drift', label: 'Phonk 808', styleId: 'phonk-drift' },
  { id: 'vaporwave-dream', label: 'Vaporwave VHS', styleId: 'vaporwave-dream' },
  { id: 'lofi-chillhop', label: 'Lo-Fi Fita', styleId: 'lofi-chillhop' },
  { id: 'dub-reggae', label: 'Dub Espacial', styleId: 'dub-reggae' },
  { id: 'voz-destaque', label: 'Voz em Destaque' },
  { id: 'so-instrumental', label: 'Só Instrumental (Karaokê)' },
];

const MODEL_OPTIONS: Array<{ id: DemucsModelName; label: string; detail: string }> = [
  { id: 'htdemucs', label: 'Demucs v4 (htdemucs)', detail: '4 faixas · equilibrado e rápido' },
  { id: 'htdemucs_ft', label: 'Demucs Fine-Tuned (htdemucs_ft)', detail: '4 faixas · precisão extra' },
  { id: 'htdemucs_6s', label: 'Demucs 6 Stems (htdemucs_6s)', detail: '6 faixas · inclui violão e piano' },
];

function getDefaultStemChannel(name: string): StemChannelSettings {
  if (name === 'vocals') {
    return {
      gainDb: 1.0,
      mute: false,
      solo: false,
      reverbRoom: 'hall',
      reverbWet: 0.36,
      lowPassHz: 16500,
      highPassHz: 90,
      saturation: 0,
      stereoWidth: 1.1,
    };
  }
  if (name === 'other' || name === 'guitar' || name === 'piano') {
    return {
      gainDb: -0.5,
      mute: false,
      solo: false,
      reverbRoom: 'hall',
      reverbWet: 0.32,
      lowPassHz: 14500,
      highPassHz: 120,
      saturation: 0,
      stereoWidth: 1.2,
    };
  }
  return {
    gainDb: 0.5,
    mute: false,
    solo: false,
    reverbRoom: 'none',
    reverbWet: 0,
    lowPassHz: name === 'bass' ? 4000 : 18500,
    highPassHz: name === 'bass' ? 28 : 20,
    saturation: 0,
    stereoWidth: 1.0,
  };
}

function buildDefaultChannels(stemNames: string[]): Record<string, StemChannelSettings> {
  const defaults: Record<string, StemChannelSettings> = {};
  for (const name of stemNames) {
    if (name === 'no_vocals') continue;
    defaults[name] = getDefaultStemChannel(name);
  }
  return defaults;
}

export function ProducerModePanel({
  tracks,
  selectedTrackId,
  gpuCapabilities,
  styles,
  separations,
  onRefreshCapabilities,
  onSeparated,
  onRefreshJobs,
}: ProducerModePanelProps) {
  const [sourceTrackId, setSourceTrackId] = useState<string>(selectedTrackId || tracks[0]?.id || '');
  const [modelName, setModelName] = useState<DemucsModelName>('htdemucs');
  const [separating, setSeparating] = useState(false);

  const [selectedSepId, setSelectedSepId] = useState<string>(separations[0]?.separationId || '');
  const [channels, setChannels] = useState<Record<string, StemChannelSettings>>({});
  const [mixSpeed, setMixSpeed] = useState(0.85);
  const [mixPreservePitch, setMixPreservePitch] = useState(false);
  const [subBassBoostDb, setSubBassBoostDb] = useState(3.5);
  const [drumPunch, setDrumPunch] = useState(0.45);
  const [activeMixShortcutId, setActiveMixShortcutId] = useState<string>('slowed-producer');
  const [mixFormat, setMixFormat] = useState<OutputFormat>('mp3');
  const [mixing, setMixing] = useState(false);
  const [mixResult, setMixResult] = useState<ProducerRenderResponse | null>(null);

  const [categoryFilter, setCategoryFilter] = useState<CategoryFilter>('all');
  const [selectedStyleId, setSelectedStyleId] = useState<string>('jazz-lounge');
  const [styleEngine, setStyleEngine] = useState<StyleEngine>('acestep-1.5');
  const [customPrompt, setCustomPrompt] = useState<string>('');
  const [lyrics, setLyrics] = useState<string>('');
  const [keepOriginalVocals, setKeepOriginalVocals] = useState(true);
  // null = automático (segue o aviso "Combina com Lo-Fi?"); true/false = escolha da pessoa.
  const [vocalFreeGuideChoice, setVocalFreeGuideChoice] = useState<boolean | null>(null);
  const [vocalBlend, setVocalBlend] = useState(0.85);
  const [startOffsetSeconds, setStartOffsetSeconds] = useState(0);
  const [maxDurationSeconds, setMaxDurationSeconds] = useState(30);
  const [fullSong, setFullSong] = useState(false);
  const [coverStrength, setCoverStrength] = useState(0.78);
  const [inferenceSteps, setInferenceSteps] = useState(8);
  const [styleFormat, setStyleFormat] = useState<OutputFormat>('mp3');
  const [styling, setStyling] = useState(false);
  const [styleResult, setStyleResult] = useState<StyleTransferResponse | null>(null);
  const fullSongAvailable = styleEngine === 'acestep-1.5' || styleEngine === 'acestep-local';
  const useFullSong = fullSong && fullSongAvailable;

  const [refreshingCaps, setRefreshingCaps] = useState(false);
  const [localError, setLocalError] = useState<string | null>(null);

  useEffect(() => {
    const firstTrackId = tracks[0]?.id ?? '';
    if (!sourceTrackId && (selectedTrackId || firstTrackId)) {
      setSourceTrackId(selectedTrackId || firstTrackId);
    } else if (sourceTrackId && tracks.length > 0 && !tracks.some((t) => t.id === sourceTrackId)) {
      setSourceTrackId(firstTrackId);
    }
  }, [tracks, selectedTrackId, sourceTrackId]);

  useEffect(() => {
    const firstSep = separations[0];
    if (!firstSep) {
      setSelectedSepId('');
      return;
    }
    if (!separations.some((s) => s.separationId === selectedSepId)) {
      setSelectedSepId(firstSep.separationId);
    }
  }, [separations, selectedSepId]);

  const activeSeparation = useMemo(
    () => separations.find((s) => s.separationId === selectedSepId) ?? null,
    [separations, selectedSepId],
  );

  useEffect(() => {
    if (!activeSeparation) {
      setChannels({});
      return;
    }
    setChannels(buildDefaultChannels(activeSeparation.stems.map((s) => s.stemName)));
  }, [activeSeparation]);

  const [lofiFit, setLofiFit] = useState<LofiFitResponse | null>(null);
  const lofiFitSeparationId =
    selectedStyleId === LOFI_STYLE_ID ? (activeSeparation?.separationId ?? null) : null;

  // Guia sem voz: ligada sozinha quando o aviso diz "Pode funcionar" ou "Difícil" (R0d/R0e).
  const vocalFreeGuideSuggested = lofiFit?.level === 'media' || lofiFit?.level === 'dificil';
  const vocalFreeGuideAvailable = fullSongAvailable && keepOriginalVocals;
  const vocalFreeGuide =
    vocalFreeGuideAvailable && (vocalFreeGuideChoice ?? vocalFreeGuideSuggested);

  useEffect(() => {
    setVocalFreeGuideChoice(null);
  }, [activeSeparation?.separationId]);

  useEffect(() => {
    setLofiFit(null);
    if (!lofiFitSeparationId) return;
    let cancelled = false;
    studioClient
      .getLofiFit(lofiFitSeparationId)
      .then((fit) => {
        if (!cancelled) setLofiFit(fit);
      })
      .catch(() => {
        // O aviso é só uma ajuda: se falhar, o painel segue sem ele.
      });
    return () => {
      cancelled = true;
    };
  }, [lofiFitSeparationId]);

  const aiStyles = useMemo(() => {
    const filtered = styles.filter((item) => item.id !== 'slowed-producer');
    return filtered.length > 0 ? filtered : styles;
  }, [styles]);

  const selectedStyle = useMemo(
    () => aiStyles.find((s) => s.id === selectedStyleId) ?? aiStyles[0] ?? null,
    [aiStyles, selectedStyleId],
  );

  useEffect(() => {
    if (selectedStyle && !customPrompt) {
      setCustomPrompt(selectedStyle.promptTemplate);
      if (typeof selectedStyle.defaultCoverStrength === 'number') {
        setCoverStrength(selectedStyle.defaultCoverStrength);
      }
    }
  }, [selectedStyle, customPrompt]);

  const visibleStyles = useMemo(() => {
    if (categoryFilter === 'all') return aiStyles;
    return aiStyles.filter((item) => item.category === categoryFilter);
  }, [aiStyles, categoryFilter]);

  function handleSelectStyle(style: StylePresetInfo) {
    setSelectedStyleId(style.id);
    setCustomPrompt(style.promptTemplate);
    setCoverStrength(style.defaultCoverStrength ?? 0.78);
  }

  function handleApplyMixShortcut(shortcutId: string, styleId?: string) {
    setActiveMixShortcutId(shortcutId);
    const stemNames = activeSeparation
      ? activeSeparation.stems.filter((s) => s.stemName !== 'no_vocals').map((s) => s.stemName)
      : Object.keys(channels);
    const base = buildDefaultChannels(stemNames);

    if (shortcutId === 'voz-destaque') {
      for (const name of stemNames) {
        const current = base[name] ?? getDefaultStemChannel(name);
        if (name === 'vocals') {
          base[name] = {
            ...current,
            gainDb: 3.0,
            mute: false,
            solo: false,
            reverbRoom: 'room',
            reverbWet: 0.22,
          };
        } else if (name === 'drums' || name === 'bass') {
          base[name] = { ...current, gainDb: -4.0, mute: false, solo: false };
        } else {
          base[name] = { ...current, gainDb: -3.0, mute: false, solo: false };
        }
      }
      setChannels(base);
      setMixSpeed(1.0);
      setMixPreservePitch(true);
      setSubBassBoostDb(0.0);
      setDrumPunch(0.2);
      return;
    }

    if (shortcutId === 'so-instrumental') {
      for (const name of stemNames) {
        const current = base[name] ?? getDefaultStemChannel(name);
        base[name] = {
          ...current,
          mute: name === 'vocals',
          solo: false,
        };
      }
      setChannels(base);
      setMixSpeed(1.0);
      setMixPreservePitch(true);
      setSubBassBoostDb(1.5);
      setDrumPunch(0.35);
      return;
    }

    const recipe = styleId ? styles.find((item) => item.id === styleId) : undefined;
    if (recipe) {
      if (recipe.channels && Object.keys(recipe.channels).length > 0) {
        const merged = { ...base };
        for (const name of stemNames) {
          const presetChannel = recipe.channels[name];
          if (presetChannel) {
            merged[name] = { ...presetChannel, mute: false, solo: false };
          }
        }
        setChannels(merged);
      } else {
        setChannels(base);
      }
      setMixSpeed(recipe.defaultSpeed);
      if (typeof recipe.preservePitch === 'boolean') {
        setMixPreservePitch(recipe.preservePitch);
      }
      if (typeof recipe.subBassBoostDb === 'number') {
        setSubBassBoostDb(recipe.subBassBoostDb);
      }
      if (typeof recipe.drumPunch === 'number') {
        setDrumPunch(recipe.drumPunch);
      }
    }
  }

  function updateStemChannel(stemName: string, patch: Partial<StemChannelSettings>) {
    setChannels((prev) => {
      const current = prev[stemName] ?? getDefaultStemChannel(stemName);
      return {
        ...prev,
        [stemName]: {
          ...current,
          ...patch,
        },
      };
    });
  }

  async function handleSeparate() {
    if (!sourceTrackId) return;
    setSeparating(true);
    setLocalError(null);
    try {
      const created = await studioClient.separateTrackStems({
        trackId: sourceTrackId,
        modelName,
        device: 'auto',
        shifts: 1,
      });
      onSeparated(created);
      setSelectedSepId(created.separationId);
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Falha ao separar voz e instrumentos.');
    } finally {
      setSeparating(false);
    }
  }

  async function handleMixProducer() {
    if (!activeSeparation) return;
    setMixing(true);
    setLocalError(null);
    try {
      const rendered = await studioClient.mixProducerStems({
        separationId: activeSeparation.separationId,
        trackId: activeSeparation.trackId,
        outputFormat: mixFormat,
        speed: mixSpeed,
        preservePitch: mixPreservePitch,
        subBassBoostDb,
        drumPunch,
        channels,
      });
      setMixResult(rendered);
      await onRefreshJobs();
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Falha na mixagem Stem-Aware.');
    } finally {
      setMixing(false);
    }
  }

  async function handleRunStyleTransfer() {
    if (!activeSeparation && !sourceTrackId) return;
    setStyling(true);
    setLocalError(null);
    try {
      const selectedTrack = tracks.find(
        (t) => t.id === (activeSeparation?.trackId || sourceTrackId),
      );
      const detectedBpm =
        selectedTrack?.detectedBpm != null ? Math.round(selectedTrack.detectedBpm) : null;
      const generated = await studioClient.runStyleTransfer({
        trackId: activeSeparation?.trackId || sourceTrackId || null,
        separationId: activeSeparation?.separationId || null,
        styleId: selectedStyleId,
        engine: styleEngine,
        customPrompt: customPrompt.trim() || null,
        lyrics: keepOriginalVocals ? null : lyrics.trim() || null,
        keepOriginalVocals,
        vocalFreeGuide,
        vocalBlend,
        // Música inteira: começa do zero e pede o máximo (o backend corta no fim da faixa).
        startOffsetSeconds: useFullSong ? 0 : startOffsetSeconds,
        maxDurationSeconds: useFullSong ? FULL_SONG_MAX_SECONDS : maxDurationSeconds,
        coverStrength,
        inferenceSteps,
        bpm: detectedBpm,
        guidanceScale: 1.0,
        outputFormat: styleFormat,
        device: 'auto',
      });
      setStyleResult(generated);
      await onRefreshJobs();
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Falha ao aplicar troca de estilo.');
    } finally {
      setStyling(false);
    }
  }

  async function handleRecheckHardware() {
    setRefreshingCaps(true);
    try {
      await onRefreshCapabilities(true);
    } finally {
      setRefreshingCaps(false);
    }
  }

  return (
    <div className="space-y-6">
      {localError && (
        <div
          role="alert"
          className="rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-3 text-sm text-rose-200"
        >
          {localError}
        </div>
      )}

      {/* Cartão de Hardware GPU */}
      <section className="rounded-2xl border border-studio-border bg-studio-card p-5">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="min-w-0 space-y-1">
            <div className="flex flex-wrap items-center gap-2">
              <Cpu className="h-5 w-5 text-cyan-400" aria-hidden="true" />
              <h2 className="text-base font-bold text-white">
                Modo Produtor (IA Local na Placa de Vídeo)
              </h2>
            </div>
            <p className="text-xs text-slate-400">
              Separe voz, bateria, baixo e harmonia com o Demucs na sua GPU e crie novas versões
              sem enviar músicas para servidores externos.
            </p>
          </div>

          <button
            type="button"
            onClick={() => void handleRecheckHardware()}
            disabled={refreshingCaps}
            className="inline-flex items-center gap-2 rounded-lg border border-studio-border bg-studio-bg px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:border-slate-500 disabled:opacity-50"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${refreshingCaps ? 'animate-spin' : ''}`} />
            Atualizar status GPU
          </button>
        </div>

        <div className="mt-4 flex flex-wrap gap-2 text-xs">
          <span
            className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 font-medium ${
              gpuCapabilities?.cudaAvailable
                ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-300'
                : 'border-amber-500/40 bg-amber-500/10 text-amber-200'
            }`}
          >
            {gpuCapabilities?.cudaAvailable
              ? `GPU CUDA: ${gpuCapabilities.deviceName || 'Ativa'} (${gpuCapabilities.vramFreeMb ?? '?'} / ${gpuCapabilities.vramTotalMb ?? '?'} MB VRAM livres)`
              : 'CUDA não detectado · operando via CPU'}
          </span>

          <span
            className={`rounded-full border px-3 py-1 font-medium ${
              gpuCapabilities?.demucsAvailable
                ? 'border-violet-500/40 bg-violet-500/10 text-violet-200'
                : 'border-slate-700 bg-studio-bg text-slate-400'
            }`}
          >
            {gpuCapabilities?.demucsAvailable ? 'Demucs pronto' : 'Demucs não instalado'}
          </span>

          <span
            className={`rounded-full border px-3 py-1 font-medium ${
              gpuCapabilities?.acestepDiffusersAvailable
                ? 'border-cyan-500/40 bg-cyan-500/10 text-cyan-200'
                : 'border-slate-700 bg-studio-bg text-slate-400'
            }`}
          >
            {gpuCapabilities?.acestepDiffusersAvailable
              ? 'ACE-Step 1.5 (GPU) pronto'
              : 'ACE-Step 1.5 (diffusers) indisponível'}
          </span>

          <span
            className={`rounded-full border px-3 py-1 font-medium ${
              gpuCapabilities?.acestepServerAvailable
                ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-200'
                : 'border-studio-border bg-studio-bg text-slate-400'
            }`}
          >
            {gpuCapabilities?.acestepServerAvailable
              ? 'Servidor ACE-Step ativo (:8001)'
              : 'Servidor ACE-Step opcional (desligado)'}
          </span>
        </div>
      </section>

      {/* Bloco 1: Separação Demucs */}
      <section className="rounded-2xl border border-studio-border bg-studio-card p-5">
        <div className="flex items-center gap-2">
          <Disc3 className="h-5 w-5 text-violet-400" aria-hidden="true" />
          <h3 className="text-base font-bold text-white">
            1. Separar Voz e Instrumentos (Demucs)
          </h3>
        </div>
        <p className="mt-1 text-xs text-slate-400">
          O modelo divide a música pronta em faixas isoladas (*stems*). Na 1ª execução, o pacote
          gratuito do modelo escolhido é baixado uma única vez para o cache local.
        </p>

        <div className="mt-4 grid grid-cols-1 gap-4 md:grid-cols-3">
          <label className="block space-y-1 text-xs">
            <span className="font-medium text-slate-300">Música da biblioteca</span>
            <select
              value={sourceTrackId}
              onChange={(e) => setSourceTrackId(e.target.value)}
              className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
            >
              {tracks.length === 0 ? (
                <option value="">Envie uma música na aba Estúdio primeiro</option>
              ) : (
                tracks.map((track) => (
                  <option key={track.id} value={track.id}>
                    {track.title}
                    {track.artist ? ` — ${track.artist}` : ''}
                  </option>
                ))
              )}
            </select>
          </label>

          <label className="block space-y-1 text-xs">
            <span className="font-medium text-slate-300">Modelo de separação</span>
            <select
              value={modelName}
              onChange={(e) => setModelName(e.target.value as DemucsModelName)}
              className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
            >
              {MODEL_OPTIONS.map((opt) => (
                <option key={opt.id} value={opt.id}>
                  {opt.label} · {opt.detail}
                </option>
              ))}
            </select>
          </label>

          <div className="flex items-end">
            <button
              type="button"
              onClick={() => void handleSeparate()}
              disabled={separating || !sourceTrackId}
              className="inline-flex w-full items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-violet-600 to-cyan-600 px-4 py-2.5 text-sm font-semibold text-white shadow-lg shadow-violet-950/40 transition hover:brightness-110 disabled:cursor-not-allowed disabled:opacity-50"
            >
              <Sparkles className="h-4 w-4" />
              {separating ? 'Separando faixas na GPU...' : 'Separar Voz e Instrumentos'}
            </button>
          </div>
        </div>

        {separations.length > 0 && (
          <div className="mt-5 space-y-4 border-t border-studio-border pt-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <label className="flex flex-wrap items-center gap-2 text-xs">
                <span className="font-medium text-slate-300">Separação ativa:</span>
                <select
                  value={selectedSepId}
                  onChange={(e) => setSelectedSepId(e.target.value)}
                  className="rounded-lg border border-studio-border bg-studio-bg px-3 py-1.5 text-xs text-white"
                >
                  {separations.map((sep) => (
                    <option key={sep.separationId} value={sep.separationId}>
                      {sep.title} · {sep.modelName} ({sep.deviceUsed.toUpperCase()} ·{' '}
                      {sep.elapsedSeconds}s)
                    </option>
                  ))}
                </select>
              </label>

              {activeSeparation && (
                <div className="flex flex-wrap gap-2 text-xs text-slate-300">
                  <span className="rounded-md bg-studio-bg px-2.5 py-1">
                    Duração: {formatSeconds(activeSeparation.durationSeconds)}
                  </span>
                  <span className="rounded-md bg-studio-bg px-2.5 py-1">
                    Tempo GPU/CPU: {activeSeparation.elapsedSeconds}s
                  </span>
                  {activeSeparation.peakVramMb !== null && (
                    <span className="rounded-md bg-studio-bg px-2.5 py-1 text-cyan-300">
                      Pico VRAM: {activeSeparation.peakVramMb} MB
                    </span>
                  )}
                </div>
              )}
            </div>

            {activeSeparation && (
              <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
                {activeSeparation.stems.map((stem) => (
                  <div
                    key={stem.stemName}
                    className="min-w-0 rounded-xl border border-studio-border bg-studio-bg/70 p-3"
                  >
                    <div className="mb-2 flex items-center justify-between gap-2">
                      <span className="truncate text-sm font-semibold text-white">
                        {stem.label}
                      </span>
                      <a
                        href={stem.downloadUrl}
                        download={stem.filename}
                        className="inline-flex shrink-0 items-center gap-1 rounded-md border border-studio-border px-2 py-1 text-xs text-slate-200 hover:border-cyan-400"
                      >
                        <Download className="h-3 w-3" />
                        WAV
                      </a>
                    </div>
                    <audio controls preload="none" src={stem.previewUrl} className="w-full" />
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </section>

      {/* Bloco 2: Mesa Stem-Aware & Presets de Mixagem */}
      <section className="rounded-2xl border border-studio-border bg-studio-card p-5">
        <div className="flex items-center gap-2">
          <Sliders className="h-5 w-5 text-emerald-400" aria-hidden="true" />
          <h3 className="text-base font-bold text-white">
            2. Mesa Stem-Aware &amp; Presets de Mixagem (Música Inteira, Rápido)
          </h3>
        </div>
        <p className="mt-1 text-xs text-slate-400">
          Ajusta os instrumentos originais da música (eco limpo só na voz, bateria seca, subgrave ou
          karaokê) na faixa inteira, sem gerar instrumentos novos.
        </p>

        {!activeSeparation ? (
          <p className="mt-4 rounded-xl border border-dashed border-studio-border bg-studio-bg/50 p-4 text-xs text-slate-400">
            Separe uma música acima para habilitar a mixagem independente de Voz, Bateria, Baixo e
            Harmonia.
          </p>
        ) : (
          <div className="mt-4 space-y-4">
            <div className="space-y-2 rounded-xl border border-studio-border bg-studio-bg/50 p-3">
              <div className="text-xs font-medium text-slate-300">
                Atalhos de 1 clique para a Mesa Stem-Aware:
              </div>
              <div className="flex flex-wrap gap-2">
                {MIX_SHORTCUTS.map((shortcut) => (
                  <button
                    key={shortcut.id}
                    type="button"
                    onClick={() => handleApplyMixShortcut(shortcut.id, shortcut.styleId)}
                    className={`rounded-full border px-3 py-1 text-xs font-medium transition ${
                      activeMixShortcutId === shortcut.id
                        ? 'border-emerald-400 bg-emerald-500/20 text-white'
                        : 'border-studio-border bg-studio-card text-slate-300 hover:border-slate-500'
                    }`}
                  >
                    {shortcut.label}
                  </button>
                ))}
              </div>
            </div>
            <div className="grid grid-cols-1 gap-3 md:grid-cols-2">
              {activeSeparation.stems
                .filter((s) => s.stemName !== 'no_vocals')
                .map((stem) => {
                  const cfg = channels[stem.stemName] ?? getDefaultStemChannel(stem.stemName);
                  return (
                    <div
                      key={stem.stemName}
                      className="space-y-3 rounded-xl border border-studio-border bg-studio-bg/70 p-3.5"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="text-sm font-semibold text-white">{stem.label}</span>
                        <div className="flex gap-1.5">
                          <button
                            type="button"
                            onClick={() => updateStemChannel(stem.stemName, { solo: !cfg.solo })}
                            className={`rounded px-2 py-0.5 text-xs font-semibold ${
                              cfg.solo
                                ? 'bg-amber-500 text-slate-950'
                                : 'border border-studio-border text-slate-300'
                            }`}
                          >
                            Solo
                          </button>
                          <button
                            type="button"
                            onClick={() => updateStemChannel(stem.stemName, { mute: !cfg.mute })}
                            className={`rounded px-2 py-0.5 text-xs font-semibold ${
                              cfg.mute
                                ? 'bg-rose-500 text-white'
                                : 'border border-studio-border text-slate-300'
                            }`}
                          >
                            Mudo
                          </button>
                        </div>
                      </div>

                      <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                        <label className="space-y-1 text-xs">
                          <div className="flex justify-between text-slate-300">
                            <span>Volume</span>
                            <span className="font-mono">
                              {cfg.gainDb > 0 ? '+' : ''}
                              {cfg.gainDb.toFixed(1)} dB
                            </span>
                          </div>
                          <input
                            type="range"
                            min={-24}
                            max={12}
                            step={0.5}
                            value={cfg.gainDb}
                            onChange={(e) =>
                              updateStemChannel(stem.stemName, { gainDb: Number(e.target.value) })
                            }
                            className="w-full accent-violet-500"
                          />
                        </label>

                        <label className="space-y-1 text-xs">
                          <div className="flex justify-between text-slate-300">
                            <span>Eco (Reverb)</span>
                            <span className="font-mono">{Math.round(cfg.reverbWet * 100)}%</span>
                          </div>
                          <input
                            type="range"
                            min={0}
                            max={0.85}
                            step={0.05}
                            value={cfg.reverbWet}
                            onChange={(e) =>
                              updateStemChannel(stem.stemName, {
                                reverbWet: Number(e.target.value),
                                reverbRoom:
                                  Number(e.target.value) > 0 && cfg.reverbRoom === 'none'
                                    ? 'hall'
                                    : cfg.reverbRoom,
                              })
                            }
                            className="w-full accent-cyan-400"
                          />
                        </label>
                      </div>

                      <label className="flex items-center justify-between gap-2 text-xs text-slate-300">
                        <span>Ambiente da sala</span>
                        <select
                          value={cfg.reverbRoom}
                          onChange={(e) =>
                            updateStemChannel(stem.stemName, {
                              reverbRoom: e.target.value as ReverbRoomType,
                            })
                          }
                          className="rounded border border-studio-border bg-studio-card px-2 py-1 text-xs text-white"
                        >
                          {(['none', 'room', 'hall', 'cathedral', 'dream'] as const).map((room) => (
                            <option key={room} value={room}>
                              {REVERB_LABELS_PT[room]}
                            </option>
                          ))}
                        </select>
                      </label>
                    </div>
                  );
                })}
            </div>

            <div className="grid grid-cols-1 gap-4 rounded-xl border border-studio-border bg-studio-bg/60 p-4 md:grid-cols-4">
              <label className="space-y-1 text-xs">
                <div className="flex justify-between text-slate-300">
                  <span>Velocidade</span>
                  <span className="font-mono">{mixSpeed.toFixed(2)}x</span>
                </div>
                <input
                  type="range"
                  min={0.6}
                  max={1.4}
                  step={0.01}
                  value={mixSpeed}
                  onChange={(e) => setMixSpeed(Number(e.target.value))}
                  className="w-full accent-violet-500"
                />
                <span className="flex items-center gap-1.5 pt-1 text-slate-400">
                  <input
                    type="checkbox"
                    checked={mixPreservePitch}
                    onChange={(e) => setMixPreservePitch(e.target.checked)}
                    className="rounded accent-violet-500"
                  />
                  Manter tom original
                </span>
              </label>

              <label className="space-y-1 text-xs">
                <div className="flex justify-between text-slate-300">
                  <span>Reforço Subgrave (Baixo)</span>
                  <span className="font-mono">
                    {subBassBoostDb > 0 ? '+' : ''}
                    {subBassBoostDb.toFixed(1)} dB
                  </span>
                </div>
                <input
                  type="range"
                  min={-3}
                  max={9}
                  step={0.5}
                  value={subBassBoostDb}
                  onChange={(e) => setSubBassBoostDb(Number(e.target.value))}
                  className="w-full accent-emerald-500"
                />
              </label>

              <label className="space-y-1 text-xs">
                <div className="flex justify-between text-slate-300">
                  <span>Firmeza da Batida (Bateria)</span>
                  <span className="font-mono">{Math.round(drumPunch * 100)}%</span>
                </div>
                <input
                  type="range"
                  min={0}
                  max={1}
                  step={0.05}
                  value={drumPunch}
                  onChange={(e) => setDrumPunch(Number(e.target.value))}
                  className="w-full accent-amber-400"
                />
              </label>

              <div className="flex flex-col justify-between gap-2">
                <label className="space-y-1 text-xs">
                  <span className="text-slate-300">Formato</span>
                  <select
                    value={mixFormat}
                    onChange={(e) => setMixFormat(e.target.value as OutputFormat)}
                    className="w-full rounded-lg border border-studio-border bg-studio-card px-2.5 py-1.5 text-xs text-white"
                  >
                    <option value="mp3">MP3 (320 kbps)</option>
                    <option value="wav">WAV (Lossless)</option>
                    <option value="flac">FLAC (Lossless)</option>
                  </select>
                </label>

                <button
                  type="button"
                  onClick={() => void handleMixProducer()}
                  disabled={mixing}
                  className="rounded-xl bg-emerald-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-emerald-500 disabled:opacity-50"
                >
                  {mixing ? 'Renderizando mix...' : 'Renderizar Mixagem Produtor'}
                </button>
              </div>
            </div>

            {mixResult && (
              <div className="flex flex-col gap-3 rounded-xl border border-emerald-500/40 bg-emerald-500/10 p-4 sm:flex-row sm:items-center sm:justify-between">
                <div className="min-w-0 flex-1 space-y-2">
                  <div className="flex flex-wrap items-center gap-2 text-xs text-emerald-200">
                    <span className="font-semibold text-white">{mixResult.outputFilename}</span>
                    <span>· {mixResult.outputLufs?.toFixed(1) ?? '-14.0'} LUFS</span>
                    <span>· {mixResult.elapsedSeconds}s</span>
                  </div>
                  {mixResult.previewUrl && (
                    <audio controls src={mixResult.previewUrl} className="w-full" />
                  )}
                </div>
                {mixResult.downloadUrl && (
                  <a
                    href={mixResult.downloadUrl}
                    download={mixResult.outputFilename}
                    className="inline-flex shrink-0 items-center justify-center gap-2 rounded-xl bg-emerald-600 px-4 py-2 text-xs font-semibold text-white hover:bg-emerald-500"
                  >
                    <Download className="h-4 w-4" />
                    Baixar Mixagem Produtor
                  </a>
                )}
              </div>
            )}
          </div>
        )}
      </section>

      {/* Bloco 3: Troca de Estilo por IA (ACE-Step 1.5 · Novos Instrumentos) */}
      <section className="rounded-2xl border border-studio-border bg-studio-card p-5">
        <div className="flex items-center gap-2">
          <Wand2 className="h-5 w-5 text-cyan-400" aria-hidden="true" />
          <h3 className="text-base font-bold text-white">
            3. Troca de Estilo por IA (ACE-Step 1.5 · Novos Instrumentos)
          </h3>
        </div>
        <p className="mt-1 text-xs text-slate-400">
          Recria a música em outro estilo com novos instrumentos pela IA na sua RTX 3060 (48 kHz
          estéreo) mantendo a melodia base e, se quiser, a sua voz original. Na 1ª execução, o modelo
          gratuito (~5,9 GB, licença MIT) é baixado uma única vez para o cache local.
        </p>

        <div className="mt-4 flex flex-wrap gap-2">
          {CATEGORY_TABS.map((tab) => (
            <button
              key={tab.id}
              type="button"
              onClick={() => setCategoryFilter(tab.id)}
              className={`rounded-full border px-3 py-1 text-xs font-medium transition ${
                categoryFilter === tab.id
                  ? 'border-cyan-400 bg-cyan-500/20 text-white'
                  : 'border-studio-border bg-studio-bg text-slate-300 hover:border-slate-500'
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>

        <div className="mt-4 grid grid-cols-1 gap-3 md:grid-cols-2">
          {visibleStyles.map((style) => {
            const active = style.id === selectedStyleId;
            return (
              <button
                key={style.id}
                type="button"
                onClick={() => handleSelectStyle(style)}
                className={`flex flex-col items-start gap-1 rounded-xl border p-3.5 text-left transition ${
                  active
                    ? 'border-cyan-400 bg-cyan-500/15 text-white'
                    : 'border-studio-border bg-studio-bg/60 text-slate-300 hover:border-slate-500'
                }`}
              >
                <div className="flex w-full flex-wrap items-center justify-between gap-2">
                  <span className="text-sm font-bold text-white">{style.name}</span>
                  <span className="rounded bg-studio-card px-2 py-0.5 text-[11px] text-cyan-300">
                    {style.suggestedBpmHint}
                  </span>
                </div>
                <span className="text-xs font-medium text-slate-200">{style.subtitle}</span>
                <span className="text-[11px] text-slate-400">{style.instrumentsSummary}</span>
              </button>
            );
          })}
        </div>

        <div className="mt-5 grid grid-cols-1 gap-4 rounded-xl border border-studio-border bg-studio-bg/60 p-4 md:grid-cols-2">
          <div className="space-y-3">
            <label className="block space-y-1 text-xs">
              <span className="font-medium text-slate-300">Motor de transformação por IA</span>
              <select
                value={styleEngine}
                onChange={(e) => setStyleEngine(e.target.value as StyleEngine)}
                className="w-full rounded-lg border border-studio-border bg-studio-card px-3 py-2 text-sm text-white"
              >
                <option value="acestep-1.5">
                  ACE-Step 1.5 Nativo (GPU local · 48 kHz · Recomendado)
                </option>
                <option value="acestep-local">
                  Servidor ACE-Step 1.5 Local (HTTP porta 8001)
                </option>
              </select>
            </label>

            <label className="block space-y-1 text-xs">
              <span className="font-medium text-slate-300">
                Descrição do estilo para o ACE-Step 1.5 (em inglês dá melhores resultados)
              </span>
              <textarea
                rows={3}
                value={customPrompt}
                onChange={(e) => setCustomPrompt(e.target.value)}
                className="w-full rounded-lg border border-studio-border bg-studio-card px-3 py-2 text-xs text-white"
              />
            </label>

            {!keepOriginalVocals && (
              <label className="block space-y-1 text-xs">
                <span className="font-medium text-slate-300">
                  Letra opcional para IA cantar (deixe vazio para base instrumental)
                </span>
                <textarea
                  rows={2}
                  value={lyrics}
                  onChange={(e) => setLyrics(e.target.value)}
                  placeholder="[Instrumental]"
                  className="w-full rounded-lg border border-studio-border bg-studio-card px-3 py-2 text-xs text-white"
                />
              </label>
            )}
          </div>

          <div className="space-y-3">
            <div className="grid grid-cols-2 gap-3 text-xs">
              <label className="col-span-2 space-y-1">
                <div className="flex justify-between text-slate-300">
                  <span>Fidelidade à música original (cover)</span>
                  <span className="font-mono text-cyan-300">
                    {Math.round(coverStrength * 100)}%
                  </span>
                </div>
                <input
                  type="range"
                  min={0.15}
                  max={0.95}
                  step={0.05}
                  value={coverStrength}
                  onChange={(e) => setCoverStrength(Number(e.target.value))}
                  className="w-full accent-cyan-400"
                />
                <span className="block text-[11px] text-slate-400">
                  Menor = muda mais o gênero e os instrumentos · Maior = fica mais fiel ao arranjo
                </span>
              </label>

              {fullSongAvailable && (
                <label className="col-span-2 space-y-1 text-slate-200">
                  <span className="flex items-center gap-2">
                    <input
                      type="checkbox"
                      checked={fullSong}
                      onChange={(e) => setFullSong(e.target.checked)}
                      className="rounded accent-cyan-400"
                    />
                    Música inteira (até 10 min)
                  </span>
                  <span className="block text-[11px] text-slate-400">
                    Leva alguns minutos na placa de vídeo. Músicas de 2 a 4 minutos ficam mais
                    estáveis; nas mais longas a IA pode repetir partes.
                  </span>
                </label>
              )}

              <label className="space-y-1">
                <span className="text-slate-300">
                  Duração do trecho ({useFullSong ? 'música inteira' : `${maxDurationSeconds}s`})
                </span>
                <input
                  type="range"
                  min={15}
                  max={120}
                  step={5}
                  value={maxDurationSeconds}
                  disabled={useFullSong}
                  onChange={(e) => setMaxDurationSeconds(Number(e.target.value))}
                  className="w-full accent-cyan-400 disabled:opacity-40"
                />
              </label>

              <label className="space-y-1">
                <span className="text-slate-300">Início na música ({startOffsetSeconds}s)</span>
                <input
                  type="number"
                  min={0}
                  max={600}
                  value={useFullSong ? 0 : startOffsetSeconds}
                  disabled={useFullSong}
                  onChange={(e) => setStartOffsetSeconds(Math.max(0, Number(e.target.value)))}
                  className="w-full rounded border border-studio-border bg-studio-card px-2 py-1 text-white disabled:opacity-40"
                />
              </label>

              <label className="col-span-2 space-y-1">
                <div className="flex justify-between text-slate-300">
                  <span>Qualidade / passos de difusão ({inferenceSteps} passos)</span>
                  <span className="font-mono">
                    {inferenceSteps <= 8 ? 'Turbo rápido' : 'Refinado'}
                  </span>
                </div>
                <input
                  type="range"
                  min={6}
                  max={16}
                  step={2}
                  value={inferenceSteps}
                  onChange={(e) => setInferenceSteps(Number(e.target.value))}
                  className="w-full accent-violet-500"
                />
              </label>

              <label className="col-span-2 flex items-center justify-between gap-2 text-slate-200">
                <span className="flex items-center gap-2">
                  <input
                    type="checkbox"
                    checked={keepOriginalVocals}
                    onChange={(e) => setKeepOriginalVocals(e.target.checked)}
                    className="rounded accent-cyan-400"
                  />
                  Manter voz original separada pelo Demucs
                </span>
                <span className="font-mono text-cyan-300">{Math.round(vocalBlend * 100)}%</span>
              </label>
              <span className="col-span-2 block text-[11px] text-slate-400">
                O ACE-Step ouve a música inteira junto com o tom e o BPM detectados e depois troca
                a voz da IA pela sua voz original limpa.
              </span>

              {vocalFreeGuideAvailable && (
                <label className="col-span-2 space-y-1 text-slate-200">
                  <span className="flex items-center gap-2">
                    <input
                      type="checkbox"
                      checked={vocalFreeGuide}
                      onChange={(e) => setVocalFreeGuideChoice(e.target.checked)}
                      className="rounded accent-cyan-400"
                    />
                    IA cria a base sem ouvir a voz
                    {vocalFreeGuideChoice === null && vocalFreeGuideSuggested && (
                      <span className="text-[11px] text-cyan-300">(ligado pelo aviso)</span>
                    )}
                  </span>
                  <span className="block text-[11px] text-slate-400">
                    Ajuda em músicas agitadas ou de voz forte: o ritmo encaixa melhor. Em músicas
                    calmas, deixe desligado: ouvindo a voz, a IA acompanha melhor as frases.
                  </span>
                </label>
              )}

              {keepOriginalVocals && (
                <label className="col-span-2 space-y-1">
                  <span className="text-slate-400">Presença da voz sobre o novo arranjo</span>
                  <input
                    type="range"
                    min={0}
                    max={1.4}
                    step={0.05}
                    value={vocalBlend}
                    onChange={(e) => setVocalBlend(Number(e.target.value))}
                    className="w-full accent-cyan-400"
                  />
                </label>
              )}
            </div>

            {lofiFit && (
              <div
                role="status"
                className={`rounded-lg border px-3 py-2 text-xs ${LOFI_FIT_STYLES[lofiFit.level]}`}
              >
                <p className="font-semibold">Combina com Lo-Fi? {lofiFit.label}</p>
                <ul className="mt-1 list-disc space-y-0.5 pl-4 text-[11px] opacity-90">
                  {lofiFit.reasons.map((reason) => (
                    <li key={reason}>{reason}</li>
                  ))}
                </ul>
                <p className="mt-1 text-[10px] opacity-70">
                  Estimativa a partir de {Math.round(lofiFit.analyzedSeconds)}s do meio da música.
                  Você pode gerar mesmo assim.
                </p>
              </div>
            )}

            <div className="flex flex-wrap items-end gap-3 pt-1">
              <label className="flex-1 space-y-1 text-xs">
                <span className="text-slate-300">Formato exportado</span>
                <select
                  value={styleFormat}
                  onChange={(e) => setStyleFormat(e.target.value as OutputFormat)}
                  className="w-full rounded-lg border border-studio-border bg-studio-card px-3 py-2 text-xs text-white"
                >
                  <option value="mp3">MP3 (320 kbps)</option>
                  <option value="wav">WAV (16-bit)</option>
                  <option value="flac">FLAC (Lossless)</option>
                </select>
              </label>

              <button
                type="button"
                onClick={() => void handleRunStyleTransfer()}
                disabled={styling || (!activeSeparation && !sourceTrackId)}
                className="inline-flex items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-cyan-600 to-violet-600 px-5 py-2.5 text-sm font-semibold text-white transition hover:brightness-110 disabled:cursor-not-allowed disabled:opacity-50"
              >
                <Wand2 className="h-4 w-4" />
                {styling ? 'Gerando nova versão...' : 'Criar Nova Versão'}
              </button>
            </div>
          </div>
        </div>

        {styleResult && (
          <div className="mt-4 flex flex-col gap-3 rounded-xl border border-cyan-500/40 bg-cyan-500/10 p-4 sm:flex-row sm:items-center sm:justify-between">
            <div className="min-w-0 flex-1 space-y-2">
              <div className="flex flex-wrap items-center gap-2 text-xs text-cyan-100">
                <span className="font-bold text-white">{styleResult.styleName}</span>
                <span>· Motor: {styleResult.engineUsed}</span>
                <span>· {styleResult.deviceUsed.toUpperCase()}</span>
                {styleResult.detectedKeyscale && (
                  <span>· Tom: {styleResult.detectedKeyscale}</span>
                )}
                {styleResult.resolvedBpm != null && (
                  <span>· {styleResult.resolvedBpm} BPM</span>
                )}
                <span>· {styleResult.elapsedSeconds}s</span>
                {styleResult.peakVramMb !== null && (
                  <span>· VRAM: {styleResult.peakVramMb} MB</span>
                )}
                <span>· {styleResult.outputLufs?.toFixed(1) ?? '-14.0'} LUFS</span>
              </div>
              {styleResult.previewUrl && (
                <audio controls src={styleResult.previewUrl} className="w-full" />
              )}
            </div>
            {styleResult.downloadUrl && (
              <a
                href={styleResult.downloadUrl}
                download={styleResult.outputFilename}
                className="inline-flex shrink-0 items-center justify-center gap-2 rounded-xl bg-cyan-600 px-4 py-2 text-xs font-semibold text-white hover:bg-cyan-500"
              >
                <Download className="h-4 w-4" />
                Baixar Versão Estilizada
              </a>
            )}
          </div>
        )}
      </section>
    </div>
  );
}
