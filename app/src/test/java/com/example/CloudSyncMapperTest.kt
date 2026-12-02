package com.example

import com.example.data.local.ShiftContactType
import com.example.data.local.StaffGender
import com.example.data.local.SupervisorDeploymentEntity
import com.example.data.local.SupervisorShiftSlot
import com.example.data.remote.CloudSyncMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncMapperTest {

    @Test
    fun supervisorAndShiftMobile_roundTripPreservesAllFields() {
        val supervisor = SupervisorDeploymentEntity(
            id = "sup-carelon-1",
            companyId = "comp-carelon",
            fullName = "Rajesh Kumar",
            roleTitle = "Floor Duty Supervisor",
            department = "Housekeeping",
            phoneNumber = "+91 9876543210",
            shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
            shiftWindow = "06:00 – 14:00",
            isActive = true,
            updatedAt = 1710000000000L,
            contactType = ShiftContactType.SUPERVISOR,
            supervisorGender = StaffGender.MALE,
            shiftName = "1st Shift",
            priorityOrder = 1,
            operationalPurpose = "Floor Operations"
        )
        val shiftMobile = SupervisorDeploymentEntity(
            id = "sm-carelon-1",
            companyId = "comp-carelon",
            fullName = "1st Shift Mobile Desk",
            roleTitle = "Official Shift Mobile",
            department = "Operations",
            phoneNumber = "+91 9876500001",
            shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
            shiftWindow = "06:00 – 14:00",
            isActive = true,
            updatedAt = 1710000005000L,
            contactType = ShiftContactType.SHIFT_MOBILE,
            supervisorGender = StaffGender.ALL,
            shiftName = "1st Shift",
            priorityOrder = 1,
            operationalPurpose = "Primary Shift Helpline"
        )

        val supMap = CloudSyncMapper.supervisorToCloudMap(supervisor)
        val restoredSup = CloudSyncMapper.cloudMapToSupervisor(supMap, "comp-carelon")
        assertNotNull(restoredSup)
        assertEquals(supervisor.id, restoredSup!!.id)
        assertEquals(supervisor.fullName, restoredSup.fullName)
        assertEquals(supervisor.phoneNumber, restoredSup.phoneNumber)
        assertEquals(ShiftContactType.SUPERVISOR, restoredSup.contactType)
        assertEquals(StaffGender.MALE, restoredSup.supervisorGender)
        assertEquals("1st Shift", restoredSup.shiftName)

        val mobileMap = CloudSyncMapper.supervisorToCloudMap(shiftMobile)
        val restoredMobile = CloudSyncMapper.cloudMapToSupervisor(mobileMap, "comp-carelon")
        assertNotNull(restoredMobile)
        assertEquals(shiftMobile.id, restoredMobile!!.id)
        assertEquals(shiftMobile.fullName, restoredMobile.fullName)
        assertEquals(shiftMobile.phoneNumber, restoredMobile.phoneNumber)
        assertEquals(ShiftContactType.SHIFT_MOBILE, restoredMobile.contactType)
        assertEquals(StaffGender.ALL, restoredMobile.supervisorGender)
        assertEquals(1, restoredMobile.priorityOrder)
    }

    @Test
    fun cloudMapToSupervisor_rejectsMissingRequiredFields() {
        val missingPhone = mapOf("id" to "sup-1", "fullName" to "Test")
        assertNull(CloudSyncMapper.cloudMapToSupervisor(missingPhone, "comp-carelon"))

        val missingName = mapOf("id" to "sup-1", "phoneNumber" to "9876543210")
        assertNull(CloudSyncMapper.cloudMapToSupervisor(missingName, "comp-carelon"))
    }

    @Test
    fun reconcileSupervisorsForCompany_deletesStaleSameCompanyRecordsAndPreservesOtherCompanies() {
        val carelonExisting1 = SupervisorDeploymentEntity(
            id = "sup-keep",
            companyId = "comp-carelon",
            fullName = "Kept Supervisor",
            roleTitle = "Supervisor",
            department = "Ops",
            phoneNumber = "+919000000001",
            shiftType = SupervisorShiftSlot.PRESENT_SHIFT,
            shiftWindow = "06:00 – 14:00",
            contactType = ShiftContactType.SUPERVISOR
        )
        val carelonStaleDeleted = carelonExisting1.copy(
            id = "sm-deleted-on-phone1",
            fullName = "Old Shift Mobile",
            contactType = ShiftContactType.SHIFT_MOBILE
        )
        val companyBOther = carelonExisting1.copy(
            id = "sup-company-b",
            companyId = "comp-beta",
            fullName = "Company B Supervisor"
        )
        val incomingFromPhone1 = listOf(
            carelonExisting1.copy(phoneNumber = "+919999999999"),
            carelonExisting1.copy(
                id = "sm-new-on-phone1",
                fullName = "New Shift Mobile",
                phoneNumber = "+919888888888",
                contactType = ShiftContactType.SHIFT_MOBILE
            )
        )

        val (toUpsert, toDelete) = CloudSyncMapper.reconcileSupervisorsForCompany(
            existingLocal = listOf(carelonExisting1, carelonStaleDeleted, companyBOther),
            incomingRemote = incomingFromPhone1,
            companyId = "comp-carelon"
        )

        assertEquals(2, toUpsert.size)
        assertEquals(listOf("sm-deleted-on-phone1"), toDelete)
        assertTrue("Other company records must not be marked for deletion", "sup-company-b" !in toDelete)
    }

    @Test
    fun normalizeCompanyCode_andSanitizeFirestoreId_stripUnsafeChars() {
        assertEquals("CARELONDTSS", CloudSyncMapper.normalizeCompanyCode(" Carelondtss "))
        assertEquals("comp-carelon", CloudSyncMapper.sanitizeFirestoreId("comp-carelon"))
        assertEquals("comp-carelon", CloudSyncMapper.sanitizeFirestoreId("   "))
    }
}
