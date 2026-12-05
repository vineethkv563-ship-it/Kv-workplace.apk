package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Message
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import android.net.Uri
import com.example.data.local.AllowedAppEntity
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.MovementDataAvailability
import com.example.data.local.QrScanLogEntity
import com.example.data.local.QrScanType
import com.example.data.local.ShiftContactType
import com.example.data.local.ShiftStatus
import com.example.data.local.StaffGender
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.WorkAppKey
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.data.repository.AssignedSupervisorContact
import com.example.data.repository.PriorityContactItem
import com.example.data.repository.ShiftCallingPriorityPlan
import com.example.device.DpcPolicyState
import com.example.device.KioskLauncherController
import com.example.device.KvDevicePolicyController
import com.example.device.StaffNotificationGuard
import com.example.device.StaffNotificationGuardState
import com.example.device.WorkAppLauncher
import com.example.data.remote.ConnectOwnGoogleSyncBanner
import com.example.data.remote.SyncStatusIconBadge
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.SectionHeader
import com.example.ui.components.StaffGlobalSearchBar
import com.example.ui.components.StaffGlobalSearchEngine
import com.example.ui.components.StaffGlobalSearchOverlay
import com.example.ui.components.StaffMenuAction
import com.example.ui.components.StaffModuleTopBar
import com.example.ui.components.StaffPlainBlackHomeScreen
import com.example.ui.components.StaffPortalMenuBottomSheet
import com.example.ui.components.StaffSearchTarget
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryFormatters
import com.example.ui.theme.AmberShift
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TealTelemetry
import com.example.ui.viewmodel.EnterprisePortalViewModel
import com.example.ui.viewmodel.HousekeepingViewModel
import com.example.ui.viewmodel.MasterOpsUiState
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsUiState
import com.example.ui.viewmodel.OfficeOsViewModel
import com.example.ui.viewmodel.ProfileViewModel
import com.example.ui.viewmodel.WorkplaceModeViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LauncherDockTab {
    PLAIN_HOME,
    HOME_APPS,
    FLOORS,
    PROFILE,
    SUPERVISORS,
    SHIFT_LOG
}

/**
 * Full-screen locked Android Home Launcher Host backed by KV Workplace DPC.
 * Preserves active tab and session cleanly across Camera, Gallery, Phone, and Home button returns.
 */
