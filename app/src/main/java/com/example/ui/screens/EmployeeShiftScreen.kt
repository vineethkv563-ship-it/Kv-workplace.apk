package com.example.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.ShiftStatus
import com.example.data.local.SyncState
import com.example.ui.theme.CrimsonSoft
import java.util.Calendar
import java.util.Locale
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryFormatters
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianElevated
import com.example.ui.viewmodel.OfficeOsUiState

/**
 * Staff Shift & Attendance view — intentionally contains ZERO location or geofence details
 * (location management is handled exclusively by the KV Workplace Admin).
 */
@Composable
fun EmployeeShiftScreen(
    uiState: OfficeOsUiState,
    onClockIn: () -> Unit,
    onToggleBreak: () -> Unit,
    onClockOut: () -> Unit,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val user = uiState.currentUser ?: return
    val active = uiState.activeSession

    var liveMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active?.id) {
        while (active != null) {
            liveMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val elapsedSeconds = if (active != null) {
        val rawSec = ((liveMillis - active.clockInAt) / 1000L).coerceAtLeast(0L)
        val breakSec = active.breakMinutes * 60L
        (rawSec - breakSec).coerceAtLeast(0L)
    } else 0L

    val shiftTargetSeconds = ((user.shiftEndHour - user.shiftStartHour).coerceAtLeast(1) * 3600L)
    val shiftProgress = (elapsedSeconds.toFloat() / shiftTargetSeconds.toFloat()).coerceIn(0f, 1f)

    val completedCount = uiState.myAttendance.count { it.status == ShiftStatus.COMPLETED }
    val onTimeCount = uiState.myAttendance.count { !it.isLate }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Dark Obsidian Executive Shift Console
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
                            Brush.linearGradient(
                                listOf(ObsidianDeep, Color(0xFF142442), ObsidianDeep)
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
                                    text = "${user.employeeCode} • ${user.department.uppercase()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CobaltBright
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = user.fullName,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = IceText
                                )
                                Text(
                                    text = user.shiftName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }

                            val pillState = when (active?.status) {
                                ShiftStatus.ACTIVE -> Triple("ON SHIFT", Color(0xFF064E3B), Color(0xFF34D399))
                                ShiftStatus.ON_BREAK -> Triple("ON BREAK", Color(0xFF78350F), Color(0xFFFBBF24))
                                else -> Triple("OFF DUTY", ObsidianElevated, IceMuted)
                            }
                            StatusPill(
                                label = pillState.first,
                                containerColor = pillState.second,
                                contentColor = pillState.third,
                                leadingDot = true
                            )
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(92.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val strokeWidth = 9.dp.toPx()
                                    val inset = strokeWidth / 2f
                                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                                    drawArc(
                                        color = Color(0xFF1E293B),
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        topLeft = Offset(inset, inset),
                                        size = arcSize,
                                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                    )
                                    val activeColor = when (active?.status) {
                                        ShiftStatus.ON_BREAK -> AmberShift
                                        ShiftStatus.ACTIVE -> Color(0xFF34D399)
                                        else -> CobaltBright
                                    }
                                    drawArc(
                                        color = activeColor,
                                        startAngle = -90f,
                                        sweepAngle = 360f * shiftProgress.coerceAtLeast(if (active != null) 0.03f else 0f),
                                        useCenter = false,
                                        topLeft = Offset(inset, inset),
                                        size = arcSize,
                                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                    )
                                }
                                Text(
                                    text = "${(shiftProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = IceText
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ACTIVE SHIFT ELAPSED",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IceMuted
                                )
                                Text(
                                    text = TelemetryFormatters.formatDurationHms(elapsedSeconds),
                                    style = MaterialTheme.typography.displayLarge.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = IceText,
                                    modifier = Modifier.testTag("shift_elapsed_timer")
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (active != null) {
                                        "Shift Login: ${TelemetryFormatters.formatShortTime(active.clockInAt)}"
                                    } else {
                                        "Tap Shift Login below to start your scheduled work shift"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (active == null) {
                                Button(
                                    onClick = onClockIn,
                                    enabled = !uiState.isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("clock_in_button")
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Shift Login", style = MaterialTheme.typography.labelLarge)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {},
                                    enabled = false,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        disabledContentColor = Color(0xFF34D399)
                                    ),
                                    border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("shift_logged_in_badge")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Shift Login Active")
                                }
                            }
                            Button(
                                onClick = onClockOut,
                                enabled = !uiState.isBusy,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("clock_out_button")
                            ) {
                                Icon(
                                    Icons.Outlined.Stop,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Shift Logout")
                            }
                        }
                    }
                }
            }
        }

        // KPI Row (No Location metrics shown to Staff)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    title = "Shifts Logged",
                    value = uiState.myAttendance.size.toString(),
                    subtitle = "$completedCount completed",
                    icon = Icons.Outlined.Schedule,
                    accentColor = CobaltPrimary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Punctuality",
                    value = onTimeCount.toString(),
                    subtitle = "On-time check-ins",
                    icon = Icons.Outlined.CheckCircle,
                    accentColor = EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Background WorkManager Sync Queue Banner
        item {
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Background Sync Queue",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${uiState.pendingSyncCount} pending • ${uiState.preferences.lastSyncMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onSyncNow,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("employee_sync_button")
                    ) {
                        Icon(
                            Icons.Outlined.CloudSync,
                            contentDescription = "Sync now",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync")
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Shift Attendance Ledger",
                subtitle = "Your recorded shifts in KV Workplace"
            )
        }

        if (uiState.myAttendance.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.History,
                    title = "No Shifts Recorded Yet",
                    description = "Tap 'Start Work Shift' above to record your attendance."
                )
            }
        } else {
            items(uiState.myAttendance, key = { it.id }) { session ->
                AttendanceSessionRow(session = session, showLocationBadge = false)
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

data class AssignedShiftStatus(
    val label: String,
    val windowLabel: String,
    val isWorkingAssignedShift: Boolean,
    val containerColor: Color,
    val contentColor: Color,
    val leadingDot: Boolean
)

fun evaluateAssignedShiftStatus(
    session: AttendanceSessionEntity,
    employee: EmployeeEntity?,
    nowMillis: Long
): AssignedShiftStatus {
    val windowLabel = if (employee != null) {
        String.format(
            Locale.US,
            "%02d:%02d–%02d:%02d",
            employee.shiftStartHour,
            employee.shiftStartMinute,
            employee.shiftEndHour,
            employee.shiftEndMinute
        )
    } else {
        "Unassigned"
    }

    val isWithinWindow = if (employee != null) {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val startMin = employee.shiftStartHour * 60 + employee.shiftStartMinute
        val endMin = employee.shiftEndHour * 60 + employee.shiftEndMinute
        if (startMin <= endMin) {
            nowMinutes in startMin until endMin
        } else {
            nowMinutes >= startMin || nowMinutes < endMin
        }
    } else {
        false
    }

    val isActiveNow = (session.status == ShiftStatus.ACTIVE || session.status == ShiftStatus.ON_BREAK) &&
        session.clockOutAt == null

    return when {
        isActiveNow && session.status == ShiftStatus.ACTIVE && isWithinWindow -> AssignedShiftStatus(
            label = "ON ASSIGNED SHIFT",
            windowLabel = windowLabel,
            isWorkingAssignedShift = true,
            containerColor = EmeraldSoft,
            contentColor = EmeraldLive,
            leadingDot = true
        )

        isActiveNow && session.status == ShiftStatus.ON_BREAK && isWithinWindow -> AssignedShiftStatus(
            label = "ON BREAK (IN SHIFT)",
            windowLabel = windowLabel,
            isWorkingAssignedShift = false,
            containerColor = AmberSoft,
            contentColor = AmberShift,
            leadingDot = false
        )

        isActiveNow && !isWithinWindow -> AssignedShiftStatus(
            label = "WORKING OFF-SHIFT",
            windowLabel = windowLabel,
            isWorkingAssignedShift = false,
            containerColor = CobaltContainer,
            contentColor = CobaltPrimary,
            leadingDot = true
        )

        isWithinWindow -> AssignedShiftStatus(
            label = "CLOCKED OUT (IN SHIFT)",
            windowLabel = windowLabel,
            isWorkingAssignedShift = false,
            containerColor = CrimsonSoft,
            contentColor = CrimsonAlert,
            leadingDot = false
        )

        else -> AssignedShiftStatus(
            label = "OFF SHIFT",
            windowLabel = windowLabel,
            isWorkingAssignedShift = false,
            containerColor = Color(0xFFE2E8F0),
            contentColor = Color(0xFF475569),
            leadingDot = false
        )
    }
}

@Composable
fun AttendanceSessionRow(
    session: AttendanceSessionEntity,
    showLocationBadge: Boolean = true,
    employee: EmployeeEntity? = null,
    nowMillis: Long = System.currentTimeMillis(),
    showAssignedShiftBadge: Boolean = false
) {
    val endMs = session.clockOutAt ?: nowMillis
    val netMinutes = (((endMs - session.clockInAt) / 60_000L) - session.breakMinutes).coerceAtLeast(0L)
    val hrs = netMinutes / 60
    val mins = netMinutes % 60
    val assignedShift = if (showAssignedShiftBadge) {
        evaluateAssignedShiftStatus(session, employee, nowMillis)
    } else null

    OfficeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${session.dateKey} • ${session.employeeCode}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${TelemetryFormatters.formatShortTime(session.clockInAt)} → ${
                        session.clockOutAt?.let { TelemetryFormatters.formatShortTime(it) } ?: "Active"
                    }",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (showLocationBadge) {
                        "${session.siteName} • Net ${hrs}h ${mins}m • Break ${session.breakMinutes}m"
                    } else {
                        "Net ${hrs}h ${mins}m • Break ${session.breakMinutes}m"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (assignedShift != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusPill(
                            label = assignedShift.label,
                            containerColor = assignedShift.containerColor,
                            contentColor = assignedShift.contentColor,
                            leadingDot = assignedShift.leadingDot
                        )
                        Text(
                            text = assignedShift.windowLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showLocationBadge) {
                    StatusPill(
                        label = if (session.withinGeofence) "GEOFENCE OK" else "REMOTE",
                        containerColor = if (session.withinGeofence) EmeraldSoft else AmberSoft,
                        contentColor = if (session.withinGeofence) EmeraldLive else AmberShift
                    )
                } else {
                    StatusPill(
                        label = session.status,
                        containerColor = if (session.status == ShiftStatus.COMPLETED) EmeraldSoft else CobaltContainer,
                        contentColor = if (session.status == ShiftStatus.COMPLETED) EmeraldLive else CobaltPrimary
                    )
                }
                StatusPill(
                    label = session.syncStatus,
                    containerColor = if (session.syncStatus == SyncState.SYNCED) CobaltContainer else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (session.syncStatus == SyncState.SYNCED) CobaltPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
