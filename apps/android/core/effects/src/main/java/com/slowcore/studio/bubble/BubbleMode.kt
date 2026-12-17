package com.slowcore.studio.bubble

import com.slowcore.studio.EffectState
import com.slowcore.studio.audiofx.AmbienceMixRules
import com.slowcore.studio.audiofx.NativePresetSettings

/**
 * Fase 11 (Etapa 11.3): decide qual painel a Bolha Flutuante mostra e prepara textos/chips
 * a partir do catálogo oficial. Função pura, testável em JUnit.
 */
enum class BubbleMode {
    SLOWCORE,
    OTHER_APPS,
    ;

    companion object {
        val SPEED_PANEL_IDS: List<String> = listOf(
            "normal",
            "slowed-reverb",
            "super-slowed",
            "ultra-slowed",
            "daycore",
            "nightcore",
            "sped-up",
        )

        val AMBIENCE_PANEL_IDS: List<String> = AmbienceMixRules.GROUPS.keys.toList()

        /**
         * Regra de exibição:
         * - SlowCore tocando → painel SlowCore.
         * - SlowCore pausado e outro app tocando → painel de outros apps.
         * - SlowCore pausado (com sessão ativa) e mais nada tocando → painel SlowCore.
         * - Sem sessão do SlowCore → painel de outros apps.
         */
        fun choose(
            appSessionActive: Boolean,
            appPlaying: Boolean,
            otherAppPlaying: Boolean,
        ): BubbleMode = when {
            appPlaying -> SLOWCORE
            appSessionActive && !otherAppPlaying -> SLOWCORE
            else -> OTHER_APPS
        }

        /** No modo SlowCore o efeito já roda na página; não aplicar AudioEffect nativo por cima. */
        fun shouldApplyNativeEffects(mode: BubbleMode): Boolean = mode == OTHER_APPS

        fun speedChips(catalog: List<NativePresetSettings>): List<BubbleChip> {
            val byId = catalog.associateBy { it.id }
            return SPEED_PANEL_IDS.mapNotNull { id ->
                byId[id]?.let { BubbleChip(it.id, it.shortLabel) }
            }
        }

        fun ambienceChips(catalog: List<NativePresetSettings>): List<BubbleChip> {
            val byId = catalog.associateBy { it.id }
            return AMBIENCE_PANEL_IDS.mapNotNull { id ->
                byId[id]?.let { BubbleChip(it.id, it.shortLabel) }
            }
        }

        fun formatHeader(trackTitle: String): String {
            val clean = trackTitle.trim()
            return if (clean.isEmpty() || clean.equals("SlowCore Studio", ignoreCase = true)) {
                "SlowCore"
            } else {
                "SlowCore · $clean"
            }
        }

        fun formatEffectName(effect: EffectState, catalog: List<NativePresetSettings>): String {
            val byId = catalog.associateBy { it.id }
            val baseName = when {
                !effect.enabled -> byId["normal"]?.shortLabel ?: "Normal"
                effect.presetId == "custom" -> "Personalizado"
                else -> byId[effect.presetId]?.shortLabel ?: effect.presetId
            }
            if (!effect.enabled || effect.ambiences.isEmpty()) {
                return baseName
            }
            val ambienceNames = effect.ambiences.map { id -> byId[id]?.shortLabel ?: id }
            // Só ambientes, sem velocidade: "Lo-Fi Vinil + Chuva" em vez de "Normal + ..."
            if (effect.presetId == "normal") return ambienceNames.joinToString(" + ")
            return (listOf(baseName) + ambienceNames).joinToString(" + ")
        }

        fun formatSummary(effect: EffectState, catalog: List<NativePresetSettings>): String =
            "${formatEffectName(effect, catalog)} · ${effect.speedLabel}"

        fun formatNotificationEffect(
            effect: EffectState,
            catalog: List<NativePresetSettings>,
        ): String? = if (!effect.enabled) {
            null
        } else {
            "${formatEffectName(effect, catalog)} (${effect.speedLabel})"
        }
    }
}
