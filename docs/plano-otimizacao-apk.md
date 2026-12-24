# Plano Geral de Otimização, Refatoração e Estabilidade do APK (`v0.18.0+`)

> **Escopo:** somente o aplicativo Android (**`apps/android` + assets/bundles embutidos**).
> **Regra de planejamento:** este documento define o plano mestre (**P1–P6**) e as **pendências pós-P6**. As micro-etapas concretas de cada etapa (**P2** em diante) são geradas **somente na pesquisa própria daquela etapa**, depois de ler o código exato e mapear todas as dependências.

---

## Regra fixa anti-regressão (obrigatória em todas as etapas)

Nenhuma refatoração ou otimização é feita “no escuro”:
1. **Pesquisa própria da etapa:** inspecionar os arquivos envolvidos, medir o comportamento atual no **moto g05** e só então listar as micro-etapas.
2. **Mapa de impacto:** antes de editar qualquer arquivo, mapear tudo o que chama ou depende dele (ponte JS ↔ Kotlin, serviços, Bolha, notificação, armazenamento).
3. **Testes reais ANTES de mexer:** escrever testes automatizados que falhariam se um contrato quebrar (evitando testes tautológicos).
4. **Mudança pequena e isolada:** avançar uma micro-etapa por vez.
5. **Conferência DEPOIS:** rodar `npm run check`, `npm run package:mobile`, `npm run build:android-assets`, `:app:testDebugUnitTest` e validar no **moto g05** sem regredir nenhuma outra área.

---

## Pendências registradas (para depois de P1–P6)

- **Pendência A — Release e Tag no GitHub *(concluída em 2026-12-14)*:** publicadas as *releases* históricas (`v0.5.0-android` até `v0.11.0-bolha-ambientes`) + nova *tag* e *release* `Latest` `v0.18.0-android-otimizado` no repositório privado, com APKs (`arm64-v8a` e `universal`) e pacotes móveis (`.zip`/`.crx`/`.xpi`) anexados.
- **Pendência B — Revisão de Qualidade Funcional e Polimento UX:** avaliar funcionalidade por funcionalidade do ponto de vista de uso (precisão do Auto-BPM e do `-14 LUFS` por gênero, taxa de acerto da busca de letras em português/remixes, ergonomia de uma mão na Bolha e no Estúdio, comportamento com fonte grande do sistema Android e teclado sobre campos). Separada de P1–P6 para nunca misturar refatoração estrutural com mudança de regra/experiência.
- **Pendência C — Portabilidade e Backup Local Completo (opcional):** exportação/importação única de playlists, histórico, letras offline e presets salvos para facilitar troca de aparelho ou reinstalação.

---

## Visão geral das etapas (`P1`–`P6`)

### Etapa P1 · Linha de Base, Inventário Completo e Medição Real no `moto g05` *(concluída em 2026-12-13)*
- Auditoria estática do APK e da ponte JS ↔ Kotlin + medições reais em aparelho antes de qualquer alteração.

### Etapa P2 · Abertura do App, Ciclo de Vida das Abas e WebViews (YouTube / YT Music / Web) *(concluída em 2026-12-13)*
- **Objetivo:** eliminar trabalho desperdiçado na inicialização e reduzir consumo de RAM/CPU do navegador interno sem perder nenhuma função no YouTube, YT Music, SoundCloud ou Bandcamp.
- **Micro-etapas executadas (`P2.1`–`P2.4`):** criação tardia (`lazy`) do `youtubeWebView`, políticas puras testadas (`WebTabLifecycle.kt`), suspensão com `onPause()` ao voltar para Playlists sem áudio web ativo, liberação automática sob `onTrimMemory`, recuperação de `onRenderProcessGone` nos dois `WebView`s, sondagem leve de `42 B` anti-corrida antes de injetar `143,2 kB` e adiamento de `refreshChannelReleasesIfDue` para depois do primeiro quadro.

### Etapa P3 · Motor de Áudio, Memória (RAM), Tamanho do APK e Fluidez do Estúdio Offline *(concluída em 2026-12-13)*
- **Objetivo:** deixar o tocador offline mais leve, reduzir tempo/custo da cadeia de áudio e enxugar bundle inicial e APK.
- **Micro-etapas executadas (`P3.1`–`P3.4`):**
  - `P3.1` (`a8f1614`): cache de Impulse Response do Reverb por `(sala, taxa, seed)` + `WeakMap` por `BaseAudioContext`, reuso de `AudioContext` compartilhado na decodificação, leitura única de `ArrayBuffer` (extraindo letra embutida antes de decodificar), `AbortController` cancelando trocas/pré-carregamentos obsoletos e amostragem limitada em `extractWaveformPeaks`;
  - `P3.2` (`b2cdaf9`): isolamento de `currentTime` em `playerProgressStore.ts` (`useSyncExternalStore`) — apenas `LiveWaveformView` e `LiveLyricsPanel` assinam ticks, zerando re-renders na raiz/controles/`PlaylistsView` (`React.memo`) — somado à cadência adaptativa de `120 ms` (Estúdio visível / janela de crossfade) vs `500 ms` (aba Playlists / app oculto) e atualização direta da notificação via callback;
  - `P3.3` (`b5db0d5`): extração de `renderedDuration.ts`, `LazyPanelBoundary.tsx` (`<Suspense>` + `ErrorBoundary`), `React.lazy` em `LyricsPanel`, `MonthlyRecapCard`, `PlaylistTrackPickerModal` e `import()` dinâmico para `offlineRenderer`, `lyrics` e `monthlyRecap`, mais chunk separado `react-vendor`;
  - `P3.4`: propriedade opcional `-PabiFilter` em [`build.gradle.kts`](../apps/android/app/build.gradle.kts) (mantendo pacote universal padrão para o CI) e bateria real + estresse de pico no `moto g05`.

