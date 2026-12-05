package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.data.local.FeedbackCategory
import com.example.data.local.FeedbackPriority
import com.example.data.local.FeedbackRequestEntity
import com.example.data.local.FeedbackStatus
import com.example.data.local.UserRole
import com.example.device.MasterImportRowAction
import com.example.device.MasterStaffExcelEngine
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfficeCard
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
import com.example.ui.viewmodel.MasterOpsUiState
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsUiState

@Composable
fun AdminMasterStaffExcelScreen(
    admin: EmployeeEntity,
    officeState: OfficeOsUiState,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    val saveTemplateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MasterStaffExcelEngine.XLSX_MIME_TYPE)
    ) { uri ->
        if (uri != null) masterOpsViewModel.saveMasterStaffTemplateToUri(context, admin, uri)
    }

    val saveExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MasterStaffExcelEngine.XLSX_MIME_TYPE)
    ) { uri ->
        if (uri != null) masterOpsViewModel.saveMasterStaffExportToUri(context, admin, uri)
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) masterOpsViewModel.previewMasterStaffImportFromUri(admin, uri)
    }

    val isSuperAdmin = admin.role == UserRole.ADMIN &&
        (admin.isSuperAdmin || admin.employeeCode.equals("admin", ignoreCase = true))
    val scopedStaff = remember(officeState.allEmployees, isSuperAdmin, admin.companyId, admin.companyName) {
        officeState.allEmployees.filter { emp ->
            emp.role != UserRole.ADMIN && (
                isSuperAdmin ||
                    (admin.companyId.isNotBlank() && emp.companyId == admin.companyId) ||
                    emp.companyName.equals(admin.companyName, ignoreCase = true)
                )
        }
    }
    val activeStaffCount = remember(scopedStaff) {
        scopedStaff.count { it.isActive }
    }
    val inactiveStaffCount = remember(scopedStaff) {
        scopedStaff.count { !it.isActive }
    }
    val preview = masterState.pendingMasterStaffPreview

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("master_staff_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to Dashboard")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Master Staff Sheet",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Centralized Excel import & export for ${admin.companyName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    title = "Active Staff",
                    value = activeStaffCount.toString(),
                    subtitle = "Synced across portals",
                    icon = Icons.Outlined.CheckCircle,
                    accentColor = EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Inactive",
                    value = inactiveStaffCount.toString(),
                    subtitle = "Preserved safely",
                    icon = Icons.Outlined.History,
                    accentColor = AmberShift,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Actions Card
        item {
            OfficeCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.TableChart, contentDescription = null, tint = CobaltPrimary)
                    Column {
                        Text(
                            text = "Excel Template, Export & Safe Import",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Existing IDs update, new IDs create, Inactive deactivates. Unlisted employees are never deleted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Columns: ${MasterStaffExcelEngine.MASTER_HEADERS.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CobaltPrimary
                )

                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { saveTemplateLauncher.launch("KVWorkplace_Master_Staff_Template.xlsx") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("download_master_template_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Template")
                    }
                    OutlinedButton(
                        onClick = { masterOpsViewModel.shareMasterStaffTemplate(admin) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("share_master_template_button")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share Template", modifier = Modifier.size(16.dp))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { saveExportLauncher.launch("KVWorkplace_Master_Staff_Export.xlsx") },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("export_master_staff_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export Existing Staff")
                    }
                    OutlinedButton(
                        onClick = { masterOpsViewModel.shareMasterStaffExport(admin) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("share_master_export_button")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share Export", modifier = Modifier.size(16.dp))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        importFileLauncher.launch(
                            arrayOf(
                                MasterStaffExcelEngine.XLSX_MIME_TYPE,
                                "text/csv",
                                "text/comma-separated-values",
                                "application/octet-stream",
                                "*/*"
                            )
                        )
                    },
                    enabled = !masterState.isBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("import_master_staff_button")
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Import Updated Excel File (Preview First)")
                }
            }
        }

        // Import Preview before Confirmation
        if (preview != null) {
            item {
                OfficeCard(borderColor = CobaltPrimary) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Import Preview • ${preview.fileName}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            label = if (preview.errors.isEmpty()) "VALIDATED" else "${preview.errors.size} ERRORS",
                            containerColor = if (preview.errors.isEmpty()) EmeraldSoft else AmberSoft,
                            contentColor = if (preview.errors.isEmpty()) EmeraldLive else AmberShift
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusPill("+${preview.createCount} Create", EmeraldSoft, EmeraldLive)
                        StatusPill("${preview.updateCount} Update", CobaltContainer, CobaltPrimary)
                        StatusPill("${preview.deactivateCount} Deactivate", AmberSoft, AmberShift)
                        StatusPill("${preview.preservedMissingStaffCount} Unlisted Preserved", CobaltContainer, CobaltPrimary)
                    }

                    if (preview.errors.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CrimsonSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = CrimsonAlert, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "Validation Issues (skipped automatically)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CrimsonAlert
                                    )
                                }
                                preview.errors.take(8).forEach { err ->
                                    Text(
                                        text = "• $err",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CrimsonAlert
                                    )
                                }
                            }
                        }
                    }

                    if (preview.validItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Planned Changes (showing up to 10)",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        preview.validItems.take(10).forEach { item ->
                            val badgeColor = when (item.action) {
                                MasterImportRowAction.CREATE -> EmeraldSoft to EmeraldLive
                                MasterImportRowAction.UPDATE -> CobaltContainer to CobaltPrimary
                                MasterImportRowAction.DEACTIVATE -> AmberSoft to AmberShift
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.row.employeeCode} • ${item.row.fullName}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
                                    )
                                    Text(
                                        text = "${item.row.mobileNumber} • ${item.row.building} • ${item.row.floor}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(item.action.name, badgeColor.first, badgeColor.second)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = masterOpsViewModel::dismissMasterStaffPreview,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cancel_master_import_button")
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = { masterOpsViewModel.confirmPendingMasterStaffImport(admin) },
                            enabled = preview.validItems.isNotEmpty() && !masterState.isBusy,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("confirm_master_import_button")
                        ) {
                            Text("Confirm & Sync")
                        }
                    }
                }
            }
        }

        // Import History & Error Reports
        item {
            SectionHeader(
                title = "Import History & Error Reports",
                subtitle = "${masterState.staffImportHistory.size} recorded upload(s)"
            )
        }

        if (masterState.staffImportHistory.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.History,
                    title = "No Master Sheet Imports Yet",
                    description = "Download the template or export existing staff, make edits in Excel, and upload to preview changes."
                )
            }
        } else {
            items(masterState.staffImportHistory.take(20), key = { it.id }) { hist ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = hist.fileName,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "By ${hist.importedByCode} • ${TelemetryFormatters.formatDateTime(hist.importedAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = if (hist.errorCount == 0) "CLEAN" else "${hist.errorCount} ERRORS",
                            containerColor = if (hist.errorCount == 0) EmeraldSoft else AmberSoft,
                            contentColor = if (hist.errorCount == 0) EmeraldLive else AmberShift
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Rows: ${hist.totalRows} • Created: ${hist.createdCount} • Updated: ${hist.updatedCount} • Deactivated: ${hist.deactivatedCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CobaltPrimary
                    )
                    if (hist.errorReportLines.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = hist.errorReportLines,
                            style = MaterialTheme.typography.labelSmall,
                            color = CrimsonAlert
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
fun AdminShiftRosterMonitorScreen(
    admin: EmployeeEntity,
    officeState: OfficeOsUiState,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val isSuperAdmin = admin.role == UserRole.ADMIN &&
        (admin.isSuperAdmin || admin.employeeCode.equals("admin", ignoreCase = true))
    val supervisors = remember(officeState.allEmployees, isSuperAdmin, admin.companyId, admin.companyName) {
        officeState.allEmployees.filter { emp ->
            emp.role == UserRole.SUPERVISOR && emp.isActive && (
                isSuperAdmin ||
                    (admin.companyId.isNotBlank() && emp.companyId == admin.companyId) ||
                    emp.companyName.equals(admin.companyName, ignoreCase = true)
                )
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("admin_roster_back_button")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to Dashboard")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Supervisors & Shift Rosters",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Monitor all supervisors and daily shift assignments across buildings",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            SectionHeader(
                title = "Active Supervisors (${supervisors.size})",
                subtitle = "Authorized shift managers synced from Master Staff Sheet"
            )
        }

        items(supervisors, key = { it.id }) { sup ->
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${sup.fullName} (${sup.employeeCode})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${sup.designation} • ${sup.contactNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${sup.buildingName} • ${sup.assignedFloorName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CobaltPrimary
                        )
                    }
                    StatusPill("ACTIVE", EmeraldSoft, EmeraldLive)
                }
            }
        }

        item {
            SectionHeader(
                title = "Daily Shift Rosters (${masterState.dailyShiftRosters.size})",
                subtitle = "Live schedule changes published by Supervisors"
            )
        }

        if (masterState.dailyShiftRosters.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.CalendarMonth,
                    title = "No Daily Shift Rosters Saved Yet",
                    description = "Rosters created by Supervisors in the Supervisor Portal appear here automatically."
                )
            }
        } else {
            items(masterState.dailyShiftRosters, key = { it.id }) { roster: DailyShiftRosterEntity ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${roster.employeeCode} • ${roster.employeeName}",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "${roster.buildingName} • ${roster.floorName} • ${roster.workArea}",
                                style = MaterialTheme.typography.bodySmall,
                                color = CobaltPrimary
                            )
                            Text(
                                text = "${roster.rosterDate} • ${roster.shiftName} (${roster.shiftWindowLabel()}) • By ${roster.updatedByCode}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(roster.shiftName.substringBefore(" "), CobaltContainer, CobaltPrimary)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
fun FeedbackChangeRequestHubScreen(
    actor: EmployeeEntity,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }

    var showNewDialog by rememberSaveable { mutableStateOf(false) }
    var respondingTicket by remember { mutableStateOf<FeedbackRequestEntity?>(null) }

    val visibleFeedback = remember(masterState.feedbackRequests, actor.id, actor.role, actor.companyName) {
        masterOpsViewModel.repository.portalManager.filterVisibleFeedback(actor, masterState.feedbackRequests)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("feedback_back_button")) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    }
                    Column {
                        Text(
                            text = "Feedback & Change Requests",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Send requests or suggestions directly to the Backend Team",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = { showNewDialog = true },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_submit_feedback_button")
            ) {
                Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Submit New Feedback / Change Request")
            }
        }

        if (visibleFeedback.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Feedback,
                    title = "No Feedback Tickets Yet",
                    description = "Submit suggestions, data correction requests, or improvement ideas for the Backend Team."
                )
            }
        } else {
            items(visibleFeedback, key = { it.id }) { req ->
                val (bg, fg) = when (req.status) {
                    FeedbackStatus.COMPLETED -> EmeraldSoft to EmeraldLive
                    FeedbackStatus.DECLINED -> CrimsonSoft to CrimsonAlert
                    FeedbackStatus.IN_REVIEW, FeedbackStatus.PLANNED, FeedbackStatus.IN_PROGRESS -> AmberSoft to AmberShift
                    else -> CobaltContainer to CobaltPrimary
                }
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${req.ticketCode} • ${req.title}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(FeedbackStatus.displayLabel(req.status), bg, fg)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${req.category} • Priority: ${req.priority} • By ${req.submittedByName} (${req.submittedByRole})",
                        style = MaterialTheme.typography.labelSmall,
                        color = CobaltPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = req.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (req.backendTeamResponse.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = EmeraldSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "Backend Team Response (${req.updatedByCode.orEmpty().ifBlank { "Team" }})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = EmeraldLive
                                )
                                Text(
                                    text = req.backendTeamResponse,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = TelemetryFormatters.formatDateTime(req.createdAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (actor.role == UserRole.ADMIN) {
                            TextButton(
                                onClick = { respondingTicket = req },
                                modifier = Modifier.testTag("respond_feedback_${req.ticketCode}")
                            ) {
                                Text("Update / Respond")
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }

    if (showNewDialog) {
        SubmitFeedbackDialog(
            isBusy = masterState.isBusy,
            onDismiss = { showNewDialog = false },
            onSubmit = { category, priority, title, description ->
                masterOpsViewModel.submitFeedbackRequest(
                    actor = actor,
                    category = category,
                    priority = priority,
                    title = title,
                    description = description,
                    onSubmitted = { showNewDialog = false }
                )
            }
        )
    }

    respondingTicket?.let { ticket ->
        var selectedStatus by remember(ticket.id) { mutableStateOf(ticket.status) }
        var responseText by remember(ticket.id) { mutableStateOf(ticket.backendTeamResponse) }

        AlertDialog(
            onDismissRequest = { respondingTicket = null },
            title = { Text("Respond to ${ticket.ticketCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = ticket.title,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FeedbackStatus.all.forEach { st ->
                            FilterChip(
                                selected = selectedStatus == st,
                                onClick = { selectedStatus = st },
                                label = { Text(st.replace("_", " ")) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = responseText,
                        onValueChange = { responseText = it },
                        label = { Text("Backend Team Response") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        masterOpsViewModel.updateFeedbackRequest(
                            admin = actor,
                            requestId = ticket.id,
                            newStatus = selectedStatus,
                            backendTeamResponse = responseText
                        )
                        respondingTicket = null
                    }
                ) {
                    Text("Save Update")
                }
            },
            dismissButton = {
                TextButton(onClick = { respondingTicket = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun SubmitFeedbackDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (category: String, priority: String, title: String, description: String) -> Unit
) {
    var category by rememberSaveable { mutableStateOf(FeedbackCategory.all.first()) }
    var priority by rememberSaveable { mutableStateOf(FeedbackPriority.MEDIUM) }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send Feedback to Backend Team") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Category", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FeedbackCategory.all.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                Text("Priority", style = MaterialTheme.typography.labelSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FeedbackPriority.all.forEach { p ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = { Text(p) }
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Short Title") },
                    placeholder = { Text("e.g., Add Night Shift preset for Tower B") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("feedback_title_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Request Details") },
                    placeholder = { Text("Describe the change or issue for the backend team...") },
                    minLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("feedback_description_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(category, priority, title, description) },
                enabled = !isBusy && title.trim().length >= 3 && description.trim().length >= 8,
                modifier = Modifier.testTag("confirm_submit_feedback_button")
            ) {
                Text("Submit")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
