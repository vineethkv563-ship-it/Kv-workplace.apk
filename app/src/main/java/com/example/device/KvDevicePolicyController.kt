package com.example.device

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.UserManager
import android.provider.ContactsContract
import android.provider.MediaStore
import com.example.WorkLauncherActivity
import com.example.data.local.AllowedAppEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.UserRole
import com.example.data.local.WorkAppKey

data class DpcPolicyState(
    val isDeviceOwner: Boolean = false,
    val isProfileOwner: Boolean = false,
    val isDeviceAdminActive: Boolean = false,
    val isLockTaskPermitted: Boolean = false,
    val isLockTaskActive: Boolean = false,
    val isDefaultHomeLauncher: Boolean = false,
    val isSamsungDevice: Boolean = false,
    val isSamsungKnoxFrameworkPresent: Boolean = false,
    val isStatusBarDisabled: Boolean = false,
    val isKeyguardNotificationsBlocked: Boolean = false,
    val isUninstallBlocked: Boolean = false,
    val isClockTamperProtected: Boolean = false,
    val isDndDisabledForIncomingCalls: Boolean = true,
    val activeUserRestrictionsCount: Int = 0,
    val resolvedApprovedPackages: List<String> = emptyList(),
    val blockedPackagesCount: Int = 0,
    val provisioningCommand: String = "",
    val capabilitySummary: String = ""
) {
    val dpcModeLabel: String
        get() = when {
            isDeviceOwner && isSamsungKnoxFrameworkPresent -> "DEVICE OWNER + KNOX READY"
            isDeviceOwner -> "ANDROID ENTERPRISE DEVICE OWNER"
            isProfileOwner -> "WORK PROFILE OWNER (DPC)"
            isDeviceAdminActive -> "DEVICE ADMIN (LIMITED)"
            else -> "PERSONAL BYOD (APP-LEVEL GUARD)"
        }

    val hasFullKioskAuthority: Boolean
        get() = isDeviceOwner || isProfileOwner
}

/**
 * Real Android Enterprise Device Policy Controller (DPC) & Samsung Knox-aware enforcement engine
 * for KV Workplace Staff Mode Duty Hours Phone Restrictions.
 *
 * Role & Reachability Guarantees:
 * - Enforced EXCLUSIVELY for Staff Mode (`UserRole.EMPLOYEE`). Admin, Super Admin, and Supervisor
 *   sessions are NEVER restricted by DPC, Lock Task, status-bar blocking, or package suspension.
 * - NEVER activates Do Not Disturb (DND). Incoming phone calls from supervisors, managers, and
 *   authorized contacts always ring, vibrate, and display the native call screen normally.
 * - Blocks the Android notification panel & Quick Settings shade (`setStatusBarDisabled(true)`),
 *   lock-screen notification shortcuts & inline replies (`setKeyguardDisabledFeatures`),
 *   floating pop-ups (`DISALLOW_CREATE_WINDOWS`), Lock Task Recents/Home/Notifications
 *   (`LOCK_TASK_FEATURE_SYSTEM_INFO`), and OS-level launch of unauthorized apps (`setPackagesSuspended`)
 *   such as WhatsApp, Instagram, Facebook, browsers, Settings, and Play Store.
 * - Automatically releases all restrictions and returns the phone directly to the personal Android
 *   home launcher upon Automatic Shift Exit, Shift Logout, or Admin Emergency Unlock.
 */
object KvDevicePolicyController {

