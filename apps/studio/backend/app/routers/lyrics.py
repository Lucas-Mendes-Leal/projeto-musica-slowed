"""Etapa 15.4: letra com tempo gerada pela IA local (transcrever ou sincronizar)."""

from pathlib import Path
from typing import Annotated
from uuid import uuid4

from fastapi import APIRouter, File, Form, HTTPException, Request, UploadFile, status

from app.ai.gpu_runtime import resolve_compute_device
from app.ai.lyrics_transcriber import (
    WHISPER_MODEL_NAME,
    is_transcriber_available,
    transcribe_lyrics,
)
from app.dsp import SUPPORTED_AUDIO_EXTENSIONS
from app.dsp.ffmpeg_tools import FFmpegExecutionError, FFmpegNotFoundError
from app.schemas.lyrics import LyricsTranscriberStatus, LyricsTranscriptionResponse

router = APIRouter(prefix="/api/lyrics", tags=["lyrics"])

MAX_UPLOAD_BYTES = 80 * 1024 * 1024
MAX_PLAIN_LYRICS_CHARS = 20_000


@router.get("/status", response_model=LyricsTranscriberStatus)
def get_transcriber_status() -> LyricsTranscriberStatus:
    """Diz se a IA de letra está instalada e se vai rodar na GPU."""
    return LyricsTranscriberStatus(
        available=is_transcriber_available(),
        model_name=WHISPER_MODEL_NAME,
        device=resolve_compute_device("auto"),
    )


@router.post("/transcribe", response_model=LyricsTranscriptionResponse)
def transcribe_uploaded_audio(
    request: Request,
    file: Annotated[UploadFile, File(...)],
    plain_lyrics: Annotated[str | None, Form(alias="plainLyrics")] = None,
    language: Annotated[str | None, Form()] = None,
) -> LyricsTranscriptionResponse:
    """Recebe o áudio e devolve a letra em LRC: sincroniza `plainLyrics` ou transcreve."""
    return run_transcription_upload(
        file,
        plain_lyrics=plain_lyrics,
        language=language,
        uploads_dir=Path(request.app.state.uploads_dir),
        ffmpeg_path=request.app.state.ffmpeg_path,
    )


def run_transcription_upload(
    file: UploadFile,
    *,
    plain_lyrics: str | None,
    language: str | None,
    uploads_dir: Path,
    ffmpeg_path: str | None,
) -> LyricsTranscriptionResponse:
    """Guarda o áudio num arquivo temporário, gera a letra e apaga o arquivo (Estúdio e ponte)."""
    if not is_transcriber_available():
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="A IA de letra (faster-whisper, stable-ts e Demucs) não está instalada.",
        )
    if plain_lyrics is not None and len(plain_lyrics) > MAX_PLAIN_LYRICS_CHARS:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="A letra enviada é grande demais.",
        )
    ext = Path(file.filename or "faixa.opus").suffix.lower()
    if ext not in SUPPORTED_AUDIO_EXTENSIONS:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f'Formato "{ext or "desconhecido"}" não suportado.',
        )

    work_dir = uploads_dir / "lyrics-tmp"
    work_dir.mkdir(parents=True, exist_ok=True)
    stored_path = work_dir / f"{uuid4().hex}{ext}"
    try:
        copied = 0
        with stored_path.open("wb") as dst:
            while chunk := file.file.read(1024 * 1024):
                copied += len(chunk)
                if copied > MAX_UPLOAD_BYTES:
                    raise HTTPException(
                        status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
                        detail="O áudio passa de 80 MB.",
                    )
                dst.write(chunk)
        file.file.close()

        result = transcribe_lyrics(
            stored_path,
            plain_lyrics=plain_lyrics,
            language=language,
            ffmpeg_bin=ffmpeg_path,
        )
    except HTTPException:
        raise
    except FFmpegNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail=str(exc)
        ) from exc
    except ModuleNotFoundError as exc:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail=f"Dependência de IA ausente: {exc}",
        ) from exc
    except (FFmpegExecutionError, ValueError, FileNotFoundError, RuntimeError) as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=f"Não foi possível gerar a letra: {exc}",
        ) from exc
    finally:
        stored_path.unlink(missing_ok=True)

    return LyricsTranscriptionResponse(
        mode=result.mode,
        language=result.language,
        synced_lyrics=result.lrc,
        line_count=len(result.lines),
        elapsed_seconds=result.elapsed_seconds,
        warnings=result.warnings,
    )
