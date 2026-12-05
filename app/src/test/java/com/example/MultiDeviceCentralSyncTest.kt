package com.example

import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintPriority
import com.example.data.local.ComplaintStatus
import com.example.data.local.SyncState
import com.example.data.remote.CentralBackupCrypto
import com.example.data.remote.CloudMediaCategory
import com.example.data.remote.CloudPhotoCodec
import com.example.data.remote.CloudSyncMapper
import com.example.data.remote.OperationsSyncMapper
import com.example.data.remote.RequestApprovalEvent
import com.example.data.remote.StaffRequestStatus
import com.example.data.remote.StaffRequestType
import com.example.data.remote.SyncIndicatorState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests verifying centralized multi-device synchronization primitives:
 * - Deterministic company-scoped role proof derivation & cross-company isolation
 * - Real cloud photo codec (deterministic SHA-256 media IDs, Base64 round-trip, 650 KB cap)
 * - Conflict-safe complaint merging that preserves local cached photo paths & higher workflow progress
 * - Staff operational & Early Logout request statuses, labels, and approval history serialization
 * - Strict email privacy invariant for non-Super-Admin sync indicators
 */
class MultiDeviceCentralSyncTest {

    @Test
    fun roleProof_isDeterministicAndIsolatedAcrossCompaniesAndRoles() {
        val carelonAdmin1 = CloudSyncMapper.deriveCompanyRoleProof("comp-carelon", "Carelondtss", "admin")
        val carelonAdmin2 = CloudSyncMapper.deriveCompanyRoleProof("comp-carelon", "CARELONDTSS", "ADMIN")
        val carelonSup = CloudSyncMapper.deriveCompanyRoleProof("comp-carelon", "CARELONDTSS", "SUPERVISOR")
        val betaAdmin = CloudSyncMapper.deriveCompanyRoleProof("comp-beta", "BETACORP2026", "ADMIN")

        assertEquals(48, carelonAdmin1.length)
        assertEquals(carelonAdmin1, carelonAdmin2)
        assertNotEquals(carelonAdmin1, carelonSup)
        assertNotEquals(carelonAdmin1, betaAdmin)
    }

    @Test
    fun cloudPhotoCodec_roundTripAndDeterministicMediaIdAndSizeLimit() {
        val sampleJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
            0x01, 0x01, 0x00, 0x48, 0x00, 0x48, 0x00, 0x00,
            0xFF.toByte(), 0xD9.toByte()
        )

        val id1 = CloudPhotoCodec.computeDeterministicMediaId("comp-carelon", sampleJpeg)
        val id2 = CloudPhotoCodec.computeDeterministicMediaId("comp-carelon", sampleJpeg)
        val otherCompanyId = CloudPhotoCodec.computeDeterministicMediaId("comp-beta", sampleJpeg)

        assertTrue(id1.startsWith("img-"))
        assertEquals(id1, id2)
        assertNotEquals(id1, otherCompanyId)

        val encoded = CloudPhotoCodec.encodeImageBytes(sampleJpeg).getOrThrow()
        val decoded = CloudPhotoCodec.decodeImageBytes(encoded).getOrThrow()
        assertArrayEquals(sampleJpeg, decoded)

        // Payload strictly matches Firestore rules schema
        val payload = CloudPhotoCodec.buildMediaDocumentPayload(
            mediaId = id1,
            companyId = "comp-carelon",
            category = CloudMediaCategory.INSPECTION_PHOTO,
            mimeType = "image/jpeg",
            imageBase64 = encoded,
            sizeBytes = sampleJpeg.size,
            employeeCode = "EMP101",
            employeeName = "Asha Devi",
            floorName = "Floor 3",
            uploadedByUid = "phone-d-staff",
        )
        assertEquals("comp-carelon", payload["companyId"])
        assertEquals(CloudMediaCategory.INSPECTION_PHOTO, payload["category"])
        assertEquals("image/jpeg", payload["mimeType"])
        assertEquals(sampleJpeg.size, payload["sizeBytes"])

