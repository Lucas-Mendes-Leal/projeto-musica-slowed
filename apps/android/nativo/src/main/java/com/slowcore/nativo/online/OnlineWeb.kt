package com.slowcore.nativo.online

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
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
import com.slowcore.nativo.bubble.NativeBubbleHost
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.studio.EffectState
import com.slowcore.studio.bubble.RadioHandoff
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.MediaCommandScript
import com.slowcore.studio.OnlineBarChip
import com.slowcore.studio.PlaybackDetails
import com.slowcore.studio.WebTabLifecycle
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
    private var app: Context? = null
    private var suspended = false
    /** A página que caiu (o processo dela parou): abre de novo quando a aba aparecer. */
    private var pendingUrl: String? = null

    /** A aba Online está na tela (a tela avisa). */
    var tabVisible = false

    /** O último endereço aberto em Links (SoundCloud, Bandcamp ou outro tocador), N5.6c. */
    var lastLinkUrl by mutableStateOf(SOUNDCLOUD_URL)
        private set

    /** O site aberto (YouTube, YouTube Music ou Links). */
    var source by mutableStateOf(OnlineSource.YOUTUBE)
        private set

    /** Muda quando a WebView precisa ser feita de novo (a página caiu ou foi descartada): a tela monta a nova. */
    var generation by mutableIntStateOf(0)
        private set

    var isPlaying by mutableStateOf(false)
        private set
    var title by mutableStateOf("")
        private set
    var canGoBack by mutableStateOf(false)
        private set

    /** Posição, duração, capa e botões que a página contou (N5.6b, para a notificação). */
    @Volatile var details: PlaybackDetails = PlaybackDetails.EMPTY
        private set

    /** N7.1b: a página está repetindo a música (ou um trecho dela). */
    var repeating = false
        private set

    /** A notificação do site pede para se atualizar (linha da tela). */
    var onStateChanged: (() -> Unit)? = null

    /** O efeito que o site disse estar usando (para a Bolha e a notificação, nas próximas etapas). */
    @Volatile var effect: EffectState = EffectState.EMPTY
        private set

    /** O site tocou depois do tocador do app: as teclas de mídia vão para ele (N5.6b). */
    @Volatile var siteIsLast = false

    /** Chamado na linha da tela quando o site começa a tocar: o tocador do app pausa. */
    var onSitePlaying: (() -> Unit)? = null

    /** O script pede para ir a outra aba do app ("local", "playlists", "studio"). */
    var onSwitchTab: ((String) -> Unit)? = null

    /** N5.6d: o efeito do Player, que vai junto quando uma rádio ou um lançamento abre aqui. */
    var playerEffect: (() -> EffectChoice?)? = null

    @Volatile private var pendingHandoff: SiteHandoff.Pending? = null
    private var listening = false

    val hasPage: Boolean get() = web != null && loadedSource != null

    /** O endereço aberto agora (linha da tela). */
    val pageUrl: String? get() = web?.url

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
        app = activity.applicationContext
        suspended = false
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

    /** Abre um endereço já conferido ([com.slowcore.studio.SharedUrlParser]) no site dele. */
    fun openUrl(next: OnlineSource, url: String) {
        source = next
        if (next == OnlineSource.LINKS) lastLinkUrl = url
        val view = web
        if (view == null) {
            pendingUrl = url
            loadedSource = null
            return
        }
        loadedSource = next
        view.loadUrl(url)
    }

    /** N5.6d: abre a rádio no YouTube Music desta aba, com o efeito, e pausa o Player (duas músicas, não). */
    fun openHandoff(handoff: RadioHandoff) {
        onSitePlaying?.invoke()
        pendingHandoff = SiteHandoff.pending(handoff)
        openUrl(OnlineSource.YT_MUSIC, handoff.url)
        onSwitchTab?.invoke("online")
    }

    /**
     * N5.7d: "Ouvir no SlowCore" na Bolha, com outro app tocando ([BubbleHandoff]): abre o vídeo ou a busca com o
     * efeito escolhido, pausa o Player e vai para esta aba (que pode ainda nem existir, com o app abrindo agora).
     */
    internal fun openBubbleHandoff(next: OnlineSource, url: String, pending: SiteHandoff.Pending) {
        onSitePlaying?.invoke()
        pendingHandoff = pending
        openUrl(next, url)
        val switch = onSwitchTab
        if (switch != null) switch("online") else pendingTab = "online"
    }

    /** A aba pedida antes de a tela existir; a tela lê e apaga ao abrir. */
    var pendingTab: String? = null

    /** A página pergunta, na hora de carregar, se tem um efeito para ela (fio do JavaScript). */
    internal fun consumeHandoff(pageUrl: String?): String {
        val (json, done) = SiteHandoff.take(pendingHandoff, pageUrl, SystemClock.elapsedRealtime())
        if (done) pendingHandoff = null
        return json
    }

    /** SoundCloud e Bandcamp: volta para a página em que estava; se era outro site, abre o início. */
    fun openLinkSite(chip: OnlineBarChip, homeUrl: String) {
        if (OnlineBarChip.activeFor(OnlineSource.LINKS, lastLinkUrl) == chip) open(OnlineSource.LINKS) else openUrl(OnlineSource.LINKS, homeUrl)
    }

    /** Carrega a página da vez; sem WebView (descartada), pede outra para a tela. */
    fun ensureLoaded() {
        val view = web ?: run {
            generation++
            return
        }
        if (loadedSource == null) {
            val url = pendingUrl ?: homeOf(source)
            pendingUrl = null
            loadedSource = sourceOf(url) ?: source
            view.loadUrl(url)
        }
    }

    /** Escondida e sem tocar, a página descansa (como no app antigo); volta ao aparecer ou tocar. */
    fun syncSuspension() {
        val view = web ?: return
        val rest = WebTabLifecycle.shouldSuspendWebView(webTabVisible = tabVisible, webAudioPlaying = isPlaying, hasWebView = true)
        if (rest && !suspended) {
            if (loadedSource != null) view.evaluateJavascript(PAUSE_SCRIPT, null)
            view.onPause()
            suspended = true
        } else if (!rest && suspended) {
            view.onResume()
            suspended = false
        }
    }

    /** Pouca memória: a página escondida e parada é descartada e abre de novo depois. */
    fun trim(level: Int) {
        if (!WebTabLifecycle.shouldReleaseHiddenWebViewOnTrim(level, tabVisible, isPlaying, web != null)) return
        pendingUrl = web?.url?.takeIf { it.startsWith("https://") }
        release()
    }

    /** Um botão da notificação ou da tela de bloqueio ([MediaCommandScript]: só comandos conhecidos). */
    fun command(command: String) {
        val view = web ?: return
        if (!WebTabLifecycle.shouldDispatchJsToWebView(hasWebView = true, hasLoadedPage = loadedSource != null)) return
        MediaCommandScript.build(command)?.let { view.evaluateJavascript(it, null) }
    }

    fun goBack(): Boolean {
        val view = web ?: return false
        if (!view.canGoBack()) return false
        view.goBack()
        return true
    }

    /** O tocador do app começou: o site para. */
    /** Roda um aviso curto na página (ex.: "o timer mudou"); sem página, não faz nada. */
    fun runScript(js: String) {
        if (loadedSource == null) return
        web?.evaluateJavascript(js, null)
    }

    /** N5.6e: a música aberta no site pede para ir a uma playlist (o id é o da música baixada). */
    var addToPlaylistTrackId by mutableStateOf<String?>(null)

    fun pauseSite() {
        if (!isPlaying) return
        web?.evaluateJavascript(PAUSE_SCRIPT, null)
    }

    internal fun playbackChanged(playing: Boolean, newTitle: String) {
        title = newTitle.trim().take(200)
        // como no app antigo: só tocando (pausar e pular passam por títulos de transição, como "YouTube Music")
        if (playing && isSongTitle(title)) SiteSleep.titleChanged(title)
        if (playing) SiteSleep.onPlaying()
        val started = playing && !isPlaying
        isPlaying = playing
        if (started) {
            siteIsLast = true
            onSitePlaying?.invoke()
            app?.let(SiteSessionService::start)
        }
        syncSuspension()
        onStateChanged?.invoke()
        NativeBubbleHost.siteChanged()
    }

    internal fun detailsChanged(next: PlaybackDetails) {
        details = next
        onStateChanged?.invoke()
    }

    internal fun repeatChanged(on: Boolean) {
        repeating = on
        onStateChanged?.invoke()
    }

    internal fun effectChanged(state: EffectState) {
        effect = state
        NativeBubbleHost.siteChanged()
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
        details = PlaybackDetails.EMPTY
        repeating = false
        siteIsLast = false
        suspended = false
        guard.reset()
        onStateChanged?.invoke()
        NativeBubbleHost.siteChanged()
        app?.let(SiteSessionService::stop)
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
        if (!listening) {
            listening = true
            // o botão de baixar do painel acompanha o download (andamento, "já baixada"), como no app antigo
            val main = Handler(Looper.getMainLooper())
            PersonalPlaylistManager.addListener { main.post { runScript("window.__SLOWCORE_PLAYLIST_UPDATED__?.()") } }
        }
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
                pendingUrl = v?.url?.takeIf { it.startsWith("https://") }
                release()
                if (tabVisible) generation++ // aparecendo, já abre de novo; escondida, espera a aba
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
        val site = sourceOf(url)
        if (site != null) {
            source = site
            loadedSource = site
        } else if (source == OnlineSource.LINKS && url.startsWith("https://")) {
            lastLinkUrl = url
        }
        val target = SharedUrlParser.parse(url)
        val wanted = (target is SharedTarget.YouTubeMobile || target is SharedTarget.YouTubeMusic || target is SharedTarget.WebPlayer) &&
            !isSignInPage(url)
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

    /** N5.6e: a página de entrar na conta do Google fica sem o botão do SlowCore (não tem música e ele tapa o "Próxima"). */
    internal fun isSignInPage(url: String?): Boolean {
        val host = runCatching { java.net.URI(url?.trim().orEmpty()).host?.lowercase() }.getOrNull() ?: return false
        return SIGN_IN_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    private val SIGN_IN_HOSTS = listOf("accounts.google.com", "accounts.youtube.com")

    fun homeOf(source: OnlineSource): String = when (source) {
        OnlineSource.YT_MUSIC -> YOUTUBE_MUSIC_URL
        OnlineSource.LINKS -> lastLinkUrl
        OnlineSource.YOUTUBE -> YOUTUBE_URL
    }

    const val BRIDGE_NAME = "SlowCoreAndroid"
    private const val PAUSE_SCRIPT = "window.__SLOWCORE_ANDROID_CONTROL__?.pause?.()"
    private const val INJECT_ASSET = "slowcore-inject.js"
    private const val MEDIA_HOOK_ASSET = "slowcore-media-hook.js"
    private val MEDIA_HOOK_ORIGINS = setOf("https://soundcloud.com", "https://*.soundcloud.com")
    private const val YOUTUBE_URL = "https://m.youtube.com"
    private const val YOUTUBE_MUSIC_URL = "https://music.youtube.com"
    const val SOUNDCLOUD_URL = "https://soundcloud.com"
    const val BANDCAMP_URL = "https://bandcamp.com"
    private const val BACKGROUND = 0xFF0E1016.toInt()
}
