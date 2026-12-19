package com.slowcore.nativo.library

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.storage.StorageHygiene
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * N5.2a: as músicas guardadas no app, vindas do mesmo `PersonalPlaylistManager` do app antigo. Vive enquanto
 * o app estiver aberto, então uma importação continua se a tela girar. O disco é lido fora da linha da tela.
 */
class MusicLibrary private constructor(private val context: Context) {
    /** null = ainda lendo do disco. */
    var tracks by mutableStateOf<List<LibraryTrack>?>(null)
        private set

    /** Quantos arquivos escolhidos ainda estão sendo copiados. */
    var importing by mutableIntStateOf(0)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-library").apply { isDaemon = true } }
    private val reloadPending = AtomicBoolean(false)

    init {
        PersonalPlaylistManager.addListener(::reload)
        reload()
    }

    /** Copia as músicas escolhidas para dentro do app (as repetidas não entram duas vezes). */
    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (!StorageHygiene.hasEnoughFreeSpace(PersonalPlaylistManager.playlistDir(context), StorageHygiene.MIN_IMPORT_FREE_BYTES)) {
            tell(LibraryFormat.LOW_SPACE)
            return
        }
        importing += uris.size
        val started = System.nanoTime()
        PersonalPlaylistManager.importDeviceAudioFiles(context, uris) { result ->
            Log.i(TAG, "${uris.size} arquivos em ${(System.nanoTime() - started) / 1_000_000} ms")
            main.post {
                importing -= uris.size
                tell(LibraryFormat.importResult(result.addedTracks.size, result.duplicateTracks.size, result.failedCount))
            }
        }
    }

    /** Vários avisos seguidos viram uma leitura só. */
    private fun reload() {
        if (!reloadPending.compareAndSet(false, true)) return
        reader.execute {
            reloadPending.set(false)
            val folder = PersonalPlaylistManager.playlistDir(context)
            val read = PersonalPlaylistManager.getStore(context).list().map { LibraryTrack.from(it, folder) }
            main.post { if (read != tracks) tracks = read }
        }
    }

    private fun tell(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val TAG = "SlowCoreLibrary"

        @Volatile private var instance: MusicLibrary? = null

        /** Chamar na linha da tela. */
        fun get(context: Context): MusicLibrary =
            instance ?: MusicLibrary(context.applicationContext).also { instance = it }
    }
}
