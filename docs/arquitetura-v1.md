# Arquitetura Técnica — V1/V2 (Extensão & Mobile) e Ponte para V3 (`SlowCore Studio`)

**Status:** V1 (`v0.1.0-mvp`) concluída; evolução mobile (V2) usa a mesma base em `apps/extension`  
**Data:** 2026-12-07  
**Caminho canônico:** `C:\projetos\projeto-musica-slowed`

---

## 1. Stack Consolidada

### V1 / V2 — Pacote Compartilhado + Extensão Desktop & Mobile Android (MV3 / WebExtensions)
- **Gerenciamento de Monorepo:** `npm workspaces` (`packages/*`, `apps/*`).
- **Pacote compartilhado (`packages/audio-presets`):** TypeScript puro + schema JSON + `Vitest`.
- **Extensão (`apps/extension`):**
  - **Manifesto:** Chrome Extension Manifest V3 (compatível com Chrome, Edge Desktop, Edge Canary/Quetta Android e alvo WebExtensions `.xpi` para Firefox Android na V2).
  - **Build e Hot Reload:** Vite + `@crxjs/vite-plugin` + TypeScript.
  - **Interface (Popup, Gaveta Lateral Mobile na V2 e Aba Arquivo Local / PWA):** React 18 + Tailwind CSS.
  - **Motor de Áudio:** *Web Audio API* nativa do navegador (`AudioContext`, `OfflineAudioContext`, `ConvolverNode`, `BiquadFilterNode`, `WaveShaperNode`, `StereoPannerNode`, `DynamicsCompressorNode`).
  - **Testes e Checagem:** `Vitest` + `tsc --noEmit` + `vite build`.

### Prévia da Stack V3 — Estúdio Web Local (`apps/studio`)
- **Backend:** Python 3.12 + FastAPI + SQLAlchemy 2.0 + Alembic + SQLite (`data/studio.sqlite`, compatível com outros bancos relacionais) + `FFmpeg` + `Rubberband` + `pedalboard` + `librosa` + `pytest` + `ruff`.
- **Frontend:** React 18 + TypeScript + Vite + Tailwind CSS + Vitest.
- **Inicialização em 1 clique:** script `start_app.py` no mesmo padrão do `projeto-gestao-curriculo`.

---

## 2. Estrutura de Pastas Prevista

```text
projeto-musica-slowed/
├── AGENTS.md
├── CLAUDE.md
├── .ai-memory.toml
├── .gitignore
├── LICENSE
├── README.md
├── package.json                          # npm workspaces (packages/audio-presets, apps/extension)
├── docs/
│   ├── spec.md
│   ├── arquitetura-v1.md
│   ├── plano.md
│   ├── processo.md
│   ├── design.md
│   └── decisoes/
│       ├── 001-arquitetura-hibrida-e-limites-legais.md
│       ├── 002-fluxo-multi-agente-e-repositorio.md
│       ├── 003-testes-commits-e-qualidade.md
│       └── 004-v2-mobile-android-e-reordenacao-fases.md
├── packages/
│   └── audio-presets/                    # [Etapa 1.1] Fonte única de verdade
│       ├── package.json
│       ├── tsconfig.json
│       ├── src/
│       │   ├── types.ts                  # PresetId, ReverbRoomType, AudioSettings, AutoBpmRecommendation
│       │   ├── presets.ts                # Catálogo oficial de presets (19 presets calibrados)
│       │   ├── autoBpm.ts                # computeAutoSettings(), clampAudioSettings(), limites seguros
│       │   ├── validation.ts             # Validação de import/export JSON para V1/V2/V3
│       │   └── index.ts
│       └── tests/
│           ├── presets.test.ts
│           └── autoBpm.test.ts
├── apps/
│   ├── extension/                        # [Etapas 1.2 a 1.6] Extensão Chrome/Edge MV3
│   │   ├── manifest.config.ts            # Manifest V3 com permissões mínimas
│   │   ├── package.json
│   │   ├── vite.config.ts
│   │   ├── src/
│   │   │   ├── audio/
│   │   │   │   ├── impulseResponse.ts    # Gerador procedural de Impulse Response (room/hall/cathedral/dream)
│   │   │   │   ├── audioGraph.ts         # Montagem do grafo Web Audio API + bypass + limiter
│   │   │   │   ├── bpmEstimator.ts       # Estimador leve de BPM no navegador (Arquivo Local)
│   │   │   │   ├── wavEncoder.ts         # Codificador WAV 16-bit PCM para exportação offline
│   │   │   │   └── offlineRenderer.ts    # Renderização via OfflineAudioContext
│   │   │   ├── content/
│   │   │   │   ├── youtubeObserver.ts    # Detecção do <video> + SPA navigation (yt-navigate-finish)
│   │   │   │   └── mediaController.ts    # WeakMap<HTMLMediaElement, AudioGraphController>
│   │   │   ├── background/
│   │   │   │   ├── index.ts              # Service Worker MV3 (atalhos, estado por aba, storage)
│   │   │   │   └── storage.ts            # Presets customizados e memória por vídeo/faixa
│   │   │   ├── popup/
│   │   │   │   ├── App.tsx               # Popup rápido (~380 px) com presets e modo manual
│   │   │   │   └── components/
│   │   │   └── local-studio/
│   │   │       ├── App.tsx               # Aba dedicada Arquivo Local (dropzone, waveform, A/B, WAV)
│   │   │       └── components/
│   │   └── tests/
│   └── studio/                           # [Fase 3] Backend Python + Frontend React
└── data/                                 # Banco e artefatos locais (ignorado no Git)
```

