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
            officeDao.updateAttendance(
                activeShift.copy(
                    accumulatedDutyMsBeforeReboot = updatedAccumulated,
                    clockInElapsedRealtimeMs = nowElapsedMs
                )
            )
            vault.saveDutyLockCheckpoint(
                active = true,
                shiftId = activeShift.id,
                durationMinutes = activeShift.configuredShiftDurationMinutes,
                wallCheckpointMs = nowWallMs
            )

            val shouldEnforce = policy.shouldEnforceRestrictions(
                activeWorkplaceMode = modeConfig.activeMode,
                emergencyUnlocked = activeShift.emergencyUnlocked
            )
            if (shouldEnforce) {
                val allowedApps = officeDao.getAllowedAppsSnapshot()
                KvDevicePolicyController.reapplyPersistentDeviceOwnerPolicy(appContext, allowedApps, policy)
            } else {
                StaffNotificationGuard.deactivate(appContext)
            }

            officeDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = prefs.activeEmployeeCode ?: activeShift.employeeCode,
                    action = "BOOT_RECOVERY_LOCK_RESTORED",
                    detail = "Device reboot/recovery ($triggerAction) detected during active Duty Mode shift (${activeShift.id.take(8)}). Reboot #$rebootCount. Duty restrictions ${if (shouldEnforce) "re-applied" else "deferred by mode/policy"}.",
                    severity = "HIGH"
                )
            )
        } else {
            KioskLauncherController.enableHomeLauncherComponent(appContext)
        }

        val launchIntent = Intent(appContext, WorkLauncherActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { appContext.startActivity(launchIntent) }
        return true
    }
}
