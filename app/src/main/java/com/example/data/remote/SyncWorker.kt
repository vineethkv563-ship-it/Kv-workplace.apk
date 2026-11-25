package com.example.data.remote

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.SecureVault
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val db = OfficeOsDatabase.getInstance(applicationContext)
        val dao = db.officeOsDao()
        val vault = SecureVault(applicationContext)
        val prefs = vault.getSnapshot()

        val pendingAttendance = dao.getPendingAttendance()
        val pendingLocations = dao.getPendingLocationPings()
        val pendingCalls = dao.getPendingCallLogs()
        val pendingDevices = dao.getPendingDevices()

        val totalPending = pendingAttendance.size + pendingLocations.size + pendingCalls.size + pendingDevices.size
        if (totalPending == 0) {
            vault.recordSyncOutcome(System.currentTimeMillis(), "All Room records up to date")
            return Result.success()
        }

        val payload = SyncBatchRequestDto(
            attendance = pendingAttendance.map {
                AttendanceSyncDto(
                    id = it.id,
                    employeeId = it.employeeId,
                    employeeCode = it.employeeCode,
                    dateKey = it.dateKey,
                    clockInAt = it.clockInAt,
                    clockOutAt = it.clockOutAt,
                    breakMinutes = it.breakMinutes,
                    status = it.status,
                    clockInLat = it.clockInLat,
                    clockInLng = it.clockInLng,
                    withinGeofence = it.withinGeofence,
                    siteName = it.siteName,
                    isLate = it.isLate
                )
            },
            locationPings = pendingLocations.map {
                LocationPingSyncDto(
                    id = it.id,
                    employeeId = it.employeeId,
                    sessionId = it.sessionId,
                    latitude = it.latitude,
                    longitude = it.longitude,
                    accuracyMeters = it.accuracyMeters,
                    distanceToSiteMeters = it.distanceToSiteMeters,
                    withinGeofence = it.withinGeofence,
                    provider = it.provider,
                    recordedAt = it.recordedAt
                )
            },
            callDurations = pendingCalls.map {
                CallDurationSyncDto(
                    id = it.id,
                    employeeId = it.employeeId,
                    sessionId = it.sessionId,
                    direction = it.direction,
                    category = it.category,
                    durationSeconds = it.durationSeconds,
                    source = it.source,
                    startedAt = it.startedAt,
                    endedAt = it.endedAt,
                    privacyMasked = it.privacyMasked
                )
            },
            devices = pendingDevices.map {
                DevicePostureSyncDto(
                    id = it.id,
                    employeeId = it.employeeId,
                    deviceModel = it.deviceModel,
                    manufacturer = it.manufacturer,
                    androidVersion = it.androidVersion,
                    securityPatch = it.securityPatch,
                    isWorkProfile = it.isWorkProfile,
                    isScreenLockSecured = it.isScreenLockSecured,
                    isEncrypted = it.isEncrypted,
                    complianceStatus = it.complianceStatus,
                    lastSeenAt = it.lastSeenAt
                )
            }
        )

        return try {
            val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
            val bearer = "Bearer ${prefs.authToken.orEmpty()}"
            val response = api.syncBatch(bearer, payload)
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                if (body.acceptedAttendanceIds.isNotEmpty()) {
                    dao.markAttendanceSynced(body.acceptedAttendanceIds)
                }
                if (body.acceptedLocationIds.isNotEmpty()) {
                    dao.markLocationPingsSynced(body.acceptedLocationIds)
                }
                if (body.acceptedCallIds.isNotEmpty()) {
                    dao.markCallLogsSynced(body.acceptedCallIds)
                }
                if (body.acceptedDeviceIds.isNotEmpty()) {
                    dao.markDevicesSynced(body.acceptedDeviceIds)
                }
                val syncedCount = body.acceptedAttendanceIds.size +
                    body.acceptedLocationIds.size +
                    body.acceptedCallIds.size +
                    body.acceptedDeviceIds.size
                vault.recordSyncOutcome(
                    System.currentTimeMillis(),
                    "Synced $syncedCount record(s) to NestJS PostgreSQL API"
                )
                Result.success()
            } else {
                vault.recordSyncOutcome(
                    System.currentTimeMillis(),
                    "Queued $totalPending record(s) locally (HTTP ${response.code()})"
                )
                Result.retry()
            }
        } catch (ex: Exception) {
            vault.recordSyncOutcome(
                System.currentTimeMillis(),
                "Offline-first: $totalPending record(s) queued in Room (server unreachable)"
            )
            Result.retry()
        }
    }
}

object SyncScheduler {
    private const val PERIODIC_WORK_NAME = "office_os_periodic_sync"
    private const val IMMEDIATE_WORK_NAME = "office_os_immediate_sync"

    fun schedulePeriodicSync(context: Context) {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    fun triggerImmediateSync(context: Context) {
        runCatching {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
