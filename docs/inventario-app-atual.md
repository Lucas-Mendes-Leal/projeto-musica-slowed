# Inventário do app atual (N0.2 do app nativo)

> Feito em 2026-12-17, a partir do código (telas em `apps/extension/src/local-studio/` e `popup/components/`, ponte `SlowCoreJsBridge`, serviços e Bolha em `apps/android/`), do CHANGELOG e do uso. É a **lista de conferência da N7.1**: cada item recebe no app nativo uma marca — **igual**, **melhor** ou **diferente de propósito** (este último só com o OK do usuário).
>
> Legenda da coluna "Onde hoje": **W** = tela/motor no WebView, **K** = Kotlin nativo, **W+K** = tela no WebView usando função nativa pela ponte.

## 1. Estrutura geral
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 1.1 | 4 abas na barra de baixo: Player, Playlists, Estúdio, Online (barra nativa) | K | |
| 1.2 | Barra de cima: nome da tela, botão "Bolha" com bolinha de estado, atalho de opções (Mais ações) | W | |
| 1.3 | Abre na aba certa (última usada / Player quando há música) | K (`StartTabPlanner`) | |
| 1.4 | Compartilhar link do YouTube, YT Music, SoundCloud ou Bandcamp para o app (`ACTION_SEND`, texto) | K (`SharedUrlParser`) | |
| 1.5 | Respeita as barras do sistema do Android 15 (tela de ponta a ponta) | K + W | |
| 1.6 | Tela vazia com ações ("Nenhuma música tocando" → Abrir Playlists / Escolher do celular) em cada aba | W | |
| 1.7 | Painéis que falham mostram "Tentar novamente" sem derrubar o app | W | |

## 2. Player
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 2.1 | Capa (salva no aparelho), título (2 linhas), canal/artista | W | |
| 2.2 | Botão do efeito atual ("Sped Up · 1.15x", "Ouvindo sem efeito" em âmbar) que abre o Estúdio | W | |
| 2.3 | Onda da música (picos) com tempo atual / total e "Com o efeito: mm:ss" (duração real com a velocidade) | W | |
| 2.4 | Tocar na onda pula; **arrastar** acompanha o dedo e pula ao soltar; canto esquerdo volta a 0:00; rolar a tela não pula | W | |
| 2.5 | Trecho marcado aparece na onda | W | |
| 2.6 | 5 controles: aleatório, anterior (reinicia se passou de 3 s), tocar/pausar, próxima, repetir música | W | |
| 2.7 | Linha da letra atual em destaque (negrito, brilho roxo, entra com animação curta) + próxima linha apagada; toque abre a Letra; some sem letra sincronizada | W | |
| 2.8 | Barra Letra · Fila (n) · Mais, com bolinha quando há timer ou trecho ligado | W | |
| 2.9 | Mais: Timer para dormir, Repetir trecho, Rádio desta música, Trocar arquivo | W | |
| 2.10 | Fila dentro do Player | W | |
| 2.11 | Fundo do Player (degradê roxo; base da Fase 17 com cores da capa, escondida) | W | |

## 3. Tocador e reprodução
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 3.1 | Fila com várias músicas, próxima/anterior, aleatório | W | |
| 3.2 | Pré-carrega a próxima música 30 s antes do fim; faixas até 10 min preparadas | W | |
| 3.3 | Transição suave (crossfade) de 2 a 12 s, ligável | W | |
| 3.4 | Microfade ao tocar/pausar (sem estalo) | W | |
| 3.5 | "Mesmo volume em todas" (normalização por LUFS, sem estourar) | W | |
| 3.6 | Retomar de onde parou (fila de até 500 itens, posição, efeito), salvo a cada 5 s | W + K | |
| 3.7 | Repetir música e repetir trecho (marcar início/fim) | W | |
| 3.8 | Timer para dormir: 15/30/60 min, outro tempo (1–480), fim desta música; abaixa o volume em 20 s antes de pausar | W + K | |
| 3.9 | Toca em segundo plano com notificação e controles na tela bloqueada (MediaSession) | K (`MediaPlaybackService`) | |
| 3.10 | Foco de áudio (pausa em ligação/outro app, regras próprias) | K (`AudioFocusPolicy`) | |
| 3.11 | Fones/Bluetooth: botões de mídia funcionam | K | |
| 3.12 | Abrir áudio do celular (.mp3, .wav, .flac…), vários de uma vez para montar fila | W + K | |
| 3.13 | Análise da música guardada (BPM, volume, pico) para até 160 músicas | W | |
| 3.14 | Histórico de reprodução (o que tocou, quanto tempo, com qual efeito) | K | |

