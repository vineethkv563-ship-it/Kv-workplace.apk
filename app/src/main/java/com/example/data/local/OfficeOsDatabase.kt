package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
        ProfileChangeHistoryEntity::class,
        // Existing Master Operations & Portal Entities
        OtpChallengeEntity::class,
        DynamicFloorEntity::class,
        DynamicAreaEntity::class,
        DynamicLocationEntity::class,
        ComplaintCategoryEntity::class,
        EmergencyShiftUnlockEntity::class,
        ComplaintHistoryEntity::class,
        MovementSettingsEntity::class,
        MovementAlertEntity::class,
        AppNotificationEntity::class,
        AppUpdateReleaseEntity::class,
        StaffImportHistoryEntity::class,
        DailyShiftRosterEntity::class,
        FeedbackRequestEntity::class,
        // Duty Mode, Festival Mode & Duty Hours Restriction Policy Entities
        WorkplaceModeConfigEntity::class,
        DutyPhotoEntity::class,
        DutyRestrictionPolicyEntity::class,
        // Enterprise Portals: Dynamic Org, Shift Configs, Password Lifecycle, Weekly Roster, AI Chat & Reset History
        CompanyEntity::class,
        BuildingEntity::class,
        OrgFloorEntity::class,
        MasterOptionEntity::class,
        ShiftConfigEntity::class,
        PasswordResetRequestEntity::class,
        PasswordAuditEntity::class,
        WeeklyRosterEntity::class,
        WeeklyRosterEntryEntity::class,
        RosterImportHistoryEntity::class,
        EmployeeTransferHistoryEntity::class,
        AdminChatMessageEntity::class,
        DataResetHistoryEntity::class,
        CompanyDeviceAssociationEntity::class,
        // Application-Wise Battery Consumption Monitoring & Supervisor Alerts
        BatteryUsageRecordEntity::class,
        BatteryAlertEntity::class,
        BatteryMonitorPolicyEntity::class,
        // Centralized Supervisor Shift Reporting & Field-Level Activity Audits
        SupervisorShiftReportEntity::class,
        FieldActivityAuditEntity::class,
        // Overdue Shift Monitoring & Supervisor History (Staff Not Logged Out After Shift)
        OverdueShiftRecordEntity::class
    ],
    version = 12,
    exportSchema = false
)
abstract class OfficeOsDatabase : RoomDatabase() {
    abstract fun officeOsDao(): OfficeOsDao
    abstract fun housekeepingDao(): HousekeepingDao
    abstract fun profileDao(): ProfileDao
    abstract fun masterOpsDao(): MasterOpsDao
    abstract fun workplaceModeDao(): WorkplaceModeDao
    abstract fun enterprisePortalDao(): EnterprisePortalDao
    abstract fun batteryMonitoringDao(): BatteryMonitoringDao

