package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.TableView
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.device.BulkQrImportPreview
import com.example.device.BulkQrImportRow
import com.example.device.BulkQrRowStatus
import com.example.ui.theme.AmberShift
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.JetBrainsMonoFontFamily

/**
 * Integrated Bulk QR Import, Generation & Export Control Card rendered inside the existing
 * Admin & Super Admin QR Manager tab.
 */
@Composable
fun BulkQrOperationsCard(
    companyName: String,
    totalZonesCount: Int,
    selectedCount: Int,
    lastImportedCount: Int,
    isBusy: Boolean,
    onPickImportFile: () -> Unit,
    onDownloadTemplate: () -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onSelectLastImported: () -> Unit,
    onExportPdfShare: () -> Unit,
    onExportZipShare: () -> Unit,
    onSavePdfDirect: () -> Unit,
    onSaveZipDirect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val exportCount = if (selectedCount > 0) selectedCount else totalZonesCount
    val exportScopeLabel = if (selectedCount > 0) {
        "Selected ($selectedCount of $totalZonesCount)"
    } else {
        "All QR Codes ($totalZonesCount)"
    }

    OfficeCard(modifier = modifier.testTag("bulk_qr_operations_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bulk QR Import & Print Export",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Upload Excel (.xlsx) or CSV to auto-generate unique floor QRs for $companyName, then export high-res ZIP or printable A4 PDF.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isBusy) {
                Spacer(modifier = Modifier.width(8.dp))
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Row 1: Bulk Import + Template Download
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onPickImportFile,
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1.3f)
                    .height(48.dp)
                    .testTag("admin_bulk_qr_import_btn")
            ) {
                Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import Excel / CSV", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = onDownloadTemplate,
                enabled = !isBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("admin_bulk_qr_template_btn")
            ) {
                Icon(Icons.Outlined.TableView, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Template", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(10.dp))

        // Export Scope & Selection Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Export Scope: $exportScopeLabel",
                style = MaterialTheme.typography.labelLarge,
                color = CobaltPrimary,
                fontWeight = FontWeight.SemiBold
            )
            StatusPill(
                label = if (selectedCount > 0) "$selectedCount SELECTED" else "EXPORT ALL",
                containerColor = if (selectedCount > 0) EmeraldSoft else CobaltContainer,
                contentColor = if (selectedCount > 0) EmeraldLive else CobaltPrimary
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSelectAll,
                enabled = totalZonesCount > 0 && !isBusy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("admin_bulk_qr_select_all_btn")
            ) {
                Icon(Icons.Outlined.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Select All ($totalZonesCount)", style = MaterialTheme.typography.labelMedium)
            }
            if (lastImportedCount > 0) {
                OutlinedButton(
                    onClick = onSelectLastImported,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("admin_bulk_qr_select_last_imported_btn")
                ) {
                    Text("Last Imported ($lastImportedCount)", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (selectedCount > 0) {
                TextButton(
                    onClick = onClearSelection,
                    enabled = !isBusy,
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("admin_bulk_qr_clear_selection_btn")
                ) {
                    Text("Clear Selection", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Primary Export Actions: Printable PDF & Downloadable ZIP
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onExportPdfShare,
                enabled = exportCount > 0 && !isBusy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("admin_bulk_qr_pdf_share_btn")
            ) {
                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Printable PDF ($exportCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(
                onClick = onExportZipShare,
                enabled = exportCount > 0 && !isBusy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("admin_bulk_qr_zip_share_btn")
            ) {
                Icon(Icons.Outlined.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export ZIP ($exportCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Direct Save-to-Device Buttons (SAF CreateDocument)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSavePdfDirect,
                enabled = exportCount > 0 && !isBusy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("admin_bulk_qr_pdf_save_btn")
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Save PDF File", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
                onClick = onSaveZipDirect,
                enabled = exportCount > 0 && !isBusy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("admin_bulk_qr_zip_save_btn")
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Save ZIP File", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}

/**
 * Full Validation Preview Dialog shown BEFORE confirming Bulk QR Code Generation.
 * Displays missing fields, intra-file duplicates, and existing-database duplicates clearly.
 */
@Composable
fun BulkQrImportPreviewDialog(
    preview: BulkQrImportPreview,
    isBusy: Boolean,
    onConfirmGenerate: () -> Unit,
    onDismiss: () -> Unit
) {
    var filterTab by remember { mutableIntStateOf(0) } // 0 = All, 1 = Ready, 2 = Issues
    val filteredRows = remember(preview, filterTab) {
        when (filterTab) {
            1 -> preview.validRows
            2 -> preview.rows.filter { !it.isValid }
            else -> preview.rows
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Bulk QR Import Preview",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${preview.sourceFileName} • ${preview.detectedFormat}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bulk_qr_preview_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Summary KPI Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(
                        label = "READY: ${preview.validRows.size}",
                        containerColor = EmeraldSoft,
                        contentColor = EmeraldLive
                    )
                    StatusPill(
                        label = "DUPLICATES: ${preview.duplicateRows.size}",
                        containerColor = AmberSoft,
                        contentColor = AmberShift
                    )
                    StatusPill(
                        label = "MISSING: ${preview.missingRows.size}",
                        containerColor = CrimsonSoft,
                        contentColor = CrimsonAlert
                    )
                }

                // Filter Chips
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = filterTab == 0,
                        onClick = { filterTab = 0 },
                        label = { Text("All (${preview.totalCount})") }
                    )
                    FilterChip(
                        selected = filterTab == 1,
                        onClick = { filterTab = 1 },
                        label = { Text("Valid (${preview.validRows.size})") }
                    )
                    FilterChip(
                        selected = filterTab == 2,
                        onClick = { filterTab = 2 },
                        label = { Text("Skipped (${preview.totalCount - preview.validRows.size})") }
                    )
                }

                // Scrollable Row Preview
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredRows, key = { "${it.rowNumber}_${it.qrCode}_${it.areaName}" }) { row ->
                        BulkQrPreviewRowCard(row = row)
                    }
                }

                if (preview.validRows.isEmpty()) {
                    Text(
                        text = "No new valid rows remain after skipping missing/duplicate entries. Update your file and re-upload.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CrimsonAlert
                    )
                } else {
                    Text(
                        text = "Only the ${preview.validRows.size} valid row(s) will be generated as signed unique QR codes. Skipped rows will not duplicate existing records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmGenerate,
                enabled = preview.validRows.isNotEmpty() && !isBusy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_bulk_qr_import_btn")
            ) {
                Text(
                    if (isBusy) "Generating…" else "Generate ${preview.validRows.size} QR Codes"
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
                modifier = Modifier.testTag("cancel_bulk_qr_import_btn")
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun BulkQrPreviewRowCard(row: BulkQrImportRow) {
    val (borderColor, badgeBg, badgeFg, icon) = when (row.status) {
        BulkQrRowStatus.VALID -> QuadStyle(
            EmeraldLive.copy(alpha = 0.45f),
            EmeraldSoft,
            EmeraldLive,
            Icons.Outlined.CheckCircle
        )
        BulkQrRowStatus.MISSING_REQUIRED -> QuadStyle(
            CrimsonAlert.copy(alpha = 0.55f),
            CrimsonSoft,
            CrimsonAlert,
            Icons.Outlined.ErrorOutline
        )
        else -> QuadStyle(
            AmberShift.copy(alpha = 0.55f),
            AmberSoft,
            AmberShift,
            Icons.Outlined.WarningAmber
        )
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(icon, contentDescription = null, tint = badgeFg, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Row ${row.rowNumber} • ${row.qrCode}" +
                            if (row.wasQrAutoGenerated && row.isValid) " (Auto)" else "",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (row.isValid) CobaltPrimary else badgeFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(
                    label = when (row.status) {
                        BulkQrRowStatus.VALID -> "READY"
                        BulkQrRowStatus.MISSING_REQUIRED -> "MISSING"
                        else -> "DUPLICATE"
                    },
                    containerColor = badgeBg,
                    contentColor = badgeFg
                )
            }

            Text(
                text = "${row.floorName.ifBlank { "—" }} • ${row.wing} • ${row.areaName.ifBlank { "—" }}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${row.companyName} • ${row.building} • ${row.areaType}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (row.issueReason.isNotBlank()) {
                Text(
                    text = row.issueReason,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeFg
                )
            }
        }
    }
}

private data class QuadStyle(
    val borderColor: androidx.compose.ui.graphics.Color,
    val badgeBg: androidx.compose.ui.graphics.Color,
    val badgeFg: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)
