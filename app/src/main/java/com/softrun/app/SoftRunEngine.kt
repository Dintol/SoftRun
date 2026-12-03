package com.softrun.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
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
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MediaFormat(val ext: String) {
    MP4("mp4"),
    MP3("mp3"),
    PHOTO("jpg")
}

enum class TikTokServer(
    val id: Int,
    val label: String,
    val providerName: String,
    val baseUrl: String,
    val description: String
) {
    SERVER_1(
        id = 1,
        label = "SERVER 1",
        providerName = "tiktokio.com",
        baseUrl = "https://tiktokio.com/",
        description = "Server 1: TikTokIO (Video HD · MP3 · Slide Foto)"
    ),
    SERVER_2(
        id = 2,
        label = "SERVER 2",
        providerName = "tikdownloader.io",
        baseUrl = "https://tikdownloader.io/",
        description = "Server 2: TikDownloader (Full HD 1080p · MP3 · Slide Foto)"
    )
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
    val uriString: String,
    val dateAddedMillis: Long = System.currentTimeMillis(),
    val sizeBytes: Long = 0L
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
        return if (
            host.contains("tiktok.com") ||
            lower.contains("tiktok.com/") ||
            lower.contains("vt.tiktok.com") ||
            lower.contains("vm.tiktok.com")
        ) {
            "TikTok"
        } else {
            ""
        }
    }
}

object TikTokResolver {

    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 13; SM-G998B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    suspend fun resolve(
        targetUrl: String,
        server: TikTokServer = TikTokServer.SERVER_2
    ): Result<MediaPreview> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTarget = targetUrl.trim()
            val encoded = URLEncoder.encode(cleanTarget, "UTF-8")

            val serverOrder = if (server == TikTokServer.SERVER_1) {
                listOf(TikTokServer.SERVER_1, TikTokServer.SERVER_2)
            } else {
                listOf(TikTokServer.SERVER_2, TikTokServer.SERVER_1)
            }

            for (srv in serverOrder) {
                val html = postToServer(srv, encoded) ?: continue
                val links = extractDirectMediaUrls(html, srv.baseUrl)
                if (links.isNotEmpty()) {
                    val options = buildOptionsFromLinks(links, srv)
                    if (options.isNotEmpty()) {
                        val thumb = extractThumbnail(html, srv.baseUrl)
                            ?: options.firstOrNull { it.format == MediaFormat.PHOTO }?.downloadUrl
                        val title = extractTitle(html) ?: "TikTok (${srv.label})"
                        return@runCatching MediaPreview(
                            sourceUrl = cleanTarget,
                            platform = "TikTok",
                            title = title,
                            thumbnailUrl = thumb,
                            durationLabel = srv.providerName,
                            options = options
                        )
                    }
                }
            }

            val tikwmPreview = resolveViaTikWmFallback(cleanTarget, encoded)
            if (tikwmPreview != null && tikwmPreview.options.isNotEmpty()) {
                return@runCatching tikwmPreview
            }

