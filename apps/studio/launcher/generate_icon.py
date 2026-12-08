"""Gera o arquivo de ícone Windows (.ico) do SlowCore Studio a partir dos PNGs do projeto."""

from __future__ import annotations

import struct
from pathlib import Path

ICON_SIZES = (16, 32, 48, 128)


def build_ico_bytes(png_paths: list[Path]) -> bytes:
    """Empacota uma lista de imagens PNG no formato PNG-in-ICO válido para Windows."""
    images: list[tuple[int, int, bytes]] = []
    for png_path in png_paths:
        raw = png_path.read_bytes()
        if raw[:8] != b"\x89PNG\r\n\x1a\n" or len(raw) < 24:
            raise ValueError(f"Arquivo PNG inválido: {png_path}")
        width, height = struct.unpack(">II", raw[16:24])
        images.append((width, height, raw))

    count = len(images)
    header = struct.pack("<HHH", 0, 1, count)
    offset = 6 + 16 * count
    entries: list[bytes] = []
    payloads: list[bytes] = []

    for width, height, raw in images:
        w_byte = 0 if width >= 256 else width
        h_byte = 0 if height >= 256 else height
        entry = struct.pack(
            "<BBBBHHII",
            w_byte,
            h_byte,
            0,
            0,
            1,
            32,
            len(raw),
            offset,
        )
        entries.append(entry)
        payloads.append(raw)
        offset += len(raw)

    return header + b"".join(entries) + b"".join(payloads)


def main() -> int:
    launcher_dir = Path(__file__).resolve().parent
    repo_root = launcher_dir.parents[2]
    icons_dir = repo_root / "apps" / "extension" / "public" / "icons"
    png_paths = [icons_dir / f"icon-{size}.png" for size in ICON_SIZES]
    for path in png_paths:
        if not path.is_file():
            raise FileNotFoundError(f"Ícone PNG esperado não encontrado: {path}")

    assets_dir = launcher_dir / "assets"
    assets_dir.mkdir(parents=True, exist_ok=True)
    ico_path = assets_dir / "slowcore-studio.ico"
    ico_path.write_bytes(build_ico_bytes(png_paths))
    print(f"[Ícone] Gerado com sucesso: {ico_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
