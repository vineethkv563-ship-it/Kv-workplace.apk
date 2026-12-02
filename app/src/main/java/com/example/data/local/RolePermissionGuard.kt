package com.example.data.local

import java.util.Locale

/**
 * Canonical granular Admin permission tokens assigned by Super Admin.
 * A Company Admin can NEVER grant permissions beyond their assigned authority
 * and can NEVER escalate to Super Admin.
 */
object AdminPermission {
    const val ALL = "ALL"
    const val STAFF_MANAGE = "STAFF_MANAGE"
    const val MASTER_EXCEL_MANAGE = "MASTER_EXCEL_MANAGE"
    const val FLOORS_MANAGE = "FLOORS_MANAGE"
    const val SHIFTS_MANAGE = "SHIFTS_MANAGE"
    const val FESTIVAL_THEME_MANAGE = "FESTIVAL_THEME_MANAGE"
    const val SUPERVISOR_MANAGE = "SUPERVISOR_MANAGE"
    const val REPORTS_VIEW = "REPORTS_VIEW"
    const val AUDIT_VIEW = "AUDIT_VIEW"

    val granularPermissions: List<Pair<String, String>> = listOf(
        STAFF_MANAGE to "Staff & Profiles",
        MASTER_EXCEL_MANAGE to "Master Excel Sheet",
        FLOORS_MANAGE to "Buildings & Floors",
        SHIFTS_MANAGE to "Shifts & Shift Mobiles",
        FESTIVAL_THEME_MANAGE to "Festival Theme & Mode",
        SUPERVISOR_MANAGE to "Supervisors & Permissions",
        REPORTS_VIEW to "Company Reports",
        AUDIT_VIEW to "Company Audit Logs"
    )

    fun parseCsv(csv: String?): Set<String> {
        val tokens = csv.orEmpty()
            .split(",")
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotBlank() }
            .toSet()
        return if (tokens.isEmpty()) setOf(ALL) else tokens
    }

    fun normalizeCsv(csv: String?): String = parseCsv(csv).sorted().joinToString(",")
}

/**
 * Strict three-level control hierarchy (with operational separation between Supervisor & Staff).
 * SUPER_ADMIN   = Complete KV Workplace global control
 * COMPANY_ADMIN = Only assigned Company / Site control
 * SUPERVISOR    = Assigned operational control
 * STAFF         = Permitted personal & operational access
 */
enum class ControlTier {
    SUPER_ADMIN,
    COMPANY_ADMIN,
    SUPERVISOR,
    STAFF
}

/**
 * Centralized 5-point access control validator mirroring server-side backend enforcement:
 * 1. User authentication & active account state
 * 2. Company ID isolation
 * 3. Assigned site / building scope (when bound)
 * 4. User role verification
 * 5. Granular operation permission validation
 */
object RolePermissionGuard {

