from pathlib import Path
from typing import Annotated
from uuid import uuid4

from fastapi import APIRouter, Depends, HTTPException, Query, Request, status
from fastapi.responses import FileResponse
from sqlalchemy.orm import Session

from app.ai.gpu_runtime import detect_gpu_capabilities
from app.ai.lofi_fit import assess_separation_lofi_fit
from app.ai.stem_mixer import mix_stems_producer
from app.ai.stem_separator import (
    list_separations,
    load_separation_manifest,
    safe_separation_id,
    separate_audio_to_stems,
)
from app.ai.style_catalog import get_style_recipe, list_style_presets
from app.ai.style_transfer import run_style_transfer
from app.db import get_db
from app.dsp.ffmpeg_tools import FFmpegExecutionError, FFmpegNotFoundError
from app.dsp.metadata import sanitize_filename_stem
from app.models import ProcessingJob, Track, utcnow
from app.routers.tracks import infer_audio_media_type
from app.schemas.audio_presets import load_official_presets
from app.schemas.producer import (
    GpuCapabilitiesResponse,
    LofiFitRequest,
    LofiFitResponse,
    ProducerRenderResponse,
    StemMixRequest,
    StemSeparateRequest,
    StemSeparationResponse,
    StylePresetInfo,
    StyleTransferRequest,
    StyleTransferResponse,
)

router = APIRouter(prefix="/api/producer", tags=["producer"])
DbSession = Annotated[Session, Depends(get_db)]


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


def _resolve_source_track_or_path(
    track_id: str | None,
    source_path: str | None,
    db: DbSession,
) -> tuple[Path, Track | None]:
    if track_id:
        track = db.get(Track, track_id)
        if track is None:
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Faixa informada não foi encontrada na biblioteca local.",
            )
        path = Path(track.source_path)
        if not path.is_file():
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Arquivo de áudio da faixa não foi encontrado no disco.",
            )
        return path, track

    if source_path:
        path = Path(source_path)
        if not path.is_file():
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Arquivo de áudio de origem não foi encontrado no disco.",
            )
        return path, None

    raise HTTPException(
        status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
        detail="Informe uma faixa da biblioteca (trackId) ou caminho de áudio (sourcePath).",
    )


def _create_completed_custom_job(
    *,
    db: DbSession,
    track: Track,
    schema_dir: Path,
    speed: float,
    preserve_pitch: bool,
    output_format: str,
    output_path: Path,
) -> str:
    presets = {item.id: item.settings for item in load_official_presets(schema_dir)}
    settings_record = presets["normal"].model_copy(
        update={
            "preset_id": "custom",
            "enabled": True,
            "speed": speed,
            "preserve_pitch": preserve_pitch,
        }
    )
    now = utcnow()
    job = ProcessingJob(
        track_id=track.id,
        status="completed",
        mode="manual",
        preset_id="custom",
        settings_json=settings_record.model_dump_json(by_alias=True),
        output_format=output_format,
        output_path=str(output_path),
        progress=100,
        created_at=now,
        updated_at=now,
    )
    db.add(job)
    db.commit()
    db.refresh(job)
    return job.id


@router.get("/capabilities", response_model=GpuCapabilitiesResponse)
def get_producer_capabilities(
    request: Request,
    probe_acestep: Annotated[bool, Query(alias="probeAcestep")] = False,
) -> GpuCapabilitiesResponse:
    """Informa o estado da placa NVIDIA CUDA, VRAM e modelos Demucs/ACE-Step disponíveis."""
    acestep_url: str = request.app.state.acestep_api_url
    acestep_model_id: str = request.app.state.acestep_model_id
    return detect_gpu_capabilities(
        acestep_url,
        acestep_model_id=acestep_model_id,
        probe_acestep=probe_acestep,
    )


@router.get("/styles", response_model=list[StylePresetInfo])
def get_official_styles() -> list[StylePresetInfo]:
    """Lista o catálogo completo de 10 estilos de remix e troca de estilo offline."""
    return list_style_presets()


