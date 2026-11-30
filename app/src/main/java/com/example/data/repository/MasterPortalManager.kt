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
    val genderScope: String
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
    private val secureVault: SecureVault
) {
    val excelEngine = MasterStaffExcelEngine(context)
    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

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
        nowMillis: Long = System.currentTimeMillis()
    ): ShiftCallingPriorityPlan {
        val companyKey = staff.normalizedCompanyKey()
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
        val activeDeployments = supervisorDeployments.filter { it.isActive }
        val priorityContacts = mutableListOf<PriorityContactItem>()

        // 1st Preference: Current Shift Mobile
        val shiftMobile = activeDeployments.firstOrNull {
            it.contactType == ShiftContactType.SHIFT_MOBILE &&
                normalizeShiftBucket(it.shiftName, nowMillis = nowMillis).equals(currentShiftBucket, ignoreCase = true)
        } ?: activeDeployments.firstOrNull {
            it.contactType == ShiftContactType.SHIFT_MOBILE
        }

        if (shiftMobile != null) {
            priorityContacts += PriorityContactItem(
                priorityOrder = 1,
                preferenceLabel = "1st Preference • Shift Mobile",
                contactType = ShiftContactType.SHIFT_MOBILE,
                code = "SHIFT-MOB",
                fullName = shiftMobile.fullName,
                roleTitle = shiftMobile.roleTitle.ifBlank { "Current Shift Mobile" },
                phoneNumber = shiftMobile.phoneNumber,
                shiftName = currentShiftBucket,
                shiftWindow = shiftMobile.shiftWindow,
                genderScope = StaffGender.ALL
            )
        }

        // 2nd Preference: Strictly Gender-Matched On-Duty Supervisor for Current Shift
        val supPreferenceLabel = if (requiredGender == StaffGender.FEMALE) {
            "2nd Preference • On-Duty Ladies Supervisor"
        } else {
            "2nd Preference • On-Duty Gents Supervisor"
        }
        val supCode = staff.assignedSupervisorCode.trim().ifBlank { extractSupervisorCode(staff.reportingSupervisor) }

        val genderMatchedSupEmployees = allEmployees.filter {
            it.role == UserRole.SUPERVISOR &&
                it.isActive &&
                it.normalizedCompanyKey() == companyKey &&
                StaffGender.normalize(it.gender) == requiredGender
        }

        // Prefer a live active EmployeeEntity supervisor matching BOTH gender AND current shift
        val shiftMatchedSupEmployees = genderMatchedSupEmployees.filter {
            normalizeShiftBucket(it.shiftName, it.shiftStartHour, nowMillis).equals(currentShiftBucket, ignoreCase = true)
        }
        val liveSupEmployee = shiftMatchedSupEmployees.firstOrNull {
            it.employeeCode.equals(supCode, ignoreCase = true)
        } ?: shiftMatchedSupEmployees.firstOrNull()

        // Also check shift-wise supervisor deployment matching BOTH gender AND current shift
        val shiftMatchedDeployment = activeDeployments.firstOrNull {
            it.contactType == ShiftContactType.SUPERVISOR &&
                StaffGender.normalize(it.supervisorGender) == requiredGender &&
                normalizeShiftBucket(it.shiftName, nowMillis = nowMillis).equals(currentShiftBucket, ignoreCase = true)
        }

        when {
            liveSupEmployee != null -> {
                val window = "${liveSupEmployee.shiftName} (${"%02d:%02d".format(liveSupEmployee.shiftStartHour, liveSupEmployee.shiftStartMinute)} – ${"%02d:%02d".format(liveSupEmployee.shiftEndHour, liveSupEmployee.shiftEndMinute)})"
                priorityContacts += PriorityContactItem(
                    priorityOrder = 2,
                    preferenceLabel = supPreferenceLabel,
                    contactType = ShiftContactType.SUPERVISOR,
                    code = liveSupEmployee.employeeCode,
                    fullName = "${liveSupEmployee.fullName} (${liveSupEmployee.employeeCode})",
                    roleTitle = if (requiredGender == StaffGender.FEMALE) {
                        "On-Duty Ladies Supervisor"
                    } else {
                        "On-Duty Gents Supervisor"
                    },
                    phoneNumber = liveSupEmployee.contactNumber,
                    shiftName = currentShiftBucket,
                    shiftWindow = window,
                    genderScope = requiredGender
                )
            }

            shiftMatchedDeployment != null -> {
                priorityContacts += PriorityContactItem(
                    priorityOrder = 2,
                    preferenceLabel = supPreferenceLabel,
                    contactType = ShiftContactType.SUPERVISOR,
                    code = extractSupervisorCode(shiftMatchedDeployment.fullName),
                    fullName = shiftMatchedDeployment.fullName,
                    roleTitle = shiftMatchedDeployment.roleTitle.ifBlank {
                        "On-Duty ${StaffGender.supervisorGroupLabel(requiredGender)}"
                    },
                    phoneNumber = shiftMatchedDeployment.phoneNumber,
                    shiftName = currentShiftBucket,
                    shiftWindow = shiftMatchedDeployment.shiftWindow,
                    genderScope = requiredGender
                )
            }

            else -> {
                // Fallback strictly within the SAME gender (never show opposite-gender supervisor!)
                val fallbackSupEmployee = genderMatchedSupEmployees.firstOrNull()
                val fallbackDeployment = activeDeployments.firstOrNull {
                    it.contactType == ShiftContactType.SUPERVISOR &&
                        StaffGender.normalize(it.supervisorGender) == requiredGender
                }
                when {
                    fallbackSupEmployee != null -> {
                        val window = "${fallbackSupEmployee.shiftName} (${"%02d:%02d".format(fallbackSupEmployee.shiftStartHour, fallbackSupEmployee.shiftStartMinute)} – ${"%02d:%02d".format(fallbackSupEmployee.shiftEndHour, fallbackSupEmployee.shiftEndMinute)})"
                        priorityContacts += PriorityContactItem(
                            priorityOrder = 2,
                            preferenceLabel = supPreferenceLabel,
                            contactType = ShiftContactType.SUPERVISOR,
                            code = fallbackSupEmployee.employeeCode,
                            fullName = "${fallbackSupEmployee.fullName} (${fallbackSupEmployee.employeeCode})",
                            roleTitle = "On-Duty ${StaffGender.supervisorGroupLabel(requiredGender)}",
                            phoneNumber = fallbackSupEmployee.contactNumber,
                            shiftName = currentShiftBucket,
                            shiftWindow = window,
                            genderScope = requiredGender
                        )
                    }
                    fallbackDeployment != null -> {
                        priorityContacts += PriorityContactItem(
                            priorityOrder = 2,
                            preferenceLabel = supPreferenceLabel,
                            contactType = ShiftContactType.SUPERVISOR,
                            code = extractSupervisorCode(fallbackDeployment.fullName),
                            fullName = fallbackDeployment.fullName,
                            roleTitle = fallbackDeployment.roleTitle,
                            phoneNumber = fallbackDeployment.phoneNumber,
                            shiftName = currentShiftBucket,
                            shiftWindow = fallbackDeployment.shiftWindow,
                            genderScope = requiredGender
                        )
                    }
                }
            }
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
