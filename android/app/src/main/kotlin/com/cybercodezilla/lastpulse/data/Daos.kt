package com.cybercodezilla.lastpulse.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.cybercodezilla.lastpulse.domain.CloudBackupState
import com.cybercodezilla.lastpulse.domain.DeliveryState
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.MissionState
import kotlinx.coroutines.flow.Flow

@Dao
interface IdentityDao {
    @Query("SELECT * FROM local_identity LIMIT 1")
    suspend fun get(): LocalIdentityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(identity: LocalIdentityEntity)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1")
    fun observe(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun get(): SettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: SettingsEntity)
}

@Dao
interface MissionDao {
    @Query("SELECT * FROM missions ORDER BY createdAtEpochS DESC")
    fun observeAll(): Flow<List<MissionEntity>>

    @Query("SELECT * FROM missions WHERE missionId = :missionId")
    fun observeMission(missionId: String): Flow<MissionEntity?>

    @Query("SELECT * FROM missions WHERE missionId = :missionId")
    suspend fun getMission(missionId: String): MissionEntity?

    @Query("SELECT * FROM missions WHERE state IN ('DRAFT', 'PAIRING', 'ACTIVE', 'PAUSED') ORDER BY createdAtEpochS DESC LIMIT 1")
    suspend fun getCurrentActiveMission(): MissionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mission: MissionEntity)

    @Query("UPDATE missions SET state = :state WHERE missionId = :missionId")
    suspend fun updateState(missionId: String, state: MissionState)

    @Query("UPDATE missions SET maxSeenWallEpochS = :maxWall WHERE missionId = :missionId")
    suspend fun updateMaxSeenWall(missionId: String, maxWall: Long)

    @Query("UPDATE missions SET cloudSyncEnabled = :enabled, cloudState = :cloudState WHERE missionId = :missionId")
    suspend fun updateCloudSync(missionId: String, enabled: Boolean, cloudState: CloudBackupState)

    @Query("UPDATE missions SET cloudRecoveryVerified = :verified, cloudState = :cloudState WHERE missionId = :missionId")
    suspend fun updateCloudRecoveryVerified(missionId: String, verified: Boolean, cloudState: CloudBackupState)

    @Query(
        "UPDATE missions SET cloudRegistered = :registered, cloudState = :cloudState, " +
            "cloudGeneration = :generation, cloudHeadHash = :headHash, cloudEventCount = :count, " +
            "cloudBytesTotal = :bytesTotal, lastCloudError = :lastError WHERE missionId = :missionId"
    )
    suspend fun updateCloudMetadata(
        missionId: String,
        registered: Boolean,
        cloudState: CloudBackupState,
        generation: Int,
        headHash: String?,
        count: Int,
        bytesTotal: Long,
        lastError: String?
    )

    @Query("DELETE FROM missions WHERE missionId = :missionId")
    suspend fun deleteMission(missionId: String)
}

@Dao
interface RosterDao {
    @Query("SELECT * FROM roster_members WHERE missionId = :missionId ORDER BY isCreator DESC, alias ASC")
    fun observeMembers(missionId: String): Flow<List<RosterMemberEntity>>

    @Query("SELECT * FROM roster_members WHERE missionId = :missionId")
    suspend fun getMembers(missionId: String): List<RosterMemberEntity>

    @Query("SELECT * FROM roster_members WHERE missionId = :missionId AND deviceKeyId = :deviceKeyId")
    suspend fun getMember(missionId: String, deviceKeyId: String): RosterMemberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(members: List<RosterMemberEntity>)

    @Query(
        "UPDATE roster_members SET isReachable = :reachable, lastContactEpochS = :contactAt " +
            "WHERE missionId = :missionId AND deviceKeyId = :deviceKeyId"
    )
    suspend fun updateReachability(missionId: String, deviceKeyId: String, reachable: Boolean, contactAt: Long?)

    @Query(
        "UPDATE roster_members SET lastCsiScore = :csi, lastStressState = :stressState, " +
            "lastTelemetryQuality = :quality, lastChargePercent = :charge, lastTempC = :tempC, " +
            "lastSampleAgeS = :ageS, lastKnownRevisionId = :revId, lastContactEpochS = :contactAt, " +
            "isReachable = 1 WHERE missionId = :missionId AND deviceKeyId = :deviceKeyId"
    )
    suspend fun updatePeerTelemetry(
        missionId: String,
        deviceKeyId: String,
        csi: Int?,
        stressState: String?,
        quality: String?,
        charge: Int?,
        tempC: Double?,
        ageS: Long?,
        revId: String?,
        contactAt: Long
    )
}

