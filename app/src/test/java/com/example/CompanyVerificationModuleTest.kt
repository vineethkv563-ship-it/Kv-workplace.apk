package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CompanyStatus
import com.example.data.local.OfficeOsDatabase
import com.example.data.local.SecureVault
import com.example.data.local.UserRole
import com.example.data.repository.AuthResult
import com.example.data.repository.CompanyRevalidationOutcome
import com.example.data.repository.CompanyVerificationBackendClient
import com.example.data.repository.CompanyVerificationRepository
import com.example.data.repository.CompanyVerifyOutcome
import com.example.data.repository.EnterprisePortalRepository
import com.example.data.local.MasterOptionType
import com.example.data.repository.NetworkConnectivityChecker
import com.example.data.repository.OfficeOsRepository
import com.example.data.repository.OrgLogoUrlValidator
import com.example.data.repository.OrgWizardDepartmentSpec
import com.example.data.repository.OrgWizardSettingsCodec
import com.example.data.repository.OrgWizardShiftSpec
import com.example.data.repository.RemoteCompanyVerifyResult
import com.example.device.ExcelReportExporter
import com.example.device.LocationEngine
import com.example.device.WorkProfileInspector
import kotlinx.coroutines.test.runTest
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

@RunWith(RobolectricTestRunner::class)
class CompanyVerificationModuleTest {

    private lateinit var context: Context
    private lateinit var db: OfficeOsDatabase
    private lateinit var vault: SecureVault
    private lateinit var officeRepo: OfficeOsRepository
    private lateinit var enterpriseRepo: EnterprisePortalRepository

    private var onlineState: Boolean = true
    private var simulatedBackendHandler: (String) -> RemoteCompanyVerifyResult = {
        RemoteCompanyVerifyResult.Unreachable("Local dev server offline")
    }

