from pathlib import Path

import numpy as np
import pytest
import soundfile as sf
from fastapi.testclient import TestClient

from app.ai.lofi_fit import assess_lofi_fit, assess_separation_lofi_fit
from app.ai.stem_separator import separate_audio_to_stems
from app.main import create_app
from tests.conftest import run_alembic
from tests.test_dsp_pipeline import _make_beat_track_wav
from tests.test_producer_gpu import _fake_separator

SR = 22050


def _calm_mix(seconds: float = 12.0) -> np.ndarray:
    """Pad suave com um bumbo a cada 0,75 s (80 BPM): poucos ataques por segundo."""
    t = np.arange(int(seconds * SR)) / SR
    pad = 0.2 * np.sin(2 * np.pi * 220 * t) + 0.1 * np.sin(2 * np.pi * 330 * t)
    for start in np.arange(0, seconds, 0.75):
        i = int(start * SR)
        n = min(int(0.12 * SR), t.size - i)
        pad[i : i + n] += 0.6 * np.sin(2 * np.pi * 60 * t[:n]) * np.exp(-t[:n] * 30)
    return np.stack([pad, pad]).astype(np.float32)


def _busy_mix(seconds: float = 12.0) -> np.ndarray:
    """Cliques a cada 0,1 s: 10 ataques por segundo."""
    mix = _calm_mix(seconds)
    rng = np.random.default_rng(1)
    for start in np.arange(0, seconds, 0.1):
        i = int(start * SR)
        n = min(int(0.02 * SR), mix.shape[1] - i)
        mix[:, i : i + n] += 0.5 * rng.standard_normal(n).astype(np.float32)
    return mix


def _soft_vocal(seconds: float = 12.0) -> np.ndarray:
    t = np.arange(int(seconds * SR)) / SR
    v = 0.25 * (np.sin(2 * np.pi * 262 * t) + 0.3 * np.sin(2 * np.pi * 524 * t))
    return np.stack([v, v]).astype(np.float32)


def _harsh_vocal(seconds: float = 12.0) -> np.ndarray:
    t = np.arange(int(seconds * SR)) / SR
    v = 0.15 * np.sin(2 * np.pi * 300 * t) + 0.2 * np.sin(2 * np.pi * 3000 * t)
    v += 0.15 * np.sin(2 * np.pi * 4000 * t)
    return np.stack([v, v]).astype(np.float32)


def test_soft_voice_over_calm_music_is_a_good_fit() -> None:
    vocal = _soft_vocal()
    result = assess_lofi_fit(_calm_mix() + vocal, vocal, SR)
    assert result.level == "boa"
    assert result.vocal_upper_mid_share is not None and result.vocal_upper_mid_share < 0.07


def test_strident_voice_is_flagged_as_difficult() -> None:
    vocal = _harsh_vocal()
    result = assess_lofi_fit(_calm_mix() + vocal, vocal, SR)
    assert result.level == "dificil"
    assert any("estridente" in r for r in result.reasons)


def test_busy_music_alone_is_only_a_medium_warning() -> None:
    vocal = _soft_vocal()
    result = assess_lofi_fit(_busy_mix() + vocal, vocal, SR)
    assert result.onsets_per_second is not None and result.onsets_per_second > 5.0
    assert result.level == "media"
    assert any("agitada" in r for r in result.reasons)


def test_missing_or_silent_voice_counts_as_instrumental() -> None:
    mix = _calm_mix()
    assert assess_lofi_fit(mix, None, SR).level == "instrumental"
    assert assess_lofi_fit(mix, np.zeros_like(mix), SR).level == "instrumental"


def test_separation_assessment_skips_the_no_vocals_stem(tmp_path: Path) -> None:
    source = _make_beat_track_wav(tmp_path / "base.wav", bpm=96.0, duration=6.0)
    manifest = separate_audio_to_stems(
        source_path=source,
        stems_dir=tmp_path / "stems",
        device_pref="cpu",
        separator_fn=_fake_separator,
    )
    sep_dir = tmp_path / "stems" / manifest.separation_id
    result, seconds = assess_separation_lofi_fit(sep_dir, manifest.stems)
    assert seconds == pytest.approx(6.0, abs=0.1)

    # Um "no_vocals" gigante não pode mudar nada: ele fica fora da soma.
    no_vocals = next(s for s in manifest.stems if s.stem_name == "no_vocals")
    data, sr = sf.read(str(sep_dir / no_vocals.filename), dtype="float32", always_2d=True)
    sf.write(str(sep_dir / no_vocals.filename), np.clip(data * 0 + 0.9, -1, 1), sr)
    again, _ = assess_separation_lofi_fit(sep_dir, manifest.stems)
    assert again.level == result.level
    assert again.vocal_level_db == result.vocal_level_db


def test_lofi_fit_route(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    stems_dir = tmp_path / "stems"
    db_url = f"sqlite:///{(tmp_path / 'fit.sqlite').as_posix()}"
    monkeypatch.setenv("SLOWCORE_UPLOADS_DIR", str(tmp_path / "uploads"))
    monkeypatch.setenv("SLOWCORE_OUTPUTS_DIR", str(tmp_path / "outputs"))
    monkeypatch.setenv("SLOWCORE_STEMS_DIR", str(stems_dir))
    run_alembic(db_url, "head")
    source = _make_beat_track_wav(tmp_path / "rota.wav", bpm=100.0, duration=5.0)
    manifest = separate_audio_to_stems(
        source_path=source, stems_dir=stems_dir, device_pref="cpu", separator_fn=_fake_separator
    )

    with TestClient(create_app(database_url=db_url)) as client:
        ok = client.post("/api/producer/lofi-fit", json={"separationId": manifest.separation_id})
        assert ok.status_code == 200
        body = ok.json()
        assert body["level"] in {"boa", "media", "dificil", "instrumental"}
        assert body["label"] and body["reasons"]
        assert body["analyzedSeconds"] == pytest.approx(5.0, abs=0.1)

        missing = client.post("/api/producer/lofi-fit", json={"separationId": "nao-existe"})
        assert missing.status_code in (400, 404)
        bad = client.post("/api/producer/lofi-fit", json={"separationId": "..\\..\\x"})
        assert bad.status_code in (400, 404)
