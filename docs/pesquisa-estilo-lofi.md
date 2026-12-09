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
| G0 | `run_style_transfer` de hoje (`acestep-1.5`, estilo `lofi-chillhop`), com o trecho completo como entrada |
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

**Decisão:** pendente com o usuário. Uma opção é uma rodada curta extra (R0b), com o G1 pelo código oficial e o híbrido G4, e a mesma regra. A outra é parar agora e registrar em ADR.
