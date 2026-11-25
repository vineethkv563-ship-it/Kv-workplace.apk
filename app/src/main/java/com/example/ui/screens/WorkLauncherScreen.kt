package com.example.ui.screens

import android.Manifest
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
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Message
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SupportAgent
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
import com.example.data.local.AllowedAppEntity
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.ShiftStatus
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.WorkAppKey
import com.example.device.DpcPolicyState
import com.example.device.KioskLauncherController
import com.example.device.KvDevicePolicyController
import com.example.device.WorkAppLauncher
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.SectionHeader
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
import com.example.ui.viewmodel.HousekeepingViewModel
import com.example.ui.viewmodel.OfficeOsUiState
import com.example.ui.viewmodel.OfficeOsViewModel
import com.example.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LauncherDockTab {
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
    dpcState: DpcPolicyState,
    onRequestLockTask: () -> Unit,
    onBeforeLaunchApprovedApp: () -> Unit,
    onRefreshDpcState: () -> Unit,
    onLogoutAndUnlock: () -> Unit,
    onEmergencyAdminUnlock: (adminId: String, adminPassword: String, onError: (String) -> Unit) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hkState by housekeepingViewModel.uiState.collectAsStateWithLifecycle()
    val profileState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    var activeTab by rememberSaveable { mutableStateOf(LauncherDockTab.HOME_APPS) }
    var showEmergencyUnlockDialog by rememberSaveable { mutableStateOf(false) }
    var autoActivatedSessionUserId by rememberSaveable { mutableStateOf<String?>(null) }
    var autoPinActivatedForUserId by rememberSaveable { mutableStateOf<String?>(null) }

    val homeRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshDpcState()
        // Immediately activate Screen Pinning / Lock Task right after the Default Home prompt finishes
        val uid = uiState.currentUser?.id
        if (uid != null && autoPinActivatedForUserId != uid) {
            autoPinActivatedForUserId = uid
            onRequestLockTask()
        }
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshDpcState()
    }

    // Automatically activate "Set Home" and "Pin Screen" upon Shift Login with zero extra clicks.
    // Guarded strictly once per logged-in user session so it NEVER loops or flickers.
    LaunchedEffect(uiState.isLoading, uiState.currentUser?.id) {
        val user = uiState.currentUser ?: return@LaunchedEffect
        if (uiState.isLoading) return@LaunchedEffect
        if (autoActivatedSessionUserId == user.id) return@LaunchedEffect
        autoActivatedSessionUserId = user.id

        if (!dpcState.isDefaultHomeLauncher) {
            val intent = KioskLauncherController.createRequestDefaultHomeIntent(context)
            runCatching { homeRoleLauncher.launch(intent) }
                .onFailure {
                    if (autoPinActivatedForUserId != user.id) {
                        autoPinActivatedForUserId = user.id
                        onRequestLockTask()
                    }
                }
        } else if (!dpcState.isLockTaskActive && autoPinActivatedForUserId != user.id) {
            autoPinActivatedForUserId = user.id
            onRequestLockTask()
        }
    }

    LaunchedEffect(uiState.statusBanner) {
        val message = uiState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusBanner()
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

    // Trap Back button inside the locked launcher so staff cannot escape to system Home screen
    BackHandler(enabled = true) {
        if (activeTab != LauncherDockTab.HOME_APPS) {
            activeTab = LauncherDockTab.HOME_APPS
        } else {
            viewModel.showStatus("KV Workplace Launcher is active. Use Shift Logout to end your session.")
        }
    }

    Scaffold(
        containerColor = ObsidianDeep,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            Surface(
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LauncherDockItem(
                        label = "Apps",
                        icon = if (activeTab == LauncherDockTab.HOME_APPS) Icons.Filled.Apps else Icons.Outlined.Apps,
                        selected = activeTab == LauncherDockTab.HOME_APPS,
                        testTag = "dock_apps",
                        onClick = { activeTab = LauncherDockTab.HOME_APPS }
                    )
                    LauncherDockItem(
                        label = "Floors",
                        icon = if (activeTab == LauncherDockTab.FLOORS) Icons.Filled.CleaningServices else Icons.Outlined.CleaningServices,
                        selected = activeTab == LauncherDockTab.FLOORS,
                        testTag = "dock_floors",
                        onClick = { activeTab = LauncherDockTab.FLOORS }
                    )
                    LauncherDockItem(
                        label = "Profile",
                        icon = if (activeTab == LauncherDockTab.PROFILE) Icons.Filled.Person else Icons.Outlined.Person,
                        selected = activeTab == LauncherDockTab.PROFILE,
                        testTag = "dock_profile",
                        onClick = { activeTab = LauncherDockTab.PROFILE }
                    )
                    LauncherDockItem(
                        label = "Calls",
                        icon = if (activeTab == LauncherDockTab.SUPERVISORS) Icons.Filled.SupportAgent else Icons.Outlined.SupportAgent,
                        selected = activeTab == LauncherDockTab.SUPERVISORS,
                        testTag = "dock_supervisors",
                        onClick = { activeTab = LauncherDockTab.SUPERVISORS }
                    )
                    LauncherDockItem(
                        label = "Shift",
                        icon = if (activeTab == LauncherDockTab.SHIFT_LOG) Icons.Filled.Schedule else Icons.Outlined.Schedule,
                        selected = activeTab == LauncherDockTab.SHIFT_LOG,
                        testTag = "dock_shift",
                        onClick = { activeTab = LauncherDockTab.SHIFT_LOG }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (activeTab) {
                LauncherDockTab.HOME_APPS -> WorkLauncherScreen(
                    uiState = uiState,
                    dpcState = dpcState,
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
                    onClockIn = viewModel::clockIn,
                    onToggleBreak = viewModel::toggleBreak,
                    onShiftLogout = onLogoutAndUnlock,
                    onOpenEmergencyUnlock = { showEmergencyUnlockDialog = true },
                    onAppLaunched = viewModel::logLauncherAppOpened,
                    onSupervisorCalled = viewModel::logSupervisorCall,
                    onShowMessage = viewModel::showStatus
                )

                LauncherDockTab.FLOORS -> {
                    uiState.currentUser?.let { staff ->
                        EmployeeHousekeepingTab(
                            employee = staff,
                            hkState = hkState,
                            nowMillis = uiState.nowMillis,
                            onScanQr = { payload, scanType ->
                                housekeepingViewModel.scanLocationQr(staff, payload, scanType)
                            },
                            onUpdateComplaintStatus = { complaintId, nextStatus, afterPhoto ->
                                housekeepingViewModel.updateComplaintProgress(staff, complaintId, nextStatus, afterPhoto)
                            },
                            onDismissWarning = housekeepingViewModel::clearWarning,
                            onShowMessage = housekeepingViewModel::showMessage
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
                    onBeforeLaunchApprovedApp = onBeforeLaunchApprovedApp,
                    onSupervisorCalled = viewModel::logSupervisorCall,
                    onShowMessage = viewModel::showStatus,
                    onToggleTelephonyMonitor = viewModel::toggleNativeTelephonyMonitor,
                    onPermissionResult = viewModel::refreshPhoneStatePermission,
                    onUpdateDialerMeta = viewModel::updateDialerMeta,
                    onStartWorkCallTimer = viewModel::startWorkCallSessionTimer,
                    onFinishWorkCallTimer = viewModel::finishWorkCallSessionTimer
                )

                LauncherDockTab.SHIFT_LOG -> EmployeeShiftScreen(
                    uiState = uiState,
                    onClockIn = viewModel::clockIn,
                    onToggleBreak = viewModel::toggleBreak,
                    onClockOut = onLogoutAndUnlock,
                    onSyncNow = viewModel::syncNow
                )
            }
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
    dpcState: DpcPolicyState,
    onRequestDefaultHome: () -> Unit,
    onRequestPinScreen: () -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onBeforeLaunchApprovedApp: () -> Unit,
    onClockIn: () -> Unit,
    onToggleBreak: () -> Unit,
    onShiftLogout: () -> Unit,
    onOpenEmergencyUnlock: () -> Unit,
    onAppLaunched: (AllowedAppEntity) -> Unit,
    onSupervisorCalled: (SupervisorDeploymentEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val user = uiState.currentUser ?: return
    val active = uiState.activeSession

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
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding(),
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
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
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
                        Button(
                            onClick = onShiftLogout,
                            enabled = !uiState.isBusy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("launcher_shift_logout_button")
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Shift Logout")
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
                                onBeforeLaunchApprovedApp()
                                val res = WorkAppLauncher.launchApprovedApp(context, app)
                                if (res.isSuccess) {
                                    onAppLaunched(app)
                                } else {
                                    onShowMessage(res.exceptionOrNull()?.message ?: "Unable to open ${app.displayName}.")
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

        // Direct-Call Supervisor Deployment Roster inside the Launcher (same layout as Page 1!)
        item(key = "supervisors_roster") {
            SupervisorShiftDeploymentCard(
                supervisors = activeSupervisors,
                onCallClick = { sup -> callSupervisor(sup) }
            )
        }

        item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(16.dp)) }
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
 * Dedicated post-login Supervisors page mirroring the 1st page's Supervisor Shift Deployment
 * direct-calling roster, plus optional work call-duration telemetry below.
 */
@Composable
private fun PostLoginSupervisorsPage(
    uiState: OfficeOsUiState,
    onBeforeLaunchApprovedApp: () -> Unit,
    onSupervisorCalled: (SupervisorDeploymentEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    onToggleTelephonyMonitor: (Boolean) -> Unit,
    onPermissionResult: () -> Unit,
    onUpdateDialerMeta: (category: String, direction: String) -> Unit,
    onStartWorkCallTimer: () -> Unit,
    onFinishWorkCallTimer: () -> Unit
) {
    val context = LocalContext.current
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

    fun triggerCall(supervisor: SupervisorDeploymentEntity) {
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

    var showCallTelemetry by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding()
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
                    .clickable { showCallTelemetry = false }
                    .testTag("post_login_supervisors_tab"),
                shape = RoundedCornerShape(12.dp),
                color = if (!showCallTelemetry) CobaltBright else ObsidianSurface,
                border = BorderStroke(1.dp, if (!showCallTelemetry) CobaltBright else ObsidianBorder)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Shift Supervisors",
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
                    .clickable { showCallTelemetry = true }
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
                item {
                    SupervisorShiftDeploymentCard(
                        supervisors = activeSupervisors,
                        onCallClick = { sup -> triggerCall(sup) }
                    )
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
