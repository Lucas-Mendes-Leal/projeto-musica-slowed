"""Etapa 15.4: letra com tempo gerada por IA local na GPU.

Dois caminhos:
- **alinhar**: já existe a letra sem tempo (YouTube Music, Letras.mus.br); a IA só marca
  quando cada linha é cantada. É o caminho mais confiável (texto exato).
- **transcrever**: não existe letra nenhuma; a IA escuta a voz e escreve (pode errar palavras).

A voz é separada antes (Demucs), porque a IA erra menos sem a batida. Trechos em que há voz
mas a IA não escreveu nada (acontece em rap rápido ou voz com efeito) são transcritos de novo
com o áudio original. Frases que a IA "inventa" em silêncio são descartadas.
"""

from __future__ import annotations

import gc
import re
import threading
import time
import unicodedata
from collections.abc import Callable
from dataclasses import dataclass, field
from pathlib import Path
from typing import Literal, Protocol

import librosa
import numpy as np

from app.ai.gpu_runtime import resolve_compute_device
from app.ai.stem_separator import _demucs_separate_arrays, unload_demucs_cache
from app.dsp.ffmpeg_tools import decode_audio_stereo

WHISPER_MODEL_NAME = "large-v3"
WHISPER_SAMPLE_RATE = 16_000
MAX_LYRICS_LINES = 400
MAX_LINE_CHARS = 200

TranscriptionMode = Literal["aligned", "transcribed"]

# Frases que modelos de transcrição costumam "inventar" em trechos sem voz.
_HALLUCINATION_PHRASES = (
    "legendas pela comunidade amara org",
    "legenda por",
    "legendado por",
    "obrigado por assistir",
    "obrigada por assistir",
    "inscreva se no canal",
    "deixe seu like",
    "thanks for watching",
    "subtitles by",
    "amara org",
)
# Só colchetes: "[Refrão]" é marcação; "(vai!)" entre parênteses costuma ser cantado.
_SECTION_MARKER = re.compile(r"^\s*\[[^\]]{1,40}\]\s*$")


@dataclass(slots=True)
class Segment:
    """Trecho escrito pela IA (tempo em segundos)."""

    start: float
    end: float
    text: str
    avg_logprob: float = 0.0
    no_speech_prob: float = 0.0
    compression_ratio: float = 1.0


@dataclass(slots=True)
class LyricLine:
    start: float
    end: float
    text: str


@dataclass(slots=True)
class LyricsTranscription:
    mode: TranscriptionMode
    language: str | None
    lines: list[LyricLine]
    elapsed_seconds: float
    warnings: list[str] = field(default_factory=list)

    @property
    def lrc(self) -> str:
        return to_lrc(self.lines)


class WhisperEngine(Protocol):
    """O que o serviço precisa do modelo (trocado por um falso nos testes)."""

    def transcribe(
        self, audio16k: np.ndarray, language: str | None
    ) -> tuple[list[Segment], str | None]: ...

    def align(
        self, audio16k: np.ndarray, lines: list[str], language: str | None
    ) -> list[LyricLine]: ...


VocalsSeparator = Callable[[np.ndarray, int, str], np.ndarray]


# ---------------------------------------------------------------- funções puras


def _comparable(text: str) -> str:
    folded = unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode().lower()
    return re.sub(r"[^a-z0-9]+", " ", folded).strip()


def split_lyrics_lines(text: str) -> list[str]:
    """Letra sem tempo -> uma linha por verso (sem linhas vazias nem "[Refrão]")."""
    lines: list[str] = []
    for raw in text.replace("\r\n", "\n").split("\n"):
        line = re.sub(r"\s+", " ", raw).strip()
        if not line or _SECTION_MARKER.match(line):
            continue
        lines.append(line[:MAX_LINE_CHARS])
        if len(lines) >= MAX_LYRICS_LINES:
            break
    return lines


def is_hallucination(segment: Segment) -> bool:
    """Descarta frases típicas de silêncio, trechos sem fala e repetição em laço."""
    key = _comparable(segment.text)
    if not key:
        return True
    if any(phrase in key for phrase in _HALLUCINATION_PHRASES):
        return True
    if segment.no_speech_prob > 0.6 and segment.avg_logprob < -1.0:
        return True
    return segment.compression_ratio > 2.4


def limit_repeats(lines: list[LyricLine], max_run: int = 4) -> list[LyricLine]:
    """Mesma frase seguida mais de `max_run` vezes é a IA presa em laço, não refrão."""
    kept: list[LyricLine] = []
    run = 0
    previous = None
    for line in lines:
        key = _comparable(line.text)
        run = run + 1 if key == previous else 1
        previous = key
        if run <= max_run:
            kept.append(line)
    return kept


