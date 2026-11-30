package com.example.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.data.local.AllowedAppEntity
import com.example.data.local.WorkAppKey

/**
 * Controlled launcher engine for KV Workplace.
 * Only launches apps explicitly permitted by the Admin policy (including Camera, Gallery, Phone,
 * Contacts, Messages, Calculator, Calendar, Mail, Browser, and custom corporate packages),
 * and places direct supervisor calls without exposing or requiring manual dialing.
 */
object WorkAppLauncher {

    fun hasDirectCallPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun callSupervisorDirectly(context: Context, phoneNumber: String): Result<String> {
        return dialPhoneNumber(context, phoneNumber, contactLabel = "supervisor", preferDirectCall = true)
    }

    /**
     * Play-policy compliant native phone dialer launcher (Intent.ACTION_DIAL with tel: URI).
     */
    fun openPhoneDialer(
        context: Context,
        phoneNumber: String,
        contactLabel: String = "contact"
    ): Result<String> = dialPhoneNumber(
        context = context,
        phoneNumber = phoneNumber,
        contactLabel = contactLabel,
        preferDirectCall = false
    )

    /**
     * Opens the native phone dialer (or direct call when requested and CALL_PHONE is granted)
     * for calling an assigned supervisor or floor-assigned staff member.
     */
    @SuppressLint("MissingPermission")
    fun dialPhoneNumber(
        context: Context,
        phoneNumber: String,
        contactLabel: String = "contact",
        preferDirectCall: Boolean = false
    ): Result<String> {
        val sanitized = phoneNumber.filter { it.isDigit() || it == '+' }
        if (sanitized.isBlank()) {
            return Result.failure(IllegalArgumentException("Mobile number not configured for $contactLabel."))
        }

        val uri = Uri.parse("tel:$sanitized")
        val useDirectCall = preferDirectCall && hasDirectCallPermission(context)

        return runCatching {
            val intent = Intent(
                if (useDirectCall) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                uri
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            if (useDirectCall) {
                "Calling $contactLabel ($sanitized)..."
            } else {
                "Opened phone dialer for $contactLabel ($sanitized)."
            }
        }
    }

    /**
     * Launches an Admin-approved Android application entity (built-in or custom corporate package).
     * Rejects disabled apps so unauthorized apps can never be launched from Office OS.
     */
    fun launchApprovedApp(context: Context, app: AllowedAppEntity): Result<String> {
        if (!app.isEnabled) {
            return Result.failure(SecurityException("${app.displayName} is disabled by administrator policy."))
        }
        if (app.packageName.isNotBlank()) {
            val pkgIntent = context.packageManager.getLaunchIntentForPackage(app.packageName.trim())
            if (pkgIntent != null) {
                return runCatching {
                    pkgIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(pkgIntent)
                    "Launched ${app.displayName}"
                }
            }
        }
        return launchApprovedApp(context, app.appKey)
    }

    /**
     * Launches an Admin-approved built-in Android application by WorkAppKey.
     */
    fun launchApprovedApp(context: Context, appKey: String): Result<String> {
        return runCatching {
            val intents: List<Intent> = when (appKey) {
                WorkAppKey.CALL -> listOf(
                    Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))
                )

                WorkAppKey.CONTACTS -> listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS),
                    Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
                )

                WorkAppKey.MESSAGES -> listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
                    Intent(Intent.ACTION_VIEW, Uri.parse("smsto:"))
                )

                WorkAppKey.CAMERA -> listOf(
                    Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                    Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                )

                WorkAppKey.GALLERY -> listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
                    Intent(Intent.ACTION_VIEW).apply { type = "image/*" },
                    context.packageManager.getLaunchIntentForPackage("com.google.android.apps.photos"),
                    context.packageManager.getLaunchIntentForPackage("com.sec.android.gallery3d")
                ).filterNotNull()

                WorkAppKey.EMAIL -> listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL),
                    Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                )

                WorkAppKey.CALCULATOR -> listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)
                )

                WorkAppKey.BROWSER -> listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
                )

                WorkAppKey.CALENDAR -> listOf(
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
                )

                else -> emptyList()
            }

            var launched = false
            for (candidate in intents) {
                candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val ok = runCatching {
                    context.startActivity(candidate)
                    true
                }.getOrDefault(false)
                if (ok) {
                    launched = true
                    break
                }
            }

            if (!launched) {
                error("No compatible app installed on this device for $appKey.")
            }
            "Launched $appKey"
        }
    }
}
