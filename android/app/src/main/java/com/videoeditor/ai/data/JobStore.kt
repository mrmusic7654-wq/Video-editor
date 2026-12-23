package com.videoeditor.ai.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class JobStore(context: Context) {
    private val prefs = context.getSharedPreferences("video_editor_jobs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): List<JobStatus> {
        val raw = prefs.getString(KEY_JOBS, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<JobStatus>>(raw)
        }.getOrDefault(emptyList())
    }

    fun save(jobs: List<JobStatus>) {
        val trimmed = jobs.take(50)
        runCatching {
            prefs.edit().putString(KEY_JOBS, json.encodeToString(trimmed)).apply()
        }
    }

    companion object {
        private const val KEY_JOBS = "saved_jobs_json"
    }
}
