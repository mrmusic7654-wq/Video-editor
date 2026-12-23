package com.videoeditor.ai.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

class InstaBoxApiException(
    val statusCode: Int,
    val errorCode: String,
    override val message: String,
    val retryable: Boolean = false,
    val retryAfterSeconds: Long? = null
) : IllegalStateException(message)

// Safe JSON accessors: never throw "Element class JsonObject is not a JsonPrimitive".
private fun JsonElement?.asObj(): JsonObject? = this as? JsonObject
private fun JsonElement?.asArr(): JsonArray? = this as? JsonArray
private fun JsonElement?.asPrim(): JsonPrimitive? = this as? JsonPrimitive

private fun JsonElement?.strOrNull(): String? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> contentOrNull?.takeIf { it.isNotEmpty() }
    is JsonObject -> this["name"].asPrim()?.contentOrNull
        ?: this["id"].asPrim()?.contentOrNull
        ?: this["slug"].asPrim()?.contentOrNull
        ?: this["status"].asPrim()?.contentOrNull
        ?: this["state"].asPrim()?.contentOrNull
    else -> null
}

private fun JsonElement?.intOrNullSafe(): Int? = this.asPrim()?.intOrNull
private fun JsonElement?.longOrNullSafe(): Long? = this.asPrim()?.contentOrNull?.toLongOrNull()
private fun JsonElement?.boolOrNullSafe(): Boolean? = this.asPrim()?.booleanOrNull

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
            .header("X-API-Key", apiKey.trim())

    private fun parseApiError(statusCode: Int, body: String, headerRetryAfter: String?): InstaBoxApiException {
        val root = runCatching { json.parseToJsonElement(body).asObj() }.getOrNull()
        val errObj = root?.get("error").asObj() ?: root
        val code = errObj?.get("code").strOrNull() ?: "http_$statusCode"
        val rawMsg = errObj?.get("message").strOrNull() ?: body.take(280).ifBlank { "HTTP $statusCode" }
        val retryable = errObj?.get("retryable").boolOrNullSafe() ?: (statusCode in listOf(429, 502, 503, 504))
        val retryAfter = errObj?.get("retryAfterSeconds").longOrNullSafe()
            ?: headerRetryAfter?.trim()?.toLongOrNull()

        val friendly = when (code) {
            "missing_key", "malformed_key", "invalid_key", "expired_key", "revoked_key" ->
                "InstaBox API key rejected ($code). Check your ibk_... key in Settings."
            "missing_scope" ->
                "Your InstaBox API key is missing a required scope: $rawMsg"
            "machine_cooldown" ->
                "InstaBox machine is cooling down (${retryAfter ?: 15}s). Please wait and retry."
            "machine_not_running" ->
                "Machine is not running yet ($rawMsg)."
            "no_capacity" ->
                "InstaBox is temporarily at capacity. Retry in ${retryAfter ?: 30}s."
            "rate_limited" ->
                "Rate limited by InstaBox. Retry in ${retryAfter ?: 10}s."
            else -> "$rawMsg ($code)"
        }
        return InstaBoxApiException(statusCode, code, friendly, retryable, retryAfter)
    }

    private fun parseMachine(obj: JsonObject): InstaBoxMachine? {
        val id = obj["id"].strOrNull() ?: obj["machineId"].strOrNull() ?: return null
        val state = obj["state"].strOrNull() ?: obj["status"].strOrNull() ?: "unknown"
        val name = obj["name"].strOrNull() ?: id
        val template = obj["template"].strOrNull() ?: obj["templateId"].strOrNull() ?: ""
        val autoSuspendedAt = obj["autoSuspendedAt"].strOrNull()
        val oomKills = obj["oomKills"].intOrNullSafe() ?: 0
        return InstaBoxMachine(
            id = id,
            name = name,
            state = state,
            template = template,
            autoSuspendedAt = autoSuspendedAt,
            oomKills = oomKills
        )
    }

    suspend fun listMachines(apiKey: String): List<InstaBoxMachine> = withContext(Dispatchers.IO) {
        val req = authRequest(apiKey, "$baseUrl/v1/machines").get().build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw parseApiError(resp.code, body, resp.header("Retry-After"))
            }
            val parsed = runCatching { json.parseToJsonElement(body) }.getOrNull()
                ?: throw InstaBoxApiException(resp.code, "invalid_json", "Unexpected non-JSON response from InstaBox.")
            val arr: JsonArray = when (parsed) {
                is JsonArray -> parsed
                is JsonObject -> parsed["machines"].asArr()
                    ?: parsed["data"].asArr()
                    ?: parsed["items"].asArr()
                    ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            arr.mapNotNull { it.asObj()?.let(::parseMachine) }
        }
    }

    suspend fun getMachine(apiKey: String, machineId: String): InstaBoxMachine = withContext(Dispatchers.IO) {
        val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId").get().build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw parseApiError(resp.code, body, resp.header("Retry-After"))
            }
            val obj = json.parseToJsonElement(body).asObj()
                ?: throw InstaBoxApiException(resp.code, "invalid_json", "Invalid machine JSON.")
            val machineObj = obj["machine"].asObj() ?: obj
            parseMachine(machineObj)
                ?: throw InstaBoxApiException(resp.code, "missing_machine", "Machine response missing id: ${body.take(200)}")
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
        val (opId, machineId) = http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw parseApiError(resp.code, body, resp.header("Retry-After"))
            }
            val obj = json.parseToJsonElement(body).asObj()
                ?: throw InstaBoxApiException(resp.code, "invalid_json", "Invalid createMachine JSON.")

            // POST /v1/machines may return 202 with an operation object OR a machine object.
            val opObj = obj["operation"].asObj() ?: obj.takeIf {
                obj["type"].strOrNull() != null || obj["id"].strOrNull()?.startsWith("op_") == true
            }
            val detectedOpId = opObj?.get("id").strOrNull()
            val detectedMachineId = obj["machineId"].strOrNull()
                ?: obj["machine_id"].strOrNull()
                ?: obj["machine"].asObj()?.get("id").strOrNull()
                ?: opObj?.get("machineId").strOrNull()
                ?: opObj?.get("targetId").strOrNull()
                ?: obj["id"].strOrNull()?.takeIf { !it.startsWith("op_") }
            Pair(detectedOpId, detectedMachineId)
        }

        if (opId != null) {
            val opResult = waitForOperation(apiKey, opId)
            val finalId = opResult["machineId"].strOrNull()
                ?: opResult["result"].asObj()?.get("machineId").strOrNull()
                ?: opResult["result"].asObj()?.get("id").strOrNull()
                ?: opResult["targetId"].strOrNull()
                ?: machineId
            return@withContext finalId
                ?: throw InstaBoxApiException(200, "missing_machine_id", "Machine created via $opId, but no machine ID found.")
        }

        machineId ?: throw InstaBoxApiException(200, "missing_machine_id", "InstaBox createMachine returned no machine id.")
    }

    suspend fun waitForOperation(
        apiKey: String,
        operationId: String,
        maxWaitAttempts: Int = 18
    ): JsonObject = withContext(Dispatchers.IO) {
        repeat(maxWaitAttempts) {
            val req = authRequest(apiKey, "$baseUrl/v1/operations/$operationId?wait=20s").get().build()
            val obj = http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw parseApiError(resp.code, body, resp.header("Retry-After"))
                }
                val parsed = json.parseToJsonElement(body).asObj()
                    ?: throw InstaBoxApiException(resp.code, "invalid_json", "Invalid operation JSON.")
                parsed["operation"].asObj() ?: parsed
            }
            val state = obj["state"].strOrNull() ?: obj["status"].strOrNull() ?: "running"
            when (state.lowercase()) {
                "succeeded", "completed", "done" -> return@withContext obj
                "failed", "cancelled", "canceled", "error" -> {
                    val err = obj["error"].asObj()
                    val code = err?.get("code").strOrNull() ?: "operation_failed"
                    val msg = err?.get("message").strOrNull() ?: "Operation $operationId failed."
                    throw InstaBoxApiException(500, code, msg)
                }
                else -> delay(2000)
            }
        }
        throw InstaBoxApiException(504, "operation_timeout", "Timed out waiting for InstaBox operation $operationId.")
    }

    suspend fun wakeMachine(apiKey: String, machineId: String) = withContext(Dispatchers.IO) {
        // Per InstaBox OpenAPI: body must be {} only.
        val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/wake")
            .post("{}".toRequestBody(jsonMedia))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw parseApiError(resp.code, body, resp.header("Retry-After"))
            }
        }
    }

    private suspend fun postLifecycleAction(apiKey: String, machineId: String, action: String) =
        withContext(Dispatchers.IO) {
            val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/$action")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .post("{}".toRequestBody(jsonMedia))
                .build()
            val opId = http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw parseApiError(resp.code, body, resp.header("Retry-After"))
                }
                val obj = runCatching { json.parseToJsonElement(body).asObj() }.getOrNull()
                val opObj = obj?.get("operation").asObj() ?: obj?.takeIf {
                    obj["id"].strOrNull()?.startsWith("op_") == true
                }
                opObj?.get("id").strOrNull()
            }
            if (opId != null) {
                waitForOperation(apiKey, opId)
            }
        }

    suspend fun ensureRunning(apiKey: String, machineId: String): InstaBoxMachine {
        repeat(12) {
            val machine = try {
                getMachine(apiKey, machineId)
            } catch (e: InstaBoxApiException) {
                if (e.errorCode == "machine_cooldown") {
                    delay(((e.retryAfterSeconds ?: 10L).coerceIn(2L, 30L)) * 1000L)
                    return@repeat
                }
                throw e
            }

            when (machine.state.lowercase()) {
                "running", "ready" -> return machine
                "paused", "suspended" -> {
                    if (machine.autoSuspendedAt != null) {
                        wakeMachine(apiKey, machineId)
                    } else {
                        postLifecycleAction(apiKey, machineId, "resume")
                    }
                    delay(1500)
                }
                "stopped", "off" -> {
                    postLifecycleAction(apiKey, machineId, "start")
                    delay(2000)
                }
                "starting", "resuming", "creating", "waking", "pausing", "stopping" -> {
                    delay(3000)
                }
                else -> return machine
            }
        }
        return getMachine(apiKey, machineId)
    }

    suspend fun acquireLease(apiKey: String, machineId: String, taskId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/activity-leases/$taskId")
                    .put("{}".toRequestBody(jsonMedia))
                    .build()
                http.newCall(req).execute().close()
            }
        }
    }

    suspend fun releaseLease(apiKey: String, machineId: String, taskId: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/activity-leases/$taskId")
                    .delete()
                    .build()
                http.newCall(req).execute().close()
            }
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

        var lastErr: InstaBoxApiException? = null
        repeat(3) { attempt ->
            val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/exec")
                .post(payload.toRequestBody(jsonMedia))
                .build()
            try {
                return@withContext http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw parseApiError(resp.code, body, resp.header("Retry-After"))
                    }
                    val obj = runCatching { json.parseToJsonElement(body).asObj() }.getOrNull()
                        ?: throw InstaBoxApiException(resp.code, "invalid_json", "Invalid exec response JSON.")
                    val target = obj["result"].asObj() ?: obj
                    ExecResponse(
                        stdout = target["stdout"].strOrNull().orEmpty(),
                        stderr = target["stderr"].strOrNull().orEmpty(),
                        exitCode = target["exitCode"].intOrNullSafe()
                            ?: target["exit_code"].intOrNullSafe()
                            ?: 0,
                        timedOut = target["timedOut"].boolOrNullSafe() ?: false,
                        oomKilled = target["oomKilled"].boolOrNullSafe() ?: false
                    )
                }
            } catch (e: InstaBoxApiException) {
                lastErr = e
                if (e.errorCode == "machine_not_running" && attempt < 2) {
                    ensureRunning(apiKey, machineId)
                } else if (e.retryable && attempt < 2) {
                    val waitSec = (e.retryAfterSeconds ?: (attempt + 1) * 3L).coerceIn(1L, 30L)
                    delay(waitSec * 1000L)
                } else {
                    throw e
                }
            }
        }
        throw lastErr ?: InstaBoxApiException(500, "exec_failed", "Exec failed after retries.")
    }

    suspend fun startDesktop(
        apiKey: String,
        machineId: String,
        width: Int = 1280,
        height: Int = 720
    ) = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("action", "start")
            put("width", width)
            put("height", height)
        }.toString()
        val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/desktop")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful && resp.code != 409) {
                throw parseApiError(resp.code, body, resp.header("Retry-After"))
            }
        }
    }

    suspend fun createDesktopStreamUrl(
        apiKey: String,
        machineId: String,
        viewOnly: Boolean = false,
        ttlSeconds: Int = 3600
    ): DesktopStream = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("viewOnly", viewOnly)
            put("ttlSeconds", ttlSeconds.coerceIn(60, 86400))
        }.toString()
        val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/desktop/stream")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw parseApiError(resp.code, body, resp.header("Retry-After"))
            }
            val obj = runCatching { json.parseToJsonElement(body).asObj() }.getOrNull()
                ?: throw InstaBoxApiException(resp.code, "invalid_json", "Invalid desktop stream JSON.")
            val url = obj["url"].strOrNull()
                ?: obj["streamUrl"].strOrNull()
                ?: obj["stream"].asObj()?.get("url").strOrNull()
                ?: throw InstaBoxApiException(resp.code, "missing_url", "Desktop stream response missing url.")
            val expiresAt = obj["expiresAt"].strOrNull()
            DesktopStream(url = url, expiresAt = expiresAt, viewOnly = viewOnly)
        }
    }

    suspend fun revokeDesktopStreamUrls(apiKey: String, machineId: String) = withContext(Dispatchers.IO) {
        runCatching {
            val req = authRequest(apiKey, "$baseUrl/v1/machines/$machineId/desktop/stream")
                .delete()
                .build()
            http.newCall(req).execute().close()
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
                throw parseApiError(resp.code, err, resp.header("Retry-After"))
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
                throw parseApiError(resp.code, err, resp.header("Retry-After"))
            }
            destination.parentFile?.mkdirs()
            resp.body?.byteStream()?.use { input ->
                destination.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: throw InstaBoxApiException(500, "empty_body", "Empty file response from InstaBox.")
        }
        destination
    }
}
