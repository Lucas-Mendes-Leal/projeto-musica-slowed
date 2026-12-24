# Plano de Execução — SlowCore Studio (`projeto-musica-slowed`)

Progresso incremental por micro-etapas. Concluir, testar e revisar antes de avançar para a próxima etapa.

---

## Fase 0 — Fundações, Documentação e Governança
- [x] Definir nome oficial do projeto (**SlowCore Studio**) e formato híbrido em 3 fases.
- [x] Criar arquivos de governança e base do repositório (`AGENTS.md`, `CLAUDE.md`, `.ai-memory.toml`, `.gitignore`, `LICENSE`, `README.md`).
- [x] Criar documentação completa em `docs/` (`spec.md`, `arquitetura-v1.md`, `plano.md`, `processo.md`, `design.md` e ADRs `001`–`003`).
- [x] Inicializar repositório Git local na branch `main` e registrar decisão arquitetural inicial no `ai-memory` (`workspace = "default"`, `project = "projeto-musica-slowed"`).
- [x] Criar repositório remoto **privado** no GitHub (`Lucas-Mendes-Leal/projeto-musica-slowed`), registrar autorização de commit/push do Antigravity na ADR 003 e enviar o primeiro commit da Fase 0 para `main`.

---

## Fase 1 — V1: Extensão Chrome / Edge (MV3) + Aba Arquivo Local

### Etapa 1.1 — Setup do Monorepo e Pacote Compartilhado (`packages/audio-presets`)
- [x] Inicializar `package.json` raiz com `npm workspaces` (`packages/*` configurado; `apps/extension` será adicionado na Etapa 1.2).
- [x] Criar tipos (`PresetId`, `ReverbRoomType`, `AudioSettings`, `AutoBpmRecommendation`), catálogo dos 8 presets oficiais, `clampAudioSettings()` e `computeAutoSettings()`.
- [x] Criar serialização e validação de JSON (`serializePresetJson` / `parsePresetJson`) para ponte futura com a V2.
- [x] Escrever testes unitários completos com `Vitest` e validar `tsc --noEmit`.

### Etapa 1.2 — Motor de Áudio (`apps/extension/src/audio`)
- [x] Implementar gerador procedural de *Impulse Response* estéreo para `room`, `hall`, `cathedral` e `dream` (sem arquivos externos protegidos).
- [x] Implementar grafo *Web Audio API* (`audioGraph.ts`) com EQ 3 bandas, filtro *low-pass* anti-chiado, Dry/Wet para reverb, rotação 8D opcional (`StereoPannerNode` + LFO), bypass limpo e `DynamicsCompressorNode` como limiter.
- [x] Implementar `wavEncoder.ts` e `offlineRenderer.ts` (`OfflineAudioContext` com normalização `-1 dBTP`).
- [x] Escrever testes unitários para cálculo de parâmetros, geração de IR, codificação de cabeçalho WAV e limites do motor.

### Etapa 1.3 — Integração ao Vivo no YouTube e YouTube Music (`content/` e `background/`)
- [x] Configurar `manifest.config.ts` (Manifest V3 com `storage`, `activeTab` e host permissions restritas a `youtube.com` e `music.youtube.com`).
- [x] Implementar `mediaController.ts` usando `WeakMap<HTMLMediaElement, AudioGraphController>` para nunca reconectar o mesmo `<video>` duas vezes.
- [x] Implementar `youtubeObserver.ts` lidando com troca de música sem recarregamento de página (`yt-navigate-finish` + `MutationObserver`).
- [x] Implementar Service Worker MV3 (`background/`) com persistência em `chrome.storage.local` (preset por vídeo/música com limite LRU e presets customizados) e atalhos de teclado (`Alt+Shift+S`, `Alt+Shift+N`).
- [x] Validação inicial ao vivo no Chrome confirmada pelo usuário; checagem completa de anúncios, tela cheia e atalhos na Etapa 1.6.

### Etapa 1.4 — Interface do Popup (`apps/extension/src/popup`)
- [x] **Antes de codar:** rascunho visual de [`docs/design.md`](design.md) seguido na Etapa 1.4 com aval do usuário para avançar.
- [x] Implementar Popup (~380 px) em React + Tailwind CSS com tema escuro estético:
  - Cabeçalho com botão Liga/Desliga, indicador da aba atual e botão **Arquivo Local**.
  - Grade de presets 1-clique com feedback claro do preset ativo.
  - Botão **Lembrar nesta música** e salvamento de presets customizados.
  - Painel expansível **Ajuste fino (Manual)** (velocidade, trava de tom, ambiente de reverb, intensidade do eco, grave/médio/agudo, filtro anti-chiado, 8D).
  - Estado amigável quando a aba aberta não é YouTube / YouTube Music.
- [x] Testar componentes críticos no Vitest (conferência visual final no Chrome ao recarregar a extensão).

### Etapa 1.5 — Aba Arquivo Local (`apps/extension/src/local-studio`)
- [x] Implementar carregador de arquivos locais (`.mp3`, `.wav`, `.flac`) via arrastar e soltar, 100% offline.
- [x] Implementar `bpmEstimator.ts` (detecção de BPM no browser + ajuste rápido `÷2` / `×2` / manual).
- [x] Implementar tela com *waveform* interativa, alternância **Modo Automático** vs. **Manual**, explicação em português simples do cálculo aplicado, botão **A/B (Original vs. Transformado)** e exportação em `.wav`.
- [x] Testar estimativa de BPM e interface da aba Arquivo Local com sinais sintéticos e mocks em Vitest (sem commitar áudios).

### Etapa 1.5b — Calibração Musical e Expansão para 13 Presets DSP
- [x] Calibrar fidelidade musical de `Daycore` (seco/grave), `Sped Up` (limpo sem eco), `Slowed + Reverb`, `Ultra Slowed` e `Nightcore`.
- [x] Expandir catálogo compartilhado (`packages/audio-presets` + JSON Schema) para **13 presets oficiais**, adicionando `Super Slowed`, `Lo-Fi Vinil`, `Quarto ao Lado`, `Debaixo d'Água`, `Rádio Antigo` e `Bass Boosted`.
- [x] Evoluir `audioGraph.ts` com filtro `HighPass`, ressonância submersa (`computeLowPassQ`) e saturação analógica (`WaveShaperNode`).
- [x] Atualizar `PresetGrid` (filtros por categoria), `ManualControls` e todos os testes unitários.

### Etapa 1.6 — Polimento, Empacotamento e Fechamento da V1
- [x] Revisar telas nas larguras previstas em [`docs/processo.md`](processo.md) e checar acessibilidade (teclado, contraste, rótulos).
- [x] Rodar suíte completa (`Vitest`, `tsc --noEmit`, `vite build`) e conferência de higiene/privacidade.
- [x] Atualizar `README.md` com guia rápido de instalação local da extensão ("Carregar sem compactação" no Chrome/Edge).
- [x] Marcar fechamento da V1 com a tag `v0.1.0-mvp` (após OK do usuário).

---

## Fase 2 — V2: SlowCore Studio Mobile (Android)

### Etapa 2.1 — Suporte a `m.youtube.com` + Botão Flutuante e Gaveta Lateral (*Shadow DOM*)
- [x] Adicionar suporte completo a `https://m.youtube.com/*` em `manifest.config.ts` e adaptar seletores/navegação SPA mobile em `youtubeObserver.ts`.
- [x] Implementar injeção isolada em *Shadow DOM* de um botão flutuante discreto na borda lateral da tela (arrastável, recolhível e amigável ao toque).
- [x] Abrir **gaveta lateral / pop-up compacto** direto sobre o player com os **13 presets**, filtros por categoria, botão Liga/Desliga e sliders essenciais de ajuste fino.
- [x] Escrever testes unitários em `Vitest` cobrindo detecção em `m.youtube.com`, montagem isolada em *Shadow DOM* e aplicação de presets pelo painel lateral.

### Etapa 2.2 — Empacotamento Mobile Android (`.crx` Chromium + `.xpi` Firefox Android)
- [x] Adicionar compatibilidade WebExtensions para **Firefox Android / Nightly** (`browser_specific_settings.gecko`, fallback `browser` / `chrome` e suporte ao motor Gecko no `manifest.config.ts`).
- [x] Criar scripts reproduzíveis de empacotamento para gerar pacote Chromium (`.crx`/`.zip` para **Edge Canary / Quetta Browser**) e pacote Firefox (`.xpi` para **Firefox Nightly/Android**).
- [x] Atualizar `README.md` com guia claro de instalação passo a passo no Android (sem depender do descontinuado Kiwi Browser).

### Etapa 2.3 — PWA Offline para Músicas do Celular *(opcional / dispensada no Android)*
> Com o APK nativo da Etapa 2.4 (`apps/android/`) já entregando **Arquivo Local** 100% offline, ícone próprio na tela inicial, exportação via `MediaStore` e áudio em segundo plano via `ForegroundService`, o PWA fica dispensado no Android (útil apenas caso haja hospedagem web para iOS no futuro).
- [ ] *(Opcional)* Evoluir a aba **Arquivo Local** para **PWA instalável** (*Web App Manifest* + *Service Worker*) para uso fora do APK Android (ex.: iOS).
- [ ] *(Opcional)* Integrar *Media Session API* fora do wrapper nativo e ajustar alvos de toque em navegador móvel (`360–430 px`).
- [x] Manter ponte 100% compatível com JSONs de presets criados no PC (`packages/audio-presets/`) no APK e na extensão mobile.
- [x] Fechar V2 Mobile com a tag `v0.2.0-mobile` (Etapas 2.1, 2.2 e 2.4 concluídas; Etapa 2.3 mantida como opcional).

### Etapa 2.4 — App Android Próprio (APK em Kotlin + Assets WebView)
- [x] Criar projeto nativo Android (`apps/android/`) em Kotlin com abas **Arquivo Local** (offline + `ForegroundService` em segundo plano + `MediaStore.Downloads`), **YouTube** (`m.youtube.com`) e **YT Music** (`music.youtube.com`) com botão flutuante lateral.
- [x] Implementar pipeline `npm run build:android-assets` gerando bundle standalone de `local-studio`, injetor IIFE `slowcore-inject.js` com `compatMode` (`rateOnlyMode`) e ícones `mipmap-*`.
- [x] Configurar workflow GitHub Actions (`.github/workflows/android-apk.yml`) compilando `:app:assembleDebug` e disponibilizando `SlowCoreStudio-debug-apk`.

---

## Fase 3 — V3: Estúdio Web Local + Lote + Exportador de Vídeo YouTube

### Etapa 3.1 — Backend Base (`apps/studio/backend`)
- [x] Estruturar FastAPI + SQLAlchemy 2.0 + Alembic + SQLite (`data/studio.sqlite`, ignorado no Git) para biblioteca de faixas, presets e fila de jobs.
- [x] Criar contrato Pydantic v2 espelhando `packages/audio-presets` com teste de paridade JSON.

### Etapa 3.2 — Motor DSP Profissional em Python
- [x] Integrar `librosa` (detecção de BPM real e perfil de energia/brilho), `FFmpeg` + `Rubberband` (tempo/pitch de estúdio) e `pedalboard` (reverb, EQ, limiter e normalização `-14 LUFS`).
- [x] Testar pipeline DSP com faixas sintéticas geradas via código (`pytest`).

### Etapa 3.3 — Processamento em Lote e Metadados
- [x] Implementar fila local assíncrona para processar múltiplas músicas de uma pasta.
- [x] Preservar metadados ID3/FLAC (título, artista, álbum, capa) e exportar para WAV, FLAC ou MP3 320 kbps.

### Etapa 3.4 — Frontend do Estúdio (`apps/studio/frontend`) e `start_app.py`
- [x] Construir interface React + Tailwind (biblioteca local, *waveform* avançada, import/export de presets JSON da Extensão, monitor da fila em lote).
- [x] Criar script `start_app.py` para subir backend + frontend com um clique no Windows (padrão `projeto-gestao-curriculo`).

