package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val safeFile = SafeJsonFile(File(rootDir, FILE_NAME))
    private val lock = Any()

    @Volatile
    var lastRecoveredFromBackup: Boolean = false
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
        }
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

    companion object {
        const val FILE_NAME = "play_history.json"
        const val DEFAULT_PLAY_THRESHOLD_SECONDS = 30.0
        const val DEFAULT_STALE_DAYS = 14L
        const val DEFAULT_LISTEN_AGAIN_LIMIT = 30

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
