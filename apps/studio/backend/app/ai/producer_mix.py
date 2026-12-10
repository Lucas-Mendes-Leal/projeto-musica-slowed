"""Mixagem "de produtor" para a troca de estilo: voz original e base gerada no mesmo mundo.

Números tirados de 10 versões Lo-Fi de produtores (docs/pesquisa-lofi-pares.md) e validados na
escuta às cegas R0c (docs/pesquisa-estilo-lofi.md). Na R0c, só esta mixagem, sobre a mesma base
gerada, subiu Harmonia/Encaixe/Soa Lo-Fi de 3,3/3,6/3,7 para 3,7/4,3/4,4:

- mistura inteira abafada (energia acima de 2 kHz ~2 %) e grave reforçado;
- bateria e instrumento do meio mais altos;
- voz alguns dB **abaixo** da base, limpa de restos, no mesmo ambiente (reverb) da base;
- dinâmica mais uniforme (compressão suave) e saturação de fita.

O volume final e o *limiter* ficam com ``normalize_loudness_and_limit`` (proteção auditiva).
"""

from __future__ import annotations

from dataclasses import dataclass

import librosa
import numpy as np
import pedalboard

from app.dsp.analyzer import measure_integrated_lufs

SAMPLE_RATE = 44100


@dataclass(frozen=True, slots=True)
class ProducerMixSettings:
    """Regulagem da mixagem de produtor de um estilo."""

    drums_db: float
    other_db: float
    vocal_under_bed_db: float
    low_shelf_hz: float
    low_shelf_db: float
    lowpass_hz: float
    high_shelf_hz: float
    high_shelf_db: float
    room_send_vocal: float = 0.18
    room_send_other: float = 0.06
    duck_db: float = 1.5


LOFI_PRODUCER_MIX = ProducerMixSettings(
    drums_db=3.5,
    other_db=5.0,
    vocal_under_bed_db=4.0,
    low_shelf_hz=100.0,
    low_shelf_db=7.0,
    lowpass_hz=3200.0,
    high_shelf_hz=6000.0,
    high_shelf_db=-4.0,
)


def _db_gain(db: float) -> float:
    return float(10 ** (db / 20.0))


def _rms(audio: np.ndarray) -> float:
    return float(np.sqrt(np.mean(np.square(audio)))) if audio.size else 0.0


def _fit(audio: np.ndarray, n: int) -> np.ndarray:
    if audio.shape[1] >= n:
        return np.ascontiguousarray(audio[:, :n], dtype=np.float32)
    return np.pad(audio, ((0, 0), (0, n - audio.shape[1]))).astype(np.float32)


def clean_vocal(vocal: np.ndarray, sr: int = SAMPLE_RATE) -> np.ndarray:
    """Tira restos da música original na voz separada (vazamento entre frases, cauda de eco).

    Expansor para baixo guiado pelo envelope da própria voz: o que fica muito abaixo do nível
    das frases desce até 18 dB.
    """
    mono = np.abs(vocal).mean(0)
    if mono.size < sr // 10 or float(mono.max()) < 1e-6:
        return np.ascontiguousarray(vocal, dtype=np.float32)
    hop = 64
    win = max(1, int(0.02 * sr))
    env = np.sqrt(np.convolve(mono**2, np.ones(win) / win, mode="same"))[::hop] + 1e-7
    level_db = 20 * np.log10(env)
    active = level_db[level_db > np.percentile(level_db, 60)]
    threshold = float(np.median(active)) - 16.0 if active.size else -50.0
    target = 10 ** (np.maximum(np.minimum(level_db - threshold, 0.0) * 1.5, -18.0) / 20)
    a_att = np.exp(-hop / (0.005 * sr))
    a_rel = np.exp(-hop / (0.09 * sr))
    smooth = np.empty_like(target)
    g = 1.0
    for i, t in enumerate(target):
        coef = a_att if t > g else a_rel
        g = coef * g + (1 - coef) * t
        smooth[i] = g
    gain = np.interp(np.arange(vocal.shape[1]), np.arange(len(smooth)) * hop, smooth)
    return (vocal * gain[None, :]).astype(np.float32)


def duck_under_vocal(
    bed: np.ndarray, vocal: np.ndarray, depth_db: float, sr: int = SAMPLE_RATE
) -> np.ndarray:
    """A base desce um pouco quando há voz (devagar, sem bombear)."""
    hop = 512
    env = librosa.feature.rms(y=vocal.mean(0), frame_length=2048, hop_length=hop)[0]
    env = env / (env.max() + 1e-9)
    size = max(1, int(0.25 * sr / hop))
    env = np.convolve(env, np.ones(size) / size, mode="same")
    gain_db = -depth_db * np.clip(env * 2.0, 0.0, 1.0)
    gain = 10 ** (np.interp(np.arange(bed.shape[1]), np.arange(len(env)) * hop, gain_db) / 20)
    return (bed * gain[None, :]).astype(np.float32)


