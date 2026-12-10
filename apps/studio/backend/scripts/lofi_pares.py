"""Fase 9 · Estudo de pares "original × versão Lo-Fi" feita por produtores.

Compara cada original com a sua versão Lo-Fi para descobrir, com números, o que os
produtores mudaram: andamento, tom, equalização, volume, dinâmica, ruído, largura
estéreo, harmonia, nível da voz e balanço (*swing*) da bateria.

Os arquivos são fornecidos pelo usuário e ficam fora do Git, em
``data/lofi-estudo/P1/original.<ext>`` e ``data/lofi-estudo/P1/lofi.<ext>`` (P2, P3…).
Os nomes das músicas ficam só em ``data/lofi-estudo/manifest.json`` (local).
Este script não guarda nomes de faixas.

Uso (na pasta apps/studio/backend):
    .venv/Scripts/python.exe scripts/lofi_pares.py metrics [--stems] [--only P1 P2]
    .venv/Scripts/python.exe scripts/lofi_pares.py report
"""

from __future__ import annotations

import argparse
import json
import math
import os
import subprocess
import sys
from pathlib import Path

import librosa
import numpy as np
import pyloudnorm as pyln
import soundfile as sf
from scipy.signal import resample_poly

BACKEND_DIR = Path(__file__).resolve().parents[1]
REPO_DIR = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(BACKEND_DIR))

from app.dsp.analyzer import detect_keyscale, measure_integrated_lufs  # noqa: E402
from app.dsp.ffmpeg_tools import decode_audio_stereo, resolve_binary  # noqa: E402

SR = 44100
# Serve para qualquer estilo: PARES_WORK=data/pares-jazz e PARES_VERSAO=jazz (arquivo
# P1/jazz.<ext> ao lado de P1/original.<ext>). As chaves do JSON seguem "lofi" por compatibilidade.
WORK = REPO_DIR / os.environ.get("PARES_WORK", "data/lofi-estudo")
VERSION_NAME = os.environ.get("PARES_VERSAO", "lofi")
RESULTS_JSON = WORK / "resultados.json"
RESULTS_MD = WORK / "resultados.md"
AUDIO_EXT = (".wav", ".flac", ".mp3", ".m4a", ".opus", ".webm", ".ogg", ".aac")
PITCH_NAMES = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"]
# Bandas de energia (Hz) usadas no relatório.
BANDS = [
    ("sub <60", 20, 60),
    ("grave 60-250", 60, 250),
    ("médio-grave 250-2k", 250, 2000),
    ("médio-agudo 2k-6k", 2000, 6000),
    ("agudo 6k-10k", 6000, 10000),
    ("ar >10k", 10000, 20000),
]
# Centros de oitava para a curva de equalização "Lo-Fi menos original".
OCTAVES = [31.5, 63, 125, 250, 500, 1000, 2000, 4000, 8000, 12000, 16000]


# ---------------------------------------------------------------- utilidades


def _find_audio(folder: Path, stem: str) -> Path | None:
    for ext in AUDIO_EXT:
        candidate = folder / f"{stem}{ext}"
        if candidate.is_file():
            return candidate
    hits = sorted(p for p in folder.glob(f"{stem}.*") if p.suffix.lower() in AUDIO_EXT)
    return hits[0] if hits else None


def load(path: Path) -> np.ndarray:
    audio, sr = decode_audio_stereo(path)
    if sr != SR:
        audio = np.vstack([librosa.resample(ch, orig_sr=sr, target_sr=SR) for ch in audio])
    return np.ascontiguousarray(audio, dtype=np.float32)


def _db(x: float) -> float:
    return 20.0 * math.log10(max(float(x), 1e-12))


def _r(x: float | None, nd: int = 2) -> float | None:
    if x is None or not math.isfinite(float(x)):
        return None
    return round(float(x), nd)


