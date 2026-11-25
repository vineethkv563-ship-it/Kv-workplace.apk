package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface HousekeepingDao {

    // Zones & QR Codes
    @Query("SELECT * FROM housekeeping_zones ORDER BY floorName ASC, wing ASC, areaName ASC")
    fun observeAllZones(): Flow<List<HousekeepingZoneEntity>>

    @Query("SELECT * FROM housekeeping_zones WHERE UPPER(qrCode) = UPPER(:qrCode) LIMIT 1")
    suspend fun findZoneByQrCode(qrCode: String): HousekeepingZoneEntity?

    @Query("SELECT * FROM housekeeping_zones WHERE id = :zoneId LIMIT 1")
    suspend fun findZoneById(zoneId: String): HousekeepingZoneEntity?

    @Query("SELECT COUNT(*) FROM housekeeping_zones")
    suspend fun countZones(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertZone(zone: HousekeepingZoneEntity)

    // Floor-Wise Staff Assignments & History
    @Query("SELECT * FROM floor_assignments ORDER BY isActive DESC, assignedAt DESC")
    fun observeAllAssignments(): Flow<List<FloorAssignmentEntity>>

    @Query("SELECT * FROM floor_assignments WHERE isActive = 1 AND zoneId = :zoneId ORDER BY assignedAt DESC")
    suspend fun getActiveAssignmentsForZone(zoneId: String): List<FloorAssignmentEntity>

    @Query("SELECT * FROM floor_assignments WHERE isActive = 1 AND employeeId = :employeeId")
    suspend fun getActiveAssignmentsForEmployee(employeeId: String): List<FloorAssignmentEntity>

    @Query("SELECT * FROM floor_assignments WHERE isActive = 1 AND zoneId = :zoneId AND employeeId = :employeeId LIMIT 1")
    suspend fun findActiveAssignment(zoneId: String, employeeId: String): FloorAssignmentEntity?

    @Query("SELECT COUNT(*) FROM floor_assignments")
    suspend fun countAssignments(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssignment(assignment: FloorAssignmentEntity)

    @Update
    suspend fun updateAssignment(assignment: FloorAssignmentEntity)

    @Query("UPDATE floor_assignments SET isActive = 0, assignmentStatus = :status, reassignmentNote = :note WHERE id = :id")
    suspend fun deactivateAssignment(id: String, status: String, note: String)

    // QR Scan Logs
    @Query("SELECT * FROM qr_scan_logs ORDER BY scannedAt DESC LIMIT 200")
    fun observeAllQrScans(): Flow<List<QrScanLogEntity>>

    @Query("SELECT * FROM qr_scan_logs WHERE employeeId = :employeeId ORDER BY scannedAt DESC LIMIT 100")
    fun observeEmployeeQrScans(employeeId: String): Flow<List<QrScanLogEntity>>

    @Query("SELECT * FROM qr_scan_logs WHERE employeeId = :employeeId AND zoneId = :zoneId ORDER BY scannedAt DESC LIMIT 1")
    suspend fun getLatestScanForEmployeeZone(employeeId: String, zoneId: String): QrScanLogEntity?

    @Query("SELECT * FROM qr_scan_logs WHERE employeeId = :employeeId AND checkOutAt IS NULL AND isAuthorized = 1 ORDER BY scannedAt DESC LIMIT 1")
    suspend fun getOpenCheckInForEmployee(employeeId: String): QrScanLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQrScan(scan: QrScanLogEntity)

    @Update
    suspend fun updateQrScan(scan: QrScanLogEntity)

    // Cleaning Complaints
    @Query("SELECT * FROM cleaning_complaints ORDER BY reportedAt DESC")
    fun observeAllComplaints(): Flow<List<CleaningComplaintEntity>>

    @Query("SELECT * FROM cleaning_complaints WHERE assignedEmployeeId = :employeeId ORDER BY reportedAt DESC")
    fun observeEmployeeComplaints(employeeId: String): Flow<List<CleaningComplaintEntity>>

    @Query("SELECT * FROM cleaning_complaints WHERE id = :complaintId LIMIT 1")
    suspend fun findComplaintById(complaintId: String): CleaningComplaintEntity?

    @Query("SELECT COUNT(*) FROM cleaning_complaints")
    suspend fun countComplaints(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComplaint(complaint: CleaningComplaintEntity)

    @Update
    suspend fun updateComplaint(complaint: CleaningComplaintEntity)

    // Snapshots for Excel / PDF reports
    @Query("SELECT * FROM housekeeping_zones ORDER BY qrCode ASC")
    suspend fun getAllZonesSnapshot(): List<HousekeepingZoneEntity>

    @Query("SELECT * FROM floor_assignments ORDER BY assignedAt DESC")
    suspend fun getAllAssignmentsSnapshot(): List<FloorAssignmentEntity>

    @Query("SELECT * FROM qr_scan_logs ORDER BY scannedAt DESC")
    suspend fun getAllQrScansSnapshot(): List<QrScanLogEntity>

    @Query("SELECT * FROM cleaning_complaints ORDER BY reportedAt DESC")
    suspend fun getAllComplaintsSnapshot(): List<CleaningComplaintEntity>
}