@Composable
fun LockedWorkLauncherHost(
    viewModel: OfficeOsViewModel,
    housekeepingViewModel: HousekeepingViewModel,
    profileViewModel: ProfileViewModel,
    masterOpsViewModel: MasterOpsViewModel,
    workplaceModeViewModel: WorkplaceModeViewModel,
    enterpriseViewModel: EnterprisePortalViewModel,
    dpcState: DpcPolicyState,
    onRequestLockTask: () -> Unit,
    onBeforeLaunchApprovedApp: () -> Unit,
    onRefreshDpcState: () -> Unit,
    onLogoutAndUnlock: () -> Unit,
    onAppLogoutPreservingShift: () -> Unit,
    onEmergencyAdminUnlock: (adminId: String, adminPassword: String, onError: (String) -> Unit) -> Unit,
    sessionActivationKey: String = ""
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hkState by housekeepingViewModel.uiState.collectAsStateWithLifecycle()
    val profileState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val masterState by masterOpsViewModel.uiState.collectAsStateWithLifecycle()
    val modeState by workplaceModeViewModel.uiState.collectAsStateWithLifecycle()
    val enterpriseState by enterpriseViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(uiState.currentUser?.companyId, uiState.preferences.verifiedCompanyId) {
        val scopedCompanyId = uiState.currentUser?.companyId?.ifBlank {
            uiState.preferences.verifiedCompanyId.orEmpty()
        } ?: uiState.preferences.verifiedCompanyId.orEmpty()
        workplaceModeViewModel.setActiveCompanyScope(scopedCompanyId)
    }

    val effectiveSessionKey = remember(
        sessionActivationKey,
        uiState.currentUser?.id,
        uiState.preferences.authToken
    ) {
        sessionActivationKey.ifBlank {
            "${uiState.currentUser?.id.orEmpty()}|${uiState.preferences.authToken.orEmpty()}"
        }
    }

    var activeTab by rememberSaveable { mutableStateOf(LauncherDockTab.PLAIN_HOME) }
    var showStaffMenuSheet by rememberSaveable { mutableStateOf(false) }
    var lastStaffSessionKey by rememberSaveable { mutableStateOf<String?>(null) }
    var showGlobalSearch by rememberSaveable { mutableStateOf(false) }
    var callsSubTabShowLog by rememberSaveable { mutableStateOf(false) }
    var homeScrollRequestKey by remember { mutableStateOf<String?>(null) }
    var homeExternalCameraTrigger by remember { mutableStateOf(0) }
    var showEmergencyUnlockDialog by rememberSaveable { mutableStateOf(false) }
    var showAppLogoutOtpDialog by rememberSaveable { mutableStateOf(false) }
    var showEssentialControlsDialog by rememberSaveable { mutableStateOf(false) }
    var showStaffFeedbackDialog by rememberSaveable { mutableStateOf(false) }
    var showStaffChangePasswordDialog by rememberSaveable { mutableStateOf(false) }
    var showQuickQrScanner by rememberSaveable { mutableStateOf(false) }
    var quickScanType by rememberSaveable { mutableStateOf(QrScanType.CHECK_IN) }
    var autoActivatedSessionKey by rememberSaveable { mutableStateOf<String?>(null) }
    var autoPinActivatedSessionKey by rememberSaveable { mutableStateOf<String?>(null) }

    // Always land on the plain pure-black safe Home screen and clear stale dialogs on EVERY fresh login
    LaunchedEffect(uiState.currentUser?.id, effectiveSessionKey) {
        val uid = uiState.currentUser?.id ?: return@LaunchedEffect
        if (uid.isNotBlank() && lastStaffSessionKey != effectiveSessionKey) {
            lastStaffSessionKey = effectiveSessionKey
            activeTab = LauncherDockTab.PLAIN_HOME
            showStaffMenuSheet = false
            showGlobalSearch = false
            showEmergencyUnlockDialog = false
            showAppLogoutOtpDialog = false
            showEssentialControlsDialog = false
            showStaffFeedbackDialog = false
            showStaffChangePasswordDialog = false
            showQuickQrScanner = false
        }
    }
    val notificationGuardState by StaffNotificationGuard.state.collectAsStateWithLifecycle()
    val companyRequests by viewModel.companyRequests.collectAsStateWithLifecycle()
    val latestAdminUpdate by viewModel.latestAdminUpdate.collectAsStateWithLifecycle()
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val activeFloorScan = remember(hkState.qrScans, uiState.currentUser?.id, uiState.currentUser?.employeeCode, todayKey) {
        val u = uiState.currentUser ?: return@remember null
        hkState.qrScans.firstOrNull {
            it.dateKey == todayKey &&
                it.isAuthorized &&
                it.checkOutAt == null &&
                (it.employeeId == u.id || it.employeeCode.equals(u.employeeCode, ignoreCase = true))
        }
    }

    val homeRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshDpcState()
        if (uiState.currentUser != null && autoPinActivatedSessionKey != effectiveSessionKey) {
            autoPinActivatedSessionKey = effectiveSessionKey
            onRequestLockTask()
        }
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshDpcState()
    }

    val notificationAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val refreshed = StaffNotificationGuard.refreshStatus(context)
        onRefreshDpcState()
        if (refreshed.isNotificationListenerEnabled) {
            StaffNotificationGuard.requestSweep(context)
            viewModel.showStatus("Staff Notification Shield enabled. Unauthorized notifications are now blocked.")
        }
    }

    fun openNotificationShieldSettings() {
        val intent = StaffNotificationGuard.createNotificationListenerSettingsIntent()
        runCatching { notificationAccessLauncher.launch(intent) }
            .onFailure {
                viewModel.showStatus("Open Android Settings -> Notifications -> Notification Access -> Enable KV Workplace.")
            }
    }

    val globalSearchCatalog = remember(
        uiState.currentUser?.role,
        uiState.allowedApps,
        uiState.activeSession?.id,
        modeState.modeConfig.activeMode
    ) {
        StaffGlobalSearchEngine.buildAuthorizedCatalog(
            role = uiState.currentUser?.role,
            allowedApps = uiState.allowedApps,
            hasActiveShift = uiState.activeSession != null,
            canCaptureDutyPhotos = modeState.modeConfig.activeMode != com.example.data.local.WorkplaceMode.FESTIVAL
        )
    }

    fun navigateFromGlobalSearch(target: StaffSearchTarget) {
        showGlobalSearch = false
        when (target) {
            StaffSearchTarget.OpenHomeApps -> {
                activeTab = LauncherDockTab.HOME_APPS
                homeScrollRequestKey = "header"
            }
            StaffSearchTarget.OpenFloorsAndComplaints -> {
                activeTab = LauncherDockTab.FLOORS
            }
            StaffSearchTarget.OpenProfileAndFamily -> {
                activeTab = LauncherDockTab.PROFILE
            }
            StaffSearchTarget.OpenSupervisorCalls -> {
                callsSubTabShowLog = false
                activeTab = LauncherDockTab.SUPERVISORS
            }
            StaffSearchTarget.OpenCallLogs -> {
                callsSubTabShowLog = true
                activeTab = LauncherDockTab.SUPERVISORS
            }
            StaffSearchTarget.OpenShiftAndRoster -> {
                activeTab = LauncherDockTab.SHIFT_LOG
            }
            StaffSearchTarget.OpenQrCheckIn -> {
                quickScanType = QrScanType.CHECK_IN
                showQuickQrScanner = true
            }
            StaffSearchTarget.OpenQrCheckOut -> {
                quickScanType = QrScanType.CHECK_OUT
                showQuickQrScanner = true
            }
            StaffSearchTarget.OpenDutyPhotoCapture -> {
                activeTab = LauncherDockTab.HOME_APPS
                homeScrollRequestKey = "staff_mode_control_card"
                homeExternalCameraTrigger += 1
            }
            StaffSearchTarget.OpenEarlyLogoutRequests -> {
                activeTab = LauncherDockTab.HOME_APPS
                homeScrollRequestKey = "staff_early_logout_requests"
            }
            StaffSearchTarget.OpenEssentialControls -> {
                showEssentialControlsDialog = true
            }
            StaffSearchTarget.OpenFeedbackDialog -> {
                showStaffFeedbackDialog = true
            }
            StaffSearchTarget.OpenChangePassword -> {
                showStaffChangePasswordDialog = true
            }
            StaffSearchTarget.OpenAppLogoutOtp -> {
                showAppLogoutOtpDialog = true
            }
            StaffSearchTarget.OpenNotificationShieldSettings -> {
                if (!notificationGuardState.isNotificationListenerEnabled && !dpcState.isDeviceOwner) {
                    openNotificationShieldSettings()
                } else {
                    activeTab = LauncherDockTab.HOME_APPS
                    homeScrollRequestKey = "staff_notification_shield_card"
                    viewModel.showStatus("Staff Notification Shield is active (${notificationGuardState.blockedNotificationsCount} unauthorized alerts blocked).")
                }
            }
            StaffSearchTarget.TriggerShiftLogin -> {
                activeTab = LauncherDockTab.HOME_APPS
                val u = uiState.currentUser
                if (u != null) masterOpsViewModel.startFloorShift(u) else viewModel.clockIn()
            }
            StaffSearchTarget.TriggerShiftLogout -> {
                onLogoutAndUnlock()
            }
            StaffSearchTarget.TriggerCloudSync -> {
                viewModel.forceCloudSyncNow(pushLocalFirst = true)
                viewModel.showStatus("Syncing latest company updates…")
            }
            is StaffSearchTarget.LaunchApprovedWorkApp -> {
                val app = target.app
                if (!app.isEnabled) {
                    viewModel.showStatus("${app.displayName} is disabled by administrator policy.")
                } else if (app.appKey == WorkAppKey.CAMERA) {
                    activeTab = LauncherDockTab.HOME_APPS
                    homeScrollRequestKey = "staff_mode_control_card"
                    homeExternalCameraTrigger += 1
                    viewModel.logLauncherAppOpened(app)
                } else {
                    onBeforeLaunchApprovedApp()
                    val res = WorkAppLauncher.launchApprovedApp(context, app)
                    if (res.isSuccess) {
                        viewModel.logLauncherAppOpened(app)
                    } else {
                        viewModel.showStatus(res.exceptionOrNull()?.message ?: "Unable to open ${app.displayName}.")
                    }
                }
            }
        }
    }

    LaunchedEffect(uiState.isLoading, uiState.currentUser?.id, effectiveSessionKey) {
        val user = uiState.currentUser ?: return@LaunchedEffect
        if (uiState.isLoading) return@LaunchedEffect
        if (autoActivatedSessionKey == effectiveSessionKey) return@LaunchedEffect
        autoActivatedSessionKey = effectiveSessionKey

        // Ensure WorkHomeAlias is enabled and give PackageManager/RoleManager a brief moment
        // to index the re-enabled HOME alias after a prior logout before requesting ROLE_HOME.
        KioskLauncherController.enableHomeLauncherComponent(context)
        delay(250L)
        onRefreshDpcState()

        val isAlreadyDefaultHome = KioskLauncherController.isDefaultHomeLauncher(context)
        if (!isAlreadyDefaultHome) {
            val intent = KioskLauncherController.createRequestDefaultHomeIntent(context)
            runCatching { homeRoleLauncher.launch(intent) }
                .onFailure {
                    if (autoPinActivatedSessionKey != effectiveSessionKey) {
                        autoPinActivatedSessionKey = effectiveSessionKey
                        onRequestLockTask()
                    }
                }
        } else if (!KioskLauncherController.isLockTaskActive(context) &&
            autoPinActivatedSessionKey != effectiveSessionKey
        ) {
            autoPinActivatedSessionKey = effectiveSessionKey
            onRequestLockTask()
        }
    }

    LaunchedEffect(masterState.deepLinkComplaintId) {
        if (!masterState.deepLinkComplaintId.isNullOrBlank()) {
            activeTab = LauncherDockTab.FLOORS
        }
    }

    LaunchedEffect(uiState.statusBanner) {
        val message = uiState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusBanner()
    }

    LaunchedEffect(latestAdminUpdate?.eventId) {
        val event = latestAdminUpdate ?: return@LaunchedEffect
        snackbarHostState.showSnackbar("Live Update: ${event.title} — ${event.message}")
        viewModel.dismissLatestAdminUpdate()
    }

    LaunchedEffect(hkState.statusBanner) {
        val message = hkState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        housekeepingViewModel.clearBanner()
    }

    LaunchedEffect(profileState.statusBanner, profileState.errorBanner) {
        val message = profileState.errorBanner ?: profileState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        profileViewModel.clearBanners()
    }

    LaunchedEffect(masterState.bannerMessage) {
        val message = masterState.bannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        masterOpsViewModel.clearBanner()
    }

    LaunchedEffect(modeState.statusBanner, modeState.errorBanner) {
        val message = modeState.errorBanner ?: modeState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        workplaceModeViewModel.dismissBanners()
    }

    LaunchedEffect(enterpriseState.statusMessage, enterpriseState.errorMessage) {
        val message = enterpriseState.errorMessage ?: enterpriseState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        enterpriseViewModel.clearBanners()
    }

    LaunchedEffect(enterpriseState.pendingShareIntent) {
        val intent = enterpriseState.pendingShareIntent ?: return@LaunchedEffect
        runCatching { context.startActivity(Intent.createChooser(intent, "Export My Weekly Roster")) }
        enterpriseViewModel.consumeShareIntent()
    }

    fun handleStaffMenuAction(action: StaffMenuAction) {
        showStaffMenuSheet = false
        when (action) {
            StaffMenuAction.OPEN_WORK_APPS -> {
                activeTab = LauncherDockTab.HOME_APPS
                homeScrollRequestKey = "header"
            }
            StaffMenuAction.OPEN_FLOORS_AND_QR -> {
                activeTab = LauncherDockTab.FLOORS
            }
            StaffMenuAction.OPEN_QR_SCANNER -> {
                quickScanType = if (activeFloorScan != null) QrScanType.CHECK_OUT else QrScanType.CHECK_IN
                showQuickQrScanner = true
            }
            StaffMenuAction.OPEN_SUPERVISOR_CALLS -> {
                callsSubTabShowLog = false
                activeTab = LauncherDockTab.SUPERVISORS
            }
            StaffMenuAction.OPEN_SHIFT_AND_ROSTER -> {
                activeTab = LauncherDockTab.SHIFT_LOG
            }
            StaffMenuAction.OPEN_PROFILE -> {
                activeTab = LauncherDockTab.PROFILE
            }
            StaffMenuAction.OPEN_GLOBAL_SEARCH -> {
                showGlobalSearch = true
            }
            StaffMenuAction.CAPTURE_DUTY_PHOTO -> {
                activeTab = LauncherDockTab.HOME_APPS
                homeScrollRequestKey = "staff_mode_control_card"
                homeExternalCameraTrigger += 1
            }
            StaffMenuAction.OPEN_EARLY_LOGOUT_REQUESTS -> {
                activeTab = LauncherDockTab.HOME_APPS
                homeScrollRequestKey = "staff_early_logout_requests"
            }
            StaffMenuAction.OPEN_ESSENTIAL_CONTROLS -> {
                showEssentialControlsDialog = true
            }
            StaffMenuAction.OPEN_FEEDBACK -> {
                showStaffFeedbackDialog = true
            }
            StaffMenuAction.OPEN_CHANGE_PASSWORD -> {
                showStaffChangePasswordDialog = true
            }
            StaffMenuAction.SYNC_UPDATES -> {
                viewModel.forceCloudSyncNow(pushLocalFirst = true)
                viewModel.showStatus("Syncing latest company updates…")
            }
            StaffMenuAction.SHIFT_LOGOUT -> {
                onLogoutAndUnlock()
            }
        }
    }

    val resolvedCompanyName = remember(uiState.currentUser?.companyName, uiState.preferences.verifiedCompanyName) {
        uiState.currentUser?.companyName?.takeIf { it.isNotBlank() }
            ?: uiState.preferences.verifiedCompanyName?.takeIf { it.isNotBlank() }
            ?: "KV Workplace"
    }
    val resolvedStaffName = uiState.currentUser?.fullName.orEmpty()
    val isPlainHome = activeTab == LauncherDockTab.PLAIN_HOME

    // Trap Back button inside the locked launcher; pressing Back from any opened module returns to the safe plain black Home screen
    BackHandler(enabled = !showGlobalSearch && !showStaffMenuSheet) {
        if (activeTab != LauncherDockTab.PLAIN_HOME) {
            activeTab = LauncherDockTab.PLAIN_HOME
        } else {
            viewModel.showStatus("Tap Menu at the bottom center to open options or Shift Logout.")
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = if (isPlainHome) Color.Black else ObsidianDeep,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (!isPlainHome) {
                val moduleTitle = when (activeTab) {
                    LauncherDockTab.HOME_APPS -> "Work Apps & Shift"
                    LauncherDockTab.FLOORS -> "Floors & QR"
                    LauncherDockTab.PROFILE -> "My Profile"
                    LauncherDockTab.SUPERVISORS -> "Supervisor Calls"
                    LauncherDockTab.SHIFT_LOG -> "Shift & Roster"
                    LauncherDockTab.PLAIN_HOME -> ""
                }
                StaffModuleTopBar(
                    moduleTitle = moduleTitle,
                    onBackToPlainHome = { activeTab = LauncherDockTab.PLAIN_HOME },
                    onOpenSearch = { showGlobalSearch = true },
                    onOpenMenu = { showStaffMenuSheet = true }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isPlainHome) Modifier else Modifier.padding(innerPadding))
        ) {
            val callingPriorityPlan = remember(
                uiState.currentUser,
                uiState.allEmployees,
                uiState.supervisors,
                masterState.dailyShiftRosters,
                masterState.supervisorShiftReports
            ) {
                uiState.currentUser?.let { staff ->
                    masterOpsViewModel.repository.portalManager.resolveShiftWiseCallingPriority(
                        staff = staff,
                        allEmployees = uiState.allEmployees,
                        supervisorDeployments = uiState.supervisors,
                        dailyRosters = masterState.dailyShiftRosters,
                        supervisorShiftReports = masterState.supervisorShiftReports
                    )
                }
            }
            val todayRosterDate = remember(uiState.nowMillis) {
                java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(uiState.nowMillis))
            }
            val supervisorShiftBoard = remember(
                uiState.currentUser,
                masterState.supervisorShiftReports,
                todayRosterDate
            ) {
                uiState.currentUser?.let { staff ->
                    masterOpsViewModel.repository.buildStaffSupervisorBoard(
                        companyId = staff.companyId,
                        rosterDate = todayRosterDate,
                        reports = masterState.supervisorShiftReports
                    )
                }
            }

            when (activeTab) {
                LauncherDockTab.PLAIN_HOME -> {
                    StaffPlainBlackHomeScreen(
                        companyName = resolvedCompanyName,
                        staffName = resolvedStaffName,
                        onOpenMenu = { showStaffMenuSheet = true }
                    )
                }

                LauncherDockTab.HOME_APPS -> {
                    val assignedSupervisor = remember(
                        uiState.currentUser,
                        uiState.allEmployees,
                        uiState.supervisors,
                        masterState.dailyShiftRosters
                    ) {
                        uiState.currentUser?.let { staff ->
                            masterOpsViewModel.repository.portalManager.resolveAssignedSupervisor(
                                staff = staff,
                                allEmployees = uiState.allEmployees,
                                supervisorDeployments = uiState.supervisors,
                                dailyRosters = masterState.dailyShiftRosters
                            )
                        }
                    }
                    WorkLauncherScreen(
                        uiState = uiState,
                        masterState = masterState,
                        modeConfig = modeState.modeConfig,
                        dpcState = dpcState,
                        notificationGuardState = notificationGuardState,
                        onOpenNotificationShieldSettings = ::openNotificationShieldSettings,
                        scrollToKeyRequest = homeScrollRequestKey,
                        onConsumeScrollToKey = { homeScrollRequestKey = null },
                        externalCameraTrigger = homeExternalCameraTrigger,
                        activeFloorScan = activeFloorScan,
                        assignedSupervisor = assignedSupervisor,
                        callingPriorityPlan = callingPriorityPlan,
                        onOpenFloorQrScanner = { scanType ->
                            quickScanType = scanType
                            showQuickQrScanner = true
                        },
                        onOpenFloorsTab = { activeTab = LauncherDockTab.FLOORS },
                        onSubmitDutyPhoto = { uri, siteName, building, floorName, workArea, category, notes ->
                            uiState.currentUser?.let { staff ->
                                workplaceModeViewModel.captureOfficialDutyPhoto(
                                    employee = staff,
                                    sourceUri = uri,
                                    siteName = siteName,
                                    building = building,
                                    floorName = floorName,
                                    workArea = workArea,
                                    activityCategory = category,
                                    notes = notes
                                )
                            }
                        },
                        onRequestDefaultHome = {
                            val intent = KioskLauncherController.createRequestDefaultHomeIntent(context)
                            runCatching { homeRoleLauncher.launch(intent) }
                                .onFailure { viewModel.showStatus("Open Android Settings -> Default Apps -> Home App -> KV Workplace.") }
                        },
                        onRequestPinScreen = onRequestLockTask,
                        onRequestDeviceAdmin = {
                            val intent = KvDevicePolicyController.createActivateDeviceAdminIntent(context)
                            runCatching { deviceAdminLauncher.launch(intent) }
                                .onFailure { viewModel.showStatus("Unable to open Device Admin enrollment.") }
                        },
                        onBeforeLaunchApprovedApp = onBeforeLaunchApprovedApp,
                        onClockIn = {
                            val u = uiState.currentUser
                            if (u != null) masterOpsViewModel.startFloorShift(u) else viewModel.clockIn()
                        },
                        onToggleBreak = viewModel::toggleBreak,
                        onShiftLogout = onLogoutAndUnlock,
                        onOpenAppLogoutOtp = { showAppLogoutOtpDialog = true },
                        onOpenEmergencyUnlock = { showEmergencyUnlockDialog = true },
                        onOpenEssentialControls = { showEssentialControlsDialog = true },
                        dutyPolicy = modeState.dutyPolicy,
                        onOpenFeedbackDialog = { showStaffFeedbackDialog = true },
                        onDismissOptionalUpdate = masterOpsViewModel::dismissOptionalUpdate,
                        onAppLaunched = viewModel::logLauncherAppOpened,
                        onSupervisorCalled = viewModel::logSupervisorCall,
                        onRetryCloudSync = { viewModel.forceCloudSyncNow(pushLocalFirst = true) },
                        companyRequests = companyRequests,
                        onSubmitOperationalRequest = viewModel::submitStaffOperationalRequest,
                        onReplyOrCancelOperationalRequest = viewModel::cancelOrReplyOwnOperationalRequest,
                        onShowMessage = viewModel::showStatus
                    )
                }

                LauncherDockTab.FLOORS -> {
                    uiState.currentUser?.let { staff ->
                        val authorizedComplaints = remember(hkState.complaints, staff.id, uiState.activeSession) {
                            masterOpsViewModel.repository.getAuthorizedComplaints(
                                user = staff,
                                allComplaints = hkState.complaints,
                                activeShift = uiState.activeSession
                            )
                        }
                        EmployeeHousekeepingTab(
                            employee = staff,
                            activeShift = uiState.activeSession,
                            hkState = hkState,
                            authorizedComplaints = authorizedComplaints,
                            complaintHistory = masterState.complaintHistory,
                            highlightedComplaintId = masterState.deepLinkComplaintId,
                            nowMillis = uiState.nowMillis,
                            onScanQr = { rawPayload, scanType ->
                                housekeepingViewModel.scanLocationQr(
                                    employee = staff,
                                    rawPayload = rawPayload,
                                    scanType = scanType
                                )
                            },
                            onClaimWorkInProgress = { cId ->
                                masterOpsViewModel.claimComplaintAtomically(staff, cId)
                            },
                            onCompleteWithPhoto = { cId, photoPath, remarks ->
                                masterOpsViewModel.completeComplaintWithMandatoryPhoto(staff, cId, photoPath, remarks)
                            },
                            onDismissWarning = housekeepingViewModel::clearWarning,
                            onShowMessage = viewModel::showStatus
                        )
                    }
                }

                LauncherDockTab.PROFILE -> {
                    uiState.currentUser?.let { staff ->
                        EmployeeProfileScreen(
                            employee = staff,
                            profileState = profileState,
                            onSaveFamilyContact = { existingId, name, rel, phone, altPhone, address, addName, addPhone, onSaved ->
                                profileViewModel.saveFamilyContact(
                                    requester = staff,
                                    targetEmployeeId = staff.id,
                                    existingId = existingId,
                                    memberName = name,
                                    relationship = rel,
                                    emergencyPhone = phone,
                                    alternativePhone = altPhone,
                                    residentialAddress = address,
                                    additionalContactName = addName,
                                    additionalContactPhone = addPhone,
                                    onSaved = onSaved
                                )
                            },
                            onDeleteFamilyContact = { contact ->
                                profileViewModel.deleteFamilyContact(staff, staff.id, contact)
                            }
                        )
                    }
                }

                LauncherDockTab.SUPERVISORS -> PostLoginSupervisorsPage(
                    uiState = uiState,
                    callingPriorityPlan = callingPriorityPlan,
                    supervisorShiftBoard = supervisorShiftBoard,
                    showCallTelemetry = callsSubTabShowLog,
                    onChangeShowCallTelemetry = { callsSubTabShowLog = it },
                    onBeforeLaunchApprovedApp = onBeforeLaunchApprovedApp,
                    onSupervisorCalled = viewModel::logSupervisorCall,
                    onShowMessage = viewModel::showStatus,
                    onOpenFeedbackDialog = { showStaffFeedbackDialog = true },
                    onToggleTelephonyMonitor = viewModel::toggleNativeTelephonyMonitor,
                    onPermissionResult = viewModel::refreshPhoneStatePermission,
                    onUpdateDialerMeta = viewModel::updateDialerMeta,
                    onStartWorkCallTimer = viewModel::startWorkCallSessionTimer,
                    onFinishWorkCallTimer = viewModel::finishWorkCallSessionTimer
                )

                LauncherDockTab.SHIFT_LOG -> Column(modifier = Modifier.fillMaxSize()) {
                    val staff = uiState.currentUser
                    if (staff != null) {
                        val myWeeklyEntries = remember(enterpriseState.weeklyRosterEntries, staff.id, staff.employeeCode) {
                            enterpriseState.weeklyRosterEntries.filter {
                                it.employeeId == staff.id || it.employeeCode.equals(staff.employeeCode, ignoreCase = true)
                            }
                        }
                        Surface(
                            color = ObsidianSurface,
                            border = BorderStroke(1.dp, ObsidianBorder),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("My Weekly Office Duty Roster", style = MaterialTheme.typography.titleSmall, color = IceText, fontWeight = FontWeight.Bold)
                                    TextButton(
                                        onClick = { showStaffChangePasswordDialog = true },
                                        modifier = Modifier.testTag("staff_change_password_btn")
                                    ) {
                                        Text("Change Password", color = CobaltBright)
                                    }
                                }
                                val latest = myWeeklyEntries.firstOrNull()
                                if (latest == null) {
                                    Text("No weekly office shift roster published for you yet.", style = MaterialTheme.typography.bodySmall, color = IceMuted)
                                } else {
                                    Text(
                                        text = "Week ${latest.weekStartDate}: Mon ${latest.monShift.ifBlank { "-" }} • Tue ${latest.tueShift.ifBlank { "-" }} • Wed ${latest.wedShift.ifBlank { "-" }} • Thu ${latest.thuShift.ifBlank { "-" }} • Fri ${latest.friShift.ifBlank { "-" }} • Sat ${latest.satShift.ifBlank { "-" }} • Sun ${latest.sunShift.ifBlank { "-" }}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = CobaltBright
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            enterpriseViewModel.exportWeeklyRosterXlsx(
                                                weekStartIso = latest.weekStartDate,
                                                scopeTitle = "${staff.employeeCode} ${staff.fullName} Personal Roster",
                                                entries = listOf(latest),
                                                filePrefix = "My_Weekly_Roster_${staff.employeeCode}"
                                            )
                                        },
                                        modifier = Modifier.testTag("staff_export_own_roster_btn")
                                    ) {
                                        Text("Export My Weekly Roster (.xlsx)", color = IceText)
                                    }
                                }
                            }
                        }
                    }
                    EmployeeShiftScreen(
                        uiState = uiState,
                        onClockIn = { viewModel.clockIn() },
                        onToggleBreak = viewModel::toggleBreak,
                        onClockOut = onLogoutAndUnlock,
                        onSyncNow = viewModel::syncNow,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showStaffMenuSheet) {
        StaffPortalMenuBottomSheet(
            companyName = resolvedCompanyName,
            staffName = resolvedStaffName,
            employeeCode = uiState.currentUser?.employeeCode.orEmpty(),
            canCaptureDutyPhotos = modeState.modeConfig.activeMode != com.example.data.local.WorkplaceMode.FESTIVAL,
            hasActiveShift = uiState.activeSession != null,
            onSelectAction = ::handleStaffMenuAction,
            onDismiss = { showStaffMenuSheet = false }
        )
    }

    if (showGlobalSearch) {
        StaffGlobalSearchOverlay(
            catalog = globalSearchCatalog,
            onSelectItem = { selected -> navigateFromGlobalSearch(selected.target) },
            onDismiss = { showGlobalSearch = false }
        )
    }
    }

    if (showStaffChangePasswordDialog) {
        uiState.currentUser?.let { staff ->
            ChangePasswordDialog(
                employee = staff,
                isBusy = enterpriseState.isBusy,
                errorMessage = enterpriseState.errorMessage,
                onConfirm = { curr, newP, confP ->
                    enterpriseViewModel.changeOwnPassword(staff, curr, newP, confP) {
                        showStaffChangePasswordDialog = false
                    }
                },
                onDismiss = { showStaffChangePasswordDialog = false }
            )
        }
    }

    if (showEmergencyUnlockDialog) {
        EmergencyAdminUnlockDialog(
            onDismiss = { showEmergencyUnlockDialog = false },
            onSubmit = { adminId, adminPassword, onError ->
                onEmergencyAdminUnlock(adminId, adminPassword) { err ->
                    onError(err)
                }
            }
        )
    }

    if (showAppLogoutOtpDialog) {
        uiState.currentUser?.let { currentStaff ->
            TwoStepAppLogoutDialog(
                user = currentStaff,
                otpStatusMessage = masterState.otpStatusMessage,
                isBusy = masterState.isBusy,
                onRequestOtp = { phone -> masterOpsViewModel.requestAppLogoutOtp(currentStaff, phone) },
                onVerifyAndLogout = { phone, otp ->
                    masterOpsViewModel.verifyAppLogoutOtp(currentStaff, phone, otp) {
                        showAppLogoutOtpDialog = false
                        onAppLogoutPreservingShift()
                    }
                },
                onDismiss = {
                    showAppLogoutOtpDialog = false
                    masterOpsViewModel.clearOtpPreview()
                }
            )
        }
    }

    if (showStaffFeedbackDialog) {
        uiState.currentUser?.let { currentStaff ->
            SubmitFeedbackDialog(
                isBusy = masterState.isBusy,
                onDismiss = { showStaffFeedbackDialog = false },
                onSubmit = { category, priority, title, description ->
                    masterOpsViewModel.submitFeedbackRequest(
                        actor = currentStaff,
                        category = category,
                        priority = priority,
                        title = title,
                        description = description,
                        onSubmitted = { showStaffFeedbackDialog = false }
                    )
                }
            )
        }
    }

    if (showQuickQrScanner) {
        uiState.currentUser?.let { currentStaff ->
            QrScannerDialog(
                initialScanType = quickScanType,
                onDismiss = { showQuickQrScanner = false },
                onQrScanned = { rawPayload, scanType ->
                    showQuickQrScanner = false
                    housekeepingViewModel.scanLocationQr(
                        employee = currentStaff,
                        rawPayload = rawPayload,
                        scanType = scanType
                    )
                }
            )
        }
    }

    if (activeTab != LauncherDockTab.FLOORS && !hkState.warningDialogMessage.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = housekeepingViewModel::clearWarning,
            icon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = CrimsonAlert) },
            title = { Text("Unassigned Floor QR Warning") },
            text = { Text(hkState.warningDialogMessage ?: "") },
            confirmButton = {
                TextButton(onClick = housekeepingViewModel::clearWarning) {
                    Text("Understood")
                }
            }
        )
    }

    if (showEssentialControlsDialog) {
        EssentialControlsDialog(
            policy = modeState.dutyPolicy,
            dpcState = dpcState,
            onFeedback = viewModel::showStatus,
            onDismiss = { showEssentialControlsDialog = false }
        )
    }
}

