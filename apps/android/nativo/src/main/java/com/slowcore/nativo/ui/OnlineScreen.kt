package com.slowcore.nativo.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.slowcore.nativo.online.OnlineWeb
import com.slowcore.studio.OnlineSource

/**
 * N5.6a: a aba Online. Fica montada depois da primeira visita, escondida nas outras abas,
 * para o site seguir tocando (como no app antigo, que deixa a página escondida).
 */
@Composable
internal fun OnlineScreen(visible: Boolean) {
    val activity = LocalActivity.current ?: return
    BackHandler(enabled = visible && OnlineWeb.canGoBack) { OnlineWeb.goBack() }
    LaunchedEffect(visible, OnlineWeb.generation) {
        OnlineWeb.tabVisible = visible
        if (visible) OnlineWeb.ensureLoaded()
        OnlineWeb.syncSuspension()
    }
    Column(Modifier.fillMaxSize()) {
        if (visible) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SITES.forEach { (site, label) ->
                    SmallButton(label, on = OnlineWeb.source == site) { OnlineWeb.open(site) }
                }
            }
            HorizontalDivider(color = StudioColors.Border, thickness = 1.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(OnlineWeb.generation) {
                // a moldura guarda o tamanho da página escondida, como no app antigo; sem ela o Compose
                // mede a página como 0x0 e o YouTube pausa o vídeo
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            addView(OnlineWeb.attach(activity), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        }
                    },
                    update = { it.getChildAt(0)?.visibility = if (visible) View.VISIBLE else View.GONE },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private val SITES = listOf(OnlineSource.YOUTUBE to "YouTube", OnlineSource.YT_MUSIC to "YouTube Music")
