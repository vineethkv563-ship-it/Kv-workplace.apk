package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.officeOsDataStore by preferencesDataStore(name = "office_os_secure_vault")

data class SessionPreferences(
    val activeUserId: String? = null,
    val activeEmployeeCode: String? = null,
    val activeRole: String? = null,
    val authToken: String? = null,
    val savedStaffUserId: String? = null,
    val savedStaffEmployeeCode: String? = null,
    val savedStaffPassword: String? = null,
    val isShiftSessionActive: Boolean = false,
    val serverBaseUrl: String = DEFAULT_SERVER_URL,
    val privacyConsentAccepted: Boolean = false,
    val privacyConsentTimestamp: Long? = null,
    val lastSyncTimestamp: Long? = null,
    val lastSyncMessage: String = "Offline-first Room queue active",
    // Verified Multi-Tenant Company Identity (Encrypted via Android Keystore AES-256-GCM)
    val verifiedCompanyId: String? = null,
    val verifiedCompanyCode: String? = null,
    val verifiedCompanyName: String? = null,
    val verifiedCompanyLogo: String? = null,
    val verifiedCompanyStatus: String? = null,
    val companyVerifiedAt: Long? = null,
    val deviceFingerprint: String? = null,
    // Persistent Duty Hours Lock Checkpoint (Survives Reboot & Offline Periods)
    val dutyLockActive: Boolean = false,
    val dutyShiftId: String? = null,
    val dutyShiftDurationMinutes: Int = 540,
    val dutyLockLastCheckpointWallMs: Long = 0L,
    val dutyLockRebootCount: Int = 0
) {
    val hasSavedStaffCredentials: Boolean
        get() = !savedStaffUserId.isNullOrBlank() && !savedStaffEmployeeCode.isNullOrBlank()

    val hasVerifiedActiveCompany: Boolean
        get() = !verifiedCompanyId.isNullOrBlank() &&
            !verifiedCompanyCode.isNullOrBlank() &&
            !verifiedCompanyName.isNullOrBlank() &&
            verifiedCompanyStatus.equals(CompanyStatus.ACTIVE, ignoreCase = true)

    companion object {
        val DEFAULT_SERVER_URL: String
            get() = if (com.example.BuildConfig.DEBUG) "http://10.0.2.2:4000/" else ""
    }
}

/**
 * Hardware-backed Android Keystore AES-256-GCM encrypted preferences vault.
 * Secures active tokens, saved staff credentials, and BYOD privacy consent proofs.
 */
class SecureVault(private val context: Context) {

    private companion object {
        const val KEY_ALIAS = "office_os_aes_gcm_master_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val SALT = "OfficeOS::BYOD::2026::EnterpriseSalt"

        val KEY_USER_ID = stringPreferencesKey("enc_user_id")
        val KEY_EMP_CODE = stringPreferencesKey("enc_emp_code")
        val KEY_ROLE = stringPreferencesKey("enc_role")
        val KEY_TOKEN = stringPreferencesKey("enc_auth_token")
        val KEY_SAVED_STAFF_USER_ID = stringPreferencesKey("enc_saved_staff_user_id")
        val KEY_SAVED_STAFF_CODE = stringPreferencesKey("enc_saved_staff_code")
        val KEY_SAVED_STAFF_PASSWORD = stringPreferencesKey("enc_saved_staff_password")
        val KEY_SHIFT_ACTIVE = booleanPreferencesKey("shift_session_active")
        val KEY_SERVER_URL = stringPreferencesKey("server_base_url")
        val KEY_CONSENT_ACCEPTED = booleanPreferencesKey("privacy_consent_accepted")
        val KEY_CONSENT_TS = longPreferencesKey("privacy_consent_ts")
        val KEY_LAST_SYNC_TS = longPreferencesKey("last_sync_ts")
        val KEY_LAST_SYNC_MSG = stringPreferencesKey("last_sync_msg")
        val KEY_COMPANY_ID = stringPreferencesKey("enc_verified_company_id")
        val KEY_COMPANY_CODE = stringPreferencesKey("enc_verified_company_code")
        val KEY_COMPANY_NAME = stringPreferencesKey("enc_verified_company_name")
        val KEY_COMPANY_LOGO = stringPreferencesKey("enc_verified_company_logo")
        val KEY_COMPANY_STATUS = stringPreferencesKey("enc_verified_company_status")
        val KEY_COMPANY_VERIFIED_AT = longPreferencesKey("verified_company_at")
        val KEY_DEVICE_FINGERPRINT = stringPreferencesKey("enc_device_fingerprint")
        val KEY_DUTY_LOCK_ACTIVE = booleanPreferencesKey("duty_lock_active")
        val KEY_DUTY_SHIFT_ID = stringPreferencesKey("enc_duty_shift_id")
        val KEY_DUTY_DURATION_MIN = longPreferencesKey("duty_shift_duration_min")
        val KEY_DUTY_CHECKPOINT_WALL = longPreferencesKey("duty_checkpoint_wall")
        val KEY_DUTY_REBOOT_COUNT = longPreferencesKey("duty_reboot_count")
    }

