package com.slowcore.studio.storage

import com.slowcore.studio.SharedPresetStore
import com.slowcore.studio.playlist.ListeningBucket
import com.slowcore.studio.playlist.LyricsOnlineFetcher
import com.slowcore.studio.playlist.LyricsStore
import com.slowcore.studio.playlist.MonthlyHistorySnapshot
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import com.slowcore.studio.playlist.PlayHistoryEntry
import com.slowcore.studio.playlist.PlayHistoryStore
import com.slowcore.studio.playlist.PlaylistCollectionStore
import com.slowcore.studio.playlist.SavedRadioQueue
import com.slowcore.studio.playlist.SavedRadioStore
import com.slowcore.studio.playlist.UserPlaylist
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

enum class BackupRestoreMode {
    MERGE,
    REPLACE,
}

data class BackupPreview(
    val ok: Boolean,
    val error: String? = null,
    val format: String = "",
    val schemaVersion: Int = 0,
    val exportedAtMs: Long = 0L,
    val appVersion: String = "",
    val playlistsCount: Int = 0,
    val customPresetsCount: Int = 0,
    val playHistoryCount: Int = 0,
    val monthlyBucketsCount: Int = 0,
    val lyricsCount: Int = 0,
    val savedRadiosCount: Int = 0,
    val catalogTracksCount: Int = 0,
    val matchedLocalTracksCount: Int = 0,
    val hasStudioPreferences: Boolean = false,
    val hasLyricsSettings: Boolean = false,
) {
    fun toJson(): JSONObject =
        JSONObject().apply {
            put("ok", ok)
            if (error != null) put("error", error)
            put("format", format)
            put("schemaVersion", schemaVersion)
            put("exportedAtMs", exportedAtMs)
            put("appVersion", appVersion)
            put("playlistsCount", playlistsCount)
            put("customPresetsCount", customPresetsCount)
            put("playHistoryCount", playHistoryCount)
            put("monthlyBucketsCount", monthlyBucketsCount)
            put("lyricsCount", lyricsCount)
            put("savedRadiosCount", savedRadiosCount)
            put("catalogTracksCount", catalogTracksCount)
            put("matchedLocalTracksCount", matchedLocalTracksCount)
            put("hasStudioPreferences", hasStudioPreferences)
            put("hasLyricsSettings", hasLyricsSettings)
        }
}

data class BackupRestoreResult(
    val ok: Boolean,
    val mode: BackupRestoreMode,
    val error: String? = null,
    val matchedLocalTracksCount: Int = 0,
    val playlistsRestored: Int = 0,
    val customPresetsRestored: Int = 0,
    val playHistoryRestored: Int = 0,
    val monthlyBucketsRestored: Int = 0,
    val lyricsRestored: Int = 0,
    val savedRadiosRestored: Int = 0,
    val studioPreferences: JSONObject? = null,
) {
    fun toJson(): JSONObject =
        JSONObject().apply {
            put("ok", ok)
            put("mode", mode.name.lowercase())
            if (error != null) put("error", error)
            put("matchedLocalTracksCount", matchedLocalTracksCount)
            put("playlistsRestored", playlistsRestored)
            put("customPresetsRestored", customPresetsRestored)
            put("playHistoryRestored", playHistoryRestored)
            put("monthlyBucketsRestored", monthlyBucketsRestored)
            put("lyricsRestored", lyricsRestored)
            put("savedRadiosRestored", savedRadiosRestored)
            if (studioPreferences != null) put("studioPreferences", studioPreferences)
        }
}

private data class CatalogTrackEntry(
    val id: String,
    val title: String,
    val author: String,
    val videoId: String,
    val contentHash: String,
    val fileName: String,
    val durationSeconds: Int,
) {
    fun toJson(): JSONObject =
        JSONObject().apply {
            put("id", id)
            put("title", title)
            put("author", author)
            put("videoId", videoId)
            put("contentHash", contentHash)
            put("fileName", fileName)
            put("durationSeconds", durationSeconds)
        }
}

private data class ParsedBackup(
    val format: String,
    val schemaVersion: Int,
    val exportedAtMs: Long,
    val appVersion: String,
    val catalogTracks: List<CatalogTrackEntry>,
    val customPresets: List<JSONObject>,
    val playlists: List<UserPlaylist>,
    val playHistory: List<PlayHistoryEntry>,
    val monthlyHistory: MonthlyHistorySnapshot,
    val lyrics: List<JSONObject>,
    val lyricsSettings: JSONObject?,
    val savedRadios: List<SavedRadioQueue>,
    val studioPreferences: JSONObject?,
)

