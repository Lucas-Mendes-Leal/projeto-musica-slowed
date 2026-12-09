import math
from pathlib import Path

from app.dsp.ambience_groups import can_combine_ambiences, order_ambiences
from app.schemas.audio_presets import (
    AMBIENCE_PRESET_IDS,
    AUDIO_LIMITS,
    PRESET_IDS,
    REVERB_ROOM_TYPES,
    SPEED_PRESET_IDS,
    AudioSettings,
    OfficialPresetDefinition,
    PresetId,
    ReverbRoomType,
    load_official_presets,
)
from app.schemas.dsp import AudioAnalysisResult, AutoBpmRecommendationSchema

ROOM_LABELS_PT: dict[ReverbRoomType, str] = {
    "none": "sem eco",
    "room": "Quarto",
    "hall": "Salão",
    "cathedral": "Catedral",
    "dream": "Etéreo",
}


def _js_round(value: float) -> int:
    """Reproduz Math.round do JavaScript (empate .5 sempre arredonda para cima)."""
    return int(math.floor(value + 0.5))


def _round_to(value: float, decimals: int) -> float:
    factor = 10**decimals
    rounded = _js_round(value * factor) / factor
    return 0.0 if rounded == 0.0 else rounded


def _clamp_numeric(raw: object, field_name: str, decimals: int) -> float:
    bounds = AUDIO_LIMITS[field_name]
    if isinstance(raw, (int, float)) and not isinstance(raw, bool) and math.isfinite(raw):
        numeric = float(raw)
    else:
        numeric = float(bounds["default"])
    clamped = min(bounds["max"], max(bounds["min"], numeric))
    return _round_to(clamped, decimals)


def clamp_audio_settings(raw_settings: AudioSettings | dict[str, object]) -> AudioSettings:
    """Aplica exatamente os mesmos limites e arredondamentos de clampAudioSettings (TS)."""
    data = (
        raw_settings.model_dump(by_alias=True)
        if isinstance(raw_settings, AudioSettings)
        else raw_settings
    )

    raw_preset = data.get("presetId")
    preset_id: PresetId = (
        raw_preset if isinstance(raw_preset, str) and raw_preset in PRESET_IDS else "normal"
    )
    raw_room = data.get("reverbRoom")
    reverb_room: ReverbRoomType = (
        raw_room if isinstance(raw_room, str) and raw_room in REVERB_ROOM_TYPES else "none"
    )
    reverb_wet = (
        0.0
        if reverb_room == "none"
        else _clamp_numeric(data.get("reverbWet"), "reverbWet", 2)
    )

    enabled = data.get("enabled") if isinstance(data.get("enabled"), bool) else False
    preserve_pitch = (
        data.get("preservePitch") if isinstance(data.get("preservePitch"), bool) else True
    )
    pan8d_enabled = (
        data.get("pan8dEnabled") if isinstance(data.get("pan8dEnabled"), bool) else False
    )
    # Fase 6: o ambiente misturado só vale junto de um preset de velocidade (igual ao TS).
    raw_ambience = data.get("ambienceId")
    ambience_id = (
        raw_ambience
        # Etapa 7.7: tambem num personalizado (de Slowed/Nightcore), igual ao pacote
        if (preset_id in SPEED_PRESET_IDS or preset_id == "custom")
        and raw_ambience in AMBIENCE_PRESET_IDS
        else None
    )
    # Fase 7: o segundo só vale junto do primeiro, de outro grupo e em par liberado,
    # e os dois ficam sempre na ordem fixa dos grupos (igual ao TS).
    second_ambience_id = None
    raw_second = data.get("secondAmbienceId")
    if ambience_id is not None and can_combine_ambiences(ambience_id, raw_second):
        ambience_id, second_ambience_id = order_ambiences(ambience_id, raw_second)

    return AudioSettings(
        presetId=preset_id,
        enabled=enabled,
        speed=_clamp_numeric(data.get("speed"), "speed", 2),
        preservePitch=preserve_pitch,
        pitchSemitones=_clamp_numeric(data.get("pitchSemitones"), "pitchSemitones", 1),
        reverbRoom=reverb_room,
        reverbWet=reverb_wet,
        bassBoostDb=_clamp_numeric(data.get("bassBoostDb"), "bassBoostDb", 1),
        midGainDb=_clamp_numeric(data.get("midGainDb"), "midGainDb", 1),
        trebleGainDb=_clamp_numeric(data.get("trebleGainDb"), "trebleGainDb", 1),
        highPassHz=_clamp_numeric(data.get("highPassHz"), "highPassHz", 0),
        lowPassHz=_clamp_numeric(data.get("lowPassHz"), "lowPassHz", 0),
        saturation=_clamp_numeric(data.get("saturation"), "saturation", 2),
        pan8dEnabled=pan8d_enabled,
        pan8dRateHz=_clamp_numeric(data.get("pan8dRateHz"), "pan8dRateHz", 2),
        ambienceId=ambience_id,
        secondAmbienceId=second_ambience_id,
        # Etapa 6.4: texturas opcionais (0 = ausente, igual ao TypeScript)
        wowFlutter=_clamp_numeric(data.get("wowFlutter"), "wowFlutter", 2),
        tapeHiss=_clamp_numeric(data.get("tapeHiss"), "tapeHiss", 2),
        rainLevel=_clamp_numeric(data.get("rainLevel"), "rainLevel", 2),
        stormLevel=_clamp_numeric(data.get("stormLevel"), "stormLevel", 2),
    )


