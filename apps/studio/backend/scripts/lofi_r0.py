# ruff: noqa: E501  (script de pesquisa com HTML da ficha embutido)
"""Fase 9 · Etapa R0: teste de "seguir ou parar" da troca de estilo Lo-Fi.

Experimentos comparados às cegas (docs/plano-pesquisa-estilo-lofi.md, §4 R0):

- G0: motor de hoje (ACE-Step 1.5 Turbo, tarefa *cover*, voz original colada).
- G1: ACE-Step 1.5 **base 2B**, tarefa **complete**, recebendo **só a voz** (RTX 3060).
- G2: o mesmo com o modelo XL, gerado no Colab (``g2-finish`` termina aqui).
- G3: "Lo-Fi de produtor" sem IA generativa: voz e harmonia originais + bateria Lo-Fi
  sintetizada por código, presa à grade de batidas da música.

As faixas ficam em ``data/lofi-r0/manifest.json`` (fora do Git) e aparecem só como T1…T8.
Este script não guarda nomes de faixas.

Uso (na pasta apps/studio/backend):
    .venv/Scripts/python.exe scripts/lofi_r0.py prepare
    .venv/Scripts/python.exe scripts/lofi_r0.py g0
    .venv/Scripts/python.exe scripts/lofi_r0.py g1 [--seeds 3] [--steps 40]
    .venv/Scripts/python.exe scripts/lofi_r0.py g3
    .venv/Scripts/python.exe scripts/lofi_r0.py colab-pack   (entrada do caderno lofi_r0_colab.ipynb)
    .venv/Scripts/python.exe scripts/lofi_r0.py g2-finish
    .venv/Scripts/python.exe scripts/lofi_r0.py g5m   (só mixagem de produtor sobre a base do G0)
    .venv/Scripts/python.exe scripts/lofi_r0.py g5    (G0 regulado: guia sem voz + texto + força 0,65)
    .venv/Scripts/python.exe scripts/lofi_r0.py metrics [--groups ...]
    .venv/Scripts/python.exe scripts/lofi_r0.py blind --groups ... --out escuta-x --tag x

Serve para **qualquer estilo** (docs/manual-novo-estilo.md):
    LOFI_R0_WORK=data/estilo-jazz   pasta de trabalho (manifest.json, clips/, out/)
    LOFI_R0_STYLE=jazz-lounge       receita do catálogo usada por g0, g6 e app
    .venv/Scripts/python.exe scripts/lofi_r0.py app --group A1 [--strength 0.65]
        [--vocal-free] [--prompt "..."] [--mix-file mix.json | --no-mix]
    (gera um grupo pelo motor do app, do jeito que o app faz, mudando só o que for pedido)
"""

from __future__ import annotations

import argparse
import json
import os
import random
import sys
import time
from pathlib import Path

import librosa
import numpy as np
import pedalboard
import soundfile as sf

BACKEND_DIR = Path(__file__).resolve().parents[1]
REPO_DIR = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(BACKEND_DIR))

from app.dsp.analyzer import detect_keyscale, measure_integrated_lufs  # noqa: E402
from app.dsp.effects import normalize_loudness_and_limit  # noqa: E402
from app.dsp.ffmpeg_tools import decode_audio_stereo  # noqa: E402

SR = 44100
GEN_SR = 48000
CLIP_SECONDS = 30.0
# LOFI_R0_WORK troca a pasta de trabalho (ex.: data/lofi-r0e), com manifesto e trechos próprios.
WORK = REPO_DIR / os.environ.get("LOFI_R0_WORK", "data/lofi-r0")
# Receita do catálogo testada por g0, g6 e app (o padrão é o Lo-Fi, onde a pesquisa começou).
STYLE_ID = os.environ.get("LOFI_R0_STYLE", "lofi-chillhop")
CLIPS = WORK / "clips"
OUT = WORK / "out"
TARGET_LUFS = -14.0
CEILING_DB = -1.0

BASE_MODEL_ID = "Runware/acestep-v15-base-diffusers"
XL_BASE_MODEL_ID = "ACE-Music/acestep-v15-xl-base-diffusers"
LOFI_PROMPT = (
    "lofi hip hop, chillhop, warm Rhodes electric piano, mellow jazzy seventh chords, "
    "dusty boom bap drums with lazy swing, soft round bass, vinyl crackle, tape warmth, "
    "relaxed, cozy, late night"
)
COMPLETE_TRACKS = ["drums", "bass", "keyboard"]
GROUPS = ("G0", "G1", "G1o", "G2", "G3", "G4", "G5m", "G5", "G6r", "G6a", "G6b")


# ---------------------------------------------------------------- utilidades


def load_manifest() -> dict[str, dict]:
    return json.loads((WORK / "manifest.json").read_text(encoding="utf-8"))


def write_wav(path: Path, audio: np.ndarray, sr: int = SR) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    sf.write(str(path), np.ascontiguousarray(audio.T, dtype=np.float32), sr, subtype="FLOAT")


def read_wav(path: Path) -> np.ndarray:
    data, sr = sf.read(str(path), dtype="float32", always_2d=True)
    audio = np.ascontiguousarray(data.T)
    if audio.shape[0] == 1:
        audio = np.vstack([audio, audio])
    if sr != SR:
        audio = np.vstack([librosa.resample(ch, orig_sr=sr, target_sr=SR) for ch in audio])
    return audio.astype(np.float32)


def fit_length(audio: np.ndarray, n: int) -> np.ndarray:
    if audio.shape[1] >= n:
        return audio[:, :n]
    return np.pad(audio, ((0, 0), (0, n - audio.shape[1])))


def rms(audio: np.ndarray) -> float:
    return float(np.sqrt(np.mean(np.square(audio)))) if audio.size else 0.0


def finish(audio: np.ndarray) -> tuple[np.ndarray, float | None, float]:
    """−14 LUFS com limiter (proteção auditiva, igual ao Estúdio)."""
    return normalize_loudness_and_limit(audio, SR, target_lufs=TARGET_LUFS, ceiling_db=CEILING_DB)


def demucs_stems(audio: np.ndarray, sr: int = SR) -> dict[str, np.ndarray]:
    from app.ai.gpu_runtime import resolve_compute_device
    from app.ai.stem_separator import _demucs_separate_arrays

    device = resolve_compute_device("auto")
    return _demucs_separate_arrays(audio, sr, "htdemucs", device, 1)


def lofi_vocal(vocals: np.ndarray, wet: float = 0.2) -> np.ndarray:
    """Tratamento Lo-Fi básico da voz, o mesmo em G1, G2 e G3 (comparação justa)."""
    board = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=150.0),
            pedalboard.LowpassFilter(cutoff_frequency_hz=7200.0),
            pedalboard.Compressor(threshold_db=-20.0, ratio=3.0, attack_ms=8.0, release_ms=120.0),
        ]
    )
    dry = board(vocals, SR)
    warm = np.tanh(dry * 1.6) / np.tanh(1.6)  # saturação leve de fita
    reverb = pedalboard.Pedalboard(
        [
            pedalboard.Reverb(
                room_size=0.38, damping=0.75, wet_level=1.0, dry_level=0.0, width=0.8
            ),
            pedalboard.LowpassFilter(cutoff_frequency_hz=4500.0),
        ]
    )(warm, SR)
    return (0.85 * warm + wet * reverb).astype(np.float32)


