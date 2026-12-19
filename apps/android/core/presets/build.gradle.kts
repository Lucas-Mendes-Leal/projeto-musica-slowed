import groovy.json.JsonSlurper

// Fase 18 · N2.2: catálogo de presets do app nativo, GERADO a cada build a partir de
// packages/audio-presets/schema (a fonte única do projeto). Ninguém edita o Kotlin gerado.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val schemaDir: File = rootProject.file("../../packages/audio-presets/schema")
val generatedDir = layout.buildDirectory.dir("generated/presets/kotlin")

android {
    namespace = "com.slowcore.core.presets"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    sourceSets["main"].java.srcDir(generatedDir)
    testOptions {
        unitTests.all { it.systemProperty("slowcore.schemaDir", schemaDir.absolutePath) }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // org.json real nos testes JVM (o android.jar só traz stubs)
    testImplementation("org.json:json:20240303")
}

fun kStr(value: Any?): String =
    "\"" + value.toString()
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("$", "\\$")
        .replace("\n", "\\n") + "\""

fun kNum(value: Any?): String = (value as Number).toDouble().toString()

fun kStrOrNull(value: Any?): String = if (value == null) "null" else kStr(value)

@Suppress("UNCHECKED_CAST")
fun kSettings(s: Map<String, Any?>): String = buildString {
    append("AudioSettings(")
    append("presetId = ${kStr(s["presetId"])}, ")
    append("enabled = ${s["enabled"]}, ")
    append("speed = ${kNum(s["speed"])}, ")
    append("preservePitch = ${s["preservePitch"]}, ")
    append("pitchSemitones = ${kNum(s["pitchSemitones"])}, ")
    append("reverbRoom = ${kStr(s["reverbRoom"])}, ")
    append("reverbWet = ${kNum(s["reverbWet"])}, ")
    append("bassBoostDb = ${kNum(s["bassBoostDb"])}, ")
    append("midGainDb = ${kNum(s["midGainDb"])}, ")
    append("trebleGainDb = ${kNum(s["trebleGainDb"])}, ")
    append("highPassHz = ${kNum(s["highPassHz"])}, ")
    append("lowPassHz = ${kNum(s["lowPassHz"])}, ")
    append("saturation = ${kNum(s["saturation"])}, ")
    append("pan8dEnabled = ${s["pan8dEnabled"]}, ")
    append("pan8dRateHz = ${kNum(s["pan8dRateHz"])}, ")
    append("ambienceId = ${kStrOrNull(s["ambienceId"])}, ")
    append("secondAmbienceId = ${kStrOrNull(s["secondAmbienceId"])}, ")
    append("wowFlutter = ${kNum(s["wowFlutter"] ?: 0)}, ")
    append("tapeHiss = ${kNum(s["tapeHiss"] ?: 0)}, ")
    append("rainLevel = ${kNum(s["rainLevel"] ?: 0)}, ")
    append("stormLevel = ${kNum(s["stormLevel"] ?: 0)}")
    append(")")
}

val generatePresetCatalog by tasks.registering {
    description = "Gera o catálogo Kotlin de presets a partir de packages/audio-presets/schema"
    val presetsFile = File(schemaDir, "official-presets.json")
    val limitsFile = File(schemaDir, "audio-limits.json")
    inputs.files(presetsFile, limitsFile)
    outputs.dir(generatedDir)
    doLast {
        @Suppress("UNCHECKED_CAST")
        val presets = JsonSlurper().parse(presetsFile) as List<Map<String, Any?>>
        @Suppress("UNCHECKED_CAST")
        val data = JsonSlurper().parse(limitsFile) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val code = buildString {
            appendLine("// GERADO por :core:presets:generatePresetCatalog a partir de")
            appendLine("// packages/audio-presets/schema/{official-presets,audio-limits}.json. NÃO EDITAR.")
            appendLine("package com.slowcore.core.presets")
            appendLine()
            appendLine("internal object GeneratedPresetData {")
            appendLine("    const val SCHEMA_VERSION: Int = ${data["schemaVersion"]}")
            appendLine()
            appendLine("    val PRESETS: List<PresetDefinition> = listOf(")
            for (p in presets) {
                val bpm = p["autoBpm"] as Map<String, Any?>?
                val bpmCode = if (bpm == null) "null" else
                    "AutoBpmRange(direction = ${kStr(bpm["direction"])}, referenceSlowBpm = ${kNum(bpm["referenceSlowBpm"])}, " +
                        "referenceFastBpm = ${kNum(bpm["referenceFastBpm"])}, minBpm = ${kNum(bpm["minBpm"])}, " +
                        "idealBpm = ${kNum(bpm["idealBpm"])}, maxBpm = ${kNum(bpm["maxBpm"])}, " +
                        "minSpeed = ${kNum(bpm["minSpeed"])}, maxSpeed = ${kNum(bpm["maxSpeed"])})"
                appendLine("        PresetDefinition(")
                appendLine("            id = ${kStr(p["id"])},")
                appendLine("            label = ${kStr(p["label"])},")
                appendLine("            shortLabel = ${kStr(p["shortLabel"])},")
                appendLine("            description = ${kStr(p["description"])},")
                appendLine("            family = ${kStr(p["family"])},")
                appendLine("            settings = ${kSettings(p["settings"] as Map<String, Any?>)},")
                appendLine("            autoBpm = $bpmCode,")
                appendLine("        ),")
            }
            appendLine("    )")
            appendLine()
            appendLine("    val LIMITS: Map<String, NumericLimit> = linkedMapOf(")
            for ((name, l) in data["limits"] as Map<String, Map<String, Any?>>) {
                val def = l["default"]?.let { kNum(it) } ?: "null"
                appendLine("        ${kStr(name)} to NumericLimit(min = ${kNum(l["min"])}, max = ${kNum(l["max"])}, default = $def),")
            }
            appendLine("    )")
            appendLine()
            val combo = data["combinationLimits"] as Map<String, Any?>
            appendLine("    val COMBINATION_LIMITS = CombinationLimits(maxReverbWet = ${kNum(combo["maxReverbWet"])}, " +
                "maxBassBoostDb = ${kNum(combo["maxBassBoostDb"])}, maxSaturation = ${kNum(combo["maxSaturation"])})")
            appendLine("    val DEFAULT_SETTINGS: AudioSettings = ${kSettings(data["defaultSettings"] as Map<String, Any?>)}")
            fun list(key: String) = (data[key] as List<Any?>).joinToString(", ") { kStr(it) }
            appendLine("    val SPEED_PRESET_IDS: List<String> = listOf(${list("speedPresetIds")})")
            appendLine("    val AMBIENCE_PRESET_IDS: List<String> = listOf(${list("ambiencePresetIds")})")
            appendLine("    val AMBIENCE_GROUP_ORDER: List<String> = listOf(${list("ambienceGroupOrder")})")
            appendLine("    val REVERB_ROOM_TYPES: List<String> = listOf(${list("reverbRoomTypes")})")
            appendLine("    val PRESET_FAMILIES: List<String> = listOf(${list("presetFamilies")})")
            appendLine("    val AMBIENCE_GROUPS: Map<String, List<String>> = linkedMapOf(")
            for ((g, ids) in data["ambienceGroups"] as Map<String, List<Any?>>) {
                appendLine("        ${kStr(g)} to listOf(${ids.joinToString(", ") { kStr(it) }}),")
            }
            appendLine("    )")
            appendLine("    val AMBIENCE_GROUP_LABELS: Map<String, String> = linkedMapOf(")
            for ((g, label) in data["ambienceGroupLabels"] as Map<String, Any?>) {
                appendLine("        ${kStr(g)} to ${kStr(label)},")
            }
            appendLine("    )")
            for ((name, key) in listOf("REVERB_ROOM_LABELS" to "reverbRoomLabels", "STATIC_PRESET_EXPLANATIONS" to "staticPresetExplanations")) {
                appendLine("    val $name: Map<String, String> = linkedMapOf(")
                for ((id, text) in data[key] as Map<String, Any?>) appendLine("        ${kStr(id)} to ${kStr(text)},")
                appendLine("    )")
            }
            appendLine("    val BLOCKED_AMBIENCE_PAIRS: List<BlockedAmbiencePair> = listOf(")
            for (b in data["blockedAmbiencePairs"] as List<Map<String, Any?>>) {
                appendLine("        BlockedAmbiencePair(a = ${kStr(b["a"])}, b = ${kStr(b["b"])}, reason = ${kStr(b["reason"])}),")
            }
            appendLine("    )")
            appendLine("}")
        }
        val out = generatedDir.get().file("com/slowcore/core/presets/GeneratedPresetData.kt").asFile
        out.parentFile.mkdirs()
        out.writeText(code)
    }
}

tasks.named("preBuild") { dependsOn(generatePresetCatalog) }
