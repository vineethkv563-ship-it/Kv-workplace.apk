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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberCoroutineScope
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.AllowedAppEntity
import com.example.data.local.UserRole
import com.example.data.remote.attemptAutoSignIn
import com.example.data.remote.authStateFlow
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.example.device.DpcPolicyState
import com.example.device.HousekeepingNotificationHelper
import com.example.device.KioskLauncherController
import com.example.device.KvDevicePolicyController
import com.example.device.ShiftAutoExitEngine
import com.example.device.ShiftAutoExitScheduler
import com.example.device.StaffNotificationGuard
import com.example.device.configureAppCheck
import com.example.ui.screens.LockedWorkLauncherHost
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.OfficeOsTheme
import com.example.ui.viewmodel.BatteryMonitoringViewModel
import com.example.ui.viewmodel.BatteryMonitoringViewModelFactory
import com.example.ui.viewmodel.EnterprisePortalViewModel
import com.example.ui.viewmodel.HousekeepingViewModel
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsViewModel
import com.example.ui.viewmodel.ProfileViewModel
import com.example.ui.viewmodel.WorkplaceModeViewModel
import kotlinx.coroutines.delay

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
 * - Supports explicit Staff Shift Logout, OTP App Logout preserving shift, Duty/Festival Mode
 *   camera controls, Floor QR Scanning, and Administrator-controlled Emergency Unlock.
 */
class WorkLauncherActivity : ComponentActivity() {

    private var dpcState by mutableStateOf(DpcPolicyState())
    private var latestAllowedApps: List<AllowedAppEntity> = emptyList()
    private var pendingAutoPinOnResume: Boolean = false
    private var pendingComplaintDeepLink by mutableStateOf<String?>(null)
    private var launchGeneration by mutableIntStateOf(1)
    private var lastLaunchNonce: String? = null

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
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        captureDeepLinks(intent)
        captureLaunchIntent(intent, isNewIntent = false)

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
        val masterFactory = MasterOpsViewModel.Factory(
            repository = app.masterOpsRepository,
            movementMonitorEngine = app.movementMonitorEngine
        )
        val modeFactory = WorkplaceModeViewModel.Factory(
            repository = app.workplaceModeRepository
        )
        val enterpriseFactory = EnterprisePortalViewModel.Factory(
            repository = app.enterprisePortalRepository
        )
        val batteryFactory = BatteryMonitoringViewModelFactory(
            repository = app.batteryMonitoringRepository
        )

