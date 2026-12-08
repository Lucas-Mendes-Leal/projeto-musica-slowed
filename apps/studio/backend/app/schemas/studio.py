from datetime import datetime
from typing import Annotated, Literal

from pydantic import (
    BaseModel,
    BeforeValidator,
    ConfigDict,
    Field,
    field_serializer,
    field_validator,
)

from app.schemas.audio_presets import (
    AudioSettings,
    CustomPresetFamily,
    CustomPresetSchema,
    PresetId,
    StrictJsonNumber,
    ensure_utc_datetime,
    format_iso_utc,
)

JobStatus = Literal["pending", "running", "completed", "failed", "cancelled"]
JobMode = Literal["auto", "manual"]
OutputFormat = Literal["wav", "flac", "mp3", "mp4"]


def _reject_bool_for_int_field(value: object) -> object:
    if isinstance(value, bool):
        raise ValueError("Valor inteiro não pode ser booleano.")
    return value


StrictPositiveInt = Annotated[int, BeforeValidator(_reject_bool_for_int_field), Field(gt=0)]
StrictChannelsInt = Annotated[int, BeforeValidator(_reject_bool_for_int_field), Field(ge=1, le=8)]
StrictProgressInt = Annotated[
    int,
    BeforeValidator(_reject_bool_for_int_field),
    Field(ge=0, le=100),
]


class UtcFormattedModel(BaseModel):
    """Base para schemas de resposta com aliases camelCase."""

    model_config = ConfigDict(populate_by_name=True, extra="forbid")


class HealthResponse(UtcFormattedModel):
    """Estado de saúde da API local e do banco SQLite."""

    status: Literal["ok"]
    version: str
    database_ready: bool = Field(alias="databaseReady")
    official_presets_count: int = Field(alias="officialPresetsCount")


class CustomPresetCreate(UtcFormattedModel):
    """Payload para criação de um novo preset customizado no SQLite local."""

    id: str | None = Field(default=None, max_length=100)
    name: str = Field(min_length=1, max_length=60)
    family: CustomPresetFamily | None = None
    settings: AudioSettings

    @field_validator("id", mode="before")
    @classmethod
    def _clean_optional_id(cls, value: object) -> str | None:
        if value is None:
            return None
        if not isinstance(value, str):
            raise ValueError('O campo "id" deve ser texto.')
        trimmed = value.strip()
        if not trimmed:
            raise ValueError('O campo "id" não pode ser vazio quando informado.')
        return trimmed

    @field_validator("name", mode="before")
    @classmethod
    def _clean_name(cls, value: object) -> str:
        if not isinstance(value, str):
            raise ValueError('O campo "name" deve ser texto.')
        trimmed = value.strip()
        if not trimmed or len(trimmed) > 60:
            raise ValueError('O nome do preset deve ter entre 1 e 60 caracteres.')
        return trimmed


class CustomPresetUpdate(UtcFormattedModel):
    """Payload para alteração de nome, categoria e ajustes de um preset personalizado."""

    name: str = Field(min_length=1, max_length=60)
    family: CustomPresetFamily | None = None
    settings: AudioSettings

    @field_validator("name", mode="before")
    @classmethod
    def _clean_name(cls, value: object) -> str:
        if not isinstance(value, str):
            raise ValueError('O campo "name" deve ser texto.')
        trimmed = value.strip()
        if not trimmed or len(trimmed) > 60:
            raise ValueError('O nome do preset deve ter entre 1 e 60 caracteres.')
        return trimmed


class PresetImportResponse(UtcFormattedModel):
    """Resumo da importação de presets JSON exportados da Extensão."""

    imported_count: int = Field(alias="importedCount")
    created_count: int = Field(alias="createdCount")
    updated_count: int = Field(alias="updatedCount")
    presets: list[CustomPresetSchema]


