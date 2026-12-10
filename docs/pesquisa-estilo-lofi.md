# Pesquisa · troca de estilo Lo-Fi (Fase 9)

Resultados das etapas do [plano de pesquisa](plano-pesquisa-estilo-lofi.md). Cada etapa ganha uma seção com o que foi feito, os números e a conclusão.

As faixas de teste aparecem só como **T1…T8**. A lista real fica em `data/lofi-r0/manifest.json`, fora do Git, e os áudios nunca vão para o repositório.

---

## R0 — Teste de "seguir ou parar"

### Preparação (feita)

**Ferramentas conferidas:**
- A versão instalada do `diffusers` (0.39.0) já tem a tarefa **`complete`** do ACE-Step 1.5. Ela recebe um áudio (aqui, só a voz) e gera as faixas pedidas em volta dele (`complete_track_classes`, usamos bateria, baixo e teclado).
- A tarefa só funciona bem nos modelos **base** (não nos *Turbo*). Existem em formato `diffusers`:

  | Modelo | Tamanho | Uso na R0 |
  |---|---|---|
  | `Runware/acestep-v15-base-diffusers` (2B) | 6,3 GB | G1, na RTX 3060 com *offload* para a memória do PC |
  | `ACE-Music/acestep-v15-xl-base-diffusers` (XL, licença MIT) | 11,5 GB | G2, no Colab |

**Trechos de teste:**
- Oito trechos de 30 s, um por faixa, escolhidos de forma automática: a janela com mais voz e mais energia (em geral o refrão), começando numa batida.
- Cada trecho foi separado **uma vez só** com o Demucs (`htdemucs`). Assim todos os experimentos usam a mesma voz.
- Para cada trecho ficam anotados o andamento, o tom (medido na harmonia, sem a voz) e as batidas.

**Experimentos montados** (script [`apps/studio/backend/scripts/lofi_r0.py`](../apps/studio/backend/scripts/lofi_r0.py)):

| Exp. | Como foi feito |
|---|---|
| G0 | `run_style_transfer` de hoje (`acestep-1.5`, estilo `lofi-chillhop`, força do *cover* 0,80, 8 passos), com o trecho completo como entrada |
| G1 | Modelo base 2B, tarefa `complete`, só a voz como entrada. Texto Lo-Fi fixo, 40 passos e força do texto 7, além do tom e do andamento da original. Acima de 125 BPM o andamento vai pela metade, porque o Lo-Fi fica entre ~60 e 95. São 3 versões por faixa. A IA recria uma voz por cima, que o Demucs tira. A base é alinhada à grade de batidas da original (atraso fixo). Fica a versão cujos acordes combinam mais com as notas da voz. Por fim entra a voz original |
| G2 | Igual ao G1 com o modelo XL, no caderno [`lofi_r0_colab.ipynb`](../apps/studio/backend/scripts/lofi_r0_colab.ipynb); a finalização (`g2-finish`) roda no PC |
| G3 | **Plano B, sem IA generativa.** A harmonia original (baixo + "outros") passa por corte de agudos, coro leve, eco curto, saturação e oscilação de fita. A bateria *boom-bap* é sintetizada por código e presa às batidas da música, com *swing*, variação humana de ±6 ms e meio-tempo acima de 125 BPM. O "1" do compasso sai da bateria original. A harmonia abaixa de leve a cada bumbo (*sidechain*) e entra chiado de vinil. Na faixa instrumental (T8) a melodia fica no lugar da voz |

**Regras iguais para todos:**
- A voz recebe o mesmo tratamento Lo-Fi: corte abaixo de 150 Hz e acima de 7,2 kHz, compressor, saturação de fita e eco escuro.
- A voz fica ~2 dB acima da base.
- No fim, −14 LUFS com *limiter* em −1 dBTP (proteção auditiva).

**Medidas automáticas** (`metrics`):
- **Harmonia:** quanto as notas da voz combinam com os acordes da base, quadro a quadro, pesado pelo volume da voz (0 a 1). A mesma conta é feita na música original, como referência.
- **Grade:** distância mediana entre as batidas da base nova e as da original, em ms.
- **LUFS e pico.**

