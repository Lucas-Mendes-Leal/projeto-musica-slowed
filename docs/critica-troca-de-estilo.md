# Análise crítica · troca de estilo Lo-Fi (Fase 9)

Primeira das três pesquisas pedidas depois da R0b. O objetivo é olhar **tudo o que avaliamos até agora** como um crítico: forças, fraquezas e viabilidade real do objetivo "versão Lo-Fi digna de playlist".

**Bases desta análise:**
- **o código do motor de hoje (G0):** `app/ai/style_transfer.py`, a receita `lofi-chillhop` em `app/ai/style_catalog.py` e o painel `ProducerModePanel.tsx`;
- **as medidas e as duas escutas às cegas:** [`pesquisa-estilo-lofi.md`](pesquisa-estilo-lofi.md);
- **a pesquisa de produção:** [`pesquisa-lofi-receita.md`](pesquisa-lofi-receita.md).

Cada fraqueza traz a evidência e uma **gravidade**: alta, média ou baixa. Traz também o **custo de corrigir**: barato (horas), médio (1–2 sessões) ou caro (pesquisa ou modelo novo).

---

## Veredito em uma frase

**O motor de hoje é melhor do que parecia e pior do que poderia ser.**
- Sem nenhum ajuste fino, ele já chegou a nível de playlist em 2 de 8 músicas.
- Ele tem defeitos simples de engenharia e de receita que nunca testamos corrigir: o texto pede som "limpo", a voz não passa pelo tratamento Lo-Fi e a mistura satura a soma.
- O limite real dele é outro: só faz trechos de até 2 minutos e não entende acordes nem o clima da música.

---

## 1. Pontos fortes (o que já funciona e vale proteger)

| Ponto forte | Evidência |
|---|---|
| **Timbre Lo-Fi autêntico** | Nas duas escutas, o G0 teve a melhor nota em "Soa Lo-Fi" (3,9 e 3,8). Nenhum experimento novo superou |
| **Segue a forma da original** | A tarefa *cover* respeita a estrutura e o andamento: a base do G0 bateu com o BPM da original em 7 de 8 trechos (só a instrumental T8 escapou) |
| **Funciona muito bem no tipo certo de música** | T6 e T7 (calmas, com batida firme) tiveram 5/5/5 e "playlist sim" nas duas rodadas, inclusive "daria para lançar no YouTube" |
| **Leve para a máquina** | ~35 s por trecho de 30 s, ~4,7 GB de VRAM. Sobra placa para melhorias |
| **Volume final correto** | −14 LUFS com *limiter* em −1 dBTP, dentro do que a pesquisa recomenda (−14 a −16 LUFS) |
| **100 % local, licença MIT** | Sem custo nem dependência externa, dentro das regras do projeto |
| **Infraestrutura de pesquisa pronta** | Script de experimentos, escuta às cegas com ficha e chave, medidas automáticas e caderno do Colab. A próxima rodada custa pouco |

---

## 2. Pontos fracos

### 2.1 Produto e limites

| # | Fraqueza | Evidência | Gravidade | Custo |
|---|---|---|---|---|
| P1 | **Não transforma a música inteira.** O máximo é 120 s por vez (padrão 30 s), e a maioria das músicas tem 3–4 min | `max_cap = 120.0` no motor; `le=120.0` na API; controle "Duração do trecho" de 15 a 120 s no painel | **Alta** — sem isso não existe "versão Lo-Fi" para publicar | Médio a caro: gerar em janelas e emendar sem costura (*crossfade* ou *repaint* da junção) |
| P2 | **A base some no fim.** A IA "encerra a música" na duração pedida: queda de 40–60 dB nos últimos 2–3 s | Medido em T1, T6 e T7; você ouviu na T7 | Média — vira problema grave nas emendas do P1 | Barato: gerar com folga e cortar, com *fade* intencional |
| P3 | **Aceita qualquer música, sem aviso.** Rock e vozes agressivas não combinam, e o usuário só descobre depois de esperar | Escutas: T4 e T5 fracas nos três motores; a pesquisa confirma | Média | Barato: indicador de "aptidão para Lo-Fi" (andamento, energia, brilho) |
| P4 | **O resultado é sorteio.** Uma única tentativa, sem escolher a melhor nem corrigir um trecho | O motor gera 1 versão. A tarefa *repaint* do ACE-Step existe, mas não está no painel. Você pediu desde o início "mandar a IA corrigir um ponto específico" | Média | Médio: gerar 2–3 versões e escolher pela conferência automática; *repaint* de um trecho no painel |

