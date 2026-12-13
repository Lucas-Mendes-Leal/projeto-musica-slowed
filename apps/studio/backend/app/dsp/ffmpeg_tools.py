import json
import math
import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from typing import TYPE_CHECKING, Literal

import numpy as np
import pedalboard
import soundfile as sf

from app.schemas.dsp import AudioMetadata, DspOutputFormat, TimePitchEngine

if TYPE_CHECKING:
    from app.dsp.metadata import ExtractedCoverArt

DIRECT_READ_EXTENSIONS = {".wav", ".flac", ".ogg"}
_RUBBERBAND_CACHE: dict[str, bool] = {}


class FFmpegNotFoundError(RuntimeError):
    """Lançada quando o binário FFmpeg/FFprobe não é localizado no sistema."""


class FFmpegExecutionError(RuntimeError):
    """Lançada quando uma chamada ao FFmpeg/FFprobe falha em tempo de execução."""


def resolve_binary(
    name: Literal["ffmpeg", "ffprobe"],
    configured: str | None = None,
) -> str:
    """Resolve o caminho de ffmpeg/ffprobe via config, PATH ou pastas do WinGet."""
    if configured:
        candidate = Path(configured)
        if candidate.is_file():
            return str(candidate)

    which_hit = shutil.which(name)
    if which_hit:
        return which_hit

    local_app_data = os.environ.get("LOCALAPPDATA")
    if local_app_data:
        winget_link = Path(local_app_data) / "Microsoft" / "WinGet" / "Links" / f"{name}.exe"
        if winget_link.is_file():
            return str(winget_link)

        packages_dir = Path(local_app_data) / "Microsoft" / "WinGet" / "Packages"
        if packages_dir.is_dir():
            for exe in sorted(packages_dir.glob(f"Gyan.FFmpeg*/**/bin/{name}.exe")):
                if exe.is_file():
                    return str(exe)

    raise FFmpegNotFoundError(
        f'Executável "{name}" não encontrado no PATH nem no WinGet local.'
    )


def is_binary_available(
    name: Literal["ffmpeg", "ffprobe"],
    configured: str | None = None,
) -> bool:
    """Informa se o binário solicitado está disponível nesta máquina."""
    try:
        resolve_binary(name, configured)
        return True
    except FFmpegNotFoundError:
        return False


def has_rubberband_filter(ffmpeg_bin: str | None = None) -> bool:
    """Verifica se o FFmpeg local foi compilado com o filtro librubberband."""
    try:
        exe = resolve_binary("ffmpeg", ffmpeg_bin)
    except FFmpegNotFoundError:
        return False

    if exe in _RUBBERBAND_CACHE:
        return _RUBBERBAND_CACHE[exe]

    result = subprocess.run(
        [exe, "-hide_banner", "-filters"],
        capture_output=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )
    available = result.returncode == 0 and any(
        " rubberband " in f" {line.strip()} " for line in result.stdout.splitlines()
    )
    _RUBBERBAND_CACHE[exe] = available
    return available


_FFMPEG_BANNER_PREFIXES = (
    "ffmpeg version",
    "ffprobe version",
    "built with",
    "configuration:",
    "libav",
    "libsw",
    "libpostproc",
)


def _summarize_ffmpeg_stderr(stderr: str) -> str:
    """Remove o banner de compilação do FFmpeg e retorna apenas as linhas úteis do erro."""
    lines = [line.strip() for line in stderr.splitlines() if line.strip()]
    useful = [
        line
        for line in lines
        if not line.lower().startswith(_FFMPEG_BANNER_PREFIXES)
    ]
    selected = useful[-3:] if useful else lines[-3:]
    summary = " | ".join(selected)
    if len(summary) > 280:
        return f"...{summary[-277:]}"
    return summary or "sem detalhes"