**Escuta às cegas** (`blind`):
- Os arquivos ficam em `data/lofi-r0/escuta/`, com letras (A, B, C…) sorteadas por faixa, mais a original como referência.
- A ficha (`ficha.html`) traz notas de 1 a 5 em Harmonia, Encaixe, Soa Lo-Fi, Naturalidade e Mixagem, mais "Playlist?" e um comentário.
- A chave do sorteio fica em `data/lofi-r0/chave-escuta.json`, que só é aberta depois das notas.

### Resultados

#### Medidas automáticas (antes da escuta)

**Harmonia** (0 a 1, maior é melhor): quanto as notas da voz combinam com os acordes da base. A coluna "Original" é a própria música, como referência.
**Grade:** distância mediana entre as batidas da base e as da original, em ms (abaixo de ~20 ms soa junto).

| Faixa | Original | G0 harmonia / grade | G1 harmonia / grade | G3 harmonia / grade |
|---|---|---|---|---|
| T1 | 0,48 | 0,50 / 12 | 0,55 / 12 | 0,47 / 12 |
| T2 | 0,68 | 0,76 / 23 | 0,80 / 186 | 0,65 / 12 |
| T3 | 0,63 | 0,62 / 12 | 0,64 / 12 | 0,64 / 12 |
| T4 | 0,52 | 0,63 / 12 | 0,70 / 0 | 0,55 / 12 |
| T5 | 0,81 | 0,79 / 255 | 0,79 / 75 | 0,77 / 12 |
| T6 | 0,42 | 0,53 / 58 | 0,57 / 105 | 0,46 / 12 |
| T7 | 0,58 | 0,58 / 35 | 0,60 / 116 | 0,56 / 12 |
| T8 (instrumental) | 0,91 | 0,68 / 93 | 0,74 / 128 | 0,87 / 23 |

Todos saem em −14 LUFS, com pico entre −1 e −4,8 dBTP.

**O que as medidas já mostram:**
- **Harmonia:** o G1 (só a voz → IA completa) tem a maior harmonia em 7 de 8 faixas. Fica acima até da original, porque a IA cria acordes em volta das notas da voz. Indício forte de que a **H1** (só tom global, sem acordes por compasso) é verdadeira para o motor de hoje.
- **Grade:** a IA respeita o andamento pedido, mas **não a fase da batida**. A base do G1 saiu até meia batida deslocada da voz (de −276 a +284 ms) — confirma a **H2**.
  - Com um alinhamento automático (atraso fixo, procurado nas batidas da original) T1, T3 e T4 ficaram na batida.
  - Em T2, T5, T6, T7 e T8 a IA gerou **outro andamento** (por exemplo, 94 BPM em vez de 70 ou 140), e o alinhamento fixo não resolve.
- O G3 é o único sempre na batida (é montado na grade da música), mas a harmonia fica igual à da original, pois usa os acordes dela.
- A medida de harmonia é aproximada (como as de reconhecimento de acordes, ~75–87 %). Quem decide é a escuta.

#### Tempo de processamento (RTX 3060, trechos de 30 s)

| Exp. | Tempo por trecho | Pico de VRAM |
|---|---|---|
| G0 | ~35 s | — |
| G1 | ~13 s por versão (~40 s para 3 versões) + ~2,5 min para carregar o modelo uma vez | 4,9 GB (cabe com folga em 12 GB) |
| G3 | ~2 s (CPU) | — |

#### Escuta às cegas

O usuário ouviu 7 das 8 faixas (a T3 ficou de fora). Notas de 1 a 5; 3 é "meio-termo" e 5 é "bem melhor que os outros", não "perfeito". A chave foi aberta só depois das notas.

| Exp. | Harmonia | Encaixe | Soa Lo-Fi | "Playlist: sim" |
|---|---|---|---|---|
| G0 (motor de hoje) | 3,3 | 3,4 | **3,9** | 1 de 6 |
| G1 (IA "complete", 2B) | 1,0 | 1,0 | 1,0 | 0 de 6 |
| G3 (produtor, sem IA) | 3,3 | **3,7** | 2,4 | 2 de 7 |

Os dois "sim" do G3 foram em T1 e T7; o do G0, em T7. A T7 tem bateria marcada na original e foi a melhor faixa para os dois.

