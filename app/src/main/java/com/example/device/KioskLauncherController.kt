package com.example.device

import android.app.Activity
import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.example.MainActivity
import com.example.WorkLauncherActivity
import java.util.UUID

data class KioskLockStatus(
    val isHomeComponentEnabled: Boolean,
    val isDefaultHomeLauncher: Boolean,
    val isLockTaskActive: Boolean
)

/**
 * Controls KV Workplace's Android Home Launcher (`WorkHomeAlias` -> `WorkLauncherActivity`)
 * and Lock Task (Kiosk) mode cleanly across repeated login and logout cycles.
 *
 * Architectural Lifecycle Guarantees:
 * - `WorkLauncherActivity` itself is ALWAYS kept enabled in `PackageManager` so launching it from
 *   `MainActivity`, `BootRecoveryReceiver`, or notifications NEVER races with `setComponentEnabledSetting`
 *   or fails after logout and re-login.
 * - Only the dedicated `<activity-alias android:name=".WorkHomeAlias">` (which owns the
 *   `CATEGORY_HOME + CATEGORY_DEFAULT` intent filter) is enabled during active Staff Mode and
 *   disabled on logout / shift completion.
 * - Disabling `WorkHomeAlias` immediately releases Android `ROLE_HOME` / Home routing back to the
 *   user's personal Android home launcher without breaking `WorkLauncherActivity` for subsequent logins.
 */
object KioskLauncherController {

    const val WORK_HOME_ALIAS_CLASS_NAME = "com.example.WorkHomeAlias"
    const val EXTRA_FRESH_STAFF_LOGIN = "kv_fresh_staff_login"
    const val EXTRA_LAUNCH_NONCE = "kv_launch_nonce"

