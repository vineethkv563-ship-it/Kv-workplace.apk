package com.example.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.example.WorkLauncherActivity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceModeConfigEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Recovers an active KV Workplace Duty Mode session safely after phone restart or app update.
 *
 * Security & Continuity Guarantees:
 * - Prevents staff from removing Duty Hours Phone Restrictions by restarting the phone.
 * - Preserves monotonic shift elapsed time across reboots (updating `accumulatedDutyMsBeforeReboot`)
 *   so rebooting neither resets the shift countdown nor enables clock-tamper bypass.
 * - Immediately re-applies Android Enterprise Device Owner restrictions (`reapplyPersistentDeviceOwnerPolicy`)
 *   when restrictions are enabled and active mode requires enforcement.
 * - Records `BOOT_RECOVERY_LOCK_RESTORED` in `security_audit_logs` for Admin visibility.
 */
class BootRecoveryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        if (pendingResult == null) {
            kotlinx.coroutines.runBlocking {
                recoverActiveEmployeeSession(appContext, action)
            }
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                recoverActiveEmployeeSession(appContext, action)
            } finally {
                pendingResult.finish()
            }
        }
    }

    internal suspend fun recoverActiveEmployeeSession(
        appContext: Context,
        triggerAction: String = Intent.ACTION_BOOT_COMPLETED
    ): Boolean {
        val vault = SecureVault(appContext)
        val prefs = vault.getSnapshot()
        if (prefs.activeUserId.isNullOrBlank() || prefs.activeRole != UserRole.EMPLOYEE) {
            StaffNotificationGuard.deactivate(appContext)
            KioskLauncherController.disableHomeLauncherComponent(appContext)
            return false
        }

        val db = OfficeOsDatabase.getInstance(appContext)
        val officeDao = db.officeOsDao()
        val modeDao = db.workplaceModeDao()
        val policy = modeDao.getDutyRestrictionPolicy() ?: DutyRestrictionPolicyEntity()
        val modeConfig = modeDao.getModeConfig() ?: WorkplaceModeConfigEntity()
        val activeShift = officeDao.getActiveSession(prefs.activeUserId)
        val nowWallMs = System.currentTimeMillis()
        val nowElapsedMs = SystemClock.elapsedRealtime()

        // Preserve accumulated duty time safely across phone reboot so shift timer stays accurate
        if (activeShift != null && !activeShift.emergencyUnlocked) {
            val rebootCount = vault.incrementDutyRebootCount(nowWallMs)
            val preRebootReferenceWall = prefs.dutyLockLastCheckpointWallMs
                .takeIf { it > activeShift.serverClockInAt && it <= nowWallMs }
                ?: activeShift.serverClockInAt
            val wallDeltaBeforeReboot = (preRebootReferenceWall - activeShift.serverClockInAt).coerceAtLeast(0L)
            val updatedAccumulated = maxOf(activeShift.accumulatedDutyMsBeforeReboot, wallDeltaBeforeReboot)
            val updatedShift = activeShift.copy(
                accumulatedDutyMsBeforeReboot = updatedAccumulated,
                clockInElapsedRealtimeMs = nowElapsedMs
            )
            officeDao.updateAttendance(updatedShift)

            val employee = officeDao.findEmployeeById(prefs.activeUserId)
            val autoExitEval = ShiftAutoExitEngine.evaluateAutoExit(
                session = updatedShift,
                employee = employee,
                policy = policy,
                nowWallMs = nowWallMs,
                nowElapsedRealtimeMs = nowElapsedMs
            )

            // If shift has legitimately completed during or before reboot, automatically terminate
            // Staff Mode, release all launcher restrictions, and return to personal Android home.
            if (autoExitEval.shouldAutoExit && !autoExitEval.clockTamperingDetected) {
                val closedShift = updatedShift.copy(
                    clockOutAt = nowWallMs,
                    breakStartedAt = null,
                    status = com.example.data.local.ShiftStatus.COMPLETED,
                    notes = updatedShift.notes.takeIf { it.isNotBlank() }?.let {
                        "$it | Automatic logout on shift completion (post-reboot)"
                    } ?: "Automatic logout on shift completion (post-reboot)",
                    syncStatus = com.example.data.local.SyncState.PENDING
                )
                officeDao.updateAttendance(closedShift)

                val overdueMs = (nowWallMs - autoExitEval.scheduledShiftEndAt).coerceAtLeast(0L)
                val existingOverdue = officeDao.findOverdueRecordBySessionId(updatedShift.id)
                if (existingOverdue != null) {
                    officeDao.upsertOverdueShiftRecord(
                        existingOverdue.copy(
                            resolvedAt = nowWallMs,
                            overdueDurationMs = maxOf(existingOverdue.overdueDurationMs, overdueMs),
                            sessionStatus = com.example.data.local.OverdueShiftSessionStatus.AUTO_TERMINATED,
                            resolutionNotes = "Automatically logged out after shift completion on device boot.",
                            updatedAt = nowWallMs
                        )
                    )
                } else if (overdueMs >= 60_000L) {
                    officeDao.upsertOverdueShiftRecord(
                        com.example.data.local.OverdueShiftRecordEntity(
                            attendanceSessionId = updatedShift.id,
                            companyId = updatedShift.companyId.ifBlank { employee?.companyId.orEmpty() },
                            companyName = employee?.companyName.orEmpty(),
                            employeeId = updatedShift.employeeId,
                            employeeCode = employee?.employeeCode ?: updatedShift.employeeCode,
                            employeeName = employee?.fullName ?: updatedShift.employeeName,
                            designation = employee?.designation?.ifBlank { "Facility Staff" } ?: "Facility Staff",
                            assignedShiftName = ShiftAutoExitEngine.formatAssignedShiftLabel(employee),
                            scheduledShiftEndAt = autoExitEval.scheduledShiftEndAt,
                            detectedAt = autoExitEval.scheduledShiftEndAt,
                            resolvedAt = nowWallMs,
                            overdueDurationMs = overdueMs,
                            sessionStatus = com.example.data.local.OverdueShiftSessionStatus.AUTO_TERMINATED,
                            resolutionNotes = "Automatically logged out after shift completion on device boot.",
                            buildingName = employee?.buildingName.orEmpty(),
                            assignedFloorName = updatedShift.assignedFloorName.ifBlank { employee?.assignedFloorName.orEmpty() },
                            contactNumber = employee?.contactNumber.orEmpty(),
                            updatedAt = nowWallMs
                        )
                    )
                }

                officeDao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = prefs.activeEmployeeCode ?: updatedShift.employeeCode,
                        action = "AUTO_SHIFT_EXIT",
                        detail = "Shift (${updatedShift.id.take(8)}) already completed on $triggerAction. Automatically ended Staff Mode and switched back to personal home launcher.",
                        severity = "INFO"
                    )
                )
                vault.saveDutyLockCheckpoint(active = false, shiftId = null)
                vault.clearSession()
                ShiftAutoExitScheduler.cancel(appContext)
                KvDevicePolicyController.releaseDeviceOwnerPolicyFromBackground(
                    context = appContext,
                    switchToPersonalHome = true
                )
                return false
            }

            vault.saveDutyLockCheckpoint(
                active = true,
                shiftId = updatedShift.id,
                durationMinutes = updatedShift.configuredShiftDurationMinutes,
                wallCheckpointMs = nowWallMs
            )

            // Reschedule automatic background shift exit for the remaining shift time
            if (autoExitEval.remainingMillis > 0L) {
                ShiftAutoExitScheduler.scheduleForShift(
                    context = appContext,
                    session = updatedShift,
                    remainingDelayMs = autoExitEval.remainingMillis
                )
            }

            val shouldEnforce = policy.shouldEnforceRestrictions(
                activeWorkplaceMode = modeConfig.activeMode,
                emergencyUnlocked = updatedShift.emergencyUnlocked
            )
            if (shouldEnforce) {
                val allowedApps = officeDao.getAllowedAppsSnapshot()
                KvDevicePolicyController.reapplyPersistentDeviceOwnerPolicy(
                    context = appContext,
                    allowedApps = allowedApps,
                    policy = policy,
                    activeRole = UserRole.EMPLOYEE
                )
            } else {
                StaffNotificationGuard.deactivate(appContext)
            }

            officeDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = prefs.activeEmployeeCode ?: updatedShift.employeeCode,
                    action = "BOOT_RECOVERY_LOCK_RESTORED",
                    detail = "Device reboot/recovery ($triggerAction) detected during active Duty Mode shift (${updatedShift.id.take(8)}). Reboot #$rebootCount. Duty restrictions ${if (shouldEnforce) "re-applied" else "deferred by mode/policy"}.",
                    severity = "HIGH"
                )
            )
        } else {
            KioskLauncherController.enableHomeLauncherComponent(appContext)
        }

        val launchIntent = KioskLauncherController.createWorkLauncherIntent(
            context = appContext,
            freshStaffLogin = true
        )
        runCatching { appContext.startActivity(launchIntent) }
        return true
    }
}
