
package com.softrun.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SoftRunApp()
        }
    }
}

@Composable
fun SoftRunApp() {
    var darkMode by rememberSaveable { mutableStateOf(true) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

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
                        icon = {
                            Text("🏠")
                        },
                        label = { Text("Beranda") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = {
                            NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = {
                            Text("🖼️")
                        },
                        label = { Text("Galeri") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = {
                            NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = {
                            Text("⚙️")
                        },
                        label = { Text("Pengaturan") }
                    )
                }
            }
        ) { padding ->
            when (selectedTab) {
                0 -> HomeScreen(Modifier.padding(padding))
                1 -> GalleryScreen(Modifier.padding(padding))
                2 -> SettingsScreen(
                    darkMode = darkMode,
                    onDarkModeChange = { darkMode = it },
                    modifier = Modifier.padding(padding)
                )
            }
        }
    }
}

@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    var link by rememberSaveable { mutableStateOf("") }
    var platform by rememberSaveable { mutableStateOf("") }
    var processed by rememberSaveable { mutableStateOf(false) }
    var quality by rememberSaveable { mutableStateOf("720p") }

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
                "All-in-One Media Downloader",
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
                "Tempel tautan video atau musik di bawah ini.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedTextField(
            value = link,
            onValueChange = {
                link = it
                processed = false
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Tautan media") },
            placeholder = { Text("https://...") },
            leadingIcon = {
                ,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Tautan media") },
            placeholder = { Text("https://...") },
            leadingIcon = {
                Text("🔗")
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp)
        )

        Button(
            onClick = {
                val host = try {
                    Uri.parse(link.trim()).host ?: ""
                } catch (e: Exception) {
                    ""
                }

                platform = when {
                    host.contains("tiktok.com") -> "TikTok"
                    host.contains("instagram.com") -> "Instagram"
                    host.contains("youtube.com") ||
                    host.contains("youtu.be") -> "YouTube"
                    else -> ""
                }

                processed = link.trim().startsWith("https://") &&
                    platform.isNotEmpty()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("PROSES LINK", fontWeight = FontWeight.Bold)
        }

        if (processed) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "Hasil Deteksi",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text("Platform: $platform")
                    Text("Tautan berhasil dikenali.")

                    HorizontalDivider()

                    Text(
                        "Resolusi Video",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("1080p", "720p", "480p").forEach {
                            FilterChip(
                                selected = quality == it,
                                onClick = { quality = it },
                                label = { Text(it) }
                            )
                        }
                    }

                    Text("Format video: MP4")
                    Text("Format audio: MP3")

                    Text(
                        "Ini masih tampilan demo. Belum terhubung ke sumber media.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        } else if (link.isNotBlank()) {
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
fun GalleryScreen(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Text(
                 "⬇️",
                style = 
                    MaterialTheme.typography.displayLarge
            )

        Spacer(Modifier.height(16.dp))

        Text(
            "Galeri Download",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Text(
            "Hasil download akan muncul di sini.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(8.dp))

        Text(
            "Belum ada file tersimpan.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
fun SettingsScreen(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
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
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "Tentang SoftRun",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text("Versi aplikasi: 1.0")
                Text(
                    "Simple and clean media downloader interface.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
