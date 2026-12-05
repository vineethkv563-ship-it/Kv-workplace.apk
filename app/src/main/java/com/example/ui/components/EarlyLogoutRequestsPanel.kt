package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExitToApp
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.EmployeeEntity
import com.example.data.remote.StaffRequestStatus
import com.example.data.remote.StaffRequestType
import com.example.data.remote.SyncedStaffRequestRecord
import com.example.ui.theme.AmberShift
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldLive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val StaffOperationalRequestTypes = StaffRequestType.staffQuickTypes

private fun formatRequestTime(millis: Long): String {
    if (millis <= 0L) return "Just now"
    return SimpleDateFormat("dd MMM, HH:mm", Locale.US).format(Date(millis))
}

@Composable
private fun RequestStatusChip(status: String) {
    val (bg, fg) = when (status) {
        StaffRequestStatus.APPROVED -> Color(0xFF064E3B) to Color(0xFF34D399)
        StaffRequestStatus.REJECTED -> Color(0xFF7F1D1D) to Color(0xFFFCA5A5)
        StaffRequestStatus.CLARIFICATION_REQUIRED -> Color(0xFF78350F) to Color(0xFFFCD34D)
        StaffRequestStatus.CANCELLED -> Color(0xFF334155) to Color(0xFFCBD5E1)
        else -> Color(0xFF1E3A8A) to Color(0xFF93C5FD)
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg
    ) {
        Text(
            text = StaffRequestStatus.displayLabel(status),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * Staff Portal real-time Early Logout & Operational Request card.
 * Syncs directly to centralized Firestore so Supervisors & Admins see submissions immediately
 * and approvals automatically unlock the active shift on the staff device.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StaffEarlyLogoutRequestCard(
    employee: EmployeeEntity,
    allCompanyRequests: List<SyncedStaffRequestRecord>,
    darkLauncherStyle: Boolean = true,
    onSubmitRequest: (requestType: String, title: String, reason: String) -> Unit,
    onReplyOrCancel: (requestId: String, newStatus: String, updatedReason: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val myRequests = remember(allCompanyRequests, employee.id, employee.employeeCode) {
        allCompanyRequests.filter {
            it.employeeId == employee.id || it.employeeCode.equals(employee.employeeCode, ignoreCase = true)
        }.take(6)
    }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var selectedType by rememberSaveable { mutableStateOf(StaffRequestType.EARLY_LOGOUT) }
    var reasonText by rememberSaveable { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<SyncedStaffRequestRecord?>(null) }
    var replyText by rememberSaveable { mutableStateOf("") }

    val cardBg = if (darkLauncherStyle) Color(0xFF121C2E) else MaterialTheme.colorScheme.surface
    val borderColor = if (darkLauncherStyle) Color(0xFF26354D) else MaterialTheme.colorScheme.outlineVariant
    val primaryText = if (darkLauncherStyle) Color(0xFFF1F5F9) else MaterialTheme.colorScheme.onSurface
    val secondaryText = if (darkLauncherStyle) Color(0xFF94A3B8) else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("staff_early_logout_request_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ExitToApp,
                        contentDescription = null,
                        tint = AmberShift,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Early Logout & Staff Requests",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryText
                        )
                        Text(
                            text = "Submit live requests to your Supervisor & Admin.",
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryText
                        )
                    }
                }
                Button(
                    onClick = {
                        selectedType = StaffRequestType.EARLY_LOGOUT
                        reasonText = ""
                        showCreateDialog = true
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AmberShift, contentColor = Color(0xFF0F172A)),
                    modifier = Modifier.testTag("staff_new_early_logout_request_button")
                ) {
                    Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Request", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }

            if (myRequests.isNotEmpty()) {
                HorizontalDivider(color = borderColor)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    myRequests.forEach { req ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (darkLauncherStyle) Color(0xFF0B1322) else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, borderColor.copy(alpha = 0.7f)),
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
                                    Text(
                                        text = "${StaffRequestType.displayLabel(req.requestType)} • ${req.ticketCode}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = primaryText,
                                        modifier = Modifier.weight(1f)
                                    )
                                    RequestStatusChip(req.status)
                                }
                                Text(
                                    text = req.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryText
                                )
                                Text(
                                    text = "Submitted ${formatRequestTime(req.requestedAtMillis)}" +
                                        if (req.decidedByName.isNotBlank()) " • Decided by ${req.decidedByName}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = secondaryText
                                )
                                if (req.approverRemarks.isNotBlank()) {
                                    Text(
                                        text = "Approver Note: ${req.approverRemarks}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (req.status == StaffRequestStatus.APPROVED) Color(0xFF34D399) else AmberShift
                                    )
                                }
                                if (req.requestType == StaffRequestType.EARLY_LOGOUT && req.status == StaffRequestStatus.APPROVED) {
                                    Text(
                                        text = "Approved — your active shift is unlocked for Shift Logout.",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF34D399)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    if (req.status == StaffRequestStatus.CLARIFICATION_REQUIRED) {
                                        TextButton(
                                            onClick = {
                                                replyTarget = req
                                                replyText = ""
                                            },
                                            modifier = Modifier.testTag("staff_reply_clarification_${req.id}")
                                        ) {
                                            Text("Reply Clarification", color = AmberShift)
                                        }
                                    }
                                    if (req.status == StaffRequestStatus.PENDING || req.status == StaffRequestStatus.CLARIFICATION_REQUIRED) {
                                        TextButton(
                                            onClick = {
                                                onReplyOrCancel(req.id, StaffRequestStatus.CANCELLED, "Cancelled by staff member")
                                            },
                                            modifier = Modifier.testTag("staff_cancel_request_${req.id}")
                                        ) {
                                            Text("Cancel", color = Color(0xFFF87171))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Submit Live Request") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Select request type:",
                        style = MaterialTheme.typography.labelMedium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StaffOperationalRequestTypes.forEach { type ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { selectedType = type },
                                label = { Text(StaffRequestType.displayLabel(type), style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("request_type_chip_$type")
                            )
                        }
                    }
                    OutlinedTextField(
                        value = reasonText,
                        onValueChange = { reasonText = it },
                        label = { Text("Reason / Details") },
                        placeholder = { Text("Explain clearly for Supervisor & Admin review") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("staff_request_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSubmitRequest(
                            selectedType,
                            StaffRequestType.displayLabel(selectedType),
                            reasonText.trim()
                        )
                        showCreateDialog = false
                        reasonText = ""
                    },
                    enabled = reasonText.trim().length >= 3,
                    modifier = Modifier.testTag("staff_request_submit_confirm")
                ) {
                    Text("Submit")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val pendingReply = replyTarget
    if (pendingReply != null) {
        AlertDialog(
            onDismissRequest = { replyTarget = null },
            title = { Text("Reply to Clarification • ${pendingReply.ticketCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pendingReply.approverRemarks.isNotBlank()) {
                        Text(
                            text = "Question: ${pendingReply.approverRemarks}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        label = { Text("Your clarification") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("staff_clarification_reply_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onReplyOrCancel(pendingReply.id, StaffRequestStatus.PENDING, replyText.trim())
                        replyTarget = null
                        replyText = ""
                    },
                    enabled = replyText.trim().length >= 3,
                    modifier = Modifier.testTag("staff_clarification_reply_confirm")
                ) {
                    Text("Send Reply")
                }
            },
            dismissButton = {
                TextButton(onClick = { replyTarget = null }) {
                    Text("Close")
                }
            }
        )
    }
}

/**
 * Supervisor & Admin real-time Staff Requests & Early Logout Approval Center.
 * Displays incoming requests synchronized across all devices and lets authorized approvers
 * Approve, Reject, or Request Clarification with full approval history.
 */
@Composable
fun ApproverStaffRequestsCard(
    requests: List<SyncedStaffRequestRecord>,
    onDecideRequest: (requestId: String, newStatus: String, remarks: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val prioritized = remember(requests) {
        requests.sortedWith(
            compareByDescending<SyncedStaffRequestRecord> { it.status == StaffRequestStatus.PENDING }
                .thenByDescending { it.requestType == StaffRequestType.EARLY_LOGOUT }
                .thenByDescending { it.requestedAtMillis }
        )
    }
    var decisionTarget by remember { mutableStateOf<Pair<SyncedStaffRequestRecord, String>?>(null) }
    var remarksDraft by rememberSaveable { mutableStateOf("") }
    var expandedHistoryId by rememberSaveable { mutableStateOf<String?>(null) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("approver_staff_requests_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.ExitToApp, contentDescription = null, tint = AmberShift)
                Column(modifier = Modifier.weight(1f)) {
                    val pendingCount = prioritized.count { it.status == StaffRequestStatus.PENDING }
                    Text(
                        text = "Live Early Logout & Staff Requests ($pendingCount Pending)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Approving an Early Logout request automatically unlocks the staff shift on their device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (prioritized.isEmpty()) {
                Text(
                    text = "No staff requests submitted yet. Incoming Early Logout, Leave, Shift Change, Maintenance, and Floor Reports will appear here automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    prioritized.take(25).forEach { req ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            border = BorderStroke(
                                1.dp,
                                if (req.requestType == StaffRequestType.EARLY_LOGOUT && req.status == StaffRequestStatus.PENDING) {
                                    AmberShift.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${StaffRequestType.displayLabel(req.requestType)} • ${req.ticketCode}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${req.employeeName} (${req.employeeCode})" +
                                                if (req.floorName.isNotBlank()) " • ${req.floorName}" else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    RequestStatusChip(req.status)
                                }

                                Text(
                                    text = req.reason,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = "Requested: ${formatRequestTime(req.requestedAtMillis)}" +
                                        if (req.decidedByName.isNotBlank()) " • Updated by ${req.decidedByName} (${req.decidedByRole})" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (req.approverRemarks.isNotBlank()) {
                                    Text(
                                        text = "Remarks: ${req.approverRemarks}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                if (req.status == StaffRequestStatus.PENDING || req.status == StaffRequestStatus.CLARIFICATION_REQUIRED) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                remarksDraft = ""
                                                decisionTarget = req to StaffRequestStatus.APPROVED
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("approve_request_${req.id}")
                                        ) {
                                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Approve", style = MaterialTheme.typography.labelMedium)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                remarksDraft = ""
                                                decisionTarget = req to StaffRequestStatus.CLARIFICATION_REQUIRED
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("clarify_request_${req.id}")
                                        ) {
                                            Icon(Icons.Outlined.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Clarify", style = MaterialTheme.typography.labelMedium)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                remarksDraft = ""
                                                decisionTarget = req to StaffRequestStatus.REJECTED
                                            },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("reject_request_${req.id}")
                                        ) {
                                            Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Reject", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }

                                if (req.approvalHistory.isNotEmpty()) {
                                    TextButton(
                                        onClick = {
                                            expandedHistoryId = if (expandedHistoryId == req.id) null else req.id
                                        },
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            if (expandedHistoryId == req.id) "Hide History (${req.approvalHistory.size})"
                                            else "Approval History (${req.approvalHistory.size})",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    if (expandedHistoryId == req.id) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            req.approvalHistory.forEach { ev ->
                                                Text(
                                                    text = "• ${formatRequestTime(ev.timestampMillis)} [${ev.action}] ${ev.actorName} (${ev.actorRole}): ${ev.remarks}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val pendingDecision = decisionTarget
    if (pendingDecision != null) {
        val (req, targetStatus) = pendingDecision
        val actionLabel = StaffRequestStatus.displayLabel(targetStatus)
        AlertDialog(
            onDismissRequest = { decisionTarget = null },
            title = { Text("$actionLabel • ${req.ticketCode}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${req.employeeName} (${req.employeeCode}) — ${StaffRequestType.displayLabel(req.requestType)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (req.requestType == StaffRequestType.EARLY_LOGOUT && targetStatus == StaffRequestStatus.APPROVED) {
                        Text(
                            text = "Approving this request will immediately unlock the staff member's active shift on their device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldLive
                        )
                    }
                    OutlinedTextField(
                        value = remarksDraft,
                        onValueChange = { remarksDraft = it },
                        label = { Text(if (targetStatus == StaffRequestStatus.APPROVED) "Approver Remarks (optional)" else "Remarks / Reason (required)") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("approver_decision_remarks_input")
                    )
                }
            },
            confirmButton = {
                val requiresRemarks = targetStatus != StaffRequestStatus.APPROVED
                Button(
                    onClick = {
                        onDecideRequest(req.id, targetStatus, remarksDraft.trim())
                        decisionTarget = null
                        remarksDraft = ""
                    },
                    enabled = !requiresRemarks || remarksDraft.trim().length >= 3,
                    modifier = Modifier.testTag("approver_decision_confirm_button")
                ) {
                    Text("Confirm $actionLabel")
                }
            },
            dismissButton = {
                TextButton(onClick = { decisionTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
