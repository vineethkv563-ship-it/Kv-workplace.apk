package com.example.ui.viewmodel

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AdminChatMessageEntity
import com.example.data.local.BuildingEntity
import com.example.data.local.CompanyEntity
import com.example.data.local.DataResetHistoryEntity
import com.example.data.local.DataResetScope
import com.example.data.local.EmployeeEntity
import com.example.data.local.EmployeeTransferHistoryEntity
import com.example.data.local.MasterOptionEntity
import com.example.data.local.OrgFloorEntity
import com.example.data.local.PasswordAuditEntity
import com.example.data.local.PasswordResetRequestEntity
import com.example.data.local.RosterImportHistoryEntity
import com.example.data.local.ShiftConfigEntity
import com.example.data.local.UserRole
import com.example.data.local.WeeklyRosterEntity
import com.example.data.local.WeeklyRosterEntryEntity
import com.example.data.repository.DataResetPreviewCounts
import com.example.data.repository.EnterprisePortalRepository
import com.example.data.repository.ForgotPasswordOtpDispatch
import com.example.device.AdminAiChatbotService
import com.example.device.WeeklyRosterImportPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface AiChatStreamState {
    data object Idle : AiChatStreamState
    data class Streaming(val partialText: String) : AiChatStreamState
    data class Error(val message: String) : AiChatStreamState
}

data class EnterprisePortalUiState(
    val companies: List<CompanyEntity> = emptyList(),
    val buildings: List<BuildingEntity> = emptyList(),
    val orgFloors: List<OrgFloorEntity> = emptyList(),
    val masterOptions: List<MasterOptionEntity> = emptyList(),
    val shiftConfigs: List<ShiftConfigEntity> = emptyList(),
    val passwordResetRequests: List<PasswordResetRequestEntity> = emptyList(),
    val passwordAuditLogs: List<PasswordAuditEntity> = emptyList(),
    val weeklyRosters: List<WeeklyRosterEntity> = emptyList(),
    val weeklyRosterEntries: List<WeeklyRosterEntryEntity> = emptyList(),
    val rosterImportHistory: List<RosterImportHistoryEntity> = emptyList(),
    val transferHistory: List<EmployeeTransferHistoryEntity> = emptyList(),
    val adminChatMessages: List<AdminChatMessageEntity> = emptyList(),
    val dataResetHistory: List<DataResetHistoryEntity> = emptyList(),
    val aiStreamState: AiChatStreamState = AiChatStreamState.Idle,
    val resetPreviewCounts: DataResetPreviewCounts? = null,
    val rosterImportPreview: WeeklyRosterImportPreview? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingShareIntent: Intent? = null,
    val forgotPasswordOtp: ForgotPasswordOtpDispatch? = null
)

private data class TransientPortalState(
    val aiStreamState: AiChatStreamState = AiChatStreamState.Idle,
    val resetPreviewCounts: DataResetPreviewCounts? = null,
    val rosterImportPreview: WeeklyRosterImportPreview? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingShareIntent: Intent? = null,
    val forgotPasswordOtp: ForgotPasswordOtpDispatch? = null
)