### Etapa P4 · Refatoração Estrutural e Eliminação de Código Duplicado *(concluída em 2026-12-14)*
- **Objetivo:** eliminar lógica duplicada e dividir os arquivos monolíticos gigantes em módulos coesos sem alterar comportamento externo.
- **Micro-etapas executadas (`P4.1`–`P4.4`):**
  - `P4.1` (`d6a43d9`): expansão do [`SafeJsonFile.kt`](../apps/android/core/data/src/main/java/com/slowcore/studio/playlist/SafeJsonFile.kt) (`readOrDefault`, `writeJsonArrayAtomically`, `deleteAll`, `parseJsonArrayOrNull`, `parseJsonObjectOrNull`, `parseJsonArrayItems`) e unificação dos 7 repositórios JSON Kotlin (`PersonalPlaylistStore`, `PlaylistCollectionStore`, `PlayHistoryStore`, `SavedRadioStore`, `ChannelReleasesStore`, `LyricsStore`, `PlaybackResumeStore`) + [`SafeJsonFileTest.kt`](../apps/android/core/data/src/test/java/com/slowcore/studio/playlist/SafeJsonFileTest.kt);
  - `P4.2` (`6fb5029`): divisão modular segura de [`MainActivity.kt`](../apps/android/app/src/main/java/com/slowcore/studio/MainActivity.kt) em [`SlowCoreJsBridge.kt`](../apps/android/app/src/main/java/com/slowcore/studio/SlowCoreJsBridge.kt) (mantendo exatamente os `64` métodos `@JavascriptInterface`) e [`MainActivityDialogs.kt`](../apps/android/app/src/main/java/com/slowcore/studio/MainActivityDialogs.kt), extração de [`YouTubeDownloadMetadata.kt`](../apps/android/core/data/src/main/java/com/slowcore/studio/playlist/YouTubeDownloadMetadata.kt) (+ [`YouTubeDownloadMetadataTest.kt`](../apps/android/core/data/src/test/java/com/slowcore/studio/playlist/YouTubeDownloadMetadataTest.kt)) a partir de [`PersonalPlaylistManager.kt`](../apps/android/core/services/src/main/java/com/slowcore/studio/playlist/PersonalPlaylistManager.kt) e de [`BubblePanelViews.kt`](../apps/android/core/effects/src/main/java/com/slowcore/studio/bubble/BubblePanelViews.kt) a partir de [`FloatingBubbleService.kt`](../apps/android/core/effects/src/main/java/com/slowcore/studio/bubble/FloatingBubbleService.kt);
  - `P4.3` (`e046d1f`): criação de [`textFormat.ts`](../apps/extension/src/shared/textFormat.ts) (livre de React/DOM para preservar os 6 chunks *lazy* de P3.3) compartilhado por [`WaveformView.tsx`](../apps/extension/src/local-studio/components/WaveformView.tsx), [`PlaylistDownloadBox.tsx`](../apps/extension/src/local-studio/components/PlaylistDownloadBox.tsx) e [`lyrics.ts`](../apps/extension/src/local-studio/lyrics.ts), extração de [`localStudioHelpers.ts`](../apps/extension/src/local-studio/localStudioHelpers.ts) a partir de [`LocalStudioApp.tsx`](../apps/extension/src/local-studio/LocalStudioApp.tsx) e de [`PlaylistCover.tsx`](../apps/extension/src/local-studio/components/PlaylistCover.tsx) + [`PlaylistFormModal.tsx`](../apps/extension/src/local-studio/components/PlaylistFormModal.tsx) a partir de [`PlaylistsView.tsx`](../apps/extension/src/local-studio/components/PlaylistsView.tsx) + novos testes [`textFormat.test.ts`](../apps/extension/tests/shared/textFormat.test.ts) e [`localStudioHelpers.test.ts`](../apps/extension/tests/local-studio/localStudioHelpers.test.ts);
  - `P4.4`: bateria anti-regressão completa (`P1` + `P2` + `P3`) no `moto g05` confirmando `fatals=0`, zero regressão de CPU/RAM e todos os fluxos críticos íntegros. *(Nota: [`floatingOverlay.ts`](../apps/extension/src/content/floatingOverlay.ts) já teve estilos isolados em [`floatingOverlayStyles.ts`](../apps/extension/src/content/floatingOverlayStyles.ts) em entregas anteriores e permaneceu estável sem alteração nesta rodada).*

### Etapa P5 · Caça a Pontos Fracos, Falhas Silenciosas e Estabilidade *(concluída em 2026-12-14)*
- **Objetivo:** corrigir lacunas reais de app Android de áudio e resistência a cenários adversos.
- **Micro-etapas executadas (`P5.1`–`P5.4`):**
  - `P5.1` (`ce19c81`): política pura [`AudioFocusPolicy.kt`](../apps/android/app/src/main/java/com/slowcore/studio/AudioFocusPolicy.kt) (+ [`AudioFocusPolicyTest.kt`](../apps/android/app/src/test/java/com/slowcore/studio/AudioFocusPolicyTest.kt)), receptor `ACTION_AUDIO_BECOMING_NOISY`, gerenciamento de `AudioFocus` em [`MediaPlaybackService.kt`](../apps/android/app/src/main/java/com/slowcore/studio/MediaPlaybackService.kt) restrito a `SOURCE_LOCAL` (protegendo o YouTube/WebView de auto-conflito), comando `setDuck` ligado a `duckGain` suave em [`localPlayer.ts`](../apps/extension/src/local-studio/localPlayer.ts) e remoção de `sleepHandler`/`mainHandler` no `onDestroy()`;
  - `P5.2` (`d109161`): suavização de ganhos/filtros ao vivo (`smoothAudioParam`, `15 ms`) em [`audioGraph.ts`](../apps/extension/src/audio/audioGraph.ts) mantendo `OfflineAudioContext` instantâneo para exportação WAV, remoção do degrau instantâneo no `syncInputGain()` (`-14 LUFS` e A/B), e micro-fades em `play()` (`12 ms`) / `pause()` e `seek()` (`15 ms`) com coleta segura de `retiringDecks` + testes fiéis à Web Audio API;
  - `P5.3` (`27460a1`): trava `SOURCE_LOCAL` em `saveWavFile` / `saveJsonFile` + guardas `runOnUiIfAlive` em [`SlowCoreJsBridge.kt`](../apps/android/app/src/main/java/com/slowcore/studio/SlowCoreJsBridge.kt), validação `RIFF....WAVE` (`128 MB`) e JSON (`2 MB`) em [`LocalWavSaver.kt`](../apps/android/app/src/main/java/com/slowcore/studio/LocalWavSaver.kt), [`StorageHygiene.kt`](../apps/android/core/data/src/main/java/com/slowcore/studio/storage/StorageHygiene.kt) (limpeza de `tmp_*` órfãs e checagem de espaço livre de `50 MB`/`20 MB`), restauração de aba/URL pós-*process death* + `StrictMode` (`penaltyLog` só em debug) em [`MainActivity.kt`](../apps/android/app/src/main/java/com/slowcore/studio/MainActivity.kt);
  - `P5.4`: bateria real de estabilidade P5 + anti-regressão P2/P3 no `moto g05` com `StrictMode=0` e `fatals=0`.

