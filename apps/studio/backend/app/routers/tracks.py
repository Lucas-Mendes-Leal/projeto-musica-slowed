import shutil
from pathlib import Path
from typing import Annotated
from uuid import uuid4

import numpy as np
from fastapi import (
    APIRouter,
    Depends,
    File,
    HTTPException,
    Query,
    Request,
    Response,
    UploadFile,
    status,
)
from fastapi.responses import FileResponse
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_db
from app.dsp.analyzer import analyze_audio
from app.dsp.ffmpeg_tools import (
    FFmpegExecutionError,
    FFmpegNotFoundError,
    decode_audio_stereo,
    probe_audio_file,
)
from app.dsp.metadata import (
    SUPPORTED_AUDIO_EXTENSIONS,
    extract_metadata_and_cover,
    sanitize_filename_stem,
)
from app.models import Track
from app.schemas.audio_presets import ensure_utc_datetime
from app.schemas.studio import TrackCreate, TrackRead, TrackWaveformResponse

router = APIRouter(prefix="/api/tracks", tags=["tracks"])
DbSession = Annotated[Session, Depends(get_db)]

_AUDIO_MEDIA_TYPES = {
    ".mp3": "audio/mpeg",
    ".wav": "audio/wav",
    ".flac": "audio/flac",
    ".ogg": "audio/ogg",
    ".m4a": "audio/mp4",
    ".aac": "audio/aac",
    ".opus": "audio/opus",
    ".mp4": "video/mp4",
}


def infer_audio_media_type(file_path: Path) -> str:
    """Retorna o MIME type de áudio correspondente à extensão do arquivo."""
    return _AUDIO_MEDIA_TYPES.get(file_path.suffix.lower(), "application/octet-stream")


def _track_to_schema(track: Track) -> TrackRead:
    return TrackRead(
        id=track.id,
        title=track.title,
        artist=track.artist,
        album=track.album,
        hasCoverArt=track.has_cover_art,
        originalFilename=track.original_filename,
        sourcePath=track.source_path,
        durationSeconds=track.duration_seconds,
        sampleRate=track.sample_rate,
        channels=track.channels,
        detectedBpm=track.detected_bpm,
        createdAt=ensure_utc_datetime(track.created_at),
        updatedAt=ensure_utc_datetime(track.updated_at),
    )


@router.get("", response_model=list[TrackRead])
def list_tracks(db: DbSession) -> list[TrackRead]:
    """Lista as faixas locais catalogadas na biblioteca do estúdio."""
    tracks = db.scalars(select(Track).order_by(Track.created_at.desc())).all()
    return [_track_to_schema(track) for track in tracks]


@router.post("", response_model=TrackRead, status_code=status.HTTP_201_CREATED)
def create_track(payload: TrackCreate, db: DbSession) -> TrackRead:
    """Cadastra uma faixa de áudio local no banco SQLite."""
    track = Track(
        title=payload.title,
        artist=payload.artist,
        album=payload.album,
        has_cover_art=payload.has_cover_art,
        original_filename=payload.original_filename,
        source_path=payload.source_path,
        duration_seconds=payload.duration_seconds,
        sample_rate=payload.sample_rate,
        channels=payload.channels,
        detected_bpm=payload.detected_bpm,
    )
    db.add(track)
    db.commit()
    db.refresh(track)
    return _track_to_schema(track)


