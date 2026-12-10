import json
import tempfile
import time
from collections.abc import Callable
from pathlib import Path
from urllib.parse import quote

import httpx
import librosa
import numpy as np
import pedalboard
import soundfile as sf

from app.ai import stem_separator
from app.ai.gpu_runtime import VramMonitor, probe_http_endpoint, resolve_compute_device
from app.ai.producer_mix import mix_producer_style, producer_bus
from app.ai.stem_mixer import mix_stems_producer
from app.ai.stem_separator import (
    SeparatorCallable,
    load_separation_manifest,
    separate_audio_to_stems,
    unload_demucs_cache,
)
from app.ai.style_catalog import get_style_recipe
from app.dsp.analyzer import analyze_audio, detect_keyscale
from app.dsp.effects import normalize_loudness_and_limit
from app.dsp.ffmpeg_tools import decode_audio_stereo, encode_audio_file
from app.dsp.metadata import extract_metadata_and_cover
from app.schemas.dsp import DspOutputFormat
from app.schemas.producer import DevicePreference, StyleEngine, StyleTransferResponse

GeneratorCallable = Callable[
    [np.ndarray, int, str, float, float, str],
    tuple[np.ndarray, int],
]
AceStepGeneratorCallable = Callable[..., tuple[np.ndarray, int]]
AceStepHttpCallable = Callable[..., tuple[np.ndarray, int]]

# O ACE-Step "encerra a música" na duração pedida (a base some nos últimos 2–3 s). Gerar com
# folga e cortar deixa esse fim de fora (pesquisa Lo-Fi, fraqueza P2).
ACESTEP_TAIL_PAD_SECONDS = 6.0
# Duração máxima por geração no ACE-Step 1.5: o modelo aceita até 600 s (README oficial) e
# músicas de 2–4 min são as mais estáveis; acima disso pode repetir trechos (fraqueza P1).
ACESTEP_MAX_SECONDS = 600.0


def _beat_times(audio: np.ndarray, sample_rate: int) -> np.ndarray:
    """Batidas (em segundos) do trecho original, para prender a base gerada à grade da voz."""
    mono = np.mean(audio, axis=0).astype(np.float32) if audio.ndim == 2 else audio
    if mono.size < sample_rate * 2 or float(np.max(np.abs(mono))) < 1e-4:
        return np.zeros(0, dtype=np.float64)
    _, beats = librosa.beat.beat_track(y=mono, sr=sample_rate, units="time")
    return np.asarray(beats, dtype=np.float64)


def _load_wav_stereo(path: Path) -> tuple[np.ndarray, int]:
    data, sr = sf.read(str(path), dtype="float32", always_2d=True)
    stereo = np.vstack([data[:, 0], data[:, 0]]) if data.shape[1] == 1 else data[:, :2].T
    return np.ascontiguousarray(stereo, dtype=np.float32), int(sr)


def _load_accompaniment(sep_dir: Path | None, target_sr: int) -> np.ndarray | None:
    """Instrumentos sem a voz de uma separação: no_vocals.wav ou a soma dos stems sem voz."""
    if sep_dir is None:
        return None
    no_vocals = sep_dir / "no_vocals.wav"
    if no_vocals.is_file():
        audio, sr = _load_wav_stereo(no_vocals)
    else:
        parts = [
            _load_wav_stereo(p)
            for p in sorted(sep_dir.glob("*.wav"))
            if p.stem not in ("vocals", "no_vocals")
        ]
        if not parts:
            return None
        sr = parts[0][1]
        n = min(a.shape[1] for a, _ in parts)
        audio = sum(a[:, :n] for a, _ in parts)
    return _to_stereo_sr(audio, sr, target_sr) if sr != target_sr else audio


def _to_stereo_sr(audio: np.ndarray, orig_sr: int, target_sr: int) -> np.ndarray:
    arr = np.asarray(audio, dtype=np.float32)
    if arr.ndim == 1:
        stereo = np.vstack([arr, arr])
    elif arr.ndim == 2 and arr.shape[0] == 1:
        stereo = np.vstack([arr[0], arr[0]])
    elif arr.ndim == 2 and arr.shape[0] >= 2:
        stereo = arr[:2]
    else:
        flat = arr.reshape(-1)
        stereo = np.vstack([flat, flat])

    if orig_sr == target_sr:
        return np.ascontiguousarray(stereo, dtype=np.float32)

    ch0 = librosa.resample(stereo[0], orig_sr=orig_sr, target_sr=target_sr)
    ch1 = librosa.resample(stereo[1], orig_sr=orig_sr, target_sr=target_sr)
    return np.ascontiguousarray(np.vstack([ch0, ch1]), dtype=np.float32)