class TrackCreate(UtcFormattedModel):
    """Cadastro de uma faixa de áudio local na biblioteca do Estúdio."""

    title: str = Field(min_length=1, max_length=200)
    artist: str | None = Field(default=None, max_length=200)
    album: str | None = Field(default=None, max_length=200)
    has_cover_art: bool = Field(default=False, alias="hasCoverArt")
    original_filename: str = Field(alias="originalFilename", min_length=1, max_length=255)
    source_path: str = Field(alias="sourcePath", min_length=1, max_length=1024)
    duration_seconds: StrictJsonNumber | None = Field(
        default=None,
        alias="durationSeconds",
        gt=0,
    )
    sample_rate: StrictPositiveInt | None = Field(default=None, alias="sampleRate")
    channels: StrictChannelsInt | None = None
    detected_bpm: StrictJsonNumber | None = Field(
        default=None,
        alias="detectedBpm",
        ge=40,
        le=240,
    )

    @field_validator("title", "original_filename", "source_path", mode="before")
    @classmethod
    def _clean_required_text(cls, value: object) -> str:
        if not isinstance(value, str) or not value.strip():
            raise ValueError("Campo de texto obrigatório não pode ficar vazio.")
        return value.strip()

    @field_validator("artist", "album", mode="before")
    @classmethod
    def _clean_optional_text(cls, value: object) -> str | None:
        if value is None:
            return None
        if not isinstance(value, str):
            raise ValueError("Campo de texto opcional inválido.")
        trimmed = value.strip()
        return trimmed or None


class TrackRead(UtcFormattedModel):
    """Representação pública de uma faixa local armazenada no SQLite."""

    id: str
    title: str
    artist: str | None
    album: str | None = None
    has_cover_art: bool = Field(default=False, alias="hasCoverArt")
    original_filename: str = Field(alias="originalFilename")
    source_path: str = Field(alias="sourcePath")
    duration_seconds: float | None = Field(alias="durationSeconds")
    sample_rate: int | None = Field(alias="sampleRate")
    channels: int | None
    detected_bpm: float | None = Field(alias="detectedBpm")
    created_at: datetime = Field(alias="createdAt")
    updated_at: datetime = Field(alias="updatedAt")

    @field_serializer("created_at", "updated_at")
    def _serialize_timestamps(self, value: datetime) -> str:
        return format_iso_utc(ensure_utc_datetime(value))


class JobCreate(UtcFormattedModel):
    """Criação de um job na fila de processamento de áudio/vídeo local."""

    track_id: str = Field(alias="trackId", min_length=1, max_length=36)
    batch_id: str | None = Field(default=None, alias="batchId", max_length=36)
    mode: JobMode = "auto"
    preset_id: PresetId | None = Field(default=None, alias="presetId")
    settings: AudioSettings
    output_format: OutputFormat = Field(default="wav", alias="outputFormat")


class JobUpdate(UtcFormattedModel):
    """Atualização parcial do estado ou progresso de um job."""

    status: JobStatus | None = None
    progress: StrictProgressInt | None = None
    output_path: str | None = Field(default=None, alias="outputPath", max_length=1024)
    error_message: str | None = Field(default=None, alias="errorMessage", max_length=2000)


class JobRead(UtcFormattedModel):
    """Representação de um job da fila persistido no SQLite."""

    id: str
    track_id: str = Field(alias="trackId")
    batch_id: str | None = Field(default=None, alias="batchId")
    status: JobStatus
    mode: JobMode
    preset_id: PresetId = Field(alias="presetId")
    settings: AudioSettings
    output_format: OutputFormat = Field(alias="outputFormat")
    output_path: str | None = Field(alias="outputPath")
    progress: int
    error_message: str | None = Field(alias="errorMessage")
    created_at: datetime = Field(alias="createdAt")
    updated_at: datetime = Field(alias="updatedAt")

    @field_serializer("created_at", "updated_at")
    def _serialize_timestamps(self, value: datetime) -> str:
        return format_iso_utc(ensure_utc_datetime(value))


class TrackWaveformResponse(UtcFormattedModel):
    """Forma de onda resumida em barras normalizadas [0, 1] para o player visual."""

    track_id: str = Field(alias="trackId")
    duration_seconds: float = Field(alias="durationSeconds")
    sample_rate: int = Field(alias="sampleRate")
    channels: int
    bars: list[float]
