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
import com.example.data.local.WorkAppKey

data class DpcPolicyState(
    val isDeviceOwner: Boolean = false,
    val isProfileOwner: Boolean = false,
    val isDeviceAdminActive: Boolean = false,
    val isLockTaskPermitted: Boolean = false,
    val isLockTaskActive: Boolean = false,
    val isDefaultHomeLauncher: Boolean = false,
    val resolvedApprovedPackages: List<String> = emptyList(),
    val blockedPackagesCount: Int = 0,
    val provisioningCommand: String = ""
) {
    val dpcModeLabel: String
        get() = when {
            isDeviceOwner -> "DEVICE OWNER (FULL DPC)"
            isProfileOwner -> "PROFILE OWNER (WORK DPC)"
            isDeviceAdminActive -> "DEVICE ADMIN"
            else -> "BYOD KIOSK FALLBACK"
        }

    val hasFullKioskAuthority: Boolean
        get() = isDeviceOwner || isProfileOwner
}

/**
 * Real Android Enterprise Device Policy Controller (DPC) enforcement engine for KV Workplace.
 *
 * When provisioned as Device Owner (or Profile Owner), enforces OS-level restrictions:
 *  - Persistent preferred HOME activity bound to WorkLauncherActivity (blocks system home screen)
 *  - Dynamic Lock Task package allowlist (`setLockTaskPackages`) synced to Admin-approved corporate apps
 *  - Active package suspension (`setPackagesSuspended`) blocking YouTube, Instagram, Chrome, social & media apps
 *  - Lock Task features lockdown (`LOCK_TASK_FEATURE_SYSTEM_INFO` only; Home/Recents/Notifications blocked)
 *  - Status bar & quick settings disabled (`setStatusBarDisabled`) during active work session
 *  - Safe boot / add user / physical media restrictions during locked session
 *
 * On Staff Logout, cleanly unsuspends all personal apps, clears restrictions, and restores the system home screen.
 */
object KvDevicePolicyController {

