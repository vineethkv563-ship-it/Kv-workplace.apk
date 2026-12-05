package com.example.ui.viewmodel

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AllowedAppEntity
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.CallDurationEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.GeofenceSiteEntity
import com.example.data.local.LocationPingEntity
import com.example.data.local.ManagedDeviceEntity
import com.example.data.local.OverdueShiftRecordEntity
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.SessionPreferences
import com.example.data.local.CompanyEntity
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.UserRole
import com.example.data.remote.CentralBackupSnapshotItem
import com.example.data.remote.CloudSyncStatusUiState
import com.example.data.remote.SuperAdminCentralBackupUiState
import com.example.data.remote.SystemSyncAuditItem
import com.example.data.repository.AuthResult
import com.example.data.repository.OfficeOsRepository
import com.example.device.CallDurationMonitor
import com.example.device.DevicePostureSnapshot
import com.example.device.TelephonyMonitorState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OfficeOsUiState(
    val isLoading: Boolean = true,
    val currentUser: EmployeeEntity? = null,
    val savedStaffEmployee: EmployeeEntity? = null,
    val preferences: SessionPreferences = SessionPreferences(),
    val activeSession: AttendanceSessionEntity? = null,
    val myAttendance: List<AttendanceSessionEntity> = emptyList(),
    val myCallLogs: List<CallDurationEntity> = emptyList(),
    val supervisors: List<SupervisorDeploymentEntity> = emptyList(),
    val allowedApps: List<AllowedAppEntity> = emptyList(),
    val allEmployees: List<EmployeeEntity> = emptyList(),
    val allAttendance: List<AttendanceSessionEntity> = emptyList(),
    val allLocationPings: List<LocationPingEntity> = emptyList(),
    val allCallLogs: List<CallDurationEntity> = emptyList(),
    val geofenceSites: List<GeofenceSiteEntity> = emptyList(),
    val managedDevices: List<ManagedDeviceEntity> = emptyList(),
    val auditLogs: List<SecurityAuditEntity> = emptyList(),
    val overdueShiftRecords: List<OverdueShiftRecordEntity> = emptyList(),
    val pendingSyncCount: Int = 0,
    val devicePosture: DevicePostureSnapshot? = null,
    val telephonyState: TelephonyMonitorState = TelephonyMonitorState(),
    val activeDialerCallStartMs: Long? = null,
    val activeDialerCategory: String = "CLIENT",
    val activeDialerDirection: String = "OUTBOUND",
    val nowMillis: Long = System.currentTimeMillis(),
    val isBusy: Boolean = false,
    val authError: String? = null,
    val statusBanner: String? = null,
    val backendHealthStatus: String? = null,
    val pendingShareIntent: Intent? = null,
    val isKeystoreBacked: Boolean = false,
    val cloudSyncStatus: CloudSyncStatusUiState = CloudSyncStatusUiState()
)

private data class CoreRecordsBundle(
    val employees: List<EmployeeEntity>,
    val attendance: List<AttendanceSessionEntity>,
    val locations: List<LocationPingEntity>,
    val calls: List<CallDurationEntity>,
    val sites: List<GeofenceSiteEntity>,
    val devices: List<ManagedDeviceEntity>,
    val audits: List<SecurityAuditEntity>,
    val pendingSync: Int,
    val supervisors: List<SupervisorDeploymentEntity>,
    val allowedApps: List<AllowedAppEntity>,
    val overdueShiftRecords: List<OverdueShiftRecordEntity>
)

private data class TransientUiState(
    val isBusy: Boolean = false,
    val authError: String? = null,
    val statusBanner: String? = null,
    val backendHealthStatus: String? = null,
    val pendingShareIntent: Intent? = null,
    val activeDialerCallStartMs: Long? = null,
    val activeDialerCategory: String = "CLIENT",
    val activeDialerDirection: String = "OUTBOUND"
)

private data class AuxUiState(
    val transient: TransientUiState,
    val nowMillis: Long,
    val posture: DevicePostureSnapshot?,
    val cloudSyncStatus: CloudSyncStatusUiState
)

