package com.videoeditor.ai.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SettingsStore(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "video_editor_secrets",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun load(): AppSettings = AppSettings(
        instaBoxApiKey = prefs.getString(KEY_INSTABOX, "") ?: "",
        geminiApiKey = prefs.getString(KEY_GEMINI, "") ?: "",
        machineId = prefs.getString(KEY_MACHINE_ID, "") ?: "",
        repoBranch = prefs.getString(KEY_BRANCH, "arena/9eb5e323-video-editor")
            ?: "arena/9eb5e323-video-editor",
        engine = prefs.getString(KEY_ENGINE, "antigravity") ?: "antigravity"
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_INSTABOX, settings.instaBoxApiKey.trim())
            .putString(KEY_GEMINI, settings.geminiApiKey.trim())
            .putString(KEY_MACHINE_ID, settings.machineId.trim())
            .putString(KEY_BRANCH, settings.repoBranch.trim().ifEmpty { "arena/9eb5e323-video-editor" })
            .putString(KEY_ENGINE, settings.engine.trim().ifEmpty { "antigravity" })
            .apply()
    }

    companion object {
        private const val KEY_INSTABOX = "instabox_api_key"
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_MACHINE_ID = "instabox_machine_id"
        private const val KEY_BRANCH = "repo_branch"
        private const val KEY_ENGINE = "editor_engine"
    }
}