def place_vocal(bed: np.ndarray, vocal: np.ndarray, vocal_over_bed_db: float = 2.0) -> np.ndarray:
    """Equilibra a base para a voz ficar ~2 dB acima (em RMS) e soma."""
    v, b = rms(vocal), rms(bed)
    if v > 1e-5 and b > 1e-6:
        bed = bed * ((v / (10 ** (vocal_over_bed_db / 20))) / b)
    return (bed + vocal).astype(np.float32)


# ------------------------------------------------------------------ prepare


def choose_offset(vocals: np.ndarray | None, mix: np.ndarray, duration: float) -> float:
    """Janela de 30 s com mais voz e mais energia (costuma ser o refrão)."""
    hop = SR
    mix_r = librosa.feature.rms(y=mix.mean(0), frame_length=hop, hop_length=hop)[0]
    score = mix_r / (mix_r.max() + 1e-9)
    if vocals is not None:
        voc_r = librosa.feature.rms(y=vocals.mean(0), frame_length=hop, hop_length=hop)[0]
        n = min(len(voc_r), len(score))
        score = 0.4 * score[:n] + 0.6 * (voc_r[:n] / (voc_r.max() + 1e-9))
    win = int(CLIP_SECONDS)
    first = 15 if duration > 75 else 0
    last = int(duration - CLIP_SECONDS - (10 if duration > 75 else 0))
    best, best_s = first, -1.0
    for start in range(first, max(first + 1, last)):
        s = float(np.mean(score[start : start + win]))
        if s > best_s:
            best, best_s = start, s
    return float(best)


def cmd_prepare(_: argparse.Namespace) -> None:
    manifest = load_manifest()
    for code, item in manifest.items():
        clip_dir = CLIPS / code
        if (clip_dir / "analysis.json").is_file():
            print(f"{code}: já preparado")
            continue
        t0 = time.time()
        audio, sr = decode_audio_stereo(REPO_DIR / item["source"])
        if sr != SR:
            audio = np.vstack([librosa.resample(ch, orig_sr=sr, target_sr=SR) for ch in audio])
        duration = audio.shape[1] / SR
        stems = demucs_stems(audio)
        vocals_full = None if item.get("instrumental") else stems["vocals"]
        offset = float(item.get("offset") or choose_offset(vocals_full, audio, duration))
        # alinha o começo a uma batida
        tempo, beats = librosa.beat.beat_track(y=audio.mean(0), sr=SR, units="time")
        later = [b for b in beats if b >= offset]
        if later:
            offset = float(later[0])
        a, b = int(offset * SR), int(offset * SR) + int(CLIP_SECONDS * SR)
        clip = {name: fit_length(arr[:, a:b], b - a) for name, arr in stems.items()}
        clip["mix"] = fit_length(audio[:, a:b], b - a)
        for name, arr in clip.items():
            write_wav(clip_dir / f"{name}.wav", arr)
        harmonic = clip["bass"] + clip["other"]
        clip_tempo, clip_beats = librosa.beat.beat_track(y=clip["mix"].mean(0), sr=SR, units="time")
        analysis = {
            "offsetSeconds": round(offset, 3),
            "bpmFull": round(float(np.atleast_1d(tempo)[0]), 2),
            "bpmClip": round(float(np.atleast_1d(clip_tempo)[0]), 2),
            "keyscale": detect_keyscale(harmonic, SR),
            "beats": [round(float(x), 4) for x in clip_beats],
            "instrumental": bool(item.get("instrumental")),
            "peakSourceDb": round(float(20 * np.log10(np.max(np.abs(clip["mix"])) + 1e-9)), 2),
        }
        (clip_dir / "analysis.json").write_text(json.dumps(analysis, indent=2), encoding="utf-8")
        print(
            f"{code}: offset {offset:.1f}s, {analysis['bpmClip']} BPM, {analysis['keyscale']} ({time.time() - t0:.0f}s)"
        )


def analysis_of(code: str) -> dict:
    return json.loads((CLIPS / code / "analysis.json").read_text(encoding="utf-8"))


# ----------------------------------------------------------------------- G0


def cmd_g0(_: argparse.Namespace) -> None:
    from app.ai.style_transfer import run_style_transfer

    for code in load_manifest():
        target = OUT / "G0" / f"{code}.wav"
        if target.is_file():
            continue
        t0 = time.time()
        a = analysis_of(code)
        result = run_style_transfer(
            stems_dir=WORK / "work" / "g0-stems",
            output_path=target,
            style_id=STYLE_ID,
            engine="acestep-1.5",
            source_path=CLIPS / code / "mix.wav",
            track_id=f"r0-{code}",
            keep_original_vocals=not a["instrumental"],
            max_duration_seconds=CLIP_SECONDS,
            output_format="wav",
        )
        log_time("G0", code, time.time() - t0, result.peak_vram_mb)
        print(f"G0 {code}: {result.output_path} ({time.time() - t0:.0f}s)")


# ------------------------------------------------------------------ G1 / G2


def complete_input(code: str) -> np.ndarray:
    """Voz sozinha; na instrumental (sem voz), a melodia ('other')."""
    a = analysis_of(code)
    return read_wav(CLIPS / code / ("other.wav" if a["instrumental"] else "vocals.wav"))


def load_acestep(model_id: str):
    import torch
    from diffusers import AceStepPipeline
    from transformers import AutoTokenizer

    pipe = AceStepPipeline.from_pretrained(model_id, tokenizer=None, torch_dtype=torch.bfloat16)
    tokenizer = AutoTokenizer.from_pretrained(model_id, subfolder="tokenizer", use_fast=True)
    pipe.register_modules(tokenizer=tokenizer)
    if hasattr(pipe, "vae") and hasattr(pipe.vae, "enable_tiling"):
        pipe.vae.enable_tiling()
    pipe.enable_model_cpu_offload()
    return pipe


def generate_complete(pipe, code: str, seed: int, steps: int, guidance: float) -> np.ndarray:
    import torch

    a = analysis_of(code)
    src = complete_input(code)
    src48 = np.vstack([librosa.resample(ch, orig_sr=SR, target_sr=GEN_SR) for ch in src])
    src48 = fit_length(src48, int(CLIP_SECONDS * GEN_SR))
    bpm = float(a["bpmClip"]) if a["bpmClip"] else None
    if bpm is not None and bpm > 125:
        bpm /= 2  # meio-tempo: Lo-Fi fica entre ~60 e 95 BPM, na mesma grade da voz
    bpm = int(round(bpm)) if bpm else None
    out = pipe(
        prompt=LOFI_PROMPT,
        lyrics="",
        audio_duration=CLIP_SECONDS,
        num_inference_steps=steps,
        guidance_scale=guidance,
        bpm=bpm,
        keyscale=a["keyscale"],
        timesignature="4",
        task_type="complete",
        complete_track_classes=COMPLETE_TRACKS,
        src_audio=torch.from_numpy(np.ascontiguousarray(src48)).float(),
        generator=torch.Generator(device="cpu").manual_seed(seed),
        output_type="pt",
    )
    gen = out.audios[0].detach().float().cpu().numpy()
    return np.vstack([librosa.resample(ch, orig_sr=GEN_SR, target_sr=SR) for ch in gen]).astype(
        np.float32
    )


