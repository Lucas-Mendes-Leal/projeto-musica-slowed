"""Etapa 6.6: Fita Cassete, Chuva e Tempestade no motor Python (exportação do Estúdio V3).

Espelha a extensão (``apps/extension/src/audio/textureNoise.ts`` e ``rainTextures.ts``):
- Fita: atraso modulado (*wow* lento + *flutter* rápido) e chiado de fita filtrado.
- Chuva/Tempestade: os mesmos loops CC0 da extensão (créditos em
  ``apps/extension/public/textures/CREDITOS.md``), no mesmo lugar em relação à música:
  nível 0,5 = 14 LU abaixo dela (aprovado de ouvido). Como na exportação WAV da extensão, vale
  o volume médio da faixa inteira.

As texturas entram antes da normalização final (-14 LUFS) e do limiter, então a proporção
entre música e textura é calculada sobre o volume da música naquele ponto.
"""

import logging
import math
from pathlib import Path

import numpy as np
from scipy.signal import butter, resample_poly, sosfilt

from app.config import DEFAULT_TEXTURES_DIR
from app.dsp.analyzer import measure_integrated_lufs
from app.dsp.ffmpeg_tools import decode_audio_stereo
from app.schemas.audio_presets import AudioSettings

logger = logging.getLogger(__name__)

# Mesmos valores de TEXTURE_CONFIG (textureNoise.ts)
WOW_BASE_DELAY_SECONDS = 0.012
WOW_RATE_HZ = 0.55
WOW_DEPTH_SECONDS = 0.0046
FLUTTER_RATE_HZ = 6.5
FLUTTER_DEPTH_SECONDS = 0.000073
TAPE_HISS_MAX_GAIN = 0.012
TAPE_HISS_HIGH_PASS_HZ = 1500.0
TAPE_HISS_LOW_PASS_HZ = 7000.0
HISS_AMPLITUDE = 0.43

# Mesmos valores de RAIN_TEXTURES / RAIN_LEVEL_CONFIG (rainTextures.ts)
RAIN_FILES = {"rain": ("rain-calm.ogg", -20.0), "storm": ("rain-storm.ogg", -24.0)}
RAIN_OFFSET_LU_AT_HALF = -14.0
MIN_MUSIC_LUFS = -40.0
MAX_MUSIC_LUFS = -6.0
RAIN_MAX_GAIN = 1.0
# A extensão toca a música no volume original do site (perto de -14 LUFS); o chiado foi
# calibrado ali, então aqui ele acompanha a música a partir dessa referência.
HISS_REFERENCE_LUFS = -14.0

_LOOP_CACHE: dict[tuple[str, int, str], np.ndarray] = {}


def has_textures(settings: AudioSettings) -> bool:
    return (
        settings.wow_flutter > 0
        or settings.tape_hiss > 0
        or settings.rain_level > 0
        or settings.storm_level > 0
    )


def apply_wow_flutter(audio: np.ndarray, sample_rate: int, amount: float) -> np.ndarray:
    """Fita oscilando: lê o áudio com um atraso que ondula (efeito Doppler = tom ondulando)."""
    if amount <= 0.0:
        return audio
    n = audio.shape[1]
    t = np.arange(n, dtype=np.float64) / float(sample_rate)
    delay = WOW_BASE_DELAY_SECONDS + amount * (
        WOW_DEPTH_SECONDS * np.sin(2.0 * math.pi * WOW_RATE_HZ * t)
        + FLUTTER_DEPTH_SECONDS * np.sin(2.0 * math.pi * FLUTTER_RATE_HZ * t)
    )
    read_pos = np.arange(n, dtype=np.float64) - delay * sample_rate
    positions = np.arange(n, dtype=np.float64)
    out = np.vstack(
        [np.interp(read_pos, positions, channel, left=0.0, right=0.0) for channel in audio]
    )
    return np.ascontiguousarray(out, dtype=np.float32)


