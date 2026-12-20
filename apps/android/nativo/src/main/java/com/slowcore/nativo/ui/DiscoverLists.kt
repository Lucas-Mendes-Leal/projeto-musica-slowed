package com.slowcore.nativo.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.discover.Discover
import com.slowcore.nativo.discover.Releases
import com.slowcore.nativo.discover.SavedRadios
import com.slowcore.nativo.discover.WebThumbnails
import com.slowcore.nativo.discover.YouTubeMusicLinks
import com.slowcore.studio.playlist.ChannelReleaseItem
import com.slowcore.studio.playlist.SavedRadioQueue
import com.slowcore.studio.playlist.SavedRadioTrack
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** N5.5c: "Hoje", "Ontem", "há 3 dias", "há 2 meses", como em `DiscoverSection.tsx`. */
internal fun releasedText(publishedAtMs: Long, nowMs: Long): String {
    if (publishedAtMs <= 0) return "Novo envio"
    val days = TimeUnit.MILLISECONDS.toDays((nowMs - publishedAtMs).coerceAtLeast(0))
    return when {
        days <= 0 -> "Hoje"
        days == 1L -> "Ontem"
        days < 30 -> "há $days dias"
        else -> (days / 30).coerceAtLeast(1).let { if (it == 1L) "há 1 mês" else "há $it meses" }
    }
}

/** N5.5c: as novidades dos canais das músicas baixadas do YouTube. */
internal fun LazyListScope.releasesPart(discover: Discover, releases: Releases?) {
    item(key = "releases-title") { ReleasesTitle(discover, releases) }
    val items = releases?.items.orEmpty()
    items(items, key = { "release-" + it.videoId }) { ReleaseRow(it, releases?.updatedAtMs ?: 0) }
}

@Composable
private fun ReleasesTitle(discover: Discover, releases: Releases?) = Column(
    Modifier.padding(top = 8.dp, bottom = 4.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { discover.refreshReleases(force = false) } // no máximo a cada 12 h, como no app antigo
    Hint("Novidades dos canais das suas músicas baixadas do YouTube.")
    val refreshing = releases?.refreshing == true
    SmallButton(if (refreshing) "Atualizando…" else "Atualizar", icon = R.drawable.ic_refresh, enabled = !refreshing, spoken = "Atualizar lançamentos") {
        if (!discover.refreshReleases(force = true)) Toast.makeText(context, "Sem internet agora. A lista fica como estava.", Toast.LENGTH_LONG).show()
    }
    if (releases != null && releases.items.isEmpty() && !refreshing) {
        Text(
            when {
                releases.updatedAtMs <= 0 -> "Toque em Atualizar para buscar novidades dos seus canais."
                releases.channelCount == 0 -> "Nenhuma música baixada do YouTube ainda: os lançamentos vêm dos canais delas."
                else -> "Nenhum lançamento novo no momento."
            },
            color = StudioColors.Text,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun ReleaseRow(item: ChannelReleaseItem, updatedAtMs: Long) {
    val context = LocalContext.current
    val now = if (updatedAtMs > 0) updatedAtMs else System.currentTimeMillis()
    WebRow(
        thumbnailUrl = item.thumbnailUrl,
        key = item.videoId,
        title = item.title,
        subtitle = listOf(item.channelName, releasedText(item.publishedAtMs, now)).filter { it.isNotBlank() }.joinToString(" · "),
        spoken = "Abrir o lançamento ${item.title} no YouTube Music",
    ) {
        YouTubeMusicLinks.watch(item.videoId)?.let { YouTubeMusicLinks.open(context, it, "Abrindo no YouTube Music, sem o efeito do SlowCore.") }
    }
}

/** N5.5c: as rádios guardadas, cada uma com as primeiras músicas. */
internal fun LazyListScope.radiosPart(saved: SavedRadios, onRemove: (SavedRadioQueue) -> Unit) {
    item(key = "radios-title") {
        Column(Modifier.padding(top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Hint("Rádios do YouTube Music guardadas para ver sem internet.")
            if (saved.radios.isEmpty()) {
                Text(
                    "Nenhuma rádio guardada. Guardar a fila de uma rádio chega com a aba Online.",
                    color = StudioColors.Text,
                    fontSize = 14.sp,
                )
            }
        }
    }
    items(saved.radios, key = { "radio-" + it.id }) { radio -> RadioCard(radio, saved.downloaded, onRemove) }
}

@Composable
private fun RadioCard(radio: SavedRadioQueue, downloaded: Set<String>, onRemove: (SavedRadioQueue) -> Unit) {
    var all by rememberSaveable(radio.id) { mutableStateOf(false) }
    Column(Modifier.padding(vertical = 6.dp)) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        radio.name,
                        color = StudioColors.Text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    Hint(if (radio.tracks.size == 1) "1 música" else "${radio.tracks.size} músicas")
                }
                IconButton(onClick = { onRemove(radio) }) {
                    Icon(painterResource(R.drawable.ic_delete), "Remover ${radio.name}", tint = StudioColors.Muted)
                }
            }
            val shown = if (all) radio.tracks else radio.tracks.take(RADIO_TRACKS)
            shown.forEachIndexed { i, track -> RadioTrackRow(track, track.videoId.isNotEmpty() && track.videoId in downloaded, key = "${radio.id}-$i") }
            if (radio.tracks.size > RADIO_TRACKS) {
                SmallButton(if (all) "Mostrar menos" else "Ver todas (${radio.tracks.size})") { all = !all }
            }
        }
    }
}

@Composable
private fun RadioTrackRow(track: SavedRadioTrack, downloaded: Boolean, key: String) {
    val context = LocalContext.current
    WebRow(
        thumbnailUrl = track.thumbnailUrl,
        key = track.videoId.ifEmpty { key },
        title = track.title,
        subtitle = track.artist,
        badge = if (downloaded) "Já baixada" else null,
        side = 40.dp,
        spoken = "Abrir ${track.title} no YouTube Music",
    ) {
        val url = YouTubeMusicLinks.watch(track.videoId) ?: YouTubeMusicLinks.radio(null, track.title, track.artist)
        if (url != null) YouTubeMusicLinks.open(context, url, "Abrindo no YouTube Music, sem o efeito do SlowCore.")
    }
}

/** Uma linha com a capa vinda da internet; sem ela, a nota musical. */
@Composable
private fun WebRow(
    thumbnailUrl: String,
    key: String,
    title: String,
    subtitle: String,
    badge: String? = null,
    side: Dp = 48.dp,
    spoken: String,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var cover by rememberSaveable(thumbnailUrl) { mutableStateOf<String?>(null) }
    if (thumbnailUrl.isNotBlank()) {
        LaunchedEffect(thumbnailUrl) { cover = withContext(Dispatchers.IO) { WebThumbnails.fetch(context, thumbnailUrl, key) } }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip12()
            .clickable(role = Role.Button, onClickLabel = spoken, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Thumbnail(cover, side)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, color = StudioColors.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (badge != null) {
                    Text(
                        badge,
                        color = StudioColors.Emerald,
                        fontSize = 11.sp,
                        modifier = Modifier.background(StudioColors.Emerald.copy(alpha = 0.15f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (subtitle.isNotBlank()) Text(subtitle, color = StudioColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = StudioColors.VioletLight)
    }
}

private fun Modifier.clip12() = this.then(Modifier.clip(RoundedCornerShape(12.dp)))

private const val RADIO_TRACKS = 5
