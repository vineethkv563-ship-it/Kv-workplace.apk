package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.AssignmentInd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintPriority
import com.example.data.local.ComplaintStatus
import com.example.data.local.DailyShiftRosterEntity
import com.example.data.local.DutyPhotoEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.HousekeepingCatalog
import com.example.data.local.HousekeepingZoneEntity
import com.example.data.local.QrScanLogEntity
import com.example.data.local.UserRole
import com.example.device.PhotoStorageManager
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfficeCard
import com.example.ui.components.PhotoEvidenceThumbnail
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryFormatters
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.JetBrainsMonoFontFamily
import androidx.compose.material.icons.outlined.CalendarMonth
import com.example.ui.viewmodel.EnterprisePortalUiState
import com.example.ui.viewmodel.EnterprisePortalViewModel
import com.example.ui.viewmodel.HousekeepingUiState
import com.example.ui.viewmodel.MasterOpsUiState
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsUiState
import com.example.ui.viewmodel.WorkplaceModeUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.runtime.LaunchedEffect
import com.example.data.local.BatteryAlertStatus
import com.example.data.local.MovementAlertStatus
import com.example.device.WorkAppLauncher
import com.example.ui.viewmodel.BatteryMonitoringUiState
import com.example.ui.viewmodel.BatteryMonitoringViewModel

