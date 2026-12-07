# Especificação do Projeto — SlowCore Studio (`projeto-musica-slowed`)

**Status:** Fase 1 (`v0.1.0-mvp`) concluída; roadmap atualizado para 4 fases (próxima: Fase 2 — Mobile Android)  
**Data:** 2026-12-07

---

## 1. Objetivo e Visão Geral

Construir um ecossistema gratuito, 100% local e open-source chamado **SlowCore Studio** para transformar músicas em versões **Slowed + Reverb**, **Nightcore**, **Sped Up** e variações atmosféricas de forma **automática** (adaptada ao ritmo da música) ou **manual**.

O projeto nasce para uso pessoal no dia a dia e para publicação limpa no GitHub, evoluindo em quatro fases:
1. **V1 — Extensão Desktop Chrome / Edge (Manifest V3) + Aba Arquivo Local:** altera o áudio ao vivo no YouTube e YouTube Music e já permite abrir músicas do PC (`.mp3`, `.wav`, `.flac`) para preview com Auto-BPM e exportação em `.wav`.
2. **V2 — SlowCore Studio Mobile (Android):** leva a experiência para o celular no **YouTube Mobile (`m.youtube.com`)** e **YouTube Music** via extensão mobile (**Edge Canary / Quetta** e **Firefox Android**) com **botão flutuante + gaveta lateral** sensível ao toque + **PWA offline** para músicas locais do aparelho *(e APK opcional)*.
3. **V3 — Estúdio Web Local (`Python + React`) + Exportador de Vídeo MP4:** processamento em alta qualidade com `FFmpeg`, `Rubberband`, `librosa` e `pedalboard`, conversão em lote e criação de vídeos 1080p prontos para publicar no YouTube.
4. **V4 — IA Local na RTX 3060 + Expansão de Players:** separação automática de voz e instrumentos (*Demucs*) para aplicar eco inteligente sem bagunçar a batida e troca de estilo offline (Jazz/Remix), além de suporte a outros players web (SoundCloud, Bandcamp e players HTML5).

---

## 2. Mini-Glossário Acessível

Para manter a interface e a documentação fáceis de entender sem exigir formação em engenharia de áudio:

- **Velocidade vs. Tom (*Pitch*):** quando você muda a velocidade de uma fita cassete ou disco de vinil, o som acelera e fica mais agudo (*Nightcore*) ou desacelera e fica mais grave (*Slowed*). Chamamos isso de **tom acoplado**. Também existe o modo **tom independente**, onde mudamos só a velocidade (ou só os semitons) usando processamento digital.
- **BPM (Batidas por Minuto):** mede o quão rápida uma música é (ex.: `75 BPM` é lenta; `140 BPM` é agitada). Saber o BPM permite que o modo **Automático** escolha uma velocidade equilibrada para cada faixa.
- **Reverb (Eco de Ambiente) e *Impulse Response* (IR):** o *reverb* simula a música tocando dentro de um espaço físico (um quarto pequeno, uma sala média, uma catedral grande ou um espaço etéreo). Uma *Impulse Response* é o "molde acústico" desse ambiente. Na V1 geramos esses moldes por código matemático (zero arquivos protegidos).
- **DSP (Processamento Digital de Sinais):** é o nome dado às contas matemáticas que o computador faz no som para aplicar eco, equalizador, mudança de velocidade e controle de volume.
- **Filtro Anti-Chiado (*Low-Pass*):** quando aceleramos muito uma música no *Nightcore*, os agudos (pratos da bateria, letras "s" da voz) podem ficar estridentes. Um filtro *low-pass* suaviza apenas as frequências muito altas para manter o som confortável no fone.
- **Limiter e *Loudness* (`-14 LUFS` / `-1 dBTP`):** quando reforçamos os graves (*Bass Boost*) e somamos eco, o volume total pode ultrapassar o limite digital e "estourar" (distorcer). O *limiter* segura esses picos automaticamente (`-1 dBTP`), e na V3 ajustamos o volume percebido para o padrão do YouTube (`-14 LUFS`).
- **Stems e Demucs (V4):** *stems* são as camadas separadas de uma música pronta (voz, bateria, baixo e outros instrumentos). O **Demucs** é uma IA gratuita que roda localmente na placa de vídeo (RTX 3060) para separar essas camadas.

