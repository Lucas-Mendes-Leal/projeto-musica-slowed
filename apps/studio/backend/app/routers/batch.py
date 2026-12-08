from pathlib import Path
from typing import Annotated
from uuid import uuid4

from fastapi import APIRouter, Depends, HTTPException, Request, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_db
from app.dsp.ffmpeg_tools import FFmpegExecutionError, FFmpegNotFoundError, probe_audio_file
from app.dsp.metadata import (
    build_safe_output_filename,
    extract_metadata_and_cover,
    scan_audio_folder,
)
from app.models import ProcessingJob, Track, utcnow
from app.routers.jobs import job_to_schema
from app.schemas.batch import (
    BatchCreateRequest,
    BatchCreateResponse,
    BatchScanRequest,
    BatchScanResponse,
    BatchStatusResponse,
    ScannedAudioFile,
)
from app.schemas.dsp import AudioMetadata

router = APIRouter(prefix="/api/batch", tags=["batch"])
DbSession = Annotated[Session, Depends(get_db)]


def _summarize_batch(batch_id: str, jobs: list[ProcessingJob]) -> BatchStatusResponse:
    counts = {
        "pending": 0,
        "running": 0,
        "completed": 0,
        "failed": 0,
        "cancelled": 0,
    }
    progress_sum = 0
    for job in jobs:
        counts[job.status] = counts.get(job.status, 0) + 1
        if job.status in ("completed", "failed", "cancelled"):
            progress_sum += 100
        else:
            progress_sum += job.progress

    total = len(jobs)
    overall_progress = round(progress_sum / total) if total > 0 else 0
    is_done = counts["pending"] == 0 and counts["running"] == 0
    return BatchStatusResponse(
        batchId=batch_id,
        total=total,
        pending=counts["pending"],
        running=counts["running"],
        completed=counts["completed"],
        failed=counts["failed"],
        cancelled=counts["cancelled"],
        overallProgress=overall_progress,
        isDone=is_done,
        jobs=[job_to_schema(job) for job in jobs],
    )


