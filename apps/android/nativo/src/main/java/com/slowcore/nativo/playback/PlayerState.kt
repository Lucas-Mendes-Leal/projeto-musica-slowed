package com.slowcore.nativo.playback

import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.CustomPreset
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.studio.LoopState
import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerMode

/**
 * Onde a música está. Fica fora de [PlayerUiState] (N7.6): ela muda 4 vezes por segundo, e o Player inteiro era remontado
 * a cada leitura, o que atrasava um quadro dos fundos animados.
 */
data class PlayerTime(
    val ms: Long = 0,
    /** Quando [ms] foi lida (`elapsedRealtime`), para os desenhos descontarem a demora; 0 em pausa. */
    val readMs: Long = 0,
) {
    /** A parte da música que já tocou, de 0 a 1. */
    fun of(durationMs: Long): Float = if (durationMs > 0) (ms.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** O que a aba Player mostra, lido do tocador (MediaController). */
data class PlayerUiState(
    val connected: Boolean = false,
    val title: String = "",
    /** N5.1b: lidos do arquivo da música; null = ele não diz (ou ainda não foi lido). */
    val artist: String? = null,
    val coverUri: String? = null,
    /** N5.2b: o endereço da música atual, para marcá-la na biblioteca. */
    val currentUri: String? = null,
    /** N7.5: a próxima da fila, na ordem de agora. */
    val nextUri: String? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0,
    /** N5.1c: a onda da música atual (`TrackWaveform.encode`); null enquanto não foi medida. */
    val wave: String? = null,
    val index: Int = 0,
    val queueTitles: List<String> = emptyList(),
    val hasNext: Boolean = false,
    val repeatTrack: Boolean = false,
    /** N5.1a: o aleatório está ligado (a fila já vem na ordem embaralhada). */
    val shuffled: Boolean = false,
    val loop: LoopState = LoopState.EMPTY,
    val sleepMode: SleepTimerMode = SleepTimerMode.OFF,
    val sleepEndElapsedMs: Long = 0,
    val sleepTotalMs: Long = 0,
    val sleepFading: Boolean = false,
    val speedPresetId: String = SpeedChoice.NORMAL,
    val ambienceIds: List<String> = emptyList(),
    /** N5.3b: os ajustes da música atual, para os controles do ajuste fino, e se são o "Personalizado". */
    val settings: AudioSettings = PresetCatalog.byId(SpeedChoice.NORMAL)!!.settings,
    val isCustom: Boolean = false,
    /** N5.3c: o preset salvo em uso. */
    val saved: CustomPreset? = null,
    /** N5.3d: tocando a música original, para comparar; [effect] continua sendo o escolhido. */
    val comparing: Boolean = false,
    val sameVolume: Boolean = true,
    /** O ganho do "mesmo volume" da música atual em dB; null enquanto não foi medida. */
    val sameVolumeDb: Double? = null,
    /** N4.10a: o ritmo da música atual; 0 = não detectado, null enquanto não foi analisada. */
    val bpm: Int? = null,
    /** N4.10b: o ritmo corrigido à mão, o modo Automático, a velocidade de agora e a explicação dele. */
    val manualBpm: Int? = null,
    val auto: Boolean = false,
    val rate: Double? = null,
    /** N5.1c: quantos segundos o eco soa depois do fim. */
    val tailSeconds: Double = 0.0,
    val autoText: String? = null,
    /** N4.7c3: a passagem suave entre as músicas. */
    val crossfade: CrossfadeSetting = CrossfadeSetting(),
    /** N5.7c: a fila chegou ao fim (o tocador parou depois da última música). */
    val ended: Boolean = false,
) {
    val hasQueue: Boolean get() = queueTitles.isNotEmpty()

    /** N5.7c: tem música para tocar; no fim da fila a Bolha que abriu sozinha fecha (como no app antigo). */
    val hasSession: Boolean get() = hasQueue && !ended

    /** "Fila (3)", como no app antigo. */
    val queueButtonLabel: String get() = "Fila (${queueTitles.size})"

    /** O que está ligado dentro de "Mais" (a bolinha do botão), para o leitor de tela; null = nada. */
    val moreActive: String? get() = listOfNotNull(
        "trecho repetindo".takeIf { loop.sectionActive },
        "timer ligado".takeIf { sleepMode != SleepTimerMode.OFF },
    ).joinToString(", ").ifEmpty { null }

    val canShuffle: Boolean get() = queueTitles.size > 1

    /** N5.1a: o botão do efeito, como no app antigo: "Slowed + Reverb · 0,8x", "Slowed + Chuva · 0,8x". */
    val effectLabel: String get() = if (comparing) "Ouvindo sem efeito" else effect.title + " · " + rateLabel

    /** "0,82x", ao lado da música atual na fila. */
    val rateLabel: String get() = SpeedChoice.rateLabel(if (comparing) 1.0 else rate ?: effect.engine.rate)

    val effect: EffectChoice get() = EffectChoice.of(speedPresetId, ambienceIds, auto, settings.takeIf { isCustom }, saved)

    /** "Velocidade 1x", "Velocidade 0,85x", "0,85x + Chuva", "Auto 0,82x". */
    val speedLabel: String get() = effect.label(rate)

    /** "Ligado: +2,1 dB nesta música". */
    val sameVolumeStatus: String get() = SameVolume.status(sameVolume, sameVolumeDb)

    /** Há diferença para ouvir. */
    val canCompare: Boolean get() = comparing || hasQueue && !effect.isOriginal

    /** N5.1d: o que a passagem suave está fazendo, ou por que não vale agora (`CrossfadeSetting.allowed`). */
    val crossfadeStatus: String get() = when {
        !crossfade.enabled -> "Passagem direta, sem silêncio entre as músicas"
        repeatTrack -> "Parada enquanto a música estiver repetindo"
        loop.sectionActive -> "Parada enquanto o trecho estiver repetindo"
        sleepMode == SleepTimerMode.END_OF_TRACK -> "Parada: o timer vai pausar no fim desta música"
        else -> "Mistura as músicas por ${crossfade.seconds} s, com proteção de volume"
    }

    /** O ritmo que vale: o corrigido à mão ou o detectado. */
    val effectiveBpm: Int? get() = manualBpm ?: bpm?.takeIf { it > 0 }

    /** "Ritmo: ~120 BPM", como no Estúdio do app antigo. */
    val rhythmLabel: String get() = when {
        manualBpm != null -> "Ritmo: ~$manualBpm BPM (corrigido)"
        bpm == null -> "Ritmo: analisando…"
        bpm == 0 -> "Ritmo: não detectado"
        else -> "Ritmo: ~$bpm BPM"
    }

    /** N5.1c: quanto a música dura com o efeito, com a cauda do eco, como no app antigo. */
    val effectDurationMs: Long get() = if (durationMs <= 0) 0 else (durationMs / (rate ?: effect.engine.rate) + tailSeconds * 1000).toLong()

    /** N4.10c: "Arquivo de 3:14, cerca de 37 MB, salvo na pasta Música." */
    val exportEstimate: String get() {
        val seconds = effectDurationMs / 1000.0 // com a cauda do eco, que também vai para o arquivo
        val megabytes = maxOf(1, Math.round(seconds * 48_000 * 4 / 1e6))
        return "Arquivo de ${PlayerFormat.time((seconds * 1000).toLong())}, cerca de $megabytes MB, salvo na pasta Música."
    }

    /** O que o Automático está fazendo com a música atual. */
    val autoExplanation: String get() = when {
        !effect.fromCatalog -> "Ligado, deixa “${saved?.name ?: EffectChoice.CUSTOM_TITLE}” e volta para: ${effect.withAuto(true).title}."
        !auto -> "Ligado, a velocidade, o eco e os filtros se ajustam a cada música."
        !effect.autoActive -> "Escolha uma velocidade (Slowed, Nightcore...) para o Automático ajustar."
        effectiveBpm == null && bpm == null -> "Analisando o ritmo desta música. Até lá vale o padrão do preset."
        else -> autoText.orEmpty()
    }

    /** N5.1d: "Desligado", "Faltam 14:32", "Abaixando o volume · 00:12", "Pausa no fim desta música". */
    fun sleepStatus(nowElapsedMs: Long): String = when (sleepMode) {
        SleepTimerMode.OFF -> "Desligado"
        SleepTimerMode.END_OF_TRACK -> "Pausa no fim desta música"
        SleepTimerMode.DURATION ->
            (if (sleepFading) "Abaixando o volume · " else "Faltam ") +
                SleepTimerLogic.formatRemaining((sleepEndElapsedMs - nowElapsedMs).coerceAtLeast(0))
    }

    /** O tempo escolhido no timer, para marcar o botão dele; null se for "fim da música" ou estiver desligado. */
    val sleepTotalMinutes: Int? get() = (sleepTotalMs / 60_000).toInt().takeIf { sleepMode == SleepTimerMode.DURATION }
}

object PlayerFormat {
    /** Tempo como no app antigo: 3:07, 1:02:05. */
    fun time(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0) / 1000)
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** Nome do arquivo sem a extensão de áudio ("Minha música.mp3" → "Minha música"). */
    fun titleFromFileName(name: String?): String {
        val clean = name?.trim().orEmpty()
        if (clean.isEmpty()) return "Música sem nome"
        val dot = clean.lastIndexOf('.')
        val ext = if (dot > 0) clean.substring(dot + 1).lowercase() else ""
        return if (ext in AUDIO_EXTENSIONS) clean.substring(0, dot).trim().ifEmpty { clean } else clean
    }

    /** Lê o modo do timer que o serviço mandou ("off", "duration", "end-of-track"). */
    fun sleepMode(wire: String?): SleepTimerMode = when (wire) {
        "duration" -> SleepTimerMode.DURATION
        "end-of-track" -> SleepTimerMode.END_OF_TRACK
        else -> SleepTimerMode.OFF
    }

    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "opus", "ogg", "oga", "flac", "wav", "webm", "mka", "3gp", "amr", "mid")
}
