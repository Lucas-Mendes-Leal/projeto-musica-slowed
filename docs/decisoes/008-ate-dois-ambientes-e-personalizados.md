# ADR 008 — Até 2 ambientes na mistura e personalizados de velocidade

**Status:** Aceita  
**Data:** 2026-12-09  
**Complementa:** [ADR 007](007-misturas-e-texturas-de-ambiente.md) (mistura de velocidade + 1 ambiente)  
**Plano:** [`docs/plano.md`](../plano.md), Fase 7 (Etapas 7.0–7.8)

---

## Contexto

O formato mais comum dos vídeos que inspiram o projeto é *slowed + reverb + bass boosted + rain*: um preset de velocidade com **dois** ambientes. A Fase 6 só juntava um. Também faltava deixar um **preset personalizado** de velocidade (o Slowed do próprio usuário) receber ambiente.

Liberar "qualquer ambiente com qualquer ambiente" não funciona, porque dois ambientes disputam os mesmos ajustes:
- Rádio Antigo corta os graves que o Bass Boosted soma;
- Abafado + Debaixo d'Água empilham cortes e viram lama;
- dois ecos não somam, porque a regra é um só eco.

## Decisões

### 1. Grupos: no máximo 1 ambiente por grupo e 2 no total

| Grupo | Ambientes | Define na mistura |
|---|---|---|
| Timbre | `lofi`, `muffled`, `underwater`, `vintage-radio` | médios, agudos e cortes |
| Lugar | `empty-mall`, `concert-hall`, `8d-audio` | eco e 8D |
| Grave | `bass-boost`, `phonk-drive` | graves e saturação |
| Fita | `cassette` | *wow/flutter* e chiado |
| Chuva | `rain`, `storm` | camada de chuva |

- A ordem da tabela é a **ordem fixa** da mistura. Os dois ambientes são sempre guardados nessa ordem, então a ordem dos cliques não muda o resultado (*Bass + Chuva* = *Chuva + Bass*).
- **Pares bloqueados**, mesmo sendo de grupos diferentes (cada um com o motivo mostrado na tela):
  - Rádio Antigo + Bass Boosted e Rádio Antigo + Phonk: um corta o grave que o outro soma;
  - Debaixo d'Água + Chuva e Debaixo d'Água + Tempestade: a chuva ficaria nítida sobre a música submersa.
  - *Quarto ao Lado + Chuva* continua liberado ("música no quarto, chuva na janela").
- Resultado: 51 pares liberados, que com os 6 presets de velocidade dão 306 misturas novas.

### 2. Regras da mistura de 2 ambientes (fonte única em `packages/audio-presets`)

| Ajuste | Regra |
|---|---|
| Velocidade e tom | do preset de velocidade (no Automático, do BPM) |
| Corte de agudos | o menor de todos (mantém o anti-chiado do Nightcore) |
| Corte de graves | o maior |
| Saturação | a maior, com teto de `0,45` |
| Eco | um só, o mais forte (no empate, o do ambiente que vem depois), no máximo `0,6` |
| Graves | o corte, se algum ambiente corta; senão o maior, no máximo `+7 dB` |
| Médios e agudos | do primeiro ambiente na ordem fixa (o de Timbre, se houver) |
| 8D | ligado se algum ambiente liga |
| Texturas | o maior valor de cada uma (Fita + Chuva tocam juntas) |

- **Mistura de 1 ambiente fica idêntica à da Fase 6:** as 91 do `preset-combinations.json` não mudaram.
- A fileira só aparece com um preset de velocidade (ou um personalizado de velocidade, item 4). *Normal* + ambiente continua sendo o ambiente sozinho.
- **Paridade TypeScript × Python:** `schema/preset-pair-combinations.json` é gerado com as 306 misturas, e o backend confere `combine_presets()` contra ele, mistura por mistura.
- **Volume:** as 9 piores misturas ficaram entre -3,0 e -9,9 dBFS no motor Python, com o *limiter* no fim da cadeia, como sempre. As 7 prévias de ouvido foram aprovadas sem ajuste de regra.

### 3. Dados e regra de toque

- **Novo campo opcional `secondAmbienceId`.** `ambienceId` continua igual, e dados antigos continuam válidos.
- **O *clamp* (TS e Python) só mantém o segundo ambiente quando:**
  - existe o primeiro;
  - os dois são de grupos diferentes;
  - o par é liberado.
  
  Ele também reordena os dois.
- **Preset inteiro limpa a mistura:** trocar por um preset inteiro limpa os dois ambientes e as texturas (`mergeSettingsPatch`). O atalho **Ligar** guarda os dois (`lastActiveSecondAmbienceId`).
- **Regra única de toque, no pacote:** `toggleAmbienceSelection`, `getAmbienceChipStatus` e `getSelectedAmbiences`. A extensão, a gaveta do APK e o Estúdio V3 usam a mesma regra.
  - tocar num chip ativo desmarca;
  - um chip do mesmo grupo troca;
  - um chip de outro grupo soma, se houver vaga e o par combinar;
  - senão, o chip fica apagado, com o motivo no título ("Máximo de 2 ambientes…" ou "Não combina: …");
  - **Nenhum** limpa os dois.
- **Nome combinado:** "Slowed + Reverb + Bass Boosted + Chuva". O WAV do Arquivo Local sai como `musica-slowed-reverb+bass-boost+rain.wav`. O lote do Estúdio ganha o seletor "Segundo ambiente (opcional)".

### 4. Personalizado de velocidade recebe ambiente

- **Só personalizados da família Slowed ou Nightcore** (`isSpeedCustomPreset`). Sem família salva, a família é deduzida pela velocidade. Personalizado da família Ambiente não mistura (fica para depois).
- **Mesmas regras do item 2 sobre a base do usuário** (`mixAmbienceIntoCustomSettings`). O resultado continua `presetId: 'custom'`, com a velocidade dele, e o *clamp* passa a aceitar as marcas de mistura também em `custom`.
- **De onde veio a mistura:** a tela guarda o id do personalizado ativo, e **Nenhum** volta exatamente a ele (`toggleCustomAmbience`, `customBaseSettings`).
- **Personalizado mexido à mão esconde a fileira:** se o som não bate com "personalizado + marcas" (`getCustomSelectedAmbiences` devolve `null`), a fileira some. Assim não se mistura em cima de um som que já não é o salvo.
- **Salvar guarda só o som:** um personalizado nunca guarda marca de mistura (`stripAmbienceTags` ao salvar e ao ler). Salvar uma mistura cria um personalizado comum.
- **Selo:** mostra o nome do usuário, por exemplo "Meu Slowed + Bass Boosted + Chuva".

### 5. Bolha

A Bolha continua mandando **um** ambiente no *handoff* para o player do SlowCore. A mistura de até 2 ambientes sobre outros apps tem limites próprios: o Android só deixa eco e equalização sobre o áudio de outro app. Ela é tratada na Fase 8 do plano.

## Consequências
- Um ambiente novo só precisa de um grupo no pacote. Pares, JSON de paridade, chips e motivos chegam sozinhos às telas.
- Fora desta fase:
  - 3 ou mais ambientes;
  - um ambiente personalizado como chip da mistura;
  - personalizado de Ambiente recebendo outro ambiente;
  - controles de Chuva/Fita no Ajuste fino.
- Observação de campo: o moto g05 de teste tem o Dolby (DAP) ligado na saída global, o que deixa o eco mais aparente no celular. O som do SlowCore é o mesmo nas duas plataformas.
- Nada de API paga, nada de áudio de terceiros novo: tudo local.
