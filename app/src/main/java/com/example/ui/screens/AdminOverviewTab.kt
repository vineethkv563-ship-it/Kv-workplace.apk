package com.example.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ShiftStatus
import com.example.data.local.UserRole
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryFormatters
import com.example.ui.theme.AmberShift
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.TealTelemetry
import com.example.ui.viewmodel.OfficeOsUiState

@Composable
fun AdminOverviewTab(
    uiState: OfficeOsUiState,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val staffList = uiState.allEmployees.filter { it.role == UserRole.EMPLOYEE }
    val activeShifts = uiState.allAttendance.filter { it.status == ShiftStatus.ACTIVE || it.status == ShiftStatus.ON_BREAK }
    val geofenceRate = if (uiState.allAttendance.isEmpty()) {
        100
    } else {
        (uiState.allAttendance.count { it.withinGeofence } * 100) / uiState.allAttendance.size
    }
    val totalTalkMin = uiState.allCallLogs.sumOf { it.durationSeconds } / 60L

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Executive Command Banner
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
                                listOf(ObsidianDeep, Color(0xFF142442))
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "KV WORKPLACE • ADMIN COMMAND",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CobaltBright
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Enterprise Operations",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = IceText
                                )
                                Text(
                                    text = "Live Room & PostgreSQL REST sync telemetry",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                            StatusPill(
                                label = "${activeShifts.size} LIVE",
                                containerColor = Color(0xFF064E3B),
                                contentColor = Color(0xFF34D399),
                                leadingDot = true
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Visual Workforce Distribution Bar
                        val onShiftWeight = activeShifts.size.coerceAtLeast(0).toFloat()
                        val offShiftWeight = (staffList.size - activeShifts.size).coerceAtLeast(0).toFloat()
                        val totalWeight = (onShiftWeight + offShiftWeight).coerceAtLeast(1f)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(ObsidianElevated)
                        ) {
                            if (onShiftWeight > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(onShiftWeight / totalWeight)
                                        .height(8.dp)
                                        .background(Color(0xFF34D399))
                                )
                            }
                            if (offShiftWeight > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(offShiftWeight / totalWeight)
                                        .height(8.dp)
                                        .background(Color(0xFF334155))
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Active on shift: ${activeShifts.size}/${staffList.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = IceText
                            )
                            Text(
                                text = "Sync Queue: ${uiState.pendingSyncCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = CobaltBright
                            )
                        }
                    }
                }
            }
        }

        // KPI 2x2 Grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    title = "Enrolled Staff",
                    value = staffList.size.toString(),
                    subtitle = "${staffList.count { it.isActive }} active accounts",
                    icon = Icons.Outlined.Groups,
                    accentColor = CobaltPrimary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Geofence Rate",
                    value = "$geofenceRate%",
                    subtitle = "${uiState.allLocationPings.size} GPS pings",
                    icon = Icons.Outlined.LocationOn,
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
                    title = "Work Talk Time",
                    value = "${totalTalkMin}m",
                    subtitle = "${uiState.allCallLogs.size} masked calls",
                    icon = Icons.Outlined.PhoneInTalk,
                    accentColor = TealTelemetry,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "BYOD Devices",
                    value = uiState.managedDevices.size.toString(),
                    subtitle = "${uiState.managedDevices.count { it.complianceStatus == "COMPLIANT" }} compliant",
                    icon = Icons.Outlined.VerifiedUser,
                    accentColor = AmberShift,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Sync Trigger Card
        item {
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PostgreSQL Sync Pipeline",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = uiState.preferences.lastSyncMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onSyncNow,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("admin_sync_button")
                    ) {
                        Icon(Icons.Outlined.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync")
                    }
                }
            }
        }

        item {
            val workingAssignedCount = uiState.allAttendance.count { session ->
                val emp = uiState.allEmployees.firstOrNull {
                    it.id == session.employeeId || it.employeeCode.equals(session.employeeCode, ignoreCase = true)
                }
                evaluateAssignedShiftStatus(session, emp, uiState.nowMillis).isWorkingAssignedShift
            }
            SectionHeader(
                title = "Recent Attendance Sessions",
                subtitle = "$workingAssignedCount currently on assigned shift • ${uiState.allAttendance.size} record(s)"
            )
        }

        if (uiState.allAttendance.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Schedule,
                    title = "No Shift Punches Recorded Yet",
                    description = "Employee shift clock-ins and assigned-shift status appear here in real time."
                )
            }
        } else {
            items(uiState.allAttendance.take(15), key = { it.id }) { session ->
                val employee = uiState.allEmployees.firstOrNull {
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

        if (uiState.allCallLogs.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Recent Call-Duration Telemetry",
                    subtitle = "Duration-only work call records"
                )
            }
            items(uiState.allCallLogs.take(8), key = { it.id }) { log ->
                CallDurationRow(log = log)
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}
