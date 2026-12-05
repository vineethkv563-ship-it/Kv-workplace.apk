package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ShiftContactType
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorShiftSlot
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.data.remote.CloudSyncStatusCard
import com.example.device.WorkAppLauncher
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
import com.example.ui.theme.ObsidianElevated
import com.example.ui.viewmodel.OfficeOsUiState

/**
 * Single Common Login screen for KV WORKPLACE.
 * Automatically detects the authenticated user's role (Staff, Supervisor, Company Admin, Super Admin)
 * and routes directly to their portal without separate login tabs or plaintext credential directories.
 */
@Composable
fun AuthScreen(
    uiState: OfficeOsUiState,
    modeConfig: WorkplaceModeConfigEntity = WorkplaceModeConfigEntity(),
    verifiedCompanyName: String = "",
    verifiedCompanyCode: String = "",
    isDefaultHomeLauncher: Boolean = false,
    onSwitchToPersonalHome: () -> Unit = {},
    onChangeCompany: (() -> Unit)? = null,
    onSignIn: (identifier: String, password: String, rememberMe: Boolean) -> Unit,
    onSavedShiftLogin: () -> Unit,
    onForgetSavedStaff: () -> Unit,
    onSupervisorDirectCallLogged: (SupervisorDeploymentEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    onClearError: () -> Unit,
    onForgotPasswordClick: (String) -> Unit = {},
    onGoogleAuthSuccess: () -> Unit = {},
    onGoogleAuthError: (String) -> Unit = {},
    onForceSyncNow: () -> Unit = {},
    onDisconnectCloudSync: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val savedStaff = uiState.savedStaffEmployee
    var showStandardForm by rememberSaveable(savedStaff?.id) { mutableStateOf(savedStaff == null) }
    var identifier by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var rememberMe by rememberSaveable { mutableStateOf(true) }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    var pendingCallSupervisor by remember { mutableStateOf<SupervisorDeploymentEntity?>(null) }

    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val target = pendingCallSupervisor
        pendingCallSupervisor = null
        if (target != null) {
            val res = WorkAppLauncher.callSupervisorDirectly(context, target.phoneNumber)
            onSupervisorDirectCallLogged(target)
            onShowMessage(
                res.fold(
                    onSuccess = { "Connecting to ${target.fullName}..." },
                    onFailure = { it.message ?: "Unable to place call." }
                )
            )
        }
    }

    fun triggerSupervisorCall(supervisor: SupervisorDeploymentEntity) {
        if (WorkAppLauncher.hasDirectCallPermission(context)) {
            val res = WorkAppLauncher.callSupervisorDirectly(context, supervisor.phoneNumber)
            onSupervisorDirectCallLogged(supervisor)
            onShowMessage(
                res.fold(
                    onSuccess = { "Calling ${supervisor.fullName} directly..." },
                    onFailure = { it.message ?: "Unable to place call." }
                )
            )
        } else {
            pendingCallSupervisor = supervisor
            callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    val verifiedCompanyId = uiState.preferences.verifiedCompanyId.orEmpty()
    val activeSupervisors = remember(uiState.supervisors, verifiedCompanyId) {
        val companyScoped = uiState.supervisors.filter { sup ->
            sup.isActive && (verifiedCompanyId.isBlank() || sup.companyId.isBlank() || sup.companyId.equals(verifiedCompanyId, ignoreCase = true))
        }
        companyScoped.sortedWith(
            compareBy<SupervisorDeploymentEntity>(
                { if (it.contactType == ShiftContactType.SHIFT_MOBILE) 0 else 1 },
                { it.priorityOrder },
                { it.fullName }
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            // Architectural Obsidian Top Identity Hero with KV Emblem
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(ObsidianDeep, Color(0xFF13213D))
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 26.dp)
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .align(Alignment.Center)
                ) {
                    if (onChangeCompany != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onChangeCompany,
                                modifier = Modifier.testTag("auth_change_company_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.SwapHoriz,
                                    contentDescription = "Change company",
                                    tint = CobaltBright,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Change Company", color = CobaltBright)
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.kv_workplace_logo),
                            contentDescription = "KV WORKPLACE Emblem",
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Column {
                            Text(
                                text = verifiedCompanyName.ifBlank { "KV WORKPLACE" },
                                style = MaterialTheme.typography.headlineLarge,
                                color = IceText
                            )
                            Text(
                                text = if (verifiedCompanyCode.isNotBlank()) {
                                    "KV WORKPLACE • VERIFIED CODE: $verifiedCompanyCode"
                                } else {
                                    "UNIFIED ENTERPRISE WORKFORCE PORTAL"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = CobaltBright
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = if (modeConfig.isDutyMode) "DUTY MODE" else "FESTIVAL MODE",
                            containerColor = if (modeConfig.isDutyMode) Color(0xFF064E3B) else AmberSoft,
                            contentColor = if (modeConfig.isDutyMode) Color(0xFF34D399) else AmberShift,
                            leadingDot = true
                        )
                        StatusPill(
                            label = "SINGLE COMMON LOGIN",
                            containerColor = ObsidianElevated,
                            contentColor = IceMuted
                        )
                    }
                }
            }

            // Unified Login Card & Supervisor Deployment Roster
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // When not yet connected, surface personal Google Account sync at top (above keyboard)
                if (!uiState.cloudSyncStatus.isConnected) {
                    CloudSyncStatusCard(
                        syncStatus = uiState.cloudSyncStatus,
                        onGoogleAuthSuccess = onGoogleAuthSuccess,
                        onGoogleAuthError = onGoogleAuthError,
                        onForceSyncNow = onForceSyncNow,
                        onDisconnectCloudSync = onDisconnectCloudSync
                    )
                }

                // Quick Shift Login card if staff previously enrolled on this device
                if (savedStaff != null && !showStandardForm) {
                    OfficeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                StatusPill(
                                    label = "SAVED STAFF ACCOUNT • READY FOR SHIFT",
                                    containerColor = EmeraldSoft,
                                    contentColor = EmeraldLive,
                                    leadingDot = true
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = savedStaff.fullName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${savedStaff.employeeCode} • ${savedStaff.department}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = CobaltPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${savedStaff.companyName} • ${savedStaff.shiftName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!uiState.authError.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CrimsonSoft,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = uiState.authError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CrimsonAlert,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Button(
                            onClick = onSavedShiftLogin,
                            enabled = !uiState.isBusy,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("saved_shift_login_button")
                        ) {
                            if (uiState.isBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = "Shift Login • Launch Work Mode",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    showStandardForm = true
                                    onClearError()
                                },
                                modifier = Modifier.testTag("use_common_login_button")
                            ) {
                                Text("Sign In with Another ID")
                            }
                            TextButton(
                                onClick = {
                                    onForgetSavedStaff()
                                    showStandardForm = true
                                    identifier = ""
                                    password = ""
                                },
                                modifier = Modifier.testTag("switch_saved_staff_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.SwitchAccount,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Forget Saved")
                            }
                        }
                    }
                } else {
                    // Single Common Login Form for Staff, Supervisor, Admin, and Super Admin
                    OfficeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Sign In to KV Workplace",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Enter your Employee ID or Admin Login ID. Your role and company portal are detected automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (savedStaff != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                onClick = {
                                    showStandardForm = false
                                    onClearError()
                                },
                                modifier = Modifier.testTag("back_to_saved_shift_login_button")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Quick Shift Login (${savedStaff.employeeCode})")
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        OutlinedTextField(
                            value = identifier,
                            onValueChange = {
                                identifier = it
                                onClearError()
                            },
                            label = { Text("Employee ID / Login ID") },
                            placeholder = { Text("Enter Employee ID or Admin ID") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Badge,
                                    contentDescription = null
                                )
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Next
                            ),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_identifier_input")
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                onClearError()
                            },
                            label = { Text("Password") },
                            placeholder = { Text("Enter your password") },
                            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!uiState.isBusy && identifier.isNotBlank() && password.isNotBlank()) {
                                        onSignIn(identifier, password, rememberMe)
                                    }
                                }
                            ),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_password_input")
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { rememberMe = !rememberMe }
                                    .padding(end = 8.dp)
                                    .testTag("auth_remember_me_toggle")
                            ) {
                                Checkbox(
                                    checked = rememberMe,
                                    onCheckedChange = { rememberMe = it }
                                )
                                Text(
                                    text = "Keep me signed in",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            TextButton(
                                onClick = { onForgotPasswordClick(identifier) },
                                modifier = Modifier.testTag("auth_forgot_password_button")
                            ) {
                                Text("Forgot Password?")
                            }
                        }

                        if (!uiState.authError.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CrimsonSoft,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = uiState.authError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CrimsonAlert,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Button(
                            onClick = { onSignIn(identifier, password, rememberMe) },
                            enabled = !uiState.isBusy && identifier.isNotBlank() && password.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("auth_submit_button")
                        ) {
                            if (uiState.isBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                            Text(
                                text = if (uiState.isBusy) "Signing In..." else "Sign In",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = "New staff members must create a personal password on first login. Accounts are securely scoped by company and role.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Compact Live Multi-Phone Cloud Sync badge when already connected
                if (uiState.cloudSyncStatus.isConnected) {
                    CloudSyncStatusCard(
                        syncStatus = uiState.cloudSyncStatus,
                        onGoogleAuthSuccess = onGoogleAuthSuccess,
                        onGoogleAuthError = onGoogleAuthError,
                        onForceSyncNow = onForceSyncNow,
                        onDisconnectCloudSync = onDisconnectCloudSync
                    )
                }

                // Supervisor Shift Deployment & Shift Mobile quick-call card
                SupervisorShiftDeploymentCard(
                    supervisors = activeSupervisors,
                    onCallClick = { supervisor -> triggerSupervisorCall(supervisor) }
                )

                if (isDefaultHomeLauncher) {
                    OutlinedButton(
                        onClick = onSwitchToPersonalHome,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("switch_personal_home_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Home,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Off Shift • Switch Back to Personal Home App")
                    }
                }

                // Clean BYOD privacy note
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VerifiedUser,
                        contentDescription = null,
                        tint = EmeraldLive,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "KV Workplace BYOD: Duty-hours protection applies only during active work shifts. Personal photos, messages, and private files remain untouched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun SupervisorShiftDeploymentCard(
    supervisors: List<SupervisorDeploymentEntity>,
    onCallClick: (SupervisorDeploymentEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    OfficeCard(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(EmeraldSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.SupportAgent,
                    contentDescription = "Supervisor Shift Deployment",
                    tint = EmeraldLive
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Supervisor Shift Deployment",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Tap any supervisor to call directly — no dialing required",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (supervisors.isEmpty()) {
            Text(
                text = "No supervisors assigned yet. Admin can deploy shift supervisors from the Admin Console.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                supervisors.forEach { supervisor ->
                    SupervisorDirectCallCard(
                        supervisor = supervisor,
                        onCallClick = { onCallClick(supervisor) }
                    )
                }
            }
        }
    }
}

@Composable
fun SupervisorDirectCallCard(
    supervisor: SupervisorDeploymentEntity,
    onCallClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isShiftMobile = supervisor.contactType == ShiftContactType.SHIFT_MOBILE
    val (slotLabel, badgeBg, badgeFg) = when {
        isShiftMobile -> Triple("SHIFT MOBILE • P${supervisor.priorityOrder}", CobaltContainer, CobaltPrimary)
        supervisor.shiftType == SupervisorShiftSlot.PRESENT_SHIFT -> Triple("PRESENT SHIFT", EmeraldSoft, EmeraldLive)
        supervisor.shiftType == SupervisorShiftSlot.STAFF_SHIFT -> Triple("STAFF SHIFT", CobaltContainer, CobaltPrimary)
        else -> Triple("NEXT SHIFT", AmberSoft, AmberShift)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onCallClick)
            .testTag("supervisor_call_card_${supervisor.id}"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                StatusPill(
                    label = slotLabel,
                    containerColor = badgeBg,
                    contentColor = badgeFg,
                    leadingDot = supervisor.shiftType == SupervisorShiftSlot.PRESENT_SHIFT
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = supervisor.fullName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${supervisor.roleTitle} • ${supervisor.department}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${supervisor.shiftName.ifBlank { supervisor.shiftWindow }} • ${supervisor.shiftWindow}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = supervisor.phoneNumber,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = CobaltPrimary
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Surface(
                shape = CircleShape,
                color = EmeraldLive,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Call,
                        contentDescription = "Call ${supervisor.fullName}",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