### Etapa P6 · Bateria Final Completa, Comparativo Antes × Depois e Fechamento *(concluída em 2026-12-14)*
- **Objetivo:** provar com números que o APK ficou mais rápido, leve e estável mantendo 100% das funções intactas.
- **Micro-etapas executadas (`P6.1`–`P6.2`):**
  - `P6.1`: bateria final completa no `moto g05` cobrindo `npm run check` (`476` testes), `package:mobile`, `build:android-assets`, Gradle `:app:testDebugUnitTest --rerun-tasks` (`42` suítes / `175` testes), medição oficial `measure_p1_baseline.ps1`, matriz complementar `verify_p6_full_matrix.ps1` (2 ambientes, Repetir, Timer para dormir, retomada pausada pós-`force-stop`, YT Music + SoundCloud) e revalidação de `verify_p2_peak_stress.ps1`, `verify_p3_peak_stress.ps1` e `verify_p5_stability.ps1`;
  - `P6.2`: registro permanente na [ADR 012](decisoes/012-otimizacao-refatoracao-e-estabilidade-apk.md) e fechamento do comparativo oficial **Antes (P1) × Depois (P6)** abaixo, liberando a retomada pela **Pendência A**.

---

## Resultados da Etapa P1 (`v0.18.0` · `moto g05`, Android 15)

### 1. Inventário atual do APK e maiores concentrações de código
- **Abas e módulos nativos:** `54` arquivos Kotlin distribuídos entre `MainActivity.kt` (`1.770` linhas), `FloatingBubbleService.kt` (`1.494`), `PersonalPlaylistManager.kt` (`1.205`), `MediaPlaybackService.kt` (`646`), 6 armazenamentos JSON atômicos (`SafeJsonFile` + `.bak`), `StudioEngine.kt` (`378`), `YouTubeSubtitleParser.kt` e `LyricsOnlineFetcher.kt`.
- **Maiores módulos JS/TS empacotados no APK:** `LocalStudioApp.tsx` (`2.384` linhas), `floatingOverlay.ts` (`1.962`), `PlaylistsView.tsx` (`1.525`), `lyrics.ts` (`1.106`), `androidBridge.ts` (`994`), `localPlayer.ts` (`867`), `floatingOverlayStyles.ts` (`846`), `monthlyRecap.ts` (`796`), `audioGraph.ts` (`732`), `LyricsPanel.tsx` (`720`).
- **Superfície `@JavascriptInterface` (`SlowCoreJsBridge`):** **`64`** métodos no total — **`53`** travados em `SOURCE_LOCAL` e **`11`** acessíveis também a páginas externas (`SOURCE_WEB`: `saveWavFile`, `saveJsonFile`, `notifyPlaybackState`, `notifyRepeatState`, `notifyPlaybackDetails`, `notifyEffectState`, `loadCustomPresetsJson`, `consumePendingHandoff`, `readTextureBase64`, `saveRadioQueue`, `switchTab`).
- **Lacunas estáticas encontradas logo na auditoria:**
  - `ACTION_AUDIO_BECOMING_NOISY`: **ausente** (`False`).
  - `AudioFocus` (`requestAudioFocus` / `OnAudioFocusChangeListener`): **ausente** (`False`).
  - `StrictMode` em build debug: **ausente** (`False`).
  - `WebView.pauseTimers()` ao minimizar: **ausente** (`False`).
  - `saveWavFile` e `saveJsonFile`: **sem guarda `if (source != SOURCE_LOCAL) return false`** (expostos a `SOURCE_WEB`).

### 2. Composição do APK (`app-debug.apk` · `152,13 MB` / `934` entradas)

| Pasta / Componente no APK | Arquivos | Tamanho comprimido | Tamanho real | Observação |
|---|---:|---:|---:|---|
| `lib/x86_64/` | 7 | `50,92 MB` | `52,39 MB` | Bibliotecas nativas para emulador x86_64 |
| `lib/arm64-v8a/` | 7 | `48,05 MB` | `49,47 MB` | Celulares 64-bit modernos (ex.: `moto g05`) |
| `lib/armeabi-v7a/` | 7 | `41,65 MB` | `42,56 MB` | Celulares 32-bit antigos |
| `<root>` (`classes*.dex` + meta) | 11 | `6,82 MB` | `15,27 MB` | Código Kotlin/Java + dependências |
| `res/` | 829 | `3,34 MB` | `3,64 MB` | Recursos Android + Material/AppCompat |
| `assets/` | 13 | `1,18 MB` | `1,19 MB` | Bundles JS/CSS + texturas CC0 (`rain-*.ogg`) |

**Maiores arquivos em `assets/`:**
- `assets/local-studio/assets/index-*.js`: **`482.442 B` (~471 KB)** (bundle único de Estúdio + Playlists + Letras + Retrospectiva)
- `assets/textures/rain-calm.ogg` + `rain-storm.ogg`: **`564.947 B` (~552 KB)**
- `assets/slowcore-inject.js`: **`143.174 B` (~140 KB)** (injetado nas abas web)
- `assets/local-studio/assets/index-*.css`: **`35.665 B` (~35 KB)**

### 3. Linha de Base Oficial ("ANTES" — `v0.18.0` no `moto g05`, Android 15)

| Métrica medida em aparelho real | Valor medido ("ANTES") | Observação técnica |
|---|---:|---|
| **Abertura fria (Android `am start -W`, 3x)** | `2.979 / 2.047 / 2.103 ms` (**média `2.376 ms`**) | Criação simultânea de **2 `WebView`s** em `onCreate` |
| **Abertura fria até UI WebView útil (3x)** | `4.377 / 3.368 / 3.290 ms` (**média `3.678 ms`**) | Inclui parse/execução de `482 KB` JS |
| **RAM — S1: Abertura limpa em Playlists** | **`166,1 MB`** (`Java 16,4 · Native 21,0 · Gfx 26,7 MB`) | `webviews=2` já instanciadas antes de abrir YouTube |
| **RAM — S2: Tocando música offline (`Slowed`)** | **`174,4 MB`** (`Gfx 39,7 MB`) | CPU ativa tocando: **`54,0%`**; pausado em repouso: **`4,0%`** |
| **Tempo para decodificar 1ª faixa ao dar Play** | **`1.452 ms` (`~1,45 s`)** | A partir da fila em `Todas as músicas` |
| **Tempo de troca manual (`Próxima` sem pré-carga)** | **`9.249 ms` (`~9,25 s`)** | Decodificação + análise BPM/espectro/waveform/LUFS na thread JS |
| **RAM — S3: YouTube (`m.youtube.com`) aberto** | **`246,0 MB`** (`Gfx 73,4 MB`) | Salto de `+71,6 MB` ao carregar site completo; CPU: **`22,0%`** |
| **RAM — S4: Voltou do YouTube → Playlists (5 s repouso)** | **`196,9 MB`** (**`+30,8 MB` retidos**) | **CPU continua em `25,0%`** com YouTube oculto em repouso |
| **Disco interno do app (`du -sh`)** | `files 10M · cache 56M · db 3,5K · prefs 28K` | Pasta `cache/` (`56 MB`) merece auditoria em P2/P5 |
| **Logcat na bateria de base** | `fatals=0 · skippedFrames=3 · chromiumErr=1` | Sem crashes na linha de base |

