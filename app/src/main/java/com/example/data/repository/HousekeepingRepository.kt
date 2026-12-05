package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.AssignmentSchedule
import com.example.data.local.AssignmentStatus
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintPriority
import com.example.data.local.ComplaintStatus
import com.example.data.local.EmployeeEntity
import com.example.data.local.FloorAssignmentEntity
import com.example.data.local.HousekeepingCatalog
import com.example.data.local.HousekeepingDao
import com.example.data.local.HousekeepingZoneEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.QrScanLogEntity
import com.example.data.local.QrScanType
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.SyncState
import com.example.data.local.UserRole
import com.example.device.BulkQrImportPreview
import com.example.device.GeneratedReportFile
import com.example.device.HousekeepingNotificationHelper
import com.example.device.HousekeepingPdfExporter
import com.example.device.LocationEngine
import com.example.device.QrBulkExporter
import com.example.device.QrBulkImportEngine
import com.example.device.QrCodeEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed class QrScanOutcome {
    data class Success(val scan: QrScanLogEntity, val message: String) : QrScanOutcome()
    data class UnauthorizedWarning(val scan: QrScanLogEntity, val message: String) : QrScanOutcome()
    data class Rejected(val message: String) : QrScanOutcome()
}

/**
 * Domain Repository for Housekeeping Operations Management:
 *  - Location QR Zones & Anti-Spoof Signature Verification
 *  - Floor-Wise Staff Assignments & Reassignment History
 *  - QR Check-In / Check-Out Attendance Tracking with Duplicate Guard
 *  - Supervisor Walkthrough Complaints with Auto-Assignment, Photos & Verification Workflow
 *  - Multi-page PDF & Extended Excel Reports + Audit Trail
 */
