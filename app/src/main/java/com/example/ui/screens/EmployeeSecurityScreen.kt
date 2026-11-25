package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryFormatters
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.viewmodel.OfficeOsUiState

@Composable
fun EmployeeSecurityScreen(
    uiState: OfficeOsUiState,
    onRescanDevice: () -> Unit,
    onUpdateServerUrl: (String) -> Unit,
    onTestConnection: () -> Unit,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val posture = uiState.devicePosture
    var urlDraft by rememberSaveable(uiState.preferences.serverBaseUrl) {
        mutableStateOf(uiState.preferences.serverBaseUrl)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "BYOD & Work Profile Security",
                subtitle = "Real-time Android Enterprise device posture audit",
                trailing = {
                    OutlinedButton(
                        onClick = onRescanDevice,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("rescan_device_button")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Rescan", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Rescan")
                    }
                }
            )
        }

        if (posture != null) {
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
                            Icon(
                                imageVector = Icons.Outlined.PhoneAndroid,
                                contentDescription = null,
                                tint = CobaltPrimary
                            )
                            Column {
                                Text(
                                    text = "${posture.manufacturer} ${posture.deviceModel}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${posture.androidVersion} (API ${posture.apiLevel}) • Patch ${posture.securityPatch}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        val (bg, fg) = when (posture.complianceStatus) {
                            "COMPLIANT" -> EmeraldSoft to EmeraldLive
                            "ATTENTION" -> AmberSoft to AmberShift
                            else -> CrimsonSoft to CrimsonAlert
                        }
                        StatusPill(label = posture.complianceStatus, containerColor = bg, contentColor = fg)
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(12.dp))

                    PostureCheckRow(
                        label = "Android Enterprise Work Profile",
                        passed = posture.isWorkProfile,
                        valueText = if (posture.isWorkProfile) "Isolated Profile" else "Personal Space (BYOD)"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    PostureCheckRow(
                        label = "Device Screen Lock (PIN / Biometric)",
                        passed = posture.isScreenLockSecured,
                        valueText = if (posture.isScreenLockSecured) "Secured" else "Not Configured"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    PostureCheckRow(
                        label = "Device Storage Encryption",
                        passed = posture.isStorageEncrypted,
                        valueText = if (posture.isStorageEncrypted) "Active" else "Unverified"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    PostureCheckRow(
                        label = "Android Keystore AES-256-GCM Vault",
                        passed = uiState.isKeystoreBacked,
                        valueText = if (uiState.isKeystoreBacked) "Hardware Backed" else "Software Fallback"
                    )
                }
            }
        }

        // BYOD Privacy Transparency Charter
        item {
            OfficeCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Shield, contentDescription = null, tint = EmeraldLive)
                    Column {
                        Text(
                            text = "BYOD Privacy Transparency Charter",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = uiState.preferences.privacyConsentTimestamp?.let {
                                "Signed on ${TelemetryFormatters.formatDateTime(it)}"
                            } ?: "Consent pending",
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldLive
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "KV WORKPLACE ACTIVE SHIFT SCOPE:\n• Admin-approved launcher apps only (Call, Messages, Camera, etc.)\n• Shift clock-in, break, and clock-out timestamps\n• Work call duration metadata & category (zero audio, zero numbers)\n• OS security posture (Work Profile, encryption, patch level)\n\nNEVER ACCESSED ON PERSONAL BYOD DEVICES:\n• Personal photos, SMS messages, WhatsApp/personal apps, or call audio",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Backend Sync & API Server Settings
        item {
            OfficeCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Dns, contentDescription = null, tint = CobaltPrimary)
                    Column {
                        Text(
                            text = "Backend Server & Sync Pipeline",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Pending Room queue: ${uiState.pendingSyncCount} record(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    label = { Text("NestJS REST API Endpoint") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onUpdateServerUrl(urlDraft)
                            onTestConnection()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test API")
                    }
                    Button(
                        onClick = {
                            onUpdateServerUrl(urlDraft)
                            onSyncNow()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync Now")
                    }
                }
                if (!uiState.backendHealthStatus.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = uiState.backendHealthStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
private fun PostureCheckRow(
    label: String,
    passed: Boolean,
    valueText: String
) {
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
                imageVector = if (passed) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = if (passed) EmeraldLive else AmberShift,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        StatusPill(
            label = valueText,
            containerColor = if (passed) EmeraldSoft else AmberSoft,
            contentColor = if (passed) EmeraldLive else AmberShift
        )
    }
}
