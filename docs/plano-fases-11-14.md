# Plano das Fases 11 a 14 — Bolha, playlists, recomendações e som

> **Estado em 2026-12-13:** **Fases 11, 12, 13 e 14 concluídas** (extensão `0.13.0`, APK `versionCode = 22` / `0.18.0`). Veja [`CHANGELOG.md`](../CHANGELOG.md) e [ADR 011](decisoes/011-som-continuo-volume-retomada-timer-letras-e-retrospectiva.md). Próximo ciclo ativo (otimização, refatoração e estabilidade do APK + pendências): [`docs/plano-otimizacao-apk.md`](plano-otimizacao-apk.md). Uma micro-etapa por vez, com testes verdes, conferência no celular, checagem de privacidade, commit e push.

## Ordem de construção recomendada
1. **Fase 11** — a Bolha troca o efeito do próprio SlowCore.
2. **Fase 12** — várias playlists, junto com o **histórico (13.2)**, para a retrospectiva já ir juntando dados.
3. **14.1 a 14.3** — sem silêncio entre faixas, mesmo volume, continuar de onde parou.
4. **13.1 e 13.3** — rádio desta música e lançamentos.
5. **14.4 e 14.5** — timer para dormir e letra.
6. **14.6 e 13.4** — retrospectiva e sugestões da semana (com teste antes).

## Regras que valem para todas
- Fora do escopo: contornar DRM, contornar verificação contra robôs e fazer o YouTube tocar minimizado (recurso Premium).
- Nomes de músicas e artistas do usuário não entram em docs, testes ou commits. Letras de música também não: usar texto inventado.
- Conferência no celular: moto g05, Android 15. A pessoa desbloqueia o aparelho; nunca digitar o PIN.

---

## Fase 11 — Trocar o efeito fora do app, pela Bolha

### Contexto

A música do SlowCore já toca com o app minimizado, mas para ir de Slowed para Nightcore é preciso abrir o app. A Bolha existe, só que foi feita para **outros** apps: ela ignora o próprio SlowCore (`AudioSessionRegistry.ownPackage`), e os botões de velocidade dela abrem o app.

**Resultado esperado:** com música do SlowCore tocando, a Bolha troca o efeito na hora, sem abrir o app e sem parar a música.

**Decisões do usuário**
- A troca fica **só na Bolha**. A notificação continua como está.
- A Bolha pode **aparecer sozinha** ao sair do app com música tocando e sumir ao voltar. É uma opção, **desligada no começo**.

### Como vai ficar

Painel da Bolha quando a música é do SlowCore:

```
SlowCore · Nome da música                [—]
Velocidade
[Normal] [Slowed ✓] [Super] [Ultra]
[Daycore] [Nightcore] [Sped Up]
Ambiente (até 2)
[Lo-Fi] [Chuva ✓] [Bass Boost] ...
[ Minimizar ]              [ Fechar Bolha ]
```

- Um toque troca na hora. Trocar a velocidade mantém o ambiente, como já é no app.
- A Bolha recolhida mostra a velocidade atual (ex.: `0.85x`).
- Vale para **Minha Playlist / Arquivo Local** e **SoundCloud**. No **Bandcamp**, só velocidade e tom: os ambientes aparecem apagados, com o motivo.
- Quando quem toca é outro app (Spotify etc.), o painel é o de hoje, sem mudança.

**Limites**
- **YouTube e YouTube Music param ao sair do app.** Neles a Bolha não aparece sozinha.
- O app precisa continuar nos apps recentes. Fechá-lo de vez para a música, como hoje.

### Implementação

Cada etapa termina com testes verdes, checagem de privacidade, commit e push.

