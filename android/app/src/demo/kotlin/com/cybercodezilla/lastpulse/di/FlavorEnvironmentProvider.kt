package com.cybercodezilla.lastpulse.di

import android.content.Context
import android.net.Uri
import com.cybercodezilla.lastpulse.cloud.AuthProvider
import com.cybercodezilla.lastpulse.cloud.BatchItemResult
import com.cybercodezilla.lastpulse.cloud.ChallengeResponse
import com.cybercodezilla.lastpulse.cloud.CloudAuthSession
import com.cybercodezilla.lastpulse.cloud.CloudBackupPort
import com.cybercodezilla.lastpulse.cloud.CloudCallResult
import com.cybercodezilla.lastpulse.cloud.CreateChallengeRequest
import com.cybercodezilla.lastpulse.cloud.CreateErasureRequest
import com.cybercodezilla.lastpulse.cloud.DeleteMissionRequest
import com.cybercodezilla.lastpulse.cloud.DeleteMissionResponse
import com.cybercodezilla.lastpulse.cloud.DeletionStatusResponse
import com.cybercodezilla.lastpulse.cloud.ErasureRequestResponse
import com.cybercodezilla.lastpulse.cloud.HealthResponse
import com.cybercodezilla.lastpulse.cloud.MissionEventsPageResponse
import com.cybercodezilla.lastpulse.cloud.MissionListResponse
import com.cybercodezilla.lastpulse.cloud.MissionStatusResponse
import com.cybercodezilla.lastpulse.cloud.MissionSummaryItem
import com.cybercodezilla.lastpulse.cloud.RecoveryBlobResponse
import com.cybercodezilla.lastpulse.cloud.RegisterMissionRequest
import com.cybercodezilla.lastpulse.cloud.RegisterMissionResponse
import com.cybercodezilla.lastpulse.cloud.RotateRecoveryRequest
import com.cybercodezilla.lastpulse.cloud.RotateRecoveryResponse
import com.cybercodezilla.lastpulse.cloud.StoredBackupEventItem
import com.cybercodezilla.lastpulse.cloud.UploadEventsBatchRequest
import com.cybercodezilla.lastpulse.cloud.UploadEventsBatchResponse
import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.domain.BatteryHealthFlag
import com.cybercodezilla.lastpulse.domain.BatterySample
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.ColdObservation
import com.cybercodezilla.lastpulse.domain.ColdStressEngine
import com.cybercodezilla.lastpulse.domain.ColdStressState
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.LinkProbeSample
import com.cybercodezilla.lastpulse.domain.RoleCandidateInput
import com.cybercodezilla.lastpulse.domain.RoleRecommendation
import com.cybercodezilla.lastpulse.domain.RoleScheduler
import com.cybercodezilla.lastpulse.domain.TelemetryQuality
import com.cybercodezilla.lastpulse.protocol.BackupEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.UUID

/**
 * LOCAL TEST offline auth provider compiled ONLY in the demo flavor.
 */
class InMemoryMockAuthProvider : AuthProvider {
    private val _session = MutableStateFlow<CloudAuthSession?>(null)
    override val session: StateFlow<CloudAuthSession?> = _session.asStateFlow()
    override val isConfigured: Boolean = true
    override val isLocalTestOnly: Boolean = true

    override fun launchSignIn(context: Context): Boolean {
        _session.value = CloudAuthSession(
            subjectId = "demo-creator-sub",
            accessToken = "local-test-access-token",
            refreshToken = "local-test-refresh-token",
            expiresAtEpochS = System.currentTimeMillis() / 1000L + 3600L,
            isLocalTestSession = true
        )
        return true
    }

    override suspend fun handleAuthRedirect(uri: Uri): Result<CloudAuthSession> =
        Result.success(_session.value ?: error("Not signed in"))

    override suspend fun refreshOnce(): Boolean {
        val cur = _session.value ?: return false
        _session.value = cur.copy(
            accessToken = "local-test-refreshed-token",
            expiresAtEpochS = System.currentTimeMillis() / 1000L + 3600L
        )
        return true
    }

