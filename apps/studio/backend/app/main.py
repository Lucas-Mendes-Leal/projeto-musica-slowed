from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from app.config import get_settings
from app.db import create_engine_for_url, create_session_factory
from app.routers import dsp, health, jobs, presets, tracks


def create_app(
    database_url: str | None = None,
    presets_schema_dir: Path | None = None,
) -> FastAPI:
    """Cria a instância FastAPI configurada com SQLite local e rotas do Estúdio V3."""
    settings = get_settings()
    resolved_db_url = database_url or settings.database_url
    resolved_schema_dir = presets_schema_dir or settings.presets_schema_dir

    engine = create_engine_for_url(resolved_db_url)
    session_factory = create_session_factory(engine)

    @asynccontextmanager
    async def lifespan(fastapi_app: FastAPI):
        try:
            yield
        finally:
            fastapi_app.state.engine.dispose()

    application = FastAPI(
        title="SlowCore Studio API",
        version=settings.app_version,
        description="Backend local do SlowCore Studio (V3) — biblioteca, presets e fila DSP.",
        lifespan=lifespan,
    )
    application.state.engine = engine
    application.state.session_factory = session_factory
    application.state.presets_schema_dir = resolved_schema_dir
    application.state.app_version = settings.app_version
    application.state.ffmpeg_path = settings.ffmpeg_path
    application.state.ffprobe_path = settings.ffprobe_path
    application.state.default_target_lufs = settings.default_target_lufs

    application.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_origins,
        allow_credentials=False,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    application.include_router(health.router)
    application.include_router(presets.router)
    application.include_router(tracks.router)
    application.include_router(jobs.router)
    application.include_router(dsp.router)
    return application


app = create_app()
