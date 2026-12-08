# Guia de Contribuição — SlowCore Studio

Obrigado por querer contribuir com o **SlowCore Studio**! Este projeto é gratuito, 100% local e open-source ([licença MIT](LICENSE)), desenhado para transformar músicas no navegador, no Android e em estúdio local sem depender de serviços pagos nem comprometer privacidade ou direitos autorais.

---

## 1. Regras Invioláveis do Projeto

Antes de escrever código ou abrir um *Pull Request*, confira os pilares do repositório (detalhes em [`docs/decisoes/001-arquitetura-hibrida-e-limites-legais.md`](docs/decisoes/001-arquitetura-hibrida-e-limites-legais.md)):

1. **Custo zero e 100% local:** nenhuma API paga, login obrigatório ou envio de áudio para nuvem.
2. **Zero contorno de DRM e zero *downloaders*:** nunca adicione ferramentas para baixar áudio protegido de terceiros ou contornar DRM (*Widevine/EME*, como Spotify Web, Apple Music, TIDAL ou Deezer). A extensão opera apenas sobre as APIs padrão do navegador (*Web Audio API*), e o Estúdio processa somente arquivos locais do próprio usuário (veja [`docs/players-web-e-drm.md`](docs/players-web-e-drm.md)).
3. **Qualidade e proteção auditiva:** toda cadeia DSP deve preservar *limiter* contra distorção (*clipping*), normalização segura e respeito aos limites de velocidade/tom em `packages/audio-presets/`.
4. **Fonte única de presets (paridade TypeScript × Python):** o catálogo dos **13 presets oficiais**, limites seguros e fórmulas do **Modo Automático** moram em [`packages/audio-presets/`](packages/audio-presets/). Qualquer mudança ali exige atualização espelhada e teste de paridade no backend Python.
5. **Português simples e acessibilidade:** rótulos de interface e textos voltados ao usuário final devem ser escritos em português claro (com explicação curta caso algum termo técnico como *BPM*, *reverb* ou *limiter* apareça), e cor nunca deve ser a única forma de transmitir um estado.
6. **Higiene rigorosa de repositório público:** nunca faça commit de arquivos de áudio/vídeo reais (`*.mp3`, `*.wav`, `*.flac`, `*.mp4`, etc.), bancos SQLite locais (`data/`), `.env`, chaves privadas (`.pem`/`.keystore`), e-mails pessoais ou caminhos absolutos do Windows com nome de usuário (prefira `%LOCALAPPDATA%` ou caminhos relativos).

---

## 2. Pré-requisitos e Setup do Ambiente

