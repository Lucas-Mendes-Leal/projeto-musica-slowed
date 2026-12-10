from typing import Literal

from pydantic import Field, field_validator

from app.schemas.audio_presets import ReverbRoomType
from app.schemas.dsp import DspOutputFormat
from app.schemas.studio import UtcFormattedModel

DemucsModelName = Literal["htdemucs", "htdemucs_ft", "htdemucs_6s"]
StyleCategory = Literal["produtor", "acustico", "eletronico", "urbano", "atmosferico"]
StyleEngine = Literal["acestep-1.5", "acestep-local", "stem-remix", "musicgen-melody"]
DevicePreference = Literal["auto", "cuda", "cpu"]


def _clean_optional_text(value: object) -> str | None:
    if value is None:
        return None
    if not isinstance(value, str):
        raise ValueError("Campo de texto opcional inválido.")
    trimmed = value.strip()
    return trimmed or None


class GpuCapabilitiesResponse(UtcFormattedModel):
    """Recursos locais de GPU, Demucs e motores de troca de estilo."""

    torch_available: bool = Field(alias="torchAvailable")
    cuda_available: bool = Field(alias="cudaAvailable")
    cuda_version: str | None = Field(default=None, alias="cudaVersion")
    device_name: str | None = Field(default=None, alias="deviceName")
    vram_total_mb: int | None = Field(default=None, alias="vramTotalMb")
    vram_free_mb: int | None = Field(default=None, alias="vramFreeMb")
    demucs_available: bool = Field(alias="demucsAvailable")
    musicgen_available: bool = Field(alias="musicgenAvailable")
    acestep_available: bool = Field(alias="acestepAvailable")
    acestep_diffusers_available: bool = Field(default=False, alias="acestepDiffusersAvailable")
    acestep_server_available: bool = Field(default=False, alias="acestepServerAvailable")
    acestep_model_id: str = Field(
        default="Runware/acestep-v15-turbo-diffusers",
        alias="acestepModelId",
    )
    recommended_device: Literal["cuda", "cpu"] = Field(alias="recommendedDevice")
    supported_models: list[DemucsModelName] = Field(alias="supportedModels")


class StemChannelSettings(UtcFormattedModel):
    """Ajustes individuais de cada faixa separada (voz, bateria, baixo, harmonia)."""

    gain_db: float = Field(default=0.0, alias="gainDb", ge=-24.0, le=12.0)
    mute: bool = False
    solo: bool = False
    reverb_room: ReverbRoomType = Field(default="none", alias="reverbRoom")
    reverb_wet: float = Field(default=0.0, alias="reverbWet", ge=0.0, le=0.9)
    low_pass_hz: float = Field(default=20000.0, alias="lowPassHz", ge=400.0, le=20000.0)
    high_pass_hz: float = Field(default=20.0, alias="highPassHz", ge=20.0, le=1200.0)
    saturation: float = Field(default=0.0, ge=0.0, le=1.0)
    stereo_width: float = Field(default=1.0, alias="stereoWidth", ge=0.0, le=1.6)


class StylePresetInfo(UtcFormattedModel):
    """Descrição de um estilo oficial de Troca de Estilo / Remix offline."""

    id: str
    name: str
    category: StyleCategory
    subtitle: str
    description: str
    instruments_summary: str = Field(alias="instrumentsSummary")
    recommended_engine: StyleEngine = Field(alias="recommendedEngine")
    default_speed: float = Field(alias="defaultSpeed")
    default_cover_strength: float = Field(default=0.78, alias="defaultCoverStrength")
    preserve_pitch: bool = Field(default=True, alias="preservePitch")
    sub_bass_boost_db: float = Field(default=2.0, alias="subBassBoostDb")
    drum_punch: float = Field(default=0.35, alias="drumPunch")
    channels: dict[str, StemChannelSettings] = Field(default_factory=dict)
    prompt_template: str = Field(alias="promptTemplate")
    suggested_bpm_hint: str = Field(alias="suggestedBpmHint")


