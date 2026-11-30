package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.AdminChatMessageEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.example.ui.components.EmptyLedgerCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.EmeraldSoft
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.viewmodel.AiChatStreamState
import com.example.ui.viewmodel.EnterprisePortalUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ADMIN_QUICK_QUERIES = listOf(
    "Present Today" to "How many employees are present today? List their EMP IDs, names, floors, and clock-in times.",
    "Absent Today" to "Who is absent or has not logged in today? Include their company, building, floor, and supervisor.",
    "This Week Attendance" to "Show this week's attendance summary day by day with total sessions and late punches.",
    "Monthly Report" to "Generate a monthly attendance summary report for the last 30 days.",
    "Not Logged In" to "Which active employees have not logged in at all?",
    "Supervisor-wise Staff" to "Show supervisor-wise staff details grouped by each reporting supervisor.",
    "Company-wise Staff" to "Show company-wise employee counts and active status.",
    "Building & Floor Staff" to "Show building-wise and floor-wise employee details.",
    "Shift-wise Staff" to "Show shift-wise staff details and current weekly roster assignments.",
    "Shift Changes" to "Show employees whose shift has changed or has daily roster overrides.",
    "Password Resets" to "Show all password reset requests and their current status."
)

/**
 * Admin-only Gemini AI Database Intelligence Chatbot.
 * Strictly checks UserRole.ADMIN, grounds every prompt on real live DB records,
 * maintains persistent chat & audit history, and never modifies DB rows autonomously.
 */
@Composable
fun AdminAiChatbotScreen(
    admin: EmployeeEntity,
    enterpriseState: EnterprisePortalUiState,
    onAskQuestion: (question: String, category: String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (admin.role != UserRole.ADMIN) {
        Box(modifier = modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
            EmptyLedgerCard(
                icon = Icons.Outlined.ErrorOutline,
                title = "Administrator Access Required",
                description = "The AI Database Assistant is restricted exclusively to Administrators."
            )
        }
        return
    }

    var promptDraft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val isStreaming = enterpriseState.aiStreamState is AiChatStreamState.Streaming
    val timeFmt = SimpleDateFormat("HH:mm", Locale.US)

    LaunchedEffect(enterpriseState.adminChatMessages.size, enterpriseState.aiStreamState) {
        val total = enterpriseState.adminChatMessages.size + if (isStreaming) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header strip
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = CobaltPrimary, modifier = Modifier.size(22.dp))
                    Column {
                        Text(
                            text = "Admin AI Database Assistant",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Live Room DB grounded • Read-only • Audited (${enterpriseState.adminChatMessages.size} msgs)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    label = "LIVE DB",
                    containerColor = EmeraldSoft,
                    contentColor = EmeraldLive,
                    leadingDot = true
                )
                if (enterpriseState.adminChatMessages.isNotEmpty()) {
                    IconButton(
                        onClick = onClearHistory,
                        modifier = Modifier.testTag("admin_ai_clear_history_button")
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear chat history")
                    }
                }
            }
        }

        // Quick-ask query chips covering all required admin questions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ADMIN_QUICK_QUERIES.forEach { (label, query) ->
                AssistChip(
                    onClick = {
                        if (!isStreaming) {
                            onAskQuestion(query, label.uppercase(Locale.US))
                        }
                    },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("ai_quick_chip_${label.lowercase(Locale.US).replace(" ", "_")}")
                )
            }
        }

        // Scrollable multi-turn conversation thread
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (enterpriseState.adminChatMessages.isEmpty() && !isStreaming) {
                item {
                    EmptyLedgerCard(
                        icon = Icons.Outlined.VerifiedUser,
                        title = "Ask Anything About Live Workforce Data",
                        description = "Tap any quick report chip above or ask about today's attendance, absent staff, supervisor/company/building/floor rosters, shift changes, or password reset requests."
                    )
                }
            }

            items(enterpriseState.adminChatMessages, key = { it.id }) { msg ->
                ChatMessageBubble(msg = msg, timeLabel = timeFmt.format(Date(msg.createdAt)))
            }

            when (val stream = enterpriseState.aiStreamState) {
                is AiChatStreamState.Streaming -> {
                    item(key = "streaming_bubble") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(0.92f)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Text(
                                        text = "Gemini • Analyzing live database",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CobaltPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = stream.partialText,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
                is AiChatStreamState.Error -> {
                    item(key = "error_bubble") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CrimsonSoft,
                            border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "AI Service Error",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = CrimsonAlert
                                )
                                Text(
                                    text = stream.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
                AiChatStreamState.Idle -> Unit
            }
        }

        // Composer input bar
        Surface(
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = promptDraft,
                    onValueChange = { promptDraft = it },
                    placeholder = { Text("Ask about attendance, staff, shifts, resets...") },
                    maxLines = 3,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("admin_ai_prompt_input")
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (!isStreaming && promptDraft.isNotBlank()) CobaltPrimary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(48.dp)
                ) {
                    IconButton(
                        enabled = !isStreaming && promptDraft.isNotBlank(),
                        onClick = {
                            val q = promptDraft.trim()
                            promptDraft = ""
                            onAskQuestion(q, "CUSTOM")
                        },
                        modifier = Modifier.testTag("admin_ai_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send Admin AI query",
                            tint = if (!isStreaming && promptDraft.isNotBlank()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(msg: AdminChatMessageEntity, timeLabel: String) {
    val isUser = msg.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            color = if (isUser) CobaltPrimary else MaterialTheme.colorScheme.surface,
            border = if (isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(0.9f)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isUser) "Admin (${msg.adminCode})" else "KV AI Assistant (DB Grounded)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isUser) Color.White.copy(alpha = 0.85f) else CobaltPrimary
                    )
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (isUser) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = msg.messageText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) Color.White else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
