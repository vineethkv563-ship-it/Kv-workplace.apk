package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintStatus
import com.example.data.local.EmployeeEntity
import com.example.data.local.QrScanType
import com.example.device.PhotoStorageManager
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.PhotoEvidenceThumbnail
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

/**
 * Housekeeping Staff Floor Assignment, QR Check-In/Out & Cleaning Complaint Workflow screen
 * embedded directly inside the locked KV Workplace Launcher.
 */
@Composable
fun EmployeeHousekeepingTab(
    employee: EmployeeEntity,
    hkState: HousekeepingUiState,
    nowMillis: Long,
    onScanQr: (rawPayload: String, scanType: String) -> Unit,
    onUpdateComplaintStatus: (complaintId: String, nextStatus: String, afterPhotoPath: String?) -> Unit,
    onDismissWarning: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    val myAssignments = remember(hkState.assignments, employee.id, employee.employeeCode) {
        hkState.assignments.filter {
            it.isActive && (it.employeeId == employee.id || it.employeeCode.equals(employee.employeeCode, ignoreCase = true))
        }
    }
    val myScans = remember(hkState.qrScans, employee.id, employee.employeeCode) {
        hkState.qrScans.filter {
            it.employeeId == employee.id || it.employeeCode.equals(employee.employeeCode, ignoreCase = true)
        }
    }
    val myComplaints = remember(hkState.complaints, employee.id, employee.employeeCode) {
        hkState.complaints.filter {
            it.assignedEmployeeId == employee.id || it.assignedEmployeeCode.equals(employee.employeeCode, ignoreCase = true)
        }.sortedByDescending { it.status != ComplaintStatus.VERIFIED }
    }

    var showScanner by remember { mutableStateOf(false) }
    var scannerInitialType by remember { mutableStateOf(QrScanType.CHECK_IN) }

    // Track locally attached after-cleaning photo per complaint before submission
    val afterPhotos = remember { mutableStateMapOf<String, String>() }
    var activePhotoComplaintId by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val takeAfterPictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val uri = pendingCameraUri
        val targetId = activePhotoComplaintId
        pendingCameraUri = null
        activePhotoComplaintId = null
        if (saved && uri != null && targetId != null) {
            val stored = PhotoStorageManager.persistCompressedPhoto(context, uri, "after")
            if (stored != null) {
                afterPhotos[targetId] = stored
                onShowMessage("After-cleaning photo attached. Ready to submit for verification.")
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val targetId = activePhotoComplaintId
        if (granted && targetId != null) {
            val (uri, _) = PhotoStorageManager.createTempCameraCaptureUri(context, "after_clean")
            pendingCameraUri = uri
            takeAfterPictureLauncher.launch(uri)
        } else {
            activePhotoComplaintId = null
            onShowMessage("Camera permission denied. Use Pick Photo from gallery instead.")
        }
    }

    val afterPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val targetId = activePhotoComplaintId
        activePhotoComplaintId = null
        if (uri != null && targetId != null) {
            val stored = PhotoStorageManager.persistCompressedPhoto(context, uri, "after")
            if (stored != null) {
                afterPhotos[targetId] = stored
                onShowMessage("After-cleaning photo attached.")
            }
        }
    }

    fun captureAfterPhoto(complaintId: String) {
        activePhotoComplaintId = complaintId
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            val (uri, _) = PhotoStorageManager.createTempCameraCaptureUri(context, "after_clean")
            pendingCameraUri = uri
            takeAfterPictureLauncher.launch(uri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun pickAfterPhoto(complaintId: String) {
        activePhotoComplaintId = complaintId
        afterPhotoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header + Primary Scan Floor QR Button
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Floor Assignments & QR Check-In",
                                style = MaterialTheme.typography.titleMedium,
                                color = IceText
                            )
                            Text(
                                text = "${employee.employeeCode} • ${employee.fullName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = IceMuted
                            )
                        }
                        StatusPill(
                            label = "${myAssignments.size} ZONES",
                            containerColor = ObsidianElevated,
                            contentColor = CobaltBright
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

        // Assigned Floors & Areas
        item {
            SectionHeader(
                title = "My Assigned Floors & Areas",
                subtitle = "Visit each assigned zone and scan its wall-mounted QR code"
            )
        }

        if (myAssignments.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.LocationOn,
                    title = "No Floors Assigned Yet",
                    description = "Your Admin or Supervisor has not assigned a floor zone to ${employee.employeeCode} yet."
                )
            }
        } else {
            items(myAssignments, key = { it.id }) { assignment ->
                val latestZoneScan = myScans.firstOrNull {
                    it.zoneId == assignment.zoneId && it.dateKey == todayKey && it.isAuthorized
                }
                val checkedIn = latestZoneScan != null && latestZoneScan.checkOutAt == null
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, if (checkedIn) EmeraldLive.copy(alpha = 0.6f) else ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${assignment.floorName} • ${assignment.wing}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CobaltBright
                            )
                            Text(
                                text = assignment.areaName,
                                style = MaterialTheme.typography.titleMedium,
                                color = IceText
                            )
                            Text(
                                text = "${assignment.qrCode} • ${assignment.scheduleType} • ${assignment.shiftName}",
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
                        StatusPill(
                            label = if (checkedIn) "ON FLOOR" else if (latestZoneScan != null) "VISITED" else "PENDING",
                            containerColor = if (checkedIn) Color(0xFF064E3B) else ObsidianElevated,
                            contentColor = if (checkedIn) Color(0xFF34D399) else AmberShift,
                            leadingDot = checkedIn
                        )
                    }
                }
            }
        }

        // Assigned Cleaning Complaints
        item {
            SectionHeader(
                title = "Assigned Cleaning Complaints",
                subtitle = "Update status & upload an after-cleaning photograph for supervisor verification"
            )
        }

        if (myComplaints.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.CleaningServices,
                    title = "All Clear — No Cleaning Tickets",
                    description = "Supervisor complaints reported for your assigned floors will appear here automatically."
                )
            }
        } else {
            items(myComplaints, key = { it.id }) { ticket ->
                StaffComplaintCard(
                    ticket = ticket,
                    attachedAfterPhoto = afterPhotos[ticket.id] ?: ticket.afterPhotoPath,
                    nowMillis = nowMillis,
                    onAccept = { onUpdateComplaintStatus(ticket.id, ComplaintStatus.ACCEPTED, null) },
                    onStartCleaning = { onUpdateComplaintStatus(ticket.id, ComplaintStatus.IN_PROGRESS, null) },
                    onCaptureAfterPhoto = { captureAfterPhoto(ticket.id) },
                    onPickAfterPhoto = { pickAfterPhoto(ticket.id) },
                    onSubmitVerification = { photoPath ->
                        onUpdateComplaintStatus(ticket.id, ComplaintStatus.VERIFICATION_PENDING, photoPath)
                    }
                )
            }
        }

        // Personal QR Scan History
        if (myScans.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "My Recent QR Scan History",
                    subtitle = "Check-in & check-out floor presence log"
                )
            }
            items(myScans.take(10), key = { it.id }) { scan ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, if (scan.isAuthorized) ObsidianBorder else CrimsonAlert.copy(alpha = 0.6f)),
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

        item { Spacer(modifier = Modifier.height(16.dp)) }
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

