"""Mixagem "de produtor" da troca de estilo Lo-Fi (Fase 9, R0c) e folga na geração do ACE-Step."""

from pathlib import Path

import numpy as np
import pytest
import soundfile as sf
from pydantic import ValidationError

from app.ai import producer_mix
from app.ai.producer_mix import LOFI_PRODUCER_MIX, mix_producer_style
from app.ai.style_catalog import get_style_recipe
from app.ai.style_transfer import (
    ACESTEP_MAX_SECONDS,
    ACESTEP_TAIL_PAD_SECONDS,
    run_style_transfer,
)
from app.dsp.analyzer import measure_integrated_lufs
from app.schemas.producer import StyleTransferRequest
from tests.test_dsp_pipeline import _make_beat_track_wav
from tests.test_producer_gpu import _fake_acestep, _fake_separator

SR = 44100


def _tone(freqs: list[float], seconds: float, amp: float, seed: int) -> np.ndarray:
    t = np.arange(int(seconds * SR), dtype=np.float32) / SR
    rng = np.random.default_rng(seed)
    # Ruído "rosa" (1/f), parecido com o espectro de música de verdade.
    spec = np.fft.rfft(rng.standard_normal(t.size))
    spec[1:] /= np.sqrt(np.arange(1, spec.size))
    pink = np.fft.irfft(spec, n=t.size).astype(np.float32)
    pink /= float(np.max(np.abs(pink))) + 1e-9
    mono = sum(np.sin(2 * np.pi * f * t) for f in freqs) / len(freqs)
    mono = amp * (0.7 * mono + 0.3 * pink)
    return np.vstack([mono, mono]).astype(np.float32)


def _stems(seconds: float = 6.0) -> dict[str, np.ndarray]:
    return {
        "drums": _tone([80.0, 3000.0, 7000.0], seconds, 0.2, 1),
        "bass": _tone([55.0, 110.0], seconds, 0.2, 2),
        "other": _tone([330.0, 2500.0, 5000.0], seconds, 0.15, 3),
    }


def _share_above(audio: np.ndarray, hz: float) -> float:
    spec = np.abs(np.fft.rfft(audio.mean(0))) ** 2
    freqs = np.fft.rfftfreq(audio.shape[1], 1 / SR)
    return float(spec[freqs >= hz].sum() / spec[freqs >= 20].sum())


def test_lofi_recipe_uses_producer_mix() -> None:
    assert get_style_recipe("lofi-chillhop").producer_mix is LOFI_PRODUCER_MIX
    assert get_style_recipe("jazz-lounge").producer_mix is None


def test_producer_mix_darkens_whole_mix_like_producers() -> None:
    stems = _stems()
    vocal = _tone([520.0, 1040.0, 4000.0], 6.0, 0.2, 4)
    before = _share_above(sum(stems.values()) + vocal, 2000.0)
    out = mix_producer_style(stems=stems, vocals=vocal, settings=LOFI_PRODUCER_MIX)
    assert np.all(np.isfinite(out))
    assert out.shape == (2, int(6.0 * SR))
    after = _share_above(out, 2000.0)
    assert before > 0.15
    assert after < 0.6 * before


def test_producer_mix_puts_vocal_under_the_bed(monkeypatch: pytest.MonkeyPatch) -> None:
    captured: dict[str, np.ndarray] = {}

    def _capture_bus(mix: np.ndarray, settings: object, sr: int = SR) -> np.ndarray:
        del settings, sr
        captured["mix"] = mix
        return mix

    monkeypatch.setattr(producer_mix, "producer_bus", _capture_bus)
    monkeypatch.setattr(producer_mix, "shared_room", lambda send, sr=SR: np.zeros_like(send))
    monkeypatch.setattr(producer_mix, "duck_under_vocal", lambda bed, vocal, depth_db, sr=SR: bed)

    stems = _stems()
    s = LOFI_PRODUCER_MIX
    bed = (
        stems["drums"] * 10 ** (s.drums_db / 20)
        + stems["bass"]
        + stems["other"] * 10 ** (s.other_db / 20)
    )
    for gain_db, expected in ((0.0, -s.vocal_under_bed_db), (3.0, 3.0 - s.vocal_under_bed_db)):
        mix_producer_style(
            stems=stems,
            vocals=_tone([520.0, 1040.0], 6.0, 0.3, 5),
            settings=s,
            vocal_gain_db=gain_db,
        )
        vocal = captured["mix"] - bed
        diff = measure_integrated_lufs(vocal, SR) - measure_integrated_lufs(bed, SR)
        assert diff == pytest.approx(expected, abs=0.3)


