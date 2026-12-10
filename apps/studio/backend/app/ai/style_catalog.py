from dataclasses import dataclass

from app.ai.producer_mix import LOFI_PRODUCER_MIX, ProducerMixSettings
from app.schemas.producer import StemChannelSettings, StyleCategory, StyleEngine, StylePresetInfo


@dataclass(frozen=True, slots=True)
class StyleRecipe:
    """Receita completa de um estilo offline (metadados, mixagem Stem-Aware e prompt IA)."""

    id: str
    name: str
    category: StyleCategory
    subtitle: str
    description: str
    instruments_summary: str
    recommended_engine: StyleEngine
    default_speed: float
    preserve_pitch: bool
    sub_bass_boost_db: float
    drum_punch: float
    channels: dict[str, StemChannelSettings]
    prompt_template: str
    suggested_bpm_hint: str
    default_cover_strength: float = 0.78
    # Mixagem "de produtor" da voz original sobre a base gerada pela IA (None = mixagem padrão).
    producer_mix: ProducerMixSettings | None = None

    def to_public_info(self) -> StylePresetInfo:
        """Converte a receita para o schema público exposto na API."""
        return StylePresetInfo(
            id=self.id,
            name=self.name,
            category=self.category,
            subtitle=self.subtitle,
            description=self.description,
            instrumentsSummary=self.instruments_summary,
            recommendedEngine=self.recommended_engine,
            defaultSpeed=self.default_speed,
            defaultCoverStrength=self.default_cover_strength,
            preservePitch=self.preserve_pitch,
            subBassBoostDb=self.sub_bass_boost_db,
            drumPunch=self.drum_punch,
            channels=self.channels,
            promptTemplate=self.prompt_template,
            suggestedBpmHint=self.suggested_bpm_hint,
        )


