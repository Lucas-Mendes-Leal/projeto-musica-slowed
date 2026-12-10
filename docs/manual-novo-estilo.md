# Manual · como adicionar um estilo novo (Jazz, Rock, Funk…)

Este é o caminho para criar um estilo novo na **troca de estilo por IA** (Modo Produtor), sem dar as voltas que demos no Lo-Fi. Ele resume o que funcionou na pesquisa Lo-Fi (Fase 9) e o que não funcionou:
- [`pesquisa-estilo-lofi.md`](pesquisa-estilo-lofi.md): R0 a R0e e todas as escutas;
- [`pesquisa-lofi-receita.md`](pesquisa-lofi-receita.md): como produtores fazem;
- [`pesquisa-lofi-ferramentas.md`](pesquisa-lofi-ferramentas.md): regulagem do ACE-Step;
- [`pesquisa-lofi-pares.md`](pesquisa-lofi-pares.md): números dos produtores;
- [`critica-troca-de-estilo.md`](critica-troca-de-estilo.md): pontos fracos.

Para cada estilo novo, copie o modelo [`modelo-pesquisa-estilo.md`](modelo-pesquisa-estilo.md) e preencha conforme avança.

---

## 1. As 12 lições do Lo-Fi (leia antes de tudo)

| # | Lição | De onde veio |
|---|---|---|
| 1 | **A mixagem rende mais que trocar de IA.** Só mudar a mixagem, sobre a **mesma** base gerada, subiu o encaixe em +0,7 e o "soa Lo-Fi" em +0,7, e levou o "playlist sim" de 0 para 3. Nenhum modelo novo fez isso | R0c |
| 2 | **Meça o que os produtores fazem, não o que "parece certo".** O motor fazia o **oposto** dos produtores em 3 de 4 pontos: deixava os agudos, cortava o grave e subia a voz. Só o estudo de pares mostrou isso | Estudo de pares |
| 3 | **A escuta às cegas é o juiz.** Medidas automáticas enganam: a medida de harmonia deu nota alta a um ruído que seguia a voz (G1). Medida serve para achar problemas, nunca para decidir | R0 |
| 4 | **Uma mudança por grupo.** Quando o G5 mudou duas coisas juntas (guia e força), não deu para saber o que ajudou. Foi preciso outra rodada (R0d) | R0c, R0d |
| 5 | **Leia a documentação oficial do modelo antes de culpá-lo.** Força do *cover*, guia sem voz e duração de até 10 min estavam documentados. O limite era a nossa regulagem | Ferramentas |
| 6 | **A IA sorteia.** Diferenças de até ~0,3 ponto na média são sorteio: a mesma música "ganha" com uma versão numa rodada e com outra na seguinte. Só mude o padrão do app com vantagem clara | R0d |
| 7 | **A escolha da música pesa mais que qualquer ajuste.** Música calma e de batida firme chega a "playlist". Rock pesado e voz gritada não chegam, com nada que testamos. Por isso existe o aviso de aptidão | R0, R0e |
| 8 | **O tipo de música muda o melhor caminho.** A guia sem voz ganhou em 7 de 9 músicas agitadas e perdeu nas 3 calmas. Um único padrão para todas as músicas deixa resultado na mesa | R0d, R0e |
| 9 | **Gere com folga no fim.** A IA "encerra" a música no fim do trecho pedido. Gerar 6 s a mais e cortar resolveu a base que sumia | R0c |
| 10 | **A voz original quase não muda de altura.** Os produtores mantêm a voz a ±1 semitom. A "cara" do estilo vem do arranjo e da mixagem, não de mexer na voz | Estudo de pares |
| 11 | **Caminhos que já falharam** (não repetir sem motivo novo): tarefa `complete` do ACE-Step na conversão diffusers (só ruído); bateria sintetizada por código sem IA (encaixa, mas soa mecânica, "loop colado"); travar a base na grade (não mudou a nota); limpar o eco da voz (ficou "sem alma") | R0, R0b |
| 12 | **O usuário cansa.** Escutas de 8 músicas × 3 versões levam ~15–25 min. Mais que 3 versões por música vira chute. A/B (2 versões) é o mais rápido | Todas |

---

## 2. As peças do sistema (onde cada coisa mora)

