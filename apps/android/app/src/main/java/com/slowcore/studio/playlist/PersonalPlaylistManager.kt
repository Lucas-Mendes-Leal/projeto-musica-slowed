package com.slowcore.studio.playlist

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object PersonalPlaylistManager {

    private const val PLAYLIST_DIR_NAME = "personal_playlist"

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "slowcore-playlist-dl").apply { isDaemon = true }
    }
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val engineLock = Any()
    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var engineInitialized = false

    @Volatile
    private var activeProcessId: String? = null

    @Volatile
    private var currentState = DownloadProgressState()

    @Volatile
    private var cachedStore: PersonalPlaylistStore? = null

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

    fun getState(): DownloadProgressState = currentState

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
            val request = YoutubeDLRequest(canonicalUrl).apply {
                addOption("--no-playlist")
                addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                addOption("-x")
                addOption("--audio-format", "m4a")
                addOption("--audio-quality", "0")
                addOption("--write-info-json")
                addOption("--no-mtime")
                addOption("--no-warnings")
                addOption("-o", outputTemplate)
            }

            YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                if (cancelRequested.get()) return@execute
                val isConverting = line.contains("[ExtractAudio]") || line.contains("[Fixup")
                if (isConverting) {
                    updateState(
                        DownloadProgressState(
                            stage = DownloadStage.CONVERTING,
                            progressPercent = 95,
                            etaSeconds = -1L,
                            sourceUrl = canonicalUrl,
                            message = "Convertendo áudio para sua playlist...",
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
            )
            store.addOrUpdate(track)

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

    private fun findDownloadedAudioFile(tempDir: File): File? {
        val audioExtensions = setOf("m4a", "mp3", "aac", "opus", "ogg", "webm", "wav", "flac")
        val files = tempDir.listFiles()?.filter {
            it.isFile && it.extension.lowercase() in audioExtensions
        }.orEmpty()
        return files.firstOrNull { it.name.equals("audio.m4a", ignoreCase = true) }
            ?: files.maxByOrNull { it.length() }
    }

    private data class ParsedMetadata(
        val title: String,
        val author: String,
        val durationSeconds: Int,
    )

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
            return ParsedMetadata(title = fallbackTitle, author = "", durationSeconds = 0)
        }
        return try {
            val json = JSONObject(infoFile.readText(Charsets.UTF_8))
            val title = YouTubeUrlValidator.sanitizeTitle(
                json.optString("title", ""),
                fallbackTitle,
            )
            val author = YouTubeUrlValidator.sanitizeTitle(
                json.optString("uploader", json.optString("channel", "")),
                "",
            )
            val duration = json.optDouble("duration", 0.0).toInt().coerceAtLeast(0)
            ParsedMetadata(title = title, author = author, durationSeconds = duration)
        } catch (_: Exception) {
            ParsedMetadata(title = fallbackTitle, author = "", durationSeconds = 0)
        }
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
        for (listener in listeners) {
            runCatching { listener() }
        }
    }
}
