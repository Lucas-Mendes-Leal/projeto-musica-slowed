package com.slowcore.studio.playlist

import android.webkit.CookieManager
import java.io.File

object YouTubeCookieExporter {

    private val AUTH_COOKIE_NAMES = setOf(
        "SAPISID",
        "__Secure-3PAPISID",
        "__Secure-1PAPISID",
        "SID",
        "HSID",
        "SSID",
        "LOGIN_INFO",
    )

    fun hasYouTubeAuthCookies(rawCookieHeader: String?): Boolean {
        if (rawCookieHeader.isNullOrBlank()) return false
        return rawCookieHeader.split(';').any { pair ->
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) return@any false
            val name = pair.substring(0, eqIdx).trim()
            val value = pair.substring(eqIdx + 1).trim()
            name in AUTH_COOKIE_NAMES && value.isNotEmpty()
        }
    }

    fun buildNetscapeCookiesTxt(domainCookies: Map<String, String?>): String {
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        val seen = HashSet<Pair<String, String>>()

        for ((rawDomain, rawHeader) in domainCookies) {
            val domain = sanitizeField(rawDomain)
            if (domain.isEmpty() || rawHeader.isNullOrBlank()) continue

            for (pair in rawHeader.split(';')) {
                val eqIdx = pair.indexOf('=')
                if (eqIdx <= 0) continue
                val name = sanitizeField(pair.substring(0, eqIdx))
                val value = sanitizeField(pair.substring(eqIdx + 1))
                if (name.isEmpty() || value.isEmpty()) continue
                if (!seen.add(domain to name)) continue

                val includeSubdomains = if (domain.startsWith(".")) "TRUE" else "FALSE"
                sb.append(domain)
                    .append('\t').append(includeSubdomains)
                    .append('\t').append('/')
                    .append('\t').append("TRUE")
                    .append('\t').append('0')
                    .append('\t').append(name)
                    .append('\t').append(value)
                    .append('\n')
            }
        }
        return sb.toString()
    }

    fun isLoggedIn(): Boolean {
        return runCatching {
            val cm = CookieManager.getInstance()
            val urls = listOf(
                "https://www.youtube.com",
                "https://m.youtube.com",
                "https://music.youtube.com",
            )
            urls.any { url -> hasYouTubeAuthCookies(cm.getCookie(url)) }
        }.getOrDefault(false)
    }

    fun exportToFile(targetFile: File): Boolean {
        if (!isLoggedIn()) return false
        return runCatching {
            val cm = CookieManager.getInstance()
            val mergedYouTube = listOfNotNull(
                cm.getCookie("https://www.youtube.com"),
                cm.getCookie("https://m.youtube.com"),
            ).joinToString("; ")

            val domainCookies = linkedMapOf(
                ".youtube.com" to mergedYouTube,
                "music.youtube.com" to cm.getCookie("https://music.youtube.com"),
                ".google.com" to cm.getCookie("https://accounts.google.com"),
            )

            val content = buildNetscapeCookiesTxt(domainCookies)
            val dataLines = content.lineSequence().count { it.isNotBlank() && !it.startsWith("#") }
            if (dataLines == 0) return@runCatching false
            targetFile.parentFile?.mkdirs()
            targetFile.writeText(content, Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    private fun sanitizeField(raw: String): String {
        return raw.replace(Regex("[\\r\\n\\t]"), "").trim()
    }
}
