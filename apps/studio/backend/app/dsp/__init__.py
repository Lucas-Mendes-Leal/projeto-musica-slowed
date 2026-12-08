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
from app.dsp.metadata import (
    SUPPORTED_AUDIO_EXTENSIONS,
    ExtractedCoverArt,
    build_safe_output_filename,
    extract_metadata_and_cover,
    scan_audio_folder,
)
from app.dsp.pipeline import JobCancelledError, process_audio_file
from app.dsp.video_exporter import (
    SUPPORTED_VISUAL_EXTENSIONS,
    export_youtube_video,
    generate_youtube_copy,
    probe_video_file,
)

__all__ = [
    "ExtractedCoverArt",
    "FFmpegExecutionError",
    "FFmpegNotFoundError",
    "JobCancelledError",
    "SUPPORTED_AUDIO_EXTENSIONS",
    "SUPPORTED_VISUAL_EXTENSIONS",
    "analyze_audio",
    "build_safe_output_filename",
    "clamp_audio_settings",
    "compute_auto_settings",
    "decode_audio_stereo",
    "encode_audio_file",
    "export_youtube_video",
    "extract_metadata_and_cover",
    "generate_youtube_copy",
    "has_rubberband_filter",
    "is_binary_available",
    "measure_integrated_lufs",
    "probe_audio_file",
    "probe_video_file",
    "process_audio_array",
    "process_audio_file",
    "resolve_binary",
    "scan_audio_folder",
]
