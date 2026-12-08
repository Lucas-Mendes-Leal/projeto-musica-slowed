import time
from dataclasses import dataclass
from pathlib import Path

import numpy as np
import pedalboard
import soundfile as sf

from app.ai.stem_separator import load_separation_manifest
from app.dsp.effects import REVERB_PROFILES, _apply_soft_saturation, normalize_loudness_and_limit
from app.dsp.ffmpeg_tools import apply_time_pitch, encode_audio_file
from app.dsp.metadata import extract_metadata_and_cover
from app.schemas.dsp import DspOutputFormat
from app.schemas.producer import StemChannelSettings

MUSICAL_STEM_ORDER = ("vocals", "drums", "bass", "other", "guitar", "piano")


@dataclass(frozen=True, slots=True)
class StemMixResult:
    """Resultado em disco e métricas técnicas da mixagem Stem-Aware."""

    output_path: Path
    output_format: DspOutputFormat
    sample_rate: int
    duration_seconds: float
    output_lufs: float | None
    output_peak: float
    clipped: bool
    elapsed_seconds: float


def _apply_stereo_width(audio: np.ndarray, width: float) -> np.ndarray:
    if abs(width - 1.0) < 1e-3:
        return audio
    mono = 0.5 * (audio[0] + audio[1])
    side = 0.5 * (audio[0] - audio[1]) * float(width)
    return np.ascontiguousarray(np.vstack([mono + side, mono - side]), dtype=np.float32)


def _load_musical_stems(sep_dir: Path, stem_names: list[str]) -> tuple[dict[str, np.ndarray], int]:
    stems: dict[str, np.ndarray] = {}
    sample_rate = 44100
    for name in stem_names:
        if name == "no_vocals":
            continue
        wav_path = sep_dir / f"{name}.wav"
        if not wav_path.is_file():
            continue
        data, sr = sf.read(str(wav_path), dtype="float32", always_2d=True)
        sample_rate = int(sr)
        stereo = np.vstack([data[:, 0], data[:, 0]]) if data.shape[1] == 1 else data[:, :2].T
        stems[name] = np.ascontiguousarray(stereo, dtype=np.float32)

    if not stems:
        raise RuntimeError("Nenhum arquivo WAV de stem musical foi encontrado para mixagem.")
    return stems, sample_rate


def _select_active_stems(
    stems: dict[str, np.ndarray],
    channels: dict[str, StemChannelSettings],
) -> list[str]:
    ordered = [name for name in MUSICAL_STEM_ORDER if name in stems] + [
        name for name in stems if name not in MUSICAL_STEM_ORDER
    ]
    any_solo = any(channels[name].solo for name in ordered if name in channels)
    active: list[str] = []
    for name in ordered:
        cfg = channels.get(name, StemChannelSettings())
        if cfg.mute:
            continue
        if any_solo and not cfg.solo:
            continue
        active.append(name)

    if not active:
        raise ValueError(
            "Pelo menos uma faixa (stem) precisa estar ativa para renderizar a mixagem."
        )
    return active


def _apply_clean_stem_reverb(
    audio: np.ndarray,
    sample_rate: int,
    cfg: StemChannelSettings,
) -> np.ndarray:
    """Aplica reverb paralelo com corta-graves duplo (190 Hz) só na cauda úmida do stem."""
    if cfg.reverb_room == "none" or cfg.reverb_wet <= 0.0:
        return audio

    profile = REVERB_PROFILES[cfg.reverb_room]
    wet = float(cfg.reverb_wet)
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


def _build_stem_pedalboard(
    stem_name: str,
    cfg: StemChannelSettings,
    *,
    sub_bass_boost_db: float,
    drum_punch: float,
) -> pedalboard.Pedalboard:
    plugins: list[pedalboard.Plugin] = []

    if stem_name == "bass":
        cutoff = max(28.0, float(cfg.high_pass_hz))
        plugins.append(pedalboard.HighpassFilter(cutoff_frequency_hz=cutoff))
        if abs(sub_bass_boost_db) >= 0.05:
            plugins.append(
                pedalboard.LowShelfFilter(
                    cutoff_frequency_hz=85.0,
                    gain_db=float(sub_bass_boost_db),
                    q=0.7071,
                )
            )
    elif cfg.high_pass_hz > 20.5:
        plugins.append(pedalboard.HighpassFilter(cutoff_frequency_hz=float(cfg.high_pass_hz)))

    if stem_name == "drums" and drum_punch > 0.01:
        punch = float(drum_punch)
        plugins.append(
            pedalboard.Compressor(
                threshold_db=-16.0,
                ratio=2.0 + punch * 2.5,
                attack_ms=8.0,
                release_ms=90.0,
            )
        )
        plugins.append(
            pedalboard.LowShelfFilter(
                cutoff_frequency_hz=100.0,
                gain_db=punch * 2.2,
                q=0.7071,
            )
        )
        plugins.append(
            pedalboard.HighShelfFilter(
                cutoff_frequency_hz=3500.0,
                gain_db=punch * 1.8,
                q=0.7071,
            )
        )

    if cfg.low_pass_hz < 19950.0:
        plugins.append(pedalboard.LowpassFilter(cutoff_frequency_hz=float(cfg.low_pass_hz)))

    return pedalboard.Pedalboard(plugins)


