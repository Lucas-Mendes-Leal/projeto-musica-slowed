"""Etapa 7.1: mistura de 2 ambientes idêntica no TypeScript e no Python, e sem estourar."""

import json
import math

import numpy as np
import pytest

from app.dsp.ambience_groups import (
    AMBIENCE_GROUPS,
    can_combine_ambiences,
    list_allowed_ambience_pairs,
    order_ambiences,
)
from app.dsp.auto_bpm import clamp_audio_settings, compute_auto_settings
from app.dsp.combinations import (
    apply_ambience_after_auto,
    combine_presets,
    combined_preset_label,
)
from app.dsp.effects import process_audio_array
from app.schemas.audio_presets import AMBIENCE_PRESET_IDS, SPEED_PRESET_IDS
from tests.conftest import REPO_ROOT

PAIRS_PATH = (
    REPO_ROOT / "packages" / "audio-presets" / "schema" / "preset-pair-combinations.json"
)
PAIRS = json.loads(PAIRS_PATH.read_text(encoding="utf-8"))


def test_grupos_cobrem_os_12_ambientes_uma_vez():
    grouped = [item for members in AMBIENCE_GROUPS.values() for item in members]
    assert sorted(grouped) == sorted(AMBIENCE_PRESET_IDS)


def test_pares_liberados_iguais_ao_typescript():
    allowed = list_allowed_ambience_pairs()
    assert len(allowed) == 51
    assert len(PAIRS) == len(SPEED_PRESET_IDS) * 51
    from_ts = {(e["ambienceId"], e["secondAmbienceId"]) for e in PAIRS}
    assert set(allowed) == from_ts


@pytest.mark.parametrize(
    "entry",
    PAIRS,
    ids=[f"{e['speedId']}+{e['ambienceId']}+{e['secondAmbienceId']}" for e in PAIRS],
)
def test_mistura_dupla_igual_ao_typescript(entry):
    speed, first, second = entry["speedId"], entry["ambienceId"], entry["secondAmbienceId"]
    settings = combine_presets(speed, first, second_ambience_id=second)
    assert settings.model_dump(by_alias=True) == entry["settings"]
    assert combined_preset_label(speed, first, second_ambience_id=second) == entry["label"]
    # a ordem dos cliques não muda nada
    assert combine_presets(speed, second, second_ambience_id=first) == settings
    assert combined_preset_label(speed, second, second_ambience_id=first) == entry["label"]
    # passar pelo clamp não muda nada
    assert clamp_audio_settings(settings).model_dump(by_alias=True) == entry["settings"]


def test_bloqueios_e_mesmo_grupo():
    for a, b in (
        ("vintage-radio", "bass-boost"),
        ("phonk-drive", "vintage-radio"),
        ("underwater", "rain"),
        ("storm", "underwater"),
        ("rain", "storm"),
        ("lofi", "muffled"),
        ("rain", "rain"),
        ("rain", "nightcore"),
    ):
        assert can_combine_ambiences(a, b) is False, (a, b)
    assert order_ambiences("rain", "bass-boost") == ("bass-boost", "rain")
    blocked = combine_presets("slowed-reverb", "vintage-radio", second_ambience_id="bass-boost")
    assert blocked == combine_presets("slowed-reverb", "vintage-radio")


def test_clamp_guarda_o_par_na_ordem_fixa_e_descarta_o_resto():
    base = combine_presets("slowed-reverb", "bass-boost", second_ambience_id="rain")
    data = base.model_dump(by_alias=True)
    swapped = clamp_audio_settings({**data, "ambienceId": "rain", "secondAmbienceId": "bass-boost"})
    assert (swapped.ambience_id, swapped.second_ambience_id) == ("bass-boost", "rain")
    same_group = clamp_audio_settings({**data, "secondAmbienceId": "phonk-drive"})
    assert same_group.second_ambience_id is None
    no_first = clamp_audio_settings({**data, "ambienceId": None})
    assert no_first.second_ambience_id is None
    assert "secondAmbienceId" not in no_first.model_dump(by_alias=True)
    # Etapa 7.7: personalizado (de Slowed/Nightcore) tambem guarda a mistura
    assert clamp_audio_settings({**data, "presetId": "custom"}).second_ambience_id == "rain"
    assert clamp_audio_settings({**data, "presetId": "lofi"}).second_ambience_id is None


def test_modo_automatico_mantem_os_dois_ambientes():
    auto = compute_auto_settings("super-slowed", 150).settings
    requested = combine_presets("super-slowed", "rain", second_ambience_id="bass-boost")
    final = apply_ambience_after_auto(auto, requested)
    assert final.speed == auto.speed
    assert (final.ambience_id, final.second_ambience_id) == ("bass-boost", "rain")
    assert final.rain_level == 0.5


WORST_MIXES = [
    ("ultra-slowed", "bass-boost", "cassette"),
    ("ultra-slowed", "phonk-drive", "8d-audio"),
    ("ultra-slowed", "empty-mall", "phonk-drive"),
    ("super-slowed", "lofi", "phonk-drive"),
    ("slowed-reverb", "bass-boost", "rain"),
    ("slowed-reverb", "phonk-drive", "storm"),
    ("nightcore", "lofi", "rain"),
    ("nightcore", "8d-audio", "cassette"),
    ("sped-up", "vintage-radio", "storm"),
]


@pytest.mark.parametrize("speed,first,second", WORST_MIXES)
def test_piores_misturas_duplas_ficam_abaixo_de_menos_1_dbfs(speed, first, second):
    """Grave forte + saturação + eco longo + chuva/fita nunca passam do teto do limiter."""
    sample_rate = 44_100
    t = np.arange(int(sample_rate * 4.0), dtype=np.float32) / sample_rate
    rng = np.random.default_rng(7)
    mono = (
        0.55 * np.sin(2 * np.pi * 55.0 * t)
        + 0.3 * np.sin(2 * np.pi * 440.0 * t)
        + 0.1 * rng.standard_normal(t.size).astype(np.float32)
    )
    loud = np.clip(np.stack([mono, mono]), -0.99, 0.99).astype(np.float32)

    settings = combine_presets(speed, first, second_ambience_id=second)
    assert settings.second_ambience_id is not None
    result = process_audio_array(loud, sample_rate, settings)

    assert np.all(np.isfinite(result.audio))
    peak_db = 20 * math.log10(float(np.max(np.abs(result.audio))) + 1e-12)
    assert peak_db <= -0.9
    assert float(np.sqrt(np.mean(result.audio**2))) > 0.01