@Composable
private fun LauncherDockItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    accentColor: Color = CobaltBright,
    onClick: () -> Unit
) {
    val tint = when {
        accentColor != CobaltBright -> accentColor
        selected -> CobaltBright
        else -> IceMuted
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

/**
 * Isolated leaf composable for the live clock & shift timer.
 * Ticks strictly inside this small node so the parent WorkLauncherScreen, app grid,
 * and cards NEVER recompose every second (zero UI flickering).
 */
@Composable
private fun LiveClockAndShiftHeader(
    active: AttendanceSessionEntity?
) {
    var liveMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(active?.id, active?.status) {
        while (true) {
            liveMillis = System.currentTimeMillis()
            delay(if (active != null && active.status != ShiftStatus.ON_BREAK) 1000L else 15_000L)
        }
    }

    val dateFormatter = remember { SimpleDateFormat("EEEE, dd MMM", Locale.US) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.US) }

    val dateLabel = remember(liveMillis / 60_000L) { dateFormatter.format(Date(liveMillis)) }
    val bigClock = remember(liveMillis / 10_000L) { timeFormatter.format(Date(liveMillis)) }

    val elapsedSeconds = if (active != null) {
        val rawSec = ((liveMillis - active.clockInAt) / 1000L).coerceAtLeast(0L)
        val breakSec = active.breakMinutes * 60L +
            if (active.status == ShiftStatus.ON_BREAK && active.breakStartedAt != null) {
                ((liveMillis - active.breakStartedAt) / 1000L).coerceAtLeast(0L)
            } else 0L
        (rawSec - breakSec).coerceAtLeast(0L)
    } else 0L

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Column {
            Text(
                text = bigClock,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = IceText
            )
            Text(
                text = dateLabel.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = CobaltBright
            )
        }

        if (active != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (active.status == ShiftStatus.ON_BREAK) "ON BREAK" else "ON SHIFT",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active.status == ShiftStatus.ON_BREAK) AmberShift else Color(0xFF34D399)
                )
                Text(
                    text = TelemetryFormatters.formatDurationHms(elapsedSeconds),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = JetBrainsMonoFontFamily
                    ),
                    color = IceText
                )
            }
        }
    }
}

