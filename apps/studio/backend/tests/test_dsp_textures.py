"""Etapa 6.6: Fita Cassete, Chuva e Tempestade no motor Python."""

import math

import numpy as np

from app.dsp.analyzer import measure_integrated_lufs
from app.dsp.combinations import combine_presets
from app.dsp.effects import process_audio_array
from app.dsp.textures import (
    add_noise_textures,
    apply_wow_flutter,
    compute_rain_gain,
    generate_tape_hiss,
    load_rain_loop,
)

SR = 44_100


def _music(seconds: float = 6.0, amp: float = 0.2) -> np.ndarray:
    t = np.arange(int(SR * seconds)) / SR
    tone = amp * (np.sin(2 * math.pi * 220 * t) + 0.5 * np.sin(2 * math.pi * 880 * t))
    return np.vstack([tone, tone]).astype(np.float32)


def _zero_crossing_freq(x: np.ndarray) -> float:
    crossings = np.where(np.diff(np.signbit(x)))[0]
    return (len(crossings) / 2) / (len(x) / SR)


def test_wow_flutter_ondula_o_tom_perto_de_1_6_por_cento():
    t = np.arange(SR * 4) / SR
    tone = np.sin(2 * math.pi * 1000 * t).astype(np.float32)
    audio = np.vstack([tone, tone])
    assert apply_wow_flutter(audio, SR, 0.0) is audio

    wobbly = apply_wow_flutter(audio, SR, 1.0)[0]
    window = int(SR * 0.1)
    freqs = [
        _zero_crossing_freq(wobbly[i : i + window])
        for i in range(SR, len(wobbly) - window, window)
    ]
    deviation = (max(freqs) - min(freqs)) / 2 / 1000
    assert 0.008 < deviation < 0.03


def test_chiado_de_fita_e_bem_baixo_e_nao_estoura():
    hiss = generate_tape_hiss(SR * 2, SR)
    assert np.all(np.isfinite(hiss))
    # filtrado o pico pode passar um pouco do ruído bruto (0,43), mas fica longe de estourar
    assert float(np.max(np.abs(hiss))) < 0.6
    np.testing.assert_array_equal(hiss, generate_tape_hiss(SR * 2, SR))

    music = _music()
    cassette = combine_presets("normal", "cassette")
    mixed = add_noise_textures(music, SR, cassette)
    residual = mixed - music
    music_lufs = measure_integrated_lufs(music, SR)
    hiss_lufs = measure_integrated_lufs(residual, SR)
    assert music_lufs is not None and hiss_lufs is not None
    # chiado só aparece nos trechos calmos: muito abaixo da música
    assert music_lufs - hiss_lufs > 35


def test_ganho_da_chuva_igual_a_extensao():
    assert 20 * math.log10(compute_rain_gain("rain", 0.5, -16)) == pytest_approx(-10)
    assert 20 * math.log10(compute_rain_gain("storm", 0.5, -16)) == pytest_approx(-6)
    assert compute_rain_gain("rain", 0, -16) == 0
    assert compute_rain_gain("storm", 1, -6) == 1.0
    assert compute_rain_gain("rain", 0.5, None) == compute_rain_gain("rain", 0.5, -16)


def pytest_approx(value: float):
    import pytest

    return pytest.approx(value, abs=1e-6)


def test_chuva_e_tempestade_ficam_14_lu_abaixo_da_musica():
    music = _music(12.0)
    music_lufs = measure_integrated_lufs(music, SR)
    for ambience in ("rain", "storm"):
        assert load_rain_loop(ambience, SR) is not None
        settings = combine_presets("slowed-reverb", ambience)
        residual = add_noise_textures(music, SR, settings) - music
        rain_lufs = measure_integrated_lufs(residual, SR)
        assert rain_lufs is not None and music_lufs is not None
        assert abs((music_lufs - rain_lufs) - 14) < 2.5, ambience


def test_sem_os_arquivos_de_chuva_o_resto_continua(tmp_path):
    music = _music(2.0)
    settings = combine_presets("normal", "rain")
    out = add_noise_textures(music, SR, settings, textures_dir=tmp_path)
    np.testing.assert_array_equal(out, music)


def test_exportacao_com_texturas_respeita_o_limiter():
    music = _music(8.0, amp=0.5)
    for speed, ambience in (("slowed-reverb", "storm"), ("nightcore", "cassette")):
        processed = process_audio_array(music, SR, combine_presets(speed, ambience))
        assert np.all(np.isfinite(processed.audio))
        assert processed.output_peak <= 10 ** (-1 / 20) + 1e-3
