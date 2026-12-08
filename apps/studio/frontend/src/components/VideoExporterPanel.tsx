import { OFFICIAL_PRESETS, type AudioSettings, type PresetId } from '@slowcore/audio-presets';
import {
  Check,
  Copy,
  Download,
  Film,
  Image as ImageIcon,
  RefreshCw,
  Sparkles,
  Upload,
  X,
} from 'lucide-react';
import { useEffect, useMemo, useRef, useState } from 'react';
import { studioClient } from '../api/studioClient.js';
import type {
  JobItem,
  TrackItem,
  VideoCopyResponse,
  VideoExportResponse,
  VisualUploadResponse,
  WaveStyle,
} from '../types/studio.js';

interface VideoExporterPanelProps {
  tracks: TrackItem[];
  jobs: JobItem[];
  selectedTrackId: string | null;
  currentSettings: AudioSettings;
  onRefreshJobs: () => Promise<void>;
}

const WAVE_STYLES: Array<{ id: WaveStyle; label: string }> = [
  { id: 'cline', label: 'Ondas centralizadas (espelhadas)' },
  { id: 'line', label: 'Linha contínua' },
  { id: 'p2p', label: 'Picos ligados' },
  { id: 'point', label: 'Pontos' },
];

const QUICK_WAVE_COLORS = ['#8B5CF6', '#06B6D4', '#EC4899', '#F59E0B', '#10B981', '#F8FAFC'];
const PREVIEW_BAR_HEIGHTS = [
  18, 32, 48, 28, 65, 84, 52, 92, 44, 70, 88, 60, 38, 76, 95, 58, 42, 79, 64, 35, 56, 72, 46, 26,
];

