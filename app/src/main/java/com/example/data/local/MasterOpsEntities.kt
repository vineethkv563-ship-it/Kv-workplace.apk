package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object OtpPurpose {
    const val LOGIN = "LOGIN"
    const val APP_LOGOUT = "APP_LOGOUT"
    const val FORGOT_PASSWORD = "FORGOT_PASSWORD"
}

object MovementAlertStatus {
    const val MONITORING = "MONITORING"
    const val MOVEMENT_ALERT = "MOVEMENT_ALERT"
    const val ACKNOWLEDGED = "ACKNOWLEDGED"
    const val CHECKED = "CHECKED"
    const val MOVEMENT_RESUMED = "MOVEMENT_RESUMED"
    const val ESCALATED = "ESCALATED"
    const val MONITORING_UNAVAILABLE = "MONITORING_UNAVAILABLE"

    fun displayLabel(status: String): String = when (status) {
        MONITORING -> "Monitoring"
        MOVEMENT_ALERT -> "Movement Alert"
        ACKNOWLEDGED -> "Acknowledged"
        CHECKED -> "Checked"
        MOVEMENT_RESUMED -> "Movement Resumed"
        ESCALATED -> "Escalated"
        MONITORING_UNAVAILABLE -> "Monitoring Unavailable"
        else -> status
    }
}

object MovementDataAvailability {
    const val AVAILABLE = "AVAILABLE"
    const val UNAVAILABLE = "UNAVAILABLE"
    const val BATTERY_RESTRICTED = "BATTERY_RESTRICTED"
}

@Entity(
    tableName = "otp_challenges",
    indices = [Index(value = ["phoneDigits", "purpose", "createdAt"])]
)
data class OtpChallengeEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val employeeCode: String,
    val phoneDigits: String,
    val purpose: String, // LOGIN or APP_LOGOUT
    val otpHash: String,
    val previewCodeForOfflineTesting: String = "",
    val expiresAt: Long,
    val attempts: Int = 0,
    val maxAttempts: Int = 5,
    val used: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

object AreaStructureType {
    const val WORKSTATION_ZONE = "WORKSTATION_ZONE"
    const val PANTRY_WING = "PANTRY_WING"
    const val RESTROOM_WING = "RESTROOM_WING"
    const val OPERATIONAL_AREA = "OPERATIONAL_AREA"

    val all = listOf(WORKSTATION_ZONE, PANTRY_WING, RESTROOM_WING, OPERATIONAL_AREA)

    fun displayLabel(type: String): String = when (type) {
        WORKSTATION_ZONE -> "Workstation Zone"
        PANTRY_WING -> "Pantry Wing"
        RESTROOM_WING -> "Restroom Wing"
        else -> "Operational Area"
    }
}

object RestroomGenderScope {
    const val ALL = "ALL"
    const val MALE = "MALE"
    const val FEMALE = "FEMALE"
    const val INCLUSIVE = "INCLUSIVE"

    val all = listOf(ALL, MALE, FEMALE, INCLUSIVE)
}

object SupervisorDutyReportStatus {
    const val NOT_REPORTED = "NOT_REPORTED"
    const val ON_DUTY = "ON_DUTY"
    const val SHIFT_COMPLETED = "SHIFT_COMPLETED"
    const val ABSENT = "ABSENT"
    const val APPROVED_LEAVE = "APPROVED_LEAVE"

    val all = listOf(NOT_REPORTED, ON_DUTY, SHIFT_COMPLETED, ABSENT, APPROVED_LEAVE)

    fun displayLabel(status: String): String = when (status) {
        NOT_REPORTED -> "Not Reported"
        ON_DUTY -> "On Duty"
        SHIFT_COMPLETED -> "Shift Completed"
        ABSENT -> "Absent"
        APPROVED_LEAVE -> "Approved Leave"
        else -> status
    }
}

@Entity(
    tableName = "dynamic_floors",
    indices = [Index(value = ["name"], unique = true)]
)
data class DynamicFloorEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val companyId: String = "comp-carelon"
)

@Entity(
    tableName = "dynamic_areas",
    indices = [Index(value = ["floorId", "name"], unique = true)]
)
data class DynamicAreaEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val floorId: String,
    val name: String,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val companyId: String = "comp-carelon",
    val areaType: String = AreaStructureType.OPERATIONAL_AREA,
    val genderScope: String = RestroomGenderScope.ALL
)

@Entity(
    tableName = "dynamic_locations",
    indices = [Index(value = ["areaId", "name"], unique = true)]
)
data class DynamicLocationEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val floorId: String,
    val areaId: String,
    val name: String,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val companyId: String = "comp-carelon",
    val genderScope: String = RestroomGenderScope.ALL
)

