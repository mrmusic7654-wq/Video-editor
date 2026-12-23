package com.videoeditor.ai.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.videoeditor.ai.data.DesktopStream

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopScreen(
    stream: DesktopStream?,
    shellOutput: String,
    isBusy: Boolean,
    shellBusy: Boolean,
    onConnect: (Boolean) -> Unit,
    onDisconnect: () -> Unit,
    onRunShell: (String) -> Unit
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf("gui") }
    var viewOnly by remember { mutableStateOf(false) }
    var command by remember { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Linux VPS", style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = mode == "gui",
                    onClick = { mode = "gui" },
                    label = { Text("GUI Screen") }
                )
                FilterChip(
                    selected = mode == "shell",
                    onClick = { mode = "shell" },
                    label = { Text("Shell") }
                )
            }
        }

        if (mode == "gui") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = !viewOnly,
                    onClick = { viewOnly = false },
                    label = { Text("Interactive") }
                )
                FilterChip(
                    selected = viewOnly,
                    onClick = { viewOnly = true },
                    label = { Text("View-Only") }
                )
                Button(
                    onClick = { onConnect(viewOnly) },
                    enabled = !isBusy
                ) {
                    Text(if (stream == null) "Connect Desktop" else "Reconnect")
                }
                if (stream != null) {
                    OutlinedButton(onClick = { webViewRef?.reload() }) {
                        Text("Reload")
                    }
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stream.url)))
                        }
                    }) {
                        Text("Open Browser")
                    }
                    OutlinedButton(onClick = onDisconnect) {
                        Text("Lock & Revoke")
                    }
                }
            }

            if (stream == null) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Full Cloud Linux Desktop (noVNC)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "Tap 'Connect Desktop' to wake your InstaBox VM, start its X11 desktop, and open the live interactive screen right here. Use it like a VPS — open Chromium, preview HyperFrames HTML scenes, or tweak .agents/skills/ visually. Rotate your phone sideways for more space!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.loadWithOverviewMode = true
                                settings.useWideViewPort = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                webViewClient = WebViewClient()
                                webViewRef = this
                                loadUrl(stream.url)
                            }
                        },
                        update = { view ->
                            webViewRef = view
                            if (view.url != stream.url) {
                                view.loadUrl(stream.url)
                            }
                        }
                    )
                }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    "ls -la /data/jobs" to "List Jobs",
                    "df -h /data" to "Disk",
                    "which ffmpeg chromium node agy video-editor" to "Check Tools",
                    "free -h" to "RAM"
                ).forEach { (cmd, label) ->
                    OutlinedButton(
                        onClick = { onRunShell(cmd) },
                        enabled = !shellBusy
                    ) {
                        Text(label)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text("Linux command") },
                    placeholder = { Text("ls -la /data/video-editor") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { onRunShell(command) },
                    enabled = !shellBusy && command.isNotBlank()
                ) {
                    Text(if (shellBusy) "..." else "Run")
                }
            }

            Card(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = shellOutput,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            }
        }
    }
}
