package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object MasterOptionType {
    const val DEPARTMENT = "DEPARTMENT"
    const val DESIGNATION = "DESIGNATION"
    const val EMPLOYEE_CATEGORY = "EMPLOYEE_CATEGORY"
    const val WEEKLY_OFF = "WEEKLY_OFF"
}

object PasswordResetStatus {
    const val PENDING = "PENDING"
    const val APPROVED_TEMP_ISSUED = "APPROVED_TEMP_ISSUED"
    const val COMPLETED = "COMPLETED"
    const val REJECTED = "REJECTED"
}

object WeeklyRosterStatus {
    const val DRAFT = "DRAFT"
    const val PUBLISHED = "PUBLISHED"
}

object DataResetScope {
    const val OPERATIONAL = "OPERATIONAL"
    const val FULL_SYSTEM = "FULL_SYSTEM"
}

object CompanyStatus {
    const val ACTIVE = "ACTIVE"
    const val INACTIVE = "INACTIVE"
    const val SUSPENDED = "SUSPENDED"
}

object CompanyDeviceStatus {
    const val ACTIVE = "ACTIVE"
    const val SUSPENDED = "SUSPENDED"
    const val REVOKED = "REVOKED"
}

@Entity(
    tableName = "companies",
    indices = [Index(value = ["companyCode"], unique = true)]
)
data class CompanyEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyCode: String,
    val name: String,
    val address: String = "",
    val contactPhone: String = "",
    val logoPath: String = "",
    val companyStatus: String = CompanyStatus.ACTIVE,
    val isActive: Boolean = true,
    val geofenceRequired: Boolean = true,
    val allowCompanySwitchWhenIdle: Boolean = true,
    val maxDevices: Int = 500,
    val maxAdminAccounts: Int = 5,
    val subscriptionPlan: String = "ENTERPRISE",
    val subscriptionStatus: String = "ACTIVE",
    val settingsJson: String = "{}",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val effectiveActive: Boolean
        get() = isActive && companyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true) &&
            !subscriptionStatus.equals("SUSPENDED", ignoreCase = true)
}

@Entity(
    tableName = "buildings",
    indices = [Index(value = ["companyId", "name"], unique = true)]
)
data class BuildingEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyId: String,
    val companyName: String,
    val buildingCode: String,
    val name: String,
    val address: String = "",
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "org_floors",
    indices = [Index(value = ["buildingId", "name"], unique = true)]
)
data class OrgFloorEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyId: String,
    val companyName: String,
    val buildingId: String,
    val buildingName: String,
    val floorCode: String,
    val name: String,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "master_options",
    indices = [Index(value = ["optionType", "value"], unique = true)]
)
data class MasterOptionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val optionType: String,
    val value: String,
    val description: String = "",
    val isActive: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "shift_configs",
    indices = [Index(value = ["code"], unique = true)]
)
data class ShiftConfigEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val code: String,
    val displayName: String,
    val startTime: String = "",
    val endTime: String = "",
    val isOffOrLeave: Boolean = false,
    val isActive: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun summaryLabel(): String = if (startTime.isNotBlank() && endTime.isNotBlank()) {
        "$code • $displayName ($startTime–$endTime)"
    } else {
        "$code • $displayName"
    }
}

@Entity(
    tableName = "password_reset_requests",
    indices = [Index(value = ["employeeCode"]), Index(value = ["status"])]
)
data class PasswordResetRequestEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val role: String,
    val registeredPhone: String,
    val reason: String,
    val status: String = PasswordResetStatus.PENDING,
    val requestedAt: Long = System.currentTimeMillis(),
    val handledByAdminCode: String? = null,
    val handledAt: Long? = null,
    val tempCredentialHint: String? = null,
    val adminNotes: String = ""
)

@Entity(
    tableName = "password_audit_logs",
    indices = [Index(value = ["employeeCode"]), Index(value = ["createdAt"])]
)
data class PasswordAuditEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeCode: String,
    val actorCode: String,
    val action: String,
    val detail: String,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Weekly Office Reporting Duty Roster header (distinct from floor cleaning deployment).
 * Covers Monday–Sunday starting on `weekStartDate` (YYYY-MM-DD).
 */