@router.get("/separations", response_model=list[StemSeparationResponse])
def get_saved_separations(request: Request) -> list[StemSeparationResponse]:
    """Lista todas as separações de voz e instrumentos já geradas em data/stems."""
    stems_dir = Path(request.app.state.stems_dir)
    return list_separations(stems_dir)


@router.post(
    "/separate",
    response_model=StemSeparationResponse,
    status_code=status.HTTP_201_CREATED,
)
def separate_track_stems(
    payload: StemSeparateRequest,
    request: Request,
    db: DbSession,
) -> StemSeparationResponse:
    """Separa voz, bateria, baixo e harmonia em stems WAV 24-bit usando Demucs local."""
    source_path, track = _resolve_source_track_or_path(payload.track_id, payload.source_path, db)
    stems_dir = Path(request.app.state.stems_dir)
    ffmpeg_bin: str | None = request.app.state.ffmpeg_path

    try:
        return separate_audio_to_stems(
            source_path=source_path,
            stems_dir=stems_dir,
            model_name=payload.model_name,
            device_pref=payload.device,
            shifts=payload.shifts,
            track_id=track.id if track else None,
            title=track.title if track else None,
            artist=track.artist if track else None,
            ffmpeg_bin=ffmpeg_bin,
        )
    except FFmpegNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc
    except ModuleNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=(
                "Dependências de IA GPU (torch/demucs) não estão instaladas neste ambiente. "
                f"Detalhe: {exc}"
            ),
        ) from exc
    except (FFmpegExecutionError, ValueError, FileNotFoundError, RuntimeError) as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Não foi possível separar os instrumentos: {exc}",
        ) from exc


@router.post("/lofi-fit", response_model=LofiFitResponse)
def get_lofi_fit(payload: LofiFitRequest, request: Request) -> LofiFitResponse:
    """Estima se a música tende a ficar boa em Lo-Fi (voz estridente? música agitada?)."""
    stems_dir = Path(request.app.state.stems_dir)
    try:
        sep_dir, manifest = load_separation_manifest(stems_dir, payload.separation_id)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc
    except FileNotFoundError as exc:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=str(exc)) from exc
    try:
        result, seconds = assess_separation_lofi_fit(sep_dir, manifest.stems)
    except (FileNotFoundError, RuntimeError, ValueError) as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Não foi possível avaliar a música: {exc}",
        ) from exc
    return LofiFitResponse(
        level=result.level,
        label=result.label,
        reasons=result.reasons,
        vocal_upper_mid_share=result.vocal_upper_mid_share,
        onsets_per_second=result.onsets_per_second,
        vocal_level_db=result.vocal_level_db,
        analyzed_seconds=seconds,
    )


@router.get("/stems/{separation_id}/{filename}")
def get_stem_audio(
    separation_id: str,
    filename: str,
    request: Request,
    download: bool = False,
) -> FileResponse:
    """Serve um arquivo de stem separado para reprodução individual ou download."""
    try:
        clean_id = safe_separation_id(separation_id)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc

    stems_dir = Path(request.app.state.stems_dir).resolve()
    sep_dir = (stems_dir / clean_id).resolve()
    if sep_dir.parent != stems_dir or not sep_dir.is_dir():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Separação de stems solicitada não foi encontrada.",
        )
    target = _safe_child_path(sep_dir, filename)
    return FileResponse(
        path=target,
        media_type=infer_audio_media_type(target),
        filename=target.name if download else None,
        content_disposition_type="attachment" if download else "inline",
    )


