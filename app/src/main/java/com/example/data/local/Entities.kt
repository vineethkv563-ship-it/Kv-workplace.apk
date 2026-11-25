package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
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
    val companyName: String = "KV Workplace Enterprise Pvt. Ltd.",
    val workLocation: String = "Tower A (HQ) • Central Operations Campus",
    val contactNumber: String = "+1 555-019-2000",
    val officialEmail: String = "",
    val dateOfJoining: String = "2024-03-15",
    val reportingSupervisor: String = "Rajesh Verma (SUP-101)"
) {
    fun resolvedOfficialEmail(): String =
        officialEmail.ifBlank { "${employeeCode.lowercase().replace("-", "")}@kvworkplace.com" }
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
    val updatedAt: Long = System.currentTimeMillis()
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

@Entity(
    tableName = "attendance_sessions",
    indices = [Index(value = ["employeeId", "dateKey"]), Index(value = ["syncStatus"])]
)
data class AttendanceSessionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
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
    val syncStatus: String = SyncState.PENDING
)

@Entity(
    tableName = "location_pings",
    indices = [Index(value = ["employeeId", "recordedAt"]), Index(value = ["syncStatus"])]
)
data class LocationPingEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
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
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "managed_devices",
    indices = [Index(value = ["employeeId"], unique = true)]
)
data class ManagedDeviceEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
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