def cmd_g1(args: argparse.Namespace) -> None:
    pipe = None
    for code in load_manifest():
        for seed in range(args.seeds):
            raw = OUT / "G1-raw" / f"{code}-s{seed}.wav"
            if raw.is_file():
                continue
            if pipe is None:
                t_load = time.time()
                pipe = load_acestep(args.model)
                print(f"modelo carregado em {time.time() - t_load:.0f}s")
            t0 = time.time()
            import torch

            torch.cuda.reset_peak_memory_stats()
            gen = generate_complete(pipe, code, seed, args.steps, args.guidance)
            write_wav(raw, gen)
            vram = torch.cuda.max_memory_allocated() / 2**20
            log_time("G1-gen", f"{code}-s{seed}", time.time() - t0, vram)
            print(f"G1 {code} seed {seed}: {time.time() - t0:.0f}s, pico VRAM {vram:.0f} MB")
    del pipe
    finish_generated("G1")


def align_to_grid(bed: np.ndarray, beats: list[float]) -> tuple[np.ndarray, float]:
    """Desloca a base gerada (atraso fixo) para as batidas dela caírem nas batidas da original.

    A IA respeita o andamento pedido, mas não a fase: sem isso a base fica até meia batida
    adiantada ou atrasada em relação à voz (hipótese H2).
    """
    if len(beats) < 4:
        return bed, 0.0
    hop = 512
    env = librosa.onset.onset_strength(y=bed.mean(0), sr=SR, hop_length=hop)
    fps = SR / hop
    ref = np.asarray(beats)
    beat_len = float(np.median(np.diff(ref)))

    def score(lag: float) -> float:
        idx = ((ref + lag) * fps).astype(int)
        idx = idx[(idx >= 0) & (idx < len(env))]
        return float(env[idx].mean()) if len(idx) else 0.0

    lags = np.arange(-0.6 * beat_len, 0.6 * beat_len, 0.005)
    best = float(lags[int(np.argmax([score(lag) for lag in lags]))])
    shift = int(round(best * SR))
    if shift > 0:  # base atrasada: puxa para frente
        bed = np.pad(bed[:, shift:], ((0, 0), (0, shift)))
    elif shift < 0:
        bed = np.pad(bed[:, :shift], ((0, 0), (-shift, 0)))
    return bed.astype(np.float32), best


def finish_generated(group: str) -> None:
    """Tira a voz que a IA recriou, escolhe a melhor semente pela harmonia e põe a voz original."""
    report = {}
    for code in load_manifest():
        target = OUT / group / f"{code}.wav"
        raws = sorted((OUT / f"{group}-raw").glob(f"{code}-s*.wav"))
        if not raws:
            print(f"{group} {code}: sem áudio gerado")
            continue
        a = analysis_of(code)
        vocal = None if a["instrumental"] else read_wav(CLIPS / code / "vocals.wav")
        n = int(CLIP_SECONDS * SR)
        scored = []
        for raw in raws:
            gen = fit_length(read_wav(raw), n)
            if vocal is None:
                bed = gen
            else:
                stems = demucs_stems(gen)
                bed = sum(arr for name, arr in stems.items() if name != "vocals")
            bed, lag = align_to_grid(bed, a["beats"])
            ref = vocal if vocal is not None else read_wav(CLIPS / code / "other.wav")
            scored.append((harmony_agreement(ref, bed), raw.name, bed, lag))
        scored.sort(key=lambda x: x[0], reverse=True)
        best_score, best_name, bed, best_lag = scored[0]
        mixed = bed if vocal is None else place_vocal(bed, lofi_vocal(vocal))
        final, lufs, peak = finish(mixed)
        write_wav(target, final)
        report[code] = {
            "chosen": best_name,
            "alignMs": round(best_lag * 1000),
            "scores": {s[1]: round(s[0], 3) for s in scored},
        }
        print(
            f"{group} {code}: {best_name} (harmonia {best_score:.3f}, alinhada {best_lag * 1000:+.0f} ms)"
        )
    (OUT / f"{group}-choice.json").write_text(json.dumps(report, indent=2), encoding="utf-8")


def cmd_colab_pack(_: argparse.Namespace) -> None:
    """Zip com a entrada do G2 (voz ou melodia de 30 s + análise), sem nomes de faixas."""
    import zipfile

    target = WORK / "colab-entrada.zip"
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as zf:
        for code in load_manifest():
            a = analysis_of(code)
            src = CLIPS / code / ("other.wav" if a["instrumental"] else "vocals.wav")
            pcm = WORK / "work" / f"{code}-input.wav"
            pcm.parent.mkdir(parents=True, exist_ok=True)
            sf.write(str(pcm), read_wav(src).T, SR, subtype="PCM_16")
            zf.write(pcm, f"clips/{code}/input.wav")
            zf.write(CLIPS / code / "analysis.json", f"clips/{code}/analysis.json")
    print(f"pronto: {target} ({target.stat().st_size / 2**20:.1f} MB)")


def cmd_g2_finish(_: argparse.Namespace) -> None:
    finish_generated("G2")


def cmd_finish(args: argparse.Namespace) -> None:
    finish_generated(args.group)


# ----------------------------------------------------------------------- G4


def clean_vocal(vocal: np.ndarray) -> np.ndarray:
    """Tira o que sobrou da música original na voz: vazamento entre frases e cauda de eco.

    Expansor para baixo guiado pelo envelope da própria voz (ataque rápido, soltura curta):
    o que fica muito abaixo do nível das frases (eco, restos de instrumento) desce até 18 dB.
    """
    mono = np.abs(vocal).mean(0)
    hop = 64
    win = int(0.02 * SR)
    env = np.sqrt(np.convolve(mono**2, np.ones(win) / win, mode="same"))[::hop] + 1e-7
    level_db = 20 * np.log10(env)
    active = level_db[level_db > np.percentile(level_db, 60)]
    threshold = float(np.median(active)) - 16.0 if active.size else -50.0
    gain_db = np.maximum(np.minimum(level_db - threshold, 0.0) * 1.5, -18.0)
    target = 10 ** (gain_db / 20)
    a_att = np.exp(-hop / (0.005 * SR))
    a_rel = np.exp(-hop / (0.09 * SR))
    smooth = np.empty_like(target)
    g = 1.0
    for i, t in enumerate(target):
        coef = a_att if t > g else a_rel
        g = coef * g + (1 - coef) * t
        smooth[i] = g
    gain = np.interp(np.arange(vocal.shape[1]), np.arange(len(smooth)) * hop, smooth)
    return (vocal * gain[None, :]).astype(np.float32)


def follow_dynamics(bed: np.ndarray, reference: np.ndarray, depth_db: float = 5.0) -> np.ndarray:
    """A base sobe e desce junto com a energia da música original (altos e baixos)."""
    hop = 1024
    ref = librosa.feature.rms(y=reference.mean(0), frame_length=4096, hop_length=hop)[0]
    own = librosa.feature.rms(y=bed.mean(0), frame_length=4096, hop_length=hop)[0]
    n = min(len(ref), len(own))
    ref_db = 20 * np.log10(ref[:n] + 1e-6)
    own_db = 20 * np.log10(own[:n] + 1e-6)
    size = int(1.5 * SR / hop)
    kernel = np.ones(size) / size
    ref_db = np.convolve(ref_db - ref_db.mean(), kernel, mode="same")
    own_db = np.convolve(own_db - own_db.mean(), kernel, mode="same")
    gain_db = np.clip(ref_db - own_db, -depth_db, depth_db)
    gain = 10 ** (np.interp(np.arange(bed.shape[1]), np.arange(n) * hop, gain_db) / 20)
    return (bed * gain[None, :]).astype(np.float32)


