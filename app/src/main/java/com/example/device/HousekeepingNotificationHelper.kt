package com.example.device

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.WorkLauncherActivity

/**
 * Posts high-priority audible Android push/local notifications with deep-link PendingIntents
 * for floor-wise complaint dispatch, SLA overdue alerts, emergency shift unlocks,
 * and staff movement inactivity alerts.
 */
object HousekeepingNotificationHelper {

    const val CHANNEL_ID = "kv_complaint_alerts_sound"
    private const val CHANNEL_NAME = "KV Workplace Alerts (Sound)"

    const val EXTRA_COMPLAINT_ID = "extra_deep_link_complaint_id"
    const val EXTRA_MOVEMENT_ALERT_STAFF_ID = "extra_deep_link_movement_alert_staff_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val audioAttrs = AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .build()
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Audible alerts for floor complaints, SLA timers, emergency unlocks, and movement monitoring"
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0L, 250L, 180L, 350L)
                    setSound(defaultSoundUri, audioAttrs)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun notifyEvent(
        context: Context,
        title: String,
        message: String,
        notificationId: Int = (System.currentTimeMillis() % 100_000).toInt(),
        complaintId: String? = null,
        movementAlertStaffId: String? = null,
        openWorkLauncher: Boolean = false
    ) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val targetClass = if (openWorkLauncher) WorkLauncherActivity::class.java else MainActivity::class.java
        val deepLinkIntent = Intent(context, targetClass).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (!complaintId.isNullOrBlank()) {
                putExtra(EXTRA_COMPLAINT_ID, complaintId)
            }
            if (!movementAlertStaffId.isNullOrBlank()) {
                putExtra(EXTRA_MOVEMENT_ALERT_STAFF_ID, movementAlertStaffId)
            }
        }

        val pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            deepLinkIntent,
            pendingIntentFlags
        )

        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSound(defaultSoundUri)
            .setVibrate(longArrayOf(0L, 250L, 180L, 350L))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}
