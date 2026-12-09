import json
import math
from datetime import UTC, datetime
from pathlib import Path
from typing import Annotated, Literal

from pydantic import (
    BaseModel,
    BeforeValidator,
    ConfigDict,
    Field,
    StrictBool,
    TypeAdapter,
    field_serializer,
    field_validator,
)

from app.config import DEFAULT_PRESETS_SCHEMA_DIR

SCHEMA_VERSION = 1
APP_IDENTIFIER = "slowcore-studio"

OFFICIAL_PRESET_IDS = (
    "normal",
    "slowed-reverb",
    "super-slowed",
    "ultra-slowed",
    "daycore",
    "nightcore",
    "sped-up",
    "lofi",
    "muffled",
    "underwater",
    "vintage-radio",
    "bass-boost",
    "8d-audio",
    "empty-mall",
    "concert-hall",
    "phonk-drive",
    "cassette",
    "rain",
    "storm",
)

PRESET_IDS = (*OFFICIAL_PRESET_IDS, "custom")
# Fase 6: presets de velocidade que aceitam mistura com ambiente (mesma lista do TypeScript).
SPEED_PRESET_IDS = (
    "slowed-reverb",
    "super-slowed",
    "ultra-slowed",
    "daycore",
    "nightcore",
    "sped-up",
)
AMBIENCE_PRESET_IDS = (
    "lofi",
    "muffled",
    "underwater",
    "vintage-radio",
    "bass-boost",
    "8d-audio",
    "empty-mall",
    "concert-hall",
    "phonk-drive",
    "cassette",
    "rain",
    "storm",
)
REVERB_ROOM_TYPES = ("none", "room", "hall", "cathedral", "dream")
PRESET_FAMILIES = ("neutral", "slowed", "nightcore", "atmospheric")
CUSTOM_PRESET_FAMILIES = ("slowed", "nightcore", "atmospheric")

OfficialPresetId = Literal[
    "normal",
    "slowed-reverb",
    "super-slowed",
    "ultra-slowed",
    "daycore",
    "nightcore",
    "sped-up",
    "lofi",
    "muffled",
    "underwater",
    "vintage-radio",
    "bass-boost",
    "8d-audio",
    "empty-mall",
    "concert-hall",
    "phonk-drive",
    "cassette",
    "rain",
    "storm",
]

PresetId = Literal[
    "normal",
    "slowed-reverb",
    "super-slowed",
    "ultra-slowed",
    "daycore",
    "nightcore",
    "sped-up",
    "lofi",
    "muffled",
    "underwater",
    "vintage-radio",
    "bass-boost",
    "8d-audio",
    "empty-mall",
    "concert-hall",
    "phonk-drive",
    "cassette",
    "rain",
    "storm",
    "custom",
]

AmbiencePresetId = Literal[
    "lofi",
    "muffled",
    "underwater",
    "vintage-radio",
    "bass-boost",
    "8d-audio",
    "empty-mall",
    "concert-hall",
    "phonk-drive",
    "cassette",
    "rain",
    "storm",
]

ReverbRoomType = Literal["none", "room", "hall", "cathedral", "dream"]
PresetFamily = Literal["neutral", "slowed", "nightcore", "atmospheric"]
CustomPresetFamily = Literal["slowed", "nightcore", "atmospheric"]

AUDIO_LIMITS: dict[str, dict[str, float]] = {
    "speed": {"min": 0.5, "max": 1.5, "default": 1.0},
    "pitchSemitones": {"min": -7.0, "max": 7.0, "default": 0.0},
    "reverbWet": {"min": 0.0, "max": 0.8, "default": 0.0},
    "bassBoostDb": {"min": -6.0, "max": 10.0, "default": 0.0},
    "midGainDb": {"min": -6.0, "max": 6.0, "default": 0.0},
    "trebleGainDb": {"min": -6.0, "max": 6.0, "default": 0.0},
    "highPassHz": {"min": 20.0, "max": 1200.0, "default": 20.0},
    "lowPassHz": {"min": 400.0, "max": 20000.0, "default": 20000.0},
    "saturation": {"min": 0.0, "max": 1.0, "default": 0.0},
    "pan8dRateHz": {"min": 0.05, "max": 0.4, "default": 0.14},
    "wowFlutter": {"min": 0.0, "max": 1.0, "default": 0.0},
    "tapeHiss": {"min": 0.0, "max": 1.0, "default": 0.0},
    "rainLevel": {"min": 0.0, "max": 1.0, "default": 0.0},
    "stormLevel": {"min": 0.0, "max": 1.0, "default": 0.0},
    "bpm": {"min": 40.0, "max": 240.0},
}