def _run_subprocess(cmd: list[str], error_context: str) -> subprocess.CompletedProcess[str]:
    result = subprocess.run(
        cmd,
        capture_output=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )
    if result.returncode != 0:
        summary = _summarize_ffmpeg_stderr(result.stderr or "")
        raise FFmpegExecutionError(f"{error_context} (código {result.returncode}): {summary}")
    return result


def _to_stereo_channels_first(samples_first: np.ndarray) -> np.ndarray:
    """Normaliza buffer (samples, channels) para estéreo float32 (2, samples)."""
    if samples_first.ndim == 1:
        ch0 = samples_first.astype(np.float32, copy=False)
        return np.ascontiguousarray(np.vstack([ch0, ch0]), dtype=np.float32)

    channels = samples_first.shape[1]
    if channels == 1:
        ch0 = samples_first[:, 0].astype(np.float32, copy=False)
        return np.ascontiguousarray(np.vstack([ch0, ch0]), dtype=np.float32)
    if channels == 2:
        return np.ascontiguousarray(samples_first.T, dtype=np.float32)

    left = samples_first[:, 0] + 0.5 * samples_first[:, 2]
    right = samples_first[:, 1] + 0.5 * samples_first[:, 2]
    stacked = np.vstack([left, right]).astype(np.float32, copy=False)
    peak = float(np.max(np.abs(stacked))) if stacked.size else 0.0
    if peak > 1.0:
        stacked = stacked / peak
    return np.ascontiguousarray(stacked, dtype=np.float32)


def probe_audio_file(
    source_path: Path,
    ffprobe_bin: str | None = None,
) -> dict[str, object]:
    """Lê metadados técnicos do arquivo de áudio via ffprobe com fallback soundfile."""
    if not source_path.is_file():
        raise FileNotFoundError(f'Arquivo de áudio não encontrado: "{source_path.name}".')

    try:
        exe = resolve_binary("ffprobe", ffprobe_bin)
        result = _run_subprocess(
            [
                exe,
                "-v",
                "error",
                "-print_format",
                "json",
                "-show_format",
                "-show_streams",
                str(source_path),
            ],
            "Falha ao inspecionar áudio com ffprobe",
        )
        payload = json.loads(result.stdout or "{}")
        streams = [
            s for s in payload.get("streams", []) if s.get("codec_type") == "audio"
        ]
        fmt = payload.get("format", {})
        audio_stream = streams[0] if streams else {}
        duration_raw = audio_stream.get("duration") or fmt.get("duration")
        sr_raw = audio_stream.get("sample_rate")
        channels_raw = audio_stream.get("channels")
        return {
            "duration_seconds": round(float(duration_raw), 3) if duration_raw else None,
            "sample_rate": int(sr_raw) if sr_raw else None,
            "channels": int(channels_raw) if channels_raw else None,
            "codec": audio_stream.get("codec_name"),
            "format_name": fmt.get("format_name"),
        }
    except FFmpegNotFoundError:
        info = sf.info(str(source_path))
        return {
            "duration_seconds": round(float(info.duration), 3),
            "sample_rate": int(info.samplerate),
            "channels": int(info.channels),
            "codec": info.subtype,
            "format_name": info.format,
        }


def decode_audio_stereo(
    source_path: Path,
    ffmpeg_bin: str | None = None,
) -> tuple[np.ndarray, int]:
    """Decodifica qualquer arquivo de áudio compatível para estéreo float32 (2, N)."""
    if not source_path.is_file():
        raise FileNotFoundError(f'Arquivo de áudio não encontrado: "{source_path.name}".')

    if source_path.suffix.lower() in DIRECT_READ_EXTENSIONS:
        try:
            data, sample_rate = sf.read(str(source_path), dtype="float32", always_2d=True)
            return _to_stereo_channels_first(data), int(sample_rate)
        except sf.LibsndfileError:
            pass

    exe = resolve_binary("ffmpeg", ffmpeg_bin)
    with tempfile.TemporaryDirectory(prefix="slowcore-dec-") as tmp_dir:
        tmp_wav = Path(tmp_dir) / "decoded.wav"
        _run_subprocess(
            [
                exe,
                "-hide_banner",
                "-loglevel",
                "error",
                "-y",
                "-i",
                str(source_path),
                "-vn",
                "-ac",
                "2",
                "-c:a",
                "pcm_f32le",
                str(tmp_wav),
            ],
            "Falha ao decodificar arquivo de áudio com FFmpeg",
        )
        data, sample_rate = sf.read(str(tmp_wav), dtype="float32", always_2d=True)
        return _to_stereo_channels_first(data), int(sample_rate)