---

## 3. Presets Oficiais e Valores-Base

Todos os presets vivem em uma fonte única (`packages/audio-presets`) compartilhada entre a Extensão Desktop (V1), o pacote Mobile/PWA (V2) e o Estúdio Local (V3).

| Preset | Velocidade Padrão | Tom Acoplado (*Tape*) | Ambiente / Eco (*Wet*) | EQ, Filtros e Textura | Faixa-Alvo no Modo Auto |
|---|---|---|---|---|---|
| **Normal** *(Bypass)* | `1.00x` | — | Desligado (`0%`) | Neutro (`20 Hz – 20 kHz`) | Mantém original |
| **Slowed + Reverb** | `0.85x` | Sim *(mais grave)* | `hall` *(Salão · `36%`)* | Grave `+2.5 dB`, corte em `14 kHz` | `68 – 96 BPM` |
| **Super Slowed** | `0.76x` | Sim *(bem grave)* | `hall` *(Salão · `42%`)* | Grave `+3.5 dB`, corte em `12 kHz` | `60 – 88 BPM` |
| **Ultra Slowed** | `0.68x` | Sim *(profundo)* | `cathedral` *(Catedral · `52%`)* | Grave `+4.5 dB`, médio `-1.5 dB`, corte `10 kHz` | `50 – 76 BPM` |
| **Daycore** *(Anti-Nightcore)* | `0.81x` | Sim *(voz grave e limpa)* | Desligado (`0%`) | Grave `+1.5 dB`, agudo `-0.5 dB`, filtro `15 kHz` | `66 – 96 BPM` |
| **Nightcore** | `1.28x` | Sim *(voz aguda/anime)* | `room` *(Quarto sutil · `5%`)* | Brilho `+1.5 dB`, filtro anti-chiado `16 kHz` | `145 – 178 BPM` |
| **Sped Up** | `1.15x` | Sim *(TikTok/Shorts)* | Desligado (`0%`) | Leve presença, filtro `17.5 kHz` | `128 – 158 BPM` |
| **Lo-Fi Vinil** | `0.95x` | Sim *(quente)* | `room` *(Quarto · `18%`)* | Corte `120 Hz – 4.5 kHz` + **calor de fita/vinil `22%`** | `74 – 100 BPM` |
| **Quarto ao Lado** *(Muffled)* | `0.98x` | Sim *(suave)* | `room` *(Quarto · `24%`)* | Abafamento forte (`950 Hz`), grave `+2.0 dB`, agudo `-5.0 dB` | Mantém efeito |
| **Debaixo d'Água** *(Underwater)* | `0.92x` | Sim *(suave)* | `dream` *(Etéreo · `45%`)* | Corte submerso ressonante (`520 Hz`), agudo `-6.0 dB` | Mantém efeito |
| **Rádio Antigo** | `1.00x` | — | Desligado (`0%`) | Banda estreita (`380 Hz – 3 kHz`), médio `+4.0 dB`, **crunch `45%`** | Mantém original |
| **Bass Boosted** | `1.00x` | — | Desligado (`0%`) | Grave `+7.0 dB` limpo + proteção contra estouro | Mantém original |
| **8D Audio** | `1.00x` | — | `dream` *(Etéreo · `35%`)* | Panorâmica circular esquerda ↔ direita (`0.14 Hz`) | Mantém original |

> **Diferenças na prática:** **Nightcore** acelera com força (`1.28x`) e deixa a voz bem aguda; **Sped Up** é uma aceleração limpa e sem eco (`1.15x`); **Daycore** é o oposto exato do Nightcore (voz grave e seca, sem eco); já **Slowed + Reverb**, **Super Slowed** e **Ultra Slowed** adicionam profundidade e eco amplo em degraus crescentes. O usuário também pode combinar ou ajustar qualquer controle manualmente (velocidade, semitons, reverb, EQ, corte de graves, calor analógico e 8D).

---

## 4. Como Funciona o Modo Automático (*Auto-BPM*)

