package com.example.device

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import com.example.data.local.BatteryAppCategory
import com.example.data.local.BatteryAttributionStatus
import java.util.Locale

data class BatteryCapabilitySnapshot(
    val deviceBatteryPct: Int,
    val isCharging: Boolean,
    val temperatureC: Float,
    val hasUsageStatsAccess: Boolean,
    val enforcementCapability: String,
    val isDeviceOwner: Boolean,
    val isSamsungKnoxPresent: Boolean,
    val perAppBatteryAttributionSupported: Boolean,
    val transparencyNotice: String
)

data class ObservedAppBatteryTelemetry(
    val packageName: String,
    val appName: String,
    val appCategory: String,
    val isUnauthorizedApp: Boolean,
    /** Non-null ONLY when reported by a genuine Android Enterprise / OEM / Knox telemetry API. */
    val batteryPercent: Double? = null,
    /** Non-null ONLY when reported by a genuine Android Enterprise / OEM / Knox telemetry API. */
    val estimatedMah: Double? = null,
    val attributionStatus: String = BatteryAttributionStatus.DATA_UNAVAILABLE,
    val foregroundMinutes: Int = 0,
    val backgroundMinutes: Int = 0
)

/**
 * Inspects real device battery state, Android UsageStatsManager activity during duty hours,
 * and Android Enterprise / Samsung Knox capability boundaries.
 *
 * CRITICAL HONESTY RULE:
 *  - Standard Android apps (without system/OEM/Enterprise battery stats permission) cannot read
 *    true per-app mAh or battery %.
 *  - This engine NEVER fabricates per-app battery percentages and NEVER equates foreground minutes
 *    with battery %. When Android restricts per-app battery attribution, records are explicitly
 *    marked [BatteryAttributionStatus.DATA_UNAVAILABLE] with null batteryPercent/estimatedMah.
 *  - Never requires QUERY_ALL_PACKAGES (Play Policy compliant).
 */
class BatteryMonitorEngine(private val context: Context) {

    fun hasUsageStatsPermission(): Boolean {
        return runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    fun inspectCapabilities(): BatteryCapabilitySnapshot {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenths / 10f

        val dpcState = KvDevicePolicyController.inspectState(context)
        val hasUsageAccess = hasUsageStatsPermission()
        val capability = when {
            dpcState.isDeviceOwner && dpcState.isSamsungKnoxFrameworkPresent -> "DEVICE_OWNER_KNOX"
            dpcState.isDeviceOwner -> "ANDROID_ENTERPRISE_DEVICE_OWNER"
            dpcState.isProfileOwner -> "WORK_PROFILE_OWNER"
            else -> "PERSONAL_BYOD"
        }
        val perAppSupported = dpcState.isDeviceOwner && dpcState.isSamsungKnoxFrameworkPresent

        val notice = when {
            perAppSupported ->
                "Duty-hours battery monitoring active (Android Enterprise + Samsung Knox capable). Personal off-duty hours are never monitored."
            dpcState.isDeviceOwner ->
                "Duty-hours app activity monitoring active via Android Enterprise Device Owner. Where Android OS restricts per-app mAh attribution, battery % is transparently marked 'Data Unavailable'."
            hasUsageAccess ->
                "Duty-hours app activity monitoring active (Usage Access granted). On standard Android BYOD devices, Android OS restricts per-app battery % attribution — those values are transparently shown as 'Data Unavailable' rather than estimated."
            else ->
                "Duty-hours battery monitoring ready. Grant Android Usage Access for foreground app duration tracking; per-app battery % requires Android Enterprise / OEM telemetry and displays 'Data Unavailable' otherwise."
        }

        return BatteryCapabilitySnapshot(
            deviceBatteryPct = batteryPct,
            isCharging = isCharging,
            temperatureC = tempC,
            hasUsageStatsAccess = hasUsageAccess,
            enforcementCapability = capability,
            isDeviceOwner = dpcState.isDeviceOwner,
            isSamsungKnoxPresent = dpcState.isSamsungKnoxFrameworkPresent,
            perAppBatteryAttributionSupported = perAppSupported,
            transparencyNotice = notice
        )
    }

    /**
     * Collects real foreground/background app duration observations during the active shift window
     * from [UsageStatsManager] (when Usage Access is granted), plus a live record for KV WORKPLACE.
     * Per-app battery % is strictly left null (`DATA_UNAVAILABLE`) unless supplied by genuine enterprise telemetry.
     */
    fun collectDutyWindowObservations(
        windowStartAt: Long,
        windowEndAt: Long,
        approvedPackages: Set<String>
    ): List<ObservedAppBatteryTelemetry> {
        val observations = mutableListOf<ObservedAppBatteryTelemetry>()
        val ownPkg = context.packageName
        val safeStart = windowStartAt.coerceAtMost(windowEndAt)
        val elapsedMinutes = ((windowEndAt - safeStart).coerceAtLeast(0L) / 60_000L).toInt()

        if (hasUsageStatsPermission()) {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            val stats = runCatching {
                usm?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, safeStart, windowEndAt).orEmpty()
            }.getOrDefault(emptyList())

            val aggregated = stats
                .filter { it.lastTimeUsed >= safeStart && it.totalTimeInForeground >= 60_000L }
                .groupBy { it.packageName }
                .mapValues { (_, list) -> list.sumOf { it.totalTimeInForeground } }

            aggregated.forEach { (pkg, fgMs) ->
                val fgMin = (fgMs / 60_000L).toInt().coerceAtLeast(1)
                val info = classifyPackage(pkg, ownPkg, approvedPackages)
                observations += ObservedAppBatteryTelemetry(
                    packageName = pkg,
                    appName = resolveDisplayName(pkg, info.first),
                    appCategory = info.second,
                    isUnauthorizedApp = info.third,
                    batteryPercent = null,
                    estimatedMah = null,
                    attributionStatus = BatteryAttributionStatus.DATA_UNAVAILABLE,
                    foregroundMinutes = fgMin,
                    backgroundMinutes = 0
                )
            }
        }

        // Always record KV WORKPLACE active duty session entry if not already present from UsageStats
        if (observations.none { it.packageName == ownPkg }) {
            observations += ObservedAppBatteryTelemetry(
                packageName = ownPkg,
                appName = "KV WORKPLACE",
                appCategory = BatteryAppCategory.KV_WORKPLACE,
                isUnauthorizedApp = false,
                batteryPercent = null,
                estimatedMah = null,
                attributionStatus = BatteryAttributionStatus.DATA_UNAVAILABLE,
                foregroundMinutes = elapsedMinutes.coerceAtLeast(1),
                backgroundMinutes = 0
            )
        }

        return observations.sortedByDescending { it.foregroundMinutes }
    }

