package com.example.device

import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.OverdueShiftRecordEntity
import com.example.data.local.OverdueShiftSessionStatus
import com.example.data.local.ShiftStatus
import com.example.data.local.UserRole

data class OverdueStaffDisplayItem(
    val recordId: String,
    val attendanceSessionId: String,
    val companyId: String,
    val companyName: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val designation: String,
    val assignedShiftName: String,
    val scheduledShiftEndAt: Long,
    val overdueDurationMs: Long,
    val sessionStatus: String,
    val isCurrentlyActive: Boolean,
    val detectedAt: Long,
    val resolvedAt: Long?,
    val resolutionNotes: String,
    val buildingName: String,
    val assignedFloorName: String,
    val contactNumber: String
)

/**
 * Pure engine for the Supervisor Portal "Staff Not Logged Out After Shift" monitor.
 *
 * - Detects all active staff sessions exceeding their scheduled shift end time.
 * - Reconciles live active sessions against persisted Room records so newly overdue staff
 *   are recorded immediately, and status transitions automatically when staff log out or
 *   when their session is auto-terminated / supervisor-terminated.
 * - Retains complete historical records for supervisor compliance and reporting.
 */
object OverdueShiftMonitorEngine {

    /**
     * Detects all currently active Staff (`UserRole.EMPLOYEE`) sessions whose current time
     * exceeds their scheduled shift end time.
     */
    fun detectActiveOverdueStaff(
        employees: List<EmployeeEntity>,
        attendanceSessions: List<AttendanceSessionEntity>,
        nowMillis: Long,
        companyNameFilter: String? = null
    ): List<OverdueStaffDisplayItem> {
        val employeesById = employees.associateBy { it.id }
        val activeSessions = attendanceSessions.filter {
            it.status != ShiftStatus.COMPLETED && it.clockOutAt == null
        }

        return activeSessions.mapNotNull { session ->
            val employee = employeesById[session.employeeId]
            if (employee != null && employee.role != UserRole.EMPLOYEE) return@mapNotNull null

            val resolvedCompanyName = employee?.companyName ?: ""
            if (!companyNameFilter.isNullOrBlank() &&
                resolvedCompanyName.isNotBlank() &&
                !resolvedCompanyName.equals(companyNameFilter, ignoreCase = true)
            ) {
                return@mapNotNull null
            }

            val scheduledEndAt = ShiftAutoExitEngine.resolveScheduledShiftEndAt(session, employee)
            if (nowMillis <= scheduledEndAt) return@mapNotNull null

            val overdueMs = (nowMillis - scheduledEndAt).coerceAtLeast(0L)
            OverdueStaffDisplayItem(
                recordId = "live_${session.id}",
                attendanceSessionId = session.id,
                companyId = session.companyId.ifBlank { employee?.companyId.orEmpty() },
                companyName = resolvedCompanyName,
                employeeId = session.employeeId,
                employeeCode = employee?.employeeCode ?: session.employeeCode,
                employeeName = employee?.fullName ?: session.employeeName,
                designation = employee?.designation?.ifBlank { "Facility Staff" } ?: "Facility Staff",
                assignedShiftName = ShiftAutoExitEngine.formatAssignedShiftLabel(employee),
                scheduledShiftEndAt = scheduledEndAt,
                overdueDurationMs = overdueMs,
                sessionStatus = OverdueShiftSessionStatus.OVERDUE_ACTIVE,
                isCurrentlyActive = true,
                detectedAt = scheduledEndAt,
                resolvedAt = null,
                resolutionNotes = "",
                buildingName = employee?.buildingName.orEmpty(),
                assignedFloorName = session.assignedFloorName.ifBlank { employee?.assignedFloorName.orEmpty() },
                contactNumber = employee?.contactNumber.orEmpty()
            )
        }.sortedByDescending { it.overdueDurationMs }
    }

