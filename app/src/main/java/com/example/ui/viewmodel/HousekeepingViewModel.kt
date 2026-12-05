package com.example.ui.viewmodel

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.FloorAssignmentEntity
import com.example.data.local.HousekeepingZoneEntity
import com.example.data.local.QrScanLogEntity
import com.example.data.local.QrScanType
import com.example.data.repository.HousekeepingRepository
import com.example.data.repository.QrScanOutcome
import com.example.device.BulkQrImportPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HousekeepingUiState(
    val zones: List<HousekeepingZoneEntity> = emptyList(),
    val assignments: List<FloorAssignmentEntity> = emptyList(),
    val qrScans: List<QrScanLogEntity> = emptyList(),
    val complaints: List<CleaningComplaintEntity> = emptyList(),
    val bulkQrPreview: BulkQrImportPreview? = null,
    val lastBulkCreatedZoneIds: Set<String> = emptySet(),
    val statusBanner: String? = null,
    val warningDialogMessage: String? = null,
    val pendingShareIntent: Intent? = null,
    val isBusy: Boolean = false
)

private data class HousekeepingTransient(
    val bulkQrPreview: BulkQrImportPreview? = null,
    val lastBulkCreatedZoneIds: Set<String> = emptySet(),
    val statusBanner: String? = null,
    val warningDialogMessage: String? = null,
    val pendingShareIntent: Intent? = null,
    val isBusy: Boolean = false
)