### Etapa 3.5 — Exportador de Vídeo MP4 (1080p) para YouTube
- [x] Implementar gerador de vídeo local via `FFmpeg`: capa/imagem ou GIF em loop + fundo desfocado + título automático + onda sonora animada reagindo à música.
- [x] Adicionar gerador de título e texto de créditos sugeridos para descrição do YouTube.
- [x] Validar exportação MP4 (1080p, H.264 + AAC 320 kbps) e fechar `v0.3.0-studio`.

---

## Fase 4 — V4: IA Local na RTX 3060 + Expansão de Players

### Etapa 4.1 — Modo Produtor e Troca de Estilo na GPU (`RTX 3060 12 GB`)
- [x] Integrar `Demucs` local (dependência opcional de GPU) para separar `vocals`, `drums`, `bass` e `other`.
- [x] Permitir cadeia *Stem-Aware*: reverb dedicado na voz e harmonia, mantendo bateria firme e reforço controlado no subgrave.
- [x] Adicionar módulo opcional de **Troca de Estilo / Versão Jazz e Remix com IA Local** (`Demucs` + modelos *Stem-Aware* e `ACE-Step 1.5 Turbo` em `48 kHz` com *keyscale* e *vocal pocket* offline na GPU — evoluído a partir do experimento inicial `MusicGen Melody` — mais suporte opcional a servidor local externo `ACE-Step 1.5`).
- [x] Registrar benchmark real de tempo e uso de VRAM na RTX 3060 ([`docs/benchmark-rtx3060.md`](benchmark-rtx3060.md) e [`docs/troca-de-estilo-gpu.md`](troca-de-estilo-gpu.md)).

### Etapa 4.2 — Expansão de Players Web na Extensão
- [x] Adicionar suporte opcional (permissões configuráveis por site pelo usuário) para **SoundCloud**, **Bandcamp** e players HTML5 padrão.
- [x] Documentar claramente os limites técnicos de serviços protegidos por DRM (como Spotify Web) em [`docs/players-web-e-drm.md`](players-web-e-drm.md).

### Etapa 4.3 — Polimento Final de Portfólio
- [x] Atualizar `README.md` com capturas de tela limpas, GIFs demonstrativos sem material protegido por direitos autorais e guia completo para contribuidores ([`CONTRIBUTING.md`](../CONTRIBUTING.md) e [`CHANGELOG.md`](../CHANGELOG.md)).
- [x] Fechar release `v0.4.0-gpu`.

---

## Entregas Pós-v0.4.0 — Qualidade, UX e Compatibilidade Desktop
- [x] Liberar velocidade nativa (`2x`) em `Normal` / desligado e presets `1.00x` com tom preservado; adicionar card `Personalizado`, categorias (`Slowed` / `Acelerados` / `Ambiente`), selo `Ativo` e edição in-place (`Alterar`) em Extensão e Estúdio Local (`99b5a83`).
- [x] Adicionar **Modo Compatibilidade (Beta — Chrome/Edge Desktop)** sob demanda por clique manual combinando `chrome.tabCapture` + *Offscreen Document* MV3 (`src/offscreen/`) + gancho pontual de `playbackRate`/`preservesPitch` no mundo `MAIN` (`src/compat/`), com remoção automática das permissões no pacote `.xpi` do Firefox Android (`e3971d7`).

---

## Fase 5 — Evolução Android (Caminho C, 100% Sem Root)
> Especificação e contrato detalhado por micro-etapa em [`docs/plano-android-v2-5.md`](plano-android-v2-5.md).

### Etapa 5A — SlowCore Android Super-Player (*Slowed + Reverb* e *Nightcore* reais)
- [x] **Etapa 5A.1:** Atalho **Compartilhar → SlowCore Studio** (`ACTION_SEND`) com `SharedUrlParser.kt` + testes unitários JUnit, abrindo YouTube Mobile, YouTube Music, SoundCloud e Bandcamp em 1 toque (e aviso transparente para domínios DRM).
- [x] **Etapa 5A.2:** Expandir players no APK (SoundCloud, Bandcamp e URL HTML5 aberta em `slowcore-inject.js` + `MainActivity`) e adicionar controles **Play / Pause / Parar** na notificação e tela bloqueada via `MediaSessionCompat`.
- [x] **Etapa 5A.3:** Fila/playlist contínua de múltiplos arquivos locais offline em `LocalStudioApp.tsx` (`playlistQueue.ts` + `PlaylistQueuePanel.tsx`: seleção múltipla/arrastar, Anterior/Tocar/Próxima, avanço automático mantendo o preset, modo **Organizar**) e bloco **Seus salvos** na gaveta lateral mobile (`floatingOverlay.ts`, pills `Todas`/`Slowed`/`Acelerados`/`Ambiente` + selo `Ativo`). No APK, a lista de presets salvos é compartilhada entre as abas via `SharedPresetStore.kt` (gravação aceita só a partir do Arquivo Local) e o seletor de arquivos aceita várias músicas.