### 2.2 O motor de IA (como o ACE-Step é usado)

| # | Fraqueza | Evidência | Gravidade | Custo |
|---|---|---|---|---|
| M1 | **O texto de estilo contradiz o Lo-Fi.** Ele pede *"clean warm analog studio mix"*, *"crisp boom bap snare"* e *"deep round sub bass"*. A pesquisa diz que Lo-Fi é "empoeirado", com agudos cortados e baixo discreto, e que sub-grave pesado vira lama | `prompt_template` da receita `lofi-chillhop` | **Alta** — o principal pedido de estilo puxa para o lado errado | **Barato**: reescrever o texto (*dusty, muffled, tape-saturated, soft upright bass…*) |
| M2 | **O texto tem pouca força no modelo Turbo.** Na versão Turbo, a "força do texto" (*guidance*) é desligada (1,0), então pedidos de estilo e clima pesam pouco | `effective_guidance = 1.0 if is_turbo` | Média — explica em parte o "Lo-Fi genérico" e o pouco efeito do texto personalizado | Médio: testar o modelo **SFT ou base** (aceitam *guidance*) só no *cover*, que funciona |
| M3 | **Não sabe o clima da música.** Recebe só BPM e tom globais e um texto fixo; nada diz "sombria", "melancólica" ou "menor" | Escuta da T2: "faltou entender a essência… mais dark e profunda" | **Alta** para manter a identidade | Barato a médio: medir modo e brilho e acrescentar descritores ao texto (precisa testar se o modelo obedece) |
| M4 | **Não sabe os acordes nem os compassos.** Tom global único; mudança de tom no meio é ignorada | Motor e H1. A pesquisa diz que o problema da voz "de outra música" é **choque de nota com o acorde daquele trecho** | Alta | Caro: conferência de acordes por compasso ou acompanhamento guiado por acordes |
| M5 | **A IA canta uma voz que depois é jogada fora.** O *cover* recebe a mistura **com voz** e recria uma voz própria, com outro fraseado. O Demucs tenta tirá-la, mas sobram restos | Pipeline: guia = mistura completa → geração → Demucs → descarte do stem "vocals" | **Alta (hipótese forte)** — restos dessa "voz fantasma" combinam com o "eco" e o "ritmo da outra música". O descarte pode levar junto parte do instrumento de meio ("falta uma faixa") | Médio: guiar o *cover* com a mistura **sem voz** (ou voz bem baixa) e comparar às cegas |
| M6 | **O modelo é recarregado do disco a cada pedido** (parte dos ~35 s por trecho é só carga) | `from_pretrained` dentro da função de geração | Baixa (conforto) | Barato: manter o modelo carregado entre pedidos |
| M7 | **Documentação e valores divergentes.** O doc diz força 55 %, a receita usa 80 % e o painel começa em 78 % | `troca-de-estilo-gpu.md`, `style_catalog.py`, `ProducerModePanel.tsx` | Baixa — mas a R0 testou o G0 com 80 %, não 55 % como registrado | Barato: alinhar e registrar |

### 2.3 Voz e mixagem

