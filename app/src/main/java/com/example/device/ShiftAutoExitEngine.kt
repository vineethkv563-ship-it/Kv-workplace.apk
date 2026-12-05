package com.example.device

import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.ShiftStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ShiftAutoExitEvaluation(
    val shouldAutoExit: Boolean,
    val scheduledShiftEndAt: Long,
    val remainingMillis: Long,
    val overdueMillis: Long,
    val clockTamperingDetected: Boolean,
    val reason: String
)

/**
 * Deterministic shift completion and automatic logout evaluator for KV Workplace Staff Mode.
 *
 * Flow when shift ends:
 *   Shift Ends -> Automatic Logout -> Staff Mode Ends -> Restrictions Released -> Personal Home Launcher Opens.
 */
object ShiftAutoExitEngine {

    /**
     * Resolves the authoritative scheduled shift end epoch timestamp (ms) for an attendance session.
     */
    fun resolveScheduledShiftEndAt(
        session: AttendanceSessionEntity,
        employee: EmployeeEntity? = null
    ): Long {
        if (session.nineHourUnlockAt > session.serverClockInAt) {
            return session.nineHourUnlockAt
        }
        val durationMinutes = session.configuredShiftDurationMinutes
            .takeIf { it >= 30 }
            ?: computeEmployeeShiftMinutes(employee)
        return session.serverClockInAt + durationMinutes.coerceIn(30, 24 * 60) * 60_000L
    }

    private fun computeEmployeeShiftMinutes(employee: EmployeeEntity?): Int {
        if (employee == null) return 540
        val startMin = employee.shiftStartHour * 60 + employee.shiftStartMinute
        val endMin = employee.shiftEndHour * 60 + employee.shiftEndMinute
        val diff = if (endMin > startMin) {
            endMin - startMin
        } else {
            (24 * 60 - startMin) + endMin
        }
        return diff.coerceIn(60, 16 * 60)
    }

    /**
     * Evaluates whether an active staff session has reached or exceeded its scheduled shift end time
     * and should be automatically terminated without requiring manual staff action.
     */
    fun evaluateAutoExit(
        session: AttendanceSessionEntity,
        employee: EmployeeEntity? = null,
        policy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity(),
        nowWallMs: Long = System.currentTimeMillis(),
        nowElapsedRealtimeMs: Long? = null
    ): ShiftAutoExitEvaluation {
        val scheduledEndAt = resolveScheduledShiftEndAt(session, employee)
        if (session.status == ShiftStatus.COMPLETED || session.clockOutAt != null) {
            return ShiftAutoExitEvaluation(
                shouldAutoExit = false,
                scheduledShiftEndAt = scheduledEndAt,
                remainingMillis = 0L,
                overdueMillis = 0L,
                clockTamperingDetected = false,
                reason = "Shift already completed."
            )
        }

        val lockEval = session.evaluateShiftLock(
            wallNowMillis = nowWallMs,
            currentElapsedRealtimeMs = nowElapsedRealtimeMs,
            blockClockTampering = policy.blockClockTampering
        )

        if (lockEval.clockTamperingDetected) {
            return ShiftAutoExitEvaluation(
                shouldAutoExit = false,
                scheduledShiftEndAt = scheduledEndAt,
                remainingMillis = lockEval.remainingMillis,
                overdueMillis = 0L,
                clockTamperingDetected = true,
                reason = "Clock tampering detected; automatic shift exit blocked until trusted elapsed shift duration completes."
            )
        }

        if (lockEval.canLogout && lockEval.remainingMillis == 0L && !session.emergencyUnlocked) {
            val overdue = (nowWallMs - scheduledEndAt).coerceAtLeast(0L)
            return ShiftAutoExitEvaluation(
                shouldAutoExit = true,
                scheduledShiftEndAt = scheduledEndAt,
                remainingMillis = 0L,
                overdueMillis = overdue,
                clockTamperingDetected = false,
                reason = "Scheduled shift completed. Automatic logout and personal launcher handoff triggered."
            )
        }

        // Even if previously emergency-unlocked while still active, auto-exit once scheduled shift end passes
        if (session.emergencyUnlocked && nowWallMs >= scheduledEndAt) {
            val overdue = (nowWallMs - scheduledEndAt).coerceAtLeast(0L)
            return ShiftAutoExitEvaluation(
                shouldAutoExit = true,
                scheduledShiftEndAt = scheduledEndAt,
                remainingMillis = 0L,
                overdueMillis = overdue,
                clockTamperingDetected = false,
                reason = "Scheduled shift end reached after temporary unlock. Closing session automatically."
            )
        }

        return ShiftAutoExitEvaluation(
            shouldAutoExit = false,
            scheduledShiftEndAt = scheduledEndAt,
            remainingMillis = lockEval.remainingMillis,
            overdueMillis = 0L,
            clockTamperingDetected = false,
            reason = "Shift still in progress."
        )
    }

    fun formatOverdueDuration(overdueMs: Long): String {
        val safeMs = overdueMs.coerceAtLeast(0L)
        val totalMinutes = safeMs / 60_000L
        return when {
            totalMinutes < 1L -> "< 1m"
            totalMinutes < 60L -> "${totalMinutes}m"
            else -> {
                val hours = totalMinutes / 60L
                val minutes = totalMinutes % 60L
                if (minutes == 0L) "${hours}h" else "${hours}h ${minutes}m"
            }
        }
    }

    fun formatShiftEndTime(epochMillis: Long): String {
        val formatter = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        return formatter.format(Date(epochMillis))
    }

    fun formatAssignedShiftLabel(employee: EmployeeEntity?): String {
        if (employee == null) return "Assigned Shift"
        val start = String.format(Locale.US, "%02d:%02d", employee.shiftStartHour, employee.shiftStartMinute)
        val end = String.format(Locale.US, "%02d:%02d", employee.shiftEndHour, employee.shiftEndMinute)
        return "${employee.shiftName} ($start - $end)"
    }
}
