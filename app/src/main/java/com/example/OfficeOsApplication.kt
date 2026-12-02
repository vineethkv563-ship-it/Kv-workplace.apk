package com.example

import android.app.Application
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.SecureVault
import com.example.data.remote.SyncScheduler
import com.example.data.repository.BatteryMonitoringRepository
import com.example.data.repository.CompanyVerificationRepository
import com.example.data.repository.EnterprisePortalRepository
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.MasterOpsRepository
import com.example.data.repository.OfficeOsRepository
import com.example.data.repository.ProfileRepository
import com.example.data.repository.WorkplaceModeRepository
import com.example.device.BatteryMonitorEngine
import com.example.device.CallDurationMonitor
import com.example.device.ExcelReportExporter
import com.example.device.HousekeepingNotificationHelper
import com.example.device.HousekeepingPdfExporter
import com.example.device.LocationEngine
import com.example.device.MovementMonitorEngine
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

    lateinit var masterOpsRepository: MasterOpsRepository
        private set

    lateinit var workplaceModeRepository: WorkplaceModeRepository
        private set

    lateinit var enterprisePortalRepository: EnterprisePortalRepository
        private set

    lateinit var companyVerificationRepository: CompanyVerificationRepository
        private set

    lateinit var callDurationMonitor: CallDurationMonitor
        private set

    lateinit var movementMonitorEngine: MovementMonitorEngine
        private set

    lateinit var batteryMonitorEngine: BatteryMonitorEngine
        private set

    var cloudSyncRepository: com.example.data.remote.FirestoreCloudSyncRepository? = null
        private set

    lateinit var batteryMonitoringRepository: BatteryMonitoringRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = OfficeOsDatabase.getInstance(this)
        secureVault = SecureVault(this)
        callDurationMonitor = CallDurationMonitor(this)
        movementMonitorEngine = MovementMonitorEngine(this)
        batteryMonitorEngine = BatteryMonitorEngine(this)
        HousekeepingNotificationHelper.ensureChannel(this)

        val locationEngine = LocationEngine(this)

        cloudSyncRepository = runCatching {
            if (com.google.firebase.FirebaseApp.getApps(this).isEmpty()) {
                com.google.firebase.FirebaseApp.initializeApp(this)
            }
            if (com.google.firebase.FirebaseApp.getApps(this).isNotEmpty()) {
                com.example.data.remote.FirestoreCloudSyncRepository(
                    context = this,
                    officeOsDao = database.officeOsDao(),
                    workplaceModeDao = database.workplaceModeDao(),
                    enterpriseDao = database.enterprisePortalDao(),
                    secureVault = secureVault
                )
            } else {
                null
            }
        }.getOrNull()

        repository = OfficeOsRepository(
            context = this,
            dao = database.officeOsDao(),
            housekeepingDao = database.housekeepingDao(),
            secureVault = secureVault,
            locationEngine = locationEngine,
            workProfileInspector = WorkProfileInspector(this),
            excelReportExporter = ExcelReportExporter(this),
            workplaceModeDao = database.workplaceModeDao(),
            enterpriseDao = database.enterprisePortalDao(),
            cloudSyncRepository = cloudSyncRepository
        )

        batteryMonitoringRepository = BatteryMonitoringRepository(
            context = this,
            batteryDao = database.batteryMonitoringDao(),
            officeOsDao = database.officeOsDao(),
            engine = batteryMonitorEngine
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

        masterOpsRepository = MasterOpsRepository(
            context = this,
            officeOsDao = database.officeOsDao(),
            housekeepingDao = database.housekeepingDao(),
            masterOpsDao = database.masterOpsDao(),
            secureVault = secureVault,
            workplaceModeDao = database.workplaceModeDao()
        )

        workplaceModeRepository = WorkplaceModeRepository(
            context = this,
            officeOsDao = database.officeOsDao(),
            workplaceModeDao = database.workplaceModeDao(),
            enterpriseDao = database.enterprisePortalDao(),
            cloudSyncRepository = cloudSyncRepository
        )

        enterprisePortalRepository = EnterprisePortalRepository(
            context = this,
            officeOsDao = database.officeOsDao(),
            enterpriseDao = database.enterprisePortalDao(),
            masterOpsDao = database.masterOpsDao(),
            housekeepingDao = database.housekeepingDao(),
            workplaceModeDao = database.workplaceModeDao(),
            secureVault = secureVault
        )

        companyVerificationRepository = CompanyVerificationRepository(
            context = this,
            officeOsDao = database.officeOsDao(),
            enterpriseDao = database.enterprisePortalDao(),
            secureVault = secureVault,
            cloudSyncRepository = cloudSyncRepository
        )

        appScope.launch {
            repository.ensureBootstrapData()
            housekeepingRepository.ensureBootstrapHousekeepingData()
            masterOpsRepository.ensureMasterBootstrapData()
            workplaceModeRepository.ensureBootstrapData()
            enterprisePortalRepository.ensureEnterpriseBootstrapData()
        }

        SyncScheduler.schedulePeriodicSync(this)
    }
}
