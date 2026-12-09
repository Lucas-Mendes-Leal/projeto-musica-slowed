package com.slowcore.studio.audiofx

import android.content.Context
import org.json.JSONObject

/**
 * Catálogo oficial de presets exportado de packages/audio-presets
 * (assets/audio-presets.json, gerado por `npm run build:android-assets`).
 */
object PresetCatalog {
    const val ASSET_NAME = "audio-presets.json"

    fun load(context: Context): List<NativePresetSettings> =
        context.assets.open(ASSET_NAME).bufferedReader().use { parse(it.readText()) }

    fun parse(json: String): List<NativePresetSettings> {
        val root = JSONObject(json)
        val presets = root.getJSONArray("presets")
        return (0 until presets.length()).map { index ->
            val item = presets.getJSONObject(index)
            val s = item.getJSONObject("settings")
            NativePresetSettings(
                id = item.getString("id"),
                label = item.optString("label", item.getString("id")),
                shortLabel = item.optString("shortLabel", item.optString("label", item.getString("id"))),
                family = item.optString("family", "neutral"),
                enabled = s.optBoolean("enabled", true),
                speed = s.optDouble("speed", 1.0).toFloat(),
                reverbRoom = s.optString("reverbRoom", "none"),
                reverbWet = s.optDouble("reverbWet", 0.0).toFloat(),
                bassBoostDb = s.optDouble("bassBoostDb", 0.0).toFloat(),
                midGainDb = s.optDouble("midGainDb", 0.0).toFloat(),
                trebleGainDb = s.optDouble("trebleGainDb", 0.0).toFloat(),
                highPassHz = s.optDouble("highPassHz", 20.0).toFloat(),
                lowPassHz = s.optDouble("lowPassHz", 20000.0).toFloat(),
                saturation = s.optDouble("saturation", 0.0).toFloat(),
                pan8dEnabled = s.optBoolean("pan8dEnabled", false),
                preservePitch = s.optBoolean("preservePitch", true),
                pitchSemitones = s.optDouble("pitchSemitones", 0.0).toFloat(),
            )
        }
    }
}
