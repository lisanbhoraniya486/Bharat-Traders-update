package com.example.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.drive.CANONICAL_BACKUP_FILE_NAME
import com.example.data.drive.DriveAutoBackupWorker
import com.example.data.drive.DriveAuthState
import com.example.data.drive.GoogleDriveBackupService
import com.example.data.drive.KeystoreSecretStore
import com.example.data.export.ExportService
import com.example.data.firebase.friendlyFirestoreMessage
import com.example.data.model.AiActionStatus
import com.example.data.model.AiConversationRecord
import com.example.data.model.AiMessage
import com.example.data.model.AiMessageSyncStatus
import com.example.data.model.AiPendingAction
import com.example.data.model.AppLanguage
import com.example.data.model.AppTheme
import com.example.data.model.BackupFrequency
import com.example.data.model.PendingOpStatus
import com.example.data.model.PendingWorkflow
import com.example.data.model.ToastType
import com.example.data.model.TxDraft
import com.example.data.model.UniversalPendingOp
import com.example.data.model.WorkerDraft
import com.example.data.repository.AiAccountantRepository
import com.example.data.repository.AiChatRepository
import com.example.data.repository.ApmcAiToolExecutor
import com.example.data.repository.ApmcLiveSnapshot
import com.example.data.util.GujaratiAccountingParser
import com.example.data.util.MoneyUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TAG = "AiAccountantVM"

internal object AiAutoContinuePolicy {
    private val LIST_ITEM_REGEX = Regex("(?m)^\\s*(?:\\d+[.)]|[-•*])\\s+\\S+")
    private val ASSISTANT_NEXT_REGEX = Regex(
        "\\b(once\\s+(you\\s+)?confirm|after\\s+(you\\s+)?confirm|after\\s+saving|once\\s+saved|next\\s+(i['’]?ll|we['’]?ll|step|card|record|buyer|farmer|commodity|arrival|sale|payment)|remaining\\s+(record|item|buyer|farmer|commodity|step)|step\\s+1\\b|proceed\\s+(to|with)|wait\\s+for\\s+your\\s+confirmation\\s+before)\\b",
        RegexOption.IGNORE_CASE
    )
    private val USER_CHAIN_REGEX = Regex(
        "\\b(and\\s+then|after\\s+that|followed\\s+by|next\\s+(create|add|record|post|pay|collect))\\b",
        RegexOption.IGNORE_CASE
    )
    private val ENTITY_KEYWORDS = listOf(
        Regex("\\bfarmers?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bbuyers?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bcommodit(?:y|ies)\\b", RegexOption.IGNORE_CASE),
        Regex("\\barrivals?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bsales?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bpayments?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bcollections?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bexpenses?\\b", RegexOption.IGNORE_CASE),
        Regex("\\baccounts?\\b", RegexOption.IGNORE_CASE),
        Regex("\\bworkers?\\b", RegexOption.IGNORE_CASE),
        Regex("\\btransactions?\\b", RegexOption.IGNORE_CASE)
    )

    fun hasAnyPendingCards(messages: List<AiMessage>, nowMs: Long = System.currentTimeMillis()): Boolean =
        messages.any { msg ->
            val legacyExpired = (if (msg.createdAtMs > 0L) msg.createdAtMs else nowMs) +
                com.example.data.repository.PendingActionCodec.DEFAULT_TTL_MS < nowMs
            msg.universalOps.any { it.status == PendingOpStatus.PENDING && !it.isExpired(nowMs) } ||
                (!legacyExpired && msg.pendingActions.any { it.status == AiActionStatus.PENDING })
        }

    fun isMultiItemRequestText(text: String): Boolean {
        if (LIST_ITEM_REGEX.findAll(text).count() >= 2) return true
        if (USER_CHAIN_REGEX.containsMatchIn(text)) return true
        if (ENTITY_KEYWORDS.count { it.containsMatchIn(text) } >= 2) return true
        return false
    }

    fun assistantIndicatesNextStep(content: String): Boolean =
        ASSISTANT_NEXT_REGEX.containsMatchIn(content)

    fun shouldAutoContinue(
        messages: List<AiMessage>,
        confirmedMessageId: String,
        hasActiveWorkflow: Boolean,
        activeMultiStepRootPrompt: String?,
        consecutiveAutoCount: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (hasActiveWorkflow) return false
        if (consecutiveAutoCount >= 6) return false
        if (hasAnyPendingCards(messages, nowMs)) return false
        if (!activeMultiStepRootPrompt.isNullOrBlank()) return true
        val confirmedMsg = messages.firstOrNull { it.id == confirmedMessageId } ?: return false
        return assistantIndicatesNextStep(confirmedMsg.content)
    }
}

