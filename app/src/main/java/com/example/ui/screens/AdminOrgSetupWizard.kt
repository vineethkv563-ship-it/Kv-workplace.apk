package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.data.repository.OrgLogoUrlValidator
import com.example.data.repository.OrgWizardDepartmentSpec
import com.example.data.repository.OrgWizardShiftSpec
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
import com.example.ui.theme.ObsidianElevated
import java.util.Locale

private val SHIFT_PRESETS = listOf(
    OrgWizardShiftSpec("A", "Morning Shift", "06:00", "14:00"),
    OrgWizardShiftSpec("B", "Afternoon Shift", "14:00", "22:00"),
    OrgWizardShiftSpec("C", "Night Shift", "22:00", "06:00"),
    OrgWizardShiftSpec("G", "General Shift", "09:00", "18:00")
)

private val DEPARTMENT_PRESETS = listOf(
    OrgWizardDepartmentSpec("Housekeeping", "Facility Operations", "Floors, restrooms & workspace hygiene", "A"),
    OrgWizardDepartmentSpec("Facility Operations", "Operations", "Site supervision & shift dispatch", "A"),
    OrgWizardDepartmentSpec("Pantry & Hospitality", "Workplace Services", "Pantry, dining & break zones", "A"),
    OrgWizardDepartmentSpec("Security", "Site Safety", "Entry gates & visitor patrol", "B"),
    OrgWizardDepartmentSpec("Maintenance", "Technical Services", "Electrical, HVAC & repairs", "G"),
    OrgWizardDepartmentSpec("Administration", "Corporate", "HR, attendance & compliance", "G")
)

private val TIME_24H_REGEX = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")

/**
 * 4-Step Guided Organization Setup Wizard for Super Admins:
 * Step 1: Identity & Logo (Name, Unique Code, Logo, Location, Geofence)
 * Step 2: Default Shifts (Toggle starter templates or add custom 24h shift windows)
 * Step 3: Initial Department Structure (Presets + custom departments with division & default shift)
 * Step 4: Review & Launch Organization
 */
