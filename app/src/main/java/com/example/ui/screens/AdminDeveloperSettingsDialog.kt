package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.device.KvDevicePolicyController
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.viewmodel.OfficeOsUiState

/**
 * Restricted Admin / Developer Settings Dialog.
 * Technical details (API endpoints, sync queue, DPC Device Owner provisioning commands,
 * and lock-task package lists) are hidden from normal users and the main Admin Dashboard,
 * appearing ONLY inside this restricted settings panel.
 */
@Composable
fun AdminDeveloperSettingsDialog(
    uiState: OfficeOsUiState,
    isSuperAdmin: Boolean = false,
    onUpdateServerUrl: (String) -> Unit,
    onTestConnection: () -> Unit,
    onSyncNow: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!isSuperAdmin) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Access Denied") },
            text = {
                Text("Developer Settings are restricted strictly to Super Admin accounts.")
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        )
        return
    }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var serverUrlDraft by rememberSaveable(uiState.preferences.serverBaseUrl) {
        mutableStateOf(uiState.preferences.serverBaseUrl)
    }
    var dpcRefreshTick by remember { mutableIntStateOf(0) }
    val dpcState = remember(uiState.allowedApps, dpcRefreshTick) {
        KvDevicePolicyController.inspectState(context, uiState.allowedApps)
    }
    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        dpcRefreshTick++
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.DeveloperMode, contentDescription = null, tint = CobaltPrimary)
                Text(
                    text = "Super Admin Developer Settings",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Restricted technical configuration visible ONLY to Super Admin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // API Endpoint Section
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.Dns, contentDescription = null, tint = CobaltPrimary, modifier = Modifier.size(18.dp))
                    Text("Backend API Endpoint", style = MaterialTheme.typography.titleSmall)
                }

                OutlinedTextField(
                    value = serverUrlDraft,
                    onValueChange = { serverUrlDraft = it },
                    label = { Text("API Base URL") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dev_settings_server_url_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onUpdateServerUrl(serverUrlDraft) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save URL")
                    }
                    Button(
                        onClick = {
                            onUpdateServerUrl(serverUrlDraft)
                            onTestConnection()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Test API")
                    }
                }

                if (!uiState.backendHealthStatus.isNullOrBlank()) {
                    val isOk = uiState.backendHealthStatus.startsWith("Connected")
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isOk) EmeraldSoft else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.backendHealthStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOk) EmeraldLive else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                HorizontalDivider()

                // Database Sync Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Server Sync Queue", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Pending: ${uiState.pendingSyncCount} • ${uiState.preferences.lastSyncMessage}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onSyncNow,
                        modifier = Modifier.testTag("dev_settings_sync_now_button")
                    ) {
                        Icon(Icons.Outlined.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sync")
                    }
                }

                HorizontalDivider()

                // DPC / Device Owner Technical Diagnostics
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Device Policy Controller", style = MaterialTheme.typography.titleSmall)
                    StatusPill(
                        label = dpcState.dpcModeLabel,
                        containerColor = if (dpcState.hasFullKioskAuthority) EmeraldSoft else AmberSoft,
                        contentColor = if (dpcState.hasFullKioskAuthority) EmeraldLive else AmberShift
                    )
                }

                Text(
                    text = "Allowlist (${dpcState.resolvedApprovedPackages.size} pkgs): ${dpcState.resolvedApprovedPackages.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!dpcState.isDeviceAdminActive) {
                        Button(
                            onClick = {
                                val intent = KvDevicePolicyController.createActivateDeviceAdminIntent(context)
                                runCatching { deviceAdminLauncher.launch(intent) }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Enable DPC")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(dpcState.provisioningCommand))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Copy Provision Cmd")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
