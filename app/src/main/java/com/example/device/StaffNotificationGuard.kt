package com.example.device

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.example.data.local.UserRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Live observable telemetry for Staff Mode Notification Blocking & Application Access Shield.
 *
 * Policy Guarantee:
 * - Automatic Do Not Disturb (DND) is NEVER activated by KV Workplace (`isDndSuppressionActive` is
 *   always `false`). Incoming calls ring, vibrate, and show normally per device settings.
 */
data class StaffNotificationGuardState(
    val isStaffModeBlockingActive: Boolean = false,
    val isNotificationListenerEnabled: Boolean = false,
    val isListenerServiceConnected: Boolean = false,
    val isDndSuppressionActive: Boolean = false,
    val isIncomingCallsAlwaysAllowed: Boolean = true,
    val approvedPackageCount: Int = 0,
    val blockedNotificationsCount: Int = 0,
    val lastBlockedPackage: String? = null,
    val lastBlockedAtMs: Long? = null
) {
    /** True when OS-level notification interception is actively suppressing unauthorized apps. */
    val isActiveProtectionOperational: Boolean
        get() = isStaffModeBlockingActive && (isNotificationListenerEnabled || isListenerServiceConnected)
}

/**
 * Thread-safe controller for Staff Mode Notification Blocking & Application Access Restrictions.
 *
 * Security & Role Isolation Contract:
 * - Applies EXCLUSIVELY while a Staff member (`UserRole.EMPLOYEE`) is actively logged into
 *   KV Workplace with Staff Mode restrictions enforced.
 * - NEVER activates for `UserRole.ADMIN`, `UserRole.SUPER_ADMIN`, `UserRole.SUPERVISOR`,
 *   or signed-out sessions. Any non-employee role immediately disarms the guard and restores
 *   normal Android notification delivery.
 * - NEVER activates Android Do Not Disturb (DND) or alters the device's ringer/vibration/call
 *   alert settings. Incoming calls from supervisors, managers, and authorized contacts always
 *   ring and vibrate normally.
 * - Blocks unauthorized third-party app notifications (WhatsApp, Instagram, Facebook, etc.),
 *   preventing tap-to-open escapes, inline quick replies, shortcuts, and pop-ups without DND.
 */
object StaffNotificationGuard {

    /** Explicitly guarantees KV Workplace never automatically activates Do Not Disturb (DND). */
    const val AUTOMATIC_DND_ENABLED: Boolean = false

    private const val PREFS_NAME = "kv_staff_notification_guard_prefs"
    private const val KEY_IS_ACTIVE = "is_staff_blocking_active"
    private const val KEY_ACTIVE_ROLE = "active_role"
    private const val KEY_APPROVED_PACKAGES = "approved_packages"
    private const val KEY_BLOCKED_COUNT = "blocked_count"
    private const val KEY_LEGACY_SAVED_INTERRUPTION_FILTER = "saved_interruption_filter"
    private const val NO_SAVED_FILTER = -1

    /**
     * Essential OS telecom, dialer, in-call UI, and clock packages always permitted so incoming
     * phone calls and system alarms are NEVER suppressed or hidden during Staff Mode.
     */
    val ESSENTIAL_SYSTEM_NOTIFICATION_PACKAGES: Set<String> = setOf(
        "com.android.server.telecom",
        "com.android.phone",
        "com.android.incallui",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.incallui",
        "com.samsung.android.dialer",
        "com.oplus.dialer",
        "com.oneplus.dialer",
        "com.vivo.dialer",
        "com.asus.dialer",
        "com.android.deskclock",
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage"
    )

    private val _state = MutableStateFlow(StaffNotificationGuardState())
    val state: StateFlow<StaffNotificationGuardState> = _state.asStateFlow()

    @Volatile
    private var liveServiceRef: StaffNotificationBlockerService? = null

