package com.slowcore.nativo.playback

import org.json.JSONArray
import org.json.JSONObject

/**
 * N4.1c: o que o app lembra para continuar de onde parou ao reabrir: a fila (endereço e título de
 * cada música), qual música, a posição e a repetição da música. O trecho A–B não é lembrado: ele
 * vale para a música que estava tocando quando foi marcado.
 */
data class PlaybackMemory(
    val items: List<Item> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val repeatTrack: Boolean = false,
) {
    data class Item(val uri: String, val title: String)

    val isEmpty: Boolean get() = items.isEmpty()

    fun toJson(): String = JSONObject().apply {
        put("version", VERSION)
        put("index", index)
        put("positionMs", positionMs)
        put("repeatTrack", repeatTrack)
        put("items", JSONArray().apply { items.forEach { put(JSONObject().put("uri", it.uri).put("title", it.title)) } })
    }.toString()

    /**
     * Tira da fila as músicas que o app não pode mais abrir (arquivo apagado ou acesso revogado),
     * mantendo a música atual quando ela continua lá; se ela saiu, começa do zero na seguinte.
     */
    fun keepOnly(canOpen: (String) -> Boolean): PlaybackMemory {
        val kept = items.withIndex().filter { canOpen(it.value.uri) }
        if (kept.isEmpty()) return EMPTY
        val sameIndex = kept.indexOfFirst { it.index == index }
        if (sameIndex >= 0) return copy(items = kept.map { it.value }, index = sameIndex)
        val next = kept.indexOfFirst { it.index > index }.takeIf { it >= 0 } ?: 0
        return copy(items = kept.map { it.value }, index = next, positionMs = 0)
    }

    companion object {
        const val VERSION = 1
        val EMPTY = PlaybackMemory()

        /** Lê o que foi guardado; qualquer coisa estranha vira "nada guardado". */
        fun fromJson(json: String?): PlaybackMemory {
            if (json.isNullOrBlank()) return EMPTY
            return runCatching {
                val o = JSONObject(json)
                if (o.optInt("version") != VERSION) return EMPTY
                val array = o.optJSONArray("items") ?: return EMPTY
                val items = (0 until array.length()).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val uri = item.optString("uri").trim()
                    if (uri.isEmpty()) null else Item(uri, item.optString("title").ifBlank { PlayerFormat.titleFromFileName(null) })
                }
                if (items.isEmpty()) return EMPTY
                PlaybackMemory(
                    items = items,
                    index = o.optInt("index").coerceIn(0, items.lastIndex),
                    positionMs = o.optLong("positionMs").coerceAtLeast(0),
                    repeatTrack = o.optBoolean("repeatTrack"),
                )
            }.getOrDefault(EMPTY)
        }
    }
}
