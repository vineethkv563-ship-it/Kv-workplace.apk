package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object AssignmentSchedule {
    const val DAILY = "DAILY"
    const val WEEKLY = "WEEKLY"
    const val SHIFT = "SHIFT"
    val all = listOf(DAILY, WEEKLY, SHIFT)
}

object AssignmentStatus {
    const val ASSIGNED = "ASSIGNED"
    const val REASSIGNED = "REASSIGNED"
    const val UNASSIGNED = "UNASSIGNED"
}

object QrScanType {
    const val CHECK_IN = "CHECK_IN"
    const val CHECK_OUT = "CHECK_OUT"
    const val SUPERVISOR_VERIFY = "SUPERVISOR_VERIFY"
}

object ComplaintPriority {
    const val LOW = "LOW"
    const val MEDIUM = "MEDIUM"
    const val HIGH = "HIGH"
    const val CRITICAL = "CRITICAL"
    val all = listOf(LOW, MEDIUM, HIGH, CRITICAL)

    fun slaMinutes(priority: String): Long = when (priority) {
        CRITICAL -> 20L
        HIGH -> 45L
        MEDIUM -> 90L
        else -> 180L
    }
}

object ComplaintStatus {
    const val SUBMITTED = "SUBMITTED"
    const val PENDING = "PENDING"
    const val ASSIGNED = "ASSIGNED"
    const val ACCEPTED = "ACCEPTED"
    const val IN_PROGRESS = "IN_PROGRESS"
    const val START_TIME_OVERDUE = "START_TIME_OVERDUE"
    const val COMPLETION_TIME_OVERDUE = "COMPLETION_TIME_OVERDUE"
    const val ON_HOLD = "ON_HOLD"
    const val COMPLETED = "COMPLETED"
    const val VERIFICATION_PENDING = "VERIFICATION_PENDING"
    const val RESOLVED = "RESOLVED"
    const val VERIFIED = "VERIFIED"
    const val REJECTED = "REJECTED"

    val allMasterStatuses = listOf(
        SUBMITTED,
        PENDING,
        ASSIGNED,
        IN_PROGRESS,
        START_TIME_OVERDUE,
        COMPLETION_TIME_OVERDUE,
        ON_HOLD,
        RESOLVED,
        REJECTED
    )

    fun displayLabel(status: String): String = when (status) {
        SUBMITTED -> "Submitted"
        PENDING -> "Pending"
        ASSIGNED -> "Assigned"
        ACCEPTED -> "Accepted"
        IN_PROGRESS -> "In Progress"
        START_TIME_OVERDUE -> "Start Time Overdue"
        COMPLETION_TIME_OVERDUE -> "Completion Time Overdue"
        ON_HOLD -> "On Hold"
        COMPLETED -> "Cleaning Completed"
        VERIFICATION_PENDING -> "Verification Pending"
        RESOLVED -> "Resolved"
        VERIFIED -> "Verified / Closed"
        REJECTED -> "Rejected"
        else -> status
    }
}

object HousekeepingCatalog {
    val buildings = listOf("Tower A (HQ)", "Tower B (Annex)")
    val floors = listOf(
        "1st Floor",
        "2nd Floor",
        "3rd Floor",
        "4th Floor",
        "5th Floor",
        "6th Floor",
        "7th Floor"
    )
    val wings = listOf("Main Wing", "North Wing", "South Wing", "East Wing", "West Wing")
    val areaTypes = listOf("RESTROOM", "PANTRY", "WORKSTATION", "COMMON_AREA")
    val categories = listOf(
        "Restroom Cleaning",
        "Pantry Hygiene",
        "Floor Mopping & Spill",
        "Trash & Bin Clearance",
        "Workstation & Glass",
        "Odor & Sanitization"
    )
}

@Entity(
    tableName = "housekeeping_zones",
    indices = [Index(value = ["qrCode"], unique = true)]
)
data class HousekeepingZoneEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val qrCode: String,
    val building: String,
    val floorName: String,
    val wing: String,
    val areaType: String,
    val areaName: String,
    val verificationSecret: String = UUID.randomUUID().toString().take(12).uppercase(),
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
) {
    val displayLocation: String
        get() = "$floorName • $wing • $areaName"
}

