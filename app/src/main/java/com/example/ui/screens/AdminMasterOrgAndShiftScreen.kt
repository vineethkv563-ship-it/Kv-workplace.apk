package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.BuildingEntity
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.MasterOptionType
import com.example.data.local.UserRole
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.viewmodel.EnterprisePortalUiState
import com.example.ui.viewmodel.EnterprisePortalViewModel
import com.example.ui.viewmodel.OfficeOsUiState

/**
 * Dynamic Master Configuration for Admin:
 * - Tab 0: Company -> Building -> Floor Hierarchy CRUD (Basement 2/1, Ground, Custom)
 * - Tab 1: Shift Codes (A, B, B2, C, WO, Leave, Holiday + Custom) & Master Options (Depts/Designations/Categories)
 * - Tab 2: Employee Master Registration (Initial Mobile Password + Transfer History)
 */
@Composable
fun AdminMasterOrgAndShiftScreen(
    admin: EmployeeEntity,
    officeState: OfficeOsUiState,
    enterpriseState: EnterprisePortalUiState,
    enterpriseViewModel: EnterprisePortalViewModel,
    modifier: Modifier = Modifier
) {
    val isSuperAdmin = admin.role == UserRole.ADMIN &&
        (admin.isSuperAdmin || admin.employeeCode.equals("admin", ignoreCase = true))
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(if (isSuperAdmin) "Companies, Buildings & Floors" else "Buildings & Floors") },
                icon = { Icon(Icons.Outlined.Business, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("org_tab_hierarchy")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Shifts & Masters") },
                icon = { Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("org_tab_shifts_masters")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Employee Master & Transfers") },
                icon = { Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("org_tab_employee_master")
            )
        }

        when (selectedTab) {
            0 -> OrgHierarchySubTab(admin, isSuperAdmin, enterpriseState, enterpriseViewModel)
            1 -> ShiftsAndMasterOptionsSubTab(admin, enterpriseState, enterpriseViewModel)
            else -> EmployeeMasterAndTransfersSubTab(admin, isSuperAdmin, officeState, enterpriseState, enterpriseViewModel)
        }
    }
}