Muitos geradores aplicam `0.85x` ou `1.25x` fixos em qualquer música. O problema é que acelerar `1.25x` uma música que já tem `150 BPM` transforma a voz em "esquilo" (`187 BPM`), enquanto desacelerar `0.80x` uma balada de `62 BPM` deixa o ritmo arrastado demais (`49 BPM`).

O **Modo Automático** resolve isso em três passos:
1. **Leitura da música:**
   - Na **V1 / V2 (Aba Arquivo Local e PWA Mobile)**, um detector leve no navegador estima o BPM e o nível de pico da faixa. *(No YouTube ao vivo, onde o fluxo contínuo impede analisar a faixa inteira antes de tocar, o usuário escolhe o preset com base calibrada ou informa/ajusta a intensidade rapidamente).*
   - Na **V3 (Estúdio Python)**, o `librosa` detecta o BPM real, a distribuição de energia nos graves/agudos e o volume integrado (*LUFS*).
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
  - 13 presets 1-clique com filtros por categoria (`Normal`, `Slowed + Reverb`, `Super Slowed`, `Ultra Slowed`, `Daycore`, `Nightcore`, `Sped Up`, `Lo-Fi Vinil`, `Quarto ao Lado`, `Debaixo d'Água`, `Rádio Antigo`, `Bass Boosted`, `8D Audio`).
  - Modo Manual completo (velocidade `0.50x` a `1.50x`, tom acoplado ou independente, escolha de sala de reverb, intensidade *wet*, EQ 3 bandas, filtro anti-chiado / abafamento de `400 Hz` a `20 kHz`, corte de graves `20–1200 Hz`, calor analógico / vinil e rotação 8D).
  - Botão **Lembrar nesta música** (salva configuração por vídeo/faixa no `chrome.storage.local`) e lista de presets customizados.
  - Atalhos de teclado (ligar/desligar efeito e alternar último preset).
- **Aba Arquivo Local (dentro da extensão):**
  - Carregamento por arrastar e soltar (`.mp3`, `.wav`, `.flac`) sem enviar nada para a internet.
  - Estimativa de BPM no navegador + sugestão **Modo Automático** vs. **Modo Manual**.
  - Preview instantâneo com botão **A/B (Original vs. Transformado)**.
  - Exportação direta para `.wav` (16-bit estéreo, com normalização anti-estouro).
- **Pacote compartilhado (`packages/audio-presets`):**
  - Exportação/importação de presets em JSON para compartilhar com o Mobile (V2) e o Estúdio Desktop (V3).

### V2 — SlowCore Studio Mobile (Android)
- **YouTube Mobile (`m.youtube.com`) e YouTube Music no navegador Android:**
  - Suporte completo à interface móvel do YouTube em navegadores compatíveis com extensões (**Edge Canary / Quetta** via `.crx` e **Firefox Android / Nightly** via `.xpi`).
  - **Botão flutuante lateral + gaveta *touch* em *Shadow DOM*:** aparece discretamente na borda lateral da tela sobre o player móvel para alternar os **13 presets**, filtros por categoria e ajuste fino com 1 toque sem atrapalhar o vídeo.
- **PWA Offline (Arquivo Local no Celular):**
  - Aba Arquivo Local instalável na tela inicial do Android para músicas armazenadas no celular (`.mp3`, `.wav`, `.flac`), com Auto-BPM, comparação A/B, exportação `.wav` e controles na barra de notificação (*Media Session API*).
  - Importação/exportação de `slowcore-presets.json` entre PC e celular.
- **Etapa 2.4 *(opcional)* — Wrapper Android (APK):**
  - Empacotamento nativo opcional com reprodutor local offline (tela bloqueada) + experimento controlado de *WebView*.

### V3 — Estúdio Web Local (`Python + React`) + Exportador de Vídeo YouTube
- **Backend FastAPI + SQLite:**
  - Biblioteca local de projetos, histórico de transformações e sincronização de presets JSON.
  - Motor DSP profissional usando `librosa` (BPM e perfil espectral), `FFmpeg` + `Rubberband` (esticamento de tempo e mudança de tom sem artefatos metálicos) e `pedalboard` (reverb de alta definição, EQ e normalização `-14 LUFS`).
