# ADR 007 — Misturas de velocidade + ambiente e texturas (Fita, Chuva, Tempestade)

**Status:** Aceita  
**Data:** 2026-12-09  
**Complementa:** [ADR 001](001-arquitetura-hibrida-e-limites-legais.md) (limites legais e proteção auditiva) e [ADR 005](005-android-caminho-c-bolha-audioeffect.md) (Bolha)  
**Plano:** [`docs/plano.md`](../plano.md), Fase 6 (Etapas 6.0–6.7)

---

## Contexto

Até a Fase 5 cada preset era uma coisa só: ou mudava a velocidade (Slowed, Nightcore...) ou o ambiente (Debaixo d'Água, Lo-Fi...). Os vídeos que inspiram o projeto juntam os dois ("Nightcore + Debaixo d'Água", "Slowed + Chuva"). A Fase 6 permite misturar e cria três ambientes com textura de som própria. As regras precisam ser iguais na extensão, no APK e no Estúdio V3, e não podem estourar volume.

## Decisões

### 1. Mistura = 1 preset de velocidade + 1 ambiente (fonte única em `packages/audio-presets`)
- Velocidade: `slowed-reverb`, `super-slowed`, `ultra-slowed`, `daycore`, `nightcore`, `sped-up`. Ambiente: os outros 12 (`lofi` ... `storm`). `normal` + ambiente = o ambiente sozinho.
- O resultado guarda `presetId` (da velocidade) e o campo opcional `ambienceId`. Sem mistura o campo some do JSON, e dados antigos continuam válidos. `ambienceId` só vale junto de um preset de velocidade (o *clamp* descarta o resto).
- Regras de `combinePresets()` / `mixAmbienceIntoSettings()`:
  - velocidade e tom vêm do preset de velocidade;
  - **um só eco**: a sala do eco mais forte, com teto de 60 %;
  - corte de agudos = o **menor** (mantém o anti-chiado do Nightcore); corte de graves e saturação = o maior;
  - graves = o corte do ambiente, se ele cortar; senão o maior, com teto de +7 dB;
  - médios, agudos, 8D e texturas vêm do ambiente.
- Modo Automático: a velocidade vem do BPM e depois o ambiente é misturado por cima.
- Trocar de preset com o preset inteiro (`presetId` presente) limpa `ambienceId` e as texturas que o novo preset não traz: a chuva não "gruda" no próximo preset.

### 2. Paridade TypeScript × Python por arquivo gerado
- `buildPresetCombinations()` gera `packages/audio-presets/schema/preset-combinations.json` (7 × 13 = 91 misturas). Um teste do pacote garante que o arquivo está em dia; o backend confere `combine_presets()` do Python contra ele, mistura por mistura (mesmo esquema do `official-presets.json`).
- Pior caso medido (54 misturas de velocidade com sinal de graves forte): todas abaixo de -1 dBFS; a maior foi *Ultra Slowed + Áudio 8D*, com -1,55 dBFS.

### 3. Texturas como campos opcionais (0 = ausente)
- `wowFlutter`, `tapeHiss`, `rainLevel` e `stormLevel` (0–1). Só aparecem nos presets Fita Cassete, Chuva e Tempestade e nas misturas com eles.
- **Fita Cassete** (gerada por código): atraso modulado (*wow* de 0,55 Hz, ~1,6 % de desvio de tom no máximo, mais *flutter* de 6,5 Hz) e chiado branco filtrado entre 1,5 e 7 kHz, bem abaixo da música. O chiado some com o vídeo pausado.
- **Chuva e Tempestade usam gravações reais em domínio público (CC0)**. A primeira versão, sintetizada por código, foi reprovada no teste de ouvido porque soava como chiado.
  - Fontes: Ylmir ("Rain (loopable)") e kindland ("rain and thunders"), ambas do OpenGameArt. Créditos em [`apps/extension/public/textures/CREDITOS.md`](../../apps/extension/public/textures/CREDITOS.md).
  - [`apps/extension/scripts/build_rain_textures.py`](../../apps/extension/scripts/build_rain_textures.py) corta abaixo de 250 Hz e acima de 10 kHz, faz emenda de loop de 2 s e grava Opus de 64 kbps (~550 KB juntos).
  - O `.gitignore` continua bloqueando todo `.ogg`, com exceção só desses dois arquivos.

### 4. Volume da chuva: 14 LU abaixo da música, seguindo a música
- Análise das versões "slowed + rain" de referência (voz separada com Demucs na GPU): a chuva fica de 19 a 37 LU abaixo da música, sem graves e com agudos suaves. As prévias A/B fixaram **14 LU abaixo** (nível 0,5; cada dobro do nível soma 6 dB), **sem abaixar nos picos** (o *ducking* escondia a chuva justo onde ela devia aparecer).
- Ao vivo (extensão e APK), um medidor (`AnalyserNode` com filtro K aproximado):
  - a primeira medida já vale;
  - a chuva desce rápido quando a música acalma (~0,8 s) e sobe devagar quando ela cresce (~2,5 s);
  - acompanha na hora o volume e o mudo do player.
  - A média lenta de 4 s em potência, usada antes, deixava a chuva alta por ~18 s depois de um refrão.
- Na exportação (WAV do Arquivo Local e Estúdio V3) vale o volume médio da faixa inteira. Ganho com teto de 0 dB; tudo passa pelo *limiter*.

### 5. Entrega dos loops em cada plataforma
- **Extensão:** `chrome.runtime.getURL('textures/...')` (`web_accessible_resources`).
- **APK:** sem `chrome.runtime`, a página pede o loop pela ponte `SlowCoreAndroid.readTextureBase64`, que só entrega os dois arquivos da lista. Assim nada esbarra em CORS/CSP do YouTube. `build:android-assets` copia os loops para `assets/textures/`.
- **Estúdio V3:** lê os mesmos arquivos de `apps/extension/public/textures` (sem cópia duplicada no repositório).
- **Bolha** (efeitos nativos sobre outros apps): não tem Fita nem Chuva, porque o Android não deixa somar som ao áudio de outro app. Os chips Slowed/Nightcore/Sped Up levam o ambiente escolhido na Bolha para o player do SlowCore.

## Consequências
- Um preset novo de ambiente entra só no pacote: as misturas, o JSON de paridade e as telas o recebem automaticamente.
- Limites conhecidos: no Modo Compatibilidade (*tabCapture*), o chiado e a chuva continuam com o vídeo pausado. Na exportação, a chuva segue o volume médio, não o momento a momento.
- Nenhuma gravação de terceiros sem licença livre; nenhuma API paga; tudo local.