        setContent {
            OfficeOsTheme(darkTheme = true) {
                val viewModel: OfficeOsViewModel = viewModel(factory = factory)
                val housekeepingViewModel: HousekeepingViewModel = viewModel(factory = hkFactory)
                val profileViewModel: ProfileViewModel = viewModel(factory = profileFactory)
                val masterOpsViewModel: MasterOpsViewModel = viewModel(factory = masterFactory)
                val workplaceModeViewModel: WorkplaceModeViewModel = viewModel(factory = modeFactory)
                val enterpriseViewModel: EnterprisePortalViewModel = viewModel(factory = enterpriseFactory)
                val batteryViewModel: BatteryMonitoringViewModel = viewModel(factory = batteryFactory)
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val modeState by workplaceModeViewModel.uiState.collectAsStateWithLifecycle()
                val cloudScope = rememberCoroutineScope()
                val credentialManager = remember { CredentialManager.create(this@WorkLauncherActivity) }
                val firebaseAuth = remember { runCatching { Firebase.auth }.getOrNull() }
                val firebaseUser by remember(firebaseAuth) {
                    firebaseAuth?.authStateFlow() ?: kotlinx.coroutines.flow.flowOf(null)
                }.collectAsStateWithLifecycle(initialValue = firebaseAuth?.currentUser)

                LaunchedEffect(Unit) {
                    attemptAutoSignIn(
                        context = this@WorkLauncherActivity,
                        credentialManager = credentialManager,
                        onAuthSuccess = {},
                        onUnauthenticated = {},
                        scope = cloudScope
                    )
                }

                LaunchedEffect(uiState.currentUser?.companyId, uiState.preferences.verifiedCompanyId) {
                    val scopedCompanyId = uiState.currentUser?.companyId?.takeIf { it.isNotBlank() }
                        ?: uiState.preferences.verifiedCompanyId.orEmpty()
                    workplaceModeViewModel.setActiveCompanyScope(scopedCompanyId)
                }

                LaunchedEffect(
                    firebaseUser?.uid,
                    uiState.currentUser?.companyId,
                    uiState.preferences.verifiedCompanyId,
                    uiState.preferences.verifiedCompanyCode,
                    uiState.preferences.verifiedCompanyName
                ) {
                    if (firebaseUser != null) {
                        val cid = uiState.currentUser?.companyId?.takeIf { it.isNotBlank() }
                            ?: uiState.preferences.verifiedCompanyId?.takeIf { it.isNotBlank() }
                            ?: "comp-carelon"
                        val ccode = uiState.preferences.verifiedCompanyCode?.takeIf { it.isNotBlank() }
                            ?: "CARELONDTSS"
                        val cname = uiState.currentUser?.companyName?.takeIf { it.isNotBlank() }
                            ?: uiState.preferences.verifiedCompanyName?.takeIf { it.isNotBlank() }
                            ?: "Carelon"
                        viewModel.startLiveCloudSync(cid, ccode, cname, portalRole = "STAFF")
                        viewModel.updateActiveCloudPortalRole("STAFF")
                    } else {
                        viewModel.stopLiveCloudSync()
                    }
                }

                LaunchedEffect(pendingComplaintDeepLink) {
                    pendingComplaintDeepLink?.let {
                        masterOpsViewModel.setDeepLinkComplaint(it)
                        pendingComplaintDeepLink = null
                    }
                }

                // Enforce immediate session revocation if staff account or company is deactivated
                LaunchedEffect(uiState.currentUser?.id, uiState.currentUser?.isActive) {
                    val user = uiState.currentUser ?: return@LaunchedEffect
                    viewModel.validateCurrentSession(user.id)
                }

                // Privacy-preserving movement monitoring strictly during active shifts
                LaunchedEffect(uiState.currentUser?.id, uiState.activeSession?.id, uiState.activeSession?.status) {
                    masterOpsViewModel.syncShiftMovementMonitor(uiState.currentUser, uiState.activeSession)
                }

                // Duty-hours-only application battery monitoring (strictly paused off-duty)
                LaunchedEffect(uiState.currentUser?.id, uiState.activeSession?.id) {
                    val user = uiState.currentUser ?: return@LaunchedEffect
                    val session = uiState.activeSession ?: return@LaunchedEffect
                    while (true) {
                        batteryViewModel.captureDutySnapshot(user, session)
                        delay(15 * 60_000L)
                    }
                }

                var hasExitedToLogin by remember { mutableStateOf(false) }
                var lastEnforcedPolicyKey by remember { mutableStateOf<String?>(null) }

                val sessionAuthToken = uiState.preferences.authToken.orEmpty()
                val sessionActivationKey = remember(
                    uiState.currentUser?.id,
                    sessionAuthToken,
                    launchGeneration
                ) {
                    "${uiState.currentUser?.id.orEmpty()}|$sessionAuthToken|$launchGeneration"
                }

                // Whenever a fresh login intent or new auth token arrives, clear any prior exit or
                // policy-dedup guards so the launcher ALWAYS reinitializes completely.
                LaunchedEffect(launchGeneration, sessionAuthToken, uiState.preferences.activeUserId) {
                    if (!uiState.preferences.activeUserId.isNullOrBlank()) {
                        hasExitedToLogin = false
                        lastEnforcedPolicyKey = null
                    }
                }

                val enabledAppIdsKey = remember(uiState.allowedApps) {
                    uiState.allowedApps
                        .filter { it.isEnabled }
                        .joinToString(",") { "${it.id}:${it.packageName}" }
                }

                val activeDutyPolicy = modeState.dutyPolicy
                val activeWorkplaceMode = modeState.modeConfig.activeMode
                val isEmergencyUnlocked = uiState.activeSession?.emergencyUnlocked == true
                val shouldEnforceDutyRestrictions = activeDutyPolicy.shouldEnforceRestrictions(
                    activeWorkplaceMode = activeWorkplaceMode,
                    emergencyUnlocked = isEmergencyUnlocked
                )

                // Automatic Shift Completion Watcher (Foreground + Background WorkManager Guarantee):
                // Flow: Shift Ends -> Automatic Logout -> Staff Mode Ends -> Restrictions Released -> Personal Home Launcher Opens.
                LaunchedEffect(
                    uiState.isLoading,
                    uiState.currentUser?.id,
                    uiState.currentUser?.role,
                    uiState.activeSession?.id,
                    uiState.activeSession?.status,
                    uiState.activeSession?.nineHourUnlockAt,
                    activeDutyPolicy.blockClockTampering,
                    launchGeneration
                ) {
                    if (uiState.isLoading) return@LaunchedEffect
                    val user = uiState.currentUser ?: return@LaunchedEffect
                    if (user.role != UserRole.EMPLOYEE) return@LaunchedEffect
                    val session = uiState.activeSession ?: return@LaunchedEffect

                    while (true) {
                        val eval = ShiftAutoExitEngine.evaluateAutoExit(
                            session = session,
                            employee = user,
                            policy = activeDutyPolicy,
                            nowWallMs = System.currentTimeMillis(),
                            nowElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime()
                        )
                        if (eval.shouldAutoExit && !eval.clockTamperingDetected) {
                            if (!hasExitedToLogin) {
                                hasExitedToLogin = true
                                lastEnforcedPolicyKey = null
                                masterOpsViewModel.syncShiftMovementMonitor(null, null)
                                ShiftAutoExitScheduler.cancel(this@WorkLauncherActivity)
                                viewModel.autoShiftCompleteLogout(
                                    reason = "Automatic logout on shift completion"
                                ) {
                                    KvDevicePolicyController.releaseKioskPolicy(
                                        activity = this@WorkLauncherActivity,
                                        exitToLogin = false,
                                        switchToPersonalHome = true
                                    )
                                }
                            }
                            break
                        } else if (!eval.clockTamperingDetected && eval.remainingMillis > 0L) {
                            // Keep WorkManager scheduled at exact shift end even if screen turns off
                            ShiftAutoExitScheduler.scheduleForShift(
                                context = this@WorkLauncherActivity,
                                session = session,
                                remainingDelayMs = eval.remainingMillis
                            )
                        }
                        delay(15_000L)
                    }
                }

                // Reactive Duty Hours Phone Restriction enforcement (Staff Mode ONLY):
                // - Re-initializes cleanly on EVERY fresh login (keyed by sessionAuthToken + launchGeneration)
                // - Never activates Do Not Disturb (incoming supervisor/manager calls always ring normally)
                // - Automatically releases restrictions (without ending shift) on Festival Mode (per Admin policy),
                //   Admin global disable, or Remote/Local Emergency Unlock
                // - Automatically re-engages restrictions when Admin returns to Duty Mode
                LaunchedEffect(
                    uiState.isLoading,
                    uiState.preferences.activeUserId,
                    sessionAuthToken,
                    launchGeneration,
                    uiState.currentUser?.id,
                    uiState.currentUser?.role,
                    enabledAppIdsKey,
                    shouldEnforceDutyRestrictions,
                    activeDutyPolicy.blockNotificationShade,
                    activeDutyPolicy.blockSettingsApp,
                    activeDutyPolicy.blockRecentApps,
                    activeDutyPolicy.blockClockTampering
                ) {
                    if (uiState.isLoading) return@LaunchedEffect

                    latestDutyPolicy = activeDutyPolicy
                    latestShouldEnforce = shouldEnforceDutyRestrictions

                    val activeUserId = uiState.preferences.activeUserId
                    val user = uiState.currentUser
                    val isNonStaffPortalUser = user != null && user.role != UserRole.EMPLOYEE
                    val shouldExitLauncher = activeUserId == null || isNonStaffPortalUser

                    if (shouldExitLauncher) {
                        if (!hasExitedToLogin) {
                            hasExitedToLogin = true
                            lastEnforcedPolicyKey = null
                            masterOpsViewModel.syncShiftMovementMonitor(null, null)
                            ShiftAutoExitScheduler.cancel(this@WorkLauncherActivity)
                            if (isNonStaffPortalUser) {
                                // Admin / Super Admin / Supervisor belong in MainActivity portal, never in Staff launcher
                                KvDevicePolicyController.releaseKioskPolicy(
                                    activity = this@WorkLauncherActivity,
                                    exitToLogin = true,
                                    switchToPersonalHome = false
                                )
                            } else {
                                // Staff shift ended / logged out -> release restrictions & switch directly to personal Android home
                                KvDevicePolicyController.releaseKioskPolicy(
                                    activity = this@WorkLauncherActivity,
                                    exitToLogin = false,
                                    switchToPersonalHome = true
                                )
                            }
                        }
                    } else if (user != null) {
                        hasExitedToLogin = false
                        val policyKey = "${user.id}|$sessionAuthToken|$launchGeneration|$enabledAppIdsKey|" +
                            "$shouldEnforceDutyRestrictions|${activeDutyPolicy.blockNotificationShade}|" +
                            "${activeDutyPolicy.blockSettingsApp}|${activeDutyPolicy.blockRecentApps}|" +
                            "${activeDutyPolicy.blockClockTampering}"
                        if (lastEnforcedPolicyKey != policyKey) {
                            lastEnforcedPolicyKey = policyKey
                            latestAllowedApps = uiState.allowedApps
                            if (shouldEnforceDutyRestrictions) {
                                dpcState = KvDevicePolicyController.enforceKioskPolicy(
                                    activity = this@WorkLauncherActivity,
                                    allowedApps = uiState.allowedApps,
                                    policy = activeDutyPolicy,
                                    activeRole = user.role
                                )
                            } else {
                                // Release OS restrictions cleanly (e.g., Festival Mode or Remote Admin Unlock)
                                // without logging out or ending the staff member's active session.
                                KvDevicePolicyController.releaseKioskPolicy(
                                    activity = this@WorkLauncherActivity,
                                    exitToLogin = false,
                                    switchToPersonalHome = false
                                )
                                dpcState = KvDevicePolicyController.inspectState(
                                    context = this@WorkLauncherActivity,
                                    allowedApps = uiState.allowedApps,
                                    policy = activeDutyPolicy
                                )
                            }
                        }
                    }
                }

                if (uiState.isLoading && uiState.currentUser == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    LockedWorkLauncherHost(
                        viewModel = viewModel,
                        housekeepingViewModel = housekeepingViewModel,
                        profileViewModel = profileViewModel,
                        masterOpsViewModel = masterOpsViewModel,
                        workplaceModeViewModel = workplaceModeViewModel,
                        enterpriseViewModel = enterpriseViewModel,
                        dpcState = dpcState,
                        sessionActivationKey = sessionActivationKey,
                        onRequestLockTask = {
                            if (latestShouldEnforce) {
                                triggerPinScreenWhenReady()
                            }
                        },
                        onBeforeLaunchApprovedApp = {
                            if (!dpcState.isLockTaskPermitted &&
                                KioskLauncherController.isLockTaskActive(this@WorkLauncherActivity)
                            ) {
                                KioskLauncherController.stopKioskLockTask(this@WorkLauncherActivity)
                            }
                        },
                        onRefreshDpcState = { refreshDpcState() },
                        onLogoutAndUnlock = {
                            if (!hasExitedToLogin) {
                                masterOpsViewModel.attemptShiftLogoutWithNineHourGuard(uiState.currentUser) {
                                    hasExitedToLogin = true
                                    lastEnforcedPolicyKey = null
                                    masterOpsViewModel.syncShiftMovementMonitor(null, null)
                                    ShiftAutoExitScheduler.cancel(this@WorkLauncherActivity)
                                    viewModel.shiftLogout {
                                        KvDevicePolicyController.releaseKioskPolicy(
                                            activity = this@WorkLauncherActivity,
                                            exitToLogin = false,
                                            switchToPersonalHome = true
                                        )
                                    }
                                }
                            }
                        },
                        onAppLogoutPreservingShift = {
                            // Guarded: Only release restrictions when shift is unlocked or restrictions are not enforced
                            val activeShift = uiState.activeSession
                            val canRelease = activeShift == null ||
                                !shouldEnforceDutyRestrictions ||
                                activeShift.canNormalShiftLogout(
                                    serverNowMillis = System.currentTimeMillis(),
                                    currentElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                                    blockClockTampering = activeDutyPolicy.blockClockTampering
                                )
                            if (canRelease && !hasExitedToLogin) {
                                hasExitedToLogin = true
                                lastEnforcedPolicyKey = null
                                KvDevicePolicyController.releaseKioskPolicy(
                                    activity = this@WorkLauncherActivity,
                                    exitToLogin = false,
                                    switchToPersonalHome = true
                                )
                            }
                        },
                        onEmergencyAdminUnlock = { adminId, adminPassword, onError ->
                            val activeShiftSnapshot = uiState.activeSession
                            val activeStaffSnapshot = uiState.currentUser
                            viewModel.emergencyAdminUnlock(
                                adminIdentifier = adminId,
                                adminPassword = adminPassword,
                                onUnlocked = {
                                    masterOpsViewModel.notifyEarlyEmergencyAdminUnlock(
                                        employee = activeStaffSnapshot,
                                        activeShift = activeShiftSnapshot,
                                        adminId = adminId
                                    )
                                    if (!hasExitedToLogin) {
                                        hasExitedToLogin = true
                                        lastEnforcedPolicyKey = null
                                        masterOpsViewModel.syncShiftMovementMonitor(null, null)
                                        ShiftAutoExitScheduler.cancel(this@WorkLauncherActivity)
                                        KvDevicePolicyController.releaseKioskPolicy(
                                            activity = this@WorkLauncherActivity,
                                            exitToLogin = false,
                                            switchToPersonalHome = true
                                        )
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

    private var latestDutyPolicy: com.example.data.local.DutyRestrictionPolicyEntity =
        com.example.data.local.DutyRestrictionPolicyEntity()
    private var latestShouldEnforce: Boolean = true

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureDeepLinks(intent)
        captureLaunchIntent(intent, isNewIntent = true)
        refreshDpcState()
    }

    private fun captureLaunchIntent(intent: Intent?, isNewIntent: Boolean) {
        val isFreshLogin = intent?.getBooleanExtra(KioskLauncherController.EXTRA_FRESH_STAFF_LOGIN, false) == true
        val nonce = intent?.getStringExtra(KioskLauncherController.EXTRA_LAUNCH_NONCE)
        if (isNewIntent && (isFreshLogin || (!nonce.isNullOrBlank() && nonce != lastLaunchNonce))) {
            lastLaunchNonce = nonce
            pendingAutoPinOnResume = false
            KioskLauncherController.enableHomeLauncherComponent(this)
            launchGeneration += 1
        } else if (!nonce.isNullOrBlank()) {
            lastLaunchNonce = nonce
        }
    }

    override fun onDestroy() {
        pendingAutoPinOnResume = false
        super.onDestroy()
    }

    private fun captureDeepLinks(intent: Intent?) {
        val complaintId = intent?.getStringExtra(HousekeepingNotificationHelper.EXTRA_COMPLAINT_ID)
        if (!complaintId.isNullOrBlank()) pendingComplaintDeepLink = complaintId
    }

    override fun onResume() {
        super.onResume()
        refreshDpcState()
        StaffNotificationGuard.refreshStatus(this)
        if (!latestShouldEnforce) return

        StaffNotificationGuard.requestSweep(this)

        if (pendingAutoPinOnResume && !dpcState.isLockTaskActive) {
            pendingAutoPinOnResume = false
            window.decorView.post {
                KioskLauncherController.startKioskLockTask(this)
                refreshDpcState()
            }
            return
        }
        if (dpcState.isLockTaskPermitted && !dpcState.isLockTaskActive) {
            window.decorView.post {
                KioskLauncherController.startKioskLockTask(this)
                refreshDpcState()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // If a BYOD staff user pulls down the notification shade while Staff Mode is enforced,
        // immediately sweep any unauthorized third-party notifications so they cannot tap or reply.
        if (!hasFocus && latestShouldEnforce) {
            StaffNotificationGuard.requestSweep(this)
        }
    }

    private fun refreshDpcState() {
        val updated = KvDevicePolicyController.inspectState(this, latestAllowedApps, latestDutyPolicy)
        if (updated != dpcState) {
            dpcState = updated
        }
        StaffNotificationGuard.refreshStatus(this)
    }
}
