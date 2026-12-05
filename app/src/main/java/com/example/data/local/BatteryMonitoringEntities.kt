package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Locale
import java.util.UUID

object BatteryAttributionStatus {
    /** Real per-app battery percentage / mAh reported by Android Enterprise, OEM, or Knox telemetry. */
    const val REPORTED = "REPORTED"

    /** Android OS restricts per-app battery mAh attribution on this device — NEVER fabricate figures. */
    const val DATA_UNAVAILABLE = "DATA_UNAVAILABLE"
}

object BatteryAlertStatus {
    const val ACTIVE = "ACTIVE"
    const val ACKNOWLEDGED = "ACKNOWLEDGED"
    const val RESOLVED = "RESOLVED"
}

object BatteryAppCategory {
    const val STREAMING_SOCIAL = "Streaming & Social"
    const val MESSAGING = "Messaging"
    const val BROWSER = "Browser"
    const val GAMES = "Games"
    const val KV_WORKPLACE = "KV Workplace"
    const val ANDROID_SYSTEM = "Android System"
    const val OTHER_INSTALLED = "Other Installed App"
}

@Entity(
    tableName = "battery_usage_records",
    indices = [
        Index(value = ["companyId"]),
        Index(value = ["employeeId"]),
        Index(value = ["dateKey"]),
        Index(value = ["packageName"])
    ]
)
data class BatteryUsageRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyId: String,
    val companyName: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val siteName: String = "",
    val buildingName: String = "",
    val floorName: String = "",
    val dateKey: String,
    val packageName: String,
    val appName: String,
    val appCategory: String = BatteryAppCategory.OTHER_INSTALLED,
    val isUnauthorizedApp: Boolean = false,
    /** Real battery consumption % ONLY when reported by Android/OEM/Enterprise telemetry; null when unavailable. */
    val batteryPercent: Double? = null,
    /** Real estimated mAh ONLY when reported by Android/OEM/Enterprise telemetry; null when unavailable. */
    val estimatedMah: Double? = null,
    val attributionStatus: String = BatteryAttributionStatus.DATA_UNAVAILABLE,
    val foregroundMinutes: Int = 0,
    val backgroundMinutes: Int = 0,
    val deviceBatteryStartPct: Int = -1,
    val deviceBatteryEndPct: Int = -1,
    val monitoringStartAt: Long,
    val monitoringEndAt: Long,
    val deviceModel: String = "",
    val androidVersion: String = "",
    val enforcementCapability: String = "PERSONAL_BYOD",
    val recordedAt: Long = System.currentTimeMillis()
) {
    val displayBatteryValue: String
        get() = when {
            attributionStatus == BatteryAttributionStatus.REPORTED && batteryPercent != null -> {
                val mahSuffix = estimatedMah?.let { " (${String.format(Locale.US, "%.0f", it)} mAh)" } ?: ""
                "${String.format(Locale.US, "%.1f", batteryPercent)}%$mahSuffix"
            }
            attributionStatus == BatteryAttributionStatus.REPORTED && estimatedMah != null ->
                "${String.format(Locale.US, "%.0f", estimatedMah)} mAh"
            else -> "Data Unavailable"
        }

    val monitoringDurationMinutes: Int
        get() = ((monitoringEndAt - monitoringStartAt).coerceAtLeast(0L) / 60_000L).toInt()
}

@Entity(
    tableName = "battery_alerts",
    indices = [
        Index(value = ["companyId"]),
        Index(value = ["employeeId"]),
        Index(value = ["supervisorCode"]),
        Index(value = ["status"])
    ]
)
data class BatteryAlertEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val companyId: String,
    val companyName: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val supervisorCode: String = "",
    val supervisorName: String = "",
    val buildingName: String = "",
    val floorName: String = "",
    val packageName: String,
    val appName: String,
    val batteryPercent: Double? = null,
    val estimatedMah: Double? = null,
    val attributionStatus: String = BatteryAttributionStatus.DATA_UNAVAILABLE,
    val foregroundMinutes: Int = 0,
    val monitoringDurationMinutes: Int = 0,
    val thresholdPercent: Double = 10.0,
    val status: String = BatteryAlertStatus.ACTIVE,
    val message: String,
    val createdAt: Long = System.currentTimeMillis(),
    val acknowledgedBy: String? = null,
    val acknowledgedAt: Long? = null
) {
    val displayBatteryValue: String
        get() = when {
            attributionStatus == BatteryAttributionStatus.REPORTED && batteryPercent != null -> {
                val mahSuffix = estimatedMah?.let { " (${String.format(Locale.US, "%.0f", it)} mAh)" } ?: ""
                "${String.format(Locale.US, "%.1f", batteryPercent)}%$mahSuffix"
            }
            else -> "Data Unavailable"
        }
}

@Entity(tableName = "battery_monitor_policy")
data class BatteryMonitorPolicyEntity(
    @PrimaryKey val companyId: String = "DEFAULT",
    val enabled: Boolean = true,
    val unauthorizedBatteryPercentThreshold: Double = 10.0,
    val unauthorizedForegroundMinutesThreshold: Int = 20,
    val notifySupervisorOnExcessiveUsage: Boolean = true,
    val dutyHoursOnly: Boolean = true,
    val monitoredPackagesCsv: String = DEFAULT_MONITORED_PACKAGES,
    val updatedByCode: String = "SYSTEM",
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val DEFAULT_MONITORED_PACKAGES =
            "com.google.android.youtube,com.instagram.android,com.facebook.katana,com.whatsapp,com.android.chrome,org.mozilla.firefox,com.sec.android.app.sbrowser,com.zhiliaoapp.musically,com.netflix.mediaclient"
    }
}
