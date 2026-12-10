# Pesquisa · estilo <NOME> (modelo)

> Copie este arquivo para `docs/pesquisa-estilo-<nome>.md` e preencha seção por seção. O passo a passo está no [manual de novo estilo](manual-novo-estilo.md).
>
> Músicas aparecem só por código (J1, P1…). Os nomes ficam em `data/` (fora do Git).

## E0 · Definição

- **Estilo exato:** (ex.: funk carioca 2020+, 130 BPM, "beat" de tamborzão)
- **O que o ouvido reconhece em 5 s:**
- **Faixa de BPM típica:**
- **Distância do pop:** sutil / moderada / dramática → força inicial do *cover*:
- **Combina com:**
- **Não combina com:**
- **Receita do catálogo** (`style_catalog.py`): `id = ...`

## E1 · Como os produtores fazem

Resumo da pesquisa (link para o relatório completo):

| Tema | O que fazem | Fonte |
|---|---|---|
| Andamento | | |
| Bateria | | |
| Harmonia e "meio" | | |
| Baixo | | |
| Voz (nível, EQ, efeitos) | | |
| Frequências e LUFS | | |
| Músicas que combinam | | |
| Ferramentas e LoRA | | |

## E2 · Estudo de pares

Pasta `data/pares-<nome>/` (PARES_WORK) e arquivos `P*/original.*` e `P*/<nome>.*` (PARES_VERSAO).

| Medida | Original (mediana) | Versão dos produtores (mediana) | Em quantos pares | App de hoje |
|---|---|---|---|---|
| Energia acima de 2 kHz | | | | |
| 99 % da energia abaixo de | | | | |
| EQ 31 / 63 Hz | | | | |
| EQ 4 / 8 / 16 kHz | | | | |
| Bateria × mistura | | | | |
| "Meio" (other) | | | | |
| Voz × base | | | | |
| LRA (variação de volume) | | | | |
| LUFS | | | | |
| BPM e tom da voz | | | | |

**Mixagem proposta** (`mix-<nome>.json`, campos de `ProducerMixSettings`):

```json
{"drums_db": 0, "other_db": 0, "vocal_under_bed_db": 0, "low_shelf_hz": 100, "low_shelf_db": 0, "lowpass_hz": 16000, "high_shelf_hz": 6000, "high_shelf_db": 0}
```

## E3 · Conjunto de teste

Pasta `data/estilo-<nome>/` (LOFI_R0_WORK) e receita via LOFI_R0_STYLE.

| Código | Tipo | Aviso (se existir) |
|---|---|---|
| J1 | calma | |
| J2 | calma | |
| J3 | agitada | |
| J4 | agitada | |
| J5 | voz forte | |
| J6 | instrumental | |

## E4 · Linha de base (B0)

| Grupo | Harmonia | Encaixe | Soa <estilo> | Playlist "sim" |
|---|---|---|---|---|
| B0 (app de hoje) | | | | |

**Os 3 problemas mais citados:**
1.
2.
3.

## E5 · Rodadas de receita

Uma mudança por grupo. Critério: maioria dos trechos e ≥ 0,5 ponto; até ~0,3 é sorteio.

| Rodada | Grupos (o que muda) | Resultado | Decisão |
|---|---|---|---|
| E5a | B0 × M1 (mixagem dos pares) × F1 (força) | | |
| E5b | | | |

## E6 · Aviso de aptidão

| Sinal | Trechos "sim" | Trechos "não" | Limite escolhido |
|---|---|---|---|
| | | | |

Regra por tipo de música (ex.: guia sem voz nas agitadas):

## E7 · No app

- [ ] Receita atualizada (texto, força, `producer_mix`, BPM)
- [ ] Testes (`tests/test_producer_mix.py` ou novo arquivo)
- [ ] Aviso de aptidão e painel
- [ ] 2 músicas inteiras conferidas na RTX 3060
- [ ] `troca-de-estilo-gpu.md` e `plano.md` atualizados
- [ ] `pytest`, `ruff`, `npm run check`, privacidade, repositório PRIVATE

## Conclusão

(O que ficou no app, o que ficou de fora e por quê.)