OFFICIAL_STYLES: tuple[StyleRecipe, ...] = (
    StyleRecipe(
        id="slowed-producer",
        name="Slowed + Reverb Produtor",
        category="produtor",
        subtitle="Voz espaçosa com bateria limpa e subgrave firme",
        description=(
            "Aplica eco amplo só na voz e na harmonia sem embolar o bumbo e a caixa, "
            "mantendo a batida nítida e o grave encorpado."
        ),
        instruments_summary="Stems originais tratados separadamente (voz + harmonia em hall)",
        recommended_engine="stem-remix",
        default_speed=0.85,
        preserve_pitch=False,
        sub_bass_boost_db=3.5,
        drum_punch=0.45,
        channels={
            "vocals": StemChannelSettings(
                gainDb=1.2,
                reverbRoom="cathedral",
                reverbWet=0.42,
                lowPassHz=15000.0,
                stereoWidth=1.12,
            ),
            "drums": StemChannelSettings(
                gainDb=0.5,
                reverbRoom="none",
                reverbWet=0.0,
                lowPassHz=17500.0,
            ),
            "bass": StemChannelSettings(
                gainDb=1.5,
                reverbRoom="none",
                reverbWet=0.0,
                lowPassHz=9000.0,
            ),
            "other": StemChannelSettings(
                gainDb=-0.5,
                reverbRoom="hall",
                reverbWet=0.38,
                lowPassHz=13500.0,
                stereoWidth=1.22,
            ),
        },
        prompt_template="atmospheric slowed and reverb, deep clean sub bass, crisp drums",
        suggested_bpm_hint="70 - 95 BPM",
        default_cover_strength=0.78,
    ),
    StyleRecipe(
        id="jazz-lounge",
        name="Jazz Lounge / Clube Noturno",
        category="acustico",
        subtitle="Contrabaixo acústico quente, escovas e piano intimista",
        description=(
            "Suaviza o ataque eletrônico da gravação original na Mesa Stem-Aware ou cria "
            "novo arranjo com piano jazz, contrabaixo e bateria com escovas via ACE-Step 1.5."
        ),
        instruments_summary="Piano de cauda quente, contrabaixo acústico, bateria com escovas",
        recommended_engine="acestep-1.5",
        default_speed=0.94,
        preserve_pitch=True,
        sub_bass_boost_db=1.5,
        drum_punch=0.15,
        channels={
            "vocals": StemChannelSettings(
                gainDb=1.5,
                reverbRoom="room",
                reverbWet=0.22,
                highPassHz=110.0,
                lowPassHz=14000.0,
                saturation=0.08,
            ),
            "drums": StemChannelSettings(
                gainDb=-3.0,
                reverbRoom="room",
                reverbWet=0.14,
                lowPassHz=8500.0,
                saturation=0.12,
            ),
            "bass": StemChannelSettings(
                gainDb=1.8,
                lowPassHz=1800.0,
                saturation=0.15,
            ),
            "other": StemChannelSettings(
                gainDb=0.8,
                reverbRoom="room",
                reverbWet=0.24,
                highPassHz=140.0,
                lowPassHz=11000.0,
                saturation=0.18,
                stereoWidth=1.15,
            ),
        },
        prompt_template=(
            "late night acoustic jazz lounge, warm upright double bass, brushed acoustic drums, "
            "velvety grand piano chords, soft vintage Rhodes, intimate studio recording"
        ),
        suggested_bpm_hint="82 - 110 BPM",
        default_cover_strength=0.78,
    ),
    StyleRecipe(
        id="lofi-chillhop",
        name="Lo-Fi Chillhop / Café Noturno",
        category="atmosferico",
        subtitle="Textura analógica quente, batida macia e acordes aconchegantes",
        description=(
            "Recorta agudos ásperos na Mesa Stem-Aware ou reimagina a faixa com piano "
            "elétrico Rhodes, baixo redondo e bateria boom-bap limpa no ACE-Step 1.5."
        ),
        instruments_summary="Piano elétrico quente, baixo redondo e bateria relaxada",
        recommended_engine="acestep-1.5",
        default_speed=0.93,
        preserve_pitch=False,
        sub_bass_boost_db=2.2,
        drum_punch=0.2,
        channels={
            "vocals": StemChannelSettings(
                gainDb=0.5,
                reverbRoom="room",
                reverbWet=0.28,
                highPassHz=180.0,
                lowPassHz=7200.0,
                saturation=0.22,
            ),
            "drums": StemChannelSettings(
                gainDb=-1.5,
                lowPassHz=5200.0,
                highPassHz=45.0,
                saturation=0.25,
            ),
            "bass": StemChannelSettings(
                gainDb=1.5,
                lowPassHz=1400.0,
                saturation=0.20,
            ),
            "other": StemChannelSettings(
                gainDb=0.6,
                reverbRoom="room",
                reverbWet=0.30,
                highPassHz=140.0,
                lowPassHz=4800.0,
                saturation=0.28,
                stereoWidth=1.18,
            ),
        },
        prompt_template=(
            "smooth lofi chillhop beat, mellow warm Fender Rhodes electric piano chords, "
            "deep round sub bass, relaxed crisp boom bap snare, clean warm analog studio mix"
        ),
        suggested_bpm_hint="72 - 90 BPM",
        default_cover_strength=0.80,
        producer_mix=LOFI_PRODUCER_MIX,
    ),
    StyleRecipe(
        id="bossa-acustica",
        name="Bossa Nova / Acústico Intimista",
        category="acustico",
        subtitle="Violão de nylon, percussão leve e voz bem próxima",
        description=(
            "Limpa o peso eletrônico da faixa na Mesa Stem-Aware para destacar a voz natural "
            "ou reimagina o arranjo com violão de nylon e piano suave via ACE-Step 1.5."
        ),
        instruments_summary="Violão de nylon, baixo macio, shaker suave e voz em primeiro plano",
        recommended_engine="acestep-1.5",
        default_speed=0.96,
        preserve_pitch=True,
        sub_bass_boost_db=0.5,
        drum_punch=0.1,
        channels={
            "vocals": StemChannelSettings(
                gainDb=2.0,
                reverbRoom="room",
                reverbWet=0.16,
                highPassHz=120.0,
                lowPassHz=16500.0,
            ),
            "drums": StemChannelSettings(
                gainDb=-5.0,
                lowPassHz=7000.0,
                highPassHz=60.0,
            ),
            "bass": StemChannelSettings(
                gainDb=0.8,
                lowPassHz=1600.0,
            ),
            "other": StemChannelSettings(
                gainDb=1.4,
                reverbRoom="room",
                reverbWet=0.20,
                highPassHz=130.0,
                lowPassHz=14500.0,
                stereoWidth=1.12,
            ),
        },
        prompt_template=(
            "brazilian bossa nova acoustic session, warm nylon string acoustic guitar, "
            "soft upright bass, delicate brushed shaker groove, intimate studio recording"
        ),
        suggested_bpm_hint="95 - 125 BPM",
        default_cover_strength=0.78,
    ),
    StyleRecipe(
        id="synthwave-80s",
        name="Synthwave / Retrowave 80s",
        category="eletronico",
        subtitle="Sintetizadores analógicos abertos, caixa ampla e brilho anos 80",
        description=(
            "Alarga o estéreo da harmonia com textura analógica e eco retrô, "
            "ou gera arpejos de sintetizador Juno e bateria oitentista no ACE-Step 1.5."
        ),
        instruments_summary="Sintetizadores analógicos, arpejos retrô, caixa marcada e baixo synth",
        recommended_engine="acestep-1.5",
        default_speed=1.0,
        preserve_pitch=True,
        sub_bass_boost_db=3.0,
        drum_punch=0.55,
        channels={
            "vocals": StemChannelSettings(
                gainDb=0.8,
                reverbRoom="hall",
                reverbWet=0.30,
                lowPassHz=17500.0,
                saturation=0.10,
                stereoWidth=1.15,
            ),
            "drums": StemChannelSettings(
                gainDb=1.0,
                reverbRoom="room",
                reverbWet=0.18,
                lowPassHz=18000.0,
            ),
            "bass": StemChannelSettings(
                gainDb=2.0,
                lowPassHz=4500.0,
                saturation=0.22,
            ),
            "other": StemChannelSettings(
                gainDb=1.2,
                reverbRoom="hall",
                reverbWet=0.32,
                saturation=0.20,
                stereoWidth=1.38,
            ),
        },
        prompt_template=(
            "1980s synthwave retrowave production, lush analog Juno synth pads, "
            "driving retro arpeggio bassline, gated reverb snare drum, crisp neon studio mix"
        ),
        suggested_bpm_hint="100 - 122 BPM",
        default_cover_strength=0.75,
    ),
    StyleRecipe(
        id="phonk-drift",
        name="Phonk / Drift Phonk",
        category="urbano",
        subtitle="Graves 808 profundos, cowbell metálico e batida agressiva",
        description=(
            "Trata voz grave e bateria forte na Mesa Stem-Aware ou reimagina o instrumental "
            "em Drift Phonk com 808 limpo e cowbell clássico no ACE-Step 1.5."
        ),
        instruments_summary="Subgrave 808 encorpado, cowbell sombrio, bumbo forte e caixa seca",
        recommended_engine="acestep-1.5",
        default_speed=0.90,
        preserve_pitch=False,
        sub_bass_boost_db=6.0,
        drum_punch=0.85,
        channels={
            "vocals": StemChannelSettings(
                gainDb=-0.8,
                reverbRoom="room",
                reverbWet=0.22,
                highPassHz=190.0,
                lowPassHz=6800.0,
                saturation=0.24,
            ),
            "drums": StemChannelSettings(
                gainDb=2.2,
                lowPassHz=16500.0,
                saturation=0.20,
            ),
            "bass": StemChannelSettings(
                gainDb=3.0,
                lowPassHz=3200.0,
                saturation=0.38,
            ),
            "other": StemChannelSettings(
                gainDb=-1.2,
                reverbRoom="room",
                reverbWet=0.18,
                highPassHz=180.0,
                lowPassHz=11500.0,
                saturation=0.22,
            ),
        },
        prompt_template=(
            "dark Memphis drift phonk, deep clean sub 808 bassline, cowbell melody hook, "
            "hard crisp trap kick and snare, moody phonk studio production"
        ),
        suggested_bpm_hint="115 - 140 BPM",
        default_cover_strength=0.75,
    ),
    StyleRecipe(
        id="vaporwave-dream",
        name="Vaporwave / Dreamscape",
        category="atmosferico",
        subtitle="Clima retrô sonhador, chorus quente e reverb etéreo",
        description=(
            "Reduz velocidade e recua a bateria na Mesa Stem-Aware ou gera nova base "
            "Vaporwave anos 80 com sintetizadores etéreos e baixo macio no ACE-Step 1.5."
        ),
        instruments_summary="Sintetizador nostálgico com chorus, piano elétrico suave e eco etéreo",
        recommended_engine="acestep-1.5",
        default_speed=0.78,
        preserve_pitch=False,
        sub_bass_boost_db=2.5,
        drum_punch=0.15,
        channels={
            "vocals": StemChannelSettings(
                gainDb=0.4,
                reverbRoom="dream",
                reverbWet=0.52,
                lowPassHz=11000.0,
                saturation=0.20,
                stereoWidth=1.35,
            ),
            "drums": StemChannelSettings(
                gainDb=-2.2,
                reverbRoom="hall",
                reverbWet=0.22,
                lowPassHz=8000.0,
                saturation=0.16,
            ),
            "bass": StemChannelSettings(
                gainDb=1.2,
                lowPassHz=2800.0,
                saturation=0.18,
            ),
            "other": StemChannelSettings(
                gainDb=0.8,
                reverbRoom="dream",
                reverbWet=0.55,
                lowPassHz=9500.0,
                saturation=0.24,
                stereoWidth=1.45,
            ),
        },
        prompt_template=(
            "dreamy 1980s vaporwave chillwave, lush warm chorus electric piano and analog "
            "synths, slow hypnotic stereo groove, deep warm bassline, silky studio reverb"
        ),
        suggested_bpm_hint="62 - 84 BPM",
        default_cover_strength=0.78,
    ),
    StyleRecipe(
        id="deep-house-club",
        name="Deep House / Club Remix",
        category="eletronico",
        subtitle="Ritmo pulsante 4x4, grave firme e voz aberta para pista",
        description=(
            "Acelera levemente a música mantendo o tom natural na Mesa Stem-Aware ou "
            "reimagina o arranjo em Deep House moderno com groove 4x4 no ACE-Step 1.5."
        ),
        instruments_summary="Bumbo 4x4 firme, baixo house pulsante, pads suaves e voz limpa",
        recommended_engine="acestep-1.5",
        default_speed=1.06,
        preserve_pitch=True,
        sub_bass_boost_db=4.0,
        drum_punch=0.70,
        channels={
            "vocals": StemChannelSettings(
                gainDb=0.8,
                reverbRoom="hall",
                reverbWet=0.24,
                highPassHz=140.0,
                lowPassHz=18000.0,
                stereoWidth=1.18,
            ),
            "drums": StemChannelSettings(
                gainDb=1.8,
                lowPassHz=19000.0,
            ),
            "bass": StemChannelSettings(
                gainDb=2.2,
                lowPassHz=3500.0,
                saturation=0.14,
            ),
            "other": StemChannelSettings(
                gainDb=-0.8,
                reverbRoom="hall",
                reverbWet=0.28,
                highPassHz=150.0,
                stereoWidth=1.30,
            ),
        },
        prompt_template=(
            "melodic deep house club remix, punchy four-on-the-floor kick drum, warm rolling "
            "synth bass groove, lush glassy house chords, polished modern club master"
        ),
        suggested_bpm_hint="118 - 126 BPM",
        default_cover_strength=0.74,
    ),
    StyleRecipe(
        id="orquestral-cinematico",
        name="Orquestral / Cinemático",
        category="acustico",
        subtitle="Ambiência de catedral ampla, cordas profundas e clima épico",
        description=(
            "Transforma a harmonia em uma sala sinfônica imensa ou cria "
            "acompanhamento de cordas, piano de cauda e violoncelos via ACE-Step 1.5."
        ),
        instruments_summary="Seção de cordas sinfônicas, piano de concerto e percussão épica",
        recommended_engine="acestep-1.5",
        default_speed=0.92,
        preserve_pitch=True,
        sub_bass_boost_db=2.0,
        drum_punch=0.35,
        channels={
            "vocals": StemChannelSettings(
                gainDb=1.4,
                reverbRoom="cathedral",
                reverbWet=0.40,
                highPassHz=110.0,
                lowPassHz=16500.0,
                stereoWidth=1.20,
            ),
            "drums": StemChannelSettings(
                gainDb=-1.2,
                reverbRoom="hall",
                reverbWet=0.25,
                lowPassHz=13000.0,
            ),
            "bass": StemChannelSettings(
                gainDb=1.5,
                lowPassHz=2400.0,
            ),
            "other": StemChannelSettings(
                gainDb=1.2,
                reverbRoom="cathedral",
                reverbWet=0.48,
                lowPassHz=15500.0,
                stereoWidth=1.38,
            ),
        },
        prompt_template=(
            "cinematic orchestral film score arrangement, lush expressive legato strings, "
            "concert grand piano, deep cello counterpoint, wide warm symphony hall acoustics"
        ),
        suggested_bpm_hint="70 - 100 BPM",
        default_cover_strength=0.74,
    ),
    StyleRecipe(
        id="dub-reggae",
        name="Reggae / Dub Espacial",
        category="urbano",
        subtitle="Baixo muito profundo, acorde seco e eco espacial na voz",
        description=(
            "Valoriza o contrabaixo dub na Mesa Stem-Aware ou recria a base em "
            "Roots Dub Reggae com skank de guitarra e eco espacial no ACE-Step 1.5."
        ),
        instruments_summary="Baixo dub profundo, guitarra skank limpa, bateria leve e eco amplo",
        recommended_engine="acestep-1.5",
        default_speed=0.92,
        preserve_pitch=True,
        sub_bass_boost_db=5.0,
        drum_punch=0.40,
        channels={
            "vocals": StemChannelSettings(
                gainDb=0.8,
                reverbRoom="dream",
                reverbWet=0.45,
                highPassHz=140.0,
                lowPassHz=13500.0,
                stereoWidth=1.25,
            ),
            "drums": StemChannelSettings(
                gainDb=0.4,
                reverbRoom="room",
                reverbWet=0.22,
                lowPassHz=12000.0,
            ),
            "bass": StemChannelSettings(
                gainDb=3.2,
                lowPassHz=1200.0,
                saturation=0.14,
            ),
            "other": StemChannelSettings(
                gainDb=-0.6,
                reverbRoom="dream",
                reverbWet=0.38,
                highPassHz=180.0,
                lowPassHz=10500.0,
                stereoWidth=1.28,
            ),
        },
        prompt_template=(
            "roots dub reggae groove, deep round warm dub bassline, clean offbeat guitar skank, "
            "tight rimshot snare with spacious tape echo, classic organ bubble chords"
        ),
        suggested_bpm_hint="68 - 88 BPM",
        default_cover_strength=0.78,
    ),
)

OFFICIAL_STYLE_MAP: dict[str, StyleRecipe] = {style.id: style for style in OFFICIAL_STYLES}


def list_style_presets() -> list[StylePresetInfo]:
    """Retorna a lista pública dos 10 estilos oficiais para UI e API."""
    return [style.to_public_info() for style in OFFICIAL_STYLES]


def get_style_recipe(style_id: str) -> StyleRecipe:
    """Obtém uma receita oficial pelo ID ou lança KeyError informativo."""
    if style_id not in OFFICIAL_STYLE_MAP:
        available = ", ".join(OFFICIAL_STYLE_MAP.keys())
        raise KeyError(f'Estilo "{style_id}" não encontrado. Disponíveis: {available}.')
    return OFFICIAL_STYLE_MAP[style_id]