def duck_under_vocal(bed: np.ndarray, vocal: np.ndarray, depth_db: float = 2.5) -> np.ndarray:
    """Abre espaço para a voz: a base desce até 2,5 dB quando há voz (devagar, sem bombear)."""
    hop = 512
    env = librosa.feature.rms(y=vocal.mean(0), frame_length=2048, hop_length=hop)[0]
    env = env / (env.max() + 1e-9)
    size = int(0.25 * SR / hop)
    env = np.convolve(env, np.ones(size) / size, mode="same")
    gain_db = -depth_db * np.clip(env * 2.0, 0.0, 1.0)
    gain = 10 ** (np.interp(np.arange(bed.shape[1]), np.arange(len(env)) * hop, gain_db) / 20)
    return (bed * gain[None, :]).astype(np.float32)


def cmd_g4(_: argparse.Namespace) -> None:
    """Híbrido: base Lo-Fi do G0 presa à grade + dinâmica da original + voz limpa."""
    bed_dir = WORK / "work" / "g0-bed"
    for code in load_manifest():
        t0 = time.time()
        a = analysis_of(code)
        d = CLIPS / code
        n = int(CLIP_SECONDS * SR)
        bed_file = bed_dir / f"{code}.wav"
        if not bed_file.is_file():
            stems = demucs_stems(read_wav(OUT / "G0" / f"{code}.wav"))
            write_wav(bed_file, sum(arr for name, arr in stems.items() if name != "vocals"))
        bed, lag = align_to_grid(fit_length(read_wav(bed_file), n), a["beats"])
        original_bed = sum(read_wav(d / f"{name}.wav") for name in ("bass", "other", "drums"))
        bed = follow_dynamics(bed, original_bed)
        if a["instrumental"]:
            mixed = bed
        else:
            vocal = lofi_vocal(clean_vocal(read_wav(d / "vocals.wav")), wet=0.1)
            mixed = place_vocal(duck_under_vocal(bed, vocal), vocal)
        final, _, _ = finish(fit_length(mixed, n))
        write_wav(OUT / "G4" / f"{code}.wav", final)
        log_time("G4", code, time.time() - t0, None)
        print(f"G4 {code}: base alinhada {lag * 1000:+.0f} ms ({time.time() - t0:.0f}s)")


# ----------------------------------------------------------------------- G5
# "G0 regulado" (docs/pesquisa-lofi-pares.md, §4). Números tirados de 10 Lo-Fi de produtores:
# mistura abafada (energia acima de 2 kHz ~2 %), grave reforçado, bateria +3,5 dB, instrumento
# do meio +5 dB (os produtores sobem ~2,5 dB, mas o G0 já gera pouco "meio"), voz ~4 dB abaixo
# da base e no mesmo ambiente, dinâmica mais uniforme.

G5_PROMPT = (
    "lofi hip hop, chillhop, dusty muffled warm Rhodes electric piano, mellow jazzy seventh "
    "chords, soft boom bap drums with lazy swing, deep round warm bass, tape saturation, "
    "vinyl texture, relaxed, nostalgic, late night"
)
G5_COVER_STRENGTH = 0.65
G5_PAD_SECONDS = 6.0  # gera 36 s e usa 30: o fim que a IA "encerra" fica de fora
G5_DRUMS_DB = 3.5
G5_OTHER_DB = 5.0
G5_VOCAL_UNDER_BED_DB = 4.0
G5_LOWPASS_HZ = 3200.0


def _db_gain(db: float) -> float:
    return float(10 ** (db / 20))


def shift_audio(audio: np.ndarray, lag: float) -> np.ndarray:
    shift = int(round(lag * SR))
    if shift > 0:
        return np.pad(audio[:, shift:], ((0, 0), (0, shift))).astype(np.float32)
    if shift < 0:
        return np.pad(audio[:, :shift], ((0, 0), (-shift, 0))).astype(np.float32)
    return audio


def shared_room(send: np.ndarray) -> np.ndarray:
    """Um só ambiente para voz e base (mesma sala, cauda escura)."""
    return pedalboard.Pedalboard(
        [
            pedalboard.Reverb(room_size=0.32, damping=0.8, wet_level=1.0, dry_level=0.0, width=0.7),
            pedalboard.LowpassFilter(cutoff_frequency_hz=3000.0),
        ]
    )(send, SR)


def producer_vocal(vocals: np.ndarray) -> np.ndarray:
    """Voz limpa de restos, sem graves, comprimida e levemente saturada (o abafado vem do bus)."""
    dry = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=150.0),
            pedalboard.Compressor(threshold_db=-22.0, ratio=3.0, attack_ms=8.0, release_ms=120.0),
        ]
    )(clean_vocal(vocals), SR)
    return (np.tanh(dry * 1.6) / np.tanh(1.6)).astype(np.float32)


def lofi_bus(mix: np.ndarray) -> np.ndarray:
    """Mistura inteira abafada, grave reforçado, dinâmica mais uniforme e saturação de fita."""
    board = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=25.0),
            pedalboard.LowShelfFilter(cutoff_frequency_hz=100.0, gain_db=7.0, q=0.7),
            pedalboard.LowpassFilter(cutoff_frequency_hz=G5_LOWPASS_HZ),
            pedalboard.HighShelfFilter(cutoff_frequency_hz=6000.0, gain_db=-4.0, q=0.7),
            pedalboard.Compressor(threshold_db=-20.0, ratio=2.0, attack_ms=30.0, release_ms=250.0),
        ]
    )
    out = board(mix, SR)
    level = rms(out)
    if level > 1e-6:
        out = out * (0.12 / level)  # ~−18 dBFS antes da fita
    return (np.tanh(out * 1.3) / 1.3).astype(np.float32)


def producer_mix(stems: dict[str, np.ndarray], vocal: np.ndarray | None) -> np.ndarray:
    other = stems["other"] * _db_gain(G5_OTHER_DB)
    bed = stems["drums"] * _db_gain(G5_DRUMS_DB) + stems["bass"] + other
    if vocal is None:
        return lofi_bus(bed + 0.06 * shared_room(other))
    v = producer_vocal(vocal)
    lv, lb = measure_integrated_lufs(v, SR), measure_integrated_lufs(bed, SR)
    if lv is not None and lb is not None:
        v = v * _db_gain(lb - G5_VOCAL_UNDER_BED_DB - lv)
    bed = duck_under_vocal(bed, v, depth_db=1.5)
    return lofi_bus(bed + v + shared_room(0.18 * v + 0.06 * other))


