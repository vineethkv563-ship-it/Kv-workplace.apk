package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.AppNotificationEntity
import com.example.data.local.AppUpdateReleaseEntity
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.ComplaintCategoryEntity
import com.example.data.local.ComplaintHistoryEntity
import com.example.data.local.DailyShiftRosterEntity
import com.example.data.local.DynamicAreaEntity
import com.example.data.local.DynamicFloorEntity
import com.example.data.local.DynamicLocationEntity
import com.example.data.local.EmergencyShiftUnlockEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.FeedbackRequestEntity
import com.example.data.local.FieldActivityAuditEntity
import com.example.data.local.MovementAlertEntity
import com.example.data.local.MovementSettingsEntity
import com.example.data.local.OtpPurpose
import com.example.data.local.ShiftStatus
import com.example.data.local.StaffImportHistoryEntity
import com.example.data.local.SupervisorShiftReportEntity
import com.example.data.local.UserRole
import com.example.data.repository.MasterOpsRepository
import com.example.device.AppUpdateEvaluation
import com.example.device.AppUpdateManager
import com.example.device.MasterStaffImportPreview
import com.example.device.MovementMonitorEngine
import com.example.device.MovementSensorSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MasterOpsUiState(
    val floors: List<DynamicFloorEntity> = emptyList(),
    val areas: List<DynamicAreaEntity> = emptyList(),
    val locations: List<DynamicLocationEntity> = emptyList(),
    val categories: List<ComplaintCategoryEntity> = emptyList(),
    val emergencyUnlocks: List<EmergencyShiftUnlockEntity> = emptyList(),
    val complaintHistory: List<ComplaintHistoryEntity> = emptyList(),
    val movementSettings: MovementSettingsEntity = MovementSettingsEntity(),
    val movementAlerts: List<MovementAlertEntity> = emptyList(),
    val notifications: List<AppNotificationEntity> = emptyList(),
    val appReleases: List<AppUpdateReleaseEntity> = emptyList(),
    val staffImportHistory: List<StaffImportHistoryEntity> = emptyList(),
    val dailyShiftRosters: List<DailyShiftRosterEntity> = emptyList(),
    val feedbackRequests: List<FeedbackRequestEntity> = emptyList(),
    val supervisorShiftReports: List<SupervisorShiftReportEntity> = emptyList(),
    val fieldActivityAudits: List<FieldActivityAuditEntity> = emptyList(),
    val pendingMasterStaffPreview: MasterStaffImportPreview? = null,
    val pendingShareIntent: Intent? = null,
    val appUpdateEvaluation: AppUpdateEvaluation = AppUpdateEvaluation(),
    val dismissedOptionalVersion: String? = null,
    val movementSensor: MovementSensorSnapshot = MovementSensorSnapshot(),
    val otpStatusMessage: String? = null,
    val bannerMessage: String? = null,
    val isBusy: Boolean = false,
    val deepLinkComplaintId: String? = null,
    val deepLinkMovementStaffId: String? = null
)

private data class MasterTransientState(
    val otpStatusMessage: String? = null,
    val bannerMessage: String? = null,
    val isBusy: Boolean = false,
    val deepLinkComplaintId: String? = null,
    val deepLinkMovementStaffId: String? = null,
    val dismissedOptionalVersion: String? = null,
    val remoteUpdateEvaluation: AppUpdateEvaluation? = null,
    val pendingMasterStaffPreview: MasterStaffImportPreview? = null,
    val pendingShareIntent: Intent? = null
)

