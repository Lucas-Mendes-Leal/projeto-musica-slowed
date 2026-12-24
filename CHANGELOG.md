# Changelog — SlowCore Studio

Todas as entregas notáveis por marco do roadmap ([`docs/plano.md`](docs/plano.md)).

---

## [Unreleased]

### Alterado
- **Arrastar na barra de picos do Player:** dá para arrastar o dedo na barra para voltar ou avançar a música. O tempo acompanha o dedo e a música só pula ao soltar; encostar no canto esquerdo volta para 0:00. Rolar a tela começando em cima da barra não muda a música.
- **Letra do Player mais destacada:** sai o título "Letra"; a frase atual fica grande, em negrito, com brilho suave, e entra com uma animação curta quando muda. A próxima frase fica menor e apagada embaixo.

### Adicionado
- **SlowCore Nativo (Fase 18):** app Android novo, em Kotlin + Compose com motor de som próprio em C++. Instala ao lado do app atual, que continua igual. Ainda sem versão lançada:
  - **Som:** todos os presets, ambientes, modo Automático, limitador, volume igual entre as músicas, passagem suave e exportar WAV, comparados por medida com o motor da extensão. Com a tela apagada, faz 38% do trabalho do app atual.
  - **Telas:** Player, Playlists, Estúdio, Letra, Descobrir (histórico, retrospectiva, lançamentos, rádios e backup), Online (YouTube, YT Music, SoundCloud e Bandcamp) e Bolha.
  - **Mudança de app:** traz do app atual as músicas, playlists, letras, histórico e presets salvos, sem mexer nele.
  - **Visuais do Player:** oito fundos animados, vinil girando, fita VHS e modo palco.
  - **Visuais com história:** Mundo da Música, Mergulho, Desenhista e O Intérprete, que acompanham a música; os três primeiros mudam de cena com as 7 velocidades e os 12 ambientes. E o Morador, um bichinho que vive no Player.
  - **Inclinar o celular** leva o mergulhador e o desenhista de um lado ao outro.

### Corrigido
- **CI do Android voltou a passar:** um caractere invisível (BOM) escrito no código da busca de letra do KuGou fazia o lint falhar desde a Fase 15.5.
- **Proteção contra estouro de verdade (pendência 18.P1):** o limitador do fim da cadeia deixava o som passar do máximo em muitas misturas, até +1,9 dBFS, o que o celular corta como distorção. Ele era um compressor que somava ganho por conta própria e não segurava picos rápidos. Agora, no app e na extensão: o compressor começa a segurar em −4 dBFS, com força máxima, sem o ganho extra; depois dele vem uma trava fixa, que deixa o som abaixo de −3 dBFS passar idêntico, arredonda suave acima disso e nunca passa de −1,5 dBFS. Na soma do crossfade do Arquivo Local, uma segunda trava só age quando as duas faixas juntas passam do ponto. Conferido com o motor rodando no Chrome em 1.166 renderizações, inclusive com música 12 dB alta demais.

---

## [v0.24.0-letras] — Letra gerada pela IA do PC, também pelo celular (Fase 15.4)

### Adicionado
- **Estúdio do PC gera letra com IA (Fase 15.4.1):** nova função no backend do Estúdio que, na GPU, separa a voz e gera a letra com tempo. Se a música já tem letra sem tempo (do YouTube Music ou do Letras), a IA só marca quando cada linha é cantada, mantendo o texto exato; se não tem letra nenhuma, a IA escuta e escreve (pode errar algumas palavras). Numa música de 5 minutos, sincronizar levou 28 s e transcrever 43 s numa RTX 3060. O modelo de IA (faster-whisper `large-v3`, ~3 GB) é baixado uma vez e depois tudo roda offline. O uso pelo celular vem na próxima etapa.
- **Celular gera letra com a IA do PC (Fase 15.4.2):** na aba Letra do app, o botão **Gerar com IA no PC** (ou **Sincronizar com IA no PC**, quando a música já tem letra sem tempo) envia a música da playlist para o Estúdio no PC pela rede de casa e recebe a letra com tempo, marcada "Gerada por IA no PC (pode ter erros)" ou "Sincronizada por IA no PC (pode ter erros)". No PC, ligue a ponte com `python start_app.py --ponte-celular` (ou `python -m app.lan_bridge` no backend): ela mostra um código de 6 números, que você digita no celular uma vez só. A ponte é separada do Estúdio, só aceita endereços da rede de casa, só gera letra e só atende celulares pareados (a chave fica guardada no PC apenas como hash). O celular acha o PC sozinho no mesmo Wi-Fi; se não achar, dá para digitar o endereço.

---

## [v0.23.0-kugou-letras] — Letra com tempo do KuGou e botão "Procurar no Letras" (Fases 15.5 e 15.6)

### Adicionado
- **Letra com tempo do KuGou (Fase 15.5):** a busca em cadeia agora também consulta o KuGou (grátis, sem login), que tem letra sincronizada de muitas músicas internacionais e de algumas brasileiras. Ele entra logo depois do LRCLIB e só quando o LRCLIB não trouxe letra com tempo, e só aceita uma versão da música com duração parecida, para a letra não sair fora de sincronia. Como o KuGou troca palavrões por `*`, letra censurada fica abaixo da letra exata do YouTube Music.
- **Botão "Procurar no Letras" (Fase 15.6):** em "Buscar letra" / "Não é esta" há um botão que abre a busca do Letras.mus.br, que tem a maioria das músicas brasileiras. No celular, o site abre numa tela de navegador dentro do app: você toca na música certa e depois em **Usar esta letra**, e o app guarda o texto da página que você está vendo (sem tempo). No PC, o site abre numa aba nova e você cola a letra em "Colar / editar". Nada é copiado escondido: o Letras não oferece acesso para programas.

### Corrigido
- **Tela do Letras no celular:** a página para celular do Letras.mus.br guarda a letra em outro lugar e o app dizia "Não achei a letra nesta página"; agora acha. A barra de cima da tela também ficava atrás da barra de status do Android 15 e não respondia ao toque.

---

## [v0.22.0-fontes-de-letra] — Letra em muito mais músicas (Fases 15.2 e 15.3)

### Adicionado
- **Letra em muito mais músicas (Fase 15.2–15.3):** quando a música veio do YouTube, o app procura a letra em várias fontes, em cadeia: o banco LRCLIB (agora também com o nome e o artista limpos tirados do YouTube Music e a duração da faixa), a letra do YouTube Music (texto exato, sem tempo) e, por último, a legenda automática do vídeo (com tempo, mas aproximada). Num teste com 16 músicas brasileiras, várias pouco conhecidas, a letra passou de 4 para 16 músicas. A aba Letra mostra de onde a letra veio e, em "Não é esta", lista as outras fontes encontradas. A busca na legenda automática pode levar até 30 s e não se repete por algumas horas quando o vídeo não tem legenda.

---

## [v0.21.0-letra-no-player] — Letra no Player e letra que acompanha a música (Fase 16)

### Adicionado
- **Letra no Player (Fase 16.1):** no celular, a linha da letra que está tocando aparece logo acima da barra Letra / Fila / Mais, com a próxima linha mais apagada embaixo. Tocar nela abre a aba Letra. Respeita o ajuste de atraso e de duração já salvo para a música e some quando a letra não tem tempo marcado. A letra agora é carregada uma vez só ao abrir a música e serve aos dois lugares.
- **Letra acompanha a música (Fase 16.2):** a aba Letra ganhou o botão **Acompanhar**, ligado ao abrir, que mantém a linha atual no meio da caixa com rolagem suave, sem mexer no resto da tela. Ao rolar a letra com o dedo ou a roda do mouse, ele desliga sozinho para você ler com calma; tocar nele de novo volta para a linha atual.

