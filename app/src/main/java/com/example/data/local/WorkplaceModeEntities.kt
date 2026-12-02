package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object WorkplaceMode {
    const val DUTY = "DUTY"
    const val FESTIVAL = "FESTIVAL"
}

object DutyPhotoCategory {
    val all = listOf(
        "Floor Inspection",
        "Work Area Readiness",
        "Maintenance Proof",
        "Safety & Compliance",
        "Equipment Check",
        "Housekeeping Verification"
    )
}

/**
 * Single-source-of-truth Admin-controlled workplace mode configuration.
 * Only one mode (DUTY or FESTIVAL) is active at any time.
 * Synchronizes reactively across Admin, Supervisor, and Staff portals.
 */
@Entity(tableName = "workplace_mode_config")
data class WorkplaceModeConfigEntity(
    @PrimaryKey val id: String = "default",
    val activeMode: String = WorkplaceMode.DUTY,
    val supervisorDutyPhotoAccess: Boolean = false,
    val festivalEventTitle: String = "",
    val updatedByCode: String = "admin",
    val updatedByName: String = "KV Workplace Administrator",
    val updatedAt: Long = System.currentTimeMillis(),
    val companyId: String = "default",
    val companyName: String = "Default",
    val festivalThemeKey: String = "DEFAULT"
) {
    val isDutyMode: Boolean get() = activeMode == WorkplaceMode.DUTY
    val isFestivalMode: Boolean get() = activeMode == WorkplaceMode.FESTIVAL

    companion object {
        fun companyRowId(companyId: String): String {
            val clean = companyId.trim()
            return if (clean.isBlank() || clean.equals("default", ignoreCase = true)) {
                "default"
            } else {
                "company:${clean.lowercase(java.util.Locale.US)}"
            }
        }
    }
}

/**
 * Official work-related photographs captured strictly during DUTY MODE.
 * Stored in the isolated app-private `duty_photos/` folder and accessible only to
 * authorized Admins and Admin-permitted Supervisors.
 * Festival Mode photos are NEVER stored in this table or folder.
 */
@Entity(
    tableName = "duty_photos",
    indices = [
        Index(value = ["companyName", "dateKey"]),
        Index(value = ["employeeId", "capturedAt"]),
        Index(value = ["siteName", "floorName"])
    ]
)
data class DutyPhotoEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyName: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val dateKey: String,
    val siteName: String,
    val building: String,
    val floorName: String,
    val workArea: String,
    val activityCategory: String,
    val notes: String = "",
    val filePath: String,
    val capturedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncState.PENDING
)

/**
 * Admin-governed Duty Hours Phone Restriction Policy.
 * Controls global restriction enforcement, configurable shift lock duration (default 9 hours = 540 min),
 * Festival Mode release behavior, bypass defenses, and permitted essential phone controls during Duty Mode.
 */
@Entity(tableName = "duty_restriction_policy")
data class DutyRestrictionPolicyEntity(
    @PrimaryKey val id: String = "default",
    val restrictionsEnabled: Boolean = true,
    val shiftDurationMinutes: Int = 540, // Default 9 hours
    val releaseOnFestivalMode: Boolean = true,
    // Permitted Essential Phone Controls during Duty Mode
    val allowMobileDataControl: Boolean = true,
    val allowBluetoothControl: Boolean = true,
    val allowAirplaneModeControl: Boolean = true,
    val allowSoundModeControl: Boolean = true,
    val allowVolumeControl: Boolean = true,
    val allowEmergencyCalls: Boolean = true,
    // Bypass & Escape Prevention Controls
    val blockNotificationShade: Boolean = true,
    val blockSettingsApp: Boolean = true,
    val blockRecentApps: Boolean = true,
    val blockExternalLinks: Boolean = true,
    val blockClockTampering: Boolean = true,
    val updatedByCode: String = "admin",
    val updatedByName: String = "KV Workplace Administrator",
    val updatedAt: Long = System.currentTimeMillis()
) {
    val shiftDurationMillis: Long
        get() = shiftDurationMinutes.coerceIn(30, 24 * 60) * 60_000L

    /**
     * Evaluates whether device restrictions should currently be enforced given the workplace mode
     * and whether the active shift was emergency-unlocked by Admin.
     */
    fun shouldEnforceRestrictions(
        activeWorkplaceMode: String,
        emergencyUnlocked: Boolean
    ): Boolean {
        if (!restrictionsEnabled) return false
        if (emergencyUnlocked) return false
        if (activeWorkplaceMode == WorkplaceMode.FESTIVAL && releaseOnFestivalMode) return false
        return true
    }
}

