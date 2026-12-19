package com.slowcore.nativo.playback

import com.slowcore.core.audio.TrackLoudness
import com.slowcore.core.audio.TrackRhythm
import com.slowcore.core.audio.TrackWaveform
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

    /**
     * A medida guardada de uma música; `sizeBytes` diz se o arquivo ainda é o mesmo. N4.10a: [rhythm] é o
     * ritmo e o timbre; null nas medidas de antes da N4.10 (a música é analisada de novo, com o volume já valendo).
     * N5.1c: [wave] é a onda ([TrackWaveform.encode]); null nas medidas de antes, com a mesma regra.
     */
    data class Entry(
        val lufs: Double,
        val peak: Double,
        val sizeBytes: Long,
        val usedAtMs: Long,
        val rhythm: TrackRhythm.Result? = null,
        val wave: String? = null,
    ) {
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
                    put(
                        uri,
                        JSONObject().put("lufs", e.lufs).put("peak", e.peak).put("size", e.sizeBytes).put("used", e.usedAtMs)
                            .putOpt(RHYTHM_KEY, e.rhythm?.let(::rhythmToJson)).putOpt("wave", e.wave),
                    )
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
                        val wave = e.optString("wave").takeIf { TrackWaveform.decode(it) != null }
                        out[uri] = Entry(lufs, peak, e.optLong("size", -1), e.optLong("used"), rhythmFromJson(e.optJSONObject(RHYTHM_KEY)), wave)
                    }
                    Cache(out)
                }.getOrDefault(Cache())
            }

            /** Muda quando a análise muda: as guardadas com o nome antigo são refeitas (o volume continua valendo). */
            private const val RHYTHM_KEY = "rhythm2"

            private fun rhythmToJson(r: TrackRhythm.Result) = JSONObject().apply {
                putOpt("bpm", r.rhythm.bpm)
                put("confidence", r.rhythm.confidence)
                r.timbre?.let {
                    put("subBass", it.subBassPct)
                    put("muddiness", it.muddinessPct)
                    put("sibilance", it.sibilancePct)
                    put("brightness", it.brightnessHz)
                }
            }

            /** null se não houver ou se algo estiver estranho: a música é analisada de novo. */
            private fun rhythmFromJson(o: JSONObject?): TrackRhythm.Result? {
                if (o == null) return null
                val confidence = o.optDouble("confidence")
                val bpm = if (o.has("bpm")) o.optInt("bpm") else null
                if (!confidence.isFinite() || (bpm != null && bpm <= 0)) return null
                val bands = listOf("subBass", "muddiness", "sibilance", "brightness")
                val timbre = if (bands.none { o.has(it) }) {
                    null
                } else {
                    val v = bands.map { o.optDouble(it) }
                    if (v.any { !it.isFinite() }) return null
                    TrackRhythm.Timbre(v[0], v[1], v[2], v[3])
                }
                return TrackRhythm.Result(TrackRhythm.Rhythm(bpm, confidence), timbre)
            }
        }
    }
}
