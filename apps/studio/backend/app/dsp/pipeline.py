from collections.abc import Callable
from pathlib import Path

from app.dsp.analyzer import analyze_audio
from app.dsp.auto_bpm import (
    adapt_auto_recommendation_to_analysis,
    clamp_audio_settings,
    compute_auto_settings,
)
from app.dsp.combinations import apply_ambience_after_auto
from app.dsp.effects import process_audio_array
from app.dsp.ffmpeg_tools import decode_audio_stereo, encode_audio_file
from app.dsp.metadata import extract_metadata_and_cover
from app.schemas.audio_presets import AudioSettings
from app.schemas.dsp import (
    AutoBpmRecommendationSchema,
    DspOutputFormat,
    RenderResponse,
)
from app.schemas.studio import JobMode


class JobCancelledError(RuntimeError):
    """Sinaliza que um job foi cancelado cooperativamente durante a execução."""


def _ensure_not_cancelled(cancel_check: Callable[[], bool] | None) -> None:
    if cancel_check is not None and cancel_check():
        raise JobCancelledError("Processamento cancelado pelo usuário.")


def _report_progress(progress_callback: Callable[[int], None] | None, value: int) -> None:
    if progress_callback is not None:
        progress_callback(value)


def process_audio_file(
    source_path: Path,
    output_path: Path,
    settings: AudioSettings,
    *,
    output_format: DspOutputFormat = "wav",
    mode: JobMode = "manual",
    preserve_metadata: bool = True,
    target_lufs: float = -14.0,
    schema_dir: Path | None = None,
    ffmpeg_bin: str | None = None,
    ffprobe_bin: str | None = None,
    progress_callback: Callable[[int], None] | None = None,
    cancel_check: Callable[[], bool] | None = None,
) -> RenderResponse:
    """Executa decodificação, análise, metadados, cadeia DSP e exportação final."""
    _ensure_not_cancelled(cancel_check)
    audio, sample_rate = decode_audio_stereo(source_path, ffmpeg_bin=ffmpeg_bin)
    _report_progress(progress_callback, 10)

    _ensure_not_cancelled(cancel_check)
    analysis = analyze_audio(audio, sample_rate)
    _report_progress(progress_callback, 25)

    auto_recommendation: AutoBpmRecommendationSchema | None = None
    effective_settings = clamp_audio_settings(settings)
    deess_db = 0.0
    if mode == "auto":
        raw_recommendation = compute_auto_settings(
            effective_settings.preset_id,
            analysis.detected_bpm,
            schema_dir=schema_dir,
        )
        auto_recommendation, deess_db = adapt_auto_recommendation_to_analysis(
            raw_recommendation,
            analysis,
        )
        # Fase 6: a velocidade vem do BPM e o ambiente escolhido continua junto
        mixed = apply_ambience_after_auto(
            auto_recommendation.settings, effective_settings, schema_dir
        )
        if mixed is not auto_recommendation.settings:
            auto_recommendation = auto_recommendation.model_copy(update={"settings": mixed})
        effective_settings = mixed

    _ensure_not_cancelled(cancel_check)
    metadata = None
    cover_art = None
    if preserve_metadata:
        metadata, cover_art = extract_metadata_and_cover(
            source_path,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
    _report_progress(progress_callback, 45)

    _ensure_not_cancelled(cancel_check)
    limiter_ceiling_db = -1.5 if output_format == "mp3" else -1.0
    processed = process_audio_array(
        audio,
        sample_rate=sample_rate,
        settings=effective_settings,
        target_lufs=target_lufs,
        ffmpeg_bin=ffmpeg_bin,
        deess_db=deess_db,
        limiter_ceiling_db=limiter_ceiling_db,
    )
    _report_progress(progress_callback, 75)

    _ensure_not_cancelled(cancel_check)
    exported_path = encode_audio_file(
        processed.audio,
        sample_rate=processed.sample_rate,
        output_path=output_path,
        output_format=output_format,
        ffmpeg_bin=ffmpeg_bin,
        metadata=metadata,
        cover_art=cover_art,
    )
    _report_progress(progress_callback, 100)

    output_duration = round(processed.audio.shape[1] / processed.sample_rate, 3)

    return RenderResponse(
        outputPath=str(exported_path),
        outputFormat=output_format,
        sampleRate=processed.sample_rate,
        channels=processed.audio.shape[0],
        inputDurationSeconds=analysis.duration_seconds,
        outputDurationSeconds=output_duration,
        tailSeconds=processed.tail_seconds,
        timePitchEngine=processed.time_pitch_engine,
        outputLufs=processed.output_lufs,
        outputPeak=processed.output_peak,
        clipped=processed.output_peak > 1.0,
        analysis=analysis,
        effectiveSettings=effective_settings,
        autoRecommendation=auto_recommendation,
        metadata=metadata,
        coverArtPreserved=(cover_art is not None and output_format in ("mp3", "flac")),
    )
