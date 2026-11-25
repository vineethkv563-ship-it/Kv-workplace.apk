package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationOn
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
import com.example.data.local.UserRole
import com.example.device.KioskLauncherController
import com.example.ui.components.StatusPill
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.viewmodel.HousekeepingViewModel
import com.example.ui.viewmodel.OfficeOsViewModel
import com.example.ui.viewmodel.ProfileViewModel

private data class NavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val adminDestinations = listOf(
    NavDestination("admin_overview", "Overview", Icons.Filled.AdminPanelSettings, Icons.Outlined.AdminPanelSettings),
    NavDestination("admin_housekeeping", "Floors", Icons.Filled.CleaningServices, Icons.Outlined.CleaningServices),
    NavDestination("admin_workforce", "Control", Icons.Filled.Groups, Icons.Outlined.Groups),
    NavDestination("admin_location", "Location", Icons.Filled.LocationOn, Icons.Outlined.LocationOn),
    NavDestination("admin_reports", "Reports", Icons.Filled.Assessment, Icons.Outlined.Assessment)
)

/**
 * MainActivity App Shell:
 * - Signed Out -> AuthScreen (Staff / Supervisor / Admin + Supervisor Shift Deployment direct call)
 * - Signed In as EMPLOYEE -> Launches dedicated singleTask WorkLauncherActivity once (zero flicker loop)
 * - Signed In as SUPERVISOR -> Dedicated Supervisor Walkthrough, Complaint Verification & Floor Presence Dashboard
 * - Signed In as ADMIN -> Full KV Workplace Admin Command Center with Housekeeping, App Control & Employee Profiles
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeOsAppShell(
    viewModel: OfficeOsViewModel,
    housekeepingViewModel: HousekeepingViewModel,
    profileViewModel: ProfileViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hkState by housekeepingViewModel.uiState.collectAsStateWithLifecycle()
    val profileState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = context as? Activity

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
            context.startActivity(Intent.createChooser(shareIntent, "Share Housekeeping PDF Report"))
        }
        housekeepingViewModel.consumeShareIntent()
    }

    val currentUser = uiState.currentUser
    var launchedWorkLauncher by remember { mutableStateOf(false) }

    // One-shot transition to dedicated singleTask WorkLauncherActivity on Staff login.
    // We NEVER disable WorkLauncherActivity's CATEGORY_HOME component so Android never revokes ROLE_HOME.
    LaunchedEffect(uiState.isLoading, currentUser?.id, currentUser?.role) {
        if (!uiState.isLoading && activity != null) {
            if (currentUser != null && currentUser.role == UserRole.EMPLOYEE) {
                if (!launchedWorkLauncher) {
                    launchedWorkLauncher = true
                    KioskLauncherController.openWorkLauncher(activity)
                }
            } else {
                launchedWorkLauncher = false
            }
        }
    }

    if (uiState.isLoading || (currentUser != null && currentUser.role == UserRole.EMPLOYEE)) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator()
                if (currentUser?.role == UserRole.EMPLOYEE) {
                    Text(
                        text = "Opening KV Workplace Launcher...",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
        return
    }

    if (currentUser == null) {
        val isCurrentlyDefaultHome = remember(uiState.preferences.activeUserId) {
            KioskLauncherController.isDefaultHomeLauncher(context)
        }
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { _ ->
            AuthScreen(
                uiState = uiState,
                isDefaultHomeLauncher = isCurrentlyDefaultHome,
                onSwitchToPersonalHome = {
                    if (!KioskLauncherController.openSystemHomeChooserSettings(context)) {
                        viewModel.showStatus("Open Android Settings -> Default Apps -> Home App to switch back.")
                    }
                },
                onSignIn = { id, pwd, role -> viewModel.signIn(id, pwd, role) },
                onSavedShiftLogin = viewModel::shiftLoginSavedStaff,
                onForgetSavedStaff = viewModel::forgetSavedStaffAccount,
                onSupervisorDirectCallLogged = viewModel::logSupervisorCall,
                onShowMessage = viewModel::showStatus,
                onUpdateServerUrl = viewModel::updateServerUrl,
                onTestConnection = viewModel::testBackendConnection,
                onClearError = viewModel::clearAuthError
            )
        }
        return
    }

    // Dedicated Supervisor Walkthrough & Complaint Dashboard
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
                                    text = "Supervisor Dashboard",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "${currentUser.employeeCode} • ${currentUser.fullName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        StatusPill(
                            label = "SUPERVISOR",
                            containerColor = EmeraldSoft,
                            contentColor = EmeraldLive
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = viewModel::signOut,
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
            SupervisorDashboardScreen(
                officeState = uiState,
                hkState = hkState,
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
                onShowMessage = housekeepingViewModel::showMessage,
                modifier = Modifier.padding(innerPadding)
            )
        }
        return
    }

    // Admin Command Center
    var selectedRoute by rememberSaveable(currentUser.id) {
        mutableStateOf(adminDestinations.first().route)
    }

    BackHandler(enabled = selectedRoute != adminDestinations.first().route) {
        selectedRoute = adminDestinations.first().route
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
                                    text = "KV Workplace",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Admin Command Center",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        StatusPill(
                            label = "ADMIN",
                            containerColor = CobaltContainer,
                            contentColor = CobaltPrimary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        IconButton(
                            onClick = viewModel::signOut,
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
                if (!useRail) {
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
                                label = { Text(dest.label) },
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
                if (useRail) {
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

                Box(modifier = Modifier.weight(1f)) {
                    when (selectedRoute) {
                        "admin_overview" -> AdminOverviewTab(
                            uiState = uiState,
                            onSyncNow = viewModel::syncNow
                        )

                        "admin_housekeeping" -> AdminHousekeepingTab(
                            officeState = uiState,
                            hkState = hkState,
                            onCreateZone = { qr, building, floor, wing, areaType, areaName ->
                                housekeepingViewModel.createZone(currentUser.employeeCode, qr, building, floor, wing, areaType, areaName)
                            },
                            onAssignEmployee = { zoneId, empId, sched, shift ->
                                housekeepingViewModel.assignEmployeeToZone(currentUser.employeeCode, currentUser.role, zoneId, empId, sched, shift)
                            },
                            onReassignEmployee = { assignment, newEmpId, reason ->
                                housekeepingViewModel.reassignEmployee(currentUser.employeeCode, currentUser.role, assignment, newEmpId, reason)
                            },
                            onUnassignEmployee = { assignment ->
                                housekeepingViewModel.unassign(currentUser.employeeCode, currentUser.role, assignment)
                            }
                        )

                        "admin_workforce" -> AdminWorkforceTab(
                            uiState = uiState,
                            profileState = profileState,
                            onToggleAllowedApp = viewModel::toggleAllowedApp,
                            onAddAllowedApp = viewModel::addAllowedApp,
                            onRemoveAllowedApp = viewModel::removeAllowedApp,
                            onSaveSupervisor = viewModel::saveSupervisor,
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
                            onUpdateEmployeeShift = viewModel::updateEmployeeShift
                        )

                        "admin_location" -> AdminLocationTab(
                            uiState = uiState,
                            onCaptureAdminAudit = viewModel::captureAdminLocationAudit,
                            onUpdateGeofence = viewModel::updateGeofenceSite
                        )

                        else -> AdminComplianceReportsTab(
                            uiState = uiState,
                            hkState = hkState,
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
