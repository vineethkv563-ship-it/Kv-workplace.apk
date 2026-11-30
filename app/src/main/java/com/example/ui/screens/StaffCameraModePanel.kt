package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.local.DutyPhotoCategory
import com.example.data.local.EmployeeEntity
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.device.PhotoStorageManager
import com.example.device.WorkAppLauncher
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianElevated
import java.io.File

/**
 * Staff App Active Workplace Mode Card + Mode-Enforced Camera Controls:
 * - Clearly displays current Admin-controlled mode (Duty Mode vs Festival Mode); staff cannot change it.
 * - DUTY MODE: Live camera ONLY for official work-related activities -> stored in isolated `duty_photos/` folder.
 *   Never collects personal selfies or phone gallery photos.
 * - FESTIVAL MODE: Duty photo collection disabled automatically. Staff can capture personal selfies,
 *   group photos, and festival celebration pictures saved EXCLUSIVELY to their personal MediaStore gallery
 *   with ZERO company storage, ZERO upload, and ZERO Admin/Supervisor access.
 */
@Composable
fun StaffModeControlCard(
    employee: EmployeeEntity,
    modeConfig: WorkplaceModeConfigEntity,
    onSubmitDutyPhoto: (
        sourceUri: Uri,
        siteName: String,
        building: String,
        floorName: String,
        workArea: String,
        category: String,
        notes: String
    ) -> Unit,
    onMessage: (String) -> Unit,
    openCameraTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDutyMode = modeConfig.isDutyMode

    var showDutyDialog by remember { mutableStateOf(false) }
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }
    var capturedDutyUri by remember { mutableStateOf<Uri?>(null) }
    var selectedCategory by remember { mutableStateOf(DutyPhotoCategory.all.first()) }
    var dutyNotes by remember { mutableStateOf("") }
    var officialWorkConfirmed by remember { mutableStateOf(false) }
    var pendingCameraAction by remember { mutableStateOf<String?>(null) } // "DUTY" or "FESTIVAL"

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCaptureUri
        val file = pendingCaptureFile
        val action = pendingCameraAction
        pendingCameraAction = null

        if (success && uri != null && file != null) {
            if (action == "FESTIVAL") {
                // Festival Mode: save ONLY to personal device gallery, immediately deleting temp cache
                PhotoStorageManager.saveFestivalPhotoPrivatelyToPersonalGallery(context, file)
                    .onSuccess { savedPath ->
                        onMessage("Festival photo saved privately to your personal gallery ($savedPath). Not shared with Admin or company.")
                    }
                    .onFailure {
                        onMessage(it.message ?: "Unable to save festival photo to personal gallery.")
                    }
            } else {
                // Duty Mode: attach to official duty photo confirmation dialog
                capturedDutyUri = uri
                showDutyDialog = true
            }
        } else {
            runCatching { file?.delete() }
        }
    }

    fun launchCamera(modeAction: String) {
        val (uri, file) = PhotoStorageManager.createTempCameraCaptureUri(
            context,
            prefix = if (modeAction == "FESTIVAL") "fest_priv" else "duty"
        )
        pendingCaptureUri = uri
        pendingCaptureFile = file
        pendingCameraAction = modeAction
        takePictureLauncher.launch(uri)
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingCameraAction
        if (granted && action != null) {
            launchCamera(action)
        } else {
            pendingCameraAction = null
            onMessage("Camera permission is required to capture photos.")
        }
    }

    fun startModeCamera(modeAction: String) {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            launchCamera(modeAction)
        } else {
            pendingCameraAction = modeAction
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Allow external launcher tile ("Camera") to trigger the mode-enforced camera cleanly
    var lastHandledTrigger by remember { mutableStateOf(0) }
    LaunchedEffect(openCameraTrigger) {
        if (openCameraTrigger > lastHandledTrigger) {
            lastHandledTrigger = openCameraTrigger
            if (isDutyMode) {
                showDutyDialog = true
            } else {
                startModeCamera("FESTIVAL")
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurface,
        border = BorderStroke(
            1.dp,
            if (isDutyMode) EmeraldLive.copy(alpha = 0.55f) else AmberShift.copy(alpha = 0.65f)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isDutyMode) EmeraldSoft else AmberSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isDutyMode) Icons.Outlined.WorkOutline else Icons.Outlined.Celebration,
                            contentDescription = null,
                            tint = if (isDutyMode) EmeraldLive else AmberShift,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = if (isDutyMode) "DUTY MODE • WORKING HOURS" else "FESTIVAL MODE • EVENTS",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = IceText
                        )
                        Text(
                            text = if (isDutyMode) {
                                "Official work photos only • Stored in Duty Photos folder"
                            } else {
                                modeConfig.festivalEventTitle.ifBlank { "Events & Celebrations • Personal photos stay private" }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = IceMuted
                        )
                    }
                }
                StatusPill(
                    label = "ADMIN LOCKED",
                    containerColor = ObsidianElevated,
                    contentColor = if (isDutyMode) EmeraldLive else AmberShift
                )
            }

            // Privacy & Mode Enforcement Notice
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = ObsidianElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isDutyMode) Icons.Outlined.Shield else Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = if (isDutyMode) CobaltBright else AmberShift,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (isDutyMode) {
                            "Duty Camera captures live official work proof only. Personal selfies & gallery uploads are disabled."
                        } else {
                            "Duty photo collection is disabled. Selfies & celebration photos save ONLY to your personal gallery — never uploaded or visible to Admin/Supervisors."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = IceMuted
                    )
                }
            }

            if (isDutyMode) {
                Button(
                    onClick = { showDutyDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("staff_duty_camera_button")
                ) {
                    Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Capture Official Duty Photo (Live Camera)")
                }
            } else {
                Button(
                    onClick = { startModeCamera("FESTIVAL") },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AmberShift),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("staff_festival_camera_button")
                ) {
                    Icon(Icons.Outlined.Celebration, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open Private Festival Camera (Personal Only)")
                }
            }
        }
    }

    // Duty Mode Official Work Photo Dialog (Strictly Live Camera — Zero Gallery Access)
    if (showDutyDialog && isDutyMode) {
        AlertDialog(
            onDismissRequest = {
                showDutyDialog = false
                capturedDutyUri = null
                officialWorkConfirmed = false
            },
            title = {
                Text(
                    text = "Official Duty Photo Capture",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${employee.companyName}\n${employee.building} • ${employee.assignedFloor} • ${employee.assignedWorkArea}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "Official Work Activity",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(DutyPhotoCategory.all) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    if (capturedDutyUri != null) {
                        AsyncImage(
                            model = capturedDutyUri,
                            contentDescription = "Captured official duty photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }

                    OutlinedButton(
                        onClick = { startModeCamera("DUTY") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("duty_take_live_photo_button")
                    ) {
                        Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (capturedDutyUri == null) "Take Live Work Photo" else "Retake Work Photo")
                    }

                    OutlinedTextField(
                        value = dutyNotes,
                        onValueChange = { dutyNotes = it },
                        label = { Text("Work Activity Note (optional)") },
                        placeholder = { Text("e.g. Floor sanitized and ready for shift") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = officialWorkConfirmed,
                            onCheckedChange = { officialWorkConfirmed = it },
                            modifier = Modifier.testTag("duty_official_confirm_checkbox")
                        )
                        Text(
                            text = "I confirm this is an official work-related photo (not a personal selfie).",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val uri = capturedDutyUri ?: return@Button
                        onSubmitDutyPhoto(
                            uri,
                            employee.companyName,
                            employee.building,
                            employee.assignedFloor,
                            employee.assignedWorkArea,
                            selectedCategory,
                            dutyNotes
                        )
                        showDutyDialog = false
                        capturedDutyUri = null
                        dutyNotes = ""
                        officialWorkConfirmed = false
                    },
                    enabled = capturedDutyUri != null && officialWorkConfirmed,
                    modifier = Modifier.testTag("submit_duty_photo_button")
                ) {
                    Text("Save to Duty Photos")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDutyDialog = false
                        capturedDutyUri = null
                        officialWorkConfirmed = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Staff App — Contact Assigned Supervisor Card.
 * Always displays the latest synchronized assigned supervisor's name and mobile number
 * with a direct "Call Supervisor" button launching the phone dialer.
 */
@Composable
fun AssignedSupervisorContactCard(
    employee: EmployeeEntity,
    allEmployees: List<EmployeeEntity>,
    supervisors: List<SupervisorDeploymentEntity>,
    onCallLogged: (supervisorCode: String, supervisorName: String) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // Live-resolve supervisor name, code & mobile from centralized Master Staff DB
    val resolvedSupervisor = remember(employee, allEmployees, supervisors) {
        val rawAssigned = employee.reportingSupervisor.trim()
        val codeInParens = Regex("\\(([^)]+)\\)").find(rawAssigned)?.groupValues?.getOrNull(1)?.trim()

        val matchedSupEmployee = allEmployees.firstOrNull { sup ->
            sup.role == UserRole.SUPERVISOR && sup.isActive && (
                (!codeInParens.isNullOrBlank() && sup.employeeCode.equals(codeInParens, ignoreCase = true)) ||
                    rawAssigned.contains(sup.employeeCode, ignoreCase = true) ||
                    rawAssigned.contains(sup.fullName, ignoreCase = true)
                )
        } ?: allEmployees.firstOrNull {
            it.role == UserRole.SUPERVISOR && it.isActive && it.companyName.equals(employee.companyName, ignoreCase = true)
        }

        val matchedDeployment = supervisors.firstOrNull { dep ->
            dep.isActive && (
                rawAssigned.contains(dep.fullName, ignoreCase = true) ||
                    (matchedSupEmployee != null && dep.fullName.equals(matchedSupEmployee.fullName, ignoreCase = true))
                )
        }

        val displayName = matchedSupEmployee?.fullName
            ?: rawAssigned.substringBefore("(").trim().ifBlank { "Assigned Floor Supervisor" }
        val supCode = matchedSupEmployee?.employeeCode
            ?: codeInParens
            ?: "SUP-101"
        val mobile = matchedSupEmployee?.contactNumber?.takeIf { it.isNotBlank() }
            ?: matchedDeployment?.phoneNumber?.takeIf { it.isNotBlank() }
            ?: employee.assignedSupervisorPhone.takeIf { it.isNotBlank() }
            ?: "+15550101001"
        val locationLabel = matchedSupEmployee?.authorizedBuildings?.takeIf { it.isNotBlank() }
            ?: employee.building

        Triple(displayName, supCode, mobile to locationLabel)
    }

    val supName = resolvedSupervisor.first
    val supCode = resolvedSupervisor.second
    val supMobile = resolvedSupervisor.third.first
    val supScope = resolvedSupervisor.third.second

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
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
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(EmeraldSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SupportAgent,
                        contentDescription = "Assigned Supervisor",
                        tint = EmeraldLive,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "MY ASSIGNED SUPERVISOR",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldLive,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = EmeraldLive,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = "$supName ($supCode)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = IceText
                    )
                    Text(
                        text = supMobile,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily
                        ),
                        color = CobaltBright
                    )
                    Text(
                        text = supScope,
                        style = MaterialTheme.typography.labelSmall,
                        color = IceMuted
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Button(
                onClick = {
                    val result = WorkAppLauncher.dialPhoneNumber(
                        context = context,
                        phoneNumber = supMobile,
                        contactLabel = supName,
                        preferDirectCall = false
                    )
                    onCallLogged(supCode, supName)
                    onMessage(
                        result.fold(
                            onSuccess = { it },
                            onFailure = { it.message ?: "Unable to open phone dialer." }
                        )
                    )
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("staff_call_assigned_supervisor_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Call,
                    contentDescription = "Call Supervisor $supName",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Call", color = Color.White)
            }
        }
    }
}
