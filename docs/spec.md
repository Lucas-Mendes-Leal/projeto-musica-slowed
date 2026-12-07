# Especificação do Projeto — SlowCore Studio (`projeto-musica-slowed`)

**Status:** Aprovada para execução da Fase 1  
**Data:** 2026-12-07

---

## 1. Objetivo e Visão Geral

Construir um ecossistema gratuito, 100% local e open-source chamado **SlowCore Studio** para transformar músicas em versões **Slowed + Reverb**, **Nightcore**, **Sped Up** e variações atmosféricas de forma **automática** (adaptada ao ritmo da música) ou **manual**.

O projeto nasce para uso pessoal no dia a dia e para publicação limpa no GitHub, evoluindo em três fases:
1. **V1 — Extensão Chrome / Edge (Manifest V3) + Aba Arquivo Local:** altera o áudio ao vivo no YouTube e YouTube Music e já permite abrir músicas do PC (`.mp3`, `.wav`, `.flac`) para preview com Auto-BPM e exportação em `.wav`.
2. **V2 — Estúdio Web Local (`Python + React`) + Exportador de Vídeo MP4:** processamento em alta qualidade com `FFmpeg`, `Rubberband`, `librosa` e `pedalboard`, conversão em lote e criação de vídeos 1080p prontos para publicar no YouTube.
3. **V3 — IA Local na RTX 3060 + Expansão de Players:** separação automática de voz e instrumentos (*Demucs*) para aplicar eco inteligente sem bagunçar a batida, além de suporte a outros players web (SoundCloud, Bandcamp e players HTML5).

---

## 2. Mini-Glossário Acessível

Para manter a interface e a documentação fáceis de entender sem exigir formação em engenharia de áudio:

- **Velocidade vs. Tom (*Pitch*):** quando você muda a velocidade de uma fita cassete ou disco de vinil, o som acelera e fica mais agudo (*Nightcore*) ou desacelera e fica mais grave (*Slowed*). Chamamos isso de **tom acoplado**. Também existe o modo **tom independente**, onde mudamos só a velocidade (ou só os semitons) usando processamento digital.
- **BPM (Batidas por Minuto):** mede o quão rápida uma música é (ex.: `75 BPM` é lenta; `140 BPM` é agitada). Saber o BPM permite que o modo **Automático** escolha uma velocidade equilibrada para cada faixa.
- **Reverb (Eco de Ambiente) e *Impulse Response* (IR):** o *reverb* simula a música tocando dentro de um espaço físico (um quarto pequeno, uma sala média, uma catedral grande ou um espaço etéreo). Uma *Impulse Response* é o "molde acústico" desse ambiente. Na V1 geramos esses moldes por código matemático (zero arquivos protegidos).
- **DSP (Processamento Digital de Sinais):** é o nome dado às contas matemáticas que o computador faz no som para aplicar eco, equalizador, mudança de velocidade e controle de volume.
- **Filtro Anti-Chiado (*Low-Pass*):** quando aceleramos muito uma música no *Nightcore*, os agudos (pratos da bateria, letras "s" da voz) podem ficar estridentes. Um filtro *low-pass* suaviza apenas as frequências muito altas para manter o som confortável no fone.
- **Limiter e *Loudness* (`-14 LUFS` / `-1 dBTP`):** quando reforçamos os graves (*Bass Boost*) e somamos eco, o volume total pode ultrapassar o limite digital e "estourar" (distorcer). O *limiter* segura esses picos automaticamente (`-1 dBTP`), e na V2 ajustamos o volume percebido para o padrão do YouTube (`-14 LUFS`).
- **Stems e Demucs (V3):** *stems* são as camadas separadas de uma música pronta (voz, bateria, baixo e outros instrumentos). O **Demucs** é uma IA gratuita que roda localmente na placa de vídeo (RTX 3060) para separar essas camadas.

---

## 3. Presets Oficiais e Valores-Base

Todos os presets vivem em uma fonte única (`packages/audio-presets`) compartilhada entre a Extensão (V1) e o Estúdio Local (V2).