def apply_time_pitch(
    audio: np.ndarray,
    sample_rate: int,
    speed: float,
    preserve_pitch: bool,
    pitch_semitones: float,
    ffmpeg_bin: str | None = None,
) -> tuple[np.ndarray, TimePitchEngine]:
    """Aplica velocidade e ajuste de tom via varispeed FFmpeg ou Rubberband."""
    clean_audio = np.ascontiguousarray(audio, dtype=np.float32)
    no_speed_change = abs(speed - 1.0) < 1e-4
    no_pitch_change = abs(pitch_semitones) < 1e-4

    if no_speed_change and no_pitch_change:
        return clean_audio.copy(), "bypass"

    # Efeito fita puro: muda velocidade e tom proporcionalmente em um único resample
    if not preserve_pitch and no_pitch_change:
        exe = resolve_binary("ffmpeg", ffmpeg_bin)
        with tempfile.TemporaryDirectory(prefix="slowcore-varispeed-") as tmp_dir:
            tmp_in = Path(tmp_dir) / "in.wav"
            tmp_out = Path(tmp_dir) / "out.wav"
            sf.write(str(tmp_in), clean_audio.T, sample_rate, subtype="FLOAT", format="WAV")
            target_rate = max(8000.0, sample_rate * speed)
            filter_chain = f"asetrate={target_rate:.6f},aresample={sample_rate}"
            _run_subprocess(
                [
                    exe,
                    "-hide_banner",
                    "-loglevel",
                    "error",
                    "-y",
                    "-i",
                    str(tmp_in),
                    "-af",
                    filter_chain,
                    "-c:a",
                    "pcm_f32le",
                    str(tmp_out),
                ],
                "Falha ao aplicar varispeed com FFmpeg",
            )
            data, _ = sf.read(str(tmp_out), dtype="float32", always_2d=True)
            return _to_stereo_channels_first(data), "ffmpeg-varispeed"

    semitones_total = (
        pitch_semitones
        if preserve_pitch
        else (12.0 * math.log2(max(0.1, speed)) + pitch_semitones)
    )
    pitch_ratio = 2.0 ** (semitones_total / 12.0)

    if has_rubberband_filter(ffmpeg_bin):
        exe = resolve_binary("ffmpeg", ffmpeg_bin)
        with tempfile.TemporaryDirectory(prefix="slowcore-rb-") as tmp_dir:
            tmp_in = Path(tmp_dir) / "in.wav"
            tmp_out = Path(tmp_dir) / "out.wav"
            sf.write(str(tmp_in), clean_audio.T, sample_rate, subtype="FLOAT", format="WAV")
            rb_filter = (
                f"rubberband=tempo={speed:.6f}:pitch={pitch_ratio:.6f}"
                ":pitchq=quality:transients=crisp:window=standard"
            )
            _run_subprocess(
                [
                    exe,
                    "-hide_banner",
                    "-loglevel",
                    "error",
                    "-y",
                    "-i",
                    str(tmp_in),
                    "-af",
                    rb_filter,
                    "-c:a",
                    "pcm_f32le",
                    str(tmp_out),
                ],
                "Falha ao aplicar Rubberband via FFmpeg",
            )
            data, _ = sf.read(str(tmp_out), dtype="float32", always_2d=True)
            return _to_stereo_channels_first(data), "ffmpeg-rubberband"

    stretched = pedalboard.time_stretch(
        clean_audio,
        float(sample_rate),
        stretch_factor=float(speed),
        pitch_shift_in_semitones=float(semitones_total),
        high_quality=True,
        transient_mode="crisp",
        preserve_formants=True,
    )
    return np.ascontiguousarray(stretched, dtype=np.float32), "pedalboard-rubberband"