def mix_stems_producer(
    stems_dir: Path,
    separation_id: str,
    output_path: Path,
    *,
    channels: dict[str, StemChannelSettings] | None = None,
    output_format: DspOutputFormat = "mp3",
    speed: float = 0.85,
    preserve_pitch: bool = False,
    pitch_semitones: float = 0.0,
    sub_bass_boost_db: float = 3.0,
    drum_punch: float = 0.35,
    target_lufs: float = -14.0,
    preserve_metadata: bool = True,
    metadata_source_path: Path | None = None,
    ffmpeg_bin: str | None = None,
    ffprobe_bin: str | None = None,
) -> StemMixResult:
    """Executa cadeia Stem-Aware independente por instrumento e masteriza em -14 LUFS."""
    started = time.perf_counter()
    sep_dir, manifest = load_separation_manifest(stems_dir, separation_id)
    stem_arrays, sample_rate = _load_musical_stems(
        sep_dir,
        [item.stem_name for item in manifest.stems],
    )
    resolved_channels = channels or {}
    active_stems = _select_active_stems(stem_arrays, resolved_channels)

    processed_parts: list[np.ndarray] = []
    for name in active_stems:
        cfg = resolved_channels.get(name, StemChannelSettings())
        working, _ = apply_time_pitch(
            stem_arrays[name],
            sample_rate=sample_rate,
            speed=speed,
            preserve_pitch=preserve_pitch,
            pitch_semitones=pitch_semitones,
            ffmpeg_bin=ffmpeg_bin,
        )

        tail_seconds = (
            REVERB_PROFILES[cfg.reverb_room].tail_seconds
            if cfg.reverb_room != "none" and cfg.reverb_wet > 0.0
            else 0.0
        )
        if tail_seconds > 0.0:
            pad_samples = int(round(tail_seconds * sample_rate))
            silence = np.zeros((2, pad_samples), dtype=np.float32)
            working = np.ascontiguousarray(np.hstack([working, silence]), dtype=np.float32)

        board = _build_stem_pedalboard(
            name,
            cfg,
            sub_bass_boost_db=sub_bass_boost_db,
            drum_punch=drum_punch,
        )
        if len(board) > 0:
            working = board(working, float(sample_rate))
        working = _apply_clean_stem_reverb(working, sample_rate, cfg)

        if cfg.saturation > 0.0:
            working = _apply_soft_saturation(working, cfg.saturation)

        working = _apply_stereo_width(working, cfg.stereo_width)
        if abs(cfg.gain_db) >= 0.01:
            linear_gain = float(10.0 ** (cfg.gain_db / 20.0))
            working = np.ascontiguousarray(working * linear_gain, dtype=np.float32)

        processed_parts.append(working)

    max_len = max(part.shape[1] for part in processed_parts)
    summed = np.zeros((2, max_len), dtype=np.float32)
    for part in processed_parts:
        summed[:, : part.shape[1]] += part

    normalized, final_lufs, peak = normalize_loudness_and_limit(
        summed,
        sample_rate=sample_rate,
        target_lufs=target_lufs,
        ceiling_db=(-1.5 if output_format == "mp3" else -1.0),
    )

    metadata = None
    cover_art = None
    if preserve_metadata and metadata_source_path is not None and metadata_source_path.is_file():
        metadata, cover_art = extract_metadata_and_cover(
            metadata_source_path,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )

    exported_path = encode_audio_file(
        normalized,
        sample_rate=sample_rate,
        output_path=output_path,
        output_format=output_format,
        ffmpeg_bin=ffmpeg_bin,
        metadata=metadata,
        cover_art=cover_art,
    )

    elapsed = round(time.perf_counter() - started, 2)
    duration_seconds = round(normalized.shape[1] / float(sample_rate), 3)
    return StemMixResult(
        output_path=exported_path,
        output_format=output_format,
        sample_rate=sample_rate,
        duration_seconds=duration_seconds,
        output_lufs=final_lufs,
        output_peak=peak,
        clipped=(peak > 1.0),
        elapsed_seconds=elapsed,
    )
