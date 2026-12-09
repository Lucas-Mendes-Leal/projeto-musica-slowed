"""Fase 7: grupos de ambiente e pares bloqueados.

Espelho de ``AMBIENCE_GROUPS`` / ``BLOCKED_AMBIENCE_PAIRS`` / ``canCombineAmbiences`` /
``orderAmbiences`` de ``packages/audio-presets`` (fonte única). Na mistura vale um ambiente
por grupo, no máximo 2. A paridade é conferida contra
``packages/audio-presets/schema/preset-pair-combinations.json``.
"""

from app.schemas.audio_presets import AMBIENCE_PRESET_IDS

# Ordem fixa dos grupos: é a ordem da mistura (o primeiro define médios e agudos).
AMBIENCE_GROUPS: dict[str, tuple[str, ...]] = {
    "timbre": ("lofi", "muffled", "underwater", "vintage-radio"),
    "place": ("empty-mall", "concert-hall", "8d-audio"),
    "bass": ("bass-boost", "phonk-drive"),
    "tape": ("cassette",),
    "rain": ("rain", "storm"),
}
AMBIENCE_GROUP_ORDER = tuple(AMBIENCE_GROUPS)

BLOCKED_AMBIENCE_PAIRS: tuple[tuple[str, str], ...] = (
    ("vintage-radio", "bass-boost"),
    ("vintage-radio", "phonk-drive"),
    ("underwater", "rain"),
    ("underwater", "storm"),
)


def ambience_group(ambience_id: str) -> str:
    for group, members in AMBIENCE_GROUPS.items():
        if ambience_id in members:
            return group
    raise ValueError(f"Ambiente sem grupo: {ambience_id}")


def can_combine_ambiences(a: object, b: object) -> bool:
    """Pode juntar estes dois ambientes (outro grupo e par liberado)?"""
    if a not in AMBIENCE_PRESET_IDS or b not in AMBIENCE_PRESET_IDS or a == b:
        return False
    assert isinstance(a, str) and isinstance(b, str)
    if ambience_group(a) == ambience_group(b):
        return False
    return (a, b) not in BLOCKED_AMBIENCE_PAIRS and (b, a) not in BLOCKED_AMBIENCE_PAIRS


def order_ambiences(a: str, b: str) -> tuple[str, str]:
    """Os dois ambientes na ordem fixa dos grupos (a ordem dos cliques não muda nada)."""
    rank_a = AMBIENCE_GROUP_ORDER.index(ambience_group(a))
    rank_b = AMBIENCE_GROUP_ORDER.index(ambience_group(b))
    return (a, b) if rank_a <= rank_b else (b, a)


def list_allowed_ambience_pairs() -> list[tuple[str, str]]:
    """Todos os pares liberados, já na ordem fixa (51 hoje)."""
    pairs: list[tuple[str, str]] = []
    for i, a in enumerate(AMBIENCE_PRESET_IDS):
        for b in AMBIENCE_PRESET_IDS[i + 1 :]:
            if can_combine_ambiences(a, b):
                pairs.append(order_ambiences(a, b))
    return pairs
