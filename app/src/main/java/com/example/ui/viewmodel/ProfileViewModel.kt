package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.EmployeeEntity
import com.example.data.local.FamilyEmergencyContactEntity
import com.example.data.local.ProfileChangeHistoryEntity
import com.example.data.repository.OfficeOsRepository
import com.example.data.repository.ProfileRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ProfileUiState(
    val ownFamilyContacts: List<FamilyEmergencyContactEntity> = emptyList(),
    val ownProfileHistory: List<ProfileChangeHistoryEntity> = emptyList(),
    val allFamilyContacts: List<FamilyEmergencyContactEntity> = emptyList(),
    val allProfileHistory: List<ProfileChangeHistoryEntity> = emptyList(),
    val isSaving: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null
)

private data class ProfileTransient(
    val isSaving: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModel(
    private val officeOsRepository: OfficeOsRepository,
    private val profileRepository: ProfileRepository
) : ViewModel() {

    private val transient = MutableStateFlow(ProfileTransient())

    private val activeUserIdFlow = officeOsRepository.sessionPreferencesFlow
        .map { it.activeUserId }
        .distinctUntilChanged()

    private val ownFamilyContactsFlow = activeUserIdFlow.flatMapLatest { userId ->
        if (userId == null) flowOf(emptyList()) else profileRepository.observeOwnFamilyContacts(userId)
    }.distinctUntilChanged()

    private val ownProfileHistoryFlow = activeUserIdFlow.flatMapLatest { userId ->
        if (userId == null) flowOf(emptyList()) else profileRepository.observeOwnProfileHistory(userId)
    }.distinctUntilChanged()

    val uiState: StateFlow<ProfileUiState> = combine(
        ownFamilyContactsFlow,
        ownProfileHistoryFlow,
        profileRepository.allFamilyContactsFlow.distinctUntilChanged(),
        profileRepository.allProfileHistoryFlow.distinctUntilChanged(),
        transient
    ) { ownContacts, ownHistory, allContacts, allHistory, t ->
        ProfileUiState(
            ownFamilyContacts = ownContacts,
            ownProfileHistory = ownHistory,
            allFamilyContacts = allContacts,
            allProfileHistory = allHistory,
            isSaving = t.isSaving,
            statusBanner = t.statusBanner,
            errorBanner = t.errorBanner
        )
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ProfileUiState()
        )

    fun clearBanners() {
        transient.value = transient.value.copy(statusBanner = null, errorBanner = null)
    }

    fun saveFamilyContact(
        requester: EmployeeEntity,
        targetEmployeeId: String,
        existingId: String?,
        memberName: String,
        relationship: String,
        emergencyPhone: String,
        alternativePhone: String,
        residentialAddress: String,
        additionalContactName: String,
        additionalContactPhone: String,
        onSaved: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isSaving = true, errorBanner = null)
            val result = profileRepository.saveFamilyContact(
                requester = requester,
                targetEmployeeId = targetEmployeeId,
                existingId = existingId,
                memberName = memberName,
                relationship = relationship,
                emergencyPhone = emergencyPhone,
                alternativePhone = alternativePhone,
                residentialAddress = residentialAddress,
                additionalContactName = additionalContactName,
                additionalContactPhone = additionalContactPhone
            )
            result.fold(
                onSuccess = { saved ->
                    transient.value = transient.value.copy(
                        isSaving = false,
                        errorBanner = null,
                        statusBanner = if (existingId == null) {
                            "Added ${saved.relationship} emergency contact (${saved.memberName})."
                        } else {
                            "Updated ${saved.relationship} emergency contact (${saved.memberName})."
                        }
                    )
                    onSaved()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        isSaving = false,
                        errorBanner = err.message ?: "Unable to save family contact."
                    )
                }
            )
        }
    }

    fun deleteFamilyContact(
        requester: EmployeeEntity,
        targetEmployeeId: String,
        contact: FamilyEmergencyContactEntity
    ) {
        viewModelScope.launch {
            val result = profileRepository.deleteFamilyContact(requester, targetEmployeeId, contact)
            result.fold(
                onSuccess = {
                    transient.value = transient.value.copy(
                        statusBanner = "Removed ${contact.memberName} from Family & Emergency contacts."
                    )
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        errorBanner = err.message ?: "Unable to delete emergency contact."
                    )
                }
            )
        }
    }

    fun updateOfficialProfileByAdmin(
        admin: EmployeeEntity,
        targetEmployeeId: String,
        fullName: String,
        designation: String,
        department: String,
        companyName: String,
        workLocation: String,
        contactNumber: String,
        officialEmail: String,
        dateOfJoining: String,
        reportingSupervisor: String,
        photoPath: String?,
        onSaved: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isSaving = true, errorBanner = null)
            val result = profileRepository.updateOfficialEmployeeProfile(
                requester = admin,
                targetEmployeeId = targetEmployeeId,
                fullName = fullName,
                designation = designation,
                department = department,
                companyName = companyName,
                workLocation = workLocation,
                contactNumber = contactNumber,
                officialEmail = officialEmail,
                dateOfJoining = dateOfJoining,
                reportingSupervisor = reportingSupervisor,
                photoPath = photoPath
            )
            result.fold(
                onSuccess = { updated ->
                    transient.value = transient.value.copy(
                        isSaving = false,
                        errorBanner = null,
                        statusBanner = "Updated official HR profile for ${updated.employeeCode} (${updated.fullName})."
                    )
                    onSaved()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(
                        isSaving = false,
                        errorBanner = err.message ?: "Failed to update official profile."
                    )
                }
            )
        }
    }

    class Factory(
        private val officeOsRepository: OfficeOsRepository,
        private val profileRepository: ProfileRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ProfileViewModel(officeOsRepository, profileRepository) as T
        }
    }
}