| Preset | Velocidade Padrão | Tom Acoplado (*Tape*) | Ambiente de Reverb | Nível de Reverb (*Wet*) | EQ / Filtro Principal | Faixa-Alvo no Modo Auto |
|---|---|---|---|---|---|---|
| **Normal** *(Bypass)* | `1.00x` | — | Desligado | `0%` | Neutro | Mantém original |
| **Slowed + Reverb** | `0.85x` | Sim *(mais grave)* | `hall` *(Salão)* | `32%` | Grave `+2.5 dB`, leve corte em agudos (`14 kHz`) | `68 – 96 BPM` |
| **Ultra Slowed** | `0.74x` | Sim *(bem grave)* | `cathedral` *(Catedral)* | `48%` | Grave `+4.0 dB`, médio `-1.5 dB`, filtro `11 kHz` | `55 – 80 BPM` |
| **Nightcore** | `1.25x` | Sim *(mais agudo)* | `room` *(Quarto sutil)* | `10%` | Leve brilho médio-agudo, filtro anti-chiado `16 kHz` | `145 – 175 BPM` |
| **Sped Up** | `1.18x` | Sim *(TikTok/Shorts)* | Desligado / `room` leve | `6%` | Neutro + filtro `17 kHz` | `130 – 160 BPM` |
| **Daycore** | `0.88x` | Sim *(suave, sem excesso)* | `room` *(Quarto quente)* | `20%` | Grave `+1.5 dB`, filtro `13 kHz` | `75 – 105 BPM` |
| **Lo-Fi / Quarto ao Lado** | `0.94x` | Sim *(levemente mais grave)* | `room` *(Abafado)* | `26%` | Corte forte de agudos (`3.2 kHz`–`5 kHz`), grave macio `+2 dB` | `72 – 98 BPM` |
| **8D Audio** | `1.00x` *(ou combinado)* | Opcional | `dream` *(Etéreo)* | `35%` | Panorâmica circular esquerda ↔ direita suave (`0.14 Hz`) | Mantém BPM ou acompanha preset |

> **Nota sobre uso combinado:** o usuário pode escolher qualquer preset acima com 1 clique e depois ajustar manualmente os sliders (velocidade, semitons independentes, tamanho/intensidade do reverb, grave, médio, agudo e rotação 8D), além de salvar seus próprios presets personalizados.

---

## 4. Como Funciona o Modo Automático (*Auto-BPM*)

Muitos geradores aplicam `0.85x` ou `1.25x` fixos em qualquer música. O problema é que acelerar `1.25x` uma música que já tem `150 BPM` transforma a voz em "esquilo" (`187 BPM`), enquanto desacelerar `0.80x` uma balada de `62 BPM` deixa o ritmo arrastado demais (`49 BPM`).

O **Modo Automático** resolve isso em três passos:
1. **Leitura da música:**
   - Na **V1 (Aba Arquivo Local)**, um detector leve no navegador estima o BPM e o nível de pico da faixa. *(No YouTube ao vivo, onde o fluxo contínuo impede analisar a faixa inteira antes de tocar, o usuário escolhe o preset com base calibrada ou informa/ajusta a intensidade rapidamente).*
   - Na **V2 (Estúdio Python)**, o `librosa` detecta o BPM real, a distribuição de energia nos graves/agudos e o volume integrado (*LUFS*).
2. **Cálculo dentro de limites seguros:**
   - **Para *Nightcore* e *Sped Up*:** se a música original for lenta (ex.: `85 BPM`), o sistema aplica um ganho mais generoso (até `1.32x`) para alcançar a energia ideal (`~150 BPM` ou dobra rítmica). Se a música já for rápida (ex.: `145 BPM`), o sistema limita o fator (ex.: `1.12x`–`1.16x`, teto seguro máximo de `1.35x` no Auto) para evitar distorção e voz estridente.
   - **Para *Slowed + Reverb* e *Ultra Slowed*:** músicas rápidas (`130+ BPM`) recebem redução maior (`0.78x`–`0.82x`), enquanto músicas já lentas (`70 BPM`) recebem redução contida (piso seguro `0.86x`–`0.90x` no *Slowed* normal) e reverb controlado para não perder definição da batida.
3. **Proteção auditiva e polimento:**
   - Ativa filtro *low-pass* progressivo acima de `15–16 kHz` quando a velocidade sobe (evita chiado).
   - Mantém *limiter* ativo na saída (`-1 dBTP`) para evitar qualquer clipping em fones ou caixas.

---

## 5. Funcionalidades por Fase

