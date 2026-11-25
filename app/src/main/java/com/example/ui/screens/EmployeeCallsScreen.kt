package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallMade
import androidx.compose.material.icons.outlined.CallReceived
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.CallDurationEntity
import com.example.device.CallDurationMonitor
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.MetricTile
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryFormatters
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TealTelemetry
import com.example.ui.viewmodel.OfficeOsUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmployeeCallsScreen(
    uiState: OfficeOsUiState,
    onToggleTelephonyMonitor: (Boolean) -> Unit,
    onPermissionResult: () -> Unit,
    onUpdateDialerMeta: (category: String, direction: String) -> Unit,
    onStartWorkCallTimer: () -> Unit,
    onFinishWorkCallTimer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var dialNumber by rememberSaveable { mutableStateOf("") }

    val phoneStatePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onPermissionResult()
        if (granted) {
            onToggleTelephonyMonitor(true)
        }
    }

    val totalSeconds = uiState.myCallLogs.sumOf { it.durationSeconds }
    val activeWorkCallElapsedSec = uiState.activeDialerCallStartMs?.let {
        ((uiState.nowMillis - it) / 1000L).coerceAtLeast(0L)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Native Telephony Duration-Only Engine Card
        item {
            OfficeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Native Dialer Duration Monitor",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Android TelephonyManager state: ${uiState.telephonyState.currentCallStateLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (uiState.telephonyState.isListening) EmeraldLive else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.telephonyState.isListening,
                        onCheckedChange = { enable ->
                            if (enable && !uiState.telephonyState.hasPhoneStatePermission) {
                                phoneStatePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                            } else {
                                onToggleTelephonyMonitor(enable)
                            }
                        },
                        modifier = Modifier.testTag("telephony_monitor_switch")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PrivacyTip,
                        contentDescription = null,
                        tint = EmeraldLive,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Strict BYOD Privacy: Logs call duration & category ONLY. Never records audio or stores personal phone numbers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Work Call Launcher & Live Duration Session Card
        item {
            OfficeCard {
                Text(
                    text = "Native Work Dialer Session",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Launches your device's native Android phone dialer (number is passed directly to system dialer and never saved in KV Workplace).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("CLIENT", "DISPATCH", "INTERNAL", "SUPPORT").forEach { cat ->
                        FilterChip(
                            selected = uiState.activeDialerCategory == cat,
                            onClick = { onUpdateDialerMeta(cat, uiState.activeDialerDirection) },
                            label = { Text(cat) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("OUTBOUND", "INBOUND").forEach { dir ->
                        FilterChip(
                            selected = uiState.activeDialerDirection == dir,
                            onClick = { onUpdateDialerMeta(uiState.activeDialerCategory, dir) },
                            label = { Text(dir) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = dialNumber,
                    onValueChange = { dialNumber = it },
                    label = { Text("Optional Number for Native Dialer (Not Stored)") },
                    leadingIcon = { Icon(Icons.Outlined.Dialpad, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (activeWorkCallElapsedSec != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "ACTIVE WORK CALL DURATION",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldLive
                            )
                            Text(
                                text = TelemetryFormatters.formatDurationHms(activeWorkCallElapsedSec),
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("active_call_timer")
                            )
                        }
                        Button(
                            onClick = onFinishWorkCallTimer,
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("finish_call_timer_button")
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("End & Log")
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onStartWorkCallTimer()
                                CallDurationMonitor.launchNativeDialer(context, dialNumber)
                                dialNumber = ""
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("open_native_dialer_button")
                        ) {
                            Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Dialer")
                        }
                        Button(
                            onClick = onStartWorkCallTimer,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("start_call_timer_button")
                        ) {
                            Icon(Icons.Outlined.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Track Call")
                        }
                    }
                }
            }
        }

        // Daily Talk Time Metrics
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    title = "Total Talk Time",
                    value = TelemetryFormatters.formatDurationMs(totalSeconds),
                    subtitle = "${uiState.myCallLogs.size} work call(s)",
                    icon = Icons.Outlined.PhoneInTalk,
                    accentColor = TealTelemetry,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "Privacy Mask",
                    value = "100%",
                    subtitle = "Duration-only metadata",
                    icon = Icons.Outlined.PrivacyTip,
                    accentColor = EmeraldLive,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            SectionHeader(
                title = "Call Duration Ledger",
                subtitle = "Zero-audio, zero-number call telemetry synced to PostgreSQL"
            )
        }

        if (uiState.myCallLogs.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.PhoneInTalk,
                    title = "No Work Call Durations Logged",
                    description = "Enable the Native Dialer Monitor or start a tracked work call session above."
                )
            }
        } else {
            items(uiState.myCallLogs, key = { it.id }) { log ->
                CallDurationRow(log = log)
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
fun CallDurationRow(log: CallDurationEntity) {
    OfficeCard {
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
                Icon(
                    imageVector = if (log.direction == "INBOUND") Icons.Outlined.CallReceived else Icons.Outlined.CallMade,
                    contentDescription = log.direction,
                    tint = if (log.direction == "INBOUND") EmeraldLive else CobaltPrimary
                )
                Column {
                    Text(
                        text = "${log.category} • ${log.direction}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${TelemetryFormatters.formatDateTime(log.startedAt)} • ${log.source}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = TelemetryFormatters.formatDurationMs(log.durationSeconds),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                StatusPill(
                    label = "MASKED",
                    containerColor = EmeraldSoft,
                    contentColor = EmeraldLive
                )
            }
        }
    }
}
