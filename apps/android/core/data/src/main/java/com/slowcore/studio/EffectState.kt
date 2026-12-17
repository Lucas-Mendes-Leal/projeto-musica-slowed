package com.slowcore.studio

import com.slowcore.studio.audiofx.AmbienceMixRules
import java.util.Locale
import org.json.JSONException
import org.json.JSONObject

/**
 * Fase 11 (Etapa 11.2): estado atual do efeito informado pela página em execução no app
 * (espelha `apps/extension/src/android/effectState.ts`), lido pela Bolha Flutuante.
 */
data class EffectState(
    val presetId: String = DEFAULT_PRESET_ID,
    val enabled: Boolean = false,
    val speed: Float = 1f,
    val ambiences: List<String> = emptyList(),
    val blockedAmbiences: Map<String, String> = emptyMap(),
    val effectsLimited: Boolean = false,
) {
    /** Rótulo curto da velocidade para a bolha recolhida (ex.: `0.85x`). */
    val speedLabel: String
        get() = String.format(Locale.ROOT, "%.2fx", speed)

    fun blockedReason(ambienceId: String): String? = blockedAmbiences[ambienceId]

    companion object {
        const val DEFAULT_PRESET_ID = "normal"

        val OFFICIAL_PRESET_IDS: Set<String> = setOf(
            "normal",
            "slowed-reverb",
            "super-slowed",
            "ultra-slowed",
            "daycore",
            "nightcore",
            "sped-up",
            "lofi",
            "muffled",
            "underwater",
            "vintage-radio",
            "bass-boost",
            "8d-audio",
            "empty-mall",
            "concert-hall",
            "phonk-drive",
            "cassette",
            "rain",
            "storm",
        )

        val VALID_PRESET_IDS: Set<String> = OFFICIAL_PRESET_IDS + "custom"

        val EMPTY = EffectState()

        fun isOfficialPresetId(id: String?): Boolean = id != null && id in OFFICIAL_PRESET_IDS

        fun isAmbiencePresetId(id: String?): Boolean = id != null && AmbienceMixRules.isAmbience(id)

        /** Devolve null se o JSON recebido da página for inválido. */
        fun parse(json: String): EffectState? = try {
            val obj = JSONObject(json)
            val enabled = obj.optBoolean("enabled", false)
            val rawPreset = obj.optString("presetId", DEFAULT_PRESET_ID)
            val presetId = when {
                !enabled -> DEFAULT_PRESET_ID
                rawPreset in VALID_PRESET_IDS -> rawPreset
                else -> DEFAULT_PRESET_ID
            }
            val rawSpeed = obj.optDouble("speed", 1.0)
            val speed = if (!enabled) {
                1f
            } else if (rawSpeed.isFinite() && rawSpeed in 0.25..4.0) {
                rawSpeed.toFloat()
            } else {
                1f
            }
            val effectsLimited = obj.optBoolean("effectsLimited", false)

            val ambiences = if (!enabled || effectsLimited) {
                emptyList()
            } else {
                val arr = obj.optJSONArray("ambiences")
                if (arr == null) {
                    emptyList()
                } else {
                    buildList {
                        for (i in 0 until arr.length()) {
                            val id = arr.optString(i, "")
                            if (isAmbiencePresetId(id) && id !in this) {
                                add(id)
                                if (size >= 2) break
                            }
                        }
                    }
                }
            }

            val blockedObj = obj.optJSONObject("blockedAmbiences")
            val blocked = buildMap {
                if (blockedObj != null) {
                    val keys = blockedObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (!isAmbiencePresetId(key)) continue
                        val reason = blockedObj.optString(key, "").trim().take(200)
                        if (reason.isNotEmpty()) {
                            put(key, reason)
                        }
                    }
                }
            }

            EffectState(
                presetId = presetId,
                enabled = enabled,
                speed = speed,
                ambiences = ambiences,
                blockedAmbiences = blocked,
                effectsLimited = effectsLimited,
            )
        } catch (_: JSONException) {
            null
        }
    }
}