def voiced_gaps(
    vocals16k: np.ndarray,
    covered: list[tuple[float, float]],
    *,
    frame_seconds: float = 0.5,
    min_gap_seconds: float = 4.0,
) -> list[tuple[float, float]]:
    """Trechos com voz audível (na faixa de voz separada) que nenhuma linha cobre."""
    frame = int(frame_seconds * WHISPER_SAMPLE_RATE)
    if frame <= 0 or vocals16k.size < frame:
        return []
    count = vocals16k.size // frame
    rms = np.sqrt(np.mean(vocals16k[: count * frame].reshape(count, frame) ** 2, axis=1))
    loud = rms[rms > 1e-4]
    if loud.size == 0:
        return []
    voiced = rms > max(0.25 * float(np.median(loud)), 0.005)
    for start, end in covered:
        voiced[max(0, int(start / frame_seconds)) : int(np.ceil(end / frame_seconds))] = False

    gaps: list[tuple[float, float]] = []
    index = 0
    while index < count:
        if not voiced[index]:
            index += 1
            continue
        begin = index
        # Junta pedaços com voz separados por pausas curtas (até 1 s).
        silent_run = 0
        while index < count and silent_run <= int(1.0 / frame_seconds):
            silent_run = 0 if voiced[index] else silent_run + 1
            index += 1
        end_index = index - silent_run
        if (end_index - begin) * frame_seconds >= min_gap_seconds:
            gaps.append((begin * frame_seconds, end_index * frame_seconds))
    return gaps


def segments_to_lines(segments: list[Segment]) -> list[LyricLine]:
    ordered = sorted(
        (s for s in segments if not is_hallucination(s)),
        key=lambda s: s.start,
    )
    lines: list[LyricLine] = []
    for seg in ordered:
        text = re.sub(r"\s+", " ", seg.text).strip()[:MAX_LINE_CHARS]
        if (
            lines
            and seg.start < lines[-1].end - 0.5
            and _comparable(text) == _comparable(lines[-1].text)
        ):
            continue  # mesmo trecho escrito duas vezes (passada extra sobre o áudio original)
        lines.append(LyricLine(start=max(0.0, seg.start), end=max(seg.start, seg.end), text=text))
    return limit_repeats(lines)[:MAX_LYRICS_LINES]


def language_code(name: str | None) -> str | None:
    """O modelo às vezes devolve o nome ("portuguese"); a API usa o código ("pt")."""
    if not name:
        return None
    clean = name.strip().lower()
    if len(clean) <= 3:
        return clean
    try:
        from whisper.tokenizer import TO_LANGUAGE_CODE

        return TO_LANGUAGE_CODE.get(clean, clean)
    except ImportError:
        return clean


def format_lrc_timestamp(seconds: float) -> str:
    centis = max(0, int(round(seconds * 100)))
    minutes, centis = divmod(centis, 6000)
    return f"[{minutes:02d}:{centis // 100:02d}.{centis % 100:02d}]"


def to_lrc(lines: list[LyricLine]) -> str:
    return "\n".join(f"{format_lrc_timestamp(line.start)}{line.text}" for line in lines)


def looks_misaligned(lines: list[LyricLine]) -> bool:
    """Letra de outra música: a IA espreme muitas linhas em tempo quase zero."""
    if len(lines) < 4:
        return False
    squeezed = sum(1 for line in lines if line.end - line.start < 0.15)
    return squeezed / len(lines) > 0.3


# ---------------------------------------------------------------- motor real


class _StableWhisperEngine:
    """faster-whisper (transcrição rápida na GPU) + stable-ts (tempo de cada linha)."""

    def __init__(self, device: str) -> None:
        import stable_whisper
        import torch  # noqa: F401  (carrega as DLLs CUDA antes do ctranslate2 no Windows)

        compute_type = "float16" if device.startswith("cuda") else "int8"
        self.model = stable_whisper.load_faster_whisper(
            WHISPER_MODEL_NAME,
            device="cuda" if device.startswith("cuda") else "cpu",
            compute_type=compute_type,
        )

    def transcribe(
        self, audio16k: np.ndarray, language: str | None
    ) -> tuple[list[Segment], str | None]:
        result = self.model.transcribe(
            audio16k,
            language=language,
            vad=False,
            condition_on_previous_text=False,
            beam_size=5,
            verbose=None,
        )
        segments = [
            Segment(
                start=float(s.start),
                end=float(s.end),
                text=str(s.text),
                avg_logprob=float(getattr(s, "avg_logprob", 0.0) or 0.0),
                no_speech_prob=float(getattr(s, "no_speech_prob", 0.0) or 0.0),
                compression_ratio=float(getattr(s, "compression_ratio", 1.0) or 1.0),
            )
            for s in result.segments
        ]
        return segments, language_code(getattr(result, "language", None)) or language

    def align(
        self, audio16k: np.ndarray, lines: list[str], language: str | None
    ) -> list[LyricLine]:
        result = self.model.align(
            audio16k,
            "\n".join(lines),
            language=language or "pt",
            original_split=True,
            verbose=None,
        )
        return [
            LyricLine(start=float(s.start), end=float(s.end), text=str(s.text).strip())
            for s in result.segments
        ]