@router.post("/mix", response_model=ProducerRenderResponse)
def mix_producer_stems(
    payload: StemMixRequest,
    request: Request,
    db: DbSession,
) -> ProducerRenderResponse:
    """Mixagem Stem-Aware com reverb na voz/harmonia, batida firme e subgrave controlado."""
    stems_dir = Path(request.app.state.stems_dir)
    try:
        _, manifest = load_separation_manifest(stems_dir, payload.separation_id)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc
    except FileNotFoundError as exc:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=str(exc)) from exc

    resolved_track_id = payload.track_id or manifest.track_id
    track = db.get(Track, resolved_track_id) if resolved_track_id else None
    metadata_source = Path(track.source_path) if track else None

    outputs_dir = Path(request.app.state.outputs_dir)
    outputs_dir.mkdir(parents=True, exist_ok=True)
    if payload.output_path:
        target_output = Path(payload.output_path)
    else:
        base_stem = sanitize_filename_stem(manifest.title)
        filename = f"{base_stem}__produtor_{uuid4().hex[:6]}.{payload.output_format}"
        target_output = outputs_dir / filename

    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    ffprobe_bin: str | None = request.app.state.ffprobe_path
    schema_dir: Path = request.app.state.presets_schema_dir

    try:
        result = mix_stems_producer(
            stems_dir=stems_dir,
            separation_id=manifest.separation_id,
            output_path=target_output,
            channels=payload.channels,
            output_format=payload.output_format,
            speed=payload.speed,
            preserve_pitch=payload.preserve_pitch,
            pitch_semitones=payload.pitch_semitones,
            sub_bass_boost_db=payload.sub_bass_boost_db,
            drum_punch=payload.drum_punch,
            target_lufs=payload.target_lufs,
            preserve_metadata=payload.preserve_metadata,
            metadata_source_path=metadata_source,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
    except FFmpegNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc
    except (FFmpegExecutionError, ValueError, FileNotFoundError, RuntimeError) as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Falha ao renderizar mixagem Stem-Aware: {exc}",
        ) from exc

    job_id: str | None = None
    if track is not None:
        job_id = _create_completed_custom_job(
            db=db,
            track=track,
            schema_dir=schema_dir,
            speed=payload.speed,
            preserve_pitch=payload.preserve_pitch,
            output_format=payload.output_format,
            output_path=result.output_path,
        )

    if result.output_path.parent.resolve() == outputs_dir.resolve():
        preview_url = f"/api/producer/exports/{result.output_path.name}"
        download_url = f"/api/producer/exports/{result.output_path.name}?download=1"
    elif job_id is not None:
        preview_url = f"/api/jobs/{job_id}/audio"
        download_url = f"/api/jobs/{job_id}/audio?download=1"
    else:
        preview_url = ""
        download_url = ""

    return ProducerRenderResponse(
        outputPath=str(result.output_path),
        outputFilename=result.output_path.name,
        outputFormat=result.output_format,
        previewUrl=preview_url,
        downloadUrl=download_url,
        jobId=job_id,
        durationSeconds=result.duration_seconds,
        outputLufs=result.output_lufs,
        outputPeak=result.output_peak,
        clipped=result.clipped,
        elapsedSeconds=result.elapsed_seconds,
    )