def _to_stereo_44100(audio: np.ndarray, orig_sr: int) -> np.ndarray:
    return _to_stereo_sr(audio, orig_sr, 44100)


def _apply_clean_vocal_reverb(audio: np.ndarray, sample_rate: int) -> np.ndarray:
    """Aplica eco suave e corte passa-alta de 190 Hz na cauda para manter a voz limpa."""
    hq = pedalboard.Pedalboard([pedalboard.HighpassFilter(cutoff_frequency_hz=110.0)])
    clean_voice = hq(audio, float(sample_rate))
    wet_board = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=190.0),
            pedalboard.HighpassFilter(cutoff_frequency_hz=190.0),
            pedalboard.Reverb(
                room_size=0.35,
                damping=0.55,
                width=0.85,
                wet_level=0.18,
                dry_level=0.0,
            ),
        ]
    )
    wet_tail = wet_board(clean_voice, float(sample_rate))
    return np.ascontiguousarray(0.88 * clean_voice + wet_tail, dtype=np.float32)


def _mix_original_vocals_over_accompaniment(
    vocals_44k: np.ndarray,
    acc_44k: np.ndarray,
    vocal_blend: float,
) -> np.ndarray:
    """Encaixa a voz original limpa na base gerada abrindo o vocal pocket em 2,5 kHz."""
    if vocal_blend <= 0.0:
        return np.ascontiguousarray(acc_44k, dtype=np.float32)

    target_len = acc_44k.shape[1]
    aligned_vocals = np.zeros((2, target_len), dtype=np.float32)
    copy_len = min(target_len, vocals_44k.shape[1])
    aligned_vocals[:, :copy_len] = vocals_44k[:, :copy_len]

    voc_rms = float(np.sqrt(np.mean(aligned_vocals**2)))
    acc_rms = float(np.sqrt(np.mean(acc_44k**2)))
    if voc_rms > 1e-4 and acc_rms > 1e-5:
        scale = min(3.0, max(0.3, (voc_rms * 1.15) / acc_rms))
        acc_balanced = acc_44k * scale
    else:
        acc_balanced = acc_44k

    acc_board = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=32.0),
            pedalboard.PeakFilter(cutoff_frequency_hz=2500.0, gain_db=-2.5, q=0.8),
            pedalboard.Gain(gain_db=-1.2),
        ]
    )
    acc_proc = acc_board(acc_balanced, 44100.0)

    voc_board = pedalboard.Pedalboard(
        [
            pedalboard.HighpassFilter(cutoff_frequency_hz=95.0),
            pedalboard.Gain(gain_db=1.0),
        ]
    )
    voc_proc = _apply_clean_vocal_reverb(voc_board(aligned_vocals, 44100.0), 44100)
    mixed = np.tanh((acc_proc + float(vocal_blend) * voc_proc) * 0.92)
    return np.ascontiguousarray(mixed, dtype=np.float32)


def _slice_audio_window(
    stereo: np.ndarray,
    sample_rate: int,
    start_offset_seconds: float,
    duration_seconds: float,
) -> np.ndarray:
    start_idx = max(0, int(round(start_offset_seconds * sample_rate)))
    if start_idx >= stereo.shape[1]:
        start_idx = 0
    end_idx = min(stereo.shape[1], start_idx + int(round(duration_seconds * sample_rate)))
    return stereo[:, start_idx:end_idx]


def _build_harmonic_window_for_key(
    *,
    sep_dir: Path | None,
    start_offset_seconds: float,
    duration_seconds: float,
    fallback_audio: np.ndarray,
    fallback_sr: int,
) -> tuple[np.ndarray, int]:
    """Combina harmonia (baixo + outros + metade da voz) para detectar keyscale limpo."""
    if sep_dir is not None:
        bass_wav = sep_dir / "bass.wav"
        other_wav = sep_dir / "other.wav"
        vocals_wav = sep_dir / "vocals.wav"
        if bass_wav.is_file() and other_wav.is_file():
            bass_st, sr_b = _load_wav_stereo(bass_wav)
            other_st, sr_o = _load_wav_stereo(other_wav)
            if sr_b != sr_o:
                bass_st = _to_stereo_sr(bass_st, sr_b, sr_o)
            bass_slice = _slice_audio_window(bass_st, sr_o, start_offset_seconds, duration_seconds)
            other_slice = _slice_audio_window(
                other_st, sr_o, start_offset_seconds, duration_seconds
            )
            n = min(bass_slice.shape[1], other_slice.shape[1])
            if n >= sr_o:
                harm = (bass_slice[:, :n] + other_slice[:, :n]).astype(np.float32)
                if vocals_wav.is_file():
                    voc_st, sr_v = _load_wav_stereo(vocals_wav)
                    if sr_v != sr_o:
                        voc_st = _to_stereo_sr(voc_st, sr_v, sr_o)
                    voc_slice = _slice_audio_window(
                        voc_st, sr_o, start_offset_seconds, duration_seconds
                    )
                    m = min(n, voc_slice.shape[1])
                    harm[:, :m] = harm[:, :m] + 0.5 * voc_slice[:, :m]
                return np.ascontiguousarray(harm, dtype=np.float32), sr_o
    return fallback_audio, fallback_sr


