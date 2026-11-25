package com.example.data.repository

import com.example.data.local.EmployeeEntity
import com.example.data.local.FamilyEmergencyContactEntity
import com.example.data.local.FamilyRelationships
import com.example.data.local.OfficeOsDao
import com.example.data.local.ProfileChangeHistoryEntity
import com.example.data.local.ProfileDao
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.SyncState
import com.example.data.local.UserRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Enforces strict Role-Based Access Control (RBAC) for Employee Official Profiles
 * and Employee-Editable Family & Emergency Contact Details:
 * - Official Employee details (ID, Name, Designation, Dept, Company, Email, DOJ, Supervisor) are READ-ONLY for employees.
 * - Only ADMIN can update Official Employee Details.
 * - Employees can ONLY view/add/edit/delete their OWN Family & Emergency Contacts (cross-employee access is denied).
 * - Admins can view any employee's emergency details for HR/safety compliance.
 * - Every modification is validated and recorded in ProfileChangeHistory + SecurityAuditLog.
 */
class ProfileRepository(
    private val officeOsDao: OfficeOsDao,
    private val profileDao: ProfileDao
) {
    val allFamilyContactsFlow: Flow<List<FamilyEmergencyContactEntity>> =
        profileDao.observeAllFamilyContacts()

    val allProfileHistoryFlow: Flow<List<ProfileChangeHistoryEntity>> =
        profileDao.observeAllProfileHistory()

    fun observeOwnFamilyContacts(employeeId: String): Flow<List<FamilyEmergencyContactEntity>> =
        profileDao.observeFamilyContactsForEmployee(employeeId)

    fun observeOwnProfileHistory(employeeId: String): Flow<List<ProfileChangeHistoryEntity>> =
        profileDao.observeProfileHistoryForEmployee(employeeId)

    /**
     * Strict access-controlled profile read:
     * Employees may ONLY read their own profile; Admins may read any profile.
     */
    suspend fun getAuthorizedEmployeeProfile(
        requester: EmployeeEntity,
        targetEmployeeId: String
    ): Result<Pair<EmployeeEntity, List<FamilyEmergencyContactEntity>>> = withContext(Dispatchers.IO) {
        if (requester.role != UserRole.ADMIN && requester.id != targetEmployeeId) {
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = requester.employeeCode,
                    action = "PROFILE_ACCESS_DENIED",
                    detail = "Blocked unauthorized attempt by ${requester.employeeCode} to view profile $targetEmployeeId.",
                    severity = "WARN"
                )
            )
            return@withContext Result.failure(
                SecurityException("Access denied: You are only authorized to view your own profile.")
            )
        }
        val target = officeOsDao.findEmployeeById(targetEmployeeId)
            ?: return@withContext Result.failure(IllegalArgumentException("Employee record not found."))
        val contacts = profileDao.getFamilyContactsSnapshot(targetEmployeeId)
        Result.success(target to contacts)
    }

    /**
     * Strictly ADMIN-ONLY official profile update.
     * Any attempt by an Employee or Supervisor to modify Employee ID or official details is blocked and audited.
     */
    suspend fun updateOfficialEmployeeProfile(
        requester: EmployeeEntity,
        targetEmployeeId: String,
        fullName: String,
        designation: String,
        department: String,
        companyName: String,
        workLocation: String,
        contactNumber: String,
        officialEmail: String,
        dateOfJoining: String,
        reportingSupervisor: String,
        photoPath: String?
    ): Result<EmployeeEntity> = withContext(Dispatchers.IO) {
        if (requester.role != UserRole.ADMIN) {
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = requester.employeeCode,
                    action = "OFFICIAL_PROFILE_EDIT_BLOCKED",
                    detail = "Blocked non-admin attempt by ${requester.employeeCode} (${requester.role}) to modify official profile fields.",
                    severity = "CRITICAL"
                )
            )
            return@withContext Result.failure(
                SecurityException("Editing official employee details is restricted to Administrators.")
            )
        }

        val existing = officeOsDao.findEmployeeById(targetEmployeeId)
            ?: return@withContext Result.failure(IllegalArgumentException("Employee not found."))

        if (fullName.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Employee full name cannot be empty."))
        }
        if (contactNumber.isNotBlank() && !isValidMobileNumber(contactNumber)) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid official contact number (10–15 digits)."))
        }

        val updated = existing.copy(
            fullName = fullName.trim(),
            designation = designation.trim().ifBlank { existing.designation },
            department = department.trim().ifBlank { existing.department },
            companyName = companyName.trim().ifBlank { existing.companyName },
            workLocation = workLocation.trim().ifBlank { existing.workLocation },
            contactNumber = contactNumber.trim().ifBlank { existing.contactNumber },
            officialEmail = officialEmail.trim().ifBlank { existing.resolvedOfficialEmail() },
            dateOfJoining = dateOfJoining.trim().ifBlank { existing.dateOfJoining },
            reportingSupervisor = reportingSupervisor.trim().ifBlank { existing.reportingSupervisor },
            photoPath = photoPath ?: existing.photoPath,
            syncStatus = SyncState.PENDING
        )
        officeOsDao.upsertEmployee(updated)

        val now = System.currentTimeMillis()
        profileDao.insertProfileHistory(
            ProfileChangeHistoryEntity(
                employeeId = updated.id,
                employeeCode = updated.employeeCode,
                actorCode = requester.employeeCode,
                actorRole = requester.role,
                action = "OFFICIAL_PROFILE_UPDATED",
                summary = "Admin updated official profile (${updated.designation}, ${updated.department}, ${updated.workLocation}).",
                changedAt = now
            )
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = requester.employeeCode,
                action = "ADMIN_UPDATED_OFFICIAL_PROFILE",
                detail = "Updated official master record for ${updated.employeeCode} (${updated.fullName}).",
                severity = "INFO",
                createdAt = now
            )
        )
        Result.success(updated)
    }

    /**
     * Adds or updates a Family & Emergency Contact for the employee.
     * Validates mobile numbers, prevents cross-employee edits, records timestamp & change history.
     */
    suspend fun saveFamilyContact(
        requester: EmployeeEntity,
        targetEmployeeId: String,
        existingId: String?,
        memberName: String,
        relationship: String,
        emergencyPhone: String,
        alternativePhone: String,
        residentialAddress: String,
        additionalContactName: String,
        additionalContactPhone: String
    ): Result<FamilyEmergencyContactEntity> = withContext(Dispatchers.IO) {
        if (requester.id != targetEmployeeId && requester.role != UserRole.ADMIN) {
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = requester.employeeCode,
                    action = "FAMILY_EDIT_DENIED",
                    detail = "Blocked ${requester.employeeCode} from editing family details of employee $targetEmployeeId.",
                    severity = "CRITICAL"
                )
            )
            return@withContext Result.failure(
                SecurityException("Access denied: You cannot edit another employee's family & emergency details.")
            )
        }

        val target = officeOsDao.findEmployeeById(targetEmployeeId)
            ?: return@withContext Result.failure(IllegalArgumentException("Employee record not found."))

        val cleanName = memberName.trim()
        if (cleanName.length < 2) {
            return@withContext Result.failure(IllegalArgumentException("Enter the family member's full name."))
        }
        val cleanRelationship = relationship.trim().ifBlank { FamilyRelationships.all.last() }
        val cleanPhone = emergencyPhone.trim()
        if (!isValidMobileNumber(cleanPhone)) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter a valid emergency contact mobile number (10–15 digits).")
            )
        }
        val cleanAltPhone = alternativePhone.trim()
        if (cleanAltPhone.isNotBlank() && !isValidMobileNumber(cleanAltPhone)) {
            return@withContext Result.failure(
                IllegalArgumentException("Alternative contact number must be a valid 10–15 digit phone number.")
            )
        }
        val cleanAddPhone = additionalContactPhone.trim()
        if (cleanAddPhone.isNotBlank() && !isValidMobileNumber(cleanAddPhone)) {
            return@withContext Result.failure(
                IllegalArgumentException("Additional emergency contact number must be a valid 10–15 digit phone number.")
            )
        }

        if (existingId != null) {
            val existing = profileDao.findFamilyContactById(existingId)
            if (existing != null && existing.employeeId != targetEmployeeId) {
                return@withContext Result.failure(
                    SecurityException("Access denied: Contact belongs to another employee.")
                )
            }
        }

        val now = System.currentTimeMillis()
        val isUpdate = !existingId.isNullOrBlank()
        val entity = FamilyEmergencyContactEntity(
            id = existingId ?: UUID.randomUUID().toString(),
            employeeId = target.id,
            employeeCode = target.employeeCode,
            memberName = cleanName,
            relationship = cleanRelationship,
            emergencyPhone = cleanPhone,
            alternativePhone = cleanAltPhone,
            residentialAddress = residentialAddress.trim(),
            additionalContactName = additionalContactName.trim(),
            additionalContactPhone = cleanAddPhone,
            updatedAt = now,
            syncStatus = SyncState.PENDING
        )
        profileDao.upsertFamilyContact(entity)

        val actionName = if (isUpdate) "FAMILY_CONTACT_UPDATED" else "FAMILY_CONTACT_ADDED"
        val summary = if (isUpdate) {
            "Updated $cleanRelationship contact: $cleanName ($cleanPhone)"
        } else {
            "Added $cleanRelationship contact: $cleanName ($cleanPhone)"
        }
        profileDao.insertProfileHistory(
            ProfileChangeHistoryEntity(
                employeeId = target.id,
                employeeCode = target.employeeCode,
                actorCode = requester.employeeCode,
                actorRole = requester.role,
                action = actionName,
                summary = summary,
                changedAt = now
            )
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = requester.employeeCode,
                action = actionName,
                detail = "${target.employeeCode}: $summary",
                severity = "INFO",
                createdAt = now
            )
        )
        Result.success(entity)
    }

    suspend fun deleteFamilyContact(
        requester: EmployeeEntity,
        targetEmployeeId: String,
        contact: FamilyEmergencyContactEntity
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if ((requester.id != targetEmployeeId && requester.role != UserRole.ADMIN) ||
            contact.employeeId != targetEmployeeId
        ) {
            return@withContext Result.failure(
                SecurityException("Access denied: Cannot remove another employee's emergency contact.")
            )
        }
        profileDao.deleteFamilyContact(contact.id, targetEmployeeId)
        val now = System.currentTimeMillis()
        profileDao.insertProfileHistory(
            ProfileChangeHistoryEntity(
                employeeId = targetEmployeeId,
                employeeCode = contact.employeeCode,
                actorCode = requester.employeeCode,
                actorRole = requester.role,
                action = "FAMILY_CONTACT_DELETED",
                summary = "Removed ${contact.relationship} contact: ${contact.memberName}",
                changedAt = now
            )
        )
        officeOsDao.insertAuditLog(
            SecurityAuditEntity(
                actorCode = requester.employeeCode,
                action = "FAMILY_CONTACT_DELETED",
                detail = "Removed ${contact.relationship} (${contact.memberName}) from ${contact.employeeCode} emergency contacts.",
                severity = "INFO",
                createdAt = now
            )
        )
        Result.success(Unit)
    }

    companion object {
        private val ALLOWED_CHARS_REGEX = Regex("^[+]?[0-9\\s\\-().]{10,20}$")

        fun isValidMobileNumber(raw: String): Boolean {
            val trimmed = raw.trim()
            if (!ALLOWED_CHARS_REGEX.matches(trimmed)) return false
            val digitsOnly = trimmed.filter { it.isDigit() }
            return digitsOnly.length in 10..15
        }
    }
}
