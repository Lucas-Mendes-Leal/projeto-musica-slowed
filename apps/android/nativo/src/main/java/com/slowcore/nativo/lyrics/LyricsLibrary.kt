package com.slowcore.nativo.lyrics

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.studio.playlist.EmbeddedLyrics
import com.slowcore.studio.playlist.LetrasPage
import com.slowcore.studio.playlist.LyricsCandidate
import com.slowcore.studio.playlist.LyricsContent
import com.slowcore.studio.playlist.LyricsImport
import com.slowcore.studio.playlist.LyricsSearch
import com.slowcore.studio.playlist.LyricsSearchResult
import com.slowcore.studio.playlist.LyricsSourceChain
import com.slowcore.studio.playlist.LyricsStore
import com.slowcore.studio.playlist.LyricsText
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.StoredLyrics
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import org.json.JSONObject

/** A música atual, com o nome como veio; [LyricsSearch] limpa o nome para a busca. */
data class LyricsSong(val key: String, val title: String, val artist: String, val durationSeconds: Int, val uri: String) {
    private val name = LyricsSearch.cleanTitle(title)
    val searchTitle: String = name.title.ifEmpty { title }
    val searchArtist: String = name.artist ?: LyricsSearch.cleanArtist(artist)
    val speedVariant: Boolean = LyricsSearch.isSpeedVariant(title)
    val fromYouTube: Boolean = LyricsSourceChain.videoIdFromTrackKey(key) != null

    /** Uma música aberta direto do celular não está guardada no app, e só as guardadas vão para o PC. */
    val inLibrary: Boolean = key != uri
}

/** O que a pessoa está escrevendo para uma música; [before] é a letra que ela tinha. */
data class LyricsDraft(val song: LyricsSong, val text: String, val before: StoredLyrics?)

/** A página do Letras aberta para [song]; a música pode trocar enquanto a pessoa procura. */
class LetrasRequest(val song: LyricsSong, val url: String)

/** A busca da música atual: as opções achadas, da melhor para a pior, ou o aviso de que não deu. */
data class LyricsSearchState(val running: Boolean = false, val candidates: List<LyricsCandidate> = emptyList(), val message: String? = null)

data class LyricsSettings(val onDownload: Boolean, val address: String)

/** A letra de uma música; [record] null = ela não tem. */
data class TrackLyrics(val key: String, val record: StoredLyrics?, val text: LyricsText.Parsed)

/**
 * N5.4a: a letra da música atual, guardada pelo mesmo `LyricsStore` do app antigo. Vive enquanto o app estiver aberto,
 * então girar a tela não lê de novo. O disco é lido fora da linha da tela.
 *
 * N5.4b: sem letra guardada, procura na internet e guarda a melhor. O que sai do aparelho está em [LyricsFormat.privacy].
 */
class LyricsLibrary private constructor(private val context: Context) {
    /** null = nenhuma música, ou ainda lendo do disco. */
    var current by mutableStateOf<TrackLyrics?>(null)
        private set

    var search by mutableStateOf(LyricsSearchState())
        private set

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-lyrics").apply { isDaemon = true } }

    /** A busca no YouTube leva até 30 s: com duas linhas, a da próxima música não espera a da anterior. */
    private val searcher = Executors.newFixedThreadPool(2) { r -> Thread(r, "slowcore-lyrics-search").apply { isDaemon = true } }

    /** Muda a cada busca e a cada música: a resposta de uma busca antiga não aparece na tela. */
    @Volatile private var searchId = 0

    /** Já procuradas sem achar, ou com a letra apagada pela pessoa: não procura sozinho de novo até reabrir o app. */
    private val skipped = mutableSetOf<String>()

    /** A última pedida: a leitura de uma música já trocada é descartada. */
    private var song: LyricsSong? = null
    private val wanted: String? get() = song?.key