@Composable
fun AdminOrgSetupWizard(
    isBusy: Boolean,
    onGenerateCode: (String) -> String,
    onCancel: () -> Unit,
    onLaunchOrganization: (
        name: String,
        code: String,
        logoUri: Uri?,
        logoUrl: String,
        address: String,
        contactPhone: String,
        geofenceRequired: Boolean,
        defaultShifts: List<OrgWizardShiftSpec>,
        departments: List<OrgWizardDepartmentSpec>,
        onSuccess: () -> Unit
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var stepError by rememberSaveable { mutableStateOf<String?>(null) }

    // Step 1 state
    var companyName by rememberSaveable { mutableStateOf("") }
    var companyCode by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var contactPhone by rememberSaveable { mutableStateOf("") }
    var geofenceRequired by rememberSaveable { mutableStateOf(true) }
    var selectedLogoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var logoUrlInput by rememberSaveable { mutableStateOf("") }

    val selectedLogoUri = remember(selectedLogoUriString) {
        selectedLogoUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }
    val validatedLogoUrl = remember(logoUrlInput) {
        OrgLogoUrlValidator.validatePublicHttpsUrlOrNull(logoUrlInput)
    }

    // Step 2 state (pre-populated with standard A/B/C starter shifts)
    var shifts by remember { mutableStateOf(SHIFT_PRESETS.take(3)) }
    var customShiftCode by rememberSaveable { mutableStateOf("") }
    var customShiftName by rememberSaveable { mutableStateOf("") }
    var customShiftStart by rememberSaveable { mutableStateOf("08:00") }
    var customShiftEnd by rememberSaveable { mutableStateOf("17:00") }

    // Step 3 state (pre-populated with 3 core facility departments)
    var departments by remember { mutableStateOf(DEPARTMENT_PRESETS.take(3)) }
    var customDeptName by rememberSaveable { mutableStateOf("") }
    var customDeptGroup by rememberSaveable { mutableStateOf("") }
    var customDeptShift by rememberSaveable { mutableStateOf("A") }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedLogoUriString = uri.toString()
            logoUrlInput = ""
            stepError = null
        }
    }

    val stepLabels = listOf("Identity", "Shifts", "Departments", "Review")

    fun validateCurrentStep(): Boolean {
        stepError = null
        return when (stepIndex) {
            0 -> {
                val cleanName = companyName.trim()
                val cleanCode = companyCode.trim()
                val rawUrl = logoUrlInput.trim()
                when {
                    cleanName.length < 2 -> {
                        stepError = "Enter an official company name (at least 2 characters)."
                        false
                    }
                    cleanCode.isNotEmpty() && cleanCode.length < 3 -> {
                        stepError = "Company code must be at least 3 characters (or leave blank to auto-generate)."
                        false
                    }
                    selectedLogoUri == null && rawUrl.isNotEmpty() && validatedLogoUrl == null -> {
                        stepError = "Logo URL must be a valid public https:// image address."
                        false
                    }
                    else -> {
                        if (cleanCode.isEmpty()) {
                            companyCode = onGenerateCode(cleanName)
                        }
                        true
                    }
                }
            }
            1 -> {
                if (shifts.isEmpty()) {
                    stepError = "Configure at least 1 default shift for the organization."
                    false
                } else true
            }
            2 -> {
                if (departments.isEmpty()) {
                    stepError = "Add at least 1 initial department to establish the organization structure."
                    false
                } else true
            }
            else -> true
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.30f)),
        tonalElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("org_setup_wizard")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Obsidian Stepper Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.horizontalGradient(listOf(ObsidianDeep, Color(0xFF142442))))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ORGANIZATION SETUP WIZARD",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = CobaltBright
                            )
                            Text(
                                text = "Step ${stepIndex + 1} of 4 • ${stepLabels[stepIndex]}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = IceText
                            )
                        }
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("wizard_cancel_button")
                        ) {
                            Text("Cancel", color = IceMuted)
                        }
                    }

                    LinearProgressIndicator(
                        progress = { (stepIndex + 1) / 4f },
                        color = EmeraldLive,
                        trackColor = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp))
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        stepLabels.forEachIndexed { idx, label ->
                            val isDone = idx < stepIndex
                            val isCurrent = idx == stepIndex
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = isDone) {
                                        stepError = null
                                        stepIndex = idx
                                    }
                                    .padding(vertical = 4.dp, horizontal = 4.dp)
                                    .testTag("wizard_step_pill_$idx")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isDone -> EmeraldLive
                                                isCurrent -> CobaltPrimary
                                                else -> Color.White.copy(alpha = 0.14f)
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isDone) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = "Completed",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCurrent || isDone) IceText else IceMuted,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Step Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (stepError != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CrimsonSoft,
                        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wizard_error_banner")
                    ) {
                        Text(
                            text = stepError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonAlert,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                AnimatedContent(
                    targetState = stepIndex,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "org_wizard_step"
                ) { activeStep ->
                    when (activeStep) {
                        0 -> WizardStepIdentity(
                            companyName = companyName,
                            onCompanyNameChange = { companyName = it; stepError = null },
                            companyCode = companyCode,
                            onCompanyCodeChange = { raw ->
                                companyCode = raw.uppercase(Locale.US)
                                    .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                                    .take(24)
                                stepError = null
                            },
                            onAutoGenerateCode = {
                                companyCode = onGenerateCode(companyName.ifBlank { "ORG" })
                                stepError = null
                            },
                            address = address,
                            onAddressChange = { address = it },
                            contactPhone = contactPhone,
                            onContactPhoneChange = { contactPhone = it.take(24) },
                            geofenceRequired = geofenceRequired,
                            onGeofenceToggle = { geofenceRequired = it },
                            selectedLogoUri = selectedLogoUri,
                            logoUrl = logoUrlInput,
                            validatedLogoUrl = validatedLogoUrl,
                            onLogoUrlChange = { url ->
                                logoUrlInput = url
                                if (url.trim().isNotEmpty()) {
                                    selectedLogoUriString = null
                                }
                                stepError = null
                            },
                            onPickLogo = {
                                logoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onClearLogo = {
                                selectedLogoUriString = null
                                logoUrlInput = ""
                                stepError = null
                            }
                        )

                        1 -> WizardStepDefaultShifts(
                            shifts = shifts,
                            onTogglePreset = { preset ->
                                val exists = shifts.any { it.code.equals(preset.code, ignoreCase = true) }
                                shifts = if (exists) {
                                    shifts.filterNot { it.code.equals(preset.code, ignoreCase = true) }
                                } else {
                                    shifts + preset
                                }
                                stepError = null
                            },
                            onRemoveShift = { code ->
                                shifts = shifts.filterNot { it.code.equals(code, ignoreCase = true) }
                            },
                            customCode = customShiftCode,
                            onCustomCodeChange = { raw ->
                                customShiftCode = raw.uppercase(Locale.US)
                                    .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                                    .take(8)
                            },
                            customName = customShiftName,
                            onCustomNameChange = { customShiftName = it.take(40) },
                            customStart = customShiftStart,
                            onCustomStartChange = { customShiftStart = it.take(5) },
                            customEnd = customShiftEnd,
                            onCustomEndChange = { customShiftEnd = it.take(5) },
                            onAddCustomShift = {
                                val code = customShiftCode.trim().uppercase(Locale.US)
                                val name = customShiftName.trim()
                                val start = customShiftStart.trim()
                                val end = customShiftEnd.trim()
                                when {
                                    code.isEmpty() || name.length < 2 ->
                                        stepError = "Enter a shift code (e.g. D1) and shift name."
                                    !TIME_24H_REGEX.matches(start) || !TIME_24H_REGEX.matches(end) ->
                                        stepError = "Use 24-hour HH:mm format for start and end times (e.g. 08:00)."
                                    shifts.any { it.code.equals(code, ignoreCase = true) } ->
                                        stepError = "Shift code '$code' is already added."
                                    shifts.size >= 20 ->
                                        stepError = "Maximum 20 default shifts allowed."
                                    else -> {
                                        shifts = shifts + OrgWizardShiftSpec(code, name, start, end)
                                        customShiftCode = ""
                                        customShiftName = ""
                                        stepError = null
                                    }
                                }
                            }
                        )

                        2 -> WizardStepDepartments(
                            departments = departments,
                            availableShifts = shifts,
                            onTogglePreset = { preset ->
                                val exists = departments.any { it.name.equals(preset.name, ignoreCase = true) }
                                departments = if (exists) {
                                    departments.filterNot { it.name.equals(preset.name, ignoreCase = true) }
                                } else {
                                    val fallbackShift = shifts.firstOrNull()?.code.orEmpty()
                                    val shiftCode = if (shifts.any { it.code == preset.defaultShiftCode }) {
                                        preset.defaultShiftCode
                                    } else fallbackShift
                                    departments + preset.copy(defaultShiftCode = shiftCode)
                                }
                                stepError = null
                            },
                            onRemoveDepartment = { name ->
                                departments = departments.filterNot { it.name.equals(name, ignoreCase = true) }
                            },
                            onCycleDepartmentShift = { deptName ->
                                if (shifts.isNotEmpty()) {
                                    departments = departments.map { dep ->
                                        if (!dep.name.equals(deptName, ignoreCase = true)) dep
                                        else {
                                            val currIdx = shifts.indexOfFirst { it.code == dep.defaultShiftCode }
                                            val nextShift = shifts[(currIdx + 1) % shifts.size].code
                                            dep.copy(defaultShiftCode = nextShift)
                                        }
                                    }
                                }
                            },
                            customDeptName = customDeptName,
                            onCustomDeptNameChange = { customDeptName = it.take(60) },
                            customDeptGroup = customDeptGroup,
                            onCustomDeptGroupChange = { customDeptGroup = it.take(60) },
                            customDeptShift = customDeptShift,
                            onCustomDeptShiftChange = { customDeptShift = it },
                            onAddCustomDepartment = {
                                val cleanName = customDeptName.trim()
                                when {
                                    cleanName.length < 2 ->
                                        stepError = "Enter a department name (at least 2 characters)."
                                    departments.any { it.name.equals(cleanName, ignoreCase = true) } ->
                                        stepError = "Department '$cleanName' is already added."
                                    departments.size >= 40 ->
                                        stepError = "Maximum 40 initial departments allowed."
                                    else -> {
                                        val validShift = shifts.firstOrNull { it.code == customDeptShift }?.code
                                            ?: shifts.firstOrNull()?.code.orEmpty()
                                        departments = departments + OrgWizardDepartmentSpec(
                                            name = cleanName,
                                            parentGroup = customDeptGroup.trim(),
                                            defaultShiftCode = validShift
                                        )
                                        customDeptName = ""
                                        customDeptGroup = ""
                                        stepError = null
                                    }
                                }
                            }
                        )

                        else -> WizardStepReview(
                            companyName = companyName.trim(),
                            companyCode = companyCode.trim(),
                            address = address.trim(),
                            contactPhone = contactPhone.trim(),
                            geofenceRequired = geofenceRequired,
                            selectedLogoUri = selectedLogoUri,
                            logoUrl = validatedLogoUrl.orEmpty(),
                            shifts = shifts,
                            departments = departments
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Wizard Footer Navigation
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (stepIndex > 0) {
                        OutlinedButton(
                            onClick = {
                                stepError = null
                                stepIndex -= 1
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("wizard_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Back")
                        }
                    }

                    if (stepIndex < 3) {
                        Button(
                            onClick = {
                                if (validateCurrentStep()) {
                                    stepIndex += 1
                                }
                            },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("wizard_next_button")
                        ) {
                            Text(
                                text = when (stepIndex) {
                                    0 -> "Next: Default Shifts"
                                    1 -> "Next: Departments"
                                    else -> "Next: Review & Launch"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                val resolvedCode = companyCode.ifBlank { onGenerateCode(companyName) }
                                onLaunchOrganization(
                                    companyName.trim(),
                                    resolvedCode,
                                    selectedLogoUri,
                                    if (selectedLogoUri == null) validatedLogoUrl.orEmpty() else "",
                                    address.trim(),
                                    contactPhone.trim(),
                                    geofenceRequired,
                                    shifts,
                                    departments
                                ) {
                                    stepIndex = 0
                                    companyName = ""
                                    companyCode = ""
                                    address = ""
                                    contactPhone = ""
                                    geofenceRequired = true
                                    selectedLogoUriString = null
                                    logoUrlInput = ""
                                    shifts = SHIFT_PRESETS.take(3)
                                    departments = DEPARTMENT_PRESETS.take(3)
                                    stepError = null
                                }
                            },
                            enabled = !isBusy && companyName.trim().length >= 2,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("wizard_launch_org_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Provisioning...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.RocketLaunch,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Launch Organization", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardStepIdentity(
    companyName: String,
    onCompanyNameChange: (String) -> Unit,
    companyCode: String,
    onCompanyCodeChange: (String) -> Unit,
    onAutoGenerateCode: () -> Unit,
    address: String,
    onAddressChange: (String) -> Unit,
    contactPhone: String,
    onContactPhoneChange: (String) -> Unit,
    geofenceRequired: Boolean,
    onGeofenceToggle: (Boolean) -> Unit,
    selectedLogoUri: Uri?,
    logoUrl: String,
    validatedLogoUrl: String?,
    onLogoUrlChange: (String) -> Unit,
    onPickLogo: () -> Unit,
    onClearLogo: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Define the official tenant identity, unique login code, and brand emblem.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = companyName,
            onValueChange = onCompanyNameChange,
            label = { Text("Official Company Name *") },
            placeholder = { Text("e.g. Apex Facility Services") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("wizard_name_input")
        )

        OutlinedTextField(
            value = companyCode,
            onValueChange = onCompanyCodeChange,
            label = { Text("Unique Company Code") },
            placeholder = { Text("Auto-generated if left blank") },
            singleLine = true,
            trailingIcon = {
                IconButton(
                    onClick = onAutoGenerateCode,
                    modifier = Modifier.testTag("wizard_auto_code_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoFixHigh,
                        contentDescription = "Auto-generate company code",
                        tint = CobaltPrimary
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("wizard_code_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = address,
                onValueChange = onAddressChange,
                label = { Text("Primary Site (Optional)") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("wizard_address_input")
            )
            OutlinedTextField(
                value = contactPhone,
                onValueChange = onContactPhoneChange,
                label = { Text("Contact (Optional)") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("wizard_phone_input")
            )
        }

        // Logo Upload + HTTPS URL + Live Thumbnail Preview Card
        CompanyLogoUploadAndPreviewCard(
            companyName = companyName,
            selectedLogoUri = selectedLogoUri,
            logoUrlInput = logoUrl,
            validatedLogoUrl = validatedLogoUrl,
            onLogoUrlChange = onLogoUrlChange,
            onPickLogo = onPickLogo,
            onClearLogo = onClearLogo
        )

        // Geofence Enforcement Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Require Site Geofence for Shift Punch-In",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Staff must be inside the assigned office perimeter to clock in",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = geofenceRequired,
                onCheckedChange = onGeofenceToggle,
                modifier = Modifier.testTag("wizard_geofence_switch")
            )
        }
    }
}

/**
 * Reusable Logo Upload / HTTPS URL Input & Live Thumbnail Preview Card.
 * Displays an instant thumbnail preview with loading and error states whenever a logo
 * image is uploaded or a public https:// logo URL is entered.
 */
@Composable
fun CompanyLogoUploadAndPreviewCard(
    companyName: String,
    selectedLogoUri: Uri?,
    logoUrlInput: String,
    validatedLogoUrl: String?,
    onLogoUrlChange: (String) -> Unit,
    onPickLogo: () -> Unit,
    onClearLogo: () -> Unit,
    existingLogoModel: Any? = null,
    modifier: Modifier = Modifier
) {
    val hasRawUrl = logoUrlInput.trim().isNotEmpty()
    val urlInvalid = selectedLogoUri == null && hasRawUrl && validatedLogoUrl == null
    val previewModel: Any? = selectedLogoUri ?: validatedLogoUrl ?: existingLogoModel

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                urlInvalid -> CrimsonAlert.copy(alpha = 0.45f)
                previewModel != null -> EmeraldLive.copy(alpha = 0.40f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("wizard_logo_preview_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live 64dp Thumbnail Preview
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianElevated,
                    border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .size(64.dp)
                        .testTag("wizard_logo_thumbnail")
                ) {
                    if (previewModel != null) {
                        SubcomposeAsyncImage(
                            model = previewModel,
                            contentDescription = "Company logo thumbnail preview",
                            contentScale = ContentScale.Crop,
                            loading = {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = CobaltBright,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            },
                            error = {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(CrimsonSoft)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.BrokenImage,
                                        contentDescription = "Logo preview failed to load",
                                        tint = CrimsonAlert,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = "No logo selected",
                                tint = CobaltBright,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Logo Preview",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        StatusPill(
                            label = when {
                                selectedLogoUri != null -> "UPLOADED"
                                validatedLogoUrl != null -> "HTTPS URL"
                                urlInvalid -> "INVALID URL"
                                existingLogoModel != null -> "CURRENT"
                                else -> "OPTIONAL"
                            },
                            containerColor = when {
                                urlInvalid -> CrimsonSoft
                                selectedLogoUri != null || validatedLogoUrl != null -> EmeraldSoft
                                else -> CobaltContainer
                            },
                            contentColor = when {
                                urlInvalid -> CrimsonAlert
                                selectedLogoUri != null || validatedLogoUrl != null -> EmeraldLive
                                else -> CobaltPrimary
                            }
                        )
                    }
                    Text(
                        text = when {
                            selectedLogoUri != null -> "Previewing uploaded image for ${companyName.ifBlank { "new organization" }}."
                            validatedLogoUrl != null -> "Previewing remote HTTPS logo image."
                            urlInvalid -> "Enter a valid public https:// image URL."
                            else -> "Upload a PNG/JPG/WebP image or paste an https:// logo URL."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (urlInvalid) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Upload Button + Clear Action
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPickLogo,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("wizard_pick_logo_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Upload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (selectedLogoUri != null) "Change Uploaded Image" else "Upload Logo Image")
                }

                if (selectedLogoUri != null || hasRawUrl) {
                    TextButton(
                        onClick = onClearLogo,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("wizard_clear_logo_button")
                    ) {
                        Text("Clear")
                    }
                }
            }

            // Or Logo HTTPS URL Input
            OutlinedTextField(
                value = logoUrlInput,
                onValueChange = onLogoUrlChange,
                label = { Text("Or Enter Logo HTTPS URL") },
                placeholder = { Text("https://example.com/company-logo.png") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Link,
                        contentDescription = "Logo URL"
                    )
                },
                trailingIcon = {
                    if (hasRawUrl) {
                        IconButton(onClick = { onLogoUrlChange("") }) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Clear logo URL"
                            )
                        }
                    }
                },
                isError = urlInvalid,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wizard_logo_url_input")
            )
        }
    }
}

@Composable
private fun WizardStepDefaultShifts(
    shifts: List<OrgWizardShiftSpec>,
    onTogglePreset: (OrgWizardShiftSpec) -> Unit,
    onRemoveShift: (String) -> Unit,
    customCode: String,
    onCustomCodeChange: (String) -> Unit,
    customName: String,
    onCustomNameChange: (String) -> Unit,
    customStart: String,
    onCustomStartChange: (String) -> Unit,
    customEnd: String,
    onCustomEndChange: (String) -> Unit,
    onAddCustomShift: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Select starter shifts or define custom 24-hour shift windows for rosters & attendance.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Starter shift preset chips
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SHIFT_PRESETS.forEach { preset ->
                val selected = shifts.any { it.code.equals(preset.code, ignoreCase = true) }
                FilterChip(
                    selected = selected,
                    onClick = { onTogglePreset(preset) },
                    label = { Text("${preset.code} • ${preset.startTime}–${preset.endTime}") },
                    modifier = Modifier.testTag("wizard_shift_preset_${preset.code}")
                )
            }
        }

        // Active configured shifts list
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shifts.forEach { sh ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatusPill(
                            label = sh.code,
                            containerColor = CobaltContainer,
                            contentColor = CobaltPrimary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sh.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${sh.startTime} – ${sh.endTime}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onRemoveShift(sh.code) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("wizard_remove_shift_${sh.code}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove shift ${sh.displayName}",
                                tint = CrimsonAlert
                            )
                        }
                    }
                }
            }
        }

        // Add Custom Shift box
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Add Custom Shift",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = CobaltPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customCode,
                        onValueChange = onCustomCodeChange,
                        label = { Text("Code") },
                        placeholder = { Text("D1") },
                        singleLine = true,
                        modifier = Modifier
                            .width(96.dp)
                            .testTag("wizard_custom_shift_code")
                    )
                    OutlinedTextField(
                        value = customName,
                        onValueChange = onCustomNameChange,
                        label = { Text("Shift Name") },
                        placeholder = { Text("Split / Mid Shift") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wizard_custom_shift_name")
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customStart,
                        onValueChange = onCustomStartChange,
                        label = { Text("Start") },
                        placeholder = { Text("08:00") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wizard_custom_shift_start")
                    )
                    OutlinedTextField(
                        value = customEnd,
                        onValueChange = onCustomEndChange,
                        label = { Text("End") },
                        placeholder = { Text("17:00") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wizard_custom_shift_end")
                    )
                    OutlinedButton(
                        onClick = onAddCustomShift,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("wizard_add_custom_shift_button")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardStepDepartments(
    departments: List<OrgWizardDepartmentSpec>,
    availableShifts: List<OrgWizardShiftSpec>,
    onTogglePreset: (OrgWizardDepartmentSpec) -> Unit,
    onRemoveDepartment: (String) -> Unit,
    onCycleDepartmentShift: (String) -> Unit,
    customDeptName: String,
    onCustomDeptNameChange: (String) -> Unit,
    customDeptGroup: String,
    onCustomDeptGroupChange: (String) -> Unit,
    customDeptShift: String,
    onCustomDeptShiftChange: (String) -> Unit,
    onAddCustomDepartment: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Choose initial departments and link each to a division and default shift.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Preset Department Chips
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DEPARTMENT_PRESETS.forEach { preset ->
                val selected = departments.any { it.name.equals(preset.name, ignoreCase = true) }
                FilterChip(
                    selected = selected,
                    onClick = { onTogglePreset(preset) },
                    label = { Text(preset.name) },
                    modifier = Modifier.testTag("wizard_dept_preset_${preset.name}")
                )
            }
        }

        // Configured Departments List
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            departments.forEach { dep ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccountTree,
                            contentDescription = null,
                            tint = EmeraldLive,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dep.name,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (dep.parentGroup.isNotBlank()) {
                                Text(
                                    text = "Division: ${dep.parentGroup}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (availableShifts.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(99.dp),
                                color = CobaltContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .clickable { onCycleDepartmentShift(dep.name) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Shift ${dep.defaultShiftCode.ifBlank { availableShifts.first().code }}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CobaltPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        IconButton(
                            onClick = { onRemoveDepartment(dep.name) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("wizard_remove_dept_${dep.name}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove department ${dep.name}",
                                tint = CrimsonAlert
                            )
                        }
                    }
                }
            }
        }

        // Custom Department Box
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Add Custom Department",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = CobaltPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customDeptName,
                        onValueChange = onCustomDeptNameChange,
                        label = { Text("Department Name") },
                        placeholder = { Text("e.g. MEP Engineering") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wizard_custom_dept_name")
                    )
                    OutlinedTextField(
                        value = customDeptGroup,
                        onValueChange = onCustomDeptGroupChange,
                        label = { Text("Division / Unit") },
                        placeholder = { Text("Operations") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wizard_custom_dept_group")
                    )
                }
                if (availableShifts.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Default shift:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        availableShifts.forEach { sh ->
                            FilterChip(
                                selected = customDeptShift == sh.code,
                                onClick = { onCustomDeptShiftChange(sh.code) },
                                label = { Text(sh.code) }
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = onAddCustomDepartment,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("wizard_add_custom_dept_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Department")
                }
            }
        }
    }
}

@Composable
private fun WizardStepReview(
    companyName: String,
    companyCode: String,
    address: String,
    contactPhone: String,
    geofenceRequired: Boolean,
    selectedLogoUri: Uri?,
    logoUrl: String,
    shifts: List<OrgWizardShiftSpec>,
    departments: List<OrgWizardDepartmentSpec>
) {
    val reviewLogoModel: Any? = selectedLogoUri ?: logoUrl.takeIf { it.isNotBlank() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Review organization metadata, shifts, and department hierarchy before launch.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Identity Summary
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ObsidianElevated,
                    modifier = Modifier.size(54.dp)
                ) {
                    val initials = companyName.split(" ")
                        .filter { it.isNotBlank() }
                        .take(2)
                        .joinToString("") { it.first().uppercaseChar().toString() }
                        .ifBlank { "CO" }
                    if (reviewLogoModel != null) {
                        SubcomposeAsyncImage(
                            model = reviewLogoModel,
                            contentDescription = "$companyName logo preview",
                            contentScale = ContentScale.Crop,
                            loading = {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                }
                            },
                            error = {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Text(
                                        text = initials,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = CobaltBright
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = initials,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = CobaltBright
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = companyName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "CODE: $companyCode",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = CobaltPrimary
                    )
                    val meta = listOfNotNull(
                        address.takeIf { it.isNotBlank() },
                        contactPhone.takeIf { it.isNotBlank() },
                        if (geofenceRequired) "Geofence On" else "Geofence Optional"
                    ).joinToString(" • ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Shifts Summary
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Outlined.Schedule, contentDescription = null, tint = CobaltPrimary, modifier = Modifier.size(16.dp))
                Text(
                    text = "Default Shifts (${shifts.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
            shifts.forEach { sh ->
                Text(
                    text = "• ${sh.code} — ${sh.displayName} (${sh.startTime}–${sh.endTime})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Departments Summary
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = EmeraldLive, modifier = Modifier.size(16.dp))
                Text(
                    text = "Initial Departments (${departments.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
            departments.forEach { dep ->
                val detail = listOfNotNull(
                    dep.parentGroup.takeIf { it.isNotBlank() },
                    dep.defaultShiftCode.takeIf { it.isNotBlank() }?.let { "Default Shift $it" }
                ).joinToString(" • ")
                Text(
                    text = if (detail.isNotBlank()) "• ${dep.name} ($detail)" else "• ${dep.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
