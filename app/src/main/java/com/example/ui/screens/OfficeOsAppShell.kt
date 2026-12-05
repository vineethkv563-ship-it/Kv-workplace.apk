package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.MovementAlertStatus
import com.example.data.local.UserRole
import com.example.device.KioskLauncherController
import com.example.device.StaffNotificationGuard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import androidx.compose.runtime.rememberCoroutineScope
import androidx.credentials.CredentialManager
import com.example.data.local.BatteryAlertStatus
import com.example.data.local.PasswordResetStatus
import com.example.data.remote.ConnectOwnGoogleSyncBanner
import com.example.data.remote.SyncStatusIconBadge
import com.example.data.remote.attemptAutoSignIn
import com.example.data.remote.authStateFlow
import com.example.ui.viewmodel.BatteryMonitoringViewModel
import com.example.ui.viewmodel.CompanyVerificationViewModel
import com.example.ui.viewmodel.EnterprisePortalViewModel
import com.example.ui.viewmodel.HousekeepingViewModel
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsViewModel
import com.example.ui.viewmodel.ProfileViewModel
import com.example.ui.viewmodel.WorkplaceModeViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

private enum class PreAuthStage {
    SPLASH,
    COMPANY_VERIFY,
    LOGIN
}

private data class NavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val adminDestinations = listOf(
    NavDestination("admin_overview", "Dashboard", Icons.Filled.AdminPanelSettings, Icons.Outlined.AdminPanelSettings),
    NavDestination("admin_duty_photos", "Duty Photos", Icons.Filled.PhotoCamera, Icons.Outlined.PhotoCamera),
    NavDestination("admin_workforce", "Staff & Excel", Icons.Filled.Groups, Icons.Outlined.Groups),
    NavDestination("admin_housekeeping", "Floors", Icons.Filled.CleaningServices, Icons.Outlined.CleaningServices),
    NavDestination("admin_reports", "Reports", Icons.Filled.Assessment, Icons.Outlined.Assessment)
)

