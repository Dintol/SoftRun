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
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
private fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    darkMode: Boolean = true,
    accentGlow: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val bgBrush = if (darkMode) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF25283B).copy(alpha = 0.72f),
                Color(0xFF171926).copy(alpha = 0.86f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.88f),
                Color(0xFFF1EFFA).copy(alpha = 0.78f)
            )
        )
    }

    val borderBrush = if (darkMode) {
        Brush.verticalGradient(
            colors = listOf(
                if (accentGlow) Color(0xFFB39DDB).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.05f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White,
                Color(0xFF6741C6).copy(alpha = 0.16f)
            )
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush)
            .border(width = 1.dp, brush = borderBrush, shape = shape),
        content = content
    )
}

@Composable
private fun IosFloatingGlassTabBar(
    selectedTab: Int,
    darkMode: Boolean,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    data class TabSpec(val index: Int, val icon: String, val label: String)
    val tabs = listOf(
        TabSpec(0, "🏠", "Beranda"),
        TabSpec(1, "🖼️", "Galeri"),
        TabSpec(2, "⚙️", "Setelan")
    )

    val pillBrush = if (darkMode) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF282B40).copy(alpha = 0.86f),
                Color(0xFF141622).copy(alpha = 0.94f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.92f),
                Color(0xFFEDE9FA).copy(alpha = 0.88f)
            )
        )
    }

    val borderBrush = if (darkMode) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.28f),
                Color.White.copy(alpha = 0.07f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White,
                Color(0xFF6741C6).copy(alpha = 0.20f)
            )
        )
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .shadow(
                    elevation = 20.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.45f),
                    spotColor = Color(0xFF7E57C2).copy(alpha = 0.35f)
                )
                .clip(CircleShape)
                .background(pillBrush)
                .border(1.dp, borderBrush, CircleShape)
                .padding(horizontal = 8.dp, vertical = 7.dp)
        ) {
            tabs.forEach { tab ->
                val isSelected = selectedTab == tab.index
                val activePillBg = if (darkMode) {
                    Color(0xFF9575FF).copy(alpha = 0.26f)
                } else {
                    Color(0xFF6741C6).copy(alpha = 0.14f)
                }
                val activeBorder = if (darkMode) {
                    Color(0xFFB39DDB).copy(alpha = 0.45f)
                } else {
                    Color(0xFF6741C6).copy(alpha = 0.30f)
                }
                val labelColor = if (isSelected) {
                    if (darkMode) Color(0xFFD6C7FF) else Color(0xFF532EB8)
                } else {
                    if (darkMode) Color(0xFF9EA2B8) else Color(0xFF63667A)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isSelected) activePillBg else Color.Transparent)
                        .then(
                            if (isSelected) {
                                Modifier.border(1.dp, activeBorder, CircleShape)
                            } else {
                                Modifier
                            }
                        )
                        .clickable { onSelectTab(tab.index) }
                        .padding(
                            horizontal = if (isSelected) 16.dp else 14.dp,
                            vertical = 10.dp
                        )
                ) {
                    Text(
                        text = tab.icon,
                        fontSize = 15.sp
                    )
                    if (isSelected) {
                        Text(
                            text = tab.label,
                            color = labelColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SoftRunApp(
    sharedLink: String? = null,
    onClearSharedLink: () -> Unit = {}
) {
    var darkMode by rememberSaveable { mutableStateOf(true) }
    var glassIntensity by rememberSaveable { mutableStateOf(true) }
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
            background = Color(0xFF0D0E17),
            surface = Color(0xFF181A27)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF6741C6),
            secondary = Color(0xFF8064D8),
            background = Color(0xFFF3F1FA),
            surface = Color.White
        )
    }

    val ambientBackdrop = if (darkMode) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF18162C),
                Color(0xFF0D0E17),
                Color(0xFF0A0B12)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFFEDE7FF),
                Color(0xFFF6F5FC),
                Color(0xFFECEAF7)
            )
        )
    }

    MaterialTheme(colorScheme = colors) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ambientBackdrop)
        ) {
            if (glassIntensity) {
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .offset(x = (-60).dp, y = (-40).dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF9575FF).copy(alpha = if (darkMode) 0.22f else 0.16f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .size(240.dp)
                        .align(Alignment.BottomEnd)
                        .offset(x = 60.dp, y = 40.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF5C6BC0).copy(alpha = if (darkMode) 0.18f else 0.12f),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }

            Scaffold(
                containerColor = Color.Transparent,
                bottomBar = {
                    IosFloatingGlassTabBar(
                        selectedTab = selectedTab,
                        darkMode = darkMode,
                        onSelectTab = { idx ->
                            selectedTab = idx
                            if (idx == 1) controller.refreshGallery()
                        }
                    )
                }
            ) { padding ->
                when (selectedTab) {
                    0 -> HomeScreen(
                        controller = controller,
                        darkMode = darkMode,
                        incomingLink = sharedLink,
                        onConsumeIncomingLink = onClearSharedLink,
                        modifier = Modifier.padding(top = padding.calculateTopPadding())
                    )
                    1 -> GalleryScreen(
                        controller = controller,
                        darkMode = darkMode,
                        modifier = Modifier.padding(top = padding.calculateTopPadding())
                    )
                    2 -> SettingsScreen(
                        controller = controller,
                        darkMode = darkMode,
                        onDarkModeChange = { darkMode = it },
                        glassEffect = glassIntensity,
                        onGlassEffectChange = { glassIntensity = it },
                        modifier = Modifier.padding(top = padding.calculateTopPadding())
                    )
                }
            }
        }
    }
}