### 4. Principais gargalos confirmados pelos números (prioridade para P2–P5)
1. **YouTube oculto consumindo CPU e RAM (`S4`):** após visitar a aba YouTube e voltar para Playlists em repouso, a CPU saltou de `4,0%` para **`25,0%`** e `+30,8 MB` ficaram retidos porque o `youtubeWebView` segue ativo em segundo plano.
2. **`2 WebView`s criados na abertura + bundle único de `482 KB`:** atrasa o arranque útil (`~3,7 s`) e consome `166 MB` antes mesmo de o usuário tocar em qualquer música ou aba web.
3. **Troca manual de faixa (`~9,2 s`):** fora da janela dos últimos 30 s do `prepareNext`, apertar **Próxima** ainda bloqueia por ~9 s decodificando/analisando no `moto g05`.
4. **Confiabilidade de áudio Android e segurança da ponte:** ausência de `ACTION_AUDIO_BECOMING_NOISY` e `AudioFocus`, além de `saveWavFile`/`saveJsonFile` ainda acessíveis a `SOURCE_WEB`.
5. **Tamanho do APK universal (`152,13 MB`):** 92% são bibliotecas nativas de 3 ABIs juntas; um *split* para `arm64-v8a` reduz o APK real em mais de 60%.

### 5. Matriz de Regressão do APK (checklist obrigatório em P2–P6)
Toda alteração só é aceita se **todos** os itens abaixo continuarem passando (nos testes automatizados e/ou no `moto g05`):
- **Abertura e navegação:** abertura inicial certa (Playlists quando há músicas; Estúdio se vazio), troca livre entre as 5 abas sem pausar áudio offline e mini tocador sincronizado.
- **Motor offline e fila:** 19 presets + até 2 ambientes + personalizados, Comparar A/B, BPM `÷2`/`×2`, loop música/trecho, `-14 LUFS` (ligar/desligar sem pausa), `prepareNext` sem silêncio, *crossfade*, retomada pausada pós-`force-stop` e exportação `.wav`.
- **Playlists, downloads e descoberta:** criar/editar/excluir playlists, aleatório, seletor nativo sem permissão de armazenamento, download `yt-dlp` com progresso e cancelamento, **Ouvir de novo**, **Lançamentos** RSS, **Rádios guardadas**, **Letra** em camadas (`.lrc` + LRCLIB + cache offline + `+0,5 s`), **Retrospectiva do mês** (`<canvas>` + Galeria + `FileProvider`).
- **Timer, notificação e Bolha:** timer por minutos e *Fim desta música* com tela apagada, controles na notificação (Play/Pause/Próxima/Anterior/Repetir/seekbar), Bolha com 2 ambientes/chuva ao lado de outros apps, Modo SlowCore na Bolha, Modo Estúdio e bloqueio seguro em DRM.
- **Web e isolamento:** YouTube (`m.youtube.com`), YT Music (`music.youtube.com` + Guardar rádio), SoundCloud minimizado em tela apagada, Bandcamp seguro (só velocidade/tom) e isolamento estrito entre `SOURCE_WEB` e `SOURCE_LOCAL`.

---

## Resultados da Etapa P2 (Comparativo `P1 × P2` · `moto g05`)

### 1. Comparativo real antes vs. depois (`measure_p1_baseline.ps1`)

| Métrica | P1 ("ANTES") | P2 ("DEPOIS") | Diferença / Leitura |
|---|---:|---:|---|
| **WebViews criadas na abertura (`S1`)** | **`2`** | **`1`** | `youtubeWebView` só nasce ao abrir aba web |
| **CPU em repouso após voltar do YouTube (`S4`)** | **`25,0%`** | **`3,0%`** | **`-88%` de CPU desperdiçada** em segundo plano |
| **Abertura fria (`am start -W`, 3x)** | `2.979 / 2.047 / 2.103 ms` (média `2.376`) | `4.365* / 2.202 / 2.185 ms` (`*`1ª pós-instalação JIT; aquecida `~2.194 ms`) | Mostra que o peso principal do arranque vem do `localWebView` (`482 KB` JS) → alvo da **Etapa P3** |
| **Abertura até DOM útil (3x)** | `4.377 / 3.368 / 3.290 ms` (média `3.678`) | `6.783* / 3.966 / 3.707 ms` | Mesmo ponto: dividir o bundle JS em **P3** |
| **RAM `S1` (Playlists limpo)** | `166,1 MB` | `174,4 MB` (`160,7 MB` no 2º ensaio) | Variação normal de heap Chromium; criação tardia evita inicialização antecipada do host web |
| **RAM `S4` (pós-YouTube sem pressão)** | `196,9 MB` (`webviews=2`) | `202,5 MB` (`webviews=2`, **suspenso**) | Mantém histórico da aba sem gastar CPU (`3,0%`); sob pressão de RAM descarta sozinho (abaixo) |
| **Troca manual (`Próxima` sem pré-carga)** | `9.249 ms` | `5.391 ms` | Redução observada, ainda na thread JS → alvo direto de **P3** |

### 2. Testes de pico real e estresse (`verify_p2_peak_stress.ps1`)
- **Início *lazy* (`CHECK1`):** `webviews=1` (`160,7 MB`), sem instanciar navegador web.
- **Estresse de 10 trocas rápidas de abas com áudio offline (`CHECK2`):** `youtube → playlists → ytmusic → local → web ...` a cada `400 ms` mantendo áudio offline tocando (`offlineStillPlaying=True`, `0` falhas).
- **Injeção anti-corrida no YouTube (`CHECK3`):** `webviews=2` (`231,0 MB`), sondagem de 42 B confirmada (`__SLOWCORE_ANDROID_INJECTED__ = true`) e botão flutuante montado (`overlayMounted=True`).
- **Pressão real de memória Android (`CHECK4` · `am send-trim-memory ... RUNNING_LOW`):**
  - Áudio offline **continuou tocando sem interrupção** (`offlineSurvived=True`);
  - `youtubeWebView` oculto foi descartado automaticamente (`webviews: 2 → 1`, RAM: **`212,7 → 193,6 MB`**, `-19,1 MB`);
  - Ao reabrir a aba YouTube, o `youtubeWebView` foi recriado limpo (`webviews=2`).
- **Logcat em toda a bateria P2:** `FINAL_FATAL_COUNT=0`.
- **Commits da Etapa P2:** `a399017` (código + `WebTabLifecycleTest`).

---

## Resultados da Etapa P3 (Comparativo `P1 × P2 × P3` · `moto g05`)

### 1. Bundle `local-studio` e tamanho do APK (`P3.3`–`P3.4`)

