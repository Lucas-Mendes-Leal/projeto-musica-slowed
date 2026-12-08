# Pesquisa e Guia de Troca de Estilo Offline (RTX 3060 · 12 GB VRAM)

Este guia reúne a pesquisa de motores locais gratuitos para reimaginar músicas do PC em **Jazz**, **Lo-Fi**, **Synthwave**, **Phonk**, **Bossa Nova** e outros estilos — 100% offline na **NVIDIA RTX 3060 (12 GB VRAM)**, sem servidores pagos ou quebra de DRM.

---

## 1. Por que separar antes (*Demucs*) muda tudo

Em filtros simples no navegador (*Web Audio API*), o eco e a equalização agem na música inteira misturada. Quando aumentamos muito o *reverb*, a bateria e o baixo ficam embaralhados junto com a voz.

No **Modo Produtor (GPU)** do **SlowCore Studio**, o modelo open-source **Demucs (`htdemucs` / `htdemucs_ft` / `htdemucs_6s`)** divide a música localmente em faixas isoladas (*stems*):
- `vocals` (**Voz**),
- `drums` (**Bateria**),
- `bass` (**Baixo**),
- `other` (**Harmonia & Outros**) — além de `guitar` e `piano` no modelo `htdemucs_6s`, e `no_vocals` (**Instrumental / Karaokê**).

Com os canais separados, conseguimos aplicar **eco amplo apenas na voz e na harmonia**, manter a **bateria seca e firme** (*punch*) e reforçar o **subgrave só no canal do baixo**, sem estourar o áudio (`-14 LUFS`, pico `<= -1 dBTP`).

---

## 2. Comparação dos 3 Motores de Troca de Estilo Offline

| Motor no Estúdio | Como funciona | Duração | VRAM usada (RTX 3060) | Melhor caso de uso |
|---|---|---|---|---|
| **1. Remix por Stems (`stem-remix`)** | Separa via Demucs e trata cada instrumento com velocidade, saturação analógica, estéreo e reverb próprio | **Música inteira** | ~1.5 a 2.5 GB (só no Demucs) | *Slowed Produtor*, *Phonk*, *Vaporwave*, *Dub Reggae* e remixes fiéis à faixa |
| **2. IA Generativa Local (`musicgen-melody`)** | Libera o Demucs da VRAM, extrai o contorno melódico da harmonia em 32 kHz e gera novos instrumentos (`facebook/musicgen-melody`, FP16) mantendo sua voz original | **Trechos de 10 a 30 s** | ~3.5 a 6.5 GB (em `float16`) | Inventar piano jazz, violão acústico, cordas ou arpejos 80s sobre a melodia |
| **3. Servidor Opcional (`acestep-local`)** | Conecta a uma instância local do **ACE-Step 1.5** (`http://127.0.0.1:8001`) quando ativada pelo usuário | **Música longa / cover completo** | ~4 a 10 GB (externo) | Covers musicais completos guiados por texto (*audio-to-audio*) |

---

## 3. Catálogo dos 10 Estilos Oficiais do Modo Produtor

| ID | Nome | Categoria | Instrumentos e Efeito Aplicado | Motor Sugerido |
|---|---|---|---|---|
| `slowed-producer` | **Slowed + Reverb Produtor** | Produtor | `0.85x`, voz em *Cathedral* + harmonia em *Hall*, bateria seca e subgrave `+3.5 dB` | `stem-remix` |
| `jazz-lounge` | **Jazz Lounge / Clube Noturno** | Acústico | Contrabaixo acústico quente, bateria com escovas, Rhodes / piano jazz | `musicgen-melody` |
| `lofi-chillhop` | **Lo-Fi Chillhop / Café Noturno** | Atmosférico | Calor analógico de vinil/fita, agudos suaves, acordes lo-fi de café noturno | `musicgen-melody` |
| `bossa-acustica` | **Bossa Nova / Acústico Intimista** | Acústico | Violão de nylon, shaker sutil, baixo macio e destaque natural da voz | `musicgen-melody` |
| `synthwave-80s` | **Synthwave / Retrowave 80s** | Eletrônico | Pads analógicos Juno, arpejos retrô, estéreo aberto e caixa anos 80 | `musicgen-melody` |
| `phonk-drift` | **Phonk / Drift Phonk** | Urbano | `0.90x`, subgrave 808 saturado (`+6 dB`), batida agressiva e voz sombria | `stem-remix` |
| `vaporwave-dream` | **Vaporwave / Dreamscape** | Atmosférico | `0.78x` VHS nostálgico, bateria recuada, voz e harmonia em eco *Dream* | `stem-remix` |
| `deep-house-club` | **Deep House / Club Remix** | Eletrônico | `1.06x` tom preservado, bumbo 4x4 firme e baixo house pulsante | `musicgen-melody` |
| `orquestral-cinematico` | **Orquestral / Cinemático** | Acústico | Cordas sinfônicas amplas, piano de cauda e ambiência de catedral | `musicgen-melody` |
| `dub-reggae` | **Reggae / Dub Espacial** | Urbano | Contrabaixo dub muito profundo (`+5 dB`) e eco espacial aberto na voz | `stem-remix` |

---

## 4. Instalação Opcional da GPU no Backend Python

No Windows com Python 3.12 e GPU NVIDIA RTX 3060, instale o PyTorch CUDA antes dos pacotes de áudio para evitar versões CPU ou conflitos de codec do `torchaudio >= 2.9`:

```powershell
apps\studio\backend\.venv\Scripts\pip.exe install torch==2.8.0 torchaudio==2.8.0 --index-url https://download.pytorch.org/whl/cu128
apps\studio\backend\.venv\Scripts\pip.exe install -e "apps/studio/backend[dev,gpu]"
```

> **Dica:** O **SlowCore Studio** lê e grava todos os áudios com **FFmpeg + `soundfile`** em PCM 24-bit e passa tensores em memória para o Demucs, eliminando os erros comuns do Windows ao tentar salvar `.wav` pelo `torchcodec`.

---

## 5. Atalho de 1 Clique na Área de Trabalho

Para criar (ou recriar) o executável local `SlowCoreStudio.exe` e o atalho **SlowCore Studio** na Área de Trabalho do Windows:

```powershell
powershell -ExecutionPolicy Bypass -File apps\studio\launcher\build_and_install_shortcut.ps1
```

- Ao clicar duas vezes no atalho da Área de Trabalho, ele inicia o servidor local do Estúdio e abre o navegador; se o Estúdio já estiver aberto na porta `8765`, ele reutiliza a instância ativa e apenas abre uma nova aba.
