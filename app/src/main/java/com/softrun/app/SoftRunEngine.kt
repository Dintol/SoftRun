package com.softrun.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class MediaFormat(val ext: String) {
    MP4("mp4"),
    MP3("mp3")
}

data class MediaOption(
    val id: String,
    val label: String,
    val quality: String,
    val format: MediaFormat,
    val downloadUrl: String,
    val sizeLabel: String? = null,
    val requestUserAgent: String? = null,
    val requestReferer: String? = null,
    val requestOrigin: String? = null,
    val requestClientHeaderId: String? = null,
    val requestClientVersion: String? = null,
    val fallbackUrls: List<String> = emptyList()
)

data class MediaPreview(
    val sourceUrl: String,
    val platform: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val durationLabel: String? = null,
    val options: List<MediaOption> = emptyList()
)

data class SavedMediaItem(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val sourceUrl: String,
    val platform: String,
    val format: MediaFormat,
    val quality: String,
    val uriString: String
)

object SoftRunDetector {
    fun detectPlatform(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase()
        val host = try {
            Uri.parse(trimmed).host?.lowercase() ?: ""
        } catch (_: Exception) {
            ""
        }
        return when {
            host.contains("tiktok.com") ||
                lower.contains("tiktok.com/") ||
                lower.contains("vt.tiktok.com") ||
                lower.contains("vm.tiktok.com") -> "TikTok"
            host.contains("instagram.com") || lower.contains("instagram.com/") -> "Instagram"
            host.contains("music.youtube.com") || lower.contains("music.youtube.com/") -> "YouTube Music"
            host.contains("youtube.com") ||
                host.contains("youtu.be") ||
                lower.contains("youtube.com/") ||
                lower.contains("youtu.be/") -> "YouTube"
            else -> ""
        }
    }

    fun defaultOptions(platform: String, fallbackUrl: String, json: JSONObject): List<MediaOption> {
        val arr: JSONArray? = json.optJSONArray("options")
        if (arr != null && arr.length() > 0) {
            val list = mutableListOf<MediaOption>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url")
                if (url.isBlank()) continue
                val fmt = if (obj.optString("format", "mp4").equals("mp3", ignoreCase = true)) {
                    MediaFormat.MP3
                } else {
                    MediaFormat.MP4
                }
                val quality = obj.optString("quality").ifBlank { if (fmt == MediaFormat.MP3) "MP3" else "720p" }
                val label = obj.optString("label").ifBlank { "$quality (${fmt.ext.uppercase()})" }
                val size = obj.optString("size").takeIf { it.isNotBlank() }
                list.add(MediaOption("$i-$quality-${fmt.ext}", label, quality, fmt, url, size))
            }
            if (list.isNotEmpty()) return list
        }

        val url = json.optString("downloadUrl").ifBlank { json.optString("url") }.ifBlank { fallbackUrl }
        if (url.isBlank()) return emptyList()

        return when (platform) {
            "TikTok" -> listOf(
                MediaOption("tt-nowm", "No Watermark MP4", "HD", MediaFormat.MP4, url),
                MediaOption("tt-mp3", "Audio MP3", "MP3", MediaFormat.MP3, url)
            )
            "Instagram" -> listOf(
                MediaOption("ig-mp4", "Video / Reels MP4", "HD", MediaFormat.MP4, url),
                MediaOption("ig-mp3", "Audio MP3", "MP3", MediaFormat.MP3, url)
            )
            "YouTube Music" -> listOf(
                MediaOption("ytm-hq", "Audio HQ MP3", "320kbps", MediaFormat.MP3, url),
                MediaOption("ytm-std", "Audio MP3", "128kbps", MediaFormat.MP3, url),
                MediaOption("ytm-mv", "Video MV MP4", "720p", MediaFormat.MP4, url)
            )
            else -> listOf(
                MediaOption("yt-1080", "1080p MP4", "1080p", MediaFormat.MP4, url),
                MediaOption("yt-720", "720p MP4", "720p", MediaFormat.MP4, url),
                MediaOption("yt-480", "480p MP4", "480p", MediaFormat.MP4, url),
                MediaOption("yt-mp3", "Audio MP3", "MP3", MediaFormat.MP3, url)
            )
        }
    }
}

object TikTokResolver {

    suspend fun resolve(targetUrl: String): Result<MediaPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTarget = targetUrl.trim()
            val encoded = URLEncoder.encode(cleanTarget, "UTF-8")

            val tikwmPreview = resolveViaTikWm(cleanTarget, encoded)
            if (tikwmPreview != null && tikwmPreview.options.isNotEmpty()) {
                return@runCatching tikwmPreview
            }

            val candidates = listOf(
                "https://tikdownloader.io/" to "tikdownloader.io",
                "https://tiktokio.com/" to "tiktokio.com"
            )

            var extractedLinks = emptyList<String>()
            var thumbnail: String? = null
            var title = "TikTok Media"
            var usedProvider = "tikdownloader.io"

            for ((baseUrl, providerName) in candidates) {
                val html = postForm(baseUrl, encoded) ?: continue
                val links = extractDirectMediaUrls(html, baseUrl)
                if (links.isNotEmpty()) {
                    extractedLinks = links
                    thumbnail = extractThumbnail(html, baseUrl)
                    title = extractTitle(html) ?: "TikTok ($providerName)"
                    usedProvider = providerName
                    break
                }
            }

            require(extractedLinks.isNotEmpty()) {
                "Direct link video/audio TikTok tidak ditemukan dari provider."
            }

            val options = buildOptionsFromLinks(extractedLinks, usedProvider)
            require(options.isNotEmpty()) { "Opsi unduhan TikTok tidak tersedia." }

