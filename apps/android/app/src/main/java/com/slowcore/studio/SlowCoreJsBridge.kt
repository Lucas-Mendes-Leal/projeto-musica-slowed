package com.slowcore.studio

import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.widget.Toast
import com.slowcore.studio.bubble.BubblePrefs
import com.slowcore.studio.bubble.FloatingBubbleService
import com.slowcore.studio.bubble.WebHandoffPlanner
import com.slowcore.studio.playlist.PcLyricsBridge
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.storage.LocalBackupArchive
import org.json.JSONObject

/**
 * Ponte JavaScript (`SlowCoreAndroid`) exposta ao WebView local e às abas web da MainActivity.
 */
internal class SlowCoreJsBridge(
    private val activity: MainActivity,
    private val source: String,
) {

    private fun JSONObject.optNonBlankStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key, "").trim().ifEmpty { null }

    private inline fun runOnUiIfAlive(crossinline block: () -> Unit) {
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed) {
                block()
            }
        }
    }

    @JavascriptInterface
    fun saveWavFile(base64Data: String, fileName: String): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        val saved = LocalWavSaver.saveBase64Wav(activity, base64Data, fileName)
        runOnUiIfAlive {
            val message = if (saved) {
                "WAV salvo em Downloads: $fileName"
            } else {
                "Não foi possível salvar o arquivo WAV em Downloads."
            }
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }
        return saved
    }

    @JavascriptInterface
    fun saveJsonFile(jsonText: String, fileName: String): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        val saved = LocalWavSaver.saveJsonText(activity, jsonText, fileName)
        runOnUiIfAlive {
            val message = if (saved) {
                "Presets JSON salvos em Downloads: $fileName"
            } else {
                "Não foi possível salvar os presets em Downloads."
            }
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
        return saved
    }

    @JavascriptInterface
    fun saveImageFile(base64Data: String, fileName: String): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        val saved = LocalWavSaver.saveBase64Png(activity, base64Data, fileName)
        runOnUiIfAlive {
            val message = if (saved) {
                "Imagem salva na Galeria (SlowCore Studio): $fileName"
            } else {
                "Não foi possível salvar a imagem na Galeria."
            }
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }
        return saved
    }

    @JavascriptInterface
    fun shareImageFile(base64Data: String, fileName: String, shareTitle: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return LocalWavSaver.shareBase64Png(activity, base64Data, fileName, shareTitle)
    }

    @JavascriptInterface
    fun notifyPlaybackState(isPlaying: Boolean, title: String) {
        activity.runOnUiThread {
            val cleanTitle = title.trim()
            if (isPlaying) {
                // outra aba começou a tocar: barrinha, capa e efeito da anterior não valem mais
                if (activity.lastPlayingSource != source) {
                    MediaPlaybackService.updateDetails(PlaybackDetails.EMPTY)
                    MediaControlBridge.updateEffectState(
                        activity.lastEffectBySource[source] ?: EffectState.EMPTY,
                    )
                }
                activity.lastPlayingSource = source
                activity.hasActiveMediaSession = true
                activity.ensureNotificationPermissionOnce()
                MediaPlaybackService.startOrUpdate(
                    activity,
                    cleanTitle.ifEmpty { activity.getString(R.string.app_name) },
                    isPlaying = true,
                    isLocalSource = source == MainActivity.SOURCE_LOCAL,
                )
                activity.syncYouTubeWebViewSuspension()
                return@runOnUiThread
            }

            if (activity.lastPlayingSource != null && activity.lastPlayingSource != source) {
                return@runOnUiThread
            }

            if (cleanTitle.isEmpty()) {
                activity.hasActiveMediaSession = false
                MediaPlaybackService.stop(activity)
            } else if (activity.hasActiveMediaSession) {
                MediaPlaybackService.startOrUpdate(
                    activity,
                    cleanTitle,
                    isPlaying = false,
                    isLocalSource = source == MainActivity.SOURCE_LOCAL,
                )
            }
            activity.syncYouTubeWebViewSuspension()
        }
    }

    /** Fase 10: a página avisa se a repetição está ligada (botão Repetir da notificação). */
    @JavascriptInterface
    fun notifyRepeatState(on: Boolean) {
        activity.runOnUiThread {
            // só a aba que está tocando manda no botão
            if (activity.lastPlayingSource != null && activity.lastPlayingSource != source) {
                return@runOnUiThread
            }
            MediaPlaybackService.updateRepeatState(on)
        }
    }

    /** Etapa 10.8: posição, duração, velocidade e capa para a barrinha da notificação. */
    @JavascriptInterface
    fun notifyPlaybackDetails(json: String) {
        val details = PlaybackDetails.parse(json, SystemClock.elapsedRealtime()) ?: return
        activity.runOnUiThread {
            if (activity.lastPlayingSource == source) MediaPlaybackService.updateDetails(details)
        }
    }

    /** Fase 11: estado atual do efeito para a Bolha. Só atualiza pela aba que está tocando. */
    @JavascriptInterface
    fun notifyEffectState(json: String) {
        val state = EffectState.parse(json) ?: return
        activity.runOnUiThread {
            activity.lastEffectBySource[source] = state
            if (activity.lastPlayingSource == source) {
                MediaControlBridge.updateEffectState(state)
            }
        }
    }

    @JavascriptInterface
    fun loadCustomPresetsJson(): String {
        return SharedPresetStore.load(activity)
    }

    @JavascriptInterface
    fun saveCustomPresetsJson(json: String): Boolean {
        // Apenas o Arquivo Local cria/edita presets; páginas web só leem a lista.
        if (source != MainActivity.SOURCE_LOCAL) return false
        return SharedPresetStore.save(activity, json)
    }

    /** Card "Bolha sobre outros apps" da aba Arquivo Local. */
    @JavascriptInterface
    fun openFloatingBubble(): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        runOnUiIfAlive { activity.requestFloatingBubble() }
        return true
    }

    @JavascriptInterface
    fun openFloatingBubbleOptions(): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        runOnUiIfAlive { activity.showFloatingBubbleOptions() }
        return true
    }

    @JavascriptInterface
    fun closeFloatingBubble(): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        runOnUiIfAlive { activity.closeFloatingBubble() }
        return true
    }

    /**
     * Pedido da Bolha (5C.1) em JSON. Só para as abas web e só para a página do endereço
     * pedido (a página em branco que o WebView cria antes de carregar não conta).
     */
    @JavascriptInterface
    fun consumePendingHandoff(pageUrl: String?): String {
        if (source != MainActivity.SOURCE_WEB) return ""
        val pending = activity.pendingWebHandoff ?: return ""
        if (SystemClock.elapsedRealtime() - pending.createdAtMs > MainActivity.HANDOFF_TTL_MS) {
            activity.pendingWebHandoff = null
            return ""
        }
        if (!WebHandoffPlanner.isSamePage(pending.url, pageUrl)) return ""
        activity.pendingWebHandoff = null
        return pending.json
    }

    /** Etapa 6.5: loop de chuva em base64 para a página (todas as abas). "" se não existir. */
    @JavascriptInterface
    fun readTextureBase64(fileName: String?): String {
        if (fileName == null || fileName !in MainActivity.RAIN_TEXTURE_FILES) return ""
        return runCatching {
            activity.assets.open("textures/$fileName").use { input ->
                android.util.Base64.encodeToString(input.readBytes(), android.util.Base64.NO_WRAP)
            }
        }.getOrDefault("")
    }

    @JavascriptInterface
    fun isFloatingBubbleRunning(): Boolean =
        source == MainActivity.SOURCE_LOCAL && FloatingBubbleService.isRunning

    @JavascriptInterface
    fun isFloatingBubbleAutoShowEnabled(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val prefs = BubblePrefs(activity)
        if (prefs.autoShow && !FloatingBubbleService.canShow(activity)) {
            prefs.autoShow = false
            return false
        }
        return prefs.autoShow
    }

    @JavascriptInterface
    fun setFloatingBubbleAutoShow(enabled: Boolean): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val prefs = BubblePrefs(activity)
        if (!enabled) {
            prefs.autoShow = false
            activity.pendingAutoShowEnable = false
            return false
        }
        if (FloatingBubbleService.canShow(activity)) {
            prefs.autoShow = true
            return true
        }
        runOnUiIfAlive { activity.requestFloatingBubble(forAutoShow = true) }
        return false
    }

    @JavascriptInterface
    fun getPersonalPlaylistJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return "[]"
        return PersonalPlaylistManager.getStore(activity).toJsonArrayString()
    }

    @JavascriptInterface
    fun getYoutubeDownloadStatusJson(): String {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return ""
        return PersonalPlaylistManager.getState().toJsonString()
    }

    @JavascriptInterface
    fun isYoutubeVideoInPlaylist(url: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return false
        return PersonalPlaylistManager.isVideoInPlaylist(activity, url)
    }

    @JavascriptInterface
    fun startYoutubeAudioDownload(url: String, preferredTitle: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return false
        val started = PersonalPlaylistManager.startDownload(
            activity,
            url,
            preferredTitle,
        )
        if (source == MainActivity.SOURCE_WEB) {
            activity.runOnUiThread {
                val msgRes = if (started) {
                    R.string.playlist_download_started
                } else {
                    R.string.playlist_download_busy
                }
                Toast.makeText(activity, msgRes, Toast.LENGTH_SHORT).show()
            }
        }
        return started
    }

    @JavascriptInterface
    fun cancelYoutubeAudioDownload(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.cancelDownload()
    }

    @JavascriptInterface
    fun removePersonalPlaylistTrack(trackId: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.removeTrackFromDevice(activity, trackId)
    }

    @JavascriptInterface
    fun movePersonalPlaylistTrack(trackId: String, direction: Int): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        PersonalPlaylistManager.getStore(activity).move(trackId, direction)
        return true
    }

    @JavascriptInterface
    fun exportPersonalPlaylistTrackToDownloads(trackId: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val store = PersonalPlaylistManager.getStore(activity)
        val track = store.findById(trackId) ?: return false
        val audioFile = store.getAudioFile(trackId) ?: return false
        val ext = audioFile.extension.ifBlank { "m4a" }
        val displayName = LocalWavSaver.sanitizeFileName("${track.title}.$ext", audioFile.name)
        val saved = LocalWavSaver.copyFileToDownloads(
            activity,
            audioFile,
            displayName,
            track.mimeType,
        )
        activity.runOnUiThread {
            val message = if (saved) {
                activity.getString(R.string.playlist_export_ok, displayName)
            } else {
                activity.getString(R.string.playlist_export_fail)
            }
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }
        return saved
    }

    @JavascriptInterface
    fun updateYoutubeDownloaderEngine(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.updateEngine(activity)
    }

    @JavascriptInterface
    fun getYouTubeAccountStatusJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return ""
        return PersonalPlaylistManager.getYouTubeAccountStatusJson(activity)
    }

    @JavascriptInterface
    fun setUseYouTubeAccountForDownloads(enabled: Boolean): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        PersonalPlaylistManager.setUseYouTubeAccountEnabled(activity, enabled)
        return true
    }

    /** Fase 12 (Etapa 12.2): leitura e escrita de playlists apenas para o próprio app (SOURCE_LOCAL). */
    @JavascriptInterface
    fun getLocalScreen(): String =
        if (source == MainActivity.SOURCE_LOCAL) activity.currentLocalScreen else MainActivity.LOCAL_SCREEN_STUDIO

    @JavascriptInterface
    fun getPlaylistsJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return "[]"
        return PersonalPlaylistManager.getCollectionStore(activity).toJsonArrayString()
    }

    @JavascriptInterface
    fun savePlaylist(payloadJson: String): String {
        if (source != MainActivity.SOURCE_LOCAL) return ""
        val saved = PersonalPlaylistManager.getCollectionStore(activity)
            .saveFromJson(payloadJson) ?: return ""
        PersonalPlaylistManager.notifyCollectionsChanged()
        return saved.id
    }

    @JavascriptInterface
    fun deletePlaylist(playlistId: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val ok = PersonalPlaylistManager.getCollectionStore(activity).delete(playlistId)
        if (ok) PersonalPlaylistManager.notifyCollectionsChanged()
        return ok
    }

    @JavascriptInterface
    fun setPlaylistTracks(playlistId: String, trackIdsJson: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        PersonalPlaylistManager.getCollectionStore(activity)
            .setTracksFromJson(playlistId, trackIdsJson) ?: return false
        PersonalPlaylistManager.notifyCollectionsChanged()
        return true
    }

    @JavascriptInterface
    fun openAddToPlaylistDialog(trackRef: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return false
        val track = PersonalPlaylistManager.resolveDownloadedTrack(activity, trackRef)
            ?: return false
        activity.runOnUiThread { activity.showAddToPlaylistDialog(track) }
        return true
    }

    @JavascriptInterface
    fun pickDeviceAudioFiles(targetPlaylistId: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        activity.pendingDeviceImportPlaylistId = targetPlaylistId.trim().ifEmpty { null }
        runOnUiIfAlive {
            runCatching {
                activity.deviceAudioPickerLauncher.launch(arrayOf("audio/*"))
            }.onFailure {
                activity.pendingDeviceImportPlaylistId = null
                Toast.makeText(
                    activity,
                    R.string.import_local_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        return true
    }

    @JavascriptInterface
    fun openTrackRadio(payloadJson: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return false
        val radio = WebHandoffPlanner.planRadio(
            videoId = obj.optNonBlankStringOrNull("videoId"),
            title = obj.optNonBlankStringOrNull("title"),
            artist = obj.optNonBlankStringOrNull("author"),
            presetId = obj.optNonBlankStringOrNull("presetId"),
            ambienceId = obj.optNonBlankStringOrNull("ambienceId"),
            secondAmbienceId = obj.optNonBlankStringOrNull("secondAmbienceId"),
        ) ?: return false
        runOnUiIfAlive { activity.openRadioHandoff(radio) }
        return true
    }

    @JavascriptInterface
    fun recordTrackPlay(trackId: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.recordTrackPlay(activity, trackId) != null
    }

    @JavascriptInterface
    fun getPlayHistoryJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return "[]"
        return PersonalPlaylistManager.getPlayHistoryJson(activity)
    }

    @JavascriptInterface
    fun getListenAgainJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return "{}"
        return PersonalPlaylistManager.getListenAgainJson(activity)
    }

    @JavascriptInterface
    fun clearPlayHistory(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        PersonalPlaylistManager.clearPlayHistory(activity)
        return true
    }

    @JavascriptInterface
    fun recordListeningJson(payloadJson: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.recordListeningSession(activity, payloadJson)
    }

    @JavascriptInterface
    fun getMonthlyHistoryJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) {
            return "{\"version\":1,\"startedAtMs\":0,\"buckets\":[]}"
        }
        return PersonalPlaylistManager.getMonthlyHistoryJson(activity)
    }

    @JavascriptInterface
    fun getChannelReleasesJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return "{}"
        return PersonalPlaylistManager.getChannelReleasesJson(activity)
    }

    @JavascriptInterface
    fun refreshChannelReleases(force: Boolean): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.refreshChannelReleasesIfDue(activity, force = force)
    }

    @JavascriptInterface
    fun openReleaseVideo(payloadJson: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return false
        val handoff = WebHandoffPlanner.planWatchVideo(
            videoId = obj.optNonBlankStringOrNull("videoId"),
            presetId = obj.optNonBlankStringOrNull("presetId"),
            ambienceId = obj.optNonBlankStringOrNull("ambienceId"),
            secondAmbienceId = obj.optNonBlankStringOrNull("secondAmbienceId"),
        ) ?: return false
        runOnUiIfAlive { activity.openReleaseHandoff(handoff) }
        return true
    }

    @JavascriptInterface
    fun saveRadioQueue(payloadJson: String): Boolean {
        if (source != MainActivity.SOURCE_WEB) return false
        val saved = PersonalPlaylistManager.saveRadioQueueJson(activity, payloadJson)
        activity.runOnUiThread {
            val msg = if (saved != null) {
                activity.getString(R.string.saved_radio_ok, saved.tracks.size)
            } else {
                activity.getString(R.string.saved_radio_empty)
            }
            Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
        }
        return saved != null
    }

    @JavascriptInterface
    fun getSavedRadiosJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return "[]"
        return PersonalPlaylistManager.getSavedRadiosJson(activity)
    }

    @JavascriptInterface
    fun removeSavedRadio(radioId: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.removeSavedRadio(activity, radioId)
    }

    @JavascriptInterface
    fun openSavedRadioTrack(payloadJson: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return false
        val videoId = obj.optNonBlankStringOrNull("videoId")
        val presetId = obj.optNonBlankStringOrNull("presetId")
        val ambienceId = obj.optNonBlankStringOrNull("ambienceId")
        val secondAmbienceId = obj.optNonBlankStringOrNull("secondAmbienceId")
        val handoff = if (WebHandoffPlanner.isValidVideoId(videoId)) {
            WebHandoffPlanner.planWatchVideo(
                videoId = videoId,
                presetId = presetId,
                ambienceId = ambienceId,
                secondAmbienceId = secondAmbienceId,
            )
        } else {
            WebHandoffPlanner.planRadio(
                videoId = null,
                title = obj.optNonBlankStringOrNull("title"),
                artist = obj.optNonBlankStringOrNull("artist"),
                presetId = presetId,
                ambienceId = ambienceId,
                secondAmbienceId = secondAmbienceId,
            )
        } ?: return false
        runOnUiIfAlive {
            activity.openYouTubeMusicHandoff(handoff, R.string.saved_radio_opening)
        }
        return true
    }

    @JavascriptInterface
    fun loadPlaybackResumeJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return ""
        return PersonalPlaylistManager.loadPlaybackResumeJson(activity)
    }

    @JavascriptInterface
    fun savePlaybackResumeJson(json: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.savePlaybackResumeJson(activity, json)
    }

    @JavascriptInterface
    fun clearPlaybackResume(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.clearPlaybackResume(activity)
    }

    @JavascriptInterface
    fun getSleepTimerJson(): String {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return ""
        return MediaPlaybackService.getSleepTimerJson()
    }

    @JavascriptInterface
    fun startSleepTimerMinutes(minutes: Int): Boolean {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return false
        return MediaPlaybackService.startSleepTimerMinutes(minutes)
    }

    @JavascriptInterface
    fun startSleepTimerEndOfTrack(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return false
        return MediaPlaybackService.startSleepTimerEndOfTrack()
    }

    @JavascriptInterface
    fun cancelSleepTimer(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return false
        return MediaPlaybackService.cancelSleepTimer()
    }

    @JavascriptInterface
    fun notifyTrackEnded(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL && source != MainActivity.SOURCE_WEB) return false
        return MediaPlaybackService.notifyTrackEndedForSleepTimer()
    }

    @JavascriptInterface
    fun loadLyricsJson(trackKey: String): String {
        if (source != MainActivity.SOURCE_LOCAL) return ""
        return PersonalPlaylistManager.loadLyricsJson(activity, trackKey)
    }

    @JavascriptInterface
    fun saveLyricsJson(trackKey: String, json: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.saveLyricsJson(activity, trackKey, json)
    }

    @JavascriptInterface
    fun deleteLyrics(trackKey: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.deleteLyrics(activity, trackKey)
    }

    @JavascriptInterface
    fun getLyricsSettingsJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return ""
        return PersonalPlaylistManager.getLyricsSettingsJson(activity)
    }

    @JavascriptInterface
    fun setLyricsSettingsJson(json: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        return PersonalPlaylistManager.setLyricsSettingsJson(activity, json)
    }

    @JavascriptInterface
    fun requestLyricsSearch(requestId: String, trackName: String, artistName: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val cleanReqId = requestId.trim()
        if (cleanReqId.isEmpty() || cleanReqId.length > 80) return false
        PersonalPlaylistManager.searchLyricsOnlineAsync(
            context = activity,
            trackName = trackName,
            artistName = artistName,
        ) { resultJson ->
            runOnUiIfAlive {
                val escapedId = JSONObject.quote(cleanReqId)
                val escapedResult = JSONObject.quote(resultJson)
                activity.localWebView.evaluateJavascript(
                    "window.__SLOWCORE_LYRICS_SEARCH_RESULT__?.($escapedId, $escapedResult)",
                    null,
                )
            }
        }
        return true
    }

    /**
     * Etapa 15.2: busca em cadeia (LRCLIB → YouTube Music → legenda automática). Pode levar
     * até ~30 s quando cai na legenda automática; o resultado volta pelo mesmo
     * `__SLOWCORE_LYRICS_SEARCH_RESULT__` da busca simples.
     */
    /** Etapa 15.4.2: PC pareado para gerar letra com IA (`{paired, host}`). */
    @JavascriptInterface
    fun getPcBridgeStatusJson(): String {
        if (source != MainActivity.SOURCE_LOCAL) return "{}"
        return PcLyricsBridge.statusJson(activity)
    }

    @JavascriptInterface
    fun forgetPcBridge(): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        PcLyricsBridge.forget(activity)
        return true
    }

    /** Pareia com a ponte do PC; resposta em `__SLOWCORE_PC_BRIDGE_RESULT__(id, json)`. */
    @JavascriptInterface
    fun pairPcBridge(requestId: String, manualAddress: String, code: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val cleanReqId = requestId.trim()
        if (cleanReqId.isEmpty() || cleanReqId.length > 80) return false
        PcLyricsBridge.pairAsync(activity, manualAddress.take(64), code.take(12)) { json ->
            deliverToLocal("__SLOWCORE_PC_BRIDGE_RESULT__", cleanReqId, json)
        }
        return true
    }

    /** Envia a música ao PC; resposta em `__SLOWCORE_AI_LYRICS_RESULT__(id, json)`. */
    @JavascriptInterface
    fun requestAiLyrics(requestId: String, trackKey: String, plainLyrics: String, language: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val cleanReqId = requestId.trim()
        if (cleanReqId.isEmpty() || cleanReqId.length > 80) return false
        PcLyricsBridge.generateAsync(
            activity,
            trackKey.trim().take(120),
            plainLyrics.take(20_000).ifBlank { null },
            language.trim().take(8).ifBlank { null },
        ) { json -> deliverToLocal("__SLOWCORE_AI_LYRICS_RESULT__", cleanReqId, json) }
        return true
    }

    private fun deliverToLocal(callbackName: String, requestId: String, json: String) {
        runOnUiIfAlive {
            val escapedId = JSONObject.quote(requestId)
            val escapedJson = JSONObject.quote(json)
            activity.localWebView.evaluateJavascript("window.$callbackName?.($escapedId, $escapedJson)", null)
        }
    }

    @JavascriptInterface
    /**
     * Etapa 15.6: abre a busca do Letras.mus.br numa tela de navegador, na frente do usuário.
     * O resultado volta por `__SLOWCORE_LETRAS_PICKED__(requestId, json|null)`.
     */
    fun openLetrasLyricsPicker(requestId: String, trackName: String, artistName: String): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val cleanReqId = requestId.trim()
        if (cleanReqId.isEmpty() || cleanReqId.length > 80) return false
        activity.runOnUiThread {
            LetrasLyricsPicker.show(activity, trackName.take(200), artistName.take(200)) { picked ->
                runOnUiIfAlive {
                    val payload = picked?.let {
                        JSONObject()
                            .put("title", it.title)
                            .put("artist", it.artist)
                            .put("text", it.text)
                            .put("url", it.url)
                            .toString()
                    }
                    val escapedId = JSONObject.quote(cleanReqId)
                    val escapedPayload = payload?.let { JSONObject.quote(it) } ?: "null"
                    activity.localWebView.evaluateJavascript(
                        "window.__SLOWCORE_LETRAS_PICKED__?.($escapedId, $escapedPayload)",
                        null,
                    )
                }
            }
        }
        return true
    }

    @JavascriptInterface
    fun requestLyricsChainSearch(
        requestId: String,
        trackKey: String,
        trackName: String,
        artistName: String,
        durationSeconds: Int,
    ): Boolean {
        if (source != MainActivity.SOURCE_LOCAL) return false
        val cleanReqId = requestId.trim()
        if (cleanReqId.isEmpty() || cleanReqId.length > 80) return false
        PersonalPlaylistManager.searchLyricsChainAsync(
            context = activity,
            trackKey = trackKey.trim().take(120),
            trackName = trackName,
            artistName = artistName,
            durationSeconds = durationSeconds.coerceIn(0, 6 * 3600),
        ) { resultJson ->
            runOnUiIfAlive {
                val escapedId = JSONObject.quote(cleanReqId)
                val escapedResult = JSONObject.quote(resultJson)
                activity.localWebView.evaluateJavascript(
                    "window.__SLOWCORE_LYRICS_SEARCH_RESULT__?.($escapedId, $escapedResult)",
                    null,
                )
            }
        }
        return true
    }

    @JavascriptInterface
    fun exportBackupToDownloads(studioPreferencesJson: String): String {
        if (!isLocalWriteAllowed(source)) {
            return JSONObject().put("ok", false).put("error", "Acesso negado.").toString()
        }
        val json = PersonalPlaylistManager.exportBackupJson(activity, studioPreferencesJson)
        val fileName = PersonalPlaylistManager.buildBackupFileName()
        val saved = LocalWavSaver.saveBackupJsonText(activity, json, fileName)
        runOnUiIfAlive {
            val message = if (saved) {
                "Backup salvo em Downloads: $fileName"
            } else {
                "Não foi possível salvar o backup em Downloads."
            }
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }
        return JSONObject().apply {
            put("ok", saved)
            if (saved) {
                put("fileName", fileName)
                put("sizeBytes", json.toByteArray(Charsets.UTF_8).size)
            } else {
                put("error", "Não foi possível salvar o backup em Downloads.")
            }
        }.toString()
    }

    @JavascriptInterface
    fun shareBackupFile(studioPreferencesJson: String): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        val json = PersonalPlaylistManager.exportBackupJson(activity, studioPreferencesJson)
        val fileName = PersonalPlaylistManager.buildBackupFileName()
        return LocalWavSaver.shareJsonText(activity, json, fileName, "Compartilhar backup do SlowCore")
    }

    @JavascriptInterface
    fun pickBackupFileForImport(): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        runOnUiIfAlive { activity.launchBackupFilePicker() }
        return true
    }

    @JavascriptInterface
    fun inspectBackupJsonText(rawJson: String): String {
        if (!isLocalWriteAllowed(source)) {
            return JSONObject().put("ok", false).put("error", "Acesso negado.").toString()
        }
        val preview = PersonalPlaylistManager.inspectBackupJson(activity, rawJson)
        activity.pendingBackupImportJson = if (preview.ok) rawJson else null
        return preview.toJson().toString()
    }

    @JavascriptInterface
    fun applyPendingBackup(mode: String): String {
        if (!isLocalWriteAllowed(source)) {
            return JSONObject().put("ok", false).put("error", "Acesso negado.").toString()
        }
        val parsedMode = LocalBackupArchive.parseRestoreMode(mode)
            ?: return JSONObject().put("ok", false).put("error", "Modo de restauração inválido.").toString()
        val raw = activity.pendingBackupImportJson
            ?: return JSONObject().put("ok", false).put("error", "Nenhum backup validado para restaurar.").toString()
        activity.pendingBackupImportJson = null
        val result = PersonalPlaylistManager.restoreBackupJson(activity, raw, parsedMode)
        if (result.ok) {
            runOnUiIfAlive {
                Toast.makeText(activity, "Backup restaurado com sucesso.", Toast.LENGTH_SHORT).show()
            }
        }
        return result.toJson().toString()
    }

    @JavascriptInterface
    fun clearPendingBackup(): Boolean {
        if (!isLocalWriteAllowed(source)) return false
        activity.pendingBackupImportJson = null
        return true
    }

    @JavascriptInterface
    fun switchTab(tab: String) {
        runOnUiIfAlive {
            when (tab) {
                "youtube" -> activity.selectOnlineSource(OnlineSource.YOUTUBE)
                "youtube-music" -> activity.selectOnlineSource(OnlineSource.YT_MUSIC)
                "web", "online" -> activity.selectOnlineSource(OnlineSource.LINKS)
                "playlists" -> activity.showPlaylistsTab()
                "studio", "editor" -> activity.showStudioTab()
                else -> activity.showLocalTab()
            }
        }
    }

    companion object {
        internal fun isLocalWriteAllowed(source: String): Boolean =
            source == MainActivity.SOURCE_LOCAL
    }
}