def test_producer_mix_without_vocal_still_runs_bus() -> None:
    out = mix_producer_style(stems=_stems(), vocals=None, settings=LOFI_PRODUCER_MIX)
    assert np.all(np.isfinite(out))
    assert _share_above(out, 2000.0) < 0.6 * _share_above(sum(_stems().values()), 2000.0)


def test_producer_bus_curve_matches_producers() -> None:
    """Curva dos produtores (Lo-Fi menos original): grave sobe, 8 kHz cai ~6–10 dB ou mais."""
    t = np.arange(4 * SR, dtype=np.float32) / SR
    freqs = (50.0, 500.0, 8000.0)
    mono = sum(0.05 * np.sin(2 * np.pi * f * t) for f in freqs)
    out = producer_mix.producer_bus(np.vstack([mono, mono]).astype(np.float32), LOFI_PRODUCER_MIX)
    spec = np.abs(np.fft.rfft(out.mean(0)))
    bins = np.fft.rfftfreq(out.shape[1], 1 / SR)
    level = {f: 20 * np.log10(spec[np.argmin(np.abs(bins - f))]) for f in freqs}
    assert level[50.0] - level[500.0] > 4.0
    assert level[8000.0] - level[500.0] < -9.0


def test_lofi_style_transfer_pads_generation_and_cuts_back(tmp_path: Path) -> None:
    source = _make_beat_track_wav(tmp_path / "fonte.wav", bpm=96.0, duration=14.0)
    calls: list[float] = []

    def _spy(src: np.ndarray, src_sr: int, prompt: str, lyrics: str, duration: float, *rest):
        calls.append(duration)
        assert src.shape[1] == pytest.approx(duration * src_sr, abs=2)
        return _fake_acestep(src, src_sr, prompt, lyrics, duration, *rest)

    result = run_style_transfer(
        stems_dir=tmp_path / "stems",
        output_path=tmp_path / "saida.wav",
        style_id="lofi-chillhop",
        engine="acestep-1.5",
        source_path=source,
        max_duration_seconds=6.0,
        output_format="wav",
        device_pref="cpu",
        separator_fn=_fake_separator,
        acestep_generator_fn=_spy,
    )
    # Gera 6 s + folga e entrega só os 6 s pedidos: o fim "encerrado" pela IA fica de fora.
    assert calls == [pytest.approx(6.0 + ACESTEP_TAIL_PAD_SECONDS, abs=0.01)]
    assert result.duration_seconds == pytest.approx(6.0, abs=0.05)
    assert result.output_lufs == pytest.approx(-14.0, abs=1.0)
    assert result.output_peak <= 1.0
    assert result.clipped is False
    assert Path(result.output_path).is_file()


def test_padding_stops_at_the_end_of_the_song(tmp_path: Path) -> None:
    source = _make_beat_track_wav(tmp_path / "curta.wav", bpm=96.0, duration=8.0)
    calls: list[float] = []

    def _spy(src: np.ndarray, src_sr: int, prompt: str, lyrics: str, duration: float, *rest):
        calls.append(duration)
        return _fake_acestep(src, src_sr, prompt, lyrics, duration, *rest)

    result = run_style_transfer(
        stems_dir=tmp_path / "stems",
        output_path=tmp_path / "saida.wav",
        style_id="lofi-chillhop",
        engine="acestep-1.5",
        source_path=source,
        start_offset_seconds=0.0,
        max_duration_seconds=6.0,
        output_format="wav",
        device_pref="cpu",
        separator_fn=_fake_separator,
        acestep_generator_fn=_spy,
    )
    assert calls == [pytest.approx(8.0, abs=0.05)]
    assert result.duration_seconds == pytest.approx(6.0, abs=0.05)