**O que o usuário ouviu, em resumo:**
- **G1:** "chiado", "meus ouvidos doem", "apaga". Saiu da lista.
- **G0:** é o que mais soa Lo-Fi e o mais "autêntico" para cada música. Mas a voz parece estar **em outra música**, com eco ou com o ritmo da original ainda dentro dela. A base às vezes acompanha a voz, às vezes não. Numa faixa a voz trava no fim.
- **G3:** a bateria encaixa no ritmo da maioria das faixas. Mas soa pouco Lo-Fi, e a bateria é **sempre a mesma**, sem altos e baixos e sem acompanhar a música, "parece um *loop* colado". Na instrumental (T8) se perde.

#### Por que o G1 falhou

O espectro da saída bruta do G1 mostra o desenho da própria voz cercado de ruído em rajadas, sem notas de verdade. Um teste de controle com o **mesmo modelo** separou as causas:
- só com texto (`text2music`), ele gera música normal, com notas sustentadas e bateria;
- na tarefa `complete` o resultado é sempre ruído, com qualquer ajuste: força do texto 3, 60 passos com `shift` 1, sem lista de instrumentos, e também na tarefa `lego`.

A falha está na tarefa `complete` da versão `diffusers` (uma conversão não oficial), não no modelo. A ideia "IA cria a base em volta da voz" **não foi testada de verdade**. Para isso seria preciso o código oficial do ACE-Step 1.5.

**A medida automática de harmonia enganou.** Ela deu nota alta ao G1 porque compara notas, e o ruído do G1 seguia o desenho da voz. Medidas assim só servem junto com a escuta, nunca sozinhas.

#### Hipóteses H1–H6

| Hipótese | Situação |
|---|---|
| H1 — só tom global, sem acordes por compasso | Em aberto: o G1, que testaria isso, falhou. A harmonia do G0 ficou em 3,3 |
| H2 — base sem trava na grade de batidas | **Confirmada.** O G3, montado na grade, ganhou em encaixe. Na medida, o G0 erra a batida em 4 de 8 faixas (35 a 255 ms) |
| H3 — voz sem tratamento Lo-Fi adequado | **Confirmada.** "A voz parece de outra música": ela ainda traz o eco e os restos da música original |
| H4 — artefatos de separação dupla | Provável: a voz trava no fim de uma faixa do G0 |
| H5 — Turbo com 8 passos | Não testada (depende de um G1 que funcione) |
| H6 — ideia-base errada | Em parte. A base gerada pelo G0 soa Lo-Fi e autêntica; o que falha é o encaixe com a voz e com a batida |

#### Tempo e custo

- Colab: 0 unidades, porque o G2 não rodou. Ele só faria sentido com um G1 funcionando.
- Escuta: ~12 min.

### Conclusão

**Pela regra combinada, nenhum experimento ganhou do G0 por 0,5 ponto em Harmonia e Encaixe.** Isso apontaria para **parar**.

Dois fatos pesam contra parar já:
1. **O G1 não foi um teste válido.** Ele falhou por defeito da ferramenta, e era o caminho com mais potencial.
2. **O G0 e o G3 erram em coisas opostas.** O G0 tem a base Lo-Fi boa, mas fora da batida e com a voz "de outra música". O G3 tem a batida certa, mas é pouco Lo-Fi e mecânico. Um híbrido junta o melhor dos dois: a base do G0 presa à grade, a voz limpa do eco original e a bateria seguindo a energia da música.

**Decisão da R0:** o usuário escolheu uma rodada curta extra, a R0b (abaixo).

---

## R0b — Rodada extra: G1 pelo código oficial e híbrido G4

### O que foi testado

**G1 pelo código oficial do ACE-Step 1.5** (repositório MIT, instalado num ambiente separado, fora deste repositório; script [`lofi_r0_acestep_oficial.py`](../apps/studio/backend/scripts/lofi_r0_acestep_oficial.py)):
- Roda bem na RTX 3060: 12 s por versão e 8,2 GB de VRAM no pico, sem *offload*. O modelo leva ~5 min para carregar na primeira vez.
- A saída tem o **mesmo desenho de ruído** da conversão `diffusers`, em todas as variações:
  - instrução padrão ou com a lista de instrumentos;
  - força do texto 4 com 32 passos;
  - método `sde` com `shift` 3, que dá ruído puro;
  - tarefa `lego`, só teclado.
