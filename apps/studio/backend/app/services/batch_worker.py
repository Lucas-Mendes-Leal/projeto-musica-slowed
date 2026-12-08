import asyncio
import threading
from dataclasses import dataclass
from pathlib import Path
from typing import cast

from sqlalchemy import select
from sqlalchemy.orm import Session, sessionmaker

from app.dsp.metadata import build_safe_output_filename
from app.dsp.pipeline import JobCancelledError, process_audio_file
from app.models import ProcessingJob, Track, utcnow
from app.schemas.audio_presets import AudioSettings
from app.schemas.dsp import DspOutputFormat
from app.schemas.studio import JobMode


@dataclass(frozen=True, slots=True)
class BatchTask:
    """Item enfileirado para execução assíncrona no worker local."""

    job_id: str
    preserve_metadata: bool = True
    target_lufs: float = -14.0


class BatchJobWorker:
    """Fila local assíncrona que processa jobs do SQLite sequencialmente em segundo plano."""

    def __init__(
        self,
        session_factory: sessionmaker[Session],
        *,
        presets_schema_dir: Path | None = None,
        ffmpeg_path: str | None = None,
        ffprobe_path: str | None = None,
        outputs_dir: Path | None = None,
    ) -> None:
        self._session_factory = session_factory
        self._presets_schema_dir = presets_schema_dir
        self._ffmpeg_path = ffmpeg_path
        self._ffprobe_path = ffprobe_path
        self._outputs_dir = outputs_dir
        self._loop: asyncio.AbstractEventLoop | None = None
        self._queue: asyncio.Queue[BatchTask | None] | None = None
        self._worker_task: asyncio.Task[None] | None = None
        self._cancelled_lock = threading.Lock()
        self._cancelled_ids: set[str] = set()

    async def start(self) -> None:
        """Inicia o consumidor assíncrono dentro do event loop da aplicação."""
        if self._worker_task is not None and not self._worker_task.done():
            return
        self._loop = asyncio.get_running_loop()
        self._queue = asyncio.Queue()
        self._worker_task = asyncio.create_task(self._run_loop())

    async def stop(self) -> None:
        """Encerra ordenadamente o consumidor aguardando a tarefa atual terminar."""
        if self._worker_task is None or self._queue is None:
            return
        await self._queue.put(None)
        await self._worker_task
        self._worker_task = None
        self._queue = None
        self._loop = None

    def request_cancel(self, job_id: str) -> None:
        """Registra cancelamento cooperativo para impedir ou interromper um job."""
        with self._cancelled_lock:
            self._cancelled_ids.add(job_id)

    def is_cancelled(self, job_id: str) -> bool:
        """Verifica em memória se o job recebeu pedido de cancelamento."""
        with self._cancelled_lock:
            return job_id in self._cancelled_ids

    def enqueue(
        self,
        job_id: str,
        *,
        preserve_metadata: bool = True,
        target_lufs: float = -14.0,
    ) -> None:
        """Enfileira um job com segurança a partir de threads síncronas ou rotas async."""
        if self._queue is None or self._loop is None:
            raise RuntimeError("Worker de fila em lote ainda não foi iniciado.")
        task = BatchTask(
            job_id=job_id,
            preserve_metadata=preserve_metadata,
            target_lufs=target_lufs,
        )
        running_loop: asyncio.AbstractEventLoop | None = None
        try:
            running_loop = asyncio.get_running_loop()
        except RuntimeError:
            running_loop = None

        if running_loop is self._loop:
            self._queue.put_nowait(task)
        else:
            self._loop.call_soon_threadsafe(self._queue.put_nowait, task)

    async def _run_loop(self) -> None:
        assert self._queue is not None
        while True:
            item = await self._queue.get()
            try:
                if item is None:
                    return
                await asyncio.to_thread(self._process_single_job, item)
            finally:
                self._queue.task_done()

    def _is_job_cancelled(self, db: Session, job_id: str) -> bool:
        if self.is_cancelled(job_id):
            return True
        status_in_db = db.scalar(
            select(ProcessingJob.status).where(ProcessingJob.id == job_id)
        )
        return status_in_db == "cancelled"

    def _process_single_job(self, task: BatchTask) -> None:
        output_file: Path | None = None
        with self._session_factory() as db:
            job = db.get(ProcessingJob, task.job_id)
            if job is None or self._is_job_cancelled(db, task.job_id):
                return

            track = db.get(Track, job.track_id)
            if track is None:
                job.status = "failed"
                job.error_message = "Faixa associada não encontrada na biblioteca local."
                job.updated_at = utcnow()
                db.commit()
                return

            source_path = Path(track.source_path)
            settings = AudioSettings.model_validate_json(job.settings_json)
            output_format = cast(DspOutputFormat, job.output_format)
            mode = cast(JobMode, job.mode)

            if job.output_path:
                output_file = Path(job.output_path)
            else:
                filename = build_safe_output_filename(
                    source_path,
                    job.preset_id,
                    output_format,
                )
                target_dir = self._outputs_dir or source_path.parent
                target_dir.mkdir(parents=True, exist_ok=True)
                output_file = target_dir / filename

            job.status = "running"
            job.progress = max(job.progress, 5)
            job.error_message = None
            job.updated_at = utcnow()
            db.commit()

            def _update_progress(percent: int) -> None:
                current = db.get(ProcessingJob, task.job_id)
                if current is None or current.status == "cancelled":
                    return
                if percent > current.progress:
                    current.progress = min(99, percent)
                    current.updated_at = utcnow()
                    db.commit()

            try:
                result = process_audio_file(
                    source_path=source_path,
                    output_path=output_file,
                    settings=settings,
                    output_format=output_format,
                    mode=mode,
                    preserve_metadata=task.preserve_metadata,
                    target_lufs=task.target_lufs,
                    schema_dir=self._presets_schema_dir,
                    ffmpeg_bin=self._ffmpeg_path,
                    ffprobe_bin=self._ffprobe_path,
                    progress_callback=_update_progress,
                    cancel_check=lambda: self._is_job_cancelled(db, task.job_id),
                )

                if self._is_job_cancelled(db, task.job_id):
                    raise JobCancelledError("Job cancelado após processamento.")

                if result.analysis.detected_bpm is not None:
                    track.detected_bpm = result.analysis.detected_bpm
                    track.updated_at = utcnow()

                job.status = "completed"
                job.progress = 100
                job.output_path = result.output_path
                job.error_message = None
                job.updated_at = utcnow()
                db.commit()
            except JobCancelledError:
                db.rollback()
                if output_file is not None and output_file.is_file():
                    output_file.unlink(missing_ok=True)
                cancelled_job = db.get(ProcessingJob, task.job_id)
                if cancelled_job is not None:
                    cancelled_job.status = "cancelled"
                    cancelled_job.updated_at = utcnow()
                    db.commit()
            except Exception as exc:
                db.rollback()
                failed_job = db.get(ProcessingJob, task.job_id)
                if failed_job is not None:
                    failed_job.status = "failed"
                    failed_job.error_message = str(exc)[:1800] or "Falha inesperada no lote."
                    failed_job.updated_at = utcnow()
                    db.commit()
