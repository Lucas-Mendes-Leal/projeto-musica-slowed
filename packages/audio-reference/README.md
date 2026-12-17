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
- **Limitador (antes da correção):** com música normal (pico −3 dBFS), 54 de 98 presets e misturas de 1 ambiente passavam de −1 dBFS, e o pior chegava a +0,75 dBFS. Nas 306 misturas de 2 ambientes, 277 passavam de −1 dBFS e 173 passavam de 0 dBFS (pior: +1,9 dBFS). Com a música +12 dB, quase todas passavam de 0 dBFS.
- **Limitador (depois da correção, pendência 18.P1):** o compressor passou a começar em −4 dBFS (joelho 0, razão 20, sem o ganho automático, cuja conta foi conferida no próprio Chrome), seguido de uma trava fixa (`apps/extension/src/audio/peakGuard.ts`). Nenhuma das 1.140 renderizações com efeito passa de −1 dBTP: o pior caso é −1,13 dBTP, com 8D e música +12 dB; com música normal, o pior é −2,2 dBTP. Sinais baixos saem 0,4 dB mais baixos que antes (era o ganho automático), e o preset Normal continua igual bit a bit. O teste `webReference.test.ts` confere isso em toda a referência.

## Medidor (N1.3, em andamento)
`src/meter.ts`: pico verdadeiro (sobreamostragem 4x com filtro sinc de janela Kaiser, 128 pontos). As outras medidas da N1.3 entram aqui.
