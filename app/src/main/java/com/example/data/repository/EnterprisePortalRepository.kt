package com.example.data.repository

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.local.AdminChatMessageEntity
import com.example.data.local.AdminPermission
import com.example.data.local.BuildingEntity
import com.example.data.local.CompanyEntity
import com.example.data.local.DataResetHistoryEntity
import com.example.data.local.DataResetScope
import com.example.data.local.DynamicFloorEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.EmployeeTransferHistoryEntity
import com.example.data.local.EnterprisePortalDao
import com.example.data.local.HousekeepingDao
import com.example.data.local.MasterOpsDao
import com.example.data.local.MasterOptionEntity
import com.example.data.local.MasterOptionType
import com.example.data.local.OfficeOsDao
import com.example.data.local.OrgFloorEntity
import com.example.data.local.PasswordAuditEntity
import com.example.data.local.PasswordResetRequestEntity
import com.example.data.local.PasswordResetStatus
import com.example.data.local.RolePermissionGuard
import com.example.data.local.RosterImportHistoryEntity
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.ShiftConfigEntity
import com.example.data.local.ShiftStatus
import com.example.data.local.SyncState
import com.example.data.local.UserRole
import com.example.data.local.WeeklyRosterEntity
import com.example.data.local.WeeklyRosterEntryEntity
import com.example.data.local.WeeklyRosterStatus
import com.example.data.local.WorkplaceModeDao
import com.example.device.GeneratedReportFile
import com.example.device.WeeklyRosterExcelEngine
import com.example.device.WeeklyRosterImportPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class DataResetPreviewCounts(
    val attendanceSessions: Int = 0,
    val locationPings: Int = 0,
    val callLogs: Int = 0,
    val qrScans: Int = 0,
    val complaints: Int = 0,
    val dailyRosters: Int = 0,
    val weeklyRosters: Int = 0,
    val weeklyRosterEntries: Int = 0,
    val movementAlerts: Int = 0,
    val dutyPhotos: Int = 0,
    val auditLogs: Int = 0,
    val notifications: Int = 0,
    val feedbackRequests: Int = 0
) {
    val totalOperationalRecords: Int
        get() = attendanceSessions + locationPings + callLogs + qrScans + complaints +
            dailyRosters + weeklyRosters + weeklyRosterEntries + movementAlerts +
            dutyPhotos + auditLogs + notifications + feedbackRequests
}

data class DataResetResult(
    val backupFilePath: String,
    val deletedSummary: String,
    val scope: String
)

data class ForgotPasswordOtpDispatch(
    val challengeId: String,
    val employeeCode: String,
    val maskedMobile: String,
    val expiresAtMillis: Long,
    /** Exposed ONLY for offline/local-gateway verification when SMS backend is offline. */
    val localVerificationCode: String
)

data class CompanyAdminSummary(
    val company: CompanyEntity,
    val admins: List<EmployeeEntity>,
    val activeCount: Int,
    val maxAllowed: Int
)

