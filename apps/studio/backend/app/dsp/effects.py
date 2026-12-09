import math
from dataclasses import dataclass

import numpy as np
import pedalboard

from app.dsp.analyzer import measure_integrated_lufs
from app.dsp.ffmpeg_tools import apply_time_pitch
from app.dsp.textures import add_noise_textures, apply_wow_flutter
from app.schemas.audio_presets import AudioSettings, ReverbRoomType
from app.schemas.dsp import TimePitchEngine


@dataclass(frozen=True, slots=True)
class ReverbProfile:
    room_size: float
    damping: float
    width: float
    tail_seconds: float


REVERB_PROFILES: dict[ReverbRoomType, ReverbProfile] = {
    "none": ReverbProfile(room_size=0.0, damping=0.5, width=0.0, tail_seconds=0.0),
    "room": ReverbProfile(room_size=0.32, damping=0.58, width=0.80, tail_seconds=1.0),
    "hall": ReverbProfile(room_size=0.68, damping=0.48, width=0.92, tail_seconds=1.8),
    "cathedral": ReverbProfile(room_size=0.90, damping=0.36, width=1.00, tail_seconds=2.5),
    "dream": ReverbProfile(room_size=0.82, damping=0.28, width=1.00, tail_seconds=2.2),
}


@dataclass(frozen=True, slots=True)
class ProcessedAudio:
    audio: np.ndarray
    sample_rate: int
    tail_seconds: float
    time_pitch_engine: TimePitchEngine
    output_lufs: float | None
    output_peak: float


def _apply_soft_saturation(audio: np.ndarray, amount: float) -> np.ndarray:
    """Saturação analógica suave com ganho compensado para Lo-Fi e Rádio Antigo."""
    if amount <= 0.0:
        return audio
    drive = 1.0 + amount * 5.0
    norm = math.tanh(drive)
    saturated = np.tanh(audio * drive) / norm
    wet = min(0.85, max(0.0, amount))
    return np.ascontiguousarray((1.0 - wet) * audio + wet * saturated, dtype=np.float32)


def _apply_8d_panning(audio: np.ndarray, sample_rate: int, rate_hz: float) -> np.ndarray:
    """Movimento espacial estéreo suave (LFO senoidal com panning equal-power)."""
    samples = audio.shape[1]
    t = np.arange(samples, dtype=np.float32) / float(sample_rate)
    pan = 0.85 * np.sin(2.0 * math.pi * float(rate_hz) * t)
    angle = (pan + 1.0) * (math.pi / 4.0)
    gain_l = np.cos(angle).astype(np.float32)
    gain_r = np.sin(angle).astype(np.float32)

    mono = 0.5 * (audio[0] + audio[1])
    side = 0.5 * (audio[0] - audio[1])
    out_l = gain_l * mono * math.sqrt(2.0) + side * 0.5
    out_r = gain_r * mono * math.sqrt(2.0) - side * 0.5
    return np.ascontiguousarray(np.vstack([out_l, out_r]), dtype=np.float32)


def normalize_loudness_and_limit(
    audio: np.ndarray,
    sample_rate: int,
    target_lufs: float = -14.0,
    ceiling_db: float = -1.0,
) -> tuple[np.ndarray, float | None, float]:
    """Normaliza em torno de -14 LUFS e protege com Limiter (lookahead) + ajuste fino."""
    working = np.ascontiguousarray(
        np.nan_to_num(audio, nan=0.0, posinf=0.99, neginf=-0.99),
        dtype=np.float32,
    )
    current_lufs = measure_integrated_lufs(working, sample_rate)

    if current_lufs is not None and current_lufs > -60.0:
        gain_db = max(-24.0, min(18.0, float(target_lufs) - current_lufs))
        gain_linear = 10.0 ** (gain_db / 20.0)
        working = np.ascontiguousarray(working * gain_linear, dtype=np.float32)

    limiter = pedalboard.Pedalboard(
        [
            pedalboard.BrickwallLimiter(
                ceiling_db=float(ceiling_db),
                release_ms=100.0,
                lookahead_ms=5.0,
                true_peak=True,
            )
        ]
    )
    limited = limiter(working, float(sample_rate))

    # Segundo passe suave quando o limiter reduz transientes e afasta o loudness da meta.
    post_lufs = measure_integrated_lufs(limited, sample_rate)
    if post_lufs is not None and post_lufs > -60.0 and abs(float(target_lufs) - post_lufs) > 0.6:
        trim_db = max(-6.0, min(6.0, float(target_lufs) - post_lufs))
        trimmed = np.ascontiguousarray(limited * (10.0 ** (trim_db / 20.0)), dtype=np.float32)
        limited = limiter(trimmed, float(sample_rate))

    clipped_safe = np.clip(limited, -0.99, 0.99).astype(np.float32, copy=False)
    clipped_safe = np.ascontiguousarray(clipped_safe, dtype=np.float32)

    final_lufs = measure_integrated_lufs(clipped_safe, sample_rate)
    peak = float(np.max(np.abs(clipped_safe))) if clipped_safe.size else 0.0
    return clipped_safe, final_lufs, round(peak, 6)


def _apply_clean_reverb(
    audio: np.ndarray,
    sample_rate: int,
    settings: AudioSettings,
) -> np.ndarray:
    """Aplica reverb paralelo com corte passa-alta de 180 Hz só na cauda úmida para evitar lama."""
    if settings.reverb_room == "none" or settings.reverb_wet <= 0.0:
        return audio

    profile = REVERB_PROFILES[settings.reverb_room]
    wet = float(settings.reverb_wet)
    dry = max(0.35, 1.0 - wet * 0.45)

    wet_board = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=190.0),
            pedalboard.HighpassFilter(cutoff_frequency_hz=190.0),
            pedalboard.Reverb(
                room_size=profile.room_size,
                damping=profile.damping,
                width=profile.width,
                wet_level=wet,
                dry_level=0.0,
            ),
        ]
    )
    wet_signal = wet_board(audio, float(sample_rate))
    return np.ascontiguousarray(audio * dry + wet_signal, dtype=np.float32)


