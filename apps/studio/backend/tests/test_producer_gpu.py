import json
from pathlib import Path

import numpy as np
import pytest
from fastapi.testclient import TestClient

from app.ai.stem_separator import separate_audio_to_stems
from app.ai.style_transfer import _acestep_http_generate_array, run_style_transfer
from app.dsp.analyzer import detect_keyscale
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


def _fake_acestep(
    src_audio_stereo: np.ndarray,
    src_sample_rate: int,
    prompt: str,
    lyrics: str,
    duration_seconds: float,
    cover_strength: float,
    inference_steps: int,
    guidance_scale: float,
    bpm: int | None,
    device: str,
    model_id: str,
    keyscale: str | None = None,
    timesignature: str | None = "4",
) -> tuple[np.ndarray, int]:
    del (
        src_sample_rate,
        prompt,
        guidance_scale,
        device,
        model_id,
    )
    assert src_audio_stereo.ndim == 2 and float(np.max(np.abs(src_audio_stereo))) > 0.01
    assert isinstance(lyrics, str)
    assert 0.0 <= cover_strength <= 1.0
    assert inference_steps >= 4
    assert bpm is None or 40 <= bpm <= 240
    assert keyscale is None or (" " in keyscale and len(keyscale) >= 4)
    assert timesignature == "4"
    out_sr = 48000
    samples = int(round(duration_seconds * out_sr))
    t = np.arange(samples, dtype=np.float32) / float(out_sr)
    ch_l = 0.24 * np.sin(2.0 * np.pi * 220.0 * t) + 0.12 * np.sin(2.0 * np.pi * 440.0 * t)
    ch_r = 0.24 * np.sin(2.0 * np.pi * 220.0 * t) + 0.12 * np.sin(2.0 * np.pi * 330.0 * t)
    return np.ascontiguousarray(np.vstack([ch_l, ch_r]), dtype=np.float32), out_sr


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
        assert "acestepDiffusersAvailable" in caps
        assert "acestepServerAvailable" in caps
        assert caps["acestepModelId"] == "Runware/acestep-v15-turbo-diffusers"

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
            assert 0.0 <= item["defaultCoverStrength"] <= 1.0
            assert isinstance(item["channels"], dict)
            if item["id"] == "slowed-producer":
                assert item["recommendedEngine"] == "stem-remix"
            else:
                assert item["recommendedEngine"] == "acestep-1.5"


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

        # Troca de estilo modo acestep-1.5 Versão B: full-mix, keyscale, limpeza Demucs e voz limpa.
        acestep_calls: list[dict[str, object]] = []

        def _spy_acestep(
            src_audio_stereo: np.ndarray,
            src_sample_rate: int,
            prompt: str,
            lyrics: str,
            duration_seconds: float,
            cover_strength: float,
            inference_steps: int,
            guidance_scale: float,
            bpm: int | None,
            device: str,
            model_id: str,
            keyscale: str | None = None,
            timesignature: str | None = "4",
        ) -> tuple[np.ndarray, int]:
            acestep_calls.append(
                {
                    "lyrics": lyrics,
                    "keyscale": keyscale,
                    "timesignature": timesignature,
                    "bpm": bpm,
                    "prompt": prompt,
                    "src_rms": float(np.sqrt(np.mean(src_audio_stereo**2))),
                }
            )
            return _fake_acestep(
                src_audio_stereo,
                src_sample_rate,
                prompt,
                lyrics,
                duration_seconds,
                cover_strength,
                inference_steps,
                guidance_scale,
                bpm,
                device,
                model_id,
                keyscale,
                timesignature,
            )

        monkeypatch.setattr(
            "app.ai.style_transfer._acestep_diffusers_generate_array",
            _spy_acestep,
        )
        ai_resp = client.post(
            "/api/producer/style-transfer",
            json={
                "trackId": track_id,
                "separationId": sep_id,
                "styleId": "jazz-lounge",
                "engine": "acestep-1.5",
                "keepOriginalVocals": True,
                "vocalBlend": 0.85,
                "maxDurationSeconds": 5.0,
                "coverStrength": 0.78,
                "inferenceSteps": 8,
                "outputFormat": "wav",
                "device": "cpu",
            },
        )
        assert ai_resp.status_code == 200
        ai_data = ai_resp.json()
        assert ai_data["styleId"] == "jazz-lounge"
        assert ai_data["engineUsed"] == "acestep-1.5"
        assert ai_data["clipped"] is False
        assert ai_data["outputPeak"] <= 1.0
        assert ai_data["durationSeconds"] == pytest.approx(4.0, abs=1.2)
        assert ai_data["detectedKeyscale"]
        assert ai_data["resolvedBpm"] is not None
        assert len(acestep_calls) == 1
        assert acestep_calls[0]["lyrics"] == ""
        assert acestep_calls[0]["timesignature"] == "4"
        assert acestep_calls[0]["keyscale"] == ai_data["detectedKeyscale"]
        assert "coherent rhythm and chords aligned with vocals" in str(acestep_calls[0]["prompt"])

        # Troca de estilo ACE-Step sem manter voz original não precisa de separação Demucs.
        direct_resp = client.post(
            "/api/producer/style-transfer",
            json={
                "trackId": track_id,
                "styleId": "synthwave-80s",
                "engine": "acestep-1.5",
                "keepOriginalVocals": False,
                "maxDurationSeconds": 5.0,
                "coverStrength": 0.75,
                "outputFormat": "mp3",
                "device": "cpu",
            },
        )
        assert direct_resp.status_code == 200
        direct_data = direct_resp.json()
        assert direct_data["separationId"] == "direto"
        assert direct_data["engineUsed"] == "acestep-1.5"
        assert direct_data["clipped"] is False
        assert len(acestep_calls) == 2
        assert acestep_calls[1]["lyrics"] == "[Instrumental]"

        # Mantém compatibilidade com engine legado musicgen-melody.
        monkeypatch.setattr(
            "app.ai.style_transfer._musicgen_generate_array",
            _fake_musicgen,
        )
        legacy_resp = client.post(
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
        assert legacy_resp.status_code == 200
        assert legacy_resp.json()["engineUsed"] == "musicgen-melody"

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


def test_acestep_http_client_submits_cover_task_and_downloads_audio(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    import soundfile as sf

    wav_buf_path = tmp_path / "server-out.wav"
    t = np.arange(48000 * 2, dtype=np.float32) / 48000.0
    stereo = np.column_stack([0.2 * np.sin(2.0 * np.pi * 330.0 * t)] * 2).astype(np.float32)
    sf.write(str(wav_buf_path), stereo, 48000, subtype="PCM_16", format="WAV")
    wav_bytes = wav_buf_path.read_bytes()

    poll_calls = 0

    class _FakeResp:
        def __init__(self, status_code: int, payload: object = None, content: bytes = b"") -> None:
            self.status_code = status_code
            self._payload = payload
            self.content = content

        def raise_for_status(self) -> None:
            if self.status_code >= 400:
                raise RuntimeError(f"HTTP {self.status_code}")

        def json(self) -> object:
            return self._payload

    class _FakeClient:
        def __init__(self, *args, **kwargs) -> None:
            del args, kwargs

        def __enter__(self) -> "_FakeClient":
            return self

        def __exit__(self, *args) -> None:
            del args

        def post(self, url: str, **kwargs) -> _FakeResp:
            nonlocal poll_calls
            if url.endswith("/release_task"):
                assert kwargs["data"]["task_type"] == "cover"
                assert kwargs["data"]["lyrics"] == ""
                assert kwargs["data"]["keyscale"] == "C major"
                assert kwargs["data"]["timesignature"] == "4"
                assert "src_audio" in kwargs["files"]
                return _FakeResp(200, {"data": {"task_id": "task-99"}})
            if url.endswith("/query_result"):
                poll_calls += 1
                assert kwargs["json"] == {"task_id_list": ["task-99"]}
                return _FakeResp(
                    200,
                    {
                        "data": [
                            {
                                "task_id": "task-99",
                                "status": 1,
                                "result": json.dumps([{"file": "/v1/audio?path=out.wav"}]),
                            }
                        ]
                    },
                )
            raise AssertionError(f"POST inesperado: {url}")

        def get(self, url: str, **kwargs) -> _FakeResp:
            del kwargs
            assert url == "http://127.0.0.1:18001/v1/audio?path=out.wav"
            return _FakeResp(200, content=wav_bytes)

    monkeypatch.setattr("app.ai.style_transfer.probe_http_endpoint", lambda *a, **k: True)
    monkeypatch.setattr("app.ai.style_transfer.httpx.Client", _FakeClient)

    src_dummy = np.zeros((2, 44100 * 2), dtype=np.float32)
    out_arr, out_sr = _acestep_http_generate_array(
        src_dummy,
        44100,
        "warm jazz lounge",
        "",
        2.0,
        0.78,
        8,
        96,
        "http://127.0.0.1:18001",
        keyscale="C major",
        timesignature="4",
    )
    assert poll_calls == 1
    assert out_sr == 48000
    assert out_arr.shape[0] == 2


def test_detect_keyscale_identifies_major_minor_and_rejects_silence() -> None:
    sr = 22050
    t = np.arange(sr * 3, dtype=np.float32) / float(sr)
    # Tríade de Dó maior (C4, E4, G4)
    c_major = (
        0.25 * np.sin(2.0 * np.pi * 261.63 * t)
        + 0.20 * np.sin(2.0 * np.pi * 329.63 * t)
        + 0.20 * np.sin(2.0 * np.pi * 392.00 * t)
    ).astype(np.float32)
    assert detect_keyscale(np.vstack([c_major, c_major]), sr) == "C major"

    # Tríade de Lá menor (A3, C4, E4)
    a_minor = (
        0.25 * np.sin(2.0 * np.pi * 220.00 * t)
        + 0.20 * np.sin(2.0 * np.pi * 261.63 * t)
        + 0.20 * np.sin(2.0 * np.pi * 329.63 * t)
    ).astype(np.float32)
    assert detect_keyscale(np.vstack([a_minor, a_minor]), sr) == "A minor"

    # Silêncio ou trecho muito curto retornam None com segurança
    assert detect_keyscale(np.zeros((2, sr * 2), dtype=np.float32), sr) is None
    assert detect_keyscale(c_major[: sr // 4], sr) is None
