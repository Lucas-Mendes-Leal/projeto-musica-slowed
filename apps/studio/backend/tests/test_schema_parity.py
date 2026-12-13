import json
import subprocess
from datetime import UTC, datetime

import pytest
from jsonschema import Draft202012Validator, FormatChecker
from pydantic import ValidationError

from app.schemas.audio_presets import (
    AMBIENCE_PRESET_IDS,
    APP_IDENTIFIER,
    AUDIO_LIMITS,
    OFFICIAL_PRESET_IDS,
    PRESET_IDS,
    REVERB_ROOM_TYPES,
    SCHEMA_VERSION,
    AudioSettings,
    CustomPresetSchema,
    PresetExportEnvelope,
    load_official_presets,
    serialize_preset_envelope,
)
from tests.conftest import REPO_ROOT

SCHEMA_PATH = REPO_ROOT / "packages" / "audio-presets" / "schema" / "audio-settings.schema.json"
AUDIO_PRESETS_DIST_INDEX = REPO_ROOT / "packages" / "audio-presets" / "dist" / "index.js"


def _load_json_schema() -> dict:
    return json.loads(SCHEMA_PATH.read_text(encoding="utf-8"))


def _make_sample_settings(**overrides: object) -> dict[str, object]:
    base: dict[str, object] = {
        "presetId": "slowed-reverb",
        "enabled": True,
        "speed": 0.85,
        "preservePitch": False,
        "pitchSemitones": 0,
        "reverbRoom": "hall",
        "reverbWet": 0.36,
        "bassBoostDb": 2.5,
        "midGainDb": 0,
        "trebleGainDb": -0.5,
        "highPassHz": 20,
        "lowPassHz": 14000,
        "saturation": 0,
        "pan8dEnabled": False,
        "pan8dRateHz": 0.14,
    }
    base.update(overrides)
    return base


def _make_sample_envelope(**preset_overrides: object) -> dict[str, object]:
    preset: dict[str, object] = {
        "id": "meu-slowed-v3",
        "name": "Meu Slowed V3",
        "createdAt": "2026-12-07T20:00:00.000Z",
        "settings": _make_sample_settings(presetId="custom"),
    }
    preset.update(preset_overrides)
    return {
        "schemaVersion": 1,
        "app": "slowcore-studio",
        "exportedAt": "2026-12-07T20:05:00.000Z",
        "presets": [preset],
    }


def test_python_constants_and_limits_match_json_schema() -> None:
    schema = _load_json_schema()
    defs = schema["$defs"]
    props = schema["properties"]
    settings_props = defs["AudioSettings"]["properties"]

    assert props["schemaVersion"]["const"] == SCHEMA_VERSION
    assert props["app"]["const"] == APP_IDENTIFIER
    assert tuple(defs["PresetId"]["enum"]) == PRESET_IDS
    assert tuple(defs["ReverbRoomType"]["enum"]) == REVERB_ROOM_TYPES
    assert len(OFFICIAL_PRESET_IDS) == 19
    assert tuple(defs["AmbiencePresetId"]["enum"]) == AMBIENCE_PRESET_IDS
    assert set(AMBIENCE_PRESET_IDS) <= set(OFFICIAL_PRESET_IDS)

    for field_name in (
        "speed",
        "pitchSemitones",
        "reverbWet",
        "bassBoostDb",
        "midGainDb",
        "trebleGainDb",
        "highPassHz",
        "lowPassHz",
        "saturation",
        "pan8dRateHz",
        "wowFlutter",
        "tapeHiss",
        "rainLevel",
        "stormLevel",
    ):
        schema_bounds = settings_props[field_name]
        py_bounds = AUDIO_LIMITS[field_name]
        assert py_bounds["min"] == schema_bounds["minimum"]
        assert py_bounds["max"] == schema_bounds["maximum"]


def test_pydantic_envelope_validates_against_draft202012_schema() -> None:
    schema = _load_json_schema()
    validator = Draft202012Validator(schema, format_checker=FormatChecker())

    official_presets = load_official_presets()
    assert [preset.id for preset in official_presets] == list(OFFICIAL_PRESET_IDS)

    custom_presets = [
        CustomPresetSchema(
            id=f"copia-{preset.id}",
            name=preset.label,
            createdAt=datetime(2026, 12, 7, 20, 0, tzinfo=UTC),
            settings=preset.settings,
        )
        for preset in official_presets
    ]
    serialized = serialize_preset_envelope(
        custom_presets,
        exported_at=datetime(2026, 12, 7, 20, 10, tzinfo=UTC),
    )
    payload = json.loads(serialized)

    errors = list(validator.iter_errors(payload))
    assert errors == []


def test_audio_settings_backwards_compatibility_for_optional_fields() -> None:
    legacy_payload = _make_sample_settings()
    legacy_payload.pop("highPassHz")
    legacy_payload.pop("saturation")

    parsed = AudioSettings.model_validate(legacy_payload)
    assert parsed.high_pass_hz == 20.0
    assert parsed.saturation == 0.0


