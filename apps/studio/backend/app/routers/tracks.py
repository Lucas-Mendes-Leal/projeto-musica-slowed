from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Response, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_db
from app.models import Track
from app.schemas.audio_presets import ensure_utc_datetime
from app.schemas.studio import TrackCreate, TrackRead

router = APIRouter(prefix="/api/tracks", tags=["tracks"])
DbSession = Annotated[Session, Depends(get_db)]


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
