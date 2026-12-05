package com.example.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import com.example.R
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.EnterprisePortalDao
import com.example.data.local.GeofenceSiteEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.SecureVault
import com.example.data.local.ShiftContactType
import com.example.data.local.ShiftStatus
import com.example.data.local.StaffGender
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorShiftSlot
import com.example.data.local.SyncState
import com.example.data.local.WorkplaceMode
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.data.local.WorkplaceModeDao
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class SyncIndicatorState {
    SYNCED,
    SYNCING,
    PENDING,
    OFFLINE,
    FAILED,
}

enum class PendingSyncTopic {
    SUPERVISORS,
    THEME,
    GEOFENCE,
    DIRECTORY,
    ATTENDANCE,
}

data class CloudSyncStatusUiState(
    val isConnected: Boolean = false,
    val isSyncing: Boolean = false,
    val isOnline: Boolean = true,
    val indicatorState: SyncIndicatorState = SyncIndicatorState.OFFLINE,
    val pendingQueueCount: Int = 0,
    /**
     * Kept strictly internal for Super Admin verification — NEVER displayed in Staff, Supervisor,
     * Regular Admin, or Auth UI status lines.
     */
    val googleEmail: String? = null,
    val activeCompanyId: String? = null,
    val syncedSupervisorsCount: Int = 0,
    val syncedShiftMobilesCount: Int = 0,
    val syncedAttendanceCount: Int = 0,
    val lastSyncedAtMillis: Long = 0L,
    val canPublishChanges: Boolean = false,
    val statusSummary: String = "Background company synchronization standby.",
    val errorMessage: String? = null,
)

data class CloudCompanyLookupResult(
    val companyId: String,
    val companyCode: String,
    val companyName: String,
    val companyStatus: String,
)

/**
 * Pure Kotlin serialization, conflict-resolution & sync indicator state helpers.
 * Structured as top-level helpers so JVM/Robolectric tests can verify exact field parity,
 * merge rules, and email-privacy invariants without requiring a live network connection.
 */
object CloudSyncMapper {

