import importlib.util
import time
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from app.main import create_app
from tests.conftest import REPO_ROOT, run_alembic
from tests.test_dsp_pipeline import _make_beat_track_wav, _preset_settings


def _load_start_app():
    spec = importlib.util.spec_from_file_location("start_app", REPO_ROOT / "start_app.py")
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def test_upload_waveform_and_audio_streaming_isolated_dirs(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    uploads_dir = tmp_path / "uploads"
    outputs_dir = tmp_path / "outputs"
    db_file = tmp_path / "media.sqlite"
    db_url = f"sqlite:///{db_file.as_posix()}"

    monkeypatch.setenv("SLOWCORE_UPLOADS_DIR", str(uploads_dir))
    monkeypatch.setenv("SLOWCORE_OUTPUTS_DIR", str(outputs_dir))
    run_alembic(db_url, "head")

    source_beat = _make_beat_track_wav(tmp_path / "beat-upload.wav", bpm=120.0, duration=4.0)
    app = create_app(database_url=db_url)

    with TestClient(app) as client:
        bad_resp = client.post(
            "/api/tracks/upload",
            files={"file": ("nota.txt", b"nao e audio", "text/plain")},
        )
        assert bad_resp.status_code == 422

        with source_beat.open("rb") as handle:
            upload_resp = client.post(
                "/api/tracks/upload",
                files={"file": ("beat-upload.wav", handle, "audio/wav")},
            )
        assert upload_resp.status_code == 201
        track = upload_resp.json()
        track_id = track["id"]
        assert track["originalFilename"] == "beat-upload.wav"
        assert Path(track["sourcePath"]).parent == uploads_dir
        assert Path(track["sourcePath"]).is_file()
        assert track["detectedBpm"] is not None
        assert 115.0 <= track["detectedBpm"] <= 125.0

        wf_resp = client.get(f"/api/tracks/{track_id}/waveform?bars=64")
        assert wf_resp.status_code == 200
        wf = wf_resp.json()
        assert len(wf["bars"]) == 64
        assert max(wf["bars"]) == pytest.approx(1.0, abs=0.02)
        assert min(wf["bars"]) >= 0.0

        stream_resp = client.get(f"/api/tracks/{track_id}/audio")
        assert stream_resp.status_code == 200
        assert stream_resp.headers["content-type"].startswith("audio/")

        dl_resp = client.get(f"/api/tracks/{track_id}/audio?download=1")
        assert dl_resp.status_code == 200
        assert "attachment" in dl_resp.headers["content-disposition"]

        job_resp = client.post(
            "/api/jobs",
            json={
                "trackId": track_id,
                "mode": "manual",
                "presetId": "sped-up",
                "settings": _preset_settings("sped-up").model_dump(by_alias=True),
                "outputFormat": "wav",
            },
        )
        assert job_resp.status_code == 201
        job_id = job_resp.json()["id"]

        run_resp = client.post(f"/api/jobs/{job_id}/run")
        assert run_resp.status_code == 202

        deadline = time.monotonic() + 20.0
        job_data = run_resp.json()
        while time.monotonic() < deadline:
            job_data = client.get(f"/api/jobs/{job_id}").json()
            if job_data["status"] in ("completed", "failed"):
                break
            time.sleep(0.1)

        assert job_data["status"] == "completed"
        assert Path(job_data["outputPath"]).parent == outputs_dir
        assert Path(job_data["outputPath"]).is_file()

        job_audio_resp = client.get(f"/api/jobs/{job_id}/audio?download=1")
        assert job_audio_resp.status_code == 200
        assert "attachment" in job_audio_resp.headers["content-disposition"]

        missing_audio = client.get("/api/jobs/inexistente/audio")
        assert missing_audio.status_code == 404


def test_start_app_helpers_backup_and_check_only(tmp_path: Path) -> None:
    import socket

    start_app = _load_start_app()
    port = start_app.find_free_port(0)
    assert port > 0

    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as occupied:
        occupied.bind(("127.0.0.1", 0))
        occupied.listen(1)
        busy_port = int(occupied.getsockname()[1])
        fallback_port = start_app.find_free_port(busy_port)
        assert fallback_port > 0
        assert fallback_port != busy_port

    args = start_app.parse_args(["--mode", "dev", "--backend-port", "9001", "--no-browser"])
    assert args.mode == "dev"
    assert args.backend_port == 9001
    assert args.no_browser is True

    dist_dir = tmp_path / "dist"
    assert start_app.resolve_launch_mode("auto", dist_dir) == "dev"
    dist_dir.mkdir()
    (dist_dir / "index.html").write_text("<html></html>", encoding="utf-8")
    assert start_app.resolve_launch_mode("auto", dist_dir) == "prod"

    db_file = tmp_path / "studio.sqlite"
    backup_dir = tmp_path / "backups"
    assert start_app.backup_sqlite_if_exists(db_file, backup_dir) is None

    db_file.write_bytes(b"sqlite-mock-content-v1")
    b1 = start_app.backup_sqlite_if_exists(db_file, backup_dir, keep_last=2)
    time.sleep(0.02)
    b2 = start_app.backup_sqlite_if_exists(db_file, backup_dir, keep_last=2)
    time.sleep(0.02)
    b3 = start_app.backup_sqlite_if_exists(db_file, backup_dir, keep_last=2)
    assert b1 is not None and b2 is not None and b3 is not None
    assert len(list(backup_dir.glob("studio-backup-*.sqlite"))) == 2

    assert (REPO_ROOT / "start_app.py").is_file()
    assert start_app.main(["--check-only"]) == 0


def test_start_app_reuse_running_opens_browser_without_restarting(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    start_app = _load_start_app()
    args = start_app.parse_args(["--reuse-running"])
    assert args.reuse_running is True

    opened_urls: list[str] = []
    monkeypatch.setattr(start_app, "is_studio_healthy", lambda url, timeout_seconds=0.8: True)
    monkeypatch.setattr(start_app.webbrowser, "open", lambda url: opened_urls.append(url) or True)

    def _unexpected_call(*_args, **_kwargs):
        raise AssertionError("Não deve rodar migração nem uvicorn ao reutilizar instância ativa.")

    monkeypatch.setattr(start_app, "run_migrations", _unexpected_call)
    exit_code = start_app.main(["--reuse-running", "--backend-port", "8765"])
    assert exit_code == 0
    assert opened_urls == ["http://127.0.0.1:8765"]
