package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.AdminPermission
import com.example.data.local.DutyPhotoEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.RolePermissionGuard
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.UserRole
import com.example.data.local.WorkplaceMode
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.data.local.WorkplaceModeDao
import com.example.device.PhotoStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Centralized repository coordinating:
 * 1. Duty Mode & Festival Mode (Admin-controlled, automatic mutual exclusion, real-time sync)
 * 2. Isolated Duty Photos folder (`filesDir/duty_photos/`) & role-based access (Admin + Admin-permitted Supervisors)
 * 3. Supervisor authorized location & Duty Photo access governance + contact call audit logs
 *
 * Master Staff Sheet Excel & Daily Shift Roster live in the canonical `MasterPortalManager` / `MasterOpsRepository`
 * without duplicating tables or business logic.
 */
class WorkplaceModeRepository(
    private val context: Context,
    private val officeOsDao: OfficeOsDao,
    private val workplaceModeDao: WorkplaceModeDao,
    private val enterpriseDao: com.example.data.local.EnterprisePortalDao? = null,
    private val cloudSyncRepository: com.example.data.remote.FirestoreCloudSyncRepository? = null,
    private val operationsSyncRepository: com.example.data.remote.CompanyOperationsSyncRepository? = null
) {
    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private suspend fun resolveCompanyCode(companyId: String): String {
        val cleanId = companyId.trim().ifBlank { "comp-carelon" }
        return enterpriseDao?.findCompanyById(cleanId)?.companyCode?.takeIf { it.isNotBlank() }
            ?: "CARELONDTSS"
    }

    val modeConfigFlow: Flow<WorkplaceModeConfigEntity> =
        workplaceModeDao.observeModeConfig().map { it ?: WorkplaceModeConfigEntity() }

    val allModeConfigsFlow: Flow<List<WorkplaceModeConfigEntity>> =
        workplaceModeDao.observeAllModeConfigs()

    /**
     * Observes the workplace mode & Festival Theme isolated strictly to [companyId].
     * A theme change for Carelon propagates to Carelon Admin, Supervisors, and Staff ONLY;
     * other companies remain unaffected on their own isolated configuration row.
     */
    fun observeModeConfigForCompany(companyId: String): Flow<WorkplaceModeConfigEntity> {
        val cleanCompanyId = companyId.trim()
        if (cleanCompanyId.isBlank() || cleanCompanyId.equals("default", ignoreCase = true)) {
            return modeConfigFlow
        }
        val rowId = WorkplaceModeConfigEntity.companyRowId(cleanCompanyId)
        return combine(
            workplaceModeDao.observeModeConfigById(rowId),
            workplaceModeDao.observeModeConfig()
        ) { companyConfig, defaultConfig ->
            companyConfig ?: WorkplaceModeConfigEntity(
                id = rowId,
                activeMode = WorkplaceMode.DUTY,
                supervisorDutyPhotoAccess = defaultConfig?.supervisorDutyPhotoAccess ?: false,
                festivalEventTitle = "",
                companyId = cleanCompanyId,
                companyName = cleanCompanyId,
                festivalThemeKey = "DEFAULT"
            )
        }
    }

    suspend fun getModeConfigForCompany(companyId: String): WorkplaceModeConfigEntity =
        withContext(Dispatchers.IO) {
            val cleanCompanyId = companyId.trim()
            if (cleanCompanyId.isBlank() || cleanCompanyId.equals("default", ignoreCase = true)) {
                return@withContext workplaceModeDao.getModeConfig() ?: WorkplaceModeConfigEntity()
            }
            val rowId = WorkplaceModeConfigEntity.companyRowId(cleanCompanyId)
            val companyConfig = workplaceModeDao.getModeConfigById(rowId)
            if (companyConfig != null) {
                companyConfig
            } else {
                val defaultConfig = workplaceModeDao.getModeConfig()
                WorkplaceModeConfigEntity(
                    id = rowId,
                    activeMode = WorkplaceMode.DUTY,
                    supervisorDutyPhotoAccess = defaultConfig?.supervisorDutyPhotoAccess ?: false,
                    festivalEventTitle = "",
                    companyId = cleanCompanyId,
                    companyName = cleanCompanyId,
                    festivalThemeKey = "DEFAULT"
                )
            }
        }

    val dutyRestrictionPolicyFlow: Flow<DutyRestrictionPolicyEntity> =
        workplaceModeDao.observeDutyRestrictionPolicy().map { it ?: DutyRestrictionPolicyEntity() }

    val allDutyPhotosFlow: Flow<List<DutyPhotoEntity>> =
        workplaceModeDao.observeAllDutyPhotos()

    fun todayDateKey(): String = dateKeyFormat.format(Date())

    /**
     * Ensures default Duty Mode and Duty Restriction Policy configurations exist.
     */
    suspend fun ensureBootstrapData() = withContext(Dispatchers.IO) {
        if (workplaceModeDao.getModeConfig() == null) {
            workplaceModeDao.upsertModeConfig(
                WorkplaceModeConfigEntity(
                    id = "default",
                    activeMode = WorkplaceMode.DUTY,
                    supervisorDutyPhotoAccess = false,
                    festivalEventTitle = "",
                    updatedByCode = "admin",
                    updatedByName = "KV Workplace Administrator"
                )
            )
        }
        if (workplaceModeDao.getDutyRestrictionPolicy() == null) {
            workplaceModeDao.upsertDutyRestrictionPolicy(DutyRestrictionPolicyEntity())
        }
    }

    suspend fun getDutyRestrictionPolicySnapshot(): DutyRestrictionPolicyEntity = withContext(Dispatchers.IO) {
        workplaceModeDao.getDutyRestrictionPolicy() ?: DutyRestrictionPolicyEntity()
    }

    /**
     * Admin-only update of Duty Hours Phone Restriction Policy (enable/disable restrictions,
     * shift duration, Festival Mode release behavior, permitted essential phone controls, and bypass defenses).
     */
    suspend fun updateDutyRestrictionPolicy(
        admin: EmployeeEntity,
        updatedPolicy: DutyRestrictionPolicyEntity
    ): Result<DutyRestrictionPolicyEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(
                SecurityException("Only authorized Administrators can modify Duty Hours phone restriction settings.")
            )
        }
        val clampedDuration = updatedPolicy.shiftDurationMinutes.coerceIn(30, 24 * 60)
        val saved = updatedPolicy.copy(
            id = "default",
            shiftDurationMinutes = clampedDuration,
            updatedByCode = admin.employeeCode,
            updatedByName = admin.fullName,
            updatedAt = System.currentTimeMillis()
        )
        workplaceModeDao.upsertDutyRestrictionPolicy(saved)
        val policyCid = admin.companyId.ifBlank { "comp-carelon" }
        operationsSyncRepository?.publishDutyPolicy(
            companyId = policyCid,
            companyCode = resolveCompanyCode(policyCid),
            companyName = admin.companyName.ifBlank { "Carelon" },
            actorCode = admin.employeeCode
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "DUTY_RESTRICTION_POLICY_UPDATED",
                detail = "Restrictions=${if (saved.restrictionsEnabled) "ON" else "OFF"}, ShiftLock=${saved.shiftDurationMinutes}m, " +
                    "FestivalRelease=${saved.releaseOnFestivalMode}, Controls[Data=${saved.allowMobileDataControl}, " +
                    "BT=${saved.allowBluetoothControl}, Airplane=${saved.allowAirplaneModeControl}, Sound=${saved.allowSoundModeControl}, Vol=${saved.allowVolumeControl}].",
                severity = "HIGH"
            )
        )
        Result.success(saved)
    }

    /**
     * Admin-only Remote Emergency Unlock for a staff member's active restricted shift/device.
     * Immediately marks the shift emergency-unlocked so the staff device releases Duty restrictions.
     */
    suspend fun remoteEmergencyUnlockDevice(
        admin: EmployeeEntity,
        targetEmployee: EmployeeEntity,
        reason: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(
                SecurityException("Only authorized Administrators can remotely unlock a restricted device.")
            )
        }
        val cleanReason = reason.trim()
        if (cleanReason.length < 4) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter an emergency unlock reason (at least 4 characters).")
            )
        }
        val activeShift = officeOsDao.getActiveSession(targetEmployee.id)
            ?: return@withContext Result.failure(
                IllegalStateException("${targetEmployee.employeeCode} (${targetEmployee.fullName}) does not have an active locked shift.")
            )

        val now = System.currentTimeMillis()
        officeOsDao.updateAttendance(
            activeShift.copy(
                emergencyUnlocked = true,
                emergencyUnlockReason = "Remote Admin Unlock: $cleanReason",
                remoteUnlockIssuedBy = admin.employeeCode,
                remoteUnlockAt = now
            )
        )
        val unlockCid = targetEmployee.companyId.ifBlank { admin.companyId }.ifBlank { "comp-carelon" }
        val unlockCname = targetEmployee.companyName.ifBlank { admin.companyName }.ifBlank { "Carelon" }
        cloudSyncRepository?.publishAttendanceForCompany(
            companyId = unlockCid,
            companyCode = resolveCompanyCode(unlockCid),
            companyName = unlockCname,
            actorCode = admin.employeeCode
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "REMOTE_EMERGENCY_UNLOCK",
                detail = "Admin ${admin.employeeCode} remotely unlocked ${targetEmployee.employeeCode} (${targetEmployee.fullName}) shift ${activeShift.id.take(8)}. Reason: $cleanReason",
                severity = "CRITICAL"
            )
        )
        Result.success("Remotely unlocked ${targetEmployee.fullName} (${targetEmployee.employeeCode}). Restrictions will release immediately.")
    }

    suspend fun logSecurityBypassEvent(
        actorCode: String,
        action: String,
        detail: String,
        severity: String = "HIGH"
    ) = withContext(Dispatchers.IO) {
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = action,
                detail = detail,
                severity = severity
            )
        )
    }

    /**
     * Company-isolated Festival Theme & Duty/Festival Mode switch with strict 5-point RBAC:
     * - Super Admin can update any company's Festival Theme & Mode.
     * - Company Admin can update ONLY their assigned company AND must hold `FESTIVAL_THEME_MANAGE`.
     * - Updates propagate exclusively to devices belonging to [targetCompanyId]; other companies are untouched.
     */
    suspend fun switchCompanyWorkplaceMode(
        admin: EmployeeEntity,
        targetCompanyId: String,
        targetCompanyName: String,
        targetMode: String,
        festivalEventTitle: String = "",
        festivalThemeKey: String = "DEFAULT"
    ): Result<WorkplaceModeConfigEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCompanyId = targetCompanyId.trim().ifBlank { admin.companyId.ifBlank { "comp-carelon" } }
            val cleanCompanyName = targetCompanyName.trim().ifBlank { admin.companyName.ifBlank { cleanCompanyId } }
            RolePermissionGuard.assertFivePointAccess(
                actor = admin,
                allowedRoles = setOf(UserRole.ADMIN),
                targetCompanyId = cleanCompanyId,
                targetCompanyName = cleanCompanyName,
                requiredPermission = AdminPermission.FESTIVAL_THEME_MANAGE
            )
            val normalizedMode = if (targetMode.equals(WorkplaceMode.FESTIVAL, ignoreCase = true)) {
                WorkplaceMode.FESTIVAL
            } else {
                WorkplaceMode.DUTY
            }
            val cleanThemeKey = if (normalizedMode == WorkplaceMode.FESTIVAL) {
                festivalThemeKey.trim().uppercase(Locale.US).ifBlank { "FESTIVAL_GOLD" }
            } else {
                "DEFAULT"
            }
            val rowId = WorkplaceModeConfigEntity.companyRowId(cleanCompanyId)
            val current = workplaceModeDao.getModeConfigById(rowId)
                ?: workplaceModeDao.getModeConfig()?.copy(id = rowId, companyId = cleanCompanyId, companyName = cleanCompanyName)
                ?: WorkplaceModeConfigEntity(id = rowId, companyId = cleanCompanyId, companyName = cleanCompanyName)
            val updated = current.copy(
                id = rowId,
                companyId = cleanCompanyId,
                companyName = cleanCompanyName,
                activeMode = normalizedMode,
                festivalEventTitle = if (normalizedMode == WorkplaceMode.FESTIVAL) {
                    festivalEventTitle.trim().ifBlank { "$cleanCompanyName Festival & Celebration" }
                } else {
                    ""
                },
                festivalThemeKey = cleanThemeKey,
                updatedByCode = admin.employeeCode,
                updatedByName = admin.fullName,
                updatedAt = System.currentTimeMillis()
            )
            workplaceModeDao.upsertModeConfig(updated)
            if (cloudSyncRepository?.isCloudAuthenticated() == true) {
                val companyCode = enterpriseDao?.findCompanyById(cleanCompanyId)?.companyCode
                    ?.takeIf { it.isNotBlank() }
                    ?: "CARELONDTSS"
                cloudSyncRepository.publishThemeForCompany(updated, companyCode)
            } else {
                cloudSyncRepository?.queuePendingTopic(
                    com.example.data.remote.PendingSyncTopic.THEME,
                    admin.employeeCode
                )
            }
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = admin.employeeCode,
                    action = "COMPANY_WORKPLACE_MODE_SWITCHED",
                    detail = if (normalizedMode == WorkplaceMode.FESTIVAL) {
                        "[$cleanCompanyName] Festival Mode enabled ('${updated.festivalEventTitle}', theme=$cleanThemeKey); isolated strictly to $cleanCompanyId."
                    } else {
                        "[$cleanCompanyName] Duty Mode enabled (Working Hours); isolated strictly to $cleanCompanyId."
                    },
                    severity = "HIGH"
                )
            )
            updated
        }
    }

    /**
     * Admin-only atomic mode switch between DUTY and FESTIVAL.
     * For Company Admins, strictly enforces company scope + `FESTIVAL_THEME_MANAGE` and isolates writes
     * to their assigned company row. For Super Admin, updates the default row and Super Admin's active company row.
     */
    suspend fun switchWorkplaceMode(
        admin: EmployeeEntity,
        targetMode: String,
        festivalEventTitle: String = ""
    ): Result<WorkplaceModeConfigEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(
                SecurityException("Only Administrators can switch Duty Mode and Festival Mode.")
            )
        }
        if (!RolePermissionGuard.isSuperAdmin(admin)) {
            return@withContext switchCompanyWorkplaceMode(
                admin = admin,
                targetCompanyId = admin.companyId,
                targetCompanyName = admin.companyName,
                targetMode = targetMode,
                festivalEventTitle = festivalEventTitle
            )
        }
        val normalizedMode = if (targetMode == WorkplaceMode.FESTIVAL) {
            WorkplaceMode.FESTIVAL
        } else {
            WorkplaceMode.DUTY
        }
        val current = workplaceModeDao.getModeConfig() ?: WorkplaceModeConfigEntity()
        val updated = current.copy(
            activeMode = normalizedMode,
            festivalEventTitle = if (normalizedMode == WorkplaceMode.FESTIVAL) {
                festivalEventTitle.trim().ifBlank { "Company Festival & Celebration" }
            } else {
                ""
            },
            festivalThemeKey = if (normalizedMode == WorkplaceMode.FESTIVAL) "FESTIVAL_GOLD" else "DEFAULT",
            updatedByCode = admin.employeeCode,
            updatedByName = admin.fullName,
            updatedAt = System.currentTimeMillis()
        )
        workplaceModeDao.upsertModeConfig(updated)
        val targetCid = admin.companyId.ifBlank { "comp-carelon" }
        val targetCname = admin.companyName.ifBlank { "Carelon" }
        val companyRowId = WorkplaceModeConfigEntity.companyRowId(targetCid)
        val companyScopedUpdated = updated.copy(
            id = companyRowId,
            companyId = targetCid,
            companyName = targetCname
        )
        workplaceModeDao.upsertModeConfig(companyScopedUpdated)
        if (cloudSyncRepository?.isCloudAuthenticated() == true) {
            cloudSyncRepository.publishThemeForCompany(
                config = companyScopedUpdated,
                companyCode = resolveCompanyCode(targetCid)
            )
        } else {
            cloudSyncRepository?.queuePendingTopic(
                com.example.data.remote.PendingSyncTopic.THEME,
                admin.employeeCode
            )
        }
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "WORKPLACE_MODE_SWITCHED",
                detail = if (normalizedMode == WorkplaceMode.FESTIVAL) {
                    "Festival Mode enabled ('${updated.festivalEventTitle}'); Duty Mode photo collection disabled automatically."
                } else {
                    "Duty Mode enabled (Working Hours); Festival Mode disabled automatically."
                },
                severity = "HIGH"
            )
        )
        Result.success(updated)
    }

    /**
     * Admin-only global switch for Supervisor Duty Photos access.
     */
    suspend fun setGlobalSupervisorDutyPhotoAccess(
        admin: EmployeeEntity,
        enabled: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Administrator access required."))
        }
        val current = workplaceModeDao.getModeConfig() ?: WorkplaceModeConfigEntity()
        val updatedGlobal = current.copy(
            supervisorDutyPhotoAccess = enabled,
            updatedByCode = admin.employeeCode,
            updatedByName = admin.fullName,
            updatedAt = System.currentTimeMillis()
        )
        workplaceModeDao.upsertModeConfig(updatedGlobal)
        val targetCid = admin.companyId.ifBlank { "comp-carelon" }
        val targetCname = admin.companyName.ifBlank { "Carelon" }
        val rowId = WorkplaceModeConfigEntity.companyRowId(targetCid)
        val companyRow = (workplaceModeDao.getModeConfigById(rowId) ?: updatedGlobal).copy(
            id = rowId,
            companyId = targetCid,
            companyName = targetCname,
            supervisorDutyPhotoAccess = enabled,
            updatedByCode = admin.employeeCode,
            updatedByName = admin.fullName,
            updatedAt = updatedGlobal.updatedAt
        )
        workplaceModeDao.upsertModeConfig(companyRow)
        if (cloudSyncRepository?.isCloudAuthenticated() == true) {
            cloudSyncRepository.publishThemeForCompany(companyRow, resolveCompanyCode(targetCid))
        } else {
            cloudSyncRepository?.queuePendingTopic(
                com.example.data.remote.PendingSyncTopic.THEME,
                admin.employeeCode
            )
        }
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "SUPERVISOR_DUTY_PHOTO_POLICY",
                detail = "Global supervisor Duty Photos access set to ${if (enabled) "GRANTED" else "RESTRICTED"}."
            )
        )
        Result.success(
            if (enabled) "Supervisors granted access to Duty Photos."
            else "Global Supervisor Duty Photos access revoked."
        )
    }

    /**
     * Admin-only per-supervisor Duty Photos permission toggle.
     */
    suspend fun setSupervisorDutyPhotoPermission(
        admin: EmployeeEntity,
        supervisor: EmployeeEntity,
        granted: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Administrator access required."))
        }
        officeOsDao.updateSupervisorDutyPhotoPermission(supervisor.id, granted)
        val cid = supervisor.companyId.ifBlank { admin.companyId }.ifBlank { "comp-carelon" }
        val cname = supervisor.companyName.ifBlank { admin.companyName }.ifBlank { "Carelon" }
        cloudSyncRepository?.publishDirectoryForCompany(cid, resolveCompanyCode(cid), cname, admin.employeeCode)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "SUPERVISOR_PHOTO_PERMISSION_UPDATED",
                detail = "${supervisor.employeeCode} (${supervisor.fullName}) Duty Photos access: ${if (granted) "GRANTED" else "REVOKED"}."
            )
        )
        Result.success("${supervisor.fullName}: Duty Photos ${if (granted) "enabled" else "disabled"}.")
    }

    /**
     * Admin-only update of authorized buildings/locations for a Supervisor.
     */
    suspend fun updateSupervisorAuthorizedBuildings(
        admin: EmployeeEntity,
        supervisor: EmployeeEntity,
        authorizedBuildings: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Administrator access required."))
        }
        officeOsDao.updateSupervisorAuthorizedBuildings(supervisor.id, authorizedBuildings.trim())
        val cid = supervisor.companyId.ifBlank { admin.companyId }.ifBlank { "comp-carelon" }
        val cname = supervisor.companyName.ifBlank { admin.companyName }.ifBlank { "Carelon" }
        cloudSyncRepository?.publishDirectoryForCompany(cid, resolveCompanyCode(cid), cname, admin.employeeCode)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "SUPERVISOR_LOCATIONS_UPDATED",
                detail = "${supervisor.employeeCode} authorized locations set to '${authorizedBuildings.trim().ifBlank { "All Sites" }}'."
            )
        )
        Result.success("Updated authorized locations for ${supervisor.fullName}.")
    }

    /**
     * Captures and stores an official work-related Duty Photo into the isolated `duty_photos/`
     * folder. Strictly blocked whenever Festival Mode is active.
     */
    suspend fun captureOfficialDutyPhoto(
        employee: EmployeeEntity,
        sourceUri: Uri,
        siteName: String,
        building: String,
        floorName: String,
        workArea: String,
        activityCategory: String,
        notes: String
    ): Result<DutyPhotoEntity> = withContext(Dispatchers.IO) {
        val config = getModeConfigForCompany(employee.companyId)
        if (!config.isDutyMode) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Duty photo collection is disabled during Festival Mode for ${employee.companyName}. Your personal photos are never collected by KV Workplace."
                )
            )
        }
        if (!employee.isActive) {
            return@withContext Result.failure(
                SecurityException("Inactive staff accounts cannot submit duty photos.")
            )
        }

        val storedPath = PhotoStorageManager.persistDutyPhoto(
            context = context,
            sourceUri = sourceUri,
            employeeCode = employee.employeeCode
        ) ?: return@withContext Result.failure(
            IllegalStateException("Could not save captured duty photo. Please try again.")
        )

        val photo = DutyPhotoEntity(
            companyName = employee.companyName,
            employeeId = employee.id,
            employeeCode = employee.employeeCode,
            employeeName = employee.fullName,
            dateKey = todayDateKey(),
            siteName = siteName.trim().ifBlank { employee.companyName },
            building = building.trim().ifBlank { employee.buildingName },
            floorName = floorName.trim().ifBlank { employee.assignedFloorName },
            workArea = workArea.trim().ifBlank { employee.assignedAreaName },
            activityCategory = activityCategory.trim().ifBlank { "Floor Inspection" },
            notes = notes.trim(),
            filePath = storedPath
        )
        workplaceModeDao.insertDutyPhoto(photo)
        operationsSyncRepository?.publishDutyPhotoWithMedia(
            photo = photo,
            companyId = employee.companyId.ifBlank { null }
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = "DUTY_PHOTO_CAPTURED",
                detail = "${photo.activityCategory} at ${photo.building} • ${photo.floorName} (${photo.siteName})."
            )
        )
        Result.success(photo)
    }

    /**
     * Admin-only removal of a Duty Photo record and file.
     */
    suspend fun deleteDutyPhoto(admin: EmployeeEntity, photo: DutyPhotoEntity): Result<String> =
        withContext(Dispatchers.IO) {
            if (admin.role != UserRole.ADMIN) {
                return@withContext Result.failure(SecurityException("Only Admin can delete Duty Photos."))
            }
            workplaceModeDao.deleteDutyPhotoById(photo.id)
            runCatching { File(photo.filePath).delete() }
            operationsSyncRepository?.deleteCloudDutyPhoto(
                photoId = photo.id,
                companyId = admin.companyId.ifBlank { null }
            )
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = admin.employeeCode,
                    action = "DUTY_PHOTO_DELETED",
                    detail = "Removed duty photo ${photo.id.take(8)} (${photo.employeeCode} • ${photo.dateKey})."
                )
            )
            Result.success("Duty photo removed.")
        }

    suspend fun downloadDutyPhotoToUri(photo: DutyPhotoEntity, destUri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            PhotoStorageManager.saveDutyPhotoToUri(context, photo.filePath, destUri).map { bytes ->
                "Downloaded duty photo (${(bytes / 1024).coerceAtLeast(1)} KB)."
            }
        }

    fun createDutyPhotoShareIntent(photo: DutyPhotoEntity): Intent =
        PhotoStorageManager.createDutyPhotoShareIntent(
            context = context,
            filePath = photo.filePath,
            title = "Duty Photo • ${photo.employeeCode} • ${photo.floorName} (${photo.dateKey})"
        )

    suspend fun logContactCall(
        actorCode: String,
        actorRole: String,
        targetCode: String,
        targetName: String,
        relation: String
    ) = withContext(Dispatchers.IO) {
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "DIRECT_CONTACT_CALL",
                detail = "$actorRole $actorCode initiated phone call to $relation $targetName ($targetCode)."
            )
        )
    }
}
