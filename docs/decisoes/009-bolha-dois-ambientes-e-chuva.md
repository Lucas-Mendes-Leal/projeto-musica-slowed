# ADR 009 — Bolha com até 2 ambientes e chuva ao lado da música

**Status:** Aceita  
**Data:** 2026-12-09  
**Complementa:** [ADR 005](005-android-caminho-c-bolha-audioeffect.md) (Bolha e `AudioEffect`) e [ADR 008](008-ate-dois-ambientes-e-personalizados.md) (até 2 ambientes)  
**Plano:** [`docs/plano.md`](../plano.md), Fase 8 (Etapas 8.0–8.3)

---

## Contexto

A Fase 7 levou a mistura de até 2 ambientes para o popup, a gaveta, o Arquivo Local, o APK e o Estúdio V3. A **Bolha** (efeito por cima de outros apps de música) continuava com um chip por vez e mandava só um ambiente no *handoff* para o player do SlowCore.

Sobre o áudio de outro app, o Android só deixa aplicar **eco e equalização** (`EnvironmentalReverb`/`PresetReverb` + `Equalizer`/`DynamicsProcessing`/`BassBoost`). Velocidade, saturação e 8D já eram ignorados com aviso. Também não dá para **somar** um som novo (a chuva) dentro do áudio de outro app.

## Decisões

### 1. Mesmas regras da Fase 7, conferidas em Kotlin

- `audiofx/AmbienceMixRules.kt` repete em Kotlin os grupos, os 4 pares bloqueados, a regra de toque nos chips e a mistura de 2 ambientes **sobre Normal** (velocidade 1). A fonte continua sendo `packages/audio-presets`.
- **Paridade:** o pacote gera `schema/bubble-ambience-mixes.json` (`buildBubbleAmbienceRules`) com:
  - grupos;
  - os 66 pares, com o motivo dos bloqueados;
  - as 12 + 51 misturas;
  - os 768 toques possíveis nos chips.
  
  O JUnit confere o Kotlin contra esse arquivo, caso a caso.
- **1 ambiente** continua sendo o preset oficial sem mudança. **2 ambientes** viram um id `"a+b"` na ordem fixa dos grupos (ex.: `lofi+bass-boost`). Por isso o formato salvo da Bolha não mudou.

### 2. Chips da Bolha

| Chip | Como funciona na Bolha |
|---|---|
| Reverb Sala, Normal | Entram sozinhos (desmarcam os ambientes) |
| Lo-Fi Vinil, Quarto ao Lado, Debaixo d'Água, Rádio Antigo, Bass Boost | Eco + equalização, misturam até 2 |
| Shopping Vazio, Show ao Vivo *(novos)* | Eco grande + equalização |
| Phonk *(novo)* | Só o grave; a saturação fica no aviso "só no SlowCore" |
| Chuva, Tempestade *(novos)* | Eco + equalização **e** o loop tocado ao lado da música (item 3) |
| Fita Cassete, 8D | Ficam fora: precisam mexer no próprio áudio |

- **Toque:** mesma regra da Fase 7.
  - Tocar no chip ativo desmarca.
  - Um chip do mesmo grupo troca o anterior.
  - Um terceiro ambiente, ou um par que não combina, fica apagado. Tocar nele mostra o motivo **dentro do painel**, em âmbar, por 4 s (um *Toast* ficava escondido atrás da Bolha).
  - Tirar o último ambiente volta para Normal.
- **Notificação e acessibilidade** usam o nome combinado ("Lo-Fi Vinil + Bass Boost").
- ***Handoff*** para o player do SlowCore (chips Slowed/Nightcore/Sped Up) leva os dois ambientes: o primeiro em `HANDOFF_AMBIENCE` e o segundo no novo `HANDOFF_SECOND_AMBIENCE`.
  - O par é validado de novo no `MainActivity` e na página.
  - Um par que não combina fica só com o primeiro.

### 3. Chuva ao lado da música

- **Som próprio do SlowCore, sem foco de áudio.** A Bolha toca o loop CC0 do APK (o mesmo do app) com `MediaPlayer` e **não pede foco de áudio**, então o app de música não recebe aviso para pausar ou abaixar.
- **Teste no moto g05:** Spotify, YouTube Music e YouTube continuaram tocando junto com a chuva. Nenhum pausou, nenhum foi abaixado (lista de *ducked players* vazia), e a fila de foco ficou só com o app de música.
- **Volume fixo com controle**, porque ouvir o áudio de outro app exigiria permissão de gravar.
  - A conta parte do volume típico do streaming (−14 LUFS).
  - Com o nível 0,5, a chuva fica 14 LU abaixo da música, o mesmo ponto aprovado de ouvido no app.
  - O controle **Volume da chuva** vai de 0 a 100 %, em passos de 5 %.
  - O ganho tem teto 1. Os loops têm pico ≤ −3,5 dBFS, então a chuva sozinha nunca estoura.
- **Toca só quando faz sentido.** A chuva pausa e volta junto com o app de música.
  - **Como detecta a música:** pela lista de players ativos que o Android mostra a qualquer app (`AudioPlaybackCallback`, dados anônimos, sem permissão extra).
  - **Marca da chuva:** o player da chuva usa a marca `CONTENT_TYPE_SONIFICATION` para não contar a si mesmo. Contar e descontar o próprio player falhava enquanto ele ainda estava começando.
  - **Player do SlowCore:** a chuva não toca por cima dele, porque ele já tem a chuva dele.
- **Loop sem emenda:** dois `MediaPlayer` encadeados com `setNextMediaPlayer`.
- **Ajuste manual:** mexer no eco ou nos graves mantém a chuva. O volume e a chuva manual voltam iguais ao reabrir a Bolha.
- **Paridade:** arquivos e volumes medidos dos loops são conferidos no JUnit contra `apps/extension/src/audio/rainTextures.ts`.

## Consequências

- **Proteção auditiva:** a chuva da Bolha não passa pelo *limiter* do app de música; a soma é feita pelo mixer do Android. A segurança vem do teto de ganho e do pico dos loops, e o eco e a equalização continuam com o *limiter* do motor nativo.
- **Detecção de música:** a lista de players é anônima. Um som de outro app tocando como mídia também conta como "música tocando", por exemplo um jogo que usa `USAGE_MEDIA`.
- **Fora desta fase:**
  - Fita Cassete e 8D na Bolha (talvez no Modo Estúdio no futuro);
  - chuva acompanhando o volume real da música sobre outros apps;
  - 3 ou mais ambientes.
- Nada de API paga e nenhum áudio de terceiros novo: os loops são os mesmos CC0 da Fase 6.
