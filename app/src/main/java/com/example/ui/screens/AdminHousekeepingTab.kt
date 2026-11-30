package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AssignmentInd
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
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
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.AssignmentSchedule
import com.example.data.local.AssignmentStatus
import com.example.data.local.ComplaintStatus
import com.example.data.local.EmployeeEntity
import com.example.data.local.FloorAssignmentEntity
import com.example.data.local.HousekeepingCatalog
import com.example.data.local.HousekeepingZoneEntity
import com.example.data.local.MovementAlertStatus
import com.example.data.local.ShiftStatus
import com.example.data.local.UserRole
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfficeCard
import com.example.ui.components.PhotoEvidenceThumbnail
import com.example.ui.components.QrWallPosterDialog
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
import com.example.ui.viewmodel.HousekeepingUiState
import com.example.ui.viewmodel.MasterOpsUiState
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminHousekeepingTab(
    officeState: OfficeOsUiState,
    hkState: HousekeepingUiState,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel,
    onCreateZone: (qrCode: String, building: String, floor: String, wing: String, areaType: String, areaName: String) -> Unit,
    onAssignEmployee: (zoneId: String, employeeId: String, scheduleType: String, shiftName: String) -> Unit,
    onAssignFloorArea: (
        building: String,
        floorName: String,
        areaName: String,
        employeeId: String,
        scheduleType: String,
        shiftName: String,
        replaceExisting: Boolean,
        reason: String
    ) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onTransferAssignment: (
        assignment: FloorAssignmentEntity,
        targetFloorName: String,
        targetAreaName: String,
        reason: String
    ) -> Unit = { _, _, _, _ -> },
    onReassignEmployee: (assignment: FloorAssignmentEntity, newEmployeeId: String, reason: String) -> Unit,
    onUnassignEmployee: (assignment: FloorAssignmentEntity) -> Unit,
    initialSubTab: Int = 0,
    modifier: Modifier = Modifier
) {
    val admin = officeState.currentUser ?: return
    var subTab by rememberSaveable { mutableIntStateOf(initialSubTab) }
    LaunchedEffect(initialSubTab) {
        if (initialSubTab in 0..4) {
            subTab = initialSubTab
        }
    }
    val housekeepingStaff = remember(officeState.allEmployees) {
        officeState.allEmployees.filter { it.role == UserRole.EMPLOYEE && it.isActive }
    }
    val openMovementAlertsCount = remember(masterState.movementAlerts) {
        masterState.movementAlerts.count {
            it.status == MovementAlertStatus.MOVEMENT_ALERT || it.status == MovementAlertStatus.ESCALATED
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = subTab, edgePadding = 8.dp) {
            Tab(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                text = { Text("Monitor") },
                modifier = Modifier.testTag("admin_hk_monitor_tab")
            )
            Tab(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                text = { Text("Floor Staff Assign") },
                modifier = Modifier.testTag("admin_hk_assignments_tab")
            )
            Tab(
                selected = subTab == 2,
                onClick = { subTab = 2 },
                text = {
                    Text(
                        if (openMovementAlertsCount > 0) "Movement ($openMovementAlertsCount)" else "Movement"
                    )
                },
                modifier = Modifier.testTag("admin_hk_movement_tab")
            )
            Tab(
                selected = subTab == 3,
                onClick = { subTab = 3 },
                text = { Text("QR") },
                modifier = Modifier.testTag("admin_hk_qr_tab")
            )
            Tab(
                selected = subTab == 4,
                onClick = { subTab = 4 },
                text = { Text("Master Ops") },
                modifier = Modifier.testTag("admin_hk_master_ops_tab")
            )
        }

        when (subTab) {
            0 -> AdminHkLiveMonitorSubTab(
                hkState = hkState,
                nowMillis = officeState.nowMillis
            )

            1 -> AdminHkAssignmentsSubTab(
                officeState = officeState,
                hkState = hkState,
                masterState = masterState,
                staffPool = housekeepingStaff,
                onAssignFloorArea = onAssignFloorArea,
                onTransferAssignment = onTransferAssignment,
                onReassignEmployee = onReassignEmployee,
                onUnassignEmployee = onUnassignEmployee
            )

            2 -> AdminMovementMonitoringSubTab(
                admin = admin,
                officeState = officeState,
                masterState = masterState,
                masterOpsViewModel = masterOpsViewModel
            )

            3 -> AdminHkQrManagerSubTab(
                hkState = hkState,
                onCreateZone = onCreateZone
            )

            else -> AdminMasterConfigSubTab(
                admin = admin,
                officeState = officeState,
                masterState = masterState,
                onAddFloor = { name -> masterOpsViewModel.addDynamicFloor(admin, name) },
                onToggleFloor = { floor, active -> masterOpsViewModel.toggleDynamicFloor(admin, floor, active) },
                onAddArea = { floorId, areaName -> masterOpsViewModel.addDynamicArea(admin, floorId, areaName) },
                onAddLocation = { floorId, areaId, locName -> masterOpsViewModel.addDynamicLocation(admin, floorId, areaId, locName) },
                onAddCategory = { name -> masterOpsViewModel.addComplaintCategory(admin, name) },
                onEmergencyUnlockShift = { empId, reason -> masterOpsViewModel.adminEmergencyUnlockShift(admin, empId, reason) },
                onUpdateMovementSettings = { enabled, threshold, tolerance, startH, endH, disFloors, disStaff ->
                    masterOpsViewModel.updateMovementSettings(
                        admin = admin,
                        isEnabled = enabled,
                        thresholdMinutes = threshold,
                        toleranceMeters = tolerance,
                        startHour = startH,
                        endHour = endH,
                        disabledFloorsCsv = disFloors,
                        disabledStaffCodesCsv = disStaff
                    )
                }
            )
        }
    }
}

