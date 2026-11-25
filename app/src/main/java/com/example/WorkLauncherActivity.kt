package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.AllowedAppEntity
import com.example.data.local.UserRole
import com.example.device.DpcPolicyState
import com.example.device.KioskLauncherController
import com.example.device.KvDevicePolicyController
import com.example.ui.screens.LockedWorkLauncherHost
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.OfficeOsTheme
import com.example.ui.viewmodel.HousekeepingViewModel
import com.example.ui.viewmodel.OfficeOsViewModel
import com.example.ui.viewmodel.ProfileViewModel

/**
 * Dedicated Android Home Launcher Activity (CATEGORY_HOME + CATEGORY_DEFAULT, singleTask).
 *
 * Stability & Home-Button Guarantees:
 * - Registered persistently with `android:enabled="true"` and `launchMode="singleTask"` so
 *   pressing Android Home from Camera, Gallery, Phone, Contacts, or any approved corporate app
 *   delivers the HOME intent via `onNewIntent` straight back to this live launcher instance
 *   without activity recreation, flickering, or session loss.
 * - Never calls `releaseKioskPolicy` during transient bootstrap loading frames.
 * - Enforces DPC Lock Task / allowlist policies strictly when the employee or enabled-app set
 *   actually changes (idempotent policy key guard).
 * - Supports explicit Staff Shift Logout and Administrator-controlled Emergency Unlock.
 */
class WorkLauncherActivity : ComponentActivity() {

    private var dpcState by mutableStateOf(DpcPolicyState())
    private var latestAllowedApps: List<AllowedAppEntity> = emptyList()
    private var pendingAutoPinOnResume: Boolean = false

    private fun triggerPinScreenWhenReady() {
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            window.decorView.post {
                KioskLauncherController.startKioskLockTask(this)
                refreshDpcState()
            }
        } else {
            pendingAutoPinOnResume = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        KioskLauncherController.enableHomeLauncherComponent(this)
        refreshDpcState()

        val app = application as OfficeOsApplication
        val factory = OfficeOsViewModel.Factory(
            repository = app.repository,
            callDurationMonitor = app.callDurationMonitor
        )
        val hkFactory = HousekeepingViewModel.Factory(
            repository = app.housekeepingRepository
        )
        val profileFactory = ProfileViewModel.Factory(
            officeOsRepository = app.repository,
            profileRepository = app.profileRepository
        )

        setContent {
            OfficeOsTheme(darkTheme = true) {
                val viewModel: OfficeOsViewModel = viewModel(factory = factory)
                val housekeepingViewModel: HousekeepingViewModel = viewModel(factory = hkFactory)
                val profileViewModel: ProfileViewModel = viewModel(factory = profileFactory)
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                var hasExitedToLogin by remember { mutableStateOf(false) }
                var lastEnforcedPolicyKey by remember { mutableStateOf<String?>(null) }

                val enabledAppIdsKey = remember(uiState.allowedApps) {
                    uiState.allowedApps
                        .filter { it.isEnabled }
                        .joinToString(",") { "${it.id}:${it.packageName}" }
                }

                // Idempotent session & DPC enforcement — never triggers during bootstrap loading
                // and never loops between WorkLauncherActivity and MainActivity.
                LaunchedEffect(
                    uiState.isLoading,
                    uiState.preferences.activeUserId,
                    uiState.currentUser?.id,
                    uiState.currentUser?.role,
                    enabledAppIdsKey
                ) {
                    if (uiState.isLoading) return@LaunchedEffect

                    val activeUserId = uiState.preferences.activeUserId
                    val user = uiState.currentUser
                    val shouldExitToLogin = activeUserId == null ||
                        (user != null && user.role != UserRole.EMPLOYEE)

                    if (shouldExitToLogin) {
                        if (!hasExitedToLogin) {
                            hasExitedToLogin = true
                            KvDevicePolicyController.releaseKioskPolicy(this@WorkLauncherActivity)
                        }
                    } else if (user != null) {
                        hasExitedToLogin = false
                        val policyKey = "${user.id}|$enabledAppIdsKey"
                        if (lastEnforcedPolicyKey != policyKey) {
                            lastEnforcedPolicyKey = policyKey
                            latestAllowedApps = uiState.allowedApps
                            dpcState = KvDevicePolicyController.enforceKioskPolicy(
                                activity = this@WorkLauncherActivity,
                                allowedApps = uiState.allowedApps
                            )
                        }
                    }
                }

                if (uiState.isLoading && uiState.currentUser == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ObsidianDeep),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    LockedWorkLauncherHost(
                        viewModel = viewModel,
                        housekeepingViewModel = housekeepingViewModel,
                        profileViewModel = profileViewModel,
                        dpcState = dpcState,
                        onRequestLockTask = {
                            triggerPinScreenWhenReady()
                        },
                        onBeforeLaunchApprovedApp = {
                            // Keep Lock Task active whenever DPC authorizes multi-app Lock Task packages.
                            // On unprovisioned BYOD devices, release single-app screen pinning so Camera/Gallery
                            // can open cleanly; pressing Home then returns directly to this default Home launcher.
                            if (!dpcState.isLockTaskPermitted &&
                                KioskLauncherController.isLockTaskActive(this@WorkLauncherActivity)
                            ) {
                                KioskLauncherController.stopKioskLockTask(this@WorkLauncherActivity)
                            }
                        },
                        onRefreshDpcState = { refreshDpcState() },
                        onLogoutAndUnlock = {
                            if (!hasExitedToLogin) {
                                hasExitedToLogin = true
                                viewModel.shiftLogout {
                                    KvDevicePolicyController.releaseKioskPolicy(this@WorkLauncherActivity)
                                }
                            }
                        },
                        onEmergencyAdminUnlock = { adminId, adminPassword, onError ->
                            viewModel.emergencyAdminUnlock(
                                adminIdentifier = adminId,
                                adminPassword = adminPassword,
                                onUnlocked = {
                                    if (!hasExitedToLogin) {
                                        hasExitedToLogin = true
                                        KvDevicePolicyController.releaseKioskPolicy(this@WorkLauncherActivity)
                                    }
                                },
                                onError = onError
                            )
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Delivered when user presses Android Home button from Camera, Gallery, or any approved app.
        // Preserve active launcher UI state and refresh DPC/Home role status without recreating Activity.
        refreshDpcState()
    }

    override fun onResume() {
        super.onResume()
        refreshDpcState()
        if (pendingAutoPinOnResume && !dpcState.isLockTaskActive) {
            pendingAutoPinOnResume = false
            window.decorView.post {
                KioskLauncherController.startKioskLockTask(this)
                refreshDpcState()
            }
            return
        }
        // On Company-Managed Device Owner devices, automatically re-enter multi-app Lock Task if needed.
        if (dpcState.isLockTaskPermitted && !dpcState.isLockTaskActive) {
            window.decorView.post {
                KioskLauncherController.startKioskLockTask(this)
                refreshDpcState()
            }
        }
    }

    private fun refreshDpcState() {
        val updated = KvDevicePolicyController.inspectState(this, latestAllowedApps)
        if (updated != dpcState) {
            dpcState = updated
        }
    }
}