def _validate_finite_json_number(value: object) -> float:
    """Aceita apenas números JSON válidos e finitos, rejeitando booleanos."""
    if isinstance(value, bool):
        raise ValueError("Valor numérico não pode ser booleano.")
    if isinstance(value, (int, float)):
        numeric = float(value)
        if not math.isfinite(numeric):
            raise ValueError("Valor numérico precisa ser finito.")
        return numeric
    raise ValueError("Esperado um valor numérico finito.")


def _reject_bool_for_int(value: object) -> object:
    """Impede que True/False seja aceito como inteiro 1/0."""
    if isinstance(value, bool):
        raise ValueError("schemaVersion deve ser um número inteiro igual a 1.")
    return value


def _validate_iso_utc_datetime(value: object) -> datetime | str:
    """Valida datas em formato ISO 8601 (ou datetime) sem aceitar epoch numérico."""
    if isinstance(value, (bool, int, float)):
        raise ValueError("Data deve estar em formato ISO 8601.")
    if isinstance(value, datetime):
        return value.replace(tzinfo=UTC) if value.tzinfo is None else value.astimezone(UTC)
    if isinstance(value, str) and value.strip():
        return value
    raise ValueError("Data inválida; esperado formato ISO 8601.")


def ensure_utc_datetime(dt: datetime) -> datetime:
    """Normaliza objetos datetime naive (como os retornados pelo SQLite) para UTC."""
    return dt.replace(tzinfo=UTC) if dt.tzinfo is None else dt.astimezone(UTC)


def format_iso_utc(dt: datetime) -> str:
    """Serializa datetime UTC em string ISO 8601 terminada com 'Z'."""
    return ensure_utc_datetime(dt).isoformat(timespec="milliseconds").replace("+00:00", "Z")


StrictJsonNumber = Annotated[float, BeforeValidator(_validate_finite_json_number)]
StrictSchemaVersion = Annotated[Literal[1], BeforeValidator(_reject_bool_for_int)]
StrictUtcDatetime = Annotated[datetime, BeforeValidator(_validate_iso_utc_datetime)]


class AudioSettings(BaseModel):
    """Parâmetros DSP completos espelhando AudioSettings do JSON Schema."""

    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    preset_id: PresetId = Field(alias="presetId")
    enabled: StrictBool
    speed: StrictJsonNumber = Field(ge=0.5, le=1.5)
    preserve_pitch: StrictBool = Field(alias="preservePitch")
    pitch_semitones: StrictJsonNumber = Field(alias="pitchSemitones", ge=-7, le=7)
    reverb_room: ReverbRoomType = Field(alias="reverbRoom")
    reverb_wet: StrictJsonNumber = Field(alias="reverbWet", ge=0, le=0.8)
    bass_boost_db: StrictJsonNumber = Field(alias="bassBoostDb", ge=-6, le=10)
    mid_gain_db: StrictJsonNumber = Field(alias="midGainDb", ge=-6, le=6)
    treble_gain_db: StrictJsonNumber = Field(alias="trebleGainDb", ge=-6, le=6)
    high_pass_hz: StrictJsonNumber = Field(default=20.0, alias="highPassHz", ge=20, le=1200)
    low_pass_hz: StrictJsonNumber = Field(alias="lowPassHz", ge=400, le=20000)
    saturation: StrictJsonNumber = Field(default=0.0, ge=0, le=1)
    pan8d_enabled: StrictBool = Field(alias="pan8dEnabled")
    pan8d_rate_hz: StrictJsonNumber = Field(alias="pan8dRateHz", ge=0.05, le=0.4)
    # Fase 6: ambiente misturado ao preset de velocidade (opcional, ausente = sem mistura).
    # Sem mistura o campo some do JSON, igual ao TypeScript (paridade com dados antigos).
    ambience_id: AmbiencePresetId | None = Field(
        default=None, alias="ambienceId", exclude_if=lambda value: value is None
    )
    # Fase 7: segundo ambiente (outro grupo, par liberado, sempre na ordem fixa dos grupos).
    second_ambience_id: AmbiencePresetId | None = Field(
        default=None, alias="secondAmbienceId", exclude_if=lambda value: value is None
    )
    # Etapa 6.4: texturas opcionais (fita cassete, chuva e tempestade). Valendo 0 somem do
    # JSON, igual ao TypeScript. O som delas no motor Python chega na Etapa 6.6.
    wow_flutter: StrictJsonNumber = Field(
        default=0.0, alias="wowFlutter", ge=0, le=1, exclude_if=lambda value: value == 0
    )
    tape_hiss: StrictJsonNumber = Field(
        default=0.0, alias="tapeHiss", ge=0, le=1, exclude_if=lambda value: value == 0
    )
    rain_level: StrictJsonNumber = Field(
        default=0.0, alias="rainLevel", ge=0, le=1, exclude_if=lambda value: value == 0
    )
    storm_level: StrictJsonNumber = Field(
        default=0.0, alias="stormLevel", ge=0, le=1, exclude_if=lambda value: value == 0
    )