def _build_pedalboard_chain(
    settings: AudioSettings,
    *,
    deess_db: float = 0.0,
    include_reverb: bool = True,
) -> pedalboard.Pedalboard:
    plugins: list[pedalboard.Plugin] = []

    if settings.high_pass_hz > 20.5:
        plugins.append(pedalboard.HighpassFilter(cutoff_frequency_hz=float(settings.high_pass_hz)))
    if abs(settings.bass_boost_db) >= 0.05:
        plugins.append(
            pedalboard.LowShelfFilter(
                cutoff_frequency_hz=110.0,
                gain_db=float(settings.bass_boost_db),
                q=0.7071,
            )
        )
    if abs(settings.mid_gain_db) >= 0.05:
        plugins.append(
            pedalboard.PeakFilter(
                cutoff_frequency_hz=1000.0,
                gain_db=float(settings.mid_gain_db),
                q=0.9,
            )
        )
    if abs(settings.treble_gain_db) >= 0.05:
        plugins.append(
            pedalboard.HighShelfFilter(
                cutoff_frequency_hz=6500.0,
                gain_db=float(settings.treble_gain_db),
                q=0.7071,
            )
        )
    if deess_db >= 0.25:
        plugins.append(
            pedalboard.PeakFilter(
                cutoff_frequency_hz=6800.0,
                gain_db=-float(deess_db),
                q=1.6,
            )
        )
    if settings.low_pass_hz < 19950.0:
        plugins.append(pedalboard.LowpassFilter(cutoff_frequency_hz=float(settings.low_pass_hz)))

    if include_reverb and settings.reverb_room != "none" and settings.reverb_wet > 0.0:
        profile = REVERB_PROFILES[settings.reverb_room]
        wet = float(settings.reverb_wet)
        dry = max(0.35, 1.0 - wet * 0.45)
        plugins.append(
            pedalboard.Reverb(
                room_size=profile.room_size,
                damping=profile.damping,
                width=profile.width,
                wet_level=wet,
                dry_level=dry,
            )
        )

    return pedalboard.Pedalboard(plugins)


def process_audio_array(
    audio: np.ndarray,
    sample_rate: int,
    settings: AudioSettings,
    target_lufs: float = -14.0,
    ffmpeg_bin: str | None = None,
    *,
    deess_db: float = 0.0,
    limiter_ceiling_db: float = -1.0,
) -> ProcessedAudio:
    """Executa toda a cadeia DSP sobre um array estéreo (2, N) float32."""
    clean_input = np.ascontiguousarray(
        np.nan_to_num(audio, nan=0.0, posinf=0.99, neginf=-0.99),
        dtype=np.float32,
    )

    if not settings.enabled:
        bypass_audio = np.ascontiguousarray(np.clip(clean_input, -0.999, 0.999), dtype=np.float32)
        peak = float(np.max(np.abs(bypass_audio))) if bypass_audio.size else 0.0
        lufs = measure_integrated_lufs(bypass_audio, sample_rate)
        return ProcessedAudio(
            audio=bypass_audio,
            sample_rate=sample_rate,
            tail_seconds=0.0,
            time_pitch_engine="bypass",
            output_lufs=lufs,
            output_peak=round(peak, 6),
        )

    stretched, engine = apply_time_pitch(
        clean_input,
        sample_rate=sample_rate,
        speed=settings.speed,
        preserve_pitch=settings.preserve_pitch,
        pitch_semitones=settings.pitch_semitones,
        ffmpeg_bin=ffmpeg_bin,
    )

    tail_seconds = (
        REVERB_PROFILES[settings.reverb_room].tail_seconds
        if settings.reverb_room != "none" and settings.reverb_wet > 0.0
        else 0.0
    )
    if tail_seconds > 0.0:
        tail_samples = int(round(tail_seconds * sample_rate))
        silence = np.zeros((stretched.shape[0], tail_samples), dtype=np.float32)
        stretched = np.ascontiguousarray(np.hstack([stretched, silence]), dtype=np.float32)

    # Etapa 6.6: fita oscilando entra no começo da cadeia (igual à extensão)
    stretched = apply_wow_flutter(stretched, sample_rate, settings.wow_flutter)

    board = _build_pedalboard_chain(settings, deess_db=deess_db, include_reverb=False)
    working = board(stretched, float(sample_rate)) if len(board) > 0 else stretched
    working = _apply_clean_reverb(working, sample_rate, settings)

    if settings.saturation > 0.0:
        working = _apply_soft_saturation(working, settings.saturation)

    if settings.pan8d_enabled:
        working = _apply_8d_panning(working, sample_rate, settings.pan8d_rate_hz)

    # Etapa 6.6: chiado de fita, chuva e tempestade antes da normalização e do limiter
    working = add_noise_textures(working, sample_rate, settings, ffmpeg_bin=ffmpeg_bin)

    normalized, final_lufs, peak = normalize_loudness_and_limit(
        working,
        sample_rate=sample_rate,
        target_lufs=target_lufs,
        ceiling_db=limiter_ceiling_db,
    )

    return ProcessedAudio(
        audio=normalized,
        sample_rate=sample_rate,
        tail_seconds=tail_seconds,
        time_pitch_engine=engine,
        output_lufs=final_lufs,
        output_peak=peak,
    )
