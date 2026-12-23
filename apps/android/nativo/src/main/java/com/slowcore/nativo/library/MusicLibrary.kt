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
import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.CustomPreset
import com.slowcore.nativo.download.DownloadTicks
import com.slowcore.nativo.export.MusicFolder
import com.slowcore.nativo.playback.CustomPresetJson
import com.slowcore.studio.SharedPresetStore
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.storage.StorageHygiene
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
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

    /** N5.2c: Favoritas primeiro, depois as criadas. Lidas junto com [tracks]. */
    var playlists by mutableStateOf<List<LibraryPlaylist>>(emptyList())
        private set

    /** N5.3c: os presets salvos pela pessoa, na ordem em que foram criados. */
    var presets by mutableStateOf<List<CustomPreset>>(emptyList())
        private set

    private val savedPresets = SavedPresets({ SharedPresetStore.load(context) }, { SharedPresetStore.save(context, it) })

    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    /** Ver as playlists como capas; desligado, como lista (o padrão do app antigo). */
    var asGrid by mutableStateOf(prefs.getBoolean(KEY_GRID, false))
        private set

    /** Quantos arquivos escolhidos ainda estão sendo copiados. */
    var importing by mutableIntStateOf(0)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-library").apply { isDaemon = true } }
    private val copier = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-copy").apply { isDaemon = true } }
    private val reloadPending = AtomicBoolean(false)

    /** As músicas da última leitura, pelo id. Só a linha [reader] mexe aqui. */
    private var byId: Map<String, LibraryTrack> = emptyMap()

    init {
        val ticks = DownloadTicks(PersonalPlaylistManager::getState)
        PersonalPlaylistManager.addListener { if (ticks.songsMayHaveChanged()) reload() }
        reload()
    }

    fun showAsGrid(grid: Boolean) {
        asGrid = grid
        prefs.edit().putBoolean(KEY_GRID, grid).apply()
    }

    // ---- playlists (N5.2c) ----

    /** Cria ([id] null) ou edita; [onDone] recebe o id, ou null se não deu para guardar. */
    fun savePlaylist(id: String?, name: String, color: String, coverTrackId: String, onDone: (String?) -> Unit) {
        change({ save(id, name, color, coverTrackId) }, onDone)
    }

    /** Apaga só a playlist: as músicas continuam no aparelho. */
    fun deletePlaylist(id: String) = change({ check(delete(id)) })

    fun addToPlaylist(id: String, trackIds: List<String>) = change({ add(id, trackIds) })

    fun removeFromPlaylist(id: String, trackId: String) = change({ remove(id, trackId) })

    fun setPlaylistSpeed(id: String, speedId: String?) = change({ setSpeed(id, speedId) })

    fun setPlaylistSaved(id: String, presetId: String) = change({ setSaved(id, presetId) })

    fun togglePlaylistAmbience(id: String, ambienceId: String) = change({ toggleAmbience(id, ambienceId) })

    /** A música de endereço [uri] está nas Favoritas? */
    fun isFavorite(uri: String?): Boolean = uri != null && playlists.firstOrNull { it.isFavorites }?.tracks?.any { it.uri == uri } == true

    fun toggleFavorite(trackId: String) = change({ toggleFavorite(trackId) })

    fun moveInPlaylist(id: String, trackId: String, step: Int) = change({ move(id, trackId, step, byId.keys) })

    /**
     * Uma mudança por vez, na ordem dos toques. Relê só as playlists: reler também as músicas a cada toque
     * atrasaria o "subir" e o "descer" numa biblioteca grande.
     */
    private fun <T> change(action: PlaylistEdits.() -> T, onDone: (T?) -> Unit = {}) {
        reader.execute {
            val result = runCatching { PlaylistEdits(PersonalPlaylistManager.getCollectionStore(context), savedPresets::list).action() }
            result.exceptionOrNull()?.let { Log.w(TAG, "não deu para guardar a playlist: ${it.javaClass.simpleName}") }
            val lists = readPlaylists()
            main.post {
                playlists = lists
                if (result.isFailure) tell(LibraryFormat.SAVE_FAILED)
                onDone(result.getOrNull())
            }
        }
    }

    private fun readPlaylists(saved: List<CustomPreset> = savedPresets.list()) =
        PersonalPlaylistManager.getCollectionStore(context).list().map { LibraryPlaylist.from(it, byId, saved) }

    // ---- presets salvos (N5.3c) ----

    /** Cria ([id] null) ou altera; [onDone] recebe o preset guardado, ou null se não deu. */
    fun savePreset(id: String?, name: String, family: String, settings: AudioSettings, onDone: (CustomPreset?) -> Unit) =
        changePresets({ save(id, name, family, settings) }, onDone)

    /** As playlists que usavam este preset passam a ficar com o efeito atual. [onDeleted] só se excluiu mesmo. */
    fun deletePreset(id: String, onDeleted: () -> Unit) = changePresets({ delete(id) }) { if (it != null) onDeleted() }

    /** N5.3d: todos os salvos num arquivo em Downloads. [onDone] recebe o aviso e se deu certo. */
    fun savePresetFile(onDone: (String, Boolean) -> Unit) = copier.execute {
        val result = runCatching {
            val all = savedPresets.list()
            val bytes = CustomPresetJson.writeFile(all, Instant.now()).toByteArray()
            val saved = MusicFolder.saveToDownloads(context, PRESET_FILE, "json") { it.write(bytes); true }
            LibraryFormat.presetsSaved(all.size, saved.folder, saved.fileName)
        }
        result.exceptionOrNull()?.let { Log.w(TAG, "não deu para salvar os presets: ${it.javaClass.simpleName}") }
        main.post { onDone(result.getOrNull() ?: "Não foi possível salvar o arquivo agora.", result.isSuccess) }
    }

    /** Junta os do arquivo aos salvos; um arquivo que não serve não muda nada. */
    fun openPresetFile(uri: Uri, onDone: (String, Boolean) -> Unit) {
        var problem: Throwable? = null
        changePresets({
            runCatching {
                val incoming = CustomPresetJson.readFile(readText(uri))
                LibraryFormat.presetsOpened(incoming.size, merge(incoming))
            }.onFailure { problem = it }.getOrNull()
        }) { text -> onDone(text ?: (problem as? CustomPresetJson.FileException)?.message ?: "Não foi possível abrir o arquivo agora.", text != null) }
    }

    /** Um arquivo escolhido por engano (uma música, por exemplo) não é lido inteiro. */
    private fun readText(uri: Uri): String {
        val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val out = ByteArrayOutputStream()
            val block = ByteArray(16 * 1024)
            while (out.size() <= MAX_PRESET_FILE) {
                val n = input.read(block)
                if (n < 0) break
                out.write(block, 0, n)
            }
            out.toByteArray()
        }
        if (bytes.size > MAX_PRESET_FILE) throw CustomPresetJson.FileException("Este não é um arquivo de presets do SlowCore.")
        return bytes.toString(Charsets.UTF_8)
    }

    private fun <T> changePresets(action: SavedPresets.() -> T, onDone: (T?) -> Unit) = reader.execute {
        val result = runCatching { savedPresets.action() }
        result.exceptionOrNull()?.let { Log.w(TAG, "não deu para guardar o preset: ${it.javaClass.simpleName}") }
        val saved = savedPresets.list()
        val lists = readPlaylists(saved) // o nome e o som dele nas playlists mudam junto
        main.post {
            presets = saved
            playlists = lists
            if (result.isFailure) tell(LibraryFormat.PRESET_FAILED)
            onDone(result.getOrNull())
        }
    }

    // ---- ações da música (N5.2d) ----

    /** Apaga o arquivo guardado no app e tira a música de todas as playlists. [onDeleted] só se apagou mesmo. */
    fun deleteTrack(id: String, onDeleted: () -> Unit) = reader.execute {
        val result = runCatching { PersonalPlaylistManager.removeTrackFromDevice(context, id) } // ele mesmo avisa para reler
        result.exceptionOrNull()?.let { Log.w(TAG, "não deu para excluir: ${it.javaClass.simpleName}") }
        main.post { if (result.getOrDefault(false)) onDeleted() else tell(LibraryFormat.DELETE_FAILED) }
    }

    /** Copia a música para a pasta Downloads. Numa linha só dela: um arquivo grande não atrasa as playlists. */
    fun saveToDownloads(track: LibraryTrack) = copier.execute {
        val result = runCatching {
            val file = File(track.audioPath)
            MusicFolder.saveToDownloads(context, LibraryFormat.downloadName(track.title, file.extension), file)
        }
        result.exceptionOrNull()?.let { Log.w(TAG, "não deu para salvar em Downloads: ${it.javaClass.simpleName}") }
        main.post { tell(result.getOrNull()?.let { "Áudio salvo em ${it.folder}: ${it.fileName}" } ?: LibraryFormat.DOWNLOAD_FAILED) }
    }

    /** Copia as músicas escolhidas para dentro do app (as repetidas não entram duas vezes) e, se for o caso, põe na playlist. */
    fun import(uris: List<Uri>, playlistId: String? = null) {
        if (uris.isEmpty()) return
        if (!StorageHygiene.hasEnoughFreeSpace(PersonalPlaylistManager.playlistDir(context), StorageHygiene.MIN_IMPORT_FREE_BYTES)) {
            tell(LibraryFormat.LOW_SPACE)
            return
        }
        importing += uris.size
        val started = System.nanoTime()
        PersonalPlaylistManager.importDeviceAudioFiles(context, uris, playlistId) { result ->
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
            byId = read.associateBy { it.id }
            val saved = savedPresets.list()
            val lists = readPlaylists(saved)
            main.post {
                if (read != tracks) tracks = read
                if (saved != presets) presets = saved
                if (lists != playlists) playlists = lists
            }
        }
    }

    private fun tell(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val TAG = "SlowCoreLibrary"
        private const val KEY_GRID = "grid"
        private const val PRESET_FILE = "slowcore-presets.json"
        private const val MAX_PRESET_FILE = 1_000_000

        @Volatile private var instance: MusicLibrary? = null

        /** Chamar na linha da tela. */
        fun get(context: Context): MusicLibrary =
            instance ?: MusicLibrary(context.applicationContext).also { instance = it }
    }
}
