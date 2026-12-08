import math

import librosa
import numpy as np
import pyloudnorm as pyln
from scipy.stats import lognorm

from app.schemas.audio_presets import AUDIO_LIMITS
from app.schemas.dsp import AudioAnalysisResult, BrightnessLabel, EnergyLabel

MIN_BPM = AUDIO_LIMITS["bpm"]["min"]
MAX_BPM = AUDIO_LIMITS["bpm"]["max"]
KRUMHANSL_MAJOR = np.array(
    [6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88],
    dtype=np.float64,
)
KRUMHANSL_MINOR = np.array(
    [6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17],
    dtype=np.float64,
)
PITCH_NAMES = ("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")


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


def _compute_spectral_bands(mono: np.ndarray, sample_rate: int) -> tuple[float, float, float]:
    """Calcula energia percentual em subgrave (20-90 Hz), lama (150-350 Hz) e sibilância."""
    if mono.size < 1024:
        return 0.0, 0.0, 0.0

    stft_power = np.abs(librosa.stft(mono, n_fft=4096, hop_length=1024)) ** 2
    freqs = librosa.fft_frequencies(sr=sample_rate, n_fft=4096)
    total = float(np.sum(stft_power)) + 1e-12

    def band_pct(low_hz: float, high_hz: float) -> float:
        mask = (freqs >= low_hz) & (freqs <= high_hz)
        energy = float(np.sum(stft_power[mask, :])) if np.any(mask) else 0.0
        return round(min(100.0, max(0.0, (energy / total) * 100.0)), 2)

    return (
        band_pct(20.0, 90.0),
        band_pct(150.0, 350.0),
        band_pct(5000.0, 8500.0),
    )


def _estimate_bpm_from_mono(mono: np.ndarray, sample_rate: int) -> float | None:
    duration = mono.shape[0] / sample_rate
    if duration < 1.5:
        return None

    onset_env = librosa.onset.onset_strength(y=mono, sr=sample_rate)
    if onset_env.size < 8 or float(np.max(onset_env)) <= 0.5:
        return None

    # Exclui o ataque inicial (~120 ms) para não confundir senoide contínua com batida rítmica.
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
    raw_bpm = _normalize_bpm_octave(float(np.atleast_1d(tempo_values)[0]))
    if raw_bpm is None:
        return None

    # Anti-2x: baladas lentas (70-75 BPM) com colcheias geram pico em 140-150 BPM,
    # porém com autocorrelação moderada (< 0.70) e pulso forte na metade (lag_half).
    if raw_bpm >= 135.0:
        centered = onset_env - float(np.mean(onset_env))
        energy = float(np.dot(centered, centered))
        if energy > 1e-8:
            fps = sample_rate / 512.0
            lag_raw = max(1, int(round((60.0 / raw_bpm) * fps)))
            lag_half = max(1, int(round((60.0 / (raw_bpm / 2.0)) * fps)))
            ac_raw = (
                float(np.dot(centered[:-lag_raw], centered[lag_raw:])) / energy
                if lag_raw < centered.size
                else 0.0
            )
            ac_half = (
                float(np.dot(centered[:-lag_half], centered[lag_half:])) / energy
                if lag_half < centered.size
                else 0.0
            )
            if 0.0 < ac_raw < 0.70 and ac_half >= 0.80 * ac_raw:
                tempo_low_values = librosa.feature.tempo(
                    onset_envelope=onset_env,
                    sr=sample_rate,
                    prior=lognorm(s=0.6, scale=95.0),
                )
                if tempo_low_values.size > 0:
                    low_bpm = _normalize_bpm_octave(float(np.atleast_1d(tempo_low_values)[0]))
                    if (
                        low_bpm is not None
                        and abs(low_bpm - (raw_bpm / 2.0)) / (raw_bpm / 2.0) <= 0.08
                    ):
                        return low_bpm

    return raw_bpm


def detect_keyscale(audio: np.ndarray, sample_rate: int) -> str | None:
    """Estima tom e escala musical (ex.: 'Eb minor', 'C major') via perfil cromático CQT."""
    if sample_rate <= 0:
        return None
    mono = (
        np.mean(audio, axis=0).astype(np.float32)
        if audio.ndim == 2
        else np.asarray(audio, dtype=np.float32).reshape(-1)
    )
    if mono.size < int(sample_rate):
        return None
    if float(np.sqrt(np.mean(mono ** 2))) < 1e-4:
        return None

    max_samples = int(45 * sample_rate)
    if mono.size > max_samples:
        mid = mono.size // 2
        half = max_samples // 2
        mono = mono[mid - half : mid - half + max_samples]

    try:
        chroma = librosa.feature.chroma_cqt(y=mono, sr=sample_rate, hop_length=1024)
    except ValueError:
        return None

    if chroma.size == 0:
        return None
    profile = np.mean(chroma, axis=1).astype(np.float64)
    norm = float(np.linalg.norm(profile))
    if not math.isfinite(norm) or norm <= 1e-9:
        return None
    profile = profile / norm

    best_corr = -2.0
    best_name: str | None = None
    for shift in range(12):
        for mode, template in (("major", KRUMHANSL_MAJOR), ("minor", KRUMHANSL_MINOR)):
            rotated = np.roll(template, shift)
            corr = float(np.corrcoef(profile, rotated)[0, 1])
            if math.isfinite(corr) and corr > best_corr:
                best_corr = corr
                best_name = f"{PITCH_NAMES[shift]} {mode}"
    return best_name


def analyze_audio(audio: np.ndarray, sample_rate: int) -> AudioAnalysisResult:
    """Analisa duração, BPM real, energia RMS, brilho espectral, bandas e loudness (LUFS)."""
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
            subBassPct=0.0,
            muddinessPct=0.0,
            sibilancePct=0.0,
        )

    centroid = librosa.feature.spectral_centroid(y=mono, sr=sample_rate)
    brightness_hz = round(float(np.mean(centroid)), 1) if centroid.size else 0.0
    detected_bpm = _estimate_bpm_from_mono(mono, sample_rate)
    sub_bass_pct, muddiness_pct, sibilance_pct = _compute_spectral_bands(mono, sample_rate)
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
        subBassPct=sub_bass_pct,
        muddinessPct=muddiness_pct,
        sibilancePct=sibilance_pct,
    )
