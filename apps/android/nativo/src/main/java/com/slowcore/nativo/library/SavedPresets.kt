package com.slowcore.nativo.library

import com.slowcore.core.presets.AudioClamp
import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.CustomPreset
import com.slowcore.nativo.playback.CustomPresetJson
import java.time.Instant
import java.util.UUID

/**
 * N5.3c: os presets salvos pela pessoa. Ficam no mesmo lugar e no mesmo formato do app antigo (`SharedPresetStore`), que
 * é de onde o backup lê. Cada mudança parte do que está guardado agora. Chamar fora da linha da tela.
 */
class SavedPresets(private val load: () -> String, private val write: (String) -> Boolean) {
    fun list(): List<CustomPreset> = CustomPresetJson.readList(load())

    /** Cria ([id] null) ou altera, mantendo o lugar e a data; se ele já saiu da lista, volta para ela. Nome vazio não vale. */
    fun save(id: String?, name: String, family: String, settings: AudioSettings): CustomPreset {
        val cleanName = name.trim().take(CustomPreset.MAX_NAME_LENGTH).trim()
        require(cleanName.isNotEmpty() && family in CustomPreset.families)
        val all = list()
        val old = all.firstOrNull { it.id == id }
        val preset = CustomPreset(
            id = id ?: "custom-${UUID.randomUUID()}",
            name = cleanName,
            family = family,
            createdAt = old?.createdAt ?: CustomPresetJson.isoDate(Instant.now()),
            settings = AudioClamp.clamp(CustomPreset.pure(settings)),
        )
        val next = if (old == null) all + preset else all.map { if (it.id == preset.id) preset else it }
        check(next.size <= MAX_PRESETS && write(CustomPresetJson.writeList(next)))
        return preset
    }

    /** N5.3d: os do arquivo entram; um com o mesmo id troca o que estava aqui. Devolve quantos foram trocados. */
    fun merge(incoming: List<CustomPreset>): Int {
        val merged = LinkedHashMap<String, CustomPreset>()
        list().associateByTo(merged) { it.id }
        val before = merged.keys.toSet()
        for (p in incoming) merged[p.id] = p.copy(settings = AudioClamp.clamp(CustomPreset.pure(p.settings)))
        if (merged.size > MAX_PRESETS) throw CustomPresetJson.FileException("Cabem até $MAX_PRESETS presets. Nada foi mudado.")
        check(write(CustomPresetJson.writeList(merged.values.toList())))
        return incoming.map { it.id }.toSet().count { it in before }
    }

    fun delete(id: String) {
        check(write(CustomPresetJson.writeList(list().filter { it.id != id })))
    }

    companion object {
        /** O mesmo teto do backup (`LocalBackupArchive.MAX_PRESETS`): todos os salvos cabem nele. */
        const val MAX_PRESETS = 200
    }
}
