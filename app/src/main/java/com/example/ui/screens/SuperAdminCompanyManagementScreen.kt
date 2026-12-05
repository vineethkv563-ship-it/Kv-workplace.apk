package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddBusiness
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.CompanyDeviceAssociationEntity
import com.example.data.local.CompanyDeviceStatus
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.OfficeCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianDeep
import com.example.ui.viewmodel.CompanyVerificationUiState
import com.example.ui.viewmodel.CompanyVerificationViewModel

/**
 * Super Admin Multi-Company Management Screen.
 * Strictly restricted to Super Admin: normal company admins cannot create or modify company codes.
 */
@Composable
fun SuperAdminCompanyManagementScreen(
    actor: EmployeeEntity,
    allEmployees: List<EmployeeEntity>,
    companyState: CompanyVerificationUiState,
    companyViewModel: CompanyVerificationViewModel,
    onManageCompanyAdmins: ((CompanyEntity) -> Unit)? = null,
    onOpenCompanyPortal: ((CompanyEntity) -> Unit)? = null,
    onUpdateCompanySubscription: ((CompanyEntity, String, String, String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isSuperAdmin = actor.role == UserRole.ADMIN &&
        (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))

    if (!isSuperAdmin) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            EmptyLedgerCard(
                icon = Icons.Outlined.Lock,
                title = "Super Admin Access Only",
                description = "Only Super Admin accounts can create companies, manage unique company codes, configure tenant settings, or revoke company/device access."
            )
        }
        return
    }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var editingCompany by remember { mutableStateOf<CompanyEntity?>(null) }
    var inspectingCompany by remember { mutableStateOf<CompanyEntity?>(null) }
    var logoTargetCompany by remember { mutableStateOf<CompanyEntity?>(null) }

    // Zero-permission Android Photo Picker for company logo upload (Play Policy compliant)
    val logoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val target = logoTargetCompany
        logoTargetCompany = null
        if (uri != null && target != null) {
            companyViewModel.uploadCompanyLogoSuperAdmin(actor, target, uri)
        }
    }

    val activeCompanies = companyState.companies.count { it.effectiveActive }
    val activeDevices = companyState.companyDevices.count { it.status == CompanyDeviceStatus.ACTIVE }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("super_admin_company_management_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "super_admin_company_hero") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianDeep,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(listOf(ObsidianDeep, Color(0xFF132544)))
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "SUPER ADMIN • MULTI-TENANT CONTROL",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CobaltBright
                                )
                                Text(
                                    text = "Company Codes & Isolation",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IceText
                                )
                                Text(
                                    text = "${companyState.companies.size} registered • $activeCompanies active • $activeDevices bound device(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                            StatusPill(
                                label = "SUPER ADMIN",
                                containerColor = Color(0xFF064E3B),
                                contentColor = Color(0xFF34D399),
                                leadingDot = true
                            )
                        }

                        Button(
                            onClick = { showCreateDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("super_admin_create_company_button")
                        ) {
                            Icon(Icons.Outlined.AddBusiness, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Create New Company & Code")
                        }
                    }
                }
            }
        }

        if (companyState.companies.isEmpty()) {
            item(key = "super_admin_no_companies") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Business,
                    title = "No Companies Registered",
                    description = "Tap Create New Company & Code to onboard your first organization."
                )
            }
        } else {
            items(companyState.companies, key = { "company_mgmt_${it.id}" }) { company ->
                val tenantEmployees = remember(allEmployees, company.id, company.name) {
                    allEmployees.filter {
                        it.companyId == company.id || it.companyName.equals(company.name, ignoreCase = true)
                    }
                }
                val tenantDevices = remember(companyState.companyDevices, company.id) {
                    companyState.companyDevices.filter { it.companyId == company.id }
                }

                val tenantAdminCount = remember(tenantEmployees) {
                    tenantEmployees.count {
                        it.role == UserRole.ADMIN &&
                            !it.isSuperAdmin &&
                            !it.employeeCode.equals("admin", ignoreCase = true)
                    }
                }

                CompanyManagementCard(
                    company = company,
                    employeeCount = tenantEmployees.size,
                    adminCount = tenantAdminCount,
                    deviceCount = tenantDevices.count { it.status == CompanyDeviceStatus.ACTIVE },
                    onEdit = { editingCompany = company },
                    onUploadLogo = {
                        logoTargetCompany = company
                        logoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onToggleActive = {
                        companyViewModel.toggleCompanyActiveSuperAdmin(actor, company, !company.effectiveActive)
                    },
                    onInspect = { inspectingCompany = company },
                    onManageAdmins = onManageCompanyAdmins?.let { cb -> { cb(company) } },
                    onOpenPortal = onOpenCompanyPortal?.let { cb -> { cb(company) } },
                    onSuspendToggle = onUpdateCompanySubscription?.let { cb ->
                        {
                            val nextStatus = if (company.companyStatus == "SUSPENDED") "ACTIVE" else "SUSPENDED"
                            val nextSubStatus = if (nextStatus == "SUSPENDED") "SUSPENDED" else "ACTIVE"
                            cb(company, nextStatus, company.subscriptionPlan, nextSubStatus)
                        }
                    }
                )
            }
        }

        item(key = "super_admin_bottom_spacer") { Spacer(modifier = Modifier.height(20.dp)) }
    }

    if (showCreateDialog) {
        CreateOrEditCompanyDialog(
            existing = null,
            onGenerateCode = companyViewModel::generateSuggestedCode,
            onDismiss = { showCreateDialog = false },
            onSave = { name, code, address, phone, _, geofence, allowSwitch, maxDevices ->
                companyViewModel.createCompanySuperAdmin(
                    actor = actor,
                    companyName = name,
                    companyCodeInput = code,
                    address = address,
                    contactPhone = phone,
                    geofenceRequired = geofence,
                    allowCompanySwitchWhenIdle = allowSwitch,
                    maxDevices = maxDevices
                ) {
                    showCreateDialog = false
                }
            }
        )
    }

    editingCompany?.let { target ->
        CreateOrEditCompanyDialog(
            existing = target,
            onGenerateCode = companyViewModel::generateSuggestedCode,
            onDismiss = { editingCompany = null },
            onSave = { name, code, address, phone, isActive, geofence, allowSwitch, maxDevices ->
                companyViewModel.updateCompanySuperAdmin(
                    actor = actor,
                    company = target,
                    updatedName = name,
                    updatedAddress = address,
                    updatedPhone = phone,
                    updatedLogoPath = target.logoPath,
                    isActive = isActive,
                    geofenceRequired = geofence,
                    allowCompanySwitchWhenIdle = allowSwitch,
                    maxDevices = maxDevices,
                    updatedCompanyCode = code
                ) {
                    editingCompany = null
                }
            }
        )
    }

    inspectingCompany?.let { target ->
        val tenantEmployees = allEmployees.filter {
            it.companyId == target.id || it.companyName.equals(target.name, ignoreCase = true)
        }
        val tenantDevices = companyState.companyDevices.filter { it.companyId == target.id }
        CompanyTenantInspectorDialog(
            company = target,
            employees = tenantEmployees,
            devices = tenantDevices,
            onRevokeDevice = { deviceId ->
                companyViewModel.revokeCompanyOrDeviceAccessSuperAdmin(actor, target, deviceId = deviceId)
            },
            onRevokeCompanyAccess = {
                companyViewModel.revokeCompanyOrDeviceAccessSuperAdmin(actor, target, deviceId = null)
                inspectingCompany = null
            },
            onDismiss = { inspectingCompany = null }
        )
    }
}

