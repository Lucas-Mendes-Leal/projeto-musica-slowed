import json
import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from typing import Literal

import soundfile as sf

from app.dsp.effects import normalize_loudness_and_limit
from app.dsp.ffmpeg_tools import (
    FFmpegExecutionError,
    _summarize_ffmpeg_stderr,
    decode_audio_stereo,
    probe_audio_file,
    resolve_binary,
)
from app.dsp.metadata import extract_metadata_and_cover
from app.schemas.audio_presets import PresetFamily, PresetId, load_official_presets
from app.schemas.video import CoverSourceKind, VideoCopyResponse, VideoExportResponse, WaveStyle

SUPPORTED_VISUAL_EXTENSIONS = frozenset({".png", ".jpg", ".jpeg", ".webp", ".gif"})

_FAMILY_HASHTAGS: dict[PresetFamily, list[str]] = {
    "slowed": ["#slowed", "#slowedandreverb", "#slowcore"],
    "nightcore": ["#nightcore", "#spedup", "#slowcore"],
    "atmospheric": ["#lofi", "#audioremix", "#slowcore"],
    "neutral": ["#audio", "#music", "#slowcore"],
}


def _resolve_preset_meta(
    preset_id: PresetId,
    schema_dir: Path | None = None,
) -> tuple[str, PresetFamily]:
    if preset_id == "custom":
        return "Personalizado", "slowed"
    presets = {item.id: item for item in load_official_presets(schema_dir)}
    found = presets.get(preset_id)
    if found is None:
        return "Slowed + Reverb", "slowed"
    return found.label, found.family


def generate_youtube_copy(
    *,
    title: str,
    artist: str | None,
    preset_id: PresetId,
    speed: float | None = None,
    include_hashtags: bool = True,
    extra_note: str | None = None,
    schema_dir: Path | None = None,
) -> VideoCopyResponse:
    """Gera título e descrição com créditos sugeridos para publicação no YouTube."""
    preset_label, family = _resolve_preset_meta(preset_id, schema_dir=schema_dir)
    base_name = f"{artist} - {title}" if artist else title
    if preset_label.lower() in base_name.lower():
        raw_title = base_name
    else:
        raw_title = f"{base_name} ({preset_label})"
    suggested_title = raw_title[:97].rstrip() + "..." if len(raw_title) > 100 else raw_title

    speed_info = f" ({speed:.2f}x)" if speed is not None else ""
    hashtags = _FAMILY_HASHTAGS.get(family, ["#slowcore"])

    lines: list[str] = [
        f"{suggested_title}",
        "",
        f"Versão preparada com preset {preset_label}{speed_info}.",
        "",
        "Créditos da obra original:",
        f"- Artista original: {artist or '[Informe aqui o artista original]'}",
        f"- Música original: {title}",
        "- Direitos autorais: todos os direitos pertencem aos autores, intérpretes e "
        "detentores originais. Caso necessário, ajuste ou inclua os links oficiais do artista.",
    ]
    if extra_note:
        lines.extend(["", extra_note])
    lines.extend(["", "Áudio e vídeo renderizados localmente no PC com SlowCore Studio."])
    if include_hashtags:
        lines.extend(["", " ".join(hashtags)])

    tags = [preset_label, preset_id, "slowcore studio"]
    if artist:
        tags.append(artist)
    tags.extend(tag.lstrip("#") for tag in hashtags if tag.lstrip("#") not in tags)

    return VideoCopyResponse(
        suggestedTitle=suggested_title,
        suggestedDescription="\n".join(lines),
        suggestedTags=tags,
    )


def _resolve_system_font(*, bold: bool) -> Path | None:
    candidates: list[Path] = []
    win_dir = Path(os.environ.get("WINDIR", "C:/Windows")) / "Fonts"
    if bold:
        candidates.extend(
            [
                win_dir / "segoeuib.ttf",
                win_dir / "arialbd.ttf",
                Path("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"),
            ]
        )
    else:
        candidates.extend(
            [
                win_dir / "segoeui.ttf",
                win_dir / "arial.ttf",
                Path("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"),
            ]
        )
    return next((path for path in candidates if path.is_file()), None)


