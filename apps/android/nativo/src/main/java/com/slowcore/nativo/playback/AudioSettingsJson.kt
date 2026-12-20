package com.slowcore.nativo.playback

import com.slowcore.core.presets.AudioClamp
import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.PresetCatalog
import org.json.JSONObject

/** N5.3b: os ajustes em texto, no formato do pacote e do app antigo (`AudioSettings`). O que se lê sai dentro dos limites. */
object AudioSettingsJson {
    fun write(s: AudioSettings): String = JSONObject().apply {
        put("presetId", s.presetId)
        put("enabled", s.enabled)
        put("speed", s.speed)
        put("preservePitch", s.preservePitch)
        put("pitchSemitones", s.pitchSemitones)
        put("reverbRoom", s.reverbRoom)
        put("reverbWet", s.reverbWet)
        put("bassBoostDb", s.bassBoostDb)
        put("midGainDb", s.midGainDb)
        put("trebleGainDb", s.trebleGainDb)
        put("highPassHz", s.highPassHz)
        put("lowPassHz", s.lowPassHz)
        put("saturation", s.saturation)
        put("pan8dEnabled", s.pan8dEnabled)
        put("pan8dRateHz", s.pan8dRateHz)
        // como no pacote, estes só aparecem quando valem alguma coisa
        s.ambienceId?.let { put("ambienceId", it) }
        s.secondAmbienceId?.let { put("secondAmbienceId", it) }
        for ((name, value) in listOf("wowFlutter" to s.wowFlutter, "tapeHiss" to s.tapeHiss, "rainLevel" to s.rainLevel, "stormLevel" to s.stormLevel)) {
            if (value > 0) put(name, value)
        }
    }.toString()

    /** null se o texto não for um ajuste; um campo estranho ou ausente vira o padrão dele. */
    fun read(json: String?): AudioSettings? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(json)
            val base = PresetCatalog.byId(SpeedChoice.NORMAL)!!.settings
            fun text(name: String) = (o.opt(name) as? String)?.takeIf { it.isNotBlank() }
            fun flag(name: String, default: Boolean) = o.opt(name) as? Boolean ?: default
            fun number(name: String) = (o.opt(name) as? Number)?.toDouble() ?: Double.NaN
            AudioClamp.clamp(
                AudioSettings(
                    presetId = text("presetId") ?: base.presetId,
                    enabled = flag("enabled", base.enabled),
                    speed = number("speed"),
                    preservePitch = flag("preservePitch", base.preservePitch),
                    pitchSemitones = number("pitchSemitones"),
                    reverbRoom = text("reverbRoom") ?: base.reverbRoom,
                    reverbWet = number("reverbWet"),
                    bassBoostDb = number("bassBoostDb"),
                    midGainDb = number("midGainDb"),
                    trebleGainDb = number("trebleGainDb"),
                    highPassHz = number("highPassHz"),
                    lowPassHz = number("lowPassHz"),
                    saturation = number("saturation"),
                    pan8dEnabled = flag("pan8dEnabled", base.pan8dEnabled),
                    pan8dRateHz = number("pan8dRateHz"),
                    ambienceId = text("ambienceId"),
                    secondAmbienceId = text("secondAmbienceId"),
                    wowFlutter = number("wowFlutter"),
                    tapeHiss = number("tapeHiss"),
                    rainLevel = number("rainLevel"),
                    stormLevel = number("stormLevel"),
                ),
            )
        }.getOrNull()
    }
}
