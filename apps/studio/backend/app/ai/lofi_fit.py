"""Aviso de aptidão para Lo-Fi: a música tende a ficar boa na troca de estilo? (fraqueza P3)

Estimativa simples e explicável, nunca um bloqueio. Usa dois sinais que separaram as faixas boas
das difíceis nas escutas às cegas da pesquisa Lo-Fi (docs/pesquisa-estilo-lofi.md, R0–R0c):

1. **Voz estridente ou gritada:** parte da energia da voz entre 2 e 5 kHz. Nas faixas que
   ficaram boas, 4–6 %; nas difíceis (voz gritada, voz aguda estridente, rock), 9–32 %.
2. **Música agitada:** ataques (onsets) por segundo na mistura. Calmas: 2–5/s; agitadas: > 5/s.

Os limites foram ajustados em só 8 trechos e 1 ouvinte: servem para avisar, não para decidir.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path
from typing import Literal

import librosa
import numpy as np
import soundfile as sf

from app.schemas.producer import StemFileInfo

LofiFitLevel = Literal["boa", "media", "dificil", "instrumental"]

VOCAL_STRIDENT_MEDIUM = 0.07
VOCAL_STRIDENT_HIGH = 0.15
ONSETS_BUSY_PER_SECOND = 5.0
# Voz mais de 20 dB abaixo da mistura: trata como faixa instrumental.
INSTRUMENTAL_VOCAL_DB = -20.0


@dataclass(slots=True)
class LofiFitResult:
    level: LofiFitLevel
    label: str
    reasons: list[str] = field(default_factory=list)
    vocal_upper_mid_share: float | None = None
    onsets_per_second: float | None = None
    vocal_level_db: float | None = None


def _mono(audio: np.ndarray) -> np.ndarray:
    return np.mean(audio, axis=0).astype(np.float32) if audio.ndim == 2 else audio


def _rms_db(x: np.ndarray) -> float:
    return float(20 * np.log10(np.sqrt(np.mean(np.square(x))) + 1e-9))


def vocal_upper_mid_share(vocals: np.ndarray, sr: int) -> float:
    """Parte da energia da voz entre 2 e 5 kHz (só nos trechos em que há voz)."""
    v = _mono(vocals)
    spec = np.abs(librosa.stft(v, n_fft=4096, hop_length=1024)) ** 2
    frame_energy = spec.sum(axis=0)
    active = frame_energy > 0.01 * float(frame_energy.max() + 1e-12)
    spec = spec[:, active] if np.any(active) else spec
    freqs = librosa.fft_frequencies(sr=sr, n_fft=4096)
    total = float(spec[(freqs >= 60) & (freqs < 16000)].sum()) + 1e-12
    return float(spec[(freqs >= 2000) & (freqs < 5000)].sum()) / total


def onsets_per_second(mix: np.ndarray, sr: int) -> float:
    m = _mono(mix)
    onsets = librosa.onset.onset_detect(y=m, sr=sr, units="time")
    return float(len(onsets)) / max(1e-6, m.size / float(sr))


def assess_lofi_fit(mix: np.ndarray, vocals: np.ndarray | None, sr: int) -> LofiFitResult:
    """Avalia um trecho (mistura e, se houver, a voz separada) e explica o porquê."""
    busy = onsets_per_second(mix, sr)
    reasons: list[str] = []
    vocal_db: float | None = None
    share: float | None = None

    if vocals is not None:
        vocal_db = _rms_db(_mono(vocals)) - _rms_db(_mono(mix))
    if vocals is None or vocal_db is None or vocal_db < INSTRUMENTAL_VOCAL_DB:
        return LofiFitResult(
            level="instrumental",
            label="Instrumental: a versão Lo-Fi sai bem diferente da original",
            reasons=["Sem voz para guiar, a IA cria uma base nova que lembra pouco a música."],
            onsets_per_second=round(busy, 2),
            vocal_level_db=None if vocal_db is None else round(vocal_db, 1),
        )

    share = vocal_upper_mid_share(vocals, sr)
    strong = 0
    medium = 0
    if share >= VOCAL_STRIDENT_HIGH:
        strong += 1
        reasons.append(
            "A voz é estridente ou gritada; em Lo-Fi, que é calmo e abafado, ela tende a destoar."
        )
    elif share >= VOCAL_STRIDENT_MEDIUM:
        medium += 1
        reasons.append("A voz tem bastante brilho; pode destoar um pouco da base calma.")
    if busy > ONSETS_BUSY_PER_SECOND:
        medium += 1
        reasons.append("A música é agitada (muitos ataques por segundo); Lo-Fi pede calma.")

    if strong or medium >= 2:
        level: LofiFitLevel = "dificil"
        label = "Difícil: o resultado tende a soar estranho"
    elif medium == 1:
        level = "media"
        label = "Pode funcionar: vale testar um trecho antes"
    else:
        level = "boa"
        label = "Combina bem com Lo-Fi"
        reasons.append("Voz suave e música calma: o tipo que ficou melhor nas escutas.")

    return LofiFitResult(
        level=level,
        label=label,
        reasons=reasons,
        vocal_upper_mid_share=round(share, 3),
        onsets_per_second=round(busy, 2),
        vocal_level_db=round(vocal_db, 1),
    )


# Janela analisada: 60 s no meio da música (onde costuma ter voz e refrão), ou a música toda.
FIT_WINDOW_SECONDS = 60.0


def assess_separation_lofi_fit(
    sep_dir: Path, stems: list[StemFileInfo]
) -> tuple[LofiFitResult, float]:
    """Avalia uma separação Demucs já salva (soma dos stems = mistura). Devolve o resultado e os
    segundos analisados."""
    # "no_vocals" já é a soma dos instrumentos: entraria em dobro na mistura.
    by_name = {
        s.stem_name: sep_dir / s.filename
        for s in stems
        if s.stem_name != "no_vocals" and (sep_dir / s.filename).is_file()
    }
    if not by_name:
        raise FileNotFoundError("Nenhum stem encontrado para esta separação.")
    info = sf.info(str(next(iter(by_name.values()))))
    sr = int(info.samplerate)
    total = int(info.frames)
    win = min(total, int(FIT_WINDOW_SECONDS * sr))
    start = max(0, total // 2 - win // 2)
    parts: dict[str, np.ndarray] = {}
    for name, path in by_name.items():
        data, _ = sf.read(str(path), start=start, frames=win, dtype="float32", always_2d=True)
        parts[name] = data.T
    length = min(p.shape[1] for p in parts.values())
    mix = sum(p[:, :length] for p in parts.values())
    vocals = parts.get("vocals")
    result = assess_lofi_fit(mix, None if vocals is None else vocals[:, :length], sr)
    return result, round(length / float(sr), 2)
