package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface OfficeOsDao {

    // Employees
    @Query("SELECT * FROM employees ORDER BY role ASC, employeeCode ASC")
    fun observeAllEmployees(): Flow<List<EmployeeEntity>>

    @Query("SELECT * FROM employees WHERE UPPER(employeeCode) = UPPER(:code) LIMIT 1")
    suspend fun findEmployeeByCode(code: String): EmployeeEntity?

    @Query("SELECT * FROM employees WHERE id = :id LIMIT 1")
    suspend fun findEmployeeById(id: String): EmployeeEntity?

    @Query("SELECT COUNT(*) FROM employees")
    suspend fun countEmployees(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmployee(employee: EmployeeEntity)

    @Query("UPDATE employees SET isActive = :isActive, syncStatus = 'PENDING' WHERE id = :employeeId")
    suspend fun updateEmployeeActiveStatus(employeeId: String, isActive: Boolean)

    @Query("UPDATE employees SET canAccessDutyPhotos = :granted, syncStatus = 'PENDING' WHERE id = :supervisorId")
    suspend fun updateSupervisorDutyPhotoPermission(supervisorId: String, granted: Boolean)

    @Query("UPDATE employees SET authorizedLocationsCsv = :buildings, syncStatus = 'PENDING' WHERE id = :supervisorId")
    suspend fun updateSupervisorAuthorizedBuildings(supervisorId: String, buildings: String)

    @Query("SELECT * FROM employees")
    suspend fun getAllEmployeesSnapshot(): List<EmployeeEntity>

    @Query("DELETE FROM employees WHERE id = :id")
    suspend fun deleteEmployeeById(id: String)

    // Supervisor Shift Deployments
    @Query("SELECT * FROM supervisor_deployments ORDER BY isActive DESC, shiftType ASC, fullName ASC")
    fun observeAllSupervisors(): Flow<List<SupervisorDeploymentEntity>>

    @Query("SELECT * FROM supervisor_deployments")
    suspend fun getAllSupervisorsSnapshot(): List<SupervisorDeploymentEntity>

    @Query("SELECT COUNT(*) FROM supervisor_deployments")
    suspend fun countSupervisors(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupervisor(supervisor: SupervisorDeploymentEntity)

    @Query("DELETE FROM supervisor_deployments WHERE id = :id")
    suspend fun deleteSupervisorById(id: String)

    // Admin-Controlled Allowed Launcher Apps
    @Query("SELECT * FROM allowed_work_apps ORDER BY sortOrder ASC")
    fun observeAllowedWorkApps(): Flow<List<AllowedAppEntity>>

    @Query("SELECT * FROM allowed_work_apps ORDER BY sortOrder ASC")
    suspend fun getAllowedAppsSnapshot(): List<AllowedAppEntity>

    @Query("SELECT COUNT(*) FROM allowed_work_apps")
    suspend fun countAllowedWorkApps(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllowedWorkApp(app: AllowedAppEntity)

    @Query("UPDATE allowed_work_apps SET isEnabled = :isEnabled WHERE id = :id")
    suspend fun setAllowedWorkAppEnabled(id: String, isEnabled: Boolean)

    @Query("DELETE FROM allowed_work_apps WHERE id = :id")
    suspend fun deleteAllowedWorkAppById(id: String)

    // Attendance Sessions
    @Query("SELECT * FROM attendance_sessions ORDER BY clockInAt DESC")
    fun observeAllAttendance(): Flow<List<AttendanceSessionEntity>>

    @Query("SELECT * FROM attendance_sessions WHERE employeeId = :employeeId ORDER BY clockInAt DESC")
    fun observeEmployeeAttendance(employeeId: String): Flow<List<AttendanceSessionEntity>>

    @Query("SELECT * FROM attendance_sessions WHERE employeeId = :employeeId AND status != 'COMPLETED' ORDER BY clockInAt DESC LIMIT 1")
    fun observeActiveSession(employeeId: String): Flow<AttendanceSessionEntity?>

    @Query("SELECT * FROM attendance_sessions WHERE employeeId = :employeeId AND status != 'COMPLETED' ORDER BY clockInAt DESC LIMIT 1")
    suspend fun getActiveSession(employeeId: String): AttendanceSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttendance(session: AttendanceSessionEntity)

    @Update
    suspend fun updateAttendance(session: AttendanceSessionEntity)

    @Query("SELECT * FROM attendance_sessions WHERE syncStatus = 'PENDING'")
    suspend fun getPendingAttendance(): List<AttendanceSessionEntity>

    @Query("UPDATE attendance_sessions SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markAttendanceSynced(ids: List<String>)

    // Location Pings (Admin Managed)
    @Query("SELECT * FROM location_pings ORDER BY recordedAt DESC LIMIT 100")
    fun observeAllLocationPings(): Flow<List<LocationPingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLocationPing(ping: LocationPingEntity)

    @Query("SELECT * FROM location_pings WHERE syncStatus = 'PENDING'")
    suspend fun getPendingLocationPings(): List<LocationPingEntity>

    @Query("UPDATE location_pings SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markLocationPingsSynced(ids: List<String>)

    // Call Duration Logs
    @Query("SELECT * FROM call_duration_logs ORDER BY startedAt DESC LIMIT 100")
    fun observeAllCallLogs(): Flow<List<CallDurationEntity>>

    @Query("SELECT * FROM call_duration_logs WHERE employeeId = :employeeId ORDER BY startedAt DESC LIMIT 50")
    fun observeEmployeeCallLogs(employeeId: String): Flow<List<CallDurationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCallLog(log: CallDurationEntity)

    @Query("SELECT * FROM call_duration_logs WHERE syncStatus = 'PENDING'")
    suspend fun getPendingCallLogs(): List<CallDurationEntity>

    @Query("UPDATE call_duration_logs SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markCallLogsSynced(ids: List<String>)

    // Geofence Sites (Admin Managed)
    @Query("SELECT * FROM geofence_sites ORDER BY isActive DESC, name ASC")
    fun observeGeofenceSites(): Flow<List<GeofenceSiteEntity>>

    @Query("SELECT * FROM geofence_sites WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveGeofenceSite(): GeofenceSiteEntity?

    @Query("SELECT COUNT(*) FROM geofence_sites")
    suspend fun countGeofenceSites(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGeofenceSite(site: GeofenceSiteEntity)

    // Managed Devices
    @Query("SELECT * FROM managed_devices ORDER BY lastSeenAt DESC")
    fun observeAllDevices(): Flow<List<ManagedDeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertManagedDevice(device: ManagedDeviceEntity)

    @Query("SELECT * FROM managed_devices WHERE syncStatus = 'PENDING'")
    suspend fun getPendingDevices(): List<ManagedDeviceEntity>

    @Query("UPDATE managed_devices SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markDevicesSynced(ids: List<String>)

    // Security Audit Logs
    @Query("SELECT * FROM security_audit_logs ORDER BY createdAt DESC LIMIT 100")
    fun observeAuditLogs(): Flow<List<SecurityAuditEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLog(log: SecurityAuditEntity)

    @Query("SELECT * FROM security_audit_logs WHERE syncStatus = 'PENDING'")
    suspend fun getPendingAuditLogs(): List<SecurityAuditEntity>

    @Query("UPDATE security_audit_logs SET syncStatus = 'SYNCED' WHERE id IN (:ids)")
    suspend fun markAuditLogsSynced(ids: List<String>)

    // Export Snapshots
    @Query("SELECT * FROM attendance_sessions ORDER BY clockInAt DESC")
    suspend fun getAllAttendanceSnapshot(): List<AttendanceSessionEntity>

    @Query("SELECT * FROM location_pings ORDER BY recordedAt DESC")
    suspend fun getAllLocationPingsSnapshot(): List<LocationPingEntity>

    @Query("SELECT * FROM call_duration_logs ORDER BY startedAt DESC")
    suspend fun getAllCallLogsSnapshot(): List<CallDurationEntity>

    @Query("SELECT * FROM managed_devices ORDER BY lastSeenAt DESC")
    suspend fun getAllDevicesSnapshot(): List<ManagedDeviceEntity>

    @Query("SELECT * FROM attendance_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getAttendanceById(sessionId: String): AttendanceSessionEntity?

    // Overdue Shift Records (Supervisor Portal: Staff Not Logged Out After Shift)
    @Query("SELECT * FROM overdue_shift_records ORDER BY CASE WHEN sessionStatus = 'OVERDUE_ACTIVE' THEN 0 ELSE 1 END, updatedAt DESC")
    fun observeAllOverdueShiftRecords(): Flow<List<OverdueShiftRecordEntity>>

    @Query("SELECT * FROM overdue_shift_records ORDER BY updatedAt DESC")
    suspend fun getAllOverdueShiftRecordsSnapshot(): List<OverdueShiftRecordEntity>

    @Query("SELECT * FROM overdue_shift_records WHERE attendanceSessionId = :sessionId LIMIT 1")
    suspend fun findOverdueRecordBySessionId(sessionId: String): OverdueShiftRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverdueShiftRecord(record: OverdueShiftRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverdueShiftRecords(records: List<OverdueShiftRecordEntity>)

    @Query(
        """
        SELECT (
            (SELECT COUNT(*) FROM attendance_sessions WHERE syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM location_pings WHERE syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM call_duration_logs WHERE syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM managed_devices WHERE syncStatus = 'PENDING') +
            (SELECT COUNT(*) FROM security_audit_logs WHERE syncStatus = 'PENDING')
        )
        """
    )
    fun observePendingSyncCount(): Flow<Int>
}
