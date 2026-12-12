# Expansão de Players Web e Limites Técnicos de DRM

O **SlowCore Studio** opera 100% localmente no navegador sobre as APIs padrão da Web (*HTMLMediaElement* + *Web Audio API*), sem servidores intermediários e sem violar proteções de direitos autorais.

---

## 1. Players suportados e modelo de permissões

| Plataforma / Site | Permissão | Como funciona |
| :--- | :--- | :--- |
| **YouTube** (`www.youtube.com`, `youtube.com`) | Habilitada por padrão | Injeta controles e conecta o grafo DSP ao `<video>` principal sem recarregar em trocas SPA. |
| **YouTube Music** (`music.youtube.com`) | Habilitada por padrão | Captura player de música e preserva preset lembrado por faixa (`youtube:<id>`). |
| **YouTube Mobile** (`m.youtube.com`) | Habilitada por padrão | Exibe botão flutuante + gaveta lateral (*Shadow DOM*) sensível ao toque. |
| **SoundCloud** (`soundcloud.com`, `*.soundcloud.com`) | **Opcional** (ativada pelo usuário) | Ao abrir o popup ou expandir **Sites extras**, você autoriza `soundcloud.com` em 1 clique. O script registra em `scripting` e passa a controlar `<audio>` / `<video>`. |
| **Bandcamp** (`bandcamp.com`, `*.bandcamp.com`) | **Opcional** (ativada pelo usuário) | Autorização por 1 clique via `optional_host_permissions`; controla o `<audio>` nativo de faixas e álbuns. |
| **Outros players HTML5** (`http://` ou `https://`) | **Opcional por origem** | Para rádios web, sites pessoais ou players abertos com tags `<audio>` ou `<video>`, o popup oferece *"Ativar SlowCore em <domínio>"* pedindo acesso apenas àquele domínio específico. |

### Como gerenciar ou remover sites autorizados
1. Abra o popup do **SlowCore Studio** e expanda **Sites extras (SoundCloud, Bandcamp e HTML5)**.
2. Ative ou remova **SoundCloud**, **Bandcamp** ou qualquer domínio HTML5 individual a qualquer momento.
3. No navegador (`chrome://extensions` ou `edge://extensions` → **Detalhes** → **Acesso a sites**), o usuário também pode revogar permissões opcionais globalmente.

---

## 2. Limite técnico conhecido em HTML5 genérico (CORS)
Quando a extensão aplica `createMediaElementSource()` sobre um elemento `<audio>` ou `<video>` cujo arquivo vem de outro domínio (*CDN externa*) sem cabeçalho `Access-Control-Allow-Origin` compatível, a política de segurança do navegador (*CORS*) silencia a saída do `MediaElementAudioSourceNode`.
- Em **YouTube / YT Music** e sites configurados com CORS aberto, o áudio completo (reverb, EQ, saturação, filtro anti-chiado e 8D) funciona normalmente.
- **Bandcamp:** o áudio vem de outro domínio, sem CORS, e um efeito completo deixaria a música **muda**. O SlowCore percebe isso, usa só velocidade e tom e mostra um aviso.
- **SoundCloud:** o site cria o `<audio>` fora da página e já o liga ao próprio `AudioContext`. No **app Android**, o SlowCore encaixa os efeitos nessa ligação e tudo funciona. Na **extensão do PC** isso ainda não existe (Etapa 10.10). Parte das faixas tem DRM (`encrypted-hls`) e não toca no app; o projeto não contorna.
- Caso um site terceirizado genérico apresente bloqueio CORS do servidor externo, use o modo **Arquivo local** na extensão ou no **SlowCore Studio** de desktop para arquivos próprios.

---

## 3. Limites técnicos e legais de serviços com DRM
Serviços comerciais de assinatura por streaming — como **Spotify Web**, **Apple Music**, **TIDAL**, **Deezer**, **Amazon Music**, **Netflix**, **Prime Video** e **Disney+** — protegem suas faixas e vídeos com **EME / DRM** (*Widevine*, *FairPlay* ou *PlayReady*).

1. **Bloqueio por especificação da W3C:** quando uma mídia está protegida por DRM no navegador, a especificação EME impede intencionalmente que qualquer extensão leia ou modifique as amostras PCM via `Web Audio API`.
2. **Impossibilidade física em *Nightcore* / *Sped Up* ao vivo:** mesmo em softwares desktop externos que capturam áudio após a saída do sistema operacional, não é possível acelerar uma música ao vivo porque os trechos futuros ainda não foram reproduzidos pelo servidor de streaming.
3. **Compromisso do projeto:** o **SlowCore Studio** nunca quebra nem descriptografa DRM. Por padrão, domínios com DRM conhecidos não recebem injeção automática de conteúdo.

---

## 4. Modo Compatibilidade (Beta — Chrome/Edge Desktop)

Para usuários no computador (**Chrome**, **Edge** ou derivados Chromium Desktop) que desejam aplicar *Slowed + Reverb* ou *Nightcore* em sites com **DRM por software (Widevine L3)** — como **Spotify Web** e **Deezer** — ou resgatar players HTML5 bloqueados por **CORS**, o popup oferece o **Modo Compatibilidade (Beta)** ativado exclusivamente por clique manual.

### Como funciona a arquitetura híbrida (100% dentro das APIs padrão do navegador)
1. **Efeitos em tempo real (`chrome.tabCapture` + Offscreen Document MV3):** ao clicar em *Ativar Modo Compatibilidade (Beta)*, o navegador autoriza a captura da saída de áudio já renderizada na aba e a envia para uma página oculta da extensão (`src/offscreen/index.html`), aplicando *Reverb*, equalização, filtro anti-chiado, saturação, áudio 8D e proteção contra estouro (*Limiter*) com retorno aos alto-falantes.
2. **Velocidade e tom de fita (`playbackRate` + `preservesPitch = false`):** um pequeno gancho pontual no contexto da página localiza elementos `<audio>` / `<video>` (inclusive players criados fora do DOM visível, comuns no Spotify Web) para ajustar velocidade e variação natural de tom quando suportado pelo player.

### Limitações conhecidas e transparentes
- **Apenas no PC (Chrome/Edge):** a API `chrome.tabCapture` não existe no Firefox Android (`.xpi`) nem no APK Android; no empacotamento mobile essas permissões são removidas automaticamente.
- **Ativação por clique manual:** exige interação direta no popup e faz o navegador exibir o indicador visual de captura de áudio na aba ativa.
- **Proteção por hardware:** se o navegador estiver usando caminho de DRM por hardware (*Widevine L1* ou *PlayReady* estrito), o sistema operacional pode silenciar a captura da aba.
- **Manutenção contínua de players web:** alterações internas nos players web de terceiros podem exigir ajustes ocasionais no gancho de velocidade, mantendo os efeitos de áudio via `tabCapture` como alternativa independente.
