# @slowcore/audio-reference

Ferramentas para provar que o som do app nativo é igual ao do motor web (Fase 18, [ADR 014](../../docs/decisoes/014-motor-nativo-cpp-e-limites-de-teste.md)).

## Sinais de teste (N1.1)
`src/signals.ts` gera 13 sinais por código, com semente fixa (sempre os mesmos bits), a qualquer taxa de amostragem. Nenhuma música comercial.

```
npm run signals --workspace=@slowcore/audio-reference            # grava WAV em data/audio-reference/signals/
```

## Referência do motor web (N1.2)
`scripts/render-web-reference.mjs` abre o Chrome (ou Edge) instalado **sem tela**, carrega uma página com o **mesmo** `offlineRenderer.ts` + `audioGraph.ts` da extensão e passa cada sinal pelos presets. A saída não é normalizada: é o que o motor entrega ao player.

```
npm run reference:web --workspace=@slowcore/audio-reference                  # conjunto "core" (~550 renderizações, ~5 min)
npm run reference:web --workspace=@slowcore/audio-reference -- --set full    # + todas as misturas de 2 ambientes (só resumo)
npm run reference:web --workspace=@slowcore/audio-reference -- --only cassette   # investigar um pedaço
```

- **O que vai para o Git:** `reference/web-<conjunto>.json`, com o navegador, tamanho, pico, RMS e impressão digital de cada renderização.
- **O que não vai para o Git:** os WAV, que ficam em `data/audio-reference/web/<navegador>/` e podem ser gerados de novo quando precisar.

### O que a referência mostrou (Chrome 159, 2026-12-17)
- **Repetição:** rodando duas vezes na mesma máquina, todos os resultados saem iguais bit a bit, **menos os que têm o efeito de fita** ("Fita Cassete"). Neles o próprio Chrome varia até 0,0001 (−79 dB), por causa do atraso modulado (wow/flutter). Esse é o piso natural desse efeito.
- **Limitador:** com música normal (pico −3 dBFS), **54 de 98** presets e misturas de 1 ambiente passam de −1 dBFS, e o pior chega a **+0,75 dBFS** (acima do máximo, o que no aparelho vira corte). Com a música +12 dB, 95 de 98 passam de 0 dBFS (até +3,2 dBFS com 8D). Nas **306 misturas de 2 ambientes**, com música normal, 277 passam de −1 dBFS e **173 passam de 0 dBFS** (pior: +1,9 dBFS). O "Normal" não passa por efeito nenhum. Isso confirma o achado da N0.1: o motor web atual não segura −1 dBTP. A decisão de corrigir o motor web é do usuário; o nativo tem que passar ([ADR 014](../../docs/decisoes/014-motor-nativo-cpp-e-limites-de-teste.md)).
