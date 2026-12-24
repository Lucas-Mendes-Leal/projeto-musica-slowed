# AGENTS.md — SlowCore Studio (`projeto-musica-slowed`)

Ecossistema pessoal gratuito, 100% local e open-source para criar versões *Slowed + Reverb*, *Nightcore*, *Sped Up* e variações de músicas de forma automática ou manual.

- **V1:** Extensão de navegador (Chrome / Edge, Manifest V3) para ouvir ao vivo no YouTube e YouTube Music + aba dedicada **Arquivo Local** para transformar e exportar áudios do PC.
- **V2:** **SlowCore Studio Mobile (Android)** — suporte ao YouTube Mobile (`m.youtube.com`), botão flutuante + gaveta lateral (*Shadow DOM*), pacotes `.crx` (Edge Canary / Quetta) e `.xpi` (Firefox Android), PWA offline para músicas do celular e wrapper Android (APK) opcional.
- **V3:** Estúdio Web Local (`Python` + `React`) com processamento em lote, análise musical (Auto-BPM) e exportador de vídeo MP4 (1080p) pronto para o YouTube.
- **V4:** Separação automática de voz e instrumentos na GPU local (`RTX 3060 12 GB`) + troca de estilo (Jazz/Remix offline) + expansão para novos players web (SoundCloud, Bandcamp e players HTML5).

---

## Retomada de contexto em nova sessão
1. Ler [`docs/processo.md`](docs/processo.md), [`docs/spec.md`](docs/spec.md), [`docs/arquitetura-v1.md`](docs/arquitetura-v1.md), [`docs/plano.md`](docs/plano.md), [`docs/plano-fases-11-14.md`](docs/plano-fases-11-14.md) (próximas fases, já planejadas), [`docs/plano-app-nativo.md`](docs/plano-app-nativo.md) (app Android nativo em Kotlin, Fase 18: **é o trabalho atual; começar pela seção "Onde paramos"**), [`docs/players-web-e-drm.md`](docs/players-web-e-drm.md) e (para trabalho no app móvel/telas) [`docs/plano-android-v2-5.md`](docs/plano-android-v2-5.md) + [`docs/design.md`](docs/design.md).
2. Consultar o `ai-memory` passando **sempre** `workspace = "default"` e `project = "projeto-musica-slowed"` (nunca depender de projeto implícito), checando se há handoff pendente (`memory_handoff_list` / `memory_handoff_accept`) e decisões recentes (`memory_recent`).
3. Não criar `memoria.md` nem `handoff.md`; persistir histórico, decisões e passagem de bastão no `ai-memory` e no Git.

---

## Regras invioláveis do projeto
- **Custo zero e 100% local:** zero APIs pagas ou servidores pagos obrigatórios. A V1 (Desktop) e a V2 (Mobile/PWA) rodam inteiramente no navegador (*Web Audio API*); a V3 roda localmente em `Python` + `FFmpeg` + `pedalboard` + `librosa`; a V4 usa `Demucs` e modelos musicais open-source localmente na GPU NVIDIA RTX 3060 (12 GB VRAM).
- **Legalidade e segurança para repositório público:** nunca incluir contorno ou quebra de DRM (ex.: Widevine no Spotify Web). Processar apenas:
  1. Áudio ao vivo dentro das APIs padrão do navegador;
  2. Arquivos locais fornecidos pelo próprio usuário.
  Usar apenas simulações de sala (*Impulse Responses*) geradas por código ou com licença livre (`CC0` / `MIT`) devidamente atribuída.
- **Qualidade de áudio e proteção auditiva:** toda cadeia de áudio deve incluir proteção contra distorção e estouro de volume (*limiter* / normalização); no modo Automático, respeitar limites seguros de velocidade e tom conforme o ritmo (*BPM*) e aplicar filtro suave anti-chiado no *Nightcore*.
- **Fonte única de presets:** o catálogo de presets e as fórmulas do modo Automático ficam centralizados em `packages/audio-presets/` e são compartilhados entre a Extensão Desktop (V1), o pacote Mobile/PWA (V2) e o Estúdio Local (V3).
- **Português simples:** responder ao usuário e redigir rótulos de interface em português claro; quando um termo técnico de áudio for necessário, explicar brevemente.
- **Privacidade e higiene de repositório público:** nunca commitar arquivos de áudio ou vídeo pessoais (`*.mp3`, `*.wav`, `*.flac`, `*.mp4`, etc.), bancos SQLite locais (`data/`), `.env`, contatos pessoais (e-mail, telefone), scripts locais de auditoria com nomes de faixas comerciais (ex.: `apps/studio/backend/scripts/audio_qa_audit.py`, mantido intencionalmente não rastreado) ou caminhos absolutos contendo nome de usuário do Windows (usar `%LOCALAPPDATA%` ou caminhos relativos).

---

## Stack técnica alvo
- **Pacote compartilhado (`packages/audio-presets/`):** TypeScript + JSON Schema + Vitest.
- **V1 — Extensão Chrome / Edge MV3 (`apps/extension/`):** TypeScript + React 18 + Vite + Tailwind CSS + CRXJS + *Web Audio API* + Vitest.
- **V2 — Mobile Android (`apps/extension/` + PWA):** suporte a `m.youtube.com`, gaveta flutuante em *Shadow DOM*, empacotamento `.crx` (Edge Canary / Quetta) e `.xpi` (Firefox Android), *Web App Manifest* + *Service Worker* offline + *Media Session API* (e APK Android opcional).
- **V3 — Estúdio Web Local (`apps/studio/`):**
  - *Backend:* Python 3.12 (`FastAPI`, `SQLAlchemy 2.0`, `Alembic`, `SQLite`, `FFmpeg`, `pedalboard`, `librosa`, `pytest`, `ruff`).
  - *Frontend:* React 18 + TypeScript + Vite + Tailwind CSS + Vitest.
