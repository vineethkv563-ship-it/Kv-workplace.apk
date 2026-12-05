package com.example.device

import android.content.Context
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.OverdueShiftRecordEntity
import com.example.data.local.OverdueShiftSessionStatus
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.ShiftStatus
import com.example.data.local.SyncState
import com.example.data.local.UserRole
import java.util.concurrent.TimeUnit

object ShiftAutoExitScheduler {
    private const val UNIQUE_SHIFT_EXIT_WORK = "kv_workplace_shift_auto_exit"
    internal const val KEY_SHIFT_ID = "shift_id"

    /**
     * Schedules an automatic background shift-completion check right at the staff member's
     * scheduled shift end time so Staff Mode ends and switches back to the personal Android
     * home launcher even if the staff member forgets to log out.
     */
    fun scheduleForShift(
        context: Context,
        session: AttendanceSessionEntity,
        remainingDelayMs: Long
    ) {
        val safeDelayMs = remainingDelayMs.coerceAtLeast(1_000L)
        val request = OneTimeWorkRequestBuilder<ShiftAutoExitWorker>()
            .setInitialDelay(safeDelayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_SHIFT_ID to session.id))
            .build()

        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_SHIFT_EXIT_WORK,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    fun cancel(context: Context) {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(UNIQUE_SHIFT_EXIT_WORK)
        }
    }
}

/**
 * Background WorkManager worker guaranteeing automatic Staff Mode termination when the assigned
 * shift ends:
 *
 *   Shift Ends -> Automatic Logout -> Staff Mode Ends -> Restrictions Released -> Personal Home Launcher Opens.
 *
 * Strictly scoped to Staff (`UserRole.EMPLOYEE`) sessions only. Never affects Admin, Super Admin,
 * or Supervisor sessions.
 */
class ShiftAutoExitWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val vault = SecureVault(applicationContext)
        val prefs = vault.getSnapshot()
        val activeUserId = prefs.activeUserId
        if (activeUserId.isNullOrBlank() || prefs.activeRole != UserRole.EMPLOYEE) {
            return Result.success()
        }

        val db = OfficeOsDatabase.getInstance(applicationContext)
        val officeDao = db.officeOsDao()
        val modeDao = db.workplaceModeDao()

        val activeShift = officeDao.getActiveSession(activeUserId) ?: return Result.success()
        val employee = officeDao.findEmployeeById(activeUserId)
        val policy = modeDao.getDutyRestrictionPolicy() ?: DutyRestrictionPolicyEntity()

        val nowWallMs = System.currentTimeMillis()
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val evaluation = ShiftAutoExitEngine.evaluateAutoExit(
            session = activeShift,
            employee = employee,
            policy = policy,
            nowWallMs = nowWallMs,
            nowElapsedRealtimeMs = nowElapsedMs
        )

        if (evaluation.clockTamperingDetected) {
            // Re-check later; never auto-unlock on manipulated device clock.
            ShiftAutoExitScheduler.scheduleForShift(
                context = applicationContext,
                session = activeShift,
                remainingDelayMs = 15 * 60_000L
            )
            return Result.success()
        }

        if (!evaluation.shouldAutoExit) {
            if (evaluation.remainingMillis > 0L) {
                ShiftAutoExitScheduler.scheduleForShift(
                    context = applicationContext,
                    session = activeShift,
                    remainingDelayMs = evaluation.remainingMillis
                )
            }
            return Result.success()
        }

        // 1. Complete the attendance shift automatically
        val pendingBreakMinutes = if (activeShift.status == ShiftStatus.ON_BREAK && activeShift.breakStartedAt != null) {
            ((nowWallMs - activeShift.breakStartedAt) / 60_000L).toInt().coerceAtLeast(1)
        } else 0

        val closedShift = activeShift.copy(
            clockOutAt = nowWallMs,
            breakMinutes = activeShift.breakMinutes + pendingBreakMinutes,
            breakStartedAt = null,
            status = ShiftStatus.COMPLETED,
            notes = activeShift.notes.takeIf { it.isNotBlank() }?.let {
                "$it | Automatic logout on shift completion"
            } ?: "Automatic logout on shift completion",
            syncStatus = SyncState.PENDING
        )
        officeDao.updateAttendance(closedShift)

        // 2. Update/persist overdue shift history if shift exceeded scheduled end time
        val existingOverdue = officeDao.findOverdueRecordBySessionId(activeShift.id)
        val overdueMs = (nowWallMs - evaluation.scheduledShiftEndAt).coerceAtLeast(0L)
        if (existingOverdue != null) {
            officeDao.upsertOverdueShiftRecord(
                existingOverdue.copy(
                    resolvedAt = nowWallMs,
                    overdueDurationMs = maxOf(existingOverdue.overdueDurationMs, overdueMs),
                    sessionStatus = OverdueShiftSessionStatus.AUTO_TERMINATED,
                    resolutionNotes = "Automatically logged out after shift completion.",
                    updatedAt = nowWallMs
                )
            )
        } else if (overdueMs >= 60_000L) {
            officeDao.upsertOverdueShiftRecord(
                OverdueShiftRecordEntity(
                    attendanceSessionId = activeShift.id,
                    companyId = activeShift.companyId.ifBlank { employee?.companyId.orEmpty() },
                    companyName = employee?.companyName.orEmpty(),
                    employeeId = activeShift.employeeId,
                    employeeCode = employee?.employeeCode ?: activeShift.employeeCode,
                    employeeName = employee?.fullName ?: activeShift.employeeName,
                    designation = employee?.designation?.ifBlank { "Facility Staff" } ?: "Facility Staff",
                    assignedShiftName = ShiftAutoExitEngine.formatAssignedShiftLabel(employee),
                    scheduledShiftEndAt = evaluation.scheduledShiftEndAt,
                    detectedAt = evaluation.scheduledShiftEndAt,
                    resolvedAt = nowWallMs,
                    overdueDurationMs = overdueMs,
                    sessionStatus = OverdueShiftSessionStatus.AUTO_TERMINATED,
                    resolutionNotes = "Automatically logged out by shift policy after shift end.",
                    buildingName = employee?.buildingName.orEmpty(),
                    assignedFloorName = activeShift.assignedFloorName.ifBlank { employee?.assignedFloorName.orEmpty() },
                    contactNumber = employee?.contactNumber.orEmpty(),
                    updatedAt = nowWallMs
                )
            )
        }

        // 3. Audit the automatic shift exit
        officeDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee?.employeeCode ?: activeShift.employeeCode,
                action = "AUTO_SHIFT_EXIT",
                detail = "Shift (${activeShift.id.take(8)}) completed automatically at ${ShiftAutoExitEngine.formatShiftEndTime(nowWallMs)}. Staff Mode restrictions released and personal home launcher restored.",
                severity = "INFO"
            )
        )

        // 4. Clear active session (keeping saved staff credentials intact)
        vault.saveDutyLockCheckpoint(active = false, shiftId = null)
        vault.clearSession()

        // 5. Release all Staff Mode / Device Owner restrictions and switch back to personal home launcher
        KvDevicePolicyController.releaseDeviceOwnerPolicyFromBackground(
            context = applicationContext,
            switchToPersonalHome = true
        )

        return Result.success()
    }
}
