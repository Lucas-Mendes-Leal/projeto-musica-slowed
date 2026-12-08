import gc
import json
from collections.abc import Callable
from datetime import UTC, datetime
from pathlib import Path
from typing import Any
from uuid import uuid4

import librosa
import numpy as np
import soundfile as sf

from app.ai.gpu_runtime import VramMonitor, resolve_compute_device
from app.dsp.ffmpeg_tools import decode_audio_stereo
from app.dsp.metadata import sanitize_filename_stem
from app.schemas.producer import (
    DemucsModelName,
    DevicePreference,
    StemFileInfo,
    StemSeparationResponse,
)

STEM_LABELS_PT: dict[str, str] = {
    "vocals": "Voz",
    "drums": "Bateria",
    "bass": "Baixo",
    "other": "Harmonia & Outros",
    "guitar": "Guitarra / Violão",
    "piano": "Piano / Teclas",
    "no_vocals": "Instrumental (Karaokê)",
}

SeparatorCallable = Callable[
    [np.ndarray, int, DemucsModelName, str, int],
    dict[str, np.ndarray],
]

_MODEL_CACHE: dict[DemucsModelName, Any] = {}


def safe_separation_id(raw_id: str) -> str:
    """Valida separation_id impedindo caracteres de path traversal."""
    cleaned = raw_id.strip()
    if not cleaned or Path(cleaned).name != cleaned or ".." in cleaned:
        raise ValueError("Identificador de separação inválido.")
    return cleaned


def unload_demucs_cache() -> None:
    """Libera modelos Demucs em memória e limpa o cache CUDA antes de carregar outros modelos."""
    _MODEL_CACHE.clear()
    gc.collect()
    try:
        import torch

        if torch.cuda.is_available():
            torch.cuda.empty_cache()
    except Exception:
        pass


def _get_demucs_model(model_name: DemucsModelName) -> Any:
    if model_name in _MODEL_CACHE:
        return _MODEL_CACHE[model_name]

    from demucs.pretrained import get_model

    model = get_model(model_name)
    model.eval()
    _MODEL_CACHE[model_name] = model
    return model


def _demucs_separate_arrays(
    audio: np.ndarray,
    sample_rate: int,
    model_name: DemucsModelName,
    device: str,
    shifts: int,
) -> dict[str, np.ndarray]:
    """Executa separação de stems em memória sem usar CLI nem torchaudio.load/save."""
    import torch
    from demucs.apply import apply_model

    model = _get_demucs_model(model_name)
    target_sr = int(getattr(model, "samplerate", 44100))

    working = np.ascontiguousarray(audio, dtype=np.float32)
    if sample_rate != target_sr:
        resampled_ch0 = librosa.resample(working[0], orig_sr=sample_rate, target_sr=target_sr)
        resampled_ch1 = librosa.resample(working[1], orig_sr=sample_rate, target_sr=target_sr)
        working = np.ascontiguousarray(np.vstack([resampled_ch0, resampled_ch1]), dtype=np.float32)

    wav = torch.from_numpy(working).to(torch.float32)
    ref = wav.mean(0)
    mean = ref.mean()
    std = ref.std() + 1e-8

    with torch.no_grad():
        sources = apply_model(
            model,
            ((wav - mean) / std)[None],
            device=device,
            shifts=shifts,
            split=True,
            overlap=0.25,
            progress=False,
        )

    sources = sources * std + mean
    sources_np = sources.squeeze(0).detach().cpu().numpy().astype(np.float32, copy=False)

    stems: dict[str, np.ndarray] = {}
    for index, stem_name in enumerate(model.sources):
        stem_audio = np.ascontiguousarray(sources_np[index], dtype=np.float32)
        if sample_rate != target_sr:
            ch0 = librosa.resample(stem_audio[0], orig_sr=target_sr, target_sr=sample_rate)
            ch1 = librosa.resample(stem_audio[1], orig_sr=target_sr, target_sr=sample_rate)
            stem_audio = np.ascontiguousarray(np.vstack([ch0, ch1]), dtype=np.float32)
        stems[str(stem_name)] = stem_audio

    if device.startswith("cuda"):
        model.to("cpu")
    return stems


def _build_no_vocals_mix(stems: dict[str, np.ndarray]) -> np.ndarray | None:
    instrumental_parts = [
        arr for name, arr in stems.items() if name not in ("vocals", "no_vocals")
    ]
    if not instrumental_parts:
        return None
    max_len = max(part.shape[1] for part in instrumental_parts)
    acc = np.zeros((2, max_len), dtype=np.float32)
    for part in instrumental_parts:
        acc[:, : part.shape[1]] += part
    return np.ascontiguousarray(np.clip(acc, -0.999, 0.999), dtype=np.float32)


