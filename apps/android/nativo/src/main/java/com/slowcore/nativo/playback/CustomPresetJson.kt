package com.slowcore.nativo.playback

import com.slowcore.core.presets.CustomPreset
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONObject

/** N5.3c: os presets salvos em texto, no formato do app antigo; o que se lê segue `sanitizeCustomPresetRecord`. */
object CustomPresetJson {
    private val isoFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    /** Como o `toISOString()` do JavaScript. */
    fun isoDate(instant: Instant): String = isoFormat.format(instant)

    fun write(preset: CustomPreset): String = toJson(preset).toString()

    fun writeList(presets: List<CustomPreset>): String = JSONArray().apply { presets.forEach { put(toJson(it)) } }.toString()

    private fun toJson(p: CustomPreset) = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        p.family?.let { put("family", it) }
        put("createdAt", p.createdAt)
        put("settings", JSONObject(AudioSettingsJson.write(p.settings)))
    }

    /** null se não for um preset: sem id, sem nome de 1 a 60 letras ou sem os ajustes. */
    fun read(json: String?): CustomPreset? = if (json.isNullOrBlank()) null else runCatching { read(JSONObject(json)) }.getOrNull()

    private fun read(o: JSONObject): CustomPreset? {
        val id = (o.opt("id") as? String)?.trim().orEmpty()
        val name = (o.opt("name") as? String)?.trim().orEmpty()
        if (id.isEmpty() || name.isEmpty() || name.length > CustomPreset.MAX_NAME_LENGTH) return null
        val settings = AudioSettingsJson.read(o.optJSONObject("settings")?.toString() ?: return null) ?: return null
        val created = runCatching { OffsetDateTime.parse(o.getString("createdAt")).toInstant() }.getOrElse { Instant.now() }
        return CustomPreset(
            id = id,
            name = name,
            family = (o.opt("family") as? String)?.takeIf { it in CustomPreset.families },
            createdAt = isoDate(created),
            settings = settings.copy(ambienceId = null, secondAmbienceId = null),
        )
    }

    /** Os que não valem ficam de fora; texto estranho vira lista vazia. */
    fun readList(json: String?): List<CustomPreset> {
        val array = runCatching { JSONArray(json.orEmpty()) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::read) }.distinctBy { it.id }
    }
}
