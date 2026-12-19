# ADR 014 — Motor de som nativo em C++ sobre Media3, módulos e limites dos testes de som

- **Data:** 2026-12-17
- **Estado:** aceita (fecha a N0 do [plano do app nativo](../plano-app-nativo.md))
- **Completa:** [ADR 013](013-app-android-nativo-kotlin.md)
- **Base:** pesquisa da N0.1, inventário da N0.2 ([`inventario-app-atual.md`](../inventario-app-atual.md)) e medições da N0.3 ([`tools/native-bench/RESULTADOS-N0.3.md`](../../tools/native-bench/RESULTADOS-N0.3.md))

## Contexto
A ADR 013 decidiu fazer o app Android nativo, mas deixou em aberto em que linguagem fica o motor de som, como ele entra no player e com que limites se prova que o som ficou igual ao do motor web. A N0.3 mediu uma cadeia de teste no moto g05:
- com o mesmo algoritmo, Kotlin e C++ empataram na média, mas o Kotlin teve atrasos repentinos 2 vezes maiores, alguns acima do tempo do bloco;
- o reverb é ~80% do custo;
- com a velocidade no começo da cadeia, o Media3 tocou sem falha e com a posição certa.

O mesmo código C++ também compilou e rodou no PC com o compilador da Microsoft (Build Tools 2019) que já está instalado.

## Decisão

### 1. Motor de som
1. **Núcleo em C++17**, puro: sem nada de Android, sem JNI e sem alocar memória durante o processamento. O mesmo código compila:
   - no app, pelo NDK;
   - no PC, pelo MSVC, para os testes de som rodarem sem celular.
2. **Uma camada fina de JNI** e um **`AudioProcessor` do Media3 em Kotlin**, com uma chamada ao C++ por bloco.
3. **Uma cadeia própria** (`AudioProcessorChain`) com um processador só, na mesma ordem do motor web:
   1. velocidade/tom (interpolação linear, igual ao `playbackRate` + `detune` do Chromium);
   2. filtros;
   3. saturação 2x;
   4. reverb;
   5. 8D;
   6. texturas;
   7. compressor;
   8. **limitador de pico verdadeiro a −1 dBTP**.
4. **A velocidade é controlada pelo nosso processador**, e não por `setPlaybackParameters`:
   - o processador guarda o mapa "saída → entrada" para o Media3 calcular a posição;
   - trocar a velocidade não apaga a cauda do reverb.
5. **Formato de áudio:**
   - entrada e saída em PCM de 16 bits, com cálculo interno em float;
   - a saída em float desliga a cadeia do Media3, por isso não é usada.
6. **Buffer de 250 ms** (`setTargetPcmBufferDurationUs`): os controles respondem mais rápido que com os 500 ms padrão, e não houve falhas.
7. **Reverb com convolução particionada não uniforme:** blocos pequenos no começo, para não ter atraso, e grandes na cauda. A FFT é a da Signalsmith (MIT), que já está no projeto.
8. **Proteções:**
   - flush-to-zero ligado na thread de áudio;
   - mudança de parâmetro sempre em rampa curta, para não estalar;
   - ao pular para outro ponto da música, as caudas e linhas de atraso são zeradas.
9. **Código portado do Chromium** (compressor, curvas e normalização do reverb): é BSD e entra com os avisos de licença no arquivo e numa tela "Licenças" no app. Código GPL ou AGPL não entra.
10. **Sem offload:** o moto g05 não tem. Se um celular tiver, ele pode ser usado só no preset "Original"; isso fica para depois.

### 2. Projeto e módulos
- **O app novo fica no mesmo build Gradle de `apps/android`**, para dividir código com o app antigo (N3).
  - O Media3 1.11 exige compileSdk 36 e Kotlin 2.2, então o Kotlin do build sobe para 2.2.10.
  - O app antigo continua com compileSdk 35, e **todos os testes dele precisam continuar verdes**.
- **Módulos:**

  | Módulo | O que tem |
  |---|---|
  | `:app` | app antigo, sem mudança de comportamento |
  | `:nativo` | app novo: telas em Compose e o serviço de música |
  | `:core:audio` | motor C++, JNI, processador e cadeia |
  | `:core:presets` | catálogo gerado de `packages/audio-presets` |
  | `:core:*` | os módulos da N3 (playlists, downloads, letras, ponte com o PC, histórico, backup, Bolha) |

