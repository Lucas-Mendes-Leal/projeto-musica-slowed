# SlowCore Studio (`projeto-musica-slowed`)

Ecossistema gratuito, 100% local e open-source para criar versões **Slowed + Reverb**, **Nightcore**, **Sped Up** e variações de áudio de forma **automática ou manual**.

> **Status atual:** **`v0.6.0-android-overlay`** — Fases V1 a V4 concluídas (Extensão Desktop & Mobile/APK + Estúdio Web Local/Vídeo MP4 + **Modo Produtor Demucs & Troca de Estilo Offline `ACE-Step 1.5 Turbo` na RTX 3060** + **Players Web opcionais / DRM** + **Portfólio e Guia de Contribuição**) e **Fase 5 Android (Caminho C, sem root)** concluída: *Compartilhar → SlowCore*, aba **Web / Links**, controles na tela bloqueada, fila offline e **Bolha Flutuante** com Reverb/Graves/EQ por cima de outros apps. Veja [`CHANGELOG.md`](CHANGELOG.md).

---

## Visão Geral

Em vez de aplicar apenas uma velocidade fixa igual para toda música, o **SlowCore Studio** combina reprodução em tempo real no navegador e processamento de áudio local de alta fidelidade com análise de ritmo (*BPM*), proteção contra distorção e evolução gradual para exportação de vídeos prontos para o YouTube.

### O que o projeto entrega por fase

