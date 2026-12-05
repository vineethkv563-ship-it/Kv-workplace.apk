package com.example

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AllowedAppEntity
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.ShiftStatus
import com.example.data.local.UserRole
import com.example.data.local.WorkAppKey
import com.example.device.KioskLauncherController
import com.example.device.KvDevicePolicyController
import com.example.device.ShiftAutoExitEngine
import com.example.device.StaffNotificationGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LauncherLifecycleAndReloginRobolectricTest {

    private lateinit var context: Context
    private val sampleApps = listOf(
        AllowedAppEntity(
            id = "call",
            appKey = WorkAppKey.CALL,
            displayName = "Phone",
            packageName = "com.google.android.dialer",
            description = "Official phone",
            isEnabled = true
        ),
        AllowedAppEntity(
            id = "calc",
            appKey = WorkAppKey.CALCULATOR,
            displayName = "Calculator",
            packageName = "com.google.android.calculator",
            description = "Calculator",
            isEnabled = true
        )
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StaffNotificationGuard.deactivate(context)
        KioskLauncherController.disableHomeLauncherComponent(context)
    }

    @Test
    fun firstLoginThenLogoutThenReloginReinitializesLauncherCleanly() {
        val pm = context.packageManager
        val activityComp = KioskLauncherController.launcherActivityComponent(context)
        val aliasComp = KioskLauncherController.homeAliasComponent(context)

        // --- LOGIN #1 ---
        val loginActivity1 = Robolectric.buildActivity(Activity::class.java).create().get()
        val opened1 = KioskLauncherController.openWorkLauncher(loginActivity1)
        assertTrue("First login must open WorkLauncherActivity", opened1)
        assertTrue("MainActivity should finish after opening WorkLauncherActivity", loginActivity1.isFinishing)
        assertTrue("WorkHomeAlias must be enabled on login #1", KioskLauncherController.isHomeComponentEnabled(context))
        assertNotEquals(
            "WorkLauncherActivity itself must NEVER be disabled",
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(activityComp)
        )

        val launchedIntent1 = shadowOf(loginActivity1).nextStartedActivity
        assertNotNull(launchedIntent1)
        assertEquals(WorkLauncherActivity::class.java.name, launchedIntent1.component?.className)
        assertTrue(launchedIntent1.getBooleanExtra(KioskLauncherController.EXTRA_FRESH_STAFF_LOGIN, false))
        val nonce1 = launchedIntent1.getStringExtra(KioskLauncherController.EXTRA_LAUNCH_NONCE)
        assertFalse(nonce1.isNullOrBlank())

        // Enforce Staff Mode policies on login #1
        val launcherHost1 = Robolectric.buildActivity(Activity::class.java).create().get()
        KvDevicePolicyController.enforceKioskPolicy(
            activity = launcherHost1,
            allowedApps = sampleApps,
            policy = DutyRestrictionPolicyEntity(),
            activeRole = UserRole.EMPLOYEE
        )
        assertTrue(StaffNotificationGuard.isBlockingActive(context))

        // --- LOGOUT #1 ---
        KvDevicePolicyController.releaseKioskPolicy(
            activity = launcherHost1,
            exitToLogin = false,
            switchToPersonalHome = true
        )
        assertFalse("Staff notification blocking must disarm on logout #1", StaffNotificationGuard.isBlockingActive(context))
        assertFalse("WorkHomeAlias must be disabled on logout #1", KioskLauncherController.isHomeComponentEnabled(context))
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(aliasComp)
        )
        assertNotEquals(
            "CRITICAL: WorkLauncherActivity must remain ENABLED after logout so re-login never fails",
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(activityComp)
        )
        val homeIntent1 = shadowOf(launcherHost1).nextStartedActivity
        assertNotNull("Logout must launch personal Android home launcher", homeIntent1)
        assertTrue(homeIntent1.hasCategory(Intent.CATEGORY_HOME))
        assertTrue(launcherHost1.isFinishing)

        // --- LOGIN #2 (IMMEDIATE RE-LOGIN) ---
        val loginActivity2 = Robolectric.buildActivity(Activity::class.java).create().get()
        val opened2 = KioskLauncherController.openWorkLauncher(loginActivity2)
        assertTrue("Second login after logout must open WorkLauncherActivity cleanly", opened2)
        assertTrue("WorkHomeAlias must re-enable cleanly on login #2", KioskLauncherController.isHomeComponentEnabled(context))
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(aliasComp)
        )

        val launchedIntent2 = shadowOf(loginActivity2).nextStartedActivity
        assertNotNull(launchedIntent2)
        assertEquals(WorkLauncherActivity::class.java.name, launchedIntent2.component?.className)
        assertTrue(launchedIntent2.getBooleanExtra(KioskLauncherController.EXTRA_FRESH_STAFF_LOGIN, false))
        val nonce2 = launchedIntent2.getStringExtra(KioskLauncherController.EXTRA_LAUNCH_NONCE)
        assertFalse(nonce2.isNullOrBlank())
        assertNotEquals("Each re-login must generate a unique launch nonce for full reinitialization", nonce1, nonce2)

        // Re-enforce Staff Mode policies on login #2
        val launcherHost2 = Robolectric.buildActivity(Activity::class.java).create().get()
        KvDevicePolicyController.enforceKioskPolicy(
            activity = launcherHost2,
            allowedApps = sampleApps,
            policy = DutyRestrictionPolicyEntity(),
            activeRole = UserRole.EMPLOYEE
        )
        assertTrue("Staff notification blocking must re-arm on login #2", StaffNotificationGuard.isBlockingActive(context))
    }

    @Test
    fun multipleConsecutiveLoginLogoutCyclesStayConsistentWithoutRestart() {
        val seenNonces = mutableSetOf<String>()
        val pm = context.packageManager
        val activityComp = KioskLauncherController.launcherActivityComponent(context)

        repeat(5) { cycle ->
            val mainAct = Robolectric.buildActivity(Activity::class.java).create().get()
            assertTrue("Cycle $cycle login should open launcher", KioskLauncherController.openWorkLauncher(mainAct))
            assertTrue("Cycle $cycle WorkHomeAlias should be enabled", KioskLauncherController.isHomeComponentEnabled(context))

            val intent = shadowOf(mainAct).nextStartedActivity
            val nonce = intent.getStringExtra(KioskLauncherController.EXTRA_LAUNCH_NONCE).orEmpty()
            assertTrue("Cycle $cycle nonce must be unique", seenNonces.add(nonce))

            val workAct = Robolectric.buildActivity(Activity::class.java).create().get()
            KvDevicePolicyController.enforceKioskPolicy(
                activity = workAct,
                allowedApps = sampleApps,
                policy = DutyRestrictionPolicyEntity(),
                activeRole = UserRole.EMPLOYEE
            )
            assertTrue("Cycle $cycle notification guard should be armed", StaffNotificationGuard.isBlockingActive(context))

            KvDevicePolicyController.releaseKioskPolicy(
                activity = workAct,
                exitToLogin = false,
                switchToPersonalHome = true
            )
            assertFalse("Cycle $cycle notification guard should be disarmed", StaffNotificationGuard.isBlockingActive(context))
            assertFalse("Cycle $cycle WorkHomeAlias should be disabled", KioskLauncherController.isHomeComponentEnabled(context))
            assertNotEquals(
                "Cycle $cycle WorkLauncherActivity must never be disabled",
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                pm.getComponentEnabledSetting(activityComp)
            )
        }
        assertEquals(5, seenNonces.size)
    }

    @Test
    fun upgradeSelfHealsPreviouslyDisabledWorkLauncherActivity() {
        val pm = context.packageManager
        val activityComp = KioskLauncherController.launcherActivityComponent(context)

        // Simulate a phone upgrading from an earlier build that disabled WorkLauncherActivity itself
        pm.setComponentEnabledSetting(
            activityComp,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(activityComp)
        )

        val mainAct = Robolectric.buildActivity(Activity::class.java).create().get()
        assertTrue(KioskLauncherController.openWorkLauncher(mainAct))
        assertEquals(
            "openWorkLauncher must self-heal WorkLauncherActivity to ENABLED",
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(activityComp)
        )
        assertTrue(KioskLauncherController.isHomeComponentEnabled(context))
    }

    @Test
    fun automaticShiftExitRestoresPersonalLauncherAndNextShiftLoginWorksCleanly() {
        val emp = EmployeeEntity(
            id = "emp-shift-1",
            employeeCode = "EMP-501",
            fullName = "Vikram Patel",
            department = "Housekeeping",
            designation = "Executive",
            shiftName = "Morning Shift",
            shiftStartHour = 6,
            shiftStartMinute = 0,
            shiftEndHour = 15,
            shiftEndMinute = 0,
            passwordHash = "hash",
            role = UserRole.EMPLOYEE
        )
        val clockInMs = 1_700_000_000_000L
        val shiftDurationMs = 9L * 3_600_000L
        val shiftEndMs = clockInMs + shiftDurationMs
        val session = AttendanceSessionEntity(
            id = "sess-auto-cycle",
            employeeId = emp.id,
            companyId = emp.companyId,
            employeeCode = emp.employeeCode,
            employeeName = emp.fullName,
            dateKey = "2026-12-05",
            clockInAt = clockInMs,
            serverClockInAt = clockInMs,
            nineHourUnlockAt = shiftEndMs,
            clockInElapsedRealtimeMs = 10_000L,
            configuredShiftDurationMinutes = 540,
            status = ShiftStatus.ACTIVE
        )

        // Shift active -> launcher armed
        KioskLauncherController.enableHomeLauncherComponent(context)
        StaffNotificationGuard.activateForStaffMode(context, UserRole.EMPLOYEE, listOf(context.packageName), true)
        assertTrue(KioskLauncherController.isHomeComponentEnabled(context))
        assertTrue(StaffNotificationGuard.isBlockingActive(context))

        // Shift ends -> automatic exit triggers
        val eval = ShiftAutoExitEngine.evaluateAutoExit(
            session = session,
            employee = emp,
            policy = DutyRestrictionPolicyEntity(blockClockTampering = true),
            nowWallMs = shiftEndMs + 2 * 60_000L,
            nowElapsedRealtimeMs = 10_000L + shiftDurationMs + 2 * 60_000L
        )
        assertTrue(eval.shouldAutoExit)

        KvDevicePolicyController.releaseDeviceOwnerPolicyFromBackground(
            context = context,
            switchToPersonalHome = true
        )
        assertFalse(KioskLauncherController.isHomeComponentEnabled(context))
        assertFalse(StaffNotificationGuard.isBlockingActive(context))

        // Next shift login -> launcher activates cleanly again
        val nextShiftMain = Robolectric.buildActivity(Activity::class.java).create().get()
        assertTrue(KioskLauncherController.openWorkLauncher(nextShiftMain))
        assertTrue(KioskLauncherController.isHomeComponentEnabled(context))
    }

    @Test
    fun adminAndSuperAdminSessionsNeverActivateStaffRestrictionsOrHomeAlias() {
        val adminAct = Robolectric.buildActivity(Activity::class.java).create().get()
        KvDevicePolicyController.enforceKioskPolicy(
            activity = adminAct,
            allowedApps = sampleApps,
            policy = DutyRestrictionPolicyEntity(),
            activeRole = UserRole.ADMIN
        )
        assertFalse(StaffNotificationGuard.isBlockingActive(context))
        assertFalse(KioskLauncherController.isHomeComponentEnabled(context))

        KvDevicePolicyController.enforceKioskPolicy(
            activity = adminAct,
            allowedApps = sampleApps,
            policy = DutyRestrictionPolicyEntity(),
            activeRole = "SUPER_ADMIN"
        )
        assertFalse(StaffNotificationGuard.isBlockingActive(context))
        assertFalse(KioskLauncherController.isHomeComponentEnabled(context))
    }
}
