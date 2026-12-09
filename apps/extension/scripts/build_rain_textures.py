"""Gera os loops de chuva da Etapa 6.4 a partir de gravações CC0 (OpenGameArt).

Uso (com ffmpeg + libopus no PATH e numpy/scipy instalados):
    python build_rain_textures.py <pasta-com-as-gravacoes> <pasta-de-saida>

A pasta de entrada precisa ter:
- ``ylmir/3.ogg``: "Rain (loopable)" de Ylmir (CC0), https://opengameart.org/content/rain-loopable
- ``dark-rainy-night.ogg``: "rain and thunders" de kindland (CC0),
  https://opengameart.org/content/rain-and-thunders

O tratamento é o mesmo aprovado de ouvido pelo usuário: corte de graves abaixo de 250 Hz,
corte do topo acima de 10 kHz (e, na chuva calma, -4 dB em 5 kHz para tirar o "chiado"),
emenda de 2 s com potência constante para o loop não estalar e volume padronizado em
-20 LUFS (chuva calma) e -24 LUFS (tempestade, que tem trovões com pico alto)
(K-weighting sem gate). A extensão ajusta o volume ao da música em tempo real.
"""

import subprocess
import sys
from pathlib import Path

import numpy as np
from scipy.signal import butter, lfilter, sosfilt

SR = 48_000
CALM_LUFS = -20.0
STORM_LUFS = -24.0
CROSSFADE_S = 2.0


def load(path: Path) -> np.ndarray:
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", str(path), "-ac", "2", "-ar", str(SR), "-f", "f32le", "-"],
        capture_output=True,
        check=True,
    ).stdout
    return np.frombuffer(raw, np.float32).reshape(-1, 2).T.astype(np.float64)


def peaking(fc: float, gain_db: float, q: float) -> np.ndarray:
    a_gain = 10 ** (gain_db / 40)
    w = 2 * np.pi * fc / SR
    alpha = np.sin(w) / (2 * q)
    b = [1 + alpha * a_gain, -2 * np.cos(w), 1 - alpha * a_gain]
    a = [1 + alpha / a_gain, -2 * np.cos(w), 1 - alpha / a_gain]
    return np.array([[b[0] / a[0], b[1] / a[0], b[2] / a[0], 1, a[1] / a[0], a[2] / a[0]]])


def shape(x: np.ndarray, tame_db: float) -> np.ndarray:
    y = sosfilt(butter(2, 250, btype="high", fs=SR, output="sos"), x, axis=-1)
    y = sosfilt(butter(2, 10_000, btype="low", fs=SR, output="sos"), y, axis=-1)
    if tame_db:
        y = sosfilt(peaking(5000, tame_db, 1.0), y, axis=-1)
    return y


def loop_crossfade(x: np.ndarray) -> np.ndarray:
    fade = int(CROSSFADE_S * SR)
    body = x[:, : x.shape[1] - fade].copy()
    t = np.arange(fade) / fade
    body[:, :fade] = x[:, :fade] * np.sin(t * np.pi / 2) + x[:, -fade:] * np.cos(t * np.pi / 2)
    return body


def lufs_ungated(x: np.ndarray) -> float:
    # K-weighting (BS.1770) para 48 kHz
    b1 = [1.53512485958697, -2.69169618940638, 1.19839281085285]
    a1 = [1.0, -1.69065929318241, 0.73248077421585]
    b2 = [1.0, -2.0, 1.0]
    a2 = [1.0, -1.99004745483398, 0.99007225036621]
    y = lfilter(b2, a2, lfilter(b1, a1, x, axis=-1), axis=-1)
    return float(-0.691 + 10 * np.log10(np.mean(y**2, axis=1).sum() + 1e-15))


def export(x: np.ndarray, out: Path, target_lufs: float) -> None:
    x = x * 10 ** ((target_lufs - lufs_ungated(x)) / 20)
    peak = float(np.max(np.abs(x)))
    if peak > 0.95:
        raise SystemExit(f"{out.name}: pico {peak:.2f} acima do limite")
    subprocess.run(
        ["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(SR), "-ac", "2", "-i", "-",
         "-c:a", "libopus", "-b:a", "64k", "-vbr", "on", "-application", "audio", str(out)],
        input=x.T.astype(np.float32).tobytes(),
        check=True,
    )
    print(f"{out.name}: {x.shape[1] / SR:.1f} s, {out.stat().st_size // 1024} KB, pico {peak:.2f}")


def main() -> None:
    src, out = Path(sys.argv[1]), Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    calm = shape(load(src / "ylmir" / "3.ogg"), -4.0)
    export(loop_crossfade(calm), out / "rain-calm.ogg", CALM_LUFS)
    storm = load(src / "dark-rainy-night.ogg")[:, 30 * SR : 70 * SR]
    export(loop_crossfade(shape(storm, 0.0)), out / "rain-storm.ogg", STORM_LUFS)


if __name__ == "__main__":
    main()