    /**
     * Unauthorized consumer, social, browser, app-store, and settings packages suspended via DPC
     * `setPackagesSuspended` during Staff Mode (unless explicitly whitelisted by Admin).
     */
    val BLOCKED_CONSUMER_PACKAGES = listOf(
        // System Settings & App Stores
        "com.android.settings",
        "com.samsung.android.settings",
        "com.android.vending",
        "com.sec.android.app.samsungapps",
        // Browsers
        "com.android.chrome",
        "com.chrome.beta",
        "com.sec.android.app.sbrowser",
        "org.mozilla.firefox",
        "com.opera.browser",
        "com.microsoft.emmx",
        "com.brave.browser",
        // Video, Social, Shopping & Messaging
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
        "com.google.android.apps.youtube.kids",
        "com.instagram.android",
        "com.instagram.barcelona",
        "com.facebook.katana",
        "com.facebook.lite",
        "com.facebook.orca",
        "com.facebook.mlite",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.snapchat.android",
        "com.twitter.android",
        "com.twitter.android.lite",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thoughtcrime.securesms",
        "com.viber.voip",
        "jp.naver.line.android",
        "com.imo.android.imoim",
        "com.truecaller",
        "in.mohalla.sharechat",
        "com.netflix.mediaclient",
        "in.startv.hotstar",
        "com.mxtech.videoplayer.ad",
        "com.reddit.frontpage",
        "com.spotify.music",
        "com.pinterest",
        "com.discord",
        "com.linkedin.android",
        "com.amazon.mShop.android.shopping",
        "com.flipkart.android"
    )

    /**
     * Essential emergency, telecom, dialer, and in-call UI packages kept allowlisted in Lock Task
     * and never suspended so incoming calls from supervisors/managers remain completely noticeable
     * and answerable during Staff Mode without DND.
     */
    val EMERGENCY_TELECOM_PACKAGES = listOf(
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.android.dialer",
        "com.android.emergency",
        "com.google.android.dialer",
        "com.samsung.android.incallui",
        "com.samsung.android.dialer",
        "com.oplus.dialer",
        "com.oneplus.dialer",
        "com.vivo.dialer",
        "com.asus.dialer"
    )

    private fun buildKioskUserRestrictions(policy: DutyRestrictionPolicyEntity): List<String> {
        val list = mutableListOf(
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
            UserManager.DISALLOW_APPS_CONTROL,
            UserManager.DISALLOW_UNINSTALL_APPS,
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            UserManager.DISALLOW_CREATE_WINDOWS
        )
        if (policy.blockClockTampering && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            list.add(UserManager.DISALLOW_CONFIG_DATE_TIME)
        }
        return list
    }

    private fun allManagedUserRestrictions(): List<String> = buildList {
        add(UserManager.DISALLOW_SAFE_BOOT)
        add(UserManager.DISALLOW_ADD_USER)
        add(UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)
        add(UserManager.DISALLOW_APPS_CONTROL)
        add(UserManager.DISALLOW_UNINSTALL_APPS)
        add(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        add(UserManager.DISALLOW_CREATE_WINDOWS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            add(UserManager.DISALLOW_CONFIG_DATE_TIME)
        }
    }

    private fun dpm(context: Context): DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    private fun adminComponent(context: Context): ComponentName =
        KvDeviceAdminReceiver.getComponentName(context)

    private fun workLauncherComponent(context: Context): ComponentName =
        KioskLauncherController.homeAliasComponent(context)

    /** Pure role check ensuring DPC restrictions apply strictly to Staff Mode. */
    fun isRoleSubjectToStaffRestrictions(role: String?): Boolean = role == UserRole.EMPLOYEE

    fun isSamsungHardware(): Boolean =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true) ||
            Build.BRAND.equals("samsung", ignoreCase = true)

    fun isSamsungKnoxFrameworkAvailable(): Boolean {
        if (!isSamsungHardware()) return false
        return runCatching {
            Class.forName("com.samsung.android.knox.EnterpriseDeviceManager")
            true
        }.getOrDefault(false)
    }

    fun getProvisioningCommand(context: Context): String {
        val pkg = context.packageName
        val receiver = KvDeviceAdminReceiver::class.java.name
        return "adb shell dpm set-device-owner $pkg/$receiver"
    }

