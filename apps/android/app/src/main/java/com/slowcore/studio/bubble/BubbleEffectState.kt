package com.slowcore.studio.bubble

import com.slowcore.studio.audiofx.AudioEffectPresetMapper
import com.slowcore.studio.audiofx.AudioSessionInfo
import com.slowcore.studio.audiofx.NativeEffectPlan
import com.slowcore.studio.audiofx.NativePresetSettings
import com.slowcore.studio.audiofx.SessionSource
import kotlin.math.roundToInt

/** Um chip rápido da Bolha, ligado a um preset do catálogo oficial. */
data class BubbleChip(val presetId: String, val label: String)

/**
 * Estado da Bolha Flutuante (lógica pura, testável em JUnit): preset escolhido,
 * ajustes diretos de Eco e Graves e liga/desliga.
 */
class BubbleEffectState(
    catalog: List<NativePresetSettings>,
    initialPresetId: String = DEFAULT_PRESET_ID,
    initialEnabled: Boolean = true,
) {
    private val presets = catalog.associateBy { it.id }

    /** Chips do design (docs/design.md 6.3) que existem no catálogo. */
    val chips: List<BubbleChip> = CHIP_DEFINITIONS.filter { it.presetId in presets }

    var enabled: Boolean = initialEnabled
        private set

    /** Preset do chip selecionado (null = ajustado à mão pelos sliders). */
    var selectedPresetId: String? = null
        private set

    private var settings: NativePresetSettings

    init {
        require(presets.containsKey("normal")) { "Catálogo sem o preset Normal" }
        val start = presets[initialPresetId] ?: presets.getValue(DEFAULT_PRESET_ID.takeIf { it in presets } ?: "normal")
        settings = start
        selectedPresetId = start.id
    }

    val echoPercent: Int get() = (settings.reverbWet * 100f).roundToInt()
    val bassDb: Float get() = settings.bassBoostDb

    fun setEnabled(value: Boolean) {
        enabled = value
    }

    fun selectPreset(presetId: String): Boolean {
        val preset = presets[presetId] ?: return false
        settings = preset
        selectedPresetId = preset.id
        return true
    }

    /** Slider "Eco (Reverb)": 0–80 % (limite seguro de packages/audio-presets). */
    fun setEchoPercent(percent: Int) {
        val wet = percent.coerceIn(0, MAX_ECHO_PERCENT) / 100f
        val room = when {
            wet <= 0f -> settings.reverbRoom
            settings.reverbRoom == "none" -> "room"
            else -> settings.reverbRoom
        }
        settings = settings.copy(id = CUSTOM_ID, enabled = true, reverbWet = wet, reverbRoom = room)
        selectedPresetId = null
    }

    /** Slider "Graves": -6 a +10 dB (limite seguro de packages/audio-presets). */
    fun setBassDb(db: Float) {
        val clamped = ((db.coerceIn(MIN_BASS_DB, MAX_BASS_DB)) * 2f).roundToInt() / 2f
        settings = settings.copy(id = CUSTOM_ID, enabled = true, bassBoostDb = clamped)
        selectedPresetId = null
    }

    fun plan(): NativeEffectPlan =
        AudioEffectPresetMapper.map(settings.copy(enabled = enabled && settings.enabled))

    /** Nome curto do efeito atual (notificação e acessibilidade). */
    fun currentLabel(): String = selectedPresetId?.let { id ->
        chips.firstOrNull { it.presetId == id }?.label ?: presets[id]?.label
    } ?: "Ajuste manual"

    fun echoLabel(): String = "$echoPercent%"

    fun bassLabel(): String {
        val value = bassDb
        val text = if (value == value.roundToInt().toFloat()) {
            value.roundToInt().toString()
        } else {
            String.format(java.util.Locale.ROOT, "%.1f", value).replace('.', ',')
        }
        return if (value > 0f) "+$text dB" else "$text dB"
    }

    /** Aviso honesto: o que o preset escolhido faz no SlowCore mas não em outros apps. */
    fun ignoredFeaturesNotice(): String? {
        val ignored = plan().ignoredFeatures
        if (!enabled || ignored.isEmpty()) return null
        val list = if (ignored.size == 1) {
            ignored.single()
        } else {
            ignored.dropLast(1).joinToString(", ") + " e " + ignored.last()
        }
        return "No SlowCore este efeito também usa $list. Sobre outros apps: só Reverb e EQ."
    }

    fun toSnapshot(): Snapshot = Snapshot(
        presetId = selectedPresetId,
        enabled = enabled,
        echoPercent = echoPercent,
        bassDb = bassDb,
    )

    /** Restaura o que o usuário deixou da última vez. */
    fun restore(snapshot: Snapshot) {
        enabled = snapshot.enabled
        val preset = snapshot.presetId
        if (preset != null && selectPreset(preset)) return
        if (preset == null) {
            setEchoPercent(snapshot.echoPercent)
            setBassDb(snapshot.bassDb)
        }
    }

    data class Snapshot(
        val presetId: String?,
        val enabled: Boolean,
        val echoPercent: Int,
        val bassDb: Float,
    )

    companion object {
        const val DEFAULT_PRESET_ID = "slowed-reverb"
        const val CUSTOM_ID = "bubble-custom"
        const val MAX_ECHO_PERCENT = 80
        const val MIN_BASS_DB = -6f
        const val MAX_BASS_DB = 10f

        val CHIP_DEFINITIONS = listOf(
            BubbleChip("slowed-reverb", "Reverb Sala"),
            BubbleChip("bass-boost", "Bass Boost"),
            BubbleChip("lofi", "Lo-Fi Vinil"),
            BubbleChip("underwater", "Debaixo d'Água"),
            BubbleChip("vintage-radio", "Rádio Antigo"),
            BubbleChip("normal", "Normal"),
        )
    }
}

