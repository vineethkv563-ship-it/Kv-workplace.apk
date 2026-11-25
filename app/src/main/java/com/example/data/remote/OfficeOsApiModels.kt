package com.example.data.remote

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class HealthResponseDto(
    val status: String,
    val service: String? = null,
    val database: String? = null,
    val timestamp: String? = null
)

@JsonClass(generateAdapter = true)
data class LoginRequestDto(
    val identifier: String,
    val password: String,
    val portal: String // EMPLOYEE or ADMIN
)

@JsonClass(generateAdapter = true)
data class LoginResponseDto(
    val accessToken: String,
    val userId: String,
    val employeeCode: String,
    val fullName: String,
    val role: String
)

@JsonClass(generateAdapter = true)
data class AttendanceSyncDto(
    val id: String,
    val employeeId: String,
    val employeeCode: String,
    val dateKey: String,
    val clockInAt: Long,
    val clockOutAt: Long?,
    val breakMinutes: Int,
    val status: String,
    val clockInLat: Double?,
    val clockInLng: Double?,
    val withinGeofence: Boolean,
    val siteName: String,
    val isLate: Boolean
)

@JsonClass(generateAdapter = true)
data class LocationPingSyncDto(
    val id: String,
    val employeeId: String,
    val sessionId: String?,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val distanceToSiteMeters: Double,
    val withinGeofence: Boolean,
    val provider: String,
    val recordedAt: Long
)

@JsonClass(generateAdapter = true)
data class CallDurationSyncDto(
    val id: String,
    val employeeId: String,
    val sessionId: String?,
    val direction: String,
    val category: String,
    val durationSeconds: Long,
    val source: String,
    val startedAt: Long,
    val endedAt: Long,
    val privacyMasked: Boolean
)

@JsonClass(generateAdapter = true)
data class DevicePostureSyncDto(
    val id: String,
    val employeeId: String,
    val deviceModel: String,
    val manufacturer: String,
    val androidVersion: String,
    val securityPatch: String,
    val isWorkProfile: Boolean,
    val isScreenLockSecured: Boolean,
    val isEncrypted: Boolean,
    val complianceStatus: String,
    val lastSeenAt: Long
)

@JsonClass(generateAdapter = true)
data class SyncBatchRequestDto(
    val attendance: List<AttendanceSyncDto>,
    val locationPings: List<LocationPingSyncDto>,
    val callDurations: List<CallDurationSyncDto>,
    val devices: List<DevicePostureSyncDto>
)

@JsonClass(generateAdapter = true)
data class SyncBatchResponseDto(
    val acceptedAttendanceIds: List<String>,
    val acceptedLocationIds: List<String>,
    val acceptedCallIds: List<String>,
    val acceptedDeviceIds: List<String>,
    val serverTimestamp: Long
)
