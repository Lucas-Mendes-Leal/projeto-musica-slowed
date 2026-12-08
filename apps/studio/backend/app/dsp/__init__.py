"""Motor DSP profissional do SlowCore Studio (librosa, FFmpeg/Rubberband e pedalboard)."""

from app.dsp.analyzer import analyze_audio, measure_integrated_lufs
from app.dsp.auto_bpm import clamp_audio_settings, compute_auto_settings
from app.dsp.effects import process_audio_array
from app.dsp.ffmpeg_tools import (
    FFmpegExecutionError,
    FFmpegNotFoundError,
    decode_audio_stereo,
    encode_audio_file,
    has_rubberband_filter,
    is_binary_available,
    probe_audio_file,
    resolve_binary,
)
from app.dsp.pipeline import process_audio_file

__all__ = [
    "FFmpegExecutionError",
    "FFmpegNotFoundError",
    "analyze_audio",
    "clamp_audio_settings",
    "compute_auto_settings",
    "decode_audio_stereo",
    "encode_audio_file",
    "has_rubberband_filter",
    "is_binary_available",
    "measure_integrated_lufs",
    "probe_audio_file",
    "process_audio_array",
    "process_audio_file",
    "resolve_binary",
]
