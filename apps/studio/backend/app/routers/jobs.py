from pathlib import Path
from typing import Annotated, cast

from fastapi import APIRouter, Depends, HTTPException, Query, Request, status
from fastapi.responses import FileResponse
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_db
from app.models import ProcessingJob, Track, utcnow
from app.routers.tracks import infer_audio_media_type
from app.schemas.audio_presets import AudioSettings, PresetId, ensure_utc_datetime
from app.schemas.studio import JobCreate, JobMode, JobRead, JobStatus, JobUpdate, OutputFormat

router = APIRouter(prefix="/api/jobs", tags=["jobs"])
DbSession = Annotated[Session, Depends(get_db)]


def job_to_schema(job: ProcessingJob) -> JobRead:
    """Converte um modelo ProcessingJob para o schema camelCase da API."""
    settings = AudioSettings.model_validate_json(job.settings_json)
    return JobRead(
        id=job.id,
        trackId=job.track_id,
        batchId=job.batch_id,
        status=cast(JobStatus, job.status),
        mode=cast(JobMode, job.mode),
        presetId=cast(PresetId, job.preset_id),
        settings=settings,
        outputFormat=cast(OutputFormat, job.output_format),
        outputPath=job.output_path,
        progress=job.progress,
        errorMessage=job.error_message,
        createdAt=ensure_utc_datetime(job.created_at),
        updatedAt=ensure_utc_datetime(job.updated_at),
    )


@router.get("", response_model=list[JobRead])
def list_jobs(
    db: DbSession,
    status_filter: Annotated[JobStatus | None, Query(alias="status")] = None,
    track_id: Annotated[str | None, Query(alias="track_id")] = None,
    batch_id: Annotated[str | None, Query(alias="batch_id")] = None,
) -> list[JobRead]:
    """Lista os jobs de processamento, com filtros opcionais por status, faixa ou lote."""
    stmt = select(ProcessingJob).order_by(ProcessingJob.created_at.desc())
    if status_filter is not None:
        stmt = stmt.where(ProcessingJob.status == status_filter)
    if track_id is not None:
        stmt = stmt.where(ProcessingJob.track_id == track_id)
    if batch_id is not None:
        stmt = stmt.where(ProcessingJob.batch_id == batch_id)
    jobs = db.scalars(stmt).all()
    return [job_to_schema(job) for job in jobs]


@router.post("", response_model=JobRead, status_code=status.HTTP_201_CREATED)
def create_job(payload: JobCreate, db: DbSession) -> JobRead:
    """Enfileira um novo job de processamento para uma faixa local existente."""
    track = db.get(Track, payload.track_id)
    if track is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Faixa informada não existe na biblioteca local.",
        )

    preset_id = payload.preset_id or payload.settings.preset_id
    job = ProcessingJob(
        track_id=payload.track_id,
        batch_id=payload.batch_id,
        status="pending",
        mode=payload.mode,
        preset_id=preset_id,
        settings_json=payload.settings.model_dump_json(by_alias=True),
        output_format=payload.output_format,
        progress=0,
    )
    db.add(job)
    db.commit()
    db.refresh(job)
    return job_to_schema(job)


@router.get("/{job_id}", response_model=JobRead)
def get_job(job_id: str, db: DbSession) -> JobRead:
    """Consulta detalhes e progresso de um job específico."""
    job = db.get(ProcessingJob, job_id)
    if job is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Job não encontrado.",
        )
    return job_to_schema(job)


@router.patch("/{job_id}", response_model=JobRead)
def update_job(job_id: str, payload: JobUpdate, db: DbSession) -> JobRead:
    """Atualiza status, progresso, caminho de saída ou erro de um job."""
    job = db.get(ProcessingJob, job_id)
    if job is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Job não encontrado.",
        )

    updates = payload.model_dump(exclude_unset=True)
    for field_name, value in updates.items():
        setattr(job, field_name, value)
    if updates:
        job.updated_at = utcnow()

    db.commit()
    db.refresh(job)
    return job_to_schema(job)


@router.post("/{job_id}/run", response_model=JobRead, status_code=status.HTTP_202_ACCEPTED)
def run_job(job_id: str, request: Request, db: DbSession) -> JobRead:
    """Envia um job pendente para execução assíncrona pelo worker local."""
    job = db.get(ProcessingJob, job_id)
    if job is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Job não encontrado.",
        )
    if job.status != "pending":
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=f'Apenas jobs "pending" podem ser iniciados (atual: "{job.status}").',
        )

    request.app.state.job_worker.enqueue(
        job.id,
        preserve_metadata=True,
        target_lufs=request.app.state.default_target_lufs,
    )
    return job_to_schema(job)


@router.post("/{job_id}/cancel", response_model=JobRead)
def cancel_job(job_id: str, request: Request, db: DbSession) -> JobRead:
    """Cancela um job que ainda esteja aguardando ou em andamento."""
    job = db.get(ProcessingJob, job_id)
    if job is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Job não encontrado.",
        )

    if job.status not in ("pending", "running"):
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=f'Job no estado "{job.status}" não pode ser cancelado.',
        )

    request.app.state.job_worker.request_cancel(job_id)
    job.status = "cancelled"
    job.updated_at = utcnow()
    db.commit()
    db.refresh(job)
    return job_to_schema(job)


@router.get("/{job_id}/audio")
def stream_job_output_audio(
    job_id: str,
    db: DbSession,
    download: bool = False,
) -> FileResponse:
    """Serve o arquivo de áudio processado por um job concluído para preview A/B ou download."""
    job = db.get(ProcessingJob, job_id)
    if job is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Job não encontrado.",
        )
    if not job.output_path:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Este job ainda não possui arquivo processado disponível.",
        )

    output_path = Path(job.output_path)
    if not output_path.is_file():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Arquivo processado não foi encontrado no disco.",
        )

    return FileResponse(
        path=output_path,
        media_type=infer_audio_media_type(output_path),
        filename=output_path.name if download else None,
        content_disposition_type="attachment" if download else "inline",
    )
