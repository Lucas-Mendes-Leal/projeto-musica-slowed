"""Benchmark real na RTX 3060 (Demucs + Mix Stem-Aware + MusicGen Melody FP16)."""

from __future__ import annotations

import json
import tempfile
import time
from pathlib import Path

import numpy as np
import soundfile as sf

from app.ai.gpu_runtime import detect_gpu_capabilities
from app.ai.stem_mixer import mix_stems_producer
from app.ai.stem_separator import separate_audio_to_stems, unload_demucs_cache
from app.ai.style_catalog import get_style_recipe
from app.ai.style_transfer import run_style_transfer


def make_synthetic_song(target_path: Path, duration_seconds: float = 30.0) -> Path:
    """Gera música sintética de 30s (bateria + baixo + harmonia + voz) para benchmark offline."""
    sample_rate = 44100
    n_samples = int(duration_seconds * sample_rate)
    t = np.arange(n_samples, dtype=np.float32) / float(sample_rate)

    beat_hz = 2.0  # 120 BPM
    beat_phase = (t * beat_hz) % 1.0
    kick = 0.45 * np.sin(2.0 * np.pi * (55.0 + 95.0 * np.exp(-32.0 * beat_phase)) * t) * np.exp(
        -12.0 * beat_phase
    )
    bass = 0.25 * np.sin(2.0 * np.pi * 65.41 * t)
    chord = 0.16 * (
        np.sin(2.0 * np.pi * 261.63 * t)
        + np.sin(2.0 * np.pi * 329.63 * t)
        + np.sin(2.0 * np.pi * 392.00 * t)
    )
    melody = 0.20 * np.sin(2.0 * np.pi * (523.25 + 65.0 * np.sin(2.0 * np.pi * 0.5 * t)) * t)

    left = np.clip(kick + bass + chord + melody, -0.95, 0.95)
    right = np.clip(kick + bass + 0.92 * chord + 1.04 * melody, -0.95, 0.95)
    stereo = np.ascontiguousarray(np.vstack([left, right]).T, dtype=np.float32)

    target_path.parent.mkdir(parents=True, exist_ok=True)
    sf.write(str(target_path), stereo, sample_rate, subtype="PCM_16", format="WAV")
    return target_path


def main() -> int:
    caps = detect_gpu_capabilities()
    report: dict[str, object] = {
        "capabilities": caps.model_dump(by_alias=True),
        "trackDurationSeconds": 30.0,
        "demucs": None,
        "stemMix": None,
        "musicgenMelody": None,
    }

    with tempfile.TemporaryDirectory(prefix="slowcore-bench-") as tmp_dir:
        tmp_path = Path(tmp_dir)
        song_path = make_synthetic_song(tmp_path / "synthetic-30s.wav", duration_seconds=30.0)
        stems_dir = tmp_path / "stems"

        print("[1/3] Rodando Demucs (htdemucs) em 30s de áudio...")
        manifest = separate_audio_to_stems(
            source_path=song_path,
            stems_dir=stems_dir,
            model_name="htdemucs",
            device_pref="auto",
            shifts=1,
            title="Synthetic 30s",
        )
        realtime_factor = round(30.0 / max(0.01, manifest.elapsed_seconds), 2)
        report["demucs"] = {
            "model": manifest.model_name,
            "device": manifest.device_used,
            "elapsedSeconds": manifest.elapsed_seconds,
            "realtimeFactor": realtime_factor,
            "peakVramMb": manifest.peak_vram_mb,
            "stemsCount": len(manifest.stems),
        }

        print("[2/3] Rodando mixagem Stem-Aware (slowed-producer)...")
        recipe = get_style_recipe("slowed-producer")
        mix_result = mix_stems_producer(
            stems_dir=stems_dir,
            separation_id=manifest.separation_id,
            output_path=tmp_path / "mix-slowed-producer.wav",
            channels=recipe.channels,
            output_format="wav",
            speed=recipe.default_speed,
            preserve_pitch=recipe.preserve_pitch,
            sub_bass_boost_db=recipe.sub_bass_boost_db,
            drum_punch=recipe.drum_punch,
            target_lufs=-14.0,
        )
        report["stemMix"] = {
            "elapsedSeconds": mix_result.elapsed_seconds,
            "outputDurationSeconds": mix_result.duration_seconds,
            "outputLufs": mix_result.output_lufs,
            "outputPeak": mix_result.output_peak,
            "clipped": mix_result.clipped,
        }

        unload_demucs_cache()

        print("[3/3] Rodando MusicGen Melody FP16 (jazz-lounge, 10s + voz original)...")
        started_mg = time.perf_counter()
        try:
            mg_result = run_style_transfer(
                stems_dir=stems_dir,
                output_path=tmp_path / "musicgen-jazz-10s.wav",
                style_id="jazz-lounge",
                engine="musicgen-melody",
                separation_id=manifest.separation_id,
                source_path=song_path,
                keep_original_vocals=True,
                vocal_blend=0.8,
                max_duration_seconds=10.0,
                guidance_scale=3.5,
                output_format="wav",
                device_pref="auto",
            )
            report["musicgenMelody"] = {
                "status": "ok",
                "device": mg_result.device_used,
                "elapsedSeconds": mg_result.elapsed_seconds,
                "totalWithMixSeconds": round(time.perf_counter() - started_mg, 2),
                "peakVramMb": mg_result.peak_vram_mb,
                "outputDurationSeconds": mg_result.duration_seconds,
                "outputLufs": mg_result.output_lufs,
                "outputPeak": mg_result.output_peak,
            }
        except Exception as exc:
            report["musicgenMelody"] = {
                "status": "error",
                "error": str(exc),
                "elapsedSeconds": round(time.perf_counter() - started_mg, 2),
            }

    print("=== BENCHMARK_JSON_START ===")
    print(json.dumps(report, indent=2, ensure_ascii=False))
    print("=== BENCHMARK_JSON_END ===")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
