package com.example.device

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.os.UserManager

data class DevicePostureSnapshot(
    val deviceModel: String,
    val manufacturer: String,
    val androidVersion: String,
    val apiLevel: Int,
    val securityPatch: String,
    val isWorkProfile: Boolean,
    val isScreenLockSecured: Boolean,
    val isStorageEncrypted: Boolean,
    val activeDeviceAdminsCount: Int,
    val complianceStatus: String,
    val complianceNotes: List<String>
)

/**
 * Inspects real Android Enterprise BYOD Work Profile and OS security posture.
 */
class WorkProfileInspector(private val context: Context) {

    fun inspect(): DevicePostureSnapshot {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager

        val isManagedProfile = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                userManager?.isManagedProfile == true
            } else {
                val activeAdmins = dpm?.activeAdmins.orEmpty()
                activeAdmins.any { admin -> dpm?.isProfileOwnerApp(admin.packageName) == true }
            }
        }.getOrDefault(false)

        val isScreenLockSecured = runCatching {
            keyguard?.isDeviceSecure == true
        }.getOrDefault(false)

        val encryptionStatus = runCatching {
            dpm?.storageEncryptionStatus ?: DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED
        }.getOrDefault(DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED)

        val isEncrypted = encryptionStatus == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE ||
            encryptionStatus == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER ||
            encryptionStatus == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY

        val activeAdminsCount = runCatching { dpm?.activeAdmins?.size ?: 0 }.getOrDefault(0)
        val securityPatch = Build.VERSION.SECURITY_PATCH ?: "Unknown"

        val notes = mutableListOf<String>()
        if (!isManagedProfile) {
            notes += "Running in personal BYOD space; enroll in Android Enterprise Work Profile for isolated work container."
        } else {
            notes += "Verified inside Android Enterprise Managed Work Profile."
        }
        if (!isScreenLockSecured) {
            notes += "Configure PIN, Pattern, or Biometric screen lock to meet corporate BYOD baseline."
        }
        if (!isEncrypted) {
            notes += "Device storage encryption status could not be confirmed."
        }

        val complianceStatus = when {
            isManagedProfile && isScreenLockSecured && isEncrypted -> "COMPLIANT"
            isScreenLockSecured || isEncrypted -> "ATTENTION"
            else -> "NON_COMPLIANT"
        }

        return DevicePostureSnapshot(
            deviceModel = Build.MODEL ?: "Android Device",
            manufacturer = (Build.MANUFACTURER ?: "Unknown").replaceFirstChar { it.uppercase() },
            androidVersion = "Android ${Build.VERSION.RELEASE}",
            apiLevel = Build.VERSION.SDK_INT,
            securityPatch = securityPatch,
            isWorkProfile = isManagedProfile,
            isScreenLockSecured = isScreenLockSecured,
            isStorageEncrypted = isEncrypted,
            activeDeviceAdminsCount = activeAdminsCount,
            complianceStatus = complianceStatus,
            complianceNotes = notes
        )
    }
}
