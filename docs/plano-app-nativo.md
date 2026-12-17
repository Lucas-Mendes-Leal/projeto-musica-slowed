# Plano — App nativo em Kotlin (Fase 18)

> Decisão do usuário em 2026-12-17, registrada na [ADR 013](decisoes/013-app-android-nativo-kotlin.md). O app atual (casca Kotlin + telas em WebView) **continua instalado e funcionando** até o novo ter tudo; o novo é construído ao lado, do zero, reaproveitando o que já existe.

## Por que
No app atual, as telas Player, Playlists e Estúdio e o motor de som rodam dentro de um WebView (o "Chrome embutido" do Android). Isso deixou a extensão do PC e o app com um código só, mas cobra caro no celular: na medição da Etapa 17.2, no moto g05, qualquer animação faz o WebView redesenhar a tela inteira (um quadradinho de 4 px mudando 10 vezes por segundo já somou ~55% de processador). Um app nativo desenha só o que muda, usa a placa de vídeo direto e toca o som sem passar pelo navegador.

## Como fica a divisão
| Parte | App atual | App nativo |
|---|---|---|
| Telas (Player, Playlists, Estúdio, Letra, Mais) | React no WebView | **Kotlin + Jetpack Compose** |
| Motor de som (velocidade, tom, filtros, saturação, reverb, texturas, chuva, limitador) | Web Audio API no WebView | **Nativo em C++** sobre **Media3/ExoPlayer** ([ADR 014](decisoes/014-motor-nativo-cpp-e-limites-de-teste.md)) |
| Presets e modo Automático | `packages/audio-presets` | **o mesmo pacote**: o código Kotlin é gerado dele na compilação (continua uma fonte só) |
| Downloads, letras, ponte com o PC, Bolha, notificação, backup | Kotlin | **o mesmo Kotlin**, movido para módulos compartilhados pelos dois apps |
| Aba Online (YouTube) | WebView | **continua WebView**: é o próprio site do YouTube, com os efeitos ao vivo de hoje |
| Extensão do PC | Web Audio | **sem mudança** (o motor web continua sendo a referência) |

O app novo tem outro identificador (`com.slowcore.studio.nativo`), outro nome na tela ("SlowCore Nativo") e outro ícone, para os dois ficarem instalados juntos.

## Regra dos testes "antes e depois"
Toda parte que existe no app atual só é aceita no novo quando um teste prova que ela faz o mesmo. Para o **som**, a prova é medida, não "de ouvido":

1. **Sinais de teste gerados por código** (nada de música comercial no repositório): senos puros, varredura de 20 Hz a 20 kHz, ruído rosa, impulso, acorde, bateria sintética e um trecho musical sintético.
2. **"Antes"**: cada sinal passa por cada preset e por combinações de ambiente no motor web atual (Chromium sem tela no PC, com o mesmo `offlineRenderer.ts` da extensão; e uma rodada no WebView do moto g05). Do resultado saem as **impressões digitais** em JSON (pequenas, vão para o Git). Os WAV ficam só no PC (regra de higiene do repositório) e são gerados de novo quando precisar.
3. **"Depois"**: os mesmos sinais passam pelo motor nativo, com as mesmas medidas.
4. **Comparação automática** com os limites fechados na [ADR 014](decisoes/014-motor-nativo-cpp-e-limites-de-teste.md) (classes idêntico, equivalente, perceptual e segurança), por exemplo:
   - duração e velocidade: diferença de até 0,1%;
   - tom (frequência do seno): até 1 cent;
   - resposta dos filtros por faixa de 1/3 de oitava: até 0,5 dB;
   - saturação: mesmos harmônicos (até 1 dB);
   - reverb: resposta ao impulso igual amostra a amostra (é gerada com a mesma semente), tempo de queda (RT60) até 5%;
   - volume: LUFS integrado até 0,5 LU; pico verdadeiro nunca acima de −1 dBTP (proteção auditiva);
   - mistura completa por preset: espectro por 1/3 de oitava até 1 dB.
5. **Relatório local** antes × depois (HTML no PC) e **teste cego ABX** com o usuário, com músicas dele, só no aparelho dele (nada é enviado nem commitado).
6. Os testes de comparação rodam **sempre** (no `npm run check`/Gradle e no CI), para o motor web e o nativo nunca se separarem.

