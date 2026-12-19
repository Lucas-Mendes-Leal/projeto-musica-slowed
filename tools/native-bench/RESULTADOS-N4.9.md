# N4.9 — desempenho tocando (moto g05, 2026-12-19)

Os dois apps tocando uma música em Slowed + Reverb (0,85x), volume zero, cabo ligado. Medido com `cpu_work.py`: trabalho = tempo × velocidade × força do núcleo, em % de um núcleo grande no máximo. App novo na versão `medicao` (o código da versão final, sem o modo de teste do Android). As músicas não eram a mesma: a do app atual dura 1:30 e a do novo, 2:35, ambas em repetição.

| | App atual | App novo | Novo ÷ atual |
|---|---|---|---|
| **Tela apagada** (app + tela do WebView ou decodificador; média de 60 s e 45 s) | 28,7 | 11,0 | **38 %** |
| Tela apagada, com o som do sistema (mistura e Dolby) | 44,8 | 22,6 | 50 % |
| Tela acesa, no Player (40 s e 45 s) | 50,7 | 14,7 | 29 % |

- **Meta (menos da metade do app atual): cumprida** com a tela apagada, que é o uso principal.
- A tela acesa ainda não é uma comparação justa: o Player do app novo não tem capa, onda nem letra (N5.1).
- Só pelo tempo, sem contar a velocidade dos núcleos, a tela apagada dá 40 % contra 59 % de um núcleo: com menos trabalho, o Android deixa os núcleos mais lentos.
- **Bateria: não medida.** Com o cabo ligado e a carga em 100 %, o celular informa corrente zero.

## O que gastava à toa
Tempo do app novo com a tela apagada, sem o decodificador: 49,5 % de um núcleo antes, cerca de 33 % depois (a primeira medida foi na versão de teste do Android, que é mais lenta).

| Causa | Conserto |
|---|---|
| O Media3 acordava a cada 10 ms | `experimentalSetDynamicSchedulingEnabled`: acorda quando metade da reserva de 250 ms tocou. No teste do aparelho, a linha do tocador foi de 38 % para 12 % de um núcleo com WAV, sem falha de som até 1,5x com +7 semitons |
| O serviço olhava a posição 10 vezes por segundo | `TickPacing`: 1 por segundo; 10 só com o volume baixando no timer para dormir |
| A tela se atualizava 4 vezes por segundo mesmo apagada | `repeatOnLifecycle(STARTED)`, e só a posição |
| A conta da convolução do reverb, um número por vez | 4 por vez (`simd.h`), na mesma ordem: igual bit a bit em 195 gravações no PC e no celular. O motor inteiro gasta 41 % menos num núcleo pequeno e 34 % menos num grande |

Testado e descartado: somar duas partes do reverb por volta ficou mais lento nos núcleos pequenos.

O que sobra no app novo: o motor e o tocador (6,2), a conversa com o decodificador (1,7) e o resto (1,1); o decodificador de MP3 do Android gasta mais 2,0.
