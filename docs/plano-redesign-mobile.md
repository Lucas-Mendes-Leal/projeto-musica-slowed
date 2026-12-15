# Plano de Redesign Mobile do APK (`D1`–`D6`) — status e próximos passos

> Documento de passagem de contexto entre agentes (Antigravity ↔ Claude Code ↔ Copilot CLI).
> Atualizado em **2026-12-15**. Trilha D1–D6 concluída; último commit `69fe6dd` (D6.2) + fechamento D6.3, já em `origin/main`.
> Ler junto com [`AGENTS.md`](../AGENTS.md), [`design.md`](design.md), [`plano-otimizacao-apk.md`](plano-otimizacao-apk.md) e [`processo.md`](processo.md).

---

## 1. Contexto rápido

- **O que é:** redesign visual e de usabilidade do APK Android (WebView `apps/extension/src/local-studio/` + bolhas nativas Kotlin em `apps/android/`).
- **Por que existe:** diagnóstico do usuário — o antigo `Arquivo Local` misturava ouvir + editar; a aba Playlists estava “sem sal” e cheia de texto; as 3 bolhas não tinham padrão visual e explicavam demais (“texto de desenvolvedor”).
- **Paleta (manter, usuário gosta): Dark Studio** — fundo `#0E1016`, card `#161A24`, borda `#262B3A`, violeta `#8B5CF6`, ciano `#06B6D4`, esmeralda `#10B981`, rosa favoritos `#EC4899`.
- **Aparelho de validação real:** `moto g05` (`ZF5252RSXK`, Android 15) via ADB + CDP do WebView.

## 2. Regras de trabalho desta trilha (combinadas com o usuário)

1. **Antes de implementar cada etapa:** mostrar **plano + protótipo visual** (HTML interativo), com **no mínimo 2 e no máximo 4 opções** — só o número de opções que realmente tiverem diferença relevante. Colocar o link do protótipo **no topo da resposta**.
2. Usuário escolhe (ou mistura opções) → implementar **uma micro-etapa por vez**.
3. **Nunca quebrar funcionalidade:** antes de mexer, mapear tudo que usa aquele componente; manter `data-*`, `aria-*` e rótulos usados pelos testes, ou atualizar os testes junto.
4. Textos em **português simples**, curtos e autoexplicativos; nada de jargão técnico na interface.
5. Cada micro-etapa só fecha com: `npm run check` verde + `npm run build:android-assets` + (se tocar Kotlin) Gradle `:app:testDebugUnitTest :app:assembleDebug` + validação no celular na micro-etapa de testes.
6. Conventional Commits (`feat(mobile): ...`, `feat(android): ...`). Nunca commitar `.claude/`, `apps/android/.kotlin/`, `apps/studio/backend/scripts/audio_qa_audit.py`, áudios/vídeos pessoais ou caminhos com nome de usuário.

## 3. Status das etapas

