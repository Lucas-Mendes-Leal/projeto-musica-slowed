# ADR 002 — Caminho Canônico, Governança e Fluxo Multi-Agente

**Status:** Aceita  
**Data:** 2026-12-07

---

## Contexto

Com base na experiência consolidada no `projeto-gestao-curriculo`, este projeto precisa nascer desde o primeiro dia fora de pastas sincronizadas pelo OneDrive, com governança unificada entre múltiplos agentes (**Antigravity**, **GitHub Copilot CLI** e **Claude Pro**) e persistência de contexto via `ai-memory`.

---

## Decisões

### 1. Caminho Canônico Fora do OneDrive
- **Pasta oficial:** `C:\projetos\projeto-musica-slowed`.
- Manter fora do OneDrive evita travamentos e lentidão em `node_modules/`, builds do Vite/CRXJS, ambientes virtuais Python (`.venv/`) e arquivos `.sqlite` na Fase 3.

### 2. Fonte Única de Regras e Memória Persistente
- **`AGENTS.md` + `CLAUDE.md` (`@AGENTS.md`):** garantem que Antigravity, GitHub Copilot CLI e Claude sigam exatamente as mesmas regras sem manter dois manuais divergentes.
- **`.ai-memory.toml`:** fixa `workspace = "default"` e `project = "projeto-musica-slowed"`. Todos os agentes que operam em modo estático devem passar ambos explicitamente em chamadas de leitura e escrita.
- **Sem arquivos soltos de memória:** não criar `memoria.md` nem `handoff.md`; histórico, decisões e continuidade ficam em `docs/` e no `ai-memory`.

### 3. Divisão de Papéis no Fluxo Multi-Agente
- **Antigravity (Coordenador / Arquiteto / UI/UX):** planejamento por etapas, contratos de tipos e APIs, design de interface (Popup e Aba Arquivo Local / Estúdio), validação visual no navegador, revisão de `git diff` e checagem final dos testes.
- **GitHub Copilot CLI (Executor de Tarefas Fechadas):** acionado pelo coordenador via executável standalone `%LOCALAPPDATA%\GitHubCopilotCLI\copilot.exe` para implementar módulos com contrato bem definido, fórmulas puras, suítes de testes (`Vitest` / `pytest`) e scripts utilitários, sempre com `-s` (`--silent`), `--deny-tool "shell(git push)"` e bloqueio de arquivos sensíveis (`.env*`).
- **Claude Pro (Revezamento de Cota):** atua em continuidade direta na mesma pasta via `CLAUDE.md` e `ai-memory` quando a cota do agente principal estiver baixa, sem edição simultânea nos mesmos arquivos.

### 4. Três Modos Práticos de Operação
1. **Planejador → Executor (`copilot -p`):** o coordenador define arquivos-alvo, assinaturas, critérios de aceite e comandos de teste; o Copilot CLI executa e o coordenador revisa o `git diff`.
2. **Paralelo Isolado (`git worktree`):** quando duas frentes avançam ao mesmo tempo (ou quando a versão principal já estiver carregada no navegador em uso diário), usar `git worktree` em pasta separada fora do OneDrive e mesclar somente após todos os testes passarem.
3. **Revisão Cruzada (*Cross-Review*):** após concluir uma etapa maior, outro agente revisa o `git diff` apenas em modo leitura contra `AGENTS.md` e `docs/spec.md` procurando bugs, violações de contrato ou vazamento de privacidade.

---

## Regras de Segurança na Delegação
- Nunca dois agentes editando o mesmo arquivo na mesma árvore simultaneamente.
- Sempre usar `--deny-tool "shell(git push)"` em execuções delegadas ao Copilot CLI.
- Nunca expor caminhos reais com nome de usuário do sistema em documentação ou código versionado — usar `%LOCALAPPDATA%` ou caminhos relativos.

---

## Consequências

- **Positivas:** reaproveitamento imediato da disciplina do `projeto-gestao-curriculo`, economia de tokens/cotas e zero conflito de sincronização de arquivos no Windows.
- **Negativas / Trade-offs:** exige manter contratos claros em `docs/arquitetura-v1.md` e `docs/plano.md` antes de delegar qualquer implementação paralela.
