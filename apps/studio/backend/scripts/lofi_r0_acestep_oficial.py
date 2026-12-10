"""Fase 9 · R0b: G1 pelo código **oficial** do ACE-Step 1.5 (tarefa ``complete``).

Na R0, a tarefa ``complete`` da conversão ``diffusers`` só devolvia ruído. Este script
roda o mesmo experimento pelo repositório oficial (MIT), que fica num ambiente Python
separado, fora deste repositório (ele usa outra versão do PyTorch):

    git clone https://github.com/ace-step/ACE-Step-1.5 ../ace-step-1.5
    (criar .venv lá e instalar requirements.txt)

Uso (os caminhos são relativos à pasta do repositório SlowCore):
    ..\\ace-step-1.5\\.venv\\Scripts\\python.exe \\
        apps/studio/backend/scripts/lofi_r0_acestep_oficial.py \\
        --acestep ..\\ace-step-1.5 [--model acestep-v15-base] [--seeds 3] [--only T1]

Entrada: ``data/lofi-r0/clips/T*/`` (feito por ``lofi_r0.py prepare``).
Saída: ``data/lofi-r0/out/<grupo>-raw/T*-s*.wav``; depois ``lofi_r0.py finish <grupo>``.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
from pathlib import Path

REPO = Path(__file__).resolve().parents[4]
WORK = REPO / "data" / "lofi-r0"
CLIP_SECONDS = 30.0
LOFI_CAPTION = (
    "lofi hip hop, chillhop, warm Rhodes electric piano, mellow jazzy seventh chords, "
    "dusty boom bap drums with lazy swing, soft round bass, vinyl crackle, tape warmth, "
    "relaxed, cozy, late night"
)
TRACKS = ["drums", "bass", "keyboard"]


def half_time_bpm(bpm: float | None) -> int | None:
    if not bpm:
        return None
    return int(round(bpm / 2 if bpm > 125 else bpm))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--acestep", required=True, help="pasta do repositório oficial")
    parser.add_argument("--model", default="acestep-v15-base")
    parser.add_argument("--group", default="G1o")
    parser.add_argument("--seeds", type=int, default=3)
    parser.add_argument("--steps", type=int, default=50)
    parser.add_argument("--guidance", type=float, default=7.0)
    parser.add_argument("--offload", action="store_true", help="tira partes da GPU entre etapas")
    parser.add_argument("--only", nargs="*", default=None)
    args = parser.parse_args()

    acestep_root = Path(args.acestep).resolve()
    sys.path.insert(0, str(acestep_root))
    from acestep.handler import AceStepHandler
    from acestep.inference import GenerationConfig, GenerationParams, generate_music

    manifest = json.loads((WORK / "manifest.json").read_text(encoding="utf-8"))
    codes = [c for c in manifest if not args.only or c in args.only]
    out_dir = WORK / "out" / f"{args.group}-raw"
    out_dir.mkdir(parents=True, exist_ok=True)

    t_load = time.time()
    dit = AceStepHandler()
    status, ok = dit.initialize_service(
        project_root=str(acestep_root),
        config_path=args.model,
        device="cuda",
        offload_to_cpu=args.offload,
    )
    if not ok:
        raise SystemExit(f"falha ao carregar o modelo: {status}")
    print(f"modelo {args.model} pronto em {time.time() - t_load:.0f}s", flush=True)

    instruction = "Complete the input track with " + " | ".join(t.upper() for t in TRACKS) + ":"
    times_path = WORK / "out" / f"tempos-{args.group}.json"
    times = json.loads(times_path.read_text(encoding="utf-8")) if times_path.is_file() else {}
    import torch

    for code in codes:
        analysis = json.loads((WORK / "clips" / code / "analysis.json").read_text(encoding="utf-8"))
        src = WORK / "clips" / code / ("other.wav" if analysis["instrumental"] else "vocals.wav")
        for seed in range(args.seeds):
            target = out_dir / f"{code}-s{seed}.wav"
            if target.is_file():
                continue
            params = GenerationParams(
                task_type="complete",
                src_audio=str(src),
                instruction=instruction,
                caption=LOFI_CAPTION,
                lyrics="",
                instrumental=False,
                bpm=half_time_bpm(analysis["bpmClip"]),
                keyscale=analysis["keyscale"] or "",
                timesignature="4",
                duration=CLIP_SECONDS,
                inference_steps=args.steps,
                guidance_scale=args.guidance,
                seed=seed,
                thinking=False,
                use_cot_caption=False,
                use_cot_language=False,
                use_cot_metas=False,
            )
            config = GenerationConfig(
                batch_size=1, use_random_seed=False, seeds=[seed], audio_format="wav"
            )
            torch.cuda.reset_peak_memory_stats()
            t0 = time.time()
            result = generate_music(dit, None, params, config, save_dir=str(out_dir / "_tmp"))
            if not result.success:
                raise SystemExit(f"{code} semente {seed}: {result.error}")
            produced = Path(result.audios[0]["path"])
            produced.replace(target)
            sec = time.time() - t0
            vram = torch.cuda.max_memory_allocated() / 2**20
            times[f"{code}-s{seed}"] = {"segundos": round(sec, 1), "picoVramMb": round(vram)}
            times_path.write_text(json.dumps(times, indent=2), encoding="utf-8")
            print(
                f"{args.group} {code} semente {seed}: {sec:.0f}s, pico VRAM {vram:.0f} MB",
                flush=True,
            )


if __name__ == "__main__":
    main()
