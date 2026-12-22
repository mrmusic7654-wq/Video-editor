package com.videoeditor.ai.ui

import android.app.Application
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.videoeditor.ai.data.AppSettings
import com.videoeditor.ai.data.EditRequest
import com.videoeditor.ai.data.InstaBoxClient
import com.videoeditor.ai.data.InstaBoxMachine
import com.videoeditor.ai.data.JobStatus
import com.videoeditor.ai.data.SettingsStore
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
    val isBusy: Boolean = false,
    val bannerMessage: String? = null,
    val lastDownloadedPath: String? = null
)

class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SettingsStore(application)
    private val client = InstaBoxClient()
    private val controller = JobController(client)

    private val _uiState = MutableStateFlow(UiState(settings = store.load()))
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
                        bannerMessage = "Found ${list.size} machine(s)."
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = e.message)
                }
        }
    }

    fun setupCloudBox() {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isBusy = true,
                bannerMessage = "Setting up InstaBox (FFmpeg, Rust engine, Antigravity CLI, skills)..."
            )
            runCatching { controller.setupCloudBox(settings) }
                .onSuccess { machineId ->
                    val updated = settings.copy(machineId = machineId)
                    store.save(updated)
                    _uiState.value = _uiState.value.copy(
                        settings = updated,
                        isBusy = false,
                        bannerMessage = "Cloud box ready: $machineId"
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = "Setup error: ${e.message}")
                }
        }
    }

    fun submitEdit(req: EditRequest) {
        val settings = _uiState.value.settings
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isBusy = true, bannerMessage = "Uploading script to InstaBox...")
            runCatching { controller.submitJob(settings, req) }
                .onSuccess { job ->
                    _uiState.value = _uiState.value.copy(
                        jobs = listOf(job) + _uiState.value.jobs,
                        isBusy = false,
                        bannerMessage = "Launched ${job.jobId}!"
                    )
                    pollUntilDone(job.jobId)
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = "Launch error: ${e.message}")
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
                        bannerMessage = "Saved to ${file.name}"
                    )
                }
                .onFailure { e ->
                    _uiState.value = _uiState.value.copy(isBusy = false, bannerMessage = "Download error: ${e.message}")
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
        _uiState.value = _uiState.value.copy(jobs = next)
    }
}
