package com.videoeditor.ai.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class InstaBoxMachine(
    val id: String,
    val name: String = "",
    val state: String = "unknown",
    val template: String = "",
    val autoSuspendedAt: String? = null,
    val oomKills: Int = 0
)

@Serializable
data class DesktopStream(
    val url: String,
    val expiresAt: String? = null,
    val viewOnly: Boolean = false
)

@Serializable
data class ExecResponse(
    val stdout: String = "",
    val stderr: String = "",
    @SerialName("exit_code")
    val exitCode: Int = 0,
    val timedOut: Boolean = false,
    val oomKilled: Boolean = false
)

@Serializable
data class SetupStatus(
    val state: String = "idle",
    val step: String = "",
    @SerialName("progress_pct")
    val progressPct: Double = 0.0,
    val message: String = "",
    val error: String? = null,
    val logTail: String = ""
)

@Serializable
data class ChunkProgress(
    val id: String = "",
    val index: Int = 0,
    @SerialName("start_sec")
    val startSec: Double = 0.0,
    @SerialName("end_sec")
    val endSec: Double = 0.0,
    val state: String = "pending",
    @SerialName("output_path")
    val outputPath: String? = null,
    val error: String? = null
)

@Serializable
data class JobStatus(
    @SerialName("job_id")
    val jobId: String,
    val state: String = "queued",
    @SerialName("phase_message")
    val phaseMessage: String = "",
    @SerialName("progress_pct")
    val progressPct: Double = 0.0,
    @SerialName("total_chunks")
    val totalChunks: Int = 0,
    @SerialName("completed_chunks")
    val completedChunks: Int = 0,
    @SerialName("output_mp4")
    val outputMp4: String? = null,
    val error: String? = null,
    @SerialName("engine_used")
    val engineUsed: String? = null,
    @SerialName("renderer_used")
    val rendererUsed: String? = null,
    @SerialName("fallback_reason")
    val fallbackReason: String? = null,
    @SerialName("skills_loaded")
    val skillsLoaded: List<String> = emptyList(),
    val chunks: List<ChunkProgress> = emptyList()
)

data class AppSettings(
    val instaBoxApiKey: String = "",
    val geminiApiKey: String = "",
    val machineId: String = "",
    val repoBranch: String = "arena/9eb5e323-video-editor",
    val engine: String = "antigravity"
)

data class EditRequest(
    val title: String,
    val script: String,
    val aspect: String = "16:9",
    val theme: String = "editorial-dark",
    val videoType: String = "documentary",
    val maxChunkSec: Int = 90
)