def bed_stems(audio: np.ndarray, cache: Path, beats: list[float]) -> dict[str, np.ndarray]:
    """Stems da base (sem a voz que a IA recriou), presos à grade de batidas da original."""
    n = int(CLIP_SECONDS * SR)
    names = ("drums", "bass", "other")
    if not all((cache / f"{name}.wav").is_file() for name in names):
        stems = demucs_stems(fit_length(audio, n))
        for name in names:
            write_wav(cache / f"{name}.wav", stems[name])
    stems = {name: fit_length(read_wav(cache / f"{name}.wav"), n) for name in names}
    _, lag = align_to_grid(sum(stems.values()), beats)
    return {name: shift_audio(arr, lag) for name, arr in stems.items()}


def write_g5(group: str, code: str, stems: dict[str, np.ndarray], t0: float) -> None:
    a = analysis_of(code)
    vocal = None if a["instrumental"] else read_wav(CLIPS / code / "vocals.wav")
    final, lufs, _ = finish(fit_length(producer_mix(stems, vocal), int(CLIP_SECONDS * SR)))
    write_wav(OUT / group / f"{code}.wav", final)
    log_time(group, code, time.time() - t0, None)
    print(f"{group} {code}: {lufs} LUFS ({time.time() - t0:.0f}s)")


def cmd_g5m(_: argparse.Namespace) -> None:
    """Só a mixagem de produtor, sobre a mesma base gerada pelo G0 (isola o efeito da mixagem)."""
    for code in load_manifest():
        t0 = time.time()
        stems = bed_stems(
            read_wav(OUT / "G0" / f"{code}.wav"),
            WORK / "work" / "g5m-stems" / code,
            analysis_of(code)["beats"],
        )
        write_g5("G5m", code, stems, t0)


def instrumental_guide(code: str) -> Path:
    """Guia sem voz, 36 s a partir do início do trecho, tirado da música inteira."""
    target = WORK / "work" / "g5-guide" / f"{code}.wav"
    if target.is_file():
        return target
    a = analysis_of(code)
    audio, sr = decode_audio_stereo(REPO_DIR / load_manifest()[code]["source"])
    if sr != SR:
        audio = np.vstack([librosa.resample(ch, orig_sr=sr, target_sr=SR) for ch in audio])
    start = int(a["offsetSeconds"] * SR)
    n = int((CLIP_SECONDS + G5_PAD_SECONDS) * SR)
    seg = fit_length(audio[:, start : start + n], n)
    if not a["instrumental"]:
        stems = demucs_stems(seg)
        seg = sum(arr for name, arr in stems.items() if name != "vocals")
    write_wav(target, fit_length(seg, n))
    return target


def cmd_g5(_: argparse.Namespace) -> None:
    """G0 regulado: guia instrumental + "[Instrumental]" + texto Lo-Fi novo + força 0,65."""
    from app.ai.style_transfer import run_style_transfer

    for code in load_manifest():
        t0 = time.time()
        raw = OUT / "G5-raw" / f"{code}.wav"
        if not raw.is_file():
            result = run_style_transfer(
                stems_dir=WORK / "work" / "g5-stems-api",
                output_path=raw,
                style_id="lofi-chillhop",
                engine="acestep-1.5",
                source_path=instrumental_guide(code),
                track_id=f"r0-g5-{code}",
                custom_prompt=G5_PROMPT,
                keep_original_vocals=False,
                max_duration_seconds=CLIP_SECONDS + G5_PAD_SECONDS,
                cover_strength=G5_COVER_STRENGTH,
                output_format="wav",
            )
            print(f"G5 {code}: gerado ({time.time() - t0:.0f}s, {result.peak_vram_mb} MB)")
        stems = bed_stems(
            read_wav(raw), WORK / "work" / "g5-stems" / code, analysis_of(code)["beats"]
        )
        write_g5("G5", code, stems, t0)


# ----------------------------------------------------------------------- G6 (R0d)
# Separa as duas mudanças do G5. Tudo como o app faz hoje (texto da receita, letra vazia, tom e BPM
# detectados, 6 s de folga, mixagem de produtor); muda uma coisa por grupo:
#   G6r = referência do app (guia = mistura completa, força 0,80)
#   G6a = guia sem voz, força 0,80
#   G6b = mistura completa, força 0,65
G6_VARIANTS = {"G6r": (False, 0.80), "G6a": (True, 0.80), "G6b": (False, G5_COVER_STRENGTH)}


def mix_guide(code: str) -> Path:
    """Mistura completa, 36 s a partir do início do trecho (mesma janela da guia sem voz)."""
    target = WORK / "work" / "g6-guide" / f"{code}.wav"
    if target.is_file():
        return target
    a = analysis_of(code)
    audio, sr = decode_audio_stereo(REPO_DIR / load_manifest()[code]["source"])
    if sr != SR:
        audio = np.vstack([librosa.resample(ch, orig_sr=sr, target_sr=SR) for ch in audio])
    start = int(a["offsetSeconds"] * SR)
    n = int((CLIP_SECONDS + G5_PAD_SECONDS) * SR)
    write_wav(target, fit_length(audio[:, start : start + n], n))
    return target


def cmd_g6(args: argparse.Namespace) -> None:
    """R0d: gera a base crua de cada variante pelo motor do app e aplica a mixagem de produtor."""
    from app.ai import style_transfer as st

    groups = args.groups or list(G6_VARIANTS)
    for code in load_manifest():
        for group in groups:
            vocal_free, strength = G6_VARIANTS[group]
            t0 = time.time()
            raw = OUT / f"{group}-raw" / f"{code}.wav"
            if not raw.is_file():
                captured: dict[str, tuple[np.ndarray, int]] = {}

                def _capture(*call_args, _box=captured, **call_kwargs):
                    out = st._acestep_diffusers_generate_array(*call_args, **call_kwargs)
                    _box["bed"] = out
                    return out

                result = st.run_style_transfer(
                    stems_dir=WORK / "work" / "g6-stems-api",
                    output_path=WORK / "work" / "g6-app-out" / f"{group}-{code}.wav",
                    style_id=STYLE_ID,
                    engine="acestep-1.5",
                    source_path=instrumental_guide(code) if vocal_free else mix_guide(code),
                    track_id=f"r0d-{group}-{code}",
                    keep_original_vocals=True,
                    max_duration_seconds=CLIP_SECONDS,
                    cover_strength=strength,
                    output_format="wav",
                    acestep_generator_fn=_capture,
                )
                bed, bed_sr = captured["bed"]
                bed = np.asarray(bed, dtype=np.float32)
                if bed_sr != SR:
                    bed = np.vstack(
                        [librosa.resample(ch, orig_sr=bed_sr, target_sr=SR) for ch in bed]
                    )
                write_wav(raw, fit_length(bed, int(CLIP_SECONDS * SR)))
                print(f"{group} {code}: gerado ({time.time() - t0:.0f}s, {result.peak_vram_mb} MB)")
            stems = bed_stems(
                read_wav(raw),
                WORK / "work" / f"{group.lower()}-stems" / code,
                analysis_of(code)["beats"],
            )
            write_g5(group, code, stems, t0)


# ----------------------------------------------------------------------- G3


def synth_kick(vel: float) -> np.ndarray:
    n = int(0.42 * SR)
    t = np.arange(n) / SR
    freq = 48 + 72 * np.exp(-t / 0.035)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    body = np.sin(phase) * np.exp(-t / 0.16)
    click = np.random.default_rng(1).normal(0, 1, n) * np.exp(-t / 0.002) * 0.25
    return (vel * (body + click)).astype(np.float32)


