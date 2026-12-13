package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

data class ChannelReleaseItem(
    val videoId: String,
    val title: String,
    val channelId: String,
    val channelName: String,
    val publishedAtMs: Long,
    val thumbnailUrl: String,
) {
    fun toJson(): JSONObject =
        JSONObject().apply {
            put("videoId", videoId)
            put("title", title)
            put("channelId", channelId)
            put("channelName", channelName)
            put("publishedAtMs", publishedAtMs)
            put("thumbnailUrl", thumbnailUrl)
        }

    companion object {
        fun fromJson(obj: JSONObject?): ChannelReleaseItem? {
            if (obj == null) return null
            val videoId = YouTubeRssReleases.sanitizeVideoId(obj.optString("videoId", ""))
            val title = obj.optString("title", "").trim()
            if (videoId.isEmpty() || title.isEmpty()) return null
            val channelId = YouTubeRssReleases.sanitizeChannelId(obj.optString("channelId", ""))
            val channelName = obj.optString("channelName", "").trim()
            val publishedAtMs = obj.optLong("publishedAtMs", 0L).coerceAtLeast(0L)
            val thumb = obj.optString("thumbnailUrl", "").trim().ifEmpty {
                YouTubeRssReleases.defaultThumbnailUrl(videoId)
            }
            return ChannelReleaseItem(
                videoId = videoId,
                title = title,
                channelId = channelId,
                channelName = channelName,
                publishedAtMs = publishedAtMs,
                thumbnailUrl = thumb,
            )
        }
    }
}

data class ChannelReleasesSnapshot(
    val updatedAtMs: Long,
    val lastAttemptAtMs: Long,
    val channelCount: Int,
    val items: List<ChannelReleaseItem>,
) {
    companion object {
        val EMPTY = ChannelReleasesSnapshot(
            updatedAtMs = 0L,
            lastAttemptAtMs = 0L,
            channelCount = 0,
            items = emptyList(),
        )
    }
}