@Composable
fun WorkLauncherScreen(
    uiState: OfficeOsUiState,
    masterState: MasterOpsUiState = MasterOpsUiState(),
    modeConfig: WorkplaceModeConfigEntity = WorkplaceModeConfigEntity(),
    dpcState: DpcPolicyState,
    notificationGuardState: StaffNotificationGuardState = StaffNotificationGuardState(),
    onOpenNotificationShieldSettings: () -> Unit = {},
    scrollToKeyRequest: String? = null,
    onConsumeScrollToKey: () -> Unit = {},
    externalCameraTrigger: Int = 0,
    activeFloorScan: QrScanLogEntity? = null,
    assignedSupervisor: AssignedSupervisorContact? = null,
    callingPriorityPlan: ShiftCallingPriorityPlan? = null,
    onOpenFloorQrScanner: (scanType: String) -> Unit = {},
    onOpenFloorsTab: () -> Unit = {},
    onSubmitDutyPhoto: (
        sourceUri: Uri,
        siteName: String,
        building: String,
        floorName: String,
        workArea: String,
        category: String,
        notes: String
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onRequestDefaultHome: () -> Unit,
    onRequestPinScreen: () -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onBeforeLaunchApprovedApp: () -> Unit,
    onClockIn: () -> Unit,
    onToggleBreak: () -> Unit,
    onShiftLogout: () -> Unit,
    onOpenAppLogoutOtp: () -> Unit = {},
    onOpenEmergencyUnlock: () -> Unit,
    onOpenEssentialControls: () -> Unit = {},
    dutyPolicy: com.example.data.local.DutyRestrictionPolicyEntity = com.example.data.local.DutyRestrictionPolicyEntity(),
    onOpenFeedbackDialog: () -> Unit = {},
    onDismissOptionalUpdate: (String) -> Unit = {},
    onAppLaunched: (AllowedAppEntity) -> Unit,
    onSupervisorCalled: (SupervisorDeploymentEntity) -> Unit,
    onRetryCloudSync: () -> Unit = {},
    companyRequests: List<com.example.data.remote.SyncedStaffRequestRecord> = emptyList(),
    onSubmitOperationalRequest: (String, String, String) -> Unit = { _, _, _ -> },
    onReplyOrCancelOperationalRequest: (String, String, String) -> Unit = { _, _, _ -> },
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val user = uiState.currentUser ?: return
    val active = uiState.activeSession
    var openCameraTrigger by remember { mutableStateOf(0) }
    val listState = rememberLazyListState()

    LaunchedEffect(externalCameraTrigger) {
        if (externalCameraTrigger > 0) {
            openCameraTrigger += 1
        }
    }

    LaunchedEffect(scrollToKeyRequest) {
        val key = scrollToKeyRequest ?: return@LaunchedEffect
        val targetIndex = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.index
        if (targetIndex != null) {
            listState.animateScrollToItem(targetIndex)
        } else {
            val fallbackIndex = when (key) {
                "header" -> 0
                "staff_notification_shield_card" -> 2
                "staff_mode_control_card" -> 5
                "staff_early_logout_requests" -> 10
                else -> 0
            }
            runCatching { listState.animateScrollToItem(fallbackIndex) }
        }
        onConsumeScrollToKey()
    }

    val enabledApps = remember(uiState.allowedApps) {
        uiState.allowedApps.filter { it.isEnabled }
    }
    val activeSupervisors = remember(uiState.supervisors) {
        uiState.supervisors.filter { it.isActive }
    }

    var pendingSupervisor by remember { mutableStateOf<SupervisorDeploymentEntity?>(null) }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val target = pendingSupervisor
        pendingSupervisor = null
        if (target != null) {
            onBeforeLaunchApprovedApp()
            val res = WorkAppLauncher.callSupervisorDirectly(context, target.phoneNumber)
            onSupervisorCalled(target)
            onShowMessage(
                res.fold(
                    onSuccess = { "Connecting to ${target.fullName}..." },
                    onFailure = { it.message ?: "Call failed." }
                )
            )
        }
    }

    fun callSupervisor(supervisor: SupervisorDeploymentEntity) {
        if (WorkAppLauncher.hasDirectCallPermission(context)) {
            onBeforeLaunchApprovedApp()
            val res = WorkAppLauncher.callSupervisorDirectly(context, supervisor.phoneNumber)
            onSupervisorCalled(supervisor)
            onShowMessage(
                res.fold(
                    onSuccess = { "Calling ${supervisor.fullName} directly..." },
                    onFailure = { it.message ?: "Call failed." }
                )
            )
        } else {
            pendingSupervisor = supervisor
            callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianDeep),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Minimal KV Identity + DPC Lock Badge + Quick Logout
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.kv_workplace_logo),
                        contentDescription = "KV Workplace Emblem",
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Column {
                        Text(
                            text = "KV WORKPLACE",
                            style = MaterialTheme.typography.titleMedium,
                            color = IceText
                        )
                        Text(
                            text = "${user.employeeCode} • ${user.fullName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = IceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    SyncStatusIconBadge(
                        syncStatus = uiState.cloudSyncStatus,
                        onRetryClick = onRetryCloudSync,
                        onStatusHint = onShowMessage,
                        darkSurface = true
                    )
                    StatusPill(
                        label = when {
                            dpcState.hasFullKioskAuthority -> "DPC LOCKED"
                            dpcState.isDefaultHomeLauncher -> "HOME ACTIVE"
                            dpcState.isLockTaskActive -> "PINNED"
                            else -> "BYOD WORK"
                        },
                        containerColor = Color(0xFF064E3B),
                        contentColor = Color(0xFF34D399),
                        leadingDot = true
                    )
                    IconButton(
                        onClick = onShiftLogout,
                        modifier = Modifier.testTag("top_shift_logout_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                            contentDescription = "Shift Logout",
                            tint = Color(0xFFF87171)
                        )
                    }
                }
            }
        }

        if (!uiState.cloudSyncStatus.isConnected) {
            item(key = "connect_own_google_sync_banner") {
                ConnectOwnGoogleSyncBanner(
                    syncStatus = uiState.cloudSyncStatus,
                    message = "Live Admin updates paused • Connect with your own Google account (Admin email not needed)",
                    onConnected = onRetryCloudSync,
                    onError = onShowMessage,
                    darkSurface = true
                )
            }
        }

        // Dynamic In-App Update Notification (renders NOTHING when no newer update is published)
        if (masterState.appUpdateEvaluation.shouldShowBanner(masterState.dismissedOptionalVersion)) {
            item(key = "app_update_banner") {
                AppUpdateNotificationHost(
                    evaluation = masterState.appUpdateEvaluation,
                    dismissedOptionalVersion = masterState.dismissedOptionalVersion,
                    darkLauncherStyle = true,
                    onDismissOptionalVersion = onDismissOptionalUpdate,
                    onShowMessage = onShowMessage
                )
            }
        }

        // Big Tabular Clock (isolated leaf ticker) + Active Shift Control Strip
        item(key = "clock_shift_card") {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    LiveClockAndShiftHeader(active = active)

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (active == null) {
                            Button(
                                onClick = onClockIn,
                                enabled = !uiState.isBusy,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("launcher_clock_in_button")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Shift Login")
                            }
                        } else {
                            OutlinedButton(
                                onClick = {},
                                enabled = false,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    disabledContentColor = Color(0xFF34D399)
                                ),
                                border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("launcher_logged_in_badge")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Shift Login Active")
                            }
                        }
                        val nowElapsed = android.os.SystemClock.elapsedRealtime()
                        val restrictionsActive = dutyPolicy.shouldEnforceRestrictions(
                            activeWorkplaceMode = modeConfig.activeMode,
                            emergencyUnlocked = active?.emergencyUnlocked == true
                        )
                        val lockRemainingMs = active?.remainingShiftLockMillis(
                            serverNowMillis = uiState.nowMillis,
                            currentElapsedRealtimeMs = nowElapsed,
                            blockClockTampering = dutyPolicy.blockClockTampering
                        ) ?: 0L
                        val canShiftOut = active?.canNormalShiftLogout(
                            serverNowMillis = uiState.nowMillis,
                            currentElapsedRealtimeMs = nowElapsed,
                            blockClockTampering = dutyPolicy.blockClockTampering
                        ) ?: true
                        Button(
                            onClick = onShiftLogout,
                            enabled = !uiState.isBusy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (canShiftOut) CrimsonAlert else ObsidianElevated
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("launcher_shift_logout_button")
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (canShiftOut) {
                                    "Shift Logout"
                                } else {
                                    "Locked ${lockRemainingMs / 3_600_000L}h ${(lockRemainingMs % 3_600_000L) / 60_000L}m"
                                },
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onOpenEssentialControls,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("launcher_essential_controls_button")
                        ) {
                            Text("Essential Controls", color = CobaltBright, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                        if (active != null) {
                            val otpBlockedByDutyLock = dutyPolicy.shouldEnforceRestrictions(
                                activeWorkplaceMode = modeConfig.activeMode,
                                emergencyUnlocked = active.emergencyUnlocked
                            ) && !active.canNormalShiftLogout(
                                serverNowMillis = uiState.nowMillis,
                                currentElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                                blockClockTampering = dutyPolicy.blockClockTampering
                            )
                            TextButton(
                                onClick = {
                                    if (otpBlockedByDutyLock) {
                                        onShowMessage("Duty Mode lock active. Use Admin Emergency Unlock before shift end.")
                                    } else {
                                        onOpenAppLogoutOtp()
                                    }
                                },
                                modifier = Modifier.testTag("launcher_app_logout_otp_button")
                            ) {
                                Text(
                                    text = if (otpBlockedByDutyLock) "OTP Locked" else "App Logout (OTP)",
                                    color = if (otpBlockedByDutyLock) IceMuted else CobaltBright,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    if (active != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Floor: ${active.assignedFloorName} • Active Shift Monitoring Enabled",
                            style = MaterialTheme.typography.labelSmall,
                            color = IceMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Staff Mode OS-Level Notification Blocking & App Access Restriction Shield Card
        item(key = "staff_notification_shield_card") {
            val restrictionsActive = dutyPolicy.shouldEnforceRestrictions(
                activeWorkplaceMode = modeConfig.activeMode,
                emergencyUnlocked = active?.emergencyUnlocked == true
            )
            val shieldProtected = dpcState.isDeviceOwner || notificationGuardState.isActiveProtectionOperational
            val borderColor = when {
                !restrictionsActive -> ObsidianBorder
                shieldProtected -> EmeraldLive.copy(alpha = 0.55f)
                else -> AmberShift.copy(alpha = 0.7f)
            }
            val statusLabel = when {
                !restrictionsActive -> "PAUSED"
                dpcState.isDeviceOwner -> "OS SHADE LOCKED"
                notificationGuardState.isActiveProtectionOperational -> "SHIELD ACTIVE"
                else -> "ENABLE SHIELD"
            }
            val badgeBg = when {
                !restrictionsActive -> ObsidianElevated
                shieldProtected -> Color(0xFF064E3B)
                else -> Color(0xFF451A03)
            }
            val badgeFg = when {
                !restrictionsActive -> IceMuted
                shieldProtected -> Color(0xFF34D399)
                else -> AmberShift
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("staff_notification_shield_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (shieldProtected) Icons.Outlined.Security else Icons.Outlined.NotificationsOff,
                                contentDescription = "Staff Notification Shield",
                                tint = badgeFg,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "STAFF NOTIFICATION & APP SHIELD",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeFg
                            )
                        }
                        StatusPill(
                            label = statusLabel,
                            containerColor = badgeBg,
                            contentColor = badgeFg,
                            leadingDot = restrictionsActive && shieldProtected
                        )
                    }

                    Text(
                        text = when {
                            !restrictionsActive ->
                                "Notification restrictions are temporarily paused per Admin policy (Festival Mode or Emergency Unlock). Incoming calls ring normally."
                            dpcState.isDeviceOwner ->
                                "Android Enterprise Device Owner is blocking the notification panel, lock-screen notifications, floating bubbles, quick replies, and unauthorized social apps (WhatsApp, Instagram, Facebook, etc.) during Staff Mode. Do Not Disturb is NOT activated — incoming supervisor and manager calls ring and vibrate normally."
                            notificationGuardState.isActiveProtectionOperational ->
                                "Staff Notification Shield is blocking notifications, inline replies, and tap-to-open escapes from WhatsApp, Instagram, Facebook, and unauthorized apps (${notificationGuardState.blockedNotificationsCount} blocked this shift). Do Not Disturb is NOT activated — incoming phone calls ring and vibrate normally."
                            else ->
                                "Enable Notification Access for KV Workplace to block WhatsApp, Instagram, Facebook, and unauthorized app notifications, quick replies, and notification-panel escapes during Staff Mode (without enabling Do Not Disturb — incoming calls always ring normally)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = IceText
                    )

                    if (restrictionsActive && !dpcState.isDeviceOwner && !notificationGuardState.isNotificationListenerEnabled) {
                        Button(
                            onClick = onOpenNotificationShieldSettings,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AmberShift),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("enable_notification_shield_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsOff,
                                contentDescription = null,
                                tint = ObsidianDeep,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Enable Staff Notification Shield",
                                color = ObsidianDeep,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Quick Floor Deployment QR Check-In / Check-Out Card directly on Staff Home
        item(key = "home_floor_qr_card") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (activeFloorScan != null) EmeraldLive.copy(alpha = 0.6f) else CobaltBright.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_floor_qr_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "FLOOR DEPLOYMENT QR",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (activeFloorScan != null) Color(0xFF34D399) else CobaltBright
                            )
                            Text(
                                text = if (activeFloorScan != null) {
                                    "${activeFloorScan.floorName} • ${activeFloorScan.areaName}"
                                } else {
                                    "Scan Floor Deployment QR"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = IceText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (activeFloorScan != null) {
                                    "${activeFloorScan.qrCode} • Checked in at ${TelemetryFormatters.formatShortTime(activeFloorScan.scannedAt)}"
                                } else {
                                    "Scan the wall-mounted QR code placed on your assigned floor"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (activeFloorScan != null) Color(0xFF34D399) else IceMuted
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPill(
                            label = if (activeFloorScan != null) "ON FLOOR" else "SCAN QR",
                            containerColor = if (activeFloorScan != null) Color(0xFF064E3B) else ObsidianElevated,
                            contentColor = if (activeFloorScan != null) Color(0xFF34D399) else CobaltBright,
                            leadingDot = activeFloorScan != null
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onOpenFloorQrScanner(QrScanType.CHECK_IN) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_scan_floor_qr_button")
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan Floor QR")
                        }
                        OutlinedButton(
                            onClick = {
                                if (activeFloorScan != null) {
                                    onOpenFloorQrScanner(QrScanType.CHECK_OUT)
                                } else {
                                    onOpenFloorsTab()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("home_floor_qr_secondary_button")
                        ) {
                            Text(if (activeFloorScan != null) "Check-Out" else "My Floors")
                        }
                    }
                }
            }
        }

        // Privacy-Preserving Shift Movement Monitoring Transparency & Limitation Card
        item(key = "staff_movement_monitoring_card") {
            val settings = masterState.movementSettings
            val sensor = masterState.movementSensor
            val isOnActiveShift = active != null && active.status == ShiftStatus.ACTIVE
            val isExcludedByPolicy = !settings.isEnabled ||
                (active != null && settings.isFloorDisabled(active.assignedFloorName)) ||
                settings.isStaffDisabled(user.employeeCode)

            val statusLabel: String
            val badgeBg: Color
            val badgeFg: Color
            val statusSummary: String
            when {
                !isOnActiveShift -> {
                    statusLabel = "PAUSED"
                    badgeBg = ObsidianElevated
                    badgeFg = IceMuted
                    statusSummary = "Off shift — monitoring activates only during your active shift."
                }
                isExcludedByPolicy -> {
                    statusLabel = "PAUSED"
                    badgeBg = ObsidianElevated
                    badgeFg = IceMuted
                    statusSummary = "Monitoring is currently paused by Admin policy for your floor or profile."
                }
                sensor.dataAvailability == MovementDataAvailability.BATTERY_RESTRICTED -> {
                    statusLabel = "PAUSED"
                    badgeBg = Color(0xFF451A03)
                    badgeFg = AmberShift
                    statusSummary = "Device power management is temporarily limiting motion sensing. No false inactivity alert will be sent."
                }
                sensor.dataAvailability == MovementDataAvailability.UNAVAILABLE -> {
                    statusLabel = "UNKNOWN"
                    badgeBg = Color(0xFF451A03)
                    badgeFg = AmberShift
                    statusSummary = "Reliable motion data is unavailable on this device. Status is marked UNKNOWN and no false alert will be generated."
                }
                else -> {
                    statusLabel = "MONITORING"
                    badgeBg = Color(0xFF064E3B)
                    badgeFg = Color(0xFF34D399)
                    statusSummary = "Last movement: ${TelemetryFormatters.formatShortTime(sensor.lastMovementAt)} • ${settings.inactivityThresholdMinutes}-min inactivity alert (${settings.monitoringStartHour}:00–${settings.monitoringEndHour}:00)"
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ObsidianSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = when (statusLabel) {
                        "MONITORING" -> EmeraldLive.copy(alpha = 0.45f)
                        "PAUSED", "UNKNOWN" -> AmberShift.copy(alpha = 0.6f)
                        else -> ObsidianBorder
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("staff_movement_monitoring_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DirectionsWalk,
                                contentDescription = "Movement Monitoring",
                                tint = badgeFg,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "STAFF MOVEMENT MONITORING",
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeFg
                            )
                        }
                        StatusPill(
                            label = statusLabel,
                            containerColor = badgeBg,
                            contentColor = badgeFg,
                            leadingDot = statusLabel == "MONITORING"
                        )
                    }

                    Text(
                        text = statusSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = IceText
                    )

                    Text(
                        text = "Privacy Notice: Active only during your shift and working hours using privacy-preserving device motion (no continuous GPS history). Alerts notify your supervisor to check in and never automatically end your shift.",
                        style = MaterialTheme.typography.labelSmall,
                        color = IceMuted
                    )
                }
            }
        }

        // Admin-Locked Duty Mode vs Festival Mode Camera Control Card
        item(key = "staff_mode_control_card") {
            StaffModeControlCard(
                employee = user,
                modeConfig = modeConfig,
                onSubmitDutyPhoto = onSubmitDutyPhoto,
                onMessage = onShowMessage,
                openCameraTrigger = openCameraTrigger
            )
        }

        // Staff App — Shift-Wise Calling Priority Card
        // 1st Preference: Current Shift Mobile -> 2nd Preference: On-Duty Ladies/Gents Supervisor (gender & shift matched)
        if (callingPriorityPlan != null && callingPriorityPlan.contacts.isNotEmpty()) {
            item(key = "shift_wise_calling_priority_card") {
                ShiftWiseCallingPriorityCard(
                    plan = callingPriorityPlan,
                    onCallContact = { item ->
                        onBeforeLaunchApprovedApp()
                        val res = WorkAppLauncher.openPhoneDialer(
                            context = context,
                            phoneNumber = item.phoneNumber,
                            contactLabel = item.fullName
                        )
                        onShowMessage(
                            res.fold(
                                onSuccess = { "Opening dialer for ${item.fullName} (${item.phoneNumber})..." },
                                onFailure = { it.message ?: "Unable to open phone dialer." }
                            )
                        )
                    },
                    onOpenFeedbackDialog = onOpenFeedbackDialog
                )
            }
        } else if (assignedSupervisor != null) {
            item(key = "contact_assigned_supervisor_card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "ON-DUTY SUPERVISOR",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF34D399)
                        )
                        Text(
                            text = "${assignedSupervisor.fullName} (${assignedSupervisor.code})",
                            style = MaterialTheme.typography.titleMedium,
                            color = IceText
                        )
                        Text(
                            text = "${assignedSupervisor.roleTitle} • ${assignedSupervisor.phoneNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = IceMuted
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onBeforeLaunchApprovedApp()
                                    val res = WorkAppLauncher.openPhoneDialer(
                                        context = context,
                                        phoneNumber = assignedSupervisor.phoneNumber,
                                        contactLabel = assignedSupervisor.fullName
                                    )
                                    onShowMessage(
                                        res.fold(
                                            onSuccess = { "Opening dialer for ${assignedSupervisor.fullName}..." },
                                            onFailure = { it.message ?: "Unable to open phone dialer." }
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("staff_call_supervisor_button")
                            ) {
                                Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Call Supervisor")
                            }
                            OutlinedButton(
                                onClick = onOpenFeedbackDialog,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("staff_send_feedback_button")
                            ) {
                                Icon(Icons.Outlined.Feedback, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Feedback")
                            }
                        }
                    }
                }
            }
        }

        // Permanent Home Button & BYOD / Device Owner Lockdown Card
        if (!dpcState.hasFullKioskAuthority && !dpcState.isDefaultHomeLauncher) {
            item(key = "home_lock_banner") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF172554),
                    border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = CobaltBright,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Set Permanent Office Home",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = IceText
                                )
                            }
                            StatusPill(
                                label = dpcState.dpcModeLabel,
                                containerColor = ObsidianDeep,
                                contentColor = CobaltBright
                            )
                        }
                        Text(
                            text = "Set KV Workplace as your Default Home App so pressing the Android Home button from Camera, Gallery, or any approved app returns straight to Office OS. Full OS Recent-Apps lockdown is enabled automatically on company-managed Device Owner phones.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IceMuted
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onRequestDefaultHome,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CobaltBright),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("set_default_home_button")
                            ) {
                                Icon(Icons.Outlined.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Set Default Home")
                            }
                            if (!dpcState.isLockTaskActive) {
                                OutlinedButton(
                                    onClick = onRequestPinScreen,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("pin_kiosk_screen_button")
                                ) {
                                    Icon(Icons.Outlined.PushPin, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Pin")
                                }
                            }
                            if (!dpcState.isDeviceAdminActive) {
                                OutlinedButton(
                                    onClick = onRequestDeviceAdmin,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("enable_dpc_admin_button")
                                ) {
                                    Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("DPC")
                                }
                            }
                        }
                    }
                }
            }
        }

        // ONLY Admin-Approved Corporate Apps
        item(key = "approved_apps_header") {
            SectionHeader(
                title = "Approved Corporate Apps",
                subtitle = "${enabledApps.size} permitted by Admin • Returning via Home brings you back here",
                trailing = {
                    StatusPill(
                        label = "ALLOWLIST",
                        containerColor = ObsidianElevated,
                        contentColor = CobaltBright
                    )
                }
            )
        }

        if (enabledApps.isEmpty()) {
            item(key = "empty_apps") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Lock,
                    title = "No Apps Enabled by Admin",
                    description = "All applications are currently locked by your KV Workplace Administrator."
                )
            }
        } else {
            val rows = enabledApps.chunked(2)
            items(rows.size, key = { rowIndex -> "app_row_${rows[rowIndex].joinToString("_") { it.id }}" }) { rowIndex ->
                val pair = rows[rowIndex]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    pair.forEach { app ->
                        ApprovedAppLauncherTile(
                            app = app,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (app.appKey == WorkAppKey.CAMERA) {
                                    openCameraTrigger += 1
                                    onAppLaunched(app)
                                } else {
                                    onBeforeLaunchApprovedApp()
                                    val res = WorkAppLauncher.launchApprovedApp(context, app)
                                    if (res.isSuccess) {
                                        onAppLaunched(app)
                                    } else {
                                        onShowMessage(res.exceptionOrNull()?.message ?: "Unable to open ${app.displayName}.")
                                    }
                                }
                            }
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Live Synchronized Early Logout & Staff Operational Requests Card
        item(key = "staff_early_logout_requests") {
            com.example.ui.components.StaffEarlyLogoutRequestCard(
                employee = user,
                allCompanyRequests = companyRequests,
                darkLauncherStyle = true,
                onSubmitRequest = onSubmitOperationalRequest,
                onReplyOrCancel = onReplyOrCancelOperationalRequest
            )
        }

        // Explicit Blocked Consumer Apps Policy Strip + Admin Emergency Unlock
        item(key = "restricted_policy_strip") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Block,
                            contentDescription = null,
                            tint = Color(0xFFF87171),
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Restricted by KV Workplace Policy",
                                style = MaterialTheme.typography.titleSmall,
                                color = IceText
                            )
                            Text(
                                text = "YouTube, Instagram, Chrome, social media, and personal apps remain restricted during your active office session.",
                                style = MaterialTheme.typography.bodySmall,
                                color = IceMuted
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onOpenEmergencyUnlock,
                            modifier = Modifier.testTag("emergency_admin_unlock_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Key,
                                contentDescription = null,
                                tint = AmberShift,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Admin Emergency Unlock",
                                color = AmberShift,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }

        item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

/**
 * Shift-Wise Calling Priority Card for Staff:
 * 1. Current Shift Mobile (1st Preference)
 * 2. On-Duty Ladies Supervisor (Ladies Staff) OR On-Duty Gents Supervisor ONLY (Gents Staff)
 */
@Composable
fun ShiftWiseCallingPriorityCard(
    plan: ShiftCallingPriorityPlan,
    onCallContact: (PriorityContactItem) -> Unit,
    onOpenFeedbackDialog: (() -> Unit)? = null
) {
    val shiftMobiles = plan.contacts.filter { it.contactType == ShiftContactType.SHIFT_MOBILE }
    val supervisors = plan.contacts.filter { it.contactType != ShiftContactType.SHIFT_MOBILE }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shift_wise_calling_priority_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CALLING PRIORITY • ${plan.currentShiftBucket.uppercase()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = CobaltBright
                    )
                    Text(
                        text = "Shift Mobile & On-Duty Supervisors",
                        style = MaterialTheme.typography.titleMedium,
                        color = IceText
                    )
                    Text(
                        text = if (plan.staffGender == StaffGender.FEMALE) {
                            "Priority 1: Shift Mobile Numbers  →  Priority 2: Female Supervisors first, then other On-Duty Supervisors"
                        } else {
                            "Priority 1: Shift Mobile Numbers  →  Priority 2: Male Supervisors first, then other On-Duty Supervisors"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = IceMuted
                    )
                }
                StatusPill(
                    label = plan.staffGroupLabel.uppercase(),
                    containerColor = ObsidianElevated,
                    contentColor = if (plan.staffGender == StaffGender.FEMALE) Color(0xFFF472B6) else Color(0xFF34D399)
                )
            }

            if (shiftMobiles.isNotEmpty()) {
                Text(
                    text = "SHIFT MOBILE CONTACTS (PRIORITY 1 — ALWAYS FIRST)",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF93C5FD),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("shift_mobile_contacts_header")
                )
                shiftMobiles.forEach { contact ->
                    PriorityContactRowCard(
                        contact = contact,
                        isShiftMobile = true,
                        onCallContact = onCallContact
                    )
                }
            }

            if (supervisors.isNotEmpty()) {
                Text(
                    text = "ON-DUTY SUPERVISORS (PRIORITY 2 — SHARED SUPPORT)",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF34D399),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("on_duty_supervisors_header")
                )
                supervisors.forEach { contact ->
                    PriorityContactRowCard(
                        contact = contact,
                        isShiftMobile = false,
                        onCallContact = onCallContact
                    )
                }
            }

            if (onOpenFeedbackDialog != null) {
                OutlinedButton(
                    onClick = onOpenFeedbackDialog,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("staff_send_feedback_button")
                ) {
                    Icon(Icons.Outlined.Feedback, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send Feedback / Change Request")
                }
            }
        }
    }
}