class AutoBpmTargetRange(BaseModel):
    """Faixas-alvo de BPM usadas pelo modo Automático."""

    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    direction: Literal["slow", "fast"]
    reference_slow_bpm: StrictJsonNumber = Field(alias="referenceSlowBpm")
    reference_fast_bpm: StrictJsonNumber = Field(alias="referenceFastBpm")
    min_bpm: StrictJsonNumber = Field(alias="minBpm")
    ideal_bpm: StrictJsonNumber = Field(alias="idealBpm")
    max_bpm: StrictJsonNumber = Field(alias="maxBpm")
    min_speed: StrictJsonNumber = Field(alias="minSpeed")
    max_speed: StrictJsonNumber = Field(alias="maxSpeed")


class OfficialPresetDefinition(BaseModel):
    """Definição de um preset oficial lida diretamente de packages/audio-presets."""

    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    id: PresetId
    label: str
    short_label: str = Field(alias="shortLabel")
    description: str
    family: PresetFamily
    settings: AudioSettings
    auto_bpm: AutoBpmTargetRange | None = Field(alias="autoBpm")


class CustomPresetSchema(BaseModel):
    """Preset personalizado compatível com importação/exportação da Extensão V1/V2."""

    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    id: str = Field(min_length=1, max_length=100)
    name: str = Field(min_length=1, max_length=60)
    family: CustomPresetFamily | None = None
    created_at: StrictUtcDatetime = Field(alias="createdAt")
    settings: AudioSettings

    @field_validator("id", mode="before")
    @classmethod
    def _validate_id(cls, value: object) -> str:
        if not isinstance(value, str):
            raise ValueError('O campo "id" do preset deve ser texto.')
        trimmed = value.strip()
        if not trimmed:
            raise ValueError('O campo "id" do preset não pode ficar vazio.')
        return trimmed

    @field_validator("name", mode="before")
    @classmethod
    def _validate_name(cls, value: object) -> str:
        if not isinstance(value, str):
            raise ValueError('O campo "name" do preset deve ser texto.')
        trimmed = value.strip()
        if not trimmed or len(trimmed) > 60:
            raise ValueError('O nome do preset deve ter entre 1 e 60 caracteres.')
        return trimmed

    @field_validator("created_at", mode="after")
    @classmethod
    def _normalize_created_at(cls, value: datetime) -> datetime:
        return ensure_utc_datetime(value)

    @field_serializer("created_at")
    def _serialize_created_at(self, value: datetime) -> str:
        return format_iso_utc(value)


class PresetExportEnvelope(BaseModel):
    """Envelope oficial de exportação/importação de presets do SlowCore Studio."""

    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    schema_version: StrictSchemaVersion = Field(default=1, alias="schemaVersion")
    app: Literal["slowcore-studio"] = Field(default=APP_IDENTIFIER)
    exported_at: StrictUtcDatetime = Field(alias="exportedAt")
    presets: list[CustomPresetSchema] = Field(min_length=1)

    @field_validator("exported_at", mode="after")
    @classmethod
    def _normalize_exported_at(cls, value: datetime) -> datetime:
        return ensure_utc_datetime(value)

    @field_serializer("exported_at")
    def _serialize_exported_at(self, value: datetime) -> str:
        return format_iso_utc(value)


_OFFICIAL_PRESETS_ADAPTER = TypeAdapter(list[OfficialPresetDefinition])


def load_official_presets(schema_dir: Path | None = None) -> list[OfficialPresetDefinition]:
    """Carrega os presets oficiais diretamente da fonte única em packages/audio-presets."""
    target_dir = schema_dir or DEFAULT_PRESETS_SCHEMA_DIR
    presets_file = target_dir / "official-presets.json"
    raw_data = json.loads(presets_file.read_text(encoding="utf-8"))
    return _OFFICIAL_PRESETS_ADAPTER.validate_python(raw_data)


def serialize_preset_envelope(
    presets: list[CustomPresetSchema],
    exported_at: datetime | None = None,
) -> str:
    """Serializa uma lista de presets customizados no JSON padrão da Extensão e do Estúdio."""
    timestamp = ensure_utc_datetime(exported_at) if exported_at is not None else datetime.now(UTC)
    envelope = PresetExportEnvelope(
        schemaVersion=SCHEMA_VERSION,
        app=APP_IDENTIFIER,
        exportedAt=timestamp,
        presets=presets,
    )
    return envelope.model_dump_json(by_alias=True, exclude_none=True, indent=2)