object YouTubeRssReleases {
    private val CHANNEL_ID_REGEX = Regex("^UC[A-Za-z0-9_-]{22}$")
    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val WATCH_CHANNEL_ID_PATTERNS = listOf(
        Regex(""""channelId"\s*:\s*"(UC[A-Za-z0-9_-]{22})""""),
        Regex(""""externalChannelId"\s*:\s*"(UC[A-Za-z0-9_-]{22})""""),
        Regex("""itemprop="(?:channelId|identifier)"[^>]*content="(UC[A-Za-z0-9_-]{22})""""),
    )
    private val SHORTS_TAG_REGEX = Regex("""(^|\s)#shorts?(\b|$)""", RegexOption.IGNORE_CASE)
    private val ISO_TIMESTAMP_REGEX = Regex(
        """^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.\d+)?(Z|[+-]\d{2}:\d{2})$""",
    )

    fun sanitizeChannelId(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (CHANNEL_ID_REGEX.matches(trimmed)) trimmed else ""
    }

    fun sanitizeVideoId(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (VIDEO_ID_REGEX.matches(trimmed)) trimmed else ""
    }

    fun defaultThumbnailUrl(videoId: String): String =
        "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    fun feedUrlForChannel(channelId: String): String? {
        val clean = sanitizeChannelId(channelId)
        return if (clean.isEmpty()) null else "https://www.youtube.com/feeds/videos.xml?channel_id=$clean"
    }

    fun extractChannelIdFromWatchHtml(html: String?): String? {
        if (html.isNullOrBlank()) return null
        for (pattern in WATCH_CHANNEL_ID_PATTERNS) {
            val match = pattern.find(html)?.groupValues?.getOrNull(1)
            val clean = sanitizeChannelId(match)
            if (clean.isNotEmpty()) return clean
        }
        return null
    }

    fun isLikelyShort(linkHref: String, title: String, description: String = ""): Boolean {
        if (linkHref.contains("/shorts/", ignoreCase = true)) return true
        if (SHORTS_TAG_REGEX.containsMatchIn(title)) return true
        if (description.isNotBlank() && SHORTS_TAG_REGEX.containsMatchIn(description)) return true
        return false
    }

    fun parseIsoTimestampMs(raw: String?): Long {
        val clean = raw?.trim().orEmpty()
        val match = ISO_TIMESTAMP_REGEX.matchEntire(clean) ?: return 0L
        val year = match.groupValues[1].toIntOrNull() ?: return 0L
        val month = match.groupValues[2].toIntOrNull() ?: return 0L
        val day = match.groupValues[3].toIntOrNull() ?: return 0L
        val hour = match.groupValues[4].toIntOrNull() ?: return 0L
        val minute = match.groupValues[5].toIntOrNull() ?: return 0L
        val second = match.groupValues[6].toIntOrNull() ?: return 0L
        val tz = match.groupValues[7]
        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
            return 0L
        }

        val cal = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month - 1, day, hour, minute, second)
            set(Calendar.MILLISECOND, 0)
        }
        var epochMs = cal.timeInMillis
        if (tz != "Z") {
            val sign = if (tz.startsWith("-")) -1 else 1
            val offsetHour = tz.substring(1, 3).toIntOrNull() ?: return 0L
            val offsetMinute = tz.substring(4, 6).toIntOrNull() ?: return 0L
            val offsetMs = sign * ((offsetHour * 60L) + offsetMinute) * 60_000L
            epochMs -= offsetMs
        }
        return epochMs.coerceAtLeast(0L)
    }

    fun parseRssXml(xml: String, fallbackChannelId: String = ""): List<ChannelReleaseItem> {
        if (xml.isBlank()) return emptyList()
        val cleanFallbackChannel = sanitizeChannelId(fallbackChannelId)
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
            }
            val hardeningFeatures = listOf(
                "http://apache.org/xml/features/disallow-doctype-decl" to true,
                "http://xml.org/sax/features/external-general-entities" to false,
                "http://xml.org/sax/features/external-parameter-entities" to false,
                "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
            )
            for ((feature, value) in hardeningFeatures) {
                try {
                    factory.setFeature(feature, value)
                } catch (_: ParserConfigurationException) {
                    // Ignorado quando o parser XML da plataforma não suporta a flag.
                }
            }

            val builder = factory.newDocumentBuilder()
            val document = builder.parse(InputSource(StringReader(xml)))
            val root = document.documentElement ?: return emptyList()

            val feedTitle = firstChildText(root, "title")
            val feedChannelId = sanitizeChannelId(firstChildText(root, "channelId")).ifEmpty {
                cleanFallbackChannel
            }

            val entries = root.childElements("entry")
            if (entries.isEmpty()) return emptyList()

            val seen = HashSet<String>()
            val out = mutableListOf<ChannelReleaseItem>()
            for (entry in entries) {
                val rawVideoId = firstChildText(entry, "videoId").ifEmpty {
                    val atomId = firstChildText(entry, "id")
                    if (atomId.startsWith("yt:video:")) atomId.removePrefix("yt:video:") else ""
                }
                val videoId = sanitizeVideoId(rawVideoId)
                if (videoId.isEmpty() || !seen.add(videoId)) continue

                val linkHref = firstAlternateLinkHref(entry)
                val title = firstChildText(entry, "title")
                if (title.isEmpty()) continue

                val mediaGroup = entry.childElements("group").firstOrNull()
                val description = if (mediaGroup != null) {
                    firstChildText(mediaGroup, "description")
                } else {
                    ""
                }
                if (isLikelyShort(linkHref, title, description)) continue

                val entryChannelId = sanitizeChannelId(firstChildText(entry, "channelId")).ifEmpty {
                    feedChannelId
                }
                val authorEl = entry.childElements("author").firstOrNull()
                val channelName = authorEl?.let { firstChildText(it, "name") }.orEmpty().ifEmpty {
                    feedTitle
                }
                val publishedAtMs = parseIsoTimestampMs(
                    firstChildText(entry, "published").ifEmpty { firstChildText(entry, "updated") },
                )
                val thumbUrl = mediaGroup?.childElements("thumbnail")?.firstOrNull()
                    ?.getAttribute("url")
                    ?.trim()
                    ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    ?: defaultThumbnailUrl(videoId)

                out.add(
                    ChannelReleaseItem(
                        videoId = videoId,
                        title = title,
                        channelId = entryChannelId,
                        channelName = channelName,
                        publishedAtMs = publishedAtMs,
                        thumbnailUrl = thumbUrl,
                    ),
                )
            }
            out.sortedByDescending { it.publishedAtMs }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun Element.childElements(localName: String): List<Element> {
        val result = mutableListOf<Element>()
        val children = childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val el = node as Element
            val name = el.localName ?: el.tagName.substringAfter(':')
            if (name == localName) {
                result.add(el)
            }
        }
        return result
    }

    private fun firstChildText(parent: Element, localName: String): String {
        return parent.childElements(localName).firstOrNull()?.textContent?.trim().orEmpty()
    }

    private fun firstAlternateLinkHref(entry: Element): String {
        for (link in entry.childElements("link")) {
            val rel = link.getAttribute("rel").trim()
            if (rel.isEmpty() || rel.equals("alternate", ignoreCase = true)) {
                val href = link.getAttribute("href").trim()
                if (href.isNotEmpty()) return href
            }
        }
        return ""
    }
}

