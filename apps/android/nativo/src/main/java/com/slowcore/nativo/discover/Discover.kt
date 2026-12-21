package com.slowcore.nativo.discover

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.slowcore.nativo.download.DownloadTicks
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.playback.PlayerFormat
import com.slowcore.studio.playlist.ChannelReleaseItem
import com.slowcore.studio.playlist.ListenAgainTrack
import com.slowcore.studio.playlist.SavedRadioQueue
import org.json.JSONObject
import com.slowcore.studio.playlist.MonthlyHistorySnapshot
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import com.slowcore.studio.playlist.PersonalPlaylistManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Uma música parada, pronta para a lista. */
data class ListenAgainItem(val track: LibraryTrack, val subtitle: String)

data class ListenAgain(val items: List<ListenAgainItem>, val hasHistory: Boolean) {
    companion object {
        /** Com o horário de [nowMs], como no app antigo: as paradas há 14 dias, da mais ouvida, e as nunca tocadas. */
        fun of(found: List<ListenAgainTrack>, tracks: List<LibraryTrack>, hasHistory: Boolean, nowMs: Long): ListenAgain {
            val byId = tracks.associateBy { it.id }
            return ListenAgain(
                found.mapNotNull { item -> byId[item.track.id]?.let { ListenAgainItem(it, subtitle(it, item, nowMs)) } },
                hasHistory,
            )
        }

        /** "há 20 dias · 3x antes · Banda · 3:17": o tempo parado vem antes, para não ser cortado com a letra grande. */
        private fun subtitle(track: LibraryTrack, item: ListenAgainTrack, nowMs: Long): String {
            val heard = if (item.neverPlayed || item.playCount <= 0) {
                "Nunca tocada"
            } else {
                val days = TimeUnit.MILLISECONDS.toDays((nowMs - item.lastPlayedAtMs).coerceAtLeast(0))
                "há $days dias · ${item.playCount}x antes"
            }
            val duration = track.durationSeconds.takeIf { it > 0 }?.let { PlayerFormat.time(it * 1000L) }
            return listOfNotNull(heard, track.author.ifEmpty { null }, duration).joinToString(" · ")
        }
    }
}

/** N5.5b: de onde sai a retrospectiva; as contas são feitas só quando ela aparece. */
data class RecapSource(val history: MonthlyHistorySnapshot, val library: List<PersonalPlaylistTrack>)

/** N5.5c: os lançamentos dos canais das músicas baixadas do YouTube, como o app antigo guarda. */
data class Releases(val items: List<ChannelReleaseItem>, val updatedAtMs: Long, val channelCount: Int, val refreshing: Boolean)

/** N5.5c: uma rádio guardada; [downloaded] = os vídeos que já estão na biblioteca. */
data class SavedRadios(val radios: List<SavedRadioQueue>, val downloaded: Set<String>)

/** N5.5a: o que a parte Descobrir mostra. Lê o disco fora da linha da tela, e de novo quando o histórico muda. */
class Discover private constructor(private val context: Context) {
    /** null = ainda lendo. */
    var listenAgain by mutableStateOf<ListenAgain?>(null)
        private set

    var recapSource by mutableStateOf<RecapSource?>(null)
        private set

    var releases by mutableStateOf<Releases?>(null)
        private set

    var radios by mutableStateOf(SavedRadios(emptyList(), emptySet()))
        private set

    private val main = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "slowcore-discover").apply { isDaemon = true } }
    private val pending = AtomicBoolean(false)

    /** As músicas que a biblioteca mostra: [refresh] é chamado a cada mudança delas. */
    @Volatile private var tracks: List<LibraryTrack> = emptyList()

    init {
        val ticks = DownloadTicks(PersonalPlaylistManager::getState)
        PersonalPlaylistManager.addListener { if (ticks.songsMayHaveChanged()) refresh(tracks) }
    }

    /** Lê de novo com as músicas que já tinha (ex.: uma rádio guardada na aba Online). */
    fun reload() = refresh(tracks)

    fun refresh(tracks: List<LibraryTrack>) {
        this.tracks = tracks
        if (!pending.compareAndSet(false, true)) return
        reader.execute {
            pending.set(false)
            val now = System.currentTimeMillis()
            val history = PersonalPlaylistManager.getHistoryStore(context)
            val stored = PersonalPlaylistManager.getStore(context).list()
            history.pruneMissingTracks(stored.mapTo(HashSet()) { it.id })
            val monthly = history.monthlySnapshot()
            val hasHistory = history.list().isNotEmpty() || monthly.buckets.isNotEmpty()
            val next = ListenAgain.of(history.listenAgain(stored, nowMsOverride = now), this.tracks, hasHistory, now)
            val recap = RecapSource(monthly, stored)
            val found = readReleases()
            val downloaded = stored.mapNotNullTo(HashSet()) { it.videoId.trim().ifEmpty { null } }
            val saved = SavedRadios(PersonalPlaylistManager.getSavedRadioStore(context).list(), downloaded)
            main.post {
                if (next != listenAgain) listenAgain = next
                if (recap != recapSource) recapSource = recap
                if (found != releases) releases = found
                if (saved != radios) radios = saved
            }
        }
    }

    /** O app antigo já entrega sem os que estão na biblioteca, e diz se ainda está buscando. */
    private fun readReleases(): Releases {
        val json = JSONObject(PersonalPlaylistManager.getChannelReleasesJson(context))
        val items = json.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { ChannelReleaseItem.fromJson(a.optJSONObject(it)) } }.orEmpty()
        return Releases(items, json.optLong("updatedAtMs"), json.optInt("channelCount"), json.optBoolean("refreshing"))
    }

    /** Busca as novidades (a cada 12 h, ou já com [force]); false = sem internet ou já buscando. O fim chega pelo aviso de mudança. */
    fun refreshReleases(force: Boolean): Boolean = PersonalPlaylistManager.refreshChannelReleasesIfDue(context, force)

    fun removeRadio(id: String) = reader.execute { PersonalPlaylistManager.removeSavedRadio(context, id) }

    /** Apaga o que foi ouvido e a retrospectiva; as músicas e as playlists ficam. */
    fun clearHistory() = reader.execute { PersonalPlaylistManager.clearPlayHistory(context) } // ele mesmo avisa para reler

    companion object {
        @Volatile private var instance: Discover? = null

        /** Chamar na linha da tela. */
        fun get(context: Context): Discover = instance ?: Discover(context.applicationContext).also { instance = it }
    }
}
