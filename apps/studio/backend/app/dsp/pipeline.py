from pathlib import Path

from app.dsp.analyzer import analyze_audio
from app.dsp.auto_bpm import clamp_audio_settings, compute_auto_settings
from app.dsp.effects import process_audio_array
from app.dsp.ffmpeg_tools import decode_audio_stereo, encode_audio_file
from app.schemas.audio_presets import AudioSettings
from app.schemas.dsp import AutoBpmRecommendationSchema, DspOutputFormat, RenderResponse
from app.schemas.studio import JobMode


def process_audio_file(
    source_path: Path,
    output_path: Path,
    settings: AudioSettings,
    *,
    output_format: DspOutputFormat = "wav",
    mode: JobMode = "manual",
    target_lufs: float = -14.0,
    schema_dir: Path | None = None,
    ffmpeg_bin: str | None = None,
) -> RenderResponse:
    """Executa análise + calibração opcional por BPM + render DSP + exportação."""
    audio, sample_rate = decode_audio_stereo(source_path, ffmpeg_bin=ffmpeg_bin)
    analysis = analyze_audio(audio, sample_rate)

    auto_recommendation: AutoBpmRecommendationSchema | None = None
    effective_settings = clamp_audio_settings(settings)
    if mode == "auto":
        auto_recommendation = compute_auto_settings(
            effective_settings.preset_id,
            analysis.detected_bpm,
            schema_dir=schema_dir,
        )
        effective_settings = auto_recommendation.settings

    processed = process_audio_array(
        audio,
        sample_rate=sample_rate,
        settings=effective_settings,
        target_lufs=target_lufs,
        ffmpeg_bin=ffmpeg_bin,
    )

    exported_path = encode_audio_file(
        processed.audio,
        sample_rate=processed.sample_rate,
        output_path=output_path,
        output_format=output_format,
        ffmpeg_bin=ffmpeg_bin,
    )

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
    )
