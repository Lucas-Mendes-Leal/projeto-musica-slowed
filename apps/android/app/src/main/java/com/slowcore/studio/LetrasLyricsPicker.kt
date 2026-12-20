package com.slowcore.studio

import android.annotation.SuppressLint
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.slowcore.studio.playlist.LetrasPage

/**
 * Etapa 15.6: o Letras.mus.br não tem API e não permite coleta automática, então nada
 * roda escondido. O app abre a busca do site numa tela de navegador, na frente do usuário;
 * ele escolhe a música e toca em "Usar esta letra", e o app lê o texto da página que ele
 * está vendo. Só páginas do letras.mus.br abrem aqui.
 */
internal object LetrasLyricsPicker {

    @SuppressLint("SetJavaScriptEnabled")
    fun show(activity: MainActivity, trackName: String, artistName: String, onDone: (LetrasPage.Picked?) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) {
            onDone(null)
            return
        }
        var delivered = false
        fun deliver(result: LetrasPage.Picked?) {
            if (delivered) return
            delivered = true
            onDone(result)
        }

        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar)
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val webView = WebView(activity)
        val useButton = Button(activity).apply {
            text = activity.getString(R.string.letras_picker_use)
            isEnabled = false
            isAllCaps = false
        }
        val closeButton = Button(activity).apply {
            text = activity.getString(R.string.letras_picker_close)
            isAllCaps = false
        }
        val hint = TextView(activity).apply {
            text = activity.getString(R.string.letras_picker_hint)
            setTextColor(Color.parseColor("#D1D5DB"))
            textSize = 12f
            setTypeface(typeface, Typeface.NORMAL)
            setPadding(dp(8), 0, dp(8), 0)
        }
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#14121F"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            addView(closeButton)
            addView(hint, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(useButton)
        }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#14121F"))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                return !LetrasPage.isAllowedUrl(request.url.toString())
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                useButton.isEnabled = LetrasPage.isSongPage(url)
            }
        }

        useButton.setOnClickListener {
            val url = webView.url.orEmpty()
            if (!LetrasPage.isSongPage(url)) return@setOnClickListener
            webView.evaluateJavascript(LetrasPage.EXTRACT_JS) { raw ->
                val picked = LetrasPage.parseExtractResult(raw, url)
                if (picked == null) {
                    Toast.makeText(activity, R.string.letras_picker_not_found, Toast.LENGTH_SHORT).show()
                } else {
                    deliver(picked)
                    dialog.dismiss()
                }
            }
        }
        closeButton.setOnClickListener { dialog.dismiss() }
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && webView.canGoBack()) {
                webView.goBack()
                true
            } else {
                false
            }
        }
        dialog.setOnDismissListener {
            deliver(null)
            webView.stopLoading()
            webView.destroy()
        }
        // Android 15 desenha a tela por baixo das barras do sistema: afasta a barra do topo
        // (e a página da barra de navegação) para os botões não ficarem escondidos.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        dialog.setContentView(root)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.show()
        webView.loadUrl(LetrasPage.searchUrl(trackName, artistName))
    }
}