| Artefato | Antes (`P1` / `P2`) | Depois (`P3`) | Ganho |
|---|---:|---:|---|
| **Bundle entrada `local-studio/index-*.js`** | `482,44 kB` (`486,33 kB` após `P3.2`, monolítico) | **`291,76 kB`** (`74,77 kB` gzip) + `react-vendor` (`141,67 kB`) + **6 chunks lazy** (`~59 kB` carregados só ao abrir: `LyricsPanel`, `lyrics`, `MonthlyRecapCard`, `monthlyRecap`, `PlaylistTrackPickerModal`, `offlineRenderer`) | Parse inicial dividido e painéis secundários fora da abertura |
| **APK Universal padrão (`assembleDebug`, CI intacto)** | `152,13 MB` | `153,18 MB` (`160.621.866 B`) | Caminho `app-debug.apk` do CI 100% preservado |
| **APK enxuto local (`-PabiFilter=arm64-v8a`)** | — | **`59,57 MB`** (`62.467.920 B`) | **`-61,1%`** no aparelho real (`arm64-v8a`) |

### 2. Comparativo real no `moto g05` (`measure_p1_baseline.ps1`)

| Métrica | `P1` ("ANTES") | `P2` | `P3` ("DEPOIS") | Leitura técnica |
|---|---:|---:|---:|---|
| **CPU tocando música offline (`S2`, aba Estúdio)** | **`54,0%`** | `—` | **`22,0%`** (`34,0%` no ensaio de estresse com Reverb + Letra) | **`-59%`** vs P1 ao eliminar re-renders 8,3×/s na árvore inteira |
| **CPU tocando offline na aba `Playlists` (`P3`)** | `—` | `—` | **`12,0%`** | **`-78%`** vs `P1` (`54%`) com cadência `500 ms` + `0` re-renders |
| **RAM `S3` (YouTube aberto)** | `246,0 MB` | `—` | **`221,8 MB`** | `-24,2 MB` em relação à linha de base |
| **CPU em repouso pós-YouTube (`S4`)** | `25,0%` | `3,0%` | **`4,0%`** | Ganho da P2 preservado |
| **Abertura fria (`am start -W`, 3x)** | média `2.376 ms` | `4.365* / 2.202 / 2.185 ms` | `3.869* / 2.442 / 2.211 ms` | `*`1ª corrida pós-instalação JIT; aquecida `~2,21 s` |
| **Abertura até DOM útil (3x)** | média `3.678 ms` | `6.783* / 3.966 / 3.707 ms` | `6.099* / 4.049 / 3.870 ms` | Custo restante dominado pela inicialização única do Chromium WebView + JS core |
| **1ª decodificação ao dar Play** | `1.452 ms` | `—` | `1.523 ms` | Depende da faixa real selecionada + decoder nativo |
| **Troca manual (`Próxima` sem pré-carga nem cache)** | `9.249 ms` | `5.391 ms` | `15.717 ms` *(faixa longa sem cache prévio)* | Varia conforme duração/codec da 2ª faixa da fila na análise inicial de BPM/espectro/LUFS; toques seguintes usam `trackAnalysisCache` |

### 3. Testes de pico real e estresse da P3 (`verify_p3_peak_stress.ps1`)
- **Chunks *lazy* offline via `WebViewAssetLoader` (`CHECK1`):** `Retrospectiva` (`MonthlyRecapCard`) e `Letra` (`LyricsPanel`) abriram sob demanda no aparelho com **`recapLoaded=True`**, **`lyricsLoaded=True`** e `0` alertas/erros.
- **CPU tocando em `Playlists` vs `Estúdio` (`CHECK2`):** com `slowed-reverb` ativo, a CPU caiu de **`34,0%`** no Estúdio para **`12,0%`** ao voltar para `Playlists`, mantendo `stillPlayingInPlaylists=True`.
- **Rajada de 6 `Próxima` rápidas (250 ms) + 6 `seek` rápidos com Reverb (`CHECK3`):** `switched=True`, `alerts=0`, `playingAfterBurst=True`, `playingAfterSeeks=True`, RAM estável (`191,5 MB → 194,0 MB`).
- **Logcat (`CHECK4`):** `fatals=0`, `chunkImportErrors=0`.
- **Commits da Etapa P3:** `a8f1614` (`P3.1`), `b2cdaf9` (`P3.2`), `b5db0d5` (`P3.3`), `2591b5a` (`P3.4`).

---

## Resultados da Etapa P4 (Refatoração Estrutural + Anti-Regressão no `moto g05`)

### 1. Enxugamento dos monólitos e módulos extraídos (`P3 → P4`)

| Arquivo original | Antes (`P3`, `2591b5a`) | Depois (`P4`) | Redução | Módulos extraídos / unificados |
|---|---:|---:|---:|---|
| [`MainActivity.kt`](../apps/android/app/src/main/java/com/slowcore/studio/MainActivity.kt) | `1.784` linhas | **`1.100` linhas** | **`-684`** (`-38%`) | [`SlowCoreJsBridge.kt`](../apps/android/app/src/main/java/com/slowcore/studio/SlowCoreJsBridge.kt) (`64` `@JavascriptInterface` intactos), [`MainActivityDialogs.kt`](../apps/android/app/src/main/java/com/slowcore/studio/MainActivityDialogs.kt) |
| [`PersonalPlaylistManager.kt`](../apps/android/core/services/src/main/java/com/slowcore/studio/playlist/PersonalPlaylistManager.kt) | `1.103` linhas | **`941` linhas** | **`-162`** (`-15%`) | [`YouTubeDownloadMetadata.kt`](../apps/android/core/data/src/main/java/com/slowcore/studio/playlist/YouTubeDownloadMetadata.kt) |
| [`FloatingBubbleService.kt`](../apps/android/core/effects/src/main/java/com/slowcore/studio/bubble/FloatingBubbleService.kt) | `1.390` linhas | **`1.326` linhas** | **`-64`** | [`BubblePanelViews.kt`](../apps/android/core/effects/src/main/java/com/slowcore/studio/bubble/BubblePanelViews.kt) |
| [`LocalStudioApp.tsx`](../apps/extension/src/local-studio/LocalStudioApp.tsx) | `2.426` linhas | **`2.283` linhas** | **`-143`** | [`localStudioHelpers.ts`](../apps/extension/src/local-studio/localStudioHelpers.ts) (`159` linhas), [`textFormat.ts`](../apps/extension/src/shared/textFormat.ts) (`62` linhas) |
| [`PlaylistsView.tsx`](../apps/extension/src/local-studio/components/PlaylistsView.tsx) | `1.452` linhas | **`1.195` linhas** | **`-257`** (`-18%`) | [`PlaylistCover.tsx`](../apps/extension/src/local-studio/components/PlaylistCover.tsx) (`81` linhas), [`PlaylistFormModal.tsx`](../apps/extension/src/local-studio/components/PlaylistFormModal.tsx) (`215` linhas) |

