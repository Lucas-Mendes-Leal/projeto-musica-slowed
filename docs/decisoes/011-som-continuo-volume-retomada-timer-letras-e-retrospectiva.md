# ADR 011 — Som contínuo, volume equilibrado, retomada, timer, letras e retrospectiva offline

**Status:** Aceita  
**Data:** 2026-12-13  
**Complementa:** [ADR 001](001-arquitetura-hibrida-e-limites-legais.md), [ADR 005](005-android-caminho-c-bolha-audioeffect.md) e [ADR 010](010-descoberta-offline-radio-rss-e-filas-guardadas.md)  
**Plano:** [`docs/plano-fases-11-14.md`](../plano-fases-11-14.md), Fase 14 (Etapas 14.1–14.7)

---

## Contexto

Com a base de playlists múltiplas e descoberta offline pronta (Fases 11–13), o maior espaço de melhoria no dia a dia do player Android era conforto auditivo e continuidade: eliminar pausas de vários segundos entre músicas, equilibrar volumes diferentes entre vídeos do YouTube e arquivos locais, retomar exatamente de onde a pessoa parou, oferecer timer confiável com tela apagada, exibir letra sincronizada e resumir o mês no aparelho sem enviar dados pessoais.

---

## Decisões

### 1. Passagem sem silêncio e transição suave opcional (Etapa 14.1)
- `localPlayer.ts` passou a preparar a próxima faixa da fila com `prepareNext(buffer)` cerca de 30 s antes do fim e disparar a troca no evento nativo de término.
- `trackAnalysisCache.ts` guarda BPM, perfil espectral, forma de onda e loudness por música no navegador/WebView para evitar reprocessamento repetido.
- **Memória e segurança:** há no máximo 1 faixa pré-carregada por vez, músicas acima de `600 s` não são pré-carregadas e mudanças na fila/repetição/timer descartam o buffer antigo. A transição suave opcional (2–12 s) soma os dois fluxos antes de um único *limiter* final para impedir saturação.

### 2. Mesmo volume entre faixas (Etapa 14.2)
- `rainTextures.ts` (`measureLoudnessLufs` / `computeNormalizationGainDb`) passou a descartar quadros em silêncio (abaixo do limiar relativo/absoluto) antes de calcular o ganho.
- O alvo é `-14 LUFS`, aplicado **antes** dos efeitos, limitado a no máximo `+6 dB` e protegido pelo *limiter* na saída. Começa ligado por padrão e pode ser desligado na hora sem pausar a música.

### 3. Tela inicial inteligente e continuar de onde parou (Etapa 14.3)
- `StartTabPlanner.kt` abre na aba **Playlists** quando há faixas salvas no aparelho e em **Arquivo Local** quando ainda não há.
- `PlaybackResumeStore.kt` + `playbackResume.ts` gravam com `.bak` atômico (a cada 5 s tocando, ao pausar e ao minimizar/fechar) fila, música atual, posição, modo aleatório, repetição e efeito. Apenas músicas salvas no app são restauradas — sempre **pausadas** — pulando para a próxima sobrevivente caso a faixa ativa tenha sido excluída; arquivos locais avulsos nunca entram na retomada.

### 4. Timer para dormir (Etapa 14.4)
- A contagem regressiva (`15`, `30`, `60 min`, tempo personalizado ou *"Fim desta música"*) roda no `MediaPlaybackService.kt` via relógio monotônico (`SystemClock.elapsedRealtime`), evitando atrasos quando o Android reduz o temporizador da página WebView com a tela bloqueada.
- Ao vencer, dispara `sleepStop` com abaixamento gradual de volume por `20 s` (no Arquivo Local e também via gancho no SoundCloud), atalho de desligar direto na Bolha Flutuante e cancelamento imediato sem vazar estado residual caso o usuário pause manualmente ou volte a tocar durante o *fade*.

### 5. Letra da música em camadas (Etapa 14.5)
- Arquitetura *offline-first* sem depender de serviço único pago:
  1. **Camada 1 (sempre primeiro, offline):** cache `.lrc` no aparelho (`LyricsStore.kt`), tags embutidas (`USLT`/`SYLT`/`LYRICS`/`©lyr`) e importação/edição manual de `.lrc`;
  2. **Camada 2 (legendas do vídeo):** extração automática com `--write-subs` no `yt-dlp` convertida de `.vtt`/`.srt` por `YouTubeSubtitleParser.kt`;
  3. **Camada 3 (online plugável):** `LyricsOnlineFetcher.kt` + `LyricsProvider`, com padrão gratuito `https://lrclib.net`, limite de `1` pedido/segundo, envio restrito a título/artista limpos (opção de buscar ao baixar **desligada por padrão**) e endereço configurável para espelho local ou provedor alternativo.
- Toque em qualquer linha leva a música ao ponto certo (acompanhando `0,85x` ou `1,28x`), com ajuste manual de atraso (`±0,5 s`), modo proporcional por duração e lista **Não é esta**.

### 6. Retrospectiva do mês 100% offline (Etapa 14.6)
- `PlayHistoryStore.kt` acrescenta `monthly_history.json` (com `.bak`, herança da data inicial da Etapa 13.2, fuso horário local do aparelho, trava contra picos `> 3600 s` por gravação e retenção de `18` meses).
- `playHistoryTracker.ts` acumula segundos reais corrigidos pela velocidade (`playbackRate` `0,5x–2,0x`), ignorando *seeks* e *loops*, e descarrega cada bloco ao trocar de efeito no meio da música.
- `monthlyRecap.ts` + `MonthlyRecapCard.tsx` geram estatísticas e cartão vetorial `1080×1350` diretamente no `<canvas>` do aparelho (horas, músicas, artistas unificados, efeito favorito e dia recorde), com gravação em `Pictures/SlowCore Studio` (`MediaStore`, após conferir cabeçalho mágico PNG) e compartilhamento seguro por `FileProvider` (`cache/shares/`).

---

## Verificação em aparelho real (`moto g05`, Android 15)
- **Etapas 14.1–14.4:** confirmados abertura inicial na aba **Playlists** com restauração pausada exata pós-`force-stop`, chave **Mesmo volume** ligada com ajuste automático e alternável sem pausa, e timer para dormir funcionando por duração e por fim de faixa sem travamentos.
- **Etapa 14.5:** durante o teste real, foram identificados e corrigidos dois gargalos de busca no mundo real — créditos `feat.`/`ft.` com prioridade para o canal do YouTube (`06246f2`) e truncamento no limite antigo de `512 KB` quando o LRCLIB respondia JSONs maiores (`~540 KB`, ampliado para `2 MB` em `4711ff9`). Validado em seguida com letra sincronizada ao vivo em *Slowed*, salto por toque de linha, ajuste `+0,5 s` e carga instantânea offline após `force-stop`.
- **Etapa 14.6:** validada em sessão real alternando `Slowed + Reverb` e `Nightcore` com *seek* manual `+40 s` ignorado, persistência pós-`force-stop`, renderização vetorial multicor no `<canvas>`, gravação de PNG íntegro na Galeria e disparo do seletor nativo via `FileProvider` sem `FileUriExposedException` (`0` erros fatais no `logcat`).
