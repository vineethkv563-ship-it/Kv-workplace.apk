package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {

    @Query("SELECT * FROM family_emergency_contacts WHERE employeeId = :employeeId ORDER BY updatedAt DESC")
    fun observeFamilyContactsForEmployee(employeeId: String): Flow<List<FamilyEmergencyContactEntity>>

    @Query("SELECT * FROM family_emergency_contacts ORDER BY updatedAt DESC")
    fun observeAllFamilyContacts(): Flow<List<FamilyEmergencyContactEntity>>

    @Query("SELECT * FROM family_emergency_contacts WHERE id = :contactId LIMIT 1")
    suspend fun findFamilyContactById(contactId: String): FamilyEmergencyContactEntity?

    @Query("SELECT * FROM family_emergency_contacts WHERE employeeId = :employeeId ORDER BY updatedAt DESC")
    suspend fun getFamilyContactsSnapshot(employeeId: String): List<FamilyEmergencyContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFamilyContact(contact: FamilyEmergencyContactEntity)

    @Query("DELETE FROM family_emergency_contacts WHERE id = :contactId AND employeeId = :employeeId")
    suspend fun deleteFamilyContact(contactId: String, employeeId: String)

    @Query("SELECT * FROM profile_change_history WHERE employeeId = :employeeId ORDER BY changedAt DESC LIMIT 50")
    fun observeProfileHistoryForEmployee(employeeId: String): Flow<List<ProfileChangeHistoryEntity>>

    @Query("SELECT * FROM profile_change_history ORDER BY changedAt DESC LIMIT 100")
    fun observeAllProfileHistory(): Flow<List<ProfileChangeHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfileHistory(entry: ProfileChangeHistoryEntity)
}
