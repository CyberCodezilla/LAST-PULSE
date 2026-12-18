package com.cybercodezilla.lastpulse.cloud

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.cybercodezilla.lastpulse.BuildConfig
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.SecureRandom
import java.util.UUID

data class CloudAuthSession(
    val subjectId: String,
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtEpochS: Long,
    val isLocalTestSession: Boolean
)

sealed class CloudCallResult<out T> {
    data class Success<T>(val data: T, val httpStatus: Int = 200) : CloudCallResult<T>()
    data class HttpError(
        val httpStatus: Int,
        val errorCode: String,
        val retryable: Boolean,
        val retryAfterSeconds: Long? = null,
        val requestId: String? = null
    ) : CloudCallResult<Nothing>()
    data class NetworkError(val message: String) : CloudCallResult<Nothing>()
    data object Unconfigured : CloudCallResult<Nothing>()
}

interface AuthProvider {
    val isConfigured: Boolean
    val isLocalTestOnly: Boolean
    val session: StateFlow<CloudAuthSession?>

    fun launchSignIn(context: Context): Boolean
    suspend fun handleAuthRedirect(uri: Uri): Result<CloudAuthSession>
    suspend fun refreshOnce(): Boolean
    fun signOut()
}

interface CloudBackupPort {
    val isConfigured: Boolean
    val isLocalTestAdapter: Boolean

    suspend fun health(): CloudCallResult<HealthResponse>
    suspend fun createChallenge(req: CreateChallengeRequest): CloudCallResult<ChallengeResponse>
    suspend fun registerMission(req: RegisterMissionRequest): CloudCallResult<RegisterMissionResponse>
    suspend fun listMissions(limit: Int = 25, cursor: String? = null): CloudCallResult<MissionListResponse>
    suspend fun getMissionStatus(missionId: String): CloudCallResult<MissionStatusResponse>
    suspend fun getMissionRecovery(missionId: String): CloudCallResult<RecoveryBlobResponse>
    suspend fun rotateMissionRecovery(missionId: String, req: RotateRecoveryRequest): CloudCallResult<RotateRecoveryResponse>
    suspend fun uploadEventsBatch(missionId: String, req: UploadEventsBatchRequest): CloudCallResult<UploadEventsBatchResponse>
    suspend fun listMissionEvents(missionId: String, limit: Int = 25, cursor: String? = null): CloudCallResult<MissionEventsPageResponse>
    suspend fun deleteMission(missionId: String, req: DeleteMissionRequest): CloudCallResult<DeleteMissionResponse>
    suspend fun getDeletionStatus(missionId: String): CloudCallResult<DeletionStatusResponse>
    suspend fun createErasureRequest(missionId: String, req: CreateErasureRequest): CloudCallResult<ErasureRequestResponse>
    suspend fun getErasureRequest(caseId: String): CloudCallResult<ErasureRequestResponse>
}

/**
 * Production Cognito User Pool Managed Login client using Authorization Code + PKCE S256
 * inside the system browser / Custom Tabs (§13.3). Disabled cleanly if unconfigured.
 */
