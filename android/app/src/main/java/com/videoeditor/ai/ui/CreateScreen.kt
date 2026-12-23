package com.videoeditor.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.videoeditor.ai.data.EditRequest

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateScreen(
    isBusy: Boolean,
    engine: String,
    onLaunch: (EditRequest) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var script by remember { mutableStateOf("") }
    var aspect by remember { mutableStateOf("16:9") }
    var theme by remember { mutableStateOf("editorial-dark") }
    var videoType by remember { mutableStateOf("documentary") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "New AI Edit",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            text = "Engine: $engine • Paste your script and let Antigravity plan chapters, HyperFrames scenes, captions, and QA checks.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Video Title") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("16:9" to "YouTube 16:9", "9:16" to "Vertical 9:16").forEach { (value, label) ->
                FilterChip(
                    selected = aspect == value,
                    onClick = { aspect = value },
                    label = { Text(label) }
                )
            }
        }

        Text("Video Type", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                "documentary", "essay", "tutorial", "news",
                "listicle", "product-ad", "podcast", "case-study", "shorts"
            ).forEach { vt ->
                FilterChip(
                    selected = videoType == vt,
                    onClick = {
                        videoType = vt
                        if (vt == "shorts") aspect = "9:16"
                    },
                    label = { Text(vt) }
                )
            }
        }

        Text("Visual Theme", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("editorial-dark", "studio-warm", "newsroom-bold", "minimal-light").forEach { preset ->
                FilterChip(
                    selected = theme == preset,
                    onClick = { theme = preset },
                    label = { Text(preset.substringBefore("-")) }
                )
            }
        }

        OutlinedTextField(
            value = script,
            onValueChange = { script = it },
            label = { Text("Script (use # headings & [VISUAL CUES])") },
            placeholder = {
                Text("# Hook\nMost people edit video the slow way [SHOW: animated title card].\n\n# The Pipeline\nHere is how Antigravity automates every cut...")
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp),
            maxLines = 20
        )

        Button(
            onClick = {
                onLaunch(
                    EditRequest(
                        title = title.ifBlank { "AI Edited Video" },
                        script = script,
                        aspect = aspect,
                        theme = theme,
                        videoType = videoType
                    )
                )
            },
            enabled = !isBusy && script.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isBusy) "Working..." else "Edit & Render on InstaBox")
        }
    }
}
