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
 * for KV Workplace Duty Hours Phone Restrictions.
 *
 * When provisioned as Company-Owned Android Enterprise Device Owner (Dedicated Device):
 *  - Binds WorkLauncherActivity as persistent preferred HOME screen (blocks system home escape)
 *  - Locks Lock Task features to `LOCK_TASK_FEATURE_SYSTEM_INFO` only (blocks Home, Recents, Notifications, Global Actions)
 *  - Disables notification panel & Quick Settings shade (`setStatusBarDisabled(true)`)
 *  - Blocks lock-screen notification shortcuts (`setKeyguardDisabledFeatures(KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS)`)
 *  - Suspends Android Settings, Play Store, browsers, YouTube, Instagram & social/media apps (`setPackagesSuspended`)
 *  - Prevents uninstalling KV Workplace (`setUninstallBlocked`), clearing app data/cache/force-stop (`DISALLOW_APPS_CONTROL`),
 *    and system date/time tampering (`DISALLOW_CONFIG_DATE_TIME` + `setAutoTimeEnabled`)
 *  - Blocks safe boot, adding users, physical USB media, floating windows (`DISALLOW_CREATE_WINDOWS`), and unknown installs
 *  - Always preserves Android Telecom & Emergency Dialer packages so emergency calls remain accessible
 *
 * On personal BYOD devices without Device Owner provisioning:
 *  - Honestly reports personal-device Android OS boundaries (cannot silently block system notification shade,
 *    uninstall, or system Airplane Mode / Mobile Data without Device Owner or Samsung Knox MDM enrollment)
 *  - Applies Screen Pinning / Default Home Launcher guard, monotonic clock-tamper detection, and in-app navigation locks.
 */
object KvDevicePolicyController {

    /**
     * Unauthorized consumer, social, browser, app-store, and settings packages suspended via DPC
     * `setPackagesSuspended` during Duty Mode (unless explicitly whitelisted by Admin).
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
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.snapchat.android",
        "com.twitter.android",
        "com.twitter.android.lite",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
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
     * Essential emergency & telecom packages kept accessible so emergency calling is never disabled.
     */
    val EMERGENCY_TELECOM_PACKAGES = listOf(
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.android.emergency",
        "com.google.android.dialer",
        "com.samsung.android.dialer"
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
        if (policy.blockClockTampering) {
            list.add(UserManager.DISALLOW_CONFIG_DATE_TIME)
        }
        return list
    }

    private val allManagedUserRestrictions = listOf(
        UserManager.DISALLOW_SAFE_BOOT,
        UserManager.DISALLOW_ADD_USER,
        UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
        UserManager.DISALLOW_APPS_CONTROL,
        UserManager.DISALLOW_UNINSTALL_APPS,
        UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
        UserManager.DISALLOW_CREATE_WINDOWS,
        UserManager.DISALLOW_CONFIG_DATE_TIME
    )

    private fun dpm(context: Context): DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    private fun adminComponent(context: Context): ComponentName =
        KvDeviceAdminReceiver.getComponentName(context)

