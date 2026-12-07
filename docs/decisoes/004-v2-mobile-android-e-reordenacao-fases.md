# ADR 004 — V2 Mobile Android e Reordenação das Fases (V1–V4)

**Status:** Aceita  
**Data:** 2026-12-07  
**Complementa:** [ADR 001](001-arquitetura-hibrida-e-limites-legais.md)

---

## Contexto

Ao fechar a **V1 (`v0.1.0-mvp`)**, o usuário validou o conceito de ouvir músicas em tempo real no YouTube/YouTube Music e pediu para priorizar o uso no **celular (Android)** com praticidade semelhante a um **botão/pop-up lateral** antes de avançar para o Estúdio Web Local no PC e para a IA na RTX 3060.

Uma pesquisa técnica avaliou as possibilidades reais e legais para Android mantendo os princípios invioláveis do projeto (custo zero, 100% local, zero root/burla de DRM e zero extratores de stream).

---

## Decisões

### 1. Reordenação do Roadmap para 4 Fases (`+1` nas fases originais)
- **V1 (`v0.1.0-mvp`, concluída):** Extensão Desktop Chrome/Edge MV3 + 13 presets DSP + Aba Arquivo Local.
- **V2 (`v0.2.0-mobile`, nova):** **SlowCore Studio Mobile (Android)** — suporte a `m.youtube.com`, botão flutuante + gaveta lateral isolada em *Shadow DOM*, empacotamento mobile (`.crx` para Edge Canary / Quetta e `.xpi` para Firefox Android), PWA offline para arquivos locais do celular e Etapa 2.4 opcional de APK Android.
- **V3 (`v0.3.0-studio`, antiga V2):** Estúdio Web Local (`Python 3.12 + FastAPI + React + SQLite`) com `librosa`, `FFmpeg + Rubberband`, `pedalboard`, fila em lote e exportador MP4 1080p para YouTube.
- **V4 (`v0.4.0-gpu`, antiga V3):** IA Local na GPU (`RTX 3060 12 GB` — separação de stems com `Demucs` e troca de estilo Jazz/Remix offline) + expansão da extensão para SoundCloud, Bandcamp e players HTML5 padrão.

### 2. Limites Técnicos Transparentes Sobre o Aplicativo Oficial do YouTube no Android
- **Sem controle externo sem *root*:** o Android isola cada aplicativo em sua própria *sandbox*; uma bolha flutuante (`SYSTEM_ALERT_WINDOW`) de outro app não consegue alterar `playbackRate` nem `preservesPitch` dentro do app oficial do YouTube.
- **Por que não usar `AudioPlaybackCapture` em tempo real:**
  1. É fisicamente impossível acelerar áudio futuro (*Nightcore* / *Sped Up*) antes de o player original reproduzi-lo.
  2. Ao tentar desacelerar capturando a saída de áudio, apps terceiros não têm permissão padrão para silenciar o app do YouTube sem *root*, resultando em **dois fluxos de áudio tocando fora de sincronia**, além de o Android exigir nova permissão de `MediaProjection` ("iniciar transmissão/gravação") a cada sessão.
- **Por que não embutir extratores de stream (NewPipe/InnerTube):** viola a política do projeto contra download/extração direta de streams para repositório público no GitHub.

### 3. Arquitetura Escolhida para a V2 Mobile (Android)
- **Para YouTube e YouTube Music no celular (`m.youtube.com` e `music.youtube.com`):** utilizar a própria extensão em navegadores Android com suporte ativo a WebExtensions/Chromium (**Microsoft Edge Canary**, **Firefox Nightly/Android** e **Quetta Browser**; **Kiwi Browser** descartado como alvo primário por ter sido oficialmente descontinuado/arquivado em 2025).
- **Experiência de "pop-up lateral" no toque:** injetar diretamente sobre `m.youtube.com` e `music.youtube.com` um **botão flutuante discreto na borda da tela** que abre uma **gaveta lateral em *Shadow DOM*** com os 13 presets, filtros de categoria e sliders de ajuste fino, aproveitando 100% do grafo Web Audio da V1 sem bloqueios de *CORS* de *WebView*.
- **Para músicas locais do celular (offline):** evoluir a aba **Arquivo Local** para **PWA instalável** (*Web App Manifest* + *Service Worker* + *Media Session API*) compatível com o padrão JSON de `packages/audio-presets/`.
- **Etapa 2.4 opcional (APK Android):** mantida como etapa opcional ao final da V2 caso o usuário queira testar um wrapper Android com player offline em segundo plano e *WebView* experimental.

---

## Consequências

- **Positivas:** reaproveitamento máximo do motor de áudio já testado na V1 (`audioGraph.ts` + `packages/audio-presets/`), entrega rápida para uso real no Android sem root/gambiarras, preservação total da limpeza jurídica do repositório e foco dedicado no Estúdio Python na V3 e IA na V4.
- **Negativas / Trade-offs:** exige abrir o YouTube pelo navegador mobile compatível com extensões (`m.youtube.com` / `music.youtube.com`) em vez do app nativo oficial do YouTube; o empacotamento precisa suportar tanto Chromium (`.crx`) quanto Firefox Android (`.xpi`).