    /**
     * Merges live detected overdue sessions with persisted historical records so the Supervisor
     * Portal always displays real-time active overdue staff at the top and complete history below.
     */
    fun mergeLiveAndHistoricalRecords(
        employees: List<EmployeeEntity>,
        attendanceSessions: List<AttendanceSessionEntity>,
        persistedRecords: List<OverdueShiftRecordEntity>,
        nowMillis: Long,
        companyNameFilter: String? = null
    ): List<OverdueStaffDisplayItem> {
        val liveOverdue = detectActiveOverdueStaff(
            employees = employees,
            attendanceSessions = attendanceSessions,
            nowMillis = nowMillis,
            companyNameFilter = companyNameFilter
        )
        val liveBySessionId = liveOverdue.associateBy { it.attendanceSessionId }
        val sessionsById = attendanceSessions.associateBy { it.id }

        val historicalItems = persistedRecords
            .filter { record ->
                companyNameFilter.isNullOrBlank() ||
                    record.companyName.isBlank() ||
                    record.companyName.equals(companyNameFilter, ignoreCase = true)
            }
            .mapNotNull { record ->
                // If still live overdue, prefer the live item (with up-to-the-second overdueDurationMs)
                val live = liveBySessionId[record.attendanceSessionId]
                if (live != null) {
                    return@mapNotNull live.copy(
                        recordId = record.id,
                        detectedAt = record.detectedAt
                    )
                }

                // If persisted record says OVERDUE_ACTIVE but session already completed, reflect resolved status immediately
                val matchingSession = sessionsById[record.attendanceSessionId]
                val effectiveStatus: String
                val effectiveResolvedAt: Long?
                val effectiveOverdueMs: Long
                val effectiveNotes: String

                if (record.sessionStatus == OverdueShiftSessionStatus.OVERDUE_ACTIVE &&
                    matchingSession != null &&
                    (matchingSession.status == ShiftStatus.COMPLETED || matchingSession.clockOutAt != null)
                ) {
                    val closedAt = matchingSession.clockOutAt ?: nowMillis
                    effectiveStatus = inferResolutionStatus(matchingSession)
                    effectiveResolvedAt = closedAt
                    effectiveOverdueMs = maxOf(
                        record.overdueDurationMs,
                        (closedAt - record.scheduledShiftEndAt).coerceAtLeast(0L)
                    )
                    effectiveNotes = matchingSession.notes.ifBlank { "Session ended." }
                } else {
                    effectiveStatus = record.sessionStatus
                    effectiveResolvedAt = record.resolvedAt
                    effectiveOverdueMs = record.overdueDurationMs
                    effectiveNotes = record.resolutionNotes
                }

                OverdueStaffDisplayItem(
                    recordId = record.id,
                    attendanceSessionId = record.attendanceSessionId,
                    companyId = record.companyId,
                    companyName = record.companyName,
                    employeeId = record.employeeId,
                    employeeCode = record.employeeCode,
                    employeeName = record.employeeName,
                    designation = record.designation,
                    assignedShiftName = record.assignedShiftName,
                    scheduledShiftEndAt = record.scheduledShiftEndAt,
                    overdueDurationMs = effectiveOverdueMs,
                    sessionStatus = effectiveStatus,
                    isCurrentlyActive = effectiveStatus == OverdueShiftSessionStatus.OVERDUE_ACTIVE,
                    detectedAt = record.detectedAt,
                    resolvedAt = effectiveResolvedAt,
                    resolutionNotes = effectiveNotes,
                    buildingName = record.buildingName,
                    assignedFloorName = record.assignedFloorName,
                    contactNumber = record.contactNumber
                )
            }

        val representedSessionIds = historicalItems.map { it.attendanceSessionId }.toSet()
        val unpersistedLive = liveOverdue.filter { it.attendanceSessionId !in representedSessionIds }

        val combined = (unpersistedLive + historicalItems)
        val activeSorted = combined.filter { it.isCurrentlyActive }.sortedByDescending { it.overdueDurationMs }
        val resolvedSorted = combined.filter { !it.isCurrentlyActive }
            .sortedByDescending { it.resolvedAt ?: it.detectedAt }

        return activeSorted + resolvedSorted
    }