    fun inspectState(
        context: Context,
        allowedApps: List<AllowedAppEntity> = emptyList(),
        policy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity()
    ): DpcPolicyState {
        val manager = dpm(context)
        val admin = adminComponent(context)
        val isDeviceOwner = runCatching { manager?.isDeviceOwnerApp(context.packageName) == true }.getOrDefault(false)
        val isProfileOwner = runCatching { manager?.isProfileOwnerApp(context.packageName) == true }.getOrDefault(false)
        val isAdminActive = runCatching { manager?.isAdminActive(admin) == true }.getOrDefault(false)
        val isLockTaskPermitted = runCatching { manager?.isLockTaskPermitted(context.packageName) == true }.getOrDefault(false)
        val isSamsung = isSamsungHardware()
        val isKnoxPresent = isSamsungKnoxFrameworkAvailable()
        val approved = resolveApprovedPackages(context, allowedApps, policy)
        val blocked = computePackagesToSuspend(approved, policy)
        val uninstallBlocked = if (isDeviceOwner) {
            runCatching { manager?.isUninstallBlocked(admin, context.packageName) == true }.getOrDefault(false)
        } else {
            false
        }
        val restrictionsList = buildKioskUserRestrictions(policy)

        val capabilitySummary = when {
            isDeviceOwner && isKnoxPresent ->
                "Company-Owned Device Owner + Samsung Knox active. Notification panel, Quick Settings, Recents, Settings, floating pop-ups, and unauthorized apps are blocked at the OS level WITHOUT DND so incoming calls ring normally."
            isDeviceOwner ->
                "Android Enterprise Device Owner active. Notification panel, Quick Settings, Recents, Settings, floating pop-ups, and unauthorized apps are blocked WITHOUT DND so incoming calls ring and vibrate normally."
            isProfileOwner ->
                "Work Profile Owner active. Work apps are isolated and Lock Task allowlist is managed; full status-bar lockdown requires Dedicated Device Owner provisioning. Incoming calls remain completely unrestricted."
            else ->
                "Personal BYOD device (non-Device Owner). Staff Mode Notification Shield, Screen Pinning, and monotonic shift timer are active WITHOUT DND so incoming calls ring normally. Full OS status-bar lockdown requires Android Enterprise Device Owner enrollment."
        }

        return DpcPolicyState(
            isDeviceOwner = isDeviceOwner,
            isProfileOwner = isProfileOwner,
            isDeviceAdminActive = isAdminActive,
            isLockTaskPermitted = isLockTaskPermitted,
            isLockTaskActive = KioskLauncherController.isLockTaskActive(context),
            isDefaultHomeLauncher = KioskLauncherController.isDefaultHomeLauncher(context),
            isSamsungDevice = isSamsung,
            isSamsungKnoxFrameworkPresent = isKnoxPresent,
            isStatusBarDisabled = isDeviceOwner && policy.restrictionsEnabled && policy.blockNotificationShade,
            isKeyguardNotificationsBlocked = isDeviceOwner && policy.restrictionsEnabled && policy.blockNotificationShade,
            isUninstallBlocked = uninstallBlocked,
            isClockTamperProtected = policy.blockClockTampering,
            isDndDisabledForIncomingCalls = true,
            activeUserRestrictionsCount = if (isDeviceOwner && policy.restrictionsEnabled) restrictionsList.size else 0,
            resolvedApprovedPackages = approved,
            blockedPackagesCount = blocked.size,
            provisioningCommand = getProvisioningCommand(context),
            capabilitySummary = capabilitySummary
        )
    }