@router.post("/upload", response_model=TrackRead, status_code=status.HTTP_201_CREATED)
def upload_track_file(
    request: Request,
    db: DbSession,
    file: Annotated[UploadFile, File(...)],
) -> TrackRead:
    """Recebe uma música enviada pelo navegador, analisa BPM/metadados e registra no banco."""
    original_name = Path(file.filename or "faixa.wav").name
    ext = Path(original_name).suffix.lower()
    if ext not in SUPPORTED_AUDIO_EXTENSIONS:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f'Formato "{ext or "desconhecido"}" não suportado pelo Estúdio.',
        )

    uploads_dir: Path = request.app.state.uploads_dir
    uploads_dir.mkdir(parents=True, exist_ok=True)
    safe_stem = sanitize_filename_stem(Path(original_name).stem)
    stored_path = uploads_dir / f"{uuid4().hex[:12]}_{safe_stem}{ext}"

    try:
        with stored_path.open("wb") as dst:
            shutil.copyfileobj(file.file, dst)
    finally:
        file.file.close()

    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    ffprobe_bin: str | None = request.app.state.ffprobe_path

    try:
        audio, sample_rate = decode_audio_stereo(stored_path, ffmpeg_bin=ffmpeg_bin)
        analysis = analyze_audio(audio, sample_rate)
    except (FFmpegNotFoundError, FFmpegExecutionError, ValueError, RuntimeError, OSError) as exc:
        stored_path.unlink(missing_ok=True)
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Não foi possível decodificar a faixa enviada: {exc}",
        ) from exc

    info: dict[str, object] = {}
    try:
        info = probe_audio_file(stored_path, ffprobe_bin=ffprobe_bin)
    except (FFmpegNotFoundError, FFmpegExecutionError, OSError, ValueError):
        info = {}

    try:
        metadata, _ = extract_metadata_and_cover(
            stored_path,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
    except (FFmpegNotFoundError, FFmpegExecutionError, OSError, ValueError):
        metadata = None

    raw_channels = info.get("channels")
    track = Track(
        title=(metadata.title if metadata and metadata.title else Path(original_name).stem),
        artist=metadata.artist if metadata else None,
        album=metadata.album if metadata else None,
        has_cover_art=metadata.has_cover_art if metadata else False,
        original_filename=original_name,
        source_path=str(stored_path),
        duration_seconds=analysis.duration_seconds,
        sample_rate=analysis.sample_rate,
        channels=int(raw_channels) if isinstance(raw_channels, int) else analysis.channels,
        detected_bpm=analysis.detected_bpm,
    )
    db.add(track)
    db.commit()
    db.refresh(track)
    return _track_to_schema(track)


@router.get("/{track_id}", response_model=TrackRead)
def get_track(track_id: str, db: DbSession) -> TrackRead:
    """Obtém os metadados salvos de uma faixa local."""
    track = db.get(Track, track_id)
    if track is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Faixa não encontrada na biblioteca local.",
        )
    return _track_to_schema(track)


@router.get("/{track_id}/waveform", response_model=TrackWaveformResponse)
def get_track_waveform(
    track_id: str,
    request: Request,
    db: DbSession,
    bars: Annotated[int, Query(ge=24, le=400)] = 120,
) -> TrackWaveformResponse:
    """Gera barras normalizadas [0, 1] da forma de onda da faixa para o player visual."""
    track = db.get(Track, track_id)
    if track is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Faixa não encontrada na biblioteca local.",
        )

    source_path = Path(track.source_path)
    if not source_path.is_file():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Arquivo de áudio original não foi encontrado no disco.",
        )

    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    audio, sample_rate = decode_audio_stereo(source_path, ffmpeg_bin=ffmpeg_bin)
    peak_envelope = np.max(np.abs(audio), axis=0)
    chunks = np.array_split(peak_envelope, bars)
    raw_bars = [float(np.max(chunk)) if chunk.size > 0 else 0.0 for chunk in chunks]
    max_peak = max(raw_bars, default=0.0)
    normalized = (
        [round(value / max_peak, 3) for value in raw_bars]
        if max_peak > 0.0
        else [0.0 for _ in raw_bars]
    )

    return TrackWaveformResponse(
        trackId=track.id,
        durationSeconds=round(audio.shape[1] / sample_rate, 3),
        sampleRate=sample_rate,
        channels=audio.shape[0],
        bars=normalized,
    )


@router.get("/{track_id}/audio")
def stream_track_audio(
    track_id: str,
    db: DbSession,
    download: bool = False,
) -> FileResponse:
    """Serve o arquivo de áudio original da faixa para reprodução A/B ou download."""
    track = db.get(Track, track_id)
    if track is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Faixa não encontrada na biblioteca local.",
        )

    source_path = Path(track.source_path)
    if not source_path.is_file():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Arquivo de áudio original não foi encontrado no disco.",
        )

    return FileResponse(
        path=source_path,
        media_type=infer_audio_media_type(source_path),
        filename=track.original_filename if download else None,
        content_disposition_type="attachment" if download else "inline",
    )


@router.delete("/{track_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_track(track_id: str, db: DbSession) -> Response:
    """Remove uma faixa da biblioteca local (e seus jobs em cascata)."""
    track = db.get(Track, track_id)
    if track is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Faixa não encontrada na biblioteca local.",
        )
    db.delete(track)
    db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