/** Texto da linha de detecção do card ("● Detectado: YouTube"). */
object BubbleDetectionText {
    enum class Tone { OK, WAITING }

    data class Line(val text: String, val tone: Tone)

    fun describe(target: AudioSessionInfo?, appLabel: String?): Line = when {
        target == null -> Line("Dê play (ou troque de faixa) no app de música", Tone.WAITING)
        target.source == SessionSource.GLOBAL_MIX -> Line("Mix global do aparelho", Tone.OK)
        target.source == SessionSource.ADVANCED ->
            Line("Detectado: ${appLabel ?: "player"} (avançado)", Tone.OK)
        else -> Line("Detectado: ${appLabel ?: "player"}", Tone.OK)
    }
}

/** Encaixe magnético da bolha na borda mais próxima da tela. */
object BubbleSnap {
    fun snapX(currentX: Int, bubbleWidth: Int, screenWidth: Int, margin: Int): Int {
        val center = currentX + bubbleWidth / 2
        return if (center < screenWidth / 2) margin else screenWidth - bubbleWidth - margin
    }

    /** Mantém a janela entre [areaTop] e [areaBottom] (área livre das barras do sistema). */
    fun clampY(y: Int, viewHeight: Int, areaTop: Int, areaBottom: Int, margin: Int): Int {
        val min = areaTop + margin
        return y.coerceIn(min, maxOf(min, areaBottom - viewHeight - margin))
    }

    /** Posição X do card expandido: abre para dentro da tela a partir do lado da bolha. */
    fun panelX(bubbleX: Int, bubbleWidth: Int, panelWidth: Int, screenWidth: Int, margin: Int): Int {
        val onLeft = bubbleX + bubbleWidth / 2 < screenWidth / 2
        val x = if (onLeft) margin else screenWidth - panelWidth - margin
        return x.coerceIn(0, maxOf(0, screenWidth - panelWidth))
    }
}
