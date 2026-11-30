package com.example.ui.screens

import android.Manifest
import android.media.AudioManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AirplanemodeActive
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.device.DpcPolicyState
import com.example.device.EssentialControlsManager
import com.example.device.PhoneSoundMode
import com.example.ui.components.StatusPill
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft

/**
 * Policy-gated Essential Phone Controls modal available inside KV WORKPLACE during Duty Mode.
 * Grants staff access ONLY to Admin-approved essential controls (Sound Mode, Volume, Bluetooth,
 * Mobile Data, Airplane Mode status/panel, Emergency Call 112) without opening full Android Settings.
 */
@Composable
fun EssentialControlsDialog(
    policy: DutyRestrictionPolicyEntity,
    dpcState: DpcPolicyState,
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var controlState by remember { mutableStateOf(EssentialControlsManager.readState(context)) }
    var lastStatusNote by remember { mutableStateOf<String?>(null) }

    val btPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val res = EssentialControlsManager.toggleBluetooth(context, !controlState.bluetoothEnabled, policy, dpcState)
            lastStatusNote = res.message
            onFeedback(res.message)
            controlState = EssentialControlsManager.readState(context)
        } else {
            val msg = "Bluetooth permission denied. Cannot change Bluetooth state."
            lastStatusNote = msg
            onFeedback(msg)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Essential Phone Controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                StatusPill(
                    label = "DUTY SAFE",
                    containerColor = EmeraldSoft,
                    contentColor = EmeraldLive
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Only approved essential controls are permitted during Duty Mode. System Settings and unauthorized apps remain restricted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!lastStatusNote.isNullOrBlank()) {
                    Surface(
                        color = CobaltContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = lastStatusNote.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = CobaltPrimary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // 1. Sound Mode (Sound / Vibrate / Silent)
                if (policy.allowSoundModeControl) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Sound Mode", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PhoneSoundMode.entries.forEach { mode ->
                                val icon = when (mode) {
                                    PhoneSoundMode.SOUND -> Icons.Outlined.VolumeUp
                                    PhoneSoundMode.VIBRATE -> Icons.Outlined.Vibration
                                    PhoneSoundMode.SILENT -> Icons.Outlined.NotificationsOff
                                }
                                FilterChip(
                                    selected = controlState.soundMode == mode,
                                    onClick = {
                                        val res = EssentialControlsManager.setSoundMode(context, mode, policy)
                                        lastStatusNote = res.message
                                        onFeedback(res.message)
                                        controlState = EssentialControlsManager.readState(context)
                                    },
                                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("essential_sound_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                // 2. Volume Controls
                if (policy.allowVolumeControl) {
                    HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Volume Controls", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                        Text(
                            text = "Ringtone (${controlState.ringVolume}/${controlState.ringMax})",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Slider(
                            value = controlState.ringVolume.toFloat(),
                            onValueChange = { v ->
                                val iv = v.toInt()
                                EssentialControlsManager.setStreamVolume(context, AudioManager.STREAM_RING, iv, policy)
                                controlState = EssentialControlsManager.readState(context)
                            },
                            valueRange = 0f..controlState.ringMax.toFloat(),
                            modifier = Modifier.testTag("essential_ring_volume_slider")
                        )

                        Text(
                            text = "Voice Call (${controlState.voiceCallVolume}/${controlState.voiceCallMax})",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Slider(
                            value = controlState.voiceCallVolume.toFloat(),
                            onValueChange = { v ->
                                val iv = v.toInt()
                                EssentialControlsManager.setStreamVolume(context, AudioManager.STREAM_VOICE_CALL, iv, policy)
                                controlState = EssentialControlsManager.readState(context)
                            },
                            valueRange = 0f..controlState.voiceCallMax.toFloat(),
                            modifier = Modifier.testTag("essential_call_volume_slider")
                        )

                        Text(
                            text = "Media (${controlState.mediaVolume}/${controlState.mediaMax})",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Slider(
                            value = controlState.mediaVolume.toFloat(),
                            onValueChange = { v ->
                                val iv = v.toInt()
                                EssentialControlsManager.setStreamVolume(context, AudioManager.STREAM_MUSIC, iv, policy)
                                controlState = EssentialControlsManager.readState(context)
                            },
                            valueRange = 0f..controlState.mediaMax.toFloat(),
                            modifier = Modifier.testTag("essential_media_volume_slider")
                        )
                    }
                }

                HorizontalDivider()

                // 3. Bluetooth
                if (policy.allowBluetoothControl) {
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
                            Icon(Icons.Outlined.Bluetooth, contentDescription = null, tint = CobaltPrimary)
                            Column {
                                Text("Bluetooth", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (!controlState.bluetoothSupported) "Not supported" else if (controlState.bluetoothEnabled) "ON" else "OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = controlState.bluetoothEnabled,
                            enabled = controlState.bluetoothSupported,
                            onCheckedChange = { target ->
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !EssentialControlsManager.hasBluetoothConnectPermission(context)) {
                                    btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                } else {
                                    val res = EssentialControlsManager.toggleBluetooth(context, target, policy, dpcState)
                                    lastStatusNote = res.message
                                    onFeedback(res.message)
                                    controlState = EssentialControlsManager.readState(context)
                                }
                            },
                            modifier = Modifier.testTag("essential_bluetooth_switch")
                        )
                    }
                }

                // 4. Mobile Data
                if (policy.allowMobileDataControl) {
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
                            Icon(Icons.Outlined.SignalCellularAlt, contentDescription = null, tint = EmeraldLive)
                            Column {
                                Text("Mobile Data", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (controlState.mobileDataEnabled) "Connected / Enabled" else "Off or Wi-Fi only",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val res = EssentialControlsManager.triggerMobileDataControl(context, policy, dpcState)
                                lastStatusNote = res.message
                                onFeedback(res.message)
                                controlState = EssentialControlsManager.readState(context)
                            },
                            modifier = Modifier.testTag("essential_mobile_data_button")
                        ) {
                            Text("Manage")
                        }
                    }
                }

                // 5. Airplane Mode (OS-restricted transparency)
                if (policy.allowAirplaneModeControl) {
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
                            Icon(Icons.Outlined.AirplanemodeActive, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Column {
                                Text("Airplane Mode", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (controlState.airplaneModeEnabled) "Active" else "Off (OS-protected)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val res = EssentialControlsManager.triggerAirplaneModeControl(context, policy, dpcState)
                                lastStatusNote = res.message
                                onFeedback(res.message)
                                controlState = EssentialControlsManager.readState(context)
                            },
                            modifier = Modifier.testTag("essential_airplane_mode_button")
                        ) {
                            Text("Status")
                        }
                    }
                }

                // 6. Emergency Call (Always preserved)
                if (policy.allowEmergencyCalls) {
                    HorizontalDivider()
                    Button(
                        onClick = {
                            val res = EssentialControlsManager.launchEmergencyDialer(context, policy)
                            onFeedback(res.message)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("essential_emergency_call_button")
                    ) {
                        Icon(Icons.Outlined.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Emergency Dialer (112)", color = Color.White)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
