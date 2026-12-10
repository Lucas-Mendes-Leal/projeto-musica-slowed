# Estudo de pares · o que os produtores mudam de verdade (Fase 9)

Terceira das três pesquisas pedidas depois da R0b. Medimos **10 músicas conhecidas** contra as suas **versões Lo-Fi de sucesso** com o script `apps/studio/backend/scripts/lofi_pares.py`. Depois medimos as **8 saídas do G0** da R0 da mesma forma e comparamos.

**Os pares:**
- **4 versões oficiais com a voz original:** pop médio, pop/hip-hop agitado, K-pop/R&B agitado e balada calma.
- **3 remixes de fã com a voz original:** rock agitado, alt-hip-hop e soul brasileiro com *sample* (trecho recortado da gravação).
- **3 versões refeitas sem a voz ou quase sem ela:** pop anos 80, rock de anime e tema instrumental de jogo.
- Somadas, as versões Lo-Fi passam de 25 milhões de visualizações no YouTube.

Os áudios foram baixados pelo usuário e ficam só no PC dele (`data/lofi-estudo/`, fora do Git). Os nomes também ficam lá, como P1–P10.

Medidas são números, não ouvido. A R0 já mostrou que uma medida pode enganar (A4 da [análise crítica](critica-troca-de-estilo.md)). Por isso este relatório separa **o que é consistente** (aparece em quase todos os pares) do que deu **inconclusivo**.

---

## Resposta curta

Os produtores fazem quatro coisas, quase sempre:
1. **Abafam a música inteira.**
2. **Reforçam o grave.**
3. **Sobem a bateria e o instrumento do meio.**
4. **Colocam a voz para dentro da base, mais baixa.**

O G0 faz o contrário em três desses quatro pontos. Ele deixa os agudos como estavam, corta o sub-grave e sobe a voz. Na bateria ele vai na direção certa, mas sobe bem menos que os produtores.

Isso explica, com números, as queixas das escutas:
- "a voz parece de outra música";
- "falta uma faixa";
- "não soa tão Lo-Fi".

As quatro coisas se corrigem com mixagem, sem IA nova.

---

## 1. O que é consistente nos 10 pares

| O que mudou | Original (mediana) | Lo-Fi dos produtores (mediana) | Em quantos pares |
|---|---|---|---|
| **Energia acima de 2 kHz** (brilho, chiado, "ar") | 11 % | **1,8 %** | 10 de 10 caem |
| **99 % da energia abaixo de** | 8,0 kHz | **2,6 kHz** | 10 de 10 caem |
| **Curva de equalização** (Lo-Fi menos original, com 1 kHz como referência) | — | 31 Hz **+12 dB** · 63 Hz **+9** · 4 kHz −3 · 8 kHz **−6** · 16 kHz **−15** | 63 Hz sobe em 9 de 10; 8 kHz cai em 9 de 10 |
| **Bateria em relação à mistura** | −6,6 dB | **−2,9 dB** (sobe ~4 dB) | 10 de 10 sobem |
| **Instrumento do meio** (teclado, guitarra, *pads*: o stem "other") | — | **sobe ~2,5 dB** | 8 de 10 sobem |
| **Voz em relação à base** (só os 7 com voz original) | 0 dB (empatada) | **−4,6 dB** (desce ~6 dB) | 6 de 7 descem |
| **Variação de volume** (faixa de loudness) | 7,6 dB | **5,1 dB** | 8 de 10 ficam mais uniformes |
| **Duração** | — | **mais curta** em 7 de 10 (três cortam 28–51 %) | — |

**O que isso quer dizer, em português simples:**

- **Abafar é o principal.** O Lo-Fi dos produtores tem quase nada acima de 2–3 kHz. Não é um cortezinho de agudos: é um filtro forte, como se a música tocasse atrás de uma parede ou numa fita velha.
- **O grave fica maior, não menor.** O sub-grave (abaixo de 60 Hz) ganha espaço em 7 de 10 pares; em 4 deles passou de ~1–4 % para 30–78 % da energia. O bumbo e o baixo são gordos e redondos.
- **A bateria fica na cara**, mas escura. Nos Lo-Fi, 85 % da energia da bateria fica abaixo de ~110–210 Hz: é bumbo, e a caixa vem abafada.
- **O "meio" é reforçado.** Teclados, guitarras e *pads* sobem. Isso é o oposto do que o G0 entrega (ver seção 3).
- **A voz vai para dentro da base.** Nos pares com a voz original, ela fica, em média, uns 6 dB mais baixa em relação à base do que na original. Em 3 de 7 ela também é **abafada**: a energia da voz passou a ficar abaixo de ~1,4 kHz, contra 2,2–4,4 kHz na original.
- **Menos sobe e desce de volume.** O Lo-Fi é mais "plano" e contínuo. É a sensação de "fundo para estudar".
- **Músicas mais curtas.** Os produtores **cortam partes**. Sobram em geral 2–3 minutos.
- **A voz não fica "slowed".** Onde a voz original foi mantida, a altura das notas ficou igual ou a no máximo ~1 semitom da original. Ninguém usou o truque clássico do *slowed*, que abaixa 2–3 semitons. A voz segue praticamente no andamento original, e a sensação de calma vem do arranjo, que é inferência.
- **Volume final:** os Lo-Fi ficam entre −7,7 e −18,5 LUFS, com mediana **−11 LUFS**. Os 4 oficiais ficam entre −8,7 e −14. Os −14 LUFS do projeto estão dentro da faixa, só que mais baixos que a maioria. Isso não é problema, porque o YouTube e o Spotify igualam o volume.

---

## 2. O que deu inconclusivo (e por quê)

