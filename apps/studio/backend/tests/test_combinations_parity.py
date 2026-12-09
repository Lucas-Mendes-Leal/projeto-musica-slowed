"""Etapa 6.6: misturas velocidade + ambiente idênticas no TypeScript e no Python."""

import json

import pytest

from app.dsp.auto_bpm import clamp_audio_settings, compute_auto_settings
from app.dsp.combinations import (
    apply_ambience_after_auto,
    combine_presets,
    combined_preset_label,
    mix_ambience_into_settings,
)
from app.schemas.audio_presets import AMBIENCE_PRESET_IDS, SPEED_PRESET_IDS
from tests.conftest import REPO_ROOT

COMBINATIONS_PATH = (
    REPO_ROOT / "packages" / "audio-presets" / "schema" / "preset-combinations.json"
)
COMBINATIONS = json.loads(COMBINATIONS_PATH.read_text(encoding="utf-8"))


def test_arquivo_tem_todas_as_misturas():
    assert len(COMBINATIONS) == (1 + len(SPEED_PRESET_IDS)) * (1 + len(AMBIENCE_PRESET_IDS))


@pytest.mark.parametrize(
    "entry",
    COMBINATIONS,
    ids=[f"{e['speedId']}+{e['ambienceId']}" for e in COMBINATIONS],
)
def test_mistura_igual_ao_typescript(entry):
    settings = combine_presets(entry["speedId"], entry["ambienceId"])
    assert settings.model_dump(by_alias=True) == entry["settings"]
    assert combined_preset_label(entry["speedId"], entry["ambienceId"]) == entry["label"]
    # passar pelo clamp não muda nada (ambiente e texturas sobrevivem, como no TS)
    assert clamp_audio_settings(settings).model_dump(by_alias=True) == entry["settings"]


def test_clamp_so_aceita_ambiente_com_preset_de_velocidade():
    mixed = combine_presets("nightcore", "underwater").model_dump(by_alias=True)
    assert clamp_audio_settings(mixed).ambience_id == "underwater"
    assert clamp_audio_settings({**mixed, "presetId": "lofi"}).ambience_id is None
    assert clamp_audio_settings({**mixed, "ambienceId": "nightcore"}).ambience_id is None


def test_modo_automatico_mantem_velocidade_do_bpm_e_junta_o_ambiente():
    auto = compute_auto_settings("slowed-reverb", 150).settings
    requested = combine_presets("slowed-reverb", "rain")
    final = apply_ambience_after_auto(auto, requested)
    assert final.speed == auto.speed
    assert final.ambience_id == "rain"
    assert final.rain_level == 0.5
    plain = compute_auto_settings("slowed-reverb", 150).settings
    assert apply_ambience_after_auto(auto, plain) == auto
    # base que não é de velocidade volta sem mudança
    lofi = combine_presets("lofi", None)
    assert mix_ambience_into_settings(lofi, "underwater") == lofi
