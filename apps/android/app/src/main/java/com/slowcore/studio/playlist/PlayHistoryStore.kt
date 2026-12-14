package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class PlayHistoryEntry(
    val trackId: String,
    val playCount: Int,
    val lastPlayedAtMs: Long,
) {
    fun toJson(): JSONObject =
        JSONObject().apply {
            put("trackId", trackId)
            put("playCount", playCount)
            put("lastPlayedAtMs", lastPlayedAtMs)
        }

    companion object {
        fun fromJson(obj: JSONObject?): PlayHistoryEntry? {
            if (obj == null) return null
            val trackId = obj.optString("trackId", "").trim()
            if (trackId.isEmpty()) return null
            val playCount = obj.optInt("playCount", 0).coerceAtLeast(0)
            val lastPlayedAtMs = obj.optLong("lastPlayedAtMs", 0L).coerceAtLeast(0L)
            if (playCount <= 0 && lastPlayedAtMs <= 0L) return null
            return PlayHistoryEntry(
                trackId = trackId,
                playCount = playCount,
                lastPlayedAtMs = lastPlayedAtMs,
            )
        }
    }
}

data class ListenAgainTrack(
    val track: PersonalPlaylistTrack,
    val playCount: Int,
    val lastPlayedAtMs: Long,
    val neverPlayed: Boolean,
)

data class ListeningBucket(
    val dateKey: String,
    val monthKey: String,
    val trackId: String,
    val trackTitle: String,
    val trackAuthor: String,
    val effectId: String,
    val effectLabel: String,
    val listenedSeconds: Long,
    val playCount: Int,
    val updatedAtMs: Long,
) {
    fun toJson(): JSONObject =
        JSONObject().apply {
            put("dateKey", dateKey)
            put("monthKey", monthKey)
            put("trackId", trackId)
            put("trackTitle", trackTitle)
            put("trackAuthor", trackAuthor)
            put("effectId", effectId)
            put("effectLabel", effectLabel)
            put("listenedSeconds", listenedSeconds)
            put("playCount", playCount)
            put("updatedAtMs", updatedAtMs)
        }

    companion object {
        private val DATE_KEY_REGEX = Regex("^\\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")

        fun fromJson(obj: JSONObject?): ListeningBucket? {
            if (obj == null) return null
            val dateKey = obj.optString("dateKey", "").trim()
            if (!DATE_KEY_REGEX.matches(dateKey)) return null
            val monthKey = dateKey.substring(0, 7)
            val trackId = obj.optString("trackId", "").trim()
            if (trackId.isEmpty()) return null
            val listenedSeconds = obj.optLong("listenedSeconds", 0L).coerceAtLeast(0L)
            val playCount = obj.optInt("playCount", 0).coerceAtLeast(0)
            if (listenedSeconds <= 0L && playCount <= 0) return null
            val trackTitle = obj.optString("trackTitle", "").trim().take(200)
            val trackAuthor = obj.optString("trackAuthor", "").trim().take(160)
            val effectId = obj.optString("effectId", "").trim().ifEmpty { "original" }.take(80)
            val effectLabel =
                obj.optString("effectLabel", "").trim().ifEmpty { "Original (sem efeito)" }.take(80)
            val updatedAtMs = obj.optLong("updatedAtMs", 0L).coerceAtLeast(0L)
            return ListeningBucket(
                dateKey = dateKey,
                monthKey = monthKey,
                trackId = trackId,
                trackTitle = trackTitle,
                trackAuthor = trackAuthor,
                effectId = effectId,
                effectLabel = effectLabel,
                listenedSeconds = listenedSeconds,
                playCount = playCount,
                updatedAtMs = updatedAtMs,
            )
        }
    }
}

data class MonthlyHistorySnapshot(
    val version: Int = 1,
    val startedAtMs: Long = 0L,
    val buckets: List<ListeningBucket> = emptyList(),
) {
    fun toJson(): JSONObject =
        JSONObject().apply {
            put("version", version)
            put("startedAtMs", startedAtMs)
            put("buckets", JSONArray().apply { buckets.forEach { put(it.toJson()) } })
        }
}

/**
 * Conta uma reprodução local após 30 s ou metade da duração da faixa (o que for menor).
 * Para faixas sem duração conhecida (<= 0), exige ao menos 30 s de reprodução ativa.
 */
