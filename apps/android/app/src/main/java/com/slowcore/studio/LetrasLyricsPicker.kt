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
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

/**
 * Etapa 15.6: o Letras.mus.br não tem API e não permite coleta automática, então nada
 * roda escondido. O app abre a busca do site numa tela de navegador, na frente do usuário;
 * ele escolhe a música e toca em "Usar esta letra", e o app lê o texto da página que ele
 * está vendo. Só páginas do letras.mus.br abrem aqui.
 */
internal object LetrasLyricsPicker {

    private const val SITE = "https://www.letras.mus.br"
    private const val MAX_TEXT_CHARS = 20_000

    data class Picked(val title: String, val artist: String, val text: String, val url: String)

    fun searchUrl(trackName: String, artistName: String): String {
        val terms = "${trackName.trim()} ${artistName.trim()}".trim().take(200)
        return if (terms.isEmpty()) "$SITE/" else "$SITE/?q=${URLEncoder.encode(terms, "UTF-8").replace("+", "%20")}"
    }

    fun isAllowedUrl(url: String?): Boolean {
        val uri = runCatching { URI(url?.trim().orEmpty()) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase() != "https") return false
        val host = uri.host?.lowercase() ?: return false
        return host == "letras.mus.br" || host.endsWith(".letras.mus.br")
    }

    /** Página de música: /artista/musica/ (a busca e a página do artista não servem). */
    fun isSongPage(url: String?): Boolean {
        if (!isAllowedUrl(url)) return false
        val segments = URI(url!!.trim()).path.orEmpty().split('/').filter { it.isNotBlank() }
        return segments.size == 2
    }

    /**
     * Lê o título, o artista e as estrofes (um <p> por estrofe, versos com <br>).
     * No PC a letra fica em `.lyric-original`; na página para celular, em `.lyric-content`.
     */
    const val EXTRACT_JS = """(function(){
  var box = document.querySelector('.lyric-original') || document.querySelector('.lyric-content');
  if (!box) return null;
  var paragraphs = box.querySelectorAll(':scope > p');
  if (!paragraphs.length) paragraphs = box.querySelectorAll('p');
  var stanzas = [];
  paragraphs.forEach(function(p){
    var lines = p.innerHTML.split(/<br\s*\/?>/i).map(function(part){
      var tmp = document.createElement('div'); tmp.innerHTML = part; return (tmp.textContent || '').trim();
    }).filter(function(line){ return line.length > 0; });
    if (lines.length) stanzas.push(lines.join('\n'));
  });
  var h1 = document.querySelector('h1');
  var artist = document.querySelector('.head.--lyric h2, a.title-secondary, .head-subtitle, .lyric-header h2');
  return JSON.stringify({
    title: h1 ? h1.textContent.trim() : '',
    artist: artist ? artist.textContent.trim() : '',
    text: stanzas.join('\n\n')
  });
})()"""

    /** `evaluateJavascript` devolve o valor em JSON: aqui uma string com outro JSON dentro. */
    fun parseExtractResult(raw: String?, url: String): Picked? {
        if (raw.isNullOrBlank() || raw == "null") return null
        val inner = runCatching { JSONArray("[$raw]").optString(0) }.getOrNull() ?: return null
        val obj = runCatching { JSONObject(inner) }.getOrNull() ?: return null
        val text = cleanText(obj.optString("text"))
        if (text.isBlank()) return null
        return Picked(
            title = obj.optString("title").trim().take(160),
            artist = obj.optString("artist").trim().take(160),
            text = text,
            url = url,
        )
    }

    fun cleanText(text: String): String =
        text.replace("\r\n", "\n")
            .lines()
            .joinToString("\n") { it.trim() }
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
            .take(MAX_TEXT_CHARS)

    @SuppressLint("SetJavaScriptEnabled")
    fun show(activity: MainActivity, trackName: String, artistName: String, onDone: (Picked?) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) {
            onDone(null)
            return
        }
        var delivered = false
        fun deliver(result: Picked?) {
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
                return !isAllowedUrl(request.url.toString())
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                useButton.isEnabled = isSongPage(url)
            }
        }

        useButton.setOnClickListener {
            val url = webView.url.orEmpty()
            if (!isSongPage(url)) return@setOnClickListener
            webView.evaluateJavascript(EXTRACT_JS) { raw ->
                val picked = parseExtractResult(raw, url)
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
        webView.loadUrl(searchUrl(trackName, artistName))
    }
}
