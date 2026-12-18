package com.slowcore.nativo.playback

import com.slowcore.core.audio.TrackLoudness
import org.json.JSONObject

/**
 * N4.7b: o "mesmo volume" do app antigo (ligado por padrão): cada música é medida uma vez (volume em
 * LUFS e pico) e toca com o ganho que a leva a −14 LUFS sem passar de −1 dBFS ([TrackLoudness]).
 * Aqui ficam as partes sem Android: o rótulo do botão e o que fica guardado de cada música.
 */
object SameVolume {
    /** Como o botão do app antigo: "Mesmo volume: Desligado", "…: Ligado" (sem medida) ou "…: +2,1 dB". */
    fun label(enabled: Boolean, gainDb: Double?): String = when {
        !enabled -> "Mesmo volume: Desligado"
        gainDb == null || !gainDb.isFinite() -> "Mesmo volume: Ligado"
        else -> "Mesmo volume: " + TrackLoudness.gainLabel(gainDb)
    }

    /** A medida guardada de uma música; `sizeBytes` diz se o arquivo ainda é o mesmo. */
    data class Entry(val lufs: Double, val peak: Double, val sizeBytes: Long, val usedAtMs: Long) {
        val gainDb: Double get() = TrackLoudness.gainDb(lufs, peak)
    }

    /** As medidas guardadas, pelo endereço da música (as mais antigas saem depois de [MAX_ENTRIES]). */
    class Cache(entries: Map<String, Entry> = emptyMap()) {
        private val map = LinkedHashMap(entries)

        val size: Int get() = map.size

        fun entries(): Map<String, Entry> = LinkedHashMap(map)

        /** A medida, se o arquivo tem o mesmo tamanho de quando foi medido. */
        fun get(uri: String, sizeBytes: Long): Entry? = map[uri]?.takeIf { it.sizeBytes == sizeBytes }

        fun put(uri: String, entry: Entry) {
            map[uri] = entry
            if (map.size > MAX_ENTRIES) {
                map.entries.sortedBy { it.value.usedAtMs }.take(map.size - MAX_ENTRIES).forEach { map.remove(it.key) }
            }
        }

        fun toJson(): String = JSONObject().apply {
            put("version", VERSION)
            put("entries", JSONObject().apply {
                map.forEach { (uri, e) ->
                    put(uri, JSONObject().put("lufs", e.lufs).put("peak", e.peak).put("size", e.sizeBytes).put("used", e.usedAtMs))
                }
            })
        }.toString()

        companion object {
            const val VERSION = 1
            const val MAX_ENTRIES = 2000

            /** Lê o que foi guardado; qualquer coisa estranha vira "nada guardado". */
            fun fromJson(json: String?): Cache {
                if (json.isNullOrBlank()) return Cache()
                return runCatching {
                    val o = JSONObject(json)
                    if (o.optInt("version") != VERSION) return Cache()
                    val entries = o.getJSONObject("entries")
                    val out = LinkedHashMap<String, Entry>()
                    for (uri in entries.keys()) {
                        val e = entries.optJSONObject(uri) ?: continue
                        val lufs = e.optDouble("lufs")
                        val peak = e.optDouble("peak")
                        if (!lufs.isFinite() || !peak.isFinite() || peak < 0) continue
                        out[uri] = Entry(lufs, peak, e.optLong("size", -1), e.optLong("used"))
                    }
                    Cache(out)
                }.getOrDefault(Cache())
            }
        }
    }
}
