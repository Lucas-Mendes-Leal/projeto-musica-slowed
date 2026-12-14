package com.slowcore.studio.bubble

import com.slowcore.studio.audiofx.AmbienceChipStatus
import com.slowcore.studio.audiofx.AmbienceMixRules
import com.slowcore.studio.audiofx.AudioEffectPresetMapper
import com.slowcore.studio.audiofx.AudioSessionInfo
import com.slowcore.studio.audiofx.NativeEffectPlan
import com.slowcore.studio.audiofx.NativePresetSettings
import com.slowcore.studio.audiofx.SessionSource
import kotlin.math.roundToInt

/** Um chip rápido da Bolha, ligado a um preset do catálogo oficial. */
data class BubbleChip(val presetId: String, val label: String) {
    /** Fase 8: chip de ambiente (mistura até 2); os outros (Reverb Sala, Normal) entram sozinhos. */
    val isAmbience: Boolean get() = AmbienceMixRules.isAmbience(presetId)
}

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

    /**
     * Preset do chip selecionado (null = ajustado à mão pelos sliders). Fase 8: com 2
     * ambientes vira "a+b" na ordem fixa dos grupos (ex.: "bass-boost+rain").
     */
    var selectedPresetId: String? = null
        private set

    private val shortLabel: (String) -> String = { id -> presets[id]?.shortLabel ?: id }

    /** Ambientes escolhidos agora (0, 1 ou 2), na ordem fixa dos grupos. */
    val selectedAmbiences: List<String>
        get() {
            val ids = selectedPresetId?.split('+') ?: return emptyList()
            return if (ids.all { AmbienceMixRules.isAmbience(it) }) ids else emptyList()
        }

    private var settings: NativePresetSettings

    /** Etapa 8.2: volume da chuva da Bolha (0–1, passo de 5 %). */
    var rainLevel: Float = RainLoop.DEFAULT_LEVEL
        private set

    /** Chuva que continua tocando depois de mexer nos sliders (o chip deixa de ficar marcado). */
    private var manualRainId: String? = null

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
        manualRainId = null
        val ids = presetId.split('+')
        if (ids.size == 2) {
            // Fase 8: mistura de 2 ambientes (só par que combina)
            val (a, b) = ids
            if (!AmbienceMixRules.isAmbience(a) || !AmbienceMixRules.isAmbience(b)) return false
            if (a !in presets || b !in presets) return false
            if (!AmbienceMixRules.canCombine(a, b, shortLabel).ok) return false
            settings = AmbienceMixRules.mixForBubble(a, b, presets.values.toList())
            selectedPresetId = settings.id
            return true
        }
        val preset = presets[presetId] ?: return false
        settings = preset
        selectedPresetId = preset.id
        return true
    }

    /**
     * Fase 8: toque num chip de ambiente (até 2, mesma regra do pacote). Devolve o motivo
     * quando o toque é recusado (chip apagado), ou null quando mudou. Tirar o último volta
     * para Normal.
     */
    fun toggleAmbience(ambienceId: String): String? {
        if (!AmbienceMixRules.isAmbience(ambienceId) || ambienceId !in presets) return "Ambiente indisponível."
        val result = AmbienceMixRules.toggle(selectedAmbiences, ambienceId, shortLabel)
        if (!result.ok) return result.reason
        selectPreset(if (result.ids.isEmpty()) "normal" else result.ids.joinToString("+"))
        return null
    }

    /** Estado de um chip (ativo, apagado e o motivo) para desenhar a Bolha. */
    fun chipStatus(chip: BubbleChip): AmbienceChipStatus =
        if (chip.isAmbience) {
            AmbienceMixRules.chipStatus(selectedAmbiences, chip.presetId, shortLabel)
        } else {
            AmbienceChipStatus(active = chip.presetId == selectedPresetId, disabled = false)
        }

    /** Slider "Eco (Reverb)": 0–80 % (limite seguro de packages/audio-presets). */
    fun setEchoPercent(percent: Int) {
        val wet = percent.coerceIn(0, MAX_ECHO_PERCENT) / 100f
        val room = when {
            wet <= 0f -> settings.reverbRoom
            settings.reverbRoom == "none" -> "room"
            else -> settings.reverbRoom
        }
        keepRainForManual()
        settings = settings.copy(id = CUSTOM_ID, enabled = true, reverbWet = wet, reverbRoom = room)
        selectedPresetId = null
    }

    /** Slider "Graves": -6 a +10 dB (limite seguro de packages/audio-presets). */
    fun setBassDb(db: Float) {
        val clamped = ((db.coerceIn(MIN_BASS_DB, MAX_BASS_DB)) * 2f).roundToInt() / 2f
        keepRainForManual()
        settings = settings.copy(id = CUSTOM_ID, enabled = true, bassBoostDb = clamped)
        selectedPresetId = null
    }

    private fun keepRainForManual() {
        if (selectedPresetId != null) manualRainId = RainLoop.loopFor(selectedAmbiences)?.presetId
    }

    /** Etapa 8.2: loop de chuva escolhido agora (chip Chuva/Tempestade), ou null. */
    fun rainLoop(): RainLoop.Loop? =
        if (selectedPresetId == null) RainLoop.loopById(manualRainId) else RainLoop.loopFor(selectedAmbiences)

    val rainPercent: Int get() = (rainLevel * 100f).roundToInt()

    /** Controle "Volume da chuva": 0–100 % em passos de 5 %. */
    fun setRainPercent(percent: Int) {
        val step = 100 / RainLoop.LEVEL_STEPS
        rainLevel = ((percent.coerceIn(0, 100) + step / 2) / step * step) / 100f
    }

    /** Ganho do loop agora (0 quando não há chuva). */
    fun rainGain(): Float = rainLoop()?.let { RainLoop.gain(it, rainLevel) } ?: 0f

    fun rainLabel(): String = "$rainPercent%"

    fun plan(): NativeEffectPlan =
        AudioEffectPresetMapper.map(settings.copy(enabled = enabled && settings.enabled))

    /** Nome curto do efeito atual (notificação e acessibilidade). */
    fun currentLabel(): String {
        val ambiences = selectedAmbiences
        if (ambiences.size > 1) return ambiences.joinToString(" + ") { chipLabel(it) }
        return selectedPresetId?.let { chipLabel(it) } ?: "Ajuste manual"
    }

    /** Nome do chip (ex.: "Bass Boost"), ou o do catálogo. */
    fun chipLabel(presetId: String): String =
        chips.firstOrNull { it.presetId == presetId }?.label ?: presets[presetId]?.label ?: presetId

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
        rainLevel = rainLevel,
        manualRainId = manualRainId,
    )

    /** Restaura o que o usuário deixou da última vez. */
    fun restore(snapshot: Snapshot) {
        enabled = snapshot.enabled
        setRainPercent((snapshot.rainLevel * 100f).roundToInt())
        val preset = snapshot.presetId
        if (preset != null && selectPreset(preset)) return
        if (preset == null) {
            setEchoPercent(snapshot.echoPercent)
            setBassDb(snapshot.bassDb)
            manualRainId = RainLoop.loopById(snapshot.manualRainId)?.presetId
        }
    }

    data class Snapshot(
        val presetId: String?,
        val enabled: Boolean,
        val echoPercent: Int,
        val bassDb: Float,
        val rainLevel: Float = RainLoop.DEFAULT_LEVEL,
        val manualRainId: String? = null,
    )

    companion object {
        const val DEFAULT_PRESET_ID = "slowed-reverb"
        const val CUSTOM_ID = "bubble-custom"
        const val MAX_ECHO_PERCENT = 80
        const val MIN_BASS_DB = -6f
        const val MAX_BASS_DB = 10f

        /**
         * Fase 8: Reverb Sala e Normal entram sozinhos; os ambientes misturam até 2. Só os que
         * cabem sobre outros apps (eco + equalização): Fita e 8D ficam no app. Etapa 8.2: Chuva e
         * Tempestade usam eco + equalização e a Bolha toca o loop ao lado da música.
         */
        val CHIP_DEFINITIONS = listOf(
            BubbleChip("slowed-reverb", "Reverb Sala"),
            BubbleChip("normal", "Normal"),
            BubbleChip("lofi", "Lo-Fi Vinil"),
            BubbleChip("muffled", "Quarto ao Lado"),
            BubbleChip("underwater", "Debaixo d'Água"),
            BubbleChip("vintage-radio", "Rádio Antigo"),
            BubbleChip("empty-mall", "Shopping Vazio"),
            BubbleChip("concert-hall", "Show ao Vivo"),
            BubbleChip("bass-boost", "Bass Boost"),
            BubbleChip("phonk-drive", "Phonk"),
            BubbleChip("rain", "Chuva"),
            BubbleChip("storm", "Tempestade"),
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

    /** Amplia levemente o card da Bolha quando o sistema usa fonte grande (1.3x-1.5x) sem vazar da tela. */
    fun panelWidthDp(baseWidthDp: Int, fontScale: Float, screenWidthDp: Int, marginDp: Int): Int {
        val safeScale = if (fontScale.isFinite()) fontScale.coerceIn(1f, 1.5f) else 1f
        val scaledWidth = if (safeScale > 1.05f) {
            (baseWidthDp * (1f + (safeScale - 1f) * 0.45f)).toInt().coerceAtMost(336)
        } else {
            baseWidthDp
        }
        val maxAvailable = maxOf(220, screenWidthDp - marginDp * 2)
        return minOf(scaledWidth, maxAvailable)
    }
}
