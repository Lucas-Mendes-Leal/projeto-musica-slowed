package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class PlayHistoryStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleTrack(
        id: String,
        title: String,
        addedAtMs: Long,
        durationSeconds: Int = 180,
    ): PersonalPlaylistTrack =
        PersonalPlaylistTrack(
            id = id,
            title = title,
            author = "Artista Demo",
            durationSeconds = durationSeconds,
            sourceUrl = "",
            videoId = "",
            fileName = "$id.m4a",
            mimeType = "audio/mp4",
            sizeBytes = 1024L,
            addedAtMs = addedAtMs,
            contentHash = "hash-$id",
        )

    @Test
    fun countsPlayAfterThirtySecondsOrHalfDurationForShortTracks() {
        assertFalse(shouldCountPlay(0.0, 200.0))
        assertFalse(shouldCountPlay(29.9, 200.0))
        assertTrue(shouldCountPlay(30.0, 200.0))

        // Faixa curta (40 s): metade é 20 s
        assertFalse(shouldCountPlay(19.9, 40.0))
        assertTrue(shouldCountPlay(20.0, 40.0))

        // Duração desconhecida (0 s): exige 30 s
        assertFalse(shouldCountPlay(25.0, 0.0))
        assertTrue(shouldCountPlay(30.0, 0.0))
    }

    @Test
    fun persistsIncrementsClearsAndRecoversFromBackup() {
        val root = tempFolder.newFolder("history")
        var clock = 1_750_000_000_000L
        val store = PlayHistoryStore(root) { clock }

        assertEquals(emptyList<PlayHistoryEntry>(), store.list())

        val first = store.recordPlay("t-1")
        assertNotNull(first)
        assertEquals(1, first!!.playCount)
        assertEquals(clock, first.lastPlayedAtMs)

        clock += 60_000L
        val second = store.recordPlay("t-1")
        assertEquals(2, second!!.playCount)
        assertEquals(clock, second.lastPlayedAtMs)

        // Atualiza para ter backup válido (t-1 com 2x) e depois corrompe o arquivo principal
        store.recordPlay("t-2")
        File(root, PlayHistoryStore.FILE_NAME).writeText("{corrompido")

        val reloaded = PlayHistoryStore(root)
        val recovered = reloaded.list()
        assertTrue(reloaded.lastRecoveredFromBackup)
        assertEquals(2, recovered.find { it.trackId == "t-1" }?.playCount)

        reloaded.recordPlay("t-2")
        assertTrue(reloaded.removeTrack("t-2"))
        assertNull(reloaded.findByTrackId("t-2"))

        reloaded.clear()
        assertEquals(emptyList<PlayHistoryEntry>(), reloaded.list())
    }

    @Test
    fun listenAgainRanksStaleMostPlayedFirstThenNeverPlayedAndExcludesRecent() {
        val root = tempFolder.newFolder("listen-again")
        val nowMs = 1_760_000_000_000L
        val dayMs = TimeUnit.DAYS.toMillis(1)
        val store = PlayHistoryStore(root) { nowMs }

        val tStaleTop = sampleTrack("t-top", "Mais Tocada Antiga", addedAtMs = nowMs - 40 * dayMs)
        val tStaleOne = sampleTrack("t-one", "Menos Tocada Antiga", addedAtMs = nowMs - 30 * dayMs)
        val tRecent = sampleTrack("t-recent", "Tocada Ontem", addedAtMs = nowMs - 20 * dayMs)
        val tNeverNew = sampleTrack("t-never-new", "Baixada Nova", addedAtMs = nowMs - 1 * dayMs)
        val tNeverOld = sampleTrack("t-never-old", "Baixada Antiga", addedAtMs = nowMs - 5 * dayMs)

        // 5 reproduções há 20 dias -> entra em primeiro
        repeat(5) {
            store.recordPlay("t-top", playedAtMs = nowMs - 20 * dayMs)
        }
        // 2 reproduções há 15 dias -> entra depois da de 5x
        repeat(2) {
            store.recordPlay("t-one", playedAtMs = nowMs - 15 * dayMs)
        }
        // 10 reproduções há 3 dias (< 14 dias) -> excluída de Ouvir de novo
        repeat(10) {
            store.recordPlay("t-recent", playedAtMs = nowMs - 3 * dayMs)
        }

        val ranked = store.listenAgain(
            tracks = listOf(tRecent, tNeverOld, tStaleOne, tNeverNew, tStaleTop),
            nowMsOverride = nowMs,
        )

        assertEquals(
            listOf("t-top", "t-one", "t-never-new", "t-never-old"),
            ranked.map { it.track.id },
        )
        assertFalse(ranked[0].neverPlayed)
        assertEquals(5, ranked[0].playCount)
        assertTrue(ranked[2].neverPlayed)
        assertEquals(0, ranked[2].playCount)
    }

    @Test
    fun monthlyBucketsSeedStartFromLegacyRespectLocalMidnightMergeAndClamp() {
        val root = tempFolder.newFolder("monthly-recap")
        val saoPaulo = TimeZone.getTimeZone("America/Sao_Paulo")
        val legacyAtMs = utcMillis(2026, 12, 1, 14, 0, 0)

        // Etapa 13.2 preexistente na pasta deve definir o início histórico
        val initialStore = PlayHistoryStore(root, nowMs = { legacyAtMs }, timeZone = saoPaulo)
        initialStore.recordPlay("trk-legacy", playedAtMs = legacyAtMs)

        // 2026-11-30 23:55 BRT = 2026-12-01 02:55 UTC (continua sendo Novembro no Brasil!)
        val nov2355Brt = utcMillis(2026, 12, 1, 2, 55, 0)
        // 2026-12-01 00:05 BRT = 2026-12-01 03:05 UTC (virou Dezembro no Brasil!)
        val dec0005Brt = utcMillis(2026, 12, 1, 3, 5, 0)

        initialStore.recordListening(
            trackId = "trk-1",
            trackTitle = "Aurora Fictícia",
            trackAuthor = "Banda Demo",
            effectId = "slowed-reverb",
            effectLabel = "Slowed + Reverb",
            listenedSeconds = 95,
            incrementPlayCount = true,
            playedAtMs = nov2355Brt,
        )
        // Mesmo dia local + música + efeito -> deve somar no mesmo balde
        initialStore.recordListening(
            trackId = "trk-1",
            trackTitle = "",
            trackAuthor = "",
            effectId = "slowed-reverb",
            effectLabel = "Slowed + Reverb",
            listenedSeconds = 45,
            incrementPlayCount = false,
            playedAtMs = nov2355Brt + 30_000L,
        )
        // Outro efeito na virada da meia-noite -> balde separado em 2026-12-01 + trava pico > 3600s
        initialStore.recordListening(
            trackId = "trk-1",
            trackTitle = "Aurora Fictícia",
            trackAuthor = "Banda Demo",
            effectId = "nightcore",
            effectLabel = "Nightcore",
            listenedSeconds = 99_999,
            incrementPlayCount = false,
            playedAtMs = dec0005Brt,
        )
        // Zero segundos sem incremento deve ser ignorado
        assertNull(
            initialStore.recordListening(
                trackId = "trk-1",
                trackTitle = "Aurora Fictícia",
                trackAuthor = "Banda Demo",
                effectId = "nightcore",
                effectLabel = "Nightcore",
                listenedSeconds = -10,
                incrementPlayCount = false,
                playedAtMs = dec0005Brt,
            ),
        )

        val snap = initialStore.monthlySnapshot()
        assertEquals(nov2355Brt, snap.startedAtMs)
        assertEquals(2, snap.buckets.size)

        val novBucket = snap.buckets.first { it.dateKey == "2026-11-30" }
        assertEquals("2026-11", novBucket.monthKey)
        assertEquals(140L, novBucket.listenedSeconds)
        assertEquals(1, novBucket.playCount)
        assertEquals("Slowed + Reverb", novBucket.effectLabel)

        val decBucket = snap.buckets.first { it.dateKey == "2026-12-01" }
        assertEquals("2026-12", decBucket.monthKey)
        assertEquals(PlayHistoryStore.MAX_SINGLE_FLUSH_SECONDS.toLong(), decBucket.listenedSeconds)
        assertEquals(0, decBucket.playCount)
        assertEquals("Nightcore", decBucket.effectLabel)
    }

    @Test
    fun monthlyRecoversCorruptFilePrunesPast18MonthsAndClearsCompletely() {
        val root = tempFolder.newFolder("monthly-recover-prune")
        val utc = TimeZone.getTimeZone("UTC")
        val store = PlayHistoryStore(root, nowMs = { utcMillis(2026, 12, 10, 12, 0, 0) }, timeZone = utc)

        // Grava em 2025-05 (20 meses antes de 2026-12 -> será podado), 2025-07 (18o mês -> mantido) e 2026-12
        store.recordListening(
            trackId = "trk-old-prune",
            trackTitle = "Muito Antiga",
            trackAuthor = "Artista A",
            effectId = "original",
            effectLabel = "Original (sem efeito)",
            listenedSeconds = 120,
            incrementPlayCount = true,
            playedAtMs = utcMillis(2025, 5, 10, 12, 0, 0),
        )
        store.recordListening(
            trackId = "trk-keep-edge",
            trackTitle = "Limite 18 Meses",
            trackAuthor = "Artista B",
            effectId = "slowed-reverb",
            effectLabel = "Slowed + Reverb",
            listenedSeconds = 200,
            incrementPlayCount = true,
            playedAtMs = utcMillis(2025, 7, 1, 12, 0, 0),
        )
        store.recordListening(
            trackId = "trk-now",
            trackTitle = "Faixa Atual",
            trackAuthor = "Artista C",
            effectId = "lofi",
            effectLabel = "Lo-Fi",
            listenedSeconds = 300,
            incrementPlayCount = true,
            playedAtMs = utcMillis(2026, 12, 10, 12, 0, 0),
        )
        // Segunda gravação em 2026-12 garante backup válido com os dados podados antes de corromper
        store.recordListening(
            trackId = "trk-now",
            trackTitle = "Faixa Atual",
            trackAuthor = "Artista C",
            effectId = "lofi",
            effectLabel = "Lo-Fi",
            listenedSeconds = 30,
            incrementPlayCount = false,
            playedAtMs = utcMillis(2026, 12, 10, 12, 5, 0),
        )

        File(root, PlayHistoryStore.MONTHLY_FILE_NAME).writeText("{corrompido-total")
        val reloaded = PlayHistoryStore(root, timeZone = utc)
        val recovered = reloaded.monthlySnapshot()
        assertTrue(reloaded.lastMonthlyRecoveredFromBackup)
        assertFalse(recovered.buckets.any { it.monthKey == "2025-05" })
        assertTrue(recovered.buckets.any { it.monthKey == "2025-07" })
        assertEquals(300L, recovered.buckets.first { it.monthKey == "2026-12" }.listenedSeconds)

        reloaded.clear()
        val wiped = reloaded.monthlySnapshot()
        assertEquals(0L, wiped.startedAtMs)
        assertTrue(wiped.buckets.isEmpty())
        assertTrue(reloaded.list().isEmpty())
    }

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.set(year, month - 1, day, hour, min, sec)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}