- **Processamento em Lote e Metadados:**
  - Selecionar múltiplas músicas locais, aplicar Modo Automático ou preset escolhido e exportar em **WAV, FLAC ou MP3 (320 kbps)** preservando título, artista, álbum e capa.
- **Gerador de Vídeo MP4 (1080p) para YouTube:**
  - Entrada: áudio já transformado + imagem de capa ou GIF/vídeo em loop.
  - Opções visuais: fundo com desfoque da própria capa, título estilizado automático (`Artista - Música (Slowed + Reverb)`), barra/onda de áudio reagindo ao som e template pronto de créditos para a descrição do YouTube.
  - Renderização local via `FFmpeg` (`H.264` + `AAC 320 kbps`).

### V4 — IA Local na RTX 3060 + Expansão de Players
- **Modo Produtor (*Stem-Aware* com Demucs na RTX 3060 12 GB):**
  - Separa voz, bateria, baixo e harmonia localmente.
  - Permite aplicar reverb mais profundo na voz e nos instrumentos, preservando a batida limpa e reforçando apenas o subgrave — resultado de estúdio muito acima de filtros globais comuns.
- **Modo Troca de Estilo / Versão Jazz e Remix com IA Local (`RTX 3060 12 GB`):**
  - Pipeline offline opcional para arquivos locais combinando `Demucs` (preservando a voz original ou melodia) com modelos generativos musicais open-source locais (como `ACE-Step`) para reimaginar uma faixa em **Jazz**, **Acústico** ou **Remix eletrônico**.
- **Novos players na extensão:**
  - Suporte opcional ativável por domínio para SoundCloud, Bandcamp e players HTML5 padrão.

---

## 6. Limites Técnicos e Legais Transparentes

1. **Por que não há suporte ao Spotify na V1 (e como ele pode entrar no futuro):**
   - O **Spotify Web Player** utiliza proteção anticópia (**Widevine DRM / EME**), que faz o próprio navegador bloquear o acesso da *Web Audio API* aos dados do áudio. O **SlowCore Studio** nunca implementará contorno de DRM.
   - No **Spotify Desktop (Windows)**, mesmo capturando a saída de áudio do sistema (loopback WASAPI), é fisicamente possível aplicar **Reverb, Bass Boost e EQ** em tempo real, mas **não é possível acelerar** uma música para *Nightcore* ao vivo (pois o sistema precisaria adiantar trechos da faixa que o Spotify ainda não reproduziu). Um módulo futuro de efeito ao vivo para áudio do sistema só cobriria filtros/reverb em tempo real ou controle de outros players web abertos.
2. **Zero downloaders piratas:**
   - O repositório público nunca conterá scripts ou dependências para baixar áudio do YouTube, Spotify ou serviços protegidos. A transformação de arquivos parte sempre de arquivos que o próprio usuário possui em seu aparelho.
3. **Uso responsável no YouTube (Content ID):**
   - Ao publicar remixes no YouTube na V3, o Content ID pode reivindicar direitos autorais para o detentor original da faixa. O gerador de vídeo incluirá um campo opcional para créditos do artista/música original na descrição, sem prometer isenção de reivindicação.
4. **Por que "Versão Jazz / Remix" não entra na V1/V2 ao vivo:**
   - Filtros de áudio (*Web Audio API*) alteram velocidade, tom e frequências da gravação original, mas não conseguem inventar instrumentos novos (piano de jazz, saxofone ou bateria acústica). Reimaginar o gênero musical exige IA generativa local na GPU (planejada na V4 para arquivos locais).
5. **Por que no celular não alteramos o aplicativo oficial do YouTube por fora:**
   - No Android (sem *root*), aplicativos ficam isolados em suas próprias caixas de segurança. Mesmo usando captura interna de áudio (`AudioPlaybackCapture`), é impossível acelerar um som antes de ele tocar (*Nightcore*), e aplicativos comuns não conseguem silenciar o app oficial do YouTube — fazendo o som original e o modificado tocarem juntos fora de sincronia. Por isso, a V2 usa o **YouTube Mobile (`m.youtube.com`)** dentro de navegadores com suporte a extensões + **botão flutuante lateral** para controle completo e instantâneo.