    /**
     * Computes Room upserts required to persist newly detected overdue sessions and automatically
     * transition resolved sessions when staff log out or are terminated.
     */
    fun buildUpsertsForReconciliation(
        employees: List<EmployeeEntity>,
        attendanceSessions: List<AttendanceSessionEntity>,
        existingRecords: List<OverdueShiftRecordEntity>,
        nowMillis: Long
    ): List<OverdueShiftRecordEntity> {
        val employeesById = employees.associateBy { it.id }
        val existingBySessionId = existingRecords.associateBy { it.attendanceSessionId }
        val sessionsById = attendanceSessions.associateBy { it.id }
        val upserts = mutableListOf<OverdueShiftRecordEntity>()

        // 1. Detect & upsert all currently active overdue sessions
        val liveOverdue = detectActiveOverdueStaff(
            employees = employees,
            attendanceSessions = attendanceSessions,
            nowMillis = nowMillis
        )
        liveOverdue.forEach { item ->
            val existing = existingBySessionId[item.attendanceSessionId]
            if (existing == null) {
                upserts += OverdueShiftRecordEntity(
                    attendanceSessionId = item.attendanceSessionId,
                    companyId = item.companyId,
                    companyName = item.companyName,
                    employeeId = item.employeeId,
                    employeeCode = item.employeeCode,
                    employeeName = item.employeeName,
                    designation = item.designation,
                    assignedShiftName = item.assignedShiftName,
                    scheduledShiftEndAt = item.scheduledShiftEndAt,
                    detectedAt = nowMillis,
                    resolvedAt = null,
                    overdueDurationMs = item.overdueDurationMs,
                    sessionStatus = OverdueShiftSessionStatus.OVERDUE_ACTIVE,
                    resolutionNotes = "",
                    buildingName = item.buildingName,
                    assignedFloorName = item.assignedFloorName,
                    contactNumber = item.contactNumber,
                    updatedAt = nowMillis
                )
            } else if (existing.sessionStatus == OverdueShiftSessionStatus.OVERDUE_ACTIVE &&
                (item.overdueDurationMs - existing.overdueDurationMs) >= 60_000L
            ) {
                upserts += existing.copy(
                    overdueDurationMs = item.overdueDurationMs,
                    updatedAt = nowMillis
                )
            }
        }

        // 2. Automatically resolve persisted OVERDUE_ACTIVE records whose session has ended
        existingRecords
            .filter { it.sessionStatus == OverdueShiftSessionStatus.OVERDUE_ACTIVE }
            .forEach { existing ->
                val session = sessionsById[existing.attendanceSessionId]
                val isClosed = session == null ||
                    session.status == ShiftStatus.COMPLETED ||
                    session.clockOutAt != null
                if (isClosed) {
                    val closedAt = session?.clockOutAt ?: nowMillis
                    val finalOverdueMs = maxOf(
                        existing.overdueDurationMs,
                        (closedAt - existing.scheduledShiftEndAt).coerceAtLeast(0L)
                    )
                    val newStatus = if (session != null) {
                        inferResolutionStatus(session)
                    } else {
                        OverdueShiftSessionStatus.LOGGED_OUT
                    }
                    val emp = employeesById[existing.employeeId]
                    upserts += existing.copy(
                        designation = existing.designation.ifBlank { emp?.designation ?: "Facility Staff" },
                        resolvedAt = closedAt,
                        overdueDurationMs = finalOverdueMs,
                        sessionStatus = newStatus,
                        resolutionNotes = session?.notes?.ifBlank { "Session ended and recorded." }
                            ?: "Session closed.",
                        updatedAt = nowMillis
                    )
                }
            }

        return upserts
    }

    internal fun inferResolutionStatus(session: AttendanceSessionEntity): String {
        val notesLower = session.notes.lowercase()
        return when {
            session.emergencyUnlocked || notesLower.contains("emergency") || notesLower.contains("admin unlock") ->
                OverdueShiftSessionStatus.ADMIN_UNLOCKED
            notesLower.contains("automatic") || notesLower.contains("auto") || notesLower.contains("supervisor") ->
                OverdueShiftSessionStatus.AUTO_TERMINATED
            else -> OverdueShiftSessionStatus.LOGGED_OUT
        }
    }
}