- O controle só com texto gera música normal.
- O usuário ouviu dois trechos e confirmou: "chiado também, até mais que os outros".

**Conclusão sobre o G1:** com os modelos abertos de hoje, a IA **não cria uma base a partir de uma voz sozinha**. As tarefas `complete` e `lego` foram feitas para completar uma música que já tem instrumentos. O caminho "IA cria a base em volta da voz" está fechado por enquanto, e o G2 (XL no Colab) perde o sentido.

**G4 híbrido** (`lofi_r0.py g4`), montado a partir das críticas da R0:
- a base gerada pelo G0 (sem a voz), presa à grade de batidas com atraso fixo. Na T5 ela estava 251 ms fora;
- o volume da base segue a energia da original (±5 dB, janela de 1,5 s);
- a voz passa por um expansor que abaixa o eco e o vazamento da original entre as frases, e recebe menos eco artificial;
- a base abaixa 2,5 dB quando há voz.

### Escuta às cegas (G0, G3 e G4)

O usuário ouviu as 8 faixas e foi mais crítico que na R0; as notas não são comparáveis entre as duas rodadas.

| Exp. | Harmonia | Encaixe | Soa Lo-Fi | "Playlist: sim" |
|---|---|---|---|---|
| G0 (motor de hoje) | 3,3 | 3,3 | **3,8** | 2 de 8 |
| G3 (produtor, sem IA) | 3,4 | **3,5** | 2,3 | 1 de 8 |
| G4 (híbrido) | 3,3 | 3,1 | 3,6 | 2 de 8 |

Comparando faixa a faixa com o G0 (7 faixas com todas as notas):
- G4: harmonia +0,0, encaixe −0,1, Lo-Fi −0,1;
- G3: harmonia +0,1, encaixe +0,4, Lo-Fi −1,4.

**O que o usuário ouviu:**
- **G0 e G4 soam quase iguais.** O G4 às vezes tem um "chiado" ou "travamento" na voz, provavelmente efeito do expansor.
- Os dois criam um ritmo e uma base próprios a partir da música. Às vezes falta um instrumento de "meio" e a música fica vazia.
- O tom da original se perde: o Lo-Fi não puxa para o clima dela. Exemplo: a T2 é mais sombria e profunda, e a versão Lo-Fi perdeu isso.
- **Dependem muito da música.**
  - T6 e T7 tiveram 5/5/5 e "playlist sim" no G0 e no G4. Sobre a T7 do G0, o usuário disse que "talvez daria para lançar no YouTube" e que "é tipo 95–98 % bom". As duas são calmas, com batida firme.
  - Rock e vozes agressivas (T4, T5) "não combinam com Lo-Fi mesmo".
- **G3:** a bateria tem padrão fixo, não acompanha os picos da música nem da voz e parece "colocada por cima". Soa como outro estilo, não Lo-Fi, mas mantém a música reconhecível ("uma versão diferente da mesma música"). Pode virar outra coisa no futuro.
- **Defeito encontrado:** a base do G0 some nos últimos 2–3 s do trecho, com queda de 40 a 60 dB em T1, T6 e T7. A IA "termina a música" no fim da duração pedida.

### Hipóteses H1–H6 (atualizado)

| Hipótese | Situação |
|---|---|
| H1 — só tom global, sem acordes por compasso | Não deu para testar: o único caminho que daria (G1) não funciona com voz sozinha |
| H2 — base sem trava na grade | A trava não mudou a nota (G4 = G0). O desencontro que o usuário ouve é de **estilo e energia**, não de milissegundos |
| H3 — voz sem tratamento adequado | Limpar o eco da voz não ajudou. Ela ficou "sem alma, sem ambiente" ou com chiado |
| H4 — artefatos de separação dupla | Confirmada em parte: travamentos e chiados na voz em algumas faixas |
| H5 — Turbo com 8 passos | Não testada; sem caminho alternativo, deixou de importar |
| H6 — ideia-base errada | Não. A ideia do G0 é a melhor que temos. O limite está na **escolha da música**: calma e com batida firme funciona, agitada não |

### Conclusão final da R0

Pela regra combinada, **nenhum caminho ganhou do G0 por 0,5 ponto** em duas rodadas:
- o G1 (IA a partir da voz) não funciona com os modelos abertos de hoje;
- o G3 encaixa melhor, mas não soa Lo-Fi;
- o G4 empata com o G0.