            error("Gagal mengambil media TikTok dari ${server.providerName}.")
        }
    }

    private fun postToServer(server: TikTokServer, encodedUrl: String): String? {
        return runCatching {
            val pageConn = (URL(server.baseUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", MOBILE_UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*")
            }
            val pageHtml = try {
                if (pageConn.responseCode in 200..299) {
                    pageConn.inputStream.bufferedReader().use { it.readText() }
                } else {
                    ""
                }
            } finally {
                pageConn.disconnect()
            }

            val extraFields = mutableListOf<String>()
            val inputRegex = Regex("""<input[^>]+type=["']hidden["'][^>]*>""", RegexOption.IGNORE_CASE)
            val nameRegex = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            val valRegex = Regex("""value=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
            inputRegex.findAll(pageHtml).forEach { m ->
                val tag = m.value
                val name = nameRegex.find(tag)?.groupValues?.getOrNull(1)?.trim()
                if (!name.isNullOrBlank() && !name.equals("url", true) && !name.equals("q", true)) {
                    val v = valRegex.find(tag)?.groupValues?.getOrNull(1).orEmpty()
                    extraFields.add("${URLEncoder.encode(name, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}")
                }
            }

            val endpoints = if (server == TikTokServer.SERVER_2) {
                listOf(
                    "https://tikdownloader.io/api/ajaxSearch",
                    "https://tikdownloader.io/"
                )
            } else {
                listOf(
                    "https://tiktokio.com/api/v1/tk-htmx",
                    "https://tiktokio.com/"
                )
            }

            for (ep in endpoints) {
                val formBody = if (ep.contains("ajaxSearch")) {
                    (listOf("q=$encodedUrl", "lang=en") + extraFields).joinToString("&")
                } else if (ep.contains("tk-htmx")) {
                    (listOf("vid=$encodedUrl", "prefix=dtGslxrcjfOg") + extraFields).joinToString("&")
                } else {
                    (listOf("url=$encodedUrl") + extraFields).joinToString("&")
                }

                val conn = (URL(ep).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    setRequestProperty("User-Agent", MOBILE_UA)
                    setRequestProperty("Referer", server.baseUrl)
                    setRequestProperty("Origin", server.baseUrl.trimEnd('/'))
                    setRequestProperty("X-Requested-With", "XMLHttpRequest")
                }
                val rawResp = try {
                    conn.outputStream.use { os -> os.write(formBody.toByteArray(Charsets.UTF_8)) }
                    if (conn.responseCode in 200..299) {
                        conn.inputStream.bufferedReader().use { it.readText() }
                    } else {
                        null
                    }
                } finally {
                    conn.disconnect()
                }

                if (!rawResp.isNullOrBlank()) {
                    val htmlPart = if (rawResp.trim().startsWith("{")) {
                        runCatching { JSONObject(rawResp).optString("data").ifBlank { rawResp } }.getOrDefault(rawResp)
                    } else {
                        rawResp
                    }
                    if (extractDirectMediaUrls(htmlPart, server.baseUrl).isNotEmpty()) {
                        return@runCatching htmlPart
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun resolveViaTikWmFallback(cleanTarget: String, encodedUrl: String): MediaPreview? {
        return runCatching {
            val apiUrl = "https://www.tikwm.com/api/?url=$encodedUrl&hd=1"
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", MOBILE_UA)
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
                val options = mutableListOf<MediaOption>()

                val imagesArr = data.optJSONArray("images")
                if (imagesArr != null && imagesArr.length() > 0) {
                    for (i in 0 until imagesArr.length()) {
                        val imgUrl = normalizeMediaUrl(imagesArr.optString(i), "https://www.tikwm.com")
                        if (!imgUrl.isNullOrBlank()) {
                            options.add(
                                MediaOption(
                                    id = "tt-slide-$i",
                                    label = "Slide Foto ${i + 1}",
                                    quality = "Slide ${i + 1}",
                                    format = MediaFormat.PHOTO,
                                    downloadUrl = imgUrl,
                                    sizeLabel = "PHOTO",
                                    requestUserAgent = MOBILE_UA,
                                    requestReferer = "https://www.tikwm.com/"
                                )
                            )
                        }
                    }
                }

                val hdUrl = normalizeMediaUrl(data.optString("hdplay"), "https://www.tikwm.com")
                val noWmUrl = normalizeMediaUrl(data.optString("play"), "https://www.tikwm.com")
                val musicUrl = normalizeMediaUrl(data.optString("music"), "https://www.tikwm.com")

                if (!hdUrl.isNullOrBlank()) {
                    options.add(
                        MediaOption(
                            id = "tt-hd-1080",
                            label = "Full HD 1080p MP4",
                            quality = "1080p",
                            format = MediaFormat.MP4,
                            downloadUrl = hdUrl,
                            sizeLabel = "MP4",
                            requestUserAgent = MOBILE_UA,
                            requestReferer = "https://www.tikwm.com/"
                        )
                    )
                }
                if (!noWmUrl.isNullOrBlank() && noWmUrl != hdUrl) {
                    options.add(
                        MediaOption(
                            id = "tt-hd-nowm",
                            label = "Video HD MP4",
                            quality = "HD",
                            format = MediaFormat.MP4,
                            downloadUrl = noWmUrl,
                            sizeLabel = "MP4",
                            requestUserAgent = MOBILE_UA,
                            requestReferer = "https://www.tikwm.com/"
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
                            sizeLabel = "MP3",
                            requestUserAgent = MOBILE_UA,
                            requestReferer = "https://www.tikwm.com/"
                        )
                    )
                }

                if (options.isEmpty()) return@runCatching null

                MediaPreview(
                    sourceUrl = cleanTarget,
                    platform = "TikTok",
                    title = title,
                    thumbnailUrl = cover,
                    durationLabel = "TikTok",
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

    fun extractDirectMediaUrls(html: String, baseUrl: String = ""): List<String> {
        val unescaped = html
            .replace("&amp;", "&")
            .replace("""\/""", "/")
            .replace("""\u0026""", "&")

        val anchorRegex = Regex(
            """<a[^>]+(?:href|data-href|data-url|data-download)=["'](https?://[^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val rawMediaRegex = Regex(
            """https?://[^\s"'<>()\]]+\.(?:mp4|mp3|m4a|webm|jpg|jpeg|webp)(?:\?[^\s"'<>()\]]*)?""",
            RegexOption.IGNORE_CASE
        )

        val candidates = LinkedHashSet<String>()
        anchorRegex.findAll(unescaped).forEach { candidates.add(it.groupValues[1].trim()) }
        rawMediaRegex.findAll(unescaped).forEach { candidates.add(it.value.trim().trimEnd(',', ';')) }

        return candidates.filter { u ->
            val lower = u.lowercase()
            val blocked = lower.contains("tikdownloader.io") ||
                lower.contains("tiktokio.com") ||
                lower.contains("logo") ||
                lower.contains("icon") ||
                lower.contains("favicon") ||
                lower.contains("avatar") ||
                lower.contains(".js") ||
                lower.contains(".css")
            val validMedia = lower.contains(".mp4") ||
                lower.contains(".mp3") ||
                lower.contains(".m4a") ||
                lower.contains(".jpg") ||
                lower.contains(".jpeg") ||
                lower.contains(".webp") ||
                lower.contains("tiktokcdn") ||
                lower.contains("byteoversea") ||
                lower.contains("muscdn") ||
                lower.contains("snapcdn") ||
                lower.contains("tikcdn") ||
                lower.contains("token=")
            validMedia && !blocked && u != baseUrl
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

    private fun buildOptionsFromLinks(links: List<String>, server: TikTokServer): List<MediaOption> {
        val list = mutableListOf<MediaOption>()

        val audioLinks = links.filter {
            it.contains(".mp3", true) || it.contains(".m4a", true) || it.contains("audio", true)
        }
        val photoLinks = links.filter {
            !audioLinks.contains(it) &&
                (it.contains(".jpg", true) || it.contains(".jpeg", true) || it.contains(".webp", true)) &&
                !it.contains(".mp4", true)
        }
        val videoLinks = links.filterNot { audioLinks.contains(it) || photoLinks.contains(it) }

        videoLinks.take(2).forEachIndexed { idx, dl ->
            val q = if (server == TikTokServer.SERVER_2 && idx == 0) "1080p" else "HD"
            val label = if (server == TikTokServer.SERVER_2 && idx == 0) "Full HD 1080p MP4" else "Video HD MP4"
            list.add(
                MediaOption(
                    id = "tt-${server.id}-mp4-$idx",
                    label = label,
                    quality = q,
                    format = MediaFormat.MP4,
                    downloadUrl = dl,
                    sizeLabel = server.label,
                    requestUserAgent = MOBILE_UA,
                    requestReferer = server.baseUrl
                )
            )
        }

        photoLinks.forEachIndexed { idx, imgUrl ->
            list.add(
                MediaOption(
                    id = "tt-${server.id}-photo-$idx",
                    label = "Slide Foto ${idx + 1}",
                    quality = "Slide ${idx + 1}",
                    format = MediaFormat.PHOTO,
                    downloadUrl = imgUrl,
                    sizeLabel = server.label,
                    requestUserAgent = MOBILE_UA,
                    requestReferer = server.baseUrl
                )
            )
        }

        audioLinks.firstOrNull()?.let { audioUrl ->
            list.add(
                MediaOption(
                    id = "tt-${server.id}-mp3",
                    label = "Audio MP3",
                    quality = "MP3",
                    format = MediaFormat.MP3,
                    downloadUrl = audioUrl,
                    sizeLabel = server.label,
                    requestUserAgent = MOBILE_UA,
                    requestReferer = server.baseUrl
                )
            )
        }

        return list
    }
}

object SoftRunStorage {
    fun relativeFolderFor(format: MediaFormat): String {
        return when (format) {
            MediaFormat.MP3 -> "${Environment.DIRECTORY_MUSIC}/SoftRun"
            MediaFormat.MP4, MediaFormat.PHOTO -> "${Environment.DIRECTORY_PICTURES}/SoftRun"
        }
    }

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
            MediaFormat.PHOTO -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val mimeType = when (format) {
            MediaFormat.MP4 -> "video/mp4"
            MediaFormat.MP3 -> "audio/mpeg"
            MediaFormat.PHOTO -> "image/jpeg"
        }
        val targetFolder = relativeFolderFor(format)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, targetFolder)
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

    fun scanSoftRunFolder(context: Context): List<SavedMediaItem> {
        val resolver = context.contentResolver
        val results = mutableListOf<SavedMediaItem>()

        data class QuerySpec(
            val uri: Uri,
            val format: MediaFormat,
            val quality: String,
            val pathPattern: String
        )

        val specs = listOf(
            QuerySpec(
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaFormat.MP4,
                "HD",
                "%Pictures/SoftRun%"
            ),
            QuerySpec(
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaFormat.MP3,
                "MP3",
                "%Music/SoftRun%"
            ),
            QuerySpec(
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                MediaFormat.PHOTO,
                "PHOTO",
                "%Pictures/SoftRun%"
            )
        )

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.RELATIVE_PATH
        )

        for (spec in specs) {
            runCatching {
                resolver.query(
                    spec.uri,
                    projection,
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(spec.pathPattern),
                    "${MediaStore.MediaColumns.DATE_ADDED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val displayName = cursor.getString(nameCol) ?: "SoftRun Media"
                        val dateSec = cursor.getLong(dateCol)
                        val sizeBytes = cursor.getLong(sizeCol)
                        val contentUri = ContentUris.withAppendedId(spec.uri, id)

                        results.add(
                            SavedMediaItem(
                                id = id,
                                title = displayName.substringBeforeLast("."),
                                sourceUrl = "",
                                platform = "TikTok",
                                format = spec.format,
                                quality = spec.quality,
                                uriString = contentUri.toString(),
                                dateAddedMillis = if (dateSec > 0L) dateSec * 1000L else System.currentTimeMillis(),
                                sizeBytes = sizeBytes
                            )
                        )
                    }
                }
            }
        }

        return results.sortedByDescending { it.dateAddedMillis }
    }

    fun formatDateAndSize(dateMillis: Long, sizeBytes: Long): String {
        val dateStr = runCatching {
            SimpleDateFormat("dd MMM yyyy", Locale("id", "ID")).format(Date(dateMillis))
        }.getOrDefault("")
        val sizeStr = when {
            sizeBytes <= 0L -> ""
            sizeBytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.0f KB", sizeBytes / 1024.0)
        }
        return listOf(dateStr, sizeStr).filter { it.isNotBlank() }.joinToString(" · ")
    }
}

