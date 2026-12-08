from pydantic import Field, field_validator

from app.schemas.audio_presets import AudioSettings, StrictJsonNumber
from app.schemas.dsp import AudioMetadata, DspOutputFormat, _clean_non_empty_path
from app.schemas.studio import JobMode, JobRead, UtcFormattedModel


class BatchScanRequest(UtcFormattedModel):
    """Solicitação para escanear uma pasta local em busca de músicas compatíveis."""

    source_dir: str = Field(alias="sourceDir", min_length=1, max_length=1024)
    recursive: bool = False

    @field_validator("source_dir", mode="before")
    @classmethod
    def _clean_source_dir(cls, value: object) -> str:
        return _clean_non_empty_path(value, "sourceDir")


class ScannedAudioFile(UtcFormattedModel):
    """Resumo de um arquivo encontrado no escaneamento da pasta local."""

    filename: str
    source_path: str = Field(alias="sourcePath")
    extension: str
    duration_seconds: float | None = Field(alias="durationSeconds")
    sample_rate: int | None = Field(alias="sampleRate")
    channels: int | None
    metadata: AudioMetadata


class BatchScanResponse(UtcFormattedModel):
    """Resultado do escaneamento de uma pasta local antes do processamento."""

    source_dir: str = Field(alias="sourceDir")
    recursive: bool
    total_files: int = Field(alias="totalFiles")
    files: list[ScannedAudioFile]


class BatchCreateRequest(UtcFormattedModel):
    """Solicitação para enfileirar todas as músicas de uma pasta no motor DSP."""

    source_dir: str = Field(alias="sourceDir", min_length=1, max_length=1024)
    output_dir: str = Field(alias="outputDir", min_length=1, max_length=1024)
    recursive: bool = False
    mode: JobMode = "auto"
    settings: AudioSettings
    output_format: DspOutputFormat = Field(default="mp3", alias="outputFormat")
    preserve_metadata: bool = Field(default=True, alias="preserveMetadata")
    target_lufs: StrictJsonNumber = Field(default=-14.0, alias="targetLufs", ge=-24.0, le=-6.0)
    start_immediately: bool = Field(default=True, alias="startImmediately")

    @field_validator("source_dir", mode="before")
    @classmethod
    def _clean_source_dir(cls, value: object) -> str:
        return _clean_non_empty_path(value, "sourceDir")

    @field_validator("output_dir", mode="before")
    @classmethod
    def _clean_output_dir(cls, value: object) -> str:
        return _clean_non_empty_path(value, "outputDir")


class BatchStatusResponse(UtcFormattedModel):
    """Estado consolidado e progresso de todos os jobs de um lote."""

    batch_id: str = Field(alias="batchId")
    total: int
    pending: int
    running: int
    completed: int
    failed: int
    cancelled: int
    overall_progress: int = Field(alias="overallProgress")
    is_done: bool = Field(alias="isDone")
    jobs: list[JobRead]


class BatchCreateResponse(BatchStatusResponse):
    """Resposta ao criar um novo lote de processamento em pasta."""

    source_dir: str = Field(alias="sourceDir")
    output_dir: str = Field(alias="outputDir")
