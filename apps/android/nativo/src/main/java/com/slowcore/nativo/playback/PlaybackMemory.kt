package com.slowcore.nativo.playback

import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.CustomPreset
import org.json.JSONArray
import org.json.JSONObject

/**
 * N4.1c: o que o app lembra para continuar de onde parou ao reabrir: a fila (endereço e título de
 * cada música), qual música, a posição, a repetição da música, o efeito (velocidade e ambientes), o "mesmo volume" e a passagem suave. O trecho A–B não é lembrado: ele
 * vale para a música que estava tocando quando foi marcado.
 */
data class PlaybackMemory(
    val items: List<Item> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val repeatTrack: Boolean = false,
    /** N4.2b: o preset de velocidade escolhido (vale para todas as músicas). */
    val speedPresetId: String = SpeedChoice.NORMAL,
    /** N4.6d: os ambientes misturados ao preset de velocidade (0, 1 ou 2). */
    val ambienceIds: List<String> = emptyList(),
    /** N4.10b: modo Automático (ligado por padrão, como no app antigo). */
    val auto: Boolean = true,
    /** N5.3b: os ajustes do "Personalizado"; null = vale o preset. */
    val custom: AudioSettings? = null,
    /** N5.3c: o preset salvo que estava tocando; null = vale o preset do catálogo. */
    val saved: CustomPreset? = null,
    /** N4.7b: "mesmo volume" entre as músicas (ligado por padrão, como no app antigo). */
    val sameVolume: Boolean = true,
    /** N4.7c3: a passagem suave (desligada por padrão, 4 s). */
    val crossfade: CrossfadeSetting = CrossfadeSetting(),
    /** N5.1a: com o aleatório ligado, a ordem de antes (posições em [items]); null = desligado. */
    val originalOrder: List<Int>? = null,
) {
    data class Item(val uri: String, val title: String)

    val isEmpty: Boolean get() = items.isEmpty()

    fun toJson(): String = JSONObject().apply {
        put("version", VERSION)
        put("index", index)
        put("positionMs", positionMs)
        put("repeatTrack", repeatTrack)
        put("speedPresetId", speedPresetId)
        put("ambienceIds", JSONArray().apply { ambienceIds.forEach { put(it) } })
        put("auto", auto)
        custom?.let { put("custom", AudioSettingsJson.write(it)) }
        saved?.let { put("saved", CustomPresetJson.write(it)) }
        put("sameVolume", sameVolume)
        put("crossfade", crossfade.enabled)
        put("crossfadeSeconds", crossfade.seconds)
        originalOrder?.let { put("originalOrder", JSONArray(it)) }
        put("items", JSONArray().apply { items.forEach { put(JSONObject().put("uri", it.uri).put("title", it.title)) } })
    }.toString()

    /**
     * Tira da fila as músicas que o app não pode mais abrir (arquivo apagado ou acesso revogado),
     * mantendo a música atual quando ela continua lá; se ela saiu, começa do zero na seguinte.
     */
    fun keepOnly(canOpen: (String) -> Boolean): PlaybackMemory {
        val kept = items.withIndex().filter { canOpen(it.value.uri) }
        if (kept.isEmpty()) return EMPTY.copy(speedPresetId = speedPresetId, ambienceIds = ambienceIds, auto = auto, custom = custom, saved = saved, sameVolume = sameVolume, crossfade = crossfade)
        val newIndex = kept.withIndex().associate { it.value.index to it.index }
        val order = originalOrder?.mapNotNull(newIndex::get)
        val sameIndex = kept.indexOfFirst { it.index == index }
        if (sameIndex >= 0) return copy(items = kept.map { it.value }, index = sameIndex, originalOrder = order)
        val next = kept.indexOfFirst { it.index > index }.takeIf { it >= 0 } ?: 0
        return copy(items = kept.map { it.value }, index = next, positionMs = 0, originalOrder = order)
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
                val speedPresetId = o.optString("speedPresetId").ifBlank { SpeedChoice.NORMAL }
                val ambienceIds = o.optJSONArray("ambienceIds")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } } }.orEmpty()
                val auto = o.optBoolean("auto", true)
                val custom = AudioSettingsJson.read(o.optString("custom"))
                val saved = CustomPresetJson.read(o.optString("saved"))
                val sameVolume = o.optBoolean("sameVolume", true)
                val crossfade = CrossfadeSetting(
                    enabled = o.optBoolean("crossfade", false),
                    seconds = CrossfadeSetting.clampSeconds(o.optDouble("crossfadeSeconds", CrossfadeSetting.DEFAULT_SECONDS.toDouble())),
                )
                val effectOnly = EMPTY.copy(speedPresetId = speedPresetId, ambienceIds = ambienceIds, auto = auto, custom = custom, saved = saved, sameVolume = sameVolume, crossfade = crossfade)
                val array = o.optJSONArray("items") ?: return effectOnly
                val order = o.optJSONArray("originalOrder")?.let { a -> (0 until a.length()).map { a.optInt(it, -1) } }
                val items = (0 until array.length()).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val uri = item.optString("uri").trim()
                    if (uri.isEmpty()) null else Item(uri, item.optString("title").ifBlank { PlayerFormat.titleFromFileName(null) })
                }
                if (items.isEmpty()) return effectOnly
                PlaybackMemory(
                    items = items,
                    index = o.optInt("index").coerceIn(0, items.lastIndex),
                    positionMs = o.optLong("positionMs").coerceAtLeast(0),
                    repeatTrack = o.optBoolean("repeatTrack"),
                    speedPresetId = speedPresetId,
                    ambienceIds = ambienceIds,
                    auto = auto,
                    custom = custom,
                    saved = saved,
                    sameVolume = sameVolume,
                    crossfade = crossfade,
                    originalOrder = order?.takeIf { it.sorted() == items.indices.toList() },
                )
            }.getOrDefault(EMPTY)
        }
    }
}
