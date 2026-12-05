package com.example

import com.example.data.local.AllowedAppEntity
import com.example.data.local.UserRole
import com.example.data.local.WorkAppKey
import com.example.device.KvDevicePolicyController
import com.example.device.StaffNotificationGuard
import com.example.ui.components.StaffGlobalSearchEngine
import com.example.ui.components.StaffSearchCategory
import com.example.ui.components.StaffSearchTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffSearchAndNotificationGuardTest {

    private val hostPackage = "com.example.kvworkplace"
    private val sampleAllowedApps = listOf(
        AllowedAppEntity(
            id = "app-call",
            appKey = WorkAppKey.CALL,
            displayName = "Phone",
            packageName = "com.google.android.dialer",
            category = "Communication",
            description = "Official work calling",
            isEnabled = true
        ),
        AllowedAppEntity(
            id = "app-calc",
            appKey = WorkAppKey.CALCULATOR,
            displayName = "Calculator",
            packageName = "com.google.android.calculator",
            category = "Utility",
            description = "Work calculations",
            isEnabled = true
        ),
        AllowedAppEntity(
            id = "app-browser",
            appKey = WorkAppKey.BROWSER,
            displayName = "Browser",
            packageName = "com.android.chrome",
            category = "Web",
            description = "Disabled web browser",
            isEnabled = false
        )
    )

    @Test
    fun staffModeBlocksSocialMediaAndUnauthorizedThirdPartyNotifications() {
        val approved = setOf(hostPackage, "com.google.android.calculator")
        val unauthorizedPackages = listOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "com.instagram.android",
            "com.instagram.barcelona",
            "com.facebook.katana",
            "com.facebook.lite",
            "com.facebook.orca",
            "org.telegram.messenger",
            "com.snapchat.android",
            "com.google.android.youtube",
            "com.random.unauthorized.chat"
        )

        unauthorizedPackages.forEach { pkg ->
            assertTrue(
                "Expected Staff Mode to block notifications from $pkg",
                StaffNotificationGuard.shouldBlockNotification(
                    isStaffModeBlockingActive = true,
                    activeRole = UserRole.EMPLOYEE,
                    sourcePackage = pkg,
                    hostPackage = hostPackage,
                    approvedPackages = approved
                )
            )
        }
    }

    @Test
    fun staffModeAllowsHostAppEmergencyTelecomAndAdminApprovedApps() {
        val approved = setOf(hostPackage, "com.google.android.calculator", "com.company.customwork")

        assertFalse(
            StaffNotificationGuard.shouldBlockNotification(
                isStaffModeBlockingActive = true,
                activeRole = UserRole.EMPLOYEE,
                sourcePackage = hostPackage,
                hostPackage = hostPackage,
                approvedPackages = approved
            )
        )
        assertFalse(
            StaffNotificationGuard.shouldBlockNotification(
                isStaffModeBlockingActive = true,
                activeRole = UserRole.EMPLOYEE,
                sourcePackage = "com.android.server.telecom",
                hostPackage = hostPackage,
                approvedPackages = approved
            )
        )
        assertFalse(
            StaffNotificationGuard.shouldBlockNotification(
                isStaffModeBlockingActive = true,
                activeRole = UserRole.EMPLOYEE,
                sourcePackage = "com.company.customwork",
                hostPackage = hostPackage,
                approvedPackages = approved
            )
        )
    }

    @Test
    fun adminSuperAdminSupervisorAndLoggedOutAreNeverBlocked() {
        val nonStaffRoles = listOf(
            UserRole.ADMIN,
            "SUPER_ADMIN",
            UserRole.SUPERVISOR,
            null,
            ""
        )

        nonStaffRoles.forEach { role ->
            assertFalse(
                "Role $role must NEVER have WhatsApp blocked by Staff Mode guard",
                StaffNotificationGuard.shouldBlockNotification(
                    isStaffModeBlockingActive = true,
                    activeRole = role,
                    sourcePackage = "com.whatsapp",
                    hostPackage = hostPackage,
                    approvedPackages = setOf(hostPackage)
                )
            )
        }

        // Also never block when Staff Mode blocking flag is inactive (e.g., Shift Logout / Festival Mode)
        assertFalse(
            StaffNotificationGuard.shouldBlockNotification(
                isStaffModeBlockingActive = false,
                activeRole = UserRole.EMPLOYEE,
                sourcePackage = "com.instagram.android",
                hostPackage = hostPackage,
                approvedPackages = setOf(hostPackage)
            )
        )
    }

    @Test
    fun devicePolicyBlockedConsumerListCoversMajorSocialMessagingApps() {
        val blocked = KvDevicePolicyController.BLOCKED_CONSUMER_PACKAGES
        assertTrue(blocked.contains("com.whatsapp"))
        assertTrue(blocked.contains("com.whatsapp.w4b"))
        assertTrue(blocked.contains("com.instagram.android"))
        assertTrue(blocked.contains("com.facebook.katana"))
        assertTrue(blocked.contains("com.facebook.lite"))
        assertTrue(blocked.contains("com.facebook.orca"))
    }

    @Test
    fun globalSearchRespectsRolePermissionsAndExcludesDisabledOrAdminFeatures() {
        // Non-employee roles receive empty staff catalog
        assertTrue(StaffGlobalSearchEngine.buildAuthorizedCatalog(UserRole.ADMIN, sampleAllowedApps, true).isEmpty())
        assertTrue(StaffGlobalSearchEngine.buildAuthorizedCatalog("SUPER_ADMIN", sampleAllowedApps, true).isEmpty())
        assertTrue(StaffGlobalSearchEngine.buildAuthorizedCatalog(UserRole.SUPERVISOR, sampleAllowedApps, true).isEmpty())
        assertTrue(StaffGlobalSearchEngine.buildAuthorizedCatalog(null, sampleAllowedApps, true).isEmpty())

        val staffCatalog = StaffGlobalSearchEngine.buildAuthorizedCatalog(
            role = UserRole.EMPLOYEE,
            allowedApps = sampleAllowedApps,
            hasActiveShift = true,
            canCaptureDutyPhotos = true
        )

        // Enabled approved work apps appear; disabled apps NEVER appear
        val workAppTitles = staffCatalog
            .filter { it.category == StaffSearchCategory.WORK_APPS }
            .map { it.title }
        assertTrue(workAppTitles.contains("Phone"))
        assertTrue(workAppTitles.contains("Calculator"))
        assertFalse(workAppTitles.contains("Browser"))

        // Admin-only terms must NEVER surface admin panels
        val restrictedQueries = listOf("geofence", "master sheet", "super admin", "company onboarding", "developer settings")
        restrictedQueries.forEach { q ->
            val hits = StaffGlobalSearchEngine.filterAndRank(staffCatalog, q)
            assertTrue("Query '$q' should not return restricted admin features", hits.isEmpty())
        }
    }

    @Test
    fun globalSearchFindsKeyStaffFeaturesAndNavigatesDirectly() {
        val catalog = StaffGlobalSearchEngine.buildAuthorizedCatalog(
            role = UserRole.EMPLOYEE,
            allowedApps = sampleAllowedApps,
            hasActiveShift = true,
            canCaptureDutyPhotos = true
        )

        val qrResults = StaffGlobalSearchEngine.filterAndRank(catalog, "qr")
        assertTrue(qrResults.any { it.target == StaffSearchTarget.OpenQrCheckIn })

        val supervisorResults = StaffGlobalSearchEngine.filterAndRank(catalog, "supervisor")
        assertEquals(StaffSearchTarget.OpenSupervisorCalls, supervisorResults.first().target)

        val rosterResults = StaffGlobalSearchEngine.filterAndRank(catalog, "roster")
        assertEquals(StaffSearchTarget.OpenShiftAndRoster, rosterResults.first().target)

        val passwordResults = StaffGlobalSearchEngine.filterAndRank(catalog, "password")
        assertEquals(StaffSearchTarget.OpenChangePassword, passwordResults.first().target)

        val shieldResults = StaffGlobalSearchEngine.filterAndRank(catalog, "whatsapp")
        assertEquals(StaffSearchTarget.OpenNotificationShieldSettings, shieldResults.first().target)

        val calcResults = StaffGlobalSearchEngine.filterAndRank(catalog, "calculator")
        assertTrue(calcResults.first().target is StaffSearchTarget.LaunchApprovedWorkApp)

        // Festival mode hides Duty Photo Capture when disabled
        val festivalCatalog = StaffGlobalSearchEngine.buildAuthorizedCatalog(
            role = UserRole.EMPLOYEE,
            allowedApps = sampleAllowedApps,
            hasActiveShift = false,
            canCaptureDutyPhotos = false
        )
        assertFalse(festivalCatalog.any { it.target == StaffSearchTarget.OpenDutyPhotoCapture })
        assertTrue(festivalCatalog.any { it.target == StaffSearchTarget.TriggerShiftLogin })
        assertFalse(festivalCatalog.any { it.target == StaffSearchTarget.TriggerShiftLogout })
    }
}
