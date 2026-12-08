# Plano Técnico — Fase 5: SlowCore Studio Android (Caminho C, 100% Sem Root)

Documento de referência executável para evoluir o aplicativo Android nativo (`apps/android/`) e sua ponte WebView (`apps/extension/src/android/`) pelo **Caminho C** decidido em sessão, seguindo integralmente os tokens e wireframes de interface da **Seção 6** de [`docs/design.md`](design.md):
- **Etapa 5A — SlowCore Android Super-Player (*Slowed + Reverb* e *Nightcore* completos):** atalho **Compartilhar → SlowCore Studio** (`ACTION_SEND`) a partir dos apps oficiais do YouTube, YouTube Music, SoundCloud e Bandcamp, suporte expandido de players web abertos no APK, controles de tela bloqueada (`MediaSessionCompat`) e fila/playlist offline na aba **Arquivo Local**.
- **Etapa 5B — Bolha Flutuante estilo *Auto Clicker* (`SYSTEM_ALERT_WINDOW`) + `AudioEffect` Nativo:** botão flutuante sobre outros aplicativos (YouTube oficial, Spotify, Deezer, etc.) aplicando **Reverb, Graves, EQ, Lo-Fi e Limiter** usando as APIs oficiais de áudio do Android, **sem root e sem quebrar DRM**.

---

## 1. Contexto e Decisão Arquitetural (Por que Caminho C e por que SEM Root)

Pesquisas em projetos open-source reais do ecossistema Android (**Wavelet**, **RootlessJamesDSP**, **Poweramp Equalizer**, **KLILAX**, **hidara**) e na documentação oficial do Android esclarecem exatamente o que é possível fazer de fora de outros apps:

1. **Por que a Bolha Flutuante sozinha não faz *Slowed* / *Nightcore* em apps de terceiros:**
   - A API `MediaController.setPlaybackSpeed()` só funciona dentro do aplicativo dono do player; nenhum app externo pode forçar o app oficial do Spotify ou YouTube a alterar velocidade ou desligar a preservação de tom (*efeito fita*).
   - Capturar o áudio interno do celular (`AudioPlaybackCapture`, Android 10+) chega em tempo real (`1.0x`): é fisicamente impossível acelerar áudio ao vivo (os próximos segundos ainda não tocaram) e desacelerar acumula atraso crescente até travar. Além disso, o Spotify oficial bloqueia `AudioPlaybackCapture` retornando silêncio, e o Android não silencia o app original automaticamente (gerando risco de áudio duplicado em algumas ROMs).
   - Navegadores Android que instalam extensões `.crx` (**Lemur**, **Quetta**, **Mises**, **Edge Canary**) também não implementam de forma confiável `chrome.tabCapture` e `chrome.offscreen` no Chromium móvel.
2. **Por que fazer *root* também não resolve a velocidade real e não compensa:**
   - Mesmo com acesso total ao misturador do sistema (**AudioFlinger**, via *ViPER4Android* / *JamesDSP*), a limitação física continua idêntica: só chegam amostras em `1.0x`, sem alterar velocidade real de streaming ao vivo. Modificar o código de apps comerciais (estilo *ReVanced* / *Xposed*) viola as regras do projeto.
   - Além disso, root quebra aplicativos bancários, carteira digital (*Google Wallet* / *Play Integrity*) e serviços governamentais no celular principal.
3. **A solução ideal (Caminho C, 100% legal e sem root):**
   - **Etapa 5A (Qualidade máxima de *Slowed + Reverb* e *Nightcore*):** tocar dentro do player controlado pelo **SlowCore Studio** com 1 toque via menu **Compartilhar** do Android (para YouTube, YT Music, SoundCloud e Bandcamp) ou pela fila offline de **Arquivo Local**.
   - **Etapa 5B (Praticidade sobre qualquer app):** quando o usuário não quiser sair do app oficial (YouTube, Spotify, etc.), liga a **Bolha Flutuante** estilo *Auto Clicker* para aplicar **Reverb, Bass Boost, Lo-Fi, Rádio Antigo, Debaixo d'Água e Limiter** via `AudioEffect` oficial do Android.

