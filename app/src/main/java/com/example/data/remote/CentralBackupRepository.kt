package com.example.data.remote

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.data.local.CompanyEntity
import com.example.data.local.EnterprisePortalDao
import com.example.data.local.GeofenceSiteEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.SecureVault
import com.example.data.local.ShiftContactType
import com.example.data.local.WorkplaceMode
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.data.local.WorkplaceModeDao
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Pure Kotlin cryptographic integrity & Super Admin email governance helpers.
 * Designed for direct JVM unit testing with zero Android framework dependency.
 */
object CentralBackupCrypto {
    const val PRIMARY_SUPER_ADMIN_EMAIL_DISPLAY = "Vineethkv563@gmail.com"
    const val PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL = "vineethkv563@gmail.com"

    private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    fun isValidEmail(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.length in 5..160 && EMAIL_REGEX.matches(trimmed)
    }

    fun formatDisplayEmail(canonical: String): String {
        val trimmed = canonical.trim()
        return if (trimmed.equals(PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL, ignoreCase = true)) {
            PRIMARY_SUPER_ADMIN_EMAIL_DISPLAY
        } else {
            trimmed
        }
    }

    fun canonicalizeMap(value: Any?): String = when (value) {
        null -> "null"
        is Map<*, *> -> value.entries
            .sortedBy { it.key?.toString().orEmpty() }
            .joinToString(prefix = "{", postfix = "}", separator = ",") { (k, v) ->
                "${k?.toString().orEmpty()}:${canonicalizeMap(v)}"
            }
        is List<*> -> value.joinToString(prefix = "[", postfix = "]", separator = ",") { canonicalizeMap(it) }
        else -> value.toString()
    }