---

## 3. Contrato Compartilhado (`packages/audio-presets`)

Toda configuração de efeito — seja aplicada no YouTube Desktop/Mobile, na Aba Arquivo Local / PWA ou no Estúdio Python V3 — obedece ao mesmo contrato tipado:

### Tipos principais (`src/types.ts`)
- **`PresetId`:** `'normal' | 'slowed-reverb' | 'super-slowed' | 'ultra-slowed' | 'daycore' | 'nightcore' | 'sped-up' | 'lofi' | 'muffled' | 'underwater' | 'vintage-radio' | 'bass-boost' | '8d-audio' | 'custom'`
- **`ReverbRoomType`:** `'none' | 'room' | 'hall' | 'cathedral' | 'dream'`
- **`AudioSettings`:**
  - `presetId: PresetId`
  - `enabled: boolean` (quando `false`, ativa bypass limpo e `playbackRate = 1.0`)
  - `speed: number` (`0.50` a `1.50`)
  - `preservePitch: boolean` (`false` = efeito fita clássico; `true` = muda velocidade mantendo o tom)
  - `pitchSemitones: number` (`-7` a `+7`, usado quando desacoplado ou para ajuste fino no estúdio)
  - `reverbRoom: ReverbRoomType`
  - `reverbWet: number` (`0.0` a `0.80`)
  - `bassBoostDb: number` (`-6` a `+10` dB)
  - `midGainDb: number` (`-6` a `+6` dB)
  - `trebleGainDb: number` (`-6` a `+6` dB)
  - `highPassHz: number` (`20` a `1200` Hz — corte de graves / efeito rádio)
  - `lowPassHz: number` (`400` a `20000` Hz — anti-chiado, Lo-Fi, abafamento de parede e submerso)
  - `saturation: number` (`0.0` a `1.0` — saturação analógica quente / textura de vinil e rádio AM)
  - `pan8dEnabled: boolean`
  - `pan8dRateHz: number` (`0.05` a `0.40` Hz)
- **`AutoBpmRecommendation`:**
  - `detectedBpm: number | null`
  - `targetBpm: number`
  - `recommendedSpeed: number`
  - `explanation: string` (explicação em português simples exibida ao usuário)
  - `settings: AudioSettings`

### Funções puras obrigatórias
- `getPresetById(id: PresetId): AudioPresetDefinition`
- `clampAudioSettings(input: Partial<AudioSettings>): AudioSettings` (garante limites seguros para audição e estabilidade DSP)
- `computeAutoSettings(presetId: PresetId, detectedBpm: number | null): AutoBpmRecommendation`
- `serializePresetJson(preset)` / `parsePresetJson(raw)` (ponte direta para importar/exportar presets entre Extensão V1, PWA Mobile V2 e Estúdio V3).

---

## 4. Arquitetura da Extensão MV3 (`apps/extension`)

### 4.1 Injeção e Controle de Mídia (`content/`)
- **Captura segura sem duplicação:** o navegador lança erro se `createMediaElementSource(video)` for chamado duas vezes para o mesmo `<video>`. Por isso, o `mediaController` mantém um `WeakMap<HTMLMediaElement, AudioGraphController>` por aba.
- **Navegação SPA no YouTube / YouTube Music:**
  - YouTube não recarrega a página inteira ao trocar de música. O observador escuta eventos `yt-navigate-finish`, mudanças de URL e `MutationObserver` leve para localizar novos elementos `<video>` e reaplicar automaticamente o preset salvo para aquele `videoId` (ou o preset ativo da aba, conforme preferência do usuário).
- **Velocidade e Tom em tempo real:**
  - Ajusta `video.playbackRate = settings.speed` e `video.preservesPitch = settings.preservePitch` (com fallback compatível).
  - Para *Slowed + Reverb* e *Nightcore* tradicionais, `preservePitch = false` entrega o efeito analógico limpo e com latência zero diretamente pelo motor do Chromium.

### 4.2 Grafo Web Audio API (`audio/audioGraph.ts`)
Fluxo dos nós de áudio para reprodução ao vivo e renderização offline:

