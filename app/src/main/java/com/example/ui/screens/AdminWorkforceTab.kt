package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddIcCall
import androidx.compose.material.icons.outlined.ContactEmergency
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.AllowedAppEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.FamilyEmergencyContactEntity
import com.example.data.local.ProfileChangeHistoryEntity
import com.example.data.local.ShiftContactType
import com.example.data.local.StaffGender
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorShiftSlot
import com.example.data.local.UserRole
import com.example.data.local.WorkAppCategory
import com.example.data.remote.CloudSyncStatusCard
import com.example.device.KvDevicePolicyController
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
import com.example.ui.viewmodel.OfficeOsUiState
import com.example.ui.viewmodel.ProfileUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminWorkforceTab(
    uiState: OfficeOsUiState,
    profileState: ProfileUiState,
    selectedCompanyFilter: String = "ALL",
    globalSupervisorDutyPhotoAccess: Boolean = false,
    onOpenMasterExcel: () -> Unit,
    onUpdateSupervisorBuildings: (EmployeeEntity, String) -> Unit,
    onToggleSupervisorPhotoPermission: (EmployeeEntity, Boolean) -> Unit,
    onToggleAllowedApp: (AllowedAppEntity, Boolean) -> Unit,
    onAddAllowedApp: (
        displayName: String,
        description: String,
        category: String,
        packageName: String,
        workingHoursOnly: Boolean
    ) -> Unit,
    onRemoveAllowedApp: (AllowedAppEntity) -> Unit,
    onSaveSupervisor: (
        existingId: String?,
        fullName: String,
        roleTitle: String,
        department: String,
        phoneNumber: String,
        shiftType: String,
        shiftWindow: String,
        contactType: String,
        supervisorGender: String,
        shiftName: String
    ) -> Unit,
    onDeleteSupervisor: (SupervisorDeploymentEntity) -> Unit,
    onEnrollEmployee: (
        employeeCode: String,
        fullName: String,
        department: String,
        designation: String,
        shiftName: String,
        startHour: Int,
        endHour: Int,
        initialPassword: String
    ) -> Unit,
    onToggleEmployeeStatus: (EmployeeEntity) -> Unit,
    onUpdateOfficialProfile: (
        employeeId: String,
        fullName: String,
        designation: String,
        department: String,
        companyName: String,
        workLocation: String,
        contactNumber: String,
        officialEmail: String,
        dateOfJoining: String,
        reportingSupervisor: String,
        photoPath: String?,
        onSaved: () -> Unit
    ) -> Unit,
    onSaveShiftRosterToUri: (Uri) -> Unit,
    onShareShiftRoster: () -> Unit,
    onImportShiftRosterFromUri: (Uri) -> Unit,
    onUpdateEmployeeShift: (
        employee: EmployeeEntity,
        shiftName: String,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ) -> Unit,
    onGoogleAuthSuccess: () -> Unit = {},
    onGoogleAuthError: (String) -> Unit = {},
    onForceSyncNow: () -> Unit = {},
    onDisconnectCloudSync: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showEnrollDialog by rememberSaveable { mutableStateOf(false) }
    var showAddAppDialog by rememberSaveable { mutableStateOf(false) }
    var editingSupervisor by remember { mutableStateOf<SupervisorDeploymentEntity?>(null) }
    var showSupervisorDialog by rememberSaveable { mutableStateOf(false) }
    var editingOfficialEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var viewingEmergencyEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var editingShiftEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }

    val saveRosterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) onSaveShiftRosterToUri(uri)
    }

    val importRosterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportShiftRosterFromUri(uri)
    }

    val currentAdmin = uiState.currentUser
    val isSuperAdmin = currentAdmin?.role == UserRole.ADMIN &&
        (currentAdmin.isSuperAdmin || currentAdmin.employeeCode.equals("admin", ignoreCase = true))
    val effectiveCompanyFilter = if (isSuperAdmin) {
        selectedCompanyFilter
    } else {
        currentAdmin?.companyName?.ifBlank { selectedCompanyFilter } ?: selectedCompanyFilter
    }

    val staff = remember(uiState.allEmployees, searchQuery, effectiveCompanyFilter, isSuperAdmin, currentAdmin?.companyId) {
        uiState.allEmployees
            .filter { emp ->
                emp.role == UserRole.EMPLOYEE &&
                    (
                        effectiveCompanyFilter == "ALL" ||
                            (!isSuperAdmin && !currentAdmin?.companyId.isNullOrBlank() && emp.companyId == currentAdmin?.companyId) ||
                            emp.companyName.equals(effectiveCompanyFilter, ignoreCase = true)
                        )
            }
            .filter {
                searchQuery.isBlank() ||
                    it.employeeCode.contains(searchQuery, ignoreCase = true) ||
                    it.fullName.contains(searchQuery, ignoreCase = true) ||
                    it.department.contains(searchQuery, ignoreCase = true)
            }
    }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var dpcRefreshTick by remember { mutableStateOf(0) }
    val dpcState = remember(uiState.allowedApps, dpcRefreshTick) {
        KvDevicePolicyController.inspectState(context, uiState.allowedApps)
    }
    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        dpcRefreshTick++
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // SECTION 0: Master Staff Sheet — Centralized Excel Template, Export, Preview & Import
        item(key = "master_staff_excel_panel") {
            OfficeCard {
                Text(
                    text = "Master Staff Sheet (Excel Import & Export)",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Download the 10-column Excel template, export existing staff, preview edits with duplicate/mobile validation, and sync across all portals without deleting unlisted staff.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onOpenMasterExcel,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_master_staff_excel_button")
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open Master Staff Excel Manager")
                }
            }
        }

        // SECTION 0B: Supervisor Authorized Locations & Duty Photos Access
        item(key = "supervisor_permissions_panel") {
            val supervisorAccounts = remember(uiState.allEmployees, effectiveCompanyFilter, isSuperAdmin, currentAdmin?.companyId) {
                uiState.allEmployees.filter {
                    it.role == UserRole.SUPERVISOR &&
                        (
                            effectiveCompanyFilter == "ALL" ||
                                (!isSuperAdmin && !currentAdmin?.companyId.isNullOrBlank() && it.companyId == currentAdmin?.companyId) ||
                                it.companyName.equals(effectiveCompanyFilter, ignoreCase = true)
                            )
                }
            }
            if (supervisorAccounts.isNotEmpty()) {
                OfficeCard {
                    Text(
                        text = "Supervisor Permissions & Authorized Locations",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Control each supervisor's Duty Photos access and authorized buildings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        supervisorAccounts.forEach { sup ->
                            var buildingsDraft by remember(sup.id, sup.authorizedBuildings) {
                                mutableStateOf(sup.authorizedBuildings)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                            text = "${sup.contactNumber} • ${sup.companyName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "Duty Photos",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Switch(
                                            checked = globalSupervisorDutyPhotoAccess || sup.canAccessDutyPhotos,
                                            enabled = !globalSupervisorDutyPhotoAccess,
                                            onCheckedChange = { granted ->
                                                onToggleSupervisorPhotoPermission(sup, granted)
                                            }
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = buildingsDraft,
                                        onValueChange = { buildingsDraft = it },
                                        label = { Text("Authorized Buildings (comma separated)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = { onUpdateSupervisorBuildings(sup, buildingsDraft) },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text("Save")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // SECTION 1: Admin-Controlled Authorized Application Management
        item(key = "app_control_header") {
            SectionHeader(
                title = "Authorized Applications (${uiState.allowedApps.count { it.isEnabled }}/${uiState.allowedApps.size})",
                subtitle = "Add, remove, categorize & toggle apps allowed during working hours",
                trailing = {
                    Button(
                        onClick = { showAddAppDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier.testTag("admin_add_approved_app_button")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add App")
                    }
                }
            )
        }

        item(key = "app_control_card") {
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    uiState.allowedApps.forEachIndexed { index, app ->
                        val (icon, tint) = appVisualSpec(app.appKey)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(tint.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = app.displayName,
                                        tint = tint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = app.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        StatusPill(
                                            label = app.category,
                                            containerColor = CobaltContainer,
                                            contentColor = CobaltPrimary
                                        )
                                    }
                                    Text(
                                        text = if (app.packageName.isNotBlank()) {
                                            "${app.description} • ${app.packageName}"
                                        } else {
                                            app.description
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (app.workingHoursOnly) {
                                        Text(
                                            text = "Active shift / working hours only",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = EmeraldLive
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = app.isEnabled,
                                    onCheckedChange = { enabled -> onToggleAllowedApp(app, enabled) },
                                    modifier = Modifier.testTag("admin_app_toggle_${app.appKey}")
                                )
                                IconButton(
                                    onClick = { onRemoveAllowedApp(app) },
                                    modifier = Modifier.testTag("admin_remove_app_${app.appKey}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Remove ${app.displayName}",
                                        tint = CrimsonAlert,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        if (index < uiState.allowedApps.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // SECTION 2: Supervisor Shift Deployment & Direct-Call Shift Mobiles (Live Multi-Phone Cloud Sync)
        item(key = "supervisors_header") {
            SectionHeader(
                title = "Supervisors & Shift Mobiles (${uiState.supervisors.size})",
                subtitle = "Synced live to all company phones for one-tap calling",
                trailing = {
                    Button(
                        onClick = {
                            editingSupervisor = null
                            showSupervisorDialog = true
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                        modifier = Modifier.testTag("add_supervisor_button")
                    ) {
                        Icon(Icons.Outlined.AddIcCall, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Deploy")
                    }
                }
            )
        }

        if (!uiState.cloudSyncStatus.isConnected) {
            item(key = "supervisors_cloud_sync_card") {
                CloudSyncStatusCard(
                    syncStatus = uiState.cloudSyncStatus,
                    onGoogleAuthSuccess = onGoogleAuthSuccess,
                    onGoogleAuthError = onGoogleAuthError,
                    onForceSyncNow = onForceSyncNow,
                    onDisconnectCloudSync = null
                )
            }
        }

        items(uiState.supervisors, key = { it.id }) { sup ->
            val isShiftMobile = sup.contactType == ShiftContactType.SHIFT_MOBILE
            val (slotLabel, bg, fg) = when {
                isShiftMobile -> Triple("SHIFT MOBILE • P${sup.priorityOrder}", CobaltContainer, CobaltPrimary)
                sup.shiftType == SupervisorShiftSlot.PRESENT_SHIFT -> Triple("PRESENT SHIFT", EmeraldSoft, EmeraldLive)
                sup.shiftType == SupervisorShiftSlot.STAFF_SHIFT -> Triple("STAFF SHIFT", CobaltContainer, CobaltPrimary)
                else -> Triple("NEXT SHIFT", AmberSoft, AmberShift)
            }
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        StatusPill(label = slotLabel, containerColor = bg, contentColor = fg)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = sup.fullName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${sup.roleTitle} • ${sup.department}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${sup.shiftWindow}  |  ${sup.phoneNumber}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = CobaltPrimary
                        )
                    }
                    Row {
                        IconButton(
                            onClick = {
                                editingSupervisor = sup
                                showSupervisorDialog = true
                            },
                            modifier = Modifier.testTag("edit_supervisor_${sup.id}")
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit supervisor")
                        }
                        IconButton(
                            onClick = { onDeleteSupervisor(sup) },
                            modifier = Modifier.testTag("delete_supervisor_${sup.id}")
                        ) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove supervisor",
                                tint = CrimsonAlert
                            )
                        }
                    }
                }
            }
        }

        // SECTION 3: Shift Roster Export/Import & Staff Directory
        item(key = "staff_header") {
            SectionHeader(
                title = "Staff Directory & Shift Roster (${staff.size})",
                subtitle = "Bulk export/import shift rosters, edit shifts & inspect HR profiles",
                trailing = {
                    Button(
                        onClick = { showEnrollDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier.testTag("open_enroll_employee_button")
                    ) {
                        Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Enroll")
                    }
                }
            )
        }

        item(key = "shift_roster_quick_card") {
            OfficeCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = CobaltPrimary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Shift Roster Export & Import",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Export current shifts to CSV, update shift timings, and import back to bulk-update staff.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { saveRosterLauncher.launch("KVWorkplace_Shift_Roster.csv") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("workforce_export_roster_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export")
                    }
                    OutlinedButton(
                        onClick = onShareShiftRoster,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("workforce_share_roster_button")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share")
                    }
                    Button(
                        onClick = {
                            importRosterLauncher.launch(
                                arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "*/*")
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("workforce_import_roster_button")
                    ) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Import")
                    }
                }
            }
        }

        item(key = "staff_search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search by Employee ID, Name, or Department") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workforce_search_input")
            )
        }

        items(staff, key = { it.id }) { employee ->
            val emergencyCount = profileState.allFamilyContacts.count { it.employeeId == employee.id }
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            EmployeePhotoAvatar(
                                fullName = employee.fullName,
                                photoPath = employee.photoPath,
                                modifier = Modifier.size(44.dp)
                            )
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = employee.employeeCode,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CobaltPrimary
                                    )
                                    StatusPill(
                                        label = if (employee.isActive) "ACTIVE" else "SUSPENDED",
                                        containerColor = if (employee.isActive) EmeraldSoft else CrimsonSoft,
                                        contentColor = if (employee.isActive) EmeraldLive else CrimsonAlert
                                    )
                                }
                                Text(
                                    text = employee.fullName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${employee.department} • ${employee.designation}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${employee.workLocation} • ${employee.resolvedOfficialEmail()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Shift: %s (%02d:%02d – %02d:%02d)",
                                        employee.shiftName,
                                        employee.shiftStartHour,
                                        employee.shiftStartMinute,
                                        employee.shiftEndHour,
                                        employee.shiftEndMinute
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CobaltPrimary
                                )
                            }
                        }

                        Switch(
                            checked = employee.isActive,
                            onCheckedChange = { onToggleEmployeeStatus(employee) },
                            modifier = Modifier.testTag("employee_active_switch_${employee.employeeCode}")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { editingShiftEmployee = employee },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_edit_shift_${employee.employeeCode}")
                        ) {
                            Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Shift")
                        }
                        OutlinedButton(
                            onClick = { editingOfficialEmployee = employee },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_edit_profile_${employee.employeeCode}")
                        ) {
                            Icon(Icons.Outlined.ManageAccounts, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Profile")
                        }
                        OutlinedButton(
                            onClick = { viewingEmergencyEmployee = employee },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_view_emergency_${employee.employeeCode}")
                        ) {
                            Icon(Icons.Outlined.ContactEmergency, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Family ($emergencyCount)")
                        }
                    }
                }
            }
        }

        item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(20.dp)) }
    }

    if (showAddAppDialog) {
        AddApprovedAppDialog(
            onDismiss = { showAddAppDialog = false },
            onAdd = { name, desc, category, pkg, workHours ->
                onAddAllowedApp(name, desc, category, pkg, workHours)
                showAddAppDialog = false
            }
        )
    }

    if (showEnrollDialog) {
        EnrollEmployeeDialog(
            suggestedCode = "KV-${1001 + uiState.allEmployees.size}",
            onDismiss = { showEnrollDialog = false },
            onSubmit = { code, name, dept, title, shift, startH, endH, pwd ->
                onEnrollEmployee(code, name, dept, title, shift, startH, endH, pwd)
                showEnrollDialog = false
            }
        )
    }

    if (showSupervisorDialog) {
        SupervisorEditorDialog(
            existing = editingSupervisor,
            onDismiss = {
                showSupervisorDialog = false
                editingSupervisor = null
            },
            onSave = { name, role, dept, phone, slot, window, contactType, gender, shiftName ->
                onSaveSupervisor(
                    editingSupervisor?.id,
                    name,
                    role,
                    dept,
                    phone,
                    slot,
                    window,
                    contactType,
                    gender,
                    shiftName
                )
                showSupervisorDialog = false
                editingSupervisor = null
            }
        )
    }

    editingOfficialEmployee?.let { target ->
        AdminEditOfficialProfileDialog(
            employee = target,
            allowEditCompanyName = isSuperAdmin,
            onDismiss = { editingOfficialEmployee = null },
            onSave = { fullName, designation, dept, company, location, phone, email, doj, supervisor, photoPath ->
                onUpdateOfficialProfile(
                    target.id,
                    fullName,
                    designation,
                    dept,
                    if (isSuperAdmin) company else target.companyName,
                    location,
                    phone,
                    email,
                    doj,
                    supervisor,
                    photoPath
                ) {
                    editingOfficialEmployee = null
                }
            }
        )
    }

    viewingEmergencyEmployee?.let { target ->
        val empContacts = profileState.allFamilyContacts.filter { it.employeeId == target.id }
        val empHistory = profileState.allProfileHistory.filter { it.employeeId == target.id }
        AdminViewEmergencyContactsDialog(
            employee = target,
            contacts = empContacts,
            history = empHistory,
            onDismiss = { viewingEmergencyEmployee = null }
        )
    }

    editingShiftEmployee?.let { target ->
        EditEmployeeShiftDialog(
            employee = target,
            onDismiss = { editingShiftEmployee = null },
            onSave = { shiftName, startH, startM, endH, endM ->
                onUpdateEmployeeShift(target, shiftName, startH, startM, endH, endM)
                editingShiftEmployee = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddApprovedAppDialog(
    onDismiss: () -> Unit,
    onAdd: (displayName: String, description: String, category: String, packageName: String, workingHoursOnly: Boolean) -> Unit
) {
    var displayName by rememberSaveable { mutableStateOf("") }
    var packageName by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(WorkAppCategory.CORPORATE) }
    var workingHoursOnly by rememberSaveable { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Authorized Corporate App") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Application Name *") },
                    placeholder = { Text("e.g., Facility Inventory") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_app_name_input")
                )
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text("Android Package Name *") },
                    placeholder = { Text("e.g., com.company.inventory") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_app_package_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(text = "Category", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WorkAppCategory.all.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = workingHoursOnly,
                        onCheckedChange = { workingHoursOnly = it }
                    )
                    Text(
                        text = "Restrict access to working hours / active shift",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = displayName.isNotBlank() && packageName.isNotBlank(),
                onClick = { onAdd(displayName, description, category, packageName, workingHoursOnly) },
                modifier = Modifier.testTag("confirm_add_app_button")
            ) {
                Text("Add Approved App")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AdminEditOfficialProfileDialog(
    employee: EmployeeEntity,
    allowEditCompanyName: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (
        fullName: String,
        designation: String,
        department: String,
        companyName: String,
        workLocation: String,
        contactNumber: String,
        officialEmail: String,
        dateOfJoining: String,
        reportingSupervisor: String,
        photoPath: String?
    ) -> Unit
) {
    val context = LocalContext.current
    var fullName by rememberSaveable(employee.id) { mutableStateOf(employee.fullName) }
    var designation by rememberSaveable(employee.id) { mutableStateOf(employee.designation) }
    var department by rememberSaveable(employee.id) { mutableStateOf(employee.department) }
    var companyName by rememberSaveable(employee.id) { mutableStateOf(employee.companyName) }
    var workLocation by rememberSaveable(employee.id) { mutableStateOf(employee.workLocation) }
    var contactNumber by rememberSaveable(employee.id) { mutableStateOf(employee.contactNumber) }
    var officialEmail by rememberSaveable(employee.id) { mutableStateOf(employee.resolvedOfficialEmail()) }
    var dateOfJoining by rememberSaveable(employee.id) { mutableStateOf(employee.dateOfJoining) }
    var reportingSupervisor by rememberSaveable(employee.id) { mutableStateOf(employee.reportingSupervisor) }
    var photoPath by rememberSaveable(employee.id) { mutableStateOf(employee.photoPath) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val destDir = File(context.filesDir, "employee_photos").apply { mkdirs() }
                val destFile = File(destDir, "${employee.employeeCode}_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output -> input.copyTo(output) }
                }
                photoPath = destFile.absolutePath
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Official Profile • ${employee.employeeCode}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    EmployeePhotoAvatar(
                        fullName = fullName,
                        photoPath = photoPath,
                        modifier = Modifier.size(52.dp)
                    )
                    OutlinedButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Update Photo")
                    }
                }
                OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("Full Name") }, singleLine = true)
                OutlinedTextField(value = designation, onValueChange = { designation = it }, label = { Text("Designation") }, singleLine = true)
                OutlinedTextField(value = department, onValueChange = { department = it }, label = { Text("Department") }, singleLine = true)
                if (allowEditCompanyName) {
                    OutlinedTextField(value = companyName, onValueChange = { companyName = it }, label = { Text("Company Name") }, singleLine = true)
                }
                OutlinedTextField(value = workLocation, onValueChange = { workLocation = it }, label = { Text("Work Location") }, singleLine = true)
                OutlinedTextField(
                    value = contactNumber,
                    onValueChange = { contactNumber = it },
                    label = { Text("Official Contact Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true
                )
                OutlinedTextField(value = officialEmail, onValueChange = { officialEmail = it }, label = { Text("Official Email") }, singleLine = true)
                OutlinedTextField(value = dateOfJoining, onValueChange = { dateOfJoining = it }, label = { Text("Date of Joining (YYYY-MM-DD)") }, singleLine = true)
                OutlinedTextField(value = reportingSupervisor, onValueChange = { reportingSupervisor = it }, label = { Text("Reporting Supervisor") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        fullName,
                        designation,
                        department,
                        companyName,
                        workLocation,
                        contactNumber,
                        officialEmail,
                        dateOfJoining,
                        reportingSupervisor,
                        photoPath
                    )
                },
                modifier = Modifier.testTag("confirm_save_official_profile_button")
            ) {
                Text("Save Official Record")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AdminViewEmergencyContactsDialog(
    employee: EmployeeEntity,
    contacts: List<FamilyEmergencyContactEntity>,
    history: List<ProfileChangeHistoryEntity>,
    onDismiss: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Emergency Contacts • ${employee.employeeCode}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${employee.fullName} (${employee.designation})",
                    style = MaterialTheme.typography.titleSmall
                )
                if (contacts.isEmpty()) {
                    Text(
                        text = "This employee has not registered any family or emergency contact details yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    contacts.forEach { contact ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${contact.memberName} (${contact.relationship})",
                                style = MaterialTheme.typography.titleSmall,
                                color = CobaltPrimary
                            )
                            Text(text = "Emergency: ${contact.emergencyPhone}", style = MaterialTheme.typography.bodySmall)
                            if (contact.alternativePhone.isNotBlank()) {
                                Text(text = "Alternative: ${contact.alternativePhone}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (contact.residentialAddress.isNotBlank()) {
                                Text(text = "Address: ${contact.residentialAddress}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (contact.additionalContactName.isNotBlank() || contact.additionalContactPhone.isNotBlank()) {
                                Text(
                                    text = "Additional: ${contact.additionalContactName} ${contact.additionalContactPhone}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                text = "Updated: ${formatter.format(Date(contact.updatedAt))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider()
                    }
                }

                if (history.isNotEmpty()) {
                    Text(
                        text = "Recent Change History",
                        style = MaterialTheme.typography.labelLarge
                    )
                    history.take(5).forEach { h ->
                        Text(
                            text = "• ${h.summary} (${formatter.format(Date(h.changedAt))})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SupervisorEditorDialog(
    existing: SupervisorDeploymentEntity?,
    onDismiss: () -> Unit,
    onSave: (
        fullName: String,
        roleTitle: String,
        department: String,
        phoneNumber: String,
        shiftType: String,
        shiftWindow: String,
        contactType: String,
        supervisorGender: String,
        shiftName: String
    ) -> Unit
) {
    var contactType by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.contactType ?: ShiftContactType.SUPERVISOR)
    }
    var supervisorGender by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.supervisorGender ?: StaffGender.MALE)
    }
    var fullName by rememberSaveable(existing?.id) { mutableStateOf(existing?.fullName ?: "") }
    var roleTitle by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.roleTitle ?: "Floor Duty Supervisor")
    }
    var department by rememberSaveable(existing?.id) { mutableStateOf(existing?.department ?: "Operations") }
    var phoneNumber by rememberSaveable(existing?.id) { mutableStateOf(existing?.phoneNumber ?: "") }
    var shiftType by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.shiftType ?: SupervisorShiftSlot.PRESENT_SHIFT)
    }
    var shiftName by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.shiftName ?: "Morning Shift")
    }
    var shiftWindow by rememberSaveable(existing?.id) { mutableStateOf(existing?.shiftWindow ?: "08:00 – 16:00") }

    val isShiftMobile = contactType == ShiftContactType.SHIFT_MOBILE

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    existing != null -> "Edit ${if (isShiftMobile) "Shift Mobile" else "Supervisor"}"
                    isShiftMobile -> "Add Official Shift Mobile"
                    else -> "Deploy Shift Supervisor"
                }
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = "Contact Type", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !isShiftMobile,
                        onClick = {
                            contactType = ShiftContactType.SUPERVISOR
                            if (roleTitle == "Official Shift Mobile") roleTitle = "Floor Duty Supervisor"
                        },
                        label = { Text("Shift Supervisor") },
                        modifier = Modifier.testTag("supervisor_type_chip")
                    )
                    FilterChip(
                        selected = isShiftMobile,
                        onClick = {
                            contactType = ShiftContactType.SHIFT_MOBILE
                            if (roleTitle == "Floor Duty Supervisor") roleTitle = "Official Shift Mobile"
                        },
                        label = { Text("Shift Mobile") },
                        modifier = Modifier.testTag("shift_mobile_type_chip")
                    )
                }
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    label = { Text(if (isShiftMobile) "Shift Mobile Label" else "Supervisor Name") },
                    placeholder = { Text(if (isShiftMobile) "e.g. 1st Shift Mobile Desk" else "e.g. Rajesh Kumar") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("supervisor_name_input")
                )
                OutlinedTextField(
                    value = phoneNumber,
                    onValueChange = { phoneNumber = it },
                    label = { Text("Direct Call Phone Number") },
                    placeholder = { Text("+91 9876543210") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("supervisor_phone_input")
                )
                OutlinedTextField(
                    value = shiftName,
                    onValueChange = { shiftName = it },
                    label = { Text("Shift Name") },
                    placeholder = { Text("Morning Shift / 1st Shift") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = shiftWindow,
                    onValueChange = { shiftWindow = it },
                    label = { Text("Shift Timing Window") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = roleTitle,
                    onValueChange = { roleTitle = it },
                    label = { Text("Role / Purpose") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = department,
                    onValueChange = { department = it },
                    label = { Text("Department") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isShiftMobile) {
                    Text(text = "Supervisor Group", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            StaffGender.MALE to "Male",
                            StaffGender.FEMALE to "Female"
                        ).forEach { (g, label) ->
                            FilterChip(
                                selected = supervisorGender == g,
                                onClick = { supervisorGender = g },
                                label = { Text(label) }
                            )
                        }
                    }
                }
                Text(text = "Shift Slot", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        SupervisorShiftSlot.PRESENT_SHIFT to "Present Shift",
                        SupervisorShiftSlot.STAFF_SHIFT to "Staff Shift",
                        SupervisorShiftSlot.NEXT_SHIFT to "Next Shift"
                    ).forEach { (slot, label) ->
                        FilterChip(
                            selected = shiftType == slot,
                            onClick = { shiftType = slot },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        fullName,
                        roleTitle,
                        department,
                        phoneNumber,
                        shiftType,
                        shiftWindow,
                        contactType,
                        if (isShiftMobile) StaffGender.ALL else supervisorGender,
                        shiftName
                    )
                },
                modifier = Modifier.testTag("confirm_save_supervisor_button")
            ) {
                Text("Save & Sync")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EnrollEmployeeDialog(
    suggestedCode: String,
    onDismiss: () -> Unit,
    onSubmit: (String, String, String, String, String, Int, Int, String) -> Unit
) {
    var code by rememberSaveable { mutableStateOf(suggestedCode) }
    var fullName by rememberSaveable { mutableStateOf("") }
    var department by rememberSaveable { mutableStateOf("Operations") }
    var designation by rememberSaveable { mutableStateOf("Field Executive") }
    var shiftName by rememberSaveable { mutableStateOf("Day Shift 09:00–18:00") }
    var password by rememberSaveable { mutableStateOf("KVWork@2026") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enroll Staff Account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Employee ID") },
                    singleLine = true,
                    modifier = Modifier.testTag("enroll_code_input")
                )
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    label = { Text("Full Name") },
                    singleLine = true,
                    modifier = Modifier.testTag("enroll_name_input")
                )
                OutlinedTextField(value = department, onValueChange = { department = it }, label = { Text("Department") }, singleLine = true)
                OutlinedTextField(value = designation, onValueChange = { designation = it }, label = { Text("Designation") }, singleLine = true)
                OutlinedTextField(value = shiftName, onValueChange = { shiftName = it }, label = { Text("Assigned Shift") }, singleLine = true)
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Admin-Issued Password") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(code, fullName, department, designation, shiftName, 9, 18, password) },
                modifier = Modifier.testTag("confirm_enroll_employee_button")
            ) {
                Text("Issue Credentials")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EditEmployeeShiftDialog(
    employee: EmployeeEntity,
    onDismiss: () -> Unit,
    onSave: (shiftName: String, startHour: Int, startMinute: Int, endHour: Int, endMinute: Int) -> Unit
) {
    var shiftName by rememberSaveable(employee.id) { mutableStateOf(employee.shiftName) }
    var startTimeText by rememberSaveable(employee.id) {
        mutableStateOf(String.format(Locale.US, "%02d:%02d", employee.shiftStartHour, employee.shiftStartMinute))
    }
    var endTimeText by rememberSaveable(employee.id) {
        mutableStateOf(String.format(Locale.US, "%02d:%02d", employee.shiftEndHour, employee.shiftEndMinute))
    }
    var validationError by rememberSaveable(employee.id) { mutableStateOf<String?>(null) }

    fun parseTime(raw: String): Pair<Int, Int>? {
        val parts = raw.trim().split(":")
        val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
        val m = if (parts.size >= 2) parts[1].trim().toIntOrNull() ?: return null else 0
        if (h !in 0..23 || m !in 0..59) return null
        return h to m
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Shift • ${employee.employeeCode}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = employee.fullName,
                    style = MaterialTheme.typography.titleSmall,
                    color = CobaltPrimary
                )
                OutlinedTextField(
                    value = shiftName,
                    onValueChange = { shiftName = it },
                    label = { Text("Shift Name") },
                    placeholder = { Text("e.g., Morning Shift 07:00-15:00") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_shift_name_input")
                )
                OutlinedTextField(
                    value = startTimeText,
                    onValueChange = {
                        startTimeText = it
                        validationError = null
                    },
                    label = { Text("Start Time (HH:mm, 24h)") },
                    placeholder = { Text("07:00") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_shift_start_input")
                )
                OutlinedTextField(
                    value = endTimeText,
                    onValueChange = {
                        endTimeText = it
                        validationError = null
                    },
                    label = { Text("End Time (HH:mm, 24h)") },
                    placeholder = { Text("15:00") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_shift_end_input")
                )
                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonAlert
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val start = parseTime(startTimeText)
                    val end = parseTime(endTimeText)
                    if (start == null || end == null) {
                        validationError = "Enter valid 24-hour times in HH:mm format (e.g. 07:00 and 15:00)."
                    } else {
                        onSave(shiftName, start.first, start.second, end.first, end.second)
                    }
                },
                modifier = Modifier.testTag("confirm_save_shift_button")
            ) {
                Text("Save Shift")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
