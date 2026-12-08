package com.slowcore.studio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : AppCompatActivity() {

    private lateinit var localWebView: WebView
    private lateinit var youtubeWebView: WebView
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var webControlsBar: LinearLayout
    private lateinit var webUrlInput: EditText
    private lateinit var webOpenBtn: Button
    private lateinit var btnShortcutSoundCloud: Button
    private lateinit var btnShortcutBandcamp: Button

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var activeTab: Int = R.id.nav_local
    private var loadedYoutubeHost: String? = null
    private var lastWebPlayerUrl: String = SOUNDCLOUD_URL
    private var suppressNavSelection = false
    private var notificationPermissionRequested = false
    private var hasActiveMediaSession = false
    private var lastPlayingSource: String? = null

    private val mediaCommandListener: (String) -> Unit = { command ->
        runOnUiThread {
            handleMediaControlCommand(command)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        localWebView = findViewById(R.id.localWebView)
        youtubeWebView = findViewById(R.id.youtubeWebView)
        bottomNav = findViewById(R.id.bottomNav)
        webControlsBar = findViewById(R.id.webControlsBar)
        webUrlInput = findViewById(R.id.webUrlInput)
        webOpenBtn = findViewById(R.id.webOpenBtn)
        btnShortcutSoundCloud = findViewById(R.id.btnShortcutSoundCloud)
        btnShortcutBandcamp = findViewById(R.id.btnShortcutBandcamp)

        MediaControlBridge.register(mediaCommandListener)

        // Só no APK de teste (debug): permite inspecionar os WebViews pelo
        // chrome://inspect com o celular no cabo. O APK de release fica fechado.
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        setupLocalWebView()
        setupYouTubeWebView()
        setupWebControls()
        setupBottomNavigation()
        setupBackNavigation()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupLocalWebView() {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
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

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupYouTubeWebView() {
        youtubeWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        youtubeWebView.addJavascriptInterface(SlowCoreJsBridge(SOURCE_WEB), "SlowCoreAndroid")

        youtubeWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                val url = request?.url ?: return false
                val scheme = url.scheme?.lowercase()
                return scheme != "https" && scheme != "http"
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
        }

        youtubeWebView.webChromeClient = WebChromeClient()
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

        if (shouldInject) {
            view.evaluateJavascript(injectScript, null)
        }

        if (activeTab == R.id.nav_web && url.startsWith("http")) {
            lastWebPlayerUrl = url
            if (!webUrlInput.hasFocus() && webUrlInput.text?.toString() != url) {
                webUrlInput.setText(url)
            }
        }
    }

    private fun setupBottomNavigation() {
        bottomNav.setOnItemSelectedListener { item ->
            if (suppressNavSelection) {
                activeTab = item.itemId
                return@setOnItemSelectedListener true
            }
            selectTab(item.itemId)
            true
        }
        selectTab(R.id.nav_local)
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
        youtubeWebView.visibility = View.VISIBLE
        if (bottomNav.selectedItemId != tabId) {
            suppressNavSelection = true
            try {
                bottomNav.selectedItemId = tabId
            } finally {
                suppressNavSelection = false
            }
        }
        youtubeWebView.loadUrl(url)
    }

    private fun handleIncomingIntent(incomingIntent: Intent?) {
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
                openWebUrl(R.id.nav_youtube, YOUTUBE_MOBILE_HOST, target.url)
            }
            is SharedTarget.YouTubeMusic -> {
                openWebUrl(R.id.nav_ytmusic, YOUTUBE_MUSIC_HOST, target.url)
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

    private fun showDrmShareNotice(serviceName: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.share_drm_title, serviceName))
            .setMessage(getString(R.string.share_drm_message))
            .setPositiveButton(R.string.share_drm_action_local) { _, _ ->
                if (bottomNav.selectedItemId != R.id.nav_local) {
                    bottomNav.selectedItemId = R.id.nav_local
                } else {
                    selectTab(R.id.nav_local)
                }
            }
            .setNegativeButton(R.string.share_drm_action_close, null)
            .show()
    }

    private fun selectTab(itemId: Int) {
        activeTab = itemId
        webControlsBar.visibility = if (itemId == R.id.nav_web) View.VISIBLE else View.GONE
        when (itemId) {
            R.id.nav_local -> {
                localWebView.visibility = View.VISIBLE
                youtubeWebView.visibility = View.GONE
            }
            R.id.nav_youtube -> {
                localWebView.visibility = View.GONE
                youtubeWebView.visibility = View.VISIBLE
                if (loadedYoutubeHost != YOUTUBE_MOBILE_HOST) {
                    loadedYoutubeHost = YOUTUBE_MOBILE_HOST
                    youtubeWebView.loadUrl(YOUTUBE_MOBILE_URL)
                }
            }
            R.id.nav_ytmusic -> {
                localWebView.visibility = View.GONE
                youtubeWebView.visibility = View.VISIBLE
                if (loadedYoutubeHost != YOUTUBE_MUSIC_HOST) {
                    loadedYoutubeHost = YOUTUBE_MUSIC_HOST
                    youtubeWebView.loadUrl(YOUTUBE_MUSIC_URL)
                }
            }
            R.id.nav_web -> {
                localWebView.visibility = View.GONE
                youtubeWebView.visibility = View.VISIBLE
                if (loadedYoutubeHost != WEB_PLAYER_HOST) {
                    loadedYoutubeHost = WEB_PLAYER_HOST
                    if (webUrlInput.text.isNullOrBlank()) {
                        webUrlInput.setText(lastWebPlayerUrl)
                    }
                    youtubeWebView.loadUrl(lastWebPlayerUrl)
                }
            }
        }
    }

    private fun handleMediaControlCommand(command: String) {
        if (command !in ALLOWED_MEDIA_COMMANDS) {
            return
        }
        val targetView = if (lastPlayingSource == SOURCE_WEB) youtubeWebView else localWebView
        targetView.evaluateJavascript(
            "window.__SLOWCORE_ANDROID_CONTROL__?.$command?.()",
            null,
        )
        if (command == MediaControlBridge.COMMAND_STOP) {
            hasActiveMediaSession = false
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (activeTab != R.id.nav_local && youtubeWebView.canGoBack()) {
                        youtubeWebView.goBack()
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
        MediaControlBridge.unregister(mediaCommandListener)
        if (isFinishing) {
            MediaPlaybackService.stop(this)
        }
        localWebView.destroy()
        youtubeWebView.destroy()
        super.onDestroy()
    }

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
        fun notifyPlaybackState(isPlaying: Boolean, title: String) {
            runOnUiThread {
                val cleanTitle = title.trim()
                if (isPlaying) {
                    lastPlayingSource = source
                    hasActiveMediaSession = true
                    ensureNotificationPermissionOnce()
                    MediaPlaybackService.startOrUpdate(
                        this@MainActivity,
                        cleanTitle.ifEmpty { getString(R.string.app_name) },
                        isPlaying = true,
                    )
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

        @JavascriptInterface
        fun switchTab(tab: String) {
            runOnUiThread {
                val targetId = when (tab) {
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
        private const val LOCAL_STUDIO_URL =
            "https://appassets.androidplatform.net/assets/local-studio/index.html"
        private const val YOUTUBE_MOBILE_HOST = "m.youtube.com"
        private const val YOUTUBE_MUSIC_HOST = "music.youtube.com"
        private const val WEB_PLAYER_HOST = "web-player"
        private const val YOUTUBE_MOBILE_URL = "https://m.youtube.com"
        private const val YOUTUBE_MUSIC_URL = "https://music.youtube.com"
        private const val SOUNDCLOUD_URL = "https://soundcloud.com"
        private const val BANDCAMP_URL = "https://bandcamp.com"
        private const val SOURCE_LOCAL = "local"
        private const val SOURCE_WEB = "web"
        private val ALLOWED_MEDIA_COMMANDS = setOf(
            MediaControlBridge.COMMAND_PLAY,
            MediaControlBridge.COMMAND_PAUSE,
            MediaControlBridge.COMMAND_TOGGLE,
            MediaControlBridge.COMMAND_STOP,
        )
    }
}
