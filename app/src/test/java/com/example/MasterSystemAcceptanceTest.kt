package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppUpdatePublicationStatus
import com.example.data.local.AppUpdateType
import com.example.data.local.ComplaintPriority
import com.example.data.local.ComplaintStatus
import com.example.data.local.FeedbackCategory
import com.example.data.local.FeedbackPriority
import com.example.data.local.FeedbackStatus
import com.example.data.local.MovementAlertStatus
import com.example.data.local.MovementDataAvailability
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.OtpPurpose
import com.example.data.local.SecureVault
import com.example.data.local.ShiftStatus
import com.example.data.local.UserRole
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.MasterOpsRepository
import com.example.data.repository.OfficeOsRepository
import com.example.device.AppUpdateManager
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
import org.junit.Assert.assertNull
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
class MasterSystemAcceptanceTest {

    private lateinit var context: Context
    private lateinit var db: OfficeOsDatabase
    private lateinit var vault: SecureVault
    private lateinit var officeRepo: OfficeOsRepository
    private lateinit var hkRepo: HousekeepingRepository
    private lateinit var masterRepo: MasterOpsRepository

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OfficeOsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = SecureVault(context)
        val locationEngine = LocationEngine(context)
        officeRepo = OfficeOsRepository(
            context = context,
            dao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = locationEngine,
            workProfileInspector = WorkProfileInspector(context),
            excelReportExporter = ExcelReportExporter(context)
        )
        hkRepo = HousekeepingRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = locationEngine,
            pdfExporter = HousekeepingPdfExporter(context)
        )
        masterRepo = MasterOpsRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            masterOpsDao = db.masterOpsDao(),
            secureVault = vault
        )
        vault.clearSession()
        vault.clearEnrolledStaffCredentials()
        officeRepo.ensureBootstrapData()
        hkRepo.ensureBootstrapHousekeepingData()
        masterRepo.ensureMasterBootstrapData()
    }

    @After
    fun tearDown() {
        runBlocking {
            vault.clearSession()
            vault.clearEnrolledStaffCredentials()
        }
        db.close()
    }

    @Test
    fun otpLogin_andTwoStepAppLogout_preservesActiveShift() = runBlocking {
        val now = 1_750_000_000_000L

        // Wrong mobile number rejected
        val badPhone = masterRepo.requestOtp("EMP007", "9999999999", OtpPurpose.LOGIN, UserRole.EMPLOYEE, now)
        assertTrue(badPhone.isFailure)

        // Registered phone succeeds
        val dispatch = masterRepo.requestOtp("EMP007", "9876540007", OtpPurpose.LOGIN, UserRole.EMPLOYEE, now)
            .getOrThrow()
        assertEquals(6, dispatch.offlineDemoOtp.length)

        // Wrong OTP fails, correct OTP succeeds
        val wrongVerify = masterRepo.verifyLoginOtp("EMP007", "9876540007", "000000", UserRole.EMPLOYEE, now + 1000L)
        assertTrue(wrongVerify.isFailure)

        val staff = masterRepo.verifyLoginOtp("EMP007", "9876540007", dispatch.offlineDemoOtp, UserRole.EMPLOYEE, now + 2000L)
            .getOrThrow()
        assertEquals("EMP007", staff.employeeCode)

        // Start a tracked floor shift
        val shift = masterRepo.startFloorShift(staff, "7th Floor", "Restroom", now + 5000L).getOrThrow()
        assertEquals(ShiftStatus.ACTIVE, shift.status)

        // Two-step OTP App Logout MUST preserve the active shift in Room DB
        val logoutOtp = masterRepo.requestOtp("EMP007", "9876540007", OtpPurpose.APP_LOGOUT, UserRole.EMPLOYEE, now + 10_000L)
            .getOrThrow()
        val shiftPreserved = masterRepo.verifyAppLogoutOtpPreservingShift(
            user = staff,
            mobileNumber = "9876540007",
            otpInput = logoutOtp.offlineDemoOtp,
            nowMillis = now + 12_000L
        ).getOrThrow()
        assertTrue(shiftPreserved)

        val stillActive = db.officeOsDao().getActiveSession(staff.id)
        assertNotNull("Active shift MUST remain running after App Logout", stillActive)
        assertEquals(shift.id, stillActive?.id)
        assertEquals(ShiftStatus.ACTIVE, stillActive?.status)
    }

    @Test
    fun nineHourShiftLock_andAdminEmergencyUnlock_withAuditTrail() = runBlocking {
        val now = 1_750_000_000_000L
        val staff = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!

        val shift = masterRepo.startFloorShift(staff, "7th Floor", "Pantry", now).getOrThrow()
        assertEquals(now + MasterOpsRepository.NINE_HOURS_MS, shift.nineHourUnlockAt)

        // 4 hours later: normal shift logout MUST be blocked
        val earlyFail = masterRepo.attemptShiftLogout(staff, now + 4L * 3_600_000L)
        assertTrue("Early shift logout must fail before 9 hours", earlyFail.isFailure)

        // Non-admin cannot issue emergency unlock
        val forbiddenUnlock = masterRepo.adminEmergencyUnlockShift(staff, staff.id, "Trying bypass", now + 4L * 3_600_000L)
        assertTrue(forbiddenUnlock.isFailure)

        // Admin issues Emergency Shift Unlock with mandatory reason
        val unlockRecord = masterRepo.adminEmergencyUnlockShift(
            admin = admin,
            targetEmployeeId = staff.id,
            reason = "Medical family emergency approved by site manager",
            nowMillis = now + 4L * 3_600_000L
        ).getOrThrow()
        assertEquals("admin", unlockRecord.adminCode)

        // Now staff can complete Shift Logout cleanly
        val completed = masterRepo.attemptShiftLogout(staff, now + 4L * 3_600_000L + 60_000L).getOrThrow()
        assertNotNull(completed)
        assertEquals(ShiftStatus.COMPLETED, completed?.status)
        assertNull(db.officeOsDao().getActiveSession(staff.id))

        val unlocks = masterRepo.emergencyUnlocksFlow.first()
        assertTrue(unlocks.any { it.id == unlockRecord.id })
    }

    @Test
    fun dynamicFloors_appearAutomaticallyInSupervisorFloorStaffDetails() = runBlocking {
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val newFloor = masterRepo.addDynamicFloor(admin, "8th Floor").getOrThrow()

        val groups = masterRepo.buildFloorStaffGroups(
            floors = masterRepo.floorsFlow.first(),
            areas = masterRepo.areasFlow.first(),
            employees = db.officeOsDao().observeAllEmployees().first(),
            assignments = db.housekeepingDao().getAllAssignmentsSnapshot(),
            attendanceSessions = db.officeOsDao().observeAllAttendance().first(),
            movementAlerts = masterRepo.movementAlertsFlow.first(),
            nowMillis = System.currentTimeMillis()
        )
        assertTrue(
            "Newly added dynamic floor '8th Floor' must appear automatically",
            groups.any { it.floor.id == newFloor.id && it.floor.name == "8th Floor" }
        )
    }

    @Test
    fun fourStepComplaint_floorIsolation_atomicClaim_slaEscalation_andMandatoryPhoto() = runBlocking {
        val now = 1_750_000_000_000L
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val staffFloor7A = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val staffFloor7B = db.officeOsDao().findEmployeeByCode("EMP002")!!
        val staffFloor3 = db.officeOsDao().findEmployeeByCode("EMP003")!!

        masterRepo.startFloorShift(staffFloor7A, "7th Floor", "Restroom", now).getOrThrow()
        masterRepo.startFloorShift(staffFloor7B, "7th Floor", "Pantry", now).getOrThrow()
        masterRepo.startFloorShift(staffFloor3, "3rd Floor", "Workstation", now).getOrThrow()

        val complaint = masterRepo.submitFourStepComplaint(
            reporter = supervisor,
            floorName = "7th Floor",
            areaName = "Restroom",
            specificLocation = "Gents Restroom",
            category = "Water Spill / Slip Hazard",
            priority = ComplaintPriority.HIGH,
            description = "Water spill near washbasin",
            beforePhotoPath = null,
            nowMillis = now
        ).getOrThrow()

        // Floor-wise isolation: 3rd Floor staff must NOT see or claim 7th Floor complaint
        val floor3Visible = masterRepo.getAuthorizedComplaints(
            user = staffFloor3,
            allComplaints = listOf(complaint),
            activeShift = db.officeOsDao().getActiveSession(staffFloor3.id)
        )
        assertTrue("3rd Floor staff must not see 7th Floor complaint", floor3Visible.isEmpty())
        assertTrue(masterRepo.claimComplaintAtomically(staffFloor3, complaint.id, now + 60_000L).isFailure)

        // 5-min start SLA escalation: marks START_TIME_OVERDUE without auto-starting
        val escalatedStart = masterRepo.evaluateComplaintSlas(now + 6L * 60_000L)
        assertTrue(escalatedStart >= 1)
        val afterStartSla = db.housekeepingDao().findComplaintById(complaint.id)!!
        assertEquals(ComplaintStatus.START_TIME_OVERDUE, afterStartSla.status)
        assertNull("SLA monitor must NEVER auto-start a complaint", afterStartSla.startedAt)

        // Atomic WORK IN PROGRESS claim: Staff A claims, Staff B is blocked cleanly
        val claimed = masterRepo.claimComplaintAtomically(staffFloor7A, complaint.id, now + 7L * 60_000L).getOrThrow()
        assertEquals(ComplaintStatus.IN_PROGRESS, claimed.status)
        val doubleClaim = masterRepo.claimComplaintAtomically(staffFloor7B, complaint.id, now + 7L * 60_000L + 5000L)
        assertTrue("Second staff member must not double-claim complaint", doubleClaim.isFailure)

        // 15-min completion SLA escalation: marks COMPLETION_TIME_OVERDUE without auto-closing
        val escalatedComplete = masterRepo.evaluateComplaintSlas(now + 25L * 60_000L)
        assertTrue(escalatedComplete >= 1)
        val afterCompSla = db.housekeepingDao().findComplaintById(complaint.id)!!
        assertEquals(ComplaintStatus.COMPLETION_TIME_OVERDUE, afterCompSla.status)
        assertNull("SLA monitor must NEVER auto-close a complaint", afterCompSla.completedAt)

        // Mandatory completion photo: missing photo rejected, real file accepted
        assertTrue(
            masterRepo.completeComplaintWithMandatoryPhoto(staffFloor7A, complaint.id, null, "Cleaned").isFailure
        )
        val photoFile = File(context.cacheDir, "test_after_photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val resolved = masterRepo.completeComplaintWithMandatoryPhoto(
            staff = staffFloor7A,
            complaintId = complaint.id,
            afterPhotoPath = photoFile.absolutePath,
            remarks = "Mopped dry and sanitized",
            nowMillis = now + 26L * 60_000L
        ).getOrThrow()
        assertEquals(ComplaintStatus.RESOLVED, resolved.status)
        assertNotNull(resolved.completedAt)
    }

    @Test
    fun privacyPreservingMovementMonitoring_handlesAvailability_deduplication_autoResolve_andNeverEndsShift() = runBlocking {
        val now = 1_750_000_000_000L
        val staff = db.officeOsDao().findEmployeeByCode("EMP004")!!
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!

        val shift = masterRepo.startFloorShift(staff, "5th Floor", "Workstation", now).getOrThrow()

        // Sensor unavailable or battery restricted must NEVER fire false alert
        assertNull(
            masterRepo.evaluateStaffMovementHeartbeat(
                employee = staff,
                lastMovementAt = now,
                dataAvailability = MovementDataAvailability.UNAVAILABLE,
                nowMillis = now + 20L * 60_000L
            )
        )
        assertNull(
            masterRepo.evaluateStaffMovementHeartbeat(
                employee = staff,
                lastMovementAt = now,
                dataAvailability = MovementDataAvailability.BATTERY_RESTRICTED,
                nowMillis = now + 20L * 60_000L
            )
        )

        // 16 min continuous inactivity with AVAILABLE sensor fires ONE alert
        val alert = masterRepo.evaluateStaffMovementHeartbeat(
            employee = staff,
            lastMovementAt = now,
            dataAvailability = MovementDataAvailability.AVAILABLE,
            nowMillis = now + 16L * 60_000L
        )
        assertNotNull(alert)
        assertEquals(MovementAlertStatus.MOVEMENT_ALERT, alert?.status)

        // Repeated heartbeat for same incident returns same alert (no spam)
        val repeat = masterRepo.evaluateStaffMovementHeartbeat(
            employee = staff,
            lastMovementAt = now,
            dataAvailability = MovementDataAvailability.AVAILABLE,
            nowMillis = now + 18L * 60_000L
        )
        assertEquals(alert?.id, repeat?.id)

        // Supervisor acknowledges & marks checked — staff shift MUST remain ACTIVE
        val checked = masterRepo.updateMovementAlertAction(
            actor = supervisor,
            alertId = alert!!.id,
            newStatus = MovementAlertStatus.CHECKED,
            remarks = "Spoke with staff on 5th floor, taking brief water rest",
            nowMillis = now + 19L * 60_000L
        ).getOrThrow()
        assertEquals(MovementAlertStatus.CHECKED, checked.status)
        val activeShiftAfterAlert = db.officeOsDao().getActiveSession(staff.id)
        assertNotNull("Movement alert must NEVER terminate staff shift", activeShiftAfterAlert)
        assertEquals(shift.id, activeShiftAfterAlert?.id)

        // Second incident later -> movement resumes -> auto-resolves as MOVEMENT_RESUMED
        val secondIncidentStart = now + 40L * 60_000L
        val alert2 = masterRepo.evaluateStaffMovementHeartbeat(
            employee = staff,
            lastMovementAt = secondIncidentStart,
            dataAvailability = MovementDataAvailability.AVAILABLE,
            nowMillis = secondIncidentStart + 16L * 60_000L
        )
        assertNotNull(alert2)
        val resumed = masterRepo.evaluateStaffMovementHeartbeat(
            employee = staff,
            lastMovementAt = secondIncidentStart + 18L * 60_000L,
            dataAvailability = MovementDataAvailability.AVAILABLE,
            nowMillis = secondIncidentStart + 18L * 60_000L + 5000L
        )
        assertEquals(MovementAlertStatus.MOVEMENT_RESUMED, resumed?.status)
    }

    @Test
    fun appUpdatesAndVersionManagement_zeroNoise_optional_mandatory_safeUrl_andZeroDataLoss() = runBlocking {
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val staff = db.officeOsDao().findEmployeeByCode("EMP005")!!
        val now = 1_750_000_000_000L

        // Create active shift + employee baseline to prove updates never wipe operational data
        val activeShift = masterRepo.startFloorShift(staff, "2nd Floor", "Pantry", now).getOrThrow()
        val employeeCountBefore = db.officeOsDao().observeAllEmployees().first().size

        // 1. No published updates -> zero update banner shown
        val initialEval = AppUpdateManager.evaluatePublishedReleases(
            installedVersion = "1.0.0",
            publishedReleases = db.masterOpsDao().getPublishedAppReleasesSnapshot(),
            nowMillis = now
        )
        assertFalse(initialEval.updateAvailable)
        assertFalse(initialEval.shouldShowBanner(null))

        // 2. Untrusted HTTP or direct .apk download URLs MUST be strictly rejected
        assertFalse(AppUpdateManager.isVerifiedUpdateUrl("http://example.com/app"))
        assertFalse(AppUpdateManager.isVerifiedUpdateUrl("https://evil.example.com/kv-workplace.apk"))
        assertTrue(
            masterRepo.createAppRelease(
                admin = admin,
                versionName = "1.2.0",
                minSupportedVersion = "1.0.0",
                updateType = AppUpdateType.OPTIONAL,
                title = "Unsafe Release",
                newFeatures = listOf("Feature"),
                bugFixes = emptyList(),
                performanceImprovements = emptyList(),
                securityUpdates = emptyList(),
                updateInstructions = "",
                updateUrl = "https://untrusted.example.com/release.apk",
                publishImmediately = true
            ).isFailure
        )

        // 3. Publish Optional Update v1.2.0 with categorized release notes
        val optionalRelease = masterRepo.createAppRelease(
            admin = admin,
            versionName = "1.2.0",
            minSupportedVersion = "1.0.0",
            updateType = AppUpdateType.OPTIONAL,
            title = "Complaint & Performance Release",
            newFeatures = listOf("Improved complaint management", "Added new features"),
            bugFixes = listOf("Fixed notification issues"),
            performanceImprovements = listOf("Improved application performance"),
            securityUpdates = listOf("Hardened session verification"),
            updateInstructions = "Update via Google Play Store.",
            updateUrl = AppUpdateManager.DEFAULT_PLAY_STORE_URL,
            publishImmediately = true,
            nowMillis = now
        ).getOrThrow()

        val optEval = AppUpdateManager.evaluatePublishedReleases(
            installedVersion = "1.0.0",
            publishedReleases = db.masterOpsDao().getPublishedAppReleasesSnapshot(),
            nowMillis = now
        )
        assertTrue(optEval.updateAvailable)
        assertFalse(optEval.isMandatory)
        assertTrue(optEval.isSupported)
        assertTrue(optEval.shouldShowBanner(null))
        // Snoozing optional version hides banner without blocking app
        assertFalse(optEval.shouldShowBanner("1.2.0"))
        assertEquals(2, optEval.release?.newFeaturesList()?.size)
        assertEquals(1, optEval.release?.bugFixesList()?.size)

        // 4. Publish Mandatory Update v2.0.0 (minSupportedVersion = 1.5.0)
        val mandatoryRelease = masterRepo.createAppRelease(
            admin = admin,
            versionName = "2.0.0",
            minSupportedVersion = "1.5.0",
            updateType = AppUpdateType.MANDATORY,
            title = "Critical Security Upgrade",
            newFeatures = emptyList(),
            bugFixes = emptyList(),
            performanceImprovements = emptyList(),
            securityUpdates = listOf("Required security protocol upgrade"),
            updateInstructions = "Update required via Google Play Store.",
            updateUrl = AppUpdateManager.DEFAULT_PLAY_STORE_URL,
            publishImmediately = true,
            nowMillis = now + 10_000L
        ).getOrThrow()

        val mandEval = AppUpdateManager.evaluatePublishedReleases(
            installedVersion = "1.0.0",
            publishedReleases = db.masterOpsDao().getPublishedAppReleasesSnapshot(),
            nowMillis = now + 10_000L
        )
        assertTrue(mandEval.updateAvailable)
        assertTrue(mandEval.isMandatory)
        assertFalse(mandEval.isSupported)
        // Mandatory update cannot be dismissed
        assertTrue(mandEval.shouldShowBanner("2.0.0"))

        // 5. Withdraw both releases -> update notification disappears completely
        masterRepo.withdrawAppRelease(admin, optionalRelease.id, now + 20_000L).getOrThrow()
        masterRepo.withdrawAppRelease(admin, mandatoryRelease.id, now + 20_000L).getOrThrow()
        val afterWithdraw = AppUpdateManager.evaluatePublishedReleases(
            installedVersion = "1.0.0",
            publishedReleases = db.masterOpsDao().getPublishedAppReleasesSnapshot(),
            nowMillis = now + 25_000L
        )
        assertFalse(afterWithdraw.updateAvailable)
        assertFalse(afterWithdraw.shouldShowBanner(null))
        assertEquals(AppUpdatePublicationStatus.WITHDRAWN, db.masterOpsDao().findAppReleaseById(mandatoryRelease.id)?.publicationStatus)

        // 6. Zero data loss: active shifts and all employees remain 100% intact
        assertEquals(employeeCountBefore, db.officeOsDao().observeAllEmployees().first().size)
        val preservedShift = db.officeOsDao().getActiveSession(staff.id)
        assertNotNull(preservedShift)
        assertEquals(activeShift.id, preservedShift?.id)
    }

    @Test
    fun earlyStaffLogoutBeforeNineHours_notifiesSupervisorImmediatelyWithFullStaffDetails() = runBlocking {
        val now = 1_750_000_000_000L
        val staffEarly = db.officeOsDao().findEmployeeByCode("EMP006")!!
        val staffFull = db.officeOsDao().findEmployeeByCode("EMP007")!!
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!

        // 1. Staff starts shift on 6th Floor Pantry
        masterRepo.startFloorShift(staffEarly, "6th Floor", "Pantry", now).getOrThrow()

        // 2. Staff attempts Shift Logout after 3 hours (blocked) -> Supervisor notified immediately with staff details
        val blocked = masterRepo.attemptShiftLogout(staffEarly, now + 3L * 3_600_000L)
        assertTrue(blocked.isFailure)

        val notificationsAfterAttempt = masterRepo.notificationsFlow.first()
            .filter { it.targetRole == UserRole.SUPERVISOR && it.title.contains(staffEarly.employeeCode) }
        assertEquals(1, notificationsAfterAttempt.size)
        assertTrue(notificationsAfterAttempt.first().soundEnabled)
        assertTrue(notificationsAfterAttempt.first().message.contains(staffEarly.fullName))
        assertTrue(notificationsAfterAttempt.first().message.contains(staffEarly.contactNumber))
        assertTrue(notificationsAfterAttempt.first().message.contains("6th Floor"))
        assertTrue(notificationsAfterAttempt.first().message.contains("3h 0m"))

        // 3. Admin grants Emergency Unlock and staff completes early Shift Logout at 3h 15m -> Supervisor notified again
        masterRepo.adminEmergencyUnlockShift(admin, staffEarly.id, "Approved medical exit", now + 3L * 3_600_000L + 600_000L).getOrThrow()
        masterRepo.attemptShiftLogout(staffEarly, now + 3L * 3_600_000L + 900_000L).getOrThrow()

        val notificationsAfterComplete = masterRepo.notificationsFlow.first()
            .filter { it.targetRole == UserRole.SUPERVISOR && it.title.contains(staffEarly.employeeCode) }
        assertEquals(2, notificationsAfterComplete.size)
        assertTrue(notificationsAfterComplete.any { it.message.contains("Early Shift Logout Completed") && it.message.contains("Approved medical exit") })

        // 4. Normal Shift Logout AFTER 9 hours does NOT trigger an Early Logout supervisor alert
        masterRepo.startFloorShift(staffFull, "7th Floor", "Restroom", now).getOrThrow()
        masterRepo.attemptShiftLogout(staffFull, now + MasterOpsRepository.NINE_HOURS_MS + 60_000L).getOrThrow()
        val falseAlertsForFullShift = masterRepo.notificationsFlow.first()
            .filter { it.targetRole == UserRole.SUPERVISOR && it.title.contains(staffFull.employeeCode) }
        assertTrue("Full 9-hour shift logout must not trigger early-logout alert", falseAlertsForFullShift.isEmpty())
    }

    @Test
    fun masterStaffExcelTemplateExportPreviewConfirm_validatesAndSyncsSupervisorContactWithoutDeletingMissingStaff() = runBlocking {
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val portal = masterRepo.portalManager
        val initialStaffCount = db.officeOsDao().getAllEmployeesSnapshot().count { it.role != UserRole.ADMIN }

        // 1. Download Template (.xlsx) and Export Existing Staff (.xlsx) produce valid ZIP OOXML workbooks
        val templateBytes = portal.buildMasterStaffTemplateXlsx(admin).getOrThrow()
        val exportBytes = portal.buildMasterStaffExportXlsx(admin).getOrThrow()
        assertTrue(templateBytes.size > 500)
        assertTrue(exportBytes.size > 500)
        assertEquals('P'.code.toByte(), templateBytes[0])
        assertEquals('K'.code.toByte(), templateBytes[1])

        // 2. Round-trip parse of exported .xlsx succeeds with zero errors
        val exportPreview = portal.previewMasterStaffImportBytes(admin, "exported_staff.xlsx", exportBytes).getOrThrow()
        assertTrue(exportPreview.errors.isEmpty())
        assertTrue(exportPreview.validItems.isNotEmpty())

        // 3. Build an updated Master Staff CSV testing every rule:
        //    - SUP-101 updated with NEW mobile number -> must cascade to Staff App
        //    - EMP001 updated to Tower B / 5th Floor
        //    - EMP002 marked Inactive -> deactivated (not deleted)
        //    - EMP901 created as brand-new active employee
        //    - Duplicate EMP901, invalid phone EMP902, missing name EMP903 -> caught in preview validation
        //    - EMP003..EMP007 omitted from file -> MUST be preserved untouched!
        val csv = """
            Employee ID,Employee Name,Mobile Number,Designation,Department,Company/Site,Building,Floor,Assigned Supervisor,Employment Status
            SUP-101,Rajesh Verma,+91 9998887776,Senior Floor Supervisor,Facility Operations,${admin.companyName},Tower A (HQ),7th Floor,Rajesh Verma (SUP-101),Active
            EMP001,Priya Sharma,+91 9876541111,Lead Housekeeping Staff,Housekeeping,${admin.companyName},Tower B (Annex),5th Floor,Rajesh Verma (SUP-101),Active
            EMP002,Rohan Das,+91 9876540002,Housekeeping Staff,Housekeeping,${admin.companyName},Tower A (HQ),6th Floor,Rajesh Verma (SUP-101),Inactive
            EMP901,Meera Nair,+91 9876549001,Housekeeping Specialist,Housekeeping,${admin.companyName},Tower B (Annex),5th Floor,Rajesh Verma (SUP-101),Active
            EMP901,Duplicate Meera,+91 9876549099,Housekeeping Staff,Housekeeping,${admin.companyName},Tower B (Annex),5th Floor,Rajesh Verma (SUP-101),Active
            EMP902,Bad Phone Staff,12345,Housekeeping Staff,Housekeeping,${admin.companyName},Tower A (HQ),3rd Floor,Rajesh Verma (SUP-101),Active
            EMP903,,+91 9876549003,Housekeeping Staff,Housekeeping,${admin.companyName},Tower A (HQ),3rd Floor,Rajesh Verma (SUP-101),Active
        """.trimIndent()

        val preview = portal.previewMasterStaffImportBytes(admin, "master_update.csv", csv.toByteArray()).getOrThrow()
        assertEquals(1, preview.createCount)
        assertEquals(2, preview.updateCount)
        assertEquals(1, preview.deactivateCount)
        assertEquals(3, preview.errors.size)
        assertTrue(preview.preservedMissingStaffCount >= 4)

        // 4. Confirm import & verify all rules
        val history = portal.confirmMasterStaffImport(admin, preview).getOrThrow()
        assertEquals(1, history.createdCount)
        assertEquals(2, history.updatedCount)
        assertEquals(1, history.deactivatedCount)
        assertEquals(3, history.errorCount)

        // Never deleted missing staff: total count grew by exactly +1 (EMP901)
        val afterStaffCount = db.officeOsDao().getAllEmployeesSnapshot().count { it.role != UserRole.ADMIN }
        assertEquals(initialStaffCount + 1, afterStaffCount)

        // EMP002 deactivated, EMP003 untouched & active, EMP901 created
        val emp002 = db.officeOsDao().findEmployeeByCode("EMP002")!!
        val emp003 = db.officeOsDao().findEmployeeByCode("EMP003")!!
        val emp901 = db.officeOsDao().findEmployeeByCode("EMP901")!!
        val emp001 = db.officeOsDao().findEmployeeByCode("EMP001")!!
        assertFalse(emp002.isActive)
        assertTrue(emp003.isActive)
        assertEquals("Meera Nair", emp901.fullName)
        assertEquals("Tower B (Annex)", emp001.buildingName)
        assertEquals("5th Floor", emp001.assignedFloorName)

        // 5. Automatic Supervisor Contact Sync -> Staff App resolves updated phone number immediately
        val allEmps = db.officeOsDao().getAllEmployeesSnapshot()
        val resolvedSup = portal.resolveAssignedSupervisor(emp001, allEmps, emptyList())
        assertEquals("SUP-101", resolvedSup.code)
        assertEquals("+91 9998887776", resolvedSup.phoneNumber)

        // Import history persisted
        val savedHistory = portal.staffImportHistoryFlow.first()
        assertTrue(savedHistory.any { it.id == history.id && it.fileName == "master_update.csv" })
    }

    @Test
    fun supervisorDailyShiftRosterAndFloorDirectory_syncsAndExcludesInactiveAndOpensPhoneDialer() = runBlocking {
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val emp001 = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val emp002 = db.officeOsDao().findEmployeeByCode("EMP002")!!
        val portal = masterRepo.portalManager

        // Deactivate EMP002 so we verify inactive employees are excluded from rosters & directory
        db.officeOsDao().upsertEmployee(emp002.copy(isActive = false))

        // 1. Attempting to assign an inactive employee to a daily shift roster must fail
        val inactiveAttempt = portal.upsertDailyShiftRoster(
            actor = supervisor,
            rosterDate = "2026-11-27",
            targetEmployeeId = emp002.id,
            buildingName = "Tower A (HQ)",
            floorName = "4th Floor",
            workArea = "Pantry",
            shiftName = "Morning Shift",
            startHour = 7,
            startMinute = 0,
            endHour = 16,
            endMinute = 0
        )
        assertTrue(inactiveAttempt.isFailure)

        // 2. Supervisor assigns active EMP001 to Tower B (Annex), 4th Floor, Restroom, Afternoon Shift
        val savedRoster = portal.upsertDailyShiftRoster(
            actor = supervisor,
            rosterDate = "2026-11-27",
            targetEmployeeId = emp001.id,
            buildingName = "Tower B (Annex)",
            floorName = "4th Floor",
            workArea = "Restroom",
            shiftName = "Afternoon Shift",
            startHour = 14,
            startMinute = 0,
            endHour = 23,
            endMinute = 0,
            notes = "VIP audit floor"
        ).getOrThrow()
        assertEquals("14:00 – 23:00", savedRoster.shiftWindowLabel())

        // 3. Verify Floor-Wise Staff Directory reflects the new Building, Floor, Area & excludes inactive EMP002
        val groups = masterRepo.buildFloorStaffGroups(
            floors = masterRepo.floorsFlow.first(),
            areas = masterRepo.areasFlow.first(),
            employees = db.officeOsDao().getAllEmployeesSnapshot(),
            assignments = db.housekeepingDao().getAllAssignmentsSnapshot(),
            attendanceSessions = db.officeOsDao().observeAllAttendance().first(),
            movementAlerts = masterRepo.movementAlertsFlow.first(),
            nowMillis = System.currentTimeMillis(),
            buildingFilter = "Tower B (Annex)",
            companyFilter = admin.companyName,
            dailyRosters = portal.dailyShiftRostersFlow.first()
        )
        val fourthFloor = groups.first { it.floor.name == "4th Floor" }
        val allDisplayedCodes = fourthFloor.areaGroups.flatMap { it.staff }.map { it.employee.employeeCode }
        assertTrue("EMP001 must appear on 4th Floor Tower B", "EMP001" in allDisplayedCodes)
        assertFalse("Inactive EMP002 must never appear in active floor directory", "EMP002" in allDisplayedCodes)

        // 4. Verify Call Staff / Call Supervisor opens Play-policy compliant Intent.ACTION_DIAL with tel: URI
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dialResult = WorkAppLauncher.openPhoneDialer(app, "+91 9876540001", "Priya Sharma")
        assertTrue(dialResult.isSuccess)
        val startedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Intent.ACTION_DIAL, startedIntent.action)
        assertEquals("tel:+919876540001", startedIntent.dataString)
    }

    @Test
    fun feedbackChangeRequestWorkflow_supportsSubmissionResponseAndTenantIsolation() = runBlocking {
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val staff = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val portal = masterRepo.portalManager

        // 1. Staff submits feedback/change request to Backend Team
        val staffTicket = portal.submitFeedbackRequest(
            actor = staff,
            category = FeedbackCategory.all.first(),
            priority = FeedbackPriority.HIGH,
            title = "Add evening water station checklist",
            description = "Please add a dedicated pantry water station check at 18:00."
        ).getOrThrow()
        assertEquals(FeedbackStatus.OPEN, staffTicket.status)
        assertTrue(staffTicket.ticketCode.startsWith("FDB-"))

        // 2. Non-admin cannot update backend response
        val forbiddenUpdate = portal.updateFeedbackRequest(
            admin = supervisor,
            requestId = staffTicket.id,
            newStatus = FeedbackStatus.COMPLETED,
            backendTeamResponse = "Unauthorized"
        )
        assertTrue(forbiddenUpdate.isFailure)

        // 3. Admin / Backend Team updates status & response
        val updated = portal.updateFeedbackRequest(
            admin = admin,
            requestId = staffTicket.id,
            newStatus = FeedbackStatus.PLANNED,
            backendTeamResponse = "Scheduled for next backend release v1.3.0."
        ).getOrThrow()
        assertEquals(FeedbackStatus.PLANNED, updated.status)
        assertEquals("Scheduled for next backend release v1.3.0.", updated.backendTeamResponse)

        // 4. Visibility & tenant isolation check
        val allFeedback = portal.feedbackRequestsFlow.first()
        val visibleToStaff = portal.filterVisibleFeedback(staff, allFeedback)
        val visibleToSupervisor = portal.filterVisibleFeedback(supervisor, allFeedback)
        val otherCompanyAdmin = admin.copy(id = "other-co-admin", companyName = "Other Enterprise Ltd")
        val visibleToOtherCompany = portal.filterVisibleFeedback(otherCompanyAdmin, allFeedback)

        assertTrue(visibleToStaff.any { it.id == staffTicket.id })
        assertTrue(visibleToSupervisor.any { it.id == staffTicket.id })
        assertTrue("Cross-company feedback must be isolated", visibleToOtherCompany.isEmpty())
    }

    @Test
    fun shiftWiseCallingPriority_enforcesShiftMobileFirstAndStrictGenderMatchedSupervisorSecond() = runBlocking {
        val portal = masterRepo.portalManager
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val gentsStaff = db.officeOsDao().findEmployeeByCode("EMP001")!! // Ramesh Kumar -> MALE
        val ladiesStaff = db.officeOsDao().findEmployeeByCode("EMP003")!! // Anita Sharma -> FEMALE
        val allEmployees = db.officeOsDao().getAllEmployeesSnapshot()
        val deployments = db.officeOsDao().getAllSupervisorsSnapshot()

        // 1. Ladies Staff on Morning Shift -> Priority 1 = ALL Shift Mobiles (#1 Morning Shift Mobile), Priority 2 = On-Duty Female Supervisor first, then alternatives
        val ladiesMorning = portal.resolveShiftWiseCallingPriority(
            staff = ladiesStaff,
            allEmployees = allEmployees,
            supervisorDeployments = deployments
        )
        assertEquals("Morning Shift", ladiesMorning.currentShiftBucket)
        assertEquals(com.example.data.local.StaffGender.FEMALE, ladiesMorning.staffGender)
        assertEquals(1, ladiesMorning.contacts[0].priorityOrder)
        assertEquals(com.example.data.local.ShiftContactType.SHIFT_MOBILE, ladiesMorning.contacts[0].contactType)
        assertEquals("+91 9876500100", ladiesMorning.contacts[0].phoneNumber)
        val ladiesMorningShiftMobiles = ladiesMorning.contacts.takeWhile { it.contactType == com.example.data.local.ShiftContactType.SHIFT_MOBILE }
        val ladiesMorningSupervisors = ladiesMorning.contacts.drop(ladiesMorningShiftMobiles.size)
        assertTrue("All Shift Mobiles must appear before individual supervisors", ladiesMorningSupervisors.all { it.contactType == com.example.data.local.ShiftContactType.SUPERVISOR })
        assertEquals(com.example.data.local.StaffGender.FEMALE, ladiesMorningSupervisors.first().genderScope)
        assertTrue(ladiesMorningSupervisors.first().fullName.contains("Meera Krishnan"))
        val rajeshIdxForLadies = ladiesMorningSupervisors.indexOfFirst { it.fullName.contains("Rajesh Verma") }
        val meeraIdxForLadies = ladiesMorningSupervisors.indexOfFirst { it.fullName.contains("Meera Krishnan") }
        assertTrue("Female supervisor must appear before alternative male supervisors", meeraIdxForLadies in 0 until rajeshIdxForLadies)

        // 2. Gents Staff on Morning Shift -> Priority 1 = ALL Shift Mobiles (#1 Morning Shift Mobile), Priority 2 = On-Duty Male Supervisor first, then alternatives
        val gentsMorning = portal.resolveShiftWiseCallingPriority(
            staff = gentsStaff,
            allEmployees = allEmployees,
            supervisorDeployments = deployments
        )
        assertEquals("Morning Shift", gentsMorning.currentShiftBucket)
        assertEquals(com.example.data.local.StaffGender.MALE, gentsMorning.staffGender)
        assertEquals(1, gentsMorning.contacts[0].priorityOrder)
        assertEquals("+91 9876500100", gentsMorning.contacts[0].phoneNumber)
        val gentsMorningSupervisors = gentsMorning.contacts.dropWhile { it.contactType == com.example.data.local.ShiftContactType.SHIFT_MOBILE }
        assertEquals(com.example.data.local.StaffGender.MALE, gentsMorningSupervisors.first().genderScope)
        assertTrue(gentsMorningSupervisors.first().fullName.contains("Rajesh Verma"))
        val meeraIdxForGents = gentsMorningSupervisors.indexOfFirst { it.fullName.contains("Meera Krishnan") }
        val rajeshIdxForGents = gentsMorningSupervisors.indexOfFirst { it.fullName.contains("Rajesh Verma") }
        assertTrue("Male supervisor must appear before alternative female supervisors", rajeshIdxForGents in 0 until meeraIdxForGents)

        // 3. Reassign Ladies & Gents staff to Night Shift via Daily Shift Roster -> switches both Shift Mobile #1 and Priority-2 Supervisor!
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        portal.upsertDailyShiftRoster(
            actor = supervisor,
            rosterDate = today,
            targetEmployeeId = ladiesStaff.id,
            buildingName = "Tower A (HQ)",
            floorName = "2nd Floor",
            workArea = "Pantry",
            shiftName = "Night Shift",
            startHour = 22,
            startMinute = 0,
            endHour = 7,
            endMinute = 0
        ).getOrThrow()
        portal.upsertDailyShiftRoster(
            actor = supervisor,
            rosterDate = today,
            targetEmployeeId = gentsStaff.id,
            buildingName = "Tower A (HQ)",
            floorName = "2nd Floor",
            workArea = "Restroom",
            shiftName = "Night Shift",
            startHour = 22,
            startMinute = 0,
            endHour = 7,
            endMinute = 0
        ).getOrThrow()

        val updatedEmps = db.officeOsDao().getAllEmployeesSnapshot()
        val updatedRosters = portal.dailyShiftRostersFlow.first()
        val ladiesNight = portal.resolveShiftWiseCallingPriority(
            staff = db.officeOsDao().findEmployeeByCode("EMP003")!!,
            allEmployees = updatedEmps,
            supervisorDeployments = deployments,
            dailyRosters = updatedRosters
        )
        val gentsNight = portal.resolveShiftWiseCallingPriority(
            staff = db.officeOsDao().findEmployeeByCode("EMP001")!!,
            allEmployees = updatedEmps,
            supervisorDeployments = deployments,
            dailyRosters = updatedRosters
        )

        assertEquals("Night Shift", ladiesNight.currentShiftBucket)
        assertEquals("+91 9876500300", ladiesNight.contacts[0].phoneNumber) // Night Shift Mobile first
        val ladiesNightSupervisors = ladiesNight.contacts.dropWhile { it.contactType == com.example.data.local.ShiftContactType.SHIFT_MOBILE }
        assertTrue(ladiesNightSupervisors.first().fullName.contains("Shalini Rao")) // Night Ladies Supervisor first
        assertEquals(com.example.data.local.StaffGender.FEMALE, ladiesNightSupervisors.first().genderScope)

        assertEquals("Night Shift", gentsNight.currentShiftBucket)
        assertEquals("+91 9876500300", gentsNight.contacts[0].phoneNumber) // Night Shift Mobile first
        val gentsNightSupervisors = gentsNight.contacts.dropWhile { it.contactType == com.example.data.local.ShiftContactType.SHIFT_MOBILE }
        assertTrue(gentsNightSupervisors.first().fullName.contains("Vikram Singh")) // Night Gents Supervisor first
        assertEquals(com.example.data.local.StaffGender.MALE, gentsNightSupervisors.first().genderScope)
        val shaliniIdxForGentsNight = gentsNightSupervisors.indexOfFirst { it.fullName.contains("Shalini Rao") }
        val vikramIdxForGentsNight = gentsNightSupervisors.indexOfFirst { it.fullName.contains("Vikram Singh") }
        assertTrue("Male supervisor must appear before alternative female supervisors on Night Shift", vikramIdxForGentsNight in 0 until shaliniIdxForGentsNight)
    }

    @Test
    fun floorStaffAssignmentSyncRbac_andMovementDashboardSummary_passAllAcceptanceChecks() = runBlocking {
        val now = 1_750_000_000_000L
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val emp1 = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val emp2 = db.officeOsDao().findEmployeeByCode("EMP002")!!
        val emp3 = db.officeOsDao().findEmployeeByCode("EMP003")!!

        // 1. Unauthorized Supervisor MUST be blocked from modifying floor assignments
        val unauthAssign = hkRepo.assignStaffToDynamicFloorArea(
            actorCode = supervisor.employeeCode,
            actorRole = supervisor.role,
            building = "Tower A (HQ)",
            floorName = "7th Floor",
            areaName = "Restroom",
            employeeId = emp1.id,
            scheduleType = com.example.data.local.AssignmentSchedule.DAILY,
            shiftName = "Morning Shift",
            replaceExisting = true,
            reason = "Unauthorized attempt"
        )
        assertTrue("Supervisor must not be able to assign staff", unauthAssign.isFailure)
        assertTrue(unauthAssign.exceptionOrNull() is SecurityException)

        // 2. Admin assigns multiple staff (EMP001 & EMP002) to 7th Floor -> Restroom
        val assign1 = hkRepo.assignStaffToDynamicFloorArea(
            actorCode = admin.employeeCode,
            actorRole = admin.role,
            building = "Tower A (HQ)",
            floorName = "7th Floor",
            areaName = "Restroom",
            employeeId = emp1.id,
            scheduleType = com.example.data.local.AssignmentSchedule.DAILY,
            shiftName = "Morning Shift",
            replaceExisting = true,
            reason = "Peak floor coverage"
        ).getOrThrow()
        hkRepo.assignStaffToDynamicFloorArea(
            actorCode = admin.employeeCode,
            actorRole = admin.role,
            building = "Tower A (HQ)",
            floorName = "7th Floor",
            areaName = "Restroom",
            employeeId = emp2.id,
            scheduleType = com.example.data.local.AssignmentSchedule.DAILY,
            shiftName = "Morning Shift",
            replaceExisting = true,
            reason = "Dual restroom coverage"
        ).getOrThrow()

        // Start active shift for EMP001 so Working status & active shift transfer sync are verified
        masterRepo.startFloorShift(emp1, "7th Floor", "Restroom", now).getOrThrow()

        // Supervisor Floor Staff Details sees multiple staff under 7th Floor -> Restroom, and empty Pantry -> empty list
        val groupsBeforeTransfer = masterRepo.buildFloorStaffGroups(
            floors = masterRepo.floorsFlow.first(),
            areas = masterRepo.areasFlow.first(),
            employees = db.officeOsDao().getAllEmployeesSnapshot(),
            assignments = db.housekeepingDao().getAllAssignmentsSnapshot(),
            attendanceSessions = db.officeOsDao().observeAllAttendance().first(),
            movementAlerts = masterRepo.movementAlertsFlow.first(),
            nowMillis = now + 30L * 60_000L
        )
        val floor7Before = groupsBeforeTransfer.first { it.floor.name == "7th Floor" }
        val restroomBefore = floor7Before.areaGroups.first { it.areaName.equals("Restroom", ignoreCase = true) }
        assertTrue("EMP001 must be under 7th Floor Restroom", restroomBefore.staff.any { it.employee.employeeCode == "EMP001" && it.shiftStatusLabel == "Working" })
        assertTrue("EMP002 must be under 7th Floor Restroom", restroomBefore.staff.any { it.employee.employeeCode == "EMP002" && it.shiftStatusLabel == "Shift Not Started" })

        // 3. Admin transfers EMP001 from 7th Floor Restroom -> 6th Floor Pantry with reason
        val transferred = hkRepo.transferStaffFloorAssignment(
            actorCode = admin.employeeCode,
            actorRole = admin.role,
            existingAssignment = assign1,
            targetFloorName = "6th Floor",
            targetAreaName = "Pantry",
            reason = "Executive floor pantry coverage"
        ).getOrThrow()
        assertEquals("6th Floor", transferred.floorName)
        assertEquals("Pantry", transferred.areaName)

        // Verify real-time sync to employee record & active shift & complaint visibility!
        val syncedEmp1 = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val syncedShift1 = db.officeOsDao().getActiveSession(emp1.id)!!
        assertEquals("6th Floor", syncedEmp1.assignedFloorName)
        assertEquals("Pantry", syncedEmp1.assignedAreaName)
        assertEquals("6th Floor", syncedShift1.assignedFloorName)
        assertEquals("Pantry", syncedShift1.assignedAreaName)

        // 7th Floor complaint must no longer be visible to transferred EMP001 (now on 6th Floor)
        val floor7Complaint = masterRepo.submitFourStepComplaint(
            reporter = supervisor,
            floorName = "7th Floor",
            areaName = "Restroom",
            specificLocation = "Gents Restroom",
            category = "Water Spill / Slip Hazard",
            priority = ComplaintPriority.HIGH,
            description = "Spill on 7th floor",
            beforePhotoPath = null,
            nowMillis = now + 35L * 60_000L
        ).getOrThrow()
        val emp1Visible = masterRepo.getAuthorizedComplaints(syncedEmp1, listOf(floor7Complaint), syncedShift1)
        assertTrue("Transferred 6th Floor staff must not see 7th Floor complaint", emp1Visible.isEmpty())

        // Unauthorized Supervisor cannot unassign
        assertTrue(hkRepo.unassignFloorAssignment(supervisor.employeeCode, supervisor.role, transferred).isFailure)

        // 4. Mark EMP003 inactive -> includeInactive = true clearly identifies as Inactive
        db.officeOsDao().upsertEmployee(emp3.copy(isActive = false, assignedFloorName = "6th Floor", assignedAreaName = "Workstation"))
        val groupsWithInactive = masterRepo.buildFloorStaffGroups(
            floors = masterRepo.floorsFlow.first(),
            areas = masterRepo.areasFlow.first(),
            employees = db.officeOsDao().getAllEmployeesSnapshot(),
            assignments = db.housekeepingDao().getAllAssignmentsSnapshot(),
            attendanceSessions = db.officeOsDao().observeAllAttendance().first(),
            movementAlerts = masterRepo.movementAlertsFlow.first(),
            nowMillis = now + 40L * 60_000L,
            includeInactive = true
        )
        val floor6 = groupsWithInactive.first { it.floor.name == "6th Floor" }
        val inactiveItem = floor6.areaGroups.flatMap { it.staff }.firstOrNull { it.employee.employeeCode == "EMP003" }
        assertNotNull("Inactive EMP003 should appear when includeInactive=true", inactiveItem)
        assertEquals("Inactive", inactiveItem?.shiftStatusLabel)

        // 5. Verify all 7 Movement Monitoring Dashboard KPIs
        val alertA = masterRepo.evaluateStaffMovementHeartbeat(
            employee = syncedEmp1,
            lastMovementAt = now,
            dataAvailability = MovementDataAvailability.AVAILABLE,
            nowMillis = now + 17L * 60_000L
        )!!
        masterRepo.updateMovementAlertAction(supervisor, alertA.id, MovementAlertStatus.ESCALATED, "No response on 6th floor", now + 18L * 60_000L).getOrThrow()

        val summary = masterRepo.computeMovementDashboardSummary(
            employees = db.officeOsDao().getAllEmployeesSnapshot(),
            attendanceSessions = db.officeOsDao().observeAllAttendance().first(),
            movementAlerts = masterRepo.movementAlertsFlow.first(),
            settings = masterRepo.movementSettingsFlow.first() ?: com.example.data.local.MovementSettingsEntity()
        )
        assertTrue(summary.activeMonitoringStaff >= 1)
        assertEquals(1, summary.totalAlerts)
        assertEquals(1, summary.escalatedAlerts)
        assertEquals(1, summary.unresolvedAlerts)
        assertEquals(0, summary.acknowledgedAlerts)
        assertEquals(0, summary.movementResumedAlerts)
        assertEquals(0, summary.monitoringUnavailableCount)
    }
}