    fun createActivateDeviceAdminIntent(context: Context): Intent {
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(context))
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Enable KV Workplace Device Policy Controller to restrict the notification panel and unauthorized apps during Staff Mode while keeping incoming phone calls active."
            )
        }
    }

    /**
     * Resolves concrete Android package names for KV Workplace, every Admin-enabled corporate app,
     * and essential telecom/dialer packages so incoming calls are always noticeable and answerable.
     */
    fun resolveApprovedPackages(
        context: Context,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity()
    ): List<String> {
        val pm = context.packageManager
        val packages = linkedSetOf(context.packageName)

        // Always keep telecom & in-call UI accessible so incoming calls from supervisors/managers
        // remain noticeable and answerable during Staff Mode without DND.
        packages.addAll(EMERGENCY_TELECOM_PACKAGES)

        allowedApps.filter { it.isEnabled }.forEach { app ->
            if (app.packageName.isNotBlank()) {
                packages.add(app.packageName.trim())
            }
            val probeIntents = probeIntentsForAppKey(app.appKey)
            for (intent in probeIntents) {
                val resolved = runCatching {
                    pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                }.getOrNull()
                val pkg = resolved?.activityInfo?.packageName
                if (!pkg.isNullOrBlank() && pkg != "android") {
                    packages.add(pkg)
                }
            }
            if (app.appKey == WorkAppKey.CALL) {
                packages.addAll(EMERGENCY_TELECOM_PACKAGES)
            }
        }
        return packages.toList()
    }

    fun computePackagesToSuspend(
        approvedPackages: List<String>,
        policy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity()
    ): List<String> {
        val allowedSet = approvedPackages.toSet()
        return BLOCKED_CONSUMER_PACKAGES.filter { pkg ->
            if (pkg in allowedSet) return@filter false
            if (!policy.blockSettingsApp && (pkg == "com.android.settings" || pkg == "com.samsung.android.settings")) {
                return@filter false
            }
            true
        }
    }

    /**
     * Updates the OS Lock Task package allowlist and suspended unauthorized apps immediately
     * when Admin toggles any app or Duty Restriction policy option.
     */
    fun syncLockTaskAllowlist(
        context: Context,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity()
    ): Boolean {
        val manager = dpm(context) ?: return false
        val admin = adminComponent(context)
        val isDeviceOwner = runCatching { manager.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
        val isProfileOwner = runCatching { manager.isProfileOwnerApp(context.packageName) }.getOrDefault(false)
        if (!isDeviceOwner && !isProfileOwner) return false

        val approved = resolveApprovedPackages(context, allowedApps, policy)
        val toSuspend = computePackagesToSuspend(approved, policy)
        val toUnsuspend = BLOCKED_CONSUMER_PACKAGES.filterNot { it in toSuspend }

        if (StaffNotificationGuard.isBlockingActive(context)) {
            StaffNotificationGuard.activateForStaffMode(
                context = context,
                role = UserRole.EMPLOYEE,
                approvedPackages = approved,
                blockNotifications = policy.blockNotificationShade
            )
        }

        return runCatching {
            manager.setLockTaskPackages(admin, approved.toTypedArray())
            if (toUnsuspend.isNotEmpty()) {
                manager.setPackagesSuspended(admin, toUnsuspend.toTypedArray(), false)
            }
            if (toSuspend.isNotEmpty()) {
                manager.setPackagesSuspended(admin, toSuspend.toTypedArray(), true)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Context-only Device Owner enforcement used by BootRecoveryReceiver immediately after reboot
     * strictly for active Staff Mode (`UserRole.EMPLOYEE`) sessions.
     */
    fun reapplyPersistentDeviceOwnerPolicy(
        context: Context,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity,
        activeRole: String? = UserRole.EMPLOYEE
    ): DpcPolicyState {
        if (!isRoleSubjectToStaffRestrictions(activeRole)) {
            releaseDeviceOwnerPolicyFromBackground(context, switchToPersonalHome = false)
            return inspectState(context, allowedApps, policy)
        }
        KioskLauncherController.enableHomeLauncherComponent(context)
        applyDevicePolicyCore(context, allowedApps, policy, activeRole)
        return inspectState(context, allowedApps, policy)
    }

    /**
     * Enforces full DPC Staff Mode lockdown strictly for `UserRole.EMPLOYEE`.
     * Never activates DND; keeps incoming calls noticeable while blocking the notification panel
     * and unauthorized third-party apps.
     */
    fun enforceKioskPolicy(
        activity: Activity,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity(),
        activeRole: String? = UserRole.EMPLOYEE
    ): DpcPolicyState {
        if (!isRoleSubjectToStaffRestrictions(activeRole)) {
            releaseKioskPolicy(activity, exitToLogin = false, switchToPersonalHome = false)
            return inspectState(activity, allowedApps, policy)
        }
        KioskLauncherController.enableHomeLauncherComponent(activity)
        applyDevicePolicyCore(activity, allowedApps, policy, activeRole)

        val manager = dpm(activity)
        if (manager != null && runCatching { manager.isLockTaskPermitted(activity.packageName) }.getOrDefault(false)) {
            KioskLauncherController.startKioskLockTask(activity)
        }

        return inspectState(activity, allowedApps, policy)
    }

    private fun applyDevicePolicyCore(
        context: Context,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity,
        activeRole: String?
    ) {
        if (!isRoleSubjectToStaffRestrictions(activeRole)) {
            StaffNotificationGuard.deactivate(context)
            return
        }

        val approvedPackages = resolveApprovedPackages(context, allowedApps, policy)

        // Arm Staff-Mode-only OS Notification Shield (NO DND; incoming calls always allowed)
        StaffNotificationGuard.activateForStaffMode(
            context = context,
            role = UserRole.EMPLOYEE,
            approvedPackages = approvedPackages,
            blockNotifications = policy.blockNotificationShade
        )

        val manager = dpm(context) ?: return
        val admin = adminComponent(context)
        val isDeviceOwner = runCatching { manager.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
        val isProfileOwner = runCatching { manager.isProfileOwnerApp(context.packageName) }.getOrDefault(false)

        if (isDeviceOwner || isProfileOwner) {
            val toSuspend = computePackagesToSuspend(approvedPackages, policy)

            runCatching {
                manager.setLockTaskPackages(admin, approvedPackages.toTypedArray())
            }
            runCatching {
                if (toSuspend.isNotEmpty()) {
                    manager.setPackagesSuspended(admin, toSuspend.toTypedArray(), true)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    // System info only: blocks Home, Overview/Recents, Notification panel, and Global Actions
                    val features = when {
                        policy.blockNotificationShade && policy.blockRecentApps ->
                            DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO
                        policy.blockNotificationShade ->
                            DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or
                                DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW
                        policy.blockRecentApps ->
                            DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or
                                DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS
                        else ->
                            DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or
                                DevicePolicyManager.LOCK_TASK_FEATURE_OVERVIEW
                    }
                    manager.setLockTaskFeatures(admin, features)
                }
            }
        }

        if (isDeviceOwner) {
            val homeFilter = IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            runCatching {
                manager.addPersistentPreferredActivity(admin, homeFilter, workLauncherComponent(context))
            }
            runCatching {
                // Blocks pulling down the Android notification panel & Quick Settings shade WITHOUT DND
                manager.setStatusBarDisabled(admin, policy.blockNotificationShade)
            }
            runCatching {
                // Suppresses lock-screen notification shortcuts, inline replies, and tap-to-open escapes
                val keyguardFlags = if (policy.blockNotificationShade) {
                    DevicePolicyManager.KEYGUARD_DISABLE_SECURE_NOTIFICATIONS or
                        DevicePolicyManager.KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS
                } else {
                    DevicePolicyManager.KEYGUARD_DISABLE_FEATURES_NONE
                }
                manager.setKeyguardDisabledFeatures(admin, keyguardFlags)
            }
            runCatching {
                manager.setUninstallBlocked(admin, context.packageName, true)
            }
            if (policy.blockClockTampering && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { manager.setAutoTimeEnabled(admin, true) }
            }
            buildKioskUserRestrictions(policy).forEach { restriction ->
                runCatching { manager.addUserRestriction(admin, restriction) }
            }
        }
    }

    /**
     * Releases all OS-level DPC restrictions without requiring an Activity reference.
     * Used by `ShiftAutoExitWorker` and `BootRecoveryReceiver` when a shift expires automatically.
     */
    fun releaseDeviceOwnerPolicyFromBackground(
        context: Context,
        switchToPersonalHome: Boolean = true
    ) {
        val appContext = context.applicationContext
        StaffNotificationGuard.deactivate(appContext)
        clearDeviceOwnerPoliciesCore(appContext)
        if (switchToPersonalHome) {
            KioskLauncherController.switchBackToPersonalHomeLauncherFromBackground(appContext)
        } else {
            KioskLauncherController.disableHomeLauncherComponent(appContext)
        }
    }

    /**
     * Reverses all DPC Staff Mode restrictions cleanly upon Automatic Shift Exit, Shift Logout,
     * Admin Emergency Unlock, or Festival Mode release.
     *
     * When `switchToPersonalHome = true` (default on shift completion/logout), automatically
     * disables KV Workplace's HOME launcher component and opens the personal Android home launcher
     * without requiring the staff member to tap "Off Shift / Switch Back to Personal Home App".
     */
    fun releaseKioskPolicy(
        activity: Activity,
        exitToLogin: Boolean = true,
        switchToPersonalHome: Boolean = exitToLogin
    ) {
        StaffNotificationGuard.deactivate(activity)
        KioskLauncherController.stopKioskLockTask(activity)
        clearDeviceOwnerPoliciesCore(activity)

        when {
            switchToPersonalHome -> KioskLauncherController.switchBackToPersonalHomeLauncher(activity)
            exitToLogin -> KioskLauncherController.exitWorkLauncherToLogin(activity)
        }
    }

    private fun clearDeviceOwnerPoliciesCore(context: Context) {
        val manager = dpm(context) ?: return
        val admin = adminComponent(context)
        val isDeviceOwner = runCatching { manager.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
        val isProfileOwner = runCatching { manager.isProfileOwnerApp(context.packageName) }.getOrDefault(false)

        if (isDeviceOwner || isProfileOwner) {
            runCatching {
                manager.setPackagesSuspended(admin, BLOCKED_CONSUMER_PACKAGES.toTypedArray(), false)
            }
            runCatching {
                manager.setLockTaskPackages(admin, emptyArray())
            }
        }

        if (isDeviceOwner) {
            runCatching {
                manager.clearPackagePersistentPreferredActivities(admin, context.packageName)
            }
            runCatching {
                manager.setStatusBarDisabled(admin, false)
            }
            runCatching {
                manager.setKeyguardDisabledFeatures(admin, DevicePolicyManager.KEYGUARD_DISABLE_FEATURES_NONE)
            }
            runCatching {
                manager.setUninstallBlocked(admin, context.packageName, false)
            }
            allManagedUserRestrictions().forEach { restriction ->
                runCatching { manager.clearUserRestriction(admin, restriction) }
            }
        }
    }

    private fun probeIntentsForAppKey(appKey: String): List<Intent> = when (appKey) {
        WorkAppKey.CALL -> listOf(
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))
        )

        WorkAppKey.MESSAGES -> listOf(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            Intent(Intent.ACTION_VIEW, Uri.parse("smsto:"))
        )

        WorkAppKey.CAMERA -> listOf(
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        )

        WorkAppKey.GALLERY -> listOf(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
            Intent(Intent.ACTION_VIEW).apply { type = "image/*" }
        )

        WorkAppKey.CONTACTS -> listOf(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS),
            Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
        )

        WorkAppKey.EMAIL -> listOf(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        )

        WorkAppKey.CALCULATOR -> listOf(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
        )

        WorkAppKey.BROWSER -> listOf(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
        )

        WorkAppKey.CALENDAR -> listOf(
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
        )

        else -> emptyList()
    }
}
