package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import com.example.data.local.CompanyDeviceAssociationEntity
import com.example.data.local.CompanyDeviceStatus
import com.example.data.local.CompanyEntity
import com.example.data.local.CompanyStatus
import com.example.data.local.EmployeeEntity
import com.example.data.local.EnterprisePortalDao
import com.example.data.local.MasterOptionEntity
import com.example.data.local.MasterOptionType
import com.example.data.local.OfficeOsDao
import com.example.data.local.SecureVault
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.SessionPreferences
import com.example.data.local.ShiftConfigEntity
import com.example.data.local.UserRole
import android.util.Base64
import com.example.data.remote.CompanyDeviceRegisterRequestDto
import com.example.data.remote.CompanyVerifyRequestDto
import com.example.data.remote.CreateAdminOrganizationRequestDto
import com.example.data.remote.OfficeOsApiFactory
import com.example.data.remote.OrgDefaultShiftDto
import com.example.data.remote.OrgDepartmentSpecDto
import com.example.data.remote.ToggleOrganizationStatusRequestDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

data class OrgWizardShiftSpec(
    val code: String,
    val displayName: String,
    val startTime: String,
    val endTime: String
)

data class OrgWizardDepartmentSpec(
    val name: String,
    val parentGroup: String = "",
    val description: String = "",
    val defaultShiftCode: String = ""
)

data class OrgWizardSettingsSummary(
    val defaultShifts: List<OrgWizardShiftSpec> = emptyList(),
    val departments: List<OrgWizardDepartmentSpec> = emptyList()
)

object OrgWizardSettingsCodec {
    fun encode(
        shifts: List<OrgWizardShiftSpec>,
        departments: List<OrgWizardDepartmentSpec>
    ): String {
        val root = JSONObject()
        root.put("wizardCompleted", true)
        val shiftsArr = JSONArray()
        shifts.forEach { sh ->
            shiftsArr.put(
                JSONObject()
                    .put("code", sh.code)
                    .put("displayName", sh.displayName)
                    .put("startTime", sh.startTime)
                    .put("endTime", sh.endTime)
            )
        }
        root.put("defaultShifts", shiftsArr)

        val depsArr = JSONArray()
        departments.forEach { dep ->
            depsArr.put(
                JSONObject()
                    .put("name", dep.name)
                    .put("parentGroup", dep.parentGroup)
                    .put("description", dep.description)
                    .put("defaultShiftCode", dep.defaultShiftCode)
            )
        }
        root.put("departments", depsArr)
        return root.toString()
    }

    fun decode(settingsJson: String?): OrgWizardSettingsSummary {
        if (settingsJson.isNullOrBlank()) return OrgWizardSettingsSummary()
        return runCatching {
            val root = JSONObject(settingsJson)
            val shiftsJson = root.optJSONArray("defaultShifts") ?: JSONArray()
            val shifts = buildList {
                for (i in 0 until shiftsJson.length()) {
                    val obj = shiftsJson.optJSONObject(i) ?: continue
                    val code = obj.optString("code").trim()
                    val displayName = obj.optString("displayName").trim()
                    if (code.isNotBlank() && displayName.isNotBlank()) {
                        add(
                            OrgWizardShiftSpec(
                                code = code,
                                displayName = displayName,
                                startTime = obj.optString("startTime").trim(),
                                endTime = obj.optString("endTime").trim()
                            )
                        )
                    }
                }
            }
            val depsJson = root.optJSONArray("departments") ?: JSONArray()
            val deps = buildList {
                for (i in 0 until depsJson.length()) {
                    val obj = depsJson.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isNotBlank()) {
                        add(
                            OrgWizardDepartmentSpec(
                                name = name,
                                parentGroup = obj.optString("parentGroup").trim(),
                                description = obj.optString("description").trim(),
                                defaultShiftCode = obj.optString("defaultShiftCode").trim()
                            )
                        )
                    }
                }
            }
            OrgWizardSettingsSummary(defaultShifts = shifts, departments = deps)
        }.getOrDefault(OrgWizardSettingsSummary())
    }
}

object OrgLogoUrlValidator {
    fun validatePublicHttpsUrlOrNull(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parsed = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
        if (!parsed.scheme.equals("https", ignoreCase = true)) return null
        val host = parsed.host?.lowercase(Locale.US)?.removeSurrounding("[", "]") ?: return null
        if (host.isBlank() || !host.contains('.')) return null
        val blocked = host == "localhost" ||
            host == "0.0.0.0" ||
            host.startsWith("127.") ||
            host.startsWith("10.") ||
            host.startsWith("192.168.") ||
            host.startsWith("169.254.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host) ||
            host == "::1" ||
            host.startsWith("fc") ||
            host.startsWith("fd") ||
            host.startsWith("fe80:") ||
            host.endsWith(".local") ||
            host.endsWith(".internal")
        return if (blocked) null else trimmed
    }
}

data class VerifiedCompanyRecord(
    val companyId: String,
    val companyCode: String,
    val companyName: String,
    val companyLogo: String = "",
    val companyStatus: String = CompanyStatus.ACTIVE,
    val verifiedRemotely: Boolean = false
)

sealed interface CompanyVerifyOutcome {
    data class Verified(val company: VerifiedCompanyRecord) : CompanyVerifyOutcome
    data class InvalidCode(val message: String = "Invalid Company Code") : CompanyVerifyOutcome
    data class Inactive(val companyName: String, val message: String = "Company Account Inactive") : CompanyVerifyOutcome
    data class ConnectionError(val message: String) : CompanyVerifyOutcome
}

sealed interface CompanyRevalidationOutcome {
    data object NotConfigured : CompanyRevalidationOutcome
    data class Valid(val company: VerifiedCompanyRecord) : CompanyRevalidationOutcome
    data class InactiveOrRevoked(val message: String) : CompanyRevalidationOutcome
    data class OfflineUnverified(val message: String) : CompanyRevalidationOutcome
}

fun interface NetworkConnectivityChecker {
    fun isOnline(): Boolean
}

sealed interface RemoteCompanyVerifyResult {
    data class Verified(val company: VerifiedCompanyRecord) : RemoteCompanyVerifyResult
    data object InvalidCode : RemoteCompanyVerifyResult
    data class Inactive(val companyName: String = "") : RemoteCompanyVerifyResult
    data class Unreachable(val reason: String) : RemoteCompanyVerifyResult
}

interface CompanyVerificationBackendClient {
    suspend fun verifyCompany(
        serverBaseUrl: String,
        companyCode: String,
        deviceFingerprint: String
    ): RemoteCompanyVerifyResult

    suspend fun checkCompanyStatus(
        serverBaseUrl: String,
        companyCode: String
    ): RemoteCompanyVerifyResult