def _normalize_detected_bpm(detected_bpm: float | None) -> int | None:
    if (
        detected_bpm is None
        or isinstance(detected_bpm, bool)
        or not math.isfinite(detected_bpm)
    ):
        return None
    if detected_bpm < AUDIO_LIMITS["bpm"]["min"] or detected_bpm > AUDIO_LIMITS["bpm"]["max"]:
        return None
    return _js_round(detected_bpm)


def _describe_static_preset(preset_id: PresetId) -> str:
    descriptions: dict[str, str] = {
        "normal": (
            "Modo Normal mantém a música exatamente como no original, "
            "sem alterar velocidade ou eco."
        ),
        "8d-audio": (
            "O efeito 8D mantém a velocidade original da faixa e aplica "
            "movimento espacial com eco Etéreo."
        ),
        "muffled": "Quarto ao Lado aplica abafamento de parede (~950 Hz) com eco curto de Quarto.",
        "underwater": (
            "Debaixo d'Água aplica filtro profundo (~520 Hz) e eco Etéreo longo, "
            "preservando o clima submerso."
        ),
        "vintage-radio": (
            "Rádio Antigo filtra graves e agudos (380 Hz–3 kHz) "
            "com textura quente de rádio AM."
        ),
        "bass-boost": (
            "Bass Boosted mantém a velocidade original e reforça os graves (+7.0 dB) "
            "com limiter anti-estouro."
        ),
        "empty-mall": (
            "Shopping Vazio mantém a velocidade original com eco gigante de Catedral "
            "e agudos suaves (~7 kHz)."
        ),
        "concert-hall": (
            "Show ao Vivo mantém a velocidade original com eco de Salão grande, como numa arena."
        ),
        "phonk-drive": (
            "Phonk mantém a velocidade original com graves fortes (+6.5 dB) e saturação pesada, "
            "com limiter anti-estouro."
        ),
        "cassette": (
            "Fita Cassete mantém a velocidade original e imita uma fita K7: oscilação leve, "
            "chiado de fita e agudos gastos."
        ),
        "rain": (
            "Chuva mantém a velocidade original e junta uma chuva calma de verdade ao fundo, "
            "com eco leve de quarto."
        ),
        "storm": (
            "Tempestade mantém a velocidade original e junta chuva forte com trovões ao fundo."
        ),
    }
    return descriptions.get(
        preset_id,
        "Modo personalizado usa os ajustes manuais escolhidos por você.",
    )


def _get_preset_definition(
    preset_id: PresetId,
    schema_dir: Path | None = None,
) -> OfficialPresetDefinition:
    if preset_id == "custom":
        return OfficialPresetDefinition(
            id="custom",
            label="Personalizado",
            shortLabel="Personalizado",
            description="Ajuste manual criado pelo usuário.",
            family="neutral",
            settings=AudioSettings(
                presetId="custom",
                enabled=True,
                speed=1.0,
                preservePitch=True,
                pitchSemitones=0.0,
                reverbRoom="none",
                reverbWet=0.0,
                bassBoostDb=0.0,
                midGainDb=0.0,
                trebleGainDb=0.0,
                highPassHz=20.0,
                lowPassHz=20000.0,
                saturation=0.0,
                pan8dEnabled=False,
                pan8dRateHz=0.14,
            ),
            autoBpm=None,
        )

    presets = {item.id: item for item in load_official_presets(schema_dir)}
    return presets.get(preset_id, next(iter(presets.values())))


