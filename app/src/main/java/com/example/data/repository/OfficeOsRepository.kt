package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.AllowedAppEntity
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.CallDurationEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.GeofenceSiteEntity
import com.example.data.local.HousekeepingDao
import com.example.data.local.LocationPingEntity
import com.example.data.local.ManagedDeviceEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.SessionPreferences
import com.example.data.local.ShiftStatus
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorShiftSlot
import com.example.data.local.SyncState
import com.example.data.local.UserRole
import com.example.data.local.WorkAppCategory
import com.example.data.local.WorkAppKey
import java.util.concurrent.atomic.AtomicBoolean
import com.example.data.remote.LoginRequestDto
import com.example.data.remote.OfficeOsApiFactory
import com.example.data.remote.SyncScheduler
import com.example.device.DevicePostureSnapshot
import com.example.device.ExcelReportExporter
import com.example.device.GeneratedReportFile
import com.example.device.LocationEngine
import com.example.device.ShiftRosterImportResult
import com.example.device.WorkProfileInspector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed class AuthResult {
    data class Success(val employee: EmployeeEntity, val remoteAuthenticated: Boolean) : AuthResult()
    data class Error(val message: String) : AuthResult()
}

class OfficeOsRepository(
    private val context: Context,
    private val dao: OfficeOsDao,
    private val housekeepingDao: HousekeepingDao,
    private val secureVault: SecureVault,
    private val locationEngine: LocationEngine,
    private val workProfileInspector: WorkProfileInspector,
    private val excelReportExporter: ExcelReportExporter
) {
    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val bootstrapDone = AtomicBoolean(false)

    val sessionPreferencesFlow: Flow<SessionPreferences> = secureVault.preferencesFlow
    val allEmployeesFlow: Flow<List<EmployeeEntity>> = dao.observeAllEmployees()
    val allSupervisorsFlow: Flow<List<SupervisorDeploymentEntity>> = dao.observeAllSupervisors()
    val allowedWorkAppsFlow: Flow<List<AllowedAppEntity>> = dao.observeAllowedWorkApps()
    val allAttendanceFlow: Flow<List<AttendanceSessionEntity>> = dao.observeAllAttendance()
    val allLocationPingsFlow: Flow<List<LocationPingEntity>> = dao.observeAllLocationPings()
    val allCallLogsFlow: Flow<List<CallDurationEntity>> = dao.observeAllCallLogs()
    val geofenceSitesFlow: Flow<List<GeofenceSiteEntity>> = dao.observeGeofenceSites()
    val allDevicesFlow: Flow<List<ManagedDeviceEntity>> = dao.observeAllDevices()
    val auditLogsFlow: Flow<List<SecurityAuditEntity>> = dao.observeAuditLogs()
    val pendingSyncCountFlow: Flow<Int> = dao.observePendingSyncCount()

    fun observeActiveSession(employeeId: String): Flow<AttendanceSessionEntity?> =
        dao.observeActiveSession(employeeId)

    fun observeEmployeeAttendance(employeeId: String): Flow<List<AttendanceSessionEntity>> =
        dao.observeEmployeeAttendance(employeeId)

    fun observeEmployeeCallLogs(employeeId: String): Flow<List<CallDurationEntity>> =
        dao.observeEmployeeCallLogs(employeeId)

    fun inspectDevicePosture(): DevicePostureSnapshot = workProfileInspector.inspect()

    fun isKeystoreHardwareAvailable(): Boolean = secureVault.isKeystoreHardwareAvailable()

    /**
     * Bootstraps KV Workplace corporate directory, supervisor shift deployment roster,
     * admin-controlled launcher apps, and HQ geofence site.
     */
    suspend fun ensureBootstrapData() = withContext(Dispatchers.IO) {
        if (bootstrapDone.get() && dao.countEmployees() > 0 && dao.countAllowedWorkApps() > 0) {
            return@withContext
        }
        if (dao.countGeofenceSites() == 0) {
            dao.upsertGeofenceSite(
                GeofenceSiteEntity(
                    id = UUID.randomUUID().toString(),
                    name = "KV Workplace Corporate HQ",
                    address = "Central Operations Campus",
                    latitude = 37.421998,
                    longitude = -122.084000,
                    radiusMeters = 350.0,
                    isActive = true
                )
            )
        }

        if (dao.countAllowedWorkApps() == 0) {
            val defaultApps = listOf(
                AllowedAppEntity(
                    id = "app_camera",
                    appKey = WorkAppKey.CAMERA,
                    displayName = "Camera",
                    description = "Site inspection & proof capture",
                    category = WorkAppCategory.MEDIA_CAPTURE,
                    isEnabled = true,
                    sortOrder = 1
                ),
                AllowedAppEntity(
                    id = "app_gallery",
                    appKey = WorkAppKey.GALLERY,
                    displayName = "Gallery",
                    description = "View captured site & cleaning photos",
                    category = WorkAppCategory.MEDIA_CAPTURE,
                    isEnabled = true,
                    sortOrder = 2
                ),
                AllowedAppEntity(
                    id = "app_call",
                    appKey = WorkAppKey.CALL,
                    displayName = "Phone",
                    description = "Work calls & native dialer",
                    category = WorkAppCategory.COMMUNICATION,
                    isEnabled = true,
                    sortOrder = 3
                ),
                AllowedAppEntity(
                    id = "app_contacts",
                    appKey = WorkAppKey.CONTACTS,
                    displayName = "Contacts",
                    description = "Authorized work directory contacts",
                    category = WorkAppCategory.COMMUNICATION,
                    isEnabled = true,
                    sortOrder = 4
                ),
                AllowedAppEntity(
                    id = "app_messages",
                    appKey = WorkAppKey.MESSAGES,
                    displayName = "Messages",
                    description = "SMS & team dispatch alerts",
                    category = WorkAppCategory.COMMUNICATION,
                    isEnabled = true,
                    sortOrder = 5
                ),
                AllowedAppEntity(
                    id = "app_calculator",
                    appKey = WorkAppKey.CALCULATOR,
                    displayName = "Calculator",
                    description = "Field & inventory calculations",
                    category = WorkAppCategory.PRODUCTIVITY,
                    isEnabled = true,
                    sortOrder = 6
                ),
                AllowedAppEntity(
                    id = "app_email",
                    appKey = WorkAppKey.EMAIL,
                    displayName = "Work Mail",
                    description = "Corporate email client",
                    category = WorkAppCategory.COMMUNICATION,
                    isEnabled = false,
                    sortOrder = 7
                ),
                AllowedAppEntity(
                    id = "app_calendar",
                    appKey = WorkAppKey.CALENDAR,
                    displayName = "Calendar",
                    description = "Shift roster & schedules",
                    category = WorkAppCategory.PRODUCTIVITY,
                    isEnabled = false,
                    sortOrder = 8
                ),
                AllowedAppEntity(
                    id = "app_browser",
                    appKey = WorkAppKey.BROWSER,
                    displayName = "Browser",
                    description = "Intranet & web portal",
                    category = WorkAppCategory.CORPORATE,
                    isEnabled = false,
                    sortOrder = 9
                )
            )
            defaultApps.forEach { dao.upsertAllowedWorkApp(it) }
        }

        if (dao.countSupervisors() == 0) {
            val defaultSupervisors = listOf(
                SupervisorDeploymentEntity(
                    id = UUID.randomUUID().toString(),
                    fullName = "Rajesh Verma",
                    roleTitle = "Floor Duty Supervisor",
                    department = "Operations Desk",
                    phoneNumber = "+15550101001",
                    shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
                    shiftWindow = "08:00 – 16:00 (On Duty Now)",
                    isActive = true
                ),
                SupervisorDeploymentEntity(
                    id = UUID.randomUUID().toString(),
                    fullName = "Meera Krishnan",
                    roleTitle = "Staff Shift Coordinator",
                    department = "Field Workforce",
                    phoneNumber = "+15550101002",
                    shiftType = SupervisorShiftSlot.STAFF_SHIFT,
                    shiftWindow = "09:00 – 18:00 (Staff Shift)",
                    isActive = true
                ),
                SupervisorDeploymentEntity(
                    id = UUID.randomUUID().toString(),
                    fullName = "Arjun Dev",
                    roleTitle = "Incoming Shift Supervisor",
                    department = "Evening Operations",
                    phoneNumber = "+15550101003",
                    shiftType = SupervisorShiftSlot.NEXT_SHIFT,
                    shiftWindow = "16:00 – 00:00 (Next Shift)",
                    isActive = true
                )
            )
            defaultSupervisors.forEach { dao.upsertSupervisor(it) }
        }

        if (dao.countEmployees() == 0) {
            val admin = EmployeeEntity(
                id = UUID.randomUUID().toString(),
                employeeCode = "admin",
                fullName = "KV Workplace Administrator",
                department = "Enterprise Security & HR",
                designation = "System Administrator",
                shiftName = "Executive 08:30–17:30",
                shiftStartHour = 8,
                shiftStartMinute = 30,
                shiftEndHour = 17,
                shiftEndMinute = 30,
                passwordHash = secureVault.hashPassword("Admin@KV2026"),
                role = UserRole.ADMIN,
                isActive = true,
                workProfileRequired = true,
                syncStatus = SyncState.SYNCED
            )
            val staff1 = EmployeeEntity(
                id = UUID.randomUUID().toString(),
                employeeCode = "KV-1001",
                fullName = "Aarav Menon",
                department = "Field Operations",
                designation = "Senior Operations Specialist",
                shiftName = "Day Shift 09:00–18:00",
                shiftStartHour = 9,
                shiftStartMinute = 0,
                shiftEndHour = 18,
                shiftEndMinute = 0,
                passwordHash = secureVault.hashPassword("KVWork@2026"),
                role = UserRole.EMPLOYEE,
                isActive = true,
                workProfileRequired = true,
                syncStatus = SyncState.SYNCED
            )
            val staff2 = EmployeeEntity(
                id = UUID.randomUUID().toString(),
                employeeCode = "KV-1002",
                fullName = "Priya Nair",
                department = "Client Support",
                designation = "Account Escalation Lead",
                shiftName = "Day Shift 09:00–18:00",
                shiftStartHour = 9,
                shiftStartMinute = 0,
                shiftEndHour = 18,
                shiftEndMinute = 0,
                passwordHash = secureVault.hashPassword("KVWork@2026"),
                role = UserRole.EMPLOYEE,
                isActive = true,
                workProfileRequired = true,
                syncStatus = SyncState.SYNCED
            )
            dao.upsertEmployee(admin)
            dao.upsertEmployee(staff1)
            dao.upsertEmployee(staff2)

            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = "SYSTEM",
                    action = "PROVISION_KV_WORKPLACE",
                    detail = "Initialized KV Workplace encrypted Room ledger, controlled launcher policy, and supervisor shift roster.",
                    severity = "INFO",
                    syncStatus = SyncState.SYNCED
                )
            )
        }
        bootstrapDone.set(true)
    }

    suspend fun authenticate(
        identifier: String,
        password: String,
        portalRole: String
    ): AuthResult = withContext(Dispatchers.IO) {
        ensureBootstrapData()
        val cleanId = identifier.trim()
        if (cleanId.isBlank() || password.isBlank()) {
            return@withContext AuthResult.Error("Enter both your credential ID and password.")
        }

        val prefs = secureVault.getSnapshot()

        val remoteToken: String? = runCatching {
            val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
            val res = api.login(LoginRequestDto(cleanId, password, portalRole))
            if (res.isSuccessful) res.body()?.accessToken else null
        }.getOrNull()

        val localUser = dao.findEmployeeByCode(cleanId)
            ?: return@withContext AuthResult.Error("Account '$cleanId' not found in KV Workplace directory.")

        if (!localUser.isActive) {
            return@withContext AuthResult.Error("Access suspended by administrator. Contact your on-duty supervisor.")
        }

        if (localUser.role != portalRole) {
            val expectedPortal = when (localUser.role) {
                UserRole.ADMIN -> "Admin Console"
                UserRole.SUPERVISOR -> "Supervisor Dashboard"
                else -> "Staff Portal"
            }
            return@withContext AuthResult.Error("This credential belongs to the $expectedPortal.")
        }

        val expectedHash = secureVault.hashPassword(password)
        if (remoteToken == null && localUser.passwordHash != expectedHash) {
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = cleanId,
                    action = "AUTH_FAILED",
                    detail = "Invalid access credential attempted on $portalRole portal.",
                    severity = "WARN"
                )
            )
            return@withContext AuthResult.Error("Invalid password for $cleanId.")
        }

        val sessionToken = remoteToken ?: "local-jwt-${UUID.randomUUID()}"
        val isEmployeePortal = localUser.role == UserRole.EMPLOYEE

        if (isEmployeePortal) {
            // Stage 1: App Login — authenticate and persist encrypted staff credentials inside the app.
            // Shift Login & locked Work Launcher activation happen in Stage 2 inside the app.
            secureVault.saveEnrolledStaffCredentials(
                userId = localUser.id,
                employeeCode = localUser.employeeCode,
                rawPassword = password
            )
            secureVault.recordPrivacyConsent(System.currentTimeMillis())
            recordDevicePosture(localUser)

            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = localUser.employeeCode,
                    action = "APP_LOGIN_SAVED",
                    detail = if (remoteToken != null) {
                        "Completed first-time Staff App Login via API. Credentials saved for in-app Shift Login."
                    } else {
                        "Completed first-time Staff App Login offline. Credentials saved for in-app Shift Login."
                    },
                    severity = "INFO"
                )
            )
            SyncScheduler.triggerImmediateSync(context)
            return@withContext AuthResult.Success(localUser, remoteAuthenticated = remoteToken != null)
        }

        // Admin & Supervisor portals open directly into their dashboards
        secureVault.saveSession(
            userId = localUser.id,
            employeeCode = localUser.employeeCode,
            role = localUser.role,
            token = sessionToken,
            shiftActive = false
        )

        recordDevicePosture(localUser)

        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = localUser.employeeCode,
                action = "AUTH_SUCCESS",
                detail = if (remoteToken != null) {
                    "Authenticated via KV Workplace API ($portalRole)."
                } else {
                    "Authenticated via Keystore-verified offline ledger ($portalRole)."
                },
                severity = "INFO"
            )
        )
        SyncScheduler.triggerImmediateSync(context)
        AuthResult.Success(localUser, remoteAuthenticated = remoteToken != null)
    }

    /**
     * One-tap Shift Login using saved Keystore-encrypted staff credentials.
     * Automatically starts shift attendance and opens the locked KV Workplace Launcher with zero extra clicks.
     */
    suspend fun shiftLoginWithSavedAccount(): AuthResult = withContext(Dispatchers.IO) {
        ensureBootstrapData()
        val prefs = secureVault.getSnapshot()
        val savedCode = prefs.savedStaffEmployeeCode
        val savedPassword = prefs.savedStaffPassword
        if (savedCode.isNullOrBlank()) {
            return@withContext AuthResult.Error("No saved staff account found. Please sign in once with your Employee ID and password.")
        }

        val localUser = dao.findEmployeeByCode(savedCode)
            ?: return@withContext AuthResult.Error("Saved account '$savedCode' was removed from the directory.")

        if (!localUser.isActive) {
            return@withContext AuthResult.Error("Access suspended by administrator. Contact your on-duty supervisor.")
        }

        if (!savedPassword.isNullOrBlank()) {
            val expectedHash = secureVault.hashPassword(savedPassword)
            if (localUser.passwordHash != expectedHash) {
                return@withContext AuthResult.Error("Saved credential expired. Please sign in again with your updated password.")
            }
        }

        val remoteToken: String? = if (!savedPassword.isNullOrBlank()) {
            runCatching {
                val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
                val res = api.login(LoginRequestDto(savedCode, savedPassword, UserRole.EMPLOYEE))
                if (res.isSuccessful) res.body()?.accessToken else null
            }.getOrNull()
        } else null

        val sessionToken = remoteToken ?: "local-jwt-${UUID.randomUUID()}"
        secureVault.recordPrivacyConsent(System.currentTimeMillis())
        secureVault.saveSession(
            userId = localUser.id,
            employeeCode = localUser.employeeCode,
            role = UserRole.EMPLOYEE,
            token = sessionToken,
            shiftActive = true
        )
        recordDevicePosture(localUser)

        if (dao.getActiveSession(localUser.id) == null) {
            clockIn(localUser)
        }

        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = localUser.employeeCode,
                action = "SHIFT_LOGIN_SAVED",
                detail = "Started shift and launched KV Workplace DPC Launcher using saved Keystore credentials.",
                severity = "INFO"
            )
        )
        SyncScheduler.triggerImmediateSync(context)
        AuthResult.Success(localUser, remoteAuthenticated = remoteToken != null)
    }

    /**
     * Ends active shift, unlocks DPC Work Launcher, and returns to the saved Shift Login screen
     * while preserving the staff member's saved ID & password.
     */
    suspend fun shiftLogout(actorCode: String, employee: EmployeeEntity?) = withContext(Dispatchers.IO) {
        if (employee != null && dao.getActiveSession(employee.id) != null) {
            clockOut(employee)
        }
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "SHIFT_LOGOUT",
                detail = "Completed shift logout, released Work Launcher lock, and retained saved staff credentials.",
                severity = "INFO"
            )
        )
        secureVault.clearSession()
    }

    suspend fun forgetSavedStaffAccount(actorCode: String) = withContext(Dispatchers.IO) {
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "SAVED_CREDENTIALS_CLEARED",
                detail = "Cleared saved staff credentials on device for account switch.",
                severity = "INFO"
            )
        )
        secureVault.clearEnrolledStaffCredentials()
    }

    suspend fun acceptPrivacyConsent(employee: EmployeeEntity) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        secureVault.recordPrivacyConsent(now)
        recordDevicePosture(employee, consentAcceptedAt = now)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = "BYOD_CONSENT_SIGNED",
                detail = "Accepted KV Workplace BYOD launcher & shift telemetry policy.",
                severity = "INFO"
            )
        )
    }

    suspend fun signOut(actorCode: String) = withContext(Dispatchers.IO) {
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "SESSION_SIGNED_OUT",
                detail = "Cleared Keystore-encrypted session tokens and exited Work Launcher.",
                severity = "INFO"
            )
        )
        secureVault.clearSession()
    }

    suspend fun updateServerUrl(url: String) = withContext(Dispatchers.IO) {
        secureVault.updateServerUrl(url)
    }

    suspend fun testBackendConnection(): Result<String> = withContext(Dispatchers.IO) {
        val prefs = secureVault.getSnapshot()
        runCatching {
            val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
            val response = api.checkHealth()
            if (response.isSuccessful) {
                val body = response.body()
                "Connected (${response.code()}): ${body?.service ?: "KV Workplace API"} / DB: ${body?.database ?: "PostgreSQL OK"}"
            } else {
                error("Server responded HTTP ${response.code()}")
            }
        }
    }

    fun triggerImmediateSync() {
        SyncScheduler.triggerImmediateSync(context)
    }

    /**
     * Staff clock-in: records shift timestamps cleanly without showing location UI to staff.
     * If device location permission is already enabled by admin policy, silently attaches geofence check for admin reporting.
     */
    suspend fun clockIn(employee: EmployeeEntity): Result<AttendanceSessionEntity> =
        withContext(Dispatchers.IO) {
            val existing = dao.getActiveSession(employee.id)
            if (existing != null) {
                return@withContext Result.failure(IllegalStateException("Shift is already active."))
            }

            val site = dao.getActiveGeofenceSite()
            val locationResult = if (locationEngine.hasLocationPermission()) {
                locationEngine.captureCurrentLocation().getOrNull()
            } else null

            val distance = if (locationResult != null && site != null) {
                LocationEngine.distanceMeters(
                    locationResult.latitude,
                    locationResult.longitude,
                    site.latitude,
                    site.longitude
                )
            } else null

            val withinGeofence = if (distance != null && site != null) {
                distance <= site.radiusMeters
            } else false

            val now = System.currentTimeMillis()
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val scheduledMinutes = employee.shiftStartHour * 60 + employee.shiftStartMinute
            val actualMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val isLate = actualMinutes > scheduledMinutes + 15

            val session = AttendanceSessionEntity(
                id = UUID.randomUUID().toString(),
                employeeId = employee.id,
                employeeCode = employee.employeeCode,
                employeeName = employee.fullName,
                dateKey = dateKeyFormat.format(Date(now)),
                clockInAt = now,
                status = ShiftStatus.ACTIVE,
                clockInLat = locationResult?.latitude,
                clockInLng = locationResult?.longitude,
                clockInDistanceMeters = distance,
                withinGeofence = withinGeofence,
                siteName = site?.name ?: "KV Workplace HQ",
                isLate = isLate,
                syncStatus = SyncState.PENDING
            )
            dao.upsertAttendance(session)

            if (locationResult != null && site != null && distance != null) {
                dao.insertLocationPing(
                    LocationPingEntity(
                        employeeId = employee.id,
                        employeeCode = employee.employeeCode,
                        sessionId = session.id,
                        latitude = locationResult.latitude,
                        longitude = locationResult.longitude,
                        accuracyMeters = locationResult.accuracyMeters,
                        distanceToSiteMeters = distance,
                        withinGeofence = withinGeofence,
                        siteName = site.name,
                        provider = locationResult.provider,
                        recordedAt = now
                    )
                )
            }

            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = employee.employeeCode,
                    action = "SHIFT_CLOCK_IN",
                    detail = "Started shift in KV Workplace Controlled Launcher.",
                    severity = "INFO"
                )
            )
            SyncScheduler.triggerImmediateSync(context)
            Result.success(session)
        }

    suspend fun toggleBreak(employee: EmployeeEntity): Result<AttendanceSessionEntity> =
        withContext(Dispatchers.IO) {
            val active = dao.getActiveSession(employee.id)
                ?: return@withContext Result.failure(IllegalStateException("No active shift found."))

            val now = System.currentTimeMillis()
            val updated = if (active.status == ShiftStatus.ACTIVE) {
                active.copy(
                    status = ShiftStatus.ON_BREAK,
                    breakStartedAt = now,
                    syncStatus = SyncState.PENDING
                )
            } else {
                val addedMinutes = active.breakStartedAt?.let {
                    ((now - it) / 60_000L).toInt().coerceAtLeast(1)
                } ?: 0
                active.copy(
                    status = ShiftStatus.ACTIVE,
                    breakMinutes = active.breakMinutes + addedMinutes,
                    breakStartedAt = null,
                    syncStatus = SyncState.PENDING
                )
            }
            dao.updateAttendance(updated)
            SyncScheduler.triggerImmediateSync(context)
            Result.success(updated)
        }

    suspend fun clockOut(employee: EmployeeEntity): Result<AttendanceSessionEntity> =
        withContext(Dispatchers.IO) {
            val active = dao.getActiveSession(employee.id)
                ?: return@withContext Result.failure(IllegalStateException("No active shift to close."))

            val now = System.currentTimeMillis()
            val pendingBreakMinutes = if (active.status == ShiftStatus.ON_BREAK && active.breakStartedAt != null) {
                ((now - active.breakStartedAt) / 60_000L).toInt().coerceAtLeast(1)
            } else 0

            val closed = active.copy(
                clockOutAt = now,
                breakMinutes = active.breakMinutes + pendingBreakMinutes,
                breakStartedAt = null,
                status = ShiftStatus.COMPLETED,
                syncStatus = SyncState.PENDING
            )
            dao.updateAttendance(closed)

            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = employee.employeeCode,
                    action = "SHIFT_CLOCK_OUT",
                    detail = "Closed shift for ${closed.dateKey}. Break total: ${closed.breakMinutes}m.",
                    severity = "INFO"
                )
            )
            SyncScheduler.triggerImmediateSync(context)
            Result.success(closed)
        }

    /**
     * Admin-managed GPS audit ping (location is handled exclusively by Admin).
     */
    suspend fun captureAdminLocationAudit(admin: EmployeeEntity): Result<LocationPingEntity> =
        withContext(Dispatchers.IO) {
            val coordResult = locationEngine.captureCurrentLocation()
            val coord = coordResult.getOrElse { return@withContext Result.failure(it) }
            val site = dao.getActiveGeofenceSite()

            val distance = if (site != null) {
                LocationEngine.distanceMeters(
                    coord.latitude,
                    coord.longitude,
                    site.latitude,
                    site.longitude
                )
            } else 0.0

            val within = site == null || distance <= site.radiusMeters
            val ping = LocationPingEntity(
                employeeId = admin.id,
                employeeCode = admin.employeeCode,
                sessionId = null,
                latitude = coord.latitude,
                longitude = coord.longitude,
                accuracyMeters = coord.accuracyMeters,
                distanceToSiteMeters = distance,
                withinGeofence = within,
                siteName = site?.name ?: "KV Workplace HQ",
                provider = coord.provider,
                recordedAt = coord.capturedAt
            )
            dao.insertLocationPing(ping)
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = admin.employeeCode,
                    action = "ADMIN_LOCATION_AUDIT",
                    detail = "Captured admin site verification GPS fix (${distance.toInt()}m from ${ping.siteName}).",
                    severity = "INFO"
                )
            )
            SyncScheduler.triggerImmediateSync(context)
            Result.success(ping)
        }

    suspend fun recordCallDuration(
        employee: EmployeeEntity,
        direction: String,
        category: String,
        durationSeconds: Long,
        source: String,
        startedAt: Long,
        endedAt: Long
    ): CallDurationEntity = withContext(Dispatchers.IO) {
        val activeSession = dao.getActiveSession(employee.id)
        val entry = CallDurationEntity(
            employeeId = employee.id,
            employeeCode = employee.employeeCode,
            sessionId = activeSession?.id,
            direction = direction,
            category = category,
            durationSeconds = durationSeconds.coerceAtLeast(1L),
            source = source,
            startedAt = startedAt,
            endedAt = endedAt,
            privacyMasked = true,
            syncStatus = SyncState.PENDING
        )
        dao.insertCallLog(entry)
        SyncScheduler.triggerImmediateSync(context)
        entry
    }

    suspend fun logSupervisorDirectCall(actorCode: String, supervisor: SupervisorDeploymentEntity) =
        withContext(Dispatchers.IO) {
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = actorCode,
                    action = "SUPERVISOR_DIRECT_CALL",
                    detail = "Placed one-tap call to ${supervisor.fullName} (${supervisor.shiftType}).",
                    severity = "INFO"
                )
            )
        }

    suspend fun logLauncherAppLaunch(actorCode: String, app: AllowedAppEntity) =
        withContext(Dispatchers.IO) {
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = actorCode,
                    action = "LAUNCHER_APP_OPENED",
                    detail = "Launched admin-approved work app: ${app.displayName}.",
                    severity = "INFO"
                )
            )
        }

    suspend fun recordDevicePosture(
        employee: EmployeeEntity,
        consentAcceptedAt: Long? = null
    ): ManagedDeviceEntity = withContext(Dispatchers.IO) {
        val posture = workProfileInspector.inspect()
        val prefs = secureVault.getSnapshot()
        val device = ManagedDeviceEntity(
            id = "dev-${employee.id}",
            employeeId = employee.id,
            employeeCode = employee.employeeCode,
            deviceModel = posture.deviceModel,
            manufacturer = posture.manufacturer,
            androidVersion = posture.androidVersion,
            securityPatch = posture.securityPatch,
            isWorkProfile = posture.isWorkProfile,
            isScreenLockSecured = posture.isScreenLockSecured,
            isEncrypted = posture.isStorageEncrypted,
            consentAcceptedAt = consentAcceptedAt ?: prefs.privacyConsentTimestamp,
            lastSeenAt = System.currentTimeMillis(),
            complianceStatus = posture.complianceStatus,
            syncStatus = SyncState.PENDING
        )
        dao.upsertManagedDevice(device)
        device
    }

    // Admin: Allowed Launcher Apps Policy (also syncs real DPC Lock Task allowlist & package suspension)
    suspend fun setAllowedAppEnabled(adminCode: String, app: AllowedAppEntity, enabled: Boolean) =
        withContext(Dispatchers.IO) {
            dao.setAllowedWorkAppEnabled(app.id, enabled)
            val updatedList = dao.observeAllowedWorkApps().firstOrNull().orEmpty()
            com.example.device.KvDevicePolicyController.syncLockTaskAllowlist(context, updatedList)
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = adminCode,
                    action = "LAUNCHER_POLICY_UPDATED",
                    detail = "${app.displayName} ${if (enabled) "ENABLED" else "BLOCKED"} in staff Work Launcher & DPC allowlist.",
                    severity = "INFO"
                )
            )
        }

    suspend fun addAllowedWorkApp(
        adminCode: String,
        displayName: String,
        description: String,
        category: String,
        packageName: String,
        workingHoursOnly: Boolean
    ): Result<AllowedAppEntity> = withContext(Dispatchers.IO) {
        val cleanName = displayName.trim()
        val cleanPkg = packageName.trim()
        if (cleanName.isBlank() || cleanPkg.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Provide both an application display name and Android package name.")
            )
        }
        val key = "CUSTOM_${cleanPkg.replace(".", "_").uppercase()}"
        val existingCount = dao.countAllowedWorkApps()
        val entity = AllowedAppEntity(
            id = "app_${UUID.randomUUID().toString().take(8)}",
            appKey = key,
            displayName = cleanName,
            description = description.trim().ifBlank { "Admin-approved corporate app ($cleanPkg)" },
            category = category.trim().ifBlank { WorkAppCategory.CORPORATE },
            packageName = cleanPkg,
            workingHoursOnly = workingHoursOnly,
            isEnabled = true,
            isCustom = true,
            sortOrder = existingCount + 1
        )
        dao.upsertAllowedWorkApp(entity)
        val updatedList = dao.observeAllowedWorkApps().firstOrNull().orEmpty()
        com.example.device.KvDevicePolicyController.syncLockTaskAllowlist(context, updatedList)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "APPROVED_APP_ADDED",
                detail = "Added corporate app '${entity.displayName}' ($cleanPkg) in category ${entity.category}.",
                severity = "INFO"
            )
        )
        Result.success(entity)
    }

    suspend fun removeAllowedWorkApp(adminCode: String, app: AllowedAppEntity) = withContext(Dispatchers.IO) {
        dao.deleteAllowedWorkAppById(app.id)
        val updatedList = dao.observeAllowedWorkApps().firstOrNull().orEmpty()
        com.example.device.KvDevicePolicyController.syncLockTaskAllowlist(context, updatedList)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "APPROVED_APP_REMOVED",
                detail = "Removed '${app.displayName}' (${app.appKey}) from authorized launcher apps.",
                severity = "WARN"
            )
        )
    }

    /**
     * Administrator-controlled Emergency Unlock procedure inside a locked employee session.
     * Verifies Admin credentials, audits the emergency override, clocks out the active shift,
     * and clears the locked employee session.
     */
    suspend fun emergencyAdminUnlock(
        adminIdentifier: String,
        adminPassword: String,
        activeEmployee: EmployeeEntity?
    ): Result<String> = withContext(Dispatchers.IO) {
        ensureBootstrapData()
        val admin = dao.findEmployeeByCode(adminIdentifier.trim())
            ?: return@withContext Result.failure(IllegalArgumentException("Administrator account not found."))
        if (admin.role != UserRole.ADMIN || !admin.isActive) {
            return@withContext Result.failure(SecurityException("Only an active Administrator can perform Emergency Unlock."))
        }
        if (admin.passwordHash != secureVault.hashPassword(adminPassword)) {
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = adminIdentifier.trim(),
                    action = "EMERGENCY_UNLOCK_FAILED",
                    detail = "Invalid admin password attempted during emergency kiosk unlock.",
                    severity = "CRITICAL"
                )
            )
            return@withContext Result.failure(SecurityException("Invalid administrator password."))
        }
        if (activeEmployee != null && dao.getActiveSession(activeEmployee.id) != null) {
            clockOut(activeEmployee)
        }
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "EMERGENCY_ADMIN_UNLOCK",
                detail = "Administrator ${admin.employeeCode} performed emergency unlock for ${activeEmployee?.employeeCode ?: "device"}.",
                severity = "CRITICAL"
            )
        )
        secureVault.clearSession()
        Result.success("Emergency Admin Unlock authorized by ${admin.employeeCode}.")
    }

    // Admin: Supervisor Shift Deployment CRUD
    suspend fun saveSupervisor(
        adminCode: String,
        existingId: String?,
        fullName: String,
        roleTitle: String,
        department: String,
        phoneNumber: String,
        shiftType: String,
        shiftWindow: String
    ): Result<SupervisorDeploymentEntity> = withContext(Dispatchers.IO) {
        if (fullName.isBlank() || phoneNumber.filter { it.isDigit() }.length < 5) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter supervisor name and a valid direct phone number.")
            )
        }
        val entity = SupervisorDeploymentEntity(
            id = existingId ?: UUID.randomUUID().toString(),
            fullName = fullName.trim(),
            roleTitle = roleTitle.trim().ifBlank { "Shift Supervisor" },
            department = department.trim().ifBlank { "Operations" },
            phoneNumber = phoneNumber.trim(),
            shiftType = shiftType,
            shiftWindow = shiftWindow.trim().ifBlank { "08:00 – 16:00" },
            isActive = true,
            updatedAt = System.currentTimeMillis()
        )
        dao.upsertSupervisor(entity)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "SUPERVISOR_DEPLOYED",
                detail = "Assigned ${entity.fullName} to ${entity.shiftType} (${entity.shiftWindow}).",
                severity = "INFO"
            )
        )
        Result.success(entity)
    }

    suspend fun deleteSupervisor(adminCode: String, supervisor: SupervisorDeploymentEntity) =
        withContext(Dispatchers.IO) {
            dao.deleteSupervisorById(supervisor.id)
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = adminCode,
                    action = "SUPERVISOR_REMOVED",
                    detail = "Removed ${supervisor.fullName} from supervisor shift deployment.",
                    severity = "WARN"
                )
            )
        }

    // Admin: Staff Directory
    suspend fun enrollEmployee(
        adminCode: String,
        employeeCode: String,
        fullName: String,
        department: String,
        designation: String,
        shiftName: String,
        shiftStartHour: Int,
        shiftEndHour: Int,
        initialPassword: String
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        val cleanCode = employeeCode.trim().uppercase()
        if (cleanCode.isBlank() || fullName.isBlank() || initialPassword.length < 6) {
            return@withContext Result.failure(
                IllegalArgumentException("Provide Employee ID, Full Name, and password (min 6 chars).")
            )
        }
        if (dao.findEmployeeByCode(cleanCode) != null) {
            return@withContext Result.failure(
                IllegalStateException("Employee ID '$cleanCode' already exists.")
            )
        }
        val entity = EmployeeEntity(
            employeeCode = cleanCode,
            fullName = fullName.trim(),
            department = department.trim().ifBlank { "Operations" },
            designation = designation.trim().ifBlank { "Staff Member" },
            shiftName = shiftName.trim().ifBlank { "Standard Shift" },
            shiftStartHour = shiftStartHour.coerceIn(0, 23),
            shiftStartMinute = 0,
            shiftEndHour = shiftEndHour.coerceIn(0, 23),
            shiftEndMinute = 0,
            passwordHash = secureVault.hashPassword(initialPassword),
            role = UserRole.EMPLOYEE,
            isActive = true,
            workProfileRequired = true,
            syncStatus = SyncState.PENDING
        )
        dao.upsertEmployee(entity)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "EMPLOYEE_ENROLLED",
                detail = "Issued credentials for $cleanCode ($fullName) in ${entity.department}.",
                severity = "INFO"
            )
        )
        SyncScheduler.triggerImmediateSync(context)
        Result.success(entity)
    }

    suspend fun setEmployeeStatus(adminCode: String, employee: EmployeeEntity, isActive: Boolean) =
        withContext(Dispatchers.IO) {
            dao.updateEmployeeActiveStatus(employee.id, isActive)
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = adminCode,
                    action = if (isActive) "EMPLOYEE_ACTIVATED" else "EMPLOYEE_SUSPENDED",
                    detail = "${employee.employeeCode} (${employee.fullName}) access updated.",
                    severity = if (isActive) "INFO" else "WARN"
                )
            )
        }

    suspend fun saveGeofenceSite(
        adminCode: String,
        existingId: String?,
        name: String,
        address: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double
    ) = withContext(Dispatchers.IO) {
        val site = GeofenceSiteEntity(
            id = existingId ?: UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "KV Workplace HQ" },
            address = address.trim().ifBlank { "Primary Office Perimeter" },
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters.coerceIn(50.0, 25_000.0),
            isActive = true,
            updatedAt = System.currentTimeMillis()
        )
        dao.upsertGeofenceSite(site)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "GEOFENCE_UPDATED",
                detail = "Updated '${site.name}' perimeter to radius ${site.radiusMeters.toInt()}m.",
                severity = "INFO"
            )
        )
    }

    suspend fun generateExcelReportForShare(): Result<Pair<GeneratedReportFile, Intent>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val report = excelReportExporter.writeXlsxToCache(
                    attendance = dao.getAllAttendanceSnapshot(),
                    locations = dao.getAllLocationPingsSnapshot(),
                    calls = dao.getAllCallLogsSnapshot(),
                    devices = dao.getAllDevicesSnapshot(),
                    assignments = housekeepingDao.getAllAssignmentsSnapshot(),
                    qrScans = housekeepingDao.getAllQrScansSnapshot(),
                    complaints = housekeepingDao.getAllComplaintsSnapshot()
                )
                report to excelReportExporter.createShareIntent(report)
            }
        }

    suspend fun generateCsvReportForShare(): Result<Pair<GeneratedReportFile, Intent>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val report = excelReportExporter.writeCsvToCache(
                    attendance = dao.getAllAttendanceSnapshot(),
                    calls = dao.getAllCallLogsSnapshot()
                )
                report to excelReportExporter.createShareIntent(report)
            }
        }

    suspend fun saveExcelReportToUri(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        val bytes = excelReportExporter.buildXlsxBytes(
            attendance = dao.getAllAttendanceSnapshot(),
            locations = dao.getAllLocationPingsSnapshot(),
            calls = dao.getAllCallLogsSnapshot(),
            devices = dao.getAllDevicesSnapshot(),
            assignments = housekeepingDao.getAllAssignmentsSnapshot(),
            qrScans = housekeepingDao.getAllQrScansSnapshot(),
            complaints = housekeepingDao.getAllComplaintsSnapshot()
        )
        excelReportExporter.writeBytesToUri(uri, bytes)
    }

    suspend fun saveCsvReportToUri(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        val bytes = excelReportExporter.buildCsvBytes(
            attendance = dao.getAllAttendanceSnapshot(),
            calls = dao.getAllCallLogsSnapshot()
        )
        excelReportExporter.writeBytesToUri(uri, bytes)
    }

    suspend fun generateShiftRosterCsvForShare(): Result<Pair<GeneratedReportFile, Intent>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val employees = dao.observeAllEmployees().firstOrNull().orEmpty()
                val report = excelReportExporter.writeShiftRosterCsvToCache(employees)
                report to excelReportExporter.createShareIntent(report)
            }
        }

    suspend fun saveShiftRosterCsvToUri(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        val employees = dao.observeAllEmployees().firstOrNull().orEmpty()
        val bytes = excelReportExporter.buildShiftRosterCsvBytes(employees)
        excelReportExporter.writeBytesToUri(uri, bytes)
    }

    suspend fun importShiftRosterFromUri(
        adminCode: String,
        uri: Uri
    ): Result<ShiftRosterImportResult> = withContext(Dispatchers.IO) {
        val textResult = excelReportExporter.readTextFromUri(uri)
        val csvText = textResult.getOrElse { return@withContext Result.failure(it) }
        importShiftRosterFromCsvText(adminCode, csvText)
    }

    suspend fun importShiftRosterFromCsvText(
        adminCode: String,
        csvText: String
    ): Result<ShiftRosterImportResult> = withContext(Dispatchers.IO) {
        ensureBootstrapData()
        val (parsedRows, parseErrors) = excelReportExporter.parseShiftRosterCsv(csvText)
        val errors = parseErrors.toMutableList()
        if (parsedRows.isEmpty() && errors.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("No shift roster rows found in CSV file.")
            )
        }

        val allEmployees = dao.observeAllEmployees().firstOrNull().orEmpty()
        val updatedCodes = mutableListOf<String>()
        var skippedCount = parseErrors.size

        for (row in parsedRows) {
            val target = allEmployees.firstOrNull {
                it.employeeCode.equals(row.employeeCode, ignoreCase = true)
            }
            if (target == null) {
                skippedCount++
                errors += "Employee '${row.employeeCode}' not found in directory."
                continue
            }
            if (target.role != UserRole.EMPLOYEE) {
                skippedCount++
                errors += "Skipped '${row.employeeCode}' (only staff shifts can be bulk-updated)."
                continue
            }

            val updated = target.copy(
                department = row.department.ifBlank { target.department },
                designation = row.designation.ifBlank { target.designation },
                shiftName = row.shiftName,
                shiftStartHour = row.startHour.coerceIn(0, 23),
                shiftStartMinute = row.startMinute.coerceIn(0, 59),
                shiftEndHour = row.endHour.coerceIn(0, 23),
                shiftEndMinute = row.endMinute.coerceIn(0, 59),
                isActive = row.isActive ?: target.isActive,
                syncStatus = SyncState.PENDING
            )
            dao.upsertEmployee(updated)
            updatedCodes += updated.employeeCode
        }

        if (updatedCodes.isNotEmpty()) {
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = adminCode,
                    action = "SHIFT_ROSTER_IMPORTED",
                    detail = "Imported shift roster CSV: updated ${updatedCodes.size} staff (${updatedCodes.take(5).joinToString(", ")}), skipped $skippedCount.",
                    severity = "INFO"
                )
            )
            SyncScheduler.triggerImmediateSync(context)
        }

        Result.success(
            ShiftRosterImportResult(
                updatedCount = updatedCodes.size,
                skippedCount = skippedCount,
                updatedCodes = updatedCodes,
                errors = errors
            )
        )
    }

    suspend fun updateEmployeeShift(
        adminCode: String,
        employee: EmployeeEntity,
        shiftName: String,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        val cleanStartH = startHour.coerceIn(0, 23)
        val cleanStartM = startMinute.coerceIn(0, 59)
        val cleanEndH = endHour.coerceIn(0, 23)
        val cleanEndM = endMinute.coerceIn(0, 59)
        val cleanName = shiftName.trim().ifBlank {
            String.format(Locale.US, "Shift %02d:%02d-%02d:%02d", cleanStartH, cleanStartM, cleanEndH, cleanEndM)
        }
        val updated = employee.copy(
            shiftName = cleanName,
            shiftStartHour = cleanStartH,
            shiftStartMinute = cleanStartM,
            shiftEndHour = cleanEndH,
            shiftEndMinute = cleanEndM,
            syncStatus = SyncState.PENDING
        )
        dao.upsertEmployee(updated)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "EMPLOYEE_SHIFT_UPDATED",
                detail = String.format(
                    Locale.US,
                    "Updated %s shift to %s (%02d:%02d - %02d:%02d).",
                    updated.employeeCode,
                    cleanName,
                    cleanStartH,
                    cleanStartM,
                    cleanEndH,
                    cleanEndM
                ),
                severity = "INFO"
            )
        )
        SyncScheduler.triggerImmediateSync(context)
        Result.success(updated)
    }
}