@router.post("/style-transfer", response_model=StyleTransferResponse)
def apply_style_transfer(
    payload: StyleTransferRequest,
    request: Request,
    db: DbSession,
) -> StyleTransferResponse:
    """Aplica um dos 10 estilos offline via Remix por Stems, MusicGen Melody ou ACE-Step."""
    try:
        recipe = get_style_recipe(payload.style_id)
    except KeyError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=str(exc),
        ) from exc

    stems_dir = Path(request.app.state.stems_dir)
    manifest = None
    if payload.separation_id:
        try:
            _, manifest = load_separation_manifest(stems_dir, payload.separation_id)
        except ValueError as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc
        except FileNotFoundError as exc:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail=str(exc)) from exc

    resolved_track_id = payload.track_id or (manifest.track_id if manifest else None)
    track = db.get(Track, resolved_track_id) if resolved_track_id else None
    source_path: Path | None = None
    if payload.track_id or payload.source_path:
        source_path, resolved_track = _resolve_source_track_or_path(
            payload.track_id,
            payload.source_path,
            db,
        )
        if resolved_track is not None:
            track = resolved_track
    elif track is not None:
        candidate = Path(track.source_path)
        if candidate.is_file():
            source_path = candidate

    outputs_dir = Path(request.app.state.outputs_dir)
    outputs_dir.mkdir(parents=True, exist_ok=True)
    if payload.output_path:
        target_output = Path(payload.output_path)
    else:
        title_for_name = (
            (track.title if track else None)
            or (manifest.title if manifest else None)
            or (source_path.stem if source_path else "remix")
        )
        base_stem = sanitize_filename_stem(title_for_name)
        style_slug = sanitize_filename_stem(recipe.id)
        filename = f"{base_stem}__{style_slug}_{uuid4().hex[:6]}.{payload.output_format}"
        target_output = outputs_dir / filename

    if target_output.parent.resolve() == outputs_dir.resolve():
        preview_url = f"/api/producer/exports/{target_output.name}"
        download_url = f"/api/producer/exports/{target_output.name}?download=1"
    else:
        preview_url = ""
        download_url = ""

    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    ffprobe_bin: str | None = request.app.state.ffprobe_path
    schema_dir: Path = request.app.state.presets_schema_dir
    acestep_url: str = request.app.state.acestep_api_url
    acestep_model_id: str = request.app.state.acestep_model_id
    resolved_bpm = payload.bpm or (
        int(round(track.detected_bpm)) if track and track.detected_bpm else None
    )

    try:
        result = run_style_transfer(
            stems_dir=stems_dir,
            output_path=target_output,
            style_id=payload.style_id,
            engine=payload.engine,
            separation_id=payload.separation_id,
            source_path=source_path,
            track_id=track.id if track else None,
            title=track.title if track else None,
            artist=track.artist if track else None,
            custom_prompt=payload.custom_prompt,
            lyrics=payload.lyrics,
            keep_original_vocals=payload.keep_original_vocals,
            vocal_free_guide=payload.vocal_free_guide,
            vocal_blend=payload.vocal_blend,
            start_offset_seconds=payload.start_offset_seconds,
            max_duration_seconds=payload.max_duration_seconds,
            cover_strength=payload.cover_strength,
            inference_steps=payload.inference_steps,
            bpm=resolved_bpm,
            keyscale=payload.keyscale,
            guidance_scale=payload.guidance_scale,
            output_format=payload.output_format,
            target_lufs=payload.target_lufs,
            device_pref=payload.device,
            preview_url=preview_url,
            download_url=download_url,
            acestep_api_url=acestep_url,
            acestep_model_id=acestep_model_id,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
    except FFmpegNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc
    except ModuleNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=f"Biblioteca de IA opcional ausente neste ambiente: {exc}",
        ) from exc
    except (FFmpegExecutionError, ValueError, FileNotFoundError, RuntimeError) as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Não foi possível gerar a troca de estilo: {exc}",
        ) from exc

    job_id: str | None = None
    if track is not None:
        job_id = _create_completed_custom_job(
            db=db,
            track=track,
            schema_dir=schema_dir,
            speed=recipe.default_speed if payload.engine == "stem-remix" else 1.0,
            preserve_pitch=recipe.preserve_pitch if payload.engine == "stem-remix" else True,
            output_format=payload.output_format,
            output_path=target_output,
        )
        update_data: dict[str, str] = {"job_id": job_id}
        if not preview_url:
            update_data["preview_url"] = f"/api/jobs/{job_id}/audio"
            update_data["download_url"] = f"/api/jobs/{job_id}/audio?download=1"
        result = result.model_copy(update=update_data)

    return result


@router.get("/exports/{filename}")
def get_producer_export(
    filename: str,
    request: Request,
    download: bool = False,
) -> FileResponse:
    """Serve o áudio exportado pelo Modo Produtor ou Troca de Estilo."""
    outputs_dir = Path(request.app.state.outputs_dir)
    target = _safe_child_path(outputs_dir, filename)
    return FileResponse(
        path=target,
        media_type=infer_audio_media_type(target),
        filename=target.name if download else None,
        content_disposition_type="attachment" if download else "inline",
    )
