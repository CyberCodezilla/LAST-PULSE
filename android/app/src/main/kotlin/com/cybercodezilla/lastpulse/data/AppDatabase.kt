package com.cybercodezilla.lastpulse.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cybercodezilla.lastpulse.domain.CloudBackupState
import com.cybercodezilla.lastpulse.domain.DeliveryState
import com.cybercodezilla.lastpulse.domain.EventPriority
import com.cybercodezilla.lastpulse.domain.MissionState

class EnumConverters {
    @TypeConverter fun toMissionState(v: String): MissionState = MissionState.valueOf(v)
    @TypeConverter fun fromMissionState(v: MissionState): String = v.name
    @TypeConverter fun toDeliveryState(v: String): DeliveryState = DeliveryState.valueOf(v)
    @TypeConverter fun fromDeliveryState(v: DeliveryState): String = v.name
    @TypeConverter fun toCloudBackupState(v: String): CloudBackupState = CloudBackupState.valueOf(v)
    @TypeConverter fun fromCloudBackupState(v: CloudBackupState): String = v.name
    @TypeConverter fun toEventPriority(v: String): EventPriority = EventPriority.valueOf(v)
    @TypeConverter fun fromEventPriority(v: EventPriority): String = v.name
}

@Database(
    entities = [
        LocalIdentityEntity::class,
        MissionEntity::class,
        RosterMemberEntity::class,
        EventEntity::class,
        PeerEventGrantEntity::class,
        PeerReceiptEntity::class,
        OutboxEntity::class,
        PendingCloudEnvelopeEntity::class,
        CloudReceiptEntity::class,
        RestoredMissionEntity::class,
        RestoredRevisionEntity::class,
        RestoreStagingEntity::class,
        RoleHintEntity::class,
        SettingsEntity::class
    ],
    version = 2,
    exportSchema = true
)
@TypeConverters(EnumConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun identityDao(): IdentityDao
    abstract fun settingsDao(): SettingsDao
    abstract fun missionDao(): MissionDao
    abstract fun rosterDao(): RosterDao
    abstract fun eventDao(): EventDao
    abstract fun peerEventGrantDao(): PeerEventGrantDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun pendingCloudEnvelopeDao(): PendingCloudEnvelopeDao
    abstract fun restoredMissionDao(): RestoredMissionDao
    abstract fun restoreStagingDao(): RestoreStagingDao
    abstract fun outboxDao(): OutboxDao
    abstract fun roleHintDao(): RoleHintDao
    abstract fun missionTxDao(): MissionTxDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE missions ADD COLUMN cloudOwnerSubject TEXT")
                db.execSQL("ALTER TABLE missions ADD COLUMN pendingRecoveryBlob TEXT")
                db.execSQL("ALTER TABLE missions ADD COLUMN rosterConfirmedByPeersCsv TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE roster_members ADD COLUMN lastSampleReceivedElapsedMs INTEGER")
                db.execSQL("ALTER TABLE roster_members ADD COLUMN lastSessionSeq INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS peer_event_grants (
                        missionId TEXT NOT NULL,
                        peerKeyId TEXT NOT NULL,
                        eventId TEXT NOT NULL,
                        grantedAtEpochS INTEGER NOT NULL,
                        PRIMARY KEY(missionId, peerKeyId, eventId),
                        FOREIGN KEY(missionId) REFERENCES missions(missionId) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_peer_event_grants_missionId_peerKeyId ON peer_event_grants(missionId, peerKeyId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_cloud_envelopes (
                        missionId TEXT NOT NULL,
                        sourceEventId TEXT NOT NULL,
                        sourceHash TEXT NOT NULL,
                        cloudSeq INTEGER NOT NULL,
                        cloudEventId TEXT NOT NULL,
                        prevHash TEXT,
                        envelopeDigest TEXT NOT NULL,
                        envelopeJson TEXT NOT NULL,
                        status TEXT NOT NULL,
                        PRIMARY KEY(missionId, sourceEventId),
                        FOREIGN KEY(missionId) REFERENCES missions(missionId) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_pending_cloud_envelopes_missionId_cloudSeq ON pending_cloud_envelopes(missionId, cloudSeq)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS restored_missions (
                        missionId TEXT NOT NULL PRIMARY KEY,
                        creatorKeyId TEXT NOT NULL,
                        creatorPubSpki TEXT NOT NULL,
                        createdAtEpochS INTEGER NOT NULL,
                        expiresAtEpochS INTEGER NOT NULL,
                        cloudHeadHash TEXT,
                        cloudGeneration INTEGER NOT NULL,
                        cloudEventCount INTEGER NOT NULL,
                        isCompleteChain INTEGER NOT NULL,
                        restoredAtEpochS INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS restored_revisions (
                        missionId TEXT NOT NULL,
                        cloudSeq INTEGER NOT NULL,
                        sourceEventId TEXT NOT NULL,
                        sourceHash TEXT NOT NULL,
                        cloudDigest TEXT NOT NULL,
                        envelopeJson TEXT NOT NULL,
                        parentIdsCsv TEXT NOT NULL,
                        revision INTEGER NOT NULL,
                        createdAtEpochS INTEGER NOT NULL,
                        PRIMARY KEY(missionId, cloudSeq),
                        FOREIGN KEY(missionId) REFERENCES restored_missions(missionId) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_restored_revisions_missionId ON restored_revisions(missionId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS restore_staging (
                        missionId TEXT NOT NULL PRIMARY KEY,
                        creatorPubSpki TEXT NOT NULL,
                        expiresAtEpochS INTEGER NOT NULL,
                        nextCursor TEXT,
                        expectedSeq INTEGER NOT NULL,
                        expectedPrevHash TEXT,
                        expectedGeneration INTEGER NOT NULL,
                        expectedEventCount INTEGER NOT NULL,
                        expectedHeadHash TEXT,
                        totalBytesFetched INTEGER NOT NULL,
                        pagesFetched INTEGER NOT NULL,
                        stagedItemsJson TEXT NOT NULL,
                        updatedAtEpochS INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "lastpulse_mission.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
        }
    }
}
