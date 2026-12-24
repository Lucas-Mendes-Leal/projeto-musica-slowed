# Processo de Trabalho — SlowCore Studio

Combinado para manter qualidade, velocidade e segurança em um repositório pensado para ser **público no GitHub**, sem retrabalho e sem desperdício de contexto. Complementa o [`AGENTS.md`](../AGENTS.md) e as ADRs em [`docs/decisoes/`](decisoes/).

---

## 1. Comunicação e Fluxo de Decisão

- Responder em **português simples**, com o resultado primeiro. Se um termo técnico de áudio for necessário (como *BPM*, *reverb*, *limiter* ou *clipping*), explicar em uma frase curta.
- Perguntar somente o que realmente depende de decisão do usuário.
- Avançar uma micro-etapa por vez conforme [`docs/plano.md`](plano.md). Se uma tela ou regra ainda não estiver decidida, mostrar a proposta **antes de programar**.
- Toda sugestão nova fora do combinado deve ficar explícita como sugestão e ser registrada em `plano.md` após aprovação.
- Só reportar algo como funcionando depois de testar e conferir de verdade; dizer com clareza o que ainda não foi testado.

---

## 2. Quando Usar `git worktree` (Pasta Separada)

- **Fase 0 e mudanças só em documentação:** podem ser feitas diretamente na pasta principal (`C:\projetos\projeto-musica-slowed`).
- **Desenvolvimento paralelo ou versão já instalada no dia a dia:** quando o usuário já estiver usando a extensão carregada no Chrome/Android ou o Estúdio V3 no dia a dia, ou quando o Copilot CLI trabalhar em paralelo ao Antigravity, criar uma cópia isolada via `git worktree` em `C:\projetos\wt-slowcore-<etapa>` e só mesclar na `main` após testes verdes.

---

## 3. Quanto Testar em Cada Mudança

| Tipo de mudança | O que conferir antes de concluir |
|---|---|
| **Só documentos** | Reler links internos relativos e rodar checagem de privacidade/higiene |
| **Mudança pequena (texto, ajuste de preset, correção isolada)** | Testes unitários ligados ao módulo + `tsc --noEmit` + conferência visual rápida se mexer em tela |
| **Etapa grande ou funcionalidade nova** | Testes unitários por parte + suíte completa (`Vitest`, `tsc --noEmit`, `vite build`; na V3 também `pytest` e `ruff`) + conferência visual |
| **Motor de áudio / exportação** | Validar com sinais sintéticos gerados em código (senoide / pulso de batida em BPM conhecido), verificando cabeçalho WAV, duração esperada, ausência de clipping (`peak <= 1.0`) e funcionamento do bypass |
| **Banco de dados (V3)** | Ensaio em cópia do SQLite antes de migrar o banco local real, com backup salvo em `data/backups/` |

---

## 4. Conferência Visual de Telas

- **Popup da Extensão (`~380 px` de largura):**
  - Conferir sem barra de rolagem horizontal, botões com boa área de clique, estados de erro/aba não suportada legíveis e sliders fáceis de ajustar no mouse e teclado.
- **Gaveta Lateral Mobile (V2 em `m.youtube.com`):**
  - Conferir em **360–430 px** que o botão flutuante não cobre botões essenciais do player nem causa rolagem horizontal, e que os alvos de toque são confortáveis.
- **Aba Arquivo Local / PWA (V1/V2) e Estúdio Web (V3):**
  - Conferir nas larguras **1366, 1024, 768 e 390 px**, garantindo boa leitura e controles acessíveis sem sobreposição.
- **Regra de acessibilidade:** cor nunca transmite informação sozinha — todo estado (ativo, desligado, modo automático, risco de distorção) deve ter texto ou número visível.

---

## 5. Checklist Obrigatório de Privacidade e Repositório Público

Como este projeto é destinado ao **GitHub público**, antes de **qualquer `git commit`** conferir:
1. **Zero arquivos de mídia pessoais:** nenhum `.mp3`, `.wav`, `.flac`, `.ogg`, `.m4a`, `.mp4`, `.mkv`, `.webm` rastreado no `git status`.
2. **Zero dados pessoais ou caminhos locais da máquina:** procurar em todo conteúdo novo por:
   - e-mails pessoais, telefones, chaves de API ou `.env`;
   - caminho com nome de usuário do Windows (`C:\Users\<usuario>\...` — usar `%LOCALAPPDATA%` ou caminho relativo);
   - menções acidentais a dados do usuário em screenshots ou exemplos.
3. **Zero código de contorno de DRM:** confirmar que não há scripts que violem proteção Widevine/EME.
4. **Licenciamento limpo:** qualquer código ou recurso de terceiros adicionado deve ter licença compatível com `MIT` (nunca inserir áudio ou IR proprietária sem licença livre comprovada).

---

## 6. Política de Commit, Push e Gerenciamento de Contexto

- **Autorização de Git:** o **Antigravity** (coordenador) está autorizado a executar `git commit` e `git push origin main` ao final de cada micro-etapa validada após testes verdes e checklist de privacidade; o **GitHub Copilot CLI** permanece bloqueado para `git push` e o **Claude** só executa commit/push mediante autorização na conversa atual (ver [`docs/decisoes/003-testes-commits-e-qualidade.md`](decisoes/003-testes-commits-e-qualidade.md)).
- **`/compact`:** usar no meio de uma etapa grande se a conversa ficar longa.
- **`/clear`:** usar somente ao terminar uma etapa completa com testes verdes e tudo salvo no Git e no `ai-memory`.
- **`ai-memory`:** nunca depender do projeto padrão sem confirmar; usar sempre `workspace = "default"` e `project = "projeto-musica-slowed"`.

---

## 7. Testar o App Nativo no Celular

- **Montar e instalar:** JDK 17 e Gradle 8.10.2 (o repositório não tem `gradlew`), a partir de `apps/android`: `gradle -p . :nativo:assembleMedicao -PabiFilter=arm64-v8a`. A variante `medicao` é o código da versão final com a chave de teste: usar sempre ela para medir, porque a `debug` é bem mais lenta. Instalar com `adb install -r`, por cima, sem apagar os dados.
- **Erro "Unresolved reference" em função que existe**, depois de um "Daemon compilation failed": é o cache do compilador estragado. Apagar `apps/android/nativo/build/kotlin` e `apps/android/nativo/build/tmp/kotlin-classes` e montar de novo.
- **Fluidez:** `adb shell dumpsys gfxinfo com.slowcore.nativo framestats`. Olhar o intervalo entre os quadros (16 a 17 ms), e não só o uso do processador.
- **"Remover animações":** depois do teste, gravar `settings put global animator_duration_scale 1` e só então apagar o ajuste. Só apagar deixa o celular com as animações desligadas.
- **Antes de mexer em um ajuste do celular** (rotação, animações, visual escolhido), anotar o valor e devolver no fim.
- **O aparelho é do usuário:** ele desbloqueia; nunca digitar o PIN, nunca mexer nos dados do app antigo e nunca publicar o que aparece na tela (nomes de músicas, avisos, contatos).
- **Peso no PC:** montagem do Android e testes em Python juntos ocupam o processador inteiro. Ver antes se há jogo ou outro trabalho pesado aberto e, ao acabar, encerrar o Gradle (`gradle --stop`).
