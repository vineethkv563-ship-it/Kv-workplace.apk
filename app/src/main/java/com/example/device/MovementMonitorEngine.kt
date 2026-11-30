package com.example.device

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import com.example.data.local.MovementDataAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.sqrt

data class MovementSensorSnapshot(
    val isMonitoringActive: Boolean = false,
    val lastMovementAt: Long = System.currentTimeMillis(),
    val dataAvailability: String = MovementDataAvailability.AVAILABLE,
    val sensorNote: String = "Movement monitoring idle"
)

/**
 * Privacy-preserving shift-only movement monitor.
 * Uses hardware accelerometer magnitude deltas (no audio, no personal data, no off-shift tracking).
 * Safely degrades to UNAVAILABLE or BATTERY_RESTRICTED instead of firing false inactivity alerts.
 */
class MovementMonitorEngine(private val context: Context) : SensorEventListener {

    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val powerManager: PowerManager? =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val accelerometer: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val _snapshot = MutableStateFlow(MovementSensorSnapshot())
    val snapshot: StateFlow<MovementSensorSnapshot> = _snapshot.asStateFlow()

    private var lastMagnitude: Float = SensorManager.GRAVITY_EARTH
    private var registered: Boolean = false

    fun startShiftMonitoring(nowMillis: Long = System.currentTimeMillis()) {
        val batteryRestricted = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)
        if (batteryRestricted) {
            stopMonitoringInternal()
            _snapshot.value = MovementSensorSnapshot(
                isMonitoringActive = false,
                lastMovementAt = nowMillis,
                dataAvailability = MovementDataAvailability.BATTERY_RESTRICTED,
                sensorNote = "Battery Saver active — movement monitoring paused"
            )
            return
        }

        val sm = sensorManager
        val sensor = accelerometer
        if (sm == null || sensor == null) {
            _snapshot.value = MovementSensorSnapshot(
                isMonitoringActive = false,
                lastMovementAt = nowMillis,
                dataAvailability = MovementDataAvailability.UNAVAILABLE,
                sensorNote = "Motion sensor unavailable on device"
            )
            return
        }

        if (!registered) {
            registered = runCatching {
                sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            }.getOrDefault(false)
        }

        _snapshot.value = MovementSensorSnapshot(
            isMonitoringActive = registered,
            lastMovementAt = _snapshot.value.lastMovementAt.takeIf { it > 0L } ?: nowMillis,
            dataAvailability = if (registered) MovementDataAvailability.AVAILABLE else MovementDataAvailability.UNAVAILABLE,
            sensorNote = if (registered) "Shift movement active" else "Motion sensor unavailable"
        )
    }

    fun stopShiftMonitoring() {
        stopMonitoringInternal()
        _snapshot.value = MovementSensorSnapshot(
            isMonitoringActive = false,
            lastMovementAt = System.currentTimeMillis(),
            dataAvailability = MovementDataAvailability.AVAILABLE,
            sensorNote = "Off shift (monitoring stopped)"
        )
    }

    fun recordConfirmedMovement(nowMillis: Long = System.currentTimeMillis()) {
        val current = _snapshot.value
        _snapshot.value = current.copy(
            lastMovementAt = nowMillis,
            dataAvailability = MovementDataAvailability.AVAILABLE,
            sensorNote = "Active movement detected"
        )
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.values.size < 3) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = sqrt(x * x + y * y + z * z)
        val delta = abs(magnitude - lastMagnitude)
        lastMagnitude = magnitude

        // Meaningful walking / task movement threshold (avoids micro table vibrations)
        if (delta > 0.65f) {
            val now = System.currentTimeMillis()
            val prev = _snapshot.value
            if (now - prev.lastMovementAt >= 2_000L) {
                _snapshot.value = prev.copy(
                    isMonitoringActive = true,
                    lastMovementAt = now,
                    dataAvailability = MovementDataAvailability.AVAILABLE,
                    sensorNote = "Shift movement active"
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun stopMonitoringInternal() {
        if (registered) {
            runCatching { sensorManager?.unregisterListener(this) }
            registered = false
        }
    }
}