def _load_acestep_fullmix_guide(
    *,
    sep_dir: Path | None,
    source_path: Path | None,
    ffmpeg_bin: str | None,
) -> tuple[np.ndarray, int]:
    """Obtém áudio full-mix (voz + instrumental) para guiar a geração do ACE-Step 1.5."""
    if source_path is not None and source_path.is_file():
        return decode_audio_stereo(source_path, ffmpeg_bin=ffmpeg_bin)

    if sep_dir is not None:
        vocals_wav = sep_dir / "vocals.wav"
        no_vocals_wav = sep_dir / "no_vocals.wav"
        other_wav = sep_dir / "other.wav"
        if vocals_wav.is_file() and no_vocals_wav.is_file():
            voc_st, sr_v = _load_wav_stereo(vocals_wav)
            novoc_st, sr_nv = _load_wav_stereo(no_vocals_wav)
            if sr_v != sr_nv:
                voc_st = _to_stereo_sr(voc_st, sr_v, sr_nv)
            n = min(voc_st.shape[1], novoc_st.shape[1])
            mix = (voc_st[:, :n] + novoc_st[:, :n]).astype(np.float32)
            peak = float(np.max(np.abs(mix))) if mix.size else 0.0
            if peak > 0.99:
                mix = mix * (0.98 / peak)
            return np.ascontiguousarray(mix, dtype=np.float32), sr_nv

        fallback = no_vocals_wav if no_vocals_wav.is_file() else other_wav
        if fallback.is_file():
            return decode_audio_stereo(fallback, ffmpeg_bin=ffmpeg_bin)

    raise RuntimeError("Não foi encontrado áudio base válido para gerar a troca.")


def _acestep_diffusers_generate_array(
    src_audio_stereo: np.ndarray,
    src_sample_rate: int,
    prompt: str,
    lyrics: str,
    duration_seconds: float,
    cover_strength: float,
    inference_steps: int,
    guidance_scale: float,
    bpm: int | None,
    device: str,
    model_id: str = "Runware/acestep-v15-turbo-diffusers",
    keyscale: str | None = None,
    timesignature: str | None = "4",
) -> tuple[np.ndarray, int]:
    """Executa troca de estilo (cover audio-to-audio) via ACE-Step 1.5 no diffusers."""
    import gc

    import torch
    from diffusers import AceStepPipeline
    from transformers import AutoTokenizer

    dtype = torch.bfloat16 if device.startswith("cuda") else torch.float32
    pipe = AceStepPipeline.from_pretrained(model_id, tokenizer=None, torch_dtype=dtype)
    tokenizer = AutoTokenizer.from_pretrained(model_id, subfolder="tokenizer", use_fast=True)
    pipe.register_modules(tokenizer=tokenizer)
    try:
        if hasattr(pipe, "vae") and hasattr(pipe.vae, "enable_tiling"):
            pipe.vae.enable_tiling()
        if device.startswith("cuda"):
            pipe.enable_model_cpu_offload()
        else:
            pipe = pipe.to("cpu")

        target_sr = int(getattr(pipe, "sample_rate", 48000))
        exact_duration = max(5.0, float(duration_seconds))
        src_resampled = _to_stereo_sr(src_audio_stereo, src_sample_rate, target_sr)
        target_samples = int(round(exact_duration * target_sr))
        if src_resampled.shape[1] < target_samples:
            src_resampled = np.pad(
                src_resampled,
                ((0, 0), (0, target_samples - src_resampled.shape[1])),
            )
        else:
            src_resampled = src_resampled[:, :target_samples]
        src_tensor = torch.from_numpy(np.ascontiguousarray(src_resampled)).float()
        is_turbo = bool(getattr(pipe, "is_turbo", True)) or "turbo" in model_id.lower()
        effective_guidance = 1.0 if is_turbo else float(guidance_scale)
        lyrics_arg = "" if lyrics is None else str(lyrics)

        with torch.no_grad():
            output = pipe(
                prompt=prompt,
                lyrics=lyrics_arg,
                audio_duration=exact_duration,
                num_inference_steps=int(inference_steps),
                guidance_scale=effective_guidance,
                shift=3.0,
                bpm=bpm,
                keyscale=keyscale,
                timesignature=timesignature,
                task_type="cover",
                src_audio=src_tensor,
                audio_cover_strength=float(cover_strength),
                output_type="pt",
            )

        generated = output.audios[0].detach().float().cpu().numpy()
        return np.ascontiguousarray(generated, dtype=np.float32), target_sr
    finally:
        del pipe
        gc.collect()
        if device.startswith("cuda") and torch.cuda.is_available():
            torch.cuda.empty_cache()