class HousekeepingRepository(
    private val context: Context,
    private val officeOsDao: OfficeOsDao,
    private val housekeepingDao: HousekeepingDao,
    private val secureVault: SecureVault,
    private val locationEngine: LocationEngine,
    private val pdfExporter: HousekeepingPdfExporter,
    private val cloudSyncRepository: com.example.data.remote.FirestoreCloudSyncRepository? = null,
    private val operationsSyncRepository: com.example.data.remote.CompanyOperationsSyncRepository? = null
) {
    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val qrBulkExporter = QrBulkExporter(context)

    private suspend fun syncDirectoryForCompany(employee: EmployeeEntity?, actorCode: String) {
        val snap = secureVault.getSnapshot()
        val cid = employee?.companyId?.takeIf { it.isNotBlank() } ?: snap.verifiedCompanyId ?: "comp-carelon"
        val ccode = snap.verifiedCompanyCode?.takeIf { it.isNotBlank() } ?: "CARELONDTSS"
        val cname = employee?.companyName?.takeIf { it.isNotBlank() } ?: snap.verifiedCompanyName ?: "Carelon"
        cloudSyncRepository?.publishDirectoryForCompany(cid, ccode, cname, actorCode)
    }

    val allZonesFlow: Flow<List<HousekeepingZoneEntity>> = housekeepingDao.observeAllZones()
    val allAssignmentsFlow: Flow<List<FloorAssignmentEntity>> = housekeepingDao.observeAllAssignments()
    val allQrScansFlow: Flow<List<QrScanLogEntity>> = housekeepingDao.observeAllQrScans()
    val allComplaintsFlow: Flow<List<CleaningComplaintEntity>> = housekeepingDao.observeAllComplaints()

    fun observeEmployeeQrScans(employeeId: String): Flow<List<QrScanLogEntity>> =
        housekeepingDao.observeEmployeeQrScans(employeeId)

    fun observeEmployeeComplaints(employeeId: String): Flow<List<CleaningComplaintEntity>> =
        housekeepingDao.observeEmployeeComplaints(employeeId)

    suspend fun ensureBootstrapHousekeepingData() = withContext(Dispatchers.IO) {
        // Ensure dedicated Supervisor account and EMP001..EMP007 housekeeping roster exist
        if (officeOsDao.findEmployeeByCode("SUP-101") == null) {
            officeOsDao.upsertEmployee(
                EmployeeEntity(
                    id = "emp-sup-101",
                    employeeCode = "SUP-101",
                    fullName = "Rajesh Verma",
                    department = "Facility & Housekeeping",
                    designation = "Floor Duty Supervisor",
                    shiftName = "Morning Shift 08:00–16:00",
                    shiftStartHour = 8,
                    shiftStartMinute = 0,
                    shiftEndHour = 16,
                    shiftEndMinute = 0,
                    passwordHash = secureVault.hashPassword("KVSup@2026"),
                    role = UserRole.SUPERVISOR,
                    isActive = true,
                    syncStatus = SyncState.SYNCED
                )
            )
        }

        val housekeepingStaffSeeds = listOf(
            Triple("EMP001", "Ramesh Kumar", "1st Floor Restroom Team"),
            Triple("EMP002", "Suresh Patel", "1st Floor Pantry Team"),
            Triple("EMP003", "Anita Sharma", "1st Floor Workstation Team"),
            Triple("EMP004", "Deepak Yadav", "2nd Floor Restroom Team"),
            Triple("EMP005", "Kavita Das", "2nd Floor Pantry Team"),
            Triple("EMP006", "Mohan Reddy", "3rd Floor Restroom Team"),
            Triple("EMP007", "Sunita Devi", "7th Floor North Wing Team")
        )
        housekeepingStaffSeeds.forEach { (code, name, dept) ->
            if (officeOsDao.findEmployeeByCode(code) == null) {
                officeOsDao.upsertEmployee(
                    EmployeeEntity(
                        id = "emp-${code.lowercase()}",
                        employeeCode = code,
                        fullName = name,
                        department = dept,
                        designation = "Housekeeping Executive",
                        shiftName = "Day Shift 09:00–18:00",
                        shiftStartHour = 9,
                        shiftStartMinute = 0,
                        shiftEndHour = 18,
                        shiftEndMinute = 0,
                        passwordHash = secureVault.hashPassword("KVWork@2026"),
                        role = UserRole.EMPLOYEE,
                        isActive = true,
                        syncStatus = SyncState.SYNCED
                    )
                )
            }
        }

        if (housekeepingDao.countZones() == 0) {
            val zones = listOf(
                HousekeepingZoneEntity(
                    id = "zone-qr001",
                    qrCode = "QR001",
                    building = "Tower A (HQ)",
                    floorName = "1st Floor",
                    wing = "Main Wing",
                    areaType = "RESTROOM",
                    areaName = "Restroom",
                    verificationSecret = "KVSECRET0001"
                ),
                HousekeepingZoneEntity(
                    id = "zone-qr002",
                    qrCode = "QR002",
                    building = "Tower A (HQ)",
                    floorName = "1st Floor",
                    wing = "Main Wing",
                    areaType = "PANTRY",
                    areaName = "Pantry",
                    verificationSecret = "KVSECRET0002"
                ),
                HousekeepingZoneEntity(
                    id = "zone-qr003",
                    qrCode = "QR003",
                    building = "Tower A (HQ)",
                    floorName = "1st Floor",
                    wing = "Main Wing",
                    areaType = "WORKSTATION",
                    areaName = "Workstation",
                    verificationSecret = "KVSECRET0003"
                ),
                HousekeepingZoneEntity(
                    id = "zone-qr004",
                    qrCode = "QR004",
                    building = "Tower A (HQ)",
                    floorName = "2nd Floor",
                    wing = "Main Wing",
                    areaType = "RESTROOM",
                    areaName = "Restroom",
                    verificationSecret = "KVSECRET0004"
                ),
                HousekeepingZoneEntity(
                    id = "zone-qr005",
                    qrCode = "QR005",
                    building = "Tower A (HQ)",
                    floorName = "2nd Floor",
                    wing = "Main Wing",
                    areaType = "PANTRY",
                    areaName = "Pantry",
                    verificationSecret = "KVSECRET0005"
                ),
                HousekeepingZoneEntity(
                    id = "zone-qr006",
                    qrCode = "QR006",
                    building = "Tower A (HQ)",
                    floorName = "3rd Floor",
                    wing = "Main Wing",
                    areaType = "RESTROOM",
                    areaName = "Restroom",
                    verificationSecret = "KVSECRET0006"
                ),
                HousekeepingZoneEntity(
                    id = "zone-qr007",
                    qrCode = "QR007",
                    building = "Tower A (HQ)",
                    floorName = "7th Floor",
                    wing = "North Wing",
                    areaType = "RESTROOM",
                    areaName = "Gents Restroom",
                    verificationSecret = "KVSECRET0007"
                ),
                HousekeepingZoneEntity(
                    id = "zone-qr008",
                    qrCode = "QR008",
                    building = "Tower A (HQ)",
                    floorName = "7th Floor",
                    wing = "South Wing",
                    areaType = "RESTROOM",
                    areaName = "Restroom",
                    verificationSecret = "KVSECRET0008"
                )
            )
            zones.forEach { housekeepingDao.upsertZone(it) }
        }

        if (housekeepingDao.countAssignments() == 0) {
            val today = dateKeyFormat.format(Date())
            val pairs = listOf(
                "QR001" to "EMP001",
                "QR002" to "EMP002",
                "QR003" to "EMP003",
                "QR004" to "EMP004",
                "QR005" to "EMP005",
                "QR006" to "EMP006",
                "QR007" to "EMP007",
                "QR008" to "EMP007",
                "QR001" to "KV-1001",
                "QR007" to "KV-1001"
            )
            pairs.forEach { (qr, empCode) ->
                val zone = housekeepingDao.findZoneByQrCode(qr)
                val emp = officeOsDao.findEmployeeByCode(empCode)
                if (zone != null && emp != null) {
                    housekeepingDao.upsertAssignment(
                        FloorAssignmentEntity(
                            zoneId = zone.id,
                            qrCode = zone.qrCode,
                            building = zone.building,
                            floorName = zone.floorName,
                            wing = zone.wing,
                            areaName = zone.areaName,
                            employeeId = emp.id,
                            employeeCode = emp.employeeCode,
                            employeeName = emp.fullName,
                            scheduleType = AssignmentSchedule.DAILY,
                            shiftName = emp.shiftName,
                            assignmentStatus = AssignmentStatus.ASSIGNED,
                            assignedByCode = "admin",
                            assignedByRole = UserRole.ADMIN,
                            effectiveDateKey = today,
                            isActive = true,
                            syncStatus = SyncState.SYNCED
                        )
                    )
                }
            }
        }
    }

    suspend fun createHousekeepingZone(
        actorCode: String,
        qrCode: String,
        building: String,
        floorName: String,
        wing: String,
        areaType: String,
        areaName: String
    ): Result<HousekeepingZoneEntity> = withContext(Dispatchers.IO) {
        val cleanQr = qrCode.trim().uppercase()
        if (cleanQr.isBlank() || floorName.isBlank() || areaName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Provide QR Code, Floor, and Area name."))
        }
        if (housekeepingDao.findZoneByQrCode(cleanQr) != null) {
            return@withContext Result.failure(IllegalStateException("QR code '$cleanQr' already exists."))
        }
        val zone = HousekeepingZoneEntity(
            qrCode = cleanQr,
            building = building.trim().ifBlank { "Tower A (HQ)" },
            floorName = floorName.trim(),
            wing = wing.trim().ifBlank { "Main Wing" },
            areaType = areaType,
            areaName = areaName.trim()
        )
        housekeepingDao.upsertZone(zone)
        operationsSyncRepository?.publishOrgStructure(actorCode = actorCode)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "QR_ZONE_CREATED",
                detail = "Created location QR ${zone.qrCode} for ${zone.building} • ${zone.displayLocation}.",
                severity = "INFO"
            )
        )
        Result.success(zone)
    }

    private suspend fun syncEmployeeAndActiveShiftLocation(
        employee: EmployeeEntity,
        floorName: String,
        areaName: String,
        building: String? = null
    ) {
        val updatedEmp = employee.copy(
            buildingName = building?.takeIf { it.isNotBlank() } ?: employee.buildingName,
            assignedFloorName = floorName,
            assignedAreaName = areaName,
            syncStatus = SyncState.PENDING
        )
        officeOsDao.upsertEmployee(updatedEmp)
        val activeShift = officeOsDao.getActiveSession(employee.id)
        if (activeShift != null) {
            officeOsDao.updateAttendance(
                activeShift.copy(
                    assignedFloorName = floorName,
                    assignedAreaName = areaName,
                    syncStatus = SyncState.PENDING
                )
            )
        }
    }

    suspend fun assignEmployeeToZone(
        actorCode: String,
        actorRole: String,
        zoneId: String,
        employeeId: String,
        scheduleType: String,
        shiftName: String
    ): Result<FloorAssignmentEntity> = withContext(Dispatchers.IO) {
        if (!actorRole.equals(UserRole.ADMIN, ignoreCase = true)) {
            return@withContext Result.failure(
                SecurityException("Only authorized Admins can modify staff floor assignments.")
            )
        }
        val zone = housekeepingDao.findZoneById(zoneId)
            ?: return@withContext Result.failure(IllegalArgumentException("Selected floor area not found."))
        val emp = officeOsDao.findEmployeeById(employeeId)
            ?: return@withContext Result.failure(IllegalArgumentException("Selected employee not found."))

        if (housekeepingDao.findActiveAssignment(zone.id, emp.id) != null) {
            return@withContext Result.failure(IllegalStateException("${emp.employeeCode} is already assigned to ${zone.displayLocation}."))
        }

        val entity = FloorAssignmentEntity(
            zoneId = zone.id,
            qrCode = zone.qrCode,
            building = zone.building,
            floorName = zone.floorName,
            wing = zone.wing,
            areaName = zone.areaName,
            employeeId = emp.id,
            employeeCode = emp.employeeCode,
            employeeName = emp.fullName,
            scheduleType = scheduleType,
            shiftName = shiftName.ifBlank { emp.shiftName },
            assignmentStatus = AssignmentStatus.ASSIGNED,
            assignedByCode = actorCode,
            assignedByRole = actorRole,
            effectiveDateKey = dateKeyFormat.format(Date()),
            isActive = true
        )
        housekeepingDao.upsertAssignment(entity)
        syncEmployeeAndActiveShiftLocation(emp, zone.floorName, zone.areaName, zone.building)
        operationsSyncRepository?.publishFloorDeployments(
            companyId = emp.companyId.ifBlank { null },
            companyName = emp.companyName.ifBlank { null },
            actorCode = actorCode
        )
        syncDirectoryForCompany(emp, actorCode)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "FLOOR_STAFF_ASSIGNED",
                detail = "[$actorRole] Assigned ${emp.employeeCode} (${emp.fullName}) to ${zone.displayLocation} (${zone.qrCode}, $scheduleType).",
                severity = "INFO"
            )
        )
        Result.success(entity)
    }

    /**
     * Admin dynamic Floor -> Area -> Staff assignment supporting:
     * - Multiple staff per area
     * - Multi-area assignment for one staff ONLY when explicitly requested (replaceExisting = false)
     * - Full previous -> new floor/area assignment history audit trail
     * - Real-time sync to employee profile, active shift, complaint floor visibility & movement monitoring
     */
    suspend fun assignStaffToDynamicFloorArea(
        actorCode: String,
        actorRole: String,
        building: String,
        floorName: String,
        areaName: String,
        employeeId: String,
        scheduleType: String = AssignmentSchedule.DAILY,
        shiftName: String = "",
        replaceExisting: Boolean = true,
        reason: String = ""
    ): Result<FloorAssignmentEntity> = withContext(Dispatchers.IO) {
        if (!actorRole.equals(UserRole.ADMIN, ignoreCase = true)) {
            return@withContext Result.failure(
                SecurityException("Only authorized Admins can modify staff floor assignments.")
            )
        }
        val cleanFloor = floorName.trim()
        val cleanArea = areaName.trim()
        val cleanBuilding = building.trim().ifBlank { HousekeepingCatalog.buildings.first() }
        if (cleanFloor.isBlank() || cleanArea.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Select both a Floor and an Area."))
        }
        val emp = officeOsDao.findEmployeeById(employeeId)
            ?: return@withContext Result.failure(IllegalArgumentException("Selected staff member not found."))

        // Find an existing active zone for this Floor + Area, or auto-provision one so QR & assignments stay unified
        val allZones = housekeepingDao.getAllZonesSnapshot()
        val zone = allZones.firstOrNull {
            it.isActive &&
                it.floorName.equals(cleanFloor, ignoreCase = true) &&
                it.areaName.equals(cleanArea, ignoreCase = true) &&
                it.building.equals(cleanBuilding, ignoreCase = true)
        } ?: allZones.firstOrNull {
            it.isActive &&
                it.floorName.equals(cleanFloor, ignoreCase = true) &&
                it.areaName.equals(cleanArea, ignoreCase = true)
        } ?: run {
            val nextCode = "QR" + (allZones.size + 1).toString().padStart(3, '0')
            val areaType = when {
                cleanArea.contains("restroom", ignoreCase = true) -> "RESTROOM"
                cleanArea.contains("pantry", ignoreCase = true) -> "PANTRY"
                cleanArea.contains("workstation", ignoreCase = true) -> "WORKSTATION"
                else -> "COMMON_AREA"
            }
            val created = HousekeepingZoneEntity(
                qrCode = nextCode,
                building = cleanBuilding,
                floorName = cleanFloor,
                wing = "Main Wing",
                areaType = areaType,
                areaName = cleanArea
            )
            housekeepingDao.upsertZone(created)
            created
        }

        if (housekeepingDao.findActiveAssignment(zone.id, emp.id) != null) {
            return@withContext Result.failure(
                IllegalStateException("${emp.employeeCode} (${emp.fullName}) is already assigned to $cleanFloor • $cleanArea.")
            )
        }

        val currentActive = housekeepingDao.getActiveAssignmentsForEmployee(emp.id)
        val prevSummary = currentActive.firstOrNull()?.let { "${it.floorName} / ${it.areaName}" }
            ?: emp.assignedFloorName.takeIf { it.isNotBlank() }?.let { "$it / ${emp.assignedAreaName}" }
        val cleanReason = reason.trim().ifBlank {
            if (prevSummary != null && replaceExisting) "Transferred from $prevSummary to $cleanFloor / $cleanArea"
            else "Assigned to $cleanFloor / $cleanArea"
        }

        if (replaceExisting && currentActive.isNotEmpty()) {
            currentActive.forEach { old ->
                housekeepingDao.deactivateAssignment(
                    id = old.id,
                    status = AssignmentStatus.REASSIGNED,
                    note = "From ${old.floorName}/${old.areaName} -> $cleanFloor/$cleanArea by $actorCode ($cleanReason)"
                )
            }
        }

        val entity = FloorAssignmentEntity(
            zoneId = zone.id,
            qrCode = zone.qrCode,
            building = zone.building,
            floorName = cleanFloor,
            wing = zone.wing,
            areaName = cleanArea,
            employeeId = emp.id,
            employeeCode = emp.employeeCode,
            employeeName = emp.fullName,
            scheduleType = scheduleType,
            shiftName = shiftName.ifBlank { emp.shiftName },
            assignmentStatus = if (prevSummary != null && replaceExisting) AssignmentStatus.REASSIGNED else AssignmentStatus.ASSIGNED,
            assignedByCode = actorCode,
            assignedByRole = actorRole,
            previousEmployeeCode = if (prevSummary != null) "Prev: $prevSummary" else null,
            reassignmentNote = cleanReason,
            effectiveDateKey = dateKeyFormat.format(Date()),
            isActive = true
        )
        housekeepingDao.upsertAssignment(entity)
        syncEmployeeAndActiveShiftLocation(emp, cleanFloor, cleanArea, zone.building)
        operationsSyncRepository?.publishFloorDeployments(
            companyId = emp.companyId.ifBlank { null },
            companyName = emp.companyName.ifBlank { null },
            actorCode = actorCode
        )
        syncDirectoryForCompany(emp, actorCode)

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = if (prevSummary != null && replaceExisting) "FLOOR_STAFF_TRANSFERRED" else "FLOOR_STAFF_ASSIGNED",
                detail = "[$actorRole] ${emp.employeeCode} (${emp.fullName}): ${prevSummary ?: "Unassigned"} -> $cleanFloor / $cleanArea. Reason: $cleanReason",
                severity = "INFO"
            )
        )
        Result.success(entity)
    }

    suspend fun transferStaffFloorAssignment(
        actorCode: String,
        actorRole: String,
        existingAssignment: FloorAssignmentEntity,
        targetFloorName: String,
        targetAreaName: String,
        reason: String
    ): Result<FloorAssignmentEntity> = assignStaffToDynamicFloorArea(
        actorCode = actorCode,
        actorRole = actorRole,
        building = existingAssignment.building,
        floorName = targetFloorName,
        areaName = targetAreaName,
        employeeId = existingAssignment.employeeId,
        scheduleType = existingAssignment.scheduleType,
        shiftName = existingAssignment.shiftName,
        replaceExisting = true,
        reason = reason.trim().ifBlank {
            "Transferred from ${existingAssignment.floorName}/${existingAssignment.areaName} to $targetFloorName/$targetAreaName"
        }
    )

    suspend fun reassignEmployeeForZone(
        actorCode: String,
        actorRole: String,
        existingAssignment: FloorAssignmentEntity,
        newEmployeeId: String,
        reason: String
    ): Result<FloorAssignmentEntity> = withContext(Dispatchers.IO) {
        if (!actorRole.equals(UserRole.ADMIN, ignoreCase = true)) {
            return@withContext Result.failure(
                SecurityException("Only authorized Admins can reassign staff floor duties.")
            )
        }
        val newEmp = officeOsDao.findEmployeeById(newEmployeeId)
            ?: return@withContext Result.failure(IllegalArgumentException("Replacement employee not found."))
        if (newEmp.id == existingAssignment.employeeId) {
            return@withContext Result.failure(IllegalArgumentException("Select a different employee for reassignment."))
        }

        val note = reason.trim().ifBlank { "Reassigned by $actorCode" }
        housekeepingDao.deactivateAssignment(
            id = existingAssignment.id,
            status = AssignmentStatus.REASSIGNED,
            note = "Reassigned to ${newEmp.employeeCode}: $note"
        )

        val updated = FloorAssignmentEntity(
            zoneId = existingAssignment.zoneId,
            qrCode = existingAssignment.qrCode,
            building = existingAssignment.building,
            floorName = existingAssignment.floorName,
            wing = existingAssignment.wing,
            areaName = existingAssignment.areaName,
            employeeId = newEmp.id,
            employeeCode = newEmp.employeeCode,
            employeeName = newEmp.fullName,
            scheduleType = existingAssignment.scheduleType,
            shiftName = newEmp.shiftName,
            assignmentStatus = AssignmentStatus.REASSIGNED,
            assignedByCode = actorCode,
            assignedByRole = actorRole,
            previousEmployeeCode = existingAssignment.employeeCode,
            previousEmployeeName = existingAssignment.employeeName,
            reassignmentNote = note,
            effectiveDateKey = dateKeyFormat.format(Date()),
            isActive = true
        )
        housekeepingDao.upsertAssignment(updated)
        syncEmployeeAndActiveShiftLocation(newEmp, existingAssignment.floorName, existingAssignment.areaName, existingAssignment.building)
        operationsSyncRepository?.publishFloorDeployments(
            companyId = newEmp.companyId.ifBlank { null },
            companyName = newEmp.companyName.ifBlank { null },
            actorCode = actorCode
        )
        syncDirectoryForCompany(newEmp, actorCode)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "FLOOR_STAFF_REASSIGNED",
                detail = "[$actorRole] Reassigned ${existingAssignment.floorName} ${existingAssignment.areaName} from ${existingAssignment.employeeCode} to ${newEmp.employeeCode}. $note",
                severity = "INFO"
            )
        )
        Result.success(updated)
    }

    suspend fun unassignFloorAssignment(
        actorCode: String,
        actorRole: String,
        assignment: FloorAssignmentEntity
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!actorRole.equals(UserRole.ADMIN, ignoreCase = true)) {
            return@withContext Result.failure(
                SecurityException("Only authorized Admins can remove staff floor assignments.")
            )
        }
        housekeepingDao.deactivateAssignment(
            id = assignment.id,
            status = AssignmentStatus.UNASSIGNED,
            note = "Removed from ${assignment.floorName}/${assignment.areaName} by $actorCode"
        )
        // Re-sync employee's primary floor/area to their remaining active assignment (if any) or clear
        val remaining = housekeepingDao.getActiveAssignmentsForEmployee(assignment.employeeId).firstOrNull()
        val empObj = officeOsDao.findEmployeeById(assignment.employeeId)
        empObj?.let { emp ->
            if (remaining != null) {
                syncEmployeeAndActiveShiftLocation(emp, remaining.floorName, remaining.areaName, remaining.building)
            } else {
                syncEmployeeAndActiveShiftLocation(emp, "", "", emp.buildingName)
            }
        }
        operationsSyncRepository?.publishFloorDeployments(
            companyId = empObj?.companyId?.ifBlank { null },
            companyName = empObj?.companyName?.ifBlank { null },
            actorCode = actorCode
        )
        syncDirectoryForCompany(empObj, actorCode)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actorCode,
                action = "FLOOR_STAFF_UNASSIGNED",
                detail = "[$actorRole] Unassigned ${assignment.employeeCode} from ${assignment.floorName} ${assignment.areaName}.",
                severity = "WARN"
            )
        )
        Result.success(Unit)
    }

    /**
     * Records a location QR check-in or check-out event.
     * - Verifies anti-tamper signature on signed QR payloads
     * - Prevents duplicate check-in scans at the same zone within 2 minutes
     * - Records unauthorized warning if employee scans an unassigned area
     * - Uses optional location verification ONLY if permission is already granted
     */
    suspend fun recordQrScan(
        employee: EmployeeEntity,
        rawPayload: String,
        scanType: String = QrScanType.CHECK_IN,
        includeOptionalLocation: Boolean = false
    ): QrScanOutcome = withContext(Dispatchers.IO) {
        val parsed = QrCodeEngine.parseRawPayload(rawPayload)
            ?: return@withContext QrScanOutcome.Rejected("Invalid or empty QR code.")

        val zone = housekeepingDao.findZoneByQrCode(parsed.qrCode)
            ?: return@withContext QrScanOutcome.Rejected("Unknown QR code '${parsed.qrCode}'. Not registered in KV Workplace.")

        if (!QrCodeEngine.verifySignatureIfPresent(parsed, zone)) {
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = employee.employeeCode,
                    action = "QR_SIGNATURE_INVALID",
                    detail = "Blocked tampered/forged QR payload for ${zone.qrCode} by ${employee.employeeCode}.",
                    severity = "CRITICAL"
                )
            )
            return@withContext QrScanOutcome.Rejected("Security alert: Invalid QR verification signature for ${zone.qrCode}.")
        }

        val now = System.currentTimeMillis()
        val latestAtZone = housekeepingDao.getLatestScanForEmployeeZone(employee.id, zone.id)
        if (scanType == QrScanType.CHECK_IN &&
            latestAtZone != null &&
            latestAtZone.checkOutAt == null &&
            (now - latestAtZone.scannedAt) < 120_000L
        ) {
            return@withContext QrScanOutcome.Rejected(
                "Duplicate scan prevented: Already checked in at ${zone.displayLocation} less than 2 minutes ago."
            )
        }

        val optionalFix = if (includeOptionalLocation && locationEngine.hasLocationPermission()) {
            locationEngine.captureCurrentLocation().getOrNull()
        } else null

        val assignment = housekeepingDao.findActiveAssignment(zone.id, employee.id)
        val employeeAssignments = housekeepingDao.getActiveAssignmentsForEmployee(employee.id)
        val activeShiftFloor = officeOsDao.getActiveSession(employee.id)?.assignedFloorName
        val matchesDeployedFloor = employeeAssignments.isEmpty() && (
            (!activeShiftFloor.isNullOrBlank() && zone.floorName.equals(activeShiftFloor.trim(), ignoreCase = true)) ||
                (employee.assignedFloorName.isNotBlank() && zone.floorName.equals(employee.assignedFloorName.trim(), ignoreCase = true))
            )
        val isAuthorized = assignment != null || matchesDeployedFloor
        val today = dateKeyFormat.format(Date(now))

        if (!isAuthorized) {
            val warning = "Unassigned floor QR scanned: ${zone.displayLocation} (${zone.qrCode}) is not assigned to ${employee.employeeCode}."
            val scan = QrScanLogEntity(
                employeeId = employee.id,
                employeeCode = employee.employeeCode,
                employeeName = employee.fullName,
                zoneId = zone.id,
                qrCode = zone.qrCode,
                building = zone.building,
                floorName = zone.floorName,
                wing = zone.wing,
                areaName = zone.areaName,
                scanType = scanType,
                isAuthorized = false,
                warningMessage = warning,
                dateKey = today,
                scannedAt = now,
                optionalLat = optionalFix?.latitude,
                optionalLng = optionalFix?.longitude
            )
            housekeepingDao.insertQrScan(scan)
            operationsSyncRepository?.publishFloorDeployments(
                companyId = employee.companyId.ifBlank { null },
                companyName = employee.companyName.ifBlank { null },
                actorCode = employee.employeeCode
            )
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = employee.employeeCode,
                    action = "QR_UNASSIGNED_WARNING",
                    detail = warning,
                    severity = "WARN"
                )
            )
            return@withContext QrScanOutcome.UnauthorizedWarning(scan, warning)
        }

        if (scanType == QrScanType.CHECK_OUT) {
            val openScan = housekeepingDao.getOpenCheckInForEmployee(employee.id)
            if (openScan != null && openScan.zoneId == zone.id) {
                val closed = openScan.copy(checkOutAt = now, syncStatus = SyncState.PENDING)
                housekeepingDao.updateQrScan(closed)
                operationsSyncRepository?.publishFloorDeployments(
                    companyId = employee.companyId.ifBlank { null },
                    companyName = employee.companyName.ifBlank { null },
                    actorCode = employee.employeeCode
                )
                officeOsDao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = employee.employeeCode,
                        action = "QR_FLOOR_CHECK_OUT",
                        detail = "${employee.employeeCode} checked out of ${zone.displayLocation} (${zone.qrCode}).",
                        severity = "INFO"
                    )
                )
                return@withContext QrScanOutcome.Success(closed, "Checked out of ${zone.displayLocation}.")
            }
        }

        // If moving from another assigned area, automatically stamp check-out on the previous open scan
        val previousOpen = housekeepingDao.getOpenCheckInForEmployee(employee.id)
        if (previousOpen != null) {
            housekeepingDao.updateQrScan(previousOpen.copy(checkOutAt = now, syncStatus = SyncState.PENDING))
        }

        val scan = QrScanLogEntity(
            employeeId = employee.id,
            employeeCode = employee.employeeCode,
            employeeName = employee.fullName,
            zoneId = zone.id,
            qrCode = zone.qrCode,
            building = zone.building,
            floorName = zone.floorName,
            wing = zone.wing,
            areaName = zone.areaName,
            scanType = scanType,
            isAuthorized = true,
            dateKey = today,
            scannedAt = now,
            checkOutAt = if (scanType == QrScanType.CHECK_OUT) now else null,
            optionalLat = optionalFix?.latitude,
            optionalLng = optionalFix?.longitude
        )
        housekeepingDao.insertQrScan(scan)
        operationsSyncRepository?.publishFloorDeployments(
            companyId = employee.companyId.ifBlank { null },
            companyName = employee.companyName.ifBlank { null },
            actorCode = employee.employeeCode
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = if (scanType == QrScanType.CHECK_OUT) "QR_FLOOR_CHECK_OUT" else "QR_FLOOR_CHECK_IN",
                detail = "${employee.employeeCode} (${employee.fullName}) scanned ${zone.qrCode} at ${zone.displayLocation}.",
                severity = "INFO"
            )
        )
        QrScanOutcome.Success(scan, "Verified check-in at ${zone.displayLocation} (${zone.qrCode}).")
    }

    suspend fun verifyPresenceBySupervisor(
        supervisor: EmployeeEntity,
        scan: QrScanLogEntity
    ) = withContext(Dispatchers.IO) {
        housekeepingDao.updateQrScan(
            scan.copy(
                verifiedBySupervisorCode = supervisor.employeeCode,
                syncStatus = SyncState.PENDING
            )
        )
        operationsSyncRepository?.publishFloorDeployments(
            companyId = supervisor.companyId.ifBlank { null },
            companyName = supervisor.companyName.ifBlank { null },
            actorCode = supervisor.employeeCode
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = supervisor.employeeCode,
                action = "SUPERVISOR_PRESENCE_VERIFIED",
                detail = "[SUPERVISOR] ${supervisor.fullName} verified ${scan.employeeCode} presence at ${scan.floorName} ${scan.areaName}.",
                severity = "INFO"
            )
        )
    }

    /**
     * Submits a cleaning complaint during a supervisor walkthrough and auto-assigns it
     * to the housekeeping staff currently assigned to that floor & area.
     */
    suspend fun submitWalkthroughComplaint(
        reporter: EmployeeEntity,
        zoneId: String,
        category: String,
        description: String,
        priority: String,
        beforePhotoPath: String?,
        overrideEmployeeId: String? = null
    ): Result<CleaningComplaintEntity> = withContext(Dispatchers.IO) {
        if (description.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a description of the cleaning requirement."))
        }
        val zone = housekeepingDao.findZoneById(zoneId)
            ?: return@withContext Result.failure(IllegalArgumentException("Select a valid floor and area."))

        val assignedEmployee: EmployeeEntity? = if (!overrideEmployeeId.isNullOrBlank()) {
            officeOsDao.findEmployeeById(overrideEmployeeId)
        } else {
            val activeForZone = housekeepingDao.getActiveAssignmentsForZone(zone.id)
            activeForZone.firstOrNull()?.let { officeOsDao.findEmployeeById(it.employeeId) }
        }

        val now = System.currentTimeMillis()
        val dueAt = now + ComplaintPriority.slaMinutes(priority) * 60_000L
        val nextNum = housekeepingDao.countComplaints() + 1001
        val ticketCode = "HK-$nextNum"

        val complaint = CleaningComplaintEntity(
            ticketCode = ticketCode,
            zoneId = zone.id,
            qrCode = zone.qrCode,
            building = zone.building,
            floorName = zone.floorName,
            wing = zone.wing,
            areaName = zone.areaName,
            category = category,
            description = description.trim(),
            priority = priority,
            beforePhotoPath = beforePhotoPath,
            reportedById = reporter.id,
            reportedByCode = reporter.employeeCode,
            reportedByName = reporter.fullName,
            assignedEmployeeId = assignedEmployee?.id,
            assignedEmployeeCode = assignedEmployee?.employeeCode,
            assignedEmployeeName = assignedEmployee?.fullName,
            status = ComplaintStatus.PENDING,
            reportedAt = now,
            dueAt = dueAt
        )
        housekeepingDao.upsertComplaint(complaint)
        operationsSyncRepository?.publishComplaintWithMedia(complaint, reporter.companyId.ifBlank { null })

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = reporter.employeeCode,
                action = "COMPLAINT_REPORTED",
                detail = "[${reporter.role}] Reported $ticketCode ($priority) at ${zone.displayLocation}. Auto-assigned to ${assignedEmployee?.employeeCode ?: "UNASSIGNED"}.",
                severity = if (priority == ComplaintPriority.CRITICAL) "CRITICAL" else "INFO"
            )
        )

        HousekeepingNotificationHelper.notifyEvent(
            context = context,
            title = "New $priority Cleaning Task ($ticketCode)",
            message = "${zone.displayLocation} • ${complaint.category}. Assigned to ${assignedEmployee?.fullName ?: "Housekeeping Pool"}."
        )

        Result.success(complaint)
    }

    suspend fun updateComplaintStatusByStaff(
        employee: EmployeeEntity,
        complaintId: String,
        nextStatus: String,
        afterPhotoPath: String? = null
    ): Result<CleaningComplaintEntity> = withContext(Dispatchers.IO) {
        val current = housekeepingDao.findComplaintById(complaintId)
            ?: return@withContext Result.failure(IllegalArgumentException("Complaint not found."))

        if ((nextStatus == ComplaintStatus.COMPLETED || nextStatus == ComplaintStatus.VERIFICATION_PENDING) &&
            afterPhotoPath.isNullOrBlank() && current.afterPhotoPath.isNullOrBlank()
        ) {
            return@withContext Result.failure(
                IllegalArgumentException("Upload an after-cleaning photograph before submitting for verification.")
            )
        }

        val now = System.currentTimeMillis()
        val effectiveStatus = if (nextStatus == ComplaintStatus.COMPLETED) {
            ComplaintStatus.VERIFICATION_PENDING
        } else {
            nextStatus
        }

        val updated = current.copy(
            status = effectiveStatus,
            afterPhotoPath = afterPhotoPath ?: current.afterPhotoPath,
            acceptedAt = if (effectiveStatus == ComplaintStatus.ACCEPTED) now else current.acceptedAt,
            startedAt = if (effectiveStatus == ComplaintStatus.IN_PROGRESS) now else current.startedAt,
            completedAt = if (effectiveStatus == ComplaintStatus.VERIFICATION_PENDING) now else current.completedAt,
            syncStatus = SyncState.PENDING
        )
        housekeepingDao.updateComplaint(updated)
        operationsSyncRepository?.publishComplaintWithMedia(updated, employee.companyId.ifBlank { null })

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = "COMPLAINT_STATUS_${effectiveStatus}",
                detail = "[EMPLOYEE] ${employee.employeeCode} updated ${current.ticketCode} (${current.floorName} ${current.areaName}) to ${ComplaintStatus.displayLabel(effectiveStatus)}.",
                severity = "INFO"
            )
        )

        if (effectiveStatus == ComplaintStatus.VERIFICATION_PENDING) {
            HousekeepingNotificationHelper.notifyEvent(
                context = context,
                title = "Verification Ready • ${current.ticketCode}",
                message = "${employee.fullName} completed cleaning at ${current.floorName} • ${current.areaName}. Review after-photo now."
            )
        }
        Result.success(updated)
    }

    suspend fun reviewComplaintBySupervisor(
        supervisor: EmployeeEntity,
        complaintId: String,
        approve: Boolean,
        remarks: String
    ): Result<CleaningComplaintEntity> = withContext(Dispatchers.IO) {
        val current = housekeepingDao.findComplaintById(complaintId)
            ?: return@withContext Result.failure(IllegalArgumentException("Complaint not found."))
        if (!approve && remarks.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Provide remarks explaining why the cleaning was rejected."))
        }

        val now = System.currentTimeMillis()
        val updated = if (approve) {
            current.copy(
                status = ComplaintStatus.VERIFIED,
                verifiedAt = now,
                verifiedByName = supervisor.fullName,
                rejectionRemarks = remarks.trim(),
                syncStatus = SyncState.PENDING
            )
        } else {
            current.copy(
                status = ComplaintStatus.REJECTED,
                rejectionRemarks = remarks.trim(),
                syncStatus = SyncState.PENDING
            )
        }
        housekeepingDao.updateComplaint(updated)
        operationsSyncRepository?.publishComplaintWithMedia(updated, supervisor.companyId.ifBlank { null })

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = supervisor.employeeCode,
                action = if (approve) "COMPLAINT_VERIFIED" else "COMPLAINT_REJECTED",
                detail = "[${supervisor.role}] ${supervisor.fullName} ${if (approve) "VERIFIED" else "REJECTED"} ${current.ticketCode}. ${remarks.trim()}",
                severity = if (approve) "INFO" else "WARN"
            )
        )

        HousekeepingNotificationHelper.notifyEvent(
            context = context,
            title = if (approve) "Verified • ${current.ticketCode}" else "Re-Clean Required • ${current.ticketCode}",
            message = if (approve) {
                "${supervisor.fullName} approved cleaning at ${current.floorName} ${current.areaName}."
            } else {
                "${supervisor.fullName} rejected cleaning: ${remarks.trim()}"
            }
        )
        Result.success(updated)
    }

    suspend fun reassignComplaint(
        actor: EmployeeEntity,
        complaintId: String,
        newEmployeeId: String?,
        requestOnly: Boolean
    ): Result<CleaningComplaintEntity> = withContext(Dispatchers.IO) {
        val current = housekeepingDao.findComplaintById(complaintId)
            ?: return@withContext Result.failure(IllegalArgumentException("Complaint not found."))

        val updated = if (requestOnly || newEmployeeId.isNullOrBlank()) {
            current.copy(reassignmentRequested = true, syncStatus = SyncState.PENDING)
        } else {
            val emp = officeOsDao.findEmployeeById(newEmployeeId)
                ?: return@withContext Result.failure(IllegalArgumentException("Selected employee not found."))
            current.copy(
                assignedEmployeeId = emp.id,
                assignedEmployeeCode = emp.employeeCode,
                assignedEmployeeName = emp.fullName,
                reassignmentRequested = false,
                status = ComplaintStatus.PENDING,
                syncStatus = SyncState.PENDING
            )
        }
        housekeepingDao.updateComplaint(updated)
        operationsSyncRepository?.publishComplaintWithMedia(updated, actor.companyId.ifBlank { null })
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actor.employeeCode,
                action = if (requestOnly) "COMPLAINT_REASSIGN_REQUESTED" else "COMPLAINT_REASSIGNED",
                detail = "[${actor.role}] ${if (requestOnly) "Requested reassignment" else "Reassigned to ${updated.assignedEmployeeCode}"} for ${current.ticketCode}.",
                severity = "INFO"
            )
        )
        Result.success(updated)
    }

    suspend fun generateHousekeepingPdfForShare(): Result<Pair<GeneratedReportFile, Intent>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val report = pdfExporter.writePdfToCache(
                    assignments = housekeepingDao.getAllAssignmentsSnapshot(),
                    scans = housekeepingDao.getAllQrScansSnapshot(),
                    complaints = housekeepingDao.getAllComplaintsSnapshot()
                )
                report to pdfExporter.createShareIntent(report)
            }
        }

    suspend fun saveHousekeepingPdfToUri(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        val bytes = pdfExporter.buildPdfBytes(
            assignments = housekeepingDao.getAllAssignmentsSnapshot(),
            scans = housekeepingDao.getAllQrScansSnapshot(),
            complaints = housekeepingDao.getAllComplaintsSnapshot()
        )
        pdfExporter.writeBytesToUri(uri, bytes)
    }

    // -------------------------------------------------------------------------
    // Bulk QR Code Import, Generation & High-Resolution ZIP / Printable PDF Export
    // Strictly restricted to Admin & Super Admin roles (never Staff).
    // -------------------------------------------------------------------------

    private fun requireAdminQrPermission(actorRole: String) {
        if (!actorRole.equals(UserRole.ADMIN, ignoreCase = true)) {
            throw SecurityException("Only Administrators and Super Administrators can bulk import or export QR codes.")
        }
    }

    suspend fun parseBulkQrImportUri(
        actorRole: String,
        uri: Uri,
        sourceFileName: String,
        defaultCompanyName: String
    ): Result<BulkQrImportPreview> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdminQrPermission(actorRole)
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Unable to read the selected file.")
            val existingZones = housekeepingDao.getAllZonesSnapshot()
            QrBulkImportEngine.parseAndValidate(
                fileBytes = bytes,
                sourceFileName = sourceFileName,
                existingZones = existingZones,
                defaultCompanyName = defaultCompanyName
            ).getOrThrow()
        }
    }

    suspend fun commitBulkQrImport(
        actorCode: String,
        actorRole: String,
        preview: BulkQrImportPreview
    ): Result<List<HousekeepingZoneEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdminQrPermission(actorRole)
            val validRows = preview.validRows
            if (validRows.isEmpty()) {
                error("No valid new rows available to generate QR codes.")
            }

            // Re-verify live DB state to prevent any duplicate record race condition
            val existingZones = housekeepingDao.getAllZonesSnapshot()
            val existingQrSet = existingZones.map { it.qrCode.trim().uppercase(Locale.US) }.toMutableSet()
            val existingLocSet = existingZones.map {
                QrBulkImportEngine.locationFingerprint(it.building, it.floorName, it.wing, it.areaName)
            }.toMutableSet()
            var nextNumber = QrBulkImportEngine.computeNextQrNumber(existingQrSet)

            val created = mutableListOf<HousekeepingZoneEntity>()
            validRows.forEach { row ->
                val locKey = QrBulkImportEngine.locationFingerprint(
                    row.building,
                    row.floorName,
                    row.wing,
                    row.areaName
                )
                if (locKey in existingLocSet) return@forEach

                var finalQr = row.qrCode.trim().uppercase(Locale.US)
                if (finalQr.isBlank() || finalQr in existingQrSet) {
                    if (!row.wasQrAutoGenerated) return@forEach
                    finalQr = QrBulkImportEngine.formatQrCode(nextNumber++)
                    while (finalQr in existingQrSet) {
                        finalQr = QrBulkImportEngine.formatQrCode(nextNumber++)
                    }
                }

                val zone = HousekeepingZoneEntity(
                    qrCode = finalQr,
                    building = row.building.trim().ifBlank { HousekeepingCatalog.buildings.first() },
                    floorName = row.floorName.trim(),
                    wing = row.wing.trim().ifBlank { "Main Wing" },
                    areaType = row.areaType.trim().ifBlank { "WORKSTATION" },
                    areaName = row.areaName.trim()
                )
                housekeepingDao.upsertZone(zone)
                existingQrSet.add(finalQr)
                existingLocSet.add(locKey)
                created.add(zone)
            }

            if (created.isEmpty()) {
                error("All rows already exist as QR codes; no duplicate records were created.")
            }

            operationsSyncRepository?.publishOrgStructure(actorCode = actorCode)
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = actorCode,
                    action = "BULK_QR_ZONES_IMPORTED",
                    detail = "Bulk generated ${created.size} unique signed floor QR codes from '${preview.sourceFileName}' " +
                        "(skipped ${preview.duplicateRows.size} duplicate, ${preview.missingRows.size} missing).",
                    severity = "INFO"
                )
            )
            created
        }
    }

    suspend fun exportBulkQrZipForShare(
        actorRole: String,
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ): Result<Pair<GeneratedReportFile, Intent>> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdminQrPermission(actorRole)
            val report = qrBulkExporter.writeZipToCache(zones, companyName)
            report to qrBulkExporter.createShareIntent(report)
        }
    }

    suspend fun saveBulkQrZipToUri(
        actorRole: String,
        uri: Uri,
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdminQrPermission(actorRole)
            val bytes = qrBulkExporter.buildBulkZipBytes(zones, companyName)
            qrBulkExporter.writeBytesToUri(uri, bytes).getOrThrow()
        }
    }

    suspend fun exportBulkQrPdfForShare(
        actorRole: String,
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ): Result<Pair<GeneratedReportFile, Intent>> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdminQrPermission(actorRole)
            val report = qrBulkExporter.writePrintablePdfToCache(zones, companyName)
            report to qrBulkExporter.createShareIntent(report)
        }
    }

    suspend fun saveBulkQrPdfToUri(
        actorRole: String,
        uri: Uri,
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdminQrPermission(actorRole)
            val bytes = qrBulkExporter.buildPrintablePdfBytes(zones, companyName)
            qrBulkExporter.writeBytesToUri(uri, bytes).getOrThrow()
        }
    }

    suspend fun downloadBulkQrTemplateForShare(
        actorRole: String,
        companyName: String
    ): Result<Pair<GeneratedReportFile, Intent>> = withContext(Dispatchers.IO) {
        runCatching {
            requireAdminQrPermission(actorRole)
            val report = qrBulkExporter.writeTemplateXlsxToCache(companyName)
            report to qrBulkExporter.createShareIntent(report)
        }
    }
}