- **V1 — Extensão Chrome / Edge (Manifest V3) + Aba Arquivo Local**
  - Transforma áudio ao vivo no **YouTube**, **YouTube Music** e — mediante permissão opcional por site — **SoundCloud**, **Bandcamp** e players HTML5 com **19 presets calibrados** (`Slowed + Reverb`, `Super Slowed`, `Ultra Slowed`, `Daycore`, `Nightcore`, `Sped Up`, `Lo-Fi Vinil`, `Quarto ao Lado`, `Debaixo d'Água`, `Rádio Antigo`, `Bass Boosted`, `8D Audio`, `Shopping Vazio`, `Show ao Vivo`, `Phonk`, `Fita Cassete`, `Chuva`, `Tempestade` e `Normal`), incluindo reverb limpo sem embolar graves (`190 Hz` na cauda) e calibração espectral automática na aba **Arquivo Local**.
  - **Misturar com ambiente** *(Fase 6)*: junta um preset de velocidade (Slowed, Nightcore, Sped Up...) com um ambiente (Debaixo d'Água, Phonk, Chuva...), por exemplo "Nightcore + Debaixo d'Água", com regras seguras (um só eco, anti-chiado do Nightcore mantido). Funciona no popup, na gaveta flutuante, no Arquivo Local, no APK e no Estúdio V3.
  - **Até 2 ambientes** *(Fase 7)*: por exemplo "Slowed + Reverb + Bass Boosted + Chuva". Um ambiente por grupo (Timbre, Lugar, Grave, Fita, Chuva), e os pares que brigam ficam apagados com o motivo (ex.: Rádio Antigo + Bass Boosted). Um **personalizado salvo de Slowed/Nightcore** também recebe ambiente, e **Nenhum** volta a ele.
  - **Fita Cassete, Chuva e Tempestade:** a fita oscila e chia de leve; a chuva e a tempestade são gravações reais em domínio público (CC0, créditos em [`apps/extension/public/textures/CREDITOS.md`](apps/extension/public/textures/CREDITOS.md)) que acompanham o volume da música, uns 14 LU abaixo dela.
  - Modo manual com controle de velocidade, acoplamento de tom (*efeito fita* vs. tom independente), ambiente de reverb, reforço de graves, corte de graves, abafamento/anti-chiado e calor analógico de vinil.
  - Aba interna **Arquivo Local** para abrir `.mp3`, `.wav` ou `.flac` do PC, estimar o BPM automaticamente, comparar original vs. efeito e exportar em `.wav`.
  - Memória de preset por música e atalhos de teclado.

- **V2 — SlowCore Studio Mobile (Android)**
  - Suporte ao YouTube Mobile (`m.youtube.com`) com **botão flutuante e gaveta lateral** (*Shadow DOM*) sensível ao toque para trocar entre os **19 presets** e ajuste fino sem abrir menus escondidos.
  - Empacotamento mobile para navegadores Android com extensões (**Edge Canary / Quetta** `.crx` e **Firefox Android / Nightly** `.xpi`) + guia passo a passo de instalação.
  - **App Android próprio (APK em Kotlin, Etapa 2.4):** abas **Arquivo Local** (100% offline com serviço em segundo plano e salvamento na pasta `Downloads/`), **YouTube** (`m.youtube.com`) e **YT Music** (`music.youtube.com`).
  - **Fase 5 — Caminho C (sem root):** atalho **Compartilhar → SlowCore Studio**, aba **Web / Links** (SoundCloud, Bandcamp, HTML5), Play/Pause na tela bloqueada, **fila offline** de várias músicas, **Seus salvos** na gaveta e a **Bolha Flutuante** que aplica Reverb, Graves e EQ (com *limiter*) por cima de outros apps de música que anunciam sua sessão de áudio (verificado no YouTube Music) usando só `AudioEffect` oficial do Android — sem quebrar DRM.
  - **Fase 8 — Bolha com até 2 ambientes:** os chips da Bolha misturam até 2 ambientes sobre outros apps (ex.: "Lo-Fi Vinil + Bass Boost"), com chips novos **Shopping Vazio**, **Show ao Vivo**, **Phonk**, **Chuva** e **Tempestade**. A chuva toca **ao lado** da música, sem fazer o Spotify, o YouTube Music ou o YouTube pausarem, e pausa junto com eles.
  - **Fase 5C — Modo Estúdio na Bolha (sem root):** muda o **tom ao vivo** da música de outro app (Slowed −2,8 / Nightcore +4,3), **acompanha a velocidade escolhida no próprio YouTube** (0,75× vira um Slowed de verdade) e faz o **Slowed de verdade a 0,85×** sobre o YouTube Music com a “bomba de buffer”. Usa a captura padrão do Android com o aviso **Iniciar**, silencia o original e toca a cópia com *limiter*; nada é gravado nem enviado. O Spotify bloqueia a cópia e o app avisa.
  - *(Opcional)* PWA offline na web para uso futuro fora do APK Android (ex.: iOS), pois no Android o APK nativo já entrega reprodução e exportação 100% offline.

- **V3 — Estúdio Web Local (`Python + FastAPI + React`) + Exportador de Vídeo MP4**
  - Motor de estúdio com `FFmpeg`, `Rubberband`, `librosa` (Auto-BPM) e `pedalboard` (reverb e normalização em `-14 LUFS`).
  - Processamento em lote preservando metadados e capa.
  - Gerador de vídeo **MP4 1080p** (capa/GIF + fundo estilizado + onda sonora animada + sugestão de título/créditos) pronto para publicar no YouTube.

- **V4 — IA Local na GPU (`RTX 3060`) + Novos Players Web**
  - Separação local de voz, bateria, baixo e instrumentos (*Demucs*) para aplicar reverb inteligente sem embaralhar a batida.
  - Troca de estilo offline para arquivos do PC (ex.: versões **Jazz**, **Lo-Fi**, **Bossa Nova** ou **Synthwave** com **ACE-Step 1.5 Turbo** rodando localmente na RTX 3060 em `48 kHz` com *vocal pocket*).
  - Suporte opcional por site na extensão para **SoundCloud**, **Bandcamp** e players HTML5 padrão, com documentação dos limites de DRM em [`docs/players-web-e-drm.md`](docs/players-web-e-drm.md).

---

## Demonstração Visual

> Todas as telas e animações abaixo foram capturadas utilizando exclusivamente faixas musicais e artes de capa **100% sintéticas**, geradas por código em laboratório local para demonstrar o funcionamento real sem incluir material protegido por direitos autorais.

### Fluxo completo no Estúdio Web Local e Exportador MP4 (1080p)

| Alternância de presets e abas do Estúdio | Resultado real do vídeo MP4 (1080p) com onda sonora |
| :---: | :---: |
| ![Demonstração do fluxo no SlowCore Studio](docs/assets/demo-studio-workflow.gif) | ![Demonstração de vídeo MP4 com capa e onda animada](docs/assets/demo-youtube-video-export.gif) |

### Capturas por módulo

#### 1. Estúdio Web Local — Calibração Auto-BPM, Waveform e 16 Presets
![Estúdio Web Local com calibração automática e waveform](docs/assets/studio-workspace.png)

#### 2. Modo Produtor (GPU RTX 3060) — Separação `Demucs` & Troca de Estilo `ACE-Step 1.5`
![Modo Produtor GPU com separação Demucs e estilos offline](docs/assets/studio-producer-gpu.png)

#### 3. Exportador de Vídeo MP4 (1080p) — Prévia 16:9 e Sugestão de Créditos
![Exportador de Vídeo MP4 1080p e créditos YouTube](docs/assets/studio-video-exporter.png)

#### 4. Extensão do Navegador — Ao Vivo (YouTube Music) e Permissões Opcionais / DRM
![Popup da extensão ao vivo e permissões opcionais com aviso DRM](docs/assets/extension-popup-and-sites.png)

#### 5. Aba Arquivo Local (100% Offline no Navegador & App Android)
![Aba Arquivo Local offline com detecção de BPM e exportação WAV](docs/assets/local-studio-offline.png)

---

## Como instalar e usar a V1 localmente (Chrome / Edge)

### Pré-requisitos
- [Node.js](https://nodejs.org/) **20+** e `npm` instalados.

### 1. Clonar e compilar os pacotes
```bash
git clone https://github.com/Lucas-Mendes-Leal/projeto-musica-slowed.git
cd projeto-musica-slowed
npm install
npm run build
```
> Para rodar build, checagem de tipos e todos os testes automatizados juntos, execute `npm run check`.

### 2. Carregar a extensão no navegador
1. Abra `chrome://extensions` (Google Chrome) ou `edge://extensions` (Microsoft Edge).
2. Ative a opção **Modo do desenvolvedor** (*Developer mode*).
3. Clique em **Carregar sem compactação** (*Load unpacked*).
4. Selecione a pasta **`apps/extension/dist`** dentro do repositório.

### 3. Como usar no dia a dia
- **Ao vivo no navegador:** abra uma música no **YouTube** ou **YouTube Music**, clique no ícone do **SlowCore Studio** e escolha um dos **19 presets**. Para usar também no **SoundCloud**, **Bandcamp** ou em outros players HTML5, abra a aba desejada e clique em **Ativar SlowCore neste site** no popup (ou gerencie em **Sites extras**). Em sites com Widevine por software no Chrome/Edge para PC (ou sites com bloqueio CORS), há ainda o botão opcional **Ativar Modo Compatibilidade (Beta)** sob demanda — veja detalhes e limitações em [`docs/players-web-e-drm.md`](docs/players-web-e-drm.md).
  - **Misturar com ambiente:** com Slowed, Nightcore ou outro preset de velocidade ligado (ou um personalizado salvo de Slowed/Nightcore), escolha **até 2 ambientes** na fileira **Misturar com ambiente** (no popup ou na gaveta). Tocar de novo desmarca; o que não combina fica apagado, com o motivo ao passar o mouse; o nome combinado aparece no topo.
  - **Atalhos padrão:** `Alt+Shift+S` liga/desliga o efeito; `Alt+Shift+N` alterna rápido entre *Slowed + Reverb* e *Nightcore* (você pode personalizar em `chrome://extensions/shortcuts`).
- **Aba Arquivo Local (offline):** clique em **Arquivo local** no popup, arraste um áudio `.mp3`, `.wav` ou `.flac` do seu computador, ajuste o BPM (ou use `÷2`/`×2`), compare **A/B (Original vs. Com efeito)** e clique em **Baixar versão pronta (.WAV)**.
- **Atualizar após editar o código:** execute `npm run build` novamente e clique no ícone **Recarregar (`↻`)** no card da extensão em `chrome://extensions`.

---

## Como instalar e usar no celular (Android — V2)

### 1. Gerar os pacotes mobile no PC
Na pasta raiz do projeto, execute:
```bash
npm run package:mobile
```
O comando compila os pacotes e gera 3 arquivos prontos em **`apps/extension/release/`** (ignorado no Git):
- `slowcore-studio-firefox-android.xpi` — adaptado para **Firefox Nightly / Android** (`gecko_android`, `background.scripts` e manifesto compatível).
- `slowcore-studio-chromium.crx` — pacote **CRX3 assinado localmente** (usa chave local gerada em `data/keys/extension-dev.pem`).
- `slowcore-studio-chromium.zip` — pacote compacto para navegadores Chromium que importam `.zip`.

Copie o arquivo correspondente (`.xpi`, `.crx` ou `.zip`) para a pasta `Download` do seu Android (cabo USB, Quick Share, Google Drive pessoal, etc.).

### 2. Instalar em um navegador Android compatível

- **Opção A — Firefox Nightly (Android · `.xpi`):**
  1. Instale o **Firefox Nightly** pela Play Store.
  2. Vá em **Configurações → Sobre o Firefox Nightly** e toque **5 vezes no logo do Firefox** até liberar **Opções de desenvolvedor**.
  3. Entre em **Opções de desenvolvedor**, habilite a execução de complementos locais/não assinados e instale o arquivo `slowcore-studio-firefox-android.xpi` (ou use depuração USB com `web-ext run`).

- **Opção B — Quetta Browser ou Microsoft Edge Canary (Android · `.crx` / `.zip`):**
  - **Quetta Browser:** abra o menu **Extensões**, habilite a importação local/modo desenvolvedor e selecione `slowcore-studio-chromium.crx` (ou `.zip`).
  - **Edge Canary:** vá em **Configurações → Sobre o Microsoft Edge**, toque **5 vezes no ícone/versão** para ativar **Opções de desenvolvedor**, depois abra **Opções de desenvolvedor → Extension install by crx** e escolha `slowcore-studio-chromium.crx`.

- **Opção C — App Android próprio (APK · Etapas 2.4 e Fase 5):**
  - Código nativo Kotlin em **`apps/android/`** com **4 abas**: **Arquivo Local** (100% offline, fila de várias músicas, serviço em segundo plano e salvamento direto na pasta `Downloads/`), **YouTube** (`m.youtube.com`), **YT Music** (`music.youtube.com`) e **Web / Links** (SoundCloud, Bandcamp e players HTML5), todas com o botão flutuante lateral dos 19 presets e o bloco **Seus salvos**.
  - **Compartilhar → SlowCore Studio:** no app oficial do YouTube, YouTube Music, SoundCloud ou Bandcamp, toque em **Compartilhar** e escolha o SlowCore para abrir o link já com os efeitos (*Slowed + Reverb* e *Nightcore* reais). Links de serviços com DRM (Spotify, Deezer, etc.) mostram um aviso honesto.
  - **Bolha Flutuante (sobre outros apps):** no fim da aba **Arquivo Local**, toque em **Mostrar Bolha Flutuante** e permita **"Sobrepor a outros apps"** (só pedido nessa hora). Dê play no app de música (ou troque de faixa) e toque na bolinha **SC** para escolher **Reverb Sala**, **Normal** ou **até 2 ambientes** (Lo-Fi Vinil, Quarto ao Lado, Debaixo d'Água, Rádio Antigo, Shopping Vazio, Show ao Vivo, Bass Boost, Phonk, Chuva, Tempestade) e ajustar **Eco** e **Graves**. O que não combina fica apagado e mostra o motivo ao tocar. Com **Chuva** ou **Tempestade**, a Bolha toca a chuva junto com a música, com o controle **Volume da chuva**. Para mudar a velocidade de verdade, toque em **Slowed**, **Nightcore** ou **Sped Up** no card: o app de música pausa e a mesma faixa abre no player do SlowCore já com o efeito (com **Permitir ver a música** liberado nas Opções avançadas, ela toca sozinha e continua do ponto).
    - **Modo Estúdio · tom ao vivo (beta, Android 10+):** no mesmo card, toque em **Slowed −2,8**, **Normal** ou **Nightcore +4,3** para mudar o tom do app de música por cima dele. Na 1ª vez o Android pede a permissão de áudio (o microfone não é usado) e, a cada vez que liga, o aviso **Iniciar** da captura; o original fica mudo e o SlowCore toca a cópia com o tom mudado. Com o modo ligado, trocar de chip não pede nada de novo; para desligar, use **Desligar** no card ou na notificação.
    - **Seguir a velocidade do app:** no app do YouTube, escolha a velocidade no próprio player (⚙ → Velocidade) e o tom acompanha: 0,75× vira um *Slowed* de verdade e 1,25× um *Nightcore*.
    - **Slowed de verdade · 0,85×:** a música fica mais lenta e grave como um disco; o SlowCore guarda alguns segundos em memória e pausa/retoma o app sozinho para não ficar para trás.
    - **Seguir a velocidade** e **Slowed de verdade** precisam do acesso opcional **Permitir ver a música**. O atraso do som aparece no card (cerca de 0,25 s). Apps que bloqueiam a cópia (Spotify) mostram um aviso honesto; nesses casos use Reverb/EQ ou os botões que abrem a música no player do SlowCore.
    - Se o app de música não for detectado, abra **Opções avançadas**: dá para usar o **mix global** ou liberar a detecção avançada com `adb shell pm grant com.slowcore.studio android.permission.DUMP` (ADB ou Shizuku, opcional).
  - **Como gerar ou baixar o APK:**
    - **Pelo GitHub Actions (sem precisar instalar Android SDK no PC):** o workflow [`.github/workflows/android-apk.yml`](.github/workflows/android-apk.yml) roda testes JUnit e lint e gera automaticamente o artifact **`SlowCoreStudio-debug-apk`** (`app-debug.apk`) a cada push em código Android/Web ou disparo manual na aba *Actions* do GitHub (ou via `gh run download -n SlowCoreStudio-debug-apk`).
    - **Localmente no PC:** execute `npm run build:android-assets` e abra `apps/android` no Android Studio (ou rode `gradle -p apps/android :app:testDebugUnitTest :app:assembleDebug` com JDK 17 + Android SDK API 35).
    - **Testes no aparelho (opcional):** com o celular na Depuração USB, `gradle -p apps/android :app:connectedDebugAndroidTest` roda o teste do motor de efeitos nativos (atenção: esse comando desinstala o app no final).
  - **Nota sobre YouTube no APK (`WebView`):** alguns vídeos específicos do YouTube podem sofrer bloqueio de CORS no *Android WebView* quando filtros completos (Reverb/EQ) são ligados. Se um vídeo ficar mudo, basta abrir **Ajuste fino (Manual)** no botão lateral e ativar **"Modo compatibilidade WebView (só Velocidade/Tom)"**.

> **Nota sobre o Kiwi Browser:** o antigo *Kiwi Browser* foi oficialmente descontinuado e arquivado em 2025, portanto o suporte desta fase foca em **Firefox Android**, **Edge Canary**, **Quetta** e no **APK próprio**.

### 3. Usar no YouTube Mobile (`m.youtube.com`)
1. Abra **`https://m.youtube.com`** ou **`https://music.youtube.com`** dentro do navegador onde você instalou a extensão.
2. Um **botão flutuante discreto** (`OFF` / `0.85x`) aparece na borda direita da tela — você pode arrastá-lo para cima ou para baixo e tocar para deslizar a **gaveta lateral** com os **19 presets**, filtros por estilo e sliders de ajuste fino.

---

## Como abrir o Estúdio Web Local (V3 — Windows)

### Pré-requisitos
- **Python 3.12+**, **Node.js 20+** e **FFmpeg** (com `librubberband`, ex.: `winget install --id Gyan.FFmpeg -e`).
- Instalar dependências uma única vez:
```bash
npm install
npm run build
py -3.12 -m venv apps/studio/backend/.venv
apps\studio\backend\.venv\Scripts\pip.exe install -e "apps/studio/backend[dev]"
```

### Abrir com 1 comando
Na pasta raiz do repositório, execute:
```bash
py start_app.py
```
O script cria backup automático do banco SQLite em `data/backups/`, aplica migrações pendentes, sobe a API FastAPI servindo a interface React compilada (`http://127.0.0.1:8765`) e abre o navegador.
- Para desenvolvimento com recarga automática (*hot reload*) no Vite, use `py start_app.py --mode dev`.

### Criar executável e atalho na Área de Trabalho (Windows)
Para abrir o **SlowCore Studio** por um ícone direto na Área de Trabalho (`SlowCore Studio.lnk` apontando para o lançador local `SlowCoreStudio.exe`, ignorado no Git):
```powershell
powershell -ExecutionPolicy Bypass -File apps\studio\launcher\build_and_install_shortcut.ps1
```
Ao clicar duas vezes no atalho, se o Estúdio já estiver rodando na porta `8765`, ele reaproveita a sessão ativa e apenas abre uma aba no navegador (`--reuse-running`).

### Modo Produtor (GPU RTX 3060) & Troca de Estilo Offline *(Etapa 4.1)*
Para habilitar a aba **Modo Produtor (GPU)** com separação de voz/instrumentos via `Demucs` e os **10 estilos oficiais de Remix / Troca de Estilo offline** (`ACE-Step 1.5 Turbo` em `48 kHz` com *keyscale* e *vocal pocket* + *Stem-Aware DSP* + suporte opcional a servidor externo local `ACE-Step 1.5`), instale as dependências de GPU CUDA na `.venv`:
```powershell
apps\studio\backend\.venv\Scripts\pip.exe install torch==2.8.0 torchaudio==2.8.0 --index-url https://download.pytorch.org/whl/cu128
apps\studio\backend\.venv\Scripts\pip.exe install -e "apps/studio/backend[dev,gpu]"
```
Consulte o guia completo dos estilos em [`docs/troca-de-estilo-gpu.md`](docs/troca-de-estilo-gpu.md) e as medições reais na placa **NVIDIA RTX 3060 (12 GB)** em [`docs/benchmark-rtx3060.md`](docs/benchmark-rtx3060.md).

---

## Princípios e Transparência

1. **Custo zero e 100% local:** nenhum serviço pago, nenhuma assinatura obrigatória e nenhum upload das suas músicas para servidores externos.
2. **Repositório seguro e dentro da lei:**
   - O projeto **não** inclui burla de DRM (como *Widevine* no Spotify Web).
   - A extensão opera exclusivamente sobre APIs padrão do navegador em players compatíveis; o Estúdio trabalha apenas com arquivos locais fornecidos pelo usuário.
   - **Nota sobre o Spotify e outros serviços com DRM:** serviços protegidos por DRM (*Encrypted Media Extensions*, como Spotify Web, Apple Music, TIDAL e Deezer) impedem leitura direta via `Web Audio API`. A extensão nunca quebra nem descriptografa DRM; no Chrome e Edge para computador, oferece opcionalmente o **Modo Compatibilidade (Beta)** ativado por clique manual (`chrome.tabCapture` + alteração padrão de `playbackRate` quando o player permite), cujos limites no PC e no Android estão documentados em [`docs/players-web-e-drm.md`](docs/players-web-e-drm.md) e [`docs/plano-android-v2-5.md`](docs/plano-android-v2-5.md).
3. **Preservação da qualidade:** toda cadeia de áudio conta com *limiter* para evitar clipping e ajustes calibrados pelo ritmo da música.

---

## Como Contribuir

Contribuições são bem-vindas! Antes de enviar um *Pull Request*:
1. Leia [`CONTRIBUTING.md`](CONTRIBUTING.md) para ver o setup do ambiente, a arquitetura do monorepo, o padrão **Conventional Commits** e o checklist obrigatório de privacidade/direitos autorais.
2. Valide toda alteração rodando a suíte completa sem depender de mídias externas:
   - `npm run check` (`build` + `typecheck` + `Vitest` em `@slowcore/audio-presets`, `@slowcore/extension` e `@slowcore/studio-frontend`);
   - `apps\studio\backend\.venv\Scripts\ruff.exe check apps\studio\backend` e `pytest` em `apps/studio/backend/tests`.

---

## Estrutura do Repositório

```text
projeto-musica-slowed/
├── AGENTS.md                  # Regras únicas para agentes e contribuidores
├── CLAUDE.md                  # Ponteiro (@AGENTS.md)
├── CONTRIBUTING.md            # Guia completo de setup, testes, padrões e contribuição
├── CHANGELOG.md               # Histórico de entregas e releases (v0.1.0-mvp a v0.10.0-dois-ambientes)
├── .ai-memory.toml            # Escopo persistente no ai-memory
├── LICENSE                    # Licença MIT
├── docs/
│   ├── assets/                # Capturas de tela e GIFs sintéticos livres de direitos autorais
│   ├── spec.md                # Especificação completa (V1–V4) e glossário
│   ├── arquitetura-v1.md      # Arquitetura técnica da Extensão V1/V2 e ponte com a V3
│   ├── plano.md               # Checklist detalhado por micro-etapas
│   ├── plano-android-v2-5.md  # Plano Fase 5 Android (Caminho C sem root: Compartilhar + Bolha)
│   ├── processo.md            # Processo de trabalho, testes e higiene de repositório
│   ├── design.md              # Diretrizes visuais, layout do popup, mobile e telas
│   ├── players-web-e-drm.md   # Suporte a SoundCloud/Bandcamp/HTML5, tabCapture Beta e DRM
│   ├── troca-de-estilo-gpu.md # Pesquisa e guia de estilos offline com Demucs e ACE-Step 1.5
│   ├── benchmark-rtx3060.md   # Medições reais de tempo, VRAM e qualidade na RTX 3060
│   └── decisoes/              # ADRs (Decisões Arquiteturais)
├── packages/
│   └── audio-presets/         # Catálogo compartilhado de presets, JSON Schema e Auto-BPM
├── apps/
│   ├── extension/             # [V1/V2] Extensão MV3 + Arquivo Local + Modo Compatibilidade Desktop
│   ├── android/               # [V2/V5] App Android APK em Kotlin (Arquivo Local + WebView Players + Bolha AudioEffect)
│   └── studio/
│       ├── backend/           # [V3/V4] API FastAPI + SQLite + DSP + Modo Produtor GPU (Demucs/IA)
│       ├── frontend/          # [V3/V4] Interface React + Tailwind (Estúdio, Produtor GPU, Lote, Vídeo, Presets)
│       └── launcher/          # Lançador C#, gerador .ico e script de atalho na Área de Trabalho
├── start_app.py               # [V3] Lançador local (backup SQLite + migrações + servidor)
└── data/                      # Dados e cache locais (ignorado no Git)
```

---

## Documentação

- [Guia de Contribuição (`CONTRIBUTING.md`)](CONTRIBUTING.md)
- [Changelog (`CHANGELOG.md`)](CHANGELOG.md)
- [Especificação e Glossário (`docs/spec.md`)](docs/spec.md)
- [Arquitetura Técnica da V1 (`docs/arquitetura-v1.md`)](docs/arquitetura-v1.md)
- [Plano de Execução (`docs/plano.md`)](docs/plano.md)
- [Plano Android — Caminho C Sem Root (`docs/plano-android-v2-5.md`)](docs/plano-android-v2-5.md)
- [Processo de Trabalho e Testes (`docs/processo.md`)](docs/processo.md)
- [Design e Wireframes (`docs/design.md`)](docs/design.md)
- [Players Web Opcionais e Limites de DRM (`docs/players-web-e-drm.md`)](docs/players-web-e-drm.md)
- [Pesquisa e Guia de Troca de Estilo na GPU (`docs/troca-de-estilo-gpu.md`)](docs/troca-de-estilo-gpu.md)
- [Benchmark Real na RTX 3060 (`docs/benchmark-rtx3060.md`)](docs/benchmark-rtx3060.md)
- Decisões Arquiteturais (ADRs):
  - [ADR 001 — Arquitetura Híbrida e Limites Legais](docs/decisoes/001-arquitetura-hibrida-e-limites-legais.md)
  - [ADR 002 — Fluxo Multi-Agente e Repositório](docs/decisoes/002-fluxo-multi-agente-e-repositorio.md)
  - [ADR 003 — Testes, Commits e Qualidade](docs/decisoes/003-testes-commits-e-qualidade.md)
  - [ADR 004 — V2 Mobile Android e Reordenação de Fases](docs/decisoes/004-v2-mobile-android-e-reordenacao-fases.md)
  - [ADR 005 — Android Caminho C: Bolha e AudioEffect](docs/decisoes/005-android-caminho-c-bolha-audioeffect.md)
  - [ADR 006 — Android: Modo Estúdio na Bolha](docs/decisoes/006-android-modo-estudio-captura.md)
  - [ADR 007 — Misturas de velocidade + ambiente e texturas](docs/decisoes/007-misturas-e-texturas-de-ambiente.md)
  - [ADR 008 — Até 2 ambientes na mistura e personalizados de velocidade](docs/decisoes/008-ate-dois-ambientes-e-personalizados.md)
  - [ADR 009 — Bolha com até 2 ambientes e chuva ao lado da música](docs/decisoes/009-bolha-dois-ambientes-e-chuva.md)

---

## Licença

Distribuído sob a licença [MIT](LICENSE).

Código de terceiros incluído no app Android (licença MIT, com atribuição em [`apps/android/app/src/main/cpp/third_party/`](apps/android/app/src/main/cpp/third_party/README.md)): [Signalsmith Stretch](https://github.com/Signalsmith-Audio/signalsmith-stretch) e [Signalsmith Linear](https://github.com/Signalsmith-Audio/linear), usados no motor nativo de tom ao vivo.
