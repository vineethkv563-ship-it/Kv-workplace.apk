package com.example.data.remote

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.EnterprisePortalDao
import com.example.data.local.GeofenceSiteEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.SecureVault
import com.example.data.local.ShiftContactType
import com.example.data.local.StaffGender
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorShiftSlot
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale

data class CloudSyncStatusUiState(
    val isConnected: Boolean = false,
    val isSyncing: Boolean = false,
    val googleEmail: String? = null,
    val activeCompanyId: String? = null,
    val syncedSupervisorsCount: Int = 0,
    val syncedShiftMobilesCount: Int = 0,
    val lastSyncedAtMillis: Long = 0L,
    val canPublishChanges: Boolean = false,
    val statusSummary: String = "Sign in with Google to sync Supervisor Details & Shift Mobiles across phones.",
    val errorMessage: String? = null,
)

data class CloudCompanyLookupResult(
    val companyId: String,
    val companyCode: String,
    val companyName: String,
    val companyStatus: String,
)

/**
 * Pure Kotlin serialization & reconciliation helpers for Supervisor & Shift Mobile cloud sync.
 * Structured as top-level functions so JVM/Robolectric tests can verify exact field parity
 * without requiring a live network connection.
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
        )
}

/**
 * Real-time Multi-Phone Firebase Firestore Cloud Sync Engine.
 *
 * Uses the provisioned named database (`R.string.firestore_database_id`) and strictly enforces
 * Google Sign-In authentication (`requireUserId()`). All Firestore reads/writes are authenticated,
 * scoped to the verified company workspace, and mirror `firestore.rules` 1:1.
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
    private var activeCompanyKey: String? = null
    private var activeUid: String? = null

    private val _syncState = MutableStateFlow(CloudSyncStatusUiState())
    val syncState: StateFlow<CloudSyncStatusUiState> = _syncState.asStateFlow()

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Sign in with Google before accessing Cloud Sync.")
        }
        return uid
    }

    fun isCloudAuthenticated(): Boolean = !auth.currentUser?.uid.isNullOrBlank()

    /**
     * Stops all active real-time Firestore snapshot listeners immediately.
     * Must be invoked before `Firebase.auth.signOut()` so listeners do not race into PERMISSION_DENIED.
     */
    fun stopLiveSync() {
        activeSyncJob?.cancel()
        activeSyncJob = null
        activeCompanyKey = null
        activeUid = null
        _syncState.value = CloudSyncStatusUiState(
            isConnected = false,
            statusSummary = "Cloud Sync disconnected. Sign in with Google to resume multi-phone sync."
        )
    }

    /**
     * Starts real-time cross-phone synchronization for the verified company workspace.
     * Immediately attaches Firestore `DocumentReference.snapshots()` listeners for:
     * 1. On-duty Supervisor Details & Shift Mobile Numbers (`sync_state/supervisors`)
     * 2. Company-isolated Duty/Festival Mode & Festival Theme (`sync_state/theme`)
     * 3. Campus Geofence (`sync_state/geofence`)
     * 4. Staff & Supervisor Operational Roster (`sync_state/directory`)
     */
    fun startLiveCompanySync(
        companyId: String,
        companyCode: String,
        companyName: String,
    ) {
        val currentUser = auth.currentUser
        val uid = currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopLiveSync()
            return
        }

        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(companyCode)
        val cleanName = companyName.trim().ifBlank { "Carelon" }.take(120)
        val targetKey = "$uid|$cleanCompanyId|$cleanCode"

        if (activeCompanyKey == targetKey && activeSyncJob?.isActive == true) {
            return
        }

        activeSyncJob?.cancel()
        activeCompanyKey = targetKey
        activeUid = uid

        _syncState.value = _syncState.value.copy(
            isConnected = true,
            isSyncing = true,
            googleEmail = currentUser.email,
            activeCompanyId = cleanCompanyId,
            errorMessage = null,
            statusSummary = "Connecting live sync for $cleanName..."
        )

        activeSyncJob = syncScope.launch {
            val setupResult = ensureCompanyWorkspaceReady(
                companyId = cleanCompanyId,
                companyCode = cleanCode,
                companyName = cleanName
            )
            if (setupResult.isFailure) {
                val msg = setupResult.exceptionOrNull()?.localizedMessage ?: "Unable to connect company workspace."
                _syncState.value = _syncState.value.copy(
                    isConnected = true,
                    isSyncing = false,
                    errorMessage = msg,
                    statusSummary = "Connected as ${currentUser.email ?: "Google User"} (sync retry pending)"
                )
                return@launch
            }

            val canPublish = setupResult.getOrDefault(false)
            _syncState.value = _syncState.value.copy(
                canPublishChanges = canPublish,
                isSyncing = false,
                statusSummary = buildStatusLine(
                    email = currentUser.email,
                    companyName = cleanName,
                    supervisors = _syncState.value.syncedSupervisorsCount,
                    shiftMobiles = _syncState.value.syncedShiftMobilesCount,
                    canPublish = canPublish
                )
            )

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
                            _syncState.value = _syncState.value.copy(
                                errorMessage = rootError.localizedMessage ?: "Supervisor sync listener interrupted."
                            )
                        }
                    }
                    .collect { snapshot ->
                        handleSupervisorSnapshot(
                            snapshot = snapshot,
                            companyId = cleanCompanyId,
                            companyCode = cleanCode,
                            companyName = cleanName,
                            canPublish = canPublish,
                            googleEmail = currentUser.email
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
        }
    }

    private suspend fun handleSupervisorSnapshot(
        snapshot: DocumentSnapshot,
        companyId: String,
        companyCode: String,
        companyName: String,
        canPublish: Boolean,
        googleEmail: String?,
    ) {
        if (!snapshot.exists()) {
            // First phone to link this company: publish local supervisors & shift mobiles up to cloud!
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
            "Cloud synced $supervisorCount supervisor(s) & $shiftMobileCount shift mobile(s)"
        )
        _syncState.value = _syncState.value.copy(
            isConnected = true,
            isSyncing = false,
            syncedSupervisorsCount = supervisorCount,
            syncedShiftMobilesCount = shiftMobileCount,
            lastSyncedAtMillis = syncedAt,
            errorMessage = null,
            statusSummary = buildStatusLine(
                email = googleEmail,
                companyName = companyName,
                supervisors = supervisorCount,
                shiftMobiles = shiftMobileCount,
                canPublish = canPublish
            )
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
                        isActive = active,
                        gender = (raw["gender"] as? String)?.trim()?.ifBlank { existing.gender } ?: existing.gender,
                        buildingName = (raw["buildingName"] as? String)?.trim()?.ifBlank { existing.buildingName } ?: existing.buildingName,
                        assignedFloorName = (raw["assignedFloorName"] as? String)?.trim()?.ifBlank { existing.assignedFloorName } ?: existing.assignedFloorName,
                        assignedAreaName = (raw["assignedAreaName"] as? String)?.trim()?.ifBlank { existing.assignedAreaName } ?: existing.assignedAreaName,
                        assignedSupervisorCode = (raw["assignedSupervisorCode"] as? String)?.trim()?.ifBlank { existing.assignedSupervisorCode } ?: existing.assignedSupervisorCode,
                        assignedSupervisorPhone = (raw["assignedSupervisorPhone"] as? String)?.trim()?.ifBlank { existing.assignedSupervisorPhone } ?: existing.assignedSupervisorPhone,
                        contactNumber = (raw["contactNumber"] as? String)?.trim()?.ifBlank { existing.contactNumber } ?: existing.contactNumber,
                        reportingSupervisor = (raw["reportingSupervisor"] as? String)?.trim()?.ifBlank { existing.reportingSupervisor } ?: existing.reportingSupervisor,
                    )
                )
            } else {
                // New staff enrolled on another phone: hydrate into local Room with default initial password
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
                        mustChangePassword = true,
                        initialPasswordActive = true
                    )
                )
            }
        }
    }

    /**
     * Ensures `/companies/{companyId}`, `/company_codes/{codeKey}`, `/companies/{companyId}/members/{uid}`,
     * and `/users/{uid}` exist and are properly bound. Returns `true` if this Google account has
     * Admin publish permissions on the company workspace, `false` if Member (live read sync).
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

            // 1. Ensure user sync profile exists / updated
            currentPath = userProfileRef.path
            val existingUserProfile = userProfileRef.get().await()
            val displayName = (user?.displayName?.ifBlank { user.email } ?: "KV Workplace User").take(120)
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

            // 2. Ensure company workspace exists (either created by this phone or already created by another phone)
            var isOwner = false
            var companyExistsInCloud = false
            currentPath = companyRef.path
            try {
                val companySnap = companyRef.get().await()
                if (companySnap.exists()) {
                    companyExistsInCloud = true
                    isOwner = companySnap.getString("ownerUid") == uid
                }
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    // Document exists and is owned by another Google account (Phone 1); Phone 2 will join via companyCode!
                    companyExistsInCloud = true
                    isOwner = false
                } else {
                    throw e
                }
            }

            if (!companyExistsInCloud) {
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

                // Also register zero-PII company code lookup so other phones can discover this company
                currentPath = codeRef.path
                runCatching {
                    val codeSnap = codeRef.get().await()
                    if (!codeSnap.exists()) {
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
            }

            // 3. Ensure member registration exists (proves matching companyCode server-side)
            currentPath = memberRef.path
            val memberSnap = memberRef.get().await()
            val memberRole = if (!memberSnap.exists()) {
                val assignedRole = if (isOwner || isBootstrappedAdmin) "ADMIN" else "MEMBER"
                memberRef.set(
                    mapOf(
                        "userId" to uid,
                        "companyId" to cleanCompanyId,
                        "companyCode" to cleanCode,
                        "syncRole" to assignedRole,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
                assignedRole
            } else {
                memberSnap.getString("syncRole") ?: "MEMBER"
            }

            val canPublish = isBootstrappedAdmin || isOwner || memberRole == "ADMIN"
            Result.success(canPublish)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    /**
     * Publishes all local Room Supervisor Details & Shift Mobile Numbers for [companyId]
     * to `/companies/{companyId}/sync_state/supervisors`.
     * Triggered automatically whenever Admin saves, edits, or deletes a Supervisor or Shift Mobile!
     */
    suspend fun publishSupervisorsForCompany(
        companyId: String,
        companyCode: String,
        companyName: String,
        actorCode: String,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val docPath = "companies/$cleanCompanyId/sync_state/supervisors"
        try {
            val uid = requireUserId()
            ensureCompanyWorkspaceReady(cleanCompanyId, companyCode, companyName).getOrThrow()

            val allLocal = officeOsDao.getAllSupervisorsSnapshot()
            val companyRecords = allLocal
                .filter { it.companyId.equals(cleanCompanyId, ignoreCase = true) || it.companyId.isBlank() }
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
            Result.success(companyRecords.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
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
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(config.companyId)
        val docPath = "companies/$cleanCompanyId/sync_state/theme"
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
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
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
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(site.companyId)
        val docPath = "companies/$cleanCompanyId/sync_state/geofence"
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
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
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
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val docPath = "companies/$cleanCompanyId/sync_state/directory"
        try {
            val uid = requireUserId()
            ensureCompanyWorkspaceReady(cleanCompanyId, companyCode, companyName).getOrThrow()

            val companyStaff = officeOsDao.getAllEmployeesSnapshot()
                .filter {
                    (it.companyId.equals(cleanCompanyId, ignoreCase = true) ||
                        it.companyName.equals(companyName, ignoreCase = true)) &&
                        !it.isSuperAdmin
                }
                .take(250)
                .map { CloudSyncMapper.employeeToCloudDirectoryMap(it) }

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
            Result.success(companyStaff.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Publishes a company registration to `/companies/{companyId}` and `/company_codes/{codeKey}`
     * so newly created companies on Phone 1 can be verified immediately on Phone 2.
     */
    suspend fun publishCompanyRegistry(company: CompanyEntity): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(company.id)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(company.companyCode)
        val cleanName = company.name.trim().ifBlank { cleanCompanyId }.take(120)
        val cleanStatus = when (company.companyStatus.trim().uppercase(Locale.US)) {
            "ACTIVE", "INACTIVE", "SUSPENDED" -> company.companyStatus.trim().uppercase(Locale.US)
            else -> "ACTIVE"
        }
        var currentPath = "companies/$cleanCompanyId"
        try {
            val uid = requireUserId()
            val companyRef = db.collection("companies").document(cleanCompanyId)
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
     * festival theme, geofence, and directory from Firestore AND pushes local changes when permitted.
     */
    suspend fun forceFullSync(
        companyId: String,
        companyCode: String,
        companyName: String,
        actorCode: String,
        pushLocalFirst: Boolean = false,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(companyCode)
        val cleanName = companyName.trim().ifBlank { "Carelon" }.take(120)
        val basePath = "companies/$cleanCompanyId/sync_state"
        try {
            val uid = requireUserId()
            val email = auth.currentUser?.email
            _syncState.value = _syncState.value.copy(isSyncing = true, errorMessage = null)

            val canPublish = ensureCompanyWorkspaceReady(cleanCompanyId, cleanCode, cleanName).getOrThrow()

            val supDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("supervisors")
            val themeDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("theme")
            val geoDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("geofence")
            val dirDocRef = db.collection("companies").document(cleanCompanyId)
                .collection("sync_state").document("directory")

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
            }

            // Pull fresh snapshots from server/cache and hydrate local Room DB immediately
            val supSnap = supDocRef.get().await()
            handleSupervisorSnapshot(supSnap, cleanCompanyId, cleanCode, cleanName, canPublish, email)

            val themeSnap = themeDocRef.get().await()
            handleThemeSnapshot(themeSnap, cleanCompanyId, cleanCode, cleanName, canPublish)

            val geoSnap = geoDocRef.get().await()
            handleGeofenceSnapshot(geoSnap, cleanCompanyId, cleanCode, cleanName, canPublish)

            val dirSnap = dirDocRef.get().await()
            handleDirectorySnapshot(dirSnap, cleanCompanyId, cleanCode, cleanName, canPublish)

            // Ensure real-time listeners are running for this company
            startLiveCompanySync(cleanCompanyId, cleanCode, cleanName)

            val state = _syncState.value
            val summary = "Cloud synced for $cleanName • ${state.syncedSupervisorsCount} supervisor(s), ${state.syncedShiftMobilesCount} shift mobile(s)."
            _syncState.value = state.copy(isSyncing = false, errorMessage = null)
            Result.success(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, basePath)
            Log.w(TAG, "Cloud sync failed for $cleanCompanyId", e)
            _syncState.value = _syncState.value.copy(
                isSyncing = false,
                errorMessage = e.localizedMessage ?: "Cloud sync failed."
            )
            Result.failure(e)
        }
    }

    private fun buildStatusLine(
        email: String?,
        companyName: String,
        supervisors: Int,
        shiftMobiles: Int,
        canPublish: Boolean,
    ): String {
        val roleHint = if (canPublish) "Admin Sync" else "Live Read Sync"
        val accountPart = email?.let { "$it • " }.orEmpty()
        return "$accountPart$companyName ($roleHint) • $supervisors supervisor(s), $shiftMobiles shift mobile(s)"
    }

    companion object {
        private const val TAG = "FirestoreCloudSync"
        private const val BOOTSTRAPPED_SUPER_ADMIN_EMAIL = "vineethkv563@gmail.com"
        private const val DEFAULT_SYNCED_STAFF_PASSWORD = "KVWork@2026"
    }
}