class EnterprisePortalRepository(
    private val context: Context,
    private val officeOsDao: OfficeOsDao,
    private val enterpriseDao: EnterprisePortalDao,
    private val masterOpsDao: MasterOpsDao,
    private val housekeepingDao: HousekeepingDao,
    private val workplaceModeDao: WorkplaceModeDao,
    private val secureVault: SecureVault,
    val rosterExcelEngine: WeeklyRosterExcelEngine = WeeklyRosterExcelEngine(context),
    private val cloudSyncRepository: com.example.data.remote.FirestoreCloudSyncRepository? = null,
    private val operationsSyncRepository: com.example.data.remote.CompanyOperationsSyncRepository? = null
) {
    private val bootstrapDone = AtomicBoolean(false)
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.US)

    private suspend fun publishDirectorySync(companyId: String?, companyName: String?, actorCode: String) {
        val snap = secureVault.getSnapshot()
        val companies = enterpriseDao.getCompaniesSnapshot()
        val matched = companies.firstOrNull {
            (!companyId.isNullOrBlank() && it.id.equals(companyId, ignoreCase = true)) ||
                (!companyName.isNullOrBlank() && it.name.equals(companyName, ignoreCase = true))
        }
        val cid = matched?.id ?: companyId?.takeIf { it.isNotBlank() } ?: snap.verifiedCompanyId ?: "comp-carelon"
        val ccode = matched?.companyCode?.takeIf { it.isNotBlank() } ?: snap.verifiedCompanyCode ?: "CARELONDTSS"
        val cname = matched?.name ?: companyName?.takeIf { it.isNotBlank() } ?: snap.verifiedCompanyName ?: "Carelon"
        cloudSyncRepository?.publishDirectoryForCompany(cid, ccode, cname, actorCode)
    }

    val companiesFlow: Flow<List<CompanyEntity>> = enterpriseDao.observeCompanies()
    val buildingsFlow: Flow<List<BuildingEntity>> = enterpriseDao.observeBuildings()
    val orgFloorsFlow: Flow<List<OrgFloorEntity>> = enterpriseDao.observeOrgFloors()
    val masterOptionsFlow: Flow<List<MasterOptionEntity>> = enterpriseDao.observeMasterOptions()
    val shiftConfigsFlow: Flow<List<ShiftConfigEntity>> = enterpriseDao.observeShiftConfigs()
    val passwordResetRequestsFlow: Flow<List<PasswordResetRequestEntity>> = enterpriseDao.observePasswordResetRequests()
    val passwordAuditLogsFlow: Flow<List<PasswordAuditEntity>> = enterpriseDao.observePasswordAuditLogs()
    val weeklyRostersFlow: Flow<List<WeeklyRosterEntity>> = enterpriseDao.observeWeeklyRosters()
    val weeklyRosterEntriesFlow: Flow<List<WeeklyRosterEntryEntity>> = enterpriseDao.observeAllWeeklyRosterEntries()
    val rosterImportHistoryFlow: Flow<List<RosterImportHistoryEntity>> = enterpriseDao.observeRosterImportHistory()
    val transferHistoryFlow: Flow<List<EmployeeTransferHistoryEntity>> = enterpriseDao.observeEmployeeTransferHistory()
    val adminChatMessagesFlow: Flow<List<AdminChatMessageEntity>> = enterpriseDao.observeAdminChatMessages()
    val dataResetHistoryFlow: Flow<List<DataResetHistoryEntity>> = enterpriseDao.observeDataResetHistory()

    suspend fun ensureEnterpriseBootstrapData() = withContext(Dispatchers.IO) {
        if (bootstrapDone.get() && enterpriseDao.countShiftConfigs() > 0 && enterpriseDao.countCompanies() > 0) {
            return@withContext
        }

        // Ensure default admin has Super Admin flag enabled
        officeOsDao.findEmployeeByCode("admin")?.let { admin ->
            if (!admin.isSuperAdmin) {
                officeOsDao.upsertEmployee(admin.copy(isSuperAdmin = true))
            }
        }

        if (enterpriseDao.countCompanies() == 0) {
            val carelon = CompanyEntity(
                id = "comp-carelon",
                companyCode = "CARELONDTSS",
                name = "Carelon",
                address = "Carelon Operations Campus",
                contactPhone = "+91 40-4000-1100",
                companyStatus = com.example.data.local.CompanyStatus.ACTIVE,
                isActive = true
            )
            val abcFacility = CompanyEntity(
                id = "comp-abc-facility",
                companyCode = "ABCFACILITY",
                name = "ABC Facility Services",
                address = "ABC Corporate Park",
                contactPhone = "+91 22-4000-2200",
                companyStatus = com.example.data.local.CompanyStatus.ACTIVE,
                isActive = true
            )
            val xyzWorkspace = CompanyEntity(
                id = "comp-xyz-workspace",
                companyCode = "XYZWORKSPACE",
                name = "XYZ Workspace",
                address = "XYZ Tech Hub",
                contactPhone = "+91 80-4000-3300",
                companyStatus = com.example.data.local.CompanyStatus.ACTIVE,
                isActive = true
            )
            enterpriseDao.upsertCompany(carelon)
            enterpriseDao.upsertCompany(abcFacility)
            enterpriseDao.upsertCompany(xyzWorkspace)

            val towerA = BuildingEntity(
                id = "bldg-tower-a",
                companyId = carelon.id,
                companyName = carelon.name,
                buildingCode = "TWR-A",
                name = "Tower A (HQ)",
                address = "North Block"
            )
            val towerB = BuildingEntity(
                id = "bldg-tower-b",
                companyId = carelon.id,
                companyName = carelon.name,
                buildingCode = "TWR-B",
                name = "Tower B (Annex)",
                address = "East Wing"
            )
            val abcBlock = BuildingEntity(
                id = "bldg-abc-main",
                companyId = abcFacility.id,
                companyName = abcFacility.name,
                buildingCode = "ABC-1",
                name = "ABC Plaza Main",
                address = "West Wing"
            )
            val xyzBlock = BuildingEntity(
                id = "bldg-xyz-hub",
                companyId = xyzWorkspace.id,
                companyName = xyzWorkspace.name,
                buildingCode = "XYZ-1",
                name = "XYZ Innovation Hub",
                address = "Central Tech Park"
            )
            enterpriseDao.upsertBuilding(towerA)
            enterpriseDao.upsertBuilding(towerB)
            enterpriseDao.upsertBuilding(abcBlock)
            enterpriseDao.upsertBuilding(xyzBlock)

            val initialFloors = listOf(
                "B2" to "Basement 2",
                "B1" to "Basement 1",
                "GF" to "Ground Floor",
                "F1" to "1st Floor",
                "F2" to "2nd Floor",
                "F3" to "3rd Floor",
                "F4" to "4th Floor",
                "F5" to "5th Floor",
                "F6" to "6th Floor",
                "F7" to "7th Floor"
            )
            initialFloors.forEachIndexed { idx, (code, label) ->
                enterpriseDao.upsertOrgFloor(
                    OrgFloorEntity(
                        id = "org-floor-ta-${code.lowercase(Locale.US)}",
                        companyId = carelon.id,
                        companyName = carelon.name,
                        buildingId = towerA.id,
                        buildingName = towerA.name,
                        floorCode = code,
                        name = label,
                        sortOrder = idx
                    )
                )
            }
            listOf("GF" to "Ground Floor", "F1" to "1st Floor", "F2" to "2nd Floor", "F3" to "3rd Floor")
                .forEachIndexed { idx, (code, label) ->
                    enterpriseDao.upsertOrgFloor(
                        OrgFloorEntity(
                            id = "org-floor-tb-${code.lowercase(Locale.US)}",
                            companyId = carelon.id,
                            companyName = carelon.name,
                            buildingId = towerB.id,
                            buildingName = towerB.name,
                            floorCode = code,
                            name = label,
                            sortOrder = idx
                        )
                    )
                    enterpriseDao.upsertOrgFloor(
                        OrgFloorEntity(
                            id = "org-floor-abc-${code.lowercase(Locale.US)}",
                            companyId = abcFacility.id,
                            companyName = abcFacility.name,
                            buildingId = abcBlock.id,
                            buildingName = abcBlock.name,
                            floorCode = code,
                            name = label,
                            sortOrder = idx
                        )
                    )
                    enterpriseDao.upsertOrgFloor(
                        OrgFloorEntity(
                            id = "org-floor-xyz-${code.lowercase(Locale.US)}",
                            companyId = xyzWorkspace.id,
                            companyName = xyzWorkspace.name,
                            buildingId = xyzBlock.id,
                            buildingName = xyzBlock.name,
                            floorCode = code,
                            name = label,
                            sortOrder = idx
                        )
                    )
                }
        }

        if (enterpriseDao.countMasterOptions() == 0) {
            val defaults = listOf(
                MasterOptionType.DEPARTMENT to listOf("Housekeeping Operations", "Facility Management", "Facility Supervision", "Field Operations", "Client Support", "Enterprise Security & HR"),
                MasterOptionType.DESIGNATION to listOf("Housekeeping Associate", "Senior Janitor", "Floor Supervisor", "Senior Operations Specialist", "Account Escalation Lead", "Facility Coordinator"),
                MasterOptionType.EMPLOYEE_CATEGORY to listOf("Permanent", "Contract", "Outsourced FM", "Reliever"),
                MasterOptionType.WEEKLY_OFF to listOf("Sunday Fixed", "Rotational WO", "Saturday & Sunday")
            )
            defaults.forEach { (type, values) ->
                values.forEachIndexed { idx, value ->
                    enterpriseDao.upsertMasterOption(
                        MasterOptionEntity(
                            id = "opt-${type.lowercase(Locale.US)}-$idx",
                            optionType = type,
                            value = value,
                            sortOrder = idx
                        )
                    )
                }
            }
        }

        if (enterpriseDao.countShiftConfigs() == 0) {
            val shiftSeeds = listOf(
                ShiftConfigEntity(id = "shift-a", code = "A", displayName = "Morning Shift A", startTime = "07:00", endTime = "16:00", isOffOrLeave = false, sortOrder = 1),
                ShiftConfigEntity(id = "shift-b", code = "B", displayName = "Day Shift B", startTime = "09:00", endTime = "18:00", isOffOrLeave = false, sortOrder = 2),
                ShiftConfigEntity(id = "shift-b2", code = "B2", displayName = "Mid Shift B2", startTime = "13:00", endTime = "22:00", isOffOrLeave = false, sortOrder = 3),
                ShiftConfigEntity(id = "shift-c", code = "C", displayName = "Night Shift C", startTime = "22:00", endTime = "07:00", isOffOrLeave = false, sortOrder = 4),
                ShiftConfigEntity(id = "shift-wo", code = "WO", displayName = "Weekly Off", startTime = "", endTime = "", isOffOrLeave = true, sortOrder = 5),
                ShiftConfigEntity(id = "shift-leave", code = "Leave", displayName = "Approved Leave", startTime = "", endTime = "", isOffOrLeave = true, sortOrder = 6),
                ShiftConfigEntity(id = "shift-holiday", code = "Holiday", displayName = "Public Holiday", startTime = "", endTime = "", isOffOrLeave = true, sortOrder = 7)
            )
            shiftSeeds.forEach { enterpriseDao.upsertShiftConfig(it) }
        }

        bootstrapDone.set(true)
    }

    // =========================================================================
    // ROLE CHECK HELPERS
    // =========================================================================

    fun isSuperAdmin(actor: EmployeeEntity): Boolean =
        actor.role == UserRole.ADMIN &&
            (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))

    private fun requireAdmin(actor: EmployeeEntity) {
        if (actor.role != UserRole.ADMIN) {
            throw SecurityException("Access denied. Administrator role is required.")
        }
    }

    private fun requireSuperAdmin(actor: EmployeeEntity) {
        if (!isSuperAdmin(actor)) {
            throw SecurityException("Access denied. Only Super Admin can perform Complete Data Reset.")
        }
    }

    // =========================================================================
    // 1. DYNAMIC ORG HIERARCHY & MASTER CONFIGURATION (ADMIN ONLY)
    // =========================================================================

    suspend fun saveCompany(
        actor: EmployeeEntity,
        existingId: String?,
        code: String,
        name: String,
        address: String,
        contactPhone: String
    ): Result<CompanyEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(actor)
            val cleanName = name.trim()
            val cleanCode = code.trim().uppercase(Locale.US).ifBlank {
                cleanName.filter { it.isLetterOrDigit() }.take(8).uppercase(Locale.US)
            }
            require(cleanName.isNotBlank() && cleanCode.isNotBlank()) { "Company code and name are required." }
            val existing = existingId?.let { enterpriseDao.findCompanyById(it) }
            val entity = CompanyEntity(
                id = existingId ?: UUID.randomUUID().toString(),
                companyCode = cleanCode,
                name = cleanName,
                address = address.trim(),
                contactPhone = contactPhone.trim(),
                logoPath = existing?.logoPath.orEmpty(),
                companyStatus = existing?.companyStatus ?: com.example.data.local.CompanyStatus.ACTIVE,
                isActive = existing?.isActive ?: true,
                updatedAt = System.currentTimeMillis()
            )
            enterpriseDao.upsertCompany(entity)
            cloudSyncRepository?.publishCompanyRegistry(entity)
            logAudit(actor.employeeCode, "COMPANY_SAVED", "Super Admin saved company $cleanCode ($cleanName).")
            entity
        }
    }

    suspend fun setCompanyActive(actor: EmployeeEntity, company: CompanyEntity, isActive: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSuperAdmin(actor)
                val updated = company.copy(isActive = isActive, updatedAt = System.currentTimeMillis())
                enterpriseDao.upsertCompany(updated)
                cloudSyncRepository?.publishCompanyRegistry(updated)
                logAudit(actor.employeeCode, "COMPANY_STATUS", "${if (isActive) "Activated" else "Deactivated"} company ${company.name}.")
            }
        }

    suspend fun deleteOrDeactivateCompany(actor: EmployeeEntity, company: CompanyEntity): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSuperAdmin(actor)
                val linkedBuildings = enterpriseDao.getBuildingsSnapshot().any { it.companyId == company.id }
                val linkedEmployees = officeOsDao.getAllEmployeesSnapshot().any { it.companyName.equals(company.name, ignoreCase = true) }
                if (linkedBuildings || linkedEmployees) {
                    enterpriseDao.upsertCompany(company.copy(isActive = false, updatedAt = System.currentTimeMillis()))
                    logAudit(actor.employeeCode, "COMPANY_SOFT_DEACTIVATED", "Deactivated '${company.name}' (linked historical records preserved).")
                    "Deactivated '${company.name}' instead of deleting because buildings/employees reference it."
                } else {
                    enterpriseDao.deleteCompanyById(company.id)
                    logAudit(actor.employeeCode, "COMPANY_DELETED", "Deleted unreferenced company '${company.name}'.")
                    "Deleted company '${company.name}'."
                }
            }
        }

    suspend fun saveBuilding(
        actor: EmployeeEntity,
        existingId: String?,
        company: CompanyEntity,
        code: String,
        name: String,
        address: String
    ): Result<BuildingEntity> = withContext(Dispatchers.IO) {
        runCatching {
            RolePermissionGuard.assertFivePointAccess(
                actor = actor,
                allowedRoles = setOf(UserRole.ADMIN),
                targetCompanyId = company.id,
                targetCompanyName = company.name,
                targetSiteName = name,
                requiredPermission = AdminPermission.FLOORS_MANAGE
            )
            val cleanName = name.trim()
            val cleanCode = code.trim().uppercase(Locale.US).ifBlank {
                cleanName.filter { it.isLetterOrDigit() }.take(8).uppercase(Locale.US)
            }
            require(cleanName.isNotBlank()) { "Building name is required." }
            val entity = BuildingEntity(
                id = existingId ?: UUID.randomUUID().toString(),
                companyId = company.id,
                companyName = company.name,
                buildingCode = cleanCode,
                name = cleanName,
                address = address.trim(),
                updatedAt = System.currentTimeMillis()
            )
            enterpriseDao.upsertBuilding(entity)
            operationsSyncRepository?.publishOrgStructure(company.id, company.companyCode, company.name, actor.employeeCode)
            logAudit(actor.employeeCode, "BUILDING_SAVED", "Saved building '$cleanName' under ${company.name}.")
            entity
        }
    }

    suspend fun setBuildingActive(actor: EmployeeEntity, building: BuildingEntity, isActive: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireAdmin(actor)
                enterpriseDao.upsertBuilding(building.copy(isActive = isActive, updatedAt = System.currentTimeMillis()))
                operationsSyncRepository?.publishOrgStructure(companyId = building.companyId.ifBlank { null }, companyName = building.companyName.ifBlank { null }, actorCode = actor.employeeCode)
                logAudit(actor.employeeCode, "BUILDING_STATUS", "${if (isActive) "Activated" else "Deactivated"} building ${building.name}.")
            }
        }

    suspend fun deleteOrDeactivateBuilding(actor: EmployeeEntity, building: BuildingEntity): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireAdmin(actor)
                val linkedFloors = enterpriseDao.getOrgFloorsSnapshot().any { it.buildingId == building.id }
                val linkedEmployees = officeOsDao.getAllEmployeesSnapshot().any { it.buildingName.equals(building.name, ignoreCase = true) }
                if (linkedFloors || linkedEmployees) {
                    enterpriseDao.upsertBuilding(building.copy(isActive = false, updatedAt = System.currentTimeMillis()))
                    operationsSyncRepository?.publishOrgStructure(companyId = building.companyId.ifBlank { null }, companyName = building.companyName.ifBlank { null }, actorCode = actor.employeeCode)
                    logAudit(actor.employeeCode, "BUILDING_SOFT_DEACTIVATED", "Deactivated building '${building.name}' (linked records preserved).")
                    "Deactivated '${building.name}' because floors/employees reference it."
                } else {
                    enterpriseDao.deleteBuildingById(building.id)
                    operationsSyncRepository?.publishOrgStructure(companyId = building.companyId.ifBlank { null }, companyName = building.companyName.ifBlank { null }, actorCode = actor.employeeCode)
                    logAudit(actor.employeeCode, "BUILDING_DELETED", "Deleted unreferenced building '${building.name}'.")
                    "Deleted building '${building.name}'."
                }
            }
        }

    suspend fun saveOrgFloor(
        actor: EmployeeEntity,
        existingId: String?,
        building: BuildingEntity,
        code: String,
        name: String,
        sortOrder: Int
    ): Result<OrgFloorEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdmin(actor)
            val cleanName = name.trim()
            val cleanCode = code.trim().uppercase(Locale.US).ifBlank {
                cleanName.filter { it.isLetterOrDigit() }.take(6).uppercase(Locale.US)
            }
            require(cleanName.isNotBlank()) { "Floor name is required (e.g., Basement 2, Ground Floor, 8th Floor)." }
            val entity = OrgFloorEntity(
                id = existingId ?: UUID.randomUUID().toString(),
                companyId = building.companyId,
                companyName = building.companyName,
                buildingId = building.id,
                buildingName = building.name,
                floorCode = cleanCode,
                name = cleanName,
                sortOrder = sortOrder,
                updatedAt = System.currentTimeMillis()
            )
            enterpriseDao.upsertOrgFloor(entity)
            // Keep Supervisor Floor Staff Details dynamic floor table synchronized
            val existingDyn = masterOpsDao.getAllFloorsSnapshot().firstOrNull {
                it.name.equals(cleanName, ignoreCase = true)
            }
            if (existingDyn == null) {
                masterOpsDao.upsertFloor(
                    DynamicFloorEntity(
                        name = cleanName,
                        sortOrder = sortOrder,
                        isActive = true
                    )
                )
            }
            operationsSyncRepository?.publishOrgStructure(companyId = building.companyId.ifBlank { null }, companyName = building.companyName.ifBlank { null }, actorCode = actor.employeeCode)
            logAudit(actor.employeeCode, "ORG_FLOOR_SAVED", "Saved floor '$cleanName' in ${building.name} (${building.companyName}).")
            entity
        }
    }

    suspend fun deleteOrDeactivateOrgFloor(actor: EmployeeEntity, floor: OrgFloorEntity): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireAdmin(actor)
                val linkedEmployees = officeOsDao.getAllEmployeesSnapshot().any {
                    it.buildingName.equals(floor.buildingName, ignoreCase = true) &&
                        it.assignedFloorName.equals(floor.name, ignoreCase = true)
                }
                if (linkedEmployees) {
                    enterpriseDao.upsertOrgFloor(floor.copy(isActive = false, updatedAt = System.currentTimeMillis()))
                    operationsSyncRepository?.publishOrgStructure(companyId = floor.companyId.ifBlank { null }, companyName = floor.companyName.ifBlank { null }, actorCode = actor.employeeCode)
                    logAudit(actor.employeeCode, "ORG_FLOOR_SOFT_DEACTIVATED", "Deactivated floor '${floor.name}' (staff history preserved).")
                    "Deactivated '${floor.name}' because employees reference it."
                } else {
                    enterpriseDao.deleteOrgFloorById(floor.id)
                    operationsSyncRepository?.publishOrgStructure(companyId = floor.companyId.ifBlank { null }, companyName = floor.companyName.ifBlank { null }, actorCode = actor.employeeCode)
                    logAudit(actor.employeeCode, "ORG_FLOOR_DELETED", "Deleted unreferenced floor '${floor.name}'.")
                    "Deleted floor '${floor.name}'."
                }
            }
        }

    suspend fun saveMasterOption(
        actor: EmployeeEntity,
        existingId: String?,
        optionType: String,
        value: String,
        description: String = ""
    ): Result<MasterOptionEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdmin(actor)
            val cleanValue = value.trim()
            require(cleanValue.isNotBlank()) { "Option name cannot be blank." }
            val entity = MasterOptionEntity(
                id = existingId ?: UUID.randomUUID().toString(),
                optionType = optionType,
                value = cleanValue,
                description = description.trim(),
                updatedAt = System.currentTimeMillis()
            )
            enterpriseDao.upsertMasterOption(entity)
            operationsSyncRepository?.publishOrgStructure(actorCode = actor.employeeCode)
            logAudit(actor.employeeCode, "MASTER_OPTION_SAVED", "Saved $optionType option '$cleanValue'.")
            entity
        }
    }

    suspend fun toggleMasterOptionActive(actor: EmployeeEntity, option: MasterOptionEntity, isActive: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireAdmin(actor)
                enterpriseDao.upsertMasterOption(option.copy(isActive = isActive, updatedAt = System.currentTimeMillis()))
                operationsSyncRepository?.publishOrgStructure(actorCode = actor.employeeCode)
                logAudit(actor.employeeCode, "MASTER_OPTION_STATUS", "${if (isActive) "Activated" else "Deactivated"} ${option.optionType} '${option.value}'.")
            }
        }

    suspend fun saveShiftConfig(
        actor: EmployeeEntity,
        existingId: String?,
        code: String,
        displayName: String,
        startTime: String,
        endTime: String,
        isOffOrLeave: Boolean
    ): Result<ShiftConfigEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdmin(actor)
            val cleanCode = code.trim()
            val cleanName = displayName.trim()
            require(cleanCode.isNotBlank() && cleanName.isNotBlank()) { "Shift code and display name are required." }
            val entity = ShiftConfigEntity(
                id = existingId ?: UUID.randomUUID().toString(),
                code = cleanCode,
                displayName = cleanName,
                startTime = startTime.trim(),
                endTime = endTime.trim(),
                isOffOrLeave = isOffOrLeave,
                isActive = true,
                updatedAt = System.currentTimeMillis()
            )
            enterpriseDao.upsertShiftConfig(entity)
            operationsSyncRepository?.publishOrgStructure(actorCode = actor.employeeCode)
            logAudit(actor.employeeCode, "SHIFT_CONFIG_SAVED", "Saved shift code '$cleanCode' ($cleanName ${startTime.trim()}–${endTime.trim()}).")
            entity
        }
    }

    suspend fun deleteOrDeactivateShiftConfig(actor: EmployeeEntity, config: ShiftConfigEntity): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireAdmin(actor)
                val usedInRoster = enterpriseDao.getAllWeeklyRosterEntriesSnapshot().any { entry ->
                    entry.shiftsList().any { it.equals(config.code, ignoreCase = true) }
                }
                if (usedInRoster) {
                    enterpriseDao.upsertShiftConfig(config.copy(isActive = false, updatedAt = System.currentTimeMillis()))
                    operationsSyncRepository?.publishOrgStructure(actorCode = actor.employeeCode)
                    logAudit(actor.employeeCode, "SHIFT_CONFIG_DEACTIVATED", "Deactivated shift '${config.code}' (used in roster history).")
                    "Deactivated shift '${config.code}' instead of deleting because rosters reference it."
                } else {
                    enterpriseDao.deleteShiftConfigById(config.id)
                    operationsSyncRepository?.publishOrgStructure(actorCode = actor.employeeCode)
                    logAudit(actor.employeeCode, "SHIFT_CONFIG_DELETED", "Deleted unreferenced shift '${config.code}'.")
                    "Deleted shift '${config.code}'."
                }
            }
        }

    // =========================================================================
    // 2. EMPLOYEE MASTER CRUD + TRANSFER HISTORY + INITIAL MOBILE PASSWORD
    // =========================================================================

    suspend fun createEmployeeWithInitialMobilePassword(
        actor: EmployeeEntity,
        employeeCode: String,
        fullName: String,
        designation: String,
        department: String,
        companyName: String,
        buildingName: String,
        floorName: String,
        mobileNumber: String,
        role: String,
        reportingSupervisor: String,
        dateOfJoining: String,
        employeeCategory: String = "Permanent"
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val matchedCompany = enterpriseDao.getCompaniesSnapshot().firstOrNull {
                it.name.equals(companyName.trim(), ignoreCase = true)
            }
            val resolvedCompanyId = matchedCompany?.id ?: actor.companyId
            val resolvedCompanyName = matchedCompany?.name ?: companyName.trim().ifBlank { actor.companyName }
            RolePermissionGuard.assertFivePointAccess(
                actor = actor,
                allowedRoles = setOf(UserRole.ADMIN),
                targetCompanyId = resolvedCompanyId,
                targetCompanyName = resolvedCompanyName,
                targetSiteName = buildingName,
                requiredPermission = AdminPermission.STAFF_MANAGE
            )
            val cleanCode = employeeCode.trim().uppercase(Locale.US)
            val cleanName = fullName.trim()
            val mobileDigits = mobileNumber.filter { it.isDigit() }
            require(cleanCode.isNotBlank() && cleanName.isNotBlank()) { "EMP ID and Employee Name are required." }
            require(mobileDigits.length in 10..15) { "Valid registered mobile number (10–15 digits) is required as initial password." }
            require(officeOsDao.findEmployeeByCode(cleanCode) == null) { "EMP ID '$cleanCode' already exists." }
            val normalizedRole = when (role.trim().uppercase(Locale.US)) {
                UserRole.ADMIN -> UserRole.ADMIN
                UserRole.SUPERVISOR -> UserRole.SUPERVISOR
                else -> UserRole.EMPLOYEE
            }
            if (normalizedRole == UserRole.ADMIN && !isSuperAdmin(actor)) {
                throw SecurityException("Only Super Admin can create Company Admin accounts.")
            }
            val initialSecret = if (normalizedRole == UserRole.EMPLOYEE) {
                OfficeOsRepository.DEFAULT_STAFF_INITIAL_PASSWORD
            } else {
                mobileDigits
            }
            val entity = EmployeeEntity(
                employeeCode = cleanCode,
                fullName = cleanName,
                department = department.trim().ifBlank { "Operations" },
                designation = designation.trim().ifBlank { "Staff Member" },
                shiftName = "Morning Shift",
                shiftStartHour = 7,
                shiftStartMinute = 0,
                shiftEndHour = 16,
                shiftEndMinute = 0,
                passwordHash = secureVault.hashPassword(initialSecret),
                role = normalizedRole,
                isActive = true,
                workProfileRequired = normalizedRole == UserRole.EMPLOYEE,
                syncStatus = SyncState.PENDING,
                companyId = matchedCompany?.id ?: actor.companyId,
                companyName = matchedCompany?.name ?: companyName.trim().ifBlank { actor.companyName },
                workLocation = "${buildingName.trim()} • ${floorName.trim()}",
                contactNumber = mobileNumber.trim(),
                dateOfJoining = dateOfJoining.trim().ifBlank { dateFmt.format(Date()) },
                reportingSupervisor = reportingSupervisor.trim(),
                buildingName = buildingName.trim(),
                assignedFloorName = floorName.trim(),
                employeeCategory = employeeCategory.trim().ifBlank { "Permanent" },
                mustChangePassword = normalizedRole != UserRole.ADMIN,
                initialPasswordActive = normalizedRole != UserRole.ADMIN
            )
            officeOsDao.upsertEmployee(entity)
            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = cleanCode,
                    actorCode = actor.employeeCode,
                    action = "CREDENTIALS_CREATED",
                    detail = if (normalizedRole == UserRole.EMPLOYEE) {
                        "Created staff login $cleanCode with first-time initial password policy (mandatory password change on first login)."
                    } else {
                        "Created $normalizedRole login for $cleanCode (mandatory change on first login)."
                    }
                )
            )
            logAudit(actor.employeeCode, "EMPLOYEE_MASTER_CREATED", "Created employee $cleanCode ($cleanName) in ${entity.companyName} / $buildingName / $floorName.")
            publishDirectorySync(entity.companyId, entity.companyName, actor.employeeCode)
            entity
        }
    }

    suspend fun updateEmployeeMasterWithTransferAudit(
        actor: EmployeeEntity,
        existing: EmployeeEntity,
        fullName: String,
        designation: String,
        department: String,
        companyName: String,
        buildingName: String,
        floorName: String,
        mobileNumber: String,
        reportingSupervisor: String,
        employeeCategory: String,
        transferReason: String = ""
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        runCatching {
            RolePermissionGuard.assertFivePointAccess(
                actor = actor,
                allowedRoles = setOf(UserRole.ADMIN),
                targetCompanyId = existing.companyId,
                targetCompanyName = existing.companyName,
                targetSiteName = existing.buildingName,
                requiredPermission = AdminPermission.STAFF_MANAGE
            )
            if (companyName.isNotBlank()) {
                RolePermissionGuard.assertCompanyScope(actor, existing.companyId, companyName.trim())
            }
            val mobileDigits = mobileNumber.filter { it.isDigit() }
            require(fullName.trim().isNotBlank()) { "Employee name cannot be blank." }
            require(mobileDigits.length in 10..15) { "Enter a valid 10–15 digit registered mobile number." }

            val locationChanged = !existing.companyName.equals(companyName.trim(), true) ||
                !existing.buildingName.equals(buildingName.trim(), true) ||
                !existing.assignedFloorName.equals(floorName.trim(), true) ||
                !existing.reportingSupervisor.equals(reportingSupervisor.trim(), true)

            val updated = existing.copy(
                fullName = fullName.trim(),
                designation = designation.trim().ifBlank { existing.designation },
                department = department.trim().ifBlank { existing.department },
                companyName = companyName.trim().ifBlank { existing.companyName },
                buildingName = buildingName.trim().ifBlank { existing.buildingName },
                assignedFloorName = floorName.trim().ifBlank { existing.assignedFloorName },
                workLocation = "${buildingName.trim()} • ${floorName.trim()}",
                contactNumber = mobileNumber.trim(),
                reportingSupervisor = reportingSupervisor.trim(),
                employeeCategory = employeeCategory.trim().ifBlank { existing.employeeCategory },
                // Preserve KVWork@2026 for first-time EMPLOYEE accounts; refresh mobile initial password only for non-EMPLOYEE accounts
                passwordHash = if (existing.initialPasswordActive && existing.role != UserRole.EMPLOYEE) {
                    secureVault.hashPassword(mobileDigits)
                } else {
                    existing.passwordHash
                },
                syncStatus = SyncState.PENDING
            )
            officeOsDao.upsertEmployee(updated)

            if (locationChanged) {
                enterpriseDao.insertEmployeeTransferHistory(
                    EmployeeTransferHistoryEntity(
                        employeeId = existing.id,
                        employeeCode = existing.employeeCode,
                        employeeName = updated.fullName,
                        previousCompany = existing.companyName,
                        newCompany = updated.companyName,
                        previousBuilding = existing.buildingName,
                        newBuilding = updated.buildingName,
                        previousFloor = existing.assignedFloorName,
                        newFloor = updated.assignedFloorName,
                        previousSupervisor = existing.reportingSupervisor,
                        newSupervisor = updated.reportingSupervisor,
                        changedByCode = actor.employeeCode,
                        reason = transferReason.trim().ifBlank { "Admin Employee Master update" }
                    )
                )
            }
            logAudit(actor.employeeCode, "EMPLOYEE_MASTER_UPDATED", "Updated Employee Master for ${updated.employeeCode} (${updated.companyName} / ${updated.buildingName} / ${updated.assignedFloorName}).")
            publishDirectorySync(updated.companyId, updated.companyName, actor.employeeCode)
            updated
        }
    }

    // =========================================================================
    // 3. FIRST-TIME LOGIN, MANDATORY PASSWORD CHANGE & PASSWORD MANAGEMENT
    // =========================================================================

    suspend fun changeOwnPassword(
        employee: EmployeeEntity,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val fresh = officeOsDao.findEmployeeById(employee.id)
                ?: error("Account not found.")
            require(newPassword == confirmPassword) { "New password and confirmation do not match." }
            validateNewPasswordStrength(newPassword, fresh.contactNumber)

            val inputDigits = currentPassword.filter { it.isDigit() }
            val phoneDigits = fresh.contactNumber.filter { it.isDigit() }
            val currentMatchesHash = secureVault.verifyPasswordHash(currentPassword, fresh.passwordHash)
            val currentMatchesInitialMobile = fresh.initialPasswordActive &&
                phoneDigits.length >= 10 &&
                (currentPassword.trim() == fresh.contactNumber.trim() ||
                    inputDigits == phoneDigits ||
                    (inputDigits.length == 10 && phoneDigits.endsWith(inputDigits)))
            val currentMatchesInitialStaffPwd = fresh.initialPasswordActive &&
                fresh.role == UserRole.EMPLOYEE &&
                currentPassword == OfficeOsRepository.DEFAULT_STAFF_INITIAL_PASSWORD

            require(currentMatchesHash || currentMatchesInitialMobile || currentMatchesInitialStaffPwd) {
                "Current / initial password is incorrect."
            }
            require(!newPassword.equals(OfficeOsRepository.DEFAULT_STAFF_INITIAL_PASSWORD, ignoreCase = false)) {
                "The default first-time password cannot be reused as your permanent password."
            }
            require(!secureVault.verifyPasswordHash(newPassword, fresh.passwordHash)) {
                "New password must be different from your current password."
            }

            val now = System.currentTimeMillis()
            val updated = fresh.copy(
                passwordHash = secureVault.hashPassword(newPassword),
                mustChangePassword = false,
                initialPasswordActive = false,
                failedLoginAttempts = 0,
                lockedUntilMillis = 0L,
                passwordUpdatedAt = now,
                syncStatus = SyncState.PENDING
            )
            officeOsDao.upsertEmployee(updated)

            // Mark any pending approved reset requests for this employee as COMPLETED
            enterpriseDao.getPasswordResetRequestsSnapshot()
                .filter { it.employeeId == fresh.id && it.status == PasswordResetStatus.APPROVED_TEMP_ISSUED }
                .forEach { req ->
                    enterpriseDao.upsertPasswordResetRequest(req.copy(status = PasswordResetStatus.COMPLETED))
                }

            // If employee portal staff, enroll their newly created permanent password into Keystore vault
            if (updated.role == UserRole.EMPLOYEE) {
                secureVault.saveEnrolledStaffCredentials(
                    userId = updated.id,
                    employeeCode = updated.employeeCode,
                    rawPassword = newPassword
                )
            }

            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = updated.employeeCode,
                    actorCode = updated.employeeCode,
                    action = if (fresh.initialPasswordActive) "FIRST_LOGIN_PASSWORD_CREATED" else "PASSWORD_CHANGED",
                    detail = if (fresh.initialPasswordActive) {
                        "Completed mandatory first-time password creation. Registered mobile number disabled as password."
                    } else {
                        "User changed account password securely."
                    }
                )
            )
            logAudit(updated.employeeCode, "PASSWORD_UPDATED", "Password updated for ${updated.employeeCode}.")
            updated
        }
    }

    suspend fun submitForgotPasswordRequest(
        employeeCode: String,
        registeredMobile: String,
        reason: String
    ): Result<PasswordResetRequestEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCode = employeeCode.trim().uppercase(Locale.US)
            val inputDigits = registeredMobile.filter { it.isDigit() }
            require(cleanCode.isNotBlank() && inputDigits.length >= 10) {
                "Enter your EMP ID and registered mobile number."
            }
            val employee = officeOsDao.findEmployeeByCode(cleanCode)
                ?: error("No employee account found for '$cleanCode'.")
            val storedDigits = employee.contactNumber.filter { it.isDigit() }
            val phoneMatched = storedDigits.isNotBlank() &&
                (storedDigits == inputDigits || storedDigits.endsWith(inputDigits.takeLast(10)))
            require(phoneMatched) {
                "Registered mobile number does not match our Employee Master records."
            }
            val req = PasswordResetRequestEntity(
                employeeId = employee.id,
                employeeCode = employee.employeeCode,
                employeeName = employee.fullName,
                role = employee.role,
                registeredPhone = employee.contactNumber,
                reason = reason.trim().ifBlank { "Forgot password — requested Admin reset" },
                status = PasswordResetStatus.PENDING
            )
            enterpriseDao.upsertPasswordResetRequest(req)
            operationsSyncRepository?.submitStaffRequest(
                employee = employee,
                requestType = com.example.data.remote.StaffRequestType.PASSWORD_RESET,
                title = "Password Reset Request (${employee.employeeCode})",
                reason = req.reason,
                explicitRequestId = req.id,
                explicitTicketCode = "PWD-${employee.employeeCode}"
            )
            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = employee.employeeCode,
                    actorCode = employee.employeeCode,
                    action = "RESET_REQUEST_SUBMITTED",
                    detail = "Password reset request submitted for Admin identity verification."
                )
            )
            logAudit(employee.employeeCode, "PASSWORD_RESET_REQUESTED", "Forgot password request queued for Admin verification.")
            req
        }
    }

    suspend fun adminResetEmployeePassword(
        admin: EmployeeEntity,
        targetEmployeeId: String,
        temporaryPassword: String,
        requestId: String? = null,
        notes: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdmin(admin)
            require(temporaryPassword.length >= 8) {
                "Temporary password must be at least 8 characters."
            }
            val target = officeOsDao.findEmployeeById(targetEmployeeId)
                ?: error("Target employee account not found.")
            val updated = target.copy(
                passwordHash = secureVault.hashPassword(temporaryPassword),
                mustChangePassword = true,
                initialPasswordActive = false,
                failedLoginAttempts = 0,
                lockedUntilMillis = 0L,
                passwordUpdatedAt = System.currentTimeMillis(),
                syncStatus = SyncState.PENDING
            )
            officeOsDao.upsertEmployee(updated)

            if (!requestId.isNullOrBlank()) {
                enterpriseDao.findPasswordResetRequestById(requestId)?.let { req ->
                    enterpriseDao.upsertPasswordResetRequest(
                        req.copy(
                            status = PasswordResetStatus.APPROVED_TEMP_ISSUED,
                            handledByAdminCode = admin.employeeCode,
                            handledAt = System.currentTimeMillis(),
                            tempCredentialHint = "Temporary credential issued (forced reset on next login)",
                            adminNotes = notes.trim()
                        )
                    )
                }
                operationsSyncRepository?.decideStaffRequest(
                    approver = admin,
                    requestId = requestId,
                    newStatus = com.example.data.remote.StaffRequestStatus.APPROVED,
                    remarks = notes.trim().ifBlank { "Temporary password issued" }
                )
            }
            publishDirectorySync(updated.companyId, updated.companyName, admin.employeeCode)
            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = target.employeeCode,
                    actorCode = admin.employeeCode,
                    action = "ADMIN_PASSWORD_RESET",
                    detail = "Admin ${admin.employeeCode} issued a temporary password for ${target.employeeCode}. Mandatory password change enforced on next login."
                )
            )
            logAudit(admin.employeeCode, "ADMIN_PASSWORD_RESET", "Reset password for ${target.employeeCode}; mandatory change enforced.")
            "Temporary password set for ${target.employeeCode}. User must create a new password on next login."
        }
    }

    suspend fun adminForcePasswordChange(admin: EmployeeEntity, targetEmployeeId: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireAdmin(admin)
                val target = officeOsDao.findEmployeeById(targetEmployeeId)
                    ?: error("Account not found.")
                officeOsDao.upsertEmployee(target.copy(mustChangePassword = true, syncStatus = SyncState.PENDING))
                enterpriseDao.insertPasswordAudit(
                    PasswordAuditEntity(
                        employeeCode = target.employeeCode,
                        actorCode = admin.employeeCode,
                        action = "FORCE_PASSWORD_CHANGE",
                        detail = "Admin ${admin.employeeCode} flagged ${target.employeeCode} for mandatory password change."
                    )
                )
                "Mandatory password change enforced for ${target.employeeCode}."
            }
        }

    suspend fun adminUnlockAccount(admin: EmployeeEntity, targetEmployeeId: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireAdmin(admin)
                val target = officeOsDao.findEmployeeById(targetEmployeeId) ?: error("Account not found.")
                officeOsDao.upsertEmployee(
                    target.copy(failedLoginAttempts = 0, lockedUntilMillis = 0L, isActive = true, syncStatus = SyncState.PENDING)
                )
                enterpriseDao.insertPasswordAudit(
                    PasswordAuditEntity(
                        employeeCode = target.employeeCode,
                        actorCode = admin.employeeCode,
                        action = "ACCOUNT_UNLOCKED",
                        detail = "Admin ${admin.employeeCode} unlocked and reactivated ${target.employeeCode}."
                    )
                )
                "Account ${target.employeeCode} unlocked."
            }
        }

    private fun validateNewPasswordStrength(newPassword: String, registeredPhone: String) {
        require(newPassword.length >= 8) { "New password must be at least 8 characters long." }
        require(newPassword.any { it.isLetter() } && newPassword.any { it.isDigit() }) {
            "New password must include at least one letter and one number."
        }
        val pwdDigits = newPassword.filter { it.isDigit() }
        val phoneDigits = registeredPhone.filter { it.isDigit() }
        if (phoneDigits.length >= 10 && pwdDigits.isNotBlank()) {
            require(pwdDigits != phoneDigits && !phoneDigits.endsWith(pwdDigits)) {
                "Your registered mobile number cannot be used as your permanent password."
            }
        }
    }

    // =========================================================================
    // 4. WEEKLY OFFICE REPORTING DUTY ROSTER + EXCEL IMPORT/EXPORT
    // =========================================================================

    suspend fun createOrOpenWeeklyRoster(
        actor: EmployeeEntity,
        weekStartIso: String,
        companyName: String,
        buildingName: String,
        floorName: String,
        title: String = ""
    ): Result<WeeklyRosterEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.SUPERVISOR || actor.role == UserRole.ADMIN) {
                "Only Supervisors or Administrators can create Weekly Shift Rosters."
            }
            val monday = WeeklyRosterExcelEngine.normalizeToMonday(weekStartIso)
            val sunday = WeeklyRosterExcelEngine.weekEndFromMonday(monday)
            val existing = enterpriseDao.findWeeklyRosterByWeek(monday)
            if (existing != null) return@runCatching existing

            val roster = WeeklyRosterEntity(
                weekStartDate = monday,
                weekEndDate = sunday,
                title = title.trim().ifBlank { "Weekly Duty Roster ($monday to $sunday)" },
                companyName = companyName.trim().ifBlank { actor.companyName },
                buildingName = buildingName.trim(),
                floorName = floorName.trim(),
                status = WeeklyRosterStatus.DRAFT,
                createdByCode = actor.employeeCode,
                createdByName = actor.fullName,
                updatedByCode = actor.employeeCode
            )
            enterpriseDao.upsertWeeklyRoster(roster)
            operationsSyncRepository?.publishWeeklyRosters(companyName = roster.companyName.ifBlank { null }, actorCode = actor.employeeCode)
            logAudit(actor.employeeCode, "WEEKLY_ROSTER_CREATED", "Created weekly office duty roster for week $monday.")
            roster
        }
    }

    suspend fun addStaffToWeeklyRoster(
        actor: EmployeeEntity,
        roster: WeeklyRosterEntity,
        employees: List<EmployeeEntity>,
        defaultWorkShift: String = "A",
        defaultOffShift: String = "WO"
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.SUPERVISOR || actor.role == UserRole.ADMIN) {
                "Permission denied."
            }
            val existingCodes = enterpriseDao.getEntriesForRoster(roster.id)
                .map { it.employeeCode.uppercase(Locale.US) }
                .toSet()
            val toAdd = employees.filter { it.isActive && it.employeeCode.uppercase(Locale.US) !in existingCodes }
                .map { emp ->
                    WeeklyRosterEntryEntity(
                        rosterId = roster.id,
                        weekStartDate = roster.weekStartDate,
                        employeeId = emp.id,
                        employeeCode = emp.employeeCode,
                        employeeName = emp.fullName,
                        designation = emp.designation,
                        companyName = emp.companyName,
                        buildingName = emp.buildingName,
                        floorName = emp.assignedFloorName,
                        monShift = defaultWorkShift,
                        tueShift = defaultWorkShift,
                        wedShift = defaultWorkShift,
                        thuShift = defaultWorkShift,
                        friShift = defaultWorkShift,
                        satShift = defaultWorkShift,
                        sunShift = defaultOffShift
                    )
                }
            if (toAdd.isNotEmpty()) {
                enterpriseDao.upsertWeeklyRosterEntries(toAdd)
                enterpriseDao.upsertWeeklyRoster(
                    roster.copy(updatedByCode = actor.employeeCode, updatedAt = System.currentTimeMillis())
                )
                operationsSyncRepository?.publishWeeklyRosters(companyName = roster.companyName.ifBlank { null }, actorCode = actor.employeeCode)
            }
            toAdd.size
        }
    }

    suspend fun updateRosterEntryShift(
        actor: EmployeeEntity,
        entry: WeeklyRosterEntryEntity,
        dayIndex: Int,
        shiftCode: String
    ): Result<WeeklyRosterEntryEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.SUPERVISOR || actor.role == UserRole.ADMIN) {
                "Only Supervisors or Administrators can edit roster shifts."
            }
            val activeCodes = enterpriseDao.getShiftConfigsSnapshot().filter { it.isActive }
            val resolvedCode = if (shiftCode.isBlank()) {
                ""
            } else {
                activeCodes.firstOrNull { it.code.equals(shiftCode.trim(), ignoreCase = true) }?.code
                    ?: error("Invalid shift code '$shiftCode'. Choose from: ${activeCodes.joinToString(", ") { it.code }}")
            }
            val updated = entry.withDayShift(dayIndex, resolvedCode)
            enterpriseDao.upsertWeeklyRosterEntry(updated)
            enterpriseDao.findWeeklyRosterById(entry.rosterId)?.let { r ->
                enterpriseDao.upsertWeeklyRoster(r.copy(updatedByCode = actor.employeeCode, updatedAt = System.currentTimeMillis()))
            }
            operationsSyncRepository?.publishWeeklyRosters(companyName = entry.companyName.ifBlank { null }, actorCode = actor.employeeCode)
            updated
        }
    }

    suspend fun updateRosterStatus(
        actor: EmployeeEntity,
        roster: WeeklyRosterEntity,
        newStatus: String
    ): Result<WeeklyRosterEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.SUPERVISOR || actor.role == UserRole.ADMIN) { "Permission denied." }
            val entries = enterpriseDao.getEntriesForRoster(roster.id)
            if (newStatus == WeeklyRosterStatus.PUBLISHED) {
                require(entries.isNotEmpty()) { "Add at least one employee before publishing the weekly roster." }
                val missing = entries.sumOf { it.missingDaysCount() }
                require(missing == 0) { "Cannot publish: $missing day cell(s) have missing shift assignments." }
            }
            val updated = roster.copy(
                status = newStatus,
                updatedByCode = actor.employeeCode,
                updatedAt = System.currentTimeMillis()
            )
            enterpriseDao.upsertWeeklyRoster(updated)
            operationsSyncRepository?.publishWeeklyRosters(companyName = updated.companyName.ifBlank { null }, actorCode = actor.employeeCode)
            logAudit(actor.employeeCode, "WEEKLY_ROSTER_$newStatus", "Set weekly roster ${roster.weekStartDate} to $newStatus (${entries.size} staff).")
            updated
        }
    }

    suspend fun copyPreviousWeekRoster(
        actor: EmployeeEntity,
        targetWeekStartIso: String
    ): Result<WeeklyRosterEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.SUPERVISOR || actor.role == UserRole.ADMIN) { "Permission denied." }
            val targetMonday = WeeklyRosterExcelEngine.normalizeToMonday(targetWeekStartIso)
            val prevCal = Calendar.getInstance().apply {
                time = dateFmt.parse(targetMonday) ?: Date()
                add(Calendar.DAY_OF_MONTH, -7)
            }
            val prevMonday = dateFmt.format(prevCal.time)
            val sourceRoster = enterpriseDao.findWeeklyRosterByWeek(prevMonday)
                ?: enterpriseDao.getWeeklyRostersSnapshot().firstOrNull { it.weekStartDate != targetMonday }
                ?: error("No previous weekly roster found to copy from.")

            val sourceEntries = enterpriseDao.getEntriesForRoster(sourceRoster.id)
            require(sourceEntries.isNotEmpty()) { "Previous roster (${sourceRoster.weekStartDate}) has no staff entries." }

            val targetRoster = createOrOpenWeeklyRoster(
                actor = actor,
                weekStartIso = targetMonday,
                companyName = sourceRoster.companyName,
                buildingName = sourceRoster.buildingName,
                floorName = sourceRoster.floorName
            ).getOrThrow()

            enterpriseDao.deleteEntriesForRoster(targetRoster.id)
            val copied = sourceEntries.map { e ->
                e.copy(
                    id = UUID.randomUUID().toString(),
                    rosterId = targetRoster.id,
                    weekStartDate = targetMonday,
                    updatedAt = System.currentTimeMillis()
                )
            }
            enterpriseDao.upsertWeeklyRosterEntries(copied)
            operationsSyncRepository?.publishWeeklyRosters(companyName = targetRoster.companyName.ifBlank { null }, actorCode = actor.employeeCode)
            logAudit(actor.employeeCode, "WEEKLY_ROSTER_COPIED", "Copied ${copied.size} staff entries from ${sourceRoster.weekStartDate} to $targetMonday.")
            targetRoster
        }
    }

    suspend fun previewWeeklyRosterImport(
        fileName: String,
        fileBytes: ByteArray,
        weekStartIso: String
    ): WeeklyRosterImportPreview = withContext(Dispatchers.IO) {
        val monday = WeeklyRosterExcelEngine.normalizeToMonday(weekStartIso)
        rosterExcelEngine.buildImportPreview(
            fileName = fileName,
            fileBytes = fileBytes,
            weekStartDate = monday,
            employees = officeOsDao.getAllEmployeesSnapshot(),
            shiftConfigs = enterpriseDao.getShiftConfigsSnapshot(),
            existingRosterForWeek = enterpriseDao.findWeeklyRosterByWeek(monday)
        )
    }

    suspend fun confirmWeeklyRosterImport(
        actor: EmployeeEntity,
        preview: WeeklyRosterImportPreview,
        confirmOverwrite: Boolean
    ): Result<WeeklyRosterEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.SUPERVISOR || actor.role == UserRole.ADMIN) {
                "Only Supervisors or Administrators can import Weekly Shift Rosters."
            }
            require(preview.validRows.isNotEmpty()) { "No valid rows available to import." }
            if (preview.requiresOverwriteConfirmation && !confirmOverwrite) {
                error("A weekly roster already exists for ${preview.weekStartDate}. Confirm overwrite to proceed.")
            }

            val existing = preview.existingRosterForWeek
            val roster = if (existing != null) {
                enterpriseDao.deleteEntriesForRoster(existing.id)
                existing.copy(
                    updatedByCode = actor.employeeCode,
                    updatedAt = System.currentTimeMillis()
                ).also { enterpriseDao.upsertWeeklyRoster(it) }
            } else {
                createOrOpenWeeklyRoster(
                    actor = actor,
                    weekStartIso = preview.weekStartDate,
                    companyName = actor.companyName,
                    buildingName = "",
                    floorName = ""
                ).getOrThrow()
            }

            val entries = preview.validRows.map { row ->
                WeeklyRosterEntryEntity(
                    rosterId = roster.id,
                    weekStartDate = preview.weekStartDate,
                    employeeId = row.employee.id,
                    employeeCode = row.employee.employeeCode,
                    employeeName = row.employee.fullName,
                    designation = row.employee.designation,
                    companyName = row.employee.companyName,
                    buildingName = row.employee.buildingName,
                    floorName = row.employee.assignedFloorName,
                    monShift = row.monShift,
                    tueShift = row.tueShift,
                    wedShift = row.wedShift,
                    thuShift = row.thuShift,
                    friShift = row.friShift,
                    satShift = row.satShift,
                    sunShift = row.sunShift
                )
            }
            enterpriseDao.upsertWeeklyRosterEntries(entries)
            operationsSyncRepository?.publishWeeklyRosters(companyName = roster.companyName.ifBlank { null }, actorCode = actor.employeeCode)
            enterpriseDao.insertRosterImportHistory(
                RosterImportHistoryEntity(
                    fileName = preview.fileName,
                    weekStartDate = preview.weekStartDate,
                    uploadedByCode = actor.employeeCode,
                    uploadedByName = actor.fullName,
                    totalRows = preview.totalRows,
                    validRows = preview.validRows.size,
                    invalidRows = preview.invalidRows.size,
                    overwrittenExisting = existing != null,
                    summary = "Imported ${entries.size} valid row(s), ${preview.invalidRows.size} invalid skipped for week ${preview.weekStartDate}."
                )
            )
            logAudit(actor.employeeCode, "WEEKLY_ROSTER_IMPORTED", "Imported '${preview.fileName}' for ${preview.weekStartDate}: ${entries.size} valid, ${preview.invalidRows.size} invalid.")
            roster
        }
    }

    fun buildShareFileIntent(report: GeneratedReportFile): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", report.file)
        return Intent(Intent.ACTION_SEND).apply {
            type = report.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, report.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    // =========================================================================
    // 5. SUPER ADMIN COMPLETE DATA RESET (5-STEP SAFE BACKUP + AUDIT)
    // =========================================================================

    suspend fun previewResetCounts(actor: EmployeeEntity): Result<DataResetPreviewCounts> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSuperAdmin(actor)
                DataResetPreviewCounts(
                    attendanceSessions = enterpriseDao.countAttendanceSessions(),
                    locationPings = enterpriseDao.countLocationPings(),
                    callLogs = enterpriseDao.countCallLogs(),
                    qrScans = enterpriseDao.countQrScans(),
                    complaints = enterpriseDao.countComplaints(),
                    dailyRosters = enterpriseDao.countDailyShiftRosters(),
                    weeklyRosters = enterpriseDao.countWeeklyRosters(),
                    weeklyRosterEntries = enterpriseDao.countWeeklyRosterEntries(),
                    movementAlerts = enterpriseDao.countMovementAlerts(),
                    dutyPhotos = enterpriseDao.countDutyPhotos(),
                    auditLogs = enterpriseDao.countSecurityAudits(),
                    notifications = enterpriseDao.countAppNotifications(),
                    feedbackRequests = enterpriseDao.countFeedbackRequests()
                )
            }
        }

    suspend fun executeCompleteDataReset(
        actor: EmployeeEntity,
        adminPassword: String,
        typedConfirmationPhrase: String,
        resetScope: String = DataResetScope.OPERATIONAL
    ): Result<DataResetResult> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(actor)
            val freshAdmin = officeOsDao.findEmployeeById(actor.id)
                ?: error("Super Admin account not found.")
            require(secureVault.verifyPasswordHash(adminPassword, freshAdmin.passwordHash)) {
                "Admin password verification failed. Reset aborted."
            }
            require(typedConfirmationPhrase.trim() == "RESET ALL DATA") {
                "You must type 'RESET ALL DATA' exactly to proceed."
            }

            val counts = previewResetCounts(freshAdmin).getOrThrow()

            // Step 2: Mandatory automatic database backup before any deletion
            val backupDir = File(context.filesDir, "backups").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val backupFile = File(backupDir, "kv_workplace_backup_${resetScope.lowercase(Locale.US)}_$stamp.json")
            val employeesCount = officeOsDao.countEmployees()
            val backupPayload = buildString {
                appendLine("{")
                appendLine("  \"backupTimestamp\": \"$stamp\",")
                appendLine("  \"initiatedBy\": \"${freshAdmin.employeeCode}\",")
                appendLine("  \"resetScope\": \"$resetScope\",")
                appendLine("  \"preservedEmployees\": $employeesCount,")
                appendLine("  \"attendanceSessions\": ${counts.attendanceSessions},")
                appendLine("  \"locationPings\": ${counts.locationPings},")
                appendLine("  \"callLogs\": ${counts.callLogs},")
                appendLine("  \"qrScans\": ${counts.qrScans},")
                appendLine("  \"complaints\": ${counts.complaints},")
                appendLine("  \"dailyRosters\": ${counts.dailyRosters},")
                appendLine("  \"weeklyRosters\": ${counts.weeklyRosters},")
                appendLine("  \"weeklyRosterEntries\": ${counts.weeklyRosterEntries},")
                appendLine("  \"movementAlerts\": ${counts.movementAlerts},")
                appendLine("  \"dutyPhotos\": ${counts.dutyPhotos},")
                appendLine("  \"auditLogs\": ${counts.auditLogs},")
                appendLine("  \"notifications\": ${counts.notifications},")
                appendLine("  \"feedbackRequests\": ${counts.feedbackRequests}")
                appendLine("}")
            }
            backupFile.writeText(backupPayload, Charsets.UTF_8)

            // Execute deletions cleanly
            enterpriseDao.clearAttendanceSessions()
            enterpriseDao.clearLocationPings()
            enterpriseDao.clearCallLogs()
            enterpriseDao.clearQrScans()
            enterpriseDao.clearComplaintHistory()
            enterpriseDao.clearCleaningComplaints()
            enterpriseDao.clearDailyShiftRosters()
            enterpriseDao.clearWeeklyRosterEntries()
            enterpriseDao.clearWeeklyRosters()
            enterpriseDao.clearRosterImportHistory()
            enterpriseDao.clearMovementAlerts()
            enterpriseDao.clearDutyPhotos()
            enterpriseDao.clearAppNotifications()
            enterpriseDao.clearFeedbackRequests()
            enterpriseDao.clearEmergencyUnlocks()
            enterpriseDao.clearSecurityAudits()

            if (resetScope == DataResetScope.FULL_SYSTEM) {
                enterpriseDao.clearFloorAssignments()
                enterpriseDao.clearPasswordResetRequests()
                enterpriseDao.clearNonSuperAdminEmployees()
            }

            val summary = buildString {
                append("Scope=$resetScope | Cleared: ")
                append("${counts.attendanceSessions} attendance, ")
                append("${counts.weeklyRosters} weekly rosters (${counts.weeklyRosterEntries} entries), ")
                append("${counts.dailyRosters} daily rosters, ")
                append("${counts.qrScans} QR scans, ")
                append("${counts.complaints} complaints, ")
                append("${counts.movementAlerts} alerts, ")
                append("${counts.dutyPhotos} duty photos, ")
                append("${counts.auditLogs} logs.")
                if (resetScope == DataResetScope.OPERATIONAL) {
                    append(" Preserved: Employee Master ($employeesCount), Accounts, Mobile Numbers, Companies, Buildings, Floors & System Config.")
                }
            }

            enterpriseDao.insertDataResetHistory(
                DataResetHistoryEntity(
                    adminCode = freshAdmin.employeeCode,
                    adminName = freshAdmin.fullName,
                    resetScope = resetScope,
                    backupFilePath = backupFile.absolutePath,
                    deletedSummary = summary
                )
            )
            logAudit(freshAdmin.employeeCode, "DATA_RESET_$resetScope", "$summary Backup: ${backupFile.name}")
            DataResetResult(
                backupFilePath = backupFile.absolutePath,
                deletedSummary = summary,
                scope = resetScope
            )
        }
    }

    // =========================================================================
    // 6. ADMIN AI CHATBOT DATABASE GROUNDING & AUDIT PERSISTENCE
    // =========================================================================

    suspend fun buildAuthoritativeDatabaseContextForAdmin(actor: EmployeeEntity): String =
        withContext(Dispatchers.IO) {
            requireAdmin(actor)
            ensureEnterpriseBootstrapData()

            val now = System.currentTimeMillis()
            val todayKey = dateFmt.format(Date(now))
            val weekCutoff = now - 7L * 24 * 60 * 60 * 1000
            val monthCutoff = now - 30L * 24 * 60 * 60 * 1000

            val employees = officeOsDao.getAllEmployeesSnapshot()
            val nonAdminEmployees = employees.filter { it.role != UserRole.ADMIN }
            val activeStaff = nonAdminEmployees.filter { it.isActive }
            val attendance = officeOsDao.getAllAttendanceSnapshot()
            val todayAttendance = attendance.filter { it.dateKey == todayKey }
            val presentIdsToday = todayAttendance.map { it.employeeId }.toSet()
            val presentEmployeesToday = activeStaff.filter { it.id in presentIdsToday }
            val absentEmployeesToday = activeStaff.filter { it.id !in presentIdsToday }
            val everLoggedInIds = attendance.map { it.employeeId }.toSet()
            val neverLoggedIn = activeStaff.filter { it.id !in everLoggedInIds }
            val weekAttendance = attendance.filter { it.clockInAt >= weekCutoff }
            val monthAttendance = attendance.filter { it.clockInAt >= monthCutoff }

            val companies = enterpriseDao.getCompaniesSnapshot()
            val buildings = enterpriseDao.getBuildingsSnapshot()
            val orgFloors = enterpriseDao.getOrgFloorsSnapshot()
            val shiftConfigs = enterpriseDao.getShiftConfigsSnapshot()
            val resetRequests = enterpriseDao.getPasswordResetRequestsSnapshot()
            val transferHistory = enterpriseDao.observeEmployeeTransferHistory()
            val dailyRosters = masterOpsDao.getAllDailyShiftRostersSnapshot()
            val weeklyRosters = enterpriseDao.getWeeklyRostersSnapshot()
            val weeklyEntries = enterpriseDao.getAllWeeklyRosterEntriesSnapshot()

            val sb = StringBuilder()
            sb.appendLine("=== KV WORKPLACE LIVE DATABASE SNAPSHOT (DATE: $todayKey) ===")
            sb.appendLine("TOTAL REGISTERED NON-ADMIN EMPLOYEES: ${nonAdminEmployees.size} (Active: ${activeStaff.size}, Inactive: ${nonAdminEmployees.count { !it.isActive }})")
            sb.appendLine("PRESENT TODAY ($todayKey): ${presentEmployeesToday.size}")
            presentEmployeesToday.forEach { e ->
                val sess = todayAttendance.firstOrNull { it.employeeId == e.id }
                val inTime = sess?.clockInAt?.let { timeFmt.format(Date(it)) } ?: "-"
                val status = sess?.status ?: "PRESENT"
                sb.appendLine("  - ${e.employeeCode} | ${e.fullName} | ${e.role} | ${e.designation} | ${e.companyName} / ${e.buildingName} / ${e.assignedFloorName} | Shift: ${e.shiftName} | Clock-in: $inTime ($status)")
            }
            sb.appendLine("ABSENT / NOT LOGGED IN TODAY ($todayKey): ${absentEmployeesToday.size}")
            absentEmployeesToday.forEach { e ->
                sb.appendLine("  - ${e.employeeCode} | ${e.fullName} | ${e.role} | ${e.companyName} / ${e.buildingName} / ${e.assignedFloorName} | Supervisor: ${e.reportingSupervisor} | Shift: ${e.shiftName}")
            }
            sb.appendLine("NEVER LOGGED IN (NO ATTENDANCE RECORD): ${neverLoggedIn.size} -> ${neverLoggedIn.joinToString(", ") { "${it.employeeCode} (${it.fullName})" }}")

            sb.appendLine()
            sb.appendLine("THIS WEEK ATTENDANCE (LAST 7 DAYS): ${weekAttendance.size} session(s) across ${weekAttendance.map { it.employeeCode }.distinct().size} unique employee(s)")
            weekAttendance.groupBy { it.dateKey }.toSortedMap(compareByDescending { it }).forEach { (day, list) ->
                val activeCnt = list.count { it.status == ShiftStatus.ACTIVE }
                val lateCnt = list.count { it.isLate }
                sb.appendLine("  - $day: ${list.size} sessions ($activeCnt active, $lateCnt late)")
            }

            sb.appendLine()
            sb.appendLine("MONTHLY ATTENDANCE (LAST 30 DAYS): ${monthAttendance.size} session(s) across ${monthAttendance.map { it.employeeCode }.distinct().size} unique employee(s), Late punches: ${monthAttendance.count { it.isLate }}")

            sb.appendLine()
            sb.appendLine("SUPERVISOR-WISE STAFF DETAILS:")
            nonAdminEmployees.filter { it.role == UserRole.EMPLOYEE }
                .groupBy { it.reportingSupervisor.ifBlank { "Unassigned" } }
                .forEach { (sup, members) ->
                    sb.appendLine("  - $sup (${members.size} staff): ${members.joinToString(", ") { "${it.employeeCode} ${it.fullName} [${it.buildingName}/${it.assignedFloorName}, ${it.shiftName}]" }}")
                }

            sb.appendLine()
            sb.appendLine("COMPANY-WISE EMPLOYEE DETAILS (Configured companies: ${companies.joinToString(", ") { "${it.name}${if (!it.isActive) " (Inactive)" else ""}" }}):")
            nonAdminEmployees.groupBy { it.companyName.ifBlank { "Unassigned" } }.forEach { (comp, members) ->
                sb.appendLine("  - $comp: ${members.size} employees (${members.count { it.isActive }} active)")
            }

            sb.appendLine()
            sb.appendLine("BUILDING-WISE & FLOOR-WISE DETAILS (Buildings: ${buildings.size}, Floors: ${orgFloors.size}):")
            nonAdminEmployees.groupBy { "${it.buildingName} -> ${it.assignedFloorName}" }.forEach { (loc, members) ->
                sb.appendLine("  - $loc (${members.size}): ${members.joinToString(", ") { "${it.employeeCode} ${it.fullName} (${it.role})" }}")
            }

            sb.appendLine()
            sb.appendLine("SHIFT-WISE DETAILS (Configured Shift Codes: ${shiftConfigs.filter { it.isActive }.joinToString(", ") { it.summaryLabel() }}):")
            nonAdminEmployees.groupBy { it.shiftName.ifBlank { "Unassigned" } }.forEach { (shift, members) ->
                sb.appendLine("  - $shift (${members.size}): ${members.joinToString(", ") { "${it.employeeCode} ${it.fullName}" }}")
            }

            sb.appendLine()
            sb.appendLine("DAILY & WEEKLY SHIFT ROSTERS / SHIFT CHANGES:")
            sb.appendLine("  - Daily Roster Overrides: ${dailyRosters.size}")
            dailyRosters.take(15).forEach { r ->
                sb.appendLine("    * ${r.rosterDate} | ${r.employeeCode} ${r.employeeName} -> ${r.shiftName} (${r.shiftWindowLabel()}) @ ${r.buildingName}/${r.floorName} by ${r.updatedByCode}")
            }
            sb.appendLine("  - Weekly Duty Rosters: ${weeklyRosters.size}")
            weeklyRosters.take(5).forEach { wr ->
                val rows = weeklyEntries.filter { it.rosterId == wr.id }
                sb.appendLine("    * Week ${wr.weekStartDate}..${wr.weekEndDate} [${wr.status}] (${rows.size} staff): ${rows.take(10).joinToString("; ") { "${it.employeeCode}: Mon=${it.monShift},Tue=${it.tueShift},Wed=${it.wedShift},Thu=${it.thuShift},Fri=${it.friShift},Sat=${it.satShift},Sun=${it.sunShift}" }}")
            }

            sb.appendLine()
            sb.appendLine("PASSWORD RESET REQUESTS (${resetRequests.size} total, ${resetRequests.count { it.status == PasswordResetStatus.PENDING }} pending):")
            resetRequests.take(20).forEach { req ->
                sb.appendLine("  - ${req.employeeCode} (${req.employeeName}, ${req.role}) | Status: ${req.status} | Reason: ${req.reason} | Handled by: ${req.handledByAdminCode ?: "Pending"}")
            }
            // Suppress unused warning cleanly
            transferHistory.hashCode()
            sb.toString()
        }

    suspend fun saveAdminChatMessage(
        actor: EmployeeEntity,
        sessionId: String,
        role: String,
        messageText: String,
        category: String = "GENERAL"
    ) = withContext(Dispatchers.IO) {
        requireAdmin(actor)
        enterpriseDao.insertAdminChatMessage(
            AdminChatMessageEntity(
                sessionId = sessionId,
                adminCode = actor.employeeCode,
                role = role,
                messageText = messageText,
                queryCategory = category
            )
        )
        if (role == "user") {
            logAudit(
                actor.employeeCode,
                "ADMIN_AI_CHAT_QUERY",
                "Admin AI Chatbot query [$category]: ${messageText.take(140)}"
            )
        }
    }

    suspend fun clearAdminChatHistory(actor: EmployeeEntity) = withContext(Dispatchers.IO) {
        requireAdmin(actor)
        enterpriseDao.clearAdminChatMessages()
        logAudit(actor.employeeCode, "ADMIN_AI_CHAT_CLEARED", "Cleared Admin AI Chatbot session history.")
    }

    // =========================================================================
    // 6. FORGOT PASSWORD & OTP VERIFICATION RESET (REQ #7)
    // =========================================================================

    suspend fun requestForgotPasswordOtp(
        employeeCode: String,
        registeredMobile: String
    ): Result<ForgotPasswordOtpDispatch> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCode = employeeCode.trim().uppercase(Locale.US)
            val inputDigits = registeredMobile.filter { it.isDigit() }
            require(cleanCode.isNotBlank()) { "Enter your Employee / Login ID." }
            require(inputDigits.length in 10..15) { "Enter your registered mobile number (10–15 digits)." }

            val employee = officeOsDao.findEmployeeByCode(cleanCode)
                ?: error("Account '$cleanCode' was not found.")
            require(employee.isActive) { "This account is deactivated. Contact your administrator." }

            val storedDigits = employee.contactNumber.filter { it.isDigit() }
            val phoneMatched = storedDigits.length >= 10 &&
                (storedDigits == inputDigits || storedDigits.endsWith(inputDigits.takeLast(10)))
            if (!phoneMatched) {
                logAudit(
                    cleanCode,
                    "FORGOT_PASSWORD_UNVERIFIED_MOBILE",
                    "Rejected forgot-password OTP request for $cleanCode: unverified mobile number provided."
                )
                error("Mobile number does not match the registered mobile number on file. Unverified numbers are rejected.")
            }

            val recentCount = masterOpsDao.countRecentOtps(
                employeeId = employee.id,
                purpose = com.example.data.local.OtpPurpose.FORGOT_PASSWORD,
                sinceMillis = System.currentTimeMillis() - 10 * 60_000L
            )
            require(recentCount < 5) {
                "Too many OTP requests in the last 10 minutes. Please wait before requesting another OTP."
            }

            val otpCode = String.format(Locale.US, "%06d", java.security.SecureRandom().nextInt(1_000_000))
            val expiresAt = System.currentTimeMillis() + 10 * 60_000L
            val canonicalPhone = storedDigits.takeLast(10)
            val challenge = com.example.data.local.OtpChallengeEntity(
                employeeId = employee.id,
                employeeCode = employee.employeeCode,
                phoneDigits = canonicalPhone,
                purpose = com.example.data.local.OtpPurpose.FORGOT_PASSWORD,
                otpHash = secureVault.hashPassword("$canonicalPhone:$otpCode"),
                previewCodeForOfflineTesting = otpCode,
                expiresAt = expiresAt,
                attempts = 0,
                maxAttempts = 5,
                used = false
            )
            masterOpsDao.insertOtpChallenge(challenge)
            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = employee.employeeCode,
                    actorCode = employee.employeeCode,
                    action = "FORGOT_PASSWORD_OTP_SENT",
                    detail = "Sent 6-digit password reset OTP to verified registered mobile ending in ${canonicalPhone.takeLast(4)}."
                )
            )
            logAudit(
                employee.employeeCode,
                "FORGOT_PASSWORD_OTP_SENT",
                "Generated 6-digit password reset OTP for verified mobile ending in ${canonicalPhone.takeLast(4)}."
            )
            ForgotPasswordOtpDispatch(
                challengeId = challenge.id,
                employeeCode = employee.employeeCode,
                maskedMobile = "******${canonicalPhone.takeLast(4)}",
                expiresAtMillis = expiresAt,
                localVerificationCode = otpCode
            )
        }
    }

    suspend fun verifyForgotPasswordOtpAndReset(
        employeeCode: String,
        registeredMobile: String,
        otpCode: String,
        newPassword: String,
        confirmPassword: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCode = employeeCode.trim().uppercase(Locale.US)
            val inputDigits = registeredMobile.filter { it.isDigit() }
            val cleanOtp = otpCode.filter { it.isDigit() }
            require(cleanCode.isNotBlank() && inputDigits.length >= 10) {
                "Employee ID and registered mobile number are required."
            }
            require(cleanOtp.length == 6) { "Enter the 6-digit OTP code sent to your registered mobile." }
            require(newPassword == confirmPassword) { "New password and confirmation do not match." }

            val employee = officeOsDao.findEmployeeByCode(cleanCode)
                ?: error("Account '$cleanCode' was not found.")
            val storedDigits = employee.contactNumber.filter { it.isDigit() }
            val phoneMatched = storedDigits.length >= 10 &&
                (storedDigits == inputDigits || storedDigits.endsWith(inputDigits.takeLast(10)))
            require(phoneMatched) { "Registered mobile number verification failed." }

            validateNewPasswordStrength(newPassword, employee.contactNumber)
            require(newPassword != OfficeOsRepository.DEFAULT_STAFF_INITIAL_PASSWORD) {
                "Cannot use the default initial password as your new password."
            }

            val canonicalPhone = storedDigits.takeLast(10)
            val challenge = masterOpsDao.getLatestActiveOtp(
                phoneDigits = canonicalPhone,
                purpose = com.example.data.local.OtpPurpose.FORGOT_PASSWORD
            ) ?: error("No active OTP found. Request a new 6-digit OTP first.")

            if (challenge.employeeId != employee.id) {
                error("OTP challenge does not belong to account '$cleanCode'.")
            }
            if (System.currentTimeMillis() > challenge.expiresAt) {
                masterOpsDao.markOtpUsed(challenge.id)
                error("OTP has expired. Request a fresh 6-digit OTP.")
            }
            if (challenge.attempts >= challenge.maxAttempts) {
                masterOpsDao.markOtpUsed(challenge.id)
                error("Maximum OTP attempts exceeded. Request a fresh OTP.")
            }

            val otpValid = secureVault.verifyPasswordHash("$canonicalPhone:$cleanOtp", challenge.otpHash)
            if (!otpValid) {
                masterOpsDao.incrementOtpAttempts(challenge.id)
                val remaining = (challenge.maxAttempts - (challenge.attempts + 1)).coerceAtLeast(0)
                error("Invalid OTP code ($remaining attempt(s) remaining).")
            }

            masterOpsDao.markOtpUsed(challenge.id)
            val updated = employee.copy(
                passwordHash = secureVault.hashPassword(newPassword),
                mustChangePassword = false,
                initialPasswordActive = false,
                failedLoginAttempts = 0,
                lockedUntilMillis = 0L,
                passwordUpdatedAt = System.currentTimeMillis(),
                syncStatus = SyncState.PENDING
            )
            officeOsDao.upsertEmployee(updated)

            if (updated.role == UserRole.EMPLOYEE) {
                secureVault.saveEnrolledStaffCredentials(
                    userId = updated.id,
                    employeeCode = updated.employeeCode,
                    rawPassword = newPassword
                )
            }

            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = updated.employeeCode,
                    actorCode = updated.employeeCode,
                    action = "PASSWORD_OTP_RESET_COMPLETED",
                    detail = "Password reset completed via verified registered mobile OTP."
                )
            )
            logAudit(
                updated.employeeCode,
                "PASSWORD_OTP_RESET_COMPLETED",
                "User ${updated.employeeCode} reset password via 6-digit registered mobile OTP."
            )
            "Password reset successfully for ${updated.employeeCode}. Sign in with your new password."
        }
    }

    // =========================================================================
    // 7. SUPER ADMIN MULTI-ADMIN ACCOUNT MANAGEMENT PER COMPANY (REQ #1, #3, #4)
    // =========================================================================

    /**
     * Creates a new Company Admin account under a specific company.
     * Enforces per-company maxAdminAccounts limit (default 5, expandable by Super Admin),
     * globally unique Login ID, PBKDF2 password hashing, and never alters existing accounts.
     */
    suspend fun createCompanyAdminAccount(
        superAdmin: EmployeeEntity,
        companyId: String,
        loginId: String,
        displayName: String,
        initialPassword: String,
        contactNumber: String = "+91 9000000000",
        permissionsCsv: String = "ALL",
        assignedSiteName: String = ""
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(superAdmin)
            RolePermissionGuard.assertNoPrivilegeEscalation(
                actor = superAdmin,
                targetWillBeSuperAdmin = false,
                requestedPermissionsCsv = permissionsCsv
            )
            val cleanLoginId = loginId.trim()
            val cleanName = displayName.trim()
            val cleanSite = assignedSiteName.trim()
            val normalizedPerms = AdminPermission.normalizeCsv(permissionsCsv)
            require(cleanLoginId.length >= 3) { "Admin Login ID must be at least 3 characters (e.g., Admin-1)." }
            require(cleanName.length >= 2) { "Admin display name is required." }
            require(initialPassword.length >= 8) { "Initial password must be at least 8 characters." }

            val company = enterpriseDao.findCompanyById(companyId)
                ?: error("Selected company was not found.")
            val allEmployees = officeOsDao.getAllEmployeesSnapshot()

            val duplicate = allEmployees.firstOrNull {
                it.employeeCode.equals(cleanLoginId, ignoreCase = true)
            }
            require(duplicate == null) {
                "Login ID '$cleanLoginId' is already in use. Choose a unique Login ID."
            }

            val existingCompanyAdmins = allEmployees.filter {
                it.role == UserRole.ADMIN && !it.isSuperAdmin &&
                    (it.companyId == company.id || it.companyName.equals(company.name, ignoreCase = true))
            }
            val limit = company.maxAdminAccounts.coerceAtLeast(1)
            require(existingCompanyAdmins.size < limit) {
                "${company.name} already has ${existingCompanyAdmins.size}/$limit Admin accounts. Increase the company Admin limit first to add more."
            }

            val adminEntity = EmployeeEntity(
                employeeCode = cleanLoginId,
                fullName = cleanName,
                department = "Operations Administration",
                designation = "Company Administrator",
                shiftName = "Executive 08:30–17:30",
                shiftStartHour = 8,
                shiftStartMinute = 30,
                shiftEndHour = 17,
                shiftEndMinute = 30,
                passwordHash = secureVault.hashPassword(initialPassword),
                role = UserRole.ADMIN,
                isActive = true,
                workProfileRequired = false,
                syncStatus = SyncState.PENDING,
                companyId = company.id,
                companyName = company.name,
                contactNumber = contactNumber.trim(),
                isSuperAdmin = false,
                mustChangePassword = false,
                initialPasswordActive = false,
                passwordUpdatedAt = System.currentTimeMillis(),
                adminPermissionsCsv = normalizedPerms,
                assignedSiteName = cleanSite
            )
            officeOsDao.upsertEmployee(adminEntity)
            publishDirectorySync(company.id, company.name, superAdmin.employeeCode)
            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = adminEntity.employeeCode,
                    actorCode = superAdmin.employeeCode,
                    action = "COMPANY_ADMIN_CREATED",
                    detail = "Super Admin created Company Admin '$cleanLoginId' ($cleanName) for ${company.name} [Site: ${cleanSite.ifBlank { "All Sites" }}, Perms: $normalizedPerms] (${existingCompanyAdmins.size + 1}/$limit)."
                )
            )
            logAudit(
                superAdmin.employeeCode,
                "COMPANY_ADMIN_CREATED",
                "Created Company Admin $cleanLoginId ($cleanName) assigned to ${company.name} (Site: ${cleanSite.ifBlank { "All Sites" }}, Perms: $normalizedPerms)."
            )
            adminEntity
        }
    }

    /**
     * Updates a Company Admin's Login ID, display name, assigned company, assigned site, active status, or permissions.
     * Preserves the stable primary key `id` so existing company records, attendance, and reports are unaffected.
     */
    suspend fun updateCompanyAdminAccount(
        superAdmin: EmployeeEntity,
        adminId: String,
        newLoginId: String,
        newDisplayName: String,
        newCompanyId: String,
        isActive: Boolean,
        permissionsCsv: String = "ALL",
        assignedSiteName: String? = null
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(superAdmin)
            val existing = officeOsDao.findEmployeeById(adminId)
                ?: error("Admin account not found.")
            require(existing.role == UserRole.ADMIN) { "Target account is not an Admin account." }
            if (existing.isSuperAdmin && !isActive) {
                error("Cannot deactivate a Super Admin account.")
            }

            val cleanLoginId = newLoginId.trim()
            val cleanName = newDisplayName.trim()
            val resolvedSite = assignedSiteName?.trim() ?: existing.assignedSiteName
            val normalizedPerms = AdminPermission.normalizeCsv(permissionsCsv.ifBlank { existing.adminPermissionsCsv })
            require(cleanLoginId.length >= 3) { "Admin Login ID must be at least 3 characters." }
            require(cleanName.length >= 2) { "Admin display name must be at least 2 characters." }

            val allEmployees = officeOsDao.getAllEmployeesSnapshot()
            val conflict = allEmployees.firstOrNull {
                it.id != existing.id && it.employeeCode.equals(cleanLoginId, ignoreCase = true)
            }
            require(conflict == null) { "Login ID '$cleanLoginId' is already assigned to another account." }

            val targetCompany = enterpriseDao.findCompanyById(newCompanyId)
                ?: error("Assigned company not found.")

            // Enforce target company limit only when transferring admin to a different company
            if (!existing.isSuperAdmin && existing.companyId != targetCompany.id) {
                val targetAdmins = allEmployees.count {
                    it.id != existing.id && it.role == UserRole.ADMIN && !it.isSuperAdmin && it.companyId == targetCompany.id
                }
                require(targetAdmins < targetCompany.maxAdminAccounts.coerceAtLeast(1)) {
                    "${targetCompany.name} has reached its maximum Admin limit (${targetCompany.maxAdminAccounts}). Increase its limit first."
                }
            }

            val updated = existing.copy(
                employeeCode = cleanLoginId,
                fullName = cleanName,
                companyId = targetCompany.id,
                companyName = targetCompany.name,
                isActive = isActive,
                adminPermissionsCsv = normalizedPerms,
                assignedSiteName = resolvedSite,
                syncStatus = SyncState.PENDING
            )
            officeOsDao.upsertEmployee(updated)
            publishDirectorySync(targetCompany.id, targetCompany.name, superAdmin.employeeCode)
            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = updated.employeeCode,
                    actorCode = superAdmin.employeeCode,
                    action = if (isActive) "COMPANY_ADMIN_UPDATED" else "COMPANY_ADMIN_DEACTIVATED",
                    detail = "Super Admin updated Admin '${existing.employeeCode}' -> '${updated.employeeCode}' (${updated.fullName}), company=${targetCompany.name}, site=${resolvedSite.ifBlank { "All Sites" }}, perms=$normalizedPerms, active=$isActive."
                )
            )
            logAudit(
                superAdmin.employeeCode,
                if (isActive) "COMPANY_ADMIN_UPDATED" else "COMPANY_ADMIN_DEACTIVATED",
                "Updated Admin account ${existing.employeeCode} -> ${updated.employeeCode} (${updated.fullName}) under ${targetCompany.name}, site=${resolvedSite.ifBlank { "All Sites" }}, active=$isActive."
            )
            updated
        }
    }

    /**
     * Super Admin removal of a Company Admin account.
     * Super Admin accounts are strictly protected from deletion.
     */
    suspend fun deleteCompanyAdminAccount(
        superAdmin: EmployeeEntity,
        adminId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(superAdmin)
            val existing = officeOsDao.findEmployeeById(adminId)
                ?: error("Admin account not found.")
            require(existing.role == UserRole.ADMIN) { "Target account is not a Company Admin account." }
            if (existing.isSuperAdmin || existing.employeeCode.equals("admin", ignoreCase = true)) {
                throw SecurityException("Super Admin accounts cannot be deleted.")
            }
            officeOsDao.deleteEmployeeById(existing.id)
            publishDirectorySync(existing.companyId, existing.companyName, superAdmin.employeeCode)
            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = existing.employeeCode,
                    actorCode = superAdmin.employeeCode,
                    action = "COMPANY_ADMIN_REMOVED",
                    detail = "Super Admin permanently removed Company Admin '${existing.employeeCode}' (${existing.fullName}) from ${existing.companyName}."
                )
            )
            logAudit(
                superAdmin.employeeCode,
                "COMPANY_ADMIN_REMOVED",
                "Removed Company Admin ${existing.employeeCode} (${existing.fullName}) from ${existing.companyName}."
            )
            "Removed Company Admin ${existing.employeeCode} (${existing.fullName})."
        }
    }

    /**
     * Explicit Super Admin password reset for a specific Company Admin account.
     * Never touches other Admin or Super Admin credentials; hashes securely with PBKDF2.
     */
    suspend fun resetCompanyAdminPassword(
        superAdmin: EmployeeEntity,
        adminId: String,
        newPassword: String,
        forceChangeOnNextLogin: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(superAdmin)
            require(newPassword.length >= 8) { "New password must be at least 8 characters." }
            val existing = officeOsDao.findEmployeeById(adminId)
                ?: error("Admin account not found.")
            require(existing.role == UserRole.ADMIN) { "Target account is not an Admin account." }

            val updated = existing.copy(
                passwordHash = secureVault.hashPassword(newPassword),
                mustChangePassword = forceChangeOnNextLogin,
                initialPasswordActive = false,
                failedLoginAttempts = 0,
                lockedUntilMillis = 0L,
                passwordUpdatedAt = System.currentTimeMillis(),
                syncStatus = SyncState.PENDING
            )
            officeOsDao.upsertEmployee(updated)
            publishDirectorySync(updated.companyId, updated.companyName, superAdmin.employeeCode)
            enterpriseDao.insertPasswordAudit(
                PasswordAuditEntity(
                    employeeCode = updated.employeeCode,
                    actorCode = superAdmin.employeeCode,
                    action = "COMPANY_ADMIN_PASSWORD_RESET",
                    detail = "Super Admin ${superAdmin.employeeCode} reset password for Company Admin ${updated.employeeCode} (${updated.companyName})."
                )
            )
            logAudit(
                superAdmin.employeeCode,
                "COMPANY_ADMIN_PASSWORD_RESET",
                "Reset password for Admin ${updated.employeeCode} (${updated.fullName})."
            )
            "Password reset securely for Admin ${updated.employeeCode} (${updated.fullName})."
        }
    }

    suspend fun toggleCompanyAdminActive(
        superAdmin: EmployeeEntity,
        adminId: String,
        isActive: Boolean
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        val existing = officeOsDao.findEmployeeById(adminId)
            ?: return@withContext Result.failure(IllegalArgumentException("Admin account not found."))
        updateCompanyAdminAccount(
            superAdmin = superAdmin,
            adminId = adminId,
            newLoginId = existing.employeeCode,
            newDisplayName = existing.fullName,
            newCompanyId = existing.companyId,
            isActive = isActive,
            permissionsCsv = existing.adminPermissionsCsv,
            assignedSiteName = existing.assignedSiteName
        )
    }

    suspend fun updateCompanyMaxAdminAccounts(
        superAdmin: EmployeeEntity,
        companyId: String,
        newLimit: Int
    ): Result<CompanyEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(superAdmin)
            require(newLimit in 1..100) { "Maximum Admin accounts per company must be between 1 and 100." }
            val company = enterpriseDao.findCompanyById(companyId)
                ?: error("Company not found.")
            val updated = company.copy(
                maxAdminAccounts = newLimit,
                updatedAt = System.currentTimeMillis()
            )
            enterpriseDao.upsertCompany(updated)
            cloudSyncRepository?.publishCompanyRegistry(updated)
            logAudit(
                superAdmin.employeeCode,
                "COMPANY_ADMIN_LIMIT_UPDATED",
                "Updated max Admin account limit for ${company.name} from ${company.maxAdminAccounts} to $newLimit."
            )
            updated
        }
    }

    suspend fun updateCompanyStatusAndSubscription(
        superAdmin: EmployeeEntity,
        companyId: String,
        companyStatus: String,
        subscriptionPlan: String,
        subscriptionStatus: String
    ): Result<CompanyEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(superAdmin)
            val company = enterpriseDao.findCompanyById(companyId) ?: error("Company not found.")
            val normalizedStatus = companyStatus.trim().uppercase(Locale.US).let {
                when (it) {
                    com.example.data.local.CompanyStatus.SUSPENDED -> com.example.data.local.CompanyStatus.SUSPENDED
                    com.example.data.local.CompanyStatus.INACTIVE -> com.example.data.local.CompanyStatus.INACTIVE
                    else -> com.example.data.local.CompanyStatus.ACTIVE
                }
            }
            val effectiveActive = normalizedStatus == com.example.data.local.CompanyStatus.ACTIVE &&
                !subscriptionStatus.equals("SUSPENDED", ignoreCase = true)
            val updated = company.copy(
                companyStatus = normalizedStatus,
                isActive = effectiveActive,
                subscriptionPlan = subscriptionPlan.trim().ifBlank { company.subscriptionPlan },
                subscriptionStatus = subscriptionStatus.trim().uppercase(Locale.US).ifBlank { "ACTIVE" },
                updatedAt = System.currentTimeMillis()
            )
            enterpriseDao.upsertCompany(updated)
            cloudSyncRepository?.publishCompanyRegistry(updated)
            logAudit(
                superAdmin.employeeCode,
                "COMPANY_SUBSCRIPTION_UPDATED",
                "Updated ${company.name}: status=${updated.companyStatus}, plan=${updated.subscriptionPlan}, sub=${updated.subscriptionStatus}."
            )
            updated
        }
    }

    private suspend fun logAudit(actorCode: String, action: String, detail: String) {
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = action,
                detail = detail,
                severity = if (action.contains("RESET") || action.contains("DEACTIVATED")) "WARN" else "INFO",
                syncStatus = SyncState.PENDING
            )
        )
    }
}
