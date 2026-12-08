import shutil
from pathlib import Path
from typing import Annotated
from uuid import uuid4

from fastapi import APIRouter, Depends, File, HTTPException, Request, UploadFile, status
from fastapi.responses import FileResponse
from sqlalchemy.orm import Session

from app.db import get_db
from app.dsp.ffmpeg_tools import FFmpegExecutionError, FFmpegNotFoundError
from app.dsp.metadata import sanitize_filename_stem
from app.dsp.video_exporter import (
    SUPPORTED_VISUAL_EXTENSIONS,
    export_youtube_video,
    generate_youtube_copy,
)
from app.models import ProcessingJob, Track, utcnow
from app.schemas.audio_presets import AudioSettings, load_official_presets
from app.schemas.video import (
    VideoCopyRequest,
    VideoCopyResponse,
    VideoExportRequest,
    VideoExportResponse,
    VisualUploadResponse,
)

router = APIRouter(prefix="/api/video", tags=["video"])
DbSession = Annotated[Session, Depends(get_db)]

_VISUAL_MEDIA_TYPES = {
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".webp": "image/webp",
    ".gif": "image/gif",
}


def _safe_child_path(base_dir: Path, filename: str) -> Path:
    if Path(filename).name != filename or not filename.strip():
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Nome de arquivo inválido.",
        )
    resolved_base = base_dir.resolve()
    candidate = (resolved_base / filename).resolve()
    if candidate.parent != resolved_base or not candidate.is_file():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Arquivo solicitado não foi encontrado.",
        )
    return candidate


def _resolve_audio_source_for_video(
    payload: VideoExportRequest,
    db: DbSession,
) -> tuple[Path, Track | None, AudioSettings | None]:
    if payload.job_id:
        job = db.get(ProcessingJob, payload.job_id)
        if job is None or not job.output_path:
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Job de áudio informado não possui arquivo processado.",
            )
        track = db.get(Track, job.track_id)
        settings = AudioSettings.model_validate_json(job.settings_json)
        return Path(job.output_path), track, settings

    if payload.track_id:
        track = db.get(Track, payload.track_id)
        if track is None:
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Faixa informada não encontrada na biblioteca local.",
            )
        return Path(track.source_path), track, None

    if payload.audio_path:
        return Path(payload.audio_path), None, None

    raise HTTPException(
        status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
        detail="Informe um job concluído, uma faixa da biblioteca ou um caminho de áudio.",
    )


@router.post("/metadata-copy", response_model=VideoCopyResponse)
def build_youtube_metadata_copy(
    payload: VideoCopyRequest,
    request: Request,
) -> VideoCopyResponse:
    """Gera título otimizado e texto de créditos sugerido para a descrição do YouTube."""
    schema_dir: Path = request.app.state.presets_schema_dir
    return generate_youtube_copy(
        title=payload.title,
        artist=payload.artist,
        preset_id=payload.preset_id,
        speed=payload.speed,
        include_hashtags=payload.include_hashtags,
        extra_note=payload.extra_note,
        schema_dir=schema_dir,
    )


@router.post(
    "/upload-visual",
    response_model=VisualUploadResponse,
    status_code=status.HTTP_201_CREATED,
)
def upload_video_visual(
    request: Request,
    file: Annotated[UploadFile, File(...)],
) -> VisualUploadResponse:
    """Salva uma imagem de capa ou GIF em loop para usar na exportação MP4."""
    original_name = Path(file.filename or "capa.png").name
    ext = Path(original_name).suffix.lower()
    if ext not in SUPPORTED_VISUAL_EXTENSIONS:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=(
                f'Formato visual "{ext or "desconhecido"}" não suportado. '
                "Use PNG, JPG, WEBP ou GIF."
            ),
        )

    visuals_dir = Path(request.app.state.uploads_dir) / "visuals"
    visuals_dir.mkdir(parents=True, exist_ok=True)
    safe_stem = sanitize_filename_stem(Path(original_name).stem)
    stored_filename = f"{uuid4().hex[:12]}_{safe_stem}{ext}"
    stored_path = visuals_dir / stored_filename

    try:
        with stored_path.open("wb") as dst:
            shutil.copyfileobj(file.file, dst)
    finally:
        file.file.close()

    return VisualUploadResponse(
        filename=stored_filename,
        visualPath=str(stored_path),
        isGif=(ext == ".gif"),
        previewUrl=f"/api/video/visuals/{stored_filename}",
    )


@router.get("/visuals/{filename}")
def get_uploaded_visual(filename: str, request: Request) -> FileResponse:
    """Serve uma imagem ou GIF enviado ao Estúdio para prévia no navegador."""
    visuals_dir = Path(request.app.state.uploads_dir) / "visuals"
    target = _safe_child_path(visuals_dir, filename)
    media_type = _VISUAL_MEDIA_TYPES.get(target.suffix.lower(), "application/octet-stream")
    return FileResponse(path=target, media_type=media_type)


