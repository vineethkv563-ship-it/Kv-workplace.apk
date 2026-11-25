package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContactEmergency
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SupervisorAccount
import androidx.compose.material.icons.outlined.WorkOutline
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.EmployeeEntity
import com.example.data.local.FamilyEmergencyContactEntity
import com.example.data.local.FamilyRelationships
import com.example.data.repository.ProfileRepository
import com.example.ui.components.StatusPill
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
import com.example.ui.viewmodel.ProfileUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Private Employee Profile Screen accessible ONLY inside the authenticated employee's
 * Office OS Launcher ("My Profile" tab). Never exposed on the public/main launcher screen.
 *
 * - Official Employee Details: Strictly READ-ONLY (Admin Managed).
 * - Family & Emergency Details: Employee-managed with mobile validation, multiple contacts,
 *   timestamps, and full audit change history.
 */
@Composable
fun EmployeeProfileScreen(
    employee: EmployeeEntity,
    profileState: ProfileUiState,
    onSaveFamilyContact: (
        existingId: String?,
        memberName: String,
        relationship: String,
        emergencyPhone: String,
        alternativePhone: String,
        residentialAddress: String,
        additionalContactName: String,
        additionalContactPhone: String,
        onSaved: () -> Unit
    ) -> Unit,
    onDeleteFamilyContact: (FamilyEmergencyContactEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingContact by remember { mutableStateOf<FamilyEmergencyContactEntity?>(null) }
    var showFamilyDialog by rememberSaveable { mutableStateOf(false) }

    val dateTimeFormatter = remember {
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Screen Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "My Profile",
                        style = MaterialTheme.typography.headlineSmall,
                        color = IceText
                    )
                    Text(
                        text = "Official HR record & private emergency contacts",
                        style = MaterialTheme.typography.bodySmall,
                        color = IceMuted
                    )
                }
                StatusPill(
                    label = "PRIVATE",
                    containerColor = ObsidianElevated,
                    contentColor = CobaltBright
                )
            }
        }

        // SECTION 1: Official Employee Details (Admin Managed • Strictly Read-Only)
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("official_profile_card")
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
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
                            EmployeePhotoAvatar(
                                fullName = employee.fullName,
                                photoPath = employee.photoPath,
                                modifier = Modifier.size(62.dp)
                            )
                            Column {
                                Text(
                                    text = employee.fullName,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = IceText,
                                    modifier = Modifier.testTag("profile_official_name")
                                )
                                Text(
                                    text = employee.employeeCode,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = CobaltBright,
                                    modifier = Modifier.testTag("profile_official_id")
                                )
                                Text(
                                    text = "${employee.designation} • ${employee.department}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF172554),
                        border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = "Read-only official details",
                                tint = CobaltBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Official Details • Admin Managed (Read-Only)",
                                style = MaterialTheme.typography.labelMedium,
                                color = IceText
                            )
                        }
                    }

                    HorizontalDivider(color = ObsidianBorder)

                    OfficialFieldRow(Icons.Outlined.Badge, "Employee ID", employee.employeeCode)
                    OfficialFieldRow(Icons.Outlined.WorkOutline, "Designation", employee.designation)
                    OfficialFieldRow(Icons.Outlined.Business, "Department", employee.department)
                    OfficialFieldRow(Icons.Outlined.Business, "Company Name", employee.companyName)
                    OfficialFieldRow(Icons.Outlined.LocationOn, "Work Location", employee.workLocation)
                    OfficialFieldRow(Icons.Outlined.Call, "Official Contact", employee.contactNumber)
                    OfficialFieldRow(Icons.Outlined.Email, "Official Email", employee.resolvedOfficialEmail())
                    OfficialFieldRow(Icons.Outlined.CalendarToday, "Date of Joining", employee.dateOfJoining)
                    OfficialFieldRow(Icons.Outlined.SupervisorAccount, "Reporting Supervisor", employee.reportingSupervisor)
                }
            }
        }

        // SECTION 2: Family & Emergency Details (Editable by Employee)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Family & Emergency Details",
                        style = MaterialTheme.typography.titleMedium,
                        color = IceText
                    )
                    Text(
                        text = "Keep emergency contacts accurate for workplace safety",
                        style = MaterialTheme.typography.bodySmall,
                        color = IceMuted
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        editingContact = null
                        showFamilyDialog = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltBright),
                    modifier = Modifier.testTag("add_family_member_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Family Member")
                }
            }
        }

        if (profileState.ownFamilyContacts.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContactEmergency,
                            contentDescription = null,
                            tint = CobaltBright,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "No Emergency Contacts Added Yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = IceText
                        )
                        Text(
                            text = "Tap 'Add Family Member' to register your emergency contact number, relationship, and residential address.",
                            style = MaterialTheme.typography.bodySmall,
                            color = IceMuted
                        )
                    }
                }
            }
        } else {
            items(profileState.ownFamilyContacts, key = { it.id }) { contact ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("family_contact_card_${contact.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                StatusPill(
                                    label = contact.relationship.uppercase(),
                                    containerColor = Color(0xFF064E3B),
                                    contentColor = Color(0xFF34D399)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = contact.memberName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = IceText
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(
                                    onClick = {
                                        editingContact = contact
                                        showFamilyDialog = true
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CobaltBright),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("edit_family_contact_${contact.id}")
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "Edit Details", modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Edit Details", style = MaterialTheme.typography.labelMedium)
                                }
                                IconButton(
                                    onClick = { onDeleteFamilyContact(contact) },
                                    modifier = Modifier.testTag("delete_family_contact_${contact.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete family contact",
                                        tint = Color(0xFFF87171)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = ObsidianBorder)

                        OfficialFieldRow(Icons.Outlined.Call, "Emergency Phone", contact.emergencyPhone)
                        if (contact.alternativePhone.isNotBlank()) {
                            OfficialFieldRow(Icons.Outlined.Call, "Alternative Phone", contact.alternativePhone)
                        }
                        if (contact.residentialAddress.isNotBlank()) {
                            OfficialFieldRow(Icons.Outlined.Home, "Residential Address", contact.residentialAddress)
                        }
                        if (contact.additionalContactName.isNotBlank() || contact.additionalContactPhone.isNotBlank()) {
                            val extra = listOf(contact.additionalContactName, contact.additionalContactPhone)
                                .filter { it.isNotBlank() }
                                .joinToString(" • ")
                            OfficialFieldRow(Icons.Outlined.Person, "Additional Emergency Contact", extra)
                        }

                        Text(
                            text = "Last updated: ${dateTimeFormatter.format(Date(contact.updatedAt))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = IceMuted
                        )
                    }
                }
            }
        }

        // SECTION 3: Profile Change History Audit Trail
        if (profileState.ownProfileHistory.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = null,
                                tint = AmberShift,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Profile Change History",
                                style = MaterialTheme.typography.titleSmall,
                                color = IceText
                            )
                        }
                        profileState.ownProfileHistory.take(6).forEachIndexed { idx, entry ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceText
                                )
                                Text(
                                    text = "${entry.actorCode} (${entry.actorRole}) • ${dateTimeFormatter.format(Date(entry.changedAt))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IceMuted
                                )
                            }
                            if (idx < minOf(profileState.ownProfileHistory.lastIndex, 5)) {
                                HorizontalDivider(color = ObsidianBorder)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(18.dp)) }
    }

    if (showFamilyDialog) {
        FamilyContactEditorDialog(
            existing = editingContact,
            isSaving = profileState.isSaving,
            onDismiss = {
                showFamilyDialog = false
                editingContact = null
            },
            onSave = { name, rel, phone, altPhone, address, addName, addPhone ->
                onSaveFamilyContact(
                    editingContact?.id,
                    name,
                    rel,
                    phone,
                    altPhone,
                    address,
                    addName,
                    addPhone
                ) {
                    showFamilyDialog = false
                    editingContact = null
                }
            }
        )
    }
}

