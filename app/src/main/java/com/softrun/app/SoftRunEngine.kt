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
    val sizeLabel: String? = null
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
            host.contains("instagram.com") -> "Instagram"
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
                MediaOption("ig-hd", "Video / Reel MP4", "HD", MediaFormat.MP4, url),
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
            .replace("\\/", "/")
            .replace("\\u0026", "&")

        val attrRegex = Regex(
            """(?:href|src|data-url|data-download|data-href|data-video|url)\s*[:=]\s*["'](https?://[^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val rawMediaRegex = Regex(
            """https?://[^\s"'<>()\\]+\.(?:mp4|mp3|m4a|webm)(?:\?[^\s"'<>()\\]*)?""",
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
        val unescaped = html.replace("&amp;", "&").replace("\\/", "/")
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

object YouTubeResolver {

    suspend fun resolve(targetUrl: String, platform: String): Result<MediaPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTarget = targetUrl.trim()
            val normalizedVideoUrl = normalizeYouTubeUrl(cleanTarget)
            val videoId = extractVideoId(normalizedVideoUrl)
            val isMusic = platform == "YouTube Music" || cleanTarget.contains("music.youtube.com", ignoreCase = true)
            val effectivePlatform = if (isMusic) "YouTube Music" else "YouTube"

            val meta = fetchOEmbedMeta(normalizedVideoUrl, videoId)
            val title = meta.first ?: if (isMusic) "YouTube Music Track" else "YouTube Video"
            val thumb = meta.second ?: videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

            // 1. Coba provider Ytmp3.gg (media.ytmp3.gg) & Ytmp3.gl (ytmp3.gl) sesuai daftar provider
            val providerOptions = resolveViaYtmp3Providers(normalizedVideoUrl, videoId, isMusic)

            // 2. Fallback ke InnerTube Android player client untuk mengambil direct stream URL (MP4 / Audio)
            val options = if (providerOptions.isNotEmpty()) {
                providerOptions
            } else if (!videoId.isNullOrBlank()) {
                resolveViaInnerTube(videoId, isMusic)
            } else {
                emptyList()
            }

            require(options.isNotEmpty()) {
                "Tautan unduhan ${effectivePlatform} tidak tersedia atau video dibatasi."
            }

            MediaPreview(
                sourceUrl = cleanTarget,
                platform = effectivePlatform,
                title = title,
                thumbnailUrl = thumb,
                durationLabel = if (isMusic) "ytmp3.gg | Audio/MV" else "ytmp3.gg | MP4/MP3",
                options = options
            )
        }
    }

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

    private fun fetchOEmbedMeta(watchUrl: String, videoId: String?): Pair<String?, String?> {
        return runCatching {
            val encoded = URLEncoder.encode(watchUrl, "UTF-8")
            val oembedUrl = "https://www.youtube.com/oembed?url=$encoded&format=json"
            val conn = (URL(oembedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val title = json.optString("title").trim().takeIf { it.isNotBlank() }
                    val thumb = json.optString("thumbnail_url").trim().takeIf { it.isNotBlank() }
                        ?: videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
                    title to thumb
                } else {
                    null to videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(null to videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" })
    }

    private fun resolveViaYtmp3Providers(
        watchUrl: String,
        videoId: String?,
        isMusic: Boolean
    ): List<MediaOption> {
        val encoded = URLEncoder.encode(watchUrl, "UTF-8")
        val endpoints = listOf(
            "https://media.ytmp3.gg/api/convert" to "ytmp3.gg",
            "https://ytmp3.gl/api/convert" to "ytmp3.gl"
        )

        val collected = mutableListOf<MediaOption>()

        for ((endpoint, providerName) in endpoints) {
            val foundForProvider = runCatching {
                val list = mutableListOf<MediaOption>()
                val formats = if (isMusic) listOf("mp3", "mp4") else listOf("mp4", "mp3")
                for (fmtStr in formats) {
                    val payload = JSONObject().apply {
                        put("url", watchUrl)
                        if (!videoId.isNullOrBlank()) put("id", videoId)
                        put("format", fmtStr)
                    }.toString()

                    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        instanceFollowRedirects = true
                        connectTimeout = 12_000
                        readTimeout = 18_000
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Accept", "application/json, text/plain, */*")
                        setRequestProperty(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                        )
                        setRequestProperty("Referer", "https://$providerName/")
                    }
                    try {
                        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                        if (conn.responseCode in 200..299) {
                            val resp = conn.inputStream.bufferedReader().use { it.readText() }
                            val direct = extractDownloadFromProviderResponse(resp, "https://$providerName")
                            if (!direct.isNullOrBlank()) {
                                val isAudio = fmtStr == "mp3"
                                list.add(
                                    MediaOption(
                                        id = "yt-$providerName-$fmtStr",
                                        label = if (isAudio) "Audio MP3" else "Video MP4",
                                        quality = if (isAudio) "MP3" else "720p",
                                        format = if (isAudio) MediaFormat.MP3 else MediaFormat.MP4,
                                        downloadUrl = direct,
                                        sizeLabel = providerName
                                    )
                                )
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
                list
            }.getOrDefault(emptyList())

            if (foundForProvider.isNotEmpty()) {
                collected.addAll(foundForProvider)
                break
            }
        }

        return if (isMusic) {
            collected.sortedBy { if (it.format == MediaFormat.MP3) 0 else 1 }
        } else {
            collected
        }
    }

    private fun extractDownloadFromProviderResponse(body: String, baseHost: String): String? {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            val json = runCatching { JSONObject(trimmed) }.getOrNull()
            if (json != null) {
                val keys = listOf("url", "downloadUrl", "download_url", "link", "file", "dlink")
                for (k in keys) {
                    val v = json.optString(k).trim()
                    if (v.startsWith("http://") || v.startsWith("https://")) return v
                    if (v.startsWith("/")) return "$baseHost$v"
                }
                val dataObj = json.optJSONObject("data")
                if (dataObj != null) {
                    for (k in keys) {
                        val v = dataObj.optString(k).trim()
                        if (v.startsWith("http://") || v.startsWith("https://")) return v
                    }
                }
            }
        }
        return TikTokResolver.extractDirectMediaUrls(trimmed, baseHost).firstOrNull()
    }

    private fun resolveViaInnerTube(videoId: String, isMusic: Boolean): List<MediaOption> {
        return runCatching {
            val apiUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
            val reqJson = JSONObject().apply {
                put("videoId", videoId)
                put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "ANDROID")
                            put("clientVersion", "19.09.37")
                            put("androidSdkVersion", 30)
                            put("hl", "id")
                            put("gl", "ID")
                        }
                    )
                )
            }.toString()

            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip")
            }
            try {
                conn.outputStream.use { it.write(reqJson.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) return@runCatching emptyList()
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val streamingData = root.optJSONObject("streamingData") ?: return@runCatching emptyList()

                val videoOptions = mutableListOf<MediaOption>()
                val audioOptions = mutableListOf<MediaOption>()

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
                            videoOptions.add(
                                MediaOption(
                                    id = "yt-mp4-$qLabel-$i",
                                    label = "$qLabel MP4",
                                    quality = qLabel,
                                    format = MediaFormat.MP4,
                                    downloadUrl = url,
                                    sizeLabel = sizeMb ?: "MP4"
                                )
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
                        if (url.startsWith("http") && mime.startsWith("audio/")) {
                            val bitrateKbps = (f.optInt("bitrate", 128_000) / 1000).coerceAtLeast(64)
                            val contentLen = f.optString("contentLength").toLongOrNull()
                            val sizeMb = contentLen?.let { String.format("%.1f MB", it / (1024.0 * 1024.0)) }
                            audioOptions.add(
                                MediaOption(
                                    id = "yt-aud-$bitrateKbps-$i",
                                    label = if (isMusic) "Audio HQ (${bitrateKbps}kbps)" else "Audio MP3 (${bitrateKbps}kbps)",
                                    quality = "${bitrateKbps}kbps",
                                    format = MediaFormat.MP3,
                                    downloadUrl = url,
                                    sizeLabel = sizeMb ?: "Audio"
                                )
                            )
                        }
                    }
                }

                val distinctVideos = videoOptions.distinctBy { it.quality }.sortedByDescending {
                    it.quality.filter(Char::isDigit).toIntOrNull() ?: 0
                }
                val bestAudios = audioOptions.sortedByDescending {
                    it.quality.filter(Char::isDigit).toIntOrNull() ?: 0
                }.take(if (isMusic) 2 else 1)

                if (isMusic) {
                    bestAudios + distinctVideos.take(2)
                } else {
                    distinctVideos + bestAudios
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(emptyList())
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
                    val cleanDlUrl = option.downloadUrl.trim()
                    require(cleanDlUrl.startsWith("https://") || cleanDlUrl.startsWith("http://")) {
                        "URL unduhan tidak valid."
                    }

                    downloadMediaFromUrl(
                        targetUrl = cleanDlUrl,
                        referer = currentPreview.sourceUrl,
                        fileName = "${currentPreview.title}_${option.quality}",
                        format = option.format,
                        allowHtmlFallback = true
                    )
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
        fileName: String,
        format: MediaFormat,
        allowHtmlFallback: Boolean
    ): String {
        val isGoogleVideo = targetUrl.contains("googlevideo.com", ignoreCase = true)
        val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty(
                "User-Agent",
                if (isGoogleVideo) {
                    "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip"
                } else {
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                }
            )
            if (!isGoogleVideo) {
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
