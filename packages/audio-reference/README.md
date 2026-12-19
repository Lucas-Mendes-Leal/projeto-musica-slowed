# @slowcore/audio-reference

Ferramentas para provar que o som do app nativo é igual ao do motor web (Fase 18, [ADR 014](../../docs/decisoes/014-motor-nativo-cpp-e-limites-de-teste.md)).

## Sinais de teste (N1.1)
`src/signals.ts` gera 13 sinais por código, com semente fixa (sempre os mesmos bits), a qualquer taxa de amostragem. Nenhuma música comercial.

```
npm run signals --workspace=@slowcore/audio-reference            # grava WAV em data/audio-reference/signals/
```

O mesmo comando grava os sinais também em PCM 16 bits em `data/audio-reference/signals-pcm16/<taxa>/` (`encodeWavPcm16`, com o mesmo arredondamento do motor nativo). É o que o app nativo recebe do decodificador.

## Motor nativo "sem efeito = original" (N4.1b)
Sem efeito, o motor do app nativo tem que devolver as mesmas amostras que recebeu.

No PC (Windows: CMake do Android SDK + Visual Studio Build Tools; no CI: g++):
```
cmake -S apps/android/core/audio/src/test/cpp -B build-engine-tests -DCMAKE_BUILD_TYPE=Release
cmake --build build-engine-tests --config Release
build-engine-tests/Release/engine_tests data/audio-reference/signals-pcm16   # no Windows (no Linux, sem Release/)
```

No celular (sem `connectedAndroidTest`, que desinstala apps):
```
adb install -r apps/android/core/audio/build/outputs/apk/androidTest/debug/audio-debug-androidTest.apk
adb push data/audio-reference/signals-pcm16 /data/local/tmp/slowcore-signals
adb shell am instrument -w -e signalsDir /data/local/tmp/slowcore-signals com.slowcore.core.audio.test/androidx.test.runner.AndroidJUnitRunner
```

## Velocidade e tom igual ao Chrome (N4.2a)
A referência `stages` renderiza no Chrome só o `AudioBufferSourceNode` (velocidade + tom, sem o resto da
cadeia): as velocidades de todos os presets, os limites (0,5x e 1,5x), tons de −7 a +7 semitons e 48 kHz.
O resumo fica em `reference/web-stages.json`; os WAV ficam em `data/` (fora do Git).
```
npm run reference:web --workspace=@slowcore/audio-reference -- --set stages
build-engine-tests/Release/engine_tests data/audio-reference/signals-pcm16 --stages data/audio-reference/web/<navegador>/stages --signals data/audio-reference/signals
```
Resultado (Chrome 159, 2026-12-17): 109 renderizações (3 delas em 1x a 48 kHz, que servem de entrada para os
filtros), 103 idênticas bit a bit e 6 com diferença de no máximo 3,7e-9. As 6 são todas da varredura (sweep), uma delas em 1x, em que o Chrome só copia a entrada:
a diferença vem da varredura gerada pelo Chrome e pelo Node (`Math.exp` arredonda diferente no último bit),
não da velocidade. O teste aceita até 1e-6 (o último bit de um float). O CI roda a mesma comparação com o
Chrome do Linux.


## Filtros igual ao Chrome (N4.3a)
A mesma referência `stages` também renderiza só os 5 `BiquadFilterNode` do motor web (passa-alta, graves,
médios, agudos e passa-baixa), montados como o `AudioGraphController` faz: as combinações de todos os
presets, os limites de cada ajuste e 3 presets a 48 kHz. Os testes do motor C++ usam como entrada a
renderização em 1x do mesmo sinal, que é exatamente o que o Chrome gerou e filtrou.
Resultado (Chrome 159, 2026-12-17): 143 renderizações, 143 idênticas bit a bit. Detalhes que fazem
diferença: o Q do passa-alta e do passa-baixa é em dB; a potência de 10 é feita em float; e o Chrome
troca resultados minúsculos (denormais) por zero.
## Saturação igual ao Chrome (N4.4)
A referência `stages` também renderiza só o `WaveShaperNode` com a curva do motor web e `oversample = '2x'`:
os 7 valores de saturação dos presets, mais 0,7 e 1, em 6 sinais e a 48 kHz. Resultado (Chrome 159,
2026-12-17): 60 renderizações, 60 idênticas bit a bit (a soma dos filtros de 128 pontos precisa ser na
mesma ordem do Chromium).

