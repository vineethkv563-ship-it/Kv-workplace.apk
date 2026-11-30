package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.DailyShiftRosterEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.HousekeepingCatalog
import com.example.data.local.UserRole
import com.example.data.repository.FloorStaffGroup
import com.example.data.repository.StaffFloorStatusItem
import com.example.device.WorkAppLauncher
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.viewmodel.HousekeepingUiState
import com.example.ui.viewmodel.MasterOpsUiState
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ShiftTimingPreset(
    val label: String,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int
)

private val shiftPresets = listOf(
    ShiftTimingPreset("Morning Shift", 7, 0, 16, 0),
    ShiftTimingPreset("General Shift", 9, 0, 18, 0),
    ShiftTimingPreset("Afternoon Shift", 14, 0, 23, 0),
    ShiftTimingPreset("Night Shift", 22, 0, 7, 0)
)

/**
 * Supervisor Portal — Floor-Wise Staff Directory:
 * - Select Building & Floor dynamically
 * - Displays active assigned staff with Employee ID & Name, Mobile Number, Designation, Floor & Work Area, Current Shift
 * - Provides a direct Call Staff button beside every employee (Intent.ACTION_DIAL)
 * - Strictly excludes inactive employees
 */
@Composable
fun SupervisorFloorDirectoryScreen(
    supervisor: EmployeeEntity,
    officeState: OfficeOsUiState,
    hkState: HousekeepingUiState,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel,
    onInspectAlertStaff: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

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
            dailyRosters = masterState.dailyShiftRosters
        )
    }

    var selectedFloorId by rememberSaveable { mutableStateOf(floorGroups.firstOrNull()?.floor?.id ?: "") }
    val selectedFloorGroup: FloorStaffGroup? = floorGroups.firstOrNull { it.floor.id == selectedFloorId }
        ?: floorGroups.firstOrNull()

    val totalAssigned = floorGroups.sumOf { it.totalAssignedCount }
    val totalWorking = floorGroups.sumOf { it.workingCount }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Floor-Wise Staff Directory",
                subtitle = "Select Building & Floor to view active staff and call them directly"
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    title = "Working Now",
                    value = totalWorking.toString(),
                    subtitle = "Active on shift",
                    icon = Icons.Outlined.Groups,
                    accentColor = EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Active Assigned",
                    value = totalAssigned.toString(),
                    subtitle = "Across ${floorGroups.size} floors",
                    icon = Icons.Outlined.Apartment,
                    accentColor = CobaltPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Building & Floor selectors
        item {
            OfficeCard {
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

                Spacer(modifier = Modifier.height(8.dp))
                Text("Floor", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    floorGroups.forEach { group ->
                        FilterChip(
                            selected = selectedFloorGroup?.floor?.id == group.floor.id,
                            onClick = { selectedFloorId = group.floor.id },
                            label = { Text("${group.floor.name} (${group.totalAssignedCount})") },
                            modifier = Modifier.testTag("dir_floor_${group.floor.name.replace(" ", "_").lowercase()}")
                        )
                    }
                }
            }
        }

        if (selectedFloorGroup == null) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Groups,
                    title = "No Active Floors Configured",
                    description = "Floors configured by Admin will appear here automatically."
                )
            }
        } else {
            item {
                SectionHeader(
                    title = "${selectedFloorGroup.floor.name} • Active Staff",
                    subtitle = "${selectedFloorGroup.workingCount} working • ${selectedFloorGroup.totalAssignedCount} assigned"
                )
            }

            selectedFloorGroup.areaGroups.forEach { areaGroup ->
                item(key = "area_hdr_${selectedFloorGroup.floor.id}_${areaGroup.areaName}") {
                    Text(
                        text = areaGroup.areaName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = CobaltPrimary
                    )
                }

                if (areaGroup.staff.isEmpty()) {
                    item(key = "area_empty_${selectedFloorGroup.floor.id}_${areaGroup.areaName}") {
                        OfficeCard {
                            Text(
                                text = "No Staff Assigned",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(
                        items = areaGroup.staff,
                        key = { "${selectedFloorGroup.floor.id}_${areaGroup.areaName}_${it.employee.id}" }
                    ) { item: StaffFloorStatusItem ->
                        val emp = item.employee
                        val shiftWindow = "${emp.shiftName} (${"%02d:%02d".format(emp.shiftStartHour, emp.shiftStartMinute)}–${"%02d:%02d".format(emp.shiftEndHour, emp.shiftEndMinute)})"
                        val (statusBg, statusFg) = when (item.shiftStatusLabel) {
                            "Working" -> EmeraldSoft to EmeraldLive
                            "Shift Completed" -> CobaltContainer to CobaltPrimary
                            else -> AmberSoft to AmberShift
                        }

                        OfficeCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${emp.fullName} (${emp.employeeCode})",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = "${emp.designation} • ${emp.contactNumber.ifBlank { "No number" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "${emp.buildingName} • ${item.floorName} • ${item.areaName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CobaltPrimary
                                    )
                                    Text(
                                        text = "Shift: $shiftWindow" +
                                            if (item.isWorkingNow) " • Worked ${item.workingDurationMinutes / 60}h ${item.workingDurationMinutes % 60}m" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(item.shiftStatusLabel, statusBg, statusFg)
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val res = WorkAppLauncher.openPhoneDialer(context, emp.contactNumber, emp.fullName)
                                        onShowMessage(
                                            res.fold(
                                                onSuccess = { "Opening dialer for ${emp.fullName} (${emp.contactNumber})..." },
                                                onFailure = { it.message ?: "Unable to open phone dialer." }
                                            )
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("call_staff_${emp.employeeCode}")
                                ) {
                                    Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Call Staff")
                                }

                                if (item.activeAlertId != null) {
                                    OutlinedButton(
                                        onClick = { onInspectAlertStaff(emp.id) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = CrimsonAlert, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Alert", color = CrimsonAlert)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

/**
 * Supervisor Portal — Daily Shift Roster Management:
 * - Add and update daily shifts for active staff
 * - Assign building, floor, work area, and shift timings
 * - View floor-wise availability and live synced daily roster
 */
@Composable
fun SupervisorShiftRosterScreen(
    supervisor: EmployeeEntity,
    officeState: OfficeOsUiState,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel,
    modifier: Modifier = Modifier
) {
    val todayDate = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var rosterDate by rememberSaveable { mutableStateOf(todayDate) }

    val activeStaff = remember(officeState.allEmployees, supervisor.companyName) {
        officeState.allEmployees.filter {
            it.role == UserRole.EMPLOYEE &&
                it.isActive &&
                it.normalizedCompanyKey() == supervisor.normalizedCompanyKey()
        }
    }
    var selectedEmployeeId by rememberSaveable(activeStaff) {
        mutableStateOf(activeStaff.firstOrNull()?.id.orEmpty())
    }
    val selectedEmployee = activeStaff.firstOrNull { it.id == selectedEmployeeId } ?: activeStaff.firstOrNull()

    val buildings = remember(officeState.allEmployees) {
        (HousekeepingCatalog.buildings + officeState.allEmployees.map { it.buildingName })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }
    var selectedBuilding by rememberSaveable(buildings) { mutableStateOf(buildings.first()) }

    val activeFloors = remember(masterState.floors) {
        masterState.floors.filter { it.isActive }.sortedBy { it.sortOrder }
    }
    var selectedFloorName by rememberSaveable(activeFloors) {
        mutableStateOf(activeFloors.lastOrNull()?.name ?: "7th Floor")
    }

    val areasForFloor = remember(masterState.areas, activeFloors, selectedFloorName) {
        val floorId = activeFloors.firstOrNull { it.name.equals(selectedFloorName, ignoreCase = true) }?.id
        val dynamicAreas = masterState.areas.filter { it.isActive && it.floorId == floorId }.map { it.name }
        dynamicAreas.ifEmpty { listOf("Restroom", "Pantry", "Workstation") }
    }
    var selectedWorkArea by rememberSaveable(areasForFloor) {
        mutableStateOf(areasForFloor.first())
    }
    if (selectedWorkArea !in areasForFloor && areasForFloor.isNotEmpty()) {
        selectedWorkArea = areasForFloor.first()
    }

    var selectedPresetIdx by rememberSaveable { mutableIntStateOf(0) }
    var notes by rememberSaveable { mutableStateOf("") }

    val todayRosters = remember(masterState.dailyShiftRosters, rosterDate, supervisor.companyName) {
        masterState.dailyShiftRosters.filter {
            it.rosterDate == rosterDate &&
                it.companyName.trim().lowercase(Locale.US) == supervisor.normalizedCompanyKey()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Daily Shift Roster",
                subtitle = "Assign shifts, buildings, floors & work areas — syncs immediately to Staff & Admin"
            )
        }

        // Shift Roster Assignment Form
        item {
            OfficeCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = CobaltPrimary)
                    Text("Add / Update Daily Shift", style = MaterialTheme.typography.titleMedium)
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = rosterDate,
                    onValueChange = { rosterDate = it },
                    label = { Text("Roster Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("roster_date_input")
                )

                Spacer(modifier = Modifier.height(10.dp))
                Text("Select Active Staff", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeStaff.forEach { emp ->
                        FilterChip(
                            selected = selectedEmployee?.id == emp.id,
                            onClick = { selectedEmployeeId = emp.id },
                            label = { Text("${emp.employeeCode} • ${emp.fullName.substringBefore(' ')}") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("Building", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    buildings.forEach { b ->
                        FilterChip(
                            selected = selectedBuilding == b,
                            onClick = { selectedBuilding = b },
                            label = { Text(b) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("Floor", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeFloors.forEach { f ->
                        FilterChip(
                            selected = selectedFloorName == f.name,
                            onClick = { selectedFloorName = f.name },
                            label = { Text(f.name) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("Work Area", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    areasForFloor.forEach { area ->
                        FilterChip(
                            selected = selectedWorkArea == area,
                            onClick = { selectedWorkArea = area },
                            label = { Text(area) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("Shift Timing", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    shiftPresets.forEachIndexed { idx, preset ->
                        FilterChip(
                            selected = selectedPresetIdx == idx,
                            onClick = { selectedPresetIdx = idx },
                            label = {
                                Text("${preset.label.substringBefore(' ')} (${"%02d:%02d".format(preset.startHour, preset.startMinute)}–${"%02d:%02d".format(preset.endHour, preset.endMinute)})")
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Shift Notes (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        val emp = selectedEmployee ?: return@Button
                        val preset = shiftPresets[selectedPresetIdx]
                        masterOpsViewModel.upsertDailyShiftRoster(
                            actor = supervisor,
                            rosterDate = rosterDate,
                            targetEmployeeId = emp.id,
                            buildingName = selectedBuilding,
                            floorName = selectedFloorName,
                            workArea = selectedWorkArea,
                            shiftName = preset.label,
                            startHour = preset.startHour,
                            startMinute = preset.startMinute,
                            endHour = preset.endHour,
                            endMinute = preset.endMinute,
                            notes = notes,
                            onSaved = { notes = "" }
                        )
                    },
                    enabled = selectedEmployee != null && !masterState.isBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("save_daily_roster_button")
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save & Sync Daily Shift")
                }
            }
        }

        // Scheduled Roster List
        item {
            SectionHeader(
                title = "Scheduled Roster for $rosterDate",
                subtitle = "${todayRosters.size} staff assignment(s)"
            )
        }

        if (todayRosters.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Schedule,
                    title = "No Shifts Scheduled for $rosterDate",
                    description = "Use the form above to assign staff to buildings, floors, and work areas."
                )
            }
        } else {
            items(todayRosters, key = { it.id }) { entry: DailyShiftRosterEntity ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${entry.employeeCode} • ${entry.employeeName}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "${entry.buildingName} • ${entry.floorName} • ${entry.workArea}",
                                style = MaterialTheme.typography.bodySmall,
                                color = CobaltPrimary
                            )
                            Text(
                                text = "${entry.shiftName} (${entry.shiftWindowLabel()})" +
                                    if (entry.notes.isNotBlank()) " • ${entry.notes}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill("SYNCED", EmeraldSoft, EmeraldLive)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}
