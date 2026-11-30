package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.device.HousekeepingNotificationHelper
import com.example.device.configureAppCheck
import com.example.ui.screens.OfficeOsAppShell
import com.example.ui.theme.OfficeOsTheme
import com.example.ui.viewmodel.BatteryMonitoringViewModel
import com.example.ui.viewmodel.BatteryMonitoringViewModelFactory
import com.example.ui.viewmodel.CompanyVerificationViewModel
import com.example.ui.viewmodel.EnterprisePortalViewModel
import com.example.ui.viewmodel.HousekeepingViewModel
import com.example.ui.viewmodel.MasterOpsViewModel
import com.example.ui.viewmodel.OfficeOsViewModel
import com.example.ui.viewmodel.ProfileViewModel
import com.example.ui.viewmodel.WorkplaceModeViewModel

class MainActivity : ComponentActivity() {
    private val pendingMovementStaffId = mutableStateOf<String?>(null)
    private val pendingComplaintId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        captureDeepLink(intent)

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
        val masterOpsFactory = MasterOpsViewModel.Factory(
            repository = app.masterOpsRepository,
            movementMonitorEngine = app.movementMonitorEngine
        )
        val modeFactory = WorkplaceModeViewModel.Factory(
            repository = app.workplaceModeRepository
        )
        val enterpriseFactory = EnterprisePortalViewModel.Factory(
            repository = app.enterprisePortalRepository
        )
        val companyFactory = CompanyVerificationViewModel.Factory(
            repository = app.companyVerificationRepository,
            enterpriseDao = app.database.enterprisePortalDao(),
            secureVault = app.secureVault
        )
        val batteryFactory = BatteryMonitoringViewModelFactory(
            repository = app.batteryMonitoringRepository
        )

        setContent {
            OfficeOsTheme {
                val viewModel: OfficeOsViewModel = viewModel(factory = factory)
                val housekeepingViewModel: HousekeepingViewModel = viewModel(factory = hkFactory)
                val profileViewModel: ProfileViewModel = viewModel(factory = profileFactory)
                val masterOpsViewModel: MasterOpsViewModel = viewModel(factory = masterOpsFactory)
                val workplaceModeViewModel: WorkplaceModeViewModel = viewModel(factory = modeFactory)
                val enterpriseViewModel: EnterprisePortalViewModel = viewModel(factory = enterpriseFactory)
                val companyViewModel: CompanyVerificationViewModel = viewModel(factory = companyFactory)
                val batteryViewModel: BatteryMonitoringViewModel = viewModel(factory = batteryFactory)

                val movementStaffLink = pendingMovementStaffId.value
                LaunchedEffect(movementStaffLink) {
                    if (!movementStaffLink.isNullOrBlank()) {
                        masterOpsViewModel.setDeepLinkMovementStaff(movementStaffLink)
                        pendingMovementStaffId.value = null
                    }
                }
                val complaintLink = pendingComplaintId.value
                LaunchedEffect(complaintLink) {
                    if (!complaintLink.isNullOrBlank()) {
                        masterOpsViewModel.setDeepLinkComplaint(complaintLink)
                        pendingComplaintId.value = null
                    }
                }

                OfficeOsAppShell(
                    viewModel = viewModel,
                    housekeepingViewModel = housekeepingViewModel,
                    profileViewModel = profileViewModel,
                    masterOpsViewModel = masterOpsViewModel,
                    workplaceModeViewModel = workplaceModeViewModel,
                    enterpriseViewModel = enterpriseViewModel,
                    companyViewModel = companyViewModel,
                    batteryViewModel = batteryViewModel
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureDeepLink(intent)
    }

    private fun captureDeepLink(intent: Intent?) {
        val movementStaffId = intent?.getStringExtra(HousekeepingNotificationHelper.EXTRA_MOVEMENT_ALERT_STAFF_ID)
        if (!movementStaffId.isNullOrBlank()) {
            pendingMovementStaffId.value = movementStaffId
        }
        val complaintId = intent?.getStringExtra(HousekeepingNotificationHelper.EXTRA_COMPLAINT_ID)
        if (!complaintId.isNullOrBlank()) {
            pendingComplaintId.value = complaintId
        }
    }
}
