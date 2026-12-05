package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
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
import com.example.data.remote.CloudSyncStatusCard
import com.example.data.remote.CloudSyncStatusUiState
import com.example.ui.viewmodel.CompanyVerificationUiState
import com.example.ui.viewmodel.CompanyVerifyErrorType
import kotlinx.coroutines.delay
import java.io.File

/**
 * SCREEN 1: OFFICE OS Splash Screen
 * Revalidates previously verified company status on subsequent launches before routing.
 */
@Composable
fun OfficeOsSplashScreen(
    isRevalidating: Boolean,
    verifiedCompanyName: String?,
    onSplashFinished: () -> Unit
) {
    var revealed by remember { mutableStateOf(false) }
    var minDelayElapsed by remember { mutableStateOf(false) }

    val contentAlpha by animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "splash_alpha"
    )

    LaunchedEffect(Unit) {
        revealed = true
        delay(900L)
        minDelayElapsed = true
    }

    LaunchedEffect(minDelayElapsed, isRevalidating) {
        if (minDelayElapsed && !isRevalidating) {
            onSplashFinished()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(CobaltPrimary.copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.34f),
                        radius = size.maxDimension * 0.48f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(EmeraldLive.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.82f),
                        radius = size.maxDimension * 0.38f
                    )
                )
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .testTag("office_os_splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .alpha(contentAlpha),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = ObsidianElevated,
                border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.35f)),
                modifier = Modifier.size(92.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
                    Image(
                        painter = painterResource(id = R.drawable.kv_workplace_logo),
                        contentDescription = "OFFICE OS Emblem",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                    )
                }
            }

            Text(
                text = "OFFICE OS",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = IceText
            )

            Text(
                text = "MULTI-COMPANY ENTERPRISE WORKPLACE",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = CobaltBright,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    color = CobaltBright,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (!verifiedCompanyName.isNullOrBlank()) {
                        "Verifying $verifiedCompanyName workspace..."
                    } else {
                        "Initializing encrypted company gateway..."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = IceMuted
                )
            }
        }
    }
}

/**
 * SCREEN 2: Company Verification / Company Registration
 * Requires a verified active Company Code from backend/registry. Official Company Name is
 * strictly read-only and auto-populated from the verified organization record.
 */
