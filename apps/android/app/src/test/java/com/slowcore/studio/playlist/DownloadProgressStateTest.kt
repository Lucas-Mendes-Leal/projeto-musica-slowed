package com.slowcore.studio.playlist

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadProgressStateTest {

    @Test
    fun serializesIdleDownloadingAndErrorStatesToJson() {
        val idleJson = JSONObject(DownloadProgressState().toJsonString())
        assertEquals("IDLE", idleJson.getString("stage"))
        assertEquals(0, idleJson.getInt("progressPercent"))
        assertFalse(idleJson.getBoolean("busy"))
        assertTrue(idleJson.isNull("trackId"))

        val downloadingJson = JSONObject(
            DownloadProgressState(
                stage = DownloadStage.DOWNLOADING,
                progressPercent = 140,
                etaSeconds = 5,
                message = "Baixando áudio...",
                sourceUrl = "https://www.youtube.com/watch?v=abc123",
                busy = true,
            ).toJsonString(),
        )
        assertEquals("DOWNLOADING", downloadingJson.getString("stage"))
        assertEquals(100, downloadingJson.getInt("progressPercent"))
        assertEquals(5L, downloadingJson.getLong("etaSeconds"))
        assertTrue(downloadingJson.getBoolean("busy"))

        val errorJson = JSONObject(
            DownloadProgressState(
                stage = DownloadStage.ERROR,
                message = "Falha de rede",
                errorMessage = "Falha de rede",
                busy = false,
            ).toJsonString(),
        )
        assertEquals("ERROR", errorJson.getString("stage"))
        assertEquals("Falha de rede", errorJson.getString("errorMessage"))
        assertFalse(errorJson.getBoolean("busy"))
    }
}
