package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import com.example.data.local.AllowedAppEntity
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.CallDurationEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.GeofenceSiteEntity
import com.example.data.local.HousekeepingDao
import com.example.data.local.WorkplaceModeDao
import com.example.data.local.LocationPingEntity
import com.example.data.local.ManagedDeviceEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.OverdueShiftRecordEntity
import com.example.data.local.OverdueShiftSessionStatus
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.SessionPreferences
import com.example.data.local.ShiftContactType
import com.example.data.local.ShiftStatus
import com.example.data.local.StaffGender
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
import com.example.device.CapturedCoordinate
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
    private val excelReportExporter: ExcelReportExporter,
    private val workplaceModeDao: WorkplaceModeDao? = null,
    private val enterpriseDao: com.example.data.local.EnterprisePortalDao? = null,
    private val cloudSyncRepository: com.example.data.remote.FirestoreCloudSyncRepository? = null,
    private val centralBackupRepository: com.example.data.remote.CentralBackupRepository? = null,
    private val operationsSyncRepository: com.example.data.remote.CompanyOperationsSyncRepository? = null
) {
    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val bootstrapDone = AtomicBoolean(false)
    private val authInFlight = AtomicBoolean(false)

    val sessionPreferencesFlow: Flow<SessionPreferences> = secureVault.preferencesFlow
    val cloudSyncStatusFlow: kotlinx.coroutines.flow.StateFlow<com.example.data.remote.CloudSyncStatusUiState> =
        cloudSyncRepository?.syncState
            ?: kotlinx.coroutines.flow.MutableStateFlow(com.example.data.remote.CloudSyncStatusUiState())
    val centralBackupUiStateFlow: kotlinx.coroutines.flow.StateFlow<com.example.data.remote.SuperAdminCentralBackupUiState> =
        centralBackupRepository?.uiState
            ?: kotlinx.coroutines.flow.MutableStateFlow(com.example.data.remote.SuperAdminCentralBackupUiState())
    val companyRequestsFlow: kotlinx.coroutines.flow.StateFlow<List<com.example.data.remote.SyncedStaffRequestRecord>> =
        operationsSyncRepository?.companyRequests
            ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    val latestAdminUpdateFlow: kotlinx.coroutines.flow.StateFlow<com.example.data.remote.LiveAdminUpdateEvent?> =
        operationsSyncRepository?.latestAdminUpdate
            ?: kotlinx.coroutines.flow.MutableStateFlow(null)
    val recentAdminUpdatesFlow: kotlinx.coroutines.flow.StateFlow<List<com.example.data.remote.LiveAdminUpdateEvent>> =
        operationsSyncRepository?.recentAdminUpdates
            ?: kotlinx.coroutines.flow.MutableStateFlow(emptyList())

    fun dismissLatestAdminUpdate() {
        operationsSyncRepository?.dismissLatestAdminUpdate()
    }

    val allEmployeesFlow: Flow<List<EmployeeEntity>> = dao.observeAllEmployees()
    val allSupervisorsFlow: Flow<List<SupervisorDeploymentEntity>> = dao.observeAllSupervisors()
    val allowedWorkAppsFlow: Flow<List<AllowedAppEntity>> = dao.observeAllowedWorkApps()
    val allAttendanceFlow: Flow<List<AttendanceSessionEntity>> = dao.observeAllAttendance()
    val allLocationPingsFlow: Flow<List<LocationPingEntity>> = dao.observeAllLocationPings()
    val allCallLogsFlow: Flow<List<CallDurationEntity>> = dao.observeAllCallLogs()
    val geofenceSitesFlow: Flow<List<GeofenceSiteEntity>> = dao.observeGeofenceSites()
    val allDevicesFlow: Flow<List<ManagedDeviceEntity>> = dao.observeAllDevices()
    val auditLogsFlow: Flow<List<SecurityAuditEntity>> = dao.observeAuditLogs()
    val overdueShiftRecordsFlow: Flow<List<OverdueShiftRecordEntity>> = dao.observeAllOverdueShiftRecords()
    val pendingSyncCountFlow: Flow<Int> = dao.observePendingSyncCount()

    fun startLiveCloudSync(companyId: String, companyCode: String, companyName: String, portalRole: String? = null) {
        cloudSyncRepository?.startLiveCompanySync(companyId, companyCode, companyName, portalRole)
    }

    fun stopLiveCloudSync() {
        centralBackupRepository?.stopSuperAdminMonitoring()
        cloudSyncRepository?.stopLiveSync()
    }

    fun updateActiveCloudPortalRole(portalRole: String) {
        cloudSyncRepository?.updateActivePortalRole(portalRole)
    }

    suspend fun startSuperAdminBackupMonitoring() = withContext(Dispatchers.IO) {
        val companies = enterpriseDao?.getCompaniesSnapshot().orEmpty()
        centralBackupRepository?.startSuperAdminMonitoring(companies)
    }

    fun stopSuperAdminBackupMonitoring() {
        centralBackupRepository?.stopSuperAdminMonitoring()
    }

    suspend fun backupCompanyNow(company: com.example.data.local.CompanyEntity): Result<com.example.data.remote.CentralBackupSnapshotItem> {
        val repo = centralBackupRepository
            ?: return Result.failure(IllegalStateException("Centralized backup service not initialized."))
        return repo.createVerifiedCompanyBackup(company, triggerType = "MANUAL")
    }

    suspend fun backupAllCompaniesNow(): Result<Int> = withContext(Dispatchers.IO) {
        val repo = centralBackupRepository
            ?: return@withContext Result.failure(IllegalStateException("Centralized backup service not initialized."))
        val companies = enterpriseDao?.getCompaniesSnapshot().orEmpty()
        repo.backupAllCompanies(companies, triggerType = "MANUAL")
    }

    suspend fun verifyBackupIntegrity(backup: com.example.data.remote.CentralBackupSnapshotItem): Result<Boolean> {
        val repo = centralBackupRepository
            ?: return Result.failure(IllegalStateException("Centralized backup service not initialized."))
        return repo.verifyBackupIntegrity(backup)
    }

    suspend fun restoreVerifiedBackup(
        backup: com.example.data.remote.CentralBackupSnapshotItem,
        actorCode: String,
    ): Result<String> {
        val repo = centralBackupRepository
            ?: return Result.failure(IllegalStateException("Centralized backup service not initialized."))
        return repo.restoreVerifiedBackup(backup, actorCode)
    }

    suspend fun updateAutoBackupSchedule(
        enabled: Boolean,
        intervalHours: Int,
        retentionCount: Int,
    ): Result<String> {
        val repo = centralBackupRepository
            ?: return Result.failure(IllegalStateException("Centralized backup service not initialized."))
        return repo.updateAutoBackupSchedule(enabled, intervalHours, retentionCount)
    }

    suspend fun resolveFailedSyncAudit(auditId: String): Result<Unit> {
        val repo = centralBackupRepository
            ?: return Result.failure(IllegalStateException("Centralized backup service not initialized."))
        return repo.resolveFailedSyncAudit(auditId)
    }

    suspend fun retryFailedSyncAudit(audit: com.example.data.remote.SystemSyncAuditItem): Result<String> =
        withContext(Dispatchers.IO) {
            val repo = centralBackupRepository
                ?: return@withContext Result.failure(IllegalStateException("Centralized backup service not initialized."))
            val company = enterpriseDao?.findCompanyById(audit.companyId)
            repo.retryFailedSyncAudit(audit, company)
        }

    suspend fun setCompanyMemberSyncRole(
        companyId: String,
        memberUid: String,
        companyCode: String,
        syncRole: String,
    ): Result<Unit> {
        val cloud = cloudSyncRepository
            ?: return Result.failure(IllegalStateException("Cloud sync service not initialized."))
        return cloud.setCompanyMemberSyncRole(companyId, memberUid, companyCode, syncRole)
    }

    suspend fun changeSuperAdminBackupEmail(
        superAdminEmployeeId: String,
        currentEmailInput: String,
        currentPasswordInput: String,
        newEmailInput: String,
        confirmNewEmailInput: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val repo = centralBackupRepository
            ?: return@withContext Result.failure(IllegalStateException("Centralized backup service not initialized."))
        repo.changeSuperAdminEmail(
            currentEmailInput = currentEmailInput,
            currentPasswordInput = currentPasswordInput,
            newEmailInput = newEmailInput,
            confirmNewEmailInput = confirmNewEmailInput,
            verifySuperAdminPassword = { candidatePassword ->
                val emp = dao.findEmployeeById(superAdminEmployeeId)
                emp != null &&
                    (emp.isSuperAdmin || emp.employeeCode.equals("admin", ignoreCase = true)) &&
                    secureVault.verifyPasswordHash(candidatePassword, emp.passwordHash)
            }
        )
    }

    fun isCloudSyncConnected(): Boolean = cloudSyncRepository?.isCloudAuthenticated() == true

    suspend fun forceCloudSyncNow(
        companyIdOverride: String? = null,
        actorCode: String = "admin",
        pushLocalFirst: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        val cloud = cloudSyncRepository
            ?: return@withContext Result.failure(IllegalStateException("Cloud sync not configured."))
        if (!cloud.isCloudAuthenticated()) {
            return@withContext Result.failure(IllegalStateException("Sign in with Google to enable live multi-phone sync."))
        }
        val (cid, ccode, cname) = resolveCompanySyncTarget(companyIdOverride)
        cloud.forceFullSync(
            companyId = cid,
            companyCode = ccode,
            companyName = cname,
            actorCode = actorCode,
            pushLocalFirst = pushLocalFirst
        )
    }

    private suspend fun resolveCompanySyncTarget(companyIdOverride: String? = null): Triple<String, String, String> {
        val prefs = secureVault.getSnapshot()
        val rawCid = companyIdOverride?.takeIf { it.isNotBlank() }
            ?: prefs.verifiedCompanyId?.takeIf { it.isNotBlank() }
            ?: "comp-carelon"
        val companyRow = enterpriseDao?.findCompanyById(rawCid)
        val ccode = companyRow?.companyCode?.takeIf { it.isNotBlank() }
            ?: cloudSyncRepository?.resolvedCloudCompanyCode()?.takeIf { it.isNotBlank() }
            ?: prefs.verifiedCompanyCode?.takeIf { it.isNotBlank() }
            ?: "CARELONDTSS"
        val cid = cloudSyncRepository?.resolveAuthoritativeCompanyId(rawCid, ccode) ?: rawCid
        val cname = companyRow?.name?.takeIf { it.isNotBlank() }
            ?: cloudSyncRepository?.resolvedCloudCompanyName()?.takeIf { it.isNotBlank() }
            ?: prefs.verifiedCompanyName?.takeIf { it.isNotBlank() }
            ?: "Carelon"
        return Triple(cid, ccode, cname)
    }

    private suspend fun publishSupervisorsToCloudIfConnected(companyId: String, actorCode: String): Boolean {
        val cloud = cloudSyncRepository ?: return false
        if (!cloud.isCloudAuthenticated()) {
            cloud.queuePendingTopic(com.example.data.remote.PendingSyncTopic.SUPERVISORS, actorCode)
            return false
        }
        val (cid, ccode, cname) = resolveCompanySyncTarget(companyId)
        return cloud.publishSupervisorsForCompany(cid, ccode, cname, actorCode).isSuccess
    }

    private suspend fun publishGeofenceToCloudIfConnected(site: GeofenceSiteEntity, actorCode: String): Boolean {
        val cloud = cloudSyncRepository ?: return false
        if (!cloud.isCloudAuthenticated()) {
            cloud.queuePendingTopic(com.example.data.remote.PendingSyncTopic.GEOFENCE, actorCode)
            return false
        }
        val (cid, ccode, cname) = resolveCompanySyncTarget(site.companyId)
        return cloud.publishGeofenceForCompany(site.copy(companyId = cid), ccode, cname, actorCode).isSuccess
    }

    private suspend fun publishDirectoryToCloudIfConnected(companyId: String, actorCode: String): Boolean {
        val cloud = cloudSyncRepository ?: return false
        if (!cloud.isCloudAuthenticated()) {
            cloud.queuePendingTopic(com.example.data.remote.PendingSyncTopic.DIRECTORY, actorCode)
            return false
        }
        val (cid, ccode, cname) = resolveCompanySyncTarget(companyId)
        return cloud.publishDirectoryForCompany(cid, ccode, cname, actorCode).isSuccess
    }

    private suspend fun publishAttendanceToCloudIfConnected(companyId: String, actorCode: String): Boolean {
        val cloud = cloudSyncRepository ?: return false
        if (!cloud.isCloudAuthenticated()) {
            cloud.queuePendingTopic(com.example.data.remote.PendingSyncTopic.ATTENDANCE, actorCode)
            return false
        }
        val (cid, ccode, cname) = resolveCompanySyncTarget(companyId)
        return cloud.publishAttendanceForCompany(cid, ccode, cname, actorCode).isSuccess
    }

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
                // 1st Preference: Shift-Wise Mobile Numbers
                SupervisorDeploymentEntity(
                    id = "shift-mobile-morning",
                    fullName = "Morning Shift Mobile Desk",
                    roleTitle = "Current Shift Mobile",
                    department = "Shift Control Desk",
                    phoneNumber = "+91 9876500100",
                    shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
                    shiftWindow = "07:00 – 16:00 (Morning Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SHIFT_MOBILE,
                    supervisorGender = StaffGender.ALL,
                    shiftName = "Morning Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "shift-mobile-afternoon",
                    fullName = "Afternoon Shift Mobile Desk",
                    roleTitle = "Current Shift Mobile",
                    department = "Shift Control Desk",
                    phoneNumber = "+91 9876500200",
                    shiftType = SupervisorShiftSlot.STAFF_SHIFT,
                    shiftWindow = "14:00 – 23:00 (Afternoon Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SHIFT_MOBILE,
                    supervisorGender = StaffGender.ALL,
                    shiftName = "Afternoon Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "shift-mobile-night",
                    fullName = "Night Shift Mobile Desk",
                    roleTitle = "Current Shift Mobile",
                    department = "Shift Control Desk",
                    phoneNumber = "+91 9876500300",
                    shiftType = SupervisorShiftSlot.NEXT_SHIFT,
                    shiftWindow = "22:00 – 07:00 (Night Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SHIFT_MOBILE,
                    supervisorGender = StaffGender.ALL,
                    shiftName = "Night Shift"
                ),
                // 2nd Preference: Gender-Matched On-Duty Shift Supervisors
                SupervisorDeploymentEntity(
                    id = "sup-gents-morning",
                    fullName = "Rajesh Verma (SUP-101)",
                    roleTitle = "On-Duty Gents Supervisor",
                    department = "Facility & Housekeeping",
                    phoneNumber = "+91 9876540101",
                    shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
                    shiftWindow = "07:00 – 16:00 (Morning Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.MALE,
                    shiftName = "Morning Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-ladies-morning",
                    fullName = "Meera Krishnan (SUP-102)",
                    roleTitle = "On-Duty Ladies Supervisor",
                    department = "Facility & Housekeeping",
                    phoneNumber = "+91 9876540102",
                    shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
                    shiftWindow = "07:00 – 16:00 (Morning Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.FEMALE,
                    shiftName = "Morning Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-gents-afternoon",
                    fullName = "Arjun Dev (SUP-103)",
                    roleTitle = "On-Duty Gents Supervisor",
                    department = "Evening Operations",
                    phoneNumber = "+91 9876540103",
                    shiftType = SupervisorShiftSlot.STAFF_SHIFT,
                    shiftWindow = "14:00 – 23:00 (Afternoon Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.MALE,
                    shiftName = "Afternoon Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-ladies-afternoon",
                    fullName = "Lakshmi Menon (SUP-104)",
                    roleTitle = "On-Duty Ladies Supervisor",
                    department = "Evening Operations",
                    phoneNumber = "+91 9876540104",
                    shiftType = SupervisorShiftSlot.STAFF_SHIFT,
                    shiftWindow = "14:00 – 23:00 (Afternoon Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.FEMALE,
                    shiftName = "Afternoon Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-gents-night",
                    fullName = "Vikram Singh (SUP-105)",
                    roleTitle = "On-Duty Gents Supervisor",
                    department = "Night Operations",
                    phoneNumber = "+91 9876540105",
                    shiftType = SupervisorShiftSlot.NEXT_SHIFT,
                    shiftWindow = "22:00 – 07:00 (Night Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.MALE,
                    shiftName = "Night Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-ladies-night",
                    fullName = "Shalini Rao (SUP-106)",
                    roleTitle = "On-Duty Ladies Supervisor",
                    department = "Night Operations",
                    phoneNumber = "+91 9876540106",
                    shiftType = SupervisorShiftSlot.NEXT_SHIFT,
                    shiftWindow = "22:00 – 07:00 (Night Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.FEMALE,
                    shiftName = "Night Shift"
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
                syncStatus = SyncState.SYNCED,
                gender = StaffGender.MALE,
                isSuperAdmin = true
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
                syncStatus = SyncState.SYNCED,
                gender = StaffGender.MALE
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
                syncStatus = SyncState.SYNCED,
                gender = StaffGender.FEMALE
            )
            val carelonAdmin = EmployeeEntity(
                id = UUID.randomUUID().toString(),
                employeeCode = "CAR-ADMIN",
                fullName = "Carelon Operations Admin",
                department = "Operations Administration",
                designation = "Company Administrator",
                shiftName = "Executive 08:30–17:30",
                shiftStartHour = 8,
                shiftStartMinute = 30,
                shiftEndHour = 17,
                shiftEndMinute = 30,
                passwordHash = secureVault.hashPassword("Admin@KV2026"),
                role = UserRole.ADMIN,
                isActive = true,
                workProfileRequired = true,
                syncStatus = SyncState.SYNCED,
                gender = StaffGender.MALE,
                companyId = "comp-carelon",
                companyName = "Carelon",
                isSuperAdmin = false
            )
            val abcStaff = EmployeeEntity(
                id = UUID.randomUUID().toString(),
                employeeCode = "ABC-2001",
                fullName = "Rohan Kulkarni",
                department = "Facility Operations",
                designation = "Site Associate",
                shiftName = "Day Shift 09:00–18:00",
                shiftStartHour = 9,
                shiftStartMinute = 0,
                shiftEndHour = 18,
                shiftEndMinute = 0,
                passwordHash = secureVault.hashPassword("KVWork@2026"),
                role = UserRole.EMPLOYEE,
                isActive = true,
                workProfileRequired = true,
                syncStatus = SyncState.SYNCED,
                gender = StaffGender.MALE,
                companyId = "comp-abc-facility",
                companyName = "ABC Facility Services",
                buildingName = "ABC Plaza Main",
                assignedFloorName = "1st Floor"
            )
            val xyzStaff = EmployeeEntity(
                id = UUID.randomUUID().toString(),
                employeeCode = "XYZ-3001",
                fullName = "Meera Krishnan",
                department = "Workspace Operations",
                designation = "Workspace Coordinator",
                shiftName = "Day Shift 09:00–18:00",
                shiftStartHour = 9,
                shiftStartMinute = 0,
                shiftEndHour = 18,
                shiftEndMinute = 0,
                passwordHash = secureVault.hashPassword("KVWork@2026"),
                role = UserRole.EMPLOYEE,
                isActive = true,
                workProfileRequired = true,
                syncStatus = SyncState.SYNCED,
                gender = StaffGender.FEMALE,
                companyId = "comp-xyz-workspace",
                companyName = "XYZ Workspace",
                buildingName = "XYZ Innovation Hub",
                assignedFloorName = "2nd Floor"
            )
            dao.upsertEmployee(admin)
            dao.upsertEmployee(carelonAdmin)
            dao.upsertEmployee(staff1)
            dao.upsertEmployee(staff2)
            dao.upsertEmployee(abcStaff)
            dao.upsertEmployee(xyzStaff)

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

    /**
     * Unified Common Login for ALL 4 roles:
     * - Staff (EMPLOYEE) -> Staff Portal / WorkLauncherActivity
     * - Supervisor (SUPERVISOR) -> Supervisor Portal
     * - Company Admin (ADMIN, !isSuperAdmin) -> Assigned Company Admin Portal
     * - Super Admin (ADMIN, isSuperAdmin) -> Super Admin Platform Control
     *
     * When [portalRole] is null (default Common Login), role is detected automatically
     * from the authenticated account record. Preserves existing Admin & Super Admin credentials
     * without modification, enforces company status & isolation, and persists encrypted
     * Remember Me session tokens.
     */
    suspend fun authenticate(
        identifier: String,
        password: String,
        portalRole: String? = null,
        rememberMe: Boolean = true
    ): AuthResult = withContext(Dispatchers.IO) {
        if (!authInFlight.compareAndSet(false, true)) {
            return@withContext AuthResult.Error("Sign-in is already in progress. Please wait.")
        }
        try {
            ensureBootstrapData()
            val cleanId = identifier.trim()
            if (cleanId.isBlank() || password.isBlank()) {
                return@withContext AuthResult.Error("Enter both your Login / Employee ID and password.")
            }

            val prefs = secureVault.getSnapshot()
            val localUser = dao.findEmployeeByCode(cleanId)
                ?: return@withContext AuthResult.Error("Invalid Login ID or password. Account '$cleanId' was not found.")

            if (!localUser.isActive) {
                dao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = cleanId,
                        action = "DEACTIVATED_LOGIN_BLOCKED",
                        detail = "Blocked sign-in attempt for deactivated account $cleanId.",
                        severity = "WARN"
                    )
                )
                return@withContext AuthResult.Error("Account deactivated by administrator. Contact your Admin or Super Admin.")
            }

            val isSuperAdmin = localUser.role == UserRole.ADMIN &&
                (localUser.isSuperAdmin || localUser.employeeCode.equals("admin", ignoreCase = true))

            // Verify company active status and tenant isolation for non-Super-Admin accounts
            val assignedCompany = enterpriseDao?.findCompanyById(localUser.companyId)
                ?: enterpriseDao?.getCompaniesSnapshot()?.firstOrNull {
                    it.name.equals(localUser.companyName, ignoreCase = true)
                }

            if (!isSuperAdmin && assignedCompany != null && !assignedCompany.effectiveActive) {
                dao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = cleanId,
                        action = "INACTIVE_COMPANY_LOGIN_BLOCKED",
                        detail = "Blocked sign-in for $cleanId because company '${assignedCompany.name}' is ${assignedCompany.companyStatus}.",
                        severity = "WARN"
                    )
                )
                return@withContext AuthResult.Error(
                    "Company account '${assignedCompany.name}' is currently inactive or suspended."
                )
            }

            if (!isSuperAdmin) {
                if (!prefs.hasVerifiedActiveCompany) {
                    return@withContext AuthResult.Error(
                        "Company verification required. Please verify your Company Code first."
                    )
                }
                val matchesVerifiedCompany = localUser.companyId == prefs.verifiedCompanyId ||
                    localUser.companyName.equals(prefs.verifiedCompanyName, ignoreCase = true)
                if (!matchesVerifiedCompany) {
                    dao.insertAuditLog(
                        SecurityAuditEntity(
                            actorCode = cleanId,
                            action = "CROSS_COMPANY_LOGIN_BLOCKED",
                            detail = "Blocked cross-tenant login attempt for $cleanId (${localUser.companyName}) under verified company ${prefs.verifiedCompanyName} (${prefs.verifiedCompanyCode}).",
                            severity = "CRITICAL"
                        )
                    )
                    return@withContext AuthResult.Error(
                        "Access denied: Account '$cleanId' does not belong to ${prefs.verifiedCompanyName}."
                    )
                }
            }

            // Optional explicit portal role guard (used only if caller specifies a portal)
            if (portalRole != null && localUser.role != portalRole) {
                val expectedPortal = when (localUser.role) {
                    UserRole.ADMIN -> "Admin Console"
                    UserRole.SUPERVISOR -> "Supervisor Dashboard"
                    else -> "Staff Portal"
                }
                return@withContext AuthResult.Error("This credential belongs to the $expectedPortal.")
            }

            val nowMillis = System.currentTimeMillis()
            if (localUser.lockedUntilMillis > nowMillis) {
                val minsLeft = ((localUser.lockedUntilMillis - nowMillis) / 60_000L).coerceAtLeast(1L)
                return@withContext AuthResult.Error("Account temporarily locked after repeated failed attempts. Try again in $minsLeft min or contact Admin.")
            }

            // Fast local verification first (no UI blocking on unreachable backend timeout)
            val normalizedInputDigits = password.filter { it.isDigit() }
            val normalizedPhoneDigits = localUser.contactNumber.filter { it.isDigit() }
            val matchesStoredHash = secureVault.verifyPasswordHash(password, localUser.passwordHash)
            val matchesInitialMobile = localUser.initialPasswordActive &&
                normalizedPhoneDigits.length >= 10 &&
                (password.trim() == localUser.contactNumber.trim() ||
                    normalizedInputDigits == normalizedPhoneDigits ||
                    (normalizedInputDigits.length == 10 && normalizedPhoneDigits.endsWith(normalizedInputDigits)))
            val matchesInitialDefaultStaffPwd = localUser.initialPasswordActive &&
                localUser.role == UserRole.EMPLOYEE &&
                password == DEFAULT_STAFF_INITIAL_PASSWORD

            // Optional fast-timeout remote authentication ONLY if local hash didn't match
            val remoteToken: String? = if (!matchesStoredHash && !matchesInitialMobile && !matchesInitialDefaultStaffPwd) {
                kotlinx.coroutines.withTimeoutOrNull(1800L) {
                    runCatching {
                        val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
                        val res = api.login(
                            LoginRequestDto(
                                identifier = cleanId,
                                password = password,
                                portal = localUser.role,
                                companyId = prefs.verifiedCompanyId ?: localUser.companyId,
                                companyCode = prefs.verifiedCompanyCode ?: assignedCompany?.companyCode
                            )
                        )
                        if (res.isSuccessful) res.body()?.accessToken else null
                    }.getOrNull()
                }
            } else null

            if (remoteToken == null && !matchesStoredHash && !matchesInitialMobile && !matchesInitialDefaultStaffPwd) {
                val attempts = localUser.failedLoginAttempts + 1
                val lockUntil = if (attempts >= 5) nowMillis + 15 * 60_000L else 0L
                dao.upsertEmployee(
                    localUser.copy(
                        failedLoginAttempts = attempts,
                        lockedUntilMillis = lockUntil
                    )
                )
                dao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = cleanId,
                        action = if (lockUntil > 0L) "AUTH_LOCKED" else "AUTH_FAILED",
                        detail = if (lockUntil > 0L) {
                            "Account locked for 15 minutes after $attempts failed login attempts."
                        } else {
                            "Invalid password attempted for $cleanId (attempt $attempts/5)."
                        },
                        severity = if (lockUntil > 0L) "CRITICAL" else "WARN"
                    )
                )
                val errMsg = if (lockUntil > 0L) {
                    "Account locked for 15 minutes after 5 failed attempts. Use Forgot Password or contact Admin."
                } else {
                    "Invalid password for $cleanId (${5 - attempts} attempt(s) remaining)."
                }
                return@withContext AuthResult.Error(errMsg)
            }

            // Auto-bind verified company context only for Super Admin if none stored on device
            if (isSuperAdmin && !prefs.hasVerifiedActiveCompany) {
                val targetCompany = assignedCompany ?: enterpriseDao?.getCompaniesSnapshot()?.firstOrNull { it.effectiveActive }
                if (targetCompany != null) {
                    secureVault.saveVerifiedCompany(
                        companyId = targetCompany.id,
                        companyCode = targetCompany.companyCode,
                        companyName = targetCompany.name,
                        companyLogo = targetCompany.logoPath,
                        companyStatus = targetCompany.companyStatus
                    )
                }
            }

            val mustChange = localUser.mustChangePassword || matchesInitialMobile || matchesInitialDefaultStaffPwd
            val updatedUser = localUser.copy(
                failedLoginAttempts = 0,
                lockedUntilMillis = 0L,
                mustChangePassword = mustChange,
                lastLoginAt = nowMillis
            ).also { dao.upsertEmployee(it) }

            val sessionToken = remoteToken ?: "local-jwt-${UUID.randomUUID()}"
            val hasExistingActiveShift = dao.getActiveSession(updatedUser.id) != null
            val isExplicitTwoStageStaffEnrollment = portalRole == UserRole.EMPLOYEE &&
                updatedUser.role == UserRole.EMPLOYEE &&
                !updatedUser.mustChangePassword &&
                !hasExistingActiveShift

            if (isExplicitTwoStageStaffEnrollment) {
                // Stage 1 App Login enrollment: store credentials without launching active shift session yet
                secureVault.saveEnrolledStaffCredentials(
                    userId = updatedUser.id,
                    employeeCode = updatedUser.employeeCode,
                    rawPassword = password
                )
                secureVault.recordPrivacyConsent(nowMillis)
            } else {
                // Unified Common Login (or active shift / password change gate): persist Remember Me session
                secureVault.saveSession(
                    userId = updatedUser.id,
                    employeeCode = updatedUser.employeeCode,
                    role = updatedUser.role,
                    token = sessionToken,
                    shiftActive = hasExistingActiveShift
                )
                if (updatedUser.role == UserRole.EMPLOYEE && !updatedUser.mustChangePassword) {
                    if (rememberMe) {
                        secureVault.saveEnrolledStaffCredentials(
                            userId = updatedUser.id,
                            employeeCode = updatedUser.employeeCode,
                            rawPassword = password
                        )
                    }
                    secureVault.recordPrivacyConsent(nowMillis)
                }
            }

            recordDevicePosture(updatedUser)

            val roleLabel = when {
                isSuperAdmin -> "SUPER_ADMIN"
                else -> updatedUser.role
            }
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = updatedUser.employeeCode,
                    action = if (updatedUser.mustChangePassword) "FIRST_LOGIN_PASSWORD_CHANGE_REQUIRED" else "AUTH_SUCCESS",
                    detail = if (updatedUser.mustChangePassword) {
                        "Authenticated $roleLabel with initial/temporary password. Mandatory password change required."
                    } else {
                        "Authenticated $roleLabel (${updatedUser.companyName}) via unified login."
                    },
                    severity = "INFO"
                )
            )
            SyncScheduler.triggerImmediateSync(context)
            AuthResult.Success(updatedUser, remoteAuthenticated = remoteToken != null)
        } finally {
            authInFlight.set(false)
        }
    }

    /**
     * Checks whether the currently persisted Remember Me session is still valid.
     * Immediately revokes access if the user was deactivated or their company was deactivated/suspended.
     */
    suspend fun validateActiveSessionOrRevoke(userId: String): String? = withContext(Dispatchers.IO) {
        val user = dao.findEmployeeById(userId)
        if (user == null || !user.isActive) {
            secureVault.clearSession()
            secureVault.clearEnrolledStaffCredentials()
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = user?.employeeCode ?: userId,
                    action = "SESSION_REVOKED_ACCOUNT_INACTIVE",
                    detail = "Revoked saved session immediately because account is deactivated or removed.",
                    severity = "WARN"
                )
            )
            return@withContext "Your account has been deactivated by an administrator. Session revoked."
        }
        val isSuperAdmin = user.role == UserRole.ADMIN &&
            (user.isSuperAdmin || user.employeeCode.equals("admin", ignoreCase = true))
        if (!isSuperAdmin) {
            val company = enterpriseDao?.findCompanyById(user.companyId)
                ?: enterpriseDao?.getCompaniesSnapshot()?.firstOrNull {
                    it.name.equals(user.companyName, ignoreCase = true)
                }
            if (company != null && !company.effectiveActive) {
                secureVault.clearSession()
                secureVault.clearEnrolledStaffCredentials()
                dao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = user.employeeCode,
                        action = "SESSION_REVOKED_COMPANY_INACTIVE",
                        detail = "Revoked saved session because company '${company.name}' is ${company.companyStatus}.",
                        severity = "WARN"
                    )
                )
                return@withContext "Access revoked: Company '${company.name}' is inactive or suspended."
            }
        }
        null
    }

    companion object {
        const val DEFAULT_STAFF_INITIAL_PASSWORD = "KVWork@2026"
    }

    /**
     * One-tap Shift Login using saved Keystore-encrypted staff credentials.
     * Automatically starts shift attendance and opens the locked KV Workplace Launcher with zero extra clicks.
     */
    suspend fun shiftLoginWithSavedAccount(): AuthResult = withContext(Dispatchers.IO) {
        ensureBootstrapData()
        val prefs = secureVault.getSnapshot()
        if (!prefs.hasVerifiedActiveCompany) {
            return@withContext AuthResult.Error("Company verification is required before starting a shift.")
        }
        val savedCode = prefs.savedStaffEmployeeCode
        val savedPassword = prefs.savedStaffPassword
        if (savedCode.isNullOrBlank()) {
            return@withContext AuthResult.Error("No saved staff account found. Please sign in once with your Employee ID and password.")
        }

        val localUser = dao.findEmployeeByCode(savedCode)
            ?: return@withContext AuthResult.Error("Saved account '$savedCode' not found.")
        val matchesVerifiedCompany = localUser.companyId == prefs.verifiedCompanyId ||
            localUser.companyName.equals(prefs.verifiedCompanyName, ignoreCase = true)
        if (!matchesVerifiedCompany) {
            return@withContext AuthResult.Error("Saved account '$savedCode' does not belong to ${prefs.verifiedCompanyName}.")
        }

        if (!localUser.isActive) {
            return@withContext AuthResult.Error("Access suspended by administrator. Contact your on-duty supervisor.")
        }

        if (localUser.mustChangePassword) {
            return@withContext AuthResult.Error("Password change required. Sign in with your Employee ID to set a new password.")
        }

        if (!savedPassword.isNullOrBlank()) {
            if (!secureVault.verifyPasswordHash(savedPassword, localUser.passwordHash)) {
                return@withContext AuthResult.Error("Saved credential expired. Please sign in again with your updated password.")
            }
        }

        val remoteToken: String? = if (!savedPassword.isNullOrBlank()) {
            runCatching {
                val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
                val res = api.login(
                    LoginRequestDto(
                        identifier = savedCode,
                        password = savedPassword,
                        portal = UserRole.EMPLOYEE,
                        companyCode = prefs.verifiedCompanyCode,
                        companyId = prefs.verifiedCompanyId
                    )
                )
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
     * Ends active shift, unlocks DPC Work Launcher, cancels background auto-exit worker,
     * and returns to personal home launcher while preserving saved staff credentials.
     */
    suspend fun shiftLogout(actorCode: String, employee: EmployeeEntity?) = withContext(Dispatchers.IO) {
        if (employee != null && dao.getActiveSession(employee.id) != null) {
            clockOut(employee)
        }
        com.example.device.ShiftAutoExitScheduler.cancel(context)
        secureVault.saveDutyLockCheckpoint(active = false, shiftId = null)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "SHIFT_LOGOUT",
                detail = "Completed shift logout, released Work Launcher restrictions, and switched back to personal home launcher.",
                severity = "INFO"
            )
        )
        secureVault.clearSession()
    }

    /**
     * Automatic Staff Mode termination triggered when a staff member's assigned shift ends:
     * Shift Ends -> Automatic Logout -> Staff Mode Ends -> Restrictions Released -> Personal Home Launcher Opens.
     */
    suspend fun autoShiftCompleteLogout(
        employee: EmployeeEntity?,
        reason: String = "Automatic logout on shift completion"
    ): Result<String> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val activeShift = employee?.let { dao.getActiveSession(it.id) }
        if (employee != null && activeShift != null) {
            val pendingBreakMinutes = if (activeShift.status == ShiftStatus.ON_BREAK && activeShift.breakStartedAt != null) {
                ((now - activeShift.breakStartedAt) / 60_000L).toInt().coerceAtLeast(1)
            } else 0
            val closed = activeShift.copy(
                clockOutAt = now,
                breakMinutes = activeShift.breakMinutes + pendingBreakMinutes,
                breakStartedAt = null,
                status = ShiftStatus.COMPLETED,
                notes = activeShift.notes.takeIf { it.isNotBlank() }?.let { "$it | $reason" } ?: reason,
                syncStatus = SyncState.PENDING
            )
            dao.updateAttendance(closed)
            recordOrResolveOverdueRecordForSession(
                session = closed,
                employee = employee,
                resolvedStatus = OverdueShiftSessionStatus.AUTO_TERMINATED,
                resolutionNotes = reason,
                nowMillis = now
            )
            publishAttendanceToCloudIfConnected(closed.companyId.ifBlank { employee.companyId }, employee.employeeCode)
        }
        com.example.device.ShiftAutoExitScheduler.cancel(context)
        secureVault.saveDutyLockCheckpoint(active = false, shiftId = null)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee?.employeeCode ?: "SYSTEM",
                action = "AUTO_SHIFT_EXIT",
                detail = "$reason. Staff Mode ended, restrictions released, and personal home launcher restored.",
                severity = "INFO"
            )
        )
        secureVault.clearSession()
        SyncScheduler.triggerImmediateSync(context)
        Result.success("Shift completed automatically. Returning to personal home launcher.")
    }

    /**
     * Reconciles active staff attendance sessions against persisted overdue shift records so
     * the Supervisor Portal highlights all staff still logged in past shift end and preserves history.
     */
    suspend fun reconcileOverdueShiftRecords(): Int = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val employees = dao.getAllEmployeesSnapshot()
        val sessions = dao.getAllAttendanceSnapshot()
        val existing = dao.getAllOverdueShiftRecordsSnapshot()
        val upserts = com.example.device.OverdueShiftMonitorEngine.buildUpsertsForReconciliation(
            employees = employees,
            attendanceSessions = sessions,
            existingRecords = existing,
            nowMillis = now
        )
        if (upserts.isNotEmpty()) {
            dao.upsertOverdueShiftRecords(upserts)
        }
        upserts.size
    }

    /**
     * Allows a Supervisor to terminate an overdue staff session directly from the Supervisor Portal.
     * Automatically updates the overdue record status to AUTO_TERMINATED and preserves the record.
     */
    suspend fun supervisorTerminateOverdueSession(
        supervisor: EmployeeEntity,
        attendanceSessionId: String,
        employeeId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val session = dao.getAttendanceById(attendanceSessionId)
            ?: dao.getActiveSession(employeeId)
            ?: return@withContext Result.failure(IllegalStateException("Active shift session not found."))
        val employee = dao.findEmployeeById(session.employeeId)
        val note = "Session terminated by Supervisor ${supervisor.employeeCode} after shift end."
        val closed = if (session.status != ShiftStatus.COMPLETED || session.clockOutAt == null) {
            val pendingBreakMinutes = if (session.status == ShiftStatus.ON_BREAK && session.breakStartedAt != null) {
                ((now - session.breakStartedAt) / 60_000L).toInt().coerceAtLeast(1)
            } else 0
            session.copy(
                clockOutAt = now,
                breakMinutes = session.breakMinutes + pendingBreakMinutes,
                breakStartedAt = null,
                status = ShiftStatus.COMPLETED,
                notes = session.notes.takeIf { it.isNotBlank() }?.let { "$it | $note" } ?: note,
                syncStatus = SyncState.PENDING
            ).also { dao.updateAttendance(it) }
        } else {
            session
        }

        recordOrResolveOverdueRecordForSession(
            session = closed,
            employee = employee,
            resolvedStatus = OverdueShiftSessionStatus.AUTO_TERMINATED,
            resolutionNotes = note,
            nowMillis = now,
            forcePersistIfMissing = true
        )

        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = supervisor.employeeCode,
                action = "SUPERVISOR_TERMINATE_OVERDUE_SHIFT",
                detail = "Supervisor ${supervisor.employeeCode} terminated overdue session (${closed.id.take(8)}) for ${employee?.employeeCode ?: closed.employeeCode}.",
                severity = "HIGH"
            )
        )
        publishAttendanceToCloudIfConnected(
            closed.companyId.ifBlank { employee?.companyId ?: supervisor.companyId },
            supervisor.employeeCode
        )
        SyncScheduler.triggerImmediateSync(context)
        Result.success("Terminated overdue session for ${employee?.fullName ?: closed.employeeName}.")
    }

    private suspend fun recordOrResolveOverdueRecordForSession(
        session: AttendanceSessionEntity,
        employee: EmployeeEntity?,
        resolvedStatus: String,
        resolutionNotes: String,
        nowMillis: Long,
        forcePersistIfMissing: Boolean = false
    ) {
        val scheduledEndAt = com.example.device.ShiftAutoExitEngine.resolveScheduledShiftEndAt(session, employee)
        val closedAt = session.clockOutAt ?: nowMillis
        val overdueMs = (closedAt - scheduledEndAt).coerceAtLeast(0L)
        val existing = dao.findOverdueRecordBySessionId(session.id)
        if (existing != null) {
            dao.upsertOverdueShiftRecord(
                existing.copy(
                    resolvedAt = closedAt,
                    overdueDurationMs = maxOf(existing.overdueDurationMs, overdueMs),
                    sessionStatus = resolvedStatus,
                    resolutionNotes = resolutionNotes,
                    updatedAt = nowMillis
                )
            )
        } else if (forcePersistIfMissing || overdueMs >= 60_000L) {
            dao.upsertOverdueShiftRecord(
                OverdueShiftRecordEntity(
                    attendanceSessionId = session.id,
                    companyId = session.companyId.ifBlank { employee?.companyId.orEmpty() },
                    companyName = employee?.companyName.orEmpty(),
                    employeeId = session.employeeId,
                    employeeCode = employee?.employeeCode ?: session.employeeCode,
                    employeeName = employee?.fullName ?: session.employeeName,
                    designation = employee?.designation?.ifBlank { "Facility Staff" } ?: "Facility Staff",
                    assignedShiftName = com.example.device.ShiftAutoExitEngine.formatAssignedShiftLabel(employee),
                    scheduledShiftEndAt = scheduledEndAt,
                    detectedAt = scheduledEndAt,
                    resolvedAt = closedAt,
                    overdueDurationMs = overdueMs,
                    sessionStatus = resolvedStatus,
                    resolutionNotes = resolutionNotes,
                    buildingName = employee?.buildingName.orEmpty(),
                    assignedFloorName = session.assignedFloorName.ifBlank { employee?.assignedFloorName.orEmpty() },
                    contactNumber = employee?.contactNumber.orEmpty(),
                    updatedAt = nowMillis
                )
            )
        }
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
     * Pulls the centralized multi-company configuration bundle from the connected backend
     * (campus geofence, shift mobiles, dynamic floors/zones/wings, supervisor shift reports)
     * so Super Admin changes take effect automatically in Android without requiring a new APK.
     */
    suspend fun pullCentralSyncBundle(
        companyIdOverride: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val prefs = secureVault.getSnapshot()
        val token = prefs.authToken
        if (token.isNullOrBlank()) {
            return@withContext Result.success("Offline-first mode (local Room active).")
        }
        val targetCompanyId = companyIdOverride?.takeIf { it.isNotBlank() }
            ?: prefs.verifiedCompanyId
            ?: "comp-carelon"
        runCatching {
            val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
            val response = api.fetchCentralSyncBundle(
                bearerToken = "Bearer $token",
                companyId = targetCompanyId
            )
            if (!response.isSuccessful) {
                error("Central sync HTTP ${response.code()}")
            }
            val bundle = response.body() ?: error("Empty central sync bundle")
            bundle.campusGeofence?.let { geo ->
                dao.upsertGeofenceSite(
                    GeofenceSiteEntity(
                        id = geo.id,
                        name = geo.name,
                        address = geo.address,
                        latitude = geo.latitude,
                        longitude = geo.longitude,
                        radiusMeters = geo.radiusMeters,
                        isActive = geo.isActive,
                        updatedAt = bundle.syncedAt,
                        companyId = geo.companyId,
                        maxAccuracyMeters = geo.maxAccuracyMeters,
                        blockMockLocations = geo.blockMockLocations,
                        enforceOnShiftLogin = geo.enforceOnShiftLogin
                    )
                )
            }
            bundle.shiftMobiles.forEach { sm ->
                dao.upsertSupervisor(
                    SupervisorDeploymentEntity(
                        id = sm.id,
                        companyId = sm.companyId,
                        fullName = sm.label,
                        roleTitle = sm.operationalPurpose,
                        department = "Shift Operations",
                        phoneNumber = sm.phoneNumber,
                        shiftType = if (sm.shiftName.contains("3rd", ignoreCase = true) || sm.shiftName.contains("Night", ignoreCase = true)) {
                            SupervisorShiftSlot.NEXT_SHIFT
                        } else {
                            SupervisorShiftSlot.PRESENT_SHIFT
                        },
                        shiftWindow = sm.shiftWindow,
                        isActive = sm.isActive,
                        updatedAt = bundle.syncedAt,
                        contactType = ShiftContactType.SHIFT_MOBILE,
                        supervisorGender = StaffGender.ALL,
                        shiftName = sm.shiftName,
                        priorityOrder = sm.priorityOrder,
                        operationalPurpose = sm.operationalPurpose
                    )
                )
            }
            bundle.supervisors.forEach { sup ->
                dao.upsertSupervisor(
                    SupervisorDeploymentEntity(
                        id = sup.id,
                        companyId = sup.companyId.ifBlank { bundle.companyId },
                        fullName = sup.fullName,
                        roleTitle = sup.roleTitle,
                        department = sup.department,
                        phoneNumber = sup.phoneNumber,
                        shiftType = sup.shiftType,
                        shiftWindow = sup.shiftWindow,
                        isActive = sup.isActive,
                        updatedAt = bundle.syncedAt,
                        contactType = sup.contactType,
                        supervisorGender = sup.supervisorGender,
                        shiftName = sup.shiftName,
                        priorityOrder = sup.priorityOrder,
                        operationalPurpose = sup.operationalPurpose
                    )
                )
            }
            bundle.workplaceTheme?.let { theme ->
                val targetThemeCompanyId = theme.companyId.ifBlank { bundle.companyId }
                val rowId = com.example.data.local.WorkplaceModeConfigEntity.companyRowId(targetThemeCompanyId)
                workplaceModeDao?.upsertModeConfig(
                    com.example.data.local.WorkplaceModeConfigEntity(
                        id = rowId,
                        activeMode = if (theme.activeMode.equals("FESTIVAL", ignoreCase = true)) {
                            com.example.data.local.WorkplaceMode.FESTIVAL
                        } else {
                            com.example.data.local.WorkplaceMode.DUTY
                        },
                        supervisorDutyPhotoAccess = theme.supervisorDutyPhotoAccess,
                        festivalEventTitle = theme.festivalEventTitle,
                        updatedByCode = theme.updatedByCode,
                        updatedByName = theme.updatedByName,
                        updatedAt = if (theme.updatedAt > 0L) theme.updatedAt else bundle.syncedAt,
                        companyId = targetThemeCompanyId,
                        companyName = prefs.verifiedCompanyName ?: targetThemeCompanyId,
                        festivalThemeKey = theme.festivalThemeKey
                    )
                )
            }
            "Centralized sync complete (${bundle.supervisors.size} supervisors, ${bundle.shiftMobiles.size} shift mobiles, ${bundle.floorStructures.size} areas)."
        }
    }

    /**
     * Resolves the active campus geofence configured for the employee's company.
     */
    suspend fun getCompanyCampusGeofence(companyId: String): GeofenceSiteEntity? = withContext(Dispatchers.IO) {
        val allSites = dao.observeGeofenceSites()
        val activeSite = dao.getActiveGeofenceSite()
        val companySites = allSites.firstOrNull().orEmpty()
        val normalizedCompanyId = companyId.trim()
        if (normalizedCompanyId.isBlank()) {
            return@withContext activeSite
        }
        companySites.firstOrNull {
            it.isActive && it.companyId.equals(normalizedCompanyId, ignoreCase = true)
        } ?: activeSite?.takeIf {
            it.companyId.isBlank() || it.companyId.equals(normalizedCompanyId, ignoreCase = true)
        }
    }

    /**
     * Strict fail-closed Campus Location Validation for Shift Login (Part 4).
     * Blocks shift login if outside campus, GPS disabled, permission denied,
     * mock location detected, inaccurate GPS, or unavailable location.
     */
    suspend fun validateCampusForShiftLogin(
        employee: EmployeeEntity
    ): com.example.device.CampusValidationOutcome = withContext(Dispatchers.IO) {
        val resolvedCompanyId = secureVault.getSnapshot().verifiedCompanyId ?: employee.companyId
        val site = getCompanyCampusGeofence(resolvedCompanyId)
        val outcome = locationEngine.validateCampusBoundaryForShiftLogin(site)
        when (outcome) {
            is com.example.device.CampusValidationOutcome.OutsideCampus -> {
                dao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = employee.employeeCode,
                        action = "SHIFT_LOGIN_BLOCKED_OUTSIDE_CAMPUS",
                        detail = "Blocked shift login ${outcome.distanceMeters.toInt()}m from ${outcome.site.name} (radius ${outcome.site.radiusMeters.toInt()}m).",
                        severity = "WARN"
                    )
                )
            }
            is com.example.device.CampusValidationOutcome.Blocked -> {
                dao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = employee.employeeCode,
                        action = "SHIFT_LOGIN_BLOCKED_${outcome.reasonCode}",
                        detail = outcome.message,
                        severity = "WARN"
                    )
                )
            }
            is com.example.device.CampusValidationOutcome.InsideCampus -> Unit
        }
        outcome
    }

    /**
     * Staff Shift Login with mandatory Campus Location Validation (Part 4).
     * When [enforceCampusBoundary] is true, fails closed unless the employee's GPS fix
     * is verified inside their company's configured campus geofence.
     */
    suspend fun clockIn(
        employee: EmployeeEntity,
        enforceCampusBoundary: Boolean = false
    ): Result<AttendanceSessionEntity> =
        withContext(Dispatchers.IO) {
            val existing = dao.getActiveSession(employee.id)
            if (existing != null) {
                return@withContext Result.failure(IllegalStateException("Shift is already active."))
            }

            val resolvedCompanyId = secureVault.getSnapshot().verifiedCompanyId ?: employee.companyId
            val site = getCompanyCampusGeofence(resolvedCompanyId)

            val locationResult: CapturedCoordinate?
            val distance: Double?
            val withinGeofence: Boolean

            if (enforceCampusBoundary && (site == null || site.enforceOnShiftLogin)) {
                when (val check = validateCampusForShiftLogin(employee)) {
                    is com.example.device.CampusValidationOutcome.InsideCampus -> {
                        locationResult = check.coordinate
                        distance = check.distanceMeters
                        withinGeofence = true
                    }
                    is com.example.device.CampusValidationOutcome.OutsideCampus -> {
                        return@withContext Result.failure(SecurityException(check.message))
                    }
                    is com.example.device.CampusValidationOutcome.Blocked -> {
                        return@withContext Result.failure(SecurityException(check.message))
                    }
                }
            } else {
                locationResult = if (locationEngine.hasLocationPermission()) {
                    locationEngine.captureCurrentLocation().getOrNull()
                } else null
                distance = if (locationResult != null && site != null) {
                    LocationEngine.distanceMeters(
                        locationResult.latitude,
                        locationResult.longitude,
                        site.latitude,
                        site.longitude
                    )
                } else null
                withinGeofence = if (distance != null && site != null) {
                    distance <= site.radiusMeters
                } else false
            }

            val now = System.currentTimeMillis()
            val nowElapsed = SystemClock.elapsedRealtime()
            val cal = Calendar.getInstance().apply { timeInMillis = now }
            val scheduledMinutes = employee.shiftStartHour * 60 + employee.shiftStartMinute
            val actualMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            val isLate = actualMinutes > scheduledMinutes + 15

            val policy = workplaceModeDao?.getDutyRestrictionPolicy() ?: DutyRestrictionPolicyEntity()
            val durationMinutes = policy.shiftDurationMinutes.coerceIn(30, 24 * 60)
            val durationMs = durationMinutes * 60_000L

            val session = AttendanceSessionEntity(
                id = UUID.randomUUID().toString(),
                companyId = resolvedCompanyId,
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
                assignedFloorName = employee.assignedFloorName.ifBlank { "1st Floor" },
                assignedAreaName = employee.assignedAreaName.ifBlank { "Main Wing" },
                serverClockInAt = now,
                nineHourUnlockAt = now + durationMs,
                clockInElapsedRealtimeMs = nowElapsed,
                accumulatedDutyMsBeforeReboot = 0L,
                configuredShiftDurationMinutes = durationMinutes,
                syncStatus = SyncState.PENDING
            )
            dao.upsertAttendance(session)
            secureVault.saveDutyLockCheckpoint(
                active = true,
                shiftId = session.id,
                durationMinutes = durationMinutes,
                wallCheckpointMs = now
            )

            if (locationResult != null && site != null && distance != null) {
                dao.insertLocationPing(
                    LocationPingEntity(
                        companyId = resolvedCompanyId,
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
                    detail = "Started Duty Mode shift (${durationMinutes / 60}h ${durationMinutes % 60}m lock) on ${session.assignedFloorName} (${session.assignedAreaName}).",
                    severity = "INFO"
                )
            )
            publishAttendanceToCloudIfConnected(resolvedCompanyId, employee.employeeCode)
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
            publishAttendanceToCloudIfConnected(updated.companyId.ifBlank { employee.companyId }, employee.employeeCode)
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
            recordOrResolveOverdueRecordForSession(
                session = closed,
                employee = employee,
                resolvedStatus = OverdueShiftSessionStatus.LOGGED_OUT,
                resolutionNotes = "Staff logged out after shift end.",
                nowMillis = now
            )
            com.example.device.ShiftAutoExitScheduler.cancel(context)
            secureVault.saveDutyLockCheckpoint(active = false, shiftId = null)

            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = employee.employeeCode,
                    action = "SHIFT_CLOCK_OUT",
                    detail = "Closed shift for ${closed.dateKey}. Break total: ${closed.breakMinutes}m.",
                    severity = "INFO"
                )
            )
            publishAttendanceToCloudIfConnected(closed.companyId.ifBlank { employee.companyId }, employee.employeeCode)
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
            val resolvedCompanyId = secureVault.getSnapshot().verifiedCompanyId ?: admin.companyId
            val ping = LocationPingEntity(
                companyId = resolvedCompanyId,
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
        val resolvedCompanyId = secureVault.getSnapshot().verifiedCompanyId ?: employee.companyId
        val entry = CallDurationEntity(
            companyId = resolvedCompanyId,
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
            companyId = prefs.verifiedCompanyId ?: employee.companyId,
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
            operationsSyncRepository?.publishDutyPolicy(actorCode = adminCode)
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
        operationsSyncRepository?.publishDutyPolicy(actorCode = adminCode)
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
        operationsSyncRepository?.publishDutyPolicy(actorCode = adminCode)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "APPROVED_APP_REMOVED",
                detail = "Removed '${app.displayName}' (${app.appKey}) from authorized launcher apps.",
                severity = "WARN"
            )
        )
    }

    suspend fun submitStaffOperationalRequest(
        employee: EmployeeEntity,
        requestType: String,
        title: String,
        reason: String,
        shiftId: String = "",
        floorName: String = employee.assignedFloorName,
        category: String = "",
        priority: String = "HIGH"
    ): Result<com.example.data.remote.SyncedStaffRequestRecord> = withContext(Dispatchers.IO) {
        val ops = operationsSyncRepository
            ?: return@withContext Result.failure(IllegalStateException("Cloud sync is not initialized on this device."))
        val activeShiftId = shiftId.ifBlank { dao.getActiveSession(employee.id)?.id.orEmpty() }
        val result = ops.submitStaffRequest(
            employee = employee,
            requestType = requestType,
            title = title,
            reason = reason,
            shiftId = activeShiftId,
            floorName = floorName.ifBlank { employee.assignedFloorName },
            category = category,
            priority = priority
        )
        if (result.isSuccess) {
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = employee.employeeCode,
                    action = "STAFF_REQUEST_SUBMITTED",
                    detail = "Submitted $requestType request (${result.getOrNull()?.ticketCode}): ${reason.trim().take(120)}",
                    severity = "INFO"
                )
            )
        }
        result
    }

    suspend fun decideStaffOperationalRequest(
        approver: EmployeeEntity,
        requestId: String,
        newStatus: String,
        remarks: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val ops = operationsSyncRepository
            ?: return@withContext Result.failure(IllegalStateException("Cloud sync is not initialized on this device."))
        val result = ops.decideStaffRequest(
            approver = approver,
            requestId = requestId,
            newStatus = newStatus,
            remarks = remarks
        )
        if (result.isSuccess) {
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = approver.employeeCode,
                    action = "STAFF_REQUEST_DECIDED",
                    detail = "${approver.employeeCode} marked request $requestId as $newStatus. ${remarks.trim().take(120)}",
                    severity = if (newStatus == com.example.data.remote.StaffRequestStatus.APPROVED) "HIGH" else "INFO"
                )
            )
        }
        result
    }

    suspend fun cancelOrReplyOwnOperationalRequest(
        staff: EmployeeEntity,
        requestId: String,
        newStatus: String,
        updatedReason: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val ops = operationsSyncRepository
            ?: return@withContext Result.failure(IllegalStateException("Cloud sync is not initialized on this device."))
        ops.cancelOrReplyOwnRequest(
            staff = staff,
            requestId = requestId,
            newStatus = newStatus,
            updatedReason = updatedReason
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
        if (!secureVault.verifyPasswordHash(adminPassword, admin.passwordHash)) {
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
            val activeSessionBeforeClose = dao.getActiveSession(activeEmployee.id)
            clockOut(activeEmployee)
            if (activeSessionBeforeClose != null) {
                val now = System.currentTimeMillis()
                recordOrResolveOverdueRecordForSession(
                    session = activeSessionBeforeClose.copy(
                        clockOutAt = now,
                        status = ShiftStatus.COMPLETED
                    ),
                    employee = activeEmployee,
                    resolvedStatus = OverdueShiftSessionStatus.ADMIN_UNLOCKED,
                    resolutionNotes = "Released via Emergency Admin Unlock by ${admin.employeeCode}.",
                    nowMillis = now
                )
            }
        }
        com.example.device.ShiftAutoExitScheduler.cancel(context)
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

    // Admin: Supervisor Shift Deployment & Shift Mobile CRUD (with live Firestore Cloud Sync)
    suspend fun saveSupervisor(
        adminCode: String,
        existingId: String?,
        fullName: String,
        roleTitle: String,
        department: String,
        phoneNumber: String,
        shiftType: String,
        shiftWindow: String,
        contactType: String = ShiftContactType.SUPERVISOR,
        supervisorGender: String = StaffGender.MALE,
        shiftName: String = "Morning Shift",
        companyId: String? = null
    ): Result<SupervisorDeploymentEntity> = withContext(Dispatchers.IO) {
        if (fullName.isBlank() || phoneNumber.filter { it.isDigit() }.length < 5) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter contact name and a valid direct phone number.")
            )
        }
        val normalizedContactType = if (contactType == ShiftContactType.SHIFT_MOBILE) {
            ShiftContactType.SHIFT_MOBILE
        } else {
            ShiftContactType.SUPERVISOR
        }
        val normalizedGender = if (normalizedContactType == ShiftContactType.SHIFT_MOBILE) {
            StaffGender.ALL
        } else {
            StaffGender.normalize(supervisorGender).let { if (it == StaffGender.ALL) StaffGender.MALE else it }
        }
        val cleanShiftName = shiftName.trim().ifBlank { "Morning Shift" }
        val resolvedCompanyId = companyId?.takeIf { it.isNotBlank() }
            ?: secureVault.getSnapshot().verifiedCompanyId?.takeIf { it.isNotBlank() }
            ?: "comp-carelon"
        val entity = SupervisorDeploymentEntity(
            id = existingId ?: UUID.randomUUID().toString(),
            companyId = resolvedCompanyId,
            fullName = fullName.trim(),
            roleTitle = roleTitle.trim().ifBlank {
                if (normalizedContactType == ShiftContactType.SHIFT_MOBILE) {
                    "Current Shift Mobile"
                } else {
                    "On-Duty ${StaffGender.supervisorGroupLabel(normalizedGender)}"
                }
            },
            department = department.trim().ifBlank { "Operations" },
            phoneNumber = phoneNumber.trim(),
            shiftType = shiftType,
            shiftWindow = shiftWindow.trim().ifBlank { "08:00 – 16:00" },
            isActive = true,
            updatedAt = System.currentTimeMillis(),
            contactType = normalizedContactType,
            supervisorGender = normalizedGender,
            shiftName = cleanShiftName
        )
        dao.upsertSupervisor(entity)
        publishSupervisorsToCloudIfConnected(resolvedCompanyId, adminCode)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "SUPERVISOR_DEPLOYED",
                detail = "Saved $normalizedContactType (${StaffGender.supervisorGroupLabel(normalizedGender)}) ${entity.fullName} for $cleanShiftName (${entity.shiftWindow}).",
                severity = "INFO"
            )
        )
        SyncScheduler.triggerImmediateSync(context)
        Result.success(entity)
    }

    suspend fun deleteSupervisor(adminCode: String, supervisor: SupervisorDeploymentEntity) =
        withContext(Dispatchers.IO) {
            dao.deleteSupervisorById(supervisor.id)
            publishSupervisorsToCloudIfConnected(supervisor.companyId, adminCode)
            dao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = adminCode,
                    action = "SUPERVISOR_REMOVED",
                    detail = "Removed ${supervisor.fullName} from supervisor shift deployment.",
                    severity = "WARN"
                )
            )
            SyncScheduler.triggerImmediateSync(context)
        }

    /**
     * Super Admin / Company Admin: Configure campus geofence per company (Part 4).
     */
    suspend fun configureCompanyCampusGeofence(
        actorCode: String,
        companyId: String,
        siteName: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        address: String = "Authorized Campus Perimeter",
        maxAccuracyMeters: Float = 85f,
        blockMockLocations: Boolean = true,
        enforceOnShiftLogin: Boolean = true
    ): Result<GeofenceSiteEntity> = withContext(Dispatchers.IO) {
        val cleanCompany = companyId.trim().ifBlank { "comp-carelon" }
        val cleanName = siteName.trim().ifBlank { "Authorized Campus" }
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || radiusMeters < 20.0) {
            return@withContext Result.failure(
                IllegalArgumentException("Provide valid campus coordinates and a radius of at least 20 meters.")
            )
        }
        val existing = dao.observeGeofenceSites().firstOrNull().orEmpty()
            .firstOrNull { it.companyId.equals(cleanCompany, ignoreCase = true) }
        val site = GeofenceSiteEntity(
            id = existing?.id ?: "site-${cleanCompany.lowercase(Locale.US)}",
            name = cleanName,
            address = address.trim().ifBlank { existing?.address ?: "Authorized Campus Perimeter" },
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters,
            isActive = true,
            updatedAt = System.currentTimeMillis(),
            companyId = cleanCompany,
            maxAccuracyMeters = maxAccuracyMeters.coerceIn(15f, 250f),
            blockMockLocations = blockMockLocations,
            enforceOnShiftLogin = enforceOnShiftLogin
        )
        dao.upsertGeofenceSite(site)
        publishGeofenceToCloudIfConnected(site, actorCode)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "CAMPUS_GEOFENCE_UPDATED",
                detail = "Configured campus geofence '${site.name}' for $cleanCompany (${site.latitude}, ${site.longitude}, radius ${site.radiusMeters.toInt()}m).",
                severity = "INFO"
            )
        )
        Result.success(site)
    }

    /**
     * Multi-Shift-Mobile Management (Part 8):
     * Supports adding unlimited Shift Mobile Numbers per company with explicit priorityOrder,
     * shift assignment, operational purpose, and active/inactive toggling.
     */
    suspend fun upsertCompanyShiftMobile(
        actorCode: String,
        companyId: String,
        existingId: String? = null,
        label: String,
        phoneNumber: String,
        shiftName: String = "1st Shift",
        shiftType: String = SupervisorShiftSlot.PRESENT_SHIFT,
        shiftWindow: String = "06:00 – 14:00",
        priorityOrder: Int = 1,
        operationalPurpose: String = "Primary Shift Operations Desk",
        isActive: Boolean = true
    ): Result<SupervisorDeploymentEntity> = withContext(Dispatchers.IO) {
        if (label.isBlank() || phoneNumber.filter { it.isDigit() }.length < 5) {
            return@withContext Result.failure(
                IllegalArgumentException("Provide a Shift Mobile label and a valid phone number.")
            )
        }
        val cleanCompany = companyId.trim().ifBlank { "comp-carelon" }
        val entity = SupervisorDeploymentEntity(
            id = existingId ?: "sm-${UUID.randomUUID()}",
            companyId = cleanCompany,
            fullName = label.trim(),
            roleTitle = operationalPurpose.trim().ifBlank { "Official Shift Mobile" },
            department = "Shift Operations",
            phoneNumber = phoneNumber.trim(),
            shiftType = shiftType,
            shiftWindow = shiftWindow.trim().ifBlank { "06:00 – 14:00" },
            isActive = isActive,
            updatedAt = System.currentTimeMillis(),
            contactType = ShiftContactType.SHIFT_MOBILE,
            supervisorGender = StaffGender.ALL,
            shiftName = shiftName.trim().ifBlank { "1st Shift" },
            priorityOrder = priorityOrder.coerceAtLeast(1),
            operationalPurpose = operationalPurpose.trim().ifBlank { "Shift Control Desk" }
        )
        dao.upsertSupervisor(entity)
        publishSupervisorsToCloudIfConnected(cleanCompany, actorCode)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "SHIFT_MOBILE_SAVED",
                detail = "Saved Shift Mobile '${entity.fullName}' (${entity.phoneNumber}) priority #${entity.priorityOrder} for $cleanCompany (${entity.shiftName}).",
                severity = "INFO"
            )
        )
        SyncScheduler.triggerImmediateSync(context)
        Result.success(entity)
    }

    suspend fun deleteCompanyShiftMobile(
        actorCode: String,
        shiftMobileId: String
    ) = withContext(Dispatchers.IO) {
        val targetCompanyId = dao.getAllSupervisorsSnapshot()
            .firstOrNull { it.id == shiftMobileId }?.companyId
            ?: secureVault.getSnapshot().verifiedCompanyId
            ?: "comp-carelon"
        dao.deleteSupervisorById(shiftMobileId)
        publishSupervisorsToCloudIfConnected(targetCompanyId, actorCode)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "SHIFT_MOBILE_DELETED",
                detail = "Deleted Shift Mobile record $shiftMobileId.",
                severity = "WARN"
            )
        )
        SyncScheduler.triggerImmediateSync(context)
    }

    // Admin: Staff Directory (new staff default to initial password KVWork@2026 + mandatory password change)
    suspend fun enrollEmployee(
        adminCode: String,
        employeeCode: String,
        fullName: String,
        department: String,
        designation: String,
        shiftName: String,
        shiftStartHour: Int,
        shiftEndHour: Int,
        initialPassword: String = DEFAULT_STAFF_INITIAL_PASSWORD,
        gender: String = StaffGender.MALE,
        companyId: String? = null,
        companyName: String? = null,
        contactNumber: String = "+91 9876500000"
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        val cleanCode = employeeCode.trim().uppercase()
        val effectiveInitialPwd = initialPassword.ifBlank { DEFAULT_STAFF_INITIAL_PASSWORD }
        if (cleanCode.isBlank() || fullName.isBlank() || effectiveInitialPwd.length < 6) {
            return@withContext Result.failure(
                IllegalArgumentException("Provide Employee ID, Full Name, and initial password (min 6 chars).")
            )
        }
        if (dao.findEmployeeByCode(cleanCode) != null) {
            return@withContext Result.failure(
                IllegalStateException("Employee ID '$cleanCode' already exists.")
            )
        }
        val normalizedGender = StaffGender.normalize(gender).let { if (it == StaffGender.ALL) StaffGender.MALE else it }
        val prefs = secureVault.getSnapshot()
        val resolvedCompanyId = companyId?.takeIf { it.isNotBlank() } ?: prefs.verifiedCompanyId ?: "comp-carelon"
        val resolvedCompanyName = companyName?.takeIf { it.isNotBlank() } ?: prefs.verifiedCompanyName ?: "Carelon"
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
            passwordHash = secureVault.hashPassword(effectiveInitialPwd),
            role = UserRole.EMPLOYEE,
            isActive = true,
            workProfileRequired = true,
            syncStatus = SyncState.PENDING,
            companyId = resolvedCompanyId,
            companyName = resolvedCompanyName,
            contactNumber = contactNumber.trim(),
            gender = normalizedGender,
            mustChangePassword = true,
            initialPasswordActive = true
        )
        dao.upsertEmployee(entity)
        publishDirectoryToCloudIfConnected(resolvedCompanyId, adminCode)
        dao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = adminCode,
                action = "EMPLOYEE_ENROLLED",
                detail = "Issued first-time staff credentials for $cleanCode ($fullName • ${StaffGender.staffGroupLabel(normalizedGender)}) in $resolvedCompanyName (mandatory password change enabled).",
                severity = "INFO"
            )
        )
        SyncScheduler.triggerImmediateSync(context)
        Result.success(entity)
    }

    suspend fun setEmployeeStatus(adminCode: String, employee: EmployeeEntity, isActive: Boolean) =
        withContext(Dispatchers.IO) {
            dao.updateEmployeeActiveStatus(employee.id, isActive)
            publishDirectoryToCloudIfConnected(employee.companyId, adminCode)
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
        val resolvedCompanyId = secureVault.getSnapshot().verifiedCompanyId ?: "comp-carelon"
        val site = GeofenceSiteEntity(
            id = existingId ?: UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "KV Workplace HQ" },
            address = address.trim().ifBlank { "Primary Office Perimeter" },
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters.coerceIn(50.0, 25_000.0),
            isActive = true,
            updatedAt = System.currentTimeMillis(),
            companyId = resolvedCompanyId
        )
        dao.upsertGeofenceSite(site)
        publishGeofenceToCloudIfConnected(site, adminCode)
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
        publishDirectoryToCloudIfConnected(updated.companyId, adminCode)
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
