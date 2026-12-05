package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.CompanyDeviceAssociationEntity
import com.example.data.local.CompanyEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.EnterprisePortalDao
import com.example.data.local.SecureVault
import com.example.data.local.SessionPreferences
import com.example.data.repository.CompanyRevalidationOutcome
import com.example.data.repository.CompanyVerificationRepository
import com.example.data.repository.CompanyVerifyOutcome
import com.example.data.repository.OrgWizardDepartmentSpec
import com.example.data.repository.OrgWizardShiftSpec
import com.example.data.repository.VerifiedCompanyRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CompanyVerifyErrorType {
    INVALID_CODE,
    INACTIVE,
    CONNECTION_ERROR
}

private data class CompanyUiTransient(
    val companyCodeInput: String = "",
    val isVerifying: Boolean = false,
    val pendingVerifiedCompany: VerifiedCompanyRecord? = null,
    val verifyErrorType: CompanyVerifyErrorType? = null,
    val verifyErrorMessage: String? = null,
    val isRevalidating: Boolean = false,
    val revalidationNotice: String? = null,
    val revalidationRevoked: Boolean = false,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

data class CompanyVerificationUiState(
    val preferences: SessionPreferences = SessionPreferences(),
    val companies: List<CompanyEntity> = emptyList(),
    val companyDevices: List<CompanyDeviceAssociationEntity> = emptyList(),
    val companyCodeInput: String = "",
    val isVerifying: Boolean = false,
    val pendingVerifiedCompany: VerifiedCompanyRecord? = null,
    val verifyErrorType: CompanyVerifyErrorType? = null,
    val verifyErrorMessage: String? = null,
    val isRevalidating: Boolean = false,
    val revalidationNotice: String? = null,
    val revalidationRevoked: Boolean = false,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val hasVerifiedActiveCompany: Boolean
        get() = preferences.hasVerifiedActiveCompany
}

class CompanyVerificationViewModel(
    private val repository: CompanyVerificationRepository,
    enterpriseDao: EnterprisePortalDao,
    secureVault: SecureVault
) : ViewModel() {

    private val transient = MutableStateFlow(CompanyUiTransient())

    val uiState: StateFlow<CompanyVerificationUiState> = combine(
        secureVault.preferencesFlow,
        enterpriseDao.observeCompanies(),
        repository.companyDevicesFlow,
        transient
    ) { prefs, companies, devices, ui ->
        CompanyVerificationUiState(
            preferences = prefs,
            companies = companies,
            companyDevices = devices,
            companyCodeInput = ui.companyCodeInput,
            isVerifying = ui.isVerifying,
            pendingVerifiedCompany = ui.pendingVerifiedCompany,
            verifyErrorType = ui.verifyErrorType,
            verifyErrorMessage = ui.verifyErrorMessage,
            isRevalidating = ui.isRevalidating,
            revalidationNotice = ui.revalidationNotice,
            revalidationRevoked = ui.revalidationRevoked,
            isBusy = ui.isBusy,
            statusMessage = ui.statusMessage,
            errorMessage = ui.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CompanyVerificationUiState()
    )

    fun updateCodeInput(raw: String) {
        val cleaned = raw.filter { !it.isWhitespace() }.take(32)
        transient.update { current ->
            val stillMatches = current.pendingVerifiedCompany?.companyCode
                ?.equals(cleaned.trim(), ignoreCase = true) == true
            current.copy(
                companyCodeInput = cleaned,
                pendingVerifiedCompany = if (stillMatches) current.pendingVerifiedCompany else null,
                verifyErrorType = null,
                verifyErrorMessage = null,
                revalidationRevoked = false
            )
        }
    }

    fun verifyCompanyCode() {
        val code = transient.value.companyCodeInput.trim()
        if (code.isBlank()) {
            transient.update {
                it.copy(
                    verifyErrorType = CompanyVerifyErrorType.INVALID_CODE,
                    verifyErrorMessage = "Invalid Company Code",
                    pendingVerifiedCompany = null
                )
            }
            return
        }

        viewModelScope.launch {
            transient.update {
                it.copy(
                    isVerifying = true,
                    verifyErrorType = null,
                    verifyErrorMessage = null,
                    pendingVerifiedCompany = null
                )
            }
            when (val outcome = repository.verifyCompanyCode(code)) {
                is CompanyVerifyOutcome.Verified -> {
                    transient.update {
                        it.copy(
                            isVerifying = false,
                            companyCodeInput = outcome.company.companyCode,
                            pendingVerifiedCompany = outcome.company,
                            verifyErrorType = null,
                            verifyErrorMessage = null,
                            revalidationRevoked = false
                        )
                    }
                }
                is CompanyVerifyOutcome.InvalidCode -> {
                    transient.update {
                        it.copy(
                            isVerifying = false,
                            pendingVerifiedCompany = null,
                            verifyErrorType = CompanyVerifyErrorType.INVALID_CODE,
                            verifyErrorMessage = outcome.message
                        )
                    }
                }
                is CompanyVerifyOutcome.Inactive -> {
                    transient.update {
                        it.copy(
                            isVerifying = false,
                            pendingVerifiedCompany = null,
                            verifyErrorType = CompanyVerifyErrorType.INACTIVE,
                            verifyErrorMessage = outcome.message
                        )
                    }
                }
                is CompanyVerifyOutcome.ConnectionError -> {
                    transient.update {
                        it.copy(
                            isVerifying = false,
                            pendingVerifiedCompany = null,
                            verifyErrorType = CompanyVerifyErrorType.CONNECTION_ERROR,
                            verifyErrorMessage = outcome.message
                        )
                    }
                }
            }
        }
    }

    fun confirmVerifiedCompany(onConfirmed: () -> Unit) {
        val record = transient.value.pendingVerifiedCompany ?: return
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repository.confirmAndBindVerifiedCompany(record)
            result.fold(
                onSuccess = {
                    transient.update {
                        it.copy(
                            isBusy = false,
                            pendingVerifiedCompany = record,
                            statusMessage = "Company Verified: ${record.companyName} (${record.companyCode})",
                            revalidationNotice = null,
                            revalidationRevoked = false
                        )
                    }
                    onConfirmed()
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            verifyErrorType = CompanyVerifyErrorType.INACTIVE,
                            verifyErrorMessage = err.message ?: "Company verification could not be saved."
                        )
                    }
                }
            )
        }
    }

    fun revalidateOnLaunch(onComplete: (CompanyRevalidationOutcome) -> Unit = {}) {
        viewModelScope.launch {
            transient.update { it.copy(isRevalidating = true) }
            val outcome = repository.revalidateStoredCompany()
            when (outcome) {
                CompanyRevalidationOutcome.NotConfigured -> {
                    transient.update {
                        it.copy(
                            isRevalidating = false,
                            revalidationNotice = null,
                            revalidationRevoked = false
                        )
                    }
                }
                is CompanyRevalidationOutcome.Valid -> {
                    transient.update {
                        it.copy(
                            isRevalidating = false,
                            revalidationNotice = null,
                            revalidationRevoked = false
                        )
                    }
                }
                is CompanyRevalidationOutcome.InactiveOrRevoked -> {
                    transient.update {
                        it.copy(
                            isRevalidating = false,
                            companyCodeInput = "",
                            pendingVerifiedCompany = null,
                            verifyErrorType = CompanyVerifyErrorType.INACTIVE,
                            verifyErrorMessage = outcome.message,
                            revalidationNotice = outcome.message,
                            revalidationRevoked = true
                        )
                    }
                }
                is CompanyRevalidationOutcome.OfflineUnverified -> {
                    transient.update {
                        it.copy(
                            isRevalidating = false,
                            revalidationNotice = outcome.message,
                            revalidationRevoked = false
                        )
                    }
                }
            }
            onComplete(outcome)
        }
    }

    fun requestChangeCompany(hasActiveWorkSession: Boolean, onChanged: () -> Unit) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repository.requestChangeCompany(hasActiveWorkSession)
            result.fold(
                onSuccess = {
                    transient.update {
                        it.copy(
                            isBusy = false,
                            companyCodeInput = "",
                            pendingVerifiedCompany = null,
                            verifyErrorType = null,
                            verifyErrorMessage = null,
                            revalidationNotice = null,
                            revalidationRevoked = false,
                            statusMessage = "Company cleared. Enter a new Company Code to verify."
                        )
                    }
                    onChanged()
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Unable to switch company right now."
                        )
                    }
                }
            )
        }
    }

    fun generateSuggestedCode(companyName: String): String =
        repository.generateUniqueCompanyCode(companyName)

    fun createCompanySuperAdmin(
        actor: EmployeeEntity,
        companyName: String,
        companyCodeInput: String,
        address: String,
        contactPhone: String,
        geofenceRequired: Boolean,
        allowCompanySwitchWhenIdle: Boolean,
        maxDevices: Int,
        onCreated: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            val result = repository.createCompanyAsSuperAdmin(
                actor = actor,
                companyName = companyName,
                companyCodeInput = companyCodeInput,
                address = address,
                contactPhone = contactPhone,
                geofenceRequired = geofenceRequired,
                allowCompanySwitchWhenIdle = allowCompanySwitchWhenIdle,
                maxDevices = maxDevices
            )
            result.fold(
                onSuccess = { created ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Created company '${created.name}' (Code: ${created.companyCode})."
                        )
                    }
                    onCreated()
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Failed to create company."
                        )
                    }
                }
            )
        }
    }

    fun updateCompanySuperAdmin(
        actor: EmployeeEntity,
        company: CompanyEntity,
        updatedName: String,
        updatedAddress: String,
        updatedPhone: String,
        updatedLogoPath: String,
        isActive: Boolean,
        geofenceRequired: Boolean,
        allowCompanySwitchWhenIdle: Boolean,
        maxDevices: Int,
        updatedCompanyCode: String = company.companyCode,
        onSaved: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            val result = repository.updateCompanyAsSuperAdmin(
                actor = actor,
                company = company,
                updatedName = updatedName,
                updatedAddress = updatedAddress,
                updatedPhone = updatedPhone,
                updatedLogoPath = updatedLogoPath,
                isActive = isActive,
                geofenceRequired = geofenceRequired,
                allowCompanySwitchWhenIdle = allowCompanySwitchWhenIdle,
                maxDevices = maxDevices,
                updatedCompanyCode = updatedCompanyCode
            )
            result.fold(
                onSuccess = { updated ->
                    val codeChanged = !updated.companyCode.equals(company.companyCode, ignoreCase = true)
                    transient.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = if (codeChanged) {
                                "Updated '${updated.name}' — Company Code changed to ${updated.companyCode}."
                            } else {
                                "Updated '${updated.name}' (${updated.companyCode} • ${updated.companyStatus})."
                            }
                        )
                    }
                    onSaved()
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Failed to update company."
                        )
                    }
                }
            )
        }
    }

    fun syncOrganizationsSuperAdmin(actor: EmployeeEntity) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null) }
            repository.syncOrganizationsFromBackend(actor).fold(
                onSuccess = { count ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Synced $count organization(s) with backend."
                        )
                    }
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Unable to sync organizations."
                        )
                    }
                }
            )
        }
    }

    fun createOrganizationWithWizardSuperAdmin(
        actor: EmployeeEntity,
        companyName: String,
        companyCodeInput: String,
        logoUri: Uri?,
        logoUrl: String = "",
        address: String = "",
        contactPhone: String = "",
        geofenceRequired: Boolean = true,
        defaultShifts: List<OrgWizardShiftSpec> = emptyList(),
        departments: List<OrgWizardDepartmentSpec> = emptyList(),
        onCreated: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            repository.createOrganizationWithWizardAsSuperAdmin(
                actor = actor,
                companyName = companyName,
                companyCodeInput = companyCodeInput,
                logoUri = logoUri,
                logoUrl = logoUrl,
                address = address,
                contactPhone = contactPhone,
                geofenceRequired = geofenceRequired,
                defaultShifts = defaultShifts,
                departments = departments
            ).fold(
                onSuccess = { created ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Configured '${created.name}' (${created.companyCode}) with ${defaultShifts.size} shift(s) & ${departments.size} department(s)."
                        )
                    }
                    onCreated()
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Failed to create organization."
                        )
                    }
                }
            )
        }
    }

    fun createOrganizationWithLogoSuperAdmin(
        actor: EmployeeEntity,
        companyName: String,
        companyCodeInput: String,
        logoUri: Uri?,
        address: String = "",
        contactPhone: String = "",
        onCreated: () -> Unit = {}
    ) {
        createOrganizationWithWizardSuperAdmin(
            actor = actor,
            companyName = companyName,
            companyCodeInput = companyCodeInput,
            logoUri = logoUri,
            address = address,
            contactPhone = contactPhone,
            onCreated = onCreated
        )
    }

    fun toggleCompanyActiveSuperAdmin(actor: EmployeeEntity, company: CompanyEntity, activate: Boolean) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            repository.toggleOrganizationActiveAsSuperAdmin(actor, company, activate).fold(
                onSuccess = { updated ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "${updated.name} (${updated.companyCode}) is now ${updated.companyStatus}."
                        )
                    }
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Failed to toggle company status."
                        )
                    }
                }
            )
        }
    }

    fun uploadCompanyLogoSuperAdmin(actor: EmployeeEntity, company: CompanyEntity, uri: Uri) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repository.saveCompanyLogoFromUri(actor, company, uri)
            result.fold(
                onSuccess = {
                    transient.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Updated logo for ${company.name}."
                        )
                    }
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Unable to upload company logo."
                        )
                    }
                }
            )
        }
    }

    fun updateCompanyLogoUrlSuperAdmin(actor: EmployeeEntity, company: CompanyEntity, logoUrl: String) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repository.saveCompanyLogoFromUrl(actor, company, logoUrl)
            result.fold(
                onSuccess = { saved ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = if (saved.isBlank()) {
                                "Cleared logo for ${company.name}."
                            } else {
                                "Updated logo URL for ${company.name}."
                            }
                        )
                    }
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Unable to save company logo URL."
                        )
                    }
                }
            )
        }
    }

    fun revokeCompanyOrDeviceAccessSuperAdmin(
        actor: EmployeeEntity,
        company: CompanyEntity,
        deviceId: String? = null,
        reason: String = "Revoked by Super Admin"
    ) {
        viewModelScope.launch {
            transient.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repository.revokeCompanyOrDeviceAccess(
                actor = actor,
                company = company,
                deviceId = deviceId,
                reason = reason
            )
            result.fold(
                onSuccess = { msg ->
                    transient.update { it.copy(isBusy = false, statusMessage = msg) }
                },
                onFailure = { err ->
                    transient.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Unable to revoke access."
                        )
                    }
                }
            )
        }
    }

    fun clearMessages() {
        transient.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    class Factory(
        private val repository: CompanyVerificationRepository,
        private val enterpriseDao: EnterprisePortalDao,
        private val secureVault: SecureVault
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CompanyVerificationViewModel(
                repository = repository,
                enterpriseDao = enterpriseDao,
                secureVault = secureVault
            ) as T
        }
    }
}
