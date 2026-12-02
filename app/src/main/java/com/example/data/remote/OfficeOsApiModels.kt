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
    val portal: String, // EMPLOYEE, SUPERVISOR, or ADMIN
    val companyId: String? = null,
    val companyCode: String? = null
)

@JsonClass(generateAdapter = true)
data class LoginResponseDto(
    val accessToken: String,
    val userId: String,
    val employeeCode: String,
    val fullName: String,
    val role: String,
    val companyId: String? = null,
    val companyCode: String? = null,
    val companyName: String? = null,
    val isSuperAdmin: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class CompanyVerifyRequestDto(
    val companyCode: String,
    val companyName: String? = null,
    val deviceFingerprint: String? = null
)

@JsonClass(generateAdapter = true)
data class CompanyVerifyResponseDto(
    val verified: Boolean = false,
    val companyId: String = "",
    val companyCode: String = "",
    val companyName: String = "",
    val companyLogo: String = "",
    val companyStatus: String = "ACTIVE",
    val verifiedAt: String? = null
)

@JsonClass(generateAdapter = true)
data class CompanyStatusResponseDto(
    val companyId: String = "",
    val companyCode: String = "",
    val companyName: String = "",
    val companyLogo: String = "",
    val companyStatus: String = "ACTIVE",
    val isActive: Boolean = true,
    val checkedAt: String? = null
)

@JsonClass(generateAdapter = true)
data class CompanyDeviceRegisterRequestDto(
    val companyCode: String,
    val deviceFingerprint: String,
    val deviceModel: String,
    val manufacturer: String,
    val androidVersion: String
)

@JsonClass(generateAdapter = true)
data class CompanyDeviceRegisterResponseDto(
    val registered: Boolean = false
)

@JsonClass(generateAdapter = true)
data class OrgDefaultShiftDto(
    val code: String,
    val displayName: String,
    val startTime: String,
    val endTime: String
)

@JsonClass(generateAdapter = true)
data class OrgDepartmentSpecDto(
    val name: String,
    val parentGroup: String = "",
    val description: String = "",
    val defaultShiftCode: String = ""
)

@JsonClass(generateAdapter = true)
data class AdminOrganizationDto(
    val id: String = "",
    val companyId: String = "",
    val companyCode: String = "",
    val companyName: String = "",
    val companyLogo: String = "",
    val companyStatus: String = "ACTIVE",
    val isActive: Boolean = true,
    val address: String = "",
    val contactPhone: String = "",
    val employeeCount: Int = 0,
    val activeDeviceCount: Int = 0,
    val geofenceRequired: Boolean = true,
    val allowCompanySwitchWhenIdle: Boolean = true,
    val maxRegisteredDevices: Int = 500,
    val defaultShifts: List<OrgDefaultShiftDto> = emptyList(),
    val departments: List<OrgDepartmentSpecDto> = emptyList(),
    val shiftCount: Int = 0,
    val departmentCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class AdminOrganizationsListResponseDto(
    val organizations: List<AdminOrganizationDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CreateAdminOrganizationRequestDto(
    val name: String,
    val code: String? = null,
    val logoBase64: String? = null,
    val logoUrl: String? = null,
    val address: String? = null,
    val contactPhone: String? = null,
    val geofenceRequired: Boolean = true,
    val maxRegisteredDevices: Int = 500,
    val defaultShifts: List<OrgDefaultShiftDto> = emptyList(),
    val departments: List<OrgDepartmentSpecDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ToggleOrganizationStatusRequestDto(
    val isActive: Boolean,
    val reason: String? = null
)

@JsonClass(generateAdapter = true)
data class AdminOrganizationMutationResponseDto(
    val organization: AdminOrganizationDto? = null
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

@JsonClass(generateAdapter = true)
data class AppVersionPayloadDto(
    val id: String = "",
    val versionName: String,
    val versionCode: Int = 1,
    val releaseDate: String = "",
    val releaseTitle: String = "",
    val newFeatures: List<String> = emptyList(),
    val bugFixes: List<String> = emptyList(),
    val performanceImprovements: List<String> = emptyList(),
    val securityUpdates: List<String> = emptyList(),
    val updateInstructions: String = "",
    val updateType: String = "OPTIONAL",
    val minSupportedVersion: String = "1.0.0",
    val distributionChannel: String = "GOOGLE_PLAY",
    val updateUrl: String = "",
    val publicationStatus: String = "PUBLISHED"
)

@JsonClass(generateAdapter = true)
data class AppVersionCheckResponseDto(
    val installedVersion: String = "1.0.0",
    val updateAvailable: Boolean = false,
    val isSupported: Boolean = true,
    val isMandatory: Boolean = false,
    val latestVersion: String = "1.0.0",
    val minSupportedVersion: String = "1.0.0",
    val update: AppVersionPayloadDto? = null
)

@JsonClass(generateAdapter = true)
data class CentralFloorStructureDto(
    val id: String,
    val companyId: String,
    val floorName: String,
    val areaName: String,
    val areaType: String = "WORKSTATION_ZONE",
    val genderScope: String = "GENERAL",
    val isActive: Boolean = true
)

@JsonClass(generateAdapter = true)
data class CentralShiftMobileDto(
    val id: String,
    val companyId: String,
    val label: String,
    val phoneNumber: String,
    val shiftName: String,
    val shiftWindow: String = "06:00 – 14:00",
    val priorityOrder: Int = 1,
    val operationalPurpose: String = "Shift Operations Desk",
    val isActive: Boolean = true
)

@JsonClass(generateAdapter = true)
data class CentralCampusGeofenceDto(
    val id: String,
    val companyId: String,
    val name: String,
    val address: String = "Authorized Campus Perimeter",
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double = 250.0,
    val maxAccuracyMeters: Float = 85f,
    val blockMockLocations: Boolean = true,
    val enforceOnShiftLogin: Boolean = true,
    val isActive: Boolean = true
)

@JsonClass(generateAdapter = true)
data class CentralSupervisorShiftReportDto(
    val id: String,
    val companyId: String,
    val supervisorId: String,
    val supervisorCode: String,
    val supervisorName: String,
    val supervisorGender: String = "MALE",
    val phoneNumber: String = "",
    val shiftDate: String,
    val shiftName: String,
    val status: String,
    val confirmedSchedule: Boolean = false,
    val reportedAt: Long? = null,
    val completedAt: Long? = null,
    val remarks: String = ""
)

@JsonClass(generateAdapter = true)
data class CentralWorkplaceThemeDto(
    val companyId: String,
    val activeMode: String = "DUTY",
    val festivalEventTitle: String = "",
    val festivalThemeKey: String = "DEFAULT",
    val supervisorDutyPhotoAccess: Boolean = false,
    val updatedByCode: String = "admin",
    val updatedByName: String = "KV Workplace Administrator",
    val updatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class CentralSupervisorDeploymentDto(
    val id: String,
    val companyId: String = "comp-carelon",
    val fullName: String,
    val roleTitle: String = "Floor Duty Supervisor",
    val department: String = "Operations",
    val phoneNumber: String,
    val shiftType: String = "PRESENT_SHIFT",
    val shiftWindow: String = "08:00 – 16:00",
    val isActive: Boolean = true,
    val updatedAt: Long = 0L,
    val contactType: String = "SUPERVISOR",
    val supervisorGender: String = "MALE",
    val shiftName: String = "Morning Shift",
    val priorityOrder: Int = 1,
    val operationalPurpose: String = "Primary Shift Operations"
)

@JsonClass(generateAdapter = true)
data class CentralSyncBundleResponseDto(
    val companyId: String,
    val syncedAt: Long,
    val floorStructures: List<CentralFloorStructureDto> = emptyList(),
    val shiftMobiles: List<CentralShiftMobileDto> = emptyList(),
    val supervisors: List<CentralSupervisorDeploymentDto> = emptyList(),
    val campusGeofence: CentralCampusGeofenceDto? = null,
    val supervisorShiftReports: List<CentralSupervisorShiftReportDto> = emptyList(),
    val workplaceTheme: CentralWorkplaceThemeDto? = null
)


