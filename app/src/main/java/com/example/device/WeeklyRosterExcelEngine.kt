package com.example.device

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.example.data.local.EmployeeEntity
import com.example.data.local.ShiftConfigEntity
import com.example.data.local.WeeklyRosterEntity
import com.example.data.local.WeeklyRosterEntryEntity
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class RosterImportValidRow(
    val rowNumber: Int,
    val employee: EmployeeEntity,
    val monShift: String,
    val tueShift: String,
    val wedShift: String,
    val thuShift: String,
    val friShift: String,
    val satShift: String,
    val sunShift: String
)

data class RosterImportInvalidRow(
    val rowNumber: Int,
    val employeeCode: String,
    val employeeName: String,
    val errors: List<String>
)

data class WeeklyRosterImportPreview(
    val fileName: String,
    val weekStartDate: String,
    val totalRows: Int,
    val validRows: List<RosterImportValidRow>,
    val invalidRows: List<RosterImportInvalidRow>,
    val existingRosterForWeek: WeeklyRosterEntity?
) {
    val hasErrors: Boolean get() = invalidRows.isNotEmpty()
    val requiresOverwriteConfirmation: Boolean get() = existingRosterForWeek != null
}

/**
 * Real OOXML (.xlsx) & CSV Weekly Office Reporting Duty Roster engine.
 *
 * Columns:
 * EMP ID | Employee Name | Designation | Monday (Date) | Tuesday (Date) |
 * Wednesday (Date) | Thursday (Date) | Friday (Date) | Saturday (Date) | Sunday (Date)
 */
class WeeklyRosterExcelEngine(private val context: Context) {

    companion object {
        const val XLSX_MIME_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val CSV_MIME_TYPE = "text/csv"
        private val DAY_LABELS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

        fun normalizeToMonday(dateIso: String): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val parsed = runCatching { fmt.parse(dateIso.trim()) }.getOrNull() ?: Date()
            val cal = Calendar.getInstance().apply {
                time = parsed
                firstDayOfWeek = Calendar.MONDAY
                val dow = get(Calendar.DAY_OF_WEEK)
                val diff = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
                add(Calendar.DAY_OF_MONTH, diff)
            }
            return fmt.format(cal.time)
        }

