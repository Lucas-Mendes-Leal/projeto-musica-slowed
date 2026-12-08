import json
from pathlib import Path

import numpy as np
import pytest
from fastapi.testclient import TestClient

from app.ai.stem_separator import separate_audio_to_stems
from app.ai.style_transfer import run_style_transfer
from app.main import create_app
from tests.conftest import REPO_ROOT, run_alembic
from tests.test_dsp_pipeline import _make_beat_track_wav


def _fake_separator(
    audio: np.ndarray,
    sample_rate: int,
    model_name: str,
    device: str,
    shifts: int,
) -> dict[str, np.ndarray]:
    del model_name, device, shifts
    t = np.arange(audio.shape[1], dtype=np.float32) / float(sample_rate)
    vocals = np.vstack(
        [
            0.22 * np.sin(2.0 * np.pi * 520.0 * t),
            0.22 * np.sin(2.0 * np.pi * 520.0 * t),
        ]
    ).astype(np.float32)
    drums = 0.28 * audio
    bass = np.vstack(
        [
            0.25 * np.sin(2.0 * np.pi * 60.0 * t),
            0.25 * np.sin(2.0 * np.pi * 60.0 * t),
        ]
    ).astype(np.float32)
    other = np.vstack(
        [
            0.18 * np.sin(2.0 * np.pi * 330.0 * t),
            0.18 * np.sin(2.0 * np.pi * 440.0 * t),
        ]
    ).astype(np.float32)
    return {
        "vocals": vocals,
        "drums": drums.astype(np.float32),
        "bass": bass,
        "other": other,
    }


def _fake_musicgen(
    melody_mono_32k: np.ndarray,
    sample_rate_32k: int,
    prompt: str,
    duration_seconds: float,
    guidance_scale: float,
    device: str,
) -> tuple[np.ndarray, int]:
    del melody_mono_32k, prompt, guidance_scale, device
    samples = int(round(duration_seconds * sample_rate_32k))
    t = np.arange(samples, dtype=np.float32) / float(sample_rate_32k)
    chord = 0.25 * np.sin(2.0 * np.pi * 220.0 * t) + 0.18 * np.sin(2.0 * np.pi * 330.0 * t)
    return np.ascontiguousarray(chord[None, :], dtype=np.float32), sample_rate_32k