export function VideoExporterPanel({
  tracks,
  jobs,
  selectedTrackId,
  currentSettings,
  onRefreshJobs,
}: VideoExporterPanelProps) {
  const visualInputRef = useRef<HTMLInputElement | null>(null);

  const audioSources = useMemo(() => {
    const completedAudioJobs = jobs
      .filter((job) => job.status === 'completed' && job.outputFormat !== 'mp4')
      .map((job) => {
        const track = tracks.find((t) => t.id === job.trackId);
        return {
          key: `job:${job.id}`,
          kind: 'job' as const,
          jobId: job.id,
          trackId: job.trackId,
          label: `Versão pronta · ${track?.title || 'Faixa'} (${job.presetId} · ${job.outputFormat.toUpperCase()})`,
          title: track?.title || 'Música processada',
          artist: track?.artist ?? '',
          presetId: job.presetId,
          speed: job.settings.speed,
        };
      });

    const originalTracks = tracks.map((track) => ({
      key: `track:${track.id}`,
      kind: 'track' as const,
      jobId: null,
      trackId: track.id,
      label: `Original · ${track.title}${track.artist ? ` (${track.artist})` : ''}`,
      title: track.title,
      artist: track.artist ?? '',
      presetId: currentSettings.presetId,
      speed: currentSettings.speed,
    }));

    return [...completedAudioJobs, ...originalTracks];
  }, [jobs, tracks, currentSettings]);

  const [selectedSourceKey, setSelectedSourceKey] = useState<string>('');
  const [videoTitle, setVideoTitle] = useState('Midnight Drive');
  const [videoArtist, setVideoArtist] = useState('');
  const [presetId, setPresetId] = useState<PresetId>(currentSettings.presetId);
  const [waveStyle, setWaveStyle] = useState<WaveStyle>('cline');
  const [waveColor, setWaveColor] = useState('#8B5CF6');
  const [blurSigma, setBlurSigma] = useState(28);
  const [showWaveform, setShowWaveform] = useState(true);
  const [fps, setFps] = useState<24 | 30 | 60>(30);

  const [uploadedVisual, setUploadedVisual] = useState<VisualUploadResponse | null>(null);
  const [uploadingVisual, setUploadingVisual] = useState(false);

  const [exporting, setExporting] = useState(false);
  const [exportedVideo, setExportedVideo] = useState<VideoExportResponse | null>(null);
  const [copySuggestion, setCopySuggestion] = useState<VideoCopyResponse | null>(null);
  const [generatingCopy, setGeneratingCopy] = useState(false);
  const [copiedField, setCopiedField] = useState<'title' | 'desc' | null>(null);
  const [localError, setLocalError] = useState<string | null>(null);

  useEffect(() => {
    if (audioSources.length === 0) {
      setSelectedSourceKey('');
      return;
    }
    const stillValid = audioSources.some((src) => src.key === selectedSourceKey);
    if (stillValid) return;

    const preferredJob = selectedTrackId
      ? audioSources.find((src) => src.kind === 'job' && src.trackId === selectedTrackId)
      : undefined;
    const preferredTrack = selectedTrackId
      ? audioSources.find((src) => src.trackId === selectedTrackId)
      : undefined;
    const chosen = preferredJob || preferredTrack || audioSources[0];
    if (chosen) {
      setSelectedSourceKey(chosen.key);
      setVideoTitle(chosen.title);
      setVideoArtist(chosen.artist);
      setPresetId(chosen.presetId);
    }
  }, [audioSources, selectedSourceKey, selectedTrackId]);

  const selectedSource = audioSources.find((src) => src.key === selectedSourceKey) ?? null;

  function handleSelectSource(nextKey: string) {
    setSelectedSourceKey(nextKey);
    const chosen = audioSources.find((src) => src.key === nextKey);
    if (chosen) {
      setVideoTitle(chosen.title);
      setVideoArtist(chosen.artist);
      setPresetId(chosen.presetId);
    }
  }

  async function handleVisualFileChange(file: File | undefined) {
    if (!file) return;
    setUploadingVisual(true);
    setLocalError(null);
    try {
      const result = await studioClient.uploadVideoVisual(file);
      setUploadedVisual(result);
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Erro ao enviar imagem ou GIF.');
    } finally {
      setUploadingVisual(false);
    }
  }

  async function handleRefreshCopy() {
    setGeneratingCopy(true);
    setLocalError(null);
    try {
      const result = await studioClient.generateVideoCopy({
        title: videoTitle.trim() || 'Minha Música',
        artist: videoArtist.trim() || null,
        presetId,
        speed: selectedSource?.speed ?? currentSettings.speed,
        includeHashtags: true,
      });
      setCopySuggestion(result);
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Falha ao gerar título e créditos.');
    } finally {
      setGeneratingCopy(false);
    }
  }

  async function handleExportVideo() {
    if (!selectedSource) return;
    setExporting(true);
    setLocalError(null);
    try {
      const result = await studioClient.exportYoutubeVideo({
        jobId: selectedSource.kind === 'job' ? selectedSource.jobId : null,
        trackId: selectedSource.kind === 'track' ? selectedSource.trackId : null,
        visualPath: uploadedVisual?.visualPath ?? null,
        title: videoTitle.trim() || selectedSource.title,
        artist: videoArtist.trim() || null,
        presetId,
        speed: selectedSource.speed,
        waveStyle,
        waveColor,
        blurSigma,
        showWaveform,
        fps,
      });
      setExportedVideo(result);
      setCopySuggestion(result.youtubeCopy);
      await onRefreshJobs();
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Falha ao renderizar vídeo MP4.');
    } finally {
      setExporting(false);
    }
  }

  async function copyText(field: 'title' | 'desc', value: string) {
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(value);
      }
      setCopiedField(field);
      window.setTimeout(() => setCopiedField(null), 1800);
    } catch {
      setCopiedField(null);
    }
  }

  const activePresetLabel =
    OFFICIAL_PRESETS.find((item) => item.id === presetId)?.label ?? 'Personalizado';

  return (
    <div className="grid grid-cols-1 gap-6 lg:grid-cols-[minmax(0,1fr),420px]">
      {/* Coluna Esquerda: Configurações do Vídeo MP4 */}
      <div className="space-y-5">
        <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
          <div className="mb-4">
            <h2 className="text-lg font-bold text-white">Exportador de Vídeo MP4 (1080p)</h2>
            <p className="text-xs text-slate-400">
              Gera um vídeo Full HD (<code>H.264 + AAC 320 kbps</code>) pronto para publicar no
              YouTube com capa ou GIF em loop, fundo desfocado e onda sonora reagindo ao som.
            </p>
          </div>

          <div className="space-y-4">
            <div>
              <label htmlFor="video-audio-source" className="mb-1 block text-xs font-medium text-slate-200">
                Áudio base do vídeo
              </label>
              {audioSources.length === 0 ? (
                <p className="rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-xs text-slate-400">
                  Envie uma música na aba Estúdio & Biblioteca ou processe uma pasta na Fila em
                  Lote primeiro.
                </p>
              ) : (
                <select
                  id="video-audio-source"
                  value={selectedSourceKey}
                  onChange={(e) => handleSelectSource(e.target.value)}
                  className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
                >
                  {audioSources.map((src) => (
                    <option key={src.key} value={src.key}>
                      {src.label}
                    </option>
                  ))}
                </select>
              )}
            </div>

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div>
                <label htmlFor="video-title" className="mb-1 block text-xs font-medium text-slate-200">
                  Título exibido no vídeo
                </label>
                <input
                  id="video-title"
                  type="text"
                  maxLength={120}
                  value={videoTitle}
                  onChange={(e) => setVideoTitle(e.target.value)}
                  className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
                />
              </div>

              <div>
                <label htmlFor="video-artist" className="mb-1 block text-xs font-medium text-slate-200">
                  Artista original (créditos)
                </label>
                <input
                  id="video-artist"
                  type="text"
                  maxLength={120}
                  placeholder="Opcional"
                  value={videoArtist}
                  onChange={(e) => setVideoArtist(e.target.value)}
                  className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white placeholder:text-slate-500"
                />
              </div>
            </div>

            {/* Upload de Capa ou GIF */}
            <div className="rounded-xl border border-studio-border bg-studio-bg/80 p-3.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <p className="text-xs font-semibold text-white">Capa ou GIF animado (em loop)</p>
                  <p className="text-[11px] text-slate-400">
                    Opcional: se não escolher imagem, o Estúdio usa a capa embutida do MP3/FLAC ou
                    o tema escuro.
                  </p>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  <input
                    ref={visualInputRef}
                    type="file"
                    accept=".png,.jpg,.jpeg,.webp,.gif"
                    className="sr-only"
                    aria-label="Selecionar imagem de capa ou GIF animado"
                    onChange={(e) => {
                      void handleVisualFileChange(e.target.files?.[0]);
                      e.target.value = '';
                    }}
                  />
                  <button
                    type="button"
                    disabled={uploadingVisual}
                    onClick={() => visualInputRef.current?.click()}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-studio-border bg-studio-card px-3 py-1.5 text-xs font-semibold text-white hover:border-violet-400 disabled:opacity-50"
                  >
                    <Upload className="h-3.5 w-3.5" aria-hidden="true" />
                    <span>{uploadingVisual ? 'Enviando...' : 'Escolher imagem / GIF'}</span>
                  </button>

                  {uploadedVisual && (
                    <button
                      type="button"
                      onClick={() => setUploadedVisual(null)}
                      className="inline-flex items-center gap-1 rounded-lg border border-studio-border px-2.5 py-1.5 text-xs text-slate-300 hover:border-rose-400 hover:text-rose-200"
                    >
                      <X className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>Remover</span>
                    </button>
                  )}
                </div>
              </div>

              {uploadedVisual && (
                <p className="mt-2 inline-flex items-center gap-1.5 text-xs text-emerald-300">
                  <ImageIcon className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>
                    Visual selecionado: <strong>{uploadedVisual.filename}</strong>
                    {uploadedVisual.isGif ? ' (GIF em loop automático)' : ''}
                  </span>
                </p>
              )}
            </div>

            {/* Aparência da Onda e Fundo */}
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
              <div>
                <label htmlFor="video-preset" className="mb-1 block text-xs font-medium text-slate-200">
                  Versão / Preset
                </label>
                <select
                  id="video-preset"
                  value={presetId}
                  onChange={(e) => setPresetId(e.target.value as PresetId)}
                  className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
                >
                  {OFFICIAL_PRESETS.map((preset) => (
                    <option key={preset.id} value={preset.id}>
                      {preset.label}
                    </option>
                  ))}
                  {currentSettings.presetId === 'custom' && (
                    <option value="custom">Personalizado</option>
                  )}
                </select>
              </div>

              <div>
                <label htmlFor="video-wave-style" className="mb-1 block text-xs font-medium text-slate-200">
                  Estilo da onda sonora
                </label>
                <select
                  id="video-wave-style"
                  value={waveStyle}
                  onChange={(e) => setWaveStyle(e.target.value as WaveStyle)}
                  className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
                >
                  {WAVE_STYLES.map((style) => (
                    <option key={style.id} value={style.id}>
                      {style.label}
                    </option>
                  ))}
                </select>
              </div>

              <div>
                <label htmlFor="video-fps" className="mb-1 block text-xs font-medium text-slate-200">
                  Fluidez (FPS)
                </label>
                <select
                  id="video-fps"
                  value={fps}
                  onChange={(e) => setFps(Number(e.target.value) as 24 | 30 | 60)}
                  className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-sm text-white"
                >
                  <option value={24}>24 fps (clima cinema)</option>
                  <option value={30}>30 fps (padrão YouTube)</option>
                  <option value={60}>60 fps (ultra fluido)</option>
                </select>
              </div>
            </div>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <div>
                <div className="mb-1 flex items-center justify-between text-xs">
                  <label htmlFor="video-blur" className="font-medium text-slate-200">
                    Desfoque do fundo
                  </label>
                  <span className="font-mono text-violet-300">{blurSigma} px</span>
                </div>
                <input
                  id="video-blur"
                  type="range"
                  min={0}
                  max={50}
                  step={2}
                  value={blurSigma}
                  onChange={(e) => setBlurSigma(Number(e.target.value))}
                  className="w-full cursor-pointer"
                />
              </div>

              <div>
                <span className="mb-1 block text-xs font-medium text-slate-200">
                  Cor da onda sonora
                </span>
                <div className="flex flex-wrap items-center gap-2">
                  {QUICK_WAVE_COLORS.map((hex) => (
                    <button
                      key={hex}
                      type="button"
                      aria-label={`Cor da onda ${hex}`}
                      onClick={() => setWaveColor(hex)}
                      style={{ backgroundColor: hex }}
                      className={`h-6 w-6 rounded-full border-2 transition ${
                        waveColor.toUpperCase() === hex.toUpperCase()
                          ? 'scale-110 border-white'
                          : 'border-slate-700'
                      }`}
                    />
                  ))}
                  <input
                    aria-label="Escolher cor personalizada da onda"
                    type="color"
                    value={waveColor}
                    onChange={(e) => setWaveColor(e.target.value)}
                    className="h-7 w-9 cursor-pointer rounded border border-studio-border bg-studio-bg p-0.5"
                  />
                </div>
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3 border-t border-studio-border pt-4">
              <label className="inline-flex cursor-pointer items-center gap-2 text-xs text-slate-200">
                <input
                  type="checkbox"
                  checked={showWaveform}
                  onChange={(e) => setShowWaveform(e.target.checked)}
                  className="h-4 w-4 rounded border-slate-600 bg-studio-bg"
                />
                <span>Exibir onda sonora animada reagindo à música</span>
              </label>

              <button
                type="button"
                disabled={!selectedSource || exporting}
                onClick={() => void handleExportVideo()}
                className="inline-flex items-center gap-2 rounded-lg bg-violet-600 px-4 py-2 text-sm font-semibold text-white transition hover:bg-violet-500 disabled:cursor-not-allowed disabled:opacity-40"
              >
                <Film className="h-4 w-4" aria-hidden="true" />
                <span>{exporting ? 'Renderizando MP4 1080p...' : 'Exportar Vídeo MP4 (1080p)'}</span>
              </button>
            </div>
          </div>

          {localError && (
            <p
              role="alert"
              className="mt-4 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200"
            >
              {localError}
            </p>
          )}
        </section>

        {/* Prévia Visual 16:9 e Resultado Exportado */}
        <section className="rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-sm font-semibold text-white">
              {exportedVideo ? 'Vídeo MP4 1080p pronto!' : 'Prévia do enquadramento (16:9)'}
            </h3>
            {exportedVideo && (
              <a
                href={exportedVideo.downloadUrl}
                download={exportedVideo.outputFilename}
                className="inline-flex items-center gap-1.5 rounded-lg border border-emerald-400/50 bg-emerald-500/15 px-3 py-1.5 text-xs font-semibold text-emerald-200 hover:bg-emerald-500/25"
              >
                <Download className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Baixar vídeo MP4 (1080p)</span>
              </a>
            )}
          </div>

          {exportedVideo?.previewUrl ? (
            <div className="space-y-3">
              <video
                controls
                src={exportedVideo.previewUrl}
                className="aspect-video w-full rounded-xl border border-studio-border bg-black"
              />
              <div className="flex flex-wrap gap-2 text-xs text-slate-300">
                <span className="rounded-md bg-studio-bg px-2.5 py-1">
                  {exportedVideo.width}×{exportedVideo.height} · {exportedVideo.fps} fps
                </span>
                <span className="rounded-md bg-studio-bg px-2.5 py-1">
                  {exportedVideo.videoCodec.toUpperCase()} ({exportedVideo.pixelFormat})
                </span>
                <span className="rounded-md bg-studio-bg px-2.5 py-1">
                  {exportedVideo.audioCodec.toUpperCase()}{' '}
                  {exportedVideo.audioBitrateKbps ? `${exportedVideo.audioBitrateKbps} kbps` : '320 kbps'}
                </span>
                <span className="rounded-md bg-studio-bg px-2.5 py-1">
                  {exportedVideo.durationSeconds.toFixed(1)} s
                </span>
              </div>
            </div>
          ) : (
            <div className="relative flex aspect-video w-full flex-col items-center justify-center overflow-hidden rounded-xl border border-studio-border bg-studio-bg p-4 text-center">
              {uploadedVisual && (
                <img
                  src={uploadedVisual.previewUrl}
                  alt=""
                  style={{ filter: `blur(${Math.min(24, blurSigma / 2)}px)` }}
                  className="pointer-events-none absolute inset-0 h-full w-full scale-110 object-cover opacity-35"
                />
              )}

              <div className="relative z-10 flex flex-col items-center gap-3">
                {uploadedVisual ? (
                  <img
                    src={uploadedVisual.previewUrl}
                    alt="Prévia da capa"
                    className="h-24 w-24 rounded-lg border border-white/15 object-cover shadow-xl sm:h-28 sm:w-28"
                  />
                ) : (
                  <div className="flex h-24 w-24 items-center justify-center rounded-lg border border-studio-border bg-studio-card/90 shadow-xl sm:h-28 sm:w-28">
                    <Sparkles className="h-8 w-8 text-violet-400" aria-hidden="true" />
                  </div>
                )}

                <div>
                  <p className="text-sm font-bold text-white sm:text-base">
                    {videoTitle || 'Título da música'}
                  </p>
                  <p className="text-xs text-slate-300">
                    {videoArtist ? `${videoArtist} · ` : ''}
                    {activePresetLabel}
                  </p>
                </div>

                {showWaveform && (
                  <div className="mt-1 flex h-8 items-center gap-1" aria-hidden="true">
                    {PREVIEW_BAR_HEIGHTS.map((height, idx) => (
                      <span
                        key={idx}
                        style={{ height: `${height}%`, backgroundColor: waveColor }}
                        className="w-1.5 rounded-full opacity-90"
                      />
                    ))}
                  </div>
                )}
              </div>
            </div>
          )}
        </section>
      </div>

      {/* Coluna Direita: Gerador de Título e Créditos para YouTube */}
      <aside className="flex flex-col gap-4 rounded-xl border border-studio-border bg-studio-card p-4 sm:p-5">
        <div className="flex items-start justify-between gap-2">
          <div>
            <h3 className="text-base font-bold text-white">Título e Créditos (YouTube)</h3>
            <p className="text-xs text-slate-400">
              Gera título claro e sugestão de créditos para colocar na descrição do vídeo.
            </p>
          </div>
          <button
            type="button"
            disabled={generatingCopy}
            onClick={() => void handleRefreshCopy()}
            className="inline-flex items-center gap-1.5 rounded-lg border border-studio-border bg-studio-bg px-3 py-1.5 text-xs font-semibold text-white hover:border-violet-400 disabled:opacity-40"
          >
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            <span>{generatingCopy ? 'Gerando...' : 'Gerar sugestão'}</span>
          </button>
        </div>

        {!copySuggestion ? (
          <div className="rounded-lg border border-studio-border bg-studio-bg/60 p-4 text-xs leading-relaxed text-slate-400">
            Clique em <strong className="text-slate-200">Gerar sugestão</strong> ou exporte o vídeo
            para montar o título e o bloco de créditos originais pronto para copiar.
          </div>
        ) : (
          <div className="space-y-4">
            <div className="space-y-1.5">
              <div className="flex items-center justify-between text-xs">
                <label htmlFor="yt-suggested-title" className="font-semibold text-slate-200">
                  Título sugerido
                </label>
                <button
                  type="button"
                  onClick={() => void copyText('title', copySuggestion.suggestedTitle)}
                  className="inline-flex items-center gap-1 rounded border border-studio-border bg-studio-bg px-2 py-1 text-[11px] font-medium text-slate-200 hover:border-violet-400"
                >
                  {copiedField === 'title' ? (
                    <Check className="h-3 w-3 text-emerald-400" aria-hidden="true" />
                  ) : (
                    <Copy className="h-3 w-3" aria-hidden="true" />
                  )}
                  <span>{copiedField === 'title' ? 'Copiado!' : 'Copiar título'}</span>
                </button>
              </div>
              <input
                id="yt-suggested-title"
                readOnly
                value={copySuggestion.suggestedTitle}
                className="w-full rounded-lg border border-studio-border bg-studio-bg px-3 py-2 text-xs text-white"
              />
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between text-xs">
                <label htmlFor="yt-suggested-desc" className="font-semibold text-slate-200">
                  Descrição com créditos
                </label>
                <button
                  type="button"
                  onClick={() => void copyText('desc', copySuggestion.suggestedDescription)}
                  className="inline-flex items-center gap-1 rounded border border-studio-border bg-studio-bg px-2 py-1 text-[11px] font-medium text-slate-200 hover:border-violet-400"
                >
                  {copiedField === 'desc' ? (
                    <Check className="h-3 w-3 text-emerald-400" aria-hidden="true" />
                  ) : (
                    <Copy className="h-3 w-3" aria-hidden="true" />
                  )}
                  <span>{copiedField === 'desc' ? 'Copiado!' : 'Copiar descrição'}</span>
                </button>
              </div>
              <textarea
                id="yt-suggested-desc"
                readOnly
                rows={10}
                value={copySuggestion.suggestedDescription}
                className="w-full rounded-lg border border-studio-border bg-studio-bg p-3 text-xs leading-relaxed text-slate-200"
              />
            </div>

            <div>
              <p className="mb-1.5 text-xs font-semibold text-slate-300">Tags sugeridas</p>
              <div className="flex flex-wrap gap-1.5">
                {copySuggestion.suggestedTags.map((tag) => (
                  <span
                    key={tag}
                    className="rounded-full border border-studio-border bg-studio-bg px-2.5 py-0.5 text-[11px] text-slate-300"
                  >
                    {tag}
                  </span>
                ))}
              </div>
            </div>
          </div>
        )}
      </aside>
    </div>
  );
}
