from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

REPO_ROOT = Path(__file__).resolve().parents[4]
DEFAULT_DATABASE_PATH = REPO_ROOT / "data" / "studio.sqlite"
DEFAULT_PRESETS_SCHEMA_DIR = REPO_ROOT / "packages" / "audio-presets" / "schema"
DEFAULT_UPLOADS_DIR = REPO_ROOT / "data" / "uploads"
DEFAULT_OUTPUTS_DIR = REPO_ROOT / "data" / "outputs"
DEFAULT_STEMS_DIR = REPO_ROOT / "data" / "stems"
DEFAULT_FRONTEND_DIST_DIR = REPO_ROOT / "apps" / "studio" / "frontend" / "dist"
# Etapa 6.6: loops de chuva CC0 (mesmos da extensão, fonte única)
DEFAULT_TEXTURES_DIR = REPO_ROOT / "apps" / "extension" / "public" / "textures"


def default_sqlite_url() -> str:
    """Retorna a URL padrão do banco SQLite local dentro de data/."""
    return f"sqlite:///{DEFAULT_DATABASE_PATH.as_posix()}"


def ensure_sqlite_parent_dir(database_url: str) -> None:
    """Garante que a pasta pai do arquivo SQLite exista antes da conexão."""
    if not database_url.startswith("sqlite:///"):
        return
    raw_path = database_url.removeprefix("sqlite:///")
    if not raw_path or raw_path == ":memory:" or raw_path.startswith("file:"):
        return
    Path(raw_path).parent.mkdir(parents=True, exist_ok=True)


class Settings(BaseSettings):
    """Configurações locais do backend FastAPI."""

    model_config = SettingsConfigDict(env_prefix="SLOWCORE_", extra="ignore")

    database_url: str = default_sqlite_url()
    presets_schema_dir: Path = DEFAULT_PRESETS_SCHEMA_DIR
    uploads_dir: Path = DEFAULT_UPLOADS_DIR
    outputs_dir: Path = DEFAULT_OUTPUTS_DIR
    stems_dir: Path = DEFAULT_STEMS_DIR
    frontend_dist_dir: Path = DEFAULT_FRONTEND_DIST_DIR
    cors_origins: list[str] = [
        "http://localhost:5173",
        "http://127.0.0.1:5173",
        "http://localhost:4173",
        "http://127.0.0.1:4173",
        "http://localhost:8765",
        "http://127.0.0.1:8765",
    ]
    app_version: str = "0.5.0"
    ffmpeg_path: str | None = None
    ffprobe_path: str | None = None
    default_target_lufs: float = -14.0
    acestep_api_url: str = "http://127.0.0.1:8001"
    acestep_model_id: str = "Runware/acestep-v15-turbo-diffusers"


def get_settings() -> Settings:
    """Lê as configurações atuais a partir do ambiente."""
    return Settings()
