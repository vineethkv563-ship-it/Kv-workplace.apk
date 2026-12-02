package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Locale
import java.util.UUID

object SyncState {
    const val PENDING = "PENDING"
    const val SYNCED = "SYNCED"
}

object UserRole {
    const val EMPLOYEE = "EMPLOYEE"
    const val SUPERVISOR = "SUPERVISOR"
    const val ADMIN = "ADMIN"
}

object StaffGender {
    const val MALE = "MALE"
    const val FEMALE = "FEMALE"
    const val ALL = "ALL"

    fun normalize(raw: String?): String {
        val cleaned = raw?.trim()?.uppercase(Locale.US).orEmpty()
        return when {
            cleaned == FEMALE || cleaned == "F" || cleaned.contains("FEMALE") || cleaned.contains("LADIES") || cleaned.contains("WOMAN") -> FEMALE
            cleaned == ALL || cleaned.contains("ALL") || cleaned.contains("ANY") -> ALL
            else -> MALE
        }
    }

    fun staffGroupLabel(gender: String): String =
        if (normalize(gender) == FEMALE) "Ladies Staff" else "Gents Staff"

    fun supervisorGroupLabel(gender: String): String =
        if (normalize(gender) == FEMALE) "Ladies Supervisor" else "Gents Supervisor"
}

object ShiftContactType {
    const val SHIFT_MOBILE = "SHIFT_MOBILE"
    const val SUPERVISOR = "SUPERVISOR"
}

object ShiftStatus {
    const val ACTIVE = "ACTIVE"
    const val ON_BREAK = "ON_BREAK"
    const val COMPLETED = "COMPLETED"
}

object SupervisorShiftSlot {
    const val PRESENT_SHIFT = "PRESENT_SHIFT"
    const val STAFF_SHIFT = "STAFF_SHIFT"
    const val NEXT_SHIFT = "NEXT_SHIFT"
}

object WorkAppKey {
    const val CALL = "CALL"
    const val MESSAGES = "MESSAGES"
    const val CAMERA = "CAMERA"
    const val GALLERY = "GALLERY"
    const val CONTACTS = "CONTACTS"
    const val EMAIL = "EMAIL"
    const val CALCULATOR = "CALCULATOR"
    const val BROWSER = "BROWSER"
    const val CALENDAR = "CALENDAR"
}

object WorkAppCategory {
    const val COMMUNICATION = "Communication"
    const val MEDIA_CAPTURE = "Media & Capture"
    const val PRODUCTIVITY = "Productivity"
    const val CORPORATE = "Corporate Apps"
    val all = listOf(COMMUNICATION, MEDIA_CAPTURE, PRODUCTIVITY, CORPORATE)
}

@Entity(
    tableName = "employees",
    indices = [Index(value = ["employeeCode"], unique = true)]
)
data class EmployeeEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeCode: String,
    val fullName: String,
    val department: String,
    val designation: String,
    val shiftName: String,
    val shiftStartHour: Int,
    val shiftStartMinute: Int,
    val shiftEndHour: Int,
    val shiftEndMinute: Int,
    val passwordHash: String,
    val role: String = UserRole.EMPLOYEE,
    val isActive: Boolean = true,
    val workProfileRequired: Boolean = true,
    val syncStatus: String = SyncState.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    // Official HR Master Profile Fields (Strictly Admin-Managed, Read-Only for Employees)
    val photoPath: String? = null,
    val companyId: String = "comp-carelon",
    val companyName: String = "Carelon",
    val workLocation: String = "Tower A (HQ) • Central Operations Campus",
    val contactNumber: String = "+1 555-019-2000",
    val officialEmail: String = "",
    val dateOfJoining: String = "2024-03-15",
    val reportingSupervisor: String = "Rajesh Verma (SUP-101)",
    // Gender, Master Staff Sheet, Floor Directory & Role-Based Permissions
    val gender: String = StaffGender.MALE,
    val buildingName: String = "Tower A (HQ)",
    val assignedFloorName: String = "1st Floor",
    val assignedAreaName: String = "Main Wing",
    val assignedSupervisorCode: String = "SUP-101",
    val assignedSupervisorPhone: String = "+91 9876540101",
    val authorizedLocationsCsv: String = "",
    val canAccessDutyPhotos: Boolean = false,
    // First-Time Login, Password Lifecycle, Lockout & Super Admin Controls
    val mustChangePassword: Boolean = false,
    val initialPasswordActive: Boolean = false,
    val isSuperAdmin: Boolean = false,
    val failedLoginAttempts: Int = 0,
    val lockedUntilMillis: Long = 0L,
    val employeeCategory: String = "Permanent",
    val passwordUpdatedAt: Long = 0L,
    val lastLoginAt: Long = 0L,
    val adminPermissionsCsv: String = "ALL",
    val assignedSiteName: String = ""
) {
    // Convenience aliases for unified UI access (non-persisted getters)
    val building: String get() = buildingName
    val assignedFloor: String get() = assignedFloorName
    val assignedWorkArea: String get() = assignedAreaName
    val authorizedBuildings: String get() = authorizedLocationsCsv

    fun resolvedOfficialEmail(): String =
        officialEmail.ifBlank { "${employeeCode.lowercase().replace("-", "")}@kvworkplace.com" }

    fun normalizedCompanyKey(): String = companyName.trim().lowercase(Locale.US)

    fun authorizedBuildingList(): List<String> =
        authorizedLocationsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
}

