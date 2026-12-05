package com.example.data.remote

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.AllowedAppEntity
import com.example.data.local.AppNotificationEntity
import com.example.data.local.BuildingEntity
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintCategoryEntity
import com.example.data.local.ComplaintPriority
import com.example.data.local.ComplaintStatus
import com.example.data.local.DailyShiftRosterEntity
import com.example.data.local.DutyPhotoEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.DynamicFloorEntity
import com.example.data.local.EmergencyShiftUnlockEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.EnterprisePortalDao
import com.example.data.local.FeedbackPriority
import com.example.data.local.FeedbackRequestEntity
import com.example.data.local.FeedbackStatus
import com.example.data.local.FloorAssignmentEntity
import com.example.data.local.HousekeepingDao
import com.example.data.local.HousekeepingZoneEntity
import com.example.data.local.MasterOpsDao
import com.example.data.local.MasterOptionEntity
import com.example.data.local.MovementSettingsEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.OrgFloorEntity
import com.example.data.local.PasswordResetRequestEntity
import com.example.data.local.PasswordResetStatus
import com.example.data.local.QrScanLogEntity
import com.example.data.local.SecureVault
import com.example.data.local.ShiftConfigEntity
import com.example.data.local.StaffGender
import com.example.data.local.SupervisorDutyReportStatus
import com.example.data.local.SupervisorShiftReportEntity
import com.example.data.local.SyncState
import com.example.data.local.WeeklyRosterEntity
import com.example.data.local.WeeklyRosterEntryEntity
import com.example.data.local.WorkplaceModeDao
import com.example.device.HousekeepingNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object StaffRequestType {
    const val EARLY_LOGOUT = "EARLY_LOGOUT"
    const val LEAVE = "LEAVE"
    const val ATTENDANCE_CORRECTION = "ATTENDANCE_CORRECTION"
    const val SHIFT_CHANGE = "SHIFT_CHANGE"
    const val DUTY_CHANGE = "DUTY_CHANGE"
    const val MAINTENANCE = "MAINTENANCE"
    const val FLOOR_REPORT = "FLOOR_REPORT"
    const val FEEDBACK = "FEEDBACK"
    const val PASSWORD_RESET = "PASSWORD_RESET"

    val staffQuickTypes = listOf(
        EARLY_LOGOUT,
        LEAVE,
        ATTENDANCE_CORRECTION,
        SHIFT_CHANGE,
        DUTY_CHANGE,
        MAINTENANCE,
        FLOOR_REPORT,
    )

    fun displayLabel(type: String): String = when (type) {
        EARLY_LOGOUT -> "Early Logout Request"
        LEAVE -> "Leave Request"
        ATTENDANCE_CORRECTION -> "Attendance Correction"
        SHIFT_CHANGE -> "Shift Change Request"
        DUTY_CHANGE -> "Duty Change Request"
        MAINTENANCE -> "Maintenance Request"
        FLOOR_REPORT -> "Floor Report"
        FEEDBACK -> "Feedback / Change Request"
        PASSWORD_RESET -> "Password Reset Request"
        else -> type
    }
}

object StaffRequestStatus {
    const val PENDING = "PENDING"
    const val APPROVED = "APPROVED"
    const val REJECTED = "REJECTED"
    const val CLARIFICATION_REQUIRED = "CLARIFICATION_REQUIRED"
    const val CANCELLED = "CANCELLED"

    val all = listOf(PENDING, APPROVED, REJECTED, CLARIFICATION_REQUIRED, CANCELLED)

    fun displayLabel(status: String): String = when (status) {
        PENDING -> "Pending Approval"
        APPROVED -> "Approved"
        REJECTED -> "Rejected"
        CLARIFICATION_REQUIRED -> "Clarification Required"
        CANCELLED -> "Cancelled"
        else -> status
    }
}

data class RequestApprovalEvent(
    val action: String,
    val actorCode: String,
    val actorName: String,
    val actorRole: String,
    val remarks: String,
    val timestampMillis: Long,
)

data class SyncedStaffRequestRecord(
    val id: String,
    val companyId: String,
    val ticketCode: String,
    val requestType: String,
    val status: String,
    val requesterUid: String,
    val employeeId: String,
    val employeeCode: String,
    val employeeName: String,
    val requesterRole: String,
    val floorName: String,
    val shiftId: String,
    val title: String,
    val reason: String,
    val category: String,
    val priority: String,
    val approverRemarks: String,
    val decidedByCode: String,
    val decidedByName: String,
    val decidedByRole: String,
    val decidedAtMillis: Long,
    val requestedAtMillis: Long,
    val approvalHistory: List<RequestApprovalEvent> = emptyList(),
)

data class LiveAdminUpdateEvent(
    val eventId: String,
    val module: String,
    val title: String,
    val message: String,
    val actorName: String,
    val actorRole: String,
    val timestampMillis: Long,
)

enum class PendingOpSyncTopic {
    DUTY_POLICY,
    ORG_STRUCTURE,
    WEEKLY_ROSTERS,
    FLOOR_DEPLOYMENTS,
    SUPERVISOR_SHIFT_REPORTS,
}

/**
 * Pure Kotlin serializers & conflict-safe mergers for operational company sync topics
 * (duty policy, org structure, weekly/daily rosters, floor deployments, duty photos,
 * complaints, and staff approval requests). Verified directly in JVM unit tests.
 */
object OperationsSyncMapper {

    fun approvalEventToMap(event: RequestApprovalEvent): Map<String, Any> = mapOf(
        "action" to event.action.trim().take(40),
        "actorCode" to event.actorCode.trim().take(60),
        "actorName" to event.actorName.trim().take(120),
        "actorRole" to event.actorRole.trim().take(30),
        "remarks" to event.remarks.trim().take(300),
        "timestampMillis" to event.timestampMillis.coerceAtLeast(0L),
    )

    fun mapToApprovalEvent(raw: Map<*, *>): RequestApprovalEvent = RequestApprovalEvent(
        action = (raw["action"] as? String)?.trim().orEmpty().ifBlank { "UPDATED" },
        actorCode = (raw["actorCode"] as? String)?.trim().orEmpty(),
        actorName = (raw["actorName"] as? String)?.trim().orEmpty(),
        actorRole = (raw["actorRole"] as? String)?.trim().orEmpty(),
        remarks = (raw["remarks"] as? String)?.trim().orEmpty(),
        timestampMillis = (raw["timestampMillis"] as? Number)?.toLong() ?: 0L,
    )