## 4. Estúdio (efeitos)
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 4.1 | Abas do Estúdio: Presets, Ajuste, Exportar | W | |
| 4.2 | Presets oficiais: Normal, Slowed + Reverb, Super Slowed, Ultra Slowed, Daycore, Nightcore, Sped Up (velocidade) | W | |
| 4.3 | Ambientes: Lo-Fi Vinil, Quarto ao Lado, Debaixo d'Água, Rádio Antigo, Bass Boosted, 8D Audio, Shopping Vazio, Show ao Vivo, Phonk, Fita Cassete, Chuva, Tempestade | W | |
| 4.4 | Misturar velocidade + até 2 ambientes, um por grupo (Timbre, Lugar, Grave, Fita, Chuva), com motivo quando um ambiente está bloqueado | W | |
| 4.5 | Filtro por estilo: Todos, Slowed, Acelerados, Ambiente | W | |
| 4.6 | Modo Automático (pelo BPM, limites seguros) x Manual | W | |
| 4.7 | BPM: dividir por 2, multiplicar por 2, ajustar à mão | W | |
| 4.8 | Ajuste fino: velocidade (0,5–1,5), "tom acompanha a velocidade", tom (−7 a +7), tipo de eco (sala, salão, catedral, sonho), intensidade do eco, graves, médios, agudos, abafar agudos, corte de graves, calor de vinil (saturação), rotação 8D e sua velocidade, restaurar padrão | W | |
| 4.9 | Texturas: wow/flutter, chiado de fita, chuva, tempestade | W | |
| 4.10 | Presets personalizados: criar, nome, categoria (Slowed, Acelerados, Ambiente), filtrar, alterar, ativo/editando | W + K | |
| 4.11 | Salvar e abrir presets em arquivo JSON | W + K | |
| 4.12 | Comparar com o original ("Ouvindo sem efeito") | W | |
| 4.13 | Exportar áudio com o efeito (.WAV) para Downloads | W + K (`LocalWavSaver`) | |
| 4.14 | Proteção contra estouro e normalização (−1 dBTP) sempre ligadas | W | |
| 4.15 | Efeito salvo por música ("Salvo nesta música") | W | |

## 5. Playlists e biblioteca
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 5.1 | Seções: Playlists, Descobrir, Baixar; ver em Capas ou Lista | W | |
| 5.2 | Várias playlists: criar, nome, cor do cartão, capa (automática pelas músicas ou escolhida), editar, excluir (músicas ficam) | W + K | |
| 5.3 | Coleções: Todas as músicas, Favoritas, playlists | W | |
| 5.4 | Efeito ao tocar uma playlist (velocidade, puros, personalizados, até 2 ambientes, "usar efeito atual") | W | |
| 5.5 | Busca geral (músicas, canais, playlists) e busca dentro da playlist | W | |
| 5.6 | Escolher músicas para a playlist (marcar várias, selecionar visíveis, limpar) | W | |
| 5.7 | Ações da música: adicionar à fila, salvar em Downloads, tirar da playlist, excluir do aparelho (tira de todas), reordenar | W + K | |
| 5.8 | Tocar playlist, aleatório, adicionar à fila | W | |
| 5.9 | Mini player na aba Playlists (progresso, próxima, aleatório, rádio, mais ações) | W | |
| 5.10 | Adicionar músicas do celular (importar arquivos) | K (`LocalDeviceTrackImporter`) | |
| 5.11 | Baixar do YouTube/YT Music por link: progresso, cancelar, escolher playlist, aviso de já baixada | K (youtubedl-android) | |
| 5.12 | Atualizar o baixador | K | |
| 5.13 | Conta do YouTube nos downloads (entrar, usar conta para qualidade máxima) | K (`YouTubeCookieExporter`) | |
| 5.14 | Capas e metadados baixados junto (título, canal, duração, link de origem, `videoId`) | K | |

## 6. Letra
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 6.1 | Painel da letra com rolagem e "Acompanhar" (linha atual no centro; rolar desliga; tocar volta) | W | |
| 6.2 | Busca em cadeia: LRCLIB → KuGou → YouTube Music → legenda automática; mostra a fonte e a confiança | K | |
| 6.3 | Buscar letra automaticamente ao baixar (opção) | K | |
| 6.4 | Buscar à mão (nome e artista), escolher entre alternativas | W + K | |
| 6.5 | "Procurar no Letras" (tela de navegador com "Usar esta letra") | K (`LetrasLyricsPicker`) | |
| 6.6 | Importar .lrc/.txt/.vtt/.srt, colar/editar, salvar no aparelho, apagar | W + K | |
| 6.7 | Adiantar/atrasar 0,5 s; ajustar duração quando o áudio já é lento | W | |
| 6.8 | Letra por IA no PC: parear com código de 6 números, endereço opcional, sincronizar/transcrever, esquecer PC | K (`PcBridgeClient`) | |
| 6.9 | Letra embutida no arquivo de áudio é lida | W | |