| # | Fraqueza | Evidência | Gravidade | Custo |
|---|---|---|---|---|
| V1 | **A voz não recebe tratamento Lo-Fi.** Ela ganha só corte de graves e um eco **limpo**, sem corte de agudos e sem fita. Enquanto isso a base é abafada e "antiga" | `_apply_clean_vocal_reverb`; a receita Lo-Fi da Mesa Stem-Aware tem filtro de 7,2 kHz e saturação, mas o motor de IA não usa | **Alta** — explica "voz de outra música" e "sem ambiente"; é a correção nº 1 da pesquisa | **Barato** |
| V2 | **Dois ambientes misturados.** A voz traz o eco da gravação original **e** recebe outro eco, diferente do da base | Pesquisa: reverb novo só sobre voz seca, e voz e base no mesmo "mundo". Escuta: "voz ecoando", "sem alma" | Alta | Barato (mesmo eco e mesma textura para os dois) a médio (tirar o eco original com um modelo melhor) |
| V3 | **A soma é saturada antes do volume final.** A mistura passa por `tanh(... × 0,92)`, que arredonda os picos e distorce os trechos fortes | `_mix_original_vocals_over_accompaniment` | Média (hipótese) — pode contribuir para "chiado" e "travamento" nos picos | Barato: tirar a saturação da soma e deixar o *limiter* trabalhar |
| V4 | **A base fica no mesmo nível da voz.** A base é escalada para ~1,15× o nível da voz e depois baixa 1,2 dB, ficando praticamente igual. Em Lo-Fi a voz senta **na frente** | Mesma função | Média | Barato |
| V5 | **Separação da voz de qualidade média.** `htdemucs` com `shifts=1`, a opção mais rápida e menos limpa. Os modelos Mel-RoFormer separam ~2 dB melhor | Motor e pesquisa de ferramentas | Média — restos de instrumento na voz = "voz na outra música" | Médio (outro modelo; conferir licença) |
| V6 | **Separação dupla.** Uma separação na original (voz) e outra na geração (base); os artefatos se somam | Pipeline; travamentos e chiados em algumas faixas | Média | Ligado ao M5 |

### 2.4 Nosso processo de avaliação (autocrítica)

| # | Fraqueza | Por que importa |
|---|---|---|
| A1 | **Nunca ajustamos o G0.** A R0 e a R0b compararam caminhos novos com o G0 "de fábrica". Texto, força do *cover*, número de passos, modelo SFT/base e guia sem voz **nunca foram testados** | O caminho que já funciona é o que tem mais espaço barato para melhorar. Corrigir M1, M5, V1–V4 custa horas, não semanas |
| A2 | **Amostra pequena.** 8 trechos de 30 s, 1 ouvinte, sem repetir a mesma versão | Diferenças menores que ~0,5 ponto podem ser só cansaço ou humor do dia. Vimos isso: você ficou mais crítico na R0b |
| A3 | **Trechos de 30 s não são músicas inteiras.** Emenda, repetição e fim não foram avaliados | O produto final é a música inteira (P1) |
| A4 | **A medida automática de harmonia enganou.** Deu nota alta para o ruído do G1 | Medida só serve junto com a escuta. Medidas novas, como encaixe de batida (`mir_eval`) e acordes por compasso, precisam ser validadas contra o ouvido antes de decidir algo |
| A5 | **O registro da R0 citou a força errada** (55 % em vez de 80 %) | Corrigir no registro; mostra que precisamos anotar os parâmetros reais de cada rodada |

---

## 3. Viabilidade (sincera)

**O que já é viável:** versão Lo-Fi de **trechos** de músicas calmas e com batida firme, com qualidade de playlist em parte delas. Isso já aconteceu sem nenhum ajuste.

**O que é provável com ajustes baratos** (M1, M5, V1–V4, P2, P3), estimativa minha sem teste:
- **Músicas calmas e de batida firme:** de "às vezes ótimo" para "quase sempre bom". Chance alta, ~70 %, de uma melhora clara de ouvido, porque atacam exatamente as queixas concretas: voz sem ambiente, chiado, voz de outra música e fim cortado.
- **Músicas médias** (pop, indie): melhora moderada. Continuam dependendo da harmonia (M4).
- **Rock e vozes agressivas:** não ficam boas. Nem os profissionais fazem isso bem, e os canais grandes **tiram a voz**. O certo é avisar (P3), não insistir.

