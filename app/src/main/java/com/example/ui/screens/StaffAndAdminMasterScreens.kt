package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.core.content.ContextCompat
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintHistoryEntity
import com.example.data.local.ComplaintStatus
import com.example.data.local.DynamicFloorEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.ShiftStatus
import com.example.device.PhotoStorageManager
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.OfficeCard
import com.example.ui.components.PhotoEvidenceThumbnail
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
import com.example.ui.theme.JetBrainsMonoFontFamily
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WarningAmber
import com.example.data.local.MovementAlertEntity
import com.example.data.local.MovementAlertStatus
import com.example.data.local.MovementDataAvailability
import com.example.data.local.UserRole
import com.example.ui.components.MetricTile
import com.example.ui.theme.TealTelemetry
import com.example.ui.viewmodel.MasterOpsUiState
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsUiState

/**
 * Strict Floor-Isolated Complaint Queue for Staff inside WorkLauncherScreen:
 * - Shows ONLY complaints for this staff member's authorized floor
 * - Displays 5-minute start SLA & 15-minute completion SLA timers
 * - Atomic WORK IN PROGRESS claim locking
 * - Mandatory live camera completion photo before marking Resolved
 * - Expandable immutable Complaint History timeline
 */
@Composable
fun StaffFloorComplaintsSection(
    staff: EmployeeEntity,
    activeShift: AttendanceSessionEntity?,
    authorizedComplaints: List<CleaningComplaintEntity>,
    allHistory: List<ComplaintHistoryEntity>,
    highlightedComplaintId: String?,
    nowMillis: Long,
    onClaimWorkInProgress: (complaintId: String) -> Unit,
    onCompleteWithPhoto: (complaintId: String, photoPath: String?, remarks: String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var completingComplaint by remember { mutableStateOf<CleaningComplaintEntity?>(null) }
    var completionPhotoPath by remember { mutableStateOf<String?>(null) }
    var completionRemarks by remember { mutableStateOf("") }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var expandedHistoryId by rememberSaveable { mutableStateOf<String?>(null) }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (saved && uri != null) {
            val stored = PhotoStorageManager.persistCompressedPhoto(context, uri, "after")
            if (stored != null) {
                completionPhotoPath = stored
                onShowMessage("Completion proof photograph captured.")
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val (uri, _) = PhotoStorageManager.createTempCameraCaptureUri(context, "after_clean")
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            onShowMessage("Camera permission is mandatory to submit completion photo proof.")
        }
    }

    fun launchMandatoryCamera() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            val (uri, _) = PhotoStorageManager.createTempCameraCaptureUri(context, "after_clean")
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val sortedComplaints = remember(authorizedComplaints, highlightedComplaintId) {
        if (highlightedComplaintId.isNullOrBlank()) authorizedComplaints
        else authorizedComplaints.sortedByDescending { it.id == highlightedComplaintId }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "Floor Complaints • ${activeShift?.assignedFloorName ?: staff.department}",
            subtitle = "Strict floor isolation active • Claim within 5m, resolve within 15m with camera photo"
        )

        if (sortedComplaints.isEmpty()) {
            EmptyLedgerCard(
                icon = Icons.Outlined.CheckCircle,
                title = "No Active Complaints on Your Floor",
                description = "Only complaints assigned to your floor appear here. You will be alerted with sound when a new issue is reported."
            )
        } else {
            sortedComplaints.forEach { complaint ->
                val isHighlighted = complaint.id == highlightedComplaintId
                val isStartOverdue = complaint.isStartOverdue(nowMillis)
                val isCompletionOverdue = complaint.isCompletionOverdue(nowMillis)
                val claimedByOther = complaint.startedAt != null &&
                    complaint.assignedEmployeeId != null &&
                    complaint.assignedEmployeeId != staff.id
                val claimedByMe = complaint.startedAt != null && complaint.assignedEmployeeId == staff.id
                val historyEntries = allHistory.filter { it.complaintId == complaint.id }

                OfficeCard(
                    borderColor = when {
                        isHighlighted -> CobaltPrimary
                        isStartOverdue || isCompletionOverdue -> CrimsonAlert.copy(alpha = 0.75f)
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${complaint.ticketCode} • ${complaint.category}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${complaint.floorName} • ${complaint.wing} • ${complaint.areaName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CobaltPrimary
                            )
                        }
                        StatusPill(
                            label = ComplaintStatus.displayLabel(complaint.status),
                            containerColor = when {
                                complaint.isClosed() -> EmeraldSoft
                                isStartOverdue || isCompletionOverdue -> CrimsonSoft
                                complaint.status == ComplaintStatus.IN_PROGRESS -> CobaltContainer
                                else -> AmberSoft
                            },
                            contentColor = when {
                                complaint.isClosed() -> EmeraldLive
                                isStartOverdue || isCompletionOverdue -> CrimsonAlert
                                complaint.status == ComplaintStatus.IN_PROGRESS -> CobaltPrimary
                                else -> AmberShift
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(complaint.description, style = MaterialTheme.typography.bodyMedium)

                    Spacer(modifier = Modifier.height(6.dp))
                    val slaLine = when {
                        complaint.isClosed() -> "Resolved at ${TelemetryFormatters.formatShortTime(complaint.completedAt ?: complaint.reportedAt)}"
                        complaint.startedAt == null -> {
                            val remainSec = ((complaint.startDeadlineAt - nowMillis) / 1000L)
                            if (remainSec >= 0) "Start SLA (5m): ${remainSec / 60}m ${remainSec % 60}s left"
                            else "START TIME OVERDUE by ${(-remainSec) / 60}m"
                        }
                        else -> {
                            val deadline = complaint.completionDeadlineAt ?: (complaint.startedAt + 15L * 60_000L)
                            val remainSec = ((deadline - nowMillis) / 1000L)
                            if (remainSec >= 0) "Completion SLA (15m): ${remainSec / 60}m ${remainSec % 60}s left"
                            else "COMPLETION TIME OVERDUE by ${(-remainSec) / 60}m"
                        }
                    }
                    Text(
                        text = slaLine,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (isStartOverdue || isCompletionOverdue) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!complaint.beforePhotoPath.isNullOrBlank() || !complaint.afterPhotoPath.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PhotoEvidenceThumbnail(photoPath = complaint.beforePhotoPath, label = "Before")
                            PhotoEvidenceThumbnail(photoPath = complaint.afterPhotoPath, label = "After")
                        }
                    }

                    if (!complaint.isClosed()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        when {
                            claimedByOther -> {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = AmberSoft,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Locked (WORK IN PROGRESS) by ${complaint.assignedEmployeeName ?: complaint.assignedEmployeeCode}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmberShift,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            complaint.startedAt == null -> {
                                Button(
                                    onClick = { onClaimWorkInProgress(complaint.id) },
                                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("claim_complaint_${complaint.ticketCode}")
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Start Work (WORK IN PROGRESS)")
                                }
                            }

                            claimedByMe -> {
                                Button(
                                    onClick = {
                                        completingComplaint = complaint
                                        completionPhotoPath = null
                                        completionRemarks = ""
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("complete_complaint_${complaint.ticketCode}")
                                ) {
                                    Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Capture Completion Photo & Resolve")
                                }
                            }
                        }
                    }

                    if (historyEntries.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                expandedHistoryId = if (expandedHistoryId == complaint.id) null else complaint.id
                            }
                        ) {
                            Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (expandedHistoryId == complaint.id) "Hide History" else "Complaint History (${historyEntries.size})")
                        }
                        if (expandedHistoryId == complaint.id) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                historyEntries.forEach { h ->
                                    Text(
                                        text = "${TelemetryFormatters.formatShortTime(h.createdAt)} • ${h.eventType} (${h.actorCode}): ${h.details}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    completingComplaint?.let { ticket ->
        AlertDialog(
            onDismissRequest = { completingComplaint = null },
            title = { Text("Complete ${ticket.ticketCode} (Photo Mandatory)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Capture a live after-cleaning camera photo before closing this complaint.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = { launchMandatoryCamera() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("capture_mandatory_after_photo_button")
                    ) {
                        Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (completionPhotoPath == null) "Take Completion Photo (Required)" else "Retake Completion Photo")
                    }
                    if (!completionPhotoPath.isNullOrBlank()) {
                        PhotoEvidenceThumbnail(photoPath = completionPhotoPath, label = "Completion Proof")
                    }
                    OutlinedTextField(
                        value = completionRemarks,
                        onValueChange = { completionRemarks = it },
                        label = { Text("Completion Remarks") },
                        placeholder = { Text("e.g., Restroom sanitized and dried") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCompleteWithPhoto(ticket.id, completionPhotoPath, completionRemarks)
                        completingComplaint = null
                    },
                    enabled = !completionPhotoPath.isNullOrBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive)
                ) {
                    Text("Submit Resolution")
                }
            },
            dismissButton = {
                TextButton(onClick = { completingComplaint = null }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Admin Master Operations Sub-Tab inside AdminHousekeepingTab:
 * 1. Dynamic Floors, Areas, Specific Locations & Complaint Categories
 * 2. 9-Hour Shift Lock Emergency Unlock & Permanent Audit History
 * 3. Staff Movement Monitoring Settings (Enable/Disable, Threshold, Hours, Exclusions)
 */
@Composable
fun AdminMasterConfigSubTab(
    admin: EmployeeEntity,
    officeState: OfficeOsUiState,
    masterState: MasterOpsUiState,
    onAddFloor: (String) -> Unit,
    onToggleFloor: (DynamicFloorEntity, Boolean) -> Unit,
    onAddArea: (floorId: String, areaName: String) -> Unit,
    onAddLocation: (floorId: String, areaId: String, locationName: String) -> Unit,
    onAddCategory: (String) -> Unit,
    onEmergencyUnlockShift: (employeeId: String, reason: String) -> Unit,
    onUpdateMovementSettings: (
        isEnabled: Boolean,
        thresholdMinutes: Int,
        toleranceMeters: Float,
        startHour: Int,
        endHour: Int,
        disabledFloorsCsv: String,
        disabledStaffCodesCsv: String
    ) -> Unit,
    companyRequests: List<com.example.data.remote.SyncedStaffRequestRecord> = emptyList(),
    onDecideOperationalRequest: (String, String, String) -> Unit = { _, _, _ -> }
) {
    var newFloorName by rememberSaveable { mutableStateOf("") }
    var selectedFloorId by rememberSaveable(masterState.floors) {
        mutableStateOf(masterState.floors.firstOrNull()?.id.orEmpty())
    }
    var newAreaName by rememberSaveable { mutableStateOf("") }
    val areasOnSelected = remember(masterState.areas, selectedFloorId) {
        masterState.areas.filter { it.floorId == selectedFloorId }
    }
    var selectedAreaId by rememberSaveable(areasOnSelected) {
        mutableStateOf(areasOnSelected.firstOrNull()?.id.orEmpty())
    }
    var newLocationName by rememberSaveable { mutableStateOf("") }
    var newCategoryName by rememberSaveable { mutableStateOf("") }

    // Emergency Unlock state
    val activeShifts = remember(officeState.allAttendance) {
        officeState.allAttendance.filter { it.status != ShiftStatus.COMPLETED }
    }
    var unlockReason by rememberSaveable { mutableStateOf("") }
    var selectedUnlockShift by remember { mutableStateOf<AttendanceSessionEntity?>(null) }

    // Movement settings draft
    val settings = masterState.movementSettings
    var moveEnabled by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.isEnabled) }
    var thresholdDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.inactivityThresholdMinutes.toString()) }
    var toleranceDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.locationToleranceMeters.toInt().toString()) }
    var startHourDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.monitoringStartHour.toString()) }
    var endHourDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.monitoringEndHour.toString()) }
    var disabledFloorsDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.disabledFloorsCsv) }
    var disabledStaffDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.disabledStaffCodesCsv) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Dynamic Floors, Areas & Locations
        item {
            OfficeCard {
                Text("Dynamic Floors, Areas & Locations", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Floors added here immediately appear in Supervisor Report & Floor Staff Details.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newFloorName,
                        onValueChange = { newFloorName = it },
                        label = { Text("New Floor (e.g. 8th Floor)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onAddFloor(newFloorName)
                            newFloorName = ""
                        },
                        enabled = newFloorName.isNotBlank(),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add Floor")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    masterState.floors.forEach { fl ->
                        FilterChip(
                            selected = selectedFloorId == fl.id,
                            onClick = { selectedFloorId = fl.id },
                            label = { Text(if (fl.isActive) fl.name else "${fl.name} (Off)") }
                        )
                    }
                }

                masterState.floors.firstOrNull { it.id == selectedFloorId }?.let { selFloor ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${selFloor.name} Active", style = MaterialTheme.typography.labelMedium)
                        Switch(
                            checked = selFloor.isActive,
                            onCheckedChange = { onToggleFloor(selFloor, it) }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newAreaName,
                            onValueChange = { newAreaName = it },
                            label = { Text("Add Area on ${selFloor.name}") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                onAddArea(selFloor.id, newAreaName)
                                newAreaName = ""
                            },
                            enabled = newAreaName.isNotBlank(),
                            modifier = Modifier.height(52.dp)
                        ) {
                            Text("Add")
                        }
                    }

                    if (areasOnSelected.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            areasOnSelected.forEach { a ->
                                FilterChip(
                                    selected = selectedAreaId == a.id,
                                    onClick = { selectedAreaId = a.id },
                                    label = { Text(a.name) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newLocationName,
                                onValueChange = { newLocationName = it },
                                label = { Text("Add Specific Location") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (selectedAreaId.isNotBlank()) {
                                        onAddLocation(selFloor.id, selectedAreaId, newLocationName)
                                        newLocationName = ""
                                    }
                                },
                                enabled = newLocationName.isNotBlank() && selectedAreaId.isNotBlank(),
                                modifier = Modifier.height(52.dp)
                            ) {
                                Text("Add")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newCategoryName,
                        onValueChange = { newCategoryName = it },
                        label = { Text("Add Complaint Category") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onAddCategory(newCategoryName)
                            newCategoryName = ""
                        },
                        enabled = newCategoryName.isNotBlank(),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Text("Add")
                    }
                }
            }
        }

        // 1.5 Live Synchronized Early Logout & Staff Operational Requests
        item {
            com.example.ui.components.ApproverStaffRequestsCard(
                requests = companyRequests,
                onDecideRequest = onDecideOperationalRequest
            )
        }

        // 2. 9-Hour Shift Emergency Unlock
        item {
            OfficeCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.LockOpen, contentDescription = null, tint = CrimsonAlert)
                    Text("Emergency Shift Logout Unlock", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "Normal staff cannot log out of their shift before 9 hours. Admin unlock is audited permanently.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))

                if (activeShifts.isEmpty()) {
                    Text("No active staff shifts currently running.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        activeShifts.forEach { shift ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${shift.employeeCode} • ${shift.employeeName}", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "${shift.assignedFloorName} • In ${TelemetryFormatters.formatShortTime(shift.clockInAt)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (shift.emergencyUnlocked) {
                                        StatusPill("UNLOCKED", EmeraldSoft, EmeraldLive)
                                    } else {
                                        OutlinedButton(
                                            onClick = {
                                                selectedUnlockShift = shift
                                                unlockReason = ""
                                            },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("Unlock", color = CrimsonAlert)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (masterState.emergencyUnlocks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Emergency Unlock Audit History", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    masterState.emergencyUnlocks.take(5).forEach { rec ->
                        Text(
                            text = "${TelemetryFormatters.formatDateTime(rec.unlockedAt)} • ${rec.employeeCode} unlocked by ${rec.adminCode} — ${rec.reason}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. Movement Monitoring Settings
        item {
            OfficeCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, tint = CobaltPrimary)
                    Text("Staff Movement Monitoring Settings", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable 15-Min Inactivity Monitoring", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = moveEnabled, onCheckedChange = { moveEnabled = it })
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = thresholdDraft,
                        onValueChange = { thresholdDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Threshold (min)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = startHourDraft,
                        onValueChange = { startHourDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Start Hr") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endHourDraft,
                        onValueChange = { endHourDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text("End Hr") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = toleranceDraft,
                    onValueChange = { toleranceDraft = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Location Tolerance (meters)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = disabledFloorsDraft,
                    onValueChange = { disabledFloorsDraft = it },
                    label = { Text("Excluded Floors (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = disabledStaffDraft,
                    onValueChange = { disabledStaffDraft = it },
                    label = { Text("Excluded Staff IDs (comma-separated)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        onUpdateMovementSettings(
                            moveEnabled,
                            thresholdDraft.toIntOrNull() ?: 15,
                            (toleranceDraft.toFloatOrNull() ?: settings.locationToleranceMeters),
                            startHourDraft.toIntOrNull() ?: 0,
                            endHourDraft.toIntOrNull() ?: 23,
                            disabledFloorsDraft,
                            disabledStaffDraft
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Save Movement Policy (${admin.employeeCode})")
                }
            }
        }
    }

    selectedUnlockShift?.let { shift ->
        AlertDialog(
            onDismissRequest = { selectedUnlockShift = null },
            title = { Text("Confirm Emergency Unlock • ${shift.employeeCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter mandatory emergency reason to allow ${shift.employeeName} to perform early Shift Logout before 9 hours.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = unlockReason,
                        onValueChange = { unlockReason = it },
                        label = { Text("Emergency Reason (Required)") },
                        placeholder = { Text("e.g., Medical family emergency approved by HR") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEmergencyUnlockShift(shift.employeeId, unlockReason)
                        selectedUnlockShift = null
                    },
                    enabled = unlockReason.trim().length >= 4,
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert)
                ) {
                    Text("Authorize Unlock")
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedUnlockShift = null }) { Text("Cancel") }
            }
        )
    }
}

/**
 * Dedicated Admin MOVEMENT MONITORING DASHBOARD & SETTINGS sub-tab:
 * - All 7 Movement Dashboard KPIs (Active Monitoring Staff, Total Alerts, Acknowledged, Unresolved,
 *   Movement Resumed, Monitoring Unavailable, Escalated)
 * - Complete Movement Monitoring Settings with interactive per-floor & per-staff Enable/Disable toggles
 * - Filterable Movement Alert & Audit History with Ack / Mark Checked / Escalate actions
 */
@Composable
fun AdminMovementMonitoringSubTab(
    admin: EmployeeEntity,
    officeState: OfficeOsUiState,
    masterState: MasterOpsUiState,
    masterOpsViewModel: MasterOpsViewModel
) {
    val settings = masterState.movementSettings
    val summary = remember(
        officeState.allEmployees,
        officeState.allAttendance,
        masterState.movementAlerts,
        settings
    ) {
        masterOpsViewModel.repository.computeMovementDashboardSummary(
            employees = officeState.allEmployees,
            attendanceSessions = officeState.allAttendance,
            movementAlerts = masterState.movementAlerts,
            settings = settings
        )
    }

    var moveEnabled by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.isEnabled) }
    var thresholdDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.inactivityThresholdMinutes.toString()) }
    var toleranceDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.locationToleranceMeters.toInt().toString()) }
    var startHourDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.monitoringStartHour.toString()) }
    var endHourDraft by rememberSaveable(settings.updatedAt) { mutableStateOf(settings.monitoringEndHour.toString()) }
    var disabledFloorsSet by remember(settings.updatedAt) {
        mutableStateOf(
            settings.disabledFloorsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
        )
    }
    var disabledStaffSet by remember(settings.updatedAt) {
        mutableStateOf(
            settings.disabledStaffCodesCsv.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }.toSet()
        )
    }

    var alertSearch by rememberSaveable { mutableStateOf("") }
    var alertFloorFilter by rememberSaveable { mutableStateOf("ALL") }
    var alertStatusFilter by rememberSaveable { mutableStateOf("ALL") }
    var actionTarget by remember { mutableStateOf<Pair<MovementAlertEntity, String>?>(null) }
    var remarksDraft by remember { mutableStateOf("") }

    val activeFloors = remember(masterState.floors) { masterState.floors.filter { it.isActive } }
    val activeStaff = remember(officeState.allEmployees) {
        officeState.allEmployees.filter { it.role == UserRole.EMPLOYEE && it.isActive }
            .sortedBy { it.employeeCode }
    }

    val filteredAlerts = remember(masterState.movementAlerts, alertSearch, alertFloorFilter, alertStatusFilter) {
        masterState.movementAlerts.filter { a ->
            val floorMatch = alertFloorFilter == "ALL" || a.floorName.equals(alertFloorFilter, ignoreCase = true)
            val statusMatch = alertStatusFilter == "ALL" || a.status == alertStatusFilter
            val searchMatch = alertSearch.isBlank() ||
                a.employeeName.contains(alertSearch, true) ||
                a.employeeCode.contains(alertSearch, true) ||
                a.areaName.contains(alertSearch, true) ||
                a.alertCode.contains(alertSearch, true)
            floorMatch && statusMatch && searchMatch
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("admin_movement_monitoring_tab"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "MOVEMENT MONITORING DASHBOARD",
                subtitle = "Shift-only inactivity alerts for supervisor verification • Never auto-ends shifts"
            )
        }

        // All 7 Movement Dashboard KPIs
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        title = "Active Monitored",
                        value = summary.activeMonitoringStaff.toString(),
                        subtitle = "Staff on active shift",
                        icon = Icons.Outlined.DirectionsWalk,
                        accentColor = EmeraldLive,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        title = "Unresolved",
                        value = summary.unresolvedAlerts.toString(),
                        subtitle = "Pending verification",
                        icon = Icons.Outlined.NotificationsActive,
                        accentColor = if (summary.unresolvedAlerts > 0) CrimsonAlert else EmeraldLive,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        title = "Total Alerts",
                        value = summary.totalAlerts.toString(),
                        subtitle = "All logged incidents",
                        icon = Icons.Outlined.History,
                        accentColor = CobaltPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        title = "Acknowledged",
                        value = summary.acknowledgedAlerts.toString(),
                        subtitle = "Supervisor reviewing",
                        icon = Icons.Outlined.CheckCircle,
                        accentColor = AmberShift,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricTile(
                        title = "Resumed",
                        value = summary.movementResumedAlerts.toString(),
                        subtitle = "Movement resumed",
                        icon = Icons.Outlined.Verified,
                        accentColor = TealTelemetry,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        title = "Unavailable",
                        value = summary.monitoringUnavailableCount.toString(),
                        subtitle = "Sensor / Battery limit",
                        icon = Icons.Outlined.PersonOff,
                        accentColor = AmberShift,
                        modifier = Modifier.weight(1f)
                    )
                }
                MetricTile(
                    title = "Escalated Alerts",
                    value = summary.escalatedAlerts.toString(),
                    subtitle = "Escalated by Supervisor for Admin review",
                    icon = Icons.Outlined.WarningAmber,
                    accentColor = if (summary.escalatedAlerts > 0) CrimsonAlert else CobaltPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Complete MOVEMENT MONITORING SETTINGS Card
        item {
            OfficeCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, tint = CobaltPrimary)
                    Text("MOVEMENT MONITORING SETTINGS", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = "Operates only during active shift & working hours. Recipients: Assigned Supervisors & Admin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable Staff Movement Monitoring", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = moveEnabled,
                        onCheckedChange = { moveEnabled = it },
                        modifier = Modifier.testTag("movement_settings_enable_switch")
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = thresholdDraft,
                        onValueChange = { thresholdDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Threshold (min)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = toleranceDraft,
                        onValueChange = { toleranceDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Tolerance (m)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startHourDraft,
                        onValueChange = { startHourDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Start Hour (0-23)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endHourDraft,
                        onValueChange = { endHourDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text("End Hour (0-23)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Floor Monitoring Toggle (Selected = Monitored, Tap to Pause Floor)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeFloors.forEach { fl ->
                        val isExcluded = disabledFloorsSet.any { it.equals(fl.name, ignoreCase = true) }
                        FilterChip(
                            selected = !isExcluded,
                            onClick = {
                                disabledFloorsSet = if (isExcluded) {
                                    disabledFloorsSet.filterNot { it.equals(fl.name, ignoreCase = true) }.toSet()
                                } else {
                                    disabledFloorsSet + fl.name
                                }
                            },
                            label = { Text(if (isExcluded) "${fl.name} (Off)" else fl.name) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Staff Monitoring Toggle (Selected = Monitored, Tap to Exclude Staff)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeStaff.forEach { emp ->
                        val codeUpper = emp.employeeCode.uppercase()
                        val isExcluded = codeUpper in disabledStaffSet
                        FilterChip(
                            selected = !isExcluded,
                            onClick = {
                                disabledStaffSet = if (isExcluded) {
                                    disabledStaffSet - codeUpper
                                } else {
                                    disabledStaffSet + codeUpper
                                }
                            },
                            label = { Text(if (isExcluded) "${emp.employeeCode} (Off)" else emp.employeeCode) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        masterOpsViewModel.updateMovementSettings(
                            admin = admin,
                            isEnabled = moveEnabled,
                            thresholdMinutes = thresholdDraft.toIntOrNull() ?: 15,
                            toleranceMeters = toleranceDraft.toFloatOrNull() ?: settings.locationToleranceMeters,
                            startHour = startHourDraft.toIntOrNull() ?: 0,
                            endHour = endHourDraft.toIntOrNull() ?: 23,
                            disabledFloorsCsv = disabledFloorsSet.sorted().joinToString(","),
                            disabledStaffCodesCsv = disabledStaffSet.sorted().joinToString(",")
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_save_movement_settings_button")
                ) {
                    Text("Save Movement Monitoring Settings")
                }
            }
        }

        // Filterable Movement Alert History
        item {
            SectionHeader(
                title = "Movement Alert History (${filteredAlerts.size})",
                subtitle = "Filter by Floor, Status, Staff ID, Area, or Alert ID"
            )
        }

        item {
            OfficeCard {
                OutlinedTextField(
                    value = alertSearch,
                    onValueChange = { alertSearch = it },
                    label = { Text("Search Staff Name / ID / Area / Alert ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = alertFloorFilter == "ALL",
                        onClick = { alertFloorFilter = "ALL" },
                        label = { Text("All Floors") }
                    )
                    activeFloors.forEach { fl ->
                        FilterChip(
                            selected = alertFloorFilter.equals(fl.name, ignoreCase = true),
                            onClick = { alertFloorFilter = fl.name },
                            label = { Text(fl.name) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "ALL" to "All Statuses",
                        MovementAlertStatus.MOVEMENT_ALERT to "Pending Verification",
                        MovementAlertStatus.ACKNOWLEDGED to "Acknowledged",
                        MovementAlertStatus.CHECKED to "Checked",
                        MovementAlertStatus.MOVEMENT_RESUMED to "Resumed",
                        MovementAlertStatus.ESCALATED to "Escalated",
                        MovementAlertStatus.MONITORING_UNAVAILABLE to "Unavailable"
                    ).forEach { (code, label) ->
                        FilterChip(
                            selected = alertStatusFilter == code,
                            onClick = { alertStatusFilter = code },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        if (filteredAlerts.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.CheckCircle,
                    title = "No Movement Alerts Matching Filters",
                    description = "All monitored staff are moving normally or no alerts match the selected filter."
                )
            }
        } else {
            items(filteredAlerts, key = { it.id }) { alert ->
                val isCritical = alert.status == MovementAlertStatus.MOVEMENT_ALERT ||
                    alert.status == MovementAlertStatus.ESCALATED
                OfficeCard(
                    borderColor = if (isCritical) CrimsonAlert.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${alert.employeeName} (${alert.employeeCode})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${alert.floorName} • ${alert.areaName} • ${alert.alertCode}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CobaltPrimary
                            )
                        }
                        StatusPill(
                            label = MovementAlertStatus.displayLabel(alert.status),
                            containerColor = when (alert.status) {
                                MovementAlertStatus.MOVEMENT_ALERT, MovementAlertStatus.ESCALATED -> CrimsonSoft
                                MovementAlertStatus.CHECKED, MovementAlertStatus.MOVEMENT_RESUMED -> EmeraldSoft
                                else -> AmberSoft
                            },
                            contentColor = when (alert.status) {
                                MovementAlertStatus.MOVEMENT_ALERT, MovementAlertStatus.ESCALATED -> CrimsonAlert
                                MovementAlertStatus.CHECKED, MovementAlertStatus.MOVEMENT_RESUMED -> EmeraldLive
                                else -> AmberShift
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "No movement: ${alert.inactivityMinutes} min • Last movement: ${TelemetryFormatters.formatShortTime(alert.lastMovementAt)} • Created: ${TelemetryFormatters.formatDateTime(alert.alertCreatedAt)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "Data availability: ${alert.dataAvailability}" +
                            (alert.acknowledgedByCode?.let { " • Reviewed by: $it" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (alert.remarks.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Remarks: ${alert.remarks}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CobaltPrimary
                        )
                    }
                    if (alert.status != MovementAlertStatus.CHECKED && alert.status != MovementAlertStatus.MOVEMENT_RESUMED) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    remarksDraft = ""
                                    actionTarget = alert to MovementAlertStatus.ACKNOWLEDGED
                                },
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Ack")
                            }
                            Button(
                                onClick = {
                                    remarksDraft = ""
                                    actionTarget = alert to MovementAlertStatus.CHECKED
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Checked")
                            }
                            OutlinedButton(
                                onClick = {
                                    remarksDraft = ""
                                    actionTarget = alert to MovementAlertStatus.ESCALATED
                                },
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Escalate", color = CrimsonAlert)
                            }
                        }
                    }
                }
            }
        }
    }

    actionTarget?.let { (alert, nextStatus) ->
        AlertDialog(
            onDismissRequest = { actionTarget = null },
            title = { Text("${MovementAlertStatus.displayLabel(nextStatus)} • ${alert.employeeCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Record verification remarks for ${alert.employeeName} (${alert.floorName} • ${alert.areaName}). Staff shifts are never automatically terminated.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = remarksDraft,
                        onValueChange = { remarksDraft = it },
                        label = { Text("Verification Remarks") },
                        placeholder = { Text("e.g., Confirmed with floor supervisor") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        masterOpsViewModel.actOnMovementAlert(
                            actor = admin,
                            alertId = alert.id,
                            newStatus = nextStatus,
                            remarks = remarksDraft
                        )
                        actionTarget = null
                    }
                ) {
                    Text("Confirm")
                }
            },
            dismissButton = {
                TextButton(onClick = { actionTarget = null }) { Text("Cancel") }
            }
        )
    }
}