    fun requestFromSnapshot(snapshot: DocumentSnapshot, fallbackCompanyId: String): SyncedStaffRequestRecord? {
        val id = snapshot.getString("id")?.trim().orEmpty().ifBlank { snapshot.id }
        val employeeCode = snapshot.getString("employeeCode")?.trim().orEmpty()
        val requestType = snapshot.getString("requestType")?.trim().orEmpty()
        if (id.isBlank() || employeeCode.isBlank() || requestType.isBlank()) return null

        val history = (snapshot.get("approvalHistory") as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            ?.map { mapToApprovalEvent(it) }
            .orEmpty()

        return SyncedStaffRequestRecord(
            id = id,
            companyId = snapshot.getString("companyId")?.ifBlank { fallbackCompanyId } ?: fallbackCompanyId,
            ticketCode = snapshot.getString("ticketCode").orEmpty().ifBlank { "REQ-${id.take(6).uppercase(Locale.US)}" },
            requestType = requestType,
            status = snapshot.getString("status").orEmpty().ifBlank { StaffRequestStatus.PENDING },
            requesterUid = snapshot.getString("requesterUid").orEmpty(),
            employeeId = snapshot.getString("employeeId").orEmpty(),
            employeeCode = employeeCode,
            employeeName = snapshot.getString("employeeName").orEmpty().ifBlank { employeeCode },
            requesterRole = snapshot.getString("requesterRole").orEmpty().ifBlank { "EMPLOYEE" },
            floorName = snapshot.getString("floorName").orEmpty(),
            shiftId = snapshot.getString("shiftId").orEmpty(),
            title = snapshot.getString("title").orEmpty(),
            reason = snapshot.getString("reason").orEmpty(),
            category = snapshot.getString("category").orEmpty(),
            priority = snapshot.getString("priority").orEmpty().ifBlank { FeedbackPriority.MEDIUM },
            approverRemarks = snapshot.getString("approverRemarks").orEmpty(),
            decidedByCode = snapshot.getString("decidedByCode").orEmpty(),
            decidedByName = snapshot.getString("decidedByName").orEmpty(),
            decidedByRole = snapshot.getString("decidedByRole").orEmpty(),
            decidedAtMillis = snapshot.getLong("decidedAtMillis") ?: 0L,
            requestedAtMillis = snapshot.getLong("requestedAtMillis") ?: System.currentTimeMillis(),
            approvalHistory = history,
        )
    }

    fun complaintStatusRank(status: String): Int = when (status.uppercase(Locale.US)) {
        ComplaintStatus.VERIFIED, ComplaintStatus.RESOLVED -> 6
        ComplaintStatus.REJECTED -> 5
        ComplaintStatus.VERIFICATION_PENDING, ComplaintStatus.COMPLETED -> 4
        ComplaintStatus.IN_PROGRESS, ComplaintStatus.COMPLETION_TIME_OVERDUE -> 3
        ComplaintStatus.ACCEPTED, ComplaintStatus.ASSIGNED, ComplaintStatus.START_TIME_OVERDUE -> 2
        else -> 1
    }

    /**
     * Conflict-safe complaint merger: preserves the most progressed workflow status
     * and never overwrites valid local cached photo paths with blank paths.
     */
    fun mergeComplaint(
        local: CleaningComplaintEntity?,
        remote: CleaningComplaintEntity,
    ): CleaningComplaintEntity {
        if (local == null) return remote.copy(syncStatus = SyncState.SYNCED)
        val localRank = complaintStatusRank(local.status)
        val remoteRank = complaintStatusRank(remote.status)
        val winner = if (remoteRank >= localRank) remote else local
        val fallback = if (winner === remote) local else remote
        return winner.copy(
            beforePhotoPath = winner.beforePhotoPath?.takeIf { it.isNotBlank() }
                ?: fallback.beforePhotoPath?.takeIf { it.isNotBlank() },
            afterPhotoPath = winner.afterPhotoPath?.takeIf { it.isNotBlank() }
                ?: fallback.afterPhotoPath?.takeIf { it.isNotBlank() },
            acceptedAt = winner.acceptedAt ?: fallback.acceptedAt,
            startedAt = winner.startedAt ?: fallback.startedAt,
            completedAt = winner.completedAt ?: fallback.completedAt,
            verifiedAt = winner.verifiedAt ?: fallback.verifiedAt,
            verifiedByName = winner.verifiedByName ?: fallback.verifiedByName,
            completionRemarks = winner.completionRemarks.ifBlank { fallback.completionRemarks },
            rejectionRemarks = winner.rejectionRemarks.ifBlank { fallback.rejectionRemarks },
            syncStatus = SyncState.SYNCED,
        )
    }

    fun dutyPolicyToMap(policy: DutyRestrictionPolicyEntity): Map<String, Any> = mapOf(
        "restrictionsEnabled" to policy.restrictionsEnabled,
        "shiftDurationMinutes" to policy.shiftDurationMinutes.coerceIn(30, 1440),
        "releaseOnFestivalMode" to policy.releaseOnFestivalMode,
        "allowMobileDataControl" to policy.allowMobileDataControl,
        "allowBluetoothControl" to policy.allowBluetoothControl,
        "allowAirplaneModeControl" to policy.allowAirplaneModeControl,
        "allowSoundModeControl" to policy.allowSoundModeControl,
        "allowVolumeControl" to policy.allowVolumeControl,
        "allowEmergencyCalls" to policy.allowEmergencyCalls,
        "blockNotificationShade" to policy.blockNotificationShade,
        "blockSettingsApp" to policy.blockSettingsApp,
        "blockRecentApps" to policy.blockRecentApps,
        "blockExternalLinks" to policy.blockExternalLinks,
        "blockClockTampering" to policy.blockClockTampering,
        "updatedByCode" to policy.updatedByCode.take(60),
        "updatedByName" to policy.updatedByName.take(120),
        "updatedAt" to policy.updatedAt,
    )

    fun mapToDutyPolicy(raw: Map<*, *>): DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity(
        id = "default",
        restrictionsEnabled = (raw["restrictionsEnabled"] as? Boolean) ?: true,
        shiftDurationMinutes = (raw["shiftDurationMinutes"] as? Number)?.toInt()?.coerceIn(30, 1440) ?: 540,
        releaseOnFestivalMode = (raw["releaseOnFestivalMode"] as? Boolean) ?: true,
        allowMobileDataControl = (raw["allowMobileDataControl"] as? Boolean) ?: true,
        allowBluetoothControl = (raw["allowBluetoothControl"] as? Boolean) ?: true,
        allowAirplaneModeControl = (raw["allowAirplaneModeControl"] as? Boolean) ?: true,
        allowSoundModeControl = (raw["allowSoundModeControl"] as? Boolean) ?: true,
        allowVolumeControl = (raw["allowVolumeControl"] as? Boolean) ?: true,
        allowEmergencyCalls = (raw["allowEmergencyCalls"] as? Boolean) ?: true,
        blockNotificationShade = (raw["blockNotificationShade"] as? Boolean) ?: true,
        blockSettingsApp = (raw["blockSettingsApp"] as? Boolean) ?: true,
        blockRecentApps = (raw["blockRecentApps"] as? Boolean) ?: true,
        blockExternalLinks = (raw["blockExternalLinks"] as? Boolean) ?: true,
        blockClockTampering = (raw["blockClockTampering"] as? Boolean) ?: true,
        updatedByCode = (raw["updatedByCode"] as? String)?.ifBlank { "admin" } ?: "admin",
        updatedByName = (raw["updatedByName"] as? String)?.ifBlank { "Administrator" } ?: "Administrator",
        updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
    )

    fun allowedAppToMap(app: AllowedAppEntity): Map<String, Any> = mapOf(
        "id" to app.id.take(120),
        "appKey" to app.appKey.take(60),
        "displayName" to app.displayName.take(120),
        "description" to app.description.take(240),
        "category" to app.category.take(80),
        "packageName" to app.packageName.take(120),
        "workingHoursOnly" to app.workingHoursOnly,
        "isEnabled" to app.isEnabled,
        "isCustom" to app.isCustom,
        "sortOrder" to app.sortOrder,
    )

    fun mapToAllowedApp(raw: Map<*, *>): AllowedAppEntity? {
        val id = (raw["id"] as? String)?.trim().orEmpty()
        val appKey = (raw["appKey"] as? String)?.trim().orEmpty()
        val displayName = (raw["displayName"] as? String)?.trim().orEmpty()
        if (id.isBlank() || appKey.isBlank() || displayName.isBlank()) return null
        return AllowedAppEntity(
            id = id,
            appKey = appKey,
            displayName = displayName,
            description = (raw["description"] as? String).orEmpty(),
            category = (raw["category"] as? String)?.ifBlank { "Productivity" } ?: "Productivity",
            packageName = (raw["packageName"] as? String).orEmpty(),
            workingHoursOnly = (raw["workingHoursOnly"] as? Boolean) ?: true,
            isEnabled = (raw["isEnabled"] as? Boolean) ?: true,
            isCustom = (raw["isCustom"] as? Boolean) ?: false,
            sortOrder = (raw["sortOrder"] as? Number)?.toInt() ?: 0,
        )
    }

    fun movementSettingsToMap(s: MovementSettingsEntity): Map<String, Any> = mapOf(
        "isEnabled" to s.isEnabled,
        "inactivityThresholdMinutes" to s.inactivityThresholdMinutes.coerceIn(5, 180),
        "locationToleranceMeters" to s.locationToleranceMeters.toDouble(),
        "monitoringStartHour" to s.monitoringStartHour.coerceIn(0, 23),
        "monitoringEndHour" to s.monitoringEndHour.coerceIn(0, 23),
        "disabledFloorsCsv" to s.disabledFloorsCsv.take(400),
        "disabledStaffCodesCsv" to s.disabledStaffCodesCsv.take(400),
        "updatedByCode" to s.updatedByCode.take(60),
        "updatedAt" to s.updatedAt,
    )

    fun mapToMovementSettings(raw: Map<*, *>): MovementSettingsEntity = MovementSettingsEntity(
        id = "default",
        isEnabled = (raw["isEnabled"] as? Boolean) ?: true,
        inactivityThresholdMinutes = (raw["inactivityThresholdMinutes"] as? Number)?.toInt()?.coerceIn(5, 180) ?: 15,
        locationToleranceMeters = (raw["locationToleranceMeters"] as? Number)?.toFloat() ?: 15f,
        monitoringStartHour = (raw["monitoringStartHour"] as? Number)?.toInt()?.coerceIn(0, 23) ?: 0,
        monitoringEndHour = (raw["monitoringEndHour"] as? Number)?.toInt()?.coerceIn(0, 23) ?: 23,
        disabledFloorsCsv = (raw["disabledFloorsCsv"] as? String).orEmpty(),
        disabledStaffCodesCsv = (raw["disabledStaffCodesCsv"] as? String).orEmpty(),
        updatedByCode = (raw["updatedByCode"] as? String)?.ifBlank { "admin" } ?: "admin",
        updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
    )

    fun feedbackStatusToRequestStatus(feedbackStatus: String): String = when (feedbackStatus.uppercase(Locale.US)) {
        FeedbackStatus.COMPLETED -> StaffRequestStatus.APPROVED
        FeedbackStatus.DECLINED -> StaffRequestStatus.REJECTED
        FeedbackStatus.IN_REVIEW -> StaffRequestStatus.CLARIFICATION_REQUIRED
        else -> StaffRequestStatus.PENDING
    }

    fun requestStatusToFeedbackStatus(requestStatus: String): String = when (requestStatus.uppercase(Locale.US)) {
        StaffRequestStatus.APPROVED -> FeedbackStatus.COMPLETED
        StaffRequestStatus.REJECTED, StaffRequestStatus.CANCELLED -> FeedbackStatus.DECLINED
        StaffRequestStatus.CLARIFICATION_REQUIRED -> FeedbackStatus.IN_REVIEW
        else -> FeedbackStatus.OPEN
    }
}

/**
 * Real-time operational synchronization repository covering ALL remaining company modules:
 * - Duty Restriction Policy, Allowed Work Apps & Movement Settings (`sync_state/duty_policy`)
 * - Organization Structure: Buildings, Org Floors, Dynamic Floors, Master Options, Shift Configs, Zones & Categories (`sync_state/org_structure`)
 * - Weekly Duty Rosters, Weekly Roster Entries & Daily Shift Rosters (`sync_state/weekly_rosters`)
 * - Floor Deployments & Location QR Scans (`sync_state/floor_deployments`)
 * - Real-time Per-Document Duty & Inspection Photos (`duty_photos/{photoId}` + cloud `/media/{mediaId}`)
 * - Real-time Per-Document Cleaning Complaints (`complaints/{complaintId}` + before/after cloud `/media/{mediaId}`)
 * - Real-time Per-Document Staff Requests & Approvals (`requests/{requestId}`: Early Logout, Leave, Attendance Correction, Shift/Duty Change, Maintenance, Floor Report, Feedback, Password Reset)
 */
class CompanyOperationsSyncRepository(
    private val db: FirebaseFirestore,
    private val officeOsDao: OfficeOsDao,
    private val workplaceModeDao: WorkplaceModeDao,
    private val housekeepingDao: HousekeepingDao,
    private val masterOpsDao: MasterOpsDao,
    private val enterpriseDao: EnterprisePortalDao,
    private val secureVault: SecureVault,
    private val cloudPhotoMediaService: CloudPhotoMediaService,
    private val auth: FirebaseAuth = Firebase.auth,
    private val appContext: Context? = null,
) {
    constructor(
        context: Context,
        officeOsDao: OfficeOsDao,
        workplaceModeDao: WorkplaceModeDao,
        housekeepingDao: HousekeepingDao,
        masterOpsDao: MasterOpsDao,
        enterpriseDao: EnterprisePortalDao,
        secureVault: SecureVault,
        cloudPhotoMediaService: CloudPhotoMediaService,
    ) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        officeOsDao = officeOsDao,
        workplaceModeDao = workplaceModeDao,
        housekeepingDao = housekeepingDao,
        masterOpsDao = masterOpsDao,
        enterpriseDao = enterpriseDao,
        secureVault = secureVault,
        cloudPhotoMediaService = cloudPhotoMediaService,
        appContext = context.applicationContext,
    )

    @Volatile
    private var parentSyncRepo: FirestoreCloudSyncRepository? = null

    fun attachParentCloudSync(parent: FirestoreCloudSyncRepository) {
        parentSyncRepo = parent
    }

    private var listenersJob: Job? = null
    private val pendingOpTopics = ConcurrentHashMap<PendingOpSyncTopic, String>()
    private val pendingDutyPhotos = ConcurrentHashMap<String, DutyPhotoEntity>()
    private val pendingComplaints = ConcurrentHashMap<String, CleaningComplaintEntity>()

    private val _companyRequests = MutableStateFlow<List<SyncedStaffRequestRecord>>(emptyList())
    val companyRequests: StateFlow<List<SyncedStaffRequestRecord>> = _companyRequests.asStateFlow()

    private val _latestAdminUpdate = MutableStateFlow<LiveAdminUpdateEvent?>(null)
    val latestAdminUpdate: StateFlow<LiveAdminUpdateEvent?> = _latestAdminUpdate.asStateFlow()

    private val _recentAdminUpdates = MutableStateFlow<List<LiveAdminUpdateEvent>>(emptyList())
    val recentAdminUpdates: StateFlow<List<LiveAdminUpdateEvent>> = _recentAdminUpdates.asStateFlow()

    @Volatile
    private var initializedBroadcastListener: Boolean = false

    @Volatile
    private var lastSeenBroadcastEventId: String? = null

    fun dismissLatestAdminUpdate() {
        _latestAdminUpdate.value = null
    }

    fun pendingOperationCount(): Int =
        pendingOpTopics.size + pendingDutyPhotos.size + pendingComplaints.size

    fun stopListeners() {
        listenersJob?.cancel()
        listenersJob = null
        initializedBroadcastListener = false
    }

    private suspend fun resolveCompanyContext(explicitCompanyId: String? = null): Triple<String, String, String> {
        val snap = secureVault.getSnapshot()
        val rawCid = CloudSyncMapper.sanitizeFirestoreId(
            explicitCompanyId?.takeIf { it.isNotBlank() } ?: snap.verifiedCompanyId ?: "comp-carelon"
        )
        val ccode = CloudSyncMapper.normalizeCompanyCode(
            parentSyncRepo?.resolvedCloudCompanyCode()?.takeIf { it.isNotBlank() }
                ?: snap.verifiedCompanyCode
                ?: "CARELONDTSS"
        )
        val authoritativeCid = parentSyncRepo?.resolveAuthoritativeCompanyId(rawCid, ccode) ?: rawCid
        val cname = (
            parentSyncRepo?.resolvedCloudCompanyName()?.takeIf { it.isNotBlank() }
                ?: snap.verifiedCompanyName
                ?: "Carelon"
            ).trim().ifBlank { "Carelon" }.take(120)
        return Triple(authoritativeCid, ccode, cname)
    }

