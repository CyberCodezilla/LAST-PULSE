package com.cybercodezilla.lastpulse.cloud

import com.cybercodezilla.lastpulse.data.AppDatabase
import com.cybercodezilla.lastpulse.data.CloudReceiptEntity
import com.cybercodezilla.lastpulse.data.MissionEntity
import com.cybercodezilla.lastpulse.data.MissionRepository
import com.cybercodezilla.lastpulse.data.RestoreStagingEntity
import com.cybercodezilla.lastpulse.domain.CanonicalJson
import com.cybercodezilla.lastpulse.domain.CloudBackupState
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.domain.MissionState
import com.cybercodezilla.lastpulse.domain.RecoveryCode
import com.cybercodezilla.lastpulse.domain.RecoveryUnwrapCooldown
import com.cybercodezilla.lastpulse.protocol.BackupEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.BackupRoutePlaintext
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import com.cybercodezilla.lastpulse.protocol.SignedDeviceProof
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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
 * Coordinates single-flight signed cloud backup registration, deterministic batch upload
 * with fresh proofs on retries, atomic receipts, resumable bounded restore, and verified deletion.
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
    private val missionLocks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(missionId: String): Mutex =
        missionLocks.getOrPut(missionId) { Mutex() }

    suspend fun registerAndSyncMission(
        missionId: String,
        recoveryBlobOverride: String = ""
    ): CloudCallResult<MissionStatusResponse> = withContext(Dispatchers.IO) {
        lockFor(missionId).withLock {
            if (!cloudPort.isConfigured) return@withLock CloudCallResult.Unconfigured
            if (repository.enforceExpiryIfDue(missionId)) {
                return@withLock CloudCallResult.HttpError(410, "EXPIRED", false)
            }
            val mission = db.missionDao().getMission(missionId)
                ?: return@withLock CloudCallResult.HttpError(404, "BAD_REQUEST", false)

            // R09 policy checks: paused/closed/expired/readOnly/clock-uncertain/consent
            val policyErr = checkUploadEligibility(mission)
            if (policyErr != null) return@withLock policyErr

            val sess = authProvider.session.value
                ?: return@withLock CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
            if (mission.cloudOwnerSubject != null && mission.cloudOwnerSubject != sess.subjectId) {
                return@withLock CloudCallResult.HttpError(403, "FORBIDDEN", false)
            }

            if (!mission.cloudRegistered) {
                val effectiveBlob = recoveryBlobOverride.ifBlank { mission.pendingRecoveryBlob.orEmpty() }
                if (effectiveBlob.isBlank()) {
                    return@withLock CloudCallResult.HttpError(409, "VALIDATION_FAILED", false)
                }
                val unsignedBody = CanonicalJson.canonicalBytes(
                    buildJsonObject {
                        put("createdAt", mission.createdAtEpochS)
                        put("creatorSignPub", mission.creatorPubSpki)
                        put("expiresAt", mission.expiresAtEpochS)
                        put("missionId", missionId)
                        put("recoveryBlob", effectiveBlob)
                        put("recoveryVersion", 1)
                    }
                )
                val bodyHash = CanonicalJson.sha256Hex(unsignedBody)
                val regRes = withFreshProofRetry(
                    missionId = missionId,
                    subjectId = sess.subjectId,
                    action = "REGISTER",
                    bodyHash = bodyHash
                ) { proof ->
                    cloudPort.registerMission(
                        RegisterMissionRequest(
                            missionId = missionId,
                            creatorSignPub = mission.creatorPubSpki,
                            createdAt = mission.createdAtEpochS,
                            expiresAt = mission.expiresAtEpochS,
                            recoveryBlob = effectiveBlob,
                            recoveryVersion = 1,
                            proof = proof
                        )
                    )
                }
                when (regRes) {
                    is CloudCallResult.Success -> {
                        db.missionDao().bindCloudOwnerSubjectIfUnset(missionId, sess.subjectId)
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
                        return@withLock regRes
                    }
                    is CloudCallResult.NetworkError -> return@withLock regRes
                    is CloudCallResult.Unconfigured -> return@withLock regRes
                }
            }

            // Stage deterministic immutable BackupEnvelopeV1 items before sending (R07)
            val pending = repository.buildAndStageCloudBackupEnvelopes(missionId)
            var anyPartialOrDeferred = false

            for (chunk in pending.chunked(Limits.CLOUD_BATCH_MAX_ITEMS)) {
                // Re-verify policy & account before every batch (R09)
                val latestMission = db.missionDao().getMission(missionId)
                    ?: return@withLock CloudCallResult.HttpError(404, "BAD_REQUEST", false)
                checkUploadEligibility(latestMission)?.let { return@withLock it }
                val activeSess = authProvider.session.value
                    ?: return@withLock CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
                if (latestMission.cloudOwnerSubject != null && latestMission.cloudOwnerSubject != activeSess.subjectId) {
                    return@withLock CloudCallResult.HttpError(403, "FORBIDDEN", false)
                }

                val envelopes = chunk.map { json.decodeFromString<BackupEnvelopeV1>(it.envelopeJson) }
                val bodyHash = CanonicalJson.sha256Hex(
                    CanonicalJson.canonicalBytes(
                        buildJsonObject {
                            put("events", JsonArray(envelopes.map { env ->
                                CanonicalJson.parseStrictJson(json.encodeToString(env))
                            }))
                        }
                    )
                )

                val batchRes = withFreshProofRetry(
                    missionId = missionId,
                    subjectId = activeSess.subjectId,
                    action = "UPLOAD_BATCH",
                    bodyHash = bodyHash
                ) { proof ->
                    cloudPort.uploadEventsBatch(
                        missionId = missionId,
                        req = UploadEventsBatchRequest(events = envelopes, proof = proof)
                    )
                }

                when (batchRes) {
                    is CloudCallResult.Success -> {
                        val data = batchRes.data
                        val resultsById = data.results.associateBy { it.eventId }
                        if (resultsById.size != data.results.size) {
                            return@withLock CloudCallResult.HttpError(422, "VALIDATION_FAILED", false)
                        }

                        var committedInChunk = 0
                        for (staged in chunk) {
                            val itemResult = resultsById[staged.cloudEventId]
                            if (itemResult == null || itemResult.hash != staged.envelopeDigest) {
                                anyPartialOrDeferred = true
                                continue
                            }
                            if (itemResult.status == "COMMITTED" || itemResult.status == "DUPLICATE") {
                                db.missionTxDao().commitCloudReceiptAndMarkStaged(
                                    db.receiptDao(),
                                    db.pendingCloudEnvelopeDao(),
                                    db.outboxDao(),
                                    CloudReceiptEntity(
                                        missionId = missionId,
                                        sourceEventId = staged.sourceEventId,
                                        sourceHash = staged.sourceHash,
                                        cloudEventId = staged.cloudEventId,
                                        cloudSeq = staged.cloudSeq,
                                        cloudEnvelopeHash = staged.envelopeDigest,
                                        cloudEnvelopeJson = staged.envelopeJson,
                                        storedAtEpochS = itemResult.storedAt ?: clockEpochS()
                                    )
                                )
                                committedInChunk++
                            } else {
                                anyPartialOrDeferred = true
                            }
                        }

                        val nextCloudState = if (!anyPartialOrDeferred && committedInChunk == chunk.size) {
                            CloudBackupState.SYNCED
                        } else {
                            CloudBackupState.REGISTERED
                        }
                        db.missionDao().updateCloudMetadata(
                            missionId = missionId,
                            registered = true,
                            cloudState = nextCloudState,
                            generation = data.generation,
                            headHash = data.headHash,
                            count = data.eventCount,
                            bytesTotal = data.bytesTotal,
                            lastError = if (anyPartialOrDeferred) "PARTIAL_OR_DEFERRED_ITEMS" else null
                        )
                        if (anyPartialOrDeferred) break
                    }
                    is CloudCallResult.HttpError -> {
                        db.missionDao().updateCloudMetadata(
                            missionId, true, CloudBackupState.REGISTERED, latestMission.cloudGeneration,
                            latestMission.cloudHeadHash, latestMission.cloudEventCount, latestMission.cloudBytesTotal,
                            batchRes.errorCode
                        )
                        return@withLock batchRes
                    }
                    is CloudCallResult.NetworkError -> {
                        // Ambiguous commit after timeout -> reconcile with server state (R07)
                        reconcileAmbiguousCloudCommits(missionId)
                        return@withLock batchRes
                    }
                    is CloudCallResult.Unconfigured -> return@withLock batchRes
                }
            }

            if (anyPartialOrDeferred) {
                return@withLock CloudCallResult.HttpError(409, "PARTIAL_OR_DEFERRED_ITEMS", true)
            }
            cloudPort.getMissionStatus(missionId)
        }
    }

    private suspend fun reconcileAmbiguousCloudCommits(missionId: String) {
        val stagedPending = db.pendingCloudEnvelopeDao().getPending(missionId)
        if (stagedPending.isEmpty()) return
        val statusRes = cloudPort.getMissionStatus(missionId) as? CloudCallResult.Success ?: return
        val serverItems = mutableMapOf<String, StoredBackupEventItem>()
        var cursor: String? = null
        var pages = 0
        do {
            val page = (cloudPort.listMissionEvents(missionId, Limits.CLOUD_PAGE_MAX_ITEMS, cursor)
                as? CloudCallResult.Success)?.data ?: break
            page.items.forEach { serverItems[it.eventId] = it }
            cursor = page.nextCursor
            pages++
        } while (cursor != null && pages <= Limits.CLOUD_MISSION_MAX_EVENTS / Limits.CLOUD_PAGE_MAX_ITEMS + 2)

        for (staged in stagedPending) {
            val found = serverItems[staged.cloudEventId] ?: continue
            if (found.hash == staged.envelopeDigest) {
                db.missionTxDao().commitCloudReceiptAndMarkStaged(
                    db.receiptDao(),
                    db.pendingCloudEnvelopeDao(),
                    db.outboxDao(),
                    CloudReceiptEntity(
                        missionId = missionId,
                        sourceEventId = staged.sourceEventId,
                        sourceHash = staged.sourceHash,
                        cloudEventId = staged.cloudEventId,
                        cloudSeq = staged.cloudSeq,
                        cloudEnvelopeHash = staged.envelopeDigest,
                        cloudEnvelopeJson = staged.envelopeJson,
                        storedAtEpochS = found.storedAt
                    )
                )
            }
        }
        val remaining = db.pendingCloudEnvelopeDao().getPending(missionId)
        db.missionDao().updateCloudMetadata(
            missionId = missionId,
            registered = true,
            cloudState = if (remaining.isEmpty()) CloudBackupState.SYNCED else CloudBackupState.REGISTERED,
            generation = statusRes.data.generation,
            headHash = statusRes.data.headHash,
            count = statusRes.data.eventCount,
            bytesTotal = statusRes.data.bytesTotal,
            lastError = null
        )
    }

    /**
     * Discovers and restores an owned mission into the isolated read-only store (R02 & R11):
     * - Reads initial status + pages boundedly (resuming via RestoreStagingEntity if interrupted)
     * - Re-reads final status and requires identical generation, eventCount, and headHash
     * - Verifies every signature, AEAD, seq, prevHash, revision chain, parents, and head digest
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
                if (delayS > 0) error("Code doesn't match — cooldown ${delayS}s applied")
                else error("Code doesn't match this mission's recovery wrapper")
            }
            unwrapCooldown.recordSuccess()
            require(wrappedPayload.creatorSignPub == rec.creatorSignPub) {
                "Creator key pin mismatch between recovery blob and server metadata"
            }
            val backupKeyBytes = CanonicalJson.base64UrlDecode(wrappedPayload.backupKey)

            val statusBefore = when (val stRes = withRetry { cloudPort.getMissionStatus(missionId) }) {
                is CloudCallResult.Success -> stRes.data
                is CloudCallResult.HttpError -> error("Status check failed: ${stRes.errorCode}")
                is CloudCallResult.NetworkError -> error("Needs internet: ${stRes.message}")
                is CloudCallResult.Unconfigured -> error("Cloud not configured")
            }
            require(statusBefore.eventCount <= Limits.CLOUD_MISSION_MAX_EVENTS) {
                "Server eventCount exceeds cap"
            }
            require(statusBefore.bytesTotal <= Limits.CLOUD_MISSION_MAX_BYTES) {
                "Server bytesTotal exceeds cap"
            }

            val existingStage = db.restoreStagingDao().get(missionId)
            val allStored = mutableListOf<StoredBackupEventItem>()
            var cursor: String? = null
            var pagesFetched = 0
            var totalBytes = 0L
            if (existingStage != null &&
                existingStage.expectedGeneration == statusBefore.generation &&
                existingStage.expectedHeadHash == statusBefore.headHash &&
                existingStage.expectedEventCount == statusBefore.eventCount &&
                existingStage.nextCursor != null
            ) {
                val resumed = json.decodeFromString<List<StoredBackupEventItem>>(existingStage.stagedItemsJson)
                allStored.addAll(resumed)
                cursor = existingStage.nextCursor
                pagesFetched = existingStage.pagesFetched
                totalBytes = existingStage.totalBytesFetched
            }

            val seenCursors = mutableSetOf<String>()
            val maxPages = 25

            do {
                if (cursor != null && !seenCursors.add(cursor)) {
                    error("Repeated pagination cursor detected; restore aborted")
                }
                pagesFetched++
                require(pagesFetched <= maxPages) { "Exceeded maximum restore page bound ($maxPages)" }

                val pageRes = withRetry { cloudPort.listMissionEvents(missionId, Limits.CLOUD_PAGE_MAX_ITEMS, cursor) }
                val page = when (pageRes) {
                    is CloudCallResult.Success -> pageRes.data
                    is CloudCallResult.HttpError -> error("Event paging failed: ${pageRes.errorCode}")
                    is CloudCallResult.NetworkError -> error("Interrupted mid-paging (cursor checkpoint saved): ${pageRes.message}")
                    is CloudCallResult.Unconfigured -> error("Cloud not configured")
                }
                require(page.generation == statusBefore.generation) {
                    "Server state mutated during paging (generation changed); restart restore"
                }
                for (item in page.items) {
                    totalBytes += json.encodeToString(item.envelope).toByteArray(Charsets.UTF_8).size
                    require(totalBytes <= Limits.CLOUD_MISSION_MAX_BYTES) { "Restore bytes exceed 4 MiB cap" }
                    allStored.add(item)
                    require(allStored.size <= Limits.CLOUD_MISSION_MAX_EVENTS) { "Restore count exceeds 500 event cap" }
                }
                cursor = page.nextCursor
                db.restoreStagingDao().upsert(
                    RestoreStagingEntity(
                        missionId = missionId,
                        creatorPubSpki = rec.creatorSignPub,
                        expiresAtEpochS = rec.expiresAt,
                        nextCursor = cursor,
                        expectedSeq = allStored.size + 1,
                        expectedPrevHash = allStored.lastOrNull()?.hash,
                        expectedGeneration = statusBefore.generation,
                        expectedEventCount = statusBefore.eventCount,
                        expectedHeadHash = statusBefore.headHash,
                        totalBytesFetched = totalBytes,
                        pagesFetched = pagesFetched,
                        stagedItemsJson = json.encodeToString(allStored),
                        updatedAtEpochS = clockEpochS()
                    )
                )
            } while (cursor != null)

            // Re-read status AFTER paging completes (R11)
            val statusAfter = when (val stAfterRes = withRetry { cloudPort.getMissionStatus(missionId) }) {
                is CloudCallResult.Success -> stAfterRes.data
                is CloudCallResult.HttpError -> error("Post-paging status check failed: ${stAfterRes.errorCode}")
                is CloudCallResult.NetworkError -> error("Post-paging status unavailable: ${stAfterRes.message}")
                is CloudCallResult.Unconfigured -> error("Cloud not configured")
            }
            require(
                statusAfter.generation == statusBefore.generation &&
                    statusAfter.eventCount == statusBefore.eventCount &&
                    statusAfter.headHash == statusBefore.headHash
            ) {
                "Server mutated between restore pages; restart restore"
            }
            require(allStored.size == statusAfter.eventCount) {
                "Paged event count (${allStored.size}) does not match server eventCount (${statusAfter.eventCount})"
            }

            // Full cryptographic + chain + parent + head verification (never publish damaged suffix)
            val verifiedList = mutableListOf<Pair<BackupEnvelopeV1, BackupRoutePlaintext>>()
            var expectedSeq = 1
            var expectedPrevHash: String? = null
            var expectedPrevSourceId: String? = null
            var lastRevision = 0
            val nowS = clockEpochS()

            for (item in allStored.sortedBy { it.seq }) {
                val env = item.envelope
                require(env.header.missionId == missionId) { "Envelope missionId mismatch" }
                require(env.header.expiresAt > nowS) { "Cloud backup event expired" }
                require(env.header.seq == expectedSeq) { "Sequence gap at seq=${env.header.seq}, expected $expectedSeq" }
                require(env.header.prevHash == expectedPrevHash) { "Missing predecessor at seq=${env.header.seq}" }
                val digest = EnvelopeCodec.backupEnvelopeDigest(env)
                require(digest == item.hash) { "Envelope digest mismatch at seq=${env.header.seq}" }

                val pt = EnvelopeCodec.verifyAndDecryptBackupEnvelope(
                    envelope = env,
                    expectedCreatorPubSpki = rec.creatorSignPub,
                    backupKeyBytes = backupKeyBytes
                )
                if (expectedSeq == 1) {
                    require(pt.revision == 1 && pt.parentIds.isEmpty()) {
                        "Root backup revision must be revision 1 with empty parents"
                    }
                } else {
                    require(pt.revision > lastRevision) { "Non-monotonic route revision at seq=$expectedSeq" }
                    require(expectedPrevSourceId != null && expectedPrevSourceId in pt.parentIds) {
                        "Broken decrypted parent link at seq=$expectedSeq"
                    }
                }
                verifiedList.add(env to pt)
                expectedPrevHash = digest
                expectedPrevSourceId = pt.sourceEventId
                lastRevision = pt.revision
                expectedSeq++
            }

            if (statusAfter.eventCount > 0) {
                require(expectedPrevHash == statusAfter.headHash) {
                    "Verified chain head digest does not match authoritative headHash"
                }
            }

            val hasRoot = verifiedList.isNotEmpty()
            require(hasRoot) { "No verified root route — cannot reconstruct route" }

            repository.saveReadOnlyRestoredMission(
                missionId = missionId,
                creatorPubSpki = rec.creatorSignPub,
                expiresAtEpochS = rec.expiresAt,
                cloudGeneration = statusAfter.generation,
                cloudHeadHash = statusAfter.headHash,
                isCompleteChain = true,
                restoredEnvelopes = verifiedList,
                backupKeyBytes = backupKeyBytes
            )

            RestoreProgressResult(
                missionId = missionId,
                verifiedRevisions = verifiedList.size,
                skippedUnverifiedCount = 0,
                isCompleteChain = true,
                hasRootRoute = true,
                message = "Restored ${verifiedList.size} verified revision(s) in isolated read-only mode."
            )
        }
    }

    suspend fun deleteCloudMission(missionId: String): CloudCallResult<DeleteMissionResponse> =
        withContext(Dispatchers.IO) {
            lockFor(missionId).withLock {
                if (!cloudPort.isConfigured) return@withLock CloudCallResult.Unconfigured
                val sess = authProvider.session.value
                    ?: return@withLock CloudCallResult.HttpError(401, "UNAUTHORIZED", false)
                val bodyHash = CanonicalJson.sha256Hex(
                    CanonicalJson.canonicalBytes(buildJsonObject { put("confirm", true) })
                )
                val delRes = withFreshProofRetry(
                    missionId = missionId,
                    subjectId = sess.subjectId,
                    action = "DELETE",
                    bodyHash = bodyHash
                ) { proof ->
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
        }

    suspend fun requestLostKeyErasureReview(missionId: String): CloudCallResult<ErasureRequestResponse> =
        withContext(Dispatchers.IO) {
            cloudPort.createErasureRequest(
                missionId,
                CreateErasureRequest(confirmRequest = true, clientRequestId = UUID.randomUUID().toString().lowercase())
            )
        }

    private fun checkUploadEligibility(mission: MissionEntity): CloudCallResult.HttpError? {
        if (mission.isReadOnlyRestored) return CloudCallResult.HttpError(403, "READ_ONLY_RESTORED", false)
        if (!mission.cloudConsentForRoot || !mission.cloudSyncEnabled || !mission.cloudRecoveryVerified) {
            return CloudCallResult.HttpError(403, "CONSENT_OR_SETUP_MISSING", false)
        }
        if (mission.state == MissionState.PAUSED) return CloudCallResult.HttpError(409, "MISSION_PAUSED", true)
        if (mission.state == MissionState.CLOSED || mission.state == MissionState.PURGED) {
            return CloudCallResult.HttpError(409, "MISSION_CLOSED", false)
        }
        val nowS = clockEpochS()
        if (nowS >= mission.expiresAtEpochS || mission.state == MissionState.EXPIRED) {
            return CloudCallResult.HttpError(410, "EXPIRED", false)
        }
        if (nowS + 300L < mission.maxSeenWallEpochS) {
            return CloudCallResult.HttpError(409, "CLOCK_UNCERTAIN", false)
        }
        return null
    }

    /**
     * Obtains a fresh one-use challenge and device signature on EVERY retry attempt (R07).
     */
    private suspend fun <T> withFreshProofRetry(
        missionId: String,
        subjectId: String,
        action: String,
        bodyHash: String,
        executeWithProof: suspend (SignedDeviceProof) -> CloudCallResult<T>
    ): CloudCallResult<T> {
        return withRetry {
            val chRes = cloudPort.createChallenge(
                CreateChallengeRequest(
                    missionId = missionId,
                    deviceKeyId = repository.signer.deviceKeyId,
                    action = action,
                    bodyHash = bodyHash
                )
            )
            when (chRes) {
                is CloudCallResult.Success -> {
                    val ch = chRes.data
                    val proof = EnvelopeCodec.signDeviceProof(
                        challengeId = ch.challengeId,
                        nonce = ch.nonce,
                        sub = subjectId,
                        missionId = missionId,
                        action = action,
                        bodyHash = bodyHash,
                        expiresAt = ch.expiresAt,
                        signer = repository.signer
                    )
                    executeWithProof(proof)
                }
                is CloudCallResult.HttpError -> chRes
                is CloudCallResult.NetworkError -> chRes
                is CloudCallResult.Unconfigured -> chRes
            }
        }
    }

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