## 7. Descobrir, rádio e extras
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 7.1 | Ouvir de novo (músicas paradas há tempo) | W + K | |
| 7.2 | Lançamentos dos canais das suas músicas (atualizar, abrir no YT Music com o efeito, "Já baixada") | K | |
| 7.3 | Rádio desta música (abre rádio no YouTube Music) | K | |
| 7.4 | Rádios salvas (guardar fila pela Bolha no YT Music, abrir, remover) | K | |
| 7.5 | Retrospectiva do mês: tempo ouvido, músicas e artistas, efeito favorito, dia que mais ouviu, mais ouvidas; navegar por mês; salvar/compartilhar imagem | W + K | |
| 7.6 | Limpar histórico (com confirmação) | K | |
| 7.7 | Backup e restauração: salvar em Downloads, compartilhar, abrir arquivo, prévia (playlists, presets, letras, rádios, histórico), mesclar ou substituir tudo | W + K | |
| 7.8 | Limpeza de arquivos temporários | K (`StorageHygiene`) | |

## 8. Online (YouTube e outros sites)
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 8.1 | YouTube e YouTube Music dentro do app com efeitos ao vivo | W (site) | **continua WebView** |
| 8.2 | Barra Online (efeito atual, trocar efeito) | K (`OnlineBar`) | |
| 8.3 | Efeito pausa durante anúncio ("Anúncio em reprodução") | W | |
| 8.4 | Aviso ao sair do YouTube (a música para) | K (`YouTubeLeaveNotice`) | |
| 8.5 | Ler a fila do YT Music (rádio) e guardar | W | |
| 8.6 | SoundCloud, Bandcamp e players HTML5 com efeito (Bandcamp só velocidade e tom) | W | |
| 8.7 | Baixar música aberta no Online para a playlist ("Adicionar a uma playlist") | K | |

## 9. Bolha flutuante e outros apps
| # | Função | Onde hoje | Nativo |
|---|---|---|---|
| 9.1 | Bolha sobre outros apps (permissão de sobreposição com explicação) | K | |
| 9.2 | Efeitos em outros apps (Spotify, YouTube, Deezer…) via `AudioEffect`: reverb, graves, EQ, Lo-Fi, limitador, até 2 ambientes, chuva por cima | K | |
| 9.3 | Lista de players conhecidos e leitura do que está tocando (acesso a notificações) | K | |
| 9.4 | Com o SoundCloud/Playlist do app tocando: trocar velocidade e ambiente pela Bolha sem abrir o app | K + W | |
| 9.5 | Bolha aparece sozinha ao sair com música (opção) e some ao voltar | K | |
| 9.6 | Bolha recolhida mostra a velocidade atual | K | |
| 9.7 | Modo Estúdio: captura o som de outro app (com consentimento) e muda o tom ao vivo com Signalsmith + limitador | K (C++) | |

## 10. Som — regras que valem em tudo
| # | Regra | Onde hoje | Nativo |
|---|---|---|---|
| 10.1 | Limitador no fim de toda cadeia (meta: nunca acima de −1 dBTP; ver achado da N0.1) | W / K | |
| 10.2 | Anti-chiado no Nightcore (passa-baixa) | W / K | |
| 10.3 | Limites seguros do modo Automático pelo BPM | W | |
| 10.4 | Presets vêm só de `packages/audio-presets` | W / K | |
| 10.5 | Reverb por resposta ao impulso gerada por código (sem arquivos de terceiros) | W | |
| 10.6 | Texturas de chuva e fita geradas por código | W / K | |

## 11. Privacidade e armazenamento
| # | Regra | Onde hoje | Nativo |
|---|---|---|---|
| 11.1 | Tudo local; nada é enviado a servidores (exceto buscar letras e baixar o que o usuário pediu) | todos | |
| 11.2 | Dados do app (playlists, letras, histórico, presets) em JSON seguro no armazenamento do app | K | |
| 11.3 | Exportações em Downloads (WAV, backup, imagem da retrospectiva) | K | |
