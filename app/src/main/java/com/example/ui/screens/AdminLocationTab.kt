package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.GeofenceSiteEntity
import com.example.data.local.LocationPingEntity
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.OfficeCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryFormatters
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.ObsidianDeep
import com.example.ui.viewmodel.OfficeOsUiState
import java.util.Locale
import kotlin.math.min

/**
 * Admin-exclusive Location & Geofence Management Console.
 * Location configuration and audit visibility are removed from staff login/portal
 * and managed centrally here by the KV Workplace Administrator.
 */
@Composable
fun AdminLocationTab(
    uiState: OfficeOsUiState,
    onCaptureAdminAudit: () -> Unit,
    onUpdateGeofence: (
        existingId: String?,
        name: String,
        address: String,
        lat: Double,
        lng: Double,
        radius: Double
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeSite = uiState.geofenceSites.firstOrNull()
    val latestPing = uiState.allLocationPings.firstOrNull()
    var showGeofenceDialog by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            onCaptureAdminAudit()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Admin Geofence Perimeter Console
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ObsidianDeep,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ADMIN LOCATION & GEOFENCE CONTROL",
                                style = MaterialTheme.typography.labelSmall,
                                color = CobaltBright
                            )
                            Text(
                                text = activeSite?.name ?: "KV Workplace HQ",
                                style = MaterialTheme.typography.titleLarge,
                                color = IceText
                            )
                            Text(
                                text = activeSite?.let {
                                    "Radius ${it.radiusMeters.toInt()}m • ${String.format(Locale.US, "%.4f, %.4f", it.latitude, it.longitude)}"
                                } ?: "Configure HQ perimeter",
                                style = MaterialTheme.typography.labelSmall,
                                color = IceMuted
                            )
                        }
                        StatusPill(
                            label = when {
                                latestPing == null -> "STANDBY"
                                latestPing.withinGeofence -> "IN ZONE"
                                else -> "OUTSIDE"
                            },
                            containerColor = when {
                                latestPing == null -> Color(0xFF1E293B)
                                latestPing.withinGeofence -> Color(0xFF064E3B)
                                else -> Color(0xFF78350F)
                            },
                            contentColor = when {
                                latestPing == null -> IceMuted
                                latestPing.withinGeofence -> Color(0xFF34D399)
                                else -> Color(0xFFFBBF24)
                            },
                            leadingDot = true
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    AdminGeofenceRadarCanvas(
                        site = activeSite,
                        latestPing = latestPing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(175.dp)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showGeofenceDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = IceText),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_edit_geofence_button")
                        ) {
                            Icon(Icons.Outlined.EditLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Edit Zone")
                        }
                        Button(
                            onClick = {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                        Manifest.permission.ACCESS_FINE_LOCATION
                                    )
                                )
                            },
                            enabled = !uiState.isBusy,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltBright),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("admin_capture_gps_button")
                        ) {
                            if (uiState.isBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            } else {
                                Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text("Verify GPS")
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Admin Location Audit Ledger",
                subtitle = "${uiState.allLocationPings.size} location record(s) — hidden from staff login"
            )
        }

        if (uiState.allLocationPings.isEmpty()) {
            item {
                EmptyLedgerCard(
                    icon = Icons.Outlined.LocationOff,
                    title = "No Location Audits Yet",
                    description = "Configure your office geofence or tap 'Verify GPS' to log a site verification ping."
                )
            }
        } else {
            items(uiState.allLocationPings, key = { it.id }) { ping ->
                OfficeCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${ping.employeeCode} • ${TelemetryFormatters.formatDateTime(ping.recordedAt)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CobaltPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = String.format(Locale.US, "%.5f, %.5f", ping.latitude, ping.longitude),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${ping.distanceToSiteMeters.toInt()}m from ${ping.siteName} • ±${ping.accuracyMeters.toInt()}m",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = if (ping.withinGeofence) "VERIFIED" else "OUTSIDE",
                            containerColor = if (ping.withinGeofence) EmeraldSoft else AmberSoft,
                            contentColor = if (ping.withinGeofence) EmeraldLive else AmberShift
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }

    if (showGeofenceDialog) {
        AdminEditGeofenceDialog(
            site = activeSite,
            onDismiss = { showGeofenceDialog = false },
            onSave = { name, address, lat, lng, radius ->
                onUpdateGeofence(activeSite?.id, name, address, lat, lng, radius)
                showGeofenceDialog = false
            }
        )
    }
}

@Composable
private fun AdminGeofenceRadarCanvas(
    site: GeofenceSiteEntity?,
    latestPing: LocationPingEntity?,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = min(size.width, size.height) * 0.44f

            listOf(1f, 0.68f, 0.36f).forEachIndexed { idx, factor ->
                drawCircle(
                    color = if (idx == 1) Color(0xFF3B82F6).copy(alpha = 0.45f) else Color(0xFF334155),
                    radius = maxR * factor,
                    center = center,
                    style = Stroke(
                        width = if (idx == 1) 2.5.dp.toPx() else 1.dp.toPx(),
                        pathEffect = if (idx == 1) PathEffect.dashPathEffect(floatArrayOf(12f, 8f)) else null
                    )
                )
            }

            drawLine(
                color = Color(0xFF1E293B),
                start = Offset(center.x - maxR, center.y),
                end = Offset(center.x + maxR, center.y),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = Color(0xFF1E293B),
                start = Offset(center.x, center.y - maxR),
                end = Offset(center.x, center.y + maxR),
                strokeWidth = 1.dp.toPx()
            )

            drawCircle(color = CobaltBright.copy(alpha = 0.25f), radius = 12.dp.toPx(), center = center)
            drawCircle(color = CobaltBright, radius = 5.dp.toPx(), center = center)

            if (latestPing != null && site != null) {
                val geofenceVisualR = maxR * 0.68f
                val ratio = (latestPing.distanceToSiteMeters / site.radiusMeters.coerceAtLeast(1.0))
                    .toFloat()
                    .coerceIn(0f, 1.35f)
                val dLat = (latestPing.latitude - site.latitude).toFloat()
                val dLng = (latestPing.longitude - site.longitude).toFloat()
                val norm = kotlin.math.hypot(dLat.toDouble(), dLng.toDouble()).toFloat().coerceAtLeast(0.000001f)
                val px = center.x + (dLng / norm) * (geofenceVisualR * ratio)
                val py = center.y - (dLat / norm) * (geofenceVisualR * ratio)
                val dotColor = if (latestPing.withinGeofence) Color(0xFF34D399) else Color(0xFFFBBF24)

                drawLine(color = dotColor.copy(alpha = 0.5f), start = center, end = Offset(px, py), strokeWidth = 1.5.dp.toPx())
                drawCircle(color = dotColor.copy(alpha = 0.28f), radius = 14.dp.toPx(), center = Offset(px, py))
                drawCircle(color = dotColor, radius = 6.dp.toPx(), center = Offset(px, py))
            }
        }
    }
}

