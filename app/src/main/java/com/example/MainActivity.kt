package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.OfficeOsAppShell
import com.example.ui.theme.OfficeOsTheme
import com.example.ui.viewmodel.HousekeepingViewModel
import com.example.ui.viewmodel.OfficeOsViewModel
import com.example.ui.viewmodel.ProfileViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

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
            OfficeOsTheme {
                val viewModel: OfficeOsViewModel = viewModel(factory = factory)
                val housekeepingViewModel: HousekeepingViewModel = viewModel(factory = hkFactory)
                val profileViewModel: ProfileViewModel = viewModel(factory = profileFactory)
                OfficeOsAppShell(
                    viewModel = viewModel,
                    housekeepingViewModel = housekeepingViewModel,
                    profileViewModel = profileViewModel
                )
            }
        }
    }
}