    /**
     * Computes a deterministic 64-character lowercase SHA-256 hex digest over the full
     * company backup snapshot payload.
     */
    fun computeSnapshotSha256(
        companyId: String,
        companyCode: String,
        supervisorsPayload: List<Map<String, Any>>,
        directoryPayload: List<Map<String, Any>>,
        attendancePayload: List<Map<String, Any>>,
        themePayload: Map<String, Any>,
        geofencePayload: Map<String, Any>,
    ): String {
        val canonical = buildString {
            append("companyId=").append(companyId)
            append("|companyCode=").append(companyCode)
            append("|supervisors=").append(canonicalizeMap(supervisorsPayload))
            append("|directory=").append(canonicalizeMap(directoryPayload))
            append("|attendance=").append(canonicalizeMap(attendancePayload))
            append("|theme=").append(canonicalizeMap(themePayload))
            append("|geofence=").append(canonicalizeMap(geofencePayload))
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifySnapshotChecksum(
        expectedSha256: String,
        companyId: String,
        companyCode: String,
        supervisorsPayload: List<Map<String, Any>>,
        directoryPayload: List<Map<String, Any>>,
        attendancePayload: List<Map<String, Any>>,
        themePayload: Map<String, Any>,
        geofencePayload: Map<String, Any>,
    ): Boolean {
        if (expectedSha256.length != 64) return false
        val actual = computeSnapshotSha256(
            companyId = companyId,
            companyCode = companyCode,
            supervisorsPayload = supervisorsPayload,
            directoryPayload = directoryPayload,
            attendancePayload = attendancePayload,
            themePayload = themePayload,
            geofencePayload = geofencePayload
        )
        return MessageDigest.isEqual(
            expectedSha256.lowercase(Locale.US).toByteArray(Charsets.UTF_8),
            actual.lowercase(Locale.US).toByteArray(Charsets.UTF_8)
        )
    }

    /**
     * Validates a Super Admin centralized backup email transfer request.
     * Requires:
     * 1. Caller is authenticated as the current authorized Super Admin (verified email)
     * 2. Existing Super Admin email entered matches the currently active Super Admin email
     * 3. Super Admin password verified
     * 4. New email is valid, differs from current email, and matches confirmation input
     */
    fun validateSuperAdminEmailTransfer(
        activeVerifiedCloudEmail: String?,
        configuredSuperAdminEmail: String,
        currentEmailInput: String,
        passwordVerified: Boolean,
        newEmailInput: String,
        confirmNewEmailInput: String,
    ): Result<String> {
        val activeEmail = activeVerifiedCloudEmail?.trim()?.lowercase(Locale.US).orEmpty()
        val configured = configuredSuperAdminEmail.trim().lowercase(Locale.US)
        if (activeEmail.isBlank() ||
            (!activeEmail.equals(configured, ignoreCase = true) &&
                !activeEmail.equals(PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL, ignoreCase = true))
        ) {
            return Result.failure(
                SecurityException("Only the verified active Super Admin Google account can change the backup email.")
            )
        }
        if (!currentEmailInput.trim().equals(configured, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Current Super Admin email does not match the active backup identity."))
        }
        if (!passwordVerified) {
            return Result.failure(SecurityException("Existing Super Admin password verification failed."))
        }
        val cleanNew = newEmailInput.trim().lowercase(Locale.US)
        val cleanConfirm = confirmNewEmailInput.trim().lowercase(Locale.US)
        if (!isValidEmail(cleanNew)) {
            return Result.failure(IllegalArgumentException("Enter a valid new Super Admin email address."))
        }
        if (cleanNew != cleanConfirm) {
            return Result.failure(IllegalArgumentException("New email and confirmation email do not match."))
        }
        if (cleanNew.equals(configured, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("New email must be different from the current Super Admin email."))
        }
        return Result.success(cleanNew)
    }
}

@Keep
@IgnoreExtraProperties
data class SuperAdminBackupConfigState(
    val primarySuperAdminEmail: String = CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_DISPLAY,
    val backupEnabled: Boolean = true,
    val autoBackupIntervalHours: Int = 24,
    val retentionCount: Int = 10,
    val lastBackupAtMillis: Long = 0L,
    val lastBackupStatus: String = "IDLE",
    val lastBackupId: String = "",
    val lastSyncAtMillis: Long = 0L,
)

@Keep
@IgnoreExtraProperties
data class CentralBackupSnapshotItem(
    val id: String = "",
    val companyId: String = "",
    val companyCode: String = "",
    val companyName: String = "",
    val triggerType: String = "MANUAL",
    val status: String = "VERIFIED",
    val checksumSha256: String = "",
    val supervisorCount: Int = 0,
    val shiftMobileCount: Int = 0,
    val staffCount: Int = 0,
    val attendanceCount: Int = 0,
    val supervisorsPayload: List<Map<String, Any>> = emptyList(),
    val directoryPayload: List<Map<String, Any>> = emptyList(),
    val attendancePayload: List<Map<String, Any>> = emptyList(),
    val themePayload: Map<String, Any> = emptyMap(),
    val geofencePayload: Map<String, Any> = emptyMap(),
    val superAdminEmail: String = CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

@Keep
@IgnoreExtraProperties
data class SystemSyncAuditItem(
    val id: String = "",
    val companyId: String = "",
    val companyName: String = "",
    val eventType: String = "BACKUP_CREATED",
    val severity: String = "INFO",
    val resolved: Boolean = true,
    val deviceId: String = "",
    val summary: String = "",
    val createdAtMillis: Long = 0L,
)

@Keep
@IgnoreExtraProperties
data class DeviceSyncMonitorItem(
    val deviceId: String = "",
    val userId: String = "",
    val companyId: String = "",
    val companyCode: String = "",
    val portalRole: String = "STAFF",
    val deviceModel: String = "Android Device",
    val syncState: String = "SYNCED",
    val pendingCount: Int = 0,
    val lastSyncedAtMillis: Long = 0L,
    val lastError: String = "",
    val updatedAtMillis: Long = 0L,
)

data class SuperAdminCentralBackupUiState(
    val config: SuperAdminBackupConfigState = SuperAdminBackupConfigState(),
    val isAuthorizedSuperAdminCloudSession: Boolean = false,
    val signedInCloudEmail: String? = null,
    val isBusy: Boolean = false,
    val backupHistory: List<CentralBackupSnapshotItem> = emptyList(),
    val auditLogs: List<SystemSyncAuditItem> = emptyList(),
    val deviceSyncStatuses: List<DeviceSyncMonitorItem> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val failedSyncRecords: List<SystemSyncAuditItem>
        get() = auditLogs.filter { it.eventType == "SYNC_FAILED" && !it.resolved }
}

/**
 * Super Admin Exclusive Centralized Backup, Recovery & Multi-Device Sync Control Repository.
 *
 * Strictly restricted by Firestore Security Rules to the verified Super Admin identity
 * (`Vineethkv563@gmail.com` by default, or verified transferred email stored in
 * `/system_config/super_admin_backup`). Never instantiated or exposed in Staff, Supervisor,
 * or Regular Admin UI surfaces.
 */
class CentralBackupRepository(
    private val context: Context,
    private val db: FirebaseFirestore,
    private val officeOsDao: OfficeOsDao,
    private val workplaceModeDao: WorkplaceModeDao?,
    private val enterpriseDao: EnterprisePortalDao?,
    private val secureVault: SecureVault,
    private val cloudSyncRepository: FirestoreCloudSyncRepository,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(
        context: Context,
        officeOsDao: OfficeOsDao,
        workplaceModeDao: WorkplaceModeDao?,
        enterpriseDao: EnterprisePortalDao?,
        secureVault: SecureVault,
        cloudSyncRepository: FirestoreCloudSyncRepository,
    ) : this(
        context = context.applicationContext,
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        officeOsDao = officeOsDao,
        workplaceModeDao = workplaceModeDao,
        enterpriseDao = enterpriseDao,
        secureVault = secureVault,
        cloudSyncRepository = cloudSyncRepository,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private val devicesByCompany = mutableMapOf<String, List<DeviceSyncMonitorItem>>()

    private val _uiState = MutableStateFlow(SuperAdminCentralBackupUiState())
    val uiState: StateFlow<SuperAdminCentralBackupUiState> = _uiState.asStateFlow()

    private fun requireAuthorizedSuperAdmin(): Pair<String, String> {
        val user = auth.currentUser
            ?: throw SecurityException("Sign in with Google using the authorized Super Admin account (${CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_DISPLAY}).")
        val verifiedEmail = user.email?.trim()?.lowercase(Locale.US).orEmpty()
        val activeConfigured = _uiState.value.config.primarySuperAdminEmail.trim().lowercase(Locale.US)
        val authorized = user.isEmailVerified && (
            verifiedEmail == CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL ||
                verifiedEmail == activeConfigured
            )
        if (!authorized) {
            throw SecurityException("Super Admin backup access requires verified Google Sign-In as ${CentralBackupCrypto.formatDisplayEmail(activeConfigured)}.")
        }
        return user.uid to verifiedEmail
    }

    fun refreshAuthFlag() {
        val activeConfigured = _uiState.value.config.primarySuperAdminEmail
        val verifiedEmail = cloudSyncRepository.currentVerifiedCloudEmail()
        val authorized = cloudSyncRepository.isAuthorizedSuperAdminCloudUser(activeConfigured)
        _uiState.value = _uiState.value.copy(
            isAuthorizedSuperAdminCloudSession = authorized,
            signedInCloudEmail = verifiedEmail
        )
    }

    fun stopSuperAdminMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
        devicesByCompany.clear()
        refreshAuthFlag()
    }

    /**
     * Starts real-time Super Admin monitoring of `/system_config/super_admin_backup`,
     * `/system_backups`, `/system_sync_audit`, and `/companies/{companyId}/device_sync`.
     * Call ONLY when the active local session is Super Admin.
     */
    fun startSuperAdminMonitoring(companies: List<CompanyEntity>) {
        refreshAuthFlag()
        if (!_uiState.value.isAuthorizedSuperAdminCloudSession) {
            monitorJob?.cancel()
            monitorJob = null
            return
        }
        val uid = auth.currentUser?.uid ?: return
        val activeEmail = cloudSyncRepository.currentVerifiedCloudEmail() ?: return

        monitorJob?.cancel()
        monitorJob = scope.launch {
            ensureBackupConfigInitialized()

            // 1. Live Listener: /system_config/super_admin_backup
            launch {
                val path = "system_config/super_admin_backup"
                db.collection("system_config").document("super_admin_backup")
                    .snapshots()
                    .catch { err ->
                        val fe = extractFirestoreException(err)
                        if (fe == null && err is CancellationException) throw err
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(fe ?: err, OperationType.GET, path)
                        }
                    }
                    .collect { snap ->
                        if (snap.exists()) {
                            val emailRaw = snap.getString("primarySuperAdminEmail")
                                ?: CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL
                            val cfg = SuperAdminBackupConfigState(
                                primarySuperAdminEmail = CentralBackupCrypto.formatDisplayEmail(emailRaw),
                                backupEnabled = snap.getBoolean("backupEnabled") ?: true,
                                autoBackupIntervalHours = (snap.getLong("autoBackupIntervalHours") ?: 24L).toInt().coerceIn(1, 168),
                                retentionCount = (snap.getLong("retentionCount") ?: 10L).toInt().coerceIn(1, 50),
                                lastBackupAtMillis = snap.getLong("lastBackupAtMillis") ?: 0L,
                                lastBackupStatus = snap.getString("lastBackupStatus") ?: "IDLE",
                                lastBackupId = snap.getString("lastBackupId").orEmpty(),
                                lastSyncAtMillis = snap.getLong("lastSyncAtMillis") ?: 0L,
                            )
                            _uiState.value = _uiState.value.copy(
                                config = cfg,
                                isAuthorizedSuperAdminCloudSession = cloudSyncRepository.isAuthorizedSuperAdminCloudUser(emailRaw),
                                signedInCloudEmail = cloudSyncRepository.currentVerifiedCloudEmail()
                            )
                            CentralBackupScheduler.scheduleAutomaticBackup(
                                context = context,
                                enabled = cfg.backupEnabled,
                                intervalHours = cfg.autoBackupIntervalHours
                            )
                        }
                    }
            }

            // 2. Live Listener: /system_backups (scoped to Super Admin rule predicate)
            launch {
                val path = "system_backups"
                val query = if (activeEmail == CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL) {
                    db.collection("system_backups")
                } else {
                    db.collection("system_backups").whereEqualTo("superAdminEmail", activeEmail)
                }
                query.snapshots()
                    .catch { err ->
                        val fe = extractFirestoreException(err)
                        if (fe == null && err is CancellationException) throw err
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(fe ?: err, OperationType.LIST, path)
                        }
                    }
                    .collect { qs ->
                        val items = qs.documents
                            .mapNotNull { parseBackupSnapshot(it) }
                            .sortedByDescending { it.createdAtMillis }
                        _uiState.value = _uiState.value.copy(backupHistory = items)
                    }
            }

            // 3. Live Listener: /system_sync_audit
            launch {
                val path = "system_sync_audit"
                val query = if (activeEmail == CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL) {
                    db.collection("system_sync_audit")
                } else {
                    db.collection("system_sync_audit").whereEqualTo("superAdminEmail", activeEmail)
                }
                query.snapshots()
                    .catch { err ->
                        val fe = extractFirestoreException(err)
                        if (fe == null && err is CancellationException) throw err
                        if (auth.currentUser?.uid == uid) {
                            handleFirestoreError(fe ?: err, OperationType.LIST, path)
                        }
                    }
                    .collect { qs ->
                        val logs = qs.documents
                            .mapNotNull { parseAuditItem(it) }
                            .sortedByDescending { it.createdAtMillis }
                        _uiState.value = _uiState.value.copy(auditLogs = logs)
                    }
            }

            // 4. Live Listeners: /companies/{companyId}/device_sync per connected company
            val targetCompanyIds = companies
                .map { CloudSyncMapper.sanitizeFirestoreId(it.id) }
                .ifEmpty { listOf("comp-carelon") }
                .distinct()

            targetCompanyIds.forEach { cid ->
                launch {
                    val path = "companies/$cid/device_sync"
                    db.collection("companies").document(cid).collection("device_sync")
                        .snapshots()
                        .catch { err ->
                            val fe = extractFirestoreException(err)
                            if (fe == null && err is CancellationException) throw err
                            if (auth.currentUser?.uid == uid) {
                                handleFirestoreError(fe ?: err, OperationType.LIST, path)
                            }
                        }
                        .collect { qs ->
                            val list = qs.documents.mapNotNull { parseDeviceSyncItem(it) }
                            synchronized(devicesByCompany) {
                                devicesByCompany[cid] = list
                                val merged = devicesByCompany.values
                                    .flatten()
                                    .sortedByDescending { it.updatedAtMillis }
                                _uiState.value = _uiState.value.copy(deviceSyncStatuses = merged)
                            }
                        }
                }
            }
        }
    }

    suspend fun ensureBackupConfigInitialized(): Result<Unit> = withContext(Dispatchers.IO) {
        val path = "system_config/super_admin_backup"
        try {
            val (uid, email) = requireAuthorizedSuperAdmin()
            val ref = db.collection("system_config").document("super_admin_backup")
            val snap = ref.get().await()
            if (!snap.exists()) {
                ref.set(
                    mapOf(
                        "primarySuperAdminEmail" to CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL,
                        "backupEnabled" to true,
                        "autoBackupIntervalHours" to 24L,
                        "retentionCount" to 10L,
                        "lastBackupAtMillis" to 0L,
                        "lastBackupStatus" to "IDLE",
                        "lastBackupId" to "",
                        "lastSyncAtMillis" to System.currentTimeMillis(),
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Captures a SHA-256 verified centralized backup snapshot for a company workspace from
     * live Firestore sync_state (with local Room fallback) and writes it to `/system_backups/{backupId}`.
     */
    suspend fun createVerifiedCompanyBackup(
        company: CompanyEntity,
        triggerType: String = "MANUAL",
    ): Result<CentralBackupSnapshotItem> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(company.id)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(company.companyCode)
        val cleanName = company.name.trim().ifBlank { cleanCompanyId }.take(120)
        val cleanTrigger = when (triggerType.uppercase(Locale.US)) {
            "MANUAL", "SCHEDULED", "PRE_RESTORE" -> triggerType.uppercase(Locale.US)
            else -> "MANUAL"
        }
        val backupId = "bkp-${cleanCompanyId.take(24)}-${System.currentTimeMillis()}"
        var currentPath = "system_backups/$backupId"

        try {
            val (uid, adminEmail) = requireAuthorizedSuperAdmin()
            _uiState.value = _uiState.value.copy(isBusy = true, errorMessage = null)
            ensureBackupConfigInitialized()

            // Ensure company workspace exists in cloud
            cloudSyncRepository.ensureCompanyWorkspaceReady(cleanCompanyId, cleanCode, cleanName)

            val syncStateCol = db.collection("companies").document(cleanCompanyId).collection("sync_state")
            val supDoc = runCatching { syncStateCol.document("supervisors").get().await() }.getOrNull()
            val dirDoc = runCatching { syncStateCol.document("directory").get().await() }.getOrNull()
            val attDoc = runCatching { syncStateCol.document("attendance").get().await() }.getOrNull()
            val themeDoc = runCatching { syncStateCol.document("theme").get().await() }.getOrNull()
            val geoDoc = runCatching { syncStateCol.document("geofence").get().await() }.getOrNull()

            val supervisorsPayload: List<Map<String, Any>> = extractMapList(supDoc?.get("records"))
                .ifEmpty {
                    officeOsDao.getAllSupervisorsSnapshot()
                        .filter { it.companyId.equals(cleanCompanyId, ignoreCase = true) || it.companyId.isBlank() }
                        .take(100)
                        .map { CloudSyncMapper.supervisorToCloudMap(it.copy(companyId = cleanCompanyId)) }
                }
                .take(100)

            val directoryPayload: List<Map<String, Any>> = extractMapList(dirDoc?.get("records"))
                .ifEmpty {
                    officeOsDao.getAllEmployeesSnapshot()
                        .filter {
                            (it.companyId.equals(cleanCompanyId, ignoreCase = true) ||
                                it.companyName.equals(cleanName, ignoreCase = true)) && !it.isSuperAdmin
                        }
                        .take(250)
                        .map { CloudSyncMapper.employeeToCloudDirectoryMap(it) }
                }
                .take(250)

            val attendancePayload: List<Map<String, Any>> = extractMapList(attDoc?.get("records"))
                .ifEmpty {
                    officeOsDao.getAllAttendanceSnapshot()
                        .filter { it.companyId.equals(cleanCompanyId, ignoreCase = true) || it.companyId.isBlank() }
                        .take(150)
                        .map { CloudSyncMapper.attendanceToCloudMap(it, cleanCompanyId) }
                }
                .take(150)

            val themePayload: Map<String, Any> = if (themeDoc != null && themeDoc.exists()) {
                mapOf(
                    "companyName" to (themeDoc.getString("companyName") ?: cleanName),
                    "activeMode" to (themeDoc.getString("activeMode") ?: WorkplaceMode.DUTY),
                    "supervisorDutyPhotoAccess" to (themeDoc.getBoolean("supervisorDutyPhotoAccess") ?: false),
                    "festivalEventTitle" to themeDoc.getString("festivalEventTitle").orEmpty(),
                    "festivalThemeKey" to (themeDoc.getString("festivalThemeKey") ?: "DEFAULT"),
                )
            } else {
                val localTheme = workplaceModeDao?.getModeConfigById(WorkplaceModeConfigEntity.companyRowId(cleanCompanyId))
                    ?: workplaceModeDao?.getModeConfig()
                mapOf(
                    "companyName" to (localTheme?.companyName ?: cleanName),
                    "activeMode" to (localTheme?.activeMode ?: WorkplaceMode.DUTY),
                    "supervisorDutyPhotoAccess" to (localTheme?.supervisorDutyPhotoAccess ?: false),
                    "festivalEventTitle" to (localTheme?.festivalEventTitle.orEmpty()),
                    "festivalThemeKey" to (localTheme?.festivalThemeKey ?: "DEFAULT"),
                )
            }

            val geofencePayload: Map<String, Any> = if (geoDoc != null && geoDoc.exists()) {
                mapOf(
                    "siteId" to (geoDoc.getString("siteId") ?: "site-$cleanCompanyId"),
                    "name" to (geoDoc.getString("name") ?: "$cleanName Campus"),
                    "address" to geoDoc.getString("address").orEmpty(),
                    "latitude" to (geoDoc.getDouble("latitude") ?: 17.4483),
                    "longitude" to (geoDoc.getDouble("longitude") ?: 78.3915),
                    "radiusMeters" to (geoDoc.getDouble("radiusMeters") ?: 250.0),
                    "active" to (geoDoc.getBoolean("active") ?: true),
                    "maxAccuracyMeters" to (geoDoc.getDouble("maxAccuracyMeters") ?: 85.0),
                    "blockMockLocations" to (geoDoc.getBoolean("blockMockLocations") ?: true),
                    "enforceOnShiftLogin" to (geoDoc.getBoolean("enforceOnShiftLogin") ?: true),
                )
            } else {
                val localGeo = officeOsDao.getActiveGeofenceSite()
                if (localGeo != null) {
                    mapOf(
                        "siteId" to CloudSyncMapper.sanitizeFirestoreId(localGeo.id, "site-$cleanCompanyId"),
                        "name" to localGeo.name.take(120),
                        "address" to localGeo.address.take(240),
                        "latitude" to localGeo.latitude.coerceIn(-90.0, 90.0),
                        "longitude" to localGeo.longitude.coerceIn(-180.0, 180.0),
                        "radiusMeters" to localGeo.radiusMeters.coerceIn(20.0, 25000.0),
                        "active" to localGeo.isActive,
                        "maxAccuracyMeters" to localGeo.maxAccuracyMeters.toDouble().coerceIn(10.0, 500.0),
                        "blockMockLocations" to localGeo.blockMockLocations,
                        "enforceOnShiftLogin" to localGeo.enforceOnShiftLogin,
                    )
                } else {
                    emptyMap()
                }
            }

            val checksum = CentralBackupCrypto.computeSnapshotSha256(
                companyId = cleanCompanyId,
                companyCode = cleanCode,
                supervisorsPayload = supervisorsPayload,
                directoryPayload = directoryPayload,
                attendancePayload = attendancePayload,
                themePayload = themePayload,
                geofencePayload = geofencePayload
            )

            val supervisorCount = supervisorsPayload.count {
                !((it["contactType"] as? String).equals(ShiftContactType.SHIFT_MOBILE, ignoreCase = true))
            }.coerceIn(0, 100)
            val shiftMobileCount = supervisorsPayload.count {
                (it["contactType"] as? String).equals(ShiftContactType.SHIFT_MOBILE, ignoreCase = true)
            }.coerceIn(0, 100)
            val staffCount = directoryPayload.size.coerceIn(0, 250)
            val attendanceCount = attendancePayload.size.coerceIn(0, 150)

            val docPayload = mapOf(
                "companyId" to cleanCompanyId,
                "companyCode" to cleanCode,
                "companyName" to cleanName,
                "triggerType" to cleanTrigger,
                "status" to "VERIFIED",
                "checksumSha256" to checksum,
                "supervisorCount" to supervisorCount.toLong(),
                "shiftMobileCount" to shiftMobileCount.toLong(),
                "staffCount" to staffCount.toLong(),
                "attendanceCount" to attendanceCount.toLong(),
                "supervisorsPayload" to supervisorsPayload,
                "directoryPayload" to directoryPayload,
                "attendancePayload" to attendancePayload,
                "themePayload" to themePayload,
                "geofencePayload" to geofencePayload,
                "superAdminEmail" to adminEmail,
                "createdByUid" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            db.collection("system_backups").document(backupId).set(docPayload).await()

            val now = System.currentTimeMillis()
            currentPath = "system_config/super_admin_backup"
            db.collection("system_config").document("super_admin_backup").update(
                mapOf(
                    "lastBackupAtMillis" to now,
                    "lastBackupStatus" to "SUCCESS",
                    "lastBackupId" to backupId,
                    "lastSyncAtMillis" to now,
                    "updatedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            writeAuditRecord(
                companyId = cleanCompanyId,
                companyName = cleanName,
                eventType = "BACKUP_CREATED",
                severity = "INFO",
                resolved = true,
                summary = "$cleanTrigger backup verified for $cleanName ($staffCount staff, $supervisorCount supervisors, $attendanceCount attendance)."
            )

            pruneBackupsBeyondRetention()

            val item = CentralBackupSnapshotItem(
                id = backupId,
                companyId = cleanCompanyId,
                companyCode = cleanCode,
                companyName = cleanName,
                triggerType = cleanTrigger,
                status = "VERIFIED",
                checksumSha256 = checksum,
                supervisorCount = supervisorCount,
                shiftMobileCount = shiftMobileCount,
                staffCount = staffCount,
                attendanceCount = attendanceCount,
                supervisorsPayload = supervisorsPayload,
                directoryPayload = directoryPayload,
                attendancePayload = attendancePayload,
                themePayload = themePayload,
                geofencePayload = geofencePayload,
                superAdminEmail = adminEmail,
                createdAtMillis = now,
                updatedAtMillis = now
            )

            _uiState.value = _uiState.value.copy(
                isBusy = false,
                statusMessage = "Verified centralized backup created for $cleanName (SHA-256 ${checksum.take(12)}).",
                errorMessage = null
            )
            Result.success(item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            _uiState.value = _uiState.value.copy(
                isBusy = false,
                errorMessage = e.localizedMessage ?: "Failed to create centralized backup."
            )
            Result.failure(e)
        }
    }

    suspend fun backupAllCompanies(
        companies: List<CompanyEntity>,
        triggerType: String = "MANUAL",
    ): Result<Int> = withContext(Dispatchers.IO) {
        val targetList = companies.ifEmpty { enterpriseDao?.getCompaniesSnapshot().orEmpty() }
        if (targetList.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No registered companies available for backup."))
        }
        var succeeded = 0
        var lastError: Throwable? = null
        targetList.forEach { company ->
            val res = createVerifiedCompanyBackup(company, triggerType)
            if (res.isSuccess) succeeded++ else lastError = res.exceptionOrNull()
        }
        if (succeeded == 0 && lastError != null) {
            Result.failure(lastError!!)
        } else {
            _uiState.value = _uiState.value.copy(
                statusMessage = "Completed centralized backup for $succeeded/${targetList.size} company database(s)."
            )
            Result.success(succeeded)
        }
    }

    suspend fun verifyBackupIntegrity(backup: CentralBackupSnapshotItem): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                requireAuthorizedSuperAdmin()
                val valid = CentralBackupCrypto.verifySnapshotChecksum(
                    expectedSha256 = backup.checksumSha256,
                    companyId = backup.companyId,
                    companyCode = backup.companyCode,
                    supervisorsPayload = backup.supervisorsPayload,
                    directoryPayload = backup.directoryPayload,
                    attendancePayload = backup.attendancePayload,
                    themePayload = backup.themePayload,
                    geofencePayload = backup.geofencePayload
                )
                writeAuditRecord(
                    companyId = backup.companyId,
                    companyName = backup.companyName,
                    eventType = "INTEGRITY_VERIFIED",
                    severity = if (valid) "INFO" else "ERROR",
                    resolved = valid,
                    summary = if (valid) {
                        "SHA-256 integrity verified for backup ${backup.id} (${backup.checksumSha256.take(12)})."
                    } else {
                        "Checksum mismatch detected on backup ${backup.id}; restore blocked."
                    }
                )
                _uiState.value = _uiState.value.copy(
                    statusMessage = if (valid) {
                        "Backup ${backup.id} passed SHA-256 integrity verification."
                    } else {
                        null
                    },
                    errorMessage = if (!valid) "Integrity check failed for ${backup.id}." else null
                )
                Result.success(valid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Restores a SHA-256 verified backup snapshot into the centralized Firestore company workspace
     * AND local Room database so all connected devices under that company code automatically
     * receive the restored state.
     */
    suspend fun restoreVerifiedBackup(
        backup: CentralBackupSnapshotItem,
        actorCode: String = "admin",
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(backup.companyId)
        val cleanCode = CloudSyncMapper.normalizeCompanyCode(backup.companyCode)
        val cleanName = backup.companyName.trim().ifBlank { cleanCompanyId }.take(120)
        var currentPath = "system_backups/${backup.id}"
        try {
            val (uid, _) = requireAuthorizedSuperAdmin()
            _uiState.value = _uiState.value.copy(isBusy = true, errorMessage = null)

            // 1. Re-verify SHA-256 digest before touching production company data
            val valid = CentralBackupCrypto.verifySnapshotChecksum(
                expectedSha256 = backup.checksumSha256,
                companyId = backup.companyId,
                companyCode = backup.companyCode,
                supervisorsPayload = backup.supervisorsPayload,
                directoryPayload = backup.directoryPayload,
                attendancePayload = backup.attendancePayload,
                themePayload = backup.themePayload,
                geofencePayload = backup.geofencePayload
            )
            if (!valid) {
                _uiState.value = _uiState.value.copy(
                    isBusy = false,
                    errorMessage = "Restore aborted: SHA-256 checksum verification failed."
                )
                return@withContext Result.failure(SecurityException("Backup integrity check failed."))
            }

            // 2. Capture a PRE_RESTORE safety snapshot first
            val companyEntity = enterpriseDao?.findCompanyById(cleanCompanyId)
                ?: CompanyEntity(id = cleanCompanyId, name = cleanName, companyCode = cleanCode)
            createVerifiedCompanyBackup(companyEntity, triggerType = "PRE_RESTORE")

            // 3. Apply restored payloads to local Room DB first
            val restoredSupervisors = backup.supervisorsPayload.mapNotNull {
                CloudSyncMapper.cloudMapToSupervisor(it, cleanCompanyId)
            }
            val existingLocalSups = officeOsDao.getAllSupervisorsSnapshot()
            val (toUpsert, toDelete) = CloudSyncMapper.reconcileSupervisorsForCompany(
                existingLocal = existingLocalSups,
                incomingRemote = restoredSupervisors,
                companyId = cleanCompanyId
            )
            toDelete.forEach { officeOsDao.deleteSupervisorById(it) }
            toUpsert.forEach { officeOsDao.upsertSupervisor(it) }

            val restoredAttendance = backup.attendancePayload.mapNotNull {
                CloudSyncMapper.cloudMapToAttendance(it, cleanCompanyId)
            }
            restoredAttendance.forEach { officeOsDao.upsertAttendance(it) }

            if (backup.themePayload.isNotEmpty() && workplaceModeDao != null) {
                val mode = (backup.themePayload["activeMode"] as? String) ?: WorkplaceMode.DUTY
                val restoredTheme = WorkplaceModeConfigEntity(
                    id = WorkplaceModeConfigEntity.companyRowId(cleanCompanyId),
                    activeMode = mode,
                    supervisorDutyPhotoAccess = (backup.themePayload["supervisorDutyPhotoAccess"] as? Boolean) ?: false,
                    festivalEventTitle = (backup.themePayload["festivalEventTitle"] as? String).orEmpty(),
                    updatedByCode = actorCode.ifBlank { "admin" },
                    updatedByName = "Super Admin Restore",
                    updatedAt = System.currentTimeMillis(),
                    companyId = cleanCompanyId,
                    companyName = (backup.themePayload["companyName"] as? String)?.ifBlank { cleanName } ?: cleanName,
                    festivalThemeKey = (backup.themePayload["festivalThemeKey"] as? String)?.ifBlank { "DEFAULT" } ?: "DEFAULT"
                )
                workplaceModeDao.upsertModeConfig(restoredTheme)
            }

            if (backup.geofencePayload.isNotEmpty()) {
                val lat = (backup.geofencePayload["latitude"] as? Number)?.toDouble()
                val lng = (backup.geofencePayload["longitude"] as? Number)?.toDouble()
                if (lat != null && lng != null) {
                    officeOsDao.upsertGeofenceSite(
                        GeofenceSiteEntity(
                            id = (backup.geofencePayload["siteId"] as? String)?.ifBlank { "site-$cleanCompanyId" } ?: "site-$cleanCompanyId",
                            name = (backup.geofencePayload["name"] as? String)?.ifBlank { "$cleanName Campus" } ?: "$cleanName Campus",
                            address = (backup.geofencePayload["address"] as? String).orEmpty(),
                            latitude = lat,
                            longitude = lng,
                            radiusMeters = (backup.geofencePayload["radiusMeters"] as? Number)?.toDouble() ?: 250.0,
                            isActive = (backup.geofencePayload["active"] as? Boolean) ?: true,
                            updatedAt = System.currentTimeMillis(),
                            companyId = cleanCompanyId,
                            maxAccuracyMeters = ((backup.geofencePayload["maxAccuracyMeters"] as? Number)?.toDouble() ?: 85.0).toFloat(),
                            blockMockLocations = (backup.geofencePayload["blockMockLocations"] as? Boolean) ?: true,
                            enforceOnShiftLogin = (backup.geofencePayload["enforceOnShiftLogin"] as? Boolean) ?: true
                        )
                    )
                }
            }

            // 4. Push restored state to centralized Firestore so all connected company devices update immediately
            currentPath = "companies/$cleanCompanyId/sync_state"
            cloudSyncRepository.publishSupervisorsForCompany(cleanCompanyId, cleanCode, cleanName, actorCode)
            cloudSyncRepository.publishAttendanceForCompany(cleanCompanyId, cleanCode, cleanName, actorCode)
            workplaceModeDao?.getModeConfigById(WorkplaceModeConfigEntity.companyRowId(cleanCompanyId))?.let { cfg ->
                cloudSyncRepository.publishThemeForCompany(cfg, cleanCode)
            }
            officeOsDao.getActiveGeofenceSite()?.let { site ->
                cloudSyncRepository.publishGeofenceForCompany(site.copy(companyId = cleanCompanyId), cleanCode, cleanName, actorCode)
            }
            if (backup.directoryPayload.isNotEmpty()) {
                val dirRef = db.collection("companies").document(cleanCompanyId)
                    .collection("sync_state").document("directory")
                val existingDir = dirRef.get().await()
                if (!existingDir.exists()) {
                    dirRef.set(
                        mapOf(
                            "companyId" to cleanCompanyId,
                            "records" to backup.directoryPayload.take(250),
                            "revision" to 1L,
                            "updatedByCode" to actorCode.take(60),
                            "updatedByUid" to uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                } else {
                    val nextRev = ((existingDir.getLong("revision") ?: 0L) + 1L).coerceAtLeast(1L)
                    dirRef.update(
                        mapOf(
                            "records" to backup.directoryPayload.take(250),
                            "revision" to nextRev,
                            "updatedByCode" to actorCode.take(60),
                            "updatedByUid" to uid,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    ).await()
                }
            }

            // 5. Mark snapshot RESTORED & log audit entry
            currentPath = "system_backups/${backup.id}"
            db.collection("system_backups").document(backup.id).update(
                mapOf(
                    "status" to "RESTORED",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            writeAuditRecord(
                companyId = cleanCompanyId,
                companyName = cleanName,
                eventType = "BACKUP_RESTORED",
                severity = "WARNING",
                resolved = true,
                summary = "Restored verified backup ${backup.id} for $cleanName and synchronized across connected company devices."
            )

            val msg = "Verified backup restored for $cleanName. Connected devices will sync automatically."
            _uiState.value = _uiState.value.copy(isBusy = false, statusMessage = msg, errorMessage = null)
            Result.success(msg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            _uiState.value = _uiState.value.copy(
                isBusy = false,
                errorMessage = e.localizedMessage ?: "Restore failed."
            )
            Result.failure(e)
        }
    }

    suspend fun updateAutoBackupSchedule(
        enabled: Boolean,
        intervalHours: Int,
        retentionCount: Int,
    ): Result<String> = withContext(Dispatchers.IO) {
        val path = "system_config/super_admin_backup"
        try {
            val (uid, _) = requireAuthorizedSuperAdmin()
            ensureBackupConfigInitialized()
            val clampedInterval = intervalHours.coerceIn(1, 168)
            val clampedRetention = retentionCount.coerceIn(1, 50)
            db.collection("system_config").document("super_admin_backup").update(
                mapOf(
                    "backupEnabled" to enabled,
                    "autoBackupIntervalHours" to clampedInterval.toLong(),
                    "retentionCount" to clampedRetention.toLong(),
                    "updatedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            CentralBackupScheduler.scheduleAutomaticBackup(context, enabled, clampedInterval)

            writeAuditRecord(
                companyId = "platform-system",
                companyName = "KV Workplace Platform",
                eventType = "SCHEDULE_UPDATED",
                severity = "INFO",
                resolved = true,
                summary = if (enabled) {
                    "Automatic centralized backup enabled every ${clampedInterval}h (retain $clampedRetention snapshots)."
                } else {
                    "Automatic centralized backup paused by Super Admin."
                }
            )
            val msg = if (enabled) {
                "Auto-backup scheduled every ${clampedInterval}h (retention: $clampedRetention)."
            } else {
                "Automatic backup schedule paused."
            }
            _uiState.value = _uiState.value.copy(statusMessage = msg, errorMessage = null)
            Result.success(msg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            _uiState.value = _uiState.value.copy(errorMessage = e.localizedMessage ?: "Failed to update schedule.")
            Result.failure(e)
        }
    }

    suspend fun resolveFailedSyncAudit(auditId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanId = CloudSyncMapper.sanitizeFirestoreId(auditId, fallback = "")
        if (cleanId.isBlank()) return@withContext Result.failure(IllegalArgumentException("Invalid audit ID."))
        val path = "system_sync_audit/$cleanId"
        try {
            requireAuthorizedSuperAdmin()
            db.collection("system_sync_audit").document(cleanId).update(
                mapOf(
                    "resolved" to true,
                    "summary" to "Marked resolved by Super Admin.",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            _uiState.value = _uiState.value.copy(statusMessage = "Sync issue marked resolved.")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun retryFailedSyncAudit(
        audit: SystemSyncAuditItem,
        company: CompanyEntity?,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            requireAuthorizedSuperAdmin()
            val cid = company?.id ?: audit.companyId
            val ccode = company?.companyCode ?: "CARELONDTSS"
            val cname = company?.name ?: audit.companyName
            val syncResult = cloudSyncRepository.forceFullSync(
                companyId = cid,
                companyCode = ccode,
                companyName = cname,
                actorCode = "admin",
                pushLocalFirst = true
            )
            if (syncResult.isSuccess) {
                resolveFailedSyncAudit(audit.id)
                writeAuditRecord(
                    companyId = cid,
                    companyName = cname,
                    eventType = "SYNC_RETRIED",
                    severity = "INFO",
                    resolved = true,
                    summary = "Super Admin retried and recovered synchronization for $cname."
                )
            }
            syncResult
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Secure Super Admin backup email management.
     * Requires authenticated verified active Super Admin Google session + existing Super Admin
     * password verification + confirmation of the new email address.
     */
    suspend fun changeSuperAdminEmail(
        currentEmailInput: String,
        currentPasswordInput: String,
        newEmailInput: String,
        confirmNewEmailInput: String,
        verifySuperAdminPassword: suspend (String) -> Boolean,
    ): Result<String> = withContext(Dispatchers.IO) {
        val path = "system_config/super_admin_backup"
        try {
            val (uid, activeVerifiedEmail) = requireAuthorizedSuperAdmin()
            val passwordValid = verifySuperAdminPassword(currentPasswordInput)
            val validation = CentralBackupCrypto.validateSuperAdminEmailTransfer(
                activeVerifiedCloudEmail = activeVerifiedEmail,
                configuredSuperAdminEmail = _uiState.value.config.primarySuperAdminEmail,
                currentEmailInput = currentEmailInput,
                passwordVerified = passwordValid,
                newEmailInput = newEmailInput,
                confirmNewEmailInput = confirmNewEmailInput
            )
            val validatedNewEmail = validation.getOrElse { return@withContext Result.failure(it) }

            ensureBackupConfigInitialized()
            db.collection("system_config").document("super_admin_backup").update(
                mapOf(
                    "primarySuperAdminEmail" to validatedNewEmail,
                    "updatedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            writeAuditRecord(
                companyId = "platform-system",
                companyName = "KV Workplace Platform",
                eventType = "SUPER_ADMIN_EMAIL_CHANGED",
                severity = "WARNING",
                resolved = true,
                summary = "Authorized Super Admin backup identity updated securely after multi-factor verification."
            )
            val msg = "Super Admin backup email updated to $validatedNewEmail."
            _uiState.value = _uiState.value.copy(statusMessage = msg, errorMessage = null)
            Result.success(msg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            _uiState.value = _uiState.value.copy(errorMessage = e.localizedMessage ?: "Failed to update Super Admin email.")
            Result.failure(e)
        }
    }

    suspend fun writeAuditRecord(
        companyId: String,
        companyName: String,
        eventType: String,
        severity: String,
        resolved: Boolean,
        summary: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val auditId = "aud-${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val path = "system_sync_audit/$auditId"
        try {
            val (uid, adminEmail) = requireAuthorizedSuperAdmin()
            val deviceId = CloudSyncMapper.sanitizeFirestoreId(secureVault.getOrCreateDeviceFingerprint(), "dev-superadmin")
            val cleanCompanyId = CloudSyncMapper.sanitizeFirestoreId(companyId, "platform-system")
            val cleanCompanyName = companyName.trim().ifBlank { "KV Workplace Platform" }.take(120)
            val cleanSummary = summary.trim().ifBlank { eventType }.take(320)

            db.collection("system_sync_audit").document(auditId).set(
                mapOf(
                    "companyId" to cleanCompanyId,
                    "companyName" to cleanCompanyName,
                    "eventType" to eventType,
                    "severity" to severity,
                    "resolved" to resolved,
                    "deviceId" to deviceId,
                    "summary" to cleanSummary,
                    "superAdminEmail" to adminEmail,
                    "actorUid" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    private suspend fun pruneBackupsBeyondRetention() {
        val retention = _uiState.value.config.retentionCount.coerceIn(1, 50)
        val all = _uiState.value.backupHistory
        if (all.size <= retention) return
        val toDelete = all.sortedByDescending { it.createdAtMillis }.drop(retention)
        toDelete.forEach { old ->
            runCatching {
                db.collection("system_backups").document(old.id).delete().await()
            }
        }
    }

    private fun parseBackupSnapshot(doc: DocumentSnapshot): CentralBackupSnapshotItem? {
        val companyId = doc.getString("companyId").orEmpty()
        if (companyId.isBlank()) return null
        val created = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
        val updated = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: created
        return CentralBackupSnapshotItem(
            id = doc.id,
            companyId = companyId,
            companyCode = doc.getString("companyCode").orEmpty(),
            companyName = doc.getString("companyName").orEmpty().ifBlank { companyId },
            triggerType = doc.getString("triggerType").orEmpty().ifBlank { "MANUAL" },
            status = doc.getString("status").orEmpty().ifBlank { "VERIFIED" },
            checksumSha256 = doc.getString("checksumSha256").orEmpty(),
            supervisorCount = (doc.getLong("supervisorCount") ?: 0L).toInt(),
            shiftMobileCount = (doc.getLong("shiftMobileCount") ?: 0L).toInt(),
            staffCount = (doc.getLong("staffCount") ?: 0L).toInt(),
            attendanceCount = (doc.getLong("attendanceCount") ?: 0L).toInt(),
            supervisorsPayload = extractMapList(doc.get("supervisorsPayload")),
            directoryPayload = extractMapList(doc.get("directoryPayload")),
            attendancePayload = extractMapList(doc.get("attendancePayload")),
            themePayload = extractStringAnyMap(doc.get("themePayload")),
            geofencePayload = extractStringAnyMap(doc.get("geofencePayload")),
            superAdminEmail = doc.getString("superAdminEmail").orEmpty(),
            createdAtMillis = created,
            updatedAtMillis = updated,
        )
    }

    private fun parseAuditItem(doc: DocumentSnapshot): SystemSyncAuditItem? {
        val summary = doc.getString("summary").orEmpty()
        if (summary.isBlank()) return null
        val created = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
        return SystemSyncAuditItem(
            id = doc.id,
            companyId = doc.getString("companyId").orEmpty(),
            companyName = doc.getString("companyName").orEmpty(),
            eventType = doc.getString("eventType").orEmpty().ifBlank { "BACKUP_CREATED" },
            severity = doc.getString("severity").orEmpty().ifBlank { "INFO" },
            resolved = doc.getBoolean("resolved") ?: true,
            deviceId = doc.getString("deviceId").orEmpty(),
            summary = summary,
            createdAtMillis = created
        )
    }

    private fun parseDeviceSyncItem(doc: DocumentSnapshot): DeviceSyncMonitorItem? {
        val deviceId = doc.getString("deviceId").orEmpty().ifBlank { doc.id }
        val companyId = doc.getString("companyId").orEmpty()
        if (companyId.isBlank()) return null
        val updated = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
        return DeviceSyncMonitorItem(
            deviceId = deviceId,
            userId = doc.getString("userId").orEmpty(),
            companyId = companyId,
            companyCode = doc.getString("companyCode").orEmpty(),
            portalRole = doc.getString("portalRole").orEmpty().ifBlank { "STAFF" },
            deviceModel = doc.getString("deviceModel").orEmpty().ifBlank { "Android Device" },
            syncState = doc.getString("syncState").orEmpty().ifBlank { "SYNCED" },
            pendingCount = (doc.getLong("pendingCount") ?: 0L).toInt(),
            lastSyncedAtMillis = doc.getLong("lastSyncedAtMillis") ?: 0L,
            lastError = doc.getString("lastError").orEmpty(),
            updatedAtMillis = updated
        )
    }

    private fun extractMapList(raw: Any?): List<Map<String, Any>> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            extractStringAnyMap(m)
        }
    }

    private fun extractStringAnyMap(raw: Any?): Map<String, Any> {
        val m = raw as? Map<*, *> ?: return emptyMap()
        val result = linkedMapOf<String, Any>()
        m.forEach { (k, v) ->
            val key = k as? String ?: return@forEach
            if (v != null) {
                result[key] = v
            }
        }
        return result
    }
}