def _build_ffmpeg_metadata_args(metadata: AudioMetadata | None) -> list[str]:
    if metadata is None:
        return []
    tag_pairs = (
        ("title", metadata.title),
        ("artist", metadata.artist),
        ("album", metadata.album),
        ("album_artist", metadata.album_artist),
        ("date", metadata.date),
        ("genre", metadata.genre),
        ("track", metadata.track_number),
        ("comment", metadata.comment),
    )
    args: list[str] = []
    for key, value in tag_pairs:
        if value is not None and value.strip():
            args.extend(["-metadata", f"{key}={value.strip()}"])
    return args


def encode_audio_file(
    audio: np.ndarray,
    sample_rate: int,
    output_path: Path,
    output_format: DspOutputFormat,
    ffmpeg_bin: str | None = None,
    metadata: AudioMetadata | None = None,
    cover_art: "ExtractedCoverArt | None" = None,
) -> Path:
    """Exporta áudio estéreo para WAV (16-bit), FLAC ou MP3 320 kbps com tags/capa."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    interleaved = np.ascontiguousarray(audio.T, dtype=np.float32)
    meta_args = _build_ffmpeg_metadata_args(metadata)
    embed_cover = cover_art if output_format in ("mp3", "flac") else None

    if output_format == "wav" and not meta_args:
        sf.write(str(output_path), interleaved, sample_rate, subtype="PCM_16", format="WAV")
        return output_path

    if output_format == "flac" and not meta_args and embed_cover is None:
        sf.write(str(output_path), interleaved, sample_rate, subtype="PCM_16", format="FLAC")
        return output_path

    exe = resolve_binary("ffmpeg", ffmpeg_bin)
    with tempfile.TemporaryDirectory(prefix=f"slowcore-{output_format}-") as tmp_dir:
        tmp_wav = Path(tmp_dir) / "master.wav"
        sf.write(str(tmp_wav), interleaved, sample_rate, subtype="FLOAT", format="WAV")

        cmd: list[str] = [exe, "-hide_banner", "-loglevel", "error", "-y", "-i", str(tmp_wav)]
        if embed_cover is not None:
            cover_file = Path(tmp_dir) / f"cover{embed_cover.extension}"
            cover_file.write_bytes(embed_cover.data)
            cmd.extend(["-i", str(cover_file)])

        if output_format == "wav":
            cmd.extend(["-vn", "-codec:a", "pcm_s16le", *meta_args, str(output_path)])
        elif output_format == "flac":
            if embed_cover is not None:
                cmd.extend(
                    [
                        "-map",
                        "0:a:0",
                        "-map",
                        "1:v:0",
                        "-c:v",
                        "copy",
                        "-disposition:v:0",
                        "attached_pic",
                    ]
                )
            else:
                cmd.append("-vn")
            cmd.extend(["-codec:a", "flac", *meta_args, str(output_path)])
        else:
            if embed_cover is not None:
                cmd.extend(
                    [
                        "-map",
                        "0:a:0",
                        "-map",
                        "1:v:0",
                        "-c:v",
                        "copy",
                        "-disposition:v:0",
                        "attached_pic",
                        "-metadata:s:v",
                        "title=Album cover",
                        "-metadata:s:v",
                        "comment=Cover (front)",
                    ]
                )
            else:
                cmd.append("-vn")
            cmd.extend(
                [
                    "-codec:a",
                    "libmp3lame",
                    "-b:a",
                    "320k",
                    "-id3v2_version",
                    "3",
                    *meta_args,
                    str(output_path),
                ]
            )

        _run_subprocess(cmd, f"Falha ao exportar áudio em {output_format.upper()} com FFmpeg")
    return output_path
