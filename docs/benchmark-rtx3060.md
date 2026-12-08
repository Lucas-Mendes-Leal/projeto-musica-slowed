# Benchmark Real na GPU — NVIDIA GeForce RTX 3060 (12 GB VRAM)

Medições executadas localmente pelo script reproduzível [`apps/studio/backend/scripts/benchmark_gpu.py`](../apps/studio/backend/scripts/benchmark_gpu.py) usando áudio sintético estéreo de **30 segundos** (`44.1 kHz`, bateria + baixo + harmonia + melodia vocal sintética), sem nenhum arquivo protegido por direitos autorais.

---

## 1. Ambiente de Hardware e Software Medido

| Item | Valor observado |
|---|---|
| **Placa de vídeo (GPU)** | `NVIDIA GeForce RTX 3060` |
| **VRAM Total / Livre no teste** | `12287 MB` total (`11255 MB` livres antes dos testes) |
| **Driver / Runtime CUDA** | Driver NVIDIA `610.88` · PyTorch `2.8.0+cu128` (CUDA `12.8`) |
| **Motor de separação** | `Demucs 4.1.0` (`htdemucs`, saída WAV PCM 24-bit) |
| **Motor generativo local** | `facebook/musicgen-melody` (`transformers 4.57.6`, `torch.float16`) |
| **Masterização final** | `pedalboard` (`BrickwallLimiter -1 dBTP`) + `pyloudnorm` (`-14.0 LUFS`) |

---

## 2. Resultados Medidos

### A. Execução com cache local pronto (uso diário offline)

| Etapa do Pipeline | Dispositivo | Tempo medido | Fator vs. Tempo Real | Pico real de VRAM | Saída / Qualidade |
|---|---|---:|---:|---:|---|
| **Separação `Demucs` (`htdemucs` · 30s)** | `cuda` (RTX 3060) | **`4.39 s`** | **`6.83x`** | **`549.0 MB`** | 5 stems WAV (`vocals`, `drums`, `bass`, `other`, `no_vocals`) |
| **Mixagem *Stem-Aware* (`slowed-producer`)** | CPU DSP (`pedalboard` + `FFmpeg`) | **`1.67 s`** | **`17.96x`** | `0 MB` | `37.794 s` · **`-14.0 LUFS`** · pico `0.588` (`clipped: false`) |
| **Troca de Estilo `MusicGen Melody FP16` (`jazz-lounge`, 10s + voz)** | `cuda` (RTX 3060) | **`51.80 s`** *(inferência)* / **`53.02 s`** *(total com mix)* | — | **`3465.6 MB`** | `9.94 s` · **`-14.0 LUFS`** · pico `0.575` (`clipped: false`) |

### B. Primeira execução com download dos modelos Hugging Face

| Etapa | Tempo total na 1ª execução | Pico de VRAM | Observação |
|---|---:|---:|---|
| **`Demucs (htdemucs)`** | `9.09 s` (`3.30x` tempo real) | `549.0 MB` | Incluiu o download inicial único do checkpoint `htdemucs` |
| **`Mixagem Stem-Aware`** | `1.99 s` | `0 MB` | `37.794 s` · `-14.0 LUFS` · pico `0.585` |
| **`MusicGen Melody FP16` (`10 s`)** | `183.36 s` (`184.56 s` com mix) | `3465.6 MB` | Incluiu download único dos pesos (~2m09s) + carregamento em VRAM |

---

## 3. Conclusões Técnicas e Otimização de Memória (12 GB VRAM)

1. **Separação Demucs super leve:** o `htdemucs` consumiu apenas **`549.0 MB`** de VRAM (menos de **4,5%** dos `12287 MB` da RTX 3060) e rodou a **`6.83x`** a velocidade do tempo real. Uma música de 3 minutos é separada em cerca de **26 segundos**.
2. **Descarregamento sequencial garantido (`unload_demucs_cache`):** ao acionar `MusicGen Melody`, o backend descarrega os pesos do Demucs e chama `torch.cuda.empty_cache()` antes de carregar o `musicgen-melody` em `float16`, limitando o pico máximo em **`3465.6 MB`** (~**28%** da VRAM da RTX 3060) — deixando quase 9 GB de folga para navegadores e sistema.
3. **Sem falha do Windows com `torchcodec`:** toda leitura e escrita WAV usa **FFmpeg + `soundfile`**, evitando as quebras de `torchaudio.save` comuns no Windows com `torchaudio >= 2.9`.