        // Enforces 650 KB image cap
        val oversized = ByteArray(CloudPhotoCodec.MAX_IMAGE_BYTES + 1) { 1 }
        assertTrue(CloudPhotoCodec.encodeImageBytes(oversized).isFailure)
        assertTrue(CloudPhotoCodec.encodeImageBytes(ByteArray(0)).isFailure)
    }

    @Test
    fun mergeComplaint_preservesHigherWorkflowRankAndCachedPhotoPaths() {
        val local = CleaningComplaintEntity(
            id = "cmp-001",
            ticketCode = "CMP-1001",
            zoneId = "z-1",
            qrCode = "QR-1",
            building = "Tower A",
            floorName = "Floor 3",
            wing = "North",
            areaName = "Pantry",
            category = "Spill",
            description = "Coffee spill",
            priority = ComplaintPriority.HIGH,
            beforePhotoPath = "/files/cloud_media/comp-carelon_img-before.jpg",
            afterPhotoPath = "/files/cloud_media/comp-carelon_img-after.jpg",
            reportedById = "emp-1",
            reportedByCode = "EMP101",
            reportedByName = "Asha",
            status = ComplaintStatus.VERIFICATION_PENDING,
            completedAt = 1710000500000L,
            completionRemarks = "Cleaned and sanitized",
            syncStatus = SyncState.PENDING,
        )
        val staleRemote = local.copy(
            status = ComplaintStatus.IN_PROGRESS,
            beforePhotoPath = "",
            afterPhotoPath = null,
            completedAt = null,
            completionRemarks = "",
        )

        val mergedAgainstStale = OperationsSyncMapper.mergeComplaint(local, staleRemote)
        assertEquals(ComplaintStatus.VERIFICATION_PENDING, mergedAgainstStale.status)
        assertEquals("/files/cloud_media/comp-carelon_img-before.jpg", mergedAgainstStale.beforePhotoPath)
        assertEquals("/files/cloud_media/comp-carelon_img-after.jpg", mergedAgainstStale.afterPhotoPath)
        assertEquals("Cleaned and sanitized", mergedAgainstStale.completionRemarks)
        assertEquals(SyncState.SYNCED, mergedAgainstStale.syncStatus)

        // Newer remote VERIFIED status wins while keeping local cached photo files
        val verifiedRemote = local.copy(
            status = ComplaintStatus.VERIFIED,
            beforePhotoPath = null,
            afterPhotoPath = null,
            verifiedAt = 1710000900000L,
            verifiedByName = "Vikram Sharma",
        )
        val mergedAgainstVerified = OperationsSyncMapper.mergeComplaint(local, verifiedRemote)
        assertEquals(ComplaintStatus.VERIFIED, mergedAgainstVerified.status)
        assertEquals("Vikram Sharma", mergedAgainstVerified.verifiedByName)
        assertEquals("/files/cloud_media/comp-carelon_img-before.jpg", mergedAgainstVerified.beforePhotoPath)
        assertEquals("/files/cloud_media/comp-carelon_img-after.jpg", mergedAgainstVerified.afterPhotoPath)
    }

    @Test
    fun staffRequestStatusesTypesAndApprovalHistory_roundTripCleanly() {
        assertEquals(
            listOf(
                StaffRequestStatus.PENDING,
                StaffRequestStatus.APPROVED,
                StaffRequestStatus.REJECTED,
                StaffRequestStatus.CLARIFICATION_REQUIRED,
                StaffRequestStatus.CANCELLED,
            ),
            StaffRequestStatus.all
        )
        assertEquals("Early Logout Request", StaffRequestType.displayLabel(StaffRequestType.EARLY_LOGOUT))
        assertEquals("Clarification Required", StaffRequestStatus.displayLabel(StaffRequestStatus.CLARIFICATION_REQUIRED))

        val event = RequestApprovalEvent(
            action = StaffRequestStatus.APPROVED,
            actorCode = "ADM_CARELON",
            actorName = "Carelon Admin",
            actorRole = "ADMIN",
            remarks = "Approved. Early shift logout unlocked.",
            timestampMillis = 1733245000000L,
        )
        val map = OperationsSyncMapper.approvalEventToMap(event)
        val restored = OperationsSyncMapper.mapToApprovalEvent(map)
        assertEquals(event, restored)
    }

    @Test
    fun emailPrivacyAndSyncIndicatorState_enforceNonSuperAdminInvariants() {
        assertEquals("vineethkv563@gmail.com", CentralBackupCrypto.PRIMARY_SUPER_ADMIN_EMAIL_CANONICAL)
        assertTrue(CloudSyncMapper.containsEmailAddress("Synced to Vineethkv563@gmail.com"))
        assertFalse(CloudSyncMapper.containsEmailAddress("Company workspace synced"))

        assertEquals(
            SyncIndicatorState.PENDING,
            CloudSyncMapper.computeSyncIndicatorState(
                isOnline = false,
                isConnected = true,
                isSyncing = false,
                pendingCount = 2,
                hasError = false,
            )
        )
        assertEquals(
            SyncIndicatorState.SYNCED,
            CloudSyncMapper.computeSyncIndicatorState(
                isOnline = true,
                isConnected = true,
                isSyncing = false,
                pendingCount = 0,
                hasError = false,
            )
        )
    }
}
