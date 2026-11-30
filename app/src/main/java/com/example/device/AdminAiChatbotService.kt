package com.example.device

import com.example.data.local.AdminChatMessageEntity
import com.example.data.local.EmployeeEntity
import com.example.data.local.UserRole
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

/**
 * Admin-only Gemini AI Chatbot powered by Firebase AI Logic (`Firebase.ai`).
 *
 * Security & Grounding Guarantees:
 * - Strictly enforces `UserRole.ADMIN` before issuing any model request.
 * - Grounded on live database snapshots (attendance, employees, supervisors, companies,
 *   buildings, floors, shifts, shift changes, and password reset requests).
 * - Never invents/assumes records and never modifies/deletes database rows.
 * - Propagates real errors transparently (no fake/mock fallback replies).
 */
class AdminAiChatbotService {

    companion object {
        const val MODEL_NAME = "gemini-3.8-flash"
        private const val REQUEST_TIMEOUT_MS = 60_000L

        private val SYSTEM_INSTRUCTION = """
            You are the KV Workplace Admin Database Intelligence Assistant.
            RULES (STRICT):
            1. Answer ONLY using the LIVE DATABASE SNAPSHOT supplied with the Admin's question.
            2. NEVER invent, estimate, or assume employee names, EMP IDs, counts, dates, shifts, or attendance records.
            3. If a count is 0 or no matching records exist in the snapshot, state that clearly and accurately.
            4. You have READ-ONLY access. NEVER claim to have modified, reset, or deleted database records. If the Admin asks to modify or delete records, direct them to use the dedicated Admin Portal screen (e.g., Employee Master, Password Management, or Super Admin Data Reset) for audited confirmation.
            5. Format reports concisely with clear counts, EMP IDs, names, buildings/floors, and shift details.
        """.trimIndent()
    }

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_NAME,
            systemInstruction = content { text(SYSTEM_INSTRUCTION) }
        )
    }

    fun streamAdminAnswer(
        actor: EmployeeEntity,
        userQuestion: String,
        liveDatabaseSnapshot: String,
        previousHistory: List<AdminChatMessageEntity>
    ): Flow<String> = flow {
        if (actor.role != UserRole.ADMIN) {
            throw SecurityException("Admin AI Chatbot is restricted exclusively to Administrators.")
        }
        val cleanQuestion = userQuestion.trim()
        require(cleanQuestion.isNotBlank()) { "Enter a question for the Admin Assistant." }

        val chatHistory: List<Content> = previousHistory
            .takeLast(12)
            .map { msg ->
                val role = if (msg.role == "user") "user" else "model"
                content(role = role) { text(msg.messageText) }
            }

        val groundedPrompt = buildString {
            appendLine("LIVE DATABASE SNAPSHOT (AUTHORITATIVE SOURCE OF TRUTH):")
            appendLine(liveDatabaseSnapshot)
            appendLine()
            appendLine("ADMIN QUESTION:")
            appendLine(cleanQuestion)
        }

        val accumulated = StringBuilder()
        try {
            withTimeout(REQUEST_TIMEOUT_MS) {
                val chat = model.startChat(history = chatHistory)
                chat.sendMessageStream(groundedPrompt).collect { chunk ->
                    val piece = chunk.text
                    if (!piece.isNullOrEmpty()) {
                        accumulated.append(piece)
                        emit(accumulated.toString())
                    }
                }
            }
            if (accumulated.isBlank()) {
                throw IllegalStateException("Gemini returned an empty response. Please try rephrasing your query.")
            }
        } catch (ce: CancellationException) {
            throw ce
        }
    }
}