## Resposta ao impulso do reverb igual ao Chrome (N4.5a)
`stages/ir` guarda a resposta ao impulso das 4 salas gerada no próprio Chrome (`impulseResponse.ts`, sem
normalizar) e `stages/convolver` o `ConvolverNode` sozinho, com `normalize = true`. Resultado (Chrome 159,
2026-12-17): as 8 respostas (4 salas, 44,1 e 48 kHz) idênticas bit a bit às do motor C++; a escala do
`ConvolverNode` igual à nossa a 1e-7, com a soma dos quadrados em 8 trilhas como o Chromium no PC.

## Reverb igual ao Chrome (N4.5b)
`stages/reverb` renderiza o caminho do reverb do motor web (seco × cos, molhado × sin → 2 passa-altas em
190 Hz → `ConvolverNode`) com as salas e quantidades dos presets. Resultado (Chrome 159, 2026-12-17): com
`stages/convolver`, 51 renderizações; o motor C++ fica a −126 dB do pico ou menos, com o mesmo RT60 e a
mesma proporção seco/molhado (a FFT é outra, então não é bit a bit).

## Cadeia inteira (N4.8a)
O motor C++ toca, no PC, as 1166 gravações da N1 (`web-full.json`) do jeito do `renderAudioOffline`: sem a
trava do volume geral, a chuva seguindo o volume da música inteira (`setFixedMusicLoudness`, subindo do
zero em 50 ms como o `setTargetAtTime`) e o mesmo tamanho, com a cauda (`tailFloat`).
- `reference/full-settings.tsv`: os ajustes de cada gravação, tirados do próprio motor web
  (`computeGraphParameters`, `calculateRenderedFrameCount` e `measureLoudnessLufs`). O teste
  `tests/fullSettings.test.ts` refaz a tabela (`-u` regrava) e o `FullSettingsParityTest` do app nativo
  confere que ele monta os mesmos ajustes.
- `stages/texture`: os loops de chuva e tempestade como o Chrome decodifica (o teste usa estes, para
  comparar o motor e não o decodificador do aparelho; o decodificador é conferido na N4.8b).
- `stages/padded`: os presets oficiais com `music` e `impulse` e 10 s de silêncio depois do sinal.
  Quando a fonte acaba, o Chrome joga fora o som que ainda estava dentro dos efeitos (no próximo bloco de
  128 quadros: os 12 ms do atraso da fita e os 6 ms do limitador somem de uma vez). Com o silêncio, a
  fonte segue tocando e a cauda pode ser conferida amostra a amostra.

Para rodar (os WAV do nativo, ~5 GB, e `residuals.tsv` ficam em `data/audio-reference/native/`):
```
engine_tests --stages <web>/<Chrome>/stages --signals data/audio-reference/signals \
  --full packages/audio-reference/reference/full-settings.tsv \
  --core data/audio-reference/web/<Chrome da N1> --full-out data/audio-reference/native
npm run reference:native --workspace=@slowcore/audio-reference
```
`SLOWCORE_FULL_ONLY=<trecho>` toca só as gravações com o trecho no nome.

Resultado (Chrome 159, 2026-12-18), resumo em `reference/native-vs-web.json` (conferido por
`tests/nativeCompare.test.ts`):
- as 1166 com o mesmo tamanho, nenhuma amostra inválida;
- durante a música, nas 554 com WAV: tom 0 cent, volume até 0,001 LU, espectro até 0,014 dB, RT60 até
  0,2 %, harmônicos até 0,003 dB, pico verdadeiro até 0,007 dB. Pela energia, "Idêntico" (≤ −80 dB) em
  525; as 29 restantes são a fita do Cassete (até −34 dB no impulso: o erro de −60 dB do próprio Chrome no
  atraso que oscila, N4.6b) e a chuva sobre o impulso (−75 dB pela energia, mas o pico da diferença fica
  abaixo de −105 dB: o loop guardado em 16 bits);
- pelo pico da diferença: até −52,9 dB com a fita ou a chuva com a música alta (o limitador aumenta
  diferenças mínimas por instantes), até −64 dB no resto; 114 gravações saem idênticas bit a bit
  (Daycore, Sped Up e Bass Boost, sozinhos ou misturados);
- a cauda (38 gravações com silêncio no fim): até −89,8 dB, e −57,9 dB com a fita; a cauda que o tocador
  soa depois da música (`tailFloat`) dá o mesmo;