def align_stems_to_beats(
    stems: dict[str, np.ndarray], beats: np.ndarray, sr: int = SAMPLE_RATE
) -> tuple[dict[str, np.ndarray], float]:
    """Desloca a base gerada (atraso fixo) para as batidas dela caírem nas da original."""
    if beats.size < 4:
        return stems, 0.0
    bed = sum(stems.values())
    hop = 512
    env = librosa.onset.onset_strength(y=np.mean(bed, axis=0), sr=sr, hop_length=hop)
    fps = sr / hop
    beat_len = float(np.median(np.diff(beats)))

    def score(lag: float) -> float:
        idx = ((beats + lag) * fps).astype(int)
        idx = idx[(idx >= 0) & (idx < len(env))]
        return float(env[idx].mean()) if len(idx) else 0.0

    lags = np.arange(-0.6 * beat_len, 0.6 * beat_len, 0.005)
    best = float(lags[int(np.argmax([score(lag) for lag in lags]))])
    shift = int(round(best * sr))

    def move(audio: np.ndarray) -> np.ndarray:
        if shift > 0:
            return np.pad(audio[:, shift:], ((0, 0), (0, shift))).astype(np.float32)
        if shift < 0:
            return np.pad(audio[:, :shift], ((0, 0), (-shift, 0))).astype(np.float32)
        return audio

    return {name: move(arr) for name, arr in stems.items()}, best


def shared_room(send: np.ndarray, sr: int = SAMPLE_RATE) -> np.ndarray:
    """Um só ambiente para voz e base (mesma sala, cauda escura)."""
    return pedalboard.Pedalboard(
        [
            pedalboard.Reverb(room_size=0.32, damping=0.8, wet_level=1.0, dry_level=0.0, width=0.7),
            pedalboard.LowpassFilter(cutoff_frequency_hz=3000.0),
        ]
    )(send, float(sr))


def producer_vocal(vocals: np.ndarray, sr: int = SAMPLE_RATE) -> np.ndarray:
    """Voz limpa, sem graves, comprimida e levemente saturada (o abafado vem do bus)."""
    dry = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=150.0),
            pedalboard.Compressor(threshold_db=-22.0, ratio=3.0, attack_ms=8.0, release_ms=120.0),
        ]
    )(clean_vocal(vocals, sr), float(sr))
    return (np.tanh(dry * 1.6) / np.tanh(1.6)).astype(np.float32)


def producer_bus(
    mix: np.ndarray, settings: ProducerMixSettings, sr: int = SAMPLE_RATE
) -> np.ndarray:
    """Mistura inteira: grave reforçado, abafada, dinâmica mais uniforme e saturação de fita."""
    board = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=25.0),
            pedalboard.LowShelfFilter(
                cutoff_frequency_hz=settings.low_shelf_hz, gain_db=settings.low_shelf_db, q=0.7
            ),
            pedalboard.LowpassFilter(cutoff_frequency_hz=settings.lowpass_hz),
            pedalboard.HighShelfFilter(
                cutoff_frequency_hz=settings.high_shelf_hz, gain_db=settings.high_shelf_db, q=0.7
            ),
            pedalboard.Compressor(threshold_db=-20.0, ratio=2.0, attack_ms=30.0, release_ms=250.0),
        ]
    )
    out = board(np.ascontiguousarray(mix, dtype=np.float32), float(sr))
    level = _rms(out)
    if level > 1e-6:
        out = out * (0.12 / level)  # ~−18 dBFS antes da fita
    return np.ascontiguousarray(np.tanh(out * 1.3) / 1.3, dtype=np.float32)


def mix_producer_style(
    *,
    stems: dict[str, np.ndarray],
    vocals: np.ndarray | None,
    settings: ProducerMixSettings,
    beats: np.ndarray | None = None,
    vocal_gain_db: float = 0.0,
    sr: int = SAMPLE_RATE,
) -> np.ndarray:
    """Monta a versão final: stems da base gerada (drums/bass/other) + voz original.

    ``stems`` vem da separação da base gerada, **sem** a voz que a IA recriou. ``beats`` são as
    batidas da original (em segundos), usadas para prender a base à grade da voz.
    ``vocal_gain_db`` desloca a voz em relação ao ponto padrão (controle "mistura da voz").
    """
    n = max(arr.shape[1] for arr in stems.values())
    parts = {name: _fit(np.asarray(arr, dtype=np.float32), n) for name, arr in stems.items()}
    if beats is not None:
        parts, _ = align_stems_to_beats(parts, np.asarray(beats, dtype=np.float64), sr)
    silent = np.zeros((2, n), dtype=np.float32)
    other = parts.get("other", silent) * _db_gain(settings.other_db)
    bed = (
        parts.get("drums", silent) * _db_gain(settings.drums_db) + parts.get("bass", silent) + other
    )
    if vocals is None or _rms(vocals) < 1e-5:
        return producer_bus(bed + settings.room_send_other * shared_room(other, sr), settings, sr)
    v = producer_vocal(_fit(np.asarray(vocals, dtype=np.float32), n), sr)
    lv, lb = measure_integrated_lufs(v, sr), measure_integrated_lufs(bed, sr)
    if lv is not None and lb is not None:
        v = v * _db_gain(lb - settings.vocal_under_bed_db - lv + vocal_gain_db)
    bed = duck_under_vocal(bed, v, settings.duck_db, sr)
    send = settings.room_send_vocal * v + settings.room_send_other * other
    return producer_bus(bed + v + shared_room(send, sr), settings, sr)