def _rms_frames(mono: np.ndarray, win_s: float, hop_s: float) -> np.ndarray:
    frame = int(win_s * SR)
    hop = int(hop_s * SR)
    if mono.size < frame:
        return np.array([float(np.sqrt(np.mean(mono**2)))])
    return librosa.feature.rms(y=mono, frame_length=frame, hop_length=hop, center=False)[0]


def loudness_range(audio: np.ndarray) -> float | None:
    """Faixa de loudness (aprox. EBU LRA): p95 − p10 do loudness de 3 s acima do gate."""
    meter = pyln.Meter(SR)
    win, hop = 3 * SR, SR
    values = []
    for start in range(0, max(1, audio.shape[1] - win), hop):
        block = audio[:, start : start + win]
        if block.shape[1] < win:
            break
        try:
            lv = meter.integrated_loudness(block.T.astype(np.float64))
        except ValueError:
            continue
        if math.isfinite(lv) and lv > -70:
            values.append(lv)
    if len(values) < 4:
        return None
    arr = np.array(values)
    gate = 10 * math.log10(np.mean(10 ** (arr / 10))) - 20
    arr = arr[arr > gate]
    return float(np.percentile(arr, 95) - np.percentile(arr, 10))


def true_peak_db(audio: np.ndarray) -> float:
    up = resample_poly(audio, 4, 1, axis=1)
    return _db(float(np.max(np.abs(up))))


