package com.example.device

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.AttendanceSessionEntity
import com.example.data.local.CallDurationEntity
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintStatus
import com.example.data.local.EmployeeEntity
import com.example.data.local.FloorAssignmentEntity
import com.example.data.local.LocationPingEntity
import com.example.data.local.ManagedDeviceEntity
import com.example.data.local.QrScanLogEntity
import com.example.data.local.UserRole
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class GeneratedReportFile(
    val file: File,
    val fileName: String,
    val mimeType: String,
    val byteSize: Long,
    val recordCount: Int
)

data class ParsedShiftRosterRow(
    val employeeCode: String,
    val fullName: String,
    val department: String,
    val designation: String,
    val shiftName: String,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val isActive: Boolean?
)

data class ShiftRosterImportResult(
    val updatedCount: Int,
    val skippedCount: Int,
    val updatedCodes: List<String>,
    val errors: List<String>
)

/**
 * Generates real Microsoft Excel OOXML (.xlsx) multi-sheet workbooks and UTF-8 CSV exports
 * covering Workforce Attendance, Location Audits, Call Durations, BYOD Devices, and
 * Housekeeping Operations (Floor Assignments, QR Scans, Complaints & Cleaning Performance).
 */
class ExcelReportExporter(private val context: Context) {

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val fileStampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    fun buildXlsxBytes(
        attendance: List<AttendanceSessionEntity>,
        locations: List<LocationPingEntity>,
        calls: List<CallDurationEntity>,
        devices: List<ManagedDeviceEntity>,
        assignments: List<FloorAssignmentEntity> = emptyList(),
        qrScans: List<QrScanLogEntity> = emptyList(),
        complaints: List<CleaningComplaintEntity> = emptyList()
    ): ByteArray {
        val attendanceRows = mutableListOf(
            listOf(
                "Session UUID", "Employee ID", "Employee Name", "Date",
                "Clock In", "Clock Out", "Break (min)", "Net Worked (hrs)",
                "Shift Status", "Site", "Geofence Verified", "Late Flag", "Sync Status"
            )
        )
        attendance.forEach { s ->
            val endMs = s.clockOutAt ?: System.currentTimeMillis()
            val netMinutes = (((endMs - s.clockInAt) / 60_000L) - s.breakMinutes).coerceAtLeast(0L)
            val workedHours = String.format(Locale.US, "%.2f", netMinutes / 60.0)
            attendanceRows += listOf(
                s.id,
                s.employeeCode,
                s.employeeName,
                s.dateKey,
                formatTs(s.clockInAt),
                s.clockOutAt?.let { formatTs(it) } ?: "IN_PROGRESS",
                s.breakMinutes.toString(),
                workedHours,
                s.status,
                s.siteName,
                if (s.withinGeofence) "VERIFIED" else "OUTSIDE",
                if (s.isLate) "LATE" else "ON_TIME",
                s.syncStatus
            )
        }

        val locationRows = mutableListOf(
            listOf(
                "Ping UUID", "Employee ID", "Timestamp", "Latitude", "Longitude",
                "Accuracy (m)", "Site", "Distance (m)", "Within Geofence", "Provider", "Sync Status"
            )
        )
        locations.forEach { l ->
            locationRows += listOf(
                l.id,
                l.employeeCode,
                formatTs(l.recordedAt),
                String.format(Locale.US, "%.6f", l.latitude),
                String.format(Locale.US, "%.6f", l.longitude),
                String.format(Locale.US, "%.1f", l.accuracyMeters),
                l.siteName,
                String.format(Locale.US, "%.1f", l.distanceToSiteMeters),
                if (l.withinGeofence) "YES" else "NO",
                l.provider,
                l.syncStatus
            )
        }

        val callRows = mutableListOf(
            listOf(
                "Call UUID", "Employee ID", "Started At", "Ended At",
                "Direction", "Category", "Duration (sec)", "Duration (mm:ss)",
                "Source", "Privacy Mode", "Sync Status"
            )
        )
        calls.forEach { c ->
            val mins = c.durationSeconds / 60
            val secs = c.durationSeconds % 60
            callRows += listOf(
                c.id,
                c.employeeCode,
                formatTs(c.startedAt),
                formatTs(c.endedAt),
                c.direction,
                c.category,
                c.durationSeconds.toString(),
                String.format(Locale.US, "%02d:%02d", mins, secs),
                c.source,
                if (c.privacyMasked) "DURATION_ONLY" else "STANDARD",
                c.syncStatus
            )
        }

        val deviceRows = mutableListOf(
            listOf(
                "Device UUID", "Employee ID", "Manufacturer", "Model", "Android OS",
                "Security Patch", "Work Profile", "Screen Lock", "Encrypted",
                "Compliance Status", "Last Seen", "Sync Status"
            )
        )
        devices.forEach { d ->
            deviceRows += listOf(
                d.id,
                d.employeeCode,
                d.manufacturer,
                d.deviceModel,
                d.androidVersion,
                d.securityPatch,
                if (d.isWorkProfile) "MANAGED_WORK_PROFILE" else "PERSONAL_BYOD",
                if (d.isScreenLockSecured) "SECURED" else "UNSECURED",
                if (d.isEncrypted) "ENCRYPTED" else "UNVERIFIED",
                d.complianceStatus,
                formatTs(d.lastSeenAt),
                d.syncStatus
            )
        }

        val assignmentRows = mutableListOf(
            listOf(
                "Assignment ID", "QR Code", "Building", "Floor", "Wing", "Area",
                "Employee ID", "Employee Name", "Schedule", "Shift", "Status",
                "Previous Employee", "Assigned By", "Date", "Timestamp", "Note"
            )
        )
        assignments.forEach { a ->
            assignmentRows += listOf(
                a.id,
                a.qrCode,
                a.building,
                a.floorName,
                a.wing,
                a.areaName,
                a.employeeCode,
                a.employeeName,
                a.scheduleType,
                a.shiftName,
                a.assignmentStatus,
                a.previousEmployeeCode ?: "-",
                "${a.assignedByCode} (${a.assignedByRole})",
                a.effectiveDateKey,
                formatTs(a.assignedAt),
                a.reassignmentNote
            )
        }

        val qrScanRows = mutableListOf(
            listOf(
                "Scan ID", "Date", "Employee ID", "Employee Name", "QR Code",
                "Floor", "Wing", "Area", "Scan Type", "Authorized",
                "Check-In Time", "Check-Out Time", "Supervisor Verified", "Warning"
            )
        )
        qrScans.forEach { q ->
            qrScanRows += listOf(
                q.id,
                q.dateKey,
                q.employeeCode,
                q.employeeName,
                q.qrCode,
                q.floorName,
                q.wing,
                q.areaName,
                q.scanType,
                if (q.isAuthorized) "YES" else "UNASSIGNED_WARNING",
                formatTs(q.scannedAt),
                q.checkOutAt?.let { formatTs(it) } ?: "ON_FLOOR",
                q.verifiedBySupervisorCode ?: "-",
                q.warningMessage
            )
        }

        val now = System.currentTimeMillis()
        val complaintRows = mutableListOf(
            listOf(
                "Ticket", "Building", "Floor", "Wing", "Area", "Category",
                "Priority", "Description", "Reported By", "Assigned Staff",
                "Status", "Overdue", "Reported At", "Due At", "Resolution (min)",
                "Before Photo", "After Photo", "Supervisor Remarks"
            )
        )
        complaints.forEach { c ->
            complaintRows += listOf(
                c.ticketCode,
                c.building,
                c.floorName,
                c.wing,
                c.areaName,
                c.category,
                c.priority,
                c.description,
                "${c.reportedByName} (${c.reportedByCode})",
                c.assignedEmployeeCode?.let { "$it (${c.assignedEmployeeName ?: ""})" } ?: "UNASSIGNED",
                ComplaintStatus.displayLabel(c.status),
                if (c.isOverdue(now)) "OVERDUE" else "ON_TRACK",
                formatTs(c.reportedAt),
                formatTs(c.dueAt),
                c.resolutionMinutes()?.toString() ?: "OPEN",
                if (!c.beforePhotoPath.isNullOrBlank()) File(c.beforePhotoPath).name else "None",
                if (!c.afterPhotoPath.isNullOrBlank()) File(c.afterPhotoPath).name else "None",
                c.rejectionRemarks
            )
        }

        val performanceRows = mutableListOf(
            listOf(
                "Employee ID", "Employee Name", "Total Complaints", "Verified Closed",
                "In Progress / Pending", "Overdue Count", "Avg Resolution (min)", "QR Check-Ins"
            )
        )
        val staffCodes = (complaints.mapNotNull { it.assignedEmployeeCode } + qrScans.map { it.employeeCode }).toSet().sorted()
        staffCodes.forEach { code ->
            val empComplaints = complaints.filter { it.assignedEmployeeCode == code }
            val empScans = qrScans.filter { it.employeeCode == code && it.isAuthorized }
            val name = empComplaints.firstOrNull()?.assignedEmployeeName
                ?: empScans.firstOrNull()?.employeeName ?: code
            val verified = empComplaints.count { it.status == ComplaintStatus.VERIFIED }
            val openCount = empComplaints.size - verified
            val overdue = empComplaints.count { it.isOverdue(now) }
            val avgMin = empComplaints.mapNotNull { it.resolutionMinutes() }.takeIf { it.isNotEmpty() }?.average()?.toInt()?.toString() ?: "N/A"
            performanceRows += listOf(
                code,
                name,
                empComplaints.size.toString(),
                verified.toString(),
                openCount.toString(),
                overdue.toString(),
                avgMin,
                empScans.size.toString()
            )
        }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            addZipEntry(zip, "[Content_Types].xml", contentTypesXml())
            addZipEntry(zip, "_rels/.rels", rootRelsXml())
            addZipEntry(zip, "xl/workbook.xml", workbookXml())
            addZipEntry(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml())
            addZipEntry(zip, "xl/styles.xml", stylesXml())
            addZipEntry(zip, "xl/worksheets/sheet1.xml", sheetXml(attendanceRows))
            addZipEntry(zip, "xl/worksheets/sheet2.xml", sheetXml(locationRows))
            addZipEntry(zip, "xl/worksheets/sheet3.xml", sheetXml(callRows))
            addZipEntry(zip, "xl/worksheets/sheet4.xml", sheetXml(deviceRows))
            addZipEntry(zip, "xl/worksheets/sheet5.xml", sheetXml(assignmentRows))
            addZipEntry(zip, "xl/worksheets/sheet6.xml", sheetXml(qrScanRows))
            addZipEntry(zip, "xl/worksheets/sheet7.xml", sheetXml(complaintRows))
            addZipEntry(zip, "xl/worksheets/sheet8.xml", sheetXml(performanceRows))
        }
        return baos.toByteArray()
    }

    fun buildCsvBytes(
        attendance: List<AttendanceSessionEntity>,
        calls: List<CallDurationEntity>
    ): ByteArray {
        val sb = StringBuilder()
        sb.appendLine("SECTION,RECORD_ID,EMPLOYEE_ID,EMPLOYEE_NAME,DATE_OR_CATEGORY,START_TIME,END_TIME,METRIC_VALUE,STATUS,SYNC_STATUS")
        attendance.forEach { s ->
            val endMs = s.clockOutAt ?: System.currentTimeMillis()
            val netMin = (((endMs - s.clockInAt) / 60_000L) - s.breakMinutes).coerceAtLeast(0L)
            sb.appendLine(
                listOf(
                    "ATTENDANCE",
                    s.id,
                    s.employeeCode,
                    s.employeeName,
                    s.dateKey,
                    formatTs(s.clockInAt),
                    s.clockOutAt?.let { formatTs(it) } ?: "ACTIVE",
                    "${netMin}m",
                    "${s.status}/${if (s.withinGeofence) "GEOFENCE_OK" else "REMOTE"}",
                    s.syncStatus
                ).joinToString(",") { csvEscape(it) }
            )
        }
        calls.forEach { c ->
            sb.appendLine(
                listOf(
                    "CALL_DURATION",
                    c.id,
                    c.employeeCode,
                    "DURATION_ONLY",
                    c.category,
                    formatTs(c.startedAt),
                    formatTs(c.endedAt),
                    "${c.durationSeconds}s",
                    c.direction,
                    c.syncStatus
                ).joinToString(",") { csvEscape(it) }
            )
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun writeXlsxToCache(
        attendance: List<AttendanceSessionEntity>,
        locations: List<LocationPingEntity>,
        calls: List<CallDurationEntity>,
        devices: List<ManagedDeviceEntity>,
        assignments: List<FloorAssignmentEntity> = emptyList(),
        qrScans: List<QrScanLogEntity> = emptyList(),
        complaints: List<CleaningComplaintEntity> = emptyList()
    ): GeneratedReportFile {
        val bytes = buildXlsxBytes(attendance, locations, calls, devices, assignments, qrScans, complaints)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val fileName = "KVWorkplace_Operations_Report_${fileStampFormat.format(Date())}.xlsx"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            byteSize = bytes.size.toLong(),
            recordCount = attendance.size + locations.size + calls.size + devices.size + assignments.size + qrScans.size + complaints.size
        )
    }

    fun writeCsvToCache(
        attendance: List<AttendanceSessionEntity>,
        calls: List<CallDurationEntity>
    ): GeneratedReportFile {
        val bytes = buildCsvBytes(attendance, calls)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val fileName = "KVWorkplace_Attendance_Calls_${fileStampFormat.format(Date())}.csv"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = "text/csv",
            byteSize = bytes.size.toLong(),
            recordCount = attendance.size + calls.size
        )
    }

    fun buildShiftRosterCsvBytes(employees: List<EmployeeEntity>): ByteArray {
        val sb = StringBuilder()
        sb.appendLine("Employee_ID,Full_Name,Department,Designation,Shift_Name,Start_Time,End_Time,Status")
        employees
            .filter { it.role == UserRole.EMPLOYEE }
            .sortedBy { it.employeeCode.uppercase(Locale.US) }
            .forEach { emp ->
                val startTime = String.format(Locale.US, "%02d:%02d", emp.shiftStartHour, emp.shiftStartMinute)
                val endTime = String.format(Locale.US, "%02d:%02d", emp.shiftEndHour, emp.shiftEndMinute)
                sb.appendLine(
                    listOf(
                        emp.employeeCode,
                        emp.fullName,
                        emp.department,
                        emp.designation,
                        emp.shiftName,
                        startTime,
                        endTime,
                        if (emp.isActive) "ACTIVE" else "SUSPENDED"
                    ).joinToString(",") { csvEscape(it) }
                )
            }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun writeShiftRosterCsvToCache(employees: List<EmployeeEntity>): GeneratedReportFile {
        val staff = employees.filter { it.role == UserRole.EMPLOYEE }
        val bytes = buildShiftRosterCsvBytes(staff)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val fileName = "KVWorkplace_Shift_Roster_${fileStampFormat.format(Date())}.csv"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = "text/csv",
            byteSize = bytes.size.toLong(),
            recordCount = staff.size
        )
    }

    fun readTextFromUri(uri: Uri): Result<String> {
        return runCatching {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Unable to open selected shift roster file.")
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    }

    /**
     * Parses an exported or Excel-edited Shift Roster CSV.
     * Supports:
     * - Standard 8-column export: Employee_ID, Full_Name, Department, Designation, Shift_Name, Start_Time, End_Time, Status
     * - Compact 4-column sheet:   Employee_ID, Shift_Name, Start_Time, End_Time
     * Accepts 24-hour times (07:00, 18:30), 12-hour AM/PM times (7:00 AM, 3:30 PM), or plain hour values (7, 15).
     */
    fun parseShiftRosterCsv(csvText: String): Pair<List<ParsedShiftRosterRow>, List<String>> {
        val cleaned = csvText.removePrefix("\uFEFF")
        val rawLines = cleaned
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .split("\n")
            .mapIndexed { idx, line -> idx + 1 to line }
            .filter { (_, line) -> line.isNotBlank() }

        if (rawLines.isEmpty()) {
            return emptyList<ParsedShiftRosterRow>() to listOf("Selected file is empty.")
        }

        val parsedRows = mutableListOf<ParsedShiftRosterRow>()
        val errors = mutableListOf<String>()

        var colEmpId = 0
        var colFullName = 1
        var colDepartment = 2
        var colDesignation = 3
        var colShiftName = 4
        var colStartTime = 5
        var colEndTime = 6
        var colStatus = 7

        val firstCols = splitCsvLine(rawLines.first().second).map { it.trim() }
        val hasHeader = firstCols.firstOrNull()?.lowercase(Locale.US)?.let { first ->
            first.contains("employee") || first == "id" || first.contains("emp_id") || first.contains("code")
        } == true

        if (hasHeader) {
            val normalizedHeaders = firstCols.map {
                it.lowercase(Locale.US).replace(" ", "_").replace("-", "_")
            }
            fun findCol(vararg keys: String): Int =
                normalizedHeaders.indexOfFirst { header -> keys.any { key -> header.contains(key) } }

            colEmpId = findCol("employee_id", "emp_id", "employee_code", "code", "id").takeIf { it >= 0 } ?: 0
            colFullName = findCol("full_name", "employee_name", "name")
            colDepartment = findCol("department", "dept")
            colDesignation = findCol("designation", "role", "title")
            colShiftName = findCol("shift_name", "shift").takeIf { it >= 0 }
                ?: if (firstCols.size <= 5) 1 else 4
            colStartTime = findCol("start_time", "shift_start", "start").takeIf { it >= 0 }
                ?: if (firstCols.size <= 5) 2 else 5
            colEndTime = findCol("end_time", "shift_end", "end").takeIf { it >= 0 }
                ?: if (firstCols.size <= 5) 3 else 6
            colStatus = findCol("status", "active")
        } else if (firstCols.size == 4) {
            colEmpId = 0
            colFullName = -1
            colDepartment = -1
            colDesignation = -1
            colShiftName = 1
            colStartTime = 2
            colEndTime = 3
            colStatus = -1
        }

        val dataLines = if (hasHeader) rawLines.drop(1) else rawLines
        for ((lineNo, line) in dataLines) {
            val cols = splitCsvLine(line).map { it.trim() }
            val empCode = cols.getOrNull(colEmpId).orEmpty().trim()
            if (empCode.isBlank()) {
                errors += "Row $lineNo: Missing Employee_ID."
                continue
            }

            val startRaw = cols.getOrNull(colStartTime).orEmpty().trim()
            val endRaw = cols.getOrNull(colEndTime).orEmpty().trim()
            val startPair = parseHourMinute(startRaw)
            val endPair = parseHourMinute(endRaw)

            if (startPair == null || endPair == null) {
                errors += "Row $lineNo ($empCode): Invalid Start_Time '$startRaw' or End_Time '$endRaw' (use HH:mm, e.g. 07:00)."
                continue
            }

            val formattedWindow = String.format(
                Locale.US,
                "%02d:%02d-%02d:%02d",
                startPair.first,
                startPair.second,
                endPair.first,
                endPair.second
            )
            val rawShiftName = cols.getOrNull(colShiftName).orEmpty().trim()
            val shiftName = rawShiftName.ifBlank { "Shift $formattedWindow" }

            val rawStatus = if (colStatus >= 0) cols.getOrNull(colStatus).orEmpty().trim().uppercase(Locale.US) else ""
            val isActive = when (rawStatus) {
                "ACTIVE", "TRUE", "YES", "1" -> true
                "SUSPENDED", "INACTIVE", "FALSE", "NO", "0" -> false
                else -> null
            }

            parsedRows += ParsedShiftRosterRow(
                employeeCode = empCode,
                fullName = if (colFullName >= 0) cols.getOrNull(colFullName).orEmpty().trim() else "",
                department = if (colDepartment >= 0) cols.getOrNull(colDepartment).orEmpty().trim() else "",
                designation = if (colDesignation >= 0) cols.getOrNull(colDesignation).orEmpty().trim() else "",
                shiftName = shiftName,
                startHour = startPair.first,
                startMinute = startPair.second,
                endHour = endPair.first,
                endMinute = endPair.second,
                isActive = isActive
            )
        }

        return parsedRows to errors
    }

    private fun splitCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result += current.toString()
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result += current.toString()
        return result
    }

    private fun parseHourMinute(raw: String): Pair<Int, Int>? {
        val trimmed = raw.trim().uppercase(Locale.US)
        if (trimmed.isBlank()) return null

        val isAm = trimmed.endsWith("AM")
        val isPm = trimmed.endsWith("PM")
        val core = trimmed
            .removeSuffix("AM")
            .removeSuffix("PM")
            .trim()

        val parts = core.split(":")
        val hourPart = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
        val minutePart = when (parts.size) {
            1 -> 0
            2, 3 -> parts[1].trim().toIntOrNull() ?: return null
            else -> return null
        }

        val resolvedHour = when {
            isAm -> if (hourPart == 12) 0 else hourPart
            isPm -> if (hourPart in 1..11) hourPart + 12 else hourPart
            else -> hourPart
        }

        if (resolvedHour !in 0..23 || minutePart !in 0..59) return null
        return resolvedHour to minutePart
    }

    fun writeBytesToUri(uri: Uri, bytes: ByteArray): Result<Long> {
        return runCatching {
            val stream: OutputStream = context.contentResolver.openOutputStream(uri)
                ?: error("Unable to open destination file stream")
            stream.use { it.write(bytes) }
            bytes.size.toLong()
        }
    }

    fun createShareIntent(report: GeneratedReportFile): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            report.file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = report.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "KV Workplace Workforce Report - ${report.fileName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun formatTs(ts: Long): String = isoFormat.format(Date(ts))

    private fun csvEscape(raw: String): String {
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    private fun addZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun colLetter(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun sheetXml(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { rowIdx, cols ->
            val excelRow = rowIdx + 1
            sb.append("""<row r="$excelRow">""")
            cols.forEachIndexed { colIdx, cellValue ->
                val ref = "${colLetter(colIdx)}$excelRow"
                val styleAttr = if (rowIdx == 0) """ s="1"""" else ""
                sb.append("""<c r="$ref" t="inlineStr"$styleAttr><is><t>${xmlEscape(cellValue)}</t></is></c>""")
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun contentTypesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
            <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
            <Default Extension="xml" ContentType="application/xml"/>
            <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
            <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
            <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/worksheets/sheet3.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/worksheets/sheet4.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/worksheets/sheet5.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/worksheets/sheet6.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/worksheets/sheet7.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            <Override PartName="/xl/worksheets/sheet8.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
        </Types>
    """.trimIndent()

    private fun rootRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
        </Relationships>
    """.trimIndent()

    private fun workbookXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
            <sheets>
                <sheet name="Attendance_Summary" sheetId="1" r:id="rId1"/>
                <sheet name="Location_Audit" sheetId="2" r:id="rId2"/>
                <sheet name="Call_Durations" sheetId="3" r:id="rId3"/>
                <sheet name="Device_Compliance" sheetId="4" r:id="rId4"/>
                <sheet name="Floor_Assignments" sheetId="5" r:id="rId5"/>
                <sheet name="QR_Scan_History" sheetId="6" r:id="rId6"/>
                <sheet name="Complaints_Report" sheetId="7" r:id="rId7"/>
                <sheet name="Cleaning_Performance" sheetId="8" r:id="rId8"/>
            </sheets>
        </workbook>
    """.trimIndent()

    private fun workbookRelsXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
            <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
            <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet3.xml"/>
            <Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet4.xml"/>
            <Relationship Id="rId5" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet5.xml"/>
            <Relationship Id="rId6" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet6.xml"/>
            <Relationship Id="rId7" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet7.xml"/>
            <Relationship Id="rId8" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet8.xml"/>
            <Relationship Id="rId9" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
        </Relationships>
    """.trimIndent()

    private fun stylesXml(): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
            <fonts count="2">
                <font><sz val="11"/><name val="Calibri"/></font>
                <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
            </fonts>
            <fills count="3">
                <fill><patternFill patternType="none"/></fill>
                <fill><patternFill patternType="gray125"/></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FF1D4ED8"/></patternFill></fill>
            </fills>
            <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
            <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
            <cellXfs count="2">
                <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
                <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
            </cellXfs>
        </styleSheet>
    """.trimIndent()
}