    fun startOperationalListeners(
        scope: CoroutineScope,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublishAdmin: Boolean,
        canPublishSupervisor: Boolean,
    ) {
        listenersJob?.cancel()
        val uid = auth.currentUser?.uid ?: return
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(companyCode)
        val cleanName = companyName.trim().ifBlank { "Carelon" }.take(120)
        val companyDoc = db.collection("companies").document(cleanCompanyId)

        initializedBroadcastListener = false
        listenersJob = scope.launch {
            // 1. Live Listener: Duty Policy, Allowed Work Apps & Movement Settings
            launch {
                val docRef = companyDoc.collection("sync_state").document("duty_policy")
                docRef.snapshots()
                    .catch { err -> logListenerError(err, uid, docRef.path) }
                    .collect { snap ->
                        handleDutyPolicySnapshot(snap, cleanCompanyId, cleanCode, cleanName, canPublishAdmin)
                    }
            }

            // 2. Live Listener: Org Structure (Buildings, Floors, Master Options, Shift Configs, Zones, Categories)
            launch {
                val docRef = companyDoc.collection("sync_state").document("org_structure")
                docRef.snapshots()
                    .catch { err -> logListenerError(err, uid, docRef.path) }
                    .collect { snap ->
                        handleOrgStructureSnapshot(snap, cleanCompanyId, cleanCode, cleanName, canPublishAdmin)
                    }
            }

            // 3. Live Listener: Weekly Duty Rosters & Daily Shift Rosters
            launch {
                val docRef = companyDoc.collection("sync_state").document("weekly_rosters")
                docRef.snapshots()
                    .catch { err -> logListenerError(err, uid, docRef.path) }
                    .collect { snap ->
                        handleWeeklyRostersSnapshot(snap, cleanCompanyId, cleanCode, cleanName, canPublishSupervisor)
                    }
            }

            // 4. Live Listener: Floor Assignments & QR Scan Logs
            launch {
                val docRef = companyDoc.collection("sync_state").document("floor_deployments")
                docRef.snapshots()
                    .catch { err -> logListenerError(err, uid, docRef.path) }
                    .collect { snap ->
                        handleFloorDeploymentsSnapshot(snap, cleanCompanyId, cleanCode, cleanName)
                    }
            }

            // 5. Live Collection Listener: Duty & Inspection Photos (downloads actual cloud image bytes!)
            launch {
                val colRef = companyDoc.collection("duty_photos")
                    .orderBy("capturedAtMillis", Query.Direction.DESCENDING)
                    .limit(120)
                colRef.snapshots()
                    .catch { err -> logListenerError(err, uid, "companies/$cleanCompanyId/duty_photos") }
                    .collect { querySnap ->
                        for (doc in querySnap.documents) {
                            hydrateDutyPhotoDoc(doc, cleanCompanyId, cleanName)
                        }
                    }
            }

            // 6. Live Collection Listener: Cleaning Complaints (downloads before/after cloud photos!)
            launch {
                val colRef = companyDoc.collection("complaints")
                    .orderBy("reportedAtMillis", Query.Direction.DESCENDING)
                    .limit(150)
                colRef.snapshots()
                    .catch { err -> logListenerError(err, uid, "companies/$cleanCompanyId/complaints") }
                    .collect { querySnap ->
                        for (doc in querySnap.documents) {
                            hydrateComplaintDoc(doc, cleanCompanyId)
                        }
                    }
            }

            // 7. Live Collection Listener: Staff Requests & Approvals (Early Logout, Leave, Maintenance, Feedback, Password Reset)
            launch {
                val colRef = companyDoc.collection("requests")
                    .orderBy("requestedAtMillis", Query.Direction.DESCENDING)
                    .limit(200)
                colRef.snapshots()
                    .catch { err -> logListenerError(err, uid, "companies/$cleanCompanyId/requests") }
                    .collect { querySnap ->
                        val parsed = querySnap.documents.mapNotNull {
                            OperationsSyncMapper.requestFromSnapshot(it, cleanCompanyId)
                        }
                        _companyRequests.value = parsed
                        mirrorRequestsIntoLocalTables(parsed, cleanCompanyId, cleanName)
                    }
            }

            // 8. Live Listener: Supervisor Shift Reports (On-Duty / Upcoming / Completed Board)
            launch {
                val docRef = companyDoc.collection("sync_state").document("supervisor_shift_reports")
                docRef.snapshots()
                    .catch { err -> logListenerError(err, uid, docRef.path) }
                    .collect { snap ->
                        handleSupervisorShiftReportsSnapshot(snap, cleanCompanyId, cleanCode, cleanName, canPublishSupervisor)
                    }
            }

            // 9. Live Listener: Real-Time Admin-to-Staff Update Broadcast Channel
            launch {
                val docRef = companyDoc.collection("sync_state").document("live_broadcast")
                docRef.snapshots()
                    .catch { err -> logListenerError(err, uid, docRef.path) }
                    .collect { snap ->
                        handleLiveBroadcastSnapshot(snap, uid)
                    }
            }
        }
    }

    private fun logListenerError(error: Throwable, expectedUid: String, path: String) {
        val firestoreError = extractFirestoreException(error)
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        if (auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(root, OperationType.GET, path)
            Log.w(TAG, "Operational listener error at $path: ${root.message}")
        }
    }

    // =========================================================================
    // SNAPSHOT HYDRATION HANDLERS
    // =========================================================================

