from typing import Literal

from pydantic import Field

from app.schemas.studio import UtcFormattedModel


class LyricsTranscriberStatus(UtcFormattedModel):
    """Se o Estúdio consegue gerar letra com IA neste computador."""

    available: bool
    model_name: str = Field(alias="modelName")
    device: str


class LyricsTranscriptionResponse(UtcFormattedModel):
    """Letra com tempo (LRC) gerada pela IA local; sempre marcada como gerada por IA."""

    mode: Literal["aligned", "transcribed"]
    language: str | None = None
    synced_lyrics: str = Field(alias="syncedLyrics")
    line_count: int = Field(alias="lineCount")
    elapsed_seconds: float = Field(alias="elapsedSeconds")
    ai_generated: bool = Field(default=True, alias="aiGenerated")
    warnings: list[str] = Field(default_factory=list)
