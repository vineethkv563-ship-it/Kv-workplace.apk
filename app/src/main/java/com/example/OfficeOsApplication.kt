package com.example

import android.app.Application
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.SecureVault
import com.example.data.remote.SyncScheduler
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.OfficeOsRepository
import com.example.data.repository.ProfileRepository
import com.example.device.CallDurationMonitor
import com.example.device.ExcelReportExporter
import com.example.device.HousekeepingNotificationHelper
import com.example.device.HousekeepingPdfExporter
import com.example.device.LocationEngine
import com.example.device.WorkProfileInspector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OfficeOsApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: OfficeOsDatabase
        private set

    lateinit var secureVault: SecureVault
        private set

    lateinit var repository: OfficeOsRepository
        private set

    lateinit var housekeepingRepository: HousekeepingRepository
        private set

    lateinit var profileRepository: ProfileRepository
        private set

    lateinit var callDurationMonitor: CallDurationMonitor
        private set

    override fun onCreate() {
        super.onCreate()
        database = OfficeOsDatabase.getInstance(this)
        secureVault = SecureVault(this)
        callDurationMonitor = CallDurationMonitor(this)
        HousekeepingNotificationHelper.ensureChannel(this)

        val locationEngine = LocationEngine(this)

        repository = OfficeOsRepository(
            context = this,
            dao = database.officeOsDao(),
            housekeepingDao = database.housekeepingDao(),
            secureVault = secureVault,
            locationEngine = locationEngine,
            workProfileInspector = WorkProfileInspector(this),
            excelReportExporter = ExcelReportExporter(this)
        )

        housekeepingRepository = HousekeepingRepository(
            context = this,
            officeOsDao = database.officeOsDao(),
            housekeepingDao = database.housekeepingDao(),
            secureVault = secureVault,
            locationEngine = locationEngine,
            pdfExporter = HousekeepingPdfExporter(this)
        )

        profileRepository = ProfileRepository(
            officeOsDao = database.officeOsDao(),
            profileDao = database.profileDao()
        )

        appScope.launch {
            repository.ensureBootstrapData()
            housekeepingRepository.ensureBootstrapHousekeepingData()
        }

        SyncScheduler.schedulePeriodicSync(this)
    }
}
