package com.example.device

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.HousekeepingZoneEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * High-resolution Bulk QR Code Exporter for KV Workplace Admin & Super Admin portals.
 *
 * Produces:
 * 1. Single downloadable ZIP archive containing:
 *    - Individual print-ready labeled PNG posters (`posters/<QR>_<Location>.png`, 1080x1440 px)
 *    - Individual high-resolution raw QR PNGs (`raw_qr/<QR>.png`, 900x900 px)
 *    - Complete `QR_Codes_Manifest.csv` mapping every location & signed QR payload
 * 2. Print-friendly multi-page A4 PDF (2x2 wall-mount poster grid per page with cut guides,
 *    sharp Level-H scannable QR codes, and Company, Building, Floor, Wing, Location & QR ID labels).
 * 3. Downloadable Excel (.xlsx) Bulk Import Template.
 */
class QrBulkExporter(private val context: Context) {

    private val fileStampFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
    private val displayDateFormat = SimpleDateFormat("dd MMM yyyy", Locale.US)

    private val pageWidth = 595 // A4 width in pt (210mm)
    private val pageHeight = 842 // A4 height in pt (297mm)

    fun buildManifestCsv(zones: List<HousekeepingZoneEntity>, companyName: String): String {
        val cleanCompany = companyName.trim().ifBlank { "KV Workplace" }
        val sb = StringBuilder()
        sb.appendLine("Company,QR Code ID,Building,Floor,Wing,Location / Area,Area Type,Signed Payload")
        zones.forEach { z ->
            val payload = QrCodeEngine.buildSignedPayload(z)
            val cols = listOf(
                cleanCompany,
                z.qrCode,
                z.building,
                z.floorName,
                z.wing,
                z.areaName,
                z.areaType,
                payload
            ).joinToString(",") { csvEscape(it) }
            sb.appendLine(cols)
        }
        return sb.toString()
    }

