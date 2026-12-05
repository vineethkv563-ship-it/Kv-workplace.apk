package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MasterOpsDao {
    // --- OTP Challenges ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOtpChallenge(challenge: OtpChallengeEntity)

    @Query(
        "SELECT * FROM otp_challenges WHERE phoneDigits = :phoneDigits AND purpose = :purpose AND used = 0 ORDER BY createdAt DESC LIMIT 1"
    )
    suspend fun getLatestActiveOtp(phoneDigits: String, purpose: String): OtpChallengeEntity?

    @Query(
        "SELECT COUNT(*) FROM otp_challenges WHERE employeeId = :employeeId AND purpose = :purpose AND createdAt >= :sinceMillis"
    )
    suspend fun countRecentOtps(employeeId: String, purpose: String, sinceMillis: Long): Int

    @Query("UPDATE otp_challenges SET attempts = attempts + 1 WHERE id = :id")
    suspend fun incrementOtpAttempts(id: String)

    @Query("UPDATE otp_challenges SET used = 1 WHERE id = :id")
    suspend fun markOtpUsed(id: String)

    // --- Dynamic Floors, Areas, Locations & Categories ---
    @Query("SELECT * FROM dynamic_floors ORDER BY sortOrder ASC, name ASC")
    fun observeAllFloors(): Flow<List<DynamicFloorEntity>>

    @Query("SELECT * FROM dynamic_floors ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllFloorsSnapshot(): List<DynamicFloorEntity>

    @Query("SELECT * FROM dynamic_floors WHERE isActive = 1 ORDER BY sortOrder ASC, name ASC")
    suspend fun getActiveFloorsSnapshot(): List<DynamicFloorEntity>

    @Query("SELECT COUNT(*) FROM dynamic_floors")
    suspend fun countFloors(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFloor(floor: DynamicFloorEntity)

    @Query("SELECT * FROM dynamic_areas ORDER BY sortOrder ASC, name ASC")
    fun observeAllAreas(): Flow<List<DynamicAreaEntity>>

    @Query("SELECT * FROM dynamic_areas WHERE floorId = :floorId AND isActive = 1 ORDER BY sortOrder ASC, name ASC")
    suspend fun getActiveAreasForFloor(floorId: String): List<DynamicAreaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArea(area: DynamicAreaEntity)

    @Query("SELECT * FROM dynamic_locations ORDER BY sortOrder ASC, name ASC")
    fun observeAllLocations(): Flow<List<DynamicLocationEntity>>

    @Query("SELECT * FROM dynamic_locations WHERE areaId = :areaId AND isActive = 1 ORDER BY sortOrder ASC, name ASC")
    suspend fun getActiveLocationsForArea(areaId: String): List<DynamicLocationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocation(location: DynamicLocationEntity)

    @Query("SELECT * FROM complaint_categories ORDER BY sortOrder ASC, name ASC")
    fun observeAllCategories(): Flow<List<ComplaintCategoryEntity>>

    @Query("SELECT * FROM complaint_categories ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllCategoriesSnapshot(): List<ComplaintCategoryEntity>

    @Query("SELECT COUNT(*) FROM complaint_categories")
    suspend fun countCategories(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(category: ComplaintCategoryEntity)

    // --- Emergency Shift Unlocks ---
    @Query("SELECT * FROM emergency_shift_unlocks ORDER BY unlockedAt DESC")
    fun observeEmergencyUnlocks(): Flow<List<EmergencyShiftUnlockEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEmergencyUnlock(unlock: EmergencyShiftUnlockEntity)

    // --- Complaint History ---
    @Query("SELECT * FROM complaint_history ORDER BY createdAt DESC LIMIT 400")
    fun observeAllComplaintHistory(): Flow<List<ComplaintHistoryEntity>>

    @Query("SELECT * FROM complaint_history WHERE complaintId = :complaintId ORDER BY createdAt ASC")
    suspend fun getHistoryForComplaint(complaintId: String): List<ComplaintHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertComplaintHistory(entry: ComplaintHistoryEntity)

    // --- Movement Monitoring Settings & Alerts ---
    @Query("SELECT * FROM movement_monitoring_settings WHERE id = 'default' LIMIT 1")
    fun observeMovementSettings(): Flow<MovementSettingsEntity?>

    @Query("SELECT * FROM movement_monitoring_settings WHERE id = 'default' LIMIT 1")
    suspend fun getMovementSettingsSnapshot(): MovementSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMovementSettings(settings: MovementSettingsEntity)

    @Query("SELECT * FROM movement_alerts ORDER BY alertCreatedAt DESC LIMIT 200")
    fun observeMovementAlerts(): Flow<List<MovementAlertEntity>>

    @Query("SELECT * FROM movement_alerts WHERE shiftId = :shiftId AND status IN ('MOVEMENT_ALERT', 'ACKNOWLEDGED', 'ESCALATED') ORDER BY alertCreatedAt DESC LIMIT 1")
    suspend fun getOpenAlertForShift(shiftId: String): MovementAlertEntity?

    @Query("SELECT * FROM movement_alerts WHERE id = :alertId LIMIT 1")
    suspend fun getAlertById(alertId: String): MovementAlertEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMovementAlert(alert: MovementAlertEntity)

    // --- In-App Notification Feed ---
    @Query("SELECT * FROM app_notifications ORDER BY createdAt DESC LIMIT 100")
    fun observeNotifications(): Flow<List<AppNotificationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotification(notification: AppNotificationEntity)

    // --- App Update & Version Management ---
    @Query("SELECT * FROM app_update_releases ORDER BY createdAt DESC")
    fun observeAllAppReleases(): Flow<List<AppUpdateReleaseEntity>>

    @Query("SELECT * FROM app_update_releases WHERE publicationStatus = 'PUBLISHED' ORDER BY publishedAt DESC, createdAt DESC")
    suspend fun getPublishedAppReleasesSnapshot(): List<AppUpdateReleaseEntity>

    @Query("SELECT * FROM app_update_releases WHERE id = :id LIMIT 1")
    suspend fun findAppReleaseById(id: String): AppUpdateReleaseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppRelease(release: AppUpdateReleaseEntity)

    // --- Master Staff Excel Import History ---
    @Query("SELECT * FROM staff_import_history ORDER BY importedAt DESC LIMIT 50")
    fun observeStaffImportHistory(): Flow<List<StaffImportHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStaffImportHistory(record: StaffImportHistoryEntity)

    // --- Supervisor Daily Shift Rosters ---
    @Query("SELECT * FROM daily_shift_rosters ORDER BY rosterDate DESC, buildingName ASC, floorName ASC, employeeCode ASC")
    fun observeDailyShiftRosters(): Flow<List<DailyShiftRosterEntity>>

    @Query("SELECT * FROM daily_shift_rosters ORDER BY rosterDate DESC, buildingName ASC, floorName ASC, employeeCode ASC")
    suspend fun getAllDailyShiftRostersSnapshot(): List<DailyShiftRosterEntity>

    @Query("SELECT * FROM daily_shift_rosters WHERE rosterDate = :rosterDate AND employeeId = :employeeId LIMIT 1")
    suspend fun findRosterEntry(rosterDate: String, employeeId: String): DailyShiftRosterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyShiftRoster(entry: DailyShiftRosterEntity)

    // --- Feedback & Change Requests (Staff, Supervisor, Admin -> Backend Team) ---
    @Query("SELECT * FROM feedback_requests ORDER BY createdAt DESC LIMIT 200")
    fun observeFeedbackRequests(): Flow<List<FeedbackRequestEntity>>

    @Query("SELECT COUNT(*) FROM feedback_requests")
    suspend fun countFeedbackRequests(): Int

    @Query("SELECT * FROM feedback_requests WHERE id = :id LIMIT 1")
    suspend fun findFeedbackById(id: String): FeedbackRequestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFeedbackRequest(request: FeedbackRequestEntity)

    // --- Supervisor Shift Reporting ---
    @Query("SELECT * FROM supervisor_shift_reports ORDER BY rosterDate DESC, reportedAt DESC, updatedAt DESC")
    fun observeSupervisorShiftReports(): Flow<List<SupervisorShiftReportEntity>>

    @Query("SELECT * FROM supervisor_shift_reports ORDER BY rosterDate DESC, reportedAt DESC, updatedAt DESC")
    suspend fun getAllSupervisorShiftReportsSnapshot(): List<SupervisorShiftReportEntity>

    @Query("SELECT * FROM supervisor_shift_reports WHERE companyId = :companyId AND rosterDate = :rosterDate ORDER BY reportedShiftName ASC, supervisorName ASC")
    suspend fun getSupervisorShiftReportsForDate(companyId: String, rosterDate: String): List<SupervisorShiftReportEntity>

    @Query("SELECT * FROM supervisor_shift_reports WHERE supervisorId = :supervisorId AND status = 'ON_DUTY' LIMIT 1")
    suspend fun findActiveOnDutyReportForSupervisor(supervisorId: String): SupervisorShiftReportEntity?

    @Query("SELECT * FROM supervisor_shift_reports WHERE id = :id LIMIT 1")
    suspend fun findSupervisorShiftReportById(id: String): SupervisorShiftReportEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupervisorShiftReport(report: SupervisorShiftReportEntity)

    // --- Field-Level Activity Audit History ---
    @Query("SELECT * FROM field_activity_audits ORDER BY createdAt DESC LIMIT 500")
    fun observeFieldActivityAudits(): Flow<List<FieldActivityAuditEntity>>

    @Query("SELECT * FROM field_activity_audits ORDER BY createdAt DESC LIMIT 500")
    suspend fun getFieldActivityAuditsSnapshot(): List<FieldActivityAuditEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFieldActivityAudit(audit: FieldActivityAuditEntity)
}
