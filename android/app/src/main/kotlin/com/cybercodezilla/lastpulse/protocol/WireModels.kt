package com.cybercodezilla.lastpulse.protocol

import com.cybercodezilla.lastpulse.domain.CloudRouteV1
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.Limits
import kotlinx.serialization.Serializable

@Serializable
enum class PeerMessageType {
    HELLO,
    CHALLENGE,
    PROOF,
    ROSTER,
    ROSTER_ACK,
    INVENTORY,
    WANT,
    EVENT,
    RECEIPT,
    STATUS,
    PING,
    PONG,
    ROLE_HINT,
    CLOSE_NOTICE,
    ERROR
}

@Serializable
data class PeerFrame(
    val version: Int = Limits.PROTOCOL_VERSION,
    val type: PeerMessageType,
    val missionId: String,
    val payloadJson: String
)

@Serializable
data class HelloPayload(
    val deviceKeyId: String,
    val publicKeySpki: String,
    val alias: String,
    val protocolVersion: Int = Limits.PROTOCOL_VERSION
)

@Serializable
data class ChallengePayload(
    val challengeId: String,
    val nonce: String,
    val issuedAtEpochS: Long,
    val expiresAtEpochS: Long
)

@Serializable
data class ChallengeProofPayload(
    val challengeId: String,
    val nonce: String,
    val missionId: String,
    val signerKeyId: String,
    val signerPubSpki: String,
    val peerKeyId: String,
    val protocolVersion: Int = Limits.PROTOCOL_VERSION,
    val signature: String
)

@Serializable
data class RosterMemberWire(
    val deviceKeyId: String,
    val publicKeySpki: String,
    val alias: String,
    val shareHistory: Boolean
)

@Serializable
data class RosterBundlePayload(
    val version: Int = Limits.PROTOCOL_VERSION,
    val missionId: String,
    val rosterVersion: Int,
    val creatorKeyId: String,
    val creatorPubSpki: String,
    val createdAtEpochS: Long,
    val expiresAtEpochS: Long,
    val members: List<RosterMemberWire>,
    val wrappedMissionKeyBase64Url: String,
    val creatorSignature: String
)

@Serializable
data class RosterAckPayload(
    val missionId: String,
    val rosterVersion: Int,
    val receiverKeyId: String,
    val committedAtEpochS: Long,
    val signature: String
)

@Serializable
data class PeerEnvelopeV1(
    val version: Int = Limits.PROTOCOL_VERSION,
    val missionId: String,
    val rosterVersion: Int,
    val authorKeyId: String,
    val eventId: String,
    val priority: EventPriority,
    val cloudAllowed: Boolean,
    val expiresAt: Long,
    val ciphertext: String,
    val signature: String
)

@Serializable
data class PeerReceiptV1(
    val version: Int = Limits.PROTOCOL_VERSION,
    val missionId: String,
    val rosterVersion: Int,
    val eventId: String,
    val envelopeHash: String,
    val receiverKeyId: String,
    val committedAtEpochS: Long,
    val signature: String
)

@Serializable
data class InventoryItemWire(
    val eventId: String,
    val envelopeHash: String
)

@Serializable
data class InventoryPagePayload(
    val sessionId: String,
    val pageIndex: Int,
    val isLastPage: Boolean,
    val items: List<InventoryItemWire>
)

@Serializable
data class WantPayload(
    val sessionId: String,
    val eventIds: List<String>
)

@Serializable
data class PeerStatusPayload(
    val missionId: String,
    val senderKeyId: String,
    val sessionSeq: Long,
    val sampleAgeS: Long,
    val chargePercent: Int?,
    val tempC: Double?,
    val csiScore: Int?,
    val stressState: String,
    val quality: String,
    val latestRouteRevisionId: String?,
    val isSynthetic: Boolean = false,
    val signature: String
)

@Serializable
data class PingPayload(
    val probeId: String,
    val sentElapsedMs: Long
)

@Serializable
data class PongPayload(
    val probeId: String,
    val sentElapsedMs: Long
)

@Serializable
data class CloseNoticePayload(
    val missionId: String,
    val issuerKeyId: String,
    val closedAtEpochS: Long,
    val reason: String,
    val signature: String
)

@Serializable
data class PeerErrorPayload(
    val code: String,
    val message: String
)

// ---- Frozen Cloud Contract Models (§16) ----

@Serializable
data class BackupHeaderV1(
    val v: Int = 1,
    val missionId: String,
    val seq: Int,
    val eventId: String,
    val prevHash: String? = null,
    val authorKeyId: String,
    val cloudAllowed: Boolean = true,
    val expiresAt: Long,
    val recoveryDomain: String = Limits.RECOVERY_DOMAIN
)

@Serializable
data class BackupRoutePlaintext(
    val sourceEventId: String,
    val sourceHash: String,
    val parentIds: List<String>,
    val revision: Int,
    val route: CloudRouteV1,
    val createdAt: Long
)

@Serializable
data class BackupEnvelopeV1(
    val header: BackupHeaderV1,
    val ciphertext: String,
    val signature: String
)

@Serializable
data class SignedDeviceProof(
    val challengeId: String,
    val nonce: String,
    val deviceKeyId: String,
    val bodyHash: String,
    val signature: String
)