| Peça | Arquivo | O que define |
|---|---|---|
| **Receita do estilo** | `apps/studio/backend/app/ai/style_catalog.py` (`StyleRecipe`) | nome, categoria, texto para a IA (`prompt_template`), faixa de BPM, **força do cover** (`default_cover_strength`), mixagem de produtor (`producer_mix`), canais da mesa *stem-aware* |
| **Mixagem de produtor** | `app/ai/producer_mix.py` (`ProducerMixSettings`) | ganho da bateria e do "meio", voz abaixo da base, grave (*low shelf*), abafamento (passa-baixa e *high shelf*), ambiente (sala), *ducking* |
| **Motor** | `app/ai/style_transfer.py` (`run_style_transfer`) | ACE-Step *cover*, folga de 6 s, guia sem voz (`vocal_free_guide`), separação, mixagem e −14 LUFS com *limiter* |
| **Aviso de aptidão** | `app/ai/lofi_fit.py` + `POST /api/producer/lofi-fit` | "Combina com Lo-Fi?". Hoje só existe para o Lo-Fi; cada estilo precisa calibrar os seus sinais (etapa E6) |
| **Painel** | `apps/studio/frontend/src/components/ProducerModePanel.tsx` | cartões de estilo, controles, aviso, caixa "sem ouvir a voz" |
| **Laboratório** | `apps/studio/backend/scripts/lofi_r0.py` | prepara trechos, gera grupos, mede e monta a escuta às cegas. Tem "lofi" no nome por história, mas serve para qualquer estilo |
| **Estudo de pares** | `apps/studio/backend/scripts/lofi_pares.py` | mede original × versão de produtor: EQ, volume, bateria, voz, dinâmica, andamento, tom |

**O que já vale para todo estilo sem esforço:** folga de 6 s, música inteira (até 10 min), guia sem voz (caixa no painel), *limiter* e −14 LUFS.

**O que é por estilo:** texto, força, mixagem de produtor e aviso de aptidão.

---

## 3. O caminho, etapa por etapa

Cada etapa termina com um **entregável** e uma **decisão**. Não pule para a E5 (mexer na receita) sem a E2 (números) e a E4 (linha de base): no Lo-Fi, foi pulando etapas que perdemos tempo.

| Etapa | O que fazer | Entregável | Tempo típico |
|---|---|---|---|
| **E0** Definir o estilo | Que estilo exatamente? Ex.: "funk" é funk carioca ou funk americano dos anos 70? Andamento, instrumentos e clima | 1 parágrafo no modelo | 10 min |
| **E1** Pesquisa de produção | Como produtores fazem um *remix/cover* nesse estilo **mantendo a voz** | `pesquisa-<estilo>-receita.md` | 1 sessão |
| **E2** Estudo de pares | 6–10 pares "original × versão de produtor no estilo" → números | `pesquisa-<estilo>-pares.md` | 1 sessão + downloads do usuário |
| **E3** Conjunto de teste | 6–8 trechos de 30 s, variados | `data/estilo-<x>/manifest.json` | 20 min |
| **E4** Linha de base | O app como está (receita atual) + escuta às cegas | notas da R0 do estilo | 1 escuta |
| **E5** Receita | Variações, uma mudança por grupo: mixagem dos pares, força, texto, guia sem voz | receita vencedora | 1–3 escutas |
| **E6** Aviso de aptidão | Quais músicas combinam? Sinais medidos × notas | `<estilo>_fit` calibrado | 1 sessão |
| **E7** Levar ao app | Receita, testes, painel, docs | commit verde | 1 sessão |

### E0 · Definir o estilo

Responda no modelo:
- **Nome e subgênero exato.** "Rock" é amplo demais; "rock alternativo dos anos 90" serve.
- **O que o ouvido reconhece em 5 segundos:** instrumentos, bateria típica, BPM e clima.
- **Distância do original.** Para a maioria das músicas pop, o estilo é uma mudança **sutil, moderada ou dramática**? Isso escolhe a força inicial (tabela da seção 4).
- **Que tipo de música deve combinar e qual não deve.** É o palpite inicial do aviso de aptidão.

### E1 · Pesquisa de produção

Use a mesma forma da pesquisa Lo-Fi ([`pesquisa-lofi-receita.md`](pesquisa-lofi-receita.md)), com estas perguntas:
1. Andamento: mantém, acelera ou meio-tempo? A voz original aguenta?
2. Bateria: padrão típico, balanço (*swing*), timbre e quanto ela aparece na mistura.
3. Harmonia: reharmonizam (ex.: acordes com 7ª e 9ª no jazz)? Que instrumento faz o "meio"?
4. Baixo: timbre e papel.
5. Voz: nível em relação à base, equalização, efeitos e ambiente.
6. Frequências e volume típicos: o estilo é brilhante ou escuro? Qual o LUFS usual?
7. Que músicas combinam e quais não, e por quê.
8. Ferramentas abertas que ajudam: LoRA do ACE-Step para o estilo, modelos e técnicas.