def _parse_fps(rate_text: object) -> int:
    if not isinstance(rate_text, str) or not rate_text:
        return 30
    if "/" in rate_text:
        num_str, den_str = rate_text.split("/", 1)
        try:
            den = float(den_str)
            return round(float(num_str) / den) if den > 0 else 30
        except ValueError:
            return 30
    try:
        return round(float(rate_text))
    except ValueError:
        return 30


def probe_video_file(
    video_path: Path,
    ffprobe_bin: str | None = None,
) -> dict[str, object]:
    """Lê metadados reais de resolução, codecs, FPS e bitrate de um arquivo MP4."""
    if not video_path.is_file():
        raise FileNotFoundError(f'Vídeo não encontrado: "{video_path.name}".')

    exe = resolve_binary("ffprobe", ffprobe_bin)
    proc = subprocess.run(
        [
            exe,
            "-v",
            "error",
            "-print_format",
            "json",
            "-show_format",
            "-show_streams",
            str(video_path),
        ],
        capture_output=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )
    if proc.returncode != 0:
        raise FFmpegExecutionError(
            f"Falha ao inspecionar vídeo MP4 com ffprobe: {(proc.stderr or '').strip()}"
        )

    payload = json.loads(proc.stdout or "{}")
    streams: list[dict[str, object]] = payload.get("streams", [])
    fmt: dict[str, object] = payload.get("format", {})

    v_stream = next((s for s in streams if s.get("codec_type") == "video"), {})
    a_stream = next((s for s in streams if s.get("codec_type") == "audio"), {})

    raw_bitrate = a_stream.get("bit_rate")
    bitrate_kbps = round(int(str(raw_bitrate)) / 1000) if raw_bitrate else None
    raw_duration = fmt.get("duration") or v_stream.get("duration") or a_stream.get("duration")

    return {
        "width": int(str(v_stream.get("width") or 0)),
        "height": int(str(v_stream.get("height") or 0)),
        "fps": _parse_fps(v_stream.get("r_frame_rate")),
        "video_codec": str(v_stream.get("codec_name") or ""),
        "pixel_format": str(v_stream.get("pix_fmt") or ""),
        "audio_codec": str(a_stream.get("codec_name") or ""),
        "audio_bitrate_kbps": bitrate_kbps,
        "duration_seconds": round(float(str(raw_duration)), 3) if raw_duration else 0.0,
    }


def _shorten_overlay_text(text: str, limit: int = 64) -> str:
    clean = " ".join(text.split())
    return clean[: limit - 3].rstrip() + "..." if len(clean) > limit else clean


