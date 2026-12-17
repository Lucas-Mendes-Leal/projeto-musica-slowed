# ADR 013 — App Android nativo em Kotlin, ao lado do app atual

- **Data:** 2026-12-17
- **Estado:** aceita (decisão do usuário)
- **Substitui em parte:** ADR 004 e ADR 005 no que diz respeito às telas e ao motor de som do APK rodarem no WebView.

## Contexto
O APK atual é uma casca Kotlin com as telas (Player, Playlists, Estúdio) e o motor de som (Web Audio API) rodando num WebView, reaproveitando a aba "Arquivo Local" da extensão. Na Etapa 17.2 (fundos animados do Player), a medição no moto g05 mostrou que o WebView redesenha a tela inteira a cada quadro: com a música tocando, o app + WebView foram de ~58% de processador (sem animação) para ~136% (10 quadros por segundo), ~196% (20) e ~224% (30); um quadradinho de 4 px mudando 10 vezes por segundo já somou ~55%. O usuário considerou inaceitável que o app de música do celular dependa de um navegador embutido.

## Decisão
1. Construir um **app Android nativo** (Kotlin + Jetpack Compose, som sobre Media3/ExoPlayer com processamento próprio), do zero, reaproveitando o código Kotlin que já existe.
2. O **app atual continua** instalado e mantido até o novo ter tudo (identificadores diferentes, os dois juntos no celular). Ele só é aposentado com o OK do usuário.
3. A **aba Online** (YouTube) continua em WebView, porque é o próprio site.
4. A **extensão do PC não muda**; o motor web vira a referência do som.
5. **Presets continuam com uma fonte só** (`packages/audio-presets`), com o catálogo Kotlin gerado na compilação.
6. Cada parte, **principalmente o som**, só é aceita com testes de comparação antes × depois (medidas objetivas com limites definidos e teste cego com o usuário). Os testes de comparação ficam rodando sempre, para os dois motores não se separarem.
7. A Fase 17 (Player mais vivo) fica **pendente** e é retomada no app nativo.

## Consequências
- Trabalho grande e longo; o plano está em [`docs/plano-app-nativo.md`](../plano-app-nativo.md).
- O som passa a ter duas implementações (web e nativa) presas pelos testes de comparação.
- Desempenho e bateria melhores no celular, animações baratas, integração direta com o Android.
- Regras que continuam: custo zero, tudo local, sem DRM, limitador em toda cadeia, português simples, nada de áudio pessoal ou nomes de músicas no repositório.
