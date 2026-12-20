package com.slowcore.nativo.ui

import android.annotation.SuppressLint
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.slowcore.nativo.R
import com.slowcore.nativo.lyrics.LetrasRequest
import com.slowcore.studio.playlist.LetrasPage

/**
 * N5.4d: o Letras.mus.br (`LetrasLyricsPicker` do app antigo). O site abre na frente da pessoa, que escolhe a música; nada é
 * copiado escondido, e só páginas do site abrem aqui.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LetrasDialog(request: LetrasRequest, onPicked: (LetrasPage.Picked) -> Unit, onClose: () -> Unit) {
    // ao girar, a página aberta volta em vez da busca
    var url by rememberSaveable { mutableStateOf(request.url) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    val context = LocalContext.current
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    Dialog(onClose, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DarkSystemBars()
        BackHandler(enabled = canGoBack) { web?.goBack() }
        Column(
            Modifier
                .fillMaxSize()
                .background(StudioColors.Card)
                .safeDrawingPadding(),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Fechar", icon = R.drawable.ic_close, spoken = "Fechar o Letras", onClick = onClose)
                    SmallButton("Usar esta letra", on = true, icon = R.drawable.ic_check, enabled = !failed && LetrasPage.isSongPage(url)) {
                        val page = web?.url.orEmpty()
                        web?.evaluateJavascript(LetrasPage.EXTRACT_JS) { raw ->
                            val picked = LetrasPage.parseExtractResult(raw, page).takeIf { LetrasPage.isSongPage(page) }
                            if (picked == null) say("Não achei a letra nesta página. Abra a página da música.") else onPicked(picked)
                        }
                    }
                }
                Hint("Abra a música certa e toque em “Usar esta letra”.")
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { newWebView(it).also { view ->
                        view.webViewClient = LetrasClient(
                            onPage = { page ->
                                if (page != null) url = page
                                canGoBack = view.canGoBack()
                            },
                            onLoading = { loading = it; if (it) failed = false },
                            onFailed = { failed = true },
                            onBlocked = { say("Este endereço é de fora do Letras e não abre aqui.") },
                            onCrash = onClose,
                        )
                        web = view
                        view.loadUrl(url)
                    } },
                    onRelease = { view ->
                        web = null
                        view.stopLoading()
                        view.destroy()
                    },
                    // antes da primeira página, o navegador pinta de preto até fora do lugar dele
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds(),
                )
                if (failed) {
                    // por cima da página de erro do Android, que é em outro idioma e mostra o endereço
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(StudioColors.Bg)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Hint("Não foi possível abrir o Letras. Você está com internet?")
                        SmallButton("Tentar de novo") { web?.loadUrl(url) }
                    }
                } else if (loading) {
                    CircularProgressIndicator(color = StudioColors.Violet)
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun newWebView(context: android.content.Context) = WebView(context).apply {
    setBackgroundColor(StudioColors.Bg.toArgb())
    settings.run {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        setSupportMultipleWindows(false)
    }
}

private class LetrasClient(
    private val onPage: (String?) -> Unit,
    private val onLoading: (Boolean) -> Unit,
    private val onFailed: () -> Unit,
    private val onBlocked: () -> Unit,
    private val onCrash: () -> Unit,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame || LetrasPage.isAllowedUrl(request.url.toString())) return false
        if (request.hasGesture()) onBlocked()
        return true
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) = onLoading(true)

    /** O fim de verdade demora: os anúncios ainda carregam com a página já pronta para usar. */
    override fun onPageCommitVisible(view: WebView, url: String?) = onLoading(false)

    override fun onPageFinished(view: WebView, url: String?) = onLoading(false)

    /** O site troca de página sem recarregar, e só este aviso chega nos dois casos. */
    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = onPage(url)

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) onFailed()
    }

    /** Sem isto, uma página que derruba o navegador derruba o app junto. */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onCrash()
        return true
    }
}