    val preferencesFlow: Flow<SessionPreferences> = context.officeOsDataStore.data.map { prefs ->
        SessionPreferences(
            activeUserId = prefs[KEY_USER_ID]?.let { decryptSafe(it) },
            activeEmployeeCode = prefs[KEY_EMP_CODE]?.let { decryptSafe(it) },
            activeRole = prefs[KEY_ROLE]?.let { decryptSafe(it) },
            authToken = prefs[KEY_TOKEN]?.let { decryptSafe(it) },
            savedStaffUserId = prefs[KEY_SAVED_STAFF_USER_ID]?.let { decryptSafe(it) },
            savedStaffEmployeeCode = prefs[KEY_SAVED_STAFF_CODE]?.let { decryptSafe(it) },
            savedStaffPassword = prefs[KEY_SAVED_STAFF_PASSWORD]?.let { decryptSafe(it) },
            isShiftSessionActive = prefs[KEY_SHIFT_ACTIVE] ?: false,
            serverBaseUrl = prefs[KEY_SERVER_URL] ?: SessionPreferences.DEFAULT_SERVER_URL,
            privacyConsentAccepted = prefs[KEY_CONSENT_ACCEPTED] ?: false,
            privacyConsentTimestamp = prefs[KEY_CONSENT_TS],
            lastSyncTimestamp = prefs[KEY_LAST_SYNC_TS],
            lastSyncMessage = prefs[KEY_LAST_SYNC_MSG] ?: "Offline-first Room queue active",
            verifiedCompanyId = prefs[KEY_COMPANY_ID]?.let { decryptSafe(it) },
            verifiedCompanyCode = prefs[KEY_COMPANY_CODE]?.let { decryptSafe(it) },
            verifiedCompanyName = prefs[KEY_COMPANY_NAME]?.let { decryptSafe(it) },
            verifiedCompanyLogo = prefs[KEY_COMPANY_LOGO]?.let { decryptSafe(it) },
            verifiedCompanyStatus = prefs[KEY_COMPANY_STATUS]?.let { decryptSafe(it) },
            companyVerifiedAt = prefs[KEY_COMPANY_VERIFIED_AT],
            deviceFingerprint = prefs[KEY_DEVICE_FINGERPRINT]?.let { decryptSafe(it) },
            dutyLockActive = prefs[KEY_DUTY_LOCK_ACTIVE] ?: false,
            dutyShiftId = prefs[KEY_DUTY_SHIFT_ID]?.let { decryptSafe(it) },
            dutyShiftDurationMinutes = (prefs[KEY_DUTY_DURATION_MIN] ?: 540L).toInt(),
            dutyLockLastCheckpointWallMs = prefs[KEY_DUTY_CHECKPOINT_WALL] ?: 0L,
            dutyLockRebootCount = (prefs[KEY_DUTY_REBOOT_COUNT] ?: 0L).toInt()
        )
    }

    suspend fun getSnapshot(): SessionPreferences = preferencesFlow.first()

    suspend fun saveSession(
        userId: String,
        employeeCode: String,
        role: String,
        token: String,
        shiftActive: Boolean = false
    ) {
        context.officeOsDataStore.edit { prefs ->
            prefs[KEY_USER_ID] = encryptSafe(userId)
            prefs[KEY_EMP_CODE] = encryptSafe(employeeCode)
            prefs[KEY_ROLE] = encryptSafe(role)
            prefs[KEY_TOKEN] = encryptSafe(token)
            prefs[KEY_SHIFT_ACTIVE] = shiftActive
        }
    }

