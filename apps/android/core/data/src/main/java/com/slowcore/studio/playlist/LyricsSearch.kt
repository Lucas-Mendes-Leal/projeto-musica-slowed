package com.slowcore.studio.playlist

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import org.json.JSONObject

/** Uma letra achada na internet, ainda não guardada. */
data class LyricsCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val durationSeconds: Int,
    val syncedLyrics: String?,
    val plainLyrics: String?,
    val source: String,
)

data class LyricsSearchResult(val ok: Boolean, val candidates: List<LyricsCandidate>, val error: String? = null)

/**
 * Fase 18 (N5.4b): limpar o nome da música para a busca e escolher a melhor letra, como na tela antiga (`lyrics.ts` e
 * `useTrackLyrics.ts`). `LyricsSearchTest` confere com casos gerados pelo código antigo.
 */
object LyricsSearch {
    data class Name(val title: String, val artist: String?)

    private const val WS = LyricsText.WS

    // copiadas de lyrics.ts; só os espaços, os números e o limite de palavra foram escritos por extenso
    private val BRACKET_NOISE = Regex(
        """[\(\[\{][$WS]*(?:official(?:[$WS]+(?:music[$WS]+)?(?:video|audio|lyric[$WS]*video|visualizer))?|v[ií]deo[$WS]*clipe(?:[$WS]+oficial)?|clipe(?:[$WS]+oficial)?|v[ií]deo[$WS]+oficial|[aá]udio[$WS]+oficial|lyric[$WS]*video|visualizer|hd|4k|8k|hq|remaster(?:ed|izada?)?|(?:(?:ultra|super)[$WS]+)?slowed(?:[$WS]*(?:\+|and|&|e)?[$WS]*reverb)?|reverb|sped[$WS]*up(?:[$WS]+[^\)\]\}]*)?|speed[$WS]*up(?:[$WS]+[^\)\]\}]*)?|nightcore|daycore|muffled|tiktok(?:[$WS]+version)?|(?:0?\.[5-9][0-9]*|1\.[1-5][0-9]*)x|8d(?:[$WS]+audio)?|bass[$WS]*boost(?:ed)?|live(?:[$WS]+(?:at|in|from|session)[^\)\]\}]*)?|ao[$WS]+vivo(?:[$WS]+[^\)\]\}]*)?|ac[uú]stic[oa](?:[$WS]+[^\)\]\}]*)?|dvd(?:[$WS]+[^\)\]\}]*)?|est[uú]dio(?:[$WS]+[^\)\]\}]*)?|sessions?(?:[$WS]+[^\)\]\}]*)?|prod\.?(?:[$WS]+by)?[$WS]+[^\)\]\}]*|(?:[^\)\]\}]*(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_])))?remix(?:(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))[^\)\]\}]*)?|radio[$WS]+edit|extended(?:[$WS]+(?:mix|version))?|vers[aã]o[$WS]+[^\)\]\}]*|com[$WS]+letra|letra(?:[$WS]+oficial)?|instrumental|karaoke|legendado|tradu[cç][aã]o|explicit|clean(?:[$WS]+version)?)[$WS]*[\)\]\}]""",
        RegexOption.IGNORE_CASE,
    )
    private val BRACKET_FEAT = Regex(
        """[\(\[\{][$WS]*(?:feat\.?|ft\.?|featuring|part\.?|participa[cç][aã]o(?:[$WS]+(?:de|especial(?:[$WS]+de)?))?)[$WS]+[^\)\]\}]+[$WS]*[\)\]\}]""",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_NOISE = Regex(
        """[$WS]*(?:-|–|—|\|)[$WS]*(?:official(?:[$WS]+(?:music[$WS]+)?(?:video|audio|lyric[$WS]*video|visualizer))?|v[ií]deo[$WS]*clipe(?:[$WS]+oficial)?|clipe(?:[$WS]+oficial)?|v[ií]deo[$WS]+oficial|[aá]udio[$WS]+oficial|lyric[$WS]*video|visualizer|legendado|tradu[cç][aã]o|ao[$WS]+vivo|ac[uú]stic[oa]|dvd(?:[$WS]+[^|\-–—]+)?|(?:(?:ultra|super)[$WS]+)?slowed(?:[$WS]*(?:\+|and|&|e)?[$WS]*reverb)?|reverb|sped[$WS]*up|speed[$WS]*up|nightcore|daycore|muffled|tiktok(?:[$WS]+version)?|remix|radio[$WS]+edit|extended(?:[$WS]+(?:mix|version))?|com[$WS]+letra|letra(?:[$WS]+oficial)?|instrumental|karaoke|8d(?:[$WS]+audio)?|hd|4k|8k|hq|lyrics?)[$WS]*\z""",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_FEAT = Regex(
        """[$WS]+(?:feat\.?|ft\.?|featuring|part\.?|participa[cç][aã]o(?:[$WS]+(?:de|especial(?:[$WS]+de)?))?)[$WS]+.+\z""",
        RegexOption.IGNORE_CASE,
    )
    private val SPEED_VARIANT = Regex(
        """(?:(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))(?:(?:ultra|super)[$WS]+)?slowed(?:[$WS]*(?:\+|and|&|e)?[$WS]*reverb)?(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))|(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))sped[$WS]*up(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))|(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))speed[$WS]*up(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))|(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))nightcore(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))|(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))daycore(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))|(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))tiktok(?:[$WS]+version)?(?:(?<![A-Za-z0-9_])(?=[A-Za-z0-9_])|(?<=[A-Za-z0-9_])(?![A-Za-z0-9_]))|[\(\[\{][$WS]*(?:0?\.[5-9][0-9]*|1\.[1-5][0-9]*)x[$WS]*[\)\]\}])""",
        RegexOption.IGNORE_CASE,
    )
    private val PARTNERS = Regex(
        """[$WS]*[,;/+&][$WS]*|[$WS]+(?:x|vs\.?|feat\.?|ft\.?|featuring|part\.?|participa[cç][aã]o(?:[$WS]+(?:de|especial(?:[$WS]+de)?))?)[$WS]+""",
        RegexOption.IGNORE_CASE,
    )
    private val AUDIO_EXTENSION = Regex("""\.(mp3|wav|flac|ogg|oga|m4a|aac|opus|webm)\z""", RegexOption.IGNORE_CASE)
    private val ARTIST_AND_TITLE = Regex("""(.{2,60}?)[$WS]+[-–—][$WS]+(.{2,})""")
    private val ARTIST_TAILS = listOf(
        Regex("""[$WS]*-[$WS]*topic\z""", RegexOption.IGNORE_CASE),
        Regex("""[$WS]*(?:vevo|canal[$WS]+oficial|oficial|official)\z""", RegexOption.IGNORE_CASE),
        Regex("""[$WS]+(?:records|m[uú]sicas?|music|tv)\z""", RegexOption.IGNORE_CASE),
    )
    private val ACCENTS = Regex("[\u0300-\u036F]")
    private val NOT_PLAIN = Regex("""[^a-z0-9]+""")

    /** Abaixo disso, a diferença de duração não é de uma versão lenta ou acelerada. */
    private const val RATIO_MIN_DIFFERENCE = 0.08

    fun cleanArtist(raw: String?): String {
        var clean = LyricsText.trim(raw.orEmpty())
        repeat(2) {
            val before = clean
            for (tail in ARTIST_TAILS) clean = LyricsText.trim(clean.replace(tail, ""))
            if (clean.isEmpty()) return LyricsText.singleSpaces(before)
        }
        return LyricsText.trim(LyricsText.singleSpaces(clean))
    }

    /** "Banda - Música (Clipe Oficial) [slowed].mp3" vira "Música", da "Banda". */
    fun cleanTitle(raw: String?): Name {
        var clean = LyricsText.trim(LyricsText.trim(raw.orEmpty()).replace(AUDIO_EXTENSION, "")).replace('_', ' ')
        repeat(3) {
            for (noise in listOf(BRACKET_NOISE, BRACKET_FEAT, TRAILING_NOISE, TRAILING_FEAT)) clean = LyricsText.trim(clean.replace(noise, " "))
        }
        clean = LyricsText.trim(LyricsText.singleSpaces(clean))
        ARTIST_AND_TITLE.matchEntire(clean)?.let { m ->
            val artist = cleanArtist(m.groupValues[1])
            val title = LyricsText.trim(LyricsText.singleSpaces(m.groupValues[2].replace(BRACKET_FEAT, " ").replace(TRAILING_FEAT, " ")))
            if (artist.isNotEmpty() && title.isNotEmpty()) return Name(title, artist)
        }
        return Name(clean, null)
    }

    /** O nome diz que a música já é uma versão lenta ou acelerada. */
    fun isSpeedVariant(rawTitle: String): Boolean = SPEED_VARIANT.containsMatchIn(rawTitle)

    /** O primeiro nome de uma parceria. */
    fun primaryArtist(raw: String?): String {
        val clean = cleanArtist(raw)
        return LyricsText.trim(clean.split(PARTNERS, 2).first()).ifEmpty { clean }
    }

    private fun comparable(text: String) =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase(Locale.ROOT).replace(NOT_PLAIN, " ").trim()

    /** `chooseBestLyricsCandidates`: da melhor para a pior; empate fica na ordem em que veio. */
    fun rank(candidates: List<LyricsCandidate>, title: String, artist: String, durationSeconds: Int, speedVariant: Boolean): List<LyricsCandidate> {
        val wantedTitle = comparable(title)
        val wantedArtist = comparable(artist)
        val wantedPrimary = comparable(primaryArtist(artist))
        fun score(c: LyricsCandidate): Int {
            var score = if (c.syncedLyrics != null) 100 else 10
            // aproximada: abaixo de qualquer letra exata
            if (c.source == LyricsSourceChain.SOURCE_AUTO_CAPTIONS) score -= 95
            if (c.source == LyricsSourceChain.SOURCE_KUGOU) score -= if (KuGouLyricsFetcher.looksCensored(c.syncedLyrics ?: c.plainLyrics.orEmpty())) 95 else 5
            val foundTitle = comparable(c.title)
            val foundArtist = comparable(c.artist)
            if (wantedTitle.isNotEmpty()) {
                if (foundTitle == wantedTitle) score += 50
                else if (wantedTitle in foundTitle || foundTitle in wantedTitle) score += 25
            }
            if (wantedArtist.isNotEmpty() && foundArtist.isNotEmpty()) {
                if (foundArtist == wantedArtist) score += 35
                else if (wantedPrimary.isNotEmpty() && wantedPrimary != wantedArtist && (wantedPrimary in foundArtist || foundArtist in wantedPrimary)) score += 28
                else if (wantedArtist in foundArtist || foundArtist in wantedArtist) score += 20
            }
            if (durationSeconds > 0 && c.durationSeconds > 0) {
                val difference = abs(c.durationSeconds - durationSeconds)
                if (speedVariant) {
                    if (difference <= 5) score += 8
                } else if (difference <= 2) score += 30
                else if (difference <= 5) score += 18
                else if (difference <= 15) score += 6
                else if (difference > 45) score -= 25
            }
            return score
        }
        return candidates.map { it to score(it) }.sortedByDescending { it.second }.map { it.first }
    }

    /**
     * Procura e devolve da melhor para a pior. Com [retry], quando nada aparece tenta só o artista principal e depois só o
     * nome da música; a busca em cadeia já faz isso sozinha.
     */
    fun find(title: String, artist: String, durationSeconds: Int, speedVariant: Boolean, retry: Boolean, search: (String, String) -> LyricsSearchResult): LyricsSearchResult {
        val clean = LyricsText.trim(artist)
        val artists = buildList {
            add(artist)
            if (retry && clean.isNotEmpty()) {
                primaryArtist(clean).takeIf { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }?.let(::add)
                add("")
            }
        }
        var result = LyricsSearchResult(false, emptyList())
        for (name in artists) {
            result = search(title, name)
            if (!result.ok || result.candidates.isNotEmpty()) break
        }
        return if (result.ok) result.copy(candidates = rank(result.candidates, title, artist, durationSeconds, speedVariant)) else result
    }

    /** `parseLyricsSearchResultJson`: a resposta do `LyricsOnlineFetcher` e do `LyricsSourceChain`. */
    fun parseResult(raw: String): LyricsSearchResult {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return LyricsSearchResult(false, emptyList())
        val list = root.optJSONArray("candidates")
        val candidates = (0 until (list?.length() ?: 0)).mapNotNull { i ->
            val o = list!!.optJSONObject(i) ?: return@mapNotNull null
            fun text(name: String) = (o.opt(name) as? String)?.takeIf { it.isNotBlank() }
            LyricsCandidate(
                id = o.opt("id")?.toString() ?: "cand-$i",
                title = text("trackName") ?: return@mapNotNull null,
                artist = text("artistName").orEmpty(),
                durationSeconds = o.optInt("durationSeconds").coerceAtLeast(0),
                syncedLyrics = text("syncedLyrics"),
                plainLyrics = text("plainLyrics"),
                source = text("source") ?: "lrclib",
            ).takeIf { it.syncedLyrics != null || it.plainLyrics != null }
        }
        return LyricsSearchResult(root.optBoolean("ok"), candidates, root.opt("error") as? String)
    }

    /** `candidateToRecord`: numa versão lenta ou acelerada, os tempos da letra esticam junto com a música. */
    fun toRecord(candidate: LyricsCandidate, trackKey: String, trackDurationSeconds: Int, speedVariant: Boolean) = StoredLyrics(
        trackKey = trackKey,
        title = candidate.title,
        artist = candidate.artist,
        durationSeconds = candidate.durationSeconds,
        syncedLyrics = candidate.syncedLyrics,
        plainLyrics = candidate.plainLyrics,
        source = candidate.source,
        useDurationRatio = speedVariant && trackDurationSeconds > 1 && candidate.durationSeconds > 1 &&
            abs(candidate.durationSeconds - trackDurationSeconds).toDouble() / candidate.durationSeconds >= RATIO_MIN_DIFFERENCE,
        savedAtMs = 0,
    )
}