def _safe_inspect_file(
    file_path: Path,
    *,
    ffmpeg_bin: str | None,
    ffprobe_bin: str | None,
) -> tuple[dict[str, object], AudioMetadata]:
    info: dict[str, object] = {}
    try:
        info = probe_audio_file(file_path, ffprobe_bin=ffprobe_bin)
    except (FFmpegNotFoundError, FFmpegExecutionError, OSError, ValueError):
        info = {}

    try:
        metadata, _ = extract_metadata_and_cover(
            file_path,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
    except (FFmpegNotFoundError, FFmpegExecutionError, OSError, ValueError):
        metadata = AudioMetadata(title=file_path.stem)

    return info, metadata


@router.post("/scan", response_model=BatchScanResponse)
def scan_folder_tracks(payload: BatchScanRequest, request: Request) -> BatchScanResponse:
    """Escaneia uma pasta local e retorna as faixas compatíveis com metadados."""
    source_dir = Path(payload.source_dir)
    if not source_dir.is_dir():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Pasta de origem não encontrada.",
        )

    files = scan_audio_folder(source_dir, recursive=payload.recursive)
    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    ffprobe_bin: str | None = request.app.state.ffprobe_path

    scanned: list[ScannedAudioFile] = []
    for file_path in files:
        info, metadata = _safe_inspect_file(
            file_path,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
        duration = info.get("duration_seconds")
        sample_rate = info.get("sample_rate")
        channels = info.get("channels")
        scanned.append(
            ScannedAudioFile(
                filename=file_path.name,
                sourcePath=str(file_path),
                extension=file_path.suffix.lower(),
                durationSeconds=float(duration) if isinstance(duration, (int, float)) else None,
                sampleRate=int(sample_rate) if isinstance(sample_rate, int) else None,
                channels=int(channels) if isinstance(channels, int) else None,
                metadata=metadata,
            )
        )

    return BatchScanResponse(
        sourceDir=str(source_dir),
        recursive=payload.recursive,
        totalFiles=len(scanned),
        files=scanned,
    )


@router.post(
    "/jobs",
    response_model=BatchCreateResponse,
    status_code=status.HTTP_202_ACCEPTED,
)
def create_batch_jobs(
    payload: BatchCreateRequest,
    request: Request,
    db: DbSession,
) -> BatchCreateResponse:
    """Cria e opcionalmente inicia um lote assíncrono a partir de uma pasta local."""
    source_dir = Path(payload.source_dir)
    if not source_dir.is_dir():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Pasta de origem não encontrada.",
        )

    files = scan_audio_folder(source_dir, recursive=payload.recursive)
    if not files:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Nenhum arquivo de áudio compatível foi encontrado na pasta informada.",
        )

    output_dir = Path(payload.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    ffprobe_bin: str | None = request.app.state.ffprobe_path
    batch_id = str(uuid4())
    used_names: set[str] = set()
    created_jobs: list[ProcessingJob] = []

    for file_path in files:
        info, metadata = _safe_inspect_file(
            file_path,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
        duration = info.get("duration_seconds")
        sample_rate = info.get("sample_rate")
        channels = info.get("channels")

        track = Track(
            title=metadata.title or file_path.stem,
            artist=metadata.artist,
            album=metadata.album,
            has_cover_art=metadata.has_cover_art,
            original_filename=file_path.name,
            source_path=str(file_path),
            duration_seconds=float(duration) if isinstance(duration, (int, float)) else None,
            sample_rate=int(sample_rate) if isinstance(sample_rate, int) else None,
            channels=int(channels) if isinstance(channels, int) else None,
        )
        db.add(track)
        db.flush()

        suffix_index = 1
        candidate_name = build_safe_output_filename(
            file_path,
            payload.settings.preset_id,
            payload.output_format,
        )
        while candidate_name.lower() in used_names:
            suffix_index += 1
            candidate_name = build_safe_output_filename(
                file_path,
                payload.settings.preset_id,
                payload.output_format,
                suffix_index=suffix_index,
            )
        used_names.add(candidate_name.lower())

        job = ProcessingJob(
            track_id=track.id,
            batch_id=batch_id,
            status="pending",
            mode=payload.mode,
            preset_id=payload.settings.preset_id,
            settings_json=payload.settings.model_dump_json(by_alias=True),
            output_format=payload.output_format,
            output_path=str(output_dir / candidate_name),
            progress=0,
        )
        db.add(job)
        created_jobs.append(job)

    db.commit()
    for job in created_jobs:
        db.refresh(job)

    if payload.start_immediately:
        worker = request.app.state.job_worker
        for job in created_jobs:
            worker.enqueue(
                job.id,
                preserve_metadata=payload.preserve_metadata,
                target_lufs=payload.target_lufs,
            )

    summary = _summarize_batch(batch_id, created_jobs)
    return BatchCreateResponse(
        sourceDir=str(source_dir),
        outputDir=str(output_dir),
        **summary.model_dump(by_alias=True),
    )


@router.get("/{batch_id}", response_model=BatchStatusResponse)
def get_batch_status(batch_id: str, db: DbSession) -> BatchStatusResponse:
    """Retorna o andamento agregado e os jobs individuais de um lote."""
    jobs = db.scalars(
        select(ProcessingJob)
        .where(ProcessingJob.batch_id == batch_id)
        .order_by(ProcessingJob.created_at.asc())
    ).all()
    if not jobs:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Lote não encontrado.",
        )
    return _summarize_batch(batch_id, list(jobs))


@router.post("/{batch_id}/cancel", response_model=BatchStatusResponse)
def cancel_batch(batch_id: str, request: Request, db: DbSession) -> BatchStatusResponse:
    """Cancela todos os jobs ainda aguardando ou em andamento dentro de um lote."""
    jobs = db.scalars(
        select(ProcessingJob)
        .where(ProcessingJob.batch_id == batch_id)
        .order_by(ProcessingJob.created_at.asc())
    ).all()
    if not jobs:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Lote não encontrado.",
        )

    worker = request.app.state.job_worker
    now = utcnow()
    for job in jobs:
        if job.status in ("pending", "running"):
            worker.request_cancel(job.id)
            job.status = "cancelled"
            job.updated_at = now

    db.commit()
    for job in jobs:
        db.refresh(job)
    return _summarize_batch(batch_id, list(jobs))
