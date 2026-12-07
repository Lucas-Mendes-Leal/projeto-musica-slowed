# ADR 003 — Estratégia de Testes, Conventional Commits e Higiene de Repositório Público

**Status:** Aceita  
**Data:** 2026-12-07

---

## Contexto

O **SlowCore Studio** será usado pessoalmente, mas também será publicado no **GitHub** como repositório de portfólio. Isso exige três definições desde a Fase 0:
1. Como testar código de áudio sem commitar músicas reais protegidas por direitos autorais.
2. Como padronizar mensagens de commit e autorizações de envio ao GitHub.
3. Como impedir vazamento acidental de arquivos pessoais, segredos ou caminhos locais do Windows.

---

## Decisões

### 1. Pirâmide de Testes e Sinais Sintéticos (Sem MP3/WAV no Git)
- **Pacote compartilhado (`packages/audio-presets`):**
  - Testes unitários em `Vitest` cobrindo presets oficiais, limites seguros (`clampAudioSettings`), cálculo do Modo Automático (`computeAutoSettings`) para BPMs lentos, médios e rápidos, e serialização/validação JSON.
- **Extensão V1 / V2 Mobile (`apps/extension`):**
  - Testes unitários em `Vitest` para geração procedural de *Impulse Response*, estimativa de BPM em cima de **pulsos sintéticos gerados em memória**, codificador de cabeçalho WAV, armazenamento/LRU de presets, observador `m.youtube.com` e componente de gaveta lateral (*Shadow DOM*).
  - Validação de tipos e empacotamento: `tsc --noEmit` e `vite build` (além dos pacotes mobile `.crx` / `.xpi` e manifesto PWA na V2).
  - Validação manual assistida no Chrome/Edge desktop e em navegador Android compatível com YouTube, YouTube Music e arquivo local real (fora do repositório).
- **Estúdio V3 (`apps/studio`):**
  - Backend Python com `pytest` (usando sinais sintéticos gerados via `numpy`/`soundfile` em diretório temporário `tmp_path`, garantindo que nenhum arquivo de mídia real seja necessário para rodar os testes) + `ruff` para lint.
  - Teste de paridade de contrato garantindo que o backend Python aceita exatamente os JSONs gerados por `packages/audio-presets`.
  - Frontend com `Vitest` + `tsc --noEmit` + `vite build`.

### 2. Conventional Commits e Política de Commit / Push
- **Formato padrão:** `<tipo>(<escopo>): <descrição curta no imperativo>`
  - Tipos permitidos: `feat`, `fix`, `test`, `refactor`, `docs`, `chore`, `style`, `perf`.
  - Exemplos: `chore(repo): inicializa governanca e docs da fase 0`, `feat(presets): adiciona calculo auto-bpm com limites seguros`.
- **Repositório remoto:** `Lucas-Mendes-Leal/projeto-musica-slowed`, criado como **privado inicialmente** (mantendo toda a higiene de repositório público desde o primeiro commit para facilitar abertura futura como portfólio).
- **Fluxo autorizado de commit e push (aprovado em 07/12/2026):** ao final de cada micro-etapa validada com testes verdes e checagem de privacidade/higiene conferida, **somente o Antigravity** (coordenador) está autorizado a executar `git commit` e `git push origin main`. O **GitHub Copilot CLI** permanece bloqueado para `git push` (`--deny-tool "shell(git push)"`) e o **Claude** só executa commit/push mediante autorização na conversa atual.
- **Versionamento por marcos:**
  - `v0.1.0-mvp`: fechamento da Fase 1 (Extensão Desktop MV3 + 13 presets + Aba Arquivo Local).
  - `v0.2.0-mobile`: fechamento da Fase 2 (Mobile Android: `m.youtube.com` + botão/gaveta flutuante + `.crx`/`.xpi` + PWA offline).
  - `v0.3.0-studio`: fechamento da Fase 3 (Estúdio Web Local + Lote + Exportador MP4 YouTube).
  - `v0.4.0-gpu`: fechamento da Fase 4 (Demucs + troca de estilo na RTX 3060 + novos players).

### 3. Higiene Rigorosa de Repositório Público
- `.gitignore` bloqueia por padrão todas as extensões comuns de áudio e vídeo (`*.mp3`, `*.wav`, `*.flac`, `*.ogg`, `*.m4a`, `*.aac`, `*.opus`, `*.mp4`, `*.mkv`, `*.mov`, `*.webm`), `data/`, `output/`, `media/`, `.env*`, bancos `.sqlite`/`.db` e pastas de build/dependências.
- Antes de todo commit, checar `git status` e revisar o conteúdo novo contra vazamento de nome de usuário do Windows, e-mails pessoais, telefones, tokens ou qualquer material protegido por direitos autorais.

---

## Consequências

- **Positivas:** qualquer pessoa que clonar o repositório no GitHub consegue rodar 100% dos testes sem depender de arquivos de música externos nem internet, e o repositório permanece seguro contra vazamento de dados pessoais ou problemas de direitos autorais.
- **Negativas / Trade-offs:** a qualidade perceptiva do áudio (timbre do reverb e naturalidade do *Nightcore*/*Slowed*) continua exigindo audição humana em faixas reais antes de cada release, além dos testes automatizados matemáticos.
