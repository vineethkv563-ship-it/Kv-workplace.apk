package com.example

import android.app.Notification
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.OverdueShiftRecordEntity
import com.example.data.local.OverdueShiftSessionStatus
import com.example.data.local.ShiftStatus
import com.example.data.local.UserRole
import com.example.device.DpcPolicyState
import com.example.device.KvDevicePolicyController
import com.example.device.OverdueShiftMonitorEngine
import com.example.device.ShiftAutoExitEngine
import com.example.device.StaffNotificationGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoShiftExitAndOverdueMonitorTest {

    private val hostPackage = "com.aistudio.kvworkplace.mrxqzt"

    private fun sampleStaff(
        id: String = "emp-1",
        code: String = "EMP-204",
        name: String = "Ramesh Kumar",
        designation: String = "Housekeeping Executive",
        role: String = UserRole.EMPLOYEE,
        companyName: String = "Carelon"
    ): EmployeeEntity = EmployeeEntity(
        id = id,
        employeeCode = code,
        fullName = name,
        department = "Housekeeping",
        designation = designation,
        shiftName = "Morning Shift",
        shiftStartHour = 6,
        shiftStartMinute = 0,
        shiftEndHour = 15,
        shiftEndMinute = 0,
        passwordHash = "hash",
        role = role,
        companyId = "comp-carelon",
        companyName = companyName,
        buildingName = "Tower A",
        assignedFloorName = "2nd Floor",
        contactNumber = "+91 9876500204"
    )

    @Test
    fun automaticDndIsDisabledAndIncomingCallsAreAlwaysAllowedInStaffMode() {
        assertFalse(StaffNotificationGuard.AUTOMATIC_DND_ENABLED)
        assertFalse(StaffNotificationGuard.state.value.isDndSuppressionActive)
        assertTrue(StaffNotificationGuard.state.value.isIncomingCallsAlwaysAllowed)
        assertTrue(DpcPolicyState().isDndDisabledForIncomingCalls)

        val approved = setOf(hostPackage)
        listOf(
            "com.android.server.telecom",
            "com.android.phone",
            "com.google.android.dialer",
            "com.samsung.android.incallui",
            "com.samsung.android.dialer",
            "com.android.dialer",
            "com.oplus.dialer",
            "com.oneplus.dialer",
            "com.vivo.dialer"
        ).forEach { dialerPkg ->
            assertFalse(
                StaffNotificationGuard.shouldBlockNotification(
                    isStaffModeBlockingActive = true,
                    activeRole = UserRole.EMPLOYEE,
                    sourcePackage = dialerPkg,
                    hostPackage = hostPackage,
                    approvedPackages = approved
                )
            )
        }

        assertFalse(
            StaffNotificationGuard.shouldBlockNotification(
                isStaffModeBlockingActive = true,
                activeRole = UserRole.EMPLOYEE,
                sourcePackage = "com.vendor.custom.dialer",
                hostPackage = hostPackage,
                approvedPackages = approved,
                notificationCategory = Notification.CATEGORY_CALL
            )
        )

        listOf(
            "com.whatsapp",
            "com.instagram.android",
            "com.facebook.katana",
            "com.facebook.orca",
            "org.thoughtcrime.securesms"
        ).forEach { pkg ->
            assertTrue(
                StaffNotificationGuard.shouldBlockNotification(
                    isStaffModeBlockingActive = true,
                    activeRole = UserRole.EMPLOYEE,
                    sourcePackage = pkg,
                    hostPackage = hostPackage,
                    approvedPackages = approved,
                    notificationCategory = Notification.CATEGORY_MESSAGE
                )
            )
        }
    }

    @Test
    fun staffRestrictionsApplyExclusivelyToStaffRole() {
        assertTrue(KvDevicePolicyController.isRoleSubjectToStaffRestrictions(UserRole.EMPLOYEE))
        assertFalse(KvDevicePolicyController.isRoleSubjectToStaffRestrictions(UserRole.ADMIN))
        assertFalse(KvDevicePolicyController.isRoleSubjectToStaffRestrictions("SUPER_ADMIN"))
        assertFalse(KvDevicePolicyController.isRoleSubjectToStaffRestrictions(UserRole.SUPERVISOR))
        assertFalse(KvDevicePolicyController.isRoleSubjectToStaffRestrictions(null))
    }

    @Test
    fun overdueShiftMonitorDetectsOverdueStaffAndRetainsHistoryAfterLogout() {
        val staffOverdue = sampleStaff(id = "emp-overdue", code = "EMP-301", name = "Suresh Nair", designation = "Senior Staff")
        val baseTime = 1_700_000_000_000L
        val overdueEndAt = baseTime - 45 * 60_000L
        val overdueSession = AttendanceSessionEntity(
            id = "sess-overdue",
            employeeId = staffOverdue.id,
            companyId = staffOverdue.companyId,
            employeeCode = staffOverdue.employeeCode,
            employeeName = staffOverdue.fullName,
            dateKey = "2026-12-05",
            clockInAt = overdueEndAt - 9 * 3_600_000L,
            serverClockInAt = overdueEndAt - 9 * 3_600_000L,
            nineHourUnlockAt = overdueEndAt,
            status = ShiftStatus.ACTIVE
        )

        val liveOverdue = OverdueShiftMonitorEngine.detectActiveOverdueStaff(
            employees = listOf(staffOverdue),
            attendanceSessions = listOf(overdueSession),
            nowMillis = baseTime,
            companyNameFilter = "Carelon"
        )
        assertEquals(1, liveOverdue.size)
        assertEquals("EMP-301", liveOverdue.first().employeeCode)
        assertEquals(OverdueShiftSessionStatus.OVERDUE_ACTIVE, liveOverdue.first().sessionStatus)

        val initialUpserts = OverdueShiftMonitorEngine.buildUpsertsForReconciliation(
            employees = listOf(staffOverdue),
            attendanceSessions = listOf(overdueSession),
            existingRecords = emptyList(),
            nowMillis = baseTime
        )
        val persisted: OverdueShiftRecordEntity = initialUpserts.first()

        val logoutAt = baseTime + 10 * 60_000L
        val closedSession = overdueSession.copy(status = ShiftStatus.COMPLETED, clockOutAt = logoutAt)
        val resolved = OverdueShiftMonitorEngine.buildUpsertsForReconciliation(
            employees = listOf(staffOverdue),
            attendanceSessions = listOf(closedSession),
            existingRecords = listOf(persisted),
            nowMillis = logoutAt
        ).first()

        assertEquals(OverdueShiftSessionStatus.LOGGED_OUT, resolved.sessionStatus)
        assertNotNull(resolved.resolvedAt)
        assertEquals(55 * 60_000L, resolved.overdueDurationMs)
    }
}
