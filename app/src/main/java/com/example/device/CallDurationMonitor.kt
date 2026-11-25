package com.example.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CompletedNativeCall(
    val direction: String,
    val startedAt: Long,
    val endedAt: Long,
    val durationSeconds: Long
)

data class TelephonyMonitorState(
    val isListening: Boolean = false,
    val hasPhoneStatePermission: Boolean = false,
    val currentCallStateLabel: String = "IDLE",
    val activeCallStartedAt: Long? = null,
    val lastDetectedDirection: String = "OUTBOUND"
)

/**
 * Privacy-first native Android dialer call-duration monitor.
 * Uses Android TelephonyManager state transitions (RINGING / OFFHOOK -> IDLE)
 * to measure call duration ONLY. No audio recording, no phone numbers stored.
 */
class CallDurationMonitor(private val context: Context) {

    private val telephonyManager: TelephonyManager? =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    private val _state = MutableStateFlow(
        TelephonyMonitorState(hasPhoneStatePermission = hasPhoneStatePermission())
    )
    val state: StateFlow<TelephonyMonitorState> = _state.asStateFlow()

    private var onCallCompleted: ((CompletedNativeCall) -> Unit)? = null
    private var lastRawState: Int = TelephonyManager.CALL_STATE_IDLE
    private var sawRingingBeforeOffhook: Boolean = false
    private var callOffhookTimestamp: Long? = null

    private var modernCallback: TelephonyCallback? = null

    @Suppress("DEPRECATION")
    private var legacyListener: PhoneStateListener? = null

    fun hasPhoneStatePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun refreshPermissionStatus() {
        _state.value = _state.value.copy(hasPhoneStatePermission = hasPhoneStatePermission())
    }

    fun startMonitoring(onCompleted: (CompletedNativeCall) -> Unit): Boolean {
        refreshPermissionStatus()
        val tm = telephonyManager ?: return false
        if (!hasPhoneStatePermission()) {
            return false
        }
        if (_state.value.isListening) {
            onCallCompleted = onCompleted
            return true
        }
        onCallCompleted = onCompleted

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleTelephonyStateChange(state)
                    }
                }
                modernCallback = callback
                tm.registerTelephonyCallback(context.mainExecutor, callback)
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        // Deliberately ignore phoneNumber to strictly preserve BYOD privacy
                        handleTelephonyStateChange(state)
                    }
                }
                legacyListener = listener
                @Suppress("DEPRECATION")
                tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
            _state.value = _state.value.copy(
                isListening = true,
                hasPhoneStatePermission = true,
                currentCallStateLabel = "MONITORING (IDLE)"
            )
            true
        }.getOrDefault(false)
    }

    fun stopMonitoring() {
        val tm = telephonyManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                modernCallback?.let { tm.unregisterTelephonyCallback(it) }
                modernCallback = null
            } else {
                @Suppress("DEPRECATION")
                legacyListener?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
                legacyListener = null
            }
        }
        callOffhookTimestamp = null
        sawRingingBeforeOffhook = false
        _state.value = _state.value.copy(
            isListening = false,
            currentCallStateLabel = "IDLE",
            activeCallStartedAt = null
        )
    }

    private fun handleTelephonyStateChange(newState: Int) {
        val now = System.currentTimeMillis()
        when (newState) {
            TelephonyManager.CALL_STATE_RINGING -> {
                sawRingingBeforeOffhook = true
                _state.value = _state.value.copy(
                    currentCallStateLabel = "INCOMING RINGING",
                    lastDetectedDirection = "INBOUND"
                )
            }

            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (callOffhookTimestamp == null) {
                    callOffhookTimestamp = now
                }
                val direction = if (sawRingingBeforeOffhook) "INBOUND" else "OUTBOUND"
                _state.value = _state.value.copy(
                    currentCallStateLabel = "IN CALL ($direction)",
                    activeCallStartedAt = callOffhookTimestamp,
                    lastDetectedDirection = direction
                )
            }

            TelephonyManager.CALL_STATE_IDLE -> {
                val startedAt = callOffhookTimestamp
                if (lastRawState == TelephonyManager.CALL_STATE_OFFHOOK && startedAt != null) {
                    val durationSec = ((now - startedAt) / 1000L).coerceAtLeast(1L)
                    val direction = if (sawRingingBeforeOffhook) "INBOUND" else "OUTBOUND"
                    onCallCompleted?.invoke(
                        CompletedNativeCall(
                            direction = direction,
                            startedAt = startedAt,
                            endedAt = now,
                            durationSeconds = durationSec
                        )
                    )
                }
                callOffhookTimestamp = null
                sawRingingBeforeOffhook = false
                _state.value = _state.value.copy(
                    currentCallStateLabel = if (_state.value.isListening) "MONITORING (IDLE)" else "IDLE",
                    activeCallStartedAt = null
                )
            }
        }
        lastRawState = newState
    }

    companion object {
        /**
         * Opens the existing native Android phone dialer (zero extra permissions).
         */
        fun launchNativeDialer(context: Context, optionalNumber: String = ""): Boolean {
            return runCatching {
                val uri = if (optionalNumber.isBlank()) {
                    Uri.parse("tel:")
                } else {
                    Uri.parse("tel:${Uri.encode(optionalNumber.trim())}")
                }
                val intent = Intent(Intent.ACTION_DIAL, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}
