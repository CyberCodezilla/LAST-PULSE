package com.cybercodezilla.lastpulse.cloud

import com.cybercodezilla.lastpulse.crypto.EcdsaVerifier
import com.cybercodezilla.lastpulse.data.AppDatabase
import com.cybercodezilla.lastpulse.data.CloudReceiptEntity
import com.cybercodezilla.lastpulse.data.MissionRepository
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.CloudBackupState
import com.cybercodezilla.lastpulse.domain.DeliveryState
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.RecoveryCode
import com.cybercodezilla.lastpulse.domain.RecoveryUnwrapCooldown
import com.cybercodezilla.lastpulse.protocol.BackupEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.BackupRoutePlaintext
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import kotlin.random.Random

data class RestoreProgressResult(
    val missionId: String,
    val verifiedRevisions: Int,
    val skippedUnverifiedCount: Int,
    val isCompleteChain: Boolean,
    val hasRootRoute: Boolean,
    val message: String
)

/**
 * Coordinates signed challenge proofs, creator backup uploads, owner discovery,
 * paged read-only verification/restore, and verified cloud deletion (§13 & §16).
 */
class CloudSyncCoordinator(
    private val db: AppDatabase,
    private val repository: MissionRepository,
    val cloudPort: CloudBackupPort,
    val authProvider: AuthProvider,
    private val clockEpochS: () -> Long = { System.currentTimeMillis() / 1000L },
    private val elapsedMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }
) {
    private val json = Json { ignoreUnknownKeys = false; isLenient = false; encodeDefaults = true }
    val unwrapCooldown = RecoveryUnwrapCooldown()

    suspend fun registerAndSyncMission(
        missionId: String,
        recoveryBlob: String
    ): CloudCallResult<MissionStatusResponse> = withContext(Dispatchers.IO) {
        if (!cloudPort.isConfigured) return@withContext CloudCallResult.Unconfigured
        val mission = db.missionDao().getMission(missionId)
            ?: return@withContext CloudCallResult.HttpError(404, "BAD_REQUEST", false)
        if (mission.isReadOnlyRestored || !mission.cloudSyncEnabled || !mission.cloudRecoveryVerified) {
            return@withContext CloudCallResult.HttpError(403, "FORBIDDEN", false)
        }
        val sess = authProvider.session.value
            ?: return@withContext CloudCallResult.HttpError(401, "UNAUTHORIZED", false)

        if (!mission.cloudRegistered) {
            val unsignedBody = CanonicalJson.canonicalBytes(
                buildJsonObject {
                    put("createdAt", mission.createdAtEpochS)
                    put("creatorSignPub", mission.creatorPubSpki)
                    put("expiresAt", mission.expiresAtEpochS)
                    put("missionId", missionId)
                    put("recoveryBlob", recoveryBlob)
                    put("recoveryVersion", 1)
                }
            )
            val bodyHash = CanonicalJson.sha256Hex(unsignedBody)
            val chRes = withRetry {
                cloudPort.createChallenge(
                    CreateChallengeRequest(
                        missionId = missionId,
                        deviceKeyId = repository.signer.deviceKeyId,
                        action = "REGISTER",
                        bodyHash = bodyHash
                    )
                )
            }
            val ch = when (chRes) {
                is CloudCallResult.Success -> chRes.data
                is CloudCallResult.HttpError -> return@withContext chRes
                is CloudCallResult.NetworkError -> return@withContext chRes
                is CloudCallResult.Unconfigured -> return@withContext chRes
            }
            val proof = EnvelopeCodec.signDeviceProof(
                challengeId = ch.challengeId,
                nonce = ch.nonce,
                sub = sess.subjectId,
                missionId = missionId,
                action = "REGISTER",
                bodyHash = bodyHash,
                expiresAt = ch.expiresAt,
                signer = repository.signer
            )
            val regRes = withRetry {
                cloudPort.registerMission(
                    RegisterMissionRequest(
                        missionId = missionId,
                        creatorSignPub = mission.creatorPubSpki,
                        createdAt = mission.createdAtEpochS,
                        expiresAt = mission.expiresAtEpochS,
                        recoveryBlob = recoveryBlob,
                        recoveryVersion = 1,
                        proof = proof
                    )
                )
            }
            when (regRes) {
                is CloudCallResult.Success -> {
                    db.missionDao().updateCloudMetadata(
                        missionId = missionId,
                        registered = true,
                        cloudState = CloudBackupState.REGISTERED,
                        generation = regRes.data.generation,
                        headHash = mission.cloudHeadHash,
                        count = mission.cloudEventCount,
                        bytesTotal = mission.cloudBytesTotal,
                        lastError = null
                    )
                }
                is CloudCallResult.HttpError -> {
                    db.missionDao().updateCloudMetadata(
                        missionId, false, mission.cloudState, mission.cloudGeneration,
                        mission.cloudHeadHash, mission.cloudEventCount, mission.cloudBytesTotal,
                        regRes.errorCode
                    )
                    return@withContext regRes
                }
                is CloudCallResult.NetworkError -> return@withContext regRes
                is CloudCallResult.Unconfigured -> return@withContext regRes
            }
        }

        // Upload cloud-eligible chain in <=10 batches
        val toUpload = repository.buildNextCloudBackupEnvelopes(missionId)
        for (chunk in toUpload.chunked(Limits.CLOUD_BATCH_MAX_ITEMS)) {
            val envelopes = chunk.map { it.first }
            val bodyHash = CanonicalJson.sha256Hex(
                CanonicalJson.canonicalBytes(
                    buildJsonObject {
                        put("events", kotlinx.serialization.json.JsonArray(
                            envelopes.map { env ->
                                CanonicalJson.parseStrictJson(
                                    json.encodeToString(env)
                                )
                            }
                        ))
                    }
                )
            )
            val chRes = withRetry {
                cloudPort.createChallenge(
                    CreateChallengeRequest(
                        missionId = missionId,
                        deviceKeyId = repository.signer.deviceKeyId,
                        action = "UPLOAD_BATCH",
                        bodyHash = bodyHash
                    )
                )
            }
            val ch = when (chRes) {
                is CloudCallResult.Success -> chRes.data
                is CloudCallResult.HttpError -> return@withContext chRes
                is CloudCallResult.NetworkError -> return@withContext chRes
                is CloudCallResult.Unconfigured -> return@withContext chRes
            }
            val proof = EnvelopeCodec.signDeviceProof(
                challengeId = ch.challengeId,
                nonce = ch.nonce,
                sub = sess.subjectId,
                missionId = missionId,
                action = "UPLOAD_BATCH",
                bodyHash = bodyHash,
                expiresAt = ch.expiresAt,
                signer = repository.signer
            )
            val batchRes = withRetry {
                cloudPort.uploadEventsBatch(
                    missionId = missionId,
                    req = UploadEventsBatchRequest(events = envelopes, proof = proof)
                )
            }
            when (batchRes) {
                is CloudCallResult.Success -> {
                    val data = batchRes.data
                    chunk.forEachIndexed { idx, (env, pt) ->
                        val itemResult = data.results.getOrNull(idx)
                        if (itemResult != null && (itemResult.status == "COMMITTED" || itemResult.status == "DUPLICATE")) {
                            db.receiptDao().upsertCloudReceipt(
                                CloudReceiptEntity(
                                    missionId = missionId,
                                    sourceEventId = pt.sourceEventId,
                                    sourceHash = pt.sourceHash,
                                    cloudEventId = env.header.eventId,
                                    cloudSeq = env.header.seq,
                                    cloudEnvelopeHash = itemResult.hash,
                                    cloudEnvelopeJson = json.encodeToString(env),
                                    storedAtEpochS = itemResult.storedAt ?: clockEpochS()
                                )
                            )
                            db.outboxDao().updateAttempt(
                                missionId = missionId,
                                eventId = pt.sourceEventId,
                                destination = "CLOUD",
                                state = DeliveryState.VERIFIED,
                                attempts = 1,
                                nextAttemptEpochS = Long.MAX_VALUE,
                                lastError = null
                            )
                        }
                    }
                    db.missionDao().updateCloudMetadata(
                        missionId = missionId,
                        registered = true,
                        cloudState = CloudBackupState.SYNCED,
                        generation = data.generation,
                        headHash = data.headHash,
                        count = data.eventCount,
                        bytesTotal = data.bytesTotal,
                        lastError = null
                    )
                }
                is CloudCallResult.HttpError -> {
                    db.missionDao().updateCloudMetadata(
                        missionId, true, mission.cloudState, mission.cloudGeneration,
                        mission.cloudHeadHash, mission.cloudEventCount, mission.cloudBytesTotal,
                        batchRes.errorCode
                    )
                    return@withContext batchRes
                }
                is CloudCallResult.NetworkError -> return@withContext batchRes
                is CloudCallResult.Unconfigured -> return@withContext batchRes
            }
        }

        cloudPort.getMissionStatus(missionId)
    }

    /**
     * Discovers and restores an owned mission on a clean install using account + recovery code,
     * verifying creator key pin, every signature, AEAD, sequence, prevHash chain, and head digest (§13.2).
     * Never restores device signing authority (READ_ONLY_RESTORED).
     */
    suspend fun restoreMissionReadOnly(
        missionId: String,
        recoveryCodeInput: String
    ): Result<RestoreProgressResult> = withContext(Dispatchers.IO) {
        runCatching {
            val nowMs = elapsedMs()
            val cooldownRem = unwrapCooldown.remainingCooldownSeconds(nowMs)
            require(cooldownRem == 0L) {
                "Too many wrong codes — wait ${cooldownRem}s before trying again"
            }

            // Local checksum validation before any network call (T32)
            val validCode = when (val vr = RecoveryCode.validate(recoveryCodeInput)) {
                is RecoveryCode.ValidationResult.Invalid -> error(vr.reason)
                is RecoveryCode.ValidationResult.Valid -> vr
            }

            val recRes = withRetry { cloudPort.getMissionRecovery(missionId) }
            val rec = when (recRes) {
                is CloudCallResult.Success -> recRes.data
                is CloudCallResult.HttpError -> error("Cloud recovery fetch failed: ${recRes.errorCode} (${recRes.httpStatus})")
                is CloudCallResult.NetworkError -> error("Needs internet: ${recRes.message}")
                is CloudCallResult.Unconfigured -> error("Cloud backup not configured in this build")
            }

            val wrappedPayload = runCatching {
                RecoveryCode.unwrapBackupKey(
                    rawCodeBytes = validCode.rawBytes,
                    missionId = missionId,
                    encodedBlob = rec.recoveryBlob,
                    recoveryVersion = rec.recoveryVersion
                )
            }.getOrElse {
                val delayS = unwrapCooldown.recordFailure(elapsedMs())
                if (delayS > 0) {
                    error("Code doesn't match — cooldown ${delayS}s applied")
                } else {
                    error("Code doesn't match this mission's recovery wrapper")
                }
            }
            unwrapCooldown.recordSuccess()
            require(wrappedPayload.creatorSignPub == rec.creatorSignPub) {
                "Creator key pin mismatch between recovery blob and server metadata"
            }
            val backupKeyBytes = CanonicalJson.base64UrlDecode(wrappedPayload.backupKey)

            // Page events + re-read head after paging to detect concurrent mutation (§13.2)
            val statusBefore = (cloudPort.getMissionStatus(missionId) as? CloudCallResult.Success)?.data
            val allStored = mutableListOf<StoredBackupEventItem>()
            var cursor: String? = null
            var lastGeneration = statusBefore?.generation ?: 1
            var lastHeadHash = statusBefore?.headHash

            do {
                val pageRes = withRetry { cloudPort.listMissionEvents(missionId, Limits.CLOUD_PAGE_MAX_ITEMS, cursor) }
                val page = when (pageRes) {
                    is CloudCallResult.Success -> pageRes.data
                    is CloudCallResult.HttpError -> error("Event paging failed: ${pageRes.errorCode}")
                    is CloudCallResult.NetworkError -> error("Interrupted mid-paging (resume supported): ${pageRes.message}")
                    is CloudCallResult.Unconfigured -> error("Cloud not configured")
                }
                if (page.generation != lastGeneration) {
                    error("Server state changed during paging; retry restore")
                }
                allStored.addAll(page.items)
                lastHeadHash = page.headHash
                cursor = page.nextCursor
            } while (cursor != null)

            // Verify chain integrity
            val verifiedList = mutableListOf<Pair<BackupEnvelopeV1, BackupRoutePlaintext>>()
            var skippedUnverified = 0
            var expectedSeq = 1
            var expectedPrevHash: String? = null
            var chainBroken = false

            val nowS = clockEpochS()
            for (item in allStored.sortedBy { it.seq }) {
                val env = item.envelope
                val ok = runCatching {
                    require(env.header.missionId == missionId)
                    require(env.header.expiresAt > nowS) { "Expired" }
                    require(env.header.seq == expectedSeq) { "Sequence gap" }
                    require(env.header.prevHash == expectedPrevHash) { "Missing predecessor" }
                    val digest = EnvelopeCodec.backupEnvelopeDigest(env)
                    require(digest == item.hash) { "Digest mismatch" }
                    val pt = EnvelopeCodec.verifyAndDecryptBackupEnvelope(
                        envelope = env,
                        expectedCreatorPubSpki = rec.creatorSignPub,
                        backupKeyBytes = backupKeyBytes
                    )
                    pt
                }
                ok.onSuccess { pt ->
                    verifiedList.add(env to pt)
                    expectedPrevHash = item.hash
                    expectedSeq++
                }.onFailure {
                    skippedUnverified++
                    chainBroken = true
                }
            }

            if (lastHeadHash != null && verifiedList.lastOrNull()?.let { EnvelopeCodec.backupEnvelopeDigest(it.first) } != lastHeadHash) {
                chainBroken = true
            }

            val hasRoot = verifiedList.any { it.second.revision == 1 && it.second.parentIds.isEmpty() }
            if (hasRoot && verifiedList.isNotEmpty()) {
                repository.saveReadOnlyRestoredMission(
                    missionId = missionId,
                    creatorPubSpki = rec.creatorSignPub,
                    expiresAtEpochS = rec.expiresAt,
                    restoredEnvelopes = verifiedList,
                    backupKeyBytes = backupKeyBytes
                )
            }

            val msg = buildString {
                if (!hasRoot) {
                    append("No verified root route — cannot reconstruct route.")
                } else if (chainBroken || skippedUnverified > 0) {
                    append("Incomplete chain: restored ${verifiedList.size} verified revision(s); $skippedUnverified unverified/skipped.")
                } else {
                    append("Restored ${verifiedList.size} verified revision(s) in read-only mode.")
                }
            }

            RestoreProgressResult(
                missionId = missionId,
                verifiedRevisions = verifiedList.size,
                skippedUnverifiedCount = skippedUnverified,
                isCompleteChain = !chainBroken && hasRoot,
                hasRootRoute = hasRoot,
                message = msg
            )
        }
    }

    suspend fun deleteCloudMission(missionId: String): CloudCallResult<DeleteMissionResponse> =
        withContext(Dispatchers.IO) {
            if (!cloudPort.isConfigured) return@withContext CloudCallResult.Unconfigured
            val sess = authProvider.session.value
                ?: return@withContext CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
            val bodyHash = CanonicalJson.sha256Hex(
                CanonicalJson.canonicalBytes(buildJsonObject { put("confirm", true) })
            )
            val chRes = withRetry {
                cloudPort.createChallenge(
                    CreateChallengeRequest(
                        missionId = missionId,
                        deviceKeyId = repository.signer.deviceKeyId,
                        action = "DELETE",
                        bodyHash = bodyHash
                    )
                )
            }
            val ch = when (chRes) {
                is CloudCallResult.Success -> chRes.data
                is CloudCallResult.HttpError -> return@withContext chRes
                is CloudCallResult.NetworkError -> return@withContext chRes
                is CloudCallResult.Unconfigured -> return@withContext chRes
            }
            val proof = EnvelopeCodec.signDeviceProof(
                challengeId = ch.challengeId,
                nonce = ch.nonce,
                sub = sess.subjectId,
                missionId = missionId,
                action = "DELETE",
                bodyHash = bodyHash,
                expiresAt = ch.expiresAt,
                signer = repository.signer
            )
            val delRes = withRetry {
                cloudPort.deleteMission(missionId, DeleteMissionRequest(confirm = true, proof = proof))
            }
            if (delRes is CloudCallResult.Success) {
                db.missionDao().getMission(missionId)?.let { m ->
                    db.missionDao().updateCloudMetadata(
                        missionId = missionId,
                        registered = m.cloudRegistered,
                        cloudState = CloudBackupState.DELETING,
                        generation = delRes.data.generation,
                        headHash = m.cloudHeadHash,
                        count = m.cloudEventCount,
                        bytesTotal = m.cloudBytesTotal,
                        lastError = null
                    )
                }
                db.outboxDao().cancelCloudPending(missionId)
            }
            delRes
        }

    suspend fun requestLostKeyErasureReview(missionId: String): CloudCallResult<ErasureRequestResponse> =
        withContext(Dispatchers.IO) {
            cloudPort.createErasureRequest(
                missionId,
                CreateErasureRequest(confirmRequest = true, clientRequestId = UUID.randomUUID().toString().lowercase())
            )
        }

    /**
     * Exponential backoff with jitter (base 2s, cap 60s, max 5 tries/cycle), honoring Retry-After (§16.2).
     */
    private suspend fun <T> withRetry(block: suspend () -> CloudCallResult<T>): CloudCallResult<T> {
        var attempt = 0
        var last: CloudCallResult<T>
        while (true) {
            last = block()
            attempt++
            val shouldRetry = when (last) {
                is CloudCallResult.Success -> false
                is CloudCallResult.Unconfigured -> false
                is CloudCallResult.NetworkError -> attempt < Limits.CLOUD_RETRY_MAX_ATTEMPTS_PER_CYCLE
                is CloudCallResult.HttpError -> last.retryable && attempt < Limits.CLOUD_RETRY_MAX_ATTEMPTS_PER_CYCLE
            }
            if (!shouldRetry) return last

            val retryAfter = (last as? CloudCallResult.HttpError)?.retryAfterSeconds
            val expDelay = (Limits.CLOUD_RETRY_BASE_S shl (attempt - 1)).coerceAtMost(Limits.CLOUD_RETRY_CAP_S)
            val delayS = retryAfter ?: expDelay
            val jitterMs = Random.nextLong(100L, 450L)
            delay(delayS * 1000L + jitterMs)
        }
    }
}