@Composable
private fun OrgHierarchySubTab(
    admin: EmployeeEntity,
    isSuperAdmin: Boolean,
    state: EnterprisePortalUiState,
    vm: EnterprisePortalViewModel
) {
    var showAddCompany by rememberSaveable { mutableStateOf(false) }
    var showAddBuilding by rememberSaveable { mutableStateOf(false) }
    var showAddFloor by rememberSaveable { mutableStateOf(false) }

    val scopedCompanies = remember(state.companies, isSuperAdmin, admin.companyId, admin.companyName) {
        if (isSuperAdmin) {
            state.companies
        } else {
            state.companies.filter { c ->
                (admin.companyId.isNotBlank() && c.id == admin.companyId) ||
                    c.name.equals(admin.companyName, ignoreCase = true)
            }
        }
    }
    val scopedBuildings = remember(state.buildings, isSuperAdmin, admin.companyId, admin.companyName) {
        if (isSuperAdmin) {
            state.buildings
        } else {
            state.buildings.filter { b ->
                (admin.companyId.isNotBlank() && b.companyId == admin.companyId) ||
                    b.companyName.equals(admin.companyName, ignoreCase = true)
            }
        }
    }
    val scopedFloors = remember(state.orgFloors, isSuperAdmin, admin.companyId, admin.companyName) {
        if (isSuperAdmin) {
            state.orgFloors
        } else {
            state.orgFloors.filter { f ->
                (admin.companyId.isNotBlank() && f.companyId == admin.companyId) ||
                    f.companyName.equals(admin.companyName, ignoreCase = true)
            }
        }
    }

    val activeCompanies = scopedCompanies.filter { it.isActive }
    val activeBuildings = scopedBuildings.filter { it.isActive }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isSuperAdmin) {
            item {
                SectionHeader(
                    title = "1. Companies (${scopedCompanies.size})",
                    subtitle = "Dynamic multi-company root configuration"
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = { showAddCompany = true },
                    modifier = Modifier.testTag("org_add_company_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" Add Company")
                }
            }

            items(scopedCompanies, key = { "company_${it.id}" }) { company ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${company.name} (${company.companyCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            if (company.address.isNotBlank()) {
                                Text(company.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        StatusPill(
                            label = if (company.isActive) "ACTIVE" else "INACTIVE",
                            containerColor = if (company.isActive) EmeraldSoft else AmberSoft,
                            contentColor = if (company.isActive) EmeraldLive else AmberShift
                        )
                        IconButton(onClick = { vm.deleteOrDeactivateCompany(admin, company) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Deactivate or remove company")
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = if (isSuperAdmin) "2. Buildings (${scopedBuildings.size})" else "1. Buildings (${scopedBuildings.size})",
                subtitle = if (isSuperAdmin) "Multiple buildings under each company" else "Buildings under ${admin.companyName}"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = { showAddBuilding = true },
                enabled = activeCompanies.isNotEmpty(),
                modifier = Modifier.testTag("org_add_building_button")
            ) {
                Icon(Icons.Outlined.Apartment, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(" Add Building")
            }
        }

        items(scopedBuildings, key = { "building_${it.id}" }) { bldg ->
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${bldg.name} (${bldg.buildingCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (isSuperAdmin) {
                            Text(bldg.companyName, style = MaterialTheme.typography.bodySmall, color = CobaltPrimary)
                        } else if (bldg.address.isNotBlank()) {
                            Text(bldg.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    StatusPill(
                        label = if (bldg.isActive) "ACTIVE" else "INACTIVE",
                        containerColor = if (bldg.isActive) EmeraldSoft else AmberSoft,
                        contentColor = if (bldg.isActive) EmeraldLive else AmberShift
                    )
                    IconButton(onClick = { vm.deleteOrDeactivateBuilding(admin, bldg) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Deactivate or remove building")
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = if (isSuperAdmin) "3. Dynamic Floors (${scopedFloors.size})" else "2. Dynamic Floors (${scopedFloors.size})",
                subtitle = "Supports Basement 2, Basement 1, Ground Floor, First Floor, or any custom name"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = { showAddFloor = true },
                enabled = activeBuildings.isNotEmpty(),
                modifier = Modifier.testTag("org_add_floor_button")
            ) {
                Icon(Icons.Outlined.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(" Add Floor")
            }
        }

        items(scopedFloors, key = { "floor_${it.id}" }) { fl ->
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${fl.name} (${fl.floorCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (isSuperAdmin) "${fl.companyName} • ${fl.buildingName}" else fl.buildingName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        label = if (fl.isActive) "ACTIVE" else "INACTIVE",
                        containerColor = if (fl.isActive) EmeraldSoft else AmberSoft,
                        contentColor = if (fl.isActive) EmeraldLive else AmberShift
                    )
                    IconButton(onClick = { vm.deleteOrDeactivateOrgFloor(admin, fl) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Deactivate or remove floor")
                    }
                }
            }
        }
    }

    if (isSuperAdmin && showAddCompany) {
        var code by rememberSaveable { mutableStateOf("") }
        var name by rememberSaveable { mutableStateOf("") }
        var address by rememberSaveable { mutableStateOf("") }
        var phone by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddCompany = false },
            title = { Text("Add Company") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Company Code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Company Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Contact Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveCompany(admin, null, code, name, address, phone)
                    showAddCompany = false
                }) { Text("Save Company") }
            },
            dismissButton = { TextButton(onClick = { showAddCompany = false }) { Text("Cancel") } }
        )
    }

    if (showAddBuilding && activeCompanies.isNotEmpty()) {
        var selectedCompany by remember(activeCompanies) { mutableStateOf(activeCompanies.first()) }
        var code by rememberSaveable { mutableStateOf("") }
        var name by rememberSaveable { mutableStateOf("") }
        var address by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddBuilding = false },
            title = { Text("Add Building") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isSuperAdmin && activeCompanies.size > 1) {
                        Text("Company", style = MaterialTheme.typography.labelMedium)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            activeCompanies.forEach { c ->
                                FilterChip(selected = selectedCompany.id == c.id, onClick = { selectedCompany = c }, label = { Text(c.name) })
                            }
                        }
                    }
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Building Code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Building Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Wing / Block Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveBuilding(admin, null, selectedCompany, code, name, address)
                    showAddBuilding = false
                }) { Text("Save Building") }
            },
            dismissButton = { TextButton(onClick = { showAddBuilding = false }) { Text("Cancel") } }
        )
    }

    if (showAddFloor && activeBuildings.isNotEmpty()) {
        var selectedBldg by remember { mutableStateOf(activeBuildings.first()) }
        var code by rememberSaveable { mutableStateOf("") }
        var name by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddFloor = false },
            title = { Text("Add Dynamic Floor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Building", style = MaterialTheme.typography.labelMedium)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        activeBuildings.forEach { b ->
                            FilterChip(selected = selectedBldg.id == b.id, onClick = { selectedBldg = b }, label = { Text(b.name) })
                        }
                    }
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Floor Code (e.g. B3, F8, TERR)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Floor Name (e.g. Basement 3, 8th Floor)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveOrgFloor(admin, null, selectedBldg, code, name, state.orgFloors.size)
                    showAddFloor = false
                }) { Text("Save Floor") }
            },
            dismissButton = { TextButton(onClick = { showAddFloor = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ShiftsAndMasterOptionsSubTab(
    admin: EmployeeEntity,
    state: EnterprisePortalUiState,
    vm: EnterprisePortalViewModel
) {
    var showAddShift by rememberSaveable { mutableStateOf(false) }
    var selectedOptionType by rememberSaveable { mutableStateOf(MasterOptionType.DEPARTMENT) }
    var newOptionValue by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Dynamic Shift Codes (${state.shiftConfigs.size})",
                subtitle = "Used dynamically in Weekly Shift Roster & Excel validation"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = { showAddShift = true },
                modifier = Modifier.testTag("org_add_shift_button")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(" Add Shift Code")
            }
        }

        items(state.shiftConfigs, key = { it.id }) { shift ->
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(shift.summaryLabel(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (shift.isOffOrLeave) "Weekly Off / Leave / Holiday Code" else "Working Shift Timing",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        label = if (shift.isActive) "ACTIVE" else "INACTIVE",
                        containerColor = if (shift.isActive) EmeraldSoft else AmberSoft,
                        contentColor = if (shift.isActive) EmeraldLive else AmberShift
                    )
                    IconButton(onClick = { vm.deleteOrDeactivateShiftConfig(admin, shift) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Deactivate or remove shift")
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Master Dropdowns (Departments, Designations, Categories)",
                subtitle = "Propagate across Employee Master & Roster dropdowns"
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    MasterOptionType.DEPARTMENT to "Departments",
                    MasterOptionType.DESIGNATION to "Designations",
                    MasterOptionType.EMPLOYEE_CATEGORY to "Categories",
                    MasterOptionType.WEEKLY_OFF to "Weekly Off"
                ).forEach { (type, label) ->
                    FilterChip(selected = selectedOptionType == type, onClick = { selectedOptionType = type }, label = { Text(label) })
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newOptionValue,
                    onValueChange = { newOptionValue = it },
                    label = { Text("Add new $selectedOptionType") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        vm.saveMasterOption(admin, null, selectedOptionType, newOptionValue)
                        newOptionValue = ""
                    },
                    enabled = newOptionValue.isNotBlank()
                ) { Text("Add") }
            }
        }

        val scopedOptions = state.masterOptions.filter { it.optionType == selectedOptionType }
        items(scopedOptions, key = { it.id }) { opt ->
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(opt.value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { vm.toggleMasterOption(admin, opt, !opt.isActive) }) {
                        Text(if (opt.isActive) "Deactivate" else "Activate")
                    }
                }
            }
        }
    }

    if (showAddShift) {
        var code by rememberSaveable { mutableStateOf("") }
        var name by rememberSaveable { mutableStateOf("") }
        var start by rememberSaveable { mutableStateOf("08:00") }
        var end by rememberSaveable { mutableStateOf("17:00") }
        var isOff by rememberSaveable { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showAddShift = false },
            title = { Text("Add Dynamic Shift Configuration") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Shift Code (e.g. G1, B3, CompOff)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Shift Display Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (!isOff) {
                        OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Start Time (HH:mm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("End Time (HH:mm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isOff, onCheckedChange = { isOff = it })
                        Text("Off / Leave / Holiday Code (no shift timings)")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveShiftConfig(admin, null, code, name, if (isOff) "" else start, if (isOff) "" else end, isOff)
                    showAddShift = false
                }) { Text("Save Shift") }
            },
            dismissButton = { TextButton(onClick = { showAddShift = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EmployeeMasterAndTransfersSubTab(
    admin: EmployeeEntity,
    isSuperAdmin: Boolean,
    officeState: OfficeOsUiState,
    state: EnterprisePortalUiState,
    vm: EnterprisePortalViewModel
) {
    var empCode by rememberSaveable { mutableStateOf("") }
    var fullName by rememberSaveable { mutableStateOf("") }
    var mobile by rememberSaveable { mutableStateOf("") }
    var selectedRole by rememberSaveable { mutableStateOf(UserRole.EMPLOYEE) }
    val companies = remember(state.companies, isSuperAdmin, admin.companyId, admin.companyName) {
        if (isSuperAdmin) {
            state.companies.filter { it.isActive }.map { it.name }.ifEmpty { listOf(admin.companyName.ifBlank { "KV Workplace Enterprise Pvt. Ltd." }) }
        } else {
            listOf(admin.companyName.ifBlank { "KV Workplace Enterprise Pvt. Ltd." })
        }
    }
    val departments = state.masterOptions.filter { it.optionType == MasterOptionType.DEPARTMENT && it.isActive }.map { it.value }.ifEmpty { listOf("Operations") }
    val designations = state.masterOptions.filter { it.optionType == MasterOptionType.DESIGNATION && it.isActive }.map { it.value }.ifEmpty { listOf("Staff Associate") }

    var selectedCompany by rememberSaveable(isSuperAdmin, admin.companyName) { mutableStateOf(companies.first()) }
    val effectiveCompany = if (isSuperAdmin) selectedCompany else admin.companyName.ifBlank { companies.first() }
    val buildingsForComp = state.buildings
        .filter { it.isActive && it.companyName.equals(effectiveCompany, true) }
        .map { it.name }
        .ifEmpty { listOf("Tower A (HQ)") }
    var selectedBuilding by rememberSaveable(effectiveCompany) { mutableStateOf(buildingsForComp.first()) }
    val floorsForBldg = state.orgFloors
        .filter { it.isActive && it.companyName.equals(effectiveCompany, true) && it.buildingName.equals(selectedBuilding, true) }
        .map { it.name }
        .ifEmpty { listOf("Ground Floor") }
    var selectedFloor by rememberSaveable(effectiveCompany, selectedBuilding) { mutableStateOf(floorsForBldg.first()) }
    var selectedDept by rememberSaveable { mutableStateOf(departments.first()) }
    var selectedDesig by rememberSaveable { mutableStateOf(designations.first()) }
    val supervisors = remember(officeState.allEmployees, isSuperAdmin, effectiveCompany) {
        officeState.allEmployees.filter {
            it.role == UserRole.SUPERVISOR && it.isActive &&
                (isSuperAdmin || it.companyName.equals(effectiveCompany, ignoreCase = true))
        }
    }
    var selectedSupervisor by rememberSaveable(effectiveCompany) {
        mutableStateOf(supervisors.firstOrNull()?.let { "${it.fullName} (${it.employeeCode})" } ?: "")
    }
    val scopedTransfers = remember(state.transferHistory, isSuperAdmin, admin.companyName) {
        if (isSuperAdmin) {
            state.transferHistory
        } else {
            state.transferHistory.filter { tr ->
                tr.previousCompany.equals(admin.companyName, ignoreCase = true) ||
                    tr.newCompany.equals(admin.companyName, ignoreCase = true)
            }
        }
    }

    val roleOptions = remember(isSuperAdmin) {
        if (isSuperAdmin) {
            listOf(UserRole.EMPLOYEE to "Staff", UserRole.SUPERVISOR to "Supervisor", UserRole.ADMIN to "Admin")
        } else {
            listOf(UserRole.EMPLOYEE to "Staff", UserRole.SUPERVISOR to "Supervisor")
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Create Employee Login (First-Time Mobile Password)",
                subtitle = "User ID = EMP ID • Initial Password = Registered Mobile (Mandatory change on 1st login)"
            )
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        roleOptions.forEach { (r, lbl) ->
                            FilterChip(selected = selectedRole == r, onClick = { selectedRole = r }, label = { Text(lbl) })
                        }
                    }
                    OutlinedTextField(value = empCode, onValueChange = { empCode = it }, label = { Text("Unique EMP ID (e.g. EMP025)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("emp_master_id_input"))
                    OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("Employee Full Name") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("emp_master_name_input"))
                    OutlinedTextField(value = mobile, onValueChange = { mobile = it }, label = { Text("Registered Mobile Number (Initial Password)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("emp_master_mobile_input"))

                    Text(
                        text = if (isSuperAdmin) "Company -> Building -> Floor" else "Building -> Floor",
                        style = MaterialTheme.typography.labelMedium
                    )
                    if (isSuperAdmin) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            companies.forEach { c -> FilterChip(selected = selectedCompany == c, onClick = { selectedCompany = c }, label = { Text(c) }) }
                        }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        buildingsForComp.forEach { b -> FilterChip(selected = selectedBuilding == b, onClick = { selectedBuilding = b }, label = { Text(b) }) }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        floorsForBldg.forEach { f -> FilterChip(selected = selectedFloor == f, onClick = { selectedFloor = f }, label = { Text(f) }) }
                    }

                    Text("Department & Designation", style = MaterialTheme.typography.labelMedium)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        departments.forEach { d -> FilterChip(selected = selectedDept == d, onClick = { selectedDept = d }, label = { Text(d) }) }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        designations.forEach { d -> FilterChip(selected = selectedDesig == d, onClick = { selectedDesig = d }, label = { Text(d) }) }
                    }

                    Button(
                        onClick = {
                            vm.createEmployeeMaster(
                                actor = admin,
                                empCode = empCode,
                                fullName = fullName,
                                designation = selectedDesig,
                                department = selectedDept,
                                companyName = effectiveCompany,
                                buildingName = selectedBuilding,
                                floorName = selectedFloor,
                                mobileNumber = mobile,
                                role = selectedRole,
                                supervisor = selectedSupervisor,
                                doj = "",
                                category = "Permanent"
                            ) {
                                empCode = ""
                                fullName = ""
                                mobile = ""
                            }
                        },
                        enabled = empCode.isNotBlank() && fullName.isNotBlank() && mobile.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("emp_master_create_button")
                    ) {
                        Text("Create Employee Master Account")
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Employee Transfer & Assignment History (${scopedTransfers.size})",
                subtitle = if (isSuperAdmin) {
                    "Immutable audit trail of company, building, floor, and supervisor changes"
                } else {
                    "Immutable audit trail of building, floor, and supervisor changes"
                }
            )
        }

        if (scopedTransfers.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Layers,
                    title = "No Transfer History Yet",
                    description = if (isSuperAdmin) {
                        "Reassigning an employee's company, building, or floor records an audit entry here."
                    } else {
                        "Reassigning an employee's building or floor records an audit entry here."
                    }
                )
            }
        } else {
            items(scopedTransfers, key = { it.id }) { tr ->
                OfficeCard {
                    Text("${tr.employeeName} (${tr.employeeCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (isSuperAdmin) {
                            "From: ${tr.previousCompany} / ${tr.previousBuilding} / ${tr.previousFloor}"
                        } else {
                            "From: ${tr.previousBuilding} / ${tr.previousFloor}"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = if (isSuperAdmin) {
                            "To: ${tr.newCompany} / ${tr.newBuilding} / ${tr.newFloor}"
                        } else {
                            "To: ${tr.newBuilding} / ${tr.newFloor}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = CobaltPrimary
                    )
                    Text("By ${tr.changedByCode} • ${tr.reason}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