    private suspend fun handleDutyPolicySnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublishAdmin: Boolean,
    ) {
        if (!snapshot.exists()) {
            if (canPublishAdmin) {
                publishDutyPolicy(companyId, companyCode, companyName, secureVault.getSnapshot().activeEmployeeCode ?: "admin")
            }
            return
        }
        (snapshot.get("policyPayload") as? Map<*, *>)?.let { raw ->
            if (raw.isNotEmpty()) {
                workplaceModeDao.upsertDutyRestrictionPolicy(OperationsSyncMapper.mapToDutyPolicy(raw))
            }
        }
        val appsRaw = (snapshot.get("allowedAppsPayload") as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            .orEmpty()
        val parsedApps = appsRaw.mapNotNull { OperationsSyncMapper.mapToAllowedApp(it) }
        parsedApps.forEach { officeOsDao.upsertAllowedWorkApp(it) }
        if (parsedApps.isNotEmpty()) {
            val remoteIds = parsedApps.map { it.id }.toSet()
            officeOsDao.getAllowedAppsSnapshot()
                .filter { it.isCustom && it.id !in remoteIds }
                .forEach { removed -> officeOsDao.deleteAllowedWorkAppById(removed.id) }
        }

        (snapshot.get("movementSettingsPayload") as? Map<*, *>)?.let { raw ->
            if (raw.isNotEmpty()) {
                masterOpsDao.upsertMovementSettings(OperationsSyncMapper.mapToMovementSettings(raw))
            }
        }
    }

    private suspend fun handleOrgStructureSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublishAdmin: Boolean,
    ) {
        if (!snapshot.exists()) {
            if (canPublishAdmin) {
                publishOrgStructure(companyId, companyCode, companyName, secureVault.getSnapshot().activeEmployeeCode ?: "admin")
            }
            return
        }

        (snapshot.get("buildings") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val name = (raw["name"] as? String)?.trim().orEmpty()
            if (id.isBlank() || name.isBlank()) return@forEach
            enterpriseDao.upsertBuilding(
                BuildingEntity(
                    id = id,
                    companyId = (raw["companyId"] as? String)?.ifBlank { companyId } ?: companyId,
                    companyName = (raw["companyName"] as? String)?.ifBlank { companyName } ?: companyName,
                    buildingCode = (raw["buildingCode"] as? String)?.ifBlank { "BLD" } ?: "BLD",
                    name = name,
                    address = (raw["address"] as? String).orEmpty(),
                    isActive = (raw["isActive"] as? Boolean) ?: true,
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            )
        }

        (snapshot.get("orgFloors") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val name = (raw["name"] as? String)?.trim().orEmpty()
            val buildingId = (raw["buildingId"] as? String)?.trim().orEmpty()
            if (id.isBlank() || name.isBlank() || buildingId.isBlank()) return@forEach
            enterpriseDao.upsertOrgFloor(
                OrgFloorEntity(
                    id = id,
                    companyId = (raw["companyId"] as? String)?.ifBlank { companyId } ?: companyId,
                    companyName = (raw["companyName"] as? String)?.ifBlank { companyName } ?: companyName,
                    buildingId = buildingId,
                    buildingName = (raw["buildingName"] as? String).orEmpty(),
                    floorCode = (raw["floorCode"] as? String)?.ifBlank { "FLR" } ?: "FLR",
                    name = name,
                    sortOrder = (raw["sortOrder"] as? Number)?.toInt() ?: 0,
                    isActive = (raw["isActive"] as? Boolean) ?: true,
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            )
        }

        (snapshot.get("dynamicFloors") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val name = (raw["name"] as? String)?.trim().orEmpty()
            if (id.isBlank() || name.isBlank()) return@forEach
            masterOpsDao.upsertFloor(
                DynamicFloorEntity(
                    id = id,
                    name = name,
                    sortOrder = (raw["sortOrder"] as? Number)?.toInt() ?: 0,
                    isActive = (raw["isActive"] as? Boolean) ?: true,
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    companyId = (raw["companyId"] as? String)?.ifBlank { companyId } ?: companyId,
                )
            )
        }

        (snapshot.get("masterOptions") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val optionType = (raw["optionType"] as? String)?.trim().orEmpty()
            val value = (raw["value"] as? String)?.trim().orEmpty()
            if (id.isBlank() || optionType.isBlank() || value.isBlank()) return@forEach
            enterpriseDao.upsertMasterOption(
                MasterOptionEntity(
                    id = id,
                    optionType = optionType,
                    value = value,
                    description = (raw["description"] as? String).orEmpty(),
                    isActive = (raw["isActive"] as? Boolean) ?: true,
                    sortOrder = (raw["sortOrder"] as? Number)?.toInt() ?: 0,
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            )
        }

        (snapshot.get("shiftConfigs") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val code = (raw["code"] as? String)?.trim().orEmpty()
            val displayName = (raw["displayName"] as? String)?.trim().orEmpty()
            if (id.isBlank() || code.isBlank() || displayName.isBlank()) return@forEach
            enterpriseDao.upsertShiftConfig(
                ShiftConfigEntity(
                    id = id,
                    code = code,
                    displayName = displayName,
                    startTime = (raw["startTime"] as? String).orEmpty(),
                    endTime = (raw["endTime"] as? String).orEmpty(),
                    isOffOrLeave = (raw["isOffOrLeave"] as? Boolean) ?: false,
                    isActive = (raw["isActive"] as? Boolean) ?: true,
                    sortOrder = (raw["sortOrder"] as? Number)?.toInt() ?: 0,
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            )
        }

        (snapshot.get("zones") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val qrCode = (raw["qrCode"] as? String)?.trim().orEmpty()
            val areaName = (raw["areaName"] as? String)?.trim().orEmpty()
            if (id.isBlank() || qrCode.isBlank() || areaName.isBlank()) return@forEach
            housekeepingDao.upsertZone(
                HousekeepingZoneEntity(
                    id = id,
                    qrCode = qrCode,
                    building = (raw["building"] as? String).orEmpty(),
                    floorName = (raw["floorName"] as? String).orEmpty(),
                    wing = (raw["wing"] as? String).orEmpty(),
                    areaType = (raw["areaType"] as? String)?.ifBlank { "COMMON_AREA" } ?: "COMMON_AREA",
                    areaName = areaName,
                    isActive = (raw["isActive"] as? Boolean) ?: true,
                )
            )
        }

        (snapshot.get("categories") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val name = (raw["name"] as? String)?.trim().orEmpty()
            if (id.isBlank() || name.isBlank()) return@forEach
            masterOpsDao.upsertCategory(
                ComplaintCategoryEntity(
                    id = id,
                    name = name,
                    sortOrder = (raw["sortOrder"] as? Number)?.toInt() ?: 0,
                    isActive = (raw["isActive"] as? Boolean) ?: true,
                )
            )
        }
    }

    private suspend fun handleWeeklyRostersSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublishSupervisor: Boolean,
    ) {
        if (!snapshot.exists()) {
            if (canPublishSupervisor) {
                publishWeeklyRosters(companyId, companyCode, companyName, secureVault.getSnapshot().activeEmployeeCode ?: "admin")
            }
            return
        }

        (snapshot.get("weeklyRosters") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val weekStart = (raw["weekStartDate"] as? String)?.trim().orEmpty()
            if (id.isBlank() || weekStart.isBlank()) return@forEach
            enterpriseDao.upsertWeeklyRoster(
                WeeklyRosterEntity(
                    id = id,
                    weekStartDate = weekStart,
                    weekEndDate = (raw["weekEndDate"] as? String).orEmpty(),
                    title = (raw["title"] as? String)?.ifBlank { "Weekly Duty Roster" } ?: "Weekly Duty Roster",
                    companyName = (raw["companyName"] as? String)?.ifBlank { companyName } ?: companyName,
                    buildingName = (raw["buildingName"] as? String).orEmpty(),
                    floorName = (raw["floorName"] as? String).orEmpty(),
                    status = (raw["status"] as? String)?.ifBlank { "DRAFT" } ?: "DRAFT",
                    createdByCode = (raw["createdByCode"] as? String)?.ifBlank { "admin" } ?: "admin",
                    createdByName = (raw["createdByName"] as? String)?.ifBlank { "Administrator" } ?: "Administrator",
                    updatedByCode = (raw["updatedByCode"] as? String)?.ifBlank { "admin" } ?: "admin",
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            )
        }

        val parsedEntries = (snapshot.get("weeklyEntries") as? List<*>)?.mapNotNull { it as? Map<*, *> }
            ?.mapNotNull { raw ->
                val id = (raw["id"] as? String)?.trim().orEmpty()
                val rosterId = (raw["rosterId"] as? String)?.trim().orEmpty()
                val empCode = (raw["employeeCode"] as? String)?.trim().orEmpty()
                if (id.isBlank() || rosterId.isBlank() || empCode.isBlank()) return@mapNotNull null
                WeeklyRosterEntryEntity(
                    id = id,
                    rosterId = rosterId,
                    weekStartDate = (raw["weekStartDate"] as? String).orEmpty(),
                    employeeId = (raw["employeeId"] as? String).orEmpty(),
                    employeeCode = empCode,
                    employeeName = (raw["employeeName"] as? String).orEmpty(),
                    designation = (raw["designation"] as? String).orEmpty(),
                    companyName = (raw["companyName"] as? String)?.ifBlank { companyName } ?: companyName,
                    buildingName = (raw["buildingName"] as? String).orEmpty(),
                    floorName = (raw["floorName"] as? String).orEmpty(),
                    monShift = (raw["monShift"] as? String).orEmpty(),
                    tueShift = (raw["tueShift"] as? String).orEmpty(),
                    wedShift = (raw["wedShift"] as? String).orEmpty(),
                    thuShift = (raw["thuShift"] as? String).orEmpty(),
                    friShift = (raw["friShift"] as? String).orEmpty(),
                    satShift = (raw["satShift"] as? String).orEmpty(),
                    sunShift = (raw["sunShift"] as? String).orEmpty(),
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            }.orEmpty()
        if (parsedEntries.isNotEmpty()) {
            enterpriseDao.upsertWeeklyRosterEntries(parsedEntries)
        }

        (snapshot.get("dailyRosters") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val rosterDate = (raw["rosterDate"] as? String)?.trim().orEmpty()
            val empId = (raw["employeeId"] as? String)?.trim().orEmpty()
            if (id.isBlank() || rosterDate.isBlank() || empId.isBlank()) return@forEach
            masterOpsDao.upsertDailyShiftRoster(
                DailyShiftRosterEntity(
                    id = id,
                    companyName = (raw["companyName"] as? String)?.ifBlank { companyName } ?: companyName,
                    rosterDate = rosterDate,
                    employeeId = empId,
                    employeeCode = (raw["employeeCode"] as? String).orEmpty(),
                    employeeName = (raw["employeeName"] as? String).orEmpty(),
                    buildingName = (raw["buildingName"] as? String).orEmpty(),
                    floorName = (raw["floorName"] as? String).orEmpty(),
                    workArea = (raw["workArea"] as? String).orEmpty(),
                    shiftName = (raw["shiftName"] as? String).orEmpty(),
                    startHour = (raw["startHour"] as? Number)?.toInt() ?: 8,
                    startMinute = (raw["startMinute"] as? Number)?.toInt() ?: 0,
                    endHour = (raw["endHour"] as? Number)?.toInt() ?: 17,
                    endMinute = (raw["endMinute"] as? Number)?.toInt() ?: 0,
                    notes = (raw["notes"] as? String).orEmpty(),
                    updatedByCode = (raw["updatedByCode"] as? String).orEmpty(),
                    updatedByRole = (raw["updatedByRole"] as? String).orEmpty(),
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            )
        }
    }

    private suspend fun handleFloorDeploymentsSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
    ) {
        if (!snapshot.exists()) {
            if (housekeepingDao.getAllAssignmentsSnapshot().isNotEmpty() || housekeepingDao.getAllQrScansSnapshot().isNotEmpty()) {
                publishFloorDeployments(companyId, companyCode, companyName, secureVault.getSnapshot().activeEmployeeCode ?: "STAFF")
            }
            return
        }

        (snapshot.get("assignments") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val zoneId = (raw["zoneId"] as? String)?.trim().orEmpty()
            val empId = (raw["employeeId"] as? String)?.trim().orEmpty()
            if (id.isBlank() || zoneId.isBlank() || empId.isBlank()) return@forEach
            housekeepingDao.upsertAssignment(
                FloorAssignmentEntity(
                    id = id,
                    zoneId = zoneId,
                    qrCode = (raw["qrCode"] as? String).orEmpty(),
                    building = (raw["building"] as? String).orEmpty(),
                    floorName = (raw["floorName"] as? String).orEmpty(),
                    wing = (raw["wing"] as? String).orEmpty(),
                    areaName = (raw["areaName"] as? String).orEmpty(),
                    employeeId = empId,
                    employeeCode = (raw["employeeCode"] as? String).orEmpty(),
                    employeeName = (raw["employeeName"] as? String).orEmpty(),
                    scheduleType = (raw["scheduleType"] as? String)?.ifBlank { "DAILY" } ?: "DAILY",
                    shiftName = (raw["shiftName"] as? String).orEmpty(),
                    assignmentStatus = (raw["assignmentStatus"] as? String)?.ifBlank { "ASSIGNED" } ?: "ASSIGNED",
                    assignedByCode = (raw["assignedByCode"] as? String)?.ifBlank { "admin" } ?: "admin",
                    assignedByRole = (raw["assignedByRole"] as? String)?.ifBlank { "ADMIN" } ?: "ADMIN",
                    previousEmployeeCode = (raw["previousEmployeeCode"] as? String)?.takeIf { it.isNotBlank() },
                    previousEmployeeName = (raw["previousEmployeeName"] as? String)?.takeIf { it.isNotBlank() },
                    reassignmentNote = (raw["reassignmentNote"] as? String).orEmpty(),
                    effectiveDateKey = (raw["effectiveDateKey"] as? String).orEmpty(),
                    assignedAt = (raw["assignedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    isActive = (raw["isActive"] as? Boolean) ?: true,
                    syncStatus = SyncState.SYNCED,
                )
            )
        }

        (snapshot.get("qrScans") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val empId = (raw["employeeId"] as? String)?.trim().orEmpty()
            val zoneId = (raw["zoneId"] as? String)?.trim().orEmpty()
            if (id.isBlank() || empId.isBlank() || zoneId.isBlank()) return@forEach
            val checkOut = (raw["checkOutAt"] as? Number)?.toLong()?.takeIf { it > 0L }
            housekeepingDao.insertQrScan(
                QrScanLogEntity(
                    id = id,
                    employeeId = empId,
                    employeeCode = (raw["employeeCode"] as? String).orEmpty(),
                    employeeName = (raw["employeeName"] as? String).orEmpty(),
                    zoneId = zoneId,
                    qrCode = (raw["qrCode"] as? String).orEmpty(),
                    building = (raw["building"] as? String).orEmpty(),
                    floorName = (raw["floorName"] as? String).orEmpty(),
                    wing = (raw["wing"] as? String).orEmpty(),
                    areaName = (raw["areaName"] as? String).orEmpty(),
                    scanType = (raw["scanType"] as? String)?.ifBlank { "CHECK_IN" } ?: "CHECK_IN",
                    isAuthorized = (raw["isAuthorized"] as? Boolean) ?: true,
                    warningMessage = (raw["warningMessage"] as? String).orEmpty(),
                    dateKey = (raw["dateKey"] as? String).orEmpty(),
                    scannedAt = (raw["scannedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    checkOutAt = checkOut,
                    verifiedBySupervisorCode = (raw["verifiedBySupervisorCode"] as? String)?.takeIf { it.isNotBlank() },
                    syncStatus = SyncState.SYNCED,
                )
            )
        }
    }

    private suspend fun handleSupervisorShiftReportsSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublishSupervisor: Boolean,
    ) {
        if (!snapshot.exists()) {
            if (canPublishSupervisor && masterOpsDao.getAllSupervisorShiftReportsSnapshot().isNotEmpty()) {
                publishSupervisorShiftReports(
                    companyId = companyId,
                    companyCode = companyCode,
                    companyName = companyName,
                    actorCode = secureVault.getSnapshot().activeEmployeeCode ?: "SUPERVISOR",
                )
            }
            return
        }

        (snapshot.get("reports") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { raw ->
            val id = (raw["id"] as? String)?.trim().orEmpty()
            val supId = (raw["supervisorId"] as? String)?.trim().orEmpty()
            val supCode = (raw["supervisorCode"] as? String)?.trim().orEmpty()
            val rosterDate = (raw["rosterDate"] as? String)?.trim().orEmpty()
            if (id.isBlank() || supId.isBlank() || supCode.isBlank() || rosterDate.isBlank()) return@forEach
            val reportedAtVal = (raw["reportedAt"] as? Number)?.toLong()?.takeIf { it > 0L }
            val completedAtVal = (raw["completedAt"] as? Number)?.toLong()?.takeIf { it > 0L }
            masterOpsDao.upsertSupervisorShiftReport(
                SupervisorShiftReportEntity(
                    id = id,
                    companyId = (raw["companyId"] as? String)?.ifBlank { companyId } ?: companyId,
                    companyName = (raw["companyName"] as? String)?.ifBlank { companyName } ?: companyName,
                    supervisorId = supId,
                    supervisorCode = supCode,
                    supervisorName = (raw["supervisorName"] as? String)?.ifBlank { supCode } ?: supCode,
                    designation = (raw["designation"] as? String)?.ifBlank { "Shift Supervisor" } ?: "Shift Supervisor",
                    gender = (raw["gender"] as? String)?.ifBlank { StaffGender.MALE } ?: StaffGender.MALE,
                    mobileNumber = (raw["mobileNumber"] as? String).orEmpty(),
                    scheduledShiftName = (raw["scheduledShiftName"] as? String).orEmpty(),
                    reportedShiftName = (raw["reportedShiftName"] as? String).orEmpty(),
                    rosterDate = rosterDate,
                    reportedAt = reportedAtVal,
                    completedAt = completedAtVal,
                    status = (raw["status"] as? String)?.ifBlank { SupervisorDutyReportStatus.NOT_REPORTED }
                        ?: SupervisorDutyReportStatus.NOT_REPORTED,
                    isConfirmedScheduled = (raw["isConfirmedScheduled"] as? Boolean) ?: false,
                    notes = (raw["notes"] as? String).orEmpty(),
                    updatedByCode = (raw["updatedByCode"] as? String).orEmpty(),
                    updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            )
        }
    }

    private suspend fun handleLiveBroadcastSnapshot(
        snapshot: DocumentSnapshot,
        currentUid: String,
    ) {
        if (!snapshot.exists()) {
            initializedBroadcastListener = true
            return
        }
        val eventId = snapshot.getString("eventId")?.trim().orEmpty()
        val module = snapshot.getString("module")?.trim().orEmpty().ifBlank { "GENERAL" }
        val title = snapshot.getString("title")?.trim().orEmpty()
        val message = snapshot.getString("message")?.trim().orEmpty()
        val actorName = snapshot.getString("actorName")?.trim().orEmpty().ifBlank { "Administrator" }
        val actorRole = snapshot.getString("actorRole")?.trim().orEmpty().ifBlank { "ADMIN" }
        val timestampMillis = snapshot.getLong("eventTimestampMillis") ?: System.currentTimeMillis()
        val updatedByUid = snapshot.getString("updatedByUid")?.trim().orEmpty()

        val recent = (snapshot.get("recentEvents") as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            ?.mapNotNull { raw ->
                val eid = (raw["eventId"] as? String)?.trim().orEmpty()
                val etitle = (raw["title"] as? String)?.trim().orEmpty()
                val emsg = (raw["message"] as? String)?.trim().orEmpty()
                if (eid.isBlank() || etitle.isBlank()) return@mapNotNull null
                LiveAdminUpdateEvent(
                    eventId = eid,
                    module = (raw["module"] as? String)?.trim().orEmpty().ifBlank { "GENERAL" },
                    title = etitle,
                    message = emsg,
                    actorName = (raw["actorName"] as? String)?.trim().orEmpty().ifBlank { "Administrator" },
                    actorRole = (raw["actorRole"] as? String)?.trim().orEmpty().ifBlank { "ADMIN" },
                    timestampMillis = (raw["timestampMillis"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                )
            }.orEmpty()
        if (recent.isNotEmpty()) {
            _recentAdminUpdates.value = recent
        }

        if (eventId.isBlank() || title.isBlank()) {
            initializedBroadcastListener = true
            return
        }

        val currentEvent = LiveAdminUpdateEvent(
            eventId = eventId,
            module = module,
            title = title,
            message = message.ifBlank { title },
            actorName = actorName,
            actorRole = actorRole,
            timestampMillis = timestampMillis,
        )

        if (!initializedBroadcastListener) {
            // Cold-start snapshot: record seen ID without spamming stale notifications
            lastSeenBroadcastEventId = eventId
            initializedBroadcastListener = true
            return
        }

        if (eventId == lastSeenBroadcastEventId) return
        lastSeenBroadcastEventId = eventId

        // Only notify OTHER devices (skip echoing on the Admin device that authored the change)
        if (updatedByUid.isNotBlank() && updatedByUid == currentUid) return

        _latestAdminUpdate.value = currentEvent
        runCatching {
            masterOpsDao.insertNotification(
                AppNotificationEntity(
                    id = "bcast-$eventId",
                    targetRole = "ALL",
                    title = title,
                    message = message.ifBlank { title },
                    soundEnabled = true,
                    isRead = false,
                    createdAt = timestampMillis,
                )
            )
        }
        appContext?.let { ctx ->
            HousekeepingNotificationHelper.notifyEvent(
                context = ctx,
                title = title,
                message = message.ifBlank { title },
                notificationId = (eventId.hashCode() and 0x7FFFFFFF) % 100_000,
                openWorkLauncher = true,
            )
        }
    }

    private suspend fun hydrateDutyPhotoDoc(
        doc: DocumentSnapshot,
        companyId: String,
        companyName: String,
    ) {
        val id = doc.getString("id")?.trim().orEmpty().ifBlank { doc.id }
        val cloudMediaId = doc.getString("cloudMediaId")?.trim().orEmpty()
        if (id.isBlank() || cloudMediaId.isBlank()) return

        val cachedPath = cloudPhotoMediaService.ensureLocalCachedPhoto(
            companyId = companyId,
            mediaId = cloudMediaId,
            existingLocalPath = null,
        ) ?: cloudPhotoMediaService.localCacheFile(companyId, cloudMediaId).absolutePath

        workplaceModeDao.insertDutyPhoto(
            DutyPhotoEntity(
                id = id,
                companyName = doc.getString("companyName")?.ifBlank { companyName } ?: companyName,
                employeeId = doc.getString("employeeId").orEmpty(),
                employeeCode = doc.getString("employeeCode").orEmpty(),
                employeeName = doc.getString("employeeName").orEmpty(),
                dateKey = doc.getString("dateKey").orEmpty(),
                siteName = doc.getString("siteName").orEmpty(),
                building = doc.getString("building").orEmpty(),
                floorName = doc.getString("floorName").orEmpty(),
                workArea = doc.getString("workArea").orEmpty(),
                activityCategory = doc.getString("activityCategory").orEmpty(),
                notes = doc.getString("notes").orEmpty(),
                filePath = cachedPath,
                capturedAt = doc.getLong("capturedAtMillis") ?: System.currentTimeMillis(),
                syncStatus = SyncState.SYNCED,
            )
        )
    }

    private suspend fun hydrateComplaintDoc(
        doc: DocumentSnapshot,
        companyId: String,
    ) {
        val id = doc.getString("id")?.trim().orEmpty().ifBlank { doc.id }
        val ticketCode = doc.getString("ticketCode")?.trim().orEmpty()
        if (id.isBlank() || ticketCode.isBlank()) return

        val existing = housekeepingDao.findComplaintById(id)
        val beforeMediaId = doc.getString("beforeCloudMediaId").orEmpty()
        val afterMediaId = doc.getString("afterCloudMediaId").orEmpty()

        val beforePath = if (beforeMediaId.isNotBlank()) {
            cloudPhotoMediaService.ensureLocalCachedPhoto(companyId, beforeMediaId, existing?.beforePhotoPath)
        } else {
            existing?.beforePhotoPath
        }
        val afterPath = if (afterMediaId.isNotBlank()) {
            cloudPhotoMediaService.ensureLocalCachedPhoto(companyId, afterMediaId, existing?.afterPhotoPath)
        } else {
            existing?.afterPhotoPath
        }

        val reportedAt = doc.getLong("reportedAtMillis") ?: System.currentTimeMillis()
        val remote = CleaningComplaintEntity(
            id = id,
            ticketCode = ticketCode,
            zoneId = doc.getString("zoneId").orEmpty().ifBlank { "zone-general" },
            qrCode = doc.getString("qrCode").orEmpty(),
            building = doc.getString("building").orEmpty(),
            floorName = doc.getString("floorName").orEmpty(),
            wing = doc.getString("wing").orEmpty(),
            areaName = doc.getString("areaName").orEmpty(),
            category = doc.getString("category").orEmpty(),
            description = doc.getString("description").orEmpty(),
            priority = doc.getString("priority")?.ifBlank { ComplaintPriority.HIGH } ?: ComplaintPriority.HIGH,
            beforePhotoPath = beforePath,
            afterPhotoPath = afterPath,
            reportedById = doc.getString("reportedById").orEmpty(),
            reportedByCode = doc.getString("reportedByCode").orEmpty(),
            reportedByName = doc.getString("reportedByName").orEmpty(),
            assignedEmployeeId = doc.getString("assignedEmployeeId")?.takeIf { it.isNotBlank() },
            assignedEmployeeCode = doc.getString("assignedEmployeeCode")?.takeIf { it.isNotBlank() },
            assignedEmployeeName = doc.getString("assignedEmployeeName")?.takeIf { it.isNotBlank() },
            status = doc.getString("status")?.ifBlank { ComplaintStatus.PENDING } ?: ComplaintStatus.PENDING,
            reportedAt = reportedAt,
            dueAt = doc.getLong("dueAtMillis")?.takeIf { it > 0L } ?: (reportedAt + 45L * 60_000L),
            acceptedAt = doc.getLong("acceptedAtMillis")?.takeIf { it > 0L },
            startedAt = doc.getLong("startedAtMillis")?.takeIf { it > 0L },
            completedAt = doc.getLong("completedAtMillis")?.takeIf { it > 0L },
            verifiedAt = doc.getLong("verifiedAtMillis")?.takeIf { it > 0L },
            verifiedByName = doc.getString("verifiedByName")?.takeIf { it.isNotBlank() },
            rejectionRemarks = doc.getString("rejectionRemarks").orEmpty(),
            completionRemarks = doc.getString("completionRemarks").orEmpty(),
            syncStatus = SyncState.SYNCED,
        )
        housekeepingDao.upsertComplaint(OperationsSyncMapper.mergeComplaint(existing, remote))
    }

    private suspend fun mirrorRequestsIntoLocalTables(
        requests: List<SyncedStaffRequestRecord>,
        companyId: String,
        companyName: String,
    ) {
        for (req in requests) {
            when (req.requestType) {
                StaffRequestType.EARLY_LOGOUT -> {
                    if (req.status == StaffRequestStatus.APPROVED) {
                        // Immediately unlock the staff member's active shift on their device!
                        val activeSession = officeOsDao.getActiveSession(req.employeeId)
                            ?: officeOsDao.getAllAttendanceSnapshot().firstOrNull {
                                (it.id == req.shiftId || it.employeeCode.equals(req.employeeCode, ignoreCase = true)) &&
                                    it.status != com.example.data.local.ShiftStatus.COMPLETED
                            }
                        if (activeSession != null && !activeSession.emergencyUnlocked) {
                            officeOsDao.updateAttendance(
                                activeSession.copy(
                                    emergencyUnlocked = true,
                                    notes = listOf(
                                        activeSession.notes,
                                        "Early Logout APPROVED by ${req.decidedByName.ifBlank { req.decidedByCode }}: ${req.approverRemarks.ifBlank { req.reason }}"
                                    ).filter { it.isNotBlank() }.joinToString(" | ")
                                )
                            )
                        }
                        masterOpsDao.insertEmergencyUnlock(
                            EmergencyShiftUnlockEntity(
                                id = "unlock-${req.id}",
                                shiftId = req.shiftId.ifBlank { activeSession?.id.orEmpty() },
                                employeeId = req.employeeId,
                                employeeCode = req.employeeCode,
                                employeeName = req.employeeName,
                                adminCode = req.decidedByCode.ifBlank { "APPROVER" },
                                reason = req.approverRemarks.ifBlank { req.reason },
                                unlockedAt = req.decidedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                            )
                        )
                    }
                }
                StaffRequestType.FEEDBACK -> {
                    masterOpsDao.upsertFeedbackRequest(
                        FeedbackRequestEntity(
                            id = req.id,
                            ticketCode = req.ticketCode,
                            companyName = companyName,
                            submittedById = req.employeeId,
                            submittedByCode = req.employeeCode,
                            submittedByName = req.employeeName,
                            submittedByRole = req.requesterRole,
                            category = req.category.ifBlank { "Other" },
                            priority = req.priority,
                            title = req.title,
                            description = req.reason,
                            status = OperationsSyncMapper.requestStatusToFeedbackStatus(req.status),
                            backendTeamResponse = req.approverRemarks,
                            updatedByCode = req.decidedByCode.takeIf { it.isNotBlank() },
                            createdAt = req.requestedAtMillis,
                            updatedAt = req.decidedAtMillis.takeIf { it > 0L } ?: req.requestedAtMillis,
                        )
                    )
                }
                StaffRequestType.PASSWORD_RESET -> {
                    val resetStatus = when (req.status) {
                        StaffRequestStatus.APPROVED -> PasswordResetStatus.APPROVED_TEMP_ISSUED
                        StaffRequestStatus.REJECTED, StaffRequestStatus.CANCELLED -> PasswordResetStatus.REJECTED
                        else -> PasswordResetStatus.PENDING
                    }
                    enterpriseDao.upsertPasswordResetRequest(
                        PasswordResetRequestEntity(
                            id = req.id,
                            employeeId = req.employeeId,
                            employeeCode = req.employeeCode,
                            employeeName = req.employeeName,
                            role = req.requesterRole,
                            registeredPhone = req.category,
                            reason = req.reason,
                            status = resetStatus,
                            requestedAt = req.requestedAtMillis,
                            handledByAdminCode = req.decidedByCode.takeIf { it.isNotBlank() },
                            handledAt = req.decidedAtMillis.takeIf { it > 0L },
                            adminNotes = req.approverRemarks,
                        )
                    )
                }
            }
        }
    }

    // =========================================================================
    // PUBLISHERS & OFFLINE QUEUE FLUSH
    // =========================================================================

    suspend fun publishDutyPolicy(
        companyId: String? = null,
        companyCode: String? = null,
        companyName: String? = null,
        actorCode: String = "admin",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(companyId)
        val finalCode = companyCode?.takeIf { it.isNotBlank() } ?: ccode
        val finalName = companyName?.takeIf { it.isNotBlank() } ?: cname
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            pendingOpTopics[PendingOpSyncTopic.DUTY_POLICY] = actorCode
            return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        }
        val docRef = db.collection("companies").document(cid).collection("sync_state").document("duty_policy")
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, finalCode, finalName)?.getOrThrow()
            val policy = workplaceModeDao.getDutyRestrictionPolicy() ?: DutyRestrictionPolicyEntity()
            val apps = officeOsDao.getAllowedAppsSnapshot().take(50).map { OperationsSyncMapper.allowedAppToMap(it) }
            val movement = masterOpsDao.getMovementSettingsSnapshot() ?: MovementSettingsEntity()
            val existing = docRef.get().await()
            val cleanActor = actorCode.trim().ifBlank { "admin" }.take(60)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cid,
                        "policyPayload" to OperationsSyncMapper.dutyPolicyToMap(policy),
                        "allowedAppsPayload" to apps,
                        "movementSettingsPayload" to OperationsSyncMapper.movementSettingsToMap(movement),
                        "revision" to 1L,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRev = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "policyPayload" to OperationsSyncMapper.dutyPolicyToMap(policy),
                        "allowedAppsPayload" to apps,
                        "movementSettingsPayload" to OperationsSyncMapper.movementSettingsToMap(movement),
                        "revision" to nextRev,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingOpTopics.remove(PendingOpSyncTopic.DUTY_POLICY)
            publishLiveAdminUpdate(
                companyId = cid,
                companyCode = finalCode,
                companyName = finalName,
                module = "DUTY_POLICY",
                title = "Duty Policy & Work Apps Updated",
                message = "Admin updated duty restrictions, movement rules, or allowed work apps (${apps.size} app(s)).",
                actorCode = cleanActor,
                actorName = policy.updatedByName.ifBlank { cleanActor },
                actorRole = "ADMIN",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingOpTopics[PendingOpSyncTopic.DUTY_POLICY] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun publishOrgStructure(
        companyId: String? = null,
        companyCode: String? = null,
        companyName: String? = null,
        actorCode: String = "admin",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(companyId)
        val finalCode = companyCode?.takeIf { it.isNotBlank() } ?: ccode
        val finalName = companyName?.takeIf { it.isNotBlank() } ?: cname
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            pendingOpTopics[PendingOpSyncTopic.ORG_STRUCTURE] = actorCode
            return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        }
        val docRef = db.collection("companies").document(cid).collection("sync_state").document("org_structure")
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, finalCode, finalName)?.getOrThrow()
            val buildings = enterpriseDao.getBuildingsSnapshot()
                .filter { it.companyId.equals(cid, ignoreCase = true) || it.companyName.equals(finalName, ignoreCase = true) }
                .take(100)
                .map { b ->
                    mapOf(
                        "id" to b.id, "companyId" to cid, "companyName" to finalName,
                        "buildingCode" to b.buildingCode, "name" to b.name, "address" to b.address,
                        "isActive" to b.isActive, "updatedAt" to b.updatedAt,
                    )
                }
            val orgFloors = enterpriseDao.getOrgFloorsSnapshot()
                .filter { it.companyId.equals(cid, ignoreCase = true) || it.companyName.equals(finalName, ignoreCase = true) }
                .take(200)
                .map { f ->
                    mapOf(
                        "id" to f.id, "companyId" to cid, "companyName" to finalName,
                        "buildingId" to f.buildingId, "buildingName" to f.buildingName,
                        "floorCode" to f.floorCode, "name" to f.name, "sortOrder" to f.sortOrder,
                        "isActive" to f.isActive, "updatedAt" to f.updatedAt,
                    )
                }
            val dynamicFloors = masterOpsDao.getAllFloorsSnapshot()
                .filter { it.companyId.equals(cid, ignoreCase = true) || it.companyId.isBlank() }
                .take(100)
                .map { df ->
                    mapOf(
                        "id" to df.id, "name" to df.name, "sortOrder" to df.sortOrder,
                        "isActive" to df.isActive, "updatedAt" to df.updatedAt, "companyId" to cid,
                    )
                }
            val masterOptions = enterpriseDao.getMasterOptionsSnapshot().take(200).map { opt ->
                mapOf(
                    "id" to opt.id, "optionType" to opt.optionType, "value" to opt.value,
                    "description" to opt.description, "isActive" to opt.isActive,
                    "sortOrder" to opt.sortOrder, "updatedAt" to opt.updatedAt,
                )
            }
            val shiftConfigs = enterpriseDao.getShiftConfigsSnapshot().take(60).map { sc ->
                mapOf(
                    "id" to sc.id, "code" to sc.code, "displayName" to sc.displayName,
                    "startTime" to sc.startTime, "endTime" to sc.endTime,
                    "isOffOrLeave" to sc.isOffOrLeave, "isActive" to sc.isActive,
                    "sortOrder" to sc.sortOrder, "updatedAt" to sc.updatedAt,
                )
            }
            val zones = housekeepingDao.getAllZonesSnapshot().take(200).map { z ->
                mapOf(
                    "id" to z.id, "qrCode" to z.qrCode, "building" to z.building,
                    "floorName" to z.floorName, "wing" to z.wing, "areaType" to z.areaType,
                    "areaName" to z.areaName, "isActive" to z.isActive,
                )
            }
            val categories = masterOpsDao.getAllCategoriesSnapshot().take(100).map { cat ->
                mapOf(
                    "id" to cat.id,
                    "name" to cat.name,
                    "sortOrder" to cat.sortOrder,
                    "isActive" to cat.isActive,
                )
            }

            val existing = docRef.get().await()
            val cleanActor = actorCode.trim().ifBlank { "admin" }.take(60)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cid,
                        "buildings" to buildings,
                        "orgFloors" to orgFloors,
                        "dynamicFloors" to dynamicFloors,
                        "masterOptions" to masterOptions,
                        "shiftConfigs" to shiftConfigs,
                        "zones" to zones,
                        "categories" to categories,
                        "revision" to 1L,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRev = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "buildings" to buildings,
                        "orgFloors" to orgFloors,
                        "dynamicFloors" to dynamicFloors,
                        "masterOptions" to masterOptions,
                        "shiftConfigs" to shiftConfigs,
                        "zones" to zones,
                        "categories" to categories,
                        "revision" to nextRev,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingOpTopics.remove(PendingOpSyncTopic.ORG_STRUCTURE)
            publishLiveAdminUpdate(
                companyId = cid,
                companyCode = finalCode,
                companyName = finalName,
                module = "ORG_STRUCTURE",
                title = "Floors, Zones & Shift Setup Updated",
                message = "Admin updated buildings, floors, shifts, zones, or complaint categories for $finalName.",
                actorCode = cleanActor,
                actorName = cleanActor,
                actorRole = "ADMIN",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingOpTopics[PendingOpSyncTopic.ORG_STRUCTURE] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun publishWeeklyRosters(
        companyId: String? = null,
        companyCode: String? = null,
        companyName: String? = null,
        actorCode: String = "admin",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(companyId)
        val finalCode = companyCode?.takeIf { it.isNotBlank() } ?: ccode
        val finalName = companyName?.takeIf { it.isNotBlank() } ?: cname
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            pendingOpTopics[PendingOpSyncTopic.WEEKLY_ROSTERS] = actorCode
            return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        }
        val docRef = db.collection("companies").document(cid).collection("sync_state").document("weekly_rosters")
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, finalCode, finalName)?.getOrThrow()
            val weeklyRosters = enterpriseDao.getWeeklyRostersSnapshot()
                .filter { it.companyName.isBlank() || it.companyName.equals(finalName, ignoreCase = true) }
                .take(60)
                .map { r ->
                    mapOf(
                        "id" to r.id, "weekStartDate" to r.weekStartDate, "weekEndDate" to r.weekEndDate,
                        "title" to r.title, "companyName" to r.companyName.ifBlank { finalName },
                        "buildingName" to r.buildingName, "floorName" to r.floorName, "status" to r.status,
                        "createdByCode" to r.createdByCode, "createdByName" to r.createdByName,
                        "updatedByCode" to r.updatedByCode, "updatedAt" to r.updatedAt,
                    )
                }
            val weeklyEntries = enterpriseDao.getAllWeeklyRosterEntriesSnapshot()
                .filter { it.companyName.isBlank() || it.companyName.equals(finalName, ignoreCase = true) }
                .take(400)
                .map { e ->
                    mapOf(
                        "id" to e.id, "rosterId" to e.rosterId, "weekStartDate" to e.weekStartDate,
                        "employeeId" to e.employeeId, "employeeCode" to e.employeeCode,
                        "employeeName" to e.employeeName, "designation" to e.designation,
                        "companyName" to e.companyName.ifBlank { finalName },
                        "buildingName" to e.buildingName, "floorName" to e.floorName,
                        "monShift" to e.monShift, "tueShift" to e.tueShift, "wedShift" to e.wedShift,
                        "thuShift" to e.thuShift, "friShift" to e.friShift, "satShift" to e.satShift,
                        "sunShift" to e.sunShift, "updatedAt" to e.updatedAt,
                    )
                }
            val dailyRosters = masterOpsDao.getAllDailyShiftRostersSnapshot()
                .filter { it.companyName.isBlank() || it.companyName.equals(finalName, ignoreCase = true) }
                .take(300)
                .map { d ->
                    mapOf(
                        "id" to d.id, "companyName" to d.companyName.ifBlank { finalName },
                        "rosterDate" to d.rosterDate, "employeeId" to d.employeeId,
                        "employeeCode" to d.employeeCode, "employeeName" to d.employeeName,
                        "buildingName" to d.buildingName, "floorName" to d.floorName,
                        "workArea" to d.workArea, "shiftName" to d.shiftName,
                        "startHour" to d.startHour, "startMinute" to d.startMinute,
                        "endHour" to d.endHour, "endMinute" to d.endMinute,
                        "notes" to d.notes, "updatedByCode" to d.updatedByCode,
                        "updatedByRole" to d.updatedByRole, "updatedAt" to d.updatedAt,
                    )
                }

            val existing = docRef.get().await()
            val cleanActor = actorCode.trim().ifBlank { "admin" }.take(60)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cid,
                        "weeklyRosters" to weeklyRosters,
                        "weeklyEntries" to weeklyEntries,
                        "dailyRosters" to dailyRosters,
                        "revision" to 1L,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRev = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "weeklyRosters" to weeklyRosters,
                        "weeklyEntries" to weeklyEntries,
                        "dailyRosters" to dailyRosters,
                        "revision" to nextRev,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingOpTopics.remove(PendingOpSyncTopic.WEEKLY_ROSTERS)
            publishLiveAdminUpdate(
                companyId = cid,
                companyCode = finalCode,
                companyName = finalName,
                module = "WEEKLY_ROSTERS",
                title = "Duty Roster Published",
                message = "Updated weekly/daily shift roster for $finalName (${weeklyEntries.size} weekly entries, ${dailyRosters.size} daily shifts).",
                actorCode = cleanActor,
                actorName = cleanActor,
                actorRole = "ADMIN",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingOpTopics[PendingOpSyncTopic.WEEKLY_ROSTERS] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun publishFloorDeployments(
        companyId: String? = null,
        companyCode: String? = null,
        companyName: String? = null,
        actorCode: String = "STAFF",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(companyId)
        val finalCode = companyCode?.takeIf { it.isNotBlank() } ?: ccode
        val finalName = companyName?.takeIf { it.isNotBlank() } ?: cname
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            pendingOpTopics[PendingOpSyncTopic.FLOOR_DEPLOYMENTS] = actorCode
            return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        }
        val docRef = db.collection("companies").document(cid).collection("sync_state").document("floor_deployments")
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, finalCode, finalName)?.getOrThrow()
            val assignments = housekeepingDao.getAllAssignmentsSnapshot().take(300).map { a ->
                mapOf(
                    "id" to a.id, "zoneId" to a.zoneId, "qrCode" to a.qrCode,
                    "building" to a.building, "floorName" to a.floorName, "wing" to a.wing,
                    "areaName" to a.areaName, "employeeId" to a.employeeId,
                    "employeeCode" to a.employeeCode, "employeeName" to a.employeeName,
                    "scheduleType" to a.scheduleType, "shiftName" to a.shiftName,
                    "assignmentStatus" to a.assignmentStatus, "assignedByCode" to a.assignedByCode,
                    "assignedByRole" to a.assignedByRole,
                    "previousEmployeeCode" to (a.previousEmployeeCode ?: ""),
                    "previousEmployeeName" to (a.previousEmployeeName ?: ""),
                    "reassignmentNote" to a.reassignmentNote, "effectiveDateKey" to a.effectiveDateKey,
                    "assignedAt" to a.assignedAt, "isActive" to a.isActive,
                )
            }
            val scans = housekeepingDao.getAllQrScansSnapshot().take(200).map { s ->
                mapOf(
                    "id" to s.id, "employeeId" to s.employeeId, "employeeCode" to s.employeeCode,
                    "employeeName" to s.employeeName, "zoneId" to s.zoneId, "qrCode" to s.qrCode,
                    "building" to s.building, "floorName" to s.floorName, "wing" to s.wing,
                    "areaName" to s.areaName, "scanType" to s.scanType, "isAuthorized" to s.isAuthorized,
                    "warningMessage" to s.warningMessage, "dateKey" to s.dateKey,
                    "scannedAt" to s.scannedAt, "checkOutAt" to (s.checkOutAt ?: 0L),
                    "verifiedBySupervisorCode" to (s.verifiedBySupervisorCode ?: ""),
                )
            }

            val existing = docRef.get().await()
            val cleanActor = actorCode.trim().ifBlank { "STAFF" }.take(60)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cid,
                        "assignments" to assignments,
                        "qrScans" to scans,
                        "revision" to 1L,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRev = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "assignments" to assignments,
                        "qrScans" to scans,
                        "revision" to nextRev,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingOpTopics.remove(PendingOpSyncTopic.FLOOR_DEPLOYMENTS)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingOpTopics[PendingOpSyncTopic.FLOOR_DEPLOYMENTS] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun publishSupervisorShiftReports(
        companyId: String? = null,
        companyCode: String? = null,
        companyName: String? = null,
        actorCode: String = "SUPERVISOR",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(companyId)
        val finalCode = companyCode?.takeIf { it.isNotBlank() } ?: ccode
        val finalName = companyName?.takeIf { it.isNotBlank() } ?: cname
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            pendingOpTopics[PendingOpSyncTopic.SUPERVISOR_SHIFT_REPORTS] = actorCode
            return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        }
        val docRef = db.collection("companies").document(cid).collection("sync_state").document("supervisor_shift_reports")
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, finalCode, finalName)?.getOrThrow()
            val reports = masterOpsDao.getAllSupervisorShiftReportsSnapshot()
                .filter {
                    it.companyId.isBlank() ||
                        it.companyId.equals(cid, ignoreCase = true) ||
                        it.companyName.equals(finalName, ignoreCase = true)
                }
                .take(200)
                .map { r ->
                    mapOf(
                        "id" to r.id,
                        "companyId" to cid,
                        "companyName" to r.companyName.ifBlank { finalName },
                        "supervisorId" to r.supervisorId,
                        "supervisorCode" to r.supervisorCode,
                        "supervisorName" to r.supervisorName,
                        "designation" to r.designation,
                        "gender" to r.gender,
                        "mobileNumber" to r.mobileNumber,
                        "scheduledShiftName" to r.scheduledShiftName,
                        "reportedShiftName" to r.reportedShiftName,
                        "rosterDate" to r.rosterDate,
                        "reportedAt" to (r.reportedAt ?: 0L),
                        "completedAt" to (r.completedAt ?: 0L),
                        "status" to r.status,
                        "isConfirmedScheduled" to r.isConfirmedScheduled,
                        "notes" to r.notes,
                        "updatedByCode" to r.updatedByCode,
                        "updatedAt" to r.updatedAt,
                    )
                }

            val existing = docRef.get().await()
            val cleanActor = actorCode.trim().ifBlank { "SUPERVISOR" }.take(60)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cid,
                        "reports" to reports,
                        "revision" to 1L,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRev = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "reports" to reports,
                        "revision" to nextRev,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingOpTopics.remove(PendingOpSyncTopic.SUPERVISOR_SHIFT_REPORTS)
            publishLiveAdminUpdate(
                companyId = cid,
                companyCode = finalCode,
                companyName = finalName,
                module = "SUPERVISOR_SHIFT_BOARD",
                title = "On-Duty Supervisor Board Updated",
                message = "Supervisor shift status updated for $finalName (${reports.size} report(s)).",
                actorCode = cleanActor,
                actorName = cleanActor,
                actorRole = "SUPERVISOR",
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingOpTopics[PendingOpSyncTopic.SUPERVISOR_SHIFT_REPORTS] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Broadcasts a real-time Admin/Supervisor update notification over `/companies/{companyId}/sync_state/live_broadcast`
     * so every Staff phone registered under the same Company Code receives instant in-app + Android notification feedback.
     * Never exposes any Admin email address or backend credential.
     */
    suspend fun publishLiveAdminUpdate(
        companyId: String? = null,
        companyCode: String? = null,
        companyName: String? = null,
        module: String,
        title: String,
        message: String,
        actorCode: String = "admin",
        actorName: String = "Administrator",
        actorRole: String = "ADMIN",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(companyId)
        val finalCode = companyCode?.takeIf { it.isNotBlank() } ?: ccode
        val finalName = companyName?.takeIf { it.isNotBlank() } ?: cname
        val uid = auth.currentUser?.uid ?: return@withContext Result.success(Unit)

        val safeEventId = CloudSyncMapper.sanitizeFirestoreId(
            "evt-${UUID.randomUUID().toString().take(12)}",
            "evt-${System.currentTimeMillis()}"
        )
        val cleanModule = module.trim().ifBlank { "GENERAL" }.take(60)
        val cleanTitle = title.trim().ifBlank { "Company Update" }.take(140)
        val cleanMessage = message.trim().ifBlank { "$finalName settings were updated." }.take(320)
        val cleanActorCode = actorCode.trim().ifBlank { "admin" }.take(60)
        val cleanActorName = actorName.trim().ifBlank { "Administrator" }.take(120)
        val cleanActorRole = actorRole.trim().ifBlank { "ADMIN" }.take(30)
        val now = System.currentTimeMillis()
        val docRef = db.collection("companies").document(cid).collection("sync_state").document("live_broadcast")

        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, finalCode, finalName)?.getOrThrow()
            val existing = runCatching { docRef.get().await() }.getOrNull()
            val prevRecent = (existing?.get("recentEvents") as? List<*>)
                ?.mapNotNull { it as? Map<*, *> }
                ?.map { m ->
                    mapOf(
                        "eventId" to ((m["eventId"] as? String).orEmpty().take(120)),
                        "module" to ((m["module"] as? String).orEmpty().take(60)),
                        "title" to ((m["title"] as? String).orEmpty().take(140)),
                        "message" to ((m["message"] as? String).orEmpty().take(320)),
                        "actorName" to ((m["actorName"] as? String).orEmpty().take(120)),
                        "actorRole" to ((m["actorRole"] as? String).orEmpty().take(30)),
                        "timestampMillis" to ((m["timestampMillis"] as? Number)?.toLong() ?: now),
                    )
                }.orEmpty()
            val newItem = mapOf(
                "eventId" to safeEventId,
                "module" to cleanModule,
                "title" to cleanTitle,
                "message" to cleanMessage,
                "actorName" to cleanActorName,
                "actorRole" to cleanActorRole,
                "timestampMillis" to now,
            )
            val updatedRecent = (listOf(newItem) + prevRecent).take(25)

            if (existing == null || !existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cid,
                        "eventId" to safeEventId,
                        "module" to cleanModule,
                        "title" to cleanTitle,
                        "message" to cleanMessage,
                        "actorName" to cleanActorName,
                        "actorRole" to cleanActorRole,
                        "eventTimestampMillis" to now,
                        "recentEvents" to updatedRecent,
                        "revision" to 1L,
                        "updatedByCode" to cleanActorCode,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRev = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "eventId" to safeEventId,
                        "module" to cleanModule,
                        "title" to cleanTitle,
                        "message" to cleanMessage,
                        "actorName" to cleanActorName,
                        "actorRole" to cleanActorRole,
                        "eventTimestampMillis" to now,
                        "recentEvents" to updatedRecent,
                        "revision" to nextRev,
                        "updatedByCode" to cleanActorCode,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Non-fatal: primary domain document was already persisted
            Log.w(TAG, "Live broadcast skipped/failed at ${docRef.path}: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Uploads the actual photo bytes to `/companies/{companyId}/media/{mediaId}` and publishes
     * the real-time metadata record to `/companies/{companyId}/duty_photos/{photoId}`.
     */
    suspend fun publishDutyPhotoWithMedia(
        photo: DutyPhotoEntity,
        companyId: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(companyId)
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            pendingDutyPhotos[photo.id] = photo
            return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        }
        val safePhotoId = CloudSyncMapper.sanitizeFirestoreId(photo.id, "photo-${UUID.randomUUID().toString().take(8)}")
        val docRef = db.collection("companies").document(cid).collection("duty_photos").document(safePhotoId)
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, ccode, cname)?.getOrThrow()
            val mediaId = cloudPhotoMediaService.uploadLocalPhoto(
                companyId = cid,
                localFilePath = photo.filePath,
                category = CloudMediaCategory.DUTY_PHOTO,
                employeeCode = photo.employeeCode,
                employeeName = photo.employeeName,
                floorName = photo.floorName,
            ).getOrThrow()

            val payload = mapOf(
                "id" to safePhotoId,
                "companyId" to cid,
                "companyName" to photo.companyName.trim().ifBlank { cname }.take(120),
                "employeeId" to photo.employeeId.trim().ifBlank { "emp" }.take(120),
                "employeeCode" to photo.employeeCode.trim().ifBlank { "STAFF" }.take(60),
                "employeeName" to photo.employeeName.trim().ifBlank { "Staff Member" }.take(120),
                "dateKey" to photo.dateKey.trim().ifBlank { "2026-01-01" }.take(20),
                "siteName" to photo.siteName.trim().take(120),
                "building" to photo.building.trim().take(120),
                "floorName" to photo.floorName.trim().take(80),
                "workArea" to photo.workArea.trim().take(120),
                "activityCategory" to photo.activityCategory.trim().ifBlank { "Floor Inspection" }.take(120),
                "notes" to photo.notes.trim().take(500),
                "cloudMediaId" to mediaId,
                "capturedAtMillis" to photo.capturedAt.coerceAtLeast(1L),
                "uploadedByUid" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            workplaceModeDao.insertDutyPhoto(photo.copy(id = safePhotoId, syncStatus = SyncState.SYNCED))
            pendingDutyPhotos.remove(photo.id)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingDutyPhotos[photo.id] = photo
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudDutyPhoto(photoId: String, companyId: String? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            val (cid, _, _) = resolveCompanyContext(companyId)
            val safeId = CloudSyncMapper.sanitizeFirestoreId(photoId, "")
            if (safeId.isBlank() || auth.currentUser?.uid.isNullOrBlank()) return@withContext Result.success(Unit)
            val docRef = db.collection("companies").document(cid).collection("duty_photos").document(safeId)
            try {
                docRef.delete().await()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.DELETE, docRef.path)
                Result.failure(e)
            }
        }

    /**
     * Uploads any attached Before/After photos to cloud `/media/{mediaId}` and publishes the
     * real-time complaint document to `/companies/{companyId}/complaints/{complaintId}`.
     */
    suspend fun publishComplaintWithMedia(
        complaint: CleaningComplaintEntity,
        companyId: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(companyId)
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            pendingComplaints[complaint.id] = complaint
            return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        }
        val safeId = CloudSyncMapper.sanitizeFirestoreId(complaint.id, "cmp-${UUID.randomUUID().toString().take(8)}")
        val docRef = db.collection("companies").document(cid).collection("complaints").document(safeId)
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, ccode, cname)?.getOrThrow()

            val beforeMediaId = complaint.beforePhotoPath?.takeIf { it.isNotBlank() }?.let { path ->
                cloudPhotoMediaService.uploadLocalPhoto(
                    companyId = cid,
                    localFilePath = path,
                    category = CloudMediaCategory.COMPLAINT_BEFORE,
                    employeeCode = complaint.reportedByCode,
                    employeeName = complaint.reportedByName,
                    floorName = complaint.floorName,
                ).getOrNull().orEmpty()
            }.orEmpty()

            val afterMediaId = complaint.afterPhotoPath?.takeIf { it.isNotBlank() }?.let { path ->
                cloudPhotoMediaService.uploadLocalPhoto(
                    companyId = cid,
                    localFilePath = path,
                    category = CloudMediaCategory.COMPLAINT_AFTER,
                    employeeCode = complaint.assignedEmployeeCode ?: complaint.reportedByCode,
                    employeeName = complaint.assignedEmployeeName ?: complaint.reportedByName,
                    floorName = complaint.floorName,
                ).getOrNull().orEmpty()
            }.orEmpty()

            val existing = runCatching { docRef.get().await() }.getOrNull()
            val finalBeforeId = beforeMediaId.ifBlank { existing?.getString("beforeCloudMediaId").orEmpty() }
            val finalAfterId = afterMediaId.ifBlank { existing?.getString("afterCloudMediaId").orEmpty() }

            val fields = linkedMapOf<String, Any>(
                "id" to safeId,
                "companyId" to cid,
                "ticketCode" to complaint.ticketCode.trim().ifBlank { "CMP-${safeId.take(6)}" }.take(40),
                "zoneId" to complaint.zoneId.trim().ifBlank { "zone-general" }.take(120),
                "qrCode" to complaint.qrCode.trim().take(60),
                "building" to complaint.building.trim().take(120),
                "floorName" to complaint.floorName.trim().ifBlank { "General Floor" }.take(80),
                "wing" to complaint.wing.trim().take(80),
                "areaName" to complaint.areaName.trim().ifBlank { "General Area" }.take(120),
                "category" to complaint.category.trim().ifBlank { "Housekeeping" }.take(120),
                "description" to complaint.description.trim().ifBlank { "Cleaning request" }.take(600),
                "priority" to when (complaint.priority.uppercase(Locale.US)) {
                    ComplaintPriority.LOW, ComplaintPriority.MEDIUM, ComplaintPriority.HIGH, ComplaintPriority.CRITICAL ->
                        complaint.priority.uppercase(Locale.US)
                    else -> ComplaintPriority.HIGH
                },
                "status" to complaint.status.trim().ifBlank { ComplaintStatus.PENDING }.take(40),
                "reportedById" to complaint.reportedById.trim().ifBlank { "emp" }.take(120),
                "reportedByCode" to complaint.reportedByCode.trim().ifBlank { "STAFF" }.take(60),
                "reportedByName" to complaint.reportedByName.trim().ifBlank { "Staff" }.take(120),
                "beforeCloudMediaId" to finalBeforeId.take(128),
                "afterCloudMediaId" to finalAfterId.take(128),
                "assignedEmployeeId" to (complaint.assignedEmployeeId ?: "").take(120),
                "assignedEmployeeCode" to (complaint.assignedEmployeeCode ?: "").take(60),
                "assignedEmployeeName" to (complaint.assignedEmployeeName ?: "").take(120),
                "completionRemarks" to complaint.completionRemarks.trim().take(500),
                "rejectionRemarks" to complaint.rejectionRemarks.trim().take(500),
                "verifiedByName" to (complaint.verifiedByName ?: "").take(120),
                "reportedAtMillis" to complaint.reportedAt.coerceAtLeast(1L),
                "dueAtMillis" to complaint.dueAt.coerceAtLeast(0L),
                "acceptedAtMillis" to (complaint.acceptedAt ?: 0L).coerceAtLeast(0L),
                "startedAtMillis" to (complaint.startedAt ?: 0L).coerceAtLeast(0L),
                "completedAtMillis" to (complaint.completedAt ?: 0L).coerceAtLeast(0L),
                "verifiedAtMillis" to (complaint.verifiedAt ?: 0L).coerceAtLeast(0L),
                "updatedByUid" to uid,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (existing == null || !existing.exists()) {
                fields["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(fields).await()
            } else {
                docRef.update(fields.filterKeys { it != "id" && it != "companyId" && it != "ticketCode" && it != "createdAt" }).await()
            }
            housekeepingDao.upsertComplaint(complaint.copy(syncStatus = SyncState.SYNCED))
            pendingComplaints.remove(complaint.id)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingComplaints[complaint.id] = complaint
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Result.failure(e)
        }
    }

    // =========================================================================
    // SYNCHRONIZED STAFF REQUESTS & EARLY LOGOUT APPROVAL WORKFLOW
    // =========================================================================

    suspend fun submitStaffRequest(
        employee: EmployeeEntity,
        requestType: String,
        title: String,
        reason: String,
        shiftId: String = "",
        floorName: String = employee.assignedFloorName,
        category: String = "",
        priority: String = FeedbackPriority.HIGH,
        explicitRequestId: String? = null,
        explicitTicketCode: String? = null,
    ): Result<SyncedStaffRequestRecord> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(employee.companyId)
        val uid = auth.currentUser?.uid
            ?: return@withContext Result.failure(IllegalStateException("Cloud sync sign-in is required to submit requests."))
        val cleanReason = reason.trim()
        if (cleanReason.length < 3) {
            return@withContext Result.failure(IllegalArgumentException("Please enter a brief reason (at least 3 characters)."))
        }
        val reqId = CloudSyncMapper.sanitizeFirestoreId(
            explicitRequestId ?: "req-${UUID.randomUUID().toString().take(12)}",
            "req-${System.currentTimeMillis()}"
        )
        val ticket = (explicitTicketCode ?: "REQ-${(1000..9999).random()}").trim().take(40)
        val now = System.currentTimeMillis()
        val normalizedPriority = when (priority.trim().uppercase(Locale.US)) {
            FeedbackPriority.LOW, FeedbackPriority.MEDIUM, FeedbackPriority.HIGH, FeedbackPriority.URGENT ->
                priority.trim().uppercase(Locale.US)
            else -> FeedbackPriority.HIGH
        }
        val initialEvent = RequestApprovalEvent(
            action = "SUBMITTED",
            actorCode = employee.employeeCode,
            actorName = employee.fullName,
            actorRole = employee.role,
            remarks = cleanReason.take(300),
            timestampMillis = now,
        )
        val docRef = db.collection("companies").document(cid).collection("requests").document(reqId)
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, ccode, cname)?.getOrThrow()
            val payload = mapOf(
                "id" to reqId,
                "companyId" to cid,
                "ticketCode" to ticket,
                "requestType" to requestType,
                "status" to StaffRequestStatus.PENDING,
                "requesterUid" to uid,
                "employeeId" to employee.id.take(120),
                "employeeCode" to employee.employeeCode.trim().take(60),
                "employeeName" to employee.fullName.trim().take(120),
                "requesterRole" to employee.role.trim().ifBlank { "EMPLOYEE" }.take(30),
                "floorName" to floorName.trim().take(80),
                "shiftId" to shiftId.trim().take(120),
                "title" to title.trim().ifBlank { StaffRequestType.displayLabel(requestType) }.take(160),
                "reason" to cleanReason.take(800),
                "category" to category.trim().take(80),
                "priority" to normalizedPriority,
                "approverRemarks" to "",
                "decidedByCode" to "",
                "decidedByName" to "",
                "decidedByRole" to "",
                "decidedAtMillis" to 0L,
                "requestedAtMillis" to now,
                "approvalHistory" to listOf(OperationsSyncMapper.approvalEventToMap(initialEvent)),
                "updatedByUid" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            val record = SyncedStaffRequestRecord(
                id = reqId,
                companyId = cid,
                ticketCode = ticket,
                requestType = requestType,
                status = StaffRequestStatus.PENDING,
                requesterUid = uid,
                employeeId = employee.id,
                employeeCode = employee.employeeCode,
                employeeName = employee.fullName,
                requesterRole = employee.role,
                floorName = floorName,
                shiftId = shiftId,
                title = title.trim().ifBlank { StaffRequestType.displayLabel(requestType) },
                reason = cleanReason,
                category = category,
                priority = normalizedPriority,
                approverRemarks = "",
                decidedByCode = "",
                decidedByName = "",
                decidedByRole = "",
                decidedAtMillis = 0L,
                requestedAtMillis = now,
                approvalHistory = listOf(initialEvent),
            )
            Result.success(record)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Authorized Supervisor / Admin decision on a Staff Request (`APPROVED`, `REJECTED`,
     * `CLARIFICATION_REQUIRED`, or `CANCELLED`). Appends an immutable audit entry to
     * `approvalHistory` and automatically unlocks active shift + syncs attendance if an
     * `EARLY_LOGOUT` request is `APPROVED`.
     */
    suspend fun decideStaffRequest(
        approver: EmployeeEntity,
        requestId: String,
        newStatus: String,
        remarks: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(approver.companyId)
        val uid = auth.currentUser?.uid
            ?: return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        val cleanStatus = when (newStatus.trim().uppercase(Locale.US)) {
            StaffRequestStatus.APPROVED,
            StaffRequestStatus.REJECTED,
            StaffRequestStatus.CLARIFICATION_REQUIRED,
            StaffRequestStatus.CANCELLED -> newStatus.trim().uppercase(Locale.US)
            else -> return@withContext Result.failure(IllegalArgumentException("Invalid approval status: $newStatus"))
        }
        val safeReqId = CloudSyncMapper.sanitizeFirestoreId(requestId, "")
        if (safeReqId.isBlank()) return@withContext Result.failure(IllegalArgumentException("Invalid request ID."))
        val docRef = db.collection("companies").document(cid).collection("requests").document(safeReqId)
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, ccode, cname)?.getOrThrow()
            val snap = docRef.get().await()
            if (!snap.exists()) return@withContext Result.failure(IllegalArgumentException("Request not found in cloud."))

            val existingRec = OperationsSyncMapper.requestFromSnapshot(snap, cid)
            val now = System.currentTimeMillis()
            val cleanRemarks = remarks.trim().take(500)
            val approverRole = if (approver.isSuperAdmin) "SUPER_ADMIN" else approver.role.ifBlank { "SUPERVISOR" }
            val nextHistory = (existingRec?.approvalHistory.orEmpty() + RequestApprovalEvent(
                action = cleanStatus,
                actorCode = approver.employeeCode,
                actorName = approver.fullName,
                actorRole = approverRole,
                remarks = cleanRemarks.ifBlank { "Marked $cleanStatus" },
                timestampMillis = now,
            )).takeLast(40).map { OperationsSyncMapper.approvalEventToMap(it) }

            docRef.update(
                mapOf(
                    "status" to cleanStatus,
                    "approverRemarks" to cleanRemarks,
                    "decidedByCode" to approver.employeeCode.trim().take(60),
                    "decidedByName" to approver.fullName.trim().take(120),
                    "decidedByRole" to approverRole.take(30),
                    "decidedAtMillis" to now,
                    "approvalHistory" to nextHistory,
                    "updatedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            // If EARLY_LOGOUT was APPROVED, immediately unlock attendance session & publish attendance sync
            if (existingRec?.requestType == StaffRequestType.EARLY_LOGOUT && cleanStatus == StaffRequestStatus.APPROVED) {
                val activeSession = officeOsDao.getActiveSession(existingRec.employeeId)
                    ?: officeOsDao.getAllAttendanceSnapshot().firstOrNull {
                        (it.id == existingRec.shiftId || it.employeeCode.equals(existingRec.employeeCode, ignoreCase = true)) &&
                            it.status != com.example.data.local.ShiftStatus.COMPLETED
                    }
                if (activeSession != null && !activeSession.emergencyUnlocked) {
                    officeOsDao.updateAttendance(
                        activeSession.copy(
                            emergencyUnlocked = true,
                            notes = listOf(
                                activeSession.notes,
                                "Early Logout APPROVED by ${approver.fullName}: ${cleanRemarks.ifBlank { existingRec.reason }}"
                            ).filter { it.isNotBlank() }.joinToString(" | ")
                        )
                    )
                    parentSyncRepo?.publishAttendanceForCompany(cid, ccode, cname, approver.employeeCode)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Allows the Staff requester to CANCEL their own request or reply with clarification
     * (resubmitting to `PENDING`). Enforced server-side by `firestore.rules` (Staff CANNOT self-approve).
     */
    suspend fun cancelOrReplyOwnRequest(
        staff: EmployeeEntity,
        requestId: String,
        newStatus: String,
        updatedReason: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val (cid, ccode, cname) = resolveCompanyContext(staff.companyId)
        val uid = auth.currentUser?.uid
            ?: return@withContext Result.failure(IllegalStateException("Cloud sign-in required."))
        val cleanStatus = when (newStatus.trim().uppercase(Locale.US)) {
            StaffRequestStatus.CANCELLED, StaffRequestStatus.PENDING -> newStatus.trim().uppercase(Locale.US)
            else -> return@withContext Result.failure(IllegalArgumentException("Staff can only cancel or reply for review."))
        }
        val safeReqId = CloudSyncMapper.sanitizeFirestoreId(requestId, "")
        val docRef = db.collection("companies").document(cid).collection("requests").document(safeReqId)
        try {
            parentSyncRepo?.ensureCompanyWorkspaceReady(cid, ccode, cname)?.getOrThrow()
            val snap = docRef.get().await()
            if (!snap.exists()) return@withContext Result.failure(IllegalArgumentException("Request not found."))
            val existingRec = OperationsSyncMapper.requestFromSnapshot(snap, cid)
            val now = System.currentTimeMillis()
            val finalReason = updatedReason.trim().ifBlank { existingRec?.reason ?: "Updated by staff" }.take(800)
            val nextHistory = (existingRec?.approvalHistory.orEmpty() + RequestApprovalEvent(
                action = if (cleanStatus == StaffRequestStatus.CANCELLED) "CANCELLED_BY_STAFF" else "CLARIFICATION_REPLIED",
                actorCode = staff.employeeCode,
                actorName = staff.fullName,
                actorRole = staff.role,
                remarks = finalReason.take(300),
                timestampMillis = now,
            )).takeLast(40).map { OperationsSyncMapper.approvalEventToMap(it) }

            docRef.update(
                mapOf(
                    "status" to cleanStatus,
                    "reason" to finalReason,
                    "approvalHistory" to nextHistory,
                    "updatedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path)
            Result.failure(e)
        }
    }

    /**
     * Flushes all queued offline operational changes (policies, org structure, rosters,
     * floor deployments, duty photos, complaints) when connectivity returns.
     */
    suspend fun flushPendingOperations(
        companyId: String,
        companyCode: String,
        companyName: String,
    ): Boolean {
        var allOk = true
        for ((topic, actor) in pendingOpTopics.entries.toList()) {
            val res = when (topic) {
                PendingOpSyncTopic.DUTY_POLICY -> publishDutyPolicy(companyId, companyCode, companyName, actor)
                PendingOpSyncTopic.ORG_STRUCTURE -> publishOrgStructure(companyId, companyCode, companyName, actor)
                PendingOpSyncTopic.WEEKLY_ROSTERS -> publishWeeklyRosters(companyId, companyCode, companyName, actor)
                PendingOpSyncTopic.FLOOR_DEPLOYMENTS -> publishFloorDeployments(companyId, companyCode, companyName, actor)
                PendingOpSyncTopic.SUPERVISOR_SHIFT_REPORTS -> publishSupervisorShiftReports(companyId, companyCode, companyName, actor)
            }
            if (res.isFailure) allOk = false
        }
        for ((_, photo) in pendingDutyPhotos.entries.toList()) {
            if (publishDutyPhotoWithMedia(photo, companyId).isFailure) allOk = false
        }
        for ((_, complaint) in pendingComplaints.entries.toList()) {
            if (publishComplaintWithMedia(complaint, companyId).isFailure) allOk = false
        }
        return allOk
    }

    suspend fun forcePullOperationalState(
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublishAdmin: Boolean,
        canPublishSupervisor: Boolean,
    ) {
        val cleanId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val companyDoc = db.collection("companies").document(cleanId)
        runCatching {
            val dp = companyDoc.collection("sync_state").document("duty_policy").get().await()
            handleDutyPolicySnapshot(dp, cleanId, companyCode, companyName, canPublishAdmin)
        }
        runCatching {
            val org = companyDoc.collection("sync_state").document("org_structure").get().await()
            handleOrgStructureSnapshot(org, cleanId, companyCode, companyName, canPublishAdmin)
        }
        runCatching {
            val wr = companyDoc.collection("sync_state").document("weekly_rosters").get().await()
            handleWeeklyRostersSnapshot(wr, cleanId, companyCode, companyName, canPublishSupervisor)
        }
        runCatching {
            val fd = companyDoc.collection("sync_state").document("floor_deployments").get().await()
            handleFloorDeploymentsSnapshot(fd, cleanId, companyCode, companyName)
        }
        runCatching {
            val sr = companyDoc.collection("sync_state").document("supervisor_shift_reports").get().await()
            handleSupervisorShiftReportsSnapshot(sr, cleanId, companyCode, companyName, canPublishSupervisor)
        }
        runCatching {
            val bc = companyDoc.collection("sync_state").document("live_broadcast").get().await()
            auth.currentUser?.uid?.let { uid -> handleLiveBroadcastSnapshot(bc, uid) }
        }
        runCatching {
            val photos = companyDoc.collection("duty_photos").orderBy("capturedAtMillis", Query.Direction.DESCENDING).limit(80).get().await()
            photos.documents.forEach { hydrateDutyPhotoDoc(it, cleanId, companyName) }
        }
        runCatching {
            val cmps = companyDoc.collection("complaints").orderBy("reportedAtMillis", Query.Direction.DESCENDING).limit(100).get().await()
            cmps.documents.forEach { hydrateComplaintDoc(it, cleanId) }
        }
        runCatching {
            val reqs = companyDoc.collection("requests").orderBy("requestedAtMillis", Query.Direction.DESCENDING).limit(150).get().await()
            val parsed = reqs.documents.mapNotNull { OperationsSyncMapper.requestFromSnapshot(it, cleanId) }
            _companyRequests.value = parsed
            mirrorRequestsIntoLocalTables(parsed, cleanId, companyName)
        }
    }

    companion object {
        private const val TAG = "CompanyOpsSync"
    }
}