@Composable
private fun StaffComplaintCard(
    ticket: CleaningComplaintEntity,
    attachedAfterPhoto: String?,
    nowMillis: Long,
    onAccept: () -> Unit,
    onStartCleaning: () -> Unit,
    onCaptureAfterPhoto: () -> Unit,
    onPickAfterPhoto: () -> Unit,
    onSubmitVerification: (String?) -> Unit
) {
    val overdue = ticket.isOverdue(nowMillis)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, if (overdue || ticket.status == ComplaintStatus.REJECTED) CrimsonAlert.copy(alpha = 0.7f) else ObsidianBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${ticket.ticketCode} • ${ticket.category}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = IceText,
                    modifier = Modifier.weight(1f)
                )
                PriorityBadge(priority = ticket.priority)
            }

            Text(
                text = "${ticket.floorName} • ${ticket.wing} • ${ticket.areaName} (${ticket.qrCode})",
                style = MaterialTheme.typography.labelMedium,
                color = CobaltBright
            )
            Text(
                text = ticket.description,
                style = MaterialTheme.typography.bodyMedium,
                color = IceText
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ComplaintStatusBadge(status = ticket.status)
                if (overdue) {
                    StatusPill("OVERDUE", Color(0xFF7F1D1D), Color(0xFFFCA5A5))
                }
            }

            Text(
                text = "Reported by ${ticket.reportedByName} at ${TelemetryFormatters.formatShortTime(ticket.reportedAt)} • Due by ${TelemetryFormatters.formatShortTime(ticket.dueAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = IceMuted
            )

            if (ticket.status == ComplaintStatus.REJECTED && ticket.rejectionRemarks.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF7F1D1D),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Supervisor Rejected — Re-clean Required: ${ticket.rejectionRemarks}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFEE2E2),
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (!ticket.beforePhotoPath.isNullOrBlank() || !attachedAfterPhoto.isNullOrBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PhotoEvidenceThumbnail(photoPath = ticket.beforePhotoPath, label = "Complaint Photo")
                    PhotoEvidenceThumbnail(photoPath = attachedAfterPhoto, label = "After Photo")
                }
            }

            when (ticket.status) {
                ComplaintStatus.PENDING, ComplaintStatus.REJECTED -> {
                    Button(
                        onClick = onAccept,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltBright),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("staff_accept_${ticket.ticketCode}")
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (ticket.status == ComplaintStatus.REJECTED) "Accept Re-clean" else "Accept Cleaning Task")
                    }
                }

                ComplaintStatus.ACCEPTED -> {
                    Button(
                        onClick = onStartCleaning,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AmberShift),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("staff_start_${ticket.ticketCode}")
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Cleaning In Progress")
                    }
                }

                ComplaintStatus.IN_PROGRESS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCaptureAfterPhoto,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("After Photo")
                        }
                        OutlinedButton(
                            onClick = onPickAfterPhoto,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Gallery")
                        }
                    }
                    Button(
                        onClick = { onSubmitVerification(attachedAfterPhoto) },
                        enabled = !attachedAfterPhoto.isNullOrBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("staff_submit_verify_${ticket.ticketCode}")
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (attachedAfterPhoto.isNullOrBlank()) "Upload After Photo to Complete"
                            else "Submit Completed for Verification"
                        )
                    }
                }
            }
        }
    }
}