def compute_auto_settings(
    preset_id: PresetId,
    detected_bpm: float | None,
    schema_dir: Path | None = None,
) -> AutoBpmRecommendationSchema:
    """Calcula a calibração automática pelo BPM, espelhando computeAutoSettings (TS)."""
    preset = _get_preset_definition(preset_id, schema_dir)
    valid_bpm = _normalize_detected_bpm(detected_bpm)
    base_settings = clamp_audio_settings(preset.settings)

    if preset.auto_bpm is None:
        speed = base_settings.speed
        target_bpm = _js_round(valid_bpm * speed) if valid_bpm is not None else 0
        return AutoBpmRecommendationSchema(
            detectedBpm=valid_bpm,
            targetBpm=target_bpm,
            recommendedSpeed=speed,
            clamped=False,
            explanation=_describe_static_preset(preset.id),
            settings=base_settings,
        )

    auto = preset.auto_bpm
    if valid_bpm is None:
        return AutoBpmRecommendationSchema(
            detectedBpm=None,
            targetBpm=_js_round(auto.ideal_bpm),
            recommendedSpeed=base_settings.speed,
            clamped=False,
            explanation=(
                f"Não foi possível detectar o ritmo (BPM) com segurança; aplicamos o padrão "
                f"equilibrado de {preset.label} ({base_settings.speed:.2f}x)."
            ),
            settings=base_settings,
        )

    span = auto.reference_fast_bpm - auto.reference_slow_bpm
    raw_t = (valid_bpm - auto.reference_slow_bpm) / span if span > 0 else 0.5
    clamped = raw_t <= 0 or raw_t >= 1
    t_clamped = min(1.0, max(0.0, raw_t))

    recommended_speed = _round_to(auto.max_speed - t_clamped * (auto.max_speed - auto.min_speed), 2)
    target_bpm = _js_round(valid_bpm * recommended_speed)

    reverb_wet = base_settings.reverb_wet
    low_pass_hz = base_settings.low_pass_hz
    extra_note = ""

    if auto.direction == "slow":
        if base_settings.reverb_room == "none":
            extra_note = " Timbre limpo e grave sem eco."
        elif valid_bpm <= auto.reference_slow_bpm:
            reverb_wet = max(0.1, _round_to(base_settings.reverb_wet - 0.04, 2))
            extra_note = (
                f" Eco {ROOM_LABELS_PT[base_settings.reverb_room]} moderado "
                f"({_js_round(reverb_wet * 100)}%) para não embolar a batida."
            )
        else:
            extra_note = (
                f" Eco {ROOM_LABELS_PT[base_settings.reverb_room]} "
                f"({_js_round(reverb_wet * 100)}%) com proteção contra estouro ligada."
            )
    elif recommended_speed > 1.15:
        progress = min(1.0, max(0.0, (recommended_speed - 1.15) / (1.35 - 1.15)))
        progressive_cutoff = _js_round(17000 - progress * 2000)
        low_pass_hz = float(min(base_settings.low_pass_hz, progressive_cutoff))
        extra_note = (
            f" Filtro anti-chiado ajustado em {(low_pass_hz / 1000.0):.1f} kHz "
            "para evitar agudos estridentes."
        )

    updated_dict = base_settings.model_dump(by_alias=True)
    updated_dict.update(
        {
            "speed": recommended_speed,
            "reverbWet": reverb_wet,
            "lowPassHz": low_pass_hz,
        }
    )
    settings = clamp_audio_settings(updated_dict)

    if valid_bpm <= auto.reference_slow_bpm:
        pace_desc = "Música já lenta"
    elif valid_bpm >= auto.reference_fast_bpm:
        pace_desc = "Música agitada"
    else:
        pace_desc = "Ritmo médio"

    explanation = (
        f"{pace_desc} ({valid_bpm} BPM): {preset.label} calibrado para "
        f"{settings.speed:.2f}x (~{target_bpm} BPM).{extra_note}"
    )

    return AutoBpmRecommendationSchema(
        detectedBpm=valid_bpm,
        targetBpm=target_bpm,
        recommendedSpeed=settings.speed,
        clamped=clamped,
        explanation=explanation,
        settings=settings,
    )