def export_youtube_video(
    *,
    audio_path: Path,
    output_path: Path,
    visual_path: Path | None = None,
    title: str | None = None,
    artist: str | None = None,
    preset_id: PresetId = "slowed-reverb",
    speed: float | None = None,
    wave_style: WaveStyle = "cline",
    wave_color: str = "#8B5CF6",
    blur_sigma: float = 28.0,
    show_waveform: bool = True,
    fps: Literal[24, 30, 60] = 30,
    normalize_audio: bool = True,
    preview_url: str = "",
    download_url: str = "",
    video_job_id: str | None = None,
    schema_dir: Path | None = None,
    ffmpeg_bin: str | None = None,
    ffprobe_bin: str | None = None,
) -> VideoExportResponse:
    """Renderiza vídeo MP4 1080p (H.264 + AAC 320 kbps) com fundo, capa, título e onda sonora."""
    if not audio_path.is_file():
        raise FileNotFoundError(f'Arquivo de áudio não encontrado: "{audio_path.name}".')

    audio_info = probe_audio_file(audio_path, ffprobe_bin=ffprobe_bin)
    raw_duration = audio_info.get("duration_seconds")
    duration_seconds = float(raw_duration) if isinstance(raw_duration, (int, float)) else 0.0
    if duration_seconds <= 0.0:
        raise ValueError("Não foi possível determinar a duração do áudio para gerar o vídeo.")

    metadata, embedded_cover = extract_metadata_and_cover(
        audio_path,
        ffmpeg_bin=ffmpeg_bin,
        ffprobe_bin=ffprobe_bin,
    )
    effective_title = (title or metadata.title or audio_path.stem).strip()
    effective_artist = artist if artist is not None else metadata.artist
    preset_label, _ = _resolve_preset_meta(preset_id, schema_dir=schema_dir)

    youtube_copy = generate_youtube_copy(
        title=effective_title,
        artist=effective_artist,
        preset_id=preset_id,
        speed=speed,
        schema_dir=schema_dir,
    )

    output_path.parent.mkdir(parents=True, exist_ok=True)
    ffmpeg_exe = resolve_binary("ffmpeg", ffmpeg_bin)

    with tempfile.TemporaryDirectory(prefix="slowcore-video-") as tmp_dir_str:
        tmp_dir = Path(tmp_dir_str)
        effective_audio_path = audio_path
        if normalize_audio:
            raw_audio, audio_sr = decode_audio_stereo(audio_path, ffmpeg_bin=ffmpeg_bin)
            safe_audio, _, _ = normalize_loudness_and_limit(
                raw_audio,
                sample_rate=audio_sr,
                target_lufs=-14.0,
                ceiling_db=-1.5,
            )
            safe_audio_wav = tmp_dir / "safe_audio.wav"
            sf.write(
                str(safe_audio_wav),
                safe_audio.T,
                audio_sr,
                subtype="PCM_24",
                format="WAV",
            )
            effective_audio_path = safe_audio_wav

        visual_source_kind: CoverSourceKind = "fallback"
        visual_input_args: list[str]
        has_visual = False

        if visual_path is not None:
            if not visual_path.is_file():
                raise FileNotFoundError(f'Imagem ou GIF não encontrado: "{visual_path.name}".')
            ext = visual_path.suffix.lower()
            if ext not in SUPPORTED_VISUAL_EXTENSIONS:
                raise ValueError(f'Formato visual "{ext}" não suportado.')
            visual_source_kind = "uploaded"
            has_visual = True
            if ext == ".gif":
                visual_input_args = ["-ignore_loop", "0", "-i", str(visual_path)]
            else:
                visual_input_args = ["-loop", "1", "-framerate", str(fps), "-i", str(visual_path)]
        elif embedded_cover is not None:
            cover_tmp = tmp_dir / f"embedded_cover{embedded_cover.extension}"
            cover_tmp.write_bytes(embedded_cover.data)
            visual_source_kind = "embedded"
            has_visual = True
            visual_input_args = ["-loop", "1", "-framerate", str(fps), "-i", str(cover_tmp)]
        else:
            visual_input_args = [
                "-f",
                "lavfi",
                "-i",
                f"color=c=0x0E1016:s=1920x1080:r={fps}",
            ]

        title_file = tmp_dir / "title.txt"
        title_file.write_text(_shorten_overlay_text(effective_title, 58), encoding="utf-8")

        subtitle_text = (
            f"{effective_artist} · {preset_label}" if effective_artist else preset_label
        )
        subtitle_file = tmp_dir / "subtitle.txt"
        subtitle_file.write_text(_shorten_overlay_text(subtitle_text, 72), encoding="utf-8")

        bold_font = _resolve_system_font(bold=True)
        reg_font = _resolve_system_font(bold=False)
        bold_font_opt = ""
        reg_font_opt = ""
        if bold_font is not None:
            shutil.copy2(bold_font, tmp_dir / "font_bold.ttf")
            bold_font_opt = "fontfile=font_bold.ttf:"
        if reg_font is not None:
            shutil.copy2(reg_font, tmp_dir / "font_reg.ttf")
            reg_font_opt = "fontfile=font_reg.ttf:"

        filters: list[str] = []
        if has_visual:
            blur_part = f"gblur=sigma={blur_sigma:.1f}," if blur_sigma > 0.0 else ""
            filters.append(
                f"[0:v]scale=1920:1080:force_original_aspect_ratio=increase,"
                f"crop=1920:1080,{blur_part}eq=brightness=-0.16:saturation=1.12,"
                "format=rgba[bg]"
            )
            filters.append(
                "[0:v]scale=480:480:force_original_aspect_ratio=decrease,"
                "pad=iw+16:ih+16:8:8:color=0x161A24E6,format=rgba[fg]"
            )
            filters.append("[bg][fg]overlay=(W-w)/2:135[base]")
        else:
            filters.append("[0:v]format=rgba[base]")

        current_label = "[base]"
        if show_waveform:
            hex_clean = wave_color.lstrip("#").upper()
            filters.append(
                f"[1:a]aformat=channel_layouts=mono,"
                f"showwaves=s=1360x170:mode={wave_style}:rate={fps}:"
                f"colors=0x{hex_clean}:scale=sqrt[wave]"
            )
            filters.append(f"{current_label}[wave]overlay=(W-w)/2:815:shortest=1[withwave]")
            current_label = "[withwave]"

        filters.append(
            f"{current_label}drawtext={bold_font_opt}textfile=title.txt:expansion=none:"
            "fontcolor=0xF8FAFC:fontsize=50:x=(w-text_w)/2:y=660:"
            "shadowcolor=0x000000B0:shadowx=2:shadowy=2[withtitle]"
        )
        filters.append(
            f"[withtitle]drawtext={reg_font_opt}textfile=subtitle.txt:expansion=none:"
            "fontcolor=0xCBD5E1:fontsize=30:x=(w-text_w)/2:y=726:"
            "shadowcolor=0x00000090:shadowx=1:shadowy=1,"
            "format=yuv420p[vout]"
        )

        cmd = [
            ffmpeg_exe,
            "-hide_banner",
            "-loglevel",
            "error",
            "-y",
            *visual_input_args,
            "-i",
            str(effective_audio_path),
            "-filter_complex",
            ";".join(filters),
            "-map",
            "[vout]",
            "-map",
            "1:a:0",
            "-c:v",
            "libx264",
            "-preset",
            "medium",
            "-crf",
            "20",
            "-pix_fmt",
            "yuv420p",
            "-r",
            str(fps),
            "-c:a",
            "aac",
            "-b:a",
            "320k",
            "-ar",
            "44100",
            "-movflags",
            "+faststart",
            "-t",
            f"{duration_seconds:.3f}",
            str(output_path),
        ]

        proc = subprocess.run(
            cmd,
            cwd=tmp_dir,
            capture_output=True,
            encoding="utf-8",
            errors="replace",
            check=False,
        )
        if proc.returncode != 0:
            summary = _summarize_ffmpeg_stderr(proc.stderr or "")
            raise FFmpegExecutionError(
                f"Falha ao renderizar vídeo MP4 1080p (código {proc.returncode}): {summary}"
            )

    if not output_path.is_file() or output_path.stat().st_size == 0:
        raise FFmpegExecutionError("O arquivo MP4 gerado está vazio ou ausente.")

    video_info = probe_video_file(output_path, ffprobe_bin=ffprobe_bin)
    raw_width = video_info.get("width")
    raw_height = video_info.get("height")
    raw_fps = video_info.get("fps")
    raw_vcodec = str(video_info.get("video_codec") or "h264")
    raw_pix = str(video_info.get("pixel_format") or "yuv420p")
    raw_acodec = str(video_info.get("audio_codec") or "aac")
    raw_kbps = video_info.get("audio_bitrate_kbps")
    raw_dur = video_info.get("duration_seconds")

    return VideoExportResponse(
        outputPath=str(output_path),
        outputFilename=output_path.name,
        downloadUrl=download_url,
        previewUrl=preview_url,
        videoJobId=video_job_id,
        width=int(raw_width) if isinstance(raw_width, int) else 1920,
        height=int(raw_height) if isinstance(raw_height, int) else 1080,
        fps=int(raw_fps) if isinstance(raw_fps, int) else fps,
        videoCodec=raw_vcodec,
        pixelFormat=raw_pix,
        audioCodec=raw_acodec,
        audioBitrateKbps=int(raw_kbps) if isinstance(raw_kbps, int) else None,
        durationSeconds=float(raw_dur) if isinstance(raw_dur, (int, float)) else duration_seconds,
        fileSizeBytes=output_path.stat().st_size,
        usedCoverSource=visual_source_kind,
        youtubeCopy=youtube_copy,
    )