def _acestep_http_generate_array(
    src_audio_stereo: np.ndarray,
    src_sample_rate: int,
    prompt: str,
    lyrics: str,
    duration_seconds: float,
    cover_strength: float,
    inference_steps: int,
    bpm: int | None,
    acestep_api_url: str,
    ffmpeg_bin: str | None = None,
    keyscale: str | None = None,
    timesignature: str | None = "4",
) -> tuple[np.ndarray, int]:
    """Envia tarefa de cover audio-to-audio para servidor local ACE-Step 1.5 (porta 8001)."""
    base_url = acestep_api_url.rstrip("/")
    if not (
        probe_http_endpoint(f"{base_url}/health", timeout_seconds=0.8)
        or probe_http_endpoint(f"{base_url}/docs", timeout_seconds=0.8)
    ):
        raise RuntimeError(
            f"Servidor opcional ACE-Step 1.5 não detectado em {acestep_api_url}. "
            "Use 'acestep-1.5' diretamente na GPU ou inicie o servidor ACE-Step 1.5 na porta 8001."
        )

    with tempfile.TemporaryDirectory(prefix="slowcore-acestep-http-") as tmp_dir_str:
        tmp_dir = Path(tmp_dir_str)
        src_wav = tmp_dir / "src.wav"
        src_48k = _to_stereo_sr(src_audio_stereo, src_sample_rate, 48000)
        sf.write(str(src_wav), src_48k.T, 48000, subtype="PCM_24", format="WAV")

        lyrics_arg = "" if lyrics is None else str(lyrics)
        form_data: dict[str, str] = {
            "prompt": prompt,
            "lyrics": lyrics_arg,
            "task_type": "cover",
            "audio_cover_strength": f"{float(cover_strength):.3f}",
            "audio_duration": f"{float(duration_seconds):.2f}",
            "inference_steps": str(int(inference_steps)),
            "thinking": "false",
            "audio_format": "wav",
        }
        if bpm is not None:
            form_data["bpm"] = str(int(bpm))
        if keyscale:
            form_data["keyscale"] = keyscale
        if timesignature:
            form_data["timesignature"] = timesignature

        with httpx.Client(timeout=30.0) as client:
            with src_wav.open("rb") as fh:
                submit_resp = client.post(
                    f"{base_url}/release_task",
                    data=form_data,
                    files={"src_audio": ("src.wav", fh, "audio/wav")},
                )
            submit_resp.raise_for_status()
            submit_payload = submit_resp.json()
            task_id = (submit_payload.get("data") or {}).get("task_id") or submit_payload.get(
                "task_id"
            )
            if not isinstance(task_id, str) or not task_id.strip():
                raise RuntimeError("Servidor ACE-Step 1.5 não retornou um task_id válido.")

            deadline = time.monotonic() + 300.0
            file_ref: str | None = None
            while time.monotonic() < deadline:
                query_resp = client.post(
                    f"{base_url}/query_result",
                    json={"task_id_list": [task_id]},
                )
                query_resp.raise_for_status()
                items = query_resp.json().get("data") or []
                if items:
                    item = items[0]
                    code = item.get("status")
                    if code == 1:
                        raw_res = item.get("result")
                        parsed = (
                            json.loads(raw_res)
                            if isinstance(raw_res, str) and raw_res.strip()
                            else raw_res
                        )
                        first_entry = parsed[0] if isinstance(parsed, list) and parsed else item
                        file_ref = (
                            first_entry.get("file")
                            or first_entry.get("audio_path")
                            or first_entry.get("path")
                        )
                        break
                    if code == 2:
                        detail = item.get("error") or item.get("message") or "falha na tarefa"
                        raise RuntimeError(f"Servidor ACE-Step 1.5 falhou na geração: {detail}")
                time.sleep(1.5)

            if not isinstance(file_ref, str) or not file_ref.strip():
                raise RuntimeError(
                    "Tempo limite excedido aguardando o áudio do servidor ACE-Step 1.5."
                )

            if file_ref.startswith(("http://", "https://")):
                audio_url = file_ref
            elif file_ref.startswith("/"):
                audio_url = f"{base_url}{file_ref}"
            else:
                audio_url = f"{base_url}/v1/audio?path={quote(file_ref)}"

            audio_resp = client.get(audio_url, timeout=60.0)
            audio_resp.raise_for_status()
            out_file = tmp_dir / "acestep_out.wav"
            out_file.write_bytes(audio_resp.content)
            return decode_audio_stereo(out_file, ffmpeg_bin=ffmpeg_bin)