class StemSeparateRequest(UtcFormattedModel):
    """Solicitação para separar voz e instrumentos localmente via Demucs."""

    track_id: str | None = Field(default=None, alias="trackId")
    source_path: str | None = Field(default=None, alias="sourcePath")
    model_name: DemucsModelName = Field(default="htdemucs", alias="modelName")
    device: DevicePreference = "auto"
    shifts: int = Field(default=1, ge=1, le=5)

    @field_validator("track_id", "source_path", mode="before")
    @classmethod
    def _clean_fields(cls, value: object) -> str | None:
        return _clean_optional_text(value)


class StemFileInfo(UtcFormattedModel):
    """Arquivo de stem individual salvo localmente em WAV 24-bit."""

    stem_name: str = Field(alias="stemName")
    label: str
    filename: str
    file_path: str = Field(alias="filePath")
    download_url: str = Field(alias="downloadUrl")
    preview_url: str = Field(alias="previewUrl")


class StemSeparationResponse(UtcFormattedModel):
    """Resultado completo de uma separação Demucs com telemetria real de GPU."""

    separation_id: str = Field(alias="separationId")
    track_id: str | None = Field(default=None, alias="trackId")
    title: str
    artist: str | None = None
    model_name: DemucsModelName = Field(alias="modelName")
    sample_rate: int = Field(alias="sampleRate")
    duration_seconds: float = Field(alias="durationSeconds")
    device_used: str = Field(alias="deviceUsed")
    elapsed_seconds: float = Field(alias="elapsedSeconds")
    peak_vram_mb: float | None = Field(default=None, alias="peakVramMb")
    stems: list[StemFileInfo]
    created_at: str = Field(alias="createdAt")


class StemMixRequest(UtcFormattedModel):
    """Parâmetros da mixagem Stem-Aware (Modo Produtor) sobre os stems separados."""

    separation_id: str = Field(alias="separationId", min_length=1, max_length=120)
    track_id: str | None = Field(default=None, alias="trackId")
    output_path: str | None = Field(default=None, alias="outputPath")
    output_format: DspOutputFormat = Field(default="mp3", alias="outputFormat")
    speed: float = Field(default=0.85, ge=0.5, le=1.5)
    preserve_pitch: bool = Field(default=False, alias="preservePitch")
    pitch_semitones: float = Field(default=0.0, alias="pitchSemitones", ge=-12.0, le=12.0)
    sub_bass_boost_db: float = Field(default=3.0, alias="subBassBoostDb", ge=-6.0, le=9.0)
    drum_punch: float = Field(default=0.35, alias="drumPunch", ge=0.0, le=1.0)
    target_lufs: float = Field(default=-14.0, alias="targetLufs", ge=-24.0, le=-6.0)
    preserve_metadata: bool = Field(default=True, alias="preserveMetadata")
    channels: dict[str, StemChannelSettings] = Field(default_factory=dict)

    @field_validator("track_id", "output_path", mode="before")
    @classmethod
    def _clean_optional(cls, value: object) -> str | None:
        return _clean_optional_text(value)


class ProducerRenderResponse(UtcFormattedModel):
    """Resultado da mixagem Stem-Aware pronta para ouvir ou enviar ao Vídeo YouTube."""

    output_path: str = Field(alias="outputPath")
    output_filename: str = Field(alias="outputFilename")
    output_format: DspOutputFormat = Field(alias="outputFormat")
    preview_url: str = Field(alias="previewUrl")
    download_url: str = Field(alias="downloadUrl")
    job_id: str | None = Field(default=None, alias="jobId")
    duration_seconds: float = Field(alias="durationSeconds")
    output_lufs: float | None = Field(default=None, alias="outputLufs")
    output_peak: float = Field(alias="outputPeak")
    clipped: bool
    elapsed_seconds: float = Field(alias="elapsedSeconds")


