from pathlib import Path

from fastapi.testclient import TestClient
from jsonschema import Draft202012Validator, FormatChecker
from sqlalchemy import create_engine, inspect

from app.schemas.audio_presets import OFFICIAL_PRESET_IDS
from tests.conftest import REPO_ROOT, run_alembic
from tests.test_schema_parity import _load_json_schema, _make_sample_envelope, _make_sample_settings


def test_alembic_upgrade_and_downgrade_cycle(tmp_path: Path) -> None:
    db_file = tmp_path / "nested" / "cycle.sqlite"
    db_url = f"sqlite:///{db_file.as_posix()}"

    run_alembic(db_url, "head")
    engine = create_engine(db_url)
    try:
        tables_after_up = set(inspect(engine).get_table_names())
        assert {"tracks", "custom_presets", "processing_jobs", "alembic_version"} <= tables_after_up
    finally:
        engine.dispose()

    run_alembic(db_url, "base", downgrade=True)
    engine = create_engine(db_url)
    try:
        tables_after_down = set(inspect(engine).get_table_names())
        assert "tracks" not in tables_after_down
        assert "custom_presets" not in tables_after_down
        assert "processing_jobs" not in tables_after_down
    finally:
        engine.dispose()

    run_alembic(db_url, "head")
    engine = create_engine(db_url)
    try:
        inspector = inspect(engine)
        tables_reapplied = set(inspector.get_table_names())
        assert {"tracks", "custom_presets", "processing_jobs"} <= tables_reapplied
        track_cols = {col["name"] for col in inspector.get_columns("tracks")}
        job_cols = {col["name"] for col in inspector.get_columns("processing_jobs")}
        preset_cols = {col["name"] for col in inspector.get_columns("custom_presets")}
        assert {"album", "has_cover_art"} <= track_cols
        assert "batch_id" in job_cols
        assert "family" in preset_cols
    finally:
        engine.dispose()


def test_health_and_official_presets_endpoints(client: TestClient) -> None:
    health_resp = client.get("/api/health")
    assert health_resp.status_code == 200
    assert health_resp.json() == {
        "status": "ok",
        "version": "0.6.0",
        "databaseReady": True,
        "officialPresetsCount": 19,
    }

    official_resp = client.get("/api/presets/official")
    assert official_resp.status_code == 200
    official = official_resp.json()
    assert len(official) == 19
    assert [item["id"] for item in official] == list(OFFICIAL_PRESET_IDS)


def test_custom_presets_crud_import_and_export_parity(client: TestClient) -> None:
    empty_export = client.get("/api/presets/export")
    assert empty_export.status_code == 404

    create_resp = client.post(
        "/api/presets/custom",
        json={
            "id": "custom-lofi-noite",
            "name": "Lo-Fi Madrugada",
            "family": "atmospheric",
            "settings": _make_sample_settings(presetId="custom", saturation=0.35),
        },
    )
    assert create_resp.status_code == 201
    created = create_resp.json()
    assert created["id"] == "custom-lofi-noite"
    assert created["family"] == "atmospheric"
    assert created["settings"]["saturation"] == 0.35

    update_resp = client.put(
        "/api/presets/custom/custom-lofi-noite",
        json={
            "name": "Slowed Madrugada",
            "family": "slowed",
            "settings": _make_sample_settings(presetId="custom", speed=0.83, saturation=0.25),
        },
    )
    assert update_resp.status_code == 200
    updated = update_resp.json()
    assert updated["name"] == "Slowed Madrugada"
    assert updated["family"] == "slowed"
    assert updated["settings"]["speed"] == 0.83

    missing_update = client.put(
        "/api/presets/custom/inexistente",
        json={
            "name": "Teste",
            "settings": _make_sample_settings(presetId="custom"),
        },
    )
    assert missing_update.status_code == 404

    conflict_resp = client.post(
        "/api/presets/custom",
        json={
            "id": "custom-lofi-noite",
            "name": "Duplicado",
            "settings": _make_sample_settings(presetId="custom"),
        },
    )
    assert conflict_resp.status_code == 409

    envelope = _make_sample_envelope(id="custom-lofi-noite", name="Lo-Fi Atualizado")
    envelope["presets"].append(
        {
            "id": "novo-nightcore-suave",
            "name": "Nightcore Suave",
            "createdAt": "2026-12-07T20:01:00.000Z",
            "settings": _make_sample_settings(presetId="custom", speed=1.24, reverbWet=0.06),
        }
    )

    import_resp = client.post("/api/presets/import", json=envelope)
    assert import_resp.status_code == 200
    imported = import_resp.json()
    assert imported["importedCount"] == 2
    assert imported["createdCount"] == 1
    assert imported["updatedCount"] == 1

    export_resp = client.get("/api/presets/export")
    assert export_resp.status_code == 200
    exported_payload = export_resp.json()

    validator = Draft202012Validator(_load_json_schema(), format_checker=FormatChecker())
    assert list(validator.iter_errors(exported_payload)) == []
    assert {item["name"] for item in exported_payload["presets"]} == {
        "Lo-Fi Atualizado",
        "Nightcore Suave",
    }

    del_resp = client.delete("/api/presets/custom/novo-nightcore-suave")
    assert del_resp.status_code == 204
    assert client.get("/api/presets/custom/novo-nightcore-suave").status_code == 404