#### 11.1 · A página aceita e informa o efeito
- `src/android/androidBridge.ts`: `SlowCoreAndroidMediaControl` ganha `setPreset?(id)` e `toggleAmbience?(id)`. A ponte ganha `notifyEffectState?(json)`.
- **Novo `src/android/effectState.ts`** (função pura): monta o JSON com velocidade atual, ambientes ligados, ambientes bloqueados com o motivo e `effectsLimited`. Reusa `getAmbienceChipStatus` e `getSelectedAmbiences` de `packages/audio-presets`, para a regra de mistura continuar em um lugar só.
- `src/local-studio/LocalStudioApp.tsx`: liga os comandos a `handleSelectPreset` e `handleSelectAmbience` por `ref`, como já é feito com `updateLoopRef` (o controle é registrado uma vez só).
- `src/android/injectEntry.ts` + `androidPlaybackControl.ts`: ligam aos já existentes `applyPreset` e `applyAmbience`, e avisam o estado em `syncOverlay()`.

#### 11.2 · O app Android leva o comando e guarda o estado
- `MediaControlBridge.kt` e `MediaCommandScript.kt`: comandos `setPreset:<id>` e `toggleAmbience:<id>`. Só passam ids do catálogo; nunca texto livre no JavaScript.
- **Novo `EffectState.kt`** (leitura do JSON, testável), no padrão de `PlaybackDetails.kt`.
- `MainActivity.kt`: `notifyEffectState` no `SlowCoreJsBridge`. Só vale o aviso da aba que está tocando (`lastPlayingSource`).

#### 11.3 · Painel "SlowCore" na Bolha
- **Novo `bubble/BubbleMode.kt`** (função pura): decide entre "SlowCore" e "outros apps".
  - SlowCore tocando → painel SlowCore.
  - SlowCore pausado e outro app tocando → painel de hoje.
  - SlowCore pausado e mais nada tocando → painel SlowCore.
- **Novo layout `bubble_panel_app.xml`** com o painel acima: botões ≥ 48dp, cores de `docs/design.md` §6.3, nomes vindos do `PresetCatalog`.
- `FloatingBubbleService.kt`: escolhe o painel e atualiza quando o estado muda. No modo SlowCore, **não aplica o efeito nativo**: com o "mix global" ligado, o efeito sairia dobrado.

#### 11.4 · Aparecer sozinha
- `BubblePrefs.kt`: opção `autoShow`, desligada por padrão.
- `FloatingBubbleCard.tsx` (Arquivo Local): chave **"Mostrar a Bolha ao sair do app com música"**. Ao ligar sem a permissão de sobreposição, abre a explicação que já existe (`requestFloatingBubble`). Se a pessoa negar, a chave volta a desligar.
- `MainActivity.kt`:
  - `onStop`: abre a Bolha se a opção está ligada, há música tocando, a tela está acesa e a página não é YouTube (reusa a checagem de `YouTubeLeaveNotice`);
  - `onStart`: fecha a Bolha **só se ela abriu sozinha**. A que a pessoa ligou à mão continua.
- A Bolha que abriu sozinha também fecha quando a música termina de vez.
- **Risco:** o Android 15 restringe abrir serviços com o app saindo da tela. Se bloquear no `onStop`, passar para `onUserLeaveHint`.

#### 11.5 · Fechamento
- `docs/plano.md` (Fase 11), `docs/design.md` §6.3, `CHANGELOG.md`, versões da extensão e do APK, texto do card da Bolha.

### Verificação
1. **Automática:** `npm run check`, `npm run package:mobile`, `npm run build:android-assets`, `:app:testDebugUnitTest`. Testes novos:
   - estado do efeito, comandos aceitos e recusados, escolha do painel e regra de aparecer sozinha;
   - `LocalStudioApp`: o comando troca o efeito sem pausar a música.
2. **No moto g05**, com o app minimizado:
   - Minha Playlist e SoundCloud: Normal → Slowed → Nightcore pela Bolha, conferindo velocidade real, som sem falhas e música sem parar;
   - Chuva junto com Slowed; ambiente bloqueado mostra o motivo;
   - ao abrir o app, o efeito marcado é o escolhido na Bolha, e continua na próxima faixa;
   - a Bolha aparece ao sair com música e some ao voltar; não aparece sem música, com o YouTube ou com a opção desligada;
   - com o Spotify tocando, o painel de outros apps segue igual.