def separate_audio_to_stems(
    source_path: Path,
    stems_dir: Path,
    *,
    model_name: DemucsModelName = "htdemucs",
    device_pref: DevicePreference = "auto",
    shifts: int = 1,
    track_id: str | None = None,
    title: str | None = None,
    artist: str | None = None,
    ffmpeg_bin: str | None = None,
    separator_fn: SeparatorCallable | None = None,
) -> StemSeparationResponse:
    """Separa voz, bateria, baixo e harmonia em WAV 24-bit e grava manifesto local."""
    if not source_path.is_file():
        raise FileNotFoundError(f"Arquivo de origem não encontrado: {source_path}")

    audio, sample_rate = decode_audio_stereo(source_path, ffmpeg_bin=ffmpeg_bin)
    duration_seconds = round(audio.shape[1] / float(sample_rate), 3)
    resolved_device = resolve_compute_device(device_pref)

    runner = separator_fn or _demucs_separate_arrays
    with VramMonitor(resolved_device) as monitor:
        raw_stems = runner(audio, sample_rate, model_name, resolved_device, shifts)

    if not raw_stems:
        raise RuntimeError("A separação não retornou nenhuma faixa de áudio (stem).")

    no_vocals = _build_no_vocals_mix(raw_stems)
    ordered_stems = dict(raw_stems)
    if no_vocals is not None and "no_vocals" not in ordered_stems:
        ordered_stems["no_vocals"] = no_vocals

    safe_stem = sanitize_filename_stem(title or source_path.stem)
    separation_id = f"{safe_stem}_{uuid4().hex[:8]}"
    sep_dir = stems_dir / separation_id
    sep_dir.mkdir(parents=True, exist_ok=True)

    stem_entries: list[StemFileInfo] = []
    for stem_name, stem_array in ordered_stems.items():
        filename = f"{stem_name}.wav"
        target_wav = sep_dir / filename
        interleaved = np.ascontiguousarray(
            np.clip(stem_array.T, -0.9999, 0.9999),
            dtype=np.float32,
        )
        sf.write(str(target_wav), interleaved, sample_rate, subtype="PCM_24", format="WAV")
        url = f"/api/producer/stems/{separation_id}/{filename}"
        stem_entries.append(
            StemFileInfo(
                stemName=stem_name,
                label=STEM_LABELS_PT.get(stem_name, stem_name.title()),
                filename=filename,
                filePath=str(target_wav),
                previewUrl=url,
                downloadUrl=f"{url}?download=1",
            )
        )

    created_at = datetime.now(UTC).isoformat().replace("+00:00", "Z")
    manifest = StemSeparationResponse(
        separationId=separation_id,
        trackId=track_id,
        title=title or source_path.stem,
        artist=artist,
        modelName=model_name,
        sampleRate=sample_rate,
        durationSeconds=duration_seconds,
        deviceUsed=resolved_device,
        elapsedSeconds=monitor.elapsed_seconds,
        peakVramMb=monitor.peak_vram_mb,
        stems=stem_entries,
        createdAt=created_at,
    )
    manifest_path = sep_dir / "manifest.json"
    manifest_path.write_text(
        manifest.model_dump_json(by_alias=True, indent=2),
        encoding="utf-8",
    )
    return manifest


def load_separation_manifest(
    stems_dir: Path,
    separation_id: str,
) -> tuple[Path, StemSeparationResponse]:
    """Lê o manifesto de uma separação existente garantindo proteção contra path traversal."""
    clean_id = safe_separation_id(separation_id)
    resolved_base = stems_dir.resolve()
    sep_dir = (resolved_base / clean_id).resolve()
    manifest_path = sep_dir / "manifest.json"
    if sep_dir.parent != resolved_base or not manifest_path.is_file():
        raise FileNotFoundError("Separação de stems solicitada não foi encontrada.")
    raw = json.loads(manifest_path.read_text(encoding="utf-8"))
    return sep_dir, StemSeparationResponse.model_validate(raw)


def list_separations(stems_dir: Path) -> list[StemSeparationResponse]:
    """Lista todas as separações em data/stems ordenadas da mais recente para a mais antiga."""
    if not stems_dir.is_dir():
        return []

    items: list[StemSeparationResponse] = []
    for child in stems_dir.iterdir():
        if not child.is_dir():
            continue
        manifest_path = child / "manifest.json"
        if not manifest_path.is_file():
            continue
        try:
            raw = json.loads(manifest_path.read_text(encoding="utf-8"))
            items.append(StemSeparationResponse.model_validate(raw))
        except Exception:
            continue

    items.sort(key=lambda item: item.created_at, reverse=True)
    return items