def adapt_auto_recommendation_to_analysis(
    recommendation: AutoBpmRecommendationSchema,
    analysis: AudioAnalysisResult,
) -> tuple[AutoBpmRecommendationSchema, float]:
    """Refina a calibração automática pelo perfil espectral (subgrave, lama e sibilância)."""
    base = recommendation.settings
    if not base.enabled:
        return recommendation, 0.0

    updated = base.model_dump(by_alias=True)
    notes: list[str] = []
    deess_db = 0.0

    # 1. Subgrave já saturado (20-90 Hz > 45%): contém reforço excessivo e corta sub-rumble.
    if analysis.sub_bass_pct > 45.0 and (base.speed <= 0.96 or base.bass_boost_db > 0.0):
        sub_excess = min(1.0, (analysis.sub_bass_pct - 45.0) / 30.0)
        if base.preset_id == "bass-boost":
            updated["bassBoostDb"] = _round_to(
                max(1.5, float(updated["bassBoostDb"]) * (1.0 - 0.55 * sub_excess)),
                1,
            )
        else:
            extra_trim = 1.0 * sub_excess if analysis.sub_bass_pct >= 58.0 else 0.0
            if float(updated["bassBoostDb"]) > 0.0:
                updated["bassBoostDb"] = _round_to(
                    float(updated["bassBoostDb"]) * (1.0 - 0.85 * sub_excess) - extra_trim,
                    1,
                )
            elif base.speed < 0.95:
                updated["bassBoostDb"] = _round_to(
                    float(updated["bassBoostDb"]) - 1.2 * sub_excess,
                    1,
                )
        updated["highPassHz"] = max(
            float(updated["highPassHz"]),
            float(_js_round(24.0 + 14.0 * sub_excess)),
        )
        if base.reverb_room != "none" and float(updated["reverbWet"]) > 0.1:
            updated["reverbWet"] = max(
                0.08,
                _round_to(float(updated["reverbWet"]) - 0.04 * sub_excess, 2),
            )
        notes.append(" Subgrave intenso contido para evitar saturação.")

    # 2. Lama grave-média (150-350 Hz): suaviza médios-graves e eco em faixas carregadas.
    if analysis.muddiness_pct > 22.0:
        mud_excess = min(1.0, (analysis.muddiness_pct - 22.0) / 14.0)
        if base.reverb_room != "none" and float(updated["reverbWet"]) > 0.08:
            updated["reverbWet"] = max(
                0.08,
                _round_to(float(updated["reverbWet"]) - (0.04 + 0.06 * mud_excess), 2),
            )
        updated["midGainDb"] = _round_to(float(updated["midGainDb"]) - (0.8 + 0.8 * mud_excess), 1)
        if float(updated["bassBoostDb"]) > 0.5:
            updated["bassBoostDb"] = _round_to(float(updated["bassBoostDb"]) - 0.8 * mud_excess, 1)
        notes.append(" Eco e médios-graves suavizados para manter clareza.")
    elif base.speed <= 0.86 and analysis.muddiness_pct > 13.0 and base.reverb_room != "none":
        updated["midGainDb"] = _round_to(float(updated["midGainDb"]) - 0.5, 1)
        updated["reverbWet"] = min(float(updated["reverbWet"]), 0.30)

    # 3. Brilho ou sibilância elevada ao acelerar: aplica de-esser e corte suave.
    if base.speed >= 1.12 and (analysis.brightness_hz > 2400.0 or analysis.sibilance_pct >= 0.65):
        bright_ratio = max(0.0, (analysis.brightness_hz - 2400.0) / 1600.0)
        sib_ratio = max(0.0, (analysis.sibilance_pct - 0.6) / 2.4)
        sib_factor = min(1.0, max(0.25, max(bright_ratio, sib_ratio)))
        deess_db = round(2.5 + 3.5 * sib_factor, 2)
        safe_lpf = float(_js_round(15500.0 - 2500.0 * sib_factor))
        updated["lowPassHz"] = min(float(updated["lowPassHz"]), max(11500.0, safe_lpf))
        if float(updated["trebleGainDb"]) > 0.0:
            updated["trebleGainDb"] = _round_to(
                max(-1.0, float(updated["trebleGainDb"]) - 2.0 * sib_factor),
                1,
            )
        notes.append(" De-esser e filtro suave ativos para conter sibilância.")

    if not notes and deess_db == 0.0 and updated == base.model_dump(by_alias=True):
        return recommendation, 0.0

    adapted_settings = clamp_audio_settings(updated)
    adapted_rec = AutoBpmRecommendationSchema(
        detectedBpm=recommendation.detected_bpm,
        targetBpm=recommendation.target_bpm,
        recommendedSpeed=recommendation.recommended_speed,
        clamped=recommendation.clamped,
        explanation=f"{recommendation.explanation}{''.join(notes)}",
        settings=adapted_settings,
    )
    return adapted_rec, deess_db