As telas têm o mesmo cuidado: testes de interface do Compose e uma lista de conferência lado a lado com o app atual (cada botão, cada texto, cada caso vazio).

---

## Etapas

Cada micro-etapa termina como hoje: testes verdes, checagem de privacidade, commit e push, e pelo menos um teste real no moto g05.

### N0 — Pesquisa e decisões
- [x] **N0.1 — Pesquisa aprofundada** (2026-12-17; relatório completo fica no PC, fora do Git). Conclusões:
  - **Estrutura:** `MediaLibraryService` (Media3 1.11.1) dono de um ExoPlayer; telas em Compose falam com ele por `MediaController`. Notificação, tela bloqueada e retomada saem da sessão. Serviço do tipo `mediaPlayback`. Gapless é nativo; crossfade não (exige dois players, deixar para depois).
  - **Motor de som em C++** (NDK que o app já tem), chamado uma vez por bloco: só o código nativo liga o "flush-to-zero" contra números minúsculos que travam o processador na cauda do reverb, reaproveita o Signalsmith (MIT) e permite usar PFFFT (BSD) ou FFTConvolver (MIT) para o reverb, e o mesmo núcleo compila no PC para os testes. Kotlin fica só como comparação na N0.3. Evitar GPL/AGPL (FFTW, JamesDSP, TarsosDSP, Essentia).
  - **Ordem da cadeia:** o Media3 aplica efeitos próprios **antes** da velocidade; no motor web a velocidade vem primeiro (na fonte). Será preciso uma cadeia própria com a velocidade no começo (primeiro experimento da N0.3).
  - **Fidelidade ao Chromium:** filtros pelas fórmulas do *Audio EQ Cookbook* (no passa-baixa/passa-alta o Q é em dB); velocidade por interpolação linear (dá para ficar "idêntico"); reverb com normalização própria do Chromium e estéreo sem cruzamento; saturação com `oversample = '2x'` (filtros ainda a ler antes da N4.4); compressor com atraso de 6 ms e ganho automático. O código de áudio do Chromium é BSD: pode ser portado com atribuição numa tela "Licenças".
  - **Testes:** quatro classes de tolerância (idêntico, equivalente, perceptual e segurança); "null test" só onde não há mudança de velocidade; a referência do celular (WebView do moto g05) define o piso, porque o Chrome do PC não dá os mesmos números; ViSQOL só como alarme; ABX de 16 tentativas (12 acertos) com o Dolby desligado.
  - **Achado de segurança (a confirmar na N1.2):** pela simulação do algoritmo do Chromium, o limitador atual (−1,5 dB, joelho 3, razão 18) tem ganho automático de +0,4 dB e deixa picos passarem de 0 dBFS (entrada +12 dB → pico ≈ +0,9 dBFS). O nativo terá um limitador de pico verdadeiro a −1 dBTP depois do compressor; levar o mesmo para o motor web fica a decidir pelo usuário.
  - **Desempenho:** offload (chip dedicado com a CPU dormindo) não vale com efeitos; usar buffers grandes; o buffer padrão de 500 ms do Media3 atrasa a resposta dos controles (testar 150–250 ms). Na Motorola, ensinar a deixar o app "Sem restrições" na bateria.
