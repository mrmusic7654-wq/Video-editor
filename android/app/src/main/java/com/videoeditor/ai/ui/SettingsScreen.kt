package com.videoeditor.ai.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.videoeditor.ai.data.AppSettings
import com.videoeditor.ai.data.InstaBoxMachine
import com.videoeditor.ai.data.SetupStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    machines: List<InstaBoxMachine>,
    setupStatus: SetupStatus?,
    isBusy: Boolean,
    onSave: (AppSettings) -> Unit,
    onRefreshMachines: () -> Unit,
    onTestConnection: () -> Unit,
    onSetupCloudBox: () -> Unit
) {
    var instaBoxKey by remember(settings.instaBoxApiKey) { mutableStateOf(settings.instaBoxApiKey) }
    var geminiKey by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var machineId by remember(settings.machineId) { mutableStateOf(settings.machineId) }
    var repoBranch by remember(settings.repoBranch) { mutableStateOf(settings.repoBranch) }
    var engine by remember(settings.engine) { mutableStateOf(settings.engine) }
    var showInstaBoxKey by remember { mutableStateOf(false) }
    var showGeminiKey by remember { mutableStateOf(false) }

    fun currentSettings() = AppSettings(
        instaBoxApiKey = instaBoxKey,
        geminiApiKey = geminiKey,
        machineId = machineId,
        repoBranch = repoBranch,
        engine = engine
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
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
            visualTransformation = if (showInstaBoxKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showInstaBoxKey = !showInstaBoxKey }) {
                    Icon(
                        imageVector = if (showInstaBoxKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = "Toggle InstaBox API key visibility"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        OutlinedTextField(
            value = geminiKey,
            onValueChange = { geminiKey = it },
            label = { Text("Gemini API Key") },
            visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showGeminiKey = !showGeminiKey }) {
                    Icon(
                        imageVector = if (showGeminiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = "Toggle Gemini API key visibility"
                    )
                }
            },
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
            listOf("antigravity", "gemini-direct", "antigravity-sdk", "bootstrap").forEach { opt ->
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
                    val tpl = if (m.template.isNotBlank()) " • ${m.template}" else ""
                    Text("${m.name} (${m.id}) — ${m.state}$tpl")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onSave(currentSettings()) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Save Keys")
            }
            OutlinedButton(
                onClick = {
                    onSave(currentSettings())
                    onRefreshMachines()
                },
                enabled = !isBusy,
                modifier = Modifier.weight(1f)
            ) {
                Text("Find Box")
            }
        }

        OutlinedButton(
            onClick = {
                onSave(currentSettings())
                onTestConnection()
            },
            enabled = !isBusy && instaBoxKey.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Test Connection")
        }

        Button(
            onClick = {
                onSave(currentSettings())
                onSetupCloudBox()
            },
            enabled = !isBusy && instaBoxKey.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isBusy) "Working..." else "Setup Cloud Box (One-Tap)")
        }

        setupStatus?.let { st ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Setup: ${st.step.ifBlank { st.state }}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            st.state.uppercase(java.util.Locale.ROOT),
                            color = when (st.state) {
                                "failed" -> MaterialTheme.colorScheme.error
                                "completed" -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.secondary
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (st.progressPct / 100.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(st.message, style = MaterialTheme.typography.bodySmall)
                    st.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (st.logTail.isNotBlank()) {
                        Text(
                            text = st.logTail,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
