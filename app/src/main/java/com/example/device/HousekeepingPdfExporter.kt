package com.example.device

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.CleaningComplaintEntity
import com.example.data.local.ComplaintStatus
import com.example.data.local.FloorAssignmentEntity
import com.example.data.local.QrScanLogEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates multi-page formatted PDF operations reports using Android's native PdfDocument API:
 *  - Executive Housekeeping KPIs & Floor Attendance
 *  - Floor-Wise Staff Assignments & Reassignment History
 *  - QR Code Scan History (with unauthorized warnings)
 *  - Complaints, Overdue SLA, Employee Cleaning Performance & Before/After Photos
 */
class HousekeepingPdfExporter(private val context: Context) {

    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    private val fileStampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    private val pageWidth = 595 // A4 pt
    private val pageHeight = 842

    fun buildPdfBytes(
        assignments: List<FloorAssignmentEntity>,
        scans: List<QrScanLogEntity>,
        complaints: List<CleaningComplaintEntity>
    ): ByteArray {
        val doc = PdfDocument()
        var pageNum = 1
        var currentPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = currentPage.canvas
        var y = 44f

        val titlePaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val sectionPaint = Paint().apply {
            color = Color.parseColor("#1D4ED8")
            textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 9.5f
            isAntiAlias = true
        }
        val mutedPaint = Paint().apply {
            color = Color.parseColor("#64748B")
            textSize = 8.5f
            isAntiAlias = true
        }
        val dividerPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1f
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > pageHeight - 44f) {
                doc.finishPage(currentPage)
                pageNum += 1
                currentPage = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = currentPage.canvas
                y = 44f
            }
        }

        // Report Header
        canvas.drawText("KV WORKPLACE • HOUSEKEEPING OPERATIONS REPORT", 36f, y, titlePaint)
        y += 18f
        canvas.drawText("Generated: ${timeFormat.format(Date())}   |   Assignments: ${assignments.size}   |   QR Scans: ${scans.size}   |   Complaints: ${complaints.size}", 36f, y, mutedPaint)
        y += 12f
        canvas.drawLine(36f, y, pageWidth - 36f, y, dividerPaint)
        y += 20f

        // Section 1: Summary KPIs
        val now = System.currentTimeMillis()
        val activeAssignments = assignments.filter { it.isActive }
        val checkedInEmployees = scans.filter { it.isAuthorized }.map { it.employeeCode }.toSet()
        val pendingCount = complaints.count { it.status == ComplaintStatus.PENDING || it.status == ComplaintStatus.REJECTED }
        val inProgressCount = complaints.count { it.status == ComplaintStatus.ACCEPTED || it.status == ComplaintStatus.IN_PROGRESS }
        val verifyPendingCount = complaints.count { it.status == ComplaintStatus.VERIFICATION_PENDING || it.status == ComplaintStatus.COMPLETED }
        val verifiedCount = complaints.count { it.status == ComplaintStatus.VERIFIED }
        val overdueCount = complaints.count { it.isOverdue(now) }

        canvas.drawText("1. Executive Summary & Live Floor Attendance", 36f, y, sectionPaint)
        y += 16f
        canvas.drawText(
            "Active Floor Assignments: ${activeAssignments.size}   |   Staff Checked In (QR): ${checkedInEmployees.size}   |   Total QR Scans: ${scans.size}",
            36f, y, bodyPaint
        )
        y += 14f
        canvas.drawText(
            "Complaints — Pending: $pendingCount  |  In Progress: $inProgressCount  |  Verify Pending: $verifyPendingCount  |  Verified: $verifiedCount  |  Overdue: $overdueCount",
            36f, y, bodyPaint
        )
        y += 22f

        // Section 2: Floor Assignments & Reassignment History
        ensureSpace(44f)
        canvas.drawText("2. Floor-Wise Staff Assignments & Reassignment History", 36f, y, sectionPaint)
        y += 16f
        assignments.take(35).forEach { a ->
            ensureSpace(16f)
            val prev = if (!a.previousEmployeeCode.isNullOrBlank()) " (Prev: ${a.previousEmployeeCode})" else ""
            val line = "[${a.assignmentStatus}] ${a.floorName} - ${a.wing} - ${a.areaName} (${a.qrCode}) -> ${a.employeeCode} ${a.employeeName} [${a.scheduleType}]$prev"
            canvas.drawText(line.take(102), 36f, y, bodyPaint)
            y += 13f
        }
        y += 10f

        // Section 3: QR Code Scan Audit Trail
        ensureSpace(44f)
        canvas.drawText("3. QR Code Floor Attendance & Scan History", 36f, y, sectionPaint)
        y += 16f
        scans.take(35).forEach { s ->
            ensureSpace(16f)
            val authFlag = if (s.isAuthorized) "AUTHORIZED" else "WARNING: UNASSIGNED"
            val outLabel = s.checkOutAt?.let { " -> Out ${timeFormat.format(Date(it))}" } ?: ""
            val supLabel = s.verifiedBySupervisorCode?.let { " [Sup Verified: $it]" } ?: ""
            val line = "${timeFormat.format(Date(s.scannedAt))} | ${s.employeeCode} | ${s.qrCode} ${s.floorName} ${s.areaName} | ${s.scanType} | $authFlag$outLabel$supLabel"
            canvas.drawText(line.take(102), 36f, y, bodyPaint)
            y += 13f
        }
        y += 10f

        // Section 4: Employee-Wise Cleaning Performance
        ensureSpace(44f)
        canvas.drawText("4. Employee-Wise Cleaning Performance", 36f, y, sectionPaint)
        y += 16f
        val byEmployee = complaints.filter { !it.assignedEmployeeCode.isNullOrBlank() }
            .groupBy { "${it.assignedEmployeeCode} (${it.assignedEmployeeName ?: ""})" }
        if (byEmployee.isEmpty()) {
            canvas.drawText("No employee complaint assignments recorded yet.", 36f, y, mutedPaint)
            y += 14f
        } else {
            byEmployee.forEach { (empLabel, list) ->
                ensureSpace(16f)
                val done = list.count { it.status == ComplaintStatus.VERIFIED }
                val avgMin = list.mapNotNull { it.resolutionMinutes() }.takeIf { it.isNotEmpty() }?.average()?.toInt()
                val avgStr = if (avgMin != null) "${avgMin}m avg" else "N/A"
                canvas.drawText("$empLabel  —  Assigned: ${list.size}  |  Verified: $done  |  Resolution: $avgStr", 36f, y, bodyPaint)
                y += 13f
            }
        }
        y += 10f

        // Section 5: Supervisor Walkthrough Complaints & Before/After Evidence
        ensureSpace(44f)
        canvas.drawText("5. Supervisor Walkthrough Complaints & Photo Evidence", 36f, y, sectionPaint)
        y += 18f
        complaints.take(25).forEach { c ->
            val hasPhotos = !c.beforePhotoPath.isNullOrBlank() || !c.afterPhotoPath.isNullOrBlank()
            ensureSpace(if (hasPhotos) 118f else 48f)

            val resMin = c.resolutionMinutes()?.let { "${it}m" } ?: "Open"
            val overdueTag = if (c.isOverdue(now)) " [OVERDUE]" else ""
            canvas.drawText(
                "${c.ticketCode} [${c.priority}] ${c.floorName} - ${c.wing} - ${c.areaName} | Status: ${ComplaintStatus.displayLabel(c.status)}$overdueTag",
                36f, y, bodyPaint
            )
            y += 13f
            canvas.drawText(
                "Reported by ${c.reportedByName} (${timeFormat.format(Date(c.reportedAt))})  |  Assigned: ${c.assignedEmployeeCode ?: "Unassigned"}  |  Resolution: $resMin",
                36f, y, mutedPaint
            )
            y += 12f
            canvas.drawText("Issue (${c.category}): ${c.description.take(92)}", 36f, y, bodyPaint)
            y += 12f
            if (c.rejectionRemarks.isNotBlank()) {
                canvas.drawText("Supervisor Remarks: ${c.rejectionRemarks.take(90)}", 36f, y, mutedPaint)
                y += 12f
            }

            if (hasPhotos) {
                var photoX = 36f
                c.beforePhotoPath?.let { path ->
                    drawPhotoThumb(canvas, path, "BEFORE", photoX, y, mutedPaint)
                    photoX += 96f
                }
                c.afterPhotoPath?.let { path ->
                    drawPhotoThumb(canvas, path, "AFTER", photoX, y, mutedPaint)
                }
                y += 74f
            }
            canvas.drawLine(36f, y, pageWidth - 36f, y, dividerPaint)
            y += 10f
        }

        doc.finishPage(currentPage)
        val baos = ByteArrayOutputStream()
        doc.writeTo(baos)
        doc.close()
        return baos.toByteArray()
    }

    private fun drawPhotoThumb(canvas: Canvas, path: String, label: String, x: Float, y: Float, labelPaint: Paint) {
        val file = File(path)
        if (!file.exists()) return
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return
        val scaled = Bitmap.createScaledBitmap(bmp, 84, 56, true)
        canvas.drawBitmap(scaled, null, RectF(x, y, x + 84f, y + 56f), null)
        canvas.drawText(label, x, y + 66f, labelPaint)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
    }

    fun writePdfToCache(
        assignments: List<FloorAssignmentEntity>,
        scans: List<QrScanLogEntity>,
        complaints: List<CleaningComplaintEntity>
    ): GeneratedReportFile {
        val bytes = buildPdfBytes(assignments, scans, complaints)
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val fileName = "KVWorkplace_Housekeeping_Report_${fileStampFormat.format(Date())}.pdf"
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = "application/pdf",
            byteSize = bytes.size.toLong(),
            recordCount = assignments.size + scans.size + complaints.size
        )
    }

    fun writeBytesToUri(uri: Uri, bytes: ByteArray): Result<Long> = runCatching {
        val stream = context.contentResolver.openOutputStream(uri)
            ?: error("Unable to open destination PDF file stream")
        stream.use { it.write(bytes) }
        bytes.size.toLong()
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
            putExtra(Intent.EXTRA_SUBJECT, "KV Workplace Housekeeping PDF Report - ${report.fileName}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
