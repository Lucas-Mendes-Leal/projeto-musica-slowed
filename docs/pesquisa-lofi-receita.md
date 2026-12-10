# Reconstruir a base em volta da voz

Fazer um Lo-Fi profissional de uma música com voz não é passar um filtro "velho" na mistura. **O produtor guarda a voz e a harmonia original, que são a identidade da música, e troca o resto**: a bateria passa a ser boom-bap (padrão clássico do hip hop, bumbo no tempo 1 e caixa no 2 e no 4) com swing (balanço) leve e pequenas variações a cada 2, 4 ou 8 compassos; os acordes viram versões "jazzificadas", com sétima e nona, tocadas num piano elétrico ou numa guitarra abafada; o baixo fica redondo e discreto; os agudos são cortados; textura de vinil e de fita fica bem baixa; e o master fica moderado, perto de −14 LUFS. Voz, base e textura precisam soar como se estivessem na mesma sala. O G0, motor atual do SlowCore, já acerta o timbre e o loudness, por isso é o que o usuário achou "mais Lo-Fi". Mas ele trabalha às cegas no tempo: não conhece os compassos, os acordes de cada trecho nem o clima da original. Isso explica três queixas: a voz que soa "de outra música", o Lo-Fi genérico em músicas sombrias e o vazio no meio. O G3 tem o problema oposto. Mantém a estrutura e a harmonia, mas não tem o timbre nem a variação do gênero. A pesquisa aponta para um híbrido de verdade: uma grade de compassos com acordes por compasso, usada para guiar ou conferir a base gerada, mais uma camada de meio e uma bateria que varie por seção. Todas as ferramentas para isso existem em versão aberta e rodam numa RTX 3060. O ponto fraco continua sendo gerar acompanhamento a partir de uma voz pronta, um problema que a literatura ainda não resolveu bem.

## Uma música gravada se desmonta em camadas que o ouvido julga separadamente

Para reestilizar uma música, primeiro é preciso saber do que ela é feita. A literatura e a prática de produção dividem uma faixa gravada em ritmo, harmonia, melodia e voz, timbre e faixas de frequência, arranjo e dinâmica, mixagem e masterização, e o clima (a "essência"). Cada camada pode ser medida no áudio e cada uma tem regras próprias sobre o que pode mudar sem descaracterizar a música.

### Ritmo e groove: o balanço depende de desvios pequenos, nunca grandes