### Regras invioláveis aplicáveis
- **Zero quebra de DRM e zero downloader:** nunca contornar Widevine/EME e nunca embutir extração/download de faixas de plataformas de streaming.
- **Zero modificação em APKs de terceiros:** nunca usar patches, *hooks* ou injeção em outros apps instalados.
- **Proteção auditiva:** manter limitador/normalização ativa tanto na Web Audio API quanto nos efeitos nativos Android (`DynamicsProcessing` / `AudioEffect`).
- **Português claro e transparência:** deixar visível na interface da Bolha que ela aplica **ambiente e equalização** em outros apps, enquanto **Slowed + Reverb / Nightcore reais** rodam dentro do **SlowCore Studio**.

---

## 2. Inventário Atual do App Android (`apps/android/` e ponte WebView)

Estado conferido em `main` após o commit `e3971d7`:

| Arquivo | Papel atual |
| :--- | :--- |
| [`apps/android/app/build.gradle.kts`](../apps/android/app/build.gradle.kts) | `applicationId = "com.slowcore.studio"`, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`, `versionCode = 2`, `versionName = "0.4.0"`, JDK 17. |
| [`apps/android/app/src/main/AndroidManifest.xml`](../apps/android/app/src/main/AndroidManifest.xml) | Permissões: `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`. Atividade principal `MainActivity` (`launchMode="singleTop"`) e serviço `MediaPlaybackService`. |
| [`apps/android/app/src/main/java/com/slowcore/studio/MainActivity.kt`](../apps/android/app/src/main/java/com/slowcore/studio/MainActivity.kt) | 2 `WebView`s (`localWebView` servindo assets offline via `WebViewAssetLoader` + `youtubeWebView` alternando entre `m.youtube.com` e `music.youtube.com`), navegação em 3 abas (`nav_local`, `nav_youtube`, `nav_ytmusic`) e ponte `SlowCoreJsBridge` (`SlowCoreAndroid`). |
| [`apps/android/app/src/main/java/com/slowcore/studio/MediaPlaybackService.kt`](../apps/android/app/src/main/java/com/slowcore/studio/MediaPlaybackService.kt) | `ForegroundService` de mídia com notificação contínua e botão **Parar**. |
| [`apps/android/app/src/main/java/com/slowcore/studio/LocalWavSaver.kt`](../apps/android/app/src/main/java/com/slowcore/studio/LocalWavSaver.kt) | Salva `.wav` e `.json` em `Downloads` via `MediaStore` / fallback legado. |
| [`apps/extension/src/android/injectEntry.ts`](../apps/extension/src/android/injectEntry.ts) | Bundle IIFE (`slowcore-inject.js`, ~73 kB) injetado pelo `MainActivity.kt` contendo `YouTubeSessionObserver`, `MediaController` (incluindo `rateOnlyMode` anti-CORS WebView) e `FloatingOverlayController` (*Shadow DOM*). |
| [`apps/extension/src/android/androidBridge.ts`](../apps/extension/src/android/androidBridge.ts) e [`androidStorage.ts`](../apps/extension/src/android/androidStorage.ts) | Ponte `SlowCoreAndroid` no navegador WebView e armazenamento local de fallback. |
| [`.github/workflows/android-apk.yml`](../.github/workflows/android-apk.yml) | CI automático que executa `npm run check`, `npm run build:android-assets`, `gradle -p apps/android :app:assembleDebug` e publica o artifact **`SlowCoreStudio-debug-apk`**. |

> **Nota importante sobre a extensão mobile (`.crx` / `.xpi`):** o script [`apps/extension/scripts/mobilePackager.mjs`](../apps/extension/scripts/mobilePackager.mjs) já remove automaticamente as permissões exclusivas de desktop (`tabCapture` e `offscreen`) do `.xpi` do Firefox Android. Não quebrar essa garantia nas evoluções seguintes.

---

## 3. Etapa 5A — SlowCore Android Super-Player (*Slowed + Reverb* e *Nightcore* reais)

### Micro-etapa 5A.1 — Atalho *"Compartilhar → SlowCore Studio"* (`ACTION_SEND`)
**Objetivo:** permitir que o usuário toque em **Compartilhar → SlowCore Studio** dentro dos apps oficiais do **YouTube**, **YouTube Music**, **SoundCloud** ou **Bandcamp** e caia imediatamente na música certa com seu preset ativo.

1. **`AndroidManifest.xml`:**
   - Adicionar segundo `<intent-filter>` em `MainActivity`:
     ```xml
     <intent-filter>
         <action android:name="android.intent.action.SEND" />
         <category android:name="android.intent.category.DEFAULT" />
         <data android:mimeType="text/plain" />
     </intent-filter>
     ```
2. **Novo módulo puro e testável `SharedUrlParser.kt` (`apps/android/app/src/main/java/com/slowcore/studio/`):**
   - Extrair a primeira URL `https://` ou `http://` de `Intent.EXTRA_TEXT` (vários apps mandam texto antes do link, ex.: *"Ouça agora https://youtu.be/abc"*).
   - Classificar em `SharedTarget`:
     - `YouTubeMobile(url)` — normaliza `youtu.be/<id>`, `www.youtube.com`, `youtube.com` e `youtube.com/shorts/<id>` para `https://m.youtube.com/watch?v=<id>` (ou preserva caminho `/shorts/...` em `m.youtube.com`), para entrar direto na interface mobile com nossa gaveta lateral.
     - `YouTubeMusic(url)` — preserva `https://music.youtube.com/...`.
     - `WebPlayer(url, platformHint)` — aceita `soundcloud.com`, `*.soundcloud.com`, `bandcamp.com`, `*.bandcamp.com` e qualquer URL `https://`/`http://` aberta que não esteja na lista de DRM.
     - `DrmRestricted(serviceName)` — detecta domínios DRM conhecidos (`spotify.com`, `music.apple.com`, `tidal.com`, `deezer.com`, `music.amazon.`, `netflix.com`, `primevideo.com`, `disneyplus.com`) para não tentar contorno e exibir orientação clara ao usuário.
     - `Invalid` — quando não houver URL `http(s)` válida.