def synth_snare(vel: float, rng: np.random.Generator) -> np.ndarray:
    n = int(0.35 * SR)
    t = np.arange(n) / SR
    noise = rng.normal(0, 1, n).astype(np.float32)
    noise = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=1200.0),
            pedalboard.LowpassFilter(cutoff_frequency_hz=6500.0),
        ]
    )(noise[None, :], SR)[0]
    tone = np.sin(2 * np.pi * 185 * t) * np.exp(-t / 0.05)
    return (vel * (0.55 * noise * np.exp(-t / 0.11) + 0.6 * tone)).astype(np.float32)


def synth_hat(vel: float, rng: np.random.Generator) -> np.ndarray:
    n = int(0.08 * SR)
    t = np.arange(n) / SR
    noise = rng.normal(0, 1, n).astype(np.float32)
    noise = pedalboard.Pedalboard([pedalboard.HighpassFilter(cutoff_frequency_hz=7000.0)])(
        noise[None, :], SR
    )[0]
    return (vel * 0.35 * noise * np.exp(-t / 0.018)).astype(np.float32)


def downbeat_phase(beats: list[float], drums: np.ndarray) -> int:
    """Qual batida (0–3) é o '1' do compasso: bumbo forte no 1 e no 3, caixa no 2 e no 4."""
    mono = drums.mean(0)
    low = pedalboard.Pedalboard([pedalboard.LowpassFilter(cutoff_frequency_hz=150.0)])(
        mono[None, :], SR
    )[0]
    mid = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=1500.0),
            pedalboard.LowpassFilter(cutoff_frequency_hz=5000.0),
        ]
    )(mono[None, :], SR)[0]

    def energy(sig: np.ndarray, t: float) -> float:
        i = int(t * SR)
        return float(np.sum(np.square(sig[i : i + int(0.08 * SR)])))

    best, best_score = 0, -1e9
    for phase in range(4):
        score = 0.0
        for i, bt in enumerate(beats):
            pos = (i - phase) % 4
            if pos in (0, 2):
                score += energy(low, bt) - 0.5 * energy(mid, bt)
            else:
                score += energy(mid, bt) - 0.5 * energy(low, bt)
        if score > best_score:
            best, best_score = phase, score
    return best


def lofi_drums(
    beats: list[float], bpm: float, phase: int, n: int, seed: int
) -> tuple[np.ndarray, np.ndarray]:
    """Bateria boom-bap com swing na grade da música. Meio-tempo quando a música é rápida."""
    rng = np.random.default_rng(seed)
    out = np.zeros(n, dtype=np.float32)
    kick_env = np.zeros(n, dtype=np.float32)
    half = bpm > 125  # mesma regra do G1: acima de 125 BPM vira meio-tempo
    beat_len = float(np.median(np.diff(beats))) if len(beats) > 1 else 60.0 / max(bpm, 1)

    def put(sample: np.ndarray, t: float, is_kick: bool = False) -> None:
        t += rng.normal(0, 0.006)  # humano: ±6 ms
        i = int(max(0.0, t) * SR)
        if i >= n:
            return
        m = min(len(sample), n - i)
        out[i : i + m] += sample[:m]
        if is_kick:
            kick_env[i : i + min(m, int(0.18 * SR))] = 1.0

    for idx, bt in enumerate(beats):
        pos = (idx - phase) % 4
        vel = 0.9 + rng.uniform(-0.08, 0.08)
        if half:
            # sensação de metade do andamento: bumbo no 1 (e um fantasma), caixa no 3
            if pos == 0:
                put(synth_kick(vel), bt, True)
            if pos == 2:
                put(synth_snare(vel, rng), bt)
            if pos == 1 and rng.random() < 0.5:
                put(synth_kick(0.55), bt + 0.5 * beat_len, True)
            put(synth_hat(0.75 + rng.uniform(-0.1, 0.1), rng), bt)
            if rng.random() < 0.7:
                put(synth_hat(0.45, rng), bt + 0.58 * beat_len)  # swing
        else:
            if pos == 0:
                put(synth_kick(vel), bt, True)
            if pos == 1:
                put(synth_kick(0.6), bt + 0.58 * beat_len, True)
            if pos in (1, 3):
                put(synth_snare(vel, rng), bt)
            if pos == 2 and rng.random() < 0.6:
                put(synth_kick(0.75), bt, True)
            put(synth_hat(0.7, rng), bt)
            put(synth_hat(0.45, rng), bt + 0.58 * beat_len)  # colcheia com swing
    stereo = np.vstack([out, out])
    bus = pedalboard.Pedalboard(
        [
            pedalboard.LowpassFilter(cutoff_frequency_hz=6000.0),
            pedalboard.Compressor(threshold_db=-16.0, ratio=3.0, attack_ms=10.0, release_ms=90.0),
            pedalboard.Reverb(
                room_size=0.18, damping=0.8, wet_level=0.12, dry_level=0.9, width=0.6
            ),
        ]
    )(stereo, SR)
    bus = np.tanh(bus * 1.4) / np.tanh(1.4)
    smooth = np.convolve(kick_env, np.ones(int(0.03 * SR)) / int(0.03 * SR), mode="same")
    return bus.astype(np.float32), smooth.astype(np.float32)


def vinyl(n: int, seed: int) -> np.ndarray:
    rng = np.random.default_rng(seed)
    hiss = rng.normal(0, 0.004, n).astype(np.float32)
    clicks = np.zeros(n, dtype=np.float32)
    for i in rng.integers(0, n, size=int(n / SR * 9)):
        clicks[i] = rng.uniform(-0.25, 0.25)
    sig = np.vstack([hiss + clicks, hiss + np.roll(clicks, 7)])
    return pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=900.0),
            pedalboard.LowpassFilter(cutoff_frequency_hz=8000.0),
        ]
    )(sig, SR)


def tape_wow(audio: np.ndarray, rate_hz: float = 0.3, depth_ms: float = 0.6) -> np.ndarray:
    n = audio.shape[1]
    t = np.arange(n) / SR
    delay = (depth_ms / 1000.0) * (1 + np.sin(2 * np.pi * rate_hz * t)) * SR
    idx = np.clip(np.arange(n) - delay, 0, n - 1)
    lo = np.floor(idx).astype(int)
    hi = np.minimum(lo + 1, n - 1)
    frac = (idx - lo).astype(np.float32)
    return (audio[:, lo] * (1 - frac) + audio[:, hi] * frac).astype(np.float32)


