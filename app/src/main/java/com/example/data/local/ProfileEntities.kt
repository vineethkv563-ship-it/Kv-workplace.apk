package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

object FamilyRelationships {
    val all = listOf(
        "Father",
        "Mother",
        "Spouse",
        "Brother",
        "Sister",
        "Guardian",
        "Other"
    )
}

@Entity(
    tableName = "family_emergency_contacts",
    indices = [Index(value = ["employeeId", "updatedAt"])]
)
data class FamilyEmergencyContactEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val employeeCode: String,
    val memberName: String,
    val relationship: String,
    val emergencyPhone: String,
    val alternativePhone: String = "",
    val residentialAddress: String = "",
    val additionalContactName: String = "",
    val additionalContactPhone: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncState.PENDING
)

@Entity(
    tableName = "profile_change_history",
    indices = [Index(value = ["employeeId", "changedAt"])]
)
data class ProfileChangeHistoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val employeeId: String,
    val employeeCode: String,
    val actorCode: String,
    val actorRole: String,
    val action: String,
    val summary: String,
    val changedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = SyncState.PENDING
)
