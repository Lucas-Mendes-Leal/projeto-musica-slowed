# Pesquisa: velocidade e tom (Slowed / Nightcore) na Bolha Flutuante

> Data: 2026-12-08 · Contexto: Fase 5B/5C (Caminho C, sem root) · Status: **pesquisas 1 a 3 concluídas; 5C.1 entregue; spike 5C.2 (§14) e motor de tom 5C.3 (§16) concluídos**

## 1. Por que a Bolha (5B) não faz Slowed / Nightcore hoje

A Bolha usa a API `android.media.audiofx` (`DynamicsProcessing`, `Equalizer`, `EnvironmentalReverb`), presa à **sessão de áudio** do outro app.

- Um efeito desse tipo recebe e devolve **o mesmo número de amostras, no mesmo ritmo**. Ele pode mexer no timbre (EQ, eco, limiter), mas não consegue esticar o tempo nem mudar o tom.
  - **Deixar mais lento** exigiria guardar cada vez mais áudio na memória.
  - **Deixar mais rápido** exigiria áudio "do futuro", que o app ainda não tocou.
- O Android não oferece um efeito público de tom (*pitch*). Efeitos próprios dentro do sistema exigem root.
- Por isso o `AudioEffectPresetMapper` marca `velocidade` e `saturação` como ignorados, e a Bolha mostra o aviso: "Sobre outros apps: só Reverb e EQ."

**Conclusão:** o bloqueio vem da arquitetura dos efeitos do Android, não do DRM. O DRM só impede tirar o arquivo de áudio, coisa que o projeto também não faz.

## 2. Como cada app toca o áudio (medido no moto g05, Android 15)

| App | Versão | Player | Captura permitida pelo app? | Aceita velocidade vinda de outro app? |
| :--- | :--- | :--- | :--- | :--- |
| YouTube Music | 9.47.52 | AudioTrack/ExoPlayer, `flags=0xA00` | **Sim** (`ALLOW_AUDIO_PLAYBACK_CAPTURE`, sem `FLAG_NO_MEDIA_PROJECTION`) | **Não** (`actions=2600887`, sem `ACTION_SET_PLAYBACK_SPEED`) |
| Spotify | 9.2.6 | **AAudio** (nativo), `flags=0x0` | **Sim**, pelo manifesto e pelos atributos. Falta confirmar na prática (ver §4). | **Não** (`actions=3025843`) |
| YouTube | 21.47 | tem velocidade própria, 0,25×–2× em passos de 0,05 | **Sim** | **Não** (`actions=8615`). Mas ele **informa** a velocidade escolhida: `PlaybackState.speed=0.75` foi lido. |

- Os 3 apps baixam o áudio em pedaços criptografados (Widevine no Spotify; streaming adaptativo no YouTube). O SlowCore **nunca** toca nesses arquivos.
- O teste no ouvido mostrou que o YouTube a 0,75× **muda o andamento mas mantém o tom**. Isso se chama *time-stretch*. O resultado soa "robótico/travado" e **não** é o Slowed de verdade, em que o tom desce junto, como num disco mais lento.

## 3. O que existe na internet