def long_term_spectrum(mono: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    spec = np.abs(librosa.stft(mono, n_fft=8192, hop_length=4096)) ** 2
    power = np.mean(spec, axis=1)
    freqs = librosa.fft_frequencies(sr=SR, n_fft=8192)
    return freqs, power


def octave_levels(freqs: np.ndarray, power: np.ndarray) -> list[float]:
    out = []
    for fc in OCTAVES:
        lo, hi = fc / math.sqrt(2), min(fc * math.sqrt(2), SR / 2)
        mask = (freqs >= lo) & (freqs < hi)
        out.append(10 * math.log10(float(np.sum(power[mask])) + 1e-20))
    ref = out[OCTAVES.index(1000)]
    return [v - ref for v in out]


def band_shares(freqs: np.ndarray, power: np.ndarray) -> dict[str, float]:
    total = float(np.sum(power[(freqs >= 20) & (freqs < 20000)])) + 1e-20
    return {
        name: round(100.0 * float(np.sum(power[(freqs >= lo) & (freqs < hi)])) / total, 2)
        for name, lo, hi in BANDS
    }


def rolloff_hz(freqs: np.ndarray, power: np.ndarray, frac: float) -> float:
    cum = np.cumsum(power)
    return float(freqs[int(np.searchsorted(cum, frac * cum[-1]))])


def tempo_and_beats(mono: np.ndarray) -> tuple[float | None, np.ndarray]:
    onset_env = librosa.onset.onset_strength(y=mono, sr=SR, hop_length=512)
    tempo, beats = librosa.beat.beat_track(onset_envelope=onset_env, sr=SR, hop_length=512)
    bpm = float(np.atleast_1d(tempo)[0]) if np.size(tempo) else None
    return bpm, librosa.frames_to_time(beats, sr=SR, hop_length=512)


def chroma_profile(mono: np.ndarray) -> tuple[np.ndarray, float]:
    tuning = float(librosa.estimate_tuning(y=mono, sr=SR))
    chroma = librosa.feature.chroma_cqt(y=mono, sr=SR, hop_length=2048, tuning=tuning)
    return chroma, tuning


def chord_richness(chroma: np.ndarray, beats_t: np.ndarray) -> float | None:
    """Média de notas (classes de altura) ativas por batida: acordes de 7ª/9ª aumentam o valor."""
    if beats_t.size < 4:
        return None
    frames = librosa.time_to_frames(beats_t, sr=SR, hop_length=2048)
    sync = librosa.util.sync(chroma, frames, aggregate=np.median)
    sync = sync / (np.max(sync, axis=0, keepdims=True) + 1e-9)
    return float(np.mean(np.sum(sync >= 0.5, axis=0)))


def stereo_width_db(audio: np.ndarray, max_hz: float | None = None) -> float:
    mid = 0.5 * (audio[0] + audio[1])
    side = 0.5 * (audio[0] - audio[1])
    if max_hz is not None:
        import pedalboard

        lp = pedalboard.Pedalboard([pedalboard.LowpassFilter(cutoff_frequency_hz=max_hz)])
        mid = lp(mid[None, :], SR)[0]
        side = lp(side[None, :], SR)[0]
    return _db(np.sqrt(np.mean(side**2)) + 1e-12) - _db(np.sqrt(np.mean(mid**2)) + 1e-12)


# ---------------------------------------------------------------- medidas


def measure_file(path: Path) -> tuple[dict, dict]:
    audio = load(path)
    mono = np.mean(audio, axis=0)
    freqs, power = long_term_spectrum(mono)
    bpm, beats_t = tempo_and_beats(mono)
    chroma, tuning = chroma_profile(mono)
    frames_db = np.array([_db(v) for v in _rms_frames(mono, 0.4, 0.2)])
    active = frames_db[frames_db > np.max(frames_db) - 40]
    quiet_hf = None
    if mono.size > SR * 5:
        import pedalboard

        hp = pedalboard.Pedalboard([pedalboard.HighpassFilter(cutoff_frequency_hz=6000.0)])
        hf = hp(mono[None, :], SR)[0]
        hf_db = np.array([_db(v) for v in _rms_frames(hf, 0.4, 0.2)])
        n = min(hf_db.size, frames_db.size)
        order = np.argsort(frames_db[:n])[: max(1, n // 10)]
        quiet_hf = float(np.median(hf_db[order]))
    lufs = measure_integrated_lufs(audio, SR)
    m = {
        "duracao_s": _r(audio.shape[1] / SR, 1),
        "bpm": _r(bpm, 1),
        "tom": detect_keyscale(audio, SR),
        "afinacao_cents": _r(tuning * 100, 0),
        "lufs": lufs,
        "lra_db": _r(loudness_range(audio), 1),
        "true_peak_db": _r(true_peak_db(audio), 2),
        "crest_db": _r(_db(np.max(np.abs(mono))) - _db(np.sqrt(np.mean(mono**2))), 1),
        "variacao_dinamica_db": _r(float(np.std(active)), 1),
        "rolloff85_hz": _r(rolloff_hz(freqs, power, 0.85), 0),
        "rolloff99_hz": _r(rolloff_hz(freqs, power, 0.99), 0),
        "bandas_pct": band_shares(freqs, power),
        "oitavas_db_rel_1k": [round(v, 1) for v in octave_levels(freqs, power)],
        "largura_estereo_db": _r(stereo_width_db(audio), 1),
        "largura_graves_db": _r(stereo_width_db(audio, 200.0), 1),
        "ruido_agudo_trechos_quietos_db": _r(
            (quiet_hf - lufs) if (quiet_hf is not None and lufs is not None) else None, 1
        ),
        "notas_ativas_por_batida": _r(chord_richness(chroma, beats_t), 2),
    }
    cache = {"audio": audio, "mono": mono, "chroma": chroma, "beats": beats_t, "bpm": bpm}
    return m, cache


def _beat_sync_chroma(c: dict) -> np.ndarray:
    frames = librosa.time_to_frames(c["beats"], sr=SR, hop_length=2048)
    s = librosa.util.sync(c["chroma"], frames, aggregate=np.median)
    return s / (np.linalg.norm(s, axis=0, keepdims=True) + 1e-9)


def _dtw_similarity(a: np.ndarray, b: np.ndarray) -> float:
    cost = 1.0 - a.T @ b
    # Faixa de Sakoe-Chiba: só deixa "esticar" ±10 % em volta da diagonal.
    _, path = librosa.sequence.dtw(C=cost, subseq=False, global_constraints=True, band_rad=0.1)
    return float(np.mean([1.0 - cost[i, j] for i, j in path]))


def harmony_alignment(oc: dict, lc: dict) -> dict:
    """Cromagrama por batida + DTW: mesma harmonia, na mesma ordem, em qual transposição?

    Testa as 12 transposições e fica com a melhor. A referência "embaralhado" é a mesma
    medida com a harmonia do Lo-Fi fora de ordem: a diferença entre as duas é o que conta.
    """
    if oc["beats"].size < 8 or lc["beats"].size < 8:
        return {}
    a0, b = _beat_sync_chroma(oc), _beat_sync_chroma(lc)
    scores = {k: _dtw_similarity(np.roll(a0, k, axis=0), b) for k in range(-5, 7)}
    best = max(scores, key=scores.get)
    rng = np.random.default_rng(0)
    shuffled = _dtw_similarity(np.roll(a0, best, axis=0), b[:, rng.permutation(b.shape[1])])
    return {
        "transposicao_semitons": best,
        "harmonia_dtw": round(scores[best], 3),
        "harmonia_dtw_sem_transpor": round(scores[0], 3),
        "harmonia_dtw_embaralhado": round(shuffled, 3),
    }


# ---------------------------------------------------------------- stems (Demucs)


def stems_for(audio: np.ndarray, cache_dir: Path, tag: str) -> dict[str, np.ndarray]:
    names = ("vocals", "drums", "bass", "other")
    files = {n: cache_dir / f"{tag}_{n}.wav" for n in names}
    if all(f.is_file() for f in files.values()):
        return {n: sf.read(str(f), dtype="float32", always_2d=True)[0].T for n, f in files.items()}
    from app.ai import stem_separator

    out = stem_separator._demucs_separate_arrays(audio, SR, "htdemucs", "cuda", 1)
    cache_dir.mkdir(parents=True, exist_ok=True)
    result = {}
    for n in names:
        arr = np.asarray(out[n], dtype=np.float32)
        result[n] = arr
        sf.write(str(files[n]), arr.T, SR, subtype="FLOAT")
    return result


def swing_estimate(drums: np.ndarray, beats_t: np.ndarray) -> dict:
    """Posição média das notas entre batidas.

    50 % = reto, ~58–62 % = swing Lo-Fi, 67 % = tercina.
    """
    mono = np.mean(drums, axis=0)
    onsets = librosa.onset.onset_detect(y=mono, sr=SR, hop_length=256, units="time")
    if beats_t.size < 8 or onsets.size < 8:
        return {}
    r8, r16 = [], []
    for b0, b1 in zip(beats_t[:-1], beats_t[1:], strict=False):
        d = b1 - b0
        rel = (onsets[(onsets > b0 + 0.08 * d) & (onsets < b1 - 0.08 * d)] - b0) / d
        r8 += [x for x in rel if 0.4 <= x <= 0.8]
        r16 += [x for x in rel if 0.15 <= x < 0.4]
    res = {"batidas_com_contratempo_pct": round(100 * len(r8) / max(1, beats_t.size - 1), 1)}
    if len(r8) >= 8:
        res["swing_colcheia_pct"] = round(100 * float(np.median(r8)), 1)
    if len(r16) >= 8:
        res["swing_semicolcheia_pct"] = round(100 * float(np.median(r16)) / 0.5, 1)
    return res


def stem_metrics(stems: dict[str, np.ndarray], mix_lufs: float | None, beats_t: np.ndarray) -> dict:
    out: dict = {}
    for n, arr in stems.items():
        lv = measure_integrated_lufs(arr, SR)
        out[f"{n}_rel_mix_db"] = _r(
            lv - mix_lufs if (lv is not None and mix_lufs is not None) else None, 1
        )
    voc = np.mean(stems["vocals"], axis=0)
    acc = np.mean(stems["drums"] + stems["bass"] + stems["other"], axis=0)
    v_lufs = measure_integrated_lufs(stems["vocals"], SR)
    a_lufs = measure_integrated_lufs(stems["drums"] + stems["bass"] + stems["other"], SR)
    out["voz_menos_base_db"] = _r(
        v_lufs - a_lufs if (v_lufs is not None and a_lufs is not None) else None, 1
    )
    vdb = np.array([_db(v) for v in _rms_frames(voc, 0.4, 0.2)])
    out["voz_presente_pct"] = (
        _r(100 * float(np.mean(vdb > np.max(vdb) - 30)), 0) if vdb.size else None
    )
    if v_lufs is not None:
        vf, vp = long_term_spectrum(voc)
        out["voz_rolloff85_hz"] = _r(rolloff_hz(vf, vp, 0.85), 0)
        out["voz_oitavas_db_rel_1k"] = [round(v, 1) for v in octave_levels(vf, vp)]
    df, dp = long_term_spectrum(np.mean(stems["drums"], axis=0))
    out["bateria_rolloff85_hz"] = _r(rolloff_hz(df, dp, 0.85), 0)
    out["base_rolloff85_hz"] = _r(rolloff_hz(*long_term_spectrum(acc), 0.85), 0)
    out.update(swing_estimate(stems["drums"], beats_t))
    return out


# ---------------------------------------------------------------- comandos


def spectrogram(path: Path, out_png: Path) -> None:
    exe = resolve_binary("ffmpeg", None)
    subprocess.run(
        [
            exe,
            "-y",
            "-v",
            "error",
            "-i",
            str(path),
            "-lavfi",
            "showspectrumpic=s=1200x400:legend=1:scale=log:fscale=log",
            str(out_png),
        ],
        check=False,
    )


def pairs(only: list[str] | None) -> list[Path]:
    found = sorted(
        (p for p in WORK.glob("P*") if p.is_dir() and p.name[1:].isdigit()),
        key=lambda p: int(p.name[1:]),
    )
    return [p for p in found if not only or p.name in only]


def cmd_metrics(args: argparse.Namespace) -> None:
    results = json.loads(RESULTS_JSON.read_text(encoding="utf-8")) if RESULTS_JSON.is_file() else {}
    for folder in pairs(args.only):
        orig_p, lofi_p = _find_audio(folder, "original"), _find_audio(folder, VERSION_NAME)
        if orig_p is None or lofi_p is None:
            print(f"{folder.name}: falta original.* ou lofi.* — pulando")
            continue
        print(f"{folder.name}: medindo…", flush=True)
        om, oc = measure_file(orig_p)
        lm, lc = measure_file(lofi_p)
        resample_st = 12 * math.log2(om["duracao_s"] / lm["duracao_s"]) if lm["duracao_s"] else None
        pair = {
            "original": om,
            "lofi": lm,
            "comparacao": {
                "razao_bpm": _r(lm["bpm"] / om["bpm"], 3) if (om["bpm"] and lm["bpm"]) else None,
                "razao_duracao": _r(lm["duracao_s"] / om["duracao_s"], 3),
                "transposicao_se_fosse_slowed": _r(-resample_st, 2)
                if resample_st is not None
                else None,
                "diferenca_afinacao_cents": _r(
                    (lm["afinacao_cents"] or 0) - (om["afinacao_cents"] or 0), 0
                ),
                "eq_lofi_menos_original_db": [
                    round(b - a, 1)
                    for a, b in zip(om["oitavas_db_rel_1k"], lm["oitavas_db_rel_1k"], strict=True)
                ],
                **harmony_alignment(oc, lc),
            },
        }
        if args.stems:
            sdir = folder / "stems"
            pair["original"]["stems"] = stem_metrics(
                stems_for(oc["audio"], sdir, "original"), om["lufs"], oc["beats"]
            )
            pair["lofi"]["stems"] = stem_metrics(
                stems_for(lc["audio"], sdir, "lofi"), lm["lufs"], lc["beats"]
            )
        spectrogram(orig_p, folder / "espectro_original.png")
        spectrogram(lofi_p, folder / "espectro_lofi.png")
        results[folder.name] = pair
        RESULTS_JSON.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"ok → {RESULTS_JSON}")


def _fmt(v: object) -> str:
    return "—" if v is None else str(v)


def cmd_report(_: argparse.Namespace) -> None:
    results = json.loads(RESULTS_JSON.read_text(encoding="utf-8"))
    keys = [
        ("duracao_s", "Duração (s)"),
        ("bpm", "BPM"),
        ("tom", "Tom"),
        ("lufs", "LUFS"),
        ("lra_db", "Faixa de loudness (dB)"),
        ("true_peak_db", "Pico real (dB)"),
        ("crest_db", "Fator de crista (dB)"),
        ("variacao_dinamica_db", "Variação de dinâmica (dB)"),
        ("rolloff85_hz", "85 % da energia abaixo de (Hz)"),
        ("rolloff99_hz", "99 % abaixo de (Hz)"),
        ("largura_estereo_db", "Largura estéreo (dB)"),
        ("largura_graves_db", "Largura graves (dB)"),
        ("ruido_agudo_trechos_quietos_db", "Ruído agudo nos trechos quietos (dB rel. LUFS)"),
        ("notas_ativas_por_batida", "Notas ativas por batida"),
    ]
    stem_keys = [
        ("voz_menos_base_db", "Voz − base (dB)"),
        ("voz_presente_pct", "Voz presente (%)"),
        ("voz_rolloff85_hz", "Voz: 85 % abaixo de (Hz)"),
        ("bateria_rolloff85_hz", "Bateria: 85 % abaixo de (Hz)"),
        ("drums_rel_mix_db", "Bateria rel. mix (dB)"),
        ("bass_rel_mix_db", "Baixo rel. mix (dB)"),
        ("other_rel_mix_db", "Harmonia rel. mix (dB)"),
        ("swing_colcheia_pct", "Swing colcheia (%)"),
        ("swing_semicolcheia_pct", "Swing semicolcheia (%)"),
        ("batidas_com_contratempo_pct", "Batidas com contratempo (%)"),
    ]
    lines = ["# Pares original × Lo-Fi — medidas", ""]
    for name, pair in results.items():
        o, lf, c = pair["original"], pair["lofi"], pair["comparacao"]
        lines += [f"## {name}", "", "| Medida | Original | Lo-Fi |", "|---|---|---|"]
        lines += [f"| {label} | {_fmt(o.get(k))} | {_fmt(lf.get(k))} |" for k, label in keys]
        for nm, _, _ in BANDS:
            lines.append(
                f"| Energia {nm} (%) | {_fmt(o['bandas_pct'].get(nm))} "
                f"| {_fmt(lf['bandas_pct'].get(nm))} |"
            )
        if "stems" in o and "stems" in lf:
            lines += [
                f"| {label} | {_fmt(o['stems'].get(k))} | {_fmt(lf['stems'].get(k))} |"
                for k, label in stem_keys
            ]
        lines += ["", "| Comparação | Valor |", "|---|---|"]
        for k, v in c.items():
            if k != "eq_lofi_menos_original_db":
                lines.append(f"| {k} | {_fmt(v)} |")
        eq = " · ".join(
            f"{f:g} Hz {d:+.1f}"
            for f, d in zip(OCTAVES, c["eq_lofi_menos_original_db"], strict=True)
        )
        lines += ["", f"Curva Lo-Fi − original (dB, normalizada em 1 kHz): {eq}", ""]
    RESULTS_MD.write_text("\n".join(lines), encoding="utf-8")
    print(f"ok → {RESULTS_MD}")


def main() -> None:
    ap = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    sub = ap.add_subparsers(dest="cmd", required=True)
    m = sub.add_parser("metrics")
    m.add_argument(
        "--stems", action="store_true", help="separa com Demucs (GPU) e mede voz/bateria"
    )
    m.add_argument("--only", nargs="*")
    m.set_defaults(func=cmd_metrics)
    r = sub.add_parser("report")
    r.set_defaults(func=cmd_report)
    args = ap.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
