from typing import Literal

from pydantic import Field, field_validator

from app.schemas.audio_presets import AudioSettings, PresetId, StrictJsonNumber
from app.schemas.studio import JobMode, UtcFormattedModel

EnergyLabel = Literal["calma", "moderada", "intensa"]
BrightnessLabel = Literal["escura", "equilibrada", "brilhante"]
TimePitchEngine = Literal[
    "bypass",
    "ffmpeg-varispeed",
    "ffmpeg-rubberband",
    "pedalboard-rubberband",
    "ffmpeg-atempo",
]
DspOutputFormat = Literal["wav", "flac", "mp3"]


def _clean_non_empty_path(value: object, field_label: str) -> str:
    if not isinstance(value, str) or not value.strip():
        raise ValueError(f'O campo "{field_label}" não pode ficar vazio.')
    return value.strip()


class AudioAnalysisResult(UtcFormattedModel):
    """Resultado da análise musical (BPM, energia, brilho espectral e loudness)."""

    duration_seconds: float = Field(alias="durationSeconds")
    sample_rate: int = Field(alias="sampleRate")
    channels: int
    detected_bpm: float | None = Field(alias="detectedBpm")
    energy_rms: float = Field(alias="energyRms")
    brightness_hz: float = Field(alias="brightnessHz")
    energy_label: EnergyLabel = Field(alias="energyLabel")
    brightness_label: BrightnessLabel = Field(alias="brightnessLabel")
    integrated_lufs: float | None = Field(alias="integratedLufs")
    sub_bass_pct: float = Field(default=0.0, alias="subBassPct", ge=0.0, le=100.0)
    muddiness_pct: float = Field(default=0.0, alias="muddinessPct", ge=0.0, le=100.0)
    sibilance_pct: float = Field(default=0.0, alias="sibilancePct", ge=0.0, le=100.0)


class AutoBpmRecommendationSchema(UtcFormattedModel):
    """Recomendação calculada pelo modo Automático espelhando autoBpm.ts."""

    detected_bpm: int | None = Field(alias="detectedBpm")
    target_bpm: int = Field(alias="targetBpm")
    recommended_speed: float = Field(alias="recommendedSpeed")
    clamped: bool
    explanation: str
    settings: AudioSettings


class DspCapabilitiesResponse(UtcFormattedModel):
    """Capacidades de processamento local detectadas neste computador."""

    ffmpeg_available: bool = Field(alias="ffmpegAvailable")
    ffprobe_available: bool = Field(alias="ffprobeAvailable")
    rubberband_available: bool = Field(alias="rubberbandAvailable")
    supported_formats: list[str] = Field(alias="supportedFormats")
    target_lufs_default: float = Field(alias="targetLufsDefault")


class AudioMetadata(UtcFormattedModel):
    """Metadados ID3/Vorbis e presença de capa extraídos do áudio original."""

    title: str | None = None
    artist: str | None = None
    album: str | None = None
    album_artist: str | None = Field(default=None, alias="albumArtist")
    date: str | None = None
    genre: str | None = None
    track_number: str | None = Field(default=None, alias="trackNumber")
    comment: str | None = None
    has_cover_art: bool = Field(default=False, alias="hasCoverArt")
    cover_mime_type: str | None = Field(default=None, alias="coverMimeType")


class AnalyzeRequest(UtcFormattedModel):
    """Solicitação para analisar um arquivo de áudio local."""

    source_path: str = Field(alias="sourcePath", min_length=1, max_length=1024)

    @field_validator("source_path", mode="before")
    @classmethod
    def _clean_source(cls, value: object) -> str:
        return _clean_non_empty_path(value, "sourcePath")


class AutoSettingsRequest(UtcFormattedModel):
    """Solicitação para calcular ajustes automáticos a partir de um BPM."""

    preset_id: PresetId = Field(alias="presetId")
    detected_bpm: StrictJsonNumber | None = Field(default=None, alias="detectedBpm")


class RenderRequest(UtcFormattedModel):
    """Solicitação para processar e exportar um arquivo de áudio local via DSP."""

    source_path: str = Field(alias="sourcePath", min_length=1, max_length=1024)
    output_path: str = Field(alias="outputPath", min_length=1, max_length=1024)
    mode: JobMode = "manual"
    settings: AudioSettings
    output_format: DspOutputFormat = Field(default="wav", alias="outputFormat")
    preserve_metadata: bool = Field(default=True, alias="preserveMetadata")
    target_lufs: StrictJsonNumber = Field(default=-14.0, alias="targetLufs", ge=-24.0, le=-6.0)

    @field_validator("source_path", mode="before")
    @classmethod
    def _clean_source(cls, value: object) -> str:
        return _clean_non_empty_path(value, "sourcePath")

    @field_validator("output_path", mode="before")
    @classmethod
    def _clean_output(cls, value: object) -> str:
        return _clean_non_empty_path(value, "outputPath")


class RenderResponse(UtcFormattedModel):
    """Resumo técnico do arquivo exportado pelo motor DSP Python."""

    output_path: str = Field(alias="outputPath")
    output_format: DspOutputFormat = Field(alias="outputFormat")
    sample_rate: int = Field(alias="sampleRate")
    channels: int
    input_duration_seconds: float = Field(alias="inputDurationSeconds")
    output_duration_seconds: float = Field(alias="outputDurationSeconds")
    tail_seconds: float = Field(alias="tailSeconds")
    time_pitch_engine: TimePitchEngine = Field(alias="timePitchEngine")
    output_lufs: float | None = Field(alias="outputLufs")
    output_peak: float = Field(alias="outputPeak")
    clipped: bool
    analysis: AudioAnalysisResult
    effective_settings: AudioSettings = Field(alias="effectiveSettings")
    auto_recommendation: AutoBpmRecommendationSchema | None = Field(alias="autoRecommendation")
    metadata: AudioMetadata | None = None
    cover_art_preserved: bool = Field(default=False, alias="coverArtPreserved")