- as 612 misturas de 2 ambientes: pico e RMS iguais (até 0,01 dB); o pico verdadeiro nunca passa o do
  Chrome e fica até 0,97 dB abaixo nas misturas com a fita e a música alta, onde o corte do fim no
  Chrome cria um degrau entre as amostras (na parte com música é igual).

## Cadeia inteira no celular (N4.8b)
`scripts/compare-device.mjs` roda o mesmo `engine_tests` (modo `--dump`) no celular e no PC ao mesmo tempo, nas
1166 gravações, e compara o som que chega pelo cabo, sem gravar WAV. O executável do celular é compilado com o
NDK do app (as mesmas opções do `CMakeLists.txt` do motor):
```
cmake -S apps/android/core/audio/src/test/cpp -B build-engine-arm -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE=<sdk>/ndk/27.3.13750724/build/cmake/android.toolchain.cmake \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26
cmake --build build-engine-arm
adb shell mkdir -p /data/local/tmp/slowcore-n48b/stages/44100 /data/local/tmp/slowcore-n48b/stages/48000
adb push build-engine-arm/engine_tests packages/audio-reference/reference/full-settings.tsv \
  data/audio-reference/signals data/audio-reference/signals-pcm16 /data/local/tmp/slowcore-n48b/
adb push <web>/<Chrome>/stages/44100/texture /data/local/tmp/slowcore-n48b/stages/44100/
adb push <web>/<Chrome>/stages/48000/texture /data/local/tmp/slowcore-n48b/stages/48000/
adb shell "cd /data/local/tmp/slowcore-n48b && chmod 755 engine_tests && ./engine_tests signals-pcm16"
node packages/audio-reference/scripts/compare-device.mjs --pc <engine_tests do PC> --stages <web>/<Chrome>/stages
```
No Git Bash do Windows, use `MSYS_NO_PATHCONV=1` para os caminhos do celular não serem trocados. O resumo fica em
`reference/device-vs-pc.json`, conferido por `tests/deviceCompare.test.ts`.

Resultado (moto g05, 2026-12-18): os testes do motor passam no celular, e nas 1166 gravações:
- 107 iguais bit a bit e nenhuma amostra inválida;
- nas outras, só arredondamento: no máximo 3,3e-6 (−109 dBFS, um nono de um passo de 16 bits). Com música, a
  energia da diferença fica em −124,7 dB ou menos. Nos impulsos e tons abafados a saída é quase muda e o dB
  relativo sobe (até −99 dB), mas o erro é o último bit do float (4,8e-7, −126 dBFS);
- 2 gravações com um trecho de 16 e 31 ms mais diferente (pico de −53 e −73 dB). O limitador decide a cada 32
  quadros se aperta ou solta o volume; ali os dois números empataram até a sétima casa e o último bit escolheu
  um lado em cada aparelho (conferido imprimindo a decisão nos dois). É do algoritmo do Chromium; o som volta a
  ser igual logo depois.

**O decodificador da chuva** (`RainDecoderDeviceTest`, com `-e textureDir .../stages/48000/texture`): contra o
Chrome a 48 kHz, sem atraso e com a energia da diferença a −70,5 dB (chuva) e −69,2 dB (tempestade). Achado: o
decodificador do Android entrega 648 quadros a mais no fim (13,5 ms, o enchimento do último pacote Opus), um
tropeço a cada volta do loop. `OggOpusLength` lê no arquivo o tamanho certo e o app corta o resto.

## Relatório e pico verdadeiro (N4.8c)
`npm run reference:report --workspace=@slowcore/audio-reference` monta, com os resumos de `reference/`, a página
`data/audio-reference/report/antes-depois.html` (só no PC): as diferenças em português simples, cada preset
antes e depois, com os sons para ouvir, e a proteção do volume máximo. Abra no navegador do PC.

`scripts/true-peak-stress.mjs` mede o pico verdadeiro do caminho dos efeitos com 8 sons agressivos nas 396
combinações de efeito, sem a trava extra, como o motor web (`engine_tests --peaks`), e com ela, como o app toca
(`--peaks-guard`). Resumo em `reference/true-peak-stress.json`, conferido por `tests/truePeakStress.test.ts`. Roda
em prioridade baixa, com 2 processos, e continua de onde parou (apague `data/audio-reference/stress/` para medir
de novo):
```
node packages/audio-reference/scripts/true-peak-stress.mjs --exe <engine_tests> --stages <web>/<Chrome>/stages
```
No Windows, depois de mudar um `.h` do motor, compile com `--clean-first`: o projeto do Visual Studio pode refazer
só parte dos arquivos e misturar versões.