class SoftRunController(
    private val context: Context,
    private val scope: CoroutineScope
) {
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

    var showServerDialog by mutableStateOf(false)
        private set

    var pendingTikTokUrl by mutableStateOf("")
        private set

    var selectedServer by mutableStateOf(TikTokServer.SERVER_2)
        private set

    var autoAskServer by mutableStateOf(true)
        private set

    val savedItems = mutableStateListOf<SavedMediaItem>()

    init {
        refreshGallery()
    }

    fun updateDefaultServer(server: TikTokServer) {
        selectedServer = server
    }

    fun updateAutoAskServer(enabled: Boolean) {
        autoAskServer = enabled
    }

    fun resetPreviewState() {
        preview = null
        selectedOption = null
        errorMessage = null
        statusText = null
        downloadProgress = 0
        pendingTikTokUrl = ""
        showServerDialog = false
    }

    fun refreshGallery() {
        scope.launch {
            val scanned = withContext(Dispatchers.IO) {
                SoftRunStorage.scanSoftRunFolder(context)
            }
            if (scanned.isNotEmpty()) {
                val existingUris = savedItems.map { it.uriString }.toSet()
                val merged = (savedItems + scanned.filterNot { existingUris.contains(it.uriString) })
                    .distinctBy { it.uriString }
                    .sortedByDescending { it.dateAddedMillis }
                savedItems.clear()
                savedItems.addAll(merged)
            }
        }
    }

    fun deleteSavedItem(item: SavedMediaItem) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.delete(Uri.parse(item.uriString), null, null)
                }
            }
            savedItems.removeAll { it.uriString == item.uriString }
        }
    }

    fun processLink(rawUrl: String, platform: String = "TikTok") {
        val cleanUrl = rawUrl.trim()
        errorMessage = null
        statusText = null
        preview = null
        selectedOption = null
        downloadProgress = 0

        val detected = SoftRunDetector.detectPlatform(cleanUrl)
        if (!cleanUrl.startsWith("https://") || detected != "TikTok") {
            errorMessage = "Masukkan tautan TikTok yang valid."
            return
        }

        pendingTikTokUrl = cleanUrl
        if (autoAskServer) {
            showServerDialog = true
        } else {
            startWithServer(selectedServer)
        }
    }

    fun dismissServerDialog() {
        showServerDialog = false
    }

    fun startWithServer(server: TikTokServer) {
        val cleanUrl = pendingTikTokUrl.trim()
        selectedServer = server
        showServerDialog = false
        if (cleanUrl.isBlank()) return

        isLoading = true
        errorMessage = null
        statusText = "Mengambil dari ${server.label} (${server.providerName})..."

        scope.launch {
            val result = TikTokResolver.resolve(cleanUrl, server)
            result.onSuccess { p ->
                preview = p
                selectedOption = p.options.firstOrNull()
                statusText = null
            }.onFailure { err ->
                errorMessage = err.message ?: "Gagal memuat preview link TikTok."
                statusText = null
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
                    var savedPair: Pair<String, Long>? = null
                    for (candidateUrl in urlsToTry) {
                        try {
                            savedPair = downloadMediaFromUrl(
                                targetUrl = candidateUrl,
                                referer = option.requestReferer ?: currentPreview.sourceUrl,
                                fileName = "${currentPreview.title}_${option.quality}",
                                format = option.format,
                                customUserAgent = option.requestUserAgent
                            )
                            break
                        } catch (ex: Exception) {
                            lastError = ex
                        }
                    }
                    savedPair ?: throw (lastError ?: IllegalStateException("Unduhan gagal."))
                }
            }

            result.onSuccess { (uriStr, totalBytes) ->
                downloadProgress = 100
                statusText = "Tersimpan di ${SoftRunStorage.relativeFolderFor(option.format)}"
                savedItems.removeAll { it.uriString == uriStr }
                savedItems.add(
                    0,
                    SavedMediaItem(
                        title = currentPreview.title,
                        sourceUrl = currentPreview.sourceUrl,
                        platform = "TikTok",
                        format = option.format,
                        quality = option.quality,
                        uriString = uriStr,
                        dateAddedMillis = System.currentTimeMillis(),
                        sizeBytes = totalBytes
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
        customUserAgent: String? = null
    ): Pair<String, Long> {
        val effectiveUa = customUserAgent?.takeIf { it.isNotBlank() }
            ?: "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"

        val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", effectiveUa)
            setRequestProperty("Referer", referer)
        }
        try {
            if (conn.responseCode !in 200..299) {
                error("Gagal mengunduh (HTTP ${conn.responseCode})")
            }

            val contentType = (conn.contentType ?: "").lowercase()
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
            } ?: error("Gagal menyimpan file ke ${SoftRunStorage.relativeFolderFor(format)}")

            if (writtenBytes < 10_240L) {
                context.contentResolver.delete(uri, null, null)
                error("File terlalu kecil ($writtenBytes byte), bukan file media valid.")
            }

            return uri.toString() to writtenBytes
        } finally {
            conn.disconnect()
        }
    }

    suspend fun loadBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            URL(url).openStream().use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }

    suspend fun loadLocalThumbnail(item: SavedMediaItem): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(item.uriString)
            when (item.format) {
                MediaFormat.PHOTO -> {
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it)
                    }
                }
                MediaFormat.MP4 -> {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: retriever.frameAtTime
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                MediaFormat.MP3 -> null
            }
        }.getOrNull()
    }
}