- **Padronização JSON Kotlin (`P4.1`):** os 7 repositórios JSON locais passaram a compartilhar os helpers atômicos e seguros de [`SafeJsonFile.kt`](../apps/android/core/data/src/main/java/com/slowcore/studio/playlist/SafeJsonFile.kt).
- **Bundle Android preservado (`P4.3`):** `index-*.js` em `292,23 kB` (`react-vendor` `141,67 kB`) com todos os **6 chunks *lazy*** separados (`offlineRenderer` `1,10 kB`, `PlaylistTrackPickerModal` `5,08 kB`, `MonthlyRecapCard` `10,81 kB`, `monthlyRecap` `11,56 kB`, `lyrics` `15,29 kB`, `LyricsPanel` `15,42 kB`).
- **APKs compilados em `P4.4`:** Universal padrão `152,15 MB` (`159.544.293 B`); `arm64-v8a` enxuto `59,58 MB` (`62.472.852 B`).
- **Suíte automatizada verde:** **`473`** testes JS/TS (`69` em `@slowcore/audio-presets`, `395` em `@slowcore/extension`, `9` em `@slowcore/studio-frontend`) + **`163`** testes unitários Kotlin (`40` suítes, `0` falhas, `0` ignorados).

### 2. Bateria real anti-regressão no `moto g05` (`P4.4`)

| Verificação executada no aparelho (`ZF5252RSXK`, Android 15) | Resultado observado após `P4` | Status |
|---|---|---|
| **Medição base (`measure_p1_baseline.ps1`) — Abertura / RAM / CPU** | `S1` limpo `150,1 MB` (`webviews=1`), `S2` tocando offline `156,3 MB` com **CPU `13,0%`**, `S3` YouTube `151,7 MB` (`webviews=2`, CPU `6,0%`), `S4` retorno p/ Playlists `136,9 MB` com **CPU `4,0%`**, `1ª decodificação 1.530 ms`, abertura aquecida `am start -W` `2.429 / 2.155 ms` (DOM útil `5.107 / 3.641 / 3.354 ms`), `fatals=0` | Aprovado |
| **Estresse P2 (`verify_p2_peak_stress.ps1`) — Ciclo de abas & pressão Android** | `CHECK1`: `webviews=1` (`128,4 MB`); `CHECK2`: 10 trocas rápidas de abas com **`offlineStillPlaying=True`**; `CHECK3`: injeção YouTube + **`overlayMounted=True`** (`155,7 MB`); `CHECK4`: `RUNNING_LOW` manteve **`offlineSurvived=True`**, descartou `youtubeWebView` oculto (`webviews: 2 → 1`) e recriou limpo (`webviews=2`); **`FINAL_FATAL_COUNT=0`** | Aprovado |
| **Estresse P3 (`verify_p3_peak_stress.ps1`) — Chunks *lazy* & rajada** | `CHECK1`: `recapLoaded=True`, `lyricsLoaded=True`, `0` alertas; `CHECK2`: `studioCpuPct=12,0%`, `playlistsCpuPct=13,0%`, `stillPlayingInPlaylists=True`; `CHECK3`: 6 `next()` + 6 `seek()` rápidos com Reverb (`switched=True`, `alerts=0`, `playingAfterBurst=True`, `playingAfterSeeks=True`, RAM `126,0 → 129,3 MB`); `CHECK4`: `fatals=0`, `chunkImportErrors=0` | Aprovado |

- **Commits da Etapa P4:** `d6a43d9` (`P4.1`), `6fb5029` (`P4.2`), `e046d1f` (`P4.3`), `ce997fa` (`P4.4`).

---

## Resultados da Etapa P5 (Estabilidade, Segurança e Estresse Real no `moto g05`)

### 1. Lacunas fechadas e métricas de build/testes (`P5.1`–`P5.4`)
- **Isolamento da ponte JS ↔ Kotlin:** `saveWavFile` e `saveJsonFile` passaram a bloquear `SOURCE_WEB`, reduzindo os métodos gravadores expostos a páginas externas e protegendo downloads/exportações apenas para o `localWebView`.
- **Auditoria do `cache/` (`58 MB`) no aparelho:** confirmado no `moto g05` que `58 MB` é cache normal do Chromium `WebView`, `684 KB` é `cache/shares` (limitado a 5 PNGs) e `27 KB` é `Crash Reports`; sem vazamento em disco.
- **APKs compilados em `P5.4`:** Universal padrão `152,17 MB` (`159.558.065 B`); `arm64-v8a` enxuto **`59,59 MB`** (`62.486.624 B`).
- **Suíte automatizada verde:** **`476`** testes JS/TS (`69` em `@slowcore/audio-presets`, `398` em `@slowcore/extension`, `9` em `@slowcore/studio-frontend`) + **`175`** testes unitários Kotlin (`42` suítes, `0` falhas, `0` ignorados).

### 2. Bateria real de estabilidade e anti-regressão no `moto g05` (`ZF5252RSXK`, Android 15)

| Verificação executada no aparelho | Resultado observado após `P5` | Status |
|---|---|---|
| **`verify_p5_stability.ps1` — Foco de áudio, receptor e `setDuck`** | `hasAudioFocus=True` (`gain: GAIN` sob `MediaPlaybackService` em `dumpsys audio`), `hasNoisyReceiver=True` (`AUDIO_BECOMING_NOISY` registrado em `dumpsys activity broadcasts`), `duckDown=True`, `playingWhileDucked=True`, `duckUp=True` | Aprovado |
| **`verify_p5_stability.ps1` — Estresse anti-estalo ao vivo (`P5.2`)** | Alternância rápida A/B, troca `nightcore ↔ slowed-reverb`, 4 `seekTo` + `pause/play` com **`playing=True`** e **`alerts=0`** | Aprovado |
| **`verify_p5_stability.ps1` — Validação de payload & trava `SOURCE_WEB` (`P5.3`)** | No `localWebView`: `badWavRejected=True`, `fakePngAsWavRejected=True`, `blankJsonRejected=True`. Na aba `m.youtube.com`: `injected=True`, **`wavBlocked=True`**, **`jsonBlocked=True`** | Aprovado |
| **`verify_p5_stability.ps1` — *Process death* & `StrictMode` (`P5.3`)** | Após `am force-stop` e reabertura: `pidAlive=True`, `webviews=1`, `domAlive=True`; `logcat -d`: **`fatals=0`**, **`strictModeAppViolations=0`** (e `0` linhas de `StrictMode` no log) | Aprovado |
| **Estresse P2 (`verify_p2_peak_stress.ps1`)** | `CHECK1`: `webviews=1` (`164,5 MB`); `CHECK2`: 10 trocas rápidas de abas com **`offlineStillPlaying=True`**; `CHECK3`: `webviews=2` (`234,2 MB`), `injected=True`, `overlayMounted=True`; `CHECK4`: `RUNNING_LOW` manteve `offlineSurvived=True`, descartou `youtubeWebView` (`2 → 1`, `214,4 → 199,4 MB`) e recriou limpo (`2`); `FINAL_FATAL_COUNT=0` | Aprovado |
| **Estresse P3 (`verify_p3_peak_stress.ps1`)** | `CHECK1`: `recapLoaded=True`, `lyricsLoaded=True`, `0` alertas; `CHECK2`: `studioCpuPct=25,0%`, `playlistsCpuPct=13,0%`, `stillPlayingInPlaylists=True`; `CHECK3`: 6 `next()` + 6 `seek()` rápidos com Reverb (`switched=True`, `alerts=0`, `playingAfterBurst=True`, `playingAfterSeeks=True`, RAM `194,9 → 192,2 MB`); `CHECK4`: `fatals=0`, `chunkImportErrors=0` | Aprovado |