---

## Fase 12 — Várias playlists e uma aba só para elas

### Contexto
Hoje o app tem uma lista só, a "Minha Playlist" (`PersonalPlaylistStore`, arquivo `playlist.json`), no meio da tela do Arquivo Local. O usuário quer várias playlists, com nome e aparência próprios, em uma aba separada.

**Decisões do usuário**
- Ao baixar, a música vai para a lista geral, com atalho "Adicionar a uma playlist".
- Extras: efeito por playlist, aleatório, favoritas, busca, nome e personalização.
- Músicas: as baixadas no app e arquivos do celular **escolhidos pela pessoa** (sem permissão e sem varredura).

**Regras**
- A lista atual vira "Todas as músicas"; nada do que foi baixado se perde.
- A playlist guarda só a referência da música: a mesma música em 3 playlists ocupa o espaço de uma.
- Tirar da playlist não apaga o arquivo; apagar a playlist não apaga as músicas. "Excluir do aparelho" fica em "Todas as músicas" e pede confirmação.
- Playlist com efeito aplica o efeito ao começar a tocar. Trocar o efeito durante a música (no app ou na Bolha) não muda o que está guardado. Playlist sem efeito mantém o efeito atual.
- A aba usa a mesma página do Arquivo Local (`localWebView`), onde mora o tocador: trocar de aba não para a música.

### Implementação

#### 12.1 · Guardar as playlists
- **Novo `playlist/PlaylistCollectionStore.kt`** (arquivo `playlists.json`, testável em JUnit): id, nome (até 60 letras), cor, capa, efeito, músicas em ordem e datas. "Favoritas" tem id fixo e não pode ser apagada.
- Músicas excluídas do aparelho saem de todas as playlists.
- **Proteção das listas:** hoje, se `playlist.json` ficar ilegível, a lista aparece vazia e o próximo download grava por cima. Gravar com `AtomicFile` e guardar uma cópia anterior, nas duas listas.

#### 12.2 · Ponte e aba nova
- `MainActivity.kt` (`SlowCoreJsBridge`): `getPlaylistsJson`, `savePlaylist`, `deletePlaylist`, `setPlaylistTracks`. Escrita só para a página do próprio app (`SOURCE_LOCAL`), nunca para sites.
- `res/menu`: 5ª aba **Playlists**, ao lado de Arquivo Local. `selectTab` mostra o `localWebView` e avisa a página qual tela abrir.
- `androidBridge.ts`: tipos e leitura com validação, no padrão de `parsePersonalPlaylistJson`.

#### 12.3 · Tela das playlists
- `LocalStudioApp.tsx` passa a ter duas telas com o mesmo tocador. **Nova `PlaylistsView.tsx`** com: baixar por link, busca, Favoritas, Todas as músicas e os cartões das playlists.
- Criar e editar: nome, cor e capa (automática com as capas das músicas, ou a de uma música escolhida).
- O `PersonalPlaylistCard` é dividido e vai para a aba nova. No Arquivo Local fica um atalho.
- Tocador pequeno embaixo: capa, nome, pausar, próxima e o efeito atual.

#### 12.4 · Dentro da playlist
- Tocar, aleatório, adicionar várias de uma vez, mudar a ordem, tirar e coração.
- `playlistQueue.ts`: `shuffleQueue` e `unshuffleQueue` (funções puras). Não repete até acabar a lista; ao desligar, volta à ordem original sem parar a música.
- Efeito por playlist: presets oficiais, com até 2 ambientes, ou personalizado salvo. Reusa `handleSelectPreset`, `handleSelectAmbience` e os presets salvos.
- Busca sem diferenciar acentos nem maiúsculas, por nome da música e do canal.

#### 12.5 · Atalho depois de baixar e fechamento
- Ao terminar o download, botão "Adicionar a uma playlist", na aba e na gaveta do YouTube. Abre uma janela do próprio app; o site só pede para abrir e não consegue mexer nas playlists.
- `docs/plano.md`, `docs/design.md`, `CHANGELOG.md` e versões.