@router.post("/export", response_model=VideoExportResponse)
def export_video_mp4(
    payload: VideoExportRequest,
    request: Request,
    db: DbSession,
) -> VideoExportResponse:
    """Gera vídeo MP4 1080p (H.264 + AAC 320 kbps) com capa/GIF, título e onda animada."""
    audio_path, track, job_settings = _resolve_audio_source_for_video(payload, db)
    if not audio_path.is_file():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Arquivo de áudio de origem para o vídeo não foi encontrado no disco.",
        )

    visual_path: Path | None = None
    if payload.visual_path:
        visual_path = Path(payload.visual_path)
        if not visual_path.is_file():
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Imagem ou GIF selecionado não foi encontrado no disco.",
            )

    outputs_dir = Path(request.app.state.outputs_dir)
    outputs_dir.mkdir(parents=True, exist_ok=True)
    effective_preset = job_settings.preset_id if job_settings else payload.preset_id
    effective_speed = job_settings.speed if job_settings else payload.speed

    if payload.output_path:
        target_output = Path(payload.output_path)
    else:
        raw_base = payload.title or (track.title if track else audio_path.stem)
        base_stem = sanitize_filename_stem(raw_base)
        preset_slug = sanitize_filename_stem(effective_preset)
        filename = f"{base_stem}__{preset_slug}_1080p_{uuid4().hex[:6]}.mp4"
        target_output = outputs_dir / filename

    schema_dir: Path = request.app.state.presets_schema_dir
    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    ffprobe_bin: str | None = request.app.state.ffprobe_path

    if job_settings is not None:
        settings_for_record = job_settings
    elif effective_preset == "custom":
        presets = {p.id: p.settings for p in load_official_presets(schema_dir)}
        settings_for_record = presets["normal"].model_copy(
            update={"preset_id": "custom", "enabled": True}
        )
    else:
        presets = {p.id: p.settings for p in load_official_presets(schema_dir)}
        settings_for_record = presets[effective_preset]

    video_job_id: str | None = None
    if track is not None:
        now = utcnow()
        video_job = ProcessingJob(
            track_id=track.id,
            status="running",
            mode="manual",
            preset_id=effective_preset,
            settings_json=settings_for_record.model_dump_json(by_alias=True),
            output_format="mp4",
            output_path=str(target_output),
            progress=25,
            created_at=now,
            updated_at=now,
        )
        db.add(video_job)
        db.commit()
        db.refresh(video_job)
        video_job_id = video_job.id

    if target_output.parent.resolve() == outputs_dir.resolve():
        preview_url = f"/api/video/exports/{target_output.name}"
        download_url = f"/api/video/exports/{target_output.name}?download=1"
    elif video_job_id is not None:
        preview_url = f"/api/jobs/{video_job_id}/audio"
        download_url = f"/api/jobs/{video_job_id}/audio?download=1"
    else:
        preview_url = ""
        download_url = ""

    try:
        response = export_youtube_video(
            audio_path=audio_path,
            output_path=target_output,
            visual_path=visual_path,
            title=payload.title or (track.title if track else None),
            artist=(
                payload.artist
                if payload.artist is not None
                else (track.artist if track else None)
            ),
            preset_id=effective_preset,
            speed=effective_speed,
            wave_style=payload.wave_style,
            wave_color=payload.wave_color,
            blur_sigma=payload.blur_sigma,
            show_waveform=payload.show_waveform,
            fps=payload.fps,
            normalize_audio=payload.normalize_audio,
            preview_url=preview_url,
            download_url=download_url,
            video_job_id=video_job_id,
            schema_dir=schema_dir,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
        if video_job_id is not None:
            saved_job = db.get(ProcessingJob, video_job_id)
            if saved_job is not None:
                saved_job.status = "completed"
                saved_job.progress = 100
                saved_job.updated_at = utcnow()
                db.commit()
        return response
    except FFmpegNotFoundError as exc:
        if video_job_id is not None:
            saved_job = db.get(ProcessingJob, video_job_id)
            if saved_job is not None:
                saved_job.status = "failed"
                saved_job.error_message = str(exc)[:1800]
                saved_job.updated_at = utcnow()
                db.commit()
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc
    except (FFmpegExecutionError, ValueError, FileNotFoundError, RuntimeError) as exc:
        if video_job_id is not None:
            saved_job = db.get(ProcessingJob, video_job_id)
            if saved_job is not None:
                saved_job.status = "failed"
                saved_job.error_message = str(exc)[:1800]
                saved_job.updated_at = utcnow()
                db.commit()
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Não foi possível gerar o vídeo MP4: {exc}",
        ) from exc


@router.get("/exports/{filename}")
def get_exported_video(
    filename: str,
    request: Request,
    download: bool = False,
) -> FileResponse:
    """Serve o vídeo MP4 exportado para prévia no player ou download direto."""
    outputs_dir = Path(request.app.state.outputs_dir)
    target = _safe_child_path(outputs_dir, filename)
    return FileResponse(
        path=target,
        media_type="video/mp4",
        filename=target.name if download else None,
        content_disposition_type="attachment" if download else "inline",
    )