- [x] **N0.2 — Inventário de funções** (2026-12-17, [`inventario-app-atual.md`](inventario-app-atual.md): 11 áreas, ~100 itens, cada um com onde roda hoje): lista de tudo o que o app atual faz (telas, botões, opções, mensagens, casos vazios, integrações), tirada do código, do CHANGELOG e do uso. Vira a lista de conferência da N7.
- [x] **N0.3 — Teste de desempenho do motor** (2026-12-17, bancada em [`tools/native-bench`](../tools/native-bench/), números em [`RESULTADOS-N0.3.md`](../tools/native-bench/RESULTADOS-N0.3.md)). Resumo: **C++** (Kotlin empata na média mas tem picos 2x maiores); **velocidade primeiro** pelo nosso processador funciona no Media3 1.11.1 com posição certa e troca ao vivo sem falha; o **reverb é ~80% do custo** e precisa de partição não uniforme (com blocos de 2048 a cadeia toda usa ~35% do app com a tela apagada, contra ~15% sem efeito e ~58% do app atual); buffer de 250 ms sem falhas; o moto g05 não tem offload; denormais não pesaram; limitador da bancada segurou +12 dB em −1 dBFS (pico verdadeiro fica para a N1.3).
- [x] **N0.4 — ADR e limites dos testes** (2026-12-17, [ADR 014](decisoes/014-motor-nativo-cpp-e-limites-de-teste.md)): núcleo C++17 testável no PC (MSVC), processador único no Media3 com velocidade primeiro e controle próprio, buffer de 250 ms, reverb não uniforme, limitador de pico verdadeiro a −1 dBTP; app novo como módulo `:nativo` no build de `apps/android` (Kotlin 2.2.10, Media3 1.11.1, compileSdk 36 só no novo); quatro classes de limite (idêntico, equivalente, perceptual, segurança) e ABX 16/12.

### N1 — Referência "antes" do som
- [x] **N1.1 — Gerador de sinais de teste** (2026-12-17): pacote [`packages/audio-reference`](../packages/audio-reference/) com 13 sinais (5 senos, varredura 20 Hz–20 kHz, ruído rosa, impulso, impulso só à esquerda, acorde, bateria, trecho musical e a versão +12 dB), a 44,1 e 48 kHz, sempre os mesmos bits (impressões digitais guardadas nos testes). `npm run signals --workspace=@slowcore/audio-reference` grava os WAV em `data/audio-reference/` (fora do Git); níveis conferidos com o ffmpeg.
- [x] **N1.2 — Gravação de referência no motor web** (2026-12-17): `npm run reference:web` abre o Chrome instalado sem tela com o mesmo `offlineRenderer` da extensão e gera 1.166 renderizações (presets oficiais × 13 sinais a 44,1 kHz, velocidades × sinais a 48 kHz, misturas de 1 e de 2 ambientes); resumo em `packages/audio-reference/reference/` (Git) e WAV em `data/` (fora). Repete bit a bit, menos o efeito de fita (o Chrome varia até −79 dB). **Limitador reprovado:** com música normal (pico −3 dBFS), 54 de 98 misturas de 1 ambiente e 277 de 306 de 2 ambientes passam de −1 dBFS; 173 das de 2 ambientes passam de 0 dBFS (pior +1,9 dBFS). Limitador corrigido em seguida (pendência 18.P1 em `plano.md`): agora tudo fica ≤ −1 dBTP.
- [x] **N1.3 — Medidor** (2026-12-17): `packages/audio-reference/src/meter.ts` mede duração, tom, harmônicos/THD, espectro por 1/3 de oitava, RT60 (T20/T30/EDT), LUFS (BS.1770-4, filtros iguais à tabela da norma a 48 kHz), pico verdadeiro e comparação amostra a amostra. Cada medida é testada com sinais conhecidos. `npm run reference:measure` mede os 554 WAV da referência web em `reference/web-measures.json`, e um teste confere contra os presets: o tom é velocidade × tom com erro < 1 cent (exceções: graves até 440 Hz com 8D ou reverb grande, até 6,5 cents por efeito da própria medida, e a fita, que mexe no tom de propósito). O pico verdadeiro também confirmou e levou à correção do limitador (pendência 18.P1).
- [x] **N1.4 — Conferência no celular** (2026-12-17): a bancada (`tools/native-bench`, `WebReferenceActivity`) abre a mesma página no WebView do moto g05 pelo cabo (`adb reverse`), com `npm run reference:web -- --device` (554 renderizações em 29 min). `npm run reference:compare` compara com o PC: o mesmo tamanho em tudo, resíduo ≤ −82,5 dB, tom/volume/espectro/RT60 praticamente iguais. **Nenhum limite da ADR 014 precisou abrir** (anotado na ADR).

