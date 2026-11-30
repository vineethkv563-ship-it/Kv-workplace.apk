package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BatteryAlertStatus
import com.example.data.local.BatteryAttributionStatus
import com.example.data.local.CompanyStatus
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.OtpPurpose
import com.example.data.local.SecureVault
import com.example.data.local.ShiftStatus
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceMode
import com.example.data.repository.AuthResult
import com.example.data.repository.BatteryMonitoringRepository
import com.example.data.repository.EnterprisePortalRepository
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.MasterOpsRepository
import com.example.data.repository.OfficeOsRepository
import com.example.data.repository.WorkplaceModeRepository
import com.example.device.BatteryMonitorEngine
import com.example.device.ExcelReportExporter
import com.example.device.HousekeepingPdfExporter
import com.example.device.LocationEngine
import com.example.device.ObservedAppBatteryTelemetry
import com.example.device.WorkProfileInspector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.zip.ZipFile

/**
 * Comprehensive verification suite covering all KV WORKPLACE Platform Upgrade requirements:
 * 1. Existing Super Admin & Company Admin credential preservation
 * 2. Multiple Admin accounts per company (default 5, expandable, unique Login IDs, rename preserves records)
 * 3. Single Common Login auto-detecting all 4 roles
 * 4. Staff first-time login with KVWork@2026 -> mandatory change -> permanent invalidation
 * 5. Forgot Password via Registered Mobile 6-digit OTP verification
 * 6. Remember Me persistent session + immediate revocation on account/company deactivation
 * 7. Duty-Hours Application-Wise Battery Monitoring (duty-hours-only, honest Data Unavailable,
 *    Supervisor excessive-usage alert trigger, acknowledge/resolve, and .xlsx export)
 * 8. Duty Hours Phone Restriction lock, anti-clock-tampering, OTP logout block, Festival Mode release,
 *    and Admin Remote Emergency Unlock
 */
@RunWith(RobolectricTestRunner::class)
class PlatformUpgradeSuiteTest {