    fun buildBulkZipBytes(
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ): ByteArray {
        require(zones.isNotEmpty()) { "Select at least one QR code to export." }
        val cleanCompany = companyName.trim().ifBlank { "KV Workplace" }
        val baos = ByteArrayOutputStream()
        val usedFileNames = mutableSetOf<String>()

        ZipOutputStream(baos).use { zip ->
            // 1. Manifest CSV at ZIP root
            val manifestBytes = buildManifestCsv(zones, cleanCompany).toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry("QR_Codes_Manifest.csv"))
            zip.write(manifestBytes)
            zip.closeEntry()

            // 2. Individual high-res labeled posters + raw QR images
            zones.forEachIndexed { index, zone ->
                val safeBase = sanitizeFileName(
                    "${zone.qrCode}_${zone.floorName}_${zone.wing}_${zone.areaName}"
                ).ifBlank { "QR_${index + 1}" }
                val uniqueBase = if (usedFileNames.add(safeBase)) safeBase else "${safeBase}_${index + 1}"

                val posterBmp = renderPrintablePosterBitmap(zone, cleanCompany)
                val posterBytes = compressPng(posterBmp)
                posterBmp.recycle()

                zip.putNextEntry(ZipEntry("posters/$uniqueBase.png"))
                zip.write(posterBytes)
                zip.closeEntry()

                val signedPayload = QrCodeEngine.buildSignedPayload(zone)
                val rawQrBmp = QrCodeEngine.generateQrBitmap(
                    payload = signedPayload,
                    sizePx = 900,
                    highErrorCorrection = true,
                    margin = 2
                )
                if (rawQrBmp != null) {
                    val rawBytes = compressPng(rawQrBmp)
                    rawQrBmp.recycle()
                    zip.putNextEntry(ZipEntry("raw_qr/${sanitizeFileName(zone.qrCode)}.png"))
                    zip.write(rawBytes)
                    zip.closeEntry()
                }
            }
        }
        return baos.toByteArray()
    }

    /**
     * Renders a crisp 1080x1440 px print-ready wall poster PNG for a single location QR code.
     */
    fun renderPrintablePosterBitmap(
        zone: HousekeepingZoneEntity,
        companyName: String
    ): Bitmap {
        val cleanCompany = companyName.trim().ifBlank { "KV Workplace" }
        val width = 1080
        val height = 1440
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        // Outer print border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawRoundRect(RectF(28f, 28f, width - 28f, height - 28f), 28f, 28f, borderPaint)

        // Top Navy Corporate Header Bar
        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(28f, 28f, width - 28f, 210f), 28f, 28f, headerBgPaint)
        canvas.drawRect(28f, 160f, width - 28f, 210f, headerBgPaint)

        val companyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 46f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#93C5FD")
            textSize = 26f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(truncateText(cleanCompany.uppercase(Locale.US), 32), width / 2f, 112f, companyPaint)
        canvas.drawText("KV WORKPLACE • FLOOR DEPLOYMENT QR", width / 2f, 168f, subtitlePaint)

        // High-resolution Level-H QR Code with razor-sharp pixel blitting
        val signedPayload = QrCodeEngine.buildSignedPayload(zone)
        val qrSize = 720
        val qrLeft = (width - qrSize) / 2f
        val qrTop = 250f
        val qrFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        canvas.drawRoundRect(
            RectF(qrLeft - 14f, qrTop - 14f, qrLeft + qrSize + 14f, qrTop + qrSize + 14f),
            20f,
            20f,
            qrFramePaint
        )

        val qrBmp = QrCodeEngine.generateQrBitmap(
            payload = signedPayload,
            sizePx = qrSize,
            highErrorCorrection = true,
            margin = 2
        )
        if (qrBmp != null) {
            val sharpBitmapPaint = Paint().apply {
                isFilterBitmap = false
                isDither = false
            }
            canvas.drawBitmap(
                qrBmp,
                Rect(0, 0, qrBmp.width, qrBmp.height),
                RectF(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize),
                sharpBitmapPaint
            )
            qrBmp.recycle()
        }

        // QR Code ID Pill Badge below QR
        val pillY = qrTop + qrSize + 44f
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            style = Paint.Style.FILL
        }
        val pillRect = RectF(width / 2f - 180f, pillY, width / 2f + 180f, pillY + 66f)
        canvas.drawRoundRect(pillRect, 33f, 33f, pillPaint)

        val qrIdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(zone.qrCode, width / 2f, pillY + 46f, qrIdPaint)

        // Designated Location / Area Title
        val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 48f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(truncateText(zone.areaName, 28), width / 2f, pillY + 132f, areaPaint)

        // Floor & Wing Line
        val floorWingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 34f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(
            truncateText("${zone.floorName}  •  ${zone.wing}", 40),
            width / 2f,
            pillY + 186f,
            floorWingPaint
        )

        // Building & Area Type Line
        val buildingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 28f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(
            truncateText("${zone.building}  •  ${zone.areaType}  •  $cleanCompany", 54),
            width / 2f,
            pillY + 236f,
            buildingPaint
        )

        // Bottom Scan Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "Scan with KV Workplace App to check in & verify floor presence",
            width / 2f,
            height - 64f,
            footerPaint
        )

        return bitmap
    }

    /**
     * Generates a print-friendly multi-page A4 PDF (4 high-resolution labeled QR cards per page,
     * 2 columns x 2 rows) with cut guides, generous spacing, and crisp scannability after printing.
     */
    fun buildPrintablePdfBytes(
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ): ByteArray {
        require(zones.isNotEmpty()) { "Select at least one QR code to export." }
        val cleanCompany = companyName.trim().ifBlank { "KV Workplace" }
        val doc = PdfDocument()

        val cardsPerPage = 4
        val totalPages = ((zones.size + cardsPerPage - 1) / cardsPerPage).coerceAtLeast(1)
        val marginX = 28f
        val headerBottom = 64f
        val footerTop = pageHeight - 30f
        val gapX = 18f
        val gapY = 18f
        val cardWidth = (pageWidth - (marginX * 2f) - gapX) / 2f
        val cardHeight = (footerTop - headerBottom - gapY) / 2f

        val pageTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val pageSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 8.5f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8f
            textAlign = Paint.Align.CENTER
        }
        val cutGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
            pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
        }
        val cardHeaderBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.FILL
        }
        val cardCompanyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val qrFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            style = Paint.Style.FILL
        }
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val areaLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 11.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val floorLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val buildingLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 8.5f
            textAlign = Paint.Align.CENTER
        }
        val scanHintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 7.5f
            textAlign = Paint.Align.CENTER
        }
        val sharpBitmapPaint = Paint().apply {
            isFilterBitmap = false
            isDither = false
        }

        val generatedDate = displayDateFormat.format(Date())

        for (pageIndex in 0 until totalPages) {
            val page = doc.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex + 1).create()
            )
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            // Page header
            canvas.drawText(
                "$cleanCompany — Floor Deployment QR Codes",
                marginX,
                34f,
                pageTitlePaint
            )
            canvas.drawText(
                "Total Exported: ${zones.size} QR Codes  •  Generated: $generatedDate  •  Print at 100% scale for optimal scanning",
                marginX,
                50f,
                pageSubPaint
            )

            val sliceStart = pageIndex * cardsPerPage
            val sliceEnd = minOf(sliceStart + cardsPerPage, zones.size)

            for (slot in sliceStart until sliceEnd) {
                val localIdx = slot - sliceStart
                val col = localIdx % 2
                val row = localIdx / 2
                val zone = zones[slot]

                val left = marginX + col * (cardWidth + gapX)
                val top = headerBottom + row * (cardHeight + gapY)
                val right = left + cardWidth
                val bottom = top + cardHeight
                val centerX = (left + right) / 2f

                // Dashed cut-guide border
                canvas.drawRoundRect(RectF(left, top, right, bottom), 10f, 10f, cutGuidePaint)

                // Dark top bar with Company Name
                val barHeight = 26f
                canvas.drawRoundRect(RectF(left, top, right, top + barHeight), 10f, 10f, cardHeaderBg)
                canvas.drawRect(left, top + 14f, right, top + barHeight, cardHeaderBg)
                canvas.drawText(
                    truncateText(cleanCompany.uppercase(Locale.US), 32),
                    centerX,
                    top + 17f,
                    cardCompanyPaint
                )

                // High-resolution Level-H QR Code (600x600 rendered into 176x176 pt square)
                val qrDrawSize = 176f
                val qrLeft = centerX - qrDrawSize / 2f
                val qrTop = top + barHeight + 14f
                canvas.drawRoundRect(
                    RectF(qrLeft - 4f, qrTop - 4f, qrLeft + qrDrawSize + 4f, qrTop + qrDrawSize + 4f),
                    6f,
                    6f,
                    qrFramePaint
                )

                val signedPayload = QrCodeEngine.buildSignedPayload(zone)
                val qrBmp = QrCodeEngine.generateQrBitmap(
                    payload = signedPayload,
                    sizePx = 600,
                    highErrorCorrection = true,
                    margin = 2
                )
                if (qrBmp != null) {
                    canvas.drawBitmap(
                        qrBmp,
                        Rect(0, 0, qrBmp.width, qrBmp.height),
                        RectF(qrLeft, qrTop, qrLeft + qrDrawSize, qrTop + qrDrawSize),
                        sharpBitmapPaint
                    )
                    qrBmp.recycle()
                }

                // QR Code Identifier Pill directly below QR
                val pillTop = qrTop + qrDrawSize + 10f
                val pillWidth = 96f
                val pillHeight = 20f
                canvas.drawRoundRect(
                    RectF(centerX - pillWidth / 2f, pillTop, centerX + pillWidth / 2f, pillTop + pillHeight),
                    10f,
                    10f,
                    badgeBgPaint
                )
                canvas.drawText(zone.qrCode, centerX, pillTop + 13.5f, badgeTextPaint)

                // Clear structured location labels below QR code
                var labelY = pillTop + pillHeight + 17f
                canvas.drawText(truncateText(zone.areaName, 30), centerX, labelY, areaLabelPaint)
                labelY += 15f
                canvas.drawText(
                    truncateText("${zone.floorName}  •  ${zone.wing}", 34),
                    centerX,
                    labelY,
                    floorLabelPaint
                )
                labelY += 14f
                canvas.drawText(
                    truncateText("${zone.building}  •  ${zone.areaType}", 38),
                    centerX,
                    labelY,
                    buildingLabelPaint
                )
                labelY += 13f
                canvas.drawText(
                    truncateText("Company: $cleanCompany", 40),
                    centerX,
                    labelY,
                    buildingLabelPaint
                )

                canvas.drawText(
                    "Scan with KV Workplace Mobile App",
                    centerX,
                    bottom - 10f,
                    scanHintPaint
                )
            }

            // Page footer
            canvas.drawText(
                "KV Workplace Enterprise QR Print Pack  •  Page ${pageIndex + 1} of $totalPages",
                pageWidth / 2f,
                pageHeight - 12f,
                footerPaint
            )

            doc.finishPage(page)
        }

        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    fun writeZipToCache(
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ): GeneratedReportFile {
        val stamp = fileStampFormat.format(Date())
        val safeCompany = sanitizeFileName(companyName).ifBlank { "KVWorkplace" }
        val fileName = "${safeCompany}_QR_Codes_${zones.size}_$stamp.zip"
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, fileName)
        val bytes = buildBulkZipBytes(zones, companyName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = "application/zip",
            byteSize = bytes.size.toLong(),
            recordCount = zones.size
        )
    }

    fun writePrintablePdfToCache(
        zones: List<HousekeepingZoneEntity>,
        companyName: String
    ): GeneratedReportFile {
        val stamp = fileStampFormat.format(Date())
        val safeCompany = sanitizeFileName(companyName).ifBlank { "KVWorkplace" }
        val fileName = "${safeCompany}_Printable_QR_Codes_${zones.size}_$stamp.pdf"
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, fileName)
        val bytes = buildPrintablePdfBytes(zones, companyName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = "application/pdf",
            byteSize = bytes.size.toLong(),
            recordCount = zones.size
        )
    }

    fun writeTemplateXlsxToCache(companyName: String): GeneratedReportFile {
        val stamp = fileStampFormat.format(Date())
        val fileName = "KVWorkplace_Bulk_QR_Template_$stamp.xlsx"
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, fileName)
        val bytes = QrBulkImportEngine.buildSampleTemplateXlsxBytes(companyName)
        file.writeBytes(bytes)
        return GeneratedReportFile(
            file = file,
            fileName = fileName,
            mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            byteSize = bytes.size.toLong(),
            recordCount = 5
        )
    }

    fun createShareIntent(report: GeneratedReportFile): Intent {
        val contentUri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            report.file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = report.mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, report.fileName)
            putExtra(
                Intent.EXTRA_TEXT,
                "KV Workplace QR Code Pack (${report.fileName})"
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun writeBytesToUri(uri: Uri, bytes: ByteArray): Result<Long> = runCatching {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: error("Unable to open output stream for destination file.")
        bytes.size.toLong()
    }

    private fun compressPng(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    private fun sanitizeFileName(raw: String): String =
        raw.trim()
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .take(48)

    private fun truncateText(raw: String, maxLen: Int): String {
        val clean = raw.trim()
        return if (clean.length <= maxLen) clean else clean.take(maxLen - 1) + "…"
    }

    private fun csvEscape(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return if (escaped.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"$escaped\""
        } else {
            escaped
        }
    }
}
