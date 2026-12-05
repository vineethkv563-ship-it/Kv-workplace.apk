package com.example

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AllowedAppEntity
import com.example.data.local.FamilyRelationships
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.SecureVault
import com.example.data.local.UserRole
import com.example.data.local.WorkAppCategory
import com.example.data.local.WorkAppKey
import com.example.data.repository.AuthResult
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.OfficeOsRepository
import com.example.data.repository.ProfileRepository
import com.example.device.BootRecoveryReceiver
import com.example.device.CallDurationMonitor
import com.example.device.ExcelReportExporter
import com.example.device.HousekeepingPdfExporter
import com.example.device.KioskLauncherController
import com.example.device.KvDevicePolicyController
import com.example.device.LocationEngine
import com.example.device.WorkAppLauncher
import com.example.device.WorkProfileInspector
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.ui.viewmodel.OfficeOsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfficeOsVerificationTest {

    private lateinit var context: Context
    private lateinit var db: OfficeOsDatabase
    private lateinit var vault: SecureVault
    private lateinit var repository: OfficeOsRepository
    private lateinit var housekeepingRepository: HousekeepingRepository
    private lateinit var profileRepository: ProfileRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OfficeOsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = SecureVault(context)
        val locationEngine = LocationEngine(context)
        repository = OfficeOsRepository(
            context = context,
            dao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = locationEngine,
            workProfileInspector = WorkProfileInspector(context),
            excelReportExporter = ExcelReportExporter(context)
        )
        housekeepingRepository = HousekeepingRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = locationEngine,
            pdfExporter = HousekeepingPdfExporter(context)
        )
        profileRepository = ProfileRepository(
            officeOsDao = db.officeOsDao(),
            profileDao = db.profileDao()
        )
        runBlocking {
            vault.clearSession()
            vault.clearEnrolledStaffCredentials()
            vault.saveVerifiedCompany(
                companyId = "comp-carelon",
                companyCode = "CARELONDTSS",
                companyName = "Carelon"
            )
            repository.ensureBootstrapData()
            housekeepingRepository.ensureBootstrapHousekeepingData()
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
    fun `two stage staff app login then shift login prevents flicker null frame`() = runBlocking {
        // Stage 1: First-time App Login saves credentials inside app without starting shift yet
        val appLoginResult = repository.authenticate("EMP007", "KVWork@2026", UserRole.EMPLOYEE)
        assertTrue(appLoginResult is AuthResult.Success)
        val savedPrefs = vault.getSnapshot()
        assertEquals("EMP007", savedPrefs.savedStaffEmployeeCode)
        assertNull("App Login must not start launcher session before Shift Login", savedPrefs.activeUserId)
        assertNull(db.officeOsDao().getActiveSession((appLoginResult as AuthResult.Success).employee.id))

        // Stage 2: In-app Shift Login clocks in and starts controlled launcher session
        val shiftLoginResult = repository.shiftLoginWithSavedAccount()
        assertTrue(shiftLoginResult is AuthResult.Success)
        val activePrefs = vault.getSnapshot()
        assertNotNull(activePrefs.activeUserId)
        assertTrue(activePrefs.isShiftSessionActive)
        assertNotNull(db.officeOsDao().getActiveSession(appLoginResult.employee.id))

        // Verify OfficeOsViewModel never emits a transient (isLoading = false, currentUser = null) frame
        @OptIn(ExperimentalCoroutinesApi::class)
        val mainDispatcher = UnconfinedTestDispatcher()
        @OptIn(ExperimentalCoroutinesApi::class)
        Dispatchers.setMain(mainDispatcher)
        val vmStore = ViewModelStore()
        try {
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return OfficeOsViewModel(repository, CallDurationMonitor(context)) as T
                }
            }
            val vm = ViewModelProvider(vmStore, factory)[OfficeOsViewModel::class.java]
            val firstResolved = withTimeout(10_000L) { vm.uiState.first { !it.isLoading } }
            assertNotNull("First non-loading state must resolve currentUser synchronously without flicker", firstResolved.currentUser)
            assertEquals("EMP007", firstResolved.currentUser?.employeeCode)
            assertNotNull(firstResolved.activeSession)

            // Ensure uiState stays stable without spurious mutations
            delay(200L)
            assertEquals(firstResolved.currentUser?.id, vm.uiState.value.currentUser?.id)
        } finally {
            vmStore.clear()
            @OptIn(ExperimentalCoroutinesApi::class)
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `work launcher manifest registers persistent singleTask home launcher and boot recovery`() {
        val pm = context.packageManager
        val launcherComp = ComponentName(context, WorkLauncherActivity::class.java)
        val info = pm.getActivityInfo(launcherComp, PackageManager.GET_META_DATA)

        assertTrue("WorkLauncherActivity must stay enabled so Android never revokes ROLE_HOME", info.enabled)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
        assertTrue(
            "WorkLauncherActivity must handle orientation & screenSize config changes without recreation",
            (info.configChanges and ActivityInfo.CONFIG_ORIENTATION) != 0 &&
                (info.configChanges and ActivityInfo.CONFIG_SCREEN_SIZE) != 0
        )

        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

        // When logged out, WorkHomeAlias is disabled so personal home launcher remains active
        KioskLauncherController.disableHomeLauncherComponent(context)
        val homeResolvesWhenLoggedOut = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        assertFalse(
            "WorkHomeAlias must not intercept CATEGORY_HOME while logged out",
            homeResolvesWhenLoggedOut.any { it.activityInfo.name == KioskLauncherController.WORK_HOME_ALIAS_CLASS_NAME }
        )
        assertTrue(
            "WorkLauncherActivity itself must remain enabled even when home alias is disabled",
            pm.getComponentEnabledSetting(launcherComp) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        )

        // When Staff Mode activates, WorkHomeAlias is enabled and resolves CATEGORY_HOME
        KioskLauncherController.enableHomeLauncherComponent(context)
        val homeResolvesWhenActive = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        val aliasResolve = homeResolvesWhenActive.firstOrNull {
            it.activityInfo.name == KioskLauncherController.WORK_HOME_ALIAS_CLASS_NAME
        }
        assertNotNull("WorkHomeAlias must resolve CATEGORY_HOME intents during active Staff Mode", aliasResolve)
        assertEquals(WorkLauncherActivity::class.java.name, aliasResolve?.activityInfo?.targetActivity)

        val bootComp = ComponentName(context, BootRecoveryReceiver::class.java)
        val receiverInfo = pm.getReceiverInfo(bootComp, PackageManager.GET_META_DATA)
        assertNotNull(receiverInfo)
    }

    @Test
    fun `authorized application management supports gallery contacts custom packages and disabled app guard`() = runBlocking {
        val initialApps = repository.allowedWorkAppsFlow.first()
        assertTrue(initialApps.any { it.appKey == WorkAppKey.CAMERA && it.isEnabled })
        assertTrue(initialApps.any { it.appKey == WorkAppKey.GALLERY && it.isEnabled })
        assertTrue(initialApps.any { it.appKey == WorkAppKey.CONTACTS && it.isEnabled })
        assertTrue(initialApps.any { it.appKey == WorkAppKey.CALL && it.isEnabled })

        // Admin adds custom corporate app
        val addRes = repository.addAllowedWorkApp(
            adminCode = "admin",
            displayName = "Facility Inventory",
            description = "Warehouse scanner",
            category = WorkAppCategory.CORPORATE,
            packageName = "com.kv.inventory",
            workingHoursOnly = true
        )
        assertTrue(addRes.isSuccess)
        val customApp = addRes.getOrThrow()

        // Verify DPC allowlist includes the custom approved package
        val updatedApps = repository.allowedWorkAppsFlow.first()
        val allowlist = KvDevicePolicyController.resolveApprovedPackages(context, updatedApps)
        assertTrue(allowlist.contains("com.kv.inventory"))
        assertTrue(allowlist.contains(context.packageName))

        // Disable the app and verify WorkAppLauncher blocks launching disabled apps
        repository.setAllowedAppEnabled("admin", customApp, false)
        val disabledCopy = customApp.copy(isEnabled = false)
        val launchRes = WorkAppLauncher.launchApprovedApp(context, disabledCopy)
        assertTrue(launchRes.isFailure)
        assertTrue(launchRes.exceptionOrNull() is SecurityException)

        // Remove the app and confirm removal from allowlist
        repository.removeAllowedWorkApp("admin", customApp)
        val afterRemove = repository.allowedWorkAppsFlow.first()
        assertFalse(afterRemove.any { it.id == customApp.id })
    }

    @Test
    fun `device restart boot recovery launches work launcher only when employee session active`() = runBlocking {
        val receiver = BootRecoveryReceiver()
        val shadowApp = shadowOf(context as android.app.Application)

        // When logged out, boot recovery should NOT launch WorkLauncherActivity
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(shadowApp.nextStartedActivity)

        // After employee Shift Login, boot recovery restores WorkLauncherActivity
        assertTrue(repository.authenticate("EMP007", "KVWork@2026", UserRole.EMPLOYEE) is AuthResult.Success)
        assertTrue(repository.shiftLoginWithSavedAccount() is AuthResult.Success)

        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        val started = shadowApp.nextStartedActivity
        assertNotNull("Active employee session must recover WorkLauncherActivity after reboot", started)
        assertEquals(WorkLauncherActivity::class.java.name, started?.component?.className)
    }

    @Test
    fun `employee official profile is strictly read only for employees and editable only by admin`() = runBlocking {
        val emp7 = db.officeOsDao().findEmployeeByCode("EMP007")!!
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!

        // Employee can view own official profile
        val ownRead = profileRepository.getAuthorizedEmployeeProfile(emp7, emp7.id)
        assertTrue(ownRead.isSuccess)
        assertEquals("EMP007", ownRead.getOrThrow().first.employeeCode)
        assertTrue(ownRead.getOrThrow().first.resolvedOfficialEmail().contains("@"))

        // Employee attempting to edit official profile is strictly BLOCKED
        val blockedEdit = profileRepository.updateOfficialEmployeeProfile(
            requester = emp7,
            targetEmployeeId = emp7.id,
            fullName = "Hacked Name",
            designation = "CEO",
            department = "Exec",
            companyName = "Other",
            workLocation = "Remote",
            contactNumber = "+15559998888",
            officialEmail = "hacked@evil.com",
            dateOfJoining = "2020-01-01",
            reportingSupervisor = "Nobody",
            photoPath = null
        )
        assertTrue(blockedEdit.isFailure)
        assertTrue(blockedEdit.exceptionOrNull() is SecurityException)

        // Confirm audit trail logged CRITICAL violation and database was untouched
        val audits = db.officeOsDao().observeAuditLogs().first()
        assertTrue(audits.any { it.action == "OFFICIAL_PROFILE_EDIT_BLOCKED" && it.severity == "CRITICAL" })
        assertEquals(emp7.fullName, db.officeOsDao().findEmployeeById(emp7.id)?.fullName)

        // Admin CAN update official profile
        val adminEdit = profileRepository.updateOfficialEmployeeProfile(
            requester = admin,
            targetEmployeeId = emp7.id,
            fullName = "Arjun Menon",
            designation = "Senior Housekeeping Specialist",
            department = "Housekeeping",
            companyName = "KV Workplace Facilities Pvt. Ltd.",
            workLocation = "Tower B – 7th Floor",
            contactNumber = "+15550190007",
            officialEmail = "arjun.menon@kvworkplace.com",
            dateOfJoining = "2023-08-10",
            reportingSupervisor = "Priya Nair (SUP-101)",
            photoPath = null
        )
        assertTrue(adminEdit.isSuccess)
        assertEquals("Senior Housekeeping Specialist", db.officeOsDao().findEmployeeById(emp7.id)?.designation)
    }

    @Test
    fun `family emergency contact crud validates phone numbers tracks history and blocks cross employee access`() = runBlocking {
        val emp7 = db.officeOsDao().findEmployeeByCode("EMP007")!!
        val emp1 = db.officeOsDao().findEmployeeByCode("EMP001")!!
        val admin = db.officeOsDao().findEmployeeByCode("admin")!!

        // Reject invalid mobile number
        val badPhone = profileRepository.saveFamilyContact(
            requester = emp7,
            targetEmployeeId = emp7.id,
            existingId = null,
            memberName = "Rajesh Menon",
            relationship = "Father",
            emergencyPhone = "12345",
            alternativePhone = "",
            residentialAddress = "12 Green Park",
            additionalContactName = "",
            additionalContactPhone = ""
        )
        assertTrue(badPhone.isFailure)

        // Add first family contact
        val addFather = profileRepository.saveFamilyContact(
            requester = emp7,
            targetEmployeeId = emp7.id,
            existingId = null,
            memberName = "Rajesh Menon",
            relationship = "Father",
            emergencyPhone = "+91 9876543210",
            alternativePhone = "+91 9876500001",
            residentialAddress = "12 Green Park, Bengaluru",
            additionalContactName = "Meera Menon",
            additionalContactPhone = "+91 9876500002"
        )
        assertTrue(addFather.isSuccess)
        val fatherContact = addFather.getOrThrow()

        // Add second family contact (supports multiple members)
        val addSpouse = profileRepository.saveFamilyContact(
            requester = emp7,
            targetEmployeeId = emp7.id,
            existingId = null,
            memberName = "Kavya Menon",
            relationship = "Spouse",
            emergencyPhone = "+91 9876511111",
            alternativePhone = "",
            residentialAddress = "12 Green Park, Bengaluru",
            additionalContactName = "",
            additionalContactPhone = ""
        )
        assertTrue(addSpouse.isSuccess)
        assertEquals(2, profileRepository.observeOwnFamilyContacts(emp7.id).first().size)

        // Edit existing contact
        val editRes = profileRepository.saveFamilyContact(
            requester = emp7,
            targetEmployeeId = emp7.id,
            existingId = fatherContact.id,
            memberName = "Rajesh Menon",
            relationship = "Father",
            emergencyPhone = "+91 9999988888",
            alternativePhone = "",
            residentialAddress = "14 Green Park, Bengaluru",
            additionalContactName = "",
            additionalContactPhone = ""
        )
        assertTrue(editRes.isSuccess)
        assertEquals("+91 9999988888", editRes.getOrThrow().emergencyPhone)

        // Cross-employee read & write MUST be denied
        val crossRead = profileRepository.getAuthorizedEmployeeProfile(emp1, emp7.id)
        assertTrue(crossRead.isFailure)
        assertTrue(crossRead.exceptionOrNull() is SecurityException)

        val crossEdit = profileRepository.saveFamilyContact(
            requester = emp1,
            targetEmployeeId = emp7.id,
            existingId = fatherContact.id,
            memberName = "Unauthorized",
            relationship = "Other",
            emergencyPhone = "+91 9000000000",
            alternativePhone = "",
            residentialAddress = "",
            additionalContactName = "",
            additionalContactPhone = ""
        )
        assertTrue(crossEdit.isFailure)
        assertTrue(crossEdit.exceptionOrNull() is SecurityException)

        // Admin CAN view employee's emergency details
        val adminView = profileRepository.getAuthorizedEmployeeProfile(admin, emp7.id)
        assertTrue(adminView.isSuccess)
        assertEquals(2, adminView.getOrThrow().second.size)

        // Delete one contact and verify change history captured add + add + update + delete
        val delRes = profileRepository.deleteFamilyContact(emp7, emp7.id, addSpouse.getOrThrow())
        assertTrue(delRes.isSuccess)
        assertEquals(1, profileRepository.observeOwnFamilyContacts(emp7.id).first().size)
        val history = profileRepository.observeOwnProfileHistory(emp7.id).first()
        assertTrue(history.any { it.action == "FAMILY_CONTACT_ADDED" })
        assertTrue(history.any { it.action == "FAMILY_CONTACT_UPDATED" })
        assertTrue(history.any { it.action == "FAMILY_CONTACT_DELETED" })
        assertTrue(FamilyRelationships.all.containsAll(listOf("Father", "Mother", "Spouse", "Brother", "Sister", "Guardian", "Other")))
    }

    @Test
    fun `emergency admin unlock validates admin password and unlocks locked employee session`() = runBlocking {
        assertTrue(repository.authenticate("EMP007", "KVWork@2026", UserRole.EMPLOYEE) is AuthResult.Success)
        assertTrue(repository.shiftLoginWithSavedAccount() is AuthResult.Success)
        val emp7 = db.officeOsDao().findEmployeeByCode("EMP007")!!
        assertNotNull(vault.getSnapshot().activeUserId)

        // Wrong admin password is rejected
        val failedUnlock = repository.emergencyAdminUnlock("admin", "WrongPass!", emp7)
        assertTrue(failedUnlock.isFailure)
        assertNotNull(vault.getSnapshot().activeUserId)

        // Valid admin credentials unlock launcher and clock out active shift
        val successUnlock = repository.emergencyAdminUnlock("admin", "Admin@KV2026", emp7)
        assertTrue(successUnlock.isSuccess)
        assertNull(vault.getSnapshot().activeUserId)
        assertNull(db.officeOsDao().getActiveSession(emp7.id))
        val audits = db.officeOsDao().observeAuditLogs().first()
        assertTrue(audits.any { it.action == "EMERGENCY_ADMIN_UNLOCK" })
    }

    @Test
    fun `shift roster csv export and import bulk updates staff shifts and logs audit`() = runBlocking {
        val exporter = ExcelReportExporter(context)
        val employees = repository.allEmployeesFlow.first()
        val exportedCsv = String(exporter.buildShiftRosterCsvBytes(employees), Charsets.UTF_8)

        assertTrue(exportedCsv.contains("Employee_ID,Full_Name,Department,Designation,Shift_Name,Start_Time,End_Time,Status"))
        assertTrue(exportedCsv.contains("\"EMP007\""))
        assertTrue(exportedCsv.contains("\"EMP001\""))

        // Simulate Admin updating shift roster in Excel (including UTF-8 BOM, 24h & 12h AM/PM, and one unknown ID)
        val updatedRosterCsv = "\uFEFF" + """
            Employee_ID,Full_Name,Department,Designation,Shift_Name,Start_Time,End_Time,Status
            EMP007,Arjun Menon,Housekeeping,Housekeeping Associate,"Night Shift, Tower B",22:00,06:00,ACTIVE
            EMP001,Ramesh Kumar,Housekeeping,Housekeeping Associate,Evening Shift,2:30 PM,10:30 PM,ACTIVE
            UNKNOWN99,Ghost User,Ops,Staff,Day Shift,09:00,18:00,ACTIVE
        """.trimIndent()

        val importRes = repository.importShiftRosterFromCsvText("admin", updatedRosterCsv)
        assertTrue(importRes.isSuccess)
        val summary = importRes.getOrThrow()
        assertEquals(2, summary.updatedCount)
        assertEquals(1, summary.skippedCount)
        assertTrue(summary.updatedCodes.containsAll(listOf("EMP007", "EMP001")))

        val updatedEmp7 = db.officeOsDao().findEmployeeByCode("EMP007")!!
        assertEquals("Night Shift, Tower B", updatedEmp7.shiftName)
        assertEquals(22, updatedEmp7.shiftStartHour)
        assertEquals(0, updatedEmp7.shiftStartMinute)
        assertEquals(6, updatedEmp7.shiftEndHour)
        assertEquals(0, updatedEmp7.shiftEndMinute)

        val updatedEmp1 = db.officeOsDao().findEmployeeByCode("EMP001")!!
        assertEquals("Evening Shift", updatedEmp1.shiftName)
        assertEquals(14, updatedEmp1.shiftStartHour)
        assertEquals(30, updatedEmp1.shiftStartMinute)
        assertEquals(22, updatedEmp1.shiftEndHour)
        assertEquals(30, updatedEmp1.shiftEndMinute)

        val audits = db.officeOsDao().observeAuditLogs().first()
        assertTrue(audits.any { it.action == "SHIFT_ROSTER_IMPORTED" })
    }

    @Test
    fun `shift logout clears active launcher session before returning to normal ui while preserving saved account`() = runBlocking {
        assertTrue(repository.authenticate("EMP007", "KVWork@2026", UserRole.EMPLOYEE) is AuthResult.Success)
        assertTrue(repository.shiftLoginWithSavedAccount() is AuthResult.Success)
        val emp7 = db.officeOsDao().findEmployeeByCode("EMP007")!!
        assertNotNull(vault.getSnapshot().activeUserId)
        assertNotNull(db.officeOsDao().getActiveSession(emp7.id))

        repository.shiftLogout("EMP007", emp7)

        val postLogoutPrefs = vault.getSnapshot()
        assertNull("Active launcher session must be cleared immediately on Shift Logout", postLogoutPrefs.activeUserId)
        assertFalse(postLogoutPrefs.isShiftSessionActive)
        assertEquals("Saved employee credentials must remain available in Normal UI", "EMP007", postLogoutPrefs.savedStaffEmployeeCode)
        assertNull("Active attendance session must be clocked out on Shift Logout", db.officeOsDao().getActiveSession(emp7.id))
    }
}
