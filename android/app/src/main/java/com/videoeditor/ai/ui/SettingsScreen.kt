package com.videoeditor.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.videoeditor.ai.data.AppSettings
import com.videoeditor.ai.data.InstaBoxMachine

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    machines: List<InstaBoxMachine>,
    isBusy: Boolean,
    onSave: (AppSettings) -> Unit,
    onRefreshMachines: () -> Unit,
    onSetupCloudBox: () -> Unit
) {
    var instaBoxKey by remember(settings.instaBoxApiKey) { mutableStateOf(settings.instaBoxApiKey) }
    var geminiKey by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var machineId by remember(settings.machineId) { mutableStateOf(settings.machineId) }
    var repoBranch by remember(settings.repoBranch) { mutableStateOf(settings.repoBranch) }
    var engine by remember(settings.engine) { mutableStateOf(settings.engine) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Cloud & AI Keys", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Stored locally in Android EncryptedSharedPreferences. Never committed to GitHub.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = instaBoxKey,
            onValueChange = { instaBoxKey = it },
            label = { Text("InstaBox API Key (ibk_...)") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = geminiKey,
            onValueChange = { geminiKey = it },
            label = { Text("Gemini API Key") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = machineId,
            onValueChange = { machineId = it },
            label = { Text("InstaBox Machine ID (auto-filled if blank)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = repoBranch,
            onValueChange = { repoBranch = it },
            label = { Text("Worker Repo Branch") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Text("Director Engine", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("antigravity", "antigravity-sdk", "bootstrap").forEach { opt ->
                FilterChip(
                    selected = engine == opt,
                    onClick = { engine = opt },
                    label = { Text(opt) }
                )
            }
        }

        if (machines.isNotEmpty()) {
            Text("Detected Machines", style = MaterialTheme.typography.labelLarge)
            machines.forEach { m ->
                OutlinedButton(
                    onClick = { machineId = m.id },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${m.name} (${m.id}) — ${m.state}")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    onSave(
                        AppSettings(
                            instaBoxApiKey = instaBoxKey,
                            geminiApiKey = geminiKey,
                            machineId = machineId,
                            repoBranch = repoBranch,
                            engine = engine
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Save Keys")
            }
            OutlinedButton(
                onClick = onRefreshMachines,
                enabled = !isBusy,
                modifier = Modifier.weight(1f)
            ) {
                Text("Find Box")
            }
        }

        Button(
            onClick = {
                onSave(
                    AppSettings(
                        instaBoxApiKey = instaBoxKey,
                        geminiApiKey = geminiKey,
                        machineId = machineId,
                        repoBranch = repoBranch,
                        engine = engine
                    )
                )
                onSetupCloudBox()
            },
            enabled = !isBusy && instaBoxKey.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isBusy) "Setting up..." else "Setup Cloud Box (One-Tap)")
        }
    }
}
