"""Etapa 15.4: letra com tempo por IA (sem GPU: separador e modelo falsos)."""

from pathlib import Path

import numpy as np
import pytest
import soundfile as sf
from fastapi.testclient import TestClient

from app.ai import lyrics_transcriber as lt
from app.ai.lyrics_transcriber import LyricLine, Segment

SR = 16_000


def _tone(seconds: float, amplitude: float) -> np.ndarray:
    t = np.arange(int(seconds * SR), dtype=np.float32) / SR
    return (amplitude * np.sin(2 * np.pi * 220 * t)).astype(np.float32)


def _write_song(path: Path) -> Path:
    # 2 s de silêncio, 10 s de "voz", 2 s de silêncio, 6 s de "voz".
    mono = np.concatenate([_tone(2, 0), _tone(10, 0.3), _tone(2, 0), _tone(6, 0.3)])
    sf.write(path, np.stack([mono, mono], axis=1), SR)
    return path


def _vocals_passthrough(audio: np.ndarray, sample_rate: int, device: str) -> np.ndarray:
    del sample_rate, device
    return audio


class FakeEngine:
    """Escreve só o segundo trecho com voz na faixa de voz; o primeiro só no áudio original."""

    def __init__(self) -> None:
        self.transcribe_calls: list[float] = []
        self.align_calls: list[list[str]] = []

    def transcribe(self, audio16k: np.ndarray, language: str | None):
        seconds = audio16k.size / SR
        self.transcribe_calls.append(round(seconds, 1))
        if seconds > 15:  # passada inteira na voz separada
            return [
                Segment(14.2, 17.0, "segundo verso inventado"),
                Segment(17.0, 19.5, "Legendas pela comunidade Amara.org", no_speech_prob=0.9),
            ], "pt"
        # passada extra no trecho que ficou sem linha (tempo relativo ao recorte)
        return [
            Segment(0.6, 4.0, "primeiro verso inventado"),
            Segment(4.0, 9.0, "verso do meio"),
        ], "pt"

    def align(self, audio16k: np.ndarray, lines: list[str], language: str | None):
        self.align_calls.append(lines)
        return [LyricLine(2.0 + 2 * i, 3.9 + 2 * i, text) for i, text in enumerate(lines)]


def test_split_lyrics_lines_drops_blank_and_section_markers() -> None:
    text = "[Refrão]\nprimeiro verso\n\n  segundo   verso \r\n(vai!)\nterceiro verso"
    assert lt.split_lyrics_lines(text) == [
        "primeiro verso",
        "segundo verso",
        "(vai!)",
        "terceiro verso",
    ]


def test_language_name_becomes_code() -> None:
    assert lt.language_code("Portuguese") == "pt"
    assert lt.language_code("pt") == "pt"
    assert lt.language_code(None) is None


def test_hallucinations_are_dropped() -> None:
    assert lt.is_hallucination(Segment(0, 1, "Obrigado por assistir!"))
    assert lt.is_hallucination(Segment(0, 1, " ... "))
    assert lt.is_hallucination(Segment(0, 1, "la la la", no_speech_prob=0.8, avg_logprob=-1.5))
    assert lt.is_hallucination(Segment(0, 1, "texto repetido", compression_ratio=3.1))
    assert not lt.is_hallucination(Segment(0, 1, "verso cantado de verdade"))


def test_limit_repeats_keeps_chorus_but_cuts_loops() -> None:
    lines = [LyricLine(i, i + 1, "oh oh") for i in range(7)] + [LyricLine(8, 9, "outro verso")]
    kept = lt.limit_repeats(lines)
    assert [line.text for line in kept] == ["oh oh"] * 4 + ["outro verso"]


def test_voiced_gaps_finds_voice_without_lines() -> None:
    vocals = np.concatenate([_tone(2, 0), _tone(10, 0.3), _tone(2, 0), _tone(6, 0.3)])
    gaps = lt.voiced_gaps(vocals, covered=[(14.0, 20.0)])
    assert len(gaps) == 1
    start, end = gaps[0]
    assert start == pytest.approx(2.0, abs=0.5)
    assert end == pytest.approx(12.0, abs=0.5)
    assert lt.voiced_gaps(vocals, covered=[(0.0, 20.0)]) == []