def test_full_song_passes_the_old_120_s_limit(tmp_path: Path) -> None:
    source = _make_beat_track_wav(tmp_path / "longa.wav", bpm=96.0, duration=130.0)
    calls: list[float] = []

    def _spy(src: np.ndarray, src_sr: int, prompt: str, lyrics: str, duration: float, *rest):
        calls.append(duration)
        return _fake_acestep(src, src_sr, prompt, lyrics, duration, *rest)

    result = run_style_transfer(
        stems_dir=tmp_path / "stems",
        output_path=tmp_path / "saida.wav",
        style_id="lofi-chillhop",
        engine="acestep-1.5",
        source_path=source,
        max_duration_seconds=ACESTEP_MAX_SECONDS,
        output_format="wav",
        device_pref="cpu",
        separator_fn=_fake_separator,
        acestep_generator_fn=_spy,
    )
    # Música inteira: o motor pede a faixa toda (antes o teto era 120 s) e devolve a faixa toda.
    assert calls == [pytest.approx(130.0, abs=0.05)]
    assert result.duration_seconds == pytest.approx(130.0, abs=0.05)
    assert result.output_peak <= 1.0


def test_request_schema_accepts_full_song_duration() -> None:
    base = {"styleId": "lofi-chillhop", "trackId": "x"}
    ok = StyleTransferRequest.model_validate({**base, "maxDurationSeconds": 600})
    assert ok.max_duration_seconds == 600
    with pytest.raises(ValidationError):
        StyleTransferRequest.model_validate({**base, "maxDurationSeconds": 601})


def _run_capturing_guide(tmp_path: Path, *, vocal_free_guide: bool) -> tuple[np.ndarray, Path]:
    source = _make_beat_track_wav(tmp_path / "guia.wav", bpm=100.0, duration=10.0)
    seen: list[np.ndarray] = []

    def _spy(src: np.ndarray, src_sr: int, *rest):
        assert src_sr == SR
        seen.append(np.array(src, copy=True))
        return _fake_acestep(src, src_sr, *rest)

    run_style_transfer(
        stems_dir=tmp_path / "stems",
        output_path=tmp_path / "saida.wav",
        style_id="lofi-chillhop",
        engine="acestep-1.5",
        source_path=source,
        keep_original_vocals=True,
        vocal_free_guide=vocal_free_guide,
        max_duration_seconds=6.0,
        output_format="wav",
        device_pref="cpu",
        separator_fn=_fake_separator,
        acestep_generator_fn=_spy,
    )
    (sep_dir,) = [p for p in (tmp_path / "stems").iterdir() if p.is_dir()]
    return seen[0], sep_dir


def test_vocal_free_guide_sends_the_accompaniment_to_the_ai(tmp_path: Path) -> None:
    guide, sep_dir = _run_capturing_guide(tmp_path, vocal_free_guide=True)
    no_vocals = sf.read(str(sep_dir / "no_vocals.wav"), dtype="float32", always_2d=True)[0].T
    n = guide.shape[1]
    assert np.allclose(guide, no_vocals[:, :n], atol=1e-3)


def test_default_guide_is_still_the_full_mix(tmp_path: Path) -> None:
    guide, sep_dir = _run_capturing_guide(tmp_path, vocal_free_guide=False)
    no_vocals = sf.read(str(sep_dir / "no_vocals.wav"), dtype="float32", always_2d=True)[0].T
    n = guide.shape[1]
    assert not np.allclose(guide, no_vocals[:, :n], atol=1e-3)


def test_request_schema_vocal_free_guide_defaults_off() -> None:
    base = {"styleId": "lofi-chillhop", "trackId": "x"}
    assert StyleTransferRequest.model_validate(base).vocal_free_guide is False
    on = StyleTransferRequest.model_validate({**base, "vocalFreeGuide": True})
    assert on.vocal_free_guide is True
