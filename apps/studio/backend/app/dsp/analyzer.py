import math

import librosa
import numpy as np
import pyloudnorm as pyln

from app.schemas.audio_presets import AUDIO_LIMITS
from app.schemas.dsp import AudioAnalysisResult, BrightnessLabel, EnergyLabel

MIN_BPM = AUDIO_LIMITS["bpm"]["min"]
MAX_BPM = AUDIO_LIMITS["bpm"]["max"]


def measure_integrated_lufs(audio: np.ndarray, sample_rate: int) -> float | None:
    """Mede loudness integrado em LUFS (ITU-R BS.1770) esperando shape (channels, samples)."""
    if audio.ndim != 2 or audio.shape[1] < int(sample_rate * 0.45):
        return None
    if float(np.max(np.abs(audio))) < 1e-5:
        return None

    meter = pyln.Meter(sample_rate)
    try:
        loudness = float(meter.integrated_loudness(audio.T.astype(np.float64)))
    except ValueError:
        return None

    if not math.isfinite(loudness) or loudness < -70.0:
        return None
    return round(loudness, 2)


def _classify_energy(energy_rms: float) -> EnergyLabel:
    if energy_rms < 0.06:
        return "calma"
    if energy_rms < 0.16:
        return "moderada"
    return "intensa"


def _classify_brightness(brightness_hz: float) -> BrightnessLabel:
    if brightness_hz < 1500.0:
        return "escura"
    if brightness_hz <= 3200.0:
        return "equilibrada"
    return "brilhante"


def _normalize_bpm_octave(raw_bpm: float) -> float | None:
    if not math.isfinite(raw_bpm) or raw_bpm <= 0:
        return None
    bpm = raw_bpm
    while bpm < MIN_BPM:
        bpm *= 2.0
    while bpm > MAX_BPM:
        bpm /= 2.0
    if MIN_BPM <= bpm <= MAX_BPM:
        return round(bpm, 1)
    return None


def _estimate_bpm_from_mono(mono: np.ndarray, sample_rate: int) -> float | None:
    duration = mono.shape[0] / sample_rate
    if duration < 1.5:
        return None

    onset_env = librosa.onset.onset_strength(y=mono, sr=sample_rate)
    if onset_env.size < 8 or float(np.max(onset_env)) <= 0.5:
        return None

    # Exclui o ataque inicial (~100 ms) para não confundir senoide contínua com batida rítmica.
    skip_frames = max(1, int((0.12 * sample_rate) / 512))
    steady_onset = onset_env[skip_frames:]
    if steady_onset.size < 8:
        return None

    steady_median = float(np.median(steady_onset))
    threshold = max(0.35, steady_median * 2.5 + 0.1)
    peaks = librosa.util.peak_pick(
        steady_onset,
        pre_max=3,
        post_max=3,
        pre_avg=5,
        post_avg=5,
        delta=threshold,
        wait=max(2, int((0.20 * sample_rate) / 512)),
    )
    if peaks.size < 3:
        return None

    tempo_values = librosa.feature.tempo(onset_envelope=onset_env, sr=sample_rate)
    if tempo_values.size == 0:
        return None
    return _normalize_bpm_octave(float(np.atleast_1d(tempo_values)[0]))


def analyze_audio(audio: np.ndarray, sample_rate: int) -> AudioAnalysisResult:
    """Analisa duração, BPM real, energia RMS, brilho espectral e loudness (LUFS)."""
    mono = (
        np.mean(audio, axis=0).astype(np.float32)
        if audio.ndim == 2
        else audio.astype(np.float32)
    )
    channels = audio.shape[0] if audio.ndim == 2 else 1
    duration_seconds = round(mono.shape[0] / sample_rate, 3)
    energy_rms = round(float(np.sqrt(np.mean(mono ** 2))), 4) if mono.size else 0.0

    if energy_rms < 1e-4:
        return AudioAnalysisResult(
            durationSeconds=duration_seconds,
            sampleRate=sample_rate,
            channels=channels,
            detectedBpm=None,
            energyRms=energy_rms,
            brightnessHz=0.0,
            energyLabel="calma",
            brightnessLabel="escura",
            integratedLufs=None,
        )

    centroid = librosa.feature.spectral_centroid(y=mono, sr=sample_rate)
    brightness_hz = round(float(np.mean(centroid)), 1) if centroid.size else 0.0
    detected_bpm = _estimate_bpm_from_mono(mono, sample_rate)
    integrated_lufs = measure_integrated_lufs(
        audio if audio.ndim == 2 else np.vstack([mono, mono]),
        sample_rate,
    )

    return AudioAnalysisResult(
        durationSeconds=duration_seconds,
        sampleRate=sample_rate,
        channels=channels,
        detectedBpm=detected_bpm,
        energyRms=energy_rms,
        brightnessHz=brightness_hz,
        energyLabel=_classify_energy(energy_rms),
        brightnessLabel=_classify_brightness(brightness_hz),
        integratedLufs=integrated_lufs,
    )
