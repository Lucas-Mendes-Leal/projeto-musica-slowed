package com.slowcore.nativo.online

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.slowcore.studio.EffectState
import com.slowcore.studio.OnlineSource
import com.slowcore.studio.SharedTarget
import com.slowcore.studio.SharedUrlParser
import com.slowcore.studio.WebInjectionProbeGuard

/**
 * N5.6a: a aba Online. A página é o próprio site, com o mesmo script do app antigo (`slowcore-inject.js`):
 * a gaveta de efeitos fica dentro dela e o som passa pelo Web Audio do site.
 *
 * A WebView mora aqui, e não na tela, para o vídeo continuar ao girar o celular e ao trocar de aba.
 * O contexto dela é trocado pela atividade nova a cada vez ([attach]).
 */
@SuppressLint("StaticFieldLeak") // só guarda a atividade enquanto ela existe; ver [detach]
object OnlineWeb {
    private var wrapper: MutableContextWrapper? = null
    private var web: WebView? = null
    private val guard = WebInjectionProbeGuard()
    private var injectScript: String? = null
    private var loadedSource: OnlineSource? = null

    /** O site aberto (YouTube ou YouTube Music). */
    var source by mutableStateOf(OnlineSource.YOUTUBE)
        private set

    /** Muda quando a WebView é feita de novo (o processo da página caiu): a tela monta a nova. */
    var generation by mutableIntStateOf(0)
        private set

    var isPlaying by mutableStateOf(false)
        private set
    var title by mutableStateOf("")
        private set
    var canGoBack by mutableStateOf(false)
        private set

    /** O efeito que o site disse estar usando (para a Bolha e a notificação, nas próximas etapas). */
    @Volatile var effect: EffectState = EffectState.EMPTY
        private set

    /** Chamado na linha da tela quando o site começa a tocar: o tocador do app pausa. */
    var onSitePlaying: (() -> Unit)? = null

    /** O script pede para ir a outra aba do app ("local", "playlists", "studio"). */
    var onSwitchTab: ((String) -> Unit)? = null

    val hasPage: Boolean get() = web != null && loadedSource != null

    /** A WebView, já com o contexto desta atividade; criada na primeira vez. */
    fun attach(activity: Activity): WebView {
        val current = web
        if (current != null) {
            wrapper?.baseContext = activity
            (current.parent as? ViewGroup)?.removeView(current)
            return current
        }
        val context = MutableContextWrapper(activity)
        wrapper = context
        return WebView(context).also {
            // com a altura "do conteúdo", o 100vh da página vira 0 e a gaveta do SlowCore some
            it.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            web = it
            configure(it, activity.applicationContext)
        }
    }

    /** A atividade foi embora: girar mantém a página; fechar o app de vez para o site. */
    fun detach(activity: Activity) {
        if (wrapper?.baseContext !== activity) return
        if (activity.isFinishing && !activity.isChangingConfigurations) release()
        else wrapper?.baseContext = activity.applicationContext
    }

    /** Abre o site; se ele já está aberto, continua de onde estava. */
    fun open(next: OnlineSource) {
        source = next
        val view = web ?: return
        if (loadedSource == next) return
        loadedSource = next
        view.loadUrl(homeOf(next))
    }

    /** Carrega a página da vez, se a tela acabou de montar a WebView. */
    fun ensureLoaded() {
        val view = web ?: return
        if (loadedSource == null) {
            loadedSource = source
            view.loadUrl(homeOf(source))
        }
    }

    fun goBack(): Boolean {
        val view = web ?: return false
        if (!view.canGoBack()) return false
        view.goBack()
        return true
    }

    /** O tocador do app começou: o site para. */
    fun pauseSite() {
        if (!isPlaying) return
        web?.evaluateJavascript("window.__SLOWCORE_ANDROID_CONTROL__?.pause?.()", null)
    }

    internal fun playbackChanged(playing: Boolean, newTitle: String) {
        title = newTitle.trim().take(200)
        val started = playing && !isPlaying
        isPlaying = playing
        if (started) onSitePlaying?.invoke()
    }

    internal fun effectChanged(state: EffectState) {
        effect = state
    }

    internal fun switchTab(tab: String) {
        when (tab) {
            "youtube" -> open(OnlineSource.YOUTUBE)
            "youtube-music" -> open(OnlineSource.YT_MUSIC)
            else -> onSwitchTab?.invoke(tab)
        }
    }

