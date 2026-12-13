import json
import re
import subprocess
import tempfile
from dataclasses import dataclass
from pathlib import Path

from app.dsp.ffmpeg_tools import FFmpegNotFoundError, resolve_binary
from app.schemas.dsp import AudioMetadata, DspOutputFormat

SUPPORTED_AUDIO_EXTENSIONS = frozenset(
    {".mp3", ".wav", ".flac", ".ogg", ".m4a", ".aac", ".opus"}
)

_IMAGE_CODECS = {
    "mjpeg": (".jpg", "image/jpeg", True),
    "png": (".png", "image/png", True),
    "bmp": (".png", "image/png", False),
    "webp": (".png", "image/png", False),
}

_INVALID_FILENAME_CHARS = re.compile(r'[<>:"/\\|?*\x00-\x1f]+')


@dataclass(frozen=True, slots=True)
class ExtractedCoverArt:
    """Capa embutida extraída em memória do arquivo de áudio original."""

    data: bytes
    extension: str
    mime_type: str


def _clean_tag_value(raw: object) -> str | None:
    if not isinstance(raw, str):
        return None
    stripped = raw.strip()
    return stripped or None


def _pick_tag(tags: dict[str, str], *keys: str) -> str | None:
    for key in keys:
        value = _clean_tag_value(tags.get(key))
        if value is not None:
            return value
    return None


def _find_cover_stream(streams: list[dict[str, object]]) -> dict[str, object] | None:
    for stream in streams:
        if stream.get("codec_type") != "video":
            continue
        disposition = stream.get("disposition")
        is_attached = (
            isinstance(disposition, dict) and disposition.get("attached_pic") == 1
        )
        codec_name = str(stream.get("codec_name") or "").lower()
        if is_attached or codec_name in _IMAGE_CODECS:
            return stream
    return None


def extract_metadata_and_cover(
    source_path: Path,
    ffmpeg_bin: str | None = None,
    ffprobe_bin: str | None = None,
) -> tuple[AudioMetadata, ExtractedCoverArt | None]:
    """Extrai tags ID3/Vorbis e capa embutida usando ffprobe e ffmpeg."""
    if not source_path.is_file():
        raise FileNotFoundError(f'Arquivo de áudio não encontrado: "{source_path.name}".')

    try:
        ffprobe_exe = resolve_binary("ffprobe", ffprobe_bin)
    except FFmpegNotFoundError:
        return AudioMetadata(title=source_path.stem), None

    probe_proc = subprocess.run(
        [
            ffprobe_exe,
            "-v",
            "error",
            "-print_format",
            "json",
            "-show_format",
            "-show_streams",
            str(source_path),
        ],
        capture_output=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )
    if probe_proc.returncode != 0:
        return AudioMetadata(title=source_path.stem), None

    payload = json.loads(probe_proc.stdout or "{}")
    streams: list[dict[str, object]] = payload.get("streams", [])
    fmt: dict[str, object] = payload.get("format", {})

    merged_tags: dict[str, str] = {}
    audio_stream = next((s for s in streams if s.get("codec_type") == "audio"), None)
    for source_tags in (
        audio_stream.get("tags") if isinstance(audio_stream, dict) else None,
        fmt.get("tags") if isinstance(fmt, dict) else None,
    ):
        if isinstance(source_tags, dict):
            for k, v in source_tags.items():
                if isinstance(k, str) and isinstance(v, str):
                    merged_tags[k.lower()] = v

    cover_art: ExtractedCoverArt | None = None
    cover_stream = _find_cover_stream(streams)
    if cover_stream is not None:
        cover_idx = cover_stream.get("index")
        codec_name = str(cover_stream.get("codec_name") or "").lower()
        ext, mime_type, can_copy = _IMAGE_CODECS.get(
            codec_name,
            (".png", "image/png", False),
        )
        try:
            ffmpeg_exe = resolve_binary("ffmpeg", ffmpeg_bin)
            with tempfile.TemporaryDirectory(prefix="slowcore-cover-") as tmp_dir:
                out_cover = Path(tmp_dir) / f"cover{ext}"
                codec_args = ["-c:v", "copy"] if can_copy else ["-c:v", "png"]
                extract_proc = subprocess.run(
                    [
                        ffmpeg_exe,
                        "-y",
                        "-i",
                        str(source_path),
                        "-map",
                        f"0:{cover_idx}",
                        "-frames:v",
                        "1",
                        *codec_args,
                        str(out_cover),
                    ],
                    capture_output=True,
                    encoding="utf-8",
                    errors="replace",
                    check=False,
                )
                if extract_proc.returncode == 0 and out_cover.is_file():
                    raw_bytes = out_cover.read_bytes()
                    if raw_bytes:
                        cover_art = ExtractedCoverArt(
                            data=raw_bytes,
                            extension=ext,
                            mime_type=mime_type,
                        )
        except FFmpegNotFoundError:
            cover_art = None

    metadata = AudioMetadata(
        title=_pick_tag(merged_tags, "title"),
        artist=_pick_tag(merged_tags, "artist"),
        album=_pick_tag(merged_tags, "album"),
        albumArtist=_pick_tag(merged_tags, "album_artist", "albumartist"),
        date=_pick_tag(merged_tags, "date", "year", "tyer"),
        genre=_pick_tag(merged_tags, "genre"),
        trackNumber=_pick_tag(merged_tags, "track", "tracknumber"),
        comment=_pick_tag(merged_tags, "comment"),
        hasCoverArt=cover_art is not None,
        coverMimeType=cover_art.mime_type if cover_art is not None else None,
    )
    return metadata, cover_art


def sanitize_filename_stem(raw_stem: str) -> str:
    """Remove caracteres inválidos no Windows mantendo o nome legível."""
    cleaned = _INVALID_FILENAME_CHARS.sub("-", raw_stem).strip(" .")
    return cleaned or "faixa-processada"


def build_safe_output_filename(
    source_path: Path,
    preset_id: str,
    output_format: DspOutputFormat,
    suffix_index: int | None = None,
) -> str:
    """Monta nome de saída seguro e sem colisões para exportação em lote."""
    safe_stem = sanitize_filename_stem(source_path.stem)
    safe_preset = sanitize_filename_stem(preset_id)
    suffix = f"-{suffix_index}" if suffix_index is not None and suffix_index >= 2 else ""
    return f"{safe_stem}__{safe_preset}{suffix}.{output_format}"


def scan_audio_folder(source_dir: Path, recursive: bool = False) -> list[Path]:
    """Lista arquivos de áudio compatíveis em uma pasta local, em ordem alfabética."""
    if not source_dir.is_dir():
        raise FileNotFoundError(f'Pasta de origem não encontrada: "{source_dir}".')

    iterator = source_dir.rglob("*") if recursive else source_dir.iterdir()
    files = [
        path
        for path in iterator
        if path.is_file() and path.suffix.lower() in SUPPORTED_AUDIO_EXTENSIONS
    ]
    return sorted(files, key=lambda item: str(item).lower())
