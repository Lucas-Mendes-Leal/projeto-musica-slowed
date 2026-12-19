package com.slowcore.nativo.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.slowcore.nativo.R
import com.slowcore.nativo.playback.TrackDetails
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

/** A capa pequena de uma linha da lista, lida já reduzida; sem capa (ou com ela estragada), a nota musical. */
@Composable
fun Thumbnail(path: String?, side: Dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { side.roundToPx() }
    val key = path?.let { "$it@$px" }
    var image by remember(key) { mutableStateOf(key?.let(Thumbnails.ready::get)) }
    if (path != null && key != null && image == null && key !in Thumbnails.broken) {
        // a linha que sai da tela cancela a leitura que ainda estava na espera
        LaunchedEffect(key) { image = withContext(Thumbnails.reader) { Thumbnails.load(path, px, key) } }
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .size(side)
            .clip(shape)
            .background(StudioColors.Card)
            .border(1.dp, StudioColors.Border, shape),
        contentAlignment = Alignment.Center,
    ) {
        val cover = image
        if (cover != null) {
            Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(painterResource(R.drawable.ic_music_note), contentDescription = null, tint = StudioColors.VioletLight, modifier = Modifier.size(side / 2))
        }
    }
}

private object Thumbnails {
    /** Umas 10 telas de lista; o resto é lido de novo ao voltar. */
    val ready = LruCache<String, ImageBitmap>(120)
    val broken: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @OptIn(ExperimentalCoroutinesApi::class)
    val reader = Dispatchers.IO.limitedParallelism(2)

    fun load(path: String, px: Int, key: String): ImageBitmap? {
        val image = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            // o dobro do lado: capa larga é cortada no meio e não pode ficar borrada
            TrackDetails.sampleSize(bounds.outWidth, bounds.outHeight, px * 2)?.let { sample ->
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }
        }.getOrNull()
        if (image == null) broken += key else ready.put(key, image)
        return image
    }
}
