# Inventário do app atual (N0.2 do app nativo)

> Feito em 2026-12-17, a partir do código (telas em `apps/extension/src/local-studio/` e `popup/components/`, ponte `SlowCoreJsBridge`, serviços e Bolha em `apps/android/`), do CHANGELOG e do uso. É a **lista de conferência da N7.1**: cada item recebe no app nativo uma marca — **igual**, **melhor** ou **diferente de propósito** (este último só com o OK do usuário).
>
> Legenda da coluna "Onde hoje": **W** = tela/motor no WebView, **K** = Kotlin nativo, **W+K** = tela no WebView usando função nativa pela ponte.

> **Conferência da N7.1 (2026-12-22):** 101 itens: 72 iguais, 17 melhores, 9 diferentes e 3 com algo faltando. Feita pelo código dos dois apps, pelas conferências das etapas N4 a N6 (emulador e moto g05) e, nas dúvidas, abrindo os dois no celular virtual.
>
> **Para o usuário decidir:** **D1** abrir em Playlists quando há músicas (1.3); **D2** "Rádio desta música" no Mais do Player (2.9, 5.9); **D3** repetir na notificação (3.9). As diferenças (1.2, 1.7, 3.4, 4.8, 4.12, 5.1, 5.9, 7.1, 7.7) esperam o OK do usuário.

## 1. Estrutura geral
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 1.1 | 4 abas na barra de baixo: Player, Playlists, Estúdio, Online (barra nativa) | K | igual |
| 1.2 | Barra de cima: nome da tela, botão "Bolha" com bolinha de estado, atalho de opções (Mais ações) | W | **diferente**: sem o nome da tela no alto; a Bolha e as opções dela estão lá |
| 1.3 | Abre na aba certa (última usada / Player quando há música) | K (`StartTabPlanner`) | **falta**: abre sempre no Player; o antigo abre em Playlists quando há músicas (D1) |
| 1.4 | Compartilhar link do YouTube, YT Music, SoundCloud ou Bandcamp para o app (`ACTION_SEND`, texto) | K (`SharedUrlParser`) | igual |
| 1.5 | Respeita as barras do sistema do Android 15 (tela de ponta a ponta) | K + W | igual |
| 1.6 | Tela vazia com ações ("Nenhuma música tocando" → Abrir Playlists / Escolher do celular) em cada aba | W | igual: e a tela vazia de Playlists também traz do app antigo |
| 1.7 | Painéis que falham mostram "Tentar novamente" sem derrubar o app | W | **diferente**: não precisa: as telas não são mais baixadas em pedaços |

## 2. Player
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 2.1 | Capa (salva no aparelho), título (2 linhas), canal/artista | W | igual |
| 2.2 | Botão do efeito atual ("Sped Up · 1.15x", "Ouvindo sem efeito" em âmbar) que abre o Estúdio | W | igual |
| 2.3 | Onda da música (picos) com tempo atual / total e "Com o efeito: mm:ss" (duração real com a velocidade) | W | igual |
| 2.4 | Tocar na onda pula; **arrastar** acompanha o dedo e pula ao soltar; canto esquerdo volta a 0:00; rolar a tela não pula | W | igual |
| 2.5 | Trecho marcado aparece na onda | W | igual |
| 2.6 | 5 controles: aleatório, anterior (reinicia se passou de 3 s), tocar/pausar, próxima, repetir música | W | igual |
| 2.7 | Linha da letra atual em destaque (negrito, brilho roxo, entra com animação curta) + próxima linha apagada; toque abre a Letra; some sem letra sincronizada | W | igual |
| 2.8 | Barra Letra · Fila (n) · Mais, com bolinha quando há timer ou trecho ligado | W | igual |
| 2.9 | Mais: Timer para dormir, Repetir trecho, Rádio desta música, Trocar arquivo | W | **falta**: falta "Rádio desta música" em Mais (existe no "…" de cada música) (D2) |
| 2.10 | Fila dentro do Player | W | **melhor**: janela própria, com Organizar |
| 2.11 | Fundo do Player (degradê roxo; base da Fase 17 com cores da capa, escondida) | W | igual: os fundos animados são a N7.2 |

