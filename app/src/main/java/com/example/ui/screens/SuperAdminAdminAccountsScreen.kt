package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.AdminPermission
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.PasswordAuditEntity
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
import com.example.ui.viewmodel.EnterprisePortalViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Super Admin — Multi-Admin Account Management screen.
 * Allows Super Admin to create, customize Login IDs, rename, activate/deactivate, reset passwords,
 * reassign companies, increase per-company Admin limits (default 5), and audit Admin account activity.
 * Never reveals existing passwords in plain text.
 */
@Composable
fun SuperAdminAdminAccountsScreen(
    actor: EmployeeEntity,
    companies: List<CompanyEntity>,
    allEmployees: List<EmployeeEntity>,
    passwordAuditLogs: List<PasswordAuditEntity>,
    enterpriseViewModel: EnterprisePortalViewModel,
    initialCompanyId: String? = null,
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
                description = "Only Super Admin can create company Admin accounts, customize Admin Login IDs, reset company Admin passwords, or increase per-company Admin limits."
            )
        }
        return
    }

    var selectedCompanyId by rememberSaveable(initialCompanyId, companies.size) {
        mutableStateOf(initialCompanyId ?: companies.firstOrNull()?.id.orEmpty())
    }
    val selectedCompany = companies.firstOrNull { it.id == selectedCompanyId } ?: companies.firstOrNull()

    val companyAdmins = remember(allEmployees, selectedCompany?.id, selectedCompany?.name) {
        if (selectedCompany == null) {
            emptyList()
        } else {
            allEmployees
                .filter {
                    it.role == UserRole.ADMIN &&
                        !it.isSuperAdmin &&
                        !it.employeeCode.equals("admin", ignoreCase = true) &&
                        (it.companyId == selectedCompany.id ||
                            it.companyName.equals(selectedCompany.name, ignoreCase = true))
                }
                .sortedBy { it.employeeCode }
        }
    }

    val recentAdminAudits = remember(passwordAuditLogs, companyAdmins) {
        val codes = companyAdmins.map { it.employeeCode.uppercase(Locale.US) }.toSet()
        passwordAuditLogs.filter {
            it.employeeCode.uppercase(Locale.US) in codes ||
                it.action.contains("ADMIN", ignoreCase = true)
        }.take(12)
    }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var showLimitDialog by rememberSaveable { mutableStateOf(false) }
    var editingAdmin by remember { mutableStateOf<EmployeeEntity?>(null) }
    var resetPasswordAdmin by remember { mutableStateOf<EmployeeEntity?>(null) }
    var deletingAdmin by remember { mutableStateOf<EmployeeEntity?>(null) }

    val timeFmt = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("super_admin_admin_accounts_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "admin_mgmt_hero") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianDeep,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(ObsidianDeep, Color(0xFF15294C))))
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "SUPER ADMIN • COMPANY ADMIN ACCOUNTS",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CobaltBright
                                )
                                Text(
                                    text = "Multi-Admin Access Control",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IceText
                                )
                                Text(
                                    text = "Default 5 Admin accounts per company • Expandable anytime • Existing credentials preserved",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                            StatusPill(
                                label = "${companyAdmins.size}/${selectedCompany?.maxAdminAccounts ?: 5} SLOTS",
                                containerColor = Color(0xFF064E3B),
                                contentColor = Color(0xFF34D399),
                                leadingDot = true
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showCreateDialog = true },
                                enabled = selectedCompany != null,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("create_company_admin_button")
                            ) {
                                Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Admin Account")
                            }
                            OutlinedButton(
                                onClick = { showLimitDialog = true },
                                enabled = selectedCompany != null,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("adjust_admin_limit_button")
                            ) {
                                Icon(Icons.Outlined.Tune, contentDescription = "Adjust limit", tint = CobaltBright, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Limit", color = IceText)
                            }
                        }
                    }
                }
            }
        }

        // Company Selector
        item(key = "company_selector") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Select Company",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(companies, key = { "admin_company_chip_${it.id}" }) { company ->
                        val count = allEmployees.count {
                            it.role == UserRole.ADMIN &&
                                !it.isSuperAdmin &&
                                !it.employeeCode.equals("admin", ignoreCase = true) &&
                                (it.companyId == company.id || it.companyName.equals(company.name, ignoreCase = true))
                        }
                        FilterChip(
                            selected = selectedCompany?.id == company.id,
                            onClick = { selectedCompanyId = company.id },
                            label = { Text("${company.name} ($count/${company.maxAdminAccounts})") },
                            modifier = Modifier.testTag("select_admin_company_${company.companyCode}")
                        )
                    }
                }
            }
        }

        if (selectedCompany != null) {
            item(key = "company_quota_banner") {
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${selectedCompany.name} — Admin Roster",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Code: ${selectedCompany.companyCode} • Plan: ${selectedCompany.subscriptionPlan} (${selectedCompany.subscriptionStatus})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = "${companyAdmins.size} of ${selectedCompany.maxAdminAccounts}",
                            containerColor = if (companyAdmins.size >= selectedCompany.maxAdminAccounts) AmberSoft else CobaltContainer,
                            contentColor = if (companyAdmins.size >= selectedCompany.maxAdminAccounts) AmberShift else CobaltPrimary
                        )
                    }
                }
            }
        }

        if (companyAdmins.isEmpty()) {
            item(key = "no_company_admins") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.AdminPanelSettings,
                    title = "No Company Admin Accounts Yet",
                    description = "Tap Add Admin Account above to create dedicated Admin logins (e.g. Admin-1, Admin-2) for ${selectedCompany?.name ?: "this company"}."
                )
            }
        } else {
            items(companyAdmins, key = { "company_admin_card_${it.id}" }) { admin ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = admin.fullName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Login ID: ${admin.employeeCode}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = CobaltPrimary
                            )
                            Text(
                                text = "Site Scope: ${admin.assignedSiteName.ifBlank { "All Company Sites" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (admin.lastLoginAt > 0L) {
                                    "Last Login: ${timeFmt.format(Date(admin.lastLoginAt))}"
                                } else {
                                    "Last Login: Never signed in yet"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Permissions: ${admin.adminPermissionsCsv} • Password: Protected (PBKDF2)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = if (admin.isActive) "ACTIVE" else "DEACTIVATED",
                            containerColor = if (admin.isActive) EmeraldSoft else CrimsonSoft,
                            contentColor = if (admin.isActive) EmeraldLive else CrimsonAlert,
                            leadingDot = admin.isActive
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { editingAdmin = admin },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("edit_admin_${admin.employeeCode}")
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { resetPasswordAdmin = admin },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("reset_pwd_admin_${admin.employeeCode}")
                        ) {
                            Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reset Pwd", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                enterpriseViewModel.toggleCompanyAdminActive(actor, admin.id, !admin.isActive)
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (admin.isActive) CrimsonAlert.copy(alpha = 0.5f) else EmeraldLive.copy(alpha = 0.5f)
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("toggle_admin_${admin.employeeCode}")
                        ) {
                            Icon(
                                imageVector = if (admin.isActive) Icons.Outlined.PowerSettingsNew else Icons.Outlined.CheckCircle,
                                contentDescription = if (admin.isActive) "Deactivate Admin" else "Activate Admin",
                                tint = if (admin.isActive) CrimsonAlert else EmeraldLive,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = { deletingAdmin = admin },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("delete_admin_${admin.employeeCode}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove Admin Account",
                                tint = CrimsonAlert,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Recent Admin Credential & Account Activity Log
        if (recentAdminAudits.isNotEmpty()) {
            item(key = "admin_audit_header") {
                Text(
                    text = "Admin Credential & Account Audit History",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(recentAdminAudits, key = { "admin_audit_${it.id}" }) { log ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${log.employeeCode} • ${log.action}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = CobaltPrimary
                        )
                        Text(
                            text = timeFmt.format(Date(log.createdAt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = log.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "By: ${log.actorCode}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item(key = "admin_accounts_bottom_spacer") { Spacer(modifier = Modifier.height(24.dp)) }
    }

    // Create Admin Account Dialog
    if (showCreateDialog && selectedCompany != null) {
        val suggestedLoginId = "Admin-${companyAdmins.size + 1}"
        CreateAdminAccountDialog(
            company = selectedCompany,
            suggestedLoginId = suggestedLoginId,
            onDismiss = { showCreateDialog = false },
            onCreate = { loginId, displayName, initialPassword, mobile, siteName, permissions ->
                enterpriseViewModel.createCompanyAdminAccount(
                    superAdmin = actor,
                    companyId = selectedCompany.id,
                    loginId = loginId,
                    displayName = displayName,
                    initialPassword = initialPassword,
                    contactNumber = mobile.ifBlank { "+91 9000000000" },
                    permissionsCsv = permissions,
                    assignedSiteName = siteName
                ) {
                    showCreateDialog = false
                }
            }
        )
    }

    // Edit Admin Account Dialog
    editingAdmin?.let { target ->
        EditAdminAccountDialog(
            admin = target,
            companies = companies,
            onDismiss = { editingAdmin = null },
            onSave = { newLoginId, newName, newCompanyId, siteName, isActive, permissions ->
                enterpriseViewModel.updateCompanyAdminAccount(
                    superAdmin = actor,
                    adminId = target.id,
                    newLoginId = newLoginId,
                    newDisplayName = newName,
                    newCompanyId = newCompanyId,
                    isActive = isActive,
                    permissionsCsv = permissions,
                    assignedSiteName = siteName
                ) {
                    editingAdmin = null
                }
            }
        )
    }

    // Remove Company Admin Confirmation Dialog
    deletingAdmin?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingAdmin = null },
            title = { Text("Remove Admin Account?") },
            text = {
                Text(
                    "Remove ${target.employeeCode} (${target.fullName}) from ${target.companyName}? " +
                        "All company records and audit logs remain preserved."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        enterpriseViewModel.deleteCompanyAdminAccount(actor, target.id) {
                            deletingAdmin = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                    modifier = Modifier.testTag("confirm_delete_admin_button")
                ) {
                    Text("Remove Admin")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingAdmin = null }) { Text("Cancel") }
            }
        )
    }

    // Reset Company Admin Password Dialog
    resetPasswordAdmin?.let { target ->
        ResetAdminPasswordDialog(
            admin = target,
            onDismiss = { resetPasswordAdmin = null },
            onConfirm = { newPwd, requireChange ->
                enterpriseViewModel.resetCompanyAdminPassword(
                    superAdmin = actor,
                    adminId = target.id,
                    newPassword = newPwd,
                    forceChangeOnNextLogin = requireChange
                ) {
                    resetPasswordAdmin = null
                }
            }
        )
    }

    // Increase Company Admin Limit Dialog
    if (showLimitDialog && selectedCompany != null) {
        AdjustAdminLimitDialog(
            company = selectedCompany,
            currentAdminCount = companyAdmins.size,
            onDismiss = { showLimitDialog = false },
            onConfirm = { newLimit ->
                enterpriseViewModel.updateCompanyMaxAdminAccounts(actor, selectedCompany.id, newLimit) {
                    showLimitDialog = false
                }
            }
        )
    }
}

@Composable
private fun AdminPermissionSelector(
    selectedCsv: String,
    onCsvChanged: (String) -> Unit
) {
    val activeSet = remember(selectedCsv) { AdminPermission.parseCsv(selectedCsv) }
    val isAll = AdminPermission.ALL in activeSet
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Granular Permissions", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "perm_ALL") {
                FilterChip(
                    selected = isAll,
                    onClick = { onCsvChanged(AdminPermission.ALL) },
                    label = { Text("Full Company Admin") }
                )
            }
            items(AdminPermission.granularPermissions, key = { "perm_${it.first}" }) { (key, label) ->
                val checked = !isAll && key in activeSet
                FilterChip(
                    selected = checked,
                    onClick = {
                        val next = if (isAll) {
                            setOf(key)
                        } else if (key in activeSet) {
                            activeSet - key
                        } else {
                            activeSet + key
                        }
                        onCsvChanged(if (next.isEmpty()) AdminPermission.ALL else next.sorted().joinToString(","))
                    },
                    label = { Text(label) }
                )
            }
        }
    }
}

@Composable
private fun CreateAdminAccountDialog(
    company: CompanyEntity,
    suggestedLoginId: String,
    onDismiss: () -> Unit,
    onCreate: (loginId: String, displayName: String, initialPassword: String, mobile: String, siteName: String, permissions: String) -> Unit
) {
    var loginId by rememberSaveable { mutableStateOf(suggestedLoginId) }
    var displayName by rememberSaveable { mutableStateOf("") }
    var initialPassword by rememberSaveable { mutableStateOf("Admin@KV2026") }
    var mobile by rememberSaveable { mutableStateOf("") }
    var siteName by rememberSaveable { mutableStateOf("") }
    var permissions by rememberSaveable { mutableStateOf(AdminPermission.ALL) }
    var showPassword by rememberSaveable { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Admin • ${company.name}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Each Admin gets a unique Login ID scoped strictly to ${company.name} (and optional site). Existing Admin credentials remain untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = loginId,
                    onValueChange = { loginId = it },
                    label = { Text("Admin Login ID") },
                    placeholder = { Text("e.g. Admin-1 or CAR-ADMIN-2") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("create_admin_login_id")
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Admin Display Name") },
                    placeholder = { Text("e.g. Sharif / Madhu Bai") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("create_admin_name")
                )
                OutlinedTextField(
                    value = initialPassword,
                    onValueChange = { initialPassword = it },
                    label = { Text("Initial Password (Shown Once)") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "Toggle password"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("create_admin_password")
                )
                OutlinedTextField(
                    value = siteName,
                    onValueChange = { siteName = it },
                    label = { Text("Assigned Site / Building (optional)") },
                    placeholder = { Text("Leave blank for all company sites") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("create_admin_site")
                )
                OutlinedTextField(
                    value = mobile,
                    onValueChange = { mobile = it },
                    label = { Text("Contact Mobile (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                AdminPermissionSelector(
                    selectedCsv = permissions,
                    onCsvChanged = { permissions = it }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(loginId, displayName, initialPassword, mobile, siteName, permissions) },
                enabled = loginId.isNotBlank() && displayName.isNotBlank() && initialPassword.length >= 8,
                modifier = Modifier.testTag("create_admin_confirm_button")
            ) {
                Text("Create Admin")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EditAdminAccountDialog(
    admin: EmployeeEntity,
    companies: List<CompanyEntity>,
    onDismiss: () -> Unit,
    onSave: (newLoginId: String, newName: String, newCompanyId: String, siteName: String, isActive: Boolean, permissions: String) -> Unit
) {
    var loginId by rememberSaveable { mutableStateOf(admin.employeeCode) }
    var displayName by rememberSaveable { mutableStateOf(admin.fullName) }
    var companyId by rememberSaveable { mutableStateOf(admin.companyId) }
    var siteName by rememberSaveable { mutableStateOf(admin.assignedSiteName) }
    var isActive by rememberSaveable { mutableStateOf(admin.isActive) }
    var permissions by rememberSaveable { mutableStateOf(admin.adminPermissionsCsv.ifBlank { AdminPermission.ALL }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Admin Account") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Updating Display Name, Site, or Permissions preserves all company records and reports.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = loginId,
                    onValueChange = { loginId = it },
                    label = { Text("Admin Login ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_admin_login_id")
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Admin Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_admin_name")
                )
                Text("Assigned Company", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(companies, key = { "reassign_comp_${it.id}" }) { c ->
                        FilterChip(
                            selected = companyId == c.id,
                            onClick = { companyId = c.id },
                            label = { Text(c.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = siteName,
                    onValueChange = { siteName = it },
                    label = { Text("Assigned Site / Building (optional)") },
                    placeholder = { Text("Leave blank for all company sites") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_admin_site")
                )
                AdminPermissionSelector(
                    selectedCsv = permissions,
                    onCsvChanged = { permissions = it }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Account Active", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isActive, onCheckedChange = { isActive = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(loginId, displayName, companyId, siteName, isActive, permissions) },
                enabled = loginId.isNotBlank() && displayName.isNotBlank(),
                modifier = Modifier.testTag("edit_admin_confirm_button")
            ) {
                Text("Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ResetAdminPasswordDialog(
    admin: EmployeeEntity,
    onDismiss: () -> Unit,
    onConfirm: (newPassword: String, requireChange: Boolean) -> Unit
) {
    var newPassword by rememberSaveable { mutableStateOf("") }
    var requireChange by rememberSaveable { mutableStateOf(false) }
    var showPwd by rememberSaveable { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reset Password • ${admin.employeeCode}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Existing password is never shown in plain text. Set a new secure password (8+ chars with letters and numbers). This action is logged in the audit history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = { Text("New Password") },
                    singleLine = true,
                    visualTransformation = if (showPwd) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPwd = !showPwd }) {
                            Icon(
                                imageVector = if (showPwd) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "Toggle password"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("reset_admin_new_password")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Force change on next login", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = requireChange, onCheckedChange = { requireChange = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(newPassword, requireChange) },
                enabled = newPassword.length >= 8,
                modifier = Modifier.testTag("reset_admin_confirm_button")
            ) {
                Text("Reset Password")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AdjustAdminLimitDialog(
    company: CompanyEntity,
    currentAdminCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var limitText by rememberSaveable { mutableStateOf(company.maxAdminAccounts.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Admin Account Limit • ${company.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Currently using $currentAdminCount of ${company.maxAdminAccounts} Admin account slots. Super Admin can raise this limit anytime (up to 100).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { limitText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Max Admin Accounts") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_limit_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = limitText.toIntOrNull() ?: company.maxAdminAccounts
                    onConfirm(parsed)
                },
                enabled = (limitText.toIntOrNull() ?: 0) >= maxOf(1, currentAdminCount),
                modifier = Modifier.testTag("admin_limit_save_button")
            ) {
                Text("Update Limit")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