class ChannelReleasesStore(
    rootDir: File,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val safeFile = SafeJsonFile(File(rootDir, FILE_NAME))
    private val lock = Any()

    @Volatile
    var lastRecoveredFromBackup: Boolean = false
        private set

    fun readSnapshot(): ChannelReleasesSnapshot =
        synchronized(lock) {
            readSnapshotLocked()
        }

    fun shouldRefresh(nowMsOverride: Long = nowMs()): Boolean =
        synchronized(lock) {
            val snapshot = readSnapshotLocked()
            if (snapshot.lastAttemptAtMs <= 0L) return@synchronized true
            (nowMsOverride - snapshot.lastAttemptAtMs) >= REFRESH_INTERVAL_MS
        }

    fun saveRefreshResult(
        rawItems: List<ChannelReleaseItem>,
        downloadedVideoIds: Set<String>,
        channelCount: Int,
        updatedAtMs: Long = nowMs(),
        keepExistingOnEmpty: Boolean = false,
    ): ChannelReleasesSnapshot =
        synchronized(lock) {
            val previous = readSnapshotLocked()
            val safeUpdatedAtMs = updatedAtMs.coerceAtLeast(1L)
            val merged = mergeAndFilterItems(rawItems, downloadedVideoIds)
            val next =
                if (keepExistingOnEmpty && merged.isEmpty() && previous.items.isNotEmpty()) {
                    previous.copy(
                        lastAttemptAtMs = safeUpdatedAtMs,
                        channelCount = maxOf(channelCount, previous.channelCount),
                        items = previous.items.filterNot { it.videoId in downloadedVideoIds },
                    )
                } else {
                    ChannelReleasesSnapshot(
                        updatedAtMs = safeUpdatedAtMs,
                        lastAttemptAtMs = safeUpdatedAtMs,
                        channelCount = channelCount.coerceAtLeast(0),
                        items = merged,
                    )
                }
            writeSnapshotLocked(next)
            next
        }

    fun pruneDownloaded(downloadedVideoIds: Set<String>): ChannelReleasesSnapshot =
        synchronized(lock) {
            val current = readSnapshotLocked()
            if (downloadedVideoIds.isEmpty() || current.items.isEmpty()) {
                return@synchronized current
            }
            val filtered = current.items.filterNot { it.videoId in downloadedVideoIds }
            if (filtered.size == current.items.size) {
                return@synchronized current
            }
            val next = current.copy(items = filtered)
            writeSnapshotLocked(next)
            next
        }

    fun clear() {
        synchronized(lock) {
            writeSnapshotLocked(ChannelReleasesSnapshot.EMPTY)
        }
    }

    private fun mergeAndFilterItems(
        rawItems: List<ChannelReleaseItem>,
        downloadedVideoIds: Set<String>,
    ): List<ChannelReleaseItem> {
        val seenVideoIds = HashSet<String>()
        val perChannelCount = HashMap<String, Int>()
        val sorted = rawItems
            .asSequence()
            .filter { it.videoId.isNotEmpty() && it.videoId !in downloadedVideoIds }
            .sortedWith(
                compareByDescending<ChannelReleaseItem> { it.publishedAtMs }
                    .thenBy { it.title.lowercase() },
            )

        val out = mutableListOf<ChannelReleaseItem>()
        for (item in sorted) {
            if (!seenVideoIds.add(item.videoId)) continue
            if (item.channelId.isNotEmpty()) {
                val count = perChannelCount[item.channelId] ?: 0
                if (count >= MAX_PER_CHANNEL) continue
                perChannelCount[item.channelId] = count + 1
            }
            out.add(item)
            if (out.size >= MAX_ITEMS) break
        }
        return out
    }

    private fun readSnapshotLocked(): ChannelReleasesSnapshot =
        when (val result = safeFile.readWithBackup(::parseSnapshotJson)) {
            is SafeJsonFile.ReadResult.Missing -> {
                lastRecoveredFromBackup = false
                ChannelReleasesSnapshot.EMPTY
            }
            is SafeJsonFile.ReadResult.Ok -> {
                lastRecoveredFromBackup = result.recoveredFromBackup
                result.value
            }
            is SafeJsonFile.ReadResult.Corrupted -> {
                lastRecoveredFromBackup = false
                ChannelReleasesSnapshot.EMPTY
            }
        }

    private fun writeSnapshotLocked(snapshot: ChannelReleasesSnapshot) {
        val itemsJson = JSONArray().apply {
            snapshot.items.forEach { put(it.toJson()) }
        }
        val rootJson = JSONObject().apply {
            put("updatedAtMs", snapshot.updatedAtMs)
            put("lastAttemptAtMs", snapshot.lastAttemptAtMs)
            put("channelCount", snapshot.channelCount)
            put("items", itemsJson)
        }
        safeFile.writeAtomically(
            jsonText = rootJson.toString(2),
            isValidExisting = { raw -> parseSnapshotJson(raw) != null },
        )
    }

    companion object {
        const val FILE_NAME = "channel_releases.json"
        const val REFRESH_INTERVAL_HOURS = 12L
        val REFRESH_INTERVAL_MS: Long = TimeUnit.HOURS.toMillis(REFRESH_INTERVAL_HOURS)
        const val MAX_ITEMS = 30
        const val MAX_PER_CHANNEL = 3
        const val MAX_CHANNELS_PER_REFRESH = 12
        const val MAX_BACKFILL_PER_REFRESH = 1

        fun parseSnapshotJson(raw: String): ChannelReleasesSnapshot? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return try {
                val obj = JSONObject(trimmed)
                val updatedAtMs = obj.optLong("updatedAtMs", 0L).coerceAtLeast(0L)
                val lastAttemptAtMs = obj.optLong("lastAttemptAtMs", updatedAtMs).coerceAtLeast(0L)
                val channelCount = obj.optInt("channelCount", 0).coerceAtLeast(0)
                val arr = obj.optJSONArray("items") ?: JSONArray()
                val items = mutableListOf<ChannelReleaseItem>()
                for (i in 0 until arr.length()) {
                    ChannelReleaseItem.fromJson(arr.optJSONObject(i))?.let(items::add)
                }
                ChannelReleasesSnapshot(
                    updatedAtMs = updatedAtMs,
                    lastAttemptAtMs = lastAttemptAtMs,
                    channelCount = channelCount,
                    items = items,
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}
