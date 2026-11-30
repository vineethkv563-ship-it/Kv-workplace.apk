package com.example

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import java.io.FileOutputStream
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.SecureVault
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceMode
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.MasterOpsRepository
import com.example.data.repository.OfficeOsRepository
import com.example.data.repository.WorkplaceModeRepository
import com.example.device.ExcelReportExporter
import com.example.device.HousekeepingPdfExporter
import com.example.device.LocationEngine
import com.example.device.WorkAppLauncher
import com.example.device.WorkProfileInspector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkplaceModeAndMasterPortalTest {

    private lateinit var app: Application
    private lateinit var db: OfficeOsDatabase
    private lateinit var vault: SecureVault
    private lateinit var officeRepo: OfficeOsRepository
    private lateinit var hkRepo: HousekeepingRepository
    private lateinit var masterRepo: MasterOpsRepository
    private lateinit var modeRepo: WorkplaceModeRepository

    @Before
    fun setup(): Unit = runBlocking {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, OfficeOsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = SecureVault(app)
        val locationEngine = LocationEngine(app)
        officeRepo = OfficeOsRepository(
            context = app,
            dao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = locationEngine,
            workProfileInspector = WorkProfileInspector(app),
            excelReportExporter = ExcelReportExporter(app)
        )
        hkRepo = HousekeepingRepository(
            context = app,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = locationEngine,
            pdfExporter = HousekeepingPdfExporter(app)
        )
        masterRepo = MasterOpsRepository(
            context = app,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            masterOpsDao = db.masterOpsDao(),
            secureVault = vault
        )
        modeRepo = WorkplaceModeRepository(
            context = app,
            officeOsDao = db.officeOsDao(),
            workplaceModeDao = db.workplaceModeDao()
        )
        officeRepo.ensureBootstrapData()
        hkRepo.ensureBootstrapHousekeepingData()
        masterRepo.ensureMasterBootstrapData()
        modeRepo.ensureBootstrapData()
    }

    @After
    fun tearDown() {
        db.close()
        File(app.filesDir, "duty_photos").deleteRecursively()
    }

    @Test
    fun dutyAndFestivalModes_areAdminOnlyAndMutuallyExclusive(): Unit = runBlocking {
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val staff = db.officeOsDao().findEmployeeByCode("EMP001")!!

        // Default mode is DUTY (working hours) with supervisor photo access restricted
        val initial = modeRepo.modeConfigFlow.first()
        assertEquals(WorkplaceMode.DUTY, initial.activeMode)
        assertTrue(initial.isDutyMode)
        assertFalse(initial.isFestivalMode)
        assertFalse(initial.supervisorDutyPhotoAccess)

        // Staff and Supervisors must NOT be able to switch workplace mode
        assertTrue(modeRepo.switchWorkplaceMode(staff, WorkplaceMode.FESTIVAL, "Attempt").isFailure)
        assertTrue(modeRepo.switchWorkplaceMode(supervisor, WorkplaceMode.FESTIVAL, "Attempt").isFailure)

        // Admin switches to Festival Mode -> Duty Mode automatically disabled
        val festivalConfig = modeRepo.switchWorkplaceMode(
            admin = admin,
            targetMode = WorkplaceMode.FESTIVAL,
            festivalEventTitle = "Diwali Celebration 2026"
        ).getOrThrow()
        assertEquals(WorkplaceMode.FESTIVAL, festivalConfig.activeMode)
        assertTrue(festivalConfig.isFestivalMode)
        assertFalse(festivalConfig.isDutyMode)
        assertEquals("Diwali Celebration 2026", festivalConfig.festivalEventTitle)

        // Admin switches back to Duty Mode -> Festival Mode automatically disabled
        val dutyConfig = modeRepo.switchWorkplaceMode(
            admin = admin,
            targetMode = WorkplaceMode.DUTY
        ).getOrThrow()
        assertEquals(WorkplaceMode.DUTY, dutyConfig.activeMode)
        assertTrue(dutyConfig.isDutyMode)
        assertFalse(dutyConfig.isFestivalMode)
        assertEquals("", dutyConfig.festivalEventTitle)
    }

    @Test
    fun dutyPhotoCollection_storesInIsolatedDutyPhotosFolderInDutyModeAndBlocksInFestivalMode(): Unit = runBlocking {
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val staff = db.officeOsDao().findEmployeeByCode("EMP001")!!

        // Create a real valid JPEG file to simulate live camera capture URI for BitmapFactory decoding
        val tempCameraFile = File(app.cacheDir, "test_live_capture.jpg")
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.BLUE)
        FileOutputStream(tempCameraFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        val captureUri = Uri.fromFile(tempCameraFile)

        // 1. In DUTY MODE: official duty photo is saved into isolated `duty_photos/` folder
        val captured = modeRepo.captureOfficialDutyPhoto(
            employee = staff,
            sourceUri = captureUri,
            siteName = "KV Workplace HQ",
            building = "Tower A (HQ)",
            floorName = "2nd Floor",
            workArea = "North Pantry",
            activityCategory = "Floor Inspection",
            notes = "Post-sanitization verification"
        ).getOrThrow()

        assertTrue(
            "Duty photo must be stored inside isolated duty_photos folder",
            captured.filePath.contains("duty_photos")
        )
        assertTrue(File(captured.filePath).exists())
        assertEquals("EMP001", captured.employeeCode)
        assertEquals("2nd Floor", captured.floorName)
        assertEquals(1, modeRepo.allDutyPhotosFlow.first().size)

        // 2. Switch to FESTIVAL MODE -> Duty photo collection must be strictly disabled
        modeRepo.switchWorkplaceMode(admin, WorkplaceMode.FESTIVAL, "Annual Day").getOrThrow()
        val blockedInFestival = modeRepo.captureOfficialDutyPhoto(
            employee = staff,
            sourceUri = captureUri,
            siteName = "KV Workplace HQ",
            building = "Tower A (HQ)",
            floorName = "2nd Floor",
            workArea = "North Pantry",
            activityCategory = "Floor Inspection",
            notes = "Should be blocked during festival"
        )
        assertTrue("Duty photo capture must be rejected during Festival Mode", blockedInFestival.isFailure)
        assertEquals(1, modeRepo.allDutyPhotosFlow.first().size)

        // 3. Supervisor permission gating & Admin-only deletion
        assertTrue(modeRepo.setGlobalSupervisorDutyPhotoAccess(staff, true).isFailure)
        assertTrue(modeRepo.setGlobalSupervisorDutyPhotoAccess(admin, true).isSuccess)
        assertTrue(modeRepo.modeConfigFlow.first().supervisorDutyPhotoAccess)

        assertTrue(modeRepo.setSupervisorDutyPhotoPermission(admin, supervisor, true).isSuccess)
        assertTrue(db.officeOsDao().findEmployeeById(supervisor.id)!!.canAccessDutyPhotos)

        assertTrue(modeRepo.deleteDutyPhoto(supervisor, captured).isFailure)
        assertTrue(modeRepo.deleteDutyPhoto(admin, captured).isSuccess)
        assertEquals(0, modeRepo.allDutyPhotosFlow.first().size)
        assertFalse(File(captured.filePath).exists())

        tempCameraFile.delete()
    }

    @Test
    fun dialPhoneNumber_launchesNativeDialerForStaffAndSupervisorCalls() {
        val result = WorkAppLauncher.dialPhoneNumber(
            context = app,
            phoneNumber = "+91 98765-40101",
            contactLabel = "Rajesh Verma",
            preferDirectCall = false
        )
        assertTrue(result.isSuccess)
        val startedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_DIAL, startedIntent.action)
        assertEquals("tel:+919876540101", startedIntent.dataString)

        val emptyNumberResult = WorkAppLauncher.dialPhoneNumber(app, "   ", "Missing")
        assertTrue(emptyNumberResult.isFailure)
    }
}