def cmd_g3(_: argparse.Namespace) -> None:
    for i, code in enumerate(load_manifest()):
        t0 = time.time()
        a = analysis_of(code)
        d = CLIPS / code
        n = int(CLIP_SECONDS * SR)
        bass, other, drums = (
            read_wav(d / "bass.wav"),
            read_wav(d / "other.wav"),
            read_wav(d / "drums.wav"),
        )
        harmony_other = pedalboard.Pedalboard(
            [
                pedalboard.HighpassFilter(cutoff_frequency_hz=120.0),
                pedalboard.LowpassFilter(cutoff_frequency_hz=4300.0),
                pedalboard.Chorus(
                    rate_hz=0.5, depth=0.12, centre_delay_ms=7.0, feedback=0.0, mix=0.2
                ),
                pedalboard.Reverb(
                    room_size=0.3, damping=0.7, wet_level=0.15, dry_level=0.9, width=0.9
                ),
            ]
        )(other, SR)
        harmony_bass = pedalboard.Pedalboard([pedalboard.LowpassFilter(cutoff_frequency_hz=900.0)])(
            bass, SR
        )
        harmony = tape_wow(np.tanh(1.3 * (harmony_other + 1.1 * harmony_bass)) / np.tanh(1.3))
        beats = a["beats"]
        phase = downbeat_phase(beats, drums)
        drum_bus, kick_env = lofi_drums(beats, a["bpmClip"], phase, n, seed=17 + i)
        duck = 1.0 - 0.28 * kick_env  # sidechain leve: a harmonia abre espaço pro bumbo
        bed = harmony * duck + 0.8 * drum_bus * (rms(harmony) / (rms(drum_bus) + 1e-9))
        bed = bed + vinyl(n, seed=5 + i)
        if a["instrumental"]:
            mixed = bed
        else:
            mixed = place_vocal(bed, lofi_vocal(read_wav(d / "vocals.wav")))
        final, lufs, peak = finish(fit_length(mixed, n))
        write_wav(OUT / "G3" / f"{code}.wav", final)
        log_time("G3", code, time.time() - t0, None)
        print(
            f"G3 {code}: fase do compasso {phase}, {'meio-tempo' if a['bpmClip'] > 125 else 'normal'} ({time.time() - t0:.0f}s)"
        )


# ------------------------------------------------------------------ medidas


def chroma_frames(audio: np.ndarray) -> np.ndarray:
    return librosa.feature.chroma_cqt(y=audio.mean(0), sr=SR, hop_length=2048)


def harmony_agreement(reference: np.ndarray, bed: np.ndarray) -> float:
    """Combinação entre as notas da voz (ou melodia) e os acordes da base, quadro a quadro (0–1)."""
    v = chroma_frames(reference)
    b = chroma_frames(bed)
    m = min(v.shape[1], b.shape[1])
    v, b = v[:, :m], b[:, :m]
    weight = librosa.feature.rms(y=reference.mean(0), frame_length=4096, hop_length=2048)[0][:m]
    num = np.sum(v * b, axis=0)
    den = np.linalg.norm(v, axis=0) * np.linalg.norm(b, axis=0) + 1e-9
    cos = num / den
    w = weight / (weight.sum() + 1e-9)
    return float(np.sum(cos * w))


def grid_offset_ms(beats_ref: list[float], bed: np.ndarray) -> float:
    """Distância mediana entre as batidas da base nova e as da música original."""
    _, beats = librosa.beat.beat_track(y=bed.mean(0), sr=SR, units="time")
    if len(beats) == 0 or not beats_ref:
        return float("nan")
    ref = np.asarray(beats_ref)
    dist = [np.min(np.abs(ref - b)) for b in beats]
    return float(np.median(dist) * 1000)


def existing_groups() -> list[str]:
    """Grupos com saída em out/ (os conhecidos primeiro), sem as pastas de base crua."""
    found = (
        sorted(p.name for p in OUT.iterdir() if p.is_dir() and not p.name.endswith("-raw"))
        if OUT.is_dir()
        else []
    )
    return [g for g in GROUPS if g in found] + [g for g in found if g not in GROUPS]


def cmd_app(args: argparse.Namespace) -> None:
    """Gera um grupo pelo motor do app, como o app faz, mudando só o que for pedido.

    Guia de 36 s (6 s de folga no fim), voz original de volta pela mixagem da receita.
    ``--mix-file`` troca a mixagem de produtor da receita por outra (JSON com os campos de
    ProducerMixSettings); ``--no-mix`` volta à mixagem padrão (sem mixagem de produtor).
    """
    import dataclasses

    from app.ai import style_transfer as st
    from app.ai.producer_mix import ProducerMixSettings

    original_get = st.get_style_recipe
    recipe = original_get(STYLE_ID)
    overrides: dict = {}
    if args.mix_file:
        overrides["producer_mix"] = ProducerMixSettings(
            **json.loads(Path(args.mix_file).read_text(encoding="utf-8"))
        )
    elif args.no_mix:
        overrides["producer_mix"] = None
    if overrides:
        patched = dataclasses.replace(recipe, **overrides)
        st.get_style_recipe = lambda sid: patched if sid == STYLE_ID else original_get(sid)

    try:
        for code in load_manifest():
            target = OUT / args.group / f"{code}.wav"
            if target.is_file():
                continue
            t0 = time.time()
            a = analysis_of(code)
            vocal_free = args.vocal_free and not a["instrumental"]
            result = st.run_style_transfer(
                stems_dir=WORK / "work" / f"app-{args.group}-stems",
                output_path=WORK / "work" / "app-out" / f"{args.group}-{code}.wav",
                style_id=STYLE_ID,
                engine="acestep-1.5",
                source_path=mix_guide(code),
                track_id=f"lab-{args.group}-{code}",
                custom_prompt=args.prompt,
                keep_original_vocals=not a["instrumental"],
                vocal_free_guide=vocal_free,
                max_duration_seconds=CLIP_SECONDS,
                cover_strength=args.strength,
                output_format="wav",
            )
            audio = fit_length(read_wav(Path(result.output_path)), int(CLIP_SECONDS * SR))
            write_wav(target, audio)
            log_time(args.group, code, time.time() - t0, result.peak_vram_mb)
            print(f"{args.group} {code}: {result.output_lufs} LUFS ({time.time() - t0:.0f}s)")
    finally:
        st.get_style_recipe = original_get


def cmd_metrics(args: argparse.Namespace) -> None:
    rows = {}
    for code in load_manifest():
        a = analysis_of(code)
        d = CLIPS / code
        ref = read_wav(d / ("other.wav" if a["instrumental"] else "vocals.wav"))
        original_bed = (
            read_wav(d / "bass.wav") + read_wav(d / "other.wav") + read_wav(d / "drums.wav")
        )
        row = {"original": round(harmony_agreement(ref, original_bed), 3)}
        for group in args.groups or existing_groups():
            f = OUT / group / f"{code}.wav"
            if not f.is_file():
                continue
            audio = read_wav(f)
            if a["instrumental"]:
                bed = audio
            else:
                stems = demucs_stems(audio)
                bed = sum(arr for name, arr in stems.items() if name != "vocals")
            lufs, peak = measure(audio)
            row[group] = {
                "harmonia": round(harmony_agreement(ref, bed), 3),
                "gradeMs": round(grid_offset_ms(a["beats"], bed), 1),
                "lufs": lufs,
                "picoDb": peak,
            }
        rows[code] = row
        print(code, json.dumps(row))
    (OUT / "metrics.json").write_text(json.dumps(rows, indent=2), encoding="utf-8")


def measure(audio: np.ndarray) -> tuple[float | None, float]:
    from app.dsp.analyzer import measure_integrated_lufs

    lufs = measure_integrated_lufs(audio, SR)
    peak = 20 * np.log10(np.max(np.abs(audio)) + 1e-9)
    return (round(lufs, 1) if lufs is not None else None), round(float(peak), 2)


