package com.slowcore.nativo.playback

import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * N4.2b: a velocidade é do motor (ADR 014), e o ExoPlayer acha que toca sempre em 1x. Este
 * invólucro só corrige o que a sessão conta para fora: a velocidade real, para a notificação, a
 * tela de bloqueio e a própria tela do app andarem no ritmo certo entre uma atualização e outra.
 * Mudar a velocidade ou a ordem aleatória por fora (outros apps) fica desligado: quem manda é o preset
 * escolhido e o aleatório do app ([QueueShuffle]).
 * N5.1b: a capa que o ExoPlayer acha no arquivo vem inteira, e pode ter muitos MB; para fora só vai a reduzida
 * ([TrackDetailsLibrary]), pelo endereço.
 */
@UnstableApi
class SpeedReportingPlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    private var rate = 1.0

    fun setRate(value: Double) {
        if (value == rate) return
        rate = value
        invalidateState()
    }

    override fun getState(): State {
        val state = super.getState()
        val builder = state.buildUpon()
        val metadata = state.currentMetadata
        if (metadata?.artworkData != null) {
            builder.setPlaylist(state.timeline, state.currentTracks, metadata.buildUpon().setArtworkData(null, null).build())
        }
        return builder
            .setPlaybackParameters(PlaybackParameters(rate.toFloat()))
            .setAvailableCommands(state.availableCommands.buildUpon().removeAll(Player.COMMAND_SET_SPEED_AND_PITCH, Player.COMMAND_SET_SHUFFLE_MODE).build())
            .build()
    }
}
