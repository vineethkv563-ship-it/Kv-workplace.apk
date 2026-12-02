package com.example.ui.viewmodel

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.DutyPhotoEntity
import com.example.data.local.DutyRestrictionPolicyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.WorkplaceModeConfigEntity
import com.example.data.repository.WorkplaceModeRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class WorkplaceModeUiState(
    val modeConfig: WorkplaceModeConfigEntity = WorkplaceModeConfigEntity(),
    val allCompanyModeConfigs: Map<String, WorkplaceModeConfigEntity> = emptyMap(),
    val activeCompanyId: String = "",
    val dutyPolicy: DutyRestrictionPolicyEntity = DutyRestrictionPolicyEntity(),
    val dutyPhotos: List<DutyPhotoEntity> = emptyList(),
    val isBusy: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    val pendingShareIntent: Intent? = null
)

class WorkplaceModeViewModel(
    private val repository: WorkplaceModeRepository
) : ViewModel() {

    private val activeCompanyId = MutableStateFlow("")
    private val isBusy = MutableStateFlow(false)
    private val statusBanner = MutableStateFlow<String?>(null)
    private val errorBanner = MutableStateFlow<String?>(null)
    private val pendingShareIntent = MutableStateFlow<Intent?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scopedModeConfigFlow = activeCompanyId.flatMapLatest { companyId ->
        if (companyId.isBlank()) repository.modeConfigFlow
        else repository.observeModeConfigForCompany(companyId)
    }

    private val repoDataFlow = combine(
        scopedModeConfigFlow,
        repository.allModeConfigsFlow,
        activeCompanyId,
        repository.dutyRestrictionPolicyFlow,
        repository.allDutyPhotosFlow
    ) { modeConfig, allConfigs, scopedCompanyId, dutyPolicy, dutyPhotos ->
        WorkplaceModeUiState(
            modeConfig = modeConfig,
            allCompanyModeConfigs = allConfigs.associateBy { it.companyId },
            activeCompanyId = scopedCompanyId,
            dutyPolicy = dutyPolicy,
            dutyPhotos = dutyPhotos
        )
    }

    private val transientFlow = combine(
        isBusy,
        statusBanner,
        errorBanner,
        pendingShareIntent
    ) { busy, status, error, share ->
        TransientState(busy, status, error, share)
    }

    val uiState: StateFlow<WorkplaceModeUiState> = combine(
        repoDataFlow,
        transientFlow
    ) { base, transient ->
        base.copy(
            isBusy = transient.busy,
            statusBanner = transient.status,
            errorBanner = transient.error,
            pendingShareIntent = transient.share
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WorkplaceModeUiState()
    )

    private data class TransientState(
        val busy: Boolean,
        val status: String?,
        val error: String?,
        val share: Intent?
    )

    fun todayDateKey(): String = repository.todayDateKey()

    fun dismissBanners() {
        statusBanner.value = null
        errorBanner.value = null
    }

    fun consumeShareIntent() {
        pendingShareIntent.value = null
    }

    fun postInfoBanner(message: String) {
        statusBanner.value = message
        errorBanner.value = null
    }

    fun postErrorBanner(message: String) {
        errorBanner.value = message
        statusBanner.value = null
    }

    fun setActiveCompanyScope(companyId: String) {
        val clean = companyId.trim()
        if (activeCompanyId.value != clean) {
            activeCompanyId.value = clean
        }
    }

    fun switchCompanyWorkplaceMode(
        admin: EmployeeEntity,
        targetCompanyId: String,
        targetCompanyName: String,
        targetMode: String,
        festivalEventTitle: String = "",
        festivalThemeKey: String = "DEFAULT"
    ) {
        viewModelScope.launch {
            isBusy.value = true
            repository.switchCompanyWorkplaceMode(
                admin = admin,
                targetCompanyId = targetCompanyId,
                targetCompanyName = targetCompanyName,
                targetMode = targetMode,
                festivalEventTitle = festivalEventTitle,
                festivalThemeKey = festivalThemeKey
            ).onSuccess { updated ->
                statusBanner.value = if (updated.isFestivalMode) {
                    "Festival Mode activated for ${updated.companyName} ('${updated.festivalEventTitle}'). Synced only to ${updated.companyName} devices."
                } else {
                    "Duty Mode activated for ${updated.companyName} (Working Hours)."
                }
                errorBanner.value = null
            }.onFailure {
                errorBanner.value = it.message ?: "Failed to switch company workplace mode."
            }
            isBusy.value = false
        }
    }

    fun switchWorkplaceMode(
        admin: EmployeeEntity,
        targetMode: String,
        festivalEventTitle: String = ""
    ) {
        viewModelScope.launch {
            isBusy.value = true
            repository.switchWorkplaceMode(admin, targetMode, festivalEventTitle)
                .onSuccess { updated ->
                    statusBanner.value = if (updated.isFestivalMode) {
                        "Festival Mode activated ('${updated.festivalEventTitle}'). Duty photo collection is now disabled across authorized portals."
                    } else {
                        "Duty Mode activated (Working Hours). Official work photo capture is now enabled."
                    }
                    errorBanner.value = null
                }
                .onFailure {
                    errorBanner.value = it.message ?: "Failed to switch workplace mode."
                }
            isBusy.value = false
        }
    }

    fun setGlobalSupervisorDutyPhotoAccess(admin: EmployeeEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.setGlobalSupervisorDutyPhotoAccess(admin, enabled)
                .onSuccess { statusBanner.value = it }
                .onFailure { errorBanner.value = it.message ?: "Unable to update supervisor policy." }
        }
    }

    fun setSupervisorDutyPhotoPermission(
        admin: EmployeeEntity,
        supervisor: EmployeeEntity,
        granted: Boolean
    ) {
        viewModelScope.launch {
            repository.setSupervisorDutyPhotoPermission(admin, supervisor, granted)
                .onSuccess { statusBanner.value = it }
                .onFailure { errorBanner.value = it.message ?: "Unable to update supervisor permission." }
        }
    }

    fun updateSupervisorAuthorizedBuildings(
        admin: EmployeeEntity,
        supervisor: EmployeeEntity,
        buildings: String
    ) {
        viewModelScope.launch {
            repository.updateSupervisorAuthorizedBuildings(admin, supervisor, buildings)
                .onSuccess { statusBanner.value = it }
                .onFailure { errorBanner.value = it.message ?: "Unable to update authorized buildings." }
        }
    }

    fun captureOfficialDutyPhoto(
        employee: EmployeeEntity,
        sourceUri: Uri,
        siteName: String,
        building: String,
        floorName: String,
        workArea: String,
        activityCategory: String,
        notes: String
    ) {
        viewModelScope.launch {
            isBusy.value = true
            repository.captureOfficialDutyPhoto(
                employee = employee,
                sourceUri = sourceUri,
                siteName = siteName,
                building = building,
                floorName = floorName,
                workArea = workArea,
                activityCategory = activityCategory,
                notes = notes
            ).onSuccess { photo ->
                statusBanner.value = "Duty photo saved to official Duty Photos folder (${photo.building} • ${photo.floorName})."
                errorBanner.value = null
            }.onFailure {
                errorBanner.value = it.message ?: "Duty photo capture blocked."
            }
            isBusy.value = false
        }
    }

    fun deleteDutyPhoto(admin: EmployeeEntity, photo: DutyPhotoEntity) {
        viewModelScope.launch {
            repository.deleteDutyPhoto(admin, photo)
                .onSuccess { statusBanner.value = it }
                .onFailure { errorBanner.value = it.message ?: "Unable to delete duty photo." }
        }
    }

    fun downloadDutyPhotoToUri(photo: DutyPhotoEntity, destUri: Uri) {
        viewModelScope.launch {
            isBusy.value = true
            repository.downloadDutyPhotoToUri(photo, destUri)
                .onSuccess { statusBanner.value = it }
                .onFailure { errorBanner.value = it.message ?: "Failed to download duty photo." }
            isBusy.value = false
        }
    }

    fun shareDutyPhoto(photo: DutyPhotoEntity) {
        runCatching { repository.createDutyPhotoShareIntent(photo) }
            .onSuccess { pendingShareIntent.value = it }
            .onFailure { errorBanner.value = it.message ?: "Unable to share duty photo." }
    }

    fun logContactCall(
        actorCode: String,
        actorRole: String,
        targetCode: String,
        targetName: String,
        relation: String
    ) {
        viewModelScope.launch {
            repository.logContactCall(actorCode, actorRole, targetCode, targetName, relation)
        }
    }

    fun updateDutyRestrictionPolicy(
        admin: EmployeeEntity,
        updatedPolicy: DutyRestrictionPolicyEntity
    ) {
        viewModelScope.launch {
            isBusy.value = true
            repository.updateDutyRestrictionPolicy(admin, updatedPolicy)
                .onSuccess {
                    statusBanner.value = if (it.restrictionsEnabled) {
                        "Duty Hours phone restrictions updated (${it.shiftDurationMinutes / 60}h ${it.shiftDurationMinutes % 60}m shift lock)."
                    } else {
                        "Duty Hours phone restrictions disabled by Admin."
                    }
                    errorBanner.value = null
                }
                .onFailure {
                    errorBanner.value = it.message ?: "Unable to update Duty Hours restriction policy."
                }
            isBusy.value = false
        }
    }

    fun remoteEmergencyUnlockDevice(
        admin: EmployeeEntity,
        targetEmployee: EmployeeEntity,
        reason: String,
        onUnlocked: () -> Unit = {}
    ) {
        viewModelScope.launch {
            isBusy.value = true
            repository.remoteEmergencyUnlockDevice(admin, targetEmployee, reason)
                .onSuccess { msg ->
                    statusBanner.value = msg
                    errorBanner.value = null
                    onUnlocked()
                }
                .onFailure {
                    errorBanner.value = it.message ?: "Remote emergency unlock failed."
                }
            isBusy.value = false
        }
    }

    fun logSecurityBypassEvent(
        actorCode: String,
        action: String,
        detail: String,
        severity: String = "HIGH"
    ) {
        viewModelScope.launch {
            repository.logSecurityBypassEvent(actorCode, action, detail, severity)
        }
    }

    class Factory(private val repository: WorkplaceModeRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return WorkplaceModeViewModel(repository) as T
        }
    }
}