**O que exige trabalho médio ou caro:**
- **Música inteira (P1):** geração em janelas com emenda. É engenharia conhecida, mas de 1–2 sessões, e precisa de nova escuta.
- **Respeitar acordes e clima (M3, M4):** sem garantia. Depende do modelo obedecer a descritores ou de uma camada de acordes por compasso. É o ponto em que a pesquisa de ferramentas (etapa 2) pode mudar o jogo.

**O que não é viável hoje:** a IA criar uma base nova a partir só da voz (G1). Isso foi testado duas vezes e confirmado pela literatura.

**Resumo de chances**, estimativa minha para o objetivo "versão Lo-Fi digna de playlist":

| Tipo de música | Hoje | Com ajustes baratos | Com música inteira + acordes/clima |
|---|---|---|---|
| Calma, batida firme | ~50 % | ~70–80 % | ~80 % |
| Pop/indie médio | ~10–20 % | ~30–40 % | ~50 % |
| Rock/voz agressiva | ~0 % | ~5 % | ~10 % (melhor avisar) |

---

## 4. Riscos

- **Licenças:** o ACE-Step é MIT. Os pesos do Demucs têm licença "não clara". Modelos melhores de separação (RoFormer da comunidade) e de geração (JASCO, não comercial) precisam de conferência antes de entrar no app.
- **Manutenção:** o Demucs não tem mais manutenção ativa, e a conversão `diffusers` do ACE-Step é não oficial (a tarefa `complete` dela estava quebrada).
- **Expectativa:** "Lo-Fi de qualquer música" não é um objetivo realista; "Lo-Fi muito bom das músicas certas" é.
- **Direitos autorais ao publicar:** a versão usa a voz e a composição originais. Em canais grandes de "slowed/lofi", a receita vai para o dono da música. Para uso pessoal não há problema; para publicar, vale o aviso.

---

## 5. O que esta análise sugere levar para as próximas etapas

**Para a etapa 2 (ferramentas), as perguntas que importam:**
1. Há separação de voz e remoção de eco melhores, locais e com licença clara? (V2, V5)
2. Como gerar a música inteira em janelas sem costura com o ACE-Step, por *repaint* ou *extend*? (P1)
3. Existe modelo que aceite **acordes por compasso** e rode na 3060 ou no Colab? (M4)
4. O ACE-Step SFT/base no *cover* obedece melhor ao texto que o Turbo? (M2, M3)
5. Algum projeto aberto já faz "música → Lo-Fi" com voz, e como resolve a voz?

**Para a etapa 3 (estudo de pares original × Lo-Fi), o que observar:**
- Mudou o andamento? Meio-tempo, *slowed* ou igual?
- Os acordes mudaram ou só ganharam 7ª/9ª?
- A voz é a original? Como ela soa: filtrada, com eco, à frente da base?
- Que instrumento faz o "meio"?
- Quanto da original sobrou (riff, linha de baixo)?

> **Correção (etapa 3, [estudo de pares](pesquisa-lofi-pares.md)):** medindo 10 Lo-Fi de produtores, dois pontos acima se mostraram errados. **M1:** o grave gordo (*"deep round sub bass"*) está certo, porque os produtores reforçam o grave; o problema do texto é só *"clean"*/*"crisp"*. **V4:** a voz não vai para a frente; ela fica ~3–6 dB **abaixo** da base, muitas vezes abafada junto. O G0 hoje faz o oposto nos dois.

**Correções baratas que já estão claras** (M1, M5, V1–V4, P2, P3, M7): não dependem das próximas pesquisas e podem virar micro-etapas quando você quiser. Ficam registradas aqui sem decisão.
