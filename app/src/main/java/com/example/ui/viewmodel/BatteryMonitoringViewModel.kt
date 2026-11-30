package com.example.ui.viewmodel

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.BatteryAlertEntity
import com.example.data.local.BatteryMonitorPolicyEntity
import com.example.data.local.BatteryUsageRecordEntity
import com.example.data.local.EmployeeEntity
import com.example.data.repository.BatteryMonitoringRepository
import com.example.device.BatteryCapabilitySnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BatteryMonitoringUiState(
    val usageRecords: List<BatteryUsageRecordEntity> = emptyList(),
    val alerts: List<BatteryAlertEntity> = emptyList(),
    val policies: List<BatteryMonitorPolicyEntity> = emptyList(),
    val capability: BatteryCapabilitySnapshot? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingShareIntent: Intent? = null
)

private data class TransientBatteryState(
    val capability: BatteryCapabilitySnapshot? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingShareIntent: Intent? = null
)

class BatteryMonitoringViewModel(
    val repository: BatteryMonitoringRepository
) : ViewModel() {

    private val transient = MutableStateFlow(
        TransientBatteryState(capability = repository.inspectCapabilities())
    )

    val uiState: StateFlow<BatteryMonitoringUiState> = combine(
        repository.allUsageRecordsFlow,
        repository.allAlertsFlow,
        repository.policiesFlow,
        transient
    ) { records, alerts, policies, t ->
        BatteryMonitoringUiState(
            usageRecords = records,
            alerts = alerts,
            policies = policies,
            capability = t.capability,
            isBusy = t.isBusy,
            statusMessage = t.statusMessage,
            errorMessage = t.errorMessage,
            pendingShareIntent = t.pendingShareIntent
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BatteryMonitoringUiState(capability = repository.inspectCapabilities())
    )

    fun refreshCapabilities() {
        transient.value = transient.value.copy(capability = repository.inspectCapabilities())
    }

    fun clearMessages() {
        transient.value = transient.value.copy(statusMessage = null, errorMessage = null)
    }

    fun consumeShareIntent() {
        transient.value = transient.value.copy(pendingShareIntent = null)
    }

    fun captureDutySnapshot(employee: EmployeeEntity, activeSession: AttendanceSessionEntity?) {
        viewModelScope.launch {
            transient.value = transient.value.copy(capability = repository.inspectCapabilities())
            repository.captureDutyBatterySnapshot(employee, activeSession)
        }
    }

    fun updatePolicy(
        actor: EmployeeEntity,
        companyId: String,
        enabled: Boolean,
        batteryPercentThreshold: Double,
        foregroundMinutesThreshold: Int,
        notifySupervisor: Boolean,
        dutyHoursOnly: Boolean,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.updatePolicy(
                actor = actor,
                companyId = companyId,
                enabled = enabled,
                unauthorizedBatteryPercentThreshold = batteryPercentThreshold,
                unauthorizedForegroundMinutesThreshold = foregroundMinutesThreshold,
                notifySupervisorOnExcessiveUsage = notifySupervisor,
                dutyHoursOnly = dutyHoursOnly
            ).fold(
                onSuccess = {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "Battery monitoring thresholds saved."
                    )
                    onSuccess()
                },
                onFailure = {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        errorMessage = it.message ?: "Unable to save battery monitoring policy."
                    )
                }
            )
        }
    }

    fun updateAlertStatus(actor: EmployeeEntity, alertId: String, newStatus: String) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.updateAlertStatus(actor, alertId, newStatus).fold(
                onSuccess = {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "Battery alert marked $newStatus."
                    )
                },
                onFailure = {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        errorMessage = it.message ?: "Unable to update alert."
                    )
                }
            )
        }
    }

    fun exportBatteryReport(
        actor: EmployeeEntity,
        records: List<BatteryUsageRecordEntity>,
        alerts: List<BatteryAlertEntity>,
        scopeLabel: String
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.exportBatteryReportXlsx(actor, records, alerts, scopeLabel).fold(
                onSuccess = { res ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "Exported ${res.fileName} (${res.recordCount} records).",
                        pendingShareIntent = res.shareIntent
                    )
                },
                onFailure = {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        errorMessage = it.message ?: "Failed to export battery report."
                    )
                }
            )
        }
    }
}

class BatteryMonitoringViewModelFactory(
    private val repository: BatteryMonitoringRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(BatteryMonitoringViewModel::class.java)) {
            return BatteryMonitoringViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
