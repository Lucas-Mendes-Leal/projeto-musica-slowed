# Plano de pesquisa: troca de estilo por IA, começando pelo Lo-Fi

> Data: 2026-12-09 · Contexto: Estúdio V3/V4 (PC, RTX 3060 12 GB) · Status: **plano ajustado em 2026-12-09 — começa pelo teste de "seguir ou parar" (R0), comparando a RTX 3060 com o Colab**
>
> Objetivo: transformar uma música do usuário em **Lo-Fi** de um jeito que soe **orgânico, natural, harmonioso e profissional**: algo que dê vontade de pôr numa playlist, não só de ouvir 30 segundos. Só depois de o Lo-Fi funcionar a gente repete o caminho para Jazz e os outros estilos.

---

## 1. Onde estamos (o que existe hoje)

O motor atual de "Troca de Estilo por IA" (`apps/studio/backend/app/ai/style_transfer.py`) faz:

1. Separa a música com **Demucs `htdemucs`** (voz, bateria, baixo, outros).
2. Manda **a música inteira, com voz**, para o **ACE-Step 1.5 Turbo** (8 passos) no modo *cover*, com fidelidade de 80 % (padrão da receita `lofi-chillhop`; o doc `troca-de-estilo-gpu.md` dizia 55 %), um texto de estilo, e só o **BPM e a tonalidade gerais** detectados.
3. Separa **de novo** com Demucs o que a IA gerou, para tirar a voz inventada por ela.
4. Cola a **voz original** por cima da base nova, contando amostra por amostra a partir do mesmo ponto, com um eco limpo e um corte em 2,5 kHz na base.
5. Normaliza (−14 LUFS) com *limiter*.

**O que melhorou:** antes só saía ruído; hoje algumas faixas já soam como "música no estilo".

**O que falta (o problema do usuário):** a voz não "conversa" com a base. Funciona como curiosidade de 30 s, mas não como faixa de playlist.

**Hipóteses para a R0 confirmar ou descartar:**

| # | Hipótese | Por que pode causar falta de harmonia |
|---|---|---|
| H1 | A IA recebe só BPM e tonalidade **gerais**, não os **acordes de cada compasso** | A base pode estar no tom certo, mas com o acorde errado embaixo de cada frase da voz |
| H2 | Nada garante que a base nova siga a **grade de tempo** original (onde cai cada batida e cada compasso) | Pequenos deslizes de tempo fazem a voz "atravessar" a batida |
| H3 | A voz é colada **sem tratamento de Lo-Fi** | No Lo-Fi de verdade a voz também é trabalhada: banda mais estreita, saturação de fita, eco escuro, às vezes mais lenta e mais grave. Sem isso, a voz parece "de outra gravação" |
| H4 | Separar **duas vezes** (antes e depois da IA) soma artefatos | Chiado, "água" e restos de voz fantasma na base |
| H5 | O modelo **Turbo com 8 passos** e janelas de 30 s ficam abaixo do que o ACE-Step consegue | Qualidade e coerência menores que o possível na RTX 3060 |
| H6 | A ideia em si ("refazer a música inteira e colar a voz") pode ser a base errada | Talvez o certo seja gerar **a partir da voz** (acompanhamento para a voz) ou **montar** o Lo-Fi por cima da grade e dos acordes da música |

### 1.1 Viabilidade (pesquisa rápida de 2026-12-09)

**Conclusão:** é viável tentar, mas não existe hoje — nem nos serviços pagos — um "um clique, qualquer música, sempre profissional". Para o **Lo-Fi**, chegar a "coloco na playlist" numa boa parte das músicas é realista; Jazz é mais difícil (pede reharmonização e *swing* humano).