Resultado (2026-12-18):
- nas 1140 gravações com efeito da N1, o pior é −1,13 dBTP, e a trava extra não age;
- com sons até 0 dBFS (o máximo de um arquivo), o motor web passa de −1 dBTP em 10 das 396 combinações, em algum
  dos 5 sons, 8 delas com 8D. Só uma passa de 0: Nightcore + 8D, +0,26, com a bateria cortada 12 dB acima;
- 2 a 4 vezes acima do máximo (só teoria), até 9 combinações passam; o pior é +0,39;
- **com a trava extra do app nativo (`PeakGuard`), nenhuma passa de −1,1 dBTP em nenhum dos 8 sons.**

As comparações com o Chrome (`--full`, `--dump`) desligam a trava extra, que o motor web não tem: ela atrasa o som
88 quadros (2 ms).

## Teste cego ABX (N4.8d)
`npm run abx --workspace=@slowcore/audio-reference` abre no Chrome do PC uma página em que um trecho de 20 s de uma
música sua toca pelos dois motores: o do app atual (`renderAudioOffline`, na própria página) e o do app nativo
(`engine_tests --dump-guard`, com a trava extra, como no app). São 16 rodadas: A e B são os dois motores, sorteados,
e X é um dos dois, sorteado de novo a cada rodada. 12 acertos ou mais é diferença percebida (3,8 % de chance no
palpite, `src/abx.ts`).
- Os sons saem alinhados (os 88 quadros da trava extra são descontados), com o mesmo volume (LUFS) e em repetição, com
  4 s de música antes do trecho para o eco já estar cheio. Toda troca passa pelo mesmo silêncio curto.
- O servidor só atende à própria página, em `127.0.0.1`. A música temporária é apagada depois de usada, e o resultado
  fica em `data/audio-reference/abx/resultados.json`, sem o nome dela.
- Na primeira vez, e quando o motor muda, o script compila o `engine_tests` (`--exe <caminho>` usa um pronto).

Conferido com uma música gerada por código em 7 efeitos: a diferença entre A e B vai de −126 dB (Slowed + Reverb) a
−87 dB (Fita Cassete).

## Passagem suave (N4.7c2)
A etapa `crossfade` do Chrome toca o sinal A (× ganho) e, nos últimos `fade` segundos dele, começa o sinal
`next`: cada um passa por um GainNode com `linearRampToValueAtTime` (A de 1 a 0, B de 0 a 1) e a soma
pela trava do volume geral, como o tocador do Arquivo Local. Pasta `next<B>_fade<F>_gain<G>`; o arquivo tem
o nome de A. Resultado (Chrome 159, 2026-12-18): 5 gravações, a mistura do motor C++ fica a no máximo
−118,6 dB do pico (a diferença é o arredondamento da rampa em float).

## Trava do volume geral (N4.7c1)
A etapa `master` das gravações do Chrome passa o sinal (× 1, 2 ou 4) só pela trava do volume geral do
tocador do Arquivo Local (`createCrossfadeGuard`: ganho de 1/4 → WaveShaper com joelho −1,45 e teto
−1,1 dBFS). O motor nativo tem que sair igual bit a bit.

## Exportar igual ao app antigo (N4.10c)
`npm run reference:export --workspace=@slowcore/audio-reference -- <pasta> [--write]` compara os WAV exportados pelo
app nativo no celular com os do app antigo: a gravação do `renderAudioOffline` no Chrome passada pelo
`encodeWavFromChannels` da extensão. Os WAV do celular saem do `TrackExporterDeviceTest`, com `-e signalsDir <pasta>`
(a pasta tem `44100/music.wav` e `48000/music.wav` em PCM 16 bits e o `full-settings.tsv`), em `files/export` do app
de teste. Resultado em `reference/export-vs-web.json` (2026-12-19, moto g05): 38 arquivos com o mesmo número de
quadros e diferença de −68 a −85 dB durante a música. O volume fica até 0,46 dB mais baixo, porque o app nativo ajusta
pelo pico verdadeiro (entre as amostras): os arquivos do app antigo chegavam a −0,55 dBTP, os novos ficam em −0,94 ou menos.

