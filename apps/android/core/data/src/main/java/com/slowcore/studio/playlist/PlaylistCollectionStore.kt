package com.slowcore.studio.playlist

import com.slowcore.studio.EffectState
import com.slowcore.studio.audiofx.AmbienceMixRules
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class PlaylistEffect(
    val presetId: String,
    val ambiences: List<String> = emptyList(),
    val customPresetId: String = "",
)

data class UserPlaylist(
    val id: String,
    val name: String,
    val color: String = PlaylistCollectionStore.DEFAULT_COLOR,
    val coverTrackId: String = "",
    val effect: PlaylistEffect? = null,
    val trackIds: List<String> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
) {
    val isFavorites: Boolean
        get() = id == PlaylistCollectionStore.FAVORITES_ID
}

/**
 * Fase 12 (Etapa 12.1): guarda várias playlists em `playlists.json` (só referências de faixas,
 * nunca duplica o áudio). Protegido por escrita atômica + cópia `.bak` via [SafeJsonFile].
 */
class PlaylistCollectionStore(
    private val rootDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    init {
        rootDir.mkdirs()
    }

    private val indexFile: File
        get() = File(rootDir, INDEX_FILE_NAME)

    private val safeFile: SafeJsonFile
        get() = SafeJsonFile(indexFile)

    @Synchronized
    fun list(): List<UserPlaylist> = ensureFavorites(readPlaylistsInternal())

    @Synchronized
    fun findById(id: String): UserPlaylist? = list().firstOrNull { it.id == id }

    @Synchronized
    fun save(
        id: String?,
        name: String,
        color: String = DEFAULT_COLOR,
        coverTrackId: String = "",
        effect: PlaylistEffect? = null,
    ): UserPlaylist? {
        val current = ensureFavorites(readPlaylistsInternal()).toMutableList()
        val now = clock()
        val requestedId = id?.trim().orEmpty()
        val cleanCover = coverTrackId.trim()
        val cleanEffect = sanitizeEffect(effect)

        if (requestedId == FAVORITES_ID) {
            val idx = current.indexOfFirst { it.id == FAVORITES_ID }
            val existing = current[idx]
            val cleanName = sanitizeName(name).ifEmpty { FAVORITES_DEFAULT_NAME }
            val cleanColor = sanitizeColor(color, FAVORITES_DEFAULT_COLOR)
            val updated = existing.copy(
                name = cleanName,
                color = cleanColor,
                coverTrackId = cleanCover,
                effect = cleanEffect,
                updatedAtMs = now,
            )
            current[idx] = updated
            writePlaylistsInternal(current)
            return updated
        }

        val cleanName = sanitizeName(name)
        if (cleanName.isEmpty()) return null
        val cleanColor = sanitizeColor(color, DEFAULT_COLOR)

        val existingIdx = if (requestedId.isNotEmpty()) {
            current.indexOfFirst { it.id == requestedId }
        } else {
            -1
        }
        val saved = if (existingIdx >= 0) {
            val existing = current[existingIdx]
            existing.copy(
                name = cleanName,
                color = cleanColor,
                coverTrackId = cleanCover,
                effect = cleanEffect,
                updatedAtMs = now,
            ).also { current[existingIdx] = it }
        } else {
            val newId = requestedId.ifEmpty { "pl-${UUID.randomUUID()}" }
            UserPlaylist(
                id = newId,
                name = cleanName,
                color = cleanColor,
                coverTrackId = cleanCover,
                effect = cleanEffect,
                trackIds = emptyList(),
                createdAtMs = now,
                updatedAtMs = now,
            ).also { current.add(it) }
        }
        writePlaylistsInternal(current)
        return saved
    }

    @Synchronized
    fun delete(playlistId: String): Boolean {
        if (playlistId == FAVORITES_ID) return false
        val current = ensureFavorites(readPlaylistsInternal()).toMutableList()
        val idx = current.indexOfFirst { it.id == playlistId }
        if (idx < 0) return false
        current.removeAt(idx)
        writePlaylistsInternal(current)
        return true
    }

    @Synchronized
    fun replaceAll(playlists: List<UserPlaylist>): List<UserPlaylist> {
        val sanitized = mutableListOf<UserPlaylist>()
        val seenIds = HashSet<String>()
        for (raw in playlists) {
            val cleanId = raw.id.trim().take(80)
            if (cleanId.isEmpty() || !seenIds.add(cleanId)) continue
            val isFav = cleanId == FAVORITES_ID
            val cleanName = sanitizeName(raw.name).ifEmpty {
                if (isFav) FAVORITES_DEFAULT_NAME else ""
            }
            if (cleanName.isEmpty()) continue
            val fallbackColor = if (isFav) FAVORITES_DEFAULT_COLOR else DEFAULT_COLOR
            sanitized.add(
                UserPlaylist(
                    id = cleanId,
                    name = cleanName,
                    color = sanitizeColor(raw.color, fallbackColor),
                    coverTrackId = raw.coverTrackId.trim(),
                    effect = sanitizeEffect(raw.effect),
                    trackIds = raw.trackIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                    createdAtMs = raw.createdAtMs.coerceAtLeast(0L),
                    updatedAtMs = raw.updatedAtMs.coerceAtLeast(0L),
                ),
            )
        }
        val finalList = ensureFavorites(sanitized)
        writePlaylistsInternal(finalList)
        return finalList
    }

    @Synchronized
    fun setTracks(playlistId: String, trackIds: List<String>): UserPlaylist? {
        val current = ensureFavorites(readPlaylistsInternal()).toMutableList()
        val idx = current.indexOfFirst { it.id == playlistId }
        if (idx < 0) return null
        val cleanIds = trackIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val updated = current[idx].copy(
            trackIds = cleanIds,
            updatedAtMs = clock(),
        )
        current[idx] = updated
        writePlaylistsInternal(current)
        return updated
    }

    @Synchronized
    fun addTrack(playlistId: String, trackId: String): UserPlaylist? {
        val cleanTrack = trackId.trim()
        if (cleanTrack.isEmpty()) return null
        val existing = findById(playlistId) ?: return null
        if (cleanTrack in existing.trackIds) return existing
        return setTracks(playlistId, existing.trackIds + cleanTrack)
    }

    @Synchronized
    fun removeTrack(playlistId: String, trackId: String): UserPlaylist? {
        val cleanTrack = trackId.trim()
        if (cleanTrack.isEmpty()) return null
        val existing = findById(playlistId) ?: return null
        if (cleanTrack !in existing.trackIds) return existing
        return setTracks(playlistId, existing.trackIds.filter { it != cleanTrack })
    }

    @Synchronized
    fun toggleFavorite(trackId: String): Boolean {
        val cleanTrack = trackId.trim()
        if (cleanTrack.isEmpty()) return false
        val favorites = findById(FAVORITES_ID) ?: return false
        return if (cleanTrack in favorites.trackIds) {
            setTracks(FAVORITES_ID, favorites.trackIds.filter { it != cleanTrack })
            false
        } else {
            setTracks(FAVORITES_ID, favorites.trackIds + cleanTrack)
            true
        }
    }

    /** Atualiza em quais playlists a faixa está (usado na janela pós-download sem duplicar o áudio). */
    @Synchronized
    fun setTrackMembership(trackId: String, selectedPlaylistIds: Set<String>): Boolean {
        val cleanTrack = trackId.trim()
        if (cleanTrack.isEmpty()) return false
        val current = ensureFavorites(readPlaylistsInternal())
        val now = clock()
        var changed = false
        val next = current.map { playlist ->
            val shouldContain = playlist.id in selectedPlaylistIds
            val currentlyContains = cleanTrack in playlist.trackIds
            when {
                shouldContain && !currentlyContains -> {
                    changed = true
                    playlist.copy(
                        trackIds = playlist.trackIds + cleanTrack,
                        updatedAtMs = now,
                    )
                }
                !shouldContain && currentlyContains -> {
                    changed = true
                    playlist.copy(
                        trackIds = playlist.trackIds.filter { it != cleanTrack },
                        updatedAtMs = now,
                    )
                }
                else -> playlist
            }
        }
        if (changed) {
            writePlaylistsInternal(next)
        }
        return changed
    }

    @Synchronized
    fun removeTrackFromAll(trackId: String): Boolean {
        val cleanTrack = trackId.trim()
        if (cleanTrack.isEmpty()) return false
        val current = ensureFavorites(readPlaylistsInternal())
        val now = clock()
        var changed = false
        val next = current.map { playlist ->
            val hasTrack = cleanTrack in playlist.trackIds
            val hasCover = playlist.coverTrackId == cleanTrack
            if (!hasTrack && !hasCover) {
                playlist
            } else {
                changed = true
                playlist.copy(
                    trackIds = if (hasTrack) playlist.trackIds.filter { it != cleanTrack } else playlist.trackIds,
                    coverTrackId = if (hasCover) "" else playlist.coverTrackId,
                    updatedAtMs = now,
                )
            }
        }
        if (changed) {
            writePlaylistsInternal(next)
        }
        return changed
    }

    @Synchronized
    fun pruneMissingTracks(existingTrackIds: Set<String>): Boolean {
        val current = ensureFavorites(readPlaylistsInternal())
        val now = clock()
        var changed = false
        val next = current.map { playlist ->
            val keptTracks = playlist.trackIds.filter { it in existingTrackIds }
            val clearCover = playlist.coverTrackId.isNotEmpty() && playlist.coverTrackId !in existingTrackIds
            if (keptTracks.size == playlist.trackIds.size && !clearCover) {
                playlist
            } else {
                changed = true
                playlist.copy(
                    trackIds = keptTracks,
                    coverTrackId = if (clearCover) "" else playlist.coverTrackId,
                    updatedAtMs = now,
                )
            }
        }
        if (changed) {
            writePlaylistsInternal(next)
        }
        return changed
    }

    @Synchronized
    fun toJsonArrayString(): String {
        val array = JSONArray()
        for (playlist in list()) {
            array.put(playlistToJson(playlist))
        }
        return array.toString()
    }

    /** Recebe JSON da ponte WebView para criar ou editar uma playlist. */
    @Synchronized
    fun saveFromJson(payloadJson: String): UserPlaylist? {
        val obj = try {
            JSONObject(payloadJson)
        } catch (_: Exception) {
            return null
        }
        val rawId = if (obj.isNull("id")) null else obj.optString("id", "").trim().ifEmpty { null }
        val name = if (obj.isNull("name")) "" else obj.optString("name", "")
        val color = if (obj.isNull("color")) DEFAULT_COLOR else obj.optString("color", DEFAULT_COLOR)
        val coverTrackId = if (obj.isNull("coverTrackId")) "" else obj.optString("coverTrackId", "")
        val effect = parseEffect(obj.optJSONObject("effect"))
        return save(
            id = rawId,
            name = name,
            color = color,
            coverTrackId = coverTrackId,
            effect = effect,
        )
    }

    /** Recebe um array JSON de IDs de faixas e atualiza a ordem da playlist. */
    @Synchronized
    fun setTracksFromJson(playlistId: String, trackIdsJson: String): UserPlaylist? {
        val array = SafeJsonFile.parseJsonArrayOrNull(trackIdsJson) ?: return null
        val ids = buildList {
            for (i in 0 until array.length()) {
                val trackId = array.optString(i, "").trim()
                if (trackId.isNotEmpty()) {
                    add(trackId)
                }
            }
        }
        return setTracks(playlistId, ids)
    }

    private fun ensureFavorites(playlists: List<UserPlaylist>): List<UserPlaylist> {
        val fav = playlists.firstOrNull { it.id == FAVORITES_ID }
        val others = playlists.filter { it.id != FAVORITES_ID }
        val resolvedFav = fav ?: UserPlaylist(
            id = FAVORITES_ID,
            name = FAVORITES_DEFAULT_NAME,
            color = FAVORITES_DEFAULT_COLOR,
        )
        return listOf(resolvedFav) + others
    }

    private fun readPlaylistsInternal(): List<UserPlaylist> {
        val parsed = safeFile.readOrDefault(emptyList()) { raw ->
            SafeJsonFile.parseJsonArrayItems(raw, ::parsePlaylist)
        }
        val items = mutableListOf<UserPlaylist>()
        val seenIds = mutableSetOf<String>()
        for (playlist in parsed) {
            if (seenIds.add(playlist.id)) {
                items.add(playlist)
            }
        }
        return items
    }

    private fun writePlaylistsInternal(playlists: List<UserPlaylist>) {
        rootDir.mkdirs()
        safeFile.writeJsonArrayAtomically(playlists.map(::playlistToJson))
    }

    private fun parsePlaylist(obj: JSONObject): UserPlaylist? {
        val id = obj.optString("id", "").trim()
        if (id.isEmpty()) return null
        val fallbackName = if (id == FAVORITES_ID) FAVORITES_DEFAULT_NAME else ""
        val fallbackColor = if (id == FAVORITES_ID) FAVORITES_DEFAULT_COLOR else DEFAULT_COLOR
        val name = sanitizeName(obj.optString("name", "")).ifEmpty { fallbackName }
        if (name.isEmpty()) return null
        val color = sanitizeColor(obj.optString("color", ""), fallbackColor)
        val coverTrackId = obj.optString("coverTrackId", "").trim()
        val effect = parseEffect(obj.optJSONObject("effect"))
        val tracksJson = obj.optJSONArray("trackIds")
        val trackIds = if (tracksJson == null) {
            emptyList()
        } else {
            buildList {
                for (i in 0 until tracksJson.length()) {
                    val trackId = tracksJson.optString(i, "").trim()
                    if (trackId.isNotEmpty() && trackId !in this) {
                        add(trackId)
                    }
                }
            }
        }
        return UserPlaylist(
            id = id,
            name = name,
            color = color,
            coverTrackId = coverTrackId,
            effect = effect,
            trackIds = trackIds,
            createdAtMs = obj.optLong("createdAtMs", 0L).coerceAtLeast(0L),
            updatedAtMs = obj.optLong("updatedAtMs", 0L).coerceAtLeast(0L),
        )
    }

    private fun playlistToJson(playlist: UserPlaylist): JSONObject =
        JSONObject().apply {
            put("id", playlist.id)
            put("name", playlist.name)
            put("color", playlist.color)
            put("coverTrackId", playlist.coverTrackId)
            put("isFavorites", playlist.isFavorites)
            if (playlist.effect != null) {
                put("effect", effectToJson(playlist.effect))
            } else {
                put("effect", JSONObject.NULL)
            }
            put("trackIds", JSONArray(playlist.trackIds))
            put("createdAtMs", playlist.createdAtMs)
            put("updatedAtMs", playlist.updatedAtMs)
        }

    companion object {
        const val INDEX_FILE_NAME = "playlists.json"
        const val FAVORITES_ID = "favorites"
        const val FAVORITES_DEFAULT_NAME = "Favoritas"
        const val DEFAULT_COLOR = "#8B5CF6"
        const val FAVORITES_DEFAULT_COLOR = "#EC4899"
        const val MAX_NAME_LENGTH = 60

        val PALETTE_COLORS: List<String> = listOf(
            "#8B5CF6",
            "#06B6D4",
            "#10B981",
            "#F59E0B",
            "#EC4899",
            "#3B82F6",
            "#EF4444",
            "#6366F1",
        )

        private val SPEED_PRESET_IDS: Set<String> = setOf(
            "slowed-reverb",
            "super-slowed",
            "ultra-slowed",
            "daycore",
            "nightcore",
            "sped-up",
        )

        private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")
        private val WHITESPACE_REGEX = Regex("\\s+")

        fun sanitizeName(raw: String): String =
            raw.trim().replace(WHITESPACE_REGEX, " ").take(MAX_NAME_LENGTH).trim()

        fun sanitizeColor(raw: String?, fallback: String = DEFAULT_COLOR): String {
            val clean = raw?.trim().orEmpty()
            return if (HEX_COLOR_REGEX.matches(clean)) clean.uppercase() else fallback
        }

        fun sanitizeEffect(effect: PlaylistEffect?): PlaylistEffect? {
            if (effect == null) return null
            val presetId = effect.presetId.trim()
            if (presetId == "custom") {
                val customId = effect.customPresetId.trim().take(80)
                if (customId.isEmpty()) return null
                return PlaylistEffect(
                    presetId = "custom",
                    ambiences = sanitizeAmbiences(effect.ambiences),
                    customPresetId = customId,
                )
            }
            if (!EffectState.isOfficialPresetId(presetId)) return null
            // "normal" com ambientes = só os ambientes, sem velocidade
            val ambiences = if (presetId in SPEED_PRESET_IDS || presetId == "normal") {
                sanitizeAmbiences(effect.ambiences)
            } else {
                emptyList()
            }
            return PlaylistEffect(
                presetId = presetId,
                ambiences = ambiences,
                customPresetId = "",
            )
        }

        private fun sanitizeAmbiences(raw: List<String>): List<String> {
            val valid = raw.map { it.trim() }.filter { AmbienceMixRules.isAmbience(it) }.distinct()
            if (valid.isEmpty()) return emptyList()
            val first = valid.first()
            val second = valid.drop(1).firstOrNull { candidate ->
                AmbienceMixRules.canCombine(first, candidate) { it }.ok
            } ?: return listOf(first)
            return AmbienceMixRules.order(first, second).toList()
        }

        fun parseEffect(obj: JSONObject?): PlaylistEffect? {
            if (obj == null) return null
            val presetId = obj.optString("presetId", "").trim()
            if (presetId.isEmpty()) return null
            val customPresetId = obj.optString("customPresetId", "").trim()
            val arr = obj.optJSONArray("ambiences")
            val ambiences = if (arr == null) {
                emptyList()
            } else {
                buildList {
                    for (i in 0 until arr.length()) {
                        add(arr.optString(i, ""))
                    }
                }
            }
            return sanitizeEffect(
                PlaylistEffect(
                    presetId = presetId,
                    ambiences = ambiences,
                    customPresetId = customPresetId,
                ),
            )
        }

        fun effectToJson(effect: PlaylistEffect): JSONObject =
            JSONObject().apply {
                put("presetId", effect.presetId)
                put("ambiences", JSONArray(effect.ambiences))
                if (effect.customPresetId.isNotEmpty()) {
                    put("customPresetId", effect.customPresetId)
                }
            }
    }
}
