package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.PhonelinkLock
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.WorkOutline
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.net.Uri
import com.example.data.local.CompanyDeviceAssociationEntity
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.ShiftStatus
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceMode
import com.example.data.repository.OrgWizardDepartmentSpec
import com.example.data.repository.OrgWizardShiftSpec
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.TealTelemetry
import com.example.ui.viewmodel.OfficeOsUiState
import com.example.ui.viewmodel.WorkplaceModeUiState
import java.util.Locale

/**
 * Clean, Modern, Simple Admin Portal Dashboard:
 * - Prominent Duty Mode vs Festival Mode switcher (mutually exclusive, instant sync across portals)
 * - Multi-company selector for facility management company isolation
 * - Clear quick-action section buttons (Master Staff Excel, Duty Photos, Floors, Staff & Apps, Reports, Developer Settings)
 * - Clean non-technical KPIs (technical API/DPC/sync controls live exclusively inside Restricted Developer Settings)
 * - Live Supervisor & Daily Shift Roster monitoring
 */
@Composable
fun AdminOverviewTab(
    uiState: OfficeOsUiState,
    modeState: WorkplaceModeUiState,
    dailyRosters: List<com.example.data.local.DailyShiftRosterEntity>,
    selectedCompany: String,
    onSelectCompany: (String) -> Unit,
    onSwitchMode: (targetMode: String, festivalEventTitle: String) -> Unit,
    onToggleGlobalSupervisorPhotoAccess: (Boolean) -> Unit,
    onOpenDutyPhotos: () -> Unit,
    onOpenMasterExcel: () -> Unit,
    onOpenLocationAudit: () -> Unit = {},
    activeMovementAlertCount: Int = 0,
    onOpenMovementMonitoring: () -> Unit = {},
    pendingPasswordResetCount: Int = 0,
    onOpenAiChatbot: () -> Unit = {},
    onOpenOrgAndShifts: () -> Unit = {},
    onOpenPasswordsAndReset: () -> Unit = {},
    onOpenWeeklyRoster: () -> Unit = {},
    isSuperAdmin: Boolean = false,
    currentAdmin: EmployeeEntity? = null,
    registeredCompanies: List<CompanyEntity> = emptyList(),
    companyDevices: List<CompanyDeviceAssociationEntity> = emptyList(),
    isCompanyOpsBusy: Boolean = false,
    onGenerateCompanyCode: (String) -> String = { "" },
    onSyncOrganizations: () -> Unit = {},
    onAddOrganization: (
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
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    onToggleOrganizationActive: (CompanyEntity, Boolean) -> Unit = { _, _ -> },
    onUploadOrganizationLogo: (CompanyEntity, Uri) -> Unit = { _, _ -> },
    onUpdateOrganizationLogoUrl: (CompanyEntity, String) -> Unit = { _, _ -> },
    onUpdateOrganizationCode: ((CompanyEntity, String, String, () -> Unit) -> Unit)? = null,
    verifiedCompanyName: String = "",
    verifiedCompanyCode: String = "",
    registeredCompanyCount: Int = 0,
    activeBatteryAlertCount: Int = 0,
    onOpenCompanyManagement: () -> Unit = {},
    onOpenAdminAccountsManagement: () -> Unit = {},
    onOpenCentralBackup: () -> Unit = {},
    onOpenBatteryMonitoring: () -> Unit = {},
    onOpenDutyDeviceManagement: () -> Unit = {},
    onNavigateTab: (String) -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val companies = remember(uiState.allEmployees, registeredCompanies, isSuperAdmin) {
        if (!isSuperAdmin) {
            emptyList()
        } else {
            val fromEmployees = uiState.allEmployees
                .filter { it.role != UserRole.ADMIN }
                .map { it.companyName }
            val fromRegistry = registeredCompanies.map { it.name }
            listOf("ALL") + (fromEmployees + fromRegistry)
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
    }

    val effectiveSelectedCompany = if (isSuperAdmin) {
        selectedCompany
    } else {
        currentAdmin?.companyName?.ifBlank { verifiedCompanyName } ?: selectedCompany
    }

    val scopedEmployees = remember(uiState.allEmployees, effectiveSelectedCompany, isSuperAdmin, currentAdmin?.companyId) {
        uiState.allEmployees.filter { emp ->
            emp.role != UserRole.ADMIN && (
                effectiveSelectedCompany == "ALL" ||
                    (!isSuperAdmin && !currentAdmin?.companyId.isNullOrBlank() && emp.companyId == currentAdmin?.companyId) ||
                    emp.companyName.equals(effectiveSelectedCompany, ignoreCase = true)
                )
        }
    }
    val activeStaff = remember(scopedEmployees) {
        scopedEmployees.filter { it.role == UserRole.EMPLOYEE && it.isActive }
    }
    val supervisors = remember(scopedEmployees) {
        scopedEmployees.filter { it.role == UserRole.SUPERVISOR && it.isActive }
    }
    val scopedStaffIds = remember(scopedEmployees) { scopedEmployees.map { it.id }.toSet() }
    val scopedAttendance = remember(uiState.allAttendance, scopedStaffIds, effectiveSelectedCompany) {
        if (effectiveSelectedCompany == "ALL") uiState.allAttendance
        else uiState.allAttendance.filter { it.employeeId in scopedStaffIds }
    }
    val activeShifts = remember(scopedAttendance) {
        scopedAttendance.filter {
            it.status == ShiftStatus.ACTIVE || it.status == ShiftStatus.ON_BREAK
        }
    }
    val scopedDutyPhotos = remember(modeState.dutyPhotos, effectiveSelectedCompany) {
        if (effectiveSelectedCompany == "ALL") modeState.dutyPhotos
        else modeState.dutyPhotos.filter { it.companyName.equals(effectiveSelectedCompany, ignoreCase = true) }
    }
    val scopedRosters = remember(dailyRosters, effectiveSelectedCompany) {
        if (effectiveSelectedCompany == "ALL") dailyRosters
        else dailyRosters.filter { it.companyName.equals(effectiveSelectedCompany, ignoreCase = true) }
    }

    var showFestivalDialog by rememberSaveable { mutableStateOf(false) }
    var festivalTitleDraft by rememberSaveable {
        mutableStateOf(modeState.modeConfig.festivalEventTitle.ifBlank { "Annual Celebration & Festival" })
    }

    val isDutyMode = modeState.modeConfig.isDutyMode

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Clean Hero + Duty Mode / Festival Mode Admin Control Card
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ObsidianDeep,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                if (isDutyMode) listOf(ObsidianDeep, Color(0xFF142442))
                                else listOf(Color(0xFF2B1C0E), Color(0xFF42270E))
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ADMIN WORKPLACE MODE CONTROL",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isDutyMode) CobaltBright else AmberShift
                                )
                                Text(
                                    text = if (isDutyMode) "Duty Mode Active" else "Festival Mode Active",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IceText
                                )
                                Text(
                                    text = if (isDutyMode) {
                                        "Working hours • Official work photos only (stored in Duty Photos folder)"
                                    } else {
                                        "${modeState.modeConfig.festivalEventTitle.ifBlank { "Events & Celebrations" }} • Duty collection paused; personal photos stay private"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                            StatusPill(
                                label = if (isDutyMode) "DUTY" else "FESTIVAL",
                                containerColor = if (isDutyMode) Color(0xFF064E3B) else AmberSoft,
                                contentColor = if (isDutyMode) Color(0xFF34D399) else AmberShift,
                                leadingDot = true
                            )
                        }

                        // Mutually Exclusive Mode Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (!isDutyMode) {
                                        onSwitchMode(WorkplaceMode.DUTY, "")
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDutyMode) EmeraldLive else Color(0xFF1E293B),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("admin_enable_duty_mode_button")
                            ) {
                                Icon(Icons.Outlined.WorkOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Duty Mode")
                            }
                            Button(
                                onClick = {
                                    if (isDutyMode) {
                                        showFestivalDialog = true
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (!isDutyMode) AmberShift else Color(0xFF1E293B),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("admin_enable_festival_mode_button")
                            ) {
                                Icon(Icons.Outlined.Celebration, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Festival Mode")
                            }
                        }

                        // Instant Sync & Supervisor Duty Photo Access Row
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Supervisor Duty Photo Access",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = IceText
                                    )
                                    Text(
                                        text = if (modeState.modeConfig.supervisorDutyPhotoAccess) {
                                            "Permitted supervisors can view official Duty Photos"
                                        } else {
                                            "Restricted to Admin only (toggle or grant per-supervisor)"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IceMuted
                                    )
                                }
                                Switch(
                                    checked = modeState.modeConfig.supervisorDutyPhotoAccess,
                                    onCheckedChange = onToggleGlobalSupervisorPhotoAccess,
                                    modifier = Modifier.testTag("dashboard_supervisor_photo_access_switch")
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Multi-Company Isolation Filter Strip (Super Admin can inspect all tenants; Company Admins are strictly locked to their verified company)
        if (isSuperAdmin && companies.size > 2) {
            item {
                OfficeCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Business, contentDescription = null, tint = CobaltPrimary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Multi-Company Scope (Super Admin)",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        companies.forEach { comp ->
                            FilterChip(
                                selected = selectedCompany == comp,
                                onClick = { onSelectCompany(comp) },
                                label = { Text(if (comp == "ALL") "All Companies" else comp) }
                            )
                        }
                    }
                }
            }
        } else if (verifiedCompanyName.isNotBlank()) {
            item {
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Business, contentDescription = null, tint = EmeraldLive, modifier = Modifier.size(18.dp))
                            Column {
                                Text(
                                    text = verifiedCompanyName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Verified Company Scope • Code: $verifiedCompanyCode",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        StatusPill(
                            label = "ISOLATED",
                            containerColor = EmeraldSoft,
                            contentColor = EmeraldLive
                        )
                    }
                }
            }
        }

        // 3. Simple Admin Quick Actions Grid (Clear Labels & Buttons)
        item {
            SectionHeader(
                title = "Admin Quick Sections",
                subtitle = "Everything organized into simple, ready-to-use tools"
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AdminQuickTile(
                        title = "Master Staff Excel",
                        subtitle = "Template, Export & Import",
                        icon = Icons.Outlined.TableChart,
                        accent = CobaltPrimary,
                        testTag = "quick_action_master_excel",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenMasterExcel
                    )
                    AdminQuickTile(
                        title = "Duty Photos",
                        subtitle = "${scopedDutyPhotos.size} official photos",
                        icon = Icons.Outlined.PhotoCamera,
                        accent = EmeraldLive,
                        testTag = "quick_action_duty_photos",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenDutyPhotos
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AdminQuickTile(
                        title = "Floors & QR",
                        subtitle = "Zones & complaints",
                        icon = Icons.Outlined.CleaningServices,
                        accent = TealTelemetry,
                        testTag = "quick_action_floors",
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab("admin_housekeeping") }
                    )
                    AdminQuickTile(
                        title = "Staff & Apps",
                        subtitle = "Profiles & allowed apps",
                        icon = Icons.Outlined.Groups,
                        accent = AmberShift,
                        testTag = "quick_action_workforce",
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab("admin_workforce") }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AdminQuickTile(
                        title = "Reports & Audit",
                        subtitle = "Excel, PDF & history",
                        icon = Icons.Outlined.Assessment,
                        accent = CobaltPrimary,
                        testTag = "quick_action_reports",
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab("admin_reports") }
                    )
                    AdminQuickTile(
                        title = "Site Geofence",
                        subtitle = "Locations & GPS audit",
                        icon = Icons.Outlined.LocationOn,
                        accent = EmeraldLive,
                        testTag = "quick_action_location",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenLocationAudit
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AdminQuickTile(
                        title = "Movement Monitor",
                        subtitle = if (activeMovementAlertCount > 0) {
                            "$activeMovementAlertCount active alert(s)"
                        } else {
                            "15-min policy & alerts"
                        },
                        icon = Icons.Outlined.DirectionsWalk,
                        accent = if (activeMovementAlertCount > 0) Color(0xFFDC2626) else TealTelemetry,
                        testTag = "quick_action_movement_monitor",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenMovementMonitoring
                    )
                    if (isSuperAdmin) {
                        AdminQuickTile(
                            title = "Developer Settings",
                            subtitle = "Super Admin API, Sync & DPC",
                            icon = Icons.Outlined.DeveloperMode,
                            accent = MaterialTheme.colorScheme.onSurfaceVariant,
                            testTag = "quick_action_developer_settings",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenDeveloperSettings
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AdminQuickTile(
                        title = "AI Assistant",
                        subtitle = "Live DB reports & queries",
                        icon = Icons.Outlined.AutoAwesome,
                        accent = CobaltPrimary,
                        testTag = "quick_action_ai_chatbot",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenAiChatbot
                    )
                    AdminQuickTile(
                        title = "Org & Shifts",
                        subtitle = if (isSuperAdmin) "Companies, floors, shifts" else "Buildings, floors & shifts",
                        icon = Icons.Outlined.Business,
                        accent = EmeraldLive,
                        testTag = "quick_action_org_shifts",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenOrgAndShifts
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AdminQuickTile(
                        title = "Weekly Roster",
                        subtitle = "Office duty & Excel sync",
                        icon = Icons.Outlined.CalendarMonth,
                        accent = TealTelemetry,
                        testTag = "quick_action_weekly_roster",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenWeeklyRoster
                    )
                    AdminQuickTile(
                        title = "Passwords & Reset",
                        subtitle = if (pendingPasswordResetCount > 0) {
                            "$pendingPasswordResetCount reset req • Data Reset"
                        } else {
                            "Resets & Super Admin Reset"
                        },
                        icon = Icons.Outlined.LockReset,
                        accent = if (pendingPasswordResetCount > 0) AmberShift else Color(0xFFDC2626),
                        testTag = "quick_action_passwords_reset",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenPasswordsAndReset
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AdminQuickTile(
                        title = "Battery Monitor",
                        subtitle = if (activeBatteryAlertCount > 0) {
                            "$activeBatteryAlertCount alert(s) • Excel export"
                        } else {
                            "Duty-hours app battery"
                        },
                        icon = Icons.Outlined.BatteryChargingFull,
                        accent = if (activeBatteryAlertCount > 0) Color(0xFFDC2626) else EmeraldLive,
                        testTag = "quick_action_battery_monitor",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenBatteryMonitoring
                    )
                    AdminQuickTile(
                        title = "Duty Device Lock",
                        subtitle = "Phone restrictions & unlock",
                        icon = Icons.Outlined.PhonelinkLock,
                        accent = CobaltPrimary,
                        testTag = "quick_action_duty_device_lock",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenDutyDeviceManagement
                    )
                }
                if (isSuperAdmin) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AdminQuickTile(
                            title = "Companies",
                            subtitle = "$registeredCompanyCount orgs & codes",
                            icon = Icons.Outlined.Business,
                            accent = CobaltPrimary,
                            testTag = "quick_action_company_management",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenCompanyManagement
                        )
                        AdminQuickTile(
                            title = "Admin Accounts",
                            subtitle = "5+ Admins per company",
                            icon = Icons.Outlined.AdminPanelSettings,
                            accent = AmberShift,
                            testTag = "quick_action_admin_accounts",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenAdminAccountsManagement
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AdminQuickTile(
                            title = "Central Backup & Sync",
                            subtitle = "Cloud backup, recovery & devices",
                            icon = Icons.Outlined.Backup,
                            accent = EmeraldLive,
                            testTag = "quick_action_central_backup",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenCentralBackup
                        )
                    }
                }
            }
        }

        // 3b. Super Admin Inline Organization Management Panel (List, Add with Logo & Code, Toggle Active Status)
        if (isSuperAdmin && currentAdmin != null) {
            item(key = "admin_org_management_panel") {
                AdminOrgManagementPanel(
                    actor = currentAdmin,
                    companies = registeredCompanies,
                    allEmployees = uiState.allEmployees,
                    companyDevices = companyDevices,
                    isBusy = isCompanyOpsBusy,
                    onGenerateCode = onGenerateCompanyCode,
                    onSyncOrganizations = onSyncOrganizations,
                    onLaunchOrganizationWizard = onAddOrganization,
                    onToggleCompanyActive = onToggleOrganizationActive,
                    onUploadCompanyLogo = onUploadOrganizationLogo,
                    onUpdateCompanyLogoUrl = onUpdateOrganizationLogoUrl,
                    onUpdateCompanyCode = onUpdateOrganizationCode,
                    onOpenFullManagement = onOpenCompanyManagement
                )
            }
        }

        // 4. Clean Non-Technical KPIs
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    title = "Active Staff",
                    value = activeStaff.size.toString(),
                    subtitle = "${scopedEmployees.count { it.role == UserRole.EMPLOYEE && !it.isActive }} inactive",
                    icon = Icons.Outlined.Groups,
                    accentColor = CobaltPrimary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "On Shift Now",
                    value = activeShifts.size.toString(),
                    subtitle = "${scopedRosters.size} rostered entries",
                    icon = Icons.Outlined.Schedule,
                    accentColor = EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    title = "Supervisors",
                    value = supervisors.size.toString(),
                    subtitle = "Managing daily rosters",
                    icon = Icons.Outlined.SupportAgent,
                    accentColor = TealTelemetry,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Duty Photos",
                    value = scopedDutyPhotos.size.toString(),
                    subtitle = if (isDutyMode) "Duty folder active" else "Paused (Festival)",
                    icon = Icons.Outlined.PhotoCamera,
                    accentColor = AmberShift,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 5. Admin Monitor: Supervisors & Daily Shift Rosters
        item {
            SectionHeader(
                title = "Supervisors & Daily Shift Roster Monitor",
                subtitle = "${supervisors.size} supervisors • ${scopedRosters.size} active daily shift assignments"
            )
        }

        if (scopedRosters.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Schedule,
                    title = "No Daily Shift Rosters Yet",
                    description = "Shift rosters scheduled by Supervisors appear here automatically."
                )
            }
        } else {
            items(scopedRosters.take(10), key = { it.id }) { roster ->
                val empRecord = uiState.allEmployees.firstOrNull { it.id == roster.employeeId }
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${roster.employeeName} (${roster.employeeCode})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${roster.buildingName} • ${roster.floorName} • ${roster.workArea}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CobaltPrimary
                            )
                            Text(
                                text = "${roster.shiftName} (${roster.shiftWindowLabel()}) • Updated by ${roster.updatedByCode}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${roster.rosterDate} • ${empRecord?.contactNumber ?: "Synced"}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = "ROSTERED",
                            containerColor = EmeraldSoft,
                            contentColor = EmeraldLive
                        )
                    }
                }
            }
        }

        // 6. Recent Attendance Sessions (Strictly company-scoped for Company Admins)
        item {
            val workingAssignedCount = scopedAttendance.count { session ->
                val emp = scopedEmployees.firstOrNull {
                    it.id == session.employeeId || it.employeeCode.equals(session.employeeCode, ignoreCase = true)
                }
                evaluateAssignedShiftStatus(session, emp, uiState.nowMillis).isWorkingAssignedShift
            }
            SectionHeader(
                title = "Recent Attendance Sessions",
                subtitle = "$workingAssignedCount on assigned shift • ${scopedAttendance.size} record(s)"
            )
        }

        if (scopedAttendance.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Schedule,
                    title = "No Shift Punches Recorded Yet",
                    description = "Employee shift clock-ins appear here in real time."
                )
            }
        } else {
            items(scopedAttendance.take(10), key = { it.id }) { session ->
                val employee = scopedEmployees.firstOrNull {
                    it.id == session.employeeId || it.employeeCode.equals(session.employeeCode, ignoreCase = true)
                }
                AttendanceSessionRow(
                    session = session,
                    showLocationBadge = true,
                    employee = employee,
                    nowMillis = uiState.nowMillis,
                    showAssignedShiftBadge = true
                )
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }

    // Confirm Switch to Festival Mode Dialog
    if (showFestivalDialog) {
        AlertDialog(
            onDismissRequest = { showFestivalDialog = false },
            title = { Text("Enable Festival Mode") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Switching to Festival Mode automatically disables Duty Mode photo collection across all Staff and Supervisor apps. Staff selfies and celebration photos remain strictly private on their own devices.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = festivalTitleDraft,
                        onValueChange = { festivalTitleDraft = it },
                        label = { Text("Event / Festival Name") },
                        placeholder = { Text("e.g. Diwali Celebration 2026") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSwitchMode(WorkplaceMode.FESTIVAL, festivalTitleDraft)
                        showFestivalDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberShift),
                    modifier = Modifier.testTag("confirm_festival_mode_button")
                ) {
                    Text("Activate Festival Mode")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFestivalDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AdminQuickTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(92.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }
    }
}