#### 12.6 · Arquivos do celular (decidido: entra)
- Botão "Adicionar do celular", com o seletor de arquivos do Android. Sem permissão e sem varredura: o app só recebe o que a pessoa marcar.
- Copia o arquivo para o app e lê nome, artista, duração e capa com `MediaMetadataRetriever`.
- O cadastro atual exige `videoId`; passa a aceitar faixa sem ele, com código do conteúdo para não duplicar.

### Verificação
1. **Automática:** `npm run check`, `package:mobile`, `build:android-assets`, `:app:testDebugUnitTest`. Casos: criar, renomear, apagar, arquivo corrompido, música em 2 playlists, excluir do aparelho, aleatório sem repetir, efeito aplicado, busca com acento.
2. **No moto g05:**
   - instalar por cima da versão atual e conferir que todas as músicas continuam lá, antes e depois;
   - criar 2 playlists com efeitos diferentes, tocar com a tela apagada e passar de faixa;
   - trocar de aba sem parar a música; fechar e abrir o app e ver tudo guardado;
   - 5 abas legíveis na tela do aparelho.

### Limites
- Desinstalar o app apaga músicas e playlists.
- O silêncio de ~8 s entre faixas (pendência 10.P2) continua até a etapa 14.1.

---

## Fase 13 — Recomendações para quem ouve offline

### Contexto
Quem ouve só o que baixou não descobre música nova. O usuário escolheu: Rádio desta música, Sugestões da semana, Lançamentos e Ouvir de novo. Aceitou enviar só nomes de artistas a um serviço aberto, desde que venha **desligado** e com explicação.

### Fontes avaliadas (2026-12-12)
| Fonte | Resultado |
|---|---|
| Rádio do YouTube Music (`watch?v=ID&list=RDAMVM<ID>`) | **Usar.** Montou fila de 50 sem login, no navegador. Falta testar dentro do app. No `m.youtube.com`, o vídeo de teste (não é música) não montou fila |
| RSS de canal do YouTube | **Usar.** Respondeu sem chave |
| ListenBrainz + MusicBrainz | **Com teste antes.** Grátis para uso pessoal, 1 pedido por segundo, com contato no User-Agent. Sem contato, passou a pedir verificação contra robôs. Cobertura vista: 2 de 7 artistas testados deram parecidos bons; os outros 5 foram bloqueados |
| Deezer | Fora: exige aprovação e proíbe guardar dados e combinar com vídeo |
| Last.fm | Fora: exige conta Pro paga |

Nunca contornar verificação contra robôs.

### Como vai ficar
Seção **Descobrir** no topo da aba Playlists: Ouvir de novo, Lançamentos, Sugestões da semana. Listas guardadas aparecem sem internet, com a data. Tocar em uma sugestão abre no YouTube Music dentro do app, com o efeito atual; se gostar, baixa pelo botão que já existe na gaveta. Nada é baixado sozinho.

### Implementação
#### 13.1 · Rádio desta música
- Botão em cada música e no tocador. `WebHandoffPlanner.planRadio(videoId, efeito)` monta o endereço; reusa o caminho da Bolha (`pendingWebHandoff`) para abrir já com o efeito.
- Música do celular, sem `videoId`: abre a busca pelo nome (`buildQuery`).

#### 13.2 · Histórico no aparelho e Ouvir de novo
- **Novo `playlist/PlayHistoryStore.kt`**: vezes tocadas e última vez. Conta depois de 30 s ou metade da música. Nunca sai do aparelho; botão "Limpar histórico".
- Ouvir de novo: não tocadas há 14 dias ou mais, das mais ouvidas para as menos, e as baixadas que nunca foram tocadas.

#### 13.3 · Lançamentos
- Guardar o `channel_id` (já vem no `info.json` do download). Músicas antigas: completar depois, uma por vez, sem baixar o áudio de novo.
- Ler o RSS dos canais ao abrir a aba, no máximo a cada 12 h, só com internet. Ignorar Shorts e o que já foi baixado. A conferir: canais automáticos "Topic".

