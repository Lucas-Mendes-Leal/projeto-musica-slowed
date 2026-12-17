package com.slowcore.bench

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.ConsoleMessage
import android.webkit.WebView

/**
 * N1.4: abre a página de referência do motor web (servida pelo PC e trazida pelo cabo com
 * `adb reverse`) no WebView do sistema, o mesmo que o app atual usa. A página renderiza os
 * sinais e devolve tudo ao PC sozinha; aqui só mantemos a tela acesa.
 *
 *  adb reverse tcp:PORTA tcp:PORTA
 *  am start -n com.slowcore.bench/.WebReferenceActivity --es url http://127.0.0.1:PORTA/
 */
class WebReferenceActivity : Activity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WebView.setWebContentsDebuggingEnabled(true)
        val web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                Log.i("SlowRef", "${m.messageLevel()}: ${m.message()}")
                return true
            }
        }
        setContentView(web)
        val url = intent?.getStringExtra("url") ?: return
        Log.i("SlowRef", "abrindo $url")
        web.loadUrl(url)
    }
}
