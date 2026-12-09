"""Fases 6 e 7: mistura de um preset de velocidade com 1 ou 2 presets de ambiente.

Espelho exato de ``combinePresets`` / ``mixAmbienceIntoSettings`` / ``combinedPresetLabel`` de
``packages/audio-presets/src/presets.ts`` (fonte única). A paridade é conferida contra
``packages/audio-presets/schema/preset-combinations.json`` (1 ambiente) e
``preset-pair-combinations.json`` (2 ambientes), gerados pelo TypeScript.
"""

from pathlib import Path

from app.dsp.ambience_groups import can_combine_ambiences, order_ambiences
from app.dsp.auto_bpm import _round_to, clamp_audio_settings
from app.schemas.audio_presets import (
    AMBIENCE_PRESET_IDS,
    SPEED_PRESET_IDS,
    AudioSettings,
    OfficialPresetDefinition,
    load_official_presets,
)

COMBINATION_LIMITS = {"maxReverbWet": 0.6, "maxBassBoostDb": 7.0, "maxSaturation": 0.45}
TEXTURE_FIELDS = ("wowFlutter", "tapeHiss", "rainLevel", "stormLevel")


def _presets(schema_dir: Path | None) -> dict[str, OfficialPresetDefinition]:
    return {item.id: item for item in load_official_presets(schema_dir)}


def is_speed_preset_id(value: object) -> bool:
    return isinstance(value, str) and value in SPEED_PRESET_IDS


def is_ambience_preset_id(value: object) -> bool:
    return isinstance(value, str) and value in AMBIENCE_PRESET_IDS


def _resolve_ambiences(ambience_id: str, second_ambience_id: str | None) -> list[str]:
    """Ambientes da mistura na ordem fixa; segundo inválido ou bloqueado é ignorado."""
    if second_ambience_id is None or not can_combine_ambiences(ambience_id, second_ambience_id):
        return [ambience_id]
    return list(order_ambiences(ambience_id, second_ambience_id))


def _wet(settings: AudioSettings) -> float:
    return 0.0 if settings.reverb_room == "none" else settings.reverb_wet


def mix_ambience_into_settings(
    base: AudioSettings,
    ambience_id: str,
    schema_dir: Path | None = None,
    second_ambience_id: str | None = None,
) -> AudioSettings:
    """Mistura 1 ou 2 ambientes em configurações já prontas de um preset de velocidade
    (ex.: o modo Automático, que ajusta a velocidade pelo BPM). Outra base volta sem mudança."""
    if not is_speed_preset_id(base.preset_id) or not is_ambience_preset_id(ambience_id):
        return base
    speed = base
    presets = _presets(schema_dir)
    ids = _resolve_ambiences(ambience_id, second_ambience_id)
    ambiences = [presets[item].settings for item in ids]
    lead = ambiences[0]

    # Um só eco: o mais forte (empate fica com o ambiente que vem depois)
    reverb_source = speed
    for ambience in ambiences:
        if _wet(ambience) >= _wet(reverb_source):
            reverb_source = ambience
    reverb_room = reverb_source.reverb_room
    reverb_wet = (
        0.0
        if reverb_room == "none"
        else min(
            COMBINATION_LIMITS["maxReverbWet"],
            max(_wet(speed), *(_wet(a) for a in ambiences)),
        )
    )

    bass_cuts = [a.bass_boost_db for a in ambiences if a.bass_boost_db < 0]
    bass_boost_db = (
        min(bass_cuts)
        if bass_cuts
        else min(
            COMBINATION_LIMITS["maxBassBoostDb"],
            max(speed.bass_boost_db, *(a.bass_boost_db for a in ambiences)),
        )
    )
    pan_source = next((a for a in ambiences if a.pan8d_enabled), lead)

    dumps = [a.model_dump(by_alias=True) for a in ambiences]
    textures = {}
    for field in TEXTURE_FIELDS:
        value = max(0.0, *(d.get(field, 0) for d in dumps))
        if value > 0:
            textures[field] = value

    return AudioSettings(
        presetId=speed.preset_id,
        enabled=True,
        speed=speed.speed,
        preservePitch=speed.preserve_pitch,
        pitchSemitones=speed.pitch_semitones,
        reverbRoom=reverb_room,
        reverbWet=_round_to(reverb_wet, 2),
        bassBoostDb=_round_to(bass_boost_db, 1),
        midGainDb=lead.mid_gain_db,
        trebleGainDb=lead.treble_gain_db,
        highPassHz=max(speed.high_pass_hz, *(a.high_pass_hz for a in ambiences)),
        lowPassHz=min(speed.low_pass_hz, *(a.low_pass_hz for a in ambiences)),
        saturation=min(
            COMBINATION_LIMITS["maxSaturation"],
            max(speed.saturation, *(a.saturation for a in ambiences)),
        ),
        pan8dEnabled=pan_source.pan8d_enabled,
        pan8dRateHz=pan_source.pan8d_rate_hz,
        ambienceId=ids[0],
        secondAmbienceId=ids[1] if len(ids) > 1 else None,
        **textures,
    )


def combine_presets(
    speed_id: str,
    ambience_id: str | None,
    schema_dir: Path | None = None,
    second_ambience_id: str | None = None,
) -> AudioSettings:
    """Junta um preset de velocidade com 1 ou 2 ambientes (regras seguras das Fases 6 e 7)."""
    presets = _presets(schema_dir)
    if ambience_id is None:
        return presets[speed_id].settings
    if speed_id == "normal":
        return presets[ambience_id].settings
    return mix_ambience_into_settings(
        presets[speed_id].settings, ambience_id, schema_dir, second_ambience_id
    )


def combined_preset_label(
    speed_id: str,
    ambience_id: str | None,
    schema_dir: Path | None = None,
    second_ambience_id: str | None = None,
) -> str:
    """Nome para mostrar, ex.: "Nightcore + Debaixo d'Água" ou "Slowed + Bass Boosted + Chuva"."""
    presets = _presets(schema_dir)
    if ambience_id is None:
        return presets[speed_id].short_label
    if speed_id == "normal":
        return presets[ambience_id].short_label
    ids = _resolve_ambiences(ambience_id, second_ambience_id)
    return " + ".join([presets[speed_id].short_label, *(presets[i].short_label for i in ids)])


def apply_ambience_after_auto(
    auto_settings: AudioSettings,
    requested: AudioSettings,
    schema_dir: Path | None = None,
) -> AudioSettings:
    """Modo Automático: a velocidade vem do BPM, o ambiente pedido continua junto."""
    clamped = clamp_audio_settings(requested)
    if clamped.ambience_id is None:
        return auto_settings
    return mix_ambience_into_settings(
        auto_settings, clamped.ambience_id, schema_dir, clamped.second_ambience_id
    )