### V1 — Extensão Chrome / Edge (MV3) + Aba Arquivo Local
- **Player ao vivo (YouTube e YouTube Music):**
  - Presets 1-clique (`Normal`, `Slowed + Reverb`, `Ultra Slowed`, `Nightcore`, `Sped Up`, `Daycore`, `Lo-Fi`, `8D Audio`).
  - Modo Manual completo (velocidade `0.50x` a `1.50x`, tom acoplado ou independente por semitons, escolha de sala de reverb, intensidade *wet*, grave, EQ 3 bandas, filtro anti-chiado).
  - Botão **Lembrar nesta música** (salva configuração por vídeo/faixa no `chrome.storage.local`) e lista de presets customizados.
  - Atalhos de teclado (ligar/desligar efeito e alternar último preset).
- **Aba Arquivo Local (dentro da extensão):**
  - Carregamento por arrastar e soltar (`.mp3`, `.wav`, `.flac`) sem enviar nada para a internet.
  - Estimativa de BPM no navegador + sugestão **Modo Automático** vs. **Modo Manual**.
  - Preview instantâneo com botão **A/B (Original vs. Transformado)**.
  - Exportação direta para `.wav` (16-bit estéreo, com normalização anti-estouro).
- **Pacote compartilhado (`packages/audio-presets`):**
  - Exportação/importação de presets em JSON para já nascer compatível com o Estúdio da V2.

### V2 — Estúdio Web Local (`Python + React`) + Exportador de Vídeo YouTube
- **Backend FastAPI + SQLite:**
  - Biblioteca local de projetos, histórico de transformações e sincronização de presets JSON.
  - Motor DSP profissional usando `librosa` (BPM e perfil espectral), `FFmpeg` + `Rubberband` (esticamento de tempo e mudança de tom sem artefatos metálicos) e `pedalboard` (reverb de alta definição, EQ e normalização `-14 LUFS`).
- **Processamento em Lote e Metadados:**
  - Selecionar múltiplas músicas locais, aplicar Modo Automático ou preset escolhido e exportar em **WAV, FLAC ou MP3 (320 kbps)** preservando título, artista, álbum e capa.
- **Gerador de Vídeo MP4 (1080p) para YouTube:**
  - Entrada: áudio já transformado + imagem de capa ou GIF/vídeo em loop.
  - Opções visuais: fundo com desfoque da própria capa, título estilizado automático (`Artista - Música (Slowed + Reverb)`), barra/onda de áudio reagindo ao som e template pronto de créditos para a descrição do YouTube.
  - Renderização local via `FFmpeg` (`H.264` + `AAC 320 kbps`).

### V3 — IA Local na RTX 3060 + Expansão de Players
- **Modo Produtor (*Stem-Aware* com Demucs na RTX 3060 12 GB):**
  - Separa voz, bateria, baixo e harmonia localmente.
  - Permite aplicar reverb mais profundo na voz e nos instrumentos, preservando a batida limpa e reforçando apenas o subgrave — resultado de estúdio muito acima de filtros globais comuns.
- **Novos players na extensão:**
  - Suporte opcional ativável por domínio para SoundCloud, Bandcamp e players HTML5 padrão.

---

## 6. Limites Técnicos e Legais Transparentes

1. **Por que não há suporte ao Spotify na V1 (e como ele pode entrar no futuro):**
   - O **Spotify Web Player** utiliza proteção anticópia (**Widevine DRM / EME**), que faz o próprio navegador bloquear o acesso da *Web Audio API* aos dados do áudio. O **SlowCore Studio** nunca implementará contorno de DRM.
   - No **Spotify Desktop (Windows)**, mesmo capturando a saída de áudio do sistema (loopback WASAPI), é fisicamente possível aplicar **Reverb, Bass Boost e EQ** em tempo real, mas **não é possível acelerar** uma música para *Nightcore* ao vivo (pois o sistema precisaria adiantar trechos da faixa que o Spotify ainda não reproduziu). Um módulo futuro de efeito ao vivo para áudio do sistema só cobriria filtros/reverb em tempo real ou controle de outros players web abertos.
2. **Zero downloaders piratas:**
   - O repositório público nunca conterá scripts ou dependências para baixar áudio do YouTube, Spotify ou serviços protegidos. A transformação de arquivos parte sempre de arquivos que o próprio usuário possui em seu computador.
3. **Uso responsável no YouTube (Content ID):**
   - Ao publicar remixes no YouTube na V2, o Content ID pode reivindicar direitos autorais para o detentor original da faixa. O gerador de vídeo incluirá um campo opcional para créditos do artista/música original na descrição, sem prometer isenção de reivindicação.
