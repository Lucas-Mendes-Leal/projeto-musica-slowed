package com.slowcore.studio.playlist

import org.json.JSONObject

enum class DownloadStage {
    IDLE,
    INITIALIZING,
    EXTRACTING,
    DOWNLOADING,
    CONVERTING,
    UPDATING_ENGINE,
    DONE,
    CANCELLED,
    ERROR,
}

data class DownloadProgressState(
    val stage: DownloadStage = DownloadStage.IDLE,
    val progressPercent: Int = 0,
    val etaSeconds: Long = -1L,
    val message: String = "",
    val sourceUrl: String = "",
    val trackId: String? = null,
    val errorMessage: String? = null,
    val busy: Boolean = false,
) {
    fun toJsonString(): String {
        return JSONObject().apply {
            put("stage", stage.name)
            put("progressPercent", progressPercent.coerceIn(0, 100))
            put("etaSeconds", etaSeconds)
            put("message", message)
            put("sourceUrl", sourceUrl)
            if (trackId != null) put("trackId", trackId) else put("trackId", JSONObject.NULL)
            if (errorMessage != null) put("errorMessage", errorMessage) else put("errorMessage", JSONObject.NULL)
            put("busy", busy)
        }.toString()
    }
}