### N2 — Esqueleto do app novo
- [x] **N2.1 — Projeto** (2026-12-17): módulo `:nativo` em `apps/android` (Kotlin 2.2.10 no build todo, Compose BOM 2025.06.01, compileSdk 36, alvo 35), tema Dark Studio com os tokens do `design.md`, 4 abas (Player, Playlists, Estúdio, Online) com telas vazias no padrão §9.3, nome **SlowCore Nativo**, id `com.slowcore.nativo` e ícone próprio. Instalado no moto g05 ao lado do app antigo: abre em ~4 s (primeira vez, debug), troca de aba, cabe com fonte 1,35, sem erro no logcat. O app antigo continua com 222 testes verdes; o CI gera os dois APKs e voltou a passar no lint (um caractere BOM no código do KuGou quebrava o lint desde a 15.5).
- [x] **N2.2 — Presets gerados** (2026-12-17): o pacote compartilhado ganhou `schema/audio-limits.json` (limites, tetos de mistura, ajustes padrão, listas de velocidade e ambiente, grupos e pares bloqueados), com teste de sincronia no TypeScript. O módulo `:core:presets` gera a cada build o `GeneratedPresetData.kt` a partir de `official-presets.json` + `audio-limits.json`, e `PresetCatalogParityTest` confere campo por campo, com números exatos, que os dois lados têm os mesmos 19 presets, limites e regras. O app nativo já usa o catálogo (a aba Estúdio mostra os 19 presets), e o CI testa e confere o módulo.

### N3 — Código Kotlin compartilhado
- **N3.1 — Módulos comuns:** mover para módulos de biblioteca, sem mudar o comportamento, o que os dois apps vão usar. Os pacotes continuam `com.slowcore.studio.*`, então o app antigo não muda por dentro; **todos os testes dele continuam verdes** (222 no JUnit) e cada parte termina com conferência no moto g05. Em duas partes:
  - [x] **N3.1a — Dados (`:core:data`)** (2026-12-17): o código puro (sem Android) de playlists e coleções, histórico, rádios guardadas, letras guardadas e fontes de letra (cadeia, KuGou, Letras, YouTube Music, legendas), retomada, lançamentos de canais, metadados e links de download, backup e limpeza, estado do efeito e regras de mistura. Foram 24 arquivos e 21 testes, movidos com `git mv`. Os 222 testes passam (149 no app + 73 no módulo); os 3 testes que leem o catálogo gerado do app ficaram no app. No moto g05, o app antigo abriu com as 60 músicas, o histórico, os lançamentos, a retomada e o efeito salvo, sem erro no log.
  - [x] **N3.1b — Serviços (`:core:services`)** (2026-12-17): o que depende do Android: downloads do YouTube (youtubedl-android + FFmpeg, que saíram do app para o módulo) e cookies, ponte com o PC (e de letras), importação de músicas do aparelho e o `PersonalPlaylistManager`, que junta tudo. Foram 5 arquivos e 3 testes, movidos com `git mv`. A tela de escolha de letras (`LetrasLyricsPicker`) é da interface antiga e ficou no app; o empacotamento das bibliotecas nativas (ABIs) fica em cada app. Os 222 testes passam (140 no app + 73 em `:core:data` + 9 em `:core:services`). No moto g05, o app antigo abriu normal e o botão "Atualizar baixador" ligou o yt-dlp e o FFmpeg vindos do módulo ("O baixador já está na versão mais nova"), sem erro no log.
