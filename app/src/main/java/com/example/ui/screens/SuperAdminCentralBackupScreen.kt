package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.remote.CentralBackupSnapshotItem
import com.example.data.remote.CloudSyncGoogleSignInButton
import com.example.data.remote.CloudSyncStatusUiState
import com.example.data.remote.SuperAdminCentralBackupUiState
import com.example.data.remote.SyncIndicatorState
import com.example.data.remote.SystemSyncAuditItem
import com.example.data.remote.signOutCloudSync
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatBackupDateTime(millis: Long): String {
    if (millis <= 0L) return "Not yet recorded"
    return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date(millis))
}

/**
 * Super Admin Exclusive Centralized Backup, Cloud Sync & Multi-Device Data Management Console.
 *
 * Strictly restricted to the authorized Super Admin portal (`isSuperAdmin == true`).
 * Regular Admins, Supervisors, and Staff can NEVER open or view this screen or the centralized
 * Super Admin backup email address.
 */
@Composable
fun SuperAdminCentralBackupScreen(
    isSuperAdmin: Boolean,
    companies: List<CompanyEntity>,
    allEmployees: List<EmployeeEntity>,
    cloudSyncStatus: CloudSyncStatusUiState,
    backupState: SuperAdminCentralBackupUiState,
    onGoogleAuthSuccess: () -> Unit,
    onGoogleAuthError: (String) -> Unit,
    onDisconnectCloudSync: () -> Unit,
    onSyncAllNow: () -> Unit,
    onBackupAllCompanies: () -> Unit,
    onBackupCompany: (CompanyEntity) -> Unit,
    onSyncCompany: (CompanyEntity) -> Unit,
    onVerifyBackupIntegrity: (CentralBackupSnapshotItem) -> Unit,
    onRestoreBackup: (CentralBackupSnapshotItem) -> Unit,
    onSaveBackupSchedule: (enabled: Boolean, intervalHours: Int, retentionCount: Int) -> Unit,
    onRetryFailedSync: (SystemSyncAuditItem) -> Unit,
    onResolveFailedSync: (String) -> Unit,
    onUpdateCompanyMemberSyncRole: (companyId: String, memberUid: String, companyCode: String, syncRole: String) -> Unit,
    onChangeSuperAdminEmail: (
        currentEmail: String,
        currentPassword: String,
        newEmail: String,
        confirmNewEmail: String,
        onComplete: (Boolean, String) -> Unit
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Hard RBAC safety guard: never expose Super Admin backup email or controls to non-Super Admins
    if (!isSuperAdmin) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            EmptyLedgerCard(
                icon = Icons.Outlined.Lock,
                title = "Super Admin Authorization Required",
                description = "Centralized backup administration and synchronization diagnostics are strictly restricted to the Super Admin Portal."
            )
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var scheduleEnabled by remember(backupState.config.backupEnabled) {
        mutableStateOf(backupState.config.backupEnabled)
    }
    var scheduleIntervalHours by remember(backupState.config.autoBackupIntervalHours) {
        mutableIntStateOf(backupState.config.autoBackupIntervalHours)
    }
    var scheduleRetention by remember(backupState.config.retentionCount) {
        mutableIntStateOf(backupState.config.retentionCount)
    }
    var auditFilterFailedOnly by rememberSaveable { mutableStateOf(false) }
    var pendingRestoreSnapshot by remember { mutableStateOf<CentralBackupSnapshotItem?>(null) }
    var showChangeEmailDialog by rememberSaveable { mutableStateOf(false) }
    var manageRoleCompany by remember { mutableStateOf<CompanyEntity?>(null) }

    val displayedAudits = remember(backupState.auditLogs, backupState.failedSyncRecords, auditFilterFailedOnly) {
        if (auditFilterFailedOnly) backupState.failedSyncRecords else backupState.auditLogs
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("super_admin_central_backup_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Centralized Backup Authority Hero Card
        item(key = "central_backup_hero") {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ObsidianDeep,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(ObsidianDeep, Color(0xFF142442))))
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
                                    text = "SUPER ADMIN CENTRALIZED BACKUP INFRASTRUCTURE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CobaltBright
                                )
                                Text(
                                    text = "Cloud Sync & Data Recovery",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IceText
                                )
                            }
                            val (syncLabel, syncBg, syncFg) = when (cloudSyncStatus.indicatorState) {
                                SyncIndicatorState.SYNCED -> Triple("SYNCED", Color(0xFF064E3B), Color(0xFF34D399))
                                SyncIndicatorState.SYNCING -> Triple("SYNCING", Color(0xFF1E3A8A), CobaltBright)
                                SyncIndicatorState.PENDING -> Triple("PENDING", Color(0xFF78350F), AmberShift)
                                SyncIndicatorState.OFFLINE -> Triple("OFFLINE", Color(0xFF334155), Color(0xFFCBD5E1))
                                SyncIndicatorState.FAILED -> Triple("FAILED", Color(0xFF7F1D1D), Color(0xFFFCA5A5))
                            }
                            StatusPill(
                                label = syncLabel,
                                containerColor = syncBg,
                                contentColor = syncFg,
                                leadingDot = true
                            )
                        }

                        // Authorized Primary Super Admin Backup Email (Super Admin Portal ONLY)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF10203A),
                            border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.VerifiedUser,
                                        contentDescription = "Primary Super Admin Backup Account",
                                        tint = Color(0xFF34D399),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "CENTRALIZED BACKUP EMAIL (EXCLUSIVE SUPER ADMIN)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IceMuted
                                    )
                                }
                                Text(
                                    text = backupState.config.primarySuperAdminEmail,
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = IceText,
                                    modifier = Modifier.testTag("super_admin_backup_email_value")
                                )
                                Text(
                                    text = if (backupState.isAuthorizedSuperAdminCloudSession) {
                                        "Verified Super Admin cloud session active"
                                    } else {
                                        "Sign in with Google using ${backupState.config.primarySuperAdminEmail} to run backups & recovery"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (backupState.isAuthorizedSuperAdminCloudSession) Color(0xFF34D399) else AmberShift
                                )
                            }
                        }

                        // Telemetry Grid: Backup Status, Last Backup, Last Sync, Connected Companies
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HeroMetricChip(
                                label = "BACKUP STATUS",
                                value = backupState.config.lastBackupStatus,
                                accent = if (backupState.config.lastBackupStatus == "SUCCESS") Color(0xFF34D399) else CobaltBright,
                                modifier = Modifier.weight(1f)
                            )
                            HeroMetricChip(
                                label = "COMPANIES",
                                value = "${companies.size} DB(s)",
                                accent = CobaltBright,
                                modifier = Modifier.weight(1f)
                            )
                            HeroMetricChip(
                                label = "DEVICES",
                                value = "${backupState.deviceSyncStatuses.size}",
                                accent = Color(0xFF34D399),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Last Successful Backup: ${formatBackupDateTime(backupState.config.lastBackupAtMillis)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = IceMuted
                            )
                            Text(
                                text = "Last Synchronization: ${formatBackupDateTime(maxOf(cloudSyncStatus.lastSyncedAtMillis, backupState.config.lastSyncAtMillis))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = IceMuted
                            )
                        }

                        if (!backupState.isAuthorizedSuperAdminCloudSession) {
                            CloudSyncGoogleSignInButton(
                                onAuthSuccess = onGoogleAuthSuccess,
                                onAuthError = onGoogleAuthError,
                                label = "Sign in as Super Admin (${backupState.config.primarySuperAdminEmail})",
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (cloudSyncStatus.isConnected) {
                                OutlinedButton(
                                    onClick = {
                                        signOutCloudSync(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            onBeforeSignOut = onDisconnectCloudSync
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("super_admin_switch_google_account_button")
                                ) {
                                    Text("Switch Google Account", color = IceText)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onBackupAllCompanies,
                                    enabled = !backupState.isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("backup_all_companies_button")
                                ) {
                                    if (backupState.isBusy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            color = Color.White,
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(Icons.Outlined.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Backup All")
                                }
                                OutlinedButton(
                                    onClick = onSyncAllNow,
                                    enabled = !cloudSyncStatus.isSyncing,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, CobaltBright),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("super_admin_sync_now_button")
                                ) {
                                    Icon(
                                        Icons.Outlined.Sync,
                                        contentDescription = null,
                                        tint = IceText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Sync Now", color = IceText)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Automatic Backup Scheduling Card
        item(key = "auto_backup_schedule_card") {
            OfficeCard {
                SectionHeader(
                    title = "Automatic Backup Schedule",
                    subtitle = "Background WorkManager verified cloud backups"
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Enable Scheduled Cloud Backups",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Runs automatically when internet is available",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = scheduleEnabled,
                        onCheckedChange = { scheduleEnabled = it },
                        modifier = Modifier.testTag("auto_backup_enable_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Backup Interval",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(6, 12, 24, 72, 168).forEach { hours ->
                        FilterChip(
                            selected = scheduleIntervalHours == hours,
                            onClick = { scheduleIntervalHours = hours },
                            label = {
                                Text(
                                    when (hours) {
                                        24 -> "Daily (24h)"
                                        72 -> "3 Days (72h)"
                                        168 -> "Weekly (168h)"
                                        else -> "Every ${hours}h"
                                    }
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Snapshot Retention",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(5, 10, 20, 30).forEach { count ->
                        FilterChip(
                            selected = scheduleRetention == count,
                            onClick = { scheduleRetention = count },
                            label = { Text("Keep $count") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        onSaveBackupSchedule(scheduleEnabled, scheduleIntervalHours, scheduleRetention)
                    },
                    enabled = backupState.isAuthorizedSuperAdminCloudSession && !backupState.isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("save_backup_schedule_button")
                ) {
                    Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Automatic Backup Schedule")
                }
            }
        }

        // 3. Connected Company-Wise Database Management
        item(key = "connected_companies_header") {
            SectionHeader(
                title = "Connected Company Databases (${companies.size})",
                subtitle = "Company-isolated multi-tenant workspaces synchronized across personal Google accounts"
            )
        }

        if (companies.isEmpty()) {
            item(key = "no_companies_empty") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Storage,
                    title = "No Company Databases Registered",
                    description = "Add a company in Super Admin Company Management to initialize centralized backup and sync."
                )
            }
        } else {
            items(companies, key = { "db_${it.id}" }) { company ->
                val staffCount = allEmployees.count {
                    !it.isSuperAdmin && (it.companyId == company.id || it.companyName.equals(company.name, ignoreCase = true))
                }
                val deviceCount = backupState.deviceSyncStatuses.count { it.companyId == company.id }
                val latestBackup = backupState.backupHistory.firstOrNull { it.companyId == company.id }

                OfficeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = company.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Code: ${company.companyCode} • $staffCount user(s) • $deviceCount device(s)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CobaltPrimary
                                )
                            }
                            StatusPill(
                                label = company.companyStatus,
                                containerColor = if (company.isActive) EmeraldSoft else CrimsonSoft,
                                contentColor = if (company.isActive) EmeraldLive else CrimsonAlert
                            )
                        }

                        Text(
                            text = if (latestBackup != null) {
                                "Latest Backup: ${formatBackupDateTime(latestBackup.createdAtMillis)} (${latestBackup.status})"
                            } else {
                                "Latest Backup: No snapshot yet"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onBackupCompany(company) },
                                enabled = backupState.isAuthorizedSuperAdminCloudSession && !backupState.isBusy,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("backup_company_${company.id}")
                            ) {
                                Icon(Icons.Outlined.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Backup")
                            }
                            OutlinedButton(
                                onClick = { onSyncCompany(company) },
                                enabled = !cloudSyncStatus.isSyncing,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("sync_company_${company.id}")
                            ) {
                                Icon(Icons.Outlined.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync")
                            }
                            OutlinedButton(
                                onClick = { manageRoleCompany = company },
                                enabled = backupState.isAuthorizedSuperAdminCloudSession,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("manage_sync_role_${company.id}")
                            ) {
                                Icon(Icons.Outlined.AdminPanelSettings, contentDescription = "Admin Sync Role", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // 4. Device-Wise Synchronization Status Monitor
        item(key = "device_sync_monitor_header") {
            SectionHeader(
                title = "Device-Wise Synchronization Status (${backupState.deviceSyncStatuses.size})",
                subtitle = "Real-time sync health across Staff, Supervisor, Admin, and Super Admin phones"
            )
        }

        if (backupState.deviceSyncStatuses.isEmpty()) {
            item(key = "no_devices_empty") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Devices,
                    title = "Waiting for Device Sync Telemetry",
                    description = "Connected company devices automatically report sync status, pending queue counts, and last sync timestamps here."
                )
            }
        } else {
            items(backupState.deviceSyncStatuses, key = { "dev_${it.companyId}_${it.deviceId}" }) { dev ->
                val (badgeBg, badgeFg) = when (dev.syncState) {
                    "SYNCED" -> EmeraldSoft to EmeraldLive
                    "SYNCING" -> CobaltContainer to CobaltPrimary
                    "PENDING" -> AmberSoft to AmberShift
                    "FAILED" -> CrimsonSoft to CrimsonAlert
                    else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
                }
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Devices,
                                    contentDescription = null,
                                    tint = CobaltPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = dev.deviceModel,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "${dev.portalRole} • ${dev.companyCode} • ID ${dev.deviceId.take(12)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Last Sync: ${formatBackupDateTime(dev.lastSyncedAtMillis)} • Pending: ${dev.pendingCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (dev.lastError.isNotBlank()) {
                                Text(
                                    text = dev.lastError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CrimsonAlert
                                )
                            }
                        }
                        StatusPill(
                            label = dev.syncState,
                            containerColor = badgeBg,
                            contentColor = badgeFg,
                            leadingDot = true
                        )
                    }
                }
            }
        }

        // 5. Backup History & Verified Data Recovery
        item(key = "backup_history_header") {
            SectionHeader(
                title = "Backup History & Verified Recovery (${backupState.backupHistory.size})",
                subtitle = "SHA-256 tamper-checked snapshots with multi-device restoration"
            )
        }

        if (backupState.backupHistory.isEmpty()) {
            item(key = "no_backups_empty") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Backup,
                    title = "No Centralized Backup Snapshots Yet",
                    description = "Tap Backup All above or Backup on any company database to create your first SHA-256 verified cloud snapshot."
                )
            }
        } else {
            items(backupState.backupHistory, key = { "bkp_${it.id}" }) { snap ->
                val (stBg, stFg) = when (snap.status) {
                    "VERIFIED" -> EmeraldSoft to EmeraldLive
                    "RESTORED" -> CobaltContainer to CobaltPrimary
                    else -> CrimsonSoft to CrimsonAlert
                }
                OfficeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${snap.companyName} (${snap.companyCode})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${snap.triggerType} • ${formatBackupDateTime(snap.createdAtMillis)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(label = snap.status, containerColor = stBg, contentColor = stFg)
                        }

                        Text(
                            text = "Records: ${snap.staffCount} staff • ${snap.supervisorCount} sup • ${snap.shiftMobileCount} shift mob • ${snap.attendanceCount} attendance",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "SHA-256: ${snap.checksumSha256.take(20)}…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = CobaltPrimary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onVerifyBackupIntegrity(snap) },
                                enabled = backupState.isAuthorizedSuperAdminCloudSession && !backupState.isBusy,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("verify_backup_${snap.id}")
                            ) {
                                Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verify")
                            }
                            Button(
                                onClick = { pendingRestoreSnapshot = snap },
                                enabled = backupState.isAuthorizedSuperAdminCloudSession && !backupState.isBusy,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("restore_backup_${snap.id}")
                            ) {
                                Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restore")
                            }
                        }
                    }
                }
            }
        }

        // 6. Failed Synchronization Monitor & Audit Logs
        item(key = "failed_sync_audit_header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(
                    title = "Failed Sync Monitor & Audit Logs",
                    subtitle = "Track sync errors, manual retries, backups, and recovery events"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !auditFilterFailedOnly,
                        onClick = { auditFilterFailedOnly = false },
                        label = { Text("All Audit Logs (${backupState.auditLogs.size})") },
                        leadingIcon = { Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = auditFilterFailedOnly,
                        onClick = { auditFilterFailedOnly = true },
                        label = { Text("Failed Syncs (${backupState.failedSyncRecords.size})") },
                        leadingIcon = { Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }
        }

        if (displayedAudits.isEmpty()) {
            item(key = "no_audits_empty") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.History,
                    title = if (auditFilterFailedOnly) "Zero Failed Synchronizations" else "No Audit Entries Recorded",
                    description = if (auditFilterFailedOnly) {
                        "All monitored company databases are healthy with no unresolved sync failures."
                    } else {
                        "Backup, integrity verification, restore, and schedule events are recorded here automatically."
                    }
                )
            }
        } else {
            items(displayedAudits.take(30), key = { "aud_${it.id}" }) { audit ->
                val (sevBg, sevFg) = when (audit.severity) {
                    "ERROR" -> CrimsonSoft to CrimsonAlert
                    "WARNING" -> AmberSoft to AmberShift
                    else -> EmeraldSoft to EmeraldLive
                }
                OfficeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${audit.eventType} • ${audit.companyName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(label = audit.severity, containerColor = sevBg, contentColor = sevFg)
                        }
                        Text(
                            text = audit.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${formatBackupDateTime(audit.createdAtMillis)} • Device ${audit.deviceId.take(12)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (audit.eventType == "SYNC_FAILED" && !audit.resolved) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onRetryFailedSync(audit) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("retry_failed_sync_${audit.id}")
                                ) {
                                    Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Retry Sync")
                                }
                                OutlinedButton(
                                    onClick = { onResolveFailedSync(audit.id) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("resolve_failed_sync_${audit.id}")
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Resolve")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7. Secure Super Admin Email Management Card
        item(key = "super_admin_email_security_card") {
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(
                        title = "Secure Super Admin Email Management",
                        subtitle = "Protected by active Super Admin authentication, password check, and confirmation"
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Email,
                            contentDescription = null,
                            tint = CobaltPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = backupState.config.primarySuperAdminEmail,
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "Regular Admins, Supervisors, and Staff cannot view, modify, or replace this centralized backup account.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { showChangeEmailDialog = true },
                        enabled = backupState.isAuthorizedSuperAdminCloudSession,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("change_super_admin_email_button")
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Change Super Admin Backup Email")
                    }
                }
            }
        }
    }

    // Verified Restore Confirmation Dialog
    val restoreTarget = pendingRestoreSnapshot
    if (restoreTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingRestoreSnapshot = null },
            icon = { Icon(Icons.Outlined.Restore, contentDescription = null, tint = CobaltPrimary) },
            title = { Text("Restore Verified Company Backup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "This will verify SHA-256 integrity, capture a Pre-Restore safety snapshot, and restore ${restoreTarget.companyName} (${restoreTarget.companyCode}) across the centralized cloud database."
                    )
                    Text(
                        "All connected phones logged into ${restoreTarget.companyCode} will automatically receive the restored data.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "SHA-256: ${restoreTarget.checksumSha256.take(24)}…",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = CobaltPrimary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestoreSnapshot = null
                        onRestoreBackup(restoreTarget)
                    },
                    modifier = Modifier.testTag("confirm_restore_backup_button")
                ) {
                    Text("Verify & Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreSnapshot = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Secure Super Admin Email Change Dialog (requires verified Super Admin auth + password + email confirmation)
    if (showChangeEmailDialog) {
        var currentEmail by rememberSaveable { mutableStateOf(backupState.config.primarySuperAdminEmail) }
        var currentPassword by rememberSaveable { mutableStateOf("") }
        var newEmail by rememberSaveable { mutableStateOf("") }
        var confirmNewEmail by rememberSaveable { mutableStateOf("") }
        var dialogError by rememberSaveable { mutableStateOf<String?>(null) }
        var submitting by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!submitting) showChangeEmailDialog = false },
            icon = { Icon(Icons.Outlined.Lock, contentDescription = null, tint = CobaltPrimary) },
            title = { Text("Change Super Admin Backup Email") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Requires active verified Super Admin Google session, current Super Admin password, and confirmation of the new email address.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = currentEmail,
                        onValueChange = { currentEmail = it; dialogError = null },
                        label = { Text("Current Super Admin Email") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("change_email_current_input")
                    )
                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = { currentPassword = it; dialogError = null },
                        label = { Text("Current Super Admin Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("change_email_password_input")
                    )
                    OutlinedTextField(
                        value = newEmail,
                        onValueChange = { newEmail = it; dialogError = null },
                        label = { Text("New Super Admin Email") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("change_email_new_input")
                    )
                    OutlinedTextField(
                        value = confirmNewEmail,
                        onValueChange = { confirmNewEmail = it; dialogError = null },
                        label = { Text("Confirm New Super Admin Email") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("change_email_confirm_input")
                    )
                    if (!dialogError.isNullOrBlank()) {
                        Text(
                            text = dialogError!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = CrimsonAlert
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !submitting,
                    onClick = {
                        submitting = true
                        onChangeSuperAdminEmail(currentEmail, currentPassword, newEmail, confirmNewEmail) { ok, msg ->
                            submitting = false
                            if (ok) {
                                showChangeEmailDialog = false
                            } else {
                                dialogError = msg
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm_change_super_admin_email_button")
                ) {
                    Text(if (submitting) "Verifying..." else "Confirm Change")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !submitting,
                    onClick = { showChangeEmailDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Company Admin Sync Role Management Dialog (Grant/Revoke ADMIN sync role for personal Google UIDs)
    val roleTargetCompany = manageRoleCompany
    if (roleTargetCompany != null) {
        var memberUidInput by rememberSaveable { mutableStateOf("") }
        var selectedRole by rememberSaveable { mutableStateOf("ADMIN") }
        AlertDialog(
            onDismissRequest = { manageRoleCompany = null },
            icon = { Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, tint = CobaltPrimary) },
            title = { Text("Company Sync Access • ${roleTargetCompany.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Authorize a Company Admin's personal Google account UID to publish roster, supervisor, geofence, and theme updates to ${roleTargetCompany.companyCode}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = memberUidInput,
                        onValueChange = { memberUidInput = it },
                        label = { Text("Firebase User UID") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("company_member_uid_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedRole == "ADMIN",
                            onClick = { selectedRole = "ADMIN" },
                            label = { Text("Company Admin (Write)") }
                        )
                        FilterChip(
                            selected = selectedRole == "MEMBER",
                            onClick = { selectedRole = "MEMBER" },
                            label = { Text("Member (Staff/Sup)") }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = memberUidInput.trim().isNotBlank(),
                    onClick = {
                        onUpdateCompanyMemberSyncRole(
                            roleTargetCompany.id,
                            memberUidInput.trim(),
                            roleTargetCompany.companyCode,
                            selectedRole
                        )
                        manageRoleCompany = null
                    },
                    modifier = Modifier.testTag("confirm_company_sync_role_button")
                ) {
                    Text("Apply Role")
                }
            },
            dismissButton = {
                TextButton(onClick = { manageRoleCompany = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun HeroMetricChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF10203A),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = IceMuted
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = accent
            )
        }
    }
}