    override fun signOut() {
        _session.value = null
    }
}

enum class DemoCloudFaultMode {
    NONE,
    FORCE_401_UNAUTHORIZED,
    FORCE_403_FOREIGN_SUBJECT,
    FORCE_409_KEY_MISMATCH,
    FORCE_409_CAP_REACHED,
    FORCE_410_DELETED,
    FORCE_429_THROTTLED,
    CORRUPT_ONE_RESTORE_EVENT
}

/**
 * Offline stateful CloudBackupPort adapter for demo & instrumented testing (S4).
 * Reproduces every OpenAPI success and error state without touching AWS.
 */
class InMemoryMockCloudAdapter(
    private val authProvider: AuthProvider,
    private val clockEpochS: () -> Long = { System.currentTimeMillis() / 1000L }
) : CloudBackupPort, MockFaultControl {
    private val rng = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override val isConfigured: Boolean = true
    override val isLocalTestAdapter: Boolean = true

    var faultMode: DemoCloudFaultMode = DemoCloudFaultMode.NONE

    private data class StoredMission(
        val ownerSub: String,
        val creatorSignPub: String,
        val createdAt: Long,
        val expiresAt: Long,
        var recoveryBlob: String,
        var recoveryVersion: Int,
        var state: String,
        var generation: Int,
        var headHash: String?,
        var bytesTotal: Long,
        var deletionRequestedAt: Long? = null,
        var deletionCompletedAt: Long? = null,
        val events: MutableList<StoredBackupEventItem> = mutableListOf(),
        val eventIds: MutableMap<String, String> = mutableMapOf()
    )

    private data class StoredChallenge(
        val challengeId: String,
        val nonce: String,
        val sub: String,
        val missionId: String,
        val deviceKeyId: String,
        val action: String,
        val bodyHash: String,
        val expiresAt: Long,
        var used: Boolean = false
    )

    private val missions = linkedMapOf<String, StoredMission>()
    private val challenges = mutableMapOf<String, StoredChallenge>()
    private val erasureCases = mutableMapOf<String, ErasureRequestResponse>()

    override val currentFaultLabel: String
        get() = faultMode.name

    override fun availableModes(): List<String> = DemoCloudFaultMode.entries.map { it.name }

    override fun selectMode(mode: String) {
        faultMode = DemoCloudFaultMode.entries.find { it.name == mode } ?: DemoCloudFaultMode.NONE
    }

    override fun cycleFaultMode(): String {
        val all = DemoCloudFaultMode.entries
        faultMode = all[(all.indexOf(faultMode) + 1) % all.size]
        return faultMode.name
    }

    private fun checkFault(): CloudCallResult.HttpError? = when (faultMode) {
        DemoCloudFaultMode.FORCE_401_UNAUTHORIZED -> CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
        DemoCloudFaultMode.FORCE_403_FOREIGN_SUBJECT -> CloudCallResult.HttpError(403, "FORBIDDEN", false)
        DemoCloudFaultMode.FORCE_409_KEY_MISMATCH -> CloudCallResult.HttpError(409, "KEY_MISMATCH", false)
        DemoCloudFaultMode.FORCE_409_CAP_REACHED -> CloudCallResult.HttpError(409, "CAP_REACHED", false)
        DemoCloudFaultMode.FORCE_410_DELETED -> CloudCallResult.HttpError(410, "DELETED", false)
        DemoCloudFaultMode.FORCE_429_THROTTLED -> CloudCallResult.HttpError(429, "RATE_LIMITED", true, retryAfterSeconds = 2L)
        else -> null
    }

    override suspend fun health(): CloudCallResult<HealthResponse> =
        CloudCallResult.Success(HealthResponse("ok", Limits.PROTOCOL_VERSION, clockEpochS()))

    override suspend fun createChallenge(req: CreateChallengeRequest): CloudCallResult<ChallengeResponse> {
        checkFault()?.let { if (it.httpStatus != 409) return it }
        val sess = authProvider.session.value
            ?: return CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
        val cid = UUID.randomUUID().toString().lowercase()
        val nonce = CanonicalJson.base64UrlEncode(ByteArray(16).also { rng.nextBytes(it) })
        val exp = clockEpochS() + Limits.CLOUD_CHALLENGE_EXPIRY_S
        challenges[cid] = StoredChallenge(cid, nonce, sess.subjectId, req.missionId, req.deviceKeyId, req.action, req.bodyHash, exp)
        return CloudCallResult.Success(ChallengeResponse(cid, nonce, exp), 201)
    }

    override suspend fun registerMission(req: RegisterMissionRequest): CloudCallResult<RegisterMissionResponse> {
        checkFault()?.let { return it }
        val sess = authProvider.session.value
            ?: return CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
        if (!verifyProof(req.proof, sess.subjectId, req.missionId, "REGISTER", req.creatorSignPub)) {
            return CloudCallResult.HttpError(422, "SIGNATURE_INVALID", false)
        }
        val existing = missions[req.missionId]
        if (existing != null) {
            if (existing.ownerSub != sess.subjectId) {
                return CloudCallResult.HttpError(403, "FORBIDDEN", false)
            }
            if (existing.creatorSignPub != req.creatorSignPub) {
                return CloudCallResult.HttpError(409, "KEY_MISMATCH", false)
            }
            return CloudCallResult.Success(
                RegisterMissionResponse(req.missionId, existing.state, existing.generation, existing.recoveryVersion, existing.createdAt),
                200
            )
        }
        missions[req.missionId] = StoredMission(
            ownerSub = sess.subjectId,
            creatorSignPub = req.creatorSignPub,
            createdAt = req.createdAt,
            expiresAt = req.expiresAt,
            recoveryBlob = req.recoveryBlob,
            recoveryVersion = req.recoveryVersion,
            state = "ACTIVE",
            generation = 1,
            headHash = null,
            bytesTotal = 0L
        )
        return CloudCallResult.Success(
            RegisterMissionResponse(req.missionId, "ACTIVE", 1, req.recoveryVersion, clockEpochS()),
            201
        )
    }

    override suspend fun listMissions(limit: Int, cursor: String?): CloudCallResult<MissionListResponse> {
        checkFault()?.let { return it }
        val sess = authProvider.session.value
            ?: return CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
        val owned = missions.entries.filter { it.value.ownerSub == sess.subjectId }
            .map { (id, m) ->
                MissionSummaryItem(id, m.createdAt, m.expiresAt, m.state, m.state == "ACTIVE", m.recoveryVersion)
            }
        val offset = cursor?.toIntOrNull() ?: 0
        val safeLimit = limit.coerceIn(1, Limits.CLOUD_PAGE_MAX_ITEMS)
        val slice = owned.drop(offset).take(safeLimit)
        val next = if (offset + slice.size < owned.size) (offset + slice.size).toString() else null
        return CloudCallResult.Success(MissionListResponse(slice, next))
    }

    override suspend fun getMissionStatus(missionId: String): CloudCallResult<MissionStatusResponse> {
        checkFault()?.let { return it }
        val m = authorizeOwner(missionId) ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        if (m.state == "DELETING" || m.state == "DELETED" || clockEpochS() >= m.expiresAt) {
            return CloudCallResult.HttpError(410, "DELETED", false)
        }
        return CloudCallResult.Success(
            MissionStatusResponse(missionId, m.events.size, m.bytesTotal, m.expiresAt, m.state, m.headHash, m.generation, m.recoveryVersion)
        )
    }

    override suspend fun getMissionRecovery(missionId: String): CloudCallResult<RecoveryBlobResponse> {
        checkFault()?.let { return it }
        val m = authorizeOwner(missionId) ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        if (m.state == "DELETING" || m.state == "DELETED" || clockEpochS() >= m.expiresAt) {
            return CloudCallResult.HttpError(410, "DELETED", false)
        }
        return CloudCallResult.Success(
            RecoveryBlobResponse(missionId, m.recoveryBlob, m.recoveryVersion, m.creatorSignPub, m.expiresAt)
        )
    }

    override suspend fun rotateMissionRecovery(missionId: String, req: RotateRecoveryRequest): CloudCallResult<RotateRecoveryResponse> {
        checkFault()?.let { return it }
        val m = authorizeOwner(missionId) ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        if (m.recoveryVersion != req.expectedVersion) {
            return CloudCallResult.HttpError(409, "CONFLICT", false)
        }
        m.recoveryBlob = req.recoveryBlob
        m.recoveryVersion++
        return CloudCallResult.Success(RotateRecoveryResponse(missionId, m.recoveryVersion))
    }

    override suspend fun uploadEventsBatch(missionId: String, req: UploadEventsBatchRequest): CloudCallResult<UploadEventsBatchResponse> {
        checkFault()?.let { return it }
        val sess = authProvider.session.value
            ?: return CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
        val m = authorizeOwner(missionId) ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        if (m.state == "DELETING" || m.state == "DELETED" || clockEpochS() >= m.expiresAt) {
            return CloudCallResult.HttpError(410, "DELETED", false)
        }
        if (!verifyProof(req.proof, sess.subjectId, missionId, "UPLOAD_BATCH", m.creatorSignPub)) {
            return CloudCallResult.HttpError(422, "SIGNATURE_INVALID", false)
        }
        if (req.events.size > Limits.CLOUD_BATCH_MAX_ITEMS) {
            return CloudCallResult.HttpError(400, "BAD_REQUEST", false)
        }
        val results = mutableListOf<BatchItemResult>()
        var deferredMode = false
        for (env in req.events) {
            val digest = EnvelopeCodec.backupEnvelopeDigest(env)
            if (deferredMode) {
                results.add(BatchItemResult(env.header.eventId, digest, "DEFERRED"))
                continue
            }
            val existingHash = m.eventIds[env.header.eventId]
            if (existingHash != null) {
                if (existingHash == digest) {
                    results.add(BatchItemResult(env.header.eventId, digest, "DUPLICATE", clockEpochS()))
                    continue
                } else {
                    return CloudCallResult.HttpError(409, "CONFLICT", false)
                }
            }
            val size = json.encodeToString(env).toByteArray(Charsets.UTF_8).size.toLong()
            if (m.events.size >= Limits.CLOUD_MISSION_MAX_EVENTS || m.bytesTotal + size > Limits.CLOUD_MISSION_MAX_BYTES) {
                return CloudCallResult.HttpError(409, "CAP_REACHED", false)
            }
            if (env.header.prevHash != m.headHash || env.header.seq != m.events.size + 1) {
                deferredMode = true
                results.add(BatchItemResult(env.header.eventId, digest, "DEFERRED", errorCode = "MISSING_PREDECESSOR"))
                continue
            }
            val nowS = clockEpochS()
            m.events.add(StoredBackupEventItem(env.header.seq, env.header.eventId, digest, nowS, env))
            m.eventIds[env.header.eventId] = digest
            m.headHash = digest
            m.bytesTotal += size
            results.add(BatchItemResult(env.header.eventId, digest, "COMMITTED", nowS))
        }
        return CloudCallResult.Success(
            UploadEventsBatchResponse(results, m.headHash, m.generation, m.events.size, m.bytesTotal)
        )
    }

    override suspend fun listMissionEvents(missionId: String, limit: Int, cursor: String?): CloudCallResult<MissionEventsPageResponse> {
        if (faultMode != DemoCloudFaultMode.CORRUPT_ONE_RESTORE_EVENT) {
            checkFault()?.let { return it }
        }
        val m = authorizeOwner(missionId) ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        if (m.state == "DELETING" || m.state == "DELETED" || clockEpochS() >= m.expiresAt) {
            return CloudCallResult.HttpError(410, "DELETED", false)
        }
        val offset = cursor?.toIntOrNull() ?: 0
        val safeLimit = limit.coerceIn(1, Limits.CLOUD_PAGE_MAX_ITEMS)
        var slice = m.events.drop(offset).take(safeLimit)
        if (faultMode == DemoCloudFaultMode.CORRUPT_ONE_RESTORE_EVENT && slice.isNotEmpty()) {
            val last = slice.last()
            val flipped = last.envelope.copy(ciphertext = last.envelope.ciphertext.dropLast(1) + "A")
            slice = slice.dropLast(1) + last.copy(envelope = flipped)
        }
        val next = if (offset + slice.size < m.events.size) (offset + slice.size).toString() else null
        return CloudCallResult.Success(MissionEventsPageResponse(slice, next, m.headHash, m.generation))
    }

    override suspend fun deleteMission(missionId: String, req: DeleteMissionRequest): CloudCallResult<DeleteMissionResponse> {
        checkFault()?.let { return it }
        val sess = authProvider.session.value
            ?: return CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
        val m = authorizeOwner(missionId) ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        if (!verifyProof(req.proof, sess.subjectId, missionId, "DELETE", m.creatorSignPub)) {
            return CloudCallResult.HttpError(422, "SIGNATURE_INVALID", false)
        }
        if (m.state != "DELETING" && m.state != "DELETED") {
            m.state = "DELETING"
            m.generation++
            m.deletionRequestedAt = clockEpochS()
        }
        return CloudCallResult.Success(DeleteMissionResponse(missionId, "DELETING", m.generation), 202)
    }

    override suspend fun getDeletionStatus(missionId: String): CloudCallResult<DeletionStatusResponse> {
        val m = authorizeOwner(missionId) ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        val reqAt = m.deletionRequestedAt ?: clockEpochS()
        // Simulate asynchronous cleanup completion after initial poll
        if (m.state == "DELETING") {
            m.events.clear()
            m.eventIds.clear()
            m.recoveryBlob = ""
            m.state = "DELETED"
            m.deletionCompletedAt = clockEpochS()
        }
        val st = if (m.state == "DELETED") "COMPLETED" else "PENDING"
        return CloudCallResult.Success(DeletionStatusResponse(missionId, st, reqAt, m.deletionCompletedAt))
    }

    override suspend fun createErasureRequest(missionId: String, req: CreateErasureRequest): CloudCallResult<ErasureRequestResponse> {
        authorizeOwner(missionId) ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        val caseId = UUID.randomUUID().toString().lowercase()
        val resp = ErasureRequestResponse(caseId, missionId, "PENDING_REVIEW", clockEpochS())
        erasureCases[caseId] = resp
        return CloudCallResult.Success(resp, 202)
    }

    override suspend fun getErasureRequest(caseId: String): CloudCallResult<ErasureRequestResponse> {
        val found = erasureCases[caseId] ?: return CloudCallResult.HttpError(403, "FORBIDDEN", false)
        return CloudCallResult.Success(found)
    }

    private fun authorizeOwner(missionId: String): StoredMission? {
        val sess = authProvider.session.value ?: return null
        val m = missions[missionId] ?: return null
        return if (m.ownerSub == sess.subjectId) m else null
    }

    private fun verifyProof(
        proof: com.cybercodezilla.lastpulse.protocol.SignedDeviceProof,
        sub: String,
        missionId: String,
        action: String,
        creatorSignPub: String
    ): Boolean {
        val ch = challenges[proof.challengeId] ?: return false
        if (ch.used || ch.nonce != proof.nonce || ch.sub != sub || ch.missionId != missionId ||
            ch.action != action || clockEpochS() > ch.expiresAt
        ) {
            return false
        }
        ch.used = true
        val bytes = EnvelopeCodec.canonicalProofSigningBytes(
            challengeId = ch.challengeId,
            nonce = ch.nonce,
            sub = sub,
            missionId = missionId,
            action = action,
            deviceKeyId = proof.deviceKeyId,
            bodyHash = proof.bodyHash,
            expiresAt = ch.expiresAt
        )
        return EcdsaVerifier.verifyDerSignature(creatorSignPub, bytes, proof.signature)
    }
}

