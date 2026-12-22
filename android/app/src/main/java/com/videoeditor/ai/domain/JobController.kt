package com.videoeditor.ai.domain

import com.videoeditor.ai.data.AppSettings
import com.videoeditor.ai.data.EditRequest
import com.videoeditor.ai.data.InstaBoxClient
import com.videoeditor.ai.data.JobStatus
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class JobController(
    private val client: InstaBoxClient = InstaBoxClient()
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun shellEscape(value: String): String =
        "'" + value.replace("'", "'\"'\"'") + "'"

    suspend fun setupCloudBox(settings: AppSettings): String {
        require(settings.instaBoxApiKey.isNotBlank()) { "Add your InstaBox API key in Settings first." }
        var machineId = settings.machineId
        if (machineId.isBlank()) {
            val existing = client.listMachines(settings.instaBoxApiKey)
            machineId = existing.firstOrNull()?.id
                ?: client.createMachine(settings.instaBoxApiKey, "ai-video-editor")
        }
        val setupUrl = "https://raw.githubusercontent.com/mrmusic7654-wq/Video-editor/${settings.repoBranch}/infra/instabox/setup.sh"
        val cmd = buildString {
            append("export REPO_BRANCH=")
            append(shellEscape(settings.repoBranch))
            append(" && ")
            append("curl -fsSL ")
            append(shellEscape(setupUrl))
            append(" | bash")
        }
        val res = client.exec(settings.instaBoxApiKey, machineId, cmd, timeoutSec = 600)
        if (res.exitCode != 0) {
            throw IllegalStateException("Setup exited ${res.exitCode}: ${res.stderr.ifBlank { res.stdout }}")
        }
        return machineId
    }

    suspend fun submitJob(settings: AppSettings, req: EditRequest): JobStatus {
        require(settings.instaBoxApiKey.isNotBlank()) { "InstaBox API key is required." }
        require(settings.machineId.isNotBlank()) { "Run 'Setup Cloud Box' or select a machine ID first." }
        require(req.script.isNotBlank()) { "Paste a script before launching an edit." }

        val jobId = "job_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val jobDir = "/data/jobs/$jobId"

        // Ensure remote directory exists (also auto-wakes an idle-paused machine!)
        client.exec(settings.instaBoxApiKey, settings.machineId, "mkdir -p $jobDir", timeoutSec = 30)

        // Upload script.txt via binary Files API
        client.uploadBytes(
            settings.instaBoxApiKey,
            settings.machineId,
            "$jobDir/script.txt",
            req.script.toByteArray(Charsets.UTF_8)
        )

        // Launch detached Antigravity -> lint -> chunked render pipeline
        val launchCmd = buildString {
            append("export EDITOR_ENGINE=").append(shellEscape(settings.engine)).append(" ")
            if (settings.geminiApiKey.isNotBlank()) {
                append("GEMINI_API_KEY=").append(shellEscape(settings.geminiApiKey)).append(" ")
            }
            append("&& bash /data/video-editor/infra/instabox/run-job.sh ")
            append(shellEscape(jobId)).append(" ")
            append(shellEscape(req.title.ifBlank { "AI Edited Video" })).append(" ")
            append(shellEscape(req.aspect)).append(" ")
            append(shellEscape(req.theme)).append(" ")
            append(req.maxChunkSec.toString())
        }
        val res = client.exec(settings.instaBoxApiKey, settings.machineId, launchCmd, timeoutSec = 60)
        if (res.exitCode != 0) {
            throw IllegalStateException("Launch failed (${res.exitCode}): ${res.stderr.ifBlank { res.stdout }}")
        }

        return JobStatus(
            jobId = jobId,
            state = "planning",
            phaseMessage = "Started via ${settings.engine}",
            progressPct = 5.0
        )
    }

    suspend fun pollStatus(settings: AppSettings, jobId: String): JobStatus {
        val cmd = "bash /data/video-editor/infra/instabox/job-status.sh ${shellEscape(jobId)}"
        val res = client.exec(settings.instaBoxApiKey, settings.machineId, cmd, timeoutSec = 30)
        if (res.exitCode != 0) {
            throw IllegalStateException("Status check failed: ${res.stderr}")
        }
        return json.decodeFromString(JobStatus.serializer(), res.stdout.trim())
    }

    suspend fun downloadVideo(settings: AppSettings, jobId: String, outputDir: File): File {
        val dest = File(outputDir, "$jobId.mp4")
        return client.downloadFile(
            settings.instaBoxApiKey,
            settings.machineId,
            "/data/jobs/$jobId/output.mp4",
            dest
        )
    }
}
