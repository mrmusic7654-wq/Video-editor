package com.videoeditor.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.videoeditor.ai.data.JobStatus
import java.util.Locale

@Composable
fun JobsScreen(
    jobs: List<JobStatus>,
    lastDownloadedPath: String?,
    onRefresh: (String) -> Unit,
    onDownload: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Render Jobs", style = MaterialTheme.typography.headlineSmall)
        if (lastDownloadedPath != null) {
            Text(
                text = "Last saved MP4: $lastDownloadedPath",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (jobs.isEmpty()) {
            Text(
                text = "No jobs yet. Paste a script on the Create tab to start your first automated edit.",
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onRefresh(job.jobId) }) {
                                Text("Refresh")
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