def test_lrc_format() -> None:
    lines = [LyricLine(3.856, 6.0, "primeiro"), LyricLine(65.5, 67.0, "segundo")]
    assert lt.to_lrc(lines) == "[00:03.86]primeiro\n[01:05.50]segundo"


def test_misaligned_lyrics_are_flagged() -> None:
    squeezed = [LyricLine(10.0, 10.05, f"linha {i}") for i in range(8)]
    assert lt.looks_misaligned(squeezed)
    assert not lt.looks_misaligned([LyricLine(i * 2.0, i * 2.0 + 1.8, "ok") for i in range(8)])


def test_aligns_existing_lyrics_instead_of_transcribing(tmp_path: Path) -> None:
    engine = FakeEngine()
    result = lt.transcribe_lyrics(
        _write_song(tmp_path / "musica.wav"),
        plain_lyrics="[Refrão]\nprimeiro verso\nsegundo verso",
        language="pt",
        device_pref="cpu",
        separator=_vocals_passthrough,
        engine=engine,
    )
    assert result.mode == "aligned"
    assert engine.align_calls == [["primeiro verso", "segundo verso"]]
    assert engine.transcribe_calls == []
    assert result.lrc == "[00:02.00]primeiro verso\n[00:04.00]segundo verso"
    assert result.warnings == []


def test_transcribes_and_fills_voice_gap_from_the_original_mix(tmp_path: Path) -> None:
    engine = FakeEngine()
    result = lt.transcribe_lyrics(
        _write_song(tmp_path / "musica.wav"),
        device_pref="cpu",
        separator=_vocals_passthrough,
        engine=engine,
    )
    assert result.mode == "transcribed"
    assert result.language == "pt"
    assert len(engine.transcribe_calls) == 2  # voz inteira + trecho sem linha
    texts = [line.text for line in result.lines]
    assert texts == ["primeiro verso inventado", "verso do meio", "segundo verso inventado"]
    assert result.lines[0].start == pytest.approx(2.1, abs=0.6)


def test_route_returns_lrc_marked_as_ai(client: TestClient, tmp_path: Path, monkeypatch) -> None:
    client.app.state.uploads_dir = tmp_path / "uploads"
    captured: dict[str, object] = {}

    def fake_transcribe(path: Path, **kwargs):
        captured["exists"] = path.is_file()
        captured.update(kwargs)
        return lt.LyricsTranscription("aligned", "pt", [LyricLine(1.0, 2.0, "verso")], 1.5)

    monkeypatch.setattr("app.routers.lyrics.is_transcriber_available", lambda: True)
    monkeypatch.setattr("app.routers.lyrics.transcribe_lyrics", fake_transcribe)
    song = _write_song(tmp_path / "musica.wav")
    with song.open("rb") as fh:
        response = client.post(
            "/api/lyrics/transcribe",
            files={"file": ("musica.wav", fh, "audio/wav")},
            data={"plainLyrics": "verso", "language": "pt"},
        )
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["syncedLyrics"] == "[00:01.00]verso"
    assert body["aiGenerated"] is True
    assert body["mode"] == "aligned"
    assert captured["exists"] is True
    assert captured["plain_lyrics"] == "verso"
    assert not any((tmp_path / "uploads" / "lyrics-tmp").iterdir())  # áudio apagado depois


def test_route_rejects_unknown_format_and_missing_ai(client: TestClient, monkeypatch) -> None:
    monkeypatch.setattr("app.routers.lyrics.is_transcriber_available", lambda: False)
    response = client.post(
        "/api/lyrics/transcribe", files={"file": ("musica.wav", b"x", "audio/wav")}
    )
    assert response.status_code == 503
    monkeypatch.setattr("app.routers.lyrics.is_transcriber_available", lambda: True)
    response = client.post(
        "/api/lyrics/transcribe", files={"file": ("nota.txt", b"x", "text/plain")}
    )
    assert response.status_code == 422


def test_status_route(client: TestClient) -> None:
    body = client.get("/api/lyrics/status").json()
    assert body["modelName"] == "large-v3"
    assert body["device"] in ("cuda", "cpu")
    assert isinstance(body["available"], bool)
