"""Fase 6: mistura de um preset de velocidade com um de ambiente.

Espelho exato de ``combinePresets`` / ``mixAmbienceIntoSettings`` / ``combinedPresetLabel`` de
``packages/audio-presets/src/presets.ts`` (fonte única). A paridade é conferida contra
``packages/audio-presets/schema/preset-combinations.json``, gerado pelo TypeScript.
"""

from pathlib import Path

from app.dsp.auto_bpm import _round_to, clamp_audio_settings
from app.schemas.audio_presets import (
    AMBIENCE_PRESET_IDS,
    SPEED_PRESET_IDS,
    AudioSettings,
    OfficialPresetDefinition,
    load_official_presets,
)

COMBINATION_LIMITS = {"maxReverbWet": 0.6, "maxBassBoostDb": 7.0}
TEXTURE_FIELDS = ("wowFlutter", "tapeHiss", "rainLevel", "stormLevel")


def _presets(schema_dir: Path | None) -> dict[str, OfficialPresetDefinition]:
    return {item.id: item for item in load_official_presets(schema_dir)}


def is_speed_preset_id(value: object) -> bool:
    return isinstance(value, str) and value in SPEED_PRESET_IDS


def is_ambience_preset_id(value: object) -> bool:
    return isinstance(value, str) and value in AMBIENCE_PRESET_IDS


def mix_ambience_into_settings(
    base: AudioSettings,
    ambience_id: str,
    schema_dir: Path | None = None,
) -> AudioSettings:
    """Mistura um ambiente em configurações já prontas de um preset de velocidade
    (ex.: o modo Automático, que ajusta a velocidade pelo BPM). Outra base volta sem mudança."""
    if not is_speed_preset_id(base.preset_id) or not is_ambience_preset_id(ambience_id):
        return base
    speed = base
    ambience = _presets(schema_dir)[ambience_id].settings

    speed_wet = 0.0 if speed.reverb_room == "none" else speed.reverb_wet
    ambience_wet = 0.0 if ambience.reverb_room == "none" else ambience.reverb_wet
    reverb_source = ambience if ambience_wet >= speed_wet else speed
    reverb_room = reverb_source.reverb_room
    reverb_wet = (
        0.0
        if reverb_room == "none"
        else min(COMBINATION_LIMITS["maxReverbWet"], max(speed_wet, ambience_wet))
    )
    bass_boost_db = (
        ambience.bass_boost_db
        if ambience.bass_boost_db < 0
        else min(
            COMBINATION_LIMITS["maxBassBoostDb"],
            max(speed.bass_boost_db, ambience.bass_boost_db),
        )
    )

    ambience_data = ambience.model_dump(by_alias=True)
    textures = {
        field: ambience_data[field] for field in TEXTURE_FIELDS if ambience_data.get(field, 0) > 0
    }
    return AudioSettings(
        presetId=speed.preset_id,
        enabled=True,
        speed=speed.speed,
        preservePitch=speed.preserve_pitch,
        pitchSemitones=speed.pitch_semitones,
        reverbRoom=reverb_room,
        reverbWet=_round_to(reverb_wet, 2),
        bassBoostDb=_round_to(bass_boost_db, 1),
        midGainDb=ambience.mid_gain_db,
        trebleGainDb=ambience.treble_gain_db,
        highPassHz=max(speed.high_pass_hz, ambience.high_pass_hz),
        lowPassHz=min(speed.low_pass_hz, ambience.low_pass_hz),
        saturation=max(speed.saturation, ambience.saturation),
        pan8dEnabled=ambience.pan8d_enabled,
        pan8dRateHz=ambience.pan8d_rate_hz,
        ambienceId=ambience_id,
        **textures,
    )


def combine_presets(
    speed_id: str,
    ambience_id: str | None,
    schema_dir: Path | None = None,
) -> AudioSettings:
    """Junta um preset de velocidade com um de ambiente (regras seguras da Fase 6)."""
    presets = _presets(schema_dir)
    if ambience_id is None:
        return presets[speed_id].settings
    if speed_id == "normal":
        return presets[ambience_id].settings
    return mix_ambience_into_settings(presets[speed_id].settings, ambience_id, schema_dir)


def combined_preset_label(
    speed_id: str,
    ambience_id: str | None,
    schema_dir: Path | None = None,
) -> str:
    """Nome para mostrar, ex.: "Nightcore + Debaixo d'Água"."""
    presets = _presets(schema_dir)
    if ambience_id is None:
        return presets[speed_id].short_label
    if speed_id == "normal":
        return presets[ambience_id].short_label
    return f"{presets[speed_id].short_label} + {presets[ambience_id].short_label}"


def apply_ambience_after_auto(
    auto_settings: AudioSettings,
    requested: AudioSettings,
    schema_dir: Path | None = None,
) -> AudioSettings:
    """Modo Automático: a velocidade vem do BPM, o ambiente pedido continua junto."""
    ambience_id = clamp_audio_settings(requested).ambience_id
    if ambience_id is None:
        return auto_settings
    return mix_ambience_into_settings(auto_settings, ambience_id, schema_dir)