    private fun workLauncherComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, WorkLauncherActivity::class.java)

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
                "Company-Owned Device Owner + Samsung Knox detected. Full OS lockdown active: notification shade, Quick Settings, Recents, Settings, unauthorized apps, uninstall, clear-data, and clock tampering are enforced at the OS level."
            isDeviceOwner ->
                "Android Enterprise Device Owner active. Full OS lockdown active: notification panel, Quick Settings, Recents, Settings, unauthorized apps, uninstall, clear-data, and date/time tampering are blocked."
            isProfileOwner ->
                "Work Profile Owner active. Work apps are isolated and Lock Task allowlist is managed; full status-bar and device-wide Quick Settings lockdown requires Dedicated Device Owner provisioning."
            else ->
                "Personal BYOD device (non-Device Owner). App-level Duty Mode guard, Screen Pinning, monotonic shift-lock timer, and Essential Phone Controls are active. OS-level notification shade blocking, Settings lockdown, and silent Mobile Data/Airplane Mode control require a company-owned Android Enterprise Device Owner or Samsung Knox enrolled device."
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
                "Enable KV Workplace Device Policy Controller to enforce Duty Hours phone restrictions and allow only approved work apps until authorized shift logout."
            )
        }
    }

    /**
     * Resolves concrete Android package names for KV Workplace, every Admin-enabled corporate app,
     * and emergency telecom packages so emergency calling is never disabled.
     */
    fun resolveApprovedPackages(
        context: Context,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity()
    ): List<String> {
        val pm = context.packageManager
        val packages = linkedSetOf(context.packageName)

        if (policy.allowEmergencyCalls) {
            packages.addAll(EMERGENCY_TELECOM_PACKAGES)
        }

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
     * so restrictions are re-applied before the user can interact with the launcher or Settings.
     */
    fun reapplyPersistentDeviceOwnerPolicy(
        context: Context,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity
    ): DpcPolicyState {
        KioskLauncherController.enableHomeLauncherComponent(context)
        applyDevicePolicyCore(context, allowedApps, policy)
        return inspectState(context, allowedApps, policy)
    }

    /**
     * Enforces full DPC Duty Mode lockdown upon Staff Login / Duty Mode activation.
     */
    fun enforceKioskPolicy(
        activity: Activity,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity()
    ): DpcPolicyState {
        KioskLauncherController.enableHomeLauncherComponent(activity)
        applyDevicePolicyCore(activity, allowedApps, policy)

        val manager = dpm(activity)
        if (manager != null && runCatching { manager.isLockTaskPermitted(activity.packageName) }.getOrDefault(false)) {
            KioskLauncherController.startKioskLockTask(activity)
        }

        return inspectState(activity, allowedApps, policy)
    }

    private fun applyDevicePolicyCore(
        context: Context,
        allowedApps: List<AllowedAppEntity>,
        policy: DutyRestrictionPolicyEntity
    ) {
        val approvedPackages = resolveApprovedPackages(context, allowedApps, policy)

        // Arm Staff-Mode-only OS Notification Shield (works on both Device Owner and BYOD phones)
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
                manager.setStatusBarDisabled(admin, policy.blockNotificationShade)
            }
            runCatching {
                // Completely suppress lock-screen notifications, inline replies, and tap-to-open shortcuts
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
     * Reverses all DPC Duty Mode restrictions cleanly upon authorized Shift Logout,
     * Admin Emergency Unlock (local or remote), or Festival Mode release (with `exitToLogin = false`).
     */
    fun releaseKioskPolicy(
        activity: Activity,
        exitToLogin: Boolean = true
    ) {
        StaffNotificationGuard.deactivate(activity)
        KioskLauncherController.stopKioskLockTask(activity)

        val manager = dpm(activity)
        val admin = adminComponent(activity)
        val isDeviceOwner = runCatching { manager?.isDeviceOwnerApp(activity.packageName) == true }.getOrDefault(false)
        val isProfileOwner = runCatching { manager?.isProfileOwnerApp(activity.packageName) == true }.getOrDefault(false)

        if (manager != null && (isDeviceOwner || isProfileOwner)) {
            runCatching {
                manager.setPackagesSuspended(admin, BLOCKED_CONSUMER_PACKAGES.toTypedArray(), false)
            }
            runCatching {
                manager.setLockTaskPackages(admin, emptyArray())
            }
        }

        if (manager != null && isDeviceOwner) {
            runCatching {
                manager.clearPackagePersistentPreferredActivities(admin, activity.packageName)
            }
            runCatching {
                manager.setStatusBarDisabled(admin, false)
            }
            runCatching {
                manager.setKeyguardDisabledFeatures(admin, DevicePolicyManager.KEYGUARD_DISABLE_FEATURES_NONE)
            }
            runCatching {
                manager.setUninstallBlocked(admin, activity.packageName, false)
            }
            allManagedUserRestrictions.forEach { restriction ->
                runCatching { manager.clearUserRestriction(admin, restriction) }
            }
        }

        if (exitToLogin) {
            KioskLauncherController.exitWorkLauncherToLogin(activity)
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