@Entity(
    tableName = "weekly_rosters",
    indices = [Index(value = ["weekStartDate", "companyName", "buildingName", "floorName"])]
)
data class WeeklyRosterEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val weekStartDate: String,
    val weekEndDate: String,
    val title: String,
    val companyName: String = "",
    val buildingName: String = "",
    val floorName: String = "",
    val status: String = WeeklyRosterStatus.DRAFT,
    val createdByCode: String,
    val createdByName: String,
    val updatedByCode: String = createdByCode,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "weekly_roster_entries",
    indices = [Index(value = ["rosterId", "employeeCode"], unique = true), Index(value = ["employeeId"])]
)
data class WeeklyRosterEntryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val rosterId: String,
    val weekStartDate: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val designation: String,
    val companyName: String,
    val buildingName: String,
    val floorName: String,
    val monShift: String = "",
    val tueShift: String = "",
    val wedShift: String = "",
    val thuShift: String = "",
    val friShift: String = "",
    val satShift: String = "",
    val sunShift: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun shiftsList(): List<String> = listOf(monShift, tueShift, wedShift, thuShift, friShift, satShift, sunShift)

    fun missingDaysCount(): Int = shiftsList().count { it.isBlank() }

    fun withDayShift(dayIndex: Int, code: String): WeeklyRosterEntryEntity = when (dayIndex) {
        0 -> copy(monShift = code, updatedAt = System.currentTimeMillis())
        1 -> copy(tueShift = code, updatedAt = System.currentTimeMillis())
        2 -> copy(wedShift = code, updatedAt = System.currentTimeMillis())
        3 -> copy(thuShift = code, updatedAt = System.currentTimeMillis())
        4 -> copy(friShift = code, updatedAt = System.currentTimeMillis())
        5 -> copy(satShift = code, updatedAt = System.currentTimeMillis())
        else -> copy(sunShift = code, updatedAt = System.currentTimeMillis())
    }
}

@Entity(
    tableName = "roster_import_history",
    indices = [Index(value = ["importedAt"])]
)
data class RosterImportHistoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val weekStartDate: String,
    val uploadedByCode: String,
    val uploadedByName: String,
    val totalRows: Int,
    val validRows: Int,
    val invalidRows: Int,
    val overwrittenExisting: Boolean = false,
    val summary: String,
    val importedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "employee_transfer_history",
    indices = [Index(value = ["employeeCode"]), Index(value = ["changedAt"])]
)
data class EmployeeTransferHistoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val previousCompany: String,
    val newCompany: String,
    val previousBuilding: String,
    val newBuilding: String,
    val previousFloor: String,
    val newFloor: String,
    val previousSupervisor: String,
    val newSupervisor: String,
    val changedByCode: String,
    val reason: String = "",
    val changedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "admin_chat_messages",
    indices = [Index(value = ["createdAt"]), Index(value = ["adminCode"])]
)
data class AdminChatMessageEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val sessionId: String,
    val adminCode: String,
    val role: String, // "user" or "model"
    val messageText: String,
    val queryCategory: String = "GENERAL",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "data_reset_history",
    indices = [Index(value = ["createdAt"])]
)
data class DataResetHistoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val adminCode: String,
    val adminName: String,
    val resetScope: String,
    val backupFilePath: String,
    val deletedSummary: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "company_device_associations",
    indices = [
        Index(value = ["companyId", "deviceFingerprint"], unique = true),
        Index(value = ["companyId", "status"])
    ]
)
data class CompanyDeviceAssociationEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyId: String,
    val companyCode: String,
    val companyName: String,
    val deviceFingerprint: String,
    val deviceModel: String,
    val manufacturer: String,
    val androidVersion: String,
    val boundEmployeeCode: String = "",
    val status: String = CompanyDeviceStatus.ACTIVE,
    val registeredAt: Long = System.currentTimeMillis(),
    val lastVerifiedAt: Long = System.currentTimeMillis()
)