@Dao
interface EventDao {
    @Query("SELECT * FROM events WHERE missionId = :missionId ORDER BY committedAtEpochS ASC, eventId ASC")
    fun observeEvents(missionId: String): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE missionId = :missionId ORDER BY committedAtEpochS ASC, eventId ASC")
    suspend fun getEvents(missionId: String): List<EventEntity>

    @Query("SELECT * FROM events WHERE missionId = :missionId AND eventId = :eventId")
    suspend fun getEvent(missionId: String, eventId: String): EventEntity?

    @Query("SELECT COUNT(*) FROM events WHERE missionId = :missionId AND isQuarantined = 0")
    suspend fun countEvents(missionId: String): Int

    @Query("SELECT COUNT(*) FROM events WHERE missionId = :missionId AND priority = :priority AND isQuarantined = 0")
    suspend fun countEventsByPriority(missionId: String, priority: EventPriority): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStrict(event: EventEntity)

    @Query("UPDATE events SET isQuarantined = 1 WHERE missionId = :missionId AND eventId = :eventId")
    suspend fun markQuarantined(missionId: String, eventId: String)
}

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM peer_receipts WHERE missionId = :missionId")
    fun observePeerReceipts(missionId: String): Flow<List<PeerReceiptEntity>>

    @Query("SELECT * FROM peer_receipts WHERE missionId = :missionId")
    suspend fun getPeerReceipts(missionId: String): List<PeerReceiptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeerReceipt(receipt: PeerReceiptEntity)

    @Query("SELECT * FROM cloud_receipts WHERE missionId = :missionId ORDER BY cloudSeq ASC")
    fun observeCloudReceipts(missionId: String): Flow<List<CloudReceiptEntity>>

    @Query("SELECT * FROM cloud_receipts WHERE missionId = :missionId ORDER BY cloudSeq ASC")
    suspend fun getCloudReceipts(missionId: String): List<CloudReceiptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCloudReceipt(receipt: CloudReceiptEntity)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox WHERE missionId = :missionId ORDER BY priority ASC, nextAttemptEpochS ASC")
    fun observeOutbox(missionId: String): Flow<List<OutboxEntity>>

    @Query(
        "SELECT * FROM outbox WHERE missionId = :missionId AND destination LIKE 'PEER:%' " +
            "AND state IN ('QUEUED', 'RETRY_WAIT', 'DEFERRED') " +
            "ORDER BY CASE WHEN priority = 'CRITICAL' THEN 0 ELSE 1 END, nextAttemptEpochS ASC"
    )
    suspend fun getPendingPeerOutbox(missionId: String): List<OutboxEntity>

    @Query(
        "SELECT * FROM outbox WHERE missionId = :missionId AND destination = 'CLOUD' " +
            "AND state IN ('QUEUED', 'RETRY_WAIT', 'DEFERRED') ORDER BY nextAttemptEpochS ASC"
    )
    suspend fun getPendingCloudOutbox(missionId: String): List<OutboxEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<OutboxEntity>)

    @Query(
        "UPDATE outbox SET state = :state, attempts = :attempts, nextAttemptEpochS = :nextAttemptEpochS, " +
            "lastErrorCode = :lastError WHERE missionId = :missionId AND eventId = :eventId AND destination = :destination"
    )
    suspend fun updateAttempt(
        missionId: String,
        eventId: String,
        destination: String,
        state: DeliveryState,
        attempts: Int,
        nextAttemptEpochS: Long,
        lastError: String?
    )

    @Query(
        "UPDATE outbox SET state = 'CANCELLED' WHERE missionId = :missionId AND state != 'VERIFIED'"
    )
    suspend fun cancelAllPending(missionId: String)

    @Query(
        "UPDATE outbox SET state = 'CANCELLED' WHERE missionId = :missionId AND destination = 'CLOUD' AND state != 'VERIFIED'"
    )
    suspend fun cancelCloudPending(missionId: String)
}

@Dao
interface RoleHintDao {
    @Query("SELECT * FROM role_hints WHERE missionId = :missionId")
    fun observe(missionId: String): Flow<RoleHintEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(hint: RoleHintEntity)
}

@Dao
interface MissionTxDao {
    @Transaction
    suspend fun commitEventWithOutbox(
        eventDao: EventDao,
        outboxDao: OutboxDao,
        event: EventEntity,
        outboxItems: List<OutboxEntity>
    ) {
        eventDao.insertStrict(event)
        if (outboxItems.isNotEmpty()) {
            outboxDao.upsertAll(outboxItems)
        }
    }
}
