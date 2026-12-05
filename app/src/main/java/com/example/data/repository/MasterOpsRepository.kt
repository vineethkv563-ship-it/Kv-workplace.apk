package com.example.data.repository

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.example.BuildConfig
import com.example.data.local.AppNotificationEntity
import com.example.data.local.AppUpdatePublicationStatus
import com.example.data.local.AppUpdateReleaseEntity
import com.example.data.local.AppUpdateType
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.data.local.WorkplaceModeDao
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintCategoryEntity
import com.example.data.local.ComplaintHistoryEntity
import com.example.data.local.ComplaintPriority
import com.example.data.local.ComplaintStatus
import com.example.data.local.DynamicAreaEntity
import com.example.data.local.DynamicFloorEntity
import com.example.data.local.DynamicLocationEntity
import com.example.data.local.EmergencyShiftUnlockEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.FloorAssignmentEntity
import com.example.data.local.HousekeepingDao
import com.example.data.local.HousekeepingZoneEntity
import com.example.data.local.MasterOpsDao
import com.example.data.local.MovementAlertEntity
import com.example.data.local.MovementAlertStatus
import com.example.data.local.MovementDataAvailability
import com.example.data.local.MovementSettingsEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.OtpChallengeEntity
import com.example.data.local.OtpPurpose
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.ShiftContactType
import com.example.data.local.ShiftStatus
import com.example.data.local.FieldActivityAuditEntity
import com.example.data.local.StaffGender
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorShiftReportEntity
import com.example.data.local.SupervisorShiftSlot
import com.example.data.local.SyncState
import com.example.data.local.UserRole
import com.example.data.remote.OfficeOsApiFactory
import com.example.device.AppUpdateEvaluation
import com.example.device.AppUpdateManager
import com.example.device.HousekeepingNotificationHelper
import com.example.device.normalizeSemVer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class OtpDispatchResult(
    val challengeId: String,
    val maskedPhone: String,
    val expiresAt: Long,
    val offlineDemoOtp: String
)

data class StaffFloorStatusItem(
    val employee: EmployeeEntity,
    val floorName: String,
    val areaName: String,
    val shiftStatusLabel: String, // Working / Shift Not Started / Shift Completed / Inactive
    val isWorkingNow: Boolean,
    val shiftStartTime: Long?,
    val workingDurationMinutes: Long,
    val movementStatus: String,
    val activeAlertId: String?,
    val availabilityStatus: String = if (isWorkingNow) "Available on Floor" else "Off Shift"
)

data class AreaStaffGroup(
    val areaName: String,
    val staff: List<StaffFloorStatusItem>
)

data class FloorStaffGroup(
    val floor: DynamicFloorEntity,
    val areaGroups: List<AreaStaffGroup>,
    val workingCount: Int,
    val totalAssignedCount: Int
)

data class MovementDashboardSummary(
    val activeMonitoringStaff: Int,
    val totalAlerts: Int,
    val acknowledgedAlerts: Int,
    val unresolvedAlerts: Int,
    val movementResumedAlerts: Int,
    val monitoringUnavailableCount: Int,
    val escalatedAlerts: Int
)

/**
 * Master Operations Repository powering:
 * - Admin-provided Employee ID + Registered Mobile Number + 6-digit OTP Login & App Logout (preserving active shift)
 * - 9-Hour Server-Time Shift Logout Lock + Admin Emergency Shift Unlock with permanent audit trail
 * - Dynamic Floor -> Area -> Location & Complaint Category configuration (zero hardcoded floor lists)
 * - 4-step Supervisor Complaint Reporting, strict floor-wise visibility, atomic WORK IN PROGRESS claiming,
 *   5-min start SLA & 15-min completion SLA monitoring, mandatory camera completion photo, immutable history
 * - Read-only Supervisor FLOOR STAFF DETAILS view
 * - Privacy-preserving 15-minute Staff Movement Monitoring & Supervisor Alert actions
 */