- **V4 — IA Local na GPU:** `Demucs` + modelos de troca de estilo rodando localmente na RTX 3060 (12 GB VRAM) para separação de voz/instrumentos (*stems*) e reimaginação offline.

---

## Estrutura de pastas
- `docs/`: manual para criar estilos novos na troca de estilo por IA ([`manual-novo-estilo.md`](docs/manual-novo-estilo.md)), especificação ([`spec.md`](docs/spec.md)), arquitetura técnica ([`arquitetura-v1.md`](docs/arquitetura-v1.md)), plano por micro-etapas ([`plano.md`](docs/plano.md)), plano Android Caminho C ([`plano-android-v2-5.md`](docs/plano-android-v2-5.md)), players web/DRM ([`players-web-e-drm.md`](docs/players-web-e-drm.md)), processo de trabalho e testes ([`processo.md`](docs/processo.md)), diretrizes visuais ([`design.md`](docs/design.md)) e ADRs em [`docs/decisoes/`](docs/decisoes/).
- `packages/audio-presets/`: definições de presets, limites seguros e cálculos do modo Automático (fonte única entre Extensão, Mobile, Estúdio e app nativo; `schema/*.json` são as cópias que o Python e o Kotlin leem).
- `packages/audio-reference/`: sinais de teste gerados por código e medidas para comparar o som do motor web com o nativo (Fase 18).
- `apps/extension/`: código-fonte da Extensão Desktop/Mobile MV3 + aba Arquivo Local + Modo Compatibilidade `tabCapture`/Offscreen (`src/offscreen/`, `src/compat/`) + empacotamento `.crx`/`.xpi` + ponte WebView (`src/android/`).
- `apps/android/`: build Gradle dos apps Android, compilados localmente ou via CI [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml): `:app` (app atual, casca Kotlin em volta do WebView: `MainActivity`, `MediaPlaybackService`, `LocalWavSaver`) `:nativo` (app nativo em Kotlin + Compose da Fase 18, `com.slowcore.nativo`, instalado ao lado; toca pelo `PlaybackService` do Media3) `:core:audio` (motor de som do app nativo: C++17 puro em `src/main/cpp/engine`, JNI e o processador do Media3) `:core:presets` (catálogo Kotlin gerado a cada build de `packages/audio-presets/schema`) `:core:data` (dados em Kotlin puro dos dois apps: playlists, histórico, letras, backup) `:core:services` (downloads com youtubedl, ponte com o PC, importação, `PersonalPlaylistManager`) e `:core:effects` (`AudioEffect`, Modo Estúdio com o C++ e a Bolha, que fala com o tocador do app pela interface `BubbleHost`); os três mantêm os pacotes `com.slowcore.studio.*`.
- `apps/studio/`: código-fonte do Estúdio Web Local — backend Python e frontend React (V3/V4).
- `data/`: banco SQLite local, logs e cache temporário (100% ignorado no Git).

---

## Fluxo de trabalho
- Avançar uma micro-etapa por vez conforme `docs/plano.md`, `docs/plano-android-v2-5.md` e `docs/processo.md`.
- Rodar os testes automatizados (`npm run check`, `npm run package:mobile` e `npm run build:android-assets` na raiz; `pytest` + `ruff` em `apps/studio/backend`) e a checagem de privacidade/higiene antes de concluir qualquer entrega.
- Usar **Conventional Commits** (`feat`, `fix`, `test`, `refactor`, `docs`, `chore`, `style`, `perf`).
- **Política de commit e push:** o **Antigravity** (coordenador) tem autorização do usuário para executar `git commit` e `git push origin main` ao concluir cada micro-etapa com testes verdes e privacidade/higiene conferida; o **GitHub Copilot CLI** permanece bloqueado para `git push` e o **Claude** só faz commit/push se autorizado na conversa atual (ver [`docs/decisoes/003-testes-commits-e-qualidade.md`](docs/decisoes/003-testes-commits-e-qualidade.md)).
- Caminho canônico fora do OneDrive: `C:\projetos\projeto-musica-slowed`.
- Fluxo multi-agente:
  - **Antigravity:** coordenador, arquiteto, definição de contratos, UI/UX, revisão de `git diff` e testes finais.
  - **GitHub Copilot CLI:** executor de tarefas fechadas com contrato explícito via `%LOCALAPPDATA%\GitHubCopilotCLI\copilot.exe` (sempre com `--deny-tool "shell(git push)"` ou em `git worktree` isolado).
  - **Claude Pro:** revezamento de cota atuando na mesma pasta via `CLAUDE.md` + `ai-memory`.
  - Nunca editar o mesmo arquivo em paralelo e sempre revisar `git diff` + testes antes de aceitar alterações (ver [`docs/decisoes/002-fluxo-multi-agente-e-repositorio.md`](docs/decisoes/002-fluxo-multi-agente-e-repositorio.md)).