## 3. Tocador e reprodução
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 3.1 | Fila com várias músicas, próxima/anterior, aleatório | W | igual |
| 3.2 | Pré-carrega a próxima música 30 s antes do fim; faixas até 10 min preparadas | W | **melhor**: toca na hora, sem preparar a música inteira nem limite de 10 min |
| 3.3 | Transição suave (crossfade) de 2 a 12 s, ligável | W | igual: entre músicas de taxas diferentes a troca é normal (18.P3) |
| 3.4 | Microfade ao tocar/pausar (sem estalo) | W | **diferente**: quem suaviza a pausa é o próprio Android; ouvir na N8.1 |
| 3.5 | "Mesmo volume em todas" (normalização por LUFS, sem estourar) | W | **melhor**: mede pelo pico verdadeiro; a música nunca medida ajusta o volume tocando |
| 3.6 | Retomar de onde parou (fila de até 500 itens, posição, efeito), salvo a cada 5 s | W + K | **melhor**: sem o limite de 500 |
| 3.7 | Repetir música e repetir trecho (marcar início/fim) | W | igual |
| 3.8 | Timer para dormir: 15/30/60 min, outro tempo (1–480), fim desta música; abaixa o volume em 20 s antes de pausar | W + K | igual |
| 3.9 | Toca em segundo plano com notificação e controles na tela bloqueada (MediaSession) | K (`MediaPlaybackService`) | **falta**: a notificação não tem repetir nem parar (D3) |
| 3.10 | Foco de áudio (pausa em ligação/outro app, regras próprias) | K (`AudioFocusPolicy`) | igual: regras do Media3 |
| 3.11 | Fones/Bluetooth: botões de mídia funcionam | K | igual: e pausa ao tirar o fone |
| 3.12 | Abrir áudio do celular (.mp3, .wav, .flac…), vários de uma vez para montar fila | W + K | igual |
| 3.13 | Análise da música guardada (BPM, volume, pico) para até 160 músicas | W | **melhor**: até 2.000 músicas |
| 3.14 | Histórico de reprodução (o que tocou, quanto tempo, com qual efeito) | K | igual |

## 4. Estúdio (efeitos)
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 4.1 | Abas do Estúdio: Presets, Ajuste, Exportar | W | igual |
| 4.2 | Presets oficiais: Normal, Slowed + Reverb, Super Slowed, Ultra Slowed, Daycore, Nightcore, Sped Up (velocidade) | W | igual |
| 4.3 | Ambientes: Lo-Fi Vinil, Quarto ao Lado, Debaixo d'Água, Rádio Antigo, Bass Boosted, 8D Audio, Shopping Vazio, Show ao Vivo, Phonk, Fita Cassete, Chuva, Tempestade | W | igual |
| 4.4 | Misturar velocidade + até 2 ambientes, um por grupo (Timbre, Lugar, Grave, Fita, Chuva), com motivo quando um ambiente está bloqueado | W | **melhor**: os ambientes ficam logo abaixo das velocidades e valem também sozinhos |
| 4.5 | Filtro por estilo: Todos, Slowed, Acelerados, Ambiente | W | igual |
| 4.6 | Modo Automático (pelo BPM, limites seguros) x Manual | W | igual |
| 4.7 | BPM: dividir por 2, multiplicar por 2, ajustar à mão | W | igual |
| 4.8 | Ajuste fino: velocidade (0,5–1,5), "tom acompanha a velocidade", tom (−7 a +7), tipo de eco (sala, salão, catedral, sonho), intensidade do eco, graves, médios, agudos, abafar agudos, corte de graves, calor de vinil (saturação), rotação 8D e sua velocidade, restaurar padrão | W | **diferente**: sem a chave "Tom acompanha a velocidade": com arquivos do aparelho sempre acompanha |
| 4.9 | Texturas: wow/flutter, chiado de fita, chuva, tempestade | W | igual |
| 4.10 | Presets personalizados: criar, nome, categoria (Slowed, Acelerados, Ambiente), filtrar, alterar, ativo/editando | W + K | igual |
| 4.11 | Salvar e abrir presets em arquivo JSON | W + K | igual |
| 4.12 | Comparar com o original ("Ouvindo sem efeito") | W | **diferente**: escolher um efeito sai do original, para a mudança ser ouvida |
| 4.13 | Exportar áudio com o efeito (.WAV) para Downloads | W + K (`LocalWavSaver`) | **melhor**: em segundo plano, com aviso e cancelar; até 0,46 dB mais baixo, para não estourar |
| 4.14 | Proteção contra estouro e normalização (−1 dBTP) sempre ligadas | W | igual |
| 4.15 | Efeito salvo por música ("Salvo nesta música") | W | igual: só nos sites, como no antigo |

