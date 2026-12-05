package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object OverdueShiftSessionStatus {
    const val OVERDUE_ACTIVE = "OVERDUE_ACTIVE"
    const val LOGGED_OUT = "LOGGED_OUT"
    const val AUTO_TERMINATED = "AUTO_TERMINATED"
    const val ADMIN_UNLOCKED = "ADMIN_UNLOCKED"

    fun displayLabel(status: String): String = when (status) {
        OVERDUE_ACTIVE -> "Active • Overdue"
        LOGGED_OUT -> "Logged Out"
        AUTO_TERMINATED -> "Auto-Terminated"
        ADMIN_UNLOCKED -> "Admin Unlocked"
        else -> status.replace('_', ' ')
    }
}

/**
 * Tracks staff members who remained logged into KV Workplace past their scheduled shift end time.
 *
 * - Automatically created/updated when an active staff session exceeds its scheduled shift end time.
 * - Automatically transitioned from OVERDUE_ACTIVE to LOGGED_OUT / AUTO_TERMINATED / ADMIN_UNLOCKED
 *   when the staff member logs out or the session is terminated.
 * - Retained permanently as historical records for Supervisor Portal monitoring and compliance reporting.
 */
@Entity(
    tableName = "overdue_shift_records",
    indices = [
        Index(value = ["companyId"]),
        Index(value = ["attendanceSessionId"], unique = true),
        Index(value = ["employeeId"]),
        Index(value = ["sessionStatus"])
    ]
)
data class OverdueShiftRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val attendanceSessionId: String,
    val companyId: String,
    val companyName: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val designation: String,
    val assignedShiftName: String,
    val scheduledShiftEndAt: Long,
    val detectedAt: Long = System.currentTimeMillis(),
    val resolvedAt: Long? = null,
    val overdueDurationMs: Long = 0L,
    val sessionStatus: String = OverdueShiftSessionStatus.OVERDUE_ACTIVE,
    val resolutionNotes: String = "",
    val buildingName: String = "",
    val assignedFloorName: String = "",
    val contactNumber: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)