def generate_tape_hiss(frames: int, sample_rate: int, seed: int = 0x5EED) -> np.ndarray:
    """Chiado de fita estéreo: ruído branco filtrado entre 1,5 kHz e 7 kHz (semente fixa)."""
    rng = np.random.default_rng(seed)
    noise = (rng.random((2, frames)) * 2.0 - 1.0) * HISS_AMPLITUDE
    nyquist_safe_lp = min(TAPE_HISS_LOW_PASS_HZ, 0.45 * sample_rate)
    sos_hp = butter(2, TAPE_HISS_HIGH_PASS_HZ, btype="high", fs=sample_rate, output="sos")
    sos_lp = butter(2, nyquist_safe_lp, btype="low", fs=sample_rate, output="sos")
    return sosfilt(sos_lp, sosfilt(sos_hp, noise, axis=-1), axis=-1).astype(np.float32)


def compute_rain_gain(kind: str, level: float, music_lufs: float | None) -> float:
    """Igual a computeRainGain (TS): 0,5 → 14 LU abaixo da música; cada dobro soma 6 dB."""
    if level <= 0.0 or not math.isfinite(level):
        return 0.0
    music = music_lufs if music_lufs is not None and math.isfinite(music_lufs) else -16.0
    music = min(MAX_MUSIC_LUFS, max(MIN_MUSIC_LUFS, music))
    offset = RAIN_OFFSET_LU_AT_HALF + 20.0 * math.log10(level / 0.5)
    gain_db = music + offset - RAIN_FILES[kind][1]
    return min(RAIN_MAX_GAIN, 10.0 ** (gain_db / 20.0))


def load_rain_loop(
    kind: str,
    sample_rate: int,
    textures_dir: Path | None = None,
    ffmpeg_bin: str | None = None,
) -> np.ndarray | None:
    """Loop de chuva já na taxa da música (cache por tipo e taxa). None se faltar o arquivo."""
    directory = textures_dir or DEFAULT_TEXTURES_DIR
    key = (kind, sample_rate, str(directory))
    if key in _LOOP_CACHE:
        return _LOOP_CACHE[key]
    path = directory / RAIN_FILES[kind][0]
    try:
        loop, loop_rate = decode_audio_stereo(path, ffmpeg_bin=ffmpeg_bin)
    except (FileNotFoundError, RuntimeError, OSError) as exc:
        logger.warning("Textura de chuva indisponível (%s): %s", path.name, exc)
        return None
    if loop_rate != sample_rate:
        divisor = math.gcd(int(sample_rate), int(loop_rate))
        loop = resample_poly(loop, sample_rate // divisor, loop_rate // divisor, axis=-1)
    loop = np.ascontiguousarray(loop, dtype=np.float32)
    _LOOP_CACHE[key] = loop
    return loop


def _tile(loop: np.ndarray, frames: int) -> np.ndarray:
    repeats = int(math.ceil(frames / loop.shape[1]))
    return np.tile(loop, (1, repeats))[:, :frames]


def add_noise_textures(
    audio: np.ndarray,
    sample_rate: int,
    settings: AudioSettings,
    *,
    textures_dir: Path | None = None,
    ffmpeg_bin: str | None = None,
) -> np.ndarray:
    """Soma chiado, chuva e tempestade à música (antes da normalização e do limiter)."""
    wants_noise = settings.tape_hiss > 0 or settings.rain_level > 0 or settings.storm_level > 0
    if not wants_noise or audio.shape[1] == 0:
        return audio
    frames = audio.shape[1]
    music_lufs = measure_integrated_lufs(audio, sample_rate)
    out = audio.astype(np.float32, copy=True)

    if settings.tape_hiss > 0:
        reference = music_lufs if music_lufs is not None else HISS_REFERENCE_LUFS
        scale = 10.0 ** ((reference - HISS_REFERENCE_LUFS) / 20.0)
        gain = settings.tape_hiss * TAPE_HISS_MAX_GAIN * scale
        out += generate_tape_hiss(frames, sample_rate) * np.float32(gain)

    for kind, level in (("rain", settings.rain_level), ("storm", settings.storm_level)):
        if level <= 0:
            continue
        loop = load_rain_loop(kind, sample_rate, textures_dir, ffmpeg_bin)
        if loop is None:
            continue
        gain = compute_rain_gain(kind, level, music_lufs)
        out += _tile(loop, frames) * np.float32(gain)

    return np.ascontiguousarray(out, dtype=np.float32)