class MasterOpsRepository(
    private val context: Context,
    private val officeOsDao: OfficeOsDao,
    private val housekeepingDao: HousekeepingDao,
    private val masterOpsDao: MasterOpsDao,
    private val secureVault: SecureVault,
    private val workplaceModeDao: WorkplaceModeDao? = null,
    private val cloudSyncRepository: com.example.data.remote.FirestoreCloudSyncRepository? = null,
    private val operationsSyncRepository: com.example.data.remote.CompanyOperationsSyncRepository? = null
) {
    private val secureRandom = SecureRandom()
    private val claimMutex = Mutex()
    private val dateKeyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private suspend fun syncAttendanceForCompany(employee: EmployeeEntity?, actorCode: String) {
        val snap = secureVault.getSnapshot()
        val cid = employee?.companyId?.takeIf { it.isNotBlank() } ?: snap.verifiedCompanyId ?: "comp-carelon"
        val ccode = snap.verifiedCompanyCode?.takeIf { it.isNotBlank() } ?: "CARELONDTSS"
        val cname = employee?.companyName?.takeIf { it.isNotBlank() } ?: snap.verifiedCompanyName ?: "Carelon"
        cloudSyncRepository?.publishAttendanceForCompany(cid, ccode, cname, actorCode)
    }

    val portalManager: MasterPortalManager = MasterPortalManager(
        context = context,
        officeOsDao = officeOsDao,
        housekeepingDao = housekeepingDao,
        masterOpsDao = masterOpsDao,
        secureVault = secureVault,
        cloudSyncRepository = cloudSyncRepository,
        operationsSyncRepository = operationsSyncRepository
    )

    companion object {
        const val NINE_HOURS_MS = 9L * 3_600_000L
        const val START_SLA_MS = 5L * 60_000L
        const val COMPLETION_SLA_MS = 15L * 60_000L
        const val OTP_EXPIRY_MS = 5L * 60_000L
        const val OTP_RESEND_WINDOW_MS = 15L * 60_000L
        const val OTP_MAX_RESENDS_IN_WINDOW = 5
        const val OTP_MAX_VERIFY_ATTEMPTS = 5
    }

    val floorsFlow: Flow<List<DynamicFloorEntity>> = masterOpsDao.observeAllFloors()
    val areasFlow: Flow<List<DynamicAreaEntity>> = masterOpsDao.observeAllAreas()
    val locationsFlow: Flow<List<DynamicLocationEntity>> = masterOpsDao.observeAllLocations()
    val categoriesFlow: Flow<List<ComplaintCategoryEntity>> = masterOpsDao.observeAllCategories()
    val emergencyUnlocksFlow: Flow<List<EmergencyShiftUnlockEntity>> = masterOpsDao.observeEmergencyUnlocks()
    val complaintHistoryFlow: Flow<List<ComplaintHistoryEntity>> = masterOpsDao.observeAllComplaintHistory()
    val movementSettingsFlow: Flow<MovementSettingsEntity?> = masterOpsDao.observeMovementSettings()
    val movementAlertsFlow: Flow<List<MovementAlertEntity>> = masterOpsDao.observeMovementAlerts()
    val notificationsFlow: Flow<List<AppNotificationEntity>> = masterOpsDao.observeNotifications()
    val appReleasesFlow: Flow<List<AppUpdateReleaseEntity>> = masterOpsDao.observeAllAppReleases()
    val supervisorShiftReportsFlow: Flow<List<SupervisorShiftReportEntity>> = masterOpsDao.observeSupervisorShiftReports()
    val fieldActivityAuditsFlow: Flow<List<FieldActivityAuditEntity>> = masterOpsDao.observeFieldActivityAudits()

    suspend fun ensureMasterBootstrapData() = withContext(Dispatchers.IO) {
        // Assign distinct registered mobile numbers & accurate gender metadata to seeded staff & supervisors
        val phoneSeeds = mapOf(
            "SUP-101" to "+91 9876540101",
            "SUP-102" to "+91 9876540102",
            "EMP001" to "+91 9876540001",
            "EMP002" to "+91 9876540002",
            "EMP003" to "+91 9876540003",
            "EMP004" to "+91 9876540004",
            "EMP005" to "+91 9876540005",
            "EMP006" to "+91 9876540006",
            "EMP007" to "+91 9876540007",
            "KV-1001" to "+91 9876541001",
            "KV-1002" to "+91 9876541002"
        )
        val femaleSeedCodes = setOf("SUP-102", "EMP003", "EMP005", "EMP007", "KV-1002")

        // Ensure dedicated Ladies Supervisor SUP-102 exists alongside Gents Supervisor SUP-101
        if (officeOsDao.findEmployeeByCode("SUP-102") == null) {
            officeOsDao.upsertEmployee(
                EmployeeEntity(
                    id = "emp-sup-102",
                    employeeCode = "SUP-102",
                    fullName = "Meera Krishnan",
                    department = "Facility & Housekeeping",
                    designation = "On-Duty Ladies Supervisor",
                    shiftName = "Morning Shift 08:00–16:00",
                    shiftStartHour = 8,
                    shiftStartMinute = 0,
                    shiftEndHour = 16,
                    shiftEndMinute = 0,
                    passwordHash = secureVault.hashPassword("KVSup@2026"),
                    role = UserRole.SUPERVISOR,
                    isActive = true,
                    syncStatus = SyncState.SYNCED,
                    contactNumber = "+91 9876540102",
                    gender = StaffGender.FEMALE
                )
            )
        }

        phoneSeeds.forEach { (code, phone) ->
            val emp = officeOsDao.findEmployeeByCode(code)
            if (emp != null) {
                val expectedGender = if (code in femaleSeedCodes) StaffGender.FEMALE else StaffGender.MALE
                val needsPhone = emp.contactNumber.isBlank() || emp.contactNumber == "+1 555-019-2000"
                val needsGender = emp.gender != expectedGender && code in femaleSeedCodes
                if (needsPhone || needsGender) {
                    officeOsDao.upsertEmployee(
                        emp.copy(
                            contactNumber = if (needsPhone) phone else emp.contactNumber,
                            gender = if (needsGender) expectedGender else emp.gender
                        )
                    )
                }
            }
        }

        // Ensure Shift-Wise Mobile Numbers & Gender-Matched Supervisors exist even on upgraded databases
        val existingDeployments = officeOsDao.getAllSupervisorsSnapshot()
        if (existingDeployments.none { it.contactType == ShiftContactType.SHIFT_MOBILE }) {
            listOf(
                SupervisorDeploymentEntity(
                    id = "shift-mobile-morning",
                    fullName = "Morning Shift Mobile Desk",
                    roleTitle = "Current Shift Mobile",
                    department = "Shift Control Desk",
                    phoneNumber = "+91 9876500100",
                    shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
                    shiftWindow = "07:00 – 16:00 (Morning Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SHIFT_MOBILE,
                    supervisorGender = StaffGender.ALL,
                    shiftName = "Morning Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "shift-mobile-afternoon",
                    fullName = "Afternoon Shift Mobile Desk",
                    roleTitle = "Current Shift Mobile",
                    department = "Shift Control Desk",
                    phoneNumber = "+91 9876500200",
                    shiftType = SupervisorShiftSlot.STAFF_SHIFT,
                    shiftWindow = "14:00 – 23:00 (Afternoon Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SHIFT_MOBILE,
                    supervisorGender = StaffGender.ALL,
                    shiftName = "Afternoon Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "shift-mobile-night",
                    fullName = "Night Shift Mobile Desk",
                    roleTitle = "Current Shift Mobile",
                    department = "Shift Control Desk",
                    phoneNumber = "+91 9876500300",
                    shiftType = SupervisorShiftSlot.NEXT_SHIFT,
                    shiftWindow = "22:00 – 07:00 (Night Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SHIFT_MOBILE,
                    supervisorGender = StaffGender.ALL,
                    shiftName = "Night Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-gents-morning",
                    fullName = "Rajesh Verma (SUP-101)",
                    roleTitle = "On-Duty Gents Supervisor",
                    department = "Facility & Housekeeping",
                    phoneNumber = "+91 9876540101",
                    shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
                    shiftWindow = "07:00 – 16:00 (Morning Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.MALE,
                    shiftName = "Morning Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-ladies-morning",
                    fullName = "Meera Krishnan (SUP-102)",
                    roleTitle = "On-Duty Ladies Supervisor",
                    department = "Facility & Housekeeping",
                    phoneNumber = "+91 9876540102",
                    shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
                    shiftWindow = "07:00 – 16:00 (Morning Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.FEMALE,
                    shiftName = "Morning Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-gents-afternoon",
                    fullName = "Arjun Dev (SUP-103)",
                    roleTitle = "On-Duty Gents Supervisor",
                    department = "Evening Operations",
                    phoneNumber = "+91 9876540103",
                    shiftType = SupervisorShiftSlot.STAFF_SHIFT,
                    shiftWindow = "14:00 – 23:00 (Afternoon Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.MALE,
                    shiftName = "Afternoon Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-ladies-afternoon",
                    fullName = "Lakshmi Menon (SUP-104)",
                    roleTitle = "On-Duty Ladies Supervisor",
                    department = "Evening Operations",
                    phoneNumber = "+91 9876540104",
                    shiftType = SupervisorShiftSlot.STAFF_SHIFT,
                    shiftWindow = "14:00 – 23:00 (Afternoon Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.FEMALE,
                    shiftName = "Afternoon Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-gents-night",
                    fullName = "Vikram Singh (SUP-105)",
                    roleTitle = "On-Duty Gents Supervisor",
                    department = "Night Operations",
                    phoneNumber = "+91 9876540105",
                    shiftType = SupervisorShiftSlot.NEXT_SHIFT,
                    shiftWindow = "22:00 – 07:00 (Night Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.MALE,
                    shiftName = "Night Shift"
                ),
                SupervisorDeploymentEntity(
                    id = "sup-ladies-night",
                    fullName = "Shalini Rao (SUP-106)",
                    roleTitle = "On-Duty Ladies Supervisor",
                    department = "Night Operations",
                    phoneNumber = "+91 9876540106",
                    shiftType = SupervisorShiftSlot.NEXT_SHIFT,
                    shiftWindow = "22:00 – 07:00 (Night Shift)",
                    isActive = true,
                    contactType = ShiftContactType.SUPERVISOR,
                    supervisorGender = StaffGender.FEMALE,
                    shiftName = "Night Shift"
                )
            ).forEach { officeOsDao.upsertSupervisor(it) }
        }

        // Seed Carelon initial dynamic floor, Workstation Zones (A-D), Pantry Wings (North/South),
        // and Restroom Wings (East/West with Male, Female, Inclusive) if none exist
        if (masterOpsDao.countFloors() == 0) {
            val initialFloors = listOf(
                "Ground Floor",
                "1st Floor",
                "2nd Floor",
                "3rd Floor",
                "4th Floor",
                "5th Floor",
                "6th Floor",
                "7th Floor"
            )
            data class AreaSeed(
                val name: String,
                val areaType: String,
                val genderScope: String,
                val locations: List<Pair<String, String>>
            )
            val areaSeeds = listOf(
                AreaSeed(
                    name = "Zone A",
                    areaType = com.example.data.local.AreaStructureType.WORKSTATION_ZONE,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "Zone A Workstations" to com.example.data.local.RestroomGenderScope.ALL,
                        "Zone A Meeting Rooms" to com.example.data.local.RestroomGenderScope.ALL
                    )
                ),
                AreaSeed(
                    name = "Zone B",
                    areaType = com.example.data.local.AreaStructureType.WORKSTATION_ZONE,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "Zone B Workstations" to com.example.data.local.RestroomGenderScope.ALL,
                        "Zone B Collaboration Bay" to com.example.data.local.RestroomGenderScope.ALL
                    )
                ),
                AreaSeed(
                    name = "Zone C",
                    areaType = com.example.data.local.AreaStructureType.WORKSTATION_ZONE,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "Zone C Workstations" to com.example.data.local.RestroomGenderScope.ALL,
                        "Zone C Corridor" to com.example.data.local.RestroomGenderScope.ALL
                    )
                ),
                AreaSeed(
                    name = "Zone D",
                    areaType = com.example.data.local.AreaStructureType.WORKSTATION_ZONE,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "Zone D Workstations" to com.example.data.local.RestroomGenderScope.ALL,
                        "Zone D Focus Pods" to com.example.data.local.RestroomGenderScope.ALL
                    )
                ),
                AreaSeed(
                    name = "North Wing Pantry",
                    areaType = com.example.data.local.AreaStructureType.PANTRY_WING,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "North Wing Pantry Counter" to com.example.data.local.RestroomGenderScope.ALL,
                        "North Wing Beverage Station" to com.example.data.local.RestroomGenderScope.ALL
                    )
                ),
                AreaSeed(
                    name = "South Wing Pantry",
                    areaType = com.example.data.local.AreaStructureType.PANTRY_WING,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "South Wing Pantry Counter" to com.example.data.local.RestroomGenderScope.ALL,
                        "South Wing Dining Bay" to com.example.data.local.RestroomGenderScope.ALL
                    )
                ),
                AreaSeed(
                    name = "East Wing Restroom",
                    areaType = com.example.data.local.AreaStructureType.RESTROOM_WING,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "East Wing Male Restroom" to com.example.data.local.RestroomGenderScope.MALE,
                        "East Wing Female Restroom" to com.example.data.local.RestroomGenderScope.FEMALE,
                        "East Wing Inclusive Restroom" to com.example.data.local.RestroomGenderScope.INCLUSIVE
                    )
                ),
                AreaSeed(
                    name = "West Wing Restroom",
                    areaType = com.example.data.local.AreaStructureType.RESTROOM_WING,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "West Wing Male Restroom" to com.example.data.local.RestroomGenderScope.MALE,
                        "West Wing Female Restroom" to com.example.data.local.RestroomGenderScope.FEMALE,
                        "West Wing Inclusive Restroom" to com.example.data.local.RestroomGenderScope.INCLUSIVE
                    )
                ),
                // General operational aliases preserved for backward compatibility
                AreaSeed(
                    name = "Restroom",
                    areaType = com.example.data.local.AreaStructureType.RESTROOM_WING,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "Gents Restroom" to com.example.data.local.RestroomGenderScope.MALE,
                        "Ladies Restroom" to com.example.data.local.RestroomGenderScope.FEMALE,
                        "Inclusive Restroom" to com.example.data.local.RestroomGenderScope.INCLUSIVE
                    )
                ),
                AreaSeed(
                    name = "Pantry",
                    areaType = com.example.data.local.AreaStructureType.PANTRY_WING,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "Main Pantry" to com.example.data.local.RestroomGenderScope.ALL,
                        "Coffee & Water Station" to com.example.data.local.RestroomGenderScope.ALL
                    )
                ),
                AreaSeed(
                    name = "Workstation",
                    areaType = com.example.data.local.AreaStructureType.WORKSTATION_ZONE,
                    genderScope = com.example.data.local.RestroomGenderScope.ALL,
                    locations = listOf(
                        "Bay A Workstations" to com.example.data.local.RestroomGenderScope.ALL,
                        "Bay B Workstations" to com.example.data.local.RestroomGenderScope.ALL
                    )
                )
            )
            initialFloors.forEachIndexed { floorIdx, floorName ->
                val floorId = "floor-$floorIdx"
                masterOpsDao.upsertFloor(
                    DynamicFloorEntity(
                        id = floorId,
                        name = floorName,
                        sortOrder = floorIdx,
                        isActive = true,
                        companyId = "comp-carelon"
                    )
                )
                areaSeeds.forEachIndexed { areaIdx, seed ->
                    val areaId = "area-$floorIdx-$areaIdx"
                    masterOpsDao.upsertArea(
                        DynamicAreaEntity(
                            id = areaId,
                            floorId = floorId,
                            name = seed.name,
                            sortOrder = areaIdx,
                            isActive = true,
                            companyId = "comp-carelon",
                            areaType = seed.areaType,
                            genderScope = seed.genderScope
                        )
                    )
                    seed.locations.forEachIndexed { locIdx, (locName, locGender) ->
                        masterOpsDao.upsertLocation(
                            DynamicLocationEntity(
                                id = "loc-$floorIdx-$areaIdx-$locIdx",
                                floorId = floorId,
                                areaId = areaId,
                                name = locName,
                                sortOrder = locIdx,
                                isActive = true,
                                companyId = "comp-carelon",
                                genderScope = locGender
                            )
                        )
                    }
                }
            }
        }

        if (masterOpsDao.countCategories() == 0) {
            listOf(
                "Restroom Cleaning",
                "Water Spill / Slip Hazard",
                "Pantry Hygiene",
                "Trash / Bin Overflow",
                "Workstation Dust & Glass",
                "Odor & Sanitization",
                "Supplies Refill (Soap / Tissue)"
            ).forEachIndexed { idx, name ->
                masterOpsDao.upsertCategory(
                    ComplaintCategoryEntity(
                        id = "cat-$idx",
                        name = name,
                        sortOrder = idx,
                        isActive = true
                    )
                )
            }
        }

        if (masterOpsDao.getMovementSettingsSnapshot() == null) {
            masterOpsDao.upsertMovementSettings(
                MovementSettingsEntity(
                    id = "default",
                    isEnabled = true,
                    inactivityThresholdMinutes = 15,
                    locationToleranceMeters = 15f,
                    monitoringStartHour = 0,
                    monitoringEndHour = 23,
                    updatedByCode = "SYSTEM"
                )
            )
        }
    }

    // ============================================================================================
    // 1. OTP LOGIN & TWO-STEP APP LOGOUT (PRESERVING ACTIVE SHIFT)
    // ============================================================================================

    suspend fun requestOtp(
        employeeCode: String,
        mobileNumber: String,
        purpose: String,
        expectedPortalRole: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<OtpDispatchResult> = withContext(Dispatchers.IO) {
        ensureMasterBootstrapData()
        val cleanCode = employeeCode.trim()
        val inputDigits = normalizePhoneDigits(mobileNumber)
        if (cleanCode.isBlank() || inputDigits.length < 10) {
            return@withContext Result.failure(IllegalArgumentException("Enter valid Admin-provided ID and 10-digit registered mobile number."))
        }

        val employee = officeOsDao.findEmployeeByCode(cleanCode)
            ?: return@withContext Result.failure(IllegalArgumentException("Employee ID '$cleanCode' is not registered. Contact Admin."))

        if (!employee.isActive) {
            return@withContext Result.failure(IllegalStateException("Account '$cleanCode' is deactivated by Administrator."))
        }

        if (employee.role == UserRole.ADMIN) {
            return@withContext Result.failure(IllegalArgumentException("Admin uses Admin ID and Password login."))
        }

        if (expectedPortalRole != null && employee.role != expectedPortalRole) {
            val expectedName = if (employee.role == UserRole.SUPERVISOR) "Supervisor" else "Staff"
            return@withContext Result.failure(IllegalArgumentException("Account '$cleanCode' belongs to the $expectedName portal."))
        }

        val registeredDigits = normalizePhoneDigits(employee.contactNumber)
        if (registeredDigits.length < 10 || registeredDigits != inputDigits) {
            return@withContext Result.failure(IllegalArgumentException("Mobile number does not match Admin-registered number for $cleanCode."))
        }

        val recentCount = masterOpsDao.countRecentOtps(
            employeeId = employee.id,
            purpose = purpose,
            sinceMillis = nowMillis - OTP_RESEND_WINDOW_MS
        )
        if (recentCount >= OTP_MAX_RESENDS_IN_WINDOW) {
            return@withContext Result.failure(IllegalStateException("OTP resend limit reached ($OTP_MAX_RESENDS_IN_WINDOW per 15 min). Please wait before requesting again."))
        }

        val rawOtp = (100_000 + secureRandom.nextInt(900_000)).toString()
        val challenge = OtpChallengeEntity(
            employeeId = employee.id,
            employeeCode = employee.employeeCode,
            phoneDigits = registeredDigits,
            purpose = purpose,
            otpHash = hashOtp(employee.id, registeredDigits, purpose, rawOtp),
            previewCodeForOfflineTesting = rawOtp,
            expiresAt = nowMillis + OTP_EXPIRY_MS,
            attempts = 0,
            maxAttempts = OTP_MAX_VERIFY_ATTEMPTS,
            used = false,
            createdAt = nowMillis
        )
        masterOpsDao.insertOtpChallenge(challenge)

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = "OTP_REQUESTED_$purpose",
                detail = "Issued 6-digit OTP to registered mobile ending in ${registeredDigits.takeLast(4)}.",
                severity = "INFO"
            )
        )

        Result.success(
            OtpDispatchResult(
                challengeId = challenge.id,
                maskedPhone = "******${registeredDigits.takeLast(4)}",
                expiresAt = challenge.expiresAt,
                offlineDemoOtp = rawOtp
            )
        )
    }

    suspend fun verifyLoginOtp(
        employeeCode: String,
        mobileNumber: String,
        otpInput: String,
        expectedPortalRole: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        val verification = verifyOtpInternal(
            employeeCode = employeeCode,
            mobileNumber = mobileNumber,
            otpInput = otpInput,
            purpose = OtpPurpose.LOGIN,
            expectedPortalRole = expectedPortalRole,
            nowMillis = nowMillis
        )
        val employee = verification.getOrElse { return@withContext Result.failure(it) }

        if (employee.role == UserRole.EMPLOYEE) {
            // Save enrolled staff identity for Stage 2 Shift Login inside the app
            secureVault.saveEnrolledStaffCredentials(
                userId = employee.id,
                employeeCode = employee.employeeCode,
                rawPassword = "" // OTP-authenticated, no plaintext password stored
            )
            secureVault.recordPrivacyConsent(nowMillis)
            // If an active shift was already preserved from an earlier App Logout, re-enter session cleanly
            val activeShift = officeOsDao.getActiveSession(employee.id)
            if (activeShift != null) {
                secureVault.saveSession(
                    userId = employee.id,
                    employeeCode = employee.employeeCode,
                    role = UserRole.EMPLOYEE,
                    token = "otp-jwt-${UUID.randomUUID()}",
                    shiftActive = true
                )
            }
        } else {
            secureVault.saveSession(
                userId = employee.id,
                employeeCode = employee.employeeCode,
                role = employee.role,
                token = "otp-jwt-${UUID.randomUUID()}",
                shiftActive = false
            )
        }

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = "OTP_LOGIN_VERIFIED",
                detail = "Verified 6-digit mobile OTP login for ${employee.role} (${employee.employeeCode}).",
                severity = "INFO"
            )
        )
        Result.success(employee)
    }

    /**
     * Two-step Phone + OTP Application Logout.
     * CRITICAL RULE: App logout MUST NOT end or alter an active shift in the database.
     */
    suspend fun verifyAppLogoutOtpPreservingShift(
        user: EmployeeEntity,
        mobileNumber: String,
        otpInput: String,
        nowMillis: Long = System.currentTimeMillis(),
        currentElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val activeShiftBefore = officeOsDao.getActiveSession(user.id)
        val policy = workplaceModeDao?.getDutyRestrictionPolicy()
            ?: if (workplaceModeDao != null) DutyRestrictionPolicyEntity() else DutyRestrictionPolicyEntity(restrictionsEnabled = false)
        val modeConfig = workplaceModeDao?.getModeConfig() ?: WorkplaceModeConfigEntity()

        // SECURITY FIX: Prevent staff from using App Logout (OTP) to escape Duty Hours phone restrictions early!
        if (user.role == UserRole.EMPLOYEE && activeShiftBefore != null) {
            val enforced = policy.shouldEnforceRestrictions(
                activeWorkplaceMode = modeConfig.activeMode,
                emergencyUnlocked = activeShiftBefore.emergencyUnlocked
            )
            val lockEval = activeShiftBefore.evaluateShiftLock(
                wallNowMillis = nowMillis,
                currentElapsedRealtimeMs = currentElapsedRealtimeMs,
                blockClockTampering = policy.blockClockTampering
            )
            if (enforced && !lockEval.canLogout) {
                val hrs = lockEval.remainingMillis / 3_600_000L
                val mins = (lockEval.remainingMillis % 3_600_000L) / 60_000L
                notifySupervisorEarlyLogoutInternal(
                    employee = user,
                    shift = activeShiftBefore,
                    eventType = "Blocked Early OTP App Logout Attempt",
                    reason = "Duty Hours phone restrictions active (${hrs}h ${mins}m remaining). App Logout blocked to prevent restriction bypass.",
                    nowMillis = nowMillis
                )
                officeOsDao.insertAuditLog(
                    SecurityAuditEntity(
                        actorCode = user.employeeCode,
                        action = "EARLY_OTP_LOGOUT_BLOCKED",
                        detail = "Blocked App Logout (OTP) during locked Duty Mode shift (${hrs}h ${mins}m remaining). Admin Emergency Unlock required.",
                        severity = "HIGH"
                    )
                )
                return@withContext Result.failure(
                    IllegalStateException(
                        "App Logout is blocked while Duty Hours Phone Restrictions are active (${hrs}h ${mins}m remaining). " +
                            "Only Admin Emergency Unlock can unlock the phone before shift completion."
                    )
                )
            }
        }

        val verification = verifyOtpInternal(
            employeeCode = user.employeeCode,
            mobileNumber = mobileNumber,
            otpInput = otpInput,
            purpose = OtpPurpose.APP_LOGOUT,
            expectedPortalRole = user.role,
            nowMillis = nowMillis
        )
        verification.getOrElse { return@withContext Result.failure(it) }

        // Clear ONLY app session token — never clock out or touch attendance_sessions!
        secureVault.clearSession()

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = user.employeeCode,
                action = "APP_LOGOUT_OTP_VERIFIED",
                detail = if (activeShiftBefore != null) {
                    "App logout verified via OTP. Active shift ${activeShiftBefore.id} preserved in database."
                } else {
                    "App logout verified via OTP (no active shift)."
                },
                severity = "INFO"
            )
        )
        Result.success(activeShiftBefore != null)
    }

    private suspend fun verifyOtpInternal(
        employeeCode: String,
        mobileNumber: String,
        otpInput: String,
        purpose: String,
        expectedPortalRole: String?,
        nowMillis: Long
    ): Result<EmployeeEntity> {
        val cleanCode = employeeCode.trim()
        val inputDigits = normalizePhoneDigits(mobileNumber)
        val cleanOtp = otpInput.trim()

        val employee = officeOsDao.findEmployeeByCode(cleanCode)
            ?: return Result.failure(IllegalArgumentException("Employee '$cleanCode' not found."))
        if (!employee.isActive) {
            return Result.failure(IllegalStateException("Account '$cleanCode' is inactive."))
        }
        if (expectedPortalRole != null && employee.role != expectedPortalRole) {
            return Result.failure(IllegalArgumentException("Role mismatch for '$cleanCode'."))
        }

        val challenge = masterOpsDao.getLatestActiveOtp(inputDigits, purpose)
            ?: return Result.failure(IllegalStateException("No active OTP found. Request a new 6-digit OTP."))

        if (challenge.employeeId != employee.id) {
            return Result.failure(IllegalArgumentException("OTP does not match Employee ID '$cleanCode'."))
        }
        if (nowMillis > challenge.expiresAt) {
            masterOpsDao.markOtpUsed(challenge.id)
            return Result.failure(IllegalStateException("OTP has expired. Request a new OTP."))
        }
        if (challenge.attempts >= challenge.maxAttempts) {
            masterOpsDao.markOtpUsed(challenge.id)
            return Result.failure(IllegalStateException("Maximum OTP attempts (${challenge.maxAttempts}) exceeded. Request a new OTP."))
        }

        val candidateHash = hashOtp(employee.id, inputDigits, purpose, cleanOtp)
        if (!constantTimeEquals(candidateHash, challenge.otpHash)) {
            masterOpsDao.incrementOtpAttempts(challenge.id)
            val left = (challenge.maxAttempts - (challenge.attempts + 1)).coerceAtLeast(0)
            return Result.failure(IllegalArgumentException("Invalid OTP code. $left attempt(s) remaining."))
        }

        masterOpsDao.markOtpUsed(challenge.id)
        return Result.success(employee)
    }

    // ============================================================================================
    // 2. SHIFT ATTENDANCE, 9-HOUR SERVER-TIME LOCK & ADMIN EMERGENCY UNLOCK
    // ============================================================================================

    suspend fun startFloorShift(
        employee: EmployeeEntity,
        selectedFloorOverride: String? = null,
        selectedAreaOverride: String? = null,
        serverNowMillis: Long = System.currentTimeMillis(),
        currentElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    ): Result<AttendanceSessionEntity> = withContext(Dispatchers.IO) {
        val existing = officeOsDao.getActiveSession(employee.id)
        if (existing != null) return@withContext Result.success(existing)

        val assignments = housekeepingDao.getActiveAssignmentsForEmployee(employee.id)
        val primaryFloor = selectedFloorOverride?.takeIf { it.isNotBlank() }
            ?: assignments.firstOrNull()?.floorName
            ?: employee.assignedFloorName.ifBlank { "7th Floor" }
        val primaryArea = selectedAreaOverride?.takeIf { it.isNotBlank() }
            ?: assignments.firstOrNull()?.areaName
            ?: employee.assignedAreaName.ifBlank { "Pantry" }

        val policy = workplaceModeDao?.getDutyRestrictionPolicy() ?: DutyRestrictionPolicyEntity()
        val durationMinutes = policy.shiftDurationMinutes.coerceIn(30, 24 * 60)
        val durationMs = durationMinutes * 60_000L

        val session = AttendanceSessionEntity(
            id = UUID.randomUUID().toString(),
            companyId = employee.companyId,
            employeeId = employee.id,
            employeeCode = employee.employeeCode,
            employeeName = employee.fullName,
            dateKey = dateKeyFormat.format(Date(serverNowMillis)),
            clockInAt = serverNowMillis,
            status = ShiftStatus.ACTIVE,
            assignedFloorName = primaryFloor,
            assignedAreaName = primaryArea,
            serverClockInAt = serverNowMillis,
            nineHourUnlockAt = serverNowMillis + durationMs,
            emergencyUnlocked = false,
            emergencyUnlockReason = "",
            clockInElapsedRealtimeMs = currentElapsedRealtimeMs,
            accumulatedDutyMsBeforeReboot = 0L,
            configuredShiftDurationMinutes = durationMinutes,
            syncStatus = SyncState.PENDING
        )
        officeOsDao.upsertAttendance(session)
        syncAttendanceForCompany(employee, employee.employeeCode)
        secureVault.saveDutyLockCheckpoint(
            active = true,
            shiftId = session.id,
            durationMinutes = durationMinutes,
            wallCheckpointMs = serverNowMillis
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = "SHIFT_LOGIN_FLOOR",
                detail = "Started ${durationMinutes / 60}h ${durationMinutes % 60}m Duty Mode shift on $primaryFloor ($primaryArea).",
                severity = "INFO"
            )
        )
        Result.success(session)
    }

    /**
     * Enforces the Admin-configured shift duration restriction (default 9 hours) on Shift Logout
     * with monotonic elapsedRealtime clock-tamper defense.
     * Normal staff can NEVER bypass the shift lock unless an Admin performs Local or Remote Emergency Unlock.
     */
    suspend fun attemptShiftLogout(
        employee: EmployeeEntity,
        serverNowMillis: Long = System.currentTimeMillis(),
        currentElapsedRealtimeMs: Long? = null
    ): Result<AttendanceSessionEntity?> = withContext(Dispatchers.IO) {
        val active = officeOsDao.getActiveSession(employee.id)
            ?: return@withContext Result.success(null)

        val policy = workplaceModeDao?.getDutyRestrictionPolicy() ?: DutyRestrictionPolicyEntity()
        val eval = active.evaluateShiftLock(
            wallNowMillis = serverNowMillis,
            currentElapsedRealtimeMs = currentElapsedRealtimeMs,
            blockClockTampering = policy.blockClockTampering
        )

        if (eval.clockTamperingDetected) {
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = employee.employeeCode,
                    action = "CLOCK_TAMPER_DETECTED",
                    detail = "System date/time jumped ahead by ${eval.wallClockSkewMillis / 60_000L} min vs monotonic uptime during shift ${active.id.take(8)}. Early logout blocked.",
                    severity = "CRITICAL"
                )
            )
            notifySupervisorEarlyLogoutInternal(
                employee = employee,
                shift = active,
                eventType = "Device Date/Time Tampering Detected",
                reason = "System clock jumped ahead by ${eval.wallClockSkewMillis / 60_000L} min while attempting early logout.",
                nowMillis = serverNowMillis
            )
            return@withContext Result.failure(
                SecurityException(
                    "System date/time manipulation detected (${eval.wallClockSkewMillis / 60_000L}m clock skew). " +
                        "Shift logout remains locked. Supervisor and Admin security log have been notified."
                )
            )
        }

        if (!eval.canLogout) {
            val remainingMs = eval.remainingMillis
            val hrs = remainingMs / 3_600_000L
            val mins = (remainingMs % 3_600_000L) / 60_000L
            val durationHoursLabel = "${active.configuredShiftDurationMinutes / 60}h" +
                if (active.configuredShiftDurationMinutes % 60 > 0) " ${active.configuredShiftDurationMinutes % 60}m" else ""
            notifySupervisorEarlyLogoutInternal(
                employee = employee,
                shift = active,
                eventType = "Early Shift Logout Attempted (Blocked)",
                reason = "Attempted shift logout with ${hrs}h ${mins}m still remaining before $durationHoursLabel duty completion.",
                nowMillis = serverNowMillis
            )
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = employee.employeeCode,
                    action = "EARLY_SHIFT_LOGOUT_BLOCKED",
                    detail = "Blocked unauthorized early shift logout (${hrs}h ${mins}m remaining of $durationHoursLabel shift).",
                    severity = "HIGH"
                )
            )
            return@withContext Result.failure(
                IllegalStateException(
                    "Shift Logout is locked for $durationHoursLabel from Shift Login (${hrs}h ${mins}m remaining). " +
                        "Supervisor has been notified. Only an authorized Admin can grant Emergency Unlock."
                )
            )
        }

        val completed = active.copy(
            clockOutAt = serverNowMillis,
            status = ShiftStatus.COMPLETED,
            syncStatus = SyncState.PENDING
        )
        officeOsDao.updateAttendance(completed)
        syncAttendanceForCompany(employee, employee.employeeCode)
        secureVault.saveDutyLockCheckpoint(active = false, shiftId = null)

        if (serverNowMillis < active.nineHourUnlockAt) {
            notifySupervisorEarlyLogoutInternal(
                employee = employee,
                shift = completed,
                eventType = "Early Shift Logout Completed (<Shift Duration)",
                reason = active.emergencyUnlockReason.ifBlank { "Admin Emergency Unlock" },
                nowMillis = serverNowMillis
            )
        }

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = if (active.emergencyUnlocked) "SHIFT_LOGOUT_EMERGENCY_UNLOCKED" else "SHIFT_LOGOUT_9HR_COMPLETED",
                detail = if (active.emergencyUnlocked) {
                    "Completed early Shift Logout via Admin Emergency Unlock (${active.emergencyUnlockReason})."
                } else {
                    "Completed authorized ${active.configuredShiftDurationMinutes / 60}h shift logout and released Duty Mode phone restrictions."
                },
                severity = "INFO"
            )
        )
        Result.success(completed)
    }

    suspend fun notifySupervisorEarlyLogoutIfUnderNineHours(
        employee: EmployeeEntity,
        shift: AttendanceSessionEntity,
        eventType: String,
        reason: String,
        nowMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (nowMillis < shift.nineHourUnlockAt) {
            notifySupervisorEarlyLogoutInternal(employee, shift, eventType, reason, nowMillis)
        }
    }

    private suspend fun notifySupervisorEarlyLogoutInternal(
        employee: EmployeeEntity,
        shift: AttendanceSessionEntity,
        eventType: String,
        reason: String,
        nowMillis: Long
    ) {
        val workedMs = (nowMillis - shift.clockInAt).coerceAtLeast(0L)
        val workedHrs = workedMs / 3_600_000L
        val workedMins = (workedMs % 3_600_000L) / 60_000L

        val shortMs = (shift.nineHourUnlockAt - nowMillis).coerceAtLeast(0L)
        val shortHrs = shortMs / 3_600_000L
        val shortMins = (shortMs % 3_600_000L) / 60_000L

        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
        val loginTime = timeFmt.format(Date(shift.clockInAt))
        val logoutTime = timeFmt.format(Date(nowMillis))
        val phone = employee.contactNumber.ifBlank { "Not registered" }
        val floorArea = listOf(shift.assignedFloorName, shift.assignedAreaName)
            .filter { it.isNotBlank() }
            .joinToString(" • ")
            .ifBlank { "Assigned Floor" }

        val title = "Early Logout (<9h) • ${employee.employeeCode}"
        val body = buildString {
            append("${employee.fullName} (${employee.employeeCode}) • Mobile: $phone • ")
            append("$floorArea • Shift Login: $loginTime • Logout: $logoutTime • ")
            append("Worked: ${workedHrs}h ${workedMins}m (${shortHrs}h ${shortMins}m short of 9h) • ")
            append(eventType)
            if (reason.isNotBlank()) append(" — $reason")
        }

        masterOpsDao.insertNotification(
            AppNotificationEntity(
                targetRole = UserRole.SUPERVISOR,
                targetFloor = shift.assignedFloorName,
                title = title,
                message = body,
                soundEnabled = true,
                createdAt = nowMillis
            )
        )
        HousekeepingNotificationHelper.notifyEvent(
            context = context,
            title = title,
            message = body,
            movementAlertStaffId = employee.id,
            openWorkLauncher = false
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = employee.employeeCode,
                action = "EARLY_LOGOUT_SUPERVISOR_NOTIFIED",
                detail = body,
                severity = "WARN"
            )
        )
    }

    suspend fun adminEmergencyUnlockShift(
        admin: EmployeeEntity,
        targetEmployeeId: String,
        reason: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<EmergencyShiftUnlockEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only authorized Administrators can issue Emergency Shift Unlock."))
        }
        val cleanReason = reason.trim()
        if (cleanReason.length < 4) {
            return@withContext Result.failure(IllegalArgumentException("Enter a clear emergency reason before unlocking."))
        }

        val activeShift = officeOsDao.getActiveSession(targetEmployeeId)
            ?: return@withContext Result.failure(IllegalStateException("Target staff member does not have an active shift."))

        val unlockedShift = activeShift.copy(
            emergencyUnlocked = true,
            emergencyUnlockReason = cleanReason,
            syncStatus = SyncState.PENDING
        )
        officeOsDao.updateAttendance(unlockedShift)
        syncAttendanceForCompany(officeOsDao.findEmployeeById(targetEmployeeId), admin.employeeCode)

        val auditRecord = EmergencyShiftUnlockEntity(
            shiftId = activeShift.id,
            employeeId = activeShift.employeeId,
            employeeCode = activeShift.employeeCode,
            employeeName = activeShift.employeeName,
            adminCode = admin.employeeCode,
            reason = cleanReason,
            unlockedAt = nowMillis
        )
        masterOpsDao.insertEmergencyUnlock(auditRecord)

        val notifTitle = "Emergency Shift Logout Unlocked"
        val notifBody = "Admin ${admin.employeeCode} unlocked early Shift Logout for ${activeShift.employeeCode}. Reason: $cleanReason"
        masterOpsDao.insertNotification(
            AppNotificationEntity(
                targetRole = UserRole.EMPLOYEE,
                targetUserId = activeShift.employeeId,
                targetFloor = activeShift.assignedFloorName,
                title = notifTitle,
                message = notifBody,
                soundEnabled = true,
                createdAt = nowMillis
            )
        )
        HousekeepingNotificationHelper.notifyEvent(
            context = context,
            title = notifTitle,
            message = notifBody,
            openWorkLauncher = true
        )

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "ADMIN_EMERGENCY_SHIFT_UNLOCK",
                detail = "Unlocked 9-hour shift logout for ${activeShift.employeeCode} (${activeShift.employeeName}). Reason: $cleanReason",
                severity = "WARN"
            )
        )
        Result.success(auditRecord)
    }

    // ============================================================================================
    // 3. DYNAMIC FLOOR -> AREA -> LOCATION & CATEGORY MANAGEMENT (ADMIN ONLY)
    // ============================================================================================

    suspend fun addDynamicFloor(admin: EmployeeEntity, name: String): Result<DynamicFloorEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) return@withContext Result.failure(SecurityException("Admin only."))
        val clean = name.trim()
        if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("Floor name cannot be blank."))
        val count = masterOpsDao.countFloors()
        val entity = DynamicFloorEntity(name = clean, sortOrder = count, isActive = true)
        masterOpsDao.upsertFloor(entity)
        // Automatically provision default areas for immediate operational usability
        listOf("Restroom", "Pantry", "Workstation").forEachIndexed { idx, areaName ->
            val area = DynamicAreaEntity(floorId = entity.id, name = areaName, sortOrder = idx, isActive = true)
            masterOpsDao.upsertArea(area)
            masterOpsDao.upsertLocation(
                DynamicLocationEntity(floorId = entity.id, areaId = area.id, name = "Main $areaName", sortOrder = 0, isActive = true)
            )
        }
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "DYNAMIC_FLOOR_ADDED",
                detail = "Added active floor '$clean' to dynamic building configuration.",
                severity = "INFO"
            )
        )
        operationsSyncRepository?.publishOrgStructure(actorCode = admin.employeeCode)
        Result.success(entity)
    }

    suspend fun toggleDynamicFloor(admin: EmployeeEntity, floor: DynamicFloorEntity, active: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) return@withContext Result.failure(SecurityException("Admin only."))
        masterOpsDao.upsertFloor(floor.copy(isActive = active, updatedAt = System.currentTimeMillis()))
        operationsSyncRepository?.publishOrgStructure(actorCode = admin.employeeCode)
        Result.success(Unit)
    }

    suspend fun addDynamicArea(admin: EmployeeEntity, floorId: String, areaName: String): Result<DynamicAreaEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) return@withContext Result.failure(SecurityException("Admin only."))
        val clean = areaName.trim()
        if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("Area name cannot be blank."))
        val existing = masterOpsDao.getActiveAreasForFloor(floorId)
        val area = DynamicAreaEntity(floorId = floorId, name = clean, sortOrder = existing.size, isActive = true)
        masterOpsDao.upsertArea(area)
        operationsSyncRepository?.publishOrgStructure(actorCode = admin.employeeCode)
        Result.success(area)
    }

    suspend fun addDynamicLocation(
        admin: EmployeeEntity,
        floorId: String,
        areaId: String,
        locationName: String
    ): Result<DynamicLocationEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) return@withContext Result.failure(SecurityException("Admin only."))
        val clean = locationName.trim()
        if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("Location name cannot be blank."))
        val existing = masterOpsDao.getActiveLocationsForArea(areaId)
        val loc = DynamicLocationEntity(floorId = floorId, areaId = areaId, name = clean, sortOrder = existing.size, isActive = true)
        masterOpsDao.upsertLocation(loc)
        operationsSyncRepository?.publishOrgStructure(actorCode = admin.employeeCode)
        Result.success(loc)
    }

    suspend fun addComplaintCategory(admin: EmployeeEntity, name: String): Result<ComplaintCategoryEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) return@withContext Result.failure(SecurityException("Admin only."))
        val clean = name.trim()
        if (clean.isBlank()) return@withContext Result.failure(IllegalArgumentException("Category name cannot be blank."))
        val cat = ComplaintCategoryEntity(name = clean, sortOrder = masterOpsDao.countCategories(), isActive = true)
        masterOpsDao.upsertCategory(cat)
        operationsSyncRepository?.publishOrgStructure(actorCode = admin.employeeCode)
        Result.success(cat)
    }

    // ============================================================================================
    // 4. 4-STEP COMPLAINT REPORTING, FLOOR ISOLATION, ATOMIC CLAIM, 5m/15m SLA & MANDATORY PHOTO
    // ============================================================================================

    suspend fun submitFourStepComplaint(
        reporter: EmployeeEntity,
        floorName: String,
        areaName: String,
        specificLocation: String,
        category: String,
        priority: String,
        description: String,
        beforePhotoPath: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<CleaningComplaintEntity> = withContext(Dispatchers.IO) {
        if (floorName.isBlank() || areaName.isBlank() || specificLocation.isBlank() || description.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Complete all 4 steps (Floor, Area, Location, Details) before submitting."))
        }

        val count = housekeepingDao.countComplaints() + 1
        val ticketCode = "CMP-${(1000 + count)}"

        val allZones = housekeepingDao.getAllZonesSnapshot()
        val matchedZone = allZones.firstOrNull {
            it.floorName.equals(floorName, ignoreCase = true) &&
                it.areaName.contains(areaName, ignoreCase = true)
        } ?: allZones.firstOrNull { it.floorName.equals(floorName, ignoreCase = true) }

        val zoneId = matchedZone?.id ?: "dyn-${floorName.lowercase().replace(" ", "_")}"
        val qrCode = matchedZone?.qrCode ?: "DYN-${floorName.take(3).uppercase()}"

        val activeAssignments = housekeepingDao.getAllAssignmentsSnapshot().filter {
            it.isActive && it.floorName.equals(floorName, ignoreCase = true)
        }
        val preferredAssignee = activeAssignments.firstOrNull {
            it.areaName.contains(areaName, ignoreCase = true)
        } ?: activeAssignments.firstOrNull()

        val complaint = CleaningComplaintEntity(
            ticketCode = ticketCode,
            zoneId = zoneId,
            qrCode = qrCode,
            building = matchedZone?.building ?: "Tower A (HQ)",
            floorName = floorName.trim(),
            wing = areaName.trim(),
            areaName = specificLocation.trim(),
            category = category.trim().ifBlank { "General Housekeeping" },
            description = description.trim(),
            priority = priority,
            beforePhotoPath = beforePhotoPath,
            reportedById = reporter.id,
            reportedByCode = reporter.employeeCode,
            reportedByName = reporter.fullName,
            assignedEmployeeId = preferredAssignee?.employeeId,
            assignedEmployeeCode = preferredAssignee?.employeeCode,
            assignedEmployeeName = preferredAssignee?.employeeName,
            status = if (preferredAssignee != null) ComplaintStatus.ASSIGNED else ComplaintStatus.SUBMITTED,
            reportedAt = nowMillis,
            dueAt = nowMillis + ComplaintPriority.slaMinutes(priority) * 60_000L,
            startDeadlineAt = nowMillis + START_SLA_MS,
            completionDeadlineAt = null,
            syncStatus = SyncState.PENDING
        )
        housekeepingDao.upsertComplaint(complaint)
        operationsSyncRepository?.publishComplaintWithMedia(complaint, reporter.companyId.ifBlank { null })

        masterOpsDao.insertComplaintHistory(
            ComplaintHistoryEntity(
                complaintId = complaint.id,
                ticketCode = complaint.ticketCode,
                eventType = "CREATED",
                actorId = reporter.id,
                actorCode = reporter.employeeCode,
                actorName = reporter.fullName,
                actorRole = reporter.role,
                details = "Reported on $floorName -> $areaName -> $specificLocation ($category, $priority).",
                createdAt = nowMillis
            )
        )

        val notifTitle = "New Floor Complaint • $ticketCode"
        val notifBody = "$floorName • $areaName ($specificLocation) — $category. Start within 5 min."
        masterOpsDao.insertNotification(
            AppNotificationEntity(
                targetRole = UserRole.EMPLOYEE,
                targetUserId = preferredAssignee?.employeeId,
                targetFloor = floorName,
                complaintId = complaint.id,
                title = notifTitle,
                message = notifBody,
                soundEnabled = true,
                createdAt = nowMillis
            )
        )
        HousekeepingNotificationHelper.notifyEvent(
            context = context,
            title = notifTitle,
            message = notifBody,
            complaintId = complaint.id,
            openWorkLauncher = true
        )

        Result.success(complaint)
    }

    /**
     * Strict Floor-Wise Complaint Visibility:
     * - Admins & Supervisors see all complaints.
     * - Normal staff ONLY see complaints on their authorized floor (assigned floor / active shift floor)
     *   or explicitly assigned to them. They can NEVER see other floors' complaints.
     */
    fun getAuthorizedComplaints(
        user: EmployeeEntity,
        allComplaints: List<CleaningComplaintEntity>,
        activeShift: AttendanceSessionEntity?,
        userAssignments: List<FloorAssignmentEntity> = emptyList()
    ): List<CleaningComplaintEntity> {
        if (user.role == UserRole.ADMIN || user.role == UserRole.SUPERVISOR) {
            return allComplaints
        }
        val authorizedFloors = buildSet {
            activeShift?.assignedFloorName?.takeIf { it.isNotBlank() }?.let { add(it.trim().lowercase()) }
            userAssignments.filter { it.isActive && it.employeeId == user.id }
                .forEach { add(it.floorName.trim().lowercase()) }
            // Fallback from staff department label if shift & assignment not yet created
            val deptFloor = Regex("(Ground Floor|[1-9](?:st|nd|rd|th) Floor)", RegexOption.IGNORE_CASE)
                .find(user.department)?.value
            if (!deptFloor.isNullOrBlank()) add(deptFloor.lowercase())
        }
        return allComplaints.filter { c ->
            c.assignedEmployeeId == user.id || c.floorName.trim().lowercase() in authorizedFloors
        }
    }

    /**
     * Atomic "WORK IN PROGRESS" claim locking:
     * Prevents two staff members on the same floor from simultaneously claiming the same complaint.
     * Sets 15-minute completion SLA deadline strictly from the claim timestamp.
     */
    suspend fun claimComplaintAtomically(
        staff: EmployeeEntity,
        complaintId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<CleaningComplaintEntity> = withContext(Dispatchers.IO) {
        claimMutex.withLock {
            val existing = housekeepingDao.findComplaintById(complaintId)
                ?: return@withContext Result.failure(IllegalArgumentException("Complaint not found."))

            if (existing.isClosed()) {
                return@withContext Result.failure(IllegalStateException("Complaint ${existing.ticketCode} is already closed."))
            }

            // Enforce strict floor authorization for staff
            if (staff.role == UserRole.EMPLOYEE) {
                val activeShift = officeOsDao.getActiveSession(staff.id)
                val assignments = housekeepingDao.getActiveAssignmentsForEmployee(staff.id)
                val allowed = getAuthorizedComplaints(staff, listOf(existing), activeShift, assignments)
                if (allowed.isEmpty()) {
                    return@withContext Result.failure(
                        SecurityException("Access denied: ${existing.ticketCode} belongs to ${existing.floorName}, not your assigned floor.")
                    )
                }
            }

            // Atomic lock check: if another staff already started work, reject cleanly
            if (existing.startedAt != null &&
                existing.assignedEmployeeId != null &&
                existing.assignedEmployeeId != staff.id
            ) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "${existing.ticketCode} is already claimed (WORK IN PROGRESS) by ${existing.assignedEmployeeName ?: existing.assignedEmployeeCode}."
                    )
                )
            }

            val updated = existing.copy(
                assignedEmployeeId = staff.id,
                assignedEmployeeCode = staff.employeeCode,
                assignedEmployeeName = staff.fullName,
                status = ComplaintStatus.IN_PROGRESS,
                acceptedAt = existing.acceptedAt ?: nowMillis,
                startedAt = nowMillis,
                completionDeadlineAt = nowMillis + COMPLETION_SLA_MS,
                syncStatus = SyncState.PENDING
            )
            housekeepingDao.updateComplaint(updated)
            operationsSyncRepository?.publishComplaintWithMedia(updated, staff.companyId.ifBlank { null })

            masterOpsDao.insertComplaintHistory(
                ComplaintHistoryEntity(
                    complaintId = updated.id,
                    ticketCode = updated.ticketCode,
                    eventType = "WORK_IN_PROGRESS",
                    actorId = staff.id,
                    actorCode = staff.employeeCode,
                    actorName = staff.fullName,
                    actorRole = staff.role,
                    details = "Claimed complaint atomically; 15-minute completion SLA started.",
                    createdAt = nowMillis
                )
            )
            Result.success(updated)
        }
    }

    /**
     * Mandatory Completion Photo enforcement:
     * Staff MUST attach a real camera photo before marking a complaint Resolved/Completed.
     */
    suspend fun completeComplaintWithMandatoryPhoto(
        staff: EmployeeEntity,
        complaintId: String,
        afterPhotoPath: String?,
        remarks: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<CleaningComplaintEntity> = withContext(Dispatchers.IO) {
        if (afterPhotoPath.isNullOrBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Mandatory completion photograph required. Capture an after-cleaning camera photo first.")
            )
        }
        val photoFile = File(afterPhotoPath)
        if (!photoFile.exists() || photoFile.length() == 0L) {
            return@withContext Result.failure(
                IllegalArgumentException("Completion photo file is missing or empty. Please retake the photograph.")
            )
        }

        val existing = housekeepingDao.findComplaintById(complaintId)
            ?: return@withContext Result.failure(IllegalArgumentException("Complaint not found."))

        if (existing.startedAt == null) {
            return@withContext Result.failure(
                IllegalStateException("Click 'Start Work (WORK IN PROGRESS)' before submitting completion.")
            )
        }
        if (existing.assignedEmployeeId != null && existing.assignedEmployeeId != staff.id && staff.role == UserRole.EMPLOYEE) {
            return@withContext Result.failure(
                SecurityException("Only the claiming staff member (${existing.assignedEmployeeCode}) can complete this complaint.")
            )
        }

        val updated = existing.copy(
            afterPhotoPath = afterPhotoPath,
            completionRemarks = remarks.trim(),
            completedAt = nowMillis,
            status = ComplaintStatus.RESOLVED,
            syncStatus = SyncState.PENDING
        )
        housekeepingDao.updateComplaint(updated)
        operationsSyncRepository?.publishComplaintWithMedia(updated, staff.companyId.ifBlank { null })

        masterOpsDao.insertComplaintHistory(
            ComplaintHistoryEntity(
                complaintId = updated.id,
                ticketCode = updated.ticketCode,
                eventType = "RESOLVED_WITH_PHOTO",
                actorId = staff.id,
                actorCode = staff.employeeCode,
                actorName = staff.fullName,
                actorRole = staff.role,
                details = "Completed with mandatory camera photo. ${remarks.trim().ifBlank { "Ready for review." }}",
                createdAt = nowMillis
            )
        )

        HousekeepingNotificationHelper.notifyEvent(
            context = context,
            title = "Complaint Resolved • ${updated.ticketCode}",
            message = "${staff.fullName} completed ${updated.floorName} (${updated.areaName}) with photo evidence.",
            complaintId = updated.id,
            openWorkLauncher = false
        )
        Result.success(updated)
    }

    /**
     * Independent SLA Monitor:
     * - 5-min start SLA: marks START_TIME_OVERDUE if not started within 5 min (NEVER auto-starts!)
     * - 15-min completion SLA: marks COMPLETION_TIME_OVERDUE if not completed within 15 min of start (NEVER auto-closes!)
     */
    suspend fun evaluateComplaintSlas(nowMillis: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        val all = housekeepingDao.getAllComplaintsSnapshot()
        var escalated = 0
        for (c in all) {
            if (c.isClosed()) continue
            if (c.isStartOverdue(nowMillis) && c.status != ComplaintStatus.START_TIME_OVERDUE) {
                val updated = c.copy(status = ComplaintStatus.START_TIME_OVERDUE, syncStatus = SyncState.PENDING)
                housekeepingDao.updateComplaint(updated)
                masterOpsDao.insertComplaintHistory(
                    ComplaintHistoryEntity(
                        complaintId = c.id,
                        ticketCode = c.ticketCode,
                        eventType = "START_TIME_OVERDUE",
                        actorId = "system",
                        actorCode = "SLA_MONITOR",
                        actorName = "Automated SLA Monitor",
                        actorRole = "SYSTEM",
                        details = "Complaint not started within 5-minute SLA window. Escalated to Supervisor/Admin.",
                        createdAt = nowMillis
                    )
                )
                HousekeepingNotificationHelper.notifyEvent(
                    context = context,
                    title = "Start SLA Overdue • ${c.ticketCode}",
                    message = "${c.floorName} • ${c.areaName} not started within 5 minutes.",
                    complaintId = c.id,
                    openWorkLauncher = false
                )
                escalated++
            } else if (c.isCompletionOverdue(nowMillis) && c.status != ComplaintStatus.COMPLETION_TIME_OVERDUE) {
                val updated = c.copy(status = ComplaintStatus.COMPLETION_TIME_OVERDUE, syncStatus = SyncState.PENDING)
                housekeepingDao.updateComplaint(updated)
                masterOpsDao.insertComplaintHistory(
                    ComplaintHistoryEntity(
                        complaintId = c.id,
                        ticketCode = c.ticketCode,
                        eventType = "COMPLETION_TIME_OVERDUE",
                        actorId = "system",
                        actorCode = "SLA_MONITOR",
                        actorName = "Automated SLA Monitor",
                        actorRole = "SYSTEM",
                        details = "Complaint not completed within 15-minute SLA after Work In Progress.",
                        createdAt = nowMillis
                    )
                )
                HousekeepingNotificationHelper.notifyEvent(
                    context = context,
                    title = "Completion SLA Overdue • ${c.ticketCode}",
                    message = "${c.ticketCode} (${c.floorName}) exceeded 15-minute completion SLA.",
                    complaintId = c.id,
                    openWorkLauncher = false
                )
                escalated++
            }
        }
        escalated
    }

    // ============================================================================================
    // 5. DEDICATED READ-ONLY FLOOR STAFF DETAILS (DYNAMIC FLOORS -> AREAS -> STAFF)
    // ============================================================================================

    fun buildFloorStaffGroups(
        floors: List<DynamicFloorEntity>,
        areas: List<DynamicAreaEntity>,
        employees: List<EmployeeEntity>,
        assignments: List<FloorAssignmentEntity>,
        attendanceSessions: List<AttendanceSessionEntity>,
        movementAlerts: List<MovementAlertEntity>,
        nowMillis: Long,
        buildingFilter: String? = null,
        companyFilter: String? = null,
        dailyRosters: List<com.example.data.local.DailyShiftRosterEntity> = emptyList(),
        includeInactive: Boolean = false
    ): List<FloorStaffGroup> {
        val activeFloors = floors.filter { it.isActive }.sortedBy { it.sortOrder }
        val normalizedCompany = companyFilter?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val eligibleStaffById = employees
            .filter { emp ->
                (includeInactive || emp.isActive) &&
                    emp.role == UserRole.EMPLOYEE &&
                    (normalizedCompany == null || emp.normalizedCompanyKey() == normalizedCompany) &&
                    (buildingFilter.isNullOrBlank() || buildingFilter.equals("ALL", ignoreCase = true) ||
                        emp.buildingName.equals(buildingFilter, ignoreCase = true))
            }
            .associateBy { it.id }

        val todayKey = dateKeyFormat.format(Date(nowMillis))
        val todayRosterByEmp = dailyRosters
            .filter { it.rosterDate == todayKey }
            .associateBy { it.employeeId }

        return activeFloors.map { floor ->
            val dynamicAreas = areas.filter { it.floorId == floor.id && it.isActive }.sortedBy { it.sortOrder }
            val floorAssignments = assignments.filter {
                it.isActive &&
                    it.floorName.equals(floor.name, ignoreCase = true) &&
                    it.employeeId in eligibleStaffById &&
                    (buildingFilter.isNullOrBlank() || buildingFilter.equals("ALL", ignoreCase = true) ||
                        it.building.equals(buildingFilter, ignoreCase = true))
            }

            // Also include staff whose latest Master Sheet / Daily Roster places them on this floor
            val extraRosterOrSheetStaff = eligibleStaffById.values.filter { emp ->
                val effectiveFloor = todayRosterByEmp[emp.id]?.floorName ?: emp.assignedFloorName
                effectiveFloor.equals(floor.name, ignoreCase = true) &&
                    floorAssignments.none { it.employeeId == emp.id }
            }

            val areaNames = (
                dynamicAreas.map { it.name } +
                    floorAssignments.map { it.areaName } +
                    extraRosterOrSheetStaff.map { todayRosterByEmp[it.id]?.workArea ?: it.assignedAreaName }
                )
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
                .ifEmpty { listOf("Restroom", "Pantry", "Workstation") }

            val seenEmployeeIdsOnFloor = mutableSetOf<String>()
            var workingCount = 0

            val areaGroups = areaNames.map { areaName ->
                val matchedFromAssignments = floorAssignments.filter { a ->
                    a.areaName.equals(areaName, ignoreCase = true) ||
                        a.areaName.contains(areaName, ignoreCase = true)
                }.mapNotNull { eligibleStaffById[it.employeeId] }

                val matchedFromSheet = extraRosterOrSheetStaff.filter { emp ->
                    val empArea = (todayRosterByEmp[emp.id]?.workArea ?: emp.assignedAreaName).ifBlank { "General" }
                    empArea.equals(areaName, ignoreCase = true) || empArea.contains(areaName, ignoreCase = true)
                }

                val uniqueStaffInArea = (matchedFromAssignments + matchedFromSheet).distinctBy { it.id }

                val items = uniqueStaffInArea.map { emp ->
                    val empSessions = attendanceSessions.filter { it.employeeId == emp.id }
                    val activeShift = if (emp.isActive) empSessions.firstOrNull { it.status != ShiftStatus.COMPLETED } else null
                    val completedToday = empSessions.firstOrNull {
                        it.dateKey == todayKey && it.status == ShiftStatus.COMPLETED
                    }

                    val isWorking = emp.isActive && activeShift != null
                    val statusLabel = when {
                        !emp.isActive -> "Inactive"
                        activeShift != null -> "Working"
                        completedToday != null -> "Shift Completed"
                        else -> "Shift Not Started"
                    }

                    val availabilityLabel = when {
                        !emp.isActive -> "Inactive"
                        activeShift?.status == ShiftStatus.ON_BREAK -> "On Break"
                        isWorking -> "Available on Floor"
                        completedToday != null -> "Shift Completed"
                        else -> "Off Shift"
                    }

                    if (seenEmployeeIdsOnFloor.add(emp.id) && isWorking) {
                        workingCount++
                    }

                    val durationMin = if (activeShift != null) {
                        ((nowMillis - activeShift.clockInAt) / 60_000L).coerceAtLeast(0L)
                    } else 0L

                    val latestAlert = movementAlerts.firstOrNull {
                        it.employeeId == emp.id &&
                            it.status in setOf(
                                MovementAlertStatus.MOVEMENT_ALERT,
                                MovementAlertStatus.ACKNOWLEDGED,
                                MovementAlertStatus.ESCALATED
                            )
                    }

                    val movementStatus = when {
                        !emp.isActive -> "Inactive"
                        !isWorking -> "Off Shift"
                        latestAlert != null -> MovementAlertStatus.displayLabel(latestAlert.status)
                        else -> "Monitoring"
                    }

                    StaffFloorStatusItem(
                        employee = emp,
                        floorName = floor.name,
                        areaName = areaName,
                        shiftStatusLabel = statusLabel,
                        isWorkingNow = isWorking,
                        shiftStartTime = activeShift?.clockInAt,
                        workingDurationMinutes = durationMin,
                        movementStatus = movementStatus,
                        activeAlertId = latestAlert?.id,
                        availabilityStatus = availabilityLabel
                    )
                }

                AreaStaffGroup(areaName = areaName, staff = items)
            }

            FloorStaffGroup(
                floor = floor,
                areaGroups = areaGroups,
                workingCount = workingCount,
                totalAssignedCount = seenEmployeeIdsOnFloor.size
            )
        }
    }

    fun computeMovementDashboardSummary(
        employees: List<EmployeeEntity>,
        attendanceSessions: List<AttendanceSessionEntity>,
        movementAlerts: List<MovementAlertEntity>,
        settings: MovementSettingsEntity
    ): MovementDashboardSummary {
        val activeEmployeesById = employees.filter { it.isActive && it.role == UserRole.EMPLOYEE }.associateBy { it.id }
        val activeMonitoringStaff = if (!settings.isEnabled) {
            0
        } else {
            attendanceSessions.count { shift ->
                shift.status == ShiftStatus.ACTIVE &&
                    shift.employeeId in activeEmployeesById &&
                    !settings.isFloorDisabled(shift.assignedFloorName) &&
                    !settings.isStaffDisabled(shift.employeeCode)
            }
        }
        return MovementDashboardSummary(
            activeMonitoringStaff = activeMonitoringStaff,
            totalAlerts = movementAlerts.size,
            acknowledgedAlerts = movementAlerts.count { it.status == MovementAlertStatus.ACKNOWLEDGED },
            unresolvedAlerts = movementAlerts.count {
                it.status in setOf(
                    MovementAlertStatus.MOVEMENT_ALERT,
                    MovementAlertStatus.ACKNOWLEDGED,
                    MovementAlertStatus.ESCALATED
                )
            },
            movementResumedAlerts = movementAlerts.count { it.status == MovementAlertStatus.MOVEMENT_RESUMED },
            monitoringUnavailableCount = movementAlerts.count {
                it.status == MovementAlertStatus.MONITORING_UNAVAILABLE ||
                    it.dataAvailability != MovementDataAvailability.AVAILABLE
            },
            escalatedAlerts = movementAlerts.count { it.status == MovementAlertStatus.ESCALATED }
        )
    }

    // ============================================================================================
    // 6. PRIVACY-PRESERVING STAFF MOVEMENT MONITORING & 15-MIN INACTIVITY ALERTS
    // ============================================================================================

    suspend fun updateMovementSettings(
        admin: EmployeeEntity,
        isEnabled: Boolean,
        thresholdMinutes: Int,
        toleranceMeters: Float,
        startHour: Int,
        endHour: Int,
        disabledFloorsCsv: String,
        disabledStaffCodesCsv: String
    ): Result<MovementSettingsEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Admin can change movement monitoring settings."))
        }
        val clampedMinutes = thresholdMinutes.coerceIn(5, 120)
        val updated = MovementSettingsEntity(
            id = "default",
            isEnabled = isEnabled,
            inactivityThresholdMinutes = clampedMinutes,
            locationToleranceMeters = toleranceMeters.coerceIn(5f, 100f),
            monitoringStartHour = startHour.coerceIn(0, 23),
            monitoringEndHour = endHour.coerceIn(0, 23),
            disabledFloorsCsv = disabledFloorsCsv.trim(),
            disabledStaffCodesCsv = disabledStaffCodesCsv.trim(),
            updatedByCode = admin.employeeCode,
            updatedAt = System.currentTimeMillis()
        )
        masterOpsDao.upsertMovementSettings(updated)
        operationsSyncRepository?.publishDutyPolicy(actorCode = admin.employeeCode)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "MOVEMENT_SETTINGS_UPDATED",
                detail = "Enabled=$isEnabled, threshold=${clampedMinutes}m, hours=$startHour-$endHour.",
                severity = "INFO"
            )
        )
        Result.success(updated)
    }

    /**
     * Evaluates movement heartbeat for an active shift:
     * - Strictly ignores off-shift staff, disabled monitoring, disabled floors/staff, out-of-hours,
     *   UNAVAILABLE sensors, and BATTERY_RESTRICTED devices (zero false alerts).
     * - Generates at most ONE alert per inactivity incident.
     * - Auto-resolves open alert to MOVEMENT_RESUMED as soon as movement resumes.
     */
    suspend fun evaluateStaffMovementHeartbeat(
        employee: EmployeeEntity,
        lastMovementAt: Long,
        dataAvailability: String,
        nowMillis: Long = System.currentTimeMillis()
    ): MovementAlertEntity? = withContext(Dispatchers.IO) {
        if (employee.role != UserRole.EMPLOYEE || !employee.isActive) return@withContext null

        val activeShift = officeOsDao.getActiveSession(employee.id) ?: return@withContext null
        if (activeShift.status != ShiftStatus.ACTIVE) return@withContext null

        val settings = masterOpsDao.getMovementSettingsSnapshot() ?: MovementSettingsEntity()
        if (!settings.isEnabled) return@withContext null
        if (settings.isFloorDisabled(activeShift.assignedFloorName)) return@withContext null
        if (settings.isStaffDisabled(employee.employeeCode)) return@withContext null

        val hour = Calendar.getInstance().apply { timeInMillis = nowMillis }.get(Calendar.HOUR_OF_DAY)
        if (hour < settings.monitoringStartHour || hour > settings.monitoringEndHour) return@withContext null

        // Do NOT trigger false inactivity alerts when sensor is unavailable or battery-restricted
        if (dataAvailability != MovementDataAvailability.AVAILABLE) return@withContext null

        val thresholdMs = settings.inactivityThresholdMinutes * 60_000L
        val inactiveMs = (nowMillis - lastMovementAt).coerceAtLeast(0L)
        val existingOpenAlert = masterOpsDao.getOpenAlertForShift(activeShift.id)

        // If movement resumed after an open alert -> auto-resolve as MOVEMENT_RESUMED!
        if (existingOpenAlert != null && lastMovementAt > existingOpenAlert.alertCreatedAt) {
            val resumed = existingOpenAlert.copy(
                status = MovementAlertStatus.MOVEMENT_RESUMED,
                resolvedAt = nowMillis
            )
            masterOpsDao.upsertMovementAlert(resumed)
            return@withContext resumed
        }

        // Already alerted for this inactivity incident -> prevent spam (one alert per incident)
        if (existingOpenAlert != null && existingOpenAlert.lastMovementAt == lastMovementAt) {
            return@withContext existingOpenAlert
        }

        if (inactiveMs < thresholdMs) return@withContext null

        val inactiveMin = (inactiveMs / 60_000L).toInt().coerceAtLeast(settings.inactivityThresholdMinutes)
        val alertCode = "MOV-${(1000 + (nowMillis % 8999))}"
        val alert = MovementAlertEntity(
            alertCode = alertCode,
            shiftId = activeShift.id,
            employeeId = employee.id,
            employeeCode = employee.employeeCode,
            employeeName = employee.fullName,
            floorName = activeShift.assignedFloorName,
            areaName = activeShift.assignedAreaName,
            lastMovementAt = lastMovementAt,
            alertCreatedAt = nowMillis,
            inactivityMinutes = inactiveMin,
            dataAvailability = dataAvailability,
            status = MovementAlertStatus.MOVEMENT_ALERT
        )
        masterOpsDao.upsertMovementAlert(alert)

        val title = "Staff Movement Alert • ${employee.employeeCode}"
        val body = "${employee.fullName} (${activeShift.assignedFloorName} • ${activeShift.assignedAreaName}) inactive for ${inactiveMin}m. Please check on staff."
        masterOpsDao.insertNotification(
            AppNotificationEntity(
                targetRole = UserRole.SUPERVISOR,
                targetFloor = activeShift.assignedFloorName,
                movementAlertId = alert.id,
                title = title,
                message = body,
                soundEnabled = true,
                createdAt = nowMillis
            )
        )
        HousekeepingNotificationHelper.notifyEvent(
            context = context,
            title = title,
            message = body,
            movementAlertStaffId = employee.id,
            openWorkLauncher = false
        )
        alert
    }

    /**
     * Supervisor action on movement alert (Acknowledge / Mark Checked / Escalate + Remarks).
     * CRITICAL RULE: Movement alerts NEVER auto-terminate or alter the staff member's shift.
     */
    suspend fun updateMovementAlertAction(
        actor: EmployeeEntity,
        alertId: String,
        newStatus: String,
        remarks: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<MovementAlertEntity> = withContext(Dispatchers.IO) {
        if (actor.role != UserRole.SUPERVISOR && actor.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Supervisors or Admins can act on movement alerts."))
        }
        val existing = masterOpsDao.getAlertById(alertId)
            ?: return@withContext Result.failure(IllegalArgumentException("Movement alert not found."))

        val updated = existing.copy(
            status = newStatus,
            acknowledgedByCode = existing.acknowledgedByCode ?: actor.employeeCode,
            acknowledgedAt = existing.acknowledgedAt ?: nowMillis,
            remarks = remarks.trim().ifBlank { existing.remarks },
            escalatedAt = if (newStatus == MovementAlertStatus.ESCALATED) nowMillis else existing.escalatedAt,
            resolvedAt = if (newStatus == MovementAlertStatus.CHECKED) nowMillis else existing.resolvedAt
        )
        masterOpsDao.upsertMovementAlert(updated)

        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actor.employeeCode,
                action = "MOVEMENT_ALERT_$newStatus",
                detail = "${existing.alertCode} (${existing.employeeCode}) marked $newStatus. Remarks: ${updated.remarks}",
                severity = if (newStatus == MovementAlertStatus.ESCALATED) "WARN" else "INFO"
            )
        )
        Result.success(updated)
    }

    // ============================================================================================
    // 7. IN-APP UPDATES & VERSION MANAGEMENT (ZERO-NOISE WHEN NO UPDATE EXISTS)
    // ============================================================================================

    suspend fun checkForAppUpdates(
        installedVersion: String = BuildConfig.VERSION_NAME,
        bearerToken: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): AppUpdateEvaluation = withContext(Dispatchers.IO) {
        val normalizedInstalled = installedVersion.normalizeSemVer()
        val prefs = secureVault.getSnapshot()
        val authHeader = bearerToken?.takeIf { it.isNotBlank() }?.let {
            if (it.startsWith("Bearer ", ignoreCase = true)) it else "Bearer $it"
        }

        // Contact backend version-management API if reachable; cache published release safely
        runCatching {
            if (prefs.serverBaseUrl.isNotBlank()) {
                val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
                val response = api.checkAppVersion(
                    currentVersion = normalizedInstalled,
                    deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    androidVersion = "Android ${Build.VERSION.RELEASE ?: "14"}",
                    bearerToken = authHeader
                )
                val body = response.body()
                if (response.isSuccessful && body != null) {
                    val payload = body.update
                    if (body.updateAvailable && payload != null &&
                        AppUpdateManager.isVerifiedUpdateUrl(payload.updateUrl)
                    ) {
                        val cached = AppUpdateReleaseEntity(
                            id = payload.id.ifBlank { "remote-${payload.versionName}" },
                            versionName = payload.versionName.normalizeSemVer(),
                            versionCode = payload.versionCode,
                            releaseDate = payload.releaseDate.ifBlank { dateKeyFormat.format(Date(nowMillis)) },
                            releaseTitle = payload.releaseTitle.ifBlank { "New App Update Available" },
                            newFeaturesLines = payload.newFeatures.joinToString("\n"),
                            bugFixesLines = payload.bugFixes.joinToString("\n"),
                            performanceLines = payload.performanceImprovements.joinToString("\n"),
                            securityLines = payload.securityUpdates.joinToString("\n"),
                            updateInstructions = payload.updateInstructions.ifBlank {
                                "Update KV Workplace through Google Play Store. All active shift and complaint records remain safely preserved."
                            },
                            updateType = if (body.isMandatory || payload.updateType.equals("MANDATORY", ignoreCase = true)) {
                                AppUpdateType.MANDATORY
                            } else {
                                AppUpdateType.OPTIONAL
                            },
                            minSupportedVersion = payload.minSupportedVersion.normalizeSemVer(),
                            distributionChannel = payload.distributionChannel.ifBlank { "GOOGLE_PLAY" },
                            updateUrl = payload.updateUrl.trim(),
                            publicationStatus = AppUpdatePublicationStatus.PUBLISHED,
                            publishedByCode = "SERVER",
                            publishedAt = nowMillis,
                            createdAt = nowMillis
                        )
                        masterOpsDao.upsertAppRelease(cached)
                        return@withContext AppUpdateEvaluation(
                            installedVersion = normalizedInstalled,
                            latestVersion = cached.versionName,
                            minSupportedVersion = cached.minSupportedVersion,
                            updateAvailable = true,
                            isSupported = body.isSupported,
                            isMandatory = body.isMandatory || cached.updateType == AppUpdateType.MANDATORY,
                            release = cached,
                            lastCheckedAt = nowMillis
                        )
                    } else if (!body.updateAvailable) {
                        return@withContext AppUpdateEvaluation(
                            installedVersion = normalizedInstalled,
                            latestVersion = body.latestVersion.normalizeSemVer(),
                            minSupportedVersion = body.minSupportedVersion.normalizeSemVer(),
                            updateAvailable = false,
                            isSupported = body.isSupported,
                            isMandatory = false,
                            release = null,
                            lastCheckedAt = nowMillis
                        )
                    }
                }
            }
        }

        // Offline / local Room fallback: evaluate strictly published releases
        val published = masterOpsDao.getPublishedAppReleasesSnapshot()
        AppUpdateManager.evaluatePublishedReleases(
            installedVersion = normalizedInstalled,
            publishedReleases = published,
            nowMillis = nowMillis
        )
    }

    suspend fun createAppRelease(
        admin: EmployeeEntity,
        versionName: String,
        minSupportedVersion: String,
        updateType: String,
        title: String,
        newFeatures: List<String>,
        bugFixes: List<String>,
        performanceImprovements: List<String>,
        securityUpdates: List<String>,
        updateInstructions: String,
        updateUrl: String,
        publishImmediately: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<AppUpdateReleaseEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only authorized Administrators can manage app updates."))
        }
        val cleanVersion = versionName.normalizeSemVer()
        val cleanMin = minSupportedVersion.normalizeSemVer()
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a release title."))
        }
        if (!AppUpdateManager.isVerifiedUpdateUrl(updateUrl)) {
            return@withContext Result.failure(
                IllegalArgumentException("Update link must be a verified HTTPS Google Play or managed enterprise store URL (direct .apk links are prohibited).")
            )
        }
        val normalizedType = if (updateType.equals(AppUpdateType.MANDATORY, ignoreCase = true)) {
            AppUpdateType.MANDATORY
        } else {
            AppUpdateType.OPTIONAL
        }

        val entity = AppUpdateReleaseEntity(
            versionName = cleanVersion,
            releaseDate = dateKeyFormat.format(Date(nowMillis)),
            releaseTitle = cleanTitle,
            newFeaturesLines = newFeatures.map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n"),
            bugFixesLines = bugFixes.map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n"),
            performanceLines = performanceImprovements.map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n"),
            securityLines = securityUpdates.map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n"),
            updateInstructions = updateInstructions.trim().ifBlank {
                "Update KV Workplace from Google Play Store. Your shift and workplace data will remain intact."
            },
            updateType = normalizedType,
            minSupportedVersion = cleanMin,
            updateUrl = updateUrl.trim(),
            publicationStatus = if (publishImmediately) AppUpdatePublicationStatus.PUBLISHED else AppUpdatePublicationStatus.DRAFT,
            publishedByCode = if (publishImmediately) admin.employeeCode else null,
            publishedAt = if (publishImmediately) nowMillis else null,
            createdAt = nowMillis
        )
        masterOpsDao.upsertAppRelease(entity)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = if (publishImmediately) "APP_RELEASE_PUBLISHED" else "APP_RELEASE_CREATED",
                detail = "Version $cleanVersion ($normalizedType, min $cleanMin) ${if (publishImmediately) "published" else "saved as draft"}.",
                severity = "INFO"
            )
        )
        Result.success(entity)
    }

    suspend fun publishAppRelease(
        admin: EmployeeEntity,
        releaseId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<AppUpdateReleaseEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only authorized Administrators can publish updates."))
        }
        val existing = masterOpsDao.findAppReleaseById(releaseId)
            ?: return@withContext Result.failure(IllegalArgumentException("Release not found."))
        val updated = existing.copy(
            publicationStatus = AppUpdatePublicationStatus.PUBLISHED,
            publishedByCode = admin.employeeCode,
            publishedAt = nowMillis
        )
        masterOpsDao.upsertAppRelease(updated)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "APP_RELEASE_PUBLISHED",
                detail = "Published app update v${updated.versionName} (${updated.updateType}).",
                severity = "INFO"
            )
        )
        Result.success(updated)
    }

    suspend fun withdrawAppRelease(
        admin: EmployeeEntity,
        releaseId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<AppUpdateReleaseEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only authorized Administrators can withdraw updates."))
        }
        val existing = masterOpsDao.findAppReleaseById(releaseId)
            ?: return@withContext Result.failure(IllegalArgumentException("Release not found."))
        val updated = existing.copy(
            publicationStatus = AppUpdatePublicationStatus.WITHDRAWN
        )
        masterOpsDao.upsertAppRelease(updated)
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = admin.employeeCode,
                action = "APP_RELEASE_WITHDRAWN",
                detail = "Withdrew app update v${updated.versionName}.",
                severity = "WARN"
            )
        )
        Result.success(updated)
    }

    // =========================================================================
    // PART 2 & 6 & 8 & 11: SUPER ADMIN FLOOR/ZONE/WING MASTER CONFIG + EXCEL,
    // SUPERVISOR SHIFT REPORTING, STAFF ON-DUTY BOARD & FIELD ACTIVITY AUDITS
    // =========================================================================

    suspend fun recordFieldActivityAudit(
        actor: EmployeeEntity,
        companyId: String,
        companyName: String,
        entityType: String,
        recordKey: String,
        fieldName: String,
        previousValue: String,
        newValue: String,
        actionPerformed: String
    ) = withContext(Dispatchers.IO) {
        masterOpsDao.insertFieldActivityAudit(
            com.example.data.local.FieldActivityAuditEntity(
                companyId = companyId,
                companyName = companyName,
                actorId = actor.id,
                actorCode = actor.employeeCode,
                actorName = actor.fullName,
                entityType = entityType,
                recordKey = recordKey,
                fieldName = fieldName,
                previousValue = previousValue,
                newValue = newValue,
                actionPerformed = actionPerformed
            )
        )
    }

    suspend fun upsertStructuredZoneOrWing(
        actor: EmployeeEntity,
        companyId: String,
        floorId: String,
        areaName: String,
        areaType: String,
        genderScope: String = com.example.data.local.RestroomGenderScope.ALL,
        existingAreaId: String? = null
    ): Result<DynamicAreaEntity> = withContext(Dispatchers.IO) {
        val isSuper = actor.role == UserRole.ADMIN &&
            (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))
        if (!isSuper) {
            return@withContext Result.failure(SecurityException("Only Super Admin can configure master floors, zones, and wings."))
        }
        val cleanName = areaName.trim()
        if (cleanName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Zone or wing name is required."))
        }
        val existingAreas = masterOpsDao.getActiveAreasForFloor(floorId)
        val prior = existingAreaId?.let { id -> existingAreas.firstOrNull { it.id == id } }
        val saved = DynamicAreaEntity(
            id = existingAreaId ?: UUID.randomUUID().toString(),
            floorId = floorId,
            name = cleanName,
            sortOrder = prior?.sortOrder ?: (existingAreas.size + 1),
            isActive = true,
            companyId = companyId.ifBlank { "comp-carelon" },
            areaType = areaType,
            genderScope = genderScope,
            updatedAt = System.currentTimeMillis()
        )
        masterOpsDao.upsertArea(saved)
        recordFieldActivityAudit(
            actor = actor,
            companyId = saved.companyId,
            companyName = actor.companyName,
            entityType = "FLOOR_AREA",
            recordKey = saved.id,
            fieldName = "Area Name ($areaType)",
            previousValue = prior?.name ?: "(New)",
            newValue = "${saved.name} [$genderScope]",
            actionPerformed = if (prior == null) "CREATE_ZONE_OR_WING" else "UPDATE_ZONE_OR_WING"
        )
        Result.success(saved)
    }

    suspend fun setDynamicAreaActive(
        actor: EmployeeEntity,
        area: DynamicAreaEntity,
        isActive: Boolean
    ): Result<DynamicAreaEntity> = withContext(Dispatchers.IO) {
        val isSuper = actor.role == UserRole.ADMIN &&
            (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))
        if (!isSuper) {
            return@withContext Result.failure(SecurityException("Only Super Admin can activate or deactivate zones and wings."))
        }
        val updated = area.copy(isActive = isActive, updatedAt = System.currentTimeMillis())
        masterOpsDao.upsertArea(updated)
        recordFieldActivityAudit(
            actor = actor,
            companyId = area.companyId,
            companyName = actor.companyName,
            entityType = "FLOOR_AREA",
            recordKey = area.name,
            fieldName = "Active Status",
            previousValue = if (area.isActive) "ACTIVE" else "INACTIVE",
            newValue = if (isActive) "ACTIVE" else "INACTIVE",
            actionPerformed = if (isActive) "ACTIVATE_ZONE_OR_WING" else "DEACTIVATE_ZONE_OR_WING"
        )
        Result.success(updated)
    }

    data class FloorImportPreviewRow(
        val rowNumber: Int,
        val companyId: String,
        val floorName: String,
        val areaName: String,
        val areaType: String,
        val genderScope: String,
        val locationName: String,
        val isDuplicate: Boolean,
        val error: String?
    )

    data class FloorImportPreview(
        val rows: List<FloorImportPreviewRow>,
        val validCount: Int,
        val duplicateCount: Int,
        val errorCount: Int
    )

    suspend fun previewFloorStructureCsvImport(
        actor: EmployeeEntity,
        csvContent: String
    ): Result<FloorImportPreview> = withContext(Dispatchers.IO) {
        val isSuper = actor.role == UserRole.ADMIN &&
            (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))
        if (!isSuper) {
            return@withContext Result.failure(SecurityException("Only Super Admin can import master floor and area structures."))
        }
        val lines = csvContent.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.size < 2) {
            return@withContext Result.failure(IllegalArgumentException("CSV must contain a header row and at least one data row."))
        }
        val seenKeys = mutableSetOf<String>()
        val rows = lines.drop(1).mapIndexed { idx, line ->
            val cols = line.split(",").map { it.trim().trim('"') }
            val companyId = cols.getOrNull(0).orEmpty().ifBlank { "comp-carelon" }
            val floorName = cols.getOrNull(1).orEmpty()
            val areaName = cols.getOrNull(2).orEmpty()
            val areaType = cols.getOrNull(3).orEmpty().ifBlank { com.example.data.local.AreaStructureType.OPERATIONAL_AREA }
            val genderScope = cols.getOrNull(4).orEmpty().ifBlank { com.example.data.local.RestroomGenderScope.ALL }
            val locationName = cols.getOrNull(5).orEmpty()
            val key = "${companyId.lowercase()}|${floorName.lowercase()}|${areaName.lowercase()}|${locationName.lowercase()}"
            val dup = !seenKeys.add(key)
            val err = when {
                floorName.isBlank() -> "Floor name is required"
                areaName.isBlank() -> "Zone/Wing name is required"
                areaType !in com.example.data.local.AreaStructureType.all -> "Invalid area type '$areaType'"
                genderScope !in com.example.data.local.RestroomGenderScope.all -> "Invalid gender scope '$genderScope'"
                else -> null
            }
            FloorImportPreviewRow(idx + 2, companyId, floorName, areaName, areaType, genderScope, locationName, dup, err)
        }
        Result.success(
            FloorImportPreview(
                rows = rows,
                validCount = rows.count { it.error == null && !it.isDuplicate },
                duplicateCount = rows.count { it.isDuplicate },
                errorCount = rows.count { it.error != null }
            )
        )
    }

    suspend fun commitFloorStructureImport(
        actor: EmployeeEntity,
        preview: FloorImportPreview
    ): Result<Int> = withContext(Dispatchers.IO) {
        val isSuper = actor.role == UserRole.ADMIN &&
            (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))
        if (!isSuper) {
            return@withContext Result.failure(SecurityException("Only Super Admin can commit master floor imports."))
        }
        var applied = 0
        val floorsByName = masterOpsDao.getAllFloorsSnapshot().associateBy { it.name.lowercase(Locale.US) }.toMutableMap()
        preview.rows.filter { it.error == null && !it.isDuplicate }.forEach { row ->
            val floor = floorsByName.getOrPut(row.floorName.lowercase(Locale.US)) {
                DynamicFloorEntity(
                    name = row.floorName,
                    sortOrder = floorsByName.size,
                    isActive = true,
                    companyId = row.companyId
                ).also { masterOpsDao.upsertFloor(it) }
            }
            val areaId = "imp-area-${floor.id.take(8)}-${row.areaName.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")}"
            masterOpsDao.upsertArea(
                DynamicAreaEntity(
                    id = areaId,
                    floorId = floor.id,
                    name = row.areaName,
                    isActive = true,
                    companyId = row.companyId,
                    areaType = row.areaType,
                    genderScope = row.genderScope
                )
            )
            if (row.locationName.isNotBlank()) {
                val locId = "imp-loc-${areaId.take(12)}-${row.locationName.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")}"
                masterOpsDao.upsertLocation(
                    DynamicLocationEntity(
                        id = locId,
                        floorId = floor.id,
                        areaId = areaId,
                        name = row.locationName,
                        isActive = true,
                        companyId = row.companyId,
                        genderScope = row.genderScope
                    )
                )
            }
            applied++
        }
        recordFieldActivityAudit(
            actor = actor,
            companyId = actor.companyId,
            companyName = actor.companyName,
            entityType = "FLOOR_STRUCTURE_IMPORT",
            recordKey = "BULK_IMPORT",
            fieldName = "Imported Rows",
            previousValue = "0",
            newValue = applied.toString(),
            actionPerformed = "BULK_IMPORT_FLOOR_STRUCTURE"
        )
        Result.success(applied)
    }

    suspend fun exportFloorStructureCsv(companyId: String? = null): String = withContext(Dispatchers.IO) {
        val floors = masterOpsDao.getAllFloorsSnapshot().filter {
            companyId.isNullOrBlank() || it.companyId.equals(companyId, ignoreCase = true)
        }
        val sb = StringBuilder()
        sb.appendLine("company_id,floor_name,area_name,area_type,gender_scope,location_name,is_active")
        floors.forEach { fl ->
            val areas = masterOpsDao.getActiveAreasForFloor(fl.id)
            areas.forEach { ar ->
                val locs = masterOpsDao.getActiveLocationsForArea(ar.id)
                if (locs.isEmpty()) {
                    sb.appendLine("${fl.companyId},${fl.name},${ar.name},${ar.areaType},${ar.genderScope},,${ar.isActive}")
                } else {
                    locs.forEach { loc ->
                        sb.appendLine("${fl.companyId},${fl.name},${ar.name},${ar.areaType},${loc.genderScope},${loc.name},${loc.isActive}")
                    }
                }
            }
        }
        sb.toString()
    }

    /**
     * Supervisor Shift Self-Reporting (Part 6):
     * Marks supervisor ON_DUTY for the selected shift (e.g. "1st Shift"), prevents duplicate active shift reports,
     * and broadcasts update automatically to the Staff Portal.
     */
    suspend fun reportSupervisorShift(
        supervisor: EmployeeEntity,
        selectedShift: String,
        rosterDate: String = dateKeyFormat.format(Date()),
        notes: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): Result<com.example.data.local.SupervisorShiftReportEntity> = withContext(Dispatchers.IO) {
        if (supervisor.role != UserRole.SUPERVISOR) {
            return@withContext Result.failure(SecurityException("Only Supervisors can submit a Supervisor Shift Report."))
        }
        val cleanShift = selectedShift.trim()
        if (cleanShift.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Select a shift to report for duty."))
        }
        // Prevent duplicate active ON_DUTY shift report
        val existingActive = masterOpsDao.findActiveOnDutyReportForSupervisor(supervisor.id)
        if (existingActive != null) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Duplicate report blocked: ${supervisor.fullName} is already On Duty for ${existingActive.reportedShiftName} (${existingActive.rosterDate}). Complete your active shift first."
                )
            )
        }
        // Check if there is a pre-scheduled record for today to upgrade cleanly
        val scheduledForToday = masterOpsDao.getSupervisorShiftReportsForDate(supervisor.companyId, rosterDate)
            .firstOrNull { it.supervisorId == supervisor.id && it.status == com.example.data.local.SupervisorDutyReportStatus.NOT_REPORTED }

        val report = (scheduledForToday ?: com.example.data.local.SupervisorShiftReportEntity(
            companyId = supervisor.companyId.ifBlank { "comp-carelon" },
            companyName = supervisor.companyName.ifBlank { "Carelon" },
            supervisorId = supervisor.id,
            supervisorCode = supervisor.employeeCode,
            supervisorName = supervisor.fullName,
            designation = supervisor.designation.ifBlank { "Shift Supervisor" },
            gender = supervisor.gender,
            mobileNumber = supervisor.contactNumber,
            scheduledShiftName = supervisor.shiftName,
            reportedShiftName = cleanShift,
            rosterDate = rosterDate
        )).copy(
            reportedShiftName = cleanShift,
            reportedAt = nowMillis,
            status = com.example.data.local.SupervisorDutyReportStatus.ON_DUTY,
            notes = notes.trim(),
            updatedByCode = supervisor.employeeCode,
            updatedAt = nowMillis
        )
        masterOpsDao.upsertSupervisorShiftReport(report)
        operationsSyncRepository?.publishSupervisorShiftReports(
            companyId = report.companyId,
            companyName = report.companyName,
            actorCode = supervisor.employeeCode
        )
        recordFieldActivityAudit(
            actor = supervisor,
            companyId = report.companyId,
            companyName = report.companyName,
            entityType = "SUPERVISOR_SHIFT_REPORT",
            recordKey = supervisor.employeeCode,
            fieldName = "Duty Status ($cleanShift)",
            previousValue = scheduledForToday?.status ?: com.example.data.local.SupervisorDutyReportStatus.NOT_REPORTED,
            newValue = "ON_DUTY ($cleanShift)",
            actionPerformed = "SUPERVISOR_REPORTED_FOR_DUTY"
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = supervisor.employeeCode,
                action = "SUPERVISOR_SHIFT_REPORTED",
                detail = "${supervisor.fullName} (${supervisor.employeeCode}) reported On Duty – $cleanShift ($rosterDate).",
                severity = "INFO"
            )
        )
        Result.success(report)
    }

    suspend fun completeSupervisorShift(
        supervisor: EmployeeEntity,
        reportId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<com.example.data.local.SupervisorShiftReportEntity> = withContext(Dispatchers.IO) {
        val existing = masterOpsDao.findSupervisorShiftReportById(reportId)
            ?: return@withContext Result.failure(IllegalArgumentException("Supervisor shift report not found."))
        if (supervisor.role != UserRole.ADMIN && existing.supervisorId != supervisor.id) {
            return@withContext Result.failure(SecurityException("You can only complete your own active shift report."))
        }
        val updated = existing.copy(
            status = com.example.data.local.SupervisorDutyReportStatus.SHIFT_COMPLETED,
            completedAt = nowMillis,
            updatedByCode = supervisor.employeeCode,
            updatedAt = nowMillis
        )
        masterOpsDao.upsertSupervisorShiftReport(updated)
        operationsSyncRepository?.publishSupervisorShiftReports(
            companyId = updated.companyId,
            companyName = updated.companyName,
            actorCode = supervisor.employeeCode
        )
        recordFieldActivityAudit(
            actor = supervisor,
            companyId = updated.companyId,
            companyName = updated.companyName,
            entityType = "SUPERVISOR_SHIFT_REPORT",
            recordKey = updated.supervisorCode,
            fieldName = "Duty Status",
            previousValue = existing.status,
            newValue = com.example.data.local.SupervisorDutyReportStatus.SHIFT_COMPLETED,
            actionPerformed = "SUPERVISOR_SHIFT_COMPLETED"
        )
        Result.success(updated)
    }

    suspend fun scheduleConfirmedSupervisorShift(
        admin: EmployeeEntity,
        supervisor: EmployeeEntity,
        scheduledShiftName: String,
        rosterDate: String = dateKeyFormat.format(Date()),
        nowMillis: Long = System.currentTimeMillis()
    ): Result<com.example.data.local.SupervisorShiftReportEntity> = withContext(Dispatchers.IO) {
        if (admin.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Admin or Super Admin can publish confirmed supervisor shift rosters."))
        }
        val report = com.example.data.local.SupervisorShiftReportEntity(
            companyId = supervisor.companyId.ifBlank { "comp-carelon" },
            companyName = supervisor.companyName.ifBlank { "Carelon" },
            supervisorId = supervisor.id,
            supervisorCode = supervisor.employeeCode,
            supervisorName = supervisor.fullName,
            designation = supervisor.designation.ifBlank { "Shift Supervisor" },
            gender = supervisor.gender,
            mobileNumber = supervisor.contactNumber,
            scheduledShiftName = scheduledShiftName.trim(),
            reportedShiftName = scheduledShiftName.trim(),
            rosterDate = rosterDate,
            status = com.example.data.local.SupervisorDutyReportStatus.NOT_REPORTED,
            isConfirmedScheduled = true,
            updatedByCode = admin.employeeCode,
            updatedAt = nowMillis
        )
        masterOpsDao.upsertSupervisorShiftReport(report)
        operationsSyncRepository?.publishSupervisorShiftReports(
            companyId = report.companyId,
            companyName = report.companyName,
            actorCode = admin.employeeCode
        )
        Result.success(report)
    }

    suspend fun correctSupervisorShiftReport(
        actor: EmployeeEntity,
        reportId: String,
        newStatus: String,
        newShiftName: String,
        reason: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<com.example.data.local.SupervisorShiftReportEntity> = withContext(Dispatchers.IO) {
        if (actor.role != UserRole.ADMIN) {
            return@withContext Result.failure(SecurityException("Only Admin or Super Admin can apply authorized supervisor shift report corrections."))
        }
        val existing = masterOpsDao.findSupervisorShiftReportById(reportId)
            ?: return@withContext Result.failure(IllegalArgumentException("Shift report not found."))
        val updated = existing.copy(
            status = newStatus,
            reportedShiftName = newShiftName.ifBlank { existing.reportedShiftName },
            notes = reason.trim(),
            updatedByCode = actor.employeeCode,
            updatedAt = nowMillis
        )
        masterOpsDao.upsertSupervisorShiftReport(updated)
        operationsSyncRepository?.publishSupervisorShiftReports(
            companyId = updated.companyId,
            companyName = updated.companyName,
            actorCode = actor.employeeCode
        )
        recordFieldActivityAudit(
            actor = actor,
            companyId = updated.companyId,
            companyName = updated.companyName,
            entityType = "SUPERVISOR_SHIFT_REPORT",
            recordKey = updated.supervisorCode,
            fieldName = "Status / Shift",
            previousValue = "${existing.status} (${existing.reportedShiftName})",
            newValue = "${updated.status} (${updated.reportedShiftName}) • $reason",
            actionPerformed = "AUTHORIZED_SHIFT_REPORT_CORRECTION"
        )
        Result.success(updated)
    }

    data class StaffSupervisorBoard(
        val onDuty: List<com.example.data.local.SupervisorShiftReportEntity>,
        val upcomingExpected: List<com.example.data.local.SupervisorShiftReportEntity>,
        val notReported: List<com.example.data.local.SupervisorShiftReportEntity>,
        val completed: List<com.example.data.local.SupervisorShiftReportEntity>
    )

    /**
     * Part 8: Builds the Staff Portal ON-DUTY SUPERVISORS / SHIFT REPORT board.
     * - Only supervisors who have actually REPORTED appear in On Duty.
     * - Only confirmed scheduled supervisors who haven't reported yet appear in Upcoming (Expected).
     * - Scheduled supervisors are NEVER shown as On Duty before reporting.
     */
    fun buildStaffSupervisorBoard(
        companyId: String,
        rosterDate: String,
        reports: List<com.example.data.local.SupervisorShiftReportEntity>
    ): StaffSupervisorBoard {
        val scoped = reports.filter {
            it.rosterDate == rosterDate &&
                (companyId.isBlank() || it.companyId.equals(companyId, ignoreCase = true))
        }
        return StaffSupervisorBoard(
            onDuty = scoped.filter { it.status == com.example.data.local.SupervisorDutyReportStatus.ON_DUTY },
            upcomingExpected = scoped.filter {
                it.status == com.example.data.local.SupervisorDutyReportStatus.NOT_REPORTED && it.isConfirmedScheduled
            },
            notReported = scoped.filter {
                it.status == com.example.data.local.SupervisorDutyReportStatus.NOT_REPORTED && !it.isConfirmedScheduled
            },
            completed = scoped.filter {
                it.status == com.example.data.local.SupervisorDutyReportStatus.SHIFT_COMPLETED ||
                    it.status == com.example.data.local.SupervisorDutyReportStatus.ABSENT ||
                    it.status == com.example.data.local.SupervisorDutyReportStatus.APPROVED_LEAVE
            }
        )
    }

    private fun normalizePhoneDigits(phone: String): String =
        phone.filter { it.isDigit() }.takeLast(10)

    private fun hashOtp(employeeId: String, phoneDigits: String, purpose: String, otp: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val payload = "KV_MASTER_OTP::$employeeId::$phoneDigits::$purpose::$otp"
        return digest.digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}