    fun open(next: LyricsSong?) {
        val key = next?.key
        val same = key == wanted
        song = next // a duração pode chegar depois da música
        if (same) return
        current = null
        search = LyricsSearchState()
        searchId++
        if (key == null) return
        val deleted = key in skipped
        worker.execute {
            val record = runCatching { StoredLyrics.fromJson(store().loadRawJson(key)) }.getOrNull() ?: if (deleted) null else readEmbedded(next)
            val text = record?.parsed ?: LyricsText.Parsed.EMPTY
            main.post {
                if (wanted != key) return@post
                current = TrackLyrics(key, record, text)
                if (record == null) searchAlone(key)
            }
        }
    }

    /** N5.4c: a letra que veio dentro do arquivo da música passa a ser a guardada. */
    private fun readEmbedded(song: LyricsSong): StoredLyrics? = runCatching {
        val content = context.contentResolver.openFileDescriptor(song.uri.toUri(), "r")?.use { file ->
            FileInputStream(file.fileDescriptor).use { EmbeddedLyrics.read(it.channel) }
        } ?: return null
        recordOf(song, content, "embedded").copy(savedAtMs = System.currentTimeMillis()).takeIf { store().saveRawJson(song.key, it.toJson()) }
    }.onFailure { Log.w(TAG, "não deu para ler a letra do arquivo: ${it.javaClass.simpleName}") }.getOrNull()

    private fun recordOf(song: LyricsSong, content: LyricsContent, source: String) = StoredLyrics(
        song.key, song.searchTitle, song.searchArtist, song.durationSeconds, content.syncedLyrics, content.plainLyrics, source, savedAtMs = 0,
    )

    // ---- de um arquivo ou escrita (N5.4c) ----

    /** A música para a qual o arquivo está sendo escolhido: ela pode acabar antes de a pessoa escolher. */
    private var choosingFor: LyricsSong? = null

    fun chooseFileFor(song: LyricsSong) {
        choosingFor = song
    }

    fun openFile(uri: Uri) {
        val target = choosingFor ?: song ?: return
        choosingFor = null
        worker.execute {
            val result = runCatching { readFile(target, uri) }
            result.exceptionOrNull()?.let { Log.w(TAG, "não deu para abrir a letra: ${it.javaClass.simpleName}") }
            main.post {
                val record = result.getOrNull()
                if (record == null) tell((result.exceptionOrNull() as? FileException)?.message ?: "Não foi possível abrir o arquivo agora.")
                else keep(target, record)
            }
        }
    }

    private fun keep(target: LyricsSong, record: StoredLyrics) {
        save(target.key, record)
        if (target.key != wanted) tell("Letra guardada em “${target.title}”.")
    }

    private class FileException(message: String) : Exception(message)

