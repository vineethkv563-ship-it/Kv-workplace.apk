package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorShiftSlot
import com.example.data.local.UserRole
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

@Composable
fun AuthScreen(
    uiState: OfficeOsUiState,
    isDefaultHomeLauncher: Boolean = false,
    onSwitchToPersonalHome: () -> Unit = {},
    onSignIn: (identifier: String, password: String, portalRole: String) -> Unit,
    onSavedShiftLogin: () -> Unit,
    onForgetSavedStaff: () -> Unit,
    onSupervisorDirectCallLogged: (SupervisorDeploymentEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    onUpdateServerUrl: (String) -> Unit,
    onTestConnection: () -> Unit,
    onClearError: () -> Unit
) {
    val context = LocalContext.current
    val savedStaff = uiState.savedStaffEmployee
    var selectedPortalRole by rememberSaveable { mutableStateOf(UserRole.EMPLOYEE) }
    val isEmployeePortal = selectedPortalRole == UserRole.EMPLOYEE
    val isSupervisorPortal = selectedPortalRole == UserRole.SUPERVISOR
    val isAdminPortal = selectedPortalRole == UserRole.ADMIN
    var identifier by rememberSaveable { mutableStateOf("EMP007") }
    var password by rememberSaveable { mutableStateOf("KVWork@2026") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var showServerConfig by rememberSaveable { mutableStateOf(false) }
    var serverUrlDraft by rememberSaveable(uiState.preferences.serverBaseUrl) {
        mutableStateOf(uiState.preferences.serverBaseUrl)
    }

    // Track which supervisor the staff tapped while requesting CALL_PHONE runtime permission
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

    val activeSupervisors = uiState.supervisors.filter { it.isActive }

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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.kv_workplace_logo),
                            contentDescription = "KV Workplace Emblem",
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Column {
                            Text(
                                text = "KV WORKPLACE",
                                style = MaterialTheme.typography.headlineLarge,
                                color = IceText
                            )
                            Text(
                                text = "CONTROLLED WORK LAUNCHER & STAFF PORTAL",
                                style = MaterialTheme.typography.labelSmall,
                                color = CobaltBright
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = if (uiState.isKeystoreBacked) "AES-256 KEYSTORE" else "ENCRYPTED VAULT",
                            containerColor = ObsidianElevated,
                            contentColor = IceText,
                            leadingDot = true
                        )
                        StatusPill(
                            label = "MANAGED LAUNCHER",
                            containerColor = ObsidianElevated,
                            contentColor = IceMuted
                        )
                    }
                }
            }

            // Login Sheet & Supervisor Deployment Roster
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Segmented Portal Switcher
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PortalTabButton(
                            label = "Staff",
                            icon = Icons.Outlined.Badge,
                            selected = isEmployeePortal,
                            testTag = "portal_employee_tab",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                selectedPortalRole = UserRole.EMPLOYEE
                                identifier = savedStaff?.employeeCode ?: "EMP007"
                                password = "KVWork@2026"
                                onClearError()
                            }
                        )
                        PortalTabButton(
                            label = "Supervisor",
                            icon = Icons.Outlined.SupportAgent,
                            selected = isSupervisorPortal,
                            testTag = "portal_supervisor_tab",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                selectedPortalRole = UserRole.SUPERVISOR
                                identifier = "SUP-101"
                                password = "KVSup@2026"
                                onClearError()
                            }
                        )
                        PortalTabButton(
                            label = "Admin",
                            icon = Icons.Outlined.AdminPanelSettings,
                            selected = isAdminPortal,
                            testTag = "portal_admin_tab",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                selectedPortalRole = UserRole.ADMIN
                                identifier = "admin"
                                password = "Admin@KV2026"
                                onClearError()
                            }
                        )
                    }
                }

                // STAGE 2: INSIDE-APP SHIFT LOGIN HUB (after 1st-time App Login saves ID & password!)
                if (isEmployeePortal && savedStaff != null) {
                    OfficeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                StatusPill(
                                    label = "APP LOGGED IN • READY FOR SHIFT",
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
                                    text = "Assigned Shift: ${savedStaff.shiftName}",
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

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Tap Shift Login to clock in, open KV Workplace Launcher, and automatically activate Default Home & Screen Pinning with zero extra clicks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = {
                                    onForgetSavedStaff()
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
                                Text("Switch Staff Account")
                            }
                        }
                    }
                } else {
                    // STAGE 1: First-Time Staff App Login (or Supervisor / Admin Console Login)
                    OfficeCard {
                        Text(
                            text = when {
                                isAdminPortal -> "Administrator Sign In"
                                isSupervisorPortal -> "Supervisor Walkthrough Login"
                                else -> "Staff App Login"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = when {
                                isAdminPortal -> "Control floor assignments, QR codes, live housekeeping monitor, allowed apps, and Excel/PDF reports."
                                isSupervisorPortal -> "Conduct floor walkthroughs, report cleaning complaints with photos, verify staff QR presence, and approve completions."
                                else -> "Step 1: Log in to the app once with your Employee ID & password. Then tap Shift Login inside the app to start your shift and lock the launcher."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        OutlinedTextField(
                            value = identifier,
                            onValueChange = {
                                identifier = it
                                onClearError()
                            },
                            label = {
                                Text(
                                    when {
                                        isAdminPortal -> "Admin Username"
                                        isSupervisorPortal -> "Supervisor ID"
                                        else -> "Employee ID"
                                    }
                                )
                            },
                            placeholder = {
                                Text(
                                    when {
                                        isAdminPortal -> "admin"
                                        isSupervisorPortal -> "SUP-101"
                                        else -> "EMP007"
                                    }
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = when {
                                        isAdminPortal -> Icons.Outlined.AdminPanelSettings
                                        isSupervisorPortal -> Icons.Outlined.SupportAgent
                                        else -> Icons.Outlined.Badge
                                    },
                                    contentDescription = null
                                )
                            },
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
                            label = { Text("Access Credential") },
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
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_password_input")
                        )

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

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = { onSignIn(identifier, password, selectedPortalRole) },
                            enabled = !uiState.isBusy,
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
                                text = when {
                                    isAdminPortal -> "Enter Admin Command Center"
                                    isSupervisorPortal -> "Open Supervisor Dashboard"
                                    else -> "App Login & Save Account"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "KV WORKPLACE ACCESS DIRECTORY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = when {
                                        isAdminPortal -> "Admin: admin  /  Admin@KV2026"
                                        isSupervisorPortal -> "Supervisor: SUP-101  /  KVSup@2026"
                                        else -> "Housekeeping Staff: EMP001–EMP007 or KV-1001  /  KVWork@2026"
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // SUPERVISOR SHIFT DEPLOYMENT ON 1ST PAGE (One-Tap Direct Call — Zero Dialing)
                if (isEmployeePortal) {
                    SupervisorShiftDeploymentCard(
                        supervisors = activeSupervisors,
                        onCallClick = { supervisor -> triggerSupervisorCall(supervisor) }
                    )
                }

                // Expandable Backend Server Endpoint Panel (Admin only or collapsible)
                OfficeCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showServerConfig = !showServerConfig },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Dns,
                                contentDescription = "Backend Server",
                                tint = CobaltPrimary
                            )
                            Column {
                                Text(
                                    text = "KV Workplace API Endpoint",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = uiState.preferences.serverBaseUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (showServerConfig) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = "Toggle server configuration"
                        )
                    }

                    AnimatedVisibility(visible = showServerConfig) {
                        Column(modifier = Modifier.padding(top = 14.dp)) {
                            OutlinedTextField(
                                value = serverUrlDraft,
                                onValueChange = { serverUrlDraft = it },
                                label = { Text("API Base URL") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("server_url_input")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudSync,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Test API")
                                }
                            }
                            if (!uiState.backendHealthStatus.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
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
                        }
                    }
                }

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

                // Clean BYOD Note (No location details shown on staff login)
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
                        text = "KV Workplace BYOD: Launches approved work apps only. Personal photos, private apps, and messages remain untouched.",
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
    val (slotLabel, badgeBg, badgeFg) = when (supervisor.shiftType) {
        SupervisorShiftSlot.PRESENT_SHIFT -> Triple("PRESENT SHIFT", EmeraldSoft, EmeraldLive)
        SupervisorShiftSlot.STAFF_SHIFT -> Triple("STAFF SHIFT", CobaltContainer, CobaltPrimary)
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
                    text = supervisor.shiftWindow,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Direct one-tap call action button (number hidden & managed by Admin)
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

@Composable
private fun PortalTabButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        tonalElevation = if (selected) 2.dp else 0.dp
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) CobaltPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