class CognitoPkceAuthProvider(
    private val cognitoDomain: String = BuildConfig.COGNITO_DOMAIN,
    private val clientId: String = BuildConfig.COGNITO_CLIENT_ID,
    private val redirectUri: String = BuildConfig.COGNITO_REDIRECT_URI,
    private val httpClient: OkHttpClient = OkHttpClient()
) : AuthProvider {
    private val rng = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }
    private val _session = MutableStateFlow<CloudAuthSession?>(null)
    override val session: StateFlow<CloudAuthSession?> = _session.asStateFlow()

    @Volatile
    private var pendingCodeVerifier: String? = null
    @Volatile
    private var pendingState: String? = null
    private val authLock = Any()

    override val isLocalTestOnly: Boolean = false
    override val isConfigured: Boolean
        get() = cognitoDomain.isNotBlank() && clientId.isNotBlank() && redirectUri.isNotBlank()

    override fun launchSignIn(context: Context): Boolean {
        if (!isConfigured) return false
        val verifierBytes = ByteArray(32).also { rng.nextBytes(it) }
        val verifier = CanonicalJson.base64UrlEncode(verifierBytes)
        val challenge = CanonicalJson.base64UrlEncode(
            CanonicalJson.sha256(verifier.toByteArray(Charsets.US_ASCII))
        )
        val state = UUID.randomUUID().toString().lowercase()
        pendingCodeVerifier = verifier
        pendingState = state

        val authUri = Uri.parse("https://${cognitoDomain.removePrefix("https://")}/oauth2/authorize")
            .buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("scope", "openid lp/read lp/write lp/admin")
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .build()

        return runCatching {
            val intent = CustomTabsIntent.Builder().build()
            intent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.launchUrl(context, authUri)
            true
        }.getOrDefault(false)
    }

    override suspend fun handleAuthRedirect(uri: Uri): Result<CloudAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            require(isConfigured) { "Cognito not configured" }
            val expectedUri = Uri.parse(redirectUri)
            require(
                uri.scheme == expectedUri.scheme &&
                    uri.host == expectedUri.host &&
                    uri.port == expectedUri.port &&
                    uri.path == expectedUri.path
            ) { "OAuth redirect URI mismatch" }
            val states = uri.getQueryParameters("state")
            val codes = uri.getQueryParameters("code")
            require(states.size == 1 && codes.size == 1) { "Ambiguous OAuth callback parameters" }
            val state = states.single()
            val code = codes.single()
            val verifier = synchronized(authLock) {
                require(pendingState != null && state == pendingState) { "OAuth state mismatch" }
                val v = pendingCodeVerifier ?: error("Missing PKCE verifier")
                pendingCodeVerifier = null
                pendingState = null
                v
            }

            val tokenUrl = "https://${cognitoDomain.removePrefix("https://")}/oauth2/token"
            val body = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("client_id", clientId)
                .add("code", code)
                .add("redirect_uri", redirectUri)
                .add("code_verifier", verifier)
                .build()
            val req = Request.Builder().url(tokenUrl).post(body).build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                require(resp.isSuccessful) { "Token exchange failed (${resp.code})" }
                val obj = json.parseToJsonElement(raw).jsonObject
                val access = obj["access_token"]?.jsonPrimitive?.content ?: error("Missing access_token")
                val refresh = obj["refresh_token"]?.jsonPrimitive?.content
                val expiresIn = obj["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L
                val sub = extractJwtSubject(access)?.takeIf { it.isNotBlank() }
                    ?: error("Missing subject claim in access token")
                val sess = CloudAuthSession(
                    subjectId = sub,
                    accessToken = access,
                    refreshToken = refresh,
                    expiresAtEpochS = System.currentTimeMillis() / 1000L + expiresIn,
                    isLocalTestSession = false
                )
                _session.value = sess
                sess
            }
        }
    }

    override suspend fun refreshOnce(): Boolean = withContext(Dispatchers.IO) {
        val current = _session.value ?: return@withContext false
        val rt = current.refreshToken ?: return@withContext false
        if (!isConfigured) return@withContext false
        runCatching {
            val tokenUrl = "https://${cognitoDomain.removePrefix("https://")}/oauth2/token"
            val body = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("client_id", clientId)
                .add("refresh_token", rt)
                .build()
            val req = Request.Builder().url(tokenUrl).post(body).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val access = obj["access_token"]?.jsonPrimitive?.content ?: return@use false
                val refreshedSub = extractJwtSubject(access)
                if (refreshedSub != current.subjectId) return@use false
                val expiresIn = obj["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L
                synchronized(authLock) {
                    val active = _session.value
                    if (active == null || active.subjectId != current.subjectId) return@use false
                    _session.value = active.copy(
                        accessToken = access,
                        expiresAtEpochS = System.currentTimeMillis() / 1000L + expiresIn
                    )
                }
                true
            }
        }.getOrDefault(false)
    }

    override fun signOut() {
        synchronized(authLock) {
            pendingCodeVerifier = null
            pendingState = null
            _session.value = null
        }
    }

    private fun extractJwtSubject(jwt: String): String? {
        val parts = jwt.split(".")
        if (parts.size < 2) return null
        return runCatching {
            val payloadJson = java.util.Base64.getUrlDecoder().decode(parts[1]).toString(Charsets.UTF_8)
            json.parseToJsonElement(payloadJson).jsonObject["sub"]?.jsonPrimitive?.content
        }.getOrNull()
    }
}
