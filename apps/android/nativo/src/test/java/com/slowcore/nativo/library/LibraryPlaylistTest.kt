package com.slowcore.nativo.library

import com.slowcore.studio.playlist.PlaylistCollectionStore
import com.slowcore.studio.playlist.PlaylistCollectionStore.Companion.FAVORITES_ID
import com.slowcore.studio.playlist.PlaylistEffect
import com.slowcore.studio.playlist.UserPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryPlaylistTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var store: PlaylistCollectionStore
    private lateinit var edits: PlaylistEdits

    @Before
    fun setUp() {
        store = PlaylistCollectionStore(folder.root)
        edits = PlaylistEdits(store)
    }

    private fun track(id: String, cover: String? = "/m/$id.jpg") = LibraryTrack(id, id, "Banda", 60, "/m/$id.mp3", cover)
    private fun byId(vararg tracks: LibraryTrack) = tracks.associateBy { it.id }
    private fun tracksOf(id: String) = store.findById(id)!!.trackIds

    @Test
    fun keepsTheOrderAndSkipsMissingSongs() {
        val playlist = LibraryPlaylist.from(UserPlaylist("p", "P", trackIds = listOf("c", "sumiu", "a")), byId(track("a"), track("b"), track("c")))
        assertEquals(listOf("c", "a"), playlist.tracks.map { it.id })
        assertTrue(LibraryPlaylist.from(UserPlaylist(FAVORITES_ID, "Favoritas"), emptyMap()).isFavorites)
    }

    @Test
    fun automaticCoverUsesTheFirstFourDifferentOnes() {
        val songs = listOf(track("a", null), track("b"), track("c", "/m/b.jpg"), track("d"), track("e"), track("f"), track("g"))
        assertEquals(listOf("/m/b.jpg", "/m/d.jpg", "/m/e.jpg", "/m/f.jpg"), LibraryPlaylist.covers(songs))
        assertEquals(emptyList<String>(), LibraryPlaylist.covers(listOf(track("a", null))))
    }

    @Test
    fun chosenCoverWinsAndFallsBackWhenItIsGone() {
        val songs = byId(track("a"), track("b"), track("x"), track("sem", null))
        fun covers(chosen: String) = LibraryPlaylist.from(UserPlaylist("p", "P", coverTrackId = chosen, trackIds = listOf("a", "b")), songs).covers
        assertEquals(listOf("/m/x.jpg"), covers("x")) // pode ser de uma música de fora da playlist
        assertEquals(listOf("/m/a.jpg", "/m/b.jpg"), covers("apagada"))
        assertEquals(listOf("/m/a.jpg", "/m/b.jpg"), covers("sem"))
    }

    @Test
    fun editingKeepsTheEffectAndTheSongs() {
        val effect = PlaylistEffect("slowed-reverb", listOf("rain"))
        val id = store.save(null, "Noite", effect = effect)!!.id
        edits.add(id, listOf("a", "b"))
        assertEquals(id, edits.save(id, "  Madrugada   fria ", "#06B6D4", "b"))
        val saved = store.findById(id)!!
        assertEquals("Madrugada fria", saved.name)
        assertEquals(effect, saved.effect)
        assertEquals(listOf("a", "b"), saved.trackIds)
        assertNull(edits.save(null, "   ", "#06B6D4", ""))
    }

    @Test
    fun addingTwiceDoesNotRepeatSongs() {
        val id = edits.save(null, "P", "#06B6D4", "")!!
        edits.add(id, listOf("a", "b"))
        edits.add(id, listOf("b", "c"))
        assertEquals(listOf("a", "b", "c"), tracksOf(id))
        edits.remove(id, "b")
        assertEquals(listOf("a", "c"), tracksOf(id))
    }

    @Test
    fun favoritesSwitchOnAndOff() {
        edits.toggleFavorite("b")
        edits.toggleFavorite("a")
        assertEquals(listOf("b", "a"), tracksOf(FAVORITES_ID))
        edits.toggleFavorite("b")
        assertEquals(listOf("a"), tracksOf(FAVORITES_ID))
    }

    @Test
    fun movesPastSongsThatAreNoLongerOnThePhone() {
        val id = edits.save(null, "P", "#06B6D4", "")!!
        edits.add(id, listOf("a", "sumiu", "b", "c"))
        val existing = setOf("a", "b", "c")
        edits.move(id, "b", -1, existing)
        assertEquals(listOf("b", "a", "c"), tracksOf(id))
        edits.move(id, "b", 1, existing)
        edits.move(id, "b", 1, existing) // dois toques seguidos valem os dois
        assertEquals(listOf("a", "c", "b"), tracksOf(id))
        edits.move(id, "b", 1, existing)
        edits.move(id, "a", -1, existing)
        edits.move(id, "outra", 1, existing)
        assertEquals(listOf("a", "c", "b"), tracksOf(id))
    }

    @Test
    fun readsTheSameAfterReopening() {
        val id = edits.save(null, "Treino 🏋️", "#EF4444", "a")!!
        edits.add(id, listOf("a", "b"))
        edits.save(FAVORITES_ID, "Do coração", "#3B82F6", "")
        val songs = byId(track("a"), track("b"))
        val before = store.list().map { LibraryPlaylist.from(it, songs) }
        assertEquals(before, PlaylistCollectionStore(folder.root).list().map { LibraryPlaylist.from(it, songs) })
        assertEquals(listOf("Do coração", "Treino 🏋️"), before.map { it.name })
    }
}