**O que pesou a favor:**
- **O motor atual usa o modo errado da IA.** O ACE-Step 1.5 tem a tarefa **"complete"**: recebe **só a voz** e gera o acompanhamento combinando estilo, ritmo e harmonia. Ela só existe no **modelo base** (não no Turbo que usamos) e pede no mínimo 12 GB com *offload* e compressão (20 GB ou mais recomendado). Fontes: [tutorial oficial](https://github.com/ace-step/ACE-Step-1.5/blob/main/docs/en/Tutorial.md), [README](https://github.com/ace-step/ACE-Step-1.5), [diffusers](https://huggingface.co/docs/diffusers/api/pipelines/ace_step), [Zenn](https://zenn.dev/asap/articles/6a717d7a68ec02?locale=en).
- **A receita de produtor é conhecida:** separar a voz, **manter os acordes originais** (enriquecendo com 7ª/9ª), baixar o andamento e trocar a instrumentação ([Soundverse](https://www.soundverse.ai/blog/article/how-to-turn-a-song-into-lofi-1149), [Native Instruments](https://www.native-instruments.com/blogs/blog/how-to-make-lofi-music)). Artefatos leves até combinam com o Lo-Fi ([NI](https://blog.native-instruments.com/lo-fi-hip-hop/)).

**O que pesou contra:**
- **Acordes automáticos** acertam ~75–87 % (só maior/menor) e pouco evoluem há anos ([BTC](https://arxiv.org/pdf/1907.02698), [tese 2025](https://arxiv.org/pdf/2512.22621)): ~1 acorde errado a cada 5–8.
- **A IA é sorteio:** mesmo o *cover* do Suno é "uma direção de estilo e um lance de dados" ([Undetectr](https://undetectr.com/blog/ai-music-remixer), [guia do Suno](https://jackrighteous.com/pages/suno-remix-v45-guide)); a qualidade anunciada do ACE-Step é autodeclarada, e usuários relatam que "não é perfeito" ([discussão](https://github.com/ace-step/ACE-Step-1.5/discussions/235)).
- **Esticar a voz** em andamentos muito diferentes gera artefatos ([Attack Magazine](https://www.attackmagazine.com/technique/tutorials/vocal-chopping-and-pitching/2/), [EDMProd](https://www.edmprod.com/remix-a-song/)).
- **12 GB** ficam no limite para o modo "complete"; o modelo XL só roda espremido.

**Estimativas (chute informado, não medida):**

| Cenário | Chance |
|---|---|
| Ficar claramente melhor que o motor atual | ~85 % |
| Bater a meta da §3.4 só na RTX 3060 | ~50–60 % |
| Bater a meta usando o Colab para os modelos maiores | ~60–70 % |
| Plano B "Lo-Fi de produtor" (sem IA generativa) soar bem, transformando menos | ~80 % |

**Custo:** zero em dinheiro (tudo aberto; o Colab já vem no plano Google AI Pro do usuário). Tempo: o teste de "seguir ou parar" leva ~2–3 sessões; a pesquisa completa, ~6–10; a implementação até o Lo-Fi ficar bom, ~15–25.

### 1.2 Colab como laboratório

O plano Google AI Pro do usuário inclui **200 unidades de computação do Colab por mês** ([DijitalTurk](https://dijitalturk.com/en/blog/google-is-giving-google-ai-pro-subscribers-200-colab-compute-credits-e/), [Fastero](https://fastero.com/blog/colab-compute-units)). Com as taxas medidas em 2026 (L4 ~1,7–1,9/h, A100 40 GB ~5,4/h — [McCormick](https://mccormickml.com/2024/04/23/colab-gpus-features-and-pricing/), [Flavio Copes](https://flaviocopes.com/google-colab)), isso dá ~100 h de L4 ou ~37 h de A100.

- **Para que serve:** rodar o modelo XL e o "complete" sem compressão, gerar mais versões e responder "a RTX 3060 é o limite ou não?".
- **Regras:**
  - só para **pesquisa**; o app continua 100 % local. Um "Modo Colab" opcional no app só entra com ADR e decisão do usuário;
  - o caderno (*notebook*) fica no repositório **sem** nomes de faixas e sem áudio; as músicas sobem só para o Drive/Colab do próprio usuário, para uso pessoal;
  - unidades gastas anotadas em cada experimento;
  - antes do primeiro uso, conferir no Colab se L4/A100 aparecem em "Alterar tipo de ambiente de execução" (há relato de assinante sem acesso: [issue](https://github.com/googlecolab/colabtools/issues/6289)).
- **Claude e Antigravity** escrevem o código, pesquisam e medem; não geram o som nem "ouvem" com confiança. O juiz é o ouvido do usuário. Nenhum deles entra no app (seria API paga); para entender pedidos em texto, um modelo pequeno local.

---

## 2. Regras que a pesquisa precisa respeitar

- **Custo zero e 100 % local** na RTX 3060 (12 GB) para o app. O **Colab do plano do usuário** pode ser usado como laboratório de pesquisa (§1.2). Serviços pagos ou online, como Suno e Udio, servem **só como referência de qualidade** para comparar de ouvido, nunca como parte do motor.
- **Licença de cada ferramenta conferida e anotada:** MIT/Apache/GPL; modelo com licença "não comercial" fica marcado. O projeto é pessoal e gratuito, mas o repositório é público.
- **Sons de instrumentos e baterias** só com licença livre (CC0, ou uma licença que permita redistribuir), com créditos.
- **Privacidade:**
  - as músicas de teste ficam em `data/qa-musicas` (fora do Git);
  - no repositório elas aparecem só como **T1…T8**, nunca pelo nome;
  - scripts que citam faixas comerciais ficam fora do Git, como o `audio_qa_audit.py`.
- **Proteção auditiva:** todo resultado sai com *limiter* (−14 LUFS, pico ≤ −1 dBTP).
- **Sem DRM:** só arquivos que o próprio usuário fornece.

---

## 3. Como vamos medir "soa profissional"

Sem uma régua, "ficou melhor" vira opinião do dia. A régua é definida **antes** dos testes (Etapa R0) e é a mesma em todas as etapas.

### 3.1 Conjunto de teste (local, fora do Git)

8 faixas de `data/qa-musicas`, escolhidas para cobrir casos diferentes:

| Código | Caso que cobre |
|---|---|
| T1–T2 | As duas que **já melhoraram** hoje (servem de ponto de partida) |
| T3 | Voz feminina pop, andamento médio |
| T4 | Rock/indie com guitarras |
| T5 | Rap/trap muito alto e saturado (pico acima de 0 dBTP) |
| T6 | Balada lenta (BPM detectado em dobro) |
| T7 | Gravação ao vivo |
| T8 | Faixa instrumental (sem voz) |

Para cada faixa, um trecho fixo de 30 s (o refrão) e, nas etapas finais, a música inteira.

### 3.2 Ficha de escuta (notas de 1 a 5)

| Critério | Pergunta |
|---|---|
| Harmonia voz × base | Os acordes da base combinam com a voz o tempo todo? |
| Encaixe no ritmo | A voz cai na batida, sem "atravessar"? |
| Soa Lo-Fi | Parece Lo-Fi de verdade (calor, batida relaxada, acordes "jazzy")? |
| Naturalidade | Há artefatos (água, chiado, voz robótica, voz fantasma)? |
| Mixagem | A voz senta na base (nem colada por cima, nem afogada)? |
| **Playlist?** | **Sim ou não:** você poria isso numa playlist? |

A escuta é **às cegas**: os arquivos recebem nomes aleatórios, e o usuário dá as notas sem saber qual método gerou cada um.

### 3.3 Medidas automáticas

Elas acompanham a escuta, mas não a substituem.

- **Acordes:** concordância entre as notas da voz e os acordes da base, compasso a compasso (*chroma*).
- **Grade:** distância entre as batidas da base e as da música original (alvo: < 20 ms).
- **Volume:** LUFS, pico e saturação (*clipping*).
- **"Cara de Lo-Fi"** (opcional): parecença com Lo-Fi de referência, por um modelo de áudio e texto (CLAP).

### 3.4 Meta para dizer "o Lo-Fi funciona"

- Média ≥ 4 em **Harmonia** e **Encaixe**, e ≥ 3,5 nos outros critérios.
- **"Playlist? sim" em pelo menos 6 das 8 faixas.**

---

## 4. Etapas da pesquisa

Uma etapa por vez, como nas fases anteriores. Cada etapa termina com uma seção escrita em `docs/pesquisa-estilo-lofi.md`, com fontes (links), resultados e conclusão, mais commit. Antes de seguir, o usuário aprova ("Seguir para R2").

**Ordem ajustada:** primeiro a R0, um teste curto de **"seguir ou parar"**. As pesquisas longas (R1–R3) só acontecem se ele passar, e já focadas no caminho que ganhou.

### R0 — Diagnóstico enxuto e teste de "seguir ou parar"

**Perguntas:**
- Algum caminho novo soa **claramente** melhor que o motor de hoje?
- A RTX 3060 é o limite, ou o modelo maior no Colab faz diferença de ouvido?
- Quais das hipóteses H1–H6 são verdadeiras?

**Preparação** (~1 sessão):
- Ficha de escuta (§3.2) e script de medidas (§3.3), sem nomes de faixas.
- Escolha de T1–T8 e dos trechos de 30 s (refrão).
- Separação da voz de cada trecho uma vez só, para todos os experimentos usarem a mesma voz.

**Experimentos** (trechos de 30 s, T1–T8; T8 sem voz fica só no G0 e no G3):

| Exp. | O que é | Onde roda |
|---|---|---|
| G0 | Motor de hoje (base de comparação) | RTX 3060 |
| G1 | ACE-Step 1.5 **base 2B**, tarefa **"complete"** recebendo **só a voz**, texto de estilo Lo-Fi, BPM e tom da original; 3 versões por faixa, a melhor pela medida de acordes | RTX 3060 |
| G2 | Igual ao G1, com o modelo **XL** sem compressão | Colab (L4 ou A100) |
| G3 | **Plano B "Lo-Fi de produtor"**, sem IA generativa: voz e harmonia **originais** (baixo + outros) filtradas e com fita, bateria Lo-Fi nova (amostras CC0 ou sintetizada por código) presa à grade de batidas com *swing*, vinil | RTX 3060 (CPU) |

Em todos, a voz recebe o mesmo tratamento Lo-Fi básico (corte de agudos, fita, eco escuro), para a comparação ser justa.

**Escuta** (~1 sessão do usuário): às cegas, com a ficha. São 4 versões × 8 faixas × 30 s ≈ 16 min de áudio.

**Regra de decisão:**

| Resultado | Decisão |
|---|---|
| G1, G2 ou G3 ganha do G0 por **≥ 1 ponto** de média em Harmonia **e** Encaixe, e tem "playlist sim" em **≥ 3 de 8** | **Seguir:** R1–R3 focadas no vencedor |
| Só o G3 passa | Seguir pelo **Plano B** (montagem de produtor), com IA só como ajuda opcional |
| O G2 (Colab) ganha do G1 (3060) por **≥ 1 ponto** | Registrar que a placa é um limite; o usuário decide se quer um modo opcional no Colab (com ADR) |
| Nenhum ganha do G0 por **≥ 0,5 ponto** | **Parar:** a troca de estilo por IA fica de lado; continua a Mesa Stem-Aware "Lo-Fi Fita", que já funciona. Registrar o motivo em ADR |

**Entregável:** notas por experimento e faixa, unidades do Colab gastas, tempo de processamento de cada caminho, hipóteses H1–H6 conferidas e a decisão.

### R1 — O que faz uma música soar Lo-Fi (produção musical)

Esta é a pesquisa "de produtor", sem IA ainda.

**Perguntas centrais (as do usuário):**
- **Ritmo:**
  - O Lo-Fi muda o andamento da música?
  - Usa metade do tempo ou um BPM típico (70–90)?
  - Usa *swing*?
  - O que acontece com a voz quando o andamento muda?
- **Batida:**
  - A bateria original é trocada por uma bateria *boom-bap* nova?
  - Ou é mantida e "sujada"?
- **Harmonia:**
  - Os acordes originais são mantidos ou "enriquecidos" (7ª, 9ª, acordes de jazz)?
  - Até onde dá para mudar sem brigar com a melodia da voz?
- **Instrumentos:**
  - Quais definem o gênero (Rhodes, piano abafado, guitarra limpa, baixo redondo, *pads*, texturas de vinil e chuva)?
- **Voz:**
  - A voz acompanha a mudança?
  - Ela fica igual, mais lenta, mais grave, filtrada, com fita?
  - O "Lo-Fi cover" profissional regrava a voz, usa a original tratada ou só recortes (*chops*)?
- **Mixagem e master:**
  - Compressão lateral (*sidechain*), saturação, *wow/flutter*, corte de agudos, volume típico.

**Fontes:**
- **Fóruns:** Reddit (r/LofiHipHop, r/WeAreTheMusicMakers, r/makinghiphop, r/audioengineering, r/edmproduction), Gearspace, KVR.
- **Blogs de produção:** Splice, Native Instruments, Ableton, MusicRadar, Attack Magazine, Sound on Sound.
- **Tutoriais em vídeo** do tipo "lofi remix de música pop".
- **Artigos sobre a estética Lo-Fi.**
- **Faixas de referência:**
  - análise de 10–20 *covers/remixes* Lo-Fi de músicas pop conhecidas, comparando BPM, tom, acordes e tratamento da voz com a original;
  - os números ficam no documento, o áudio nunca vai para o Git;
  - se for preciso ouvir ou medir áudio, só arquivos que o próprio usuário colocar na pasta local.

**Entregável:** a **"receita Lo-Fi"**, uma lista objetiva do que precisa mudar, do que pode ficar e das faixas de valores (BPM, *swing*, cortes, saturação, nível da voz). Ela vira o alvo técnico das etapas seguintes.

### R2 — Caminhos técnicos (estado da arte)

**Pergunta:** quais formas existem de chegar à receita da R1, e qual tem mais chance de soar profissional?

**Famílias a pesquisar:**

| Caminho | Ideia | Exemplos para investigar |
|---|---|---|
| **A. Refazer o áudio com IA** (o de hoje, melhorado) | Modelo gera a base a partir da música | ACE-Step 1.5: *cover*, *repaint*, modelos maiores que o Turbo, mais passos, LoRAs de Lo-Fi, tarefas por faixa ("lego"/"complete", se existirem) |
| **B. Acompanhamento a partir da voz** | Modelo recebe **só a voz** e cria a base em volta dela | Pesquisas do tipo *singing accompaniment generation* (ex.: SingSong, FastSAG); ver se há modelos abertos que rodem em 12 GB |
| **C. Geração guiada por acordes e batida** | Extrai acordes e grade da música e gera Lo-Fi **preso** a eles | Modelos com controle de acordes e ritmo (ex.: JASCO, MusicGen com acordes, *Music ControlNet*); conferir licença e VRAM |
| **D. Montagem "de produtor" (simbólica)** | Extrai grade, acordes e estrutura; monta o arranjo Lo-Fi em MIDI (voicings de jazz, bateria com *swing*) e toca com instrumentos virtuais ou *samples* | Detecção de batida (beat_this, madmom, allin1), detecção de acordes (Chordino, BTC/ChordFormer), estrutura de música; render com VST3 pelo `pedalboard`, sfizz ou FluidSynth |
| **E. Híbrido** | D cria um guia já certo de harmonia e tempo; a IA (A/C) só "humaniza" e dá timbre de gravação | ACE-Step *cover/repaint* com força baixa sobre o guia |

**Para cada caminho, responder:**
- Garante harmonia com a voz?
- Garante a grade de tempo?
- Soa natural?
- Roda em 12 GB?
- Quanto tempo leva?
- Qual a licença?
- Dá para corrigir um trecho?

**Fontes:**
- **Código e modelos:** GitHub (repositórios, *issues* e discussões do ACE-Step e de ferramentas do ComfyUI), Hugging Face (cartões dos modelos e Spaces).
- **Artigos:** arXiv, anais do ISMIR (artigos de *music style transfer* e *accompaniment generation*).
- **Comunidades:** Discord do ACE-Step, notícias de lançamentos de modelos de música abertos em 2025–2026.

**Entregável:** comparação dos caminhos A–E com nota em cada pergunta, e a escolha de **2 ou 3 caminhos** para provar na R4.

### R3 — Ferramentas: estamos usando as melhores?

**Pergunta:** para cada peça da cadeia, existe algo melhor, gratuito e local?

| Peça | Hoje | Candidatos a comparar |
|---|---|---|
| Separar a voz | Demucs `htdemucs` | BS-RoFormer / Mel-Band RoFormer (via `audio-separator`, os modelos do UVR), `htdemucs_ft`; ferramenta para tirar o eco da voz (*de-reverb*) |
| Grade de tempo e estrutura | `librosa` (BPM geral) | beat_this, madmom, allin1 (batidas, compassos, refrão/verso) |
| Acordes e tonalidade | Tonalidade geral detectada | Chordino, BTC/ChordFormer, Essentia |
| Melodia da voz | — | CREPE, RMVPE, basic-pitch (notas da voz, para conferir harmonia) |
| Gerar áudio | ACE-Step 1.5 Turbo | ACE-Step maior, LoRAs, modelos da R2 |
| Instrumentos virtuais | — | VST3 grátis abertos (Surge XT, Vital), *soundfonts* livres, *samples* CC0 de bateria Lo-Fi |
| Tratar a voz | Eco limpo | `pedalboard` (fita, filtro, compressão), Rubber Band (andamento e tom com qualidade), correção de afinação leve |
| Mixagem e master | Normalização + *limiter* | *Sidechain*, saturação de barramento, master por referência (Matchering) |
| Entender o pedido em texto | Texto direto para a IA | Modelo de linguagem local (ex.: via Ollama) que traduz "deixa a bateria mais leve no refrão" em ajustes |

**Também:** apps de referência (UVR5, ComfyUI com nós de ACE-Step) e projetos no GitHub que já fazem "lofi remix" automático, para aprender com o que existe.

**Entregável:** tabela por peça, com o vencedor de cada uma (qualidade × VRAM × tempo × licença × facilidade no Windows), e o que precisa ser instalado.

### R4 — Provas de conceito (experimentos curtos)

**Pergunta:** na prática, com as nossas músicas, qual caminho chega mais perto da meta da §3.4?

**Experimentos** (trechos de 30 s, T1–T8, escuta às cegas com a ficha):

- **E1 — separação melhor:** o caminho vencedor da R0 com a voz de um separador melhor. Mede o peso de H4.
- **E2 — voz tratada para Lo-Fi:** a mesma base, com a voz na "receita" completa da R1. Mede o peso de H3.
- **E3 a E5 — os 2–3 caminhos escolhidos na R2:** por exemplo, o vencedor da R0 melhorado, D (montagem) e E (híbrido); os modelos grandes podem rodar no Colab.
- **E6 — corrigir só um trecho:** regerar só um pedaço com um pedido em texto ("piano mais calmo no verso 2") e ver se o resto fica igual.

**Entregável:** tabela de notas por experimento e faixa, com áudios locais para o usuário ouvir, e o caminho vencedor.

### R5 — Decisão e desenho do motor novo

**Pergunta:** como vai funcionar o Lo-Fi definitivo, do clique ao arquivo final?

**Precisa definir:**
- a cadeia escolhida, peça por peça;
- os controles para o usuário:
  - intensidade do Lo-Fi;
  - andamento (manter, mais lento, metade);
  - *swing*;
  - riqueza dos acordes;
  - nível e tratamento da voz;
  - texturas (vinil, chuva).
- **o ciclo de correção**, porque "dificilmente acerta de primeira":
  - versões numeradas, com comparação A/B;
  - regerar só um trecho (escolhido na onda sonora);
  - pedido em texto junto ("menos bateria no começo", "voz mais na frente");
  - travar o que ficou bom e mexer só no resto.
- tempo de processamento esperado na RTX 3060 (trecho e música inteira);
- o que entra no Estúdio V3 (tela) e o que fica em linha de comando.

**Entregável:** **ADR 010** com a arquitetura, e o plano de implementação em micro-etapas, como uma nova fase no `docs/plano.md`.

### Depois da pesquisa (fora deste plano)

- **Implementar o Lo-Fi** pelas micro-etapas da R5 e conferir a meta da §3.4 com o usuário.
- **Repetir para Jazz**, reaproveitando a cadeia e trocando só a "receita".
- **Ideias anotadas para o futuro:**
  - **Cover voz feminina ↔ masculina:** conversão de voz local, como RVC ou Seed-VC. Exige atenção à ética: só a própria voz ou vozes com permissão.
  - **Mashups:** usa as mesmas peças de grade, acordes e tonalidade da R3.

  Se a pesquisa achar algo útil para essas ideias, isso fica anotado, mas não vira trabalho agora.

---

## 5. Como cada pesquisa é feita

- **Busca séria e cruzada:**
  - cada conclusão importante precisa de **pelo menos 2 fontes independentes**, ou de um teste nosso;
  - fóruns e vídeos servem para "como os produtores fazem";
  - artigos e repositórios servem para "o que a tecnologia consegue";
  - o nosso teste decide.
- **Fontes anotadas:** link, data e o que foi aproveitado de cada uma. As notícias e os modelos mudam rápido, então vale a data.
- **Desconfiar de promessa:**
  - modelo sem código aberto ou sem peso disponível fica registrado como "não serve agora"; o que só roda no Colab fica marcado como "só no laboratório" (o app é local);
  - "demo bonita" só conta depois de rodar aqui com as nossas faixas.
- **O usuário decide de ouvido:** as medidas automáticas ajudam, mas a nota da escuta às cegas é a que vale.
- **Higiene:** nenhum áudio, nome de faixa comercial ou caminho com nome de usuário vai para o Git. Os resultados ficam em `data/` (fora do Git).

---

## 6. Ordem e marcos

| Etapa | Resultado | Depende de |
|---|---|---|
| R0 | Teste de "seguir ou parar" (G0–G3) + decisão | — |
| R1 | Receita Lo-Fi | R0 aprovar "seguir" |
| R2 | 2–3 caminhos escolhidos | R1 |
| R3 | Ferramentas vencedoras | R2 |
| R4 | Caminho vencedor, com notas | R0 (régua), R2, R3 |
| R5 | ADR 010 + plano de implementação | R4 |