    private lateinit var context: Context
    private lateinit var db: OfficeOsDatabase
    private lateinit var vault: SecureVault
    private lateinit var officeRepo: OfficeOsRepository
    private lateinit var hkRepo: HousekeepingRepository
    private lateinit var masterRepo: MasterOpsRepository
    private lateinit var modeRepo: WorkplaceModeRepository
    private lateinit var enterpriseRepo: EnterprisePortalRepository
    private lateinit var batteryRepo: BatteryMonitoringRepository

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
            excelReportExporter = ExcelReportExporter(context),
            workplaceModeDao = db.workplaceModeDao(),
            enterpriseDao = db.enterprisePortalDao()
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
            secureVault = vault,
            workplaceModeDao = db.workplaceModeDao()
        )
        modeRepo = WorkplaceModeRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            workplaceModeDao = db.workplaceModeDao()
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
        batteryRepo = BatteryMonitoringRepository(
            context = context,
            batteryDao = db.batteryMonitoringDao(),
            officeOsDao = db.officeOsDao(),
            engine = BatteryMonitorEngine(context)
        )

        runBlocking {
            vault.clearSession()
            vault.clearEnrolledStaffCredentials()
            vault.saveVerifiedCompany(
                companyId = "comp-carelon",
                companyCode = "CARELONDTSS",
                companyName = "Carelon"
            )
            officeRepo.ensureBootstrapData()
            hkRepo.ensureBootstrapHousekeepingData()
            masterRepo.ensureMasterBootstrapData()
            modeRepo.ensureBootstrapData()
            enterpriseRepo.ensureEnterpriseBootstrapData()
        }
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
    fun existingSuperAdminAndCompanyAdminCredentials_remainIntactAndWorking() = runBlocking {
        // 1. Existing Super Admin credentials work via unified common login (no portalRole required)
        val superRes = officeRepo.authenticate("admin", "Admin@KV2026", portalRole = null, rememberMe = true)
        assertTrue("Existing Super Admin login must keep working", superRes is AuthResult.Success)
        val superUser = (superRes as AuthResult.Success).employee
        assertTrue(superUser.isSuperAdmin)
        assertEquals(UserRole.ADMIN, superUser.role)
        assertTrue("Stored password must remain PBKDF2 hashed", superUser.passwordHash.startsWith("PBKDF2$"))

        // 2. Existing Carelon Company Admin credentials work via unified common login
        val companyAdminRes = officeRepo.authenticate("CAR-ADMIN", "Admin@KV2026", portalRole = null, rememberMe = true)
        assertTrue("Existing Company Admin login must keep working", companyAdminRes is AuthResult.Success)
        val carelonAdmin = (companyAdminRes as AuthResult.Success).employee
        assertFalse(carelonAdmin.isSuperAdmin)
        assertEquals("comp-carelon", carelonAdmin.companyId)
    }

    @Test
    fun multipleCompanyAdmins_enforceDefaultLimitFive_expandableBySuperAdmin_renamePreservesId_andAuditsPasswordReset() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val carelonAdmin = db.officeOsDao().findEmployeeByCode("CAR-ADMIN")!!

        // Non-Super-Admin CANNOT create company Admin accounts
        val forbidden = enterpriseRepo.createCompanyAdminAccount(
            superAdmin = carelonAdmin,
            companyId = "comp-carelon",
            loginId = "Admin-Rogue",
            displayName = "Rogue",
            initialPassword = "Admin@KV2026"
        )
        assertTrue("Company Admin must not be allowed to create other Company Admins", forbidden.isFailure)

        // Carelon already has 1 existing Company Admin (CAR-ADMIN); create 4 more -> total 5 (default limit)
        val created1 = enterpriseRepo.createCompanyAdminAccount(
            superAdmin = superAdmin,
            companyId = "comp-carelon",
            loginId = "Admin-1",
            displayName = "Sharif",
            initialPassword = "Admin@KV2026"
        ).getOrThrow()
        assertEquals("Admin-1", created1.employeeCode)
        assertEquals("Sharif", created1.fullName)
        assertTrue(created1.passwordHash.startsWith("PBKDF2$"))

        enterpriseRepo.createCompanyAdminAccount(superAdmin, "comp-carelon", "Admin-2", "Madhu Bai", "Admin@KV2026").getOrThrow()
        enterpriseRepo.createCompanyAdminAccount(superAdmin, "comp-carelon", "Admin-3", "Priya Nair", "Admin@KV2026").getOrThrow()
        enterpriseRepo.createCompanyAdminAccount(superAdmin, "comp-carelon", "Admin-4", "Kiran Rao", "Admin@KV2026").getOrThrow()

        // Duplicate Login ID rejected
        val dup = enterpriseRepo.createCompanyAdminAccount(superAdmin, "comp-carelon", "Admin-1", "Duplicate", "Admin@KV2026")
        assertTrue("Duplicate Login ID must be rejected", dup.isFailure)

        // 6th Admin account blocked by default limit of 5
        val blockedSixth = enterpriseRepo.createCompanyAdminAccount(superAdmin, "comp-carelon", "Admin-5", "Extra Admin", "Admin@KV2026")
        assertTrue("6th company Admin must be blocked at default quota 5", blockedSixth.isFailure)

        // Super Admin increases limit to 7 -> 6th Admin now succeeds
        val raisedCompany = enterpriseRepo.updateCompanyMaxAdminAccounts(superAdmin, "comp-carelon", 7).getOrThrow()
        assertEquals(7, raisedCompany.maxAdminAccounts)
        val sixth = enterpriseRepo.createCompanyAdminAccount(superAdmin, "comp-carelon", "Admin-5", "Extra Admin", "Admin@KV2026").getOrThrow()
        assertEquals("Admin-5", sixth.employeeCode)

        // Rename & customize Login ID preserves stable primary key ID
        val originalId = created1.id
        val renamed = enterpriseRepo.updateCompanyAdminAccount(
            superAdmin = superAdmin,
            adminId = originalId,
            newLoginId = "CAR-SHARIF-01",
            newDisplayName = "Sharif Operations Lead",
            newCompanyId = "comp-carelon",
            isActive = true,
            permissionsCsv = "STAFF,ATTENDANCE,REPORTS,BATTERY"
        ).getOrThrow()
        assertEquals("Stable primary key must not change when renaming Login ID", originalId, renamed.id)
        assertEquals("CAR-SHARIF-01", renamed.employeeCode)
        assertEquals("Sharif Operations Lead", renamed.fullName)

        // Reset password -> old password rejected, new password works, audited
        enterpriseRepo.resetCompanyAdminPassword(
            superAdmin = superAdmin,
            adminId = originalId,
            newPassword = "NewAdmin#2027",
            forceChangeOnNextLogin = false
        ).getOrThrow()

        assertTrue(officeRepo.authenticate("CAR-SHARIF-01", "Admin@KV2026", null) is AuthResult.Error)
        assertTrue(officeRepo.authenticate("CAR-SHARIF-01", "NewAdmin#2027", null) is AuthResult.Success)

        val pwdAudits = db.enterprisePortalDao().observePasswordAuditLogs().first()
        assertTrue(
            "Password reset must be recorded in audit history",
            pwdAudits.any { it.employeeCode == "CAR-SHARIF-01" && it.action.contains("RESET", ignoreCase = true) }
        )
    }

    @Test
    fun singleCommonLogin_autoDetectsAllFourRoles_withoutRoleSelectorTabs() = runBlocking {
        // 1. Staff
        val staffAuth = officeRepo.authenticate("EMP001", "KVWork@2026", portalRole = null)
        assertTrue(staffAuth is AuthResult.Success)
        assertEquals(UserRole.EMPLOYEE, (staffAuth as AuthResult.Success).employee.role)

        // 2. Supervisor
        val supAuth = officeRepo.authenticate("SUP-101", "Super@KV2026", portalRole = null)
        assertTrue(supAuth is AuthResult.Success)
        assertEquals(UserRole.SUPERVISOR, (supAuth as AuthResult.Success).employee.role)

        // 3. Company Admin
        val compAdminAuth = officeRepo.authenticate("CAR-ADMIN", "Admin@KV2026", portalRole = null)
        assertTrue(compAdminAuth is AuthResult.Success)
        val compAdmin = (compAdminAuth as AuthResult.Success).employee
        assertEquals(UserRole.ADMIN, compAdmin.role)
        assertFalse(compAdmin.isSuperAdmin)

        // 4. Super Admin
        val superAuth = officeRepo.authenticate("admin", "Admin@KV2026", portalRole = null)
        assertTrue(superAuth is AuthResult.Success)
        val superAdmin = (superAuth as AuthResult.Success).employee
        assertEquals(UserRole.ADMIN, superAdmin.role)
        assertTrue(superAdmin.isSuperAdmin)
    }

    @Test
    fun staffFirstTimeLogin_withKVWork2026_requiresChange_andPermanentlyInvalidatesDefaultPassword() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val newStaff = enterpriseRepo.createEmployeeWithInitialMobilePassword(
            actor = superAdmin,
            employeeCode = "KV-NEW-55",
            fullName = "Anita Sharma",
            designation = "Housekeeping Staff",
            department = "Housekeeping",
            companyName = "Carelon",
            buildingName = "Carelon Tower A",
            floorName = "3rd Floor",
            mobileNumber = "+91 9811223344",
            role = UserRole.EMPLOYEE,
            reportingSupervisor = "SUP-101",
            dateOfJoining = "2026-06-01"
        ).getOrThrow()

        assertTrue(newStaff.mustChangePassword)
        assertTrue(newStaff.initialPasswordActive)

        // First login with KVWork@2026 succeeds and mandates password change
        val firstLogin = officeRepo.authenticate("KV-NEW-55", "KVWork@2026", portalRole = null)
        assertTrue(firstLogin is AuthResult.Success)
        assertTrue((firstLogin as AuthResult.Success).employee.mustChangePassword)

        // Reusing KVWork@2026 as permanent password MUST fail
        val reuseFail = enterpriseRepo.changeOwnPassword(newStaff, "KVWork@2026", "KVWork@2026", "KVWork@2026")
        assertTrue("Reusing KVWork@2026 must be blocked", reuseFail.isFailure)

        // Setting a strong personal password clears initialPasswordActive permanently
        val updated = enterpriseRepo.changeOwnPassword(newStaff, "KVWork@2026", "MySafePass@55", "MySafePass@55").getOrThrow()
        assertFalse(updated.mustChangePassword)
        assertFalse(updated.initialPasswordActive)
        assertNotEquals(newStaff.passwordHash, updated.passwordHash)

        // Old default password KVWork@2026 permanently rejected after logout
        officeRepo.signOut("KV-NEW-55")
        val oldPwdRetry = officeRepo.authenticate("KV-NEW-55", "KVWork@2026", portalRole = null)
        assertTrue("KVWork@2026 must NEVER work after first password change", oldPwdRetry is AuthResult.Error)

        // Personal password works cleanly
        val newPwdLogin = officeRepo.authenticate("KV-NEW-55", "MySafePass@55", portalRole = null)
        assertTrue(newPwdLogin is AuthResult.Success)
        assertFalse((newPwdLogin as AuthResult.Success).employee.mustChangePassword)
    }

    @Test
    fun forgotPasswordOtp_verifiesRegisteredMobile_andResetsPasswordSecurely() = runBlocking {
        // 1. Unregistered mobile number rejected
        val wrongMobile = enterpriseRepo.requestForgotPasswordOtp("EMP007", "9999900000")
        assertTrue("Unregistered mobile must be rejected", wrongMobile.isFailure)

        // 2. Registered mobile generates 6-digit OTP
        val dispatch = enterpriseRepo.requestForgotPasswordOtp("EMP007", "9876540007").getOrThrow()
        assertEquals(6, dispatch.localVerificationCode.length)
        assertEquals("EMP007", dispatch.employeeCode)

        // 3. Wrong OTP fails
        val badOtp = enterpriseRepo.verifyForgotPasswordOtpAndReset(
            employeeCode = "EMP007",
            registeredMobile = "9876540007",
            otpCode = "000000",
            newPassword = "ResetPass@2027",
            confirmPassword = "ResetPass@2027"
        )
        assertTrue("Invalid OTP must be rejected", badOtp.isFailure)

        // 4. Correct OTP resets password securely
        enterpriseRepo.verifyForgotPasswordOtpAndReset(
            employeeCode = "EMP007",
            registeredMobile = "9876540007",
            otpCode = dispatch.localVerificationCode,
            newPassword = "ResetPass@2027",
            confirmPassword = "ResetPass@2027"
        ).getOrThrow()

        // 5. Old password rejected, new password succeeds
        assertTrue(officeRepo.authenticate("EMP007", "KVWork@2026", null) is AuthResult.Error)
        assertTrue(officeRepo.authenticate("EMP007", "ResetPass@2027", null) is AuthResult.Success)
    }

    @Test
    fun rememberMeSession_persistsAcrossRestart_andImmediatelyRevokesWhenDeactivatedOrSuspended() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val authRes = officeRepo.authenticate("CAR-ADMIN", "Admin@KV2026", portalRole = null, rememberMe = true)
        assertTrue(authRes is AuthResult.Success)
        val carelonAdmin = (authRes as AuthResult.Success).employee

        // Session persisted in encrypted SecureVault
        val saved = vault.getSnapshot()
        assertEquals(carelonAdmin.id, saved.activeUserId)
        assertEquals("CAR-ADMIN", saved.activeEmployeeCode)
        assertNull("Active account session must remain valid", officeRepo.validateActiveSessionOrRevoke(carelonAdmin.id))

        // Deactivate account -> session revoked IMMEDIATELY
        enterpriseRepo.toggleCompanyAdminActive(superAdmin, carelonAdmin.id, isActive = false).getOrThrow()
        val revokeNotice = officeRepo.validateActiveSessionOrRevoke(carelonAdmin.id)
        assertNotNull("Deactivated account session MUST be revoked immediately", revokeNotice)
        assertNull("Vault activeUserId must be cleared after revocation", vault.getSnapshot().activeUserId)

        // Reactivate account, sign back in, then SUSPEND company -> session revoked IMMEDIATELY
        enterpriseRepo.toggleCompanyAdminActive(superAdmin, carelonAdmin.id, isActive = true).getOrThrow()
        assertTrue(officeRepo.authenticate("CAR-ADMIN", "Admin@KV2026", null, rememberMe = true) is AuthResult.Success)
        enterpriseRepo.updateCompanyStatusAndSubscription(
            superAdmin = superAdmin,
            companyId = "comp-carelon",
            companyStatus = CompanyStatus.SUSPENDED,
            subscriptionPlan = "ENTERPRISE",
            subscriptionStatus = "SUSPENDED"
        ).getOrThrow()

        val suspendNotice = officeRepo.validateActiveSessionOrRevoke(carelonAdmin.id)
        assertNotNull("Suspended company session MUST be revoked immediately", suspendNotice)
        assertNull(vault.getSnapshot().activeUserId)
        assertTrue(
            "Suspended company user must be blocked on new login",
            officeRepo.authenticate("CAR-ADMIN", "Admin@KV2026", null) is AuthResult.Error
        )
    }

    @Test
    fun dutyHoursBatteryMonitoring_honestUnavailableAttribution_supervisorAlert_andXlsxExport() = runBlocking {
        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val supervisor = db.officeOsDao().findEmployeeByCode("SUP-101")!!
        val staff = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val now = System.currentTimeMillis()

        // 1. Off-duty (no active shift): duty-hours-only monitoring MUST NOT record data
        val offDutyRecords = batteryRepo.recordBatteryTelemetrySnapshot(
            employee = staff,
            activeSession = null,
            observations = listOf(
                ObservedAppBatteryTelemetry(
                    packageName = "com.google.android.youtube",
                    appName = "YouTube",
                    appCategory = "Unauthorized / Entertainment",
                    isUnauthorizedApp = true,
                    batteryPercent = 18.5,
                    estimatedMah = 740.0,
                    attributionStatus = BatteryAttributionStatus.REPORTED,
                    foregroundMinutes = 35,
                    backgroundMinutes = 5
                )
            ),
            monitoringStartAt = now - 3_600_000L,
            monitoringEndAt = now
        ).getOrThrow()
        assertTrue("Off-duty battery recording must be skipped when dutyHoursOnly=true", offDutyRecords.isEmpty())

        // 2. Active duty shift: record BOTH an honest DATA_UNAVAILABLE observation and an enterprise REPORTED YouTube observation
        val shift = masterRepo.startFloorShift(staff, "7th Floor", "Restroom", now - 3_600_000L).getOrThrow()
        val recorded = batteryRepo.recordBatteryTelemetrySnapshot(
            employee = staff,
            activeSession = shift,
            observations = listOf(
                ObservedAppBatteryTelemetry(
                    packageName = "com.instagram.android",
                    appName = "Instagram",
                    appCategory = "Unauthorized / Social",
                    isUnauthorizedApp = true,
                    batteryPercent = null,
                    estimatedMah = null,
                    attributionStatus = BatteryAttributionStatus.DATA_UNAVAILABLE,
                    foregroundMinutes = 8,
                    backgroundMinutes = 2
                ),
                ObservedAppBatteryTelemetry(
                    packageName = "com.google.android.youtube",
                    appName = "YouTube",
                    appCategory = "Unauthorized / Video",
                    isUnauthorizedApp = true,
                    batteryPercent = 16.4,
                    estimatedMah = 656.0,
                    attributionStatus = BatteryAttributionStatus.REPORTED,
                    foregroundMinutes = 28,
                    backgroundMinutes = 4
                )
            ),
            monitoringStartAt = now - 3_600_000L,
            monitoringEndAt = now,
            deviceBatteryStartPct = 92,
            deviceBatteryEndPct = 71
        ).getOrThrow()

        assertEquals(2, recorded.size)
        val insta = recorded.first { it.packageName == "com.instagram.android" }
        assertNull("Unavailable per-app battery MUST stay null (never fabricated)", insta.batteryPercent)
        assertEquals(BatteryAttributionStatus.DATA_UNAVAILABLE, insta.attributionStatus)
        assertEquals("Data Unavailable", insta.displayBatteryValue)

        // 3. Automated Supervisor Battery Alert triggered for unauthorized YouTube usage exceeding threshold
        val alerts = db.batteryMonitoringDao().getAllAlertsSnapshot()
        val ytAlert = alerts.firstOrNull { it.employeeId == staff.id && it.packageName == "com.google.android.youtube" }
        assertNotNull("Supervisor Battery Alert must trigger automatically for excessive unauthorized app usage", ytAlert)
        assertEquals(BatteryAlertStatus.ACTIVE, ytAlert!!.status)

        // 4. Supervisor acknowledges & resolves alert
        val acked = batteryRepo.updateAlertStatus(supervisor, ytAlert.id, BatteryAlertStatus.ACKNOWLEDGED).getOrThrow()
        assertEquals(BatteryAlertStatus.ACKNOWLEDGED, acked.status)
        val resolved = batteryRepo.updateAlertStatus(superAdmin, ytAlert.id, BatteryAlertStatus.RESOLVED).getOrThrow()
        assertEquals(BatteryAlertStatus.RESOLVED, resolved.status)

        // 5. Real Excel (.xlsx) report export produces a valid OOXML zip archive with both sheets
        val export = batteryRepo.exportBatteryReportXlsx(
            actor = superAdmin,
            records = recorded,
            alerts = listOf(resolved),
            scopeLabel = "Carelon"
        ).getOrThrow()
        assertTrue(export.file.exists())
        assertTrue(export.fileName.endsWith(".xlsx"))
        ZipFile(export.file).use { zip ->
            assertNotNull(zip.getEntry("xl/workbook.xml"))
            assertNotNull(zip.getEntry("xl/worksheets/sheet1.xml"))
            assertNotNull(zip.getEntry("xl/worksheets/sheet2.xml"))
        }
    }

    @Test
    fun dutyHoursRestrictions_blockEarlyOtpLogout_detectClockTampering_andReleaseOnRemoteUnlockOrFestivalMode() = runBlocking {
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val staff = db.officeOsDao().findEmployeeByCode("EMP007")!!
        val now = 1_750_000_000_000L

        val shift = masterRepo.startFloorShift(staff, "7th Floor", "Restroom", now).getOrThrow()

        // 1. Monotonic anti-clock-tampering: advancing wall clock by 10 hours while elapsedRealtime only moved 10 minutes
        val tamperedShift = shift.copy(clockInElapsedRealtimeMs = 100_000L)
        val tamperEval = tamperedShift.evaluateShiftLock(
            wallNowMillis = now + 10L * 3_600_000L,
            currentElapsedRealtimeMs = 100_000L + 10L * 60_000L,
            blockClockTampering = true
        )
        assertTrue("Forward wall-clock jump must be flagged as clock tampering", tamperEval.clockTamperingDetected)
        assertFalse("Tampered clock must NEVER allow early shift logout", tamperEval.canLogout)

        // 2. Early OTP App Logout is blocked during locked Duty Mode shift to prevent restriction bypass
        val otp = masterRepo.requestOtp("EMP007", "9876540007", OtpPurpose.APP_LOGOUT, UserRole.EMPLOYEE, now + 60_000L)
            .getOrThrow()
        val blockedOtpLogout = masterRepo.verifyAppLogoutOtpPreservingShift(
            user = staff,
            mobileNumber = "9876540007",
            otpInput = otp.offlineDemoOtp,
            nowMillis = now + 120_000L
        )
        assertTrue("Early OTP App Logout must be blocked during locked Duty Mode shift", blockedOtpLogout.isFailure)

        // 3. Festival Mode automatically releases restrictions
        val policy = modeRepo.getDutyRestrictionPolicySnapshot()
        assertTrue(policy.shouldEnforceRestrictions(WorkplaceMode.DUTY, emergencyUnlocked = false))
        assertFalse(policy.shouldEnforceRestrictions(WorkplaceMode.FESTIVAL, emergencyUnlocked = false))

        // 4. Admin Remote Emergency Unlock immediately marks shift emergencyUnlocked & releases lock
        modeRepo.remoteEmergencyUnlockDevice(
            admin = admin,
            targetEmployee = staff,
            reason = "Approved medical emergency early departure"
        ).getOrThrow()
        val unlockedShift = db.officeOsDao().getActiveSession(staff.id)!!
        assertTrue(unlockedShift.emergencyUnlocked)
        assertEquals("admin", unlockedShift.remoteUnlockIssuedBy)
        assertFalse(policy.shouldEnforceRestrictions(WorkplaceMode.DUTY, emergencyUnlocked = unlockedShift.emergencyUnlocked))

        // 5. After Remote Emergency Unlock, shift logout succeeds cleanly
        val completed = masterRepo.attemptShiftLogout(staff, now + 180_000L).getOrThrow()
        assertEquals(ShiftStatus.COMPLETED, completed?.status)
    }
}