    companion object {
        @Volatile
        private var INSTANCE: OfficeOsDatabase? = null

        private fun addColumnIfMissing(
            db: SupportSQLiteDatabase,
            table: String,
            column: String,
            definition: String
        ) {
            var exists = false
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIndex >= 0 && cursor.getString(nameIndex).equals(column, ignoreCase = true)) {
                        exists = true
                        break
                    }
                }
            }
            if (!exists) {
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
            }
        }

        /**
         * Strictly non-destructive schema upgrade from version 8 -> 9.
         * Preserves ALL existing Admin / Super Admin credentials, company records,
         * staff records, rosters, complaints, and audit logs.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Additive columns on employees (never modifies existing rows/passwords)
                addColumnIfMissing(db, "employees", "lastLoginAt", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "employees", "adminPermissionsCsv", "TEXT NOT NULL DEFAULT 'ALL'")

                // 2. Additive columns on companies (default 5 Admin accounts per company)
                addColumnIfMissing(db, "companies", "maxAdminAccounts", "INTEGER NOT NULL DEFAULT 5")
                addColumnIfMissing(db, "companies", "subscriptionPlan", "TEXT NOT NULL DEFAULT 'ENTERPRISE'")
                addColumnIfMissing(db, "companies", "subscriptionStatus", "TEXT NOT NULL DEFAULT 'ACTIVE'")

                // 3. Additive monotonic shift-lock columns on attendance_sessions
                addColumnIfMissing(db, "attendance_sessions", "clockInElapsedRealtimeMs", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "attendance_sessions", "accumulatedDutyMsBeforeReboot", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "attendance_sessions", "configuredShiftDurationMinutes", "INTEGER NOT NULL DEFAULT 540")
                addColumnIfMissing(db, "attendance_sessions", "remoteUnlockIssuedBy", "TEXT")
                addColumnIfMissing(db, "attendance_sessions", "remoteUnlockAt", "INTEGER")

                // 4. Duty Restriction Policy table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `duty_restriction_policy` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `restrictionsEnabled` INTEGER NOT NULL DEFAULT 1,
                        `shiftDurationMinutes` INTEGER NOT NULL DEFAULT 540,
                        `releaseOnFestivalMode` INTEGER NOT NULL DEFAULT 1,
                        `allowMobileDataToggle` INTEGER NOT NULL DEFAULT 1,
                        `allowBluetoothToggle` INTEGER NOT NULL DEFAULT 1,
                        `allowAirplaneModeControl` INTEGER NOT NULL DEFAULT 1,
                        `allowSoundModeControl` INTEGER NOT NULL DEFAULT 1,
                        `allowVolumeControl` INTEGER NOT NULL DEFAULT 1,
                        `blockNotificationShade` INTEGER NOT NULL DEFAULT 1,
                        `blockSettingsApp` INTEGER NOT NULL DEFAULT 1,
                        `blockRecentApps` INTEGER NOT NULL DEFAULT 1,
                        `blockSplitScreen` INTEGER NOT NULL DEFAULT 1,
                        `blockUninstall` INTEGER NOT NULL DEFAULT 1,
                        `enforceNetworkTimeSync` INTEGER NOT NULL DEFAULT 1,
                        `updatedByAdminCode` TEXT NOT NULL DEFAULT 'SYSTEM',
                        `updatedByAdminName` TEXT NOT NULL DEFAULT 'KV Workplace Default Policy',
                        `updatedAt` INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )

                // 5. Battery usage records table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `battery_usage_records` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `companyId` TEXT NOT NULL,
                        `companyName` TEXT NOT NULL,
                        `employeeId` TEXT NOT NULL,
                        `employeeCode` TEXT NOT NULL,
                        `employeeName` TEXT NOT NULL,
                        `siteName` TEXT NOT NULL DEFAULT '',
                        `buildingName` TEXT NOT NULL DEFAULT '',
                        `floorName` TEXT NOT NULL DEFAULT '',
                        `dateKey` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `appCategory` TEXT NOT NULL DEFAULT 'Other Installed App',
                        `isUnauthorizedApp` INTEGER NOT NULL DEFAULT 0,
                        `batteryPercent` REAL,
                        `estimatedMah` REAL,
                        `attributionStatus` TEXT NOT NULL DEFAULT 'DATA_UNAVAILABLE',
                        `foregroundMinutes` INTEGER NOT NULL DEFAULT 0,
                        `backgroundMinutes` INTEGER NOT NULL DEFAULT 0,
                        `deviceBatteryStartPct` INTEGER NOT NULL DEFAULT -1,
                        `deviceBatteryEndPct` INTEGER NOT NULL DEFAULT -1,
                        `monitoringStartAt` INTEGER NOT NULL,
                        `monitoringEndAt` INTEGER NOT NULL,
                        `deviceModel` TEXT NOT NULL DEFAULT '',
                        `androidVersion` TEXT NOT NULL DEFAULT '',
                        `enforcementCapability` TEXT NOT NULL DEFAULT 'PERSONAL_BYOD',
                        `recordedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_battery_usage_records_companyId` ON `battery_usage_records` (`companyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_battery_usage_records_employeeId` ON `battery_usage_records` (`employeeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_battery_usage_records_dateKey` ON `battery_usage_records` (`dateKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_battery_usage_records_packageName` ON `battery_usage_records` (`packageName`)")

                // 6. Battery alerts table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `battery_alerts` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `companyId` TEXT NOT NULL,
                        `companyName` TEXT NOT NULL,
                        `employeeId` TEXT NOT NULL,
                        `employeeCode` TEXT NOT NULL,
                        `employeeName` TEXT NOT NULL,
                        `supervisorCode` TEXT NOT NULL DEFAULT '',
                        `supervisorName` TEXT NOT NULL DEFAULT '',
                        `buildingName` TEXT NOT NULL DEFAULT '',
                        `floorName` TEXT NOT NULL DEFAULT '',
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `batteryPercent` REAL,
                        `estimatedMah` REAL,
                        `attributionStatus` TEXT NOT NULL DEFAULT 'DATA_UNAVAILABLE',
                        `foregroundMinutes` INTEGER NOT NULL DEFAULT 0,
                        `monitoringDurationMinutes` INTEGER NOT NULL DEFAULT 0,
                        `thresholdPercent` REAL NOT NULL DEFAULT 10.0,
                        `status` TEXT NOT NULL DEFAULT 'ACTIVE',
                        `message` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `acknowledgedBy` TEXT,
                        `acknowledgedAt` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_battery_alerts_companyId` ON `battery_alerts` (`companyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_battery_alerts_employeeId` ON `battery_alerts` (`employeeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_battery_alerts_supervisorCode` ON `battery_alerts` (`supervisorCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_battery_alerts_status` ON `battery_alerts` (`status`)")

                // 7. Battery monitor policy table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `battery_monitor_policy` (
                        `companyId` TEXT NOT NULL PRIMARY KEY,
                        `enabled` INTEGER NOT NULL DEFAULT 1,
                        `unauthorizedBatteryPercentThreshold` REAL NOT NULL DEFAULT 10.0,
                        `unauthorizedForegroundMinutesThreshold` INTEGER NOT NULL DEFAULT 20,
                        `notifySupervisorOnExcessiveUsage` INTEGER NOT NULL DEFAULT 1,
                        `dutyHoursOnly` INTEGER NOT NULL DEFAULT 1,
                        `monitoredPackagesCsv` TEXT NOT NULL DEFAULT '',
                        `updatedByCode` TEXT NOT NULL DEFAULT 'SYSTEM',
                        `updatedAt` INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Strictly non-destructive schema upgrade from version 9 -> 10.
         * Adds company-scoped floor/zone/wing types, multi-Shift-Mobile ordering,
         * company campus geofence validation fields, Supervisor Shift Reporting,
         * and Field-Level Activity Audits without altering any existing user/company records.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "supervisor_deployments", "companyId", "TEXT NOT NULL DEFAULT 'comp-carelon'")
                addColumnIfMissing(db, "supervisor_deployments", "priorityOrder", "INTEGER NOT NULL DEFAULT 1")
                addColumnIfMissing(db, "supervisor_deployments", "operationalPurpose", "TEXT NOT NULL DEFAULT 'Primary Shift Operations'")

                addColumnIfMissing(db, "geofence_sites", "companyId", "TEXT NOT NULL DEFAULT 'comp-carelon'")
                addColumnIfMissing(db, "geofence_sites", "maxAccuracyMeters", "REAL NOT NULL DEFAULT 120.0")
                addColumnIfMissing(db, "geofence_sites", "blockMockLocations", "INTEGER NOT NULL DEFAULT 1")
                addColumnIfMissing(db, "geofence_sites", "enforceOnShiftLogin", "INTEGER NOT NULL DEFAULT 1")

                addColumnIfMissing(db, "dynamic_floors", "companyId", "TEXT NOT NULL DEFAULT 'comp-carelon'")
                addColumnIfMissing(db, "dynamic_areas", "companyId", "TEXT NOT NULL DEFAULT 'comp-carelon'")
                addColumnIfMissing(db, "dynamic_areas", "areaType", "TEXT NOT NULL DEFAULT 'OPERATIONAL_AREA'")
                addColumnIfMissing(db, "dynamic_areas", "genderScope", "TEXT NOT NULL DEFAULT 'ALL'")
                addColumnIfMissing(db, "dynamic_locations", "companyId", "TEXT NOT NULL DEFAULT 'comp-carelon'")
                addColumnIfMissing(db, "dynamic_locations", "genderScope", "TEXT NOT NULL DEFAULT 'ALL'")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `supervisor_shift_reports` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `companyId` TEXT NOT NULL,
                        `companyName` TEXT NOT NULL,
                        `supervisorId` TEXT NOT NULL,
                        `supervisorCode` TEXT NOT NULL,
                        `supervisorName` TEXT NOT NULL,
                        `designation` TEXT NOT NULL,
                        `gender` TEXT NOT NULL DEFAULT 'MALE',
                        `mobileNumber` TEXT NOT NULL,
                        `scheduledShiftName` TEXT NOT NULL DEFAULT '',
                        `reportedShiftName` TEXT NOT NULL,
                        `rosterDate` TEXT NOT NULL,
                        `reportedAt` INTEGER,
                        `completedAt` INTEGER,
                        `status` TEXT NOT NULL DEFAULT 'NOT_REPORTED',
                        `isConfirmedScheduled` INTEGER NOT NULL DEFAULT 0,
                        `notes` TEXT NOT NULL DEFAULT '',
                        `updatedByCode` TEXT NOT NULL DEFAULT '',
                        `updatedAt` INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_supervisor_shift_reports_companyId_rosterDate` ON `supervisor_shift_reports` (`companyId`, `rosterDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_supervisor_shift_reports_supervisorId_rosterDate_status` ON `supervisor_shift_reports` (`supervisorId`, `rosterDate`, `status`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `field_activity_audits` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `companyId` TEXT NOT NULL,
                        `companyName` TEXT NOT NULL,
                        `actorId` TEXT NOT NULL,
                        `actorCode` TEXT NOT NULL,
                        `actorName` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `recordKey` TEXT NOT NULL,
                        `fieldName` TEXT NOT NULL,
                        `previousValue` TEXT NOT NULL,
                        `newValue` TEXT NOT NULL,
                        `actionPerformed` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_field_activity_audits_companyId_createdAt` ON `field_activity_audits` (`companyId`, `createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_field_activity_audits_recordKey` ON `field_activity_audits` (`recordKey`)")
            }
        }

        /**
         * Strictly non-destructive schema upgrade from version 10 -> 11.
         * Adds site-scoped Admin/Supervisor assignment (`assignedSiteName`) and
         * company-isolated Festival Theme columns on `workplace_mode_config`
         * without altering any existing user, company, or operational records.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "employees", "assignedSiteName", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "workplace_mode_config", "companyId", "TEXT NOT NULL DEFAULT 'default'")
                addColumnIfMissing(db, "workplace_mode_config", "companyName", "TEXT NOT NULL DEFAULT 'Default'")
                addColumnIfMissing(db, "workplace_mode_config", "festivalThemeKey", "TEXT NOT NULL DEFAULT 'DEFAULT'")
            }
        }

        /**
         * Strictly non-destructive schema upgrade from version 11 -> 12.
         * Adds `overdue_shift_records` table for Supervisor Portal "Staff Not Logged Out After Shift"
         * live monitoring and historical compliance records.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `overdue_shift_records` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `attendanceSessionId` TEXT NOT NULL,
                        `companyId` TEXT NOT NULL,
                        `companyName` TEXT NOT NULL,
                        `employeeId` TEXT NOT NULL,
                        `employeeCode` TEXT NOT NULL,
                        `employeeName` TEXT NOT NULL,
                        `designation` TEXT NOT NULL,
                        `assignedShiftName` TEXT NOT NULL,
                        `scheduledShiftEndAt` INTEGER NOT NULL,
                        `detectedAt` INTEGER NOT NULL,
                        `resolvedAt` INTEGER,
                        `overdueDurationMs` INTEGER NOT NULL DEFAULT 0,
                        `sessionStatus` TEXT NOT NULL DEFAULT 'OVERDUE_ACTIVE',
                        `resolutionNotes` TEXT NOT NULL DEFAULT '',
                        `buildingName` TEXT NOT NULL DEFAULT '',
                        `assignedFloorName` TEXT NOT NULL DEFAULT '',
                        `contactNumber` TEXT NOT NULL DEFAULT '',
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_overdue_shift_records_companyId` ON `overdue_shift_records` (`companyId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_overdue_shift_records_attendanceSessionId` ON `overdue_shift_records` (`attendanceSessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_overdue_shift_records_employeeId` ON `overdue_shift_records` (`employeeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_overdue_shift_records_sessionStatus` ON `overdue_shift_records` (`sessionStatus`)")
            }
        }

        fun getInstance(context: Context): OfficeOsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OfficeOsDatabase::class.java,
                    "kv_workplace_enterprise.db"
                )
                    .addMigrations(MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
