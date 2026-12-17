package com.cybercodezilla.lastpulse.cloud

import com.cybercodezilla.lastpulse.BuildConfig
import com.cybercodezilla.lastpulse.domain.Limits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Production HTTPS client consuming injected base URL and AuthProvider matching contracts/openapi.yaml.
 * Stays cleanly disabled (returns CloudCallResult.Unconfigured) if endpoint or auth is blank.
 */
class HttpCloudBackupClient(
    private val baseUrlProvider: () -> String = { BuildConfig.CLOUD_BASE_URL },
    private val authProvider: AuthProvider,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) : CloudBackupPort {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        encodeDefaults = true
    }
    private val mediaTypeJson = "application/json; charset=utf-8".toMediaType()

    override val isLocalTestAdapter: Boolean = false
    override val isConfigured: Boolean
        get() {
            val url = baseUrlProvider().trim()
            return url.startsWith("https://") && authProvider.isConfigured
        }

    private fun normalizedBase(): String = baseUrlProvider().trim().trimEnd('/')

    override suspend fun health(): CloudCallResult<HealthResponse> =
        executeUnauthenticatedGet("/v1/health") { raw -> json.decodeFromString<HealthResponse>(raw) }

    override suspend fun createChallenge(req: CreateChallengeRequest): CloudCallResult<ChallengeResponse> =
        executeJson("POST", "/v1/challenges", json.encodeToString(req)) { raw ->
            json.decodeFromString<ChallengeResponse>(raw)
        }

    override suspend fun registerMission(req: RegisterMissionRequest): CloudCallResult<RegisterMissionResponse> =
        executeJson("POST", "/v1/missions", json.encodeToString(req)) { raw ->
            json.decodeFromString<RegisterMissionResponse>(raw)
        }

    override suspend fun listMissions(limit: Int, cursor: String?): CloudCallResult<MissionListResponse> {
        val safeLimit = limit.coerceIn(1, Limits.CLOUD_PAGE_MAX_ITEMS)
        val q = buildString {
            append("/v1/missions?limit=").append(safeLimit)
            if (!cursor.isNullOrBlank()) {
                append("&cursor=").append(URLEncoder.encode(cursor, "UTF-8"))
            }
        }
        return executeJson("GET", q, null) { raw -> json.decodeFromString<MissionListResponse>(raw) }
    }

    override suspend fun getMissionStatus(missionId: String): CloudCallResult<MissionStatusResponse> =
        executeJson("GET", "/v1/missions/$missionId/status", null) { raw ->
            json.decodeFromString<MissionStatusResponse>(raw)
        }

    override suspend fun getMissionRecovery(missionId: String): CloudCallResult<RecoveryBlobResponse> =
        executeJson("GET", "/v1/missions/$missionId/recovery", null) { raw ->
            json.decodeFromString<RecoveryBlobResponse>(raw)
        }

    override suspend fun rotateMissionRecovery(
        missionId: String,
        req: RotateRecoveryRequest
    ): CloudCallResult<RotateRecoveryResponse> =
        executeJson("PUT", "/v1/missions/$missionId/recovery", json.encodeToString(req)) { raw ->
            json.decodeFromString<RotateRecoveryResponse>(raw)
        }

    override suspend fun uploadEventsBatch(
        missionId: String,
        req: UploadEventsBatchRequest
    ): CloudCallResult<UploadEventsBatchResponse> {
        if (req.events.isEmpty() || req.events.size > Limits.CLOUD_BATCH_MAX_ITEMS) {
            return CloudCallResult.HttpError(400, "BAD_REQUEST", retryable = false)
        }
        val bodyStr = json.encodeToString(req)
        if (bodyStr.toByteArray(Charsets.UTF_8).size > Limits.CLOUD_BATCH_MAX_BYTES) {
            return CloudCallResult.HttpError(413, "PAYLOAD_TOO_LARGE", retryable = false)
        }
        return executeJson("POST", "/v1/missions/$missionId/events:batch", bodyStr) { raw ->
            json.decodeFromString<UploadEventsBatchResponse>(raw)
        }
    }

    override suspend fun listMissionEvents(
        missionId: String,
        limit: Int,
        cursor: String?
    ): CloudCallResult<MissionEventsPageResponse> {
        val safeLimit = limit.coerceIn(1, Limits.CLOUD_PAGE_MAX_ITEMS)
        val q = buildString {
            append("/v1/missions/").append(missionId).append("/events?limit=").append(safeLimit)
            if (!cursor.isNullOrBlank()) {
                append("&cursor=").append(URLEncoder.encode(cursor, "UTF-8"))
            }
        }
        return executeJson("GET", q, null) { raw -> json.decodeFromString<MissionEventsPageResponse>(raw) }
    }

    override suspend fun deleteMission(
        missionId: String,
        req: DeleteMissionRequest
    ): CloudCallResult<DeleteMissionResponse> =
        executeJson("DELETE", "/v1/missions/$missionId", json.encodeToString(req)) { raw ->
            json.decodeFromString<DeleteMissionResponse>(raw)
        }

    override suspend fun getDeletionStatus(missionId: String): CloudCallResult<DeletionStatusResponse> =
        executeJson("GET", "/v1/missions/$missionId/deletion", null) { raw ->
            json.decodeFromString<DeletionStatusResponse>(raw)
        }

    override suspend fun createErasureRequest(
        missionId: String,
        req: CreateErasureRequest
    ): CloudCallResult<ErasureRequestResponse> =
        executeJson("POST", "/v1/missions/$missionId/erasure-requests", json.encodeToString(req)) { raw ->
            json.decodeFromString<ErasureRequestResponse>(raw)
        }

    override suspend fun getErasureRequest(caseId: String): CloudCallResult<ErasureRequestResponse> =
        executeJson("GET", "/v1/erasure-requests/$caseId", null) { raw ->
            json.decodeFromString<ErasureRequestResponse>(raw)
        }

    private suspend fun <T> executeUnauthenticatedGet(
        path: String,
        decode: (String) -> T
    ): CloudCallResult<T> = withContext(Dispatchers.IO) {
        val base = normalizedBase()
        if (!base.startsWith("https://")) return@withContext CloudCallResult.Unconfigured
        executeRequest("GET", "$base$path", null, null, decode)
    }

    private suspend fun <T> executeJson(
        method: String,
        pathAndQuery: String,
        bodyJson: String?,
        decode: (String) -> T
    ): CloudCallResult<T> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext CloudCallResult.Unconfigured
        val sess = authProvider.session.value
            ?: return@withContext CloudCallResult.HttpError(401, "UNAUTHORIZED", retryable = false)
        val url = "${normalizedBase()}$pathAndQuery"

        val first = executeRequest(method, url, bodyJson, sess.accessToken, decode)
        if (first is CloudCallResult.HttpError && first.httpStatus == 401) {
            if (authProvider.refreshOnce()) {
                val refreshed = authProvider.session.value?.accessToken
                if (refreshed != null) {
                    return@withContext executeRequest(method, url, bodyJson, refreshed, decode)
                }
            }
        }
        first
    }

    private fun <T> executeRequest(
        method: String,
        url: String,
        bodyJson: String?,
        bearerToken: String?,
        decode: (String) -> T
    ): CloudCallResult<T> {
        return try {
            val builder = Request.Builder().url(url)
            if (bearerToken != null) {
                builder.header("Authorization", "Bearer $bearerToken")
            }
            val body = bodyJson?.toRequestBody(mediaTypeJson)
            when (method) {
                "GET" -> builder.get()
                "POST" -> builder.post(body ?: "".toRequestBody(mediaTypeJson))
                "PUT" -> builder.put(body ?: "".toRequestBody(mediaTypeJson))
                "DELETE" -> builder.delete(body)
                else -> error("Unsupported HTTP method $method")
            }
            httpClient.newCall(builder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    CloudCallResult.Success(decode(raw), resp.code)
                } else {
                    val retryAfter = resp.header("Retry-After")?.toLongOrNull()
                    val parsedErr = runCatching { json.decodeFromString<ErrorResponse>(raw) }.getOrNull()
                    CloudCallResult.HttpError(
                        httpStatus = resp.code,
                        errorCode = parsedErr?.error?.code ?: "HTTP_${resp.code}",
                        retryable = parsedErr?.error?.retryable ?: (resp.code == 429 || resp.code >= 500),
                        retryAfterSeconds = retryAfter,
                        requestId = parsedErr?.requestId
                    )
                }
            }
        } catch (e: Exception) {
            CloudCallResult.NetworkError(e.message ?: "Network failure")
        }
    }
}
