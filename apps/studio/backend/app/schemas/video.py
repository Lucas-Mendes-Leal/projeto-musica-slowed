from typing import Literal

from pydantic import Field, field_validator

from app.schemas.audio_presets import PresetId
from app.schemas.studio import UtcFormattedModel

WaveStyle = Literal["cline", "line", "p2p", "point"]
CoverSourceKind = Literal["uploaded", "embedded", "fallback"]


class VideoCopyRequest(UtcFormattedModel):
    """Solicitação para gerar título, descrição e créditos sugeridos para YouTube."""

    title: str = Field(min_length=1, max_length=120)
    artist: str | None = Field(default=None, max_length=120)
    preset_id: PresetId = Field(alias="presetId")
    speed: float | None = None
    include_hashtags: bool = Field(default=True, alias="includeHashtags")
    extra_note: str | None = Field(default=None, alias="extraNote", max_length=300)

    @field_validator("title", mode="before")
    @classmethod
    def _clean_title(cls, value: object) -> str:
        if not isinstance(value, str) or not value.strip():
            raise ValueError("O título da faixa não pode ficar vazio.")
        return value.strip()

    @field_validator("artist", "extra_note", mode="before")
    @classmethod
    def _clean_optional_text(cls, value: object) -> str | None:
        if value is None:
            return None
        if not isinstance(value, str):
            raise ValueError("Campo de texto opcional inválido.")
        trimmed = value.strip()
        return trimmed or None


class VideoCopyResponse(UtcFormattedModel):
    """Textos sugeridos prontos para copiar na publicação do YouTube."""

    suggested_title: str = Field(alias="suggestedTitle")
    suggested_description: str = Field(alias="suggestedDescription")
    suggested_tags: list[str] = Field(alias="suggestedTags")


class VisualUploadResponse(UtcFormattedModel):
    """Resposta do upload de imagem de capa ou GIF em loop para o vídeo."""

    filename: str
    visual_path: str = Field(alias="visualPath")
    is_gif: bool = Field(alias="isGif")
    preview_url: str = Field(alias="previewUrl")


class VideoExportRequest(UtcFormattedModel):
    """Parâmetros para gerar vídeo MP4 1080p (H.264 + AAC 320 kbps) via FFmpeg."""

    job_id: str | None = Field(default=None, alias="jobId")
    track_id: str | None = Field(default=None, alias="trackId")
    audio_path: str | None = Field(default=None, alias="audioPath")
    visual_path: str | None = Field(default=None, alias="visualPath")
    output_path: str | None = Field(default=None, alias="outputPath")
    title: str | None = Field(default=None, max_length=120)
    artist: str | None = Field(default=None, max_length=120)
    preset_id: PresetId = Field(default="slowed-reverb", alias="presetId")
    speed: float | None = None
    wave_style: WaveStyle = Field(default="cline", alias="waveStyle")
    wave_color: str = Field(
        default="#8B5CF6",
        alias="waveColor",
        pattern=r"^#[0-9A-Fa-f]{6}$",
    )
    blur_sigma: float = Field(default=28.0, alias="blurSigma", ge=0.0, le=60.0)
    show_waveform: bool = Field(default=True, alias="showWaveform")
    fps: Literal[24, 30, 60] = 30
    normalize_audio: bool = Field(default=True, alias="normalizeAudio")

    @field_validator("title", "artist", "audio_path", "visual_path", "output_path", mode="before")
    @classmethod
    def _clean_optional_fields(cls, value: object) -> str | None:
        if value is None:
            return None
        if not isinstance(value, str):
            raise ValueError("Campo de texto inválido.")
        trimmed = value.strip()
        return trimmed or None


class VideoExportResponse(UtcFormattedModel):
    """Metadados técnicos e links do vídeo MP4 1080p exportado."""

    output_path: str = Field(alias="outputPath")
    output_filename: str = Field(alias="outputFilename")
    download_url: str = Field(alias="downloadUrl")
    preview_url: str = Field(alias="previewUrl")
    video_job_id: str | None = Field(default=None, alias="videoJobId")
    width: int
    height: int
    fps: int
    video_codec: str = Field(alias="videoCodec")
    pixel_format: str = Field(alias="pixelFormat")
    audio_codec: str = Field(alias="audioCodec")
    audio_bitrate_kbps: int | None = Field(alias="audioBitrateKbps")
    duration_seconds: float = Field(alias="durationSeconds")
    file_size_bytes: int = Field(alias="fileSizeBytes")
    used_cover_source: CoverSourceKind = Field(alias="usedCoverSource")
    youtube_copy: VideoCopyResponse = Field(alias="youtubeCopy")
