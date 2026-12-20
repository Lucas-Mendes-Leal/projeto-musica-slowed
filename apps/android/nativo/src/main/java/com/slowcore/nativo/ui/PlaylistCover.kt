package com.slowcore.nativo.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.slowcore.nativo.R
import com.slowcore.nativo.library.LibraryPlaylist
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.library.PlaylistEffects
import com.slowcore.nativo.playback.EffectChoice

/** O que a tela mostra de uma lista de músicas: "Todas as músicas" ([playlist] null) ou uma playlist. */
internal data class Collection(val playlist: LibraryPlaylist?, val tracks: List<LibraryTrack>, val covers: List<String>) {
    val id: String get() = playlist?.id ?: ALL
    val name: String get() = playlist?.name ?: "Todas as músicas"
    /** O efeito que entra ao tocar; null = fica o atual. */
    val effect: EffectChoice? get() = PlaylistEffects.choice(playlist?.effect)
    val color: Color get() = playlist?.let { playlistColor(it.color) } ?: StudioColors.Violet

    companion object {
        const val ALL = "all"
        fun all(tracks: List<LibraryTrack>) = Collection(null, tracks, LibraryPlaylist.covers(tracks))
        fun of(playlist: LibraryPlaylist) = Collection(playlist, playlist.tracks, playlist.covers)
    }
}

/** "#8B5CF6" → cor; qualquer coisa estranha vira o violeta do app. */
internal fun playlistColor(hex: String): Color =
    hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: StudioColors.Violet

/**
 * A capa, como em `PlaylistCover.tsx`: uma imagem, a montagem com até 4 (o que sobra fica na cor da playlist)
 * ou, sem nenhuma, o degradê da cor com um desenho. [modifier] diz a largura; ela é sempre quadrada.
 */
@Composable
internal fun PlaylistCover(collection: Collection, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    val color = collection.color
    BoxWithConstraints(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(StudioColors.Bg)
            .border(1.dp, if (collection.covers.isEmpty()) color.copy(alpha = 0.55f) else StudioColors.Border, shape),
        contentAlignment = Alignment.Center,
    ) {
        val covers = collection.covers
        val side = maxWidth
        when {
            covers.size > 1 -> Column(Modifier.fillMaxSize()) {
                for (row in 0..1) {
                    Row(Modifier.weight(1f)) {
                        for (column in 0..1) CoverPiece(covers.getOrNull(row * 2 + column), side / 2, color, Modifier.weight(1f).fillMaxSize())
                    }
                }
            }
            covers.size == 1 -> CoverPiece(covers[0], side, color, Modifier.fillMaxSize())
            else -> Box(Modifier.fillMaxSize().background(emptyCover(collection, color)), contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(
                        when {
                            collection.playlist == null -> R.drawable.ic_music_note
                            collection.playlist.isFavorites -> R.drawable.ic_favorite
                            else -> R.drawable.ic_tab_playlists
                        },
                    ),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(side * 0.42f),
                )
            }
        }
    }
}

@Composable
private fun CoverPiece(path: String?, side: Dp, color: Color, modifier: Modifier) {
    val image = rememberCover(path, side)
    Box(modifier.background(color.copy(alpha = 0.14f))) {
        if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

private fun emptyCover(collection: Collection, color: Color): Brush = Brush.linearGradient(
    when {
        collection.playlist == null -> listOf(Color(0xFF4C1D95), StudioColors.Violet, StudioColors.Cyan)
        collection.playlist.isFavorites -> listOf(Color(0xFF831843), color)
        else -> listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0.25f))
    },
)
