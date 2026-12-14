package com.slowcore.studio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.InputFilter
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.slowcore.studio.bubble.BubbleAutoShow
import com.slowcore.studio.bubble.BubblePrefs
import com.slowcore.studio.bubble.FloatingBubbleService
import com.slowcore.studio.bubble.NowPlayingReader
import com.slowcore.studio.bubble.RadioHandoff
import com.slowcore.studio.bubble.WebHandoffPlanner
import com.slowcore.studio.playlist.DownloadStage
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import com.slowcore.studio.playlist.PlaylistCollectionStore
import com.slowcore.studio.playlist.YouTubeUrlValidator
import com.slowcore.studio.playlist.YouTubeValidationResult
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webViewContainer: FrameLayout
    private lateinit var localWebView: WebView
    private var youtubeWebView: WebView? = null
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var webControlsBar: LinearLayout
    private lateinit var webUrlInput: EditText
    private lateinit var webOpenBtn: Button
    private lateinit var btnShortcutSoundCloud: Button
    private lateinit var btnShortcutBandcamp: Button

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var activeTab: Int = R.id.nav_local
    private var localWebViewLoaded = false
    private var youtubeWebViewPaused = false
    private val injectionGuard = WebInjectionProbeGuard()
    private var loadedYoutubeHost: String? = null
    private var lastWebPlayerUrl: String = SOUNDCLOUD_URL
    private var suppressNavSelection = false
    private var notificationPermissionRequested = false
    private var hasActiveMediaSession = false
    private var lastPlayingSource: String? = null
    private val lastEffectBySource = mutableMapOf<String, EffectState>()
    @Volatile
    private var currentLocalScreen: String = LOCAL_SCREEN_STUDIO
    @Volatile
    private var lastNotifiedDoneKey: String? = null

    private val mediaCommandListener: (String) -> Unit = { command ->
        runOnUiThread {
            handleMediaControlCommand(command)
        }
    }

    private val playlistUpdateListener: () -> Unit = {
        runOnUiThread {
            if (localWebViewLoaded) {
                localWebView.evaluateJavascript("window.__SLOWCORE_PLAYLIST_UPDATED__?.()", null)
            }
            if (WebTabLifecycle.shouldDispatchJsToWebView(youtubeWebView != null, loadedYoutubeHost != null && !youtubeWebViewPaused)) {
                youtubeWebView?.evaluateJavascript("window.__SLOWCORE_PLAYLIST_UPDATED__?.()", null)
            }
            val state = PersonalPlaylistManager.getState()
            if (state.stage == DownloadStage.DONE && !state.trackId.isNullOrBlank()) {
                val key = "${state.trackId}:${state.message}"
                if (activeTab != R.id.nav_local && activeTab != R.id.nav_playlists && lastNotifiedDoneKey != key) {
                    lastNotifiedDoneKey = key
                    Toast.makeText(this, state.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private val sleepTimerListener: (SleepTimerSnapshot) -> Unit = {
        runOnUiThread {
            if (localWebViewLoaded) {
                localWebView.evaluateJavascript("window.__SLOWCORE_SLEEP_TIMER_UPDATED__?.()", null)
            }
            if (WebTabLifecycle.shouldDispatchJsToWebView(youtubeWebView != null, loadedYoutubeHost != null && !youtubeWebViewPaused)) {
                youtubeWebView?.evaluateJavascript("window.__SLOWCORE_SLEEP_TIMER_UPDATED__?.()", null)
            }
        }
    }

    private val injectScript: String by lazy {
        assets.open("slowcore-inject.js").bufferedReader().use { it.readText() }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uris: Array<Uri>? = if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            when {
                data?.data != null -> arrayOf(data.data!!)
                data?.clipData != null -> {
                    val clip = data.clipData!!
                    Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
                }
                else -> null
            }
        } else {
            null
        }
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    private var awaitingOverlayPermission = false
    private var pendingAutoShowEnable = false
    private var pendingDeviceImportPlaylistId: String? = null

    private val deviceAudioPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        val targetPlaylistId = pendingDeviceImportPlaylistId
        pendingDeviceImportPlaylistId = null
        if (uris.isEmpty()) return@registerForActivityResult
        PersonalPlaylistManager.importDeviceAudioFiles(
            context = this,
            uris = uris,
            targetPlaylistId = targetPlaylistId,
        ) { result ->
            runOnUiThread {
                val addedCount = result.addedTracks.size
                val dupCount = result.duplicateTracks.size
                val message = when {
                    addedCount == 1 && dupCount == 0 -> getString(R.string.import_local_added_one)
                    addedCount > 1 && dupCount == 0 ->
                        getString(R.string.import_local_added_many, addedCount)
                    addedCount > 0 && dupCount > 0 ->
                        getString(R.string.import_local_added_with_duplicates, addedCount, dupCount)
                    dupCount > 0 -> getString(R.string.import_local_duplicate_only)
                    else -> getString(R.string.import_local_failed)
                }
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Pedido da Bolha (5C.1); só a página do endereço pedido lê, uma única vez. */
    @Volatile
    private var pendingWebHandoff: PendingWebHandoff? = null

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { _ ->
        onOverlayPermissionResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webViewContainer = findViewById(R.id.webViewContainer)
        localWebView = findViewById(R.id.localWebView)
        bottomNav = findViewById(R.id.bottomNav)
        webControlsBar = findViewById(R.id.webControlsBar)
        webUrlInput = findViewById(R.id.webUrlInput)
        webOpenBtn = findViewById(R.id.webOpenBtn)
        btnShortcutSoundCloud = findViewById(R.id.btnShortcutSoundCloud)
        btnShortcutBandcamp = findViewById(R.id.btnShortcutBandcamp)

        MediaControlBridge.register(mediaCommandListener)
        PersonalPlaylistManager.addListener(playlistUpdateListener)
        MediaPlaybackService.addSleepTimerListener(sleepTimerListener)

        // Só no APK de teste (debug): permite inspecionar os WebViews pelo
        // chrome://inspect com o celular no cabo. O APK de release fica fechado.
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        val initialTab = StartTabPlanner.choose(PersonalPlaylistManager.getStore(this).list().isNotEmpty())
        val initialNavId = if (initialTab == InitialAppTab.PLAYLISTS) R.id.nav_playlists else R.id.nav_local
        activeTab = initialNavId
        currentLocalScreen = if (initialTab == InitialAppTab.PLAYLISTS) LOCAL_SCREEN_PLAYLISTS else LOCAL_SCREEN_STUDIO

        setupLocalWebView()
        setupWebControls()
        setupBottomNavigation(initialNavId)
        setupBackNavigation()
        handleIncomingIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        FloatingBubbleService.stopIfAutoOpened(this)
    }

    override fun onResume() {
        super.onResume()
        MediaPlaybackService.renewFromVisibleApp()
        // A tela de Configurações pode devolver o resultado antes de o usuário
        // voltar (outra tarefa): a conferência de verdade acontece aqui.
        onOverlayPermissionResult()
        notifyBubbleCardUpdated()
    }

    override fun onPause() {
        flushLocalPlaybackResume()
        super.onPause()
    }

    override fun onStop() {
        flushLocalPlaybackResume()
        super.onStop()
        maybeAutoShowBubble()
    }

    private fun flushLocalPlaybackResume() {
        if (::localWebView.isInitialized && localWebViewLoaded) {
            localWebView.evaluateJavascript("window.__SLOWCORE_FLUSH_RESUME__?.()", null)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (
            WebTabLifecycle.shouldReleaseHiddenWebViewOnTrim(
                trimLevel = level,
                webTabVisible = isWebTabActive(),
                webAudioPlaying = isWebAudioPlaying(),
                hasWebView = youtubeWebView != null,
            )
        ) {
            releaseYouTubeWebView()
        }
    }

    /** O usuário saiu pelo botão Início ou Recentes (apagar a tela não passa por aqui). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val prefs = getSharedPreferences(NOTICE_PREFS, MODE_PRIVATE)
        val timesShown = prefs.getInt(KEY_YOUTUBE_LEAVE_SHOWN, 0)
        val webPlaying = MediaPlaybackService.isAppPlaying && lastPlayingSource == SOURCE_WEB
        if (!YouTubeLeaveNotice.shouldShow(webPlaying, youtubeWebView?.url, timesShown)) return
        prefs.edit().putInt(KEY_YOUTUBE_LEAVE_SHOWN, timesShown + 1).apply()
        Toast.makeText(applicationContext, R.string.youtube_leave_notice, Toast.LENGTH_LONG).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupLocalWebView() {
        val playlistDir = PersonalPlaylistManager.playlistDir(this)
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .addPathHandler("/playlist/", WebViewAssetLoader.InternalStoragePathHandler(this, playlistDir))
            .build()

        localWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
        }

        localWebView.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                localWebViewLoaded = true
                notifyLocalScreen(currentLocalScreen)
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                if (view !== localWebView) return true
                recreateLocalWebView()
                return true
            }
        }

        localWebView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?,
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback

                return try {
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                        putExtra(
                            Intent.EXTRA_MIME_TYPES,
                            arrayOf("audio/*", "application/json", "text/plain"),
                        )
                        // Fila do Arquivo Local: permite escolher várias músicas de uma vez
                        val allowMultiple =
                            fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
                    }
                    fileChooserLauncher.launch(Intent.createChooser(intent, "Selecionar áudio"))
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }

        localWebView.addJavascriptInterface(SlowCoreJsBridge(SOURCE_LOCAL), "SlowCoreAndroid")
        localWebView.loadUrl(LOCAL_STUDIO_URL)
    }

    private fun isWebTabActive(): Boolean {
        return WebTabLifecycle.isWebTab(activeTab, R.id.nav_local, R.id.nav_playlists)
    }

    private fun isWebAudioPlaying(): Boolean {
        return MediaPlaybackService.isAppPlaying && lastPlayingSource == SOURCE_WEB
    }

    private fun hostMarkerForTab(tabId: Int): String = when (tabId) {
        R.id.nav_ytmusic -> YOUTUBE_MUSIC_HOST
        R.id.nav_web -> WEB_PLAYER_HOST
        else -> YOUTUBE_MOBILE_HOST
    }

    private fun ensureYouTubeWebView(): WebView {
        youtubeWebView?.let { return it }
        val webView = WebView(this).apply {
            id = View.generateViewId()
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.studio_bg))
            visibility = View.GONE
        }
        webViewContainer.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        youtubeWebView = webView
        youtubeWebViewPaused = false
        configureYouTubeWebView(webView)
        return webView
    }

    private fun releaseYouTubeWebView() {
        val existing = youtubeWebView ?: return
        youtubeWebView = null
        loadedYoutubeHost = null
        youtubeWebViewPaused = false
        injectionGuard.reset()
        webViewContainer.removeView(existing)
        existing.stopLoading()
        existing.onPause()
        existing.removeJavascriptInterface("SlowCoreAndroid")
        existing.webViewClient = WebViewClient()
        existing.webChromeClient = null
        existing.destroy()
    }

    private fun recreateLocalWebView() {
        val old = localWebView
        localWebViewLoaded = false
        webViewContainer.removeView(old)
        old.stopLoading()
        old.removeJavascriptInterface("SlowCoreAndroid")
        old.webViewClient = WebViewClient()
        old.webChromeClient = null
        old.destroy()

        val fresh = WebView(this).apply {
            id = R.id.localWebView
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.studio_bg))
            visibility = if (isWebTabActive()) View.GONE else View.VISIBLE
        }
        webViewContainer.addView(
            fresh,
            0,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        localWebView = fresh
        setupLocalWebView()
    }

    private fun syncYouTubeWebViewSuspension() {
        val webView = youtubeWebView ?: return
        val shouldPause = WebTabLifecycle.shouldSuspendWebView(
            webTabVisible = isWebTabActive(),
            webAudioPlaying = isWebAudioPlaying(),
            hasWebView = true,
        )
        if (shouldPause && !youtubeWebViewPaused) {
            if (loadedYoutubeHost != null) {
                webView.evaluateJavascript("window.__SLOWCORE_ANDROID_CONTROL__?.pause?.()", null)
            }
            webView.onPause()
            youtubeWebViewPaused = true
        } else if (!shouldPause && youtubeWebViewPaused) {
            webView.onResume()
            youtubeWebViewPaused = false
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureYouTubeWebView(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        webView.addJavascriptInterface(SlowCoreJsBridge(SOURCE_WEB), "SlowCoreAndroid")

        // Etapa 10.9: o SoundCloud monta o player antes de a página terminar de abrir; o gancho
        // precisa entrar primeiro. Sem esse recurso no WebView, sobram só velocidade e tom.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val mediaHook = assets.open(MEDIA_HOOK_ASSET).bufferedReader().use { it.readText() }
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                mediaHook,
                SITE_MEDIA_HOOK_ORIGINS,
            )
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val url = request?.url ?: return false
                val scheme = url.scheme?.lowercase()
                return scheme != "https" && scheme != "http"
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (view === youtubeWebView) {
                    injectionGuard.reset()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                maybeInjectPlayerOverlay(view, url)
            }

            override fun doUpdateVisitedHistory(
                view: WebView?,
                url: String?,
                isReload: Boolean,
            ) {
                super.doUpdateVisitedHistory(view, url, isReload)
                maybeInjectPlayerOverlay(view, url)
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                if (view !== youtubeWebView) return true
                val activeWeb = isWebTabActive()
                val lastUrl = view?.url
                releaseYouTubeWebView()
                if (activeWeb && !lastUrl.isNullOrBlank()) {
                    openWebUrl(activeTab, hostMarkerForTab(activeTab), lastUrl)
                }
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            // YouTube/YT Music pedem "Sair desta página?" quando algo está tocando. Dentro do
            // SlowCore a troca de página sempre parte do usuário (abas, Bolha), então confirma.
            override fun onJsBeforeUnload(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?,
            ): Boolean {
                result?.confirm()
                return true
            }
        }
    }

    private fun setupWebControls() {
        webOpenBtn.setOnClickListener {
            openTypedWebUrl()
        }
        webUrlInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                openTypedWebUrl()
                true
            } else {
                false
            }
        }
        btnShortcutSoundCloud.setOnClickListener {
            openWebUrl(R.id.nav_web, WEB_PLAYER_HOST, SOUNDCLOUD_URL)
        }
        btnShortcutBandcamp.setOnClickListener {
            openWebUrl(R.id.nav_web, WEB_PLAYER_HOST, BANDCAMP_URL)
        }
    }

    private fun openTypedWebUrl() {
        val rawText = webUrlInput.text?.toString()
        hideKeyboardAndClearFocus()

        when (val target = SharedUrlParser.parseUserInput(rawText)) {
            is SharedTarget.YouTubeMobile -> {
                openWebUrl(R.id.nav_youtube, YOUTUBE_MOBILE_HOST, target.url)
            }
            is SharedTarget.YouTubeMusic -> {
                openWebUrl(R.id.nav_ytmusic, YOUTUBE_MUSIC_HOST, target.url)
            }
            is SharedTarget.WebPlayer -> {
                openWebUrl(R.id.nav_web, WEB_PLAYER_HOST, target.url)
            }
            is SharedTarget.DrmRestricted -> {
                showDrmShareNotice(target.serviceName)
            }
            SharedTarget.Invalid -> {
                Toast.makeText(
                    this,
                    getString(R.string.share_invalid_url),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun hideKeyboardAndClearFocus() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(webUrlInput.windowToken, 0)
        webUrlInput.clearFocus()
    }

    private fun maybeInjectPlayerOverlay(view: WebView?, url: String?) {
        if (view == null || url == null) return
        val target = SharedUrlParser.parse(url)
        val shouldInject =
            target is SharedTarget.YouTubeMobile ||
                target is SharedTarget.YouTubeMusic ||
                target is SharedTarget.WebPlayer

        if (shouldInject && injectionGuard.tryBeginProbe(url, SystemClock.elapsedRealtime())) {
            view.evaluateJavascript("window.__SLOWCORE_ANDROID_INJECTED__===true") { probeResult ->
                injectionGuard.finishProbe(url)
                if (view !== youtubeWebView) return@evaluateJavascript
                if (probeResult != "true") {
                    view.evaluateJavascript(injectScript, null)
                }
            }
        }

        if (activeTab == R.id.nav_web && url.startsWith("http")) {
            lastWebPlayerUrl = url
            if (!webUrlInput.hasFocus() && webUrlInput.text?.toString() != url) {
                webUrlInput.setText(url)
            }
        }
    }

    private fun setupBottomNavigation(initialTabId: Int) {
        bottomNav.setOnItemSelectedListener { item ->
            if (suppressNavSelection) {
                activeTab = item.itemId
                return@setOnItemSelectedListener true
            }
            selectTab(item.itemId)
            true
        }
        if (bottomNav.selectedItemId != initialTabId) {
            bottomNav.selectedItemId = initialTabId
        } else {
            selectTab(initialTabId)
        }
    }

    private fun openWebUrl(tabId: Int, hostMarker: String, url: String) {
        activeTab = tabId
        loadedYoutubeHost = hostMarker
        if (tabId == R.id.nav_web) {
            lastWebPlayerUrl = url
            webUrlInput.setText(url)
        }
        webControlsBar.visibility = if (tabId == R.id.nav_web) View.VISIBLE else View.GONE
        localWebView.visibility = View.GONE
        val webView = ensureYouTubeWebView()
        webView.visibility = View.VISIBLE
        syncYouTubeWebViewSuspension()
        if (bottomNav.selectedItemId != tabId) {
            suppressNavSelection = true
            try {
                bottomNav.selectedItemId = tabId
            } finally {
                suppressNavSelection = false
            }
        }
        webView.loadUrl(url)
    }

    private fun handleIncomingIntent(incomingIntent: Intent?) {
        if (incomingIntent?.getStringExtra(EXTRA_OPEN_TAB) == TAB_WEB_HANDOFF) {
            incomingIntent.removeExtra(EXTRA_OPEN_TAB)
            openBubbleHandoff(incomingIntent)
            return
        }
        if (incomingIntent?.getStringExtra(EXTRA_OPEN_TAB) == TAB_LOCAL) {
            // Abrir direto no Arquivo Local (ex.: atalhos internos)
            incomingIntent.removeExtra(EXTRA_OPEN_TAB)
            showLocalTab()
            return
        }
        if (incomingIntent?.action != Intent.ACTION_SEND) {
            return
        }
        val mimeType = incomingIntent.type?.lowercase() ?: return
        if (!mimeType.startsWith("text/")) {
            return
        }

        val sharedText = incomingIntent.getStringExtra(Intent.EXTRA_TEXT)
            ?: incomingIntent.getStringExtra(Intent.EXTRA_SUBJECT)
        incomingIntent.action = null

        when (val target = SharedUrlParser.parse(sharedText)) {
            is SharedTarget.YouTubeMobile -> {
                if (YouTubeUrlValidator.validate(target.url) is YouTubeValidationResult.Valid) {
                    showYouTubeShareDialog(target)
                } else {
                    openWebUrl(R.id.nav_youtube, YOUTUBE_MOBILE_HOST, target.url)
                }
            }
            is SharedTarget.YouTubeMusic -> {
                if (YouTubeUrlValidator.validate(target.url) is YouTubeValidationResult.Valid) {
                    showYouTubeShareDialog(target)
                } else {
                    openWebUrl(R.id.nav_ytmusic, YOUTUBE_MUSIC_HOST, target.url)
                }
            }
            is SharedTarget.WebPlayer -> {
                Toast.makeText(
                    this,
                    getString(R.string.share_opening_web),
                    Toast.LENGTH_SHORT,
                ).show()
                openWebUrl(R.id.nav_web, WEB_PLAYER_HOST, target.url)
            }
            is SharedTarget.DrmRestricted -> {
                showDrmShareNotice(target.serviceName)
            }
            SharedTarget.Invalid -> {
                Toast.makeText(
                    this,
                    getString(R.string.share_invalid_url),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    /**
     * Etapa 5C.1: a Bolha pede Slowed/Nightcore/Sped Up "de verdade". Só aceita YouTube e
     * YouTube Music (mesma validação do Compartilhar) e presets da lista da Bolha.
     */
    private fun openBubbleHandoff(handoffIntent: Intent) {
        val presetId = handoffIntent.getStringExtra(EXTRA_HANDOFF_PRESET)
        if (!WebHandoffPlanner.isAllowedPreset(presetId)) return
        val label = handoffIntent.getStringExtra(EXTRA_HANDOFF_LABEL)?.take(60) ?: presetId!!
        // Fase 8: até 2 ambientes, validados de novo aqui (grupo e par que combina)
        val ambiences = WebHandoffPlanner.validAmbiences(
            presetId,
            handoffIntent.getStringExtra(EXTRA_HANDOFF_AMBIENCE),
            handoffIntent.getStringExtra(EXTRA_HANDOFF_SECOND_AMBIENCE),
        )
        val query = handoffIntent.getStringExtra(EXTRA_HANDOFF_QUERY)?.take(120)
        val target = SharedUrlParser.parse(handoffIntent.getStringExtra(EXTRA_HANDOFF_URL))
        val resumeMs = handoffIntent.getLongExtra(EXTRA_HANDOFF_RESUME_MS, -1L)
        val durationMs = handoffIntent.getLongExtra(EXTRA_HANDOFF_DURATION_MS, -1L)
        val targetUrl = (target as? SharedTarget.YouTubeMobile)?.url
            ?: (target as? SharedTarget.YouTubeMusic)?.url
        if (targetUrl == null) {
            pendingWebHandoff = null
            return
        }
        val json = JSONObject().apply {
            put("presetId", presetId)
            ambiences.getOrNull(0)?.let { put("ambienceId", it) }
            ambiences.getOrNull(1)?.let { put("secondAmbienceId", it) }
            put("autoplayFirstResult", handoffIntent.getBooleanExtra(EXTRA_HANDOFF_AUTOPLAY, false))
            if (resumeMs > 0 && durationMs > 0) {
                put("resumeAtMs", resumeMs)
                put("expectedDurationMs", durationMs)
            }
        }.toString()
        pendingWebHandoff = PendingWebHandoff(json, targetUrl, SystemClock.elapsedRealtime())
        when (target) {
            is SharedTarget.YouTubeMobile -> openWebUrl(R.id.nav_youtube, YOUTUBE_MOBILE_HOST, target.url)
            is SharedTarget.YouTubeMusic -> openWebUrl(R.id.nav_ytmusic, YOUTUBE_MUSIC_HOST, target.url)
            else -> return
        }
        val message = if (query.isNullOrBlank()) {
            getString(R.string.handoff_opening_home, label)
        } else {
            getString(R.string.handoff_opening_query, query, label)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** Etapa 13.1: abre a rádio no YouTube Music (ou busca para faixas locais sem videoId). */
    private fun openRadioHandoff(radio: RadioHandoff) {
        openYouTubeMusicHandoff(
            handoff = radio,
            toastMessageRes = if (radio.videoId != null) R.string.radio_opening else R.string.radio_opening_search,
        )
    }

    /** Etapa 13.3: abre um lançamento no YouTube Music mantendo o efeito atual. */
    private fun openReleaseHandoff(handoff: RadioHandoff) {
        openYouTubeMusicHandoff(
            handoff = handoff,
            toastMessageRes = R.string.release_opening,
        )
    }

    private fun openYouTubeMusicHandoff(handoff: RadioHandoff, toastMessageRes: Int) {
        localWebView.evaluateJavascript("window.__SLOWCORE_ANDROID_CONTROL__?.pause?.()", null)
        if (handoff.presetId != null) {
            val json = JSONObject().apply {
                put("presetId", handoff.presetId)
                handoff.ambienceId?.let { put("ambienceId", it) }
                handoff.secondAmbienceId?.let { put("secondAmbienceId", it) }
                put("autoplayFirstResult", handoff.autoplayFirstResult)
            }.toString()
            pendingWebHandoff = PendingWebHandoff(json, handoff.url, SystemClock.elapsedRealtime())
        } else {
            pendingWebHandoff = null
        }
        openWebUrl(R.id.nav_ytmusic, YOUTUBE_MUSIC_HOST, handoff.url)
        Toast.makeText(this, toastMessageRes, Toast.LENGTH_SHORT).show()
    }

    private fun showYouTubeShareDialog(target: SharedTarget) {
        val (tabId, hostMarker, url) = when (target) {
            is SharedTarget.YouTubeMobile -> Triple(R.id.nav_youtube, YOUTUBE_MOBILE_HOST, target.url)
            is SharedTarget.YouTubeMusic -> Triple(R.id.nav_ytmusic, YOUTUBE_MUSIC_HOST, target.url)
            else -> return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.share_yt_title)
            .setMessage(R.string.share_yt_message)
            .setPositiveButton(R.string.share_yt_action_play) { _, _ ->
                openWebUrl(tabId, hostMarker, url)
            }
            .setNeutralButton(R.string.share_yt_action_download) { _, _ ->
                showPlaylistsTab()
                val started = PersonalPlaylistManager.startDownload(this, url)
                val msgRes = if (started) {
                    R.string.playlist_download_started
                } else {
                    R.string.playlist_download_busy
                }
                Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.share_yt_action_cancel, null)
            .show()
    }

    private fun showDrmShareNotice(serviceName: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.share_drm_title, serviceName))
            .setMessage(getString(R.string.share_drm_message))
            .setPositiveButton(R.string.share_drm_action_local) { _, _ -> showLocalTab() }
            .setNeutralButton(R.string.share_drm_action_bubble) { _, _ -> requestFloatingBubble() }
            .setNegativeButton(R.string.share_drm_action_close, null)
            .show()
    }

    private fun showLocalTab() {
        if (bottomNav.selectedItemId != R.id.nav_local) {
            bottomNav.selectedItemId = R.id.nav_local
        } else {
            selectTab(R.id.nav_local)
        }
    }

    private fun showPlaylistsTab() {
        if (bottomNav.selectedItemId != R.id.nav_playlists) {
            bottomNav.selectedItemId = R.id.nav_playlists
        } else {
            selectTab(R.id.nav_playlists)
        }
    }

    /** Janela nativa pós-download: funciona com segurança tanto na aba Playlists quanto na gaveta do YouTube. */
    private fun showAddToPlaylistDialog(track: PersonalPlaylistTrack) {
        if (isFinishing || isDestroyed) return
        val collectionStore = PersonalPlaylistManager.getCollectionStore(this)
        val playlists = collectionStore.list()
        val labels = playlists.map { it.name }.toTypedArray()
        val checked = BooleanArray(playlists.size) { index ->
            track.id in playlists[index].trackIds
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.add_to_playlist_title)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(R.string.add_to_playlist_save) { _, _ ->
                val selectedIds = playlists.indices
                    .filter { checked[it] }
                    .map { playlists[it].id }
                    .toSet()
                collectionStore.setTrackMembership(track.id, selectedIds)
                PersonalPlaylistManager.notifyCollectionsChanged()
                val msg = if (selectedIds.isEmpty()) {
                    getString(R.string.add_to_playlist_saved_none)
                } else {
                    getString(R.string.add_to_playlist_saved, track.title)
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.add_to_playlist_new) { _, _ ->
                val selectedIds = playlists.indices
                    .filter { checked[it] }
                    .map { playlists[it].id }
                    .toSet()
                showCreatePlaylistForTrackDialog(track, selectedIds)
            }
            .setNegativeButton(R.string.share_yt_action_cancel, null)
            .show()
    }

    private fun showCreatePlaylistForTrackDialog(
        track: PersonalPlaylistTrack,
        selectedPlaylistIds: Set<String>,
    ) {
        if (isFinishing || isDestroyed) return
        val padding = (20 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            isSingleLine = true
            hint = getString(R.string.add_to_playlist_new_hint)
            filters = arrayOf(InputFilter.LengthFilter(PlaylistCollectionStore.MAX_NAME_LENGTH))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            addView(input)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.add_to_playlist_new_title)
            .setView(container)
            .setPositiveButton(R.string.add_to_playlist_new_create) { _, _ ->
                val collectionStore = PersonalPlaylistManager.getCollectionStore(this)
                val created = collectionStore.save(
                    id = null,
                    name = input.text?.toString().orEmpty(),
                )
                if (created == null) {
                    Toast.makeText(this, R.string.add_to_playlist_new_empty, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                collectionStore.setTrackMembership(track.id, selectedPlaylistIds + created.id)
                PersonalPlaylistManager.notifyCollectionsChanged()
                Toast.makeText(
                    this,
                    getString(R.string.add_to_playlist_created, created.name),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            .setNegativeButton(R.string.share_yt_action_cancel, null)
            .show()
    }

    // ---------- Bolha Flutuante (Etapa 5B.2, docs/design.md 6.4) ----------

    /** "Mostrar Bolha Flutuante": a permissão só é pedida aqui, nunca ao abrir o app. */
    private fun requestFloatingBubble(forAutoShow: Boolean = false) {
        if (FloatingBubbleService.canShow(this)) {
            if (forAutoShow) {
                BubblePrefs(this).autoShow = true
                notifyBubbleCardUpdated()
                Toast.makeText(this, R.string.bubble_auto_show_enabled, Toast.LENGTH_LONG).show()
            } else {
                startFloatingBubble()
            }
            return
        }
        pendingAutoShowEnable = forAutoShow
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.bubble_setup_title)
            .setMessage(R.string.bubble_setup_message)
            .setPositiveButton(R.string.bubble_setup_allow) { _, _ -> openOverlayPermissionScreen() }
            .setNeutralButton(R.string.bubble_setup_advanced) { _, _ ->
                pendingAutoShowEnable = false
                notifyBubbleCardUpdated()
                showFloatingBubbleOptions()
            }
            .setNegativeButton(R.string.bubble_setup_later) { _, _ ->
                pendingAutoShowEnable = false
                notifyBubbleCardUpdated()
            }
            .setOnCancelListener {
                pendingAutoShowEnable = false
                notifyBubbleCardUpdated()
            }
            .show()
    }

    private fun openOverlayPermissionScreen() {
        awaitingOverlayPermission = true
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        try {
            overlayPermissionLauncher.launch(intent)
        } catch (error: RuntimeException) {
            awaitingOverlayPermission = false
            pendingAutoShowEnable = false
            BubblePrefs(this).autoShow = false
            notifyBubbleCardUpdated()
            Toast.makeText(this, R.string.bubble_permission_denied, Toast.LENGTH_LONG).show()
        }
    }

    private fun onOverlayPermissionResult() {
        if (!awaitingOverlayPermission) return
        if (FloatingBubbleService.canShow(this)) {
            awaitingOverlayPermission = false
            completeOverlayPermissionGranted()
            return
        }
        // Alguns aparelhos demoram um instante para refletir a permissão nova
        localWebView.removeCallbacks(overlayRecheck)
        localWebView.postDelayed(overlayRecheck, OVERLAY_RECHECK_DELAY_MS)
    }

    private val overlayRecheck = Runnable {
        if (!awaitingOverlayPermission || isFinishing) return@Runnable
        if (!hasWindowFocus()) return@Runnable // ainda nas Configurações: espera o próximo onResume
        awaitingOverlayPermission = false
        if (FloatingBubbleService.canShow(this)) {
            completeOverlayPermissionGranted()
        } else {
            pendingAutoShowEnable = false
            BubblePrefs(this).autoShow = false
            notifyBubbleCardUpdated()
            Toast.makeText(this, R.string.bubble_permission_denied, Toast.LENGTH_LONG).show()
        }
    }

    private fun completeOverlayPermissionGranted() {
        if (pendingAutoShowEnable) {
            pendingAutoShowEnable = false
            BubblePrefs(this).autoShow = true
            notifyBubbleCardUpdated()
            Toast.makeText(this, R.string.bubble_auto_show_enabled, Toast.LENGTH_LONG).show()
        } else {
            startFloatingBubble()
            notifyBubbleCardUpdated()
        }
    }

    private fun notifyBubbleCardUpdated() {
        localWebView.evaluateJavascript("window.__SLOWCORE_BUBBLE_UPDATED__?.()", null)
    }

    private fun maybeAutoShowBubble() {
        if (isChangingConfigurations || isFinishing || awaitingOverlayPermission || filePathCallback != null) {
            return
        }
        val screenInteractive = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val shouldShow = BubbleAutoShow.shouldShow(
            autoShowEnabled = BubblePrefs(this).autoShow,
            hasOverlayPermission = FloatingBubbleService.canShow(this),
            alreadyRunning = FloatingBubbleService.isRunning,
            appPlaying = MediaPlaybackService.isAppPlaying,
            screenInteractive = screenInteractive,
            playingFromWeb = lastPlayingSource == SOURCE_WEB,
            webPageUrl = youtubeWebView?.url,
        )
        if (shouldShow) {
            FloatingBubbleService.startAuto(this)
        }
    }

    private fun startFloatingBubble() {
        ensureNotificationPermissionOnce()
        if (FloatingBubbleService.start(this)) {
            Toast.makeText(this, R.string.bubble_started, Toast.LENGTH_LONG).show()
        }
    }

    /** Camada 2 (mix global) e Camada 3 (DUMP via ADB/Shizuku), sempre opcionais. */
    private fun showFloatingBubbleOptions() {
        val prefs = BubblePrefs(this)
        val padding = (20 * resources.displayMetrics.density).toInt()
        val dumpGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.DUMP) ==
            PackageManager.PERMISSION_GRANTED
        val command = "adb shell pm grant $packageName android.permission.DUMP"

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
        }
        val globalMix = MaterialCheckBox(this).apply {
            setText(R.string.bubble_advanced_global_mix)
            isChecked = prefs.globalMixFallback
            minHeight = (48 * resources.displayMetrics.density).toInt()
        }
        content.addView(globalMix)
        content.addView(
            TextView(this).apply {
                setText(if (dumpGranted) R.string.bubble_advanced_dump_on else R.string.bubble_advanced_dump_off)
                setPadding(0, padding / 2, 0, padding / 4)
            },
        )
        if (!dumpGranted) {
            content.addView(
                TextView(this).apply {
                    text = command
                    setTextIsSelectable(true)
                    typeface = android.graphics.Typeface.MONOSPACE
                    textSize = 12f
                },
            )
        }

        val mediaAccess = NowPlayingReader.hasAccess(this)
        content.addView(
            TextView(this).apply {
                setText(if (mediaAccess) R.string.bubble_advanced_media_on else R.string.bubble_advanced_media_off)
                setPadding(0, padding / 2, 0, padding / 4)
            },
        )
        if (!mediaAccess) {
            content.addView(
                MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    setText(R.string.bubble_advanced_media_button)
                    setOnClickListener { openMediaAccessSettings() }
                },
            )
        }

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.bubble_advanced_title)
            .setView(content)
            .setPositiveButton(R.string.bubble_advanced_done) { _, _ ->
                prefs.globalMixFallback = globalMix.isChecked
                FloatingBubbleService.refreshOptions(this)
            }
        if (!dumpGranted) {
            builder.setNeutralButton(R.string.bubble_advanced_copy) { _, _ ->
                prefs.globalMixFallback = globalMix.isChecked
                val clipboard = getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("SlowCore ADB", command))
                Toast.makeText(this, R.string.bubble_advanced_copied, Toast.LENGTH_SHORT).show()
            }
        }
        builder.show()
    }

    private fun openMediaAccessSettings() {
        val component = NowPlayingReader.listenerComponent(this)
        val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
        } else {
            null
        }
        val fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        val opened = listOfNotNull(detail, fallback).any { candidate ->
            runCatching { startActivity(candidate) }.isSuccess
        }
        if (!opened) Toast.makeText(this, R.string.bubble_advanced_media_off, Toast.LENGTH_LONG).show()
    }

    private fun notifyLocalScreen(screen: String) {
        val resolved = if (screen == LOCAL_SCREEN_PLAYLISTS) LOCAL_SCREEN_PLAYLISTS else LOCAL_SCREEN_STUDIO
        currentLocalScreen = resolved
        if (localWebViewLoaded) {
            localWebView.evaluateJavascript("window.__SLOWCORE_SET_LOCAL_SCREEN__?.('$resolved')", null)
        }
    }

    private fun selectTab(itemId: Int) {
        activeTab = itemId
        webControlsBar.visibility = if (itemId == R.id.nav_web) View.VISIBLE else View.GONE
        when (itemId) {
            R.id.nav_local -> {
                localWebView.visibility = View.VISIBLE
                youtubeWebView?.visibility = View.GONE
                syncYouTubeWebViewSuspension()
                notifyLocalScreen(LOCAL_SCREEN_STUDIO)
                if (localWebViewLoaded) {
                    localWebView.evaluateJavascript("window.__SLOWCORE_PLAYLIST_UPDATED__?.()", null)
                }
            }
            R.id.nav_playlists -> {
                localWebView.visibility = View.VISIBLE
                youtubeWebView?.visibility = View.GONE
                syncYouTubeWebViewSuspension()
                notifyLocalScreen(LOCAL_SCREEN_PLAYLISTS)
                localWebView.post {
                    if (!isFinishing && !isDestroyed) {
                        PersonalPlaylistManager.refreshChannelReleasesIfDue(this, force = false)
                    }
                }
                if (localWebViewLoaded) {
                    localWebView.evaluateJavascript("window.__SLOWCORE_PLAYLIST_UPDATED__?.()", null)
                }
            }
            R.id.nav_youtube -> {
                localWebView.visibility = View.GONE
                val webView = ensureYouTubeWebView()
                webView.visibility = View.VISIBLE
                syncYouTubeWebViewSuspension()
                if (loadedYoutubeHost != YOUTUBE_MOBILE_HOST) {
                    loadedYoutubeHost = YOUTUBE_MOBILE_HOST
                    webView.loadUrl(YOUTUBE_MOBILE_URL)
                }
            }
            R.id.nav_ytmusic -> {
                localWebView.visibility = View.GONE
                val webView = ensureYouTubeWebView()
                webView.visibility = View.VISIBLE
                syncYouTubeWebViewSuspension()
                if (loadedYoutubeHost != YOUTUBE_MUSIC_HOST) {
                    loadedYoutubeHost = YOUTUBE_MUSIC_HOST
                    webView.loadUrl(YOUTUBE_MUSIC_URL)
                }
            }
            R.id.nav_web -> {
                localWebView.visibility = View.GONE
                val webView = ensureYouTubeWebView()
                webView.visibility = View.VISIBLE
                syncYouTubeWebViewSuspension()
                if (loadedYoutubeHost != WEB_PLAYER_HOST) {
                    loadedYoutubeHost = WEB_PLAYER_HOST
                    if (webUrlInput.text.isNullOrBlank()) {
                        webUrlInput.setText(lastWebPlayerUrl)
                    }
                    webView.loadUrl(lastWebPlayerUrl)
                }
            }
        }
    }

    private fun handleMediaControlCommand(command: String) {
        val script = MediaCommandScript.build(command) ?: return
        val targetView = if (lastPlayingSource == SOURCE_WEB) youtubeWebView else localWebView
        targetView?.evaluateJavascript(script, null)
        if (command == MediaControlBridge.COMMAND_STOP) {
            hasActiveMediaSession = false
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val webView = youtubeWebView
                    if (activeTab != R.id.nav_local && activeTab != R.id.nav_playlists && webView?.canGoBack() == true) {
                        webView.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )
    }

    private fun ensureNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || notificationPermissionRequested) {
            return
        }
        if (
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionRequested = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onDestroy() {
        MediaPlaybackService.removeSleepTimerListener(sleepTimerListener)
        PersonalPlaylistManager.removeListener(playlistUpdateListener)
        MediaControlBridge.unregister(mediaCommandListener)
        if (isFinishing) {
            MediaControlBridge.resetEffectState()
            MediaPlaybackService.stop(this)
        }
        localWebView.destroy()
        releaseYouTubeWebView()
        super.onDestroy()
    }

    private data class PendingWebHandoff(val json: String, val url: String, val createdAtMs: Long)

    inner class SlowCoreJsBridge(private val source: String) {

        @JavascriptInterface
        fun saveWavFile(base64Data: String, fileName: String): Boolean {
            val saved = LocalWavSaver.saveBase64Wav(this@MainActivity, base64Data, fileName)
            runOnUiThread {
                val message = if (saved) {
                    "WAV salvo em Downloads: $fileName"
                } else {
                    "Não foi possível salvar o arquivo WAV em Downloads."
                }
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            }
            return saved
        }

        @JavascriptInterface
        fun saveJsonFile(jsonText: String, fileName: String): Boolean {
            val saved = LocalWavSaver.saveJsonText(this@MainActivity, jsonText, fileName)
            runOnUiThread {
                val message = if (saved) {
                    "Presets JSON salvos em Downloads: $fileName"
                } else {
                    "Não foi possível salvar os presets em Downloads."
                }
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
            }
            return saved
        }

        @JavascriptInterface
        fun saveImageFile(base64Data: String, fileName: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            val saved = LocalWavSaver.saveBase64Png(this@MainActivity, base64Data, fileName)
            runOnUiThread {
                val message = if (saved) {
                    "Imagem salva na Galeria (SlowCore Studio): $fileName"
                } else {
                    "Não foi possível salvar a imagem na Galeria."
                }
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            }
            return saved
        }

        @JavascriptInterface
        fun shareImageFile(base64Data: String, fileName: String, shareTitle: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return LocalWavSaver.shareBase64Png(this@MainActivity, base64Data, fileName, shareTitle)
        }

        @JavascriptInterface
        fun notifyPlaybackState(isPlaying: Boolean, title: String) {
            runOnUiThread {
                val cleanTitle = title.trim()
                if (isPlaying) {
                    // outra aba começou a tocar: barrinha, capa e efeito da anterior não valem mais
                    if (lastPlayingSource != source) {
                        MediaPlaybackService.updateDetails(PlaybackDetails.EMPTY)
                        MediaControlBridge.updateEffectState(lastEffectBySource[source] ?: EffectState.EMPTY)
                    }
                    lastPlayingSource = source
                    hasActiveMediaSession = true
                    ensureNotificationPermissionOnce()
                    MediaPlaybackService.startOrUpdate(
                        this@MainActivity,
                        cleanTitle.ifEmpty { getString(R.string.app_name) },
                        isPlaying = true,
                    )
                    syncYouTubeWebViewSuspension()
                    return@runOnUiThread
                }

                if (lastPlayingSource != null && lastPlayingSource != source) {
                    return@runOnUiThread
                }

                if (cleanTitle.isEmpty()) {
                    hasActiveMediaSession = false
                    MediaPlaybackService.stop(this@MainActivity)
                } else if (hasActiveMediaSession) {
                    MediaPlaybackService.startOrUpdate(
                        this@MainActivity,
                        cleanTitle,
                        isPlaying = false,
                    )
                }
                syncYouTubeWebViewSuspension()
            }
        }

        /** Fase 10: a página avisa se a repetição está ligada (botão Repetir da notificação). */
        @JavascriptInterface
        fun notifyRepeatState(on: Boolean) {
            runOnUiThread {
                // só a aba que está tocando manda no botão
                if (lastPlayingSource != null && lastPlayingSource != source) {
                    return@runOnUiThread
                }
                MediaPlaybackService.updateRepeatState(on)
            }
        }

        /** Etapa 10.8: posição, duração, velocidade e capa para a barrinha da notificação. */
        @JavascriptInterface
        fun notifyPlaybackDetails(json: String) {
            val details = PlaybackDetails.parse(json, SystemClock.elapsedRealtime()) ?: return
            runOnUiThread {
                if (lastPlayingSource == source) MediaPlaybackService.updateDetails(details)
            }
        }

        /** Fase 11: estado atual do efeito para a Bolha. Só atualiza pela aba que está tocando. */
        @JavascriptInterface
        fun notifyEffectState(json: String) {
            val state = EffectState.parse(json) ?: return
            runOnUiThread {
                lastEffectBySource[source] = state
                if (lastPlayingSource == source) {
                    MediaControlBridge.updateEffectState(state)
                }
            }
        }

        @JavascriptInterface
        fun loadCustomPresetsJson(): String {
            return SharedPresetStore.load(this@MainActivity)
        }

        @JavascriptInterface
        fun saveCustomPresetsJson(json: String): Boolean {
            // Apenas o Arquivo Local cria/edita presets; páginas web só leem a lista.
            if (source != SOURCE_LOCAL) return false
            return SharedPresetStore.save(this@MainActivity, json)
        }

        /** Card "Bolha sobre outros apps" da aba Arquivo Local. */
        @JavascriptInterface
        fun openFloatingBubble(): Boolean {
            if (source != SOURCE_LOCAL) return false
            runOnUiThread { requestFloatingBubble() }
            return true
        }

        @JavascriptInterface
        fun openFloatingBubbleOptions(): Boolean {
            if (source != SOURCE_LOCAL) return false
            runOnUiThread { showFloatingBubbleOptions() }
            return true
        }

        /**
         * Pedido da Bolha (5C.1) em JSON. Só para as abas web e só para a página do endereço
         * pedido (a página em branco que o WebView cria antes de carregar não conta).
         */
        @JavascriptInterface
        fun consumePendingHandoff(pageUrl: String?): String {
            if (source != SOURCE_WEB) return ""
            val pending = pendingWebHandoff ?: return ""
            if (SystemClock.elapsedRealtime() - pending.createdAtMs > HANDOFF_TTL_MS) {
                pendingWebHandoff = null
                return ""
            }
            if (!WebHandoffPlanner.isSamePage(pending.url, pageUrl)) return ""
            pendingWebHandoff = null
            return pending.json
        }

        /** Etapa 6.5: loop de chuva em base64 para a página (todas as abas). "" se não existir. */
        @JavascriptInterface
        fun readTextureBase64(fileName: String?): String {
            if (fileName == null || fileName !in RAIN_TEXTURE_FILES) return ""
            return runCatching {
                assets.open("textures/$fileName").use { input ->
                    android.util.Base64.encodeToString(input.readBytes(), android.util.Base64.NO_WRAP)
                }
            }.getOrDefault("")
        }

        @JavascriptInterface
        fun isFloatingBubbleRunning(): Boolean =
            source == SOURCE_LOCAL && FloatingBubbleService.isRunning

        @JavascriptInterface
        fun isFloatingBubbleAutoShowEnabled(): Boolean {
            if (source != SOURCE_LOCAL) return false
            val prefs = BubblePrefs(this@MainActivity)
            if (prefs.autoShow && !FloatingBubbleService.canShow(this@MainActivity)) {
                prefs.autoShow = false
                return false
            }
            return prefs.autoShow
        }

        @JavascriptInterface
        fun setFloatingBubbleAutoShow(enabled: Boolean): Boolean {
            if (source != SOURCE_LOCAL) return false
            val prefs = BubblePrefs(this@MainActivity)
            if (!enabled) {
                prefs.autoShow = false
                pendingAutoShowEnable = false
                return false
            }
            if (FloatingBubbleService.canShow(this@MainActivity)) {
                prefs.autoShow = true
                return true
            }
            runOnUiThread { requestFloatingBubble(forAutoShow = true) }
            return false
        }

        @JavascriptInterface
        fun getPersonalPlaylistJson(): String {
            if (source != SOURCE_LOCAL) return "[]"
            return PersonalPlaylistManager.getStore(this@MainActivity).toJsonArrayString()
        }

        @JavascriptInterface
        fun getYoutubeDownloadStatusJson(): String {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return ""
            return PersonalPlaylistManager.getState().toJsonString()
        }

        @JavascriptInterface
        fun isYoutubeVideoInPlaylist(url: String): Boolean {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return false
            return PersonalPlaylistManager.isVideoInPlaylist(this@MainActivity, url)
        }

        @JavascriptInterface
        fun startYoutubeAudioDownload(url: String, preferredTitle: String): Boolean {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return false
            val started = PersonalPlaylistManager.startDownload(
                this@MainActivity,
                url,
                preferredTitle,
            )
            if (source == SOURCE_WEB) {
                runOnUiThread {
                    val msgRes = if (started) {
                        R.string.playlist_download_started
                    } else {
                        R.string.playlist_download_busy
                    }
                    Toast.makeText(this@MainActivity, msgRes, Toast.LENGTH_SHORT).show()
                }
            }
            return started
        }

        @JavascriptInterface
        fun cancelYoutubeAudioDownload(): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.cancelDownload()
        }

        @JavascriptInterface
        fun removePersonalPlaylistTrack(trackId: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.removeTrackFromDevice(this@MainActivity, trackId)
        }

        @JavascriptInterface
        fun movePersonalPlaylistTrack(trackId: String, direction: Int): Boolean {
            if (source != SOURCE_LOCAL) return false
            PersonalPlaylistManager.getStore(this@MainActivity).move(trackId, direction)
            return true
        }

        @JavascriptInterface
        fun exportPersonalPlaylistTrackToDownloads(trackId: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            val store = PersonalPlaylistManager.getStore(this@MainActivity)
            val track = store.findById(trackId) ?: return false
            val audioFile = store.getAudioFile(trackId) ?: return false
            val ext = audioFile.extension.ifBlank { "m4a" }
            val displayName = LocalWavSaver.sanitizeFileName("${track.title}.$ext", audioFile.name)
            val saved = LocalWavSaver.copyFileToDownloads(
                this@MainActivity,
                audioFile,
                displayName,
                track.mimeType,
            )
            runOnUiThread {
                val message = if (saved) {
                    getString(R.string.playlist_export_ok, displayName)
                } else {
                    getString(R.string.playlist_export_fail)
                }
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            }
            return saved
        }

        @JavascriptInterface
        fun updateYoutubeDownloaderEngine(): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.updateEngine(this@MainActivity)
        }

        @JavascriptInterface
        fun getYouTubeAccountStatusJson(): String {
            if (source != SOURCE_LOCAL) return ""
            return PersonalPlaylistManager.getYouTubeAccountStatusJson(this@MainActivity)
        }

        @JavascriptInterface
        fun setUseYouTubeAccountForDownloads(enabled: Boolean): Boolean {
            if (source != SOURCE_LOCAL) return false
            PersonalPlaylistManager.setUseYouTubeAccountEnabled(this@MainActivity, enabled)
            return true
        }

        /** Fase 12 (Etapa 12.2): leitura e escrita de playlists apenas para o próprio app (SOURCE_LOCAL). */
        @JavascriptInterface
        fun getLocalScreen(): String =
            if (source == SOURCE_LOCAL) currentLocalScreen else LOCAL_SCREEN_STUDIO

        @JavascriptInterface
        fun getPlaylistsJson(): String {
            if (source != SOURCE_LOCAL) return "[]"
            return PersonalPlaylistManager.getCollectionStore(this@MainActivity).toJsonArrayString()
        }

        @JavascriptInterface
        fun savePlaylist(payloadJson: String): String {
            if (source != SOURCE_LOCAL) return ""
            val saved = PersonalPlaylistManager.getCollectionStore(this@MainActivity)
                .saveFromJson(payloadJson) ?: return ""
            PersonalPlaylistManager.notifyCollectionsChanged()
            return saved.id
        }

        @JavascriptInterface
        fun deletePlaylist(playlistId: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            val ok = PersonalPlaylistManager.getCollectionStore(this@MainActivity).delete(playlistId)
            if (ok) PersonalPlaylistManager.notifyCollectionsChanged()
            return ok
        }

        @JavascriptInterface
        fun setPlaylistTracks(playlistId: String, trackIdsJson: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            PersonalPlaylistManager.getCollectionStore(this@MainActivity)
                .setTracksFromJson(playlistId, trackIdsJson) ?: return false
            PersonalPlaylistManager.notifyCollectionsChanged()
            return true
        }

        @JavascriptInterface
        fun openAddToPlaylistDialog(trackRef: String): Boolean {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return false
            val track = PersonalPlaylistManager.resolveDownloadedTrack(this@MainActivity, trackRef)
                ?: return false
            runOnUiThread { showAddToPlaylistDialog(track) }
            return true
        }

        @JavascriptInterface
        fun pickDeviceAudioFiles(targetPlaylistId: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            pendingDeviceImportPlaylistId = targetPlaylistId.trim().ifEmpty { null }
            runOnUiThread {
                runCatching {
                    deviceAudioPickerLauncher.launch(arrayOf("audio/*"))
                }.onFailure {
                    pendingDeviceImportPlaylistId = null
                    Toast.makeText(
                        this@MainActivity,
                        R.string.import_local_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            return true
        }

        @JavascriptInterface
        fun openTrackRadio(payloadJson: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return false
            fun optStringOrNull(key: String): String? =
                if (obj.isNull(key)) null else obj.optString(key, "").trim().ifEmpty { null }
            val radio = WebHandoffPlanner.planRadio(
                videoId = optStringOrNull("videoId"),
                title = optStringOrNull("title"),
                artist = optStringOrNull("author"),
                presetId = optStringOrNull("presetId"),
                ambienceId = optStringOrNull("ambienceId"),
                secondAmbienceId = optStringOrNull("secondAmbienceId"),
            ) ?: return false
            runOnUiThread { openRadioHandoff(radio) }
            return true
        }

        @JavascriptInterface
        fun recordTrackPlay(trackId: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.recordTrackPlay(this@MainActivity, trackId) != null
        }

        @JavascriptInterface
        fun getPlayHistoryJson(): String {
            if (source != SOURCE_LOCAL) return "[]"
            return PersonalPlaylistManager.getPlayHistoryJson(this@MainActivity)
        }

        @JavascriptInterface
        fun getListenAgainJson(): String {
            if (source != SOURCE_LOCAL) return "{}"
            return PersonalPlaylistManager.getListenAgainJson(this@MainActivity)
        }

        @JavascriptInterface
        fun clearPlayHistory(): Boolean {
            if (source != SOURCE_LOCAL) return false
            PersonalPlaylistManager.clearPlayHistory(this@MainActivity)
            return true
        }

        @JavascriptInterface
        fun recordListeningJson(payloadJson: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.recordListeningSession(this@MainActivity, payloadJson)
        }

        @JavascriptInterface
        fun getMonthlyHistoryJson(): String {
            if (source != SOURCE_LOCAL) {
                return "{\"version\":1,\"startedAtMs\":0,\"buckets\":[]}"
            }
            return PersonalPlaylistManager.getMonthlyHistoryJson(this@MainActivity)
        }

        @JavascriptInterface
        fun getChannelReleasesJson(): String {
            if (source != SOURCE_LOCAL) return "{}"
            return PersonalPlaylistManager.getChannelReleasesJson(this@MainActivity)
        }

        @JavascriptInterface
        fun refreshChannelReleases(force: Boolean): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.refreshChannelReleasesIfDue(this@MainActivity, force = force)
        }

        @JavascriptInterface
        fun openReleaseVideo(payloadJson: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return false
            fun optStringOrNull(key: String): String? =
                if (obj.isNull(key)) null else obj.optString(key, "").trim().ifEmpty { null }
            val handoff = WebHandoffPlanner.planWatchVideo(
                videoId = optStringOrNull("videoId"),
                presetId = optStringOrNull("presetId"),
                ambienceId = optStringOrNull("ambienceId"),
                secondAmbienceId = optStringOrNull("secondAmbienceId"),
            ) ?: return false
            runOnUiThread { openReleaseHandoff(handoff) }
            return true
        }

        @JavascriptInterface
        fun saveRadioQueue(payloadJson: String): Boolean {
            if (source != SOURCE_WEB) return false
            val saved = PersonalPlaylistManager.saveRadioQueueJson(this@MainActivity, payloadJson)
            runOnUiThread {
                val msg = if (saved != null) {
                    getString(R.string.saved_radio_ok, saved.tracks.size)
                } else {
                    getString(R.string.saved_radio_empty)
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }
            return saved != null
        }

        @JavascriptInterface
        fun getSavedRadiosJson(): String {
            if (source != SOURCE_LOCAL) return "[]"
            return PersonalPlaylistManager.getSavedRadiosJson(this@MainActivity)
        }

        @JavascriptInterface
        fun removeSavedRadio(radioId: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.removeSavedRadio(this@MainActivity, radioId)
        }

        @JavascriptInterface
        fun openSavedRadioTrack(payloadJson: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            val obj = runCatching { JSONObject(payloadJson) }.getOrNull() ?: return false
            fun optStringOrNull(key: String): String? =
                if (obj.isNull(key)) null else obj.optString(key, "").trim().ifEmpty { null }
            val videoId = optStringOrNull("videoId")
            val presetId = optStringOrNull("presetId")
            val ambienceId = optStringOrNull("ambienceId")
            val secondAmbienceId = optStringOrNull("secondAmbienceId")
            val handoff = if (WebHandoffPlanner.isValidVideoId(videoId)) {
                WebHandoffPlanner.planWatchVideo(
                    videoId = videoId,
                    presetId = presetId,
                    ambienceId = ambienceId,
                    secondAmbienceId = secondAmbienceId,
                )
            } else {
                WebHandoffPlanner.planRadio(
                    videoId = null,
                    title = optStringOrNull("title"),
                    artist = optStringOrNull("artist"),
                    presetId = presetId,
                    ambienceId = ambienceId,
                    secondAmbienceId = secondAmbienceId,
                )
            } ?: return false
            runOnUiThread {
                openYouTubeMusicHandoff(handoff, R.string.saved_radio_opening)
            }
            return true
        }

        @JavascriptInterface
        fun loadPlaybackResumeJson(): String {
            if (source != SOURCE_LOCAL) return ""
            return PersonalPlaylistManager.loadPlaybackResumeJson(this@MainActivity)
        }

        @JavascriptInterface
        fun savePlaybackResumeJson(json: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.savePlaybackResumeJson(this@MainActivity, json)
        }

        @JavascriptInterface
        fun clearPlaybackResume(): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.clearPlaybackResume(this@MainActivity)
        }

        @JavascriptInterface
        fun getSleepTimerJson(): String {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return ""
            return MediaPlaybackService.getSleepTimerJson()
        }

        @JavascriptInterface
        fun startSleepTimerMinutes(minutes: Int): Boolean {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return false
            return MediaPlaybackService.startSleepTimerMinutes(minutes)
        }

        @JavascriptInterface
        fun startSleepTimerEndOfTrack(): Boolean {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return false
            return MediaPlaybackService.startSleepTimerEndOfTrack()
        }

        @JavascriptInterface
        fun cancelSleepTimer(): Boolean {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return false
            return MediaPlaybackService.cancelSleepTimer()
        }

        @JavascriptInterface
        fun notifyTrackEnded(): Boolean {
            if (source != SOURCE_LOCAL && source != SOURCE_WEB) return false
            return MediaPlaybackService.notifyTrackEndedForSleepTimer()
        }

        @JavascriptInterface
        fun loadLyricsJson(trackKey: String): String {
            if (source != SOURCE_LOCAL) return ""
            return PersonalPlaylistManager.loadLyricsJson(this@MainActivity, trackKey)
        }

        @JavascriptInterface
        fun saveLyricsJson(trackKey: String, json: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.saveLyricsJson(this@MainActivity, trackKey, json)
        }

        @JavascriptInterface
        fun deleteLyrics(trackKey: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.deleteLyrics(this@MainActivity, trackKey)
        }

        @JavascriptInterface
        fun getLyricsSettingsJson(): String {
            if (source != SOURCE_LOCAL) return ""
            return PersonalPlaylistManager.getLyricsSettingsJson(this@MainActivity)
        }

        @JavascriptInterface
        fun setLyricsSettingsJson(json: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            return PersonalPlaylistManager.setLyricsSettingsJson(this@MainActivity, json)
        }

        @JavascriptInterface
        fun requestLyricsSearch(requestId: String, trackName: String, artistName: String): Boolean {
            if (source != SOURCE_LOCAL) return false
            val cleanReqId = requestId.trim()
            if (cleanReqId.isEmpty() || cleanReqId.length > 80) return false
            PersonalPlaylistManager.searchLyricsOnlineAsync(
                context = this@MainActivity,
                trackName = trackName,
                artistName = artistName,
            ) { resultJson ->
                runOnUiThread {
                    val escapedId = JSONObject.quote(cleanReqId)
                    val escapedResult = JSONObject.quote(resultJson)
                    localWebView.evaluateJavascript(
                        "window.__SLOWCORE_LYRICS_SEARCH_RESULT__?.($escapedId, $escapedResult)",
                        null,
                    )
                }
            }
            return true
        }

        @JavascriptInterface
        fun switchTab(tab: String) {
            runOnUiThread {
                val targetId = when (tab) {
                    "playlists" -> R.id.nav_playlists
                    "youtube" -> R.id.nav_youtube
                    "youtube-music" -> R.id.nav_ytmusic
                    "web" -> R.id.nav_web
                    else -> R.id.nav_local
                }
                if (bottomNav.selectedItemId != targetId) {
                    bottomNav.selectedItemId = targetId
                } else {
                    selectTab(targetId)
                }
            }
        }
    }

    companion object {
        /** Aba a abrir quando o app é aberto pela Bolha. */
        const val EXTRA_OPEN_TAB = "com.slowcore.studio.OPEN_TAB"
        const val TAB_LOCAL = "local"
        const val TAB_WEB_HANDOFF = "web-handoff"
        const val EXTRA_HANDOFF_URL = "com.slowcore.studio.HANDOFF_URL"
        const val EXTRA_HANDOFF_PRESET = "com.slowcore.studio.HANDOFF_PRESET"
        const val EXTRA_HANDOFF_LABEL = "com.slowcore.studio.HANDOFF_LABEL"
        const val EXTRA_HANDOFF_QUERY = "com.slowcore.studio.HANDOFF_QUERY"
        const val EXTRA_HANDOFF_AUTOPLAY = "com.slowcore.studio.HANDOFF_AUTOPLAY"
        const val EXTRA_HANDOFF_RESUME_MS = "com.slowcore.studio.HANDOFF_RESUME_MS"
        const val EXTRA_HANDOFF_DURATION_MS = "com.slowcore.studio.HANDOFF_DURATION_MS"
        const val EXTRA_HANDOFF_AMBIENCE = "com.slowcore.studio.HANDOFF_AMBIENCE"
        const val EXTRA_HANDOFF_SECOND_AMBIENCE = "com.slowcore.studio.HANDOFF_SECOND_AMBIENCE"

        /** Etapa 6.5: loops de chuva CC0 que a página pode pedir (assets/textures/). */
        private val RAIN_TEXTURE_FILES = setOf("rain-calm.ogg", "rain-storm.ogg")
        private const val OVERLAY_RECHECK_DELAY_MS = 800L
        private const val HANDOFF_TTL_MS = 60_000L

        private const val LOCAL_STUDIO_URL =
            "https://appassets.androidplatform.net/assets/local-studio/index.html"
        private const val YOUTUBE_MOBILE_HOST = "m.youtube.com"
        private const val YOUTUBE_MUSIC_HOST = "music.youtube.com"
        private const val WEB_PLAYER_HOST = "web-player"
        private const val YOUTUBE_MOBILE_URL = "https://m.youtube.com"
        private const val YOUTUBE_MUSIC_URL = "https://music.youtube.com"
        private const val SOUNDCLOUD_URL = "https://soundcloud.com"
        private const val MEDIA_HOOK_ASSET = "slowcore-media-hook.js"
        private val SITE_MEDIA_HOOK_ORIGINS =
            setOf("https://soundcloud.com", "https://*.soundcloud.com")
        private const val BANDCAMP_URL = "https://bandcamp.com"
        private const val SOURCE_LOCAL = "local"
        private const val SOURCE_WEB = "web"
        private const val LOCAL_SCREEN_STUDIO = "studio"
        private const val LOCAL_SCREEN_PLAYLISTS = "playlists"
        private const val NOTICE_PREFS = "slowcore_notices"
        private const val KEY_YOUTUBE_LEAVE_SHOWN = "youtube_leave_shown"
    }
}