```text
[MediaElementAudioSource / AudioBufferSource]
        │
        ▼
[BiquadFilter: HighPass]            <── Corte de graves / Rádio AM (highPassHz)
        │
        ▼
[BiquadFilter: LowShelf (110 Hz)]   <── Bass Boost (bassBoostDb)
        │
        ▼
[BiquadFilter: Peaking (1000 Hz)]   <── Médio (midGainDb)
        │
        ▼
[BiquadFilter: HighShelf (6500 Hz)] <── Agudo (trebleGainDb)
        │
        ▼
[BiquadFilter: LowPass]             <── Anti-chiado / Abafamento / Submerso (lowPassHz + Q ressonante)
        │
        ▼
[WaveShaperNode (Saturação)]        <── Calor analógico / Vinil / Rádio (saturation)
        │
        ├──────────────────────────────┐
        ▼ (Dry Gain)                   ▼ (Wet Gain)
    [Dry Path]               [ConvolverNode (IR Procedural)]
        │                              │
        └──────────────┬───────────────┘
                       ▼
           [StereoPannerNode + LFO] <── 8D Audio (opcional)
                       │
                       ▼
        [DynamicsCompressorNode]    <── Limiter anti-clipping (-1 dB)
                       │
                       ▼
            [AudioDestination]
```

- **Reverb Procedural (`impulseResponse.ts`):**
  - Gera *Impulse Responses* estéreo em memória com decaimento exponencial filtrado (*damping* nos agudos para evitar soar metálico), pré-delay curto e difusão estéreo para 4 perfis: `room`, `hall`, `cathedral`, `dream`.
  - Vantagens: zero arquivos `.wav` de terceiros no Git, carregamento instantâneo e comportamento idêntico entre ao vivo e exportação offline.

### 4.3 Aba Arquivo Local (`local-studio/`)
- Aberta em uma guia própria da extensão (`chrome.runtime.getURL('src/local-studio/index.html')`).
- **Fluxo completo no cliente (zero servidor):**
  1. Usuário arrasta `.mp3`, `.wav` ou `.flac`.
  2. `AudioContext.decodeAudioData()` decodifica o áudio para memória e gera pontos simplificados para desenhar a forma de onda (*waveform*).
  3. `bpmEstimator.ts` analisa um trecho representativo com filtro passa-baixa focado em bumbo/batida + autocorrelação de picos de energia para estimar o BPM (com opção de ajuste manual `÷2` / `×2` caso detecte o dobro ou metade do tempo).
  4. `computeAutoSettings()` calcula os parâmetros ideais e exibe o porquê em português simples (ex.: *"Música agitada (138 BPM): velocidade ajustada para 0.80x com reverb Salão para não perder a definição"*).
  5. Preview em tempo real com alternância instantânea **A/B (Original vs. Transformado)**.
  6. Exportação via `OfflineAudioContext` passando exatamente pelo mesmo grafo (`audioGraph.ts`), normalizada para evitar clipping (`-1 dBTP`) e salva por `wavEncoder.ts` como `.wav` 16-bit PCM.

### 4.4 Background, Storage e Permissões Mínimas (`background/`)
- **Permissões no `manifest.config.ts`:**
  - `permissions`: `["storage", "activeTab"]` (sem acesso amplo a histórico de navegação, sem `tabs` invasivo desnecessário).
  - `host_permissions` na V1: estritamente `["https://www.youtube.com/*", "https://music.youtube.com/*"]`.
- **Estado persistido em `chrome.storage.local`:**
  - `activePresetGlobal`: último preset ou configuração usada.
  - `perVideoSettings`: mapa limitado (ex.: últimas 500 músicas com LRU) ligando `youtube:<videoId>` ao preset preferido quando "Lembrar nesta música" estiver ativo.
  - `customPresets`: lista de presets personalizados salvos pelo usuário (exportáveis em JSON).
- **Atalhos (`commands` no Manifest V3):**
  - `Alt+Shift+S`: ligar/desligar efeito na aba ativa.
  - `Alt+Shift+N`: alternar entre `Slowed + Reverb` e `Nightcore` (configurável).

---

## 5. Ponte com a V2 (Mobile) e V3 (Estúdio Web Local)

Para não jogar nada fora ao avançar para Mobile e Estúdio Python:
1. O contrato de `packages/audio-presets` e `audioGraph.ts` alimentam diretamente a gaveta lateral em *Shadow DOM* e o PWA offline na **V2**, além de serem espelhados em modelos **Pydantic v2** no backend FastAPI da **V3** (com teste automatizado garantindo paridade de schema entre TypeScript e Python).
2. Presets customizados criados na Extensão V1 podem ser exportados como `slowcore-presets.json` e importados tanto no celular (**V2**) quanto no Estúdio Python (**V3**).
3. Os perfis de reverb (`room`, `hall`, `cathedral`, `dream`) usam os mesmos nomes e referências acústicas na V1/V2 (Web Audio) e na V3 (`pedalboard` / `FFmpeg`).