- **N3.2 — Bolha e efeitos de outros apps:** o mesmo para a Bolha e o `AudioEffect`, preparando a Bolha para falar com o motor nativo. O Modo Estúdio e a Bolha usam um ao outro, então vão para o mesmo módulo, em duas partes:
  - [x] **N3.2a — Efeitos (`:core:effects`)** (2026-12-17): motor `AudioEffect` (sessões dos players), Modo Estúdio com o C++ (CMake, Signalsmith Stretch) e as regras puras da Bolha (painel, estado do efeito, passagem para o app, chuva, preferências). Foram 21 arquivos Kotlin e a pasta `cpp`, movidos com `git mv`. As frases da notificação do Modo Estúdio foram junto; dois ícones usados também pela tela antiga foram copiados. Serviços e telas continuam declarados no manifesto do app. Os testes que leem os arquivos gerados do app (catálogo, sons de chuva, manifesto) ficaram no app. Os 222 testes passam (133 no app + 73 + 9 + 7 no módulo). No moto g05, os 13 testes de aparelho (C++ e `AudioEffect`) passaram, e a Bolha abriu com os ambientes e o Modo Estúdio, sem erro no log.
  - [x] **N3.2b — Bolha (`FloatingBubbleService`)** (2026-12-17): o serviço, o painel, a regra de aparecer sozinha, 3 layouts, 74 frases, 8 ícones e 6 cores foram para `:core:effects`; a paleta Dark Studio (9 cores) foi copiada igual, porque a tela antiga também a usa. A Bolha agora só fala com o tocador pela interface `BubbleHost` (efeito atual, trocar preset e ambiente, estado do tocador, timer, abrir o app para ouvir a música de outro app) e usa o tema do app que a hospeda. O app antigo instala a `LegacyBubbleHost` (WebView) no novo `SlowCoreApplication`; o motor nativo vai instalar a dele na N4. O timer e o aviso do YouTube foram para `:core:data`. Os 227 testes passam (222 + 5 novos da `LegacyBubbleHost`, que manda ao WebView os mesmos comandos de antes). No moto g05, a Bolha abriu com os recursos do módulo e, com a música tocando, mostrou o painel do SlowCore; Nightcore pela Bolha levou a música a 1,28× mantendo a Tempestade, e Normal voltou a 1,00×. Sem erro no log. Observação (comportamento antigo, sem mudança aqui): com a música pausada, a Bolha mostra o painel de outros apps, porque a saída de áudio do WebView continua aberta e conta como "outro app tocando".