class HousekeepingViewModel(
    private val repository: HousekeepingRepository
) : ViewModel() {

    private val transient = MutableStateFlow(HousekeepingTransient())

    val uiState: StateFlow<HousekeepingUiState> = combine(
        repository.allZonesFlow.distinctUntilChanged(),
        repository.allAssignmentsFlow.distinctUntilChanged(),
        repository.allQrScansFlow.distinctUntilChanged(),
        repository.allComplaintsFlow.distinctUntilChanged(),
        transient
    ) { zones, assignments, scans, complaints, t ->
        HousekeepingUiState(
            zones = zones,
            assignments = assignments,
            qrScans = scans,
            complaints = complaints,
            bulkQrPreview = t.bulkQrPreview,
            lastBulkCreatedZoneIds = t.lastBulkCreatedZoneIds,
            statusBanner = t.statusBanner,
            warningDialogMessage = t.warningDialogMessage,
            pendingShareIntent = t.pendingShareIntent,
            isBusy = t.isBusy
        )
    }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = HousekeepingUiState()
        )

    init {
        viewModelScope.launch {
            repository.ensureBootstrapHousekeepingData()
        }
    }

    fun clearBanner() {
        transient.value = transient.value.copy(statusBanner = null)
    }

    fun clearWarning() {
        transient.value = transient.value.copy(warningDialogMessage = null)
    }

    fun consumeShareIntent() {
        transient.value = transient.value.copy(pendingShareIntent = null)
    }

    fun showMessage(message: String) {
        transient.value = transient.value.copy(statusBanner = message)
    }

    fun createZone(
        actorCode: String,
        qrCode: String,
        building: String,
        floorName: String,
        wing: String,
        areaType: String,
        areaName: String
    ) {
        viewModelScope.launch {
            val res = repository.createHousekeepingZone(actorCode, qrCode, building, floorName, wing, areaType, areaName)
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Created location QR ${it.qrCode} (${it.displayLocation})." },
                    onFailure = { it.message ?: "Failed to create QR zone." }
                )
            )
        }
    }

    fun assignEmployeeToZone(
        actorCode: String,
        actorRole: String,
        zoneId: String,
        employeeId: String,
        scheduleType: String,
        shiftName: String
    ) {
        viewModelScope.launch {
            val res = repository.assignEmployeeToZone(actorCode, actorRole, zoneId, employeeId, scheduleType, shiftName)
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Assigned ${it.employeeCode} (${it.employeeName}) to ${it.floorName} • ${it.areaName}." },
                    onFailure = { it.message ?: "Failed to assign employee." }
                )
            )
        }
    }

    fun reassignEmployee(
        actorCode: String,
        actorRole: String,
        assignment: FloorAssignmentEntity,
        newEmployeeId: String,
        reason: String
    ) {
        viewModelScope.launch {
            val res = repository.reassignEmployeeForZone(actorCode, actorRole, assignment, newEmployeeId, reason)
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Reassigned ${it.floorName} • ${it.areaName} to ${it.employeeCode}." },
                    onFailure = { it.message ?: "Reassignment failed." }
                )
            )
        }
    }

    fun assignStaffToFloorArea(
        actorCode: String,
        actorRole: String,
        building: String,
        floorName: String,
        areaName: String,
        employeeId: String,
        scheduleType: String,
        shiftName: String,
        replaceExisting: Boolean,
        reason: String
    ) {
        viewModelScope.launch {
            val res = repository.assignStaffToDynamicFloorArea(
                actorCode = actorCode,
                actorRole = actorRole,
                building = building,
                floorName = floorName,
                areaName = areaName,
                employeeId = employeeId,
                scheduleType = scheduleType,
                shiftName = shiftName,
                replaceExisting = replaceExisting,
                reason = reason
            )
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = {
                        "Assigned ${it.employeeCode} (${it.employeeName}) to ${it.floorName} • ${it.areaName}. Synced to Supervisor & Complaints."
                    },
                    onFailure = { it.message ?: "Failed to assign staff to floor area." }
                )
            )
        }
    }

    fun transferFloorAssignment(
        actorCode: String,
        actorRole: String,
        assignment: FloorAssignmentEntity,
        targetFloorName: String,
        targetAreaName: String,
        reason: String
    ) {
        viewModelScope.launch {
            val res = repository.transferStaffFloorAssignment(
                actorCode = actorCode,
                actorRole = actorRole,
                existingAssignment = assignment,
                targetFloorName = targetFloorName,
                targetAreaName = targetAreaName,
                reason = reason
            )
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = {
                        "Transferred ${it.employeeCode} to ${it.floorName} • ${it.areaName}. History recorded."
                    },
                    onFailure = { it.message ?: "Floor transfer failed." }
                )
            )
        }
    }

    fun unassign(actorCode: String, actorRole: String, assignment: FloorAssignmentEntity) {
        viewModelScope.launch {
            val res = repository.unassignFloorAssignment(actorCode, actorRole, assignment)
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "Removed ${assignment.employeeCode} from ${assignment.floorName} • ${assignment.areaName}." },
                    onFailure = { it.message ?: "Unable to remove assignment." }
                )
            )
        }
    }

    fun scanLocationQr(
        employee: EmployeeEntity,
        rawPayload: String,
        scanType: String = QrScanType.CHECK_IN,
        includeOptionalLocation: Boolean = false
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            when (val outcome = repository.recordQrScan(employee, rawPayload, scanType, includeOptionalLocation)) {
                is QrScanOutcome.Success -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusBanner = outcome.message
                    )
                }

                is QrScanOutcome.UnauthorizedWarning -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        warningDialogMessage = outcome.message,
                        statusBanner = "Warning logged: Unassigned floor QR scanned."
                    )
                }

                is QrScanOutcome.Rejected -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusBanner = outcome.message
                    )
                }
            }
        }
    }

    fun verifyStaffPresence(supervisor: EmployeeEntity, scan: QrScanLogEntity) {
        viewModelScope.launch {
            repository.verifyPresenceBySupervisor(supervisor, scan)
            transient.value = transient.value.copy(
                statusBanner = "Verified ${scan.employeeCode} presence at ${scan.floorName} • ${scan.areaName}."
            )
        }
    }

    fun submitComplaint(
        reporter: EmployeeEntity,
        zoneId: String,
        category: String,
        description: String,
        priority: String,
        beforePhotoPath: String?,
        overrideEmployeeId: String? = null
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.submitWalkthroughComplaint(
                reporter = reporter,
                zoneId = zoneId,
                category = category,
                description = description,
                priority = priority,
                beforePhotoPath = beforePhotoPath,
                overrideEmployeeId = overrideEmployeeId
            )
            transient.value = transient.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = {
                        val target = it.assignedEmployeeCode?.let { code -> " -> Auto-assigned to $code (${it.assignedEmployeeName})" }
                            ?: " (Unassigned — Admin notified)"
                        "Submitted ${it.ticketCode}$target"
                    },
                    onFailure = { it.message ?: "Unable to submit complaint." }
                )
            )
        }
    }

    fun updateComplaintProgress(
        employee: EmployeeEntity,
        complaintId: String,
        nextStatus: String,
        afterPhotoPath: String? = null
    ) {
        viewModelScope.launch {
            val res = repository.updateComplaintStatusByStaff(employee, complaintId, nextStatus, afterPhotoPath)
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = { "${it.ticketCode} updated to ${com.example.data.local.ComplaintStatus.displayLabel(it.status)}." },
                    onFailure = { it.message ?: "Unable to update status." }
                )
            )
        }
    }

    fun reviewComplaint(
        supervisor: EmployeeEntity,
        complaintId: String,
        approve: Boolean,
        remarks: String
    ) {
        viewModelScope.launch {
            val res = repository.reviewComplaintBySupervisor(supervisor, complaintId, approve, remarks)
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = {
                        if (approve) "${it.ticketCode} verified and closed."
                        else "${it.ticketCode} rejected and returned to ${it.assignedEmployeeCode ?: "staff"}."
                    },
                    onFailure = { it.message ?: "Review failed." }
                )
            )
        }
    }

    fun reassignComplaint(
        actor: EmployeeEntity,
        complaintId: String,
        newEmployeeId: String?,
        requestOnly: Boolean
    ) {
        viewModelScope.launch {
            val res = repository.reassignComplaint(actor, complaintId, newEmployeeId, requestOnly)
            transient.value = transient.value.copy(
                statusBanner = res.fold(
                    onSuccess = {
                        if (requestOnly) "Reassignment requested for ${it.ticketCode}."
                        else "Reassigned ${it.ticketCode} to ${it.assignedEmployeeCode}."
                    },
                    onFailure = { it.message ?: "Reassignment failed." }
                )
            )
        }
    }

    fun shareHousekeepingPdf() {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.generateHousekeepingPdfForShare()
            transient.value = res.fold(
                onSuccess = { (file, intent) ->
                    transient.value.copy(
                        isBusy = false,
                        pendingShareIntent = intent,
                        statusBanner = "Generated PDF ${file.fileName} (${file.byteSize / 1024} KB)."
                    )
                },
                onFailure = {
                    transient.value.copy(
                        isBusy = false,
                        statusBanner = "PDF export failed: ${it.message}"
                    )
                }
            )
        }
    }

    fun saveHousekeepingPdfToUri(uri: Uri) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.saveHousekeepingPdfToUri(uri)
            transient.value = transient.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { bytes -> "Saved Housekeeping PDF report (${bytes / 1024} KB)." },
                    onFailure = { "PDF save failed: ${it.message}" }
                )
            )
        }
    }

    // -------------------------------------------------------------------------
    // Bulk QR Import, Generation & ZIP / Printable PDF Export
    // -------------------------------------------------------------------------

    fun previewBulkQrFile(
        actorRole: String,
        uri: Uri,
        fileName: String,
        defaultCompanyName: String
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.parseBulkQrImportUri(actorRole, uri, fileName, defaultCompanyName)
            transient.value = res.fold(
                onSuccess = { preview ->
                    transient.value.copy(
                        isBusy = false,
                        bulkQrPreview = preview
                    )
                },
                onFailure = { err ->
                    transient.value.copy(
                        isBusy = false,
                        bulkQrPreview = null,
                        statusBanner = err.message ?: "Unable to read uploaded QR file."
                    )
                }
            )
        }
    }

    fun dismissBulkQrPreview() {
        transient.value = transient.value.copy(bulkQrPreview = null)
    }

    fun confirmBulkQrImport(actorCode: String, actorRole: String) {
        val preview = transient.value.bulkQrPreview ?: return
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.commitBulkQrImport(actorCode, actorRole, preview)
            transient.value = res.fold(
                onSuccess = { created ->
                    transient.value.copy(
                        isBusy = false,
                        bulkQrPreview = null,
                        lastBulkCreatedZoneIds = created.map { it.id }.toSet(),
                        statusBanner = "Generated ${created.size} unique floor QR codes and synced to cloud. Ready to export ZIP or Printable PDF."
                    )
                },
                onFailure = { err ->
                    transient.value.copy(
                        isBusy = false,
                        statusBanner = err.message ?: "Bulk QR generation failed."
                    )
                }
            )
        }
    }

    fun exportBulkQrZip(
        actorRole: String,
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ) {
        if (zones.isEmpty()) {
            showMessage("Select at least one QR code to export.")
            return
        }
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.exportBulkQrZipForShare(actorRole, zones, companyName)
            transient.value = res.fold(
                onSuccess = { (file, intent) ->
                    transient.value.copy(
                        isBusy = false,
                        pendingShareIntent = intent,
                        statusBanner = "Exported ${zones.size} QR codes to ZIP (${file.byteSize / 1024} KB)."
                    )
                },
                onFailure = { err ->
                    transient.value.copy(
                        isBusy = false,
                        statusBanner = "ZIP export failed: ${err.message}"
                    )
                }
            )
        }
    }

    fun saveBulkQrZipToUri(
        actorRole: String,
        uri: Uri,
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ) {
        if (zones.isEmpty()) {
            showMessage("Select at least one QR code to save.")
            return
        }
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.saveBulkQrZipToUri(actorRole, uri, zones, companyName)
            transient.value = transient.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { bytes -> "Saved ${zones.size} QR codes ZIP (${bytes / 1024} KB)." },
                    onFailure = { "ZIP save failed: ${it.message}" }
                )
            )
        }
    }

    fun exportBulkQrPdf(
        actorRole: String,
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ) {
        if (zones.isEmpty()) {
            showMessage("Select at least one QR code to export.")
            return
        }
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.exportBulkQrPdfForShare(actorRole, zones, companyName)
            transient.value = res.fold(
                onSuccess = { (file, intent) ->
                    transient.value.copy(
                        isBusy = false,
                        pendingShareIntent = intent,
                        statusBanner = "Generated printable PDF for ${zones.size} QR codes (${file.byteSize / 1024} KB)."
                    )
                },
                onFailure = { err ->
                    transient.value.copy(
                        isBusy = false,
                        statusBanner = "Printable PDF failed: ${err.message}"
                    )
                }
            )
        }
    }

    fun saveBulkQrPdfToUri(
        actorRole: String,
        uri: Uri,
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ) {
        if (zones.isEmpty()) {
            showMessage("Select at least one QR code to save.")
            return
        }
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.saveBulkQrPdfToUri(actorRole, uri, zones, companyName)
            transient.value = transient.value.copy(
                isBusy = false,
                statusBanner = res.fold(
                    onSuccess = { bytes -> "Saved printable PDF for ${zones.size} QR codes (${bytes / 1024} KB)." },
                    onFailure = { "PDF save failed: ${it.message}" }
                )
            )
        }
    }

    fun downloadBulkQrTemplate(actorRole: String, companyName: String) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            val res = repository.downloadBulkQrTemplateForShare(actorRole, companyName)
            transient.value = res.fold(
                onSuccess = { (file, intent) ->
                    transient.value.copy(
                        isBusy = false,
                        pendingShareIntent = intent,
                        statusBanner = "Ready to share/save Excel template ${file.fileName}."
                    )
                },
                onFailure = { err ->
                    transient.value.copy(
                        isBusy = false,
                        statusBanner = "Template generation failed: ${err.message}"
                    )
                }
            )
        }
    }

    class Factory(
        private val repository: HousekeepingRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HousekeepingViewModel(repository) as T
        }
    }
}
