package com.slowcore.studio.bubble

import android.content.Context

/** Guarda o último efeito, a posição da Bolha e as opções avançadas (só no aparelho). */
class BubblePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var globalMixFallback: Boolean
        get() = prefs.getBoolean(KEY_GLOBAL_MIX, false)
        set(value) = prefs.edit().putBoolean(KEY_GLOBAL_MIX, value).apply()

    /** Fase 11: abrir a Bolha sozinha ao sair do app com música tocando (desligado no início). */
    var autoShow: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SHOW, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SHOW, value).apply()

    fun loadSnapshot(): BubbleEffectState.Snapshot? {
        if (!prefs.contains(KEY_ENABLED)) return null
        return BubbleEffectState.Snapshot(
            presetId = prefs.getString(KEY_PRESET, null),
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            echoPercent = prefs.getInt(KEY_ECHO, 0),
            bassDb = prefs.getFloat(KEY_BASS, 0f),
            rainLevel = prefs.getFloat(KEY_RAIN_LEVEL, RainLoop.DEFAULT_LEVEL),
            manualRainId = prefs.getString(KEY_MANUAL_RAIN, null),
        )
    }

    fun saveSnapshot(snapshot: BubbleEffectState.Snapshot) {
        prefs.edit()
            .putString(KEY_PRESET, snapshot.presetId)
            .putBoolean(KEY_ENABLED, snapshot.enabled)
            .putInt(KEY_ECHO, snapshot.echoPercent)
            .putFloat(KEY_BASS, snapshot.bassDb)
            .putFloat(KEY_RAIN_LEVEL, snapshot.rainLevel)
            .putString(KEY_MANUAL_RAIN, snapshot.manualRainId)
            .apply()
    }

    fun loadPosition(): Pair<Int, Int>? {
        if (!prefs.contains(KEY_X)) return null
        return prefs.getInt(KEY_X, 0) to prefs.getInt(KEY_Y, 0)
    }

    fun savePosition(x: Int, y: Int) {
        prefs.edit().putInt(KEY_X, x).putInt(KEY_Y, y).apply()
    }

    private companion object {
        const val NAME = "slowcore_bubble"
        const val KEY_GLOBAL_MIX = "global_mix_fallback"
        const val KEY_AUTO_SHOW = "auto_show"
        const val KEY_PRESET = "preset_id"
        const val KEY_ENABLED = "enabled"
        const val KEY_ECHO = "echo_percent"
        const val KEY_BASS = "bass_db"
        const val KEY_RAIN_LEVEL = "rain_level"
        const val KEY_MANUAL_RAIN = "manual_rain_id"
        const val KEY_X = "bubble_x"
        const val KEY_Y = "bubble_y"
    }
}

/**
 * Nomes amigáveis de players comuns. A partir do Android 11 o app não enxerga
 * outros pacotes sem permissão extra, então mantemos uma lista curta conhecida.
 */
object KnownPlayers {
    private val names = mapOf(
        "com.google.android.youtube" to "YouTube",
        "com.google.android.apps.youtube.music" to "YouTube Music",
        "app.revanced.android.youtube" to "YouTube",
        "com.spotify.music" to "Spotify",
        "deezer.android.app" to "Deezer",
        "com.soundcloud.android" to "SoundCloud",
        "com.amazon.mp3" to "Amazon Music",
        "com.apple.android.music" to "Apple Music",
        "com.aspiro.tidal" to "TIDAL",
        "com.bandcamp.android" to "Bandcamp",
        "com.google.android.apps.youtube.kids" to "YouTube Kids",
        "org.videolan.vlc" to "VLC",
        "com.maxmpz.audioplayer" to "Poweramp",
        "com.motorola.motomusic" to "Moto Música",
    )

    /** Pacotes conhecidos (também declarados em `<queries>` no manifesto). */
    val packages: Set<String> get() = names.keys

    fun labelFor(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        names[packageName]?.let { return it }
        // Ex.: "com.exemplo.meuplayer" -> "meuplayer"; "com.x:servico" -> "x"
        val base = packageName.substringBefore(':').substringAfterLast('.')
        return base.ifBlank { null }
    }
}