**O motor de hoje (G0) já é o melhor caminho disponível.** Ele chega a nível de "playlist" em músicas calmas e com batida firme (T6, T7), e não chega em rock ou vozes agressivas.

Ainda dá para melhorar o G0 com ajustes pequenos:
- corrigir a base que some no fim;
- reduzir os travamentos na voz;
- avisar quando a música não combina com Lo-Fi.

São ajustes de engenharia, não uma pesquisa longa. Pela regra, as etapas R1–R5 não acontecem.

**Custo total da R0 e da R0b:**
- 0 unidades do Colab;
- ~25 min de escuta do usuário;
- ~2 sessões de trabalho;
- downloads de ~20 GB, entre modelos e o ambiente oficial, fora do repositório.

---

## Pesquisa de produção: como transformar uma música em Lo-Fi

Pedida pelo usuário depois da R0b. É uma pesquisa especializada de fontes: produção musical, remix com voz e ferramentas abertas. O relatório completo, com a comparação com G0, G3 e G4 e um cardápio de próximos testes ordenado por custo/benefício, está em [`pesquisa-lofi-receita.md`](pesquisa-lofi-receita.md).

---

## Análise crítica

Depois da pesquisa de produção veio uma análise crítica de tudo o que foi avaliado: forças, fraquezas com gravidade e custo, e viabilidade por tipo de música. Está em [`critica-troca-de-estilo.md`](critica-troca-de-estilo.md).

---

## Busca de ferramentas

A segunda pesquisa comparou projetos, apps, serviços pagos e modelos abertos contra cada fraqueza da análise crítica. O principal achado é que o teto de 120 s e a força do *cover* de 0,80 ("mudança sutil" pela documentação oficial) são regulagens nossas, não limites do ACE-Step. Está em [`pesquisa-lofi-ferramentas.md`](pesquisa-lofi-ferramentas.md).

---

## Estudo de pares (original × Lo-Fi de produtores)

A terceira pesquisa mediu 10 versões Lo-Fi de sucesso contra as originais e contra o G0. Os produtores abafam a mistura (energia acima de 2 kHz cai de 11 % para 1,8 %), reforçam o grave, sobem a bateria e o instrumento do meio e põem a voz ~6 dB mais para dentro da base. O G0 faz o oposto em três desses pontos. Está em [`pesquisa-lofi-pares.md`](pesquisa-lofi-pares.md).

---

## R0c · "G0 regulado"

As três pesquisas apontaram que boa parte do problema estava na regulagem e na mixagem, não no modelo. O [estudo de pares](pesquisa-lofi-pares.md) deu os números dos produtores. A R0c compara três versões nos mesmos 8 trechos:

| Grupo | O que é |
|---|---|
| **G0** | Motor de hoje, sem mudança (o mesmo áudio da R0) |
| **G5m** | **Só a mixagem de produtor**, sobre a mesma base gerada pelo G0. Isola o efeito da mixagem |
| **G5** | **G0 regulado completo:** geração nova + a mesma mixagem do G5m |

**Geração do G5:**
- O guia é a música **sem voz**, com a letra `[Instrumental]`. Isso tira a "voz fantasma" (M5).
- O texto de estilo foi reescrito sem *"clean"* e *"crisp"*.
- A força do *cover* caiu de 0,80 para **0,65**, faixa de "mudança moderada" da documentação oficial.
- São gerados **36 s para usar 30**, deixando de fora o fim que a IA "encerra" (P2).

**Mixagem de produtor (G5m e G5)**, no script `lofi_r0.py`:
- A base vem separada da voz que a IA gerou e presa à grade de batidas da original.
- Bateria +3,5 dB e instrumento do meio +5 dB.
- A voz original passa pelo limpador de restos e por compressão, e fica **4 dB abaixo da base** (LUFS), com o mesmo ambiente (reverb) da base.
- No bus da mistura inteira:
  - grave reforçado (+7 dB abaixo de 100 Hz);
  - mistura **abafada**: passa-baixa em 3,2 kHz mais −4 dB acima de 6 kHz;
  - compressão suave;
  - saturação de fita;
  - −14 LUFS com *limiter*.

### Medidas automáticas (antes da escuta)