### Corrigido
- **App Android: "Preparando download" demorava muito:** no celular, o baixador passava cerca de 1 min 30 s resolvendo um desafio em JavaScript do YouTube antes de começar a baixar. Agora ele tenta primeiro um modo do YouTube que não exige esse desafio. Num aparelho de entrada, o download completo de um vídeo de teste caiu de mais de 100 s para cerca de 25 s, com o mesmo áudio Opus e a legenda junto. Se esse modo falhar (vídeo com restrição de idade ou de região, por exemplo), o app volta sozinho ao jeito antigo: com a conta do YouTube, se ela estiver ligada, e depois sem ela. O botão também mostra a fase real ("Buscando o áudio no YouTube...", "Tentando outro jeito...") em vez de um "Preparando download..." parado.
- **Letra vinda da legenda do vídeo com frases repetidas:** legendas estilo karaokê (um pedaço por palavra acesa, com espaços invisíveis) e legendas automáticas "rolantes" (cada pedaço repete a linha anterior) faziam a mesma frase aparecer de 6 a 30 vezes seguidas. A conversão agora junta esses pedaços e mantém os refrões que voltam mais tarde na música. Letras desse tipo que já estavam salvas são consertadas ao abrir, sem precisar baixar de novo.
- **Extensão do PC — "Repetir" sumia no popup:** depois de atualizar ou recarregar a extensão, a aba do YouTube que já estava aberta aparecia como "Aba fora do YouTube" e o bloco Repetir (Repetir música + Trecho) não aparecia até apertar F5. Agora o popup reconecta a página sozinho e o bloco volta a aparecer, logo abaixo dos presets rápidos, numa aba de vídeo do YouTube ou YouTube Music.

---

## [v0.20.0-redesign-mobile] — Redesign do app no celular (D1–D6) e Backup local (C1–C4)

### Adicionado
- **Backup local completo (Pendência C):** botão **Backup** na aba Playlists salva num arquivo as playlists, o histórico, as letras guardadas, as rádios e os presets salvos (sem áudios e sem dados de login). Restaurar junta com o que já existe, sem duplicar, ou troca tudo. O arquivo pode ir para Downloads ou ser compartilhado.
- **4 abas no celular (D1):** Player, Playlists, Estúdio e Online, com a Bolha a um toque no topo. Mini tocador fixo com barra de progresso fina.
- **Player e Estúdio separados (D2):** o Player é para ouvir (barra Letra / Fila / Mais); o Estúdio é para mexer no som (Presets / Ajuste / Exportar). "Salvar preset" corrigido.
- **Aba Playlists nova (D3–D4):** topo com Playlists / Descobrir / Baixar, menu +, modo Capas, capa grande dentro da playlist e menu de ações por música (Favoritar, Rádio, Fila, Salvar em Downloads, Tirar ou Excluir).
- **Bolhas no mesmo padrão (D5):** bolhas do Android com abas Efeitos / Mais e gaveta do YouTube com abas Efeitos / Ações.

### Alterado
- **Textos mais simples no app (D6.1):** saem termos técnicos e nomes antigos. Exemplos: "Low-Pass" vira "Abafar agudos", "Reverb" vira "Tipo de eco", "Comparar A/B" vira "Ouvindo: original / com efeito", "JSON" vira "arquivo", "motor/extrator" vira "baixador", "Minha Playlist" vira "Baixar música". O título "SlowCore · Outros apps" da Bolha não aparece mais cortado. Os textos do Estúdio mudam também na extensão do PC.
- **Aba Online mais limpa (D6.2):** os sites ficam numa linha só (YouTube, YT Music, SoundCloud, Bandcamp e Colar link). O campo de endereço só aparece ao tocar em "Colar link". A setinha esconde a barra numa faixa fina com o nome do site, e um toque traz de volta; o app lembra a escolha.
- **Telas vazias com saída (D6.2):** playlist vazia, nenhuma música no celular, Player e Estúdio sem música, Descobrir e seletor seguem o mesmo padrão: ícone, título, uma frase e o botão que resolve.
- **Janelas que sobem de baixo (D6.2):** nova playlist, editar playlist, escolher músicas e backup abrem de baixo, perto do dedo, e fecham ao tocar fora. As janelas do Android (link recebido, adicionar a playlist, permissão da Bolha) usam as cores escuras do app.

### Corrigido
- **Ambiente sem velocidade na Bolha da música do app:** com a Bolha aberta e o app minimizado, dá para ouvir só 1 ambiente, 2 ambientes sem velocidade, só a velocidade ou velocidade com 1 ou 2 ambientes. Normal com ambiente fica só com o ambiente, e escolher uma velocidade mantém os ambientes. Vale também para o SoundCloud.
- **Efeito da playlist só com ambientes:** o seletor de efeito de dentro da playlist aceita 1 ou 2 ambientes sem velocidade, e a playlist toca com essa mistura.

---

## [v0.18.0-som-e-praticidade] — Fase 14: Som e praticidade (14.1–14.7)

