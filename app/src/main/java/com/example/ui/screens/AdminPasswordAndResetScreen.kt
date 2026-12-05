package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.DataResetScope
import com.example.data.local.EmployeeEntity
import com.example.data.local.PasswordResetRequestEntity
import com.example.data.local.PasswordResetStatus
import com.example.data.local.UserRole
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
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
import java.util.Date
import java.util.Locale

/**
 * Admin Security Hub:
 * - Tab 0: Password Management (Reset Requests, Temporary Credential Issuance, Force Change, Unlock, Audit History)
 * - Tab 1: Complete Data Reset (Strictly Super Admin only; 5-step safety workflow with auto backup)
 */
@Composable
fun AdminPasswordAndResetScreen(
    admin: EmployeeEntity,
    officeState: OfficeOsUiState,
    enterpriseState: EnterprisePortalUiState,
    enterpriseViewModel: EnterprisePortalViewModel,
    initialSubTab: Int = 0,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable(initialSubTab) { mutableIntStateOf(initialSubTab) }
    val isSuperAdmin = enterpriseViewModel.repository.isSuperAdmin(admin)

    LaunchedEffect(selectedTab, admin.id) {
        if (selectedTab == 1 && isSuperAdmin) {
            enterpriseViewModel.loadResetPreview(admin)
        }
    }

    val companyEmployeeIds = remember(officeState.allEmployees, isSuperAdmin, admin.companyId, admin.companyName) {
        if (isSuperAdmin) {
            emptySet()
        } else {
            officeState.allEmployees
                .filter { emp ->
                    emp.role != UserRole.ADMIN && (
                        (admin.companyId.isNotBlank() && emp.companyId == admin.companyId) ||
                            emp.companyName.equals(admin.companyName, ignoreCase = true)
                        )
                }
                .map { it.id }
                .toSet()
        }
    }
    val scopedResetRequests = remember(enterpriseState.passwordResetRequests, isSuperAdmin, companyEmployeeIds) {
        if (isSuperAdmin) enterpriseState.passwordResetRequests
        else enterpriseState.passwordResetRequests.filter { it.employeeId in companyEmployeeIds }
    }
    val scopedManagedUsers = remember(officeState.allEmployees, isSuperAdmin, admin.companyId, admin.companyName) {
        officeState.allEmployees.filter { emp ->
            emp.role != UserRole.ADMIN && (
                isSuperAdmin ||
                    (admin.companyId.isNotBlank() && emp.companyId == admin.companyId) ||
                    emp.companyName.equals(admin.companyName, ignoreCase = true)
                )
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (isSuperAdmin) {
            ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = {
                        val pending = scopedResetRequests.count { it.status == PasswordResetStatus.PENDING }
                        Text(if (pending > 0) "Password Management ($pending)" else "Password Management")
                    },
                    icon = { Icon(Icons.Outlined.LockReset, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("admin_sec_tab_passwords")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Reset All Data (Super Admin)") },
                    icon = { Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("admin_sec_tab_data_reset")
                )
            }
        }

        when {
            !isSuperAdmin || selectedTab == 0 -> PasswordManagementSubTab(
                admin = admin,
                officeState = officeState,
                state = enterpriseState,
                scopedResetRequests = scopedResetRequests,
                scopedManagedUsers = scopedManagedUsers,
                vm = enterpriseViewModel
            )
            else -> CompleteDataResetSubTab(admin, isSuperAdmin, enterpriseState, enterpriseViewModel)
        }
    }
}

@Composable
private fun PasswordManagementSubTab(
    admin: EmployeeEntity,
    officeState: OfficeOsUiState,
    state: EnterprisePortalUiState,
    scopedResetRequests: List<PasswordResetRequestEntity>,
    scopedManagedUsers: List<EmployeeEntity>,
    vm: EnterprisePortalViewModel
) {
    var resetTargetEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var resetTargetRequest by remember { mutableStateOf<PasswordResetRequestEntity?>(null) }
    val dateTimeFmt = SimpleDateFormat("dd MMM HH:mm", Locale.US)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Password Reset Requests (${scopedResetRequests.size})",
                subtitle = "Verify identity & issue temporary password (never displays plaintext passwords)"
            )
        }

        if (scopedResetRequests.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.LockReset,
                    title = "No Password Reset Requests",
                    description = "Forgot-password requests submitted by Staff or Supervisors appear here."
                )
            }
        } else {
            items(scopedResetRequests, key = { "reset_req_${it.id}" }) { req ->
                val isPending = req.status == PasswordResetStatus.PENDING
                OfficeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${req.employeeName} (${req.employeeCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("${req.role} • Mobile: ${req.registeredPhone}", style = MaterialTheme.typography.bodySmall, color = CobaltPrimary)
                            }
                            StatusPill(
                                label = req.status,
                                containerColor = if (isPending) AmberSoft else EmeraldSoft,
                                contentColor = if (isPending) AmberShift else EmeraldLive
                            )
                        }
                        Text("Reason: ${req.reason}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = "Requested: ${dateTimeFmt.format(Date(req.requestedAt))}" +
                                (req.handledByAdminCode?.let { " • Handled by $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isPending) {
                            Button(
                                onClick = {
                                    resetTargetRequest = req
                                    resetTargetEmployee = scopedManagedUsers.firstOrNull { it.id == req.employeeId }
                                        ?: officeState.allEmployees.firstOrNull { it.id == req.employeeId }
                                },
                                modifier = Modifier.testTag("approve_reset_request_${req.employeeCode}")
                            ) {
                                Text("Verify & Issue Temporary Password")
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "All Staff & Supervisor Accounts",
                subtitle = "Direct password reset, force password change, and lockout management"
            )
        }

        items(scopedManagedUsers, key = { "managed_emp_${it.id}" }) { emp ->
            val isLocked = emp.lockedUntilMillis > System.currentTimeMillis()
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${emp.fullName} (${emp.employeeCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("${emp.role} • ${emp.contactNumber}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(
                            label = when {
                                isLocked -> "LOCKED"
                                emp.mustChangePassword -> "CHANGE REQ"
                                !emp.isActive -> "INACTIVE"
                                else -> "SECURED"
                            },
                            containerColor = if (isLocked || !emp.isActive) CrimsonSoft else if (emp.mustChangePassword) AmberSoft else EmeraldSoft,
                            contentColor = if (isLocked || !emp.isActive) CrimsonAlert else if (emp.mustChangePassword) AmberShift else EmeraldLive
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            resetTargetRequest = null
                            resetTargetEmployee = emp
                        }) { Text("Reset Password") }
                        OutlinedButton(onClick = { vm.adminForcePasswordChange(admin, emp.id) }) {
                            Text("Force Change")
                        }
                        if (isLocked || !emp.isActive) {
                            Button(onClick = { vm.adminUnlockAccount(admin, emp.id) }) { Text("Unlock") }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Password & Security Audit History (${state.passwordAuditLogs.size})",
                subtitle = "Full trail of password creations, resets, and forced updates"
            )
        }
        items(state.passwordAuditLogs.take(25), key = { "pwd_log_${it.id}" }) { log ->
            OfficeCard {
                Text("${log.action} • ${log.employeeCode}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = CobaltPrimary)
                Text(log.detail, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Actor: ${log.actorCode} • ${dateTimeFmt.format(Date(log.createdAt))}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    val target = resetTargetEmployee
    if (target != null) {
        var tempPwd by rememberSaveable(target.id) { mutableStateOf("") }
        var notes by rememberSaveable(target.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                resetTargetEmployee = null
                resetTargetRequest = null
            },
            title = { Text("Reset Password for ${target.employeeCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a temporary password (min 8 chars). It is immediately PBKDF2-hashed and forces ${target.fullName} to set a personal password on next login.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = tempPwd,
                        onValueChange = { tempPwd = it },
                        label = { Text("Temporary Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("admin_temp_password_input")
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Verification Notes") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.adminResetPassword(admin, target.id, tempPwd, resetTargetRequest?.id, notes) {
                            resetTargetEmployee = null
                            resetTargetRequest = null
                        }
                    },
                    enabled = tempPwd.length >= 8,
                    modifier = Modifier.testTag("admin_confirm_reset_password_button")
                ) { Text("Issue Temporary Password") }
            },
            dismissButton = {
                TextButton(onClick = {
                    resetTargetEmployee = null
                    resetTargetRequest = null
                }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CompleteDataResetSubTab(
    admin: EmployeeEntity,
    isSuperAdmin: Boolean,
    state: EnterprisePortalUiState,
    vm: EnterprisePortalViewModel
) {
    if (!isSuperAdmin) {
        EmptyLedgerCard(
            icon = Icons.Outlined.Security,
            title = "Super Admin Access Only",
            description = "Complete Data Reset is strictly restricted to Super Admin accounts. Staff, Supervisors, and standard admins cannot access this option."
        )
        return
    }

    var selectedScope by rememberSaveable { mutableStateOf(DataResetScope.OPERATIONAL) }
    var adminPassword by rememberSaveable { mutableStateOf("") }
    var typedPhrase by rememberSaveable { mutableStateOf("") }
    var showFinalConfirmDialog by rememberSaveable { mutableStateOf(false) }
    val counts = state.resetPreviewCounts
    val dateFmt = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                color = CrimsonSoft,
                border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = CrimsonAlert)
                        Text(
                            text = "SUPER ADMIN DATA RESET (5-STEP SAFE WORKFLOW)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = CrimsonAlert
                        )
                    }
                    Text(
                        text = "Step 1: Review exact records to be cleared.\nStep 2: Automatic database JSON backup is created before deletion.\nStep 3: Verify Super Admin password.\nStep 4: Type RESET ALL DATA exactly.\nStep 5: Confirm final execution.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        item {
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reset Scope", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedScope == DataResetScope.OPERATIONAL,
                            onClick = { selectedScope = DataResetScope.OPERATIONAL },
                            label = { Text("Operational Reset (Recommended)") },
                            modifier = Modifier.testTag("reset_scope_operational")
                        )
                        FilterChip(
                            selected = selectedScope == DataResetScope.FULL_SYSTEM,
                            onClick = { selectedScope = DataResetScope.FULL_SYSTEM },
                            label = { Text("Full-System Reset") },
                            modifier = Modifier.testTag("reset_scope_full")
                        )
                    }

                    if (counts != null) {
                        Text(
                            text = "Records to be deleted (${counts.totalOperationalRecords} operational records):\n" +
                                "• Attendance records: ${counts.attendanceSessions}\n" +
                                "• Weekly rosters: ${counts.weeklyRosters} (${counts.weeklyRosterEntries} entries)\n" +
                                "• Daily shift rosters: ${counts.dailyRosters}\n" +
                                "• QR scans & daily activities: ${counts.qrScans}\n" +
                                "• Complaints & supervisor activity: ${counts.complaints}\n" +
                                "• Movement alerts & location pings: ${counts.movementAlerts + counts.locationPings}\n" +
                                "• Duty photos, call logs & notifications: ${counts.dutyPhotos + counts.callLogs + counts.notifications}\n" +
                                "• Login/logout & operational audit logs: ${counts.auditLogs}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Surface(
                        color = EmeraldSoft,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (selectedScope == DataResetScope.OPERATIONAL) {
                                "PRESERVED: Employee Master records, user accounts, registered mobile numbers, companies, buildings, floors, shift configs, and system settings remain intact."
                            } else {
                                "FULL-SYSTEM RESET WARNING: Also deletes non-Super-Admin staff accounts & floor assignments. Only the Super Admin account and backup archive are retained."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (selectedScope == DataResetScope.OPERATIONAL) EmeraldLive else CrimsonAlert,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    OutlinedTextField(
                        value = adminPassword,
                        onValueChange = { adminPassword = it },
                        label = { Text("Step 3: Super Admin Password Verification") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("data_reset_admin_password_input")
                    )
                    OutlinedTextField(
                        value = typedPhrase,
                        onValueChange = { typedPhrase = it },
                        label = { Text("Step 4: Type RESET ALL DATA exactly") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("data_reset_phrase_input")
                    )
                    Button(
                        onClick = { showFinalConfirmDialog = true },
                        enabled = !state.isBusy && adminPassword.isNotBlank() && typedPhrase.trim() == "RESET ALL DATA",
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("data_reset_continue_button")
                    ) {
                        Text("Step 5: Review & Confirm Data Reset")
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Data Reset Audit History (${state.dataResetHistory.size})",
                subtitle = "Every reset records Admin ID, timestamp, scope, and automatic backup file path"
            )
        }

        items(state.dataResetHistory, key = { it.id }) { hist ->
            OfficeCard {
                Text("${hist.resetScope} • By ${hist.adminCode} (${hist.adminName})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = CrimsonAlert)
                Text(hist.deletedSummary, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Backup: ${hist.backupFilePath}\nTime: ${dateFmt.format(Date(hist.createdAt))}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showFinalConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showFinalConfirmDialog = false },
            icon = { Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = CrimsonAlert) },
            title = { Text("Final Confirmation: $selectedScope") },
            text = {
                Text(
                    "An automatic backup file will be written to internal backups storage immediately before clearing records. Proceed with $selectedScope reset?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinalConfirmDialog = false
                        vm.executeCompleteDataReset(admin, adminPassword, typedPhrase, selectedScope) {
                            adminPassword = ""
                            typedPhrase = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert, contentColor = Color.White),
                    modifier = Modifier.testTag("data_reset_final_confirm_button")
                ) { Text("Backup & Execute Reset") }
            },
            dismissButton = {
                TextButton(onClick = { showFinalConfirmDialog = false }) { Text("Cancel") }
            }
        )
    }
}