/**
 * Watermarked synthetic cold-trace replay for demo flavor ONLY (§9.5, §10.3).
 */
class DemoSyntheticColdHarness : SyntheticColdHarness {
    override val activeBannerLabel: String =
        "SYNTHETIC REPLAY · LOCAL TEST — isolated from real peers and cloud"

    override fun runWorkedPolicy2Scenario(nowElapsedMs: Long): Pair<ColdObservation, RoleRecommendation> {
        val engineA = ColdStressEngine()
        // Baseline 65s ago: 36%, 5.2C, 3900mV; now 34%, 3.0C, 3760mV (cooling 2.2C/65s, volt drop ~3.6%)
        engineA.observeBroadcast(
            BatterySample(36, 5.2, 3900, false, BatteryHealthFlag.GOOD, "syn-1", nowElapsedMs - 65_000L, 1766000000L, isSynthetic = true),
            nowElapsedMs - 65_000L
        )
        val obsA = engineA.observeBroadcast(
            BatterySample(34, 3.0, 3760, false, BatteryHealthFlag.GOOD, "syn-1", nowElapsedMs, 1766000065L, isSynthetic = true),
            nowElapsedMs
        )

        val engineB = ColdStressEngine()
        engineB.observeBroadcast(
            BatterySample(48, 18.0, 3920, false, BatteryHealthFlag.GOOD, "syn-2", nowElapsedMs - 65_000L, 1766000000L, isSynthetic = true),
            nowElapsedMs - 65_000L
        )
        val obsB = engineB.observeBroadcast(
            BatterySample(48, 18.0, 3920, false, BatteryHealthFlag.GOOD, "syn-2", nowElapsedMs, 1766000065L, isSynthetic = true),
            nowElapsedMs
        )

        val engineC = ColdStressEngine()
        val obsC = engineC.observeBroadcast(
            BatterySample(82, 8.0, 4050, false, BatteryHealthFlag.GOOD, "syn-3", nowElapsedMs, 1766000065L, isSynthetic = true),
            nowElapsedMs
        )

        val obsD = ColdObservation(
            csiScore = null,
            state = ColdStressState.UNKNOWN,
            quality = TelemetryQuality.UNKNOWN,
            reasons = listOf("temp:missing_or_stale"),
            availability = listOf("charge:ok", "temp:missing_or_stale"),
            sampleAgeS = 10L,
            latestChargePercent = 74,
            latestTempC = null,
            healthWarning = BatteryHealthFlag.UNKNOWN,
            isSynthetic = true
        )

        val probes = listOf(
            LinkProbeSample(0.0, nowElapsedMs - 5_000L),
            LinkProbeSample(0.0, nowElapsedMs - 3_000L),
            LinkProbeSample(0.0, nowElapsedMs - 1_000L)
        )
        val rec = RoleScheduler.recommend(
            candidates = listOf(
                RoleCandidateInput("key-a", "Phone A (Synthetic)", true, true, true, false, false, obsA, probes),
                RoleCandidateInput("key-b", "Phone B (Synthetic)", true, true, true, false, false, obsB, probes),
                RoleCandidateInput("key-c", "Phone C (Synthetic)", true, true, true, false, false, obsC, probes),
                RoleCandidateInput("key-d", "Phone D (Synthetic)", true, true, true, false, false, obsD, probes)
            ),
            currentHolderKeyId = "key-a",
            currentHolderSinceElapsedMs = nowElapsedMs - 90_000L,
            nowElapsedMs = nowElapsedMs
        )
        return obsA to rec
    }
}

object FlavorEnvironmentProvider {
    fun create(): FlavorCloudEnvironment {
        val auth = InMemoryMockAuthProvider()
        val adapter = InMemoryMockCloudAdapter(auth)
        return object : FlavorCloudEnvironment {
            override val authProvider: AuthProvider = auth
            override val cloudBackupPort: CloudBackupPort = adapter
            override val syntheticColdHarness: SyntheticColdHarness = DemoSyntheticColdHarness()
            override val mockFaultControl: MockFaultControl = adapter
        }
    }
}