    suspend fun registerDevice(
        serverBaseUrl: String,
        companyCode: String,
        deviceFingerprint: String,
        deviceModel: String,
        manufacturer: String,
        androidVersion: String,
        bearerToken: String?
    ): Boolean
}

class AndroidNetworkConnectivityChecker(private val context: Context) : NetworkConnectivityChecker {
    override fun isOnline(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }
}

class RetrofitCompanyVerificationClient : CompanyVerificationBackendClient {
    override suspend fun verifyCompany(
        serverBaseUrl: String,
        companyCode: String,
        deviceFingerprint: String
    ): RemoteCompanyVerifyResult {
        return try {
            val api = OfficeOsApiFactory.create(serverBaseUrl)
            val response = api.verifyCompanyCode(
                CompanyVerifyRequestDto(
                    companyCode = companyCode,
                    deviceFingerprint = deviceFingerprint
                )
            )
            when {
                response.isSuccessful -> {
                    val body = response.body()
                    if (body != null && body.verified && body.companyId.isNotBlank() && body.companyName.isNotBlank()) {
                        if (!body.companyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true)) {
                            RemoteCompanyVerifyResult.Inactive(body.companyName)
                        } else {
                            RemoteCompanyVerifyResult.Verified(
                                VerifiedCompanyRecord(
                                    companyId = body.companyId,
                                    companyCode = body.companyCode.uppercase(Locale.US),
                                    companyName = body.companyName,
                                    companyLogo = body.companyLogo,
                                    companyStatus = CompanyStatus.ACTIVE,
                                    verifiedRemotely = true
                                )
                            )
                        }
                    } else {
                        RemoteCompanyVerifyResult.InvalidCode
                    }
                }
                response.code() == 404 -> RemoteCompanyVerifyResult.InvalidCode
                response.code() == 403 -> RemoteCompanyVerifyResult.Inactive()
                else -> RemoteCompanyVerifyResult.Unreachable("Server error (HTTP ${response.code()})")
            }
        } catch (e: Exception) {
            RemoteCompanyVerifyResult.Unreachable(e.localizedMessage ?: "Network unreachable")
        }
    }

    override suspend fun checkCompanyStatus(
        serverBaseUrl: String,
        companyCode: String
    ): RemoteCompanyVerifyResult {
        return try {
            val api = OfficeOsApiFactory.create(serverBaseUrl)
            val response = api.getCompanyStatus(companyCode)
            when {
                response.isSuccessful -> {
                    val body = response.body()
                    if (body != null && body.companyId.isNotBlank()) {
                        if (!body.isActive || !body.companyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true)) {
                            RemoteCompanyVerifyResult.Inactive(body.companyName)
                        } else {
                            RemoteCompanyVerifyResult.Verified(
                                VerifiedCompanyRecord(
                                    companyId = body.companyId,
                                    companyCode = body.companyCode.uppercase(Locale.US),
                                    companyName = body.companyName,
                                    companyLogo = body.companyLogo,
                                    companyStatus = CompanyStatus.ACTIVE,
                                    verifiedRemotely = true
                                )
                            )
                        }
                    } else {
                        RemoteCompanyVerifyResult.InvalidCode
                    }
                }
                response.code() == 404 -> RemoteCompanyVerifyResult.InvalidCode
                response.code() == 403 -> RemoteCompanyVerifyResult.Inactive()
                else -> RemoteCompanyVerifyResult.Unreachable("HTTP ${response.code()}")
            }
        } catch (e: Exception) {
            RemoteCompanyVerifyResult.Unreachable(e.localizedMessage ?: "Network unreachable")
        }
    }

    override suspend fun registerDevice(
        serverBaseUrl: String,
        companyCode: String,
        deviceFingerprint: String,
        deviceModel: String,
        manufacturer: String,
        androidVersion: String,
        bearerToken: String?
    ): Boolean {
        return runCatching {
            val api = OfficeOsApiFactory.create(serverBaseUrl)
            val res = api.registerCompanyDevice(
                request = CompanyDeviceRegisterRequestDto(
                    companyCode = companyCode,
                    deviceFingerprint = deviceFingerprint,
                    deviceModel = deviceModel,
                    manufacturer = manufacturer,
                    androidVersion = androidVersion
                ),
                bearerToken = bearerToken?.let { "Bearer $it" }
            )
            res.isSuccessful && (res.body()?.registered == true)
        }.getOrDefault(false)
    }
}

/**
 * Multi-Tenant Company Verification, Device Association, Revalidation & Super Admin Company Management.
 *
 * Enforces:
 * - Company verification before any Staff or Admin login.
 * - Authoritative company name lookup (never trusts manually typed company names).
 * - Strict offline rejection: never accepts an unverified company code when internet is unavailable.
 * - Active shift protection: prevents switching companies while a work shift is running.
 * - Super Admin-only company code creation, editing, activation/deactivation, and access revocation.
 */