def test_producer_capabilities_and_10_official_styles(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    db_file = tmp_path / "producer-caps.sqlite"
    db_url = f"sqlite:///{db_file.as_posix()}"
    monkeypatch.setenv("SLOWCORE_STEMS_DIR", str(tmp_path / "stems"))
    monkeypatch.setenv("SLOWCORE_OUTPUTS_DIR", str(tmp_path / "outputs"))
    run_alembic(db_url, "head")

    app = create_app(database_url=db_url)
    with TestClient(app) as client:
        caps_resp = client.get("/api/producer/capabilities")
        assert caps_resp.status_code == 200
        caps = caps_resp.json()
        assert "supportedModels" in caps
        assert caps["supportedModels"] == ["htdemucs", "htdemucs_ft", "htdemucs_6s"]

        styles_resp = client.get("/api/producer/styles")
        assert styles_resp.status_code == 200
        styles = styles_resp.json()
        assert len(styles) == 10
        style_ids = {item["id"] for item in styles}
        assert {
            "slowed-producer",
            "jazz-lounge",
            "lofi-chillhop",
            "bossa-acustica",
            "synthwave-80s",
            "phonk-drift",
            "vaporwave-dream",
            "deep-house-club",
            "orquestral-cinematico",
            "dub-reggae",
        } == style_ids
        for item in styles:
            assert item["name"]
            assert item["instrumentsSummary"]
            assert item["promptTemplate"]


def test_producer_separate_mix_style_transfer_and_path_safety(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    stems_dir = tmp_path / "stems"
    uploads_dir = tmp_path / "uploads"
    outputs_dir = tmp_path / "outputs"
    db_file = tmp_path / "producer.sqlite"
    db_url = f"sqlite:///{db_file.as_posix()}"

    monkeypatch.setenv("SLOWCORE_UPLOADS_DIR", str(uploads_dir))
    monkeypatch.setenv("SLOWCORE_OUTPUTS_DIR", str(outputs_dir))
    monkeypatch.setenv("SLOWCORE_STEMS_DIR", str(stems_dir))
    run_alembic(db_url, "head")

    source_wav = _make_beat_track_wav(tmp_path / "demo-producer.wav", bpm=116.0, duration=4.0)
    app = create_app(database_url=db_url)

    with TestClient(app) as client:
        with source_wav.open("rb") as handle:
            upload_resp = client.post(
                "/api/tracks/upload",
                files={"file": ("demo-producer.wav", handle, "audio/wav")},
            )
        assert upload_resp.status_code == 201
        track = upload_resp.json()
        track_id = track["id"]

        # Separação simulada sem baixar checkpoint real durante pytest.
        monkeypatch.setattr(
            "app.ai.stem_separator._demucs_separate_arrays",
            _fake_separator,
        )
        sep_resp = client.post(
            "/api/producer/separate",
            json={
                "trackId": track_id,
                "modelName": "htdemucs",
                "device": "cpu",
                "shifts": 1,
            },
        )
        assert sep_resp.status_code == 201
        sep = sep_resp.json()
        sep_id = sep["separationId"]
        stem_names = {item["stemName"] for item in sep["stems"]}
        assert {"vocals", "drums", "bass", "other", "no_vocals"} <= stem_names

        list_resp = client.get("/api/producer/separations")
        assert list_resp.status_code == 200
        assert len(list_resp.json()) == 1

        stem_resp = client.get(f"/api/producer/stems/{sep_id}/vocals.wav")
        assert stem_resp.status_code == 200
        assert stem_resp.headers["content-type"].startswith("audio/")

        bad_stem_resp = client.get(f"/api/producer/stems/{sep_id}/..%5Cmanifest.json")
        assert bad_stem_resp.status_code in (400, 404)

        # Mixagem Stem-Aware real sobre os stems sintéticos (reverb na voz, grave no bass).
        mix_resp = client.post(
            "/api/producer/mix",
            json={
                "separationId": sep_id,
                "trackId": track_id,
                "outputFormat": "wav",
                "speed": 0.85,
                "preservePitch": False,
                "subBassBoostDb": 4.0,
                "drumPunch": 0.6,
                "channels": {
                    "vocals": {
                        "gainDb": 1.5,
                        "reverbRoom": "cathedral",
                        "reverbWet": 0.45,
                    },
                    "drums": {"gainDb": 0.0, "reverbRoom": "none", "reverbWet": 0.0},
                    "bass": {"gainDb": 1.0, "reverbRoom": "none", "reverbWet": 0.0},
                    "other": {"gainDb": -1.0, "reverbRoom": "hall", "reverbWet": 0.35},
                },
            },
        )
        assert mix_resp.status_code == 200
        mix = mix_resp.json()
        assert Path(mix["outputPath"]).is_file()
        assert mix["clipped"] is False
        assert mix["outputPeak"] <= 1.0
        assert mix["outputLufs"] == pytest.approx(-14.0, abs=1.5)
        assert mix["jobId"] is not None

        export_dl = client.get(mix["downloadUrl"])
        assert export_dl.status_code == 200
        assert "attachment" in export_dl.headers["content-disposition"]

        # Troca de estilo modo stem-remix.
        remix_resp = client.post(
            "/api/producer/style-transfer",
            json={
                "trackId": track_id,
                "separationId": sep_id,
                "styleId": "jazz-lounge",
                "engine": "stem-remix",
                "outputFormat": "wav",
                "device": "cpu",
            },
        )
        assert remix_resp.status_code == 200
        remix = remix_resp.json()
        assert remix["styleId"] == "jazz-lounge"
        assert remix["engineUsed"] == "stem-remix"
        assert remix["clipped"] is False
        assert Path(remix["outputPath"]).is_file()

        # Troca de estilo modo musicgen-melody com gerador mockado preservando a voz original.
        monkeypatch.setattr(
            "app.ai.style_transfer._musicgen_generate_array",
            _fake_musicgen,
        )
        ai_resp = client.post(
            "/api/producer/style-transfer",
            json={
                "trackId": track_id,
                "separationId": sep_id,
                "styleId": "synthwave-80s",
                "engine": "musicgen-melody",
                "keepOriginalVocals": True,
                "vocalBlend": 0.8,
                "maxDurationSeconds": 5.0,
                "outputFormat": "wav",
                "device": "cpu",
            },
        )
        assert ai_resp.status_code == 200
        ai_data = ai_resp.json()
        assert ai_data["styleId"] == "synthwave-80s"
        assert ai_data["engineUsed"] == "musicgen-melody"
        assert ai_data["clipped"] is False
        assert ai_data["outputPeak"] <= 1.0
        assert ai_data["durationSeconds"] == pytest.approx(5.0, abs=0.4)

        invalid_style = client.post(
            "/api/producer/style-transfer",
            json={
                "trackId": track_id,
                "separationId": sep_id,
                "styleId": "estilo-que-nao-existe",
                "engine": "stem-remix",
            },
        )
        assert invalid_style.status_code == 422


def test_direct_module_stem_separate_and_solo_logic(tmp_path: Path) -> None:
    source_wav = _make_beat_track_wav(tmp_path / "direct.wav", bpm=108.0, duration=3.0)
    manifest = separate_audio_to_stems(
        source_path=source_wav,
        stems_dir=tmp_path / "stems",
        device_pref="cpu",
        separator_fn=_fake_separator,
    )
    assert manifest.device_used == "cpu"
    assert (tmp_path / "stems" / manifest.separation_id / "manifest.json").is_file()

    # Garante falha amigável quando o servidor opcional ACE-Step local não está rodando.
    with pytest.raises(RuntimeError, match="ACE-Step 1.5"):
        run_style_transfer(
            stems_dir=tmp_path / "stems",
            output_path=tmp_path / "out.wav",
            style_id="jazz-lounge",
            engine="acestep-local",
            separation_id=manifest.separation_id,
            acestep_api_url="http://127.0.0.1:19999",
        )

    assert json.loads(
        (REPO_ROOT / "packages" / "audio-presets" / "schema" / "official-presets.json").read_text(
            encoding="utf-8"
        )
    )
