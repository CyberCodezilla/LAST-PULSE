package com.cybercodezilla.lastpulse.cloud

import com.cybercodezilla.lastpulse.protocol.BackupEnvelopeV1
import com.cybercodezilla.lastpulse.protocol.SignedDeviceProof
import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val status: String,
    val protocolVersion: Int,
    val timestamp: Long
)

@Serializable
data class CreateChallengeRequest(
    val missionId: String,
    val deviceKeyId: String,
    val action: String,
    val bodyHash: String
)

@Serializable
data class ChallengeResponse(
    val challengeId: String,
    val nonce: String,
    val expiresAt: Long
)

@Serializable
data class RegisterMissionRequest(
    val missionId: String,
    val creatorSignPub: String,
    val createdAt: Long,
    val expiresAt: Long,
    val recoveryBlob: String,
    val recoveryVersion: Int = 1,
    val proof: SignedDeviceProof
)

@Serializable
data class RegisterMissionResponse(
    val missionId: String,
    val state: String,
    val generation: Int,
    val recoveryVersion: Int,
    val registeredAt: Long
)

@Serializable
data class MissionSummaryItem(
    val missionId: String,
    val createdAt: Long,
    val expiresAt: Long,
    val state: String,
    val backupAvailable: Boolean,
    val recoveryVersion: Int
)

@Serializable
data class MissionListResponse(
    val items: List<MissionSummaryItem>,
    val nextCursor: String? = null
)

@Serializable
data class MissionStatusResponse(
    val missionId: String,
    val eventCount: Int,
    val bytesTotal: Long,
    val expiresAt: Long,
    val state: String,
    val headHash: String? = null,
    val generation: Int,
    val recoveryVersion: Int
)

@Serializable
data class RecoveryBlobResponse(
    val missionId: String,
    val recoveryBlob: String,
    val recoveryVersion: Int,
    val creatorSignPub: String,
    val expiresAt: Long
)

@Serializable
data class RotateRecoveryRequest(
    val recoveryBlob: String,
    val expectedVersion: Int,
    val proof: SignedDeviceProof
)

@Serializable
data class RotateRecoveryResponse(
    val missionId: String,
    val recoveryVersion: Int
)

@Serializable
data class UploadEventsBatchRequest(
    val events: List<BackupEnvelopeV1>,
    val proof: SignedDeviceProof
)

@Serializable
data class BatchItemResult(
    val eventId: String,
    val hash: String,
    val status: String, // COMMITTED, DUPLICATE, DEFERRED, REJECTED
    val storedAt: Long? = null,
    val errorCode: String? = null
)

@Serializable
data class UploadEventsBatchResponse(
    val results: List<BatchItemResult>,
    val headHash: String? = null,
    val generation: Int,
    val eventCount: Int,
    val bytesTotal: Long
)

@Serializable
data class StoredBackupEventItem(
    val seq: Int,
    val eventId: String,
    val hash: String,
    val storedAt: Long,
    val envelope: BackupEnvelopeV1
)

@Serializable
data class MissionEventsPageResponse(
    val items: List<StoredBackupEventItem>,
    val nextCursor: String? = null,
    val headHash: String? = null,
    val generation: Int
)

@Serializable
data class DeleteMissionRequest(
    val confirm: Boolean = true,
    val proof: SignedDeviceProof
)

@Serializable
data class DeleteMissionResponse(
    val missionId: String,
    val status: String,
    val generation: Int
)

@Serializable
data class DeletionStatusResponse(
    val missionId: String,
    val status: String, // PENDING, COMPLETED
    val requestedAt: Long,
    val completedAt: Long? = null
)

@Serializable
data class CreateErasureRequest(
    val confirmRequest: Boolean = true,
    val clientRequestId: String
)

@Serializable
data class ErasureRequestResponse(
    val caseId: String,
    val missionId: String,
    val status: String, // PENDING_REVIEW, APPROVED_COMPLETED, DENIED
    val createdAt: Long,
    val updatedAt: Long? = null
)

@Serializable
data class ErrorDetail(
    val code: String,
    val retryable: Boolean
)

@Serializable
data class ErrorResponse(
    val requestId: String,
    val error: ErrorDetail
)