def test_tracks_jobs_lifecycle_and_sqlite_cascade_delete(client: TestClient) -> None:
    missing_track_job = client.post(
        "/api/jobs",
        json={
            "trackId": "faixa-inexistente",
            "mode": "auto",
            "settings": _make_sample_settings(),
            "outputFormat": "wav",
        },
    )
    assert missing_track_job.status_code == 404

    fake_audio_path = (REPO_ROOT / "data" / "mock-musica-sintetica.wav").as_posix()
    track_resp = client.post(
        "/api/tracks",
        json={
            "title": "Synthwave Teste",
            "artist": "SlowCore Lab",
            "originalFilename": "synthwave-teste.wav",
            "sourcePath": fake_audio_path,
            "durationSeconds": 182.5,
            "sampleRate": 44100,
            "channels": 2,
            "detectedBpm": 118.0,
        },
    )
    assert track_resp.status_code == 201
    track = track_resp.json()
    track_id = track["id"]
    assert track["detectedBpm"] == 118.0

    job_resp = client.post(
        "/api/jobs",
        json={
            "trackId": track_id,
            "mode": "auto",
            "settings": _make_sample_settings(presetId="slowed-reverb"),
            "outputFormat": "flac",
        },
    )
    assert job_resp.status_code == 201
    job = job_resp.json()
    job_id = job["id"]
    assert job["status"] == "pending"
    assert job["presetId"] == "slowed-reverb"
    assert job["outputFormat"] == "flac"

    filtered_jobs = client.get(f"/api/jobs?status=pending&track_id={track_id}")
    assert filtered_jobs.status_code == 200
    assert len(filtered_jobs.json()) == 1

    patch_resp = client.patch(
        f"/api/jobs/{job_id}",
        json={"status": "running", "progress": 45},
    )
    assert patch_resp.status_code == 200
    assert patch_resp.json()["status"] == "running"
    assert patch_resp.json()["progress"] == 45

    cancel_resp = client.post(f"/api/jobs/{job_id}/cancel")
    assert cancel_resp.status_code == 200
    assert cancel_resp.json()["status"] == "cancelled"

    second_cancel = client.post(f"/api/jobs/{job_id}/cancel")
    assert second_cancel.status_code == 409

    # Cria um segundo job e confirma cascade delete via PRAGMA foreign_keys=ON no SQLite
    job2_resp = client.post(
        "/api/jobs",
        json={
            "trackId": track_id,
            "mode": "manual",
            "settings": _make_sample_settings(presetId="nightcore", speed=1.28),
            "outputFormat": "wav",
        },
    )
    assert job2_resp.status_code == 201

    del_track_resp = client.delete(f"/api/tracks/{track_id}")
    assert del_track_resp.status_code == 204
    assert client.get(f"/api/tracks/{track_id}").status_code == 404
    assert client.get(f"/api/jobs/{job_id}").status_code == 404
    assert client.get("/api/jobs").json() == []
