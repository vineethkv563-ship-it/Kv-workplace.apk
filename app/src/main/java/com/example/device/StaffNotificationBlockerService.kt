package com.example.device

import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * OS-level Android NotificationListenerService that enforces strict Staff Mode notification
 * suppression across WhatsApp, Instagram, Facebook, social media, messaging, and all
 * unauthorized third-party applications.
 *
 * Security Guarantees:
 * - Intercepts and immediately cancels unauthorized notifications the instant they arrive,
 *   preventing heads-up pop-ups, floating bubbles, inline quick replies (`RemoteInput`),
 *   notification shortcuts, and tap-to-open app escapes from the Android notification shade.
 * - Snoozes persistent/ongoing unauthorized notifications (API 26+) so third-party apps cannot
 *   pin shortcut notifications in the panel to bypass KV Workplace restrictions.
 * - Engages OS interruption suppression (`INTERRUPTION_FILTER_ALARMS`) during active Staff Mode
 *   and cleanly restores the user's original interruption filter when Staff Mode ends.
 * - Strictly inactive during Admin Mode, Super Admin Mode, Supervisor Mode, and signed-out states.
 */
class StaffNotificationBlockerService : NotificationListenerService() {

    private companion object {
        const val ONGOING_SNOOZE_DURATION_MS = 60 * 60 * 1000L // 1 hour
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        StaffNotificationGuard.attachService(this)
        val active = StaffNotificationGuard.isBlockingActive(applicationContext)
        onGuardPolicyChanged(isActive = active)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        StaffNotificationGuard.detachService(this)
    }

    override fun onDestroy() {
        StaffNotificationGuard.detachService(this)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (!StaffNotificationGuard.shouldBlockPackage(applicationContext, sbn.packageName)) {
            return
        }
        suppressSingleNotification(sbn)
    }

    internal fun onGuardPolicyChanged(isActive: Boolean) {
        if (isActive) {
            engageInterruptionSuppression()
            sweepUnauthorizedNotifications()
        } else {
            restoreInterruptionFilter()
        }
    }

    internal fun sweepUnauthorizedNotifications() {
        if (!StaffNotificationGuard.isBlockingActive(applicationContext)) return
        val currentNotifications = runCatching { activeNotifications }.getOrNull() ?: return
        currentNotifications.forEach { sbn ->
            if (StaffNotificationGuard.shouldBlockPackage(applicationContext, sbn.packageName)) {
                suppressSingleNotification(sbn)
            }
        }
    }

    private fun suppressSingleNotification(sbn: StatusBarNotification) {
        var suppressed = false

        // 1. Immediately cancel the notification so staff cannot tap it, reply inline, or use actions.
        runCatching {
            cancelNotification(sbn.key)
            suppressed = true
        }

        // 2. For ongoing / non-clearable notifications (e.g., persistent chat/media shortcuts),
        //    also snooze them at the OS level on API 26+ so they disappear from the notification shade.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && (!sbn.isClearable || sbn.isOngoing)) {
            runCatching {
                snoozeNotification(sbn.key, ONGOING_SNOOZE_DURATION_MS)
                suppressed = true
            }
        }

        if (suppressed) {
            StaffNotificationGuard.recordBlockedNotification(applicationContext, sbn.packageName)
        }
    }

    private fun engageInterruptionSuppression() {
        runCatching {
            val currentFilter = currentInterruptionFilter
            if (currentFilter != INTERRUPTION_FILTER_ALARMS && currentFilter != INTERRUPTION_FILTER_NONE) {
                StaffNotificationGuard.savePriorInterruptionFilterIfUnset(applicationContext, currentFilter)
            }
            // Suppress heads-up popups, floating bubbles, sounds, and third-party interruptions
            // while allowing critical alarms/system safety alerts.
            requestInterruptionFilter(INTERRUPTION_FILTER_ALARMS)
            StaffNotificationGuard.updateDndSuppressionStatus(true)
        }
    }

    private fun restoreInterruptionFilter() {
        runCatching {
            val priorFilter = StaffNotificationGuard.consumeSavedInterruptionFilter(applicationContext)
            if (priorFilter != null && priorFilter != INTERRUPTION_FILTER_UNKNOWN) {
                requestInterruptionFilter(priorFilter)
            } else if (currentInterruptionFilter == INTERRUPTION_FILTER_ALARMS) {
                requestInterruptionFilter(INTERRUPTION_FILTER_ALL)
            }
            StaffNotificationGuard.updateDndSuppressionStatus(false)
        }
    }
}