class StyleTransferRequest(UtcFormattedModel):
    """Solicitação de Troca de Estilo / Remix Offline na GPU local."""

    track_id: str | None = Field(default=None, alias="trackId")
    separation_id: str | None = Field(default=None, alias="separationId")
    source_path: str | None = Field(default=None, alias="sourcePath")
    style_id: str = Field(default="jazz-lounge", alias="styleId", min_length=1, max_length=64)
    engine: StyleEngine = "acestep-1.5"
    custom_prompt: str | None = Field(default=None, alias="customPrompt", max_length=400)
    lyrics: str | None = Field(default=None, max_length=2000)
    keep_original_vocals: bool = Field(default=True, alias="keepOriginalVocals")
    vocal_free_guide: bool = Field(default=False, alias="vocalFreeGuide")
    vocal_blend: float = Field(default=0.85, alias="vocalBlend", ge=0.0, le=1.5)
    start_offset_seconds: float = Field(default=0.0, alias="startOffsetSeconds", ge=0.0, le=600.0)
    max_duration_seconds: float = Field(default=30.0, alias="maxDurationSeconds", ge=5.0, le=600.0)
    cover_strength: float = Field(default=0.78, alias="coverStrength", ge=0.0, le=1.0)
    inference_steps: int = Field(default=8, alias="inferenceSteps", ge=4, le=50)
    bpm: int | None = Field(default=None, ge=40, le=240)
    keyscale: str | None = Field(default=None, max_length=32)
    guidance_scale: float = Field(default=3.5, alias="guidanceScale", ge=1.0, le=8.0)
    output_format: DspOutputFormat = Field(default="mp3", alias="outputFormat")
    target_lufs: float = Field(default=-14.0, alias="targetLufs", ge=-24.0, le=-6.0)
    output_path: str | None = Field(default=None, alias="outputPath")
    device: DevicePreference = "auto"

    @field_validator(
        "track_id",
        "separation_id",
        "source_path",
        "custom_prompt",
        "lyrics",
        "keyscale",
        "output_path",
        mode="before",
    )
    @classmethod
    def _clean_fields(cls, value: object) -> str | None:
        return _clean_optional_text(value)


class StyleTransferResponse(UtcFormattedModel):
    """Resumo do remix ou troca de estilo gerado localmente."""

    style_id: str = Field(alias="styleId")
    style_name: str = Field(alias="styleName")
    engine_used: StyleEngine = Field(alias="engineUsed")
    prompt_used: str = Field(alias="promptUsed")
    separation_id: str = Field(alias="separationId")
    output_path: str = Field(alias="outputPath")
    output_filename: str = Field(alias="outputFilename")
    output_format: DspOutputFormat = Field(alias="outputFormat")
    preview_url: str = Field(alias="previewUrl")
    download_url: str = Field(alias="downloadUrl")
    job_id: str | None = Field(default=None, alias="jobId")
    duration_seconds: float = Field(alias="durationSeconds")
    output_lufs: float | None = Field(default=None, alias="outputLufs")
    output_peak: float = Field(alias="outputPeak")
    clipped: bool
    detected_keyscale: str | None = Field(default=None, alias="detectedKeyscale")
    resolved_bpm: int | None = Field(default=None, alias="resolvedBpm")
    device_used: str = Field(alias="deviceUsed")
    elapsed_seconds: float = Field(alias="elapsedSeconds")
    peak_vram_mb: float | None = Field(default=None, alias="peakVramMb")


class LofiFitRequest(UtcFormattedModel):
    """Pede a estimativa de aptidão para Lo-Fi de uma separação já feita."""

    separation_id: str = Field(alias="separationId", min_length=1, max_length=120)


class LofiFitResponse(UtcFormattedModel):
    """Aviso (nunca bloqueio) de quão bem a música tende a ficar em Lo-Fi, com os motivos."""

    level: Literal["boa", "media", "dificil", "instrumental"]
    label: str
    reasons: list[str]
    vocal_upper_mid_share: float | None = Field(default=None, alias="vocalUpperMidShare")
    onsets_per_second: float | None = Field(default=None, alias="onsetsPerSecond")
    vocal_level_db: float | None = Field(default=None, alias="vocalLevelDb")
    analyzed_seconds: float = Field(alias="analyzedSeconds")
