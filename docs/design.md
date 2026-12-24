# Design da Interface — SlowCore Studio

> **Status:** Telas 1 (**Popup `~380 px`**) e 2 (**Aba Arquivo Local**) da V1 implementadas nas Etapas 1.4 e 1.5, expandidas para 16 presets na Etapa 1.5b e revisadas em ícones MV3, acessibilidade por teclado e responsividade (`380`, `390`, `768`, `1024` e `1366 px`) na Etapa 1.6.

---

## 1. Conceito Visual e Diretrizes

O **SlowCore Studio** deve parecer um mini estúdio noturno limpo, direto e agradável de usar com pouca luz:

- **Tema padrão:** escuro (*Dark Studio*), com fundo grafite profundo (`#0E1016`) e cartões em cinza-ardósia (`#161A24`) com borda sutil (`#262B3A`).
- **Acentos por clima do efeito:**
  - **Violeta / Índigo (`#8B5CF6`)** para a família *Slowed / Daycore / Lo-Fi* (tom mais quente e atmosférico).
  - **Ciano / Magenta suave (`#06B6D4` / `#EC4899`)** para a família *Nightcore / Sped Up* (tom mais energético).
- **Clareza acima de enfeite:**
  - Todo controle mostra o valor numérico em linguagem simples (`0.85x`, `+2 dB`, `Eco: 32%`).
  - Nunca usar apenas cor para indicar estado: mostrar texto/ícone claro (`Ativo`, `Desligado`, `Automático`, `Manual`).
  - Rótulos em português simples (ex.: usar **"Eco (Reverb)"** e **"Proteção contra estouro"** em vez de jargão cru).

---

## 2. Tela 1 — Popup da Extensão (`~380 px` de largura)

Pensado para ser usado em 2 segundos enquanto uma música toca no YouTube ou YouTube Music:

```text
+--------------------------------------------+
| [Logo] SlowCore Studio   [Abrir Arquivo]   |
| ● Conectado: YouTube Music    [ Liga/Desl ]|
+--------------------------------------------+
| PRESETS RÁPIDOS (1 clique)                 |
| [ Normal ]     [ Slowed + Reverb ] (ativo) |
| [ Ultra Slow ] [ Nightcore ]               |
| [ Sped Up ]    [ Daycore ]                 |
| [ Lo-Fi ]      [ 8D Audio ]                |
+--------------------------------------------+
| [ ★ Lembrar nesta música ]  [ + Salvar ]   |
+--------------------------------------------+
| ▾ Ajuste fino (Manual)                     |
|   Velocidade   [----●------] 0.85x         |
|   [x] Tom acompanha velocidade (Efeito fita)|
|   Ambiente     [ Salão ▾ ]   Eco: 32%      |
|   Graves       [------●----] +2.5 dB       |
|   Anti-chiado  [--------●--] 14 kHz        |
|   [ ] Rotação 8D suave                     |
+--------------------------------------------+
| Atalho: Alt+Shift+S liga/desliga           |
+--------------------------------------------+
```

### Comportamentos previstos no Popup
- **Aba não compatível (ex.: aba do Google ou página sem vídeo):**
  - Em vez de controles quebrados, exibe um aviso amigável: *"Abra o YouTube ou YouTube Music para ouvir ao vivo — ou clique em **Abrir Arquivo Local** para transformar músicas do seu PC."*
- **Troca rápida de preset:**
  - Clicar em um preset aplica imediatamente na música que está tocando e atualiza os valores do painel **Ajuste fino** sem precisar fechar o popup.
- **Lembrar nesta música:**
  - Quando marcado na faixa atual, salva a preferência no navegador; ao voltar para o mesmo vídeo no futuro, o efeito é aplicado sozinho (com opção global para desligar se desejar).