3. **Integração em `MainActivity.kt`:**
   - Tratar `intent` recebido tanto em `onCreate()` quanto em `onNewIntent()` (já que `MainActivity` usa `launchMode="singleTop"`).
   - Quando for `DrmRestricted`: mostrar aviso claro (dialog/Toast amigável) explicando que o serviço usa DRM e sugerindo a aba **Arquivo Local** ou apps abertos (YouTube, SoundCloud, Bandcamp) — além de citar a futura Bolha Flutuante (Etapa 5B) para Reverb/EQ.
4. **Testes obrigatórios:**
   - `apps/android/app/src/test/java/com/slowcore/studio/SharedUrlParserTest.kt` (JUnit): testar texto com link colado no meio, `youtu.be`, `youtube.com/shorts/`, `music.youtube.com`, `soundcloud.com`, `bandcamp.com`, link do Spotify/Deezer (retornando `DrmRestricted`) e texto sem link (`Invalid`).

---

### Micro-etapa 5A.2 — SoundCloud / Bandcamp / HTML5 no APK + Controles na Tela Bloqueada (`MediaSession`)
**Objetivo:** fazer o `youtubeWebView` deixar de ser restrito ao YouTube e oferecer experiência real de reprodutor com botões de Play/Pause na notificação e tela bloqueada.