- **Commits da Etapa P5:** `ce19c81` (`P5.1`), `d109161` (`P5.2`), `27460a1` (`P5.3`), `e154f9e` (`P5.4`).

---

## Resultados Finais — Comparativo Oficial `Antes (P1) × Depois (P6)` (`moto g05`, Android 15)

> Consolidado após todos os ajustes de `P2`–`P5`, medido em aparelho real (`ZF5252RSXK`) na micro-etapa **P6.1** e documentado na [ADR 012](decisoes/012-otimizacao-refatoracao-e-estabilidade-apk.md).

### 1. Comparativo direto `Antes (P1) × Depois (P6)`

| Métrica / Aspecto | Antes (`P1`, `v0.18.0`) | Depois (`P6`, `moto g05`) | Saldo / Leitura |
|---|---:|---:|---|
| **`WebView`s criadas na abertura (`S1`)** | **`2`** | **`1`** | `youtubeWebView` só nasce ao abrir aba web |
| **CPU tocando offline — Estúdio (`S2`)** | **`54,0%`** | **`25,0%`** | **`-53,7%`** com isolamento de ticks + `AudioGraph` cacheado |
| **CPU tocando offline — aba Playlists** | `—` *(ref. `54,0%`)* | **`13,0%–14,0%`** | **`-74%` a `-76%`** vs `P1` (`500 ms` + `0` re-renders) |
| **CPU em repouso pós-YouTube (`S4`)** | **`25,0%`** | **`3,0%`** | **`-88,0%`** com suspensão + `onPause()` do WebView oculto |
| **RAM com YouTube aberto (`S3`)** | **`246,0 MB`** | **`226,1–227,8 MB`** | **`-18,2` a `-19,9 MB`**; sob `RUNNING_LOW` descarta `youtubeWebView` (`2 → 1`) sem pausar áudio offline |
| **Bundle entrada `local-studio/index-*.js`** | `482,44 kB` *(monolítico)* | **`294,82 kB`** + `react-vendor` (`141,67 kB`) + **6 chunks *lazy*** | Parse inicial dividido (`LyricsPanel`, `lyrics`, `MonthlyRecapCard`, `monthlyRecap`, `PlaylistTrackPickerModal`, `offlineRenderer`) |
| **APK (`arm64-v8a` local via `-PabiFilter`)** | `152,13 MB` *(universal único)* | **`59,59 MB`** *(CI universal `152,17 MB` mantido)* | **`-60,8%`** para instalação local em aparelhos 64-bit |
| **Monólitos refatorados (`P4`)** | `8.155` linhas nos 5 arquivos | **`6.845` linhas** (**`-1.310`**, `-16%`) | Divididos em módulos coesos + `SafeJsonFile` unificado nos 7 repositórios JSON |
| **Áudio Android (`BECOMING_NOISY` / `AudioFocus`)** | Ausentes | **Ativos + *duck* suave (`25%`)** | Pausa ao desconectar fone, pausa/retoma em foco transitório sem auto-conflito com `SOURCE_WEB` |
| **Transições ao vivo (`-14 LUFS`, A/B, *seek*)** | Degrau instantâneo / corte seco | **Rampas `15–30 ms` + micro-fades `12–15 ms`** | Exportação WAV offline em `OfflineAudioContext` mantida exata |
| **Segurança da ponte (`@JavascriptInterface`)** | `saveWavFile`/`saveJsonFile` expostos a `SOURCE_WEB` | **Travados em `SOURCE_LOCAL`** + validação `RIFF....WAVE` / JSON | Confirmado bloqueado (`True`) dentro da página `m.youtube.com` |
| **Suíte automatizada & saúde em execução** | `fatals=0` (`chromiumErr=1`) | **`651` testes verdes** (`476` JS/TS + `175` Kotlin) · **`fatals=0` · `StrictMode=0` · `chunkImportErrors=0`** | Zero regressões funcionais e zero violações no `logcat` |

### 2. Fechamento da Matriz de Regressão do APK (`P6.1`)

| Bloco da Matriz P1 | Evidência verificada pós-P5 | Status |
|---|---|---|
| **Abertura e navegação** (Playlists/Estúdio inteligente, 5 abas sem pausar áudio offline, `onSaveInstanceState`) | `verify_p2_peak_stress` (10 trocas rápidas mantendo offline tocando), `measure_p1_baseline` (`webviews=1` no boot), revisão `MainActivity.kt` | Aprovado |
| **Motor offline e fila** (presets + **2 ambientes**, A/B, `-14 LUFS`, `prepareNext`, *crossfade*, Repetir, **retomada pausada pós-`force-stop`**, `.wav`) | `verify_p6_full_matrix` (`MATRIX1` + `MATRIX3`), `verify_p3_peak_stress` (6 `next()` + 6 `seek()`), `verify_p5_stability` (`CHECK2`), `localPlayer.test.ts` + `audioGraph.test.ts` | Aprovado |
| **Playlists, descoberta, Letra e Retrospectiva** (criar/editar/excluir, chunks *lazy*, `.canvas`, proteção `SOURCE_LOCAL`) | `PlaylistsView.test.tsx`, `verify_p3_peak_stress` (`CHECK1`: `recapLoaded=True`, `lyricsLoaded=True`, `0` alertas), `StorageHygieneTest.kt` | Aprovado |
| **Timer, notificação e Bolha** (Timer para dormir, `MediaPlaybackService`, `BECOMING_NOISY`, `AudioFocus` + `setDuck`) | `verify_p6_full_matrix` (`MATRIX2`), `verify_p5_stability` (`CHECK1`), `AudioFocusPolicyTest.kt`, `SleepTimerStateTest.kt` | Aprovado |
| **Web e isolamento** (`m.youtube.com`, `music.youtube.com`, aba Web `soundcloud.com`, bloqueio `saveWavFile`/`saveJsonFile` em `SOURCE_WEB`) | `verify_p6_full_matrix` (`MATRIX4`), `verify_p5_stability` (`CHECK4`), `LocalWavSaverTest.kt` | Aprovado |