| Etapa | Escopo | Commits | Status |
|---|---|---|---|
| **D1** — Navegação e acesso à Bolha | 4 abas nativas (`Player`, `Playlists`, `Estúdio`, `Online`), atalho de 1 toque da Bolha no topo, novo mini-player fixo com barra fina de progresso e ações recolhíveis | `4b095bc`, `a8244f8` | ✅ Concluída e validada no celular |
| **D2** — Player × Estúdio | Tela Player limpa com barra `Letra / Fila / Mais` (Timer fica dentro de `Mais`); Estúdio em 3 sub-abas `Presets / Ajuste / Exportar`; correção do “Salvar preset”; rolagem automática dos painéis | `63e3dc0`, `a8959f4`, `12e6187` | ✅ Concluída e validada |
| **D3** — Aba Playlists (biblioteca) | Topo com chips `Playlists / Descobrir / Baixar`, menu `+`, alternância `Lista / Capas`, capas quadradas com degradê, textos de Download/Descobrir sem jargão | `193e659`, `1ee92aa` | ✅ Concluída e validada |
| **D4** — Dentro da playlist | Cabeçalho *hero* com capa grande + degradê, `Aleatório` / `Tocar`, menu `⋯` no topo, busca recolhível, linhas limpas e folha de ações por faixa (`Favoritar`, `Rádio`, `Fila`, `Salvar em Downloads`, `Tirar/Excluir`) | `f355de3`, `a98c30f` | ✅ Concluída e validada |
| **D5** — Padrão único das bolhas/overlays | Usuário escolheu **Opção A · Abas**. D5.1: bolhas nativas (`Outros apps` e `No App`) com cabeçalho unificado e abas `Efeitos / Mais`. D5.2: gaveta Web do YouTube/YT Music com cabeçalho `SlowCore`, pílula `Ativo/Desligado` e abas `Efeitos / Ações` (ponto de status de download na aba `Ações`); texto do card da Bolha enxugado. D5.3: validação real no celular | `6c0f8d9`, `11cf2c0` | ✅ Concluída e validada (D5.3 sem commit: só testes) |
| **D6** — Linguagem humana e polimento final | Ver seção 4 | `6468f64`, `69fe6dd` + D6.3 | ✅ Concluída e validada (2026-12-15) |

### Resultado da validação D5.3 (2026-12-14, `moto g05`)
- Gradle `:app:testDebugUnitTest :app:assembleDebug` → `BUILD SUCCESSFUL`; APK instalado.
- `npm run check` (antes do commit D5.2): `69` + `431` + `9` testes verdes.
- Bolha `Outros apps` e `No App` (com música tocando): abas `Efeitos` e `Mais` funcionando.
- Gaveta Web no YouTube: `Efeitos` ativa ao abrir, troca para `Ações` ok, sem estouro lateral (também com fonte do sistema em `1.35`).
- `logcat`: `FATAL EXCEPTION = 0`, `StrictMode = 0`.

## 4. Próxima etapa: D6 — Linguagem humana (“zero texto de desenvolvedor”) e polimento final

**Objetivo:** o app parecer feito para uso diário — textos curtos e autoexplicativos, sem jargão, com detalhes só sob demanda (ícone `?`).

