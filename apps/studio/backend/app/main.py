from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles

from app.config import get_settings
from app.db import create_engine_for_url, create_session_factory
from app.routers import batch, dsp, health, jobs, lyrics, presets, producer, tracks, video
from app.services.batch_worker import BatchJobWorker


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
    job_worker = BatchJobWorker(
        session_factory=session_factory,
        presets_schema_dir=resolved_schema_dir,
        ffmpeg_path=settings.ffmpeg_path,
        ffprobe_path=settings.ffprobe_path,
        outputs_dir=settings.outputs_dir,
    )

    @asynccontextmanager
    async def lifespan(fastapi_app: FastAPI):
        await fastapi_app.state.job_worker.start()
        try:
            yield
        finally:
            await fastapi_app.state.job_worker.stop()
            fastapi_app.state.engine.dispose()

    application = FastAPI(
        title="SlowCore Studio API",
        version=settings.app_version,
        description="Backend local do SlowCore Studio (V3) — biblioteca, presets e fila DSP.",
        lifespan=lifespan,
    )
    application.state.engine = engine
    application.state.session_factory = session_factory
    application.state.job_worker = job_worker
    application.state.presets_schema_dir = resolved_schema_dir
    application.state.app_version = settings.app_version
    application.state.ffmpeg_path = settings.ffmpeg_path
    application.state.ffprobe_path = settings.ffprobe_path
    application.state.default_target_lufs = settings.default_target_lufs
    application.state.uploads_dir = settings.uploads_dir
    application.state.outputs_dir = settings.outputs_dir
    application.state.stems_dir = settings.stems_dir
    application.state.acestep_api_url = settings.acestep_api_url
    application.state.acestep_model_id = settings.acestep_model_id
    application.state.frontend_dist_dir = settings.frontend_dist_dir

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
    application.include_router(batch.router)
    application.include_router(video.router)
    application.include_router(producer.router)
    application.include_router(lyrics.router)

    frontend_index = settings.frontend_dist_dir / "index.html"
    if frontend_index.is_file():
        assets_dir = settings.frontend_dist_dir / "assets"
        if assets_dir.is_dir():
            application.mount("/assets", StaticFiles(directory=assets_dir), name="studio-assets")

        @application.get("/", include_in_schema=False)
        def serve_studio_index() -> FileResponse:
            return FileResponse(frontend_index)

    return application


app = create_app()