    fun release() {
        val view = web ?: return
        web = null
        loadedSource = null
        isPlaying = false
        title = ""
        canGoBack = false
        guard.reset()
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.onPause()
        view.removeJavascriptInterface(BRIDGE_NAME)
        view.webViewClient = WebViewClient()
        view.webChromeClient = null
        view.destroy()
        wrapper?.baseContext = view.context.applicationContext
        wrapper = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(view: WebView, app: Context) {
        view.setBackgroundColor(BACKGROUND)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        view.addJavascriptInterface(SiteBridge(app), BRIDGE_NAME)
        // o SoundCloud monta o tocador antes de a página terminar de abrir: o gancho entra primeiro
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            readAsset(app, MEDIA_HOOK_ASSET)?.let { WebViewCompat.addDocumentStartJavaScript(view, it, MEDIA_HOOK_ORIGINS) }
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase() ?: return false
                return scheme != "https" && scheme != "http" // "abrir no app", intent:// e afins ficam de fora
            }

            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(v, url, favicon)
                if (v === web) guard.reset()
            }

            override fun onPageFinished(v: WebView?, url: String?) {
                super.onPageFinished(v, url)
                pageChanged(v, url)
            }

            override fun doUpdateVisitedHistory(v: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(v, url, isReload)
                pageChanged(v, url)
            }

            override fun onRenderProcessGone(v: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                if (v !== web) return true
                val lastUrl = v?.url
                val activity = (wrapper?.baseContext as? Activity)
                release()
                if (activity != null && !lastUrl.isNullOrBlank()) {
                    attach(activity).loadUrl(lastUrl)
                    loadedSource = source
                }
                generation++
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            // YouTube e YT Music pedem "Sair desta página?" quando algo toca; aqui a troca sempre parte da pessoa
            override fun onJsBeforeUnload(v: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                result?.confirm()
                return true
            }
        }
    }

    private fun pageChanged(view: WebView?, url: String?) {
        if (view == null || view !== web || url == null) return
        canGoBack = view.canGoBack()
        // o voltar e os links trocam de site sem passar pelos botões: eles seguem a página
        sourceOf(url)?.let {
            source = it
            loadedSource = it
        }
        val target = SharedUrlParser.parse(url)
        val wanted = target is SharedTarget.YouTubeMobile || target is SharedTarget.YouTubeMusic || target is SharedTarget.WebPlayer
        if (!wanted || !guard.tryBeginProbe(url, SystemClock.elapsedRealtime())) return
        view.evaluateJavascript("window.__SLOWCORE_ANDROID_INJECTED__===true") { probe ->
            guard.finishProbe(url)
            if (view !== web || probe == "true") return@evaluateJavascript
            val script = injectScript ?: readAsset(view.context, INJECT_ASSET)?.also { injectScript = it }
            if (script != null) view.evaluateJavascript(script, null)
        }
    }

    private fun readAsset(context: Context, name: String): String? = runCatching {
        unwrap(context).assets.open(name).bufferedReader().use { it.readText() }
    }.getOrNull()

    private fun unwrap(context: Context): Context = (context as? ContextWrapper)?.applicationContext ?: context

    /** De qual site é o endereço; `null` para os outros (ficam com o botão de antes). */
    internal fun sourceOf(url: String): OnlineSource? {
        val host = runCatching { java.net.URI(url.trim()).host }.getOrNull()?.lowercase()?.removePrefix("www.") ?: return null
        return when (host) {
            "music.youtube.com" -> OnlineSource.YT_MUSIC
            "youtube.com", "m.youtube.com" -> OnlineSource.YOUTUBE
            else -> null
        }
    }

    fun homeOf(source: OnlineSource): String = when (source) {
        OnlineSource.YT_MUSIC -> YOUTUBE_MUSIC_URL
        else -> YOUTUBE_URL
    }

    const val BRIDGE_NAME = "SlowCoreAndroid"
    private const val INJECT_ASSET = "slowcore-inject.js"
    private const val MEDIA_HOOK_ASSET = "slowcore-media-hook.js"
    private val MEDIA_HOOK_ORIGINS = setOf("https://soundcloud.com", "https://*.soundcloud.com")
    private const val YOUTUBE_URL = "https://m.youtube.com"
    private const val YOUTUBE_MUSIC_URL = "https://music.youtube.com"
    private const val BACKGROUND = 0xFF0E1016.toInt()
}
