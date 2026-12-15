"""Etapa 15.4.2: ponte do celular com o PC pela rede de casa (só para gerar letra com IA).

O Estúdio continua só no próprio PC (127.0.0.1). Esta ponte é um servidor separado, ligado
quando o usuário quer, que aceita apenas três pedidos:
- `GET  /ponte/info`: o celular confirma que achou o SlowCore;
- `POST /ponte/pair`: troca o código de 6 dígitos mostrado no PC por uma chave do aparelho;
- `POST /ponte/lyrics/transcribe`: com a chave, envia a música e recebe a letra com tempo.

O celular acha o PC sozinho mandando "SLOWCORE_PONTE?" por broadcast UDP na porta 8767.
As chaves ficam guardadas só como hash em `data/ponte_celular.json`.

Uso: `.venv\\Scripts\\python -m app.lan_bridge` (ou `python start_app.py --ponte-celular`).
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import secrets
import socket
import threading
import time
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import UTC, datetime
from pathlib import Path
from typing import Annotated

from fastapi import Depends, FastAPI, File, Form, Header, HTTPException, UploadFile, status
from pydantic import BaseModel, Field

from app.ai.lyrics_transcriber import is_transcriber_available
from app.config import REPO_ROOT, get_settings
from app.routers.lyrics import run_transcription_upload
from app.schemas.lyrics import LyricsTranscriptionResponse

BRIDGE_HTTP_PORT = 8766
DISCOVERY_UDP_PORT = 8767
DISCOVERY_QUESTION = b"SLOWCORE_PONTE?"
DISCOVERY_ANSWER_PREFIX = b"SLOWCORE_PONTE "
CODE_TTL_SECONDS = 10 * 60
MAX_WRONG_CODES = 5
MAX_DEVICES = 10
DEFAULT_STORE_PATH = REPO_ROOT / "data" / "ponte_celular.json"


def _hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


@dataclass
class PairingCode:
    """Código de 6 dígitos que o usuário lê no PC e digita no celular."""

    on_new_code: Callable[[str], None] = lambda code: None
    clock: Callable[[], float] = time.monotonic
    code: str = ""
    created_at: float = 0.0
    wrong_attempts: int = 0
    _lock: threading.Lock = field(default_factory=threading.Lock)

    def renew(self) -> str:
        self.code = f"{secrets.randbelow(1_000_000):06d}"
        self.created_at = self.clock()
        self.wrong_attempts = 0
        self.on_new_code(self.code)
        return self.code

    def check(self, typed: str) -> bool:
        """Confere o código. Expirado ou errado demais vezes: gera outro (mostrado no PC)."""
        with self._lock:
            if not self.code or self.clock() - self.created_at > CODE_TTL_SECONDS:
                self.renew()
                return False
            if hmac.compare_digest(typed.strip(), self.code):
                self.renew()  # cada código serve uma vez
                return True
            self.wrong_attempts += 1
            if self.wrong_attempts >= MAX_WRONG_CODES:
                self.renew()
            return False


class DeviceStore:
    """Aparelhos pareados (nome + hash da chave), num JSON dentro de data/."""

    def __init__(self, path: Path) -> None:
        self.path = path
        self._lock = threading.Lock()

    def _load(self) -> list[dict[str, str]]:
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
            devices = data.get("devices", [])
            return [d for d in devices if isinstance(d, dict) and "tokenHash" in d]
        except (OSError, ValueError):
            return []

    def add(self, device_name: str) -> str:
        token = secrets.token_urlsafe(32)
        with self._lock:
            devices = self._load()
            devices.append(
                {
                    "name": device_name.strip()[:60] or "Celular",
                    "tokenHash": _hash_token(token),
                    "createdAt": datetime.now(UTC).isoformat(timespec="seconds"),
                }
            )
            self.path.parent.mkdir(parents=True, exist_ok=True)
            payload = {"devices": devices[-MAX_DEVICES:]}
            self.path.write_text(json.dumps(payload, ensure_ascii=False, indent=2), "utf-8")
        return token

    def is_valid(self, token: str) -> bool:
        if not token:
            return False
        wanted = _hash_token(token)
        return any(hmac.compare_digest(d["tokenHash"], wanted) for d in self._load())


class PairRequest(BaseModel):
    code: str = Field(min_length=1, max_length=12)
    device_name: str = Field(default="Celular", alias="deviceName", max_length=60)


class PairResponse(BaseModel):
    token: str


class BridgeInfo(BaseModel):
    app: str = "slowcore-ponte"
    version: int = 1
    ai_available: bool = Field(alias="aiAvailable")

    model_config = {"populate_by_name": True}


TranscribeRunner = Callable[..., LyricsTranscriptionResponse]


def create_bridge_app(
    *,
    devices: DeviceStore,
    pairing: PairingCode,
    uploads_dir: Path,
    ffmpeg_path: str | None,
    transcribe_runner: TranscribeRunner = run_transcription_upload,
    ai_available: Callable[[], bool] = is_transcriber_available,
) -> FastAPI:
    app = FastAPI(title="SlowCore — ponte do celular", docs_url=None, redoc_url=None)

    def require_device(authorization: Annotated[str | None, Header()] = None) -> None:
        token = (authorization or "").removeprefix("Bearer ").strip()
        if not devices.is_valid(token):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Celular não pareado com este PC.",
            )

    @app.get("/ponte/info", response_model=BridgeInfo, response_model_by_alias=True)
    def info() -> BridgeInfo:
        return BridgeInfo(ai_available=ai_available())

    @app.post("/ponte/pair", response_model=PairResponse)
    def pair(payload: PairRequest) -> PairResponse:
        if not pairing.check(payload.code):
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Código errado ou vencido. Confira o código mostrado no PC.",
            )
        return PairResponse(token=devices.add(payload.device_name))

    @app.post(
        "/ponte/lyrics/transcribe",
        response_model=LyricsTranscriptionResponse,
        dependencies=[Depends(require_device)],
    )
    def transcribe(
        file: Annotated[UploadFile, File(...)],
        plain_lyrics: Annotated[str | None, Form(alias="plainLyrics")] = None,
        language: Annotated[str | None, Form()] = None,
    ) -> LyricsTranscriptionResponse:
        return transcribe_runner(
            file,
            plain_lyrics=plain_lyrics,
            language=language,
            uploads_dir=uploads_dir,
            ffmpeg_path=ffmpeg_path,
        )

    return app


def discovery_answer(message: bytes, http_port: int) -> bytes | None:
    """Resposta ao "SLOWCORE_PONTE?" do celular (só a porta; o IP vem do próprio pacote)."""
    if message.strip() != DISCOVERY_QUESTION:
        return None
    return DISCOVERY_ANSWER_PREFIX + str(http_port).encode("ascii")


def start_discovery_responder(
    http_port: int, udp_port: int = DISCOVERY_UDP_PORT
) -> threading.Thread:
    def serve() -> None:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            sock.bind(("0.0.0.0", udp_port))
            while True:
                try:
                    message, sender = sock.recvfrom(64)
                except OSError:
                    continue
                answer = discovery_answer(message, http_port)
                if answer:
                    sock.sendto(answer, sender)

    thread = threading.Thread(target=serve, name="ponte-descoberta", daemon=True)
    thread.start()
    return thread


def local_lan_address() -> str:
    """IP do PC na rede de casa (nenhum pacote é enviado: só consulta a rota)."""
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
        try:
            probe.connect(("192.168.0.1", 9))
            return str(probe.getsockname()[0])
        except OSError:
            return "127.0.0.1"


def main(argv: list[str] | None = None) -> None:
    import uvicorn

    parser = argparse.ArgumentParser(description="Ponte do celular para gerar letra com IA no PC.")
    parser.add_argument("--port", type=int, default=BRIDGE_HTTP_PORT)
    args = parser.parse_args(argv)

    settings = get_settings()
    address = local_lan_address()

    def show_code(code: str) -> None:
        print(
            f"\n  Ponte do celular ligada em {address}:{args.port}\n"
            f"  No app: Letra > Gerar com IA no PC > digite o código  {code[:3]} {code[3:]}\n"
            f"  (vale por 10 minutos; feche esta janela para desligar a ponte)\n",
            flush=True,
        )

    pairing = PairingCode(on_new_code=show_code)
    pairing.renew()
    app = create_bridge_app(
        devices=DeviceStore(DEFAULT_STORE_PATH),
        pairing=pairing,
        uploads_dir=settings.uploads_dir,
        ffmpeg_path=settings.ffmpeg_path,
    )
    start_discovery_responder(args.port)
    uvicorn.run(app, host="0.0.0.0", port=args.port, log_level="warning")


if __name__ == "__main__":
    main()