@Entity(
    tableName = "supervisor_deployments",
    indices = [Index(value = ["shiftType"])]
)
data class SupervisorDeploymentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val fullName: String,
    val roleTitle: String,
    val department: String,
    val phoneNumber: String,
    val shiftType: String = SupervisorShiftSlot.PRESENT_SHIFT,
    val shiftWindow: String,
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val contactType: String = ShiftContactType.SUPERVISOR,
    val supervisorGender: String = StaffGender.MALE,
    val shiftName: String = "Morning Shift",
    val companyId: String = "comp-carelon",
    val priorityOrder: Int = 1,
    val operationalPurpose: String = "Primary Shift Operations"
)

@Entity(
    tableName = "allowed_work_apps",
    indices = [Index(value = ["appKey"], unique = true)]
)
data class AllowedAppEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val appKey: String,
    val displayName: String,
    val description: String,
    val category: String = WorkAppCategory.PRODUCTIVITY,
    val packageName: String = "",
    val workingHoursOnly: Boolean = true,
    val isEnabled: Boolean = true,
    val isCustom: Boolean = false,
    val sortOrder: Int = 0
)

data class ShiftLockEvaluation(
    val canLogout: Boolean,
    val remainingMillis: Long,
    val trustedElapsedMillis: Long,
    val requiredDurationMillis: Long,
    val clockTamperingDetected: Boolean,
    val wallClockSkewMillis: Long
)

@Entity(
    tableName = "attendance_sessions",
    indices = [Index(value = ["employeeId", "dateKey"]), Index(value = ["syncStatus"])]
)
data class AttendanceSessionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val companyId: String = "",
    val employeeCode: String,
    val employeeName: String,
    val dateKey: String,
    val clockInAt: Long,
    val clockOutAt: Long? = null,
    val breakMinutes: Int = 0,
    val breakStartedAt: Long? = null,
    val status: String = ShiftStatus.ACTIVE,
    val clockInLat: Double? = null,
    val clockInLng: Double? = null,
    val clockInDistanceMeters: Double? = null,
    val withinGeofence: Boolean = false,
    val siteName: String = "KV Workplace HQ",
    val isLate: Boolean = false,
    val notes: String = "",
    val assignedFloorName: String = "",
    val assignedAreaName: String = "",
    val serverClockInAt: Long = clockInAt,
    val nineHourUnlockAt: Long = clockInAt + 9L * 3_600_000L,
    val emergencyUnlocked: Boolean = false,
    val emergencyUnlockReason: String = "",
    val clockInElapsedRealtimeMs: Long = 0L,
    val accumulatedDutyMsBeforeReboot: Long = 0L,
    val configuredShiftDurationMinutes: Int = 540,
    val remoteUnlockIssuedBy: String = "",
    val remoteUnlockAt: Long? = null,
    val syncStatus: String = SyncState.PENDING
) {
    /**
     * Evaluates shift lock status using both wall clock and monotonic elapsedRealtime
     * to prevent offline system date/time tampering from unlocking the device early.
     */
    fun evaluateShiftLock(
        wallNowMillis: Long,
        currentElapsedRealtimeMs: Long? = null,
        blockClockTampering: Boolean = true
    ): ShiftLockEvaluation {
        val requiredDurationMs = (nineHourUnlockAt - serverClockInAt)
            .takeIf { it > 0L }
            ?: (configuredShiftDurationMinutes.coerceIn(30, 24 * 60) * 60_000L)

        if (emergencyUnlocked) {
            val rawElapsed = (wallNowMillis - serverClockInAt).coerceAtLeast(0L)
            return ShiftLockEvaluation(
                canLogout = true,
                remainingMillis = 0L,
                trustedElapsedMillis = rawElapsed,
                requiredDurationMillis = requiredDurationMs,
                clockTamperingDetected = false,
                wallClockSkewMillis = 0L
            )
        }

        val wallElapsed = (wallNowMillis - serverClockInAt).coerceAtLeast(0L)
        if (!blockClockTampering || clockInElapsedRealtimeMs <= 0L || currentElapsedRealtimeMs == null) {
            val remaining = (requiredDurationMs - wallElapsed).coerceAtLeast(0L)
            return ShiftLockEvaluation(
                canLogout = remaining == 0L,
                remainingMillis = remaining,
                trustedElapsedMillis = wallElapsed,
                requiredDurationMillis = requiredDurationMs,
                clockTamperingDetected = false,
                wallClockSkewMillis = 0L
            )
        }

        val monotonicSinceBootOrStart = if (currentElapsedRealtimeMs >= clockInElapsedRealtimeMs) {
            accumulatedDutyMsBeforeReboot + (currentElapsedRealtimeMs - clockInElapsedRealtimeMs)
        } else {
            // Device rebooted: elapsedRealtime restarted at 0
            accumulatedDutyMsBeforeReboot + currentElapsedRealtimeMs
        }.coerceAtLeast(0L)

        // Detect forward clock jump (> 5 minutes ahead of monotonic uptime)
        val skewMs = wallElapsed - monotonicSinceBootOrStart
        val tampered = skewMs > 5L * 60_000L
        val trustedElapsed = if (tampered) monotonicSinceBootOrStart else minOf(wallElapsed, monotonicSinceBootOrStart + 60_000L)
        val remaining = (requiredDurationMs - trustedElapsed).coerceAtLeast(0L)

        return ShiftLockEvaluation(
            canLogout = remaining == 0L && !tampered,
            remainingMillis = remaining,
            trustedElapsedMillis = trustedElapsed,
            requiredDurationMillis = requiredDurationMs,
            clockTamperingDetected = tampered,
            wallClockSkewMillis = skewMs.coerceAtLeast(0L)
        )
    }

    fun canNormalShiftLogout(
        serverNowMillis: Long,
        currentElapsedRealtimeMs: Long? = null,
        blockClockTampering: Boolean = true
    ): Boolean = evaluateShiftLock(serverNowMillis, currentElapsedRealtimeMs, blockClockTampering).canLogout

    fun remainingShiftLockMillis(
        serverNowMillis: Long,
        currentElapsedRealtimeMs: Long? = null,
        blockClockTampering: Boolean = true
    ): Long = evaluateShiftLock(serverNowMillis, currentElapsedRealtimeMs, blockClockTampering).remainingMillis
}

