package com.slowcore.studio.playlist

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlaybackResumeStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun savesValidatesRecoversBackupAndClearsResumeJson() {
        val root = tempFolder.newFolder("resume")
        val store = PlaybackResumeStore(root)

        assertEquals("", store.loadRawJson())

        val validV1 = """
            {
              "version": 1,
              "queueTrackIds": ["trk-1", "trk-2"],
              "currentTrackId": "trk-1",
              "currentIndex": 0,
              "positionSeconds": 42.5,
              "shuffled": false,
              "repeatTrack": true,
              "effect": {
                "mode": "auto",
                "selectedAutoPreset": "slowed-reverb"
              },
              "savedAtMs": 1760000000000
            }
        """.trimIndent()
        assertTrue(store.saveRawJson(validV1))

        val loaded = JSONObject(store.loadRawJson())
        assertEquals("trk-1", loaded.getString("currentTrackId"))
        assertEquals(42.5, loaded.getDouble("positionSeconds"), 0.01)

        // Rejeita entradas inválidas sem sobrescrever o retrato salvo válido
        assertFalse(store.saveRawJson("{quebrado"))
        assertFalse(store.saveRawJson("""{"version":2,"queueTrackIds":["trk-1"],"currentTrackId":"trk-1","positionSeconds":10}"""))
        assertFalse(store.saveRawJson("""{"version":1,"queueTrackIds":[],"currentTrackId":"trk-1","positionSeconds":10}"""))
        assertFalse(store.saveRawJson("""{"version":1,"queueTrackIds":["trk-1"],"currentTrackId":"","positionSeconds":10}"""))
        assertFalse(store.saveRawJson("""{"version":1,"queueTrackIds":["trk-1"],"currentTrackId":"trk-1","positionSeconds":-1}"""))
        assertEquals("trk-1", JSONObject(store.loadRawJson()).getString("currentTrackId"))

        // Segunda gravação cria .bak; se o principal corromper, recupera do backup
        val validUpdated = """
            {
              "version": 1,
              "queueTrackIds": ["trk-1", "trk-2"],
              "currentTrackId": "trk-2",
              "currentIndex": 1,
              "positionSeconds": 98.0,
              "shuffled": true,
              "originalOrderTrackIds": ["trk-1", "trk-2"],
              "repeatTrack": false,
              "effect": {
                "mode": "manual",
                "selectedAutoPreset": "nightcore"
              },
              "savedAtMs": 1760000005000
            }
        """.trimIndent()
        assertTrue(store.saveRawJson(validUpdated))
        File(root, PlaybackResumeStore.FILE_NAME).writeText("{corrompido")

        val reloaded = PlaybackResumeStore(root)
        val recoveredJson = reloaded.loadRawJson()
        assertTrue(reloaded.lastRecoveredFromBackup)
        assertEquals("trk-1", JSONObject(recoveredJson).getString("currentTrackId"))

        assertTrue(reloaded.clear())
        assertEquals("", reloaded.loadRawJson())
        assertFalse(File(root, PlaybackResumeStore.FILE_NAME).exists())
        assertFalse(File(root, "${PlaybackResumeStore.FILE_NAME}.bak").exists())
    }
}