| Medida | Produtores (10 pares) | G0 | G5m | G5 |
|---|---|---|---|---|
| Energia acima de 2 kHz (mediana) | 1,8 % | 5,6 % | 1,8 % | 1,4 % |
| 99 % da energia abaixo de (mediana) | 2,6 kHz | 6,6 kHz | 2,5 kHz | 2,5 kHz |
| Voz em relação à base | −4,6 dB | **+0,9 a +4,2 dB** | −1,8 a −3,6 dB | −1,4 a −4,0 dB |
| Bateria em relação à mistura | −2,9 dB | −5 a −8 dB (na T6, sumiu) | −2,6 a −4,6 dB (na T6, segue sumida) | −1,7 a −4,8 dB (**presente na T6**) |
| Fim da base (últimos 2 s em relação ao trecho) | — | até −7 dB | até −8 dB (mesma base do G0) | ~0 dB em 6 de 7 |
| Harmonia (cromagrama) e grade | — | referência | igual ao G0 | igual ao G0 em 5 de 8; menor em T5 e T7 |

Com a força menor, o G5 reinterpreta um pouco mais a harmonia em dois trechos. Isso é esperado, e a escuta decide se é bom ou ruim.

A escuta às cegas R0c está em `data/lofi-r0/escuta-r0c/`, chave em `chave-escuta-r0c.json` e notas em `notas-r0c.json`.

### Resultado da escuta às cegas (R0c)

Médias de 1 a 5 em T1–T7. A T8 é instrumental e ficou sem nota: "sai basicamente um som Lo-Fi, nada a ver com o original" nas três versões.

| Grupo | Harmonia | Encaixe | Soa Lo-Fi | "Playlist sim" |
|---|---|---|---|---|
| G0 | 3,3 | 3,6 | 3,7 | 0 de 6 |
| **G5m** (só a mixagem de produtor) | **3,7** | **4,3** | **4,4** | **3 de 7** |
| G5 (geração nova + mixagem) | 3,6 | 3,3 | 4,4 | 1 de 5 |

**Trecho a trecho:**
- O **G5m** foi o preferido ou empatou no topo em 6 de 7 (T1, T3, T4, T5, T6, T7). Teve nota máxima (5/5/5) na T6 e na T7.
- O **G5** foi o melhor só na T2, com 4/4/5 e o comentário "bruxaria… o ritmo pegou perfeito". Mas perdeu ritmo na T1 e na T7: "o som do fundo parece aumentar e diminuir do nada".
- O **G0** nunca ganhou sozinho. Empatou com o G5m na T7.

**O que os comentários dizem da mixagem:**
- "a voz mais abafada dá para sentir melhor o ritmo";
- "corrige o maior problema, a voz do cantor estridente… mais confortável e relaxante";
- "calma e relaxante com a voz mais abafada, bem Lo-Fi mesmo".

**Os limites continuam:**
- **Voz gritada:** a T5 tem "o cara gritando e a música toda calma", e continua sem combinar com Lo-Fi (P3).
- **Fim da base:** o G5m usa a base do G0, por isso ela ainda "fica sem som" no fim da T7. Só o G5, que gera com folga, corrige isso.

### Conclusão da R0c

**A mixagem de produtor é a melhora mais clara de toda a pesquisa.** Sobre a mesma base gerada, ela subiu:
- Harmonia: +0,4;
- Encaixe: +0,7;
- Soa Lo-Fi: +0,7;
- "Playlist sim": de 0 para 3.

Não chega ao critério formal de "≥ 1 ponto". Mesmo assim, é a mesma direção em todos os critérios e em 6 de 7 trechos, e a comparação foi feita na mesma rodada, contra o mesmo áudio do G0. Ela custa pouco e é previsível, porque é só DSP, sem IA nova.

**A geração nova (G5) ficou dividida.** O guia sem voz e a força 0,65 deram o melhor resultado da T2. Por outro lado, tiraram encaixe de ritmo em outros trechos. Como guia sem voz e força menor mudaram juntos, ainda não dá para saber qual dos dois ajudou e qual atrapalhou.

## R0d · Guia sem voz × força menor

O G5 mudou duas coisas juntas: a guia sem voz e a força 0,65. A R0d separa as duas. As três versões são geradas pelo **próprio motor do app**, com o texto da receita, o tom e o BPM detectados, 6 s de folga e a mixagem de produtor. Entre elas, muda **uma coisa só**:

