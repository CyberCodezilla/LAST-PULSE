package com.cybercodezilla.lastpulse.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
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
        PeerReceiptEntity::class,
        OutboxEntity::class,
        CloudReceiptEntity::class,
        RoleHintEntity::class,
        SettingsEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(EnumConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun identityDao(): IdentityDao
    abstract fun settingsDao(): SettingsDao
    abstract fun missionDao(): MissionDao
    abstract fun rosterDao(): RosterDao
    abstract fun eventDao(): EventDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun outboxDao(): OutboxDao
    abstract fun roleHintDao(): RoleHintDao
    abstract fun missionTxDao(): MissionTxDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "lastpulse_mission.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