### Etapa 5B — Bolha Flutuante estilo *Auto Clicker* + `AudioEffect` Nativo Global
- [x] **Etapa 5B.1:** Motor `AudioEffect` nativo (`AudioEffectEngine.kt` com `DynamicsProcessing` EQ 10 bandas + *limiter* em -1 dBFS no API 28+; fallback `Equalizer` normalizado (nunca acima de 0 dB) + `BassBoost` no API 26–27; `EnvironmentalReverb` com plano B `PresetReverb`; cada efeito isolado em `try/catch` e sempre liberado no `release()`). Presets lidos do catálogo único exportado por `build-android-assets.mjs` (`assets/audio-presets.json`) e traduzidos em `AudioEffectPresetMapper.kt` (velocidade, saturação e 8D sinalizados como "não aplicados fora do player SlowCore"). Monitor sem root em 3 camadas (`AudioSessionMonitor.kt` + `AudioSessionRegistry.kt`): broadcasts oficiais de equalizador, mix global opcional (sessão 0) e detecção avançada opcional via `android.permission.DUMP` concedida por ADB/Shizuku lendo `dumpsys audio` (o `getActivePlaybackConfigurations()` não expõe o `sessionId` para apps comuns). Testes: JUnit (`AudioEffectPresetMapperTest`, `AudioSessionRegistryTest`) + teste instrumentado no aparelho (`AudioEffectEngineDeviceTest`, verde no Android 15).
- [x] **Etapa 5B.2:** Bolha Flutuante (`bubble/FloatingBubbleService.kt`) sob demanda: `SYSTEM_ALERT_WINDOW` pedido só ao tocar em **Mostrar Bolha Flutuante** (card didático no Arquivo Local via `FloatingBubbleCard.tsx` + botão **Ligar Bolha (EQ)** no aviso de DRM), serviço `foregroundServiceType="specialUse"` (`floating_audio_controls`) com notificação **Fechar bolha**. Bolha recolhida `52dp` (`SC` + `ON`/`OFF`, arrastável com encaixe magnético) e card `288dp` com chips (**Reverb Sala**, **Bass Boost**, **Lo-Fi Vinil**, **Debaixo d'Água**, **Rádio Antigo**, **Normal**), sliders **Eco** (0–80%) e **Graves** (-6 a +10 dB), aviso âmbar quando o preset também usa velocidade/saturação, **Abrir SlowCore p/ Slowed real**, **Minimizar** (ou toque fora) e **Fechar Bolha** (remove as janelas do `WindowManager`). Lógica pura em `BubbleEffectState.kt` com JUnit; **Opções avançadas** (mix global e comando ADB/Shizuku para `DUMP`). Verificado no moto g05 (Android 15): efeito ouvido no YouTube Music detectado automaticamente pela Camada 1, card inteiro acima da barra de navegação e limpeza completa ao fechar.
- [x] **Etapa 5B.3:** CI `.github/workflows/android-apk.yml` roda `npm run check`, JUnit (`:app:testDebugUnitTest`), lint Android e compila o APK de testes no aparelho (relatórios publicados em caso de falha); `versionName = "0.6.0"`; `README.md` / `CHANGELOG.md` atualizados; ADR [`005`](decisoes/005-android-caminho-c-bolha-audioeffect.md) no Git e no `ai-memory`; tags `v0.5.0-android` (fim da 5A) e `v0.6.0-android-overlay` (fim da 5B).

### Etapa 5C — Velocidade de verdade a partir da Bolha
> Pesquisa e limites (sem root nenhum app muda a velocidade de outro) em [`docs/pesquisa-bolha-velocidade.md`](pesquisa-bolha-velocidade.md).
- [x] **Etapa 5C.1:** Chips **Slowed**, **Nightcore** e **Sped Up** na Bolha levam a música atual para o player do SlowCore (aba YouTube ou YouTube Music) já com o preset. `WebHandoffPlanner.kt` monta a busca (título + artista) e o ponto de retomada; `NowPlayingReader.kt` lê a música tocando só com o acesso opcional **Permitir ver a música** (`NotificationListenerService` vazio, pedido nas **Opções avançadas** da Bolha) e pausa o app de origem. No WebView, `handoffPreset.ts` aplica o preset, toca o primeiro resultado (clique com nova tentativa) e retoma a posição depois dos anúncios (`HandoffResumeTracker`, só se a duração bater). O pedido é entregue uma vez, só à página pedida e por até 60 s; o aviso “Sair desta página?” do YouTube é confirmado dentro do app. Testes: JUnit (`WebHandoffPlannerTest`) + Vitest (`handoffPreset.test.ts`); verificado no moto g05 (Android 15) com YouTube Music: música certa em Nightcore 1,28× continuando do ponto.
- [x] **Etapa 5C.2:** Spike da Camada B só na versão de teste (`src/debug/.../lab/`: `CaptureLabActivity`, `CaptureLabService`, `PassthroughPump`, `SessionMuter`; teste instrumentado `LoopbackPassthroughProbe`; JUnit `LabMathTest`). No YouTube Music (moto g05, Android 15): a cópia por `MediaProjection` continua inteira com o original silenciado por `DynamicsProcessing` a -200 dB (microfone do celular: -41 → -57 dBFS), passagem limpa sem engasgos com atraso de ~0,3 s, e a rota LOOP_BACK (Shizuku/ADB) dá o mesmo resultado sem aviso. Pendências para a 5C.3: atraso (Oboe/AAudio), igualar volume e liberação limpa. Detalhes em [`pesquisa-bolha-velocidade.md` §14–15](pesquisa-bolha-velocidade.md).
- [x] **Etapa 5C.3:** Motor nativo `libslowcore_dsp` (NDK r27 + CMake, `src/main/cpp/`) com Signalsmith Stretch 1.4.0 (MIT, em `cpp/third_party/` com licença e origem): tom ao vivo de -12 a +12 semitons, ganho em rampa e limiter a -1 dBFS; fachada `dsp/StudioDsp.kt` e `dsp/StudioPitch.kt` (semitons do catálogo oficial: `12·log2(speed)`, ex.: Nightcore leve +4,27, Slowed -2,81). Ligado ao laboratório da 5C.2 (roteiro `steps`, `gaindb`, modo `level`). Testes: JUnit (`StudioPitchTest`, `LabStepsTest`) + aparelho (`StudioDspDeviceTest`: 440 → 880,5 Hz, pico abaixo de -1 dBFS, 3 % de carga). No YouTube Music: 0 engasgos, ~11 % de carga, volume da cópia igual ao original (-0,2 dB), Nightcore leve e Slowed ouvidos com qualidade boa. Detalhes em [`pesquisa-bolha-velocidade.md` §16](pesquisa-bolha-velocidade.md).
- [x] **Etapa 5C.4:** "Modo Estúdio" na Bolha (Camada B para o usuário), em micro-etapas:
  - [x] **5C.4.1 — Modo Estúdio na Bolha:** seção **Modo Estúdio · tom ao vivo (beta)** com chips **Slowed −2,8**, **Normal 0** e **Nightcore +4,3** (semitons do catálogo oficial via `StudioPitch`) e botão **Desligar**. Ao tocar, `StudioConsentActivity` pede a permissão de áudio (só na 1ª vez, com explicação) e o aviso de captura do Android (a cada ligada, regra do sistema); `StudioModeService` (`foregroundServiceType="mediaProjection"`, notificação **Desligar**) roda `StudioEngine`: mute `SessionMuter` criado **antes** do som, cópia por `AudioPlaybackCaptureConfiguration` (sem o próprio SlowCore), tom + limiter no `StudioDsp` e saída própria com `ALLOW_CAPTURE_BY_NONE`. Reverb/Graves/EQ passam para o som do SlowCore enquanto ligado; troca de faixa silencia a nova sessão; fechar a Bolha desliga tudo. Mensagens honestas para Spotify (bloqueia a cópia), cópia muda por 5 s (`SilenceWatchdog`), app sem sessão (pede a Detecção avançada) e captura encerrada. A saída usa o caminho normal de música (sem baixa latência), porque no moto g05 a saída rápida pulava o realce de som global do aparelho e a cópia soava mais baixa. `SessionMuter` saiu do laboratório para `studio/`. Testes: JUnit (`StudioModePlannerTest`); verificado no moto g05 (Android 15) com YouTube Music: tom mudado sem o original por baixo, volume igual ao original.
  - [x] **5C.4.2 — Compensação da velocidade do YouTube:** botão **Seguir a velocidade do app** no Modo Estúdio. A Bolha lê `PlaybackState.speed` do app (acesso opcional **Permitir ver a música**, `NowPlayingReader.readSpeed`, a cada 0,5 s e só tocando) e muda o tom em `12·log2(v)` semitons (`StudioModePlanner.semitonesForAppSpeed`, faixa 0,25×–2×): o *time-stretch* do YouTube + o tom do SlowCore = disco mais lento/rápido de verdade (0,75× → −4,98 = Slowed real; 1,25× → +3,86). Chips fixos desligam o seguir. Correção: a Detecção avançada lia só o primeiro pedaço do `dumpsys audio` (um único `read()` do pipe) e às vezes não achava o YouTube; agora lê até o fim/limite (`DumpsysPlaybackParser.readUpTo`). Testes: JUnit (`StudioModePlannerTest`, `AudioSessionRegistryTest`); verificado no moto g05 (Android 15) no app do YouTube com 0,75× e 1,25×.
  - [x] **5C.4.3 — Bomba de buffer do Slowed:** botão **Slowed de verdade · 0,85×** (velocidade do preset oficial `slowed-reverb`) no Modo Estúdio. `StudioEngine` passa a ter duas threads: a cópia entra numa fila só em memória (`PcmFifo`, até 10 s) e a saída toca no ritmo do disco (`AudioTrack.setPlaybackRate`, mais lento e grave juntos). A `BufferPump` pausa o app quando a fila passa de 6 s e retoma abaixo de 2 s, só o que ela mesma pausou; o silêncio do app pausado não entra na fila. `SourceSessionWatcher` (acesso opcional **Permitir ver a música**) manda pause/play e separa os comandos do SlowCore dos do usuário: pause do usuário para o som na hora, play do usuário libera a bomba, faixa pulada descarta a fila e fim natural deixa o final tocar (`VinylPlan.isNaturalEnd`). Ao vivo (tom), a fila fica em no máximo 0,2 s. Desligar volta ao vivo descartando a fila (a música salta até o ponto real do app). Testes: JUnit (`BufferPumpTest`); verificado no moto g05 (Android 15) com YouTube Music: lento e contínuo, app pausando e voltando sozinho, pular e pausar respondendo na hora.
  - [x] **5C.4.4 — Redução do atraso e qualidade do tom:** medidor dentro do app (`AudioRecord`/`AudioTrack.getTimestamp`, mostrado na Bolha como “Atraso do som: ~0,25 s” e no `dumpsys activity service …StudioModeService`). Cortes, mantendo a saída de música (com o realce de som do aparelho): buffer de saída adaptativo (`OutputBufferTuner`: começa em 40 ms e cresce 10 ms a cada falta de som), saída cheia antes do *play* com o mute do original no mesmo instante (sem chiado ao ligar), blocos de leitura de 10 ms, fila ao vivo ≤ 60 ms e, só em app de vídeo (YouTube), tom com blocos 60/15 ms (`StudioDsp.Quality.LOW_LATENCY`, 75 ms em vez de 140). Medido no moto g05: YouTube Music 358 → ~250 ms (Normal); YouTube 498 → ~270–335 ms (Nightcore), boca do cantor combinando. Qualidade: limite de tonalidade de 8 kHz no Signalsmith e filtro anti-chiado do Nightcore (passa-baixa de 16 kHz do preset oficial, ligado quando o tom sobe) — o usuário ouviu “sem chiado”. Correção: `<queries>` com os players conhecidos (no Android 11+ o nome do app ficava oculto, então nem o aviso do Spotify nem o modo de vídeo funcionavam). Testes: JUnit (`BufferPumpTest`, `StudioModePlannerTest`, `KnownPlayersManifestTest`) + aparelho (`StudioDspDeviceTest`: 75 ms, anti-chiado).
- [x] **Etapa 5C.5:** Fechamento da Fase 5C: `versionCode = 4` / `versionName = "0.7.0"`, `README.md` e `CHANGELOG.md` atualizados, ADR [`006`](decisoes/006-android-modo-estudio-captura.md) no Git e no `ai-memory` e tag `v0.7.0-android-studio`.

---

## Fase 6 — Combinações: Velocidade + Ambiente (ex.: *Nightcore + Debaixo d'Água*)

**Objetivo:** juntar um preset de **velocidade** com um preset de **ambiente**, como a Bolha do APK já permite, criando combinações novas sem duplicar o catálogo. Hoje os dois tipos são excludentes: escolher *Debaixo d'Água* tira o *Nightcore*. Começa pela extensão do navegador; depois Arquivo Local, gaveta do celular/APK e Estúdio V3.

- **Velocidade (6 + Normal):** `slowed-reverb`, `super-slowed`, `ultra-slowed`, `daycore`, `nightcore`, `sped-up`.
- **Ambiente (6 de hoje + 5 novos + Nenhum):** `lofi`, `muffled`, `underwater`, `vintage-radio`, `bass-boost`, `8d-audio` + os novos das Etapas 6.0 e 6.4.
- 6 × 9 = 54 combinações hoje (6 × 11 = 66 com Cassete e Chuva). Os 16 presets de hoje continuam iguais quando usados sozinhos.

**Ambientes novos (pesquisa de 2026-12-09):** os ambientes mais famosos ("música em outro quarto", debaixo d'água, 8D, bass boosted, lo-fi, rádio/telefone) já existem. Entram os que faltam:

| Ambiente | Inspiração | Como | Etapa |
|---|---|---|---|
| **Shopping Vazio** (`empty-mall`) | Vaporwave/*mallsoft*: música no som ambiente de um shopping abandonado | Eco de catedral grande, agudos cortados (~7 kHz), um pouco mais de grave | 6.0 (só catálogo) |
| **Show ao Vivo** (`concert-hall`) | *Concert hall* das extensões de efeito | Eco de salão grande, leve corte de graves embaixo | 6.0 (só catálogo) |
| **Phonk** (`phonk-drive`) | O som do *phonk*/*drift phonk*: grave pesado e saturado | Graves fortes + saturação alta (curva `tanh` que já existe) + agudos levemente cortados, sempre com o *limiter*. Não cria cowbell nem 808: isso seria troca de estilo por IA (V4, ACE-Step) | 6.0 (só catálogo) |
| **Fita Cassete** (`cassette`) | Apps de lo-fi (fita, VHS) | Efeito novo: oscilação lenta do tom (*wow/flutter*) + chiado de fita gerado por código + saturação leve | 6.4 (efeito novo) |
| **Chuva** (`rain`) e **Tempestade** (`storm`) | Versões *slowed + rain* do YouTube | Efeito novo: gravação real de chuva em domínio público (CC0), filtrada e em loop, com volume que acompanha a música (~14 LU abaixo). A chuva gerada por código foi descartada no teste de ouvido (soava como chiado) | 6.4 (efeito novo) |

Ficam de fora: *Banheiro da festa* (quase igual ao Abafado), *Telefone* (quase igual ao Rádio Antigo) e *earrape* (volume estourado, contra a proteção auditiva).

**Regras de mistura (fonte única em `packages/audio-presets`):**

| Ajuste | Regra | Por quê |
|---|---|---|
| Velocidade, tom (`speed`, `preservePitch`, `pitchSemitones`) | do preset de **velocidade** | É o que define Slowed/Nightcore; a velocidade própria dos ambientes (0,92× do *Debaixo d'Água*) é ignorada. |
| Corte de agudos (`lowPassHz`) | o **menor** dos dois | Mantém o anti-chiado do *Nightcore* (16 kHz) e o abafado do ambiente. |
| Corte de graves (`highPassHz`), saturação | o **maior** dos dois | O efeito do ambiente (rádio, vinil) aparece por inteiro. |
| Eco (`reverbRoom`, `reverbWet`) | um só eco: sala e mistura de quem tiver o eco **mais forte** (empate = ambiente), no máximo `0,6` | Evita somar dois ecos e embolar o som; o *Ultra Slowed* não perde a catedral para o quartinho do *Phonk*. |
| Graves (`bassBoostDb`) | se o ambiente **corta** graves (rádio), vale o corte; senão o **maior**, no máximo `+7 dB` | Proteção contra distorção; o *limiter* continua no fim da cadeia. |
| Médios, agudos, 8D | do ambiente | O ambiente define o "timbre". |

**Dados:** novo campo opcional `ambienceId` (`null` por padrão) em `AudioSettings`. O `presetId` continua sendo o de velocidade. Configurações antigas (sem o campo) continuam válidas. A memória por música, os presets personalizados e o JSON de exportação guardam a combinação.

**Interface (popup, mesma linha da [`design.md`](design.md)):** a grade dos 13 presets fica igual. Quando um preset de velocidade está ativo, aparece embaixo a fileira **"Misturar com ambiente:"** com os chips `Nenhum · Lo-Fi · Abafado · Debaixo d'Água · Rádio · Graves · 8D · Shopping Vazio · Show ao Vivo · Phonk` (e depois `Cassete · Chuva`). O selo do preset ativo mostra o nome junto (ex.: **Nightcore + Debaixo d'Água**). Escolher um ambiente direto na grade continua funcionando como hoje (sozinho).

- [x] **Etapa 6.0 — 3 ambientes novos só no catálogo:** **Shopping Vazio**, **Show ao Vivo** e **Phonk** em `packages/audio-presets` (13 → 16 presets oficiais), com o espelho Python (`audio_presets.py` + paridade), o catálogo do APK (`build:android-assets`) e os textos "13 presets" atualizados. Testes: limites, pico com o *limiter*, e ajuste de ouvido no navegador. **Feito:** `empty-mall` (catedral 0,55, passa-baixa 7 kHz), `concert-hall` (salão 0,42) e `phonk-drive` (+6,5 dB de grave, saturação 0,42), velocidade 1,0× (a velocidade vem da mistura da 6.1); `official-presets.json`, schema, Python (`audio_presets.py`, descrições do Auto-BPM, teste de pico ≤ -1 dBFS), APK (catálogo e lista da Bolha → SlowCore) e resumos da grade/gaveta. Ouvido no navegador: Shopping Vazio e Phonk aprovados; Show ao Vivo aceito como está.
- [x] **Etapa 6.1 — Pacote `audio-presets`:**
  - `SPEED_PRESET_IDS`, `AMBIENCE_PRESET_IDS` e `combinePresets(speedId, ambienceId)` com as regras acima.
  - Rótulo `combinedPresetLabel()` (ex.: "Nightcore + Debaixo d'Água").
  - Campo `ambienceId` no tipo, em `clampAudioSettings`/validação, em `areAudioSettingsEqual` e em `schema/audio-settings.schema.json`.
  - Paridade Python: campo opcional em `apps/studio/backend/app/schemas/audio_presets.py` e `test_schema_parity.py`.
  - Testes Vitest: todas as combinações passam na validação; Nightcore + qualquer ambiente mantém `lowPassHz ≤ 16000`; graves nunca passam de `+7 dB`; `combinePresets(x, null)` é idêntico ao preset `x` de hoje.
  - **Feito:** 6 velocidades × 9 ambientes = 54 combinações (`tests/combinations.test.ts`, 15 testes); `combinePresets('normal', ambiente)` devolve o ambiente sozinho; `ambienceId` só é mantido junto de um preset de velocidade e fica fora do JSON quando vazio (TS e Python, `exclude_if`), então dados antigos não mudam. O `combine_presets()` em Python fica para a 6.6.
- [x] **Etapa 6.2 — Popup da extensão:**
  - Fileira **Misturar com ambiente** em `PresetGrid.tsx` e `handleSelectAmbience` em `popup/App.tsx`.
  - Mensagem `SET_GLOBAL_SETTINGS` levando a combinação; `background/storage.ts` lembrando o último ambiente, a memória por música e o atalho de teclado (alternar).
  - "Salvar como personalizado" partindo da combinação.
  - Testes Vitest (seleção, troca, memória por música, compatibilidade com dados antigos).
  - Teste manual no YouTube e YouTube Music no Chrome/Edge.
  - `design.md` atualizado.
  - **Feito:** fileira **Misturar com ambiente** em `PresetGrid.tsx` (só com preset de velocidade ligado; selo com o nome combinado no topo), `handleSelectAmbience` e troca de velocidade mantendo o ambiente em `popup/App.tsx`; `mergeSettingsPatch` (um preset novo não herda a mistura antiga), `lastActiveAmbienceId` e atalho **Ligar** voltando na última mistura em `background/storage.ts`, `router.ts`, `content/index.ts` e no armazenamento do APK (`androidStorage.ts`, `injectEntry.ts`); lembrança por música guarda a mistura. Testes: 3 do popup e 5 do armazenamento. Testado pelo usuário no navegador: funciona.
  - **Pendência visual:** o visual da fileira precisa melhorar; fica para a revisão visual que o usuário vai fazer mais à frente.
- [x] **Etapa 6.3 — Gaveta flutuante e Arquivo Local:**
  - A mesma fileira na gaveta em *Shadow DOM* (`content/floatingOverlay.ts`, que também serve o `m.youtube.com` e as abas WebView do APK).
  - A mesma fileira na aba **Arquivo Local** (`LocalStudioApp.tsx`).
  - Exportação WAV com a combinação no nome do arquivo (ex.: `musica - Nightcore + Debaixo d'Agua.wav`).
  - Teste da renderização offline para medir pico ≤ -1 dBFS nas piores combinações (*Ultra Slowed + Graves*, *Nightcore + Rádio*).
  - **Feito:** fileira e selo da mistura na gaveta (`buildMixRow` + callback opcional `onSelectAmbience`, ligado em `content/index.ts` e `android/injectEntry.ts`); regras de seleção compartilhadas em `shared/presetSelection.ts` (popup, gaveta e Arquivo Local); no Arquivo Local a mistura vale também no modo Automático (`mixAmbienceIntoSettings` no pacote, que mantém a velocidade ajustada pelo BPM). Nome do WAV no formato seguro `musica-nightcore+underwater.wav` (ids, sem acentos nem espaços). Pico medido nas 54 misturas com o motor Python, sinal de teste com grave forte: todas abaixo de -1 dBFS; a maior foi *Ultra Slowed + Áudio 8D* com -1,55 dBFS. Testado pelo usuário no navegador: funciona.
  - **Correção junto:** o aviso "AudioContext was not allowed to start" na página de erros da extensão (autoplay sem clique) deixou de aparecer: no navegador o áudio só tenta religar sozinho depois de um clique na página; o APK continua religando sozinho (WebView libera áudio sem toque).
- [x] **Etapa 6.4 — Efeitos novos Fita Cassete, Chuva e Tempestade (extensão + Arquivo Local):**
  - Campos novos no pacote (`wowFlutter`, `tapeHiss`, `rainLevel`, `stormLevel`, com limites e padrão 0) e os presets `cassette`, `rain` e `storm` (16 → 19). Trocar de preset limpa a textura do anterior (a chuva não "gruda").
  - Fita: atraso modulado (*wow* ~1,6 % + *flutter*) e chiado gerado por código bem baixo, que some na pausa.
  - Chuva/Tempestade: análise das versões *rain* de referência (separação de voz com Demucs na GPU): a chuva fica 19–37 LU abaixo da música, com graves cortados e agudos suaves. Prévias A/B aprovadas de ouvido: **14 LU abaixo da música, sem abaixar nos picos**. Loops CC0 (Ylmir e kindland, créditos em `apps/extension/public/textures/CREDITOS.md`) gerados por `apps/extension/scripts/build_rain_textures.py` (corte < 250 Hz e > 10 kHz, emenda de 2 s, Opus 64 kbps, ~550 KB juntos). Ao vivo um medidor acompanha o volume da música: a primeira medida já vale, a chuva desce rápido quando a música acalma (~0,8 s) e sobe com calma quando ela cresce (~2,5 s), e segue na hora o volume/mudo do player (correção do teste de ouvido: a média lenta de 4 s deixava a chuva alta por ~18 s depois de um refrão). No WAV exportado vale o volume médio da faixa. Testado pelo usuário na extensão: ficou bom.
  - Limites conhecidos: no Modo Compatibilidade (*tabCapture*) o chiado/chuva continua com o vídeo pausado; o motor Python ganha as texturas na 6.6.
- [x] **Etapa 6.5 — APK:**
  - `npm run build:android-assets` levando o catálogo novo (19 presets) e os loops de chuva (`assets/textures/`).
  - Chuva e Tempestade no APK (abas YouTube, YT Music, Web e Arquivo Local): sem `chrome.runtime`, a página pede o loop pela ponte `SlowCoreAndroid.readTextureBase64` (só os dois arquivos da lista; evita CORS/CSP do YouTube). Conferido no moto g05 pelo depurador do WebView: os dois loops chegam e decodificam (~0,4 s na primeira vez).
  - Chips da Bolha (*Slowed/Nightcore/Sped Up → abre no SlowCore*) levando o ambiente já escolhido na Bolha (Lo-Fi, Debaixo d'Água, Rádio Antigo, Bass Boost): `WebHandoffPlanner.ambienceFromBubble` + extra `HANDOFF_AMBIENCE` + `ambienceId` no JSON, combinado por `combinePresets` em `handoffPreset.ts`. O aviso mostra "Slowed + Debaixo d'Água".
  - A Bolha (efeitos nativos sobre outros apps) continua sem Fita/Chuva: o Android não deixa somar som ao áudio de outro app.
  - **Correção junto:** o chip do ambiente escolhido na fileira "Misturar com ambiente" da gaveta (APK e computador) não ficava roxo: a regra comum `.sc-tab` vinha depois e apagava a cor. Agora `.sc-tab.sc-tab--mix-active` usa o mesmo roxo do popup.
  - Conferência no moto g05: chuva, Bolha com ambiente e chip roxo testados pelo usuário, funcionando.
- [x] **Etapa 6.6 — Estúdio V3:**
  - `combine_presets()` / `mix_ambience_into_settings()` em Python (`app/dsp/combinations.py`), espelhados. Paridade conferida contra `packages/audio-presets/schema/preset-combinations.json`, gerado pelo TypeScript (`buildPresetCombinations`, 7 × 13 = 91 misturas, todas iguais). Correção junto: o `clamp_audio_settings` do Python descartava o `ambienceId`.
  - Modo Automático do Estúdio e do lote: a velocidade vem do BPM e o ambiente escolhido continua junto (`apply_ambience_after_auto` no `pipeline.py`).
  - Fita Cassete, Chuva e Tempestade no motor Python (`app/dsp/textures.py`): mesmo *wow/flutter* e chiado da extensão; chuva e tempestade com os mesmos loops CC0 (`apps/extension/public/textures`, fonte única), 14 LU abaixo do volume médio da música, antes da normalização e do limiter.
  - Fileira "Misturar com ambiente" na tela principal do Estúdio (abaixo dos presets, só com preset de velocidade) e seletor "Misturar com ambiente" no lote.
  - Prévias do motor Python (Slowed + Chuva, + Tempestade, + Fita Cassete) aprovadas de ouvido pelo usuário.
- [x] **Etapa 6.7 — Fechamento:** README, CHANGELOG (release `v0.9.0-ambientes`), [ADR 007](decisoes/007-misturas-e-texturas-de-ambiente.md) (regras de mistura e texturas), extensão/Estúdio `0.5.0`, APK `0.9.0` (`versionCode 7`), tag `v0.9.0-ambientes`.

---

## Fase 7 — Misturar até 2 ambientes (ex.: *Slowed + Bass Boosted + Chuva*) e personalizados na mistura

**Objetivo:** permitir o formato mais comum dos vídeos que inspiram o projeto (*slowed + reverb + bass boosted + rain*): um preset de velocidade com **até 2 ambientes**, sem embolar o som nem estourar volume. Também deixa um **preset personalizado de velocidade** (família Slowed/Nightcore) receber ambiente. Análise de viabilidade feita em 2026-12-09 sobre os valores reais do catálogo.

**Por que não "qualquer ambiente com qualquer ambiente":** dois ambientes querem mexer nos mesmos ajustes. Rádio Antigo corta graves abaixo de 380 Hz (−5,5 dB) e Bass Boosted soma +7 dB: o grave some e sobra distorção. Abafado + Debaixo d'Água empilham cortes de 950 Hz e 520 Hz e viram lama. Dois ecos não somam (a regra é um só eco), então o segundo seria ignorado em silêncio. Phonk + Rádio empilham saturação (0,42 + 0,45) e o som fica rasgado.

**Grupos (um ambiente por grupo, no máximo 2 ambientes):**

| Grupo | Ambientes | O que ele define na mistura |
|---|---|---|
| **Timbre** | `lofi`, `muffled`, `underwater`, `vintage-radio` | médios, agudos e cortes (o "jeito" do som) |
| **Lugar** | `empty-mall`, `concert-hall`, `8d-audio` | eco e movimento 8D |
| **Grave** | `bass-boost`, `phonk-drive` | graves e saturação |
| **Fita** | `cassette` | *wow/flutter* e chiado |
| **Chuva** | `rain`, `storm` | camada de chuva |

**Pares bloqueados mesmo em grupos diferentes:** Rádio Antigo + Bass Boosted/Phonk (contraditórios) e Debaixo d'Água + Chuva/Tempestade (a chuva entra depois dos filtros e ficaria nítida sobre a música submersa; *Quarto ao Lado + Chuva* continua liberado: "música no quarto, chuva na janela"). Com isso ficam 51 pares possíveis (66 pares − 11 do mesmo grupo − 4 bloqueados); com os 6 presets de velocidade são 306 misturas novas, e o arquivo de paridade passa de 91 para 448 itens (7 × (1 + 12 + 51)).

**Regras da mistura de 2 ambientes (fonte única em `packages/audio-presets`, a ordem dos cliques não muda o resultado):**

| Ajuste | Regra |
|---|---|
| Velocidade e tom | do preset de velocidade (igual à Fase 6) |
| Corte de agudos | o **menor** de todos (mantém o anti-chiado do Nightcore) |
| Corte de graves, saturação | o **maior**; saturação com teto (a definir no teste de pico, ~0,45) |
| Eco | um só eco, o mais forte, no máximo `0,6` (igual à Fase 6) |
| Graves | o maior, no máximo `+7 dB` (pares que cortam grave com os que somam ficam bloqueados) |
| Médios e agudos | do ambiente do grupo **Timbre**; sem Timbre, do outro ambiente na ordem fixa dos grupos |
| 8D | ligado se algum ambiente liga |
| Texturas | as dos dois (ex.: Fita + Chuva tocam juntas) |

**Dados:** novo campo opcional `secondAmbienceId` em `AudioSettings`, sempre guardado na ordem fixa dos grupos (então *Bass + Chuva* e *Chuva + Bass* geram o mesmo dado). `ambienceId` continua igual, e dados antigos continuam válidos. Mistura de 1 ambiente fica **idêntica** à de hoje (as 91 do `preset-combinations.json`). *Normal* + 2 ambientes usa velocidade 1,0×; *Normal* + 1 ambiente continua igual a hoje.

**Interface:** a fileira **Misturar com ambiente** vira multisseleção de até 2 chips (toque liga/desliga, **Nenhum** limpa). O chip que não combina com o já escolhido fica apagado, com o motivo no toque/título ("Não combina com Rádio Antigo"). Nome combinado: "Slowed + Bass Boosted + Chuva"; nos espaços curtos (selo da gaveta no celular) encurta com "…" e mostra o nome inteiro no título. Nome do WAV: `musica-slowed-reverb+bass-boost+rain.wav`.

**Fora desta fase:** 3 ou mais ambientes, ambiente **personalizado** como chip da mistura e controles de Chuva/Fita no Ajuste fino (precisam de decisões próprias: o personalizado tem velocidade própria, mora em 3 lugares diferentes e pode ser apagado).

- [x] **Etapa 7.0 — Pacote `audio-presets`:** (pares no `schema/preset-pair-combinations.json`, 306 misturas; teto de saturação `0,45`)
  - `AMBIENCE_GROUPS`, `BLOCKED_AMBIENCE_PAIRS`, `canCombineAmbiences(a, b)` com o motivo do bloqueio.
  - `combinePresets(speedId, ambienceId, secondAmbienceId?)` e `mixAmbienceIntoSettings` com 2 ambientes, ordem fixa e as regras acima; `combinedPresetLabel` com 2 ambientes.
  - Campo `secondAmbienceId` no tipo, *clamp* (só vale com o primeiro, de outro grupo e par liberado), `areAudioSettingsEqual`, schema e `mergeSettingsPatch` (preset inteiro limpa os dois).
  - `buildPresetCombinations` com os pares; testes: as 91 misturas de hoje sem mudança, ordem não importa, pares bloqueados recusados, texturas somadas.
- [x] **Etapa 7.1 — Python e segurança de volume:** (`app/dsp/ambience_groups.py`; 306 misturas iguais ao TS; 9 piores misturas entre -3,0 e -9,9 dBFS, teto de saturação `0,45` mantido) espelho em `app/dsp/combinations.py` + paridade com o JSON gerado; *clamp* do Python com `secondAmbienceId`; teste de pico das piores misturas (ex.: *Ultra Slowed + Bass Boosted + Fita*, *Nightcore + Lo-Fi + Chuva*, *Ultra Slowed + Phonk + 8D*) abaixo de -1 dBFS, ajustando o teto de saturação se preciso.
- [x] **Etapa 7.2 — Prévias de ouvido (antes das telas):** 7 prévias aprovadas pelo usuário em 2026-12-09 sem ajuste de regra (picos ≤ −1 dBFS). 6–8 prévias pelo motor (ex.: *Slowed + Bass Boosted + Chuva*, *Lo-Fi + Chuva*, *Lo-Fi + Fita*, *Quarto ao Lado + Chuva*, *Nightcore + 8D + Fita*), aprovadas pelo usuário; ajustes de regra entram aqui.
- [x] **Etapa 7.3 — Popup da extensão:** (`toggleAmbienceForCurrent` / `getAmbienceChipState`: tocar de novo desmarca, mesmo grupo troca, bloqueado ou 3º fica apagado com o motivo; `lastActiveSecondAmbienceId` no atalho Ligar) multisseleção de até 2, chips bloqueados com motivo, nome combinado, memória por música e atalho **Ligar** guardando os dois ambientes; regras de seleção em `shared/presetSelection.ts`.
- [x] **Etapa 7.4 — Gaveta flutuante (computador e APK) e Arquivo Local:** (chips apagados com `sc-tab--mix-disabled`; WAV `musica-slowed-reverb+bass-boost+rain.wav`) mesma multisseleção, selo encurtado, modo Automático mantendo os dois ambientes, nome do WAV com os dois.
- [x] **Etapa 7.5 — APK:** catálogo novo nos assets e APK instalado no moto g05; na gaveta do YouTube dentro do app, *Slowed + Bass Boosted + Chuva* ficou ativo (0,85×), com chips que não combinam apagados e o motivo no título, salvo no armazenamento do app (inclusive para o atalho Ligar). A Bolha continua mandando **um** ambiente no *handoff*, porque escolhe um preset por vez (decisão do usuário: o foco é o app). Observação de 2026-12-09: o moto g05 tem o **Dolby (DAP)** ligado na saída global do aparelho (`dolby_dap_state=1`), o que deixa o eco do Slowed mais aparente que no PC; o som do SlowCore em si é o mesmo.
- [x] **Etapa 7.6 — Estúdio V3:** (regra de toque única no pacote: `toggleAmbienceSelection` / `getAmbienceChipStatus` / `getSelectedAmbiences`, usada pela extensão, APK e Estúdio; lote com `#batch-second-ambience`) fileira multisseleção na tela principal e segundo seletor no lote (desativado quando o par não combina); modo Automático do Estúdio e do lote mantendo os dois.
- [x] **Etapa 7.7 — Personalizado de velocidade + ambiente:** (pacote: `mixAmbienceIntoCustomSettings`, `toggleCustomAmbience`, `getCustomSelectedAmbiences`, `customBaseSettings`, `isSpeedCustomPreset`; personalizado mexido à mão esconde a fileira; salvar tira a marca de mistura e guarda só o som) preset salvo da família Slowed/Nightcore mostra a fileira de mistura (popup, gaveta, Arquivo Local, APK e Estúdio). O ajuste guarda de qual personalizado veio, para que **Nenhum** volte exatamente ao personalizado original; personalizado da família Ambiente não mistura (fica para depois).
- [x] **Etapa 7.8 — Fechamento:** ([ADR 008](decisoes/008-ate-dois-ambientes-e-personalizados.md); extensão/pacote/Estúdio `0.6.0`; APK `versionCode 8` / `0.10.0`; tag `v0.10.0-dois-ambientes`) ADR 008 (grupos, bloqueios e regras), README, CHANGELOG, versões da extensão/Estúdio e do APK, tag.

---

## Fase 8 — Bolha com até 2 ambientes (depois de fechar a Fase 7)

**Objetivo:** levar a mistura de até 2 ambientes para a **Bolha** (efeito sobre outros apps). Análise de 2026-12-09: sobre outros apps o Android só deixa aplicar **eco e equalização** (`EnvironmentalReverb`/`PresetReverb` + `Equalizer`/`DynamicsProcessing`/`BassBoost`); velocidade, saturação e 8D já são ignorados com aviso honesto. Por isso nem todo ambiente cabe na Bolha:

| Ambiente | Na Bolha | Como |
|---|---|---|
| Lo-Fi, Quarto ao Lado, Debaixo d'Água, Rádio Antigo, Bass Boosted | Sim | Os 2 ambientes viram **um** equalizador e **um** eco (mesmas regras, grupos e bloqueios da Fase 7) |
| Shopping Vazio, Show ao Vivo | Sim (chips novos) | Eco grande + equalização |
| Phonk | Em parte | Só o grave; a saturação continua no aviso de "só no SlowCore" |
| Chuva, Tempestade | Sim (testado na Etapa 8.2) | A Bolha toca o loop CC0 **ao lado** da música, como som próprio do SlowCore (não dá para somar dentro do áudio de outro app) |
| Fita Cassete, 8D | Não | Precisam mexer no próprio áudio; continuam completos no app e, no futuro, talvez no Modo Estúdio |

**Limites conhecidos:** a chuva da Bolha tem **volume fixo com controle** (acompanhar a música exigiria ouvir o áudio do aparelho, com permissão de gravar áudio); alguns apps podem pausar ou abaixar quando outro som toca junto, o que precisa de teste no aparelho. Sobre outros apps continua sem velocidade (só o Modo Estúdio muda velocidade).

- [x] **Etapa 8.0 — Regras em Kotlin:** (`audiofx/AmbienceMixRules.kt`; pacote: `combineAmbiencesForBubble`, `bubbleAmbienceLabel`, `buildBubbleAmbienceRules` → `schema/bubble-ambience-mixes.json` com grupos, 66 pares com motivo e 12 + 51 misturas; 1 ambiente fica igual ao de hoje; `shortLabel` no catálogo nativo) grupos, pares bloqueados e mistura de 2 ambientes sobre **Normal** (sem velocidade) em `audiofx/`, com teste JUnit de paridade contra um arquivo gerado pelo pacote `audio-presets` (fonte única).
- [x] **Etapa 8.1 — Chips da Bolha:** (conferido no moto g05 em 2026-12-09: *Debaixo d'Água + Bass Boost* ativo com graves +7 dB, chips que não cabem apagados, o motivo aparece **dentro do painel** — um Toast ficava escondido atrás da Bolha —, a mistura volta igual ao reabrir e o chip Slowed abriu o YT Music com *Slowed + Debaixo d'Água + Bass Boost* a 0,85×; chip novo também para **Quarto ao Lado**, que cabe na Bolha) multisseleção de até 2 (toque liga/desliga, mesmo grupo troca, par bloqueado apagado com o motivo); chips novos Shopping Vazio, Show ao Vivo e Phonk; nome combinado na notificação; *handoff* para o app levando os 2 ambientes (`HANDOFF_AMBIENCE` + segundo extra validado).
- [x] **Etapa 8.2 — Chuva ao lado da música (teste):** (resultado no moto g05 em 2026-12-09: **Spotify, YouTube Music e YouTube continuaram tocando** com a chuva junto — nenhum pausou nem foi abaixado, a fila de foco ficou só com o app de música; chips **Chuva** e **Tempestade** na Bolha, controle *Volume da chuva* 0–100 % em passos de 5 %, ganho com teto 1 a partir do volume típico do streaming (−14 LUFS, nível 0,5 = 14 LU abaixo); a chuva **pausa e volta junto com o app de música** pelos players ativos que o Android mostra a qualquer app — o player da chuva leva uma marca para não contar a si mesmo — e não toca por cima do player do SlowCore, que já tem a chuva dele; loop sem emenda com dois players encadeados) loop de Chuva/Tempestade tocado pela Bolha sem pedir foco de áudio, volume com controle e teto seguro; conferir no moto g05 se Spotify, YouTube Music e YouTube não pausam nem abaixam. Se pausarem, a chuva fica fora da Bolha e isso vira registro no ADR.
- [x] **Etapa 8.3 — Fechamento:** ([ADR 009](decisoes/009-bolha-dois-ambientes-e-chuva.md), CHANGELOG `v0.11.0-bolha-ambientes`, APK `versionCode = 9` / `0.11.0`) ADR 009, README, CHANGELOG, versão do APK, tag.

## Fase 9 — Troca de estilo por IA: pesquisa, começando pelo Lo-Fi

**Objetivo:** fazer a troca de estilo do Estúdio V3/V4 soar **orgânica, harmoniosa e profissional** (algo que dê para pôr numa playlist), começando só pelo **Lo-Fi**. O motor atual (ACE-Step 1.5 Turbo + voz original colada) já não faz só ruído, mas a voz não "conversa" com a base. O plano completo, com a viabilidade (pesquisa rápida: viável tentar, sem garantia; ~50–60 % de chance de bater a meta só na RTX 3060), hipóteses, régua de escuta às cegas, uso do Colab como laboratório e fontes, está em [`plano-pesquisa-estilo-lofi.md`](plano-pesquisa-estilo-lofi.md).

- [ ] **Etapa R0 — Teste de "seguir ou parar":** nas 8 faixas de teste locais (T1–T8, nomes fora do Git), trechos de 30 s comparados às cegas: G0 motor de hoje; G1 ACE-Step 1.5 base 2B na tarefa **"complete"** só com a voz (RTX 3060); G2 o mesmo com o modelo XL (Colab); G3 Plano B "Lo-Fi de produtor" sem IA generativa (voz e harmonia originais + bateria Lo-Fi nova na grade). Seguir só se algum ganhar do G0 por ≥ 1 ponto em Harmonia e Encaixe com "playlist sim" em ≥ 3 de 8; se nenhum ganhar por ≥ 0,5, parar e registrar em ADR. *Andamento:* escuta às cegas feita (resultados em [`pesquisa-estilo-lofi.md`](pesquisa-estilo-lofi.md)). G0 3,3/3,4, G3 3,3/3,7 (Harmonia/Encaixe) e G1 descartado: a tarefa `complete` da versão `diffusers` só gera ruído. Na R0b: o G1 pelo código oficial também só gera ruído (a IA não cria base a partir de voz sozinha) e o híbrido G4 empatou com o G0. **Resultado: parar a pesquisa longa (R1–R5)**; o G0 segue como motor, bom em músicas calmas com batida firme. Próximo passo pendente com o usuário: ADR 010 e ajustes pequenos no G0. Depois de três pesquisas (análise crítica, ferramentas e estudo de pares original × Lo-Fi), a **R0c** testa o "G0 regulado": G5m (só mixagem de produtor sobre a base do G0) e G5 (guia sem voz + texto novo + força 0,65 + mixagem de produtor). Resultado da R0c: a **mixagem de produtor (G5m) ganhou do G0** em todos os critérios (3,7/4,3/4,4 contra 3,3/3,6/3,7; "playlist sim" em 3 de 7 contra 0). A geração nova (G5) ficou dividida. **Levado ao app:** a receita `lofi-chillhop` usa a mixagem de produtor (`app/ai/producer_mix.py`), e o ACE-Step gera com 6 s de folga e corta, para a base não sumir no fim. Conferido em 2 músicas inteiras pelo motor do app: energia acima de 2 kHz em 1,5–2,4 % (produtores: 1,8 %). **Música inteira (P1) liberada:** o teto do ACE-Step passou de 120 s para 600 s, e o painel ganhou a opção "Música inteira (até 10 min)". Medido na RTX 3060: uma música de 3 min 46 s levou 1 min 48 s, e uma de 6 min 45 s levou 2 min 45 s, com pico de 8,5 GB de VRAM. A base acompanhou a energia da original do começo ao fim, sem buracos no meio. **Aviso de aptidão (P3) feito:** o painel mostra "Combina com Lo-Fi?" com base na voz estridente e na música agitada. Ele bateu com as 7 notas da R0c, mas foi calibrado em poucas faixas. **R0d montada:** 3 versões pelo motor do app (referência, guia sem voz, força 0,65), já com medidas, e a escuta às cegas pronta em `data/lofi-r0/escuta-r0d/`. **R0d concluída:** nenhuma variante ganhou com folga, então o app fica como está. A guia sem voz ganhou com folga nas 2 músicas mais difíceis e perdeu nas calmas (hipótese H7). **R0e (H7) concluída:** a guia sem voz ganhou em 7 de 9 músicas agitadas ou de voz forte e perdeu nas 3 calmas. Agora o painel liga essa opção sozinho quando o aviso diz "Pode funcionar" ou "Difícil". Em aberto: escutar as músicas inteiras.
- [ ] **Etapa R1 — O que faz soar Lo-Fi** (só se a R0 aprovar "seguir"): pesquisa de produção (fóruns, blogs, tutoriais, análise de *covers* Lo-Fi): ritmo, batida, acordes, instrumentos, voz, mixagem → "receita Lo-Fi".
- [ ] **Etapa R2 — Caminhos técnicos:** refazer com IA, acompanhamento a partir da voz, geração presa a acordes/batida, montagem "de produtor" em MIDI e híbrido → escolher 2–3.
- [ ] **Etapa R3 — Ferramentas:** separação, grade, acordes, melodia, geração, instrumentos, voz, master e texto → vencedor de cada peça (qualidade, VRAM, tempo, licença).
- [ ] **Etapa R4 — Provas de conceito:** experimentos E1–E6 de 30 s com escuta às cegas; meta: Harmonia e Encaixe ≥ 4 e "Playlist? sim" em 6 das 8 faixas.
- [ ] **Etapa R5 — Decisão:** ADR 010 com o motor novo (incluindo regerar trecho e pedido em texto) e as micro-etapas de implementação.
- [x] **Manual de novo estilo:** [`manual-novo-estilo.md`](manual-novo-estilo.md) mostra o caminho em etapas E0–E7 para Jazz, Rock, Funk etc., com as 12 lições do Lo-Fi, o mapa de "medida dos pares → mixagem" e os pontos de partida por estilo. O modelo para preencher é [`modelo-pesquisa-estilo.md`](modelo-pesquisa-estilo.md). Os scripts do laboratório (`lofi_r0.py` com `LOFI_R0_STYLE` e o comando `app`; `lofi_pares.py` com `PARES_WORK` e `PARES_VERSAO`) servem para qualquer estilo.

## Fase 10 — Repetir música e trecho

**Objetivo:** ouvir a mesma música várias vezes sem o YouTube pular para o próximo vídeo, e repetir só um pedaço (ex.: do 0:10 ao 0:30). O YouTube no PC tem "Repetir" escondido no menu do botão direito e o YouTube Music tem o botão de repetir, mas nenhum dos dois repete **um trecho**. Na interface os nomes são **"Repetir música"** e **"Repetir trecho"**, nunca "A-B", porque "Comparar A/B" já é o botão original × com efeito.

- [x] **Etapa 10.1 — Lógica e controle do vídeo:** (`src/shared/loopRange.ts`, `src/content/loopController.ts`) trecho com mínimo de 1 s, dentro da música e trocado se vier invertido; "Repetir música" usa o `loop` do próprio `<video>` (reserva no `ended`), o trecho volta ao início conferindo a cada 50 ms; anúncios ficam de fora.
- [x] **Etapa 10.2 — Mensagens e "Lembrar música":** `SET_LOOP` / `MARK_LOOP_POINT` na aba, `SET_TAB_LOOP` / `MARK_TAB_LOOP_POINT` pelo serviço da extensão; status com repetição, tempo e duração; a repetição é guardada junto com a música lembrada (campo opcional, dados antigos valem) no PC e no celular; troca de música zera, a não ser a lembrada.
- [x] **Etapa 10.3 — Popup e gaveta:** bloco **Repetir** com "Repetir música", "Marcar início" / "Marcar fim", campos de início e fim (`1:05`, `65`), "Repetir trecho" e "Limpar"; âmbar quando ligado; na gaveta do YouTube no celular e no YouTube dentro do app.
- [x] **Etapa 10.4 — Arquivo Local:** loop nativo do Web Audio (`loop`, `loopStart`, `loopEnd`), a posição dá a volta junto, a fila não avança enquanto repete, o trecho zera ao trocar de faixa e aparece destacado na forma de onda. Conferido no navegador: um trecho de 0:05 a 0:09 ficou dando a volta, e "Repetir música" voltou a 0:00 no fim sem parar.
- [x] **Etapa 10.5 — Notificação do app Android:** terceiro botão **Repetir** (ligado/desligado) na notificação e na tela de bloqueio; a `MediaSession` aceita o pedido de repetir de fones e relógios. O botão desliga a repetição se houver alguma ligada, ou liga "Repetir música".
- [x] **Etapa 10.6 — Fechamento:** extensão `0.7.0`, APK `versionCode = 10` / `0.12.0`, CHANGELOG, `design.md` §7, pacotes mobile e assets do APK.
- [x] **Etapa 10.6b — Ajustes depois do primeiro uso:** (extensão `0.7.1`, APK `versionCode = 11` / `0.12.1`) o bloco virou uma linha com "Repetir música" e "Trecho", que abre as opções só quando a pessoa quer, e no popup desceu para baixo dos presets rápidos; ligar com o vídeo já acabado recomeça na hora; com "Repetir música" ligado a música volta a 0:00 0,4 s antes do fim, para a playlist do YouTube / YouTube Music não pular para a próxima.
- [x] **Etapa 10.6c — Chiado no celular:** (extensão `0.7.2`, APK `versionCode = 12` / `0.12.2`) no Android, o som ao vivo passa a usar fila de ~0,1 s (`src/audio/liveContext.ts`) em vez dos ~5 ms padrão. No moto g05 com Bluetooth, as falhas (`AudioContext.playbackStats`) foram a zero em todos os modos com efeito. Encurtar o eco foi testado e descartado: não reduziu a carga. Com o processador sobrecarregado de propósito (Ultra Slowed), as falhas foram 3.754 com 5 ms, 1.018 com 21 ms, 299 com 60 ms e 211 com 80 ms.
- [ ] **Pendência 10.P1 — Ligar "Repetir música" com o vídeo já acabado (Chrome do usuário):** na tela final do YouTube (com os cards dos outros vídeos), ligar "Repetir música" pelo popup ainda não recomeça; só funciona depois de voltar pelo menos 1 s. Conferido pelo usuário na 0.7.1. Num Edge de teste com a mesma 0.7.1 (perfil limpo, vídeo livre), funcionou em todas as rodadas: Normal e Slowed, autoplay ligado e desligado, pelo caminho do popup e depois de recarregar a extensão. Voltar a 0:00 e dar `play()` no `<video>` também funciona no YouTube com a tela final aberta. Próximo passo: descobrir o que é diferente no Chrome do usuário (outra extensão, conta logada, experimento do YouTube) e, se preciso, usar o botão "Assistir de novo" do próprio player do YouTube como reserva.
- [x] **Etapa 10.8 — Notificação completa no Android:** (extensão `0.8.0`, APK `versionCode = 13` / `0.13.0`) barrinha de tempo, anterior, próxima, capa e nome do canal (`playbackDetails.ts`, `PlaybackDetails.kt`, `MediaCommandScript.kt`, `ArtworkLoader.kt`); Repetir e Parar como ações da sessão, porque o Android 13+ ignora os botões da notificação. Conferido no moto g05 com a Minha Playlist: todos os botões, app minimizado, tela apagada e troca automática de faixa. Barrinha também conferida na aba YouTube.
- [x] **Etapa 10.9 — SoundCloud e Bandcamp na aba Web do app:** (extensão `0.9.0`, APK `versionCode = 14` / `0.14.0`) efeitos completos no SoundCloud (`siteMediaHook.ts`, carregado com `addDocumentStartJavaScript`, e `resolveSharedSource` no `MediaController`); Bandcamp só com velocidade e tom, com aviso, em vez de mudo; serviço de mídia vivo entre as faixas (`NEXT_TRACK_GRACE_MS`, `renewFromVisibleApp`). Conferido no moto g05: presets com 0 falhas de som, app minimizado, tela apagada, próxima faixa, pausar e tocar pela notificação. Faixas com DRM do SoundCloud não tocam.
- [x] **Etapa 10.11 — Aviso ao minimizar o YouTube:** (APK `versionCode = 16` / `0.14.2`) `YouTubeLeaveNotice.kt` + `onUserLeaveHint`, no máximo 3 vezes. Conferido no moto g05: aparece ao sair, cabe em 2 linhas, não conta com o vídeo pausado e para após 3 vezes. A notificação também passa a mostrar pausado quando o YouTube para sozinho.
- [ ] **Etapa 10.10 — SoundCloud na extensão do PC:** a extensão roda em um mundo separado da página e não alcança o tocador do site. Avaliar o mesmo gancho no mundo `MAIN`.
- [ ] **Pendência 10.P2 — Troca de faixa sem espera (fila do Arquivo Local no celular):** adiada a pedido do usuário. Medido no moto g05: ~8 s ou mais de silêncio entre uma música e outra, enquanto o app abre e analisa a próxima. Cuidar da memória: uma faixa de 4 min aberta ocupa ~90 MB.
- [ ] **Etapa 10.7 — Estúdio do PC:** o mesmo bloco **Repetir** no player do Estúdio V3.

**Fora desta fase:** o modo Compatibilidade em sites com DRM (`src/compat/mediaRateHook.ts`) não tem canal de mensagens com a página, então não repete.

## Fase 11 — Trocar o efeito fora do app, pela Bolha (concluída)

**Objetivo:** controlar velocidade e ambientes do próprio SlowCore pela Bolha Flutuante com o app minimizado, sem abrir o app e sem pausar a música, além de poder abrir a Bolha automaticamente ao sair do app tocando (opção desligada por padrão). Detalhamento completo em [`plano-fases-11-14.md`](plano-fases-11-14.md).

- [x] **Etapa 11.1 — Página aceita e informa o efeito:** (`effectState.ts`, `androidBridge.ts`, `androidPlaybackControl.ts`, `injectEntry.ts`, `LocalStudioApp.tsx`) `setPreset` e `toggleAmbience` em `__SLOWCORE_ANDROID_CONTROL__` (sem pausar a música), mais `notifyEffectState(json)` reutilizando as regras de mistura de `@slowcore/audio-presets`.
- [x] **Etapa 11.2 — App Android leva o comando e guarda o estado:** (`EffectState.kt`, `MediaCommandScript.kt`, `MediaControlBridge.kt`, `MainActivity.kt`) comandos validados contra IDs do catálogo oficial (sem texto livre no JavaScript) e estado atualizado apenas pela aba que está tocando.
- [x] **Etapa 11.3 — Painel "SlowCore" na Bolha:** (`BubbleMode.kt`, `bubble_panel_app.xml`, `FloatingBubbleService.kt`, `MediaPlaybackService.kt`) bolha recolhida mostra a velocidade atual (`0.85x`), painel lista **Velocidade** e **Ambiente (até 2)** do `PresetCatalog` com motivos em âmbar para bloqueios/Bandcamp e desliga o `AudioEffect` nativo no modo SlowCore (proteção contra efeito dobrado com mix global).
- [x] **Etapa 11.4 — Aparecer sozinha:** (`BubbleAutoShow.kt`, `BubblePrefs.kt`, `MainActivity.kt`, `FloatingBubbleService.kt`, `FloatingBubbleCard.tsx`) chave **"Mostrar a Bolha ao sair do app com música"** (desligada por padrão); abre ao sair com música tocando fora do YouTube/YT Music e com tela acesa, e fecha ao voltar ou ao fim da reprodução somente se abriu sozinha.
- [x] **Etapa 11.5 — Fechamento:** extensão `0.10.0`, APK `versionCode = 18` / `0.15.0`, [`design.md`](design.md) §6.3, [`CHANGELOG.md`](../CHANGELOG.md) e conferência real no moto g05 (Android 15): abertura automática ao sair do app com Minha Playlist tocando (`onStop` aceito em segundo plano com serviço de mídia ativo), bolha em `0.84x` → troca para `Nightcore` (`1.26x`) → soma `Chuva` → recusa `Debaixo d'Água` → troca para `Slowed + Reverb` mantendo `Chuva` (`0.84x`) sem pausar a música, fechamento automático ao voltar ao app (mantendo o efeito selecionado visível no Arquivo Local) e sem abrir quando pausado.

---

## Fase 12 — Várias playlists em aba própria (concluída)

**Objetivo:** transformar a lista única (*Minha Playlist*) em uma aba **Playlists** completa no app Android, mantendo o áudio salvo uma única vez e permitindo organizar em **Favoritas**, **Todas as músicas** e playlists personalizadas com cor, capa, busca, ordem, aleatório e efeito próprio. Detalhamento completo em [`plano-fases-11-14.md`](plano-fases-11-14.md).

- [x] **Etapa 12.1 — Guardar as playlists e proteger contra falha:** (`PlaylistCollectionStore.kt`, `SafeJsonFile.kt`) escrita atômica com cópia de segurança `.bak` nas listas (`playlist.json` e `playlists.json`), `Favoritas` com id fixo e protegida contra exclusão, remoção em cascata ao apagar faixa do aparelho.
- [x] **Etapa 12.2 — Ponte segura e 5ª aba Playlists:** (`res/menu`, `MainActivity.kt`, `androidBridge.ts`) escrita restrita a `SOURCE_LOCAL`, `switchTab` e `getLocalScreen`/`__SLOWCORE_SET_LOCAL_SCREEN__` compartilhando o mesmo `localWebView`.
- [x] **Etapa 12.3 — Tela das playlists e mini tocador:** (`PlaylistsView.tsx`, `PlaylistsShortcutCard.tsx`, `PlaylistDownloadBox.tsx`, `PlaylistMiniPlayer.tsx`, `LocalStudioApp.tsx`) alternância entre Estúdio e Playlists sem pausar a música, cards em 2 colunas com capa automática 2×2 ou capa escolhida, paleta de cores e mini tocador fixo no rodapé.
- [x] **Etapa 12.4 — Dentro da playlist:** (`playlistQueue.ts`, `PlaylistEffectPicker.tsx`, `PlaylistTrackPickerModal.tsx`, `PlaylistQueuePanel.tsx`, `PlaylistsView.tsx`, `LocalStudioApp.tsx`) `shuffleQueue` e `unshuffleQueue` sem repetir até o fim da lista, adicionar várias faixas de uma vez, reordenar (`Organizar`), coração (`Favoritas`), busca sem acentos/maiúsculas por música e canal, e efeito por playlist (oficiais com até 2 ambientes ou personalizado salvo).
- [x] **Etapa 12.5 — Atalho pós-download e fechamento:** (`PlaylistCollectionStore.setTrackMembership`, `PersonalPlaylistManager.resolveDownloadedTrack`, `MainActivity.openAddToPlaylistDialog`, `PlaylistDownloadBox.tsx`, `floatingOverlay.ts`, `injectEntry.ts`) janela nativa **"Adicionar a uma playlist"** após concluir download (segura também pela gaveta do YouTube sem expor escrita à página), docs, `CHANGELOG.md`, extensão `0.11.0`, APK `versionCode = 19` / `0.16.0`. Conferido no moto g05: atualização sem perder faixas, 5 abas legíveis, playlists com efeitos diferentes (`Slowed + Reverb + Chuva` e `Nightcore`), troca de aba e tela apagada sem pausar, persistência após fechar e reabrir o app.
- [x] **Etapa 12.6 — Arquivos do celular:** (`LocalDeviceTrackImporter.kt`, `PersonalPlaylistStore.kt`, `PersonalPlaylistManager.kt`, `MainActivity.kt`, `PlaylistsView.tsx`) botão **"Adicionar do celular"** com seletor nativo do Android (`ACTION_OPEN_DOCUMENT`, sem permissão de armazenamento nem varredura de pastas), leitura de nome, artista, duração, taxa e capa embutida via `MediaMetadataRetriever`, e deduplicação por hash SHA-256 para faixas sem `videoId`. Extensão `0.11.1`, APK `versionCode = 20` / `0.16.1`.

---

## Fases 12 a 14 — Playlists, recomendações e som

Plano completo, com decisões do usuário, arquivos, verificação e limites, em [`plano-fases-11-14.md`](plano-fases-11-14.md). Próxima: **13.1**.

- [x] **Fase 11 — Trocar o efeito fora do app, pela Bolha** (11.1 a 11.5)
- [x] **Fase 12 — Várias playlists em aba própria** (12.1 a 12.6)
- [ ] **Fase 13 — Recomendações para quem ouve offline** (13.1 a 13.5)
- [ ] **Fase 14 — Som e praticidade** (14.1 a 14.7; a 14.1 resolve a pendência 10.P2)

---

## Fase 15 — Letra em quase 100% das músicas

**Objetivo:** buscar a letra em várias fontes, em cadeia, até achar, sempre grátis e sem login, mostrando de onde ela veio e o quanto dá para confiar. Fica de fora o Musixmatch, por risco legal (chave não oficial).

- [x] **Etapa 15.1 — Testar as fontes antes de programar:** amostra de 16 músicas brasileiras achadas por busca no YouTube (de 54 a 470 milhões de visualizações), buscando como o app faz hoje (título do vídeo + canal): **app hoje 4/16**, LRCLIB com metadados do YouTube + duração 5/16 (6/16 somando com a busca atual), **YouTube Music 8/16** (sem login; só o texto, sem o tempo de cada linha), NetEase 1/16 (descartado para o repertório brasileiro), legenda do autor 2/16 e **legenda automática `pt-orig` 12/16**, incluindo as 7 que nenhuma outra fonte achou (texto coerente, sem divisão por verso). Juntando LRCLIB + YouTube Music + legenda do autor + legenda automática: **16/16**. Numa segunda amostra de 15 músicas conhecidas, o LRCLIB acha 15/15 quando recebe artista e título limpos: a falha atual vem da busca com o título do vídeo e o nome do canal.
- [x] **Etapa 15.2 — Busca em cadeia no app:** (`LyricsSourceChain.kt`, `YouTubeMusicLyricsFetcher.kt`, `LyricsOnlineFetcher.getExact/searchFreeText`, `PersonalPlaylistManager.searchLyricsChainAsync`, ponte `requestLyricsChainSearch`, provedor em `lyrics.ts`) ordem: LRCLIB (busca atual → nome e artista limpos do YouTube Music + duração → busca livre) → letra do YouTube Music (texto exato) → legenda automática `*-orig` baixada à parte, sem o áudio (com tempo, marcada como aproximada). Usada no download (com a opção de busca automática ligada) e pela tela nas faixas do YouTube. Conferido no moto g05: música conhecida em 1,3 s (LRCLIB com tempo); faixa com 54 visualizações em 22 s (só a legenda automática existia).
- [x] **Etapa 15.3 — Tela e músicas já baixadas:** (`useTrackLyrics.ts`, `LyricsPanel.tsx`, ranking em `lyrics.ts`) faixas do YouTube usam a cadeia numa busca só (sem as repetições de antes, que custariam ~20 s cada); a tela mostra a origem ("YouTube Music (letra sem tempo)", "Legenda automática do YouTube (aproximada)") e as alternativas trazem a fonte; a legenda automática fica abaixo de qualquer letra exata; vídeo sem legenda automática não roda o baixador de novo por 6 h. As músicas já baixadas ganham letra ao tocar. Extensão `0.15.0`, APK `versionCode = 26` / `0.22.0`. Conferido no moto g05: das 3 músicas do usuário sem letra, 2 ganharam (LRCLIB com tempo e YouTube Music); a 3ª não tem letra em nenhuma fonte nem legenda automática (caso da 15.4).
- [ ] **Etapa 15.4 — Último recurso: letra por IA no PC:** o Estúdio do PC gera a letra com tempo na GPU; o celular usa pela rede de casa. Em duas partes:
  - [x] **15.4.1 — Estúdio transcreve e sincroniza:** (`app/ai/lyrics_transcriber.py`, rotas `GET /api/lyrics/status` e `POST /api/lyrics/transcribe`) separa a voz (Demucs) e usa faster-whisper `large-v3` + stable-ts. Com letra sem tempo (YouTube Music, Letras.mus.br), só **sincroniza** cada linha (texto exato); sem letra, **transcreve**, e os trechos com voz que ficaram sem linha (rap rápido, voz com efeito) são transcritos de novo com o áudio original; frases inventadas em silêncio e repetições em laço são descartadas. Teste real na RTX 3060 com a música da playlist que só o Letras tinha (~5 min): sincronizar 119 de 119 linhas em 28 s (tempos batendo com a transcrição em até 0,3 s); transcrever do zero 120 linhas em 43 s, ~88% das palavras certas. Modelo de ~3 GB baixado da Hugging Face na primeira vez.
  - [x] **15.4.2 — Celular usa o PC:** (`app/lan_bridge.py`, `PcBridgeClient.kt`, `PcLyricsBridge.kt`, `PcAiLyricsRow.tsx`) ponte separada do Estúdio na porta 8766 (descoberta por broadcast UDP na 8767), código de 6 números que vale 10 min, serve uma vez e troca depois de 5 erros; a chave do aparelho fica só como hash em `data/ponte_celular.json`. O celular só fala com IPv4 da rede de casa. Extensão `0.17.0`, APK `versionCode = 28` / `0.24.0`. Conferido no moto g05 + RTX 3060 (mesmo Wi-Fi): o celular achou o PC sozinho, pareou com o código e, pelo botão "Sincronizar com IA no PC", a música de ~5 min com letra do Letras voltou sincronizada (119 linhas) em ~40 s, seguindo a música no Player; o áudio temporário foi apagado do PC. Pedido original: ligação pela rede de casa com pareamento por código; o celular envia o áudio (e a letra sem tempo, se houver) e recebe a letra marcada "gerada por IA, pode ter erros" (sincronizada: "sincronizada por IA").
- [x] **Etapa 15.5 — KuGou na cadeia:** (`KuGouLyricsFetcher.kt`, `LyricsSourceChain.kt`, ranking em `lyrics.ts`) letra com tempo do KuGou (grátis, sem login, formato LRC) depois do LRCLIB, buscando com "artista principal - título" limpos (nome do YouTube Music quando houver) e aceitando só versão com duração parecida. Teste de 2026-12-15: acha músicas internacionais e algumas brasileiras (1 de 8 brasileiras com nome limpo); censura palavrões, então letra com `*` fica abaixo da letra exata do YouTube Music.
- [x] **Etapa 15.6 — Botão "Procurar no Letras":** (`LetrasLyricsPicker.kt`, ponte `openLetrasLyricsPicker`, `LyricsPanel.tsx`) o Letras.mus.br tem a maioria das músicas brasileiras (no teste de 2026-12-15: as 3 da playlist do usuário sem letra e ~9 de 11 músicas do teste), mas não tem API, bloqueia programas e proíbe copiar. Por isso nada automático: o botão abre a página **na frente do usuário** (no APK, numa tela de navegador com "Usar esta letra", que pega o texto da página que ele está vendo; no PC, numa aba nova, e o usuário cola em "Colar / editar"). A letra entra sem tempo (a 15.4 pode sincronizar depois). Extensão `0.16.0`, APK `versionCode = 27` / `0.23.0`. Conferido no moto g05: a música da playlist que não tinha letra em nenhuma fonte ganhou a letra completa (busca → toque na música → "Usar esta letra"); a página do site para celular guarda a letra em `.lyric-content` (no PC, `.lyric-original`) e a tela respeita as barras do sistema do Android 15.

## Fase 16 — Letra acompanha a música

**Objetivo:** não precisar rolar a tela para seguir a letra.

- [x] **Etapa 16.1 — Linha atual no Player:** (`useTrackLyrics.ts`, `LyricsNowLine.tsx`, `MobilePlayerView.tsx`, `LyricsPanel.tsx`, `LocalStudioApp.tsx`) linha que está tocando (e a próxima, mais apagada) logo acima da barra Letra / Fila / Mais; toque abre a aba Letra. A letra é carregada uma vez (hook `useTrackLyrics`) e usada nos dois lugares; a faixa só re-renderiza quando a linha muda e some sem letra sincronizada.
- [x] **Etapa 16.2 — Aba Letra em tempo real:** botão **"Acompanhar"** (ligado ao abrir) mantém a linha atual no centro com rolagem suave só dentro da caixa; rolar a letra (dedo, roda ou barra) desliga sozinho, e tocar no botão volta para a linha atual. A rolagem do app é marcada para não desligar o botão. Extensão 0.14.0, APK 0.21.0 (versionCode 25); conferido no moto g05.

## Fase 17 — Player mais vivo (feita no app nativo)

> **Atualização de 2026-12-24:** os fundos escolhidos foram feitos no app nativo (N7.2), e depois vieram os visuais com história (N7.4 a N7.8). As etapas 17.3 a 17.9 abaixo ficam só como registro; não fazer no app antigo.
>
> **Pausada em 2026-12-17.** A medição da 17.2 mostrou que, no WebView, qualquer animação redesenha a tela inteira. O usuário decidiu construir o app nativo em Kotlin (Fase 18) e fazer os fundos lá (micro-etapas N7.2 e N7.4 de [`plano-app-nativo.md`](plano-app-nativo.md)). O que foi feito na 17.2 fica no app atual com o fundo de antes como padrão.

**Objetivo:** deixar a tela do Player menos parada. Quem dá vida é o **fundo**, feito a partir da capa (cores ou imagem); em alguns, a capa também entra no efeito. Cada efeito pode ser escolhido ou desligado em **Mais → Visual do Player**. Só um fundo roda por vez, e todos param com a tela apagada, o app minimizado ou "Remover animações" ligado no Android.

**Escolhas do usuário** (números dos protótipos):
- **Fundos** (escolhe um): 1 · Cores da capa, 2 · Capa viva, 11 · Profundidade (capa inclina junto), 12 · Chuva no vidro (gotas também na capa), 13 · Horizonte retrô (borda neon na capa), 14 · Estrelas, 16 · Retícula (talvez: decide no teste), 20 · Fumaça, e **Automático** (ideia 4, Clima do efeito: o fundo segue o efeito).
- **Camada extra** (soma com qualquer fundo): 17 · Fita VHS.
- **Na capa:** 6 · Vinil girando. **Modos:** 7 · Modo palco (letra em tela cheia) e 10 · Trecho do clipe em loop.
- **Descartadas:** 3 · Pulso no ritmo, 5 · Letra karaokê, 8 · Ondas ao vivo, 9 · Quadros do clipe, 15 · Lava, 18 · Quarto lo-fi, 19 · Céu da hora do dia.

**Peso:** tamanho do app quase igual (~100 KB de código); só o Trecho do clipe ocupa espaço (2–4 MB por música salva). Bateria com a tela ligada: a estimativa inicial (pouca/média por fundo) foi corrigida pela medição da 17.2: qualquer fundo animado custa parecido no moto g05 e o que pesa é a quantidade de quadros por segundo. Com a tela apagada, zero.

- [x] **Etapa 17.1 — Pesquisa e protótipos:** três rodadas de protótipos interativos (ficam só no PC, fora do Git) e pesquisa sobre Spotify Canvas, Apple Music, YouTube (modo ambiente), custo de animação no navegador, cores da capa, paralaxe pelo sensor e chuva no vidro (fontes nas notas locais da pesquisa).
- [x] **Etapa 17.2 — Base dos fundos:** (`playerVisual/backdropLoop.ts`, `coverPalette.ts`, `playerVisualSettings.ts`, `useBackdropConditions.ts`, `PlayerBackdrop.tsx`) fundo atrás do Player com um laço de desenho só, que para com a música pausada, o app minimizado ou a tela apagada, o Player fora da tela e "Remover animações" (`prefers-reduced-motion`); cores da capa (base, destaque e claro) calculadas numa cópia de 48 px; quadros por segundo salvos na escolha (5 a 30). O padrão continua o fundo de antes; o fundo de teste "cores da capa" é ligado só pelo armazenamento (`slowcore:player-visual:v1`). Conferido no moto g05: as capas baixadas ficam no próprio app e as cores são lidas (capa com fogo → destaque laranja `#e33612`). **Medição de processador** (app + WebView, música tocando): sem fundo animado ~58%; fundo animado a 10 qps ~136%, 20 qps ~196%, 30 qps ~224%; pausado ~21%. Um quadradinho de 4 px mudando 10 vezes por segundo já soma ~55%: no WebView do Android, **cada quadro redesenha a tela inteira**, então o custo vem da quantidade de quadros, quase não do tipo de fundo. `filter: blur` em camada que se move piorava ainda mais e foi trocado por desenho numa tela minúscula esticada.
- [ ] **Etapa 17.3 — Fundos leves, versão de teste:** 1, 2, 11 (sensor de inclinação + capa inclinando com reflexo), 13 (grade na velocidade real do efeito + borda neon na capa) e a camada 17 (VHS).
- [ ] **Etapa 17.4 — Fundos médios, versão de teste:** 12 (chuva no vidro + gotas na capa), 14, 16 e 20, com limite de partículas e desenho em resolução menor.
- [ ] **Etapa 17.5 — Teste real com músicas do usuário (3 ou mais; avisar antes de começar):** no moto g05, cada fundo com capas e efeitos diferentes; ~5 min de tela ligada por fundo medindo processador e aquecimento. O usuário decide o que fica, sai ou muda antes do acabamento. Os nomes das músicas não entram em documentos nem commits.
- [ ] **Etapa 17.6 — Acabamento e Configurações:** ajustes pedidos no teste; **Mais → Visual do Player** com a escolha do fundo, a camada VHS e "Desligar tudo", salvos no aparelho; **Automático**: Normal/Slowed → 11, ambiente Chuva → 12, Nightcore/Sped Up → 13, Lo-Fi/Vinil → camada VHS; testes automáticos da escolha e das pausas.
- [ ] **Etapa 17.7 — Vinil girando (6) e Modo palco (7):** vinil com a velocidade do efeito e parando com a música pausada; modo palco ao tocar na letra, com a letra grande sobre o fundo escolhido.
- [ ] **Etapa 17.8 — Trecho do clipe em loop (10)** — **cancelada pelo usuário em 2026-12-22** (avisar o usuário antes de começar, para ele decidir; as músicas baixadas guardam o link e o `videoId` de origem): pesquisa curta de como baixar só 8–15 s do clipe, sem som e em qualidade baixa, com o baixador que o app já usa; só para Favoritas, desligado no começo, mostrando o espaço usado e com um botão para apagar todos.
- [ ] **Etapa 17.9 — Fechamento:** `docs/design.md`, CHANGELOG, versões da extensão e do APK, release e teste final no moto g05.

## Fase 18 — App nativo em Kotlin

**Objetivo:** um app Android nativo (Kotlin + Jetpack Compose, som nativo sobre Media3), construído ao lado do app atual e reaproveitando o que já existe, com testes de comparação antes × depois em cada parte, principalmente no som. Plano completo em [`plano-app-nativo.md`](plano-app-nativo.md); decisão na [ADR 013](decisoes/013-app-android-nativo-kotlin.md).

- [x] **N0 — Pesquisa e decisões** · [x] **N1 — Referência "antes" do som** · [x] **N2 — Esqueleto do app novo** · [x] **N3 — Código Kotlin compartilhado** · [ ] **N4 — Motor de som nativo** (falta só a bateria fora do cabo) · [x] **N5 — Telas em Compose** · [x] **N6 — Trazer os dados do app antigo** · [ ] **N7 — Paridade e fundos** (falta a N7.3) · [ ] **N8 — Fechamento**
- **Onde paramos e próximos passos:** [`plano-app-nativo.md`](plano-app-nativo.md#onde-paramos-2026-12-24).

- [x] **Pendência 18.P1 — Limitador do motor web deixa o som passar do máximo (app atual e extensão):** medido na N1.2 com o motor da extensão no Chrome. Com música de volume normal (pico −3 dBFS), 54 de 98 misturas de 1 ambiente e 277 de 306 de 2 ambientes passam de −1 dBFS, e 173 das de 2 ambientes passam de 0 dBFS (pior +1,9 dBFS, com 8D + Rádio Antigo ou Phonk). Acima de 0 dBFS o aparelho corta o topo do som (distorção), apesar do aviso "Proteção contra estouro (−1 dBTP) ativas". Causa: o `DynamicsCompressor` do fim da cadeia (−1,5 dB, joelho 3, razão 18) tem ganho automático de ~+0,4 dB e não segura picos. **Corrigido em 2026-12-17:** o compressor passou a começar em −4 dBFS (joelho 0, razão 20, sem o ganho automático), seguido de uma trava fixa (`peakGuard.ts`; também na soma do crossfade). Nas 1.140 renderizações com efeito, nenhuma passa de −1 dBTP (pior −1,13 dBTP, com +12 dB). Números em [`packages/audio-reference/README.md`](../packages/audio-reference/README.md).
- [ ] **Pendência 18.P2 — Cauda do reverb no fim da fila (app nativo):** no app nativo, quando a última música da fila acaba, a cauda do reverb é cortada junto, porque o motor não entrega a cauda depois do fim do fluxo. Entre uma música e outra da fila ela continua. Decidir na N4.9/N5 se o fim da fila deixa a cauda soar (o exportador do motor web já soma `getReverbTailSeconds`).
- [ ] **Pendência 18.P3 — Passagem suave entre taxas diferentes (app nativo):** a passagem suave só mistura músicas com a mesma taxa de amostragem; entre uma de 44,1 kHz (ex.: áudios do WhatsApp, muitos MP3) e uma de 48 kHz (ex.: Opus baixado do YouTube) a troca é a normal, porque o Media3 refaz a saída de som quando a taxa muda. Resolver na N4.9 (ex.: o motor sempre sair na taxa do aparelho, convertendo a entrada).
- [ ] **Pendência 18.P4 — Duração errada em alguns MP3 (app nativo):** MP3 de taxa variável sem o dado de duração no cabeçalho (raro): o app nativo estima o tempo pelo começo do arquivo e erra (90 s aparecem como 0:14), então a onda, o tempo e o pulo saem errados; a música toca até o fim. Ideia: usar a duração que a medição de volume já acha ao ler a música inteira.