fun shouldCountPlay(elapsedActiveSeconds: Double, durationSeconds: Double): Boolean {
    if (!elapsedActiveSeconds.isFinite() || elapsedActiveSeconds <= 0.0) return false
    val thresholdSeconds =
        if (durationSeconds.isFinite() && durationSeconds > 0.0) {
            minOf(PlayHistoryStore.DEFAULT_PLAY_THRESHOLD_SECONDS, durationSeconds / 2.0)
        } else {
            PlayHistoryStore.DEFAULT_PLAY_THRESHOLD_SECONDS
        }
    return elapsedActiveSeconds >= thresholdSeconds
}

class PlayHistoryStore(
    rootDir: File,
    private val timeZone: TimeZone = TimeZone.getDefault(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val safeFile = SafeJsonFile(File(rootDir, FILE_NAME))
    private val monthlySafeFile = SafeJsonFile(File(rootDir, MONTHLY_FILE_NAME))
    private val lock = Any()

    @Volatile
    var lastRecoveredFromBackup: Boolean = false
        private set

    @Volatile
    var lastMonthlyRecoveredFromBackup: Boolean = false
        private set

    fun list(): List<PlayHistoryEntry> =
        synchronized(lock) {
            readEntriesLocked()
        }

    fun findByTrackId(trackId: String): PlayHistoryEntry? {
        val cleanId = trackId.trim()
        if (cleanId.isEmpty()) return null
        return synchronized(lock) {
            readEntriesLocked().firstOrNull { it.trackId == cleanId }
        }
    }

    fun recordPlay(trackId: String, playedAtMs: Long = nowMs()): PlayHistoryEntry? {
        val cleanId = trackId.trim()
        if (cleanId.isEmpty()) return null
        val safeTimestamp = playedAtMs.coerceAtLeast(1L)
        return synchronized(lock) {
            val current = readEntriesLocked().toMutableList()
            val idx = current.indexOfFirst { it.trackId == cleanId }
            val updated =
                if (idx >= 0) {
                    val prev = current[idx]
                    val next =
                        prev.copy(
                            playCount = prev.playCount + 1,
                            lastPlayedAtMs = maxOf(prev.lastPlayedAtMs, safeTimestamp),
                        )
                    current[idx] = next
                    next
                } else {
                    val created =
                        PlayHistoryEntry(
                            trackId = cleanId,
                            playCount = 1,
                            lastPlayedAtMs = safeTimestamp,
                        )
                    current.add(created)
                    created
                }
            writeEntriesLocked(current)
            updated
        }
    }

    fun removeTrack(trackId: String): Boolean {
        val cleanId = trackId.trim()
        if (cleanId.isEmpty()) return false
        return synchronized(lock) {
            val current = readEntriesLocked()
            val filtered = current.filterNot { it.trackId == cleanId }
            if (filtered.size == current.size) {
                false
            } else {
                writeEntriesLocked(filtered)
                true
            }
        }
    }

    fun pruneMissingTracks(validTrackIds: Set<String>): Int =
        synchronized(lock) {
            val current = readEntriesLocked()
            val filtered = current.filter { it.trackId in validTrackIds }
            val removed = current.size - filtered.size
            if (removed > 0) {
                writeEntriesLocked(filtered)
            }
            removed
        }

    fun clear() {
        synchronized(lock) {
            writeEntriesLocked(emptyList())
            writeMonthlyLocked(MonthlyHistorySnapshot(version = 1, startedAtMs = 0L, buckets = emptyList()))
        }
    }

    fun monthlySnapshot(): MonthlyHistorySnapshot =
        synchronized(lock) {
            val monthly = readMonthlyLocked()
            if (monthly.startedAtMs > 0L) return@synchronized monthly
            val earliestLegacy = readEntriesLocked()
                .mapNotNull { it.lastPlayedAtMs.takeIf { ts -> ts > 0L } }
                .minOrNull() ?: 0L
            if (earliestLegacy > 0L) {
                monthly.copy(startedAtMs = earliestLegacy)
            } else {
                monthly
            }
        }

    fun monthlySnapshotJson(): String = monthlySnapshot().toJson().toString()

    fun recordListening(
        trackId: String,
        trackTitle: String,
        trackAuthor: String,
        effectId: String,
        effectLabel: String,
        listenedSeconds: Int,
        incrementPlayCount: Boolean = false,
        playedAtMs: Long = nowMs(),
    ): ListeningBucket? {
        val cleanId = trackId.trim()
        if (cleanId.isEmpty()) return null
        val clampedSeconds = listenedSeconds.coerceIn(0, MAX_SINGLE_FLUSH_SECONDS)
        if (clampedSeconds == 0 && !incrementPlayCount) return null

        val safeTimestamp = playedAtMs.coerceAtLeast(1L)
        val cal = Calendar.getInstance(timeZone, Locale.US).apply { timeInMillis = safeTimestamp }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val dateKey = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
        val monthKey = dateKey.substring(0, 7)

        val cleanTitle = trackTitle.trim().take(200)
        val cleanAuthor = trackAuthor.trim().take(160)
        val cleanEffectId = effectId.trim().ifEmpty { "original" }.take(80)
        val cleanEffectLabel = effectLabel.trim().ifEmpty { "Original (sem efeito)" }.take(80)

        return synchronized(lock) {
            val current = readMonthlyLocked()
            val earliestLegacy =
                if (current.startedAtMs > 0L) {
                    current.startedAtMs
                } else {
                    readEntriesLocked()
                        .mapNotNull { it.lastPlayedAtMs.takeIf { ts -> ts > 0L } }
                        .minOrNull() ?: safeTimestamp
                }
            val nextStartedAtMs = minOf(earliestLegacy, safeTimestamp)
            val buckets = current.buckets.toMutableList()
            val idx =
                buckets.indexOfFirst {
                    it.dateKey == dateKey && it.trackId == cleanId && it.effectId == cleanEffectId
                }

            val updatedBucket =
                if (idx >= 0) {
                    val prev = buckets[idx]
                    val next =
                        prev.copy(
                            trackTitle = cleanTitle.ifEmpty { prev.trackTitle },
                            trackAuthor = cleanAuthor.ifEmpty { prev.trackAuthor },
                            effectLabel = cleanEffectLabel.ifEmpty { prev.effectLabel },
                            listenedSeconds = prev.listenedSeconds + clampedSeconds.toLong(),
                            playCount = prev.playCount + if (incrementPlayCount) 1 else 0,
                            updatedAtMs = maxOf(prev.updatedAtMs, safeTimestamp),
                        )
                    buckets[idx] = next
                    next
                } else {
                    val created =
                        ListeningBucket(
                            dateKey = dateKey,
                            monthKey = monthKey,
                            trackId = cleanId,
                            trackTitle = cleanTitle,
                            trackAuthor = cleanAuthor,
                            effectId = cleanEffectId,
                            effectLabel = cleanEffectLabel,
                            listenedSeconds = clampedSeconds.toLong(),
                            playCount = if (incrementPlayCount) 1 else 0,
                            updatedAtMs = safeTimestamp,
                        )
                    buckets.add(created)
                    created
                }

            val retained = pruneRetentionMonths(buckets, monthKey)
            writeMonthlyLocked(
                MonthlyHistorySnapshot(
                    version = 1,
                    startedAtMs = nextStartedAtMs,
                    buckets = retained,
                ),
            )
            updatedBucket
        }
    }

    private fun pruneRetentionMonths(
        buckets: List<ListeningBucket>,
        referenceMonthKey: String,
    ): List<ListeningBucket> {
        val refIndex = monthIndex(referenceMonthKey) ?: return buckets
        val minIndex = refIndex - (MAX_RETENTION_MONTHS - 1)
        return buckets.filter { bucket ->
            val idx = monthIndex(bucket.monthKey)
            idx != null && idx >= minIndex
        }
    }

    private fun monthIndex(monthKey: String): Int? {
        if (monthKey.length != 7 || monthKey[4] != '-') return null
        val y = monthKey.substring(0, 4).toIntOrNull() ?: return null
        val m = monthKey.substring(5, 7).toIntOrNull() ?: return null
        if (m !in 1..12) return null
        return y * 12 + (m - 1)
    }

    fun listenAgain(
        tracks: List<PersonalPlaylistTrack>,
        staleDays: Long = DEFAULT_STALE_DAYS,
        nowMsOverride: Long = nowMs(),
        limit: Int = DEFAULT_LISTEN_AGAIN_LIMIT,
    ): List<ListenAgainTrack> {
        if (tracks.isEmpty() || limit <= 0) return emptyList()
        val entriesById = list().associateBy { it.trackId }
        val staleWindowMs = TimeUnit.DAYS.toMillis(staleDays.coerceAtLeast(1L))
        val staleCutoffMs = nowMsOverride - staleWindowMs

        val stalePlayed = mutableListOf<ListenAgainTrack>()
        val neverPlayed = mutableListOf<ListenAgainTrack>()

        for (track in tracks) {
            val entry = entriesById[track.id]
            if (entry == null || entry.playCount <= 0) {
                neverPlayed.add(
                    ListenAgainTrack(
                        track = track,
                        playCount = 0,
                        lastPlayedAtMs = 0L,
                        neverPlayed = true,
                    ),
                )
            } else if (entry.lastPlayedAtMs <= staleCutoffMs) {
                stalePlayed.add(
                    ListenAgainTrack(
                        track = track,
                        playCount = entry.playCount,
                        lastPlayedAtMs = entry.lastPlayedAtMs,
                        neverPlayed = false,
                    ),
                )
            }
        }

        val sortedStale =
            stalePlayed.sortedWith(
                compareByDescending<ListenAgainTrack> { it.playCount }
                    .thenBy { it.lastPlayedAtMs }
                    .thenByDescending { it.track.addedAtMs },
            )
        val sortedNeverPlayed =
            neverPlayed.sortedWith(
                compareByDescending<ListenAgainTrack> { it.track.addedAtMs }
                    .thenBy { it.track.title.lowercase() },
            )

        return (sortedStale + sortedNeverPlayed).take(limit)
    }

    private fun readEntriesLocked(): List<PlayHistoryEntry> =
        when (val result = safeFile.readWithBackup(::parseJsonArray)) {
            is SafeJsonFile.ReadResult.Missing -> {
                lastRecoveredFromBackup = false
                emptyList()
            }
            is SafeJsonFile.ReadResult.Ok -> {
                lastRecoveredFromBackup = result.recoveredFromBackup
                result.value
            }
            is SafeJsonFile.ReadResult.Corrupted -> {
                lastRecoveredFromBackup = false
                emptyList()
            }
        }

    private fun writeEntriesLocked(entries: List<PlayHistoryEntry>) {
        val sorted = entries.sortedByDescending { it.lastPlayedAtMs }
        val json = JSONArray().apply { sorted.forEach { put(it.toJson()) } }.toString(2)
        safeFile.writeAtomically(
            jsonText = json,
            isValidExisting = { raw -> parseJsonArray(raw) != null },
        )
    }

    private fun readMonthlyLocked(): MonthlyHistorySnapshot =
        when (val result = monthlySafeFile.readWithBackup(::parseMonthlyJson)) {
            is SafeJsonFile.ReadResult.Missing -> {
                lastMonthlyRecoveredFromBackup = false
                MonthlyHistorySnapshot()
            }
            is SafeJsonFile.ReadResult.Ok -> {
                lastMonthlyRecoveredFromBackup = result.recoveredFromBackup
                result.value
            }
            is SafeJsonFile.ReadResult.Corrupted -> {
                lastMonthlyRecoveredFromBackup = false
                MonthlyHistorySnapshot()
            }
        }

    private fun writeMonthlyLocked(snapshot: MonthlyHistorySnapshot) {
        val sorted =
            snapshot.buckets.sortedWith(
                compareByDescending<ListeningBucket> { it.dateKey }
                    .thenByDescending { it.listenedSeconds }
                    .thenBy { it.trackId },
            )
        val payload = snapshot.copy(buckets = sorted).toJson().toString(2)
        monthlySafeFile.writeAtomically(
            jsonText = payload,
            isValidExisting = { raw -> parseMonthlyJson(raw) != null },
        )
    }

    companion object {
        const val FILE_NAME = "play_history.json"
        const val MONTHLY_FILE_NAME = "monthly_history.json"
        const val DEFAULT_PLAY_THRESHOLD_SECONDS = 30.0
        const val DEFAULT_STALE_DAYS = 14L
        const val DEFAULT_LISTEN_AGAIN_LIMIT = 30
        const val MAX_SINGLE_FLUSH_SECONDS = 3600
        const val MAX_RETENTION_MONTHS = 18

        fun parseMonthlyJson(raw: String): MonthlyHistorySnapshot? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return try {
                val obj = JSONObject(trimmed)
                val version = obj.optInt("version", 1).coerceAtLeast(1)
                val startedAtMs = obj.optLong("startedAtMs", 0L).coerceAtLeast(0L)
                val arr = obj.optJSONArray("buckets") ?: JSONArray()
                val out = mutableListOf<ListeningBucket>()
                for (i in 0 until arr.length()) {
                    ListeningBucket.fromJson(arr.optJSONObject(i))?.let(out::add)
                }
                MonthlyHistorySnapshot(version = version, startedAtMs = startedAtMs, buckets = out)
            } catch (_: Throwable) {
                null
            }
        }

        fun parseJsonArray(raw: String): List<PlayHistoryEntry>? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return try {
                val arr = JSONArray(trimmed)
                val out = mutableListOf<PlayHistoryEntry>()
                for (i in 0 until arr.length()) {
                    PlayHistoryEntry.fromJson(arr.optJSONObject(i))?.let(out::add)
                }
                out
            } catch (_: Throwable) {
                null
            }
        }
    }
}