    /**
     * Pure deterministic policy check — strictly enforces Staff-only scope, call preservation,
     * and allowlist rules without relying on DND.
     *
     * Returns `true` ONLY when:
     * 1. Staff Mode blocking is actively armed,
     * 2. Active role is strictly `UserRole.EMPLOYEE`,
     * 3. Notification is NOT an incoming/ongoing call (`Notification.CATEGORY_CALL`) or alarm,
     * 4. Notification source package is not KV Workplace itself,
     * 5. Notification source package is not an essential telecom/dialer/alarm component, AND
     * 6. Notification source package is not in the Admin-approved corporate allowlist.
     */
    fun shouldBlockNotification(
        isStaffModeBlockingActive: Boolean,
        activeRole: String?,
        sourcePackage: String?,
        hostPackage: String,
        approvedPackages: Set<String>,
        notificationCategory: String? = null
    ): Boolean {
        if (!isStaffModeBlockingActive) return false
        if (activeRole != UserRole.EMPLOYEE) return false
        // Incoming & active phone calls and system alarms must ALWAYS remain noticeable
        if (notificationCategory == Notification.CATEGORY_CALL ||
            notificationCategory == Notification.CATEGORY_ALARM
        ) {
            return false
        }
        val pkg = sourcePackage?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (pkg == hostPackage) return false
        if (pkg in ESSENTIAL_SYSTEM_NOTIFICATION_PACKAGES) return false
        if (pkg in approvedPackages) return false
        return true
    }

    /**
     * Arms Staff Mode notification blocking strictly for `UserRole.EMPLOYEE`.
     * For Admin, Super Admin, Supervisor, or disabled notification policy, immediately disarms.
     * Never activates DND or alters call ringtone/vibration settings.
     */
    fun activateForStaffMode(
        context: Context,
        role: String?,
        approvedPackages: Collection<String>,
        blockNotifications: Boolean
    ) {
        val appContext = context.applicationContext
        if (role != UserRole.EMPLOYEE || !blockNotifications) {
            deactivate(appContext)
            return
        }

        val normalizedAllowed = buildSet {
            add(appContext.packageName)
            addAll(ESSENTIAL_SYSTEM_NOTIFICATION_PACKAGES)
            approvedPackages
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { add(it) }
        }

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val wasAlreadyActive = prefs.getBoolean(KEY_IS_ACTIVE, false)
        val existingCount = if (wasAlreadyActive) prefs.getInt(KEY_BLOCKED_COUNT, 0) else 0
        prefs.edit()
            .putBoolean(KEY_IS_ACTIVE, true)
            .putString(KEY_ACTIVE_ROLE, UserRole.EMPLOYEE)
            .putStringSet(KEY_APPROVED_PACKAGES, normalizedAllowed)
            .putInt(KEY_BLOCKED_COUNT, existingCount)
            .apply()

        val listenerEnabled = isNotificationListenerEnabled(appContext)
        _state.update {
            it.copy(
                isStaffModeBlockingActive = true,
                isNotificationListenerEnabled = listenerEnabled,
                isDndSuppressionActive = false,
                isIncomingCallsAlwaysAllowed = true,
                approvedPackageCount = normalizedAllowed.size,
                blockedNotificationsCount = existingCount
            )
        }

        liveServiceRef?.onGuardPolicyChanged(isActive = true)
    }

    /**
     * Completely disarms Staff Mode notification blocking and restores standard Android
     * notification delivery. Always called on Automatic Shift Exit, Shift Logout, Emergency Unlock,
     * Festival Mode release, and whenever Admin, Super Admin, or Supervisor is active.
     */
    fun deactivate(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_IS_ACTIVE, false)
            .putString(KEY_ACTIVE_ROLE, "")
            .remove(KEY_APPROVED_PACKAGES)
            .putInt(KEY_BLOCKED_COUNT, 0)
            .apply()

        val listenerEnabled = isNotificationListenerEnabled(appContext)
        _state.update {
            it.copy(
                isStaffModeBlockingActive = false,
                isNotificationListenerEnabled = listenerEnabled,
                isDndSuppressionActive = false,
                isIncomingCallsAlwaysAllowed = true,
                approvedPackageCount = 0,
                blockedNotificationsCount = 0,
                lastBlockedPackage = null,
                lastBlockedAtMs = null
            )
        }

