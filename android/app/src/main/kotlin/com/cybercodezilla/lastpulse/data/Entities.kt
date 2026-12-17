package com.cybercodezilla.lastpulse.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cybercodezilla.lastpulse.domain.CloudBackupState
import com.cybercodezilla.lastpulse.domain.DeliveryState
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.MissionState

@Entity(tableName = "local_identity")
data class LocalIdentityEntity(
    @PrimaryKey val deviceKeyId: String,
    val publicKeySpki: String,
    val installId: String,
    val alias: String,
    val createdAtEpochS: Long
)

@Entity(tableName = "missions")
data class MissionEntity(
    @PrimaryKey val missionId: String,
    val creatorKeyId: String,
    val creatorPubSpki: String,
    val state: MissionState,
    val rosterVersion: Int,
    val createdAtEpochS: Long,
    val expiresAtEpochS: Long,
    val maxSeenWallEpochS: Long,
    val isReadOnlyRestored: Boolean,
    val isSyntheticDemo: Boolean,
    val cloudConsentForRoot: Boolean,
    val cloudSyncEnabled: Boolean,
    val cloudRecoveryVerified: Boolean,
    val cloudRegistered: Boolean = false,
    val cloudState: CloudBackupState,
    val cloudGeneration: Int,
    val cloudHeadHash: String?,
    val cloudEventCount: Int,
    val cloudBytesTotal: Long,
    val lastCloudError: String?,
    val cloudOwnerSubject: String? = null,
    val pendingRecoveryBlob: String? = null,
    val rosterConfirmedByPeersCsv: String = ""
)

@Entity(
    tableName = "roster_members",
    primaryKeys = ["missionId", "deviceKeyId"],
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("missionId")]
)
data class RosterMemberEntity(
    val missionId: String,
    val deviceKeyId: String,
    val publicKeySpki: String,
    val alias: String,
    val shareHistory: Boolean,
    val isCreator: Boolean,
    val isReachable: Boolean,
    val lastContactEpochS: Long?,
    val lastKnownRevisionId: String?,
    val lastCsiScore: Int?,
    val lastStressState: String?,
    val lastTelemetryQuality: String?,
    val lastChargePercent: Int?,
    val lastTempC: Double?,
    val lastSampleAgeS: Long?,
    val lastSampleReceivedElapsedMs: Long? = null,
    val lastSessionSeq: Long = 0L
)

@Entity(
    tableName = "events",
    primaryKeys = ["missionId", "eventId"],
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["missionId", "committedAtEpochS"]),
        Index(value = ["missionId", "envelopeHash"])
    ]
)
data class EventEntity(
    val missionId: String,
    val eventId: String,
    val envelopeHash: String,
    val authorKeyId: String,
    val priority: EventPriority,
    val cloudAllowed: Boolean,
    val expiresAtEpochS: Long,
    val envelopeJson: String,
    val committedAtEpochS: Long,
    val isQuarantined: Boolean = false
)

@Entity(
    tableName = "peer_event_grants",
    primaryKeys = ["missionId", "peerKeyId", "eventId"],
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["missionId", "peerKeyId"])]
)
data class PeerEventGrantEntity(
    val missionId: String,
    val peerKeyId: String,
    val eventId: String,
    val grantedAtEpochS: Long
)

@Entity(
    tableName = "peer_receipts",
    primaryKeys = ["missionId", "eventId", "receiverKeyId"],
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("missionId")]
)
data class PeerReceiptEntity(
    val missionId: String,
    val eventId: String,
    val receiverKeyId: String,
    val envelopeHash: String,
    val receiptJson: String,
    val verifiedAtEpochS: Long
)

@Entity(
    tableName = "outbox",
    primaryKeys = ["missionId", "eventId", "destination"],
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["missionId", "state", "priority"])]
)
data class OutboxEntity(
    val missionId: String,
    val eventId: String,
    val destination: String, // "PEER:<deviceKeyId>" or "CLOUD"
    val priority: EventPriority,
    val state: DeliveryState,
    val attempts: Int,
    val nextAttemptEpochS: Long,
    val lastErrorCode: String?,
    val envelopeHash: String
)

@Entity(
    tableName = "pending_cloud_envelopes",
    primaryKeys = ["missionId", "sourceEventId"],
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["missionId", "cloudSeq"])]
)
data class PendingCloudEnvelopeEntity(
    val missionId: String,
    val sourceEventId: String,
    val sourceHash: String,
    val cloudSeq: Int,
    val cloudEventId: String,
    val prevHash: String?,
    val envelopeDigest: String,
    val envelopeJson: String,
    val status: String // PENDING | COMMITTED
)

@Entity(
    tableName = "cloud_receipts",
    primaryKeys = ["missionId", "sourceEventId"],
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("missionId")]
)
data class CloudReceiptEntity(
    val missionId: String,
    val sourceEventId: String,
    val sourceHash: String,
    val cloudEventId: String,
    val cloudSeq: Int,
    val cloudEnvelopeHash: String,
    val cloudEnvelopeJson: String,
    val storedAtEpochS: Long
)

@Entity(
    tableName = "restored_missions"
)
data class RestoredMissionEntity(
    @PrimaryKey val missionId: String,
    val creatorKeyId: String,
    val creatorPubSpki: String,
    val createdAtEpochS: Long,
    val expiresAtEpochS: Long,
    val cloudHeadHash: String?,
    val cloudGeneration: Int,
    val cloudEventCount: Int,
    val isCompleteChain: Boolean,
    val restoredAtEpochS: Long
)

@Entity(
    tableName = "restored_revisions",
    primaryKeys = ["missionId", "cloudSeq"],
    foreignKeys = [
        ForeignKey(
            entity = RestoredMissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("missionId")]
)
data class RestoredRevisionEntity(
    val missionId: String,
    val cloudSeq: Int,
    val sourceEventId: String,
    val sourceHash: String,
    val cloudDigest: String,
    val envelopeJson: String,
    val parentIdsCsv: String,
    val revision: Int,
    val createdAtEpochS: Long
)

@Entity(tableName = "restore_staging")
data class RestoreStagingEntity(
    @PrimaryKey val missionId: String,
    val creatorPubSpki: String,
    val expiresAtEpochS: Long,
    val nextCursor: String?,
    val expectedSeq: Int,
    val expectedPrevHash: String?,
    val expectedGeneration: Int,
    val expectedEventCount: Int,
    val expectedHeadHash: String?,
    val totalBytesFetched: Long,
    val pagesFetched: Int,
    val stagedItemsJson: String,
    val updatedAtEpochS: Long
)

@Entity(
    tableName = "role_hints",
    primaryKeys = ["missionId"],
    foreignKeys = [
        ForeignKey(
            entity = MissionEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class RoleHintEntity(
    val missionId: String,
    val holderKeyId: String?,
    val holderAlias: String?,
    val reasonCodesCsv: String,
    val routeRevisionId: String?,
    val observedAtElapsedMs: Long,
    val isLocalSubgroupOnly: Boolean
)

@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 1,
    val localAlias: String = "Trekker",
    val cloudSyncOptIn: Boolean = false,
    val highContrastMode: Boolean = false,
    val reduceMotionOverride: Boolean = false
)