- **A bancada `tools/native-bench` fica como está**, só como registro da N0.3. Ela não é base do app.

### 3. Limites dos testes de som (antes × depois)
**Referências:**
- **Principal:** o motor web renderizado no Chromium sem tela no PC (N1.2), que roda nos testes automáticos.
- **Piso:** o WebView do moto g05 (N1.4). Se o Chromium do PC e o do celular diferirem mais que um limite, o limite passa a ser essa diferença, e isso fica anotado.
  - **Medido em 2026-12-17** (Chrome 159.0.8154.60 no PC × Android WebView 159.0.8154.58 no moto g05, 554 renderizações): **nenhum limite precisou abrir**.
    - Todos os resultados têm o mesmo tamanho, e 101 saem iguais bit a bit.
    - O resíduo fica em −82,5 dB ou menos em todos.
    - Tom: 0 cent; volume: 0,001 LU; espectro: 0,004 dB; RT60: 0%.
    - Por amostra, só 18 casos passam de 0,0001, todos com fita, reverb grande ou compressor segurando +12 dB, e sempre abaixo de 0,002.
  - **Efeito de fita:** o próprio Chrome do PC varia até −79 dB entre duas rodadas. Esse é o piso natural desse efeito.

Texturas e ruídos usam os **mesmos geradores com a mesma semente** do motor web, para poderem ser comparados.

| Classe | Onde vale | Limite |
|---|---|---|
| **Idêntico** | velocidade/tom, filtros, curva de saturação, 8D, ganho | diferença amostra a amostra ≤ 0,0001 (resíduo do "null test" ≤ −80 dB) |
| **Equivalente** | reverb (FFT diferente), compressor | resíduo ≤ −60 dB; tempo de queda do reverb (RT60) ±5%; resposta por 1/3 de oitava ±0,5 dB; ganho do compressor ±0,1 dB |
| **Perceptual** | cadeia completa por preset e combinação de ambientes | duração ±0,1%; tom ±1 cent; espectro por 1/3 de oitava ±1 dB; volume (LUFS integrado) ±0,5 LU; harmônicos ±1 dB |
| **Segurança** | todo preset e toda combinação, também com entrada +12 dB | pico verdadeiro (sobreamostragem 4x, BS.1770) **≤ −1,0 dBTP**; nenhuma amostra inválida (NaN/infinito) |

- **"Null test"** é subtrair um resultado do outro e medir o que sobra. Ele só é usado onde não há mudança de velocidade feita de jeitos diferentes.
- **Teste cego ABX:** 16 rodadas com o volume igualado e o Dolby do celular desligado.
  - Passa se o usuário **não** chegar a 12 acertos (12 ou mais é a diferença percebida, com p < 0,05).
  - Só é feito depois de as medidas acima passarem.
- **ViSQOL** (nota de qualidade de áudio da Google, Apache-2.0) serve só como alarme quando a nota cair, sem limite de aprovação.
- **O que vai para o Git e o que não vai:**
  - as impressões digitais (medidas em JSON) vão;
  - os WAV ficam só no PC.
- **Os testes rodam sempre:** os do núcleo C++ no PC e os do Kotlin no Gradle e no CI.
- **Motor web reprovado na segurança:** se a N1 confirmar que o motor web passa de −1 dBTP (suspeita da N0.1), ele é registrado como "reprovado na segurança" na referência. O nativo tem que passar mesmo assim. Corrigir o motor web é decisão do usuário.
  - **Confirmado na N4.8c (2026-12-18):** o motor web passa de −1 dBTP em 10 de 396 combinações com sons agressivos até 0 dBFS (pior: +0,26). O nativo ganhou uma trava extra depois do limitador (`PeakGuard`, teto de −1,1 dBTP) e não passa em nenhuma. O motor web continua como está.

## Consequências
- **Nova ferramenta no PC:** o MSVC (Build Tools 2019, já instalado) passa a ser usado para os testes do núcleo C++.
- **Subir o Kotlin no app antigo** é um risco pequeno, coberto pelos testes dele e por uma conferência no moto g05.
- **Mais trabalho no motor:** a velocidade, o mapa de posição e a suavização dos parâmetros são código nosso.
- **A meta da N4.9 continua:** gastar menos da metade do processador do app atual tocando. Na N0.3, a cadeia completa com o reverb leve ficou em ~35%, contra ~58% do app atual.
