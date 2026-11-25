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

data class KioskLockStatus(
    val isHomeComponentEnabled: Boolean,
    val isDefaultHomeLauncher: Boolean,
    val isLockTaskActive: Boolean
)

/**
 * Controls KV Workplace's real Android Home Launcher (CATEGORY_HOME) and Lock Task (Kiosk) mode.
 *
 * CRITICAL STABILITY DESIGN:
 * - WorkLauncherActivity stays permanently enabled (`android:enabled="true"`) in AndroidManifest.xml.
 * - We NEVER repeatedly toggle `setComponentEnabledSetting` during active sessions because disabling
 *   a CATEGORY_HOME component forces Android to revoke RoleManager.ROLE_HOME and causes SystemUI
 *   reloads/flickering.
 * - Pressing Android Home from Camera, Gallery, Phone, Contacts, or any approved corporate app
 *   delivers `ACTION_MAIN + CATEGORY_HOME` directly to the singleTask `WorkLauncherActivity` via
 *   `onNewIntent`, restoring the exact active launcher screen without recreation or logout.
 */
object KioskLauncherController {

    private fun launcherComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, WorkLauncherActivity::class.java)

    fun enableHomeLauncherComponent(context: Context) {
        runCatching {
            val pm = context.packageManager
            val comp = launcherComponent(context)
            val current = pm.getComponentEnabledSetting(comp)
            if (current != PackageManager.COMPONENT_ENABLED_STATE_ENABLED &&
                current != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            ) {
                pm.setComponentEnabledSetting(
                    comp,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    /**
     * Explicit user-initiated restore of personal system home screen AFTER Shift Logout.
     * Opens Android Default Home App settings so BYOD users can switch back to their personal
     * launcher outside work hours without losing Office OS Home capability during work shifts.
     */
    fun openSystemHomeChooserSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_HOME_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun isHomeComponentEnabled(context: Context): Boolean {
        return runCatching {
            val state = context.packageManager.getComponentEnabledSetting(launcherComponent(context))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }.getOrDefault(true)
    }

    fun isDefaultHomeLauncher(context: Context): Boolean {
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
     * Transitions from MainActivity to the persistent singleTask WorkLauncherActivity once on login.
     * Avoids FLAG_ACTIVITY_CLEAR_TASK destruction loops when WorkLauncherActivity is already alive.
     */
    fun openWorkLauncher(activity: Activity) {
        enableHomeLauncherComponent(activity)
        val intent = Intent(activity, WorkLauncherActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        activity.startActivity(intent)
        activity.finish()
    }

    fun exitWorkLauncherToLogin(activity: Activity) {
        stopKioskLockTask(activity)
        val intent = Intent(activity, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        activity.startActivity(intent)
        activity.finish()
    }
}