**Micro-etapas planejadas:**
- ✅ `D6.1` — Auditoria e reescrita enxuta de **todos os textos do APK** (WebView React + strings Kotlin `apps/android/app/src/main/res/values/strings.xml`). **Feita em 2026-12-14** (tabela aprovada pelo usuário; conferida no `moto g05`). Ficou de fora só o erro técnico da Bolha ("indisponível: <exceção>"), que não chega à tela.
- ✅ `D6.2` — Polimento da aba `Online → Links`, modais, estados vazios e consistência geral. **Feita em 2026-12-15** (opções aprovadas: barra B, padrão de telas vazias e janelas B; conferida no `moto g05`). A barra Online virou uma linha só (YouTube, YT Music, SoundCloud, Bandcamp, Colar link) que se esconde numa faixa fina e lembra a escolha; telas vazias seguem `EmptyState`; nova playlist, escolher músicas e backup sobem de baixo (`BottomSheet`); janelas nativas usam `ThemeOverlay.SlowCore.Dialog` sem o véu roxo do Material 3.
- ✅ `D6.3` — Testes completos (unitários + estabilidade P5/P6 no celular) + atualização do [`design.md`](design.md) com o padrão final. **Feita em 2026-12-15:** regra de mostrar/esconder a barra Online virou função testada (`OnlineBarLayout`); padrão final registrado na [seção 9 do `design.md`](design.md#9-padrão-final-do-app-no-celular-redesign-d1d6).

### Resultado da validação D6.3 (2026-12-15, `moto g05`)
- `npm run check`: `69` + `444` + `9` testes verdes; `package:mobile` e `build:android-assets` ok; Gradle `:app:testDebugUnitTest :app:assembleDebug` com `189` testes e `0` falhas.
- Abertura do zero (`am start -W`): `3,7 s`, igual à P6. A música pausada volta ao mini tocador depois de fechar o app à força (leva alguns segundos para carregar).
- Música tocando sem parar ao trocar Player → Estúdio → Online → Playlists → Online.
- Barra Online escondida continua escondida depois de fechar o app à força; um toque na faixa traz de volta.
- Bolha abre e fecha pela ponte; janela nativa de link recebido na cor `studio_card`.
- Fonte do sistema em `1,35`: barra Online numa linha (desliza), tela vazia e janela de escolher músicas sem rolagem para o lado (`411/411`). Fonte voltou para `1,0`.
- `logcat`: `FATAL EXCEPTION = 0`, `ANR = 0`, `StrictMode = 0`.
- Os scripts antigos `verify_p*.ps1` da P6 não estão no repositório; a bateria acima foi refeita por `adb` + CDP.

**Pontos já observados nas capturas da D5.3 (candidatos para D6.1):**
- Bolha `Outros apps`: título `SlowCore · Outros apps` aparece cortado como `SlowCore · Ou...` (divide a linha com `Ativo` e `—`).
- Bolha `Outros apps`: aviso laranja `Dê play (ou troque de faixa) no app de mú...` cortado em 1 linha.
- Estúdio: título `PRESETS RÁPIDOS (1 CLIQUE)` — linguagem de PC (“clique”) num app de toque.
- Bolha `Outros apps` → aba `Mais`: rótulo `Tom ao vivo (beta)` e texto auxiliar a revisar.

**Lembrete de processo:** antes de codar a D6, apresentar plano + protótipo visual (2 a 4 opções se houver escolha de design real; se for só reescrita de texto, mostrar tabela “antes → depois” para aprovação).

## 5. Como validar (comandos)

Na raiz `C:\projetos\projeto-musica-slowed` (PowerShell 5.1 — usar `;` e `$LASTEXITCODE`, não `&&`):

```powershell
npm run check; if ($LASTEXITCODE -eq 0) { npm run build:android-assets }
```

APK (em `apps/android`):

```powershell
$env:JAVA_HOME = "$env:LOCALAPPDATA\Programs\jdk-17.0.21.1+2"
& "$env:LOCALAPPDATA\Programs\gradle-8.10.2\bin\gradle.bat" :app:testDebugUnitTest :app:assembleDebug --no-daemon
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" -s ZF5252RSXK install -r app\build\outputs\apk\debug\app-debug.apk
```

Dicas de teste no celular (aprendidas na D5.3):
- A ponte JS `window.SlowCoreAndroid` só aceita `openFloatingBubble()` / `closeFloatingBubble()` a partir do WebView local (`appassets.androidplatform.net`); chamar `openFloatingBubble()` com a bolha já aberta **expande** o painel.
- `uiautomator dump` **não enxerga** as janelas de overlay da bolha; usar `adb shell dumpsys window windows` (janela `APPLICATION_OVERLAY` de ~504 px de largura) para achar o painel e tocar por coordenadas.
- Nunca usar `appops`/comandos para conceder `SYSTEM_ALERT_WINDOW`; se faltar permissão, pedir ao usuário.
- Sempre restaurar `adb shell settings put system font_scale 1.0` ao final.

## 6. Depois da trilha D

- **Pendência D — Envio de playlists e músicas entre Desktop e APK** (planejada, detalhes em [`plano-otimizacao-apk.md`](plano-otimizacao-apk.md#próximos-passos-opcionais)): pacote `.zip` com dedupe por SHA-256, sincronização por Wi-Fi local (QR/PIN) com o Estúdio V3 e playlists unificadas no Desktop.
- ✅ Release no GitHub com o APK redesenhado: `v0.20.0-redesign-mobile` (2026-12-15), APK `0.20.0` (`versionCode 24`) `arm64-v8a` e universal + pacotes móveis.
