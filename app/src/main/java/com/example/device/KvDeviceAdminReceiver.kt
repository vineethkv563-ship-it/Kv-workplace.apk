package com.example.device

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Android Enterprise Device Policy Controller (DPC) Admin Receiver for KV Workplace.
 * Enables Device Owner / Profile Owner Lock Task Mode, persistent Home screen binding,
 * status bar lockdown, and corporate app allowlisting.
 */
class KvDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "KV Workplace Device Policy Controller enabled")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.i(TAG, "KV Workplace Device Policy Controller disabled")
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        val dpm = getManager(context)
        val admin = getComponentName(context)
        runCatching {
            dpm.setProfileName(admin, "KV Workplace")
            dpm.setProfileEnabled(admin)
        }
        Log.i(TAG, "KV Workplace Work Profile provisioning completed")
    }

    override fun onLockTaskModeEntering(context: Context, intent: Intent, pkg: String) {
        super.onLockTaskModeEntering(context, intent, pkg)
        Log.i(TAG, "KV Workplace DPC entered Lock Task Mode for package: $pkg")
    }

    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        super.onLockTaskModeExiting(context, intent)
        Log.i(TAG, "KV Workplace DPC exited Lock Task Mode")
    }

    companion object {
        private const val TAG = "KvDeviceAdminReceiver"

        fun getComponentName(context: Context): ComponentName =
            ComponentName(context.applicationContext, KvDeviceAdminReceiver::class.java)
    }
}
