from pathlib import Path
from typing import Annotated

from fastapi import APIRouter, Depends, Request
from sqlalchemy import text
from sqlalchemy.orm import Session

from app.db import get_db
from app.schemas.audio_presets import load_official_presets
from app.schemas.studio import HealthResponse

router = APIRouter(prefix="/api", tags=["health"])
DbSession = Annotated[Session, Depends(get_db)]


@router.get("/health", response_model=HealthResponse)
def health_check(request: Request, db: DbSession) -> HealthResponse:
    """Confirma que a API local e o SQLite estão operacionais."""
    db.execute(text("SELECT 1"))
    schema_dir: Path = request.app.state.presets_schema_dir
    official_presets = load_official_presets(schema_dir)
    return HealthResponse(
        status="ok",
        version=request.app.state.app_version,
        databaseReady=True,
        officialPresetsCount=len(official_presets),
    )