@OptIn(ExperimentalCoroutinesApi::class)
class OfficeOsViewModel(
    private val repository: OfficeOsRepository,
    private val callDurationMonitor: CallDurationMonitor
) : ViewModel() {

    private val transientState = MutableStateFlow(TransientUiState())
    // Ticks once per minute for shift-window/SLA checks; live stopwatch text uses an isolated leaf composable
    // so the full screen tree NEVER recomposes every second.
    private val minuteTicker = MutableStateFlow(System.currentTimeMillis())
    // Cached once and refreshed only on explicit compliance scan (never called inside combine).
    private val devicePostureState = MutableStateFlow(repository.inspectDevicePosture())
    private val keystoreBackedFlag: Boolean = repository.isKeystoreHardwareAvailable()
    val centralBackupUiState: StateFlow<SuperAdminCentralBackupUiState> = repository.centralBackupUiStateFlow
    val companyRequests: StateFlow<List<com.example.data.remote.SyncedStaffRequestRecord>> = repository.companyRequestsFlow
    val latestAdminUpdate: StateFlow<com.example.data.remote.LiveAdminUpdateEvent?> = repository.latestAdminUpdateFlow
    val recentAdminUpdates: StateFlow<List<com.example.data.remote.LiveAdminUpdateEvent>> = repository.recentAdminUpdatesFlow

    fun dismissLatestAdminUpdate() {
        repository.dismissLatestAdminUpdate()
    }

    private val activeUserIdFlow = repository.sessionPreferencesFlow
        .map { it.activeUserId }
        .distinctUntilChanged()

    private val activeSessionFlow = activeUserIdFlow.flatMapLatest { userId ->
        if (userId == null) flowOf(null) else repository.observeActiveSession(userId)
    }.distinctUntilChanged()

    private val myAttendanceFlow = activeUserIdFlow.flatMapLatest { userId ->
        if (userId == null) flowOf(emptyList()) else repository.observeEmployeeAttendance(userId)
    }.distinctUntilChanged()

    private val myCallsFlow = activeUserIdFlow.flatMapLatest { userId ->
        if (userId == null) flowOf(emptyList()) else repository.observeEmployeeCallLogs(userId)
    }.distinctUntilChanged()

    private val coreRecordsFlow = combine(
        combine(
            repository.allEmployeesFlow.distinctUntilChanged(),
            repository.allAttendanceFlow.distinctUntilChanged(),
            repository.allLocationPingsFlow.distinctUntilChanged(),
            repository.allCallLogsFlow.distinctUntilChanged()
        ) { employees, attendance, locations, calls ->
            listOf(employees, attendance, locations, calls)
        },
        combine(
            repository.geofenceSitesFlow.distinctUntilChanged(),
            repository.allDevicesFlow.distinctUntilChanged(),
            repository.auditLogsFlow.distinctUntilChanged(),
            repository.pendingSyncCountFlow.distinctUntilChanged()
        ) { sites, devices, audits, pendingSync ->
            listOf(sites, devices, audits, pendingSync)
        },
        combine(
            repository.allSupervisorsFlow.distinctUntilChanged(),
            repository.allowedWorkAppsFlow.distinctUntilChanged(),
            repository.overdueShiftRecordsFlow.distinctUntilChanged()
        ) { supervisors, apps, overdueRecords ->
            Triple(supervisors, apps, overdueRecords)
        }
    ) { first, second, (supervisors, apps, overdueRecords) ->
        @Suppress("UNCHECKED_CAST")
        CoreRecordsBundle(
            employees = first[0] as List<EmployeeEntity>,
            attendance = first[1] as List<AttendanceSessionEntity>,
            locations = first[2] as List<LocationPingEntity>,
            calls = first[3] as List<CallDurationEntity>,
            sites = second[0] as List<GeofenceSiteEntity>,
            devices = second[1] as List<ManagedDeviceEntity>,
            audits = second[2] as List<SecurityAuditEntity>,
            pendingSync = second[3] as Int,
            supervisors = supervisors,
            allowedApps = apps,
            overdueShiftRecords = overdueRecords
        )
    }.distinctUntilChanged()

    private val employeePersonalFlow = combine(
        activeSessionFlow,
        myAttendanceFlow,
        myCallsFlow
    ) { active, myAtt, myCalls ->
        PersonalSnapshot(active, myAtt, myCalls)
    }.distinctUntilChanged()

    private val auxStateFlow = combine(
        transientState,
        minuteTicker,
        devicePostureState,
        repository.cloudSyncStatusFlow
    ) { transient, now, posture, cloudSync ->
        AuxUiState(transient, now, posture, cloudSync)
    }

    val uiState: StateFlow<OfficeOsUiState> = combine(
        repository.sessionPreferencesFlow.distinctUntilChanged(),
        employeePersonalFlow,
        coreRecordsFlow,
        callDurationMonitor.state,
        auxStateFlow
    ) { prefs, personal, core, telephony, aux ->
        val transient = aux.transient
        val now = aux.nowMillis
        val posture = aux.posture
        // Resolve currentUser synchronously in the same combine frame so there is NEVER
        // a transient (isLoading = false, currentUser = null) frame that triggers launcher exit flicker.
        val resolvedUser = prefs.activeUserId?.let { activeId ->
            core.employees.firstOrNull { it.id == activeId }
        }
        val stillBootstrapping = core.employees.isEmpty()

        val savedStaff = prefs.savedStaffUserId?.let { savedId ->
            core.employees.firstOrNull { it.id == savedId }
        } ?: prefs.savedStaffEmployeeCode?.let { savedCode ->
            core.employees.firstOrNull { it.employeeCode.equals(savedCode, ignoreCase = true) }
        }
        OfficeOsUiState(
            isLoading = stillBootstrapping,
            currentUser = resolvedUser,
            savedStaffEmployee = savedStaff,
            preferences = prefs,
            activeSession = personal.activeSession,
            myAttendance = personal.attendance,
            myCallLogs = personal.calls,
            supervisors = core.supervisors,
            allowedApps = core.allowedApps,
            allEmployees = core.employees,
            allAttendance = core.attendance,
            allLocationPings = core.locations,
            allCallLogs = core.calls,
            geofenceSites = core.sites,
            managedDevices = core.devices,
            auditLogs = core.audits,
            overdueShiftRecords = core.overdueShiftRecords,
            pendingSyncCount = core.pendingSync,
            devicePosture = posture,
            telephonyState = telephony,
            activeDialerCallStartMs = transient.activeDialerCallStartMs,
            activeDialerCategory = transient.activeDialerCategory,
            activeDialerDirection = transient.activeDialerDirection,
            nowMillis = now,
            isBusy = transient.isBusy,
            authError = transient.authError,
            statusBanner = transient.statusBanner,
            backendHealthStatus = transient.backendHealthStatus,
            pendingShareIntent = transient.pendingShareIntent,
            isKeystoreBacked = keystoreBackedFlag,
            cloudSyncStatus = aux.cloudSyncStatus
        )
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = OfficeOsUiState(isLoading = true)
        )

    init {
        viewModelScope.launch {
            repository.ensureBootstrapData()
        }
        viewModelScope.launch {
            while (true) {
                delay(60_000L)
                minuteTicker.value = System.currentTimeMillis()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        callDurationMonitor.stopMonitoring()
    }

    fun clearAuthError() {
        transientState.value = transientState.value.copy(authError = null)
    }

    fun clearStatusBanner() {
        transientState.value = transientState.value.copy(statusBanner = null)
    }

    fun showStatus(message: String) {
        transientState.value = transientState.value.copy(statusBanner = message)
    }

    fun consumeShareIntent() {
        transientState.value = transientState.value.copy(pendingShareIntent = null)
    }

    fun startLiveCloudSync(companyId: String, companyCode: String, companyName: String, portalRole: String? = null) {
        repository.startLiveCloudSync(companyId, companyCode, companyName, portalRole)
    }

    fun stopLiveCloudSync() {
        repository.stopLiveCloudSync()
    }

    fun updateActiveCloudPortalRole(portalRole: String) {
        repository.updateActiveCloudPortalRole(portalRole)
    }

    private fun isCurrentSessionSuperAdmin(): Boolean {
        val user = uiState.value.currentUser ?: return false
        return user.role == UserRole.ADMIN &&
            (user.isSuperAdmin || user.employeeCode.equals("admin", ignoreCase = true))
    }

    fun startSuperAdminBackupMonitoring() {
        if (!isCurrentSessionSuperAdmin()) return
        viewModelScope.launch {
            repository.startSuperAdminBackupMonitoring()
        }
    }

    fun stopSuperAdminBackupMonitoring() {
        repository.stopSuperAdminBackupMonitoring()
    }

    fun backupCompanyNow(company: CompanyEntity) {
        if (!isCurrentSessionSuperAdmin()) return
        viewModelScope.launch {
            val res = repository.backupCompanyNow(company)
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Backup verified for ${it.companyName} (${it.checksumSha256.take(10)})." },
                    onFailure = { it.message ?: "Company backup failed." }
                )
            )
        }
    }

    fun backupAllCompaniesNow() {
        if (!isCurrentSessionSuperAdmin()) return
        viewModelScope.launch {
            val res = repository.backupAllCompaniesNow()
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Backed up $it company database(s) to centralized cloud." },
                    onFailure = { it.message ?: "Centralized backup failed." }
                )
            )
        }
    }

    fun verifyBackupIntegrity(backup: CentralBackupSnapshotItem) {
        if (!isCurrentSessionSuperAdmin()) return
        viewModelScope.launch {
            val res = repository.verifyBackupIntegrity(backup)
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { valid ->
                        if (valid) "Integrity verified: SHA-256 checksum matches for ${backup.companyName}."
                        else "Integrity check failed for backup ${backup.id}."
                    },
                    onFailure = { it.message ?: "Unable to verify backup integrity." }
                )
            )
        }
    }

    fun restoreVerifiedBackup(backup: CentralBackupSnapshotItem) {
        if (!isCurrentSessionSuperAdmin()) return
        val actorCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            val res = repository.restoreVerifiedBackup(backup, actorCode)
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Backup restore failed." }
                )
            )
        }
    }

    fun updateAutoBackupSchedule(enabled: Boolean, intervalHours: Int, retentionCount: Int) {
        if (!isCurrentSessionSuperAdmin()) return
        viewModelScope.launch {
            val res = repository.updateAutoBackupSchedule(enabled, intervalHours, retentionCount)
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Unable to save backup schedule." }
                )
            )
        }
    }

    fun resolveFailedSyncAudit(auditId: String) {
        if (!isCurrentSessionSuperAdmin()) return
        viewModelScope.launch {
            val res = repository.resolveFailedSyncAudit(auditId)
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Failed sync record marked resolved." },
                    onFailure = { it.message ?: "Unable to resolve sync audit record." }
                )
            )
        }
    }

    fun retryFailedSyncAudit(audit: SystemSyncAuditItem) {
        if (!isCurrentSessionSuperAdmin()) return
        viewModelScope.launch {
            val res = repository.retryFailedSyncAudit(audit)
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Retry synchronization failed." }
                )
            )
        }
    }

    fun setCompanyMemberSyncRole(companyId: String, memberUid: String, companyCode: String, syncRole: String) {
        if (!isCurrentSessionSuperAdmin()) return
        viewModelScope.launch {
            val res = repository.setCompanyMemberSyncRole(companyId, memberUid, companyCode, syncRole)
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Updated sync role to $syncRole for member $memberUid." },
                    onFailure = { it.message ?: "Failed to update company member sync role." }
                )
            )
        }
    }

    fun changeSuperAdminBackupEmail(
        currentEmailInput: String,
        currentPasswordInput: String,
        newEmailInput: String,
        confirmNewEmailInput: String,
        onComplete: (Boolean, String) -> Unit = { _, _ -> },
    ) {
        val currentUser = uiState.value.currentUser
        if (!isCurrentSessionSuperAdmin() || currentUser == null) {
            onComplete(false, "Only the authorized Super Admin can manage the centralized backup email.")
            return
        }
        viewModelScope.launch {
            val res = repository.changeSuperAdminBackupEmail(
                superAdminEmployeeId = currentUser.id,
                currentEmailInput = currentEmailInput,
                currentPasswordInput = currentPasswordInput,
                newEmailInput = newEmailInput,
                confirmNewEmailInput = confirmNewEmailInput
            )
            val ok = res.isSuccess
            val msg = res.fold(
                onSuccess = { it },
                onFailure = { it.message ?: "Failed to update Super Admin backup email." }
            )
            transientState.value = transientState.value.copy(statusBanner = msg)
            onComplete(ok, msg)
        }
    }

    fun forceCloudSyncNow(
        pushLocalFirst: Boolean = false,
        companyIdOverride: String? = null
    ) {
        val currentUser = uiState.value.currentUser
        val actorCode = currentUser?.employeeCode ?: "DEVICE"
        val effectiveCompanyId = companyIdOverride?.takeIf { it.isNotBlank() }
            ?: currentUser?.companyId?.takeIf { it.isNotBlank() }
            ?: uiState.value.preferences.verifiedCompanyId
        val shouldPush = pushLocalFirst || currentUser?.role == UserRole.ADMIN
        viewModelScope.launch {
            val res = repository.forceCloudSyncNow(
                companyIdOverride = effectiveCompanyId,
                actorCode = actorCode,
                pushLocalFirst = shouldPush
            )
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Unable to sync with cloud." }
                )
            )
        }
    }

    fun signIn(identifier: String, password: String, portalRole: String? = null, rememberMe: Boolean = true) {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true, authError = null)
            when (val result = repository.authenticate(identifier, password, portalRole, rememberMe)) {
                is AuthResult.Success -> {
                    val emp = result.employee
                    val isSuper = emp.role == UserRole.ADMIN &&
                        (emp.isSuperAdmin || emp.employeeCode.equals("admin", ignoreCase = true))
                    val banner = when {
                        emp.mustChangePassword -> "First-time login verified. Create a personal password to continue."
                        isSuper -> "Signed in as Super Admin (Platform Control)"
                        emp.role == UserRole.ADMIN -> "Signed in to ${emp.companyName} Admin Portal"
                        emp.role == UserRole.SUPERVISOR -> "Signed in to Supervisor Portal"
                        else -> "Signed in as ${emp.fullName} (${emp.companyName})"
                    }
                    transientState.value = transientState.value.copy(
                        isBusy = false,
                        authError = null,
                        statusBanner = banner
                    )
                }

                is AuthResult.Error -> {
                    transientState.value = transientState.value.copy(
                        isBusy = false,
                        authError = result.message
                    )
                }
            }
        }
    }

    fun validateCurrentSession(userId: String) {
        viewModelScope.launch {
            val revocationNotice = repository.validateActiveSessionOrRevoke(userId)
            if (revocationNotice != null) {
                callDurationMonitor.stopMonitoring()
                transientState.value = TransientUiState(
                    authError = revocationNotice,
                    statusBanner = revocationNotice
                )
            }
        }
    }

    fun shiftLoginSavedStaff() {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true, authError = null)
            when (val result = repository.shiftLoginWithSavedAccount()) {
                is AuthResult.Success -> {
                    transientState.value = transientState.value.copy(
                        isBusy = false,
                        authError = null,
                        statusBanner = "Shift started • KV Workplace Launcher active"
                    )
                }

                is AuthResult.Error -> {
                    transientState.value = transientState.value.copy(
                        isBusy = false,
                        authError = result.message
                    )
                }
            }
        }
    }

    fun shiftLogout(onCompleted: () -> Unit = {}) {
        val user = uiState.value.currentUser
        val actor = user?.employeeCode ?: "UNKNOWN"
        callDurationMonitor.stopMonitoring()
        viewModelScope.launch {
            repository.shiftLogout(actor, user)
            transientState.value = TransientUiState(
                statusBanner = "Shift logged out. Returning to personal home launcher."
            )
            onCompleted()
        }
    }

    fun autoShiftCompleteLogout(
        reason: String = "Automatic logout on shift completion",
        onCompleted: () -> Unit = {}
    ) {
        val user = uiState.value.currentUser
        callDurationMonitor.stopMonitoring()
        viewModelScope.launch {
            repository.autoShiftCompleteLogout(user, reason)
            transientState.value = TransientUiState(
                statusBanner = "Shift completed. Returning to personal home launcher."
            )
            onCompleted()
        }
    }

    fun reconcileOverdueShiftRecords() {
        viewModelScope.launch {
            runCatching { repository.reconcileOverdueShiftRecords() }
        }
    }

    fun supervisorTerminateOverdueSession(
        attendanceSessionId: String,
        employeeId: String
    ) {
        val supervisor = uiState.value.currentUser ?: return
        viewModelScope.launch {
            val res = repository.supervisorTerminateOverdueSession(
                supervisor = supervisor,
                attendanceSessionId = attendanceSessionId,
                employeeId = employeeId
            )
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { it },
                    onFailure = { it.message ?: "Unable to terminate overdue session." }
                )
            )
        }
    }

    fun forgetSavedStaffAccount() {
        val actor = uiState.value.savedStaffEmployee?.employeeCode ?: "STAFF"
        viewModelScope.launch {
            repository.forgetSavedStaffAccount(actor)
            transientState.value = transientState.value.copy(
                authError = null,
                statusBanner = "Saved staff credentials cleared. Enter a new Employee ID."
            )
        }
    }

    fun signOut() {
        val actor = uiState.value.currentUser?.employeeCode ?: "UNKNOWN"
        callDurationMonitor.stopMonitoring()
        viewModelScope.launch {
            repository.signOut(actor)
            transientState.value = TransientUiState(statusBanner = "Session locked and exited KV Workplace Launcher.")
        }
    }

    fun acceptByodPrivacyConsent() {
        val user = uiState.value.currentUser ?: return
        viewModelScope.launch {
            repository.acceptPrivacyConsent(user)
            transientState.value = transientState.value.copy(
                statusBanner = "BYOD workplace policy accepted."
            )
        }
    }

    fun clockIn(enforceCampusBoundary: Boolean = true) {
        val user = uiState.value.currentUser ?: return
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val res = repository.clockIn(user, enforceCampusBoundary = enforceCampusBoundary)
            transientState.value = transientState.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { "Shift started inside authorized campus. KV Workplace Launcher active." },
                    onFailure = { it.message ?: "Unable to start shift." }
                )
            )
        }
    }

    fun toggleBreak() {
        val user = uiState.value.currentUser ?: return
        viewModelScope.launch {
            val res = repository.toggleBreak(user)
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = {
                        if (it.status == "ON_BREAK") "Break started. Shift timer paused."
                        else "Shift resumed. Break logged (${it.breakMinutes}m total)."
                    },
                    onFailure = { it.message ?: "Unable to update break." }
                )
            )
        }
    }

    fun clockOut() {
        val user = uiState.value.currentUser ?: return
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val res = repository.clockOut(user)
            transientState.value = transientState.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { "Shift completed and queued for sync." },
                    onFailure = { it.message ?: "Unable to end shift." }
                )
            )
        }
    }

    fun captureAdminLocationAudit() {
        val admin = uiState.value.currentUser ?: return
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val res = repository.captureAdminLocationAudit(admin)
            transientState.value = transientState.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { ping ->
                        val status = if (ping.withinGeofence) "INSIDE perimeter" else "OUTSIDE perimeter"
                        "Admin GPS audit captured (${ping.distanceToSiteMeters.toInt()}m • $status)."
                    },
                    onFailure = { it.message ?: "Unable to capture GPS fix." }
                )
            )
        }
    }

    fun logSupervisorCall(supervisor: SupervisorDeploymentEntity) {
        val actor = uiState.value.currentUser?.employeeCode ?: "PRE_LOGIN_STAFF"
        viewModelScope.launch {
            repository.logSupervisorDirectCall(actor, supervisor)
        }
    }

    fun logLauncherAppOpened(app: AllowedAppEntity) {
        val actor = uiState.value.currentUser?.employeeCode ?: "STAFF"
        viewModelScope.launch {
            repository.logLauncherAppLaunch(actor, app)
        }
    }

    fun toggleAllowedApp(app: AllowedAppEntity, enabled: Boolean) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            repository.setAllowedAppEnabled(adminCode, app, enabled)
            transientState.value = transientState.value.copy(
                statusBanner = "${app.displayName} ${if (enabled) "enabled" else "restricted"} in Staff Launcher."
            )
        }
    }

    fun addAllowedApp(
        displayName: String,
        description: String,
        category: String,
        packageName: String,
        workingHoursOnly: Boolean
    ) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            val res = repository.addAllowedWorkApp(
                adminCode = adminCode,
                displayName = displayName,
                description = description,
                category = category,
                packageName = packageName,
                workingHoursOnly = workingHoursOnly
            )
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Added '${it.displayName}' to approved launcher apps." },
                    onFailure = { it.message ?: "Unable to add approved application." }
                )
            )
        }
    }

    fun removeAllowedApp(app: AllowedAppEntity) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            repository.removeAllowedWorkApp(adminCode, app)
            transientState.value = transientState.value.copy(
                statusBanner = "Removed '${app.displayName}' from approved launcher apps."
            )
        }
    }

    fun emergencyAdminUnlock(
        adminIdentifier: String,
        adminPassword: String,
        onUnlocked: () -> Unit,
        onError: (String) -> Unit
    ) {
        val activeUser = uiState.value.currentUser
        callDurationMonitor.stopMonitoring()
        viewModelScope.launch {
            val res = repository.emergencyAdminUnlock(
                adminIdentifier = adminIdentifier,
                adminPassword = adminPassword,
                activeEmployee = activeUser
            )
            res.fold(
                onSuccess = { msg ->
                    transientState.value = TransientUiState(statusBanner = msg)
                    onUnlocked()
                },
                onFailure = { err ->
                    onError(err.message ?: "Emergency unlock denied.")
                }
            )
        }
    }

    fun saveSupervisor(
        existingId: String?,
        fullName: String,
        roleTitle: String,
        department: String,
        phoneNumber: String,
        shiftType: String,
        shiftWindow: String,
        contactType: String = com.example.data.local.ShiftContactType.SUPERVISOR,
        supervisorGender: String = com.example.data.local.StaffGender.MALE,
        shiftName: String = "Morning Shift",
        companyIdOverride: String? = null
    ) {
        val currentUser = uiState.value.currentUser
        val adminCode = currentUser?.employeeCode ?: "admin"
        val targetCompanyId = companyIdOverride?.takeIf { it.isNotBlank() }
            ?: currentUser?.companyId?.takeIf { it.isNotBlank() }
            ?: uiState.value.preferences.verifiedCompanyId
        viewModelScope.launch {
            val res = repository.saveSupervisor(
                adminCode = adminCode,
                existingId = existingId,
                fullName = fullName,
                roleTitle = roleTitle,
                department = department,
                phoneNumber = phoneNumber,
                shiftType = shiftType,
                shiftWindow = shiftWindow,
                contactType = contactType,
                supervisorGender = supervisorGender,
                shiftName = shiftName,
                companyId = targetCompanyId
            )
            val syncSuffix = if (repository.isCloudSyncConnected()) {
                " Synced live to all company phones."
            } else {
                " Saved locally (connect Google Cloud Sync to push to other phones)."
            }
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Updated ${it.fullName}.$syncSuffix" },
                    onFailure = { it.message ?: "Failed to save contact." }
                )
            )
        }
    }

    fun deleteSupervisor(supervisor: SupervisorDeploymentEntity) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            repository.deleteSupervisor(adminCode, supervisor)
            val syncSuffix = if (repository.isCloudSyncConnected()) " Synced live to all phones." else ""
            transientState.value = transientState.value.copy(
                statusBanner = "Removed ${supervisor.fullName} from roster.$syncSuffix"
            )
        }
    }

    fun toggleNativeTelephonyMonitor(enable: Boolean) {
        val user = uiState.value.currentUser ?: return
        if (!enable) {
            callDurationMonitor.stopMonitoring()
            transientState.value = transientState.value.copy(
                statusBanner = "Native call-duration monitor paused."
            )
            return
        }
        val started = callDurationMonitor.startMonitoring { completed ->
            viewModelScope.launch {
                repository.recordCallDuration(
                    employee = user,
                    direction = completed.direction,
                    category = transientState.value.activeDialerCategory,
                    durationSeconds = completed.durationSeconds,
                    source = "NATIVE_TELEPHONY",
                    startedAt = completed.startedAt,
                    endedAt = completed.endedAt
                )
                transientState.value = transientState.value.copy(
                    statusBanner = "Recorded native ${completed.direction.lowercase()} call duration: ${completed.durationSeconds}s."
                )
            }
        }
        transientState.value = transientState.value.copy(
            statusBanner = if (started) {
                "Native TelephonyManager listener active (duration-only, zero audio)."
            } else {
                "Grant Phone State permission to enable native dialer call-duration tracking."
            }
        )
    }

    fun refreshPhoneStatePermission() {
        callDurationMonitor.refreshPermissionStatus()
    }

    fun updateDialerMeta(category: String, direction: String) {
        transientState.value = transientState.value.copy(
            activeDialerCategory = category,
            activeDialerDirection = direction
        )
    }

    fun startWorkCallSessionTimer() {
        transientState.value = transientState.value.copy(
            activeDialerCallStartMs = System.currentTimeMillis(),
            statusBanner = "Work call duration timer active."
        )
    }

    fun finishWorkCallSessionTimer() {
        val user = uiState.value.currentUser ?: return
        val startedAt = transientState.value.activeDialerCallStartMs ?: return
        val endedAt = System.currentTimeMillis()
        val durationSec = ((endedAt - startedAt) / 1000L).coerceAtLeast(1L)
        val category = transientState.value.activeDialerCategory
        val direction = transientState.value.activeDialerDirection

        transientState.value = transientState.value.copy(activeDialerCallStartMs = null)
        viewModelScope.launch {
            repository.recordCallDuration(
                employee = user,
                direction = direction,
                category = category,
                durationSeconds = durationSec,
                source = "WORK_DIALER",
                startedAt = startedAt,
                endedAt = endedAt
            )
            transientState.value = transientState.value.copy(
                statusBanner = "Logged work call duration (${durationSec}s • $category)."
            )
        }
    }

    fun rescanDeviceCompliance() {
        val user = uiState.value.currentUser ?: return
        viewModelScope.launch {
            val device = repository.recordDevicePosture(user)
            devicePostureState.value = repository.inspectDevicePosture()
            transientState.value = transientState.value.copy(
                statusBanner = "Compliance scan complete: ${device.complianceStatus}."
            )
        }
    }

    fun updateServerUrl(url: String) {
        viewModelScope.launch {
            repository.updateServerUrl(url)
            transientState.value = transientState.value.copy(
                statusBanner = "Updated backend URL to $url"
            )
        }
    }

    fun testBackendConnection() {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val result = repository.testBackendConnection()
            transientState.value = transientState.value.copy(
                isBusy = false,
                backendHealthStatus = result.fold(
                    onSuccess = { it },
                    onFailure = { "Offline-first mode: ${it.message ?: "Server unreachable"}" }
                )
            )
        }
    }

    fun syncNow() {
        repository.triggerImmediateSync()
        val currentUser = uiState.value.currentUser
        val actorCode = currentUser?.employeeCode ?: "DEVICE"
        val effectiveCompanyId = currentUser?.companyId?.takeIf { it.isNotBlank() }
            ?: uiState.value.preferences.verifiedCompanyId
        val isAdmin = currentUser?.role == UserRole.ADMIN
        viewModelScope.launch {
            if (repository.isCloudSyncConnected()) {
                val cloudRes = repository.forceCloudSyncNow(
                    companyIdOverride = effectiveCompanyId,
                    actorCode = actorCode,
                    pushLocalFirst = isAdmin
                )
                // Also pull optional central REST bundle if configured
                repository.pullCentralSyncBundle()
                transientState.value = transientState.value.copy(
                    statusBanner = cloudRes.fold(
                        onSuccess = { it },
                        onFailure = { it.message ?: "Cloud sync encountered an error." }
                    )
                )
            } else {
                val centralRes = repository.pullCentralSyncBundle()
                transientState.value = transientState.value.copy(
                    statusBanner = centralRes.getOrElse {
                        "Sign in with Google for live multi-phone sync (local WorkManager batch queued)."
                    }
                )
            }
        }
    }

    fun enrollEmployee(
        employeeCode: String,
        fullName: String,
        department: String,
        designation: String,
        shiftName: String,
        shiftStartHour: Int,
        shiftEndHour: Int,
        initialPassword: String,
        gender: String = com.example.data.local.StaffGender.MALE
    ) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            val res = repository.enrollEmployee(
                adminCode = adminCode,
                employeeCode = employeeCode,
                fullName = fullName,
                department = department,
                designation = designation,
                shiftName = shiftName,
                shiftStartHour = shiftStartHour,
                shiftEndHour = shiftEndHour,
                initialPassword = initialPassword,
                gender = gender
            )
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Enrolled ${it.employeeCode} (${it.fullName}). Ready for staff login." },
                    onFailure = { it.message ?: "Failed to enroll employee." }
                )
            )
        }
    }

    fun toggleEmployeeStatus(employee: EmployeeEntity) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            repository.setEmployeeStatus(adminCode, employee, !employee.isActive)
            transientState.value = transientState.value.copy(
                statusBanner = "${employee.employeeCode} set to ${if (!employee.isActive) "ACTIVE" else "SUSPENDED"}."
            )
        }
    }

    fun updateGeofenceSite(
        existingId: String?,
        name: String,
        address: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double
    ) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            repository.saveGeofenceSite(
                adminCode = adminCode,
                existingId = existingId,
                name = name,
                address = address,
                latitude = latitude,
                longitude = longitude,
                radiusMeters = radiusMeters
            )
            transientState.value = transientState.value.copy(
                statusBanner = "Geofence perimeter '$name' updated (${radiusMeters.toInt()}m)."
            )
        }
    }

    fun exportAndShareExcel() {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val result = repository.generateExcelReportForShare()
            transientState.value = result.fold(
                onSuccess = { (file, intent) ->
                    transientState.value.copy(
                        isBusy = false,
                        pendingShareIntent = intent,
                        statusBanner = "Generated ${file.fileName} (${file.byteSize / 1024} KB • ${file.recordCount} rows)."
                    )
                },
                onFailure = {
                    transientState.value.copy(
                        isBusy = false,
                        statusBanner = "Excel export failed: ${it.message}"
                    )
                }
            )
        }
    }

    fun exportAndShareCsv() {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val result = repository.generateCsvReportForShare()
            transientState.value = result.fold(
                onSuccess = { (file, intent) ->
                    transientState.value.copy(
                        isBusy = false,
                        pendingShareIntent = intent,
                        statusBanner = "Generated ${file.fileName} (${file.recordCount} rows)."
                    )
                },
                onFailure = {
                    transientState.value.copy(
                        isBusy = false,
                        statusBanner = "CSV export failed: ${it.message}"
                    )
                }
            )
        }
    }

    fun saveExcelToSafUri(uri: Uri) {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val res = repository.saveExcelReportToUri(uri)
            transientState.value = transientState.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { bytes -> "Saved Excel workbook (${bytes / 1024} KB) to device storage." },
                    onFailure = { "Save failed: ${it.message}" }
                )
            )
        }
    }

    fun saveCsvToSafUri(uri: Uri) {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val res = repository.saveCsvReportToUri(uri)
            transientState.value = transientState.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { bytes -> "Saved CSV report (${bytes} B) to device storage." },
                    onFailure = { "Save failed: ${it.message}" }
                )
            )
        }
    }

    fun exportAndShareShiftRoster() {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val result = repository.generateShiftRosterCsvForShare()
            transientState.value = result.fold(
                onSuccess = { (file, intent) ->
                    transientState.value.copy(
                        isBusy = false,
                        pendingShareIntent = intent,
                        statusBanner = "Exported shift roster ${file.fileName} (${file.recordCount} staff)."
                    )
                },
                onFailure = {
                    transientState.value.copy(
                        isBusy = false,
                        statusBanner = "Shift roster export failed: ${it.message}"
                    )
                }
            )
        }
    }

    fun saveShiftRosterToSafUri(uri: Uri) {
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val res = repository.saveShiftRosterCsvToUri(uri)
            transientState.value = transientState.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { bytes -> "Saved Shift Roster CSV (${bytes} B). Edit in Excel & import back anytime." },
                    onFailure = { "Shift roster save failed: ${it.message}" }
                )
            )
        }
    }

    fun importShiftRosterFromUri(uri: Uri) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            transientState.value = transientState.value.copy(isBusy = true)
            val res = repository.importShiftRosterFromUri(adminCode, uri)
            transientState.value = transientState.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { summary ->
                        if (summary.updatedCount > 0) {
                            val skipNote = if (summary.skippedCount > 0) " (${summary.skippedCount} skipped)" else ""
                            "Shift roster imported: updated ${summary.updatedCount} staff$skipNote."
                        } else {
                            val reason = summary.errors.firstOrNull() ?: "No matching Employee IDs found."
                            "Shift roster import skipped: $reason"
                        }
                    },
                    onFailure = { "Shift roster import failed: ${it.message}" }
                )
            )
        }
    }

    fun updateEmployeeShift(
        employee: EmployeeEntity,
        shiftName: String,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ) {
        val adminCode = uiState.value.currentUser?.employeeCode ?: "admin"
        viewModelScope.launch {
            val res = repository.updateEmployeeShift(
                adminCode = adminCode,
                employee = employee,
                shiftName = shiftName,
                startHour = startHour,
                startMinute = startMinute,
                endHour = endHour,
                endMinute = endMinute
            )
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Updated shift for ${it.employeeCode}: ${it.shiftName}." },
                    onFailure = { it.message ?: "Failed to update employee shift." }
                )
            )
        }
    }

    fun submitStaffOperationalRequest(
        requestType: String,
        title: String,
        reason: String,
        priority: String = "HIGH"
    ) {
        val user = uiState.value.currentUser ?: return
        viewModelScope.launch {
            val res = repository.submitStaffOperationalRequest(
                employee = user,
                requestType = requestType,
                title = title,
                reason = reason,
                shiftId = uiState.value.activeSession?.id.orEmpty(),
                floorName = uiState.value.activeSession?.assignedFloorName?.ifBlank { user.assignedFloorName }
                    ?: user.assignedFloorName,
                priority = priority
            )
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = { rec ->
                        "Submitted ${com.example.data.remote.StaffRequestType.displayLabel(rec.requestType)} (${rec.ticketCode}). Synced live to Supervisor & Admin."
                    },
                    onFailure = { it.message ?: "Could not submit request. Ensure cloud sync is connected." }
                )
            )
        }
    }

    fun decideStaffOperationalRequest(
        requestId: String,
        newStatus: String,
        remarks: String
    ) {
        val approver = uiState.value.currentUser ?: return
        viewModelScope.launch {
            val res = repository.decideStaffOperationalRequest(
                approver = approver,
                requestId = requestId,
                newStatus = newStatus,
                remarks = remarks
            )
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = {
                        val label = com.example.data.remote.StaffRequestStatus.displayLabel(newStatus)
                        "Request marked $label and synced live to all devices."
                    },
                    onFailure = { it.message ?: "Failed to update request status." }
                )
            )
        }
    }

    fun cancelOrReplyOwnOperationalRequest(
        requestId: String,
        newStatus: String,
        updatedReason: String
    ) {
        val staff = uiState.value.currentUser ?: return
        viewModelScope.launch {
            val res = repository.cancelOrReplyOwnOperationalRequest(
                staff = staff,
                requestId = requestId,
                newStatus = newStatus,
                updatedReason = updatedReason
            )
            transientState.value = transientState.value.copy(
                statusBanner = res.fold(
                    onSuccess = {
                        if (newStatus == com.example.data.remote.StaffRequestStatus.CANCELLED) {
                            "Request cancelled and synced."
                        } else {
                            "Clarification sent to Supervisor/Admin."
                        }
                    },
                    onFailure = { it.message ?: "Could not update request." }
                )
            )
        }
    }

    private data class PersonalSnapshot(
        val activeSession: AttendanceSessionEntity?,
        val attendance: List<AttendanceSessionEntity>,
        val calls: List<CallDurationEntity>
    )

    class Factory(
        private val repository: OfficeOsRepository,
        private val callDurationMonitor: CallDurationMonitor
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return OfficeOsViewModel(repository, callDurationMonitor) as T
        }
    }
}
