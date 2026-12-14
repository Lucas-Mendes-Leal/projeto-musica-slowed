package com.slowcore.studio.playlist

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LyricsStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun savesRecoversBackupHandlesSubtitleAndDeletesSafely() {
        val root = tempFolder.newFolder("lyrics_root")
        val store = LyricsStore(root)

        assertEquals("", store.loadRawJson("yt-demo1"))

        val validV1 = """
            {
              "version": 1,
              "trackKey": "yt-demo1",
              "title": "Faixa Inventada",
              "artist": "Artista Demo",
              "durationSeconds": 180,
              "syncedLyrics": "[00:05.00]Primeira frase fictícia",
              "plainLyrics": "Primeira frase fictícia",
              "source": "lrclib",
              "offsetSeconds": 0.5,
              "useDurationRatio": false,
              "savedAtMs": 1760000000000
            }
        """.trimIndent()
        assertTrue(store.saveRawJson("yt-demo1", validV1))
        assertEquals(0.5, JSONObject(store.loadRawJson("yt-demo1")).getDouble("offsetSeconds"), 0.01)

        // Segunda gravação cria .bak; corrompendo principal recupera .bak
        assertTrue(
            store.saveSubtitleLrc(
                trackKey = "yt-demo1",
                lrcText = "[00:01.00]Legenda sintética",
                title = "Faixa Inventada",
                artist = "Artista Demo",
                durationSeconds = 180,
            ),
        )
        val fileName = store.fileNameForKey("yt-demo1")!!
        val storedFile = File(File(root, LyricsStore.LYRICS_DIR_NAME), fileName)
        storedFile.writeText("{corrompido")

        val recovered = store.loadRawJson("yt-demo1")
        assertTrue(store.lastRecoveredFromBackup)
        assertEquals("lrclib", JSONObject(recovered).getString("source"))

        // Chaves com barras viram hash seguro dentro da pasta lyrics/
        val unsafeName = store.fileNameForKey("../../etc/passwd")
        assertNotNull(unsafeName)
        assertFalse(unsafeName!!.contains('/'))
        assertFalse(unsafeName.contains(".."))

        assertTrue(store.delete("yt-demo1"))
        assertEquals("", store.loadRawJson("yt-demo1"))
    }
}