def _musicgen_generate_array(
    melody_mono_32k: np.ndarray,
    sample_rate_32k: int,
    prompt: str,
    duration_seconds: float,
    guidance_scale: float,
    device: str,
) -> tuple[np.ndarray, int]:
    """Gera novo acompanhamento com MusicGen Melody (legado) em BF16/CUDA ou FP32/CPU."""
    import gc

    import torch
    from transformers import AutoProcessor, MusicgenMelodyForConditionalGeneration

    model_id = "facebook/musicgen-melody"
    if device.startswith("cuda"):
        dtype = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
    else:
        dtype = torch.float32

    processor = AutoProcessor.from_pretrained(model_id)
    model = MusicgenMelodyForConditionalGeneration.from_pretrained(
        model_id,
        torch_dtype=dtype,
    ).to(device)
    model.eval()

    try:
        inputs = processor(
            text=[prompt],
            audio=melody_mono_32k,
            sampling_rate=sample_rate_32k,
            padding=True,
            return_tensors="pt",
        )
        moved_inputs = {
            key: (
                val.to(device=device, dtype=dtype)
                if torch.is_floating_point(val)
                else val.to(device=device)
            )
            for key, val in inputs.items()
        }
        max_new_tokens = max(250, min(1500, int(round(duration_seconds * 50.0))))
        with torch.no_grad():
            audio_values = model.generate(
                **moved_inputs,
                do_sample=True,
                guidance_scale=float(guidance_scale),
                max_new_tokens=max_new_tokens,
            )

        out_sr = int(getattr(model.config.audio_encoder, "sampling_rate", 32000))
        generated_np = audio_values[0].detach().float().cpu().numpy()
        return np.ascontiguousarray(generated_np, dtype=np.float32), out_sr
    finally:
        del model
        del processor
        gc.collect()
        if device.startswith("cuda") and torch.cuda.is_available():
            torch.cuda.empty_cache()