@Composable
fun SupervisorDashboardScreen(
    officeState: OfficeOsUiState,
    hkState: HousekeepingUiState,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel,
    modeState: WorkplaceModeUiState,
    enterpriseState: EnterprisePortalUiState = EnterprisePortalUiState(),
    enterpriseViewModel: EnterprisePortalViewModel? = null,
    batteryState: BatteryMonitoringUiState = BatteryMonitoringUiState(),
    batteryViewModel: BatteryMonitoringViewModel? = null,
    onDownloadDutyPhoto: (DutyPhotoEntity, Uri) -> Unit,
    onShareDutyPhoto: (DutyPhotoEntity) -> Unit,
    onSubmitComplaint: (
        zoneId: String,
        category: String,
        description: String,
        priority: String,
        beforePhotoPath: String?,
        overrideEmployeeId: String?
    ) -> Unit,
    onReviewComplaint: (complaintId: String, approve: Boolean, remarks: String) -> Unit,
    onReassignComplaint: (complaintId: String, newEmployeeId: String?, requestOnly: Boolean) -> Unit,
    onVerifyStaffPresence: (QrScanLogEntity) -> Unit,
    companyRequests: List<com.example.data.remote.SyncedStaffRequestRecord> = emptyList(),
    onDecideOperationalRequest: (String, String, String) -> Unit = { _, _, _ -> },
    onTerminateOverdueSession: (attendanceSessionId: String, employeeId: String) -> Unit = { _, _ -> },
    onReconcileOverdueShifts: () -> Unit = {},
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val supervisor = officeState.currentUser ?: return
    var selectedTab by rememberSaveable { mutableIntStateOf(1) }
    var highlightedMovementStaffId by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedFloorName by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedStaffId by rememberSaveable { mutableStateOf<String?>(null) }
    var includeInactiveStaff by rememberSaveable { mutableStateOf(false) }

    // Periodically reconcile active staff sessions past shift end into Room so Supervisor
    // live alerts and historical records stay automatically synchronized.
    androidx.compose.runtime.LaunchedEffect(
        supervisor.id,
        officeState.allAttendance.size,
        officeState.nowMillis / 60_000L
    ) {
        onReconcileOverdueShifts()
    }

    val overdueStaffItems = remember(
        officeState.allEmployees,
        officeState.allAttendance,
        officeState.overdueShiftRecords,
        officeState.nowMillis / 30_000L,
        supervisor.companyName
    ) {
        com.example.device.OverdueShiftMonitorEngine.mergeLiveAndHistoricalRecords(
            employees = officeState.allEmployees,
            attendanceSessions = officeState.allAttendance,
            persistedRecords = officeState.overdueShiftRecords,
            nowMillis = officeState.nowMillis,
            companyNameFilter = supervisor.companyName
        )
    }
    val activeOverdueStaff = remember(overdueStaffItems) {
        overdueStaffItems.filter { it.isCurrentlyActive }
    }

    val staffPool = remember(officeState.allEmployees, supervisor) {
        officeState.allEmployees.filter {
            it.role == UserRole.EMPLOYEE &&
                it.isActive &&
                it.companyName.equals(supervisor.companyName, ignoreCase = true)
        }
    }

    val buildings = remember(officeState.allEmployees, hkState.zones, masterState.dailyShiftRosters) {
        buildList {
            add("All Buildings")
            addAll(
                (officeState.allEmployees.map { it.buildingName } +
                    hkState.zones.map { it.building } +
                    masterState.dailyShiftRosters.map { it.buildingName } +
                    HousekeepingCatalog.buildings)
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
            )
        }
    }
    var selectedBuilding by rememberSaveable(buildings) { mutableStateOf(buildings.first()) }

    val floorGroups = remember(
        masterState.floors,
        masterState.areas,
        officeState.allEmployees,
        hkState.assignments,
        officeState.allAttendance,
        masterState.movementAlerts,
        masterState.dailyShiftRosters,
        selectedBuilding,
        supervisor.companyName,
        includeInactiveStaff,
        officeState.nowMillis / 60_000L
    ) {
        masterOpsViewModel.repository.buildFloorStaffGroups(
            floors = masterState.floors,
            areas = masterState.areas,
            employees = officeState.allEmployees,
            assignments = hkState.assignments,
            attendanceSessions = officeState.allAttendance,
            movementAlerts = masterState.movementAlerts,
            nowMillis = officeState.nowMillis,
            buildingFilter = selectedBuilding.takeUnless { it == "All Buildings" },
            companyFilter = supervisor.companyName,
            dailyRosters = masterState.dailyShiftRosters,
            includeInactive = includeInactiveStaff
        )
    }

    val activeMovementAlerts = remember(masterState.movementAlerts) {
        masterState.movementAlerts.filter {
            it.status in setOf(
                MovementAlertStatus.MOVEMENT_ALERT,
                MovementAlertStatus.ACKNOWLEDGED,
                MovementAlertStatus.ESCALATED
            )
        }
    }
    val earlyLogoutNotifications = remember(masterState.notifications) {
        masterState.notifications.filter {
            it.targetRole == UserRole.SUPERVISOR &&
                (it.title.contains("Early", ignoreCase = true) || it.message.contains("9h", ignoreCase = true))
        }
    }

    // Battery alerts strictly scoped to this Supervisor's company and authorized staff
    val supervisorBatteryAlerts = remember(batteryState.alerts, supervisor, staffPool) {
        val authorizedStaffIds = staffPool.map { it.id }.toSet()
        batteryState.alerts.filter { alert ->
            val sameCompany = alert.companyId == supervisor.companyId ||
                alert.companyName.equals(supervisor.companyName, ignoreCase = true)
            val assignedMatch = alert.supervisorCode.isBlank() ||
                alert.supervisorCode.equals(supervisor.employeeCode, ignoreCase = true) ||
                alert.employeeId in authorizedStaffIds
            sameCompany && assignedMatch
        }
    }
    val activeBatteryAlerts = remember(supervisorBatteryAlerts) {
        supervisorBatteryAlerts.filter { it.status == BatteryAlertStatus.ACTIVE }
    }

    // Handle notification tap deep-link directly to Staff Movement Alerts / corresponding staff details
    LaunchedEffect(masterState.deepLinkMovementStaffId) {
        val staffId = masterState.deepLinkMovementStaffId
        if (!staffId.isNullOrBlank()) {
            highlightedMovementStaffId = staffId
            selectedTab = 2
            masterOpsViewModel.clearDeepLinks()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Dashboard-level active Movement Alert banner (visible across all tabs whenever an alert is active)
        if (activeMovementAlerts.isNotEmpty() && selectedTab != 2) {
            val topAlert = activeMovementAlerts.first()
            Surface(
                color = CrimsonSoft,
                border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("supervisor_dashboard_movement_alert_banner"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = "Active movement alert",
                            tint = CrimsonAlert,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "STAFF MOVEMENT ALERT (${activeMovementAlerts.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = CrimsonAlert
                            )
                            Text(
                                text = "${topAlert.employeeName} (${topAlert.employeeCode}) • ${topAlert.floorName} ${topAlert.areaName} • ${topAlert.inactivityMinutes}m",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            highlightedMovementStaffId = topAlert.employeeId
                            selectedTab = 2
                        },
                        modifier = Modifier.testTag("supervisor_banner_open_alerts_button")
                    ) {
                        Text("Review", color = CrimsonAlert, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Dashboard-level active Battery Alert banner for Supervisor
        if (activeBatteryAlerts.isNotEmpty() && selectedTab != 7) {
            val topBat = activeBatteryAlerts.first()
            Surface(
                color = AmberSoft,
                border = BorderStroke(1.dp, AmberShift.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("supervisor_dashboard_battery_alert_banner"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BatteryAlert,
                            contentDescription = "Active battery alert",
                            tint = CrimsonAlert,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "UNAUTHORIZED APP BATTERY ALERT (${activeBatteryAlerts.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = CrimsonAlert
                            )
                            Text(
                                text = "${topBat.employeeName} (${topBat.employeeCode}) • ${topBat.appName} • ${topBat.displayBatteryValue} (${topBat.foregroundMinutes}m)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    TextButton(
                        onClick = { selectedTab = 7 },
                        modifier = Modifier.testTag("supervisor_banner_open_battery_alerts")
                    ) {
                        Text("Review", color = CrimsonAlert, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        val pendingCompanyRequests = remember(companyRequests) {
            companyRequests.filter { it.status == com.example.data.remote.StaffRequestStatus.PENDING }
        }
        if (pendingCompanyRequests.isNotEmpty() && selectedTab != 9) {
            val topReq = pendingCompanyRequests.first()
            Surface(
                color = AmberSoft,
                border = BorderStroke(1.dp, AmberShift.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("supervisor_pending_requests_banner"),
                shape = RoundedCornerShape(12.dp)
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
                            text = "LIVE STAFF REQUESTS (${pendingCompanyRequests.size} PENDING)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = AmberShift
                        )
                        Text(
                            text = "${topReq.employeeName} (${topReq.employeeCode}) • ${com.example.data.remote.StaffRequestType.displayLabel(topReq.requestType)}: ${topReq.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2
                        )
                    }
                    TextButton(
                        onClick = { selectedTab = 9 },
                        modifier = Modifier.testTag("supervisor_open_requests_banner_btn")
                    ) {
                        Text("Review", color = AmberShift, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Highlighted Supervisor Alert Banner: Staff Not Logged Out After Shift
        if (activeOverdueStaff.isNotEmpty() && selectedTab != 10) {
            val topOverdue = activeOverdueStaff.first()
            Surface(
                color = CrimsonSoft,
                border = BorderStroke(1.5.dp, CrimsonAlert.copy(alpha = 0.75f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("supervisor_overdue_shift_alert_banner"),
                shape = RoundedCornerShape(12.dp)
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
                            text = "STAFF NOT LOGGED OUT AFTER SHIFT (${activeOverdueStaff.size})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = CrimsonAlert
                        )
                        Text(
                            text = "${topOverdue.employeeName} (${topOverdue.employeeCode}) • ${topOverdue.designation} • Overdue ${com.example.device.ShiftAutoExitEngine.formatOverdueDuration(topOverdue.overdueDurationMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2
                        )
                    }
                    TextButton(
                        onClick = { selectedTab = 10 },
                        modifier = Modifier.testTag("supervisor_open_overdue_banner_btn")
                    ) {
                        Text("Inspect", color = CrimsonAlert, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        val resolvedTabIndex = if (enterpriseViewModel == null && selectedTab > 6) {
            (selectedTab - 1).coerceAtLeast(0)
        } else {
            selectedTab
        }
        ScrollableTabRow(
            selectedTabIndex = resolvedTabIndex,
            edgePadding = 8.dp
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Shift Roster") },
                icon = { Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_roster")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Floor Staff Details") },
                icon = { Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_floor_staff_details")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = {
                    val badgeCount = activeMovementAlerts.size
                    Text(if (badgeCount > 0) "Movement Alerts ($badgeCount)" else "Movement Alerts")
                },
                icon = { Icon(Icons.Outlined.DirectionsWalk, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_movement_alerts")
            )
            Tab(
                selected = selectedTab == 3,
                onClick = { selectedTab = 3 },
                text = { Text("Duty Photos") },
                icon = { Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_duty_photos")
            )
            Tab(
                selected = selectedTab == 4,
                onClick = { selectedTab = 4 },
                text = { Text("Walkthrough") },
                icon = { Icon(Icons.Outlined.ReportProblem, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_walkthrough")
            )
            Tab(
                selected = selectedTab == 5,
                onClick = { selectedTab = 5 },
                text = {
                    val verifyCount = hkState.complaints.count {
                        it.status == ComplaintStatus.VERIFICATION_PENDING || it.status == ComplaintStatus.COMPLETED
                    }
                    Text(if (verifyCount > 0) "Verify ($verifyCount)" else "Verify")
                },
                icon = { Icon(Icons.Outlined.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_verify")
            )
            if (enterpriseViewModel != null) {
                Tab(
                    selected = selectedTab == 6,
                    onClick = { selectedTab = 6 },
                    text = { Text("Weekly Roster") },
                    icon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("supervisor_tab_weekly_roster")
                )
            }
            Tab(
                selected = selectedTab == 7,
                onClick = { selectedTab = 7 },
                text = {
                    val batCount = activeBatteryAlerts.size
                    Text(if (batCount > 0) "Battery Alerts ($batCount)" else "Battery Alerts")
                },
                icon = { Icon(Icons.Outlined.BatteryAlert, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_battery_alerts")
            )
            Tab(
                selected = selectedTab == 8,
                onClick = { selectedTab = 8 },
                text = { Text("Shift Report") },
                icon = { Icon(Icons.Outlined.Verified, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_shift_report")
            )
            Tab(
                selected = selectedTab == 9,
                onClick = { selectedTab = 9 },
                text = {
                    val reqCount = pendingCompanyRequests.size
                    Text(if (reqCount > 0) "Requests ($reqCount)" else "Requests")
                },
                icon = { Icon(Icons.Outlined.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("supervisor_tab_staff_requests")
            )
            Tab(
                selected = selectedTab == 10,
                onClick = { selectedTab = 10 },
                text = {
                    val overdueCount = activeOverdueStaff.size
                    Text(
                        text = if (overdueCount > 0) "Not Logged Out ($overdueCount)" else "Not Logged Out",
                        color = if (overdueCount > 0) CrimsonAlert else Color.Unspecified,
                        fontWeight = if (overdueCount > 0) FontWeight.Bold else FontWeight.Normal
                    )
                },
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.ReportProblem,
                        contentDescription = "Staff not logged out after shift",
                        tint = if (activeOverdueStaff.isNotEmpty()) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                },
                modifier = Modifier.testTag("supervisor_tab_not_logged_out")
            )
        }

        when (selectedTab) {
            10 -> SupervisorOverdueShiftPanel(
                items = overdueStaffItems,
                onCallStaff = { phone, name ->
                    val res = WorkAppLauncher.openPhoneDialer(context, phone, name)
                    onShowMessage(
                        res.fold(
                            onSuccess = { "Opening dialer for $name ($phone)..." },
                            onFailure = { it.message ?: "Unable to open phone dialer." }
                        )
                    )
                },
                onTerminateSession = onTerminateOverdueSession
            )

            9 -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    com.example.ui.components.ApproverStaffRequestsCard(
                        requests = companyRequests,
                        onDecideRequest = onDecideOperationalRequest
                    )
                }
            }

            8 -> SupervisorShiftReportTab(
                supervisor = supervisor,
                masterState = masterState,
                masterOpsViewModel = masterOpsViewModel
            )

            7 -> SupervisorBatteryAlertsTab(
                supervisor = supervisor,
                alerts = supervisorBatteryAlerts,
                onAcknowledge = { alertId ->
                    batteryViewModel?.updateAlertStatus(supervisor, alertId, BatteryAlertStatus.ACKNOWLEDGED)
                },
                onResolve = { alertId ->
                    batteryViewModel?.updateAlertStatus(supervisor, alertId, BatteryAlertStatus.RESOLVED)
                }
            )

            6 -> if (enterpriseViewModel != null) {
                SupervisorWeeklyRosterScreen(
                    actor = supervisor,
                    officeState = officeState,
                    enterpriseState = enterpriseState,
                    enterpriseViewModel = enterpriseViewModel
                )
            }

            0 -> SupervisorShiftRosterScreen(
                supervisor = supervisor,
                officeState = officeState,
                masterState = masterState,
                masterOpsViewModel = masterOpsViewModel
            )

            1 -> SupervisorFloorStaffDetailsScreen(
                floorGroups = floorGroups,
                buildings = buildings,
                selectedBuilding = selectedBuilding,
                onSelectBuilding = { selectedBuilding = it },
                includeInactive = includeInactiveStaff,
                onToggleIncludeInactive = { includeInactiveStaff = it },
                focusedFloorName = focusedFloorName,
                focusedStaffId = focusedStaffId,
                onClearFocus = {
                    focusedFloorName = null
                    focusedStaffId = null
                },
                onInspectAlertStaff = { empId ->
                    highlightedMovementStaffId = empId
                    selectedTab = 2
                },
                onCallStaff = { phone, name ->
                    val res = WorkAppLauncher.openPhoneDialer(context, phone, name)
                    onShowMessage(
                        res.fold(
                            onSuccess = { "Opening dialer for $name ($phone)..." },
                            onFailure = { it.message ?: "Unable to open phone dialer." }
                        )
                    )
                }
            )

            2 -> SupervisorMovementAlertsScreen(
                alerts = masterState.movementAlerts,
                earlyLogoutNotifications = earlyLogoutNotifications,
                highlightedStaffId = highlightedMovementStaffId,
                onActOnAlert = { alertId, newStatus, remarks ->
                    masterOpsViewModel.actOnMovementAlert(supervisor, alertId, newStatus, remarks)
                },
                onOpenStaffFloorDetails = { floorName, empId ->
                    focusedFloorName = floorName
                    focusedStaffId = empId
                    selectedTab = 1
                }
            )

            3 -> DutyPhotosPanel(
                currentUser = supervisor,
                modeConfig = modeState.modeConfig,
                dutyPhotos = modeState.dutyPhotos,
                allEmployees = officeState.allEmployees,
                onDownloadPhotoToUri = onDownloadDutyPhoto,
                onSharePhoto = onShareDutyPhoto
            )

            4 -> SupervisorWalkthroughReportTab(
                supervisor = supervisor,
                hkState = hkState,
                staffPool = staffPool,
                nowMillis = officeState.nowMillis,
                onSubmitComplaint = onSubmitComplaint,
                onShowMessage = onShowMessage
            )

            else -> SupervisorVerifyComplaintsTab(
                hkState = hkState,
                staffPool = staffPool,
                nowMillis = officeState.nowMillis,
                onReviewComplaint = onReviewComplaint,
                onReassignComplaint = onReassignComplaint
            )
        }
    }
}

@Composable
private fun SupervisorWalkthroughReportTab(
    supervisor: EmployeeEntity,
    hkState: HousekeepingUiState,
    staffPool: List<EmployeeEntity>,
    nowMillis: Long,
    onSubmitComplaint: (String, String, String, String, String?, String?) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val zones = hkState.zones.filter { it.isActive }

    val buildings = remember(zones) { zones.map { it.building }.distinct().ifEmpty { HousekeepingCatalog.buildings } }
    var selectedBuilding by rememberSaveable(buildings) { mutableStateOf(buildings.firstOrNull().orEmpty()) }
    val floors = remember(zones, selectedBuilding) {
        zones.filter { it.building == selectedBuilding }.map { it.floorName }.distinct()
    }
    var selectedFloor by rememberSaveable(floors) { mutableStateOf(floors.lastOrNull().orEmpty()) }
    if (selectedFloor !in floors && floors.isNotEmpty()) selectedFloor = floors.first()

    val wings = remember(zones, selectedBuilding, selectedFloor) {
        zones.filter { it.building == selectedBuilding && it.floorName == selectedFloor }.map { it.wing }.distinct()
    }
    var selectedWing by rememberSaveable(wings) { mutableStateOf(wings.firstOrNull().orEmpty()) }
    if (selectedWing !in wings && wings.isNotEmpty()) selectedWing = wings.first()

    val areasInSelection = remember(zones, selectedBuilding, selectedFloor, selectedWing) {
        zones.filter { it.building == selectedBuilding && it.floorName == selectedFloor && it.wing == selectedWing }
    }
    var selectedZoneId by rememberSaveable(areasInSelection) { mutableStateOf(areasInSelection.firstOrNull()?.id.orEmpty()) }
    if (areasInSelection.none { it.id == selectedZoneId } && areasInSelection.isNotEmpty()) {
        selectedZoneId = areasInSelection.first().id
    }
    val selectedZone: HousekeepingZoneEntity? = areasInSelection.firstOrNull { it.id == selectedZoneId }

    val autoAssigned = remember(hkState.assignments, selectedZoneId) {
        hkState.assignments.filter { it.zoneId == selectedZoneId && it.isActive }
    }

    var selectedCategory by rememberSaveable { mutableStateOf(HousekeepingCatalog.categories.first()) }
    var selectedPriority by rememberSaveable { mutableStateOf(ComplaintPriority.HIGH) }
    var description by rememberSaveable { mutableStateOf("") }
    var beforePhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var overrideStaffId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (saved && uri != null) {
            val stored = PhotoStorageManager.persistCompressedPhoto(context, uri, "before")
            if (stored != null) {
                beforePhotoPath = stored
                onShowMessage("Complaint photograph captured securely.")
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val (uri, _) = PhotoStorageManager.createTempCameraCaptureUri(context, "complaint")
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            onShowMessage("Camera permission denied. Use Upload Photo from gallery instead.")
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val stored = PhotoStorageManager.persistCompressedPhoto(context, uri, "before")
            if (stored != null) {
                beforePhotoPath = stored
                onShowMessage("Complaint photograph attached.")
            }
        }
    }

    fun launchCamera() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            val (uri, _) = PhotoStorageManager.createTempCameraCaptureUri(context, "complaint")
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Floor Walkthrough Complaint",
                subtitle = "Reported by ${supervisor.fullName} (${supervisor.employeeCode}) • ${TelemetryFormatters.formatDateTime(nowMillis)}"
            )
        }

        // Location Selection Card
        item {
            OfficeCard {
                Text("1. Select Building, Floor, Wing & Area", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))

                Text("Building", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    buildings.forEach { b ->
                        FilterChip(
                            selected = selectedBuilding == b,
                            onClick = { selectedBuilding = b },
                            label = { Text(b) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text("Floor", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    floors.forEach { f ->
                        FilterChip(
                            selected = selectedFloor == f,
                            onClick = { selectedFloor = f },
                            label = { Text(f) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text("Wing", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    wings.forEach { w ->
                        FilterChip(
                            selected = selectedWing == w,
                            onClick = { selectedWing = w },
                            label = { Text(w) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text("Specific Area", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    areasInSelection.forEach { z ->
                        FilterChip(
                            selected = selectedZoneId == z.id,
                            onClick = { selectedZoneId = z.id },
                            label = { Text("${z.areaName} (${z.qrCode})") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (autoAssigned.isNotEmpty()) EmeraldSoft else AmberSoft,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AssignmentInd,
                            contentDescription = null,
                            tint = if (autoAssigned.isNotEmpty()) EmeraldLive else AmberShift,
                            modifier = Modifier.size(18.dp)
                        )
                        val autoText = if (autoAssigned.isNotEmpty()) {
                            "Auto-Assigned Staff: " + autoAssigned.joinToString { "${it.employeeCode} (${it.employeeName})" }
                        } else {
                            "No staff assigned to ${selectedZone?.displayLocation ?: "this area"} — select override below or Admin will assign."
                        }
                        Text(
                            text = autoText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (autoAssigned.isNotEmpty()) EmeraldLive else AmberShift
                        )
                    }
                }
            }
        }

        // Complaint Details & Photo Upload Card
        item {
            OfficeCard {
                Text("2. Complaint Details & Evidence Photo", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))

                Text("Category", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HousekeepingCatalog.categories.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("Priority & Target SLA", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ComplaintPriority.all.forEach { p ->
                        FilterChip(
                            selected = selectedPriority == p,
                            onClick = { selectedPriority = p },
                            label = { Text("$p (${ComplaintPriority.slaMinutes(p)}m)") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Cleaning Requirement Description") },
                    placeholder = { Text("e.g., Gents restroom floor wet, mirror & sink cleaning required.") },
                    minLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("complaint_description_input")
                )

                Spacer(modifier = Modifier.height(12.dp))
                Text("Before-Cleaning Photograph", style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { launchCamera() },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("capture_complaint_photo_button")
                    ) {
                        Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Camera")
                    }
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("upload_complaint_photo_button")
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Upload Photo")
                    }
                }

                if (!beforePhotoPath.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PhotoEvidenceThumbnail(photoPath = beforePhotoPath, label = "Before Photo")
                        TextButton(onClick = { beforePhotoPath = null }) {
                            Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Remove")
                        }
                    }
                }

                if (staffPool.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Optional Direct Staff Override (defaults to Floor Assignment)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = overrideStaffId == null,
                            onClick = { overrideStaffId = null },
                            label = { Text("Auto-Assign") }
                        )
                        staffPool.forEach { staff ->
                            FilterChip(
                                selected = overrideStaffId == staff.id,
                                onClick = { overrideStaffId = staff.id },
                                label = { Text("${staff.employeeCode} • ${staff.fullName.substringBefore(' ')}") }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = {
                        if (selectedZoneId.isNotBlank()) {
                            onSubmitComplaint(
                                selectedZoneId,
                                selectedCategory,
                                description,
                                selectedPriority,
                                beforePhotoPath,
                                overrideStaffId
                            )
                            description = ""
                            beforePhotoPath = null
                            overrideStaffId = null
                        }
                    },
                    enabled = selectedZoneId.isNotBlank() && description.isNotBlank() && !hkState.isBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("supervisor_submit_complaint_button")
                ) {
                    Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Submit Complaint to Housekeeping")
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun SupervisorVerifyComplaintsTab(
    hkState: HousekeepingUiState,
    staffPool: List<EmployeeEntity>,
    nowMillis: Long,
    onReviewComplaint: (String, Boolean, String) -> Unit,
    onReassignComplaint: (String, String?, Boolean) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf("ALL") }
    var rejectingTicket by remember { mutableStateOf<CleaningComplaintEntity?>(null) }
    var rejectRemarks by remember { mutableStateOf("") }
    var reassigningTicket by remember { mutableStateOf<CleaningComplaintEntity?>(null) }

    val filtered = remember(hkState.complaints, filter, nowMillis) {
        when (filter) {
            "VERIFY" -> hkState.complaints.filter {
                it.status == ComplaintStatus.VERIFICATION_PENDING || it.status == ComplaintStatus.COMPLETED
            }
            "OPEN" -> hkState.complaints.filter {
                it.status in setOf(ComplaintStatus.PENDING, ComplaintStatus.ACCEPTED, ComplaintStatus.IN_PROGRESS, ComplaintStatus.REJECTED)
            }
            "OVERDUE" -> hkState.complaints.filter { it.isOverdue(nowMillis) }
            "VERIFIED" -> hkState.complaints.filter { it.status == ComplaintStatus.VERIFIED }
            else -> hkState.complaints
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "ALL" to "All (${hkState.complaints.size})",
                    "VERIFY" to "Verify Pending (${hkState.complaints.count { it.status == ComplaintStatus.VERIFICATION_PENDING || it.status == ComplaintStatus.COMPLETED }})",
                    "OPEN" to "Active",
                    "OVERDUE" to "Overdue (${hkState.complaints.count { it.isOverdue(nowMillis) }})",
                    "VERIFIED" to "Closed"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { filter = key },
                        label = { Text(label) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.FactCheck,
                    title = "No Complaints in This Queue",
                    description = "Submit a walkthrough complaint or switch filters to review history."
                )
            }
        } else {
            items(filtered, key = { it.id }) { ticket ->
                val overdue = ticket.isOverdue(nowMillis)
                OfficeCard(
                    borderColor = if (overdue) CrimsonAlert.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${ticket.ticketCode} • ${ticket.category}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f)
                        )
                        PriorityBadge(priority = ticket.priority)
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${ticket.building} • ${ticket.floorName} • ${ticket.wing} • ${ticket.areaName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = CobaltPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = ticket.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ComplaintStatusBadge(status = ticket.status)
                        if (overdue) {
                            StatusPill("OVERDUE", CrimsonSoft, CrimsonAlert)
                        }
                        if (ticket.reassignmentRequested) {
                            StatusPill("REASSIGN REQ", AmberSoft, AmberShift)
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Assigned: ${ticket.assignedEmployeeCode ?: "Unassigned"} ${ticket.assignedEmployeeName?.let { "($it)" } ?: ""} • Reported: ${TelemetryFormatters.formatDateTime(ticket.reportedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Required by: ${TelemetryFormatters.formatShortTime(ticket.dueAt)}" +
                            (ticket.resolutionMinutes()?.let { " • Resolved in ${it}m" } ?: ""),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (overdue) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (ticket.rejectionRemarks.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CrimsonSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Supervisor Remarks: ${ticket.rejectionRemarks}",
                                style = MaterialTheme.typography.bodySmall,
                                color = CrimsonAlert,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }

                    if (!ticket.beforePhotoPath.isNullOrBlank() || !ticket.afterPhotoPath.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PhotoEvidenceThumbnail(photoPath = ticket.beforePhotoPath, label = "Before Photo")
                            PhotoEvidenceThumbnail(photoPath = ticket.afterPhotoPath, label = "After Photo")
                        }
                    }

                    if (ticket.status != ComplaintStatus.VERIFIED) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (ticket.status == ComplaintStatus.VERIFICATION_PENDING || ticket.status == ComplaintStatus.COMPLETED) {
                                Button(
                                    onClick = { onReviewComplaint(ticket.id, true, "Verified clean.") },
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("approve_complaint_${ticket.ticketCode}")
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Approve")
                                }
                                OutlinedButton(
                                    onClick = {
                                        rejectingTicket = ticket
                                        rejectRemarks = ""
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("reject_complaint_${ticket.ticketCode}")
                                ) {
                                    Text("Reject", color = CrimsonAlert)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { reassigningTicket = ticket },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Reassign / Request Reassignment")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    rejectingTicket?.let { ticket ->
        AlertDialog(
            onDismissRequest = { rejectingTicket = null },
            title = { Text("Reject ${ticket.ticketCode} Cleaning") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter clear remarks explaining what needs re-cleaning. The complaint will return to ${ticket.assignedEmployeeCode ?: "staff"}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = rejectRemarks,
                        onValueChange = { rejectRemarks = it },
                        label = { Text("Rejection Remarks") },
                        placeholder = { Text("e.g., Floor corners still damp, mirror streaks visible") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onReviewComplaint(ticket.id, false, rejectRemarks)
                        rejectingTicket = null
                    },
                    enabled = rejectRemarks.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert)
                ) {
                    Text("Return to Staff")
                }
            },
            dismissButton = {
                TextButton(onClick = { rejectingTicket = null }) { Text("Cancel") }
            }
        )
    }

    reassigningTicket?.let { ticket ->
        AlertDialog(
            onDismissRequest = { reassigningTicket = null },
            title = { Text("Reassign ${ticket.ticketCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Choose another housekeeping staff member or flag for Admin reassignment:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    staffPool.forEach { staff ->
                        OutlinedButton(
                            onClick = {
                                onReassignComplaint(ticket.id, staff.id, false)
                                reassigningTicket = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${staff.employeeCode} • ${staff.fullName}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onReassignComplaint(ticket.id, null, true)
                        reassigningTicket = null
                    }
                ) {
                    Text("Request Admin Reassignment")
                }
            },
            dismissButton = {
                TextButton(onClick = { reassigningTicket = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SupervisorFloorAttendanceTab(
    hkState: HousekeepingUiState,
    onVerifyStaffPresence: (QrScanLogEntity) -> Unit
) {
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val activeAssignments = remember(hkState.assignments) { hkState.assignments.filter { it.isActive } }
    val todayScans = remember(hkState.qrScans, todayKey) { hkState.qrScans.filter { it.dateKey == todayKey } }
    val checkedInIds = remember(todayScans) { todayScans.filter { it.isAuthorized }.map { it.employeeId }.toSet() }
    val assignedIds = remember(activeAssignments) { activeAssignments.map { it.employeeId }.toSet() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    title = "Checked In",
                    value = "${assignedIds.count { it in checkedInIds }}",
                    subtitle = "of ${assignedIds.size} assigned",
                    icon = Icons.Outlined.Verified,
                    accentColor = EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Not Checked In",
                    value = "${assignedIds.count { it !in checkedInIds }}",
                    subtitle = "Pending QR scan",
                    icon = Icons.Outlined.WarningAmber,
                    accentColor = AmberShift,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            SectionHeader(
                title = "Floor-Wise Staff Presence",
                subtitle = "Verify housekeeping staff on site during your walkthrough"
            )
        }

        items(activeAssignments, key = { it.id }) { assignment ->
            val latestScan = todayScans.firstOrNull {
                it.employeeId == assignment.employeeId && it.zoneId == assignment.zoneId && it.isAuthorized
            }
            val isPresent = latestScan != null
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${assignment.floorName} • ${assignment.wing} • ${assignment.areaName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${assignment.employeeCode} • ${assignment.employeeName} (${assignment.qrCode})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (latestScan != null) {
                                "Last QR scan: ${TelemetryFormatters.formatShortTime(latestScan.scannedAt)}" +
                                    (latestScan.verifiedBySupervisorCode?.let { " • Verified by $it" } ?: "")
                            } else {
                                "No floor QR check-in recorded today"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPresent) EmeraldLive else AmberShift
                        )
                    }
                    StatusPill(
                        label = if (isPresent) "PRESENT" else "NOT SCANNED",
                        containerColor = if (isPresent) EmeraldSoft else AmberSoft,
                        contentColor = if (isPresent) EmeraldLive else AmberShift,
                        leadingDot = isPresent
                    )
                }

                if (latestScan != null && latestScan.verifiedBySupervisorCode == null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { onVerifyStaffPresence(latestScan) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Outlined.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Confirm Presence on Walkthrough")
                    }
                }
            }
        }

        val unauthorized = todayScans.filter { !it.isAuthorized }
        if (unauthorized.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Unassigned Floor Scan Alerts",
                    subtitle = "Staff scanned QR codes outside their assigned zones"
                )
            }
            items(unauthorized, key = { it.id }) { scan ->
                OfficeCard(borderColor = CrimsonAlert.copy(alpha = 0.5f)) {
                    Text(
                        text = "${scan.employeeCode} (${scan.employeeName}) scanned ${scan.qrCode} • ${scan.floorName} ${scan.areaName}",
                        style = MaterialTheme.typography.titleSmall,
                        color = CrimsonAlert
                    )
                    Text(
                        text = "${TelemetryFormatters.formatDateTime(scan.scannedAt)} • ${scan.warningMessage}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun PriorityBadge(priority: String) {
    val (bg, fg) = when (priority) {
        ComplaintPriority.CRITICAL -> CrimsonSoft to CrimsonAlert
        ComplaintPriority.HIGH -> AmberSoft to AmberShift
        ComplaintPriority.MEDIUM -> CobaltContainer to CobaltPrimary
        else -> EmeraldSoft to EmeraldLive
    }
    StatusPill(label = priority, containerColor = bg, contentColor = fg)
}

@Composable
fun ComplaintStatusBadge(status: String) {
    val (bg, fg) = when (status) {
        ComplaintStatus.VERIFIED -> EmeraldSoft to EmeraldLive
        ComplaintStatus.VERIFICATION_PENDING, ComplaintStatus.COMPLETED -> CobaltContainer to CobaltPrimary
        ComplaintStatus.REJECTED -> CrimsonSoft to CrimsonAlert
        ComplaintStatus.IN_PROGRESS, ComplaintStatus.ACCEPTED -> AmberSoft to AmberShift
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    StatusPill(label = ComplaintStatus.displayLabel(status).uppercase(), containerColor = bg, contentColor = fg)
}

@Composable
private fun SupervisorBatteryAlertsTab(
    supervisor: EmployeeEntity,
    alerts: List<com.example.data.local.BatteryAlertEntity>,
    onAcknowledge: (String) -> Unit,
    onResolve: (String) -> Unit
) {
    val active = alerts.filter { it.status == BatteryAlertStatus.ACTIVE }
    val history = alerts.filter { it.status != BatteryAlertStatus.ACTIVE }
    val timeFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("supervisor_battery_alerts_tab"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Duty-Hours Battery Alerts (${active.size} Active)",
                subtitle = "Scoped strictly to ${supervisor.companyName} authorized staff • Unauthorized apps exceeding thresholds during duty hours"
            )
        }

        if (active.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.CheckCircle,
                    title = "No Active Battery Alerts",
                    description = "You will be notified automatically if an assigned staff member uses an unauthorized app exceeding duty-hours battery or duration limits."
                )
            }
        } else {
            items(active, key = { "sup_bat_active_${it.id}" }) { alert ->
                OfficeCard(borderColor = CrimsonAlert.copy(alpha = 0.5f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${alert.employeeName} (${alert.employeeCode})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${alert.appName} • ${alert.displayBatteryValue} • Active ${alert.foregroundMinutes} min",
                                style = MaterialTheme.typography.labelMedium,
                                color = CrimsonAlert
                            )
                        }
                        StatusPill(
                            label = "WARNING",
                            containerColor = CrimsonSoft,
                            contentColor = CrimsonAlert,
                            leadingDot = true
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = alert.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Detected: ${timeFmt.format(Date(alert.createdAt))} • ${alert.buildingName} ${alert.floorName}".trim(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onAcknowledge(alert.id) },
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("sup_ack_battery_${alert.id}")
                        ) {
                            Text("Acknowledge")
                        }
                        Button(
                            onClick = { onResolve(alert.id) },
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("sup_resolve_battery_${alert.id}")
                        ) {
                            Text("Resolve")
                        }
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Alert History (${history.size})",
                    subtitle = "Previously acknowledged or resolved duty-hours battery alerts"
                )
            }
            items(history, key = { "sup_bat_hist_${it.id}" }) { alert ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${alert.employeeName} (${alert.employeeCode}) • ${alert.appName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${alert.displayBatteryValue} • ${alert.foregroundMinutes} min • ${timeFmt.format(Date(alert.createdAt))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = alert.status,
                            containerColor = if (alert.status == BatteryAlertStatus.RESOLVED) EmeraldSoft else AmberSoft,
                            contentColor = if (alert.status == BatteryAlertStatus.RESOLVED) EmeraldLive else AmberShift
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SupervisorShiftReportTab(
    supervisor: EmployeeEntity,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel
) {
    val shiftOptions = listOf("1st Shift", "2nd Shift", "3rd Shift")
    var selectedShift by rememberSaveable { mutableStateOf(shiftOptions.first()) }
    var remarks by rememberSaveable { mutableStateOf("") }
    val todayKey = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
    val companyReports = remember(masterState.supervisorShiftReports, supervisor.companyId) {
        masterState.supervisorShiftReports.filter {
            it.companyId.equals(supervisor.companyId, ignoreCase = true)
        }
    }
    val myActiveReport = remember(companyReports, supervisor.id, todayKey) {
        companyReports.firstOrNull {
            it.supervisorId == supervisor.id &&
                it.rosterDate == todayKey &&
                it.status == com.example.data.local.SupervisorDutyReportStatus.ON_DUTY
        }
    }
    val board = remember(companyReports, supervisor.companyId, todayKey) {
        masterOpsViewModel.repository.buildStaffSupervisorBoard(
            companyId = supervisor.companyId,
            rosterDate = todayKey,
            reports = companyReports
        )
    }
    val timeFmt = remember { SimpleDateFormat("hh:mm a", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OfficeCard {
                Text(
                    text = "Supervisor Duty Reporting",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Report for your shift to appear live as On Duty for all staff in ${supervisor.companyName}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (myActiveReport != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = EmeraldSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("supervisor_active_duty_status_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "On Duty – ${myActiveReport.reportedShiftName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldLive
                            )
                            Text(
                                text = "Reported at ${myActiveReport.reportedAt?.let { timeFmt.format(Date(it)) } ?: "Now"} • Duplicate reporting blocked until shift completion.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            masterOpsViewModel.completeSupervisorShift(
                                supervisor = supervisor,
                                reportId = myActiveReport.id
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("supervisor_complete_shift_button")
                    ) {
                        Text("Complete ${myActiveReport.reportedShiftName} Duty")
                    }
                } else {
                    Text(
                        text = "Select Shift",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        shiftOptions.forEach { shiftLabel ->
                            FilterChip(
                                selected = selectedShift == shiftLabel,
                                onClick = { selectedShift = shiftLabel },
                                label = { Text(shiftLabel) },
                                modifier = Modifier.testTag("shift_chip_${shiftLabel.lowercase(Locale.US).replace(" ", "_")}")
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = remarks,
                        onValueChange = { remarks = it },
                        label = { Text("Optional Handover / Duty Notes") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("supervisor_shift_report_remarks")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            masterOpsViewModel.reportSupervisorShift(
                                supervisor = supervisor,
                                selectedShift = selectedShift,
                                notes = remarks
                            )
                            remarks = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("supervisor_report_for_duty_button")
                    ) {
                        Text("Report On Duty ($selectedShift)")
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Live Shift Duty Board (${supervisor.companyName})",
                subtitle = "On Duty vs Confirmed Upcoming vs Completed shifts"
            )
        }

        item {
            OfficeCard {
                Text("ON DUTY (${board.onDuty.size})", style = MaterialTheme.typography.labelMedium, color = EmeraldLive, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                if (board.onDuty.isEmpty()) {
                    Text("No supervisors have reported On Duty yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    board.onDuty.forEach { rep ->
                        Text(
                            text = "• ${rep.supervisorName} (${rep.gender}) — On Duty – ${rep.reportedShiftName}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text("UPCOMING CONFIRMED (${board.upcomingExpected.size})", style = MaterialTheme.typography.labelMedium, color = CobaltPrimary, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                if (board.upcomingExpected.isEmpty()) {
                    Text("No confirmed upcoming roster entries.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    board.upcomingExpected.forEach { rep ->
                        Text(
                            text = "• ${rep.supervisorName} — ${rep.scheduledShiftName.ifBlank { rep.reportedShiftName }} (Expected)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (board.completed.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("SHIFT COMPLETED (${board.completed.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                    board.completed.forEach { rep ->
                        Text(
                            text = "• ${rep.supervisorName} — ${rep.reportedShiftName} Completed",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}


