package com.videoeditor.ai.domain

import com.videoeditor.ai.data.AppSettings
import com.videoeditor.ai.data.EditRequest
import com.videoeditor.ai.data.InstaBoxClient
import com.videoeditor.ai.data.InstaBoxMachine
import com.videoeditor.ai.data.JobStatus
import com.videoeditor.ai.data.SetupStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import java.util.UUID

class JobController(
    private val client: InstaBoxClient = InstaBoxClient()
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun shellEscape(value: String): String =
        "'" + value.replace("'", "'\"'\"'") + "'"

    suspend fun testConnection(settings: AppSettings): InstaBoxMachine {
        require(settings.instaBoxApiKey.isNotBlank()) { "Add your InstaBox API key first." }
        val machineId = settings.machineId.ifBlank {
            val list = client.listMachines(settings.instaBoxApiKey)
            list.firstOrNull()?.id
                ?: throw IllegalStateException("No InstaBox machine found yet. Tap 'Setup Cloud Box' to create one.")
        }
        return client.getMachine(settings.instaBoxApiKey, machineId)
    }

    /**
     * Ensures a machine exists & is running, then launches setup.sh DETACHED
     * so InstaBox's 600s exec cap never kills a first-time Rust build.
     */
    suspend fun startCloudBoxSetup(settings: AppSettings): String {
        require(settings.instaBoxApiKey.isNotBlank()) { "Add your InstaBox API key in Settings first." }
        var machineId = settings.machineId.trim()
        if (machineId.isBlank()) {
            val existing = client.listMachines(settings.instaBoxApiKey)
            machineId = existing.firstOrNull()?.id
                ?: client.createMachine(settings.instaBoxApiKey, "ai-video-editor")
        }

        // Wait until machine is fully running (handles paused, auto-suspended, stopped, starting).
        client.ensureRunning(settings.instaBoxApiKey, machineId)

        val setupUrl = "https://raw.githubusercontent.com/mrmusic7654-wq/Video-editor/${settings.repoBranch}/infra/instabox/setup.sh"
        val launchSetupCmd = buildString {
            append("mkdir -p /data && ")
            append("curl -fsSL ").append(shellEscape(setupUrl)).append(" -o /data/setup.sh && ")
            append("chmod +x /data/setup.sh && ")
            append("nohup env REPO_BRANCH=").append(shellEscape(settings.repoBranch))
            append(" SETUP_STATUS_FILE=/data/setup-status.json ")
            append("bash /data/setup.sh > /data/setup.log 2>&1 < /dev/null & ")
            append("echo \$!")
        }

        val res = client.exec(settings.instaBoxApiKey, machineId, launchSetupCmd, timeoutSec = 60)
        if (res.exitCode != 0) {
            throw IllegalStateException("Failed to launch setup (${res.exitCode}): ${res.stderr.ifBlank { res.stdout }}")
        }
        return machineId
    }

    suspend fun pollSetupStatus(settings: AppSettings, machineId: String): SetupStatus {
        val cmd = """
            if [ -f /data/setup-status.json ]; then
              cat /data/setup-status.json
            else
              echo '{"state":"running","step":"init","progress_pct":2,"message":"Downloading setup script..."}'
            fi
            echo "___LOG_TAIL___"
            if [ -f /data/setup.log ]; then
              tail -n 12 /data/setup.log
            fi
        """.trimIndent()
        val res = client.exec(settings.instaBoxApiKey, machineId, cmd, timeoutSec = 30)
        val parts = res.stdout.split("___LOG_TAIL___", limit = 2)
        val statusJson = parts.firstOrNull()?.trim().orEmpty()
        val logTail = parts.getOrNull(1)?.trim().orEmpty()

        val obj = runCatching { json.parseToJsonElement(statusJson) as? JsonObject }.getOrNull()
        val state = (obj?.get("state") as? JsonPrimitive)?.contentOrNull ?: "running"
        val step = (obj?.get("step") as? JsonPrimitive)?.contentOrNull ?: ""
        val pct = (obj?.get("progress_pct") as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val msg = (obj?.get("message") as? JsonPrimitive)?.contentOrNull ?: "Working..."
        val err = (obj?.get("error") as? JsonPrimitive)?.contentOrNull

        return SetupStatus(
            state = state,
            step = step,
            progressPct = pct,
            message = msg,
            error = err,
            logTail = logTail
        )
    }

    suspend fun submitJob(settings: AppSettings, req: EditRequest): JobStatus {
        require(settings.instaBoxApiKey.isNotBlank()) { "InstaBox API key is required." }
        require(settings.machineId.isNotBlank()) { "Run 'Setup Cloud Box' or select a machine ID first." }
        require(req.script.isNotBlank()) { "Paste a script before launching an edit." }

        client.ensureRunning(settings.instaBoxApiKey, settings.machineId)

        val jobId = "job_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val jobDir = "/data/jobs/$jobId"

        client.exec(settings.instaBoxApiKey, settings.machineId, "mkdir -p $jobDir", timeoutSec = 30)
        client.acquireLease(settings.instaBoxApiKey, settings.machineId, jobId)

        client.uploadBytes(
            settings.instaBoxApiKey,
            settings.machineId,
            "$jobDir/script.txt",
            req.script.toByteArray(Charsets.UTF_8)
        )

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
            append(req.maxChunkSec.toString()).append(" ")
            append(shellEscape(req.videoType))
        }
        val res = client.exec(settings.instaBoxApiKey, settings.machineId, launchCmd, timeoutSec = 60)
        if (res.exitCode != 0) {
            client.releaseLease(settings.instaBoxApiKey, settings.machineId, jobId)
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
        val status = json.decodeFromString(JobStatus.serializer(), res.stdout.trim())
        if (status.state == "completed" || status.state == "failed") {
            client.releaseLease(settings.instaBoxApiKey, settings.machineId, jobId)
        }
        return status
    }

    suspend fun fetchWorkerLog(settings: AppSettings, jobId: String): String {
        val esc = shellEscape(jobId)
        val cmd = """
            echo "=== worker.log ==="
            tail -n 45 /data/jobs/$esc/worker.log 2>/dev/null || echo 'No worker.log yet.'
            if [ -f /data/jobs/$esc/antigravity.stderr.log ]; then
              echo ""
              echo "=== antigravity.stderr.log ==="
              tail -n 20 /data/jobs/$esc/antigravity.stderr.log
            fi
            if [ -f /data/jobs/$esc/gemini-director.json ]; then
              echo ""
              echo "=== gemini-director.json ==="
              head -c 1000 /data/jobs/$esc/gemini-director.json
            fi
        """.trimIndent()
        val res = client.exec(settings.instaBoxApiKey, settings.machineId, cmd, timeoutSec = 30)
        return res.stdout.ifBlank { res.stderr.ifBlank { "No log output yet." } }
    }

    suspend fun syncJobsFromCloud(settings: AppSettings): List<JobStatus> {
        require(settings.instaBoxApiKey.isNotBlank() && settings.machineId.isNotBlank()) {
            "Configure InstaBox API key & Machine ID first."
        }
        client.ensureRunning(settings.instaBoxApiKey, settings.machineId)
        val cmd = """
            if [ -x /data/video-editor/infra/instabox/list-jobs.sh ]; then
              bash /data/video-editor/infra/instabox/list-jobs.sh
            else
              echo '[]'
            fi
        """.trimIndent()
        val res = client.exec(settings.instaBoxApiKey, settings.machineId, cmd, timeoutSec = 30)
        val raw = res.stdout.trim().ifBlank { "[]" }
        return runCatching { json.decodeFromString<List<JobStatus>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun downloadVideo(settings: AppSettings, jobId: String, outputDir: File): File {
        client.ensureRunning(settings.instaBoxApiKey, settings.machineId)
        val dest = File(outputDir, "$jobId.mp4")
        return client.downloadFile(
            settings.instaBoxApiKey,
            settings.machineId,
            "/data/jobs/$jobId/output.mp4",
            dest
        )
    }
}