    fun sanitizeFirestoreId(raw: String, fallback: String = "comp-carelon"): String {
        val cleaned = raw.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "")
        return cleaned.take(120).ifBlank { fallback }
    }

    fun normalizeCompanyCode(raw: String, fallback: String = "CARELONDTSS"): String {
        val cleaned = raw.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9_\\-]"), "")
        return cleaned.take(40).ifBlank { fallback }
    }

    /**
     * Derives a deterministic SHA-256 role proof scoped to [companyId], [companyCode], and [role]
     * (`ADMIN` or `SUPERVISOR`). Stored on `/companies/{companyId}` as `adminRoleProof` /
     * `supervisorRoleProof` and presented on `/companies/{companyId}/members/{uid}` when an
     * authenticated Admin or Supervisor signs in on any personal Google account.
     */
    fun deriveCompanyRoleProof(companyId: String, companyCode: String, role: String): String {
        val cleanCompany = sanitizeFirestoreId(companyId)
        val cleanCode = normalizeCompanyCode(companyCode)
        val cleanRole = role.trim().uppercase(Locale.US)
        val material = "kvworkplace-role-proof-v1|$cleanCompany|$cleanCode|$cleanRole"
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(48)
    }

    /**
     * Deterministic sync indicator state resolver used by the minimal icon badge across
     * Staff, Supervisor, and Regular Admin portals.
     */
    fun computeSyncIndicatorState(
        isOnline: Boolean,
        isConnected: Boolean,
        isSyncing: Boolean,
        pendingCount: Int,
        hasError: Boolean,
    ): SyncIndicatorState = when {
        !isOnline && pendingCount > 0 -> SyncIndicatorState.PENDING
        !isOnline -> SyncIndicatorState.OFFLINE
        isSyncing -> SyncIndicatorState.SYNCING
        hasError -> SyncIndicatorState.FAILED
        pendingCount > 0 -> SyncIndicatorState.PENDING
        isConnected -> SyncIndicatorState.SYNCED
        else -> SyncIndicatorState.OFFLINE
    }

    /**
     * Verifies that a user-facing status string does not expose any email address
     * (including the Super Admin backup email).
     */
    fun containsEmailAddress(text: String): Boolean =
        Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}").containsMatchIn(text)

    fun supervisorToCloudMap(entity: SupervisorDeploymentEntity): Map<String, Any> =
        mapOf(
            "id" to entity.id.take(120),
            "companyId" to sanitizeFirestoreId(entity.companyId),
            "fullName" to entity.fullName.trim().take(120),
            "roleTitle" to entity.roleTitle.trim().take(120),
            "department" to entity.department.trim().take(120),
            "phoneNumber" to entity.phoneNumber.trim().take(40),
            "shiftType" to entity.shiftType.trim().take(40),
            "shiftWindow" to entity.shiftWindow.trim().take(60),
            "active" to entity.isActive,
            "updatedAtMillis" to entity.updatedAt,
            "contactType" to entity.contactType.trim().take(40),
            "supervisorGender" to entity.supervisorGender.trim().take(20),
            "shiftName" to entity.shiftName.trim().take(80),
            "priorityOrder" to entity.priorityOrder.coerceIn(1, 999),
            "operationalPurpose" to entity.operationalPurpose.trim().take(160),
        )

    fun cloudMapToSupervisor(
        raw: Map<*, *>,
        fallbackCompanyId: String,
    ): SupervisorDeploymentEntity? {
        val id = (raw["id"] as? String)?.trim().orEmpty()
        val fullName = (raw["fullName"] as? String)?.trim().orEmpty()
        val phoneNumber = (raw["phoneNumber"] as? String)?.trim().orEmpty()
        if (id.isBlank() || fullName.isBlank() || phoneNumber.isBlank()) return null

        val rawContactType = (raw["contactType"] as? String)?.trim().orEmpty()
        val contactType = if (rawContactType.equals(ShiftContactType.SHIFT_MOBILE, ignoreCase = true)) {
            ShiftContactType.SHIFT_MOBILE
        } else {
            ShiftContactType.SUPERVISOR
        }
        val rawShiftType = (raw["shiftType"] as? String)?.trim().orEmpty()
        val shiftType = when (rawShiftType) {
            SupervisorShiftSlot.PRESENT_SHIFT,
            SupervisorShiftSlot.STAFF_SHIFT,
            SupervisorShiftSlot.NEXT_SHIFT -> rawShiftType
            else -> SupervisorShiftSlot.PRESENT_SHIFT
        }
        val rawGender = (raw["supervisorGender"] as? String)?.trim().orEmpty()
        val gender = if (contactType == ShiftContactType.SHIFT_MOBILE) {
            StaffGender.ALL
        } else {
            StaffGender.normalize(rawGender).let { if (it == StaffGender.ALL) StaffGender.MALE else it }
        }
        val activeFlag = (raw["active"] as? Boolean) ?: (raw["isActive"] as? Boolean) ?: true
        val updatedAtMillis = (raw["updatedAtMillis"] as? Number)?.toLong() ?: System.currentTimeMillis()
        val priorityOrder = (raw["priorityOrder"] as? Number)?.toInt()?.coerceAtLeast(1) ?: 1

        return SupervisorDeploymentEntity(
            id = id,
            companyId = (raw["companyId"] as? String)?.trim()?.ifBlank { fallbackCompanyId } ?: fallbackCompanyId,
            fullName = fullName,
            roleTitle = (raw["roleTitle"] as? String)?.trim()?.ifBlank {
                if (contactType == ShiftContactType.SHIFT_MOBILE) "Official Shift Mobile" else "On-Duty Supervisor"
            } ?: "On-Duty Supervisor",
            department = (raw["department"] as? String)?.trim()?.ifBlank { "Operations" } ?: "Operations",
            phoneNumber = phoneNumber,
            shiftType = shiftType,
            shiftWindow = (raw["shiftWindow"] as? String)?.trim()?.ifBlank { "08:00 – 16:00" } ?: "08:00 – 16:00",
            isActive = activeFlag,
            updatedAt = updatedAtMillis,
            contactType = contactType,
            supervisorGender = gender,
            shiftName = (raw["shiftName"] as? String)?.trim()?.ifBlank { "Morning Shift" } ?: "Morning Shift",
            priorityOrder = priorityOrder,
            operationalPurpose = (raw["operationalPurpose"] as? String)?.trim()?.ifBlank {
                "Primary Shift Operations"
            } ?: "Primary Shift Operations",
        )
    }

    /**
     * Reconciles the local Room supervisor_deployments table for [companyId] against the
     * authoritative cloud snapshot. Returns (entitiesToUpsert, localIdsToDelete).
     * Records belonging to other companies are untouched.
     */
    fun reconcileSupervisorsForCompany(
        existingLocal: List<SupervisorDeploymentEntity>,
        incomingRemote: List<SupervisorDeploymentEntity>,
        companyId: String,
    ): Pair<List<SupervisorDeploymentEntity>, List<String>> {
        val targetCompany = sanitizeFirestoreId(companyId)
        val remoteIds = incomingRemote.map { it.id }.toSet()
        val localForCompany = existingLocal.filter {
            it.companyId.equals(targetCompany, ignoreCase = true) || it.companyId.isBlank()
        }
        val idsToDelete = localForCompany
            .filter { it.id !in remoteIds }
            .map { it.id }
        return incomingRemote to idsToDelete
    }

    fun employeeToCloudDirectoryMap(emp: EmployeeEntity): Map<String, Any> =
        mapOf(
            "id" to emp.id.take(120),
            "employeeCode" to emp.employeeCode.trim().take(60),
            "fullName" to emp.fullName.trim().take(120),
            "department" to emp.department.trim().take(80),
            "designation" to emp.designation.trim().take(80),
            "shiftName" to emp.shiftName.trim().take(80),
            "shiftStartHour" to emp.shiftStartHour.coerceIn(0, 23),
            "shiftStartMinute" to emp.shiftStartMinute.coerceIn(0, 59),
            "shiftEndHour" to emp.shiftEndHour.coerceIn(0, 23),
            "shiftEndMinute" to emp.shiftEndMinute.coerceIn(0, 59),
            "role" to emp.role.trim().take(30),
            "active" to emp.isActive,
            "companyId" to sanitizeFirestoreId(emp.companyId),
            "companyName" to emp.companyName.trim().take(120),
            "gender" to emp.gender.trim().take(20),
            "buildingName" to emp.buildingName.trim().take(120),
            "assignedFloorName" to emp.assignedFloorName.trim().take(80),
            "assignedAreaName" to emp.assignedAreaName.trim().take(80),
            "assignedSupervisorCode" to emp.assignedSupervisorCode.trim().take(60),
            "assignedSupervisorPhone" to emp.assignedSupervisorPhone.trim().take(40),
            "contactNumber" to emp.contactNumber.trim().take(40),
            "reportingSupervisor" to emp.reportingSupervisor.trim().take(120),
            "canAccessDutyPhotos" to emp.canAccessDutyPhotos,
            "authorizedLocationsCsv" to emp.authorizedLocationsCsv.trim().take(240),
        )

    fun attendanceToCloudMap(session: AttendanceSessionEntity, fallbackCompanyId: String): Map<String, Any> {
        val map = linkedMapOf<String, Any>(
            "id" to session.id.take(120),
            "companyId" to sanitizeFirestoreId(session.companyId.ifBlank { fallbackCompanyId }, fallbackCompanyId),
            "employeeId" to session.employeeId.take(120),
            "employeeCode" to session.employeeCode.trim().take(60),
            "employeeName" to session.employeeName.trim().take(120),
            "dateKey" to session.dateKey.trim().take(20),
            "clockInAt" to session.clockInAt,
            "clockOutAt" to (session.clockOutAt ?: 0L),
            "breakMinutes" to session.breakMinutes.coerceIn(0, 1440),
            "breakStartedAt" to (session.breakStartedAt ?: 0L),
            "status" to session.status.trim().take(30),
            "withinGeofence" to session.withinGeofence,
            "siteName" to session.siteName.trim().take(120),
            "isLate" to session.isLate,
            "notes" to session.notes.trim().take(240),
            "assignedFloorName" to session.assignedFloorName.trim().take(80),
            "assignedAreaName" to session.assignedAreaName.trim().take(80),
            "configuredShiftDurationMinutes" to session.configuredShiftDurationMinutes.coerceIn(30, 1440),
            "emergencyUnlocked" to session.emergencyUnlocked,
            "updatedAtMillis" to maxOf(session.clockOutAt ?: 0L, session.breakStartedAt ?: 0L, session.clockInAt),
        )
        return map
    }

    fun cloudMapToAttendance(
        raw: Map<*, *>,
        fallbackCompanyId: String,
    ): AttendanceSessionEntity? {
        val id = (raw["id"] as? String)?.trim().orEmpty()
        val employeeId = (raw["employeeId"] as? String)?.trim().orEmpty()
        val employeeCode = (raw["employeeCode"] as? String)?.trim().orEmpty()
        val dateKey = (raw["dateKey"] as? String)?.trim().orEmpty()
        val clockInAt = (raw["clockInAt"] as? Number)?.toLong() ?: 0L
        if (id.isBlank() || employeeId.isBlank() || employeeCode.isBlank() || clockInAt <= 0L) return null

        val rawClockOut = (raw["clockOutAt"] as? Number)?.toLong() ?: 0L
        val rawBreakStart = (raw["breakStartedAt"] as? Number)?.toLong() ?: 0L
        val statusRaw = (raw["status"] as? String)?.trim().orEmpty()
        val status = when (statusRaw) {
            ShiftStatus.ACTIVE, ShiftStatus.ON_BREAK, ShiftStatus.COMPLETED -> statusRaw
            else -> if (rawClockOut > 0L) ShiftStatus.COMPLETED else ShiftStatus.ACTIVE
        }
        val durationMin = (raw["configuredShiftDurationMinutes"] as? Number)?.toInt()?.coerceIn(30, 1440) ?: 540
        val companyId = (raw["companyId"] as? String)?.trim()?.ifBlank { fallbackCompanyId } ?: fallbackCompanyId

        return AttendanceSessionEntity(
            id = id,
            companyId = sanitizeFirestoreId(companyId, fallbackCompanyId),
            employeeId = employeeId,
            employeeCode = employeeCode,
            employeeName = (raw["employeeName"] as? String)?.trim()?.ifBlank { employeeCode } ?: employeeCode,
            dateKey = dateKey.ifBlank { "2026-01-01" },
            clockInAt = clockInAt,
            clockOutAt = rawClockOut.takeIf { it > 0L },
            breakMinutes = (raw["breakMinutes"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0,
            breakStartedAt = rawBreakStart.takeIf { it > 0L },
            status = status,
            withinGeofence = (raw["withinGeofence"] as? Boolean) ?: true,
            siteName = (raw["siteName"] as? String)?.trim()?.ifBlank { "KV Workplace HQ" } ?: "KV Workplace HQ",
            isLate = (raw["isLate"] as? Boolean) ?: false,
            notes = (raw["notes"] as? String)?.trim().orEmpty(),
            assignedFloorName = (raw["assignedFloorName"] as? String)?.trim().orEmpty(),
            assignedAreaName = (raw["assignedAreaName"] as? String)?.trim().orEmpty(),
            serverClockInAt = clockInAt,
            nineHourUnlockAt = clockInAt + durationMin * 60_000L,
            emergencyUnlocked = (raw["emergencyUnlocked"] as? Boolean) ?: false,
            configuredShiftDurationMinutes = durationMin,
            syncStatus = SyncState.SYNCED,
        )
    }

    /**
     * Conflict-safe attendance merger across multiple devices logged into the same company code.
     * Deduplicates by session [id], preserves the most progressed shift lifecycle state
     * (`COMPLETED > ON_BREAK > ACTIVE`), retains the highest break minutes & latest clock-out,
     * and preserves local hardware/telemetry fields when updating an existing record.
     */
    fun mergeAttendanceRecords(
        local: List<AttendanceSessionEntity>,
        remote: List<AttendanceSessionEntity>,
        companyId: String,
    ): List<AttendanceSessionEntity> {
        val targetCompany = sanitizeFirestoreId(companyId)
        val merged = linkedMapOf<String, AttendanceSessionEntity>()

        fun statusRank(status: String): Int = when (status) {
            ShiftStatus.COMPLETED -> 3
            ShiftStatus.ON_BREAK -> 2
            else -> 1
        }

        fun pickWinner(a: AttendanceSessionEntity, b: AttendanceSessionEntity): AttendanceSessionEntity {
            val rankA = statusRank(a.status)
            val rankB = statusRank(b.status)
            val primary = when {
                rankB > rankA -> b
                rankA > rankB -> a
                (b.clockOutAt ?: 0L) > (a.clockOutAt ?: 0L) -> b
                (a.clockOutAt ?: 0L) > (b.clockOutAt ?: 0L) -> a
                b.breakMinutes > a.breakMinutes -> b
                else -> a
            }
            val secondary = if (primary === a) b else a
            return primary.copy(
                companyId = primary.companyId.ifBlank { secondary.companyId.ifBlank { targetCompany } },
                clockOutAt = primary.clockOutAt ?: secondary.clockOutAt,
                breakMinutes = maxOf(primary.breakMinutes, secondary.breakMinutes),
                emergencyUnlocked = primary.emergencyUnlocked || secondary.emergencyUnlocked,
                clockInLat = primary.clockInLat ?: secondary.clockInLat,
                clockInLng = primary.clockInLng ?: secondary.clockInLng,
                clockInDistanceMeters = primary.clockInDistanceMeters ?: secondary.clockInDistanceMeters,
                clockInElapsedRealtimeMs = if (primary.clockInElapsedRealtimeMs > 0L) primary.clockInElapsedRealtimeMs else secondary.clockInElapsedRealtimeMs,
                syncStatus = SyncState.SYNCED,
            )
        }

        local.filter { it.companyId.equals(targetCompany, ignoreCase = true) || it.companyId.isBlank() }
            .forEach { session -> merged[session.id] = session.copy(companyId = targetCompany) }

        remote.filter { it.companyId.equals(targetCompany, ignoreCase = true) || it.companyId.isBlank() }
            .forEach { remoteSession ->
                val normalized = remoteSession.copy(companyId = targetCompany)
                val existing = merged[normalized.id]
                merged[normalized.id] = if (existing == null) normalized else pickWinner(existing, normalized)
            }

        return merged.values
            .sortedByDescending { it.clockInAt }
            .take(150)
    }
}

/**
 * Real-time Multi-Phone Centralized Firebase Firestore Cloud Sync Engine.
 *
 * Uses the provisioned named database (`R.string.firestore_database_id`) and separates individual
 * Google authentication identity from centralized company database ownership (`/companies/{companyId}`).
 * Supports automatic background synchronization, real-time cross-device updates, offline queueing
 * with connectivity-driven auto-retry, conflict-safe attendance merging, and per-device sync heartbeats.
 */
class FirestoreCloudSyncRepository(
    private val db: FirebaseFirestore,
    private val officeOsDao: OfficeOsDao,
    private val workplaceModeDao: WorkplaceModeDao?,
    private val enterpriseDao: EnterprisePortalDao?,
    private val secureVault: SecureVault,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(
        context: Context,
        officeOsDao: OfficeOsDao,
        workplaceModeDao: WorkplaceModeDao?,
        enterpriseDao: EnterprisePortalDao?,
        secureVault: SecureVault,
    ) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        officeOsDao = officeOsDao,
        workplaceModeDao = workplaceModeDao,
        enterpriseDao = enterpriseDao,
        secureVault = secureVault,
    )

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeSyncJob: Job? = null
    private var flushQueueJob: Job? = null
    private var activeCompanyKey: String? = null
    private var activeUid: String? = null
    private var activeCompanyIdMemo: String? = null
    private var activeCompanyCodeMemo: String? = null
    private var activeCompanyNameMemo: String? = null
    @Volatile
    private var activePortalRole: String = "PRE_LOGIN"
    @Volatile
    private var isNetworkOnline: Boolean = true
    @Volatile
    private var canPublishSupervisor: Boolean = false
    @Volatile
    private var operationsSyncRepository: CompanyOperationsSyncRepository? = null
    private var networkCallbackRegistered: Boolean = false

    private val pendingTopics = ConcurrentHashMap<PendingSyncTopic, String>()

    private val _syncState = MutableStateFlow(CloudSyncStatusUiState())
    val syncState: StateFlow<CloudSyncStatusUiState> = _syncState.asStateFlow()

    fun attachOperationsSync(opsSync: CompanyOperationsSyncRepository) {
        operationsSyncRepository = opsSync
        opsSync.attachParentCloudSync(this)
    }

    fun resolvedCloudCompanyId(): String? = activeCompanyIdMemo
    fun resolvedCloudCompanyCode(): String? = activeCompanyCodeMemo
    fun resolvedCloudCompanyName(): String? = activeCompanyNameMemo

    /**
     * Resolves the authoritative cloud companyId for a write/read so Admin and Staff phones
     * entering the same Company Code ALWAYS read and write the exact same `/companies/{companyId}`
     * workspace even if their initial local Room company IDs differed.
     */
    fun resolveAuthoritativeCompanyId(requestedCompanyId: String, requestedCompanyCode: String? = null): String {
        val cleanRequested = CloudSyncMapper.sanitizeFirestoreId(requestedCompanyId)
        val memoId = activeCompanyIdMemo
        val memoCode = activeCompanyCodeMemo
        if (!memoId.isNullOrBlank()) {
            val cleanCode = requestedCompanyCode?.takeIf { it.isNotBlank() }?.let {
                CloudSyncMapper.normalizeCompanyCode(it)
            }
            if (cleanCode.isNullOrBlank() || memoCode.isNullOrBlank() || cleanCode.equals(memoCode, ignoreCase = true)) {
                return memoId
            }
        }
        return cleanRequested
    }

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Sign in with Google before accessing Cloud Sync.")
        }
        return uid
    }

    fun isCloudAuthenticated(): Boolean = !auth.currentUser?.uid.isNullOrBlank()

    fun currentVerifiedCloudEmail(): String? {
        val user = auth.currentUser ?: return null
        return user.email?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() && user.isEmailVerified }
    }

    fun isAuthorizedSuperAdminCloudUser(expectedEmail: String = BOOTSTRAPPED_SUPER_ADMIN_EMAIL): Boolean {
        val verified = currentVerifiedCloudEmail() ?: return false
        return verified.equals(BOOTSTRAPPED_SUPER_ADMIN_EMAIL, ignoreCase = true) ||
            verified.equals(expectedEmail.trim(), ignoreCase = true)
    }

    fun updateActivePortalRole(portalRole: String) {
        val normalized = when (portalRole.trim().uppercase(Locale.US)) {
            "STAFF", "EMPLOYEE" -> "STAFF"
            "SUPERVISOR" -> "SUPERVISOR"
            "SUPER_ADMIN" -> "SUPER_ADMIN"
            "ADMIN" -> "ADMIN"
            else -> "PRE_LOGIN"
        }
        activePortalRole = normalized
        if (isCloudAuthenticated()) {
            syncScope.launch {
                val snap = secureVault.getSnapshot()
                val cid = activeCompanyIdMemo ?: snap.verifiedCompanyId
                val code = activeCompanyCodeMemo ?: snap.verifiedCompanyCode
                val cname = activeCompanyNameMemo ?: snap.verifiedCompanyName ?: "Carelon"
                if (cid.isNullOrBlank() || code.isNullOrBlank()) return@launch
                if (normalized == "ADMIN" || normalized == "SUPER_ADMIN" || normalized == "SUPERVISOR") {
                    val wasAbleToPublish = _syncState.value.canPublishChanges
                    val upgraded = ensureCompanyWorkspaceReady(cid, code, cname).getOrDefault(wasAbleToPublish)
                    _syncState.value = _syncState.value.copy(canPublishChanges = upgraded)
                    // If Admin/Supervisor just upgraded from PRE_LOGIN/MEMBER, restart live sync with full publish permissions
                    if (upgraded && !wasAbleToPublish) {
                        startLiveCompanySync(cid, code, cname, portalRole = normalized)
                    }
                    if (upgraded && isNetworkOnline) {
                        if (pendingTopics.isNotEmpty() || (operationsSyncRepository?.pendingOperationCount() ?: 0) > 0) {
                            scheduleQueueFlushWithRetry()
                        }
                    }
                }
                publishDeviceSyncHeartbeat(
                    companyId = cid,
                    companyCode = code,
                    portalRole = normalized,
                    syncState = _syncState.value.indicatorState.name,
                    pendingCount = pendingTopics.size + (operationsSyncRepository?.pendingOperationCount() ?: 0),
                    lastError = _syncState.value.errorMessage.orEmpty()
                )
            }
        }
    }

    /**
     * Monitors real Android network availability so offline changes queue safely and flush
     * automatically as soon as connectivity returns.
     */
    fun startNetworkMonitor(context: Context) {
        if (networkCallbackRegistered) return
        runCatching {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return
            val activeCaps = cm.getNetworkCapabilities(cm.activeNetwork)
            isNetworkOnline = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            refreshIndicatorState()

            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            cm.registerNetworkCallback(
                request,
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val wasOffline = !isNetworkOnline
                        isNetworkOnline = true
                        refreshIndicatorState()
                        if (wasOffline || pendingTopics.isNotEmpty()) {
                            scheduleQueueFlushWithRetry()
                        }
                    }

                    override fun onLost(network: Network) {
                        val currentCaps = cm.getNetworkCapabilities(cm.activeNetwork)
                        isNetworkOnline = currentCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                        refreshIndicatorState()
                    }
                }
            )
            networkCallbackRegistered = true
        }.onFailure { err ->
            Log.w(TAG, "Network monitor registration skipped: ${err.message}")
        }
    }

    fun queuePendingTopic(topic: PendingSyncTopic, actorCode: String = "DEVICE") {
        pendingTopics[topic] = actorCode.trim().ifBlank { "DEVICE" }.take(60)
        refreshIndicatorState()
        if (isNetworkOnline && isCloudAuthenticated()) {
            scheduleQueueFlushWithRetry()
        }
    }

    private fun refreshIndicatorState(
        isConnected: Boolean = _syncState.value.isConnected,
        isSyncing: Boolean = _syncState.value.isSyncing,
        errorMessage: String? = _syncState.value.errorMessage,
        statusSummary: String? = null,
    ) {
        val pendingCount = pendingTopics.size + (operationsSyncRepository?.pendingOperationCount() ?: 0)
        val indicator = CloudSyncMapper.computeSyncIndicatorState(
            isOnline = isNetworkOnline,
            isConnected = isConnected,
            isSyncing = isSyncing,
            pendingCount = pendingCount,
            hasError = !errorMessage.isNullOrBlank()
        )
        _syncState.value = _syncState.value.copy(
            isConnected = isConnected,
            isSyncing = isSyncing,
            isOnline = isNetworkOnline,
            indicatorState = indicator,
            pendingQueueCount = pendingCount,
            errorMessage = errorMessage,
            statusSummary = statusSummary ?: _syncState.value.statusSummary
        )
    }

    private fun scheduleQueueFlushWithRetry() {
        if (flushQueueJob?.isActive == true) return
        flushQueueJob = syncScope.launch {
            var attempt = 0
            while ((pendingTopics.isNotEmpty() || (operationsSyncRepository?.pendingOperationCount() ?: 0) > 0) &&
                isNetworkOnline && isCloudAuthenticated() && attempt < 4
            ) {
                if (attempt > 0) {
                    delay(attempt * 3_000L)
                }
                val cid = activeCompanyIdMemo ?: secureVault.getSnapshot().verifiedCompanyId ?: break
                val ccode = activeCompanyCodeMemo ?: secureVault.getSnapshot().verifiedCompanyCode ?: "CARELONDTSS"
                val cname = activeCompanyNameMemo ?: secureVault.getSnapshot().verifiedCompanyName ?: "Carelon"
                val snapshotTopics = pendingTopics.entries.toList()
                var allSucceeded = true
                for ((topic, actor) in snapshotTopics) {
                    val res = when (topic) {
                        PendingSyncTopic.SUPERVISORS -> publishSupervisorsForCompany(cid, ccode, cname, actor)
                        PendingSyncTopic.DIRECTORY -> publishDirectoryForCompany(cid, ccode, cname, actor)
                        PendingSyncTopic.ATTENDANCE -> publishAttendanceForCompany(cid, ccode, cname, actor)
                        PendingSyncTopic.GEOFENCE -> {
                            val site = officeOsDao.getActiveGeofenceSite()
                            if (site != null) publishGeofenceForCompany(site.copy(companyId = cid), ccode, cname, actor)
                            else Result.success(Unit)
                        }
                        PendingSyncTopic.THEME -> {
                            val cfg = workplaceModeDao?.getModeConfigById(WorkplaceModeConfigEntity.companyRowId(cid))
                                ?: workplaceModeDao?.getModeConfig()
                            if (cfg != null) publishThemeForCompany(cfg.copy(companyId = cid, companyName = cname), ccode)
                            else Result.success(Unit)
                        }
                    }
                    if (res.isSuccess) {
                        pendingTopics.remove(topic)
                    } else {
                        allSucceeded = false
                    }
                }
                val opsOk = operationsSyncRepository?.flushPendingOperations(cid, ccode, cname) ?: true
                if (!opsOk) allSucceeded = false

                refreshIndicatorState(
                    isSyncing = false,
                    errorMessage = if (allSucceeded) null else _syncState.value.errorMessage
                )
                if (allSucceeded) break
                attempt++
            }
        }
    }

    /**
     * Stops all active real-time Firestore snapshot listeners immediately.
     * Must be invoked before `Firebase.auth.signOut()` so listeners do not race into PERMISSION_DENIED.
     */
    fun stopLiveSync() {
        operationsSyncRepository?.stopListeners()
        activeSyncJob?.cancel()
        activeSyncJob = null
        flushQueueJob?.cancel()
        flushQueueJob = null
        activeCompanyKey = null
        activeUid = null
        canPublishSupervisor = false
        val totalPending = pendingTopics.size + (operationsSyncRepository?.pendingOperationCount() ?: 0)
        _syncState.value = CloudSyncStatusUiState(
            isConnected = false,
            isOnline = isNetworkOnline,
            indicatorState = if (totalPending > 0) SyncIndicatorState.PENDING else SyncIndicatorState.OFFLINE,
            pendingQueueCount = totalPending,
            statusSummary = "Background synchronization paused."
        )
    }

    /**
     * Starts real-time cross-phone synchronization for the verified company workspace.
     * Immediately attaches Firestore `DocumentReference.snapshots()` listeners for:
     * 1. On-duty Supervisor Details & Shift Mobile Numbers (`sync_state/supervisors`)
     * 2. Company-isolated Duty/Festival Mode & Festival Theme (`sync_state/theme`)
     * 3. Campus Geofence (`sync_state/geofence`)
     * 4. Staff & Supervisor Operational Roster (`sync_state/directory`)
     * 5. Centralized Company Attendance Sessions (`sync_state/attendance`)
     */
    fun startLiveCompanySync(
        companyId: String,
        companyCode: String,
        companyName: String,
        portalRole: String? = null,
    ) {
        val currentUser = auth.currentUser
        val uid = currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopLiveSync()
            return
        }

        if (!portalRole.isNullOrBlank()) {
            activePortalRole = when (portalRole.trim().uppercase(Locale.US)) {
                "STAFF", "EMPLOYEE" -> "STAFF"
                "SUPERVISOR" -> "SUPERVISOR"
                "SUPER_ADMIN" -> "SUPER_ADMIN"
                "ADMIN" -> "ADMIN"
                else -> "PRE_LOGIN"
            }
        }

        val initialCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(companyCode)
        val initialName = companyName.trim().ifBlank { "Carelon" }.take(120)
        val roleTier = when (activePortalRole) {
            "ADMIN", "SUPER_ADMIN" -> "ADMIN"
            "SUPERVISOR" -> "SUPERVISOR"
            else -> "MEMBER"
        }
        val targetKey = "$uid|$initialCompanyId|$cleanCode|$roleTier"

        activeCompanyIdMemo = initialCompanyId
        activeCompanyCodeMemo = cleanCode
        activeCompanyNameMemo = initialName

        if (activeCompanyKey == targetKey && activeSyncJob?.isActive == true) {
            return
        }

        activeSyncJob?.cancel()
        activeCompanyKey = targetKey
        activeUid = uid

        _syncState.value = _syncState.value.copy(
            isConnected = true,
            isSyncing = true,
            isOnline = isNetworkOnline,
            indicatorState = if (isNetworkOnline) SyncIndicatorState.SYNCING else SyncIndicatorState.OFFLINE,
            pendingQueueCount = pendingTopics.size,
            googleEmail = currentUser.email,
            activeCompanyId = initialCompanyId,
            errorMessage = null,
            statusSummary = "Synchronizing $initialName workspace..."
        )

        activeSyncJob = syncScope.launch {
            // Resolve authoritative cloud companyId by Company Code so all devices (Admin, Supervisor,
            // Staff on different personal Google accounts) always converge onto the EXACT same
            // /companies/{companyId} workspace purely from the verified Company Code.
            val codeLookup = runCatching { lookupCompanyByCode(cleanCode).getOrNull() }.getOrNull()
            val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(
                codeLookup?.companyId?.takeIf { it.isNotBlank() } ?: initialCompanyId
            )
            val cleanName = codeLookup?.companyName?.takeIf { it.isNotBlank() } ?: initialName
            activeCompanyIdMemo = cleanCompanyId
            activeCompanyNameMemo = cleanName
            if (cleanCompanyId != initialCompanyId) {
                val nowTs = System.currentTimeMillis()
                runCatching {
                    val snap = secureVault.getSnapshot()
                    if (snap.verifiedCompanyCode.equals(cleanCode, ignoreCase = true) || snap.verifiedCompanyId == initialCompanyId) {
                        secureVault.saveVerifiedCompany(
                            companyId = cleanCompanyId,
                            companyCode = cleanCode,
                            companyName = cleanName,
                            companyLogo = snap.verifiedCompanyLogo.orEmpty(),
                            companyStatus = codeLookup?.companyStatus ?: "ACTIVE"
                        )
                    }
                    val dao = enterpriseDao ?: return@runCatching
                    val existingLocal = dao.findCompanyById(cleanCompanyId)
                        ?: dao.findCompanyByCode(cleanCode)
                    dao.upsertCompany(
                        (existingLocal ?: CompanyEntity(
                            id = cleanCompanyId,
                            name = cleanName,
                            companyCode = cleanCode,
                            createdAt = nowTs
                        )).copy(
                            id = cleanCompanyId,
                            name = cleanName,
                            companyCode = cleanCode,
                            companyStatus = codeLookup?.companyStatus ?: "ACTIVE",
                            isActive = (codeLookup?.companyStatus ?: "ACTIVE").equals("ACTIVE", ignoreCase = true),
                            updatedAt = nowTs
                        )
                    )
                }
            }

            val setupResult = ensureCompanyWorkspaceReady(
                companyId = cleanCompanyId,
                companyCode = cleanCode,
                companyName = cleanName
            )
            if (setupResult.isFailure) {
                val msg = setupResult.exceptionOrNull()?.localizedMessage ?: "Unable to connect company workspace."
                refreshIndicatorState(
                    isConnected = true,
                    isSyncing = false,
                    errorMessage = msg,
                    statusSummary = "Sync retry required for $cleanName"
                )
                return@launch
            }

            val canPublish = setupResult.getOrDefault(false)
            _syncState.value = _syncState.value.copy(
                activeCompanyId = cleanCompanyId,
                canPublishChanges = canPublish,
                isSyncing = false,
                statusSummary = buildStatusLine(
                    companyName = cleanName,
                    supervisors = _syncState.value.syncedSupervisorsCount,
                    shiftMobiles = _syncState.value.syncedShiftMobilesCount,
                    canPublish = canPublish
                )
            )
            refreshIndicatorState(isConnected = true, isSyncing = false, errorMessage = null)

            // Publish initial device telemetry heartbeat
            launch {
                publishDeviceSyncHeartbeat(
                    companyId = cleanCompanyId,
                    companyCode = cleanCode,
                    portalRole = activePortalRole,
                    syncState = _syncState.value.indicatorState.name,
                    pendingCount = pendingTopics.size,
                    lastError = ""
                )
            }

            if (pendingTopics.isNotEmpty() && isNetworkOnline) {
                scheduleQueueFlushWithRetry()
            }

            // 1. Live Listener: Supervisors & Shift Mobile Numbers
            launch {
                val path = "companies/$cleanCompanyId/sync_state/supervisors"
                val docRef = db.collection("companies")
                    .document(cleanCompanyId)
                    .collection("sync_state")
                    .document("supervisors")

                docRef.snapshots()
                    .catch { error ->
                        val firestoreError = extractFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(rootError, OperationType.GET, path)
                            refreshIndicatorState(
                                isSyncing = false,
                                errorMessage = rootError.localizedMessage ?: "Supervisor sync interrupted."
                            )
                        }
                    }
                    .collect { snapshot ->
                        handleSupervisorSnapshot(
                            snapshot = snapshot,
                            companyId = cleanCompanyId,
                            companyCode = cleanCode,
                            companyName = cleanName,
                            canPublish = canPublish
                        )
                    }
            }

            // 2. Live Listener: Company-Isolated Duty/Festival Mode & Festival Theme
            launch {
                val path = "companies/$cleanCompanyId/sync_state/theme"
                val docRef = db.collection("companies")
                    .document(cleanCompanyId)
                    .collection("sync_state")
                    .document("theme")

                docRef.snapshots()
                    .catch { error ->
                        val firestoreError = extractFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(rootError, OperationType.GET, path)
                        }
                    }
                    .collect { snapshot ->
                        handleThemeSnapshot(
                            snapshot = snapshot,
                            companyId = cleanCompanyId,
                            companyCode = cleanCode,
                            companyName = cleanName,
                            canPublish = canPublish
                        )
                    }
            }

            // 3. Live Listener: Company Campus Geofence
            launch {
                val path = "companies/$cleanCompanyId/sync_state/geofence"
                val docRef = db.collection("companies")
                    .document(cleanCompanyId)
                    .collection("sync_state")
                    .document("geofence")

                docRef.snapshots()
                    .catch { error ->
                        val firestoreError = extractFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(rootError, OperationType.GET, path)
                        }
                    }
                    .collect { snapshot ->
                        handleGeofenceSnapshot(
                            snapshot = snapshot,
                            companyId = cleanCompanyId,
                            companyCode = cleanCode,
                            companyName = cleanName,
                            canPublish = canPublish
                        )
                    }
            }

            // 4. Live Listener: Staff & Supervisor Operational Directory
            launch {
                val path = "companies/$cleanCompanyId/sync_state/directory"
                val docRef = db.collection("companies")
                    .document(cleanCompanyId)
                    .collection("sync_state")
                    .document("directory")

                docRef.snapshots()
                    .catch { error ->
                        val firestoreError = extractFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(rootError, OperationType.GET, path)
                        }
                    }
                    .collect { snapshot ->
                        handleDirectorySnapshot(
                            snapshot = snapshot,
                            companyId = cleanCompanyId,
                            companyCode = cleanCode,
                            companyName = cleanName,
                            canPublish = canPublish
                        )
                    }
            }

            // 5. Live Listener: Centralized Company Attendance & Shift Operational Updates
            launch {
                val path = "companies/$cleanCompanyId/sync_state/attendance"
                val docRef = db.collection("companies")
                    .document(cleanCompanyId)
                    .collection("sync_state")
                    .document("attendance")

                docRef.snapshots()
                    .catch { error ->
                        val firestoreError = extractFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(rootError, OperationType.GET, path)
                        }
                    }
                    .collect { snapshot ->
                        handleAttendanceSnapshot(
                            snapshot = snapshot,
                            companyId = cleanCompanyId,
                            companyCode = cleanCode,
                            companyName = cleanName
                        )
                    }
            }

            // 6–12. Live Operational Listeners (Duty Policy, Org Structure, Weekly/Daily Rosters,
            // Floor Deployments, Duty Photos + Cloud Media, Complaints + Before/After Photos,
            // and Staff Requests / Early Logout Approvals)
            operationsSyncRepository?.startOperationalListeners(
                scope = this,
                companyId = cleanCompanyId,
                companyCode = cleanCode,
                companyName = cleanName,
                canPublishAdmin = canPublish,
                canPublishSupervisor = canPublishSupervisor
            )
        }
    }

    private suspend fun handleSupervisorSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublish: Boolean,
    ) {
        if (!snapshot.exists()) {
            if (canPublish) {
                publishSupervisorsForCompany(
                    companyId = companyId,
                    companyCode = companyCode,
                    companyName = companyName,
                    actorCode = secureVault.getSnapshot().activeEmployeeCode ?: "admin"
                )
            }
            return
        }

        val rawRecords = (snapshot.get("records") as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            .orEmpty()

        val remoteEntities = rawRecords.mapNotNull { map ->
            CloudSyncMapper.cloudMapToSupervisor(map, fallbackCompanyId = companyId)
        }

        val localSnapshot = officeOsDao.getAllSupervisorsSnapshot()
        val (toUpsert, idsToDelete) = CloudSyncMapper.reconcileSupervisorsForCompany(
            existingLocal = localSnapshot,
            incomingRemote = remoteEntities,
            companyId = companyId
        )

        idsToDelete.forEach { deletedId ->
            officeOsDao.deleteSupervisorById(deletedId)
        }
        toUpsert.forEach { entity ->
            officeOsDao.upsertSupervisor(entity)
        }

        val supervisorCount = remoteEntities.count { it.contactType != ShiftContactType.SHIFT_MOBILE }
        val shiftMobileCount = remoteEntities.count { it.contactType == ShiftContactType.SHIFT_MOBILE }
        val syncedAt = snapshot.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()

        secureVault.recordSyncOutcome(
            syncedAt,
            "Synced $supervisorCount supervisor(s) & $shiftMobileCount shift mobile(s)"
        )
        _syncState.value = _syncState.value.copy(
            isConnected = true,
            isSyncing = false,
            syncedSupervisorsCount = supervisorCount,
            syncedShiftMobilesCount = shiftMobileCount,
            lastSyncedAtMillis = syncedAt,
            errorMessage = null,
            statusSummary = buildStatusLine(
                companyName = companyName,
                supervisors = supervisorCount,
                shiftMobiles = shiftMobileCount,
                canPublish = canPublish
            )
        )
        refreshIndicatorState(isConnected = true, isSyncing = false, errorMessage = null)
        publishDeviceSyncHeartbeat(
            companyId = companyId,
            companyCode = companyCode,
            portalRole = activePortalRole,
            syncState = _syncState.value.indicatorState.name,
            pendingCount = pendingTopics.size,
            lastError = ""
        )
    }

    private suspend fun handleThemeSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublish: Boolean,
    ) {
        val dao = workplaceModeDao ?: return
        val rowId = WorkplaceModeConfigEntity.companyRowId(companyId)
        if (!snapshot.exists()) {
            if (canPublish) {
                val localTheme = dao.getModeConfigById(rowId) ?: dao.getModeConfig()
                if (localTheme != null) {
                    publishThemeForCompany(
                        config = localTheme.copy(companyId = companyId, companyName = companyName),
                        companyCode = companyCode
                    )
                }
            }
            return
        }

        val activeModeRaw = snapshot.getString("activeMode") ?: WorkplaceMode.DUTY
        val activeMode = if (activeModeRaw.equals(WorkplaceMode.FESTIVAL, ignoreCase = true)) {
            WorkplaceMode.FESTIVAL
        } else {
            WorkplaceMode.DUTY
        }
        val updatedAt = snapshot.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()

        val syncedEntity = WorkplaceModeConfigEntity(
            id = rowId,
            activeMode = activeMode,
            supervisorDutyPhotoAccess = snapshot.getBoolean("supervisorDutyPhotoAccess") ?: false,
            festivalEventTitle = snapshot.getString("festivalEventTitle").orEmpty(),
            updatedByCode = snapshot.getString("updatedByCode").orEmpty().ifBlank { "admin" },
            updatedByName = snapshot.getString("updatedByName").orEmpty().ifBlank { "Administrator" },
            updatedAt = updatedAt,
            companyId = companyId,
            companyName = snapshot.getString("companyName").orEmpty().ifBlank { companyName },
            festivalThemeKey = snapshot.getString("festivalThemeKey").orEmpty().ifBlank { "DEFAULT" }
        )
        dao.upsertModeConfig(syncedEntity)
        // Mirror active verified company's Duty/Festival mode into the fallback "default" row as well
        // so pre-login AuthScreen and every Staff/Supervisor screen reflect Admin's switch instantaneously.
        val verifiedCid = secureVault.getSnapshot().verifiedCompanyId
        if (verifiedCid.isNullOrBlank() || verifiedCid.equals(companyId, ignoreCase = true)) {
            dao.upsertModeConfig(syncedEntity.copy(id = "default"))
        }
    }

    private suspend fun handleGeofenceSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublish: Boolean,
    ) {
        if (!snapshot.exists()) {
            if (canPublish) {
                val localSite = officeOsDao.getActiveGeofenceSite()
                if (localSite != null) {
                    publishGeofenceForCompany(
                        site = localSite.copy(companyId = companyId),
                        companyCode = companyCode,
                        companyName = companyName,
                        actorCode = secureVault.getSnapshot().activeEmployeeCode ?: "admin"
                    )
                }
            }
            return
        }

        val siteId = snapshot.getString("siteId")?.ifBlank { "site-$companyId" } ?: "site-$companyId"
        val name = snapshot.getString("name")?.ifBlank { "$companyName Campus" } ?: "$companyName Campus"
        val address = snapshot.getString("address").orEmpty()
        val latitude = snapshot.getDouble("latitude") ?: return
        val longitude = snapshot.getDouble("longitude") ?: return
        val radiusMeters = snapshot.getDouble("radiusMeters") ?: 250.0
        val maxAccuracy = (snapshot.getDouble("maxAccuracyMeters") ?: 85.0).toFloat()
        val updatedAt = snapshot.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()

        officeOsDao.upsertGeofenceSite(
            GeofenceSiteEntity(
                id = siteId,
                name = name,
                address = address,
                latitude = latitude,
                longitude = longitude,
                radiusMeters = radiusMeters,
                isActive = snapshot.getBoolean("active") ?: true,
                updatedAt = updatedAt,
                companyId = companyId,
                maxAccuracyMeters = maxAccuracy,
                blockMockLocations = snapshot.getBoolean("blockMockLocations") ?: true,
                enforceOnShiftLogin = snapshot.getBoolean("enforceOnShiftLogin") ?: true
            )
        )
    }

    private suspend fun handleDirectorySnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublish: Boolean,
    ) {
        if (!snapshot.exists()) {
            if (canPublish) {
                publishDirectoryForCompany(
                    companyId = companyId,
                    companyCode = companyCode,
                    companyName = companyName,
                    actorCode = secureVault.getSnapshot().activeEmployeeCode ?: "admin"
                )
            }
            return
        }

        val rawRecords = (snapshot.get("records") as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            .orEmpty()
        if (rawRecords.isEmpty()) return

        val existingAll = officeOsDao.getAllEmployeesSnapshot()
        val byCode = existingAll.associateBy { it.employeeCode.uppercase(Locale.US) }

        rawRecords.forEach { raw ->
            val code = (raw["employeeCode"] as? String)?.trim().orEmpty()
            val fullName = (raw["fullName"] as? String)?.trim().orEmpty()
            if (code.isBlank() || fullName.isBlank()) return@forEach

            val existing = byCode[code.uppercase(Locale.US)]
            val role = (raw["role"] as? String)?.trim().orEmpty().ifBlank { "EMPLOYEE" }
            val active = (raw["active"] as? Boolean) ?: true
            val startH = (raw["shiftStartHour"] as? Number)?.toInt()?.coerceIn(0, 23) ?: 8
            val startM = (raw["shiftStartMinute"] as? Number)?.toInt()?.coerceIn(0, 59) ?: 0
            val endH = (raw["shiftEndHour"] as? Number)?.toInt()?.coerceIn(0, 23) ?: 17
            val endM = (raw["shiftEndMinute"] as? Number)?.toInt()?.coerceIn(0, 59) ?: 0

            val canViewPhotos = (raw["canAccessDutyPhotos"] as? Boolean) ?: (raw["canViewDutyPhotos"] as? Boolean)
            val authLocations = (raw["authorizedLocationsCsv"] as? String)?.trim()
                ?: (raw["authorizedBuildings"] as? String)?.trim()

            if (existing != null) {
                officeOsDao.upsertEmployee(
                    existing.copy(
                        fullName = fullName,
                        department = (raw["department"] as? String)?.trim()?.ifBlank { existing.department } ?: existing.department,
                        designation = (raw["designation"] as? String)?.trim()?.ifBlank { existing.designation } ?: existing.designation,
                        shiftName = (raw["shiftName"] as? String)?.trim()?.ifBlank { existing.shiftName } ?: existing.shiftName,
                        shiftStartHour = startH,
                        shiftStartMinute = startM,
                        shiftEndHour = endH,
                        shiftEndMinute = endM,
                        role = if (existing.isSuperAdmin) existing.role else role,
                        isActive = active,
                        companyId = companyId,
                        companyName = (raw["companyName"] as? String)?.trim()?.ifBlank { existing.companyName } ?: existing.companyName,
                        gender = (raw["gender"] as? String)?.trim()?.ifBlank { existing.gender } ?: existing.gender,
                        buildingName = (raw["buildingName"] as? String)?.trim()?.ifBlank { existing.buildingName } ?: existing.buildingName,
                        assignedFloorName = (raw["assignedFloorName"] as? String)?.trim()?.ifBlank { existing.assignedFloorName } ?: existing.assignedFloorName,
                        assignedAreaName = (raw["assignedAreaName"] as? String)?.trim()?.ifBlank { existing.assignedAreaName } ?: existing.assignedAreaName,
                        assignedSupervisorCode = (raw["assignedSupervisorCode"] as? String)?.trim() ?: existing.assignedSupervisorCode,
                        assignedSupervisorPhone = (raw["assignedSupervisorPhone"] as? String)?.trim() ?: existing.assignedSupervisorPhone,
                        contactNumber = (raw["contactNumber"] as? String)?.trim()?.ifBlank { existing.contactNumber } ?: existing.contactNumber,
                        reportingSupervisor = (raw["reportingSupervisor"] as? String)?.trim() ?: existing.reportingSupervisor,
                        canAccessDutyPhotos = canViewPhotos ?: existing.canAccessDutyPhotos,
                        authorizedLocationsCsv = authLocations ?: existing.authorizedLocationsCsv,
                    )
                )
            } else {
                val newId = (raw["id"] as? String)?.trim()?.ifBlank { "emp-${code.lowercase(Locale.US)}" }
                    ?: "emp-${code.lowercase(Locale.US)}"
                officeOsDao.upsertEmployee(
                    EmployeeEntity(
                        id = newId,
                        employeeCode = code.uppercase(Locale.US),
                        fullName = fullName,
                        department = (raw["department"] as? String)?.trim()?.ifBlank { "Operations" } ?: "Operations",
                        designation = (raw["designation"] as? String)?.trim()?.ifBlank { "Staff Member" } ?: "Staff Member",
                        shiftName = (raw["shiftName"] as? String)?.trim()?.ifBlank { "Morning Shift" } ?: "Morning Shift",
                        shiftStartHour = startH,
                        shiftStartMinute = startM,
                        shiftEndHour = endH,
                        shiftEndMinute = endM,
                        passwordHash = secureVault.hashPassword(DEFAULT_SYNCED_STAFF_PASSWORD),
                        role = role,
                        isActive = active,
                        companyId = companyId,
                        companyName = (raw["companyName"] as? String)?.trim()?.ifBlank { companyName } ?: companyName,
                        gender = (raw["gender"] as? String)?.trim()?.ifBlank { StaffGender.MALE } ?: StaffGender.MALE,
                        buildingName = (raw["buildingName"] as? String)?.trim()?.ifBlank { "Tower A (HQ)" } ?: "Tower A (HQ)",
                        assignedFloorName = (raw["assignedFloorName"] as? String)?.trim()?.ifBlank { "1st Floor" } ?: "1st Floor",
                        assignedAreaName = (raw["assignedAreaName"] as? String)?.trim()?.ifBlank { "Main Wing" } ?: "Main Wing",
                        assignedSupervisorCode = (raw["assignedSupervisorCode"] as? String)?.trim().orEmpty(),
                        assignedSupervisorPhone = (raw["assignedSupervisorPhone"] as? String)?.trim().orEmpty(),
                        contactNumber = (raw["contactNumber"] as? String)?.trim().orEmpty(),
                        reportingSupervisor = (raw["reportingSupervisor"] as? String)?.trim().orEmpty(),
                        canAccessDutyPhotos = canViewPhotos ?: false,
                        authorizedLocationsCsv = authLocations.orEmpty(),
                        mustChangePassword = true,
                        initialPasswordActive = true
                    )
                )
            }
        }
    }

    private suspend fun handleAttendanceSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
    ) {
        if (!snapshot.exists()) {
            val localForCompany = officeOsDao.getAllAttendanceSnapshot()
                .filter { it.companyId.equals(companyId, ignoreCase = true) || it.companyId.isBlank() }
            if (localForCompany.isNotEmpty()) {
                publishAttendanceForCompany(
                    companyId = companyId,
                    companyCode = companyCode,
                    companyName = companyName,
                    actorCode = secureVault.getSnapshot().activeEmployeeCode ?: "STAFF"
                )
            }
            return
        }

        val rawRecords = (snapshot.get("records") as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            .orEmpty()

        val remoteSessions = rawRecords.mapNotNull { map ->
            CloudSyncMapper.cloudMapToAttendance(map, fallbackCompanyId = companyId)
        }
        val localSessions = officeOsDao.getAllAttendanceSnapshot()
        val merged = CloudSyncMapper.mergeAttendanceRecords(
            local = localSessions,
            remote = remoteSessions,
            companyId = companyId
        )

        merged.forEach { session ->
            officeOsDao.upsertAttendance(session)
        }

        val syncedAt = snapshot.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()
        _syncState.value = _syncState.value.copy(
            syncedAttendanceCount = merged.size,
            lastSyncedAtMillis = maxOf(_syncState.value.lastSyncedAtMillis, syncedAt)
        )
    }

    /**
     * Ensures `/companies/{companyId}`, `/company_codes/{codeKey}`, `/companies/{companyId}/members/{uid}`,
     * and `/users/{uid}` exist and are properly bound. Returns `true` if this Google account has
     * Admin publish permissions on the company workspace, `false` if Member (live read + attendance sync).
     */
    suspend fun ensureCompanyWorkspaceReady(
        companyId: String,
        companyCode: String,
        companyName: String,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(companyCode)
        val cleanName = companyName.trim().ifBlank { "Carelon" }.take(120)
        var currentPath = "companies/$cleanCompanyId"

        try {
            val uid = requireUserId()
            val user = auth.currentUser
            val isBootstrappedAdmin = user?.email.equals(BOOTSTRAPPED_SUPER_ADMIN_EMAIL, ignoreCase = true) &&
                user?.isEmailVerified == true

            val companyRef = db.collection("companies").document(cleanCompanyId)
            val codeRef = db.collection("company_codes").document(cleanCode)
            val memberRef = companyRef.collection("members").document(uid)
            val userProfileRef = db.collection("users").document(uid)

            // 1. Ensure user sync profile exists / updated (never exposes Super Admin email)
            currentPath = userProfileRef.path
            val existingUserProfile = userProfileRef.get().await()
            val displayName = (user?.displayName?.takeIf { it.isNotBlank() } ?: "KV Workplace Member").take(120)
            if (!existingUserProfile.exists()) {
                userProfileRef.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to displayName,
                        "activeCompanyId" to cleanCompanyId,
                        "activeCompanyCode" to cleanCode,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                userProfileRef.update(
                    mapOf(
                        "displayName" to displayName,
                        "activeCompanyId" to cleanCompanyId,
                        "activeCompanyCode" to cleanCode,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }

            // 2. Ensure company workspace exists using /company_codes/{code} first (readable by ANY
            // signed-in account, so a non-Super-Admin Company Admin on a brand-new company accurately
            // detects non-existence instead of mistaking PERMISSION_DENIED for an existing doc).
            val adminRoleProof = CloudSyncMapper.deriveCompanyRoleProof(cleanCompanyId, cleanCode, "ADMIN")
            val supervisorRoleProof = CloudSyncMapper.deriveCompanyRoleProof(cleanCompanyId, cleanCode, "SUPERVISOR")

            var isOwner = false
            var companyExistsInCloud = false
            var needsRoleProofBackfill = false

            currentPath = codeRef.path
            val codeExistsSnap = runCatching { codeRef.get().await() }.getOrNull()
            val knownFromCodeRegistry = codeExistsSnap != null && codeExistsSnap.exists()

            currentPath = companyRef.path
            try {
                val companySnap = companyRef.get().await()
                if (companySnap.exists()) {
                    companyExistsInCloud = true
                    isOwner = companySnap.getString("ownerUid") == uid
                    val hasAdminProof = !companySnap.getString("adminRoleProof").isNullOrBlank()
                    val hasSupProof = !companySnap.getString("supervisorRoleProof").isNullOrBlank()
                    needsRoleProofBackfill = (!hasAdminProof || !hasSupProof) && (isOwner || isBootstrappedAdmin)
                }
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    // Only assume company exists in cloud if /company_codes/{code} confirms it OR
                    // attempt create below (if it already exists without a code doc, set() will
                    // fail with PERMISSION_DENIED and we cleanly fall through to member enrollment).
                    companyExistsInCloud = knownFromCodeRegistry
                    isOwner = false
                } else {
                    throw e
                }
            }

            val roleSecretsRef = companyRef.collection("role_secrets").document("proofs")
            if (!companyExistsInCloud) {
                try {
                    companyRef.set(
                        mapOf(
                            "companyCode" to cleanCode,
                            "companyName" to cleanName,
                            "companyStatus" to "ACTIVE",
                            "ownerUid" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                    isOwner = true
                    companyExistsInCloud = true
                    runCatching {
                        roleSecretsRef.set(
                            mapOf(
                                "adminRoleProof" to adminRoleProof,
                                "supervisorRoleProof" to supervisorRoleProof,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            )
                        ).await()
                    }
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        // Another user already owns /companies/{cleanCompanyId}; proceed to member join
                        companyExistsInCloud = true
                        isOwner = false
                    } else {
                        throw e
                    }
                }
            } else if (isOwner || isBootstrappedAdmin) {
                // Ensure private role_secrets/proofs exists without exposing proofs on /companies/{companyId}
                runCatching {
                    val secretSnap = roleSecretsRef.get().await()
                    if (!secretSnap.exists()) {
                        roleSecretsRef.set(
                            mapOf(
                                "adminRoleProof" to adminRoleProof,
                                "supervisorRoleProof" to supervisorRoleProof,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            )
                        ).await()
                    }
                }
            }

            if (!knownFromCodeRegistry && (isOwner || isBootstrappedAdmin)) {
                currentPath = codeRef.path
                runCatching {
                    codeRef.set(
                        mapOf(
                            "companyId" to cleanCompanyId,
                            "companyName" to cleanName,
                            "companyStatus" to "ACTIVE",
                            "ownerUid" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                }
            }

            // 3. Ensure member registration exists & matches authenticated portal role via server-verified proof
            val desiredRole = when {
                isOwner || isBootstrappedAdmin || activePortalRole == "ADMIN" || activePortalRole == "SUPER_ADMIN" -> "ADMIN"
                activePortalRole == "SUPERVISOR" -> "SUPERVISOR"
                else -> "MEMBER"
            }
            val desiredProof = when (desiredRole) {
                "ADMIN" -> adminRoleProof
                "SUPERVISOR" -> supervisorRoleProof
                else -> ""
            }

            currentPath = memberRef.path
            val memberSnap = memberRef.get().await()
            val memberRole = if (!memberSnap.exists()) {
                val createPayload = linkedMapOf<String, Any>(
                    "userId" to uid,
                    "companyId" to cleanCompanyId,
                    "companyCode" to cleanCode,
                    "syncRole" to desiredRole,
                    "roleProof" to desiredProof,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                try {
                    memberRef.set(createPayload).await()
                    desiredRole
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED && desiredRole != "MEMBER") {
                        // Graceful fallback to MEMBER if parent company doc predates roleProof backfill
                        createPayload["syncRole"] = "MEMBER"
                        createPayload["roleProof"] = ""
                        memberRef.set(createPayload).await()
                        "MEMBER"
                    } else {
                        throw e
                    }
                }
            } else {
                val existingRole = memberSnap.getString("syncRole") ?: "MEMBER"
                val shouldUpgrade = (desiredRole == "ADMIN" && existingRole != "ADMIN") ||
                    (desiredRole == "SUPERVISOR" && existingRole == "MEMBER")
                if (shouldUpgrade) {
                    runCatching {
                        memberRef.update(
                            mapOf(
                                "syncRole" to desiredRole,
                                "roleProof" to desiredProof,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            )
                        ).await()
                        desiredRole
                    }.getOrDefault(existingRole)
                } else {
                    existingRole
                }
            }

            val canPublish = isBootstrappedAdmin || isOwner || memberRole == "ADMIN"
            canPublishSupervisor = canPublish || memberRole == "SUPERVISOR"
            Result.success(canPublish)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    /**
     * Publishes per-device sync heartbeat into `/companies/{companyId}/device_sync/{deviceId}`
     * so the Super Admin Portal can monitor device-wise synchronization status in real time.
     */
    suspend fun publishDeviceSyncHeartbeat(
        companyId: String,
        companyCode: String,
        portalRole: String,
        syncState: String,
        pendingCount: Int,
        lastError: String = "",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanCompanyId = resolveAuthoritativeCompanyId(companyId, companyCode)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(companyCode)
        val baseDeviceId = CloudSyncMapper.sanitizeFirestoreId(secureVault.getOrCreateDeviceFingerprint(), "dev-unknown")
        var docPath = "companies/$cleanCompanyId/device_sync/$baseDeviceId"
        try {
            val uid = requireUserId()
            val deviceId = CloudSyncMapper.sanitizeFirestoreId("${baseDeviceId}_${uid.take(12)}", baseDeviceId)
            docPath = "companies/$cleanCompanyId/device_sync/$deviceId"
            val cleanRole = when (portalRole.trim().uppercase(Locale.US)) {
                "STAFF", "SUPERVISOR", "ADMIN", "SUPER_ADMIN", "PRE_LOGIN" -> portalRole.trim().uppercase(Locale.US)
                else -> "PRE_LOGIN"
            }
            val cleanSyncState = when (syncState.trim().uppercase(Locale.US)) {
                "SYNCED", "SYNCING", "PENDING", "OFFLINE", "FAILED" -> syncState.trim().uppercase(Locale.US)
                else -> "SYNCED"
            }
            val model = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim().ifBlank { "Android Device" }.take(120)
            val cleanError = lastError.trim().take(240)
            val clampedPending = pendingCount.coerceIn(0, 10000)
            val syncedAtMillis = _syncState.value.lastSyncedAtMillis.coerceAtLeast(0L)

            val docRef = db.collection("companies")
                .document(cleanCompanyId)
                .collection("device_sync")
                .document(deviceId)

            val existing = runCatching { docRef.get().await() }.getOrNull()
            if (existing == null || !existing.exists()) {
                docRef.set(
                    mapOf(
                        "deviceId" to deviceId,
                        "userId" to uid,
                        "companyId" to cleanCompanyId,
                        "companyCode" to cleanCode,
                        "portalRole" to cleanRole,
                        "deviceModel" to model,
                        "syncState" to cleanSyncState,
                        "pendingCount" to clampedPending,
                        "lastSyncedAtMillis" to syncedAtMillis,
                        "lastError" to cleanError,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "companyCode" to cleanCode,
                        "portalRole" to cleanRole,
                        "deviceModel" to model,
                        "syncState" to cleanSyncState,
                        "pendingCount" to clampedPending,
                        "lastSyncedAtMillis" to syncedAtMillis,
                        "lastError" to cleanError,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Grants or revokes Company Admin sync role (`ADMIN` vs `MEMBER`) for a user UID
     * under `/companies/{companyId}/members/{memberUid}`. Restricted server-side to
     * authorized Super Admin or Company Owner.
     */
    suspend fun setCompanyMemberSyncRole(
        companyId: String,
        memberUid: String,
        companyCode: String,
        syncRole: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val cleanMemberUid = CloudSyncMapper.sanitizeFirestoreId(memberUid, fallback = "")
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(companyCode)
        val cleanRole = if (syncRole.equals("ADMIN", ignoreCase = true)) "ADMIN" else "MEMBER"
        if (cleanMemberUid.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Valid member UID is required."))
        }
        val docPath = "companies/$cleanCompanyId/members/$cleanMemberUid"
        try {
            requireUserId()
            val memberRef = db.collection("companies")
                .document(cleanCompanyId)
                .collection("members")
                .document(cleanMemberUid)
            val existing = memberRef.get().await()
            if (!existing.exists()) {
                memberRef.set(
                    mapOf(
                        "userId" to cleanMemberUid,
                        "companyId" to cleanCompanyId,
                        "companyCode" to cleanCode,
                        "syncRole" to cleanRole,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                memberRef.update(
                    mapOf(
                        "syncRole" to cleanRole,
                        "companyCode" to cleanCode,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Publishes all local Room Supervisor Details & Shift Mobile Numbers for [companyId]
     * to `/companies/{companyId}/sync_state/supervisors`.
     */
    suspend fun publishSupervisorsForCompany(
        companyId: String,
        companyCode: String,
        companyName: String,
        actorCode: String,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val cleanCompanyId = resolveAuthoritativeCompanyId(companyId, companyCode)
        val docPath = "companies/$cleanCompanyId/sync_state/supervisors"
        if (!isNetworkOnline) {
            queuePendingTopic(PendingSyncTopic.SUPERVISORS, actorCode)
            return@withContext Result.failure(IllegalStateException("Offline: queued supervisor sync."))
        }
        try {
            val uid = requireUserId()
            ensureCompanyWorkspaceReady(cleanCompanyId, companyCode, companyName).getOrThrow()

            val allLocal = officeOsDao.getAllSupervisorsSnapshot()
            val companyRecords = allLocal
                .filter {
                    it.companyId.equals(cleanCompanyId, ignoreCase = true) ||
                        it.companyId.equals(companyId, ignoreCase = true) ||
                        it.companyId.isBlank()
                }
                .take(100)
                .map { CloudSyncMapper.supervisorToCloudMap(it.copy(companyId = cleanCompanyId)) }

            val docRef = db.collection("companies")
                .document(cleanCompanyId)
                .collection("sync_state")
                .document("supervisors")

            val existing = docRef.get().await()
            val cleanActor = actorCode.trim().ifBlank { "admin" }.take(60)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cleanCompanyId,
                        "records" to companyRecords,
                        "revision" to 1L,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRevision = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "records" to companyRecords,
                        "revision" to nextRevision,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingTopics.remove(PendingSyncTopic.SUPERVISORS)
            refreshIndicatorState(isSyncing = false, errorMessage = null)
            operationsSyncRepository?.publishLiveAdminUpdate(
                companyId = cleanCompanyId,
                companyCode = companyCode,
                companyName = companyName,
                module = "SUPERVISORS",
                title = "Supervisors & Shift Contacts Updated",
                message = "Admin updated on-duty supervisors and shift mobile contacts (${companyRecords.size} active).",
                actorCode = cleanActor,
                actorName = cleanActor,
                actorRole = activePortalRole
            )
            Result.success(companyRecords.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingTopics[PendingSyncTopic.SUPERVISORS] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docPath)
            refreshIndicatorState(isSyncing = false, errorMessage = e.localizedMessage)
            Result.failure(e)
        }
    }

    /**
     * Publishes company-isolated Workplace Mode & Festival Theme to `/companies/{companyId}/sync_state/theme`.
     */
    suspend fun publishThemeForCompany(
        config: WorkplaceModeConfigEntity,
        companyCode: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanCompanyId = resolveAuthoritativeCompanyId(config.companyId, companyCode)
        val docPath = "companies/$cleanCompanyId/sync_state/theme"
        if (!isNetworkOnline) {
            queuePendingTopic(PendingSyncTopic.THEME, config.updatedByCode)
            return@withContext Result.failure(IllegalStateException("Offline: queued theme sync."))
        }
        try {
            val uid = requireUserId()
            val cleanName = config.companyName.trim().ifBlank { cleanCompanyId }.take(120)
            ensureCompanyWorkspaceReady(cleanCompanyId, companyCode, cleanName).getOrThrow()

            val docRef = db.collection("companies")
                .document(cleanCompanyId)
                .collection("sync_state")
                .document("theme")

            val normalizedMode = if (config.activeMode.equals(WorkplaceMode.FESTIVAL, ignoreCase = true)) {
                WorkplaceMode.FESTIVAL
            } else {
                WorkplaceMode.DUTY
            }
            val cleanThemeKey = config.festivalThemeKey.trim().ifBlank { "DEFAULT" }.take(60)
            val cleanTitle = config.festivalEventTitle.trim().take(120)
            val cleanActorCode = config.updatedByCode.trim().ifBlank { "admin" }.take(60)
            val cleanActorName = config.updatedByName.trim().ifBlank { "Administrator" }.take(120)

            val existing = docRef.get().await()
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cleanCompanyId,
                        "companyName" to cleanName,
                        "activeMode" to normalizedMode,
                        "supervisorDutyPhotoAccess" to config.supervisorDutyPhotoAccess,
                        "festivalEventTitle" to cleanTitle,
                        "festivalThemeKey" to cleanThemeKey,
                        "updatedByCode" to cleanActorCode,
                        "updatedByName" to cleanActorName,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "companyName" to cleanName,
                        "activeMode" to normalizedMode,
                        "supervisorDutyPhotoAccess" to config.supervisorDutyPhotoAccess,
                        "festivalEventTitle" to cleanTitle,
                        "festivalThemeKey" to cleanThemeKey,
                        "updatedByCode" to cleanActorCode,
                        "updatedByName" to cleanActorName,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingTopics.remove(PendingSyncTopic.THEME)
            refreshIndicatorState(isSyncing = false, errorMessage = null)
            val modeText = if (normalizedMode == WorkplaceMode.FESTIVAL) {
                "Festival Mode${if (cleanTitle.isNotBlank()) " ($cleanTitle)" else ""}"
            } else {
                "Duty Mode"
            }
            operationsSyncRepository?.publishLiveAdminUpdate(
                companyId = cleanCompanyId,
                companyCode = companyCode,
                companyName = cleanName,
                module = "WORKPLACE_MODE",
                title = "Workplace Mode Changed to $modeText",
                message = "$cleanActorName switched $cleanName to $modeText.",
                actorCode = cleanActorCode,
                actorName = cleanActorName,
                actorRole = activePortalRole
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingTopics[PendingSyncTopic.THEME] = config.updatedByCode
            handleFirestoreError(e, OperationType.WRITE, docPath)
            refreshIndicatorState(isSyncing = false, errorMessage = e.localizedMessage)
            Result.failure(e)
        }
    }

    /**
     * Publishes company Campus Geofence configuration to `/companies/{companyId}/sync_state/geofence`.
     */
    suspend fun publishGeofenceForCompany(
        site: GeofenceSiteEntity,
        companyCode: String,
        companyName: String,
        actorCode: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanCompanyId = resolveAuthoritativeCompanyId(site.companyId, companyCode)
        val docPath = "companies/$cleanCompanyId/sync_state/geofence"
        if (!isNetworkOnline) {
            queuePendingTopic(PendingSyncTopic.GEOFENCE, actorCode)
            return@withContext Result.failure(IllegalStateException("Offline: queued geofence sync."))
        }
        try {
            val uid = requireUserId()
            ensureCompanyWorkspaceReady(cleanCompanyId, companyCode, companyName).getOrThrow()

            val docRef = db.collection("companies")
                .document(cleanCompanyId)
                .collection("sync_state")
                .document("geofence")

            val cleanSiteId = CloudSyncMapper.sanitizeFirestoreId(site.id, "site-$cleanCompanyId")
            val cleanName = site.name.trim().ifBlank { "Authorized Campus" }.take(120)
            val cleanAddress = site.address.trim().take(240)
            val clampedLat = site.latitude.coerceIn(-90.0, 90.0)
            val clampedLng = site.longitude.coerceIn(-180.0, 180.0)
            val clampedRadius = site.radiusMeters.coerceIn(20.0, 25000.0)
            val clampedAcc = site.maxAccuracyMeters.toDouble().coerceIn(10.0, 500.0)
            val cleanActor = actorCode.trim().ifBlank { "admin" }.take(60)

            val existing = docRef.get().await()
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cleanCompanyId,
                        "siteId" to cleanSiteId,
                        "name" to cleanName,
                        "address" to cleanAddress,
                        "latitude" to clampedLat,
                        "longitude" to clampedLng,
                        "radiusMeters" to clampedRadius,
                        "active" to site.isActive,
                        "maxAccuracyMeters" to clampedAcc,
                        "blockMockLocations" to site.blockMockLocations,
                        "enforceOnShiftLogin" to site.enforceOnShiftLogin,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "siteId" to cleanSiteId,
                        "name" to cleanName,
                        "address" to cleanAddress,
                        "latitude" to clampedLat,
                        "longitude" to clampedLng,
                        "radiusMeters" to clampedRadius,
                        "active" to site.isActive,
                        "maxAccuracyMeters" to clampedAcc,
                        "blockMockLocations" to site.blockMockLocations,
                        "enforceOnShiftLogin" to site.enforceOnShiftLogin,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingTopics.remove(PendingSyncTopic.GEOFENCE)
            refreshIndicatorState(isSyncing = false, errorMessage = null)
            operationsSyncRepository?.publishLiveAdminUpdate(
                companyId = cleanCompanyId,
                companyCode = companyCode,
                companyName = companyName,
                module = "GEOFENCE",
                title = "Campus Geofence Updated",
                message = "Admin updated campus boundary '$cleanName' (${clampedRadius.toInt()}m radius).",
                actorCode = cleanActor,
                actorName = cleanActor,
                actorRole = activePortalRole
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingTopics[PendingSyncTopic.GEOFENCE] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docPath)
            refreshIndicatorState(isSyncing = false, errorMessage = e.localizedMessage)
            Result.failure(e)
        }
    }

    /**
     * Publishes non-secret Staff & Supervisor operational directory records for [companyId].
     */
    suspend fun publishDirectoryForCompany(
        companyId: String,
        companyCode: String,
        companyName: String,
        actorCode: String,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val cleanCompanyId = resolveAuthoritativeCompanyId(companyId, companyCode)
        val docPath = "companies/$cleanCompanyId/sync_state/directory"
        if (!isNetworkOnline) {
            queuePendingTopic(PendingSyncTopic.DIRECTORY, actorCode)
            return@withContext Result.failure(IllegalStateException("Offline: queued directory sync."))
        }
        try {
            val uid = requireUserId()
            ensureCompanyWorkspaceReady(cleanCompanyId, companyCode, companyName).getOrThrow()

            val companyStaff = officeOsDao.getAllEmployeesSnapshot()
                .filter {
                    (it.companyId.equals(cleanCompanyId, ignoreCase = true) ||
                        it.companyId.equals(companyId, ignoreCase = true) ||
                        it.companyName.equals(companyName, ignoreCase = true)) &&
                        !it.isSuperAdmin
                }
                .take(250)
                .map { CloudSyncMapper.employeeToCloudDirectoryMap(it.copy(companyId = cleanCompanyId)) }

            val docRef = db.collection("companies")
                .document(cleanCompanyId)
                .collection("sync_state")
                .document("directory")

            val existing = docRef.get().await()
            val cleanActor = actorCode.trim().ifBlank { "admin" }.take(60)
            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cleanCompanyId,
                        "records" to companyStaff,
                        "revision" to 1L,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRevision = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "records" to companyStaff,
                        "revision" to nextRevision,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            pendingTopics.remove(PendingSyncTopic.DIRECTORY)
            refreshIndicatorState(isSyncing = false, errorMessage = null)
            operationsSyncRepository?.publishLiveAdminUpdate(
                companyId = cleanCompanyId,
                companyCode = companyCode,
                companyName = companyName,
                module = "DIRECTORY",
                title = "Staff Directory & Assignments Updated",
                message = "Admin updated staff profiles, shifts, or floor assignments (${companyStaff.size} member(s)).",
                actorCode = cleanActor,
                actorName = cleanActor,
                actorRole = activePortalRole
            )
            Result.success(companyStaff.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingTopics[PendingSyncTopic.DIRECTORY] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docPath)
            refreshIndicatorState(isSyncing = false, errorMessage = e.localizedMessage)
            Result.failure(e)
        }
    }

    /**
     * Conflict-safe publish of company attendance sessions to `/companies/{companyId}/sync_state/attendance`.
     * Allowed for any verified member of the same company regardless of their personal Google account!
     */
    suspend fun publishAttendanceForCompany(
        companyId: String,
        companyCode: String,
        companyName: String,
        actorCode: String,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val cleanCompanyId = resolveAuthoritativeCompanyId(companyId, companyCode)
        val docPath = "companies/$cleanCompanyId/sync_state/attendance"
        if (!isNetworkOnline) {
            queuePendingTopic(PendingSyncTopic.ATTENDANCE, actorCode)
            return@withContext Result.failure(IllegalStateException("Offline: queued attendance sync."))
        }
        try {
            val uid = requireUserId()
            ensureCompanyWorkspaceReady(cleanCompanyId, companyCode, companyName).getOrThrow()

            val docRef = db.collection("companies")
                .document(cleanCompanyId)
                .collection("sync_state")
                .document("attendance")

            val existing = docRef.get().await()
            val remoteRecords = (existing.get("records") as? List<*>)
                ?.mapNotNull { it as? Map<*, *> }
                ?.mapNotNull { CloudSyncMapper.cloudMapToAttendance(it, cleanCompanyId) }
                .orEmpty()

            val localSessions = officeOsDao.getAllAttendanceSnapshot()
            val merged = CloudSyncMapper.mergeAttendanceRecords(
                local = localSessions,
                remote = remoteRecords,
                companyId = cleanCompanyId
            )
            val payloadRecords = merged.map { CloudSyncMapper.attendanceToCloudMap(it, cleanCompanyId) }
            val cleanActor = actorCode.trim().ifBlank { "STAFF" }.take(60)

            if (!existing.exists()) {
                docRef.set(
                    mapOf(
                        "companyId" to cleanCompanyId,
                        "records" to payloadRecords,
                        "revision" to 1L,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                val nextRevision = ((existing.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                docRef.update(
                    mapOf(
                        "records" to payloadRecords,
                        "revision" to nextRevision,
                        "updatedByCode" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }

            if (merged.isNotEmpty()) {
                officeOsDao.markAttendanceSynced(merged.map { it.id })
            }
            pendingTopics.remove(PendingSyncTopic.ATTENDANCE)
            _syncState.value = _syncState.value.copy(
                syncedAttendanceCount = merged.size,
                lastSyncedAtMillis = System.currentTimeMillis()
            )
            refreshIndicatorState(isSyncing = false, errorMessage = null)
            publishDeviceSyncHeartbeat(
                companyId = cleanCompanyId,
                companyCode = companyCode,
                portalRole = activePortalRole,
                syncState = _syncState.value.indicatorState.name,
                pendingCount = pendingTopics.size,
                lastError = ""
            )
            Result.success(merged.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pendingTopics[PendingSyncTopic.ATTENDANCE] = actorCode
            handleFirestoreError(e, OperationType.WRITE, docPath)
            refreshIndicatorState(isSyncing = false, errorMessage = e.localizedMessage)
            Result.failure(e)
        }
    }

    /**
     * Publishes a company registration to `/companies/{companyId}` and `/company_codes/{codeKey}`.
     * When [previousCompanyCode] differs from the new code, retires the stale lookup document.
     */
    suspend fun publishCompanyRegistry(
        company: CompanyEntity,
        previousCompanyCode: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(company.id)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(company.companyCode)
        val cleanPreviousCode = previousCompanyCode
            ?.takeIf { it.isNotBlank() }
            ?.let { CloudSyncMapper.normalizeCompanyCode(it) }
            ?.takeIf { it.isNotBlank() && !it.equals(cleanCode, ignoreCase = true) }
        val cleanName = company.name.trim().ifBlank { cleanCompanyId }.take(120)
        val cleanStatus = when (company.companyStatus.trim().uppercase(Locale.US)) {
            "ACTIVE", "INACTIVE", "SUSPENDED" -> company.companyStatus.trim().uppercase(Locale.US)
            else -> "ACTIVE"
        }
        var currentPath = "companies/$cleanCompanyId"
        try {
            val uid = requireUserId()
            val adminRoleProof = CloudSyncMapper.deriveCompanyRoleProof(cleanCompanyId, cleanCode, "ADMIN")
            val supervisorRoleProof = CloudSyncMapper.deriveCompanyRoleProof(cleanCompanyId, cleanCode, "SUPERVISOR")
            val companyRef = db.collection("companies").document(cleanCompanyId)
            val roleSecretsRef = companyRef.collection("role_secrets").document("proofs")
            val companySnap = companyRef.get().await()
            if (!companySnap.exists()) {
                companyRef.set(
                    mapOf(
                        "companyCode" to cleanCode,
                        "companyName" to cleanName,
                        "companyStatus" to cleanStatus,
                        "ownerUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                companyRef.update(
                    mapOf(
                        "companyCode" to cleanCode,
                        "companyName" to cleanName,
                        "companyStatus" to cleanStatus,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            // Write role verification proofs exclusively to private role_secrets/proofs
            runCatching {
                val secretsSnap = roleSecretsRef.get().await()
                if (!secretsSnap.exists()) {
                    roleSecretsRef.set(
                        mapOf(
                            "adminRoleProof" to adminRoleProof,
                            "supervisorRoleProof" to supervisorRoleProof,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                } else {
                    roleSecretsRef.update(
                        mapOf(
                            "adminRoleProof" to adminRoleProof,
                            "supervisorRoleProof" to supervisorRoleProof,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                }
            }

            val codeRef = db.collection("company_codes").document(cleanCode)
            currentPath = codeRef.path
            val codeSnap = codeRef.get().await()
            if (!codeSnap.exists()) {
                codeRef.set(
                    mapOf(
                        "companyId" to cleanCompanyId,
                        "companyName" to cleanName,
                        "companyStatus" to cleanStatus,
                        "ownerUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            } else {
                codeRef.update(
                    mapOf(
                        "companyName" to cleanName,
                        "companyStatus" to cleanStatus,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }

            if (cleanPreviousCode != null) {
                runCatching {
                    val oldCodeRef = db.collection("company_codes").document(cleanPreviousCode)
                    val oldSnap = oldCodeRef.get().await()
                    if (oldSnap.exists() && oldSnap.getString("companyId") == cleanCompanyId) {
                        runCatching { oldCodeRef.delete().await() }.onFailure {
                            oldCodeRef.update(
                                mapOf(
                                    "companyStatus" to "INACTIVE",
                                    "updatedAt" to FieldValue.serverTimestamp(),
                                )
                            ).await()
                        }
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    /**
     * Looks up a company by exact normalized Company Code on Phone 2 via `/company_codes/{codeKey}`.
     */
    suspend fun lookupCompanyByCode(rawCode: String): Result<CloudCompanyLookupResult?> =
        withContext(Dispatchers.IO) {
            val cleanCode = CloudSyncMapper.normalizeCompanyCode(rawCode, fallback = "")
            if (cleanCode.length < 2) return@withContext Result.success(null)
            val path = "company_codes/$cleanCode"
            try {
                requireUserId()
                val snap = db.collection("company_codes").document(cleanCode).get().await()
                if (!snap.exists()) return@withContext Result.success(null)
                val companyId = snap.getString("companyId").orEmpty()
                val companyName = snap.getString("companyName").orEmpty()
                val companyStatus = snap.getString("companyStatus").orEmpty().ifBlank { "ACTIVE" }
                if (companyId.isBlank() || companyName.isBlank()) return@withContext Result.success(null)
                Result.success(
                    CloudCompanyLookupResult(
                        companyId = companyId,
                        companyCode = cleanCode,
                        companyName = companyName,
                        companyStatus = companyStatus
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.GET, path)
                Result.failure(e)
            }
        }

    /**
     * Explicit bidirectional Cloud Sync ("Sync Now"): pulls latest supervisors, shift mobiles,
     * festival theme, geofence, directory, and attendance from Firestore AND pushes local changes
     * when permitted.
     */
    suspend fun forceFullSync(
        companyId: String,
        companyCode: String,
        companyName: String,
        actorCode: String,
        pushLocalFirst: Boolean = false,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanCompanyId = resolveAuthoritativeCompanyId(companyId, companyCode)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(companyCode)
        val cleanName = companyName.trim().ifBlank { "Carelon" }.take(120)
        val basePath = "companies/$cleanCompanyId/sync_state"
        if (!isNetworkOnline) {
            refreshIndicatorState(isSyncing = false, statusSummary = "Offline — pending changes will sync automatically.")
            return@withContext Result.failure(IllegalStateException("Device is offline. Pending changes are queued automatically."))
        }
        try {
            requireUserId()
            refreshIndicatorState(isConnected = true, isSyncing = true, errorMessage = null)

            val canPublish = ensureCompanyWorkspaceReady(cleanCompanyId, cleanCode, cleanName).getOrThrow()

            val supDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("supervisors")
            val themeDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("theme")
            val geoDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("geofence")
            val dirDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("directory")
            val attDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("attendance")

            if (pushLocalFirst && canPublish) {
                publishSupervisorsForCompany(cleanCompanyId, cleanCode, cleanName, actorCode)
                workplaceModeDao?.let { dao ->
                    val cfg = dao.getModeConfigById(WorkplaceModeConfigEntity.companyRowId(cleanCompanyId))
                        ?: dao.getModeConfig()
                    if (cfg != null) {
                        publishThemeForCompany(cfg.copy(companyId = cleanCompanyId, companyName = cleanName), cleanCode)
                    }
                }
                officeOsDao.getActiveGeofenceSite()?.let { site ->
                    publishGeofenceForCompany(site.copy(companyId = cleanCompanyId), cleanCode, cleanName, actorCode)
                }
                publishDirectoryForCompany(cleanCompanyId, cleanCode, cleanName, actorCode)
                operationsSyncRepository?.publishDutyPolicy(cleanCompanyId, cleanCode, cleanName, actorCode)
                operationsSyncRepository?.publishOrgStructure(cleanCompanyId, cleanCode, cleanName, actorCode)
                operationsSyncRepository?.publishWeeklyRosters(cleanCompanyId, cleanCode, cleanName, actorCode)
            }

            if (pushLocalFirst || pendingTopics.containsKey(PendingSyncTopic.ATTENDANCE)) {
                publishAttendanceForCompany(cleanCompanyId, cleanCode, cleanName, actorCode)
            }
            operationsSyncRepository?.flushPendingOperations(cleanCompanyId, cleanCode, cleanName)

            // Pull fresh snapshots from server/cache and hydrate local Room DB immediately
            val supSnap = supDocRef.get().await()
            handleSupervisorSnapshot(supSnap, cleanCompanyId, cleanCode, cleanName, canPublish)

            val themeSnap = themeDocRef.get().await()
            handleThemeSnapshot(themeSnap, cleanCompanyId, cleanCode, cleanName, canPublish)

            val geoSnap = geoDocRef.get().await()
            handleGeofenceSnapshot(geoSnap, cleanCompanyId, cleanCode, cleanName, canPublish)

            val dirSnap = dirDocRef.get().await()
            handleDirectorySnapshot(dirSnap, cleanCompanyId, cleanCode, cleanName, canPublish)

            val attSnap = attDocRef.get().await()
            handleAttendanceSnapshot(attSnap, cleanCompanyId, cleanCode, cleanName)

            operationsSyncRepository?.forcePullOperationalState(
                companyId = cleanCompanyId,
                companyCode = cleanCode,
                companyName = cleanName,
                canPublishAdmin = canPublish,
                canPublishSupervisor = canPublishSupervisor
            )

            startLiveCompanySync(cleanCompanyId, cleanCode, cleanName)

            val state = _syncState.value
            val summary = "$cleanName synchronized • ${state.syncedSupervisorsCount} supervisor(s), ${state.syncedShiftMobilesCount} shift mobile(s)."
            refreshIndicatorState(isConnected = true, isSyncing = false, errorMessage = null, statusSummary = summary)
            publishDeviceSyncHeartbeat(
                companyId = cleanCompanyId,
                companyCode = cleanCode,
                portalRole = activePortalRole,
                syncState = SyncIndicatorState.SYNCED.name,
                pendingCount = pendingTopics.size,
                lastError = ""
            )
            Result.success(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, basePath)
            Log.w(TAG, "Cloud sync failed for $cleanCompanyId", e)
            refreshIndicatorState(
                isSyncing = false,
                errorMessage = e.localizedMessage ?: "Cloud sync failed."
            )
            publishDeviceSyncHeartbeat(
                companyId = cleanCompanyId,
                companyCode = cleanCode,
                portalRole = activePortalRole,
                syncState = SyncIndicatorState.FAILED.name,
                pendingCount = pendingTopics.size,
                lastError = e.localizedMessage ?: "Cloud sync failed."
            )
            Result.failure(e)
        }
    }

    /**
     * Strictly email-free status summary for generic logging & diagnostics.
     * Never includes Google email, Super Admin email, or backup credentials.
     */
    private fun buildStatusLine(
        companyName: String,
        supervisors: Int,
        shiftMobiles: Int,
        canPublish: Boolean,
    ): String {
        val modeLabel = if (canPublish) "Live Two-Way Sync" else "Live Company Sync"
        return "$companyName • $modeLabel ($supervisors supervisor(s), $shiftMobiles shift mobile(s))"
    }

    companion object {
        private const val TAG = "FirestoreCloudSync"
        const val BOOTSTRAPPED_SUPER_ADMIN_EMAIL = "vineethkv563@gmail.com"
        const val BOOTSTRAPPED_SUPER_ADMIN_DISPLAY_EMAIL = "Vineethkv563@gmail.com"
        private const val DEFAULT_SYNCED_STAFF_PASSWORD = "KVWork@2026"
    }
}