@Composable
private fun PriorityContactRowCard(
    contact: PriorityContactItem,
    isShiftMobile: Boolean,
    onCallContact: (PriorityContactItem) -> Unit
) {
    val accent = if (isShiftMobile) CobaltBright else EmeraldLive
    val badgeBg = if (isShiftMobile) Color(0xFF172554) else Color(0xFF064E3B)
    val badgeFg = if (isShiftMobile) Color(0xFF93C5FD) else Color(0xFF34D399)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("priority_contact_card_${contact.priorityOrder}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    label = contact.preferenceLabel.uppercase(),
                    containerColor = badgeBg,
                    contentColor = badgeFg
                )
                Text(
                    text = contact.reportedShiftLabel.ifBlank { contact.shiftName },
                    style = MaterialTheme.typography.labelSmall,
                    color = IceMuted
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = contact.fullName,
                    style = MaterialTheme.typography.titleSmall,
                    color = IceText
                )
                Text(
                    text = "${contact.roleTitle} • ${contact.shiftWindow}",
                    style = MaterialTheme.typography.bodySmall,
                    color = IceMuted
                )
                Text(
                    text = contact.phoneNumber,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = badgeFg
                )
            }

            Button(
                onClick = { onCallContact(contact) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag(
                        if (isShiftMobile) "call_priority_1_shift_mobile_${contact.priorityOrder}" else "staff_call_supervisor_button_${contact.priorityOrder}"
                    )
            ) {
                Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isShiftMobile) {
                        "Call ${contact.fullName} (Priority #${contact.priorityOrder})"
                    } else {
                        "Call ${contact.fullName}"
                    }
                )
            }
        }
    }
}

