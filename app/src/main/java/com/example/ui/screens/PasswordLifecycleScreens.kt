package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.example.data.repository.ForgotPasswordOtpDispatch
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

/**
 * Full-screen mandatory Change Password gate shown after first-time login (initial password)
 * or after an Admin-initiated password reset / forced change.
 * Dashboard access is strictly blocked until a personal permanent password is created.
 */
@Composable
fun MandatoryChangePasswordScreen(
    employee: EmployeeEntity,
    isBusy: Boolean,
    errorMessage: String?,
    onSubmitChange: (currentPassword: String, newPassword: String, confirmPassword: String) -> Unit,
    onSignOut: () -> Unit
) {
    var currentPwd by rememberSaveable { mutableStateOf("") }
    var newPwd by rememberSaveable { mutableStateOf("") }
    var confirmPwd by rememberSaveable { mutableStateOf("") }
    var showPwd by rememberSaveable { mutableStateOf(false) }

    val isStaffInitial = employee.initialPasswordActive && employee.role == UserRole.EMPLOYEE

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
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(ObsidianDeep, Color(0xFF142442))))
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 28.dp)
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 540.dp)
                        .align(Alignment.Center),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(
                        label = if (employee.initialPasswordActive) "FIRST-TIME LOGIN SECURITY" else "MANDATORY PASSWORD UPDATE",
                        containerColor = AmberSoft,
                        contentColor = AmberShift,
                        leadingDot = true
                    )
                    Text(
                        text = "Create Your Personal Password",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = IceText
                    )
                    Text(
                        text = "${employee.fullName} (${employee.employeeCode}) • ${employee.companyName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CobaltBright
                    )
                    Text(
                        text = if (isStaffInitial) {
                            "Your initial onboarding password works for first-time login only. Once changed, it is permanently disabled and cannot be reused."
                        } else if (employee.initialPasswordActive) {
                            "Your initial password works only for first-time login. Set a permanent personal password to unlock your portal."
                        } else {
                            "Your administrator requires a password update before continuing to your dashboard."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = IceMuted
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OfficeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Password Security Rules", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = "• Minimum 8 characters with letters and numbers\n• Cannot reuse the default initial password or your registered mobile number\n• Stored securely using salted PBKDF2-HMAC-SHA256 hashing",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!errorMessage.isNullOrBlank()) {
                            Surface(
                                color = CrimsonSoft,
                                border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CrimsonAlert,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        val visual = if (showPwd) VisualTransformation.None else PasswordVisualTransformation()
                        OutlinedTextField(
                            value = currentPwd,
                            onValueChange = { currentPwd = it },
                            label = {
                                Text(
                                    when {
                                        isStaffInitial -> "Initial First-Time Password"
                                        employee.initialPasswordActive -> "Initial Password"
                                        else -> "Current / Temporary Password"
                                    }
                                )
                            },
                            singleLine = true,
                            visualTransformation = visual,
                            trailingIcon = {
                                IconButton(onClick = { showPwd = !showPwd }) {
                                    Icon(
                                        imageVector = if (showPwd) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = "Toggle password visibility"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mandatory_current_password_input")
                        )
                        OutlinedTextField(
                            value = newPwd,
                            onValueChange = { newPwd = it },
                            label = { Text("New Personal Password") },
                            singleLine = true,
                            visualTransformation = visual,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mandatory_new_password_input")
                        )
                        OutlinedTextField(
                            value = confirmPwd,
                            onValueChange = { confirmPwd = it },
                            label = { Text("Confirm New Password") },
                            singleLine = true,
                            visualTransformation = visual,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mandatory_confirm_password_input")
                        )

                        Button(
                            onClick = { onSubmitChange(currentPwd, newPwd, confirmPwd) },
                            enabled = !isBusy && currentPwd.isNotBlank() && newPwd.isNotBlank() && confirmPwd.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("mandatory_submit_password_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Save New Password & Continue")
                        }

                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("mandatory_signout_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Secure Logout")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChangePasswordDialog(
    employee: EmployeeEntity,
    isBusy: Boolean,
    errorMessage: String?,
    onConfirm: (currentPassword: String, newPassword: String, confirmPassword: String) -> Unit,
    onDismiss: () -> Unit
) {
    var currentPwd by rememberSaveable { mutableStateOf("") }
    var newPwd by rememberSaveable { mutableStateOf("") }
    var confirmPwd by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.LockReset, contentDescription = null) },
        title = { Text("Change Password (${employee.employeeCode})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Minimum 8 characters with letters and digits. Cannot reuse default onboarding password or your mobile number.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = CrimsonAlert)
                }
                OutlinedTextField(
                    value = currentPwd,
                    onValueChange = { currentPwd = it },
                    label = { Text("Current Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("change_pwd_current")
                )
                OutlinedTextField(
                    value = newPwd,
                    onValueChange = { newPwd = it },
                    label = { Text("New Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("change_pwd_new")
                )
                OutlinedTextField(
                    value = confirmPwd,
                    onValueChange = { confirmPwd = it },
                    label = { Text("Confirm New Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("change_pwd_confirm")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(currentPwd, newPwd, confirmPwd) },
                enabled = !isBusy && currentPwd.isNotBlank() && newPwd.isNotBlank() && confirmPwd.isNotBlank(),
                modifier = Modifier.testTag("change_pwd_submit")
            ) {
                Text("Update Password")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Forgot Password Dialog supporting:
 * 1) Mobile OTP Self-Service Reset (default): Verify Employee ID & registered mobile -> 6-digit OTP -> Create new password.
 * 2) Admin-Assisted Reset Request fallback when registered mobile is unavailable.
 */
@Composable
fun ForgotPasswordRequestDialog(
    initialEmployeeCode: String,
    isBusy: Boolean,
    errorMessage: String?,
    otpDispatch: ForgotPasswordOtpDispatch?,
    onRequestOtp: (employeeCode: String, registeredMobile: String) -> Unit,
    onVerifyOtpAndReset: (employeeCode: String, registeredMobile: String, otpCode: String, newPassword: String, confirmPassword: String) -> Unit,
    onSubmitAdminRequest: (employeeCode: String, registeredMobile: String, reason: String) -> Unit,
    onClearOtp: () -> Unit,
    onDismiss: () -> Unit
) {
    var mode by rememberSaveable { mutableStateOf("OTP") }
    var empCode by rememberSaveable { mutableStateOf(initialEmployeeCode) }
    var mobile by rememberSaveable { mutableStateOf("") }
    var otpCode by rememberSaveable { mutableStateOf("") }
    var newPwd by rememberSaveable { mutableStateOf("") }
    var confirmPwd by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = {
            onClearOtp()
            onDismiss()
        },
        icon = { Icon(if (mode == "OTP") Icons.Outlined.Sms else Icons.Outlined.LockReset, contentDescription = null) },
        title = {
            Text(
                if (mode == "OTP") "Forgot Password • OTP Reset" else "Admin-Assisted Password Reset"
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = mode == "OTP",
                        onClick = { mode = "OTP" },
                        label = { Text("OTP Reset") },
                        modifier = Modifier.testTag("forgot_mode_otp")
                    )
                    FilterChip(
                        selected = mode == "ADMIN",
                        onClick = {
                            mode = "ADMIN"
                            onClearOtp()
                        },
                        label = { Text("Admin Request") },
                        modifier = Modifier.testTag("forgot_mode_admin")
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = CrimsonSoft,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonAlert,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (mode == "OTP") {
                    if (otpDispatch == null) {
                        Text(
                            text = "Enter your Employee ID and registered mobile number to receive a 6-digit verification OTP.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = empCode,
                            onValueChange = { empCode = it },
                            label = { Text("Employee ID / Login ID") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("forgot_pwd_emp_id")
                        )
                        OutlinedTextField(
                            value = mobile,
                            onValueChange = { mobile = it },
                            label = { Text("Registered Mobile Number") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("forgot_pwd_mobile")
                        )
                    } else {
                        Surface(
                            color = EmeraldSoft,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "OTP sent to ${otpDispatch.maskedMobile}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldLive
                                )
                                Text(
                                    text = "Expires in 10 minutes. Enter the 6-digit OTP and set your new personal password.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    color = CobaltContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "SMS Gateway Dispatch Code: ${otpDispatch.localVerificationCode}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = CobaltPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = otpCode,
                            onValueChange = { otpCode = it.filter(Char::isDigit).take(6) },
                            label = { Text("6-Digit OTP") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("forgot_pwd_otp_input")
                        )
                        OutlinedTextField(
                            value = newPwd,
                            onValueChange = { newPwd = it },
                            label = { Text("New Password (8+ chars, letters & digits)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("forgot_pwd_new_password")
                        )
                        OutlinedTextField(
                            value = confirmPwd,
                            onValueChange = { confirmPwd = it },
                            label = { Text("Confirm New Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("forgot_pwd_confirm_password")
                        )
                    }
                } else {
                    Text(
                        text = "If your registered mobile is unavailable, submit a reset request to your Company Administrator for identity verification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = empCode,
                        onValueChange = { empCode = it },
                        label = { Text("Employee ID (EMP ID)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forgot_pwd_emp_id")
                    )
                    OutlinedTextField(
                        value = mobile,
                        onValueChange = { mobile = it },
                        label = { Text("Registered Mobile Number") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forgot_pwd_mobile")
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text("Reason (optional)") },
                        placeholder = { Text("e.g. Forgot password / changed phone") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forgot_pwd_reason")
                    )
                }
            }
        },
        confirmButton = {
            if (mode == "OTP") {
                if (otpDispatch == null) {
                    Button(
                        onClick = { onRequestOtp(empCode, mobile) },
                        enabled = !isBusy && empCode.isNotBlank() && mobile.filter(Char::isDigit).length >= 10,
                        modifier = Modifier.testTag("forgot_pwd_send_otp_button")
                    ) {
                        Text(if (isBusy) "Sending..." else "Send 6-Digit OTP")
                    }
                } else {
                    Button(
                        onClick = { onVerifyOtpAndReset(otpDispatch.employeeCode, mobile, otpCode, newPwd, confirmPwd) },
                        enabled = !isBusy && otpCode.length == 6 && newPwd.isNotBlank() && confirmPwd.isNotBlank(),
                        modifier = Modifier.testTag("forgot_pwd_verify_otp_button")
                    ) {
                        Text(if (isBusy) "Verifying..." else "Verify & Reset")
                    }
                }
            } else {
                Button(
                    onClick = { onSubmitAdminRequest(empCode, mobile, reason) },
                    enabled = !isBusy && empCode.isNotBlank() && mobile.isNotBlank(),
                    modifier = Modifier.testTag("forgot_pwd_submit")
                ) {
                    Text("Submit Request")
                }
            }
        },
        dismissButton = {
            Row {
                if (mode == "OTP" && otpDispatch != null) {
                    TextButton(onClick = onClearOtp) { Text("Resend") }
                }
                TextButton(
                    onClick = {
                        onClearOtp()
                        onDismiss()
                    }
                ) {
                    Text("Cancel")
                }
            }
        }
    )
}
