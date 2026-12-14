package com.slowcore.studio.playlist

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object PersonalPlaylistManager {

    private const val PLAYLIST_DIR_NAME = "personal_playlist"
    private const val PREFS_NAME = "slowcore_playlist_prefs"
    private const val PREF_USE_YOUTUBE_ACCOUNT = "use_youtube_account"
    private const val PREF_AUTO_FETCH_LYRICS_ON_DOWNLOAD = "auto_fetch_lyrics_on_download"
    private const val PREF_LYRICS_PROVIDER_URL = "lyrics_provider_url"
    private const val OPUS_FIRST_FORMAT_SELECTOR =
        "bestaudio[acodec=opus][abr>=200]/bestaudio[abr>=200]/bestaudio[acodec=opus]/bestaudio[ext=webm]/bestaudio[ext=m4a][abr>=128]/bestaudio/best"

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "slowcore-playlist-dl").apply { isDaemon = true }
    }
    private val releasesWorker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "slowcore-channel-rss").apply { isDaemon = true }
    }
    private val lyricsWorker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "slowcore-lyrics-fetch").apply { isDaemon = true }
    }
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val engineLock = Any()
    private val cancelRequested = AtomicBoolean(false)
    private val releasesRefreshing = AtomicBoolean(false)
    private val attemptedBackfillVideoIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var engineInitialized = false

    @Volatile
    private var activeProcessId: String? = null

    @Volatile
    private var currentState = DownloadProgressState()

    @Volatile
    private var cachedStore: PersonalPlaylistStore? = null

    @Volatile
    private var cachedCollectionStore: PlaylistCollectionStore? = null

    @Volatile
    private var cachedHistoryStore: PlayHistoryStore? = null

    @Volatile
    private var cachedReleasesStore: ChannelReleasesStore? = null

    @Volatile
    private var cachedSavedRadioStore: SavedRadioStore? = null

    @Volatile
    private var cachedResumeStore: PlaybackResumeStore? = null

    @Volatile
    private var cachedLyricsStore: LyricsStore? = null

    fun playlistDir(context: Context): File {
        return File(context.applicationContext.filesDir, PLAYLIST_DIR_NAME).apply {
            mkdirs()
        }
    }

    fun getStore(context: Context): PersonalPlaylistStore {
        return cachedStore ?: synchronized(this) {
            cachedStore ?: PersonalPlaylistStore(playlistDir(context)).also {
                it.cleanupStaleTempDirs()
                cachedStore = it
            }
        }
    }

    fun getCollectionStore(context: Context): PlaylistCollectionStore {
        return cachedCollectionStore ?: synchronized(this) {
            cachedCollectionStore ?: PlaylistCollectionStore(playlistDir(context)).also {
                cachedCollectionStore = it
            }
        }
    }

    fun getHistoryStore(context: Context): PlayHistoryStore {
        return cachedHistoryStore ?: synchronized(this) {
            cachedHistoryStore ?: PlayHistoryStore(playlistDir(context)).also {
                cachedHistoryStore = it
            }
        }
    }

    fun getReleasesStore(context: Context): ChannelReleasesStore {
        return cachedReleasesStore ?: synchronized(this) {
            cachedReleasesStore ?: ChannelReleasesStore(playlistDir(context)).also {
                cachedReleasesStore = it
            }
        }
    }

    fun getSavedRadioStore(context: Context): SavedRadioStore {
        return cachedSavedRadioStore ?: synchronized(this) {
            cachedSavedRadioStore ?: SavedRadioStore(playlistDir(context)).also {
                cachedSavedRadioStore = it
            }
        }
    }

    fun getResumeStore(context: Context): PlaybackResumeStore {
        return cachedResumeStore ?: synchronized(this) {
            cachedResumeStore ?: PlaybackResumeStore(playlistDir(context)).also {
                cachedResumeStore = it
            }
        }
    }

    fun getLyricsStore(context: Context): LyricsStore {
        return cachedLyricsStore ?: synchronized(this) {
            cachedLyricsStore ?: LyricsStore(playlistDir(context)).also {
                cachedLyricsStore = it
            }
        }
    }

    fun loadPlaybackResumeJson(context: Context): String {
        return getResumeStore(context).loadRawJson()
    }

    fun savePlaybackResumeJson(context: Context, rawJson: String): Boolean {
        return getResumeStore(context).saveRawJson(rawJson)
    }

    fun clearPlaybackResume(context: Context): Boolean {
        return getResumeStore(context).clear()
    }

    /** Fase 12: avisa as páginas quando as playlists mudam (criar, editar, reordenar). */
    fun notifyCollectionsChanged() {
        notifyListeners()
    }

    /** Fase 12: excluir do aparelho apaga o áudio e tira a referência de todas as playlists. */
    fun removeTrackFromDevice(context: Context, trackId: String): Boolean {
        val removedTrack = getStore(context).remove(trackId)
        val removedFromCollections = getCollectionStore(context).removeTrackFromAll(trackId)
        val removedFromHistory = getHistoryStore(context).removeTrack(trackId)
        getLyricsStore(context).delete(trackId)
        if (removedTrack || removedFromCollections || removedFromHistory) {
            notifyListeners()
        }
        return removedTrack
    }

    /** Etapa 13.2: registra 1 reprodução local quando a faixa passa do limite mínimo (só no aparelho). */
    fun recordTrackPlay(context: Context, trackId: String): PlayHistoryEntry? {
        val cleanId = trackId.trim()
        if (cleanId.isEmpty()) return null
        val store = getStore(context)
        if (store.findById(cleanId) == null) return null
        val entry = getHistoryStore(context).recordPlay(cleanId) ?: return null
        notifyListeners()
        return entry
    }

    fun getPlayHistoryJson(context: Context): String {
        val store = getStore(context)
        val historyStore = getHistoryStore(context)
        val validIds = store.list().mapTo(HashSet()) { it.id }
        historyStore.pruneMissingTracks(validIds)
        val array = org.json.JSONArray()
        for (entry in historyStore.list()) {
            array.put(entry.toJson())
        }
        return array.toString()
    }

    fun getListenAgainJson(context: Context, nowMs: Long = System.currentTimeMillis()): String {
        val store = getStore(context)
        val historyStore = getHistoryStore(context)
        val tracks = store.list()
        val validIds = tracks.mapTo(HashSet()) { it.id }
        historyStore.pruneMissingTracks(validIds)
        val historyCount = historyStore.list().size
        val selected = historyStore.listenAgain(tracks = tracks, nowMsOverride = nowMs)
        val tracksJson = org.json.JSONArray()
        for (item in selected) {
            tracksJson.put(
                JSONObject().apply {
                    put("track", store.trackToJson(item.track))
                    put("playCount", item.playCount)
                    put("lastPlayedAtMs", item.lastPlayedAtMs)
                    put("neverPlayed", item.neverPlayed)
                },
            )
        }
        return JSONObject().apply {
            put("updatedAtMs", nowMs)
            put("staleDays", PlayHistoryStore.DEFAULT_STALE_DAYS)
            put("totalHistoryCount", historyCount)
            put("tracks", tracksJson)
        }.toString()
    }

    fun clearPlayHistory(context: Context) {
        getHistoryStore(context).clear()
        notifyListeners()
    }

    /** Etapa 14.6: registra segundos ouvidos e efeito usado para a Retrospectiva do mês. */
    fun recordListeningSession(context: Context, payloadJson: String): Boolean {
        val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return false
        val trackId = obj.optString("trackId", "").trim()
        if (trackId.isEmpty()) return false
        val tracked = getStore(context).findById(trackId)
        val title = obj.optString("title", "").trim().ifEmpty { tracked?.title.orEmpty() }
        val author = obj.optString("author", "").trim().ifEmpty { tracked?.author.orEmpty() }
        val effectId = obj.optString("effectId", "").trim()
        val effectLabel = obj.optString("effectLabel", "").trim()
        val listenedSeconds = obj.optInt("listenedSeconds", 0).coerceIn(0, PlayHistoryStore.MAX_SINGLE_FLUSH_SECONDS)
        val incrementPlayCount = obj.optBoolean("incrementPlayCount", false)

        val historyStore = getHistoryStore(context)
        val hadNoMonthlyData = historyStore.monthlySnapshot().buckets.isEmpty()
        val bucket =
            historyStore.recordListening(
                trackId = trackId,
                trackTitle = title,
                trackAuthor = author,
                effectId = effectId,
                effectLabel = effectLabel,
                listenedSeconds = listenedSeconds,
                incrementPlayCount = incrementPlayCount,
            ) ?: return false

        if (incrementPlayCount || hadNoMonthlyData) {
            notifyListeners()
        }
        return bucket.listenedSeconds >= 0L
    }

    fun getMonthlyHistoryJson(context: Context): String {
        return getHistoryStore(context).monthlySnapshotJson()
    }

    /** Etapa 13.3: verifica se há rede antes de tentar ler RSS dos canais. */
    fun hasInternetConnection(context: Context): Boolean {
        return runCatching {
            val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    /**
     * Etapa 13.3: lê o RSS dos canais do YouTube ao abrir a aba (máximo a cada 12 h, só com internet).
     * Completa o `channelId` de no máximo 1 faixa antiga por ciclo sem baixar áudio de novo.
     */
    fun refreshChannelReleasesIfDue(context: Context, force: Boolean = false): Boolean {
        val appContext = context.applicationContext
        if (!hasInternetConnection(appContext)) return false
        val releasesStore = getReleasesStore(appContext)
        if (!force && !releasesStore.shouldRefresh()) return false
        if (!releasesRefreshing.compareAndSet(false, true)) return false

        notifyListeners()
        releasesWorker.execute {
            try {
                val store = getStore(appContext)
                val historyByTrack = getHistoryStore(appContext).list().associateBy { it.trackId }

                // Completa 1 música antiga sem baixar o áudio novamente
                val candidateToBackfill = store.list().firstOrNull {
                    it.videoId.isNotEmpty() &&
                        it.channelId.isEmpty() &&
                        it.videoId !in attemptedBackfillVideoIds
                }
                if (candidateToBackfill != null) {
                    attemptedBackfillVideoIds.add(candidateToBackfill.videoId)
                    val watchHtml = fetchTextUrl(
                        "https://m.youtube.com/watch?v=${candidateToBackfill.videoId}",
                        maxBytes = 1536 * 1024,
                    )
                    val foundChannelId = YouTubeRssReleases.extractChannelIdFromWatchHtml(watchHtml)
                    if (!foundChannelId.isNullOrEmpty()) {
                        store.updateChannelId(candidateToBackfill.id, foundChannelId)
                    }
                }

                val updatedTracks = store.list()
                val downloadedVideoIds = updatedTracks
                    .mapNotNull { it.videoId.trim().takeIf { vid -> vid.isNotEmpty() } }
                    .toSet()

                val prioritizedChannelIds = updatedTracks
                    .asSequence()
                    .filter { it.channelId.isNotEmpty() }
                    .sortedWith(
                        compareByDescending<PersonalPlaylistTrack> { historyByTrack[it.id]?.playCount ?: 0 }
                            .thenByDescending { it.addedAtMs },
                    )
                    .map { it.channelId }
                    .distinct()
                    .take(ChannelReleasesStore.MAX_CHANNELS_PER_REFRESH)
                    .toList()

                if (prioritizedChannelIds.isEmpty()) {
                    releasesStore.saveRefreshResult(
                        rawItems = emptyList(),
                        downloadedVideoIds = downloadedVideoIds,
                        channelCount = 0,
                        keepExistingOnEmpty = false,
                    )
                    return@execute
                }

                val collected = mutableListOf<ChannelReleaseItem>()
                var fetchedOkCount = 0
                for (channelId in prioritizedChannelIds) {
                    val feedUrl = YouTubeRssReleases.feedUrlForChannel(channelId) ?: continue
                    val xml = fetchTextUrl(feedUrl, maxBytes = 512 * 1024)
                    if (xml != null) {
                        fetchedOkCount++
                        collected.addAll(YouTubeRssReleases.parseRssXml(xml, fallbackChannelId = channelId))
                    }
                }

                releasesStore.saveRefreshResult(
                    rawItems = collected,
                    downloadedVideoIds = downloadedVideoIds,
                    channelCount = prioritizedChannelIds.size,
                    keepExistingOnEmpty = fetchedOkCount == 0,
                )
            } finally {
                releasesRefreshing.set(false)
                notifyListeners()
            }
        }
        return true
    }

    fun getChannelReleasesJson(context: Context): String {
        val store = getStore(context)
        val releasesStore = getReleasesStore(context)
        val downloadedVideoIds = store.list()
            .mapNotNull { it.videoId.trim().takeIf { vid -> vid.isNotEmpty() } }
            .toSet()
        val snapshot = releasesStore.pruneDownloaded(downloadedVideoIds)
        val itemsJson = JSONArray()
        for (item in snapshot.items) {
            itemsJson.put(item.toJson())
        }
        return JSONObject().apply {
            put("updatedAtMs", snapshot.updatedAtMs)
            put("refreshIntervalHours", ChannelReleasesStore.REFRESH_INTERVAL_HOURS)
            put("channelCount", snapshot.channelCount)
            put("refreshing", releasesRefreshing.get())
            put("items", itemsJson)
        }.toString()
    }

    /** Etapa 13.4 (Plano B): guarda a fila de rádio aberta no YouTube Music para consultar sem internet. */
    fun saveRadioQueueJson(context: Context, payloadJson: String): SavedRadioQueue? {
        val saved = getSavedRadioStore(context).saveFromJson(payloadJson) ?: return null
        notifyListeners()
        return saved
    }

    fun getSavedRadiosJson(context: Context): String {
        val downloadedVideoIds = getStore(context).list()
            .mapNotNull { it.videoId.trim().takeIf { vid -> vid.isNotEmpty() } }
            .toSet()
        return getSavedRadioStore(context).toJsonArrayString(downloadedVideoIds)
    }

    fun removeSavedRadio(context: Context, radioId: String): Boolean {
        val removed = getSavedRadioStore(context).remove(radioId)
        if (removed) {
            notifyListeners()
        }
        return removed
    }

    private fun fetchTextUrl(urlString: String, maxBytes: Int): String? {
        return runCatching {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 7000
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36",
                )
                setRequestProperty("Cookie", "CONSENT=YES+cb.20210328-17-p0.en+FX+634")
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (total < maxBytes) {
                        val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        total += read
                    }
                    String(out.toByteArray(), Charsets.UTF_8)
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun getState(): DownloadProgressState = currentState

    fun isVideoInPlaylist(context: Context, rawUrl: String): Boolean {
        val valid = YouTubeUrlValidator.validate(rawUrl) as? YouTubeValidationResult.Valid
            ?: return false
        return getStore(context).findByVideoId(valid.videoId) != null
    }

    /** Resolve uma faixa já baixada pelo ID interno ou pelo link do YouTube/YT Music. */
    fun resolveDownloadedTrack(context: Context, trackRef: String): PersonalPlaylistTrack? {
        val clean = trackRef.trim()
        if (clean.isEmpty()) return null
        val store = getStore(context)
        store.findById(clean)?.let { return it }
        val valid = YouTubeUrlValidator.validate(clean) as? YouTubeValidationResult.Valid
            ?: return null
        return store.findByVideoId(valid.videoId)
    }

    /** Etapa 12.6: copia músicas selecionadas no aparelho (SAF) sem permissão nem varredura. */
    fun importDeviceAudioFiles(
        context: Context,
        uris: List<Uri>,
        targetPlaylistId: String? = null,
        onComplete: ((LocalDeviceTrackImporter.ImportBatchResult) -> Unit)? = null,
    ) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext
        val cleanTargetPlaylist = targetPlaylistId?.trim()?.takeIf { it.isNotEmpty() }

        worker.execute {
            val store = getStore(appContext)
            val result = LocalDeviceTrackImporter.importFromUris(
                context = appContext,
                uris = uris,
                store = store,
                rootDir = playlistDir(appContext),
            )
            var collectionsUpdated = false
            if (cleanTargetPlaylist != null) {
                val collectionStore = getCollectionStore(appContext)
                for (track in result.addedTracks + result.duplicateTracks) {
                    if (collectionStore.addTrack(cleanTargetPlaylist, track.id) != null) {
                        collectionsUpdated = true
                    }
                }
            }
            if (result.addedTracks.isNotEmpty() || collectionsUpdated) {
                notifyListeners()
            }
            onComplete?.invoke(result)
        }
    }

    fun isUseYouTubeAccountEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_USE_YOUTUBE_ACCOUNT, true)
    }

    fun setUseYouTubeAccountEnabled(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(PREF_USE_YOUTUBE_ACCOUNT, enabled).apply()
        notifyListeners()
    }

    fun getYouTubeAccountStatusJson(context: Context): String {
        return JSONObject().apply {
            put("loggedIn", YouTubeCookieExporter.isLoggedIn())
            put("useAccount", isUseYouTubeAccountEnabled(context))
        }.toString()
    }

    fun isAutoFetchLyricsOnDownloadEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_AUTO_FETCH_LYRICS_ON_DOWNLOAD, false)
    }

    fun getLyricsProviderBaseUrl(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return LyricsOnlineFetcher.sanitizeBaseUrl(
            prefs.getString(PREF_LYRICS_PROVIDER_URL, LyricsOnlineFetcher.DEFAULT_BASE_URL),
        )
    }

    fun getLyricsSettingsJson(context: Context): String {
        return JSONObject().apply {
            put("autoFetchOnDownload", isAutoFetchLyricsOnDownloadEnabled(context))
            put("providerBaseUrl", getLyricsProviderBaseUrl(context))
        }.toString()
    }

    fun setLyricsSettingsJson(context: Context, rawJson: String): Boolean {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (obj.has("autoFetchOnDownload")) {
            editor.putBoolean(PREF_AUTO_FETCH_LYRICS_ON_DOWNLOAD, obj.optBoolean("autoFetchOnDownload", false))
        }
        if (obj.has("providerBaseUrl")) {
            val cleanUrl = LyricsOnlineFetcher.sanitizeBaseUrl(obj.optString("providerBaseUrl", ""))
            editor.putString(PREF_LYRICS_PROVIDER_URL, cleanUrl)
        }
        editor.apply()
        return true
    }

    fun loadLyricsJson(context: Context, trackKey: String): String {
        return getLyricsStore(context).loadRawJson(trackKey)
    }

    fun saveLyricsJson(context: Context, trackKey: String, rawJson: String): Boolean {
        return getLyricsStore(context).saveRawJson(trackKey, rawJson)
    }

    fun deleteLyrics(context: Context, trackKey: String): Boolean {
        return getLyricsStore(context).delete(trackKey)
    }

    fun searchLyricsOnlineAsync(
        context: Context,
        trackName: String,
        artistName: String,
        onResult: (String) -> Unit,
    ) {
        val appContext = context.applicationContext
        lyricsWorker.execute {
            val baseUrl = getLyricsProviderBaseUrl(appContext)
            val json = LyricsOnlineFetcher.search(baseUrl, trackName, artistName)
            runCatching { onResult(json) }
        }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun startDownload(
        context: Context,
        rawUrl: String,
        preferredTitle: String = "",
    ): Boolean {
        if (currentState.busy) {
            return false
        }

        val validation = YouTubeUrlValidator.validate(rawUrl)
        when (validation) {
            is YouTubeValidationResult.DrmBlocked -> {
                updateState(
                    DownloadProgressState(
                        stage = DownloadStage.ERROR,
                        sourceUrl = rawUrl,
                        message = "Links de ${validation.serviceName} têm DRM e não podem ser baixados.",
                        errorMessage = "Links de ${validation.serviceName} têm DRM e não podem ser baixados.",
                        busy = false,
                    ),
                )
                return false
            }
            is YouTubeValidationResult.Invalid -> {
                updateState(
                    DownloadProgressState(
                        stage = DownloadStage.ERROR,
                        sourceUrl = rawUrl,
                        message = validation.reason,
                        errorMessage = validation.reason,
                        busy = false,
                    ),
                )
                return false
            }
            is YouTubeValidationResult.Valid -> Unit
        }

        val appContext = context.applicationContext
        val store = getStore(appContext)
        val existing = store.findByVideoId(validation.videoId)
        if (existing != null) {
            updateState(
                DownloadProgressState(
                    stage = DownloadStage.DONE,
                    progressPercent = 100,
                    sourceUrl = validation.canonicalUrl,
                    trackId = existing.id,
                    message = "Esta música já está na sua playlist: ${existing.title}",
                    busy = false,
                ),
            )
            return true
        }

        cancelRequested.set(false)
        updateState(
            DownloadProgressState(
                stage = DownloadStage.INITIALIZING,
                progressPercent = 0,
                sourceUrl = validation.canonicalUrl,
                message = "Preparando motor de áudio no aparelho...",
                busy = true,
            ),
        )

        worker.execute {
            runDownloadTask(
                appContext = appContext,
                store = store,
                videoId = validation.videoId,
                canonicalUrl = validation.canonicalUrl,
                preferredTitle = preferredTitle,
            )
        }
        return true
    }

    fun cancelDownload(): Boolean {
        if (!currentState.busy) {
            return false
        }
        cancelRequested.set(true)
        val pid = activeProcessId
        if (pid != null) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(pid) }
        }
        updateState(
            currentState.copy(
                stage = DownloadStage.CANCELLED,
                message = "Download cancelado.",
                busy = false,
            ),
        )
        return true
    }

    fun updateEngine(context: Context): Boolean {
        if (currentState.busy) {
            return false
        }
        val appContext = context.applicationContext
        updateState(
            DownloadProgressState(
                stage = DownloadStage.UPDATING_ENGINE,
                progressPercent = 0,
                message = "Atualizando extrator do YouTube...",
                busy = true,
            ),
        )

        worker.execute {
            try {
                ensureEngineInitialized(appContext)
                val status = YoutubeDL.getInstance().updateYoutubeDL(
                    appContext,
                    YoutubeDL.UpdateChannel._STABLE,
                )
                val message = if (status == YoutubeDL.UpdateStatus.DONE) {
                    "Extrator atualizado com sucesso. Tente baixar novamente."
                } else {
                    "O extrator já está na versão mais recente."
                }
                updateState(
                    DownloadProgressState(
                        stage = DownloadStage.DONE,
                        progressPercent = 100,
                        message = message,
                        busy = false,
                    ),
                )
            } catch (error: Exception) {
                updateState(
                    DownloadProgressState(
                        stage = DownloadStage.ERROR,
                        message = "Não foi possível atualizar o extrator agora.",
                        errorMessage = error.message ?: "Erro de rede ao atualizar o extrator.",
                        busy = false,
                    ),
                )
            }
        }
        return true
    }

    private fun runDownloadTask(
        appContext: Context,
        store: PersonalPlaylistStore,
        videoId: String,
        canonicalUrl: String,
        preferredTitle: String,
    ) {
        val rootDir = playlistDir(appContext)
        val tempDir = File(rootDir, "tmp_${videoId}_${System.currentTimeMillis()}")
        tempDir.mkdirs()
        val processId = "sc_${UUID.randomUUID()}"
        activeProcessId = processId

        try {
            ensureEngineInitialized(appContext)
            if (cancelRequested.get()) {
                handleCancelled(canonicalUrl)
                return
            }

            updateState(
                DownloadProgressState(
                    stage = DownloadStage.EXTRACTING,
                    progressPercent = 0,
                    sourceUrl = canonicalUrl,
                    message = "Buscando faixa de áudio do YouTube...",
                    busy = true,
                ),
            )

            val outputTemplate = File(tempDir, "audio.%(ext)s").absolutePath
            val rawCookiesFile = File(tempDir, "cookies.txt")
            val useCookies = isUseYouTubeAccountEnabled(appContext) &&
                YouTubeCookieExporter.exportToFile(rawCookiesFile)
            val activeCookiesFile: File? = if (useCookies) rawCookiesFile else null

            updateState(
                DownloadProgressState(
                    stage = DownloadStage.EXTRACTING,
                    progressPercent = 0,
                    sourceUrl = canonicalUrl,
                    message = if (activeCookiesFile != null) {
                        "Buscando áudio (Opus · tentando conta Premium 256 kbps)..."
                    } else {
                        "Buscando melhor áudio do YouTube (Opus)..."
                    },
                    busy = true,
                ),
            )

            try {
                executeDownloadRequest(
                    canonicalUrl = canonicalUrl,
                    outputTemplate = outputTemplate,
                    processId = processId,
                    cookiesFile = activeCookiesFile,
                )
            } catch (firstError: Exception) {
                if (activeCookiesFile == null || cancelRequested.get()) {
                    throw firstError
                }
                // Fallback transparente: se cookies expirarem ou falharem, tenta sem sessão (Opus ~160 kbps)
                runCatching { activeCookiesFile.delete() }
                cleanTempAudioArtifacts(tempDir)
                updateState(
                    DownloadProgressState(
                        stage = DownloadStage.EXTRACTING,
                        progressPercent = 0,
                        sourceUrl = canonicalUrl,
                        message = "Tentando sem sessão da conta (Opus ~160 kbps)...",
                        busy = true,
                    ),
                )
                executeDownloadRequest(
                    canonicalUrl = canonicalUrl,
                    outputTemplate = outputTemplate,
                    processId = processId,
                    cookiesFile = null,
                )
            }

            if (cancelRequested.get()) {
                handleCancelled(canonicalUrl)
                return
            }

            val downloadedFile = findDownloadedAudioFile(tempDir)
                ?: throw IllegalStateException("Arquivo de áudio não encontrado após o download.")

            val ext = downloadedFile.extension.lowercase().ifBlank { "m4a" }
            val safeFileName = YouTubeUrlValidator.buildSafeAudioFileName(videoId, ext)
            val finalFile = File(rootDir, safeFileName)
            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!downloadedFile.renameTo(finalFile)) {
                downloadedFile.copyTo(finalFile, overwrite = true)
            }

            val metadata = readMetadata(tempDir, preferredTitle, videoId)
            val thumbnailFileName = saveThumbnailOffline(
                tempDir = tempDir,
                rootDir = rootDir,
                videoId = videoId,
                fallbackUrl = metadata.thumbnailUrl,
            )
            val track = PersonalPlaylistTrack(
                id = "yt-$videoId",
                title = metadata.title,
                author = metadata.author,
                durationSeconds = metadata.durationSeconds,
                sourceUrl = canonicalUrl,
                videoId = videoId,
                fileName = safeFileName,
                mimeType = mimeTypeForExtension(ext),
                sizeBytes = finalFile.length(),
                addedAtMs = System.currentTimeMillis(),
                thumbnailFileName = thumbnailFileName,
                audioBitrateKbps = metadata.audioBitrateKbps,
                channelId = metadata.channelId,
            )
            store.addOrUpdate(track)

            // Etapa 14.5 (Camada 2): aproveita legendas sincronizadas do vídeo sem pedir fora
            val lyricsStore = getLyricsStore(appContext)
            val subtitleFile = YouTubeSubtitleParser.pickBestSubtitleFile(tempDir)
            val savedSubtitle = if (subtitleFile != null) {
                val lrc = runCatching {
                    YouTubeSubtitleParser.vttOrSrtToLrc(subtitleFile.readText(Charsets.UTF_8))
                }.getOrDefault("")
                if (lrc.isNotBlank()) {
                    lyricsStore.saveSubtitleLrc(
                        trackKey = track.id,
                        lrcText = lrc,
                        title = track.title,
                        artist = track.author,
                        durationSeconds = track.durationSeconds,
                    )
                } else {
                    false
                }
            } else {
                false
            }
            if (
                !savedSubtitle &&
                isAutoFetchLyricsOnDownloadEnabled(appContext) &&
                hasInternetConnection(appContext) &&
                lyricsStore.loadRawJson(track.id).isEmpty()
            ) {
                searchLyricsOnlineAsync(appContext, track.title, track.author) { resultJson ->
                    val parsed = runCatching { JSONObject(resultJson) }.getOrNull() ?: return@searchLyricsOnlineAsync
                    if (!parsed.optBoolean("ok", false)) return@searchLyricsOnlineAsync
                    val cands = parsed.optJSONArray("candidates") ?: return@searchLyricsOnlineAsync
                    if (cands.length() == 0) return@searchLyricsOnlineAsync
                    var chosen = cands.optJSONObject(0)
                    for (idx in 0 until cands.length()) {
                        val c = cands.optJSONObject(idx) ?: continue
                        if (!c.isNull("syncedLyrics") && c.optString("syncedLyrics", "").isNotBlank()) {
                            chosen = c
                            break
                        }
                    }
                    if (chosen != null && lyricsStore.loadRawJson(track.id).isEmpty()) {
                        val record = JSONObject().apply {
                            put("version", LyricsStore.SCHEMA_VERSION)
                            put("trackKey", track.id)
                            put("title", chosen.optString("trackName", track.title))
                            put("artist", chosen.optString("artistName", track.author))
                            put("durationSeconds", chosen.optInt("durationSeconds", track.durationSeconds))
                            put("syncedLyrics", chosen.opt("syncedLyrics") ?: JSONObject.NULL)
                            put("plainLyrics", chosen.opt("plainLyrics") ?: JSONObject.NULL)
                            put("source", chosen.optString("source", "lrclib"))
                            put("offsetSeconds", 0.0)
                            put("useDurationRatio", false)
                            put("savedAtMs", System.currentTimeMillis())
                        }.toString()
                        lyricsStore.saveRawJson(track.id, record)
                    }
                }
            }

            updateState(
                DownloadProgressState(
                    stage = DownloadStage.DONE,
                    progressPercent = 100,
                    sourceUrl = canonicalUrl,
                    trackId = track.id,
                    message = "Adicionado à Minha Playlist: ${track.title}",
                    busy = false,
                ),
            )
        } catch (error: Exception) {
            if (cancelRequested.get()) {
                handleCancelled(canonicalUrl)
            } else {
                val detail = error.message?.take(180).orEmpty()
                val friendly = if (detail.contains("Sign in", ignoreCase = true) ||
                    detail.contains("403", ignoreCase = true) ||
                    detail.contains("nsig", ignoreCase = true)
                ) {
                    "O YouTube recusou esta faixa agora. Tente tocar em \"Atualizar motor\" e baixar novamente."
                } else {
                    "Não foi possível baixar o áudio deste link. Verifique a conexão ou tente \"Atualizar motor\"."
                }
                updateState(
                    DownloadProgressState(
                        stage = DownloadStage.ERROR,
                        sourceUrl = canonicalUrl,
                        message = friendly,
                        errorMessage = friendly,
                        busy = false,
                    ),
                )
            }
        } finally {
            activeProcessId = null
            tempDir.deleteRecursively()
        }
    }

    private fun handleCancelled(canonicalUrl: String) {
        updateState(
            DownloadProgressState(
                stage = DownloadStage.CANCELLED,
                sourceUrl = canonicalUrl,
                message = "Download cancelado.",
                busy = false,
            ),
        )
    }

    private fun ensureEngineInitialized(appContext: Context) {
        if (engineInitialized) return
        synchronized(engineLock) {
            if (engineInitialized) return
            YoutubeDL.getInstance().init(appContext)
            FFmpeg.getInstance().init(appContext)
            engineInitialized = true
        }
    }

    private fun buildDownloadRequest(
        canonicalUrl: String,
        outputTemplate: String,
        cookiesFile: File?,
    ): YoutubeDLRequest {
        return YoutubeDLRequest(canonicalUrl).apply {
            addOption("--no-playlist")
            addOption("-f", OPUS_FIRST_FORMAT_SELECTOR)
            addOption("-S", "abr,acodec:opus,asr")
            addOption("-x")
            addOption("--audio-format", "best")
            addOption("--write-info-json")
            addOption("--write-thumbnail")
            addOption("--write-subs")
            addOption("--sub-langs", "pt,pt-BR,en,es")
            addOption("--sub-format", "vtt/srt/best")
            addOption("--no-mtime")
            addOption("--no-warnings")
            addOption("-o", outputTemplate)
            if (cookiesFile != null) {
                addOption("--cookies", cookiesFile.absolutePath)
            }
        }
    }

    private fun executeDownloadRequest(
        canonicalUrl: String,
        outputTemplate: String,
        processId: String,
        cookiesFile: File?,
    ) {
        val request = buildDownloadRequest(canonicalUrl, outputTemplate, cookiesFile)
        YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
            if (cancelRequested.get()) return@execute
            val isExtracting = line.contains("[ExtractAudio]") || line.contains("[Fixup")
            if (isExtracting) {
                updateState(
                    DownloadProgressState(
                        stage = DownloadStage.CONVERTING,
                        progressPercent = 95,
                        etaSeconds = -1L,
                        sourceUrl = canonicalUrl,
                        message = "Finalizando faixa de áudio...",
                        busy = true,
                    ),
                )
            } else {
                val pct = if (progress >= 0f) progress.toInt().coerceIn(0, 100) else currentState.progressPercent
                updateState(
                    DownloadProgressState(
                        stage = DownloadStage.DOWNLOADING,
                        progressPercent = pct,
                        etaSeconds = etaInSeconds,
                        sourceUrl = canonicalUrl,
                        message = if (pct > 0) {
                            "Baixando áudio ($pct%)..."
                        } else {
                            "Baixando áudio..."
                        },
                        busy = true,
                    ),
                )
            }
        }
    }

    private fun cleanTempAudioArtifacts(tempDir: File) {
        val files = tempDir.listFiles() ?: return
        for (file in files) {
            if (file.isFile) {
                file.delete()
            }
        }
    }

    private fun findDownloadedAudioFile(tempDir: File): File? {
        val audioExtensions = setOf("opus", "m4a", "webm", "ogg", "mp3", "aac", "wav", "flac")
        val files = tempDir.listFiles()?.filter {
            it.isFile && it.extension.lowercase() in audioExtensions
        }.orEmpty()
        return files.firstOrNull { it.name.equals("audio.opus", ignoreCase = true) }
            ?: files.firstOrNull { it.name.equals("audio.m4a", ignoreCase = true) }
            ?: files.firstOrNull { it.name.equals("audio.webm", ignoreCase = true) }
            ?: files.maxByOrNull { it.length() }
    }

    private data class ParsedMetadata(
        val title: String,
        val author: String,
        val durationSeconds: Int,
        val thumbnailUrl: String,
        val audioBitrateKbps: Int,
        val channelId: String = "",
    )

    private fun firstNonBlankJsonString(json: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (!json.has(key) || json.isNull(key)) continue
            val value = json.optString(key, "").trim()
            if (value.isNotEmpty() && !value.equals("null", ignoreCase = true)) {
                return value
            }
        }
        return ""
    }

    private fun readMetadata(
        tempDir: File,
        preferredTitle: String,
        videoId: String,
    ): ParsedMetadata {
        val infoFile = tempDir.listFiles()?.firstOrNull {
            it.isFile && it.name.endsWith(".info.json")
        }
        val fallbackTitle = YouTubeUrlValidator.sanitizeTitle(preferredTitle, "YouTube ($videoId)")
        if (infoFile == null) {
            return ParsedMetadata(
                title = fallbackTitle,
                author = "",
                durationSeconds = 0,
                thumbnailUrl = "",
                audioBitrateKbps = 0,
            )
        }
        return try {
            val json = JSONObject(infoFile.readText(Charsets.UTF_8))
            val title = YouTubeUrlValidator.sanitizeTitle(
                firstNonBlankJsonString(json, "title"),
                fallbackTitle,
            )
            val author = YouTubeUrlValidator.sanitizeTitle(
                firstNonBlankJsonString(json, "channel", "uploader", "artist", "creator", "uploader_id"),
                "",
            )
            val duration = json.optDouble("duration", 0.0).toInt().coerceAtLeast(0)
            val thumbUrl = firstNonBlankJsonString(json, "thumbnail")
            val channelId = YouTubeRssReleases.sanitizeChannelId(
                firstNonBlankJsonString(json, "channel_id"),
            )
            val rawAbr = json.optDouble("abr", Double.NaN)
            val rawTbr = json.optDouble("tbr", Double.NaN)
            val bitrateKbps = when {
                !rawAbr.isNaN() && rawAbr > 0.0 -> rawAbr.toInt().coerceAtLeast(0)
                !rawTbr.isNaN() && rawTbr > 0.0 -> rawTbr.toInt().coerceAtLeast(0)
                else -> 0
            }
            ParsedMetadata(
                title = title,
                author = author,
                durationSeconds = duration,
                thumbnailUrl = thumbUrl,
                audioBitrateKbps = bitrateKbps,
                channelId = channelId,
            )
        } catch (_: Exception) {
            ParsedMetadata(
                title = fallbackTitle,
                author = "",
                durationSeconds = 0,
                thumbnailUrl = "",
                audioBitrateKbps = 0,
            )
        }
    }

    private fun saveThumbnailOffline(
        tempDir: File,
        rootDir: File,
        videoId: String,
        fallbackUrl: String,
    ): String {
        val imageExts = setOf("jpg", "jpeg", "webp", "png")
        val localThumb = tempDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in imageExts }
            ?.maxByOrNull { it.length() }

        if (localThumb != null) {
            val ext = localThumb.extension.lowercase()
            val safeName = YouTubeUrlValidator.buildSafeThumbnailFileName(videoId, ext)
            val target = File(rootDir, safeName)
            val saved = runCatching {
                if (target.exists()) target.delete()
                if (!localThumb.renameTo(target)) {
                    localThumb.copyTo(target, overwrite = true)
                }
                target.isFile && target.length() > 0
            }.getOrDefault(false)
            if (saved) return safeName
        }

        val candidateUrl = fallbackUrl.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        val fallbackName = YouTubeUrlValidator.buildSafeThumbnailFileName(videoId, "jpg")
        val target = File(rootDir, fallbackName)
        val fetched = runCatching {
            val conn = (URL(candidateUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                instanceFollowRedirects = true
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching false
                conn.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    val maxBytes = 2 * 1024 * 1024
                    while (total < maxBytes) {
                        val read = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        total += read
                    }
                    val bytes = out.toByteArray()
                    if (bytes.isEmpty()) return@runCatching false
                    target.writeBytes(bytes)
                    true
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
        return if (fetched) fallbackName else ""
    }

    private fun mimeTypeForExtension(ext: String): String {
        return when (ext) {
            "m4a", "aac" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "opus", "ogg" -> "audio/ogg"
            "webm" -> "audio/webm"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            else -> "audio/mp4"
        }
    }

    private fun updateState(next: DownloadProgressState) {
        currentState = next
        notifyListeners()
    }

    private fun notifyListeners() {
        for (listener in listeners) {
            runCatching { listener() }
        }
    }
}