@pytest.mark.parametrize(
    "mutator",
    [
        lambda d: d.update({"campoExtra": True}),
        lambda d: d["presets"][0]["settings"].update({"extraInvalido": 123}),
        lambda d: d.update({"schemaVersion": 2}),
        lambda d: d.update({"schemaVersion": True}),
        lambda d: d.update({"app": "outro-app"}),
        lambda d: d.update({"presets": []}),
        lambda d: d["presets"][0].update({"id": "   "}),
        lambda d: d["presets"][0].update({"name": "   "}),
        lambda d: d["presets"][0].update({"name": "x" * 61}),
        lambda d: d["presets"][0]["settings"].update({"speed": 1.6}),
        lambda d: d["presets"][0]["settings"].update({"speed": 0.4}),
        lambda d: d["presets"][0]["settings"].update({"reverbWet": 0.9}),
        lambda d: d["presets"][0]["settings"].update({"lowPassHz": 350}),
        lambda d: d["presets"][0]["settings"].update({"highPassHz": 1500}),
        lambda d: d["presets"][0]["settings"].update({"saturation": 1.2}),
        lambda d: d["presets"][0]["settings"].update({"speed": True}),
        lambda d: d["presets"][0]["settings"].update({"bassBoostDb": False}),
        lambda d: d["presets"][0]["settings"].update({"enabled": 1}),
        lambda d: d["presets"][0]["settings"].update({"preservePitch": 0}),
    ],
)
def test_rejects_invalid_or_out_of_range_payloads(mutator) -> None:
    payload = _make_sample_envelope()
    mutator(payload)

    with pytest.raises(ValidationError):
        PresetExportEnvelope.model_validate(payload)


def test_cross_runtime_round_trip_between_typescript_and_python() -> None:
    assert AUDIO_PRESETS_DIST_INDEX.exists(), (
        "Execute npm run build em @slowcore/audio-presets antes de rodar o teste cross-runtime."
    )

    ts_script = """
import { getPresetById, serializePresetJson } from './packages/audio-presets/dist/index.js';
const preset = {
  id: 'ts-para-python',
  name: 'Slowed Noturno TS',
  family: 'slowed',
  createdAt: '2026-12-07T20:15:00.000Z',
  settings: {
    ...getPresetById('slowed-reverb').settings,
    presetId: 'custom',
    highPassHz: 80,
    saturation: 0.25,
  },
};
console.log(serializePresetJson(preset, '2026-12-07T20:16:00.000Z'));
""".strip()

    ts_result = subprocess.run(
        ["node", "--input-type=module", "-e", ts_script],
        cwd=REPO_ROOT,
        capture_output=True,
        encoding="utf-8",
        check=True,
    )
    envelope = PresetExportEnvelope.model_validate_json(ts_result.stdout)
    assert envelope.presets[0].id == "ts-para-python"
    assert envelope.presets[0].family == "slowed"
    assert envelope.presets[0].settings.high_pass_hz == 80.0
    assert envelope.presets[0].settings.saturation == 0.25

    python_json = serialize_preset_envelope(
        envelope.presets,
        exported_at=datetime(2026, 12, 7, 20, 20, tzinfo=UTC),
    )

    parse_script = """
import { parsePresetJson } from './packages/audio-presets/dist/index.js';
const chunks = [];
for await (const chunk of process.stdin) chunks.push(chunk);
const parsed = parsePresetJson(Buffer.concat(chunks).toString('utf8'));
console.log(JSON.stringify(parsed));
""".strip()

    node_parse = subprocess.run(
        ["node", "--input-type=module", "-e", parse_script],
        cwd=REPO_ROOT,
        input=python_json,
        capture_output=True,
        encoding="utf-8",
        check=True,
    )
    parsed_back = json.loads(node_parse.stdout)
    assert parsed_back["schemaVersion"] == 1
    assert parsed_back["app"] == "slowcore-studio"
    assert parsed_back["presets"][0]["name"] == "Slowed Noturno TS"
    assert parsed_back["presets"][0]["family"] == "slowed"
    assert parsed_back["presets"][0]["settings"]["saturation"] == 0.25


def test_ambience_id_is_optional_and_validated() -> None:
    """Fase 6.1: configurações antigas (sem ambienceId) continuam válidas."""
    validator = Draft202012Validator(_load_json_schema(), format_checker=FormatChecker())
    old_style = _make_sample_envelope()
    assert not list(validator.iter_errors(old_style))
    assert AudioSettings.model_validate(_make_sample_settings()).ambience_id is None

    mixed = _make_sample_settings(presetId="nightcore", ambienceId="underwater")
    assert AudioSettings.model_validate(mixed).ambience_id == "underwater"
    with pytest.raises(ValidationError):
        AudioSettings.model_validate(_make_sample_settings(ambienceId="nightcore"))



def test_texture_fields_are_optional_and_validated() -> None:
    """Etapa 6.4: fita/chuva são opcionais, limitadas a 0–1 e somem do JSON valendo 0."""
    plain = AudioSettings.model_validate(_make_sample_settings())
    assert plain.rain_level == 0
    assert "rainLevel" not in plain.model_dump(by_alias=True)

    tape = AudioSettings.model_validate(_make_sample_settings(wowFlutter=0.5, tapeHiss=0.45))
    dumped = tape.model_dump(by_alias=True)
    assert dumped["wowFlutter"] == 0.5
    assert dumped["tapeHiss"] == 0.45
    with pytest.raises(ValidationError):
        AudioSettings.model_validate(_make_sample_settings(rainLevel=1.5))