class AiAccountantViewModel(
    private val aiRepo: AiAccountantRepository,
    private val ledgerVm: LedgerViewModel,
    private val appContext: Context,
    private val onChangeLang: (AppLanguage) -> Unit = {},
    private val onChangeTheme: (AppTheme) -> Unit = {},
    private val apmcVm: ApmcViewModel? = null,
    private val chatRepo: AiChatRepository? = null
) : ViewModel() {

    private val ownerUid: String get() = ledgerVm.currentProfile.ownerId.ifBlank { apmcVm?.uid ?: "" }

    private val _conversations = MutableStateFlow<List<AiConversationRecord>>(emptyList())
    val conversations: StateFlow<List<AiConversationRecord>> = _conversations.asStateFlow()

    private val _activeConversationId = MutableStateFlow("")
    val activeConversationId: StateFlow<String> = _activeConversationId.asStateFlow()

    private val _messages = MutableStateFlow<List<AiMessage>>(emptyList())
    val messages: StateFlow<List<AiMessage>> = _messages.asStateFlow()

    private val _activeWorkflow = MutableStateFlow<PendingWorkflow?>(null)
    val activeWorkflow: StateFlow<PendingWorkflow?> = _activeWorkflow.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _busyActionId = MutableStateFlow<String?>(null)
    val busyActionId: StateFlow<String?> = _busyActionId.asStateFlow()

    private var activeMessagesJob: Job? = null
    private var activeMultiStepRootPrompt: String? = null
    private var consecutiveAutoContinueCount: Int = 0

    init {
        val repo = chatRepo
        val uid = ownerUid
        if (repo != null && uid.isNotBlank()) {
            val cachedConvs = repo.readCachedConversations(uid)
            _conversations.value = cachedConvs
            val initialConv = repo.getLastActiveConversationId(uid)
                ?: cachedConvs.firstOrNull()?.id
                ?: repo.generateConversationId()
            _activeConversationId.value = initialConv
            repo.setLastActiveConversationId(uid, initialConv)
            _messages.value = repo.readCachedMessages(uid, initialConv)
            cachedConvs.firstOrNull { it.id == initialConv }?.pendingWorkflowJson?.let { wfRaw ->
                _activeWorkflow.value = com.example.data.repository.PendingWorkflowCodec.fromJson(wfRaw)
            }

            viewModelScope.launch {
                repo.flushOfflineQueue(uid)
                repo.observeConversations(uid).collect { list ->
                    _conversations.value = list
                    if (_activeWorkflow.value == null) {
                        val activeWfRaw = list.firstOrNull { it.id == _activeConversationId.value }?.pendingWorkflowJson
                        com.example.data.repository.PendingWorkflowCodec.fromJson(activeWfRaw)?.let { restored ->
                            _activeWorkflow.value = restored
                        }
                    }
                }
            }
            subscribeActiveMessages(initialConv)
        }
    }

    private fun setActiveWorkflowPersisted(wf: PendingWorkflow?) {
        _activeWorkflow.value = wf
        val repo = chatRepo ?: return
        val uid = ownerUid.takeIf { it.isNotBlank() } ?: return
        val convId = _activeConversationId.value.takeIf { it.isNotBlank() } ?: return
        val json = wf?.let { com.example.data.repository.PendingWorkflowCodec.toJson(it) }
        viewModelScope.launch { repo.saveWorkflowState(uid, convId, json) }
    }

    private fun subscribeActiveMessages(convId: String) {
        val repo = chatRepo ?: return
        val uid = ownerUid.takeIf { it.isNotBlank() } ?: return
        activeMessagesJob?.cancel()
        activeMessagesJob = viewModelScope.launch {
            repo.observeMessages(uid, convId).collect { list ->
                if (_activeConversationId.value == convId && list.isNotEmpty()) {
                    _messages.value = list
                }
            }
        }
    }

    fun startNewConversation() {
        val repo = chatRepo
        val newId = repo?.generateConversationId() ?: MoneyUtil.generateSafeId("conv")
        activeMessagesJob?.cancel()
        activeMultiStepRootPrompt = null
        consecutiveAutoContinueCount = 0
        _activeConversationId.value = newId
        _messages.value = emptyList()
        _activeWorkflow.value = null
        if (repo != null && ownerUid.isNotBlank()) {
            repo.setLastActiveConversationId(ownerUid, newId)
            viewModelScope.launch {
                repo.ensureConversationExists(ownerUid, newId, "New Chat")
            }
        }
    }

    fun switchConversation(convId: String) {
        if (convId.isBlank() || convId == _activeConversationId.value) return
        val repo = chatRepo ?: return
        val uid = ownerUid.takeIf { it.isNotBlank() } ?: return
        activeMultiStepRootPrompt = null
        consecutiveAutoContinueCount = 0
        _activeConversationId.value = convId
        val convWf = _conversations.value.firstOrNull { it.id == convId }?.pendingWorkflowJson
        _activeWorkflow.value = com.example.data.repository.PendingWorkflowCodec.fromJson(convWf)
        repo.setLastActiveConversationId(uid, convId)
        _messages.value = repo.readCachedMessages(uid, convId)
        subscribeActiveMessages(convId)
    }

    fun clearChat() {
        startNewConversation()
    }

    private fun currentApmcSnapshot(): ApmcLiveSnapshot = apmcVm?.let {
        ApmcLiveSnapshot(
            farmers = it.farmers.value,
            buyers = it.buyers.value,
            commodities = it.commodities.value,
            cashBankAccounts = it.cashBankAccounts.value,
            arrivals = it.arrivals.value,
            sales = it.sales.value,
            allocations = it.allocations.value,
            farmerPayments = it.farmerPayments.value,
            buyerPayments = it.buyerPayments.value,
            expenses = it.expenses.value,
            entries = it.accountingEntries.value
        )
    } ?: ApmcLiveSnapshot()

    private fun persistMsg(msg: AiMessage) {
        val repo = chatRepo ?: return
        val uid = ownerUid.takeIf { it.isNotBlank() } ?: return
        val convId = _activeConversationId.value.ifBlank {
            val id = repo.generateConversationId()
            _activeConversationId.value = id
            repo.setLastActiveConversationId(uid, id)
            id
        }
        repo.writeCachedMessages(uid, convId, _messages.value)
        viewModelScope.launch {
            val sync = repo.persistMessage(uid, convId, msg.copy(conversationId = convId))
            _messages.value = _messages.value.map { if (it.id == msg.id) it.copy(syncStatus = sync) else it }
            repo.writeCachedMessages(uid, convId, _messages.value)
        }
    }

    private fun appendAssistant(
        content: String,
        isError: Boolean = false,
        dataPeriod: String? = null,
        toolTrace: List<String> = emptyList(),
        pendingActions: List<AiPendingAction> = emptyList(),
        universalOps: List<UniversalPendingOp> = emptyList(),
        workerChoices: List<com.example.data.model.AiWorkerChoice> = emptyList(),
        choicePrompt: String? = null
    ) {
        val m = AiMessage(
            id = chatRepo?.generateMessageId(false) ?: MoneyUtil.generateSafeId("msg_a"),
            conversationId = _activeConversationId.value,
            isUser = false,
            content = content,
            dataPeriod = dataPeriod,
            timestamp = MoneyUtil.nowTimeHHMM(),
            createdAtMs = System.currentTimeMillis(),
            isError = isError,
            syncStatus = if (chatRepo != null) AiMessageSyncStatus.PENDING else AiMessageSyncStatus.SYNCED,
            toolTrace = toolTrace,
            workerChoices = workerChoices,
            choicePrompt = choicePrompt,
            pendingActions = pendingActions,
            universalOps = universalOps
        )
        _messages.value = _messages.value + m
        persistMsg(m)
    }

    fun sendMessage(rawText: String, lang: AppLanguage) {
        val text = rawText.trim()
        if (text.isEmpty() || _isThinking.value) return

        val convId = _activeConversationId.value.ifBlank {
            (chatRepo?.generateConversationId() ?: MoneyUtil.generateSafeId("conv")).also {
                _activeConversationId.value = it
                if (ownerUid.isNotBlank()) chatRepo?.setLastActiveConversationId(ownerUid, it)
            }
        }
        val userMsg = AiMessage(
            id = chatRepo?.generateMessageId(true) ?: MoneyUtil.generateSafeId("msg_u"),
            conversationId = convId,
            isUser = true,
            content = text,
            timestamp = MoneyUtil.nowTimeHHMM(),
            createdAtMs = System.currentTimeMillis(),
            syncStatus = if (chatRepo != null) AiMessageSyncStatus.PENDING else AiMessageSyncStatus.SYNCED
        )
        _messages.value = _messages.value + userMsg
        persistMsg(userMsg)

        // 1. Direct Typed Confirmation Bypass — NEVER calls Gemini when confirming a single pending card!
        if (GujaratiAccountingParser.isDirectTypedConfirmation(text)) {
            val nowMs = System.currentTimeMillis()
            val pendingUniversal = _messages.value.flatMap { m ->
                m.universalOps.filter { it.status == PendingOpStatus.PENDING && !it.isExpired(nowMs) }.map { m.id to it }
            }
            val pendingLegacy = _messages.value.flatMap { m ->
                val expiresAt = (if (m.createdAtMs > 0L) m.createdAtMs else nowMs) + com.example.data.repository.PendingActionCodec.DEFAULT_TTL_MS
                if (nowMs > expiresAt) emptyList()
                else m.pendingActions.filter { it.status == AiActionStatus.PENDING }.map { m.id to it }
            }
            val totalPending = pendingUniversal.size + pendingLegacy.size
            if (totalPending == 1) {
                if (pendingUniversal.size == 1) {
                    val (mId, op) = pendingUniversal.first()
                    confirmUniversalOp(mId, op, lang)
                } else {
                    val (mId, act) = pendingLegacy.first()
                    confirmAction(appContext, mId, act, lang)
                }
                return
            } else if (totalPending > 1) {
                appendAssistant(
                    when (lang) {
                        AppLanguage.GU -> "એકથી વધુ કાર્ડ બાકી છે — કૃપા કરીને જે સેવ કરવું હોય તે કાર્ડ પર **કન્ફર્મ** દબાવો."
                        AppLanguage.HI -> "एक से अधिक कार्ड लंबित हैं — कृपया सही कार्ड पर **पुष्टि करें** दबाएं।"
                        AppLanguage.EN -> "You have a few cards waiting below — please tap **Confirm** on the card you'd like to save."
                    }
                )
                return
            }
        }

        // 2. Direct Typed Cancellation Bypass
        if (GujaratiAccountingParser.isDirectTypedCancellation(text)) {
            val pendingUniversal = _messages.value.flatMap { m ->
                m.universalOps.filter { it.status == PendingOpStatus.PENDING }.map { m.id to it }
            }
            val pendingLegacy = _messages.value.flatMap { m ->
                m.pendingActions.filter { it.status == AiActionStatus.PENDING }.map { m.id to it }
            }
            if (pendingUniversal.isNotEmpty() || pendingLegacy.isNotEmpty() || _activeWorkflow.value != null) {
                pendingUniversal.forEach { (mId, op) -> cancelUniversalOp(mId, op.operationId) }
                pendingLegacy.forEach { (mId, act) -> cancelAction(mId, act.actionId) }
                setActiveWorkflowPersisted(null)
                activeMultiStepRootPrompt = null
                consecutiveAutoContinueCount = 0
                appendAssistant("Cancelled pending confirmation(s). Nothing was saved.")
                return
            }
        }

        consecutiveAutoContinueCount = 0
        val prevAssistant = _messages.value.dropLast(1).lastOrNull { !it.isUser }
        activeMultiStepRootPrompt = when {
            AiAutoContinuePolicy.isMultiItemRequestText(text) -> text
            activeMultiStepRootPrompt != null && prevAssistant != null &&
                (prevAssistant.content.contains("?") || AiAutoContinuePolicy.assistantIndicatesNextStep(prevAssistant.content)) ->
                activeMultiStepRootPrompt
            else -> null
        }

        _isThinking.value = true
        val history = _messages.value.takeLast(10).map { (if (it.isUser) "User" else "Assistant") to it.content }

        viewModelScope.launch {
            try {
                val wfContextPrefix = _activeWorkflow.value?.let { wf ->
                    val dep = wf.missingDependencies.getOrNull(wf.activeDependencyIndex)
                    if (dep != null) {
                        val cleanName = dep.requestedName.trim().replace("\"", "").replace("'", "")
                        val cleanFields = dep.requiredFields
                            .joinToString(", ") { com.example.data.model.WorkflowDependencyKind.humanizeField(it) }
                        "[ACTIVE MISSING-RECORD WORKFLOW: Waiting to create missing ${com.example.data.model.WorkflowDependencyKind.humanKindLabel(dep.kind)} $cleanName. Needed details: $cleanFields. Original pending task: ${wf.originalToolName} ${wf.originalArgsJson}. If the owner provided the missing details, call create_${dep.kind.value} right now and reply in 1-2 short, friendly sentences without repeating card fields (never say Confirm & Save — say Confirm).]\n"
                    } else ""
                }.orEmpty()

                val turn = aiRepo.askAccountant(
                    userMessage = wfContextPrefix + text,
                    lang = lang,
                    profile = ledgerVm.currentProfile,
                    workers = ledgerVm.currentWorkers,
                    transactions = ledgerVm.currentTransactions,
                    backupHistory = ledgerVm.backupHistory.value,
                    latestSafetySnapshot = ExportService.latestSafetySnapshot(appContext),
                    recentHistory = history,
                    apmcSnapshot = currentApmcSnapshot()
                )
                turn.missingWorkflowProposal?.let { setActiveWorkflowPersisted(it) }
                val stampedOps = turn.universalOps.mapIndexed { _, op ->
                    val wf = _activeWorkflow.value
                    if (wf != null && op.workflowId == null) {
                        op.copy(
                            workflowId = wf.workflowId,
                            workflowDependencyIndex = wf.activeDependencyIndex,
                            workflowStepLabel = "Step ${wf.activeDependencyIndex + 1} of ${wf.missingDependencies.size + 1}: Create required record first"
                        )
                    } else op
                }
                appendAssistant(
                    content = turn.reply,
                    dataPeriod = turn.dataPeriod,
                    toolTrace = turn.toolTrace,
                    workerChoices = turn.workerChoices,
                    choicePrompt = turn.choicePrompt,
                    pendingActions = turn.pendingActions,
                    universalOps = stampedOps
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI accountant timed out", e)
                appendAssistant("Bharat AI timed out. Please try again.", isError = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI accountant failed", e)
                appendAssistant(friendlyFirestoreMessage(e, "Bharat AI request failed. Please verify your connection."), isError = true)
            } finally {
                _isThinking.value = false
            }
        }
    }

    // --- Universal Pending Op Execution (with Workflow Auto-Resume!) ---

    fun cancelUniversalOp(messageId: String, operationId: String) {
        val cancelledOp = _messages.value
            .firstOrNull { it.id == messageId }
            ?.universalOps
            ?.firstOrNull { it.operationId == operationId }
        if (cancelledOp?.workflowId != null && cancelledOp.workflowId == _activeWorkflow.value?.workflowId) {
            setActiveWorkflowPersisted(null)
        }
        updateUniversalOp(messageId, operationId) { it.copy(status = PendingOpStatus.CANCELLED) }
    }

    private fun updateUniversalOp(
        messageId: String,
        operationId: String,
        transform: (UniversalPendingOp) -> UniversalPendingOp
    ) {
        var updatedMsg: AiMessage? = null
        _messages.value = _messages.value.map { msg ->
            if (msg.id != messageId) msg
            else msg.copy(
                universalOps = msg.universalOps.map { if (it.operationId == operationId) transform(it) else it }
            ).also { updatedMsg = it }
        }
        updatedMsg?.let { m ->
            val repo = chatRepo
            if (repo != null && ownerUid.isNotBlank() && _activeConversationId.value.isNotBlank()) {
                viewModelScope.launch { repo.updateMessageUniversalOps(ownerUid, _activeConversationId.value, m) }
            }
        }
    }

    fun confirmUniversalOp(messageId: String, op: UniversalPendingOp, lang: AppLanguage) {
        val vm = apmcVm ?: run {
            updateUniversalOp(messageId, op.operationId) { it.copy(status = PendingOpStatus.FAILED, error = "APMC module unavailable.") }
            return
        }
        if (_busyActionId.value != null || op.status != PendingOpStatus.PENDING) return
        _busyActionId.value = op.operationId

        viewModelScope.launch {
            var autoContinueSummary: Pair<String, String?>? = null
            val beforeAccountBalances = vm.cashBankAccounts.value.associate { it.id to it.currentBalancePaise }
            try {
                val res = ApmcAiToolExecutor.executeConfirmedOp(
                    op = op,
                    apmcVm = vm,
                    isAlreadyExecuted = { key -> chatRepo?.isOpKeyExecuted(ownerUid, key) == true },
                    markExecuted = { key -> chatRepo?.markOpKeyExecuted(ownerUid, key) }
                )
                if (res.ok) {
                    val accountDelta = ApmcAiToolExecutor.computeAccountDelta(op)
                    val updatedAccountBalances = beforeAccountBalances.toMutableMap().apply {
                        if (accountDelta != null) {
                            val (accId, delta) = accountDelta
                            val base = this[accId] ?: vm.cashBankAccounts.value.firstOrNull { it.id == accId }?.currentBalancePaise ?: 0L
                            this[accId] = base + delta
                        }
                    }
                    val liveAfter = currentApmcSnapshot()
                    val changedMessages = mutableListOf<AiMessage>()
                    _messages.value = _messages.value.map { msg ->
                        val step1 = if (msg.id != messageId) msg else msg.copy(
                            universalOps = msg.universalOps.map {
                                if (it.operationId == op.operationId) {
                                    it.copy(status = PendingOpStatus.EXECUTED, resultSummary = res.summary, resultRef = res.createdRecordId)
                                } else {
                                    it
                                }
                            }
                        )
                        val refreshedOps = if (accountDelta != null) {
                            ApmcAiToolExecutor.refreshPendingOpsAfterAccountChange(
                                ops = step1.universalOps,
                                live = liveAfter,
                                previousAccountBalances = beforeAccountBalances,
                                updatedAccountBalances = updatedAccountBalances,
                                completedOpId = op.operationId
                            )
                        } else {
                            step1.universalOps
                        }
                        val finalMsg = if (refreshedOps != step1.universalOps) step1.copy(universalOps = refreshedOps) else step1
                        if (finalMsg != msg) changedMessages.add(finalMsg)
                        finalMsg
                    }
                    val repo = chatRepo
                    if (repo != null && ownerUid.isNotBlank() && _activeConversationId.value.isNotBlank()) {
                        changedMessages.forEach { changed ->
                            viewModelScope.launch { repo.updateMessageUniversalOps(ownerUid, _activeConversationId.value, changed) }
                        }
                    }
                    ledgerVm.notify(ToastType.SUCCESS, res.summary)

                    // Check if this created record completes a dependency in an active Missing-Record Workflow!
                    val wf = _activeWorkflow.value
                    if (wf != null && op.workflowId == wf.workflowId && res.createdRecordId != null) {
                        resumeWorkflowAfterCreation(wf, res.createdRecordId, res.createdRecordLabel ?: res.createdRecordId, lang)
                    } else {
                        appendAssistant("Done — ${res.summary}")
                        val shouldContinue = AiAutoContinuePolicy.shouldAutoContinue(
                            messages = _messages.value,
                            confirmedMessageId = messageId,
                            hasActiveWorkflow = _activeWorkflow.value != null,
                            activeMultiStepRootPrompt = activeMultiStepRootPrompt,
                            consecutiveAutoCount = consecutiveAutoContinueCount
                        )
                        if (shouldContinue) {
                            autoContinueSummary = res.summary to res.createdRecordId
                        }
                    }
                } else {
                    val status = when {
                        res.expired -> PendingOpStatus.EXPIRED
                        res.stale -> PendingOpStatus.STALE
                        else -> PendingOpStatus.FAILED
                    }
                    updateUniversalOp(messageId, op.operationId) { it.copy(status = status, error = res.summary) }
                    ledgerVm.notify(ToastType.ERROR, res.summary)
                }
            } finally {
                _busyActionId.value = null
            }
            autoContinueSummary?.let { (summary, createdId) ->
                runAutoContinueTurn(savedSummary = summary, createdRecordId = createdId, lang = lang)
            }
        }
    }

    private suspend fun runAutoContinueTurn(
        savedSummary: String,
        createdRecordId: String?,
        lang: AppLanguage
    ) {
        if (_isThinking.value) return
        consecutiveAutoContinueCount++
        _isThinking.value = true
        try {
            // Brief settle delay so Firestore snapshot listeners reflect the newly saved record in live snapshots.
            delay(150L)
            val history = _messages.value.takeLast(12).map { (if (it.isUser) "User" else "Assistant") to it.content }
            val continuationPrompt = buildString {
                append("[AUTO-CONTINUE AFTER CONFIRMED ACTION: ")
                append("The owner just confirmed and saved: $savedSummary")
                if (!createdRecordId.isNullOrBlank()) append(" (ID: $createdRecordId)")
                append(". ")
                activeMultiStepRootPrompt?.let { root ->
                    append("Original multi-record request: \"\"\"$root\"\"\". ")
                }
                append("Inspect the live database records now. ")
                append("If any remaining records or steps from the user's request are still pending, stage their separate confirmation cards now (you may stage multiple independent confirmation cards in the same turn when all required fields are known) or ask concisely for any missing details. ")
                append("Do NOT re-create the record that was just saved. Keep your reply short and friendly (1-2 sentences, do not repeat fields already shown inside cards, and say Confirm rather than Confirm & Save). ")
                append("If ALL requested records and steps are now complete, reply with a warm, brief completion summary without calling write tools.]")
            }

            val turn = aiRepo.askAccountant(
                userMessage = continuationPrompt,
                lang = lang,
                profile = ledgerVm.currentProfile,
                workers = ledgerVm.currentWorkers,
                transactions = ledgerVm.currentTransactions,
                backupHistory = ledgerVm.backupHistory.value,
                latestSafetySnapshot = ExportService.latestSafetySnapshot(appContext),
                recentHistory = history,
                apmcSnapshot = currentApmcSnapshot()
            )
            turn.missingWorkflowProposal?.let { setActiveWorkflowPersisted(it) }
            val stampedOps = turn.universalOps.map { op ->
                val wf = _activeWorkflow.value
                if (wf != null && op.workflowId == null) {
                    op.copy(
                        workflowId = wf.workflowId,
                        workflowDependencyIndex = wf.activeDependencyIndex,
                        workflowStepLabel = "Step ${wf.activeDependencyIndex + 1} of ${wf.missingDependencies.size + 1}: Create required record first"
                    )
                } else op
            }
            appendAssistant(
                content = turn.reply,
                dataPeriod = turn.dataPeriod,
                toolTrace = turn.toolTrace,
                workerChoices = turn.workerChoices,
                choicePrompt = turn.choicePrompt,
                pendingActions = turn.pendingActions,
                universalOps = stampedOps
            )
            val hasMorePending = stampedOps.isNotEmpty() || turn.pendingActions.isNotEmpty() || turn.missingWorkflowProposal != null
            if (!hasMorePending && !turn.reply.contains("?") && !AiAutoContinuePolicy.assistantIndicatesNextStep(turn.reply)) {
                activeMultiStepRootPrompt = null
                consecutiveAutoContinueCount = 0
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Auto-continue turn timed out", e)
            appendAssistant("Saved the previous record, and AI continuation timed out. Tap or ask to continue when ready.", isError = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Auto-continue turn failed", e)
            appendAssistant(friendlyFirestoreMessage(e, "Saved the previous record, but continuing automatically failed."), isError = true)
        } finally {
            _isThinking.value = false
        }
    }

    private suspend fun resumeWorkflowAfterCreation(
        wf: PendingWorkflow,
        createdId: String,
        createdLabel: String,
        lang: AppLanguage
    ) {
        val depIdx = wf.activeDependencyIndex
        val dep = wf.missingDependencies.getOrNull(depIdx) ?: return
        val updatedDeps = wf.missingDependencies.toMutableList()
        updatedDeps[depIdx] = dep.copy(status = "created", createdRecordId = createdId, createdRecordLabel = createdLabel)
        val updatedResolved = wf.resolvedIds.toMutableMap()
        dep.argSlot?.let { updatedResolved[it] = createdId }

        val nextIdx = updatedDeps.indexOfFirst { it.status != "created" && it.status != "skipped" }
        if (nextIdx >= 0) {
            val nextWf = wf.copy(missingDependencies = updatedDeps, activeDependencyIndex = nextIdx, resolvedIds = updatedResolved, updatedAtMs = System.currentTimeMillis())
            setActiveWorkflowPersisted(nextWf)
            val nextDep = updatedDeps[nextIdx]
            val cleanNextName = nextDep.requestedName.trim().replace("\"", "").replace("'", "")
            val cleanNextFields = nextDep.missingFields
                .map { com.example.data.model.WorkflowDependencyKind.humanizeField(it) }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
                .ifBlank { "details" }
            appendAssistant(
                "Saved $createdLabel.\n\nNext, we need ${com.example.data.model.WorkflowDependencyKind.humanKindLabel(nextDep.kind)} $cleanNextName — please share its $cleanNextFields."
            )
            return
        }

        // All dependencies created! Patch both flat and nested array slots (allocations[i].buyerNameOrId / items[i].workerId)
        val patched = com.example.data.repository.PendingWorkflowCodec.patchOriginalArgs(wf.originalArgsJson, updatedResolved)
        setActiveWorkflowPersisted(null)

        if (wf.originalToolName == "add_transaction") {
            val parsedJson = kotlinx.serialization.json.Json.parseToJsonElement(patched.toString()) as kotlinx.serialization.json.JsonObject
            val state = com.example.data.repository.AiToolExecutionState(
                profile = ledgerVm.currentProfile,
                workers = ledgerVm.currentWorkers,
                transactions = ledgerVm.currentTransactions,
                backupHistory = ledgerVm.backupHistory.value,
                latestSafetySnapshot = ExportService.latestSafetySnapshot(appContext)
            )
            com.example.data.repository.AiToolExecutor.execute("add_transaction", parsedJson, state)
            if (state.pendingAddItems.isNotEmpty()) {
                val addCard = AiPendingAction.AddTransactions(
                    actionId = MoneyUtil.generateSafeId("act_add"),
                    items = state.pendingAddItems.toList()
                )
                appendAssistant(
                    content = "Saved $createdLabel. Your worker transaction is ready below — please check it and tap **Confirm**.",
                    pendingActions = listOf(addCard)
                )
            } else {
                appendAssistant("Saved $createdLabel. Please share any remaining details for your worker transaction.")
            }
            return
        }

        val argsMap = mutableMapOf<String, Any?>()
        patched.keys().forEach { k -> argsMap[k] = patched.opt(k) }

        val ctx = ApmcAiToolExecutor.MutableContext(wf.originalMessage, currentApmcSnapshot())
        ApmcAiToolExecutor.executeTool(wf.originalToolName, argsMap, ctx)

        if (ctx.universalOps.isNotEmpty()) {
            val resumedOps = ctx.universalOps.map {
                it.copy(workflowStepLabel = "Final step: Ready to confirm")
            }
            appendAssistant(
                content = "Saved $createdLabel. Your original request is ready below — please check the details and tap **Confirm**.",
                universalOps = resumedOps
            )
        } else {
            appendAssistant("Saved $createdLabel. Please share any remaining details for your original request.")
        }
    }

    // --- Existing Worker / Report / PDF / Backup / Settings Actions (100% preserved) ---

    private fun updateAction(messageId: String, actionId: String, transform: (AiPendingAction) -> AiPendingAction) {
        var updatedMsg: AiMessage? = null
        _messages.value = _messages.value.map { msg ->
            if (msg.id != messageId) msg
            else msg.copy(
                pendingActions = msg.pendingActions.map { act ->
                    if (act.actionId == actionId) transform(act) else act
                }
            ).also { updatedMsg = it }
        }
        updatedMsg?.let { m ->
            val repo = chatRepo
            if (repo != null && ownerUid.isNotBlank() && _activeConversationId.value.isNotBlank()) {
                viewModelScope.launch { repo.updateMessagePendingActions(ownerUid, _activeConversationId.value, m) }
            }
        }
    }

    private fun markStatus(
        messageId: String,
        actionId: String,
        status: AiActionStatus,
        summary: String? = null,
        error: String? = null,
        savedTxCodes: List<String>? = null
    ) {
        updateAction(messageId, actionId) { act ->
            when (act) {
                is AiPendingAction.AddTransactions -> act.copy(
                    status = status,
                    savedSummary = summary,
                    error = error,
                    savedTxCodes = savedTxCodes ?: act.savedTxCodes
                )
                is AiPendingAction.EditTransaction -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.ReverseTransaction -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.GenerateStatements -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.ShareStatement -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.CreateWorker -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.UpdateWorker -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.ToggleWorkerStatus -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.DeleteWorker -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.GenerateBusinessReportPdf -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.CreateBackup -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.RestoreBackup -> act.copy(status = status, savedSummary = summary, error = error)
                is AiPendingAction.UpdateSettings -> act.copy(status = status, savedSummary = summary, error = error)
            }
        }
    }

    fun cancelAction(messageId: String, actionId: String) {
        markStatus(messageId, actionId, AiActionStatus.CANCELLED)
    }

    fun confirmAction(context: Context, messageId: String, action: AiPendingAction, lang: AppLanguage) {
        if (_busyActionId.value != null || action.status != AiActionStatus.PENDING) return
        val msgCreatedMs = _messages.value.firstOrNull { it.id == messageId }?.createdAtMs ?: System.currentTimeMillis()
        val expiresAtMs = (if (msgCreatedMs > 0L) msgCreatedMs else System.currentTimeMillis()) + com.example.data.repository.PendingActionCodec.DEFAULT_TTL_MS
        val guardError = com.example.data.repository.PendingActionCodec.validateBeforeExecute(
            actionStatus = action.status,
            expiresAtMs = expiresAtMs,
            cardOwnerId = ownerUid,
            currentOwnerId = ledgerVm.currentProfile.ownerId.ifBlank { ownerUid },
            idempotencyKey = "legacy_${action.actionId}",
            isAlreadyExecuted = { key -> chatRepo?.isOpKeyExecuted(ownerUid, key) == true }
        )
        if (guardError != null) {
            ledgerVm.notify(ToastType.ERROR, guardError)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = guardError)
            return
        }
        _busyActionId.value = action.actionId

        viewModelScope.launch {
            var legacyAutoContinueSummary: String? = null
            try {
                val staleReason = aiRepo.checkConfirmationStaleness(
                    action = action,
                    workers = ledgerVm.currentWorkers,
                    transactions = ledgerVm.currentTransactions
                )
                if (staleReason != null) {
                    ledgerVm.notify(ToastType.ERROR, staleReason)
                    markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = staleReason)
                    return@launch
                }

                when (action) {
                    is AiPendingAction.AddTransactions -> executeAddTransactions(messageId, action)
                    is AiPendingAction.EditTransaction -> executeEditTransaction(messageId, action)
                    is AiPendingAction.ReverseTransaction -> executeReverseTransaction(messageId, action)
                    is AiPendingAction.GenerateStatements -> executeGenerateStatements(context, messageId, action, lang)
                    is AiPendingAction.ShareStatement -> executeShareStatement(context, messageId, action)
                    is AiPendingAction.CreateWorker -> executeCreateWorker(messageId, action, lang)
                    is AiPendingAction.UpdateWorker -> executeUpdateWorker(messageId, action)
                    is AiPendingAction.ToggleWorkerStatus -> executeToggleWorkerStatus(messageId, action)
                    is AiPendingAction.DeleteWorker -> executeDeleteWorker(messageId, action)
                    is AiPendingAction.GenerateBusinessReportPdf -> executeGenerateBusinessReportPdf(context, messageId, action)
                    is AiPendingAction.CreateBackup -> executeCreateBackup(context, messageId, action)
                    is AiPendingAction.RestoreBackup -> executeRestoreBackup(messageId, action)
                    is AiPendingAction.UpdateSettings -> executeUpdateSettings(messageId, action)
                }
                val savedAction = _messages.value.firstOrNull { it.id == messageId }
                    ?.pendingActions?.firstOrNull { it.actionId == action.actionId }
                if (savedAction?.status == AiActionStatus.SAVED) {
                    chatRepo?.markOpKeyExecuted(ownerUid, "legacy_${action.actionId}")
                    val isDataMutation = action is AiPendingAction.CreateWorker ||
                        action is AiPendingAction.AddTransactions ||
                        action is AiPendingAction.EditTransaction ||
                        action is AiPendingAction.ReverseTransaction ||
                        action is AiPendingAction.UpdateWorker ||
                        action is AiPendingAction.ToggleWorkerStatus ||
                        action is AiPendingAction.DeleteWorker
                    if (isDataMutation && AiAutoContinuePolicy.shouldAutoContinue(
                            messages = _messages.value,
                            confirmedMessageId = messageId,
                            hasActiveWorkflow = _activeWorkflow.value != null,
                            activeMultiStepRootPrompt = activeMultiStepRootPrompt,
                            consecutiveAutoCount = consecutiveAutoContinueCount
                        )
                    ) {
                        legacyAutoContinueSummary = savedAction.savedSummary ?: "Worker action completed"
                    }
                }
            } finally {
                _busyActionId.value = null
            }
            legacyAutoContinueSummary?.let { summary ->
                runAutoContinueTurn(savedSummary = summary, createdRecordId = null, lang = lang)
            }
        }
    }

    private suspend fun executeAddTransactions(messageId: String, action: AiPendingAction.AddTransactions) {
        val savedCodes = mutableListOf<String>()
        var anyPendingOffline = false
        var errMsg: String? = null
        for (item in action.items) {
            val worker = ledgerVm.currentWorkers.firstOrNull { it.id == item.workerId }
            if (worker == null) { errMsg = "Worker ${item.workerName} not found."; break }
            val res = ledgerVm.addTransactionDirect(
                worker = worker,
                draft = TxDraft(
                    workerId = item.workerId, date = item.date, time = item.time, type = item.type,
                    amount = MoneyUtil.paiseToEditableRupees(item.amountPaise), description = item.description,
                    workDetails = item.workDetails, paymentMethod = item.paymentMethod,
                    referenceNumber = item.referenceNumber, notes = item.notes, clientRequestId = item.clientRequestId
                ),
                amountPaise = item.amountPaise
            )
            res.onSuccess { outcome ->
                savedCodes.add(outcome.txCode)
                if (outcome.pendingOffline) anyPendingOffline = true
            }.onFailure { errMsg = friendlyFirestoreMessage(it, "Save failed.") }
            if (errMsg != null) break
        }
        if (errMsg == null) {
            val lastBal = action.items.lastOrNull()?.let { " Projected balance: ${MoneyUtil.formatINR(it.projectedBalancePaise)}." }.orEmpty()
            val sum = if (anyPendingOffline) "Queued offline (${savedCodes.joinToString(", ")}) — Pending Sync."
            else "Saved ${savedCodes.joinToString(", ")}.$lastBal"
            ledgerVm.notify(if (anyPendingOffline) ToastType.INFO else ToastType.SUCCESS, sum)
            if (!anyPendingOffline) DriveAutoBackupWorker.enqueueDebouncedUpdate(appContext)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = sum, savedTxCodes = savedCodes)
        } else {
            ledgerVm.notify(ToastType.ERROR, errMsg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = errMsg)
        }
    }

    private suspend fun executeEditTransaction(messageId: String, action: AiPendingAction.EditTransaction) {
        val tx = ledgerVm.currentTransactions.firstOrNull { it.id == action.txId }
        val worker = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId }
        if (tx == null || worker == null) { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Transaction or worker not found."); return }
        val res = ledgerVm.editTransactionDirect(
            tx, worker,
            TxDraft(worker.id, action.afterDate, action.afterTime, action.afterType, MoneyUtil.paiseToEditableRupees(action.afterAmountPaise), action.afterDescription, action.afterWorkDetails, action.afterPaymentMethod, action.afterReferenceNumber, action.afterNotes),
            action.afterAmountPaise
        )
        res.onSuccess { outcome ->
            val msg = if (outcome.pendingOffline) "${outcome.message} (not yet server-confirmed)" else "${outcome.message} Updated balance: ${MoneyUtil.formatINR(action.projectedBalancePaise)}."
            ledgerVm.notify(if (outcome.pendingOffline) ToastType.INFO else ToastType.SUCCESS, msg)
            if (!outcome.pendingOffline) DriveAutoBackupWorker.enqueueDebouncedUpdate(appContext)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { err ->
            val msg = friendlyFirestoreMessage(err, "Edit failed.")
            ledgerVm.notify(ToastType.ERROR, msg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
        }
    }

    private suspend fun executeReverseTransaction(messageId: String, action: AiPendingAction.ReverseTransaction) {
        val tx = ledgerVm.currentTransactions.firstOrNull { it.id == action.txId }
        val worker = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId }
        if (tx == null || worker == null) { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Entry not found."); return }
        val res = ledgerVm.reverseTransactionDirect(tx, worker, action.reason)
        res.onSuccess { outcome ->
            val msg = if (outcome.pendingOffline) "${outcome.message} (not yet server-confirmed)" else "${outcome.message} Updated balance: ${MoneyUtil.formatINR(action.projectedBalancePaise)}."
            ledgerVm.notify(if (outcome.pendingOffline) ToastType.INFO else ToastType.SUCCESS, msg)
            if (!outcome.pendingOffline) DriveAutoBackupWorker.enqueueDebouncedUpdate(appContext)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { err ->
            val msg = friendlyFirestoreMessage(err, "Reversal failed.")
            ledgerVm.notify(ToastType.ERROR, msg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
        }
    }

    private fun executeGenerateStatements(context: Context, messageId: String, action: AiPendingAction.GenerateStatements, lang: AppLanguage) {
        try {
            var generated = 0
            var lastFile: java.io.File? = null
            for (t in action.targets) {
                val w = ledgerVm.currentWorkers.firstOrNull { it.id == t.workerId } ?: continue
                lastFile = ExportService.generateWorkerStatementPdf(context, ledgerVm.currentProfile, w, ledgerVm.currentTransactions, t.startDate, t.endDate, lang)
                generated++
            }
            if (lastFile != null) {
                ExportService.shareFile(context, lastFile, "application/pdf", "Share Statement PDF")
                val sum = "Generated $generated PDF statement(s) and opened share sheet."
                ledgerVm.notify(ToastType.SUCCESS, sum)
                markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = sum)
            } else {
                markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "No matching workers found.")
            }
        } catch (e: Exception) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = e.localizedMessage ?: "Failed to generate PDF.")
        }
    }

    private fun executeGenerateBusinessReportPdf(context: Context, messageId: String, action: AiPendingAction.GenerateBusinessReportPdf) {
        try {
            val workersFiltered = ledgerVm.currentWorkers.filter { action.villageFilter.isBlank() || it.village.equals(action.villageFilter, true) }
            val workerIds = workersFiltered.map { it.id }.toSet()
            val txFiltered = ledgerVm.currentTransactions.filter { !it.isReversed && it.workerId in workerIds && it.date in action.startDate..action.endDate }
            val periodLabel = "${MoneyUtil.formatDateDDMMYYYY(action.startDate)} – ${MoneyUtil.formatDateDDMMYYYY(action.endDate)}" + if (action.villageFilter.isNotBlank()) " (${action.villageFilter})" else ""
            val file = ExportService.generateSummaryReportPdf(context, ledgerVm.currentProfile, action.title, periodLabel, workersFiltered, txFiltered)
            ExportService.shareFile(context, file, "application/pdf", "Share ${action.title}")
            val sum = "Generated ${action.title} PDF and opened share sheet."
            ledgerVm.notify(ToastType.SUCCESS, sum)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = sum)
        } catch (e: Exception) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = e.localizedMessage ?: "Failed to generate report.")
        }
    }

    private fun executeShareStatement(context: Context, messageId: String, action: AiPendingAction.ShareStatement) {
        if (action.generateAllWorkersReport) {
            try {
                val txFiltered = ledgerVm.currentTransactions.filter { !it.isReversed && it.date in action.startDate..action.endDate }
                val periodLabel = "${MoneyUtil.formatDateDDMMYYYY(action.startDate)} – ${MoneyUtil.formatDateDDMMYYYY(action.endDate)}"
                val file = ExportService.generateSummaryReportPdf(context, ledgerVm.currentProfile, action.reportTitle, periodLabel, ledgerVm.currentWorkers, txFiltered)
                ExportService.shareFile(context, file, "application/pdf", "Share ${action.reportTitle}")
                val sum = "Generated ${action.reportTitle} PDF and opened share sheet."
                ledgerVm.notify(ToastType.SUCCESS, sum)
                markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = sum)
            } catch (e: Exception) {
                markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = e.localizedMessage ?: "Failed to share report.")
            }
            return
        }
        val w = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId } ?: run { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Worker not found."); return }
        val msg = action.previewMessage.ifBlank { ExportService.buildStatementShareText(ledgerVm.currentProfile, w, ledgerVm.currentTransactions, action.startDate, action.endDate) }
        val target = action.whatsappNumber.ifBlank { w.mobile }
        val opened = ExportService.openWhatsApp(context, target, msg)
        val sum = if (opened) "Opened WhatsApp for ${w.fullName} — tap Send to deliver." else "Invalid WhatsApp number ($target) or WhatsApp unavailable."
        ledgerVm.notify(if (opened) ToastType.INFO else ToastType.ERROR, sum)
        markStatus(messageId, action.actionId, if (opened) AiActionStatus.SAVED else AiActionStatus.FAILED, summary = if (opened) sum else null, error = if (opened) null else sum)
    }

    private suspend fun executeCreateWorker(messageId: String, action: AiPendingAction.CreateWorker, lang: AppLanguage) {
        val draft = WorkerDraft(
            fullName = action.fullName, mobile = action.mobile, village = action.village,
            fatherOrHusbandName = action.fatherOrHusbandName, address = action.address, district = action.district,
            state = action.state, pinCode = action.pinCode, workType = action.workType, notes = action.notes,
            openingBalance = MoneyUtil.paiseToEditableRupees(kotlin.math.abs(action.openingBalancePaise)),
            openingDirection = action.openingDirection
        )
        ledgerVm.addWorkerDirect(draft, action.openingBalancePaise).onSuccess { w ->
            val msg = "Created worker ${w.fullName} (${w.workerCode}, ${w.village})."
            ledgerVm.notify(ToastType.SUCCESS, msg)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
            val wf = _activeWorkflow.value
            val activeDep = wf?.missingDependencies?.getOrNull(wf.activeDependencyIndex)
            if (wf != null && activeDep?.kind == com.example.data.model.WorkflowDependencyKind.WORKER) {
                resumeWorkflowAfterCreation(wf, w.id, "${w.fullName} (${w.workerCode})", lang)
            }
        }.onFailure { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = friendlyFirestoreMessage(it, "Failed.")) }
    }

    private suspend fun executeUpdateWorker(messageId: String, action: AiPendingAction.UpdateWorker) {
        val existing = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId } ?: run { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Worker not found."); return }
        ledgerVm.updateWorkerDirect(existing, action.draft, action.newOpeningBalancePaise).onSuccess {
            val msg = "Updated ${action.workerName}: ${action.fieldChangesSummary.joinToString("; ")}."
            ledgerVm.notify(ToastType.SUCCESS, msg)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = friendlyFirestoreMessage(it, "Failed.")) }
    }

    private suspend fun executeToggleWorkerStatus(messageId: String, action: AiPendingAction.ToggleWorkerStatus) {
        val existing = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId } ?: run { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Worker not found."); return }
        ledgerVm.toggleWorkerStatusDirect(existing, action.targetStatus).onSuccess {
            val msg = "${action.workerName} marked ${action.targetStatus}."
            ledgerVm.notify(ToastType.SUCCESS, msg)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = friendlyFirestoreMessage(it, "Failed.")) }
    }

    private suspend fun executeDeleteWorker(messageId: String, action: AiPendingAction.DeleteWorker) {
        val existing = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId } ?: run { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Worker not found."); return }
        if (action.fallbackToDeactivate) {
            ledgerVm.toggleWorkerStatusDirect(existing, "inactive").onSuccess {
                markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = "Deactivated ${action.workerName} to preserve history.")
            }.onFailure { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = friendlyFirestoreMessage(it, "Failed.")) }
        } else {
            ledgerVm.deleteWorkerIfEmptyDirect(existing).onSuccess {
                markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = "Deleted ${action.workerName}.")
            }.onFailure { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = friendlyFirestoreMessage(it, "Failed.")) }
        }
    }

    private suspend fun executeCreateBackup(context: Context, messageId: String, action: AiPendingAction.CreateBackup) {
        val profile = ledgerVm.currentProfile
        val workers = ledgerVm.currentWorkers
        val txs = ledgerVm.currentTransactions
        val logs = ledgerVm.auditLogs.value
        val savedPass = KeystoreSecretStore.loadBackupPassphrase(appContext)
        if (action.encrypt && savedPass.isNullOrBlank()) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "No backup passphrase saved in Keystore yet.")
            return
        }
        val apmcSnap = apmcVm?.currentBackupSnapshot() ?: com.example.data.export.ApmcBackupSnapshot()
        val (plainJson, plainChecksum) = withContext(Dispatchers.Default) { ExportService.buildBackupJsonV3(profile.ownerId, profile, workers, txs, logs, apmcSnap) }
        val finalJson = withContext(Dispatchers.Default) {
            if (action.encrypt) ExportService.encryptAesGcmV3(plainJson, profile.ownerId, workers.size, txs.size, logs.size, apmcSnap.collectionCounts(), savedPass!!) else plainJson
        }
        val targetFileName = profile.lastBackupFileName.takeIf { it.isNotBlank() && it.endsWith(".json") } ?: CANONICAL_BACKUP_FILE_NAME
        ExportService.saveSafetySnapshot(appContext, finalJson)
        var driveFileId = ""
        var driveFolderId = ""
        var statusNote = "Saved local v3 snapshot ($targetFileName, APMC ${apmcSnap.totalRecords} records)."
        if (action.uploadToDrive) {
            when (val authState = GoogleDriveBackupService.checkOrRequestAuthorization(context)) {
                is DriveAuthState.Authorized -> {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            GoogleDriveBackupService.upsertSingleBackupFile(
                                authState.accessToken,
                                KeystoreSecretStore.loadDriveBackupFileId(appContext).ifBlank { profile.driveBackupFileId },
                                KeystoreSecretStore.loadDriveFolderId(appContext).ifBlank { profile.driveFolderId },
                                targetFileName,
                                finalJson
                            )
                        }
                    }.onSuccess { res ->
                        driveFileId = res.fileId; driveFolderId = res.folderId
                        KeystoreSecretStore.saveDriveBackupFileId(appContext, res.fileId)
                        if (res.folderId.isNotBlank()) KeystoreSecretStore.saveDriveFolderId(appContext, res.folderId)
                        statusNote = if (res.updatedExisting) "Updated existing Drive backup (${res.fileName})." else "Created canonical Drive backup (${res.fileName})."
                    }.onFailure { statusNote = "Saved locally; Drive update failed: ${it.localizedMessage}" }
                }
                is DriveAuthState.NeedsConsent -> statusNote = "Saved locally; Drive OAuth permission required."
                is DriveAuthState.Error -> statusNote = "Saved locally; Drive unavailable: ${authState.message}"
            }
        }
        ledgerVm.recordBackup(targetFileName, action.encrypt, plainChecksum, "success", driveFileId = driveFileId, driveFolderId = driveFolderId)
        ledgerVm.notify(ToastType.SUCCESS, statusNote)
        markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = statusNote)
    }

    private suspend fun executeRestoreBackup(messageId: String, action: AiPendingAction.RestoreBackup) {
        val pass = KeystoreSecretStore.loadBackupPassphrase(appContext)
        ledgerVm.restoreFromJsonAsync(action.backupJson, pass).onSuccess {
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = it)
        }.onFailure { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = friendlyFirestoreMessage(it, "Restore failed.")) }
    }

    private suspend fun executeUpdateSettings(messageId: String, action: AiPendingAction.UpdateSettings) {
        val summary = "Updated settings: ${action.changesSummary.joinToString(", ")}"
        ledgerVm.updateProfileDirect(action.profileUpdates, summary).onSuccess {
            action.newLanguageCode?.let { onChangeLang(AppLanguage.fromCode(it)) }
            action.newThemeValue?.let { onChangeTheme(AppTheme.fromValue(it)) }
            action.newBackupFrequency?.let { DriveAutoBackupWorker.schedule(appContext, BackupFrequency.fromValue(it)) }
            ledgerVm.notify(ToastType.SUCCESS, summary)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = summary)
        }.onFailure { markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = friendlyFirestoreMessage(it, "Failed.")) }
    }
}
