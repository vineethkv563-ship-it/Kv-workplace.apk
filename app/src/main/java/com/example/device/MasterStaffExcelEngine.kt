package com.example.device

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class MasterImportRowAction {
    CREATE,
    UPDATE,
    DEACTIVATE
}

data class MasterStaffSheetRow(
    val rowNumber: Int,
    val employeeCode: String,
    val fullName: String,
    val mobileNumber: String,
    val designation: String,
    val department: String,
    val companySite: String,
    val building: String,
    val floor: String,
    val assignedSupervisor: String,
    val employmentStatus: String,
    val role: String,
    val isActiveStatus: Boolean
)

data class MasterImportRowPreview(
    val row: MasterStaffSheetRow,
    val action: MasterImportRowAction,
    val existingEmployeeId: String? = null
)

data class MasterStaffImportPreview(
    val fileName: String,
    val totalRows: Int,
    val validItems: List<MasterImportRowPreview>,
    val errors: List<String>,
    val createCount: Int,
    val updateCount: Int,
    val deactivateCount: Int,
    val preservedMissingStaffCount: Int
)

/**
 * Pure Kotlin OOXML (.xlsx) & CSV Master Staff Sheet engine for KV Workplace.
 *
 * Exact 10 Required Columns:
 * 1. Employee ID
 * 2. Employee Name
 * 3. Mobile Number
 * 4. Designation
 * 5. Department
 * 6. Company/Site
 * 7. Building
 * 8. Floor
 * 9. Assigned Supervisor
 * 10. Employment Status
 */
class MasterStaffExcelEngine(private val context: Context) {

    companion object {
        val MASTER_HEADERS = listOf(
            "Employee ID",
            "Employee Name",
            "Mobile Number",
            "Designation",
            "Department",
            "Company/Site",
            "Building",
            "Floor",
            "Assigned Supervisor",
            "Employment Status"
        )

        const val XLSX_MIME_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }

