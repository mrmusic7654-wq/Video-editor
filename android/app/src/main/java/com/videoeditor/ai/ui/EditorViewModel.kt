package com.videoeditor.ai.ui

import android.app.Application
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.videoeditor.ai.data.AppSettings
import com.videoeditor.ai.data.DesktopStream
import com.videoeditor.ai.data.EditRequest
import com.videoeditor.ai.data.InstaBoxClient
import com.videoeditor.ai.data.InstaBoxMachine
import com.videoeditor.ai.data.JobStatus
import com.videoeditor.ai.data.JobStore
import com.videoeditor.ai.data.SettingsStore
import com.videoeditor.ai.data.SetupStatus
import com.videoeditor.ai.domain.JobController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class UiState(
    val settings: AppSettings = AppSettings(),
    val machines: List<InstaBoxMachine> = emptyList(),
    val jobs: List<JobStatus> = emptyList(),
    val setupStatus: SetupStatus? = null,
    val isBusy: Boolean = false,
    val bannerMessage: String? = null,
    val lastDownloadedPath: String? = null,
    val activeLogTitle: String? = null,
    val activeLogText: String? = null,
    val desktopStream: DesktopStream? = null,
    val shellOutput: String = "Ready. Run any Linux command on your InstaBox VPS.",
    val shellBusy: Boolean = false
)

