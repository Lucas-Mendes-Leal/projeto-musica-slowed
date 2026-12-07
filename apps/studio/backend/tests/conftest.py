from collections.abc import Generator
from pathlib import Path

import pytest
from alembic.config import Config
from fastapi.testclient import TestClient

from alembic import command
from app.main import create_app

BACKEND_DIR = Path(__file__).resolve().parents[1]
REPO_ROOT = Path(__file__).resolve().parents[4]


def run_alembic(db_url: str, target: str = "head", *, downgrade: bool = False) -> None:
    """Executa uma migração Alembic real contra a URL SQLite informada."""
    alembic_cfg = Config(str(BACKEND_DIR / "alembic.ini"))
    alembic_cfg.set_main_option("script_location", str(BACKEND_DIR / "alembic"))
    alembic_cfg.set_main_option("sqlalchemy.url", db_url)
    if downgrade:
        command.downgrade(alembic_cfg, target)
    else:
        command.upgrade(alembic_cfg, target)


@pytest.fixture()
def migrated_db_url(tmp_path: Path) -> str:
    """Cria um SQLite temporário já migrado até o head do Alembic."""
    db_file = tmp_path / "test_studio.sqlite"
    db_url = f"sqlite:///{db_file.as_posix()}"
    run_alembic(db_url, "head")
    return db_url


@pytest.fixture()
def client(migrated_db_url: str) -> Generator[TestClient, None, None]:
    """Fornece TestClient isolado usando o SQLite temporário de cada teste."""
    fastapi_app = create_app(database_url=migrated_db_url)
    with TestClient(fastapi_app) as test_client:
        yield test_client
