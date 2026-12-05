package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EnterprisePortalDao {

    // Companies
    @Query("SELECT * FROM companies ORDER BY isActive DESC, name ASC")
    fun observeCompanies(): Flow<List<CompanyEntity>>

    @Query("SELECT * FROM companies ORDER BY name ASC")
    suspend fun getCompaniesSnapshot(): List<CompanyEntity>

    @Query("SELECT * FROM companies WHERE UPPER(companyCode) = UPPER(:companyCode) LIMIT 1")
    suspend fun findCompanyByCode(companyCode: String): CompanyEntity?

    @Query("SELECT * FROM companies WHERE id = :id LIMIT 1")
    suspend fun findCompanyById(id: String): CompanyEntity?

    @Query("SELECT COUNT(*) FROM companies")
    suspend fun countCompanies(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCompany(company: CompanyEntity)

    @Query("DELETE FROM companies WHERE id = :id")
    suspend fun deleteCompanyById(id: String)

    // Company Device Associations
    @Query("SELECT * FROM company_device_associations ORDER BY lastVerifiedAt DESC")
    fun observeCompanyDevices(): Flow<List<CompanyDeviceAssociationEntity>>

    @Query("SELECT * FROM company_device_associations WHERE companyId = :companyId ORDER BY lastVerifiedAt DESC")
    suspend fun getDevicesForCompany(companyId: String): List<CompanyDeviceAssociationEntity>

    @Query("SELECT * FROM company_device_associations WHERE companyId = :companyId AND deviceFingerprint = :fingerprint LIMIT 1")
    suspend fun findCompanyDevice(companyId: String, fingerprint: String): CompanyDeviceAssociationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCompanyDevice(device: CompanyDeviceAssociationEntity)

    @Query("UPDATE company_device_associations SET status = 'REVOKED', lastVerifiedAt = :nowMillis WHERE id = :deviceId")
    suspend fun revokeCompanyDevice(deviceId: String, nowMillis: Long = System.currentTimeMillis())

    @Query("UPDATE company_device_associations SET status = 'REVOKED', lastVerifiedAt = :nowMillis WHERE companyId = :companyId")
    suspend fun revokeAllDevicesForCompany(companyId: String, nowMillis: Long = System.currentTimeMillis())

    @Query("UPDATE company_device_associations SET status = 'SUSPENDED', lastVerifiedAt = :nowMillis WHERE companyId = :companyId AND status = 'ACTIVE'")
    suspend fun suspendAllDevicesForCompany(companyId: String, nowMillis: Long = System.currentTimeMillis())

    @Query("UPDATE company_device_associations SET status = 'ACTIVE', lastVerifiedAt = :nowMillis WHERE companyId = :companyId AND status = 'SUSPENDED'")
    suspend fun restoreSuspendedDevicesForCompany(companyId: String, nowMillis: Long = System.currentTimeMillis())

    @Query("UPDATE company_device_associations SET companyCode = :newCode, companyName = :newName, lastVerifiedAt = :nowMillis WHERE companyId = :companyId")
    suspend fun updateCompanyMetadataForDevices(
        companyId: String,
        newCode: String,
        newName: String,
        nowMillis: Long = System.currentTimeMillis()
    )

    // Buildings
    @Query("SELECT * FROM buildings ORDER BY isActive DESC, companyName ASC, name ASC")
    fun observeBuildings(): Flow<List<BuildingEntity>>

    @Query("SELECT * FROM buildings ORDER BY companyName ASC, name ASC")
    suspend fun getBuildingsSnapshot(): List<BuildingEntity>

    @Query("SELECT COUNT(*) FROM buildings")
    suspend fun countBuildings(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBuilding(building: BuildingEntity)

    @Query("DELETE FROM buildings WHERE id = :id")
    suspend fun deleteBuildingById(id: String)

    // Organization Floors (Company -> Building -> Floor)
    @Query("SELECT * FROM org_floors ORDER BY isActive DESC, companyName ASC, buildingName ASC, sortOrder ASC, name ASC")
    fun observeOrgFloors(): Flow<List<OrgFloorEntity>>

    @Query("SELECT * FROM org_floors ORDER BY sortOrder ASC, name ASC")
    suspend fun getOrgFloorsSnapshot(): List<OrgFloorEntity>

    @Query("SELECT COUNT(*) FROM org_floors")
    suspend fun countOrgFloors(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrgFloor(floor: OrgFloorEntity)

    @Query("DELETE FROM org_floors WHERE id = :id")
    suspend fun deleteOrgFloorById(id: String)

    // Master Options (Departments, Designations, Categories, Weekly Off)
    @Query("SELECT * FROM master_options ORDER BY optionType ASC, isActive DESC, sortOrder ASC, value ASC")
    fun observeMasterOptions(): Flow<List<MasterOptionEntity>>

    @Query("SELECT * FROM master_options ORDER BY optionType ASC, value ASC")
    suspend fun getMasterOptionsSnapshot(): List<MasterOptionEntity>

    @Query("SELECT COUNT(*) FROM master_options")
    suspend fun countMasterOptions(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMasterOption(option: MasterOptionEntity)

    @Query("DELETE FROM master_options WHERE id = :id")
    suspend fun deleteMasterOptionById(id: String)

    // Shift Configurations (A, B, B2, C, WO, Leave, Holiday + Admin Custom)
    @Query("SELECT * FROM shift_configs ORDER BY isActive DESC, sortOrder ASC, code ASC")
    fun observeShiftConfigs(): Flow<List<ShiftConfigEntity>>

    @Query("SELECT * FROM shift_configs ORDER BY sortOrder ASC, code ASC")
    suspend fun getShiftConfigsSnapshot(): List<ShiftConfigEntity>

    @Query("SELECT COUNT(*) FROM shift_configs")
    suspend fun countShiftConfigs(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShiftConfig(config: ShiftConfigEntity)

    @Query("DELETE FROM shift_configs WHERE id = :id")
    suspend fun deleteShiftConfigById(id: String)

    // Password Reset Requests & Audit
    @Query("SELECT * FROM password_reset_requests ORDER BY requestedAt DESC")
    fun observePasswordResetRequests(): Flow<List<PasswordResetRequestEntity>>

    @Query("SELECT * FROM password_reset_requests ORDER BY requestedAt DESC")
    suspend fun getPasswordResetRequestsSnapshot(): List<PasswordResetRequestEntity>

    @Query("SELECT * FROM password_reset_requests WHERE id = :id LIMIT 1")
    suspend fun findPasswordResetRequestById(id: String): PasswordResetRequestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPasswordResetRequest(request: PasswordResetRequestEntity)

    @Query("SELECT * FROM password_audit_logs ORDER BY createdAt DESC LIMIT 200")
    fun observePasswordAuditLogs(): Flow<List<PasswordAuditEntity>>

    @Query("SELECT * FROM password_audit_logs ORDER BY createdAt DESC")
    suspend fun getPasswordAuditLogsSnapshot(): List<PasswordAuditEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPasswordAudit(log: PasswordAuditEntity)

    // Weekly Office Reporting Duty Rosters
    @Query("SELECT * FROM weekly_rosters ORDER BY weekStartDate DESC, updatedAt DESC")
    fun observeWeeklyRosters(): Flow<List<WeeklyRosterEntity>>

    @Query("SELECT * FROM weekly_rosters ORDER BY weekStartDate DESC")
    suspend fun getWeeklyRostersSnapshot(): List<WeeklyRosterEntity>

    @Query("SELECT * FROM weekly_rosters WHERE weekStartDate = :weekStartDate LIMIT 1")
    suspend fun findWeeklyRosterByWeek(weekStartDate: String): WeeklyRosterEntity?

    @Query("SELECT * FROM weekly_rosters WHERE id = :id LIMIT 1")
    suspend fun findWeeklyRosterById(id: String): WeeklyRosterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeeklyRoster(roster: WeeklyRosterEntity)

    @Query("DELETE FROM weekly_rosters WHERE id = :rosterId")
    suspend fun deleteWeeklyRosterById(rosterId: String)

    @Query("SELECT * FROM weekly_roster_entries ORDER BY weekStartDate DESC, employeeCode ASC")
    fun observeAllWeeklyRosterEntries(): Flow<List<WeeklyRosterEntryEntity>>

    @Query("SELECT * FROM weekly_roster_entries WHERE rosterId = :rosterId ORDER BY employeeCode ASC")
    suspend fun getEntriesForRoster(rosterId: String): List<WeeklyRosterEntryEntity>

    @Query("SELECT * FROM weekly_roster_entries WHERE employeeId = :employeeId OR UPPER(employeeCode) = UPPER(:employeeCode) ORDER BY weekStartDate DESC")
    suspend fun getEntriesForEmployee(employeeId: String, employeeCode: String): List<WeeklyRosterEntryEntity>

    @Query("SELECT * FROM weekly_roster_entries ORDER BY weekStartDate DESC, employeeCode ASC")
    suspend fun getAllWeeklyRosterEntriesSnapshot(): List<WeeklyRosterEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeeklyRosterEntry(entry: WeeklyRosterEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeeklyRosterEntries(entries: List<WeeklyRosterEntryEntity>)

    @Query("DELETE FROM weekly_roster_entries WHERE rosterId = :rosterId")
    suspend fun deleteEntriesForRoster(rosterId: String)

    @Query("DELETE FROM weekly_roster_entries WHERE id = :entryId")
    suspend fun deleteWeeklyRosterEntryById(entryId: String)

    // Roster Import History
    @Query("SELECT * FROM roster_import_history ORDER BY importedAt DESC LIMIT 100")
    fun observeRosterImportHistory(): Flow<List<RosterImportHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRosterImportHistory(history: RosterImportHistoryEntity)

    // Employee Transfer / Assignment History
    @Query("SELECT * FROM employee_transfer_history ORDER BY changedAt DESC LIMIT 200")
    fun observeEmployeeTransferHistory(): Flow<List<EmployeeTransferHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEmployeeTransferHistory(history: EmployeeTransferHistoryEntity)

    // Admin AI Chatbot History
    @Query("SELECT * FROM admin_chat_messages ORDER BY createdAt ASC")
    fun observeAdminChatMessages(): Flow<List<AdminChatMessageEntity>>

    @Query("SELECT * FROM admin_chat_messages ORDER BY createdAt ASC")
    suspend fun getAdminChatMessagesSnapshot(): List<AdminChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAdminChatMessage(message: AdminChatMessageEntity)

    @Query("DELETE FROM admin_chat_messages")
    suspend fun clearAdminChatMessages()

    // Data Reset History
    @Query("SELECT * FROM data_reset_history ORDER BY createdAt DESC LIMIT 50")
    fun observeDataResetHistory(): Flow<List<DataResetHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDataResetHistory(history: DataResetHistoryEntity)

    // Operational Data Reset Counts & Deletions (strictly preserves Employee Master, Org Hierarchy & System Config)
    @Query("SELECT COUNT(*) FROM attendance_sessions")
    suspend fun countAttendanceSessions(): Int

    @Query("SELECT COUNT(*) FROM location_pings")
    suspend fun countLocationPings(): Int

    @Query("SELECT COUNT(*) FROM call_duration_logs")
    suspend fun countCallLogs(): Int

    @Query("SELECT COUNT(*) FROM qr_scan_logs")
    suspend fun countQrScans(): Int

    @Query("SELECT COUNT(*) FROM cleaning_complaints")
    suspend fun countComplaints(): Int

    @Query("SELECT COUNT(*) FROM daily_shift_rosters")
    suspend fun countDailyShiftRosters(): Int

    @Query("SELECT COUNT(*) FROM weekly_rosters")
    suspend fun countWeeklyRosters(): Int

    @Query("SELECT COUNT(*) FROM weekly_roster_entries")
    suspend fun countWeeklyRosterEntries(): Int

    @Query("SELECT COUNT(*) FROM movement_alerts")
    suspend fun countMovementAlerts(): Int

    @Query("SELECT COUNT(*) FROM duty_photos")
    suspend fun countDutyPhotos(): Int

    @Query("SELECT COUNT(*) FROM security_audit_logs")
    suspend fun countSecurityAudits(): Int

    @Query("SELECT COUNT(*) FROM app_notifications")
    suspend fun countAppNotifications(): Int

    @Query("SELECT COUNT(*) FROM feedback_requests")
    suspend fun countFeedbackRequests(): Int

    @Query("DELETE FROM attendance_sessions")
    suspend fun clearAttendanceSessions()

    @Query("DELETE FROM location_pings")
    suspend fun clearLocationPings()

    @Query("DELETE FROM call_duration_logs")
    suspend fun clearCallLogs()

    @Query("DELETE FROM qr_scan_logs")
    suspend fun clearQrScans()

    @Query("DELETE FROM cleaning_complaints")
    suspend fun clearCleaningComplaints()

    @Query("DELETE FROM complaint_history")
    suspend fun clearComplaintHistory()

    @Query("DELETE FROM daily_shift_rosters")
    suspend fun clearDailyShiftRosters()

    @Query("DELETE FROM weekly_roster_entries")
    suspend fun clearWeeklyRosterEntries()

    @Query("DELETE FROM weekly_rosters")
    suspend fun clearWeeklyRosters()

    @Query("DELETE FROM roster_import_history")
    suspend fun clearRosterImportHistory()

    @Query("DELETE FROM movement_alerts")
    suspend fun clearMovementAlerts()

    @Query("DELETE FROM duty_photos")
    suspend fun clearDutyPhotos()

    @Query("DELETE FROM app_notifications")
    suspend fun clearAppNotifications()

    @Query("DELETE FROM feedback_requests")
    suspend fun clearFeedbackRequests()

    @Query("DELETE FROM emergency_shift_unlocks")
    suspend fun clearEmergencyUnlocks()

    @Query("DELETE FROM security_audit_logs")
    suspend fun clearSecurityAudits()

    // Full-system reset helpers (ONLY invoked by Super Admin on explicit FULL_SYSTEM reset; keeps Super Admin account!)
    @Query("DELETE FROM employees WHERE isSuperAdmin = 0 AND LOWER(employeeCode) != 'admin'")
    suspend fun clearNonSuperAdminEmployees()

    @Query("DELETE FROM floor_assignments")
    suspend fun clearFloorAssignments()

    @Query("DELETE FROM password_reset_requests")
    suspend fun clearPasswordResetRequests()
}