| Medida | Por que não dá para concluir |
|---|---|
| **BPM e *swing* da bateria** | O detector dobra ou divide o andamento. Com o andamento errado, a medida de *swing* fica sem referência: deu 46–57 %, quase "reto", o que contradiz tutoriais e o ouvido. Para medir isso direito precisamos do Beat This! (ver [ferramentas](pesquisa-lofi-ferramentas.md)) |
| **Os acordes são os mesmos?** | A medida de harmonia por batida não separou a ordem certa de uma ordem embaralhada (0,88 contra 0,88 no P1). Músicas inteiras repetem os mesmos acordes, então ela não distingue. Mesma lição da R0: precisamos de reconhecimento de acordes de verdade |
| **Acordes mais "ricos"** (7ª, 9ª) | O número de notas ativas por batida subiu em 3 pares e caiu em 6. Sem padrão |
| **Ruído de vinil** | O ruído agudo nos trechos quietos subiu em 5 e caiu em 5. O corte de agudos também abafa o chiado |
| **Largura estéreo** | Mais larga em 4, mais estreita em 4. Sem padrão |

---

## 3. Produtores × G0 (mesmas medidas)

As 8 saídas do G0 da R0 (trechos de 30 s) foram medidas contra os trechos originais.

| Medida | Produtores | G0 | Diagnóstico |
|---|---|---|---|
| Energia acima de 2 kHz | **11 % → 1,8 %** | 6,8 % → **5,6 %** | **O G0 quase não abafa.** O timbre "antigo" vem dos instrumentos gerados, mas a mistura continua brilhante |
| 99 % da energia abaixo de | 8,0 → **2,6 kHz** | 6,5 → **6,6 kHz** | Igual à original |
| Graves (31 Hz, em relação a 1 kHz) | **+12 dB** | **−10 dB** | **Direção oposta.** O G0 *tira* o sub-grave (e o filtro de 32 Hz na base ajuda nisso) |
| Bateria em relação à mistura | sobe ~4 dB (10 de 10) | sobe ~1 dB (5 de 7); **na T6 quase sumiu** | Na direção certa, mas fraca |
| Instrumento do meio | sobe ~2,5 dB (8 de 10) | **desce ~1,6 dB** (4 de 7) | Explica "**falta uma faixa**" |
| Voz em relação à base | **desce ~6 dB** | **sobe ~4 dB** (mediana +2,9 dB acima da base) | **Direção oposta.** A voz "flutua" na frente de uma base diferente: "**voz de outra música**" |
| Voz abafada | Em 3 de 7 | Nunca (o código só tira graves da voz) | Confirma V1 |

Ressalva: o G0 foi medido em trechos de 30 s e os pares em músicas inteiras. A separação por Demucs também erra mais em música já abafada. A **direção** das diferenças, porém, é clara e se repete.

---

## 4. Correções à análise crítica e ao plano

Este estudo **desmente dois pontos** que escrevi antes. Fica registrado:

- **M1 (texto de estilo):** a crítica dizia que *"deep round sub bass"* contrariava o Lo-Fi ("baixo discreto"). **Errado.** Os produtores reforçam o grave. O problema do texto está em *"clean"* e *"crisp"*; o grave gordo está certo. E quem corta o grave hoje é o próprio G0.
- **V4 (nível da voz):** a crítica dizia que, no Lo-Fi, "a voz senta na frente". **Errado** para estes pares. A voz vai **para dentro** da base, mais baixa e muitas vezes abafada junto com ela. A sugestão "voz 2–4 dB à frente" do plano de experimentos ([ferramentas](pesquisa-lofi-ferramentas.md), experimento 1) deve virar "voz alguns dB **abaixo** da base, abafada junto".

**Como o experimento 1 ("G0 regulado") fica, com números dos produtores (sugestão, não decisão):**
1. **Abafar a mistura final**, voz e base juntas: corte forte acima de ~2,5–4 kHz, chegando a −6 dB em 8 kHz e −15 dB em 16 kHz em relação a 1 kHz.
2. **Reforçar o grave:** tirar o filtro de 32 Hz da base e dar algo como +6 a +12 dB abaixo de 63 Hz, conferindo para não embolar.
3. **Subir a bateria ~3–4 dB e o instrumento do meio ~2–3 dB.** Se o G0 não gerar o "meio", isso volta à questão M5 da voz fantasma: o meio pode estar indo embora junto com ela.
4. **Voz ~3–6 dB abaixo da base**, abafada junto e no mesmo eco.
5. **Menos sobe e desce de volume:** compressão suave na mistura, mirando faixa de loudness ~4–6 dB.
6. **Os itens que já estavam no plano:** guia sem voz, força do *cover* 0,5–0,8, texto sem "clean/crisp", e o *limiter* no lugar do tanh.

Os passos 1 a 5 são **mixagem pura**: custam horas, não precisam de IA nova e podem ser testados também sobre o G3 (bateria por código). Eles não substituem a escuta às cegas.

---

## 5. Limites deste estudo

- **Amostra pequena:** 10 pares, escolhidos entre os de mais visualizações e os oficiais. O estilo de cada produtor pesa.
- **Medidas automáticas:** nível da voz e da bateria vêm de separação por Demucs, que erra mais em música abafada. Andamento, *swing* e acordes ficaram sem resposta (seção 2).
- **Áudio do YouTube:** comprimido (opus), mas a compressão mantém os agudos até ~20 kHz. O corte que medimos, abaixo de 3 kHz, é dos produtores, não do formato.
- **Ninguém escutou os pares ainda.** Uma escuta rápida sua confirmaria se a voz é mesmo a original em cada um e o que mais chama a atenção.
