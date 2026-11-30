package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintHistoryEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.QrScanType
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryFormatters
import com.example.ui.theme.AmberShift
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.viewmodel.HousekeepingUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class StaffFloorZoneItem(
    val id: String,
    val zoneId: String,
    val qrCode: String,
    val floorName: String,
    val wing: String,
    val areaName: String,
    val metaLine: String
)

/**
 * Staff Portal Floors Tab:
 * Combines Floor Deployment QR Check-In / Check-Out, Assigned Floor Zones, QR Scan History,
 * and the strict Floor-Isolated Complaint Queue in one unified workspace.
 */
@Composable
fun EmployeeHousekeepingTab(
    employee: EmployeeEntity,
    activeShift: AttendanceSessionEntity?,
    hkState: HousekeepingUiState,
    authorizedComplaints: List<CleaningComplaintEntity>,
    complaintHistory: List<ComplaintHistoryEntity>,
    highlightedComplaintId: String?,
    nowMillis: Long,
    onScanQr: (rawPayload: String, scanType: String) -> Unit,
    onClaimWorkInProgress: (complaintId: String) -> Unit,
    onCompleteWithPhoto: (complaintId: String, photoPath: String?, remarks: String) -> Unit,
    onDismissWarning: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val deployedFloorName = remember(activeShift?.assignedFloorName, employee.assignedFloorName) {
        activeShift?.assignedFloorName?.takeIf { it.isNotBlank() }
            ?: employee.assignedFloorName.takeIf { it.isNotBlank() }
            ?: employee.department
    }

    val myAssignments = remember(hkState.assignments, employee.id, employee.employeeCode) {
        hkState.assignments.filter {
            it.isActive && (it.employeeId == employee.id || it.employeeCode.equals(employee.employeeCode, ignoreCase = true))
        }
    }

    val floorZoneItems = remember(myAssignments, hkState.zones, deployedFloorName) {
        if (myAssignments.isNotEmpty()) {
            myAssignments.map { a ->
                StaffFloorZoneItem(
                    id = a.id,
                    zoneId = a.zoneId,
                    qrCode = a.qrCode,
                    floorName = a.floorName,
                    wing = a.wing,
                    areaName = a.areaName,
                    metaLine = "${a.qrCode} • ${a.scheduleType} • ${a.shiftName}"
                )
            }
        } else {
            hkState.zones
                .filter { it.isActive && it.floorName.equals(deployedFloorName.trim(), ignoreCase = true) }
                .map { z ->
                    StaffFloorZoneItem(
                        id = z.id,
                        zoneId = z.id,
                        qrCode = z.qrCode,
                        floorName = z.floorName,
                        wing = z.wing,
                        areaName = z.areaName,
                        metaLine = "${z.qrCode} • ${z.building} • Deployed Floor QR"
                    )
                }
        }
    }

    val myScans = remember(hkState.qrScans, employee.id, employee.employeeCode) {
        hkState.qrScans.filter {
            it.employeeId == employee.id || it.employeeCode.equals(employee.employeeCode, ignoreCase = true)
        }
    }

    val activeFloorScan = remember(myScans, todayKey) {
        myScans.firstOrNull { it.dateKey == todayKey && it.isAuthorized && it.checkOutAt == null }
    }

    val openComplaintCount = remember(authorizedComplaints) {
        authorizedComplaints.count { !it.isClosed() }
    }

    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) }
    var showScanner by remember { mutableStateOf(false) }
    var scannerInitialType by remember { mutableStateOf(QrScanType.CHECK_IN) }

    // Jump straight to Floor Complaints when opened from a complaint notification deep link
    LaunchedEffect(highlightedComplaintId) {
        if (!highlightedComplaintId.isNullOrBlank()) {
            selectedSubTab = 1
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianDeep),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Always-Visible Floor Deployment QR Check-In / Check-Out Hero Card
        item(key = "floor_qr_hero") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (activeFloorScan != null) EmeraldLive.copy(alpha = 0.65f) else CobaltBright.copy(alpha = 0.4f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("staff_floor_qr_hero_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "FLOOR DEPLOYMENT QR",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (activeFloorScan != null) Color(0xFF34D399) else CobaltBright
                            )
                            Text(
                                text = "Floor QR Check-In & Check-Out",
                                style = MaterialTheme.typography.titleMedium,
                                color = IceText
                            )
                            Text(
                                text = if (activeFloorScan != null) {
                                    "On Floor: ${activeFloorScan.floorName} • ${activeFloorScan.areaName} (${activeFloorScan.qrCode}) since ${TelemetryFormatters.formatShortTime(activeFloorScan.scannedAt)}"
                                } else {
                                    "${employee.employeeCode} • $deployedFloorName • Scan wall QR on arrival"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (activeFloorScan != null) Color(0xFF34D399) else IceMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPill(
                            label = if (activeFloorScan != null) "ON FLOOR" else "${floorZoneItems.size} ZONES",
                            containerColor = if (activeFloorScan != null) Color(0xFF064E3B) else ObsidianElevated,
                            contentColor = if (activeFloorScan != null) Color(0xFF34D399) else CobaltBright,
                            leadingDot = activeFloorScan != null
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                scannerInitialType = QrScanType.CHECK_IN
                                showScanner = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("employee_scan_qr_button")
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("QR Check-In")
                        }
                        OutlinedButton(
                            onClick = {
                                scannerInitialType = QrScanType.CHECK_OUT
                                showScanner = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("employee_scan_checkout_button")
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("QR Check-Out")
                        }
                    }
                }
            }
        }

        // Sub-Tab Switcher: Floor QR Deployment vs Floor Complaints
        item(key = "floor_subtab_switcher") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { selectedSubTab = 0 }
                        .testTag("staff_floor_qr_subtab"),
                    shape = RoundedCornerShape(12.dp),
                    color = if (selectedSubTab == 0) CobaltBright else ObsidianSurface,
                    border = BorderStroke(1.dp, if (selectedSubTab == 0) CobaltBright else ObsidianBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Floor QR (${floorZoneItems.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selectedSubTab == 0) IceText else IceMuted
                        )
                    }
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { selectedSubTab = 1 }
                        .testTag("staff_floor_complaints_subtab"),
                    shape = RoundedCornerShape(12.dp),
                    color = if (selectedSubTab == 1) CobaltBright else ObsidianSurface,
                    border = BorderStroke(1.dp, if (selectedSubTab == 1) CobaltBright else ObsidianBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (openComplaintCount > 0) "Complaints ($openComplaintCount)" else "Complaints",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selectedSubTab == 1) IceText else IceMuted
                        )
                    }
                }
            }
        }

        if (selectedSubTab == 0) {
            // Assigned Floors & Deployed Floor QR Zones
            item(key = "assigned_floors_header") {
                SectionHeader(
                    title = "My Floor Deployment Zones",
                    subtitle = "Visit each assigned floor area and scan its wall-mounted QR code"
                )
            }

            if (floorZoneItems.isEmpty()) {
                item(key = "empty_floors") {
                    EmptyLedgerCard(
                        icon = Icons.Outlined.LocationOn,
                        title = "No Floor Zones Assigned Yet",
                        description = "Your Admin or Supervisor has not assigned a floor QR zone to ${employee.employeeCode} yet. You can still scan a floor QR code above."
                    )
                }
            } else {
                items(floorZoneItems, key = { it.id }) { zoneItem ->
                    val latestZoneScan = myScans.firstOrNull {
                        it.zoneId == zoneItem.zoneId && it.dateKey == todayKey && it.isAuthorized
                    }
                    val checkedIn = latestZoneScan != null && latestZoneScan.checkOutAt == null
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (checkedIn) EmeraldLive.copy(alpha = 0.65f) else ObsidianBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("floor_zone_card_${zoneItem.qrCode}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${zoneItem.floorName} • ${zoneItem.wing}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CobaltBright
                                )
                                Text(
                                    text = zoneItem.areaName,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = IceText
                                )
                                Text(
                                    text = zoneItem.metaLine,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = IceMuted
                                )
                                if (latestZoneScan != null) {
                                    Text(
                                        text = if (latestZoneScan.checkOutAt != null) {
                                            "Visited ${TelemetryFormatters.formatShortTime(latestZoneScan.scannedAt)} – ${TelemetryFormatters.formatShortTime(latestZoneScan.checkOutAt)}"
                                        } else {
                                            "Checked in at ${TelemetryFormatters.formatShortTime(latestZoneScan.scannedAt)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF34D399)
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                StatusPill(
                                    label = if (checkedIn) "ON FLOOR" else if (latestZoneScan != null) "VISITED" else "PENDING",
                                    containerColor = if (checkedIn) Color(0xFF064E3B) else ObsidianElevated,
                                    contentColor = if (checkedIn) Color(0xFF34D399) else AmberShift,
                                    leadingDot = checkedIn
                                )
                                IconButton(
                                    onClick = {
                                        scannerInitialType = if (checkedIn) QrScanType.CHECK_OUT else QrScanType.CHECK_IN
                                        showScanner = true
                                    },
                                    modifier = Modifier.testTag("zone_scan_button_${zoneItem.qrCode}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.QrCodeScanner,
                                        contentDescription = "Scan QR for ${zoneItem.areaName}",
                                        tint = if (checkedIn) Color(0xFF34D399) else CobaltBright
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Personal QR Scan History
            item(key = "scan_history_header") {
                SectionHeader(
                    title = "My Floor QR Scan History",
                    subtitle = "Check-in & check-out deployment log"
                )
            }

            if (myScans.isEmpty()) {
                item(key = "empty_scan_history") {
                    EmptyLedgerCard(
                        icon = Icons.Outlined.History,
                        title = "No QR Scans Recorded Yet",
                        description = "Tap QR Check-In above and scan the wall-mounted floor deployment QR code when you arrive on your floor."
                    )
                }
            } else {
                items(myScans.take(15), key = { it.id }) { scan ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (scan.isAuthorized) ObsidianBorder else CrimsonAlert.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (scan.isAuthorized) Icons.Outlined.History else Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = if (scan.isAuthorized) CobaltBright else Color(0xFFF87171),
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "${scan.qrCode} • ${scan.floorName} • ${scan.areaName}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = IceText
                                    )
                                    Text(
                                        text = "In: ${TelemetryFormatters.formatDateTime(scan.scannedAt)}" +
                                            (scan.checkOutAt?.let { " • Out: ${TelemetryFormatters.formatShortTime(it)}" } ?: "") +
                                            (scan.verifiedBySupervisorCode?.let { " • Verified ($it)" } ?: ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IceMuted
                                    )
                                }
                            }
                            StatusPill(
                                label = if (scan.isAuthorized) scan.scanType else "UNASSIGNED",
                                containerColor = if (scan.isAuthorized) ObsidianElevated else Color(0xFF7F1D1D),
                                contentColor = if (scan.isAuthorized) Color(0xFF34D399) else Color(0xFFFCA5A5)
                            )
                        }
                    }
                }
            }
        } else {
            // Strict Floor-Isolated Complaint Queue
            item(key = "floor_complaints_section") {
                StaffFloorComplaintsSection(
                    staff = employee,
                    activeShift = activeShift,
                    authorizedComplaints = authorizedComplaints,
                    allHistory = complaintHistory,
                    highlightedComplaintId = highlightedComplaintId,
                    nowMillis = nowMillis,
                    onClaimWorkInProgress = onClaimWorkInProgress,
                    onCompleteWithPhoto = onCompleteWithPhoto,
                    onShowMessage = onShowMessage
                )
            }
        }

        item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showScanner) {
        QrScannerDialog(
            initialScanType = scannerInitialType,
            onDismiss = { showScanner = false },
            onQrScanned = { rawPayload, scanType ->
                showScanner = false
                onScanQr(rawPayload, scanType)
            }
        )
    }

    if (!hkState.warningDialogMessage.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = onDismissWarning,
            icon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = CrimsonAlert) },
            title = { Text("Unassigned Floor QR Warning") },
            text = { Text(hkState.warningDialogMessage) },
            confirmButton = {
                TextButton(onClick = onDismissWarning) {
                    Text("Understood")
                }
            }
        )
    }
}