@Composable
fun HomeScreen(
    controller: SoftRunController,
    darkMode: Boolean = true,
    incomingLink: String? = null,
    onConsumeIncomingLink: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var link by rememberSaveable { mutableStateOf("") }
    var platform by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current

    LaunchedEffect(incomingLink) {
        if (!incomingLink.isNullOrBlank()) {
            val clean = incomingLink.trim()
            val detected = SoftRunDetector.detectPlatform(clean)
            link = clean
            platform = detected
            submitted = true
            controller.processLink(clean, detected)
            onConsumeIncomingLink()
        }
    }

    if (controller.showServerDialog) {
        Dialog(onDismissRequest = { controller.dismissServerDialog() }) {
            GlassPanel(
                shape = RoundedCornerShape(24.dp),
                darkMode = true,
                accentGlow = true,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(20.dp)
                ) {
                    Text(
                        text = "PILIH SERVER",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        fontSize = 15.sp
                    )
                    Text(
                        text = TikTokServer.SERVER_1.description,
                        color = Color(0xFFC5C8D8),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = TikTokServer.SERVER_2.description,
                        color = Color(0xFFC5C8D8),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Button(
                            onClick = { controller.startWithServer(TikTokServer.SERVER_2) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("SERVER 2", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { controller.startWithServer(TikTokServer.SERVER_1) },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("SERVER 1", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "SoftRun",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "TikTok Media Downloader",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
            GlassPanel(
                shape = CircleShape,
                darkMode = darkMode,
                accentGlow = true
            ) {
                Text(
                    text = controller.selectedServer.label,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        GlassPanel(
            shape = RoundedCornerShape(24.dp),
            darkMode = darkMode,
            accentGlow = true,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Download Media",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Tempel tautan TikTok lalu pilih server unduhan.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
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
                                    shape = CircleShape,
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
                                shape = CircleShape,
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
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp)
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
                        .height(52.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text("PROSES LINK", fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                }
            }
        }

        if (controller.isLoading) {
            GlassPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                darkMode = darkMode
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
            GlassPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                darkMode = darkMode,
                accentGlow = true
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
                                .clip(RoundedCornerShape(14.dp))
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

                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                    Text(
                        "Pilih Resolusi / Format",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(preview.options, key = { it.id }) { option ->
                            val isSelected = option.id == controller.selectedOption?.id
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                } else {
                                    Color.White.copy(alpha = if (darkMode) 0.06f else 0.55f)
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.White.copy(alpha = 0.16f)
                                    }
                                ),
                                modifier = Modifier.clickable { controller.selectOption(option) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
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
                        shape = RoundedCornerShape(16.dp)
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

        Text(
            "SoftRun v1.0",
            modifier = Modifier.align(Alignment.CenterHorizontally),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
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
    darkMode: Boolean = true,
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
            .padding(start = 16.dp, end = 16.dp, top = 14.dp),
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
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )

            GlassPanel(
                shape = RoundedCornerShape(16.dp),
                darkMode = darkMode,
                modifier = Modifier
                    .height(54.dp)
                    .clickable { sortNewest = !sortNewest }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = if (sortNewest) "Terbaru ▾" else "Terlama ▴",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            GlassPanel(
                shape = CircleShape,
                darkMode = darkMode,
                modifier = Modifier
                    .size(48.dp)
                    .clickable { controller.refreshGallery() }
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text("↻", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        val filters = listOf("SEMUA", "VIDEO", "AUDIO", "FOTO")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filters) { filter ->
                val selected = selectedFilter == filter
                Surface(
                    shape = CircleShape,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.White.copy(alpha = if (darkMode) 0.08f else 0.7f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.16f)
                    ),
                    modifier = Modifier.clickable { selectedFilter = filter }
                ) {
                    Text(
                        text = filter,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp)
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
                contentPadding = PaddingValues(bottom = 110.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredItems, key = { it.uriString }) { item ->
                    MoriGalleryCard(
                        item = item,
                        controller = controller,
                        darkMode = darkMode,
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
    darkMode: Boolean = true,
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

    GlassPanel(
        shape = RoundedCornerShape(18.dp),
        darkMode = darkMode,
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
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.62f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                    modifier = Modifier
                        .padding(8.dp)
                        .align(Alignment.TopStart)
                ) {
                    Text(
                        text = badgeLabel,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }

                if (item.format == MediaFormat.MP4 || item.format == MediaFormat.MP3) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.52f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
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
                    .padding(horizontal = 11.dp, vertical = 9.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = SoftRunStorage.formatDateAndSize(item.dateAddedMillis, item.sizeBytes)
                            .ifBlank { "${item.platform} · ${item.format.ext.uppercase()}" },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

private enum class SettingsSection(
    val icon: String,
    val title: String,
    val subtitle: String
) {
    UMUM(
        icon = "⚙️",
        title = "UMUM",
        subtitle = "Otomatisasi Tautan & Pemilihan Server"
    ),
    TAMPILAN(
        icon = "🌙",
        title = "TAMPILAN & RASA",
        subtitle = "Tema Gelap, Efek Kaca iOS & Visual UI"
    ),
    PENYIMPANAN(
        icon = "📁",
        title = "PENYIMPANAN & UNDUHAN",
        subtitle = "Lokasi Folder Media, Format & Statistik"
    ),
    JARINGAN(
        icon = "🌐",
        title = "JARINGAN & SERVER",
        subtitle = "Server Default TikTokIO & TikDownloader"
    ),
    LANJUTAN(
        icon = "❗",
        title = "LANJUTAN",
        subtitle = "Segarkan Galeri & Reset Sesi"
    ),
    TENTANG(
        icon = "ℹ️",
        title = "TENTANG & BANTUAN",
        subtitle = "Versi Aplikasi, Info & Profil Pengembang"
    )
}

@Composable
fun SettingsScreen(
    controller: SoftRunController,
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    glassEffect: Boolean,
    onGlassEffectChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSection by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    val context = LocalContext.current

    BackHandler(enabled = activeSection != null) {
        activeSection = null
    }

    if (activeSection != null) {
        SettingsDetailPage(
            section = activeSection!!,
            controller = controller,
            darkMode = darkMode,
            onDarkModeChange = onDarkModeChange,
            glassEffect = glassEffect,
            onGlassEffectChange = onGlassEffectChange,
            onBack = { activeSection = null },
            onOpenGithub = {
                runCatching {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/Dintol/SoftRun")
                    )
                    context.startActivity(intent)
                }
            },
            modifier = modifier
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "SOFTRUN",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "PENGATURAN",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
            Text(
                text = "Konfigurasi pengalaman SoftRun Anda",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp
            )
        }

        SettingsSection.entries.forEach { section ->
            GlassPanel(
                shape = RoundedCornerShape(20.dp),
                darkMode = darkMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { activeSection = section }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 15.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(
                                if (darkMode) Color.White.copy(alpha = 0.07f)
                                else Color(0xFF6741C6).copy(alpha = 0.10f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (darkMode) Color.White.copy(alpha = 0.16f)
                                else Color(0xFF6741C6).copy(alpha = 0.22f),
                                shape = RoundedCornerShape(15.dp)
                            )
                    ) {
                        Text(text = section.icon, fontSize = 20.sp)
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = section.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            letterSpacing = 0.6.sp
                        )
                        Text(
                            text = section.subtitle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = "›",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsDetailPage(
    section: SettingsSection,
    controller: SoftRunController,
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    glassEffect: Boolean,
    onGlassEffectChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenGithub: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            GlassPanel(
                shape = CircleShape,
                darkMode = darkMode,
                modifier = Modifier
                    .size(42.dp)
                    .clickable { onBack() }
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text("‹", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = section.subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp
                )
            }
        }

        when (section) {
            SettingsSection.UMUM -> {
                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp)
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "Tanya Server Setiap Proses Link",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                            Text(
                                "Tampilkan pilihan Server 1 / Server 2 sebelum mengunduh",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = controller.autoAskServer,
                            onCheckedChange = { controller.updateAutoAskServer(it) }
                        )
                    }
                }

                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(18.dp)
                    ) {
                        Text(
                            "Penerima Share Link Eksternal",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            "Aktif (SingleTask) — membagikan tautan dari TikTok langsung mengisi kolom input tanpa menumpuk jendela.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            SettingsSection.TAMPILAN -> {
                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp)
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "Mode Gelap",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                            Text(
                                if (darkMode) "Dark Glass Theme aktif" else "Light Glass Theme aktif",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = darkMode,
                            onCheckedChange = onDarkModeChange
                        )
                    }
                }

                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp)
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "Cahaya Ambient Glass iOS",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                            Text(
                                "Tampilkan pendar cahaya lembut di balik panel kaca transparan",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = glassEffect,
                            onCheckedChange = onGlassEffectChange
                        )
                    }
                }
            }

            SettingsSection.PENYIMPANAN -> {
                val videoCount = controller.savedItems.count { it.format == MediaFormat.MP4 }
                val audioCount = controller.savedItems.count { it.format == MediaFormat.MP3 }
                val photoCount = controller.savedItems.count { it.format == MediaFormat.PHOTO }

                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(18.dp)
                    ) {
                        Text(
                            "Lokasi Direktori Penyimpanan",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            "• Video (MP4) & Foto (JPG): Pictures/SoftRun",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                        Text(
                            "• Audio (MP3): Music/SoftRun",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }

                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(18.dp)
                    ) {
                        Text(
                            "Ringkasan Media Tersimpan",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            "Total ${controller.savedItems.size} file (${videoCount} Video · ${audioCount} Audio · ${photoCount} Foto)",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            SettingsSection.JARINGAN -> {
                TikTokServer.entries.forEach { srv ->
                    val isSelected = controller.selectedServer == srv
                    GlassPanel(
                        shape = RoundedCornerShape(20.dp),
                        darkMode = darkMode,
                        accentGlow = isSelected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { controller.updateDefaultServer(srv) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp)
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "${srv.label} — ${srv.providerName}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = srv.description,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp
                                )
                            }
                            RadioButton(
                                selected = isSelected,
                                onClick = { controller.updateDefaultServer(srv) }
                            )
                        }
                    }
                }
            }

            SettingsSection.LANJUTAN -> {
                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(18.dp)
                    ) {
                        Text(
                            "Pemeliharaan & Pemindaian",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            "Pindai ulang folder Pictures/SoftRun dan Music/SoftRun jika ada file baru yang belum tampil di Galeri.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                        Button(
                            onClick = { controller.refreshGallery() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("PINDAI ULANG GALERI", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { controller.resetPreviewState() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("BERSIHKAN PREVIEW BERANDA", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            SettingsSection.TENTANG -> {
                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    accentGlow = true,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(18.dp)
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
                            onClick = onOpenGithub,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Profil Pembuat")
                        }
                    }
                }

                GlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    darkMode = darkMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(18.dp)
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
    }
}