### E2 · Estudo de pares (a etapa que mais rendeu)

1. Escolha 6–10 músicas que tenham **versão do estilo feita por produtores**, com a voz original mantida, e variadas entre si.
2. O usuário baixa os arquivos (`yt-dlp`, rodado por ele) em `data/pares-<estilo>/P1/original.*` e `P1/<estilo>.*`. Os nomes ficam só em `data/pares-<estilo>/manifest.json`, fora do Git.
3. Meça:
   ```powershell
   cd apps\studio\backend
   $env:PARES_WORK = "data/pares-jazz"; $env:PARES_VERSAO = "jazz"; $env:PYTHONUTF8 = "1"
   .venv\Scripts\python.exe scripts\lofi_pares.py metrics --stems
   .venv\Scripts\python.exe scripts\lofi_pares.py report
   ```
4. Leve os números para a mixagem com a tabela abaixo. Considere só o que se repete em **pelo menos 7 de 10 pares**.
5. Meça também o **app atual** nas mesmas medidas, comparando a saída com a original. Foi essa comparação que mostrou que o Lo-Fi fazia o oposto dos produtores.

**Da medida do par para o ajuste no app:**

| Medida do estudo de pares | Campo em `ProducerMixSettings` / receita | Lo-Fi (referência) |
|---|---|---|
| Energia acima de 2 kHz e "99 % da energia abaixo de" | `lowpass_hz`, `high_shelf_hz`, `high_shelf_db` | 11 % → 1,8 %; 8 → 2,6 kHz ⇒ passa-baixa 3,2 kHz, −4 dB acima de 6 kHz |
| Curva de EQ em 31–63 Hz | `low_shelf_hz`, `low_shelf_db` | +9 a +12 dB ⇒ +7 dB abaixo de 100 Hz |
| Bateria em relação à mistura | `drums_db` | +4 dB nos produtores ⇒ +3,5 dB |
| Stem "other" (instrumento do meio) | `other_db` | +2,5 dB nos produtores; usamos +5 dB porque a IA gera pouco "meio" |
| Voz em relação à base | `vocal_under_bed_db` | −4,6 dB ⇒ voz 4 dB abaixo da base |
| Variação de volume (LRA) | compressor do bus (fixo hoje em `producer_bus`) | 7,6 → 5,1 dB |
| Altura da voz | não mexer na voz | ±1 semitom |
| LUFS final | `target_lufs` (padrão −14) | mediana −11; o −14 continua dentro da faixa |

> Se um estilo pedir algo que `ProducerMixSettings` ainda não tem (ex.: realçar agudos em vez de abafar, eco longo na voz no dub), **acrescente um campo** com padrão neutro. Assim o Lo-Fi continua igual, e o teste `tests/test_producer_mix.py` garante que nada mudou.

### E3 · Conjunto de teste

- **6–8 trechos de 30 s**, com variedade de propósito:
  - 2–3 músicas calmas;
  - 2 agitadas;
  - 1 de voz forte ou gritada;
  - 1 instrumental.

  A variedade é o que mostra "para quem" o estilo funciona (lições 7 e 8).
- Quando fizer sentido, reaproveite as músicas da R0 do Lo-Fi (T1–T8) e da R0e (R1–R5), que já estão no seu PC.
- Prepare numa pasta própria:
  ```powershell
  $env:LOFI_R0_WORK = "data/estilo-jazz"; $env:LOFI_R0_STYLE = "jazz-lounge"; $env:PYTHONUTF8 = "1"
  .venv\Scripts\python.exe scripts\lofi_r0.py prepare
  ```
  O `manifest.json` da pasta segue o formato `{"J1": {"source": "data/...", "case": "balada calma"}}`. Faixa sem voz leva `"instrumental": true`.

### E4 · Linha de base

```powershell
.venv\Scripts\python.exe scripts\lofi_r0.py app --group B0
.venv\Scripts\python.exe scripts\lofi_r0.py blind --groups B0 --out escuta-b0 --tag b0
```

