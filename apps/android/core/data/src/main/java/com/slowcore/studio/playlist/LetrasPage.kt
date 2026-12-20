package com.slowcore.studio.playlist

import java.net.URI
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/** Etapa 15.6: o que o app lê da página do Letras.mus.br que a pessoa abriu. Só páginas do site valem. */
object LetrasPage {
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
}