### Adicionado
- **Sem silêncio entre faixas e transição suave (Etapa 14.1):** pré-carregamento da próxima música ~30 s antes do término com cache local de análise (`BPM`, espectro, forma de onda e volume), descarte seguro ao alterar a fila e transição suave opcional de `2–12 s` protegida por um *limiter* único na saída (`localPlayer.ts`).
- **Mesmo volume em todas (Etapa 14.2):** normalização pré-efeito para `-14 LUFS` descartando silêncios na medição (teto de `+6 dB` e *limiter* final), ligada por padrão com controle para desligar sem pausar.
- **Continuar de onde parou e tela inicial inteligente (Etapa 14.3):** abertura automática em **Playlists** quando há faixas salvas (ou **Arquivo Local** se vazia) e retomada pausada da fila, posição, aleatório, repetição e efeito via `PlaybackResumeStore.kt`, sem misturar arquivos avulsos.
- **Timer para dormir (Etapa 14.4):** contagem regressiva nativa em `MediaPlaybackService.kt` (`15`, `30`, `60 min`, personalizado ou *Fim desta música*) com *fade-out* gradual de `20 s` (também no SoundCloud) e atalho rápido na Bolha Flutuante.
- **Letra da música em camadas (Etapa 14.5):** prioridade *offline-first* (cache no aparelho, tags embutidas, importação `.lrc`/edição manual e legendas sincronizadas de downloads no `yt-dlp`) + provedor online plugável (`https://lrclib.net` padrão a `1 req/s`, envio apenas de título/artista com busca ao baixar desligada por padrão), acompanhamento automático na velocidade *Slowed*/*Nightcore*, salto ao tocar na linha e ajuste de atraso (`±0,5 s`).
- **Retrospectiva do mês offline (Etapa 14.6):** registro diário/mensal de segundos reais (corrigido por `0,5x–2,0x`, ignorando *seeks* e *loops*) e efeito utilizado em `PlayHistoryStore.kt` (`monthly_history.json` a partir da data inicial do histórico), painel na aba **Descobrir → Retrospectiva** com cartão vetorial `<canvas>` (`1080×1350`) pronto para salvar na Galeria e compartilhar via `FileProvider`.

### Corrigido e conferido no moto g05
- **Busca real de letras em vídeos do YouTube:** removidos créditos `feat.`/`ft.` com fallback sem artista quando o canal difere (`06246f2`) e ampliado o buffer do provedor nativo para `2 MB` após respostas válidas do LRCLIB excederem `512 KB` (`4711ff9`).
- **Conferência ponta a ponta em aparelho real (`moto g05`, Android 15):** retomada pós-reinício, normalização de volume, timer para dormir, letra sincronizada em *Slowed* + cache offline, contagem de segundos sem inflar em *seek*, exportação PNG na Galeria e compartilhamento via `FileProvider` aprovados com `0` exceções fatais.
- **Documentação e versões:** criado [ADR 011](docs/decisoes/011-som-continuo-volume-retomada-timer-letras-e-retrospectiva.md); extensão `0.13.0`; app Android `versionCode = 22` / `versionName = "0.18.0"`.

---

## [v0.17.0-descobrir] — Fase 13: Recomendações para quem ouve offline (13.1–13.5)

### Adicionado
- **Rádio desta música (Etapa 13.1):** botão de rádio em cada faixa, nos resultados de busca, no mini tocador e no player do **Arquivo Local**, abrindo fila do YouTube Music (`list=RDAMVM<videoId>`) ou busca automática para arquivos sem `videoId` já com o preset e os ambientes ativos.
- **Histórico no aparelho e `Ouvir de novo` (Etapa 13.2):** contagem 100% local após 30 s ativos (ou metade da duração em faixas < 60 s, ignorando pausas e *seeks*) em `PlayHistoryStore.kt` + seção **Descobrir · Ouvir de novo** para faixas paradas há 14+ dias e faixas nunca tocadas, com data offline e botão **Limpar histórico**.
- **`Lançamentos` via RSS dos canais (Etapa 13.3):** armazenamento de `channelId` nos downloads e preenchimento gradual de faixas antigas (1 por ciclo, sem baixar o áudio de novo), leitura RSS no máximo a cada 12 h apenas com rede, filtro contra *Shorts* e faixas já baixadas, parser XML protegido contra XXE e cache offline (`ChannelReleasesStore.kt`).
- **`Guardar esta rádio` no YouTube Music — Plano B offline (Etapa 13.4):** como o teste empírico de cobertura (20 artistas variados) atingiu apenas **3/20** no MusicBrainz (`503 search-shed`) e os endpoints de gravações/lookup do ListenBrainz passaram a responder **HTTP 401**, a gaveta do **YouTube Music** ganhou o botão **Guardar esta rádio** para salvar até 12 filas (50 faixas cada) no aparelho (`SavedRadioStore.kt`) e consultá-las sem internet em **Descobrir · Rádios guardadas**, sem enviar dados a serviços externos.
- **Documentação e versões:** criado [ADR 010](docs/decisoes/010-descoberta-offline-radio-rss-e-filas-guardadas.md); extensão `0.12.0`; app Android `versionCode = 21` / `versionName = "0.17.0"`.

---

## [v0.16.1-arquivos-celular] — Etapa 12.6: Importar arquivos de áudio do celular

### Adicionado
- **Botão "Adicionar do celular" na aba `Playlists`:** disponível na tela inicial de **Playlists Offline** e dentro de qualquer playlist aberta, abrindo o seletor nativo de áudio do Android (`ACTION_OPEN_DOCUMENT` múltiplo) sem pedir permissão de armazenamento e sem varrer pastas do usuário.
- **Leitura local de metadados e deduplicação:** copia o arquivo escolhido para o armazenamento interno do app, lê título, artista, duração, taxa de bits e capa embutida com `MediaMetadataRetriever`, permite cadastrar faixas sem `videoId` e identifica arquivos repetidos pelo hash SHA-256 do conteúdo (`LocalDeviceTrackImporter`).
- **Conferência em aparelho real (`moto g05`, Android 15):** instalação sobre versão anterior mantendo todas as músicas salvas, 5 abas inferiores legíveis, alternância entre Estúdio e Playlists sem pausar a reprodução, playlists com efeitos diferentes (`Slowed + Reverb + Chuva` e `Nightcore`), troca de faixa com tela apagada e persistência após fechar e reabrir o app.
- **Versões:** extensão `0.11.1`; app Android `versionCode = 20` / `versionName = "0.16.1"`.

---

## [v0.16.0-playlists] — Fase 12: Várias playlists em aba própria (12.1–12.5)

### Adicionado
- **Aba dedicada `Playlists` no app Android:** 5ª aba na barra inferior dividindo a mesma sessão de áudio com o **Arquivo Local**, mantendo a música tocando ao alternar entre efeitos e playlists (`PlaylistsShortcutCard`, `PlaylistsView`, `PlaylistMiniPlayer`).
- **Coleções offline personalizadas:** cards de **Todas as músicas**, **Favoritas** (fixa, não excluível) e playlists criadas pelo usuário com nome (até 60 letras), cor, capa automática em grade 2×2 ou capa escolhida de uma faixa, sem duplicar os arquivos de áudio.
- **Controles completos dentro da playlist:** tocar em ordem ou **Aleatório** sem repetir até acabar a fila (e restaurar a ordem original sem pausa ao desligar), adicionar várias faixas de uma vez (`PlaylistTrackPickerModal`), reordenar manualmente (`Organizar`), favoritar com coração, busca sem acentos/maiúsculas por faixa e canal, e escolher **Efeito da playlist** (presets oficiais com até 2 ambientes ou personalizado salvo).
- **Atalho pós-download ("Adicionar a uma playlist"):** ao concluir um download na aba **Playlists** ou na gaveta do YouTube/YT Music, exibe o botão para abrir a janela nativa do app e marcar em quais playlists a música entra (ou criar uma playlist nova na hora).

### Corrigido e protegido
- **Listas protegidas contra corrupção:** escrita atômica com cópia de backup `.bak` (`SafeJsonFile`) para `playlist.json` e `playlists.json`.
- **Isolamento de segurança WebView:** criação, edição, ordenação e exclusão de playlists aceitam chamadas apenas de `SOURCE_LOCAL`; as abas web externas só podem pedir a abertura da janela nativa para faixas já baixadas, sem acesso para ler ou alterar coleções.
- **Versões:** extensão `0.11.0`; app Android `versionCode = 19` / `versionName = "0.16.0"`. Pacote de presets e Estúdio do PC permanecem em `0.6.0`.

---

## [v0.15.0-bolha-slowcore] — Fase 11: Bolha controla o próprio SlowCore

### Adicionado
- **Painel SlowCore na Bolha Flutuante:** quando o próprio SlowCore está tocando (ou pausado sem outro player ativo), a Bolha passa a mostrar os presets de **Velocidade** (`Normal` até `Sped Up`) e **Ambiente (até 2)** em 2 colunas, com `✓` nos ativos e motivo visível ao tocar em combinações bloqueadas ou no **Bandcamp** (onde apenas velocidade e tom funcionam). Quando outro app toca (Spotify etc.), o painel clássico de outros apps continua igual.
- **Velocidade na bolha recolhida:** no modo SlowCore, a bolinha exibe a velocidade real da faixa (ex.: `0.85x`, `1.28x`) em vez de apenas `ON`/`OFF`.
- **Aparecer sozinha ao sair do app (opcional):** nova chave **"Mostrar a Bolha ao sair do app com música"** no card **Bolha Flutuante** da aba Arquivo Local (desligada por padrão). Quando ligada e com música tocando fora do YouTube/YT Music, a Bolha abre sozinha ao minimizar o app e fecha automaticamente ao voltar ou quando a música termina (sem fechar bolhas abertas manualmente).

### Corrigido e protegido
- **Sem efeito dobrado:** no modo SlowCore, a Bolha desliga o motor nativo de efeitos (`AudioEffect`) e o loop de chuva nativo, evitando duplicar reverb ou graves mesmo com o *mix global* ligado.
- **Comandos seguros:** a comunicação Android → página (`setPreset`, `toggleAmbience`, `notifyEffectState`) aceita apenas IDs oficiais do catálogo e troca o efeito sem pausar a música.
- **Qualidade e versões:** conferido em testes unitários (TS + JUnit) e no moto g05 (Android 15) com troca ao vivo de `Slowed` → `Nightcore + Chuva` → `Slowed + Reverb + Chuva` sem pausa. Extensão `0.10.0`; app Android `versionCode = 18` / `versionName = "0.15.0"`.

---

## [v0.14.3-audio-premium] — Áudio Opus, YouTube Premium 256 kbps e aviso ao sair do app (v0.14.1–v0.14.3)

### Corrigido
- **Nomes com acento no Estúdio do PC:** no Windows, título, artista e álbum com acento saíam embaralhados ao ler os dados do arquivo. A saída do FFmpeg agora é lida sempre em UTF-8.

### Melhorado
- **Prioridade em Opus nativo + suporte a YouTube Premium 256 kbps (`v0.14.3`):**
  - Downloads da **Minha Playlist** passam a priorizar **Opus** nativo sem reconversão (`--audio-format best`, ~160 kbps · 48 kHz no gratuito) e, quando o usuário estiver logado na aba YouTube com conta Premium (`YouTubeCookieExporter`), exportam os cookies da sessão temporariamente para tentar os fluxos **256 kbps** (`itag 774` Opus / `141` M4A), com fallback automático para o modo anônimo caso a sessão falhe.
  - Card **Minha Playlist** exibe o status da conta YouTube (`Entrar no YouTube` / alternar `Usar conta nos downloads`) e destaca faixas `>= 200 kbps` com `★`.
  - App Android `versionCode = 17` / `versionName = "0.14.3"`.
- **Qualidade de áudio M4A (`MP4` só áudio) na Minha Playlist (`v0.14.1`):**
  - Seleção de formato prioriza fluxos AAC/M4A de maior taxa (`bestaudio[ext=m4a][abr>=128]/bestaudio[acodec^=mp4a][abr>=128]/bestaudio/best`, ordenando por `-S abr,asr`) e usa `--audio-quality 256K` caso seja necessário converter de Opus/WebM para `.m4a`.
  - Cada item da **Minha Playlist** passa a exibir o formato (`M4A`) e a taxa de bits real em `kbps` junto à duração e tamanho.
  - App Android `versionCode = 15` / `versionName = "0.14.1"`.
- **Aviso ao sair do app com o YouTube tocando (`v0.14.2`):** "O YouTube para ao sair do app. Para ouvir minimizado, use o SoundCloud." Aparece só nas 3 primeiras vezes e não aparece com a música pausada nem em outros sites.
  - Ao sair do app com o YouTube tocando, a notificação passava a mentir: continuava em "tocando" com o vídeo parado. Agora mostra pausado.
  - App Android `versionCode = 16` / `versionName = "0.14.2"`.

---

## [v0.14.0-soundcloud] — Efeitos no SoundCloud e Bandcamp sem ficar mudo

### Adicionado
- **Todos os presets funcionam no SoundCloud** dentro do app Android, com a música tocando também com o app minimizado e a tela apagada. O site já liga o tocador ao som dele; um gancho carregado antes da página (`siteMediaHook.ts`) abre um encaixe no meio dessa ligação, sem quebrar o site.
- **Próxima faixa do SoundCloud com a tela apagada:** o serviço de música agora espera 20 s no fim de cada faixa em vez de fechar, e abrir o app renova a permissão de som dele (exigência do Android 15).
- Aviso na gaveta e no popup quando o site só libera velocidade e tom.

### Corrigido
- **Bandcamp ficava mudo** ao ligar um efeito. Agora usa só velocidade e tom, e a música continua tocando. Vale para qualquer site cujo áudio venha de outro domínio sem liberação (CORS), também na extensão do PC.
- O botão do SlowCore às vezes não aparecia, quando o app entrava na página antes de ela existir.

### Limites
- Faixas do SoundCloud com DRM não tocam no app, e o projeto não contorna isso. Faixas marcadas pelo site como prévia tocam só um trecho.
- Os efeitos no SoundCloud valem só no app Android; na extensão do PC ficam para depois.
- Extensão `0.9.0`; app Android `versionCode = 14` / `versionName = "0.14.0"`.

---

## [v0.13.0-notificacao] — Notificação completa no app Android

### Adicionado
- **Barrinha de tempo** na notificação e na tela de bloqueio: mostra onde a música está e deixa avançar e voltar. Anda na velocidade certa (ex.: 0,85×). Vale no **Arquivo Local** e nas abas do YouTube; em transmissão ao vivo e durante anúncio, não aparece ou não responde.
- **Anterior e Próxima** no Arquivo Local, também pelos botões do fone. "Anterior" no meio da faixa volta ao começo; nos 3 primeiros segundos, troca de música.
- **Capa e nome do canal** na notificação, vindos da Minha Playlist ou da miniatura do YouTube.

### Corrigido
- No Android 13 ou mais novo, o sistema lê os botões do cartão de mídia direto da sessão, e não da notificação. **Repetir** e **Parar** agora são enviados por esse caminho e aparecem no cartão.

### Qualidade e segurança
- A página só aciona comandos conhecidos, e a barrinha só aceita número. A capa da internet só vem da miniatura do YouTube, por HTTPS.
- A aba YouTube continua parando ao minimizar: tocar em segundo plano é recurso do YouTube Premium, e o app não contorna isso.
- Nenhuma mudança no áudio. Extensão `0.8.0`; app Android `versionCode = 13` / `versionName = "0.13.0"`.

---

## [v0.12.2-sem-chiado] — Fim do chiado e das travadas no celular

### Corrigido
- **Chiado e travadas na aba YouTube do app Android**, principalmente no Slowed e com fone Bluetooth. O navegador preparava só 5 ms de som por vez; com o eco ligado, o celular não dava conta a tempo. Agora o app prepara cerca de 0,1 s. Vale também para o Arquivo Local e para a extensão em navegadores Android. No PC nada muda.

### Qualidade e segurança
- Medido no moto g05 com fone Bluetooth e a tela ligada, cerca de 30 s por modo: Slowed + Reverb caiu de 516 falhas de som para 0, Ultra Slowed de 1.965 para 0 e Nightcore de 207 para 0.
- Os efeitos e o *limiter* não mudaram. O som sai um pouco mais tarde que a imagem (atraso de saída informado pelo navegador: de ~40 ms para ~250 ms no Bluetooth).
- Extensão `0.7.2`; app Android `versionCode = 12` / `versionName = "0.12.2"`.

---

## [v0.12.1-repetir-ajustes] — Ajustes do Repetir

### Mudou
- **Bloco "Repetir" compacto:** agora é uma linha só, com **Repetir música** (um toque liga e desliga) e **Trecho**, que abre as opções de início e fim só quando você toca. Fechado, o botão Trecho mostra o trecho marcado e fica âmbar quando está repetindo. No popup do PC, ele fica abaixo dos presets rápidos.

### Corrigido
- Ligar "Repetir música" (ou o trecho) com o vídeo já acabado agora recomeça na hora, sem precisar voltar a barra.
- Numa playlist do YouTube ou do YouTube Music, a música não pula mais para a próxima: com "Repetir música" ligado, ela volta ao começo 0,4 s antes do fim.

### Qualidade e segurança
- Nenhuma mudança no áudio. Extensão `0.7.1`; app Android `versionCode = 11` / `versionName = "0.12.1"`.

---

## [v0.12.0-repetir] — Fase 10: Repetir música e trecho

### Adicionado
- **Repetir música:** no YouTube e no YouTube Music, a música recomeça sozinha no fim, sem o autoplay pular para o próximo vídeo. Usa o mesmo "Repetir" do próprio YouTube e devolve tudo como estava ao desligar.
- **Repetir trecho:** "Marcar início" / "Marcar fim" com a música tocando, ou digitar os tempos (`0:10`, `0:30`). Chegando no fim do trecho, a música volta ao início dele. O trecho tem no mínimo 1 s, e anúncios ficam de fora.
- **Onde aparece:** bloco **Repetir** no popup do PC, na gaveta do YouTube no celular, no YouTube dentro do app Android e no **Arquivo Local**, onde o trecho também aparece destacado na forma de onda e a fila não avança enquanto repete.
- **Lembrar música:** com "Lembrar nesta música" ligado, a repetição volta junto quando você abre a mesma música de novo.
- **Notificação do app Android:** botão **Repetir** (ligado/desligado) na notificação e na tela de bloqueio; fones e relógios que pedem "repetir" também funcionam.

### Qualidade e segurança
- Nenhuma mudança no áudio: o *limiter* e as cadeias de efeito continuam iguais. A repetição só muda a posição da música.
- Extensão `0.7.0`; app Android `versionCode = 10` / `versionName = "0.12.0"`. Pacote de presets e Estúdio continuam `0.6.0`. O Estúdio do PC ganha o bloco na Etapa 10.7.

---

## [v0.11.0-bolha-ambientes] — Fase 8: Bolha com até 2 ambientes e chuva ao lado da música

### Adicionado
- **Chuva ao lado da música na Bolha (Etapa 8.2):** chips **Chuva** e **Tempestade**. Além do eco e da equalização no app de música, a Bolha toca o loop de chuva (o mesmo CC0 do app) como som próprio, sem pedir foco de áudio. No moto g05, Spotify, YouTube Music e YouTube continuaram tocando, sem pausar nem abaixar. A chuva pausa e volta junto com o app de música, não toca por cima do player do SlowCore e tem o controle **Volume da chuva** (0–100 %).
- **Até 2 ambientes na Bolha (Etapa 8.1):** os chips de ambiente misturam até 2 com a mesma regra do app (tocar desmarca, mesmo grupo troca, o que não combina fica apagado e mostra o motivo dentro do painel). Chips novos **Quarto ao Lado**, **Shopping Vazio**, **Show ao Vivo** e **Phonk**; a notificação mostra o nome combinado ("Lo-Fi Vinil + Bass Boost"). Os chips Slowed/Nightcore/Sped Up levam os dois ambientes para o player do SlowCore.
- **Regras da mistura em Kotlin (Etapa 8.0):** grupos, pares bloqueados, toque nos chips e mistura de 2 ambientes sobre Normal, conferidos no JUnit contra `bubble-ambience-mixes.json`, gerado pelo pacote de presets (fonte única).

### Qualidade e segurança
- Decisões em [ADR 009](docs/decisoes/009-bolha-dois-ambientes-e-chuva.md). A chuva da Bolha tem ganho com teto 1 (loops com pico ≤ −3,5 dBFS); eco e equalização continuam com o *limiter* do motor nativo.
- App Android `versionCode = 9` / `versionName = "0.11.0"`. Extensão, pacote de presets e Estúdio continuam `0.6.0`: as funções novas do pacote só servem à Bolha e aos testes.

---

## [v0.10.0-dois-ambientes] — Fase 7: até 2 ambientes na mistura e personalizados de velocidade

### Adicionado
- **Personalizado de velocidade + ambiente (Etapa 7.7):** um preset salvo da família Slowed ou Nightcore mostra a fileira **Misturar com ambiente** (popup, gaveta, APK, Arquivo Local e Estúdio V3), com a velocidade dele e o selo "Meu Slowed + Chuva". **Nenhum** volta exatamente ao personalizado; personalizado mexido à mão ou da família Ambiente não mistura. Salvar uma mistura guarda só o som.
- **Até 2 ambientes no Estúdio V3 e no lote (Etapa 7.6):** fileira multisseleção na tela principal e seletor "Segundo ambiente (opcional)" no lote, com as opções que não combinam desativadas; o modo Automático mantém os dois. A regra de toque nos chips passou a morar no pacote de presets, a mesma para extensão, APK e Estúdio.
- **Até 2 ambientes no APK (Etapa 7.5):** conferido no celular, na gaveta do YouTube dentro do app ("Slowed + Reverb + Bass Boosted + Chuva" a 0,85×, com o atalho Ligar guardando os dois).
- **Até 2 ambientes na gaveta flutuante e no Arquivo Local (Etapa 7.4):** chips que não combinam ficam apagados com o motivo; o WAV sai como `musica-slowed-reverb+bass-boost+rain.wav`.
- **Até 2 ambientes no popup (Etapa 7.3):** tocar liga e desliga, chip do mesmo grupo troca, e o terceiro ou um par que não combina fica apagado com o motivo ("Máximo de 2 ambientes…", "Não combina: …"). A memória por música e o atalho Ligar guardam os dois.
- **Mistura de 2 ambientes no pacote e no Python (Etapas 7.0–7.2):** grupos Timbre, Lugar, Grave, Fita e Chuva (um por grupo), 4 pares bloqueados, 51 pares liberados e 306 misturas novas, iguais no TypeScript e no Python (`preset-pair-combinations.json`). Campo opcional `secondAmbienceId`; dados antigos continuam válidos e a mistura de 1 ambiente não mudou. 7 prévias de ouvido aprovadas sem ajuste.

### Qualidade e segurança
- Regras de grupos, bloqueios, mistura e personalizados em [ADR 008](docs/decisoes/008-ate-dois-ambientes-e-personalizados.md). Saturação com teto de 0,45; as 9 piores misturas medidas entre -3,0 e -9,9 dBFS, sempre com *limiter*.
- Observado no aparelho de teste: o Dolby (DAP) do moto g05 deixa o eco mais aparente no celular; o som do SlowCore é o mesmo do PC.
- Extensão, pacote de presets e Estúdio `0.6.0`; app Android `versionCode = 8` / `versionName = "0.10.0"`.

---

## [v0.9.0-ambientes] — Fase 6: Misturar com ambiente, Fita Cassete, Chuva e Tempestade

### Adicionado
- **Misturas e texturas no Estúdio V3 (Etapa 6.6):** o Estúdio local ganha a fileira "Misturar com ambiente" (também no lote e no modo Automático) e o motor Python passa a tocar Fita Cassete, Chuva e Tempestade iguais à extensão. As 91 misturas são idênticas no TypeScript e no Python (teste de paridade).
- **Chuva no app Android e Bolha levando o ambiente (Etapa 6.5):** Chuva e Tempestade tocam também no APK (YouTube, YT Music, Web e Arquivo Local), com os loops entregues pelo próprio app. Na Bolha, os chips Slowed/Nightcore/Sped Up que abrem a música no SlowCore levam junto o ambiente escolhido (ex.: "Slowed + Debaixo d'Água").
- **Fita Cassete, Chuva e Tempestade (Etapa 6.4):** três presets de ambiente novos (19 no total), que também se misturam com Slowed, Nightcore e os outros de velocidade. A Fita oscila o tom de leve e chia baixinho; Chuva e Tempestade usam gravações reais em domínio público (CC0) e acompanham o volume da música, ficando ~14 LU abaixo dela. Funciona ao vivo e no WAV do Arquivo Local. Corrigido também: a chuva não fica mais grudada ao trocar de preset.
- **Misturar com ambiente na gaveta flutuante e no Arquivo Local (Etapa 6.3):** a fileira chega à bolha do YouTube (computador, celular e abas do APK) e à aba Arquivo Local, inclusive no modo Automático. O WAV exportado leva a mistura no nome (`musica-nightcore+underwater.wav`). As 54 misturas foram medidas abaixo de -1 dBFS.
- **Misturar com ambiente no popup da extensão (Etapa 6.2):** com Slowed, Nightcore ou outro preset de velocidade ligado, a fileira **Misturar com ambiente** junta um ambiente (Debaixo d'Água, Phonk, Shopping Vazio...) e o topo mostra o nome combinado ("Nightcore + Debaixo d'Água"). Trocar de velocidade mantém o ambiente; a lembrança por música e o atalho Ligar guardam a mistura. Visual provisório.
- **Mistura velocidade + ambiente no pacote de presets (Etapa 6.1):** `combinePresets()` junta um preset de velocidade (Slowed, Nightcore, ...) com um de ambiente (Debaixo d'Água, Phonk, ...), com regras seguras (um só eco, anti-chiado do Nightcore mantido, graves até +7 dB) e nome combinado ("Nightcore + Debaixo d'Água"). Campo opcional `ambienceId` no schema, no TypeScript e no Python; dados antigos continuam válidos. A tela vem na 6.2.
- **3 ambientes novos (Etapa 6.0):** **Shopping Vazio** (eco gigante de catedral e agudos suaves, estética vaporwave), **Show ao Vivo** (eco de salão grande) e **Phonk** (grave pesado e saturado no estilo drift phonk, com *limiter*). O catálogo passa de 13 para 16 presets na extensão, no Arquivo Local, no Estúdio V3 e no APK; teste novo garante pico abaixo de -1 dBFS.
- **Minha Playlist · YouTube Offline no APK Android (`v0.8.1`):**
  - Download de áudio (`.m4a`) de links do YouTube, YouTube Music e Shorts direto para o armazenamento privado do app (`youtubedl-android` `0.18.1` + `ffmpeg` + QuickJS integrado), para uso pessoal e acadêmico offline, salvando também a **capa do vídeo offline** e o **nome do canal/autor** para créditos.
  - Card **Minha Playlist · YouTube Offline** na aba **Arquivo Local** para colar links, acompanhar progresso, cancelar, atualizar o extrator (`yt-dlp`), reordenar, remover, salvar cópia em `Downloads` e tocar toda a playlist em fila com qualquer preset (*Slowed + Reverb*, *Nightcore*, etc.) sem conversão Base64 (`WebViewAssetLoader`).
  - Botão **Baixar áudio p/ Minha Playlist** na gaveta lateral sobre o YouTube / YT Music no APK com progresso em tempo real e destaque verde (**`✓ Baixado com sucesso`** / **`✓ Já na Minha Playlist`**) + opção **Baixar p/ Minha Playlist** ao usar **Compartilhar → SlowCore Studio** no Android.

### Documentação
- Spotify verificado no aparelho: Reverb/EQ da Bolha e o chip para o SlowCore funcionam; a cópia do Modo Estúdio chega 100% em silêncio, e o bloqueio continua respeitado ([pesquisa §21](docs/pesquisa-bolha-velocidade.md)).

### Corrigido
- **Chip do ambiente escolhido na gaveta (Etapa 6.5):** na fileira "Misturar com ambiente" da gaveta flutuante (APK e computador) o ambiente escolhido não ficava roxo; agora fica, igual ao popup.
- **Aviso de AudioContext na página de erros da extensão:** num autoplay sem clique o navegador recusava religar o áudio e o Chrome guardava o aviso "AudioContext was not allowed to start". Agora a extensão só tenta religar depois de um clique na página (o APK continua igual).

### Qualidade e segurança
- Regras de mistura e de volume das texturas em [ADR 007](docs/decisoes/007-misturas-e-texturas-de-ambiente.md). As 91 misturas são iguais no TypeScript e no Python (arquivo de paridade gerado); pior caso de pico medido -1,55 dBFS; chuva e tempestade passam pelo *limiter* e o ganho tem teto.
- Gravações de chuva só em domínio público (CC0), com créditos; o `.gitignore` continua bloqueando áudio, com exceção só dos dois loops.
- Extensão `0.5.0`; app Android `versionCode = 7` / `versionName = "0.9.0"`.

---

## [v0.7.0-android-studio] — Fase 5C: Modo Estúdio na Bolha (tom, velocidade e Slowed de verdade sobre outros apps, sem root)

### Adicionado
- **Bolha → velocidade de verdade (Etapa 5C.1):** chips **Slowed**, **Nightcore** e **Sped Up** na Bolha pausam o app de música e abrem a mesma faixa no player do SlowCore (YouTube ou YouTube Music) já com o preset, tocando o primeiro resultado da busca e continuando do ponto em que estava (depois dos anúncios, quando a duração confere).
- **Acesso opcional “Permitir ver a música”** nas Opções avançadas da Bolha (`NotificationListenerService` sem leitura de notificações) para saber título, artista e posição. Sem ele, a Bolha abre a página inicial do player com o preset pronto.
- Pesquisa dos limites de velocidade/tom sem root em [`docs/pesquisa-bolha-velocidade.md`](docs/pesquisa-bolha-velocidade.md).
- **Spike da captura (Etapa 5C.2, só na versão de teste):** laboratório que copia o áudio do YouTube Music, silencia o original e toca a cópia de volta sem efeito, medindo volume, engasgos e atraso (~0,3 s), além da rota LOOP_BACK via Shizuku/ADB. Nada vai para o APK final e nenhum áudio é gravado em arquivo.
- **Motor nativo de tom (Etapa 5C.3):** `libslowcore_dsp` (NDK + Signalsmith Stretch, MIT) muda o tom ao vivo de -12 a +12 semitons, com ajuste de volume e *limiter* a -1 dBFS. O tom de cada preset sai do catálogo oficial (Nightcore leve +4,27, Slowed -2,81), e o motor foi testado no aparelho (frequência exata, 3 % de carga) e ouvido sobre o YouTube Music pelo laboratório. Ainda não aparece para o usuário: a interface vem na 5C.4.
- **Modo Estúdio na Bolha (Etapa 5C.4.1, beta):** chips **Slowed −2,8**, **Normal** e **Nightcore +4,3** mudam o tom ao vivo da música de outro app (ex.: YouTube Music): o SlowCore copia o som pela captura padrão do Android (com permissão e aviso **Iniciar**), silencia o original e toca a cópia com o tom mudado e *limiter*. Nada é gravado nem enviado. Notificação **Desligar**, mensagens claras quando o app bloqueia a cópia (Spotify) e quando é preciso a Detecção avançada. Novas permissões, pedidas só ao ligar o Modo Estúdio: `RECORD_AUDIO` (o microfone não é usado) e `FOREGROUND_SERVICE_MEDIA_PROJECTION`.
- **Seguir a velocidade do app (Etapa 5C.4.2):** no Modo Estúdio, o tom acompanha a velocidade escolhida no próprio YouTube: 0,75× vira um Slowed de verdade (tom −4,98) e 1,25× um Nightcore (+3,86), sem pausar o vídeo. Usa o acesso opcional “Permitir ver a música”.
- **Slowed de verdade (Etapa 5C.4.3):** no Modo Estúdio, a música de outro app (ex.: YouTube Music) toca a 0,85×, mais lenta e grave como um disco. O SlowCore guarda alguns segundos em memória e pausa/retoma o app sozinho para não ficar para trás (“bomba de buffer”). Pause e troca de faixa do usuário são respeitados. Usa o acesso opcional “Permitir ver a música”.
- **Menos atraso e Nightcore mais limpo (Etapa 5C.4.4):** o Modo Estúdio mostra o atraso do som na Bolha. Ele caiu de ~0,36 s para ~0,25 s (e de ~0,5 s para ~0,3 s com tom no YouTube, com a boca do cantor combinando), sem chiado ao ligar. O Nightcore ganhou o filtro anti-chiado do preset oficial e um ajuste do motor de tom que tira o som metálico dos agudos.

### Alterado
- O atalho **Abrir SlowCore p/ Slowed real** da Bolha foi trocado pelos três chips acima; dentro do app, o aviso “Sair desta página?” do YouTube é confirmado automaticamente.

### Qualidade e segurança
- Toda a cadeia do Modo Estúdio passa pelo *limiter* a -1 dBFS; o áudio copiado fica só na memória (fila de até 10 s), nunca em arquivo, e nada é enviado. Spotify e outros apps que bloqueiam a cópia recebem uma mensagem honesta, sem contorno. Decisões em [ADR 006](docs/decisoes/006-android-modo-estudio-captura.md).
- App Android `versionCode = 4` / `versionName = "0.7.0"`. Testes: 80 JUnit + 8 no aparelho (motor de tom).

### Corrigido
- A Bolha não sabia o nome do app tocando no Android 11+ (o sistema esconde os outros apps): agora os players conhecidos estão declarados no manifesto, e o aviso do Spotify e o modo de vídeo funcionam.
- Detecção avançada da Bolha: o relatório `dumpsys audio` agora é lido até o fim. Antes, só o primeiro pedaço era lido, e às vezes o app do YouTube não era detectado.

---

## [v0.6.0-android-overlay] — Fase 5B: Bolha Flutuante + `AudioEffect` Nativo (Android sem root)

### Adicionado
- **Motor de efeitos nativo (`apps/android/.../audiofx/`, Etapa 5B.1):** `AudioEffectEngine` aplica EQ de 10 bandas + *limiter* em `-1 dBFS` via `DynamicsProcessing` (Android 9+), com plano B `Equalizer` normalizado (nunca acima de `0 dB`) + `BassBoost` no Android 8 e `EnvironmentalReverb` / `PresetReverb` para o eco; cada efeito isolado e sempre liberado.
- **Fonte única de presets no Android:** `npm run build:android-assets` exporta o catálogo oficial de `packages/audio-presets` para `assets/audio-presets.json`; o `AudioEffectPresetMapper` apenas traduz os valores (velocidade, saturação e 8D são sinalizados como “não aplicados fora do player SlowCore”).
- **Detecção de sessões em 3 camadas (`AudioSessionMonitor`):** broadcasts oficiais de equalizador (automática), mix global opcional (sessão `0`) e detecção avançada opcional via `android.permission.DUMP` concedida por ADB/Shizuku lendo `dumpsys audio`.
- **Bolha Flutuante estilo *Auto Clicker* (`bubble/FloatingBubbleService`, Etapa 5B.2):** bolinha `52dp` arrastável com encaixe na borda (`SC` + `ON`/`OFF`) e card `288dp` com chips **Reverb Sala**, **Bass Boost**, **Lo-Fi Vinil**, **Debaixo d'Água**, **Rádio Antigo** e **Normal**, sliders **Eco** e **Graves**, aviso honesto sobre velocidade e atalho **Abrir SlowCore p/ Slowed real**. Serviço `specialUse` (Android 14/15) com notificação **Fechar bolha**.
- **Permissão sob demanda:** “Sobrepor a outros apps” só é pedida ao tocar em **Mostrar Bolha Flutuante** (card no fim do **Arquivo Local**) ou em **Ligar Bolha (EQ)** no aviso de DRM, com explicação em português e **Opções avançadas**.
- **Testes:** JUnit para mapeamento de presets (limites anti-*clipping* dos 13 presets), registro de sessões, leitor do `dumpsys` e estado da Bolha; teste instrumentado no aparelho para o motor; Vitest para o card web. CI passa a rodar também o lint Android e a compilar o APK de testes.

### Corrigido
- Card da Bolha medido depois de preenchido e mantido acima da barra de navegação (Android 15 posiciona sobreposições abaixo da barra de status).
- Retorno da tela de permissão: a Bolha abre sozinha ao voltar com a permissão concedida.

---

## [v0.5.0-android] — Fase 5A: SlowCore Android Super-Player (Caminho C, sem root)

### Adicionado
- **Compartilhar → SlowCore Studio (`ACTION_SEND`, Etapa 5A.1):** `SharedUrlParser.kt` (JUnit) abre links do YouTube, YouTube Music, SoundCloud e Bandcamp em 1 toque, com aviso transparente para serviços com DRM.
- **Aba Web / Links + controles de mídia (Etapa 5A.2):** SoundCloud, Bandcamp e players HTML5 com a gaveta SlowCore, e **Play / Pause / Parar** na notificação e tela bloqueada via `MediaSessionCompat`.
- **Fila offline + Seus salvos (Etapa 5A.3):** várias músicas locais em fila com avanço automático mantendo o preset, modo **Organizar**, e bloco **Seus salvos** na gaveta mobile com lista de presets compartilhada entre as abas do APK (`SharedPresetStore.kt`).

### Corrigido
- Serviço de mídia não fecha mais o app ao trocar de faixa com a tela desligada (Android 12+ `ForegroundServiceStartNotAllowedException`).

### Adicionado & Corrigido entre `v0.4.0-gpu` e a Fase 5
- **Modo Compatibilidade (Beta — Chrome/Edge Desktop):** suporte experimental sob demanda por clique manual usando `chrome.tabCapture` + *Offscreen Document* MV3 (`apps/extension/src/offscreen/`) e gancho pontual `playbackRate` / `preservesPitch` no mundo `MAIN` (`apps/extension/src/compat/`), liberando *Slowed + Reverb* / *Nightcore* e efeitos de ambiente/EQ em sites com Widevine L3 (ex.: Spotify Web, Deezer) e players bloqueados por CORS, sem quebrar DRM. O pacote `.xpi` do Firefox Android remove `tabCapture` e `offscreen` automaticamente.
- **Liberação do `2x` nativo:** `MediaController` não interfere em `playbackRate` quando o SlowCore está desligado, em `Normal`, em anúncios ou em presets `1.00x` com tom preservado (`Bass Boosted`, `8D Audio`, etc.), permitindo acelerar vídeos livremente no YouTube.
- **UX de Presets Personalizados:** adição do card **`Personalizado`**, categorias para presets salvos (`Slowed`, `Acelerados`, `Ambiente`), indicador **`Ativo`** e edição direta via botão **`Alterar`** (Extensão, Arquivo Local e Estúdio Web).
- **Documentação do Caminho C Android (Fase 5):** plano técnico completo sem root detalhando *Compartilhar → SlowCore*, expansão de players/controles de tela bloqueada e *Bolha Flutuante* estilo Auto Clicker com `AudioEffect` nativo em [`docs/plano-android-v2-5.md`](docs/plano-android-v2-5.md).

---

## [v0.4.0-gpu] — Fase 4: IA Local na RTX 3060, Players Web & Polimento de Portfólio

### Adicionado
- **Modo Produtor (GPU) com `Demucs` local:** separação automática em `vocals`, `drums`, `bass`, `other` (e `guitar`/`piano` em `htdemucs_6s`) + `no_vocals`, com Mesa *Stem-Aware* para aplicar eco dedicado na voz/harmonia preservando a bateria seca e subgrave limpo.
- **Troca de Estilo Offline com `ACE-Step 1.5 Turbo` (Versão B, `48 kHz`):** cobertura *audio-to-audio* com `keyscale`, limpeza por stems via Demucs e *vocal pocket* para manter a voz original em sintonia com o novo arranjo em **10 estilos oficiais** (Jazz Lounge, Lo-Fi Chillhop, Bossa Nova, Synthwave 80s, Phonk Drift, Vaporwave Dream, Deep House, Orquestral, Dub Reggae e Slowed Produtor), além de suporte opcional a servidor local externo `ACE-Step 1.5`.
- **Expansão opcional de Players Web na Extensão (Etapa 4.2):** suporte configurável por site (`optional_host_permissions` + `chrome.scripting`) para **SoundCloud**, **Bandcamp** e players **HTML5** (`<audio>`/`<video>`), ativação em 1 clique no popup e gerenciamento em **Sites extras**, mantendo permissões padrão restritas ao YouTube.
- **Transparência sobre DRM:** detecção e aviso claro no popup para serviços protegidos por DRM (Spotify Web, Apple Music, TIDAL, Deezer, Amazon Music, Netflix, Prime Video, Disney+) sem tentativa de contorno, documentado em [`docs/players-web-e-drm.md`](docs/players-web-e-drm.md).
- **Documentação e Portfólio:** benchmark real na NVIDIA RTX 3060 ([`docs/benchmark-rtx3060.md`](docs/benchmark-rtx3060.md)), guia de estilos ([`docs/troca-de-estilo-gpu.md`](docs/troca-de-estilo-gpu.md)), [`CONTRIBUTING.md`](CONTRIBUTING.md), [`CHANGELOG.md`](CHANGELOG.md) e galeria sintética em `docs/assets/`.

### Calibrado & Sincronizado
- **Motor DSP (Python + Extensão Web + Mobile/Android):** reverb paralelo limpo com corte passa-altas em `190 Hz` exclusivamente na cauda do eco, proteção anti-2x contra falso dobro de BPM em baladas lentas, análise espectral leve (FFT no navegador + `librosa` no Python) alimentando a adaptação automática em `packages/audio-presets`, e atalho de desktop com executável local (`SlowCoreStudio.exe` + `--reuse-running`) no Windows.

---

## [v0.3.0-studio] — Fase 3: Estúdio Web Local, Lote & Exportador de Vídeo MP4

### Adicionado
- **Backend Local (`apps/studio/backend`):** FastAPI + SQLAlchemy 2.0 + Alembic + SQLite em `data/studio.sqlite`, com contrato Pydantic v2 validado por paridade JSON contra `packages/audio-presets`.
- **Motor DSP Profissional em Python:** detecção real de BPM/brilho (`librosa`), ajuste de velocidade e tom via `FFmpeg` + `Rubberband`, efeitos `pedalboard` e normalização em `-14 LUFS` com *limiter*.
- **Processamento em Lote & Metadados:** fila local assíncrona para pastas inteiras preservando título, artista, álbum e capa embutida na exportação para **WAV**, **FLAC** ou **MP3 320 kbps**.
- **Interface React + Lançador (`apps/studio/frontend` + `start_app.py`):** biblioteca local, *waveform* interativa, import/export de presets JSON compatível com a extensão e inicialização em 1 comando (com backup automático do SQLite).
- **Exportador de Vídeo MP4 (1080p):** renderização local (`H.264 + AAC 320 kbps`) com capa/GIF em loop, fundo desfocado, título e onda sonora animada reagindo à faixa + gerador de título e créditos sugeridos para o YouTube.

---

## [v0.2.0-mobile] — Fase 2: SlowCore Studio Mobile (Android)

### Adicionado
- **Suporte ao YouTube Mobile (`m.youtube.com`):** botão flutuante arrastável na borda direita e gaveta lateral isolada em *Shadow DOM* sensível ao toque com os 13 presets e ajustes essenciais.
- **Empacotamento para Navegadores Android:** geração reproduzível via `npm run package:mobile` de pacotes `.xpi` (Firefox Android / Nightly com suporte Gecko MV3), `.crx` assinado localmente e `.zip` (Edge Canary / Quetta).
- **App Android Nativo em Kotlin (`apps/android/`):** APK com abas **Arquivo Local** (100% offline com `ForegroundService` em segundo plano e exportação via `MediaStore`), **YouTube** (`m.youtube.com`) e **YT Music** (`music.youtube.com`), pipeline `npm run build:android-assets` e workflow GitHub Actions (`.github/workflows/android-apk.yml`).

---

## [v0.1.0-mvp] — Fase 1: Extensão Desktop (Chrome / Edge MV3) & Aba Arquivo Local

### Adicionado
- **Monorepo e Pacote Compartilhado (`packages/audio-presets`):** catálogo oficial dos **13 presets calibrados** (`Slowed + Reverb`, `Super Slowed`, `Ultra Slowed`, `Daycore`, `Nightcore`, `Sped Up`, `Lo-Fi Vinil`, `Quarto ao Lado`, `Debaixo d'Água`, `Rádio Antigo`, `Bass Boosted`, `8D Audio` e `Normal`), `clampAudioSettings`, `computeAutoSettings` e schema JSON.
- **Motor *Web Audio API* (`apps/extension/src/audio`):** gerador procedural de *Impulse Response* estéreo (`room`, `hall`, `cathedral`, `dream`), EQ 3 bandas, filtros `HighPass`/`LowPass` anti-chiado, saturação analógica (`WaveShaperNode`), rotação 8D e `DynamicsCompressorNode` como limiter, além de exportação `.wav` offline (`OfflineAudioContext` normalizado a `-1 dBTP`).
- **Integração ao Vivo no YouTube e YouTube Music:** prevenção de reconexão duplicada com `WeakMap`, navegação SPA, pausa durante anúncios, memória de preset por música (`LRU`) e atalhos `Alt+Shift+S` / `Alt+Shift+N`.
- **Popup & Aba Arquivo Local:** interface React + Tailwind escura (~380 px), carregador offline com detecção de BPM no navegador (`÷2`/`×2`/manual), waveform, comparação **A/B (Original vs. Com efeito)** e presets customizados.
