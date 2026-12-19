package com.slowcore.nativo.playback

import org.json.JSONObject

/** N5.1b: o que o arquivo da música diz sobre ela. [cover] é o nome da imagem reduzida guardada no aparelho. */
data class TrackDetails(val artist: String?, val cover: String?) {

    /** Os detalhes de um arquivo como ele estava ao ser lido: se o tamanho ou a data mudam, lê de novo. */
    data class Entry(val details: TrackDetails, val sizeBytes: Long, val modifiedMs: Long, val usedAtMs: Long)

    /** O que já foi lido, por música. Com o limite cheio, saem as que não tocam há mais tempo. */
    class Cache(entries: Map<String, Entry> = emptyMap()) {
        private val map = LinkedHashMap(entries)

        fun entries(): Map<String, Entry> = LinkedHashMap(map)

        fun get(uri: String, sizeBytes: Long, modifiedMs: Long): Entry? =
            map[uri]?.takeIf { it.sizeBytes == sizeBytes && it.modifiedMs == modifiedMs }

        fun put(uri: String, entry: Entry) {
            map[uri] = entry
            if (map.size > MAX_ENTRIES) {
                map.entries.sortedBy { it.value.usedAtMs }.take(map.size - MAX_ENTRIES).map { it.key }.forEach(map::remove)
            }
        }

        fun covers(): Set<String> = map.values.mapNotNull { it.details.cover }.toSet()

        fun toJson(): String = JSONObject().apply {
            put("version", VERSION)
            put(
                "entries",
                JSONObject().apply {
                    map.forEach { (uri, e) ->
                        put(
                            uri,
                            JSONObject().putOpt("artist", e.details.artist).putOpt("cover", e.details.cover)
                                .put("size", e.sizeBytes).put("modified", e.modifiedMs).put("used", e.usedAtMs),
                        )
                    }
                },
            )
        }.toString()

        companion object {
            const val VERSION = 1
            const val MAX_ENTRIES = 500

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
                        val cover = e.optString("cover").ifEmpty { null }
                        if (cover != null && !COVER_NAME.matches(cover)) continue
                        out[uri] = Entry(
                            TrackDetails(cleanArtist(e.optString("artist")), cover),
                            e.optLong("size", -1),
                            e.optLong("modified", -1),
                            e.optLong("used"),
                        )
                    }
                    Cache(out)
                }.getOrDefault(Cache())
            }
        }
    }

    companion object {
        /** A maior dimensão da imagem guardada, como na notificação do app antigo. */
        const val COVER_SIDE_PX = 640

        /** Imagens maiores que isto ficam de fora: abrir uma assim pode esgotar a memória do celular. */
        private const val MAX_PIXELS = 64_000_000L

        private val COVER_NAME = Regex("[0-9a-f]{32}\\.jpg")
        private val NO_ARTIST = setOf("<unknown>", "unknown", "unknown artist", "artista desconhecido")

        /** O artista como mostrar; null quando o arquivo não diz nada de útil. */
        fun cleanArtist(raw: String?): String? {
            val clean = raw?.replace(Regex("[\\s\\p{Cntrl}]+"), " ")?.trim().orEmpty()
            return clean.takeIf { it.isNotEmpty() && it.lowercase() !in NO_ARTIST }
        }

        /** De quantos em quantos pontos ler a imagem para ela já sair perto do tamanho final; null = não dá para usar. */
        fun sampleSize(width: Int, height: Int, target: Int = COVER_SIDE_PX): Int? {
            if (width <= 0 || height <= 0 || width.toLong() * height > MAX_PIXELS) return null
            var sample = 1
            while (maxOf(width, height) / (sample * 2) >= target) sample *= 2
            return sample
        }

        /** O tamanho final, sem esticar imagem pequena nem mudar a proporção. */
        fun fit(width: Int, height: Int): Pair<Int, Int> {
            val side = maxOf(width, height)
            if (side <= COVER_SIDE_PX) return width to height
            fun scale(v: Int) = Math.round(v.toDouble() * COVER_SIDE_PX / side).toInt().coerceAtLeast(1)
            return scale(width) to scale(height)
        }
    }
}