- **19 presets, filtros por categoria e acessibilidade:**
  - **Misturar com ambiente (Etapa 6.2, visual provisório):** com um preset de velocidade ligado, abaixo da grade aparece a fileira de chips `Nenhum` + os 9 ambientes (borda `indigo` no ativo) e o topo da seção ganha o selo com o nome combinado (ex.: **Nightcore + Debaixo d'Água**). Na Etapa 6.3 a mesma fileira (chips `.sc-tab`, ativo com borda `indigo`) e o selo `.sc-mix-pill` foram para a gaveta flutuante, e a fileira do `PresetGrid` também aparece no Arquivo Local. O usuário pediu uma revisão visual mais à frente.
  - Abas (`Todos`, `Slowed`, `Acelerados`, `Ambiente`) organizam os 19 presets oficiais sem excesso de rolagem; os cards quebram linha limpamente em larguras estreitas sem truncar títulos ativos.
  - O painel **Ajuste fino (Manual)** inclui também **Corte de graves (`High-Pass`)**, **Calor / Vinil (`Saturation`)** e **Anti-chiado / Abafamento (`Low-Pass`)** a partir de `400 Hz`, com foco visível via teclado (`focus-visible`) e atributos ARIA em botões, sliders e waveform.

---

## 3. Tela 2 — Aba Arquivo Local (V1 — `local-studio/`)

Aberta em uma aba inteira do navegador pelo botão **Abrir Arquivo Local** no Popup:

```text
+-----------------------------------------------------------------------+
| SlowCore Studio · Arquivo Local             [ Importar/Exportar JSON ]|
+-----------------------------------------------------------------------+
|  [ Arraste sua música (.mp3, .wav, .flac) aqui ou clique para abrir ] |
+-----------------------------------------------------------------------+
|  Arquivo: minha-musica.mp3   |  Ritmo detectado: ~128 BPM [÷2] [×2]   |
|  ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~  |
|  [ ▶ Tocar ]  [ ⇄ Comparar A/B: COM EFEITO ]        01:14 / 03:42    |
+-----------------------------------------------------------------------+
|  MODO:  (●) Automático (recomendado)   ( ) Manual                     |
|  "Detectamos ~128 BPM. Para Slowed + Reverb equilibrado, ajustamos     |
|   para 0.82x com Salão (30%) e proteção contra estouro ligada."       |
+-----------------------------------------------------------------------+
|  Presets: [ Slowed+Reverb ] [ Nightcore ] [ Sped Up ] [ Ultra ] ...   |
|  Ajuste fino (sliders iguais ao Popup)                                |
+-----------------------------------------------------------------------+
|                                      [ Baixar versão pronta (.WAV) ]  |
+-----------------------------------------------------------------------+
```

### Detalhes importantes da Aba Arquivo Local
- **100% no seu PC:** exibir um selo discreto confirmando que o arquivo não é enviado para nenhum servidor.
- **Botão Comparar A/B:** alterna instantaneamente entre o som original e o som transformado para você julgar se ficou bom antes de exportar.
- **Botões `÷2` e `×2` no BPM:** detectores automáticos de BPM às vezes detectam o dobro ou a metade do pulso musical (ex.: `64` em vez de `128`). Ter dois botões pequenos ao lado do BPM corrige isso com 1 clique e recalcula o modo Automático na hora.

---

## 4. Visão da V2 (Botão Flutuante e Gaveta Lateral Mobile no `m.youtube.com`)

Na **Fase 2 (Android)**, a extensão ganha um controle lateral pensado para uso com o polegar sobre o YouTube Mobile (`m.youtube.com`) e YouTube Music sem depender do menu do navegador:

- **Botão flutuante recolhível:** pílula discreta presa à borda direita ou esquerda (arrastável na vertical), mostrando ícone + status ativo (`0.85x` ou `OFF`).
- **Gaveta lateral em *Shadow DOM*:** desliza suavemente com os **19 presets** e filtros de categoria (`Todos`, `Slowed`, `Acelerados`, `Ambiente`), botão **Ligar/Desligar** grande no topo, **Lembrar nesta música** e **Ajuste fino** adaptado ao toque (alvos de toque `>= 40 px`).
- **PWA Arquivo Local Mobile:** a Tela 2 vira instalável na tela inicial para músicas do aparelho, com controles na barra de notificação (*Media Session API*).

---

## 5. Visão Futura (V3 — Estúdio Web Local + Exportador de Vídeo YouTube)

Na **Fase 3**, o Estúdio Web Local ganhará três abas principais inspiradas na simplicidade do `projeto-gestao-curriculo`:
1. **Estúdio / Lote:** fila de várias músicas, seleção de formato (`WAV`, `FLAC`, `MP3 320 kbps`) e preservação de capa/tags.
2. **Vídeo para YouTube:** seleção do áudio processado + imagem/GIF de fundo + visualização em tempo real do player com barra de ondas reagindo à batida + geração de título e créditos prontos para copiar.
3. **Presets e Preferências:** biblioteca completa sincronizada com os JSONs exportados da Extensão V1 e do PWA Mobile V2.

---

## 6. Design Detalhado — Fase 5: SlowCore Studio Android (Caminho C)

Especificação visual para as etapas **5A** e **5B** definidas em [`docs/plano-android-v2-5.md`](plano-android-v2-5.md), preservando a identidade **Dark Studio** já implementada em [`apps/android/app/src/main/res/values/colors.xml`](../apps/android/app/src/main/res/values/colors.xml) e [`themes.xml`](../apps/android/app/src/main/res/values/themes.xml) (`Theme.Material3.Dark.NoActionBar`).

### Tokens visuais oficiais no Android
| Token (`colors.xml` / conceito) | Cor | Uso |
| :--- | :---: | :--- |
| `studio_bg` | `#0E1016` | Fundo principal da janela, WebViews e corpo recolhido da Bolha (~92% opacidade na bolha). |
| `studio_card` | `#161A24` | Barra inferior (`BottomNavigationView`), cartões flutuantes, cabeçalhos e card expandido da Bolha. |
| `studio_border` | `#262B3A` | Bordas de `1dp` em cards, separadores e estado desligado da Bolha (`2dp` quando inativa). |
| `studio_violet` | `#8B5CF6` | Destaque principal, preset *Slowed* ativo, slider principal e borda ativa da Bolha. |
| `studio_violet_light` | `#A78BFA` | Textos de destaque suave, rótulo `Ativo` e faixa atual na fila. |
| `studio_cyan` | `#06B6D4` | Presets acelerados (*Nightcore* / *Sped Up*) e ações secundárias Web. |
| `studio_text` | `#F3F4F6` | Títulos e valores numéricos legíveis no escuro. |
| `studio_muted` | `#9CA3AF` | Rótulos auxiliares e itens inativos da barra inferior. |
| `studio_amber` *(semântico)* | `#F59E0B` | Avisos transparentes de DRM e aviso de limite de velocidade no modo Bolha. |
| `studio_emerald` *(semântico)* | `#10B981` | Estado conectado / player detectado com sucesso / proteção auditiva ativa. |

### Regras obrigatórias de ergonomia mobile
- **Alvos de toque:** mínimo **`48dp × 48dp`** em todos os botões, chips e interruptores nativos Kotlin (e mínimo **`44px`** nas interfaces WebView em `local-studio/` e `floatingOverlay.ts`).
- **Largura estreita (`360–430dp`):** zero rolagem horizontal; textos e badges devem quebrar linha ou truncar com `ellipsize` preservando os botões principais visíveis.
- **Estado nunca depende apenas de cor:** sempre exibir rótulo ou número visível (`Ativo`, `Desligado`, `0.85x`, `+4 dB`).
- **Cantos arredondados padrão:** `12dp` em chips/botões e `16dp` em cartões flutuantes.

### 6.1 Navegação Principal (4 Abas), Aba `Web / Links` e *Compartilhar → SlowCore* (Etapas 5A.1–5A.2)
> **Histórico.** As abas e a barra de links atuais estão na [seção 9](#9-padrão-final-do-app-no-celular-redesign-d1d6).

O `BottomNavigationView` passa a acomodar **4 abas** confortáveis (`labelVisibilityMode="labeled"`): **`Arquivo Local`**, **`YouTube`**, **`YT Music`** e **`Web / Links`**.

```text
+--------------------------------------+
| 🔗 Abrir Link / Player Web           |
| [ https://cole-um-link... ] [ Abrir ]|
| Atalhos: [SoundCloud]   [Bandcamp]   |
|--------------------------------------|
| (WebView com SoundCloud / Bandcamp / |
|  player HTML5 + gaveta lateral SC)   |
+--------------------------------------+
| [Local] [YouTube] [YT Music] [Web]   |
+--------------------------------------+
```

**Aviso ao compartilhar link de serviço com DRM (ex.: Spotify / Deezer / Apple Music via `ACTION_SEND`):**
```text
+--------------------------------------+
| ⚠ Spotify Web protegido por DRM      |
| Apps com DRM bloqueiam controle de   |
| velocidade por fora sem quebrar DRM. |
| • Use Arquivo Local para Slowed real |
| • Ou ligue a Bolha para Reverb + EQ  |
| [ Ligar Bolha (EQ) ] [ Arquivo Local]|
+--------------------------------------+
```

### 6.2 Fila Offline no `Arquivo Local` + Gaveta Mobile com Salvos (Etapa 5A.3)
Na aba **Arquivo Local** (`local-studio/`), abaixo da *waveform*, o player ganha fila local contínua sem perder os cards existentes (`Personalizado`, `CustomPresetsSection`):
```text
+--------------------------------------+
| Fila (3 faixas)      [ + Adicionar ] |
| [⏮ Anterior] [▶/⏸ Tocar] [⏭ Próxima] |
| ▶ 1. faixa-sintetica-1.wav  [0.85x]  |
|   2. faixa-sintetica-2.mp3           |
+--------------------------------------+
```
Na **gaveta lateral *Shadow DOM*** (`floatingOverlay.ts`), incluir bloco compacto **`Seus salvos`** acima de `Ajuste fino`, com pills `Todas`, `Slowed`, `Acelerados`, `Ambiente` e badge **`Ativo`** visível sem causar rolagem lateral em `360px`.

### 6.3 Bolha Flutuante estilo *Auto Clicker* (`FloatingBubbleService`, Etapas 5B.2 e 11.3)
- **Estado recolhido (bolha no canto da tela):** círculo **`52dp`** (`TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE`), fundo `#0E1016` (~92% opacidade), borda `2dp` (`#8B5CF6` quando efeito ligado; `#262B3A` quando desligado), exibindo `SC` em negrito + sub-rótulo `9sp` (`ON`/`OFF` no modo outros apps; ou a velocidade atual como `0.85x`/`1.28x` em `studio_violet_light`/`studio_cyan` quando quem toca é o SlowCore). Arrastável com encaixe magnético suave na borda esquerda ou direita.
- **Modo "SlowCore" (`bubble_panel_app.xml`, `288dp`, Etapa 11.3):** quando o próprio SlowCore está tocando (ou pausado com sessão ativa e nenhum outro app tocando), a Bolha mostra apenas o controle real do app sem aplicar `AudioEffect` nativo por cima (evitando efeito dobrado):
  - Cabeçalho `SlowCore · Nome da música` + resumo do efeito ativo (`Slowed + Reverb + Chuva · 0.85x`) + botão `[—]` (`48dp × 48dp`).
  - Grade em 2 colunas de **Velocidade** (`Normal`, `Slowed + Reverb`, `Super Slowed`, `Ultra Slowed`, `Daycore`, `Nightcore`, `Sped Up`) e **Ambiente (até 2)** vindos do `PresetCatalog`, com `✓` nos ativos e chips incompatíveis/limitados apagados (`alpha = 0.4`) mostrando o motivo em `studio_amber` ao toque (ou aviso de site limitado no Bandcamp).
- **Modo "Outros apps" (`bubble_panel.xml`, `288dp`):** estado expandido quando outro player (Spotify etc.) está tocando:

```text
+------------------------------------+
| SlowCore · Outros apps   [ Ativo ] |
| ● Detectado: YouTube / Mix global  |
+------------------------------------+
| [ Reverb Sala ]   [ Bass Boost ]   |
| [ Lo-Fi Vinil ]   [ Debaixo d'Água]|
| [ Rádio Antigo ]  [ Normal ]       |
+------------------------------------+
| Eco (Reverb)  [------●---]  45%    |
| Graves        [--------●-] +6 dB   |
+------------------------------------+
| ℹ Em outros apps: aplica Reverb e  |
| EQ. Velocidade só no player SlowCore |
| Modo Estúdio · tom ao vivo (beta)  |
| ● Ligado: tom +4,3 semitons…       |
| [Slowed ] [ Normal ] [Nightcore]   |
| [ −2,8  ] [   0    ] [  +4,3   ]   |
| [ Seguir a velocidade do app · 0,75× ] |
| [ Slowed de verdade · 0,85× (lento) ] |
| [           Desligar           ]   |
| Com velocidade de verdade:         |
| [ Slowed ] [ Nightcore ] [ Sped Up ] |
+------------------------------------+
| [ Minimizar ]     [ Fechar Bolha ] |
+------------------------------------+
```

- **Modo Estúdio (Etapa 5C.4.1):** seção abaixo do aviso de velocidade. Status em `12sp` (`studio_muted` desligado, `studio_emerald` ligado, `studio_amber` em recusa/bloqueio) com `accessibilityLiveRegion="polite"`; três chips de tom (`48dp`, nome em cima e semitons embaixo, saídos do catálogo oficial) e botão **Desligar** em `studio_amber`, visível só enquanto liga ou está ligado. Tocar num chip com o modo desligado recolhe o card e abre o pedido do Android (permissão de áudio na 1ª vez + aviso **Iniciar** a cada ligada); ligado, o chip só muda o tom. Abaixo, botão largo **Seguir a velocidade do app** (Etapa 5C.4.2): selecionado, mostra a velocidade lida (ex.: `· 0,75×`) e o status vira “seguindo a velocidade do app, 0,75× → tom −5,0 semitons”; tocar num chip fixo deixa de seguir. Depois, botão largo **Slowed de verdade · 0,85× (mais lento e grave)** (Etapa 5C.4.3), escondido se o catálogo não tiver o preset; sem o acesso “ver a música” mostra um *toast* explicando; ligado, o status avisa que o SlowCore guarda alguns segundos e pausa o app de vez em quando. Com o Modo Estúdio ligado (fora do Slowed de verdade), o status termina com “Atraso do som: ~0,25 s.”, atualizado a cada 1 s enquanto o card está aberto (Etapa 5C.4.4). Com o Modo Estúdio ligado, Reverb/Graves/EQ passam para o som do SlowCore. Notificação própria **Modo Estúdio ligado** com ação **Desligar**.

### 6.4 Card da Bolha no App (`SYSTEM_ALERT_WINDOW`) + Notificação (`MediaSessionCompat`)
- Antes de abrir `Settings.ACTION_MANAGE_OVERLAY_PERMISSION`, exibir card didático no app: *"Exibir sobre outros apps permite abrir a bolinha de Reverb e Graves por cima do YouTube ou Spotify sem sair da música."*
- Seção avançada recolhível (**Detecção avançada opcional via ADB / Shizuku**) para usuários que quiserem habilitar `DUMP` em aparelhos onde o player não anuncia sessão de áudio automaticamente.
- Notificação contínua do serviço de mídia / bolha: título curto (**SlowCore Studio** + faixa/efeito ativo), ação rápida **Play/Pause** (no player interno `MediaSessionCompat`) e **Parar / Fechar Bolha**.

---

## 7. Bloco "Repetir" (Fase 10)

O foco do SlowCore são os presets (Slowed, Nightcore, Sped Up…), então o "Repetir" ocupa **uma linha só**. Aparece no **popup do PC** (abaixo dos presets rápidos, só em aba de vídeo), na **gaveta do YouTube** no celular e no app, e no **Arquivo Local** (abaixo de Tocar / Comparar A/B).

```text
Fechado (padrão):
[🔂 Repetir música ]  [⏱ Trecho          ▾]
[   Desligado      ]  [   0:10–0:30 · ligado ]

Aberto (toque em "Trecho"):
[ ⚑ Marcar início ] [ ⚑ Marcar fim ]
Início [ 0:10 ]      Fim [ 0:30 ]
[ 🔁 Repetir trecho: Ligado ] [ ✕ Limpar ]
```

- **Nomes:** "Repetir música" e "Trecho" / "Repetir trecho", sempre com o estado em texto (Ligado / Desligado). Nunca "A-B", para não confundir com **Comparar A/B**.
- **Repetir música:** um toque liga e desliga. Ligado com o vídeo já acabado (ou a menos de 1 s do fim), recomeça na hora.
- **Trecho:** fechado, mostra "Escolher" ou o trecho marcado ("0:10–0:30 · ligado"); fica âmbar quando o trecho está repetindo, para a pessoa saber sem abrir. O toque abre e fecha as opções (`aria-expanded`).
- **Cores:** ligado em âmbar (`border-amber-400`, fundo `amber-500/15`), como o "Comparar A/B" e o "Lembrar música"; desligado no cartão padrão. Os exemplos `0:00` / `0:30` dos campos vazios ficam apagados.
- **Toque:** botões e campos com pelo menos 44 px; os campos aceitam `1:05`, `65` ou `1:05,5` e voltam ao valor de antes se o texto não for um tempo.
- **Marcar fim** já liga o trecho; digitar não liga sozinho. "Repetir trecho" e "Limpar" ficam desativados sem trecho marcado; sem vídeo tocando, os botões ficam desativados com a dica "Dê play na música para poder repetir."
- **Forma de onda (Arquivo Local):** o trecho aparece como faixa âmbar com bordas nas marcas de início e fim (tracejada e cinza quando desligado) e a legenda "Trecho: 00:05 – 00:09 (repetindo)".
- **Notificação do app Android:** terceiro botão **Repetir: ligado / desligado** (ícone `repeat_one` cheio quando ligado, `repeat` apagado quando desligado), também na visão compacta e na tela de bloqueio.

---

## 8. Aba Playlists e atalho pós-download (Fase 12)

> A barra de 5 abas abaixo foi trocada pelas 4 abas do redesign. Ver a [seção 9](#9-padrão-final-do-app-no-celular-redesign-d1d6).

- **Barra inferior com 5 abas (`Arquivo Local`, `Playlists`, `YouTube`, `YT Music`, `Web / Links`):** `Arquivo Local` e `Playlists` compartilham a mesma tela do estúdio no `localWebView`, trocando apenas a visualização (`studio` ↔ `playlists`) para nunca parar a música nem reiniciar o motor Web Audio. No `Arquivo Local`, fica um cartão compacto de atalho (**Suas Playlists Offline · Abrir Playlists**).
- **Tela inicial de Playlists:** caixa de download por link (com atualização do motor e status YouTube Premium 256 kbps), campo de busca sem diferenciar acentos/maiúsculas por faixa ou canal e grade em 2 colunas:
  - **Todas as músicas** (todas as faixas guardadas no aparelho) e **Favoritas** (fixa, rosa `#EC4899`, não pode ser apagada).
  - **Playlists personalizadas:** cor da paleta, capa automática em mosaico 2×2 ou capa de uma faixa escolhida, selo de efeito próprio e botões de tocar/editar.
- **Dentro da playlist:** botões **Tocar** (em ordem) e **Aleatório** (embaralhamento sem repetição até o fim da lista; desligar restaura a ordem original sem pausar a música atual), **Adicionar músicas** em lote com busca, modo **Organizar** com setas para reordenar, coração de **Favoritas** por faixa, busca interna e seletor **Efeito da playlist** (presets oficiais com até 2 ambientes ou personalizado salvo).
- **Mini tocador fixo no rodapé:** mostra capa, faixa tocando, efeito ativo, botão de aleatório (quando a fila tem mais de uma faixa), pausar/tocar e próxima; tocar na faixa retorna direto aos efeitos do estúdio.
- **Atalho pós-download ("Adicionar a uma playlist"):** ao terminar o download na aba **Playlists** ou na gaveta do YouTube/YT Music, aparece o botão **Adicionar a uma playlist**, abrindo uma janela nativa do app Android com caixas de seleção das playlists existentes e opção de criar uma nova playlist na hora — sem expor leitura ou gravação de playlists para páginas externas.
- **Importar arquivos do celular ("Adicionar do celular"):** botão na tela inicial de **Playlists** e dentro de cada playlist aberta que chama o seletor nativo de áudio do Android (`ACTION_OPEN_DOCUMENT`, sem pedir permissão de armazenamento nem varrer pastas), copia os arquivos escolhidos, extrai título, artista, duração e capa embutida via `MediaMetadataRetriever` e evita duplicatas comparando o hash do conteúdo.

---

## 9. Padrão final do app no celular (redesign D1–D6)

Fechado na D6.3 (2026-12-15). O histórico das etapas está em [`plano-redesign-mobile.md`](plano-redesign-mobile.md). Qualquer tela nova segue este padrão.

### 9.1 Abas de baixo
**Player · Playlists · Estúdio · Online.** As três primeiras usam a mesma página do app, então trocar de aba nunca pausa a música. Player é para ouvir (barra `Letra / Fila / Mais`), Estúdio é para mexer no som (`Presets / Ajuste / Exportar`), e Online abre os sites.

### 9.2 Barra da aba Online
```text
Aberta:
[YouTube✓] [YT Music] [SoundCloud] [Bandcamp] [Colar link]  [˄]
Colar link tocado (o campo só aparece aqui):
[ https://...                                  ] [ Abrir ]
Escondida (faixa fina de 30dp, um toque traz de volta):
                 YouTube ˅
```
- Uma linha só, que desliza para o lado. Não quebra linha nem com a fonte do sistema em 1,35.
- O botão marcado é o site aberto agora (`OnlineBarChip.activeFor`): domínio exato ou subdomínio, então `fakesoundcloud.com` não conta.
- Esconder fecha também o campo de endereço. O app lembra a escolha (`online_bar_collapsed`) mesmo depois de ser fechado.
- SoundCloud e Bandcamp voltam para a última página do mesmo site, ou abrem a página inicial.

### 9.3 Telas vazias (`EmptyState.tsx`)
Toda tela ou lista vazia diz o que falta e oferece o botão que resolve. Nunca deixar só uma frase.
- **`variant="screen"`** (tela inteira): ícone em caixa violeta `16×16`, título, uma frase e botões grandes (`min-h 48px`, o principal em violeta).
- **`variant="list"`** (dentro de uma seção): caixa de borda tracejada, frase curta e botões menores (`min-h 40px`), ou nenhum botão.
- Exemplos: "Esta playlist está vazia" → **Adicionar músicas** / **Do celular**; "Nenhuma música no celular ainda" → **Baixar por link** / **Adicionar do celular**; Player sem música → **Abrir Playlists** / **Escolher do celular**.
- Não repetir um botão que já está no cabeçalho da seção (ex.: "Atualizar lançamentos").

### 9.4 Janelas que sobem de baixo (`BottomSheet.tsx`)
- Formulários e listas de escolha abrem de baixo, perto do dedo: nova/editar playlist, escolher músicas, backup e ações da música.
- Fundo escurecido (`bg-black/60`), cantos de cima `rounded-t-3xl`, alça cinza no topo, altura máxima de `88vh` com rolagem só dentro da janela.
- Fecha ao tocar fora, no `Esc` ou no `✕`. Tocar dentro não fecha. Tem `role="dialog"`, `aria-modal` e um nome.
- O conteúdo não leva borda nem cartão próprio: a janela já é o cartão.

### 9.5 Janelas do Android
`MaterialAlertDialogBuilder` com `ThemeOverlay.SlowCore.Dialog`: fundo `studio_card`, cantos de `20dp`, texto `studio_text` / `studio_muted`, botões em `studio_violet_light`. O véu de elevação do Material 3 fica desligado (`elevationOverlayEnabled=false`), porque deixava o fundo arroxeado.

### 9.6 Bolhas e gaveta
Padrão "Abas" da D5: cabeçalho `SlowCore` com o estado em texto (`Ativo` / `Desligado`) e abas **Efeitos / Mais** nas bolhas nativas, ou **Efeitos / Ações** na gaveta do YouTube. Detalhes nas seções 6.3 e 6.4.

### 9.7 Textos (D6.1)
- Português do dia a dia, curto, sem termo técnico na tela: "Abafar agudos" em vez de Low-Pass, "Tipo de eco" em vez de Reverb, "arquivo" em vez de JSON, "Ouvindo: original / com efeito" em vez de A/B.
- Palavras de toque, não de mouse ("toque", nunca "clique").
- Detalhe técnico só sob demanda (ícone `?`) e nunca cortado: se não couber, a frase fica mais curta.

### 9.8 Checagem de cada tela nova
- Alvos de toque de 48dp no nativo e 44px na web. Sem rolagem para o lado em 360dp, também com a fonte em 1,35.
- Estado sempre em texto, não só em cor.
- Conferir no celular: trocar as 4 abas com música tocando, abrir e fechar a Bolha, fechar o app à força e reabrir, `logcat` sem `FATAL EXCEPTION`, `ANR` ou `StrictMode`.

## 10. Visuais do Player no app nativo

Os visuais com história (Mundo da Música, Mergulho, Desenhista e O Intérprete) ficam atrás do Player e contam algo enquanto a música toca.

### 10.1 A escada das velocidades
O clima muda com a velocidade, e a ordem importa:

| Velocidade | Clima |
|---|---|
| Normal | O meio-termo |
| Slowed | Profundeza e solidão. É o charme do app: pouca coisa na tela, pouca luz |
| Super Slowed | **Mais** sombrio que o Slowed |
| Ultra Slowed | O espaço |
| Daycore | Máquinas antigas, industrial, com o clima do Slowed |
| Sped Up e Nightcore | Vivos e coloridos |

- Cada um dos 12 ambientes muda a cena de verdade, não só um enfeite por cima, e soma com a velocidade.
- Ao somar coisas novas, não perder a essência que já existia.

### 10.2 Movimento
- **Pesado e lento** onde a cena pede (água, balanço): uns 10 s para cruzar a tela em 1x, divididos pela velocidade do efeito.
- **Acompanha a música:** pouco nas partes calmas, muito nas fortes. Antes de um ápice a cena prende o ar; na hora, explode. Intensidade sempre igual parece defeito.
- Trocas de efeito e de ambiente são graduais, sem corte.
- Um personagem tem um jeito só por música. No Intérprete, corpo neutro, sem roupa nem rosto inventados.

### 10.3 Leitura e limites
- O nome da música, a onda e os botões vêm antes do desenho. O que precisa ser visto no chão fica na faixa livre entre o nome e a onda.
- 60 quadros por segundo no moto g05 enquanto toca e zero de processador com a música pausada.
- Com "Remover animações" ligado no Android, a cena aparece parada e completa.
