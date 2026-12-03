package com.softrun.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.InputStream

class MainActivity : ComponentActivity() {
    private val sharedLinkState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractTikTokShare(intent)?.let { sharedLinkState.value = it }
        setContent {
            SoftRunApp(
                sharedLink = sharedLinkState.value,
                onClearSharedLink = { sharedLinkState.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractTikTokShare(intent)?.let { sharedLinkState.value = it }
    }

    private fun extractTikTokShare(intent: Intent?): String? {
        if (intent == null) return null
        val candidate = when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                } else {
                    ""
                }
            }
            Intent.ACTION_VIEW -> intent.dataString.orEmpty()
            else -> ""
        }
        if (candidate.isBlank()) return null
        val urlMatch = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
            .findAll(candidate)
            .map { it.value.trim().trimEnd('.', ',', ')', ']', ';') }
            .firstOrNull { SoftRunDetector.detectPlatform(it) == "TikTok" }
        return urlMatch ?: candidate.trim().takeIf { SoftRunDetector.detectPlatform(it) == "TikTok" }
    }
}

@Composable
fun SoftRunApp(
    sharedLink: String? = null,
    onClearSharedLink: () -> Unit = {}
) {
    var darkMode by rememberSaveable { mutableStateOf(true) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { SoftRunController(context.applicationContext, scope) }

    LaunchedEffect(sharedLink) {
        if (!sharedLink.isNullOrBlank()) {
            selectedTab = 0
        }
    }

    val colors = if (darkMode) {
        darkColorScheme(
            primary = Color(0xFF9575FF),
            secondary = Color(0xFFB39DDB),
            background = Color(0xFF10111A),
            surface = Color(0xFF1B1D2A)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF6741C6),
            secondary = Color(0xFF8064D8),
            background = Color(0xFFF7F6FC),
            surface = Color.White
        )
    }

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Text("🏠") },
                        label = { Text("Beranda") }
                    )

                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            controller.refreshGallery()
                        },
                        icon = { Text("🖼️") },
                        label = { Text("Galeri") }
                    )

                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Text("⚙️") },
                        label = { Text("Pengaturan") }
                    )
                }
            }
        ) { padding ->
            when (selectedTab) {
                0 -> HomeScreen(
                    controller = controller,
                    modifier = Modifier.padding(padding)
                )
                1 -> GalleryScreen(
                    controller = controller,
                    modifier = Modifier.padding(padding)
                )
                2 -> SettingsScreen(
                    darkMode = darkMode,
                    onDarkModeChange = { darkMode = it },
                    modifier = Modifier.padding(padding)
                )
            }

            if (!sharedLink.isNullOrBlank()) {
                SoftRunQuickShareSheet(
                    sharedUrl = sharedLink,
                    controller = controller,
                    onDismiss = onClearSharedLink
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoftRunQuickShareSheet(
    sharedUrl: String,
    controller: SoftRunController,
    onDismiss: () -> Unit
) {
    var activeServer by remember(sharedUrl) { mutableStateOf(TikTokServer.SERVER_2) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFFF6F5F0),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, Color(0xFF1A1A1A)),
                    color = Color.White,
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "⬇",
                            color = Color(0xFF1A1A1A),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SoftRun Simpan Cepat",
                        color = Color(0xFF181818),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Text(
                        text = "Konfigurasi & unduh media",
                        color = Color(0xFF6E6D68),
                        fontSize = 13.sp
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.5.dp, Color(0xFF1A1A1A)),
                color = Color.White,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color(0xFF141414)
                    ) {
                        Text(
                            text = "TIKTOK",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    Text(
                        text = sharedUrl,
                        color = Color(0xFF6B6A65),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text(
                text = "OPSI SERVER",
                color = Color(0xFF7A7974),
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.4.sp
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val s1Selected = activeServer == TikTokServer.SERVER_1
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        width = 1.5.dp,
                        color = if (s1Selected) Color(0xFF141414) else Color(0xFF3A3A38)
                    ),
                    color = if (s1Selected) Color(0xFF141414) else Color.White,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { activeServer = TikTokServer.SERVER_1 }
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp)
                    ) {
                        Text(
                            text = "Server 1",
                            color = if (s1Selected) Color.White else Color(0xFF181818),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "TikTokIO (HD / MP3)",
                            color = if (s1Selected) Color(0xFFD0CFC9) else Color(0xFF6E6D68),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val s2Selected = activeServer == TikTokServer.SERVER_2
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        width = 1.5.dp,
                        color = if (s2Selected) Color(0xFF141414) else Color(0xFF3A3A38)
                    ),
                    color = if (s2Selected) Color(0xFF141414) else Color.White,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { activeServer = TikTokServer.SERVER_2 }
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp)
                    ) {
                        Text(
                            text = "Server 2",
                            color = if (s2Selected) Color.White else Color(0xFF181818),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "TikDownloader (1080p / 720p / MP3)",
                            color = if (s2Selected) Color(0xFFD0CFC9) else Color(0xFF6E6D68),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.5.dp, Color(0xFF1A1A1A)),
                    color = Color.White,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clickable { onDismiss() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Batal",
                            color = Color(0xFF181818),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.5.dp, Color(0xFF141414)),
                    color = Color(0xFF141414),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clickable {
                            controller.processLink(sharedUrl, "TikTok")
                            controller.startWithServer(activeServer)
                            onDismiss()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Analisis",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(
    controller: SoftRunController,
    modifier: Modifier = Modifier
) {
    var link by rememberSaveable { mutableStateOf("") }
    var platform by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current

    if (controller.showServerDialog) {
        AlertDialog(
            onDismissRequest = { controller.dismissServerDialog() },
            containerColor = Color(0xFF141414),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier.border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.7f),
                shape = RoundedCornerShape(4.dp)
            ),
            title = {
                Text(
                    text = "PILIH SERVER:",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = TikTokServer.SERVER_1.description,
                        color = Color(0xFFB8B8B8),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = TikTokServer.SERVER_2.description,
                        color = Color(0xFFB8B8B8),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            },
            confirmButton = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Color.White.copy(alpha = 0.2f))
                ) {
                    TextButton(
                        onClick = { controller.startWithServer(TikTokServer.SERVER_2) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "SERVER 2",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(48.dp)
                            .background(Color.White.copy(alpha = 0.2f))
                    )
                    TextButton(
                        onClick = { controller.startWithServer(TikTokServer.SERVER_1) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "SERVER 1",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp
                        )
                    }
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "SoftRun",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                "TikTok Media Downloader",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider()

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Download Media",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Tempel tautan TikTok lalu pilih server unduhan.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedTextField(
            value = link,
            onValueChange = {
                link = it
                platform = SoftRunDetector.detectPlatform(it)
                submitted = false
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Tautan TikTok") },
            placeholder = { Text("https://vt.tiktok.com/...") },
            leadingIcon = { Text("🔗") },
            trailingIcon = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    if (link.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.clickable {
                                link = ""
                                platform = ""
                                submitted = false
                            }
                        ) {
                            Text(
                                text = "✕",
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.clickable {
                            val clipText = clipboardManager.getText()?.text?.trim().orEmpty()
                            if (clipText.isNotEmpty()) {
                                link = clipText
                                platform = SoftRunDetector.detectPlatform(clipText)
                                submitted = false
                            }
                        }
                    ) {
                        Text(
                            text = "TEMPEL",
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp)
        )

        Button(
            onClick = {
                val detected = SoftRunDetector.detectPlatform(link)
                platform = detected
                submitted = true
                controller.processLink(link, detected)
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("PROSES LINK", fontWeight = FontWeight.Bold)
        }

        if (controller.isLoading) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        controller.statusText ?: "Mengambil data dari server TikTok...",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else if (controller.preview != null) {
            val preview = controller.preview!!
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "Preview Media",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PreviewThumbnail(
                            imageUrl = preview.thumbnailUrl,
                            loadBitmap = controller::loadBitmap,
                            modifier = Modifier
                                .size(width = 128.dp, height = 78.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                preview.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = if (preview.durationLabel != null) {
                                preview.platform + " | " + preview.durationLabel
                            } else {
                                preview.platform
                            }
                            if (meta.isNotBlank()) {
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    Text(
                        "Pilih Resolusi / Format",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(preview.options, key = { it.id }) { option ->
                            val isSelected = option.id == controller.selectedOption?.id
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                modifier = Modifier.clickable { controller.selectOption(option) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        option.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                    option.sizeLabel?.let { size ->
                                        Text(
                                            size,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { controller.downloadSelected() },
                        enabled = controller.selectedOption != null && !controller.isDownloading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        val btnLabel = if (controller.selectedOption != null) {
                            "UNDUH (" + controller.selectedOption!!.label + ")"
                        } else {
                            "PILIH OPSI"
                        }
                        Text(btnLabel, fontWeight = FontWeight.Bold)
                    }

                    if (controller.isDownloading) {
                        LinearProgressIndicator(
                            progress = { controller.downloadProgress / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "Mengunduh... " + controller.downloadProgress + "%",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    controller.statusText?.let { msg ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else if (submitted && controller.errorMessage != null) {
            Text(
                controller.errorMessage!!,
                color = MaterialTheme.colorScheme.error
            )
        } else if (link.isNotBlank() && platform.isBlank()) {
            Text(
                "Tautan belum dikenali atau formatnya tidak valid.",
                color = MaterialTheme.colorScheme.error
            )
        }

        Spacer(Modifier.height(12.dp))

        Text(
            "SoftRun v1.0",
            modifier = Modifier.align(Alignment.CenterHorizontally),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PreviewThumbnail(
    imageUrl: String?,
    loadBitmap: suspend (String) -> Bitmap?,
    modifier: Modifier = Modifier
) {
    var bmp by remember(imageUrl) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(imageUrl) {
        bmp = null
        if (!imageUrl.isNullOrBlank()) {
            bmp = loadBitmap(imageUrl)
        }
    }

    val currentBmp = bmp
    if (currentBmp != null) {
        Image(
            bitmap = currentBmp.asImageBitmap(),
            contentDescription = "Preview Media",
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "🖼️",
                style = MaterialTheme.typography.headlineSmall
            )
        }
    }
}

private fun shareMediaItem(context: android.content.Context, item: SavedMediaItem) {
    runCatching {
        val uri = Uri.parse(item.uriString)
        val mime = when (item.format) {
            MediaFormat.MP4 -> "video/mp4"
            MediaFormat.MP3 -> "audio/mpeg"
            MediaFormat.PHOTO -> "image/jpeg"
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, item.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Bagikan ${item.title}")
        context.startActivity(chooser)
    }
}

@Composable
fun GalleryScreen(
    controller: SoftRunController,
    modifier: Modifier = Modifier
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf("SEMUA") }
    var sortNewest by rememberSaveable { mutableStateOf(true) }
    var activePlayerItem by remember { mutableStateOf<SavedMediaItem?>(null) }
    var itemToDelete by remember { mutableStateOf<SavedMediaItem?>(null) }
    val galleryContext = LocalContext.current

    val filteredItems = remember(controller.savedItems.size, searchQuery, selectedFilter, sortNewest) {
        val base = controller.savedItems.filter { item ->
            val matchesQuery = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (selectedFilter) {
                "VIDEO" -> item.format == MediaFormat.MP4
                "AUDIO" -> item.format == MediaFormat.MP3
                "FOTO" -> item.format == MediaFormat.PHOTO
                else -> true
            }
            matchesQuery && matchesFilter
        }
        if (sortNewest) {
            base.sortedByDescending { it.dateAddedMillis }
        } else {
            base.sortedBy { it.dateAddedMillis }
        }
    }

    if (activePlayerItem != null) {
        InAppMediaPlayerDialog(
            item = activePlayerItem!!,
            onDismiss = { activePlayerItem = null }
        )
    }

    if (itemToDelete != null) {
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text("Hapus File?", fontWeight = FontWeight.Bold) },
            text = {
                Text("File \"${itemToDelete!!.title}\" akan dihapus dari galeri dan penyimpanan.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        controller.deleteSavedItem(itemToDelete!!)
                        itemToDelete = null
                    }
                ) {
                    Text("HAPUS", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToDelete = null }) {
                    Text("BATAL")
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "GALERI",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Text(
                "Media yang tersimpan di folder SoftRun kamu",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Cari file...", fontSize = 13.sp) },
                leadingIcon = { Text("🔍") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        Text(
                            text = "✕",
                            modifier = Modifier
                                .clickable { searchQuery = "" }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .height(54.dp)
                    .clickable { sortNewest = !sortNewest }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = if (sortNewest) "Terbaru ▾" else "Terlama ▴",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Surface(
                shape = CircleShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .size(48.dp)
                    .clickable { controller.refreshGallery() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("↻", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        val filters = listOf("SEMUA", "VIDEO", "AUDIO", "FOTO")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filters) { filter ->
                val selected = selectedFilter == filter
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (selected) Color.White else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (selected) Color.White else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier.clickable { selectedFilter = filter }
                ) {
                    Text(
                        text = filter,
                        color = if (selected) Color.Black else MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Text(
            text = "${filteredItems.size} ITEM",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 1.sp
        )

        if (filteredItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("📂", style = MaterialTheme.typography.displayMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Belum ada file di galeri.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredItems, key = { it.uriString }) { item ->
                    MoriGalleryCard(
                        item = item,
                        controller = controller,
                        onPlayClick = { activePlayerItem = item },
                        onShareClick = { shareMediaItem(galleryContext, item) },
                        onDeleteClick = { itemToDelete = item }
                    )
                }
            }
        }
    }
}

@Composable
private fun MoriGalleryCard(
    item: SavedMediaItem,
    controller: SoftRunController,
    onPlayClick: () -> Unit,
    onShareClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var thumbBitmap by remember(item.uriString) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.uriString) {
        thumbBitmap = controller.loadLocalThumbnail(item)
    }

    val badgeLabel = when (item.format) {
        MediaFormat.MP4 -> "VIDEO"
        MediaFormat.MP3 -> "AUDIO"
        MediaFormat.PHOTO -> "IMAGE"
    }

    Card(
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF16171F)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPlayClick() }
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .background(Color(0xFF222430))
            ) {
                val bmp = thumbBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when (item.format) {
                                MediaFormat.MP3 -> "🎵"
                                MediaFormat.PHOTO -> "🖼️"
                                MediaFormat.MP4 -> "🎬"
                            },
                            fontSize = 36.sp
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    modifier = Modifier
                        .padding(8.dp)
                        .align(Alignment.TopStart)
                ) {
                    Text(
                        text = badgeLabel,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                if (item.format == MediaFormat.MP4 || item.format == MediaFormat.MP3) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.58f),
                        modifier = Modifier
                            .size(44.dp)
                            .align(Alignment.Center)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "▶",
                                color = Color.White,
                                fontSize = 16.sp
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = SoftRunStorage.formatDateAndSize(item.dateAddedMillis, item.sizeBytes)
                            .ifBlank { "${item.platform} · ${item.format.ext.uppercase()}" },
                        color = Color(0xFF9EA2B0),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "📤",
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clickable { onShareClick() }
                            .padding(horizontal = 5.dp, vertical = 4.dp)
                    )
                    Text(
                        text = "🗑️",
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clickable { onDeleteClick() }
                            .padding(start = 3.dp, end = 2.dp, top = 4.dp, bottom = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InAppMediaPlayerDialog(
    item: SavedMediaItem,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val mediaUri = remember(item.uriString) { Uri.parse(item.uriString) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = Color(0xFF0E0F15),
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { shareMediaItem(context, item) }) {
                        Text("📤 BAGIKAN", color = Color(0xFFB39DDB), fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("TUTUP ✕", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color.Black)
                ) {
                    when (item.format) {
                        MediaFormat.MP4 -> {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        val mc = MediaController(ctx)
                                        mc.setAnchorView(this)
                                        setMediaController(mc)
                                        setVideoURI(mediaUri)
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = true
                                            start()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        MediaFormat.MP3 -> {
                            var isPlaying by remember { mutableStateOf(true) }
                            val player = remember(mediaUri) {
                                runCatching {
                                    MediaPlayer.create(context, mediaUri)?.apply {
                                        isLooping = true
                                        start()
                                    }
                                }.getOrNull()
                            }
                            DisposableEffect(player) {
                                onDispose {
                                    runCatching {
                                        if (player?.isPlaying == true) player.stop()
                                        player?.release()
                                    }
                                }
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Text("🎵", fontSize = 64.sp)
                                Text(
                                    text = item.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = {
                                        player?.let { mp ->
                                            if (mp.isPlaying) {
                                                mp.pause()
                                                isPlaying = false
                                            } else {
                                                mp.start()
                                                isPlaying = true
                                            }
                                        }
                                    }
                                ) {
                                    Text(if (isPlaying) "PAUSE" else "PLAY")
                                }
                            }
                        }

                        MediaFormat.PHOTO -> {
                            var photoBmp by remember(mediaUri) { mutableStateOf<Bitmap?>(null) }
                            LaunchedEffect(mediaUri) {
                                photoBmp = runCatching {
                                    context.contentResolver.openInputStream(mediaUri)?.use<InputStream, Bitmap?> { stream ->
                                        BitmapFactory.decodeStream(stream)
                                    }
                                }.getOrNull()
                            }
                            val bmp = photoBmp
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text("Memuat foto...", color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            "Pengaturan",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "Mode Gelap",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        if (darkMode) "Dark Mode aktif" else "Light Mode aktif",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = darkMode,
                    onCheckedChange = onDarkModeChange
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Author / Pembuat",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = "Muhammad Khoirudin",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )

                Text(
                    text = "Pengembang aplikasi SoftRun TikTok Media Downloader.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )

                OutlinedButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/khoirudin")
                            )
                            context.startActivity(intent)
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Profil Pembuat")
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "Tentang SoftRun",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Text("Versi aplikasi: 1.0")

                Text(
                    "Simple and clean TikTok media downloader interface.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}