@Composable
private fun CompanyManagementCard(
    company: CompanyEntity,
    employeeCount: Int,
    adminCount: Int,
    deviceCount: Int,
    onEdit: () -> Unit,
    onUploadLogo: () -> Unit,
    onToggleActive: () -> Unit,
    onInspect: () -> Unit,
    onManageAdmins: (() -> Unit)? = null,
    onOpenPortal: (() -> Unit)? = null,
    onSuspendToggle: (() -> Unit)? = null
) {
    OfficeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CompanyLogoAvatar(
                companyName = company.name,
                logoPath = company.logoPath,
                sizeDp = 50
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = company.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "CODE: ${company.companyCode} • ${company.subscriptionPlan} (${company.subscriptionStatus})",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = CobaltPrimary
                )
                if (company.address.isNotBlank()) {
                    Text(
                        text = company.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            StatusPill(
                label = when {
                    company.companyStatus == "SUSPENDED" -> "SUSPENDED"
                    company.effectiveActive -> "ACTIVE"
                    else -> "INACTIVE"
                },
                containerColor = if (company.effectiveActive) EmeraldSoft else CrimsonSoft,
                contentColor = if (company.effectiveActive) EmeraldLive else CrimsonAlert,
                leadingDot = company.effectiveActive
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusPill(
                label = "$employeeCount Staff",
                containerColor = CobaltContainer,
                contentColor = CobaltPrimary
            )
            StatusPill(
                label = "$adminCount/${company.maxAdminAccounts} Admins",
                containerColor = AmberSoft,
                contentColor = AmberShift
            )
            StatusPill(
                label = "$deviceCount Device(s)",
                containerColor = EmeraldSoft,
                contentColor = EmeraldLive
            )
        }

        if (onManageAdmins != null || onOpenPortal != null || onSuspendToggle != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onManageAdmins != null) {
                    OutlinedButton(
                        onClick = onManageAdmins,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("manage_admins_${company.companyCode}")
                    ) {
                        Text("Admins ($adminCount/${company.maxAdminAccounts})", maxLines = 1)
                    }
                }
                if (onOpenPortal != null) {
                    Button(
                        onClick = onOpenPortal,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("open_portal_${company.companyCode}")
                    ) {
                        Text("Open Portal", maxLines = 1)
                    }
                }
                if (onSuspendToggle != null) {
                    OutlinedButton(
                        onClick = onSuspendToggle,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AmberShift.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(42.dp)
                            .testTag("suspend_company_${company.companyCode}")
                    ) {
                        Text(
                            text = if (company.companyStatus == "SUSPENDED") "Resume" else "Suspend",
                            color = AmberShift,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onInspect,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("inspect_company_${company.companyCode}")
            ) {
                Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Staff & Devices", maxLines = 1)
            }
            OutlinedButton(
                onClick = onEdit,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("edit_company_${company.companyCode}")
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = "Edit company and company code", modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Edit Code", maxLines = 1)
            }
            OutlinedButton(
                onClick = onUploadLogo,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(44.dp)
                    .testTag("logo_company_${company.companyCode}")
            ) {
                Icon(Icons.Outlined.Image, contentDescription = "Upload company logo", modifier = Modifier.size(16.dp))
            }
            OutlinedButton(
                onClick = onToggleActive,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (company.effectiveActive) CrimsonAlert.copy(alpha = 0.5f) else EmeraldLive.copy(alpha = 0.5f)
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(44.dp)
                    .testTag("toggle_company_${company.companyCode}")
            ) {
                Icon(
                    imageVector = if (company.effectiveActive) Icons.Outlined.PowerSettingsNew else Icons.Outlined.CheckCircle,
                    contentDescription = if (company.effectiveActive) "Deactivate company" else "Activate company",
                    tint = if (company.effectiveActive) CrimsonAlert else EmeraldLive,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun CreateOrEditCompanyDialog(
    existing: CompanyEntity?,
    onGenerateCode: (String) -> String,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        code: String,
        address: String,
        phone: String,
        isActive: Boolean,
        geofenceRequired: Boolean,
        allowSwitchWhenIdle: Boolean,
        maxDevices: Int
    ) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var code by rememberSaveable { mutableStateOf(existing?.companyCode ?: "") }
    var address by rememberSaveable { mutableStateOf(existing?.address ?: "") }
    var phone by rememberSaveable { mutableStateOf(existing?.contactPhone ?: "") }
    var isActive by rememberSaveable { mutableStateOf(existing?.effectiveActive ?: true) }
    var geofenceRequired by rememberSaveable { mutableStateOf(existing?.geofenceRequired ?: true) }
    var allowSwitch by rememberSaveable { mutableStateOf(existing?.allowCompanySwitchWhenIdle ?: true) }
    var maxDevicesText by rememberSaveable { mutableStateOf((existing?.maxDevices ?: 500).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existing == null) "Create Company" else "Edit ${existing.companyCode}")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Official Company Name") },
                    placeholder = { Text("e.g. Carelon") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_company_name_input")
                )
                val normalizedCode = code.trim()
                val isCodeChanged = existing != null && !normalizedCode.equals(existing.companyCode, ignoreCase = true)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' } },
                    enabled = true,
                    label = { Text("Unique Company Code") },
                    placeholder = { Text("e.g. CARELONDTSS") },
                    isError = normalizedCode.isNotEmpty() && normalizedCode.length < 3,
                    supportingText = {
                        when {
                            normalizedCode.length < 3 -> Text("Minimum 3 characters (letters, numbers, - or _).")
                            isCodeChanged -> Text("Code will change from ${existing?.companyCode} to $normalizedCode and sync to bound devices.")
                            existing != null -> Text("Super Admin can edit or regenerate this company code anytime.")
                        }
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = { code = onGenerateCode(name) },
                            modifier = Modifier.testTag("dialog_generate_company_code_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoFixHigh,
                                contentDescription = "Auto-generate unique company code"
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_company_code_input")
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Headquarters / Site Address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Contact Phone") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = maxDevicesText,
                    onValueChange = { maxDevicesText = it.filter(Char::isDigit).take(5) },
                    label = { Text("Max Registered Devices") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (existing != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Company Account Active", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = isActive, onCheckedChange = { isActive = it })
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Require Site Geofence", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = geofenceRequired, onCheckedChange = { geofenceRequired = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Allow Company Switch When Idle", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = allowSwitch, onCheckedChange = { allowSwitch = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        name,
                        code,
                        address,
                        phone,
                        isActive,
                        geofenceRequired,
                        allowSwitch,
                        maxDevicesText.toIntOrNull() ?: 500
                    )
                },
                enabled = name.trim().length >= 2 && code.trim().length >= 3,
                modifier = Modifier.testTag("dialog_save_company_button")
            ) {
                Text(if (existing == null) "Create Company" else "Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun CompanyTenantInspectorDialog(
    company: CompanyEntity,
    employees: List<EmployeeEntity>,
    devices: List<CompanyDeviceAssociationEntity>,
    onRevokeDevice: (String) -> Unit,
    onRevokeCompanyAccess: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(company.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = "CODE: ${company.companyCode} • ${company.companyStatus}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = CobaltPrimary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Company Employees (${employees.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (employees.isEmpty()) {
                    Text(
                        text = "No employees registered under ${company.name} yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    employees.take(6).forEach { emp ->
                        Text(
                            text = "• ${emp.employeeCode} — ${emp.fullName} (${emp.role})",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (employees.size > 6) {
                        Text(
                            text = "+${employees.size - 6} more employee(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.Devices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Registered Devices (${devices.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (devices.isEmpty()) {
                    Text(
                        text = "No devices bound to ${company.companyCode} yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    devices.take(5).forEach { dev ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${dev.manufacturer} ${dev.deviceModel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${dev.status} • ${dev.deviceFingerprint.take(12)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = if (dev.status == CompanyDeviceStatus.ACTIVE) EmeraldLive else CrimsonAlert
                                )
                            }
                            if (dev.status == CompanyDeviceStatus.ACTIVE) {
                                TextButton(onClick = { onRevokeDevice(dev.id) }) {
                                    Text("Revoke", color = CrimsonAlert)
                                }
                            }
                        }
                    }
                }

                if (company.effectiveActive) {
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = onRevokeCompanyAccess,
                        border = BorderStroke(1.dp, CrimsonAlert),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("revoke_all_company_access_button")
                    ) {
                        Icon(Icons.Outlined.Block, contentDescription = null, tint = CrimsonAlert, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Deactivate & Revoke All Access", color = CrimsonAlert)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
