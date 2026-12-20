package com.slowcore.nativo.library

import com.slowcore.core.presets.CustomPreset
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.studio.playlist.PlaylistCollectionStore
import com.slowcore.studio.playlist.PlaylistEffect
import com.slowcore.studio.playlist.UserPlaylist

/** N5.2c: uma playlist pronta para a tela, só com as músicas que ainda estão no aparelho. */
data class LibraryPlaylist(
    val id: String,
    val name: String,
    /** "#8B5CF6" (sempre válida: o `PlaylistCollectionStore` confere). */
    val color: String,
    /** A música que empresta a capa; vazio = automática. */
    val coverTrackId: String,
    val tracks: List<LibraryTrack>,
    /** 1 imagem (a escolhida ou a única) ou até 4 para a montagem. */
    val covers: List<String>,
    /** N5.2e: o que está guardado. */
    val effect: PlaylistEffect? = null,
    /** O que entra sozinho ao tocar a playlist; null = fica o efeito atual. */
    val choice: EffectChoice? = null,
    val effectLabel: String? = null,
) {
    val isFavorites: Boolean get() = id == PlaylistCollectionStore.FAVORITES_ID

    companion object {
        fun from(playlist: UserPlaylist, byId: Map<String, LibraryTrack>, presets: List<CustomPreset> = emptyList()): LibraryPlaylist {
            val tracks = playlist.trackIds.mapNotNull(byId::get)
            return LibraryPlaylist(
                id = playlist.id,
                name = playlist.name,
                color = playlist.color,
                coverTrackId = playlist.coverTrackId,
                tracks = tracks,
                covers = covers(tracks, byId[playlist.coverTrackId]?.coverPath),
                effect = playlist.effect,
                choice = PlaylistEffects.choice(playlist.effect, presets),
                effectLabel = PlaylistEffects.label(playlist.effect, presets),
            )
        }

        /** Como no app antigo: a capa escolhida ou as 4 primeiras diferentes. */
        fun covers(tracks: List<LibraryTrack>, chosen: String? = null): List<String> =
            if (chosen != null) listOf(chosen) else tracks.asSequence().mapNotNull { it.coverPath }.distinct().take(4).toList()
    }
}

/**
 * As mudanças nas playlists, sempre a partir do que está guardado agora (e não do que a tela mostrava): dois
 * toques seguidos em "subir" valem os dois. Chamar fora da linha da tela.
 */
class PlaylistEdits(private val store: PlaylistCollectionStore, private val presets: () -> List<CustomPreset> = { emptyList() }) {
    /** Cria ([id] null) ou edita. O efeito da playlist continua o mesmo; sem nome, null. */
    fun save(id: String?, name: String, color: String, coverTrackId: String): String? =
        store.save(id, name, color, coverTrackId, effect = id?.let(store::findById)?.effect)?.id

    /** A velocidade do efeito da playlist, com os ambientes que já estavam; null volta a "usar efeito atual". */
    fun setSpeed(playlistId: String, speedId: String?) {
        val playlist = store.findById(playlistId) ?: return
        saveEffect(playlist, speedId?.let { (choice(playlist) ?: EffectChoice()).withSpeed(it) })
    }

    /** N5.3c: um preset salvo como efeito da playlist; os ambientes ficam se ele puder misturar. */
    fun setSaved(playlistId: String, presetId: String) {
        val playlist = store.findById(playlistId) ?: return
        val preset = presets().firstOrNull { it.id == presetId } ?: return
        saveEffect(playlist, (choice(playlist) ?: EffectChoice()).withSaved(preset, keepAmbiences = true))
    }

    private fun choice(playlist: UserPlaylist) = PlaylistEffects.choice(playlist.effect, presets())

    /** Liga ou desliga um ambiente, com as regras do catálogo; se não puder, o que está guardado não muda. */
    fun toggleAmbience(playlistId: String, ambienceId: String) {
        val playlist = store.findById(playlistId) ?: return
        // sem efeito guardado, o ambiente entra sozinho; um salvo que foi excluído não muda
        val current = if (playlist.effect == null) EffectChoice() else choice(playlist)
        saveEffect(playlist, current?.toggle(ambienceId) ?: return)
    }

    private fun saveEffect(p: UserPlaylist, choice: EffectChoice?) {
        checkNotNull(store.save(p.id, p.name, p.color, p.coverTrackId, choice?.let(PlaylistEffects::stored)))
    }

    /** Só a playlist; a de Favoritas não sai (false). */
    fun delete(playlistId: String): Boolean = store.delete(playlistId)

    fun add(playlistId: String, trackIds: List<String>) {
        val playlist = store.findById(playlistId) ?: return
        store.setTracks(playlistId, playlist.trackIds + trackIds)
    }

    fun toggleFavorite(trackId: String) {
        store.toggleFavorite(trackId)
    }

    fun remove(playlistId: String, trackId: String) {
        store.removeTrack(playlistId, trackId)
    }

    /** Troca a música com a vizinha que aparece na tela; as que não estão mais no aparelho ([existing]) saem. */
    fun move(playlistId: String, trackId: String, step: Int, existing: Set<String>) {
        val ids = store.findById(playlistId)?.trackIds?.filter { it in existing }?.toMutableList() ?: return
        val from = ids.indexOf(trackId)
        val to = from + step
        if (from < 0 || to !in ids.indices) return
        ids[from] = ids[to].also { ids[to] = ids[from] }
        store.setTracks(playlistId, ids)
    }
}
