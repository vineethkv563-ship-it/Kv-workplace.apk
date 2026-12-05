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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.OverdueShiftSessionStatus
import com.example.device.OverdueStaffDisplayItem
import com.example.device.ShiftAutoExitEngine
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

private enum class OverdueFilterMode(val label: String) {
    ACTIVE("Active Overdue"),
    HISTORY("Historical Log"),
    ALL("All Records")
}

/**
 * Dedicated Supervisor Portal section: "Staff Not Logged Out After Shift".
 *
 * Highlights active staff sessions exceeding their scheduled shift end time, displays all
 * required operational details (Employee ID, Name, Designation, Assigned Shift, Shift End Time,
 * Overdue Duration, Session Status), supports calling staff or terminating overdue sessions,
 * and preserves historical records for supervisor reporting.
 */
@Composable
fun SupervisorOverdueShiftPanel(
    items: List<OverdueStaffDisplayItem>,
    onCallStaff: (phone: String, name: String) -> Unit,
    onTerminateSession: (attendanceSessionId: String, employeeId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var filterMode by rememberSaveable { mutableStateOf(OverdueFilterMode.ALL) }
    var pendingTerminateItem by remember { mutableStateOf<OverdueStaffDisplayItem?>(null) }

    val activeItems = remember(items) { items.filter { it.isCurrentlyActive } }
    val historicalItems = remember(items) { items.filter { !it.isCurrentlyActive } }

    val visibleItems = remember(items, activeItems, historicalItems, filterMode) {
        when (filterMode) {
            OverdueFilterMode.ACTIVE -> activeItems
            OverdueFilterMode.HISTORY -> historicalItems
            OverdueFilterMode.ALL -> items
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("supervisor_overdue_shift_panel"),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
                                .background(if (activeItems.isNotEmpty()) CrimsonSoft else EmeraldSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (activeItems.isNotEmpty()) Icons.Outlined.WarningAmber else Icons.Outlined.CheckCircle,
                                contentDescription = "Overdue shift monitor status",
                                tint = if (activeItems.isNotEmpty()) CrimsonAlert else EmeraldLive,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Staff Not Logged Out After Shift",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (activeItems.isNotEmpty()) {
                                    "${activeItems.size} staff session(s) currently active past scheduled shift end time."
                                } else {
                                    "All staff have logged out on schedule. Historical overdue records are retained below."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    StatusPill(
                        label = if (activeItems.isNotEmpty()) "${activeItems.size} OVERDUE" else "ALL CLEAR",
                        containerColor = if (activeItems.isNotEmpty()) CrimsonSoft else EmeraldSoft,
                        contentColor = if (activeItems.isNotEmpty()) CrimsonAlert else EmeraldLive,
                        leadingDot = activeItems.isNotEmpty()
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OverdueSummaryTile(
                        label = "Active Overdue",
                        value = activeItems.size.toString(),
                        accent = if (activeItems.isNotEmpty()) CrimsonAlert else EmeraldLive,
                        bg = if (activeItems.isNotEmpty()) CrimsonSoft else EmeraldSoft,
                        modifier = Modifier.weight(1f)
                    )
                    OverdueSummaryTile(
                        label = "Resolved / History",
                        value = historicalItems.size.toString(),
                        accent = CobaltPrimary,
                        bg = CobaltContainer,
                        modifier = Modifier.weight(1f)
                    )
                    OverdueSummaryTile(
                        label = "Total Logged",
                        value = items.size.toString(),
                        accent = AmberShift,
                        bg = AmberSoft,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OverdueFilterMode.entries.forEach { mode ->
                        val count = when (mode) {
                            OverdueFilterMode.ACTIVE -> activeItems.size
                            OverdueFilterMode.HISTORY -> historicalItems.size
                            OverdueFilterMode.ALL -> items.size
                        }
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { filterMode = mode },
                            label = { Text("${mode.label} ($count)") },
                            modifier = Modifier.testTag("overdue_filter_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        }

        if (visibleItems.isEmpty()) {
            item {
                OfficeCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (filterMode == OverdueFilterMode.HISTORY) Icons.Outlined.History else Icons.Outlined.CheckCircle,
                            contentDescription = "No overdue records",
                            tint = EmeraldLive,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = when (filterMode) {
                                OverdueFilterMode.ACTIVE -> "No Staff Currently Overdue"
                                OverdueFilterMode.HISTORY -> "No Historical Overdue Records Yet"
                                OverdueFilterMode.ALL -> "No Overdue Shift Incidents Recorded"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Whenever a staff member stays logged in past their shift end time, their session is automatically highlighted here and saved to history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(visibleItems, key = { it.attendanceSessionId }) { record ->
                OverdueStaffCard(
                    item = record,
                    onCallClick = {
                        if (record.contactNumber.isNotBlank()) {
                            onCallStaff(record.contactNumber, record.employeeName)
                        }
                    },
                    onTerminateClick = { pendingTerminateItem = record }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    pendingTerminateItem?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingTerminateItem = null },
            title = { Text("Terminate Overdue Staff Session?") },
            text = {
                Text(
                    "Close the overdue shift for ${target.employeeName} (${target.employeeCode})? " +
                        "Their session status will update automatically and the overdue record will remain in Supervisor History."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onTerminateSession(target.attendanceSessionId, target.employeeId)
                        pendingTerminateItem = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                    modifier = Modifier.testTag("confirm_terminate_overdue_session_button")
                ) {
                    Text("End Session", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingTerminateItem = null },
                    modifier = Modifier.testTag("cancel_terminate_overdue_session_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun OverdueSummaryTile(
    label: String,
    value: String,
    accent: Color,
    bg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun OverdueStaffCard(
    item: OverdueStaffDisplayItem,
    onCallClick: () -> Unit,
    onTerminateClick: () -> Unit
) {
    val isActive = item.isCurrentlyActive
    val borderColor = if (isActive) CrimsonAlert.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (isActive) CrimsonSoft.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface
    val statusBg = when (item.sessionStatus) {
        OverdueShiftSessionStatus.OVERDUE_ACTIVE -> CrimsonSoft
        OverdueShiftSessionStatus.AUTO_TERMINATED -> CobaltContainer
        OverdueShiftSessionStatus.ADMIN_UNLOCKED -> AmberSoft
        else -> EmeraldSoft
    }
    val statusFg = when (item.sessionStatus) {
        OverdueShiftSessionStatus.OVERDUE_ACTIVE -> CrimsonAlert
        OverdueShiftSessionStatus.AUTO_TERMINATED -> CobaltPrimary
        OverdueShiftSessionStatus.ADMIN_UNLOCKED -> AmberShift
        else -> EmeraldLive
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("overdue_staff_card_${item.employeeCode.lowercase()}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header row: Name, Employee ID, and live Session Status badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Badge,
                            contentDescription = "Staff identifier",
                            tint = if (isActive) CrimsonAlert else CobaltPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = item.employeeName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Employee ID: ${item.employeeCode} • ${item.designation}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(
                    label = OverdueShiftSessionStatus.displayLabel(item.sessionStatus),
                    containerColor = statusBg,
                    contentColor = statusFg,
                    leadingDot = isActive
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Explicit structured rows for Assigned Shift, Shift End Time, Overdue Duration, Session Status
            OverdueDetailRow(label = "Assigned Shift", value = item.assignedShiftName)
            OverdueDetailRow(
                label = "Shift End Time",
                value = ShiftAutoExitEngine.formatShiftEndTime(item.scheduledShiftEndAt)
            )
            OverdueDetailRow(
                label = "Overdue Duration",
                value = ShiftAutoExitEngine.formatOverdueDuration(item.overdueDurationMs),
                valueColor = if (isActive) CrimsonAlert else AmberShift,
                boldValue = true
            )
            OverdueDetailRow(
                label = "Session Status",
                value = OverdueShiftSessionStatus.displayLabel(item.sessionStatus),
                valueColor = statusFg,
                boldValue = true
            )

            if (item.buildingName.isNotBlank() || item.assignedFloorName.isNotBlank()) {
                val locationLabel = listOf(item.buildingName, item.assignedFloorName)
                    .filter { it.isNotBlank() }
                    .joinToString(" • ")
                OverdueDetailRow(label = "Assigned Area", value = locationLabel)
            }

            if (item.resolvedAt != null) {
                OverdueDetailRow(
                    label = "Session Ended At",
                    value = ShiftAutoExitEngine.formatShiftEndTime(item.resolvedAt)
                )
            }

            if (item.resolutionNotes.isNotBlank()) {
                Text(
                    text = item.resolutionNotes,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isActive) {
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (item.contactNumber.isNotBlank()) {
                        OutlinedButton(
                            onClick = onCallClick,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("overdue_call_staff_${item.employeeCode.lowercase()}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Call,
                                contentDescription = "Call staff",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Call Staff")
                        }
                    }
                    Button(
                        onClick = onTerminateClick,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("overdue_end_session_${item.employeeCode.lowercase()}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PowerSettingsNew,
                            contentDescription = "End overdue session",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("End Session", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Retained in Supervisor Historical Report",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun OverdueDetailRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    boldValue: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (boldValue) FontWeight.Bold else FontWeight.Medium,
            color = valueColor
        )
    }
}
