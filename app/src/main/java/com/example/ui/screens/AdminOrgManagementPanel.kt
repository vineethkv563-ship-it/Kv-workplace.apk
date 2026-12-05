package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AddBusiness
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.data.local.CompanyDeviceAssociationEntity
import com.example.data.local.CompanyDeviceStatus
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.example.data.repository.OrgLogoUrlValidator
import com.example.data.repository.OrgWizardDepartmentSpec
import com.example.data.repository.OrgWizardSettingsCodec
import com.example.data.repository.OrgWizardShiftSpec
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.OfficeCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianElevated
import java.io.File

/**
 * Super-Admin Organization Management Panel embedded on the Admin Dashboard.
 * Includes a 4-step Configuration Wizard (Identity & Logo, Default Shifts,
 * Initial Department Structure, Review & Launch), company list/search, logo updates,
 * and active status toggles synced with the backend API.
 */
@Composable
fun AdminOrgManagementPanel(
    actor: EmployeeEntity,
    companies: List<CompanyEntity>,
    allEmployees: List<EmployeeEntity>,
    companyDevices: List<CompanyDeviceAssociationEntity>,
    isBusy: Boolean,
    onGenerateCode: (String) -> String,
    onSyncOrganizations: () -> Unit,
    onLaunchOrganizationWizard: (
        name: String,
        code: String,
        logoUri: Uri?,
        logoUrl: String,
        address: String,
        contactPhone: String,
        geofenceRequired: Boolean,
        defaultShifts: List<OrgWizardShiftSpec>,
        departments: List<OrgWizardDepartmentSpec>,
        onCreated: () -> Unit
    ) -> Unit,
    onToggleCompanyActive: (CompanyEntity, Boolean) -> Unit,
    onUploadCompanyLogo: (CompanyEntity, Uri) -> Unit,
    onUpdateCompanyLogoUrl: (CompanyEntity, String) -> Unit = { _, _ -> },
    onUpdateCompanyCode: ((company: CompanyEntity, updatedName: String, updatedCode: String, onSaved: () -> Unit) -> Unit)? = null,
    onOpenFullManagement: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isSuperAdmin = actor.role == UserRole.ADMIN &&
        (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))

    if (!isSuperAdmin) {
        Box(modifier = modifier.testTag("admin_org_panel_denied")) {
            EmptyLedgerCard(
                icon = Icons.Outlined.Lock,
                title = "Super Admin Access Required",
                description = "Only Super Administrators can list, create, or change the active status of organizations."
            )
        }
        return
    }

    var showSetupWizard by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var editingLogoCompanyId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingLogoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var editingLogoUrlInput by rememberSaveable { mutableStateOf("") }
    var editingCodeCompanyId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingCodeNameInput by rememberSaveable { mutableStateOf("") }
    var editingCodeValueInput by rememberSaveable { mutableStateOf("") }

    val editingLogoUri = remember(editingLogoUriString) {
        editingLogoUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }
    val editingValidatedLogoUrl = remember(editingLogoUrlInput) {
        OrgLogoUrlValidator.validatePublicHttpsUrlOrNull(editingLogoUrlInput)
    }

    val existingCompanyLogoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            editingLogoUriString = uri.toString()
            editingLogoUrlInput = ""
        }
    }

    val activeCount = remember(companies) { companies.count { it.effectiveActive } }
    val filteredCompanies = remember(companies, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            companies
        } else {
            companies.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.companyCode.contains(q, ignoreCase = true) ||
                    it.address.contains(q, ignoreCase = true)
            }
        }
    }

    OfficeCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("admin_org_management_panel")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CobaltContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Business,
                            contentDescription = "Organization Management",
                            tint = CobaltPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Organization Management",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Super Admin • Multi-Company Setup & Control",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                StatusPill(
                    label = "$activeCount/${companies.size} Active",
                    containerColor = EmeraldSoft,
                    contentColor = EmeraldLive,
                    leadingDot = true
                )
            }

            // Action Toolbar Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = { showSetupWizard = !showSetupWizard },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("org_panel_add_toggle_button")
                ) {
                    Icon(
                        imageVector = if (showSetupWizard) Icons.Outlined.Close else Icons.Outlined.AddBusiness,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (showSetupWizard) "Close Setup Wizard" else "New Organization Wizard",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                IconButton(
                    onClick = onSyncOrganizations,
                    enabled = !isBusy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("org_panel_sync_button")
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Sync organizations with server",
                            tint = CobaltPrimary
                        )
                    }
                }
            }

            // 4-Step Guided Organization Configuration Wizard
            AnimatedVisibility(
                visible = showSetupWizard,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                AdminOrgSetupWizard(
                    isBusy = isBusy,
                    onGenerateCode = onGenerateCode,
                    onCancel = { showSetupWizard = false },
                    onLaunchOrganization = { name, code, logoUri, logoUrl, addr, phone, geofence, shifts, depts, onReset ->
                        onLaunchOrganizationWizard(
                            name,
                            code,
                            logoUri,
                            logoUrl,
                            addr,
                            phone,
                            geofence,
                            shifts,
                            depts
                        ) {
                            onReset()
                            showSetupWizard = false
                        }
                    }
                )
            }

            // Search Box when more than 3 organizations exist
            if (companies.size > 3) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filter by company name or code") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = "Search companies"
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear search"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("org_panel_search_input")
                )
            }

            // Existing Companies List
            if (filteredCompanies.isEmpty()) {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Business,
                    title = if (companies.isEmpty()) "No Organizations Registered" else "No Matching Companies",
                    description = if (companies.isEmpty()) {
                        "Launch the New Organization Wizard to configure your first tenant with shifts and departments."
                    } else {
                        "Try a different name or company code."
                    }
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    filteredCompanies.forEach { company ->
                        val staffCount = remember(allEmployees, company.id, company.name) {
                            allEmployees.count { emp ->
                                emp.role != UserRole.ADMIN && (
                                    emp.companyId == company.id ||
                                        emp.companyName.equals(company.name, ignoreCase = true)
                                    )
                            }
                        }
                        val activeDeviceCount = remember(companyDevices, company.id) {
                            companyDevices.count {
                                it.companyId == company.id && it.status == CompanyDeviceStatus.ACTIVE
                            }
                        }
                        val wizardSummary = remember(company.settingsJson) {
                            OrgWizardSettingsCodec.decode(company.settingsJson)
                        }

                        AdminOrgRowItem(
                            company = company,
                            staffCount = staffCount,
                            activeDeviceCount = activeDeviceCount,
                            shiftCount = wizardSummary.defaultShifts.size,
                            departmentCount = wizardSummary.departments.size,
                            isBusy = isBusy,
                            onToggleActive = { checked -> onToggleCompanyActive(company, checked) },
                            onEditCodeClick = if (onUpdateCompanyCode != null) {
                                {
                                    editingCodeCompanyId = company.id
                                    editingCodeNameInput = company.name
                                    editingCodeValueInput = company.companyCode
                                }
                            } else null,
                            onUpdateLogoClick = {
                                editingLogoCompanyId = company.id
                                editingLogoUriString = null
                                editingLogoUrlInput = if (company.logoPath.startsWith("https://", ignoreCase = true)) {
                                    company.logoPath
                                } else ""
                            }
                        )
                    }
                }
            }

            // Optional Footer Link to Full Device & Settings Management
            if (onOpenFullManagement != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                TextButton(
                    onClick = onOpenFullManagement,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("org_panel_open_full_management_button")
                ) {
                    Text(
                        text = "Open Devices, Access Revocation & Advanced Settings",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }

    // Live Logo Preview & Update Dialog for Existing Companies
    val editingCompany = remember(companies, editingLogoCompanyId) {
        editingLogoCompanyId?.let { id -> companies.firstOrNull { it.id == id } }
    }
    if (editingCompany != null) {
        val currentLogoModel: Any? = remember(editingCompany.logoPath) {
            val trimmed = editingCompany.logoPath.trim()
            when {
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                trimmed.isNotBlank() -> File(trimmed).takeIf { it.exists() }
                else -> null
            }
        }
        val hasRawUrl = editingLogoUrlInput.trim().isNotEmpty()
        val canSave = !isBusy && (
            editingLogoUri != null ||
                editingValidatedLogoUrl != null ||
                (!hasRawUrl && editingCompany.logoPath.isNotBlank())
            )
        AlertDialog(
            onDismissRequest = { editingLogoCompanyId = null },
            title = { Text("Update Logo • ${editingCompany.name}") },
            text = {
                CompanyLogoUploadAndPreviewCard(
                    companyName = editingCompany.name,
                    selectedLogoUri = editingLogoUri,
                    logoUrlInput = editingLogoUrlInput,
                    validatedLogoUrl = editingValidatedLogoUrl,
                    onLogoUrlChange = { url ->
                        editingLogoUrlInput = url
                        if (url.trim().isNotEmpty()) editingLogoUriString = null
                    },
                    onPickLogo = {
                        existingCompanyLogoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onClearLogo = {
                        editingLogoUriString = null
                        editingLogoUrlInput = ""
                    },
                    existingLogoModel = currentLogoModel,
                    modifier = Modifier.testTag("org_panel_logo_dialog")
                )
            },
            confirmButton = {
                Button(
                    enabled = canSave,
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    onClick = {
                        val uri = editingLogoUri
                        if (uri != null) {
                            onUploadCompanyLogo(editingCompany, uri)
                        } else {
                            onUpdateCompanyLogoUrl(editingCompany, editingValidatedLogoUrl.orEmpty())
                        }
                        editingLogoCompanyId = null
                    },
                    modifier = Modifier.testTag("org_panel_save_logo_button")
                ) {
                    Text("Save Logo")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingLogoCompanyId = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    val editingCodeCompany = remember(companies, editingCodeCompanyId) {
        editingCodeCompanyId?.let { id -> companies.firstOrNull { it.id == id } }
    }
    if (editingCodeCompany != null && onUpdateCompanyCode != null) {
        val cleanName = editingCodeNameInput.trim()
        val cleanCode = editingCodeValueInput.trim()
        val codeChanged = !cleanCode.equals(editingCodeCompany.companyCode, ignoreCase = true)
        AlertDialog(
            onDismissRequest = { editingCodeCompanyId = null },
            title = { Text("Edit Company Code • ${editingCodeCompany.companyCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editingCodeNameInput,
                        onValueChange = { editingCodeNameInput = it },
                        label = { Text("Official Company Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("org_panel_edit_name_input")
                    )
                    OutlinedTextField(
                        value = editingCodeValueInput,
                        onValueChange = { raw ->
                            editingCodeValueInput = raw.uppercase().filter { ch ->
                                ch.isLetterOrDigit() || ch == '-' || ch == '_'
                            }
                        },
                        label = { Text("Unique Company Code") },
                        placeholder = { Text("e.g. CARELONDTSS") },
                        isError = cleanCode.isNotEmpty() && cleanCode.length < 3,
                        supportingText = {
                            when {
                                cleanCode.length < 3 -> Text("Minimum 3 characters (letters, numbers, - or _).")
                                codeChanged -> Text("Changing from ${editingCodeCompany.companyCode} to $cleanCode updates verification & device bindings.")
                                else -> Text("Enter a new unique company code or tap the magic wand to generate one.")
                            }
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { editingCodeValueInput = onGenerateCode(editingCodeNameInput) },
                                modifier = Modifier.testTag("org_panel_generate_code_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoFixHigh,
                                    contentDescription = "Auto-generate unique company code"
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("org_panel_edit_code_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBusy && cleanName.length >= 2 && cleanCode.length >= 3,
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    onClick = {
                        onUpdateCompanyCode(editingCodeCompany, cleanName, cleanCode) {
                            editingCodeCompanyId = null
                        }
                    },
                    modifier = Modifier.testTag("org_panel_save_code_button")
                ) {
                    Text("Save Code")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingCodeCompanyId = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AdminOrgRowItem(
    company: CompanyEntity,
    staffCount: Int,
    activeDeviceCount: Int,
    shiftCount: Int,
    departmentCount: Int,
    isBusy: Boolean,
    onToggleActive: (Boolean) -> Unit,
    onEditCodeClick: (() -> Unit)? = null,
    onUpdateLogoClick: () -> Unit
) {
    val active = company.effectiveActive
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (active) MaterialTheme.colorScheme.outlineVariant else CrimsonAlert.copy(alpha = 0.35f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("org_panel_row_${company.companyCode}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OrgLogoThumb(
                companyName = company.name,
                logoPath = company.logoPath,
                sizeDp = 46
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = company.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    StatusPill(
                        label = if (active) "ACTIVE" else "INACTIVE",
                        containerColor = if (active) EmeraldSoft else CrimsonSoft,
                        contentColor = if (active) EmeraldLive else CrimsonAlert,
                        leadingDot = active
                    )
                }

                Text(
                    text = company.companyCode,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = CobaltPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Groups,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "$staffCount staff",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Devices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "$activeDeviceCount devices",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (shiftCount > 0 || departmentCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (shiftCount > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    tint = CobaltPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "$shiftCount shifts",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CobaltPrimary
                                )
                            }
                        }
                        if (departmentCount > 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AccountTree,
                                    contentDescription = null,
                                    tint = EmeraldLive,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "$departmentCount depts",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldLive
                                )
                            }
                        }
                    }
                }
            }

            if (onEditCodeClick != null) {
                IconButton(
                    onClick = onEditCodeClick,
                    enabled = !isBusy,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("org_panel_edit_code_${company.companyCode}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Edit company code for ${company.name}",
                        tint = CobaltPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            IconButton(
                onClick = onUpdateLogoClick,
                enabled = !isBusy,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("org_panel_update_logo_${company.companyCode}")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Image,
                    contentDescription = "Update logo for ${company.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            Switch(
                checked = active,
                enabled = !isBusy,
                onCheckedChange = onToggleActive,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = EmeraldLive
                ),
                modifier = Modifier
                    .semantics {
                        contentDescription = "Toggle active status for ${company.name}"
                    }
                    .testTag("org_panel_active_switch_${company.companyCode}")
            )
        }
    }
}

@Composable
private fun OrgLogoThumb(
    companyName: String,
    logoPath: String,
    sizeDp: Int = 46
) {
    val logoModel: Any? = remember(logoPath) {
        val trimmed = logoPath.trim()
        when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.isNotBlank() -> File(trimmed).takeIf { it.exists() }
            else -> null
        }
    }

    val initials = remember(companyName) {
        companyName
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "CO" }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.35f)),
        modifier = Modifier.size(sizeDp.dp)
    ) {
        if (logoModel != null) {
            SubcomposeAsyncImage(
                model = logoModel,
                contentDescription = "$companyName logo",
                contentScale = ContentScale.Crop,
                loading = {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = CobaltBright, modifier = Modifier.size(16.dp))
                    }
                },
                error = {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.titleSmall,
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
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = CobaltBright
                )
            }
        }
    }
}
