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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PhonelinkLock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.AllowedAppEntity
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.device.KvDevicePolicyController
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
import com.example.ui.viewmodel.WorkplaceModeViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Admin Duty Hours Phone Restriction & Device Lock Management Console.
 * Allows authorized Admins / Super Admins to:
 *  - Enable/disable phone restrictions & configure shift lock duration (default 9h = 540 min)
 *  - Toggle permitted essential phone controls & bypass defenses
 *  - Toggle permitted work applications
 *  - Inspect live restricted staff devices & trigger Remote Emergency Unlock
 *  - Review security & bypass prevention logs and Android Enterprise / Samsung Knox provisioning status
 */
@Composable
fun AdminDutyDeviceManagementScreen(
    actor: EmployeeEntity,
    policy: DutyRestrictionPolicyEntity,
    modeConfig: WorkplaceModeConfigEntity,
    employees: List<EmployeeEntity>,
    activeSessions: List<AttendanceSessionEntity>,
    allowedApps: List<AllowedAppEntity>,
    auditLogs: List<SecurityAuditEntity>,
    workplaceModeViewModel: WorkplaceModeViewModel,
    onToggleAllowedApp: (AllowedAppEntity, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (actor.role != UserRole.ADMIN) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            EmptyLedgerCard(
                icon = Icons.Outlined.Lock,
                title = "Administrator Authorization Required",
                description = "Only authorized Admin or Super Admin accounts can configure Duty Hours Phone Restrictions or perform Remote Emergency Unlocks."
            )
        }
        return
    }

    val context = LocalContext.current
    val dpcState = remember { KvDevicePolicyController.inspectState(context) }
    val timeFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }

    var draftPolicy by remember(policy) { mutableStateOf(policy) }
    var shiftHoursText by rememberSaveable(policy.shiftDurationMinutes) {
        mutableStateOf((policy.shiftDurationMinutes / 60).coerceAtLeast(1).toString())
    }
    var remoteUnlockTarget by remember { mutableStateOf<EmployeeEntity?>(null) }

    val activeDutySessions = remember(activeSessions) {
        activeSessions.filter { it.clockOutAt == null }
    }
    val securityLogs = remember(auditLogs) {
        auditLogs.filter {
            it.action.contains("DUTY", ignoreCase = true) ||
                it.action.contains("BYPASS", ignoreCase = true) ||
                it.action.contains("UNLOCK", ignoreCase = true) ||
                it.action.contains("TAMPER", ignoreCase = true) ||
                it.action.contains("RESTRICTION", ignoreCase = true) ||
                it.action.contains("KNOX", ignoreCase = true)
        }.take(20)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("admin_duty_device_management_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero
        item(key = "duty_device_hero") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianDeep,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.horizontalGradient(listOf(ObsidianDeep, Color(0xFF172748))))
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "DUTY HOURS DEVICE LOCK & MDM",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CobaltBright
                                )
                                Text(
                                    text = "Duty Phone Restrictions",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = IceText
                                )
                                Text(
                                    text = "${activeDutySessions.size} active staff session(s) • Shift Lock: ${policy.shiftDurationMinutes / 60}h ${policy.shiftDurationMinutes % 60}m",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                            StatusPill(
                                label = if (policy.shouldEnforceRestrictions(modeConfig.activeMode, false)) "LOCK ENFORCED" else "RELEASED",
                                containerColor = if (policy.shouldEnforceRestrictions(modeConfig.activeMode, false)) Color(0xFF064E3B) else AmberSoft,
                                contentColor = if (policy.shouldEnforceRestrictions(modeConfig.activeMode, false)) Color(0xFF34D399) else AmberShift,
                                leadingDot = true
                            )
                        }

                        Surface(
                            color = Color(0xFF0E1D36),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Device Authority: ${dpcState.dpcModeLabel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CobaltBright,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = dpcState.capabilitySummary.ifBlank {
                                        "Android Enterprise Device Owner / Samsung Knox enables hardware-level notification shade, Quick Settings, uninstall, and Settings app blocking. Personal BYOD devices enforce Screen Pinning + Launcher Guard + Monotonic Shift Lock."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IceMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        // Core Policy Configuration Card
        item(key = "duty_policy_config") {
            OfficeCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.PhonelinkLock, contentDescription = null, tint = CobaltPrimary)
                        Text("Restriction Policy & Shift Lock", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    PolicySwitchRow(
                        label = "Enable Duty Hours Phone Restrictions",
                        checked = draftPolicy.restrictionsEnabled,
                        testTag = "policy_restrictions_enabled",
                        onCheckedChange = { draftPolicy = draftPolicy.copy(restrictionsEnabled = it) }
                    )
                    PolicySwitchRow(
                        label = "Release Automatically in Festival Mode",
                        checked = draftPolicy.releaseOnFestivalMode,
                        testTag = "policy_release_festival",
                        onCheckedChange = { draftPolicy = draftPolicy.copy(releaseOnFestivalMode = it) }
                    )

                    OutlinedTextField(
                        value = shiftHoursText,
                        onValueChange = { txt ->
                            val clean = txt.filter(Char::isDigit).take(2)
                            shiftHoursText = clean
                            val hours = clean.toIntOrNull()?.coerceIn(1, 24) ?: 9
                            draftPolicy = draftPolicy.copy(shiftDurationMinutes = hours * 60)
                        },
                        label = { Text("Configured Shift Lock Duration (Hours, Default 9)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("policy_shift_hours_input")
                    )

                    HorizontalDivider()
                    Text("Permitted Essential Controls", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                    PolicySwitchRow("Sound Mode (Sound / Vibrate / Silent)", draftPolicy.allowSoundModeControl, "policy_allow_sound") {
                        draftPolicy = draftPolicy.copy(allowSoundModeControl = it)
                    }
                    PolicySwitchRow("Volume Control", draftPolicy.allowVolumeControl, "policy_allow_volume") {
                        draftPolicy = draftPolicy.copy(allowVolumeControl = it)
                    }
                    PolicySwitchRow("Bluetooth Control", draftPolicy.allowBluetoothControl, "policy_allow_bt") {
                        draftPolicy = draftPolicy.copy(allowBluetoothControl = it)
                    }
                    PolicySwitchRow("Mobile Data Control", draftPolicy.allowMobileDataControl, "policy_allow_data") {
                        draftPolicy = draftPolicy.copy(allowMobileDataControl = it)
                    }
                    PolicySwitchRow("Airplane Mode Status / Control", draftPolicy.allowAirplaneModeControl, "policy_allow_airplane") {
                        draftPolicy = draftPolicy.copy(allowAirplaneModeControl = it)
                    }

                    HorizontalDivider()
                    Text("Security & Bypass Defenses", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                    PolicySwitchRow("Block Notification Panel & Quick Settings", draftPolicy.blockNotificationShade, "policy_block_notif") {
                        draftPolicy = draftPolicy.copy(blockNotificationShade = it)
                    }
                    PolicySwitchRow("Block Android Settings & Play Store", draftPolicy.blockSettingsApp, "policy_block_settings") {
                        draftPolicy = draftPolicy.copy(blockSettingsApp = it)
                    }
                    PolicySwitchRow("Block Recent Apps & App Switching", draftPolicy.blockRecentApps, "policy_block_recents") {
                        draftPolicy = draftPolicy.copy(blockRecentApps = it)
                    }
                    PolicySwitchRow("Monotonic Anti-Clock-Tamper Protection", draftPolicy.blockClockTampering, "policy_block_clock") {
                        draftPolicy = draftPolicy.copy(blockClockTampering = it)
                    }

                    Button(
                        onClick = { workplaceModeViewModel.updateDutyRestrictionPolicy(actor, draftPolicy) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_duty_policy_button")
                    ) {
                        Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save & Apply Duty Restriction Policy")
                    }
                }
            }
        }

        // Active Staff Devices & Remote Emergency Unlock
        item(key = "restricted_devices_header") {
            Text(
                text = "Active Duty Staff & Remote Emergency Unlock (${activeDutySessions.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (activeDutySessions.isEmpty()) {
            item(key = "no_active_restricted_devices") {
                EmptyLedgerCard(
                    icon = Icons.Outlined.Security,
                    title = "No Devices Currently Locked in Duty Mode",
                    description = "When staff log in to an active shift, their device restriction status and Remote Emergency Unlock controls appear here."
                )
            }
        } else {
            items(activeDutySessions, key = { "duty_sess_${it.id}" }) { session ->
                val emp = employees.firstOrNull { it.id == session.employeeId }
                val isRestricted = policy.shouldEnforceRestrictions(modeConfig.activeMode, session.emergencyUnlocked)
                val lockEval = session.evaluateShiftLock(
                    wallNowMillis = System.currentTimeMillis(),
                    currentElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                    blockClockTampering = policy.blockClockTampering
                )
                val remainingMins = (lockEval.remainingMillis / 60_000L).coerceAtLeast(0L)

                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${session.employeeName} (${session.employeeCode})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Clocked in: ${timeFmt.format(Date(session.clockInAt))} • Remaining lock: ${remainingMins / 60}h ${remainingMins % 60}m",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (lockEval.clockTamperingDetected) {
                                Text(
                                    text = "Clock tampering detected — monotonic timer enforced",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CrimsonAlert
                                )
                            }
                        }
                        StatusPill(
                            label = if (session.emergencyUnlocked) "UNLOCKED" else if (isRestricted) "RESTRICTED" else "OPEN",
                            containerColor = if (session.emergencyUnlocked) EmeraldSoft else if (isRestricted) CrimsonSoft else CobaltContainer,
                            contentColor = if (session.emergencyUnlocked) EmeraldLive else if (isRestricted) CrimsonAlert else CobaltPrimary
                        )
                    }
                    if (!session.emergencyUnlocked && emp != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { remoteUnlockTarget = emp },
                            border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("remote_unlock_${emp.employeeCode}")
                        ) {
                            Icon(Icons.Outlined.LockOpen, contentDescription = null, tint = CrimsonAlert, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Remote Emergency Unlock", color = CrimsonAlert)
                        }
                    }
                }
            }
        }

        // Permitted Work Apps Quick List
        if (allowedApps.isNotEmpty()) {
            item(key = "permitted_apps_card") {
                OfficeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Permitted Work Applications", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        allowedApps.forEach { app ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(app.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(
                                    checked = app.isEnabled,
                                    onCheckedChange = { onToggleAllowedApp(app, it) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Security & Bypass Audit Logs
        if (securityLogs.isNotEmpty()) {
            item(key = "security_logs_header") {
                Text(
                    text = "Security & Bypass Prevention Logs (${securityLogs.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(securityLogs, key = { "sec_log_${it.id}" }) { log ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = log.action,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = CrimsonAlert
                        )
                        Text(
                            text = timeFmt.format(Date(log.createdAt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(log.detail, style = MaterialTheme.typography.bodySmall)
                    Text("Actor: ${log.actorCode}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item(key = "duty_device_bottom_spacer") { Spacer(modifier = Modifier.height(24.dp)) }
    }

    remoteUnlockTarget?.let { emp ->
        var unlockReason by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { remoteUnlockTarget = null },
            title = { Text("Remote Emergency Unlock • ${emp.employeeCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Immediately release Duty Hours phone restrictions for ${emp.fullName} before the shift lock timer finishes. Recorded in permanent audit log.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = unlockReason,
                        onValueChange = { unlockReason = it },
                        label = { Text("Emergency Unlock Reason") },
                        placeholder = { Text("e.g. Medical emergency / authorized early exit") },
                        modifier = Modifier.fillMaxWidth().testTag("remote_unlock_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        workplaceModeViewModel.remoteEmergencyUnlockDevice(
                            admin = actor,
                            targetEmployee = emp,
                            reason = unlockReason.ifBlank { "Admin remote emergency unlock" }
                        ) {
                            remoteUnlockTarget = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                    modifier = Modifier.testTag("remote_unlock_confirm_button")
                ) {
                    Text("Unlock Device Now", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { remoteUnlockTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PolicySwitchRow(
    label: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