- O comando `app` gera cada trecho **do jeito que o app gera hoje**: receita do catálogo, guia de 36 s com folga, voz original de volta pela mixagem da receita.
- Com um grupo só, a escuta serve de diagnóstico ("o que está errado?"). Os comentários do usuário valem tanto quanto as notas.
- **Decisão:** liste os 3 problemas mais citados. Eles viram as hipóteses da E5.

### E5 · Receita (variações, uma mudança por grupo)

Nesta ordem, da mais barata para a mais cara. É a ordem que funcionou no Lo-Fi:
1. **Mixagem dos pares:** `app --group M1 --mix-file mix-jazz.json`. O JSON tem os campos de `ProducerMixSettings`.
2. **Força do cover:** `app --group F1 --strength 0.65`. Faixas iniciais na seção 4.
3. **Texto:** `app --group P1 --prompt "..."`. No Turbo, o texto pesa pouco (lição do Lo-Fi), então espere efeito pequeno.
4. **Guia sem voz:** `app --group V1 --vocal-free`. Em geral é a melhor opção para músicas agitadas, e a pior para calmas.

Monte a escuta com no máximo 3 grupos (o de referência + 2 variações):
```powershell
.venv\Scripts\python.exe scripts\lofi_r0.py metrics --groups B0 M1 F1
.venv\Scripts\python.exe scripts\lofi_r0.py blind --groups B0 M1 F1 --out escuta-e5a --tag e5a --seed 1
```
A ficha salva `notas-<tag>.json`. O cruzamento com a chave (`chave-<out>.json`) é feito só **depois** das notas.

**Critério para trocar o padrão do app:**
- ganhar na **maioria dos trechos** e por **≥ 0,5 ponto** na média de encaixe ou harmonia;
- ou ter vantagem clara num **tipo de música** (ex.: agitadas). Nesse caso, a mudança entra como regra para esse tipo, ligada pelo aviso de aptidão, como a guia sem voz;
- diferença de ~0,3 ou menos é sorteio: **não muda nada**.

### E6 · Aviso de aptidão

1. Junte as notas de todas as escutas do estilo por trecho.
2. Meça sinais simples em cada trecho, como no `lofi_fit.py`:
   - brilho da voz entre 2 e 5 kHz;
   - ataques por segundo;
   - nível da voz;
   - BPM;
   - quanto da energia é bateria.
3. Procure o sinal que **separa** os trechos com "playlist sim" dos com "não". No Lo-Fi, voz estridente e música agitada bastaram para acertar 7 de 7.
4. Crie `app/ai/<estilo>_fit.py` seguindo o `lofi_fit.py`: limites com comentário de onde vieram, três níveis (boa, pode funcionar, difícil), motivos em português simples e **nunca bloquear**.
5. Se o estilo tiver regra por tipo de música (passo E5), ligue a regra pelo aviso, como a caixa "IA cria a base sem ouvir a voz".

> Quando houver 2 ou mais estilos com aviso, vale generalizar: uma rota `POST /api/producer/style-fit` com `styleId` e um avaliador por receita. Enquanto só existir o Lo-Fi, não generalize antes da hora.

### E7 · Levar ao app

- [ ] Ajustar a receita em `style_catalog.py`: `prompt_template`, `default_cover_strength`, `producer_mix` (constante nomeada em `producer_mix.py`, como `LOFI_PRODUCER_MIX`) e `suggested_bpm_hint`.
- [ ] Testes em `tests/test_producer_mix.py`, no modelo dos do Lo-Fi:
  - a receita usa a mixagem nova;
  - a curva do bus vai na direção dos pares;
  - a voz fica no nível certo em relação à base.
- [ ] Aviso de aptidão (se houver) com rota, painel e testes.
- [ ] Gerar 2 músicas **inteiras** pelo motor e conferir: volume, fim da base e tempo na RTX 3060.
- [ ] Atualizar [`troca-de-estilo-gpu.md`](troca-de-estilo-gpu.md) (tabela de estilos), `plano.md` e a pesquisa do estilo.
- [ ] `pytest`, `ruff check`, `npm run check`, checagem de privacidade (nenhum nome de música no Git) e o repositório **PRIVATE**.

---

## 4. Pontos de partida por estilo (hipóteses a confirmar)

**Força inicial do cover**, pelo guia oficial do ACE-Step:
- 0,7–0,9 para mudanças sutis;
- 0,5–0,7 para moderadas;
- 0,3–0,5 para dramáticas.

