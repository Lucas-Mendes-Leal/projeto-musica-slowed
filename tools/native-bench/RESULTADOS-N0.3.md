# N0.3 — resultados da bancada (moto g05, 2026-12-17)

Bancada: `tools/native-bench` (app "SlowCore Bancada", Media3 1.11.1, compileSdk 36, Kotlin 2.2.10). Arquivos de teste sintéticos gerados no PC com ffmpeg (não vão para o Git). Como rodar: ver o comentário no topo de `MainActivity.kt`.

## Parte A — custo da cadeia por bloco (1024 quadros a 48 kHz = 21,3 ms de orçamento)
| Caso | Média ms | p99 ms | Máx ms | % de 1 núcleo |
|---|---|---|---|---|
| C++ sem reverb (filtros, saturação 2x, 8D, texturas, compressor, limitador) | 0,89 | 1,19 | 2,19 | 4,2 |
| C++ reverb 3 s, partição 256 (Signalsmith) | 8,98 | 11,8 | 25,6 | 42 |
| C++ reverb 3 s, partição 512 | 4,94 | 5,11 | 5,64 | 23 |
| C++ reverb 3 s, partição 1024 | 2,99 | 3,11 | 3,60 | 14 |
| C++ reverb 3 s, partição 2048 | 2,03 | 3,17 | 3,26 | 9,5 |
| C++ reverb 1 s / 4 s (p512) | 2,35 / 6,21 | | | 11 / 29 |
| C++ FFT ingênua p512 | 8,98 | 9,16 | 10,0 | 42 |
| Kotlin FFT ingênua p512 (1ª / 2ª vez) | 8,94 / 9,16 | 18,1 / 18,6 | 18,7 / 38,6 | 42 / 43 |

- Kotlin empata com C++ na média com o MESMO algoritmo, mas tem picos 2x maiores (p99 18 ms, máx 38 ms > orçamento).
- FFT otimizada (Signalsmith) é 1,8x mais rápida que a ingênua.
- Denormais: sem diferença com/sem flush-to-zero nem na cauda em silêncio (4,86 x 4,85 ms; Kotlin cauda 7,8 ms). Neste processador não pesam.

## Parte B — Media3 tocando de verdade (AAC 44,1 kHz sintético, 0,8x, cadeia C++ p512)
- Velocidade NO COMEÇO da cadeia funciona: posição avançou 0,800 por segundo; troca ao vivo 0,8 → 1,25 deu 1,249/s, sem falha.
- Modo "params" (setPlaybackParameters do Media3) faz flush do processador a cada troca → apaga a cauda do reverb. Modo "live" (velocidade direto no nosso processador + mapa de posição próprio) não faz. Escolher "live".
- Buffer: 500 ms padrão (88200 bytes); 250 e 150 ms só valem com `setTargetPcmBufferDurationUs`. 60 s com tela apagada: 0 falhas nos três.
- CPU do processo com tela apagada: 37% quando a thread do player cai num núcleo grande (A75, ~7 ms/bloco); 75% quando cai num pequeno (A55, ~18,9 ms/bloco = ~80% do bloco). Sem falhas, mas sem folga → reverb precisa de partição não uniforme (cauda em blocos grandes).

## Parte C — bases com a tela apagada (60 s, mesmo áudio)
| Caso | CPU do processo | Thread mais ocupada |
|---|---|---|
| Original (Media3 1,0x, sem efeito) | 14,8% | 6% |
| Original com offload pedido (MP3) | 12,4% | 6% — offload **não ligou** |
| Velocidade do Media3 (Sonic) 0,8x, sem efeitos | 14,1% | 5% |
| Cadeia completa C++, reverb partição 512 | 73,8% | 65% (núcleo pequeno) |
| Cadeia completa C++, reverb partição 2048 | 35,2% | 27% (núcleo pequeno) |

- Comparação: o app atual (WebView) tocando usava ~58% (app + processo do WebView, tela acesa, sem fundo animado).
- **Offload:** o moto g05 não lista nenhuma saída de offload (`dumpsys media.audio_policy`), então nele o modo economia por chip dedicado não existe; tocar sem efeito já custa só ~15%.
- **Bateria:** com o USB ligado a corrente lida da bateria mistura carga e consumo e não serviu. O gasto foi estimado pelo tempo de CPU (acima). Temperatura da bateria ficou entre 27 e 28 °C em todos os casos.
- **Limitador (bancada):** entrada +12 dB → pico de saída 0,891 (−1,0 dBFS por amostra). Pico verdadeiro (entre amostras) ainda não medido: fica para a N1.3.

## Conclusões para a N0.4
1. **Motor em C++** (NDK). Kotlin empatou na média com o mesmo algoritmo, mas teve picos de atraso 2x maiores, alguns acima do tempo do bloco.
2. **Velocidade no começo da cadeia, controlada pelo nosso processador** ("live"), com mapa de posição próprio. Funciona no Media3 1.11.1 sem falhas e com posição certa; o modo do Media3 (`setPlaybackParameters`) apaga a cauda do reverb a cada troca.
3. **Reverb com partição não uniforme** (blocos pequenos no começo, grandes na cauda) e FFT otimizada: o reverb é ~80% do custo; com blocos de 2048 a cadeia inteira cabe com folga até num núcleo pequeno.
4. **Buffer:** 500 ms padrão funciona; 250 e 150 ms também sem falhas (via `setTargetPcmBufferDurationUs`). Usar 250 ms para os controles responderem mais rápido.
5. **Flush-to-zero** ligado por segurança, mas denormais não pesaram neste processador.
6. **Build:** Media3 1.11 exige compileSdk 36 e Kotlin 2.2.