class CompanyVerificationRepository(
    private val context: Context,
    private val officeOsDao: OfficeOsDao,
    private val enterpriseDao: EnterprisePortalDao,
    private val secureVault: SecureVault,
    private val connectivityChecker: NetworkConnectivityChecker = AndroidNetworkConnectivityChecker(context),
    private val backendClient: CompanyVerificationBackendClient = RetrofitCompanyVerificationClient(),
    private val allowLocalDevRegistryFallback: Boolean = true,
    private val cloudSyncRepository: com.example.data.remote.FirestoreCloudSyncRepository? = null
) {
    val companyDevicesFlow: Flow<List<CompanyDeviceAssociationEntity>> = enterpriseDao.observeCompanyDevices()

    suspend fun verifyCompanyCode(rawCode: String): CompanyVerifyOutcome = withContext(Dispatchers.IO) {
        val normalizedCode = rawCode.trim().uppercase(Locale.US)
        if (normalizedCode.length < 3) {
            return@withContext CompanyVerifyOutcome.InvalidCode("Invalid Company Code")
        }

        // Strict connectivity check: never accept an unverified company code when offline
        if (!connectivityChecker.isOnline()) {
            logAudit(
                actor = "PRE_AUTH",
                action = "COMPANY_VERIFY_OFFLINE_BLOCKED",
                detail = "Blocked verification for '$normalizedCode' because internet connection is unavailable.",
                severity = "WARN"
            )
            return@withContext CompanyVerifyOutcome.ConnectionError(
                "No internet connection. Please connect to the internet and try again."
            )
        }

        val prefs = secureVault.getSnapshot()
        val fingerprint = secureVault.getOrCreateDeviceFingerprint()
        val isLocalDevLoopback = prefs.serverBaseUrl.trim()
            .equals(SessionPreferences.DEFAULT_SERVER_URL, ignoreCase = true)

        // Fast-path: Check centralized Firebase Cloud company registry FIRST when no custom REST
        // server URL is configured so real phones never stall waiting for emulator loopback 10.0.2.2.
        if (isLocalDevLoopback && cloudSyncRepository?.isCloudAuthenticated() == true) {
            val cloudLookup = cloudSyncRepository.lookupCompanyByCode(normalizedCode).getOrNull()
            if (cloudLookup != null) {
                val nowTs = System.currentTimeMillis()
                val existingById = enterpriseDao.findCompanyById(cloudLookup.companyId)
                val isActiveCloud = cloudLookup.companyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true)
                val syncedCompany = (existingById ?: CompanyEntity(
                    id = cloudLookup.companyId,
                    name = cloudLookup.companyName,
                    companyCode = cloudLookup.companyCode,
                    createdAt = nowTs
                )).copy(
                    id = cloudLookup.companyId,
                    name = cloudLookup.companyName,
                    companyCode = cloudLookup.companyCode,
                    companyStatus = cloudLookup.companyStatus,
                    isActive = isActiveCloud,
                    updatedAt = nowTs
                )
                enterpriseDao.upsertCompany(syncedCompany)
                if (!isActiveCloud) {
                    return@withContext CompanyVerifyOutcome.Inactive(
                        companyName = syncedCompany.name,
                        message = "Company Account Inactive"
                    )
                }
                val device = enterpriseDao.findCompanyDevice(syncedCompany.id, fingerprint)
                if (device != null && device.status == CompanyDeviceStatus.REVOKED) {
                    return@withContext CompanyVerifyOutcome.Inactive(
                        companyName = syncedCompany.name,
                        message = "Company access has been revoked for this device by an administrator."
                    )
                }
                val verifiedRecord = VerifiedCompanyRecord(
                    companyId = syncedCompany.id,
                    companyCode = syncedCompany.companyCode,
                    companyName = syncedCompany.name,
                    companyLogo = syncedCompany.logoPath,
                    companyStatus = CompanyStatus.ACTIVE,
                    verifiedRemotely = true
                )
                logAudit(
                    actor = "PRE_AUTH",
                    action = "COMPANY_VERIFIED_CLOUD_FIRESTORE",
                    detail = "Verified active company ${verifiedRecord.companyCode} (${verifiedRecord.companyName}) via centralized cloud registry.",
                    severity = "INFO"
                )
                return@withContext CompanyVerifyOutcome.Verified(verifiedRecord)
            }
        }

        val remoteResult = backendClient.verifyCompany(
            serverBaseUrl = prefs.serverBaseUrl,
            companyCode = normalizedCode,
            deviceFingerprint = fingerprint
        )

        when (remoteResult) {
            is RemoteCompanyVerifyResult.Verified -> {
                syncVerifiedCompanyToLocalRegistry(remoteResult.company)
                logAudit(
                    actor = "PRE_AUTH",
                    action = "COMPANY_VERIFIED_BACKEND",
                    detail = "Verified active company ${remoteResult.company.companyCode} (${remoteResult.company.companyName}) via backend.",
                    severity = "INFO"
                )
                CompanyVerifyOutcome.Verified(remoteResult.company)
            }
            RemoteCompanyVerifyResult.InvalidCode -> {
                logAudit(
                    actor = "PRE_AUTH",
                    action = "COMPANY_VERIFY_INVALID",
                    detail = "Rejected invalid company code '$normalizedCode'.",
                    severity = "WARN"
                )
                CompanyVerifyOutcome.InvalidCode("Invalid Company Code")
            }
            is RemoteCompanyVerifyResult.Inactive -> {
                enterpriseDao.findCompanyByCode(normalizedCode)?.let { local ->
                    enterpriseDao.upsertCompany(
                        local.copy(
                            isActive = false,
                            companyStatus = CompanyStatus.INACTIVE,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
                logAudit(
                    actor = "PRE_AUTH",
                    action = "COMPANY_VERIFY_INACTIVE",
                    detail = "Rejected inactive company code '$normalizedCode'.",
                    severity = "WARN"
                )
                CompanyVerifyOutcome.Inactive(
                    companyName = remoteResult.companyName,
                    message = "Company Account Inactive"
                )
            }
            is RemoteCompanyVerifyResult.Unreachable -> {
                val isLocalDevLoopback = prefs.serverBaseUrl.trim()
                    .equals(SessionPreferences.DEFAULT_SERVER_URL, ignoreCase = true)
                if (!allowLocalDevRegistryFallback || !isLocalDevLoopback) {
                    logAudit(
                        actor = "PRE_AUTH",
                        action = "COMPANY_VERIFY_CONNECTION_ERROR",
                        detail = "Backend unreachable for '$normalizedCode': ${remoteResult.reason}",
                        severity = "WARN"
                    )
                    return@withContext CompanyVerifyOutcome.ConnectionError(
                        "Unable to reach verification server. Check your internet connection and try again."
                    )
                }

                // Check centralized Firebase Cloud company registry first if authenticated
                val cloudLookup = if (cloudSyncRepository?.isCloudAuthenticated() == true) {
                    cloudSyncRepository.lookupCompanyByCode(normalizedCode).getOrNull()
                } else null
                if (cloudLookup != null) {
                    val nowTs = System.currentTimeMillis()
                    val existingById = enterpriseDao.findCompanyById(cloudLookup.companyId)
                    val syncedCompany = (existingById ?: CompanyEntity(
                        id = cloudLookup.companyId,
                        name = cloudLookup.companyName,
                        companyCode = cloudLookup.companyCode,
                        createdAt = nowTs
                    )).copy(
                        name = cloudLookup.companyName,
                        companyCode = cloudLookup.companyCode,
                        companyStatus = cloudLookup.companyStatus,
                        isActive = cloudLookup.companyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true),
                        updatedAt = nowTs
                    )
                    enterpriseDao.upsertCompany(syncedCompany)
                }

                // Online local development registry lookup (used when default emulator loopback 10.0.2.2:4000 is not running)
                val localCompany = enterpriseDao.findCompanyByCode(normalizedCode)
                when {
                    localCompany == null -> {
                        logAudit(
                            actor = "PRE_AUTH",
                            action = "COMPANY_VERIFY_INVALID",
                            detail = "Rejected unknown company code '$normalizedCode'.",
                            severity = "WARN"
                        )
                        CompanyVerifyOutcome.InvalidCode("Invalid Company Code")
                    }
                    !localCompany.effectiveActive -> {
                        logAudit(
                            actor = "PRE_AUTH",
                            action = "COMPANY_VERIFY_INACTIVE",
                            detail = "Blocked inactive company '${localCompany.name}' ($normalizedCode).",
                            severity = "WARN"
                        )
                        CompanyVerifyOutcome.Inactive(
                            companyName = localCompany.name,
                            message = "Company Account Inactive"
                        )
                    }
                    else -> {
                        val device = enterpriseDao.findCompanyDevice(localCompany.id, fingerprint)
                        if (device != null && device.status == CompanyDeviceStatus.REVOKED) {
                            return@withContext CompanyVerifyOutcome.Inactive(
                                companyName = localCompany.name,
                                message = "Company access has been revoked for this device by an administrator."
                            )
                        }
                        val record = VerifiedCompanyRecord(
                            companyId = localCompany.id,
                            companyCode = localCompany.companyCode,
                            companyName = localCompany.name,
                            companyLogo = localCompany.logoPath,
                            companyStatus = CompanyStatus.ACTIVE,
                            verifiedRemotely = false
                        )
                        logAudit(
                            actor = "PRE_AUTH",
                            action = "COMPANY_VERIFIED_LOCAL_DEV",
                            detail = "Verified active company ${record.companyCode} (${record.companyName}).",
                            severity = "INFO"
                        )
                        CompanyVerifyOutcome.Verified(record)
                    }
                }
            }
        }
    }

    /**
     * Persists verified company identity securely via Android Keystore AES-256-GCM and binds this device.
     */
    suspend fun confirmAndBindVerifiedCompany(record: VerifiedCompanyRecord): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(record.companyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true)) {
                    "Company Account Inactive"
                }
                val prefs = secureVault.getSnapshot()
                val fingerprint = secureVault.getOrCreateDeviceFingerprint()
                val now = System.currentTimeMillis()

                secureVault.saveVerifiedCompany(
                    companyId = record.companyId,
                    companyCode = record.companyCode,
                    companyName = record.companyName,
                    companyLogo = record.companyLogo,
                    companyStatus = CompanyStatus.ACTIVE,
                    deviceFingerprint = fingerprint,
                    verifiedAt = now
                )

                val existingDevice = enterpriseDao.findCompanyDevice(record.companyId, fingerprint)
                val deviceAssociation = CompanyDeviceAssociationEntity(
                    id = existingDevice?.id ?: UUID.randomUUID().toString(),
                    companyId = record.companyId,
                    companyCode = record.companyCode,
                    companyName = record.companyName,
                    deviceFingerprint = fingerprint,
                    deviceModel = Build.MODEL ?: "Android Device",
                    manufacturer = Build.MANUFACTURER ?: "Generic",
                    androidVersion = Build.VERSION.RELEASE ?: "14",
                    boundEmployeeCode = prefs.activeEmployeeCode ?: prefs.savedStaffEmployeeCode ?: "",
                    status = CompanyDeviceStatus.ACTIVE,
                    registeredAt = existingDevice?.registeredAt ?: now,
                    lastVerifiedAt = now
                )
                enterpriseDao.upsertCompanyDevice(deviceAssociation)

                // Best-effort remote device registration when backend is reachable
                if (connectivityChecker.isOnline()) {
                    backendClient.registerDevice(
                        serverBaseUrl = prefs.serverBaseUrl,
                        companyCode = record.companyCode,
                        deviceFingerprint = fingerprint,
                        deviceModel = deviceAssociation.deviceModel,
                        manufacturer = deviceAssociation.manufacturer,
                        androidVersion = deviceAssociation.androidVersion,
                        bearerToken = prefs.authToken
                    )
                }

                // Immediately bind real-time company sync listeners for the verified company code
                if (cloudSyncRepository?.isCloudAuthenticated() == true) {
                    cloudSyncRepository.startLiveCompanySync(
                        companyId = record.companyId,
                        companyCode = record.companyCode,
                        companyName = record.companyName
                    )
                }

                logAudit(
                    actor = prefs.activeEmployeeCode ?: "DEVICE",
                    action = "COMPANY_BOUND_TO_DEVICE",
                    detail = "Encrypted company ${record.companyCode} (${record.companyName}) bound to device $fingerprint.",
                    severity = "INFO"
                )
            }
        }

    /**
     * Revalidates previously verified company status on subsequent app launches.
     */
    suspend fun revalidateStoredCompany(): CompanyRevalidationOutcome = withContext(Dispatchers.IO) {
        val prefs = secureVault.getSnapshot()
        val storedCode = prefs.verifiedCompanyCode
        val storedId = prefs.verifiedCompanyId
        if (!prefs.hasVerifiedActiveCompany || storedCode.isNullOrBlank() || storedId.isNullOrBlank()) {
            return@withContext CompanyRevalidationOutcome.NotConfigured
        }

        val fingerprint = secureVault.getOrCreateDeviceFingerprint()
        if (!connectivityChecker.isOnline()) {
            return@withContext CompanyRevalidationOutcome.OfflineUnverified(
                "Offline mode: connect to the internet to revalidate ${prefs.verifiedCompanyName ?: storedCode}."
            )
        }

        val remoteStatus = backendClient.checkCompanyStatus(prefs.serverBaseUrl, storedCode)
        when (remoteStatus) {
            is RemoteCompanyVerifyResult.Verified -> {
                syncVerifiedCompanyToLocalRegistry(remoteStatus.company)
                secureVault.saveVerifiedCompany(
                    companyId = remoteStatus.company.companyId,
                    companyCode = remoteStatus.company.companyCode,
                    companyName = remoteStatus.company.companyName,
                    companyLogo = remoteStatus.company.companyLogo,
                    companyStatus = CompanyStatus.ACTIVE,
                    deviceFingerprint = fingerprint
                )
                CompanyRevalidationOutcome.Valid(remoteStatus.company)
            }
            RemoteCompanyVerifyResult.InvalidCode,
            is RemoteCompanyVerifyResult.Inactive -> {
                secureVault.clearVerifiedCompany()
                secureVault.clearEnrolledStaffCredentials()
                if (!prefs.isShiftSessionActive) {
                    secureVault.clearSession()
                }
                logAudit(
                    actor = prefs.activeEmployeeCode ?: "SYSTEM",
                    action = "COMPANY_REVALIDATION_REVOKED",
                    detail = "Stored company $storedCode is inactive or removed; access revoked.",
                    severity = "CRITICAL"
                )
                CompanyRevalidationOutcome.InactiveOrRevoked("Company Account Inactive")
            }
            is RemoteCompanyVerifyResult.Unreachable -> {
                val isLocalDevLoopback = prefs.serverBaseUrl.trim()
                    .equals(SessionPreferences.DEFAULT_SERVER_URL, ignoreCase = true)
                if (allowLocalDevRegistryFallback && isLocalDevLoopback) {
                    val localCompany = enterpriseDao.findCompanyByCode(storedCode)
                    val device = localCompany?.let { enterpriseDao.findCompanyDevice(it.id, fingerprint) }
                    if (localCompany == null || !localCompany.effectiveActive || (device != null && device.status != CompanyDeviceStatus.ACTIVE)) {
                        secureVault.clearVerifiedCompany()
                        secureVault.clearEnrolledStaffCredentials()
                        if (!prefs.isShiftSessionActive) {
                            secureVault.clearSession()
                        }
                        return@withContext CompanyRevalidationOutcome.InactiveOrRevoked("Company Account Inactive")
                    }
                    val verified = VerifiedCompanyRecord(
                        companyId = localCompany.id,
                        companyCode = localCompany.companyCode,
                        companyName = localCompany.name,
                        companyLogo = localCompany.logoPath,
                        companyStatus = CompanyStatus.ACTIVE,
                        verifiedRemotely = false
                    )
                    secureVault.saveVerifiedCompany(
                        companyId = verified.companyId,
                        companyCode = verified.companyCode,
                        companyName = verified.companyName,
                        companyLogo = verified.companyLogo,
                        companyStatus = CompanyStatus.ACTIVE,
                        deviceFingerprint = fingerprint
                    )
                    CompanyRevalidationOutcome.Valid(verified)
                } else {
                    CompanyRevalidationOutcome.OfflineUnverified(
                        "Unable to reach server to revalidate ${prefs.verifiedCompanyName ?: storedCode}."
                    )
                }
            }
        }
    }

    /**
     * Clears the current verified company so the user must verify a new company code.
     * Strictly blocked while any active work session is running.
     */
    suspend fun requestChangeCompany(hasActiveWorkSession: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val prefs = secureVault.getSnapshot()
                if (hasActiveWorkSession || prefs.isShiftSessionActive) {
                    error("Cannot change company while an active work session is in progress. Complete your shift first.")
                }
                val previousCode = prefs.verifiedCompanyCode ?: "NONE"
                secureVault.clearVerifiedCompany()
                secureVault.clearEnrolledStaffCredentials()
                secureVault.clearSession()
                logAudit(
                    actor = prefs.activeEmployeeCode ?: "DEVICE",
                    action = "COMPANY_SWITCH_REQUESTED",
                    detail = "Cleared verified company '$previousCode'. Fresh company verification required.",
                    severity = "INFO"
                )
            }
        }

    // =========================================================================
    // SUPER ADMIN COMPANY MANAGEMENT (STRICTLY SUPER ADMIN ONLY)
    // =========================================================================

    fun isSuperAdmin(actor: EmployeeEntity): Boolean =
        actor.role == UserRole.ADMIN &&
            (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))

    private fun requireSuperAdmin(actor: EmployeeEntity) {
        if (!isSuperAdmin(actor)) {
            throw SecurityException("Access denied: Only Super Admin can create or modify company codes and company settings.")
        }
    }

    fun generateUniqueCompanyCode(companyName: String): String {
        val prefix = companyName
            .filter { it.isLetterOrDigit() }
            .uppercase(Locale.US)
            .take(6)
            .ifBlank { "COMP" }
        val suffix = UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US).take(4)
        return "$prefix$suffix"
    }

    suspend fun createCompanyAsSuperAdmin(
        actor: EmployeeEntity,
        companyName: String,
        companyCodeInput: String,
        address: String,
        contactPhone: String,
        logoPath: String = "",
        geofenceRequired: Boolean = true,
        allowCompanySwitchWhenIdle: Boolean = true,
        maxDevices: Int = 500
    ): Result<CompanyEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(actor)
            val cleanName = companyName.trim()
            require(cleanName.length >= 2) { "Official company name is required." }

            val cleanCode = companyCodeInput
                .trim()
                .uppercase(Locale.US)
                .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                .ifBlank { generateUniqueCompanyCode(cleanName) }
            require(cleanCode.length >= 3) { "Company code must be at least 3 characters." }

            val duplicate = enterpriseDao.findCompanyByCode(cleanCode)
            require(duplicate == null) { "Company code '$cleanCode' is already registered. Choose a unique code." }

            val now = System.currentTimeMillis()
            val entity = CompanyEntity(
                id = UUID.randomUUID().toString(),
                companyCode = cleanCode,
                name = cleanName,
                address = address.trim(),
                contactPhone = contactPhone.trim(),
                logoPath = logoPath.trim(),
                companyStatus = CompanyStatus.ACTIVE,
                isActive = true,
                geofenceRequired = geofenceRequired,
                allowCompanySwitchWhenIdle = allowCompanySwitchWhenIdle,
                maxDevices = maxDevices.coerceIn(1, 50_000),
                createdAt = now,
                updatedAt = now
            )
            enterpriseDao.upsertCompany(entity)
            if (cloudSyncRepository?.isCloudAuthenticated() == true) {
                cloudSyncRepository.publishCompanyRegistry(entity)
            }
            logAudit(
                actor = actor.employeeCode,
                action = "SUPER_ADMIN_COMPANY_CREATED",
                detail = "Super Admin created company '${entity.name}' with unique code ${entity.companyCode}.",
                severity = "INFO"
            )
            entity
        }
    }

    suspend fun updateCompanyAsSuperAdmin(
        actor: EmployeeEntity,
        company: CompanyEntity,
        updatedName: String,
        updatedAddress: String,
        updatedPhone: String,
        updatedLogoPath: String,
        isActive: Boolean,
        geofenceRequired: Boolean,
        allowCompanySwitchWhenIdle: Boolean,
        maxDevices: Int,
        updatedCompanyCode: String = company.companyCode
    ): Result<CompanyEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(actor)
            val cleanName = updatedName.trim()
            require(cleanName.length >= 2) { "Official company name is required." }

            val cleanCode = updatedCompanyCode
                .trim()
                .uppercase(Locale.US)
                .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
            require(cleanCode.length >= 3) { "Company code must be at least 3 characters." }

            val duplicate = enterpriseDao.findCompanyByCode(cleanCode)
            require(duplicate == null || duplicate.id == company.id) {
                "Company code '$cleanCode' is already registered. Choose a unique code."
            }

            val previousCode = company.companyCode
            val codeChanged = !cleanCode.equals(previousCode, ignoreCase = true)
            val nextStatus = if (isActive) CompanyStatus.ACTIVE else CompanyStatus.INACTIVE
            val now = System.currentTimeMillis()
            val updated = company.copy(
                companyCode = cleanCode,
                name = cleanName,
                address = updatedAddress.trim(),
                contactPhone = updatedPhone.trim(),
                logoPath = updatedLogoPath.trim(),
                companyStatus = nextStatus,
                isActive = isActive,
                geofenceRequired = geofenceRequired,
                allowCompanySwitchWhenIdle = allowCompanySwitchWhenIdle,
                maxDevices = maxDevices.coerceIn(1, 50_000),
                updatedAt = now
            )
            enterpriseDao.upsertCompany(updated)
            enterpriseDao.updateCompanyMetadataForDevices(
                companyId = updated.id,
                newCode = updated.companyCode,
                newName = updated.name,
                nowMillis = now
            )
            val prefs = secureVault.getSnapshot()
            if (prefs.verifiedCompanyId == updated.id) {
                secureVault.saveVerifiedCompany(
                    companyId = updated.id,
                    companyCode = updated.companyCode,
                    companyName = updated.name,
                    companyLogo = updated.logoPath,
                    companyStatus = updated.companyStatus,
                    deviceFingerprint = prefs.deviceFingerprint
                )
            }
            if (cloudSyncRepository?.isCloudAuthenticated() == true) {
                cloudSyncRepository.publishCompanyRegistry(
                    company = updated,
                    previousCompanyCode = if (codeChanged) previousCode else null
                )
            }
            if (!isActive) {
                enterpriseDao.suspendAllDevicesForCompany(updated.id)
            } else if (!company.effectiveActive) {
                enterpriseDao.restoreSuspendedDevicesForCompany(updated.id)
            }
            logAudit(
                actor = actor.employeeCode,
                action = when {
                    codeChanged -> "SUPER_ADMIN_COMPANY_CODE_CHANGED"
                    isActive -> "SUPER_ADMIN_COMPANY_UPDATED"
                    else -> "SUPER_ADMIN_COMPANY_DEACTIVATED"
                },
                detail = if (codeChanged) {
                    "Super Admin changed company code for '${updated.name}' from $previousCode to ${updated.companyCode} (status=$nextStatus)."
                } else {
                    "Super Admin updated ${updated.companyCode} (${updated.name}), status=$nextStatus."
                },
                severity = if (codeChanged || !isActive) "WARN" else "INFO"
            )
            updated
        }
    }

    suspend fun revokeCompanyOrDeviceAccess(
        actor: EmployeeEntity,
        company: CompanyEntity,
        deviceId: String? = null,
        reason: String = "Revoked by Super Admin"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(actor)
            if (!deviceId.isNullOrBlank()) {
                enterpriseDao.revokeCompanyDevice(deviceId)
                logAudit(
                    actor = actor.employeeCode,
                    action = "COMPANY_DEVICE_REVOKED",
                    detail = "Revoked device $deviceId for ${company.companyCode}. Reason: $reason",
                    severity = "WARN"
                )
                "Device access revoked for ${company.name}."
            } else {
                val deactivated = company.copy(
                    isActive = false,
                    companyStatus = CompanyStatus.INACTIVE,
                    updatedAt = System.currentTimeMillis()
                )
                enterpriseDao.upsertCompany(deactivated)
                if (cloudSyncRepository?.isCloudAuthenticated() == true) {
                    cloudSyncRepository.publishCompanyRegistry(deactivated)
                }
                enterpriseDao.revokeAllDevicesForCompany(company.id)
                logAudit(
                    actor = actor.employeeCode,
                    action = "COMPANY_ACCESS_REVOKED",
                    detail = "Deactivated ${company.companyCode} (${company.name}) and revoked all bound devices. Reason: $reason",
                    severity = "CRITICAL"
                )
                "Deactivated ${company.name} and revoked all device bindings."
            }
        }
    }

    suspend fun saveCompanyLogoFromUri(actor: EmployeeEntity, company: CompanyEntity, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSuperAdmin(actor)
                val savedPath = copyLogoUriToInternalStorage(company.companyCode, uri)
                val updated = company.copy(logoPath = savedPath, updatedAt = System.currentTimeMillis())
                enterpriseDao.upsertCompany(updated)
                logAudit(
                    actor = actor.employeeCode,
                    action = "COMPANY_LOGO_UPDATED",
                    detail = "Updated official logo for ${company.companyCode} (${company.name}).",
                    severity = "INFO"
                )
                savedPath
            }
        }

    suspend fun saveCompanyLogoFromUrl(actor: EmployeeEntity, company: CompanyEntity, rawLogoUrl: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSuperAdmin(actor)
                val trimmed = rawLogoUrl.trim()
                val validatedUrl = if (trimmed.isEmpty()) {
                    ""
                } else {
                    OrgLogoUrlValidator.validatePublicHttpsUrlOrNull(trimmed)
                        ?: error("Logo URL must be a valid public https:// image address.")
                }
                val updated = company.copy(logoPath = validatedUrl, updatedAt = System.currentTimeMillis())
                enterpriseDao.upsertCompany(updated)
                logAudit(
                    actor = actor.employeeCode,
                    action = "COMPANY_LOGO_UPDATED",
                    detail = if (validatedUrl.isBlank()) {
                        "Cleared logo URL for ${company.companyCode} (${company.name})."
                    } else {
                        "Updated logo URL for ${company.companyCode} (${company.name})."
                    },
                    severity = "INFO"
                )
                validatedUrl
            }
        }

    /**
     * Fetches the authoritative company metadata list from GET /api/v1/admin/organizations
     * (Super Admin only) and reconciles into Room.
     */
    suspend fun syncOrganizationsFromBackend(actor: EmployeeEntity): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireSuperAdmin(actor)
                val prefs = secureVault.getSnapshot()
                val token = prefs.authToken
                if (!connectivityChecker.isOnline() || token.isNullOrBlank() || token.startsWith("local-jwt-")) {
                    return@runCatching enterpriseDao.countCompanies()
                }
                val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
                val response = api.listAdminOrganizations("Bearer $token")
                if (!response.isSuccessful) {
                    error("Backend returned HTTP ${response.code()} when listing organizations.")
                }
                val orgs = response.body()?.organizations.orEmpty()
                val now = System.currentTimeMillis()
                orgs.forEach { dto ->
                    val existing = enterpriseDao.findCompanyByCode(dto.companyCode)
                    val id = dto.companyId.ifBlank { dto.id }.ifBlank { existing?.id ?: UUID.randomUUID().toString() }
                    val syncedSettingsJson = if (dto.defaultShifts.isNotEmpty() || dto.departments.isNotEmpty()) {
                        OrgWizardSettingsCodec.encode(
                            shifts = dto.defaultShifts.map {
                                OrgWizardShiftSpec(it.code, it.displayName, it.startTime, it.endTime)
                            },
                            departments = dto.departments.map {
                                OrgWizardDepartmentSpec(it.name, it.parentGroup, it.description, it.defaultShiftCode)
                            }
                        )
                    } else {
                        existing?.settingsJson ?: "{}"
                    }
                    enterpriseDao.upsertCompany(
                        CompanyEntity(
                            id = id,
                            companyCode = dto.companyCode.uppercase(Locale.US),
                            name = dto.companyName,
                            address = dto.address,
                            contactPhone = dto.contactPhone,
                            logoPath = dto.companyLogo.ifBlank { existing?.logoPath.orEmpty() },
                            companyStatus = if (dto.isActive) CompanyStatus.ACTIVE else CompanyStatus.INACTIVE,
                            isActive = dto.isActive,
                            geofenceRequired = dto.geofenceRequired,
                            allowCompanySwitchWhenIdle = dto.allowCompanySwitchWhenIdle,
                            maxDevices = dto.maxRegisteredDevices,
                            settingsJson = syncedSettingsJson,
                            createdAt = existing?.createdAt ?: now,
                            updatedAt = now
                        )
                    )
                }
                orgs.size
            }
        }

    /**
     * Backward-compatible shortcut delegating to the full wizard creation flow.
     */
    suspend fun createOrganizationWithLogoAsSuperAdmin(
        actor: EmployeeEntity,
        companyName: String,
        companyCodeInput: String,
        logoUri: Uri? = null,
        address: String = "",
        contactPhone: String = ""
    ): Result<CompanyEntity> = createOrganizationWithWizardAsSuperAdmin(
        actor = actor,
        companyName = companyName,
        companyCodeInput = companyCodeInput,
        logoUri = logoUri,
        address = address,
        contactPhone = contactPhone,
        defaultShifts = emptyList(),
        departments = emptyList()
    )

    /**
     * Guided Organization Setup Wizard creation flow for Super Admins:
     * validates and persists company identity, logo, default shifts, and initial department structures
     * both remotely (POST /api/v1/admin/organizations) and locally in Room.
     */
    suspend fun createOrganizationWithWizardAsSuperAdmin(
        actor: EmployeeEntity,
        companyName: String,
        companyCodeInput: String,
        logoUri: Uri? = null,
        logoUrl: String = "",
        address: String = "",
        contactPhone: String = "",
        geofenceRequired: Boolean = true,
        maxDevices: Int = 500,
        defaultShifts: List<OrgWizardShiftSpec> = emptyList(),
        departments: List<OrgWizardDepartmentSpec> = emptyList()
    ): Result<CompanyEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(actor)
            val cleanName = companyName.trim()
            require(cleanName.length in 2..120) { "Official company name must be between 2 and 120 characters." }

            val cleanCode = companyCodeInput
                .trim()
                .uppercase(Locale.US)
                .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                .take(32)
                .ifBlank { generateUniqueCompanyCode(cleanName) }
            require(cleanCode.length >= 3) { "Company code must be at least 3 characters." }

            val sanitizedShifts = sanitizeWizardShifts(defaultShifts)
            val sanitizedDepartments = sanitizeWizardDepartments(departments)

            val duplicate = enterpriseDao.findCompanyByCode(cleanCode)
            require(duplicate == null) { "Company code '$cleanCode' is already registered. Choose a unique code." }

            val validatedLogoUrl = if (logoUri == null && logoUrl.isNotBlank()) {
                OrgLogoUrlValidator.validatePublicHttpsUrlOrNull(logoUrl)
                    ?: error("Logo URL must be a valid public https:// image address.")
            } else {
                ""
            }

            val savedLogoPath = logoUri?.let { copyLogoUriToInternalStorage(cleanCode, it) }
                ?: validatedLogoUrl
            val logoBase64 = if (logoUri != null && savedLogoPath.isNotBlank()) {
                runCatching {
                    val bytes = File(savedLogoPath).readBytes()
                    if (bytes.size in 16..(5 * 1024 * 1024)) {
                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                    } else null
                }.getOrNull()
            } else null

            val prefs = secureVault.getSnapshot()
            val token = prefs.authToken
            var remoteCompanyId: String? = null
            if (connectivityChecker.isOnline() && !token.isNullOrBlank() && !token.startsWith("local-jwt-")) {
                val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
                val res = api.createAdminOrganization(
                    bearerToken = "Bearer $token",
                    request = CreateAdminOrganizationRequestDto(
                        name = cleanName,
                        code = cleanCode,
                        logoBase64 = logoBase64,
                        logoUrl = if (logoBase64 == null && validatedLogoUrl.isNotBlank()) validatedLogoUrl else null,
                        address = address.trim().ifBlank { null },
                        contactPhone = contactPhone.trim().ifBlank { null },
                        geofenceRequired = geofenceRequired,
                        maxRegisteredDevices = maxDevices.coerceIn(1, 50_000),
                        defaultShifts = sanitizedShifts.map {
                            OrgDefaultShiftDto(it.code, it.displayName, it.startTime, it.endTime)
                        },
                        departments = sanitizedDepartments.map {
                            OrgDepartmentSpecDto(it.name, it.parentGroup, it.description, it.defaultShiftCode)
                        }
                    )
                )
                if (res.isSuccessful) {
                    remoteCompanyId = res.body()?.organization?.companyId?.ifBlank { null }
                } else if (res.code() == 403) {
                    throw SecurityException("Only Super Admin can create companies.")
                } else if (res.code() == 409) {
                    error("Company code '$cleanCode' is already registered on the server.")
                }
            }

            val now = System.currentTimeMillis()
            val settingsJson = OrgWizardSettingsCodec.encode(sanitizedShifts, sanitizedDepartments)
            val entity = CompanyEntity(
                id = remoteCompanyId ?: UUID.randomUUID().toString(),
                companyCode = cleanCode,
                name = cleanName,
                address = address.trim().take(240),
                contactPhone = contactPhone.trim().take(40),
                logoPath = savedLogoPath,
                companyStatus = CompanyStatus.ACTIVE,
                isActive = true,
                geofenceRequired = geofenceRequired,
                maxDevices = maxDevices.coerceIn(1, 50_000),
                settingsJson = settingsJson,
                createdAt = now,
                updatedAt = now
            )
            enterpriseDao.upsertCompany(entity)
            if (cloudSyncRepository?.isCloudAuthenticated() == true) {
                cloudSyncRepository.publishCompanyRegistry(entity)
            }

            // Sync configured default shifts into shift_configs when not yet present
            if (sanitizedShifts.isNotEmpty()) {
                val existingShiftCodes = enterpriseDao.getShiftConfigsSnapshot()
                    .map { it.code.uppercase(Locale.US) }
                    .toSet()
                sanitizedShifts.forEachIndexed { idx, sh ->
                    if (sh.code !in existingShiftCodes) {
                        enterpriseDao.upsertShiftConfig(
                            ShiftConfigEntity(
                                code = sh.code,
                                displayName = sh.displayName,
                                startTime = sh.startTime,
                                endTime = sh.endTime,
                                isOffOrLeave = false,
                                isActive = true,
                                sortOrder = idx + 1,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    }
                }
            }

            // Sync initial departments into master_options (DEPARTMENT) when not yet present
            if (sanitizedDepartments.isNotEmpty()) {
                val existingDeptNames = enterpriseDao.getMasterOptionsSnapshot()
                    .filter { it.optionType == MasterOptionType.DEPARTMENT }
                    .map { it.value.lowercase(Locale.US) }
                    .toSet()
                sanitizedDepartments.forEachIndexed { idx, dep ->
                    if (dep.name.lowercase(Locale.US) !in existingDeptNames) {
                        val desc = listOfNotNull(
                            dep.parentGroup.takeIf { it.isNotBlank() },
                            dep.description.takeIf { it.isNotBlank() },
                            dep.defaultShiftCode.takeIf { it.isNotBlank() }?.let { "Shift $it" }
                        ).joinToString(" • ")
                        enterpriseDao.upsertMasterOption(
                            MasterOptionEntity(
                                optionType = MasterOptionType.DEPARTMENT,
                                value = dep.name,
                                description = desc,
                                isActive = true,
                                sortOrder = idx + 1,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    }
                }
            }

            logAudit(
                actor = actor.employeeCode,
                action = "SUPER_ADMIN_ORG_CREATED",
                detail = "Super Admin created '${entity.name}' (${entity.companyCode}) with ${sanitizedShifts.size} default shift(s) and ${sanitizedDepartments.size} department(s).",
                severity = "INFO"
            )
            entity
        }
    }

    private fun sanitizeWizardShifts(rawShifts: List<OrgWizardShiftSpec>): List<OrgWizardShiftSpec> {
        require(rawShifts.size <= 20) { "A maximum of 20 default shifts can be configured." }
        val timeRegex = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$")
        val seen = mutableSetOf<String>()
        return buildList {
            for (item in rawShifts) {
                val code = item.code.trim().uppercase(Locale.US)
                    .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                    .take(12)
                val displayName = item.displayName.trim().take(60)
                val startTime = item.startTime.trim()
                val endTime = item.endTime.trim()
                require(code.isNotBlank() && displayName.length >= 2) {
                    "Each default shift requires a valid code and shift name."
                }
                require(timeRegex.matches(startTime) && timeRegex.matches(endTime)) {
                    "Shift '$code' must use valid 24-hour HH:mm start and end times."
                }
                if (seen.add(code)) {
                    add(OrgWizardShiftSpec(code, displayName, startTime, endTime))
                }
            }
        }
    }

    private fun sanitizeWizardDepartments(rawDepartments: List<OrgWizardDepartmentSpec>): List<OrgWizardDepartmentSpec> {
        require(rawDepartments.size <= 40) { "A maximum of 40 initial departments can be configured." }
        val seen = mutableSetOf<String>()
        return buildList {
            for (item in rawDepartments) {
                val name = item.name.trim().take(80)
                require(name.length >= 2) { "Each department name must be at least 2 characters." }
                val key = name.lowercase(Locale.US)
                if (seen.add(key)) {
                    add(
                        OrgWizardDepartmentSpec(
                            name = name,
                            parentGroup = item.parentGroup.trim().take(80),
                            description = item.description.trim().take(120),
                            defaultShiftCode = item.defaultShiftCode.trim()
                                .uppercase(Locale.US)
                                .filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                                .take(12)
                        )
                    )
                }
            }
        }
    }

    /**
     * Super Admin active/inactive status toggle synced with PATCH /api/v1/admin/organizations/:id/status.
     */
    suspend fun toggleOrganizationActiveAsSuperAdmin(
        actor: EmployeeEntity,
        company: CompanyEntity,
        isActive: Boolean
    ): Result<CompanyEntity> = withContext(Dispatchers.IO) {
        runCatching {
            requireSuperAdmin(actor)
            val prefs = secureVault.getSnapshot()
            val token = prefs.authToken
            if (connectivityChecker.isOnline() && !token.isNullOrBlank() && !token.startsWith("local-jwt-")) {
                val api = OfficeOsApiFactory.create(prefs.serverBaseUrl)
                val res = api.toggleAdminOrganizationStatus(
                    bearerToken = "Bearer $token",
                    companyId = company.id,
                    request = ToggleOrganizationStatusRequestDto(isActive = isActive)
                )
                if (res.code() == 403) {
                    throw SecurityException("Only Super Admin can modify company active status.")
                }
            }
            updateCompanyAsSuperAdmin(
                actor = actor,
                company = company,
                updatedName = company.name,
                updatedAddress = company.address,
                updatedPhone = company.contactPhone,
                updatedLogoPath = company.logoPath,
                isActive = isActive,
                geofenceRequired = company.geofenceRequired,
                allowCompanySwitchWhenIdle = company.allowCompanySwitchWhenIdle,
                maxDevices = company.maxDevices
            ).getOrThrow()
        }
    }

    private fun copyLogoUriToInternalStorage(companyCode: String, uri: Uri): String {
        val maxBytes = 5 * 1024 * 1024
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                require(total <= maxBytes) { "Company logo must be 5 MB or smaller." }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        } ?: error("Unable to read selected logo image.")

        require(bytes.size >= 12) { "Selected file is not a valid image." }
        val isJpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val isWebp = bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() && bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
        require(isJpeg || isPng || isWebp) { "Logo must be a valid JPEG, PNG, or WebP image." }
        val ext = when {
            isPng -> "png"
            isWebp -> "webp"
            else -> "jpg"
        }

        val destDir = File(context.filesDir, "company_logos").apply { mkdirs() }
        val safeCode = companyCode.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
            .lowercase(Locale.US)
            .ifBlank { "org" }
        val destFile = File(destDir, "logo_${safeCode}_${System.currentTimeMillis()}.$ext")
        destFile.writeBytes(bytes)
        return destFile.absolutePath
    }

    private suspend fun syncVerifiedCompanyToLocalRegistry(verified: VerifiedCompanyRecord) {
        val existing = enterpriseDao.findCompanyByCode(verified.companyCode)
        val merged = existing?.copy(
            name = verified.companyName,
            logoPath = verified.companyLogo.ifBlank { existing.logoPath },
            companyStatus = verified.companyStatus,
            isActive = verified.companyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true),
            updatedAt = System.currentTimeMillis()
        ) ?: CompanyEntity(
            id = verified.companyId,
            companyCode = verified.companyCode,
            name = verified.companyName,
            logoPath = verified.companyLogo,
            companyStatus = verified.companyStatus,
            isActive = verified.companyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true)
        )
        enterpriseDao.upsertCompany(merged)
    }

    private suspend fun logAudit(actor: String, action: String, detail: String, severity: String) {
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = actor,
                action = action,
                detail = detail,
                severity = severity
            )
        )
    }
}
