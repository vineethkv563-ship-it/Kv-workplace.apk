package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AdminPermission
import com.example.data.local.ControlTier
import com.example.data.local.EmployeeEntity
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.RolePermissionGuard
import com.example.data.local.SecureVault
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceMode
import com.example.data.repository.AuthResult
import com.example.data.repository.EnterprisePortalRepository
import com.example.data.repository.OfficeOsRepository
import com.example.data.repository.WorkplaceModeRepository
import com.example.device.ExcelReportExporter
import com.example.device.LocationEngine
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CentralizedRbacHierarchyTest {

    private lateinit var context: Context
    private lateinit var db: OfficeOsDatabase
    private lateinit var vault: SecureVault
    private lateinit var officeRepo: OfficeOsRepository
    private lateinit var enterpriseRepo: EnterprisePortalRepository
    private lateinit var workplaceModeRepo: WorkplaceModeRepository

    private lateinit var superAdmin: EmployeeEntity
    private lateinit var carelonAdmin: EmployeeEntity
    private lateinit var companyBAdmin: EmployeeEntity
    private lateinit var carelonSupervisor: EmployeeEntity
    private lateinit var carelonStaff: EmployeeEntity
    private lateinit var companyBStaff: EmployeeEntity

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("kv_office_os_secure_vault", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("kv_office_os_fallback_vault", Context.MODE_PRIVATE).edit().clear().commit()

        db = Room.inMemoryDatabaseBuilder(context, OfficeOsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = SecureVault(context)

        officeRepo = OfficeOsRepository(
            context = context,
            dao = db.officeOsDao(),
            housekeepingDao = db.housekeepingDao(),
            secureVault = vault,
            locationEngine = LocationEngine(context),
            workProfileInspector = WorkProfileInspector(context),
            excelReportExporter = ExcelReportExporter(context),
            workplaceModeDao = db.workplaceModeDao(),
            enterpriseDao = db.enterprisePortalDao()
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
        workplaceModeRepo = WorkplaceModeRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            workplaceModeDao = db.workplaceModeDao()
        )

        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        workplaceModeRepo.ensureBootstrapData()

        superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        carelonAdmin = db.officeOsDao().findEmployeeByCode("CAR-ADMIN")!!
        carelonStaff = db.officeOsDao().findEmployeeByCode("KV-1001")!!
        companyBStaff = db.officeOsDao().findEmployeeByCode("ABC-2001")!!

        // Provision Company B Admin via Super Admin
        companyBAdmin = enterpriseRepo.createCompanyAdminAccount(
            superAdmin = superAdmin,
            companyId = "comp-abc-facility",
            loginId = "ABC-ADMIN-1",
            displayName = "ABC Facility Admin",
            initialPassword = "Admin@KV2026",
            permissionsCsv = AdminPermission.ALL
        ).getOrThrow()

        carelonSupervisor = enterpriseRepo.createEmployeeWithInitialMobilePassword(
            actor = superAdmin,
            employeeCode = "CAR-SUP-1",
            fullName = "Carelon Floor Supervisor",
            designation = "Floor Supervisor",
            department = "Housekeeping Operations",
            companyName = "Carelon",
            buildingName = "Tower A (HQ)",
            floorName = "1st Floor",
            mobileNumber = "9876543210",
            role = UserRole.SUPERVISOR,
            reportingSupervisor = "CAR-ADMIN",
            dateOfJoining = "2026-01-10"
        ).getOrThrow()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun hierarchyTiers_andMultiCompanyMatrix_strictlySeparated() = runBlocking {
        assertEquals(ControlTier.SUPER_ADMIN, RolePermissionGuard.resolveTier(superAdmin))
        assertEquals(ControlTier.COMPANY_ADMIN, RolePermissionGuard.resolveTier(carelonAdmin))
        assertEquals(ControlTier.COMPANY_ADMIN, RolePermissionGuard.resolveTier(companyBAdmin))
        assertEquals(ControlTier.SUPERVISOR, RolePermissionGuard.resolveTier(carelonSupervisor))
        assertEquals(ControlTier.STAFF, RolePermissionGuard.resolveTier(carelonStaff))

        // Super Admin can create companies; Carelon Admin & Company B Admin CANNOT
        assertTrue(
            enterpriseRepo.saveCompany(
                actor = superAdmin,
                existingId = null,
                code = "COMPC",
                name = "Company C Corp",
                address = "Tech Campus C",
                contactPhone = "+91 8000000001"
            ).isSuccess
        )
        assertTrue(
            enterpriseRepo.saveCompany(
                actor = carelonAdmin,
                existingId = null,
                code = "ROGUE",
                name = "Unauthorized Co",
                address = "",
                contactPhone = ""
            ).isFailure
        )

        val carelon = db.enterprisePortalDao().findCompanyById("comp-carelon")!!
        val companyB = db.enterprisePortalDao().findCompanyById("comp-abc-facility")!!

        // Carelon Admin can manage Carelon buildings, NOT Company B buildings
        assertTrue(
            enterpriseRepo.saveBuilding(carelonAdmin, null, carelon, "TWR-C", "Tower C", "South Wing").isSuccess
        )
        assertTrue(
            enterpriseRepo.saveBuilding(carelonAdmin, null, companyB, "HACK-B", "Rogue Block", "West").isFailure
        )
        // Company B Admin can manage Company B buildings, NOT Carelon buildings
        assertTrue(
            enterpriseRepo.saveBuilding(companyBAdmin, null, companyB, "ABC-2", "ABC Annex", "East").isSuccess
        )
        assertTrue(
            enterpriseRepo.saveBuilding(companyBAdmin, null, carelon, "HACK-C", "Rogue Tower", "North").isFailure
        )
        // Super Admin can manage both
        assertTrue(
            enterpriseRepo.saveBuilding(superAdmin, null, companyB, "ABC-HQ2", "ABC Tower 2", "Central").isSuccess
        )
    }

    @Test
    fun festivalThemeSync_carelonUpdateReachesCarelonRolesOnly_andNeverLeaksToCompanyB() = runBlocking {
        // Super Admin switches ONLY Carelon to Diwali Festival Theme
        val updatedCarelon = workplaceModeRepo.switchCompanyWorkplaceMode(
            admin = superAdmin,
            targetCompanyId = "comp-carelon",
            targetCompanyName = "Carelon",
            targetMode = WorkplaceMode.FESTIVAL,
            festivalEventTitle = "Carelon Diwali Celebration 2026",
            festivalThemeKey = "DIWALI"
        ).getOrThrow()

        assertEquals(WorkplaceMode.FESTIVAL, updatedCarelon.activeMode)
        assertEquals("DIWALI", updatedCarelon.festivalThemeKey)

        // Carelon Admin, Carelon Supervisor, and Carelon Staff all observe Carelon's Festival Theme
        val carelonAdminView = workplaceModeRepo.observeModeConfigForCompany(carelonAdmin.companyId).first()
        val carelonSupView = workplaceModeRepo.observeModeConfigForCompany(carelonSupervisor.companyId).first()
        val carelonStaffView = workplaceModeRepo.observeModeConfigForCompany(carelonStaff.companyId).first()

        assertTrue(carelonAdminView.isFestivalMode)
        assertTrue(carelonSupView.isFestivalMode)
        assertTrue(carelonStaffView.isFestivalMode)
        assertEquals("DIWALI", carelonStaffView.festivalThemeKey)
        assertEquals("Carelon Diwali Celebration 2026", carelonStaffView.festivalEventTitle)

        // Company B Admin & Company B Staff MUST NOT receive Carelon's Festival Theme
        val companyBAdminView = workplaceModeRepo.observeModeConfigForCompany(companyBAdmin.companyId).first()
        val companyBStaffView = workplaceModeRepo.observeModeConfigForCompany(companyBStaff.companyId).first()

        assertTrue(companyBAdminView.isDutyMode)
        assertTrue(companyBStaffView.isDutyMode)
        assertEquals("DEFAULT", companyBStaffView.festivalThemeKey)
        assertEquals("", companyBStaffView.festivalEventTitle)

        // Carelon Admin CANNOT modify Company B's Festival Theme
        val crossTenantThemeAttempt = workplaceModeRepo.switchCompanyWorkplaceMode(
            admin = carelonAdmin,
            targetCompanyId = "comp-abc-facility",
            targetCompanyName = "ABC Facility Services",
            targetMode = WorkplaceMode.FESTIVAL,
            festivalEventTitle = "Unauthorized Theme",
            festivalThemeKey = "HOLI"
        )
        assertTrue(crossTenantThemeAttempt.isFailure)
    }

    @Test
    fun siteScopedAdmin_andGranularPermissions_strictlyEnforced() = runBlocking {
        // Super Admin creates a Carelon Site Admin restricted to "Tower A (HQ)" with STAFF_MANAGE + REPORTS_VIEW only
        val siteAdmin = enterpriseRepo.createCompanyAdminAccount(
            superAdmin = superAdmin,
            companyId = "comp-carelon",
            loginId = "CAR-SITE-A",
            displayName = "Tower A Site Admin",
            initialPassword = "SiteAdmin@2026",
            permissionsCsv = "${AdminPermission.STAFF_MANAGE},${AdminPermission.REPORTS_VIEW}",
            assignedSiteName = "Tower A (HQ)"
        ).getOrThrow()

        assertEquals("Tower A (HQ)", siteAdmin.assignedSiteName)
        assertTrue(RolePermissionGuard.hasPermission(siteAdmin, AdminPermission.STAFF_MANAGE))
        assertFalse(RolePermissionGuard.hasPermission(siteAdmin, AdminPermission.FESTIVAL_THEME_MANAGE))

        // Allowed: create staff inside assigned site "Tower A (HQ)"
        assertTrue(
            enterpriseRepo.createEmployeeWithInitialMobilePassword(
                actor = siteAdmin,
                employeeCode = "CAR-TA-901",
                fullName = "Tower A Staff",
                designation = "Housekeeping Associate",
                department = "Housekeeping Operations",
                companyName = "Carelon",
                buildingName = "Tower A (HQ)",
                floorName = "2nd Floor",
                mobileNumber = "9876509001",
                role = UserRole.EMPLOYEE,
                reportingSupervisor = "CAR-SUP-1",
                dateOfJoining = "2026-02-01"
            ).isSuccess
        )

        // Blocked: create staff in another site ("Tower B (Annex)")
        assertTrue(
            enterpriseRepo.createEmployeeWithInitialMobilePassword(
                actor = siteAdmin,
                employeeCode = "CAR-TB-902",
                fullName = "Tower B Staff",
                designation = "Housekeeping Associate",
                department = "Housekeeping Operations",
                companyName = "Carelon",
                buildingName = "Tower B (Annex)",
                floorName = "1st Floor",
                mobileNumber = "9876509002",
                role = UserRole.EMPLOYEE,
                reportingSupervisor = "CAR-SUP-1",
                dateOfJoining = "2026-02-01"
            ).isFailure
        )

        // Blocked: switch Festival Theme without FESTIVAL_THEME_MANAGE permission
        assertTrue(
            workplaceModeRepo.switchCompanyWorkplaceMode(
                admin = siteAdmin,
                targetCompanyId = "comp-carelon",
                targetCompanyName = "Carelon",
                targetMode = WorkplaceMode.FESTIVAL,
                festivalEventTitle = "Blocked Attempt",
                festivalThemeKey = "HOLI"
            ).isFailure
        )

        // Super Admin can edit, suspend, and remove Company Admin, and cannot delete Super Admin
        val updatedSiteAdmin = enterpriseRepo.updateCompanyAdminAccount(
            superAdmin = superAdmin,
            adminId = siteAdmin.id,
            newLoginId = "CAR-SITE-A",
            newDisplayName = "Tower A Lead Admin",
            newCompanyId = "comp-carelon",
            isActive = false,
            permissionsCsv = AdminPermission.STAFF_MANAGE,
            assignedSiteName = "Tower A (HQ)"
        ).getOrThrow()
        assertFalse(updatedSiteAdmin.isActive)

        assertTrue(enterpriseRepo.deleteCompanyAdminAccount(superAdmin, superAdmin.id).isFailure)
        assertTrue(enterpriseRepo.deleteCompanyAdminAccount(superAdmin, siteAdmin.id).isSuccess)
        assertNull(db.officeOsDao().findEmployeeById(siteAdmin.id))
    }

    @Test
    fun antiPrivilegeEscalation_andStaffProtectedFields_strictlyEnforced() = runBlocking {
        // Company Admin cannot promote self/others to Super Admin or grant permissions beyond authority
        val escalationBlocked = runCatching {
            RolePermissionGuard.assertNoPrivilegeEscalation(
                actor = carelonAdmin,
                targetWillBeSuperAdmin = true
            )
        }.isFailure
        assertTrue(escalationBlocked)

        val limitedAdmin = carelonAdmin.copy(adminPermissionsCsv = AdminPermission.REPORTS_VIEW)
        val overGrantBlocked = runCatching {
            RolePermissionGuard.assertNoPrivilegeEscalation(
                actor = limitedAdmin,
                targetWillBeSuperAdmin = false,
                requestedPermissionsCsv = AdminPermission.STAFF_MANAGE
            )
        }.isFailure
        assertTrue(overGrantBlocked)

        // Company Admin cannot create another Admin account
        assertTrue(
            enterpriseRepo.createCompanyAdminAccount(
                superAdmin = carelonAdmin,
                companyId = "comp-carelon",
                loginId = "ROGUE-ADMIN",
                displayName = "Rogue",
                initialPassword = "Password@123"
            ).isFailure
        )

        // Staff self-profile: allowed for emergency contact/family on own ID; blocked for other staff or protected fields
        assertTrue(
            runCatching {
                RolePermissionGuard.assertStaffSelfUpdateAllowed(
                    actor = carelonStaff,
                    targetEmployeeId = carelonStaff.id,
                    attemptedProtectedFields = setOf("emergencyContactName", "emergencyContactPhone")
                )
            }.isSuccess
        )
        assertTrue(
            runCatching {
                RolePermissionGuard.assertStaffSelfUpdateAllowed(
                    actor = carelonStaff,
                    targetEmployeeId = companyBStaff.id,
                    attemptedProtectedFields = setOf("emergencyContactName")
                )
            }.isFailure
        )
        assertTrue(
            runCatching {
                RolePermissionGuard.assertStaffSelfUpdateAllowed(
                    actor = carelonStaff,
                    targetEmployeeId = carelonStaff.id,
                    attemptedProtectedFields = setOf("employeeCode", "designation", "companyName")
                )
            }.isFailure
        )
    }

    @Test
    fun existingCredentials_superAdminAndCarelonAdmin_preservedIntact() = runBlocking {
        vault.saveVerifiedCompany(
            companyId = "comp-carelon",
            companyCode = "CARELONDTSS",
            companyName = "Carelon",
            companyLogo = "",
            companyStatus = "ACTIVE"
        )
        val superLogin = officeRepo.authenticate("admin", "Admin@KV2026")
        assertTrue("Super Admin login must remain working", superLogin is AuthResult.Success)
        assertNotNull((superLogin as AuthResult.Success).employee)

        val carelonLogin = officeRepo.authenticate("CAR-ADMIN", "Admin@KV2026")
        assertTrue("Carelon Admin login must remain working", carelonLogin is AuthResult.Success)
    }
}