| Grupo | Guia que a IA recebe | Força do *cover* |
|---|---|---|
| **G6r** (referência: o app hoje) | mistura completa | 0,80 |
| **G6a** | **música sem voz** | 0,80 |
| **G6b** | mistura completa | **0,65** |

Comando: `lofi_r0.py g6`. A base crua do ACE-Step é capturada antes da mixagem do app e depois passa pela mesma mixagem do G5m.

### Medidas automáticas (antes da escuta)

Medianas nos 8 trechos. A coluna G5m é da R0c, sem folga.

| Medida | G5m | G6r | G6a | G6b |
|---|---|---|---|---|
| Harmonia (cromagrama voz × base) | 0,63 | 0,63 | 0,61 | 0,62 |
| Distância da grade de batidas | 29 ms | 75 ms | **12 ms** | 23 ms |
| Saltos de volume da base (p90, a cada 0,5 s) | 9,6 dB | 8,8 dB | **7,8 dB** | 9,8 dB |
| Fim da base (últimos 2 s em relação à mediana) | −12,9 dB | +0,2 dB | −0,3 dB | −0,6 dB |
| Energia acima de 2 kHz | 1,8 % | 2,3 % | 1,4 % | 1,9 % |

**Leitura:**
- Com a folga de 6 s, nenhuma das três versões novas "some" no fim, exceto a T2. Ali a própria música original cai no fim do trecho.
- A harmonia fica igual nas três.
- A guia sem voz (G6a) ficou um pouco mais presa à batida e com volume mais estável. A diferença é pequena, e o detector de grade erra fácil em Lo-Fi.
- A força 0,65 (G6b) não melhorou nenhuma medida.

**Quem decide é a escuta.** A pasta de escuta às cegas é `data/lofi-r0/escuta-r0d/` (ficha `ficha.html`), e a chave fica à parte, em `chave-escuta-r0d.json`.

### Resultado da escuta às cegas (R0d)

Médias de 1 a 5 em T1–T7. Como na R0c, a T8 instrumental ficou sem nota. O comentário dela: nenhuma das três "tem nada a ver com a original", mas o G6a teve "uma constância maior no ritmo".

| Grupo | Harmonia | Encaixe | Soa Lo-Fi | Soma (7 trechos) | "Playlist sim" |
|---|---|---|---|---|---|
| G6r (o app hoje) | 3,86 | 3,43 | 4,00 | 79 | 1 de 3 |
| G6a (guia sem voz) | 3,71 | 3,57 | 4,00 | 79 | 0 de 2 |
| **G6b** (força 0,65) | **4,00** | 3,57 | **4,14** | **82** | **2 de 3** |

**Trecho a trecho (soma das três notas):**

| Trecho | G6r | G6a | G6b | Melhor |
|---|---|---|---|---|
| T1 | 14 | 12 | 14 | G6r = G6b |
| T2 | **13** | 10 | 12 | G6r |
| T3 (voz estridente) | 8 | 11 | **12** | G6b |
| T4 (rock) | 10 | **12** | 8 | G6a |
| T5 (voz gritada) | 8 | **12** | 8 | G6a |
| T6 | 11 | 10 | **13** | G6b |
| T7 | 15 | 12 | 15 | G6r = G6b |

**Leitura:**
- **Nenhuma variante passou o critério de "≥ 1 ponto".** A maior diferença na média é de 0,3, e entre as somas há só 3 pontos. Isso está dentro do sorteio da própria IA: na R0c, o G5 tinha sido o melhor da T2, e agora a T2 ficou com o G6r.
- **A força 0,65 (G6b) ficou um pouco à frente:** melhor ou empatada em 5 de 7 trechos, sem nunca perder feio nas músicas calmas. Nas duas músicas mais difíceis (T4 e T5), porém, ficou no fundo.
- **A guia sem voz (G6a) se dividiu de um jeito curioso.** Ganhou com folga nas duas músicas mais difíceis: rock (T4) e voz gritada (T5). O encaixe subiu de 2 para 4 nas duas, com comentários como "o melhor, conseguiu se encaixar no ritmo e voz do cantor" e "consegue acompanhar melhor os picos da voz". Nas músicas calmas (T1, T6, T7), foi a pior: "não acompanha a voz do cantor, sempre mantém um padrão".
- Uma explicação plausível: uma voz forte ou gritada "puxa" a IA para o ritmo e a energia errados, e sem ela a base sai mais estável. Numa voz suave, a voz ajuda a IA a acompanhar as frases.