    private lateinit var companyRepo: CompanyVerificationRepository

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
        enterpriseRepo = EnterprisePortalRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            enterpriseDao = db.enterprisePortalDao(),
            masterOpsDao = db.masterOpsDao(),
            housekeepingDao = db.housekeepingDao(),
            workplaceModeDao = db.workplaceModeDao(),
            secureVault = vault
        )

        onlineState = true
        simulatedBackendHandler = { RemoteCompanyVerifyResult.Unreachable("Local dev loopback") }

        companyRepo = CompanyVerificationRepository(
            context = context,
            officeOsDao = db.officeOsDao(),
            enterpriseDao = db.enterprisePortalDao(),
            secureVault = vault,
            connectivityChecker = NetworkConnectivityChecker { onlineState },
            backendClient = object : CompanyVerificationBackendClient {
                override suspend fun verifyCompany(
                    serverBaseUrl: String,
                    companyCode: String,
                    deviceFingerprint: String
                ): RemoteCompanyVerifyResult = simulatedBackendHandler(companyCode)

                override suspend fun checkCompanyStatus(
                    serverBaseUrl: String,
                    companyCode: String
                ): RemoteCompanyVerifyResult = simulatedBackendHandler(companyCode)

                override suspend fun registerDevice(
                    serverBaseUrl: String,
                    companyCode: String,
                    deviceFingerprint: String,
                    deviceModel: String,
                    manufacturer: String,
                    androidVersion: String,
                    bearerToken: String?
                ): Boolean = true
            },
            allowLocalDevRegistryFallback = true
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun validActiveCompanyCode_verifiesOfficialNameAndBindsDeviceEncrypted() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        vault.clearVerifiedCompany()

        // Case-insensitive lookup for Carelondtss -> official Carelon
        val outcome = companyRepo.verifyCompanyCode("Carelondtss")
        assertTrue(outcome is CompanyVerifyOutcome.Verified)
        val verified = (outcome as CompanyVerifyOutcome.Verified).company
        assertEquals("CARELONDTSS", verified.companyCode)
        assertEquals("Carelon", verified.companyName)
        assertEquals(CompanyStatus.ACTIVE, verified.companyStatus)

        // Confirm & bind securely on device
        val bindResult = companyRepo.confirmAndBindVerifiedCompany(verified)
        assertTrue(bindResult.isSuccess)

        val prefs = vault.getSnapshot()
        assertTrue(prefs.hasVerifiedActiveCompany)
        assertEquals("CARELONDTSS", prefs.verifiedCompanyCode)
        assertEquals("Carelon", prefs.verifiedCompanyName)
        assertNotNull(prefs.deviceFingerprint)

        // Device association recorded in Room
        val device = db.enterprisePortalDao().findCompanyDevice(verified.companyId, prefs.deviceFingerprint!!)
        assertNotNull(device)
        assertEquals("ACTIVE", device?.status)
    }

    @Test
    fun incorrectCompanyCode_returnsInvalidCompanyCodeAndSavesNothing() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        vault.clearVerifiedCompany()

        val outcome = companyRepo.verifyCompanyCode("UNKNOWN999")
        assertTrue(outcome is CompanyVerifyOutcome.InvalidCode)
        assertEquals("Invalid Company Code", (outcome as CompanyVerifyOutcome.InvalidCode).message)
        assertFalse(vault.getSnapshot().hasVerifiedActiveCompany)
    }

    @Test
    fun inactiveCompany_returnsCompanyAccountInactiveAndBlocksRevalidation() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        vault.clearVerifiedCompany()

        val admin = db.officeOsDao().findEmployeeByCode("admin")!!
        val xyz = db.enterprisePortalDao().findCompanyByCode("XYZWORKSPACE")!!

        // Verify while active first
        val firstVerify = companyRepo.verifyCompanyCode("XYZWORKSPACE") as CompanyVerifyOutcome.Verified
        assertTrue(companyRepo.confirmAndBindVerifiedCompany(firstVerify.company).isSuccess)
        assertTrue(vault.getSnapshot().hasVerifiedActiveCompany)

        // Super Admin deactivates company
        val revokeRes = companyRepo.revokeCompanyOrDeviceAccess(admin, xyz, deviceId = null, reason = "Contract paused")
        assertTrue(revokeRes.isSuccess)

        // Fresh verification attempt must report "Company Account Inactive"
        val blockedVerify = companyRepo.verifyCompanyCode("XYZWORKSPACE")
        assertTrue(blockedVerify is CompanyVerifyOutcome.Inactive)
        assertEquals("Company Account Inactive", (blockedVerify as CompanyVerifyOutcome.Inactive).message)

        // Subsequent launch revalidation must detect inactive company and revoke stored binding
        val reval = companyRepo.revalidateStoredCompany()
        assertTrue(reval is CompanyRevalidationOutcome.InactiveOrRevoked)
        assertFalse(vault.getSnapshot().hasVerifiedActiveCompany)
        assertNull(vault.getSnapshot().verifiedCompanyCode)
    }

    @Test
    fun offlineConnection_rejectsUnverifiedCompanyCodeWithConnectionError() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        vault.clearVerifiedCompany()

        onlineState = false
        val outcome = companyRepo.verifyCompanyCode("CARELONDTSS")
        assertTrue(outcome is CompanyVerifyOutcome.ConnectionError)
        assertFalse(vault.getSnapshot().hasVerifiedActiveCompany)
    }

    @Test
    fun switchingCompany_blockedDuringActiveWorkSession_andAllowedWhenIdle() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        vault.clearVerifiedCompany()

        val verified = (companyRepo.verifyCompanyCode("CARELONDTSS") as CompanyVerifyOutcome.Verified).company
        companyRepo.confirmAndBindVerifiedCompany(verified)

        // Active shift in progress -> switching MUST be blocked
        val blockedSwitch = companyRepo.requestChangeCompany(hasActiveWorkSession = true)
        assertTrue(blockedSwitch.isFailure)
        assertTrue(vault.getSnapshot().hasVerifiedActiveCompany)

        // Idle (no active shift) -> switching succeeds & requires fresh verification
        val allowedSwitch = companyRepo.requestChangeCompany(hasActiveWorkSession = false)
        assertTrue(allowedSwitch.isSuccess)
        assertFalse(vault.getSnapshot().hasVerifiedActiveCompany)
        assertNull(vault.getSnapshot().verifiedCompanyCode)
    }

    @Test
    fun crossCompanyLoginIsolation_blocksStaffFromOtherCompanies() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        vault.clearVerifiedCompany()

        // Login without verified company is blocked
        val unverifiedAuth = officeRepo.authenticate("KV-1001", "KVWork@2026", UserRole.EMPLOYEE)
        assertTrue(unverifiedAuth is AuthResult.Error)

        // Verify Carelon (CARELONDTSS)
        val carelon = (companyRepo.verifyCompanyCode("CARELONDTSS") as CompanyVerifyOutcome.Verified).company
        companyRepo.confirmAndBindVerifiedCompany(carelon)

        // Carelon staff succeeds under Carelon
        val carelonStaffAuth = officeRepo.authenticate("KV-1001", "KVWork@2026", UserRole.EMPLOYEE)
        assertTrue(carelonStaffAuth is AuthResult.Success)

        // ABC Facility & XYZ Workspace staff MUST NOT access Carelon
        val crossTenantAuth = officeRepo.authenticate("ABC-2001", "KVWork@2026", UserRole.EMPLOYEE)
        assertTrue(crossTenantAuth is AuthResult.Error)
        assertTrue(officeRepo.authenticate("XYZ-3001", "KVWork@2026", UserRole.EMPLOYEE) is AuthResult.Error)

        // Switch to ABC Facility Services (ABCFACILITY)
        companyRepo.requestChangeCompany(hasActiveWorkSession = false)
        val abc = (companyRepo.verifyCompanyCode("ABCFACILITY") as CompanyVerifyOutcome.Verified).company
        assertEquals("ABC Facility Services", abc.companyName)
        companyRepo.confirmAndBindVerifiedCompany(abc)

        // ABC-2001 succeeds under ABC Facility Services, while Carelon KV-1001 is blocked
        assertTrue(officeRepo.authenticate("ABC-2001", "KVWork@2026", UserRole.EMPLOYEE) is AuthResult.Success)
        assertTrue(officeRepo.authenticate("KV-1001", "KVWork@2026", UserRole.EMPLOYEE) is AuthResult.Error)
    }

    @Test
    fun superAdminOnlyCompanyCodeControls_blockNormalCompanyAdmins() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()

        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val normalAdmin = db.officeOsDao().findEmployeeByCode("CAR-ADMIN")!!
        assertTrue(companyRepo.isSuperAdmin(superAdmin))
        assertFalse(companyRepo.isSuperAdmin(normalAdmin))

        // Normal company admin CANNOT create company or company code
        val deniedCreate = companyRepo.createCompanyAsSuperAdmin(
            actor = normalAdmin,
            companyName = "Rogue Corp",
            companyCodeInput = "ROGUE123",
            address = "Test",
            contactPhone = "9999999999"
        )
        assertTrue(deniedCreate.isFailure)
        assertTrue(deniedCreate.exceptionOrNull() is SecurityException)

        // Super Admin CAN create a new company with unique code and duplicate code is rejected
        val created = companyRepo.createCompanyAsSuperAdmin(
            actor = superAdmin,
            companyName = "Apex Global Services",
            companyCodeInput = "APEXGLOBAL",
            address = "Tech Park Tower 2",
            contactPhone = "+91 9820011223"
        )
        assertTrue(created.isSuccess)
        assertEquals("APEXGLOBAL", created.getOrThrow().companyCode)

        val duplicateAttempt = companyRepo.createCompanyAsSuperAdmin(
            actor = superAdmin,
            companyName = "Apex Duplicate",
            companyCodeInput = "APEXGLOBAL",
            address = "Other",
            contactPhone = "111"
        )
        assertTrue(duplicateAttempt.isFailure)

        // Verify newly created company dynamically works immediately
        val verifiedNew = companyRepo.verifyCompanyCode("apexglobal")
        assertTrue(verifiedNew is CompanyVerifyOutcome.Verified)
        assertEquals("Apex Global Services", (verifiedNew as CompanyVerifyOutcome.Verified).company.companyName)
    }

    @Test
    fun adminOrgManagement_createAndToggleActiveStatus_enforcesSuperAdminOnly() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        vault.clearVerifiedCompany()

        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val normalAdmin = db.officeOsDao().findEmployeeByCode("CAR-ADMIN")!!

        // Non-Super-Admin is rejected for both creation and status toggle
        val deniedCreate = companyRepo.createOrganizationWithLogoAsSuperAdmin(
            actor = normalAdmin,
            companyName = "Unauthorized Org",
            companyCodeInput = "UNAUTH01",
            logoUri = null
        )
        assertTrue(deniedCreate.isFailure)
        assertTrue(deniedCreate.exceptionOrNull() is SecurityException)

        val carelon = db.enterprisePortalDao().findCompanyByCode("CARELONDTSS")!!
        val deniedToggle = companyRepo.toggleOrganizationActiveAsSuperAdmin(
            actor = normalAdmin,
            company = carelon,
            isActive = false
        )
        assertTrue(deniedToggle.isFailure)
        assertTrue(deniedToggle.exceptionOrNull() is SecurityException)

        // Super Admin creates a new organization via AdminOrgManagementPanel flow
        val createdRes = companyRepo.createOrganizationWithLogoAsSuperAdmin(
            actor = superAdmin,
            companyName = "Horizon Facilities",
            companyCodeInput = "HORIZON01",
            logoUri = null,
            address = "Tower B",
            contactPhone = "+91 9811122233"
        )
        assertTrue(createdRes.isSuccess)
        val created = createdRes.getOrThrow()
        assertEquals("HORIZON01", created.companyCode)
        assertEquals("Horizon Facilities", created.name)
        assertTrue(created.effectiveActive)

        // Bind a device to Horizon Facilities while active
        val verified = (companyRepo.verifyCompanyCode("HORIZON01") as CompanyVerifyOutcome.Verified).company
        assertTrue(companyRepo.confirmAndBindVerifiedCompany(verified).isSuccess)
        val fp = vault.getSnapshot().deviceFingerprint!!
        assertEquals("ACTIVE", db.enterprisePortalDao().findCompanyDevice(created.id, fp)?.status)

        // Super Admin toggles active status OFF -> company becomes INACTIVE and bound devices are suspended
        val deactivated = companyRepo.toggleOrganizationActiveAsSuperAdmin(
            actor = superAdmin,
            company = created,
            isActive = false
        ).getOrThrow()
        assertFalse(deactivated.effectiveActive)
        assertEquals(CompanyStatus.INACTIVE, deactivated.companyStatus)
        assertEquals("SUSPENDED", db.enterprisePortalDao().findCompanyDevice(created.id, fp)?.status)
        assertTrue(companyRepo.verifyCompanyCode("HORIZON01") is CompanyVerifyOutcome.Inactive)

        // Super Admin toggles active status back ON -> company becomes ACTIVE again and suspended devices restore
        val reactivated = companyRepo.toggleOrganizationActiveAsSuperAdmin(
            actor = superAdmin,
            company = deactivated,
            isActive = true
        ).getOrThrow()
        assertTrue(reactivated.effectiveActive)
        assertEquals(CompanyStatus.ACTIVE, reactivated.companyStatus)
        assertEquals("ACTIVE", db.enterprisePortalDao().findCompanyDevice(created.id, fp)?.status)
        assertTrue(companyRepo.verifyCompanyCode("HORIZON01") is CompanyVerifyOutcome.Verified)
    }

    @Test
    fun adminOrgSetupWizard_createsCompanyWithDefaultShiftsAndDepartments() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()

        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val normalAdmin = db.officeOsDao().findEmployeeByCode("CAR-ADMIN")!!

        val shifts = listOf(
            OrgWizardShiftSpec("W1", "Early Operations", "05:30", "13:30"),
            OrgWizardShiftSpec("W2", "Late Operations", "13:30", "21:30")
        )
        val departments = listOf(
            OrgWizardDepartmentSpec("Biomedical Housekeeping", "Clinical Ops", "Sterile ward support", "W1"),
            OrgWizardDepartmentSpec("MEP Engineering", "Technical Services", "HVAC & power", "W2")
        )

        // Normal admin is blocked
        val denied = companyRepo.createOrganizationWithWizardAsSuperAdmin(
            actor = normalAdmin,
            companyName = "Blocked Corp",
            companyCodeInput = "BLOCKED01",
            defaultShifts = shifts,
            departments = departments
        )
        assertTrue(denied.isFailure)
        assertTrue(denied.exceptionOrNull() is SecurityException)

        // Invalid 24h shift time is rejected
        val badShift = companyRepo.createOrganizationWithWizardAsSuperAdmin(
            actor = superAdmin,
            companyName = "Bad Shift Org",
            companyCodeInput = "BADSHIFT01",
            defaultShifts = listOf(OrgWizardShiftSpec("X1", "Invalid", "25:99", "09:00")),
            departments = departments
        )
        assertTrue(badShift.isFailure)

        // Super Admin completes wizard -> company, settingsJson, shift_configs, and master_options persisted
        val created = companyRepo.createOrganizationWithWizardAsSuperAdmin(
            actor = superAdmin,
            companyName = "MedCore Facilities",
            companyCodeInput = "MEDCORE01",
            address = "Health Park Tower A",
            contactPhone = "+91 9844012345",
            geofenceRequired = false,
            defaultShifts = shifts,
            departments = departments
        ).getOrThrow()

        assertEquals("MEDCORE01", created.companyCode)
        assertFalse(created.geofenceRequired)

        val decoded = OrgWizardSettingsCodec.decode(created.settingsJson)
        assertEquals(2, decoded.defaultShifts.size)
        assertEquals("W1", decoded.defaultShifts.first().code)
        assertEquals(2, decoded.departments.size)
        assertEquals("Biomedical Housekeeping", decoded.departments.first().name)
        assertEquals("Clinical Ops", decoded.departments.first().parentGroup)

        // New shift definitions & department master options persisted to Room
        val allShiftCodes = db.enterprisePortalDao().getShiftConfigsSnapshot().map { it.code }.toSet()
        assertTrue("W1" in allShiftCodes)
        assertTrue("W2" in allShiftCodes)

        val allDeptNames = db.enterprisePortalDao().getMasterOptionsSnapshot()
            .filter { it.optionType == MasterOptionType.DEPARTMENT }
            .map { it.value }
            .toSet()
        assertTrue("Biomedical Housekeeping" in allDeptNames)
        assertTrue("MEP Engineering" in allDeptNames)
    }

    @Test
    fun companyLogoUrlValidation_andSuperAdminLogoUrlPersistence() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()

        // Valid public HTTPS URL passes
        assertEquals(
            "https://cdn.example.com/brands/carelon-logo.png",
            OrgLogoUrlValidator.validatePublicHttpsUrlOrNull("  https://cdn.example.com/brands/carelon-logo.png  ")
        )

        // Unsafe schemes, loopback, and private network hosts are rejected
        assertNull(OrgLogoUrlValidator.validatePublicHttpsUrlOrNull("http://cdn.example.com/logo.png"))
        assertNull(OrgLogoUrlValidator.validatePublicHttpsUrlOrNull("javascript:alert(1)"))
        assertNull(OrgLogoUrlValidator.validatePublicHttpsUrlOrNull("https://localhost/logo.png"))
        assertNull(OrgLogoUrlValidator.validatePublicHttpsUrlOrNull("https://127.0.0.1/logo.png"))
        assertNull(OrgLogoUrlValidator.validatePublicHttpsUrlOrNull("https://192.168.1.25/logo.png"))
        assertNull(OrgLogoUrlValidator.validatePublicHttpsUrlOrNull("https://10.0.0.12/logo.png"))
        assertNull(OrgLogoUrlValidator.validatePublicHttpsUrlOrNull("https://172.16.0.4/logo.png"))

        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val normalAdmin = db.officeOsDao().findEmployeeByCode("CAR-ADMIN")!!

        // Wizard rejects invalid logo URL
        val badWizard = companyRepo.createOrganizationWithWizardAsSuperAdmin(
            actor = superAdmin,
            companyName = "Bad Logo Org",
            companyCodeInput = "BADLOGO01",
            logoUrl = "http://192.168.1.5/logo.png",
            defaultShifts = listOf(OrgWizardShiftSpec("A", "Morning", "06:00", "14:00")),
            departments = listOf(OrgWizardDepartmentSpec("Operations", "Core", "", "A"))
        )
        assertTrue(badWizard.isFailure)

        // Wizard persists valid public HTTPS logo URL
        val validUrl = "https://cdn.example.com/orgs/vertex-logo.png"
        val created = companyRepo.createOrganizationWithWizardAsSuperAdmin(
            actor = superAdmin,
            companyName = "Vertex Workspace",
            companyCodeInput = "VERTEX01",
            logoUrl = validUrl,
            defaultShifts = listOf(OrgWizardShiftSpec("A", "Morning", "06:00", "14:00")),
            departments = listOf(OrgWizardDepartmentSpec("Operations", "Core", "", "A"))
        ).getOrThrow()
        assertEquals(validUrl, created.logoPath)

        // Normal admin cannot update organization logo URL
        val deniedUpdate = companyRepo.saveCompanyLogoFromUrl(
            actor = normalAdmin,
            company = created,
            rawLogoUrl = "https://cdn.example.com/orgs/hijack.png"
        )
        assertTrue(deniedUpdate.isFailure)
        assertTrue(deniedUpdate.exceptionOrNull() is SecurityException)

        // Super Admin can update to a new public HTTPS logo URL and also clear it
        val nextUrl = "https://cdn.example.com/orgs/vertex-v2.webp"
        val savedNextUrl = companyRepo.saveCompanyLogoFromUrl(
            actor = superAdmin,
            company = created,
            rawLogoUrl = nextUrl
        ).getOrThrow()
        assertEquals(nextUrl, savedNextUrl)
        val reloadedAfterUpdate = db.enterprisePortalDao().findCompanyByCode("VERTEX01")!!
        assertEquals(nextUrl, reloadedAfterUpdate.logoPath)

        val clearedUrl = companyRepo.saveCompanyLogoFromUrl(
            actor = superAdmin,
            company = reloadedAfterUpdate,
            rawLogoUrl = ""
        ).getOrThrow()
        assertEquals("", clearedUrl)
        assertEquals("", db.enterprisePortalDao().findCompanyByCode("VERTEX01")!!.logoPath)
    }

    @Test
    fun superAdminCanEditCompanyCode_syncsDevicesAndVault_andBlocksDuplicatesOrNonSuperAdmin() = runTest {
        officeRepo.ensureBootstrapData()
        enterpriseRepo.ensureEnterpriseBootstrapData()
        vault.clearVerifiedCompany()

        val superAdmin = db.officeOsDao().findEmployeeByCode("admin")!!
        val normalAdmin = db.officeOsDao().findEmployeeByCode("CAR-ADMIN")!!
        val carelon = db.enterprisePortalDao().findCompanyByCode("CARELONDTSS")!!

        // Verify & bind Carelon on this device so we can confirm vault & device rows stay in sync
        val verified = (companyRepo.verifyCompanyCode("CARELONDTSS") as CompanyVerifyOutcome.Verified).company
        assertTrue(companyRepo.confirmAndBindVerifiedCompany(verified).isSuccess)
        assertEquals("CARELONDTSS", vault.getSnapshot().verifiedCompanyCode)

        // Normal Company Admin is strictly denied from editing company code
        val deniedEdit = companyRepo.updateCompanyAsSuperAdmin(
            actor = normalAdmin,
            company = carelon,
            updatedName = carelon.name,
            updatedAddress = carelon.address,
            updatedPhone = carelon.contactPhone,
            updatedLogoPath = carelon.logoPath,
            isActive = true,
            geofenceRequired = carelon.geofenceRequired,
            allowCompanySwitchWhenIdle = carelon.allowCompanySwitchWhenIdle,
            maxDevices = carelon.maxDevices,
            updatedCompanyCode = "CARELONNEW"
        )
        assertTrue(deniedEdit.isFailure)
        assertTrue(deniedEdit.exceptionOrNull() is SecurityException)

        // Short (< 3 chars) company code is rejected
        val shortCodeEdit = companyRepo.updateCompanyAsSuperAdmin(
            actor = superAdmin,
            company = carelon,
            updatedName = carelon.name,
            updatedAddress = carelon.address,
            updatedPhone = carelon.contactPhone,
            updatedLogoPath = carelon.logoPath,
            isActive = true,
            geofenceRequired = carelon.geofenceRequired,
            allowCompanySwitchWhenIdle = carelon.allowCompanySwitchWhenIdle,
            maxDevices = carelon.maxDevices,
            updatedCompanyCode = "AB"
        )
        assertTrue(shortCodeEdit.isFailure)

        // Duplicate code belonging to another company (ABCFACILITY) is rejected
        val duplicateEdit = companyRepo.updateCompanyAsSuperAdmin(
            actor = superAdmin,
            company = carelon,
            updatedName = carelon.name,
            updatedAddress = carelon.address,
            updatedPhone = carelon.contactPhone,
            updatedLogoPath = carelon.logoPath,
            isActive = true,
            geofenceRequired = carelon.geofenceRequired,
            allowCompanySwitchWhenIdle = carelon.allowCompanySwitchWhenIdle,
            maxDevices = carelon.maxDevices,
            updatedCompanyCode = "ABCFACILITY"
        )
        assertTrue(duplicateEdit.isFailure)

        // Super Admin successfully changes Carelon's company code (normalized uppercase, trimmed)
        val updated = companyRepo.updateCompanyAsSuperAdmin(
            actor = superAdmin,
            company = carelon,
            updatedName = "Carelon Global",
            updatedAddress = carelon.address,
            updatedPhone = carelon.contactPhone,
            updatedLogoPath = carelon.logoPath,
            isActive = true,
            geofenceRequired = carelon.geofenceRequired,
            allowCompanySwitchWhenIdle = carelon.allowCompanySwitchWhenIdle,
            maxDevices = carelon.maxDevices,
            updatedCompanyCode = "  carelon-2026 "
        ).getOrThrow()

        assertEquals("CARELON-2026", updated.companyCode)
        assertEquals("Carelon Global", updated.name)

        // Old code no longer resolves; new code resolves cleanly
        assertNull(db.enterprisePortalDao().findCompanyByCode("CARELONDTSS"))
        assertEquals(carelon.id, db.enterprisePortalDao().findCompanyByCode("CARELON-2026")?.id)

        // Device associations and encrypted SecureVault reflect the new code immediately
        val prefsAfter = vault.getSnapshot()
        assertEquals("CARELON-2026", prefsAfter.verifiedCompanyCode)
        assertEquals("Carelon Global", prefsAfter.verifiedCompanyName)
        val devices = db.enterprisePortalDao().getDevicesForCompany(carelon.id)
        assertTrue(devices.isNotEmpty())
        assertTrue(devices.all { it.companyCode == "CARELON-2026" && it.companyName == "Carelon Global" })
    }
}
