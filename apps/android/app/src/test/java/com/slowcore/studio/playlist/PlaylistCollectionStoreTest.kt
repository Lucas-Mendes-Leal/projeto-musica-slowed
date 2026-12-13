package com.slowcore.studio.playlist

import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistCollectionStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun alwaysIncludesProtectedFavoritesAndSupportsCreateRenameStyleAndDelete() {
        var now = 1_000L
        val root = tempFolder.newFolder("collections")
        val audioFile = File(root, "yt_f1.m4a").apply { writeText("audio") }
        val store = PlaylistCollectionStore(root) {
            now += 100L
            now
        }

        val initial = store.list()
        assertEquals(1, initial.size)
        assertEquals(PlaylistCollectionStore.FAVORITES_ID, initial[0].id)
        assertEquals(PlaylistCollectionStore.FAVORITES_DEFAULT_NAME, initial[0].name)
        assertTrue(initial[0].isFavorites)
        assertFalse(store.delete(PlaylistCollectionStore.FAVORITES_ID))

        // Nome vazio não cria; nome > 60 letras corta em 60
        assertNull(store.save(id = null, name = "   "))
        val longName = "A".repeat(75)
        val created = store.save(
            id = null,
            name = "  $longName  ",
            color = "#06b6d4",
            coverTrackId = "yt-f1",
            effect = PlaylistEffect(presetId = "slowed-reverb", ambiences = listOf("rain", "bass-boost")),
        )!!
        assertEquals(PlaylistCollectionStore.MAX_NAME_LENGTH, created.name.length)
        assertEquals("#06B6D4", created.color)
        assertEquals("yt-f1", created.coverTrackId)
        assertEquals(listOf("bass-boost", "rain"), created.effect?.ambiences)

        // Renomear mantém datas de criação e músicas
        assertNotNull(store.setTracks(created.id, listOf("yt-f1", "yt-f1", "yt-f2")))
        val renamed = store.save(
            id = created.id,
            name = "Treino Noturno",
            color = "invalida",
            coverTrackId = "",
            effect = PlaylistEffect(presetId = "custom", customPresetId = "custom-123", ambiences = listOf("underwater", "rain")),
        )!!
        assertEquals("Treino Noturno", renamed.name)
        assertEquals(PlaylistCollectionStore.DEFAULT_COLOR, renamed.color)
        assertEquals(created.createdAtMs, renamed.createdAtMs)
        assertEquals(listOf("yt-f1", "yt-f2"), renamed.trackIds)
        // underwater + rain é par bloqueado -> fica só o primeiro
        assertEquals("custom", renamed.effect?.presetId)
        assertEquals("custom-123", renamed.effect?.customPresetId)
        assertEquals(listOf("underwater"), renamed.effect?.ambiences)

        // JSON válido
        val json = JSONArray(store.toJsonArrayString())
        assertEquals(2, json.length())
        assertEquals("Favoritas", json.getJSONObject(0).getString("name"))
        assertEquals("Treino Noturno", json.getJSONObject(1).getString("name"))

        // Apagar playlist não apaga arquivo de áudio
        assertTrue(store.delete(created.id))
        assertTrue(audioFile.isFile)
        assertNull(store.findById(created.id))
    }

    @Test
    fun sharesTracksAcrossPlaylistsTogglesFavoritesAndCleansDeletedTrack() {
        val root = tempFolder.newFolder("shared_refs")
        val store = PlaylistCollectionStore(root)
        val p1 = store.save(id = null, name = "Corrida")!!
        val p2 = store.save(id = null, name = "Estudo", coverTrackId = "yt-1")!!

        assertTrue(store.toggleFavorite("yt-1"))
        assertTrue(store.toggleFavorite("yt-2"))
        store.addTrack(p1.id, "yt-1")
        store.addTrack(p1.id, "yt-3")
        store.setTracks(p2.id, listOf("yt-1", "yt-3"))

        assertEquals(listOf("yt-1", "yt-2"), store.findById(PlaylistCollectionStore.FAVORITES_ID)?.trackIds)
        assertEquals(listOf("yt-1", "yt-3"), store.findById(p1.id)?.trackIds)
        assertEquals(listOf("yt-1", "yt-3"), store.findById(p2.id)?.trackIds)

        // Desfavoritar
        assertFalse(store.toggleFavorite("yt-2"))
        assertEquals(listOf("yt-1"), store.findById(PlaylistCollectionStore.FAVORITES_ID)?.trackIds)

        // Excluir faixa do aparelho limpa todas as playlists e a capa apontando para ela
        assertTrue(store.removeTrackFromAll("yt-1"))
        assertTrue(store.findById(PlaylistCollectionStore.FAVORITES_ID)?.trackIds?.isEmpty() == true)
        assertEquals(listOf("yt-3"), store.findById(p1.id)?.trackIds)
        assertEquals(listOf("yt-3"), store.findById(p2.id)?.trackIds)
        assertEquals("", store.findById(p2.id)?.coverTrackId)

        // Prune de faixas ausentes
        assertTrue(store.pruneMissingTracks(emptySet()))
        assertTrue(store.findById(p1.id)?.trackIds?.isEmpty() == true)
        assertFalse(store.pruneMissingTracks(emptySet()))
    }

    @Test
    fun recoversPlaylistsFromBackupWhenMainFileIsCorrupted() {
        val root = tempFolder.newFolder("playlists_backup")
        val store = PlaylistCollectionStore(root)
        val p1 = store.save(id = null, name = "Primeira")!!
        val p2 = store.save(id = null, name = "Segunda")!!
        store.setTracks(p1.id, listOf("yt-10"))

        val mainFile = File(root, PlaylistCollectionStore.INDEX_FILE_NAME)
        val bakFile = File(root, "${PlaylistCollectionStore.INDEX_FILE_NAME}.bak")
        assertTrue(mainFile.isFile)
        assertTrue(bakFile.isFile)

        mainFile.writeText("{corrompido", Charsets.UTF_8)

        val recovered = PlaylistCollectionStore(root).list()
        assertEquals(listOf("favorites", p1.id, p2.id), recovered.map { it.id })
        assertNull(recovered.firstOrNull { it.id == p1.id }?.trackIds?.singleOrNull())
        assertEquals(listOf("favorites", p1.id, p2.id), PlaylistCollectionStore(root).list().map { it.id })
    }

    @Test
    fun savesAndUpdatesTracksFromBridgeJsonSafely() {
        val root = tempFolder.newFolder("playlists_json_bridge")
        val store = PlaylistCollectionStore(root)

        assertNull(store.saveFromJson("invalido"))
        assertNull(store.saveFromJson("""{"name":"   "}"""))

        val created = store.saveFromJson(
            """
            {
              "id": null,
              "name": "Madrugada",
              "color": "#06B6D4",
              "coverTrackId": "yt-1",
              "effect": {
                "presetId": "slowed-reverb",
                "ambiences": ["rain", "bass-boost"]
              }
            }
            """.trimIndent(),
        )!!
        assertEquals("Madrugada", created.name)
        assertEquals("#06B6D4", created.color)
        assertEquals(listOf("bass-boost", "rain"), created.effect?.ambiences)

        assertNull(store.setTracksFromJson(created.id, "nao-e-array"))
        assertNull(store.setTracksFromJson("pl-inexistente", """["yt-1"]"""))

        val updatedTracks = store.setTracksFromJson(created.id, """["yt-2","yt-1","yt-2"," "]""")!!
        assertEquals(listOf("yt-2", "yt-1"), updatedTracks.trackIds)

        val edited = store.saveFromJson(
            """
            {
              "id": "${created.id}",
              "name": "Madrugada Editada",
              "color": "#10B981",
              "effect": null
            }
            """.trimIndent(),
        )!!
        assertEquals("Madrugada Editada", edited.name)
        assertNull(edited.effect)
        assertEquals(listOf("yt-2", "yt-1"), edited.trackIds)
    }

    @Test
    fun updatesTrackMembershipAcrossMultiplePlaylistsWithoutTouchingOtherTracks() {
        val root = tempFolder.newFolder("membership")
        val store = PlaylistCollectionStore(root)
        val p1 = store.save(id = null, name = "Treino")!!
        val p2 = store.save(id = null, name = "Estudo")!!
        store.setTracks(p2.id, listOf("yt-other"))

        assertTrue(store.setTrackMembership("yt-new", setOf(PlaylistCollectionStore.FAVORITES_ID, p1.id)))
        assertEquals(listOf("yt-new"), store.findById(PlaylistCollectionStore.FAVORITES_ID)?.trackIds)
        assertEquals(listOf("yt-new"), store.findById(p1.id)?.trackIds)
        assertEquals(listOf("yt-other"), store.findById(p2.id)?.trackIds)

        assertTrue(store.setTrackMembership("yt-new", setOf(p2.id)))
        assertTrue(store.findById(PlaylistCollectionStore.FAVORITES_ID)?.trackIds?.isEmpty() == true)
        assertTrue(store.findById(p1.id)?.trackIds?.isEmpty() == true)
        assertEquals(listOf("yt-other", "yt-new"), store.findById(p2.id)?.trackIds)

        assertFalse(store.setTrackMembership("yt-new", setOf(p2.id)))
        assertFalse(store.setTrackMembership("   ", setOf(p1.id)))
    }
}
