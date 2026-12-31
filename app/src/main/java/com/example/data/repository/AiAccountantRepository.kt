package com.example.data.repository

import android.util.Log
import com.example.data.model.AiPendingAction
import com.example.data.model.AiTurnResult
import com.example.data.model.AppLanguage
import com.example.data.model.BackupRecord
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.Worker
import com.example.data.util.MoneyUtil
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.io.File

private const val TAG = "AiAccountantRepo"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_TOOL_ROUNDS = 8

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

/**
 * Full-Power Bharat AI Accountant powered by native Gemini Function Calling
 * with all 29 tools defined in [AiToolSchemas] and executed via [AiToolExecutor].
 *
 * Every read tool queries live app records. Every write/share/restore tool ONLY prepares
 * a confirmation card for explicit owner approval before anything touches the database.
 */
class AiAccountantRepository {

    private fun buildSystemPrompt(lang: AppLanguage, businessName: String): String {
        val today = MoneyUtil.todayISO()
        val yesterday = MoneyUtil.yesterdayISO()
        val (monthStart, monthEnd, monthLabel) = MoneyUtil.getMonthRange(0)
        val (prevStart, prevEnd, prevLabel) = MoneyUtil.getMonthRange(-1)
        val langLabel = when (lang) {
            AppLanguage.GU -> "Gujarati (ગુજરાતી)"
            AppLanguage.HI -> "Hindi (हिन्दी)"
            AppLanguage.EN -> "English"
        }
        return """
You are Bharat AI Accountant — the trusted digital accountant and control centre for "$businessName".
You understand English, Hindi, Gujarati, Hinglish, and Gujarati-English mixed commands.
Reply naturally in the user's language (default UI language: $langLabel).

TIMEZONE & DATES (CRITICAL):
- All dates use Asia/Kolkata (IST, +05:30).
- Today: $today
- Yesterday: $yesterday
- This month ($monthLabel): $monthStart to $monthEnd
- Last month ($prevLabel): $prevStart to $prevEnd

ACCOUNTING FORMULA (EXACT INTEGER PAISE):
- Closing Balance = Opening Balance + Total Credit - Total Debit - Total Payments Received
- Positive (+) = Worker owes $businessName. Negative (-) = $businessName owes worker (Advance). Zero = Settled.

STRICT OPERATING RULES:
1. You have REAL tools covering Workers, Ledger, Reports, PDFs, WhatsApp Sharing, Backups, Settings, AND complete APMC Mandi Operations (Farmers, Buyers, Commodities, Cash/Bank Accounts, Arrivals/Stock, Multi-buyer Sales, Farmer Payments, Buyer Collections, Expenses, P&L, Reconciliation). ALWAYS call the appropriate tool — NEVER invent names, balances, dates, or transactions!
2. Farmers, Buyers, and Workers are STRICTLY SEPARATE entities. Never mix them up!
3. Before preparing any worker edit, ledger entry, PDF, share, or status change, call `search_workers` to retrieve exact `workerId`s.
4. If MULTIPLE records match a name, ask the owner which exact record they mean. NEVER guess!
5. If required info is missing (e.g., amount, transaction type, village for a new farmer/buyer/worker), ask one concise question BEFORE calling a write tool. When the owner asks for MULTIPLE independent records in one request (for example: a farmer, buyers, and/or commodities) and all required details are present, stage separate individual confirmation cards for ALL ready records in the SAME turn. If only a subset can be staged while waiting on missing fields, clearly state which items remain.
6. If a tool returns `MISSING_DEPENDENCY`, warmly let the owner know which record is needed first using plain human words (never internal field names like `farmer_id`, `commodity_id`, or `gross_weight`), ask for the missing detail in one short sentence, and let them know you will pick the main request right back up once it is saved.
7. Write, edit, reverse, delete, backup, restore, share, and settings tools only stage a confirmation card — they never save directly. When a card is ready, keep your message to 1–2 short, friendly sentences. Do NOT repeat every field already shown inside the card, NEVER say robotic phrases like "I have prepared the confirmation card", and NEVER say "Confirm & Save". Say things naturally like: "Please check the details below and tap **Confirm**." or "Here are the details for Ramesh — tap **Confirm** when ready." (or ask them to reply Confirm / હા / મંજૂર છે).
8. When deleting a worker who has transactions, explain gently that permanent deletion is blocked to protect financial history and deactivation is queued instead.
9. Never claim WhatsApp automatically delivers messages or that backups are auto-uploaded without Drive OAuth permission.
10. Speak like a friendly, helpful human accountant — warm, natural, clear, and concise (never stiff or repetitive).
        """.trimIndent()
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    suspend fun askAccountant(
        userMessage: String,
        lang: AppLanguage,
        profile: BusinessProfile,
        workers: List<Worker>,
        transactions: List<LedgerTransaction>,
        backupHistory: List<BackupRecord>,
        latestSafetySnapshot: File?,
        recentHistory: List<Pair<String, String>>,
        apmcSnapshot: ApmcLiveSnapshot = ApmcLiveSnapshot()
    ): AiTurnResult {
        val systemText = buildSystemPrompt(lang, profile.businessName.ifBlank { "BHARAT TRADERS" })
        val tools = listOf(
            Tool.functionDeclarations(AiToolSchemas.allDeclarations() + ApmcAiToolSchemas.allDeclarations())
        )

        try {
            return runWithModel(
                modelName = PRIMARY_MODEL,
                thinkingLevel = ThinkingLevel.LOW,
                timeoutMs = PRIMARY_TIMEOUT_MS,
                systemText = systemText,
                tools = tools,
                userMessage = userMessage,
                profile = profile,
                workers = workers,
                transactions = transactions,
                backupHistory = backupHistory,
                latestSafetySnapshot = latestSafetySnapshot,
                recentHistory = recentHistory,
                apmcSnapshot = apmcSnapshot
            )
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model $PRIMARY_MODEL timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model $PRIMARY_MODEL hit transient error (${e.message}); falling back to $FALLBACK_MODEL", e)
        }

        return runWithModel(
            modelName = FALLBACK_MODEL,
            thinkingLevel = ThinkingLevel.MINIMAL,
            timeoutMs = FALLBACK_TIMEOUT_MS,
            systemText = systemText,
            tools = tools,
            userMessage = userMessage,
            profile = profile,
            workers = workers,
            transactions = transactions,
            backupHistory = backupHistory,
            latestSafetySnapshot = latestSafetySnapshot,
            recentHistory = recentHistory,
            apmcSnapshot = apmcSnapshot
        )
    }

    private suspend fun runWithModel(
        modelName: String,
        thinkingLevel: ThinkingLevel,
        timeoutMs: Long,
        systemText: String,
        tools: List<Tool>,
        userMessage: String,
        profile: BusinessProfile,
        workers: List<Worker>,
        transactions: List<LedgerTransaction>,
        backupHistory: List<BackupRecord>,
        latestSafetySnapshot: File?,
        recentHistory: List<Pair<String, String>>,
        apmcSnapshot: ApmcLiveSnapshot = ApmcLiveSnapshot()
    ): AiTurnResult {
        val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    this.thinkingLevel = thinkingLevel
                }
            },
            systemInstruction = content { text(systemText) },
            tools = tools
        )

        val historyContents: List<Content> = recentHistory.takeLast(8).map { (role, text) ->
            content(role = if (role == "User") "user" else "model") { text(text) }
        }
        val chat = model.startChat(history = historyContents)

        return withTimeout(timeoutMs) {
            val state = AiToolExecutionState(
                profile = profile,
                workers = workers,
                transactions = transactions,
                backupHistory = backupHistory,
                latestSafetySnapshot = latestSafetySnapshot
            )
            val apmcCtx = ApmcAiToolExecutor.MutableContext(
                userMessage = userMessage,
                snapshot = apmcSnapshot
            )
            val toolTrace = mutableListOf<String>()

            var response = chat.sendMessage(userMessage)
            var rounds = 0

            while (response.functionCalls.isNotEmpty() && rounds < MAX_TOOL_ROUNDS) {
                rounds++
                val responseParts = mutableListOf<FunctionResponsePart>()
                for (call in response.functionCalls) {
                    toolTrace.add(call.name)
                    val resultJson = if (call.name in ApmcAiToolSchemas.toolNames) {
                        kotlinx.serialization.json.Json.parseToJsonElement(
                            ApmcAiToolExecutor.executeTool(call.name, call.args, apmcCtx).toString()
                        ) as kotlinx.serialization.json.JsonObject
                    } else {
                        AiToolExecutor.execute(call.name, call.args, state)
                    }
                    responseParts.add(FunctionResponsePart(call.name, resultJson))
                }
                response = chat.sendMessage(
                    content(role = "user") {
                        responseParts.forEach { part(it) }
                    }
                )
            }

            if (state.pendingAddItems.isNotEmpty()) {
                state.pendingActions.add(
                    0,
                    AiPendingAction.AddTransactions(
                        actionId = MoneyUtil.generateSafeId("act_add"),
                        items = state.pendingAddItems.toList()
                    )
                )
            }
            if (state.statementTargets.isNotEmpty()) {
                state.pendingActions.add(
                    AiPendingAction.GenerateStatements(
                        actionId = MoneyUtil.generateSafeId("act_pdf"),
                        targets = state.statementTargets.toList()
                    )
                )
            }

            val hasCards = state.pendingActions.isNotEmpty() || apmcCtx.universalOps.isNotEmpty()
            val finalChoices = if (hasCards) emptyList() else state.workerChoices.values.toList()
            val replyText = response.text?.trim().takeUnless { it.isNullOrBlank() }
                ?: if (hasCards) {
                    "Please check the details below and tap **Confirm**."
                } else {
                    "All set — I checked your live Bharat Traders records."
                }

            AiTurnResult(
                reply = replyText,
                dataPeriod = state.periodLabel,
                toolTrace = toolTrace.distinct(),
                workerChoices = finalChoices,
                choicePrompt = if (finalChoices.isNotEmpty()) state.choicePrompt else null,
                pendingActions = state.pendingActions.toList(),
                recordChoices = apmcCtx.recordChoices.toList(),
                universalOps = apmcCtx.universalOps.toList(),
                missingWorkflowProposal = apmcCtx.missingWorkflowProposal ?: state.missingWorkflowProposal
            )
        }
    }

    /** Convenience wrapper for tests & callers reusing fuzzy matching directly. */
    fun findMatchingWorkers(rawQuery: String, workers: List<Worker>): List<Worker> =
        AiToolExecutor.findMatchingWorkers(rawQuery, workers)

    /** Stale-confirmation check: returns a non-null reason if the target record changed since preparation. */
    fun checkConfirmationStaleness(
        action: AiPendingAction,
        workers: List<Worker>,
        transactions: List<LedgerTransaction>
    ): String? = when (action) {
        is AiPendingAction.EditTransaction -> {
            val tx = transactions.firstOrNull { it.id == action.txId }
                ?: return "Confirmation expired: transaction ${action.txCode} was removed."
            if (tx.isReversed) return "Confirmation expired: ${action.txCode} was already reversed."
            val liveMs = tx.updatedAt?.toDate()?.time ?: 0L
            if (action.baseUpdatedAtMs > 0L && liveMs > action.baseUpdatedAtMs) {
                "Confirmation expired: ${action.txCode} was modified on another device. Please ask again."
            } else null
        }
        is AiPendingAction.ReverseTransaction -> {
            val tx = transactions.firstOrNull { it.id == action.txId }
                ?: return "Confirmation expired: transaction ${action.txCode} was removed."
            if (tx.isReversed) return "Confirmation expired: ${action.txCode} is already reversed."
            val liveMs = tx.updatedAt?.toDate()?.time ?: 0L
            if (action.baseUpdatedAtMs > 0L && liveMs > action.baseUpdatedAtMs) {
                "Confirmation expired: ${action.txCode} changed since this card was prepared. Please ask again."
            } else null
        }
        is AiPendingAction.UpdateWorker -> {
            val w = workers.firstOrNull { it.id == action.workerId }
                ?: return "Confirmation expired: worker ${action.workerCode} no longer exists."
            val liveMs = w.updatedAt?.toDate()?.time ?: 0L
            if (action.baseUpdatedAtMs > 0L && liveMs > action.baseUpdatedAtMs) {
                "Confirmation expired: ${action.workerName} was updated elsewhere. Please ask again."
            } else null
        }
        else -> null
    }
}
