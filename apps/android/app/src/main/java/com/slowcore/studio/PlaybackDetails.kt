package com.slowcore.studio

import org.json.JSONException
import org.json.JSONObject

/**
 * Etapa 10.8: o que a notificação precisa para a barrinha de tempo. A página avisa só quando algo
 * muda; entre um aviso e outro a posição anda sozinha na velocidade da música (ex.: 0,85x).
 */
data class PlaybackDetails(
    val positionMs: Long = 0,
    /** 0 = sem duração conhecida (ao vivo): a notificação fica sem barrinha. */
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val playing: Boolean = false,
    val artist: String = "",
    val artworkUrl: String = "",
    val canNext: Boolean = false,
    val canPrevious: Boolean = false,
    val receivedAtMs: Long = 0,
) {
    val canSeek: Boolean get() = durationMs > 0

    fun positionAt(nowMs: Long): Long {
        val elapsed = if (playing) ((nowMs - receivedAtMs).coerceAtLeast(0) * speed.toDouble()).toLong() else 0L
        val position = (positionMs + elapsed).coerceAtLeast(0)
        return if (canSeek) position.coerceAtMost(durationMs) else position
    }

    companion object {
        val EMPTY = PlaybackDetails()
        private const val MAX_DURATION_MS = 24L * 60 * 60 * 1000

        /** Devolve null se o JSON da página não presta. */
        fun parse(json: String, nowMs: Long): PlaybackDetails? = try {
            val obj = JSONObject(json)
            val speed = obj.optDouble("speed", 1.0)
            PlaybackDetails(
                positionMs = obj.optLong("positionMs", 0).coerceIn(0, MAX_DURATION_MS),
                durationMs = obj.optLong("durationMs", 0).coerceIn(0, MAX_DURATION_MS),
                speed = if (speed > 0 && speed <= 4) speed.toFloat() else 1f,
                playing = obj.optBoolean("playing", false),
                artist = obj.optString("artist", "").trim().take(200),
                artworkUrl = obj.optString("artworkUrl", "").trim().take(500),
                canNext = obj.optBoolean("canNext", false),
                canPrevious = obj.optBoolean("canPrevious", false),
                receivedAtMs = nowMs,
            )
        } catch (_: JSONException) {
            null
        }
    }
}
