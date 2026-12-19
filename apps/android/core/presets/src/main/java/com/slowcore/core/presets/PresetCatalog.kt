package com.slowcore.core.presets

/** Catálogo oficial de presets e limites do app nativo (cópia gerada de packages/audio-presets). */
object PresetCatalog {
    val schemaVersion: Int get() = GeneratedPresetData.SCHEMA_VERSION
    val presets: List<PresetDefinition> get() = GeneratedPresetData.PRESETS
    val limits: Map<String, NumericLimit> get() = GeneratedPresetData.LIMITS
    val combinationLimits: CombinationLimits get() = GeneratedPresetData.COMBINATION_LIMITS
    val defaultSettings: AudioSettings get() = GeneratedPresetData.DEFAULT_SETTINGS
    val speedPresetIds: List<String> get() = GeneratedPresetData.SPEED_PRESET_IDS
    val ambiencePresetIds: List<String> get() = GeneratedPresetData.AMBIENCE_PRESET_IDS
    val ambienceGroups: Map<String, List<String>> get() = GeneratedPresetData.AMBIENCE_GROUPS
    val ambienceGroupOrder: List<String> get() = GeneratedPresetData.AMBIENCE_GROUP_ORDER
    val ambienceGroupLabels: Map<String, String> get() = GeneratedPresetData.AMBIENCE_GROUP_LABELS
    val blockedAmbiencePairs: List<BlockedAmbiencePair> get() = GeneratedPresetData.BLOCKED_AMBIENCE_PAIRS
    val reverbRoomTypes: List<String> get() = GeneratedPresetData.REVERB_ROOM_TYPES
    val presetFamilies: List<String> get() = GeneratedPresetData.PRESET_FAMILIES

    /** N4.10b: textos do modo Automático (nome de cada sala; explicação dos presets que não seguem o ritmo). */
    val reverbRoomLabels: Map<String, String> get() = GeneratedPresetData.REVERB_ROOM_LABELS
    val staticPresetExplanations: Map<String, String> get() = GeneratedPresetData.STATIC_PRESET_EXPLANATIONS

    private val byId: Map<String, PresetDefinition> by lazy { presets.associateBy { it.id } }

    fun byId(id: String): PresetDefinition? = byId[id]

    fun limit(name: String): NumericLimit =
        limits[name] ?: throw IllegalArgumentException("limite desconhecido: $name")
}
