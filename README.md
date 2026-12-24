<div align="center">

<img src="apps/extension/public/icons/icon-128.png" alt="Ícone do SlowCore Studio" width="96" />

# SlowCore Studio

**Slowed + Reverb, Nightcore, Sped Up e outras variações de música: ao vivo no navegador, no celular ou no PC. Grátis, de código aberto e 100% local.**

[![Versão](https://img.shields.io/badge/versão-0.24.0-8b5cf6)](https://github.com/Lucas-Mendes-Leal/projeto-musica-slowed/releases/latest)
[![Licença MIT](https://img.shields.io/badge/licença-MIT-22c55e)](LICENSE)
![Plataformas](https://img.shields.io/badge/plataformas-Chrome%20%7C%20Edge%20%7C%20Android%20%7C%20Windows-0ea5e9)
![100% local](https://img.shields.io/badge/100%25-local%20e%20grátis-f59e0b)
![Sem DRM](https://img.shields.io/badge/DRM-nunca%20contornado-ef4444)

[**Baixar**](https://github.com/Lucas-Mendes-Leal/projeto-musica-slowed/releases/latest) ·
[O que dá para fazer](#-o-que-dá-para-fazer) ·
[Instalar](#-instalação) ·
[Limitações](#%EF%B8%8F-limitações-e-pontos-fracos) ·
[Documentação](#-documentação)

</div>

> [!NOTE]
> Projeto pessoal, **sem fins lucrativos** e **sem servidores**: não há conta, assinatura, propaganda nem coleta de dados. Todo o som é processado no seu navegador, no seu celular ou no seu PC. O projeto **não é afiliado** ao YouTube, ao Google, ao Spotify nem a nenhuma outra plataforma citada.

<div align="center">

| App no celular | Extensão no navegador | Estúdio no PC |
| :---: | :---: | :---: |
| <img src="docs/assets/demo-app-celular.gif" alt="App no celular: abrir uma playlist, tocar uma música e trocar de Slowed para Nightcore" width="240" /> | <img src="docs/assets/extensao-popup.png" alt="Painel da extensão conectado ao YouTube Music com Slowed + Reverb + Chuva" width="240" /> | <img src="docs/assets/pc-estudio.png" alt="Estúdio no PC com biblioteca, forma de onda e presets" width="380" /> |

<sub>Todas as músicas, capas, nomes e letras das imagens são **fictícios**, gerados por código só para a demonstração.</sub>

</div>

---

## 📑 Sumário

- [O que é](#-o-que-é)
- [Os três produtos](#-os-três-produtos)
- [O que dá para fazer](#-o-que-dá-para-fazer)
- [Demonstração](#%EF%B8%8F-demonstração)
- [O MVP e como o projeto cresceu](#-o-mvp-e-como-o-projeto-cresceu)
- [Instalação](#-instalação)
- [Primeiros passos](#-primeiros-passos)
- [Como funciona por dentro](#-como-funciona-por-dentro)
- [Estrutura do repositório](#-estrutura-do-repositório)
- [Pontos fortes e diferenciais](#-pontos-fortes-e-diferenciais)
- [Limitações e pontos fracos](#%EF%B8%8F-limitações-e-pontos-fracos)
- [Cuidados: lei, privacidade e audição](#%EF%B8%8F-cuidados-lei-privacidade-e-audição)
- [Perguntas frequentes](#-perguntas-frequentes)
- [Qualidade e testes](#-qualidade-e-testes)
- [Próximos passos](#-próximos-passos)
- [Documentação](#-documentação)
- [Como contribuir](#-como-contribuir)
- [Créditos](#-créditos)
- [Licença](#-licença)

---

## 💡 O que é

Versões *Slowed + Reverb* (mais lenta, mais grave e com eco) e *Nightcore* (mais rápida e mais aguda) são muito ouvidas. Normalmente, porém, alguém precisa fazer cada versão à mão e publicá-la. O **SlowCore Studio** faz isso **na hora, com a música que você já está ouvindo**:

- **No navegador**, enquanto a música toca no YouTube ou no YouTube Music.
- **No celular**, num tocador próprio com playlists offline, letra que acompanha a música e uma bolha que mexe no som de outros apps.
- **No PC**, com qualidade de estúdio, em lote, com vídeo pronto para o YouTube e com inteligência artificial rodando na sua placa de vídeo.

Não é só "deixar mais lento": o **modo Automático** escuta o ritmo da música (o *BPM*, batidas por minuto) e escolhe velocidade e eco dentro de limites seguros. Toda saída passa por um **limitador** (*limiter*), que impede distorção e estouros de volume.

**Para quem é:** quem gosta de ouvir músicas em versões Slowed, Nightcore e parecidas, quem cria esse tipo de versão para publicar, e quem quer ver um projeto completo de áudio feito só com ferramentas gratuitas e locais.

---

## 🧩 Os três produtos

O projeto é um **ecossistema**: três aplicativos que usam o **mesmo catálogo de presets** e as **mesmas fórmulas**. Um Slowed + Reverb soa igual em todos eles.

| | 🌐 **Extensão do navegador** | 📱 **Aplicativo para celular** | 🖥️ **Estúdio no PC** |
| --- | --- | --- | --- |
| **Onde roda** | Chrome e Edge no PC; Firefox Nightly, Edge Canary e Quetta no Android | Android 8 ou mais novo (APK) | Windows (Python + navegador) |
| **Para que serve** | Efeito ao vivo no YouTube e no YouTube Music, sem baixar nada | Tocador completo: playlists offline, letra, efeitos e bolha sobre outros apps | Versões em qualidade de estúdio, em lote, com vídeo MP4 e IA na placa de vídeo |
| **Precisa de internet?** | Só para o site que você já está ouvindo | Não para tocar o que já está no celular | Não (a IA baixa os modelos uma única vez) |
| **Versão atual** | `0.17.0` | `0.24.0` | `0.6.0` |
| **Código** | [`apps/extension/`](apps/extension/) | [`apps/android/`](apps/android/) + telas em [`apps/extension/src/local-studio/`](apps/extension/src/local-studio/) | [`apps/studio/`](apps/studio/) |

O catálogo compartilhado fica em [`packages/audio-presets/`](packages/audio-presets/) e é a **fonte única** dos presets, dos limites seguros e do modo Automático.

---

## ✨ O que dá para fazer

### 🎚️ Em todos os produtos

- **19 presets prontos**, mais o **Personalizado**:
  - **Velocidade:** Normal, Slowed + Reverb, Super Slowed, Ultra Slowed, Daycore, Nightcore e Sped Up.
  - **Ambiente:** Lo-Fi Vinil, Quarto ao Lado, Debaixo d'Água, Rádio Antigo, Bass Boosted, 8D Audio, Shopping Vazio, Show ao Vivo, Phonk, Fita Cassete, Chuva e Tempestade.
- **Misturar com ambiente:** uma velocidade com **até 2 ambientes**, por exemplo "Slowed + Reverb + Chuva". Combinações que brigam entre si, como Rádio Antigo + Bass Boosted, ficam apagadas, com o motivo explicado.
- **Ajuste fino:** velocidade, tom junto da velocidade (efeito fita) ou separado, tipo de eco (quarto, salão, catedral, sonho), graves, médios, agudos, "abafar agudos" (filtro anti-chiado), calor de vinil, saturação e som girando em 8D.
- **Presets salvos** em três grupos (Slowed, Acelerados, Ambiente), que podem ser levados de um produto para outro por arquivo.
- **Proteção auditiva:** limitador em toda a cadeia, volume igualado em −14 LUFS (o padrão de volume dos serviços de streaming) no celular e no PC, e filtro anti-chiado no Nightcore.

### 🌐 Extensão do navegador

- **Ao vivo no YouTube, YouTube Music e `m.youtube.com`:** acompanha a troca de vídeo, pausa o efeito durante anúncios e **lembra o preset de cada música**.
- **Outros sites, com 1 clique de permissão:** SoundCloud, Bandcamp e players de áudio comuns (HTML5), um site por vez, no card **Sites extras**.
- **Repetir:** a música inteira ou só um **trecho** (marca início e fim), com opção de lembrar para aquela música.
- **Atalhos de teclado:** `Alt+Shift+S` liga e desliga; `Alt+Shift+N` alterna entre Slowed + Reverb e Nightcore.
- **Aba Arquivo Local:** abre `.mp3`, `.wav` ou `.flac` do PC, descobre o BPM, compara o original com a versão pronta (A/B) e exporta em `.wav`. Funciona sem internet.
- **Modo Compatibilidade (beta, só Chrome/Edge no PC):** para sites que bloqueiam o efeito comum, usa a captura de áudio da aba que o próprio navegador oferece, ligada só por clique seu e com o aviso de captura do navegador.
- **No celular (Firefox Nightly, Edge Canary, Quetta):** um botão na borda da tela abre uma gaveta com todos os presets, pensada para o toque.

### 📱 Aplicativo para celular (Android)

<details open>
<summary><b>Tocador e telas</b></summary>

- **4 abas:** **Player** (para ouvir), **Playlists**, **Estúdio** (para mexer no som: Presets, Ajuste, Exportar) e **Online** (YouTube, YouTube Music, SoundCloud, Bandcamp e "Colar link").
- **Toca com a tela apagada**, com notificação completa: barra de tempo, anterior/próxima, repetir, parar e capa.
- **Fila, aleatório, transição suave** entre músicas (2 a 12 s) e próxima faixa pré-carregada, sem silêncio entre elas.
- **Retoma de onde parou** (fila, posição, aleatório e efeito), mesmo depois de fechar o app.
- **Timer para dormir:** 15, 30 ou 60 min, um tempo seu ou "fim desta música", com o volume caindo aos poucos.
- **Exportar** a versão pronta em `.wav` para a pasta Downloads.

</details>

<details open>
<summary><b>Playlists e músicas offline</b></summary>

- **Baixar música** do YouTube, YouTube Music e Shorts para ouvir sem internet, **para uso pessoal**. Guarda capa, canal e legenda. Prefere o áudio original em Opus (~160 kbps) e, com uma conta YouTube Premium ligada por você, tenta a qualidade de 256 kbps.
- **Importar músicas do celular** pelo seletor de arquivos do Android, sem pedir acesso a todo o armazenamento. Lê título, artista e capa e não importa a mesma música duas vezes.
- **Playlists próprias**, com cor, capa, busca sem acento, reordenação, Favoritas e **efeito próprio por playlist** (por exemplo, uma playlist inteira sempre em Slowed + Chuva).
- **Backup local:** playlists, histórico, letras, rádios e presets num arquivo (sem os áudios e sem dados de login), que pode ser restaurado juntando com o que já existe ou trocando tudo.

</details>

<details open>
<summary><b>Letra que acompanha a música</b></summary>

- A linha que está tocando aparece **logo acima dos botões do Player**; na aba **Letra**, o botão **Acompanhar** mantém a linha atual no meio da tela.
- **Busca em cadeia em fontes grátis**, sem login: tags do arquivo e `.lrc` → **LRCLIB** → **KuGou** (com tempo) → **letra do YouTube Music** (texto exato, sem tempo) → **legenda automática do vídeo** (com tempo, aproximada). Num teste com 16 músicas brasileiras, a letra passou a aparecer em 16, contra 4 antes.
- **Procurar no Letras:** abre o Letras.mus.br **na sua frente**, dentro do app; você escolhe a música e toca em **Usar esta letra**.
- **Gerar ou sincronizar com a IA do PC:** se o Estúdio estiver ligado em casa, o celular envia a música pelo Wi-Fi e recebe a letra com tempo, marcada como "pode ter erros".
- Também dá para colar ou editar a letra, importar `.lrc` e adiantar ou atrasar meio segundo.

</details>

<details open>
<summary><b>Descobrir (sem algoritmo na nuvem)</b></summary>

- **Ouvir de novo:** músicas suas paradas há mais tempo, pelo histórico guardado só no celular.
- **Lançamentos** dos canais que você já ouve (RSS do YouTube, no máximo a cada 12 h).
- **Rádio desta música** e **Rádios guardadas** (até 12 filas, consultáveis offline).
- **Retrospectiva do mês:** um cartão para salvar ou compartilhar, montado no próprio celular.

</details>

<details open>
<summary><b>Bolha: efeito por cima de outros apps (sem root)</b></summary>

- Uma bolinha flutuante aplica **eco, graves, equalizador e ambientes** (até 2, inclusive chuva tocando junto) por cima de **outros apps de música** que anunciam sua sessão de áudio, usando só os efeitos oficiais do Android. Não precisa de root.
- Os botões **Slowed, Nightcore e Sped Up** abrem a mesma música no player do SlowCore, já com o efeito e do mesmo ponto.
- **Modo Estúdio (beta, Android 10+):** muda o **tom ao vivo** do outro app e faz um **Slowed de verdade a 0,85×**. Usa a captura de áudio padrão do Android, com o aviso do sistema. O som fica só na memória e nada é gravado.
- **Compartilhar → SlowCore Studio:** no app do YouTube, YouTube Music, SoundCloud ou Bandcamp, compartilhe o link com o SlowCore para abrir já com o efeito.

</details>

### 🖥️ Estúdio no PC

- **Biblioteca local** com forma de onda, BPM detectado (com ÷2 e ×2 para corrigir) e comparação A/B.
- **Motor de qualidade de estúdio:** FFmpeg + Rubberband (velocidade e tom), `pedalboard` (efeitos), `librosa` (ritmo) e volume igualado em −14 LUFS.
- **Fila em lote:** uma pasta inteira de uma vez, mantendo título, artista, álbum e capa. Exporta em WAV, FLAC ou MP3 320 kbps.
- **Vídeo YouTube (MP4 1080p):** capa ou GIF em loop, fundo desfocado, título e onda sonora animada, com sugestão de título e de créditos para a descrição.
- **Modo Produtor (IA na placa de vídeo):**
  - **Separar voz e instrumentos** com o **Demucs** e mixar cada parte (eco só na voz, bateria seca, karaokê).
  - **Troca de estilo** com o **ACE-Step 1.5**: recria a música em **10 estilos** (Jazz Lounge, Lo-Fi Chillhop, Bossa Nova, Synthwave 80s, Phonk Drift, Vaporwave Dream, Deep House, Orquestral, Dub Reggae e Slowed Produtor), podendo manter a voz original.
  - **Letra com IA** (faster-whisper `large-v3`): **sincroniza** uma letra que você já tem (marca o tempo de cada linha) ou **escreve** a letra ouvindo a música.
- **Ponte do celular:** `python start_app.py --ponte-celular` deixa o celular pedir letras para a IA do PC pela rede de casa, com pareamento por código de 6 números.
- **Abrir com 1 clique:** `start_app.py` faz cópia de segurança do banco, aplica as atualizações e abre o navegador; um atalho opcional na Área de Trabalho do Windows faz o mesmo.

---

## 🖼️ Demonstração

> [!TIP]
> Clique em qualquer imagem para vê-la em tamanho real. Nenhuma música, capa ou letra real aparece: tudo foi gerado por código para a demonstração.

### 📱 Aplicativo para celular

| Player | Letra acompanhando | Estúdio (presets) |
| :---: | :---: | :---: |
| <a href="docs/assets/app-player.png"><img src="docs/assets/app-player.png" alt="Player tocando uma música fictícia com Slowed + Reverb e a linha da letra acima dos botões" width="220" /></a> | <a href="docs/assets/app-letra.png"><img src="docs/assets/app-letra.png" alt="Aba Letra com a linha atual destacada e o botão Acompanhar" width="220" /></a> | <a href="docs/assets/app-estudio.png"><img src="docs/assets/app-estudio.png" alt="Aba Estúdio com os presets rápidos e o Slowed + Reverb ativo" width="220" /></a> |

| Playlists | Dentro de uma playlist | Descobrir |
| :---: | :---: | :---: |
| <a href="docs/assets/app-playlists.png"><img src="docs/assets/app-playlists.png" alt="Lista de playlists com capas em mosaico" width="220" /></a> | <a href="docs/assets/app-playlist.png"><img src="docs/assets/app-playlist.png" alt="Playlist aberta com capa grande, aleatório e efeito do Estúdio" width="220" /></a> | <a href="docs/assets/app-descobrir.png"><img src="docs/assets/app-descobrir.png" alt="Aba Descobrir com Ouvir de novo, Lançamentos, Rádios guardadas e Retrospectiva" width="220" /></a> |

### 🖥️ Estúdio no PC

| Estúdio e biblioteca | Modo Produtor (IA na placa de vídeo) |
| :---: | :---: |
| <a href="docs/assets/pc-estudio.png"><img src="docs/assets/pc-estudio.png" alt="Estúdio no PC com biblioteca, forma de onda e presets" width="420" /></a> | <a href="docs/assets/pc-produtor.png"><img src="docs/assets/pc-produtor.png" alt="Modo Produtor com separação Demucs e troca de estilo ACE-Step" width="420" /></a> |
| **Vídeo para o YouTube (MP4 1080p)** | **Fila em lote** |
| <a href="docs/assets/pc-video.png"><img src="docs/assets/pc-video.png" alt="Exportador de vídeo MP4 1080p com título, créditos e cor da onda" width="420" /></a> | <a href="docs/assets/pc-lote.png"><img src="docs/assets/pc-lote.png" alt="Fila em lote para processar uma pasta inteira" width="420" /></a> |

<details>
<summary><b>Resultado de um vídeo MP4 exportado (animação)</b></summary>

<img src="docs/assets/demo-youtube-video-export.gif" alt="Vídeo MP4 exportado com capa, fundo desfocado e onda sonora animada" width="640" />

</details>

---

## 🌱 O MVP e como o projeto cresceu

**O MVP** (`v0.1.0-mvp`) foi a menor versão que já resolvia o problema: uma **extensão para Chrome e Edge** que aplicava Slowed + Reverb e Nightcore **ao vivo no YouTube**, com o **modo Automático** pelo ritmo da música, o **limitador** contra estouros e a **aba Arquivo Local** para exportar um `.wav` de um arquivo do PC. Tudo no navegador, sem servidor.

Depois disso, o projeto cresceu em etapas pequenas, cada uma testada antes da próxima:

| Versões | O que entrou |
| --- | --- |
| `0.1` | **MVP:** extensão no YouTube + Arquivo Local |
| `0.2` | Versão para celular: gaveta no `m.youtube.com`, pacotes `.crx` / `.xpi` e o primeiro APK |
| `0.3` | Estúdio no PC: lote, Auto-BPM e vídeo MP4 1080p |
| `0.4` | IA na placa de vídeo (Demucs e troca de estilo), SoundCloud, Bandcamp e players HTML5 |
| `0.5` – `0.7` | App Android próprio, Bolha sobre outros apps e Modo Estúdio (tom ao vivo) |
| `0.8` – `0.11` | Músicas offline, misturas com ambiente, até 2 ambientes, Fita Cassete, Chuva e Tempestade |
| `0.12` – `0.14` | Repetir música/trecho, fim do chiado no celular, notificação completa, SoundCloud com efeitos e áudio em Opus |
| `0.15` – `0.18` | Várias playlists, importar do celular, Descobrir offline, volume igualado, timer para dormir e retrospectiva |
| `0.19` – `0.20` | Revisão de qualidade, redesenho do app (4 abas) e backup local |
| `0.21` – `0.24` | Letra que acompanha a música, letras em várias fontes, Letras.mus.br e letra com IA do PC |

O histórico completo de cada versão está no [`CHANGELOG.md`](CHANGELOG.md) e nos [releases](https://github.com/Lucas-Mendes-Leal/projeto-musica-slowed/releases).

---

## 📦 Instalação

### Downloads prontos

Na página do [**último release**](https://github.com/Lucas-Mendes-Leal/projeto-musica-slowed/releases/latest):

| Arquivo | Para quê | Como instalar |
| --- | --- | --- |
| `slowcore-studio-v0.24.0-arm64-v8a-debug.apk` (~60 MB) | **App para celular**, recomendado para quase todos os Androids atuais (64 bits) | Abra o arquivo no celular e permita instalar de fonte desconhecida |
| `slowcore-studio-v0.24.0-universal-debug.apk` (~152 MB) | App para celular, para aparelhos mais antigos (32 bits) ou emuladores | Igual ao de cima |
| `slowcore-studio-chromium.zip` | Extensão para **Chrome / Edge** no PC | Descompacte e veja o passo a passo abaixo |
| `slowcore-studio-chromium.crx` | Extensão para **Edge Canary / Quetta** no Android | Ver [extensão no celular](#extensão-em-navegadores-de-celular) |
| `slowcore-studio-firefox-android.xpi` | Extensão para **Firefox Nightly** no Android | Ver [extensão no celular](#extensão-em-navegadores-de-celular) |

> [!IMPORTANT]
> O APK é uma versão de desenvolvimento (*debug*): ele não está na Play Store e o Android avisa que vem de fonte desconhecida. O Estúdio no PC não tem instalador: ele roda a partir do código (veja abaixo).

### Requisitos

| Produto | Para usar | Para compilar a partir do código |
| --- | --- | --- |
| Extensão | Chrome ou Edge atualizado | Node.js 20+ e npm |
| App Android | Android 8.0 ou mais novo | Node.js 20+, JDK 17, Android SDK 35, NDK 27 e Gradle 8.10 |
| Estúdio no PC | Windows, Python 3.12+, Node.js 20+ e FFmpeg com Rubberband | O mesmo |
| IA no Estúdio | Placa NVIDIA com CUDA (testado numa RTX 3060 de 12 GB) | PyTorch 2.8 com CUDA 12.8 e os modelos (baixados uma vez) |

### 🌐 Extensão no Chrome ou Edge (PC)

1. Baixe e descompacte `slowcore-studio-chromium.zip` **ou** compile você mesmo:
   ```bash
   git clone https://github.com/Lucas-Mendes-Leal/projeto-musica-slowed.git
   cd projeto-musica-slowed
   npm install
   npm run build        # a extensão fica em apps/extension/dist
   ```
2. Abra `chrome://extensions` (ou `edge://extensions`) e ligue o **Modo do desenvolvedor**.
3. Clique em **Carregar sem compactação** e escolha a pasta descompactada (ou `apps/extension/dist`).
4. Fixe o ícone do SlowCore na barra do navegador.

<details>
<summary id="extensão-em-navegadores-de-celular"><b>Extensão em navegadores de celular (Firefox Nightly, Edge Canary, Quetta)</b></summary>

Para gerar os pacotes você mesmo: `npm run package:mobile` (saem em `apps/extension/release/`). Passe o arquivo para a pasta Download do celular e:

- **Firefox Nightly (`.xpi`):** em **Configurações → Sobre o Firefox Nightly**, toque 5 vezes no logo para liberar as opções de desenvolvedor; depois permita complementos não assinados e instale o `.xpi`.
- **Edge Canary (`.crx`):** em **Configurações → Sobre o Microsoft Edge**, toque 5 vezes na versão; depois use **Opções de desenvolvedor → Extension install by crx**.
- **Quetta (`.crx` ou `.zip`):** menu **Extensões**, ative a importação local e escolha o arquivo.

O Kiwi Browser foi descontinuado em 2025 e não é mais suportado. Para a melhor experiência no Android, prefira o **app** (APK).

</details>

### 📱 App Android

1. Baixe o APK `arm64-v8a` do [último release](https://github.com/Lucas-Mendes-Leal/projeto-musica-slowed/releases/latest) no celular.
2. Abra o arquivo e permita a instalação quando o Android pedir.
3. As permissões são pedidas **só na hora em que você usa** o recurso (por exemplo, "Sobrepor a outros apps" só ao ligar a Bolha).

<details>
<summary><b>Compilar o APK você mesmo</b></summary>

- **Sem instalar nada:** cada push na `main` roda o workflow [`android-apk.yml`](.github/workflows/android-apk.yml), que testa e gera o artefato `SlowCoreStudio-debug-apk` na aba *Actions*.
- **No seu PC:**
  ```bash
  npm install
  npm run build:android-assets
  gradle -p apps/android :app:testDebugUnitTest :app:assembleDebug
  # APK só para 64 bits (menor): adicione -PabiFilter=arm64-v8a
  ```
  O APK sai em `apps/android/app/build/outputs/apk/debug/`.

</details>

<details>
<summary><b>Permissões que o app pode pedir, e por quê</b></summary>

| Permissão | Para quê | Quando é pedida |
| --- | --- | --- |
| Internet | Abrir YouTube/SoundCloud, baixar músicas, buscar letras | Já vem liberada |
| Notificações | Mostrar a música tocando e os controles | No primeiro play |
| Sobrepor a outros apps | Bolha flutuante | Só ao ligar a Bolha |
| Gravar áudio + captura de tela | Modo Estúdio (copiar o som de outro app para mudar o tom). O microfone **não** é usado e nada é gravado | Só ao ligar o Modo Estúdio |
| Ver a música tocando (opcional) | Saber qual música o outro app está tocando, para a Bolha | Só se você liberar |
| Ajustar áudio | Aplicar os efeitos oficiais do Android em outros apps | Já vem liberada |

Importar músicas usa o seletor de arquivos do próprio Android: o app **não** pede acesso a todo o armazenamento.

</details>

### 🖥️ Estúdio no PC (Windows)

1. Instale **Python 3.12+**, **Node.js 20+** e o **FFmpeg** com Rubberband:
   ```powershell
   winget install --id Gyan.FFmpeg -e
   ```
2. Prepare o projeto uma única vez:
   ```powershell
   npm install
   npm run build
   py -3.12 -m venv apps/studio/backend/.venv
   apps\studio\backend\.venv\Scripts\pip.exe install -e "apps/studio/backend[dev]"
   ```
3. Abra o Estúdio (cria cópia de segurança do banco, aplica atualizações e abre `http://127.0.0.1:8765`):
   ```powershell
   py start_app.py
   ```

<details>
<summary><b>Ligar a IA na placa de vídeo (Modo Produtor e letra com IA)</b></summary>

```powershell
apps\studio\backend\.venv\Scripts\pip.exe install torch==2.8.0 torchaudio==2.8.0 --index-url https://download.pytorch.org/whl/cu128
apps\studio\backend\.venv\Scripts\pip.exe install -e "apps/studio/backend[dev,gpu]"
```

- Os modelos (Demucs, ACE-Step 1.5 de ~5,9 GB e faster-whisper `large-v3` de ~3 GB) são baixados **uma única vez**, na primeira vez que você usa cada um. Depois, tudo roda sem internet.
- Medições reais numa RTX 3060 de 12 GB estão em [`docs/benchmark-rtx3060.md`](docs/benchmark-rtx3060.md): por exemplo, separar 30 s de música leva ~4,4 s, e sincronizar a letra de uma música de 5 min leva ~28 s.

</details>

<details>
<summary><b>Outras opções do lançador</b></summary>

| Comando | O que faz |
| --- | --- |
| `py start_app.py --mode dev` | Abre com recarga automática da interface (para desenvolvimento) |
| `py start_app.py --ponte-celular` | Liga também a ponte para o celular pedir letras com IA |
| `py start_app.py --reuse-running` | Se já estiver aberto, só abre o navegador |
| `py start_app.py --check-only` | Só confere o ambiente, sem abrir nada |
| `powershell -ExecutionPolicy Bypass -File apps\studio\launcher\build_and_install_shortcut.ps1` | Cria um atalho "SlowCore Studio" na Área de Trabalho |

</details>

---

## 🚀 Primeiros passos

**Extensão:** abra uma música no YouTube ou no YouTube Music → clique no ícone do SlowCore → escolha **Slowed + Reverb**. Para misturar, toque num ambiente em **Misturar com ambiente**. Para outros sites, use **Sites extras**.

**App no celular:** abra **Playlists → Baixar** e cole um link do YouTube, ou use **⋯ → Adicionar do celular** → toque na música → no **Player**, toque no nome do efeito para trocá-lo. A aba **Letra** busca a letra sozinha.

**Estúdio no PC:** arraste um `.mp3`, `.wav`, `.flac` ou `.ogg` → deixe o **modo Automático** escolher (ou escolha um preset) → compare **Original × Versão pronta** → exporte o áudio ou vá em **Vídeo YouTube** para gerar o MP4.

---

## ⚙️ Como funciona por dentro

```mermaid
flowchart LR
    P["packages/audio-presets<br/>19 presets, misturas,<br/>limites seguros e Auto-BPM"]
    subgraph Navegador
      E["Extensão MV3<br/>Web Audio API ao vivo"]
    end
    subgraph Celular
      W["Telas React<br/>(WebView)"]
      K["App Kotlin<br/>tocador, Bolha, downloads"]
      W <--> K
    end
    subgraph PC
      F["Interface React"]
      B["API FastAPI + SQLite<br/>FFmpeg, pedalboard, librosa"]
      G["IA na GPU<br/>Demucs, ACE-Step, Whisper"]
      F <--> B
      B <--> G
    end
    P --> E
    P --> W
    P --> B
    K -. "letra com IA<br/>(Wi-Fi de casa, pareado)" .-> B
```

- **Uma fonte só de presets:** o pacote [`packages/audio-presets`](packages/audio-presets/) é escrito em TypeScript e gera arquivos para o Python e para o Android. Testes de paridade garantem que as mesmas misturas dão o mesmo som nos três produtos.
- **Ao vivo:** a extensão e o app usam a *Web Audio API* do navegador (velocidade, eco gerado por código, equalizador, limitador) sobre o áudio que já está tocando.
- **Celular:** o app Android em Kotlin cuida do que o navegador não consegue: tocar com a tela apagada, notificação, downloads (`yt-dlp` + FFmpeg), arquivos e a Bolha (efeitos oficiais do Android e um motor nativo em C++ para mudar o tom). As telas são as mesmas páginas React da extensão, dentro de uma WebView.
- **PC:** o Estúdio é um servidor local (só `127.0.0.1`) com uma interface web. A ponte do celular é um servidor **separado**, ligado só quando você pede, que aceita apenas aparelhos pareados.

Detalhes em [`docs/arquitetura-v1.md`](docs/arquitetura-v1.md) e nas [decisões de arquitetura](docs/decisoes/).

---

## 🗂️ Estrutura do repositório

```text
projeto-musica-slowed/
├── packages/
│   └── audio-presets/      # Fonte única: presets, misturas, limites seguros e Auto-BPM (TypeScript + JSON Schema)
├── apps/
│   ├── extension/          # Extensão MV3 (popup, conteúdo, Modo Compatibilidade) e as telas React do app
│   │   └── src/local-studio/   # Telas do celular e aba Arquivo Local (Player, Playlists, Estúdio, Letra...)
│   ├── android/            # App Android em Kotlin: tocador, downloads, Bolha, motor nativo C++ (libslowcore_dsp)
│   └── studio/
│       ├── backend/        # API FastAPI + SQLite + DSP + IA (Demucs, ACE-Step, Whisper) + ponte do celular
│       ├── frontend/       # Interface React do Estúdio
│       └── launcher/       # Atalho e executável para o Windows
├── docs/                   # Especificação, arquitetura, planos, pesquisas, ADRs e imagens do README
├── start_app.py            # Abre o Estúdio com 1 comando
├── CHANGELOG.md            # O que mudou em cada versão
├── CONTRIBUTING.md         # Como montar o ambiente e contribuir
└── data/                   # Banco, cache e chaves locais (fica fora do Git)
```

---

## 💪 Pontos fortes e diferenciais

- **Grátis, local e sem conta:** nenhum servidor pago, nenhuma assinatura, nenhuma música enviada para a nuvem.
- **Três produtos com o mesmo som:** extensão, celular e PC usam o mesmo catálogo, com testes que garantem que as fórmulas são iguais em TypeScript e em Python.
- **Pensado para proteger o ouvido:** limitador em toda saída, volume igualado e limites seguros de velocidade e tom. Picos medidos abaixo de −1 dBFS em todas as misturas.
- **Mexe no som de outros apps sem root**, usando só recursos oficiais do Android.
- **Tocador offline completo no celular:** downloads, playlists, letra sincronizada de várias fontes, timer, backup, descoberta e retrospectiva, tudo no aparelho.
- **IA de verdade rodando em casa:** separar voz e instrumentos, trocar o estilo da música e gerar letra, numa placa de vídeo comum (12 GB).
- **Transparência:** limites de DRM documentados, créditos de todos os sons de terceiros, decisões registradas em 12 ADRs e medições reais publicadas.
- **Feito em etapas pequenas e testadas:** mais de 1.300 testes automáticos, CI no GitHub e conferência em aparelho real a cada etapa.

---

## ⚠️ Limitações e pontos fracos

Sendo honesto sobre o que **não** funciona ou ainda não é bom:

| Limitação | Por quê | O que dá para fazer |
| --- | --- | --- |
| **Spotify, Apple Music, Deezer, TIDAL e Amazon Music não recebem efeito na extensão** | Esses serviços usam DRM, e o projeto **nunca** contorna DRM | No PC, testar o Modo Compatibilidade (beta); no celular, usar a Bolha (eco e graves) |
| **No Android, o Spotify bloqueia a cópia do som** no Modo Estúdio | Decisão do próprio app | A Bolha (eco, graves e equalizador) continua funcionando |
| **O YouTube para ao minimizar o app** | Tocar em segundo plano é recurso do YouTube Premium, e o app não contorna isso | Baixar a música para a playlist, ou usar o SoundCloud |
| **Alguns vídeos ficam mudos com todos os efeitos no app** | Bloqueio de CORS na WebView | Ligar o modo compatibilidade (só velocidade e tom) |
| **Bandcamp e alguns sites só aceitam velocidade e tom** | O site não libera o áudio para efeitos (CORS) | — |
| **A Bolha pode não detectar alguns apps** | Depende de o outro app anunciar sua sessão de áudio | Usar o mix global ou liberar a detecção avançada por ADB/Shizuku |
| **O Modo Estúdio tem ~0,25 s de atraso** e é beta | O som precisa ser copiado e processado | — |
| **Letras de fontes gratuitas podem faltar ou vir erradas**; o KuGou troca palavrões por `*` | As fontes não são oficiais; o Letras.mus.br não oferece acesso para programas | "Não é esta", Procurar no Letras ou a IA do PC |
| **A IA erra palavras** ao escrever a letra | Reconhecimento de voz em música é difícil | Preferir sincronizar uma letra que você já tem |
| **Downloads dependem do `yt-dlp`** e podem parar quando o YouTube muda | O YouTube muda com frequência | Atualizar o extrator pelo próprio app |

**Pontos fracos do projeto hoje:**

- **Distribuição pouco amigável:** não está na Chrome Web Store nem na Play Store, e o APK é de desenvolvimento.
- **Estúdio pesado de instalar:** pede Python, FFmpeg, CUDA e vários GB de modelos, e o lançador foi feito para Windows.
- **Sem iPhone:** não há app para iOS.
- **IA só com placa NVIDIA:** o Modo Produtor e a letra com IA precisam de GPU com CUDA.
- **Testado em poucos aparelhos:** a conferência em aparelho real é feita principalmente num único celular (Android 15).
- **Projeto mantido por uma pessoa**, no tempo livre.

---

## 🛡️ Cuidados: lei, privacidade e audição

> [!WARNING]
> Use o SlowCore Studio **só com músicas que você tem o direito de ouvir e de transformar**. Baixar músicas de plataformas pode violar os Termos de Serviço delas: o download existe para **uso pessoal e offline**, e a responsabilidade pelo uso é de quem usa.

**Direitos autorais e plataformas**

- O projeto **nunca** quebra nem contorna DRM (como o Widevine do Spotify). Ele só processa **áudio que o navegador já toca normalmente** e **arquivos que você mesmo fornece**.
- Publicar versões Slowed/Nightcore de músicas de outras pessoas pode gerar **reivindicação de direitos autorais** (por exemplo, o Content ID do YouTube). O Estúdio sugere créditos para a descrição, mas isso **não** dá permissão para publicar.
- Nomes e marcas citados (YouTube, Spotify, SoundCloud, Bandcamp, Letras.mus.br, KuGou etc.) pertencem aos seus donos. O projeto não é afiliado, patrocinado nem endossado por nenhum deles.
- Os sons de chuva e tempestade são gravações em domínio público (CC0), com créditos em [`apps/extension/public/textures/CREDITOS.md`](apps/extension/public/textures/CREDITOS.md). Os ecos são gerados por código.

**Privacidade**

- **Sem conta, sem telemetria, sem propaganda.** Playlists, histórico, letras, presets e músicas baixadas ficam **só no seu aparelho**.
- O que sai para a internet, e só quando você usa o recurso: o **nome e a duração da música** para buscar letras (LRCLIB, KuGou), o feed RSS dos canais para **Lançamentos**, e os sites que você mesmo abre.
- A conta do YouTube é usada **só se você ligar** essa opção, para tentar áudio de maior qualidade.
- A ponte com o PC só funciona **dentro da sua rede de casa**, só com aparelhos pareados por código, e o PC guarda a chave do aparelho apenas como *hash* (uma impressão que não revela a chave).
- O **backup** não inclui áudios nem dados de login.

**Audição**

- Toda saída tem limitador e volume igualado, mas **ouça em volume moderado**, principalmente de fone. Slowed com muito eco e graves fortes cansam o ouvido mais rápido.

---

## ❓ Perguntas frequentes

<details>
<summary><b>Por que o efeito não funciona no Spotify Web?</b></summary>

O Spotify (e serviços parecidos) usa DRM, que impede que extensões leiam o áudio. O SlowCore respeita esse bloqueio. No Chrome/Edge do PC existe o **Modo Compatibilidade (beta)**, que usa a captura de aba oficial do navegador. Ele depende do tipo de proteção do site e pode ficar em silêncio. Os detalhes estão em [`docs/players-web-e-drm.md`](docs/players-web-e-drm.md).

</details>

<details>
<summary><b>O som do YouTube ficou mudo no app do celular.</b></summary>

Alguns vídeos bloqueiam os efeitos completos dentro da WebView. Abra o ajuste fino no botão lateral e ligue **Modo compatibilidade WebView (só Velocidade/Tom)**.

</details>

<details>
<summary><b>A Bolha não encontra o app de música.</b></summary>

Dê play no app de música (ou troque de faixa) com a Bolha aberta. Se ainda assim não encontrar, use **Opções avançadas → mix global**, ou libere a detecção avançada com `adb shell pm grant com.slowcore.studio android.permission.DUMP` (por ADB ou Shizuku; é opcional).

</details>

<details>
<summary><b>O eco parece mais forte no celular do que no PC.</b></summary>

Alguns celulares têm um realce de som do sistema (como o Dolby) ligado para todo o aparelho, e ele soma com o eco do SlowCore. Desligue o realce do sistema para ouvir o efeito como no PC.

</details>

<details>
<summary><b>O celular não acha o PC para gerar a letra com IA.</b></summary>

Confira se os dois estão **no mesmo Wi-Fi** (não nos dados móveis), se o Estúdio foi aberto com `--ponte-celular` e se o Windows liberou o Python no firewall. Se a procura automática falhar, digite o endereço do PC que aparece na janela da ponte.

</details>

<details>
<summary><b>Funciona no iPhone?</b></summary>

Ainda não. Não há app para iOS, e o Safari do iPhone não aceita esse tipo de extensão.

</details>

---

## ✅ Qualidade e testes

- **Mais de 1.300 testes automáticos**, todos passando na versão `0.24.0`:
  - **559 em TypeScript** (Vitest): pacote de presets, extensão/telas do app e interface do Estúdio.
  - **230 em Kotlin** (JUnit): app Android, incluindo testes que rodam no próprio aparelho.
  - **520 em Python** (pytest + ruff): backend do Estúdio, com testes de paridade de presets e de Auto-BPM.
- Os testes usam **sons gerados por código**, nunca músicas reais.
- **CI no GitHub Actions** ([`android-apk.yml`](.github/workflows/android-apk.yml)): a cada mudança no app ou na extensão, roda `npm run check`, os testes e o *lint* do Android e gera o APK.
- **Conferência em aparelho real** a cada etapa (Android 15), com medições publicadas. Por exemplo, as falhas de áudio com fone Bluetooth caíram de centenas para zero na versão `0.12.2`.
- Antes de cada entrega:
  ```bash
  npm run check                 # build + tipos + testes (TypeScript)
  npm run package:mobile        # pacotes .crx / .xpi / .zip
  npm run build:android-assets  # telas e presets para o APK
  # e, em apps/studio/backend: pytest e ruff check .
  ```

---

## 🧭 Próximos passos

O planejamento vive em [`docs/plano.md`](docs/plano.md). Agora o foco é o **SlowCore Nativo**, o app Android novo em Kotlin com motor de som em C++, feito ao lado do atual ([onde paramos](docs/plano-app-nativo.md#onde-paramos-2026-12-24)). Ele já tem as funções do app atual e visuais animados novos; falta deixá-lo mais leve, usar no dia a dia e lançar a primeira versão.

Outras ideias em aberto:

- Distribuição mais simples (APK assinado e loja de extensões).
- Estúdio no PC com instalador e suporte melhor fora do Windows.
- Efeitos do SoundCloud também na extensão do PC.
- Mais aparelhos Android testados.

---

## 📚 Documentação

| Documento | Conteúdo |
| --- | --- |
| [`docs/spec.md`](docs/spec.md) | Especificação completa e glossário |
| [`docs/arquitetura-v1.md`](docs/arquitetura-v1.md) | Arquitetura técnica |
| [`docs/plano.md`](docs/plano.md) | Plano por etapas e micro-etapas (com resultados dos testes) |
| [`docs/plano-app-nativo.md`](docs/plano-app-nativo.md) | App Android nativo: onde paramos, próximos passos e resultados |
| [`docs/players-web-e-drm.md`](docs/players-web-e-drm.md) | Sites suportados, CORS e limites de DRM |
| [`docs/plano-android-v2-5.md`](docs/plano-android-v2-5.md) | Plano do app Android (Bolha e Modo Estúdio, sem root) |
| [`docs/pesquisa-bolha-velocidade.md`](docs/pesquisa-bolha-velocidade.md) | O que dá e o que não dá para fazer sem root |
| [`docs/plano-redesign-mobile.md`](docs/plano-redesign-mobile.md) | Redesenho do app no celular |
| [`docs/design.md`](docs/design.md) | Diretrizes visuais |
| [`docs/troca-de-estilo-gpu.md`](docs/troca-de-estilo-gpu.md) | Guia da troca de estilo e do Modo Produtor |
| [`docs/manual-novo-estilo.md`](docs/manual-novo-estilo.md) | Como criar um estilo novo de troca por IA |
| [`docs/benchmark-rtx3060.md`](docs/benchmark-rtx3060.md) | Tempos e memória medidos na RTX 3060 |
| [`docs/processo.md`](docs/processo.md) | Processo de trabalho e testes |
| [`docs/decisoes/`](docs/decisoes/) | 14 decisões de arquitetura (ADRs), da arquitetura híbrida ao motor de som nativo |

---

## 🤝 Como contribuir

Contribuições são bem-vindas! Leia o [`CONTRIBUTING.md`](CONTRIBUTING.md) antes de abrir um *Pull Request*. Em resumo:

1. Use **Conventional Commits** (`feat`, `fix`, `docs`, `test`...).
2. Rode `npm run check` e, se mexer no Estúdio, `pytest` e `ruff` no backend.
3. **Nunca** envie áudios, vídeos, bancos de dados, `.env` nem dados pessoais. Testes usam só sons gerados por código.
4. Nada de contornar DRM, nem de usar sons sem licença livre.

---

## 🙏 Créditos

- [Signalsmith Stretch](https://github.com/Signalsmith-Audio/signalsmith-stretch) e [Signalsmith Linear](https://github.com/Signalsmith-Audio/linear) (MIT), no motor nativo de tom do Android ([atribuição](apps/android/core/effects/src/main/cpp/third_party/README.md)).
- [Demucs](https://github.com/facebookresearch/demucs), [ACE-Step](https://github.com/ace-step/ACE-Step), [faster-whisper](https://github.com/SYSTRAN/faster-whisper) e [stable-ts](https://github.com/jianfch/stable-ts), na IA do Estúdio.
- [FFmpeg](https://ffmpeg.org/), [Rubber Band](https://breakfastquay.com/rubberband/), [pedalboard](https://github.com/spotify/pedalboard), [librosa](https://librosa.org/) e [pyloudnorm](https://github.com/csteinmetz1/pyloudnorm), no processamento de áudio.
- [youtubedl-android](https://github.com/yausername/youtubedl-android) e [yt-dlp](https://github.com/yt-dlp/yt-dlp), nos downloads do app.
- [LRCLIB](https://lrclib.net/), pela base aberta de letras sincronizadas.
- Sons de chuva e tempestade em domínio público (CC0), do OpenGameArt ([créditos](apps/extension/public/textures/CREDITOS.md)).

---

## 📄 Licença

Distribuído sob a licença [MIT](LICENSE). As bibliotecas de terceiros mantêm suas próprias licenças.