**Groove** é definido na psicologia da música como a vontade prazerosa de mexer o corpo com a música. A relação entre groove e **síncope** (notas que caem fora dos tempos fortes) tem forma de U invertido: ritmos com síncope *moderada* produzem mais groove, porque equilibram previsibilidade e surpresa ([Frontiers in Psychology 2022](https://www.frontiersin.org/journals/psychology/articles/10.3389/fpsyg.2022.906190/pdf)). O mesmo vale para o **microtiming**, os pequenos adiantamentos e atrasos em relação à grade. Num estudo com gravações reais de swing e funk, os ouvintes deram notas altas de groove quando o desvio era igual ou menor que o tocado originalmente, e **as notas caíram quando o desvio foi exagerado** ([PMC5050221](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC5050221/)).

**Swing** é a diferença de duração entre duas notas curtas seguidas (a primeira longa, a segunda curta). Num shuffle de pop/rock medido, essa razão foi de **1,79**, cerca de 64% para a primeira nota ([arXiv 2411.06892](https://arxiv.org/pdf/2411.06892)). A razão de swing cai à medida que o andamento sobe ([PMC5643849](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC5643849/)). A inferência é que, ao desacelerar uma música, faz sentido aumentar um pouco o swing.

Para analisar o ritmo de um áudio, os algoritmos detectam o início das notas pelas mudanças de energia e de espectro e estimam o andamento a partir daí. O erro clássico é o **"erro de oitava de tempo"**: o detector devolve a metade ou o dobro do BPM real ([Müller, FMP cap. 6](https://www.audiolabs-erlangen.de/resources/MIR/FMP/C6/C6.html)). Por isso, 70 e 140 BPM devem ser tratados como candidatos equivalentes.

Na prática de arranjo, as músicas se organizam em blocos de 4, 8 ou 16 compassos ([MusicRadar](https://musicradar.com/news/song-arrangement-template-explained)). O **downbeat**, o tempo 1 de cada compasso, é o ponto de encaixe de tudo: loops, viradas e trocas de seção.

### Harmonia: a nota da voz precisa caber no acorde daquele trecho

Uma nota da melodia "funciona" sobre um acorde quando é nota do acorde (fundamental, 3ª, 5ª ou 7ª) ou uma **tensão disponível** (9ª, 11ª ou 13ª sem formar choque). O choque típico, chamado **avoid note** (nota a evitar), é a nota que fica **um semitom acima** de uma nota do acorde ([Wikipedia – Avoid note](https://en.wikipedia.org/wiki/Avoid_note)). O choque é pior quando atinge a 3ª ou a 7ª, as notas que definem a qualidade do acorde ([The Jazz Piano Site](https://www.thejazzpianosite.com/?p=435)). Ele quase não incomoda quando a nota é curta ou cai num tempo fraco ([Sleepfreaks](https://sleepfreaks-dtm.com/en/music-theory-beginner/avoid-note)).

Outro conceito importante é o **ritmo harmônico**, a frequência com que os acordes mudam ([Fiveable](https://fiveable.me/introduction-to-musicianship/unit-10/harmonic-improvisation/study-guide/1d8GNR1MLJHXCvei)). Daí vem uma inferência central para o projeto: a melodia "espera" a troca de acorde em certos pontos. Uma base que troca de acorde em outros momentos, ou que só conhece o tom geral da música, faz a voz soar deslocada mesmo estando "no tom certo".

### Voz: a âncora mais sensível da música

Ao mudar a altura (pitch) de uma voz de forma simples, os **formantes** também se movem. Formantes são as ressonâncias da garganta e da boca que dão a cor da voz. O resultado é o efeito "esquilo" ao subir e "monstro" ao descer; ferramentas modernas conseguem preservar os formantes ([MathWorks – shiftPitch](https://it.mathworks.com/help/audio/ref/shiftpitch.html)).

Esticar o tempo com phase vocoder (o algoritmo clássico de time-stretch) também cobra um preço. Gera "phasiness", um som de eco com perda de presença, e borra os ataques ([Laroche & Dolson 1997](https://www.ee.columbia.edu/~dpwe/papers/LaroD97-phasiness.pdf)). Mesmo com correções, o método "ainda falha para sons percussivos" ([Phase Vocoder Done Right](https://ar5iv.arxiv.org/html/2202.07382)).

A inferência prática é separar a voz antes de mexer no andamento e tratá-la com o algoritmo mais cuidadoso. A bateria nem precisa ser esticada: pode ser substituída por uma nova, já no andamento final.

### Frequência: cada papel do arranjo mora numa faixa

O mapa de frequências mais útil vem da FabFilter ([FabFilter Learn](https://www.fabfilter.com/learn/equalization/frequency-range-characteristics/)):

| Faixa | O que tem ali |
|---|---|
| 20–50 Hz | Grave que mais se sente do que se ouve |
| 50–125 Hz | Fundamentais do bumbo e do baixo, onde os dois brigam |
| 125–350 Hz | Região da "lama" (som embolado) |
| 350–500 Hz | Calor; em excesso, som de caixa |
| 500 Hz–1,5 kHz | Núcleo dos médios |
| 1,5–4 kHz | Presença e inteligibilidade, onde o ouvido é mais sensível; em excesso, aspereza |
| 4–6 kHz | Mordida e agressividade |
| 6–9 kHz | Sibilância (o chiado do "s") |
| 9–16 kHz | Ar e brilho |

Quando dois instrumentos disputam a mesma faixa, um encobre o outro (**mascaramento**).

### Arranjo, mixagem e loudness: variar pouco e com frequência

A regra prática consolidada é **mudar algo pequeno a cada 4–8 compassos**: entra ou sai um som, um rolo de chimbal, um filtro que abre ([MusicRadar](https://www.musicradar.com/how-to/improve-your-song-arrangements)). Viradas aparecem quase a cada 8 compassos ([Obsidian / Arends](https://publish.obsidian.md/arends-digital-garden/Notes/20+Shareable/22+Music+Production+%F0%9F%94%88/22.03+Recording+Tips/How+to+create+transitions+in+your+arrangements)). Faixas profissionais "avisam" uma mudança grande cerca de 4 compassos antes ([Sonic Byte](https://antonarhipov.github.io/sonic-byte/part3/dj-friendly.html)).

No master, **LUFS** mede o volume percebido (com ponderação parecida com a do ouvido) e **true peak** mede o pico real após a conversão para analógico. Spotify, YouTube, Tidal e Amazon normalizam em torno de **−14 LUFS**; o **YouTube só abaixa faixas altas, nunca sobe as baixas** ([iZotope](https://www.izotope.com/en/learn/mastering-for-streaming-platforms.html)). O Spotify recomenda true peak abaixo de **−1 dBTP** ([Spotify for Artists](https://support.spotify.com/mh/artists/article/loudness-normalization/)).

### Clima: o que distingue "calmo" de "sombrio"

A pesquisa de reconhecimento de emoção em música trabalha com dois eixos:

| Eixo | O que é | Do que depende |
|---|---|---|
| **Arousal** | Energia, agitação | Puxado sobretudo pelo andamento e pela intensidade |
| **Valência** | Positividade | Ligada ao modo (maior ou menor) e à consonância ([arXiv 2302.13321](https://arxiv.org/pdf/2302.13321)) |

Tristeza se associa a andamento lento, modo menor e volume baixo ([arXiv 2504.18799](https://arxiv.org/html/2504.18799v1)). Música para dormir é mais suave, mais lenta e mais instrumental ([Duman et al. 2022](https://pmc.ncbi.nlm.nih.gov/articles/PMC9522267/)).

A inferência mais útil deste relatório sai daqui. **Lo-Fi baixa o arousal (andamento, volume, brilho, densidade) mas deveria preservar a valência (modo e contorno harmônico).** Uma música sombria transformada em Lo-Fi deveria continuar menor e escura; só fica mais calma.

## O Lo-Fi é uma receita de contenção: 60–90 BPM, swing leve e agudos cortados

As fontes da receita são quase todas blogs de fabricantes e plataformas. Raramente dão números exatos, mas convergem num perfil claro.

### Andamento e balanço

O **andamento** fica em **60–90 BPM** ([Native Instruments](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats)), com exemplos em 65 e 80 BPM ([MusicRadar](https://musicradar.com/tutorials/you-can-easily-construct-your-own-bespoke-beat-rather-than-relying-on-stock-loops-how-to-make-fresh-lo-fi-beats)). Um selo aceita até 100 BPM ([Elizabeth LOFI Records](https://chimes-tarantula-xg86.squarespace.com/blog/what-we-look-for-in-lofi-demo-submissions-a-guide-for-artists)).

O **swing** segue a escala criada por Roger Linn na MPC: 50% é reto, 66% é tercina perfeita, **54% "afrouxa" sem soar swingado**, e a 90 BPM o groove fica mais solto com 62% do que com 66% ([Attack Magazine](https://www.attackmagazine.com/features/interview/roger-linn-swing-groove-magic-mpc-timing/)). Nenhuma fonte dá um número "oficial" do Lo-Fi nem o swing que J Dilla usava. A herança de Dilla é tocar ao vivo nos pads e deixar sem quantizar ([RouteNote](https://create.routenote.com/blog/the-dilla-swing-how-one-producer-humanised-the-sound-of-hip-hop/)).

A humanização recomendada mantém **bumbo e caixa no tempo** e solta o resto: chimbal, shaker e ghost notes (batidas bem fracas entre as principais) com volume menor ([UJAM](https://www.ujam.com/tutorials/the-ultimate-guide-to-lofi-hip-hop/)).

### Bateria: timbre "empoeirado" e variação nota a nota

O kit é acústico e "empoeirado": bumbo curto e redondo (808 longo não é típico), caixa frouxa ou aro, chimbal acústico ([Lunacy Audio](https://lunacy.audio/how-to-make-lofi-music/)). No exemplo da Native Instruments, a bateria leva low-pass (filtro passa-baixa, que corta agudos) a partir de **3,12 kHz** e high-pass (filtro passa-alta, que corta graves) em 20 Hz ([Native Instruments](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats)). Compressão e saturação no grupo da bateria dão peso ([LANDR](https://blog.landr.com/lo-fi-mixing)).

A variação é pequena e constante. A MusicRadar descreve um **ciclo de 4 compassos**:

| Compassos | O que muda |
|---|---|
| 1 e 3 | Nota de graça na última semicolcheia e bumbo extra na 10ª |
| 2 e 4 | Bumbo extra na 11ª semicolcheia e chimbal aberto na última colcheia |

Fonte: ([MusicRadar](https://musicradar.com/tutorials/you-can-easily-construct-your-own-bespoke-beat-rather-than-relying-on-stock-loops-how-to-make-fresh-lo-fi-beats)).

A Lunacy lista variantes de padrão de bumbo e pede **viradas curtas no fim do loop** ([Lunacy Audio](https://lunacy.audio/how-to-make-lofi-music/)). Outras práticas são tirar uma camada da bateria e trazê-la de volta ([Native Instruments](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats)) e mexer só nos dois últimos compassos de cada repetição ([Sweetwater](https://www.sweetwater.com/insync/5-tips-better-loop-based-music/)). A MusicRadar acrescenta que **trocar a amostra rende mais do que processar** um som ruim ([MusicRadar](https://musicradar.com/tutorials/you-can-easily-construct-your-own-bespoke-beat-rather-than-relying-on-stock-loops-how-to-make-fresh-lo-fi-beats)).

### Harmonia e instrumento de meio

A harmonia vem do jazz e do neo-soul: **acordes com 7ª e 9ª** (maj7, m7, maj9, m9) em loops de 2 a 4 acordes. O instrumento central é o **piano elétrico Rhodes**, abafado com downsampling (redução da taxa de amostragem) e saturação ([Native Instruments](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats)). Os acordes são tocados abertos ou quebrados, com swing, em vez de em bloco ([MusicRadar](https://musicradar.com/tutorials/music-theory-songwriting/how-to-create-satisfying-lo-fi-chords-and-progressions)). Guitarra limpa, vibrafone, pads e sopros entram como camadas ([Lunacy Audio](https://lunacy.audio/how-to-make-lofi-music/)).

Uma progressão pop simples vira Lo-Fi acrescentando a sétima: C–Am–F–G vira Cmaj7–Am7–Fmaj7–G7 ([Splice](https://splice.com/blog/lo-fi-chord-progressions/)).

### Baixo

O **baixo** é discreto e acompanha as fundamentais. A UJAM prefere baixo elétrico a sintetizador e aponta "linha de baixo ocupada demais" como erro. Também sugere **sidechain**, técnica em que o bumbo abaixa momentaneamente o volume de outros sons, aplicado até à mistura inteira ([UJAM](https://www.ujam.com/tutorials/the-ultimate-guide-to-lofi-hip-hop/); [LANDR](https://blog.landr.com/lo-fi-mixing)).

### Texturas

A "cor" Lo-Fi vem de quatro ingredientes, todos usados com pouca dose:

| Ingrediente | O que é | Referência |
|---|---|---|
| Ruído de fundo | Chiado de vinil ou de fita, bem baixo ("a little bit goes a long way") | [LANDR](https://blog.landr.com/lo-fi-mixing) |
| Wow e flutter | Variação de afinação da fita: wow é lenta (abaixo de ~4–6 Hz), flutter é mais rápida | [Image-Line](https://www.image-line.com/fl-studio-learning/fl-studio-mobile-online-manual/html/plugins/FL%20Studio%20Mobile_Module_Wow_and_Flutter.htm) |
| Redução de banda | No estilo do sampler SP-1200, que gravava a **26,04 kHz** | [Mastering The Mix](https://www.masteringthemix.com/blogs/learn/how-to-make-lo-fi-hip-hop) |
| Saturação de fita | Drive de **10–20%** no master | [DeckReady](https://dj-master-web.vercel.app/en/blog/lofi-beat-mastering-en) |

Um nível de chiado entre −24 e −30 dB aparece em resumos de busca, mas a página não foi confirmada ([Soundtrap](https://blog.soundtrap.com/?p=649)). Por isso, tratá-lo só como ponto de partida.

### Frequência e loudness

O perfil é "abafado em cima e cheio embaixo". O único guia de master específico do gênero pede:

| Parâmetro | Valor |
|---|---|
| Loudness | **−14 a −16 LUFS** |
| True peak | −1 dBTP |
| Compressão | 1,5:1–2:1, ataque de 30 ms ou mais, no máximo 2–3 dB de redução |
| Limiter | No máximo **2 dB** de redução |
| High-pass | Nunca acima de **30 Hz** |
| Agudos | Nenhum reforço de agudo |

Fonte: ([DeckReady](https://dj-master-web.vercel.app/en/blog/lofi-beat-mastering-en)). É uma fonte só, de fabricante, e deve ser lida como referência, não como norma.

### Arranjo

As faixas são curtas, de **1 a 3 minutos**. Os elementos entram um de cada vez em frases de 4 ou 8 compassos, saem quando cansam e voltam depois, com prato reverso como "enfeite" nas trocas ([Native Instruments](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats)).

### Sinais de amador

Os sinais de amador citados são:

- efeito demais;
- bateria rígida;
- loop parado ou, no extremo oposto, baixo e ritmo ocupados demais;
- sons genéricos;
- energia agressiva.

Um selo rejeita demos com "heavy distortion or aggressive energy" e com pop de voz em primeiro plano ([Elizabeth LOFI Records](https://chimes-tarantula-xg86.squarespace.com/blog/what-we-look-for-in-lofi-demo-submissions-a-guide-for-artists); [UJAM](https://www.ujam.com/tutorials/the-ultimate-guide-to-lofi-hip-hop/)). O denominador comum é **contenção**: textura no fundo, poucos elementos e variação pequena e frequente.

## Remixar com voz é construir a base em volta da voz, nunca o contrário

### Fluxo de trabalho

O fluxo documentado pelos guias de remix tem cinco passos:

1. Isolar a voz, por separação com IA ou por cancelamento de fase com o instrumental oficial ([LANDR](https://blog.landr.com/acapella-maker); [iZotope](https://www.izotope.com/en/learn/how-to-remix-a-song.html)).
2. Descobrir o BPM e o tom.
3. Escolher o andamento final.
4. "Warpar" a voz, ou seja, prendê-la à grade de tempo, com marcadores onde ela escorrega ([EDMProd](https://www.edmprod.com/how-to-remix/)).
5. **Só então** compor a base.

A EDMProd resume a regra: construa em volta da acapella, não force a voz num modelo pronto ([EDMProd](https://www.edmprod.com/how-to-remix/)).

Alinhar uma voz à grade é mais difícil que alinhar um loop de bateria, porque o software detecta mal o ritmo da voz ([MusicRadar](https://www.musicradar.com/how-to/vocal-acapella-masterclass/5)). A inferência é que esse alinhamento só é confiável de forma automática quando a original foi gravada com clique, com tempo fixo.

### Andamento

Nenhuma fonte de Lo-Fi explica quando usar half-time, time-stretch ou slowed numa voz pop. Um conversor comercial afirma que o Lo-Fi "mantém a velocidade original", ao contrário do slowed+reverb ([DEV Community](https://dev.to/techfusion_24131571085059/how-to-convert-any-song-to-lo-fi-and-build-a-full-lofi-playlist-from-scratch-2p42)). É material promocional, então vale como opinião.

A inferência a partir da faixa de 60–90 BPM:

| Andamento da original | Caminho sugerido |
|---|---|
| Até ~90 BPM | Fica como está |
| 100–130 BPM | Time-stretch moderado (por exemplo, 100 para 85) sem mexer no tom |
| Acima de ~125–140 BPM | **Half-time** na bateria: caixa no tempo 3, de modo que a música "soa" na metade do andamento sem mudar a voz |

### Harmonia em volta da voz

Os remixers fazem as duas coisas: mantêm a progressão original (o caminho seguro) ou rearmonizam trecho a trecho, montando acordes com as notas mais fortes da melodia naquele compasso ([KVR](https://www.kvraudio.com/forum/viewtopic.php?p=3395250)). Um fórum registra que "estar no mesmo tom" não basta, porque notas isoladas da voz chocam em certos momentos ([KVR](https://www.kvraudio.com/forum/viewtopic.php?p=5467843)). O Mixed In Key recomenda testar acordes e baixo contra o refrão inteiro, com a voz fixa ([Mixed In Key](https://mixedinkey.com/wingman/workflows/create-remix-from-acapella/)).

Para o Lo-Fi, a receita mais automatizável, por inferência, é **manter a progressão original e "jazzificá-la"**: maior vira maj7 ou maj9, menor vira m7 ou m9. Antes de aceitar, confere-se se a extensão nova não fica um semitom distante de uma nota longa da voz.

### Tratamento da voz

O som de voz Lo-Fi vem de três coisas:

- **estreitar a banda**, com high-pass e low-pass e foco nos médios;
- **saturar**, com pré-amplificador, fita ou vinil;
- dar um **espaço pequeno**, como quarto ou banheiro, ou um reverb longo ao fundo.

O Sage Audio faz uma ressalva: reverb novo só funciona **se a voz estiver seca** ([Sage Audio](https://www.sageaudio.com/articles/how-to-make-lofi-vocals)). A LANDR recomenda reverbs vintage, como mola, placa e fita, mais "sujos" que um reverb limpo ([LANDR](https://blog.landr.com/lo-fi-mixing)).

Os números de "efeito telefone" (high-pass em 300–600 Hz e low-pass em 4–7 kHz) são extremos para a voz principal ([Audiotent](https://www.audiotent.com/blogs/production-tips/create-telephone-vocal-effect)). Ficam bem em introduções ou pontes.

Para tirar o reverb de uma voz separada existem modelos abertos, como os de-reverb Mel-Band e BS-RoFormer ([Hugging Face anvuew](https://huggingface.co/anvuew/deverb_bs_roformer); [Hugging Face Sucial](https://huggingface.co/Sucial/Dereverb-Echo_Mel_Band_Roformer)). O custo relatado é que a voz pode ficar "fina ou levemente robótica" ([AI Hub](https://ai-hub-docs.vercel.app/rvc/resources/vocal-isolation)). O iZotope lembra que **os sons novos do remix costumam mascarar os artefatos da separação** ([iZotope](https://www.izotope.com/en/learn/how-to-remix-a-song.html)). Isso dá ao low-pass e à saturação do Lo-Fi uma segunda função: esconder chiado.

### Manter a identidade da original

O iZotope recomenda perguntar "o que te faz gostar da original?" e construir em volta disso. A voz é a âncora mais forte, mas um pad ou uma linha de baixo marcante também servem. Ficar perto demais parece cópia; mudar demais perde a conexão ([iZotope](https://www.izotope.com/en/learn/how-to-remix-a-song.html)). A EDMProd sugere mudar só alguns elementos, como baixo e bateria, mantendo o clima geral ([EDMProd](https://www.edmprod.com/how-to-remix/)).

Um dado revela a dificuldade do problema. **Os selos grandes de "lofi cover", como a Lofi Fruits, tiram a voz e retocam a melodia como instrumental** ([Beats Background](https://beatsbackground.com/blog/who-is-lofi-fruits)). Manter a voz original sobre uma base nova é a versão mais difícil do problema, e quase ninguém no mercado tenta.

### Quais músicas combinam

A evidência é escassa e vem de ferramentas de conversão. Material esparso e acústico, com piano, violão, Rhodes e voz nos médios, funciona melhor. Faixas densas com sub-grave pesado (trap com 808, eletrônica) ficam "embarradas" ([DEV Community](https://dev.to/techfusion_24131571085059/how-to-convert-any-song-to-lo-fi-and-build-a-full-lofi-playlist-from-scratch-2p42)). Somando o veto do selo à energia agressiva, a inferência é:

| Combinam | Combinam mal |
|---|---|
| Baladas e pop/R&B médio-lento | Vozes gritadas ou saturadas |
| Voz melódica com notas longas | Rap muito rápido |
| Harmonia simples | Músicas com mudanças de andamento |

Nenhum fórum de produtores sobre rock ou metal em Lo-Fi foi encontrado.

## Cada etapa já tem ferramenta aberta, mas acompanhar uma voz pronta continua sendo o elo fraco

### Separação de voz

Na separação, a família **Mel-Band RoFormer** supera o Demucs em voz. Chega a **11,2–11,6 dB de SDR** (relação sinal-distorção, quanto maior mais limpa) no MUSDB18HQ ([arXiv 2310.01809](https://arxiv.org/html/2310.01809v1)). O htdemucs fica em **9,0 dB**, mas esse número é a média de todos os stems, então a comparação não é direta. O Demucs também tem limitações práticas: a licença dos pesos "não é clara" e o autor não mantém mais o projeto ([Demucs README](https://raw.githubusercontent.com/adefossez/demucs/main/README.md)). Os modelos RoFormer da comunidade, de voz e de de-reverb, estão disponíveis via python-audio-separator ([python-audio-separator](https://github.com/melromyeah/python-audio-separator)). As licenças de cada checkpoint não foram verificadas.

### Batidas, downbeats e estrutura

**Beat This!** (ISMIR 2024) é a escolha padrão. Código e pesos são MIT, instala com `pip install beat-this`, roda em GPU e devolve batidas e downbeats ([beat_this README](https://raw.githubusercontent.com/CPJKU/beat_this/main/README.md)). Um teste de 2026 achou o madmom melhor no nível métrico exato, mas a vantagem quase some quando se aceita metade ou dobro ([arXiv 2611.11137](https://arxiv.org/pdf/2611.11137)). O **allin1** dá batidas, downbeats e seções com nome (verso, refrão), mas no Windows exige compilar o NATTEN ([PyPI allin1](https://pypi.org/project/allin1)).

### Acordes

O melhor resultado encontrado é o do **ChordFormer**: cerca de **84% de acerto em fundamental + maior/menor** e só 65% em tétrades ([arXiv 2502.11840](https://arxiv.org/html/2502.11840v1)). O código não aparece publicado. Daí a inferência: detectar só maior/menor por compasso e acrescentar 7ª e 9ª por regra é mais seguro do que pedir tétrades a um modelo.

### Geração de acompanhamento

Aqui há duas rotas.

A **rota simbólica** trabalha com MIDI: acordes por compasso → voicings por regra ou pela família AccoMontage, que gera acompanhamento a partir de cifra e melodia ([arXiv 2310.16334](https://arxiv.org/html/2310.16334v4)) → renderização com timbres próprios. É a rota mais controlável.

A **rota de áudio** tem um candidato principal, o **JASCO** da Meta, o único modelo encontrado que se condiciona ao mesmo tempo por **acordes, bateria e melodia** mais texto. Os pesos são **CC-BY-NC-4.0**, ou seja, uso não comercial ([JASCO model card](https://facebookresearch.github.io/audiocraft/model_cards/JASCO_MODEL_CARD.html); [HF](https://huggingface.co/facebook/jasco-chords-drums-400M/discussions)).

Geradores de música inteira como YuE e DiffRhythm criam a própria voz a partir da letra. Não aceitam a voz do usuário como âncora ([DiffRhythm](https://github.com/ASLP-Lab/DiffRhythm); [heise](https://heise.de/-10267391)).

### A pesquisa acadêmica: SAG

O nome acadêmico do problema "gerar base para uma voz existente" é **Singing Accompaniment Generation (SAG)**. O **AnyAccomp** (2025) ataca exatamente a falha de que esses modelos se viciam nos artefatos de separação. Em vez da voz crua, ele usa um cromagrama quantizado (um resumo das notas tocadas a cada instante). Em vozes limpas, o FastSAG zera a aderência (APA 0,000) e o AnyAccomp mantém **0,710** ([arXiv 2509.14052](https://arxiv.org/html/2509.14052v1)). As limitações são relevantes: saída em 24 kHz, testes só em trechos de 10 s e licença dos pesos indefinida.

Transferência de **gênero** em mistura completa continua mal resolvida. Um estudo de 2024 com difusão concluiu que ela "performed poorly" ([arXiv 2404.14771](https://arxiv.org/pdf/2404.14771)).

### Andamento e efeitos

Para mudar o andamento sem mudar o tom há o **Rubber Band**, via pyrubberband ou o pacote `rubberband`, com opção de preservar formantes ([rubberband PyPI](https://pypi.org/project/rubberband/1.0.2)). Outra opção é o Signalsmith Stretch, via `python-stretch` ([python-stretch](https://socket.dev/pypi/package/python-stretch)).

Para efeitos, o pedalboard carrega VST3 no Windows ([pedalboard README](https://cdn.jsdelivr.net/gh/spotify/pedalboard@master/README.md)). Isso inclui o **CHOW Tape Model**, gratuito e GPLv3, que emula fita com saturação e wow/flutter ([AnalogTapeModel](https://github.com/jatinchowdhury18/AnalogTapeModel)).

### Avaliação automática

Para medir o resultado sem depender só de escuta:

| O que medir | Como |
|---|---|
| Encaixe no ritmo | **mir_eval**, comparando batidas da saída com as da original |
| Encaixe na harmonia | WCSR (taxa de acerto de acordes) contra os acordes da original ([arXiv 2502.11840](https://arxiv.org/html/2502.11840v1)) |
| Qualidade do acompanhamento | FAD, APA e audiobox-aesthetics, como no AnyAccomp ([arXiv 2509.14052](https://arxiv.org/html/2509.14052v1)) |

## O que fazemos hoje × o que a pesquisa diz

A tabela compara cada etapa da receita com o G0 (motor atual) e com os experimentos G1, G3 e G4. A última coluna é diagnóstico e, salvo indicação, é inferência a partir da pesquisa.

| Etapa | O que a pesquisa diz | G0 hoje | Experimentos (G3 / G4 / G1) | Diagnóstico |
|---|---|---|---|---|
| **Andamento** | Lo-Fi fica em 60–90 BPM ([NI](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats)). Acima de ~90, usar half-time. Detectores erram metade/dobro ([Müller](https://www.audiolabs-erlangen.de/resources/MIR/FMP/C6/C6.html)) | Mantém o BPM original | G3 usa meio-tempo acima de 125 BPM | O G0 vai bem em músicas calmas porque elas **já estão** na faixa. Em músicas rápidas falta half-time ou stretch. O corte de 125 do G3 deixa de fora a faixa de 90–125 |
| **Groove / bateria** | Swing de 54–62%, bumbo e caixa na grade, ghost notes, variação a cada 2/4/8 compassos, viradas curtas, entra-e-sai de camadas ([MusicRadar](https://musicradar.com/tutorials/you-can-easily-construct-your-own-bespoke-beat-rather-than-relying-on-stock-loops-how-to-make-fresh-lo-fi-beats); [Attack](https://www.attackmagazine.com/features/interview/roger-linn-swing-groove-magic-mpc-timing/)) | Bateria vem da IA, sem grade de compassos ou downbeats | G3: boom-bap fixo, swing de 58%, ±6 ms. G4: base alinhada à grade | O swing e a humanização do G3 **estão na faixa certa**. O que falta é **variação** e um timbre "empoeirado". Isso bate com a queixa "sempre igual, colada por cima". A grade do G4 sozinha não mudou a percepção |
| **Harmonia** | Manter a progressão original e jazzificar (7ª/9ª), conferindo choques com a voz trecho a trecho ([KVR](https://www.kvraudio.com/forum/viewtopic.php?p=5467843); [Splice](https://splice.com/blog/lo-fi-chord-progressions/)) | Só tom global. "Cover" com força 0,80 (padrão da receita) reinterpreta acordes livremente | G3 usa os stems baixo + outros da original, sem jazzificar | O G0 não sabe **onde** cada acorde muda, por isso a voz às vezes soa "de outra música". O G3 acerta a harmonia, mas ela continua com cara de rock/pop, não de jazz |
| **Instrumento de meio** | Rhodes, piano abafado ou guitarra em voicings abertos, ~200 Hz–3 kHz ([NI](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats); [Lunacy](https://lunacy.audio/how-to-make-lofi-music/)) | Depende do que a IA gerou. Ao descartar o stem "voz" da IA, o Demucs pode levar junto leads e sopros da região média | G3 usa os instrumentos originais filtrados | O "falta um instrumento de meio" tem duas causas plausíveis (inferência, não testada): o arranjo gerado deixou espaço para uma voz com **outro fraseado** e o descarte do stem vocal leva junto parte da camada média |
| **Baixo** | Discreto, redondo, acompanhando as fundamentais. Sidechain sutil ([UJAM](https://www.ujam.com/tutorials/the-ultimate-guide-to-lofi-hip-hop/)) | Gerado pela IA | G3: baixo original filtrado com sidechain leve | Nenhuma queixa específica; parece adequado nos dois |
| **Voz** | Banda estreitada, saturação, espaço pequeno ou reverb vintage, **reverb novo só sobre voz seca** ([Sage Audio](https://www.sageaudio.com/articles/how-to-make-lofi-vocals); [LANDR](https://blog.landr.com/lo-fi-mixing)). RoFormer separa voz melhor que Demucs ([arXiv 2310.01809](https://arxiv.org/html/2310.01809v1)) | Voz do Demucs, bolsão de EQ em 2,5 kHz na base, reverb **limpo**, saturação tanh. Sem low-pass, sem de-reverb | G3: HPF 150, LPF 7,2 kHz, compressor, reverb escuro. G4: expansor causou chiado | "Sem alma / sem ambiente": a voz traz o reverb da sala original e recebe por cima um reverb limpo **diferente** do da base. Chiados e travamentos combinam com separação pelo Demucs mais expansor. O tratamento do G3 está mais perto da receita |
| **Texturas** | Vinil e fita bem baixos, wow/flutter sutil, saturação de fita de 10–20% ([LANDR](https://blog.landr.com/lo-fi-mixing); [DeckReady](https://dj-master-web.vercel.app/en/blog/lofi-beat-mastering-en)) | Vêm da IA, **na base**; a voz não passa pela mesma textura | G3: vinil, wow de fita, chorus | Se a textura cobre só a base, voz e base ficam em "mundos" diferentes |
| **Frequência** | Agudos cortados, grave preservado acima de 30 Hz, low-pass a ~3 kHz em camadas ([NI](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats)) | Base da IA mais bolsão em 2,5 kHz | G3: low-pass de ~4,3 kHz na harmonia | O bolsão segue a regra de mascaramento ([FabFilter](https://www.fabfilter.com/learn/equalization/frequency-range-characteristics/)). Falta conferir se a voz sem low-pass destoa da base abafada |
| **Loudness** | −14 a −16 LUFS, −1 dBTP, limiter com no máximo 2 dB ([DeckReady](https://dj-master-web.vercel.app/en/blog/lofi-beat-mastering-en); [Spotify](https://support.spotify.com/mh/artists/article/loudness-normalization/)) | −14 LUFS, limiter em −1 dBTP | Igual | **Alinhado.** Falta só monitorar quanto o limiter está reduzindo |
| **Arranjo / variação** | Seções de 4/8 compassos, mudanças pequenas e frequentes, intro filtrada e outro com fade ([NI](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats); [MusicRadar](https://www.musicradar.com/how-to/improve-your-song-arrangements)) | Segue a forma da original por causa do "cover", mas a base some nos últimos 2–3 s | G3 fixo. G4 segue a energia da original | Base sumindo no fim parece **defeito de engenharia** (comprimento gerado ou junção), não escolha estética. A pesquisa pede um outro intencional. A bateria do G3 não reconhece seções |
| **Identidade da original** | Manter voz **mais** um elemento-âncora. Baixar arousal, preservar valência e modo ([iZotope](https://www.izotope.com/en/learn/how-to-remix-a-song.html); [arXiv 2302.13321](https://arxiv.org/pdf/2302.13321)) | Texto de estilo genérico, sem descritor de clima | G3 mantém a harmonia original, e a música fica reconhecível | "Música sombria virou Lo-Fi genérico": o G0 não recebe nada sobre modo ou clima, e o prompt Lo-Fi puxa para o estereótipo "alegre-relaxante". O G3 é reconhecível justamente por manter a âncora harmônica |
| **Escolha de músicas** | Esparsas, acústicas e de médios funcionam melhor. Energia agressiva e sub-grave pesado são problemáticos ([DEV](https://dev.to/techfusion_24131571085059/how-to-convert-any-song-to-lo-fi-and-build-a-full-lofi-playlist-from-scratch-2p42); [Elizabeth LOFI](https://chimes-tarantula-xg86.squarespace.com/blog/what-we-look-for-in-lofi-demo-submissions-a-guide-for-artists)) | Aceita qualquer música | — | A escuta às cegas **confirma** a pesquisa: G0 nota 5/5/5 em músicas calmas com batida firme e fraco em rock e vozes agressivas |

O G1 merece nota à parte. ACE-Step com só a voz de entrada gerou ruído, e isso coincide com a literatura de SAG: modelos gerais de texto para música não foram treinados para receber uma voz isolada, e mesmo modelos dedicados falham com vozes fora do padrão de treino ([arXiv 2509.14052](https://arxiv.org/html/2509.14052v1)). O resultado do G1 não indica erro de uso. Ele indica que **o modelo não serve para essa tarefa**.

## Implicações e próximos passos possíveis

A tabela abaixo ordena o que a pesquisa sugere testar, do melhor para o pior custo/benefício. Não é uma decisão; é um cardápio. A coluna "Base" diz se o item vem de **fonte** (achado citado) ou de **inferência** (dedução deste relatório). Todos os itens respeitam as regras do projeto: execução local, sons gerados por código ou com licença livre, limiter na cadeia.

| # | O que testar | Custo | Base |
|---|---|---|---|
| 1 | **Pôr voz e base no mesmo "mundo".** Aplicar a mesma textura (vinil/fita, saturação leve) e **um único reverb vintage com agudos cortados** sobre voz e base juntas, no lugar do reverb limpo só na voz. Acrescentar um low-pass suave na voz, na região de 7–8 kHz, como já faz o G3 | Baixo (só DSP, sem tocar na IA) | Fonte para reverb vintage e "reverb só sobre voz seca" ([LANDR](https://blog.landr.com/lo-fi-mixing); [Sage Audio](https://www.sageaudio.com/articles/how-to-make-lofi-vocals)). Os valores em Hz e a hipótese de que isso resolve o "sem alma" são inferência |
| 2 | **Corrigir o fim da faixa.** Gerar com folga e fazer um outro intencional: low-pass fechando mais fade nos últimos compassos | Baixo | Outro com fade/filtro: inferência a partir de [NI](https://www.native-instruments.com/blogs/blog/lo-fi-hip-hop-beats). A causa do sumiço é hipótese de engenharia |
| 3 | **Indicador de "aptidão para Lo-Fi"** antes de processar: andamento, taxa de onsets, energia em 2–6 kHz, brilho espectral e modo. Avisa o usuário quando a música é agressiva ou densa | Baixo (librosa) | Associação entre energia, agressividade e frequência: fonte ([FabFilter](https://www.fabfilter.com/learn/equalization/frequency-range-characteristics/); [arXiv 2302.13321](https://arxiv.org/pdf/2302.13321)). Os limiares precisam ser calibrados com as escutas: inferência |
| 4 | **Trocar a separação da voz** de htdemucs para um modelo Mel-RoFormer de voz, com de-reverb RoFormer opcional antes do reverb novo. Verificar a licença de cada checkpoint | Baixo a médio | SDR maior: fonte ([arXiv 2310.01809](https://arxiv.org/html/2310.01809v1)). A hipótese de que reduz chiados e travamentos é inferência. A voz pode ficar "fina" após o de-reverb: fonte ([AI Hub](https://ai-hub-docs.vercel.app/rvc/resources/vocal-isolation)) |
| 5 | **Grade de batidas e downbeats com Beat This!** como base comum de todos os motores (alinhar, cortar em frases de 4/8 compassos, decidir half-time) | Médio-baixo (pip, MIT) | Fonte ([beat_this](https://raw.githubusercontent.com/CPJKU/beat_this/main/README.md)) |
| 6 | **Preservar o clima no G0.** Medir modo e brilho da original e acrescentar descritores ao texto (por exemplo "dark, minor, melancholic"). Comparar modo e brilho antes e depois | Baixo a médio | O modo e a valência carregam o clima: fonte ([arXiv 2302.13321](https://arxiv.org/pdf/2302.13321)). Que o ACE-Step obedeça a esses descritores é **inferência não testada** |
| 7 | **Controle automático de qualidade do G0.** Gerar candidatos e medir o encaixe de batidas (mir_eval) e de acordes por compasso (WCSR majmin) contra a original; ficar com o melhor ou regenerar | Médio | Métricas: fonte ([arXiv 2502.11840](https://arxiv.org/html/2502.11840v1)). Que isso reduza a voz "de outra música" é inferência |
| 8 | **Bateria do G3 com variação real:** ciclo de 4 compassos, viradas a cada 8, entra-e-sai de camadas nas seções, half-time a partir de ~90 BPM e amostras "empoeiradas" geradas por código ou CC0 | Médio | Ciclos e variação: fonte ([MusicRadar](https://musicradar.com/tutorials/you-can-easily-construct-your-own-bespoke-beat-rather-than-relying-on-stock-loops-how-to-make-fresh-lo-fi-beats); [Lunacy](https://lunacy.audio/how-to-make-lofi-music/)). O limiar de 90 BPM é inferência a partir da faixa 60–90 |
| 9 | **Camada de meio simbólica:** acordes por compasso (maior/menor) → regra de jazzificação (maj7/9, m7/9) que descarta extensões em choque de semitom com notas longas da voz → Rhodes ou piano sintetizado por código, em voicing aberto e com swing. Testar como camada **por cima do G0** (para preencher o vazio) ou como base do G3 | Médio a alto | Linguagem harmônica e avoid notes: fonte ([Splice](https://splice.com/blog/lo-fi-chord-progressions/); [Wikipedia](https://en.wikipedia.org/wiki/Avoid_note)). Acerto de 84% em maior/menor: fonte ([arXiv 2502.11840](https://arxiv.org/html/2502.11840v1)). A combinação e o encaixe no G0 são inferência |
| 10 | **JASCO como experimento de pesquisa:** acordes detectados mais bateria Lo-Fi mais melodia da voz, com texto "lofi hip hop, rhodes, vinyl", gerado em janelas alinhadas à grade | Alto (pesos não comerciais; uso de VRAM e duração não verificados) | Capacidade de condicionamento: fonte ([JASCO](https://facebookresearch.github.io/audiocraft/model_cards/JASCO_MODEL_CARD.html)). Adequação à RTX 3060 e qualidade em Lo-Fi: inferência |
| 11 | **AnyAccomp como experimento** de acompanhamento a partir da voz, seguido do processamento Lo-Fi | Alto (pesos e licença indefinidos, 24 kHz, trechos de 10 s) | Fonte ([arXiv 2509.14052](https://arxiv.org/html/2509.14052v1)). Caber em 12 GB é inferência |
| — | **Provavelmente não vale insistir:** YuE e DiffRhythm (geram a própria voz) e qualquer variação do G1 (voz sozinha num modelo geral) | — | Fonte ([DiffRhythm](https://github.com/ASLP-Lab/DiffRhythm); [arXiv 2509.14052](https://arxiv.org/html/2509.14052v1)) |

Duas incertezas valem para a lista toda. Os números da receita Lo-Fi vêm de poucos blogs de fabricante; nenhuma medição de catálogo da Lofi Girl ou da Chillhop foi encontrada. E nenhuma fonte de produtor descreve como colocar a voz original sobre uma base Lo-Fi nova. O mercado contorna esse problema tirando a voz.

## Conclusão

A comparação mostra que G0 e G3 não são rivais. Cada um resolve metade do problema: o G0 tem o **timbre** do gênero e o G3 tem a **estrutura** da original. A receita profissional pede as duas metades juntas, com voz e base no mesmo espaço sonoro. O que faltou ao G4 não foi alinhar a base à grade, mas dar à geração ou à conferência dela o que a grade permite saber: **quais acordes acontecem em cada compasso, onde as seções mudam e qual é o clima da original**.

Há também uma lição de produto. A escuta às cegas e a pesquisa concordam que o Lo-Fi com voz funciona muito bem num subconjunto de músicas (calmas, de médios, com batida firme) e mal nas agressivas. Como até os selos profissionais evitam o problema tirando a voz, dizer ao usuário quando a música combina é uma decisão honesta, não uma limitação a esconder. Os passos mais baratos da lista (1 a 4) atacam exatamente as queixas mais concretas das escutas: voz sem ambiente, chiados, fim cortado e músicas inadequadas. Por isso servem de teste rápido antes de qualquer investimento em geração nova.
