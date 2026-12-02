package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkplaceModeDao {

    // Duty / Festival Mode Config (Global legacy + Per-Company isolated themes)
    @Query("SELECT * FROM workplace_mode_config WHERE id = 'default' LIMIT 1")
    fun observeModeConfig(): Flow<WorkplaceModeConfigEntity?>

    @Query("SELECT * FROM workplace_mode_config WHERE id = 'default' LIMIT 1")
    suspend fun getModeConfig(): WorkplaceModeConfigEntity?

    @Query("SELECT * FROM workplace_mode_config")
    fun observeAllModeConfigs(): Flow<List<WorkplaceModeConfigEntity>>

    @Query("SELECT * FROM workplace_mode_config WHERE id = :id LIMIT 1")
    fun observeModeConfigById(id: String): Flow<WorkplaceModeConfigEntity?>

    @Query("SELECT * FROM workplace_mode_config WHERE id = :id LIMIT 1")
    suspend fun getModeConfigById(id: String): WorkplaceModeConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModeConfig(config: WorkplaceModeConfigEntity)

    // Duty Photos (Isolated Company Duty Photo Folder Records)
    @Query("SELECT * FROM duty_photos ORDER BY capturedAt DESC")
    fun observeAllDutyPhotos(): Flow<List<DutyPhotoEntity>>

    @Query("SELECT * FROM duty_photos WHERE employeeId = :employeeId ORDER BY capturedAt DESC")
    fun observeEmployeeDutyPhotos(employeeId: String): Flow<List<DutyPhotoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDutyPhoto(photo: DutyPhotoEntity)

    @Query("DELETE FROM duty_photos WHERE id = :id")
    suspend fun deleteDutyPhotoById(id: String)

    // Duty Hours Phone Restriction Policy
    @Query("SELECT * FROM duty_restriction_policy WHERE id = 'default' LIMIT 1")
    fun observeDutyRestrictionPolicy(): Flow<DutyRestrictionPolicyEntity?>

    @Query("SELECT * FROM duty_restriction_policy WHERE id = 'default' LIMIT 1")
    suspend fun getDutyRestrictionPolicy(): DutyRestrictionPolicyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDutyRestrictionPolicy(policy: DutyRestrictionPolicyEntity)
}
