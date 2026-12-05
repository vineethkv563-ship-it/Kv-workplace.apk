package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Publish
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.example.data.local.WeeklyRosterEntryEntity
import com.example.data.local.WeeklyRosterStatus
import com.example.device.WeeklyRosterExcelEngine
import com.example.ui.components.EmptyLedgerCard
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
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.viewmodel.EnterprisePortalUiState
import com.example.ui.viewmodel.EnterprisePortalViewModel
import com.example.ui.viewmodel.OfficeOsUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val SHORT_DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/**
 * Weekly Office Reporting Duty Roster Management (Supervisor & Admin).
 * Strictly tracks which staff report to the office and which shift they are assigned (A, B, B2, C, WO, Leave, Holiday + Admin custom).
 * Separate from floor cleaning/housekeeping area allocation.
 */
@Composable
fun SupervisorWeeklyRosterScreen(
    actor: EmployeeEntity,
    officeState: OfficeOsUiState,
    enterpriseState: EnterprisePortalUiState,
    enterpriseViewModel: EnterprisePortalViewModel,
    modifier: Modifier = Modifier
) {
    val isSuperAdmin = actor.role == UserRole.ADMIN &&
        (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    val selectedWeekStart = remember(weekOffset) {
        val monday = WeeklyRosterExcelEngine.currentWeekMondayIso()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance().apply {
            time = fmt.parse(monday) ?: Date()
            add(Calendar.DAY_OF_MONTH, weekOffset * 7)
        }
        fmt.format(cal.time)
    }
    val dayHeaders = remember(selectedWeekStart) { WeeklyRosterExcelEngine.weekDateHeaders(selectedWeekStart) }
    val activeRoster = remember(enterpriseState.weeklyRosters, selectedWeekStart) {
        enterpriseState.weeklyRosters.firstOrNull { it.weekStartDate == selectedWeekStart }
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCompanyFilter by rememberSaveable(isSuperAdmin, actor.companyName) {
        mutableStateOf(if (isSuperAdmin) "ALL" else actor.companyName)
    }
    val effectiveCompanyFilter = if (isSuperAdmin) selectedCompanyFilter else actor.companyName
    var selectedBuildingFilter by rememberSaveable { mutableStateOf("ALL") }
    var selectedFloorFilter by rememberSaveable { mutableStateOf("ALL") }
    var editingCell by remember { mutableStateOf<Pair<WeeklyRosterEntryEntity, Int>?>(null) }

    val eligibleStaff = remember(officeState.allEmployees, actor, isSuperAdmin) {
        officeState.allEmployees.filter { emp ->
            emp.role == UserRole.EMPLOYEE &&
                emp.isActive &&
                (isSuperAdmin || emp.companyId == actor.companyId || emp.companyName.equals(actor.companyName, ignoreCase = true))
        }
    }

    val rawEntries = remember(enterpriseState.weeklyRosterEntries, activeRoster?.id) {
        if (activeRoster == null) emptyList()
        else enterpriseState.weeklyRosterEntries.filter { it.rosterId == activeRoster.id }
    }

    val filteredEntries = remember(
        rawEntries,
        searchQuery,
        effectiveCompanyFilter,
        selectedBuildingFilter,
        selectedFloorFilter
    ) {
        val q = searchQuery.trim().lowercase(Locale.US)
        rawEntries.filter { e ->
            (q.isBlank() || e.employeeCode.lowercase(Locale.US).contains(q) || e.employeeName.lowercase(Locale.US).contains(q)) &&
                (effectiveCompanyFilter == "ALL" || e.companyName.equals(effectiveCompanyFilter, true)) &&
                (selectedBuildingFilter == "ALL" || e.buildingName.equals(selectedBuildingFilter, true)) &&
                (selectedFloorFilter == "ALL" || e.floorName.equals(selectedFloorFilter, true))
        }
    }

    val activeShifts = remember(enterpriseState.shiftConfigs) {
        enterpriseState.shiftConfigs.filter { it.isActive }
    }

    val importPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            enterpriseViewModel.importRosterFromUri(uri, selectedWeekStart)
        }
    }

    val companies = remember(enterpriseState.companies, isSuperAdmin) {
        if (isSuperAdmin) {
            listOf("ALL") + enterpriseState.companies.filter { it.isActive }.map { it.name }.distinct()
        } else {
            emptyList()
        }
    }
    val buildings = remember(enterpriseState.buildings, effectiveCompanyFilter) {
        listOf("ALL") + enterpriseState.buildings
            .filter { it.isActive && (effectiveCompanyFilter == "ALL" || it.companyName.equals(effectiveCompanyFilter, true)) }
            .map { it.name }
            .distinct()
    }
    val floors = remember(enterpriseState.orgFloors, effectiveCompanyFilter, selectedBuildingFilter) {
        listOf("ALL") + enterpriseState.orgFloors
            .filter {
                it.isActive &&
                    (effectiveCompanyFilter == "ALL" || it.companyName.equals(effectiveCompanyFilter, true)) &&
                    (selectedBuildingFilter == "ALL" || it.buildingName.equals(selectedBuildingFilter, true))
            }
            .map { it.name }
            .distinct()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Week Selector & Status Header
        item {
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = CobaltPrimary)
                            Column {
                                Text("Weekly Office Duty Roster", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Week: $selectedWeekStart to ${WeeklyRosterExcelEngine.weekEndFromMonday(selectedWeekStart)}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CobaltPrimary
                                )
                            }
                        }
                        StatusPill(
                            label = activeRoster?.status ?: "NOT CREATED",
                            containerColor = when (activeRoster?.status) {
                                WeeklyRosterStatus.PUBLISHED -> EmeraldSoft
                                WeeklyRosterStatus.DRAFT -> AmberSoft
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = when (activeRoster?.status) {
                                WeeklyRosterStatus.PUBLISHED -> EmeraldLive
                                WeeklyRosterStatus.DRAFT -> AmberShift
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { weekOffset -= 1 }, modifier = Modifier.weight(1f).testTag("roster_prev_week_btn")) {
                            Text("Prev Week")
                        }
                        OutlinedButton(onClick = { weekOffset = 0 }, modifier = Modifier.weight(1f).testTag("roster_current_week_btn")) {
                            Text("This Week")
                        }
                        OutlinedButton(onClick = { weekOffset += 1 }, modifier = Modifier.weight(1f).testTag("roster_next_week_btn")) {
                            Text("Next Week")
                        }
                    }

                    // Action buttons: Create / Copy Previous Week / Draft / Publish
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                enterpriseViewModel.createOrOpenWeeklyRoster(
                                    actor = actor,
                                    weekStartIso = selectedWeekStart,
                                    companyName = if (effectiveCompanyFilter == "ALL") actor.companyName else effectiveCompanyFilter,
                                    buildingName = if (selectedBuildingFilter == "ALL") "" else selectedBuildingFilter,
                                    floorName = if (selectedFloorFilter == "ALL") "" else selectedFloorFilter,
                                    autoPopulateEmployees = eligibleStaff
                                )
                            },
                            modifier = Modifier.testTag("weekly_roster_create_populate_btn")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (activeRoster == null) "Create & Add Staff" else "Sync Missing Staff")
                        }
                        OutlinedButton(
                            onClick = { enterpriseViewModel.copyPreviousWeekRoster(actor, selectedWeekStart) },
                            modifier = Modifier.testTag("weekly_roster_copy_prev_btn")
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy Previous Week")
                        }
                        if (activeRoster != null) {
                            OutlinedButton(
                                onClick = { enterpriseViewModel.updateRosterStatus(actor, activeRoster, WeeklyRosterStatus.DRAFT) },
                                modifier = Modifier.testTag("weekly_roster_save_draft_btn")
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Save Draft")
                            }
                            Button(
                                onClick = { enterpriseViewModel.updateRosterStatus(actor, activeRoster, WeeklyRosterStatus.PUBLISHED) },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive, contentColor = Color.White),
                                modifier = Modifier.testTag("weekly_roster_publish_btn")
                            ) {
                                Icon(Icons.Outlined.Publish, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Publish Roster")
                            }
                        }
                    }

                    // Real Excel (.xlsx) Export, Template & Import Bar
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val scopeLabel = buildString {
                                    append(if (effectiveCompanyFilter == "ALL") "All Companies" else effectiveCompanyFilter)
                                    if (selectedBuildingFilter != "ALL") append(" / $selectedBuildingFilter")
                                    if (selectedFloorFilter != "ALL") append(" / $selectedFloorFilter")
                                }
                                enterpriseViewModel.exportWeeklyRosterXlsx(selectedWeekStart, scopeLabel, filteredEntries)
                            },
                            enabled = filteredEntries.isNotEmpty(),
                            modifier = Modifier.testTag("weekly_roster_export_xlsx_btn")
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Export Excel (.xlsx)")
                        }
                        OutlinedButton(
                            onClick = { enterpriseViewModel.downloadRosterTemplateXlsx(selectedWeekStart, eligibleStaff) },
                            modifier = Modifier.testTag("weekly_roster_template_btn")
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Download Template")
                        }
                        OutlinedButton(
                            onClick = {
                                importPicker.launch(
                                    arrayOf(
                                        WeeklyRosterExcelEngine.XLSX_MIME_TYPE,
                                        "text/csv",
                                        "text/comma-separated-values",
                                        "application/vnd.ms-excel",
                                        "*/*"
                                    )
                                )
                            },
                            modifier = Modifier.testTag("weekly_roster_import_xlsx_btn")
                        ) {
                            Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Import Excel/CSV")
                        }
                    }
                }
            }
        }

        // 2. Search & Dynamic Company / Building / Floor Filters
        item {
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search by EMP ID or Employee Name") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("weekly_roster_search_input")
                    )
                    if (isSuperAdmin && companies.size > 2) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            companies.forEach { c ->
                                FilterChip(selected = selectedCompanyFilter == c, onClick = { selectedCompanyFilter = c; selectedBuildingFilter = "ALL"; selectedFloorFilter = "ALL" }, label = { Text(if (c == "ALL") "All Companies" else c) })
                            }
                        }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        buildings.forEach { b ->
                            FilterChip(selected = selectedBuildingFilter == b, onClick = { selectedBuildingFilter = b; selectedFloorFilter = "ALL" }, label = { Text(if (b == "ALL") "All Buildings" else b) })
                        }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        floors.forEach { f ->
                            FilterChip(selected = selectedFloorFilter == f, onClick = { selectedFloorFilter = f }, label = { Text(if (f == "ALL") "All Floors" else f) })
                        }
                    }
                }
            }
        }

        // 3. Roster Entries Table Cards (EMP ID | Name | Designation | Mon..Sun clickable shift cells)
        item {
            val missingCells = filteredEntries.sumOf { it.missingDaysCount() }
            SectionHeader(
                title = "Staff Weekly Shift Schedule (${filteredEntries.size})",
                subtitle = if (missingCells > 0) "$missingCells missing shift assignment(s) highlighted in red" else "Tap any day pill to change shift code"
            )
        }

        if (filteredEntries.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.CalendarMonth,
                    title = "No Staff Scheduled for Week $selectedWeekStart",
                    description = "Tap 'Create & Add Staff', 'Copy Previous Week', or 'Import Excel/CSV' to build this week's office reporting duty roster."
                )
            }
        } else {
            items(filteredEntries, key = { it.id }) { entry ->
                val shifts = entry.shiftsList()
                val hasMissing = entry.missingDaysCount() > 0
                OfficeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${entry.employeeCode} • ${entry.employeeName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${entry.designation} • ${entry.buildingName} / ${entry.floorName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (hasMissing) {
                                StatusPill(label = "${entry.missingDaysCount()} MISSING", containerColor = CrimsonSoft, contentColor = CrimsonAlert)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            shifts.forEachIndexed { dayIdx, code ->
                                val isMissing = code.isBlank()
                                val isOff = code.equals("WO", true) || code.equals("Leave", true) || code.equals("Holiday", true)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = when {
                                        isMissing -> CrimsonSoft
                                        isOff -> AmberSoft
                                        else -> CobaltContainer
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        when {
                                            isMissing -> CrimsonAlert
                                            isOff -> AmberShift.copy(alpha = 0.5f)
                                            else -> CobaltPrimary.copy(alpha = 0.4f)
                                        }
                                    ),
                                    modifier = Modifier
                                        .clickable { editingCell = entry to dayIdx }
                                        .testTag("roster_cell_${entry.employeeCode}_$dayIdx")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = SHORT_DAYS[dayIdx],
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = if (isMissing) "?" else code,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = when {
                                                isMissing -> CrimsonAlert
                                                isOff -> AmberShift
                                                else -> CobaltPrimary
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Roster Import History Audit
        if (enterpriseState.rosterImportHistory.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Roster Excel Import History (${enterpriseState.rosterImportHistory.size})",
                    subtitle = "Recorded uploads with valid/invalid row counts"
                )
            }
            items(enterpriseState.rosterImportHistory.take(8), key = { it.id }) { imp ->
                OfficeCard {
                    Text("${imp.fileName} • Week ${imp.weekStartDate}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(imp.summary, style = MaterialTheme.typography.bodySmall)
                    Text("Uploaded by ${imp.uploadedByName} (${imp.uploadedByCode})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    // Shift Picker Dialog for a specific employee & day cell
    val cellEdit = editingCell
    if (cellEdit != null) {
        val (entry, dayIdx) = cellEdit
        AlertDialog(
            onDismissRequest = { editingCell = null },
            title = { Text("${entry.employeeName} — ${dayHeaders.getOrElse(dayIdx) { SHORT_DAYS[dayIdx] }}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Select a configured shift code:", style = MaterialTheme.typography.bodySmall)
                    activeShifts.forEach { shift ->
                        OutlinedButton(
                            onClick = {
                                enterpriseViewModel.updateRosterShift(actor, entry, dayIdx, shift.code)
                                editingCell = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(shift.summaryLabel())
                        }
                    }
                    TextButton(
                        onClick = {
                            enterpriseViewModel.updateRosterShift(actor, entry, dayIdx, "")
                            editingCell = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Day Shift", color = CrimsonAlert)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingCell = null }) { Text("Close") }
            }
        )
    }

    // Excel / CSV Import Validation Preview Dialog (Valid vs Invalid + Download Error CSV + Overwrite Confirmation)
    val preview = enterpriseState.rosterImportPreview
    if (preview != null) {
        AlertDialog(
            onDismissRequest = { enterpriseViewModel.clearRosterImportPreview() },
            icon = {
                Icon(
                    imageVector = if (preview.hasErrors) Icons.Outlined.WarningAmber else Icons.Outlined.FileUpload,
                    contentDescription = null,
                    tint = if (preview.hasErrors) AmberShift else CobaltPrimary
                )
            },
            title = { Text("Roster Import Preview (${preview.fileName})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Week: ${preview.weekStartDate}\nTotal rows: ${preview.totalRows} • Valid: ${preview.validRows.size} • Invalid: ${preview.invalidRows.size}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (preview.requiresOverwriteConfirmation) {
                        Surface(color = AmberSoft, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Warning: A weekly roster already exists for ${preview.weekStartDate}. Confirming import will overwrite existing rows for this week.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberShift,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    if (preview.invalidRows.isNotEmpty()) {
                        Text("Validation Errors (showing up to 6):", style = MaterialTheme.typography.labelMedium, color = CrimsonAlert)
                        preview.invalidRows.take(6).forEach { bad ->
                            Text(
                                text = "Row ${bad.rowNumber} (${bad.employeeCode.ifBlank { "No ID" }}): ${bad.errors.joinToString("; ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = CrimsonAlert
                            )
                        }
                        OutlinedButton(onClick = { enterpriseViewModel.downloadRosterImportErrors(preview) }) {
                            Text("Download Error Report (.csv)")
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = preview.validRows.isNotEmpty(),
                    onClick = { enterpriseViewModel.confirmRosterImport(actor, confirmOverwrite = true) },
                    modifier = Modifier.testTag("confirm_roster_import_button")
                ) {
                    Text(if (preview.requiresOverwriteConfirmation) "Overwrite & Import (${preview.validRows.size})" else "Import Valid (${preview.validRows.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { enterpriseViewModel.clearRosterImportPreview() }) { Text("Cancel") }
            }
        )
    }
}
