# ADR 012 — Otimização, refatoração estrutural e estabilidade do APK

**Status:** Aceita  
**Data:** 2026-12-14  
**Complementa:** [ADR 005](005-android-caminho-c-bolha-audioeffect.md), [ADR 010](010-descoberta-offline-radio-rss-e-filas-guardadas.md) e [ADR 011](011-som-continuo-volume-retomada-timer-letras-e-retrospectiva.md)  
**Plano:** [`docs/plano-otimizacao-apk.md`](../plano-otimizacao-apk.md), Etapas P1–P6

---

## Contexto

Após concluir todas as funcionalidades das Fases 5–14 no aplicativo Android, a auditoria inicial no aparelho real (`moto g05`, Android 15) revelou cinco gargalos estruturais e de confiabilidade:
1. O `youtubeWebView` nascia antecipadamente na abertura (`2 WebView`s) e permanecia consumindo `~25%` de CPU ao voltar para a aba Playlists;
2. O bundle de entrada do Estúdio Local era único (`482,44 kB`) e cada tick de `currentTime` (`8,3×/s`) re-renderizava árvores React inteiras, elevando a CPU tocando offline para `~54%`;
3. Cinco arquivos monolíticos em Kotlin e TypeScript acumulavam responsabilidades mistas e duplicação de persistência/formatação;
4. Faltavam `ACTION_AUDIO_BECOMING_NOISY`, gerenciamento de `AudioFocus`, rampa ao vivo em trocas de DSP/`-14 LUFS` e travas `SOURCE_LOCAL` em `saveWavFile`/`saveJsonFile`;
5. O APK universal único (`152,13 MB`) embalava 3 ABIs juntas mesmo quando instalado localmente em aparelhos `arm64-v8a`.

---

## Decisões

### 1. Ciclo de vida tardio (*lazy*) e suspensão do navegador interno (`P2`)
- `youtubeWebView` em [`MainActivity.kt`](../../apps/android/app/src/main/java/com/slowcore/studio/MainActivity.kt) passou a ser criado somente ao abrir YouTube, YouTube Music ou Web, governado por políticas puras testadas em [`WebTabLifecycle.kt`](../../apps/android/core/data/src/main/java/com/slowcore/studio/WebTabLifecycle.kt).
- Ao voltar para Playlists/Arquivo Local sem áudio web ativo, o `youtubeWebView` entra em `onPause()`; sob pressão de memória (`onTrimMemory(RUNNING_LOW)`), o navegador oculto é descartado automaticamente e recriado limpo quando o usuário retorna à aba.
- `onRenderProcessGone` recupera os dois `WebView`s sem derrubar o app, e `WebInjectionProbeGuard` executa sondagem leve de `42 B` antes de injetar `slowcore-inject.js` (`~143 kB`).

### 2. Motor de áudio offline leve, ticks isolados e *code-splitting* (`P3`)
- [`impulseResponse.ts`](../../apps/extension/src/audio/impulseResponse.ts) reutiliza *Impulse Responses* por `BaseAudioContext` via `WeakMap`; [`localPlayer.ts`](../../apps/extension/src/local-studio/localPlayer.ts) reutiliza o `AudioContext` de decodificação, lê `file.arrayBuffer()` uma única vez (extraindo letra embutida antes de decodificar) e cancela carregamentos obsoletos via `AbortController`.
- [`playerProgressStore.ts`](../../apps/extension/src/local-studio/playerProgressStore.ts) (`useSyncExternalStore`) isola ticks de `currentTime` em `LiveWaveformView` e `LiveLyricsPanel`, com cadência adaptativa de `120 ms` (Estúdio visível / janela de *crossfade*) vs. `500 ms` (Playlists / segundo plano) e `React.memo` em `PlaylistsView`.
- [`LazyPanelBoundary.tsx`](../../apps/extension/src/local-studio/components/LazyPanelBoundary.tsx) separa painéis pesados sob demanda (`LyricsPanel`, `lyrics`, `MonthlyRecapCard`, `monthlyRecap`, `PlaylistTrackPickerModal`, `offlineRenderer`) mais chunk `react-vendor`.
- [`build.gradle.kts`](../../apps/android/app/build.gradle.kts) ganhou a propriedade opcional `-PabiFilter` (gerando APK `arm64-v8a` enxuto de `~59,6 MB` sem alterar o APK universal padrão usado pelo CI).

