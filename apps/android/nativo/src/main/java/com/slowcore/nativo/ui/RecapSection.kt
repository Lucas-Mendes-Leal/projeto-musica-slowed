package com.slowcore.nativo.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.discover.RecapImage
import com.slowcore.nativo.discover.RecapSource
import com.slowcore.nativo.discover.Stats
import com.slowcore.nativo.export.MusicFolder
import com.slowcore.nativo.export.ShareFile
import com.slowcore.studio.playlist.MonthlyRecap
import com.slowcore.studio.playlist.RecapItem
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Os meses que dá para ver, o escolhido e a imagem dele. */
private class RecapReady(val months: List<YearMonth>, val recap: MonthlyRecap, val image: Bitmap?)

/** N5.5b: a retrospectiva do mês, como em `MonthlyRecapCard.tsx`. As contas e a imagem são feitas fora da linha da tela. */
@Composable
internal fun RecapSection(source: RecapSource?) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf<RecapReady?>(null) }
    LaunchedEffect(source, chosen) {
        if (source == null) return@LaunchedEffect
        val before = ready
        ready = withContext(Dispatchers.Default) {
            val months = MonthlyRecap.months(source.history, System.currentTimeMillis())
            val month = months.firstOrNull { it.toString() == chosen } ?: months.first()
            val recap = MonthlyRecap.of(source.history, month, source.library)
            // tocando, o histórico muda a cada minuto: a imagem só é refeita se os números mudaram
            val image = if (before?.recap == recap) before.image else if (recap.hasData) RecapImage.draw(recap) else null
            RecapReady(months, recap, image)
        }
    }
    val now = ready ?: return
    val recap = now.recap
    val at = now.months.indexOf(recap.month)

    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                recap.label,
                color = StudioColors.Text,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            MonthButton(R.drawable.ic_chevron_left, "Mês anterior", at < now.months.lastIndex) { chosen = now.months[at + 1].toString() }
            MonthButton(R.drawable.ic_chevron_right, "Próximo mês", at > 0) { chosen = now.months[at - 1].toString() }
        }
        Hint(recap.since?.let { "Contando neste aparelho desde $it. Nada sai do celular." } ?: "Começa a contar quando você ouvir uma música da biblioteca. Nada sai do celular.")
        if (!recap.hasData) {
            Text(
                "Nenhuma música ouvida em ${recap.label}. Toque as músicas da biblioteca com os seus efeitos para montar a retrospectiva.",
                color = StudioColors.Text,
                fontSize = 14.sp,
            )
            return@Column
        }
        Stats.of(recap).chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { StatCard(it, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
        Ranking("Músicas mais ouvidas", recap.topTracks)
        Ranking("Artistas mais ouvidos", recap.topArtists)
        now.image?.let { RecapPicture(recap, it) }
    }
}

@Composable
private fun MonthButton(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), label, tint = if (enabled) StudioColors.Text else StudioColors.Muted.copy(alpha = 0.4f))
    }

@Composable
private fun StatCard(stat: Stats, modifier: Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .background(StudioColors.Card, shape)
            .border(1.dp, StudioColors.Border, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(stat.label, color = StudioColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(stat.value, color = Color(stat.color), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(stat.detail, color = StudioColors.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun Ranking(title: String, items: List<RecapItem>) = Panel {
    Text(title, color = StudioColors.VioletLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
    items.forEachIndexed { i, item ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${i + 1}.", color = StudioColors.VioletLight, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(item.name, color = StudioColors.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(MonthlyRecap.duration(item.seconds), color = StudioColors.Cyan, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecapPicture(recap: MonthlyRecap, image: Bitmap) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val picture = remember(image) { image.asImageBitmap() }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun run(work: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { work() } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(
            picture,
            contentDescription = "A imagem da retrospectiva de ${recap.label}",
            modifier = Modifier
                .widthIn(max = 240.dp)
                .fillMaxWidth()
                .aspectRatio(RecapImage.WIDTH / RecapImage.HEIGHT.toFloat())
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, StudioColors.Border, RoundedCornerShape(12.dp)),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Salvar imagem", on = true, icon = R.drawable.ic_download, enabled = !busy) {
                run {
                    val saved = withContext(Dispatchers.IO) {
                        runCatching { MusicFolder.savePng(context, RecapImage.fileName(recap)) { image.compress(Bitmap.CompressFormat.PNG, 100, it) } }.getOrNull()
                    }
                    say(if (saved != null) "Imagem salva em ${saved.folder}." else "Não deu para salvar a imagem.")
                }
            }
            SmallButton("Compartilhar", icon = R.drawable.ic_share, enabled = !busy) {
                run {
                    val title = "Minha retrospectiva de ${recap.label} no SlowCore Studio"
                    val send = withContext(Dispatchers.IO) {
                        runCatching {
                            ShareFile.prepare(context, RecapImage.fileName(recap), "image/png", title) { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        }.getOrNull()
                    }
                    if (send != null) context.startActivity(send) else say("Não deu para preparar a imagem.")
                }
            }
        }
    }
}