@Composable
fun CompanyVerificationScreen(
    state: CompanyVerificationUiState,
    onCodeChanged: (String) -> Unit,
    onVerifyClick: () -> Unit,
    onContinueClick: () -> Unit,
    syncStatus: CloudSyncStatusUiState = CloudSyncStatusUiState(),
    onGoogleAuthSuccess: () -> Unit = {},
    onGoogleAuthError: (String) -> Unit = {},
    onForceSyncNow: () -> Unit = {}
) {
    val verified = state.pendingVerifiedCompany

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("company_verification_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
        ) {
            // Obsidian Hero Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(ObsidianDeep, Color(0xFF13213D))
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 28.dp)
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .align(Alignment.Center),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.kv_workplace_logo),
                            contentDescription = "OFFICE OS Logo",
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Column {
                            Text(
                                text = "OFFICE OS",
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold,
                                color = IceText
                            )
                            Text(
                                text = "COMPANY VERIFICATION & REGISTRATION",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = CobaltBright
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(
                            label = "STEP 1 OF 2 • TENANT CHECK",
                            containerColor = Color(0xFF0F2942),
                            contentColor = CobaltBright,
                            leadingDot = true
                        )
                        StatusPill(
                            label = "AES-256 KEYSTORE",
                            containerColor = ObsidianElevated,
                            contentColor = IceMuted
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Revoked / revalidation notice if previous company became inactive
                if (state.revalidationRevoked && !state.revalidationNotice.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = CrimsonSoft,
                        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = "Company access notice",
                                tint = CrimsonAlert
                            )
                            Column {
                                Text(
                                    text = "Company Re-Verification Required",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = CrimsonAlert,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = state.revalidationNotice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CrimsonAlert
                                )
                            }
                        }
                    }
                }

                // One-tap personal Google Account sync connection right at Step 1 so newly created
                // Company Codes & Admin updates sync automatically without ever sharing Admin's email.
                CloudSyncStatusCard(
                    syncStatus = syncStatus,
                    onGoogleAuthSuccess = onGoogleAuthSuccess,
                    onGoogleAuthError = onGoogleAuthError,
                    onForceSyncNow = onForceSyncNow
                )

                OfficeCard {
                    Text(
                        text = "Identify Your Organization",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Enter your assigned Company Code to verify your organization and unlock Staff or Admin login.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    // Required Field 1: Company Code
                    OutlinedTextField(
                        value = state.companyCodeInput,
                        onValueChange = onCodeChanged,
                        label = { Text("Company Code") },
                        placeholder = { Text("e.g. CARELONDTSS") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Business,
                                contentDescription = "Company code"
                            )
                        },
                        trailingIcon = {
                            if (state.companyCodeInput.isNotEmpty()) {
                                IconButton(onClick = { onCodeChanged("") }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = "Clear company code"
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { onVerifyClick() }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("company_code_input")
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Required Field 2: Official Company Name (Strictly Read-Only — auto-populated from verified backend record)
                    OutlinedTextField(
                        value = verified?.companyName ?: "",
                        onValueChange = {},
                        readOnly = true,
                        enabled = false,
                        label = { Text("Company Name (Auto-Verified)") },
                        placeholder = { Text("Retrieved automatically after verification") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (verified != null) Icons.Outlined.CheckCircle else Icons.Outlined.Lock,
                                contentDescription = "Official company name",
                                tint = if (verified != null) EmeraldLive else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        supportingText = {
                            Text(
                                text = "Official company name is fetched from the registered organization record and cannot be edited manually.",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("company_name_readonly_field")
                    )

                    // Distinct Error Feedback Cards
                    AnimatedVisibility(
                        visible = state.verifyErrorMessage != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut()
                    ) {
                        val errorType = state.verifyErrorType
                        val (bg, fg, title, icon) = when (errorType) {
                            CompanyVerifyErrorType.CONNECTION_ERROR -> Quadruple(
                                AmberSoft,
                                AmberShift,
                                "Connection Error",
                                Icons.Outlined.CloudOff
                            )
                            CompanyVerifyErrorType.INACTIVE -> Quadruple(
                                CrimsonSoft,
                                CrimsonAlert,
                                "Company Account Inactive",
                                Icons.Outlined.WarningAmber
                            )
                            else -> Quadruple(
                                CrimsonSoft,
                                CrimsonAlert,
                                "Invalid Company Code",
                                Icons.Outlined.ErrorOutline
                            )
                        }
                        Column {
                            Spacer(modifier = Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = bg,
                                border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("company_verify_error_card")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = title,
                                        tint = fg
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = fg
                                        )
                                        Text(
                                            text = when (errorType) {
                                                CompanyVerifyErrorType.INVALID_CODE ->
                                                    "Please check your Company Code and try again."
                                                CompanyVerifyErrorType.INACTIVE ->
                                                    state.verifyErrorMessage ?: "Company Account Inactive"
                                                CompanyVerifyErrorType.CONNECTION_ERROR ->
                                                    state.verifyErrorMessage ?: "Internet connection is required to verify your company."
                                                null -> state.verifyErrorMessage.orEmpty()
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = fg
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Verify / Retry Button
                    Button(
                        onClick = onVerifyClick,
                        enabled = !state.isVerifying && !state.isBusy && state.companyCodeInput.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("verify_company_button")
                    ) {
                        if (state.isVerifying) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Verifying Company...")
                        } else {
                            Icon(
                                imageVector = if (state.verifyErrorType == CompanyVerifyErrorType.CONNECTION_ERROR) {
                                    Icons.Outlined.Refresh
                                } else {
                                    Icons.Outlined.VerifiedUser
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (state.verifyErrorType == CompanyVerifyErrorType.CONNECTION_ERROR) {
                                    "Retry Verification"
                                } else {
                                    "VERIFY COMPANY CODE"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                // Verified Company Confirmation Panel + CONTINUE button
                AnimatedVisibility(
                    visible = verified != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut()
                ) {
                    if (verified != null) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = EmeraldSoft,
                            border = BorderStroke(1.5.dp, EmeraldLive.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("company_verified_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = EmeraldLive,
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.CheckCircle,
                                                contentDescription = "Company verified",
                                                tint = Color.White,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                    Column {
                                        Text(
                                            text = "COMPANY VERIFIED ✓",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = EmeraldLive
                                        )
                                        Text(
                                            text = "Company: ${verified.companyName}",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "CODE: ${verified.companyCode}",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = JetBrainsMonoFontFamily
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Button(
                                    onClick = onContinueClick,
                                    enabled = !state.isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .testTag("company_verified_continue_button")
                                ) {
                                    if (state.isBusy) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                    }
                                    Text(
                                        text = "CONTINUE",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Helpful registered company guidance note
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "REGISTERED ORGANIZATION ACCESS",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Enter the unique code issued by your company administrator (e.g. CARELONDTSS, ABCFACILITY, XYZWORKSPACE). All employee data is strictly isolated per verified company.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * SCREEN 3: Access Selection Screen
 * Shown after successful company verification. Displays verified company identity and offers
 * STAFF LOGIN, ADMIN LOGIN, and Change Company (blocked while an active work session is running).
 */
@Composable
fun AccessSelectionScreen(
    companyName: String,
    companyCode: String,
    companyLogoPath: String,
    hasActiveWorkSession: Boolean,
    revalidationNotice: String?,
    onSelectStaffLogin: () -> Unit,
    onSelectAdminLogin: () -> Unit,
    onChangeCompany: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("access_selection_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
        ) {
            // Verified Organization Hero Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(ObsidianDeep, Color(0xFF13213D))
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 28.dp)
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .align(Alignment.Center),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    StatusPill(
                        label = "COMPANY VERIFIED ✓",
                        containerColor = Color(0xFF064E3B),
                        contentColor = Color(0xFF34D399),
                        leadingDot = true
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        CompanyLogoAvatar(
                            companyName = companyName,
                            logoPath = companyLogoPath,
                            sizeDp = 58
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = companyName,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = IceText
                            )
                            Text(
                                text = "OFFICE OS • CODE: $companyCode",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = CobaltBright
                            )
                        }
                    }

                    if (!revalidationNotice.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = AmberSoft.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, AmberShift.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = revalidationNotice,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFDE68A),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Select Access Portal",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Authentication and all records are scoped exclusively to $companyName.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // STAFF LOGIN Card
                AccessPortalChoiceCard(
                    title = "STAFF LOGIN",
                    subtitle = "Staff & Supervisor portal for shift attendance, QR floor deployment, duty photos, and walkthroughs.",
                    badge = "EMPLOYEE & SUPERVISOR",
                    icon = Icons.Outlined.Badge,
                    accent = EmeraldLive,
                    badgeBg = EmeraldSoft,
                    testTag = "access_select_staff_button",
                    onClick = onSelectStaffLogin
                )

                // ADMIN LOGIN Card
                AccessPortalChoiceCard(
                    title = "ADMIN LOGIN",
                    subtitle = "Company Administrator command center for roster management, compliance reports, AI assistant, and tenant settings.",
                    badge = "COMPANY ADMIN & SUPER ADMIN",
                    icon = Icons.Outlined.AdminPanelSettings,
                    accent = CobaltPrimary,
                    badgeBg = CobaltContainer,
                    testTag = "access_select_admin_button",
                    onClick = onSelectAdminLogin
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Change Company Action (Guarded against active shift)
                OutlinedButton(
                    onClick = onChangeCompany,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("change_company_button")
                ) {
                    Icon(
                        imageVector = if (hasActiveWorkSession) Icons.Outlined.Lock else Icons.Outlined.SwapHoriz,
                        contentDescription = "Change company",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (hasActiveWorkSession) {
                            "Change Company (Locked During Active Shift)"
                        } else {
                            "Change Company"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                if (hasActiveWorkSession) {
                    Text(
                        text = "An active work shift is currently in progress. Complete your shift before switching to a different company.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberShift,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun AccessPortalChoiceCard(
    title: String,
    subtitle: String,
    badge: String,
    icon: ImageVector,
    accent: Color,
    badgeBg: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(28.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                StatusPill(
                    label = badge,
                    containerColor = badgeBg,
                    contentColor = accent
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = "Open $title",
                tint = accent
            )
        }
    }
}

@Composable
fun CompanyLogoAvatar(
    companyName: String,
    logoPath: String,
    sizeDp: Int = 48
) {
    val logoFile = remember(logoPath) {
        if (logoPath.isNotBlank()) File(logoPath).takeIf { it.exists() } else null
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianElevated,
        border = BorderStroke(1.dp, CobaltBright.copy(alpha = 0.35f)),
        modifier = Modifier.size(sizeDp.dp)
    ) {
        if (logoFile != null) {
            AsyncImage(
                model = logoFile,
                contentDescription = "$companyName logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val initials = companyName
                .split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercaseChar().toString() }
                .ifBlank { "CO" }
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = CobaltBright
                )
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