#### 13.4 · Sugestões da semana (teste antes)
1. **Teste:** com contato válido no User-Agent e 1 pedido por segundo, 20 artistas de estilos variados. Segue só se 15 ou mais derem sugestões boas e sem bloqueio.
2. Se passar: até 10 artistas mais ouvidos → parecidos → músicas deles → até 30 sugestões, 1 vez por semana, só no Wi-Fi. Tirar as já baixadas e no máximo 2 por artista.
3. Nome do canal vira nome de artista com limpeza (" - Topic", "VEVO", "Oficial"); sem correspondência segura, o artista é pulado.
4. Chave desligada por padrão e explicação do que é enviado. Desligar apaga a lista.
5. **Se não passar:** botão "Guardar esta rádio" no YouTube Music, que salva os nomes da fila aberta para ver depois sem internet.

Pendente do usuário: encerrado — no teste empírico de 2026-12-13 (20 artistas, `1,1 s`/pedido), o ListenBrainz respondeu `401` e o MusicBrainz `3/20` (`503 search-shed`), ativando o **Plano B (item 5: Guardar esta rádio)** 100% offline sem envio de dados externos.

#### 13.5 · Fechamento *(concluído em 2026-12-13)*
- Docs, [ADR 010](decisoes/010-descoberta-offline-radio-rss-e-filas-guardadas.md), `CHANGELOG.md` (`v0.17.0-descobrir`) e versões (`0.12.0` / Android `versionCode = 21`, `0.17.0`).

### Verificação
- Automática: endereço da rádio, regra do Ouvir de novo, leitura do RSS com XML inválido, limpeza de nomes, limite de pedidos, nada é enviado com a chave desligada.
- No moto g05: rádio abre com Slowed e fila cheia; baixar uma sugestão; modo avião mostra as listas guardadas; conferir o tráfego com a chave desligada.

### Limites
- Descobrir precisa de internet; sem ela, aparece a última lista guardada.
- A rádio toca no YouTube Music, que para ao sair do app.
- O YouTube pode mudar o endereço da rádio sem avisar.

---

## Fase 14 — Som e praticidade

### Contexto
Da pesquisa do Spotify e de outros tocadores, o que mais falta no app é tocar sem silêncio entre faixas, volume igual, continuar de onde parou e letra.

**Decisões do usuário**
- Passagem direta, com transição suave opcional.
- Ao abrir: aba Playlists; sem músicas salvas, Arquivo Local.
- Entram: continuar de onde parou, retrospectiva do mês, letra da música, e timer para dormir (desligado até a pessoa ligar).

### Implementação

#### 14.1 · Sem silêncio entre as músicas (resolve a pendência 10.P2) *(concluído em 2026-12-13)*
- Hoje a próxima só é aberta e analisada quando a atual acaba: ~8 s ou mais no moto g05.
- `localPlayer.ts`: `prepareNext(buffer)`. A próxima é aberta ~30 s antes do fim e começa no `onended`. Meta: menos de 0,2 s, medido.
- Guardar por música o BPM, o espectro, a forma de onda e o volume, para analisar uma vez só.
- **Memória:** 4 min abertos ocupam ~90 MB. No máximo 1 preparada; músicas longas (acima de ~10 min) não são preparadas. Mudou a fila, descarta e prepara a certa.
- **Transição suave** (desligada; 2 a 12 s): dois sons ao mesmo tempo, com um **limiter único no final**, para a soma não estourar. Não vale com "Repetir" ligado. Conferir se o moto g05 aguenta dois efeitos juntos; se falhar, reduzir a duração ou o eco da que está saindo.

#### 14.2 · Mesmo volume em todas *(concluído em 2026-12-13)*
- Reusar `measureLoudnessLufs` (`audio/rainTextures.ts`), acrescentando o descarte dos trechos em silêncio, que hoje entram na média.
- Alvo −14 LUFS (o mesmo do Spotify), ganho antes dos efeitos, aumento máximo de +6 dB e limiter no final. Ligado por padrão, com chave para desligar.

