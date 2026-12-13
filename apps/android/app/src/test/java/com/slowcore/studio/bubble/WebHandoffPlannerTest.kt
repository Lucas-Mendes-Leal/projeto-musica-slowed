package com.slowcore.studio.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebHandoffPlannerTest {

    private val ytMusic = WebHandoffPlanner.YOUTUBE_MUSIC_PACKAGE
    private val youtube = WebHandoffPlanner.YOUTUBE_PACKAGE

    @Test
    fun `musica do YouTube Music vira busca no YouTube Music com titulo e artista`() {
        val handoff = WebHandoffPlanner.plan(
            NowPlayingInfo(ytMusic, "Canção", "Banda Exemplo"),
            "nightcore",
        )
        assertEquals(WebHandoff.Tab.YOUTUBE_MUSIC, handoff.tab)
        assertEquals("Canção Banda Exemplo", handoff.query)
        assertEquals("https://music.youtube.com/search?q=Can%C3%A7%C3%A3o+Banda+Exemplo", handoff.url)
        assertEquals("nightcore", handoff.presetId)
    }

    @Test
    fun `video do app YouTube continua no YouTube`() {
        val handoff = WebHandoffPlanner.plan(NowPlayingInfo(youtube, "Rap do Tusk | Vinsmoke", "Vinsmoke"), "slowed-reverb")
        assertEquals(WebHandoff.Tab.YOUTUBE, handoff.tab)
        // artista já está no título: não repete
        assertEquals("Rap do Tusk | Vinsmoke", handoff.query)
        assertTrue(handoff.url.startsWith("https://m.youtube.com/results?search_query=Rap+do+Tusk+%7C+Vinsmoke"))
    }

    @Test
    fun `Spotify e outros apps buscam a mesma faixa no YouTube Music`() {
        val handoff = WebHandoffPlanner.plan(NowPlayingInfo("com.spotify.music", "MADE IN HEAVEN", "M4rkim"), "sped-up")
        assertEquals(WebHandoff.Tab.YOUTUBE_MUSIC, handoff.tab)
        assertEquals("https://music.youtube.com/search?q=MADE+IN+HEAVEN+M4rkim", handoff.url)
    }

    @Test
    fun `sem nome da musica abre a pagina inicial do app certo`() {
        val noAccess = WebHandoffPlanner.plan(NowPlayingInfo(youtube, null, null), "nightcore")
        assertEquals("https://m.youtube.com", noAccess.url)
        assertNull(noAccess.query)

        val unknown = WebHandoffPlanner.plan(null, "nightcore")
        assertEquals(WebHandoff.Tab.YOUTUBE_MUSIC, unknown.tab)
        assertEquals("https://music.youtube.com", unknown.url)

        val blank = WebHandoffPlanner.plan(NowPlayingInfo(ytMusic, "   ", "Artista"), "nightcore")
        assertNull(blank.query)
    }

    @Test
    fun `busca limpa espacos e limita o tamanho`() {
        val longTitle = "a".repeat(300)
        val query = WebHandoffPlanner.buildQuery(NowPlayingInfo(ytMusic, "  Nome \n  da   faixa ", null))
        assertEquals("Nome da faixa", query)
        assertEquals(120, WebHandoffPlanner.buildQuery(NowPlayingInfo(ytMusic, longTitle, null))!!.length)
    }

    @Test
    fun `so aceita presets da lista da Bolha`() {
        WebHandoffPlanner.HANDOFF_PRESETS.forEach { (id, _) -> assertTrue(WebHandoffPlanner.isAllowedPreset(id)) }
        assertFalse(WebHandoffPlanner.isAllowedPreset("normal"))
        assertFalse(WebHandoffPlanner.isAllowedPreset("custom"))
        assertFalse(WebHandoffPlanner.isAllowedPreset("javascript:alert(1)"))
        assertFalse(WebHandoffPlanner.isAllowedPreset(null))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `plan recusa preset fora da lista`() {
        WebHandoffPlanner.plan(null, "normal")
    }

    @Test
    fun `escolhe a sessao tocando e ignora o proprio SlowCore`() {
        val sessions = listOf(
            NowPlayingInfo("com.slowcore.studio", "Minha", null, isPlaying = true),
            NowPlayingInfo("com.spotify.music", "Pausada", null, isPlaying = false),
            NowPlayingInfo(ytMusic, "Tocando", null, isPlaying = true),
        )
        assertEquals("Tocando", WebHandoffPlanner.pickSession(sessions, "com.slowcore.studio") { it }?.title)

        val paused = sessions.take(2)
        assertEquals("Pausada", WebHandoffPlanner.pickSession(paused, "com.slowcore.studio") { it }?.title)
        assertNull(WebHandoffPlanner.pickSession(sessions.take(1), "com.slowcore.studio") { it })
    }

    @Test
    fun `com busca toca o primeiro resultado e retoma do meio da faixa`() {
        val handoff = WebHandoffPlanner.plan(
            NowPlayingInfo(ytMusic, "Canção", "Banda Exemplo", positionMs = 83_830, durationMs = 270_000),
            "nightcore",
        )
        assertTrue(handoff.autoplayFirstResult)
        assertEquals(83_830L, handoff.resumeAtMs)
        assertEquals(270_000L, handoff.expectedDurationMs)

        val noTitle = WebHandoffPlanner.plan(
            NowPlayingInfo(ytMusic, null, null, positionMs = 83_830, durationMs = 270_000),
            "nightcore",
        )
        assertFalse(noTitle.autoplayFirstResult)
        assertNull(noTitle.resumeAtMs)
    }

    @Test
    fun `nao retoma no comeco, no fim ou sem duracao`() {
        assertNull(WebHandoffPlanner.resumePoint(2_000, 270_000))
        assertNull(WebHandoffPlanner.resumePoint(265_000, 270_000))
        assertNull(WebHandoffPlanner.resumePoint(60_000, null))
        assertNull(WebHandoffPlanner.resumePoint(null, 270_000))
        assertEquals(60_000L, WebHandoffPlanner.resumePoint(60_000, 270_000))
    }

    @Test
    fun `estima a posicao atual a partir do ultimo estado do app`() {
        // tocando: soma o tempo passado desde a última atualização
        assertEquals(13_000L, WebHandoffPlanner.estimatePositionMs(10_000, 1_000, 4_000, 1f, true))
        assertEquals(11_500L, WebHandoffPlanner.estimatePositionMs(10_000, 1_000, 3_000, 0.75f, true))
        // pausado ou sem horário: usa o valor informado
        assertEquals(10_000L, WebHandoffPlanner.estimatePositionMs(10_000, 1_000, 4_000, 1f, false))
        assertEquals(10_000L, WebHandoffPlanner.estimatePositionMs(10_000, 0, 4_000, 1f, true))
        assertNull(WebHandoffPlanner.estimatePositionMs(-1, 1_000, 4_000, 1f, true))
    }

    @Test
    fun `entrega o pedido so para a pagina pedida`() {
        val search = "https://music.youtube.com/search?q=Can%C3%A7%C3%A3o+Banda"
        assertTrue(WebHandoffPlanner.isSamePage(search, "https://music.youtube.com/search?q=Can%C3%A7%C3%A3o%20Banda"))
        assertTrue(WebHandoffPlanner.isSamePage("https://music.youtube.com", "https://music.youtube.com/"))
        // página em branco do WebView antes de carregar, outra página ou outro site: não
        assertFalse(WebHandoffPlanner.isSamePage(search, "about:blank"))
        assertFalse(WebHandoffPlanner.isSamePage(search, "https://music.youtube.com/watch?v=abc"))
        assertFalse(WebHandoffPlanner.isSamePage(search, "https://evil.example/search?q=x"))
        assertFalse(WebHandoffPlanner.isSamePage(search, "http://music.youtube.com/search?q=x"))
        assertFalse(WebHandoffPlanner.isSamePage(search, null))
    }

    @Test
    fun `leva o ambiente escolhido na Bolha junto com a velocidade`() {
        val info = NowPlayingInfo(WebHandoffPlanner.YOUTUBE_MUSIC_PACKAGE, "Clair de Lune", "Debussy")
        val handoff = WebHandoffPlanner.plan(info, "slowed-reverb", "underwater")
        assertEquals("underwater", handoff.ambienceId)

        // so ambiente com a Bolha ligada; Reverb Sala e Normal nao sao ambiente
        assertEquals(listOf("lofi"), WebHandoffPlanner.ambiencesFromBubble("lofi", enabled = true))
        assertEquals(listOf("lofi", "rain"), WebHandoffPlanner.ambiencesFromBubble("lofi+rain", enabled = true))
        assertTrue(WebHandoffPlanner.ambiencesFromBubble("lofi", enabled = false).isEmpty())
        assertTrue(WebHandoffPlanner.ambiencesFromBubble("slowed-reverb", enabled = true).isEmpty())
        assertTrue(WebHandoffPlanner.ambiencesFromBubble("normal", enabled = true).isEmpty())
        assertTrue(WebHandoffPlanner.ambiencesFromBubble(null, enabled = true).isEmpty())

        // ambiente invalido ou com preset que nao e da fileira de velocidade e descartado
        assertNull(WebHandoffPlanner.plan(info, "nightcore", "nightcore").ambienceId)
        assertNull(WebHandoffPlanner.validAmbience("lofi", "underwater"))
        assertNull(WebHandoffPlanner.plan(info, "sped-up").ambienceId)
    }

    @Test
    fun `leva os 2 ambientes da Bolha na ordem fixa e descarta par que nao combina (Fase 8)`() {
        val info = NowPlayingInfo(WebHandoffPlanner.YOUTUBE_MUSIC_PACKAGE, "Clair de Lune", "Debussy")
        val both = WebHandoffPlanner.plan(info, "slowed-reverb", "rain", "bass-boost")
        assertEquals("bass-boost", both.ambienceId)
        assertEquals("rain", both.secondAmbienceId)
        // bloqueado, mesmo grupo ou invalido: fica so o primeiro
        assertNull(WebHandoffPlanner.plan(info, "nightcore", "underwater", "rain").secondAmbienceId)
        assertNull(WebHandoffPlanner.plan(info, "nightcore", "rain", "storm").secondAmbienceId)
        assertNull(WebHandoffPlanner.plan(info, "nightcore", "lofi", "nightcore").secondAmbienceId)
        // segundo sem primeiro valido nao vai
        val none = WebHandoffPlanner.plan(info, "nightcore", "nightcore", "rain")
        assertNull(none.ambienceId)
        assertNull(none.secondAmbienceId)
    }

    @Test
    fun `ambientes da Bolha existem no catalogo e chips de ambiente sao aceitos`() {
        val catalog = com.slowcore.studio.audiofx.PresetCatalog.parse(java.io.File(assetsCatalogPath()).readText())
        val catalogIds = catalog.map { it.id }.toSet()
        listOf("lofi", "underwater", "vintage-radio", "bass-boost", "rain", "storm", "cassette").forEach {
            assertTrue("$it ausente", it in catalogIds)
            assertTrue("$it nao e ambiente", WebHandoffPlanner.isAmbiencePreset(it))
        }
    }

    @Test
    fun `presets da Bolha existem no catalogo oficial`() {
        val catalogIds = com.slowcore.studio.audiofx.PresetCatalog
            .parse(java.io.File(assetsCatalogPath()).readText())
            .map { it.id }
            .toSet()
        WebHandoffPlanner.HANDOFF_PRESETS.forEach { (id, _) -> assertTrue("$id ausente", id in catalogIds) }
    }

    @Test
    fun `planRadio monta radio do YT Music para videoId valido e busca para arquivo local (Etapa 13-1)`() {
        val radio = WebHandoffPlanner.planRadio(
            videoId = "dQw4w9WgXcQ",
            title = "Tema Exemplo",
            artist = "Canal Exemplo",
            presetId = "super-slowed",
            ambienceId = "rain",
            secondAmbienceId = "bass-boost",
        )!!
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ", radio.url)
        assertEquals("dQw4w9WgXcQ", radio.videoId)
        assertNull(radio.query)
        assertFalse(radio.autoplayFirstResult)
        assertEquals("super-slowed", radio.presetId)
        assertEquals("bass-boost", radio.ambienceId)
        assertEquals("rain", radio.secondAmbienceId)

        // Sem videoId (ou id malformado): abre busca no YT Music pelo nome + autor e descarta par bloqueado
        val localSearch = WebHandoffPlanner.planRadio(
            videoId = "../invalid",
            title = "Batida Noturna",
            artist = "Estúdio Fictício",
            presetId = "slowed-reverb",
            ambienceId = "underwater",
            secondAmbienceId = "rain",
        )!!
        assertNull(localSearch.videoId)
        assertEquals("Batida Noturna Estúdio Fictício", localSearch.query)
        assertEquals(
            "https://music.youtube.com/search?q=Batida+Noturna+Est%C3%BAdio+Fict%C3%ADcio",
            localSearch.url,
        )
        assertTrue(localSearch.autoplayFirstResult)
        assertEquals("underwater", localSearch.ambienceId)
        assertNull(localSearch.secondAmbienceId)

        // Normal ou custom abre a rádio sem forçar preset
        val normalRadio = WebHandoffPlanner.planRadio(
            videoId = "abc12345678",
            title = "Faixa",
            artist = null,
            presetId = "normal",
        )!!
        assertNull(normalRadio.presetId)
        assertNull(normalRadio.ambienceId)

        // Sem videoId nem título: retorna null com segurança
        assertNull(WebHandoffPlanner.planRadio(videoId = "", title = "   ", artist = null, presetId = "nightcore"))
    }

    @Test
    fun `planWatchVideo monta URL do YT Music para lancamento com efeito e rejeita ID invalido`() {
        val watch = WebHandoffPlanner.planWatchVideo(
            videoId = "W4mhDURYxYc",
            presetId = "slowed-reverb",
            ambienceId = "rain",
            secondAmbienceId = "bass-boost",
        )!!
        assertEquals("https://music.youtube.com/watch?v=W4mhDURYxYc", watch.url)
        assertEquals("W4mhDURYxYc", watch.videoId)
        assertEquals("slowed-reverb", watch.presetId)
        assertEquals("bass-boost", watch.ambienceId)
        assertEquals("rain", watch.secondAmbienceId)
        assertFalse(watch.autoplayFirstResult)

        val normalWatch = WebHandoffPlanner.planWatchVideo(
            videoId = "W4mhDURYxYc",
            presetId = "normal",
        )!!
        assertNull(normalWatch.presetId)
        assertNull(normalWatch.ambienceId)

        assertNull(WebHandoffPlanner.planWatchVideo(videoId = "curto", presetId = "slowed-reverb"))
    }

    private fun assetsCatalogPath(): String {
        val candidates = listOf("src/main/assets/audio-presets.json", "app/src/main/assets/audio-presets.json")
        return candidates.first { java.io.File(it).exists() }
    }
}
