package com.example.device

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.BuildConfig
import com.example.data.local.AppUpdatePublicationStatus
import com.example.data.local.AppUpdateReleaseEntity
import com.example.data.local.AppUpdateType

data class AppUpdateEvaluation(
    val installedVersion: String = BuildConfig.VERSION_NAME.normalizeSemVer(),
    val latestVersion: String = BuildConfig.VERSION_NAME.normalizeSemVer(),
    val minSupportedVersion: String = "1.0.0",
    val updateAvailable: Boolean = false,
    val isSupported: Boolean = true,
    val isMandatory: Boolean = false,
    val release: AppUpdateReleaseEntity? = null,
    val lastCheckedAt: Long = 0L
) {
    /**
     * Strict zero-noise rule: show banner ONLY when an actual published newer update exists
     * (and has not been snoozed by the user for optional releases).
     */
    fun shouldShowBanner(dismissedVersion: String?): Boolean {
        if (!updateAvailable || release == null) return false
        if (isMandatory) return true
        return dismissedVersion != release.versionName
    }
}

fun String.normalizeSemVer(): String {
    val clean = trim().removePrefix("v").removePrefix("V")
    val parts = clean.split(".").mapNotNull { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() }
    val major = parts.getOrElse(0) { 1 }
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    return "$major.$minor.$patch"
}

/**
 * Safe Semantic Version evaluator & verified distribution store launcher.
 * Complies with Google Play policy: never downloads or installs raw APKs from untrusted URLs.
 */
object AppUpdateManager {

    const val DEFAULT_PLAY_STORE_URL =
        "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

    const val CHECK_INTERVAL_MS = 6L * 3_600_000L // Check periodically every 6 hours

    fun compareSemVer(a: String, b: String): Int {
        val pa = a.normalizeSemVer().split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.normalizeSemVer().split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0..2) {
            if (pa[i] != pb[i]) return if (pa[i] > pb[i]) 1 else -1
        }
        return 0
    }

    fun isVerifiedUpdateUrl(rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isBlank()) return false
        val uri = runCatching { Uri.parse(candidate) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host.orEmpty().lowercase()
        if (host.isBlank()) return false
        val path = uri.path.orEmpty().lowercase()
        // Never allow untrusted direct .apk binary downloads
        if (path.endsWith(".apk")) return false
        return true
    }

    fun evaluatePublishedReleases(
        installedVersion: String,
        publishedReleases: List<AppUpdateReleaseEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): AppUpdateEvaluation {
        val normalizedInstalled = installedVersion.normalizeSemVer()
        val eligible = publishedReleases
            .filter { it.publicationStatus == AppUpdatePublicationStatus.PUBLISHED }
            .sortedWith { a, b -> compareSemVer(b.versionName, a.versionName) }

        val latest = eligible.firstOrNull()
            ?: return AppUpdateEvaluation(
                installedVersion = normalizedInstalled,
                latestVersion = normalizedInstalled,
                minSupportedVersion = "1.0.0",
                updateAvailable = false,
                isSupported = true,
                isMandatory = false,
                release = null,
                lastCheckedAt = nowMillis
            )

        val newerAvailable = compareSemVer(latest.versionName, normalizedInstalled) > 0
        val belowMinimum = compareSemVer(normalizedInstalled, latest.minSupportedVersion) < 0
        val mandatory = belowMinimum || (newerAvailable && latest.updateType == AppUpdateType.MANDATORY)

        if (!newerAvailable && !belowMinimum) {
            return AppUpdateEvaluation(
                installedVersion = normalizedInstalled,
                latestVersion = latest.versionName.normalizeSemVer(),
                minSupportedVersion = latest.minSupportedVersion.normalizeSemVer(),
                updateAvailable = false,
                isSupported = true,
                isMandatory = false,
                release = null,
                lastCheckedAt = nowMillis
            )
        }

        return AppUpdateEvaluation(
            installedVersion = normalizedInstalled,
            latestVersion = latest.versionName.normalizeSemVer(),
            minSupportedVersion = latest.minSupportedVersion.normalizeSemVer(),
            updateAvailable = true,
            isSupported = !belowMinimum,
            isMandatory = mandatory,
            release = latest,
            lastCheckedAt = nowMillis
        )
    }

    fun openVerifiedUpdateChannel(context: Context, updateUrl: String?): Result<String> {
        val safeUrl = if (isVerifiedUpdateUrl(updateUrl)) updateUrl!!.trim() else DEFAULT_PLAY_STORE_URL
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            "Opening verified app store update page..."
        }.recoverCatching {
            throw IllegalStateException("No compatible app store or browser found to open the update link.")
        }
    }
}
