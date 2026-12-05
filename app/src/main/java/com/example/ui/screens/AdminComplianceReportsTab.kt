package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ui.components.EmptyLedgerCard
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
import com.example.ui.viewmodel.HousekeepingUiState
import com.example.ui.viewmodel.OfficeOsUiState

@Composable
fun AdminComplianceReportsTab(
    uiState: OfficeOsUiState,
    hkState: HousekeepingUiState,
    isSuperAdmin: Boolean = false,
    onShareExcel: () -> Unit,
    onShareCsv: () -> Unit,
    onSaveExcelToUri: (Uri) -> Unit,
    onSaveCsvToUri: (Uri) -> Unit,
    onShareHousekeepingPdf: () -> Unit,
    onSaveHousekeepingPdfToUri: (Uri) -> Unit,
    onShareShiftRoster: () -> Unit,
    onSaveShiftRosterToUri: (Uri) -> Unit,
    onImportShiftRosterFromUri: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val createExcelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
    ) { uri ->
        if (uri != null) onSaveExcelToUri(uri)
    }

    val createCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) onSaveCsvToUri(uri)
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) onSaveHousekeepingPdfToUri(uri)
    }

    val createShiftRosterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) onSaveShiftRosterToUri(uri)
    }

    val importShiftRosterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportShiftRosterFromUri(uri)
    }

    val currentAdmin = uiState.currentUser
    val isSuperAdmin = currentAdmin?.role == com.example.data.local.UserRole.ADMIN &&
        (currentAdmin.isSuperAdmin || currentAdmin.employeeCode.equals("admin", ignoreCase = true))
    val staffCount = uiState.allEmployees.count { emp ->
        emp.role == com.example.data.local.UserRole.EMPLOYEE && (
            isSuperAdmin || currentAdmin == null ||
                (currentAdmin.companyId.isNotBlank() && emp.companyId == currentAdmin.companyId) ||
                emp.companyName.equals(currentAdmin.companyName, ignoreCase = true)
            )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Shift Roster Export & Import Card
        item {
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
                    Column {
                        Text(
                            text = "Shift Roster Export & Import (.csv)",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Export staff shift schedules, update shift timings in Excel/Sheets, and import back to update all employees at once.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Roster ready: $staffCount employees • Columns: Employee_ID, Full_Name, Department, Designation, Shift_Name, Start_Time (HH:mm), End_Time (HH:mm), Status",
                    style = MaterialTheme.typography.labelSmall,
                    color = CobaltPrimary
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { createShiftRosterLauncher.launch("KVWorkplace_Shift_Roster.csv") },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_shift_roster_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export Roster")
                    }

                    OutlinedButton(
                        onClick = onShareShiftRoster,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_shift_roster_button")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share Roster")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        importShiftRosterLauncher.launch(
                            arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "*/*")
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("import_shift_roster_button")
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Import Updated Shift Roster (.csv)")
                }
            }
        }

        // Native Excel (.xlsx) & CSV Export Engine Card
        item {
            OfficeCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.TableChart,
                        contentDescription = null,
                        tint = EmeraldLive
                    )
                    Column {
                        Text(
                            text = "Excel (.xlsx), PDF & CSV Reporting Engine",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "8-sheet OOXML workbook: Attendance, Location, Calls, Devices, Floor Assignments, QR Scans, Complaints & Performance",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Dataset ready: ${uiState.allAttendance.size} shifts • ${hkState.assignments.size} assignments • ${hkState.qrScans.size} QR scans • ${hkState.complaints.size} complaints",
                    style = MaterialTheme.typography.labelMedium,
                    color = CobaltPrimary
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { createExcelLauncher.launch("KVWorkplace_Workforce_Report.xlsx") },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_xlsx_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save .xlsx")
                    }

                    OutlinedButton(
                        onClick = onShareExcel,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_xlsx_button")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share .xlsx")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { createCsvLauncher.launch("KVWorkplace_Attendance_Calls.csv") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("save_csv_button")
                    ) {
                        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save .csv")
                    }

                    OutlinedButton(
                        onClick = onShareCsv,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("share_csv_button")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share .csv")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { createPdfLauncher.launch("KVWorkplace_Housekeeping_Report.pdf") },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_hk_pdf_button")
                    ) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save PDF")
                    }

                    OutlinedButton(
                        onClick = onShareHousekeepingPdf,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("share_hk_pdf_button")
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share PDF")
                    }
                }
            }
        }

        // BYOD Managed Device Fleet Compliance
        item {
            SectionHeader(
                title = "Managed BYOD Device Registry",
                subtitle = "Android Enterprise Work Profile & encryption audit"
            )
        }

        if (uiState.managedDevices.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.PhoneAndroid,
                    title = "No Devices Enrolled Yet",
                    description = "Employee BYOD device telemetry registers automatically upon authentication."
                )
            }
        } else {
            items(uiState.managedDevices, key = { it.id }) { device ->
                val (bg, fg) = when (device.complianceStatus) {
                    "COMPLIANT" -> EmeraldSoft to EmeraldLive
                    "ATTENTION" -> AmberSoft to AmberShift
                    else -> CrimsonSoft to CrimsonAlert
                }
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${device.employeeCode} • ${device.manufacturer} ${device.deviceModel}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${device.androidVersion} • Patch ${device.securityPatch}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Work Profile: ${if (device.isWorkProfile) "Yes" else "BYOD Personal"} • Lock: ${if (device.isScreenLockSecured) "OK" else "Missing"} • Enc: ${if (device.isEncrypted) "Yes" else "No"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(label = device.complianceStatus, containerColor = bg, contentColor = fg)
                    }
                }
            }
        }

        // Security Audit Log Ledger
        item {
            SectionHeader(
                title = "Security & Compliance Audit Log",
                subtitle = "Immutable event trail across authentication, shifts & admin actions"
            )
        }

        if (uiState.auditLogs.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Security,
                    title = "No Audit Events",
                    description = "Authentication and administrative operations appear here."
                )
            }
        } else {
            items(uiState.auditLogs.take(25), key = { it.id }) { event ->
                val (bg, fg) = when (event.severity) {
                    "CRITICAL" -> CrimsonSoft to CrimsonAlert
                    "WARN" -> AmberSoft to AmberShift
                    else -> CobaltContainer to CobaltPrimary
                }
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${event.action} • ${event.actorCode}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = event.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = TelemetryFormatters.formatDateTime(event.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPill(label = event.severity, containerColor = bg, contentColor = fg)
                    }
                }
            }
        }

        // Super Admin ONLY Developer Technical Information (strictly hidden from Company Admins, Supervisors & Staff)
        if (isSuperAdmin) {
            item {
                var showRestrictedDevInfo by rememberSaveable { mutableStateOf(false) }
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.DeveloperMode, contentDescription = null, tint = CobaltPrimary)
                            Column {
                                Text(
                                    text = "Super Admin Developer Settings",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "API endpoints & sync diagnostics (Super Admin exclusive)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = showRestrictedDevInfo,
                            onCheckedChange = { showRestrictedDevInfo = it },
                            modifier = Modifier.testTag("toggle_restricted_dev_settings")
                        )
                    }
                    if (showRestrictedDevInfo) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "App Version: v${BuildConfig.VERSION_NAME} • Schema: Room v10",
                            style = MaterialTheme.typography.labelSmall,
                            color = CobaltPrimary
                        )
                        Text(
                            text = "API Base URL: ${uiState.preferences.serverBaseUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Pending Sync Queue: ${uiState.pendingSyncCount} • Last Sync: ${uiState.preferences.lastSyncMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}