---

## Fechamento da Pendência B — Revisão de Qualidade Funcional e Polimento UX (`B1`–`B4`)

> Executada em 4 micro-etapas incrementais com testes unitários, validação real no aparelho (`moto g05`, `ZF5252RSXK`, Android 15) e bateria anti-regressão `P5`/`P6`.

| Micro-etapa | Escopo entregue | Commit / Evidência | Status |
|---|---|---|---|
| **B1 — Precisão da busca de letras (PT-BR e remixes)** | Limpeza ampliada de títulos BR/remixes/canais em `lyrics.ts`; `hasSpeedVariantTag` + `extractPrimaryArtistName` + `ignoreDurationPenalty`; cascata de busca em `LyricsPanel.tsx` preservando pista do artista e `useDurationRatio` automático | `611aff4` (`lyrics.test.ts` + `LyricsPanel.test.tsx`) | Concluída |
| **B2 — Auto-BPM multi-banda e *headroom* `-14 LUFS`** | Análise dual-banda (`<= 180 Hz` + `180–3600 Hz`) com desambiguação simétrica `0.5×`/`2×` em `bpmEstimator.ts`; teto de *headroom* `-1 dBFS` via `measureLoudnessAndPeak` (`rainTextures.ts` → `trackAnalysisCache.ts` → `localPlayer.ts` → `LocalStudioApp.tsx`) | `41cfa2a` (`bpmEstimator.test.ts`, `rainTextures.test.ts`, `localPlayer.test.ts`) | Concluída |
| **B3 — Polimento UX Mobile** | `windowSoftInputMode="adjustResize\|stateHidden"` + `focusin` `scrollIntoView` (ignorando sliders); barra Web em `HorizontalScrollView` + largura adaptativa da Bolha (`BubbleSnap.panelWidthDp` até `336 dp`); *sliders* táteis `22 × 22 px` (`@media (pointer: coarse)`) | `c1cbc53` (`BubbleEffectStateTest.kt` + `LocalStudioApp.test.tsx`) | Concluída |
| **B4 — Validação real no `moto g05` & anti-regressão** | **663 testes verdes** (`487` JS/TS + `176` Kotlin); `verify_pendencia_b.ps1` (`normPressed=True`, `bpmValue=111`, `coarse=True`, `sliderHeight=8`, `lyricsPanelMounted=True`, `imeOpened=True visible=True`, `font_scale 1.35` com `scrollWidth=411 / innerWidth=411`, `hScroll=True`, restaurado para `1.0`); `verify_p5_stability.ps1` e `verify_p6_full_matrix.ps1` aprovados (`fatals=0`, `StrictMode=0`, `alerts=0`) | Validado no aparelho + registrado aqui | Concluída |

---

## Fechamento da Pendência C — Portabilidade e Backup Local Completo (`C1`–`C4`)

> Executada em 4 micro-etapas incrementais com **675 testes automatizados verdes** (`492` JS/TS + `183` Kotlin), validação real no `moto g05` (`ZF5252RSXK`, Android 15) e bateria anti-regressão `P5`/`P6`.

| Micro-etapa | Escopo entregue | Commit / Evidência | Status |
|---|---|---|---|
| **C1 — Motor `LocalBackupArchive.kt` & helpers dos stores** | Exportação/inspeção (`schemaVersion = 1`, teto `8 MB`, zero cookies/áudios) + restauração `MERGE` (idempotente com remapeamento de IDs via `videoId`/`contentHash`) e `REPLACE`; helpers seguros em `LyricsStore`, `PlaylistCollectionStore`, `PlayHistoryStore`, `SavedRadioStore` | `9a93447` (`LocalBackupArchiveTest.kt`) | Concluída |
| **C2 — Ponte nativa, SAF e compartilhamento travados em `SOURCE_LOCAL`** | `saveBackupJsonText`, `prepareShareJsonFile`/`shareJsonText`, `readBoundedUtf8` em `LocalWavSaver`; seletor SAF `OpenDocument` em `MainActivity`; 6 métodos em `SlowCoreJsBridge` bloqueados em `SOURCE_WEB` | `d240ab5` (`LocalWavSaverTest.kt`, `LocalBackupArchiveTest.kt`) | Concluída |
| **C3 — Painel *lazy* `BackupPanel.tsx` & sincronização** | `BackupPanel` (`10,15 kB` em chunk *lazy* separado), *parsers* defensivos em `androidBridge.ts`, botão **Backup** em `PlaylistsView.tsx` e recarga imediata de presets/`-14 LUFS`/*crossfade* em `LocalStudioApp.tsx` | `8f4cb6f` (`BackupPanel.test.tsx`, `androidBridge.test.ts`) | Concluída |
| **C4 — Validação real no `moto g05` & anti-regressão** | `verify_pendencia_c.ps1`: painel *lazy* (`mounted=True`, `alerts=0`), exportação real em `Downloads` (`slowcore-backup-2026-12-14.json`, `18.779` chars, `validSchema=True`, `hasSecrets=False`), rejeição de JSON corrompido + `MERGE` idempotente, bloqueio de todos os 6 métodos em `m.youtube.com` (`SOURCE_WEB`), e `verify_p5_stability.ps1` + `verify_p6_full_matrix.ps1` aprovados (`fatals=0`, `StrictMode=0`) | Validado no aparelho + registrado aqui | Concluída |

---

## Próximos passos opcionais
- **Pendência A — Release e Tag no GitHub:** **concluída** (`v0.5.0-android`–`v0.11.0-bolha-ambientes` + `v0.18.0-android-otimizado`).
- **Pendência B — Revisão de qualidade funcional e polimento UX:** **concluída** (`B1`–`B4`, `611aff4`–`c1cbc53` + validação real no `moto g05`, publicada na Release `v0.19.0-qualidade-ux`).
- **Pendência C — Portabilidade e Backup Local Completo:** **concluída** (`C1`–`C4`, `9a93447`–`8f4cb6f` + validação real no `moto g05`).
- **Pendência D — Envio de playlists e músicas entre Desktop e APK (planejada):**
  1. **Pacote de arquivo `.zip` (músicas + `slowcore-backup.json`):** exportar/importar uma playlist inteira ou a biblioteca entre PC e celular sem nuvem e sem duplicar faixas já presentes (via *hash* SHA-256).
  2. **Sincronização direta pelo Wi-Fi local (Estúdio Desktop V3 `FastAPI` ↔ APK):** transferência direta na rede de casa com QR Code / PIN temporário (incluindo faixas já processadas/reimaginadas na GPU RTX 3060).
  3. **Playlists unificadas no Estúdio Desktop V3:** levar a tela e o catálogo de Playlists para o Estúdio V3 para gerenciar e ouvir as mesmas listas nos dois lados.