### N4 — Motor de som nativo (cada bloco com teste antes × depois)
- **N4.1 — Tocador base:** Media3 com fila, segundo plano, notificação e tela bloqueada, foco de áudio, retomada, timer para dormir, repetir música e trecho. Teste: sem efeito, a saída é a música original (teste de "nulo"). Em três partes:
  - [x] **N4.1a — Serviço e tocador mínimo:** módulo `:core:audio` com o núcleo C++ (por enquanto sem efeito: 16 bits → float → 16 bits, que volta igual), a camada JNI, o processador do Media3 e a cadeia própria (velocidade com o nosso processador, como na bancada). No `:nativo`, um `MediaSessionService` com ExoPlayer (buffer de 250 ms, foco de áudio, pausa ao tirar o fone), notificação e tela bloqueada; na aba Player, escolher músicas do celular e tocar, pausar, pular e arrastar. Teste real no moto g05.
    - Feito: `:core:audio` (`engine/` em C++17 puro com `Engine` e `ScopedFlushToZero`, `jni/engine_jni.cpp`, `EngineProcessor`, `EngineChain`, `SlowCoreAudio` com o buffer de 250 ms). Mono vira estéreo com o mesmo som nos dois lados; formatos que não são 16 bits passam direto. O log `SlowCoreEngine` avisa quando o motor liga.
    - No `:nativo`: `PlaybackService` (Media3 1.11.1, foco de áudio, pausa ao tirar o fone, notificação padrão do Media3), `PlayerConnection` (MediaController) e a aba Player (`PlayerScreen`) com seletor do Android, título pelo nome do arquivo, barra de posição, tocar/pausar, anterior, próxima e fila tocável.
    - Conferido no moto g05 com tons de teste gerados por código (WAV e MP3): motor ligado a 44,1 kHz, tocar, arrastar a posição, próxima, segundo plano, teclas de mídia, notificação de mídia e foco de áudio (o app nativo pausou quando o app antigo começou a tocar). O cartão na tela bloqueada não foi visto porque o celular ficou bloqueado; a notificação é de mídia e pública, que é o que a tela bloqueada mostra.
    - Ainda não tem: retomar a fila ao reabrir o app (N4.1c).
  - [x] **N4.1b — Teste "sem efeito = original":** o núcleo C++ compila também no PC (MSVC + CMake) e um teste confere amostra por amostra que, sem efeito, a saída é igual à entrada em todos os sinais de teste; no celular, um teste toca um sinal de teste pelo ExoPlayer com a cadeia e compara o que sai do processador com o arquivo original.
    - Feito no PC: `apps/android/core/audio/src/test/cpp` (CMake, o mesmo `engine.cpp` do app). Confere todos os 65.536 valores de 16 bits em estéreo (blocos de 1 a 65.536 quadros) e em mono, pular de posição no meio, saída menor que a entrada e os 26 sinais do `audio-reference` em 16 bits (`signals-pcm16`, 44,1 e 48 kHz): tudo igual bit a bit. Roda com MSVC no Windows e com g++ no CI. Um erro de propósito em um único valor fez o teste falhar no ponto certo.
    - Feito no celular: `EnginePassthroughDeviceTest` toca o arquivo pelo ExoPlayer com a cadeia do app e uma escuta (`TeeAudioProcessor`) logo depois do motor; o volume fica em zero no AudioTrack, que vem depois. Os 65.536 valores (estéreo 44,1 kHz e mono 48 kHz) e os 26 sinais de referência saíram iguais bit a bit no moto g05.
    - Para isso, `EngineChain` aceita escutas depois do motor, e o `audio-reference` grava os sinais também em PCM 16 bits (`encodeWavPcm16`, mesmo arredondamento do motor).
  - [x] **N4.1c — Fila, retomada, timer e repetição:** fila (adicionar, remover, reordenar), retomar a música e a posição ao reabrir, timer para dormir com fade (regras de `:core:data`), repetir a música e repetir um trecho (A–B). Testes JVM das regras e conferência no celular.
    - Feito: `LoopRange` em `:core:data` (as mesmas regras do `loopRange.ts` do motor web, com testes) e o `SleepTimerLogic` do app antigo. O `PlaybackService` repete o trecho com uma mensagem do ExoPlayer no fim dele (arrastar para fora volta ao começo do trecho), para no fim da música com `pauseAtEndOfMediaItems` e baixa o volume aos poucos nos últimos 20 s do timer (`SleepFade`, curva em S). A tela fala com o serviço por comandos próprios da sessão (`PlaybackCommands`), aceitos só do próprio app.
    - Continuar de onde parou: `PlaybackMemory` guarda fila, música, posição e "repetir música" (ao pausar, ao trocar de música e a cada 5 s tocando). Ao reabrir, só volta o que o app ainda pode abrir; um arquivo que não abre sai da fila e a próxima continua.
    - Aba Player: botões "Repetir", "Trecho" e "Timer" (quebram linha em telas estreitas), "Adicionar" e "Trocar a fila", e um menu em cada música da fila (tocar agora, subir, descer, tirar).
    - Corrigido no teste real: com pouca memória o Android fecha o app enquanto o seletor de arquivos está aberto, e as músicas escolhidas chegavam antes de o tocador conectar e se perdiam. Agora esperam a conexão (testado fechando o app de propósito com o seletor aberto).
    - Conferido no moto g05 com tons de teste: adicionar, subir e tirar da fila; reinstalar e reabrir voltou na mesma música e posição, pausado; trecho 0:06–0:10 repetindo; repetir a música; timer de 15 min contando e desligando; "no fim desta música" parou no fim da primeira da fila sem pular. **Não conferido no celular:** o fade do timer por minutos (precisaria de 15 min tocando); as regras dele têm testes JVM.

- [ ] **N4.2 — Velocidade e tom:** igual ao `playbackRate` + `detune` do motor web. Teste: duração e frequência.
  - [x] **N4.2a — A conta no motor C++:** a mesma reamostragem do `AudioBufferSourceNode` do Chromium (índice de leitura em `double`, interpolação linear, extrapolação nas últimas amostras, taxa = velocidade × 2^(cents/1200)), em blocos de qualquer tamanho. Referência nova do Chrome só com o nó de origem (`--set stages`). Teste no PC e no CI: igual ao Chrome, mesma duração e frequência certa.
    - Feito: `Varispeed` em `src/main/cpp/engine` (fila de entrada sem alocar durante o som, leitura em `double`, `-ffp-contract=off` para a conta não mudar no celular) e o `Engine` com `setSpeed`, `finish` (fim do fluxo) e `readPosition` (para o mapa de posição da N4.2b). Em 1x a saída continua sendo a entrada, sem atraso.
    - Testes no PC: mesma saída em blocos de 1 a 8193 quadros; quantidade de quadros igual à do Chromium; 440 Hz em 0,85x deu 374,000 Hz e 4,706 s (e o mesmo para 0,68x, 1,28x, −3, +7 e 0,8x −2 semitons); trocar a velocidade no meio não dá pulo na onda; reset igual a um motor novo. Contra o Chrome: 106 renderizações, 101 idênticas bit a bit e 5 com no máximo 9,3e-10 (vêm da varredura gerada pelo Node, não do motor). Quebrar de propósito a extrapolação do fim ou somar a posição em float fez o teste falhar.
    - No celular: o teste "sem efeito = original" da N4.1b continua passando com o motor novo.
  - [ ] **N4.2b — No tocador:** o processador do Media3 troca a velocidade ao vivo (sem apagar caudas), guarda o mapa "saída → entrada" para a posição, e a sessão informa a velocidade real (notificação e tela de bloqueio andam no ritmo certo). Botão provisório de velocidade na aba Player. Teste no celular: duração e frequência gravadas na saída, posição certa depois de trocar a velocidade e de pular.
