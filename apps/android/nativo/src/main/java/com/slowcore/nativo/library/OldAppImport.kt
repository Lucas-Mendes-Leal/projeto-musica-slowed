package com.slowcore.nativo.library

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.slowcore.nativo.lyrics.LyricsLibrary
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.storage.BackupRestoreMode
import com.slowcore.studio.storage.LibraryBridgeRules
import com.slowcore.studio.storage.LibraryTransfer
import com.slowcore.studio.storage.LocalBackupArchive
import com.slowcore.studio.storage.StorageHygiene
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.Executors

/**
 * N6.1b: traz as músicas e as capas do app antigo e depois junta o backup dele com o que já está aqui.
 * Fora da tela, para continuar se o celular girar ou se a pessoa trocar de aba.
 */
object OldAppImport {
    sealed interface State {
        data object Idle : State
        data class Copying(val progress: LibraryTransfer.Progress?) : State
        data object Merging : State
        data class Done(val text: String, val ok: Boolean) : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set

    private const val TAG = "SlowCoreOldApp"
    private const val SPARE_BYTES = 50L * 1024 * 1024
    private const val UPDATE_MS = 100L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-old-app").apply { isDaemon = true } }

    @Volatile private var cancelled = false

    val busy: Boolean get() = state is State.Copying || state is State.Merging

    /** Chamar na linha da tela. */
    fun start(context: Context) {
        if (busy) return
        cancelled = false
        state = State.Copying(null)
        val app = context.applicationContext
        worker.execute {
            val done = runCatching { bring(app) }.getOrElse {
                Log.w(TAG, "não deu para trazer: ${it.javaClass.simpleName}")
                State.Done("Não foi possível trazer tudo agora. Toque de novo: só vem o que falta.", ok = false)
            }
            main.post {
                LyricsLibrary.get(app).reloadSettings()
                state = done
                // a tela pode ter mudado: a biblioteca vazia vira a lista de playlists assim que as músicas chegam
                Toast.makeText(app, OldAppText.brief(done.text), Toast.LENGTH_LONG).show()
            }
        }
    }

    fun cancel() {
        cancelled = true
    }

    private fun bring(context: Context): State.Done {
        val ready = when (val status = OldAppLibrary.status(context)) {
            is OldAppLibrary.Status.Ready -> status
            is OldAppLibrary.Status.NoBridge -> return State.Done(status.reason, ok = false)
            OldAppLibrary.Status.Missing -> return State.Done("O app antigo não está mais neste celular.", ok = false)
        }
        val folder = PersonalPlaylistManager.playlistDir(context)
        val needed = ready.summary.bytesToCopy + SPARE_BYTES
        if (ready.summary.toCopy > 0 && !StorageHygiene.hasEnoughFreeSpace(folder, needed)) {
            return State.Done("Falta espaço no celular: libere pelo menos ${megas(needed)} e tente de novo.", ok = false)
        }
        val started = SystemClock.elapsedRealtime()
        var shownAt = 0L
        val result = LibraryTransfer(PersonalPlaylistManager.getStore(context), folder) { name -> open(context, LibraryBridgeRules.PATH_FILE, name) }
            .copy(ready.tracks, { cancelled }) { progress ->
                val now = SystemClock.elapsedRealtime()
                if (now - shownAt >= UPDATE_MS) {
                    shownAt = now
                    main.post { state = State.Copying(progress) }
                }
            }
        Log.i(TAG, "copiadas ${result.copied}, já aqui ${result.alreadyHere}, falhas ${result.failed}, sem capa ${result.missingCovers} em ${SystemClock.elapsedRealtime() - started} ms")
        if (result.copied > 0) PersonalPlaylistManager.notifyCollectionsChanged()
        if (result.cancelled) return State.Done(OldAppText.cancelled(result.copied), ok = true)
        main.post { state = State.Merging }
        merge(context)
        return State.Done(OldAppText.finished(result), ok = result.failed == 0)
    }

    /** Junta playlists, presets, letras, rádios e histórico; os ids das músicas já são os mesmos. */
    private fun merge(context: Context) {
        val raw = checkNotNull(open(context, LibraryBridgeRules.PATH_BACKUP)).use { input ->
            val bytes = input.readBytes()
            check(bytes.size <= LocalBackupArchive.MAX_BACKUP_BYTES) { "backup grande demais" }
            bytes.toString(Charsets.UTF_8)
        }
        val result = PersonalPlaylistManager.restoreBackupJson(context, raw, BackupRestoreMode.MERGE)
        check(result.ok) { result.error ?: "backup recusado" }
    }

    private fun open(context: Context, vararg path: String): InputStream? = context.contentResolver.openInputStream(OldAppLibrary.uri(*path))
}

/** Os textos do cartão "Trazer do app antigo". */
object OldAppText {
    fun summary(s: LibraryBridgeRules.Summary): String {
        if (s.tracks == 0) return "O app antigo não tem músicas guardadas."
        val head = "${songs(s.tracks)} no app antigo (${megas(s.bytes)})."
        return when {
            s.toCopy == 0 -> "$head ${if (s.tracks == 1) "Ela já está aqui." else "Todas já estão aqui."}"
            s.alreadyHere == 0 -> "$head Nenhuma está aqui ainda."
            else -> "$head ${count(s.alreadyHere, "já está", "já estão")} aqui; ${count(s.toCopy, "falta", "faltam")} (${megas(s.bytesToCopy)})."
        }
    }

    fun progress(p: LibraryTransfer.Progress?): String =
        if (p == null) "Lendo o app antigo…"
        else "Copiando a música ${(p.done + 1).coerceAtMost(p.total)} de ${p.total} · ${megas(p.bytes)} de ${megas(p.totalBytes)}"

    fun cancelled(copied: Int): String =
        if (copied == 0) "Cópia parada: nenhuma música veio ainda."
        else "Cópia parada: ${count(copied, "música já veio", "músicas já vieram")}. Toque em “Trazer tudo” para continuar de onde parou."

    fun finished(result: LibraryTransfer.Result): String = buildString {
        append(
            when {
                result.copied > 0 -> count(result.copied, "música copiada", "músicas copiadas") + "."
                result.failed == 0 -> "Nenhuma música nova."
                else -> "Nenhuma música copiada."
            },
        )
        append(MERGED)
        if (result.missingCovers > 0) append(" ${count(result.missingCovers, "ficou", "ficaram")} sem capa.")
        if (result.failed > 0) append(" ${count(result.failed, "não veio", "não vieram")}: toque de novo para tentar.")
    }

    /** Para o aviso rápido, que corta depois de duas linhas. */
    fun brief(text: String): String = text.replace(MERGED, "")

    private const val MERGED = " Playlists, presets, letras, rádios e histórico juntados com os daqui."

    private fun songs(n: Int) = count(n, "música", "músicas")
}

private fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

internal fun megas(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    val pt = Locale.forLanguageTag("pt-BR")
    return when {
        mb >= 1000 -> String.format(pt, "%.1f GB", mb / 1024)
        mb < 10 -> String.format(pt, "%.1f MB", mb)
        else -> "${mb.toLong()} MB"
    }
}