/**
 * MainActivity App Shell:
 * - Signed Out -> Clean AuthScreen (API endpoints hidden; active Duty/Festival Mode shown)
 * - Signed In as EMPLOYEE -> Dedicated singleTask WorkLauncherActivity (Staff Portal)
 * - Signed In as SUPERVISOR -> Supervisor Shift Roster, Floor Staff Directory + Call Staff,
 *   Duty Photos (Admin-gated), Walkthrough & Verification Dashboard
 * - Signed In as ADMIN -> Clean, Simple Admin Portal with Duty/Festival Mode Switch,
 *   Duty Photos Folder, Master Staff Sheet Excel, Floors, Reports & Restricted Developer Settings
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeOsAppShell(
    viewModel: OfficeOsViewModel,
    housekeepingViewModel: HousekeepingViewModel,
    profileViewModel: ProfileViewModel,
    masterOpsViewModel: MasterOpsViewModel,
    workplaceModeViewModel: WorkplaceModeViewModel,
    enterpriseViewModel: EnterprisePortalViewModel,
    companyViewModel: CompanyVerificationViewModel,
    batteryViewModel: BatteryMonitoringViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hkState by housekeepingViewModel.uiState.collectAsStateWithLifecycle()
    val profileState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val masterState by masterOpsViewModel.uiState.collectAsStateWithLifecycle()
    val modeState by workplaceModeViewModel.uiState.collectAsStateWithLifecycle()
    val enterpriseState by enterpriseViewModel.uiState.collectAsStateWithLifecycle()
    val companyState by companyViewModel.uiState.collectAsStateWithLifecycle()
    val batteryState by batteryViewModel.uiState.collectAsStateWithLifecycle()
    val centralBackupState by viewModel.centralBackupUiState.collectAsStateWithLifecycle()
    val companyRequests by viewModel.companyRequests.collectAsStateWithLifecycle()
    val latestAdminUpdate by viewModel.latestAdminUpdate.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = context as? Activity
    val cloudScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val firebaseAuth = remember { runCatching { Firebase.auth }.getOrNull() }
    val firebaseUser by remember(firebaseAuth) {
        firebaseAuth?.authStateFlow() ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = firebaseAuth?.currentUser)

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {},
            onUnauthenticated = {},
            scope = cloudScope
        )
    }

    // Strictly guarantee Staff Mode Notification Blocking and WorkHomeAlias NEVER affect
    // Admin, Super Admin, Supervisor, or signed-out sessions — ONLY after initial state loads
    // so reopening the app during an active Staff session never prematurely disarms Staff Mode.
    LaunchedEffect(uiState.isLoading, uiState.currentUser?.role) {
        if (!uiState.isLoading && uiState.currentUser?.role != UserRole.EMPLOYEE) {
            StaffNotificationGuard.deactivate(context)
            KioskLauncherController.disableHomeLauncherComponent(context)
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

    LaunchedEffect(modeState.statusBanner, modeState.errorBanner) {
        val message = modeState.errorBanner ?: modeState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        workplaceModeViewModel.dismissBanners()
    }

    LaunchedEffect(masterState.bannerMessage) {
        val message = masterState.bannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        masterOpsViewModel.clearBanner()
    }

    LaunchedEffect(uiState.pendingShareIntent) {
        val shareIntent = uiState.pendingShareIntent ?: return@LaunchedEffect
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share KV Workplace Report"))
        }
        viewModel.consumeShareIntent()
    }

    LaunchedEffect(hkState.pendingShareIntent) {
        val shareIntent = hkState.pendingShareIntent ?: return@LaunchedEffect
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Export / Share KV Workplace File"))
        }
        housekeepingViewModel.consumeShareIntent()
    }

    LaunchedEffect(modeState.pendingShareIntent) {
        val shareIntent = modeState.pendingShareIntent ?: return@LaunchedEffect
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share KV Workplace File"))
        }
        workplaceModeViewModel.consumeShareIntent()
    }

    LaunchedEffect(masterState.pendingShareIntent) {
        val shareIntent = masterState.pendingShareIntent ?: return@LaunchedEffect
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share KV Workplace Master Sheet"))
        }
        masterOpsViewModel.consumeShareIntent()
    }

    LaunchedEffect(enterpriseState.statusMessage, enterpriseState.errorMessage) {
        val message = enterpriseState.errorMessage ?: enterpriseState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        enterpriseViewModel.clearBanners()
    }

    LaunchedEffect(enterpriseState.pendingShareIntent) {
        val shareIntent = enterpriseState.pendingShareIntent ?: return@LaunchedEffect
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share KV Workplace Weekly Roster"))
        }
        enterpriseViewModel.consumeShareIntent()
    }

    LaunchedEffect(companyState.statusMessage, companyState.errorMessage) {
        val message = companyState.errorMessage ?: companyState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        companyViewModel.clearMessages()
    }

    LaunchedEffect(batteryState.statusMessage, batteryState.errorMessage) {
        val message = batteryState.errorMessage ?: batteryState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        batteryViewModel.clearMessages()
    }

    LaunchedEffect(batteryState.pendingShareIntent) {
        val shareIntent = batteryState.pendingShareIntent ?: return@LaunchedEffect
        runCatching {
            context.startActivity(shareIntent)
        }
        batteryViewModel.consumeShareIntent()
    }

    val currentUser = uiState.currentUser
    var launchedWorkLauncher by remember { mutableStateOf(false) }
    var showForgotPasswordDialog by rememberSaveable { mutableStateOf(false) }
    var forgotPasswordEmpDraft by rememberSaveable { mutableStateOf("") }
    var showChangePasswordDialog by rememberSaveable { mutableStateOf(false) }
    var preAuthStage by rememberSaveable { mutableStateOf(PreAuthStage.SPLASH) }

    LaunchedEffect(Unit) {
        companyViewModel.revalidateOnLaunch()
    }

    // Immediate revocation when active account or assigned company is deactivated/suspended
    LaunchedEffect(currentUser?.id, currentUser?.isActive, companyState.companies) {
        val u = currentUser ?: return@LaunchedEffect
        viewModel.validateCurrentSession(u.id)
    }

    // Bind reactive Workplace Mode & Festival Theme strictly to the user's company (isolated per tenant)
    LaunchedEffect(currentUser?.companyId, currentUser?.role, companyState.preferences.verifiedCompanyId) {
        val isSuper = currentUser != null && currentUser.role == UserRole.ADMIN &&
            (currentUser.isSuperAdmin || currentUser.employeeCode.equals("admin", ignoreCase = true))
        if (!isSuper) {
            val scopedCompanyId = currentUser?.companyId?.ifBlank {
                companyState.preferences.verifiedCompanyId.orEmpty()
            } ?: companyState.preferences.verifiedCompanyId.orEmpty()
            workplaceModeViewModel.setActiveCompanyScope(scopedCompanyId)
        }
    }

    // Bind live real-time Firebase Firestore sync listeners whenever Google Cloud Sync is authenticated
    val activeCloudCompanyId = remember(
        currentUser?.companyId,
        companyState.preferences.verifiedCompanyId
    ) {
        currentUser?.companyId?.takeIf { it.isNotBlank() }
            ?: companyState.preferences.verifiedCompanyId?.takeIf { it.isNotBlank() }
            ?: "comp-carelon"
    }
    val activeCloudCompanyMeta = remember(activeCloudCompanyId, companyState.companies, companyState.preferences) {
        val matched = companyState.companies.firstOrNull { it.id == activeCloudCompanyId }
        val code = matched?.companyCode?.takeIf { it.isNotBlank() }
            ?: companyState.preferences.verifiedCompanyCode?.takeIf { it.isNotBlank() }
            ?: "CARELONDTSS"
        val name = matched?.name?.takeIf { it.isNotBlank() }
            ?: companyState.preferences.verifiedCompanyName?.takeIf { it.isNotBlank() }
            ?: "Carelon"
        code to name
    }
    LaunchedEffect(
        firebaseUser?.uid,
        activeCloudCompanyId,
        activeCloudCompanyMeta.first,
        activeCloudCompanyMeta.second,
        currentUser?.role,
        currentUser?.isSuperAdmin,
        currentUser?.employeeCode
    ) {
        if (firebaseUser != null) {
            val isSuper = currentUser != null && currentUser.role == UserRole.ADMIN &&
                (currentUser.isSuperAdmin || currentUser.employeeCode.equals("admin", ignoreCase = true))
            val portalRole = when {
                currentUser == null -> "PRE_LOGIN"
                isSuper -> "SUPER_ADMIN"
                currentUser.role == UserRole.ADMIN -> "ADMIN"
                currentUser.role == UserRole.SUPERVISOR -> "SUPERVISOR"
                else -> "STAFF"
            }
            viewModel.startLiveCloudSync(
                companyId = activeCloudCompanyId,
                companyCode = activeCloudCompanyMeta.first,
                companyName = activeCloudCompanyMeta.second,
                portalRole = portalRole
            )
            viewModel.updateActiveCloudPortalRole(portalRole)
            if (isSuper) {
                viewModel.startSuperAdminBackupMonitoring()
            } else {
                viewModel.stopSuperAdminBackupMonitoring()
            }
        } else {
            viewModel.stopLiveCloudSync()
        }
    }

    LaunchedEffect(companyState.revalidationRevoked) {
        if (companyState.revalidationRevoked && currentUser == null) {
            preAuthStage = PreAuthStage.COMPANY_VERIFY
        }
    }

    // Fast Remember Me startup: If a saved session is active, skip splash immediately and open user's portal!
    if (currentUser == null && preAuthStage == PreAuthStage.SPLASH) {
        OfficeOsSplashScreen(
            isRevalidating = companyState.isRevalidating || uiState.isLoading,
            verifiedCompanyName = companyState.preferences.verifiedCompanyName,
            onSplashFinished = {
                preAuthStage = if (companyState.hasVerifiedActiveCompany && !companyState.revalidationRevoked) {
                    PreAuthStage.LOGIN
                } else {
                    PreAuthStage.COMPANY_VERIFY
                }
            }
        )
        return
    }

    LaunchedEffect(
        uiState.isLoading,
        currentUser?.id,
        currentUser?.role,
        currentUser?.mustChangePassword,
        uiState.preferences.authToken
    ) {
        if (!uiState.isLoading && activity != null) {
            if (currentUser != null && currentUser.role == UserRole.EMPLOYEE && !currentUser.mustChangePassword) {
                if (!launchedWorkLauncher) {
                    val opened = KioskLauncherController.openWorkLauncher(activity)
                    launchedWorkLauncher = opened
                }
            } else {
                launchedWorkLauncher = false
            }
        }
    }

    // Mandatory First-Time / Forced Password Change Gate (Blocks ALL dashboards & Work Launcher until completed)
    if (!uiState.isLoading && currentUser != null && currentUser.mustChangePassword) {
        MandatoryChangePasswordScreen(
            employee = currentUser,
            isBusy = enterpriseState.isBusy,
            errorMessage = enterpriseState.errorMessage,
            onSubmitChange = { currentPwd, newPwd, confirmPwd ->
                enterpriseViewModel.changeOwnPassword(currentUser, currentPwd, newPwd, confirmPwd)
            },
            onSignOut = viewModel::signOut
        )
        return
    }

    if (uiState.isLoading || (currentUser != null && currentUser.role == UserRole.EMPLOYEE)) {
        val isEmployeeHandoff = currentUser?.role == UserRole.EMPLOYEE
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isEmployeeHandoff) {
                        Modifier.background(androidx.compose.ui.graphics.Color.Black)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(
                    color = if (isEmployeeHandoff) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.primary
                )
                if (isEmployeeHandoff) {
                    Text(
                        text = "Opening Staff Portal...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = androidx.compose.ui.graphics.Color(0xFFA0ABBE)
                    )
                }
            }
        }
        return
    }

    val isFestivalMode = modeState.modeConfig.isFestivalMode
    val activeModeLabel = if (isFestivalMode) "FESTIVAL MODE" else "DUTY MODE"

    if (currentUser == null) {
        val isCurrentlyDefaultHome = remember(uiState.preferences.activeUserId) {
            KioskLauncherController.isDefaultHomeLauncher(context)
        }
        val hasActiveWorkSession = uiState.activeSession != null || uiState.preferences.isShiftSessionActive
        val effectiveStage = if (!companyState.hasVerifiedActiveCompany && preAuthStage == PreAuthStage.COMPANY_VERIFY) {
            PreAuthStage.COMPANY_VERIFY
        } else if (!companyState.hasVerifiedActiveCompany && preAuthStage != PreAuthStage.LOGIN) {
            PreAuthStage.COMPANY_VERIFY
        } else {
            PreAuthStage.LOGIN
        }

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { _ ->
            when (effectiveStage) {
                PreAuthStage.SPLASH,
                PreAuthStage.COMPANY_VERIFY -> {
                    CompanyVerificationScreen(
                        state = companyState,
                        onCodeChanged = companyViewModel::updateCodeInput,
                        onVerifyClick = companyViewModel::verifyCompanyCode,
                        onContinueClick = {
                            companyViewModel.confirmVerifiedCompany {
                                preAuthStage = PreAuthStage.LOGIN
                            }
                        },
                        syncStatus = uiState.cloudSyncStatus,
                        onGoogleAuthSuccess = {
                            viewModel.startLiveCloudSync(
                                companyId = activeCloudCompanyId,
                                companyCode = activeCloudCompanyMeta.first,
                                companyName = activeCloudCompanyMeta.second,
                                portalRole = "PRE_LOGIN"
                            )
                            viewModel.showStatus("Personal Google Account connected! Enter your Company Code to sync.")
                        },
                        onGoogleAuthError = viewModel::showStatus,
                        onForceSyncNow = { viewModel.forceCloudSyncNow(pushLocalFirst = false) }
                    )
                }

                PreAuthStage.LOGIN -> {
                    // Single Common Login Screen for Staff, Supervisor, Company Admin, and Super Admin
                    AuthScreen(
                        uiState = uiState,
                        modeConfig = modeState.modeConfig,
                        verifiedCompanyName = companyState.preferences.verifiedCompanyName.orEmpty(),
                        verifiedCompanyCode = companyState.preferences.verifiedCompanyCode.orEmpty(),
                        isDefaultHomeLauncher = isCurrentlyDefaultHome,
                        onSwitchToPersonalHome = {
                            if (!KioskLauncherController.openSystemHomeChooserSettings(context)) {
                                viewModel.showStatus("Open Android Settings -> Default Apps -> Home App to switch back.")
                            }
                        },
                        onChangeCompany = {
                            companyViewModel.requestChangeCompany(hasActiveWorkSession) {
                                preAuthStage = PreAuthStage.COMPANY_VERIFY
                            }
                        },
                        onSignIn = { id, pwd, rememberMe ->
                            viewModel.signIn(identifier = id, password = pwd, portalRole = null, rememberMe = rememberMe)
                        },
                        onSavedShiftLogin = viewModel::shiftLoginSavedStaff,
                        onForgetSavedStaff = viewModel::forgetSavedStaffAccount,
                        onSupervisorDirectCallLogged = viewModel::logSupervisorCall,
                        onShowMessage = viewModel::showStatus,
                        onClearError = viewModel::clearAuthError,
                        onForgotPasswordClick = { empId ->
                            forgotPasswordEmpDraft = empId
                            enterpriseViewModel.clearForgotPasswordOtp()
                            showForgotPasswordDialog = true
                        },
                        onGoogleAuthSuccess = {
                            viewModel.startLiveCloudSync(
                                companyId = activeCloudCompanyId,
                                companyCode = activeCloudCompanyMeta.first,
                                companyName = activeCloudCompanyMeta.second
                            )
                            viewModel.showStatus("Live Multi-Phone Cloud Sync connected!")
                        },
                        onGoogleAuthError = viewModel::showStatus,
                        onForceSyncNow = { viewModel.forceCloudSyncNow(pushLocalFirst = false) },
                        onDisconnectCloudSync = {
                            viewModel.stopLiveCloudSync()
                            viewModel.showStatus("Cloud Sync disconnected.")
                        }
                    )
                    if (showForgotPasswordDialog) {
                        ForgotPasswordRequestDialog(
                            initialEmployeeCode = forgotPasswordEmpDraft,
                            isBusy = enterpriseState.isBusy,
                            errorMessage = enterpriseState.errorMessage,
                            otpDispatch = enterpriseState.forgotPasswordOtp,
                            onRequestOtp = { empId, mobile ->
                                enterpriseViewModel.requestForgotPasswordOtp(empId, mobile)
                            },
                            onVerifyOtpAndReset = { empId, mobile, otp, newPwd, confPwd ->
                                enterpriseViewModel.verifyForgotPasswordOtpAndReset(empId, mobile, otp, newPwd, confPwd) {
                                    showForgotPasswordDialog = false
                                }
                            },
                            onSubmitAdminRequest = { empId, mobile, reason ->
                                enterpriseViewModel.submitForgotPassword(empId, mobile, reason) {
                                    showForgotPasswordDialog = false
                                }
                            },
                            onClearOtp = enterpriseViewModel::clearForgotPasswordOtp,
                            onDismiss = {
                                enterpriseViewModel.clearForgotPasswordOtp()
                                showForgotPasswordDialog = false
                            }
                        )
                    }
                }
            }
        }
        return
    }

    // Dedicated Supervisor Portal (Shift Roster, Floor Staff + Call, Duty Photos, Walkthrough, Verify)
    if (currentUser.role == UserRole.SUPERVISOR) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.kv_workplace_logo),
                                contentDescription = "KV Workplace Logo",
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Column {
                                Text(
                                    text = companyState.preferences.verifiedCompanyName?.ifBlank { "Supervisor Portal" }
                                        ?: "Supervisor Portal",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Supervisor • ${currentUser.employeeCode} • ${currentUser.fullName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        SyncStatusIconBadge(
                            syncStatus = uiState.cloudSyncStatus,
                            onRetryClick = { viewModel.forceCloudSyncNow(pushLocalFirst = true) },
                            onStatusHint = viewModel::showStatus
                        )
                        StatusPill(
                            label = if (isFestivalMode) "FESTIVAL" else "DUTY",
                            containerColor = if (isFestivalMode) AmberSoft else EmeraldSoft,
                            contentColor = if (isFestivalMode) AmberShift else EmeraldLive,
                            leadingDot = true
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = { showChangePasswordDialog = true },
                            modifier = Modifier.testTag("supervisor_change_password_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LockReset,
                                contentDescription = "Change password"
                            )
                        }
                        IconButton(
                            onClick = {
                                preAuthStage = PreAuthStage.LOGIN
                                viewModel.signOut()
                            },
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Logout,
                                contentDescription = "Sign out"
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (!uiState.cloudSyncStatus.isConnected) {
                    ConnectOwnGoogleSyncBanner(
                        syncStatus = uiState.cloudSyncStatus,
                        message = "Live staff photos & updates paused • Connect with your own Google account (Admin email not needed)",
                        onConnected = { viewModel.forceCloudSyncNow(pushLocalFirst = true) },
                        onError = viewModel::showStatus,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    SupervisorDashboardScreen(
                officeState = uiState,
                hkState = hkState,
                masterState = masterState,
                masterOpsViewModel = masterOpsViewModel,
                modeState = modeState,
                enterpriseState = enterpriseState,
                enterpriseViewModel = enterpriseViewModel,
                batteryState = batteryState,
                batteryViewModel = batteryViewModel,
                onDownloadDutyPhoto = workplaceModeViewModel::downloadDutyPhotoToUri,
                onShareDutyPhoto = workplaceModeViewModel::shareDutyPhoto,
                onSubmitComplaint = { zoneId, category, desc, priority, photo, overrideEmp ->
                    housekeepingViewModel.submitComplaint(
                        reporter = currentUser,
                        zoneId = zoneId,
                        category = category,
                        description = desc,
                        priority = priority,
                        beforePhotoPath = photo,
                        overrideEmployeeId = overrideEmp
                    )
                },
                onReviewComplaint = { complaintId, approve, remarks ->
                    housekeepingViewModel.reviewComplaint(currentUser, complaintId, approve, remarks)
                },
                onReassignComplaint = { complaintId, newEmpId, reqOnly ->
                    housekeepingViewModel.reassignComplaint(currentUser, complaintId, newEmpId, reqOnly)
                },
                onVerifyStaffPresence = { scan ->
                    housekeepingViewModel.verifyStaffPresence(currentUser, scan)
                },
                companyRequests = companyRequests,
                onDecideOperationalRequest = viewModel::decideStaffOperationalRequest,
                onTerminateOverdueSession = viewModel::supervisorTerminateOverdueSession,
                onReconcileOverdueShifts = viewModel::reconcileOverdueShiftRecords,
                onShowMessage = housekeepingViewModel::showMessage,
                modifier = Modifier.fillMaxSize()
            )
                }
            }
        }
        if (showChangePasswordDialog) {
            ChangePasswordDialog(
                employee = currentUser,
                isBusy = enterpriseState.isBusy,
                errorMessage = enterpriseState.errorMessage,
                onConfirm = { curr, newP, confP ->
                    enterpriseViewModel.changeOwnPassword(currentUser, curr, newP, confP) {
                        showChangePasswordDialog = false
                    }
                },
                onDismiss = { showChangePasswordDialog = false }
            )
        }
        return
    }

    // Admin Portal (Simple Dashboard + Duty Photos + Master Staff Excel + Floors + Reports + Location sub-view + Super Admin Company Management + Restricted Developer Settings)
    val isSuperAdmin = currentUser.role == UserRole.ADMIN &&
        (currentUser.isSuperAdmin || currentUser.employeeCode.equals("admin", ignoreCase = true))
    val verifiedCompanyName = if (isSuperAdmin) {
        companyState.preferences.verifiedCompanyName ?: currentUser.companyName
    } else {
        currentUser.companyName.ifBlank { companyState.preferences.verifiedCompanyName.orEmpty() }
    }
    val verifiedCompanyCode = companyState.preferences.verifiedCompanyCode.orEmpty()

    var selectedRoute by rememberSaveable(currentUser.id) {
        mutableStateOf(adminDestinations.first().route)
    }
    var selectedCompanyFilter by rememberSaveable(currentUser.id, verifiedCompanyName, isSuperAdmin) {
        mutableStateOf(if (isSuperAdmin) "ALL" else verifiedCompanyName)
    }
    val activeScopedCompany = remember(selectedCompanyFilter, companyState.companies, currentUser.companyId, isSuperAdmin) {
        if (isSuperAdmin) {
            companyState.companies.firstOrNull {
                it.name.equals(selectedCompanyFilter, ignoreCase = true) ||
                    it.id.equals(selectedCompanyFilter, ignoreCase = true)
            } ?: companyState.companies.firstOrNull { it.id == currentUser.companyId }
                ?: companyState.companies.firstOrNull()
        } else {
            companyState.companies.firstOrNull {
                it.id == currentUser.companyId || it.name.equals(currentUser.companyName, ignoreCase = true)
            }
        }
    }
    LaunchedEffect(activeScopedCompany?.id, selectedCompanyFilter, isSuperAdmin, currentUser.companyId) {
        val targetScopeId = if (isSuperAdmin) {
            if (selectedCompanyFilter == "ALL") {
                companyState.preferences.verifiedCompanyId ?: activeScopedCompany?.id.orEmpty()
            } else {
                activeScopedCompany?.id.orEmpty()
            }
        } else {
            currentUser.companyId.ifBlank { activeScopedCompany?.id.orEmpty() }
        }
        workplaceModeViewModel.setActiveCompanyScope(targetScopeId)
    }
    var adminHousekeepingSubTab by rememberSaveable { mutableStateOf(0) }
    var showDeveloperSettings by rememberSaveable { mutableStateOf(false) }
    var showLocationAuditSubView by rememberSaveable { mutableStateOf(false) }
    var showMasterStaffExcelSubView by rememberSaveable { mutableStateOf(false) }
    var showAiChatbotSubView by rememberSaveable { mutableStateOf(false) }
    var showOrgAndShiftsSubView by rememberSaveable { mutableStateOf(false) }
    var showPasswordsAndResetSubView by rememberSaveable { mutableStateOf(false) }
    var showWeeklyRosterSubView by rememberSaveable { mutableStateOf(false) }
    var showCompanyManagementSubView by rememberSaveable { mutableStateOf(false) }
    var showAdminAccountsSubView by rememberSaveable { mutableStateOf(false) }
    var adminAccountsTargetCompanyId by rememberSaveable { mutableStateOf<String?>(null) }
    var showBatteryDashboardSubView by rememberSaveable { mutableStateOf(false) }
    var showDutyDeviceManagementSubView by rememberSaveable { mutableStateOf(false) }
    var showCentralBackupSubView by rememberSaveable { mutableStateOf(false) }

    val hasAnySubView = showMasterStaffExcelSubView || showLocationAuditSubView ||
        showAiChatbotSubView || showOrgAndShiftsSubView ||
        showPasswordsAndResetSubView || showWeeklyRosterSubView ||
        showCompanyManagementSubView || showAdminAccountsSubView ||
        showBatteryDashboardSubView || showDutyDeviceManagementSubView ||
        (isSuperAdmin && showCentralBackupSubView)

    fun closeAllSubViews() {
        showMasterStaffExcelSubView = false
        showLocationAuditSubView = false
        showAiChatbotSubView = false
        showOrgAndShiftsSubView = false
        showPasswordsAndResetSubView = false
        showWeeklyRosterSubView = false
        showCompanyManagementSubView = false
        showAdminAccountsSubView = false
        showBatteryDashboardSubView = false
        showDutyDeviceManagementSubView = false
        showCentralBackupSubView = false
    }

    BackHandler(enabled = hasAnySubView || selectedRoute != adminDestinations.first().route) {
        if (hasAnySubView) closeAllSubViews()
        else selectedRoute = adminDestinations.first().route
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        if (hasAnySubView) {
                            IconButton(onClick = { closeAllSubViews() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Back to Dashboard"
                                )
                            }
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.kv_workplace_logo),
                                contentDescription = "KV Workplace Logo",
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Column {
                                Text(
                                    text = verifiedCompanyName.ifBlank { "OFFICE OS" },
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = when {
                                        showCentralBackupSubView && isSuperAdmin -> "Super Admin • Centralized Backup & Sync"
                                        showCompanyManagementSubView -> "Super Admin • Company Management"
                                        showAdminAccountsSubView -> "Super Admin • Company Admin Accounts"
                                        showBatteryDashboardSubView -> "Duty-Hours Battery Consumption"
                                        showDutyDeviceManagementSubView -> "Duty Hours Phone Restrictions"
                                        showAiChatbotSubView -> "Admin AI Database Assistant"
                                        showOrgAndShiftsSubView -> "Org Hierarchy, Shifts & Master"
                                        showPasswordsAndResetSubView -> "Passwords & Complete Data Reset"
                                        showWeeklyRosterSubView -> "Weekly Office Duty Roster"
                                        showMasterStaffExcelSubView -> "Master Staff Sheet (Excel)"
                                        showLocationAuditSubView -> "Site Geofence & Location"
                                        else -> if (isSuperAdmin) "Super Admin • Platform Control" else "Admin Portal • ${currentUser.companyName}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        SyncStatusIconBadge(
                            syncStatus = uiState.cloudSyncStatus,
                            onRetryClick = { viewModel.forceCloudSyncNow(pushLocalFirst = true) },
                            onStatusHint = viewModel::showStatus
                        )
                        StatusPill(
                            label = if (isFestivalMode) "FESTIVAL" else "DUTY",
                            containerColor = if (isFestivalMode) AmberSoft else EmeraldSoft,
                            contentColor = if (isFestivalMode) AmberShift else EmeraldLive,
                            leadingDot = true
                        )
                        IconButton(
                            onClick = { showChangePasswordDialog = true },
                            modifier = Modifier.testTag("admin_change_password_icon")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LockReset,
                                contentDescription = "Change password"
                            )
                        }
                        if (isSuperAdmin) {
                            IconButton(
                                onClick = { showDeveloperSettings = true },
                                modifier = Modifier.testTag("admin_developer_settings_icon")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = "Super Admin Developer Settings"
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                preAuthStage = PreAuthStage.LOGIN
                                viewModel.signOut()
                            },
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Logout,
                                contentDescription = "Sign out"
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail && !hasAnySubView) {
                    NavigationBar {
                        adminDestinations.forEach { dest ->
                            val selected = selectedRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedRoute = dest.route },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !hasAnySubView) {
                    NavigationRail {
                        Spacer(modifier = Modifier.height(12.dp))
                        adminDestinations.forEach { dest ->
                            val selected = selectedRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectedRoute = dest.route },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    if (!uiState.cloudSyncStatus.isConnected) {
                        ConnectOwnGoogleSyncBanner(
                            syncStatus = uiState.cloudSyncStatus,
                            message = "Live sync paused • Connect your Google account so all staff phones automatically receive your updates",
                            onConnected = { viewModel.forceCloudSyncNow(pushLocalFirst = true) },
                            onError = viewModel::showStatus,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                    when {
                        showCentralBackupSubView && isSuperAdmin -> SuperAdminCentralBackupScreen(
                            isSuperAdmin = isSuperAdmin,
                            companies = companyState.companies,
                            allEmployees = uiState.allEmployees,
                            cloudSyncStatus = uiState.cloudSyncStatus,
                            backupState = centralBackupState,
                            onGoogleAuthSuccess = {
                                viewModel.startSuperAdminBackupMonitoring()
                                viewModel.forceCloudSyncNow(pushLocalFirst = true)
                            },
                            onGoogleAuthError = { msg -> viewModel.showStatus(msg) },
                            onDisconnectCloudSync = { viewModel.stopLiveCloudSync() },
                            onSyncAllNow = { viewModel.forceCloudSyncNow(pushLocalFirst = true) },
                            onBackupAllCompanies = { viewModel.backupAllCompaniesNow() },
                            onBackupCompany = { company -> viewModel.backupCompanyNow(company) },
                            onSyncCompany = { company ->
                                viewModel.forceCloudSyncNow(pushLocalFirst = true, companyIdOverride = company.id)
                            },
                            onVerifyBackupIntegrity = { snap -> viewModel.verifyBackupIntegrity(snap) },
                            onRestoreBackup = { snap -> viewModel.restoreVerifiedBackup(snap) },
                            onSaveBackupSchedule = { enabled, intervalHours, retention ->
                                viewModel.updateAutoBackupSchedule(enabled, intervalHours, retention)
                            },
                            onRetryFailedSync = { audit -> viewModel.retryFailedSyncAudit(audit) },
                            onResolveFailedSync = { auditId -> viewModel.resolveFailedSyncAudit(auditId) },
                            onUpdateCompanyMemberSyncRole = { cid, uid, code, role ->
                                viewModel.setCompanyMemberSyncRole(cid, uid, code, role)
                            },
                            onChangeSuperAdminEmail = { currEmail, currPass, newEmail, confEmail, onDone ->
                                viewModel.changeSuperAdminBackupEmail(currEmail, currPass, newEmail, confEmail, onDone)
                            }
                        )

                        showCompanyManagementSubView -> SuperAdminCompanyManagementScreen(
                            actor = currentUser,
                            allEmployees = uiState.allEmployees,
                            companyState = companyState,
                            companyViewModel = companyViewModel,
                            onManageCompanyAdmins = { company ->
                                adminAccountsTargetCompanyId = company.id
                                showCompanyManagementSubView = false
                                showAdminAccountsSubView = true
                            },
                            onOpenCompanyPortal = { company ->
                                selectedCompanyFilter = company.name
                                closeAllSubViews()
                                selectedRoute = "admin_overview"
                                viewModel.showStatus("Switched Super Admin view to ${company.name} Portal")
                            },
                            onUpdateCompanySubscription = { company, status, plan, subStatus ->
                                enterpriseViewModel.updateCompanyStatusAndSubscription(
                                    superAdmin = currentUser,
                                    companyId = company.id,
                                    companyStatus = status,
                                    subscriptionPlan = plan,
                                    subscriptionStatus = subStatus
                                )
                            }
                        )

                        showAdminAccountsSubView -> SuperAdminAdminAccountsScreen(
                            actor = currentUser,
                            companies = companyState.companies,
                            allEmployees = uiState.allEmployees,
                            passwordAuditLogs = enterpriseState.passwordAuditLogs,
                            enterpriseViewModel = enterpriseViewModel,
                            initialCompanyId = adminAccountsTargetCompanyId
                        )

                        showBatteryDashboardSubView -> AdminBatteryDashboardScreen(
                            actor = currentUser,
                            companies = if (isSuperAdmin) {
                                companyState.companies
                            } else {
                                companyState.companies.filter {
                                    it.id == currentUser.companyId ||
                                        it.name.equals(currentUser.companyName, ignoreCase = true)
                                }
                            },
                            batteryState = batteryState,
                            batteryViewModel = batteryViewModel
                        )

                        showDutyDeviceManagementSubView -> AdminDutyDeviceManagementScreen(
                            actor = currentUser,
                            policy = modeState.dutyPolicy,
                            modeConfig = modeState.modeConfig,
                            employees = if (isSuperAdmin) {
                                uiState.allEmployees
                            } else {
                                uiState.allEmployees.filter {
                                    it.companyId == currentUser.companyId ||
                                        it.companyName.equals(currentUser.companyName, ignoreCase = true)
                                }
                            },
                            activeSessions = if (isSuperAdmin) {
                                uiState.allAttendance
                            } else {
                                val companyEmpIds = uiState.allEmployees
                                    .filter {
                                        it.companyId == currentUser.companyId ||
                                            it.companyName.equals(currentUser.companyName, ignoreCase = true)
                                    }
                                    .map { it.id }
                                    .toSet()
                                uiState.allAttendance.filter { it.employeeId in companyEmpIds }
                            },
                            allowedApps = uiState.allowedApps,
                            auditLogs = uiState.auditLogs,
                            workplaceModeViewModel = workplaceModeViewModel,
                            onToggleAllowedApp = viewModel::toggleAllowedApp
                        )

                        showAiChatbotSubView -> AdminAiChatbotScreen(
                            admin = currentUser,
                            enterpriseState = enterpriseState,
                            onAskQuestion = { q, cat -> enterpriseViewModel.askAdminChatbot(currentUser, q, cat) },
                            onClearHistory = { enterpriseViewModel.clearAdminChat(currentUser) }
                        )

                        showOrgAndShiftsSubView -> AdminMasterOrgAndShiftScreen(
                            admin = currentUser,
                            officeState = uiState,
                            enterpriseState = enterpriseState,
                            enterpriseViewModel = enterpriseViewModel
                        )

                        showPasswordsAndResetSubView -> AdminPasswordAndResetScreen(
                            admin = currentUser,
                            officeState = uiState,
                            enterpriseState = enterpriseState,
                            enterpriseViewModel = enterpriseViewModel
                        )

                        showWeeklyRosterSubView -> SupervisorWeeklyRosterScreen(
                            actor = currentUser,
                            officeState = uiState,
                            enterpriseState = enterpriseState,
                            enterpriseViewModel = enterpriseViewModel
                        )

                        showMasterStaffExcelSubView -> AdminMasterStaffExcelScreen(
                            admin = currentUser,
                            officeState = uiState,
                            masterState = masterState,
                            masterOpsViewModel = masterOpsViewModel,
                            onBack = { showMasterStaffExcelSubView = false }
                        )

                        showLocationAuditSubView -> AdminLocationTab(
                            uiState = uiState,
                            onCaptureAdminAudit = viewModel::captureAdminLocationAudit,
                            onUpdateGeofence = viewModel::updateGeofenceSite
                        )

                        else -> when (selectedRoute) {
                            "admin_overview" -> AdminOverviewTab(
                                uiState = uiState,
                                modeState = modeState,
                                dailyRosters = masterState.dailyShiftRosters,
                                selectedCompany = if (isSuperAdmin) selectedCompanyFilter else verifiedCompanyName,
                                onSelectCompany = { if (isSuperAdmin) selectedCompanyFilter = it },
                                onSwitchMode = { targetMode, eventTitle ->
                                    val targetCompanyId = if (isSuperAdmin) {
                                        activeScopedCompany?.id ?: companyState.preferences.verifiedCompanyId ?: currentUser.companyId
                                    } else {
                                        currentUser.companyId
                                    }
                                    val targetCompanyName = if (isSuperAdmin) {
                                        activeScopedCompany?.name ?: verifiedCompanyName
                                    } else {
                                        currentUser.companyName
                                    }
                                    workplaceModeViewModel.switchCompanyWorkplaceMode(
                                        admin = currentUser,
                                        targetCompanyId = targetCompanyId,
                                        targetCompanyName = targetCompanyName,
                                        targetMode = targetMode,
                                        festivalEventTitle = eventTitle,
                                        festivalThemeKey = if (targetMode == com.example.data.local.WorkplaceMode.FESTIVAL) "FESTIVAL_GOLD" else "DEFAULT"
                                    )
                                },
                                onToggleGlobalSupervisorPhotoAccess = { enabled ->
                                    workplaceModeViewModel.setGlobalSupervisorDutyPhotoAccess(currentUser, enabled)
                                },
                                onOpenDutyPhotos = { selectedRoute = "admin_duty_photos" },
                                onOpenMasterExcel = { showMasterStaffExcelSubView = true },
                                onOpenLocationAudit = { showLocationAuditSubView = true },
                                activeMovementAlertCount = masterState.movementAlerts.count {
                                    it.status == MovementAlertStatus.MOVEMENT_ALERT ||
                                        it.status == MovementAlertStatus.ESCALATED
                                },
                                onOpenMovementMonitoring = {
                                    adminHousekeepingSubTab = 2
                                    selectedRoute = "admin_housekeeping"
                                },
                                pendingPasswordResetCount = if (isSuperAdmin) {
                                    enterpriseState.passwordResetRequests.count {
                                        it.status == PasswordResetStatus.PENDING
                                    }
                                } else {
                                    val ownEmpIds = uiState.allEmployees
                                        .filter {
                                            it.role != UserRole.ADMIN && (
                                                (currentUser.companyId.isNotBlank() && it.companyId == currentUser.companyId) ||
                                                    it.companyName.equals(currentUser.companyName, ignoreCase = true)
                                                )
                                        }
                                        .map { it.id }
                                        .toSet()
                                    enterpriseState.passwordResetRequests.count {
                                        it.status == PasswordResetStatus.PENDING && it.employeeId in ownEmpIds
                                    }
                                },
                                onOpenAiChatbot = { showAiChatbotSubView = true },
                                onOpenOrgAndShifts = { showOrgAndShiftsSubView = true },
                                onOpenPasswordsAndReset = { showPasswordsAndResetSubView = true },
                                onOpenWeeklyRoster = { showWeeklyRosterSubView = true },
                                isSuperAdmin = isSuperAdmin,
                                currentAdmin = currentUser,
                                registeredCompanies = if (isSuperAdmin) {
                                    companyState.companies
                                } else {
                                    companyState.companies.filter {
                                        it.id == currentUser.companyId ||
                                            it.name.equals(currentUser.companyName, ignoreCase = true)
                                    }
                                },
                                companyDevices = if (isSuperAdmin) {
                                    companyState.companyDevices
                                } else {
                                    companyState.companyDevices.filter { it.companyId == currentUser.companyId }
                                },
                                isCompanyOpsBusy = companyState.isBusy,
                                onGenerateCompanyCode = companyViewModel::generateSuggestedCode,
                                onSyncOrganizations = { companyViewModel.syncOrganizationsSuperAdmin(currentUser) },
                                onAddOrganization = { name, code, logoUri, logoUrl, address, phone, geofence, shifts, depts, onCreated ->
                                    companyViewModel.createOrganizationWithWizardSuperAdmin(
                                        actor = currentUser,
                                        companyName = name,
                                        companyCodeInput = code,
                                        logoUri = logoUri,
                                        logoUrl = logoUrl,
                                        address = address,
                                        contactPhone = phone,
                                        geofenceRequired = geofence,
                                        defaultShifts = shifts,
                                        departments = depts,
                                        onCreated = onCreated
                                    )
                                },
                                onToggleOrganizationActive = { company, activate ->
                                    companyViewModel.toggleCompanyActiveSuperAdmin(currentUser, company, activate)
                                },
                                onUploadOrganizationLogo = { company, uri ->
                                    companyViewModel.uploadCompanyLogoSuperAdmin(currentUser, company, uri)
                                },
                                onUpdateOrganizationLogoUrl = { company, url ->
                                    companyViewModel.updateCompanyLogoUrlSuperAdmin(currentUser, company, url)
                                },
                                onUpdateOrganizationCode = { company, updatedName, updatedCode, onSaved ->
                                    companyViewModel.updateCompanySuperAdmin(
                                        actor = currentUser,
                                        company = company,
                                        updatedName = updatedName,
                                        updatedAddress = company.address,
                                        updatedPhone = company.contactPhone,
                                        updatedLogoPath = company.logoPath,
                                        isActive = company.effectiveActive,
                                        geofenceRequired = company.geofenceRequired,
                                        allowCompanySwitchWhenIdle = company.allowCompanySwitchWhenIdle,
                                        maxDevices = company.maxDevices,
                                        updatedCompanyCode = updatedCode,
                                        onSaved = onSaved
                                    )
                                },
                                verifiedCompanyName = verifiedCompanyName,
                                verifiedCompanyCode = verifiedCompanyCode,
                                registeredCompanyCount = if (isSuperAdmin) companyState.companies.size else 1,
                                activeBatteryAlertCount = batteryState.alerts.count { alert ->
                                    alert.status == BatteryAlertStatus.ACTIVE &&
                                        (isSuperAdmin || alert.companyId == currentUser.companyId ||
                                            alert.companyName.equals(currentUser.companyName, ignoreCase = true))
                                },
                                onOpenCompanyManagement = { showCompanyManagementSubView = true },
                                onOpenAdminAccountsManagement = {
                                    adminAccountsTargetCompanyId = null
                                    showAdminAccountsSubView = true
                                },
                                onOpenCentralBackup = {
                                    if (isSuperAdmin) showCentralBackupSubView = true
                                },
                                onOpenBatteryMonitoring = { showBatteryDashboardSubView = true },
                                onOpenDutyDeviceManagement = { showDutyDeviceManagementSubView = true },
                                onNavigateTab = { route ->
                                    if (route == "admin_housekeeping") adminHousekeepingSubTab = 0
                                    selectedRoute = route
                                },
                                onOpenDeveloperSettings = {
                                    if (isSuperAdmin) {
                                        showDeveloperSettings = true
                                    }
                                }
                            )

                            "admin_duty_photos" -> DutyPhotosPanel(
                                currentUser = currentUser,
                                modeConfig = modeState.modeConfig,
                                dutyPhotos = modeState.dutyPhotos,
                                allEmployees = uiState.allEmployees,
                                companyScopeFilter = selectedCompanyFilter,
                                onDownloadPhotoToUri = workplaceModeViewModel::downloadDutyPhotoToUri,
                                onSharePhoto = workplaceModeViewModel::shareDutyPhoto,
                                onDeletePhoto = { photo ->
                                    workplaceModeViewModel.deleteDutyPhoto(currentUser, photo)
                                },
                                onToggleGlobalSupervisorAccess = { enabled ->
                                    workplaceModeViewModel.setGlobalSupervisorDutyPhotoAccess(currentUser, enabled)
                                },
                                onToggleSupervisorPhotoPermission = { sup, granted ->
                                    workplaceModeViewModel.setSupervisorDutyPhotoPermission(currentUser, sup, granted)
                                }
                            )

                            "admin_housekeeping" -> AdminHousekeepingTab(
                                officeState = uiState,
                                hkState = hkState,
                                masterState = masterState,
                                masterOpsViewModel = masterOpsViewModel,
                                initialSubTab = adminHousekeepingSubTab,
                                onCreateZone = { qr, building, floor, wing, areaType, areaName ->
                                    housekeepingViewModel.createZone(currentUser.employeeCode, qr, building, floor, wing, areaType, areaName)
                                },
                                onAssignEmployee = { zoneId, empId, sched, shift ->
                                    housekeepingViewModel.assignEmployeeToZone(currentUser.employeeCode, currentUser.role, zoneId, empId, sched, shift)
                                },
                                onAssignFloorArea = { building, floorName, areaName, empId, sched, shift, replaceExisting, reason ->
                                    housekeepingViewModel.assignStaffToFloorArea(
                                        actorCode = currentUser.employeeCode,
                                        actorRole = currentUser.role,
                                        building = building,
                                        floorName = floorName,
                                        areaName = areaName,
                                        employeeId = empId,
                                        scheduleType = sched,
                                        shiftName = shift,
                                        replaceExisting = replaceExisting,
                                        reason = reason
                                    )
                                },
                                onTransferAssignment = { assignment, targetFloor, targetArea, reason ->
                                    housekeepingViewModel.transferFloorAssignment(
                                        actorCode = currentUser.employeeCode,
                                        actorRole = currentUser.role,
                                        assignment = assignment,
                                        targetFloorName = targetFloor,
                                        targetAreaName = targetArea,
                                        reason = reason
                                    )
                                },
                                onReassignEmployee = { assignment, newEmpId, reason ->
                                    housekeepingViewModel.reassignEmployee(currentUser.employeeCode, currentUser.role, assignment, newEmpId, reason)
                                },
                                onUnassignEmployee = { assignment ->
                                    housekeepingViewModel.unassign(currentUser.employeeCode, currentUser.role, assignment)
                                },
                                companyRequests = companyRequests,
                                onDecideOperationalRequest = viewModel::decideStaffOperationalRequest,
                                activeCompanyName = (activeScopedCompany?.name ?: verifiedCompanyName).ifBlank { "KV Workplace" },
                                onPreviewBulkQrFile = { uri, fileName, companyName ->
                                    housekeepingViewModel.previewBulkQrFile(
                                        actorRole = currentUser.role,
                                        uri = uri,
                                        fileName = fileName,
                                        defaultCompanyName = companyName
                                    )
                                },
                                onConfirmBulkQrImport = {
                                    housekeepingViewModel.confirmBulkQrImport(
                                        actorCode = currentUser.employeeCode,
                                        actorRole = currentUser.role
                                    )
                                },
                                onDismissBulkQrPreview = housekeepingViewModel::dismissBulkQrPreview,
                                onDownloadBulkQrTemplate = { companyName ->
                                    housekeepingViewModel.downloadBulkQrTemplate(
                                        actorRole = currentUser.role,
                                        companyName = companyName
                                    )
                                },
                                onExportBulkQrZip = { zones, companyName ->
                                    housekeepingViewModel.exportBulkQrZip(
                                        actorRole = currentUser.role,
                                        zones = zones,
                                        companyName = companyName
                                    )
                                },
                                onSaveBulkQrZipToUri = { uri, zones, companyName ->
                                    housekeepingViewModel.saveBulkQrZipToUri(
                                        actorRole = currentUser.role,
                                        uri = uri,
                                        zones = zones,
                                        companyName = companyName
                                    )
                                },
                                onExportBulkQrPdf = { zones, companyName ->
                                    housekeepingViewModel.exportBulkQrPdf(
                                        actorRole = currentUser.role,
                                        zones = zones,
                                        companyName = companyName
                                    )
                                },
                                onSaveBulkQrPdfToUri = { uri, zones, companyName ->
                                    housekeepingViewModel.saveBulkQrPdfToUri(
                                        actorRole = currentUser.role,
                                        uri = uri,
                                        zones = zones,
                                        companyName = companyName
                                    )
                                }
                            )

                            "admin_workforce" -> AdminWorkforceTab(
                                uiState = uiState,
                                profileState = profileState,
                                selectedCompanyFilter = selectedCompanyFilter,
                                globalSupervisorDutyPhotoAccess = modeState.modeConfig.supervisorDutyPhotoAccess,
                                onOpenMasterExcel = { showMasterStaffExcelSubView = true },
                                onUpdateSupervisorBuildings = { sup, buildings ->
                                    workplaceModeViewModel.updateSupervisorAuthorizedBuildings(currentUser, sup, buildings)
                                },
                                onToggleSupervisorPhotoPermission = { sup, granted ->
                                    workplaceModeViewModel.setSupervisorDutyPhotoPermission(currentUser, sup, granted)
                                },
                                onToggleAllowedApp = viewModel::toggleAllowedApp,
                                onAddAllowedApp = viewModel::addAllowedApp,
                                onRemoveAllowedApp = viewModel::removeAllowedApp,
                                onSaveSupervisor = { existingId, fullName, roleTitle, dept, phone, slot, window, contactType, gender, shiftName ->
                                    val targetCompId = if (isSuperAdmin) {
                                        activeScopedCompany?.id ?: activeCloudCompanyId
                                    } else {
                                        currentUser.companyId
                                    }
                                    viewModel.saveSupervisor(
                                        existingId = existingId,
                                        fullName = fullName,
                                        roleTitle = roleTitle,
                                        department = dept,
                                        phoneNumber = phone,
                                        shiftType = slot,
                                        shiftWindow = window,
                                        contactType = contactType,
                                        supervisorGender = gender,
                                        shiftName = shiftName,
                                        companyIdOverride = targetCompId
                                    )
                                },
                                onDeleteSupervisor = viewModel::deleteSupervisor,
                                onEnrollEmployee = viewModel::enrollEmployee,
                                onToggleEmployeeStatus = viewModel::toggleEmployeeStatus,
                                onUpdateOfficialProfile = { empId, fullName, designation, dept, company, location, phone, email, doj, supervisor, photoPath, onSaved ->
                                    profileViewModel.updateOfficialProfileByAdmin(
                                        admin = currentUser,
                                        targetEmployeeId = empId,
                                        fullName = fullName,
                                        designation = designation,
                                        department = dept,
                                        companyName = company,
                                        workLocation = location,
                                        contactNumber = phone,
                                        officialEmail = email,
                                        dateOfJoining = doj,
                                        reportingSupervisor = supervisor,
                                        photoPath = photoPath,
                                        onSaved = onSaved
                                    )
                                },
                                onSaveShiftRosterToUri = viewModel::saveShiftRosterToSafUri,
                                onShareShiftRoster = viewModel::exportAndShareShiftRoster,
                                onImportShiftRosterFromUri = viewModel::importShiftRosterFromUri,
                                onUpdateEmployeeShift = viewModel::updateEmployeeShift,
                                onGoogleAuthSuccess = {
                                    val targetCompId = if (isSuperAdmin) {
                                        activeScopedCompany?.id ?: activeCloudCompanyId
                                    } else {
                                        currentUser.companyId
                                    }
                                    val targetCompCode = activeScopedCompany?.companyCode ?: activeCloudCompanyMeta.first
                                    val targetCompName = activeScopedCompany?.name ?: activeCloudCompanyMeta.second
                                    viewModel.startLiveCloudSync(
                                        targetCompId,
                                        targetCompCode,
                                        targetCompName,
                                        portalRole = if (isSuperAdmin) "SUPER_ADMIN" else "ADMIN"
                                    )
                                    viewModel.forceCloudSyncNow(pushLocalFirst = true, companyIdOverride = targetCompId)
                                },
                                onGoogleAuthError = viewModel::showStatus,
                                onForceSyncNow = {
                                    val targetCompId = if (isSuperAdmin) {
                                        activeScopedCompany?.id ?: activeCloudCompanyId
                                    } else {
                                        currentUser.companyId
                                    }
                                    viewModel.forceCloudSyncNow(pushLocalFirst = true, companyIdOverride = targetCompId)
                                },
                                onDisconnectCloudSync = {
                                    viewModel.stopLiveCloudSync()
                                    viewModel.showStatus("Cloud Sync disconnected.")
                                }
                            )

                            else -> AdminComplianceReportsTab(
                                uiState = uiState,
                                hkState = hkState,
                                isSuperAdmin = isSuperAdmin,
                                onShareExcel = viewModel::exportAndShareExcel,
                                onShareCsv = viewModel::exportAndShareCsv,
                                onSaveExcelToUri = viewModel::saveExcelToSafUri,
                                onSaveCsvToUri = viewModel::saveCsvToSafUri,
                                onShareHousekeepingPdf = housekeepingViewModel::shareHousekeepingPdf,
                                onSaveHousekeepingPdfToUri = housekeepingViewModel::saveHousekeepingPdfToUri,
                                onShareShiftRoster = viewModel::exportAndShareShiftRoster,
                                onSaveShiftRosterToUri = viewModel::saveShiftRosterToSafUri,
                                onImportShiftRosterFromUri = viewModel::importShiftRosterFromUri
                            )
                        }
                    }
                    }
                }
            }
        }
    }

    if (showDeveloperSettings && isSuperAdmin) {
        AdminDeveloperSettingsDialog(
            uiState = uiState,
            isSuperAdmin = isSuperAdmin,
            onUpdateServerUrl = viewModel::updateServerUrl,
            onTestConnection = viewModel::testBackendConnection,
            onSyncNow = viewModel::syncNow,
            onDismiss = { showDeveloperSettings = false }
        )
    }

    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            employee = currentUser,
            isBusy = enterpriseState.isBusy,
            errorMessage = enterpriseState.errorMessage,
            onConfirm = { curr, newP, confP ->
                enterpriseViewModel.changeOwnPassword(currentUser, curr, newP, confP) {
                    showChangePasswordDialog = false
                }
            },
            onDismiss = { showChangePasswordDialog = false }
        )
    }
}
