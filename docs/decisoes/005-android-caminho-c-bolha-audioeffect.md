# ADR 005 — Android Caminho C: Super-Player + Bolha Flutuante com `AudioEffect` Nativo

**Status:** Aceita  
**Data:** 2026-12-08  
**Complementa:** [ADR 001](001-arquitetura-hibrida-e-limites-legais.md) e [ADR 004](004-v2-mobile-android-e-reordenacao-fases.md)  
**Plano detalhado:** [`docs/plano-android-v2-5.md`](../plano-android-v2-5.md)

---

## Contexto

Depois da `v0.4.0-gpu`, o objetivo passou a ser usar o SlowCore no celular com a mesma praticidade dos apps oficiais (YouTube, YouTube Music, Spotify), **sem root**, **sem quebrar DRM** e **sem extrair streams**. O ADR 004 já registrava o limite principal: uma bolha de outro app não consegue mudar a velocidade (`playbackRate`) dentro do app oficial.

## Decisões

### 1. Dois caminhos complementares (Caminho C)
- **5A — Super-Player:** *Slowed + Reverb* e *Nightcore* **reais** (com velocidade) só dentro do SlowCore: atalho **Compartilhar → SlowCore** (`ACTION_SEND`), abas WebView (YouTube, YT Music, Web / Links) e **Arquivo Local** offline com fila e controles na tela bloqueada.
- **5B — Bolha Flutuante:** sobre qualquer outro app, só **ambiente e equalização** (Reverb, Graves, EQ, Lo-Fi, Abafado, Rádio Antigo) com *limiter*, via APIs oficiais `android.media.audiofx`. A interface sempre avisa que a velocidade não é aplicada fora do SlowCore.

### 2. Motor `AudioEffect` com plano B por versão
- **Android 9+:** `DynamicsProcessing` (EQ de 10 bandas + *limiter* em `-1 dBFS` + ganho de entrada negativo para folga).
- **Android 8 / 8.1:** `Equalizer` com ganhos normalizados (nunca acima de `0 dB`, já que não há *limiter*) e `BassBoost` como último recurso.
- **Reverb:** `EnvironmentalReverb`, com `PresetReverb` se o aparelho não suportar.
- Cada efeito em `try/catch` próprio e sempre liberado (`release()`), para nunca travar a sessão de áudio de outro app.

### 3. Fonte única de presets também no Android
- `build-android-assets.mjs` exporta o catálogo de `packages/audio-presets` para `assets/audio-presets.json`. O Kotlin (`AudioEffectPresetMapper`) apenas traduz valores; nenhum preset é redefinido no app. Testes JUnit leem o catálogo real e garantem os limites anti-*clipping* dos 13 presets.

### 4. Detecção de sessões sem root, em 3 camadas (todas opcionais além da 1ª)
1. **Automática:** broadcasts oficiais `ACTION_OPEN/CLOSE_AUDIO_EFFECT_CONTROL_SESSION` (verificado com o YouTube Music no Android 15).
2. **Mix global:** sessão `0`, só se o usuário ligar em **Opções avançadas** (o aparelho pode recusar; o app avisa).
3. **Avançada:** `android.permission.DUMP` concedida pelo usuário via ADB/Shizuku, lendo os players ativos em `dumpsys audio`. Escolhida no lugar de `AudioManager.getActivePlaybackConfigurations()` porque essa API **não expõe o `sessionId`** para apps comuns.

### 5. Bolha como serviço sob demanda
- `SYSTEM_ALERT_WINDOW` só é pedido quando o usuário toca em **Mostrar Bolha Flutuante**, com explicação em português (no Android 11+ a tela do sistema abre a lista de apps).
- Serviço em primeiro plano `foregroundServiceType="specialUse"` (`floating_audio_controls`), exigido pelo `targetSdk = 35`, com notificação fixa **Fechar bolha**. Fechar remove todas as janelas do `WindowManager` e libera os efeitos.
- Pontes JavaScript da Bolha aceitas só a partir da aba **Arquivo Local** (páginas web nas outras abas não conseguem abrir a Bolha nem saber se ela está ligada).

## Consequências

- **Positivas:** efeito audível por cima de apps oficiais sem root e sem tocar em DRM; mesma calibração de presets em todas as plataformas; proteção auditiva preservada pelo *limiter* / normalização.
- **Limites aceitos:** velocidade, saturação e 8D não existem fora do player SlowCore; players que não anunciam a sessão de áudio precisam do mix global ou da detecção avançada; o Spotify e aparelhos de outros fabricantes ainda não foram verificados à mão.
- **Qualidade:** CI (`android-apk.yml`) roda `npm run check`, JUnit, lint Android e compila o APK de testes no aparelho; o teste instrumentado do motor roda localmente com o celular conectado.
- **Versões:** `v0.5.0-android` (fim da 5A) e `v0.6.0-android-overlay` (fim da 5B), `versionName = "0.6.0"`.
