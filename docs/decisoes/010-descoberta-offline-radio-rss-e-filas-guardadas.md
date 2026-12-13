# ADR 010 — Descoberta offline no Android: Rádio, RSS de canais, histórico local e Rádios guardadas

**Status:** Aceita  
**Data:** 2026-12-13  
**Complementa:** [ADR 001](001-arquitetura-hibrida-e-limites-legais.md) e [ADR 005](005-android-caminho-c-bolha-audioeffect.md)  
**Plano:** [`docs/plano-fases-11-14.md`](../plano-fases-11-14.md), Fase 13 (Etapas 13.1–13.5)

---

## Contexto

Quem ouve apenas músicas baixadas ou importadas no celular deixa de descobrir faixas novas. A Fase 13 precisava oferecer descoberta dentro da aba **Playlists** sem custo, sem servidores próprios, sem baixar músicas sozinho e sem enviar dados pessoais para terceiros sem consentimento claro.

### Avaliação das fontes (2026-12-12 e teste empírico de 2026-12-13)

| Fonte | Resultado observado | Decisão |
|---|---|---|
| Rádio do YouTube Music (`watch?v=ID&list=RDAMVM<ID>`) | Monta fila automática gratuita sem login; para faixas locais sem `videoId`, busca pública no YT Music | **Usada (13.1)** |
| RSS público de canal do YouTube (`feeds/videos.xml?channel_id=UC...`) | Responde sem chave de API nem autenticação; canais *Topic* podem retornar feed vazio | **Usada (13.3)** |
| MusicBrainz + ListenBrainz *(teste empírico de 20 artistas em 2026-12-13, `1,1 s` entre pedidos, `User-Agent` público)* | **Reprovada na meta (≥ 15/20):** `top-recordings-for-artist` e `metadata/lookup` do ListenBrainz retornaram **HTTP 401** (token obrigatório) e o MusicBrainz concluiu **3/20** (`16` respostas `503 search-shed` + `1` `503` em gravações) | **Fora · ativado Plano B (13.4)** |
| Deezer / Last.fm | Exigem aprovação prévia, proíbem cache/combinação ou exigem conta paga | **Fora** |

---

## Decisões

### 1. Rádio desta música (Etapa 13.1)
- `WebHandoffPlanner.planRadio` gera `https://music.youtube.com/watch?v=<videoId>&list=RDAMVM<videoId>` para faixas baixadas do YouTube e busca pública (`search?q=...`, `autoplayFirstResult = true`) para faixas importadas do celular sem `videoId`.
- Pausa o tocador local (`__SLOWCORE_ANDROID_CONTROL__.pause`) e grava `pendingWebHandoff` para abrir o YouTube Music já com o preset e ambientes ativos.

### 2. Histórico no aparelho e Ouvir de novo (Etapa 13.2)
- `PlayHistoryStore.kt` salva `play_history.json` (com `.bak` atômico via `SafeJsonFile`) **somente no aparelho**.
- `playHistoryTracker.ts` conta 1 reprodução por carregamento após **30 s ativos** (ou metade da duração em faixas < 60 s), ignorando pausas e avanços manuais (`seek`).
- **Descobrir · Ouvir de novo** lista faixas não ouvidas há **14 dias ou mais** (das mais tocadas para as menos) seguidas de faixas nunca tocadas, com data de atualização offline e botão **Limpar histórico** com confirmação.

### 3. Lançamentos via RSS com cache offline (Etapa 13.3)
- `PersonalPlaylistTrack.channelId` passa a guardar o `channel_id` (`UC...`) lido do `.info.json` no download.
- Faixas antigas sem `channelId` são completadas **no máximo 1 por ciclo** via `https://m.youtube.com/watch?v=<videoId>` (sem baixar o áudio de novo), usando `User-Agent` móvel padrão para evitar páginas bloqueadas de navegador não reconhecido.
- `ChannelReleasesStore.kt` lê até 12 canais no máximo a cada **12 h** e somente com conexão (`ACCESS_NETWORK_STATE`), usa parser XML protegido contra XXE, filtra *Shorts* e faixas já baixadas, ignora feeds vazios (*Topic*) e preserva o último cache em `channel_releases.json` para exibição offline.

### 4. Plano B — Guardar esta rádio offline no YouTube Music (Etapa 13.4)
- Como o teste empírico com 20 artistas falhou na meta (`3/20` + `401`), não há envio de nomes de artistas nem pedidos externos ao MusicBrainz/ListenBrainz.
- Na gaveta flutuante do **YouTube Music** (`youtubeMusicQueue.ts` + `floatingOverlay.ts`), o botão **Guardar esta rádio** lê localmente a fila aberta no player (até 50 músicas, limpando sufixos `- Topic`, `VEVO`, `Oficial`) e salva em `SavedRadioStore.kt` (`saved_radios.json`, até 12 rádios).
- Na seção **Descobrir → Rádios guardadas**, a pessoa consulta as filas sem internet, vê o selo `Já baixada` quando já tem a faixa salva e toca qualquer item direto no YT Music mantendo o efeito atual.

---

## Verificação em aparelho real (`moto g05`, Android 15)
- APK instalado mantendo os dados e faixas existentes intactos.
- Aba **Playlists** abriu **Descobrir** com `Ouvir de novo`, `Lançamentos` e `Rádios guardadas` visíveis e atualizou cache offline (`channel_releases.json`) sem exceções.
- Durante o teste no aparelho, identificamos e corrigimos o preenchimento de `channelId` para faixas antigas (o `www.youtube.com` retornava página reduzida de navegador não reconhecido e o trecho inicial de 512 KB cortava o campo em `m.youtube.com`; alterado para `m.youtube.com` com limite de 1,5 MB e *User-Agent* móvel).
- Na aba **YT Music**, a gaveta flutuante exibiu corretamente o botão **Guardar esta rádio** junto com os controles existentes.
