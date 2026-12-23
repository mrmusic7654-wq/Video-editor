package com.videoeditor.ai.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.videoeditor.ai.data.JobStatus
import java.io.File
import java.util.Locale

private fun openVideoIntent(context: Context, path: String, share: Boolean) {
    val file = File(path)
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = if (share) {
        Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, if (share) "Share Video" else "Play Video"))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JobsScreen(
    jobs: List<JobStatus>,
    lastDownloadedPath: String?,
    activeLogTitle: String?,
    activeLogText: String?,
    isBusy: Boolean,
    onSyncCloud: () -> Unit,
    onRefresh: (String) -> Unit,
    onViewLog: (String) -> Unit,
    onDismissLog: () -> Unit,
    onDownload: (String) -> Unit
) {
    val context = LocalContext.current

    if (activeLogTitle != null && activeLogText != null) {
        AlertDialog(
            onDismissRequest = onDismissLog,
            title = { Text(activeLogTitle) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = activeLogText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissLog) { Text("Close") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Render Jobs", style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = onSyncCloud, enabled = !isBusy) {
                Text("Sync Cloud")
            }
        }

        if (lastDownloadedPath != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Saved MP4: ${File(lastDownloadedPath).name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { openVideoIntent(context, lastDownloadedPath, share = false) }) {
                            Text("Play")
                        }
                        OutlinedButton(onClick = { openVideoIntent(context, lastDownloadedPath, share = true) }) {
                            Text("Share")
                        }
                    }
                }
            }
        }

        if (jobs.isEmpty()) {
            Text(
                text = "No jobs yet. Paste a script on Create or tap 'Sync Cloud' to recover jobs from InstaBox.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(jobs, key = { it.jobId }) { job ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(job.jobId, style = MaterialTheme.typography.titleMedium)
                            Text(
                                job.state.uppercase(Locale.ROOT),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (job.state == "failed") {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                        Text(
                            job.phaseMessage.ifBlank { "In progress" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val metaParts = buildList {
                            job.engineUsed?.let { add("Engine: $it") }
                            job.rendererUsed?.let { add("Render: $it") }
                            if (job.skillsLoaded.isNotEmpty()) add("Skills: ${job.skillsLoaded.size}")
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                metaParts.joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (job.engineUsed == "bootstrap-fallback") {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                        job.fallbackReason?.takeIf { it.isNotBlank() && it != "null" }?.let { reason ->
                            Text(
                                "Fallback reason: $reason",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (job.progressPct / 100.0).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (job.totalChunks > 0) {
                            Text(
                                "Chunks: ${job.completedChunks}/${job.totalChunks} (${job.progressPct.toInt()}%)",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        job.error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedButton(onClick = { onRefresh(job.jobId) }) {
                                Text("Refresh")
                            }
                            OutlinedButton(onClick = { onViewLog(job.jobId) }) {
                                Text("View Log")
                            }
                            if (job.state == "completed") {
                                Button(onClick = { onDownload(job.jobId) }) {
                                    Text("Download MP4")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
