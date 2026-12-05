package com.example

import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.ShiftStatus
import com.example.data.remote.CentralBackupCrypto
import com.example.data.remote.CloudSyncMapper
import com.example.data.remote.CloudSyncStatusUiState
import com.example.data.remote.SyncIndicatorState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CentralBackupAndSyncTest {

    @Test
    fun backupChecksumIsDeterministicAndDetectsTampering() {
        val sups = listOf(mapOf("id" to "sup-1", "fullName" to "Rajesh", "phoneNumber" to "9876540101"))
        val dir = listOf(mapOf("id" to "emp-1", "employeeCode" to "EMP-101", "fullName" to "Aarav"))
        val att = listOf(mapOf("id" to "att-1", "employeeCode" to "EMP-101", "status" to "ACTIVE"))
        val theme = mapOf("activeMode" to "DUTY", "festivalThemeKey" to "DEFAULT")
        val geo = mapOf("siteId" to "site-1", "radiusMeters" to 250.0)

        val hash1 = CentralBackupCrypto.computeSnapshotSha256(
            companyId = "comp-carelon",
            companyCode = "CARELONDTSS",
            supervisorsPayload = sups,
            directoryPayload = dir,
            attendancePayload = att,
            themePayload = theme,
            geofencePayload = geo
        )
        val hash2 = CentralBackupCrypto.computeSnapshotSha256(
            companyId = "comp-carelon",
            companyCode = "CARELONDTSS",
            supervisorsPayload = sups,
            directoryPayload = dir,
            attendancePayload = att,
            themePayload = theme,
            geofencePayload = geo
        )

        assertEquals(64, hash1.length)
        assertEquals(hash1, hash2)
        assertTrue(
            CentralBackupCrypto.verifySnapshotChecksum(
                expectedSha256 = hash1,
                companyId = "comp-carelon",
                companyCode = "CARELONDTSS",
                supervisorsPayload = sups,
                directoryPayload = dir,
                attendancePayload = att,
                themePayload = theme,
                geofencePayload = geo
            )
        )

        // Tamper with a single record -> verification MUST fail
        val tamperedDir = listOf(mapOf("id" to "emp-1", "employeeCode" to "EMP-101", "fullName" to "Tampered"))
        assertFalse(
            CentralBackupCrypto.verifySnapshotChecksum(
                expectedSha256 = hash1,
                companyId = "comp-carelon",
                companyCode = "CARELONDTSS",
                supervisorsPayload = sups,
                directoryPayload = tamperedDir,
                attendancePayload = att,
                themePayload = theme,
                geofencePayload = geo
            )
        )
    }

    @Test
    fun attendanceMergeDeduplicatesAndKeepsMostProgressedLifecycleAcrossPhones() {
        val localPhoneA = listOf(
            AttendanceSessionEntity(
                id = "sess-1",
                companyId = "comp-carelon",
                employeeId = "emp-1",
                employeeCode = "EMP-101",
                employeeName = "Aarav",
                dateKey = "2026-12-03",
                clockInAt = 1_000L,
                status = ShiftStatus.ACTIVE,
                breakMinutes = 0,
                clockInLat = 17.4483,
                clockInLng = 78.3915
            )
        )
        val remotePhoneB = listOf(
            AttendanceSessionEntity(
                id = "sess-1",
                companyId = "comp-carelon",
                employeeId = "emp-1",
                employeeCode = "EMP-101",
                employeeName = "Aarav",
                dateKey = "2026-12-03",
                clockInAt = 1_000L,
                clockOutAt = 33_400_000L,
                status = ShiftStatus.COMPLETED,
                breakMinutes = 30
            ),
            AttendanceSessionEntity(
                id = "sess-2",
                companyId = "comp-carelon",
                employeeId = "emp-2",
                employeeCode = "EMP-102",
                employeeName = "Meera",
                dateKey = "2026-12-03",
                clockInAt = 2_000L,
                status = ShiftStatus.ACTIVE
            ),
            // Different company record MUST be filtered out for multi-tenant isolation
            AttendanceSessionEntity(
                id = "sess-other",
                companyId = "comp-other",
                employeeId = "emp-9",
                employeeCode = "OTH-9",
                employeeName = "Other Co",
                dateKey = "2026-12-03",
                clockInAt = 3_000L,
                status = ShiftStatus.ACTIVE
            )
        )

        val merged = CloudSyncMapper.mergeAttendanceRecords(localPhoneA, remotePhoneB, "comp-carelon")
        assertEquals(2, merged.size)
        val s1 = merged.first { it.id == "sess-1" }
        assertEquals(ShiftStatus.COMPLETED, s1.status)
        assertEquals(30, s1.breakMinutes)
        assertEquals(33_400_000L, s1.clockOutAt)
        // Local GPS telemetry preserved when merging
        assertEquals(17.4483, s1.clockInLat ?: 0.0, 0.0001)
    }

    @Test
    fun syncIndicatorResolvesAllFiveStatesDeterministically() {
        assertEquals(
            SyncIndicatorState.OFFLINE,
            CloudSyncMapper.computeSyncIndicatorState(
                isOnline = false, isConnected = true, isSyncing = false, pendingCount = 0, hasError = false
            )
        )
        assertEquals(
            SyncIndicatorState.PENDING,
            CloudSyncMapper.computeSyncIndicatorState(
                isOnline = false, isConnected = true, isSyncing = false, pendingCount = 2, hasError = false
            )
        )
        assertEquals(
            SyncIndicatorState.SYNCING,
            CloudSyncMapper.computeSyncIndicatorState(
                isOnline = true, isConnected = true, isSyncing = true, pendingCount = 1, hasError = false
            )
        )
        assertEquals(
            SyncIndicatorState.FAILED,
            CloudSyncMapper.computeSyncIndicatorState(
                isOnline = true, isConnected = true, isSyncing = false, pendingCount = 0, hasError = true
            )
        )
        assertEquals(
            SyncIndicatorState.SYNCED,
            CloudSyncMapper.computeSyncIndicatorState(
                isOnline = true, isConnected = true, isSyncing = false, pendingCount = 0, hasError = false
            )
        )
    }

    @Test
    fun defaultCloudSyncStatusNeverLeaksEmailAddress() {
        val defaultState = CloudSyncStatusUiState()
        assertFalse(CloudSyncMapper.containsEmailAddress(defaultState.statusSummary))
        assertFalse(defaultState.statusSummary.contains("vineethkv563", ignoreCase = true))
        assertTrue(CloudSyncMapper.containsEmailAddress("Vineethkv563@gmail.com"))
    }

    @Test
    fun superAdminEmailTransferRequiresVerifiedSuperAdminPasswordAndConfirmation() {
        val primary = CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_DISPLAY

        // Non-Super Admin email is rejected
        val nonSuper = CentralBackupCrypto.validateSuperAdminEmailTransfer(
            activeVerifiedCloudEmail = "regularadmin@company.com",
            configuredSuperAdminEmail = primary,
            currentEmailInput = primary,
            passwordVerified = true,
            newEmailInput = "newsuper@company.com",
            confirmNewEmailInput = "newsuper@company.com"
        )
        assertTrue(nonSuper.isFailure)

        // Wrong password is rejected
        val wrongPass = CentralBackupCrypto.validateSuperAdminEmailTransfer(
            activeVerifiedCloudEmail = "vineethkv563@gmail.com",
            configuredSuperAdminEmail = primary,
            currentEmailInput = primary,
            passwordVerified = false,
            newEmailInput = "newsuper@company.com",
            confirmNewEmailInput = "newsuper@company.com"
        )
        assertTrue(wrongPass.isFailure)

        // Mismatched confirmation is rejected
        val mismatch = CentralBackupCrypto.validateSuperAdminEmailTransfer(
            activeVerifiedCloudEmail = "vineethkv563@gmail.com",
            configuredSuperAdminEmail = primary,
            currentEmailInput = primary,
            passwordVerified = true,
            newEmailInput = "newsuper@company.com",
            confirmNewEmailInput = "typo@company.com"
        )
        assertTrue(mismatch.isFailure)

        // Valid verified Super Admin with matching password and confirmation succeeds
        val success = CentralBackupCrypto.validateSuperAdminEmailTransfer(
            activeVerifiedCloudEmail = "vineethkv563@gmail.com",
            configuredSuperAdminEmail = primary,
            currentEmailInput = "Vineethkv563@gmail.com",
            passwordVerified = true,
            newEmailInput = "BackupOwner@Company.com",
            confirmNewEmailInput = "backupowner@company.com"
        )
        assertTrue(success.isSuccess)
        assertEquals("backupowner@company.com", success.getOrNull())
    }
}
