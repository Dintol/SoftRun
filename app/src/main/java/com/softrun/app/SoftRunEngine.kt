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
            host.contains("music.youtube.com") -> "YouTube Music"
            host.contains("youtube.com") || host.contains("youtu.be") -> "YouTube"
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
            val encoded = URLEncoder.encode(targetUrl.trim(), "UTF-8")

            val candidates = listOf(
                "https://tikdownloader.io/" to "tikdownloader.io",
                "https://tiktokio.com/" to "tiktokio.com"
            )

            var extractedLinks = emptyList<String>()
            var thumbnail: String? = null
            var title = "TikTok Media"
            var usedProvider = "tikdownloader.io"

            for ((baseUrl, providerName) in candidates) {
                val html = postFormOrGet(baseUrl, encoded) ?: continue
                val links = extractDownloadUrls(html)
                if (links.isNotEmpty()) {
                    extractedLinks = links
                    thumbnail = extractThumbnail(html)
                    title = extractTitle(html) ?: "TikTok ($providerName)"
                    usedProvider = providerName
                    break
                }
            }

            val options = if (extractedLinks.isNotEmpty()) {
                buildOptionsFromLinks(extractedLinks, usedProvider)
            } else {
                listOf(
                    MediaOption(
                        id = "tt-nowm-1",
                        label = "No Watermark MP4",
                        quality = "HD",
                        format = MediaFormat.MP4,
                        downloadUrl = "$targetUrl#nowm",
                        sizeLabel = usedProvider
                    ),
                    MediaOption(
                        id = "tt-mp4-2",
                        label = "Video MP4",
                        quality = "SD",
                        format = MediaFormat.MP4,
                        downloadUrl = "$targetUrl#mp4",
                        sizeLabel = usedProvider
                    ),
                    MediaOption(
                        id = "tt-mp3-3",
                        label = "Audio MP3",
                        quality = "MP3",
                        format = MediaFormat.MP3,
                        downloadUrl = "$targetUrl#mp3",
                        sizeLabel = usedProvider
                    )
                )
            }

            MediaPreview(
                sourceUrl = targetUrl.trim(),
                platform = "TikTok",
                title = title,
                thumbnailUrl = thumbnail,
                durationLabel = usedProvider,
                options = options
            )
        }
    }

    private fun postFormOrGet(siteUrl: String, encodedUrl: String): String? {
        return runCatching {
            val formBody = "url=$encodedUrl"
            val conn = (URL(siteUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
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

    private fun extractDownloadUrls(html: String): List<String> {
        val regex = Regex("""https?://[^\s"'<>)]+\.(?:mp4|mp3)(?:\?[^\s"'<>)]*)?""", RegexOption.IGNORE_CASE)
        return regex.findAll(html)
            .map { it.value.replace("&amp;", "&") }
            .distinct()
            .toList()
    }

    private fun extractThumbnail(html: String): String? {
        val imgRegex = Regex("""<img[^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
        return imgRegex.findAll(html)
            .map { it.groupValues[1].replace("&amp;", "&") }
            .firstOrNull { u ->
                !u.contains("logo", ignoreCase = true) &&
                    !u.contains("icon", ignoreCase = true)
            }
    }

    private fun extractTitle(html: String): String? {
        val titleRegex = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val raw = titleRegex.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return raw.takeIf { it.isNotBlank() && it.length < 100 }
    }

    private fun buildOptionsFromLinks(links: List<String>, providerName: String): List<MediaOption> {
        val list = mutableListOf<MediaOption>()
        val mp4Links = links.filter { it.contains(".mp4", ignoreCase = true) }
        val mp3Links = links.filter { it.contains(".mp3", ignoreCase = true) }

        mp4Links.take(2).forEachIndexed { idx, dl ->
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

        mp3Links.firstOrNull()?.let { audioUrl ->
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
    // Ganti dengan endpoint API/resolver milikmu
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
                if (platform == "TikTok") {
                    val ttRes = TikTokResolver.resolve(cleanUrl)
                    if (ttRes.isSuccess) return@withContext ttRes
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
                    val conn = (URL(option.downloadUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        setRequestProperty("User-Agent", "Mozilla/5.0")
                    }
                    try {
                        if (conn.responseCode !in 200..299) {
                            error("Gagal mengunduh (HTTP ${conn.responseCode})")
                        }
                        val totalLen = conn.contentLengthLong
                        conn.inputStream.use { input ->
                            val uri = SoftRunStorage.saveToPicturesSoftRun(
                                context = context,
                                inputStream = input,
                                fileName = "${currentPreview.title}_${option.quality}",
                                format = option.format
                            ) { bytes ->
                                if (totalLen > 0) {
                                    val pct = ((bytes * 100) / totalLen).toInt().coerceIn(0, 100)
                                    scope.launch(Dispatchers.Main) {
                                        downloadProgress = pct
                                    }
                                }
                            } ?: error("Gagal menyimpan file ke Pictures/SoftRun")

                            uri.toString()
                        }
                    } finally {
                        conn.disconnect()
                    }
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
                statusText = err.message ?: "Unduhan gagal."
            }
            isDownloading = false
        }
    }

    suspend fun loadBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            URL(url).openStream().use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
}
