package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.DutyPhotoEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.ui.components.OfficeCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Isolated Duty Photos Browser & Role-Based Access Control Panel.
 * - Accessible to authorized Admin users (view, download, filter by employee, date, site, floor).
 * - Accessible to Supervisors ONLY when Admin grants global or per-supervisor permission.
 * - Strictly excludes Festival Mode personal photos (which are never collected or stored).
 */
@Composable
fun DutyPhotosPanel(
    currentUser: EmployeeEntity,
    modeConfig: WorkplaceModeConfigEntity,
    dutyPhotos: List<DutyPhotoEntity>,
    allEmployees: List<EmployeeEntity>,
    companyScopeFilter: String = "ALL",
    onDownloadPhotoToUri: (DutyPhotoEntity, Uri) -> Unit,
    onSharePhoto: (DutyPhotoEntity) -> Unit,
    onDeletePhoto: ((DutyPhotoEntity) -> Unit)? = null,
    onToggleGlobalSupervisorAccess: ((Boolean) -> Unit)? = null,
    onToggleSupervisorPhotoPermission: ((EmployeeEntity, Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isAdmin = currentUser.role == UserRole.ADMIN
    val isSupervisorPermitted = isAdmin ||
        modeConfig.supervisorDutyPhotoAccess ||
        currentUser.canAccessDutyPhotos

    if (!isSupervisorPermitted) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            OfficeCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(AmberSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "Access Restricted",
                            tint = AmberShift,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Text(
                        text = "Duty Photos Access Restricted",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Supervisors can view official Duty Photos only when authorized by the Administrator. Contact your Admin to enable Duty Photo access.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    // Company & supervisor-location scoping
    val scopedPhotos = remember(dutyPhotos, currentUser, companyScopeFilter) {
        dutyPhotos.filter { photo ->
            val companyOk = when {
                !isAdmin -> photo.companyName.equals(currentUser.companyName, ignoreCase = true)
                companyScopeFilter != "ALL" -> photo.companyName.equals(companyScopeFilter, ignoreCase = true)
                else -> true
            }
            val buildingOk = if (isAdmin) {
                true
            } else {
                val allowed = currentUser.authorizedBuildingList()
                allowed.isEmpty() || allowed.any { it.equals(photo.building, ignoreCase = true) }
            }
            companyOk && buildingOk
        }
    }

    var selectedEmployee by remember { mutableStateOf("ALL") }
    var selectedDate by remember { mutableStateOf("ALL") }
    var selectedSite by remember { mutableStateOf("ALL") }
    var selectedFloor by remember { mutableStateOf("ALL") }
    var previewPhoto by remember { mutableStateOf<DutyPhotoEntity?>(null) }
    var pendingDownloadPhoto by remember { mutableStateOf<DutyPhotoEntity?>(null) }

    val downloadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/jpeg")
    ) { uri ->
        val photo = pendingDownloadPhoto
        pendingDownloadPhoto = null
        if (uri != null && photo != null) {
            onDownloadPhotoToUri(photo, uri)
        }
    }

    val employeeOptions = remember(scopedPhotos) {
        listOf("ALL") + scopedPhotos.map { "${it.employeeCode} • ${it.employeeName}" }.distinct().sorted()
    }
    val dateOptions = remember(scopedPhotos) {
        listOf("ALL") + scopedPhotos.map { it.dateKey }.distinct().sortedDescending()
    }
    val siteOptions = remember(scopedPhotos) {
        listOf("ALL") + scopedPhotos.map { it.siteName }.distinct().sorted()
    }
    val floorOptions = remember(scopedPhotos) {
        listOf("ALL") + scopedPhotos.map { it.floorName }.distinct().sorted()
    }

    val filteredPhotos = remember(
        scopedPhotos,
        selectedEmployee,
        selectedDate,
        selectedSite,
        selectedFloor
    ) {
        scopedPhotos.filter { p ->
            (selectedEmployee == "ALL" || "${p.employeeCode} • ${p.employeeName}" == selectedEmployee) &&
                (selectedDate == "ALL" || p.dateKey == selectedDate) &&
                (selectedSite == "ALL" || p.siteName == selectedSite) &&
                (selectedFloor == "ALL" || p.floorName == selectedFloor)
        }
    }

    val supervisors = remember(allEmployees) {
        allEmployees.filter { it.role == UserRole.SUPERVISOR && it.isActive }
    }
    val timeFormatter = remember { SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.US) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Mode Status & Privacy Assurance Banner
        item {
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (modeConfig.isDutyMode) EmeraldSoft else AmberSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (modeConfig.isDutyMode) Icons.Outlined.PhotoCamera else Icons.Outlined.Celebration,
                                contentDescription = null,
                                tint = if (modeConfig.isDutyMode) EmeraldLive else AmberShift
                            )
                        }
                        Column {
                            Text(
                                text = "Duty Photos Folder",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (modeConfig.isDutyMode) {
                                    "Duty Mode active • Official work photos stored in isolated Duty Photos folder"
                                } else {
                                    "Festival Mode active • Duty collection paused. Personal festival photos remain private."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    StatusPill(
                        label = "${filteredPhotos.size} PHOTOS",
                        containerColor = CobaltContainer,
                        contentColor = CobaltPrimary
                    )
                }
            }
        }

        // Admin-Only Supervisor Duty Photo Access Controls
        if (isAdmin && onToggleGlobalSupervisorAccess != null) {
            item {
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Supervisor Duty Photo Access",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Grant supervisors permission to view official Duty Photos for their authorized locations.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = modeConfig.supervisorDutyPhotoAccess,
                            onCheckedChange = onToggleGlobalSupervisorAccess,
                            modifier = Modifier.testTag("toggle_global_supervisor_duty_photos")
                        )
                    }

                    if (supervisors.isNotEmpty() && onToggleSupervisorPhotoPermission != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            supervisors.forEach { sup ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${sup.fullName} (${sup.employeeCode})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = sup.authorizedBuildings.ifBlank { "All Buildings" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = modeConfig.supervisorDutyPhotoAccess || sup.canAccessDutyPhotos,
                                        enabled = !modeConfig.supervisorDutyPhotoAccess,
                                        onCheckedChange = { granted ->
                                            onToggleSupervisorPhotoPermission(sup, granted)
                                        },
                                        modifier = Modifier.testTag("toggle_sup_photo_${sup.employeeCode}")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Filter Bar: Employee, Date, Site, Floor
        item {
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = "Filter Duty Photos",
                            tint = CobaltPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Filter by Employee, Date, Site & Floor",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    if (selectedEmployee != "ALL" || selectedDate != "ALL" || selectedSite != "ALL" || selectedFloor != "ALL") {
                        TextButton(
                            onClick = {
                                selectedEmployee = "ALL"
                                selectedDate = "ALL"
                                selectedSite = "ALL"
                                selectedFloor = "ALL"
                            },
                            modifier = Modifier.testTag("clear_duty_photo_filters")
                        ) {
                            Text("Reset")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                FilterChipStrip("Employee", employeeOptions, selectedEmployee) { selectedEmployee = it }
                Spacer(modifier = Modifier.height(6.dp))
                FilterChipStrip("Date", dateOptions, selectedDate) { selectedDate = it }
                Spacer(modifier = Modifier.height(6.dp))
                FilterChipStrip("Site", siteOptions, selectedSite) { selectedSite = it }
                Spacer(modifier = Modifier.height(6.dp))
                FilterChipStrip("Floor", floorOptions, selectedFloor) { selectedFloor = it }
            }
        }

        if (filteredPhotos.isEmpty()) {
            item {
                OfficeCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No Duty Photos Match Filter",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Official work photos captured by staff during Duty Mode appear here automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredPhotos, key = { it.id }) { photo ->
                OfficeCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { previewPhoto = photo },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = File(photo.filePath),
                            contentDescription = "Duty photo by ${photo.employeeName}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(86.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            StatusPill(
                                label = photo.activityCategory.uppercase(Locale.US),
                                containerColor = EmeraldSoft,
                                contentColor = EmeraldLive
                            )
                            Text(
                                text = "${photo.employeeName} (${photo.employeeCode})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${photo.building} • ${photo.floorName} • ${photo.workArea}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${photo.siteName} • ${timeFormatter.format(Date(photo.capturedAt))}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (photo.notes.isNotBlank()) {
                                Text(
                                    text = photo.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { previewPhoto = photo },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("view_duty_photo_${photo.id.take(6)}")
                        ) {
                            Text("View")
                        }
                        Button(
                            onClick = {
                                pendingDownloadPhoto = photo
                                downloadLauncher.launch(
                                    "Duty_${photo.employeeCode}_${photo.dateKey}_${photo.id.take(4)}.jpg"
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("download_duty_photo_${photo.id.take(6)}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = "Download duty photo",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Download")
                        }
                        IconButton(
                            onClick = { onSharePhoto(photo) },
                            modifier = Modifier.testTag("share_duty_photo_${photo.id.take(6)}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "Share duty photo"
                            )
                        }
                        if (isAdmin && onDeletePhoto != null) {
                            IconButton(
                                onClick = { onDeletePhoto(photo) },
                                modifier = Modifier.testTag("delete_duty_photo_${photo.id.take(6)}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete duty photo",
                                    tint = CrimsonAlert
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Full-Screen Photo Inspection Dialog
    previewPhoto?.let { photo ->
        AlertDialog(
            onDismissRequest = { previewPhoto = null },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = photo.activityCategory,
                        style = MaterialTheme.typography.titleMedium
                    )
                    IconButton(onClick = { previewPhoto = null }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close preview")
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AsyncImage(
                        model = File(photo.filePath),
                        contentDescription = "Full duty photo preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.08f))
                    )
                    Text(
                        text = "${photo.employeeName} (${photo.employeeCode})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${photo.siteName}\n${photo.building} • ${photo.floorName} • ${photo.workArea}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (photo.notes.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = photo.notes,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDownloadPhoto = photo
                        previewPhoto = null
                        downloadLauncher.launch(
                            "Duty_${photo.employeeCode}_${photo.dateKey}_${photo.id.take(4)}.jpg"
                        )
                    }
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Download")
                }
            },
            dismissButton = {
                TextButton(onClick = { onSharePhoto(photo) }) {
                    Text("Share")
                }
            }
        )
    }
}

@Composable
private fun FilterChipStrip(
    label: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(options) { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    label = {
                        Text(
                            text = if (option == "ALL") "All" else option,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }
        }
    }
}