def log_time(group: str, item: str, seconds: float, vram_mb: float | None) -> None:
    path = OUT / "tempos.json"
    data = json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {}
    data.setdefault(group, {})[item] = {
        "segundos": round(seconds, 1),
        "picoVramMb": vram_mb and round(vram_mb),
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2), encoding="utf-8")


# -------------------------------------------------------------------- blind


def cmd_blind(args: argparse.Namespace) -> None:
    """Pasta de escuta às cegas: nomes aleatórios por faixa + ficha HTML. A chave fica à parte."""
    rng = random.Random(args.seed)
    listen = WORK / args.out
    listen.mkdir(parents=True, exist_ok=True)
    for old in listen.glob("*.wav"):
        old.unlink()
    key: dict[str, dict[str, str]] = {}
    items = []
    for code in load_manifest():
        groups = [
            g for g in (args.groups or existing_groups()) if (OUT / g / f"{code}.wav").is_file()
        ]
        rng.shuffle(groups)
        key[code] = {}
        versions = []
        for letter, group in zip("ABCDEF", groups, strict=False):
            name = f"{code}-{letter}.wav"
            final, _, _ = finish(read_wav(OUT / group / f"{code}.wav"))
            write_wav(listen / name, final)
            key[code][letter] = group
            versions.append(name)
        ref, _, _ = finish(read_wav(CLIPS / code / "mix.wav"))
        write_wav(listen / f"{code}-original.wav", ref)
        items.append({"code": code, "versions": versions})
    (WORK / f"chave-{args.out}.json").write_text(json.dumps(key, indent=2), encoding="utf-8")
    (listen / "ficha.html").write_text(listening_sheet(items, args.tag), encoding="utf-8")
    print(f"pronto: {listen / 'ficha.html'}")


CRITERIA = [
    ("harmonia", "Harmonia voz × base"),
    ("encaixe", "Encaixe no ritmo"),
    ("lofi", "Soa Lo-Fi"),
    ("natural", "Naturalidade (sem artefatos)"),
    ("mix", "Mixagem (voz senta na base)"),
]


def listening_sheet(items: list[dict], tag: str = "r0") -> str:
    rows = []
    for item in items:
        blocks = []
        for name in item["versions"]:
            selects = "".join(
                f'<label>{label}<select data-v="{name}" data-c="{key}"><option value="">–</option>'
                + "".join(f"<option>{i}</option>" for i in range(1, 6))
                + "</select></label>"
                for key, label in CRITERIA
            )
            blocks.append(
                f'<div class="v"><b>{name[:-4]}</b><audio controls preload="none" src="{name}"></audio>'
                f'{selects}<label>Playlist?<select data-v="{name}" data-c="playlist"><option value="">–</option>'
                f"<option>sim</option><option>não</option></select></label>"
                f'<label class="w">Comentário<input data-v="{name}" data-c="comentario"></label></div>'
            )
        rows.append(
            f"<section><h2>{item['code']}</h2><p>Referência (música original): "
            f'<audio controls preload="none" src="{item["code"]}-original.wav"></audio></p>{"".join(blocks)}</section>'
        )
    return f"""<!DOCTYPE html>
<html lang="pt-BR"><head><meta charset="utf-8"><title>{tag.upper()} · escuta às cegas</title>
<style>
body{{font-family:system-ui,sans-serif;background:#111827;color:#e5e7eb;max-width:1100px;margin:auto;padding:16px}}
section{{border:1px solid #374151;border-radius:10px;padding:12px;margin:14px 0}}
.v{{display:flex;flex-wrap:wrap;gap:10px;align-items:center;padding:8px 0;border-top:1px solid #1f2937}}
.v b{{width:70px}} label{{font-size:13px;display:flex;flex-direction:column;gap:2px}} .w{{flex:1;min-width:200px}}
select,input{{background:#1f2937;color:#e5e7eb;border:1px solid #4b5563;border-radius:6px;padding:4px}}
button{{background:#7c3aed;color:white;border:0;border-radius:8px;padding:10px 16px;font-size:15px}}
</style></head><body>
<h1>{tag.upper()} · escuta às cegas (Lo-Fi)</h1>
<p>Para cada faixa: ouça a original de referência e depois as versões (A, B, C…; a ordem é sorteada por faixa).
Notas de 1 (ruim) a 5 (ótimo). <b>Playlist?</b> = você poria essa versão numa playlist.
As notas ficam salvas neste navegador; no fim, toque em <b>Salvar notas</b>.</p>
{"".join(rows)}
<p><button id="save">Salvar notas (arquivo notas-{tag}.json)</button></p>
<script>
const KEY='slowcore-{tag}-notas';
const saved=JSON.parse(localStorage.getItem(KEY)||'{{}}');
document.querySelectorAll('[data-v]').forEach(el=>{{
  const id=el.dataset.v+'|'+el.dataset.c; if(saved[id]) el.value=saved[id];
  el.addEventListener('change',()=>{{saved[id]=el.value;localStorage.setItem(KEY,JSON.stringify(saved));}});
}});
document.getElementById('save').onclick=()=>{{
  const blob=new Blob([JSON.stringify(saved,null,2)],{{type:'application/json'}});
  const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download='notas-{tag}.json';a.click();
}};
</script></body></html>
"""


# --------------------------------------------------------------------- main


def main() -> None:
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("prepare").set_defaults(func=cmd_prepare)
    sub.add_parser("g0").set_defaults(func=cmd_g0)
    g1 = sub.add_parser("g1")
    g1.add_argument("--seeds", type=int, default=3)
    g1.add_argument("--steps", type=int, default=40)
    g1.add_argument("--guidance", type=float, default=7.0)
    g1.add_argument("--model", default=BASE_MODEL_ID)
    g1.set_defaults(func=cmd_g1)
    sub.add_parser("g2-finish").set_defaults(func=cmd_g2_finish)
    sub.add_parser("colab-pack").set_defaults(func=cmd_colab_pack)
    sub.add_parser("g3").set_defaults(func=cmd_g3)
    sub.add_parser("g4").set_defaults(func=cmd_g4)
    sub.add_parser("g5m").set_defaults(func=cmd_g5m)
    sub.add_parser("g5").set_defaults(func=cmd_g5)
    g6 = sub.add_parser("g6")
    g6.add_argument("--groups", nargs="*", choices=list(G6_VARIANTS))
    g6.set_defaults(func=cmd_g6)
    fin = sub.add_parser("finish")
    fin.add_argument("group")
    fin.set_defaults(func=cmd_finish)
    metrics = sub.add_parser("metrics")
    metrics.add_argument("--groups", nargs="*", default=None)
    metrics.set_defaults(func=cmd_metrics)
    app_cmd = sub.add_parser("app")
    app_cmd.add_argument("--group", required=True)
    app_cmd.add_argument("--strength", type=float, default=None)
    app_cmd.add_argument("--vocal-free", action="store_true")
    app_cmd.add_argument("--prompt", default=None)
    app_cmd.add_argument("--mix-file", default=None)
    app_cmd.add_argument("--no-mix", action="store_true")
    app_cmd.set_defaults(func=cmd_app)
    blind = sub.add_parser("blind")
    blind.add_argument("--seed", type=int, default=None)
    blind.add_argument("--groups", nargs="*", default=None)
    blind.add_argument("--out", default="escuta")
    blind.add_argument("--tag", default="r0")
    blind.set_defaults(func=cmd_blind)
    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
