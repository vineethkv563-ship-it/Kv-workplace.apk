package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AreaStructureType
import com.example.data.local.EmployeeEntity
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.RestroomGenderScope
import com.example.data.local.SecureVault
import com.example.data.local.ShiftContactType
import com.example.data.local.StaffGender
import com.example.data.local.SupervisorDutyReportStatus
import com.example.data.local.UserRole
import com.example.data.repository.AuthResult
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.MasterOpsRepository
import com.example.data.repository.OfficeOsRepository
import com.example.device.CampusValidationOutcome
import com.example.device.CapturedCoordinate
import com.example.device.ExcelReportExporter
import com.example.device.HousekeepingPdfExporter
import com.example.device.LocationEngine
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MasterEcosystemVerificationTest {

    private lateinit var context: Context
    private lateinit var db: OfficeOsDatabase
    private lateinit var vault: SecureVault
    private lateinit var fakeLocationEngine: ControllableLocationEngine
    private lateinit var officeRepo: OfficeOsRepository
    private lateinit var masterRepo: MasterOpsRepository

    private class ControllableLocationEngine(context: Context) : LocationEngine(context) {
        var permissionGranted: Boolean = true
        var gpsEnabled: Boolean = true
        var nextCoordinate: CapturedCoordinate? = CapturedCoordinate(
            latitude = 17.4486,
            longitude = 78.3908,
            accuracyMeters = 12f,
            provider = "gps",
            isMock = false
        )

        override fun hasLocationPermission(): Boolean = permissionGranted
        override fun isLocationServicesEnabled(): Boolean = gpsEnabled
        override suspend fun captureCurrentLocation(): Result<CapturedCoordinate> {
            if (!permissionGranted) return Result.failure(SecurityException("Permission denied"))
            if (!gpsEnabled) return Result.failure(IllegalStateException("GPS disabled"))
            return nextCoordinate?.let { Result.success(it) }
                ?: Result.failure(IllegalStateException("Location unavailable"))
        }
    }

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("kv_office_os_secure_vault", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("kv_office_os_fallback_vault", Context.MODE_PRIVATE).edit().clear().commit()

        db = Room.inMemoryDatabaseBuilder(context, OfficeOsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = SecureVault(context)
        fakeLocationEngine = ControllableLocationEngine(context)

        officeRepo = OfficeOsRepository(
            context = context,
            dao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = fakeLocationEngine,
            workProfileInspector = WorkProfileInspector(context),
            excelReportExporter = ExcelReportExporter(context),
            workplaceModeDao = db.workplaceModeDao()
        )
        val hkRepo = HousekeepingRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = fakeLocationEngine,
            pdfExporter = HousekeepingPdfExporter(context)
        )
        masterRepo = MasterOpsRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            masterOpsDao = db.masterOpsDao(),
            secureVault = vault,
            workplaceModeDao = db.workplaceModeDao()
        )

        officeRepo.ensureBootstrapData()
        hkRepo.ensureBootstrapHousekeepingData()
        masterRepo.ensureMasterBootstrapData()
        vault.saveVerifiedCompany("comp-carelon", "CARELON", "Carelon")
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun preservedExistingSuperAdminAndCarelonAdminCredentialsWork() = runBlocking {
        val superAuth = officeRepo.authenticate("admin", "Admin@KV2026")
        assertTrue("Existing Super Admin must authenticate", superAuth is AuthResult.Success)
        val superAdmin = (superAuth as AuthResult.Success).employee
        assertTrue(superAdmin.isSuperAdmin)

        val carelonAuth = officeRepo.authenticate("CAR-ADMIN", "Admin@KV2026")
        assertTrue("Existing Carelon Company Admin must authenticate", carelonAuth is AuthResult.Success)
        val carelonAdmin = (carelonAuth as AuthResult.Success).employee
        assertEquals("comp-carelon", carelonAdmin.companyId)
        assertFalse("Normal Company Admin must NOT be Super Admin", carelonAdmin.isSuperAdmin)
    }

    @Test
    fun carelonInitialFloorZonesPantryAndRestroomsSeeded() = runBlocking {
        val floors = masterRepo.floorsFlow.first()
        val firstFloor = floors.firstOrNull { it.name.equals("1st Floor", ignoreCase = true) }
        assertNotNull("1st Floor must be seeded for Carelon", firstFloor)

        val areas = db.masterOpsDao().getActiveAreasForFloor(firstFloor!!.id)
        val areaNames = areas.map { it.name }

        // Workstation Zones A-D
        assertTrue(areaNames.any { it.equals("Zone A", ignoreCase = true) })
        assertTrue(areaNames.any { it.equals("Zone B", ignoreCase = true) })
        assertTrue(areaNames.any { it.equals("Zone C", ignoreCase = true) })
        assertTrue(areaNames.any { it.equals("Zone D", ignoreCase = true) })

        // Pantry Wings
        assertTrue(areaNames.any { it.contains("North Wing Pantry", ignoreCase = true) })
        assertTrue(areaNames.any { it.contains("South Wing Pantry", ignoreCase = true) })

        // Restroom Wings (East & West with Male, Female, Inclusive facilities)
        val eastRestroom = areas.firstOrNull { it.name.contains("East Wing Restroom", ignoreCase = true) }
        val westRestroom = areas.firstOrNull { it.name.contains("West Wing Restroom", ignoreCase = true) }
        assertNotNull("East Wing Restroom must be seeded", eastRestroom)
        assertNotNull("West Wing Restroom must be seeded", westRestroom)

        val eastLocations = db.masterOpsDao().getActiveLocationsForArea(eastRestroom!!.id)
        val westLocations = db.masterOpsDao().getActiveLocationsForArea(westRestroom!!.id)
        assertTrue(eastLocations.any { it.genderScope == RestroomGenderScope.MALE })
        assertTrue(eastLocations.any { it.genderScope == RestroomGenderScope.FEMALE })
        assertTrue(eastLocations.any { it.genderScope == RestroomGenderScope.INCLUSIVE })
        assertTrue(westLocations.any { it.genderScope == RestroomGenderScope.MALE })
        assertTrue(westLocations.any { it.genderScope == RestroomGenderScope.FEMALE })
        assertTrue(westLocations.any { it.genderScope == RestroomGenderScope.INCLUSIVE })
    }

    @Test
    fun superAdminCanDynamicallyManageZonesAndCompanyAdminIsBlocked() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val carelonAdmin = db.officeOsDao().findEmployeeByCode("CAR-ADMIN")!!
        val floor = masterRepo.floorsFlow.first().first()

        // Normal Company Admin must be denied master structure creation
        val denied = masterRepo.upsertStructuredZoneOrWing(
            actor = carelonAdmin,
            companyId = "comp-carelon",
            floorId = floor.id,
            areaName = "Zone E",
            areaType = AreaStructureType.WORKSTATION_ZONE
        )
        assertTrue("Normal Company Admin must be denied master zone creation", denied.isFailure)

        // Super Admin creates Zone E dynamically
        val created = masterRepo.upsertStructuredZoneOrWing(
            actor = superAdmin,
            companyId = "comp-carelon",
            floorId = floor.id,
            areaName = "Zone E",
            areaType = AreaStructureType.WORKSTATION_ZONE
        ).getOrThrow()

        // Super Admin renames Zone E -> Zone E - Extended
        val renamed = masterRepo.upsertStructuredZoneOrWing(
            actor = superAdmin,
            companyId = "comp-carelon",
            floorId = floor.id,
            areaName = "Zone E - Extended",
            areaType = AreaStructureType.WORKSTATION_ZONE,
            existingAreaId = created.id
        ).getOrThrow()
        assertEquals("Zone E - Extended", renamed.name)

        // Super Admin deactivates area (preserves record in DB, removes from active list)
        masterRepo.setDynamicAreaActive(superAdmin, renamed, isActive = false).getOrThrow()
        val activeAfter = db.masterOpsDao().getActiveAreasForFloor(floor.id)
        assertFalse(activeAfter.any { it.id == created.id })

        // Verify field-level activity audit recorded all actions
        val audits = masterRepo.fieldActivityAuditsFlow.first()
        assertTrue(audits.any { it.actionPerformed == "CREATE_ZONE_OR_WING" })
        assertTrue(audits.any { it.actionPerformed == "UPDATE_ZONE_OR_WING" })
        assertTrue(audits.any { it.actionPerformed == "DEACTIVATE_ZONE_OR_WING" })
    }

    @Test
    fun excelBulkImportPreviewDetectsDuplicatesAndErrorsThenCommitsCleanly() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val csv = """
            company_id,floor_name,area_name,area_type,gender_scope,location_name
            comp-carelon,2nd Floor,Zone A,${AreaStructureType.WORKSTATION_ZONE},${RestroomGenderScope.ALL},Bay 1
            comp-carelon,2nd Floor,Zone A,${AreaStructureType.WORKSTATION_ZONE},${RestroomGenderScope.ALL},Bay 1
            comp-carelon,2nd Floor,,${AreaStructureType.WORKSTATION_ZONE},${RestroomGenderScope.ALL},Missing Area
            comp-carelon,2nd Floor,North Wing Pantry,${AreaStructureType.PANTRY_WING},${RestroomGenderScope.ALL},Coffee Bar
        """.trimIndent()

        val preview = masterRepo.previewFloorStructureCsvImport(superAdmin, csv).getOrThrow()
        assertEquals(2, preview.validCount)
        assertEquals(1, preview.duplicateCount)
        assertEquals(1, preview.errorCount)

        val committed = masterRepo.commitFloorStructureImport(superAdmin, preview).getOrThrow()
        assertEquals(2, committed)
    }

    @Test
    fun callingPriorityAlwaysListsAllShiftMobilesFirstThenGenderPreferredOnDutySupervisors() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val rosterDate = "2026-12-01"

        // Configure 2 ordered Shift Mobile numbers for Carelon
        val sm1 = officeRepo.upsertCompanyShiftMobile(
            actorCode = superAdmin.employeeCode,
            companyId = "comp-carelon",
            label = "Carelon Shift Mobile #1",
            phoneNumber = "+91 9000100101",
            shiftName = "1st Shift",
            priorityOrder = 1
        ).getOrThrow()
        val sm2 = officeRepo.upsertCompanyShiftMobile(
            actorCode = superAdmin.employeeCode,
            companyId = "comp-carelon",
            label = "Carelon Shift Mobile #2",
            phoneNumber = "+91 9000100102",
            shiftName = "1st Shift",
            priorityOrder = 2
        ).getOrThrow()

        // Create a Male Supervisor (Lokesh) and a Female Supervisor (Kavitha), both reported ON DUTY
        val maleSup = EmployeeEntity(
            id = "sup-lokesh",
            employeeCode = "SUP-LOKESH",
            fullName = "Lokesh Kumar",
            department = "Operations",
            designation = "Shift Supervisor",
            shiftName = "1st Shift",
            shiftStartHour = 6,
            shiftStartMinute = 0,
            shiftEndHour = 14,
            shiftEndMinute = 0,
            passwordHash = vault.hashPassword("Sup@2026"),
            role = UserRole.SUPERVISOR,
            companyId = "comp-carelon",
            companyName = "Carelon",
            gender = StaffGender.MALE,
            contactNumber = "+91 9888000001"
        )
        val femaleSup = EmployeeEntity(
            id = "sup-kavitha",
            employeeCode = "SUP-KAVITHA",
            fullName = "Kavitha Devi",
            department = "Operations",
            designation = "Shift Supervisor",
            shiftName = "1st Shift",
            shiftStartHour = 6,
            shiftStartMinute = 0,
            shiftEndHour = 14,
            shiftEndMinute = 0,
            passwordHash = vault.hashPassword("Sup@2026"),
            role = UserRole.SUPERVISOR,
            companyId = "comp-carelon",
            companyName = "Carelon",
            gender = StaffGender.FEMALE,
            contactNumber = "+91 9888000002"
        )
        db.officeOsDao().upsertEmployee(maleSup)
        db.officeOsDao().upsertEmployee(femaleSup)

        masterRepo.reportSupervisorShift(maleSup, "1st Shift", rosterDate = rosterDate).getOrThrow()
        masterRepo.reportSupervisorShift(femaleSup, "1st Shift", rosterDate = rosterDate).getOrThrow()

        val femaleStaff = EmployeeEntity(
            id = "emp-female-1",
            employeeCode = "EMP-F1",
            fullName = "Anitha",
            department = "Housekeeping",
            designation = "Staff",
            shiftName = "1st Shift",
            shiftStartHour = 6,
            shiftStartMinute = 0,
            shiftEndHour = 14,
            shiftEndMinute = 0,
            passwordHash = vault.hashPassword("Pass@2026"),
            role = UserRole.EMPLOYEE,
            companyId = "comp-carelon",
            companyName = "Carelon",
            gender = StaffGender.FEMALE
        )
        val maleStaff = femaleStaff.copy(id = "emp-male-1", employeeCode = "EMP-M1", fullName = "Ravi", gender = StaffGender.MALE)

        val allEmps = db.officeOsDao().getAllEmployeesSnapshot()
        val deployments = listOf(sm1, sm2)
        val reports = masterRepo.supervisorShiftReportsFlow.first()

        // Female staff plan: Priority 1 = ALL Shift Mobiles (#1 then #2), Priority 2 = Female Supervisor first, then Male Supervisor as alternative
        val femalePlan = masterRepo.portalManager.resolveShiftWiseCallingPriority(
            staff = femaleStaff,
            allEmployees = allEmps,
            supervisorDeployments = deployments,
            dailyRosters = emptyList(),
            supervisorShiftReports = reports
        )
        assertEquals(ShiftContactType.SHIFT_MOBILE, femalePlan.contacts[0].contactType)
        assertEquals("Carelon Shift Mobile #1", femalePlan.contacts[0].fullName)
        assertEquals(ShiftContactType.SHIFT_MOBILE, femalePlan.contacts[1].contactType)
        assertEquals("Carelon Shift Mobile #2", femalePlan.contacts[1].fullName)
        val femaleSupContacts = femalePlan.contacts.drop(2)
        assertTrue(femaleSupContacts.first().fullName.contains("Kavitha Devi"))
        assertTrue("Other authorized on-duty supervisor must remain available as alternative", femaleSupContacts.any { it.fullName.contains("Lokesh Kumar") })

        // Male staff plan: Priority 1 = ALL Shift Mobiles FIRST, Priority 2 = Male Supervisor first, then Female Supervisor as alternative
        val malePlan = masterRepo.portalManager.resolveShiftWiseCallingPriority(
            staff = maleStaff,
            allEmployees = allEmps,
            supervisorDeployments = deployments,
            dailyRosters = emptyList(),
            supervisorShiftReports = reports
        )
        assertEquals(ShiftContactType.SHIFT_MOBILE, malePlan.contacts[0].contactType)
        assertEquals(ShiftContactType.SHIFT_MOBILE, malePlan.contacts[1].contactType)
        val maleSupContacts = malePlan.contacts.drop(2)
        assertTrue(maleSupContacts.first().fullName.contains("Lokesh Kumar"))
        assertTrue("Female supervisor must remain available as alternative", maleSupContacts.any { it.fullName.contains("Kavitha Devi") })

        // Delete Shift Mobile #2 and confirm removal
        officeRepo.deleteCompanyShiftMobile(superAdmin.employeeCode, sm2.id)
        val afterDelete = db.officeOsDao().observeAllSupervisors().first()
        assertFalse(afterDelete.any { it.id == sm2.id })
    }

    @Test
    fun failClosedCampusLocationValidationBlocksOutsideGpsOffPermissionInaccurateMockAndUnavailable() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        officeRepo.configureCompanyCampusGeofence(
            actorCode = superAdmin.employeeCode,
            companyId = "comp-carelon",
            siteName = "Carelon Campus",
            latitude = 17.4486,
            longitude = 78.3908,
            radiusMeters = 200.0,
            maxAccuracyMeters = 50f,
            blockMockLocations = true,
            enforceOnShiftLogin = true
        ).getOrThrow()

        val emp = db.officeOsDao().findEmployeeByCode("EMP001")!!

        // 1. Outside campus -> exact required message
        fakeLocationEngine.permissionGranted = true
        fakeLocationEngine.gpsEnabled = true
        fakeLocationEngine.nextCoordinate = CapturedCoordinate(17.4600, 78.4100, 10f, "gps", isMock = false)
        val outsideRes = officeRepo.clockIn(emp, enforceCampusBoundary = true)
        assertTrue(outsideRes.isFailure)
        assertEquals(
            "You are currently outside the authorized campus area. Shift login is available only when you are inside the campus.",
            outsideRes.exceptionOrNull()?.message
        )

        // 2. GPS disabled -> blocked
        fakeLocationEngine.gpsEnabled = false
        val gpsOffOutcome = officeRepo.validateCampusForShiftLogin(emp)
        assertTrue(gpsOffOutcome is CampusValidationOutcome.Blocked && gpsOffOutcome.reasonCode == "GPS_DISABLED")

        // 3. Permission denied -> blocked
        fakeLocationEngine.gpsEnabled = true
        fakeLocationEngine.permissionGranted = false
        val permDeniedOutcome = officeRepo.validateCampusForShiftLogin(emp)
        assertTrue(permDeniedOutcome is CampusValidationOutcome.Blocked && permDeniedOutcome.reasonCode == "PERMISSION_DENIED")

        // 4. Inaccurate GPS -> blocked
        fakeLocationEngine.permissionGranted = true
        fakeLocationEngine.nextCoordinate = CapturedCoordinate(17.4486, 78.3908, 180f, "network", isMock = false)
        val inaccurateOutcome = officeRepo.validateCampusForShiftLogin(emp)
        assertTrue(inaccurateOutcome is CampusValidationOutcome.Blocked && inaccurateOutcome.reasonCode == "GPS_INACCURATE")

        // 5. Mock location -> blocked
        fakeLocationEngine.nextCoordinate = CapturedCoordinate(17.4486, 78.3908, 8f, "gps", isMock = true)
        val mockOutcome = officeRepo.validateCampusForShiftLogin(emp)
        assertTrue(mockOutcome is CampusValidationOutcome.Blocked && mockOutcome.reasonCode == "MOCK_LOCATION_DETECTED")

        // 6. Unavailable location -> fail-closed blocked (NEVER assumed inside campus)
        fakeLocationEngine.nextCoordinate = null
        val unavailableOutcome = officeRepo.validateCampusForShiftLogin(emp)
        assertTrue(unavailableOutcome is CampusValidationOutcome.Blocked && unavailableOutcome.reasonCode == "LOCATION_UNAVAILABLE")

        // 7. Inside campus with accurate non-mock GPS -> allowed!
        fakeLocationEngine.nextCoordinate = CapturedCoordinate(17.4487, 78.3909, 10f, "gps", isMock = false)
        val insideRes = officeRepo.clockIn(emp, enforceCampusBoundary = true)
        assertTrue("Valid inside-campus shift login must succeed", insideRes.isSuccess)
    }

    @Test
    fun supervisorShiftReportingBlocksDuplicatesSeparatesOnDutyFromUpcomingExpectedAndLogsCorrections() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val sup1 = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val sup2 = db.officeOsDao().findEmployeeByCode("SUP-102")!!
        val rosterDate = "2026-12-01"

        // Schedule sup2 for confirmed 2nd Shift — must appear ONLY in upcomingExpected, NEVER in onDuty
        masterRepo.scheduleConfirmedSupervisorShift(
            admin = superAdmin,
            supervisor = sup2,
            scheduledShiftName = "2nd Shift",
            rosterDate = rosterDate
        ).getOrThrow()

        // Sup1 reports On Duty for 1st Shift
        val activeReport = masterRepo.reportSupervisorShift(
            supervisor = sup1,
            selectedShift = "1st Shift",
            rosterDate = rosterDate
        ).getOrThrow()
        assertEquals(SupervisorDutyReportStatus.ON_DUTY, activeReport.status)

        // Duplicate active report must be blocked
        val duplicate = masterRepo.reportSupervisorShift(
            supervisor = sup1,
            selectedShift = "1st Shift",
            rosterDate = rosterDate
        )
        assertTrue("Duplicate active ON_DUTY shift report must be rejected", duplicate.isFailure)

        // Verify Staff Portal Board separates ON_DUTY from UPCOMING EXPECTED cleanly
        val board = masterRepo.buildStaffSupervisorBoard(
            companyId = "comp-carelon",
            rosterDate = rosterDate,
            reports = masterRepo.supervisorShiftReportsFlow.first()
        )
        assertEquals(1, board.onDuty.size)
        assertEquals(sup1.employeeCode, board.onDuty.first().supervisorCode)
        assertEquals(1, board.upcomingExpected.size)
        assertEquals(sup2.employeeCode, board.upcomingExpected.first().supervisorCode)
        assertFalse("Scheduled supervisor must never appear as ON_DUTY before reporting", board.onDuty.any { it.supervisorCode == sup2.employeeCode })

        // Complete sup1 shift -> moves to SHIFT_COMPLETED
        val completed = masterRepo.completeSupervisorShift(sup1, activeReport.id).getOrThrow()
        assertEquals(SupervisorDutyReportStatus.SHIFT_COMPLETED, completed.status)

        // Authorized Admin correction -> updates report and creates Field Activity Audit
        val corrected = masterRepo.correctSupervisorShiftReport(
            actor = superAdmin,
            reportId = completed.id,
            newStatus = SupervisorDutyReportStatus.APPROVED_LEAVE,
            newShiftName = "1st Shift",
            reason = "Approved emergency half-day leave"
        ).getOrThrow()
        assertEquals(SupervisorDutyReportStatus.APPROVED_LEAVE, corrected.status)

        val audits = masterRepo.fieldActivityAuditsFlow.first()
        assertTrue(audits.any { it.actionPerformed == "AUTHORIZED_SHIFT_REPORT_CORRECTION" && it.recordKey == sup1.employeeCode })
    }
}