    suspend fun saveEnrolledStaffCredentials(
        userId: String,
        employeeCode: String,
        rawPassword: String
    ) {
        context.officeOsDataStore.edit { prefs ->
            prefs[KEY_SAVED_STAFF_USER_ID] = encryptSafe(userId)
            prefs[KEY_SAVED_STAFF_CODE] = encryptSafe(employeeCode)
            prefs[KEY_SAVED_STAFF_PASSWORD] = encryptSafe(rawPassword)
        }
    }

    suspend fun clearEnrolledStaffCredentials() {
        context.officeOsDataStore.edit { prefs ->
            prefs.remove(KEY_SAVED_STAFF_USER_ID)
            prefs.remove(KEY_SAVED_STAFF_CODE)
            prefs.remove(KEY_SAVED_STAFF_PASSWORD)
        }
    }

    suspend fun clearSession() {
        context.officeOsDataStore.edit { prefs ->
            prefs.remove(KEY_USER_ID)
            prefs.remove(KEY_EMP_CODE)
            prefs.remove(KEY_ROLE)
            prefs.remove(KEY_TOKEN)
            prefs[KEY_SHIFT_ACTIVE] = false
            prefs[KEY_DUTY_LOCK_ACTIVE] = false
            prefs.remove(KEY_DUTY_SHIFT_ID)
        }
    }

    suspend fun saveDutyLockCheckpoint(
        active: Boolean,
        shiftId: String?,
        durationMinutes: Int = 540,
        wallCheckpointMs: Long = System.currentTimeMillis()
    ) {
        context.officeOsDataStore.edit { prefs ->
            prefs[KEY_DUTY_LOCK_ACTIVE] = active
            if (active && !shiftId.isNullOrBlank()) {
                prefs[KEY_DUTY_SHIFT_ID] = encryptSafe(shiftId)
                prefs[KEY_DUTY_DURATION_MIN] = durationMinutes.toLong()
                prefs[KEY_DUTY_CHECKPOINT_WALL] = wallCheckpointMs
            } else {
                prefs.remove(KEY_DUTY_SHIFT_ID)
                prefs[KEY_DUTY_REBOOT_COUNT] = 0L
            }
        }
    }

    suspend fun incrementDutyRebootCount(wallNowMs: Long = System.currentTimeMillis()): Int {
        var nextCount = 1
        context.officeOsDataStore.edit { prefs ->
            val current = (prefs[KEY_DUTY_REBOOT_COUNT] ?: 0L).toInt()
            nextCount = current + 1
            prefs[KEY_DUTY_REBOOT_COUNT] = nextCount.toLong()
            prefs[KEY_DUTY_CHECKPOINT_WALL] = wallNowMs
        }
        return nextCount
    }