@Composable
private fun AdminHkLiveMonitorSubTab(
    hkState: HousekeepingUiState,
    nowMillis: Long
) {
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var floorFilter by rememberSaveable { mutableStateOf("ALL") }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val floors = remember(hkState.zones) { listOf("ALL") + hkState.zones.map { it.floorName }.distinct() }
    val activeAssignments = remember(hkState.assignments, floorFilter, searchQuery) {
        hkState.assignments.filter { a ->
            a.isActive &&
                (floorFilter == "ALL" || a.floorName == floorFilter) &&
                (searchQuery.isBlank() ||
                    a.employeeCode.contains(searchQuery, true) ||
                    a.employeeName.contains(searchQuery, true) ||
                    a.areaName.contains(searchQuery, true) ||
                    a.wing.contains(searchQuery, true))
        }
    }
    val todayAuthorizedScans = remember(hkState.qrScans, todayKey) {
        hkState.qrScans.filter { it.dateKey == todayKey && it.isAuthorized }
    }
    val checkedInEmpIds = remember(todayAuthorizedScans) { todayAuthorizedScans.map { it.employeeId }.toSet() }
    val assignedEmpIds = remember(activeAssignments) { activeAssignments.map { it.employeeId }.toSet() }

    val filteredComplaints = remember(hkState.complaints, floorFilter, searchQuery) {
        hkState.complaints.filter { c ->
            (floorFilter == "ALL" || c.floorName == floorFilter) &&
                (searchQuery.isBlank() ||
                    c.ticketCode.contains(searchQuery, true) ||
                    (c.assignedEmployeeCode ?: "").contains(searchQuery, true) ||
                    c.areaName.contains(searchQuery, true))
        }
    }
    val overdueCount = filteredComplaints.count { it.isOverdue(nowMillis) }
    val verifyPendingCount = filteredComplaints.count {
        it.status == ComplaintStatus.VERIFICATION_PENDING || it.status == ComplaintStatus.COMPLETED
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Filter Bar
        item {
            OfficeCard {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Filter by Employee ID, Name, Wing, or Area") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    floors.forEach { f ->
                        FilterChip(
                            selected = floorFilter == f,
                            onClick = { floorFilter = f },
                            label = { Text(if (f == "ALL") "All Floors" else f) }
                        )
                    }
                }
            }
        }

        // Floor Presence KPIs
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricTile(
                    title = "Checked In",
                    value = "${assignedEmpIds.count { it in checkedInEmpIds }}/${assignedEmpIds.size}",
                    subtitle = "Assigned staff on floor",
                    icon = Icons.Outlined.Verified,
                    accentColor = EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Not Checked In",
                    value = "${assignedEmpIds.count { it !in checkedInEmpIds }}",
                    subtitle = "Missing QR scan today",
                    icon = Icons.Outlined.Groups,
                    accentColor = AmberShift,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Complaint Monitoring KPIs
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricTile(
                    title = "Open / Verify",
                    value = "${filteredComplaints.count { it.status != ComplaintStatus.VERIFIED }} / $verifyPendingCount",
                    subtitle = "Total: ${filteredComplaints.size} • Closed: ${filteredComplaints.count { it.status == ComplaintStatus.VERIFIED }}",
                    icon = Icons.Outlined.FactCheck,
                    accentColor = CobaltPrimary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Overdue SLA",
                    value = "$overdueCount",
                    subtitle = "Pending past deadline",
                    icon = Icons.Outlined.WarningAmber,
                    accentColor = if (overdueCount > 0) CrimsonAlert else EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Floor-wise Presence Live Table
        item {
            SectionHeader(
                title = "Floor-Wise Employee Monitoring",
                subtitle = "Live check-in presence & last QR scan time by restroom, pantry, and workstation"
            )
        }

        items(activeAssignments, key = { it.id }) { a ->
            val lastScan = todayAuthorizedScans.firstOrNull { it.employeeId == a.employeeId && it.zoneId == a.zoneId }
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${a.floorName} • ${a.wing} • ${a.areaName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${a.employeeCode} • ${a.employeeName} (${a.qrCode})",
                            style = MaterialTheme.typography.bodySmall,
                            color = CobaltPrimary
                        )
                        Text(
                            text = lastScan?.let {
                                "Last QR scan: ${TelemetryFormatters.formatShortTime(it.scannedAt)}" +
                                    (it.checkOutAt?.let { out -> " • Out ${TelemetryFormatters.formatShortTime(out)}" } ?: "")
                            } ?: "Not checked in on this floor today",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        label = if (lastScan != null) "CHECKED IN" else "NOT IN",
                        containerColor = if (lastScan != null) EmeraldSoft else AmberSoft,
                        contentColor = if (lastScan != null) EmeraldLive else AmberShift,
                        leadingDot = lastScan != null
                    )
                }
            }
        }

        // Complaint Live Feed & Employee Cleaning Performance
        item {
            SectionHeader(
                title = "Live Complaint Monitoring",
                subtitle = "Real-time supervisor complaints & verification status"
            )
        }

        if (filteredComplaints.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.ReportProblem,
                    title = "No Complaints Logged",
                    description = "Walkthrough complaints submitted by supervisors appear immediately here."
                )
            }
        } else {
            items(filteredComplaints.take(20), key = { it.id }) { c ->
                val overdue = c.isOverdue(nowMillis)
                OfficeCard(borderColor = if (overdue) CrimsonAlert.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${c.ticketCode} • ${c.floorName} • ${c.areaName}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        PriorityBadge(priority = c.priority)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(c.description, style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ComplaintStatusBadge(status = c.status)
                        if (overdue) StatusPill("OVERDUE", CrimsonSoft, CrimsonAlert)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Staff: ${c.assignedEmployeeCode ?: "Unassigned"} • Reporter: ${c.reportedByName} • ${TelemetryFormatters.formatDateTime(c.reportedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!c.beforePhotoPath.isNullOrBlank() || !c.afterPhotoPath.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PhotoEvidenceThumbnail(photoPath = c.beforePhotoPath, label = "Before")
                            PhotoEvidenceThumbnail(photoPath = c.afterPhotoPath, label = "After")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminHkAssignmentsSubTab(
    officeState: OfficeOsUiState,
    hkState: HousekeepingUiState,
    masterState: MasterOpsUiState,
    staffPool: List<EmployeeEntity>,
    onAssignFloorArea: (
        building: String,
        floorName: String,
        areaName: String,
        employeeId: String,
        scheduleType: String,
        shiftName: String,
        replaceExisting: Boolean,
        reason: String
    ) -> Unit,
    onTransferAssignment: (
        assignment: FloorAssignmentEntity,
        targetFloorName: String,
        targetAreaName: String,
        reason: String
    ) -> Unit,
    onReassignEmployee: (FloorAssignmentEntity, String, String) -> Unit,
    onUnassignEmployee: (FloorAssignmentEntity) -> Unit
) {
    val activeFloors = remember(masterState.floors) {
        masterState.floors.filter { it.isActive }.sortedBy { it.sortOrder }
    }
    var selectedBuilding by rememberSaveable { mutableStateOf(HousekeepingCatalog.buildings.first()) }
    var selectedFloorId by rememberSaveable(activeFloors) {
        mutableStateOf(activeFloors.firstOrNull()?.id.orEmpty())
    }
    val selectedFloor = remember(activeFloors, selectedFloorId) {
        activeFloors.firstOrNull { it.id == selectedFloorId } ?: activeFloors.firstOrNull()
    }
    val areasOnSelectedFloor = remember(masterState.areas, selectedFloor?.id) {
        val dynamic = if (selectedFloor != null) {
            masterState.areas
                .filter { it.floorId == selectedFloor.id && it.isActive }
                .sortedBy { it.sortOrder }
                .map { it.name }
        } else emptyList()
        if (dynamic.isNotEmpty()) dynamic else listOf("Restroom", "Pantry", "Workstation")
    }
    var selectedAreaName by rememberSaveable(selectedFloor?.id, areasOnSelectedFloor) {
        mutableStateOf(areasOnSelectedFloor.firstOrNull() ?: "Restroom")
    }
    var selectedEmployeeId by rememberSaveable(staffPool) { mutableStateOf(staffPool.firstOrNull()?.id.orEmpty()) }
    var staffSearch by rememberSaveable { mutableStateOf("") }
    var scheduleType by rememberSaveable { mutableStateOf(AssignmentSchedule.DAILY) }
    var shiftName by rememberSaveable { mutableStateOf("Day Shift 09:00–18:00") }
    var allowMultipleAreas by rememberSaveable { mutableStateOf(false) }
    var assignmentReason by rememberSaveable { mutableStateOf("") }

    var reassignTarget by remember { mutableStateOf<FloorAssignmentEntity?>(null) }
    var reassignReason by remember { mutableStateOf("Shift coverage balance") }
    var transferTarget by remember { mutableStateOf<FloorAssignmentEntity?>(null) }
    var transferFloorName by remember { mutableStateOf("") }
    var transferAreaName by remember { mutableStateOf("Restroom") }
    var transferReason by remember { mutableStateOf("") }

    val matchingStaff = remember(staffPool, staffSearch) {
        if (staffSearch.isBlank()) staffPool
        else staffPool.filter {
            it.employeeCode.contains(staffSearch, true) || it.fullName.contains(staffSearch, true)
        }
    }

    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val employeesById = remember(officeState.allEmployees) { officeState.allEmployees.associateBy { it.id } }

    fun workingStatusFor(employeeId: String): Pair<String, Boolean> {
        val emp = employeesById[employeeId]
        if (emp != null && !emp.isActive) return "Inactive" to false
        val activeShift = officeState.allAttendance.firstOrNull {
            it.employeeId == employeeId && (it.status == ShiftStatus.ACTIVE || it.status == ShiftStatus.ON_BREAK)
        }
        if (activeShift != null) return "Working" to true
        val completed = officeState.allAttendance.any {
            it.employeeId == employeeId && it.dateKey == todayKey && it.status == ShiftStatus.COMPLETED
        }
        return (if (completed) "Shift Completed" else "Shift Not Started") to false
    }

    val activeAssignments = remember(hkState.assignments) { hkState.assignments.filter { it.isActive } }
    val historyAssignments = remember(hkState.assignments) { hkState.assignments.filter { !it.isActive } }
    val selectedFloorAreaStaff = remember(activeAssignments, selectedFloor?.name, selectedAreaName) {
        val flName = selectedFloor?.name.orEmpty()
        activeAssignments.filter {
            it.floorName.equals(flName, ignoreCase = true) &&
                it.areaName.equals(selectedAreaName, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("admin_floor_staff_assignment_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // FLOOR STAFF ASSIGNMENT (Floor -> Area -> Staff Members)
        item {
            OfficeCard {
                Text("FLOOR STAFF ASSIGNMENT", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = "Dynamic Floor → Area → Staff assignment. Syncs instantly with Supervisor Floor Staff Details, Complaint Visibility & Movement Monitoring.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))

                Text("1. Select Building", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HousekeepingCatalog.buildings.forEach { b ->
                        FilterChip(
                            selected = selectedBuilding == b,
                            onClick = { selectedBuilding = b },
                            label = { Text(b) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("2. Select Floor (Dynamic Admin Config)", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeFloors.forEach { fl ->
                        FilterChip(
                            selected = selectedFloor?.id == fl.id,
                            onClick = { selectedFloorId = fl.id },
                            label = { Text(fl.name) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("3. Select Area under ${selectedFloor?.name ?: "Floor"}", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    areasOnSelectedFloor.forEach { area ->
                        FilterChip(
                            selected = selectedAreaName.equals(area, ignoreCase = true),
                            onClick = { selectedAreaName = area },
                            label = { Text(area) }
                        )
                    }
                }

                // Preview currently assigned staff on selected Floor -> Area
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (selectedFloorAreaStaff.isEmpty()) {
                        "Current on ${selectedFloor?.name ?: "Floor"} • $selectedAreaName: No Staff Assigned"
                    } else {
                        "Current on ${selectedFloor?.name ?: "Floor"} • $selectedAreaName: " +
                            selectedFloorAreaStaff.joinToString(", ") { "${it.employeeName} (${it.employeeCode})" }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selectedFloorAreaStaff.isEmpty()) AmberShift else CobaltPrimary
                )

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = staffSearch,
                    onValueChange = { staffSearch = it },
                    label = { Text("4. Search Staff by Employee ID or Name (e.g. EMP007)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    matchingStaff.forEach { emp ->
                        FilterChip(
                            selected = selectedEmployeeId == emp.id,
                            onClick = { selectedEmployeeId = emp.id },
                            label = { Text("${emp.employeeCode} • ${emp.fullName}") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = !allowMultipleAreas,
                        onClick = { allowMultipleAreas = false },
                        label = { Text("Transfer / Replace Existing Area") }
                    )
                    FilterChip(
                        selected = allowMultipleAreas,
                        onClick = { allowMultipleAreas = true },
                        label = { Text("Keep Existing Areas (Multi-Area)") }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssignmentSchedule.all.forEach { s ->
                        FilterChip(
                            selected = scheduleType == s,
                            onClick = { scheduleType = s },
                            label = { Text(s) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = shiftName,
                    onValueChange = { shiftName = it },
                    label = { Text("Shift Window") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = assignmentReason,
                    onValueChange = { assignmentReason = it },
                    label = { Text("Reason for Assignment / Transfer (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        val floorName = selectedFloor?.name.orEmpty()
                        if (floorName.isNotBlank() && selectedAreaName.isNotBlank() && selectedEmployeeId.isNotBlank()) {
                            onAssignFloorArea(
                                selectedBuilding,
                                floorName,
                                selectedAreaName,
                                selectedEmployeeId,
                                scheduleType,
                                shiftName,
                                !allowMultipleAreas,
                                assignmentReason
                            )
                            assignmentReason = ""
                        }
                    },
                    enabled = selectedFloor != null && selectedAreaName.isNotBlank() && selectedEmployeeId.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_assign_floor_button")
                ) {
                    Icon(Icons.Outlined.AssignmentInd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Assign Staff to ${selectedFloor?.name ?: "Floor"} • $selectedAreaName")
                }
            }
        }

        // Active Floor Assignments with Working Status & Transfer / Reassign / Remove
        item {
            SectionHeader(
                title = "Active Floor & Area Staff Assignments (${activeAssignments.size})",
                subtitle = "Shows live working status • Transfer floors, swap staff, or remove cleanly"
            )
        }

        items(activeAssignments, key = { it.id }) { a ->
            val (workStatus, isWorking) = workingStatusFor(a.employeeId)
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${a.floorName} → ${a.areaName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${a.employeeName} (${a.employeeCode})",
                            style = MaterialTheme.typography.bodySmall,
                            color = CobaltPrimary
                        )
                        Text(
                            text = "${a.building} • ${a.scheduleType} • ${a.shiftName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (a.reassignmentNote.isNotBlank()) {
                            Text(
                                text = a.reassignmentNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberShift
                            )
                        }
                    }
                    StatusPill(
                        label = workStatus,
                        containerColor = when {
                            isWorking -> EmeraldSoft
                            workStatus == "Inactive" -> CrimsonSoft
                            else -> AmberSoft
                        },
                        contentColor = when {
                            isWorking -> EmeraldLive
                            workStatus == "Inactive" -> CrimsonAlert
                            else -> AmberShift
                        },
                        leadingDot = isWorking
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            transferTarget = a
                            transferFloorName = activeFloors.firstOrNull()?.name ?: a.floorName
                            transferAreaName = "Restroom"
                            transferReason = ""
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Outlined.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Transfer")
                    }
                    OutlinedButton(
                        onClick = { reassignTarget = a },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Swap")
                    }
                    IconButton(
                        onClick = { onUnassignEmployee(a) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove ${a.employeeCode}", tint = CrimsonAlert)
                    }
                }
            }
        }

        // Historical Assignments & Transfer Audit Trail
        if (historyAssignments.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Historical Assignments & Reassignment Audit (${historyAssignments.size})",
                    subtitle = "Previous floor/area -> new floor/area, admin ID, date/time & reason"
                )
            }
            items(historyAssignments.take(25), key = { it.id }) { h ->
                OfficeCard {
                    Text(
                        text = "${h.employeeName} (${h.employeeCode}) • ${h.floorName} → ${h.areaName}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "${h.assignmentStatus} • By ${h.assignedByCode} • ${TelemetryFormatters.formatDateTime(h.assignedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = CobaltPrimary
                    )
                    if (h.reassignmentNote.isNotBlank()) {
                        Text(
                            text = h.reassignmentNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // Transfer Floor / Area Dialog
    transferTarget?.let { target ->
        val transferFloorObj = activeFloors.firstOrNull { it.name.equals(transferFloorName, ignoreCase = true) }
        val transferAreas = remember(masterState.areas, transferFloorObj?.id) {
            val dynamic = transferFloorObj?.let { fl ->
                masterState.areas.filter { it.floorId == fl.id && it.isActive }.map { it.name }
            }.orEmpty()
            if (dynamic.isNotEmpty()) dynamic else listOf("Restroom", "Pantry", "Workstation")
        }
        LaunchedEffect(transferAreas) {
            if (transferAreas.none { it.equals(transferAreaName, ignoreCase = true) }) {
                transferAreaName = transferAreas.firstOrNull().orEmpty()
            }
        }
        AlertDialog(
            onDismissRequest = { transferTarget = null },
            title = { Text("Transfer ${target.employeeName} (${target.employeeCode})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Current: ${target.floorName} → ${target.areaName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Target Floor", style = MaterialTheme.typography.labelSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        activeFloors.forEach { fl ->
                            FilterChip(
                                selected = transferFloorName.equals(fl.name, ignoreCase = true),
                                onClick = { transferFloorName = fl.name },
                                label = { Text(fl.name) }
                            )
                        }
                    }
                    Text("Target Area", style = MaterialTheme.typography.labelSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        transferAreas.forEach { ar ->
                            FilterChip(
                                selected = transferAreaName.equals(ar, ignoreCase = true),
                                onClick = { transferAreaName = ar },
                                label = { Text(ar) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = transferReason,
                        onValueChange = { transferReason = it },
                        label = { Text("Reason for Transfer (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onTransferAssignment(target, transferFloorName, transferAreaName, transferReason)
                        transferTarget = null
                    },
                    enabled = transferFloorName.isNotBlank() && transferAreaName.isNotBlank()
                ) {
                    Text("Confirm Transfer")
                }
            },
            dismissButton = {
                TextButton(onClick = { transferTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Swap / Reassign Staff Member Dialog
    reassignTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { reassignTarget = null },
            title = { Text("Swap Staff • ${target.floorName} → ${target.areaName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = reassignReason,
                        onValueChange = { reassignReason = it },
                        label = { Text("Reassignment Reason") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    staffPool.filter { it.id != target.employeeId }.forEach { emp ->
                        OutlinedButton(
                            onClick = {
                                onReassignEmployee(target, emp.id, reassignReason)
                                reassignTarget = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${emp.employeeCode} • ${emp.fullName}")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { reassignTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AdminHkQrManagerSubTab(
    hkState: HousekeepingUiState,
    onCreateZone: (String, String, String, String, String, String) -> Unit
) {
    var qrCode by rememberSaveable { mutableStateOf("QR009") }
    var building by rememberSaveable { mutableStateOf(HousekeepingCatalog.buildings.first()) }
    var floor by rememberSaveable { mutableStateOf("4th Floor") }
    var wing by rememberSaveable { mutableStateOf("Main Wing") }
    var areaType by rememberSaveable { mutableStateOf("RESTROOM") }
    var areaName by rememberSaveable { mutableStateOf("Ladies Restroom") }
    var previewZone by remember { mutableStateOf<HousekeepingZoneEntity?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OfficeCard {
                Text("Generate Location QR Code", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qrCode,
                        onValueChange = { qrCode = it.uppercase() },
                        label = { Text("QR Code ID") },
                        singleLine = true,
                        modifier = Modifier.weight(0.42f)
                    )
                    OutlinedTextField(
                        value = areaName,
                        onValueChange = { areaName = it },
                        label = { Text("Area Name") },
                        singleLine = true,
                        modifier = Modifier.weight(0.58f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HousekeepingCatalog.floors.forEach { f ->
                        FilterChip(selected = floor == f, onClick = { floor = f }, label = { Text(f) })
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HousekeepingCatalog.wings.forEach { w ->
                        FilterChip(selected = wing == w, onClick = { wing = w }, label = { Text(w) })
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HousekeepingCatalog.areaTypes.forEach { t ->
                        FilterChip(selected = areaType == t, onClick = { areaType = t }, label = { Text(t) })
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        onCreateZone(qrCode, building, floor, wing, areaType, areaName)
                        val nextNum = (hkState.zones.size + 2).toString().padStart(3, '0')
                        qrCode = "QR$nextNum"
                    },
                    enabled = qrCode.isNotBlank() && areaName.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_create_qr_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Create Signed Location QR")
                }
            }
        }

        item {
            SectionHeader(
                title = "Wall-Mounted Floor QR Codes (${hkState.zones.size})",
                subtitle = "Tap any location to display & print its cryptographically signed QR poster"
            )
        }

        items(hkState.zones, key = { it.id }) { zone ->
            OfficeCard(
                modifier = Modifier.clickable { previewZone = zone }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${zone.qrCode} • ${zone.floorName} • ${zone.areaName}",
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = CobaltPrimary
                        )
                        Text(
                            text = "${zone.building} • ${zone.wing} • ${zone.areaType}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(Icons.Outlined.QrCode2, contentDescription = "View QR poster for ${zone.qrCode}", tint = CobaltPrimary)
                }
            }
        }

        item {
            SectionHeader(
                title = "Complete QR Scan Audit History",
                subtitle = "Every employee floor check-in, check-out, and unauthorized scan warning"
            )
        }

        if (hkState.qrScans.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.QrCode2,
                    title = "No QR Scans Yet",
                    description = "Employee wall QR check-ins and check-outs will stream here in real time."
                )
            }
        } else {
            items(hkState.qrScans.take(25), key = { it.id }) { scan ->
                OfficeCard(borderColor = if (scan.isAuthorized) MaterialTheme.colorScheme.outlineVariant else CrimsonAlert.copy(alpha = 0.6f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${scan.employeeCode} (${scan.employeeName}) • ${scan.qrCode}", style = MaterialTheme.typography.titleSmall)
                            Text("${scan.floorName} • ${scan.wing} • ${scan.areaName}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "In: ${TelemetryFormatters.formatDateTime(scan.scannedAt)}" +
                                    (scan.checkOutAt?.let { " • Out: ${TelemetryFormatters.formatShortTime(it)}" } ?: "") +
                                    (scan.verifiedBySupervisorCode?.let { " • Verified by $it" } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (scan.warningMessage.isNotBlank()) {
                                Text(scan.warningMessage, style = MaterialTheme.typography.labelSmall, color = CrimsonAlert)
                            }
                        }
                        StatusPill(
                            label = if (scan.isAuthorized) scan.scanType else "UNAUTHORIZED",
                            containerColor = if (scan.isAuthorized) EmeraldSoft else CrimsonSoft,
                            contentColor = if (scan.isAuthorized) EmeraldLive else CrimsonAlert
                        )
                    }
                }
            }
        }
    }

    previewZone?.let { zone ->
        QrWallPosterDialog(zone = zone, onDismiss = { previewZone = null })
    }
}
