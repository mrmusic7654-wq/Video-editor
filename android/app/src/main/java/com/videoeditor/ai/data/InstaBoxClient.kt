package com.videoeditor.ai.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

class InstaBoxClient(
    private val baseUrl: String = "https://api.instabox.sh"
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val octetMedia = "application/octet-stream".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    private fun authRequest(apiKey: String, url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("X-API-Key", apiKey)

    suspend fun listMachines(apiKey: String): List<InstaBoxMachine> = withContext(Dispatchers.IO) {
        val req = authRequest(apiKey, "$baseUrl/v1/machines").get().build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("InstaBox listMachines failed (${resp.code}): $body")
            }
            val parsed = json.parseToJsonElement(body)
            val arr: JsonArray = when (parsed) {
                is JsonArray -> parsed
                is JsonObject -> parsed["machines"]?.jsonArray ?: parsed["data"]?.jsonArray ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            arr.mapNotNull { item ->
                val obj = item.jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                InstaBoxMachine(
                    id = id,
                    name = obj["name"]?.jsonPrimitive?.contentOrNull ?: id,
                    state = obj["state"]?.jsonPrimitive?.contentOrNull ?: obj["status"]?.jsonPrimitive?.contentOrNull ?: "unknown",
                    template = obj["template"]?.jsonPrimitive?.contentOrNull ?: ""
                )
            }
        }
    }

    suspend fun createMachine(apiKey: String, name: String): String = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("name", name)
            put("template", "agent-browser")
        }.toString()
        val req = authRequest(apiKey, "$baseUrl/v1/machines")
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .post(payload.toRequestBody(jsonMedia))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("InstaBox createMachine failed (${resp.code}): $body")
            }
            val obj = json.parseToJsonElement(body).jsonObject
            obj["id"]?.jsonPrimitive?.contentOrNull
                ?: obj["machine_id"]?.jsonPrimitive?.contentOrNull
                ?: obj["machine"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
                ?: throw IllegalStateException("No machine id returned: $body")
        }
    }

    suspend fun exec(
        apiKey: String,
        machineId: String,
        cmd: String,
        timeoutSec: Int = 300
    ): ExecResponse = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("cmd", cmd)
            put("timeout", timeoutSec.coerceIn(10, 600))
        }.toString()
        val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/exec")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("InstaBox exec failed (${resp.code}): $body")
            }
            val obj = json.parseToJsonElement(body).jsonObject
            ExecResponse(
                stdout = obj["stdout"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                stderr = obj["stderr"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                exitCode = obj["exit_code"]?.jsonPrimitive?.intOrNull
                    ?: obj["exitCode"]?.jsonPrimitive?.intOrNull
                    ?: 0
            )
        }
    }

    suspend fun uploadBytes(
        apiKey: String,
        machineId: String,
        remotePath: String,
        bytes: ByteArray
    ) = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(remotePath, "UTF-8")
        val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/files?path=$encoded")
            .put(bytes.toRequestBody(octetMedia))
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val err = resp.body?.string().orEmpty()
                throw IllegalStateException("InstaBox upload failed (${resp.code}): $err")
            }
        }
    }

    suspend fun downloadFile(
        apiKey: String,
        machineId: String,
        remotePath: String,
        destination: File
    ): File = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(remotePath, "UTF-8")
        val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/files/content?path=$encoded")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val err = resp.body?.string().orEmpty()
                throw IllegalStateException("InstaBox download failed (${resp.code}): $err")
            }
            destination.parentFile?.mkdirs()
            resp.body?.byteStream()?.use { input ->
                destination.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException("Empty file response")
        }
        destination
    }
}
