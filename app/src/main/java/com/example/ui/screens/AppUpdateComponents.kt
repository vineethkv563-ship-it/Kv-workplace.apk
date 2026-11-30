package com.example.ui.screens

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
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.AppUpdateReleaseEntity
import com.example.device.AppUpdateEvaluation
import com.example.device.AppUpdateManager
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltBright
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.IceMuted
import com.example.ui.theme.IceText
import com.example.ui.theme.ObsidianSurface

/**
 * Dynamic In-App Update Section.
 * STRICT BEHAVIOUR:
 * - When no newer published update exists, renders NOTHING (zero empty cards or placeholder text).
 * - When an Optional Update exists, renders a compact "NEW APP UPDATE AVAILABLE" card with VIEW UPDATE & Later.
 * - When a Mandatory Update exists, opens the non-dismissible Update Required dialog with a valid update path.
 */
@Composable
fun AppUpdateNotificationHost(
    evaluation: AppUpdateEvaluation,
    dismissedOptionalVersion: String?,
    darkLauncherStyle: Boolean = false,
    onDismissOptionalVersion: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val release = evaluation.release
    if (!evaluation.updateAvailable || release == null) return

    var showDetailsDialog by rememberSaveable(release.id) { mutableStateOf(false) }

    if (evaluation.isMandatory) {
        MandatoryUpdateBlockingDialog(
            release = release,
            installedVersion = evaluation.installedVersion,
            onOpenUpdateStore = {
                val res = AppUpdateManager.openVerifiedUpdateChannel(context, release.updateUrl)
                res.onFailure { onShowMessage(it.message ?: "Unable to open app store.") }
            }
        )
        return
    }

    if (!evaluation.shouldShowBanner(dismissedOptionalVersion)) return

    val highlights = buildList {
        addAll(release.newFeaturesList())
        addAll(release.bugFixesList())
        addAll(release.performanceList())
        addAll(release.securityList())
    }.take(4)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (darkLauncherStyle) ObsidianSurface else CobaltContainer,
        border = BorderStroke(1.dp, if (darkLauncherStyle) CobaltBright.copy(alpha = 0.55f) else CobaltPrimary.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("app_update_available_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = "New App Update",
                        tint = if (darkLauncherStyle) CobaltBright else CobaltPrimary
                    )
                    Column {
                        Text(
                            text = "NEW APP UPDATE AVAILABLE",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (darkLauncherStyle) IceText else CobaltPrimary
                        )
                        Text(
                            text = "Version ${release.versionName} • ${release.releaseTitle}",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (darkLauncherStyle) IceText else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                StatusPill(
                    label = "OPTIONAL",
                    containerColor = if (darkLauncherStyle) Color(0xFF1E3A8A) else AmberSoft,
                    contentColor = if (darkLauncherStyle) CobaltBright else AmberShift
                )
            }

            if (highlights.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "What's New:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (darkLauncherStyle) IceMuted else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    highlights.forEach { bullet ->
                        Text(
                            text = "• $bullet",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (darkLauncherStyle) IceText else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showDetailsDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("view_update_button")
                ) {
                    Text("VIEW UPDATE")
                }
                OutlinedButton(
                    onClick = { onDismissOptionalVersion(release.versionName) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("dismiss_optional_update_button")
                ) {
                    Text(
                        text = "Later",
                        color = if (darkLauncherStyle) IceText else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }

    if (showDetailsDialog) {
        AppUpdateDetailsDialog(
            release = release,
            installedVersion = evaluation.installedVersion,
            onUpdateNow = {
                val res = AppUpdateManager.openVerifiedUpdateChannel(context, release.updateUrl)
                res.fold(
                    onSuccess = { onShowMessage(it) },
                    onFailure = { onShowMessage(it.message ?: "Unable to open update store.") }
                )
                showDetailsDialog = false
            },
            onLater = {
                showDetailsDialog = false
                onDismissOptionalVersion(release.versionName)
            }
        )
    }
}

@Composable
private fun AppUpdateDetailsDialog(
    release: AppUpdateReleaseEntity,
    installedVersion: String,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onLater,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.NewReleases, contentDescription = null, tint = CobaltPrimary)
                Text("App Update • v${release.versionName}")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${release.releaseTitle}\nRelease Date: ${release.releaseDate} • Installed: v$installedVersion",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ReleaseNoteCategoryBlock("New Features", release.newFeaturesList())
                ReleaseNoteCategoryBlock("Bug Fixes", release.bugFixesList())
                ReleaseNoteCategoryBlock("Performance Improvements", release.performanceList())
                ReleaseNoteCategoryBlock("Security Updates", release.securityList())

                if (release.updateInstructions.isNotBlank()) {
                    Text(
                        text = "Update Instructions: ${release.updateInstructions}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onUpdateNow,
                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                modifier = Modifier.testTag("update_now_button")
            ) {
                Text("Update Now")
            }
        },
        dismissButton = {
            TextButton(onClick = onLater) { Text("Update Later") }
        }
    )
}

@Composable
private fun MandatoryUpdateBlockingDialog(
    release: AppUpdateReleaseEntity,
    installedVersion: String,
    onOpenUpdateStore: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.SystemUpdate, contentDescription = null, tint = CrimsonAlert)
                Text("Update Required • v${release.versionName}")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CrimsonSoft,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Your installed version (v$installedVersion) is no longer supported (minimum required: v${release.minSupportedVersion}). Please install v${release.versionName} to continue safely.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonAlert,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Text(
                    text = "${release.releaseTitle} (${release.releaseDate})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                ReleaseNoteCategoryBlock("Security Updates", release.securityList())
                ReleaseNoteCategoryBlock("New Features", release.newFeaturesList())
                ReleaseNoteCategoryBlock("Bug Fixes", release.bugFixesList())
                ReleaseNoteCategoryBlock("Performance Improvements", release.performanceList())
                if (release.updateInstructions.isNotBlank()) {
                    Text(
                        text = release.updateInstructions,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenUpdateStore,
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert),
                modifier = Modifier.testTag("mandatory_update_now_button")
            ) {
                Text("Update Now")
            }
        }
    )
}

@Composable
private fun ReleaseNoteCategoryBlock(title: String, items: List<String>) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = CobaltPrimary
        )
        items.forEach { item ->
            Text(
                text = "• $item",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
