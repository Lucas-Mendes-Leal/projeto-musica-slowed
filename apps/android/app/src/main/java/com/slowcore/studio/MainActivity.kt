package com.slowcore.studio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var activeTab: Int = R.id.nav_local
    private var loadedYoutubeHost: String? = null
    private var suppressNavSelection = false
    private var notificationPermissionRequested = false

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

        setupLocalWebView()
        setupYouTubeWebView()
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
                    }
                    fileChooserLauncher.launch(Intent.createChooser(intent, "Selecionar áudio"))
                    true
                } catch (_: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }

        localWebView.addJavascriptInterface(SlowCoreJsBridge(), "SlowCoreAndroid")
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

        youtubeWebView.addJavascriptInterface(SlowCoreJsBridge(), "SlowCoreAndroid")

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
                maybeInjectYouTubeOverlay(view, url)
            }

            override fun doUpdateVisitedHistory(
                view: WebView?,
                url: String?,
                isReload: Boolean,
            ) {
                super.doUpdateVisitedHistory(view, url, isReload)
                maybeInjectYouTubeOverlay(view, url)
            }
        }

        youtubeWebView.webChromeClient = WebChromeClient()
    }

    private fun maybeInjectYouTubeOverlay(view: WebView?, url: String?) {
        if (view == null || url == null) return
        val host = Uri.parse(url).host?.lowercase() ?: return
        if (host in SUPPORTED_YOUTUBE_HOSTS) {
            view.evaluateJavascript(injectScript, null)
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
                openWebUrl(R.id.nav_youtube, target.platformHint, target.url)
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
        if (isFinishing) {
            MediaPlaybackService.stop(this)
        }
        localWebView.destroy()
        youtubeWebView.destroy()
        super.onDestroy()
    }

    inner class SlowCoreJsBridge {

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
                if (isPlaying) {
                    ensureNotificationPermissionOnce()
                    MediaPlaybackService.startOrUpdate(this@MainActivity, title)
                } else {
                    MediaPlaybackService.stop(this@MainActivity)
                }
            }
        }

        @JavascriptInterface
        fun switchTab(tab: String) {
            runOnUiThread {
                val targetId = when (tab) {
                    "youtube" -> R.id.nav_youtube
                    "youtube-music" -> R.id.nav_ytmusic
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
        private const val YOUTUBE_MOBILE_URL = "https://m.youtube.com"
        private const val YOUTUBE_MUSIC_URL = "https://music.youtube.com"
        private val SUPPORTED_YOUTUBE_HOSTS = setOf(
            "www.youtube.com",
            "youtube.com",
            "m.youtube.com",
            "music.youtube.com",
        )
    }
}
