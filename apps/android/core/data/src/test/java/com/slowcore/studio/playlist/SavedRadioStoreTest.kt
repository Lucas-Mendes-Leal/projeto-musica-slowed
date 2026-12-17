package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SavedRadioStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun savesDeduplicatesMarksDownloadedRecoversBackupAndCapsRadios() {
        val root = tempFolder.newFolder("radios")
        var clock = 1_760_000_000_000L
        val store = SavedRadioStore(root) { clock }

        // Rejeita entrada vazia ou JSON quebrado
        assertEquals(null, store.saveFromJson("{quebrado"))
        assertEquals(null, store.saveFromJson("""{"name":"Vazia","tracks":[]}"""))

        val payload1 = JSONObject().apply {
            put("name", "Rádio · Tema Noturno")
            put("sourceUrl", "https://music.youtube.com/watch?v=vid00000001&list=RDAMVMvid00000001")
            put(
                "tracks",
                JSONArray().apply {
                    put(JSONObject().apply {
                        put("title", "Faixa A")
                        put("artist", "Artista A")
                        put("videoId", "vid00000001")
                    })
                    put(JSONObject().apply {
                        put("title", "Faixa A Duplicada")
                        put("artist", "Artista A")
                        put("videoId", "vid00000001")
                    })
                    put(JSONObject().apply {
                        put("title", "Faixa Sem ID")
                        put("artist", "Artista B")
                    })
                },
            )
        }.toString()

        val saved1 = store.saveFromJson(payload1)
        assertNotNull(saved1)
        assertEquals(2, saved1!!.tracks.size)

        // Verifica marcação de já baixada no JSON exportado
        val exported = JSONArray(store.toJsonArrayString(downloadedVideoIds = setOf("vid00000001")))
        val exportedTracks = exported.getJSONObject(0).getJSONArray("tracks")
        assertTrue(exportedTracks.getJSONObject(0).getBoolean("alreadyDownloaded"))
        assertFalse(exportedTracks.getJSONObject(1).getBoolean("alreadyDownloaded"))

        // Segunda gravação cria .bak; corrompendo o principal recupera a última versão salva
        clock += 60_000L
        val saved2 = store.saveFromJson(
            """{"name":"Rádio · Outra","sourceUrl":"https://music.youtube.com/watch?v=vid00000002","tracks":[{"title":"Faixa C","artist":"Artista C","videoId":"vid00000002"}]}""",
        )
        assertNotNull(saved2)
        File(root, SavedRadioStore.FILE_NAME).writeText("{corrompido")

        val reloaded = SavedRadioStore(root) { clock }
        val recovered = reloaded.list()
        assertTrue(reloaded.lastRecoveredFromBackup)
        assertEquals(1, recovered.size)

        // Preenche além do limite MAX_RADIOS (12) para validar corte
        for (i in 1..15) {
            clock += 1000L
            reloaded.saveFromJson(
                """{"name":"Rádio $i","sourceUrl":"https://music.youtube.com/watch?v=cap000000${i.toString().padStart(2, '0')}","tracks":[{"title":"Som $i","artist":"Banda $i"}]}""",
            )
        }
        assertEquals(SavedRadioStore.MAX_RADIOS, reloaded.list().size)

        val firstId = reloaded.list().first().id
        assertTrue(reloaded.remove(firstId))
        reloaded.clear()
        assertEquals(emptyList<SavedRadioQueue>(), reloaded.list())
    }
}