class EnterprisePortalViewModel(
    val repository: EnterprisePortalRepository,
    private val aiChatbotService: AdminAiChatbotService = AdminAiChatbotService()
) : ViewModel() {

    private val chatSessionId = UUID.randomUUID().toString()
    private val transient = MutableStateFlow(TransientPortalState())

    private val orgBundleFlow = combine(
        repository.companiesFlow,
        repository.buildingsFlow,
        repository.orgFloorsFlow,
        repository.masterOptionsFlow,
        repository.shiftConfigsFlow
    ) { companies, buildings, floors, options, shifts ->
        listOf(companies, buildings, floors, options, shifts)
    }

    private val rosterAndSecurityFlow = combine(
        repository.passwordResetRequestsFlow,
        repository.passwordAuditLogsFlow,
        repository.weeklyRostersFlow,
        repository.weeklyRosterEntriesFlow,
        repository.rosterImportHistoryFlow
    ) { resets, pwdAudits, rosters, entries, imports ->
        listOf(resets, pwdAudits, rosters, entries, imports)
    }

    private val historyAndChatFlow = combine(
        repository.transferHistoryFlow,
        repository.adminChatMessagesFlow,
        repository.dataResetHistoryFlow,
        transient
    ) { transfers, chats, resetHistory, t ->
        listOf(transfers, chats, resetHistory, t)
    }

    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<EnterprisePortalUiState> = combine(
        orgBundleFlow,
        rosterAndSecurityFlow,
        historyAndChatFlow
    ) { org, secRoster, hist ->
        val t = hist[3] as TransientPortalState
        EnterprisePortalUiState(
            companies = org[0] as List<CompanyEntity>,
            buildings = org[1] as List<BuildingEntity>,
            orgFloors = org[2] as List<OrgFloorEntity>,
            masterOptions = org[3] as List<MasterOptionEntity>,
            shiftConfigs = org[4] as List<ShiftConfigEntity>,
            passwordResetRequests = secRoster[0] as List<PasswordResetRequestEntity>,
            passwordAuditLogs = secRoster[1] as List<PasswordAuditEntity>,
            weeklyRosters = secRoster[2] as List<WeeklyRosterEntity>,
            weeklyRosterEntries = secRoster[3] as List<WeeklyRosterEntryEntity>,
            rosterImportHistory = secRoster[4] as List<RosterImportHistoryEntity>,
            transferHistory = hist[0] as List<EmployeeTransferHistoryEntity>,
            adminChatMessages = hist[1] as List<AdminChatMessageEntity>,
            dataResetHistory = hist[2] as List<DataResetHistoryEntity>,
            aiStreamState = t.aiStreamState,
            resetPreviewCounts = t.resetPreviewCounts,
            rosterImportPreview = t.rosterImportPreview,
            isBusy = t.isBusy,
            statusMessage = t.statusMessage,
            errorMessage = t.errorMessage,
            pendingShareIntent = t.pendingShareIntent,
            forgotPasswordOtp = t.forgotPasswordOtp
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = EnterprisePortalUiState()
    )

    init {
        viewModelScope.launch {
            repository.ensureEnterpriseBootstrapData()
        }
    }

    fun clearBanners() {
        transient.value = transient.value.copy(statusMessage = null, errorMessage = null)
    }

    fun consumeShareIntent() {
        transient.value = transient.value.copy(pendingShareIntent = null)
    }

    fun clearRosterImportPreview() {
        transient.value = transient.value.copy(rosterImportPreview = null)
    }

    // -------------------------------------------------------------------------
    // ADMIN AI CHATBOT (FIREBASE AI LOGIC + LIVE DB GROUNDING)
    // -------------------------------------------------------------------------

    fun askAdminChatbot(actor: EmployeeEntity, question: String, category: String = "GENERAL") {
        val clean = question.trim()
        if (clean.isBlank()) return
        if (actor.role != UserRole.ADMIN) {
            transient.value = transient.value.copy(errorMessage = "Admin AI Chatbot is restricted exclusively to Administrators.")
            return
        }
        viewModelScope.launch {
            val priorHistory = uiState.value.adminChatMessages
            transient.value = transient.value.copy(
                aiStreamState = AiChatStreamState.Streaming("Querying live database & consulting Gemini..."),
                errorMessage = null
            )
            try {
                repository.saveAdminChatMessage(actor, chatSessionId, "user", clean, category)
                val dbSnapshot = repository.buildAuthoritativeDatabaseContextForAdmin(actor)
                var latestText = ""
                aiChatbotService.streamAdminAnswer(
                    actor = actor,
                    userQuestion = clean,
                    liveDatabaseSnapshot = dbSnapshot,
                    previousHistory = priorHistory
                ).collect { chunk ->
                    latestText = chunk
                    transient.value = transient.value.copy(aiStreamState = AiChatStreamState.Streaming(chunk))
                }
                if (latestText.isNotBlank()) {
                    repository.saveAdminChatMessage(actor, chatSessionId, "model", latestText, category)
                }
                transient.value = transient.value.copy(aiStreamState = AiChatStreamState.Idle)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                val msg = err.message ?: "Unable to reach Gemini AI service. Check network and Firebase App Check."
                transient.value = transient.value.copy(
                    aiStreamState = AiChatStreamState.Error(msg),
                    errorMessage = msg
                )
            }
        }
    }

    fun clearAdminChat(actor: EmployeeEntity) {
        viewModelScope.launch {
            runCatching { repository.clearAdminChatHistory(actor) }
                .onSuccess {
                    transient.value = transient.value.copy(
                        aiStreamState = AiChatStreamState.Idle,
                        statusMessage = "Admin AI chat history cleared."
                    )
                }
                .onFailure { transient.value = transient.value.copy(errorMessage = it.message) }
        }
    }

    // -------------------------------------------------------------------------
    // PASSWORD MANAGEMENT & FIRST-TIME LOGIN
    // -------------------------------------------------------------------------

    fun changeOwnPassword(
        employee: EmployeeEntity,
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        onSuccess: (EmployeeEntity) -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            val res = repository.changeOwnPassword(employee, currentPassword, newPassword, confirmPassword)
            res.fold(
                onSuccess = { updated ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "Password updated securely. Mobile number can no longer be used as password."
                    )
                    onSuccess(updated)
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun submitForgotPassword(employeeCode: String, registeredMobile: String, reason: String, onSubmitted: () -> Unit = {}) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.submitForgotPasswordRequest(employeeCode, registeredMobile, reason).fold(
                onSuccess = {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "Password reset request submitted for ${it.employeeCode}. Admin will verify and issue a temporary credential."
                    )
                    onSubmitted()
                },
                onFailure = {
                    transient.value = transient.value.copy(isBusy = false, errorMessage = it.message)
                }
            )
        }
    }

    fun adminResetPassword(
        admin: EmployeeEntity,
        targetEmployeeId: String,
        tempPassword: String,
        requestId: String? = null,
        notes: String = "",
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.adminResetEmployeePassword(admin, targetEmployeeId, tempPassword, requestId, notes).fold(
                onSuccess = { msg ->
                    transient.value = transient.value.copy(statusMessage = msg)
                    onDone()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(errorMessage = err.message)
                }
            )
        }
    }

    fun adminForcePasswordChange(admin: EmployeeEntity, targetEmployeeId: String) {
        viewModelScope.launch {
            repository.adminForcePasswordChange(admin, targetEmployeeId).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = it) },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun adminUnlockAccount(admin: EmployeeEntity, targetEmployeeId: String) {
        viewModelScope.launch {
            repository.adminUnlockAccount(admin, targetEmployeeId).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = it) },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    // -------------------------------------------------------------------------
    // DYNAMIC ORG & SHIFT MASTER CONFIG
    // -------------------------------------------------------------------------

    fun saveCompany(actor: EmployeeEntity, existingId: String?, code: String, name: String, address: String, phone: String) {
        viewModelScope.launch {
            repository.saveCompany(actor, existingId, code, name, address, phone).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = "Saved company '${it.name}'.") },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun deleteOrDeactivateCompany(actor: EmployeeEntity, company: CompanyEntity) {
        viewModelScope.launch {
            repository.deleteOrDeactivateCompany(actor, company).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = it) },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun saveBuilding(actor: EmployeeEntity, existingId: String?, company: CompanyEntity, code: String, name: String, address: String) {
        viewModelScope.launch {
            repository.saveBuilding(actor, existingId, company, code, name, address).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = "Saved building '${it.name}'.") },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun deleteOrDeactivateBuilding(actor: EmployeeEntity, building: BuildingEntity) {
        viewModelScope.launch {
            repository.deleteOrDeactivateBuilding(actor, building).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = it) },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun saveOrgFloor(actor: EmployeeEntity, existingId: String?, building: BuildingEntity, code: String, name: String, sortOrder: Int) {
        viewModelScope.launch {
            repository.saveOrgFloor(actor, existingId, building, code, name, sortOrder).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = "Saved floor '${it.name}' under ${building.name}.") },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun deleteOrDeactivateOrgFloor(actor: EmployeeEntity, floor: OrgFloorEntity) {
        viewModelScope.launch {
            repository.deleteOrDeactivateOrgFloor(actor, floor).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = it) },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun saveMasterOption(actor: EmployeeEntity, existingId: String?, optionType: String, value: String) {
        viewModelScope.launch {
            repository.saveMasterOption(actor, existingId, optionType, value).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = "Saved $optionType: ${it.value}.") },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun toggleMasterOption(actor: EmployeeEntity, option: MasterOptionEntity, isActive: Boolean) {
        viewModelScope.launch {
            repository.toggleMasterOptionActive(actor, option, isActive).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = "Updated ${option.value}.") },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun saveShiftConfig(actor: EmployeeEntity, existingId: String?, code: String, name: String, start: String, end: String, isOff: Boolean) {
        viewModelScope.launch {
            repository.saveShiftConfig(actor, existingId, code, name, start, end, isOff).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = "Saved shift code '${it.code}'.") },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun deleteOrDeactivateShiftConfig(actor: EmployeeEntity, config: ShiftConfigEntity) {
        viewModelScope.launch {
            repository.deleteOrDeactivateShiftConfig(actor, config).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = it) },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun createEmployeeMaster(
        actor: EmployeeEntity,
        empCode: String,
        fullName: String,
        designation: String,
        department: String,
        companyName: String,
        buildingName: String,
        floorName: String,
        mobileNumber: String,
        role: String,
        supervisor: String,
        doj: String,
        category: String,
        onCreated: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.createEmployeeWithInitialMobilePassword(
                actor, empCode, fullName, designation, department, companyName,
                buildingName, floorName, mobileNumber, role, supervisor, doj, category
            ).fold(
                onSuccess = {
                    transient.value = transient.value.copy(
                        statusMessage = "Created ${it.employeeCode} (${it.fullName}). Initial password is their registered mobile number (must change on first login)."
                    )
                    onCreated()
                },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    // -------------------------------------------------------------------------
    // WEEKLY SHIFT ROSTER & REAL EXCEL IMPORT / EXPORT
    // -------------------------------------------------------------------------

    fun createOrOpenWeeklyRoster(
        actor: EmployeeEntity,
        weekStartIso: String,
        companyName: String,
        buildingName: String,
        floorName: String,
        autoPopulateEmployees: List<EmployeeEntity> = emptyList(),
        onReady: (WeeklyRosterEntity) -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.createOrOpenWeeklyRoster(actor, weekStartIso, companyName, buildingName, floorName).fold(
                onSuccess = { roster ->
                    if (autoPopulateEmployees.isNotEmpty()) {
                        repository.addStaffToWeeklyRoster(actor, roster, autoPopulateEmployees)
                    }
                    transient.value = transient.value.copy(statusMessage = "Weekly roster ready for week ${roster.weekStartDate}.")
                    onReady(roster)
                },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun addStaffToRoster(actor: EmployeeEntity, roster: WeeklyRosterEntity, employees: List<EmployeeEntity>) {
        viewModelScope.launch {
            repository.addStaffToWeeklyRoster(actor, roster, employees).fold(
                onSuccess = { count ->
                    transient.value = transient.value.copy(
                        statusMessage = if (count > 0) "Added $count staff member(s) to week ${roster.weekStartDate}." else "Selected staff are already in this weekly roster."
                    )
                },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun updateRosterShift(actor: EmployeeEntity, entry: WeeklyRosterEntryEntity, dayIndex: Int, shiftCode: String) {
        viewModelScope.launch {
            repository.updateRosterEntryShift(actor, entry, dayIndex, shiftCode).fold(
                onSuccess = {},
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun updateRosterStatus(actor: EmployeeEntity, roster: WeeklyRosterEntity, newStatus: String) {
        viewModelScope.launch {
            repository.updateRosterStatus(actor, roster, newStatus).fold(
                onSuccess = { transient.value = transient.value.copy(statusMessage = "Weekly roster ${it.weekStartDate} marked as ${it.status}.") },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun copyPreviousWeekRoster(actor: EmployeeEntity, targetWeekStartIso: String, onCopied: (WeeklyRosterEntity) -> Unit = {}) {
        viewModelScope.launch {
            repository.copyPreviousWeekRoster(actor, targetWeekStartIso).fold(
                onSuccess = { roster ->
                    transient.value = transient.value.copy(statusMessage = "Copied previous week's roster into week ${roster.weekStartDate}.")
                    onCopied(roster)
                },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun exportWeeklyRosterXlsx(weekStartIso: String, scopeTitle: String, entries: List<WeeklyRosterEntryEntity>, filePrefix: String = "KVWorkplace_Weekly_Roster") {
        viewModelScope.launch {
            runCatching {
                val file = repository.rosterExcelEngine.writeRosterXlsxToCache(weekStartIso, scopeTitle, entries, filePrefix)
                repository.buildShareFileIntent(file) to file
            }.fold(
                onSuccess = { (intent, file) ->
                    transient.value = transient.value.copy(
                        pendingShareIntent = intent,
                        statusMessage = "Exported ${file.fileName} (${file.recordCount} staff rows)."
                    )
                },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun downloadRosterTemplateXlsx(weekStartIso: String, sampleEmployees: List<EmployeeEntity>) {
        viewModelScope.launch {
            runCatching {
                val file = repository.rosterExcelEngine.writeTemplateXlsxToCache(
                    weekStartDate = weekStartIso,
                    sampleEmployees = sampleEmployees,
                    activeShiftCodes = uiState.value.shiftConfigs
                )
                repository.buildShareFileIntent(file) to file
            }.fold(
                onSuccess = { (intent, file) ->
                    transient.value = transient.value.copy(
                        pendingShareIntent = intent,
                        statusMessage = "Generated standard roster template: ${file.fileName}"
                    )
                },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun importRosterFromUri(uri: Uri, weekStartIso: String) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.rosterExcelEngine.readBytesFromUri(uri).fold(
                onSuccess = { (fileName, bytes) ->
                    val preview = repository.previewWeeklyRosterImport(fileName, bytes, weekStartIso)
                    transient.value = transient.value.copy(
                        isBusy = false,
                        rosterImportPreview = preview
                    )
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun downloadRosterImportErrors(preview: WeeklyRosterImportPreview) {
        viewModelScope.launch {
            runCatching {
                val file = repository.rosterExcelEngine.writeErrorReportCsvToCache(preview)
                repository.buildShareFileIntent(file) to file
            }.fold(
                onSuccess = { (intent, file) ->
                    transient.value = transient.value.copy(
                        pendingShareIntent = intent,
                        statusMessage = "Generated validation error report: ${file.fileName}"
                    )
                },
                onFailure = { transient.value = transient.value.copy(errorMessage = it.message) }
            )
        }
    }

    fun confirmRosterImport(actor: EmployeeEntity, confirmOverwrite: Boolean, onImported: (WeeklyRosterEntity) -> Unit = {}) {
        val preview = transient.value.rosterImportPreview ?: return
        viewModelScope.launch {
            repository.confirmWeeklyRosterImport(actor, preview, confirmOverwrite).fold(
                onSuccess = { roster ->
                    transient.value = transient.value.copy(
                        rosterImportPreview = null,
                        statusMessage = "Imported ${preview.validRows.size} staff rows into week ${roster.weekStartDate}."
                    )
                    onImported(roster)
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(errorMessage = err.message)
                }
            )
        }
    }

    // -------------------------------------------------------------------------
    // SUPER ADMIN COMPLETE DATA RESET
    // -------------------------------------------------------------------------

    fun loadResetPreview(actor: EmployeeEntity) {
        viewModelScope.launch {
            repository.previewResetCounts(actor).fold(
                onSuccess = { counts -> transient.value = transient.value.copy(resetPreviewCounts = counts) },
                onFailure = { err -> transient.value = transient.value.copy(errorMessage = err.message) }
            )
        }
    }

    fun executeCompleteDataReset(
        actor: EmployeeEntity,
        adminPassword: String,
        typedPhrase: String,
        resetScope: String = DataResetScope.OPERATIONAL,
        onCompleted: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.executeCompleteDataReset(actor, adminPassword, typedPhrase, resetScope).fold(
                onSuccess = { res ->
                    val refreshed = repository.previewResetCounts(actor).getOrNull()
                    transient.value = transient.value.copy(
                        isBusy = false,
                        resetPreviewCounts = refreshed,
                        statusMessage = "Data reset completed (${res.scope}). Backup saved before deletion."
                    )
                    onCompleted()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    // -------------------------------------------------------------------------
    // FORGOT PASSWORD OTP VERIFICATION FLOW
    // -------------------------------------------------------------------------

    fun clearForgotPasswordOtp() {
        transient.value = transient.value.copy(forgotPasswordOtp = null, errorMessage = null)
    }

    fun requestForgotPasswordOtp(
        employeeCode: String,
        registeredMobile: String,
        onDispatched: (ForgotPasswordOtpDispatch) -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.requestForgotPasswordOtp(employeeCode, registeredMobile).fold(
                onSuccess = { dispatch ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        forgotPasswordOtp = dispatch,
                        statusMessage = "6-digit OTP sent to verified mobile ${dispatch.maskedMobile}."
                    )
                    onDispatched(dispatch)
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun verifyForgotPasswordOtpAndReset(
        employeeCode: String,
        registeredMobile: String,
        otpCode: String,
        newPassword: String,
        confirmPassword: String,
        onCompleted: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.verifyForgotPasswordOtpAndReset(
                employeeCode = employeeCode,
                registeredMobile = registeredMobile,
                otpCode = otpCode,
                newPassword = newPassword,
                confirmPassword = confirmPassword
            ).fold(
                onSuccess = { msg ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        forgotPasswordOtp = null,
                        statusMessage = msg
                    )
                    onCompleted()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    // -------------------------------------------------------------------------
    // SUPER ADMIN: MULTI-ADMIN ACCOUNTS PER COMPANY
    // -------------------------------------------------------------------------

    fun createCompanyAdminAccount(
        superAdmin: EmployeeEntity,
        companyId: String,
        loginId: String,
        displayName: String,
        initialPassword: String,
        contactNumber: String = "+91 9000000000",
        permissionsCsv: String = "ALL",
        assignedSiteName: String = "",
        onCreated: (EmployeeEntity) -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.createCompanyAdminAccount(
                superAdmin = superAdmin,
                companyId = companyId,
                loginId = loginId,
                displayName = displayName,
                initialPassword = initialPassword,
                contactNumber = contactNumber,
                permissionsCsv = permissionsCsv,
                assignedSiteName = assignedSiteName
            ).fold(
                onSuccess = { created ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "Created Company Admin ${created.employeeCode} (${created.fullName}) for ${created.companyName}."
                    )
                    onCreated(created)
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun updateCompanyAdminAccount(
        superAdmin: EmployeeEntity,
        adminId: String,
        newLoginId: String,
        newDisplayName: String,
        newCompanyId: String,
        isActive: Boolean,
        permissionsCsv: String = "ALL",
        assignedSiteName: String? = null,
        onUpdated: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.updateCompanyAdminAccount(
                superAdmin = superAdmin,
                adminId = adminId,
                newLoginId = newLoginId,
                newDisplayName = newDisplayName,
                newCompanyId = newCompanyId,
                isActive = isActive,
                permissionsCsv = permissionsCsv,
                assignedSiteName = assignedSiteName
            ).fold(
                onSuccess = { updated ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "Updated Admin ${updated.employeeCode} (${updated.fullName}) under ${updated.companyName}."
                    )
                    onUpdated()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun deleteCompanyAdminAccount(
        superAdmin: EmployeeEntity,
        adminId: String,
        onDeleted: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.deleteCompanyAdminAccount(superAdmin, adminId).fold(
                onSuccess = { msg ->
                    transient.value = transient.value.copy(isBusy = false, statusMessage = msg)
                    onDeleted()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun resetCompanyAdminPassword(
        superAdmin: EmployeeEntity,
        adminId: String,
        newPassword: String,
        forceChangeOnNextLogin: Boolean = false,
        onReset: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.resetCompanyAdminPassword(
                superAdmin = superAdmin,
                adminId = adminId,
                newPassword = newPassword,
                forceChangeOnNextLogin = forceChangeOnNextLogin
            ).fold(
                onSuccess = { msg ->
                    transient.value = transient.value.copy(isBusy = false, statusMessage = msg)
                    onReset()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun toggleCompanyAdminActive(
        superAdmin: EmployeeEntity,
        adminId: String,
        isActive: Boolean
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.toggleCompanyAdminActive(superAdmin, adminId, isActive).fold(
                onSuccess = { updated ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "${updated.employeeCode} is now ${if (isActive) "ACTIVE" else "DEACTIVATED"}."
                    )
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun updateCompanyMaxAdminAccounts(
        superAdmin: EmployeeEntity,
        companyId: String,
        newLimit: Int,
        onUpdated: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.updateCompanyMaxAdminAccounts(superAdmin, companyId, newLimit).fold(
                onSuccess = { comp ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "Updated ${comp.name} max Admin limit to ${comp.maxAdminAccounts}."
                    )
                    onUpdated()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    fun updateCompanyStatusAndSubscription(
        superAdmin: EmployeeEntity,
        companyId: String,
        companyStatus: String,
        subscriptionPlan: String,
        subscriptionStatus: String,
        onUpdated: () -> Unit = {}
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true, errorMessage = null)
            repository.updateCompanyStatusAndSubscription(
                superAdmin = superAdmin,
                companyId = companyId,
                companyStatus = companyStatus,
                subscriptionPlan = subscriptionPlan,
                subscriptionStatus = subscriptionStatus
            ).fold(
                onSuccess = { comp ->
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusMessage = "${comp.name} updated (${comp.companyStatus} • ${comp.subscriptionPlan})."
                    )
                    onUpdated()
                },
                onFailure = { err ->
                    transient.value = transient.value.copy(isBusy = false, errorMessage = err.message)
                }
            )
        }
    }

    class Factory(
        private val repository: EnterprisePortalRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return EnterprisePortalViewModel(repository) as T
        }
    }
}