- [ ] **N4.3 — Filtros:** passa-alta, graves, médios, agudos e o passa-baixa anti-chiado do Nightcore. Teste: resposta por faixa.
- [ ] **N4.4 — Saturação:** mesma curva. Teste: harmônicos.
- [ ] **N4.5 — Reverb:** mesma resposta ao impulso gerada por código (`impulseResponse.ts`) e convolução. Teste: impulso amostra a amostra, RT60, proporção seco/molhado.
- [ ] **N4.6 — Movimento e texturas:** estéreo com LFO, wow/flutter, chiado de fita, chuva e tempestade (mesmas texturas geradas). Teste: parâmetros e espectro.
- [ ] **N4.7 — Limitador, normalização de volume e crossfade:** Teste: LUFS, pico verdadeiro ≤ −1 dBTP, sem distorção.
- [ ] **N4.8 — Cadeia completa:** todos os presets e combinações contra a referência da N1; relatório antes × depois; teste cego ABX com o usuário.
- [ ] **N4.9 — Desempenho:** processador e bateria tocando, no moto g05, contra o app antigo (meta: menos da metade).
- [ ] **N4.10 — Análise e exportação:** BPM e modo Automático (mesmo preset sugerido nos sinais de teste) e exportar WAV (mesmo conteúdo que o motor web gera).

### N5 — Telas em Compose (cada uma com testes e conferência lado a lado)
- [ ] **N5.1 — Player:** capa, onda com toque e arraste, controles, linha da letra, Letra / Fila / Mais, timer, trecho.
- [ ] **N5.2 — Playlists:** várias playlists, baixar do YouTube, importar do celular, capas, fila.
- [ ] **N5.3 — Estúdio:** presets, até 2 ambientes, personalizados, Automático, comparar com o original, exportar.
- [ ] **N5.4 — Letra:** busca em cadeia, "Procurar no Letras", IA no PC, acompanhar.
- [ ] **N5.5 — Descobrir e extras:** rádio, recomendações, resumo do mês, backup, configurações.
- [ ] **N5.6 — Online:** aba do YouTube em WebView, com os efeitos ao vivo de hoje e o aviso ao sair.
- [ ] **N5.7 — Bolha com o motor nativo:** trocar efeito fora do app, aparecer sozinha (Fase 11).

### N6 — Trazer os dados do app antigo
- [ ] **N6.1 — Importar backup:** o app novo lê o backup do antigo (músicas, capas, letras, playlists, histórico, presets personalizados). Teste: mesma contagem de tudo e músicas tocando.

### N7 — Paridade e fundos
- [ ] **N7.1 — Lista de conferência completa:** cada item do inventário da N0.2 marcado como igual, melhor ou de propósito diferente (com o OK do usuário).
- [ ] **N7.2 — Fundos animados (retoma a Fase 17):** os fundos escolhidos (1, 2, 4, 6, 7, 10, 11, 12, 13, 14, 16, 17 e 20) feitos no nativo, com a mesma medição de processador da 17.2.

### N8 — Fechamento
- [ ] **N8.1 — Uso lado a lado:** o usuário usa os dois apps por um período; correções.
- [ ] **N8.2 — Documentos e versão:** `docs/arquitetura`, `docs/design.md`, CHANGELOG, release com o APK novo.
- [ ] **N8.3 — Aposentar o app antigo:** só com o OK do usuário.