@Entity(
    tableName = "complaint_categories",
    indices = [Index(value = ["name"], unique = true)]
)
data class ComplaintCategoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val sortOrder: Int = 0,
    val isActive: Boolean = true
)

@Entity(
    tableName = "emergency_shift_unlocks",
    indices = [Index(value = ["shiftId"]), Index(value = ["unlockedAt"])]
)
data class EmergencyShiftUnlockEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val shiftId: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val adminCode: String,
    val reason: String,
    val unlockedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "complaint_history",
    indices = [Index(value = ["complaintId", "createdAt"])]
)
data class ComplaintHistoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val complaintId: String,
    val ticketCode: String,
    val eventType: String,
    val actorId: String,
    val actorCode: String,
    val actorName: String,
    val actorRole: String,
    val details: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "movement_monitoring_settings")
data class MovementSettingsEntity(
    @PrimaryKey val id: String = "default",
    val isEnabled: Boolean = true,
    val inactivityThresholdMinutes: Int = 15,
    val locationToleranceMeters: Float = 15f,
    val monitoringStartHour: Int = 0,
    val monitoringEndHour: Int = 23,
    val disabledFloorsCsv: String = "",
    val disabledStaffCodesCsv: String = "",
    val updatedByCode: String = "SYSTEM",
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun isFloorDisabled(floorName: String): Boolean =
        disabledFloorsCsv.split(",").any { it.trim().equals(floorName.trim(), ignoreCase = true) }

    fun isStaffDisabled(employeeCode: String): Boolean =
        disabledStaffCodesCsv.split(",").any { it.trim().equals(employeeCode.trim(), ignoreCase = true) }
}

@Entity(
    tableName = "movement_alerts",
    indices = [
        Index(value = ["status", "alertCreatedAt"]),
        Index(value = ["shiftId", "lastMovementAt"])
    ]
)
data class MovementAlertEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val alertCode: String,
    val shiftId: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val floorName: String,
    val areaName: String,
    val lastMovementAt: Long,
    val alertCreatedAt: Long = System.currentTimeMillis(),
    val inactivityMinutes: Int = 15,
    val dataAvailability: String = MovementDataAvailability.AVAILABLE,
    val status: String = MovementAlertStatus.MOVEMENT_ALERT,
    val supervisorNotifiedCode: String = "SUP-101",
    val acknowledgedByCode: String? = null,
    val acknowledgedAt: Long? = null,
    val remarks: String = "",
    val escalatedAt: Long? = null,
    val resolvedAt: Long? = null
)

@Entity(
    tableName = "app_notifications",
    indices = [Index(value = ["createdAt"])]
)
data class AppNotificationEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val targetRole: String,
    val targetUserId: String? = null,
    val targetFloor: String? = null,
    val complaintId: String? = null,
    val movementAlertId: String? = null,
    val title: String,
    val message: String,
    val soundEnabled: Boolean = true,
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

object AppUpdateType {
    const val OPTIONAL = "OPTIONAL"
    const val MANDATORY = "MANDATORY"
}

object AppUpdatePublicationStatus {
    const val DRAFT = "DRAFT"
    const val PUBLISHED = "PUBLISHED"
    const val WITHDRAWN = "WITHDRAWN"
}

@Entity(
    tableName = "app_update_releases",
    indices = [Index(value = ["versionName"], unique = true)]
)
data class AppUpdateReleaseEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val versionName: String,
    val versionCode: Int = 1,
    val releaseDate: String,
    val releaseTitle: String,
    val newFeaturesLines: String = "",
    val bugFixesLines: String = "",
    val performanceLines: String = "",
    val securityLines: String = "",
    val updateInstructions: String = "Update via Google Play Store or your organization managed app store.",
    val updateType: String = AppUpdateType.OPTIONAL,
    val minSupportedVersion: String = "1.0.0",
    val distributionChannel: String = "GOOGLE_PLAY",
    val updateUrl: String = "https://play.google.com/store/apps/details?id=com.aistudio.kvworkplace.mrxqzt",
    val publicationStatus: String = AppUpdatePublicationStatus.DRAFT,
    val publishedByCode: String? = null,
    val publishedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun newFeaturesList(): List<String> = parseBulletLines(newFeaturesLines)
    fun bugFixesList(): List<String> = parseBulletLines(bugFixesLines)
    fun performanceList(): List<String> = parseBulletLines(performanceLines)
    fun securityList(): List<String> = parseBulletLines(securityLines)

    private fun parseBulletLines(raw: String): List<String> =
        raw.lines().map { it.trim().removePrefix("-").removePrefix("•").trim() }.filter { it.isNotBlank() }
}