No Lo-Fi, 0,80 venceu 0,65 por pouco, porque força baixa perde a "cara" da música. Comece na faixa e teste ±0,15.

| Estilo | Distância típica do pop | Força inicial | O que medir primeiro nos pares | Palpite de aptidão |
|---|---|---|---|---|
| Jazz / lounge | moderada | 0,70–0,78 | "meio" (piano, contrabaixo), bateria baixa (vassourinha), voz na frente? | baladas e vozes suaves |
| Bossa nova | moderada | 0,70–0,78 | violão no meio, bateria muito baixa, voz próxima e seca | voz suave, BPM médio |
| Rock / indie | sutil a moderada | 0,75–0,85 | **agudos para cima** (o oposto do Lo-Fi), bateria e guitarra fortes | músicas já com banda |
| Funk carioca | dramática | 0,55–0,70 | grave e bumbo enormes, BPM 130–150, voz na frente | músicas com refrão forte; baladas lentas sofrem |
| Funk / soul anos 70 | moderada | 0,65–0,75 | baixo e guitarra rítmica, bateria seca, metais | groove médio, voz com balanço |
| Phonk | dramática | 0,55–0,70 | sub-grave 808, cowbell, voz baixa e escura | rap e vozes graves |
| Synthwave | moderada | 0,70–0,78 | brilho de sintetizador (agudos sobem), caixa com eco | pop e baladas dos anos 80 |
| Orquestral | dramática | 0,55–0,70 | sem bateria, cordas no meio, dinâmica **maior** | baladas lentas |

**Cuidado:** estes palpites saem da descrição dos estilos e do guia oficial, **não** de medidas. A tabela da E2 substitui cada linha quando o estudo de pares do estilo existir. O Lo-Fi já mostrou que a intuição erra (lição 2).

**Atalho que pode valer a pena:** procure uma LoRA do estilo treinada para o **ACE-Step 1.5 Turbo**, como a LoRA Lo-Fi citada em [`pesquisa-lofi-ferramentas.md`](pesquisa-lofi-ferramentas.md). Confira a licença: sem licença declarada, não entra no app.

---

## 5. Armadilhas que já custaram tempo

- **Detector de BPM dobra ou divide o andamento.** Em Lo-Fi e baladas, ele dá 140 onde o certo é 70. Swing e "acordes preservados" também deram inconclusivos. Anote como inconclusivo; não force.
- **A separação salva `no_vocals.wav`.** Somar todos os stems conta os instrumentos duas vezes.
- **`ruff format` na pasta inteira** reformata ~12 arquivos antigos que nada têm a ver com a mudança. Formate só os arquivos que você mexeu.
- **A tarefa `complete` da conversão diffusers não funciona** (só ruído). Não gaste uma rodada nela sem uma versão nova.
- **O Colab grátis (T4) não é melhor que a RTX 3060 para o ACE-Step:** não tem bf16.
- **Privacidade:**
  - nomes de músicas só em `data/` (fora do Git);
  - nos documentos, use códigos (T1, P1, J1…);
  - quem baixa as músicas é o usuário, com o comando `yt-dlp` que ele mesmo roda;
  - antes de cada commit, rode a busca de nomes no diff.
- **Tempos na RTX 3060**, como referência para planejar:

  | Tarefa | Tempo e memória |
  |---|---|
  | Trecho de 30 s | ~30 s, ~4,7 GB |
  | Música de 3 min 46 s | ~1 min 48 s |
  | Música de 6 min 45 s | ~2 min 45 s, 8,5 GB |
  | Preparar 5 trechos (Demucs) | ~1–2 min |

- **Escuta:** a ficha salva o JSON na pasta Downloads do usuário. Copie para a pasta do estudo (`data/...`) antes de cruzar com a chave.

---

## 6. Resumo em uma página (para colar no início de cada estilo)

1. Defina o estilo exato (E0).
2. Pesquise como produtores fazem (E1).
3. **Meça 6–10 pares** (E2). Os números viram a mixagem.
4. Monte 6–8 trechos variados (E3).
5. Escute o app como está (E4) e liste 3 problemas.
6. Teste uma mudança por grupo, na ordem: mixagem → força → texto → guia sem voz (E5). Só mude o padrão com vantagem clara; diferença de ~0,3 é sorteio.
7. Descubra para quais músicas o estilo funciona e avise o usuário (E6).
8. Leve ao app com testes, documentação e privacidade (E7).
