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
import com.example.OfficeOsApplication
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

        // 1. Centralized Firebase Firestore multi-device sync (works across any personal Google account)
        val app = applicationContext as? OfficeOsApplication
        val cloudSync = app?.cloudSyncRepository
        var firestoreSynced = false
        if (cloudSync != null && cloudSync.isCloudAuthenticated()) {
            val companyId = prefs.verifiedCompanyId ?: "comp-carelon"
            val companyCode = prefs.verifiedCompanyCode ?: "CARELONDTSS"
            val companyName = prefs.verifiedCompanyName ?: "Carelon"
            val actorCode = prefs.activeEmployeeCode ?: "DEVICE"
            val cloudResult = cloudSync.forceFullSync(
                companyId = companyId,
                companyCode = companyCode,
                companyName = companyName,
                actorCode = actorCode,
                pushLocalFirst = true
            )
            firestoreSynced = cloudResult.isSuccess
        }

        val pendingAttendance = dao.getPendingAttendance()
        val pendingLocations = dao.getPendingLocationPings()
        val pendingCalls = dao.getPendingCallLogs()
        val pendingDevices = dao.getPendingDevices()

        val totalPending = pendingAttendance.size + pendingLocations.size + pendingCalls.size + pendingDevices.size
        if (totalPending == 0) {
            vault.recordSyncOutcome(System.currentTimeMillis(), "All company records synchronized")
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
                    "Synchronized $syncedCount record(s)"
                )
                Result.success()
            } else if (firestoreSynced) {
                Result.success()
            } else {
                vault.recordSyncOutcome(
                    System.currentTimeMillis(),
                    "Queued $totalPending record(s) for background retry"
                )
                Result.retry()
            }
        } catch (_: Exception) {
            if (firestoreSynced) {
                Result.success()
            } else {
                vault.recordSyncOutcome(
                    System.currentTimeMillis(),
                    "Offline-first: $totalPending record(s) queued for auto-sync"
                )
                Result.retry()
            }
        }
    }
}

/**
 * WorkManager periodic worker for Super Admin automatic centralized backups.
 * Runs ONLY when the authenticated Firebase user is the authorized Super Admin.
 */
class CentralBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? OfficeOsApplication ?: return Result.success()
        val backupRepo = app.centralBackupRepository ?: return Result.success()
        val cloudSync = app.cloudSyncRepository ?: return Result.success()
        if (!cloudSync.isAuthorizedSuperAdminCloudUser(backupRepo.uiState.value.config.primarySuperAdminEmail)) {
            return Result.success()
        }
        val companies = app.database.enterprisePortalDao().getCompaniesSnapshot()
        if (companies.isEmpty()) return Result.success()
        val res = backupRepo.backupAllCompanies(companies, triggerType = "SCHEDULED")
        return if (res.isSuccess) Result.success() else Result.retry()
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
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}

object CentralBackupScheduler {
    private const val BACKUP_WORK_NAME = "kv_workplace_super_admin_auto_backup"

    fun scheduleAutomaticBackup(
        context: Context,
        enabled: Boolean,
        intervalHours: Int,
    ) {
        runCatching {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(BACKUP_WORK_NAME)
                return
            }
            val clampedHours = intervalHours.coerceIn(1, 168).toLong()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<CentralBackupWorker>(clampedHours, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()

            wm.enqueueUniquePeriodicWork(
                BACKUP_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