    fun homeAliasComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, WORK_HOME_ALIAS_CLASS_NAME)

    fun launcherActivityComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, WorkLauncherActivity::class.java)

    /**
     * Self-heals and guarantees `WorkLauncherActivity` itself is always enabled (important both for
     * fresh installs and upgrades from builds that previously disabled `WorkLauncherActivity`).
     */
    fun ensureLauncherActivityEnabled(context: Context) {
        runCatching {
            val pm = context.packageManager
            val activityComp = launcherActivityComponent(context)
            val current = pm.getComponentEnabledSetting(activityComp)
            if (current == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                current == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
            ) {
                pm.setComponentEnabledSetting(
                    activityComp,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    /**
     * Enables KV Workplace's `WorkHomeAlias` (`CATEGORY_HOME`) component for an active Staff Mode
     * session while ensuring `WorkLauncherActivity` itself is enabled.
     */
    fun enableHomeLauncherComponent(context: Context) {
        ensureLauncherActivityEnabled(context)
        runCatching {
            val pm = context.packageManager
            val aliasComp = homeAliasComponent(context)
            val current = pm.getComponentEnabledSetting(aliasComp)
            if (current != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(
                    aliasComp,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    /**
     * Disables ONLY KV Workplace's `WorkHomeAlias` (`CATEGORY_HOME`) component when Staff Mode ends
     * so Android immediately releases `ROLE_HOME` / default launcher routing back to the device's
     * personal Android home launcher while keeping `WorkLauncherActivity` permanently launchable
     * for the next login.
     */
    fun disableHomeLauncherComponent(context: Context) {
        ensureLauncherActivityEnabled(context)
        runCatching {
            val pm = context.packageManager
            val aliasComp = homeAliasComponent(context)
            val current = pm.getComponentEnabledSetting(aliasComp)
            if (current != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(
                    aliasComp,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    /**
     * Resolves an explicit Intent for the device's personal Android home launcher (excluding
     * KV Workplace itself), falling back to the standard `ACTION_MAIN + CATEGORY_HOME` intent.
     */
    fun resolvePersonalHomeLauncherIntent(context: Context): Intent {
        val baseHomeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        val personalActivity = runCatching {
            val candidates = context.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY
            )
            candidates.firstOrNull { resolveInfo ->
                val pkg = resolveInfo.activityInfo?.packageName
                !pkg.isNullOrBlank() && pkg != context.packageName && pkg != "android"
            }
        }.getOrNull()

        if (personalActivity?.activityInfo != null) {
            baseHomeIntent.component = ComponentName(
                personalActivity.activityInfo.packageName,
                personalActivity.activityInfo.name
            )
        }
        return baseHomeIntent
    }

    /**
     * Automatically exits Staff Mode, releases the `WorkHomeAlias` HOME launcher component, and
     * switches the device directly back to the personal Android home launcher.
     */
    fun switchBackToPersonalHomeLauncher(activity: Activity) {
        stopKioskLockTask(activity)
        disableHomeLauncherComponent(activity)
        val personalHomeIntent = resolvePersonalHomeLauncherIntent(activity)
        runCatching { activity.startActivity(personalHomeIntent) }
        runCatching { activity.finishAndRemoveTask() }.onFailure {
            runCatching { activity.finish() }
        }
    }

    /**
     * Background-safe variant used by WorkManager (`ShiftAutoExitWorker`) and `BootRecoveryReceiver`
     * when a shift expires while the app is backgrounded or the phone reboots after shift end.
     */
    fun switchBackToPersonalHomeLauncherFromBackground(context: Context) {
        val appContext = context.applicationContext
        disableHomeLauncherComponent(appContext)
        val personalHomeIntent = resolvePersonalHomeLauncherIntent(appContext)
        runCatching { appContext.startActivity(personalHomeIntent) }
    }

    fun openSystemHomeChooserSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_HOME_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Returns true strictly when `WorkHomeAlias` is explicitly enabled (`WorkHomeAlias` defaults
     * to `android:enabled="false"` in AndroidManifest.xml so `DEFAULT` means disabled).
     */
    fun isHomeComponentEnabled(context: Context): Boolean {
        return runCatching {
            val state = context.packageManager.getComponentEnabledSetting(homeAliasComponent(context))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }.getOrDefault(false)
    }

    fun isDefaultHomeLauncher(context: Context): Boolean {
        if (!isHomeComponentEnabled(context)) return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = context.getSystemService(RoleManager::class.java)
                if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    return roleManager.isRoleHeld(RoleManager.ROLE_HOME)
                }
            }
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName == context.packageName
        }.getOrDefault(false)
    }

    fun isLockTaskActive(context: Context): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val state = am?.lockTaskModeState ?: ActivityManager.LOCK_TASK_MODE_NONE
            state != ActivityManager.LOCK_TASK_MODE_NONE
        }.getOrDefault(false)
    }

    fun getStatus(context: Context): KioskLockStatus = KioskLockStatus(
        isHomeComponentEnabled = isHomeComponentEnabled(context),
        isDefaultHomeLauncher = isDefaultHomeLauncher(context),
        isLockTaskActive = isLockTaskActive(context)
    )

    fun createRequestDefaultHomeIntent(context: Context): Intent {
        enableHomeLauncherComponent(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                return roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME)
            }
        }
        return Intent(Settings.ACTION_HOME_SETTINGS)
    }

    fun startKioskLockTask(activity: Activity): Boolean {
        return runCatching {
            if (!isLockTaskActive(activity)) {
                activity.startLockTask()
            }
            true
        }.getOrDefault(false)
    }

    fun stopKioskLockTask(activity: Activity) {
        runCatching {
            if (isLockTaskActive(activity)) {
                activity.stopLockTask()
            }
        }
    }

    /**
     * Builds a fresh launch Intent for `WorkLauncherActivity` carrying a unique login nonce so
     * `onNewIntent` always reinitializes launcher state cleanly across repeated login/logout cycles.
     */
    fun createWorkLauncherIntent(
        context: Context,
        freshStaffLogin: Boolean = true
    ): Intent = Intent(context.applicationContext, WorkLauncherActivity::class.java).apply {
        addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        putExtra(EXTRA_FRESH_STAFF_LOGIN, freshStaffLogin)
        putExtra(EXTRA_LAUNCH_NONCE, UUID.randomUUID().toString())
    }

    /**
     * Transitions cleanly from `MainActivity` to `WorkLauncherActivity` on every Staff login.
     * Enables `WorkHomeAlias` while guaranteeing `WorkLauncherActivity` is always enabled,
     * and finishes `MainActivity` ONLY if `WorkLauncherActivity` starts successfully.
     */
    fun openWorkLauncher(activity: Activity): Boolean {
        enableHomeLauncherComponent(activity)
        val intent = createWorkLauncherIntent(activity, freshStaffLogin = true)
        val launched = runCatching {
            activity.startActivity(intent)
            true
        }.getOrDefault(false)
        if (launched) {
            activity.finish()
        }
        return launched
    }

    fun exitWorkLauncherToLogin(activity: Activity) {
        stopKioskLockTask(activity)
        disableHomeLauncherComponent(activity)
        val intent = Intent(activity, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        runCatching { activity.startActivity(intent) }
        runCatching { activity.finishAndRemoveTask() }.onFailure {
            runCatching { activity.finish() }
        }
    }
}