@Entity(
    tableName = "staff_import_history",
    indices = [Index(value = ["importedAt"])]
)
data class StaffImportHistoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyName: String,
    val fileName: String,
    val importedByCode: String,
    val totalRows: Int,
    val createdCount: Int,
    val updatedCount: Int,
    val deactivatedCount: Int,
    val skippedCount: Int,
    val errorCount: Int,
    val errorReportLines: String = "",
    val importedAt: Long = System.currentTimeMillis()
) {
    fun errorList(): List<String> = errorReportLines.lines().map { it.trim() }.filter { it.isNotBlank() }
}

@Entity(
    tableName = "daily_shift_rosters",
    indices = [
        Index(value = ["rosterDate", "employeeId"], unique = true),
        Index(value = ["companyName", "rosterDate"])
    ]
)
data class DailyShiftRosterEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyName: String,
    val rosterDate: String, // yyyy-MM-dd
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val buildingName: String,
    val floorName: String,
    val workArea: String,
    val shiftName: String,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val notes: String = "",
    val updatedByCode: String,
    val updatedByRole: String,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun shiftWindowLabel(): String =
        "%02d:%02d – %02d:%02d".format(startHour, startMinute, endHour, endMinute)
}

object FeedbackStatus {
    const val OPEN = "OPEN"
    const val IN_REVIEW = "IN_REVIEW"
    const val PLANNED = "PLANNED"
    const val IN_PROGRESS = "IN_PROGRESS"
    const val COMPLETED = "COMPLETED"
    const val DECLINED = "DECLINED"

    val all = listOf(OPEN, IN_REVIEW, PLANNED, IN_PROGRESS, COMPLETED, DECLINED)

    fun displayLabel(status: String): String = when (status) {
        OPEN -> "Open"
        IN_REVIEW -> "In Review"
        PLANNED -> "Planned"
        IN_PROGRESS -> "In Progress"
        COMPLETED -> "Completed"
        DECLINED -> "Declined"
        else -> status
    }
}

object FeedbackCategory {
    val all = listOf(
        "Feature Request",
        "UI / Workflow Change",
        "Bug / Issue",
        "Shift / Roster Policy",
        "Excel / Reports",
        "Access & Permissions",
        "Other"
    )
}

object FeedbackPriority {
    const val LOW = "LOW"
    const val MEDIUM = "MEDIUM"
    const val HIGH = "HIGH"
    const val URGENT = "URGENT"
    val all = listOf(LOW, MEDIUM, HIGH, URGENT)
}

@Entity(
    tableName = "feedback_requests",
    indices = [
        Index(value = ["companyName", "createdAt"]),
        Index(value = ["submittedById", "createdAt"])
    ]
)
data class FeedbackRequestEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val ticketCode: String,
    val companyName: String,
    val submittedById: String,
    val submittedByCode: String,
    val submittedByName: String,
    val submittedByRole: String,
    val category: String,
    val priority: String = FeedbackPriority.MEDIUM,
    val title: String,
    val description: String,
    val status: String = FeedbackStatus.OPEN,
    val backendTeamResponse: String = "",
    val updatedByCode: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Dedicated Supervisor Shift Reporting record.
 * Distinguishes scheduled roster from actual reported On-Duty status and prevents duplicate active reports.
 */
@Entity(
    tableName = "supervisor_shift_reports",
    indices = [
        Index(value = ["companyId", "rosterDate"]),
        Index(value = ["supervisorId", "rosterDate", "status"])
    ]
)
data class SupervisorShiftReportEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyId: String,
    val companyName: String,
    val supervisorId: String,
    val supervisorCode: String,
    val supervisorName: String,
    val designation: String,
    val gender: String = StaffGender.MALE,
    val mobileNumber: String,
    val scheduledShiftName: String = "",
    val reportedShiftName: String, // e.g., "1st Shift", "2nd Shift", "3rd Shift"
    val rosterDate: String, // YYYY-MM-DD
    val reportedAt: Long? = null,
    val completedAt: Long? = null,
    val status: String = SupervisorDutyReportStatus.NOT_REPORTED,
    val isConfirmedScheduled: Boolean = false,
    val notes: String = "",
    val updatedByCode: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Field-level administrative & operational activity history audit record.
 * Captures actor name, actor ID, company, timestamp, record key, field, previous value, new value, and action.
 */
@Entity(
    tableName = "field_activity_audits",
    indices = [Index(value = ["companyId", "createdAt"]), Index(value = ["recordKey"])]
)
data class FieldActivityAuditEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyId: String,
    val companyName: String,
    val actorId: String,
    val actorCode: String,
    val actorName: String,
    val entityType: String,
    val recordKey: String,
    val fieldName: String,
    val previousValue: String,
    val newValue: String,
    val actionPerformed: String,
    val createdAt: Long = System.currentTimeMillis()
)