## 5. Playlists e biblioteca
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 5.1 | Seções: Playlists, Descobrir, Baixar; ver em Capas ou Lista | W | **diferente**: "Baixar" fica no botão "+" e na tela vazia, e não numa parte própria |
| 5.2 | Várias playlists: criar, nome, cor do cartão, capa (automática pelas músicas ou escolhida), editar, excluir (músicas ficam) | W + K | igual |
| 5.3 | Coleções: Todas as músicas, Favoritas, playlists | W | igual |
| 5.4 | Efeito ao tocar uma playlist (velocidade, puros, personalizados, até 2 ambientes, "usar efeito atual") | W | igual |
| 5.5 | Busca geral (músicas, canais, playlists) e busca dentro da playlist | W | **melhor**: as palavras em qualquer ordem e sem acento |
| 5.6 | Escolher músicas para a playlist (marcar várias, selecionar visíveis, limpar) | W | igual |
| 5.7 | Ações da música: adicionar à fila, salvar em Downloads, tirar da playlist, excluir do aparelho (tira de todas), reordenar | W + K | igual |
| 5.8 | Tocar playlist, aleatório, adicionar à fila | W | igual: a fila recebe uma música de cada vez, também no antigo |
| 5.9 | Mini player na aba Playlists (progresso, próxima, aleatório, rádio, mais ações) | W | **diferente**: aleatório direto na barra; a rádio não está ali (D2); tocar na barra abre o Player, e não o Estúdio |
| 5.10 | Adicionar músicas do celular (importar arquivos) | K (`LocalDeviceTrackImporter`) | igual |
| 5.11 | Baixar do YouTube/YT Music por link: progresso, cancelar, escolher playlist, aviso de já baixada | K (youtubedl-android) | **melhor**: continua com o app fechado, com aviso na barra |
| 5.12 | Atualizar o baixador | K | igual |
| 5.13 | Conta do YouTube nos downloads (entrar, usar conta para qualidade máxima) | K (`YouTubeCookieExporter`) | igual: baixar com a conta ligada ainda não foi testado: depende da conta do usuário |
| 5.14 | Capas e metadados baixados junto (título, canal, duração, link de origem, `videoId`) | K | igual |

## 6. Letra
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 6.1 | Painel da letra com rolagem e "Acompanhar" (linha atual no centro; rolar desliga; tocar volta) | W | igual: os ajustes ficam em "Opções" |
| 6.2 | Busca em cadeia: LRCLIB → KuGou → YouTube Music → legenda automática; mostra a fonte e a confiança | K | **melhor**: pulando músicas, só procura a que fica na tela |
| 6.3 | Buscar letra automaticamente ao baixar (opção) | K | igual |
| 6.4 | Buscar à mão (nome e artista), escolher entre alternativas | W + K | igual |
| 6.5 | "Procurar no Letras" (tela de navegador com "Usar esta letra") | K (`LetrasLyricsPicker`) | **melhor**: sem internet, avisa e deixa tentar de novo |
| 6.6 | Importar .lrc/.txt/.vtt/.srt, colar/editar, salvar no aparelho, apagar | W + K | **melhor**: mais tipos de texto, e o rascunho não se perde |
| 6.7 | Adiantar/atrasar 0,5 s; ajustar duração quando o áudio já é lento | W | igual |
| 6.8 | Letra por IA no PC: parear com código de 6 números, endereço opcional, sincronizar/transcrever, esquecer PC | K (`PcBridgeClient`) | **melhor**: "Esquecer o PC" tem botão |
| 6.9 | Letra embutida no arquivo de áudio é lida | W | **melhor**: lê só o pedaço do arquivo com a letra |

