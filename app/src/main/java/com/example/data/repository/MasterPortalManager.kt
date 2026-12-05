package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.AppNotificationEntity
import com.example.data.local.DailyShiftRosterEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.FeedbackCategory
import com.example.data.local.FeedbackPriority
import com.example.data.local.FeedbackRequestEntity
import com.example.data.local.FeedbackStatus
import com.example.data.local.FloorAssignmentEntity
import com.example.data.local.HousekeepingDao
import com.example.data.local.HousekeepingZoneEntity
import com.example.data.local.MasterOpsDao
import com.example.data.local.OfficeOsDao
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.ShiftContactType
import com.example.data.local.StaffGender
import com.example.data.local.StaffImportHistoryEntity
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorDutyReportStatus
import com.example.data.local.SupervisorShiftReportEntity
import com.example.data.local.SupervisorShiftSlot
import com.example.data.local.SyncState
import com.example.data.local.UserRole
import com.example.device.GeneratedReportFile
import com.example.device.HousekeepingNotificationHelper
import com.example.device.MasterImportRowAction
import com.example.device.MasterStaffExcelEngine
import com.example.device.MasterStaffImportPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class AssignedSupervisorContact(
    val code: String,
    val fullName: String,
    val roleTitle: String,
    val phoneNumber: String,
    val shiftWindow: String,
    val isActive: Boolean
)

data class PriorityContactItem(
    val priorityOrder: Int,
    val preferenceLabel: String,
    val contactType: String,
    val code: String,
    val fullName: String,
    val roleTitle: String,
    val phoneNumber: String,
    val shiftName: String,
    val shiftWindow: String,
    val genderScope: String,
    val dutyStatus: String = SupervisorDutyReportStatus.ON_DUTY,
    val reportedShiftLabel: String = ""
)

data class ShiftCallingPriorityPlan(
    val currentShiftBucket: String,
    val currentShiftDisplay: String,
    val staffGender: String,
    val staffGroupLabel: String,
    val contacts: List<PriorityContactItem>
)

/**
 * Coordinates centralized multi-company Master Staff Sheet Excel Import/Export,
 * Supervisor Daily Shift Roster management, live Assigned Supervisor Contact synchronization,
 * and Staff/Supervisor/Admin Feedback & Change Requests for the backend team.
 */