## Ritmo e timbre iguais ao app antigo (N4.10a)
`reference/analysis-web.json` guarda o BPM e o perfil do som que o app antigo acha (`bpmEstimator.ts`) em sinais
descritos por regras e nos 13 sinais de teste em PCM 16 bits. `tests/analysisReference.test.ts` confere o arquivo
com o código real (para regravar: `npx vitest run tests/analysisReference.test.ts -u`). O app nativo é comparado em
`TrackRhythmParityTest` (no PC) e em `TrackAnalysisDeviceTest` (no celular, com o `analysis-web.json` copiado para
dentro da pasta dos sinais).

## Mesmo volume igual ao app antigo (N4.7b)
`reference/loudness-web.json` guarda o volume (LUFS), o pico e o ganho do "mesmo volume" do app antigo
(`measureLoudnessAndPeak` e `computeNormalizationGainDb` de `rainTextures.ts`) para 11 sinais descritos
por regras simples e 140 combinações de volume e pico. O teste `tests/loudnessReference.test.ts` confere o
arquivo com o código real (`SLOWCORE_WRITE_LOUDNESS=1` regrava); o app nativo confere a sua conta com ele.

## Limitador igual ao Chrome (N4.7a)
`stages/limiter` renderiza só o estágio final do motor web (`createPeakGuard`: compressor → ganho →
trava), com a entrada multiplicada por 1, 2 ou 4 (0, +6 e +12 dB). Resultado (Chrome 159, 2026-12-18):
17 renderizações, o limitador do motor C++ é idêntico bit a bit; amostras até −1,57 dBFS; o pico
verdadeiro chega a +0,28 dBTP com bateria a +12 dB, no Chrome e no nativo.

## Medidor da chuva igual ao Chrome (N4.6c)
`stages/meter` renderiza só o filtro do medidor que guia o volume da chuva no motor web (passa-alta
38 Hz e prateleira +4 dB em 1,5 kHz, com os lados somados em mono). Resultado (Chrome 159,
2026-12-18): 6 renderizações, o medidor do motor C++ é idêntico bit a bit.

## Fita igual ao Chrome (N4.6b)
`stages/tape` renderiza só o wow/flutter do motor web (`DelayNode` de 12 ms com os dois osciladores,
wow/flutter 0, 0,25, 0,5 e 1) e `stages/hiss` só o chiado (loop de 8 s com semente fixa, passa-alta,
passa-baixa e ganho, níveis 0,45 e 1). Resultado (Chrome 159, 2026-12-18): o chiado do motor C++ é
idêntico bit a bit; o wow/flutter tem o mesmo erro do Chrome contra a conta exata (o Chrome acha a
posição de leitura em float), a −60,6 dB do pico ou menos.

## 8D igual ao Chrome (N4.6a)
`stages/pan8d` renderiza só o 8D do motor web: oscilador senoidal (0,05, 0,14 e 0,4 Hz) × 0,85 no `pan`
de um `StereoPannerNode`. Resultado (Chrome 159, 2026-12-17): 14 renderizações; o motor C++ fica a
−124 dB do pico ou menos (o oscilador do Chrome lê uma tabela de seno; o nosso calcula o seno direto).

## Referência do motor web (N1.2)
`scripts/render-web-reference.mjs` abre o Chrome (ou Edge) instalado **sem tela**, carrega uma página com o **mesmo** `offlineRenderer.ts` + `audioGraph.ts` da extensão e passa cada sinal pelos presets. A saída não é normalizada: é o que o motor entrega ao player.

```
npm run reference:web --workspace=@slowcore/audio-reference                  # conjunto "core" (~550 renderizações, ~5 min)
npm run reference:web --workspace=@slowcore/audio-reference -- --set full    # + todas as misturas de 2 ambientes (só resumo)
npm run reference:web --workspace=@slowcore/audio-reference -- --only cassette   # investigar um pedaço
```

- **O que vai para o Git:** `reference/web-<conjunto>.json`, com o navegador, tamanho, pico, RMS e impressão digital de cada renderização.
- **O que não vai para o Git:** os WAV, que ficam em `data/audio-reference/web/<navegador>/` e podem ser gerados de novo quando precisar.