### Base (Extensão V1/V2 + Estúdio V3)
- [Node.js](https://nodejs.org/) **20+** e `npm`
- **Python 3.12+**
- **FFmpeg** com suporte a `librubberband` (ex.: no Windows via `winget install --id Gyan.FFmpeg -e`)

### Opcionais (V4 GPU e Android APK)
- **GPU NVIDIA (CUDA 12.8)** para `Demucs` e `ACE-Step 1.5 Turbo` na aba **Modo Produtor (GPU)**
- **JDK 17 + Android SDK (API 35)** caso queira compilar o APK em `apps/android/` localmente (ou use o workflow do GitHub Actions)

### Instalação em uma máquina limpa
```bash
git clone https://github.com/Lucas-Mendes-Leal/projeto-musica-slowed.git
cd projeto-musica-slowed

# 1. Dependências JS/TS dos workspaces (packages/audio-presets, apps/extension, apps/studio/frontend)
npm install
npm run build

# 2. Ambiente Python do Estúdio Local
py -3.12 -m venv apps/studio/backend/.venv
apps\studio\backend\.venv\Scripts\pip.exe install -e "apps/studio/backend[dev]"
```

Para habilitar **IA local na GPU (RTX 3060 / CUDA 12.8)** dentro da `.venv`:
```powershell
apps\studio\backend\.venv\Scripts\pip.exe install torch==2.8.0 torchaudio==2.8.0 --index-url https://download.pytorch.org/whl/cu128
apps\studio\backend\.venv\Scripts\pip.exe install -e "apps/studio/backend[dev,gpu]"
```

Para subir backend + frontend com recarga automática (*hot reload*) durante o desenvolvimento:
```bash
py start_app.py --mode dev
```

---

## 3. Mapa Rápido da Arquitetura

| Pacote / Pasta | Responsabilidade |
|---|---|
| [`packages/audio-presets/`](packages/audio-presets/) | Fonte única de verdade: tipos, schema JSON, 13 presets oficiais, `clampAudioSettings`, `computeAutoSettings` e adaptação espectral. |
| [`apps/extension/`](apps/extension/) | Extensão Manifest V3 (Chrome, Edge, Firefox Android `.xpi` e `.crx`), grafo *Web Audio API*, detector de BPM/FFT, popup, gaveta *Shadow DOM* e aba **Arquivo Local**. |
| [`apps/android/`](apps/android/) | Wrapper nativo Kotlin para Android (`Arquivo Local` offline em segundo plano via `ForegroundService` + abas WebView YouTube / YT Music). |
| [`apps/studio/backend/`](apps/studio/backend/) | API FastAPI, SQLite + Alembic, motor DSP (`FFmpeg + Rubberband + pedalboard + librosa`), fila em lote, exportador MP4 1080p e Modo Produtor (`Demucs` + `ACE-Step 1.5`). |
| [`apps/studio/frontend/`](apps/studio/frontend/) | Interface React 18 + Tailwind CSS do Estúdio Web Local (Estúdio, Modo Produtor GPU, Fila em Lote, Vídeo YouTube e Presets JSON). |

---

## 4. Testes e Validações Obrigatórias

Todo teste automatizado de áudio deve gerar **sinais sintéticos em código** (senoides, pulsos de batida em BPM conhecido ou acordes programáticos em diretório temporário) — **nunca** dependa de arquivos `.mp3`/`.wav` externos para a suíte passar.

### Comandos antes de abrir um Pull Request

```bash
# 1. Build, TypeScript e testes Vitest em todos os workspaces JS/TS
npm run check

# 2. Lint e testes do backend Python (inclui paridade JSON + Auto-BPM TS x Python)
apps\studio\backend\.venv\Scripts\ruff.exe check apps\studio\backend
apps\studio\backend\.venv\Scripts\pytest.exe apps\studio\backend\tests

# 3. Se alterou apps/extension ou packages/audio-presets: validar empacotamento mobile e Android
npm run package:mobile
npm run build:android-assets
```

### Conferência visual e responsividade
Sempre que alterar telas React ou estilos CSS, confira nas larguras previstas em [`docs/processo.md`](docs/processo.md):
- **Popup da extensão:** `~380 px` sem rolagem horizontal;
- **Gaveta mobile (`m.youtube.com`):** `360–430 px` com alvos de toque confortáveis;
- **Aba Arquivo Local e Estúdio Web:** `1366`, `1024`, `768` e `390 px`.

### Checklist de privacidade antes do commit
1. Confira `git status`: nenhum `.mp3`, `.wav`, `.flac`, `.mp4`, `data/`, `.env` ou `.pem` listado para rastreamento.
2. Pesquise no `git diff` por caminhos locais contendo nome de usuário, e-mails pessoais ou nomes de músicas protegidas por direitos autorais.
3. Confirme que links internos nos `.md` funcionam com caminhos relativos.

---

## 5. Padrão de Commits e Fluxo de PR

Seguimos **Conventional Commits**:

```text
<tipo>(<escopo>): <descrição curta no imperativo>
```

- **Tipos permitidos:** `feat`, `fix`, `test`, `refactor`, `docs`, `chore`, `style`, `perf`.
- **Exemplos:**
  - `feat(presets): ajusta filtro passa-altas para reverb limpo`
  - `fix(extension): evita reconectar WeakMap em troca SPA no SoundCloud`
  - `docs(readme): adiciona exemplos visuais sintéticos do exportador MP4`

Mais detalhes sobre decisões históricas estão documentados nas ADRs em [`docs/decisoes/`](docs/decisoes/).
