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

    // ---- arquivo trocado com a extensão e o app antigo (N5.3d) ----

    /** `serializePresetJson`. */
    fun writeFile(presets: List<CustomPreset>, now: Instant): String = JSONObject().apply {
        put("schemaVersion", FILE_VERSION)
        put("app", FILE_APP)
        put("exportedAt", isoDate(now))
        put("presets", JSONArray().apply { presets.forEach { put(toJson(it)) } })
    }.toString(2)

    /** O arquivo não serve; [message] diz o motivo para a pessoa. */
    class FileException(override val message: String) : Exception(message)

    /** `parsePresetJson`: um preset estragado recusa o arquivo todo, para nada sumir em silêncio. */
    fun readFile(text: String): List<CustomPreset> {
        val clean = text.removePrefix("\uFEFF")
        if (clean.isBlank()) throw FileException("O arquivo está vazio.")
        val root = runCatching { JSONObject(clean) }.getOrNull() ?: throw FileException("Este não é um arquivo de presets do SlowCore.")
        if (root.opt("app") != FILE_APP) throw FileException("Este não é um arquivo de presets do SlowCore.")
        if ((root.opt("schemaVersion") as? Number)?.toDouble() != FILE_VERSION.toDouble()) {
            throw FileException("O arquivo é de outra versão do SlowCore, que este app não conhece.")
        }
        val exportedAt = date(root, Instant.now()) { "O arquivo tem uma data que não vale." }
        val array = root.optJSONArray("presets")
        if (array == null || array.length() == 0) throw FileException("O arquivo não tem nenhum preset.")
        return (0 until array.length()).map { i ->
            val broken = { "O preset ${i + 1} do arquivo está estragado. Nada foi mudado." }
            val o = array.optJSONObject(i) ?: throw FileException(broken())
            // aqui a categoria e a data estranhas também recusam, como no pacote
            if (!o.isNull("family") && o.opt("family") !in CustomPreset.families) throw FileException(broken())
            val created = date(o, exportedAt, "createdAt", broken)
            read(o)?.copy(createdAt = isoDate(created)) ?: throw FileException(broken())
        }
    }

    private fun date(o: JSONObject, missing: Instant, name: String = "exportedAt", problem: () -> String): Instant =
        if (!o.has(name)) missing
        else runCatching { OffsetDateTime.parse(o.get(name) as String).toInstant() }.getOrNull() ?: throw FileException(problem())

    private const val FILE_VERSION = 1
    private const val FILE_APP = "slowcore-studio"

    /** Os que não valem ficam de fora; texto estranho vira lista vazia. */
    fun readList(json: String?): List<CustomPreset> {
        val array = runCatching { JSONArray(json.orEmpty()) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::read) }.distinctBy { it.id }
    }
}