#### 14.3 · Continuar de onde parou e tela inicial *(concluído em 2026-12-13)*
- Guardar no aparelho fila, música, posição, aleatório, repetição e efeito: a cada 5 s tocando, ao pausar e ao sair. Volta **pausado**.
- Só músicas salvas no app. Arquivo aberto avulso não volta.

#### 14.4 · Timer para dormir *(concluído em 2026-12-13)*
- 15, 30, 60 min, outro tempo ou "fim desta música". Abaixa o volume por 20 s e pausa. Mostra o tempo que falta e botão Desligar.
- A contagem fica no `MediaPlaybackService` (com a tela apagada, o relógio da página atrasa). Comando novo `sleepStop` pelo `MediaCommandScript`. Vale também no SoundCloud. Atalho na Bolha.

#### 14.5 · Letra da música *(concluído em 2026-12-13)*
- Arquitetura em camadas para não depender de um único site externo:
  1. **Camada 1 — 100% offline (sempre primeiro):** cache `.lrc` guardado no aparelho, leitura de letras embutidas nas tags do áudio (`USLT`/`SYLT`/`LYRICS`/`©lyr`) e opção de importar arquivo `.lrc` ou colar/editar letra manual.
  2. **Camada 2 — Legendas do vídeo (`yt-dlp`):** para músicas baixadas do YouTube sem letra local, poder aproveitar legendas sincronizadas do vídeo convertidas para `.lrc`.
  3. **Camada 3 — Online plugável (LRCLIB como padrão):** grátis e sem conta (6 de 8 buscas acharam letra sincronizada no teste de 2026-12-12), isolado atrás da interface `LyricsProvider` com endereço configurável opcional (pronto para espelho local ou outro provedor como NetEase se o público sair do ar).
  4. **Camada 4 — Opcional futuro no Estúdio PC (V3/V4):** gerar `.lrc` offline na RTX 3060 com Demucs (vocal) + Whisper.
- **Novo `lyrics.ts`** (funções puras): limpar título ("Official Video", "HD", "slowed + reverb"), escolher por nome e duração, ler o formato LRC.
- Painel com a linha atual em destaque; tocar numa linha vai até ela. Como a posição é a da música original, acompanha em 0,85x ou 1,28x sozinho.
- Música que já foi baixada lenta tem outra duração: ajustar pela proporção e botões "adiantar/atrasar".
- Guarda no aparelho para ver sem internet. "Não é esta" mostra outras opções. Busca ao abrir a letra; opção (desligada) de buscar ao baixar.
- Envia só nome da música e do artista. Nenhuma letra entra no repositório, nos testes ou nos docs (usar texto inventado).
- Pedidos no ritmo de 1 por segundo, com identificação do app.

#### 14.6 · Retrospectiva do mês *(concluído em 2026-12-13)*
- Usa o histórico da etapa 13.2, acrescentando segundos ouvidos e efeito usado. Horas, músicas, artistas, efeito favorito e dia em que mais ouviu.
- Imagem feita no celular (canvas) para salvar ou compartilhar. Nada é enviado.
- Só conta a partir do dia em que o histórico existir.

#### 14.7 · Fechamento *(concluído em 2026-12-13)*
- Docs, [ADR 011](decisoes/011-som-continuo-volume-retomada-timer-letras-e-retrospectiva.md), `CHANGELOG.md` (`v0.18.0-som-e-praticidade`) e versões (`0.13.0` / Android `versionCode = 22`, `0.18.0`).

### Verificação
- Automática: fila com próxima preparada e descartada, ganho nos limites, restauração com música apagada, timer, LRC inválido, título limpo, contas do mês.
- moto g05: silêncio medido em 10 trocas com a tela apagada; 0 falhas de som na transição; memória após 1 h; timer com tela apagada; letra em Slowed; fechar e abrir o app.