@Entity(
    tableName = "location_pings",
    indices = [Index(value = ["employeeId", "recordedAt"]), Index(value = ["syncStatus"])]
)
data class LocationPingEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val companyId: String = "",
    val employeeCode: String,
    val sessionId: String? = null,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val distanceToSiteMeters: Double,
    val withinGeofence: Boolean,
    val siteName: String,
    val provider: String,
    val recordedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncState.PENDING
)

@Entity(
    tableName = "call_duration_logs",
    indices = [Index(value = ["employeeId", "startedAt"]), Index(value = ["syncStatus"])]
)
data class CallDurationEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val companyId: String = "",
    val employeeCode: String,
    val sessionId: String? = null,
    val direction: String, // OUTBOUND, INBOUND
    val category: String, // SUPERVISOR, CLIENT, DISPATCH, INTERNAL, SUPPORT
    val durationSeconds: Long,
    val source: String, // NATIVE_TELEPHONY, WORK_DIALER
    val startedAt: Long,
    val endedAt: Long,
    val privacyMasked: Boolean = true,
    val syncStatus: String = SyncState.PENDING
)

@Entity(tableName = "geofence_sites")
data class GeofenceSiteEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double,
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val companyId: String = "comp-carelon",
    val maxAccuracyMeters: Float = 120f,
    val blockMockLocations: Boolean = true,
    val enforceOnShiftLogin: Boolean = true
)

@Entity(
    tableName = "managed_devices",
    indices = [Index(value = ["employeeId"], unique = true)]
)
data class ManagedDeviceEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val companyId: String = "",
    val employeeCode: String,
    val deviceModel: String,
    val manufacturer: String,
    val androidVersion: String,
    val securityPatch: String,
    val isWorkProfile: Boolean,
    val isScreenLockSecured: Boolean,
    val isEncrypted: Boolean,
    val consentAcceptedAt: Long?,
    val lastSeenAt: Long = System.currentTimeMillis(),
    val complianceStatus: String,
    val syncStatus: String = SyncState.PENDING
)

@Entity(
    tableName = "security_audit_logs",
    indices = [Index(value = ["createdAt"])]
)
data class SecurityAuditEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val actorCode: String,
    val action: String,
    val detail: String,
    val severity: String = "INFO",
    val createdAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncState.PENDING
)