    /**
     * High-risk consumer/social/media packages actively suspended via DPC `setPackagesSuspended`
     * during staff shifts (Chrome is also suspended unless Admin explicitly enables Browser).
     */
    val BLOCKED_CONSUMER_PACKAGES = listOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
        "com.instagram.android",
        "com.android.chrome",
        "com.chrome.beta",
        "com.facebook.katana",
        "com.facebook.orca",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.snapchat.android",
        "com.twitter.android",
        "com.whatsapp",
        "org.telegram.messenger",
        "com.netflix.mediaclient",
        "com.reddit.frontpage",
        "com.spotify.music",
        "com.android.vending"
    )

    private val kioskUserRestrictions = listOf(
        UserManager.DISALLOW_SAFE_BOOT,
        UserManager.DISALLOW_ADD_USER,
        UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA
    )

    private fun dpm(context: Context): DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager

    private fun adminComponent(context: Context): ComponentName =
        KvDeviceAdminReceiver.getComponentName(context)

    private fun workLauncherComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, WorkLauncherActivity::class.java)

    fun getProvisioningCommand(context: Context): String {
        val pkg = context.packageName
        val receiver = KvDeviceAdminReceiver::class.java.name
        return "adb shell dpm set-device-owner $pkg/$receiver"
    }

    fun inspectState(
        context: Context,
        allowedApps: List<AllowedAppEntity> = emptyList()
    ): DpcPolicyState {
        val manager = dpm(context)
        val admin = adminComponent(context)
        val isDeviceOwner = runCatching { manager?.isDeviceOwnerApp(context.packageName) == true }.getOrDefault(false)
        val isProfileOwner = runCatching { manager?.isProfileOwnerApp(context.packageName) == true }.getOrDefault(false)
        val isAdminActive = runCatching { manager?.isAdminActive(admin) == true }.getOrDefault(false)
        val isLockTaskPermitted = runCatching { manager?.isLockTaskPermitted(context.packageName) == true }.getOrDefault(false)
        val approved = resolveApprovedPackages(context, allowedApps)
        val blocked = computePackagesToSuspend(approved)

        return DpcPolicyState(
            isDeviceOwner = isDeviceOwner,
            isProfileOwner = isProfileOwner,
            isDeviceAdminActive = isAdminActive,
            isLockTaskPermitted = isLockTaskPermitted,
            isLockTaskActive = KioskLauncherController.isLockTaskActive(context),
            isDefaultHomeLauncher = KioskLauncherController.isDefaultHomeLauncher(context),
            resolvedApprovedPackages = approved,
            blockedPackagesCount = blocked.size,
            provisioningCommand = getProvisioningCommand(context)
        )
    }

    fun createActivateDeviceAdminIntent(context: Context): Intent {
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(context))
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Enable KV Workplace Device Policy Controller to restrict access to the system home screen and allow only approved corporate apps until staff logout."
            )
        }
    }

    /**
     * Resolves concrete Android package names for KV Workplace plus every Admin-enabled corporate app.
     */
    fun resolveApprovedPackages(
        context: Context,
        allowedApps: List<AllowedAppEntity>
    ): List<String> {
        val pm = context.packageManager
        val packages = linkedSetOf(context.packageName)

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
            // When Phone/Call is approved, include Android Telecom in-call UI so calls work inside Lock Task
            if (app.appKey == WorkAppKey.CALL) {
                packages.add("com.android.server.telecom")
                packages.add("com.android.incallui")
            }
        }
        return packages.toList()
    }

    private fun computePackagesToSuspend(approvedPackages: List<String>): List<String> {
        val allowedSet = approvedPackages.toSet()
        return BLOCKED_CONSUMER_PACKAGES.filterNot { it in allowedSet }
    }

    /**
     * Updates the OS Lock Task package allowlist and suspended consumer apps immediately
     * when Admin toggles any app ON/OFF.
     */
    fun syncLockTaskAllowlist(
        context: Context,
        allowedApps: List<AllowedAppEntity>
    ): Boolean {
        val manager = dpm(context) ?: return false
        val admin = adminComponent(context)
        val isDeviceOwner = runCatching { manager.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
        val isProfileOwner = runCatching { manager.isProfileOwnerApp(context.packageName) }.getOrDefault(false)
        if (!isDeviceOwner && !isProfileOwner) return false

        val approved = resolveApprovedPackages(context, allowedApps)
        val toSuspend = computePackagesToSuspend(approved)
        val toUnsuspend = BLOCKED_CONSUMER_PACKAGES.filter { it in approved }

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
     * Enforces full DPC kiosk lockdown upon Staff Login:
     * restricts system home screen, suspends YouTube/Instagram/Chrome/social apps,
     * disables status bar/recents escape, whitelists ONLY approved corporate apps,
     * and enters Android Lock Task Mode.
     */
    fun enforceKioskPolicy(
        activity: Activity,
        allowedApps: List<AllowedAppEntity>
    ): DpcPolicyState {
        KioskLauncherController.enableHomeLauncherComponent(activity)

        val manager = dpm(activity)
        val admin = adminComponent(activity)
        val isDeviceOwner = runCatching { manager?.isDeviceOwnerApp(activity.packageName) == true }.getOrDefault(false)
        val isProfileOwner = runCatching { manager?.isProfileOwnerApp(activity.packageName) == true }.getOrDefault(false)

        if (manager != null && (isDeviceOwner || isProfileOwner)) {
            val approved = resolveApprovedPackages(activity, allowedApps)
            val toSuspend = computePackagesToSuspend(approved)

            runCatching {
                manager.setLockTaskPackages(admin, approved.toTypedArray())
            }
            runCatching {
                if (toSuspend.isNotEmpty()) {
                    manager.setPackagesSuspended(admin, toSuspend.toTypedArray(), true)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    // Only show basic clock/battery info; block Home, Overview/Recents, Notifications, Global Actions
                    manager.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO)
                }
            }
        }

        if (manager != null && isDeviceOwner) {
            // Bind WorkLauncherActivity as persistent preferred HOME screen (blocks system home screen)
            val homeFilter = IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            runCatching {
                manager.addPersistentPreferredActivity(admin, homeFilter, workLauncherComponent(activity))
            }
            runCatching {
                manager.setStatusBarDisabled(admin, true)
            }
            kioskUserRestrictions.forEach { restriction ->
                runCatching { manager.addUserRestriction(admin, restriction) }
            }
        }

        // Engage true OS Lock Task Mode automatically when DPC permits it
        if (manager != null && runCatching { manager.isLockTaskPermitted(activity.packageName) }.getOrDefault(false)) {
            KioskLauncherController.startKioskLockTask(activity)
        }

        return inspectState(activity, allowedApps)
    }

    /**
     * Reverses all DPC kiosk restrictions cleanly upon Staff Logout:
     * unsuspends personal apps (YouTube, Instagram, Chrome, etc.), unlocks status bar,
     * clears persistent home binding, exits Lock Task Mode, and restores normal system Home screen.
     */
    fun releaseKioskPolicy(activity: Activity) {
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
            kioskUserRestrictions.forEach { restriction ->
                runCatching { manager.clearUserRestriction(admin, restriction) }
            }
        }

        KioskLauncherController.exitWorkLauncherToLogin(activity)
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
