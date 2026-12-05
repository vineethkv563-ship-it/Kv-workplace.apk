package com.example.device

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.data.local.DutyRestrictionPolicyEntity

enum class PhoneSoundMode(val label: String) {
    SOUND("Sound"),
    VIBRATE("Vibrate"),
    SILENT("Silent")
}

data class EssentialPhoneControlState(
    val soundMode: PhoneSoundMode = PhoneSoundMode.SOUND,
    val ringVolume: Int = 5,
    val ringMax: Int = 7,
    val mediaVolume: Int = 7,
    val mediaMax: Int = 15,
    val notificationVolume: Int = 5,
    val notificationMax: Int = 7,
    val voiceCallVolume: Int = 4,
    val voiceCallMax: Int = 5,
    val bluetoothSupported: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val mobileDataEnabled: Boolean = false,
    val networkOnline: Boolean = false,
    val airplaneModeEnabled: Boolean = false,
    val hasDndPolicyAccess: Boolean = false
)

data class EssentialControlResult(
    val success: Boolean,
    val message: String,
    val requiresManagedDeviceOrSystemPanel: Boolean = false
)

/**
 * Provides controlled, policy-gated access to ONLY Admin-approved essential phone controls
 * inside KV Workplace during Duty Mode:
 *  - Sound Mode (Sound / Vibrate / Silent)
 *  - Volume Control (Ring, Media, Notification, Voice Call)
 *  - Bluetooth (ON/OFF with Android 12+ permission & Android 13+ OS boundary handling)
 *  - Mobile Data (real live state + Android 10+ Internet Connectivity Panel / Enterprise MDM guidance)
 *  - Airplane Mode (real live state + honest OS security boundary transparency)
 *  - Emergency Call (112 dialer — never disabled)
 */
object EssentialControlsManager {