### 3. Modularização estrutural mantendo contratos (`P4`)
- [`SafeJsonFile.kt`](../../apps/android/core/data/src/main/java/com/slowcore/studio/playlist/SafeJsonFile.kt) centralizou leitura, escrita atômica (`.bak`), remoção e *parsing* JSON dos 7 repositórios Kotlin.
- Os cinco maiores monólitos foram divididos em módulos coesos sem alterar os `64` métodos `@JavascriptInterface`: [`SlowCoreJsBridge.kt`](../../apps/android/app/src/main/java/com/slowcore/studio/SlowCoreJsBridge.kt), [`MainActivityDialogs.kt`](../../apps/android/app/src/main/java/com/slowcore/studio/MainActivityDialogs.kt), [`YouTubeDownloadMetadata.kt`](../../apps/android/core/data/src/main/java/com/slowcore/studio/playlist/YouTubeDownloadMetadata.kt), [`BubblePanelViews.kt`](../../apps/android/core/effects/src/main/java/com/slowcore/studio/bubble/BubblePanelViews.kt), [`textFormat.ts`](../../apps/extension/src/shared/textFormat.ts) (livre de React/DOM para preservar chunks *lazy*), [`localStudioHelpers.ts`](../../apps/extension/src/local-studio/localStudioHelpers.ts), [`PlaylistCover.tsx`](../../apps/extension/src/local-studio/components/PlaylistCover.tsx) e [`PlaylistFormModal.tsx`](../../apps/extension/src/local-studio/components/PlaylistFormModal.tsx).

### 4. Confiabilidade de áudio Android e transições sem estalos (`P5.1`–`P5.2`)
- [`AudioFocusPolicy.kt`](../../apps/android/app/src/main/java/com/slowcore/studio/AudioFocusPolicy.kt) + [`MediaPlaybackService.kt`](../../apps/android/app/src/main/java/com/slowcore/studio/MediaPlaybackService.kt) tratam `ACTION_AUDIO_BECOMING_NOISY` (pausa imediata sem retomada automática) e `AudioFocus` (`LOSS`, `LOSS_TRANSIENT`, `LOSS_TRANSIENT_CAN_DUCK` com `setDuck` suave em `duckGain`).
- **Isolamento WebView:** o gerenciamento de `AudioFocus` nativo atua exclusivamente em `SOURCE_LOCAL`, evitando competir com o `AudioFocusDelegate` interno do Chromium nas abas YouTube/Web.
- [`audioGraph.ts`](../../apps/extension/src/audio/audioGraph.ts) aplica rampa `setTargetAtTime` (`15 ms`) em alterações ao vivo preservando `setValueAtTime` instantâneo em `OfflineAudioContext` (exportação WAV exata); [`localPlayer.ts`](../../apps/extension/src/local-studio/localPlayer.ts) corrigiu o degrau de `syncInputGain` (`-14 LUFS` / A/B) e aplicou micro-fades de `12–15 ms` em `play()`, `pause()` e `seek()`.

### 5. Segurança da ponte, higiene de disco e `StrictMode` debug (`P5.3`)
- [`SlowCoreJsBridge.kt`](../../apps/android/app/src/main/java/com/slowcore/studio/SlowCoreJsBridge.kt) travou `saveWavFile` e `saveJsonFile` em `SOURCE_LOCAL` e protegeu chamadas de UI/JS com `runOnUiIfAlive`.
- [`LocalWavSaver.kt`](../../apps/android/app/src/main/java/com/slowcore/studio/LocalWavSaver.kt) passou a validar cabeçalho `RIFF....WAVE` (máx. `128 MB`) e payload JSON não vazio (máx. `2 MB`).
- [`StorageHygiene.kt`](../../apps/android/core/data/src/main/java/com/slowcore/studio/storage/StorageHygiene.kt) limpa pastas/arquivos `tmp_*` órfãos (>10 min) e exige espaço livre mínimo antes de baixar (`50 MB`) ou importar (`20 MB`).
- [`MainActivity.kt`](../../apps/android/app/src/main/java/com/slowcore/studio/MainActivity.kt) salva/restaura aba ativa e URL web em `onSaveInstanceState` e ativa `StrictMode` (`penaltyLog`) apenas em builds debug.

---

## Consequências e verificação

- **Qualidade contínua:** **`651` testes automatizados** verdes (`476` JS/TS + `175` Kotlin em `42` suítes) e `fatals=0`, `chunkImportErrors=0` e `StrictMode=0` na bateria final no `moto g05`.
- **Ganhos mensuráveis:** CPU tocando offline caiu de `54%` para `25%` no Estúdio (`12%–14%` em Playlists), CPU ociosa pós-YouTube caiu de `25%` para `3%` (`-88%`), e o build local opcional `arm64-v8a` caiu de `152,13 MB` para `59,59 MB` (`-60,8%`).