@Composable
private fun EmergencyAdminUnlockDialog(
    onDismiss: () -> Unit,
    onSubmit: (adminId: String, adminPassword: String, onError: (String) -> Unit) -> Unit
) {
    var adminId by rememberSaveable { mutableStateOf("admin") }
    var adminPassword by rememberSaveable { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Administrator Emergency Unlock") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter Administrator credentials to override and unlock this employee's Office OS launcher session. This action is logged in the security audit trail.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = adminId,
                    onValueChange = {
                        adminId = it
                        errorText = null
                    },
                    label = { Text("Admin ID") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("emergency_admin_id_input")
                )
                OutlinedTextField(
                    value = adminPassword,
                    onValueChange = {
                        adminPassword = it
                        errorText = null
                    },
                    label = { Text("Admin Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("emergency_admin_password_input")
                )
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonAlert
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (adminId.isBlank() || adminPassword.isBlank()) {
                        errorText = "Enter both Admin ID and password."
                    } else {
                        onSubmit(adminId, adminPassword) { err -> errorText = err }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                modifier = Modifier.testTag("confirm_emergency_unlock_button")
            ) {
                Text("Unlock Launcher")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Dedicated post-login Calls & Shift Contacts page enforcing strict Shift-Wise Calling Priority
 * (1st: Current Shift Mobile, 2nd: On-Duty Ladies/Gents Supervisor matched to staff gender & shift),
 * plus optional work call-duration telemetry.
 */
@Composable
private fun PostLoginSupervisorsPage(
    uiState: OfficeOsUiState,
    callingPriorityPlan: ShiftCallingPriorityPlan?,
    supervisorShiftBoard: com.example.data.repository.MasterOpsRepository.StaffSupervisorBoard?,
    showCallTelemetry: Boolean,
    onChangeShowCallTelemetry: (Boolean) -> Unit,
    onBeforeLaunchApprovedApp: () -> Unit,
    onSupervisorCalled: (SupervisorDeploymentEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenFeedbackDialog: () -> Unit,
    onToggleTelephonyMonitor: (Boolean) -> Unit,
    onPermissionResult: () -> Unit,
    onUpdateDialerMeta: (category: String, direction: String) -> Unit,
    onStartWorkCallTimer: () -> Unit,
    onFinishWorkCallTimer: () -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onChangeShowCallTelemetry(false) }
                    .testTag("post_login_supervisors_tab"),
                shape = RoundedCornerShape(12.dp),
                color = if (!showCallTelemetry) CobaltBright else ObsidianSurface,
                border = BorderStroke(1.dp, if (!showCallTelemetry) CobaltBright else ObsidianBorder)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Shift Contacts",
                        style = MaterialTheme.typography.labelLarge,
                        color = IceText
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onChangeShowCallTelemetry(true) }
                    .testTag("post_login_call_log_tab"),
                shape = RoundedCornerShape(12.dp),
                color = if (showCallTelemetry) CobaltBright else ObsidianSurface,
                border = BorderStroke(1.dp, if (showCallTelemetry) CobaltBright else ObsidianBorder)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Call Log",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (showCallTelemetry) IceText else IceMuted
                    )
                }
            }
        }

        if (!showCallTelemetry) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (callingPriorityPlan != null && callingPriorityPlan.contacts.isNotEmpty()) {
                    item {
                        ShiftWiseCallingPriorityCard(
                            plan = callingPriorityPlan,
                            onCallContact = { contact ->
                                onBeforeLaunchApprovedApp()
                                val res = WorkAppLauncher.openPhoneDialer(
                                    context = context,
                                    phoneNumber = contact.phoneNumber,
                                    contactLabel = contact.fullName
                                )
                                onShowMessage(
                                    res.fold(
                                        onSuccess = { "Opening dialer for ${contact.fullName} (${contact.phoneNumber})..." },
                                        onFailure = { it.message ?: "Unable to open phone dialer." }
                                    )
                                )
                            },
                            onOpenFeedbackDialog = onOpenFeedbackDialog
                        )
                    }
                } else {
                    item {
                        EmptyLedgerCard(
                            icon = Icons.Outlined.SupportAgent,
                            title = "No Shift Contacts Assigned",
                            description = "Contact your administrator to configure shift mobile and supervisor contacts for your current shift."
                        )
                    }
                }

                // Part 9: On-Duty Supervisors / Shift Report Board
                if (supervisorShiftBoard != null) {
                    item(key = "staff_supervisor_shift_report_board") {
                        StaffSupervisorShiftBoardCard(board = supervisorShiftBoard)
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        } else {
            EmployeeCallsScreen(
                uiState = uiState,
                onToggleTelephonyMonitor = onToggleTelephonyMonitor,
                onPermissionResult = onPermissionResult,
                onUpdateDialerMeta = onUpdateDialerMeta,
                onStartWorkCallTimer = onStartWorkCallTimer,
                onFinishWorkCallTimer = onFinishWorkCallTimer,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StaffSupervisorShiftBoardCard(
    board: com.example.data.repository.MasterOpsRepository.StaffSupervisorBoard
) {
    val todayLabel = remember {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("staff_on_duty_supervisors_board")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ON-DUTY SUPERVISORS / SHIFT REPORT",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF34D399),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Live Duty Status ($todayLabel)",
                        style = MaterialTheme.typography.titleMedium,
                        color = IceText
                    )
                }
                StatusPill(
                    label = "${board.onDuty.size} ON DUTY",
                    containerColor = Color(0xFF064E3B),
                    contentColor = Color(0xFF34D399),
                    leadingDot = board.onDuty.isNotEmpty()
                )
            }

            // 1ST SHIFT – ON DUTY (Reported)
            Text(
                text = "1ST SHIFT – ON DUTY",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF34D399),
                fontWeight = FontWeight.Bold
            )
            if (board.onDuty.isEmpty()) {
                Text(
                    text = "No supervisors have reported On Duty yet for the active shift.",
                    style = MaterialTheme.typography.bodySmall,
                    color = IceMuted
                )
            } else {
                board.onDuty.forEach { report ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("board_on_duty_${report.supervisorCode}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = report.supervisorName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = IceText
                                )
                                Text(
                                    text = "On Duty – ${report.reportedShiftName} • ${report.gender}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF34D399)
                                )
                            }
                            StatusPill(
                                label = "ON DUTY",
                                containerColor = Color(0xFF064E3B),
                                contentColor = Color(0xFF34D399),
                                leadingDot = true
                            )
                        }
                    }
                }
            }

            // 2ND SHIFT – UPCOMING (Confirmed Schedule Only — Expected)
            if (board.upcomingExpected.isNotEmpty()) {
                Text(
                    text = "2ND SHIFT – UPCOMING (EXPECTED)",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF93C5FD),
                    fontWeight = FontWeight.Bold
                )
                board.upcomingExpected.forEach { report ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${report.supervisorName} • ${report.scheduledShiftName.ifBlank { report.reportedShiftName }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = IceText
                        )
                        StatusPill(
                            label = "EXPECTED",
                            containerColor = Color(0xFF172554),
                            contentColor = Color(0xFF93C5FD)
                        )
                    }
                }
            }

            if (board.notReported.isNotEmpty()) {
                Text(
                    text = "NOT REPORTED (${board.notReported.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberShift,
                    fontWeight = FontWeight.Bold
                )
                board.notReported.forEach { report ->
                    Text(
                        text = "• ${report.supervisorName} (${report.reportedShiftName} — Not Reported)",
                        style = MaterialTheme.typography.bodySmall,
                        color = IceMuted
                    )
                }
            }

            if (board.completed.isNotEmpty()) {
                Text(
                    text = "SHIFT COMPLETED (${board.completed.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = IceMuted,
                    fontWeight = FontWeight.Bold
                )
                board.completed.forEach { report ->
                    Text(
                        text = "• ${report.supervisorName} (${report.reportedShiftName} — Completed)",
                        style = MaterialTheme.typography.bodySmall,
                        color = IceMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun ApprovedAppLauncherTile(
    app: AllowedAppEntity,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val (icon, tint) = appVisualSpec(app.appKey)
    Surface(
        modifier = modifier
            .height(124.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("launcher_app_${app.appKey}"),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tint.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = app.displayName,
                        tint = tint,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = app.category.substringBefore(" "),
                    style = MaterialTheme.typography.labelSmall,
                    color = IceMuted
                )
            }

            Column {
                Text(
                    text = app.displayName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = IceText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = IceMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

fun appVisualSpec(appKey: String): Pair<ImageVector, Color> = when (appKey) {
    WorkAppKey.CALL -> Icons.Outlined.Call to EmeraldLive
    WorkAppKey.CONTACTS -> Icons.Outlined.Contacts to Color(0xFF60A5FA)
    WorkAppKey.MESSAGES -> Icons.Outlined.Message to CobaltBright
    WorkAppKey.CAMERA -> Icons.Outlined.CameraAlt to AmberShift
    WorkAppKey.GALLERY -> Icons.Outlined.PhotoLibrary to Color(0xFFF472B6)
    WorkAppKey.EMAIL -> Icons.Outlined.Email to Color(0xFFA78BFA)
    WorkAppKey.CALCULATOR -> Icons.Outlined.Calculate to TealTelemetry
    WorkAppKey.BROWSER -> Icons.Outlined.Public to Color(0xFF38BDF8)
    WorkAppKey.CALENDAR -> Icons.Outlined.CalendarMonth to Color(0xFFF87171)
    else -> Icons.Outlined.Apps to CobaltPrimary
}
