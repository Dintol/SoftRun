
package com.softrun.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    var link by rememberSaveable { mutableStateOf("") }
    var platform by rememberSaveable { mutableStateOf("") }
    var processed by rememberSaveable { mutableStateOf(false) }
    var quality by rememberSaveable { mutableStateOf("720p") }

    val colors = if (darkMode) {
        darkColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF9575FF),
            secondary = androidx.compose.ui.graphics.Color(0xFFB39DDB)
        )
    } else {
        lightColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF6741C6)
        )
    }

    MaterialTheme(colorScheme = colors) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            "SoftRun",
                            fontSize = 30.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                        )
                        Text("All-in-One Media Downloader")
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Dark")
                        Switch(
                            checked = darkMode,
                            onCheckedChange = { darkMode = it }
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    "Download Media",
                    style = MaterialTheme.typography.headlineSmall
                )

                Text(
                    "Tempel link video atau musik di bawah ini."
                )

                OutlinedTextField(
                    value = link,
                    onValueChange = {
                        link = it
                        processed = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Tempel link di sini") },
                    placeholder = {
                        Text("https://...")
                    },
                    singleLine = true
                )

                Button(
                    onClick = {
                        val host = try {
                            Uri.parse(link.trim()).host ?: ""
                        } catch (e: Exception) {
                            ""
                        }

                        platform = when {
                            host.contains("tiktok.com") ->
                                "TikTok"
                            host.contains("instagram.com") ->
                                "Instagram"
                            host.contains("youtube.com") ||
                            host.contains("youtu.be") ->
                                "YouTube"
                            else -> ""
                        }

                        processed = link.trim().startsWith("https://") &&
                            platform.isNotEmpty()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("PROSES LINK")
                }

                if (processed) {
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Hasil Deteksi",
                                style = MaterialTheme.typography.titleLarge
                            )

                            Text("Platform: $platform")
                            Text("Link berhasil dikenali.")

                            HorizontalDivider()

                            Text(
                                "Pilih Resolusi Video",
                                style = MaterialTheme.typography.titleMedium
                            )

                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(8.dp)
                            ) {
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
                                "Pilihan ini masih berupa demo. " +
                                "Belum terhubung ke sumber media."
                            )
                        }
                    }
                } else if (link.isNotBlank()) {
                    Text(
                        "Link belum dikenali atau formatnya tidak valid.",
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                HorizontalDivider()

                Text(
                    "SoftRun v1.0",
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
