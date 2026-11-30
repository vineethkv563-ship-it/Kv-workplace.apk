package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.WarningAmber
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.AppNotificationEntity
import com.example.data.local.ComplaintPriority
import com.example.data.local.EmployeeEntity
import com.example.data.local.MovementAlertEntity
import com.example.data.local.MovementAlertStatus
import com.example.data.repository.FloorStaffGroup
import com.example.device.PhotoStorageManager
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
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
import com.example.ui.viewmodel.MasterOpsUiState

/**
 * Two-step Phone + 6-digit OTP Application Logout dialog.
 * Strictly preserves any active shift in the backend / Room ledger.
 */
@Composable
fun TwoStepAppLogoutDialog(
    user: EmployeeEntity,
    otpStatusMessage: String?,
    isBusy: Boolean,
    onRequestOtp: (phoneNumber: String) -> Unit,
    onVerifyAndLogout: (phoneNumber: String, otpCode: String) -> Unit,
    onDismiss: () -> Unit
) {
    var phone by rememberSaveable(user.id) {
        mutableStateOf(user.contactNumber.filter { it.isDigit() }.takeLast(10))
    }
    var otpCode by rememberSaveable { mutableStateOf("") }
    var otpRequested by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Two-Step App Logout (OTP)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "App logout is separate from Shift Logout. If your shift is currently active, it will remain preserved and running.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Registered Mobile Number") },
                    leadingIcon = { Icon(Icons.Outlined.Call, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_logout_phone_input")
                )
                OutlinedButton(
                    onClick = {
                        onRequestOtp(phone)
                        otpRequested = true
                    },
                    enabled = !isBusy && phone.filter { it.isDigit() }.length >= 10,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("app_logout_send_otp_button")
                ) {
                    Text(if (otpRequested) "Resend Logout OTP" else "Send 6-Digit Logout OTP")
                }

                if (!otpStatusMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CobaltContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = otpStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = CobaltPrimary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (otpRequested) {
                    OutlinedTextField(
                        value = otpCode,
                        onValueChange = { if (it.length <= 6) otpCode = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Enter 6-Digit Logout OTP") },
                        leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_logout_otp_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onVerifyAndLogout(phone, otpCode) },
                enabled = otpRequested && otpCode.length == 6 && !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                modifier = Modifier.testTag("app_logout_confirm_button")
            ) {
                Text("Verify & Logout App")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * 4-Step Dynamic Complaint Reporting Wizard for Supervisors:
 * Step 1: Select Dynamic Floor -> Step 2: Select Dynamic Area -> Step 3: Select Specific Location
 * -> Step 4: Category, Priority, Description, Optional Before Photo & Submit.
 */
@Composable
fun SupervisorFourStepComplaintWizard(
    supervisor: EmployeeEntity,
    masterState: MasterOpsUiState,
    nowMillis: Long,
    onSubmitComplaint: (
        floorName: String,
        areaName: String,
        specificLocation: String,
        category: String,
        priority: String,
        description: String,
        beforePhotoPath: String?,
        onSubmitted: () -> Unit
    ) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val activeFloors = remember(masterState.floors) {
        masterState.floors.filter { it.isActive }.sortedBy { it.sortOrder }
    }
    val activeCategories = remember(masterState.categories) {
        masterState.categories.filter { it.isActive }.sortedBy { it.sortOrder }
    }

    var step by rememberSaveable { mutableIntStateOf(1) }
    var selectedFloorId by rememberSaveable { mutableStateOf("") }
    var selectedAreaId by rememberSaveable { mutableStateOf("") }
    var selectedLocationName by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable(activeCategories) {
        mutableStateOf(activeCategories.firstOrNull()?.name ?: "Restroom Cleaning")
    }
    var selectedPriority by rememberSaveable { mutableStateOf(ComplaintPriority.HIGH) }
    var description by rememberSaveable { mutableStateOf("") }
    var beforePhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val selectedFloor = activeFloors.firstOrNull { it.id == selectedFloorId }
    val areasForFloor = remember(masterState.areas, selectedFloorId) {
        masterState.areas.filter { it.floorId == selectedFloorId && it.isActive }.sortedBy { it.sortOrder }
    }
    val selectedArea = areasForFloor.firstOrNull { it.id == selectedAreaId }
    val locationsForArea = remember(masterState.locations, selectedAreaId) {
        masterState.locations.filter { it.areaId == selectedAreaId && it.isActive }.sortedBy { it.sortOrder }
    }

    BackHandler(enabled = step > 1) {
        step = (step - 1).coerceAtLeast(1)
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { saved ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (saved && uri != null) {
            val stored = PhotoStorageManager.persistCompressedPhoto(context, uri, "before")
            if (stored != null) {
                beforePhotoPath = stored
                onShowMessage("Complaint evidence photo captured.")
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val (uri, _) = PhotoStorageManager.createTempCameraCaptureUri(context, "complaint")
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } else {
            onShowMessage("Camera permission denied. Use Gallery Upload instead.")
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val stored = PhotoStorageManager.persistCompressedPhoto(context, uri, "before")
            if (stored != null) {
                beforePhotoPath = stored
                onShowMessage("Photo attached to complaint.")
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Report Floor Complaint (Step $step of 4)",
                subtitle = "Supervisor ${supervisor.fullName} • ${TelemetryFormatters.formatDateTime(nowMillis)}"
            )
        }

        // Step Progress Indicator Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(1 to "Floor", 2 to "Area", 3 to "Location", 4 to "Details").forEach { (idx, label) ->
                    val active = step >= idx
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) CobaltPrimary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = idx < step) { step = idx }
                    ) {
                        Text(
                            text = "$idx. $label",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        when (step) {
            1 -> {
                item {
                    OfficeCard {
                        Text("Step 1: Select Dynamic Floor", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Floors are loaded dynamically from Admin configuration.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        if (activeFloors.isEmpty()) {
                            EmptyLedgerCard(
                                icon = Icons.Outlined.Apartment,
                                title = "No Active Floors",
                                description = "Ask Admin to configure active floors in Master Ops."
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                activeFloors.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        pair.forEach { floor ->
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (selectedFloorId == floor.id) CobaltContainer else MaterialTheme.colorScheme.surfaceVariant,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (selectedFloorId == floor.id) CobaltPrimary else MaterialTheme.colorScheme.outlineVariant
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable {
                                                        selectedFloorId = floor.id
                                                        selectedAreaId = ""
                                                        selectedLocationName = ""
                                                        step = 2
                                                    }
                                                    .testTag("wizard_floor_${floor.name}")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(14.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Icon(Icons.Outlined.Apartment, contentDescription = null, tint = CobaltPrimary)
                                                    Text(floor.name, style = MaterialTheme.typography.titleSmall)
                                                }
                                            }
                                        }
                                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                item {
                    OfficeCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { step = 1 }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to Floors")
                            }
                            Column {
                                Text("Step 2: Select Area on ${selectedFloor?.name.orEmpty()}", style = MaterialTheme.typography.titleMedium)
                                Text("Choose the dynamic area configured by Admin", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            areasForFloor.forEach { area ->
                                OutlinedButton(
                                    onClick = {
                                        selectedAreaId = area.id
                                        selectedLocationName = ""
                                        step = 3
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("wizard_area_${area.name}")
                                ) {
                                    Text(area.name, style = MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                item {
                    OfficeCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { step = 2 }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to Areas")
                            }
                            Column {
                                Text("Step 3: Specific Location", style = MaterialTheme.typography.titleMedium)
                                Text("${selectedFloor?.name.orEmpty()} • ${selectedArea?.name.orEmpty()}", style = MaterialTheme.typography.bodySmall, color = CobaltPrimary)
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        val locationChoices = locationsForArea.map { it.name }.ifEmpty {
                            listOf("Main ${selectedArea?.name ?: "Zone"}")
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            locationChoices.forEach { locName ->
                                OutlinedButton(
                                    onClick = {
                                        selectedLocationName = locName
                                        step = 4
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("wizard_loc_$locName")
                                ) {
                                    Text(locName, style = MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                item {
                    OfficeCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { step = 3 }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to Location")
                            }
                            Column {
                                Text("Step 4: Issue Details & Submit", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${selectedFloor?.name} -> ${selectedArea?.name} -> $selectedLocationName",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CobaltPrimary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))

                        Text("Category", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            activeCategories.forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat.name,
                                    onClick = { selectedCategory = cat.name },
                                    label = { Text(cat.name) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Priority", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ComplaintPriority.all.forEach { p ->
                                FilterChip(
                                    selected = selectedPriority == p,
                                    onClick = { selectedPriority = p },
                                    label = { Text(p) }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Complaint Description") },
                            placeholder = { Text("Describe the issue clearly for floor staff...") },
                            minLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wizard_description_input")
                        )

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                        PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        val (uri, _) = PhotoStorageManager.createTempCameraCaptureUri(context, "complaint")
                                        pendingCameraUri = uri
                                        takePictureLauncher.launch(uri)
                                    } else {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Outlined.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Camera")
                            }
                            OutlinedButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Gallery")
                            }
                        }

                        if (!beforePhotoPath.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PhotoEvidenceThumbnail(photoPath = beforePhotoPath, label = "Evidence")
                                TextButton(onClick = { beforePhotoPath = null }) {
                                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Remove")
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = {
                                onSubmitComplaint(
                                    selectedFloor?.name.orEmpty(),
                                    selectedArea?.name.orEmpty(),
                                    selectedLocationName,
                                    selectedCategory,
                                    selectedPriority,
                                    description,
                                    beforePhotoPath
                                ) {
                                    description = ""
                                    beforePhotoPath = null
                                    step = 1
                                }
                            },
                            enabled = description.isNotBlank() && !masterState.isBusy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("wizard_submit_complaint_button")
                        ) {
                            Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Submit Complaint & Alert Floor Staff")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dedicated READ-ONLY Supervisor FLOOR STAFF DETAILS screen.
 * Displays active Admin-configured floors as separate cards -> tap floor -> area-grouped staff list
 * with accurate shift status, shift login time, working duration, availability, mobile number + call,
 * and movement monitoring status.
 * Strictly read-only (Supervisors cannot add/delete/reassign staff here).
 */
@Composable
fun SupervisorFloorStaffDetailsScreen(
    floorGroups: List<FloorStaffGroup>,
    onInspectAlertStaff: (String) -> Unit,
    buildings: List<String> = emptyList(),
    selectedBuilding: String = "All Buildings",
    onSelectBuilding: (String) -> Unit = {},
    includeInactive: Boolean = false,
    onToggleIncludeInactive: (Boolean) -> Unit = {},
    focusedFloorName: String? = null,
    focusedStaffId: String? = null,
    onClearFocus: () -> Unit = {},
    onCallStaff: (phoneNumber: String, fullName: String) -> Unit = { _, _ -> }
) {
    var selectedFloorId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(focusedFloorName, floorGroups) {
        if (!focusedFloorName.isNullOrBlank()) {
            val match = floorGroups.firstOrNull {
                it.floor.name.equals(focusedFloorName, ignoreCase = true)
            }
            if (match != null) {
                selectedFloorId = match.floor.id
            }
        }
    }

    val selectedGroup = remember(floorGroups, selectedFloorId) {
        floorGroups.firstOrNull { it.floor.id == selectedFloorId }
    }
    val totalWorking = remember(floorGroups) { floorGroups.sumOf { it.workingCount } }
    val totalAssigned = remember(floorGroups) { floorGroups.sumOf { it.totalAssignedCount } }

    BackHandler(enabled = selectedGroup != null) {
        selectedFloorId = null
        onClearFocus()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selectedGroup == null) {
            item {
                SectionHeader(
                    title = "FLOOR STAFF DETAILS",
                    subtitle = "Select an active floor card to view area-wise staff (Read-Only • Synced with Admin)"
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        title = "Working Now",
                        value = totalWorking.toString(),
                        subtitle = "Active backend shift",
                        icon = Icons.Outlined.Groups,
                        accentColor = EmeraldLive,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        title = "Assigned Staff",
                        value = totalAssigned.toString(),
                        subtitle = "Across ${floorGroups.size} active floors",
                        icon = Icons.Outlined.Apartment,
                        accentColor = CobaltPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (buildings.size > 1 || true) {
                item {
                    OfficeCard {
                        if (buildings.size > 1) {
                            Text(
                                text = "Building Scope",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                buildings.forEach { b ->
                                    FilterChip(
                                        selected = selectedBuilding == b,
                                        onClick = { onSelectBuilding(b) },
                                        label = { Text(b) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Show Inactive Staff",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilterChip(
                                selected = includeInactive,
                                onClick = { onToggleIncludeInactive(!includeInactive) },
                                label = { Text(if (includeInactive) "Showing Inactive" else "Active Only") },
                                modifier = Modifier.testTag("floor_staff_toggle_inactive")
                            )
                        }
                    }
                }
            }

            if (floorGroups.isEmpty()) {
                item {
                    EmptyLedgerCard(
                        icon = Icons.Outlined.Groups,
                        title = "No Active Floors Configured",
                        description = "Active floors created by Admin appear automatically here."
                    )
                }
            } else {
                items(floorGroups, key = { it.floor.id }) { group ->
                    val alertCount = group.areaGroups.sumOf { ag -> ag.staff.count { it.activeAlertId != null } }
                    OfficeCard(
                        borderColor = if (alertCount > 0) CrimsonAlert.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier
                            .clickable { selectedFloorId = group.floor.id }
                            .testTag("floor_staff_card_${group.floor.name}")
                    ) {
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
                                Icon(
                                    imageVector = Icons.Outlined.Apartment,
                                    contentDescription = null,
                                    tint = CobaltPrimary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Column {
                                    Text(
                                        text = group.floor.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${group.totalAssignedCount} Assigned • ${group.areaGroups.size} Areas" +
                                            if (alertCount > 0) " • $alertCount Alert(s)" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (alertCount > 0) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            StatusPill(
                                label = "${group.workingCount} WORKING",
                                containerColor = if (group.workingCount > 0) EmeraldSoft else AmberSoft,
                                contentColor = if (group.workingCount > 0) EmeraldLive else AmberShift,
                                leadingDot = group.workingCount > 0
                            )
                        }
                    }
                }
            }
        } else {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = {
                            selectedFloorId = null
                            onClearFocus()
                        },
                        modifier = Modifier.testTag("floor_staff_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back to Floors")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Selected Floor: ${selectedGroup.floor.name}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${selectedGroup.workingCount} Working / ${selectedGroup.totalAssignedCount} Assigned • View Only",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(selectedGroup.areaGroups, key = { "${selectedGroup.floor.id}_${it.areaName}" }) { areaGroup ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = areaGroup.areaName,
                            style = MaterialTheme.typography.titleMedium,
                            color = CobaltPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${areaGroup.staff.size} staff",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (areaGroup.staff.isEmpty()) {
                        Text(
                            text = "No Staff Assigned",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            areaGroup.staff.forEach { item ->
                                val isFocused = focusedStaffId != null && item.employee.id == focusedStaffId
                                val statusColor = when (item.shiftStatusLabel) {
                                    "Working" -> EmeraldLive
                                    "Shift Completed" -> CobaltPrimary
                                    "Inactive" -> CrimsonAlert
                                    else -> AmberShift
                                }
                                val statusBg = when (item.shiftStatusLabel) {
                                    "Working" -> EmeraldSoft
                                    "Shift Completed" -> CobaltContainer
                                    "Inactive" -> CrimsonSoft
                                    else -> AmberSoft
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    border = BorderStroke(
                                        width = if (isFocused) 2.dp else 1.dp,
                                        color = if (isFocused) CobaltPrimary else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = item.employee.fullName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "Staff ID: ${item.employee.employeeCode} • ${item.employee.contactNumber.ifBlank { "No number" }}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = "Assigned: ${item.floorName} • ${item.areaName} (${item.employee.buildingName})",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = CobaltPrimary
                                                )
                                            }
                                            StatusPill(
                                                label = item.shiftStatusLabel,
                                                containerColor = statusBg,
                                                contentColor = statusColor,
                                                leadingDot = item.isWorkingNow
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = if (item.shiftStartTime != null) {
                                                val hrs = item.workingDurationMinutes / 60
                                                val mins = item.workingDurationMinutes % 60
                                                "Shift Login: ${TelemetryFormatters.formatShortTime(item.shiftStartTime)} • Working Duration: ${hrs}h ${mins}m"
                                            } else {
                                                "Shift Login: Not started • Availability: ${item.availabilityStatus}"
                                            },
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        if (item.shiftStartTime != null) {
                                            Text(
                                                text = "Availability: ${item.availabilityStatus}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = "Movement Monitoring: ${item.movementStatus}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (item.activeAlertId != null) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (item.employee.contactNumber.isNotBlank() && item.employee.isActive) {
                                                Button(
                                                    onClick = { onCallStaff(item.employee.contactNumber, item.employee.fullName) },
                                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                        .testTag("call_staff_${item.employee.employeeCode}")
                                                ) {
                                                    Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Call Staff")
                                                }
                                            }
                                            if (item.activeAlertId != null) {
                                                OutlinedButton(
                                                    onClick = { onInspectAlertStaff(item.employee.id) },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                        .testTag("inspect_alert_${item.employee.employeeCode}")
                                                ) {
                                                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = CrimsonAlert, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Movement Alert", color = CrimsonAlert, maxLines = 1)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dedicated Supervisor STAFF MOVEMENT ALERTS screen:
 * Displays active 15-minute inactivity alerts and history with Floor/Area/Staff/Status filters,
 * direct jump to corresponding Floor Staff Details, and Acknowledge / Mark Checked / Escalate + Remarks
 * — strictly without ever auto-terminating or modifying a staff shift.
 */
@Composable
fun SupervisorMovementAlertsScreen(
    alerts: List<MovementAlertEntity>,
    earlyLogoutNotifications: List<AppNotificationEntity> = emptyList(),
    highlightedStaffId: String?,
    onActOnAlert: (alertId: String, newStatus: String, remarks: String) -> Unit,
    onOpenStaffFloorDetails: (floorName: String, employeeId: String) -> Unit = { _, _ -> }
) {
    var statusFilter by rememberSaveable { mutableStateOf("ACTIVE") }
    var floorFilter by rememberSaveable { mutableStateOf("ALL") }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var actionTarget by remember { mutableStateOf<Pair<MovementAlertEntity, String>?>(null) }
    var remarksDraft by remember { mutableStateOf("") }

    val availableFloors = remember(alerts) {
        listOf("ALL") + alerts.map { it.floorName }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val activeAlerts = remember(alerts) {
        alerts.filter {
            it.status in setOf(
                MovementAlertStatus.MOVEMENT_ALERT,
                MovementAlertStatus.ACKNOWLEDGED,
                MovementAlertStatus.ESCALATED
            )
        }
    }
    val displayed = remember(alerts, activeAlerts, statusFilter, floorFilter, searchQuery, highlightedStaffId) {
        val byStatus = when (statusFilter) {
            "ACTIVE" -> activeAlerts
            "ALL" -> alerts
            else -> alerts.filter { it.status == statusFilter }
        }
        val filtered = byStatus.filter { alert ->
            (floorFilter == "ALL" || alert.floorName.equals(floorFilter, ignoreCase = true)) &&
                (searchQuery.isBlank() ||
                    alert.employeeName.contains(searchQuery, ignoreCase = true) ||
                    alert.employeeCode.contains(searchQuery, ignoreCase = true) ||
                    alert.areaName.contains(searchQuery, ignoreCase = true) ||
                    alert.alertCode.contains(searchQuery, ignoreCase = true))
        }
        if (!highlightedStaffId.isNullOrBlank()) {
            filtered.sortedByDescending { it.employeeId == highlightedStaffId }
        } else filtered
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (earlyLogoutNotifications.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "EARLY LOGOUT ALERTS (< 9 HOURS)",
                    subtitle = "Immediate supervisor alerts with full staff details whenever logout occurs before 9h"
                )
            }
            items(earlyLogoutNotifications.take(15), key = { "early_logout_${it.id}" }) { notif ->
                OfficeCard(
                    borderColor = CrimsonAlert.copy(alpha = 0.75f),
                    modifier = Modifier.testTag("early_logout_alert_${notif.id}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = notif.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = CrimsonAlert,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill("UNDER 9H", CrimsonSoft, CrimsonAlert, leadingDot = true)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = notif.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Notified at ${TelemetryFormatters.formatDateTime(notif.createdAt)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            SectionHeader(
                title = "STAFF MOVEMENT ALERTS",
                subtitle = "15-min inactivity verification alerts • Alerts never auto-mark absent or end shifts"
            )
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricTile(
                    title = "Active Alerts",
                    value = "${activeAlerts.size}",
                    subtitle = "Pending check-in",
                    icon = Icons.Outlined.WarningAmber,
                    accentColor = if (activeAlerts.isNotEmpty()) CrimsonAlert else EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Total Logged",
                    value = "${alerts.size}",
                    subtitle = "${alerts.count { it.status == MovementAlertStatus.MOVEMENT_RESUMED }} resumed • ${alerts.count { it.status == MovementAlertStatus.CHECKED }} checked",
                    icon = Icons.Outlined.DirectionsWalk,
                    accentColor = CobaltPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            OfficeCard {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Filter by Staff Name, ID, Area, or Alert ID") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("movement_alerts_search_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "ACTIVE" to "Active (${activeAlerts.size})",
                        "ALL" to "All (${alerts.size})",
                        MovementAlertStatus.ACKNOWLEDGED to "Acknowledged",
                        MovementAlertStatus.CHECKED to "Checked",
                        MovementAlertStatus.MOVEMENT_RESUMED to "Resumed",
                        MovementAlertStatus.ESCALATED to "Escalated"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = statusFilter == key,
                            onClick = { statusFilter = key },
                            label = { Text(label) }
                        )
                    }
                }
                if (availableFloors.size > 2) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableFloors.forEach { fl ->
                            FilterChip(
                                selected = floorFilter == fl,
                                onClick = { floorFilter = fl },
                                label = { Text(if (fl == "ALL") "All Floors" else fl) }
                            )
                        }
                    }
                }
            }
        }

        if (displayed.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.CheckCircle,
                    title = "No Movement Alerts Found",
                    description = "All working staff show normal shift activity or match no alerts for the selected filters."
                )
            }
        } else {
            items(displayed, key = { it.id }) { alert ->
                val isHighlighted = alert.employeeId == highlightedStaffId
                val isOpen = alert.status in setOf(
                    MovementAlertStatus.MOVEMENT_ALERT,
                    MovementAlertStatus.ACKNOWLEDGED,
                    MovementAlertStatus.ESCALATED
                )
                OfficeCard(
                    borderColor = when {
                        isHighlighted -> CobaltPrimary
                        alert.status == MovementAlertStatus.MOVEMENT_ALERT || alert.status == MovementAlertStatus.ESCALATED -> CrimsonAlert.copy(alpha = 0.7f)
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
                            containerColor = if (isOpen) CrimsonSoft else EmeraldSoft,
                            contentColor = if (isOpen) CrimsonAlert else EmeraldLive
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "No movement detected for: ${alert.inactivityMinutes} min",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isOpen) CrimsonAlert else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Last movement: ${TelemetryFormatters.formatDateTime(alert.lastMovementAt)} • Created: ${TelemetryFormatters.formatShortTime(alert.alertCreatedAt)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Data: ${alert.dataAvailability} • Supervisor: ${alert.supervisorNotifiedCode}" +
                            (alert.acknowledgedAt?.let { " • Ack: ${TelemetryFormatters.formatShortTime(it)}" } ?: "") +
                            (alert.resolvedAt?.let { " • Resolved: ${TelemetryFormatters.formatShortTime(it)}" } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (alert.remarks.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Remarks: ${alert.remarks}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onOpenStaffFloorDetails(alert.floorName, alert.employeeId) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("alert_open_staff_${alert.alertCode}")
                    ) {
                        Icon(Icons.Outlined.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Staff Details (${alert.floorName})")
                    }

                    if (isOpen) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    remarksDraft = alert.remarks
                                    actionTarget = alert to MovementAlertStatus.ACKNOWLEDGED
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("alert_ack_${alert.alertCode}")
                            ) {
                                Text("Ack", maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    remarksDraft = alert.remarks
                                    actionTarget = alert to MovementAlertStatus.CHECKED
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("alert_checked_${alert.alertCode}")
                            ) {
                                Text("Checked", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    remarksDraft = alert.remarks
                                    actionTarget = alert to MovementAlertStatus.ESCALATED
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("alert_escalate_${alert.alertCode}")
                            ) {
                                Text("Escalate", color = CrimsonAlert, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    actionTarget?.let { (alert, targetStatus) ->
        AlertDialog(
            onDismissRequest = { actionTarget = null },
            title = { Text("${MovementAlertStatus.displayLabel(targetStatus)} • ${alert.employeeCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Add verification remarks for ${alert.employeeName} (${alert.floorName} • ${alert.areaName}). Staff shift will NOT be ended or penalized.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = remarksDraft,
                        onValueChange = { remarksDraft = it },
                        label = { Text("Supervisor Remarks") },
                        placeholder = { Text("e.g., Confirmed safe — refilling supplies in storeroom") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onActOnAlert(alert.id, targetStatus, remarksDraft)
                        actionTarget = null
                    }
                ) {
                    Text("Save Action")
                }
            },
            dismissButton = {
                TextButton(onClick = { actionTarget = null }) { Text("Cancel") }
            }
        )
    }
}
