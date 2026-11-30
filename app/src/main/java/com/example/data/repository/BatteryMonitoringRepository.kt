package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.SecurityAuditEntity
import com.example.data.local.BatteryAlertEntity
import com.example.data.local.BatteryAlertStatus
import com.example.data.local.BatteryAttributionStatus
import com.example.data.local.BatteryMonitorPolicyEntity
import com.example.data.local.BatteryMonitoringDao
import com.example.data.local.BatteryUsageRecordEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.OfficeOsDao
import com.example.data.local.UserRole
import com.example.device.BatteryCapabilitySnapshot
import com.example.device.BatteryMonitorEngine
import com.example.device.HousekeepingNotificationHelper
import com.example.device.ObservedAppBatteryTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class BatteryExportResult(
    val file: File,
    val fileName: String,
    val recordCount: Int,
    val shareIntent: Intent
)

/**
 * Manages Duty-Hours Application-Wise Battery Consumption Monitoring,
 * automated Supervisor alerts for excessive unauthorized app battery/usage during duty hours,
 * company-isolated Admin/Super Admin reporting, and OOXML (.xlsx) export.
 */
class BatteryMonitoringRepository(
    private val context: Context,
    private val batteryDao: BatteryMonitoringDao,
    private val officeOsDao: OfficeOsDao,
    private val engine: BatteryMonitorEngine
) {

    private val dateKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val isoFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val fileStampFmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    val allUsageRecordsFlow: Flow<List<BatteryUsageRecordEntity>> = batteryDao.observeAllUsageRecords()
    val allAlertsFlow: Flow<List<BatteryAlertEntity>> = batteryDao.observeAllAlerts()
    val policiesFlow: Flow<List<BatteryMonitorPolicyEntity>> = batteryDao.observePolicies()

    fun inspectCapabilities(): BatteryCapabilitySnapshot = engine.inspectCapabilities()

    suspend fun getPolicyForCompany(companyId: String): BatteryMonitorPolicyEntity = withContext(Dispatchers.IO) {
        val cleanId = companyId.ifBlank { "DEFAULT" }
        batteryDao.getPolicyForCompany(cleanId)
            ?: batteryDao.getPolicyForCompany("DEFAULT")
            ?: BatteryMonitorPolicyEntity(companyId = cleanId).also { batteryDao.upsertPolicy(it) }
    }

    suspend fun updatePolicy(
        actor: EmployeeEntity,
        companyId: String,
        enabled: Boolean,
        unauthorizedBatteryPercentThreshold: Double,
        unauthorizedForegroundMinutesThreshold: Int,
        notifySupervisorOnExcessiveUsage: Boolean,
        dutyHoursOnly: Boolean
    ): Result<BatteryMonitorPolicyEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.ADMIN) { "Only Admin or Super Admin can modify battery monitoring thresholds." }
            val isSuper = actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true)
            val targetCompanyId = if (isSuper) companyId.ifBlank { "DEFAULT" } else actor.companyId.ifBlank { "DEFAULT" }
            require(unauthorizedBatteryPercentThreshold in 1.0..100.0) {
                "Battery threshold must be between 1% and 100%."
            }
            require(unauthorizedForegroundMinutesThreshold in 5..480) {
                "Foreground duration threshold must be between 5 and 480 minutes."
            }

            val existing = batteryDao.getPolicyForCompany(targetCompanyId)
            val updated = (existing ?: BatteryMonitorPolicyEntity(companyId = targetCompanyId)).copy(
                companyId = targetCompanyId,
                enabled = enabled,
                unauthorizedBatteryPercentThreshold = unauthorizedBatteryPercentThreshold,
                unauthorizedForegroundMinutesThreshold = unauthorizedForegroundMinutesThreshold,
                notifySupervisorOnExcessiveUsage = notifySupervisorOnExcessiveUsage,
                dutyHoursOnly = dutyHoursOnly,
                updatedByCode = actor.employeeCode,
                updatedAt = System.currentTimeMillis()
            )
            batteryDao.upsertPolicy(updated)
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = actor.employeeCode,
                    action = "BATTERY_POLICY_UPDATED",
                    detail = "Updated battery monitoring policy for $targetCompanyId: enabled=$enabled, pctThreshold=$unauthorizedBatteryPercentThreshold%, minThreshold=${unauthorizedForegroundMinutesThreshold}m, dutyOnly=$dutyHoursOnly."
                )
            )
            updated
        }
    }

    /**
     * Captures live duty-hours observations from the Android device.
     * Strictly enforces duty-hours-only monitoring: returns empty list if no active shift exists.
     */
    suspend fun captureDutyBatterySnapshot(
        employee: EmployeeEntity,
        activeSession: AttendanceSessionEntity?
    ): Result<List<BatteryUsageRecordEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val policy = getPolicyForCompany(employee.companyId)
            if (!policy.enabled) return@runCatching emptyList()
            if (policy.dutyHoursOnly && activeSession == null) return@runCatching emptyList()

            val now = System.currentTimeMillis()
            val windowStart = activeSession?.clockInAt ?: (now - 30 * 60_000L)
            val approvedPackages = officeOsDao.getAllowedAppsSnapshot()
                .filter { it.isEnabled }
                .map { it.packageName }
                .toSet()

            val observations = engine.collectDutyWindowObservations(
                windowStartAt = windowStart,
                windowEndAt = now,
                approvedPackages = approvedPackages
            )
            recordBatteryTelemetrySnapshot(
                employee = employee,
                activeSession = activeSession,
                observations = observations,
                monitoringStartAt = windowStart,
                monitoringEndAt = now
            ).getOrThrow()
        }
    }

    /**
     * Persists real device or enterprise/Knox battery telemetry observations for an employee
     * during duty hours, and automatically fires Supervisor alerts when an unauthorized app
     * exceeds configured thresholds.
     */
    suspend fun recordBatteryTelemetrySnapshot(
        employee: EmployeeEntity,
        activeSession: AttendanceSessionEntity?,
        observations: List<ObservedAppBatteryTelemetry>,
        monitoringStartAt: Long,
        monitoringEndAt: Long,
        deviceBatteryStartPct: Int? = null,
        deviceBatteryEndPct: Int? = null
    ): Result<List<BatteryUsageRecordEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val policy = getPolicyForCompany(employee.companyId)
            if (!policy.enabled) return@runCatching emptyList()
            if (policy.dutyHoursOnly && activeSession == null) {
                return@runCatching emptyList()
            }

            val caps = engine.inspectCapabilities()
            val dateKey = activeSession?.dateKey ?: dateKeyFmt.format(Date(monitoringEndAt))
            val startPct = deviceBatteryStartPct ?: caps.deviceBatteryPct
            val endPct = deviceBatteryEndPct ?: caps.deviceBatteryPct

            val records = observations.map { obs ->
                // Strictly validate honesty: if batteryPercent and estimatedMah are null, status MUST be DATA_UNAVAILABLE
                val safeStatus = if (obs.batteryPercent != null || obs.estimatedMah != null) {
                    obs.attributionStatus
                } else {
                    BatteryAttributionStatus.DATA_UNAVAILABLE
                }
                BatteryUsageRecordEntity(
                    companyId = employee.companyId.ifBlank { "COMP-CARELON" },
                    companyName = employee.companyName.ifBlank { "Carelon" },
                    employeeId = employee.id,
                    employeeCode = employee.employeeCode,
                    employeeName = employee.fullName,
                    siteName = activeSession?.siteName ?: employee.workLocation,
                    buildingName = employee.buildingName,
                    floorName = employee.assignedFloorName,
                    dateKey = dateKey,
                    packageName = obs.packageName,
                    appName = obs.appName,
                    appCategory = obs.appCategory,
                    isUnauthorizedApp = obs.isUnauthorizedApp,
                    batteryPercent = if (safeStatus == BatteryAttributionStatus.REPORTED) obs.batteryPercent else null,
                    estimatedMah = if (safeStatus == BatteryAttributionStatus.REPORTED) obs.estimatedMah else null,
                    attributionStatus = safeStatus,
                    foregroundMinutes = obs.foregroundMinutes.coerceAtLeast(0),
                    backgroundMinutes = obs.backgroundMinutes.coerceAtLeast(0),
                    deviceBatteryStartPct = startPct,
                    deviceBatteryEndPct = endPct,
                    monitoringStartAt = monitoringStartAt,
                    monitoringEndAt = monitoringEndAt,
                    deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    androidVersion = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT}",
                    enforcementCapability = caps.enforcementCapability,
                    recordedAt = System.currentTimeMillis()
                )
            }

            if (records.isNotEmpty()) {
                batteryDao.insertUsageRecords(records)
                evaluateAndTriggerSupervisorAlerts(employee, records, policy)
            }
            records
        }
    }

    private suspend fun evaluateAndTriggerSupervisorAlerts(
        employee: EmployeeEntity,
        records: List<BatteryUsageRecordEntity>,
        policy: BatteryMonitorPolicyEntity
    ) {
        if (!policy.notifySupervisorOnExcessiveUsage) return
        val existingAlerts = batteryDao.getAllAlertsSnapshot()
        val supervisorLookup = resolveAssignedSupervisor(employee)

        records.filter { it.isUnauthorizedApp }.forEach { record ->
            val exceedsBatteryPct = record.attributionStatus == BatteryAttributionStatus.REPORTED &&
                (record.batteryPercent ?: 0.0) >= policy.unauthorizedBatteryPercentThreshold
            val exceedsForegroundDuration = record.foregroundMinutes >= policy.unauthorizedForegroundMinutesThreshold

            if (!exceedsBatteryPct && !exceedsForegroundDuration) return@forEach

            // Deduplicate active alert for same employee + package within the last 30 minutes
            val recentDuplicate = existingAlerts.any {
                it.employeeId == employee.id &&
                    it.packageName == record.packageName &&
                    it.status == BatteryAlertStatus.ACTIVE &&
                    (System.currentTimeMillis() - it.createdAt) < 30 * 60_000L
            }
            if (recentDuplicate) return@forEach

            val batteryDetail = record.displayBatteryValue
            val alertMessage = buildString {
                append("${employee.fullName} (${employee.employeeCode}) used unauthorized app ${record.appName} during duty hours. ")
                if (exceedsBatteryPct) {
                    append("Battery consumption: $batteryDetail (threshold ${String.format(Locale.US, "%.0f", policy.unauthorizedBatteryPercentThreshold)}%). ")
                } else {
                    append("Battery attribution: $batteryDetail. ")
                }
                append("Active duration: ${record.foregroundMinutes} min.")
            }

            val alert = BatteryAlertEntity(
                companyId = record.companyId,
                companyName = record.companyName,
                employeeId = employee.id,
                employeeCode = employee.employeeCode,
                employeeName = employee.fullName,
                supervisorCode = supervisorLookup.first,
                supervisorName = supervisorLookup.second,
                buildingName = record.buildingName,
                floorName = record.floorName,
                packageName = record.packageName,
                appName = record.appName,
                batteryPercent = record.batteryPercent,
                estimatedMah = record.estimatedMah,
                attributionStatus = record.attributionStatus,
                foregroundMinutes = record.foregroundMinutes,
                monitoringDurationMinutes = record.monitoringDurationMinutes,
                thresholdPercent = policy.unauthorizedBatteryPercentThreshold,
                status = BatteryAlertStatus.ACTIVE,
                message = alertMessage
            )
            batteryDao.upsertAlert(alert)

            HousekeepingNotificationHelper.notifyEvent(
                context = context,
                title = "Duty Battery Alert • ${record.appName}",
                message = alertMessage,
                notificationId = (alert.id.hashCode() and 0x7FFFFFFF)
            )

            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = "BATTERY_MONITOR",
                    action = "SUPERVISOR_BATTERY_ALERT_TRIGGERED",
                    detail = "Alerted supervisor ${supervisorLookup.first.ifBlank { "ASSIGNED" }}: $alertMessage"
                )
            )
        }
    }

    private suspend fun resolveAssignedSupervisor(employee: EmployeeEntity): Pair<String, String> {
        val allEmployees = officeOsDao.getAllEmployeesSnapshot()
        val companySupervisors = allEmployees.filter {
            it.role == UserRole.SUPERVISOR &&
                it.isActive &&
                (it.companyId == employee.companyId || it.companyName.equals(employee.companyName, ignoreCase = true))
        }
        val assigned = employee.reportingSupervisor.trim()
        val matched = if (assigned.isNotBlank()) {
            companySupervisors.firstOrNull {
                it.employeeCode.equals(assigned, ignoreCase = true) ||
                    it.fullName.equals(assigned, ignoreCase = true) ||
                    assigned.contains(it.employeeCode, ignoreCase = true) ||
                    assigned.contains(it.fullName, ignoreCase = true)
            }
        } else {
            null
        } ?: companySupervisors.firstOrNull()

        return if (matched != null) {
            matched.employeeCode to matched.fullName
        } else {
            assigned to assigned
        }
    }

    suspend fun updateAlertStatus(
        actor: EmployeeEntity,
        alertId: String,
        newStatus: String
    ): Result<BatteryAlertEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.SUPERVISOR || actor.role == UserRole.ADMIN) {
                "Only Supervisors or Admins can acknowledge or resolve battery alerts."
            }
            val existing = batteryDao.findAlertById(alertId) ?: error("Battery alert not found.")
            val isSuper = actor.role == UserRole.ADMIN &&
                (actor.isSuperAdmin || actor.employeeCode.equals("admin", ignoreCase = true))
            if (!isSuper) {
                require(
                    existing.companyId == actor.companyId ||
                        existing.companyName.equals(actor.companyName, ignoreCase = true)
                ) {
                    "Cross-company access denied for battery alerts."
                }
            }
            val updated = existing.copy(
                status = newStatus,
                acknowledgedBy = actor.employeeCode,
                acknowledgedAt = System.currentTimeMillis()
            )
            batteryDao.upsertAlert(updated)
            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = actor.employeeCode,
                    action = "BATTERY_ALERT_$newStatus",
                    detail = "Marked battery alert for ${existing.employeeCode} (${existing.appName}) as $newStatus."
                )
            )
            updated
        }
    }

    /**
     * Generates a real Microsoft Excel (.xlsx) workbook with Application Usage & Supervisor Alerts sheets.
     */
    suspend fun exportBatteryReportXlsx(
        actor: EmployeeEntity,
        records: List<BatteryUsageRecordEntity>,
        alerts: List<BatteryAlertEntity>,
        scopeLabel: String
    ): Result<BatteryExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(actor.role == UserRole.ADMIN || actor.role == UserRole.SUPERVISOR) {
                "Only authorized Admins or Supervisors can export battery consumption reports."
            }
            val safeLabel = scopeLabel.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "ALL" }
            val fileName = "KV_Battery_Report_${safeLabel}_${fileStampFmt.format(Date())}.xlsx"
            val exportDir = File(context.cacheDir, "reports").apply { mkdirs() }
            val outFile = File(exportDir, fileName)

            val usageRows = mutableListOf(
                listOf(
                    "Company", "Employee ID", "Employee Name", "Date", "Site", "Building", "Floor",
                    "App Name", "Package Name", "Category", "Unauthorized", "Battery Consumption",
                    "Attribution Status", "Foreground (min)", "Background (min)", "Monitoring Start",
                    "Monitoring End", "Device Model", "Android Version", "Capability"
                )
            )
            records.forEach { r ->
                usageRows += listOf(
                    r.companyName,
                    r.employeeCode,
                    r.employeeName,
                    r.dateKey,
                    r.siteName,
                    r.buildingName,
                    r.floorName,
                    r.appName,
                    r.packageName,
                    r.appCategory,
                    if (r.isUnauthorizedApp) "YES" else "NO",
                    r.displayBatteryValue,
                    r.attributionStatus,
                    r.foregroundMinutes.toString(),
                    r.backgroundMinutes.toString(),
                    isoFmt.format(Date(r.monitoringStartAt)),
                    isoFmt.format(Date(r.monitoringEndAt)),
                    r.deviceModel,
                    r.androidVersion,
                    r.enforcementCapability
                )
            }

            val alertRows = mutableListOf(
                listOf(
                    "Company", "Employee ID", "Employee Name", "Supervisor", "Building", "Floor",
                    "App Name", "Package Name", "Battery Details", "Foreground (min)",
                    "Threshold (%)", "Status", "Message", "Created At", "Actioned By"
                )
            )
            alerts.forEach { a ->
                alertRows += listOf(
                    a.companyName,
                    a.employeeCode,
                    a.employeeName,
                    a.supervisorCode.ifBlank { a.supervisorName },
                    a.buildingName,
                    a.floorName,
                    a.appName,
                    a.packageName,
                    a.displayBatteryValue,
                    a.foregroundMinutes.toString(),
                    String.format(Locale.US, "%.1f", a.thresholdPercent),
                    a.status,
                    a.message,
                    isoFmt.format(Date(a.createdAt)),
                    a.acknowledgedBy.orEmpty()
                )
            }

            val xlsxBytes = buildMultiSheetXlsx(
                listOf(
                    "App Battery Usage" to usageRows,
                    "Supervisor Alerts" to alertRows
                )
            )
            outFile.writeBytes(xlsxBytes)

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "KV Workplace Battery Consumption Report ($scopeLabel)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            officeOsDao.insertAuditLog(
                SecurityAuditEntity(
                    actorCode = actor.employeeCode,
                    action = "BATTERY_REPORT_EXPORTED",
                    detail = "Exported $fileName (${records.size} usage rows, ${alerts.size} alerts)."
                )
            )

            BatteryExportResult(
                file = outFile,
                fileName = fileName,
                recordCount = records.size,
                shareIntent = Intent.createChooser(shareIntent, "Share Battery Report (.xlsx)")
            )
        }
    }

    private fun buildMultiSheetXlsx(sheets: List<Pair<String, List<List<String>>>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            fun addEntry(path: String, xml: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val sheetOverrides = sheets.indices.joinToString("") { idx ->
                """<Override PartName="/xl/worksheets/sheet${idx + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            addEntry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
$sheetOverrides
</Types>"""
            )
            addEntry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            val sheetDefs = sheets.mapIndexed { idx, (name, _) ->
                """<sheet name="${escapeXml(name.take(31))}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("")
            addEntry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets>$sheetDefs</sheets>
</workbook>"""
            )
            val sheetRels = sheets.indices.joinToString("") { idx ->
                """<Relationship Id="rId${idx + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${idx + 1}.xml"/>"""
            }
            addEntry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$sheetRels</Relationships>"""
            )
            sheets.forEachIndexed { idx, (_, rows) ->
                val sb = StringBuilder()
                sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                rows.forEachIndexed { rowIdx, cols ->
                    sb.append("""<row r="${rowIdx + 1}">""")
                    cols.forEachIndexed { colIdx, value ->
                        val ref = "${columnLetter(colIdx)}${rowIdx + 1}"
                        sb.append("""<c r="$ref" t="inlineStr"><is><t>${escapeXml(value)}</t></is></c>""")
                    }
                    sb.append("</row>")
                }
                sb.append("</sheetData></worksheet>")
                addEntry("xl/worksheets/sheet${idx + 1}.xml", sb.toString())
            }
        }
        return baos.toByteArray()
    }

    private fun columnLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.toString()
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