class MasterOpsViewModel(
    val repository: MasterOpsRepository,
    private val movementMonitorEngine: MovementMonitorEngine
) : ViewModel() {

    private val transient = MutableStateFlow(MasterTransientState())
    private var monitoredEmployee: EmployeeEntity? = null
    private var monitoredShiftActive: Boolean = false

    private val configBundleFlow = combine(
        repository.floorsFlow,
        repository.areasFlow,
        repository.locationsFlow,
        repository.categoriesFlow
    ) { floors, areas, locations, categories ->
        ConfigBundle(floors, areas, locations, categories)
    }

    private val opsBundleFlow = combine(
        repository.emergencyUnlocksFlow,
        repository.complaintHistoryFlow,
        repository.movementSettingsFlow,
        repository.movementAlertsFlow,
        repository.notificationsFlow
    ) { unlocks, history, settings, alerts, notifications ->
        OpsBundle(
            emergencyUnlocks = unlocks,
            complaintHistory = history,
            movementSettings = settings ?: MovementSettingsEntity(),
            movementAlerts = alerts,
            notifications = notifications
        )
    }

    private val reportingBundleFlow = combine(
        repository.supervisorShiftReportsFlow,
        repository.fieldActivityAuditsFlow
    ) { reports, audits ->
        reports to audits
    }

    private val portalBundleFlow = combine(
        repository.appReleasesFlow,
        repository.portalManager.staffImportHistoryFlow,
        repository.portalManager.dailyShiftRostersFlow,
        repository.portalManager.feedbackRequestsFlow,
        reportingBundleFlow
    ) { releases, importHistory, rosters, feedback, (supReports, fieldAudits) ->
        PortalBundle(
            appReleases = releases,
            staffImportHistory = importHistory,
            dailyShiftRosters = rosters,
            feedbackRequests = feedback,
            supervisorShiftReports = supReports,
            fieldActivityAudits = fieldAudits
        )
    }

    val uiState: StateFlow<MasterOpsUiState> = combine(
        configBundleFlow,
        opsBundleFlow,
        portalBundleFlow,
        movementMonitorEngine.snapshot,
        transient
    ) { config, ops, portal, sensor, tr ->
        val localEval = AppUpdateManager.evaluatePublishedReleases(
            installedVersion = BuildConfig.VERSION_NAME,
            publishedReleases = portal.appReleases
        )
        // Prefer local published evaluation when local releases exist, or remote evaluation if newer
        val effectiveEval = if (localEval.updateAvailable) {
            localEval
        } else {
            tr.remoteUpdateEvaluation ?: localEval
        }
        MasterOpsUiState(
            floors = config.floors,
            areas = config.areas,
            locations = config.locations,
            categories = config.categories,
            emergencyUnlocks = ops.emergencyUnlocks,
            complaintHistory = ops.complaintHistory,
            movementSettings = ops.movementSettings,
            movementAlerts = ops.movementAlerts,
            notifications = ops.notifications,
            appReleases = portal.appReleases,
            staffImportHistory = portal.staffImportHistory,
            dailyShiftRosters = portal.dailyShiftRosters,
            feedbackRequests = portal.feedbackRequests,
            supervisorShiftReports = portal.supervisorShiftReports,
            fieldActivityAudits = portal.fieldActivityAudits,
            pendingMasterStaffPreview = tr.pendingMasterStaffPreview,
            pendingShareIntent = tr.pendingShareIntent,
            appUpdateEvaluation = effectiveEval,
            dismissedOptionalVersion = tr.dismissedOptionalVersion,
            movementSensor = sensor,
            otpStatusMessage = tr.otpStatusMessage,
            bannerMessage = tr.bannerMessage,
            isBusy = tr.isBusy,
            deepLinkComplaintId = tr.deepLinkComplaintId,
            deepLinkMovementStaffId = tr.deepLinkMovementStaffId
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MasterOpsUiState()
    )

    init {
        viewModelScope.launch {
            repository.ensureMasterBootstrapData()
        }
        // Automatic startup + periodic 6-hour version check (never triggered on screen navigation)
        viewModelScope.launch {
            while (true) {
                runCatching {
                    val eval = repository.checkForAppUpdates(installedVersion = BuildConfig.VERSION_NAME)
                    transient.value = transient.value.copy(remoteUpdateEvaluation = eval)
                }
                delay(AppUpdateManager.CHECK_INTERVAL_MS)
            }
        }
        // Independent background 15-second SLA + shift-only movement evaluator
        viewModelScope.launch {
            while (true) {
                runCatching {
                    repository.evaluateComplaintSlas()
                    val emp = monitoredEmployee
                    if (emp != null && monitoredShiftActive) {
                        val snap = movementMonitorEngine.snapshot.value
                        repository.evaluateStaffMovementHeartbeat(
                            employee = emp,
                            lastMovementAt = snap.lastMovementAt,
                            dataAvailability = snap.dataAvailability
                        )
                    }
                }
                delay(15_000L)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        movementMonitorEngine.stopShiftMonitoring()
    }

    fun clearBanner() {
        transient.value = transient.value.copy(bannerMessage = null)
    }

    fun clearOtpPreview() {
        transient.value = transient.value.copy(otpStatusMessage = null)
    }

    fun setDeepLinkComplaint(complaintId: String?) {
        if (!complaintId.isNullOrBlank()) {
            transient.value = transient.value.copy(deepLinkComplaintId = complaintId)
        }
    }

    fun setDeepLinkMovementStaff(staffId: String?) {
        if (!staffId.isNullOrBlank()) {
            transient.value = transient.value.copy(deepLinkMovementStaffId = staffId)
        }
    }

    fun clearDeepLinks() {
        transient.value = transient.value.copy(
            deepLinkComplaintId = null,
            deepLinkMovementStaffId = null
        )
    }

    fun syncShiftMovementMonitor(user: EmployeeEntity?, activeShift: AttendanceSessionEntity?) {
        val shouldMonitor = user != null &&
            user.role == UserRole.EMPLOYEE &&
            user.isActive &&
            activeShift != null &&
            activeShift.status == ShiftStatus.ACTIVE

        monitoredEmployee = if (shouldMonitor) user else null
        monitoredShiftActive = shouldMonitor
        if (shouldMonitor) {
            movementMonitorEngine.startShiftMonitoring()
        } else {
            movementMonitorEngine.stopShiftMonitoring()
        }
    }

    // --- OTP Login & Two-Step App Logout ---

    fun requestLoginOtp(employeeCode: String, mobileNumber: String, portalRole: String) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, otpStatusMessage = null)
            val res = repository.requestOtp(
                employeeCode = employeeCode,
                mobileNumber = mobileNumber,
                purpose = OtpPurpose.LOGIN,
                expectedPortalRole = portalRole
            )
            transient.value = transient.value.copy(
                isBusy = false,
                otpStatusMessage = res.fold(
                    onSuccess = {
                        "OTP sent to ${it.maskedPhone} (valid 5 min). Local verification code: ${it.offlineDemoOtp}"
                    },
                    onFailure = { it.message ?: "Unable to issue OTP." }
                )
            )
        }
    }

    fun verifyLoginOtp(
        employeeCode: String,
        mobileNumber: String,
        otpCode: String,
        portalRole: String
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.verifyLoginOtp(
                employeeCode = employeeCode,
                mobileNumber = mobileNumber,
                otpInput = otpCode,
                expectedPortalRole = portalRole
            )
            transient.value = res.fold(
                onSuccess = { emp ->
                    val msg = if (emp.role == UserRole.SUPERVISOR) {
                        "OTP verified. Welcome to Supervisor Dashboard, ${emp.fullName}."
                    } else {
                        "OTP verified for ${emp.fullName}. Tap Shift Login inside the app to start shift."
                    }
                    transient.value.copy(isBusy = false, otpStatusMessage = null, bannerMessage = msg)
                },
                onFailure = { err ->
                    transient.value.copy(isBusy = false, otpStatusMessage = err.message ?: "OTP verification failed.")
                }
            )
        }
    }

    fun requestAppLogoutOtp(user: EmployeeEntity, mobileNumber: String) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, otpStatusMessage = null)
            val res = repository.requestOtp(
                employeeCode = user.employeeCode,
                mobileNumber = mobileNumber,
                purpose = OtpPurpose.APP_LOGOUT,
                expectedPortalRole = user.role
            )
            transient.value = transient.value.copy(
                isBusy = false,
                otpStatusMessage = res.fold(
                    onSuccess = {
                        "App Logout OTP sent to ${it.maskedPhone}. Active shift will remain running. Code: ${it.offlineDemoOtp}"
                    },
                    onFailure = { it.message ?: "Unable to send logout OTP." }
                )
            )
        }
    }

    fun verifyAppLogoutOtp(
        user: EmployeeEntity,
        mobileNumber: String,
        otpCode: String,
        onVerified: () -> Unit
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.verifyAppLogoutOtpPreservingShift(
                user = user,
                mobileNumber = mobileNumber,
                otpInput = otpCode
            )
            res.fold(
                onSuccess = { shiftPreserved ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        otpStatusMessage = null,
                        bannerMessage = if (shiftPreserved) {
                            "Logged out of app. Your active shift remains preserved."
                        } else {
                            "Logged out of app."
                        }
                    )
                    onVerified()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        otpStatusMessage = err.message ?: "App logout OTP verification failed."
                    )
                }
            )
        }
    }

    // --- Shift Start, 9-Hour Shift Logout Guard & Admin Emergency Unlock ---

    fun startFloorShift(employee: EmployeeEntity, floorOverride: String? = null, areaOverride: String? = null) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.startFloorShift(employee, floorOverride, areaOverride)
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = res.fold(
                    onSuccess = {
                        movementMonitorEngine.startShiftMonitoring()
                        "Shift Login recorded on ${it.assignedFloorName} (${it.assignedAreaName}). 9-hour timer active."
                    },
                    onFailure = { it.message ?: "Unable to start floor shift." }
                )
            )
        }
    }

    fun attemptShiftLogoutWithNineHourGuard(
        employee: EmployeeEntity?,
        onAllowedLogout: () -> Unit
    ) {
        if (employee == null) {
            onAllowedLogout()
            return
        }
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.attemptShiftLogout(employee)
            res.fold(
                onSuccess = {
                    movementMonitorEngine.stopShiftMonitoring()
                    transient.value = transient.value.copy(
                        isBusy = false,
                        bannerMessage = "Shift Logout completed. Returning to normal UI."
                    )
                    onAllowedLogout()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        bannerMessage = err.message ?: "Shift Logout is locked for 9 hours."
                    )
                }
            )
        }
    }

    fun adminEmergencyUnlockShift(admin: EmployeeEntity, targetEmployeeId: String, reason: String) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.adminEmergencyUnlockShift(admin, targetEmployeeId, reason)
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = res.fold(
                    onSuccess = { "Emergency Shift Unlock granted for ${it.employeeCode} (${it.employeeName})." },
                    onFailure = { it.message ?: "Unable to unlock shift." }
                )
            )
        }
    }

    fun notifyEarlyEmergencyAdminUnlock(
        employee: EmployeeEntity?,
        activeShift: AttendanceSessionEntity?,
        adminId: String
    ) {
        if (employee == null || activeShift == null) return
        viewModelScope.launch {
            repository.notifySupervisorEarlyLogoutIfUnderNineHours(
                employee = employee,
                shift = activeShift,
                eventType = "Emergency Admin Unlock (<9h)",
                reason = "Unlocked by Admin $adminId before 9 hours."
            )
        }
    }

    // --- Dynamic Floor / Area / Location / Category CRUD ---

    fun addDynamicFloor(admin: EmployeeEntity, name: String) {
        viewModelScope.launch {
            val res = repository.addDynamicFloor(admin, name)
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = { "Added floor '${it.name}' — synced to Supervisor & Staff screens." },
                    onFailure = { it.message ?: "Unable to add floor." }
                )
            )
        }
    }

    fun toggleDynamicFloor(admin: EmployeeEntity, floor: DynamicFloorEntity, active: Boolean) {
        viewModelScope.launch {
            repository.toggleDynamicFloor(admin, floor, active)
            transient.value = transient.value.copy(
                bannerMessage = "${floor.name} set to ${if (active) "Active" else "Inactive"}."
            )
        }
    }

    fun addDynamicArea(admin: EmployeeEntity, floorId: String, areaName: String) {
        viewModelScope.launch {
            val res = repository.addDynamicArea(admin, floorId, areaName)
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = { "Added area '${it.name}'." },
                    onFailure = { it.message ?: "Unable to add area." }
                )
            )
        }
    }

    fun addDynamicLocation(admin: EmployeeEntity, floorId: String, areaId: String, locationName: String) {
        viewModelScope.launch {
            val res = repository.addDynamicLocation(admin, floorId, areaId, locationName)
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = { "Added specific location '${it.name}'." },
                    onFailure = { it.message ?: "Unable to add location." }
                )
            )
        }
    }

    fun addComplaintCategory(admin: EmployeeEntity, name: String) {
        viewModelScope.launch {
            val res = repository.addComplaintCategory(admin, name)
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = { "Added complaint category '${it.name}'." },
                    onFailure = { it.message ?: "Unable to add category." }
                )
            )
        }
    }

    // --- 4-Step Complaints, Atomic Claim & Mandatory Photo Completion ---

    fun submitFourStepComplaint(
        reporter: EmployeeEntity,
        floorName: String,
        areaName: String,
        specificLocation: String,
        category: String,
        priority: String,
        description: String,
        beforePhotoPath: String?,
        onSubmitted: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.submitFourStepComplaint(
                reporter = reporter,
                floorName = floorName,
                areaName = areaName,
                specificLocation = specificLocation,
                category = category,
                priority = priority,
                description = description,
                beforePhotoPath = beforePhotoPath
            )
            res.fold(
                onSuccess = { c ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        bannerMessage = "${c.ticketCode} submitted for ${c.floorName} • ${c.wing} (${c.areaName}). Floor staff notified with sound."
                    )
                    onSubmitted()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        bannerMessage = err.message ?: "Failed to submit complaint."
                    )
                }
            )
        }
    }

    fun claimComplaintAtomically(staff: EmployeeEntity, complaintId: String) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.claimComplaintAtomically(staff, complaintId)
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = res.fold(
                    onSuccess = {
                        movementMonitorEngine.recordConfirmedMovement()
                        "${it.ticketCode} claimed (WORK IN PROGRESS). Complete within 15 min with camera photo."
                    },
                    onFailure = { it.message ?: "Unable to claim complaint." }
                )
            )
        }
    }

    fun completeComplaintWithMandatoryPhoto(
        staff: EmployeeEntity,
        complaintId: String,
        afterPhotoPath: String?,
        remarks: String
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.completeComplaintWithMandatoryPhoto(
                staff = staff,
                complaintId = complaintId,
                afterPhotoPath = afterPhotoPath,
                remarks = remarks
            )
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = res.fold(
                    onSuccess = {
                        movementMonitorEngine.recordConfirmedMovement()
                        "${it.ticketCode} resolved with mandatory completion photograph."
                    },
                    onFailure = { it.message ?: "Unable to complete complaint." }
                )
            )
        }
    }

    // --- Movement Monitoring Settings & Supervisor Alert Actions ---

    fun updateMovementSettings(
        admin: EmployeeEntity,
        isEnabled: Boolean,
        thresholdMinutes: Int,
        toleranceMeters: Float,
        startHour: Int,
        endHour: Int,
        disabledFloorsCsv: String,
        disabledStaffCodesCsv: String
    ) {
        viewModelScope.launch {
            val res = repository.updateMovementSettings(
                admin = admin,
                isEnabled = isEnabled,
                thresholdMinutes = thresholdMinutes,
                toleranceMeters = toleranceMeters,
                startHour = startHour,
                endHour = endHour,
                disabledFloorsCsv = disabledFloorsCsv,
                disabledStaffCodesCsv = disabledStaffCodesCsv
            )
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = { "Saved movement monitoring settings (${it.inactivityThresholdMinutes}m threshold)." },
                    onFailure = { it.message ?: "Failed to update settings." }
                )
            )
        }
    }

    fun actOnMovementAlert(actor: EmployeeEntity, alertId: String, newStatus: String, remarks: String) {
        viewModelScope.launch {
            val res = repository.updateMovementAlertAction(actor, alertId, newStatus, remarks)
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = { "${it.alertCode} updated to ${it.status}. Staff shift unaffected." },
                    onFailure = { it.message ?: "Unable to update alert." }
                )
            )
        }
    }

    // --- In-App Updates & Version Management ---

    fun dismissOptionalUpdate(versionName: String) {
        transient.value = transient.value.copy(dismissedOptionalVersion = versionName)
    }

    fun checkForAppUpdatesNow() {
        viewModelScope.launch {
            val eval = repository.checkForAppUpdates(installedVersion = BuildConfig.VERSION_NAME)
            transient.value = transient.value.copy(remoteUpdateEvaluation = eval)
        }
    }

    fun createAppRelease(
        admin: EmployeeEntity,
        versionName: String,
        minSupportedVersion: String,
        updateType: String,
        title: String,
        newFeatures: List<String>,
        bugFixes: List<String>,
        performanceImprovements: List<String>,
        securityUpdates: List<String>,
        updateInstructions: String,
        updateUrl: String,
        publishImmediately: Boolean
    ) {
        viewModelScope.launch {
            val res = repository.createAppRelease(
                admin = admin,
                versionName = versionName,
                minSupportedVersion = minSupportedVersion,
                updateType = updateType,
                title = title,
                newFeatures = newFeatures,
                bugFixes = bugFixes,
                performanceImprovements = performanceImprovements,
                securityUpdates = securityUpdates,
                updateInstructions = updateInstructions,
                updateUrl = updateUrl,
                publishImmediately = publishImmediately
            )
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = {
                        "App release v${it.versionName} ${if (publishImmediately) "published" else "saved as draft"}."
                    },
                    onFailure = { it.message ?: "Failed to save release." }
                )
            )
        }
    }

    fun publishAppRelease(admin: EmployeeEntity, releaseId: String) {
        viewModelScope.launch {
            val res = repository.publishAppRelease(admin, releaseId)
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = { "Published app update v${it.versionName}." },
                    onFailure = { it.message ?: "Failed to publish release." }
                )
            )
        }
    }

    fun withdrawAppRelease(admin: EmployeeEntity, releaseId: String) {
        viewModelScope.launch {
            val res = repository.withdrawAppRelease(admin, releaseId)
            transient.value = transient.value.copy(
                bannerMessage = res.fold(
                    onSuccess = { "Withdrew app update v${it.versionName}." },
                    onFailure = { it.message ?: "Failed to withdraw release." }
                )
            )
        }
    }

    // --- Master Staff Sheet Excel Import/Export, Daily Shift Roster & Feedback Requests ---

    fun consumeShareIntent() {
        transient.value = transient.value.copy(pendingShareIntent = null)
    }

    fun dismissMasterStaffPreview() {
        transient.value = transient.value.copy(pendingMasterStaffPreview = null)
    }

    fun saveMasterStaffTemplateToUri(context: Context, admin: EmployeeEntity, uri: Uri) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val result = repository.portalManager.buildMasterStaffTemplateXlsx(admin).mapCatching { bytes ->
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: error("Unable to open destination file.")
                }
            }
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = result.fold(
                    onSuccess = { "Master Staff Excel Template saved successfully." },
                    onFailure = { it.message ?: "Failed to save template." }
                )
            )
        }
    }

    fun shareMasterStaffTemplate(admin: EmployeeEntity) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val result = repository.portalManager.writeMasterStaffTemplateToCache(admin)
            transient.value = result.fold(
                onSuccess = { generated ->
                    val shareIntent = repository.portalManager.buildShareIntent(
                        generated = generated,
                        subject = "KV Workplace Master Staff Template"
                    )
                    transient.value.copy(
                        isBusy = false,
                        pendingShareIntent = shareIntent,
                        bannerMessage = "Master Staff Template ready to share."
                    )
                },
                onFailure = { err ->
                    transient.value.copy(isBusy = false, bannerMessage = err.message ?: "Unable to generate template.")
                }
            )
        }
    }

    fun saveMasterStaffExportToUri(context: Context, admin: EmployeeEntity, uri: Uri) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val result = repository.portalManager.buildMasterStaffExportXlsx(admin).mapCatching { bytes ->
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: error("Unable to open destination file.")
                }
            }
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = result.fold(
                    onSuccess = { "Existing Master Staff Excel exported successfully." },
                    onFailure = { it.message ?: "Failed to export Master Staff sheet." }
                )
            )
        }
    }

    fun shareMasterStaffExport(admin: EmployeeEntity) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val result = repository.portalManager.writeMasterStaffExportToCache(admin)
            transient.value = result.fold(
                onSuccess = { generated ->
                    val shareIntent = repository.portalManager.buildShareIntent(
                        generated = generated,
                        subject = "KV Workplace Master Staff Export"
                    )
                    transient.value.copy(
                        isBusy = false,
                        pendingShareIntent = shareIntent,
                        bannerMessage = "Master Staff Sheet ready to share."
                    )
                },
                onFailure = { err ->
                    transient.value.copy(isBusy = false, bannerMessage = err.message ?: "Unable to export staff sheet.")
                }
            )
        }
    }

    fun previewMasterStaffImportFromUri(admin: EmployeeEntity, uri: Uri) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.portalManager.previewMasterStaffImportFromUri(admin, uri)
            transient.value = res.fold(
                onSuccess = { preview ->
                    transient.value.copy(
                        isBusy = false,
                        pendingMasterStaffPreview = preview,
                        bannerMessage = "Preview ready: ${preview.createCount} new, ${preview.updateCount} updates, ${preview.deactivateCount} deactivations, ${preview.errors.size} errors."
                    )
                },
                onFailure = { err ->
                    transient.value.copy(isBusy = false, bannerMessage = err.message ?: "Unable to parse Excel file.")
                }
            )
        }
    }

    fun confirmPendingMasterStaffImport(admin: EmployeeEntity) {
        val preview = transient.value.pendingMasterStaffPreview ?: return
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.portalManager.confirmMasterStaffImport(admin, preview)
            transient.value = res.fold(
                onSuccess = { history ->
                    transient.value.copy(
                        isBusy = false,
                        pendingMasterStaffPreview = null,
                        bannerMessage = "Master Staff import synced: +${history.createdCount} created, ${history.updatedCount} updated, ${history.deactivatedCount} deactivated. Existing unlisted staff preserved."
                    )
                },
                onFailure = { err ->
                    transient.value.copy(isBusy = false, bannerMessage = err.message ?: "Master Staff import failed.")
                }
            )
        }
    }

    fun upsertDailyShiftRoster(
        actor: EmployeeEntity,
        rosterDate: String,
        targetEmployeeId: String,
        buildingName: String,
        floorName: String,
        workArea: String,
        shiftName: String,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        notes: String = "",
        onSaved: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.portalManager.upsertDailyShiftRoster(
                actor = actor,
                rosterDate = rosterDate,
                targetEmployeeId = targetEmployeeId,
                buildingName = buildingName,
                floorName = floorName,
                workArea = workArea,
                shiftName = shiftName,
                startHour = startHour,
                startMinute = startMinute,
                endHour = endHour,
                endMinute = endMinute,
                notes = notes
            )
            res.fold(
                onSuccess = { entry ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        bannerMessage = "Shift roster synced for ${entry.employeeCode} (${entry.buildingName} • ${entry.floorName} • ${entry.workArea})."
                    )
                    onSaved()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        bannerMessage = err.message ?: "Unable to save daily shift roster."
                    )
                }
            )
        }
    }

    fun submitFeedbackRequest(
        actor: EmployeeEntity,
        category: String,
        priority: String,
        title: String,
        description: String,
        onSubmitted: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.portalManager.submitFeedbackRequest(
                actor = actor,
                category = category,
                priority = priority,
                title = title,
                description = description
            )
            res.fold(
                onSuccess = { req ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        bannerMessage = "Feedback ${req.ticketCode} sent to Backend Team."
                    )
                    onSubmitted()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        bannerMessage = err.message ?: "Unable to submit feedback."
                    )
                }
            )
        }
    }

    fun updateFeedbackRequest(
        admin: EmployeeEntity,
        requestId: String,
        newStatus: String,
        backendTeamResponse: String
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.portalManager.updateFeedbackRequest(
                admin = admin,
                requestId = requestId,
                newStatus = newStatus,
                backendTeamResponse = backendTeamResponse
            )
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = res.fold(
                    onSuccess = { "${it.ticketCode} updated to ${it.status}." },
                    onFailure = { it.message ?: "Unable to update feedback ticket." }
                )
            )
        }
    }

    fun reportSupervisorShift(
        supervisor: EmployeeEntity,
        selectedShift: String,
        notes: String = ""
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.reportSupervisorShift(supervisor, selectedShift, notes = notes)
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = res.fold(
                    onSuccess = { "Reported On Duty – ${it.reportedShiftName}." },
                    onFailure = { it.message ?: "Unable to submit shift report." }
                )
            )
        }
    }

    fun completeSupervisorShift(
        supervisor: EmployeeEntity,
        reportId: String
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.completeSupervisorShift(supervisor, reportId)
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = res.fold(
                    onSuccess = { "Marked ${it.reportedShiftName} as Shift Completed." },
                    onFailure = { it.message ?: "Unable to complete shift report." }
                )
            )
        }
    }

    fun correctSupervisorShiftReport(
        actor: EmployeeEntity,
        reportId: String,
        newStatus: String,
        newShiftName: String,
        reason: String
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.correctSupervisorShiftReport(actor, reportId, newStatus, newShiftName, reason)
            transient.value = transient.value.copy(
                isBusy = false,
                bannerMessage = res.fold(
                    onSuccess = { "Updated supervisor report to ${it.status}." },
                    onFailure = { it.message ?: "Unable to correct supervisor report." }
                )
            )
        }
    }

    private data class ConfigBundle(
        val floors: List<DynamicFloorEntity>,
        val areas: List<DynamicAreaEntity>,
        val locations: List<DynamicLocationEntity>,
        val categories: List<ComplaintCategoryEntity>
    )

    private data class OpsBundle(
        val emergencyUnlocks: List<EmergencyShiftUnlockEntity>,
        val complaintHistory: List<ComplaintHistoryEntity>,
        val movementSettings: MovementSettingsEntity,
        val movementAlerts: List<MovementAlertEntity>,
        val notifications: List<AppNotificationEntity>
    )

    private data class PortalBundle(
        val appReleases: List<AppUpdateReleaseEntity>,
        val staffImportHistory: List<StaffImportHistoryEntity>,
        val dailyShiftRosters: List<DailyShiftRosterEntity>,
        val feedbackRequests: List<FeedbackRequestEntity>,
        val supervisorShiftReports: List<SupervisorShiftReportEntity>,
        val fieldActivityAudits: List<FieldActivityAuditEntity>
    )

    class Factory(
        private val repository: MasterOpsRepository,
        private val movementMonitorEngine: MovementMonitorEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MasterOpsViewModel(repository, movementMonitorEngine) as T
        }
    }
}