@Composable
private fun AdminEditGeofenceDialog(
    site: GeofenceSiteEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, address: String, lat: Double, lng: Double, radius: Double) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(site?.name ?: "KV Workplace Corporate HQ") }
    var address by rememberSaveable { mutableStateOf(site?.address ?: "Central Operations Campus") }
    var latText by rememberSaveable { mutableStateOf((site?.latitude ?: 37.421998).toString()) }
    var lngText by rememberSaveable { mutableStateOf((site?.longitude ?: -122.084000).toString()) }
    var radiusText by rememberSaveable { mutableStateOf((site?.radiusMeters ?: 350.0).toInt().toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure Office Geofence") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Site Name") }, singleLine = true)
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, singleLine = true)
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it },
                    label = { Text("Latitude (WGS84)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = lngText,
                    onValueChange = { lngText = it },
                    label = { Text("Longitude (WGS84)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = radiusText,
                    onValueChange = { radiusText = it },
                    label = { Text("Perimeter Radius (meters)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lat = latText.toDoubleOrNull() ?: 37.421998
                    val lng = lngText.toDoubleOrNull() ?: -122.084000
                    val rad = radiusText.toDoubleOrNull() ?: 350.0
                    onSave(name, address, lat, lng, rad)
                }
            ) {
                Text("Save Geofence")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