    private fun resolveDisplayName(packageName: String, knownLabel: String?): String {
        if (!knownLabel.isNullOrBlank()) return knownLabel
        return runCatching {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrElse {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase(Locale.US) }
        }
    }

    companion object {
        private val KNOWN_APPS: Map<String, Pair<String, String>> = mapOf(
            "com.google.android.youtube" to ("YouTube" to BatteryAppCategory.STREAMING_SOCIAL),
            "com.instagram.android" to ("Instagram" to BatteryAppCategory.STREAMING_SOCIAL),
            "com.facebook.katana" to ("Facebook" to BatteryAppCategory.STREAMING_SOCIAL),
            "com.facebook.lite" to ("Facebook Lite" to BatteryAppCategory.STREAMING_SOCIAL),
            "com.zhiliaoapp.musically" to ("TikTok" to BatteryAppCategory.STREAMING_SOCIAL),
            "com.snapchat.android" to ("Snapchat" to BatteryAppCategory.STREAMING_SOCIAL),
            "com.netflix.mediaclient" to ("Netflix" to BatteryAppCategory.STREAMING_SOCIAL),
            "com.whatsapp" to ("WhatsApp" to BatteryAppCategory.MESSAGING),
            "com.whatsapp.w4b" to ("WhatsApp Business" to BatteryAppCategory.MESSAGING),
            "org.telegram.messenger" to ("Telegram" to BatteryAppCategory.MESSAGING),
            "com.android.chrome" to ("Chrome" to BatteryAppCategory.BROWSER),
            "org.mozilla.firefox" to ("Firefox" to BatteryAppCategory.BROWSER),
            "com.sec.android.app.sbrowser" to ("Samsung Internet" to BatteryAppCategory.BROWSER),
            "com.opera.browser" to ("Opera Browser" to BatteryAppCategory.BROWSER),
            "com.microsoft.emmx" to ("Microsoft Edge" to BatteryAppCategory.BROWSER),
            "android" to ("Android System" to BatteryAppCategory.ANDROID_SYSTEM),
            "com.android.systemui" to ("Android System UI" to BatteryAppCategory.ANDROID_SYSTEM)
        )

        /**
         * Returns Triple(knownLabelOrNull, category, isUnauthorizedApp).
         */
        fun classifyPackage(
            packageName: String,
            kvWorkplacePackage: String,
            approvedPackages: Set<String> = emptySet()
        ): Triple<String?, String, Boolean> {
            val lower = packageName.lowercase(Locale.US)
            if (packageName == kvWorkplacePackage) {
                return Triple("KV WORKPLACE", BatteryAppCategory.KV_WORKPLACE, false)
            }
            if (lower == "android" || lower.startsWith("com.android.system") || lower.startsWith("com.android.telecom")) {
                return Triple("Android System", BatteryAppCategory.ANDROID_SYSTEM, false)
            }
            KNOWN_APPS[lower]?.let { (label, category) ->
                val isApproved = packageName in approvedPackages
                return Triple(label, category, !isApproved)
            }
            if (lower.contains("game") || lower.contains("pubg") || lower.contains("freefire") ||
                lower.contains("supercell") || lower.contains("roblox") || lower.contains("ludo")
            ) {
                val isApproved = packageName in approvedPackages
                return Triple(null, BatteryAppCategory.GAMES, !isApproved)
            }
            val isApproved = packageName in approvedPackages
            return Triple(null, BatteryAppCategory.OTHER_INSTALLED, !isApproved)
        }
    }
}