        liveServiceRef?.onGuardPolicyChanged(isActive = false)
    }

    /** Refreshes whether Android Notification Access is currently granted to KV Workplace. */
    fun refreshStatus(context: Context): StaffNotificationGuardState {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isActive = prefs.getBoolean(KEY_IS_ACTIVE, false) &&
            prefs.getString(KEY_ACTIVE_ROLE, "") == UserRole.EMPLOYEE
        val allowed = prefs.getStringSet(KEY_APPROVED_PACKAGES, emptySet()).orEmpty()
        val count = prefs.getInt(KEY_BLOCKED_COUNT, 0)
        val listenerEnabled = isNotificationListenerEnabled(appContext)

        _state.update {
            it.copy(
                isStaffModeBlockingActive = isActive,
                isNotificationListenerEnabled = listenerEnabled,
                isListenerServiceConnected = liveServiceRef != null,
                isDndSuppressionActive = false,
                isIncomingCallsAlwaysAllowed = true,
                approvedPackageCount = allowed.size,
                blockedNotificationsCount = count
            )
        }
        return _state.value
    }

    /** Checks persisted state directly (safe across cold service restarts). */
    fun shouldBlockPackage(
        context: Context,
        sourcePackage: String?,
        notificationCategory: String? = null
    ): Boolean {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isActive = prefs.getBoolean(KEY_IS_ACTIVE, false)
        val activeRole = prefs.getString(KEY_ACTIVE_ROLE, null)
        val approved = prefs.getStringSet(KEY_APPROVED_PACKAGES, emptySet()).orEmpty()
        return shouldBlockNotification(
            isStaffModeBlockingActive = isActive,
            activeRole = activeRole,
            sourcePackage = sourcePackage,
            hostPackage = appContext.packageName,
            approvedPackages = approved,
            notificationCategory = notificationCategory
        )
    }

    /** Returns true ONLY if Staff Mode notification blocking is currently armed. */
    fun isBlockingActive(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_IS_ACTIVE, false) &&
            prefs.getString(KEY_ACTIVE_ROLE, null) == UserRole.EMPLOYEE
    }

    /** Triggers an immediate sweep of all active unauthorized notifications if connected. */
    fun requestSweep(context: Context) {
        if (isBlockingActive(context)) {
            liveServiceRef?.sweepUnauthorizedNotifications()
        }
    }

    internal fun attachService(service: StaffNotificationBlockerService) {
        liveServiceRef = service
        _state.update {
            it.copy(
                isListenerServiceConnected = true,
                isNotificationListenerEnabled = true,
                isDndSuppressionActive = false
            )
        }
    }

    internal fun detachService(service: StaffNotificationBlockerService) {
        if (liveServiceRef === service) {
            liveServiceRef = null
        }
        _state.update {
            it.copy(
                isListenerServiceConnected = false,
                isDndSuppressionActive = false
            )
        }
    }

    internal fun recordBlockedNotification(context: Context, packageName: String) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextCount = prefs.getInt(KEY_BLOCKED_COUNT, 0) + 1
        prefs.edit().putInt(KEY_BLOCKED_COUNT, nextCount).apply()

        _state.update {
            it.copy(
                blockedNotificationsCount = nextCount,
                lastBlockedPackage = packageName,
                lastBlockedAtMs = System.currentTimeMillis()
            )
        }
    }

    /**
     * One-time migration cleanup: if an older KV Workplace version saved a prior interruption filter
     * before automatic DND was removed, return it once so the service can restore normal calls and
     * clear the legacy key permanently.
     */
    internal fun consumeLegacySavedInterruptionFilter(context: Context): Int? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getInt(KEY_LEGACY_SAVED_INTERRUPTION_FILTER, NO_SAVED_FILTER)
        if (saved == NO_SAVED_FILTER) return null
        prefs.edit().remove(KEY_LEGACY_SAVED_INTERRUPTION_FILTER).apply()
        return saved
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        return runCatching {
            NotificationManagerCompat
                .getEnabledListenerPackages(context.applicationContext)
                .contains(context.packageName)
        }.getOrDefault(false)
    }

    fun createNotificationListenerSettingsIntent(): Intent {
        return Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
