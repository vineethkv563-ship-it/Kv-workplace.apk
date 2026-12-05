package com.example.device

import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * OS-level Android NotificationListenerService that enforces strict Staff Mode notification
 * suppression across WhatsApp, Instagram, Facebook, social media, messaging, and all
 * unauthorized third-party applications — WITHOUT activating Do Not Disturb (DND).
 *
 * Security & Reachability Guarantees:
 * - Intercepts and immediately cancels unauthorized notifications the instant they arrive,
 *   preventing heads-up pop-ups, floating bubbles, inline quick replies (`RemoteInput`),
 *   notification shortcuts, and tap-to-open app escapes from the Android notification shade.
 * - Snoozes persistent/ongoing unauthorized notifications (API 26+) so third-party apps cannot
 *   pin shortcut notifications in the panel to bypass KV Workplace restrictions.
 * - NEVER activates Android Do Not Disturb (DND) or alters call ringtone/vibration settings.
 * - Incoming phone calls (`Notification.CATEGORY_CALL` and telecom/dialer packages) always
 *   ring, vibrate, and display normally so staff remain reachable by supervisors and managers.
 * - Strictly inactive during Admin Mode, Super Admin Mode, Supervisor Mode, and signed-out states.
 */
class StaffNotificationBlockerService : NotificationListenerService() {

    private companion object {
        const val ONGOING_SNOOZE_DURATION_MS = 60 * 60 * 1000L // 1 hour
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        StaffNotificationGuard.attachService(this)
        // One-time cleanup if an older build previously left a saved DND filter on the device
        restoreLegacyInterruptionFilterIfNeeded()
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
        val category = runCatching { sbn.notification?.category }.getOrNull()
        if (!StaffNotificationGuard.shouldBlockPackage(applicationContext, sbn.packageName, category)) {
            return
        }
        suppressSingleNotification(sbn)
    }

    internal fun onGuardPolicyChanged(isActive: Boolean) {
        if (isActive) {
            // Never activate DND; immediately clear all unauthorized notifications from the panel.
            sweepUnauthorizedNotifications()
        }
    }

    internal fun sweepUnauthorizedNotifications() {
        if (!StaffNotificationGuard.isBlockingActive(applicationContext)) return
        val currentNotifications = runCatching { activeNotifications }.getOrNull() ?: return
        currentNotifications.forEach { sbn ->
            val category = runCatching { sbn.notification?.category }.getOrNull()
            if (StaffNotificationGuard.shouldBlockPackage(applicationContext, sbn.packageName, category)) {
                suppressSingleNotification(sbn)
            }
        }
    }

    private fun suppressSingleNotification(sbn: StatusBarNotification) {
        var suppressed = false

        // 1. Immediately cancel the notification so staff cannot tap it, reply inline, or use quick actions.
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

    private fun restoreLegacyInterruptionFilterIfNeeded() {
        runCatching {
            val legacyPrior = StaffNotificationGuard.consumeLegacySavedInterruptionFilter(applicationContext)
            if (legacyPrior != null && legacyPrior != INTERRUPTION_FILTER_UNKNOWN) {
                requestInterruptionFilter(legacyPrior)
            }
        }
    }
}
