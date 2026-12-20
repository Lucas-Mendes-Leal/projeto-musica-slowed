package com.slowcore.nativo.discover

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * N5.5c: os endereços do YouTube Music do app antigo (`WebHandoffPlanner.planRadio` e `planWatchVideo`). Enquanto a aba
 * Online não existe (N5.6), eles abrem no app do YouTube Music, ou no navegador, sem o efeito do SlowCore.
 */
object YouTubeMusicLinks {
    const val PACKAGE = "com.google.android.apps.youtube.music"
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val SPACES = Regex("""\s+""")
    private const val MAX_QUERY = 120

    fun isVideoId(id: String?) = id != null && VIDEO_ID.matches(id.trim())

    /** A rádio do vídeo; sem ele (arquivo do celular), a busca pelo nome. null = nada para procurar. */
    fun radio(videoId: String?, title: String?, artist: String?): String? {
        val id = videoId?.trim()?.takeIf(::isVideoId)
        if (id != null) return "https://music.youtube.com/watch?v=$id&list=RDAMVM$id"
        return query(title, artist)?.let { "https://music.youtube.com/search?q=" + URLEncoder.encode(it, StandardCharsets.UTF_8.name()) }
    }

    fun watch(videoId: String?): String? = videoId?.trim()?.takeIf(::isVideoId)?.let { "https://music.youtube.com/watch?v=$it" }

    /** "Título Artista", sem repetir o artista que já está no título. */
    fun query(title: String?, artist: String?): String? {
        val name = title?.let(::clean)?.takeIf { it.isNotEmpty() } ?: return null
        val by = artist?.let(::clean)?.takeIf { it.isNotEmpty() }
        val text = if (by == null || name.contains(by, ignoreCase = true)) name else "$name $by"
        return text.take(MAX_QUERY).trim()
    }

    private fun clean(text: String) = text.replace(SPACES, " ").trim()

    /** Abre no app do YouTube Music; sem ele, no que o celular usar para links. [message] cabe nas 2 linhas do aviso. */
    fun open(context: Context, url: String, message: String) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        try {
            context.startActivity(Intent(view).setPackage(PACKAGE))
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(view)
                Toast.makeText(context, "Abrindo no navegador, sem o efeito do SlowCore.", Toast.LENGTH_LONG).show()
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, "Nenhum app do celular abre este link.", Toast.LENGTH_LONG).show()
            }
        }
    }
}
