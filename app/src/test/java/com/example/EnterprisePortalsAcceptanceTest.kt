package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DataResetScope
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.PasswordResetStatus
import com.example.data.local.SecureVault
import com.example.data.local.UserRole
import com.example.data.local.WeeklyRosterStatus
import com.example.data.repository.AuthResult
import com.example.data.repository.EnterprisePortalRepository
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.MasterOpsRepository
import com.example.data.repository.OfficeOsRepository
import com.example.device.ExcelReportExporter
import com.example.device.HousekeepingPdfExporter
import com.example.device.LocationEngine
import com.example.device.WorkProfileInspector
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class EnterprisePortalsAcceptanceTest {

    private lateinit var context: Context
    private lateinit var db: OfficeOsDatabase
    private lateinit var vault: SecureVault
    private lateinit var officeRepo: OfficeOsRepository
    private lateinit var hkRepo: HousekeepingRepository
    private lateinit var masterRepo: MasterOpsRepository
    private lateinit var enterpriseRepo: EnterprisePortalRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OfficeOsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = SecureVault(context)
        val locEngine = LocationEngine(context)
        officeRepo = OfficeOsRepository(
            context = context,
            dao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = locEngine,
            workProfileInspector = WorkProfileInspector(context),
            excelReportExporter = ExcelReportExporter(context)
        )
        hkRepo = HousekeepingRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = locEngine,
            pdfExporter = HousekeepingPdfExporter(context)
        )
        masterRepo = MasterOpsRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            masterOpsDao = db.masterOpsDao(),
            secureVault = vault
        )
        enterpriseRepo = EnterprisePortalRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            enterpriseDao = db.enterprisePortalDao(),
            masterOpsDao = db.masterOpsDao(),
            housekeepingDao = db.housekeepingDao(),
            workplaceModeDao = db.workplaceModeDao(),
            secureVault = vault
        )
        kotlinx.coroutines.runBlocking {
            vault.saveVerifiedCompany(
                companyId = "comp-carelon",
                companyCode = "CARELONDTSS",
                companyName = "Carelon"
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun firstTimeLoginWithMobileNumber_enforcesPasswordChange_andInvalidatesMobileAfterward() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!

        // 1. Admin creates new staff member with registered mobile as initial password
        val created = enterpriseRepo.createEmployeeWithInitialMobilePassword(
            actor = admin,
            employeeCode = "EMP099",
            fullName = "Vikram Joshi",
            designation = "Housekeeping Associate",
            department = "Housekeeping Operations",
            companyName = "KV Workplace Enterprise Pvt. Ltd.",
            buildingName = "Tower A (HQ)",
            floorName = "2nd Floor",
            mobileNumber = "+91 9820199988",
            role = UserRole.EMPLOYEE,
            reportingSupervisor = "Rajesh Verma (SUP-101)",
            dateOfJoining = "2026-05-01"
        ).getOrThrow()

        assertTrue(created.mustChangePassword)
        assertTrue(created.initialPasswordActive)
        assertTrue(created.passwordHash.startsWith("PBKDF2$"))

        // 2. Staff logs in with EMP ID + registered mobile number
        val firstLogin = officeRepo.authenticate("EMP099", "9820199988", UserRole.EMPLOYEE)
        assertTrue("Expected first login with registered mobile to succeed", firstLogin is AuthResult.Success)
        assertTrue((firstLogin as AuthResult.Success).employee.mustChangePassword)

        // 3. Attempting to set mobile number as permanent password is rejected
        val badReuse = enterpriseRepo.changeOwnPassword(created, "9820199988", "9820199988", "9820199988")
        assertTrue("Mobile number must be rejected as permanent password", badReuse.isFailure)

        // 4. Staff creates a strong new permanent password
        val updated = enterpriseRepo.changeOwnPassword(created, "9820199988", "SecurePass@99", "SecurePass@99").getOrThrow()
        assertFalse(updated.mustChangePassword)
        assertFalse(updated.initialPasswordActive)

        // 5. Mobile number NO LONGER works as password!
        val mobileRetry = officeRepo.authenticate("EMP099", "9820199988", UserRole.EMPLOYEE)
        assertTrue("Mobile number must stop working once permanent password is set", mobileRetry is AuthResult.Error)

        // 6. New permanent password works cleanly
        val newPwdLogin = officeRepo.authenticate("EMP099", "SecurePass@99", UserRole.EMPLOYEE)
        assertTrue(newPwdLogin is AuthResult.Success)
    }

    @Test
    fun failedLoginRateLimiting_andForgotPasswordAdminResetFlow() = runTest {
        officeRepo.ensureBootstrapData()
        hkRepo.ensureBootstrapHousekeepingData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val sup = db.officeOsDao().findEmployeeByCode("SUP-101")!!

        // 5 failed attempts trigger lockout
        repeat(5) {
            val res = officeRepo.authenticate("SUP-101", "WrongPwd$it", UserRole.SUPERVISOR)
            assertTrue(res is AuthResult.Error)
        }
        val lockedRes = officeRepo.authenticate("SUP-101", "KVSup@2026", UserRole.SUPERVISOR)
        assertTrue("Account should be locked after 5 failed attempts", lockedRes is AuthResult.Error)
        assertTrue((lockedRes as AuthResult.Error).message.contains("locked", ignoreCase = true))

        // Supervisor submits forgot password request
        val resetReq = enterpriseRepo.submitForgotPasswordRequest("SUP-101", sup.contactNumber, "Locked out").getOrThrow()
        assertEquals(PasswordResetStatus.PENDING, resetReq.status)

        // Admin approves reset & issues temporary password (forces change + clears lock)
        enterpriseRepo.adminResetEmployeePassword(admin, sup.id, "TempReset#2026", resetReq.id, "Identity verified").getOrThrow()
        val updatedSup = db.officeOsDao().findEmployeeById(sup.id)!!
        assertTrue(updatedSup.mustChangePassword)
        assertEquals(0, updatedSup.failedLoginAttempts)

        // Login with temporary password succeeds and requires password change
        val tempLogin = officeRepo.authenticate("SUP-101", "TempReset#2026", UserRole.SUPERVISOR)
        assertTrue(tempLogin is AuthResult.Success)
        assertTrue((tempLogin as AuthResult.Success).employee.mustChangePassword)
    }

    @Test
    fun dynamicOrgHierarchy_andShiftConfigCrud_andSoftDeleteProtection() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val staff = db.officeOsDao().findEmployeeByCode("KV-1001")!!

        // Non-admin strictly blocked
        assertTrue(enterpriseRepo.saveCompany(staff, null, "UNAUTH", "Blocked Corp", "", "").isFailure)

        // Admin creates Company -> Building -> Custom Floor (Basement 3) & Custom Shift (G1)
        val company = enterpriseRepo.saveCompany(admin, null, "APEX-FM", "Apex Facility Services", "Mumbai", "02240001111").getOrThrow()
        val building = enterpriseRepo.saveBuilding(admin, null, company, "BLK-C", "Block C Corporate", "West Wing").getOrThrow()
        val floor = enterpriseRepo.saveOrgFloor(admin, null, building, "B3", "Basement 3", 0).getOrThrow()
        val customShift = enterpriseRepo.saveShiftConfig(admin, null, "G1", "General Shift G1", "08:30", "17:30", false).getOrThrow()

        assertEquals("Basement 3", floor.name)
        assertEquals("G1", customShift.code)

        // Deleting company with linked building soft-deactivates instead of destructive delete
        val msg = enterpriseRepo.deleteOrDeactivateCompany(admin, company).getOrThrow()
        assertTrue(msg.contains("Deactivated", ignoreCase = true))
        val afterDeactivate = db.enterprisePortalDao().getCompaniesSnapshot().first { it.id == company.id }
        assertFalse(afterDeactivate.isActive)
    }

    @Test
    fun weeklyDutyRoster_excelExport_importValidation_copyPreviousWeek_andStaffView() = runTest {
        officeRepo.ensureBootstrapData()
        hkRepo.ensureBootstrapHousekeepingData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        val sup = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val emp1 = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val emp2 = db.officeOsDao().findEmployeeByCode("EMP002")!!

        // 1. Create week 2026-05-04 (Monday) and populate staff
        val roster = enterpriseRepo.createOrOpenWeeklyRoster(
            actor = sup,
            weekStartIso = "2026-05-04",
            companyName = sup.companyName,
            buildingName = "Tower A (HQ)",
            floorName = "1st Floor"
        ).getOrThrow()
        assertEquals("2026-05-04", roster.weekStartDate)
        assertEquals("2026-05-10", roster.weekEndDate)

        val added = enterpriseRepo.addStaffToWeeklyRoster(sup, roster, listOf(emp1, emp2)).getOrThrow()
        assertEquals(2, added)

        // 2. Edit a cell with valid dynamic shift code (B2) and reject invalid shift code (ZZZ)
        val entries = db.enterprisePortalDao().getEntriesForRoster(roster.id)
        val e1 = entries.first { it.employeeCode == "EMP001" }
        assertTrue(enterpriseRepo.updateRosterEntryShift(sup, e1, 2, "ZZZ").isFailure)
        val updatedE1 = enterpriseRepo.updateRosterEntryShift(sup, e1, 2, "B2").getOrThrow()
        assertEquals("B2", updatedE1.wedShift)

        // 3. Publish roster
        val published = enterpriseRepo.updateRosterStatus(sup, roster, WeeklyRosterStatus.PUBLISHED).getOrThrow()
        assertEquals(WeeklyRosterStatus.PUBLISHED, published.status)

        // 4. Copy previous week into 2026-05-11
        val nextWeek = enterpriseRepo.copyPreviousWeekRoster(sup, "2026-05-11").getOrThrow()
        assertEquals("2026-05-11", nextWeek.weekStartDate)
        val nextWeekEntries = db.enterprisePortalDao().getEntriesForRoster(nextWeek.id)
        assertEquals(2, nextWeekEntries.size)
        assertEquals("B2", nextWeekEntries.first { it.employeeCode == "EMP001" }.wedShift)

        // 5. Real OOXML .xlsx Export + round-trip Import Validation (with 1 valid & 1 invalid CSV row)
        val xlsxBytes = enterpriseRepo.rosterExcelEngine.buildRosterXlsxBytes(
            weekStartDate = "2026-05-04",
            scopeTitle = "Tower A",
            entries = db.enterprisePortalDao().getEntriesForRoster(roster.id)
        )
        assertTrue("Valid XLSX ZIP magic bytes expected", xlsxBytes.size > 100 && xlsxBytes[0] == 0x50.toByte() && xlsxBytes[1] == 0x4B.toByte())

        val roundTripPreview = enterpriseRepo.previewWeeklyRosterImport("roster.xlsx", xlsxBytes, "2026-05-04")
        assertEquals(2, roundTripPreview.validRows.size)
        assertEquals(0, roundTripPreview.invalidRows.size)
        assertTrue("Existing week requires overwrite confirmation", roundTripPreview.requiresOverwriteConfirmation)

        // Verify invalid EMP ID + invalid shift code are flagged cleanly and error report CSV generates
        val mixedCsv = """
            EMP ID,Employee Name,Designation,Monday,Tuesday,Wednesday,Thursday,Friday,Saturday,Sunday
            EMP001,Aarav,Associate,A,A,B2,B2,C,C,WO
            BAD999,Ghost,Associate,A,BADSHIFT,A,A,A,A,WO
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val mixedPreview = enterpriseRepo.previewWeeklyRosterImport("mixed.csv", mixedCsv, "2026-05-18")
        assertEquals(1, mixedPreview.validRows.size)
        assertEquals(1, mixedPreview.invalidRows.size)
        val errorFile = enterpriseRepo.rosterExcelEngine.writeErrorReportCsvToCache(mixedPreview)
        assertTrue(errorFile.file.exists() && errorFile.file.readText().contains("BAD999"))

        // Confirm valid import & verify import history recorded
        enterpriseRepo.confirmWeeklyRosterImport(sup, mixedPreview, confirmOverwrite = false).getOrThrow()
        assertTrue(db.enterprisePortalDao().getEntriesForEmployee(emp1.id, emp1.employeeCode).any { it.weekStartDate == "2026-05-18" })
    }

    @Test
    fun superAdminCompleteDataReset_createsBackup_clearsOperationalData_preservesMaster_andBlocksNonSuperAdmin() = runTest {
        officeRepo.ensureBootstrapData()
        hkRepo.ensureBootstrapHousekeepingData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val sup = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val emp = db.officeOsDao().findEmployeeByCode("EMP001")!!

        // Create operational attendance & weekly roster records
        officeRepo.clockIn(emp).getOrThrow()
        val roster = enterpriseRepo.createOrOpenWeeklyRoster(sup, "2026-05-04", sup.companyName, "Tower A", "1st Floor").getOrThrow()
        enterpriseRepo.addStaffToWeeklyRoster(sup, roster, listOf(emp)).getOrThrow()
        val employeeCountBefore = db.officeOsDao().countEmployees()
        val companyCountBefore = db.enterprisePortalDao().countCompanies()

        // Non-Super-Admin (Supervisor & Staff) strictly blocked
        assertTrue(enterpriseRepo.previewResetCounts(sup).isFailure)
        assertTrue(enterpriseRepo.executeCompleteDataReset(sup, "KVSup@2026", "RESET ALL DATA").isFailure)

        // Wrong password or wrong phrase rejected
        assertTrue(enterpriseRepo.executeCompleteDataReset(admin, "WrongAdminPwd", "RESET ALL DATA").isFailure)
        assertTrue(enterpriseRepo.executeCompleteDataReset(admin, "Admin@KV2026", "reset all data").isFailure)

        // Super Admin valid 5-step operational reset succeeds
        val result = enterpriseRepo.executeCompleteDataReset(
            actor = admin,
            adminPassword = "Admin@KV2026",
            typedConfirmationPhrase = "RESET ALL DATA",
            resetScope = DataResetScope.OPERATIONAL
        ).getOrThrow()

        // Backup file was automatically created on disk
        val backupFile = File(result.backupFilePath)
        assertTrue("Automatic backup file must exist before deletion", backupFile.exists() && backupFile.length() > 50)

        // Operational data cleared
        assertEquals(0, db.enterprisePortalDao().countAttendanceSessions())
        assertEquals(0, db.enterprisePortalDao().countWeeklyRosters())
        assertEquals(0, db.enterprisePortalDao().countWeeklyRosterEntries())

        // Employee Master, accounts, companies, buildings, floors, and shift configs STRICTLY PRESERVED
        assertEquals(employeeCountBefore, db.officeOsDao().countEmployees())
        assertEquals(companyCountBefore, db.enterprisePortalDao().countCompanies())
        assertNotNull(db.officeOsDao().findEmployeeByCode("EMP001"))
        assertTrue(db.enterprisePortalDao().countShiftConfigs() >= 7)
    }

    @Test
    fun adminAiChatbotGrounding_reflectsLiveDatabaseRecords_andBlocksNonAdmins() = runTest {
        officeRepo.ensureBootstrapData()
        hkRepo.ensureBootstrapHousekeepingData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val emp = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val sup = db.officeOsDao().findEmployeeByCode("SUP-101")!!

        // Clock in EMP001 and create a password reset request
        officeRepo.clockIn(emp).getOrThrow()
        enterpriseRepo.submitForgotPasswordRequest("SUP-101", sup.contactNumber, "Forgot").getOrThrow()

        // Non-Admin strictly rejected
        var blocked = false
        try {
            enterpriseRepo.buildAuthoritativeDatabaseContextForAdmin(sup)
        } catch (_: SecurityException) {
            blocked = true
        }
        assertTrue("Supervisor must be blocked from Admin AI DB context", blocked)

        // Admin receives accurate live DB snapshot
        val snapshot = enterpriseRepo.buildAuthoritativeDatabaseContextForAdmin(admin)
        assertTrue(snapshot.contains("PRESENT TODAY"))
        assertTrue(snapshot.contains("EMP001"))
        assertTrue(snapshot.contains("PASSWORD RESET REQUESTS"))
        assertTrue(snapshot.contains("SUP-101"))
    }
}
