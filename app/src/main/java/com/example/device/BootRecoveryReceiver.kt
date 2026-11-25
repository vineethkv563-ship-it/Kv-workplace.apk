package com.example.device

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.WorkLauncherActivity
import com.example.data.local.SecureVault
import com.example.data.local.UserRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Recovers an active Office OS employee session safely after device restart or app update.
 * Uses standard Android BOOT_COMPLETED / MY_PACKAGE_REPLACED broadcast without background hacks.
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

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val vault = SecureVault(context.applicationContext)
                val prefs = vault.getSnapshot()
                if (!prefs.activeUserId.isNullOrBlank() && prefs.activeRole == UserRole.EMPLOYEE) {
                    KioskLauncherController.enableHomeLauncherComponent(context.applicationContext)
                    if (KioskLauncherController.isDefaultHomeLauncher(context.applicationContext)) {
                        val launchIntent = Intent(context.applicationContext, WorkLauncherActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        runCatching { context.applicationContext.startActivity(launchIntent) }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