- **[RootlessJamesDSP](https://github.com/timschneeb/RootlessJamesDSP)** (GPL-3.0) é a prova de que dá para processar o áudio de outro app **sem root**.
  - Usa `MediaProjection` + `AudioPlaybackCaptureConfiguration` para **copiar** o áudio do app.
  - Processa a cópia com o próprio DSP e toca o resultado num `AudioTrack`.
  - **Silencia o original** colocando `DynamicsProcessing` com ganho de entrada de **-200 dB** na sessão do app (`MutedAudioEffectFactory.kt`). É a mesma API que a 5B já usa.
  - Limitações declaradas: apps que bloqueiam captura (Spotify na época, Chrome, SoundCloud), latência maior e conflito com outros apps de efeito.
  - **Não** faz velocidade nem tom.
- **ReVanced "Remove screen capture restriction":** modifica o APK do Spotify. **Descartado**: altera app de terceiro e fere a regra do projeto.
- **Apps de velocidade** (Music Speed Changer, PlayerGear, pitcher) só funcionam com arquivos que eles mesmos abrem. Nenhum muda a velocidade de outro app sem root.
- **`MediaController.TransportControls.setPlaybackSpeed`** (API 29) só funciona se o app anunciar `ACTION_SET_PLAYBACK_SPEED`. Nenhum dos três anuncia.
- **[Signalsmith Stretch](https://github.com/Signalsmith-Audio/signalsmith-stretch)** (MIT, C++11): tom e tempo independentes, de alta qualidade e em tempo real. É o candidato para o nosso DSP nativo (NDK). Já o SoundTouch é LGPL.
- **Android 14+:** o consentimento da captura vale **uma sessão**, e o token não pode ser reutilizado ([docs](https://developer.android.com/media/grow/media-projection)). O Android 15 também esconde notificações durante a captura, a não ser que a opção de desenvolvedor "Desativar proteção de compartilhamento de tela" esteja ligada.

## 4. Proposta própria: "Bolha Estúdio" (captura ao vivo)

A ideia une três peças já comprovadas: a captura e o silenciamento do RootlessJamesDSP, o DSP de tom e tempo do Signalsmith e o `MediaController`, que já controla play/pause desses apps.

### Camada A — o que já existe
EQ, Reverb, Graves e limiter via `AudioEffect`. Sem pedir captura, é o modo leve.

### Camada B — Tom ao vivo (captura + DSP próprio)
1. O usuário toca em "Modo Estúdio" e o Android pede para "Iniciar captura" (uma vez por sessão).
2. O SlowCore **copia** o áudio do app de música e **silencia o original** com `DynamicsProcessing` a -200 dB.
3. A cópia passa pelo nosso motor nativo: tom ±12 semitons, saturação, reverb completo e limiter (proteção auditiva).
4. O resultado toca pelo `AudioTrack` do SlowCore.

Isso libera **tom para cima e para baixo em tempo real** e a saturação do Lo-Fi em YouTube Music, YouTube e, se a captura funcionar no AAudio, Spotify.

### Camada C — Slowed de verdade (tempo e tom juntos) com a "bomba de buffer"
Ao capturar, o app entrega áudio a 1× e o SlowCore toca a cópia mais devagar, por exemplo 0,8× como num vinil. A diferença se acumula num buffer.

1. Quando o buffer passar de cerca de 6 s, o SlowCore **pausa o app** via `MediaController`.
2. Quando o buffer cair para cerca de 2 s, ele **dá play de novo**.
3. Como o original está mudo, o usuário só ouve a versão lenta e contínua. O app avança na média no mesmo ritmo do que é ouvido, então a troca de faixa acontece no lugar certo.

**Riscos a testar:** fade do app ao pausar (Spotify), a posição mostrada no app adiantada alguns segundos e o comportamento no "pular faixa" (esvaziar o buffer).

### Camada D — Nightcore / Sped Up (mais rápido que o normal)
Pela captura isso é **impossível**: não existe áudio do futuro. Há três saídas honestas:

1. **App YouTube:** o usuário escolhe 1,25× no próprio YouTube. O SlowCore **lê** `PlaybackState.speed` (já comprovado: lemos 0,75) e sobe o tom na medida certa, `12·log2(velocidade)` semitons. O resultado se aproxima do Nightcore, mas com os artefatos do time-stretch do YouTube.
2. **YouTube Music / Spotify:** "Nightcore leve", só com o tom +3 a +4 semitons e brilho, sem acelerar o andamento.
3. **Qualidade total:** a aba **Web / Links** do SlowCore, em que o Web Audio controla `playbackRate` com `preservesPitch=false`, como na Extensão.

O mesmo cálculo serve para o Slowed no YouTube: velocidade 0,75 no YouTube combinada com tom -4,98 semitons resulta em Slowed real, sem precisar da bomba de buffer. Isso também evita pausar o vídeo e perder a sincronia da imagem.

### Custos e limites
- Pedido de captura a cada ligação, com o ícone de captura de tela aparecendo na barra.
- Latência de cerca de 100–200 ms: ótimo para música, mas a boca sai levemente fora de sincronia em vídeo.
- Mais bateria, e não convive com outros apps de efeito.
- Permissões novas: `RECORD_AUDIO` e `FOREGROUND_SERVICE_MEDIA_PROJECTION`.
- Regra de legalidade: o áudio capturado **só é processado e tocado ao vivo**. Nunca é gravado em arquivo, nunca é enviado a lugar nenhum e não há downloader. É uma API padrão que os próprios apps permitem pelo manifesto.

## 5. Próximos passos sugeridos (micro-etapas)
1. **5C.1 — Spike de captura:** copiar o áudio, silenciar o original e devolver sem efeito no YouTube Music e no Spotify. Medir latência, confirmar que o Spotify (AAudio) é capturável e conferir se o silenciamento não silencia a cópia.
2. **5C.2 — DSP nativo:** Signalsmith Stretch via NDK, com tom ao vivo, limiter e testes de instrumentação.
3. **5C.3 — Bomba de buffer:** Slowed 0,7×–0,95× com pause/play via `MediaController` e testes de troca de faixa e de seek.
4. **5C.4 — Integração com a velocidade do YouTube:** compensação automática de tom pelo `PlaybackState.speed`, mais a interface na Bolha.

---

# Pesquisa 2 — pontos fracos e o Nightcore

## 6. Pontos fortes e fracos da proposta da Pesquisa 1

| Força | Fraqueza |
| :--- | :--- |
| Sem root, sem quebrar DRM, API padrão. | Pedido de captura a **cada** ligação (Android 14+). |
| Funciona com YouTube Music e YouTube (verificado). | **Spotify bloqueia a cópia** (verificado, §8). |
| Tom ao vivo e Slowed "de verdade" ficam possíveis. | Bomba de buffer precisa pausar o app (risco de fade e solavancos). |
| Reaproveita o motor e o DynamicsProcessing da 5B. | **Nightcore impossível** pela cópia. |
| | Latência de cerca de 0,1–0,2 s e ícone de captura na barra. |

## 7. Como o som anda dentro do celular

`app (YouTube Music / Spotify)` → `AudioTrack` ou `AAudio` → **AudioFlinger**, o mixer do Android, um "relógio" que puxa o áudio no ritmo do hardware → efeitos de sessão (onde a 5B atua) → **HAL de áudio** do fabricante → DSP e codec → alto-falante ou fone.

Pontos onde dá para mexer **sem root**:

1. **Efeitos de sessão** (`AudioEffect`): a 5B já usa, mas não mudam o tempo.
2. **Cópia** (`AudioPlaybackCapture` + `MediaProjection`): Pesquisa 1.
3. **Rota de áudio privilegiada** (`AudioPolicy` com `ROUTE_FLAG_LOOP_BACK`). Exige `MODIFY_AUDIO_ROUTING`, e o **shell do ADB tem essa permissão** (verificado no aparelho). Um app comum chega nela pelo **Shizuku**, como o RootlessJamesDSP já faz para o DUMP. Assim o som do app vai **só** para o SlowCore, sem tocar no alto-falante.
4. **HAL, DSP e kernel**: só com root. Fora do escopo do projeto.

## 8. Experimentos no aparelho (moto g05, Android 15)

| # | Experimento | Resultado |
| :--- | :--- | :--- |
| E1 | Pedir 1,25× via `MediaController.setPlaybackSpeed` mesmo sem o app anunciar | YouTube Music, Spotify e YouTube **ignoraram** (velocidade continuou 1,0). |
| E2 | Gravador de tela nativo com "áudio do dispositivo" | **Spotify: gravação muda**. YouTube Music (controle): **com som**. O Spotify bloqueia a cópia pelo AAudio, embora o manifesto diga que permite. |
| E3 | Rota LOOP_BACK via permissões do shell, lendo o mais rápido possível | Rota registrada (`registerAudioPolicy=0`) e o original ficou mudo sozinho, sem pedido de captura. Mas o ritmo foi **1,02×**: só um pequeno estoque inicial de cerca de 0,2 s, depois tempo real. |
| E4 | Mesma rota, lendo a 0,8× | O app **não desacelerou** (posição andou 13,4 s em cerca de 13,4 s). O sistema **descartou** o excesso, o que geraria pulos no áudio. |
| E5 | Metadados do YouTube Music | Título, artista, álbum, duração e posição disponíveis. **Sem** o ID do vídeo. |

**Conclusões:**

- **Mais rápido que o tempo real:** sem root, é impossível obter áudio de um app de streaming mais rápido que o tempo real. O relógio do AudioFlinger manda até na rota virtual (E3), e nenhum app aceita velocidade de fora (E1).
- **Mais devagar:** também não dá para frear o app pela rota (E4). O Slowed pela cópia continua exigindo a bomba de buffer (pausar e retomar).
- **Spotify:** além de o tom e o tempo não serem possíveis, o Spotify bloqueia a cópia (E2). Contornar esse bloqueio (patch ReVanced ou rota privilegiada ignorando a política) seria **burlar uma proteção**, e o projeto **não fará isso**. Na Bolha, o Spotify fica com a Camada A (EQ, Reverb e Graves).

## 9. Correções dos pontos fracos

| Fraqueza | Correção encontrada |
| :--- | :--- |
| Pedido de captura toda vez | **Opção avançada**: `adb shell appops set com.slowcore.studio PROJECT_MEDIA allow`, uma vez só, mesmo padrão do DUMP. O RootlessJamesDSP faz isso e exige no Android 15+. |
| Tocar o original e a cópia juntos | Usar o mute via `DynamicsProcessing` -200 dB. Ou, com o Shizuku, a **rota LOOP_BACK** (E3), que tira o original do alto-falante sem truque, sem ícone de captura e com o áudio limpo (só 1–3 % de silêncio no início). |
| Spotify bloqueia | Respeitar o bloqueio: detectar pelos atributos do player e mostrar "Spotify: só EQ/Reverb". |
| Nightcore | Ver §10. |
| Latência | Usar Oboe/AAudio em modo de baixa latência no `AudioTrack` de saída. Para vídeo, preferir a integração com a velocidade do próprio YouTube (5C.4), que não acumula atraso. |

## 10. Nightcore: as saídas que restam (em ordem de qualidade)

1. **Nightcore completo no SlowCore (melhor qualidade).**
   - A aba Web do app abre `music.youtube.com` ou `m.youtube.com`, e o Web Audio usa `playbackRate` com `preservesPitch=false`. É o mesmo motor da Extensão: tempo e tom juntos, sem artefatos.
   - **Melhoria de UX:** um botão na Bolha, "Nightcore completo".
     - Ele lê título, artista e posição da faixa atual (E5).
     - Pausa o YouTube Music.
     - Abre a música na aba Web do SlowCore, já em Nightcore.
     - O atalho "Compartilhar → SlowCore" da 5A já leva o link exato.
2. **App do YouTube com compensação automática.**
   - O usuário põe 1,25× no próprio YouTube.
   - A Bolha lê `PlaybackState.speed` e sobe o tom em `12·log2(v)` semitons, cerca de +3,9 para 1,25×, pela captura (Camada B).
   - Resultado próximo do Nightcore, com os artefatos do time-stretch do YouTube.
3. **"Nightcore leve" no YouTube Music.** Só tom e brilho, sem acelerar o andamento.
4. **Spotify:** sem Nightcore fora do app. A sugestão é usar a aba Web com YouTube Music para a mesma faixa.

## 11. Roteiro revisado (Fase 5C)
1. **5C.1** — Botão "Nightcore/Slowed completo" na Bolha. Ele leva a faixa atual (título, artista e posição) para a aba Web do SlowCore. É o caminho mais barato e o de **qualidade máxima**.
2. **5C.2** — Spike da Camada B no YouTube Music e no YouTube: cópia, mute e passagem limpa. Com `PROJECT_MEDIA` opcional e, nas Opções avançadas, a rota LOOP_BACK via Shizuku.
3. **5C.3** — DSP nativo (Signalsmith Stretch, MIT): tom ao vivo e Nightcore leve.
4. **5C.4** — Compensação automática da velocidade do YouTube e bomba de buffer do Slowed.

Os experimentos ficam em `apps/android/app/src/androidTest/java/com/slowcore/studio/experiments/`: `MediaSpeedProbe` e `LoopbackClockProbe`. Eles só rodam quando chamados pelo nome com `-e pkg`, e o áudio lido é contado e descartado.

---

# Pesquisa 3 — busca dirigida com o que aprendemos

## 12. O que existe por aí (dezembro de 2026)

| Projeto / fonte | O que faz | Serve para nós? |
| :--- | :--- | :--- |
| **[slo-rev](https://github.com/chrisjmocke/slo-rev)** (KatBok Studios, código fechado, US$ 1, só APK fora da Play) | **Exatamente a nossa Camada B/C**: captura via `MediaProjection`, deixa o original mudo **zerando o volume de mídia** e toca o resultado pelo **volume de alarme**, fazendo Slowed + tom + reverb ao vivo sobre outros apps. Tem também um YouTube embutido (GeckoView) com o vídeo atrasado para casar com o som. | **Valida a arquitetura.** Fraquezas declaradas: o Slowed "vai ficando para trás" e só se realinha ao pular de faixa, porque não tem a bomba de buffer; não funciona no Spotify (confirma o E2); guarda o áudio em disco até tocar (nós manteremos só em memória); usar o volume de alarme esbarra no "Não perturbe" e pode sair pelo alto-falante com fone. **Não tem Nightcore sobre outros apps.** Não baixamos o APK porque é de fonte não confiável. |
| **RootlessJamesDSP** | Captura + DSP próprio + mute por `DynamicsProcessing`. | Base técnica da Camada B (ver §3). Sem tempo nem tom. |
| **ReVanced / NexAlloy (ex-ReVancedXposed)** | Patches e hooks LSPosed que dão velocidade customizada no YouTube (e em alguns forks no YT Music). | **Descartado**: modifica app de terceiro, exige APK modificado ou root. |
| **Magisk "Audio samplerate changer"** e afins | Muda a taxa de amostragem do mixer, mas o Android reamostra e a velocidade continua igual. | Não muda a velocidade e exige root. |
| **Hooks em AudioFlinger/AudioTrack** | Nenhum projeto público encontrado. O AudioTrack já tem velocidade e tom por faixa (`adjustSpeed` e `adjustPitch` no AOSP), mas só o app dono da faixa pode usar. | Só no "Caminho R" (root), que ninguém publicou ainda. |
| **Spotify** | Em maio de 2026 a Android Authority achou no código do app indícios de **velocidade também para músicas** (hoje só podcasts e audiolivros). Não foi lançado. | Se sair, o usuário controla a velocidade dentro do Spotify. Não dá para compensar o tom, porque o Spotify bloqueia a cópia. Vale acompanhar. |
| **YouTube Music** | Velocidade só em podcasts; nada anunciado para músicas. | — |
| Apps de "Slowed + Reverb" da Play Store (Resonance, SLWD-FX, Music Speed Changer) | Processam arquivos ou biblioteca própria. | Não atuam sobre outros apps. |

## 13. Conclusão da Pesquisa 3

- **Ninguém resolveu o Nightcore sobre outros apps sem root.** O único concorrente direto (slo-rev) faz só a parte lenta, e com o problema de deriva que a nossa bomba de buffer corrige.
- O Nightcore de verdade continua dependendo de um player que controlamos: a aba Web do SlowCore, como o YouTube embutido do slo-rev.
- **Ideias novas para o nosso projeto:**
  1. Atrasar o vídeo da aba Web para casar com o som processado.
  2. Uma alternativa de mute pelo volume de mídia, como plano B se o `DynamicsProcessing` falhar em algum aparelho, mantendo a saída em `USAGE_MEDIA`.
  3. Pausar ao desconectar o Bluetooth e durante ligações.

---

# Spike 5C.2 — cópia, mute e passagem limpa (Camada B)

## 14. O que foi medido (moto g05, Android 15, YouTube Music 9.47)

O laboratório existe **só na versão de teste** (`apps/android/app/src/debug/.../lab/`) e no teste instrumentado `LoopbackPassthroughProbe`. O APK final não tem o código nem a permissão de microfone. O áudio copiado é medido e tocado na hora, nunca gravado em arquivo. Os números saem no logcat (tag `CaptureLab` / `LoopbackLab`) e em `files/capture-lab.txt`, porque o mixer do Android chega a inundar o logcat de 256 KB durante a captura.

| # | Teste | Caminho | Resultado |
| :--- | :--- | :--- | :--- |
| S1 | Original ligado → mudo → ligado, sem tocar a cópia | Cópia por `MediaProjection` + `DynamicsProcessing` a -200 dB na sessão do app | **A cópia não muda** (-11,1 → -10,7 → -10,7 dBFS). **O original some**: o microfone do celular caiu de -41 para **-57 dBFS** e voltou a -37. O usuário ouviu "sumiu e voltou". |
| S2 | Original mudo, cópia tocada de volta sem efeito (20 s) | Mesmo caminho + `AudioTrack` próprio (`ALLOW_CAPTURE_BY_NONE`, sem copiar a si mesmo) | **0 engasgos** com a música tocando, 0,3 % de silêncio (início), atraso **~0,29 s**. O microfone ouviu o mesmo nível do original. O usuário ouviu "normal". |
| S3 | Passagem limpa pela rota LOOP_BACK (10–15 s) | `AudioPolicy` LOOP_BACK por UID com as permissões do shell (Shizuku/ADB), **sem aviso de captura e sem mute** | **0 engasgos**, 0,4 % de silêncio, atraso **~0,28–0,30 s**. O usuário ouviu um corte de ~0,5 s ao ligar e depois "normal". |

**Observações:**

- **Aviso de captura:** neste aparelho aparece um único botão **Iniciar**, sem a escolha "um app / tela inteira". Na primeira vez o usuário cancelou sem querer, e o app recebeu `resultCode=0`. A versão real precisa explicar antes de pedir e tratar a recusa com calma.
- **Atraso:** é praticamente o mesmo nos dois caminhos, então vem da **nossa saída** e não da cópia. O `AudioTrack` aceita o modo baixa latência, mas fica com buffer de 170 ms (entrada de 200 ms) e não aceitou encolher para 40 ms. O próximo passo é Oboe/AAudio com buffer pequeno na 5C.3. Para música, 0,3 s não atrapalha; para vídeo, a boca sai levemente fora de sincronia.
- **Volume:** o usuário notou a cópia **um pouco mais baixa** que o original. A cópia sai do jeito que o app entrega o áudio, antes do ajuste de volume dele. A saída de baixa latência também pode passar por um processamento de alto-falante diferente do caminho normal. A 5C.3 deve igualar o nível (medir pelo microfone, como no S1, e compensar com o limiter garantindo o teto).
- **Aviso do mixer:** depois de parar a captura, o AudioFlinger seguiu registrando `PatchRecord ... dropping frames` por cerca de 2 min, até o app de música recriar a faixa. Isso não teve efeito audível (é só a cópia que ninguém lê), mas a 5C.3 deve liberar `AudioRecord` → `MediaProjection` nessa ordem e conferir se o aviso some.
- **Spotify:** retestado na §21 (Spotify 9.2.6): a cópia chega 100% em silêncio, e o projeto respeita o bloqueio.

## 15. Conclusão do spike

A Camada B é **viável sem root** no YouTube Music:

- A cópia continua inteira com o original silenciado.
- O mute por `DynamicsProcessing` tira o original do alto-falante.
- A passagem limpa roda sem engasgos.
- A rota LOOP_BACK das Opções avançadas entrega o mesmo resultado sem aviso e sem truque de mute.

Pendências que ficam para a 5C.3, junto com o DSP:

1. Baixar o atraso de ~0,3 s com Oboe/AAudio.
2. Igualar o volume da cópia ao do original.
3. Fazer a liberação limpa (ordem `AudioRecord` → `MediaProjection`).
4. Repetir o S2 no app do YouTube, que será necessário para a 5C.4.

**Como repetir:**

```text
adb shell pm grant com.slowcore.studio android.permission.RECORD_AUDIO
adb shell dumpsys audio            # achar u/pid e sessionId do app tocando (state:started)
adb shell am start -n com.slowcore.studio/.lab.CaptureLabActivity --es mode check --ei session <id> --ei seconds 15
adb shell am start -n com.slowcore.studio/.lab.CaptureLabActivity --es mode passthrough --ei session <id> --ei seconds 20
adb shell run-as com.slowcore.studio cat files/capture-lab.txt
adb shell am instrument -w --no-hidden-api-checks -e class com.slowcore.studio.experiments.LoopbackPassthroughProbe -e uid <uid> -e seconds 15 com.slowcore.studio.test/androidx.test.runner.AndroidJUnitRunner
```

---

# Etapa 5C.3 — motor nativo de tom (Camada B)

## 16. O que foi feito e medido (moto g05, Android 15)

**Motor:** `apps/android/app/src/main/cpp/` (`libslowcore_dsp.so`, NDK r27 + CMake 3.22.1), com a fachada Kotlin `dsp/StudioDsp.kt`.

- **Tom ao vivo:** Signalsmith Stretch 1.4.0 (MIT, preset "mais barato", blocos de 100 ms), de -12 a +12 semitons. Em 0 semitons o Stretch é desligado e a passagem fica bit a bit igual (sem atraso extra).
- **Ajuste de volume:** em rampa, para mudar o volume sem estalo.
- **Limiter** de pico a **-1 dBFS**: ataque instantâneo, retorno de 80 ms. É a proteção auditiva obrigatória do projeto.
- **Fonte única de presets:** `dsp/StudioPitch.kt` converte o preset oficial em semitons por `12·log2(speed)` quando `preservePitch` é falso, mais o `pitchSemitones` próprio do preset. Exemplos: Nightcore 1,28× → **+4,27** ("Nightcore leve"); Slowed + Reverb 0,85× → **-2,81**; Sped Up 1,15× → +2,42.
- **Bibliotecas:** apenas cabeçalhos C++ copiados em `cpp/third_party/`, com licença e commit de origem.

| Teste | Resultado |
| :--- | :--- |
| 440 Hz +12 semitons (teste no aparelho) | **880,5 Hz** |
| +4,27 / -2,81 semitons | 562,5 Hz (esperado 563,2) / 374,5 Hz (esperado 374,0) |
| Limiter com +12 dB e seno a 0,99 | pico 29205, abaixo do teto de -1 dBFS (29207) |
| Velocidade (10 s de áudio, +4,27 st) | 0,31 s de processamento, **3 % de carga** |
| Atraso extra do tom | **140 ms**, somado aos ~0,25 s da passagem: cerca de 0,4 s no total |
| Passagem ao vivo com roteiro normal → Nightcore leve → Slowed → normal (30 s, YouTube Music) | **0 engasgos**, carga de ~11 % com o tom ligado e ~1 % em 0. O usuário ouviu a voz "mais fina" e depois "mais grossa", com qualidade **boa**. |
| Volume da cópia × original (modo `level`, microfone) | diferença de **-0,2 dB**: dentro do erro da medição, sem ajuste necessário. A impressão de "mais baixo" da 5C.2 não se confirmou. |

**Observações:**

- **Engasgos ao ligar o mute:** o primeiro mute criado durante a passagem causou 2 engasgos, porque criar o `DynamicsProcessing` leva alguns milissegundos. Na versão real, o efeito deve ser criado **antes** de o som começar.
- **Atraso:** continua sendo o ponto fraco para vídeo. Ele vem da saída (`AudioTrack`, buffer de 170 ms), mais os 140 ms do tom.

**Próximo passo (5C.4):**

1. Levar a Camada B para a Bolha, com o botão "Modo Estúdio": pedido de captura explicado, mute criado antes de tocar e presets da Bolha usando `StudioPitch`.
2. Compensar a velocidade do YouTube (`PlaybackState.speed` → semitons pela mesma fórmula).
3. Montar a bomba de buffer do Slowed.
4. Baixar o atraso, com o Oboe ou o buffer mínimo do `AudioTrack`.

**Como repetir:**

```text
adb shell am instrument -w -e class com.slowcore.studio.dsp.StudioDspDeviceTest com.slowcore.studio.test/androidx.test.runner.AndroidJUnitRunner
adb shell am start -n com.slowcore.studio/.lab.CaptureLabActivity --es mode level --ei session <id> --ei seconds 15
adb shell am start -n com.slowcore.studio/.lab.CaptureLabActivity --es mode passthrough --ei session <id> --es steps "normal:5,nightcore:10,slowed-reverb:10,normal:5"
```

## 17. Modo Estúdio na Bolha (Etapa 5C.4.1)

Verificado no moto g05 (Android 15) com o YouTube Music:

| Ponto | Resultado |
|---|---|
| Ligar pelo chip **Nightcore +4,3** | permissão de áudio (1ª vez) + aviso **Iniciar**; música mais aguda **sem o original por baixo** |
| Trocar de faixa com o modo ligado | continua ligado, sem novo aviso (a sessão nova é silenciada) |
| Desligar e ligar de novo | o Android pede **Iniciar** outra vez: regra do sistema para cada captura nova. Para trocar de tom sem aviso, mudar de chip com o modo ligado (**Normal** = 0 semitom). |
| Sessão do YouTube Music | o app não avisa o equalizador: sem a **Detecção avançada** (`DUMP` por ADB/Shizuku) a Bolha não acha a sessão e o Modo Estúdio não liga (mensagem explica). |
| Volume | com `PERFORMANCE_MODE_LOW_LATENCY` a cópia soava mais baixa. O `dumpsys media.audio_flinger` mostrou o motivo: o aparelho aplica um efeito global (sessão 0) só na saída de música "deep buffer", onde toca o YouTube Music, e a faixa rápida do SlowCore caía na saída primária, sem esse realce. Sem o modo de baixa latência, a cópia vai para a mesma saída e o usuário ouviu **volume igual**, sem notar atraso maior. |

**Consequência para a 5C.4.4 (atraso):** baixar o atraso pela saída rápida (Oboe/AAudio) perde o realce de som do aparelho. Caminhos a medir: buffer menor na própria saída de música, ou compensar o ganho na saída rápida.

## 18. Seguir a velocidade do YouTube (Etapa 5C.4.2)

| Ponto | Resultado (moto g05, Android 15, app do YouTube) |
|---|---|
| Leitura da velocidade | `PlaybackState.speed` lido pelo acesso “Permitir ver a música” a cada 0,5 s; o YouTube informa a velocidade também pausado (ex.: `speed=0.8` em `PAUSED`), mas só a leitura tocando é usada. |
| 0,75× e 1,25× no YouTube | o usuário ouviu grave e lento / agudo e rápido: **seguiu a velocidade**, sem pausar o vídeo. |
| Detecção do YouTube | falhava às vezes: a Detecção avançada lia o `dumpsys audio` com um único `read()`, que devolve só o que já chegou pelo pipe; a seção de players fica a ~25 mil caracteres. Corrigido lendo até o fim (limite de 512 mil). |
| Atraso | o som do SlowCore fica ~0,4 s atrás da imagem; tratar na 5C.4.4. |

## 19. Bomba de buffer do Slowed (Etapa 5C.4.3)

| Ponto | Resultado (moto g05, Android 15, YouTube Music) |
|---|---|
| Slowed de verdade 0,85× | saída por `AudioTrack.setPlaybackRate(40 800)`: mais lento e grave juntos, **contínuo, sem cortes**. |
| Bomba (6 s / 2 s) | o app aparece pausado por alguns segundos a cada ~30 s e volta sozinho; o som não para. |
| Pular faixa / pausar no app | a música nova entra logo; o pause do usuário para o som na hora; ao dar play, volta ao normal da bomba. |
| Desligar o Slowed de verdade | volta ao vivo descartando a fila: a música salta até o ponto real do app (o usuário sentiu ~1 s; pode chegar a 6 s). |
| Memória | fila de até 10 s (≈ 1,9 MB) só em memória; nada vai para arquivo. |

**Riscos ainda abertos:** apps que fazem *fade* ao pausar entram com o *fade* na fila (curto, pouco perceptível); anúncios do YouTube Music sem login também passam pela fila.

## 20. Atraso e qualidade do tom (Etapa 5C.4.4)

Medido dentro do app (cópia → alto-falante, por `getTimestamp`) no moto g05, Android 15:

| Situação | Antes | Depois |
|---|---|---|
| YouTube Music, Normal | 358 ms (saída 170 ms) | ~250 ms (saída 60 ms) |
| YouTube Music, Nightcore (blocos 100/40) | 498 ms (tom 140 ms) | ~400 ms (qualidade mantida) |
| YouTube, Normal | — | ~260 ms |
| YouTube, Nightcore (blocos 60/15) | — | ~270–335 ms (tom 75 ms) |

- **Saída:** o buffer de 170 ms virou 40–60 ms com o ajuste adaptativo. Começar a tocar com a saída vazia gerava ~12 faltas de som e chiado; encher antes do *play* resolveu.
- **Tom:** blocos 60/15 ms baixam o atraso do Signalsmith de 140 para 75 ms (4,6 % de carga), mas soam um pouco piores. Por isso só são usados em app de vídeo, onde o atraso aparece na boca do cantor.
- **Chiado do Nightcore:** com o limite de tonalidade em 8 kHz (`setTransposeSemitones(st, 8000/sr)`) e o passa-baixa de 16 kHz do preset oficial, o usuário passou de “estridente e com chiado” para “sem chiado”.
- **Visibilidade de pacotes:** sem `<queries>`, `getNameForUid` devolvia null para YouTube, YouTube Music e Spotify, e o nome do app ficava vazio no Modo Estúdio.
- **Sobra de atraso (~190 ms):** vem da captura do Android e da própria saída de música do aparelho. Só daria para tirar pela saída rápida, que perde o realce de som (§17).

## 21. Spotify verificado no aparelho (2026-12-09)

Spotify 9.2.6 no moto g05 (Android 15), com uma música tocando:

| Teste | Resultado |
|---|---|
| **Cópia** (laboratório `mode=copy`, 10 s) | **100% silêncio (-120 dBFS, zeros exatos)**, com o player em `state:started`. O app tem `ALLOW_AUDIO_PLAYBACK_CAPTURE` no manifesto, o player AAudio mostra `flags=0x0` no `dumpsys audio` e a lista "allowed capture policies" está vazia. Mesmo assim, o mixer tira o Spotify da cópia: o bloqueio vem do próprio stream nativo e é aplicado pelo Android, não pelo SlowCore. Sem root não há como mudar isso, e o projeto não contorna (proteção anticópia). |
| **Reverb/EQ (Camada A)** | **Funciona.** A Detecção avançada acha a sessão do Spotify (`sessionId` do player AAudio), e o `AudioFlinger` registra `DynamicsProcessing` e `Environmental Reverb` nessa sessão; o usuário ouviu a diferença com "Debaixo d'Água". |
| **Chip Nightcore → SlowCore (5C.1)** | **Funciona:** o Spotify pausa e a mesma música abre no player do SlowCore (YouTube Music) com Nightcore. |

Conclusão: no Spotify, a Bolha entrega Reverb/EQ por cima e a velocidade de verdade pelo player do SlowCore. O Modo Estúdio segue bloqueado com aviso honesto.

