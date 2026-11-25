package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        EmployeeEntity::class,
        SupervisorDeploymentEntity::class,
        AllowedAppEntity::class,
        AttendanceSessionEntity::class,
        LocationPingEntity::class,
        CallDurationEntity::class,
        GeofenceSiteEntity::class,
        ManagedDeviceEntity::class,
        SecurityAuditEntity::class,
        HousekeepingZoneEntity::class,
        FloorAssignmentEntity::class,
        QrScanLogEntity::class,
        CleaningComplaintEntity::class,
        FamilyEmergencyContactEntity::class,
        ProfileChangeHistoryEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class OfficeOsDatabase : RoomDatabase() {
    abstract fun officeOsDao(): OfficeOsDao
    abstract fun housekeepingDao(): HousekeepingDao
    abstract fun profileDao(): ProfileDao

    companion object {
        @Volatile
        private var INSTANCE: OfficeOsDatabase? = null

        fun getInstance(context: Context): OfficeOsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OfficeOsDatabase::class.java,
                    "kv_workplace_enterprise.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
