"""Etapa 15.4.2: ponte do celular (pareamento por código e letra só com a chave)."""

from pathlib import Path

from fastapi.testclient import TestClient

from app import lan_bridge as lb
from app.schemas.lyrics import LyricsTranscriptionResponse


class FakeClock:
    def __init__(self) -> None:
        self.now = 1000.0

    def __call__(self) -> float:
        return self.now


def _bridge(tmp_path: Path, clock: FakeClock | None = None):
    shown: list[str] = []
    pairing = lb.PairingCode(on_new_code=shown.append, clock=clock or FakeClock())
    pairing.renew()
    calls: list[dict[str, object]] = []

    def fake_runner(file, **kwargs) -> LyricsTranscriptionResponse:
        calls.append({"name": file.filename, **kwargs})
        return LyricsTranscriptionResponse(
            mode="transcribed",
            language="pt",
            synced_lyrics="[00:01.00]verso",
            line_count=1,
            elapsed_seconds=2.0,
        )

    app = lb.create_bridge_app(
        devices=lb.DeviceStore(tmp_path / "ponte.json"),
        pairing=pairing,
        uploads_dir=tmp_path / "uploads",
        ffmpeg_path=None,
        transcribe_runner=fake_runner,
        ai_available=lambda: True,
    )
    return TestClient(app), pairing, shown, calls


def test_info_is_open_and_says_ai_is_ready(tmp_path: Path) -> None:
    client, *_ = _bridge(tmp_path)
    assert client.get("/ponte/info").json() == {
        "app": "slowcore-ponte",
        "version": 1,
        "aiAvailable": True,
    }


def test_pairing_gives_a_token_that_unlocks_lyrics(tmp_path: Path) -> None:
    client, pairing, shown, calls = _bridge(tmp_path)
    code = shown[-1]
    blocked = client.post("/ponte/lyrics/transcribe", files={"file": ("a.opus", b"x")})
    assert blocked.status_code == 401

    paired = client.post("/ponte/pair", json={"code": code, "deviceName": "Celular de teste"})
    assert paired.status_code == 200
    token = paired.json()["token"]
    assert len(token) > 30
    assert token not in (tmp_path / "ponte.json").read_text(encoding="utf-8")  # só o hash
    assert pairing.code != code  # o código serve uma vez só

    ok = client.post(
        "/ponte/lyrics/transcribe",
        headers={"Authorization": f"Bearer {token}"},
        files={"file": ("musica.opus", b"audio")},
        data={"plainLyrics": "verso", "language": "pt"},
    )
    assert ok.status_code == 200
    assert ok.json()["syncedLyrics"] == "[00:01.00]verso"
    assert calls[0]["name"] == "musica.opus"
    assert calls[0]["plain_lyrics"] == "verso"

    wrong = client.post(
        "/ponte/lyrics/transcribe",
        headers={"Authorization": "Bearer chave-falsa"},
        files={"file": ("musica.opus", b"audio")},
    )
    assert wrong.status_code == 401


def test_wrong_codes_rotate_the_code(tmp_path: Path) -> None:
    client, pairing, shown, _ = _bridge(tmp_path)
    first = shown[-1]
    wrong = "000000" if first != "000000" else "111111"
    for _ in range(lb.MAX_WRONG_CODES):
        assert client.post("/ponte/pair", json={"code": wrong}).status_code == 403
    assert pairing.code != first
    assert client.post("/ponte/pair", json={"code": first}).status_code == 403


def test_expired_code_is_replaced(tmp_path: Path) -> None:
    clock = FakeClock()
    client, pairing, shown, _ = _bridge(tmp_path, clock)
    old = shown[-1]
    clock.now += lb.CODE_TTL_SECONDS + 1
    assert client.post("/ponte/pair", json={"code": old}).status_code == 403
    assert len(shown) == 2  # um código novo apareceu no PC
    assert client.post("/ponte/pair", json={"code": shown[-1]}).status_code == 200


def test_discovery_answers_only_the_right_question() -> None:
    assert lb.discovery_answer(b"SLOWCORE_PONTE?", 8766) == b"SLOWCORE_PONTE 8766"
    assert lb.discovery_answer(b"SLOWCORE_PONTE?\n", 8766) == b"SLOWCORE_PONTE 8766"
    assert lb.discovery_answer(b"outra coisa", 8766) is None