## 7. Descobrir, rádio e extras
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 7.1 | Ouvir de novo (músicas paradas há tempo) | W + K | **diferente**: lista inteira, sem "Ver mais"; a rádio fica no "…" da música |
| 7.2 | Lançamentos dos canais das suas músicas (atualizar, abrir no YT Music com o efeito, "Já baixada") | K | igual |
| 7.3 | Rádio desta música (abre rádio no YouTube Music) | K | igual: na aba Online, com o efeito |
| 7.4 | Rádios salvas (guardar fila pela Bolha no YT Music, abrir, remover) | K | igual |
| 7.5 | Retrospectiva do mês: tempo ouvido, músicas e artistas, efeito favorito, dia que mais ouviu, mais ouvidas; navegar por mês; salvar/compartilhar imagem | W + K | **melhor**: 5 mais ouvidas na tela |
| 7.6 | Limpar histórico (com confirmação) | K | igual |
| 7.7 | Backup e restauração: salvar em Downloads, compartilhar, abrir arquivo, prévia (playlists, presets, letras, rádios, histórico), mesclar ou substituir tudo | W + K | **diferente**: fica em Descobrir › Backup; as preferências da tela web do Estúdio não vêm |
| 7.8 | Limpeza de arquivos temporários | K (`StorageHygiene`) | **melhor**: cuida também das capas da internet e dos arquivos compartilhados |

## 8. Online (YouTube e outros sites)
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 8.1 | YouTube e YouTube Music dentro do app com efeitos ao vivo | W (site) | igual: continua WebView, com o mesmo script |
| 8.2 | Barra Online (efeito atual, trocar efeito) | K (`OnlineBar`) | igual |
| 8.3 | Efeito pausa durante anúncio ("Anúncio em reprodução") | W | igual: o mesmo script do site |
| 8.4 | Aviso ao sair do YouTube (a música para) | K (`YouTubeLeaveNotice`) | igual |
| 8.5 | Ler a fila do YT Music (rádio) e guardar | W | igual |
| 8.6 | SoundCloud, Bandcamp e players HTML5 com efeito (Bandcamp só velocidade e tom) | W | igual |
| 8.7 | Baixar música aberta no Online para a playlist ("Adicionar a uma playlist") | K | igual |

## 9. Bolha flutuante e outros apps
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 9.1 | Bolha sobre outros apps (permissão de sobreposição com explicação) | K | igual |
| 9.2 | Efeitos em outros apps (Spotify, YouTube, Deezer…) via `AudioEffect`: reverb, graves, EQ, Lo-Fi, limitador, até 2 ambientes, chuva por cima | K | igual |
| 9.3 | Lista de players conhecidos e leitura do que está tocando (acesso a notificações) | K | igual |
| 9.4 | Com o SoundCloud/Playlist do app tocando: trocar velocidade e ambiente pela Bolha sem abrir o app | K + W | igual |
| 9.5 | Bolha aparece sozinha ao sair com música (opção) e some ao voltar | K | igual |
| 9.6 | Bolha recolhida mostra a velocidade atual | K | igual |
| 9.7 | Modo Estúdio: captura o som de outro app (com consentimento) e muda o tom ao vivo com Signalsmith + limitador | K (C++) | igual |

## 10. Som — regras que valem em tudo
| # | Regra | Onde hoje | Nativo |
|---|---|---|---|
| 10.1 | Limitador no fim de toda cadeia (meta: nunca acima de −1 dBTP; ver achado da N0.1) | W / K | **melhor**: pico verdadeiro medido por teste em todos os presets (N4.8) |
| 10.2 | Anti-chiado no Nightcore (passa-baixa) | W / K | igual |
| 10.3 | Limites seguros do modo Automático pelo BPM | W | igual |
| 10.4 | Presets vêm só de `packages/audio-presets` | W / K | igual |
| 10.5 | Reverb por resposta ao impulso gerada por código (sem arquivos de terceiros) | W | igual |
| 10.6 | Texturas de chuva e fita geradas por código | W / K | igual |

## 11. Privacidade e armazenamento
| # | Regra | Onde hoje | Nativo |
|---|---|---|---|
| 11.1 | Tudo local; nada é enviado a servidores (exceto buscar letras e baixar o que o usuário pediu) | todos | igual |
| 11.2 | Dados do app (playlists, letras, histórico, presets) em JSON seguro no armazenamento do app | K | igual |
| 11.3 | Exportações em Downloads (WAV, backup, imagem da retrospectiva) | K | igual |
