package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.BatteryAlertStatus
import com.example.data.local.BatteryAttributionStatus
import com.example.data.local.BatteryMonitorPolicyEntity
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.OfficeCard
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
import com.example.ui.viewmodel.BatteryMonitoringUiState
import com.example.ui.viewmodel.BatteryMonitoringViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Admin & Super Admin Application-Wise Battery Consumption Dashboard.
 * - Company Admin sees ONLY their assigned company's records and alerts.
 * - Super Admin can inspect All Companies or drill down into any specific company.
 * - Transparently shows "Data Unavailable" where Android OS restricts per-app mAh attribution.
 */
@Composable
fun AdminBatteryDashboardScreen(
    actor: EmployeeEntity,
    companies: List<CompanyEntity>,
    batteryState: BatteryMonitoringUiState,
    batteryViewModel: BatteryMonitoringViewModel,
    initialCompanyFilterId: String? = null,
    modifier: Modifier = Modifier
) {
    val isSuperAdmin = actor.role == UserRole.ADMIN &&
        (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))

    var selectedCompanyId by rememberSaveable(initialCompanyFilterId, isSuperAdmin, actor.companyId) {
        mutableStateOf(
            if (isSuperAdmin) initialCompanyFilterId ?: "ALL" else actor.companyId
        )
    }
    var periodMode by rememberSaveable { mutableStateOf("DAILY") } // DAILY or MONTHLY
    var employeeQuery by rememberSaveable { mutableStateOf("") }
    var buildingFilter by rememberSaveable { mutableStateOf("ALL") }
    var floorFilter by rememberSaveable { mutableStateOf("ALL") }
    var showPolicyDialog by rememberSaveable { mutableStateOf(false) }

    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val monthPrefix = remember(todayKey) { todayKey.take(7) }
    val timeFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    val scopedRecords = remember(
        batteryState.usageRecords, isSuperAdmin, actor.companyId, actor.companyName,
        selectedCompanyId, periodMode, employeeQuery, buildingFilter, floorFilter
    ) {
        batteryState.usageRecords.filter { r ->
            val tenantMatch = if (isSuperAdmin) {
                selectedCompanyId == "ALL" || r.companyId == selectedCompanyId
            } else {
                r.companyId == actor.companyId || r.companyName.equals(actor.companyName, ignoreCase = true)
            }
            val periodMatch = if (periodMode == "DAILY") {
                r.dateKey == todayKey || r.dateKey.isBlank()
            } else {
                r.dateKey.startsWith(monthPrefix) || r.dateKey.isBlank()
            }
            val queryMatch = employeeQuery.isBlank() ||
                r.employeeCode.contains(employeeQuery.trim(), ignoreCase = true) ||
                r.employeeName.contains(employeeQuery.trim(), ignoreCase = true) ||
                r.appName.contains(employeeQuery.trim(), ignoreCase = true)
            val bldgMatch = buildingFilter == "ALL" || r.buildingName.equals(buildingFilter, ignoreCase = true)
            val floorMatch = floorFilter == "ALL" || r.floorName.equals(floorFilter, ignoreCase = true)
            tenantMatch && periodMatch && queryMatch && bldgMatch && floorMatch
        }
    }

    val scopedAlerts = remember(batteryState.alerts, isSuperAdmin, actor.companyId, actor.companyName, selectedCompanyId) {
        batteryState.alerts.filter { a ->
            if (isSuperAdmin) {
                selectedCompanyId == "ALL" || a.companyId == selectedCompanyId
            } else {
                a.companyId == actor.companyId || a.companyName.equals(actor.companyName, ignoreCase = true)
            }
        }
    }

    val availableBuildings = remember(batteryState.usageRecords, isSuperAdmin, actor.companyId) {
        batteryState.usageRecords
            .filter { isSuperAdmin || it.companyId == actor.companyId }
            .mapNotNull { it.buildingName.takeIf(String::isNotBlank) }
            .distinct()
            .sorted()
    }
    val availableFloors = remember(batteryState.usageRecords, isSuperAdmin, actor.companyId) {
        batteryState.usageRecords
            .filter { isSuperAdmin || it.companyId == actor.companyId }
            .mapNotNull { it.floorName.takeIf(String::isNotBlank) }
            .distinct()
            .sorted()
    }

    val activeAlertsCount = scopedAlerts.count { it.status == BatteryAlertStatus.ACTIVE }
    val flaggedEmployeesCount = scopedAlerts.map { it.employeeId }.distinct().size
    val unauthorizedRecordsCount = scopedRecords.count { it.isUnauthorizedApp }

    val topApps = remember(scopedRecords) {
        scopedRecords
            .groupBy { it.appName }
            .map { (appName, list) ->
                val reportedValues = list.mapNotNull {
                    if (it.attributionStatus == BatteryAttributionStatus.REPORTED) it.batteryPercent else null
                }
                val totalFg = list.sumOf { it.foregroundMinutes }
                val unauthorized = list.any { it.isUnauthorizedApp }
                val avgOrSumPct = if (reportedValues.isNotEmpty()) reportedValues.sum() else null
                Triple(appName, avgOrSumPct, Pair(totalFg, unauthorized))
            }
            .sortedWith(
                compareByDescending<Triple<String, Double?, Pair<Int, Boolean>>> { it.second ?: -1.0 }
                    .thenByDescending { it.third.first }
            )
            .take(8)
    }

    val activePolicyCompanyId = if (isSuperAdmin) {
        if (selectedCompanyId == "ALL") "DEFAULT" else selectedCompanyId
    } else {
        actor.companyId.ifBlank { "DEFAULT" }
    }
    val activePolicy = batteryState.policies.firstOrNull { it.companyId == activePolicyCompanyId }
        ?: batteryState.policies.firstOrNull { it.companyId == "DEFAULT" }
        ?: BatteryMonitorPolicyEntity(companyId = activePolicyCompanyId)

    val scopeLabel = if (isSuperAdmin && selectedCompanyId == "ALL") {
        "All_Companies_$periodMode"
    } else {
        val compName = companies.firstOrNull { it.id == selectedCompanyId }?.name ?: actor.companyName
        "${compName}_$periodMode"
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("admin_battery_dashboard_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Header
        item(key = "battery_hero") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianDeep,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(ObsidianDeep, Color(0xFF142A4C))))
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
                                    text = if (isSuperAdmin) "SUPER ADMIN • BATTERY ANALYTICS" else "${actor.companyName.uppercase(Locale.US)} • BATTERY MONITOR",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CobaltBright
                                )
                                Text(
                                    text = "App Battery Consumption",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IceText
                                )
                                Text(
                                    text = "Duty-hours only • Threshold: ${String.format(Locale.US, "%.0f", activePolicy.unauthorizedBatteryPercentThreshold)}% or ${activePolicy.unauthorizedForegroundMinutesThreshold} min",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                            StatusPill(
                                label = if (activePolicy.enabled) "MONITORING ON" else "PAUSED",
                                containerColor = if (activePolicy.enabled) Color(0xFF064E3B) else CrimsonSoft,
                                contentColor = if (activePolicy.enabled) Color(0xFF34D399) else CrimsonAlert,
                                leadingDot = activePolicy.enabled
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    batteryViewModel.exportBatteryReport(actor, scopedRecords, scopedAlerts, scopeLabel)
                                },
                                enabled = !batteryState.isBusy,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("export_battery_excel_button")
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Export Excel (.xlsx)")
                            }
                            OutlinedButton(
                                onClick = { showPolicyDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .height(46.dp)
                                    .testTag("configure_battery_thresholds_button")
                            ) {
                                Icon(Icons.Outlined.Tune, contentDescription = "Configure thresholds", tint = CobaltBright, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Thresholds", color = IceText)
                            }
                        }
                    }
                }
            }
        }

        // Android OS / Enterprise Capability Transparency Banner
        batteryState.capability?.let { cap ->
            item(key = "battery_capability_notice") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CobaltContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Android compatibility notice",
                            tint = CobaltPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Device Telemetry Mode: ${cap.enforcementCapability.replace('_', ' ')}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = CobaltPrimary
                            )
                            Text(
                                text = cap.transparencyNotice,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // KPI Row
        item(key = "battery_kpis") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BatteryKpiCard(
                    title = "Active Alerts",
                    value = activeAlertsCount.toString(),
                    accent = if (activeAlertsCount > 0) CrimsonAlert else EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
                BatteryKpiCard(
                    title = "Flagged Staff",
                    value = flaggedEmployeesCount.toString(),
                    accent = if (flaggedEmployeesCount > 0) AmberShift else CobaltPrimary,
                    modifier = Modifier.weight(1f)
                )
                BatteryKpiCard(
                    title = "Unauth. Logs",
                    value = unauthorizedRecordsCount.toString(),
                    accent = CobaltPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Filters (Company for Super Admin, Daily/Monthly, Search, Building/Floor)
        item(key = "battery_filters") {
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = periodMode == "DAILY",
                            onClick = { periodMode = "DAILY" },
                            label = { Text("Daily ($todayKey)") },
                            modifier = Modifier.testTag("battery_filter_daily")
                        )
                        FilterChip(
                            selected = periodMode == "MONTHLY",
                            onClick = { periodMode = "MONTHLY" },
                            label = { Text("Monthly ($monthPrefix)") },
                            modifier = Modifier.testTag("battery_filter_monthly")
                        )
                    }

                    if (isSuperAdmin && companies.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedCompanyId == "ALL",
                                    onClick = { selectedCompanyId = "ALL" },
                                    label = { Text("All Companies") }
                                )
                            }
                            items(companies, key = { "bat_comp_${it.id}" }) { c ->
                                FilterChip(
                                    selected = selectedCompanyId == c.id,
                                    onClick = { selectedCompanyId = c.id },
                                    label = { Text(c.name) }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = employeeQuery,
                        onValueChange = { employeeQuery = it },
                        label = { Text("Filter by Employee ID, Name, or App") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("battery_search_input")
                    )

                    if (availableBuildings.isNotEmpty() || availableFloors.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = buildingFilter == "ALL" && floorFilter == "ALL",
                                    onClick = {
                                        buildingFilter = "ALL"
                                        floorFilter = "ALL"
                                    },
                                    label = { Text("All Sites/Floors") }
                                )
                            }
                            items(availableBuildings, key = { "bat_bldg_$it" }) { b ->
                                FilterChip(
                                    selected = buildingFilter == b,
                                    onClick = { buildingFilter = if (buildingFilter == b) "ALL" else b },
                                    label = { Text(b) }
                                )
                            }
                            items(availableFloors, key = { "bat_flr_$it" }) { f ->
                                FilterChip(
                                    selected = floorFilter == f,
                                    onClick = { floorFilter = if (floorFilter == f) "ALL" else f },
                                    label = { Text(f) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top Consuming Apps
        if (topApps.isNotEmpty()) {
            item(key = "top_apps_section") {
                OfficeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Top Monitored Applications ($periodMode)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        topApps.forEach { (appName, pctSum, meta) ->
                            val (fgMin, unauthorized) = meta
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = appName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Active duration: $fgMin min • ${if (unauthorized) "Unauthorized" else "Approved / System"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (unauthorized) CrimsonAlert else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(
                                    label = pctSum?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "Data Unavailable",
                                    containerColor = if (unauthorized) CrimsonSoft else CobaltContainer,
                                    contentColor = if (unauthorized) CrimsonAlert else CobaltPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Flagged Employees & Supervisor Alerts
        item(key = "battery_alerts_header") {
            Text(
                text = "Unauthorized App Battery Alerts (${scopedAlerts.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (scopedAlerts.isEmpty()) {
            item(key = "no_battery_alerts") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.BatteryChargingFull,
                    title = "No Battery Threshold Violations",
                    description = "Supervisors are automatically alerted if an unauthorized app exceeds duty-hours battery or foreground thresholds."
                )
            }
        } else {
            items(scopedAlerts, key = { "admin_bat_alert_${it.id}" }) { alert ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (alert.status == BatteryAlertStatus.ACTIVE) Icons.Outlined.BatteryAlert else Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = if (alert.status == BatteryAlertStatus.ACTIVE) CrimsonAlert else EmeraldLive
                            )
                            Column {
                                Text(
                                    text = "${alert.employeeName} (${alert.employeeCode})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${alert.companyName} • ${alert.appName} • ${alert.displayBatteryValue}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CrimsonAlert
                                )
                            }
                        }
                        StatusPill(
                            label = alert.status,
                            containerColor = when (alert.status) {
                                BatteryAlertStatus.ACTIVE -> CrimsonSoft
                                BatteryAlertStatus.ACKNOWLEDGED -> AmberSoft
                                else -> EmeraldSoft
                            },
                            contentColor = when (alert.status) {
                                BatteryAlertStatus.ACTIVE -> CrimsonAlert
                                BatteryAlertStatus.ACKNOWLEDGED -> AmberShift
                                else -> EmeraldLive
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = alert.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Supervisor: ${alert.supervisorCode.ifBlank { "Assigned" }} • ${timeFmt.format(Date(alert.createdAt))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (alert.status != BatteryAlertStatus.RESOLVED) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (alert.status == BatteryAlertStatus.ACTIVE) {
                                OutlinedButton(
                                    onClick = { batteryViewModel.updateAlertStatus(actor, alert.id, BatteryAlertStatus.ACKNOWLEDGED) },
                                    modifier = Modifier.height(40.dp)
                                ) {
                                    Text("Acknowledge")
                                }
                            }
                            Button(
                                onClick = { batteryViewModel.updateAlertStatus(actor, alert.id, BatteryAlertStatus.RESOLVED) },
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text("Resolve")
                            }
                        }
                    }
                }
            }
        }

        // Application-Wise Usage Ledger
        item(key = "battery_records_header") {
            Text(
                text = "Duty-Hours Application Battery Records (${scopedRecords.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (scopedRecords.isEmpty()) {
            item(key = "no_battery_records") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.WarningAmber,
                    title = "No Duty Battery Records Yet",
                    description = "Battery records are captured automatically while staff are clocked in during Duty Hours."
                )
            }
        } else {
            items(scopedRecords.take(40), key = { "bat_rec_${it.id}" }) { rec ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${rec.appName} • ${rec.employeeName} (${rec.employeeCode})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${rec.companyName} • ${rec.appCategory} • ${rec.dateKey}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Foreground: ${rec.foregroundMinutes} min • Window: ${timeFmt.format(Date(rec.monitoringStartAt))} – ${timeFmt.format(Date(rec.monitoringEndAt))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = rec.displayBatteryValue,
                            containerColor = if (rec.isUnauthorizedApp) CrimsonSoft else EmeraldSoft,
                            contentColor = if (rec.isUnauthorizedApp) CrimsonAlert else EmeraldLive
                        )
                    }
                }
            }
        }

        item(key = "battery_bottom_spacer") { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (showPolicyDialog) {
        BatteryThresholdPolicyDialog(
            policy = activePolicy,
            onDismiss = { showPolicyDialog = false },
            onSave = { enabled, pctThreshold, minThreshold, notifySup, dutyOnly ->
                batteryViewModel.updatePolicy(
                    actor = actor,
                    companyId = activePolicyCompanyId,
                    enabled = enabled,
                    batteryPercentThreshold = pctThreshold,
                    foregroundMinutesThreshold = minThreshold,
                    notifySupervisor = notifySup,
                    dutyHoursOnly = dutyOnly
                ) {
                    showPolicyDialog = false
                }
            }
        )
    }
}

@Composable
private fun BatteryKpiCard(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    OfficeCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BatteryThresholdPolicyDialog(
    policy: BatteryMonitorPolicyEntity,
    onDismiss: () -> Unit,
    onSave: (enabled: Boolean, pctThreshold: Double, minThreshold: Int, notifySup: Boolean, dutyOnly: Boolean) -> Unit
) {
    var enabled by rememberSaveable { mutableStateOf(policy.enabled) }
    var pctText by rememberSaveable { mutableStateOf(policy.unauthorizedBatteryPercentThreshold.toInt().toString()) }
    var minText by rememberSaveable { mutableStateOf(policy.unauthorizedForegroundMinutesThreshold.toString()) }
    var notifySup by rememberSaveable { mutableStateOf(policy.notifySupervisorOnExcessiveUsage) }
    var dutyOnly by rememberSaveable { mutableStateOf(policy.dutyHoursOnly) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Battery Monitoring Thresholds") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable Duty Battery Monitoring", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                OutlinedTextField(
                    value = pctText,
                    onValueChange = { pctText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Unauthorized App Battery Alert (%)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("battery_threshold_pct_input")
                )
                OutlinedTextField(
                    value = minText,
                    onValueChange = { minText = it.filter(Char::isDigit).take(3) },
                    label = { Text("Unauthorized App Usage Alert (min)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("battery_threshold_min_input")
                )
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Notify Assigned Supervisor", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = notifySup, onCheckedChange = { notifySup = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Monitor During Duty Hours Only", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = dutyOnly, onCheckedChange = { dutyOnly = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        enabled,
                        (pctText.toDoubleOrNull() ?: 10.0).coerceIn(1.0, 100.0),
                        (minText.toIntOrNull() ?: 20).coerceIn(5, 480),
                        notifySup,
                        dutyOnly
                    )
                },
                modifier = Modifier.testTag("battery_threshold_save_button")
            ) {
                Text("Save Thresholds")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