def run_style_transfer(
    *,
    stems_dir: Path,
    output_path: Path,
    style_id: str,
    engine: StyleEngine,
    separation_id: str | None = None,
    source_path: Path | None = None,
    track_id: str | None = None,
    title: str | None = None,
    artist: str | None = None,
    custom_prompt: str | None = None,
    lyrics: str | None = None,
    keep_original_vocals: bool = True,
    vocal_free_guide: bool = False,
    vocal_blend: float = 0.85,
    start_offset_seconds: float = 0.0,
    max_duration_seconds: float = 30.0,
    cover_strength: float | None = None,
    inference_steps: int = 8,
    bpm: int | None = None,
    keyscale: str | None = None,
    guidance_scale: float = 3.5,
    output_format: DspOutputFormat = "mp3",
    target_lufs: float = -14.0,
    device_pref: DevicePreference = "auto",
    preview_url: str = "",
    download_url: str = "",
    job_id: str | None = None,
    acestep_api_url: str = "http://127.0.0.1:8001",
    acestep_model_id: str = "Runware/acestep-v15-turbo-diffusers",
    ffmpeg_bin: str | None = None,
    ffprobe_bin: str | None = None,
    separator_fn: SeparatorCallable | None = None,
    generator_fn: GeneratorCallable | None = None,
    acestep_generator_fn: AceStepGeneratorCallable | None = None,
    acestep_http_fn: AceStepHttpCallable | None = None,
) -> StyleTransferResponse:
    """Executa troca de estilo local (ACE-Step 1.5, Servidor ACE-Step, Stem-Remix ou legado)."""
    recipe = get_style_recipe(style_id)
    prompt_used = (custom_prompt or "").strip() or recipe.prompt_template
    effective_cover_strength = (
        float(cover_strength) if cover_strength is not None else recipe.default_cover_strength
    )

    if engine == "acestep-local":
        base_url = acestep_api_url.rstrip("/")
        if acestep_http_fn is None and not (
            probe_http_endpoint(f"{base_url}/health", timeout_seconds=0.8)
            or probe_http_endpoint(f"{base_url}/docs", timeout_seconds=0.8)
        ):
            raise RuntimeError(
                f"Servidor opcional ACE-Step 1.5 não detectado em {acestep_api_url}. "
                "Use 'acestep-1.5' diretamente na GPU ou inicie o servidor ACE-Step 1.5."
            )

    sep_dir: Path | None = None
    manifest = None
    needs_separation = engine in ("stem-remix", "musicgen-melody") or (
        keep_original_vocals and not separation_id
    )
    if separation_id:
        sep_dir, manifest = load_separation_manifest(stems_dir, separation_id)
    elif needs_separation:
        if source_path is None:
            raise ValueError("Informe uma separação Demucs existente ou uma faixa de origem.")
        manifest = separate_audio_to_stems(
            source_path=source_path,
            stems_dir=stems_dir,
            model_name="htdemucs",
            device_pref=device_pref,
            track_id=track_id,
            title=title,
            artist=artist,
            ffmpeg_bin=ffmpeg_bin,
            separator_fn=separator_fn,
        )
        sep_dir, manifest = load_separation_manifest(stems_dir, manifest.separation_id)
    elif source_path is None:
        raise ValueError("Informe uma separação Demucs existente ou uma faixa de origem.")

    if engine == "stem-remix":
        assert manifest is not None
        mix_result = mix_stems_producer(
            stems_dir=stems_dir,
            separation_id=manifest.separation_id,
            output_path=output_path,
            channels=recipe.channels,
            output_format=output_format,
            speed=recipe.default_speed,
            preserve_pitch=recipe.preserve_pitch,
            sub_bass_boost_db=recipe.sub_bass_boost_db,
            drum_punch=recipe.drum_punch,
            target_lufs=target_lufs,
            preserve_metadata=True,
            metadata_source_path=source_path,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )
        return StyleTransferResponse(
            styleId=recipe.id,
            styleName=recipe.name,
            engineUsed="stem-remix",
            promptUsed=prompt_used,
            separationId=manifest.separation_id,
            outputPath=str(mix_result.output_path),
            outputFilename=mix_result.output_path.name,
            outputFormat=output_format,
            previewUrl=preview_url,
            downloadUrl=download_url,
            jobId=job_id,
            durationSeconds=mix_result.duration_seconds,
            outputLufs=mix_result.output_lufs,
            outputPeak=mix_result.output_peak,
            clipped=mix_result.clipped,
            deviceUsed=manifest.device_used,
            elapsedSeconds=mix_result.elapsed_seconds,
            peakVramMb=manifest.peak_vram_mb,
        )

    # Libera Demucs da VRAM antes de rodar modelos generativos.
    unload_demucs_cache()
    resolved_device = resolve_compute_device(device_pref)

    vocals_wav = (sep_dir / "vocals.wav") if sep_dir is not None else None
    if engine == "musicgen-melody" and sep_dir is not None:
        other_wav = sep_dir / "other.wav"
        guide_wav = other_wav if other_wav.is_file() else (sep_dir / "no_vocals.wav")
        if not guide_wav.is_file() and vocals_wav is not None and vocals_wav.is_file():
            guide_wav = vocals_wav
        if not guide_wav.is_file():
            raise RuntimeError("Não foi encontrada faixa melódica nos stems para guiar o MusicGen.")
        guide_stereo, guide_sr = _load_wav_stereo(guide_wav)
        if (
            vocals_wav is not None
            and vocals_wav.is_file()
            and float(np.sqrt(np.mean(guide_stereo**2))) < 1e-4
        ):
            vocals_tmp, vocals_tmp_sr = _load_wav_stereo(vocals_wav)
            if vocals_tmp_sr == guide_sr:
                guide_stereo = 0.5 * guide_stereo + 0.5 * vocals_tmp[:, : guide_stereo.shape[1]]
    elif engine in ("acestep-1.5", "acestep-local"):
        guide_stereo, guide_sr = _load_acestep_fullmix_guide(
            sep_dir=sep_dir,
            source_path=source_path,
            ffmpeg_bin=ffmpeg_bin,
        )
    else:
        assert source_path is not None
        guide_stereo, guide_sr = decode_audio_stereo(source_path, ffmpeg_bin=ffmpeg_bin)

    start_idx = max(0, int(round(start_offset_seconds * guide_sr)))
    slice_start = start_idx
    max_cap = 30.0 if engine == "musicgen-melody" else ACESTEP_MAX_SECONDS
    requested_duration = max(5.0, min(max_cap, float(max_duration_seconds)))
    window_samples = int(round(requested_duration * guide_sr))
    if start_idx >= guide_stereo.shape[1]:
        start_idx = 0
    end_idx = min(guide_stereo.shape[1], start_idx + window_samples)
    guide_slice = guide_stereo[:, start_idx:end_idx]
    if guide_slice.shape[1] < guide_sr:
        slice_start = 0
        guide_slice = guide_stereo[:, : min(guide_stereo.shape[1], window_samples)]

    slice_duration_s = max(5.0, min(max_cap, round(guide_slice.shape[1] / float(guide_sr), 3)))

    # Guia com folga no fim (só ACE-Step): a geração passa do trecho e o excesso é cortado.
    gen_slice, gen_duration_s = guide_slice, slice_duration_s
    if engine in ("acestep-1.5", "acestep-local"):
        pad_end = min(
            guide_stereo.shape[1],
            slice_start + guide_slice.shape[1] + int(round(ACESTEP_TAIL_PAD_SECONDS * guide_sr)),
        )
        if pad_end > slice_start + guide_slice.shape[1]:
            gen_slice = guide_stereo[:, slice_start:pad_end]
            gen_duration_s = round(gen_slice.shape[1] / float(guide_sr), 3)
        # Guia sem voz (R0d/R0e): em músicas agitadas ou de voz forte, a IA encaixa melhor o ritmo
        # sem ouvir a voz. A voz original volta depois, na mixagem.
        if vocal_free_guide and keep_original_vocals:
            accompaniment = _load_accompaniment(sep_dir, guide_sr)
            if accompaniment is not None:
                acc = accompaniment[:, slice_start : slice_start + gen_slice.shape[1]]
                if acc.shape[1] < gen_slice.shape[1]:
                    acc = np.pad(acc, ((0, 0), (0, gen_slice.shape[1] - acc.shape[1])))
                gen_slice = np.ascontiguousarray(acc, dtype=np.float32)

    resolved_bpm: int | None = None
    resolved_keyscale: str | None = None
    if engine in ("acestep-1.5", "acestep-local"):
        resolved_bpm = bpm
        if resolved_bpm is None:
            full_analysis = analyze_audio(guide_stereo, guide_sr)
            if full_analysis.detected_bpm is not None:
                resolved_bpm = int(round(full_analysis.detected_bpm))

        resolved_keyscale = (keyscale or "").strip() or None
        if resolved_keyscale is None:
            key_source, key_sr = _build_harmonic_window_for_key(
                sep_dir=sep_dir,
                start_offset_seconds=start_offset_seconds,
                duration_seconds=slice_duration_s,
                fallback_audio=guide_slice,
                fallback_sr=guide_sr,
            )
            resolved_keyscale = detect_keyscale(key_source, key_sr)

        if keep_original_vocals:
            lyrics_used = ""
            if not (custom_prompt or "").strip():
                prompt_used = (
                    f"{recipe.prompt_template}, coherent rhythm and chords aligned with vocals"
                )
        else:
            lyrics_used = (lyrics or "").strip() or "[Instrumental]"

        with VramMonitor(resolved_device if engine == "acestep-1.5" else "cpu") as monitor:
            if engine == "acestep-1.5":
                acestep_runner = acestep_generator_fn or _acestep_diffusers_generate_array
                generated_raw, gen_sr = acestep_runner(
                    gen_slice,
                    guide_sr,
                    prompt_used,
                    lyrics_used,
                    gen_duration_s,
                    effective_cover_strength,
                    int(inference_steps),
                    float(guidance_scale),
                    resolved_bpm,
                    resolved_device,
                    acestep_model_id,
                    resolved_keyscale,
                    "4",
                )
            else:
                http_runner = acestep_http_fn or _acestep_http_generate_array
                generated_raw, gen_sr = http_runner(
                    gen_slice,
                    guide_sr,
                    prompt_used,
                    lyrics_used,
                    gen_duration_s,
                    effective_cover_strength,
                    int(inference_steps),
                    resolved_bpm,
                    acestep_api_url,
                    ffmpeg_bin,
                    resolved_keyscale,
                    "4",
                )
    else:
        guide_mono = np.mean(guide_slice, axis=0).astype(np.float32)
        guide_32k = (
            librosa.resample(guide_mono, orig_sr=guide_sr, target_sr=32000)
            if guide_sr != 32000
            else guide_mono
        )
        runner = generator_fn or _musicgen_generate_array
        with VramMonitor(resolved_device) as monitor:
            generated_raw, gen_sr = runner(
                guide_32k,
                32000,
                prompt_used,
                slice_duration_s,
                guidance_scale,
                resolved_device,
            )

    generated_44k = _to_stereo_44100(generated_raw, gen_sr)
    if gen_duration_s > slice_duration_s:
        keep = int(round(slice_duration_s * 44100))
        generated_44k = np.ascontiguousarray(generated_44k[:, :keep], dtype=np.float32)
    producer_settings = recipe.producer_mix if engine in ("acestep-1.5", "acestep-local") else None
    post_sep_elapsed = 0.0
    post_sep_vram: float | None = None

    if (
        keep_original_vocals
        and vocals_wav is not None
        and vocals_wav.is_file()
        and vocal_blend > 0.0
    ):
        vocals_stereo, vocals_sr = _load_wav_stereo(vocals_wav)
        v_start = max(0, int(round(start_offset_seconds * vocals_sr)))
        v_len = int(round((generated_44k.shape[1] / 44100.0) * vocals_sr))
        if v_start >= vocals_stereo.shape[1]:
            v_start = 0
        vocals_slice = vocals_stereo[:, v_start : v_start + v_len]
        vocals_44k = _to_stereo_44100(vocals_slice, vocals_sr)

        if engine in ("acestep-1.5", "acestep-local"):
            sep_runner = separator_fn or stem_separator._demucs_separate_arrays
            with VramMonitor(resolved_device if engine == "acestep-1.5" else "cpu") as sep_monitor:
                try:
                    gen_stems = sep_runner(
                        generated_44k,
                        44100,
                        "htdemucs",
                        resolved_device,
                        1,
                    )
                finally:
                    unload_demucs_cache()
            post_sep_elapsed = sep_monitor.elapsed_seconds
            post_sep_vram = sep_monitor.peak_vram_mb

            acc_stems = {
                name: _to_stereo_44100(gen_stems[name], 44100)
                for name in ("drums", "bass", "other")
                if name in gen_stems
            }
            if producer_settings is not None and acc_stems:
                # Mixagem de produtor (R0c): base abafada, voz para dentro, mesmo ambiente.
                mixed = mix_producer_style(
                    stems=acc_stems,
                    vocals=vocals_44k,
                    settings=producer_settings,
                    beats=_beat_times(guide_slice, guide_sr),
                    vocal_gain_db=float(20.0 * np.log10(max(vocal_blend, 1e-3) / 0.85)),
                )
            else:
                accompaniment_44k = (
                    np.sum(list(acc_stems.values()), axis=0, dtype=np.float32)
                    if acc_stems
                    else generated_44k
                )
                mixed = _mix_original_vocals_over_accompaniment(
                    vocals_44k,
                    accompaniment_44k,
                    vocal_blend,
                )
        else:
            target_len = generated_44k.shape[1]
            aligned_vocals = np.zeros((2, target_len), dtype=np.float32)
            copy_len = min(target_len, vocals_44k.shape[1])
            aligned_vocals[:, :copy_len] = vocals_44k[:, :copy_len]

            pocket_board = pedalboard.Pedalboard(
                [pedalboard.PeakFilter(cutoff_frequency_hz=2500.0, gain_db=-2.5, q=0.8)]
            )
            generated_44k = pocket_board(generated_44k, 44100.0)
            aligned_vocals = _apply_clean_vocal_reverb(aligned_vocals, 44100)
            mixed = np.ascontiguousarray(
                generated_44k + float(vocal_blend) * aligned_vocals,
                dtype=np.float32,
            )
    elif producer_settings is not None:
        mixed = producer_bus(generated_44k, producer_settings)
    else:
        mixed = generated_44k

    normalized, final_lufs, peak = normalize_loudness_and_limit(
        mixed,
        sample_rate=44100,
        target_lufs=target_lufs,
        ceiling_db=(-1.5 if output_format == "mp3" else -1.0),
    )

    metadata = None
    cover_art = None
    if source_path is not None and source_path.is_file():
        metadata, cover_art = extract_metadata_and_cover(
            source_path,
            ffmpeg_bin=ffmpeg_bin,
            ffprobe_bin=ffprobe_bin,
        )

    exported_path = encode_audio_file(
        normalized,
        sample_rate=44100,
        output_path=output_path,
        output_format=output_format,
        ffmpeg_bin=ffmpeg_bin,
        metadata=metadata,
        cover_art=cover_art,
    )

    duration_seconds = round(normalized.shape[1] / 44100.0, 3)
    total_elapsed_seconds = round(monitor.elapsed_seconds + post_sep_elapsed, 2)
    peak_vram_mb = max(
        (v for v in (monitor.peak_vram_mb, post_sep_vram) if v is not None),
        default=None,
    )
    return StyleTransferResponse(
        styleId=recipe.id,
        styleName=recipe.name,
        engineUsed=engine,
        promptUsed=prompt_used,
        separationId=(manifest.separation_id if manifest is not None else "direto"),
        outputPath=str(exported_path),
        outputFilename=exported_path.name,
        outputFormat=output_format,
        previewUrl=preview_url,
        downloadUrl=download_url,
        jobId=job_id,
        durationSeconds=duration_seconds,
        outputLufs=final_lufs,
        outputPeak=peak,
        clipped=(peak > 1.0),
        detectedKeyscale=resolved_keyscale,
        resolvedBpm=resolved_bpm,
        deviceUsed=("http-local" if engine == "acestep-local" else resolved_device),
        elapsedSeconds=total_elapsed_seconds,
        peakVramMb=peak_vram_mb,
    )
