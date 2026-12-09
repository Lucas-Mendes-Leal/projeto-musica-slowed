# ADR 006 — Android: Modo Estúdio na Bolha (captura, mute e bomba de buffer)

**Status:** Aceita  
**Data:** 2026-12-08  
**Complementa:** [ADR 001](001-arquitetura-hibrida-e-limites-legais.md) e [ADR 005](005-android-caminho-c-bolha-audioeffect.md)  
**Pesquisa e medições:** [`docs/pesquisa-bolha-velocidade.md`](../pesquisa-bolha-velocidade.md) (§14–20)

---

## Contexto

O ADR 005 aceitou que, fora do player SlowCore, a Bolha só aplicaria ambiente e equalização: sem root, nenhum app muda a velocidade de outro (`MediaController.setPlaybackSpeed` é ignorado por YouTube, YouTube Music e Spotify). Mesmo assim, o objetivo do projeto é ouvir *Slowed* e *Nightcore* **por cima** dos apps oficiais. A Fase 5C investigou o que dá para fazer só com APIs públicas do Android, sem DRM e sem *downloader*.

## Decisões

### 1. Três caminhos, do mais simples ao mais completo
- **5C.1 — Levar a música para o SlowCore:** os chips **Slowed / Nightcore / Sped Up** pausam o app e abrem a mesma faixa no player do SlowCore (WebView), onde a velocidade é real. É o único caminho para *Nightcore* de verdade em apps sem controle de velocidade.
- **Camada B — Tom ao vivo (Modo Estúdio):** cópia pela captura padrão (`MediaProjection` + `AudioPlaybackCaptureConfiguration`, com o aviso **Iniciar** do Android), mute do original e tom pelo motor nativo.
- **Camada C — Slowed de verdade:** a mesma cópia tocada mais devagar (como um disco), com a “bomba de buffer”.

### 2. Cópia + mute, sem tocar no app de origem
- A cópia pega os usos de mídia (`USAGE_MEDIA`, `GAME`, `UNKNOWN`) e **exclui o próprio SlowCore** (`excludeUid`). A saída do SlowCore usa `ALLOW_CAPTURE_BY_NONE`.
- O original é silenciado com `DynamicsProcessing` a **-200 dB** na sessão dele (prioridade máxima). A cópia é tirada **antes** dos efeitos e fica intacta. A sessão 0 (mix global) é recusada, porque calaria o próprio SlowCore.
- Tudo fica em memória: fila de no máximo 10 s, nunca em arquivo, nada enviado. Notificação própria com **Desligar**; fechar a Bolha desliga tudo.
- **Spotify bloqueia a cópia** (ela chega muda; reverificado com o Spotify 9.2.6, que entrega 100% de silêncio, enquanto Reverb/EQ e o chip para o SlowCore funcionam — [pesquisa §21](../pesquisa-bolha-velocidade.md)): o app avisa e não tenta contornar. Se só chega silêncio por 5 s, o Modo Estúdio desliga sozinho.

### 3. Motor nativo de tom
- `libslowcore_dsp` (NDK, C++) com **Signalsmith Stretch** (MIT, atribuído em `cpp/third_party/`), ganho em rampa e *limiter* a -1 dBFS.
- O tom de cada preset vem do catálogo oficial: `12·log2(speed)` quando `preservePitch` é falso (Nightcore 1,28× → +4,27; Slowed 0,85× → −2,81).
- Qualidade: limite de tonalidade em 8 kHz e o **filtro anti-chiado do preset Nightcore** (passa-baixa de 16 kHz) sempre que o tom sobe.
- Blocos de 100/40 ms em apps de música (melhor som) e de 60/15 ms em app de vídeo (75 ms de atraso em vez de 140), porque no vídeo o atraso aparece na boca do cantor.

### 4. Velocidade sem mudar o app
- **YouTube:** o próprio app muda a velocidade mantendo o tom (*time-stretch*). O SlowCore lê `PlaybackState.speed` e soma `12·log2(v)` semitons; o resultado é o disco mais lento ou mais rápido de verdade, sem pausar o vídeo.
- **YouTube Music e outros:** *Slowed de verdade* com `AudioTrack.setPlaybackRate` (0,85×). Como a cópia chega a 1×, ela entra numa fila; acima de 6 s o SlowCore **pausa** o app, abaixo de 2 s **retoma**, e só retoma o que ele mesmo pausou. Pause e troca de faixa do usuário são respeitados.
- **Nightcore de verdade sobre apps sem controle de velocidade é impossível** sem root: exigiria o áudio “do futuro”, que só se obtém baixando a música (proibido, ADR 001). Nesses apps o Modo Estúdio entrega só o tom, e a Bolha oferece levar a música para o player do SlowCore.

### 5. Saída pelo caminho normal de música
- A saída de baixa latência pulava o realce de som global do aparelho (moto g05: efeito na sessão 0 só na saída de música), e a cópia soava mais baixa. O SlowCore usa a mesma saída do original.
- Para reduzir o atraso nessa saída: buffer adaptativo (começa em 40 ms e só cresce quando falta som), saída cheia antes do *play* e fila ao vivo de no máximo 60 ms. Atraso medido de ~0,25 s (antes 0,36 s).

### 6. Acessos pedidos só quando usados
- `RECORD_AUDIO` + `FOREGROUND_SERVICE_MEDIA_PROJECTION` no manifesto principal, pedidos só ao ligar o Modo Estúdio (com explicação). O microfone nunca é usado.
- Seguir a velocidade e a bomba usam o acesso opcional **Permitir ver a música** (`NotificationListenerService` que não lê notificações).
- `<queries>` com a lista curta de players conhecidos: no Android 11+ o nome do app tocando fica oculto sem isso.

## Consequências

- **Positivas:** *Slowed* e *Nightcore* audíveis por cima do YouTube e do YouTube Music sem root, sem DRM e sem *downloader*; mesmo catálogo de presets; proteção auditiva pelo *limiter*.
- **Limites aceitos:**
  - O Android pede **Iniciar** a cada vez que a captura liga, e não dá para pular.
  - O app de música precisa ser detectado com sessão de áudio; o YouTube Music pede a Detecção avançada (`DUMP` via ADB/Shizuku).
  - O app aparece pausado de vez em quando no *Slowed de verdade*.
  - Ainda sobram ~0,19 s de atraso da captura e da saída do aparelho.
  - Só foi verificado no moto g05 (Android 15).
- **Laboratório:** o código de teste da captura (5C.2) fica só na versão *debug* (`src/debug/.../lab/`), fora do APK final.
- **Versões:** `v0.7.0-android-studio`, `versionName = "0.7.0"`.