1. **Expansão de `injectEntry.ts` e `youtubeObserver.ts` (`apps/extension/src/`):**
   - Garantir que `maybeInjectYouTubeOverlay` em `MainActivity.kt` e `injectEntry.ts` reconheçam também `soundcloud.com`, `*.soundcloud.com`, `bandcamp.com`, `*.bandcamp.com` e URLs carregadas na aba **Web / Links** do app (`html5`), aplicando o grafo DSP e a gaveta lateral em *Shadow DOM* + opção de **Modo compatibilidade WebView (só Velocidade/Tom)** caso algum player externo bloqueie por CORS.
   - Em `MainActivity.kt` (`shouldOverrideUrlLoading`): impedir que páginas como SoundCloud mobile redirecionem o usuário para links `intent://` ou abram app externo automaticamente contra a vontade dele dentro do WebView.
2. **Aba / Seletor Web na interface Android (`bottom_nav_menu.xml` / `MainActivity.kt`):**
   - Manter a navegação simples (ex.: expandir para **Arquivo Local**, **YouTube**, **YT Music** e **Web / Links** — 4 itens no `BottomNavigationView`, seguindo o wireframe e alvos `>= 48dp` de [`docs/design.md`](design.md#L115-L165)) com cartões 1-toque para **SoundCloud** e **Bandcamp** e campo discreto para colar URL HTML5 aberta.
3. **Controles na Notificação / Tela Bloqueada (`MediaPlaybackService.kt`):**
   - Adicionar `androidx.media:media` (ou `MediaSessionCompat`) no `build.gradle.kts` para expor título da faixa e botões **Play / Pause / Parar** na notificação de mídia e na tela bloqueada.
   - Quando o usuário pausar pela notificação, disparar evento para o WebView ativo (`localWebView` ou `webPlayer`) pausar a reprodução limpamente.
4. **Testes obrigatórios:**
   - Testes em `Vitest` cobrindo `injectEntry` / `youtubeObserver` com hosts SoundCloud, Bandcamp e HTML5 em modo mobile/coarse pointer + build `npm run build:android-assets` verde.

---

### Micro-etapa 5A.3 — Fila/Playlist Offline no Arquivo Local + Paridade Mobile
**Objetivo:** deixar o player de **Arquivo Local** confortável como um tocador de músicas do celular (*estilo KLILAX*), sem precisar carregar uma faixa de cada vez.

1. **Fila de arquivos no `LocalStudioApp.tsx` (`apps/extension/src/local-studio/`):**
   - Permitir selecionar **vários arquivos de áudio** (`multiple` no input de arquivo e *drag-and-drop*) criando uma fila local ordenável (somente em memória na sessão, zero upload).
   - Controles simples de **Anterior**, **Próxima**, avanço automático ao fim da faixa preservando o preset ativo (inclusive funcionando com a tela desligada dentro do `ForegroundService` do Android).
2. **Paridade mobile de presets personalizados na gaveta lateral (`floatingOverlay.ts` + `injectEntry.ts`):**
   - Hoje o `LocalStudioApp.tsx` já possui card `Personalizado`, categorias (`Slowed`/`Acelerados`/`Ambiente`), selo `Ativo` e botão `Alterar`; na gaveta lateral *Shadow DOM* (`floatingOverlay.ts`), exibir também o bloco compacto **`Seus salvos`** conforme [`docs/design.md`](design.md) para acesso rápido dentro do YouTube/SoundCloud/Bandcamp no celular.
3. **Testes obrigatórios:**
   - `LocalStudioApp.test.tsx` (carregar múltiplos arquivos, avançar faixa mantendo preset ativo) e `floatingOverlay.test.ts` (aplicar preset personalizado na gaveta mobile).

---

## 4. Etapa 5B — Bolha Flutuante estilo *Auto Clicker* (`SYSTEM_ALERT_WINDOW`) + `AudioEffect` Nativo

### Micro-etapa 5B.1 — Motor `AudioEffect` Nativo (`AudioEffectEngine.kt` + `AudioSessionMonitor.kt`)
**Objetivo:** aplicar **Reverb, Graves (Bass Boost), Equalização (Lo-Fi, Abafado, Rádio Antigo) e Limiter** em áudio de aplicativos externos usando exclusivamente APIs oficiais do Android.

1. **Cadeia de efeitos (`AudioEffectEngine.kt`):**
   - **API 28+ (Android 9+):** usar `android.media.audiofx.DynamicsProcessing` (oferece EQ multibanda + compressor/limiter de saída para evitar clipping) + `EnvironmentalReverb` (ou `PresetReverb` como fallback se o HAL do aparelho não suportar `EnvironmentalReverb`).
   - **API 26–27 (Android 8/8.1, já que `minSdk = 26`):** fallback seguro para `Equalizer` + `BassBoost` + `PresetReverb`.
   - Sempre liberar recursos (`release()`) ao desligar para nunca travar a sessão de áudio do aparelho nem conflitar com o próprio WebView do SlowCore.
2. **Mapeamento testável (`AudioEffectPresetMapper.kt`):**
   - Traduzir presets do catálogo (`Normal`, `Bass Boosted`, `Lo-Fi Vinil`, `Quarto ao Lado`, `Debaixo d'Água`, `Rádio Antigo`, `Slowed + Reverb` aplicando aqui apenas **Reverb + EQ**, sem velocidade) para ganhos de banda (`dB`), `BassBoost` (0–1000 *mille*) e sala de reverb (`roomLevel`, `decayTimeMs`, `reverbDelayMs`).
   - **Aviso explícito e obrigatório na UI da Bolha:** quando um preset com alteração de velocidade (`Slowed + Reverb`, `Nightcore`) estiver selecionado no modo Bolha sobre app externo, exibir rótulo claro: *"Sobre outros apps: aplica Reverb e EQ (velocidade não suportada fora do player SlowCore)"* + atalho **"Abrir no SlowCore"** para a Etapa 5A.
3. **Detecção de sessões de áudio sem root (`AudioSessionMonitor.kt`) em 3 camadas defensivas:**
   - **Camada 1 (Automática):** registrar `BroadcastReceiver` para `AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION` e `ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION`, anexando os efeitos por `audioSessionId` e `packageName` do player ativo (ignorando o próprio pacote `com.slowcore.studio`).
   - **Camada 2 (Fallback de aparelho):** opção configurável para tentar sessão `0` (*mix global*) quando nenhum player anunciar sessão e o dispositivo permitir (com `try/catch` seguro em caso de `RuntimeException` / restrição OEM).
   - **Camada 3 (Avançada opcional, estilo *Wavelet*):** se o usuário conceder opcionalmente `android.permission.DUMP` via **ADB** ou **Shizuku**, permitir consultar `AudioManager.getActivePlaybackConfigurations()` / sessões ativas para alcançar apps que não anunciam broadcast padrão — sempre explicado de forma simples e opcional, nunca exigido para instalar/abrir o app.
4. **Testes obrigatórios:**
   - `AudioEffectPresetMapperTest.kt` (JUnit): validar mapeamentos de todos os presets de ambiente/EQ, limites seguros de ganho (anti-clipping) e estado de desligado/Normal.

---

### Micro-etapa 5B.2 — Serviço da Bolha Flutuante estilo *Auto Clicker* (`FloatingBubbleService.kt`)
**Objetivo:** oferecer a bolha flutuante no canto da tela que o usuário abre quando quiser ajustar efeitos sobre outro app.

1. **Permissão sob demanda (`SYSTEM_ALERT_WINDOW`):**
   - Declarar `<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />` no `AndroidManifest.xml`.
   - Nunca pedir na abertura do app: só abrir a tela oficial do sistema (`Settings.ACTION_MANAGE_OVERLAY_PERMISSION`) com explicação em português quando o usuário ativar **"Mostrar Bolha Flutuante"** dentro do app.
2. **Requisito crítico de Android 14 / 15 (`targetSdk = 35`):**
   - Declarar `android:foregroundServiceType="specialUse"` (ou `"mediaPlayback"` quando acompanhado de sessão) no `FloatingBubbleService` com `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="floating_audio_controls" />` no manifesto e notificação persistente clara com botão **Fechar bolha** — sem isso o Android 14+ lança `MissingForegroundServiceTypeException` ao iniciar o serviço.
3. **Comportamento visual estilo *Auto Clicker* (`WindowManager` + tokens de `colors.xml` e `docs/design.md`):**
   - **Estado recolhido:** botão circular discreto (`52dp`) em `#0E1016` (~92% opacidade) e borda `2dp` (`#8B5CF6` ativa / `#262B3A` inativa), arrastável com encaixe suave na borda da tela e `FLAG_NOT_FOCUSABLE` para não roubar teclado/toques do app abaixo, exibindo `SC` + `ON`/`OFF`.
   - **Estado expandido (ao tocar na bolha):** mini-card flutuante compacto (`288dp` largura, `cornerRadius = 16dp`) seguindo exatamente o layout e alvos `>= 48dp` especificados em [`docs/design.md`](design.md):
     - Cabeçalho: **SlowCore · Sobre outros apps**, botão **Liga/Desliga** e nome do app detectado (ou aviso para dar play / conceder permissão avançada opcional);
     - Chips rápidos de efeito (**Reverb Sala**, **Bass Boost**, **Lo-Fi Vinil**, **Debaixo d'Água**, **Rádio Antigo**, **Normal**);
     - 2 sliders diretos (**Intensidade do Eco** e **Graves**);
     - Rodapé honesto explicando que **velocidade (*Slowed*/*Nightcore*)** requer tocar no app SlowCore via **Compartilhar**, com botões **Minimizar** e **Desligar Bolha**.
   - **Botão de pausa / limpar janela:** remover corretamente as `View`s do `WindowManager` em `onDestroy()` evitando *window leak*.

---

### Micro-etapa 5B.3 — Testes Android no CI & Fechamento
1. Atualizar [`.github/workflows/android-apk.yml`](../.github/workflows/android-apk.yml) para executar **antes** de `:app:assembleDebug`:
   ```yaml
   - name: Rodar testes unitários Android
     run: gradle -p apps/android :app:testDebugUnitTest --no-daemon
   ```
2. Adicionar `testImplementation("junit:junit:4.13.2")` (e `org.jetbrains.kotlin:kotlin-test` / Robolectric se necessário para testes de Intent/View) em `apps/android/app/build.gradle.kts`.
3. Atualizar `README.md`, `CHANGELOG.md` e registrar ADR no `ai-memory` (`workspace = "default"`, `project = "projeto-musica-slowed"`).
4. **Checklist obrigatório antes de fechar cada micro-etapa:**
   - `npm run check` (`packages/audio-presets` + `apps/extension` + `apps/studio/frontend`);
   - `npm run build:android-assets` (atualizar `apps/android/app/src/main/assets/` sempre que mexer em `src/android/`, `local-studio/` ou `packages/audio-presets/`);
   - `npm run package:mobile` (garantir que `.xpi` / `.crx` seguem íntegros);
   - Checagem de privacidade/higiene (zero mídias pessoais, zero caminhos de usuário do Windows, zero contorno de DRM);
   - Commit usando **Conventional Commits** (com autorização explícita do usuário caso seja executado pelo Claude) e push verificado + CI verde no GitHub Actions (`SlowCoreStudio-debug-apk`).
5. **Sugestão de tags ao concluir:**
   - Ao final da **Etapa 5A**: `v0.5.0-android`
   - Ao final da **Etapa 5B**: `v0.6.0-android-overlay`