class MasterPortalManager(
    private val context: Context,
    private val officeOsDao: OfficeOsDao,
    private val housekeepingDao: HousekeepingDao,
    private val masterOpsDao: MasterOpsDao,
    private val secureVault: SecureVault,
    private val cloudSyncRepository: com.example.data.remote.FirestoreCloudSyncRepository? = null,
    private val operationsSyncRepository: com.example.data.remote.CompanyOperationsSyncRepository? = null
) {
    val excelEngine = MasterStaffExcelEngine(context)
    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private suspend fun resolveSyncContext(actor: EmployeeEntity): Triple<String, String, String> {
        val snap = secureVault.getSnapshot()
        val cid = actor.companyId.ifBlank { snap.verifiedCompanyId ?: "comp-carelon" }
        val ccode = snap.verifiedCompanyCode?.takeIf { it.isNotBlank() } ?: "CARELONDTSS"
        val cname = actor.companyName.ifBlank { snap.verifiedCompanyName ?: "Carelon" }
        return Triple(cid, ccode, cname)
    }

    val staffImportHistoryFlow: Flow<List<StaffImportHistoryEntity>> = masterOpsDao.observeStaffImportHistory()
    val dailyShiftRostersFlow: Flow<List<DailyShiftRosterEntity>> = masterOpsDao.observeDailyShiftRosters()
    val feedbackRequestsFlow: Flow<List<FeedbackRequestEntity>> = masterOpsDao.observeFeedbackRequests()

    // ============================================================================================
    // 1. MASTER STAFF SHEET — EXCEL TEMPLATE, EXPORT, PREVIEW & VALIDATED IMPORT
    // ============================================================================================

    suspend fun buildMasterStaffTemplateXlsx(admin: EmployeeEntity): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Administrators can download the Master Staff template."))
        }
        Result.success(excelEngine.buildTemplateXlsxBytes(admin.companyName))
    }

    suspend fun writeMasterStaffTemplateToCache(admin: EmployeeEntity): Result<GeneratedReportFile> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Administrators can download the Master Staff template."))
        }
        Result.success(excelEngine.writeTemplateXlsxToCache(admin.companyName))
    }

    suspend fun buildMasterStaffExportXlsx(admin: EmployeeEntity): Result<ByteArray> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Administrators can export the Master Staff sheet."))
        }
        val companyStaff = officeOsDao.getAllEmployeesSnapshot().filter {
            it.role != UserRole.ADMIN && it.normalizedCompanyKey() == admin.normalizedCompanyKey()
        }
        Result.success(excelEngine.buildMasterStaffXlsxBytes(companyStaff))
    }

    suspend fun writeMasterStaffExportToCache(admin: EmployeeEntity): Result<GeneratedReportFile> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Administrators can export the Master Staff sheet."))
        }
        val companyStaff = officeOsDao.getAllEmployeesSnapshot().filter {
            it.role != UserRole.ADMIN && it.normalizedCompanyKey() == admin.normalizedCompanyKey()
        }
        Result.success(excelEngine.writeExportXlsxToCache(companyStaff))
    }

    fun buildShareIntent(generated: GeneratedReportFile, subject: String): Intent {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            generated.file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = generated.mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun previewMasterStaffImportFromUri(
        admin: EmployeeEntity,
        uri: Uri
    ): Result<MasterStaffImportPreview> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Administrators can import Master Staff sheets."))
        }
        val (fileName, bytes) = excelEngine.readBytesFromUri(uri).getOrElse {
            return@withContext Result.failure(it)
        }
        previewMasterStaffImportBytes(admin, fileName, bytes)
    }

    suspend fun previewMasterStaffImportBytes(
        admin: EmployeeEntity,
        fileName: String,
        fileBytes: ByteArray
    ): Result<MasterStaffImportPreview> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Administrators can import Master Staff sheets."))
        }
        val existing = officeOsDao.getAllEmployeesSnapshot()
        val preview = excelEngine.buildImportPreview(
            fileName = fileName,
            fileBytes = fileBytes,
            existingEmployees = existing,
            adminCompanyName = admin.companyName
        )
        Result.success(preview)
    }

    /**
     * Commits a validated MasterStaffImportPreview:
     * - Existing Employee ID -> Update details
     * - New Employee ID -> Create employee
     * - Inactive status -> Deactivate employee (never delete!)
     * - Missing from Excel -> Preserved untouched
     * - Automatically syncs Supervisor contact numbers & Floor assignments across all portals
     */
    suspend fun confirmMasterStaffImport(
        admin: EmployeeEntity,
        preview: MasterStaffImportPreview,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<StaffImportHistoryEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Administrators can confirm Master Staff imports."))
        }
        if (preview.validItems.isEmpty() && preview.errors.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No staff rows available to import."))
        }

        val existingAll = officeOsDao.getAllEmployeesSnapshot()
        val existingByCode = existingAll.associateBy { it.employeeCode.trim().uppercase(Locale.US) }.toMutableMap()

        var created = 0
        var updated = 0
        var deactivated = 0

        // Pass 1: Process supervisors first so updated supervisor phone numbers immediately propagate to staff in Pass 2
        val orderedItems = preview.validItems.sortedByDescending { it.row.role == UserRole.SUPERVISOR }

        for (item in orderedItems) {
            val row = item.row
            val key = row.employeeCode.trim().uppercase(Locale.US)
            val existing = existingByCode[key]

            val supCode = extractSupervisorCode(row.assignedSupervisor)
            val matchedSupervisor = existingByCode[supCode.uppercase(Locale.US)]
                ?: existingByCode.values.firstOrNull {
                    it.role == UserRole.SUPERVISOR &&
                        (row.assignedSupervisor.contains(it.fullName, ignoreCase = true) ||
                            row.assignedSupervisor.contains(it.employeeCode, ignoreCase = true))
                }

            val resolvedSupervisorPhone = matchedSupervisor?.contactNumber
                ?: existing?.assignedSupervisorPhone
                ?: "+91 9876540101"

            val entity = if (existing == null) {
                created++
                val initialMobilePwd = row.mobileNumber.filter { it.isDigit() }.ifBlank { "KVWork@2026" }
                EmployeeEntity(
                    id = UUID.randomUUID().toString(),
                    employeeCode = row.employeeCode,
                    fullName = row.fullName,
                    department = row.department,
                    designation = row.designation,
                    shiftName = "Morning Shift",
                    shiftStartHour = 7,
                    shiftStartMinute = 0,
                    shiftEndHour = 16,
                    shiftEndMinute = 0,
                    passwordHash = secureVault.hashPassword(initialMobilePwd),
                    role = row.role,
                    isActive = row.isActiveStatus,
                    workProfileRequired = true,
                    syncStatus = SyncState.PENDING,
                    createdAt = nowMillis,
                    companyName = admin.companyName.ifBlank { row.companySite },
                    workLocation = "${row.building} • ${row.floor}",
                    contactNumber = row.mobileNumber,
                    reportingSupervisor = row.assignedSupervisor,
                    buildingName = row.building,
                    assignedFloorName = row.floor,
                    assignedAreaName = "General",
                    assignedSupervisorCode = matchedSupervisor?.employeeCode ?: supCode,
                    assignedSupervisorPhone = resolvedSupervisorPhone,
                    mustChangePassword = true,
                    initialPasswordActive = true
                )
            } else {
                if (item.action == MasterImportRowAction.DEACTIVATE) {
                    deactivated++
                } else {
                    updated++
                }
                existing.copy(
                    fullName = row.fullName,
                    contactNumber = row.mobileNumber,
                    designation = row.designation,
                    department = row.department,
                    companyName = admin.companyName.ifBlank { existing.companyName },
                    workLocation = "${row.building} • ${row.floor}",
                    buildingName = row.building,
                    assignedFloorName = row.floor,
                    reportingSupervisor = row.assignedSupervisor,
                    assignedSupervisorCode = matchedSupervisor?.employeeCode ?: supCode.ifBlank { existing.assignedSupervisorCode },
                    assignedSupervisorPhone = resolvedSupervisorPhone,
                    isActive = row.isActiveStatus,
                    syncStatus = SyncState.PENDING
                )
            }

            officeOsDao.upsertEmployee(entity)
            existingByCode[key] = entity

            // If this row is a Supervisor, sync their updated phone/name to SupervisorDeploymentEntity & all assigned staff
            if (entity.role == UserRole.SUPERVISOR) {
                syncSupervisorContactToDependents(entity, existingByCode.values.toList(), nowMillis)
            } else if (entity.isActive) {
                syncEmployeeFloorAssignment(
                    actor = admin,
                    employee = entity,
                    buildingName = entity.buildingName,
                    floorName = entity.assignedFloorName,
                    workArea = entity.assignedAreaName,
                    shiftName = entity.shiftName,
                    note = "Synced from Master Staff Excel (${preview.fileName})",
                    nowMillis = nowMillis
                )
            } else {
                // Deactivate active floor assignments when employee is marked Inactive
                val activeAssignments = housekeepingDao.getActiveAssignmentsForEmployee(entity.id)
                activeAssignments.forEach { a ->
                    housekeepingDao.upsertAssignment(a.copy(isActive = false, assignmentStatus = "INACTIVE"))
                }
            }
        }

        val history = StaffImportHistoryEntity(
            companyName = admin.companyName,
            fileName = preview.fileName,
            importedByCode = admin.employeeCode,
            totalRows = preview.totalRows,
            createdCount = created,
            updatedCount = updated,
            deactivatedCount = deactivated,
            skippedCount = preview.errors.size,
            errorCount = preview.errors.size,
            errorReportLines = preview.errors.joinToString("\n"),
            importedAt = nowMillis
        )
        masterOpsDao.insertStaffImportHistory(history)

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "MASTER_STAFF_EXCEL_IMPORT",
                detail = "Imported '${preview.fileName}': +$created created, $updated updated, $deactivated deactivated, " +
                    "${preview.errors.size} errors (${preview.preservedMissingStaffCount} existing staff preserved).",
                severity = if (preview.errors.isNotEmpty()) "WARN" else "INFO",
                createdAt = nowMillis
            )
        )
        val (cid, ccode, cname) = resolveSyncContext(admin)
        cloudSyncRepository?.publishDirectoryForCompany(cid, ccode, cname, admin.employeeCode)
        cloudSyncRepository?.publishSupervisorsForCompany(cid, ccode, cname, admin.employeeCode)
        operationsSyncRepository?.publishFloorDeployments(cid, ccode, cname, admin.employeeCode)

        Result.success(history)
    }

    private suspend fun syncSupervisorContactToDependents(
        supervisor: EmployeeEntity,
        allEmployees: List<EmployeeEntity>,
        nowMillis: Long
    ) {
        // 1. Update matching staff records who report to this supervisor so Staff App immediately reflects new phone/name
        val supCodeUpper = supervisor.employeeCode.trim().uppercase(Locale.US)
        allEmployees
            .filter {
                it.role == UserRole.EMPLOYEE &&
                    it.normalizedCompanyKey() == supervisor.normalizedCompanyKey() &&
                    (it.assignedSupervisorCode.trim().equals(supCodeUpper, ignoreCase = true) ||
                        it.reportingSupervisor.contains(supervisor.employeeCode, ignoreCase = true))
            }
            .forEach { staff ->
                officeOsDao.upsertEmployee(
                    staff.copy(
                        reportingSupervisor = "${supervisor.fullName} (${supervisor.employeeCode})",
                        assignedSupervisorCode = supervisor.employeeCode,
                        assignedSupervisorPhone = supervisor.contactNumber,
                        syncStatus = SyncState.PENDING
                    )
                )
            }

        // 2. Also update matching SupervisorDeploymentEntity for shift-wise calling priority & supervisor cards
        val supGender = StaffGender.normalize(supervisor.gender).let {
            if (it == StaffGender.ALL) StaffGender.MALE else it
        }
        val supShiftBucket = normalizeShiftBucket(
            rawShiftName = supervisor.shiftName,
            startHour = supervisor.shiftStartHour,
            nowMillis = nowMillis
        )
        val supWindow = "${supervisor.shiftName} (${"%02d:%02d".format(supervisor.shiftStartHour, supervisor.shiftStartMinute)} – ${"%02d:%02d".format(supervisor.shiftEndHour, supervisor.shiftEndMinute)})"
        officeOsDao.upsertSupervisor(
            SupervisorDeploymentEntity(
                id = "sup-sync-${supervisor.employeeCode.lowercase(Locale.US)}",
                fullName = "${supervisor.fullName} (${supervisor.employeeCode})",
                roleTitle = supervisor.designation.ifBlank { "On-Duty ${StaffGender.supervisorGroupLabel(supGender)}" },
                department = supervisor.department.ifBlank { "Facility Operations" },
                phoneNumber = supervisor.contactNumber,
                shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
                shiftWindow = supWindow,
                isActive = supervisor.isActive,
                updatedAt = nowMillis,
                contactType = ShiftContactType.SUPERVISOR,
                supervisorGender = supGender,
                shiftName = supShiftBucket
            )
        )
    }

    // ============================================================================================
    // 2. SUPERVISOR PORTAL — DAILY SHIFT ROSTER & AUTOMATIC SYNCHRONIZATION
    // ============================================================================================

    suspend fun upsertDailyShiftRoster(
        actor: EmployeeEntity,
        rosterDate: String,
        targetEmployeeId: String,
        buildingName: String,
        floorName: String,
        workArea: String,
        shiftName: String,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        notes: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): Result<DailyShiftRosterEntity> = withContext(Dispatchers.IO) {
        if (actor.role != UserRole.SUPERVISOR && actor.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Supervisors or Administrators can update daily shift rosters."))
        }

        val target = officeOsDao.findEmployeeById(targetEmployeeId)
            ?: return@withContext Result.failure(IllegalArgumentException("Selected employee not found."))

        if (!target.isActive) {
            return@withContext Result.failure(IllegalStateException("Inactive employee '${target.employeeCode}' cannot be assigned to a new shift roster."))
        }
        if (target.normalizedCompanyKey() != actor.normalizedCompanyKey()) {
            return@withContext Result.failure(SecurityException("Cross-company access denied."))
        }

        val cleanBuilding = buildingName.trim().ifBlank { target.buildingName.ifBlank { "Tower A (HQ)" } }
        val cleanFloor = floorName.trim().ifBlank { target.assignedFloorName.ifBlank { "7th Floor" } }
        val cleanArea = workArea.trim().ifBlank { "General" }
        val cleanShift = shiftName.trim().ifBlank { "Morning Shift" }
        val cleanDate = rosterDate.trim().ifBlank { dateKeyFormat.format(Date(nowMillis)) }

        // Enforce Supervisor authorized locations when configured
        if (actor.role == UserRole.SUPERVISOR && actor.authorizedLocationsCsv.isNotBlank()) {
            val allowedTokens = actor.authorizedLocationsCsv.split(",").map { it.trim().lowercase(Locale.US) }.filter { it.isNotBlank() }
            val locationAllowed = allowedTokens.any { token ->
                cleanBuilding.lowercase(Locale.US).contains(token) || cleanFloor.lowercase(Locale.US).contains(token)
            }
            if (!locationAllowed) {
                return@withContext Result.failure(
                    SecurityException("Supervisor ${actor.employeeCode} is not authorized to schedule shifts for $cleanBuilding • $cleanFloor.")
                )
            }
        }

        val existingEntry = masterOpsDao.findRosterEntry(cleanDate, target.id)
        val rosterEntry = DailyShiftRosterEntity(
            id = existingEntry?.id ?: UUID.randomUUID().toString(),
            companyName = actor.companyName,
            rosterDate = cleanDate,
            employeeId = target.id,
            employeeCode = target.employeeCode,
            employeeName = target.fullName,
            buildingName = cleanBuilding,
            floorName = cleanFloor,
            workArea = cleanArea,
            shiftName = cleanShift,
            startHour = startHour.coerceIn(0, 23),
            startMinute = startMinute.coerceIn(0, 59),
            endHour = endHour.coerceIn(0, 23),
            endMinute = endMinute.coerceIn(0, 59),
            notes = notes.trim(),
            updatedByCode = actor.employeeCode,
            updatedByRole = actor.role,
            updatedAt = nowMillis
        )
        masterOpsDao.upsertDailyShiftRoster(rosterEntry)

        // Automatically synchronize EmployeeEntity shift, building, floor, area, and supervisor contact
        val updatedEmployee = target.copy(
            buildingName = cleanBuilding,
            assignedFloorName = cleanFloor,
            assignedAreaName = cleanArea,
            workLocation = "$cleanBuilding • $cleanFloor",
            shiftName = cleanShift,
            shiftStartHour = rosterEntry.startHour,
            shiftStartMinute = rosterEntry.startMinute,
            shiftEndHour = rosterEntry.endHour,
            shiftEndMinute = rosterEntry.endMinute,
            reportingSupervisor = if (actor.role == UserRole.SUPERVISOR) "${actor.fullName} (${actor.employeeCode})" else target.reportingSupervisor,
            assignedSupervisorCode = if (actor.role == UserRole.SUPERVISOR) actor.employeeCode else target.assignedSupervisorCode,
            assignedSupervisorPhone = if (actor.role == UserRole.SUPERVISOR) actor.contactNumber else target.assignedSupervisorPhone,
            syncStatus = SyncState.PENDING
        )
        officeOsDao.upsertEmployee(updatedEmployee)

        // Automatically synchronize FloorAssignmentEntity so Floor Directory & Complaints immediately reflect the roster
        syncEmployeeFloorAssignment(
            actor = actor,
            employee = updatedEmployee,
            buildingName = cleanBuilding,
            floorName = cleanFloor,
            workArea = cleanArea,
            shiftName = "$cleanShift (${rosterEntry.shiftWindowLabel()})",
            note = "Daily shift roster updated for $cleanDate by ${actor.employeeCode}",
            nowMillis = nowMillis
        )

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actor.employeeCode,
                action = "DAILY_SHIFT_ROSTER_UPDATED",
                detail = "Assigned ${target.employeeCode} (${target.fullName}) on $cleanDate to $cleanBuilding • $cleanFloor • $cleanArea ($cleanShift ${rosterEntry.shiftWindowLabel()}).",
                severity = "INFO",
                createdAt = nowMillis
            )
        )
        val (cid, ccode, cname) = resolveSyncContext(actor)
        operationsSyncRepository?.publishWeeklyRosters(cid, ccode, cname, actor.employeeCode)
        operationsSyncRepository?.publishFloorDeployments(cid, ccode, cname, actor.employeeCode)
        cloudSyncRepository?.publishDirectoryForCompany(cid, ccode, cname, actor.employeeCode)

        Result.success(rosterEntry)
    }

    private suspend fun syncEmployeeFloorAssignment(
        actor: EmployeeEntity,
        employee: EmployeeEntity,
        buildingName: String,
        floorName: String,
        workArea: String,
        shiftName: String,
        note: String,
        nowMillis: Long
    ) {
        val allZones = housekeepingDao.getAllZonesSnapshot()
        var matchedZone = allZones.firstOrNull {
            it.building.equals(buildingName, ignoreCase = true) &&
                it.floorName.equals(floorName, ignoreCase = true) &&
                (it.areaName.equals(workArea, ignoreCase = true) || it.areaType.equals(workArea, ignoreCase = true))
        } ?: allZones.firstOrNull {
            it.floorName.equals(floorName, ignoreCase = true) &&
                (it.areaName.contains(workArea, ignoreCase = true) || it.areaType.equals(workArea, ignoreCase = true))
        }

        if (matchedZone == null) {
            val qr = "KV-${buildingName.take(3).uppercase(Locale.US)}-${floorName.filter { it.isLetterOrDigit() }.take(4).uppercase(Locale.US)}-${workArea.filter { it.isLetterOrDigit() }.take(4).uppercase(Locale.US)}"
            matchedZone = HousekeepingZoneEntity(
                id = "zone-sync-${qr.lowercase(Locale.US)}",
                qrCode = qr,
                building = buildingName,
                floorName = floorName,
                wing = "Central",
                areaType = workArea,
                areaName = workArea,
                isActive = true
            )
            housekeepingDao.upsertZone(matchedZone)
        }

        // Deactivate previous active assignments for this employee so the floor directory has zero duplicates
        val prevAssignments = housekeepingDao.getActiveAssignmentsForEmployee(employee.id)
        prevAssignments.forEach { old ->
            housekeepingDao.upsertAssignment(old.copy(isActive = false, assignmentStatus = "TRANSFERRED"))
        }

        housekeepingDao.upsertAssignment(
            FloorAssignmentEntity(
                id = UUID.randomUUID().toString(),
                zoneId = matchedZone.id,
                qrCode = matchedZone.qrCode,
                building = buildingName,
                floorName = floorName,
                wing = matchedZone.wing,
                areaName = workArea,
                employeeId = employee.id,
                employeeCode = employee.employeeCode,
                employeeName = employee.fullName,
                scheduleType = "DAILY",
                shiftName = shiftName,
                assignedByCode = actor.employeeCode,
                assignedByRole = actor.role,
                effectiveDateKey = dateKeyFormat.format(Date(nowMillis)),
                assignedAt = nowMillis,
                isActive = true,
                assignmentStatus = "ASSIGNED",
                reassignmentNote = note,
                syncStatus = SyncState.PENDING
            )
        )
    }

    // ============================================================================================
    // 3. CALLING PRIORITY – SHIFT-WISE CONTACTS & GENDER-MATCHED SUPERVISOR RESOLVER
    //    Priority 1: Current Shift Mobile
    //    Priority 2 (Ladies Staff): On-Duty Ladies Supervisor ONLY
    //    Priority 2 (Gents Staff):  On-Duty Gents Supervisor ONLY
    // ============================================================================================

    fun normalizeShiftBucket(
        rawShiftName: String?,
        startHour: Int? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val text = rawShiftName?.trim()?.lowercase(Locale.US).orEmpty()
        return when {
            text.contains("night") || text.contains("shift 3") || text.contains("shift c") || text.contains("third") ->
                "Night Shift"
            text.contains("afternoon") || text.contains("evening") || text.contains("shift 2") || text.contains("shift b") || text.contains("second") ->
                "Afternoon Shift"
            text.contains("morning") || text.contains("day") || text.contains("general") || text.contains("shift 1") || text.contains("shift a") || text.contains("first") ->
                "Morning Shift"
            startHour != null -> when {
                startHour in 13..20 -> "Afternoon Shift"
                startHour >= 21 || startHour < 5 -> "Night Shift"
                else -> "Morning Shift"
            }
            else -> {
                val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
                val hour = cal.get(Calendar.HOUR_OF_DAY)
                when {
                    hour in 14..21 -> "Afternoon Shift"
                    hour >= 22 || hour < 6 -> "Night Shift"
                    else -> "Morning Shift"
                }
            }
        }
    }

    fun resolveShiftWiseCallingPriority(
        staff: EmployeeEntity,
        allEmployees: List<EmployeeEntity>,
        supervisorDeployments: List<SupervisorDeploymentEntity>,
        dailyRosters: List<DailyShiftRosterEntity> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
        supervisorShiftReports: List<SupervisorShiftReportEntity> = emptyList()
    ): ShiftCallingPriorityPlan {
        val companyKey = staff.normalizedCompanyKey()
        val companyId = staff.companyId.trim()
        val todayKey = dateKeyFormat.format(Date(nowMillis))
        val todayRoster = dailyRosters.firstOrNull {
            it.employeeId == staff.id && it.rosterDate == todayKey
        } ?: dailyRosters
            .filter { it.employeeId == staff.id }
            .maxByOrNull { it.updatedAt }

        val effectiveShiftName = todayRoster?.shiftName?.takeIf { it.isNotBlank() } ?: staff.shiftName
        val effectiveStartHour = todayRoster?.startHour ?: staff.shiftStartHour
        val currentShiftBucket = normalizeShiftBucket(
            rawShiftName = effectiveShiftName,
            startHour = effectiveStartHour,
            nowMillis = nowMillis
        )
        val currentShiftDisplay = todayRoster?.let { "${it.shiftName} (${it.shiftWindowLabel()})" }
            ?: staff.shiftName.ifBlank { currentShiftBucket }

        val requiredGender = StaffGender.normalize(staff.gender).let {
            if (it == StaffGender.ALL) StaffGender.MALE else it
        }
        val staffGroupLabel = StaffGender.staffGroupLabel(requiredGender)

        // Company-scoped active deployments (Shift Mobile Numbers + Supervisor Deployments)
        val activeDeployments = supervisorDeployments.filter { dep ->
            dep.isActive && (
                companyId.isBlank() ||
                    dep.companyId.isBlank() ||
                    dep.companyId.equals(companyId, ignoreCase = true)
                )
        }
        val priorityContacts = mutableListOf<PriorityContactItem>()
        var nextPriority = 1

        // PRIORITY 1 (MANDATORY FOR ALL STAFF REGARDLESS OF GENDER):
        // Display ALL active Shift Mobile Numbers in configured priority order BEFORE any individual supervisor.
        val activeShiftMobiles = activeDeployments
            .filter { it.contactType == ShiftContactType.SHIFT_MOBILE }
            .sortedWith(
                compareBy<SupervisorDeploymentEntity>(
                    {
                        if (normalizeShiftBucket(it.shiftName, nowMillis = nowMillis)
                                .equals(currentShiftBucket, ignoreCase = true)
                        ) 0 else 1
                    },
                    { it.priorityOrder },
                    { it.fullName.lowercase(Locale.US) }
                )
            )

        activeShiftMobiles.forEachIndexed { idx, shiftMobile ->
            priorityContacts += PriorityContactItem(
                priorityOrder = nextPriority++,
                preferenceLabel = if (idx == 0) {
                    "Priority 1 • Official Shift Mobile"
                } else {
                    "Priority 1.${idx + 1} • Shift Mobile"
                },
                contactType = ShiftContactType.SHIFT_MOBILE,
                code = "SHIFT-MOB-${idx + 1}",
                fullName = shiftMobile.fullName,
                roleTitle = shiftMobile.operationalPurpose.ifBlank {
                    shiftMobile.roleTitle.ifBlank { "Official Shift Mobile" }
                },
                phoneNumber = shiftMobile.phoneNumber,
                shiftName = shiftMobile.shiftName.ifBlank { currentShiftBucket },
                shiftWindow = shiftMobile.shiftWindow,
                genderScope = StaffGender.ALL,
                dutyStatus = SupervisorDutyReportStatus.ON_DUTY,
                reportedShiftLabel = shiftMobile.shiftName.ifBlank { currentShiftBucket }
            )
        }

        // PRIORITY 2: COMMON SUPERVISOR RESPONSIBILITY (no permanent staff-to-supervisor binding).
        // Show available on-duty supervisors for this company:
        //  - Female staff: Female on-duty supervisors FIRST, then other authorized on-duty supervisors as alternatives.
        //  - Male staff:   Male on-duty supervisors FIRST, then other authorized on-duty supervisors as alternatives.
        val todayOnDutyReportsBySupId = supervisorShiftReports
            .filter {
                it.status == SupervisorDutyReportStatus.ON_DUTY &&
                    (companyId.isBlank() || it.companyId.equals(companyId, ignoreCase = true))
            }
            .associateBy { it.supervisorId }
        val todayOnDutyReportsByCode = supervisorShiftReports
            .filter {
                it.status == SupervisorDutyReportStatus.ON_DUTY &&
                    (companyId.isBlank() || it.companyId.equals(companyId, ignoreCase = true))
            }
            .associateBy { it.supervisorCode.uppercase(Locale.US) }

        val companySupervisors = allEmployees.filter {
            it.role == UserRole.SUPERVISOR &&
                it.isActive &&
                (it.normalizedCompanyKey() == companyKey ||
                    (companyId.isNotBlank() && it.companyId.equals(companyId, ignoreCase = true)))
        }

        data class SupervisorCandidate(
            val code: String,
            val fullName: String,
            val roleTitle: String,
            val phoneNumber: String,
            val shiftName: String,
            val shiftWindow: String,
            val gender: String,
            val dutyStatus: String,
            val hasOnDutyReport: Boolean,
            val matchesCurrentShift: Boolean
        )

        val candidates = mutableListOf<SupervisorCandidate>()
        val addedSupCodes = mutableSetOf<String>()

        companySupervisors.forEach { sup ->
            val supGender = StaffGender.normalize(sup.gender)
            val activeReport = todayOnDutyReportsBySupId[sup.id]
                ?: todayOnDutyReportsByCode[sup.employeeCode.uppercase(Locale.US)]
            val reportedShift = activeReport?.reportedShiftName?.ifBlank { currentShiftBucket }
                ?: sup.shiftName.ifBlank { currentShiftBucket }
            val dutyStatus = activeReport?.status ?: SupervisorDutyReportStatus.ON_DUTY
            val window = "${sup.shiftName} (${"%02d:%02d".format(sup.shiftStartHour, sup.shiftStartMinute)} – ${"%02d:%02d".format(sup.shiftEndHour, sup.shiftEndMinute)})"
            val matchesShift = normalizeShiftBucket(reportedShift, sup.shiftStartHour, nowMillis)
                .equals(currentShiftBucket, ignoreCase = true)
            candidates += SupervisorCandidate(
                code = sup.employeeCode,
                fullName = "${sup.fullName} (${sup.employeeCode})",
                roleTitle = sup.designation.ifBlank { "On-Duty Supervisor" },
                phoneNumber = sup.contactNumber,
                shiftName = reportedShift,
                shiftWindow = window,
                gender = supGender,
                dutyStatus = dutyStatus,
                hasOnDutyReport = activeReport != null,
                matchesCurrentShift = matchesShift
            )
            addedSupCodes += sup.employeeCode.uppercase(Locale.US)
        }

        // Also include any active shift-wise supervisor deployment contacts not already represented by EmployeeEntity
        activeDeployments
            .filter { it.contactType == ShiftContactType.SUPERVISOR }
            .filter { dep ->
                val code = extractSupervisorCode(dep.fullName).uppercase(Locale.US)
                code.isBlank() || code !in addedSupCodes
            }
            .forEach { dep ->
                val depGender = StaffGender.normalize(dep.supervisorGender)
                val code = extractSupervisorCode(dep.fullName).ifBlank { dep.id.take(8).uppercase(Locale.US) }
                val activeReport = todayOnDutyReportsByCode[code.uppercase(Locale.US)]
                val reportedShift = activeReport?.reportedShiftName?.ifBlank { dep.shiftName }
                    ?: dep.shiftName.ifBlank { currentShiftBucket }
                val matchesShift = normalizeShiftBucket(reportedShift, nowMillis = nowMillis)
                    .equals(currentShiftBucket, ignoreCase = true)
                candidates += SupervisorCandidate(
                    code = code,
                    fullName = dep.fullName,
                    roleTitle = dep.roleTitle.ifBlank { "On-Duty Supervisor" },
                    phoneNumber = dep.phoneNumber,
                    shiftName = reportedShift,
                    shiftWindow = dep.shiftWindow,
                    gender = depGender,
                    dutyStatus = activeReport?.status ?: SupervisorDutyReportStatus.ON_DUTY,
                    hasOnDutyReport = activeReport != null,
                    matchesCurrentShift = matchesShift
                )
            }

        // Rank: (1) Preferred gender first, (2) On-duty report + current shift, (3) Current shift match, (4) On-duty report, (5) Name
        val rankedCandidates = candidates.sortedWith(
            compareBy<SupervisorCandidate>(
                { if (it.gender == requiredGender) 0 else 1 },
                {
                    when {
                        it.hasOnDutyReport && it.matchesCurrentShift -> 0
                        it.matchesCurrentShift -> 1
                        it.hasOnDutyReport -> 2
                        else -> 3
                    }
                },
                { it.fullName.lowercase(Locale.US) }
            )
        )

        rankedCandidates.forEach { candidate ->
            val isPreferredGender = candidate.gender == requiredGender
            val label = if (isPreferredGender) {
                if (requiredGender == StaffGender.FEMALE) {
                    "Priority 2 • On-Duty Female Supervisor"
                } else {
                    "Priority 2 • On-Duty Male Supervisor"
                }
            } else {
                "Alternative • Authorized On-Duty Supervisor"
            }
            priorityContacts += PriorityContactItem(
                priorityOrder = nextPriority++,
                preferenceLabel = label,
                contactType = ShiftContactType.SUPERVISOR,
                code = candidate.code,
                fullName = candidate.fullName,
                roleTitle = candidate.roleTitle,
                phoneNumber = candidate.phoneNumber,
                shiftName = candidate.shiftName,
                shiftWindow = candidate.shiftWindow,
                genderScope = candidate.gender,
                dutyStatus = candidate.dutyStatus,
                reportedShiftLabel = candidate.shiftName
            )
        }

        return ShiftCallingPriorityPlan(
            currentShiftBucket = currentShiftBucket,
            currentShiftDisplay = currentShiftDisplay,
            staffGender = requiredGender,
            staffGroupLabel = staffGroupLabel,
            contacts = priorityContacts.sortedBy { it.priorityOrder }
        )
    }

    fun resolveAssignedSupervisor(
        staff: EmployeeEntity,
        allEmployees: List<EmployeeEntity>,
        supervisorDeployments: List<SupervisorDeploymentEntity>,
        dailyRosters: List<DailyShiftRosterEntity> = emptyList(),
        nowMillis: Long = System.currentTimeMillis()
    ): AssignedSupervisorContact {
        val priorityPlan = resolveShiftWiseCallingPriority(
            staff = staff,
            allEmployees = allEmployees,
            supervisorDeployments = supervisorDeployments,
            dailyRosters = dailyRosters,
            nowMillis = nowMillis
        )
        val genderSup = priorityPlan.contacts.firstOrNull { it.contactType == ShiftContactType.SUPERVISOR }
        if (genderSup != null) {
            return AssignedSupervisorContact(
                code = genderSup.code,
                fullName = genderSup.fullName.substringBefore(" (").trim().ifBlank { genderSup.fullName },
                roleTitle = genderSup.roleTitle,
                phoneNumber = genderSup.phoneNumber,
                shiftWindow = genderSup.shiftWindow,
                isActive = true
            )
        }

        val supCode = staff.assignedSupervisorCode.trim().ifBlank { extractSupervisorCode(staff.reportingSupervisor) }
        return AssignedSupervisorContact(
            code = supCode.ifBlank { "SUP-101" },
            fullName = staff.reportingSupervisor.ifBlank { "Assigned Supervisor" },
            roleTitle = "Floor Supervisor",
            phoneNumber = staff.assignedSupervisorPhone.ifBlank { "+91 9876540101" },
            shiftWindow = "On Duty",
            isActive = true
        )
    }

    // ============================================================================================
    // 4. FEEDBACK & CHANGE REQUESTS (STAFF, SUPERVISOR & ADMIN -> BACKEND TEAM)
    // ============================================================================================

    suspend fun submitFeedbackRequest(
        actor: EmployeeEntity,
        category: String,
        priority: String,
        title: String,
        description: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<FeedbackRequestEntity> = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanDesc = description.trim()
        if (cleanTitle.length < 3) {
            return@withContext Result.failure(IllegalArgumentException("Enter a short summary title (at least 3 characters)."))
        }
        if (cleanDesc.length < 8) {
            return@withContext Result.failure(IllegalArgumentException("Describe the requested change or feedback clearly (at least 8 characters)."))
        }

        val count = masterOpsDao.countFeedbackRequests() + 1
        val ticketCode = "FDB-${1000 + count}"
        val safeCategory = if (category in FeedbackCategory.all) category else FeedbackCategory.all.first()
        val safePriority = if (priority in FeedbackPriority.all) priority else FeedbackPriority.MEDIUM

        val request = FeedbackRequestEntity(
            ticketCode = ticketCode,
            companyName = actor.companyName,
            submittedById = actor.id,
            submittedByCode = actor.employeeCode,
            submittedByName = actor.fullName,
            submittedByRole = actor.role,
            category = safeCategory,
            priority = safePriority,
            title = cleanTitle,
            description = cleanDesc,
            status = FeedbackStatus.OPEN,
            backendTeamResponse = "",
            createdAt = nowMillis,
            updatedAt = nowMillis
        )
        masterOpsDao.upsertFeedbackRequest(request)

        // Notify Admin / Backend Team queue immediately
        masterOpsDao.insertNotification(
            AppNotificationEntity(
                targetRole = UserRole.ADMIN,
                title = "New Feedback Request • $ticketCode",
                message = "${actor.fullName} (${actor.role}) submitted [$safeCategory / $safePriority]: $cleanTitle",
                soundEnabled = true,
                createdAt = nowMillis
            )
        )
        HousekeepingNotificationHelper.notifyEvent(
            context = context,
            title = "Feedback Submitted • $ticketCode",
            message = "$cleanTitle (${actor.role})",
            openWorkLauncher = false
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actor.employeeCode,
                action = "FEEDBACK_REQUEST_SUBMITTED",
                detail = "$ticketCode [$safeCategory/$safePriority] by ${actor.role} (${actor.employeeCode}): $cleanTitle",
                severity = "INFO",
                createdAt = nowMillis
            )
        )
        operationsSyncRepository?.submitStaffRequest(
            employee = actor,
            requestType = com.example.data.remote.StaffRequestType.FEEDBACK,
            title = cleanTitle,
            reason = cleanDesc,
            category = safeCategory,
            priority = safePriority,
            explicitRequestId = request.id,
            explicitTicketCode = ticketCode
        )

        Result.success(request)
    }

    suspend fun updateFeedbackRequest(
        admin: EmployeeEntity,
        requestId: String,
        newStatus: String,
        backendTeamResponse: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<FeedbackRequestEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Administrators / Backend Team can update feedback ticket status."))
        }
        val existing = masterOpsDao.findFeedbackById(requestId)
            ?: return@withContext Result.failure(IllegalArgumentException("Feedback request not found."))
        if (existing.companyName.trim().lowercase(Locale.US) != admin.normalizedCompanyKey()) {
            return@withContext Result.failure(SecurityException("Cross-company feedback access denied."))
        }
        val safeStatus = if (newStatus in FeedbackStatus.all) newStatus else existing.status
        val updated = existing.copy(
            status = safeStatus,
            backendTeamResponse = backendTeamResponse.trim(),
            updatedByCode = admin.employeeCode,
            updatedAt = nowMillis
        )
        masterOpsDao.upsertFeedbackRequest(updated)
        val mappedCloudStatus = when (safeStatus) {
            FeedbackStatus.COMPLETED -> com.example.data.remote.StaffRequestStatus.APPROVED
            FeedbackStatus.DECLINED -> com.example.data.remote.StaffRequestStatus.REJECTED
            else -> com.example.data.remote.StaffRequestStatus.CLARIFICATION_REQUIRED
        }
        operationsSyncRepository?.decideStaffRequest(
            approver = admin,
            requestId = updated.id,
            newStatus = mappedCloudStatus,
            remarks = updated.backendTeamResponse.ifBlank { "Status updated to $safeStatus" }
        )

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "FEEDBACK_REQUEST_UPDATED",
                detail = "${updated.ticketCode} marked $safeStatus. Response: ${updated.backendTeamResponse}",
                severity = "INFO",
                createdAt = nowMillis
            )
        )
        Result.success(updated)
    }

    fun filterVisibleFeedback(
        actor: EmployeeEntity,
        allRequests: List<FeedbackRequestEntity>
    ): List<FeedbackRequestEntity> {
        val companyKey = actor.normalizedCompanyKey()
        return allRequests.filter { req ->
            val sameCompany = req.companyName.trim().lowercase(Locale.US) == companyKey
            when (actor.role) {
                UserRole.ADMIN -> sameCompany
                UserRole.SUPERVISOR -> sameCompany && (req.submittedById == actor.id || req.submittedByRole == UserRole.EMPLOYEE)
                else -> req.submittedById == actor.id
            }
        }
    }

    private fun extractSupervisorCode(label: String): String {
        val regex = Regex("""\b(SUP[-_ ]?\d+|EMP[-_ ]?\d+|KV[-_ ]?\d+)\b""", RegexOption.IGNORE_CASE)
        return regex.find(label)?.value?.replace(" ", "")?.uppercase(Locale.US) ?: "SUP-101"
    }
}