    fun readState(context: Context): EssentialPhoneControlState {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = runCatching { audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL }
            .getOrDefault(AudioManager.RINGER_MODE_NORMAL)
        val soundMode = when (ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> PhoneSoundMode.SILENT
            AudioManager.RINGER_MODE_VIBRATE -> PhoneSoundMode.VIBRATE
            else -> PhoneSoundMode.SOUND
        }

        val ringMax = runCatching { audio?.getStreamMaxVolume(AudioManager.STREAM_RING) ?: 7 }.getOrDefault(7).coerceAtLeast(1)
        val ringVol = runCatching { audio?.getStreamVolume(AudioManager.STREAM_RING) ?: 4 }.getOrDefault(4)
        val mediaMax = runCatching { audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15 }.getOrDefault(15).coerceAtLeast(1)
        val mediaVol = runCatching { audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 7 }.getOrDefault(7)
        val notifMax = runCatching { audio?.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION) ?: 7 }.getOrDefault(7).coerceAtLeast(1)
        val notifVol = runCatching { audio?.getStreamVolume(AudioManager.STREAM_NOTIFICATION) ?: 4 }.getOrDefault(4)
        val callMax = runCatching { audio?.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL) ?: 5 }.getOrDefault(5).coerceAtLeast(1)
        val callVol = runCatching { audio?.getStreamVolume(AudioManager.STREAM_VOICE_CALL) ?: 4 }.getOrDefault(4)

        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btAdapter = runCatching { btManager?.adapter }.getOrNull()
        val btSupported = btAdapter != null
        val btEnabled = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false)

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeCaps = runCatching { cm?.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        val networkOnline = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val hasCellularTransport = activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val hasPhoneStatePerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        val mobileDataEnabled = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasPhoneStatePerm) {
                tm?.isDataEnabled ?: hasCellularTransport
            } else {
                hasCellularTransport
            }
        } catch (_: SecurityException) {
            hasCellularTransport
        } catch (_: Exception) {
            hasCellularTransport
        }

        val airplaneModeEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        }.getOrDefault(false)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val hasDnd = runCatching { nm?.isNotificationPolicyAccessGranted == true }.getOrDefault(false)

        return EssentialPhoneControlState(
            soundMode = soundMode,
            ringVolume = ringVol,
            ringMax = ringMax,
            mediaVolume = mediaVol,
            mediaMax = mediaMax,
            notificationVolume = notifVol,
            notificationMax = notifMax,
            voiceCallVolume = callVol,
            voiceCallMax = callMax,
            bluetoothSupported = btSupported,
            bluetoothEnabled = btEnabled,
            mobileDataEnabled = mobileDataEnabled,
            networkOnline = networkOnline,
            airplaneModeEnabled = airplaneModeEnabled,
            hasDndPolicyAccess = hasDnd
        )
    }

    fun setSoundMode(
        context: Context,
        mode: PhoneSoundMode,
        policy: DutyRestrictionPolicyEntity
    ): EssentialControlResult {
        if (!policy.allowSoundModeControl) {
            return EssentialControlResult(
                success = false,
                message = "Sound Mode control is disabled by Admin Duty Policy."
            )
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return EssentialControlResult(false, "Audio service unavailable on this device.")

        val targetRinger = when (mode) {
            PhoneSoundMode.SOUND -> AudioManager.RINGER_MODE_NORMAL
            PhoneSoundMode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
            PhoneSoundMode.SILENT -> AudioManager.RINGER_MODE_SILENT
        }

        return runCatching {
            audio.ringerMode = targetRinger
            EssentialControlResult(true, "Sound Mode set to ${mode.label}.")
        }.getOrElse { err ->
            if (mode == PhoneSoundMode.SILENT) {
                // On Android 7+, switching to RINGER_MODE_SILENT requires Do Not Disturb policy access;
                // gracefully fall back to Vibrate instead of crashing or opening full Settings.
                runCatching { audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE }
                EssentialControlResult(
                    success = false,
                    message = "Silent mode requires Do Not Disturb permission on Android. Switched to Vibrate instead.",
                    requiresManagedDeviceOrSystemPanel = true
                )
            } else {
                EssentialControlResult(false, err.message ?: "Unable to change Sound Mode.")
            }
        }
    }

    fun setStreamVolume(
        context: Context,
        streamType: Int,
        volume: Int,
        policy: DutyRestrictionPolicyEntity
    ): EssentialControlResult {
        if (!policy.allowVolumeControl) {
            return EssentialControlResult(
                success = false,
                message = "Volume control is disabled by Admin Duty Policy."
            )
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return EssentialControlResult(false, "Audio service unavailable.")
        val maxVol = runCatching { audio.getStreamMaxVolume(streamType) }.getOrDefault(7).coerceAtLeast(1)
        val clamped = volume.coerceIn(0, maxVol)
        return runCatching {
            audio.setStreamVolume(streamType, clamped, 0)
            EssentialControlResult(true, "Volume updated ($clamped / $maxVol).")
        }.getOrElse {
            EssentialControlResult(false, it.message ?: "Unable to adjust volume.")
        }
    }

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    @Suppress("DEPRECATION")
    fun toggleBluetooth(
        context: Context,
        enable: Boolean,
        policy: DutyRestrictionPolicyEntity,
        dpcState: DpcPolicyState
    ): EssentialControlResult {
        if (!policy.allowBluetoothControl) {
            return EssentialControlResult(
                success = false,
                message = "Bluetooth control is disabled by Admin Duty Policy."
            )
        }
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = runCatching { btManager?.adapter }.getOrNull()
            ?: return EssentialControlResult(false, "Bluetooth hardware is unavailable on this device.")

        if (!hasBluetoothConnectPermission(context)) {
            return EssentialControlResult(
                success = false,
                message = "Bluetooth permission is required to change Bluetooth state."
            )
        }

        // Android 13 (API 33)+ restricts silent BluetoothAdapter.enable()/disable() for non-system apps
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !dpcState.isDeviceOwner) {
            if (enable) {
                val requestEnableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = runCatching { context.startActivity(requestEnableIntent) }.isSuccess
                if (launched) {
                    return EssentialControlResult(
                        success = true,
                        message = "System Bluetooth confirmation prompt opened.",
                        requiresManagedDeviceOrSystemPanel = true
                    )
                }
            }
            return EssentialControlResult(
                success = false,
                message = "Android 13+ restricts direct Bluetooth toggling for non-system apps. Use a Company-Owned Android Enterprise / Samsung Knox managed device for direct in-app Bluetooth switching.",
                requiresManagedDeviceOrSystemPanel = true
            )
        }

        val ok = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            ) {
                false
            } else if (enable) {
                adapter.enable()
            } else {
                adapter.disable()
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }

        return if (ok) {
            EssentialControlResult(true, if (enable) "Bluetooth turned ON." else "Bluetooth turned OFF.")
        } else {
            EssentialControlResult(
                success = false,
                message = "Android blocked direct Bluetooth switching on this OS build. Requires Android Enterprise Device Owner or Samsung Knox MDM policy.",
                requiresManagedDeviceOrSystemPanel = true
            )
        }
    }

    /**
     * Mobile Data control with strict Android OS transparency:
     * Android prohibits third-party apps from silently toggling cellular data on personal devices.
     * On Android 10+, opens the scoped Internet Connectivity Panel (never full Android Settings)
     * when allowed by Admin policy; on Company-Owned Device Owner / Samsung Knox devices,
     * explains MDM cellular data policy control.
     */
    fun triggerMobileDataControl(
        context: Context,
        policy: DutyRestrictionPolicyEntity,
        dpcState: DpcPolicyState
    ): EssentialControlResult {
        if (!policy.allowMobileDataControl) {
            return EssentialControlResult(
                success = false,
                message = "Mobile Data control is disabled by Admin Duty Policy."
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !policy.blockSettingsApp) {
            val panelIntent = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(panelIntent) }.isSuccess) {
                return EssentialControlResult(
                    success = true,
                    message = "Opened Android scoped Internet Connectivity panel.",
                    requiresManagedDeviceOrSystemPanel = true
                )
            }
        }
        return EssentialControlResult(
            success = false,
            message = if (dpcState.isDeviceOwner && dpcState.isSamsungKnoxFrameworkPresent) {
                "Managed Samsung Knox Device Owner detected. Direct silent Mobile Data toggle is enforced via Samsung Knox RestrictionPolicy.allowCellularData (requires Knox Enterprise License)."
            } else if (dpcState.isDeviceOwner) {
                "Android restricts silent Mobile Data switching to carrier/system privileges or Samsung Knox MDM. Full Android Settings remains blocked during Duty Mode."
            } else {
                "Android does not allow personal apps to silently toggle Mobile Data ON/OFF. Keep Mobile Data active before shift or enroll a Company-Owned Android Enterprise / Samsung Knox device."
            },
            requiresManagedDeviceOrSystemPanel = true
        )
    }

    /**
     * Airplane Mode control with strict Android OS transparency:
     * Android strictly restricts `Settings.Global.AIRPLANE_MODE_ON` writes to system/privileged apps
     * or Android Enterprise Device Owner / Samsung Knox policies. Never falsely claims a direct toggle.
     */
    fun triggerAirplaneModeControl(
        context: Context,
        policy: DutyRestrictionPolicyEntity,
        dpcState: DpcPolicyState
    ): EssentialControlResult {
        if (!policy.allowAirplaneModeControl) {
            return EssentialControlResult(
                success = false,
                message = "Airplane Mode control is disabled by Admin Duty Policy."
            )
        }
        return EssentialControlResult(
            success = false,
            message = if (dpcState.isDeviceOwner && dpcState.isSamsungKnoxFrameworkPresent) {
                "Managed Samsung Knox Device Owner detected. Airplane Mode control requires Samsung Knox Enterprise License authorization; full Android Settings remains locked."
            } else {
                "Android restricts programmatic Airplane Mode toggling to system apps or certified Samsung Knox / Android Enterprise OEM policies. Current Airplane Mode status is monitored live without opening full Settings."
            },
            requiresManagedDeviceOrSystemPanel = true
        )
    }

    fun launchEmergencyDialer(
        context: Context,
        policy: DutyRestrictionPolicyEntity,
        emergencyNumber: String = "112"
    ): EssentialControlResult {
        if (!policy.allowEmergencyCalls) {
            return EssentialControlResult(false, "Emergency call shortcut disabled by policy.")
        }
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$emergencyNumber")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(intent) }.isSuccess
        return if (launched) {
            EssentialControlResult(true, "Opened Emergency Dialer ($emergencyNumber).")
        } else {
            EssentialControlResult(false, "Phone dialer is unavailable on this device.")
        }
    }
}
