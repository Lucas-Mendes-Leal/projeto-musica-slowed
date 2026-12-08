# Benchmark Real na GPU — NVIDIA GeForce RTX 3060 (12 GB VRAM)

Medições executadas localmente na **NVIDIA GeForce RTX 3060 (12 GB VRAM)** avaliando separação por stems (`Demucs`), mixagem *Stem-Aware*, legado (`MusicGen Melody`) e o novo motor **ACE-Step 1.5 Turbo (`Runware/acestep-v15-turbo-diffusers`)**.

---

## 1. Ambiente de Hardware e Software Medido

| Item | Valor observado |
|---|---|
| **Placa de vídeo (GPU)** | `NVIDIA GeForce RTX 3060` |
| **VRAM Total / Livre nos testes** | `12287 MB` total (`11255 MB` livres antes das execuções) |
| **Driver / Runtime CUDA** | PyTorch `2.8.0+cu128` (CUDA `12.8`) · `diffusers 0.39.0` · `transformers 4.57.6` |
| **Motor de separação** | `Demucs 4.1.0` (`htdemucs`, saída WAV PCM 24-bit) |
| **Motor de troca de estilo (atual)** | **ACE-Step 1.5 Turbo** (`Runware/acestep-v15-turbo-diffusers`, `bfloat16`, `48 kHz` estéreo, `enable_model_cpu_offload` + `vae.enable_tiling`) |
| **Masterização final** | `pedalboard` (`BrickwallLimiter`, `-1.5 dBTP` no MP3) + `pyloudnorm` (`-14.0 LUFS`) |

---

## 2. Resultados Medidos — Separação e Mesa *Stem-Aware*

| Etapa do Pipeline | Dispositivo | Tempo medido | Fator vs. Tempo Real | Pico real de VRAM | Saída / Qualidade |
|---|---|---:|---:|---:|---|
| **Separação `Demucs` (`htdemucs` · 30s)** | `cuda` (RTX 3060) | **`4.39 s`** | **`6.83x`** | **`549.0 MB`** | 5 stems WAV (`vocals`, `drums`, `bass`, `other`, `no_vocals`) |
| **Mixagem *Stem-Aware* (`slowed-producer`)** | CPU DSP (`pedalboard` + `FFmpeg`) | **`1.67 s`** | **`17.96x`** | `0 MB` | `37.794 s` · **`-14.0 LUFS`** · pico `0.588` (`clipped: false`) |

---

## 3. Comparativo Troca de Estilo por IA: ACE-Step 1.5 vs. Legado MusicGen (Músicas Reais · RTX 3060)

Nos testes acústicos anteriores, o `facebook/musicgen-melody` (`32 kHz`, `float16` / `bfloat16` / `float32`) degenerava a faixa de agudos para ruído branco após os primeiros segundos (`highNoisePct` até **`20.92%`** e `sibilancePct` até **`30.65%`**), levando **`51.8 s`** para gerar apenas `10 s`.

Com o **ACE-Step 1.5 Turbo (`bfloat16`, 8 passos, trechos de `20 s`)** operando em `48 kHz`:

| Cenário testado (trecho 20 s · RTX 3060) | Voz original? | Tempo GPU total (carga + difusão) | Pico VRAM | LUFS / True Peak | Ruído Agudo (`highNoisePct`) | Sibilância (`5-8.5 kHz`) | Lama (`150-350 Hz`) | BPM preservado |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| *MusicGen FP16 (baseline 15 s)* — Phonk sem voz | Não | `~51.8 s` | `3466–7210 MB` | `-14.0 LUFS` / `-5.2 dBTP` | **`14.05%`** *(20.9% no final)* | **`20.16%`** *(30.6% no final)* | `3.89%` | `129.2` *(instável)* |
| **ACE-Step 1.5 — Phonk Drift** *(faixa ~120 BPM)* | Não (`58%`) | `38.79 s` *(difusão 10 s)* | **`4687.0 MB`** | `-14.8 LUFS` / `-1.5 dBTP` | **`0.01%`** | **`0.14%`** | `3.21%` | **`120.2`** |
| **ACE-Step 1.5 — Jazz Lounge** *(faixa ~120 BPM)* | Sim (`50%`) | `30.29 s` *(difusão 10 s)* | **`4687.2 MB`** | `-14.0 LUFS` / `-1.4 dBTP` | **`0.28%`** | **`0.52%`** | `5.07%` | **`120.2`** |
| **ACE-Step 1.5 — Lo-Fi Chillhop** *(faixa ~118 BPM)* | Sim (`55%`) | `20.88 s` *(difusão 7.5 s)* | **`4687.3 MB`** | `-14.0 LUFS` / `-1.5 dBTP` | **`0.40%`** *(vs. 30.7% lama MusicGen)* | **`1.04%`** | `4.28%` | **`117.5`** |
| **ACE-Step 1.5 — Vaporwave Dream** *(faixa ~117 BPM)* | Sim (`52%`) | `17.13 s` *(difusão 7.5 s)* | **`4687.4 MB`** | `-14.0 LUFS` / `-1.5 dBTP` | **`1.20%`** | **`1.02%`** | `12.53%` *(vs. 49.5% lama MusicGen)* | **`117.5`** |

---

## 4. Conclusões Técnicas e Otimização de Memória (12 GB VRAM)

1. **Fim do ruído branco / chiado progressivo:** em todos os 4 testes reais do **ACE-Step 1.5**, a banda de ruído agudo (`8.5–18 kHz`) permaneceu entre **`0.01%` e `1.20%`** do início ao fim, enquanto o BPM original ficou travado (`120.2` / `117.5 BPM`).
2. **Mais rápido que tempo real na difusão:** cada trecho de `20 s` em `8 passos` (modo Turbo) levou **`7,5 s` a `10 s`** de inferência na RTX 3060, gerando áudio nativo em `48 kHz` estéreo com pico de **`4687 MB` VRAM** (~**38%** dos 12 GB disponíveis) graças a `enable_model_cpu_offload()` e `vae.enable_tiling()`.
3. **Sem conflito no Windows (`torchcodec` / tokenizer):** toda leitura/escrita WAV continua usando **FFmpeg + `soundfile`** em 24 bits, e o carregador registra explicitamente `Qwen2TokenizerFast` (`tokenizer.json`) antes de chamar o pipeline `diffusers`.
