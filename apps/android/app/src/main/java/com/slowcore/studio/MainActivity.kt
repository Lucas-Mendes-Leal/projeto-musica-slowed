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
import android.os.StrictMode
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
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
import android.widget.ImageButton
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
import com.slowcore.studio.playlist.YouTubeUrlValidator
import com.slowcore.studio.playlist.YouTubeValidationResult
import com.slowcore.studio.storage.BackupPreview
import com.slowcore.studio.storage.LocalBackupArchive
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webViewContainer: FrameLayout
    internal lateinit var localWebView: WebView
    private var youtubeWebView: WebView? = null
    internal lateinit var bottomNav: BottomNavigationView
    private lateinit var onlineControlsBar: LinearLayout
    private lateinit var btnOnlineYouTube: Button
    private lateinit var btnOnlineYtMusic: Button
    private lateinit var btnOnlineSoundCloud: Button
    private lateinit var btnOnlineBandcamp: Button
    private lateinit var btnOnlineLink: Button
    private lateinit var btnOnlineCollapse: ImageButton
    private lateinit var onlineChipsRow: LinearLayout
    private lateinit var onlineCollapsedStrip: View
    private lateinit var onlineCollapsedLabel: TextView
    private lateinit var webControlsBar: LinearLayout
    private lateinit var webUrlInput: EditText
    private lateinit var webOpenBtn: Button
    private var linkFieldOpen = false
    private var onlineBarCollapsed = false

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var activeTab: Int = R.id.nav_local
    internal var activeOnlineSource: OnlineSource = OnlineSource.YOUTUBE
    private var localWebViewLoaded = false
    private var youtubeWebViewPaused = false
    private val injectionGuard = WebInjectionProbeGuard()
    private var loadedYoutubeHost: String? = null
    private var lastWebPlayerUrl: String = SOUNDCLOUD_URL
    private var suppressNavSelection = false
    private var notificationPermissionRequested = false
    internal var hasActiveMediaSession = false
    internal var lastPlayingSource: String? = null
    internal val lastEffectBySource = mutableMapOf<String, EffectState>()
    @Volatile
    internal var currentLocalScreen: String = LOCAL_SCREEN_STUDIO
    @Volatile
    private var lastNotifiedDoneKey: String? = null

    private fun isUiAlive(): Boolean = !isFinishing && !isDestroyed

    private val mediaCommandListener: (String) -> Unit = { command ->
        runOnUiThread {
            if (!isUiAlive()) return@runOnUiThread
            handleMediaControlCommand(command)
        }
    }

    private val playlistUpdateListener: () -> Unit = {
        runOnUiThread {
            if (!isUiAlive()) return@runOnUiThread
            if (localWebViewLoaded) {
                localWebView.evaluateJavascript("window.__SLOWCORE_PLAYLIST_UPDATED__?.()", null)
            }
            if (WebTabLifecycle.shouldDispatchJsToWebView(youtubeWebView != null, loadedYoutubeHost != null && !youtubeWebViewPaused)) {
                youtubeWebView?.evaluateJavascript("window.__SLOWCORE_PLAYLIST_UPDATED__?.()", null)
            }
            val state = PersonalPlaylistManager.getState()
            if (state.stage == DownloadStage.DONE && !state.trackId.isNullOrBlank()) {
                val key = "${state.trackId}:${state.message}"
                if (isWebTabActive() && lastNotifiedDoneKey != key) {
                    lastNotifiedDoneKey = key
                    Toast.makeText(this, state.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private val sleepTimerListener: (SleepTimerSnapshot) -> Unit = {
        runOnUiThread {
            if (!isUiAlive()) return@runOnUiThread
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
    internal var pendingAutoShowEnable = false
    internal var pendingDeviceImportPlaylistId: String? = null
    @Volatile
    internal var pendingBackupImportJson: String? = null

    internal val backupFilePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) {
            pendingBackupImportJson = null
            if (isUiAlive() && localWebViewLoaded) {
                localWebView.evaluateJavascript("window.__SLOWCORE_BACKUP_PREVIEW__?.(null)", null)
            }
            return@registerForActivityResult
        }
        Thread(
            {
                val raw = runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        LocalWavSaver.readBoundedUtf8(input, LocalBackupArchive.MAX_BACKUP_BYTES)
                    }
                }.getOrNull()
                val preview = if (raw == null) {
                    BackupPreview(
                        ok = false,
                        error = "Não foi possível ler o arquivo (ou ele ultrapassa o limite de 8 MB).",
                    )
                } else {
                    PersonalPlaylistManager.inspectBackupJson(this, raw)
                }
                pendingBackupImportJson = if (preview.ok) raw else null
                val escapedJson = JSONObject.quote(preview.toJson().toString())
                runOnUiThread {
                    if (isUiAlive() && localWebViewLoaded) {
                        localWebView.evaluateJavascript(
                            "window.__SLOWCORE_BACKUP_PREVIEW__?.($escapedJson)",
                            null,
                        )
                    }
                }
            },
            "slowcore-backup-read",
        ).apply { isDaemon = true }.start()
    }

    internal fun launchBackupFilePicker(): Boolean {
        return runCatching {
            backupFilePickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            true
        }.getOrDefault(false)
    }

    internal val deviceAudioPickerLauncher = registerForActivityResult(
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
                if (!isUiAlive()) return@runOnUiThread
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
    internal var pendingWebHandoff: PendingWebHandoff? = null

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
        onlineControlsBar = findViewById(R.id.onlineControlsBar)
        btnOnlineYouTube = findViewById(R.id.btnOnlineYouTube)
        btnOnlineYtMusic = findViewById(R.id.btnOnlineYtMusic)
        btnOnlineSoundCloud = findViewById(R.id.btnOnlineSoundCloud)
        btnOnlineBandcamp = findViewById(R.id.btnOnlineBandcamp)
        btnOnlineLink = findViewById(R.id.btnOnlineLink)
        btnOnlineCollapse = findViewById(R.id.btnOnlineCollapse)
        onlineChipsRow = findViewById(R.id.onlineChipsRow)
        onlineCollapsedStrip = findViewById(R.id.onlineCollapsedStrip)
        onlineCollapsedLabel = findViewById(R.id.onlineCollapsedLabel)
        webControlsBar = findViewById(R.id.webControlsBar)
        webUrlInput = findViewById(R.id.webUrlInput)
        webOpenBtn = findViewById(R.id.webOpenBtn)
        onlineBarCollapsed = getSharedPreferences(NOTICE_PREFS, MODE_PRIVATE)
            .getBoolean(KEY_ONLINE_BAR_COLLAPSED, false)

        MediaControlBridge.register(mediaCommandListener)
        PersonalPlaylistManager.addListener(playlistUpdateListener)
        MediaPlaybackService.addSleepTimerListener(sleepTimerListener)

        // Só no APK de teste (debug): permite inspecionar os WebViews pelo
        // chrome://inspect com o celular no cabo e ativa StrictMode só com log.
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
            enableDebugStrictMode()
        }

        val savedWebUrl = savedInstanceState?.getString(STATE_LAST_WEB_URL)
        if (!savedWebUrl.isNullOrBlank() && (savedWebUrl.startsWith("https://") || savedWebUrl.startsWith("http://"))) {
            lastWebPlayerUrl = savedWebUrl
        }
        activeOnlineSource = OnlineSource.fromKey(savedInstanceState?.getString(STATE_ONLINE_SOURCE))
        val validTabs = setOf(
            R.id.nav_local,
            R.id.nav_playlists,
            R.id.nav_studio,
            R.id.nav_online,
        )
        val restoredTabId = savedInstanceState?.getInt(STATE_ACTIVE_TAB, 0)?.takeIf { it in validTabs }
        val initialNavId = if (restoredTabId != null) {
            restoredTabId
        } else {
            val initialTab = StartTabPlanner.choose(PersonalPlaylistManager.getStore(this).list().isNotEmpty())
            if (initialTab == InitialAppTab.PLAYLISTS) R.id.nav_playlists else R.id.nav_local
        }
        activeTab = initialNavId
        val savedScreen = savedInstanceState?.getString(STATE_LOCAL_SCREEN)
        currentLocalScreen = when {
            initialNavId == R.id.nav_playlists -> LOCAL_SCREEN_PLAYLISTS
            initialNavId == R.id.nav_studio -> LOCAL_SCREEN_EDITOR
            initialNavId == R.id.nav_local -> LOCAL_SCREEN_STUDIO
            savedScreen == LOCAL_SCREEN_PLAYLISTS -> LOCAL_SCREEN_PLAYLISTS
            savedScreen == LOCAL_SCREEN_EDITOR -> LOCAL_SCREEN_EDITOR
            else -> LOCAL_SCREEN_STUDIO
        }

        setupLocalWebView()
        setupWebControls()
        setupBottomNavigation(initialNavId)
        setupBackNavigation()
        handleIncomingIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_ACTIVE_TAB, activeTab)
        outState.putString(STATE_LOCAL_SCREEN, currentLocalScreen)
        outState.putString(STATE_ONLINE_SOURCE, activeOnlineSource.key)
        outState.putString(STATE_LAST_WEB_URL, lastWebPlayerUrl)
        super.onSaveInstanceState(outState)
    }

    private fun enableDebugStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build(),
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build(),
        )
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
        if (isUiAlive() && ::localWebView.isInitialized && localWebViewLoaded) {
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

        localWebView.addJavascriptInterface(SlowCoreJsBridge(this, SOURCE_LOCAL), "SlowCoreAndroid")
        localWebView.loadUrl(LOCAL_STUDIO_URL)
    }

    private fun isWebTabActive(): Boolean {
        return WebTabLifecycle.isWebTab(activeTab, R.id.nav_online)
    }

    private fun isWebAudioPlaying(): Boolean {
        return MediaPlaybackService.isAppPlaying && lastPlayingSource == SOURCE_WEB
    }

    private fun hostMarkerForOnlineSource(source: OnlineSource): String = when (source) {
        OnlineSource.YT_MUSIC -> YOUTUBE_MUSIC_HOST
        OnlineSource.LINKS -> WEB_PLAYER_HOST
        OnlineSource.YOUTUBE -> YOUTUBE_MOBILE_HOST
    }

    private fun defaultUrlForOnlineSource(source: OnlineSource): String = when (source) {
        OnlineSource.YT_MUSIC -> YOUTUBE_MUSIC_URL
        OnlineSource.LINKS -> lastWebPlayerUrl
        OnlineSource.YOUTUBE -> YOUTUBE_MOBILE_URL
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

    internal fun syncYouTubeWebViewSuspension() {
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

        webView.addJavascriptInterface(SlowCoreJsBridge(this, SOURCE_WEB), "SlowCoreAndroid")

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
                    openWebUrl(activeOnlineSource, lastUrl)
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
        btnOnlineYouTube.setOnClickListener {
            selectOnlineSource(OnlineSource.YOUTUBE)
        }
        btnOnlineYtMusic.setOnClickListener {
            selectOnlineSource(OnlineSource.YT_MUSIC)
        }
        btnOnlineSoundCloud.setOnClickListener { openLinkSite(OnlineBarChip.SOUNDCLOUD, SOUNDCLOUD_URL) }
        btnOnlineBandcamp.setOnClickListener { openLinkSite(OnlineBarChip.BANDCAMP, BANDCAMP_URL) }
        btnOnlineLink.setOnClickListener {
            linkFieldOpen = !linkFieldOpen
            syncOnlineControlsUi()
            if (linkFieldOpen) {
                webUrlInput.requestFocus()
                webUrlInput.selectAll()
                getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(webUrlInput, InputMethodManager.SHOW_IMPLICIT)
            } else {
                hideKeyboardAndClearFocus()
            }
        }
        btnOnlineCollapse.setOnClickListener { setOnlineBarCollapsed(true) }
        onlineCollapsedStrip.setOnClickListener { setOnlineBarCollapsed(false) }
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
    }

    /** SoundCloud/Bandcamp: volta para a página em que estava; se era outro site, abre o início. */
    private fun openLinkSite(chip: OnlineBarChip, homeUrl: String) {
        linkFieldOpen = false
        if (OnlineBarChip.activeFor(OnlineSource.LINKS, lastWebPlayerUrl) == chip) {
            selectOnlineSource(OnlineSource.LINKS)
        } else {
            openWebUrl(OnlineSource.LINKS, homeUrl)
        }
    }

    private fun setOnlineBarCollapsed(collapsed: Boolean) {
        onlineBarCollapsed = collapsed
        if (collapsed) {
            linkFieldOpen = false
            hideKeyboardAndClearFocus()
        }
        getSharedPreferences(NOTICE_PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_ONLINE_BAR_COLLAPSED, collapsed).apply()
        syncOnlineControlsUi()
    }

    private fun syncOnlineControlsUi() {
        val isOnlineTab = activeTab == R.id.nav_online
        onlineControlsBar.visibility = if (isOnlineTab) View.VISIBLE else View.GONE
        val layout = OnlineBarLayout.of(isOnlineTab, onlineBarCollapsed, linkFieldOpen)
        onlineChipsRow.visibility = if (layout.chipsVisible) View.VISIBLE else View.GONE
        webControlsBar.visibility = if (layout.linkFieldVisible) View.VISIBLE else View.GONE
        onlineCollapsedStrip.visibility = if (layout.collapsedStripVisible) View.VISIBLE else View.GONE
        val siteLabel = OnlineBarChip.collapsedLabel(activeOnlineSource, lastWebPlayerUrl)
        onlineCollapsedLabel.text = siteLabel
        onlineCollapsedStrip.contentDescription = getString(R.string.online_bar_show, siteLabel)
        val activeChip = OnlineBarChip.activeFor(activeOnlineSource, lastWebPlayerUrl)
        val chips = listOf(
            btnOnlineYouTube to OnlineBarChip.YOUTUBE,
            btnOnlineYtMusic to OnlineBarChip.YT_MUSIC,
            btnOnlineSoundCloud to OnlineBarChip.SOUNDCLOUD,
            btnOnlineBandcamp to OnlineBarChip.BANDCAMP,
            btnOnlineLink to OnlineBarChip.LINK,
        )
        val activeColor = ContextCompat.getColor(this, R.color.studio_text)
        val mutedColor = ContextCompat.getColor(this, R.color.studio_muted)
        for ((button, chip) in chips) {
            val active = chip == activeChip || (chip == OnlineBarChip.LINK && linkFieldOpen)
            button.setBackgroundResource(
                if (active) R.drawable.bg_online_chip_active else R.drawable.bg_web_chip,
            )
            button.setTextColor(if (active) activeColor else mutedColor)
            button.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }

    private fun openTypedWebUrl() {
        val rawText = webUrlInput.text?.toString()
        hideKeyboardAndClearFocus()
        if (SharedUrlParser.parseUserInput(rawText) !is SharedTarget.Invalid) {
            linkFieldOpen = false
        }

        when (val target = SharedUrlParser.parseUserInput(rawText)) {
            is SharedTarget.YouTubeMobile -> {
                openWebUrl(OnlineSource.YOUTUBE, target.url)
            }
            is SharedTarget.YouTubeMusic -> {
                openWebUrl(OnlineSource.YT_MUSIC, target.url)
            }
            is SharedTarget.WebPlayer -> {
                openWebUrl(OnlineSource.LINKS, target.url)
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

        if (activeTab == R.id.nav_online && activeOnlineSource == OnlineSource.LINKS && url.startsWith("http")) {
            val changed = lastWebPlayerUrl != url
            lastWebPlayerUrl = url
            if (!webUrlInput.hasFocus() && webUrlInput.text?.toString() != url) {
                webUrlInput.setText(url)
            }
            if (changed) syncOnlineControlsUi()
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

    internal fun openWebUrl(source: OnlineSource, url: String) {
        val hostMarker = hostMarkerForOnlineSource(source)
        activeTab = R.id.nav_online
        activeOnlineSource = source
        loadedYoutubeHost = hostMarker
        if (source == OnlineSource.LINKS) {
            lastWebPlayerUrl = url
            webUrlInput.setText(url)
        }
        syncOnlineControlsUi()
        localWebView.visibility = View.GONE
        val webView = ensureYouTubeWebView()
        webView.visibility = View.VISIBLE
        syncYouTubeWebViewSuspension()
        if (bottomNav.selectedItemId != R.id.nav_online) {
            suppressNavSelection = true
            try {
                bottomNav.selectedItemId = R.id.nav_online
            } finally {
                suppressNavSelection = false
            }
        }
        webView.loadUrl(url)
    }

    internal fun selectOnlineSource(source: OnlineSource) {
        activeTab = R.id.nav_online
        activeOnlineSource = source
        if (bottomNav.selectedItemId != R.id.nav_online) {
            suppressNavSelection = true
            try {
                bottomNav.selectedItemId = R.id.nav_online
            } finally {
                suppressNavSelection = false
            }
        }
        syncOnlineControlsUi()
        localWebView.visibility = View.GONE
        val webView = ensureYouTubeWebView()
        webView.visibility = View.VISIBLE
        syncYouTubeWebViewSuspension()
        val hostMarker = hostMarkerForOnlineSource(source)
        if (loadedYoutubeHost != hostMarker) {
            loadedYoutubeHost = hostMarker
            if (source == OnlineSource.LINKS && webUrlInput.text.isNullOrBlank()) {
                webUrlInput.setText(lastWebPlayerUrl)
            }
            webView.loadUrl(defaultUrlForOnlineSource(source))
        }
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
                    openWebUrl(OnlineSource.YOUTUBE, target.url)
                }
            }
            is SharedTarget.YouTubeMusic -> {
                if (YouTubeUrlValidator.validate(target.url) is YouTubeValidationResult.Valid) {
                    showYouTubeShareDialog(target)
                } else {
                    openWebUrl(OnlineSource.YT_MUSIC, target.url)
                }
            }
            is SharedTarget.WebPlayer -> {
                Toast.makeText(
                    this,
                    getString(R.string.share_opening_web),
                    Toast.LENGTH_SHORT,
                ).show()
                openWebUrl(OnlineSource.LINKS, target.url)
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
            is SharedTarget.YouTubeMobile -> openWebUrl(OnlineSource.YOUTUBE, target.url)
            is SharedTarget.YouTubeMusic -> openWebUrl(OnlineSource.YT_MUSIC, target.url)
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
    internal fun openRadioHandoff(radio: RadioHandoff) {
        openYouTubeMusicHandoff(
            handoff = radio,
            toastMessageRes = if (radio.videoId != null) R.string.radio_opening else R.string.radio_opening_search,
        )
    }

    /** Etapa 13.3: abre um lançamento no YouTube Music mantendo o efeito atual. */
    internal fun openReleaseHandoff(handoff: RadioHandoff) {
        openYouTubeMusicHandoff(
            handoff = handoff,
            toastMessageRes = R.string.release_opening,
        )
    }

    internal fun openYouTubeMusicHandoff(handoff: RadioHandoff, toastMessageRes: Int) {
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
        openWebUrl(OnlineSource.YT_MUSIC, handoff.url)
        Toast.makeText(this, toastMessageRes, Toast.LENGTH_SHORT).show()
    }

    private fun showYouTubeShareDialog(target: SharedTarget) =
        MainActivityDialogs.showYouTubeShareDialog(this, target)

    private fun showDrmShareNotice(serviceName: String) =
        MainActivityDialogs.showDrmShareNotice(this, serviceName)

    internal fun showLocalTab() {
        if (bottomNav.selectedItemId != R.id.nav_local) {
            bottomNav.selectedItemId = R.id.nav_local
        } else {
            selectTab(R.id.nav_local)
        }
    }

    internal fun showPlaylistsTab() {
        if (bottomNav.selectedItemId != R.id.nav_playlists) {
            bottomNav.selectedItemId = R.id.nav_playlists
        } else {
            selectTab(R.id.nav_playlists)
        }
    }

    internal fun showStudioTab() {
        if (bottomNav.selectedItemId != R.id.nav_studio) {
            bottomNav.selectedItemId = R.id.nav_studio
        } else {
            selectTab(R.id.nav_studio)
        }
    }

    internal fun closeFloatingBubble() {
        FloatingBubbleService.stop(this)
        notifyBubbleCardUpdated()
    }

    internal fun showAddToPlaylistDialog(track: PersonalPlaylistTrack) =
        MainActivityDialogs.showAddToPlaylistDialog(this, track)

    // ---------- Bolha Flutuante (Etapa 5B.2, docs/design.md 6.4) ----------

    /** "Mostrar Bolha Flutuante": a permissão só é pedida aqui, nunca ao abrir o app. */
    internal fun requestFloatingBubble(forAutoShow: Boolean = false) {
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
        if (isUiAlive() && ::localWebView.isInitialized) {
            localWebView.evaluateJavascript("window.__SLOWCORE_BUBBLE_UPDATED__?.()", null)
        }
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
    internal fun showFloatingBubbleOptions() {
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
        val resolved = when (screen) {
            LOCAL_SCREEN_PLAYLISTS -> LOCAL_SCREEN_PLAYLISTS
            LOCAL_SCREEN_EDITOR -> LOCAL_SCREEN_EDITOR
            else -> LOCAL_SCREEN_STUDIO
        }
        currentLocalScreen = resolved
        if (localWebViewLoaded) {
            localWebView.evaluateJavascript("window.__SLOWCORE_SET_LOCAL_SCREEN__?.('$resolved')", null)
        }
    }

    internal fun selectTab(itemId: Int) {
        activeTab = itemId
        syncOnlineControlsUi()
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
            R.id.nav_studio -> {
                localWebView.visibility = View.VISIBLE
                youtubeWebView?.visibility = View.GONE
                syncYouTubeWebViewSuspension()
                notifyLocalScreen(LOCAL_SCREEN_EDITOR)
                if (localWebViewLoaded) {
                    localWebView.evaluateJavascript("window.__SLOWCORE_PLAYLIST_UPDATED__?.()", null)
                }
            }
            R.id.nav_online -> {
                selectOnlineSource(activeOnlineSource)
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
                    if (isWebTabActive() && webView?.canGoBack() == true) {
                        webView.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )
    }

    internal fun ensureNotificationPermissionOnce() {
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
        pendingBackupImportJson = null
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

    internal data class PendingWebHandoff(val json: String, val url: String, val createdAtMs: Long)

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
        internal val RAIN_TEXTURE_FILES = setOf("rain-calm.ogg", "rain-storm.ogg")
        private const val OVERLAY_RECHECK_DELAY_MS = 800L
        internal const val HANDOFF_TTL_MS = 60_000L

        private const val LOCAL_STUDIO_URL =
            "https://appassets.androidplatform.net/assets/local-studio/index.html"
        internal const val YOUTUBE_MOBILE_HOST = "m.youtube.com"
        internal const val YOUTUBE_MUSIC_HOST = "music.youtube.com"
        private const val WEB_PLAYER_HOST = "web-player"
        private const val YOUTUBE_MOBILE_URL = "https://m.youtube.com"
        private const val YOUTUBE_MUSIC_URL = "https://music.youtube.com"
        private const val SOUNDCLOUD_URL = "https://soundcloud.com"
        private const val MEDIA_HOOK_ASSET = "slowcore-media-hook.js"
        private val SITE_MEDIA_HOOK_ORIGINS =
            setOf("https://soundcloud.com", "https://*.soundcloud.com")
        private const val BANDCAMP_URL = "https://bandcamp.com"
        internal const val SOURCE_LOCAL = "local"
        internal const val SOURCE_WEB = "web"
        internal const val LOCAL_SCREEN_STUDIO = "studio"
        private const val LOCAL_SCREEN_PLAYLISTS = "playlists"
        internal const val LOCAL_SCREEN_EDITOR = "editor"
        private const val NOTICE_PREFS = "slowcore_notices"
        private const val KEY_ONLINE_BAR_COLLAPSED = "online_bar_collapsed"
        private const val KEY_YOUTUBE_LEAVE_SHOWN = "youtube_leave_shown"
        private const val STATE_ACTIVE_TAB = "slowcore_state_active_tab"
        private const val STATE_LOCAL_SCREEN = "slowcore_state_local_screen"
        private const val STATE_ONLINE_SOURCE = "slowcore_state_online_source"
        private const val STATE_LAST_WEB_URL = "slowcore_state_last_web_url"
    }
}