class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SettingsStore(application)
    private val jobStore = JobStore(application)
    private val client = InstaBoxClient()
    private val controller = JobController(client)

    private val _uiState = MutableStateFlow(
        UiState(
            settings = store.load(),
            jobs = jobStore.load()
        )
    )
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    fun saveSettings(settings: AppSettings) {
        store.save(settings)
        _uiState.value = _uiState.value.copy(
            settings = settings,
            bannerMessage = "Settings saved securely."
        )
    }

    fun clearBanner() {
        _uiState.value = _uiState.value.copy(bannerMessage = null)
    }

    fun dismissLog() {
        _uiState.value = _uiState.value.copy(activeLogTitle = null, activeLogText = null)
    }

    fun refreshMachines() {
        val settings = _uiState.value.settings
        if (settings.instaBoxApiKey.isBlank()) {
            _uiState.value = _uiState.value.copy(bannerMessage = "Enter your InstaBox API key first.")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, bannerMessage = "Loading InstaBox machines...")
            runCatching { client.listMachines(settings.instaBoxApiKey) }
                .onSuccess { list ->
                    val updatedSettings = if (settings.machineId.isBlank() && list.isNotEmpty()) {
                        settings.copy(machineId = list.first().id).also { store.save(it) }
                    } else settings
                    _uiState.value = _uiState.value.copy(
                        settings = updatedSettings,
                        machines = list,
                        isBusy = false,
                        bannerMessage = if (list.isEmpty()) {
                            "No machines yet. Tap 'Setup Cloud Box' to create one."
                        } else {
                            "Found ${list.size} machine(s)."
                        }
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = e.message)
                }
        }
    }

    fun testConnection() {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, bannerMessage = "Checking InstaBox connection...")
            runCatching { controller.testConnection(settings) }
                .onSuccess { machine ->
                    val updated = settings.copy(machineId = machine.id).also { store.save(it) }
                    val oomNote = if (machine.oomKills > 0) " • OOM kills: ${machine.oomKills}" else ""
                    _uiState.value = _uiState.value.copy(
                        settings = updated,
                        isBusy = false,
                        bannerMessage = "Connected: ${machine.name} (${machine.state})$oomNote"
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = "Connection failed: ${e.message}")
                }
        }
    }

    fun setupCloudBox() {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isBusy = true,
                setupStatus = SetupStatus(
                    state = "running",
                    step = "init",
                    progressPct = 2.0,
                    message = "Connecting and waking InstaBox..."
                )
            )
            runCatching { controller.startCloudBoxSetup(settings) }
                .onSuccess { machineId ->
                    val updated = settings.copy(machineId = machineId)
                    store.save(updated)
                    _uiState.value = _uiState.value.copy(
                        settings = updated,
                        bannerMessage = "Setup launched on $machineId. Tracking live progress..."
                    )
                    pollSetupUntilDone(updated, machineId)
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(
                        isBusy = false,
                        setupStatus = SetupStatus(
                            state = "failed",
                            step = "error",
                            progressPct = 0.0,
                            message = e.message ?: "Setup failed",
                            error = e.message
                        ),
                        bannerMessage = "Setup error: ${e.message}"
                    )
                }
        }
    }

    private fun pollSetupUntilDone(settings: AppSettings, machineId: String) {
        viewModelScope.launch {
            repeat(180) {
                delay(4000)
                val status = runCatching { controller.pollSetupStatus(settings, machineId) }.getOrNull()
                    ?: return@repeat
                _uiState.value = _uiState.value.copy(setupStatus = status)
                if (status.state == "completed") {
                    _uiState.value = _uiState.value.copy(
                        isBusy = false,
                        bannerMessage = "Cloud box ready: $machineId"
                    )
                    return@launch
                }
                if (status.state == "failed") {
                    _uiState.value = _uiState.value.copy(
                        isBusy = false,
                        bannerMessage = "Setup failed: ${status.error ?: status.message}"
                    )
                    return@launch
                }
            }
            _uiState.value = _uiState.value.copy(
                isBusy = false,
                bannerMessage = "Setup is still running in the background. Tap 'Test Connection' in a moment."
            )
        }
    }

    fun submitEdit(req: EditRequest, onLaunched: () -> Unit) {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, bannerMessage = "Uploading script to InstaBox...")
            runCatching { controller.submitJob(settings, req) }
                .onSuccess { job ->
                    val next = listOf(job) + _uiState.value.jobs
                    jobStore.save(next)
                    _uiState.value = _uiState.value.copy(
                        jobs = next,
                        isBusy = false,
                        bannerMessage = "Launched ${job.jobId}!"
                    )
                    onLaunched()
                    pollUntilDone(job.jobId)
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = "Launch error: ${e.message}")
                }
        }
    }

    fun syncJobsFromCloud() {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, bannerMessage = "Syncing jobs from InstaBox...")
            runCatching { controller.syncJobsFromCloud(settings) }
                .onSuccess { cloudJobs ->
                    val merged = (cloudJobs + _uiState.value.jobs)
                        .distinctBy { it.jobId }
                    jobStore.save(merged)
                    _uiState.value = _uiState.value.copy(
                        jobs = merged,
                        isBusy = false,
                        bannerMessage = "Synced ${cloudJobs.size} cloud job(s)."
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = "Sync error: ${e.message}")
                }
        }
    }

    fun pollJob(jobId: String) {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            runCatching { controller.pollStatus(settings, jobId) }
                .onSuccess { updated -> replaceJob(updated) }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(bannerMessage = "Poll error: ${e.message}")
                }
        }
    }

    fun viewWorkerLog(jobId: String) {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(activeLogTitle = "Log: $jobId", activeLogText = "Loading log...")
            val log = runCatching { controller.fetchWorkerLog(settings, jobId) }
                .getOrElse { "Failed to load log: ${it.message}" }
            _uiState.value = _uiState.value.copy(activeLogText = log)
        }
    }

    private fun pollUntilDone(jobId: String) {
        viewModelScope.launch {
            repeat(240) {
                delay(5000)
                val settings = _uiState.value.settings
                val updated = runCatching { controller.pollStatus(settings, jobId) }.getOrNull()
                    ?: return@repeat
                replaceJob(updated)
                if (updated.state == "completed" || updated.state == "failed") {
                    return@launch
                }
            }
        }
    }

    fun downloadJobVideo(jobId: String) {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, bannerMessage = "Downloading $jobId.mp4...")
            val downloads = getApplication<Application>()
                .getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                ?: File(getApplication<Application>().filesDir, "videos")
            runCatching { controller.downloadVideo(settings, jobId, downloads) }
                .onSuccess { file ->
                    _uiState.value = _uiState.value.copy(
                        isBusy = false,
                        lastDownloadedPath = file.absolutePath,
                        bannerMessage = "Saved ${file.name}"
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = "Download error: ${e.message}")
                }
        }
    }

    fun connectDesktop(viewOnly: Boolean) {
        val settings = _uiState.value.settings
        if (settings.instaBoxApiKey.isBlank() || settings.machineId.isBlank()) {
            _uiState.value = _uiState.value.copy(
                bannerMessage = "Add InstaBox API key & Machine ID in Settings first."
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, bannerMessage = "Starting Linux GUI desktop...")
            runCatching {
                client.ensureRunning(settings.instaBoxApiKey, settings.machineId)
                client.startDesktop(settings.instaBoxApiKey, settings.machineId, 1280, 720)
                client.createDesktopStreamUrl(settings.instaBoxApiKey, settings.machineId, viewOnly = viewOnly, ttlSeconds = 3600)
            }.onSuccess { stream ->
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    desktopStream = stream,
                    bannerMessage = "Linux desktop connected!"
                )
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    bannerMessage = "Desktop error: ${e.message}"
                )
            }
        }
    }

    fun disconnectDesktop() {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            if (settings.instaBoxApiKey.isNotBlank() && settings.machineId.isNotBlank()) {
                client.revokeDesktopStreamUrls(settings.instaBoxApiKey, settings.machineId)
            }
            _uiState.value = _uiState.value.copy(
                desktopStream = null,
                bannerMessage = "Desktop session locked & stream link revoked."
            )
        }
    }

    fun runShellCommand(command: String) {
        val settings = _uiState.value.settings
        if (settings.instaBoxApiKey.isBlank() || settings.machineId.isBlank()) {
            _uiState.value = _uiState.value.copy(
                bannerMessage = "Configure InstaBox API key & Machine ID first."
            )
            return
        }
        if (command.isBlank()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                shellBusy = true,
                shellOutput = "$ $command\nRunning..."
            )
            runCatching {
                client.ensureRunning(settings.instaBoxApiKey, settings.machineId)
                client.exec(settings.instaBoxApiKey, settings.machineId, command, timeoutSec = 120)
            }.onSuccess { res ->
                val text = buildString {
                    append("$ ").append(command).append("\n")
                    if (res.stdout.isNotBlank()) append(res.stdout.trimEnd()).append("\n")
                    if (res.stderr.isNotBlank()) append("[stderr]\n").append(res.stderr.trimEnd()).append("\n")
                    append("[exit ").append(res.exitCode).append("]")
                }
                _uiState.value = _uiState.value.copy(shellBusy = false, shellOutput = text)
            }.onFailure { e ->
                _uiState.value = _uiState.value.copy(
                    shellBusy = false,
                    shellOutput = "$ $command\n[error] ${e.message}"
                )
            }
        }
    }

    private fun replaceJob(updated: JobStatus) {
        val current = _uiState.value.jobs
        val next = if (current.any { it.jobId == updated.jobId }) {
            current.map { if (it.jobId == updated.jobId) updated else it }
        } else {
            listOf(updated) + current
        }
        jobStore.save(next)
        _uiState.value = _uiState.value.copy(jobs = next)
    }
}