    private val stampFormat = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)

    fun buildTemplateXlsxBytes(companyName: String = "KV Workplace Enterprise Pvt. Ltd."): ByteArray {
        val company = companyName.ifBlank { "KV Workplace Enterprise Pvt. Ltd." }
        val sampleRows = listOf(
            listOf(
                "EMP010",
                "Ramesh Kulkarni",
                "+91 9820112233",
                "Housekeeping Associate",
                "Housekeeping Operations",
                company,
                "Tower A (HQ)",
                "2nd Floor",
                "Rajesh Verma (SUP-101)",
                "Active"
            ),
            listOf(
                "EMP011",
                "Sunita Deshmukh",
                "+91 9820445566",
                "Senior Janitor",
                "Facility Management",
                company,
                "Tower B (Annex)",
                "3rd Floor",
                "Meera Krishnan (SUP-102)",
                "Active"
            ),
            listOf(
                "SUP-103",
                "Mahesh Nair",
                "+91 9811778899",
                "Floor Supervisor",
                "Facility Supervision",
                company,
                "Tower B (Annex)",
                "All Floors",
                "KV Workplace Administrator (admin)",
                "Active"
            )
        )
        return buildSingleSheetXlsx("Master_Staff_Sheet", MASTER_HEADERS, sampleRows)
    }

    fun writeTemplateXlsxToCache(companyName: String = "KV Workplace Enterprise Pvt. Ltd."): GeneratedReportFile {
        val bytes = buildTemplateXlsxBytes(companyName)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val fileName = "KVWorkplace_Master_Staff_Template_${stampFormat.format(Date())}.xlsx"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = XLSX_MIME_TYPE,
            byteSize = bytes.size.toLong(),
            recordCount = 3
        )
    }

    fun buildMasterStaffXlsxBytes(employees: List<EmployeeEntity>): ByteArray {
        val rows = employees
            .filter { it.role != UserRole.ADMIN }
            .sortedWith(compareBy<EmployeeEntity> { it.companyName }.thenBy { it.employeeCode })
            .map { emp ->
                listOf(
                    emp.employeeCode,
                    emp.fullName,
                    emp.contactNumber,
                    emp.designation,
                    emp.department,
                    emp.companyName,
                    emp.buildingName,
                    emp.assignedFloorName,
                    emp.reportingSupervisor,
                    if (emp.isActive) "Active" else "Inactive"
                )
            }
        return buildSingleSheetXlsx("Master_Staff_Sheet", MASTER_HEADERS, rows)
    }

    fun writeExportXlsxToCache(employees: List<EmployeeEntity>): GeneratedReportFile {
        val scoped = employees.filter { it.role != UserRole.ADMIN }
        val bytes = buildMasterStaffXlsxBytes(scoped)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val fileName = "KVWorkplace_Master_Staff_Export_${stampFormat.format(Date())}.xlsx"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = XLSX_MIME_TYPE,
            byteSize = bytes.size.toLong(),
            recordCount = scoped.size
        )
    }

    fun readBytesFromUri(uri: Uri): Result<Pair<String, ByteArray>> {
        return runCatching {
            val fileName = resolveDisplayName(uri) ?: "Master_Staff_Sheet.xlsx"
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Unable to read selected Excel/CSV file.")
            require(bytes.isNotEmpty()) { "Selected file is empty." }
            fileName to bytes
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    /**
     * Parses `.xlsx` (OOXML ZIP) or `.csv` bytes and validates rows against Master Staff Sheet rules:
     * - Duplicate Employee IDs inside the uploaded file -> validation error
     * - Missing required details -> validation error
     * - Invalid mobile number (must have 10–15 digits) -> validation error
     * - Existing Employee ID -> UPDATE (or DEACTIVATE when status is Inactive)
     * - New Employee ID -> CREATE
     * - Never deletes existing staff absent from the uploaded sheet
     */
    fun buildImportPreview(
        fileName: String,
        fileBytes: ByteArray,
        existingEmployees: List<EmployeeEntity>,
        adminCompanyName: String = ""
    ): MasterStaffImportPreview {
        val rawGrid = runCatching {
            val isZipXlsx = fileBytes.size >= 4 &&
                fileBytes[0] == 0x50.toByte() &&
                fileBytes[1] == 0x4B.toByte()
            if (isZipXlsx) parseXlsxBytes(fileBytes) else parseCsvBytes(fileBytes)
        }.getOrElse { err ->
            return MasterStaffImportPreview(
                fileName = fileName,
                totalRows = 0,
                validItems = emptyList(),
                errors = listOf("Unable to parse '$fileName': ${err.message ?: "Unsupported format"}"),
                createCount = 0,
                updateCount = 0,
                deactivateCount = 0,
                preservedMissingStaffCount = existingEmployees.count { it.role != UserRole.ADMIN }
            )
        }

        val nonEmptyRows = rawGrid.filter { row -> row.any { it.isNotBlank() } }
        if (nonEmptyRows.isEmpty()) {
            return MasterStaffImportPreview(
                fileName = fileName,
                totalRows = 0,
                validItems = emptyList(),
                errors = listOf("Row 1: Uploaded file contains no data rows."),
                createCount = 0,
                updateCount = 0,
                deactivateCount = 0,
                preservedMissingStaffCount = existingEmployees.count { it.role != UserRole.ADMIN }
            )
        }

        val firstRowNormalized = nonEmptyRows.first().map { normalizeHeader(it) }
        val hasHeaderRow = firstRowNormalized.any {
            it.contains("employeeid") || it.contains("empid") || it.contains("employeename")
        }

        val headerIndexMap: Map<String, Int> = if (hasHeaderRow) {
            buildHeaderIndexMap(firstRowNormalized)
        } else {
            mapOf(
                "id" to 0,
                "name" to 1,
                "mobile" to 2,
                "designation" to 3,
                "department" to 4,
                "company" to 5,
                "building" to 6,
                "floor" to 7,
                "supervisor" to 8,
                "status" to 9
            )
        }

        val dataRows = if (hasHeaderRow) nonEmptyRows.drop(1) else nonEmptyRows
        val existingByCode = existingEmployees.associateBy { it.employeeCode.trim().uppercase(Locale.US) }

        val validItems = mutableListOf<MasterImportRowPreview>()
        val errors = mutableListOf<String>()
        val seenCodes = mutableSetOf<String>()
        val importedCodes = mutableSetOf<String>()

        dataRows.forEachIndexed { idx, cols ->
            val excelRowNumber = if (hasHeaderRow) idx + 2 else idx + 1
            fun col(key: String, fallbackIdx: Int): String {
                val i = headerIndexMap[key] ?: fallbackIdx
                return cols.getOrNull(i)?.trim().orEmpty()
            }

            val empCode = col("id", 0).uppercase(Locale.US)
            val fullName = col("name", 1)
            val mobile = col("mobile", 2)
            val designation = col("designation", 3)
            val department = col("department", 4)
            val companySite = col("company", 5).ifBlank { adminCompanyName.ifBlank { "KV Workplace Enterprise Pvt. Ltd." } }
            val building = col("building", 6)
            val floor = col("floor", 7)
            val supervisor = col("supervisor", 8)
            val rawStatus = col("status", 9).ifBlank { "Active" }

            val rowIssues = mutableListOf<String>()
            if (empCode.isBlank()) {
                rowIssues.add("Missing Employee ID")
            } else if (empCode == "ADMIN") {
                rowIssues.add("Reserved Admin ID cannot be overwritten via staff sheet")
            } else if (!seenCodes.add(empCode)) {
                rowIssues.add("Duplicate Employee ID '$empCode'")
            }

            if (fullName.isBlank()) {
                rowIssues.add("Missing Employee Name")
            }
            val digitsOnly = mobile.filter { it.isDigit() }
            if (mobile.isBlank()) {
                rowIssues.add("Missing Mobile Number")
            } else if (digitsOnly.length !in 10..15) {
                rowIssues.add("Invalid Mobile Number '$mobile' (requires 10–15 digits)")
            }
            if (designation.isBlank()) rowIssues.add("Missing Designation")
            if (department.isBlank()) rowIssues.add("Missing Department")
            if (building.isBlank()) rowIssues.add("Missing Building")
            if (floor.isBlank()) rowIssues.add("Missing Floor")

            val normalizedStatus = rawStatus.trim().lowercase(Locale.US)
            val isActiveStatus = when (normalizedStatus) {
                "active", "enabled", "working", "on duty", "yes", "1", "true" -> true
                "inactive", "disabled", "resigned", "terminated", "left", "no", "0", "false" -> false
                else -> {
                    rowIssues.add("Invalid Employment Status '$rawStatus' (use Active or Inactive)")
                    true
                }
            }

            if (rowIssues.isNotEmpty()) {
                val idTag = if (empCode.isNotBlank()) " ($empCode)" else ""
                errors.add("Row $excelRowNumber$idTag: ${rowIssues.joinToString("; ")}")
            } else {
                val existing = existingByCode[empCode]
                val inferredRole = when {
                    existing != null -> existing.role
                    empCode.startsWith("SUP", ignoreCase = true) ||
                        designation.contains("supervisor", ignoreCase = true) -> UserRole.SUPERVISOR
                    else -> UserRole.EMPLOYEE
                }
                val action = when {
                    existing == null -> if (isActiveStatus) MasterImportRowAction.CREATE else MasterImportRowAction.DEACTIVATE
                    !isActiveStatus -> MasterImportRowAction.DEACTIVATE
                    else -> MasterImportRowAction.UPDATE
                }
                importedCodes.add(empCode)
                validItems.add(
                    MasterImportRowPreview(
                        row = MasterStaffSheetRow(
                            rowNumber = excelRowNumber,
                            employeeCode = empCode,
                            fullName = fullName,
                            mobileNumber = mobile,
                            designation = designation,
                            department = department,
                            companySite = companySite,
                            building = building,
                            floor = floor,
                            assignedSupervisor = supervisor.ifBlank { "Rajesh Verma (SUP-101)" },
                            employmentStatus = if (isActiveStatus) "Active" else "Inactive",
                            role = inferredRole,
                            isActiveStatus = isActiveStatus
                        ),
                        action = action,
                        existingEmployeeId = existing?.id
                    )
                )
            }
        }

        val preservedCount = existingEmployees.count { emp ->
            emp.role != UserRole.ADMIN &&
                emp.employeeCode.trim().uppercase(Locale.US) !in importedCodes
        }

        return MasterStaffImportPreview(
            fileName = fileName,
            totalRows = dataRows.size,
            validItems = validItems,
            errors = errors,
            createCount = validItems.count { it.action == MasterImportRowAction.CREATE },
            updateCount = validItems.count { it.action == MasterImportRowAction.UPDATE },
            deactivateCount = validItems.count { it.action == MasterImportRowAction.DEACTIVATE },
            preservedMissingStaffCount = preservedCount
        )
    }

    private fun normalizeHeader(raw: String): String =
        raw.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")

    private fun buildHeaderIndexMap(normalizedHeaders: List<String>): Map<String, Int> {
        val map = mutableMapOf<String, Int>()
        normalizedHeaders.forEachIndexed { idx, h ->
            when {
                h.contains("employeeid") || h == "empid" || h == "id" || h == "employeecode" -> map["id"] = idx
                h.contains("employeename") || h == "fullname" || h == "name" -> map["name"] = idx
                h.contains("mobile") || h.contains("phone") || h.contains("contact") -> map["mobile"] = idx
                h.contains("designation") || h.contains("role") || h.contains("title") -> map["designation"] = idx
                h.contains("department") || h == "dept" -> map["department"] = idx
                h.contains("company") || h.contains("site") || h.contains("client") -> map["company"] = idx
                h.contains("building") || h.contains("tower") || h.contains("block") -> map["building"] = idx
                h.contains("floor") || h.contains("level") -> map["floor"] = idx
                h.contains("supervisor") || h.contains("manager") -> map["supervisor"] = idx
                h.contains("status") -> map["status"] = idx
            }
        }
        return map
    }

    private fun parseCsvBytes(bytes: ByteArray): List<List<String>> {
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        return text.lines()
            .filter { it.isNotBlank() }
            .map { parseCsvLine(it) }
    }

    private fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result.add(current.toString().trim())
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString().trim())
        return result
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

        val targetSheet = sheetXml ?: error("Invalid Excel workbook: worksheet not found.")
        val sharedStrings = sharedStringsXml?.let { parseSharedStrings(it) } ?: emptyList()
        return parseWorksheetXml(targetSheet, sharedStrings)
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        var eventType = parser.eventType
        var inSi = false
        var inT = false
        val sb = StringBuilder()

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "si" -> {
                            inSi = true
                            sb.clear()
                        }
                        "t" -> if (inSi) inT = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inSi && inT) sb.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "t" -> inT = false
                        "si" -> {
                            inSi = false
                            strings.add(sb.toString())
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return strings
    }

    private fun parseWorksheetXml(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        var eventType = parser.eventType
        var currentRow = mutableMapOf<Int, String>()
        var currentColIdx = 0
        var currentCellType = ""
        var inValue = false
        var inInlineText = false
        val valueBuilder = StringBuilder()

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> {
                            currentRow = mutableMapOf()
                            currentColIdx = 0
                        }
                        "c" -> {
                            val cellRef = parser.getAttributeValue(null, "r")
                            currentColIdx = cellRef?.let { columnLettersToIndex(it) } ?: currentColIdx
                            currentCellType = parser.getAttributeValue(null, "t").orEmpty()
                            valueBuilder.clear()
                        }
                        "v" -> {
                            inValue = true
                            valueBuilder.clear()
                        }
                        "t" -> {
                            inInlineText = true
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inValue || inInlineText) {
                        valueBuilder.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "v" -> inValue = false
                        "t" -> inInlineText = false
                        "c" -> {
                            val rawVal = valueBuilder.toString()
                            val resolved = when (currentCellType) {
                                "s" -> rawVal.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                                "inlineStr", "str" -> rawVal
                                "b" -> if (rawVal == "1") "TRUE" else "FALSE"
                                else -> rawVal
                            }
                            currentRow[currentColIdx] = resolved
                            currentColIdx++
                            valueBuilder.clear()
                        }
                        "row" -> {
                            val maxCol = currentRow.keys.maxOrNull() ?: -1
                            if (maxCol >= 0) {
                                val rowList = (0..maxCol).map { idx -> currentRow[idx].orEmpty() }
                                rows.add(rowList)
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return rows
    }

    private fun columnLettersToIndex(cellRef: String): Int {
        var col = 0
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return (col - 1).coerceAtLeast(0)
    }

    private fun buildSingleSheetXlsx(
        sheetName: String,
        headers: List<String>,
        rows: List<List<String>>
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            addZipEntry(
                zip,
                "[Content_Types].xml",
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
                zip,
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            addZipEntry(
                zip,
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="${xmlEscape(sheetName)}" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""
            )
            addZipEntry(
                zip,
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
            )
            addZipEntry(
                zip,
                "xl/styles.xml",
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
            addZipEntry(zip, "xl/worksheets/sheet1.xml", buildSheetXml(headers, rows))
        }
        return baos.toByteArray()
    }

    private fun buildSheetXml(headers: List<String>, rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")

        sb.append("""<row r="1">""")
        headers.forEachIndexed { colIdx, text ->
            val ref = "${columnIndexToLetters(colIdx)}1"
            sb.append("""<c r="$ref" t="inlineStr" s="1"><is><t>${xmlEscape(text)}</t></is></c>""")
        }
        sb.append("</row>")

        rows.forEachIndexed { rIdx, row ->
            val excelRow = rIdx + 2
            sb.append("""<row r="$excelRow">""")
            row.forEachIndexed { colIdx, text ->
                val ref = "${columnIndexToLetters(colIdx)}$excelRow"
                sb.append("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(text)}</t></is></c>""")
            }
            sb.append("</row>")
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
