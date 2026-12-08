from pathlib import Path

from fastapi import APIRouter, HTTPException, Request, status

from app.dsp.analyzer import analyze_audio
from app.dsp.auto_bpm import compute_auto_settings
from app.dsp.ffmpeg_tools import (
    FFmpegExecutionError,
    FFmpegNotFoundError,
    decode_audio_stereo,
    has_rubberband_filter,
    is_binary_available,
)
from app.dsp.pipeline import process_audio_file
from app.schemas.dsp import (
    AnalyzeRequest,
    AudioAnalysisResult,
    AutoBpmRecommendationSchema,
    AutoSettingsRequest,
    DspCapabilitiesResponse,
    RenderRequest,
    RenderResponse,
)

router = APIRouter(prefix="/api/dsp", tags=["dsp"])


@router.get("/capabilities", response_model=DspCapabilitiesResponse)
def get_dsp_capabilities(request: Request) -> DspCapabilitiesResponse:
    """Retorna os recursos DSP disponíveis neste computador (FFmpeg, Rubberband, formatos)."""
    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    ffprobe_bin: str | None = request.app.state.ffprobe_path
    ffmpeg_ok = is_binary_available("ffmpeg", ffmpeg_bin)
    ffprobe_ok = is_binary_available("ffprobe", ffprobe_bin)
    rubberband_ok = has_rubberband_filter(ffmpeg_bin)
    supported_formats = ["wav", "flac", "mp3"] if ffmpeg_ok else ["wav", "flac"]
    return DspCapabilitiesResponse(
        ffmpegAvailable=ffmpeg_ok,
        ffprobeAvailable=ffprobe_ok,
        rubberbandAvailable=rubberband_ok,
        supportedFormats=supported_formats,
        targetLufsDefault=request.app.state.default_target_lufs,
    )


@router.post("/analyze", response_model=AudioAnalysisResult)
def analyze_track_file(payload: AnalyzeRequest, request: Request) -> AudioAnalysisResult:
    """Decodifica um arquivo local e calcula BPM, energia, brilho espectral e LUFS."""
    source_path = Path(payload.source_path)
    if not source_path.is_file():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Arquivo de áudio de origem não encontrado.",
        )

    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    try:
        audio, sample_rate = decode_audio_stereo(source_path, ffmpeg_bin=ffmpeg_bin)
        return analyze_audio(audio, sample_rate)
    except FFmpegNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc
    except (FFmpegExecutionError, ValueError, RuntimeError) as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Não foi possível analisar o áudio: {exc}",
        ) from exc


@router.post("/auto-settings", response_model=AutoBpmRecommendationSchema)
def preview_auto_settings(
    payload: AutoSettingsRequest,
    request: Request,
) -> AutoBpmRecommendationSchema:
    """Calcula a recomendação automática pelo BPM usando o catálogo único de presets."""
    schema_dir: Path = request.app.state.presets_schema_dir
    return compute_auto_settings(
        payload.preset_id,
        payload.detected_bpm,
        schema_dir=schema_dir,
    )


@router.post("/render", response_model=RenderResponse)
def render_track_file(payload: RenderRequest, request: Request) -> RenderResponse:
    """Processa o arquivo de áudio com a cadeia DSP e exporta em WAV, FLAC ou MP3."""
    source_path = Path(payload.source_path)
    if not source_path.is_file():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Arquivo de áudio de origem não encontrado.",
        )

    ffmpeg_bin: str | None = request.app.state.ffmpeg_path
    ffprobe_bin: str | None = request.app.state.ffprobe_path
    schema_dir: Path = request.app.state.presets_schema_dir
    try:
        return process_audio_file(
            source_path=source_path,
            output_path=Path(payload.output_path),
            settings=payload.settings,
            output_format=payload.output_format,
            mode=payload.mode,
            preserve_metadata=payload.preserve_metadata,
            target_lufs=payload.target_lufs,
            schema_dir=schema_dir,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
    except FFmpegNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=str(exc),
        ) from exc
    except (FFmpegExecutionError, ValueError, RuntimeError) as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Falha ao processar áudio: {exc}",
        ) from exc
