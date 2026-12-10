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

## 2. Comparação dos Motores Offline no Modo Produtor

| Bloco / Motor no Estúdio | Como funciona | Duração | VRAM usada (RTX 3060) | Melhor caso de uso |
|---|---|---|---|---|
| **1. Mesa *Stem-Aware* (`stem-remix`)** | Separa via Demucs (`htdemucs` / `htdemucs_ft` / `htdemucs_6s`) e trata cada instrumento com velocidade, saturação analógica, estéreo e *reverb* paralelo limpo (corte em `190 Hz`) + atalhos rápidos | **Música inteira** | ~0,55 GB (Demucs) + CPU DSP | *Slowed + Reverb Produtor*, *Phonk 808*, *Vaporwave VHS*, *Lo-Fi Fita*, *Dub Espacial*, *Voz em Destaque* e *Karaokê* |
| **2. IA Generativa Local (`acestep-1.5`)** | Libera o Demucs da VRAM, envia a base guia em `48 kHz` para o **ACE-Step 1.5 Turbo** (`diffusers==0.39.0`, `bfloat16`, licença MIT) em modo *cover audio-to-audio* e devolve os novos instrumentos + sua voz original separada | **15 a 120 s por trecho, ou a música inteira (até 600 s)** | **~4,69 GB** (trecho); **até ~8,5 GB** numa música de 6 min 45 s (`enable_model_cpu_offload` + `vae.enable_tiling`) | Transformação real de gênero: *Jazz Lounge*, *Lo-Fi Chillhop*, *Bossa Nova*, *Synthwave 80s*, *Phonk*, *Deep House*, *Orquestral* e *Dub* |
| **3. Servidor Opcional (`acestep-local`)** | Cliente assíncrono completo (`/release_task` + `/query_result` + `/v1/audio`) conectado a uma instância externa do ACE-Step 1.5 (`http://127.0.0.1:8001`) | **Configurável** | Gerida pelo servidor externo | Usuários avançados rodando servidor ACE-Step dedicado com modelos XL / LoRAs extras |

*(Nota: o antigo motor experimental `musicgen-melody` foi mantido apenas por retrocompatibilidade interna de API, substituído na interface pelo **ACE-Step 1.5** por não degenerar agudos para ruído branco.)*

---

## 3. Catálogo dos 10 Estilos Oficiais e Atalhos do Modo Produtor

### A. Mesa *Stem-Aware* (Música inteira, instrumentos originais)
Na seção **2. Mesa Stem-Aware & Presets de Mixagem**, botões de 1 clique configuram os sliders de Voz, Bateria, Baixo e Harmonia com reverb limpo (sem grave embolado):
- **Slowed + Reverb Produtor** (`0.85x`, voz em *Cathedral* + harmonia em *Hall*, bateria seca)
- **Phonk 808** (`0.90x`, subgrave saturado e bumbo firme)
- **Vaporwave VHS** (`0.78x`, bateria recuada, ambiência *Dream*)
- **Lo-Fi Fita** (`0.93x`, calor analógico e corte suave de agudos)
- **Dub Espacial** (`0.92x`, baixo profundo e eco amplo)
- **Voz em Destaque** / **Só Instrumental (Karaokê)**

### B. Troca de Estilo por IA — ACE-Step 1.5 (Novos Instrumentos em `48 kHz`)

| ID | Nome | Categoria | Instrumentos e Estética | Fidelidade (*coverStrength*) | Motor padrão |
|---|---|---|---|---:|---|
| `jazz-lounge` | **Jazz Lounge / Clube Noturno** | Acústico | Contrabaixo acústico quente, bateria com escovas, piano de cauda e Rhodes | `78%` | `acestep-1.5` |
| `lofi-chillhop` | **Lo-Fi Chillhop / Café Noturno** | Atmosférico | Rhodes aconchegante, baixo sub redondo e bateria boom-bap limpa | `80%` | `acestep-1.5` |
| `bossa-acustica` | **Bossa Nova / Acústico Intimista** | Acústico | Violão de nylon, baixo acústico e shaker sutil | `78%` | `acestep-1.5` |
| `synthwave-80s` | **Synthwave / Retrowave 80s** | Eletrônico | Pads analógicos Juno, arpejos retrô e caixa anos 80 | `75%` | `acestep-1.5` |
| `phonk-drift` | **Phonk / Drift Phonk** | Urbano | Subgrave 808 limpo, cowbell metálico e bumbo agressivo | `75%` | `acestep-1.5` |
| `vaporwave-dream` | **Vaporwave / Dreamscape** | Atmosférico | Chorus quente em piano elétrico/synths e eco etéreo | `78%` | `acestep-1.5` |
| `deep-house-club` | **Deep House / Club Remix** | Eletrônico | Bumbo 4x4 firme, baixo pulsante e acordes house | `74%` | `acestep-1.5` |
| `orquestral-cinematico` | **Orquestral / Cinemático** | Acústico | Cordas sinfônicas legato, piano de concerto e violoncelo | `74%` | `acestep-1.5` |
| `dub-reggae` | **Reggae / Dub Espacial** | Urbano | Baixo dub profundo, skank limpo e eco espacial na caixa | `78%` | `acestep-1.5` |
| `slowed-producer` | **Slowed + Reverb Produtor** | Produtor | Stems originais tratados (`0.85x`, voz + harmonia em hall) | `78%` *(se usado em IA)* | `stem-remix` |

> **Fidelidade:** os valores acima são os padrões reais do catálogo (`style_catalog.py`). A tabela antiga dizia 45–58 %, e a pesquisa Lo-Fi (Fase 9) encontrou a diferença.
>
> **Lo-Fi com voz original:** desde a R0c, a receita `lofi-chillhop` usa a **mixagem de produtor** (`app/ai/producer_mix.py`). Ela abafa a mistura, reforça o grave, sobe a bateria e o instrumento do meio, e coloca a voz ~4 dB abaixo da base, no mesmo ambiente. Na escuta às cegas, ela ganhou do motor antigo em todos os critérios ([`pesquisa-estilo-lofi.md`](pesquisa-estilo-lofi.md)). Em todos os estilos ACE-Step, a IA gera 6 s a mais e o excesso é cortado, para a base não "acabar" antes do fim do trecho.
>
> **Aviso "Combina com Lo-Fi?":** com o estilo Lo-Fi escolhido e uma separação pronta, o painel chama `POST /api/producer/lofi-fit` e mostra um aviso verde, amarelo ou vermelho com o motivo (`app/ai/lofi_fit.py`). Ele mede 60 s do meio da música: o brilho da voz entre 2 e 5 kHz (voz estridente ou gritada) e quantos ataques por segundo a música tem (música agitada). É só um aviso, e o botão de gerar continua liberado. Quando o aviso diz "Pode funcionar" ou "Difícil", a caixa **"IA cria a base sem ouvir a voz"** liga sozinha: a IA recebe só os instrumentos como guia, e a voz original entra depois, na mixagem. Nas escutas R0d e R0e, isso melhorou o encaixe em 7 de 9 músicas agitadas ou de voz forte. Nas 7 faixas com voz da R0c, ele acertou todas: "boa" exatamente nas que você marcaria para a playlist. A amostra é pequena (1 ouvinte), então os limites podem mudar com novas escutas.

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