@Entity(
    tableName = "floor_assignments",
    indices = [
        Index(value = ["zoneId", "isActive"]),
        Index(value = ["employeeId", "isActive"])
    ]
)
data class FloorAssignmentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val zoneId: String,
    val qrCode: String,
    val building: String,
    val floorName: String,
    val wing: String,
    val areaName: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val scheduleType: String = AssignmentSchedule.DAILY,
    val shiftName: String = "Day Shift 09:00–18:00",
    val assignmentStatus: String = AssignmentStatus.ASSIGNED,
    val assignedByCode: String = "admin",
    val assignedByRole: String = UserRole.ADMIN,
    val previousEmployeeCode: String? = null,
    val previousEmployeeName: String? = null,
    val reassignmentNote: String = "",
    val effectiveDateKey: String,
    val assignedAt: Long = System.currentTimeMillis(),
    val isActive: Boolean = true,
    val syncStatus: String = SyncState.PENDING
)

@Entity(
    tableName = "qr_scan_logs",
    indices = [
        Index(value = ["employeeId", "scannedAt"]),
        Index(value = ["zoneId", "scannedAt"])
    ]
)
data class QrScanLogEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val zoneId: String,
    val qrCode: String,
    val building: String,
    val floorName: String,
    val wing: String,
    val areaName: String,
    val scanType: String = QrScanType.CHECK_IN,
    val isAuthorized: Boolean = true,
    val warningMessage: String = "",
    val dateKey: String,
    val scannedAt: Long = System.currentTimeMillis(),
    val checkOutAt: Long? = null,
    val optionalLat: Double? = null,
    val optionalLng: Double? = null,
    val verifiedBySupervisorCode: String? = null,
    val syncStatus: String = SyncState.PENDING
)

@Entity(
    tableName = "cleaning_complaints",
    indices = [
        Index(value = ["status", "reportedAt"]),
        Index(value = ["assignedEmployeeId", "status"]),
        Index(value = ["zoneId"])
    ]
)
data class CleaningComplaintEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val ticketCode: String,
    val zoneId: String,
    val qrCode: String,
    val building: String,
    val floorName: String,
    val wing: String,
    val areaName: String,
    val category: String,
    val description: String,
    val priority: String = ComplaintPriority.HIGH,
    val beforePhotoPath: String? = null,
    val afterPhotoPath: String? = null,
    val reportedById: String,
    val reportedByCode: String,
    val reportedByName: String,
    val assignedEmployeeId: String? = null,
    val assignedEmployeeCode: String? = null,
    val assignedEmployeeName: String? = null,
    val status: String = ComplaintStatus.PENDING,
    val reportedAt: Long = System.currentTimeMillis(),
    val dueAt: Long = System.currentTimeMillis() + 45L * 60_000L,
    val acceptedAt: Long? = null,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val verifiedAt: Long? = null,
    val verifiedByName: String? = null,
    val rejectionRemarks: String = "",
    val reassignmentRequested: Boolean = false,
    val syncStatus: String = SyncState.PENDING,
    val startDeadlineAt: Long = reportedAt + 5L * 60_000L,
    val completionDeadlineAt: Long? = null,
    val completionRemarks: String = ""
) {
    fun isClosed(): Boolean =
        status == ComplaintStatus.RESOLVED || status == ComplaintStatus.VERIFIED || status == ComplaintStatus.REJECTED

    fun isStartOverdue(nowMillis: Long): Boolean =
        startedAt == null && !isClosed() && nowMillis > startDeadlineAt

    fun isCompletionOverdue(nowMillis: Long): Boolean =
        startedAt != null && completedAt == null && !isClosed() &&
            completionDeadlineAt != null && nowMillis > completionDeadlineAt

    fun isOverdue(nowMillis: Long): Boolean {
        return !isClosed() && (isStartOverdue(nowMillis) || isCompletionOverdue(nowMillis) || nowMillis > dueAt)
    }

    fun resolutionMinutes(): Long? {
        val end = verifiedAt ?: completedAt ?: return null
        return ((end - reportedAt) / 60_000L).coerceAtLeast(1L)
    }
}