        fun currentWeekMondayIso(): String =
            normalizeToMonday(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))

        fun weekDatesFromMonday(weekStartIso: String): List<String> {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val monday = runCatching { fmt.parse(normalizeToMonday(weekStartIso)) }.getOrNull() ?: Date()
            val cal = Calendar.getInstance().apply { time = monday }
            return List(7) { idx ->
                if (idx > 0) cal.add(Calendar.DAY_OF_MONTH, 1)
                fmt.format(cal.time)
            }
        }

        fun weekDateHeaders(weekStartIso: String): List<String> {
            val dates = weekDatesFromMonday(weekStartIso)
            val inFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val outFmt = SimpleDateFormat("dd MMM", Locale.US)
            return DAY_LABELS.mapIndexed { idx, day ->
                val short = runCatching { outFmt.format(inFmt.parse(dates[idx])!!) }.getOrDefault(dates[idx])
                "$day ($short)"
            }
        }

        fun weekEndFromMonday(weekStartIso: String): String =
            weekDatesFromMonday(weekStartIso).last()
    }

    private val stampFormat = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)

    fun buildRosterXlsxBytes(
        weekStartDate: String,
        scopeTitle: String,
        entries: List<WeeklyRosterEntryEntity>
    ): ByteArray {
        val monday = normalizeToMonday(weekStartDate)
        val dayHeaders = weekDateHeaders(monday)
        val generatedOn = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val headers = listOf("EMP ID", "Employee Name", "Designation") + dayHeaders
        val metaRows = listOf(
            listOf("Weekly Shift Roster", scopeTitle, "Week Starting: $monday", "Week Ending: ${weekEndFromMonday(monday)}", "Generated: $generatedOn")
        )
        val dataRows = entries
            .sortedBy { it.employeeCode }
            .map { e ->
                listOf(
                    e.employeeCode,
                    e.employeeName,
                    e.designation,
                    e.monShift,
                    e.tueShift,
                    e.wedShift,
                    e.thuShift,
                    e.friShift,
                    e.satShift,
                    e.sunShift
                )
            }
        return buildSingleSheetXlsx("Weekly_Shift_Roster", metaRows, headers, dataRows)
    }

    fun writeRosterXlsxToCache(
        weekStartDate: String,
        scopeTitle: String,
        entries: List<WeeklyRosterEntryEntity>,
        filePrefix: String = "KVWorkplace_Weekly_Roster"
    ): GeneratedReportFile {
        val monday = normalizeToMonday(weekStartDate)
        val bytes = buildRosterXlsxBytes(monday, scopeTitle, entries)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val safePrefix = filePrefix.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val fileName = "${safePrefix}_${monday}_${stampFormat.format(Date())}.xlsx"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = XLSX_MIME_TYPE,
            byteSize = bytes.size.toLong(),
            recordCount = entries.size
        )
    }

    fun buildTemplateXlsxBytes(
        weekStartDate: String,
        sampleEmployees: List<EmployeeEntity>,
        activeShiftCodes: List<ShiftConfigEntity>
    ): ByteArray {
        val monday = normalizeToMonday(weekStartDate)
        val dayHeaders = weekDateHeaders(monday)
        val workCode = activeShiftCodes.firstOrNull { !it.isOffOrLeave && it.isActive }?.code ?: "A"
        val offCode = activeShiftCodes.firstOrNull { it.isOffOrLeave && it.isActive }?.code ?: "WO"
        val headers = listOf("EMP ID", "Employee Name", "Designation") + dayHeaders
        val metaRows = listOf(
            listOf(
                "Weekly Shift Roster Template",
                "Week Starting: $monday",
                "Allowed Codes: ${activeShiftCodes.filter { it.isActive }.joinToString(", ") { it.code }}"
            )
        )
        val sampleRows = if (sampleEmployees.isNotEmpty()) {
            sampleEmployees.take(5).map { emp ->
                listOf(emp.employeeCode, emp.fullName, emp.designation, workCode, workCode, workCode, workCode, workCode, workCode, offCode)
            }
        } else {
            listOf(
                listOf("EMP001", "Sample Staff", "Housekeeping Associate", workCode, workCode, workCode, workCode, workCode, workCode, offCode)
            )
        }
        return buildSingleSheetXlsx("Weekly_Roster_Template", metaRows, headers, sampleRows)
    }

    fun writeTemplateXlsxToCache(
        weekStartDate: String,
        sampleEmployees: List<EmployeeEntity>,
        activeShiftCodes: List<ShiftConfigEntity>
    ): GeneratedReportFile {
        val monday = normalizeToMonday(weekStartDate)
        val bytes = buildTemplateXlsxBytes(monday, sampleEmployees, activeShiftCodes)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val fileName = "KVWorkplace_Weekly_Roster_Template_${monday}.xlsx"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = XLSX_MIME_TYPE,
            byteSize = bytes.size.toLong(),
            recordCount = sampleEmployees.take(5).size.coerceAtLeast(1)
        )
    }

    fun writeErrorReportCsvToCache(preview: WeeklyRosterImportPreview): GeneratedReportFile {
        val sb = StringBuilder()
        sb.appendLine("Row Number,EMP ID,Employee Name,Validation Errors")
        preview.invalidRows.forEach { bad ->
            val err = bad.errors.joinToString("; ").replace("\"", "\"\"")
            val name = bad.employeeName.replace("\"", "\"\"")
            sb.appendLine("${bad.rowNumber},\"${bad.employeeCode}\",\"$name\",\"$err\"")
        }
        val bytes = sb.toString().toByteArray(Charsets.UTF_8)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val fileName = "Roster_Import_Errors_${preview.weekStartDate}_${stampFormat.format(Date())}.csv"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = CSV_MIME_TYPE,
            byteSize = bytes.size.toLong(),
            recordCount = preview.invalidRows.size
        )
    }

    fun readBytesFromUri(uri: Uri): Result<Pair<String, ByteArray>> {
        return runCatching {
            val fileName = resolveDisplayName(uri) ?: "Weekly_Roster.xlsx"
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Unable to read selected Excel/CSV file.")
            require(bytes.isNotEmpty()) { "Selected file is empty." }
            fileName to bytes
        }
    }

    fun buildImportPreview(
        fileName: String,
        fileBytes: ByteArray,
        weekStartDate: String,
        employees: List<EmployeeEntity>,
        shiftConfigs: List<ShiftConfigEntity>,
        existingRosterForWeek: WeeklyRosterEntity?
    ): WeeklyRosterImportPreview {
        val monday = normalizeToMonday(weekStartDate)
        val rawGrid = runCatching {
            val isZip = fileBytes.size >= 4 && fileBytes[0] == 0x50.toByte() && fileBytes[1] == 0x4B.toByte()
            if (isZip) parseXlsxBytes(fileBytes) else parseCsvBytes(fileBytes)
        }.getOrElse { err ->
            return WeeklyRosterImportPreview(
                fileName = fileName,
                weekStartDate = monday,
                totalRows = 0,
                validRows = emptyList(),
                invalidRows = listOf(
                    RosterImportInvalidRow(1, "", "", listOf("Unable to read file: ${err.message ?: "Unsupported format"}"))
                ),
                existingRosterForWeek = existingRosterForWeek
            )
        }

        val nonEmpty = rawGrid.filter { row -> row.any { it.isNotBlank() } }
        if (nonEmpty.isEmpty()) {
            return WeeklyRosterImportPreview(
                fileName = fileName,
                weekStartDate = monday,
                totalRows = 0,
                validRows = emptyList(),
                invalidRows = listOf(RosterImportInvalidRow(1, "", "", listOf("File contains no roster rows."))),
                existingRosterForWeek = existingRosterForWeek
            )
        }

        // Locate header row (handles optional metadata title row above headers)
        val headerRowIndex = nonEmpty.indexOfFirst { row ->
            val joined = row.joinToString("|").lowercase(Locale.US).replace(Regex("[^a-z0-9|]"), "")
            joined.contains("empid") || joined.contains("employeeid")
        }
        val headerIndexMap = if (headerRowIndex >= 0) {
            buildHeaderIndexMap(nonEmpty[headerRowIndex])
        } else {
            mapOf(
                "empId" to 0, "name" to 1, "designation" to 2,
                "mon" to 3, "tue" to 4, "wed" to 5, "thu" to 6, "fri" to 7, "sat" to 8, "sun" to 9
            )
        }
        val dataStartIdx = if (headerRowIndex >= 0) headerRowIndex + 1 else 0
        val dataRows = nonEmpty.drop(dataStartIdx)

        val empByCode = employees.associateBy { it.employeeCode.trim().uppercase(Locale.US) }
        val activeShiftMap = shiftConfigs
            .filter { it.isActive }
            .associateBy { it.code.trim().uppercase(Locale.US) }

        val validRows = mutableListOf<RosterImportValidRow>()
        val invalidRows = mutableListOf<RosterImportInvalidRow>()
        val seenCodes = mutableSetOf<String>()

        dataRows.forEachIndexed { idx, cols ->
            val excelRow = dataStartIdx + idx + 1
            fun cell(key: String, fallbackIdx: Int): String =
                cols.getOrNull(headerIndexMap[key] ?: fallbackIdx)?.trim().orEmpty()

            val empCode = cell("empId", 0).uppercase(Locale.US)
            val empName = cell("name", 1)
            val rawShifts = listOf(
                "Mon" to cell("mon", 3),
                "Tue" to cell("tue", 4),
                "Wed" to cell("wed", 5),
                "Thu" to cell("thu", 6),
                "Fri" to cell("fri", 7),
                "Sat" to cell("sat", 8),
                "Sun" to cell("sun", 9)
            )

            val rowErrors = mutableListOf<String>()
            if (empCode.isBlank()) {
                rowErrors.add("Missing EMP ID")
            } else if (!seenCodes.add(empCode)) {
                rowErrors.add("Duplicate EMP ID '$empCode' in file")
            }

            val employee = empByCode[empCode]
            if (empCode.isNotBlank() && employee == null) {
                rowErrors.add("EMP ID '$empCode' not found in Employee Master")
            } else if (employee != null && !employee.isActive) {
                rowErrors.add("Employee '$empCode' is inactive")
            }

            val resolvedShifts = mutableListOf<String>()
            rawShifts.forEach { (dayLabel, rawCode) ->
                if (rawCode.isBlank()) {
                    rowErrors.add("Missing $dayLabel shift code")
                    resolvedShifts.add("")
                } else {
                    val matched = activeShiftMap[rawCode.uppercase(Locale.US)]
                    if (matched == null) {
                        rowErrors.add("Invalid $dayLabel shift '$rawCode' (allowed: ${activeShiftMap.values.joinToString("/") { it.code }})")
                        resolvedShifts.add(rawCode)
                    } else {
                        resolvedShifts.add(matched.code)
                    }
                }
            }

            if (rowErrors.isNotEmpty() || employee == null) {
                invalidRows.add(
                    RosterImportInvalidRow(
                        rowNumber = excelRow,
                        employeeCode = empCode,
                        employeeName = empName.ifBlank { employee?.fullName.orEmpty() },
                        errors = rowErrors
                    )
                )
            } else {
                validRows.add(
                    RosterImportValidRow(
                        rowNumber = excelRow,
                        employee = employee,
                        monShift = resolvedShifts[0],
                        tueShift = resolvedShifts[1],
                        wedShift = resolvedShifts[2],
                        thuShift = resolvedShifts[3],
                        friShift = resolvedShifts[4],
                        satShift = resolvedShifts[5],
                        sunShift = resolvedShifts[6]
                    )
                )
            }
        }

        return WeeklyRosterImportPreview(
            fileName = fileName,
            weekStartDate = monday,
            totalRows = dataRows.size,
            validRows = validRows,
            invalidRows = invalidRows,
            existingRosterForWeek = existingRosterForWeek
        )
    }

    private fun buildHeaderIndexMap(headers: List<String>): Map<String, Int> {
        val map = mutableMapOf<String, Int>()
        headers.forEachIndexed { idx, raw ->
            val h = raw.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
            when {
                h.contains("empid") || h.contains("employeeid") || h == "id" -> map["empId"] = idx
                h.contains("employeename") || h == "name" -> map["name"] = idx
                h.contains("designation") || h.contains("role") -> map["designation"] = idx
                h.startsWith("mon") -> map["mon"] = idx
                h.startsWith("tue") -> map["tue"] = idx
                h.startsWith("wed") -> map["wed"] = idx
                h.startsWith("thu") -> map["thu"] = idx
                h.startsWith("fri") -> map["fri"] = idx
                h.startsWith("sat") -> map["sat"] = idx
                h.startsWith("sun") -> map["sun"] = idx
            }
        }
        return map
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    private fun parseCsvBytes(bytes: ByteArray): List<List<String>> {
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        return text.lines().filter { it.isNotBlank() }.map { parseCsvLine(it) }
    }

    private fun parseCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> { out.add(sb.toString().trim()); sb.clear() }
                else -> sb.append(ch)
            }
            i++
        }
        out.add(sb.toString().trim())
        return out
    }

    private fun parseXlsxBytes(bytes: ByteArray): List<List<String>> {
        var sharedStringsXml: ByteArray? = null
        var sheetXml: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.lowercase(Locale.US)
                if (!entry.isDirectory) {
                    when {
                        name == "xl/sharedstrings.xml" -> sharedStringsXml = zis.readBytes()
                        name == "xl/worksheets/sheet1.xml" -> sheetXml = zis.readBytes()
                        sheetXml == null && name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                            sheetXml = zis.readBytes()
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val target = sheetXml ?: error("Invalid Excel workbook: worksheet missing.")
        val shared = sharedStringsXml?.let { parseSharedStrings(it) } ?: emptyList()
        return parseWorksheetXml(target, shared)
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var event = parser.eventType
        var inSi = false
        var inT = false
        val sb = StringBuilder()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> { inSi = true; sb.clear() }
                    "t" -> if (inSi) inT = true
                }
                XmlPullParser.TEXT -> if (inSi && inT) sb.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inT = false
                    "si" -> { inSi = false; strings.add(sb.toString()) }
                }
            }
            event = parser.next()
        }
        return strings
    }

    private fun parseWorksheetXml(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var event = parser.eventType
        var currentRow = mutableMapOf<Int, String>()
        var currentColIdx = 0
        var cellType = ""
        var inV = false
        var inT = false
        val sb = StringBuilder()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> { currentRow = mutableMapOf(); currentColIdx = 0 }
                    "c" -> {
                        val ref = parser.getAttributeValue(null, "r")
                        currentColIdx = ref?.let { columnLettersToIndex(it) } ?: currentColIdx
                        cellType = parser.getAttributeValue(null, "t").orEmpty()
                        sb.clear()
                    }
                    "v" -> { inV = true; sb.clear() }
                    "t" -> { inT = true }
                }
                XmlPullParser.TEXT -> if (inV || inT) sb.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v" -> inV = false
                    "t" -> inT = false
                    "c" -> {
                        val raw = sb.toString()
                        val value = when (cellType) {
                            "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                            "inlineStr", "str" -> raw
                            "b" -> if (raw == "1") "TRUE" else "FALSE"
                            else -> raw
                        }
                        currentRow[currentColIdx] = value
                        currentColIdx++
                        sb.clear()
                    }
                    "row" -> {
                        val maxCol = currentRow.keys.maxOrNull() ?: -1
                        if (maxCol >= 0) {
                            rows.add((0..maxCol).map { currentRow[it].orEmpty() })
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun columnLettersToIndex(cellRef: String): Int {
        var col = 0
        for (ch in cellRef) {
            if (ch in 'A'..'Z') col = col * 26 + (ch - 'A' + 1)
            else if (ch in 'a'..'z') col = col * 26 + (ch - 'a' + 1)
            else break
        }
        return (col - 1).coerceAtLeast(0)
    }

    private fun buildSingleSheetXlsx(
        sheetName: String,
        metaRows: List<List<String>>,
        headers: List<String>,
        rows: List<List<String>>
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            addZipEntry(
                zip, "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""
            )
            addZipEntry(
                zip, "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            addZipEntry(
                zip, "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="${xmlEscape(sheetName)}" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""
            )
            addZipEntry(
                zip, "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
            )
            addZipEntry(
                zip, "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF102A43"/></patternFill></fill>
  </fills>
  <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="2">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
  </cellXfs>
</styleSheet>"""
            )
            addZipEntry(zip, "xl/worksheets/sheet1.xml", buildSheetXml(metaRows, headers, rows))
        }
        return baos.toByteArray()
    }

    private fun buildSheetXml(
        metaRows: List<List<String>>,
        headers: List<String>,
        rows: List<List<String>>
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        var excelRow = 1
        metaRows.forEach { mRow ->
            sb.append("""<row r="$excelRow">""")
            mRow.forEachIndexed { colIdx, text ->
                val ref = "${columnIndexToLetters(colIdx)}$excelRow"
                sb.append("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(text)}</t></is></c>""")
            }
            sb.append("</row>")
            excelRow++
        }
        sb.append("""<row r="$excelRow">""")
        headers.forEachIndexed { colIdx, text ->
            val ref = "${columnIndexToLetters(colIdx)}$excelRow"
            sb.append("""<c r="$ref" t="inlineStr" s="1"><is><t>${xmlEscape(text)}</t></is></c>""")
        }
        sb.append("</row>")
        excelRow++
        rows.forEach { row ->
            sb.append("""<row r="$excelRow">""")
            row.forEachIndexed { colIdx, text ->
                val ref = "${columnIndexToLetters(colIdx)}$excelRow"
                sb.append("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(text)}</t></is></c>""")
            }
            sb.append("</row>")
            excelRow++
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun addZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun columnIndexToLetters(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, ('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