### O que a referência mostrou (Chrome 159, 2026-12-17)
- **Repetição:** rodando duas vezes na mesma máquina, todos os resultados saem iguais bit a bit, **menos os que têm o efeito de fita** ("Fita Cassete"). Neles o próprio Chrome varia até 0,0001 (−79 dB), por causa do atraso modulado (wow/flutter). Esse é o piso natural desse efeito.
- **Limitador (antes da correção):** com música normal (pico −3 dBFS), 54 de 98 presets e misturas de 1 ambiente passavam de −1 dBFS, e o pior chegava a +0,75 dBFS. Nas 306 misturas de 2 ambientes, 277 passavam de −1 dBFS e 173 passavam de 0 dBFS (pior: +1,9 dBFS). Com a música +12 dB, quase todas passavam de 0 dBFS.
- **Limitador (depois da correção, pendência 18.P1):** o compressor passou a começar em −4 dBFS (joelho 0, razão 20, sem o ganho automático, cuja conta foi conferida no próprio Chrome), seguido de uma trava fixa (`apps/extension/src/audio/peakGuard.ts`). Nenhuma das 1.140 renderizações com efeito passa de −1 dBTP: o pior caso é −1,13 dBTP, com 8D e música +12 dB; com música normal, o pior é −2,2 dBTP. Sinais baixos saem 0,4 dB mais baixos que antes (era o ganho automático), e o preset Normal continua igual bit a bit. O teste `webReference.test.ts` confere isso em toda a referência.

## Medidor (N1.3)
`src/meter.ts` mede qualquer saída (do motor web ou do nativo) do mesmo jeito:

| Medida | Função | Como |
|---|---|---|
| Duração | `durationSeconds`, `soundEndSeconds` | pelas amostras; fim real = última amostra acima de −80 dB |
| Tom | `dominantFrequency`, `cents` | pico da FFT refinado na transformada contínua (erro < 0,05 cent em seno puro) |
| Harmônicos | `harmonics` | 2º ao 5º em dB relativo à fundamental, e a THD |
| Espectro | `thirdOctaveBandsDb` | 30 bandas de 1/3 de oitava (25 Hz a 20 kHz), nível RMS por banda |
| Reverb | `reverbTime` | integração de Schroeder: T20, T30 e EDT |
| Volume | `integratedLoudness` | LUFS integrado (BS.1770-4); a 48 kHz os filtros batem com a tabela da norma |
| Pico verdadeiro | `truePeakDb` | 4x com filtro sinc de janela Kaiser (128 pontos) |
| Comparação | `nullTest` | maior diferença por amostra e resíduo em dB |

Cada medida é testada com sinais de valor conhecido (`tests/meter.test.ts`).

```
npm run reference:measure --workspace=@slowcore/audio-reference   # mede os WAV da referência (~2 min)
```

O resultado vai para `reference/web-measures.json`. O `tests/webMeasures.test.ts` confere essas medidas contra o que cada preset promete:
- o tom é velocidade × tom escolhido, com erro < 1 cent;
- a duração cresce na proporção da velocidade;
- as salas grandes passam de 3 s de reverb e os presets secos ficam abaixo de 0,5 s;
- o Normal sai intacto.

**Limites conhecidos da medida:**
- **RT60:** é medido na saída inteira (som direto + reverb). Serve para comparar os dois motores, não como número de sala.
- **Fita Cassete, Chuva e Tempestade:** o chiado e a chuva continuam tocando, então não há queda de reverb a medir.
- **Tons graves (até 440 Hz) com muito reverb ou 8D:** o volume sobe e desce dentro da janela de medida, o que entorta a leitura do tom em até ~7 cents.

## Conferência no celular (N1.4)
A mesma página roda no WebView do celular ligado no cabo. A bancada `tools/native-bench` precisa estar instalada; ela tem a tela `WebReferenceActivity`.

```
npm run reference:web --workspace=@slowcore/audio-reference -- --device   # ~30 min no moto g05
npm run reference:compare --workspace=@slowcore/audio-reference           # celular × PC, amostra a amostra e pelas medidas
```

**Resultado (WebView 159 no moto g05 × Chrome 159 no PC):**
- Todos os 554 resultados têm o mesmo tamanho, e 101 saem iguais bit a bit.
- O resíduo é de −82,5 dB ou menos.
- Tom, volume, espectro e RT60 ficam praticamente iguais.

Ou seja: o PC serve de referência para o celular, e nenhum limite da ADR 014 precisou abrir. O resumo fica em `reference/webview-vs-web.json`, e o teste `webviewCompare.test.ts` guarda essa conclusão.