    private fun readFile(song: LyricsSong, uri: Uri): StoredLyrics {
        val bytes = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val out = ByteArrayOutputStream()
            val block = ByteArray(16 * 1024)
            while (out.size() <= LyricsImport.MAX_FILE_BYTES) {
                val n = input.read(block)
                if (n < 0) break
                out.write(block, 0, n)
            }
            out.toByteArray()
        }
        if (bytes.size > LyricsImport.MAX_FILE_BYTES) throw FileException(LyricsFormat.FILE_TOO_BIG)
        val text = LyricsImport.decode(bytes) ?: throw FileException("Este arquivo não é de letra nem de legenda.")
        val content = LyricsImport.fromFile(text) ?: throw FileException("Este arquivo está vazio.")
        return recordOf(song, content, "imported-lrc").also { if (it.toJson().length > LyricsStore.MAX_JSON_CHARS) throw FileException(LyricsFormat.FILE_TOO_BIG) }
    }

    /** Fica aqui, e não na tela, para não se perder se a pessoa girar o celular ou fechar a janela sem querer. */
    var draft by mutableStateOf<LyricsDraft?>(null)
        private set

    fun startWriting(song: LyricsSong) {
        val before = current?.takeIf { it.key == song.key }?.record
        draft = LyricsDraft(song, before?.run { syncedLyrics ?: plainLyrics }.orEmpty(), before)
    }

    fun write(text: String) {
        draft = draft?.copy(text = text)
    }

    fun stopWriting() {
        draft = null
    }

    fun saveDraft() {
        val written = draft ?: return
        val content = LyricsImport.fromText(written.text) ?: return
        val record = recordOf(written.song, content, "manual")
        val before = written.before
        save(
            written.song.key,
            if (before != null && LyricsImport.isSameTiming(before.parsed, record.parsed)) {
                record.copy(durationSeconds = before.durationSeconds, offsetSeconds = before.offsetSeconds, useDurationRatio = before.useDurationRatio)
            } else {
                record
            },
        )
        draft = null
    }

    // ---- Letras.mus.br e IA no PC (N5.4d) ----

    var letras by mutableStateOf<LetrasRequest?>(null)
        private set

    fun openLetras(song: LyricsSong, title: String, artist: String) {
        letras = LetrasRequest(song, LetrasPage.searchUrl(title, artist))
    }

    fun closeLetras() {
        letras = null
    }

    fun useLetras(picked: LetrasPage.Picked) {
        val target = letras?.song ?: return
        letras = null
        keep(target, recordOf(target, LyricsContent(null, picked.text), "letras"))
    }

    val pc = PcLyrics(context, main) { song, answer, startedAt ->
        val content = answer.content
        when {
            content == null -> if (song.key != wanted) tell("${answer.error} (“${song.title}”)")
            else -> worker.execute {
                val now = runCatching { StoredLyrics.fromJson(store().loadRawJson(song.key)) }.getOrNull()
                main.post {
                    if (now != null && now.savedAtMs > startedAt && now.source in BY_HAND) {
                        tell("A letra de “${song.title}” mudou enquanto o PC trabalhava. Ficou a sua.")
                    } else {
                        keep(song, recordOf(song, content, answer.source))
                        answer.warning?.let(::tell)
                    }
                }
            }
        }
    }

    // ---- busca (N5.4b) ----

    /** Espera um pouco antes: quem está pulando músicas não manda um pedido para cada uma. */
    private fun searchAlone(key: String) {
        if (key in skipped) {
            search = LyricsSearchState(message = LyricsFormat.NOT_FOUND)
            return
        }
        val id = ++searchId
        search = LyricsSearchState(running = true)
        main.postDelayed({
            val now = song
            if (id == searchId && now != null) find(now, now.searchTitle, now.searchArtist, pick = true)
        }, SEARCH_DELAY_MS)
    }

    /** A pessoa procurou pelo nome: as opções aparecem para ela escolher. */
    fun find(title: String, artist: String) {
        song?.let { find(it, title, artist, pick = false) }
    }

    private fun find(song: LyricsSong, title: String, artist: String, pick: Boolean) {
        val id = ++searchId
        if (!PersonalPlaylistManager.hasInternetConnection(context)) {
            search = LyricsSearchState(message = LyricsFormat.OFFLINE)
            return
        }
        search = LyricsSearchState(running = true)
        searcher.execute {
            if (id != searchId) return@execute
            val result = runCatching {
                LyricsSearch.find(title, artist, song.durationSeconds, song.speedVariant, retry = !song.fromYouTube) { t, a ->
                    LyricsSearch.parseResult(PersonalPlaylistManager.searchLyricsBlocking(context, song.key, t, a, song.durationSeconds))
                }
            }.onFailure { Log.w(TAG, "a busca da letra falhou: ${it.javaClass.simpleName}") }.getOrDefault(LyricsSearchResult(false, emptyList()))
            main.post { found(song, id, result, pick) }
        }
    }

    private fun found(song: LyricsSong, id: Int, result: LyricsSearchResult, pick: Boolean) {
        val best = result.candidates.firstOrNull()
        if (pick && result.ok && best == null) skipped += song.key
        if (id != searchId) {
            // a música já passou: a letra dela fica guardada para a próxima vez
            if (pick && best != null && song.key != wanted) keep(song, best)
            return
        }
        search = LyricsSearchState(
            candidates = result.candidates,
            message = if (!result.ok) result.error ?: LyricsFormat.SEARCH_FAILED else LyricsFormat.NOT_FOUND.takeIf { best == null },
        )
        if (pick && best != null && current?.record == null) choose(best)
    }

    private fun keep(song: LyricsSong, best: LyricsCandidate) = write("guardar") {
        val empty = store().loadRawJson(song.key).isEmpty()
        !empty || store().saveRawJson(song.key, recordOf(song, best).copy(savedAtMs = System.currentTimeMillis()).toJson())
    }

    /** Troca a letra da música atual por uma das achadas. */
    fun choose(candidate: LyricsCandidate) {
        song?.let { save(it.key, recordOf(it, candidate)) }
    }

    private fun recordOf(song: LyricsSong, candidate: LyricsCandidate) =
        LyricsSearch.toRecord(candidate, song.key, song.durationSeconds, song.speedVariant)

    /** Procurar a letra ao baixar uma música, e onde procurar: a mesma escolha do app antigo. */
    var settings by mutableStateOf(readSettings())
        private set

    fun change(next: LyricsSettings) {
        PersonalPlaylistManager.setLyricsSettingsJson(
            context,
            JSONObject().put("autoFetchOnDownload", next.onDownload).put("providerBaseUrl", next.address).toString(),
        )
        settings = readSettings()
    }

    /** Depois de restaurar um backup, que traz a escolha dele. */
    fun reloadSettings() {
        settings = readSettings()
    }

    private fun readSettings() = LyricsSettings(
        PersonalPlaylistManager.isAutoFetchLyricsOnDownloadEnabled(context),
        PersonalPlaylistManager.getLyricsProviderBaseUrl(context),
    )

    // ---- guardar ----

    /** Guarda a letra da música [key]: aparece na hora e vai para o disco em seguida. */
    fun save(key: String, record: StoredLyrics) {
        val stamped = record.copy(trackKey = key, savedAtMs = System.currentTimeMillis())
        val before = current?.record
        val sameText = before != null && before.syncedLyrics == record.syncedLyrics && before.plainLyrics == record.plainLyrics
        if (wanted == key) current = TrackLyrics(key, stamped, if (sameText) current!!.text else stamped.parsed)
        write("guardar") { store().saveRawJson(key, stamped.toJson()) }
    }

    fun delete(key: String) {
        skipped += key
        if (wanted == key) current = TrackLyrics(key, null, LyricsText.Parsed.EMPTY)
        write("apagar") {
            store().delete(key)
            store().loadRawJson(key).isEmpty()
        }
    }

    private fun write(what: String, action: () -> Boolean) = worker.execute {
        val result = runCatching(action)
        if (result.getOrDefault(false)) return@execute
        Log.w(TAG, "não deu para $what a letra: ${result.exceptionOrNull()?.javaClass?.simpleName}")
        main.post { tell("Não foi possível $what a letra agora.") }
    }

    private fun tell(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    private fun store() = PersonalPlaylistManager.getLyricsStore(context)

    companion object {
        private const val TAG = "SlowCoreLyrics"
        private const val SEARCH_DELAY_MS = 800L

        /** As letras que a própria pessoa colocou: a do PC, que demora, não passa por cima de uma mais nova. */
        private val BY_HAND = setOf("manual", "imported-lrc", "letras")

        @Volatile private var instance: LyricsLibrary? = null

        fun get(context: Context): LyricsLibrary =
            instance ?: synchronized(this) { instance ?: LyricsLibrary(context.applicationContext).also { instance = it } }

        /** A música tocando, com o nome e o artista da biblioteca quando ela está lá. */
        fun songOf(uri: String?, title: String, artist: String?, durationMs: Long, tracks: List<LibraryTrack>?): LyricsSong? {
            val key = keyOf(uri, tracks) ?: return null
            val track = tracks?.firstOrNull { it.id == key }
            return LyricsSong(
                key,
                track?.title ?: title,
                track?.author?.ifEmpty { null } ?: artist.orEmpty(),
                track?.durationSeconds?.takeIf { it > 0 } ?: (durationMs / 1000.0).roundToInt(),
                uri.orEmpty(),
            )
        }

        /**
         * Com que nome a letra fica guardada: o id da música da biblioteca, como no app antigo, ou o endereço dela no
         * celular. null = nada tocando, ou a biblioteca ainda está sendo lida.
         */
        fun keyOf(uri: String?, tracks: List<LibraryTrack>?): String? = when {
            uri == null -> null
            !uri.startsWith("file:") -> uri
            tracks == null -> null
            else -> tracks.firstOrNull { it.uri == uri }?.id ?: uri
        }
    }
}
