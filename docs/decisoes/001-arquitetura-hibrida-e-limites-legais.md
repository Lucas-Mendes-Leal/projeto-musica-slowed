# ADR 001 — Arquitetura Híbrida em Fases, Áudio Local e Limites Legais

**Status:** Aceita  
**Data:** 2026-12-07

> **Nota de evolução:** a partir da [ADR 004](004-v2-mobile-android-e-reordenacao-fases.md), o roadmap passou para 4 fases com a entrada da **V2 — Mobile Android**, deslocando o Estúdio Web Local para **V3** e a IA na GPU para **V4**.

---

## Contexto

O usuário deseja criar um projeto pessoal — também publicado no GitHub como portfólio — capaz de transformar músicas automaticamente em versões **Slowed + Reverb**, **Nightcore** e **Sped Up**, atendendo a três objetivos ao mesmo tempo:
1. Uso imediato no dia a dia no **YouTube / YouTube Music** (sem precisar baixar arquivos manualmente).
2. Transformação de **arquivos locais** (`.mp3`, `.wav`, `.flac`), com evolução futura para processamento em lote, criação de vídeos MP4 para o YouTube e separação inteligente de voz/instrumentos na placa de vídeo local (**RTX 3060 12 GB**).
3. Viabilidade futura para outros players web (SoundCloud, Bandcamp e avaliação transparente sobre Spotify), mantendo o repositório **100% legal, gratuito e seguro para publicação pública**.

---

## Decisões

### 1. Arquitetura Híbrida em 3 Fases com Pacote Compartilhado (`packages/audio-presets`)
- **V1 — Extensão Chrome / Edge (Manifest V3) + Aba Arquivo Local:**
  - Entrega uso diário imediato no **YouTube** e **YouTube Music** via *Web Audio API* nativa do navegador, sem exigir backend rodando no PC.
  - Já inclui uma aba interna (**Arquivo Local**) capaz de carregar músicas do PC, estimar BPM no navegador, comparar A/B e exportar em `.wav` via `OfflineAudioContext`.
- **V2 — Estúdio Web Local (`Python 3.12 + FastAPI + SQLite + React`):**
  - Espelha a stack já consolidada no `projeto-gestao-curriculo` para tarefas pesadas que o navegador não faz com máxima fidelidade: análise espectral/BPM precisa (`librosa`), *time-stretch* e *pitch-shift* de estúdio (`FFmpeg` + `Rubberband`), reverb/normalização `-14 LUFS` (`pedalboard`), fila em lote preservando metadados e exportador de vídeo **MP4 1080p** pronto para o YouTube.
- **V3 — IA Local na GPU + Novos Players:**
  - Integra `Demucs` localmente na **RTX 3060 (12 GB VRAM)** para separar voz, bateria, baixo e harmonia (*stems*), além de expandir a extensão para SoundCloud, Bandcamp e players HTML5 padrão.
- **Fonte única de presets:**
  - O catálogo de presets, limites seguros e fórmulas do Modo Automático ficam em `packages/audio-presets/` (TypeScript + JSON), evitando duplicação de regras entre Extensão V1 e Estúdio V2.

### 2. Reverb Procedural / Livre e Zero Dependência de Áudios Protegidos
- Na V1, o reverb usa *Impulse Responses* geradas matematicamente em memória (`impulseResponse.ts`) para os ambientes `room`, `hall`, `cathedral` e `dream`.
- Nenhum arquivo de áudio comercial ou *Impulse Response* proprietária entra no repositório.

### 3. Limites Técnicos e Legais Transparentes (Spotify, DRM e Downloaders)
- **Proibido contorno de DRM:** o Spotify Web Player usa **Widevine DRM (EME)** e o Chrome Manifest V3 ainda restringe `chrome.tabCapture` em *offscreen documents*. O projeto nunca incluirá truques ou scripts para quebrar DRM ou extrair áudio protegido.
- **Limite físico no áudio ao vivo de apps externos (Spotify Desktop):** mesmo se capturarmos o som de saída do Windows no futuro, é possível aplicar filtros e reverb em tempo real, mas é **fisicamente impossível acelerar** uma música para *Nightcore* ao vivo sem controlar o player de origem. Por isso, o suporte inicial foca onde há controle completo e legítimo: **YouTube, YouTube Music e arquivos locais**, expandindo na V3 para players web sem DRM.
- **Proibido embutir downloaders:** o repositório não incluirá ferramentas para baixar áudio protegido de plataformas de streaming.

---

## Alternativas Avaliadas e Descartadas

- **Começar somente por scripts CLI em Python:** descartado porque não resolve a experiência instantânea de ouvir YouTube / YouTube Music no navegador no dia a dia.
- **Começar por um App Desktop Electron pesado só para tempo real:** descartado na V1 por duplicar navegador inteiro e aumentar complexidade sem vantagem sobre a Extensão MV3 + Web Audio API; quando for preciso processamento pesado/vídeo, o Estúdio V2 em FastAPI + React é mais leve, modular e alinhado ao stack que o usuário já domina.
- **Usar `tabCapture` no Manifest V3 para tentar forçar captura universal de qualquer aba na V1:** descartado na V1 por fragilidade de permissões no MV3, latência extra e bloqueio natural em streams protegidos por DRM.

---

## Consequências

- **Positivas:** V1 leve e funcional em poucos dias sem servidor local, caminho claro de evolução até geração de vídeo no YouTube e IA na GPU, zero risco jurídico para portfólio público no GitHub e reaproveitamento total dos presets entre navegador e estúdio Python.
- **Negativas / Trade-offs:** na V1, a exportação de arquivo local gera `.wav` (MP3/FLAC em lote e vídeos MP4 ficam para a V2 com FFmpeg); Spotify Web permanece fora de escopo enquanto protegido por DRM.