/**
 * Pendência C (Etapa C1): exportação, inspeção e restauração idempotente/substitutiva
 * de dados locais em arquivo `.json` (playlists, presets, histórico, letras, rádios e
 * preferências do Estúdio — nunca inclui cookies, tokens ou arquivos de áudio).
 */
class LocalBackupArchive(
    private val listLocalTracks: () -> List<PersonalPlaylistTrack>,
    private val playlistStore: PlaylistCollectionStore,
    private val historyStore: PlayHistoryStore,
    private val lyricsStore: LyricsStore,
    private val savedRadioStore: SavedRadioStore,
    private val loadCustomPresetsJson: () -> String,
    private val saveCustomPresetsJson: (String) -> Boolean,
    private val loadLyricsSettingsJson: () -> String,
    private val saveLyricsSettingsJson: (String) -> Boolean,
) {

    fun exportJson(
        appVersion: String,
        studioPreferencesJson: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val tracks = listLocalTracks().take(MAX_CATALOG_TRACKS)
        val catalogJson = JSONArray().apply {
            for (t in tracks) {
                put(
                    CatalogTrackEntry(
                        id = t.id,
                        title = t.title,
                        author = t.author,
                        videoId = t.videoId,
                        contentHash = t.contentHash,
                        fileName = t.fileName,
                        durationSeconds = t.durationSeconds,
                    ).toJson(),
                )
            }
        }

        val customPresetsArr = parseJsonObjectArray(loadCustomPresetsJson(), MAX_PRESETS)
        val playlistsArr = JSONArray(playlistStore.toJsonArrayString())
        val playHistoryArr = JSONArray().apply {
            historyStore.list().take(MAX_CATALOG_TRACKS).forEach { put(it.toJson()) }
        }
        val monthlyObj = historyStore.monthlySnapshot().toJson()
        val lyricsArr = JSONArray().apply {
            lyricsStore.listAllRecords(MAX_LYRICS).forEach { put(it) }
        }
        val lyricsSettingsObj = sanitizeLyricsSettings(
            runCatching { JSONObject(loadLyricsSettingsJson()) }.getOrNull(),
        )
        val savedRadiosArr = JSONArray().apply {
            savedRadioStore.list().take(MAX_RADIOS).forEach { put(it.toJson()) }
        }
        val studioPrefsObj = sanitizeStudioPreferences(
            studioPreferencesJson?.let { runCatching { JSONObject(it) }.getOrNull() },
        )

        return JSONObject().apply {
            put("format", FORMAT_ID)
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAtMs", nowMs.coerceAtLeast(0L))
            put("appVersion", appVersion.trim().take(40))
            put("trackCatalog", catalogJson)
            put("customPresets", JSONArray(customPresetsArr))
            put("playlists", playlistsArr)
            put("playHistory", playHistoryArr)
            put("monthlyHistory", monthlyObj)
            put("lyrics", lyricsArr)
            if (lyricsSettingsObj != null) put("lyricsSettings", lyricsSettingsObj)
            put("savedRadios", savedRadiosArr)
            if (studioPrefsObj != null) put("studioPreferences", studioPrefsObj)
        }.toString(2)
    }

    fun inspect(rawJson: String): BackupPreview {
        val (parsed, error) = parseAndValidate(rawJson)
        if (parsed == null) {
            return BackupPreview(ok = false, error = error ?: "Backup inválido.")
        }
        val idMap = buildTrackIdMap(parsed.catalogTracks)
        return BackupPreview(
            ok = true,
            format = parsed.format,
            schemaVersion = parsed.schemaVersion,
            exportedAtMs = parsed.exportedAtMs,
            appVersion = parsed.appVersion,
            playlistsCount = parsed.playlists.size,
            customPresetsCount = parsed.customPresets.size,
            playHistoryCount = parsed.playHistory.size,
            monthlyBucketsCount = parsed.monthlyHistory.buckets.size,
            lyricsCount = parsed.lyrics.size,
            savedRadiosCount = parsed.savedRadios.size,
            catalogTracksCount = parsed.catalogTracks.size,
            matchedLocalTracksCount = idMap.size,
            hasStudioPreferences = parsed.studioPreferences != null,
            hasLyricsSettings = parsed.lyricsSettings != null,
        )
    }

    fun restore(rawJson: String, mode: BackupRestoreMode): BackupRestoreResult {
        val (parsed, error) = parseAndValidate(rawJson)
        if (parsed == null) {
            return BackupRestoreResult(
                ok = false,
                mode = mode,
                error = error ?: "Backup inválido.",
            )
        }

        val idMap = buildTrackIdMap(parsed.catalogTracks)

        val customPresetsCount = restoreCustomPresets(parsed.customPresets, mode)
        val playlistsCount = restorePlaylists(parsed.playlists, idMap, mode)
        val playHistoryCount = restorePlayHistory(parsed.playHistory, idMap, mode)
        val monthlyBucketsCount = restoreMonthlyHistory(parsed.monthlyHistory, idMap, mode)
        val lyricsCount = restoreLyrics(parsed.lyrics, idMap, mode)
        val radiosCount = restoreRadios(parsed.savedRadios, mode)
        if (parsed.lyricsSettings != null) {
            saveLyricsSettingsJson(parsed.lyricsSettings.toString())
        }

        return BackupRestoreResult(
            ok = true,
            mode = mode,
            matchedLocalTracksCount = idMap.size,
            playlistsRestored = playlistsCount,
            customPresetsRestored = customPresetsCount,
            playHistoryRestored = playHistoryCount,
            monthlyBucketsRestored = monthlyBucketsCount,
            lyricsRestored = lyricsCount,
            savedRadiosRestored = radiosCount,
            studioPreferences = parsed.studioPreferences,
        )
    }

    private fun restoreCustomPresets(
        incoming: List<JSONObject>,
        mode: BackupRestoreMode,
    ): Int {
        val finalPresets = if (mode == BackupRestoreMode.REPLACE) {
            incoming.take(MAX_PRESETS)
        } else {
            val existing = parseJsonObjectArray(loadCustomPresetsJson(), MAX_PRESETS)
            val seenIds = existing.mapNotNull { it.optString("id", "").trim().ifEmpty { null } }.toMutableSet()
            val merged = existing.toMutableList()
            for (preset in incoming) {
                if (merged.size >= MAX_PRESETS) break
                val id = preset.optString("id", "").trim()
                if (id.isNotEmpty() && !seenIds.add(id)) continue
                merged.add(preset)
            }
            merged
        }
        val json = JSONArray(finalPresets).toString()
        if (SharedPresetStore.isAcceptableJson(json)) {
            saveCustomPresetsJson(json)
        }
        return finalPresets.size
    }

    private fun restorePlaylists(
        incoming: List<UserPlaylist>,
        idMap: Map<String, String>,
        mode: BackupRestoreMode,
    ): Int {
        val remappedIncoming = incoming.map { playlist ->
            playlist.copy(
                trackIds = playlist.trackIds.map { remapId(it, idMap) }.distinct(),
                coverTrackId = if (playlist.coverTrackId.isNotEmpty()) {
                    remapId(playlist.coverTrackId, idMap)
                } else {
                    ""
                },
            )
        }

        val finalList = if (mode == BackupRestoreMode.REPLACE) {
            playlistStore.replaceAll(remappedIncoming)
        } else {
            val current = playlistStore.list().toMutableList()
            for (inc in remappedIncoming) {
                if (current.size >= MAX_PLAYLISTS && inc.id != PlaylistCollectionStore.FAVORITES_ID) {
                    break
                }
                val matchIdx = if (inc.id == PlaylistCollectionStore.FAVORITES_ID) {
                    current.indexOfFirst { it.id == PlaylistCollectionStore.FAVORITES_ID }
                } else {
                    current.indexOfFirst { existing ->
                        existing.id == inc.id ||
                            (existing.id != PlaylistCollectionStore.FAVORITES_ID &&
                                existing.name.equals(inc.name, ignoreCase = true))
                    }
                }
                if (matchIdx >= 0) {
                    val prev = current[matchIdx]
                    val combinedTracks = (prev.trackIds + inc.trackIds).distinct()
                    current[matchIdx] = prev.copy(
                        trackIds = combinedTracks,
                        coverTrackId = prev.coverTrackId.ifEmpty { inc.coverTrackId },
                        effect = prev.effect ?: inc.effect,
                        updatedAtMs = maxOf(prev.updatedAtMs, inc.updatedAtMs),
                    )
                } else {
                    current.add(inc)
                }
            }
            playlistStore.replaceAll(current)
        }
        return finalList.size
    }

    private fun restorePlayHistory(
        incoming: List<PlayHistoryEntry>,
        idMap: Map<String, String>,
        mode: BackupRestoreMode,
    ): Int {
        val remapped = incoming.map { entry ->
            entry.copy(trackId = remapId(entry.trackId, idMap))
        }

        val combined = LinkedHashMap<String, PlayHistoryEntry>()
        if (mode == BackupRestoreMode.MERGE) {
            for (entry in historyStore.list()) {
                combined[entry.trackId] = entry
            }
        }
        for (entry in remapped) {
            val prev = combined[entry.trackId]
            combined[entry.trackId] = if (prev == null) {
                entry
            } else {
                prev.copy(
                    playCount = maxOf(prev.playCount, entry.playCount),
                    lastPlayedAtMs = maxOf(prev.lastPlayedAtMs, entry.lastPlayedAtMs),
                )
            }
        }
        val finalEntries = combined.values.toList()
        historyStore.replaceEntries(finalEntries)
        return finalEntries.size
    }

    private fun restoreMonthlyHistory(
        incoming: MonthlyHistorySnapshot,
        idMap: Map<String, String>,
        mode: BackupRestoreMode,
    ): Int {
        val remappedBuckets = incoming.buckets.map { bucket ->
            bucket.copy(trackId = remapId(bucket.trackId, idMap))
        }

        val existing = if (mode == BackupRestoreMode.MERGE) {
            historyStore.monthlySnapshot()
        } else {
            MonthlyHistorySnapshot(version = 1, startedAtMs = 0L, buckets = emptyList())
        }

        data class BucketKey(
            val dateKey: String,
            val trackId: String,
            val effectId: String,
        )

        val merged = LinkedHashMap<BucketKey, ListeningBucket>()
        for (bucket in existing.buckets) {
            merged[BucketKey(bucket.dateKey, bucket.trackId, bucket.effectId)] = bucket
        }
        for (bucket in remappedBuckets) {
            if (merged.size >= MAX_MONTHLY_BUCKETS) break
            val key = BucketKey(bucket.dateKey, bucket.trackId, bucket.effectId)
            val prev = merged[key]
            merged[key] = if (prev == null) {
                bucket
            } else {
                prev.copy(
                    trackTitle = prev.trackTitle.ifEmpty { bucket.trackTitle },
                    trackAuthor = prev.trackAuthor.ifEmpty { bucket.trackAuthor },
                    effectLabel = prev.effectLabel.ifEmpty { bucket.effectLabel },
                    listenedSeconds = maxOf(prev.listenedSeconds, bucket.listenedSeconds),
                    playCount = maxOf(prev.playCount, bucket.playCount),
                    updatedAtMs = maxOf(prev.updatedAtMs, bucket.updatedAtMs),
                )
            }
        }

        val nextStartedAtMs = when {
            existing.startedAtMs > 0L && incoming.startedAtMs > 0L ->
                minOf(existing.startedAtMs, incoming.startedAtMs)
            existing.startedAtMs > 0L -> existing.startedAtMs
            else -> incoming.startedAtMs
        }
        val finalBuckets = merged.values.toList()
        historyStore.replaceMonthlySnapshot(
            MonthlyHistorySnapshot(
                version = 1,
                startedAtMs = nextStartedAtMs,
                buckets = finalBuckets,
            ),
        )
        return finalBuckets.size
    }

    private fun restoreLyrics(
        incoming: List<JSONObject>,
        idMap: Map<String, String>,
        mode: BackupRestoreMode,
    ): Int {
        if (mode == BackupRestoreMode.REPLACE) {
            lyricsStore.clearAll()
        }
        var savedCount = 0
        for (rawObj in incoming.take(MAX_LYRICS)) {
            val copy = JSONObject(rawObj.toString())
            val origKey = copy.optString("trackKey", "").trim()
            if (origKey.isEmpty()) continue
            val finalKey = remapLyricsTrackKey(origKey, idMap)
            if (finalKey != origKey) {
                copy.put("trackKey", finalKey)
            }

            if (mode == BackupRestoreMode.MERGE) {
                val existingRaw = lyricsStore.loadRawJson(finalKey)
                if (existingRaw.isNotEmpty()) {
                    val existingObj = runCatching { JSONObject(existingRaw) }.getOrNull()
                    val existingSavedAt = existingObj?.optLong("savedAtMs", 0L) ?: 0L
                    val incomingSavedAt = copy.optLong("savedAtMs", 0L)
                    if (existingSavedAt >= incomingSavedAt) {
                        continue
                    }
                }
            }
            if (lyricsStore.saveRawJson(finalKey, copy.toString())) {
                savedCount++
            }
        }
        return savedCount
    }

    private fun restoreRadios(
        incoming: List<SavedRadioQueue>,
        mode: BackupRestoreMode,
    ): Int {
        val finalRadios = if (mode == BackupRestoreMode.REPLACE) {
            incoming.take(SavedRadioStore.MAX_RADIOS)
        } else {
            val current = savedRadioStore.list().toMutableList()
            for (radio in incoming) {
                val existingIdx = current.indexOfFirst { existing ->
                    existing.id == radio.id ||
                        (radio.sourceUrl.isNotEmpty() && existing.sourceUrl == radio.sourceUrl) ||
                        existing.name.equals(radio.name, ignoreCase = true)
                }
                if (existingIdx >= 0) {
                    if (radio.savedAtMs > current[existingIdx].savedAtMs) {
                        current[existingIdx] = radio.copy(id = current[existingIdx].id)
                    }
                } else {
                    current.add(radio)
                }
            }
            current.sortedByDescending { it.savedAtMs }.take(SavedRadioStore.MAX_RADIOS)
        }
        return savedRadioStore.replaceAll(finalRadios).size
    }

    private fun buildTrackIdMap(catalogTracks: List<CatalogTrackEntry>): Map<String, String> {
        if (catalogTracks.isEmpty()) return emptyMap()
        val localTracks = listLocalTracks()
        if (localTracks.isEmpty()) return emptyMap()

        val byId = HashMap<String, String>()
        val byVideoId = HashMap<String, String>()
        val byHash = HashMap<String, String>()
        val byTitleAuthor = HashMap<String, String>()

        for (local in localTracks) {
            byId[local.id] = local.id
            if (local.videoId.isNotEmpty()) {
                byVideoId.putIfAbsent(local.videoId, local.id)
            }
            if (local.contentHash.isNotEmpty()) {
                byHash.putIfAbsent(local.contentHash.lowercase(), local.id)
            }
            val normTitle = normalizeComparisonText(local.title)
            if (normTitle.isNotEmpty()) {
                val key = "$normTitle|${normalizeComparisonText(local.author)}"
                byTitleAuthor.putIfAbsent(key, local.id)
            }
        }

        val map = LinkedHashMap<String, String>()
        for (entry in catalogTracks) {
            val direct = byId[entry.id]
            val fromVideo = if (direct == null && entry.videoId.isNotEmpty()) byVideoId[entry.videoId] else null
            val fromHash = if (direct == null && fromVideo == null && entry.contentHash.isNotEmpty()) {
                byHash[entry.contentHash.lowercase()]
            } else {
                null
            }
            val fromTitleAuthor = if (direct == null && fromVideo == null && fromHash == null) {
                val normTitle = normalizeComparisonText(entry.title)
                if (normTitle.isNotEmpty()) {
                    byTitleAuthor["$normTitle|${normalizeComparisonText(entry.author)}"]
                } else {
                    null
                }
            } else {
                null
            }
            val resolved = direct ?: fromVideo ?: fromHash ?: fromTitleAuthor
            if (resolved != null) {
                map[entry.id] = resolved
            }
        }
        return map
    }

    private fun parseAndValidate(rawJson: String): Pair<ParsedBackup?, String?> {
        if (rawJson.isBlank()) {
            return null to "Arquivo de backup vazio."
        }
        val sizeBytes = rawJson.toByteArray(Charsets.UTF_8).size
        if (sizeBytes > MAX_BACKUP_BYTES) {
            return null to "O arquivo de backup ultrapassa o limite de 8 MB."
        }
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return null to "O arquivo selecionado não é um JSON válido de backup."
        val format = root.optString("format", "").trim()
        if (format != FORMAT_ID) {
            return null to "Este arquivo não é um backup válido do SlowCore Studio."
        }
        val schemaVersion = root.optInt("schemaVersion", 0)
        if (schemaVersion !in 1..SCHEMA_VERSION) {
            return null to "Versão de backup não suportada neste aplicativo."
        }

        val catalogJson = root.optJSONArray("trackCatalog")
        val presetsJson = root.optJSONArray("customPresets")
        val playlistsJson = root.optJSONArray("playlists")
        val historyJson = root.optJSONArray("playHistory")
        val monthlyObj = root.optJSONObject("monthlyHistory")
        val monthlyBucketsJson = monthlyObj?.optJSONArray("buckets")
        val lyricsJson = root.optJSONArray("lyrics")
        val radiosJson = root.optJSONArray("savedRadios")

        if (
            (catalogJson?.length() ?: 0) > MAX_CATALOG_TRACKS ||
            (presetsJson?.length() ?: 0) > MAX_PRESETS ||
            (playlistsJson?.length() ?: 0) > MAX_PLAYLISTS ||
            (historyJson?.length() ?: 0) > MAX_CATALOG_TRACKS ||
            (monthlyBucketsJson?.length() ?: 0) > MAX_MONTHLY_BUCKETS ||
            (lyricsJson?.length() ?: 0) > MAX_LYRICS ||
            (radiosJson?.length() ?: 0) > MAX_RADIOS
        ) {
            return null to "O arquivo de backup excede os limites seguros de quantidade."
        }

        val catalogTracks = buildList {
            if (catalogJson != null) {
                for (i in 0 until catalogJson.length()) {
                    val obj = catalogJson.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isEmpty()) continue
                    add(
                        CatalogTrackEntry(
                            id = id,
                            title = obj.optString("title", "").trim().take(200),
                            author = obj.optString("author", "").trim().take(160),
                            videoId = obj.optString("videoId", "").trim().take(32),
                            contentHash = obj.optString("contentHash", "").trim().take(128),
                            fileName = obj.optString("fileName", "").trim().take(180),
                            durationSeconds = obj.optInt("durationSeconds", 0).coerceAtLeast(0),
                        ),
                    )
                }
            }
        }

        val customPresets = buildList {
            if (presetsJson != null) {
                for (i in 0 until presetsJson.length()) {
                    presetsJson.optJSONObject(i)?.let(::add)
                }
            }
        }

        val playlists = parsePlaylistsArray(playlistsJson)

        val playHistory = buildList {
            if (historyJson != null) {
                for (i in 0 until historyJson.length()) {
                    PlayHistoryEntry.fromJson(historyJson.optJSONObject(i))?.let(::add)
                }
            }
        }

        val monthlyHistory = if (monthlyObj != null) {
            PlayHistoryStore.parseMonthlyJson(monthlyObj.toString()) ?: MonthlyHistorySnapshot()
        } else {
            MonthlyHistorySnapshot()
        }

        val lyrics = buildList {
            if (lyricsJson != null) {
                for (i in 0 until lyricsJson.length()) {
                    val obj = lyricsJson.optJSONObject(i) ?: continue
                    val key = obj.optString("trackKey", "").trim()
                    val synced = obj.optString("syncedLyrics", "").trim()
                    val plain = obj.optString("plainLyrics", "").trim()
                    if (key.isEmpty() || (synced.isEmpty() && plain.isEmpty())) continue
                    if (obj.optInt("version", 0) != LyricsStore.SCHEMA_VERSION) continue
                    add(obj)
                }
            }
        }

        val savedRadios = buildList {
            if (radiosJson != null) {
                for (i in 0 until radiosJson.length()) {
                    SavedRadioQueue.fromJson(radiosJson.optJSONObject(i))?.let(::add)
                }
            }
        }

        return ParsedBackup(
            format = format,
            schemaVersion = schemaVersion,
            exportedAtMs = root.optLong("exportedAtMs", 0L).coerceAtLeast(0L),
            appVersion = root.optString("appVersion", "").trim().take(40),
            catalogTracks = catalogTracks,
            customPresets = customPresets,
            playlists = playlists,
            playHistory = playHistory,
            monthlyHistory = monthlyHistory,
            lyrics = lyrics,
            lyricsSettings = sanitizeLyricsSettings(root.optJSONObject("lyricsSettings")),
            savedRadios = savedRadios,
            studioPreferences = sanitizeStudioPreferences(root.optJSONObject("studioPreferences")),
        ) to null
    }

    private fun parsePlaylistsArray(arr: JSONArray?): List<UserPlaylist> {
        if (arr == null) return emptyList()
        val out = mutableListOf<UserPlaylist>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isEmpty()) continue
            val isFav = id == PlaylistCollectionStore.FAVORITES_ID
            val name = PlaylistCollectionStore.sanitizeName(obj.optString("name", "")).ifEmpty {
                if (isFav) PlaylistCollectionStore.FAVORITES_DEFAULT_NAME else ""
            }
            if (name.isEmpty()) continue
            val color = PlaylistCollectionStore.sanitizeColor(
                obj.optString("color", ""),
                if (isFav) PlaylistCollectionStore.FAVORITES_DEFAULT_COLOR else PlaylistCollectionStore.DEFAULT_COLOR,
            )
            val coverTrackId = obj.optString("coverTrackId", "").trim()
            val effect = PlaylistCollectionStore.parseEffect(obj.optJSONObject("effect"))
            val tracksJson = obj.optJSONArray("trackIds")
            val trackIds = buildList {
                if (tracksJson != null) {
                    for (j in 0 until tracksJson.length()) {
                        val tid = tracksJson.optString(j, "").trim()
                        if (tid.isNotEmpty() && tid !in this) add(tid)
                    }
                }
            }
            out.add(
                UserPlaylist(
                    id = id,
                    name = name,
                    color = color,
                    coverTrackId = coverTrackId,
                    effect = effect,
                    trackIds = trackIds,
                    createdAtMs = obj.optLong("createdAtMs", 0L).coerceAtLeast(0L),
                    updatedAtMs = obj.optLong("updatedAtMs", 0L).coerceAtLeast(0L),
                ),
            )
        }
        return out
    }

    private fun parseJsonObjectArray(raw: String, maxItems: Int): List<JSONObject> {
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until minOf(arr.length(), maxItems)) {
            arr.optJSONObject(i)?.let(out::add)
        }
        return out
    }

    companion object {
        const val FORMAT_ID = "slowcore-studio-backup"
        const val SCHEMA_VERSION = 1
        const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
        const val MAX_PLAYLISTS = 200
        const val MAX_PRESETS = 200
        const val MAX_LYRICS = LyricsStore.MAX_BACKUP_RECORDS
        const val MAX_MONTHLY_BUCKETS = 20_000
        const val MAX_RADIOS = 100
        const val MAX_CATALOG_TRACKS = 5_000

        fun parseRestoreMode(raw: String?): BackupRestoreMode? =
            when (raw?.trim()?.lowercase()) {
                "merge" -> BackupRestoreMode.MERGE
                "replace" -> BackupRestoreMode.REPLACE
                else -> null
            }

        private fun remapId(rawId: String, idMap: Map<String, String>): String =
            idMap[rawId] ?: rawId

        private fun remapLyricsTrackKey(trackKey: String, idMap: Map<String, String>): String {
            if (!trackKey.startsWith("track:")) return trackKey
            val oldId = trackKey.removePrefix("track:")
            val mappedId = idMap[oldId] ?: return trackKey
            return "track:$mappedId"
        }

        private fun normalizeComparisonText(raw: String): String {
            if (raw.isBlank()) return ""
            val ascii = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            return ascii.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
        }

        fun sanitizeLyricsSettings(obj: JSONObject?): JSONObject? {
            if (obj == null) return null
            val autoFetch = obj.optBoolean("autoFetchOnDownload", false)
            val baseUrl = LyricsOnlineFetcher.sanitizeBaseUrl(obj.optString("providerBaseUrl", ""))
            return JSONObject().apply {
                put("autoFetchOnDownload", autoFetch)
                put("providerBaseUrl", baseUrl)
            }
        }

        fun sanitizeStudioPreferences(obj: JSONObject?): JSONObject? {
            if (obj == null) return null
            val loudnessNorm = obj.optBoolean("loudnessNormEnabled", true)
            val xfadeObj = obj.optJSONObject("crossfade")
            val xfadeEnabled = xfadeObj?.optBoolean("enabled", false) ?: false
            val xfadeSeconds = (xfadeObj?.optInt("durationSeconds", 4) ?: 4).coerceIn(2, 12)
            return JSONObject().apply {
                put("loudnessNormEnabled", loudnessNorm)
                put(
                    "crossfade",
                    JSONObject().apply {
                        put("enabled", xfadeEnabled)
                        put("durationSeconds", xfadeSeconds)
                    },
                )
            }
        }
    }
}