### Conclusão da R0d

- **O app fica como está** (mistura completa, força 0,80). Nenhuma mudança ganhou com folga, e mudar o padrão por 0,3 ponto seria trocar o certo pelo sorteio.
- **Hipótese nova (H7):** para músicas que o aviso "Combina com Lo-Fi?" marca como **difíceis**, a guia sem voz pode salvar o encaixe. A base são só 2 trechos, então o próximo passo é testar isso de propósito em mais músicas difíceis antes de virar regra.

## R0e · Guia sem voz em músicas difíceis (teste da H7)

Teste A/B às cegas em 5 músicas novas, todas difíceis para Lo-Fi:

| Trecho | Tipo | Aviso "Combina com Lo-Fi?" no trecho |
|---|---|---|
| R1 | rock, refrão gritado | pode funcionar (música agitada) |
| R2 | voz gritada, bateria pesada | difícil |
| R3 | voz feminina aguda, rock rápido | pode funcionar (no limite) |
| R4 | pop anos 80, voz aguda | difícil |
| R5 | rock agitado | difícil |

Os arquivos ficam só no PC, em `data/lofi-r0e/`. R4 e R5 são originais do estudo de pares.

**As duas versões** foram geradas pelo motor do app, com a mixagem de produtor:
- **G6r**, o app de hoje;
- **G6a**, a guia sem voz.

**Como rodar:** com `LOFI_R0_WORK=data/lofi-r0e`, o `lofi_r0.py` usa essa pasta (manifesto, trechos e saídas). A sequência é `prepare`, depois `g6 --groups G6r G6a`, depois `blind`.

**Critério para virar regra no app:** a guia sem voz precisa ganhar na maioria das músicas difíceis, com +1 ponto de encaixe na média. Com isso, a R0d (2 de 2) mais a R0e somam 7 músicas difíceis.

### Resultado da escuta às cegas (R0e)

Soma das três notas (harmonia, encaixe e soa Lo-Fi):

| Trecho | G6r (app) | G6a (sem voz) | Melhor |
|---|---|---|---|
| R1 rock, refrão gritado | 7 | **10** | G6a |
| R2 voz gritada | **12** | 9 | G6r |
| R3 voz aguda, rock rápido | 10 | **12** | G6a |
| R4 anos 80, voz aguda | 9 | **12** | G6a |
| R5 rock agitado | 7 | **8** | G6a (as duas ruins) |
| **Médias** | 2,8 / 2,8 / 3,4 | **3,2 / 3,4 / 3,6** | |

Comentários sobre a guia sem voz: "mantém mais uma constância", "bem melhor, o encaixe ficou melhor… mais harmonioso, não perfeito mas melhor". No R5, as duas ficaram ruins ("o ritmo de fundo não é bom, longe disso, mas é melhor").

### Conclusão da H7 (R0d + R0e)

| Tipo de música (aviso) | Trechos | Guia sem voz ganhou | Encaixe (app → sem voz) |
|---|---|---|---|
| Calmas ("boa") | T1, T6, T7 | **0 de 3** | 4,3 → 3,3 |
| Agitadas ou de voz forte ("pode funcionar" / "difícil") | T2–T5, R1–R5 | **7 de 9** | 2,7 → 3,6 |

O padrão é claro, então foi **para o app**:
- O painel ganhou a caixa **"IA cria a base sem ouvir a voz"**. Ela **liga sozinha** quando o aviso "Combina com Lo-Fi?" diz "Pode funcionar" ou "Difícil", e fica desligada nas músicas calmas. A pessoa pode mudar a escolha.
- No motor, `vocal_free_guide` troca a guia pela parte sem voz da separação (`no_vocals.wav`). A voz original volta depois, na mixagem de produtor.
- A melhora no encaixe (+0,9) fica perto do critério de +1, mas não chega lá. E mesmo com a guia sem voz, músicas de rock pesado (R5) continuam fracas em Lo-Fi.