    fun isSuperAdmin(actor: EmployeeEntity): Boolean =
        actor.role == UserRole.ADMIN &&
            (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))

    fun resolveTier(actor: EmployeeEntity): ControlTier = when {
        isSuperAdmin(actor) -> ControlTier.SUPER_ADMIN
        actor.role == UserRole.ADMIN -> ControlTier.COMPANY_ADMIN
        actor.role == UserRole.SUPERVISOR -> ControlTier.SUPERVISOR
        else -> ControlTier.STAFF
    }

    fun requireActiveAccount(actor: EmployeeEntity) {
        if (!actor.isActive) {
            throw SecurityException("Account '${actor.employeeCode}' is deactivated or suspended.")
        }
    }

    fun requireSuperAdmin(actor: EmployeeEntity, actionDescription: String = "this global operation") {
        requireActiveAccount(actor)
        if (!isSuperAdmin(actor)) {
            throw SecurityException("Super Admin authority is required for $actionDescription.")
        }
    }

    fun hasPermission(actor: EmployeeEntity, requiredPermission: String): Boolean {
        if (!actor.isActive) return false
        if (isSuperAdmin(actor)) return true
        if (actor.role != UserRole.ADMIN) return false
        val granted = AdminPermission.parseCsv(actor.adminPermissionsCsv)
        return AdminPermission.ALL in granted || requiredPermission.trim().uppercase(Locale.US) in granted
    }

    fun assertCompanyScope(
        actor: EmployeeEntity,
        targetCompanyId: String,
        targetCompanyName: String = ""
    ) {
        requireActiveAccount(actor)
        if (isSuperAdmin(actor)) return
        val normalizedTargetId = targetCompanyId.trim()
        val normalizedActorId = actor.companyId.trim()
        val idMatches = normalizedTargetId.isNotBlank() &&
            normalizedActorId.isNotBlank() &&
            normalizedTargetId.equals(normalizedActorId, ignoreCase = true)
        val nameMatches = targetCompanyName.isNotBlank() &&
            actor.companyName.isNotBlank() &&
            targetCompanyName.trim().equals(actor.companyName.trim(), ignoreCase = true)
        if (!idMatches && !nameMatches) {
            throw SecurityException(
                "Cross-company access denied. Account '${actor.employeeCode}' is restricted strictly to ${actor.companyName}."
            )
        }
    }

    fun assertSiteScope(actor: EmployeeEntity, targetSiteName: String?) {
        requireActiveAccount(actor)
        if (isSuperAdmin(actor)) return
        val boundSite = actor.assignedSiteName.trim()
        val requestedSite = targetSiteName.orEmpty().trim()
        if (boundSite.isNotBlank() && requestedSite.isNotBlank() && !boundSite.equals(requestedSite, ignoreCase = true)) {
            throw SecurityException(
                "Site scope denied. Account '${actor.employeeCode}' is assigned exclusively to site '$boundSite'."
            )
        }
    }

    fun assertFivePointAccess(
        actor: EmployeeEntity,
        allowedRoles: Set<String>,
        targetCompanyId: String,
        targetCompanyName: String = "",
        targetSiteName: String? = null,
        requiredPermission: String? = null
    ) {
        // 1. Authenticated active account
        requireActiveAccount(actor)
        // 4. Role validation
        if (actor.role !in allowedRoles) {
            throw SecurityException("Access denied: role '${actor.role}' is not permitted for this operation.")
        }
        // 2. Company tenant boundary
        assertCompanyScope(actor, targetCompanyId, targetCompanyName)
        // 3. Assigned site / location boundary
        assertSiteScope(actor, targetSiteName)
        // 5. Granular operation permission
        if (!requiredPermission.isNullOrBlank() && actor.role == UserRole.ADMIN && !hasPermission(actor, requiredPermission)) {
            throw SecurityException(
                "Permission denied: Admin '${actor.employeeCode}' does not hold '${requiredPermission.uppercase(Locale.US)}' permission."
            )
        }
    }

    /**
     * Prevents privilege escalation:
     * - No Company Admin, Supervisor, or Staff can ever promote themselves or anyone else to Super Admin.
     * - No Company Admin can grant permissions beyond their own assigned authority.
     */
    fun assertNoPrivilegeEscalation(
        actor: EmployeeEntity,
        targetWillBeSuperAdmin: Boolean,
        requestedPermissionsCsv: String? = null
    ) {
        requireActiveAccount(actor)
        if (targetWillBeSuperAdmin && !isSuperAdmin(actor)) {
            throw SecurityException("Privilege escalation blocked: only Super Admin can manage Super Admin authority.")
        }
        if (!isSuperAdmin(actor) && !requestedPermissionsCsv.isNullOrBlank()) {
            val actorPerms = AdminPermission.parseCsv(actor.adminPermissionsCsv)
            val requestedPerms = AdminPermission.parseCsv(requestedPermissionsCsv)
            if (AdminPermission.ALL !in actorPerms) {
                val unauthorized = requestedPerms - actorPerms
                if (unauthorized.isNotEmpty() || AdminPermission.ALL in requestedPerms) {
                    throw SecurityException(
                        "Cannot grant permissions (${unauthorized.joinToString()}) beyond your own assigned authority."
                    )
                }
            }
        }
    }

    /**
     * Enforces Staff self-profile restrictions (Section 6):
     * Staff may update authorized personal/emergency details ONLY for themselves,
     * and can NEVER alter Employee ID, official name, designation, company, or role.
     */
    fun assertStaffSelfUpdateAllowed(
        actor: EmployeeEntity,
        targetEmployeeId: String,
        attemptedProtectedFields: Set<String>
    ) {
        requireActiveAccount(actor)
        if (actor.role == UserRole.EMPLOYEE && actor.id != targetEmployeeId) {
            throw SecurityException("Staff members can only update their own personal details.")
        }
        val forbidden = setOf("employeeCode", "fullName", "designation", "companyId", "companyName", "role", "isSuperAdmin")
        val violated = attemptedProtectedFields.intersect(forbidden)
        if (actor.role == UserRole.EMPLOYEE && violated.isNotEmpty()) {
            throw SecurityException(
                "Staff cannot modify protected official fields: ${violated.joinToString()}."
            )
        }
    }
}