            MediaPreview(
                sourceUrl = cleanTarget,
                platform = "TikTok",
                title = title,
                thumbnailUrl = thumbnail,
                durationLabel = usedProvider,
                options = options
            )
        }
    }

    private fun resolveViaTikWm(cleanTarget: String, encodedUrl: String): MediaPreview? {
        return runCatching {
            val apiUrl = "https://www.tikwm.com/api/?url=$encodedUrl&hd=1"
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                )
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                if (root.optInt("code", -1) != 0) return@runCatching null
                val data = root.optJSONObject("data") ?: return@runCatching null

                val rawTitle = data.optString("title").trim()
                val title = if (rawTitle.isNotBlank()) rawTitle else "TikTok Video"
                val cover = normalizeMediaUrl(
                    data.optString("cover").ifBlank { data.optString("origin_cover") },
                    "https://www.tikwm.com"
                )
                val durationSec = data.optInt("duration", 0)
                val durationLabel = if (durationSec > 0) {
                    val m = durationSec / 60
                    val s = durationSec % 60
                    String.format("%d:%02d", m, s)
                } else {
                    "tikwm"
                }

                val options = mutableListOf<MediaOption>()
                val hdUrl = normalizeMediaUrl(data.optString("hdplay"), "https://www.tikwm.com")
                val noWmUrl = normalizeMediaUrl(data.optString("play"), "https://www.tikwm.com")
                val wmUrl = normalizeMediaUrl(data.optString("wmplay"), "https://www.tikwm.com")
                val musicUrl = normalizeMediaUrl(data.optString("music"), "https://www.tikwm.com")

                if (!hdUrl.isNullOrBlank()) {
                    options.add(
                        MediaOption(
                            id = "tt-hd-nowm",
                            label = "HD No Watermark",
                            quality = "HD",
                            format = MediaFormat.MP4,
                            downloadUrl = hdUrl,
                            sizeLabel = "MP4"
                        )
                    )
                }
                if (!noWmUrl.isNullOrBlank() && noWmUrl != hdUrl) {
                    options.add(
                        MediaOption(
                            id = "tt-sd-nowm",
                            label = "No Watermark MP4",
                            quality = "NoWM",
                            format = MediaFormat.MP4,
                            downloadUrl = noWmUrl,
                            sizeLabel = "MP4"
                        )
                    )
                }
                if (!wmUrl.isNullOrBlank()) {
                    options.add(
                        MediaOption(
                            id = "tt-wm",
                            label = "Watermark MP4",
                            quality = "WM",
                            format = MediaFormat.MP4,
                            downloadUrl = wmUrl,
                            sizeLabel = "MP4"
                        )
                    )
                }
                if (!musicUrl.isNullOrBlank()) {
                    options.add(
                        MediaOption(
                            id = "tt-mp3",
                            label = "Audio MP3",
                            quality = "MP3",
                            format = MediaFormat.MP3,
                            downloadUrl = musicUrl,
                            sizeLabel = "MP3"
                        )
                    )
                }

                if (options.isEmpty()) return@runCatching null

                MediaPreview(
                    sourceUrl = cleanTarget,
                    platform = "TikTok",
                    title = title,
                    thumbnailUrl = cover,
                    durationLabel = durationLabel,
                    options = options
                )
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun normalizeMediaUrl(raw: String, baseHost: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$baseHost$trimmed"
            else -> null
        }
    }

    private fun postForm(siteUrl: String, encodedUrl: String): String? {
        return runCatching {
            val formBody = "url=$encodedUrl"
            val conn = (URL(siteUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                )
                setRequestProperty("Referer", siteUrl)
            }
            try {
                conn.outputStream.use { os ->
                    os.write(formBody.toByteArray(Charsets.UTF_8))
                }
                if (conn.responseCode in 200..299) {
                    conn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun extractDirectMediaUrls(html: String, baseUrl: String = ""): List<String> {
        val unescaped = html
            .replace("&amp;", "&")
            .replace("""\/""", "/")
            .replace("""\u0026""", "&")

        val attrRegex = Regex(
            """(?:href|src|data-url|data-download|data-href|data-video|url)\s*[:=]\s*["'](https?://[^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val rawMediaRegex = Regex(
            """https?://[^\s"'<>()\]+\.(?:mp4|mp3|m4a|webm)(?:\?[^\s"'<>()\]*)?""",
            RegexOption.IGNORE_CASE
        )

        val candidates = LinkedHashSet<String>()
        attrRegex.findAll(unescaped).forEach { candidates.add(it.groupValues[1].trim()) }
        rawMediaRegex.findAll(unescaped).forEach { candidates.add(it.value.trim().trimEnd(',', ';')) }

        return candidates.filter { u ->
            val lower = u.lowercase()
            val hasMediaExt = lower.contains(".mp4") ||
                lower.contains(".mp3") ||
                lower.contains(".m4a") ||
                lower.contains(".webm")
            val isCdnStream = lower.contains("tiktokcdn") ||
                lower.contains("byteoversea") ||
                lower.contains("muscdn") ||
                lower.contains("tikwm.com/video") ||
                lower.contains("snapcdn") ||
                lower.contains("cdninstagram.com") ||
                lower.contains("fbcdn.net") ||
                lower.contains("googlevideo.com")
            (hasMediaExt || isCdnStream) &&
                !lower.startsWith("https://tikdownloader.io") &&
                !lower.startsWith("https://tiktokio.com") &&
                !lower.contains("logo") &&
                !lower.contains("icon") &&
                !lower.contains(".png") &&
                !lower.contains(".jpg") &&
                !lower.contains(".jpeg") &&
                !lower.contains(".webp") &&
                !lower.contains(".js") &&
                !lower.contains(".css") &&
                u != baseUrl
        }.toList()
    }

    private fun extractThumbnail(html: String, baseUrl: String): String? {
        val unescaped = html.replace("&amp;", "&").replace("""\/""", "/")
        val imgRegex = Regex("""<img[^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
        return imgRegex.findAll(unescaped)
            .map { it.groupValues[1] }
            .firstOrNull { u ->
                !u.startsWith(baseUrl, ignoreCase = true) &&
                    !u.contains("logo", ignoreCase = true) &&
                    !u.contains("icon", ignoreCase = true) &&
                    !u.contains("avatar", ignoreCase = true)
            }
    }

    private fun extractTitle(html: String): String? {
        val titleRegex = Regex(
            """<title[^>]*>(.*?)</title>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val raw = titleRegex.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return raw.takeIf {
            it.isNotBlank() &&
                it.length < 100 &&
                !it.contains("tikdownloader", ignoreCase = true) &&
                !it.contains("tiktokio", ignoreCase = true)
        }
    }

    private fun buildOptionsFromLinks(links: List<String>, providerName: String): List<MediaOption> {
        val list = mutableListOf<MediaOption>()

        val audioLinks = links.filter {
            it.contains(".mp3", ignoreCase = true) ||
                it.contains(".m4a", ignoreCase = true) ||
                it.contains("audio", ignoreCase = true)
        }
        val videoLinks = links.filterNot { audioLinks.contains(it) }

        videoLinks.take(2).forEachIndexed { idx, dl ->
            val q = if (idx == 0) "No WM" else "HD"
            val label = if (idx == 0) "No Watermark MP4" else "Video HD MP4"
            list.add(
                MediaOption(
                    id = "tt-mp4-$idx",
                    label = label,
                    quality = q,
                    format = MediaFormat.MP4,
                    downloadUrl = dl,
                    sizeLabel = providerName
                )
            )
        }

        audioLinks.firstOrNull()?.let { audioUrl ->
            list.add(
                MediaOption(
                    id = "tt-mp3-0",
                    label = "Audio MP3",
                    quality = "MP3",
                    format = MediaFormat.MP3,
                    downloadUrl = audioUrl,
                    sizeLabel = providerName
                )
            )
        }

        return list
    }
}

object InstagramResolver {

    private const val MOBILE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 Instagram 312.0.0.21.111 (iPhone14,2; iOS 17_0; en_US; en; scale=3.00; 1170x2532; 548921432)"

    private const val WEB_UA =
        "Mozilla/5.0 (Linux; Android 13; SM-G998B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private const val IG_APP_ID = "936619743392459"

    suspend fun resolve(targetUrl: String): Result<MediaPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTarget = targetUrl.trim()
            val shortcode = extractShortcode(cleanTarget)

            // 1. Try public Instagram embed/info/graphql/page endpoints directly
            if (!shortcode.isNullOrBlank()) {
                val directPreview = resolveViaShortcodeEndpoints(cleanTarget, shortcode)
                if (directPreview != null && directPreview.options.isNotEmpty()) {
                    return@runCatching directPreview
                }
            }

            // 2. Try web scraper providers for Instagram Reels / Posts / IGTV
            val scraperPreview = resolveViaScraperProviders(cleanTarget)
            if (scraperPreview != null && scraperPreview.options.isNotEmpty()) {
                return@runCatching scraperPreview
            }

            error("Tidak dapat menemukan media publik dari tautan Instagram tersebut.")
        }
    }

    fun extractShortcode(rawUrl: String): String? {
        val regexList = listOf(
            Regex("""instagram\.com/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE),
            Regex("""instagram\.com/[A-Za-z0-9_.]+\/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
        )
        for (r in regexList) {
            val match = r.find(rawUrl.trim())?.groupValues?.getOrNull(1)
            if (!match.isNullOrBlank()) return match
        }
        return null
    }

    private fun shortcodeToMediaId(shortcode: String): Long? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        var id = 0L
        for (ch in shortcode) {
            val idx = alphabet.indexOf(ch)
            if (idx < 0) return null
            id = id * 64L + idx.toLong()
        }
        return if (id > 0L) id else null
    }

    private fun resolveViaShortcodeEndpoints(cleanTarget: String, shortcode: String): MediaPreview? {
        val mediaId = shortcodeToMediaId(shortcode)
        val candidateUrls = buildList {
            add("https://www.instagram.com/p/$shortcode/embed/captioned/")
            add("https://www.instagram.com/reel/$shortcode/embed/")
            add("https://www.instagram.com/p/$shortcode/")
            add("https://www.instagram.com/p/$shortcode/?__a=1&__d=dis")
            if (mediaId != null) {
                add("https://i.instagram.com/api/v1/media/$mediaId/info/")
            }
        }

        for (endpoint in candidateUrls) {
            val useMobileApi = endpoint.startsWith("https://i.instagram.com/")
            val parsed = runCatching {
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 12_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", if (useMobileApi) MOBILE_UA else WEB_UA)
                    setRequestProperty("X-IG-App-ID", IG_APP_ID)
                    setRequestProperty("Accept", "text/html,application/json,*/*")
                    setRequestProperty("Accept-Language", "en-US,en;q=0.9,id;q=0.8")
                    setRequestProperty("Referer", "https://www.instagram.com/")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    conn.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull() ?: continue

            val unescaped = parsed
                .replace("&amp;", "&")
                .replace("""\/""", "/")
                .replace("""\u0026""", "&")

            val videos = LinkedHashSet<String>()
            val videoPatterns = listOf(
                Regex("""https?://[^\s"'<>()\]\\]*(?:cdninstagram\.com|fbcdn\.net)[^\s"'<>()\]\\]*\.mp4[^\s"'<>()\]\\]*""", RegexOption.IGNORE_CASE),
                Regex(""""video_url"\s*:\s*"(https?://[^"]+)"""", RegexOption.IGNORE_CASE),
                Regex(""""url"\s*:\s*"(https?://[^"]*(?:cdninstagram\.com|fbcdn\.net)[^"]*\.mp4[^"]*)"""", RegexOption.IGNORE_CASE)
            )
            for (pat in videoPatterns) {
                pat.findAll(unescaped).forEach { m ->
                    val candidate = if (m.groupValues.size > 1 && m.groupValues[1].isNotBlank()) m.groupValues[1] else m.value
                    val cleaned = candidate.trim().trimEnd('\\', '"', '\'', ',', ']')
                    if (cleaned.startsWith("http")) videos.add(cleaned)
                }
            }

            if (videos.isNotEmpty()) {
                val thumb = Regex("""(?:<img[^>]+src=["']|"display_url"\s*:\s*"|"thumbnail_src"\s*:\s*")(https?://[^"']+)""", RegexOption.IGNORE_CASE)
                    .findAll(unescaped)
                    .map { it.groupValues[1] }
                    .firstOrNull { u ->
                        !u.contains("logo", true) &&
                            !u.contains("icon", true) &&
                            !u.contains(".mp4", true)
                    }

                val title = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(unescaped)?.groupValues?.getOrNull(1)?.trim()
                    ?.takeIf { it.isNotBlank() && it.length < 120 && !it.equals("Instagram", true) }
                    ?: "Instagram ($shortcode)"

                val options = videos.take(2).mapIndexed { idx, dlUrl ->
                    MediaOption(
                        id = "ig-mp4-$idx",
                        label = if (idx == 0) "Video HD MP4" else "Video SD MP4",
                        quality = if (idx == 0) "HD" else "SD",
                        format = MediaFormat.MP4,
                        downloadUrl = dlUrl,
                        sizeLabel = "MP4",
                        requestUserAgent = MOBILE_UA,
                        requestReferer = "https://www.instagram.com/"
                    )
                }

                return MediaPreview(
                    sourceUrl = cleanTarget,
                    platform = "Instagram",
                    title = title,
                    thumbnailUrl = thumb,
                    durationLabel = "Instagram",
                    options = options
                )
            }
        }
        return null
    }

    private fun resolveViaScraperProviders(cleanTarget: String): MediaPreview? {
        val encoded = URLEncoder.encode(cleanTarget, "UTF-8")
        val endpoints = listOf(
            "https://snapinsta.app/",
            "https://igram.world/",
            "https://saveig.app/"
        )

        for (site in endpoints) {
            val html = runCatching {
                val body = "url=$encoded"
                val conn = (URL(site).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    setRequestProperty("User-Agent", WEB_UA)
                    setRequestProperty("Referer", site)
                }
                try {
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    if (conn.responseCode in 200..299) {
                        conn.inputStream.bufferedReader().use { it.readText() }
                    } else {
                        null
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull() ?: continue

            val links = TikTokResolver.extractDirectMediaUrls(html, site)
            if (links.isNotEmpty()) {
                val options = links.take(2).mapIndexed { idx, dlUrl ->
                    MediaOption(
                        id = "ig-scr-$idx",
                        label = if (idx == 0) "Video MP4" else "Media MP4",
                        quality = if (idx == 0) "HD" else "SD",
                        format = MediaFormat.MP4,
                        downloadUrl = dlUrl,
                        sizeLabel = "IG",
                        requestUserAgent = MOBILE_UA,
                        requestReferer = "https://www.instagram.com/"
                    )
                }
                return MediaPreview(
                    sourceUrl = cleanTarget,
                    platform = "Instagram",
                    title = "Instagram Media",
                    thumbnailUrl = null,
                    durationLabel = "Instagram",
                    options = options
                )
            }
        }
        return null
    }
}

object YouTubeResolver {

    private data class InnerTubeClient(
        val name: String,
        val version: String,
        val userAgent: String,
        val clientHeaderId: String,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdk: Int? = null,
        val thirdPartyEmbedUrl: String? = null,
        val referer: String? = null,
        val origin: String? = null
    )

    private val innerTubeClients = listOf(
        InnerTubeClient(
            name = "ANDROID_VR",
            version = "1.60.19",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            clientHeaderId = "28",
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "12L",
            androidSdk = 32
        ),
        InnerTubeClient(
            name = "ANDROID_TESTSUITE",
            version = "1.9",
            userAgent = "com.google.android.youtube/1.9 (Linux; U; Android 11) gzip",
            clientHeaderId = "3",
            osName = "Android",
            osVersion = "11",
            androidSdk = 30
        ),
        InnerTubeClient(
            name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            version = "2.0",
            userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
            clientHeaderId = "85",
            thirdPartyEmbedUrl = "https://www.youtube.com/",
            referer = "https://www.youtube.com/",
            origin = "https://www.youtube.com"
        ),
        InnerTubeClient(
            name = "IOS",
            version = "20.10.4",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            clientHeaderId = "5",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.3.2.22D82"
        )
    )

    private data class CandidateStream(
        val url: String,
        val client: InnerTubeClient,
        val sizeLabel: String?
    )

    suspend fun resolve(targetUrl: String, platform: String): Result<MediaPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTarget = targetUrl.trim()
            val normalizedVideoUrl = normalizeYouTubeUrl(cleanTarget)
            val videoId = extractVideoId(normalizedVideoUrl)
            require(!videoId.isNullOrBlank()) {
                "ID video YouTube tidak ditemukan pada tautan tersebut."
            }

            val isMusic = platform == "YouTube Music" || cleanTarget.contains("music.youtube.com", ignoreCase = true)
            val effectivePlatform = if (isMusic) "YouTube Music" else "YouTube"

            val meta = fetchOEmbedMeta(normalizedVideoUrl, videoId)
            var title = meta.first ?: if (isMusic) "YouTube Music Track" else "YouTube Video"
            val thumb = meta.second ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            var durationLabel: String? = null
            var lastReason: String? = null

            val videoBuckets = linkedMapOf<String, MutableList<CandidateStream>>()
            val audioBuckets = linkedMapOf<String, MutableList<CandidateStream>>()

            for (client in innerTubeClients) {
                val res = resolveViaInnerTubeClient(videoId, client)
                if (!res.title.isNullOrBlank() && title.startsWith("YouTube ")) {
                    title = res.title
                }
                if (!res.durationLabel.isNullOrBlank() && durationLabel == null) {
                    durationLabel = res.durationLabel
                }
                if (!res.errorReason.isNullOrBlank()) {
                    lastReason = res.errorReason
                }
                for ((qKey, streams) in res.videoByQuality) {
                    videoBuckets.getOrPut(qKey) { mutableListOf() }.addAll(streams)
                }
                for ((aKey, streams) in res.audioByQuality) {
                    audioBuckets.getOrPut(aKey) { mutableListOf() }.addAll(streams)
                }
                if (videoBuckets.isNotEmpty() && audioBuckets.isNotEmpty()) {
                    break
                }
            }

            var options = buildMergedOptions(videoBuckets, audioBuckets, isMusic)

            if (options.isEmpty()) {
                val fallbackRes = resolveViaPublicInstances(videoId, isMusic)
                if (!fallbackRes.title.isNullOrBlank() && title.startsWith("YouTube ")) {
                    title = fallbackRes.title
                }
                if (!fallbackRes.durationLabel.isNullOrBlank() && durationLabel == null) {
                    durationLabel = fallbackRes.durationLabel
                }
                options = fallbackRes.options
            }

            require(options.isNotEmpty()) {
                val detail = lastReason?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                "Tautan unduhan $effectivePlatform tidak tersedia$detail."
            }

            MediaPreview(
                sourceUrl = cleanTarget,
                platform = effectivePlatform,
                title = title,
                thumbnailUrl = thumb,
                durationLabel = durationLabel ?: if (isMusic) "Audio HQ | MV" else "MP4 | Audio",
                options = options
            )
        }
    }

    private data class YouTubeResolveAttempt(
        val videoByQuality: Map<String, List<CandidateStream>> = emptyMap(),
        val audioByQuality: Map<String, List<CandidateStream>> = emptyMap(),
        val options: List<MediaOption> = emptyList(),
        val title: String? = null,
        val durationLabel: String? = null,
        val errorReason: String? = null
    )

    fun normalizeYouTubeUrl(rawUrl: String): String {
        val id = extractVideoId(rawUrl) ?: return rawUrl
        return "https://www.youtube.com/watch?v=$id"
    }

    fun extractVideoId(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
        val vParam = uri?.getQueryParameter("v")
        if (!vParam.isNullOrBlank() && vParam.length >= 11) {
            return vParam.take(11)
        }
        val patterns = listOf(
            Regex("""youtu\.be/([A-Za-z0-9_-]{11})"""),
            Regex("""youtube\.com/shorts/([A-Za-z0-9_-]{11})"""),
            Regex("""youtube\.com/embed/([A-Za-z0-9_-]{11})"""),
            Regex("""youtube\.com/live/([A-Za-z0-9_-]{11})"""),
            Regex("""[?&]v=([A-Za-z0-9_-]{11})""")
        )
        for (p in patterns) {
            val found = p.find(trimmed)?.groupValues?.getOrNull(1)
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    private fun fetchOEmbedMeta(watchUrl: String, videoId: String): Pair<String?, String?> {
        return runCatching {
            val encoded = URLEncoder.encode(watchUrl, "UTF-8")
            val oembedUrl = "https://www.youtube.com/oembed?url=$encoded&format=json"
            val conn = (URL(oembedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val title = json.optString("title").trim().takeIf { it.isNotBlank() }
                    val thumb = json.optString("thumbnail_url").trim().takeIf { it.isNotBlank() }
                        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                    title to thumb
                } else {
                    null to "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(null to "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")
    }

    private fun resolveViaInnerTubeClient(
        videoId: String,
        client: InnerTubeClient
    ): YouTubeResolveAttempt {
        return runCatching {
            val apiUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
            val clientObj = JSONObject().apply {
                put("clientName", client.name)
                put("clientVersion", client.version)
                put("hl", "id")
                put("gl", "ID")
                client.deviceMake?.let { put("deviceMake", it) }
                client.deviceModel?.let { put("deviceModel", it) }
                client.osName?.let { put("osName", it) }
                client.osVersion?.let { put("osVersion", it) }
                client.androidSdk?.let { put("androidSdkVersion", it) }
            }
            val contextObj = JSONObject().apply {
                put("client", clientObj)
                if (!client.thirdPartyEmbedUrl.isNullOrBlank()) {
                    put("thirdParty", JSONObject().put("embedUrl", client.thirdPartyEmbedUrl))
                }
            }
            val reqJson = JSONObject().apply {
                put("videoId", videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                put("context", contextObj)
            }.toString()

            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12_000
                readTimeout = 18_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", client.userAgent)
                setRequestProperty("X-YouTube-Client-Name", client.clientHeaderId)
                setRequestProperty("X-YouTube-Client-Version", client.version)
                client.referer?.let { setRequestProperty("Referer", it) }
                client.origin?.let { setRequestProperty("Origin", it) }
            }
            try {
                conn.outputStream.use { it.write(reqJson.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) {
                    return@runCatching YouTubeResolveAttempt(errorReason = "HTTP ${conn.responseCode}")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)

                val playability = root.optJSONObject("playabilityStatus")
                val status = playability?.optString("status").orEmpty()
                val reason = playability?.optString("reason").orEmpty()

                val videoDetails = root.optJSONObject("videoDetails")
                val detailTitle = videoDetails?.optString("title")?.trim()?.takeIf { it.isNotBlank() }
                val lenSec = videoDetails?.optString("lengthSeconds")?.toIntOrNull() ?: 0
                val durStr = if (lenSec > 0) {
                    val m = lenSec / 60
                    val s = lenSec % 60
                    String.format("%d:%02d", m, s)
                } else {
                    null
                }

                val streamingData = root.optJSONObject("streamingData")
                    ?: return@runCatching YouTubeResolveAttempt(
                        title = detailTitle,
                        durationLabel = durStr,
                        errorReason = reason.ifBlank { status.ifBlank { "streamingData kosong" } }
                    )

                val videoMap = linkedMapOf<String, MutableList<CandidateStream>>()
                val audioMap = linkedMapOf<String, MutableList<CandidateStream>>()

                val formats = streamingData.optJSONArray("formats")
                if (formats != null) {
                    for (i in 0 until formats.length()) {
                        val f = formats.optJSONObject(i) ?: continue
                        val url = f.optString("url").trim()
                        val mime = f.optString("mimeType").lowercase()
                        if (url.startsWith("http") && mime.contains("video/mp4")) {
                            val qLabel = f.optString("qualityLabel").ifBlank { "${f.optInt("height", 360)}p" }
                            val contentLen = f.optString("contentLength").toLongOrNull()
                            val sizeMb = contentLen?.let { String.format("%.1f MB", it / (1024.0 * 1024.0)) }
                            videoMap.getOrPut(qLabel) { mutableListOf() }.add(
                                CandidateStream(url = url, client = client, sizeLabel = sizeMb ?: "MP4")
                            )
                        }
                    }
                }

                val adaptive = streamingData.optJSONArray("adaptiveFormats")
                if (adaptive != null) {
                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.optJSONObject(i) ?: continue
                        val url = f.optString("url").trim()
                        val mime = f.optString("mimeType").lowercase()
                        if (url.startsWith("http") && (mime.contains("audio/mp4") || mime.startsWith("audio/"))) {
                            val isM4a = mime.contains("audio/mp4") || url.contains("mime=audio%2Fmp4", ignoreCase = true)
                            val bitrateKbps = (f.optInt("bitrate", 128_000) / 1000).coerceAtLeast(64)
                            val aKey = "${bitrateKbps}kbps"
                            val contentLen = f.optString("contentLength").toLongOrNull()
                            val sizeMb = contentLen?.let { String.format("%.1f MB", it / (1024.0 * 1024.0)) }
                            audioMap.getOrPut(aKey) { mutableListOf() }.add(
                                CandidateStream(
                                    url = url,
                                    client = client,
                                    sizeLabel = sizeMb ?: if (isM4a) "M4A" else "Audio"
                                )
                            )
                        }
                    }
                }

                YouTubeResolveAttempt(
                    videoByQuality = videoMap,
                    audioByQuality = audioMap,
                    title = detailTitle,
                    durationLabel = durStr,
                    errorReason = reason.ifBlank { status }
                )
            } finally {
                conn.disconnect()
            }
        }.getOrElse { err ->
            YouTubeResolveAttempt(errorReason = err.message)
        }
    }

    private fun buildMergedOptions(
        videoBuckets: Map<String, List<CandidateStream>>,
        audioBuckets: Map<String, List<CandidateStream>>,
        isMusic: Boolean
    ): List<MediaOption> {
        val sortedVideoKeys = videoBuckets.keys.sortedByDescending {
            it.filter(Char::isDigit).toIntOrNull() ?: 0
        }
        val videoOptions = sortedVideoKeys.mapIndexedNotNull { idx, qKey ->
            val streams = videoBuckets[qKey].orEmpty()
            val primary = streams.firstOrNull() ?: return@mapIndexedNotNull null
            MediaOption(
                id = "yt-mp4-$qKey-$idx",
                label = "$qKey MP4",
                quality = qKey,
                format = MediaFormat.MP4,
                downloadUrl = primary.url,
                sizeLabel = primary.sizeLabel,
                requestUserAgent = primary.client.userAgent,
                requestReferer = primary.client.referer,
                requestOrigin = primary.client.origin,
                requestClientHeaderId = primary.client.clientHeaderId,
                requestClientVersion = primary.client.version,
                fallbackUrls = streams.drop(1).map { it.url }
            )
        }

        val sortedAudioKeys = audioBuckets.keys.sortedByDescending {
            it.filter(Char::isDigit).toIntOrNull() ?: 0
        }
        val audioOptions = sortedAudioKeys.take(if (isMusic) 3 else 2).mapIndexedNotNull { idx, aKey ->
            val streams = audioBuckets[aKey].orEmpty()
            val primary = streams.firstOrNull() ?: return@mapIndexedNotNull null
            MediaOption(
                id = "yt-aud-$aKey-$idx",
                label = if (isMusic) "Audio HQ ($aKey)" else "Audio ($aKey)",
                quality = aKey,
                format = MediaFormat.MP3,
                downloadUrl = primary.url,
                sizeLabel = primary.sizeLabel,
                requestUserAgent = primary.client.userAgent,
                requestReferer = primary.client.referer,
                requestOrigin = primary.client.origin,
                requestClientHeaderId = primary.client.clientHeaderId,
                requestClientVersion = primary.client.version,
                fallbackUrls = streams.drop(1).map { it.url }
            )
        }

        return if (isMusic) {
            audioOptions + videoOptions.take(2)
        } else {
            videoOptions + audioOptions
        }
    }

    private fun resolveViaPublicInstances(videoId: String, isMusic: Boolean): YouTubeResolveAttempt {
        val pipedApis = listOf(
            "https://pipedapi.kavin.rocks/streams/$videoId",
            "https://pipedapi.tokhmi.xyz/streams/$videoId",
            "https://api.piped.private.coffee/streams/$videoId"
        )
        for (api in pipedApis) {
            val attempt = runCatching {
                val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 12_000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val title = json.optString("title").trim().takeIf { it.isNotBlank() }
                    val durSec = json.optInt("duration", 0)
                    val durStr = if (durSec > 0) String.format("%d:%02d", durSec / 60, durSec % 60) else null

                    val videos = mutableListOf<MediaOption>()
                    val audios = mutableListOf<MediaOption>()

                    val vArr = json.optJSONArray("videoStreams")
                    if (vArr != null) {
                        for (i in 0 until vArr.length()) {
                            val v = vArr.optJSONObject(i) ?: continue
                            val url = v.optString("url").trim()
                            val videoOnly = v.optBoolean("videoOnly", true)
                            val mime = v.optString("mimeType").lowercase()
                            if (url.startsWith("http") && !videoOnly && mime.contains("mp4")) {
                                val q = v.optString("quality").ifBlank { "720p" }
                                videos.add(
                                    MediaOption(
                                        id = "piped-v-$q-$i",
                                        label = "$q MP4",
                                        quality = q,
                                        format = MediaFormat.MP4,
                                        downloadUrl = url,
                                        sizeLabel = "MP4",
                                        requestUserAgent = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                                    )
                                )
                            }
                        }
                    }

                    val aArr = json.optJSONArray("audioStreams")
                    if (aArr != null) {
                        for (i in 0 until aArr.length()) {
                            val a = aArr.optJSONObject(i) ?: continue
                            val url = a.optString("url").trim()
                            if (url.startsWith("http")) {
                                val bitrateKbps = (a.optInt("bitrate", 128_000) / 1000).coerceAtLeast(64)
                                audios.add(
                                    MediaOption(
                                        id = "piped-a-$bitrateKbps-$i",
                                        label = "Audio (${bitrateKbps}kbps)",
                                        quality = "${bitrateKbps}kbps",
                                        format = MediaFormat.MP3,
                                        downloadUrl = url,
                                        sizeLabel = "Audio",
                                        requestUserAgent = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                                    )
                                )
                            }
                        }
                    }

                    val bestV = videos.distinctBy { it.quality }
                    val bestA = audios.sortedByDescending { it.quality.filter(Char::isDigit).toIntOrNull() ?: 0 }.take(2)
                    val opts = if (isMusic) bestA + bestV.take(1) else bestV + bestA.take(1)
                    if (opts.isEmpty()) return@runCatching null
                    YouTubeResolveAttempt(options = opts, title = title, durationLabel = durStr)
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()

            if (attempt != null && attempt.options.isNotEmpty()) {
                return attempt
            }
        }
        return YouTubeResolveAttempt()
    }
}

object SoftRunStorage {
    fun saveToPicturesSoftRun(
        context: Context,
        inputStream: InputStream,
        fileName: String,
        format: MediaFormat,
        onBytes: (Long) -> Unit
    ): Uri? {
        val resolver = context.contentResolver
        val safeName = fileName
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .trim()
            .ifEmpty { "softrun_${System.currentTimeMillis()}" } + ".${format.ext}"

        val collection = when (format) {
            MediaFormat.MP4 -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            MediaFormat.MP3 -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val mimeType = when (format) {
            MediaFormat.MP4 -> "video/mp4"
            MediaFormat.MP3 -> "audio/mpeg"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SoftRun")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(collection, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                val buf = ByteArray(8 * 1024)
                var total = 0L
                while (true) {
                    val read = inputStream.read(buf)
                    if (read == -1) break
                    out.write(buf, 0, read)
                    total += read
                    onBytes(total)
                }
                out.flush()
            }
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}

class SoftRunController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val resolverEndpoint = "https://YOUR_RESOLVER_ENDPOINT/api/resolve"

    var isLoading by mutableStateOf(false)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var preview by mutableStateOf<MediaPreview?>(null)
        private set

    var selectedOption by mutableStateOf<MediaOption?>(null)
        private set

    var isDownloading by mutableStateOf(false)
        private set

    var downloadProgress by mutableStateOf(0)
        private set

    var statusText by mutableStateOf<String?>(null)
        private set

    val savedItems = mutableStateListOf<SavedMediaItem>()

    fun processLink(rawUrl: String, platform: String) {
        val cleanUrl = rawUrl.trim()
        errorMessage = null
        statusText = null
        preview = null
        selectedOption = null
        downloadProgress = 0

        if (!cleanUrl.startsWith("https://") || platform.isBlank()) {
            errorMessage = "Tautan belum dikenali atau formatnya tidak valid."
            return
        }

        isLoading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                when (platform) {
                    "TikTok" -> return@withContext TikTokResolver.resolve(cleanUrl)
                    "Instagram" -> return@withContext InstagramResolver.resolve(cleanUrl)
                    "YouTube", "YouTube Music" -> return@withContext YouTubeResolver.resolve(cleanUrl, platform)
                }
                runCatching {
                    val encoded = URLEncoder.encode(cleanUrl, "UTF-8")
                    val target = "$resolverEndpoint?url=$encoded&platform=${URLEncoder.encode(platform, "UTF-8")}"
                    val conn = (URL(target).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 15_000
                        readTimeout = 20_000
                        setRequestProperty("User-Agent", "SoftRun-Android/1.0")
                    }
                    try {
                        if (conn.responseCode !in 200..299) {
                            error("Server merespons HTTP ${conn.responseCode}")
                        }
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        val json = JSONObject(body)
                        val title = json.optString("title").ifBlank { "$platform Media" }
                        val thumb = json.optString("thumbnail").takeIf { it.isNotBlank() }
                        val duration = json.optString("duration").takeIf { it.isNotBlank() }
                        val options = SoftRunDetector.defaultOptions(platform, cleanUrl, json)
                        require(options.isNotEmpty()) { "Opsi media tidak tersedia." }

                        MediaPreview(
                            sourceUrl = cleanUrl,
                            platform = platform,
                            title = title,
                            thumbnailUrl = thumb,
                            durationLabel = duration,
                            options = options
                        )
                    } finally {
                        conn.disconnect()
                    }
                }
            }

            result.onSuccess { p ->
                preview = p
                selectedOption = p.options.firstOrNull()
            }.onFailure { err ->
                errorMessage = err.message ?: "Gagal memuat preview link."
            }
            isLoading = false
        }
    }

    fun selectOption(option: MediaOption) {
        selectedOption = option
        statusText = null
    }

    fun downloadSelected() {
        val currentPreview = preview ?: return
        val option = selectedOption ?: return
        if (isDownloading) return

        isDownloading = true
        downloadProgress = 0
        statusText = "Mengunduh ${option.label}..."

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val urlsToTry = (listOf(option.downloadUrl.trim()) + option.fallbackUrls.map { it.trim() })
                        .filter { it.startsWith("https://") || it.startsWith("http://") }
                        .distinct()
                    require(urlsToTry.isNotEmpty()) { "URL unduhan tidak valid." }

                    var lastError: Throwable? = null
                    var savedUri: String? = null
                    for (candidateUrl in urlsToTry) {
                        try {
                            savedUri = downloadMediaFromUrl(
                                targetUrl = candidateUrl,
                                referer = option.requestReferer ?: currentPreview.sourceUrl,
                                origin = option.requestOrigin,
                                fileName = "${currentPreview.title}_${option.quality}",
                                format = option.format,
                                customUserAgent = option.requestUserAgent,
                                clientHeaderId = option.requestClientHeaderId,
                                clientVersion = option.requestClientVersion,
                                allowHtmlFallback = true
                            )
                            break
                        } catch (ex: Exception) {
                            lastError = ex
                        }
                    }
                    savedUri ?: throw (lastError ?: IllegalStateException("Unduhan gagal."))
                }
            }

            result.onSuccess { uriStr ->
                downloadProgress = 100
                statusText = "Tersimpan di Pictures/SoftRun"
                savedItems.add(
                    0,
                    SavedMediaItem(
                        title = currentPreview.title,
                        sourceUrl = currentPreview.sourceUrl,
                        platform = currentPreview.platform,
                        format = option.format,
                        quality = option.quality,
                        uriString = uriStr
                    )
                )
            }.onFailure { err ->
                downloadProgress = 0
                statusText = err.message ?: "Unduhan gagal."
            }
            isDownloading = false
        }
    }

    private fun downloadMediaFromUrl(
        targetUrl: String,
        referer: String,
        origin: String? = null,
        fileName: String,
        format: MediaFormat,
        customUserAgent: String? = null,
        clientHeaderId: String? = null,
        clientVersion: String? = null,
        allowHtmlFallback: Boolean
    ): String {
        val isGoogleVideo = targetUrl.contains("googlevideo.com", ignoreCase = true)
        val effectiveUa = customUserAgent?.takeIf { it.isNotBlank() }
            ?: if (isGoogleVideo) {
                "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
            } else {
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
            }

        val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", effectiveUa)
            if (isGoogleVideo) {
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
                clientHeaderId?.let { setRequestProperty("X-YouTube-Client-Name", it) }
                clientVersion?.let { setRequestProperty("X-YouTube-Client-Version", it) }
                origin?.let { setRequestProperty("Origin", it) }
                referer.takeIf { it.startsWith("https://www.youtube.com") }?.let {
                    setRequestProperty("Referer", it)
                }
            } else {
                setRequestProperty("Referer", referer)
            }
        }
        try {
            if (conn.responseCode !in 200..299) {
                error("Gagal mengunduh (HTTP ${conn.responseCode})")
            }

            val contentType = (conn.contentType ?: "").lowercase()
            if (contentType.startsWith("text/html") && allowHtmlFallback) {
                val htmlBody = conn.inputStream.bufferedReader().use { it.readText() }
                val directLinks = TikTokResolver.extractDirectMediaUrls(htmlBody, targetUrl)
                val nextUrl = if (format == MediaFormat.MP3) {
                    directLinks.firstOrNull { it.contains(".mp3", true) || it.contains(".m4a", true) }
                        ?: directLinks.firstOrNull()
                } else {
                    directLinks.firstOrNull { !it.contains(".mp3", true) && !it.contains(".m4a", true) }
                        ?: directLinks.firstOrNull()
                }
                require(!nextUrl.isNullOrBlank()) {
                    "Respons bukan file media (${contentType.ifBlank { "text/html" }})."
                }
                return downloadMediaFromUrl(
                    targetUrl = nextUrl,
                    referer = targetUrl,
                    fileName = fileName,
                    format = format,
                    customUserAgent = effectiveUa,
                    allowHtmlFallback = false
                )
            }

            val isNonMedia = contentType.startsWith("text/html") ||
                contentType.startsWith("text/plain") ||
                contentType.startsWith("application/json")
            require(!isNonMedia) {
                "Respons bukan file media (${contentType.ifBlank { "unknown" }})."
            }

            val totalLen = conn.contentLengthLong
            var writtenBytes = 0L

            val uri = conn.inputStream.use { input ->
                SoftRunStorage.saveToPicturesSoftRun(
                    context = context,
                    inputStream = input,
                    fileName = fileName,
                    format = format
                ) { bytes ->
                    writtenBytes = bytes
                    if (totalLen > 0) {
                        val pct = ((bytes * 100) / totalLen).toInt().coerceIn(0, 100)
                        scope.launch(Dispatchers.Main) {
                            downloadProgress = pct
                        }
                    }
                }
            } ?: error("Gagal menyimpan file ke Pictures/SoftRun")

            if (writtenBytes < 10_240L) {
                context.contentResolver.delete(uri, null, null)
                error("File terlalu kecil ($writtenBytes byte), bukan file media valid.")
            }

            return uri.toString()
        } finally {
            conn.disconnect()
        }
    }

    suspend fun loadBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            URL(url).openStream().use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
}