_ENGINE: _StableWhisperEngine | None = None
_ENGINE_DEVICE: str | None = None
_GPU_LOCK = threading.Lock()


def _get_engine(device: str) -> _StableWhisperEngine:
    global _ENGINE, _ENGINE_DEVICE
    if _ENGINE is None or device != _ENGINE_DEVICE:
        _ENGINE = None
        gc.collect()
        _ENGINE = _StableWhisperEngine(device)
        _ENGINE_DEVICE = device
    return _ENGINE


def unload_whisper_cache() -> None:
    """Libera o modelo de transcrição da memória da GPU."""
    global _ENGINE, _ENGINE_DEVICE
    _ENGINE = None
    _ENGINE_DEVICE = None
    gc.collect()
    try:
        import torch

        if torch.cuda.is_available():
            torch.cuda.empty_cache()
    except Exception:
        pass


def is_transcriber_available() -> bool:
    import importlib.util

    return all(
        importlib.util.find_spec(name) is not None
        for name in ("faster_whisper", "stable_whisper", "demucs")
    )


def _demucs_vocals(audio: np.ndarray, sample_rate: int, device: str) -> np.ndarray:
    stems = _demucs_separate_arrays(audio, sample_rate, "htdemucs", device, 1)
    unload_demucs_cache()
    return stems["vocals"]


# ---------------------------------------------------------------- serviço


def transcribe_lyrics(
    source_path: Path,
    *,
    plain_lyrics: str | None = None,
    language: str | None = None,
    ffmpeg_bin: str | None = None,
    device_pref: Literal["auto", "cuda", "cpu"] = "auto",
    separator: VocalsSeparator | None = None,
    engine: WhisperEngine | None = None,
) -> LyricsTranscription:
    """Gera letra com tempo: alinha `plain_lyrics` quando houver; senão, transcreve."""
    started = time.perf_counter()
    device = resolve_compute_device(device_pref)
    wanted_lines = split_lyrics_lines(plain_lyrics or "")
    clean_language = (language or "").strip().lower()[:8] or None

    audio, sample_rate = decode_audio_stereo(source_path, ffmpeg_bin=ffmpeg_bin)
    if audio.size == 0:
        raise ValueError("O áudio está vazio.")

    with _GPU_LOCK:
        vocals_stereo = (separator or _demucs_vocals)(audio, sample_rate, device)
        vocals16k = _to_mono16k(vocals_stereo, sample_rate)
        active_engine = engine or _get_engine(device)
        warnings: list[str] = []

        if wanted_lines:
            lines = active_engine.align(vocals16k, wanted_lines, clean_language)
            if looks_misaligned(lines):
                warnings.append(
                    "Boa parte das linhas não foi encontrada no áudio: a letra pode ser de "
                    "outra versão da música."
                )
            elapsed = round(time.perf_counter() - started, 2)
            return LyricsTranscription("aligned", clean_language, lines, elapsed, warnings)

        segments, detected = active_engine.transcribe(vocals16k, clean_language)
        covered = [(s.start, s.end) for s in segments if not is_hallucination(s)]
        gaps = voiced_gaps(vocals16k, covered)
        if gaps:
            mix16k = _to_mono16k(audio, sample_rate)
            for gap_start, gap_end in gaps:
                begin = max(0.0, gap_start - 0.5)
                chunk = mix16k[
                    int(begin * WHISPER_SAMPLE_RATE) : int((gap_end + 0.5) * WHISPER_SAMPLE_RATE)
                ]
                extra, _ = active_engine.transcribe(chunk, detected or clean_language)
                segments.extend(
                    Segment(
                        start=s.start + begin,
                        end=s.end + begin,
                        text=s.text,
                        avg_logprob=s.avg_logprob,
                        no_speech_prob=s.no_speech_prob,
                        compression_ratio=s.compression_ratio,
                    )
                    for s in extra
                )
        lines = segments_to_lines(segments)
        if not lines:
            warnings.append("A IA não encontrou voz cantada nesta música.")
        elapsed = round(time.perf_counter() - started, 2)
        return LyricsTranscription(
            "transcribed", detected or clean_language, lines, elapsed, warnings
        )


def _to_mono16k(audio: np.ndarray, sample_rate: int) -> np.ndarray:
    mono = audio.mean(axis=0) if audio.ndim == 2 else audio
    if sample_rate != WHISPER_SAMPLE_RATE:
        mono = librosa.resample(mono, orig_sr=sample_rate, target_sr=WHISPER_SAMPLE_RATE)
    return np.ascontiguousarray(mono, dtype=np.float32)