    suspend fun updateServerUrl(url: String) {
        val normalized = url.trim().let {
            if (it.endsWith("/")) it else "$it/"
        }
        context.officeOsDataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = normalized
        }
    }

    suspend fun recordPrivacyConsent(acceptedAt: Long = System.currentTimeMillis()) {
        context.officeOsDataStore.edit { prefs ->
            prefs[KEY_CONSENT_ACCEPTED] = true
            prefs[KEY_CONSENT_TS] = acceptedAt
        }
    }

    suspend fun recordSyncOutcome(timestamp: Long, message: String) {
        context.officeOsDataStore.edit { prefs ->
            prefs[KEY_LAST_SYNC_TS] = timestamp
            prefs[KEY_LAST_SYNC_MSG] = message
        }
    }

    suspend fun saveVerifiedCompany(
        companyId: String,
        companyCode: String,
        companyName: String,
        companyLogo: String = "",
        companyStatus: String = CompanyStatus.ACTIVE,
        deviceFingerprint: String? = null,
        verifiedAt: Long = System.currentTimeMillis()
    ) {
        context.officeOsDataStore.edit { prefs ->
            prefs[KEY_COMPANY_ID] = encryptSafe(companyId)
            prefs[KEY_COMPANY_CODE] = encryptSafe(companyCode.trim().uppercase())
            prefs[KEY_COMPANY_NAME] = encryptSafe(companyName.trim())
            prefs[KEY_COMPANY_LOGO] = encryptSafe(companyLogo.trim())
            prefs[KEY_COMPANY_STATUS] = encryptSafe(companyStatus.trim().uppercase())
            prefs[KEY_COMPANY_VERIFIED_AT] = verifiedAt
            if (!deviceFingerprint.isNullOrBlank()) {
                prefs[KEY_DEVICE_FINGERPRINT] = encryptSafe(deviceFingerprint)
            }
        }
    }

    suspend fun clearVerifiedCompany() {
        context.officeOsDataStore.edit { prefs ->
            prefs.remove(KEY_COMPANY_ID)
            prefs.remove(KEY_COMPANY_CODE)
            prefs.remove(KEY_COMPANY_NAME)
            prefs.remove(KEY_COMPANY_LOGO)
            prefs.remove(KEY_COMPANY_STATUS)
            prefs.remove(KEY_COMPANY_VERIFIED_AT)
        }
    }

    suspend fun getOrCreateDeviceFingerprint(): String {
        val current = getSnapshot().deviceFingerprint
        if (!current.isNullOrBlank()) return current
        val created = "DEV-${java.util.UUID.randomUUID().toString().uppercase().take(12)}"
        context.officeOsDataStore.edit { prefs ->
            prefs[KEY_DEVICE_FINGERPRINT] = encryptSafe(created)
        }
        return created
    }

    fun isKeystoreHardwareAvailable(): Boolean {
        return runCatching { getOrCreateSecretKey() != null }.getOrDefault(false)
    }

    fun hashPassword(rawPassword: String): String = hashPasswordPbkdf2(rawPassword)

    fun hashPasswordLegacySha256(rawPassword: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest("$SALT::$rawPassword".toByteArray(Charsets.UTF_8))
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    fun hashPasswordPbkdf2(rawPassword: String): String {
        val saltBytes = ByteArray(16)
        java.security.SecureRandom().nextBytes(saltBytes)
        val iterations = 120_000
        val derived = derivePbkdf2(rawPassword, saltBytes, iterations)
        val saltHex = saltBytes.joinToString("") { "%02x".format(it) }
        val hashHex = derived.joinToString("") { "%02x".format(it) }
        return "PBKDF2$$iterations$$saltHex$$hashHex"
    }

    fun verifyPasswordHash(rawPassword: String, storedHash: String): Boolean {
        if (storedHash.isBlank()) return false
        if (storedHash.startsWith("PBKDF2$")) {
            val parts = storedHash.split("$")
            if (parts.size != 4) return false
            val iterations = parts[1].toIntOrNull() ?: return false
            val saltBytes = hexToBytes(parts[2]) ?: return false
            val expectedBytes = hexToBytes(parts[3]) ?: return false
            val actualBytes = derivePbkdf2(rawPassword, saltBytes, iterations)
            return MessageDigest.isEqual(actualBytes, expectedBytes)
        }
        // Backward compatibility for legacy SHA-256 hashes
        val legacyExpected = hashPasswordLegacySha256(rawPassword)
        return MessageDigest.isEqual(
            legacyExpected.toByteArray(Charsets.UTF_8),
            storedHash.toByteArray(Charsets.UTF_8)
        )
    }

    private fun derivePbkdf2(rawPassword: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = javax.crypto.spec.PBEKeySpec(rawPassword.toCharArray(), salt, iterations, 256)
        val factory = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        return runCatching {
            ByteArray(hex.length / 2) { idx ->
                hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }

    private fun getOrCreateSecretKey(): SecretKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        }.getOrNull()
    }

    private fun encryptSafe(plainText: String): String {
        val secretKey = getOrCreateSecretKey() ?: return "PLAIN:$plainText"
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + cipherText.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(cipherText, 0, combined, iv.size, cipherText.size)
            "GCM:" + Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault("PLAIN:$plainText")
    }

    private fun decryptSafe(stored: String): String? {
        if (stored.startsWith("PLAIN:")) return stored.removePrefix("PLAIN:")
        if (!stored.startsWith("GCM:")) return stored
        val secretKey = getOrCreateSecretKey() ?: return null
        return runCatching {
            val combined = Base64.decode(stored.removePrefix("GCM:"), Base64.NO_WRAP)
            if (combined.size < 13) return null
            val iv = combined.copyOfRange(0, 12)
            val cipherText = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }.getOrNull()
    }
}
