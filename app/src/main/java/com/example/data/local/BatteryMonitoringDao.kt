package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BatteryMonitoringDao {

    @Query("SELECT * FROM battery_usage_records ORDER BY recordedAt DESC LIMIT 1000")
    fun observeAllUsageRecords(): Flow<List<BatteryUsageRecordEntity>>

    @Query("SELECT * FROM battery_usage_records ORDER BY recordedAt DESC LIMIT 1000")
    suspend fun getAllUsageRecordsSnapshot(): List<BatteryUsageRecordEntity>

    @Query("SELECT * FROM battery_usage_records WHERE companyId = :companyId ORDER BY recordedAt DESC LIMIT 1000")
    fun observeCompanyUsageRecords(companyId: String): Flow<List<BatteryUsageRecordEntity>>

    @Query("SELECT * FROM battery_usage_records WHERE employeeId = :employeeId ORDER BY recordedAt DESC LIMIT 200")
    fun observeEmployeeUsageRecords(employeeId: String): Flow<List<BatteryUsageRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsageRecord(record: BatteryUsageRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsageRecords(records: List<BatteryUsageRecordEntity>)

    @Query("DELETE FROM battery_usage_records")
    suspend fun clearAllUsageRecords()

    @Query("SELECT * FROM battery_alerts ORDER BY createdAt DESC LIMIT 500")
    fun observeAllAlerts(): Flow<List<BatteryAlertEntity>>

    @Query("SELECT * FROM battery_alerts ORDER BY createdAt DESC LIMIT 500")
    suspend fun getAllAlertsSnapshot(): List<BatteryAlertEntity>

    @Query("SELECT * FROM battery_alerts WHERE id = :alertId LIMIT 1")
    suspend fun findAlertById(alertId: String): BatteryAlertEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlert(alert: BatteryAlertEntity)

    @Query("DELETE FROM battery_alerts")
    suspend fun clearAllAlerts()

    @Query("SELECT * FROM battery_monitor_policy ORDER BY companyId ASC")
    fun observePolicies(): Flow<List<BatteryMonitorPolicyEntity>>

    @Query("SELECT * FROM battery_monitor_policy WHERE companyId = :companyId LIMIT 1")
    suspend fun getPolicyForCompany(companyId: String): BatteryMonitorPolicyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPolicy(policy: BatteryMonitorPolicyEntity)
}