@Composable
fun EmployeePhotoAvatar(
    fullName: String,
    photoPath: String?,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(photoPath) {
        if (!photoPath.isNullOrBlank()) {
            val file = File(photoPath)
            if (file.exists()) {
                runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            } else null
        } else null
    }
    val initials = remember(fullName) {
        fullName.trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "KV" }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "$fullName official photograph",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .clip(CircleShape)
                .background(ObsidianElevated)
        )
    } else {
        Box(
            modifier = modifier
                .clip(CircleShape)
                .background(CobaltBright.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initials,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = CobaltBright
            )
        }
    }
}

@Composable
private fun OfficialFieldRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = IceMuted,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = IceMuted
            )
            Text(
                text = value.ifBlank { "—" },
                style = MaterialTheme.typography.bodyMedium,
                color = IceText
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FamilyContactEditorDialog(
    existing: FamilyEmergencyContactEntity?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        memberName: String,
        relationship: String,
        emergencyPhone: String,
        alternativePhone: String,
        residentialAddress: String,
        additionalContactName: String,
        additionalContactPhone: String
    ) -> Unit
) {
    var memberName by rememberSaveable(existing?.id) { mutableStateOf(existing?.memberName ?: "") }
    var relationship by rememberSaveable(existing?.id) { mutableStateOf(existing?.relationship ?: FamilyRelationships.all.first()) }
    var emergencyPhone by rememberSaveable(existing?.id) { mutableStateOf(existing?.emergencyPhone ?: "") }
    var alternativePhone by rememberSaveable(existing?.id) { mutableStateOf(existing?.alternativePhone ?: "") }
    var residentialAddress by rememberSaveable(existing?.id) { mutableStateOf(existing?.residentialAddress ?: "") }
    var additionalContactName by rememberSaveable(existing?.id) { mutableStateOf(existing?.additionalContactName ?: "") }
    var additionalContactPhone by rememberSaveable(existing?.id) { mutableStateOf(existing?.additionalContactPhone ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (existing == null) "Add Family Member" else "Edit Family & Emergency Details")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = memberName,
                    onValueChange = {
                        memberName = it
                        validationError = null
                    },
                    label = { Text("Family Member Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("family_name_input")
                )

                Text(
                    text = "Relationship",
                    style = MaterialTheme.typography.labelMedium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FamilyRelationships.all.forEach { rel ->
                        FilterChip(
                            selected = relationship == rel,
                            onClick = { relationship = rel },
                            label = { Text(rel) }
                        )
                    }
                }

                OutlinedTextField(
                    value = emergencyPhone,
                    onValueChange = {
                        emergencyPhone = it
                        validationError = null
                    },
                    label = { Text("Emergency Contact Number *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("family_phone_input")
                )

                OutlinedTextField(
                    value = alternativePhone,
                    onValueChange = {
                        alternativePhone = it
                        validationError = null
                    },
                    label = { Text("Alternative Contact Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("family_alt_phone_input")
                )

                OutlinedTextField(
                    value = residentialAddress,
                    onValueChange = { residentialAddress = it },
                    label = { Text("Residential Address") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("family_address_input")
                )

                OutlinedTextField(
                    value = additionalContactName,
                    onValueChange = { additionalContactName = it },
                    label = { Text("Additional Emergency Contact Person") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = additionalContactPhone,
                    onValueChange = {
                        additionalContactPhone = it
                        validationError = null
                    },
                    label = { Text("Additional Emergency Contact Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonAlert
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving,
                onClick = {
                    when {
                        memberName.trim().length < 2 -> {
                            validationError = "Please enter the family member's full name."
                        }
                        !ProfileRepository.isValidMobileNumber(emergencyPhone) -> {
                            validationError = "Enter a valid 10–15 digit emergency contact number."
                        }
                        alternativePhone.isNotBlank() && !ProfileRepository.isValidMobileNumber(alternativePhone) -> {
                            validationError = "Alternative contact number must be 10–15 digits."
                        }
                        additionalContactPhone.isNotBlank() && !ProfileRepository.isValidMobileNumber(additionalContactPhone) -> {
                            validationError = "Additional contact number must be 10–15 digits."
                        }
                        else -> {
                            onSave(
                                memberName,
                                relationship,
                                emergencyPhone,
                                alternativePhone,
                                residentialAddress,
                                additionalContactName,
                                additionalContactPhone
                            )
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                modifier = Modifier.testTag("save_family_contact_button")
            ) {
                Text("Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
