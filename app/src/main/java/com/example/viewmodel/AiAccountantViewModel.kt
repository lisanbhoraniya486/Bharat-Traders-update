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
import com.example.data.model.AiActionStatus
import com.example.data.model.AiMessage
import com.example.data.model.AiPendingAction
import com.example.data.model.AppLanguage
import com.example.data.model.AppTheme
import com.example.data.model.BackupFrequency
import com.example.data.model.ToastType
import com.example.data.model.TxDraft
import com.example.data.model.WorkerDraft
import com.example.data.repository.AiAccountantRepository
import com.example.data.util.MoneyUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "AiAccountantVM"

class AiAccountantViewModel(
    private val aiRepo: AiAccountantRepository,
    private val ledgerVm: LedgerViewModel,
    private val appContext: Context,
    private val onChangeLang: (AppLanguage) -> Unit = {},
    private val onChangeTheme: (AppTheme) -> Unit = {}
) : ViewModel() {

    private val _messages = MutableStateFlow<List<AiMessage>>(emptyList())
    val messages: StateFlow<List<AiMessage>> = _messages.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _busyActionId = MutableStateFlow<String?>(null)
    val busyActionId: StateFlow<String?> = _busyActionId.asStateFlow()

    fun clearChat() {
        _messages.value = emptyList()
    }

    fun sendMessage(rawText: String, lang: AppLanguage) {
        val text = rawText.trim()
        if (text.isEmpty() || _isThinking.value) return

        val userMsg = AiMessage(
            id = MoneyUtil.generateSafeId("msg_u"),
            isUser = true,
            content = text,
            timestamp = MoneyUtil.nowTimeHHMM()
        )
        _messages.value = _messages.value + userMsg
        _isThinking.value = true

        val history = _messages.value.takeLast(8).map { (if (it.isUser) "User" else "Assistant") to it.content }

        viewModelScope.launch {
            try {
                val turn = aiRepo.askAccountant(
                    userMessage = text,
                    lang = lang,
                    profile = ledgerVm.currentProfile,
                    workers = ledgerVm.currentWorkers,
                    transactions = ledgerVm.currentTransactions,
                    backupHistory = ledgerVm.backupHistory.value,
                    latestSafetySnapshot = ExportService.latestSafetySnapshot(appContext),
                    recentHistory = history
                )
                _messages.value = _messages.value + AiMessage(
                    id = MoneyUtil.generateSafeId("msg_a"),
                    isUser = false,
                    content = turn.reply,
                    dataPeriod = turn.dataPeriod,
                    timestamp = MoneyUtil.nowTimeHHMM(),
                    toolTrace = turn.toolTrace,
                    workerChoices = turn.workerChoices,
                    choicePrompt = turn.choicePrompt,
                    pendingActions = turn.pendingActions
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI accountant timed out", e)
                appendError("Bharat AI timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI accountant failed", e)
                appendError(e.localizedMessage ?: "Bharat AI request failed. Please verify your connection.")
            } finally {
                _isThinking.value = false
            }
        }
    }

    private fun appendError(msg: String) {
        _messages.value = _messages.value + AiMessage(
            id = MoneyUtil.generateSafeId("msg_e"),
            isUser = false,
            content = msg,
            timestamp = MoneyUtil.nowTimeHHMM(),
            isError = true
        )
    }

    private fun updateAction(messageId: String, actionId: String, transform: (AiPendingAction) -> AiPendingAction) {
        _messages.value = _messages.value.map { msg ->
            if (msg.id != messageId) msg
            else msg.copy(
                pendingActions = msg.pendingActions.map { act ->
                    if (act.actionId == actionId) transform(act) else act
                }
            )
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
        _busyActionId.value = action.actionId

        viewModelScope.launch {
            try {
                // Guard against stale confirmation cards before executing any mutation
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
                    is AiPendingAction.CreateWorker -> executeCreateWorker(messageId, action)
                    is AiPendingAction.UpdateWorker -> executeUpdateWorker(messageId, action)
                    is AiPendingAction.ToggleWorkerStatus -> executeToggleWorkerStatus(messageId, action)
                    is AiPendingAction.DeleteWorker -> executeDeleteWorker(messageId, action)
                    is AiPendingAction.GenerateBusinessReportPdf -> executeGenerateBusinessReportPdf(context, messageId, action)
                    is AiPendingAction.CreateBackup -> executeCreateBackup(context, messageId, action)
                    is AiPendingAction.RestoreBackup -> executeRestoreBackup(messageId, action)
                    is AiPendingAction.UpdateSettings -> executeUpdateSettings(messageId, action)
                }
            } finally {
                _busyActionId.value = null
            }
        }
    }

    private suspend fun executeAddTransactions(messageId: String, action: AiPendingAction.AddTransactions) {
        val savedCodes = mutableListOf<String>()
        var anyPendingOffline = false
        var errMsg: String? = null
        for (item in action.items) {
            val worker = ledgerVm.currentWorkers.firstOrNull { it.id == item.workerId }
            if (worker == null) {
                errMsg = "Worker ${item.workerName} not found."
                break
            }
            val res = ledgerVm.addTransactionDirect(
                worker = worker,
                draft = TxDraft(
                    workerId = item.workerId,
                    date = item.date,
                    time = item.time,
                    type = item.type,
                    amount = MoneyUtil.paiseToEditableRupees(item.amountPaise),
                    description = item.description,
                    workDetails = item.workDetails,
                    paymentMethod = item.paymentMethod,
                    referenceNumber = item.referenceNumber,
                    notes = item.notes,
                    clientRequestId = item.clientRequestId
                ),
                amountPaise = item.amountPaise
            )
            res.onSuccess { outcome ->
                savedCodes.add(outcome.txCode)
                if (outcome.pendingOffline) anyPendingOffline = true
            }.onFailure { errMsg = it.localizedMessage ?: "Save failed." }
            if (errMsg != null) break
        }
        if (errMsg == null) {
            val lastBal = action.items.lastOrNull()?.let { " Projected balance: ${MoneyUtil.formatINR(it.projectedBalancePaise)}." }.orEmpty()
            val sum = if (anyPendingOffline) {
                "Queued offline (${savedCodes.joinToString(", ")}) — Pending Sync, not yet server-confirmed."
            } else {
                "Saved ${savedCodes.joinToString(", ")}.$lastBal"
            }
            ledgerVm.notify(if (anyPendingOffline) ToastType.INFO else ToastType.SUCCESS, sum)
            if (!anyPendingOffline) {
                DriveAutoBackupWorker.enqueueDebouncedUpdate(appContext)
            }
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = sum, savedTxCodes = savedCodes)
        } else {
            ledgerVm.notify(ToastType.ERROR, errMsg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = errMsg)
        }
    }

    private suspend fun executeEditTransaction(messageId: String, action: AiPendingAction.EditTransaction) {
        val tx = ledgerVm.currentTransactions.firstOrNull { it.id == action.txId }
        val worker = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId }
        if (tx == null || worker == null) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Transaction or worker no longer exists.")
            return
        }
        val res = ledgerVm.editTransactionDirect(
            existing = tx,
            worker = worker,
            draft = TxDraft(
                workerId = worker.id,
                date = action.afterDate,
                time = action.afterTime,
                type = action.afterType,
                amount = MoneyUtil.paiseToEditableRupees(action.afterAmountPaise),
                description = action.afterDescription,
                workDetails = action.afterWorkDetails,
                paymentMethod = action.afterPaymentMethod,
                referenceNumber = action.afterReferenceNumber,
                notes = action.afterNotes
            ),
            amountPaise = action.afterAmountPaise
        )
        res.onSuccess { outcome ->
            val msg = if (outcome.pendingOffline) {
                "${outcome.message} (not yet server-confirmed)"
            } else {
                "${outcome.message} Updated balance: ${MoneyUtil.formatINR(action.projectedBalancePaise)}."
            }
            ledgerVm.notify(if (outcome.pendingOffline) ToastType.INFO else ToastType.SUCCESS, msg)
            if (!outcome.pendingOffline) {
                DriveAutoBackupWorker.enqueueDebouncedUpdate(appContext)
            }
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Edit failed."
            ledgerVm.notify(ToastType.ERROR, msg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
        }
    }

    private suspend fun executeReverseTransaction(messageId: String, action: AiPendingAction.ReverseTransaction) {
        val tx = ledgerVm.currentTransactions.firstOrNull { it.id == action.txId }
        val worker = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId }
        if (tx == null || worker == null) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Entry not found.")
            return
        }
        val res = ledgerVm.reverseTransactionDirect(tx, worker, action.reason)
        res.onSuccess { outcome ->
            val msg = if (outcome.pendingOffline) {
                "${outcome.message} (not yet server-confirmed)"
            } else {
                "${outcome.message} Updated balance: ${MoneyUtil.formatINR(action.projectedBalancePaise)}."
            }
            ledgerVm.notify(if (outcome.pendingOffline) ToastType.INFO else ToastType.SUCCESS, msg)
            if (!outcome.pendingOffline) {
                DriveAutoBackupWorker.enqueueDebouncedUpdate(appContext)
            }
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Reversal failed."
            ledgerVm.notify(ToastType.ERROR, msg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
        }
    }

    private fun executeGenerateStatements(
        context: Context,
        messageId: String,
        action: AiPendingAction.GenerateStatements,
        lang: AppLanguage
    ) {
        try {
            var generated = 0
            var lastFile: java.io.File? = null
            for (t in action.targets) {
                val w = ledgerVm.currentWorkers.firstOrNull { it.id == t.workerId } ?: continue
                lastFile = ExportService.generateWorkerStatementPdf(
                    context = context,
                    profile = ledgerVm.currentProfile,
                    worker = w,
                    allTransactions = ledgerVm.currentTransactions,
                    startDate = t.startDate,
                    endDate = t.endDate,
                    lang = lang
                )
                generated++
            }
            if (lastFile != null) {
                ExportService.shareFile(context, lastFile, "application/pdf", "Share Statement PDF")
                val sum = "Generated $generated PDF statement(s) and opened share sheet."
                ledgerVm.notify(ToastType.SUCCESS, sum)
                markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = sum)
            } else {
                val err = "No matching workers found to generate PDF."
                ledgerVm.notify(ToastType.ERROR, err)
                markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = err)
            }
        } catch (e: Exception) {
            val err = e.localizedMessage ?: "Failed to generate PDF."
            ledgerVm.notify(ToastType.ERROR, err)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = err)
        }
    }

    private fun executeGenerateBusinessReportPdf(
        context: Context,
        messageId: String,
        action: AiPendingAction.GenerateBusinessReportPdf
    ) {
        try {
            val workersFiltered = ledgerVm.currentWorkers.filter {
                action.villageFilter.isBlank() || it.village.equals(action.villageFilter, ignoreCase = true)
            }
            val workerIds = workersFiltered.map { it.id }.toSet()
            val txFiltered = ledgerVm.currentTransactions.filter {
                !it.isReversed && it.workerId in workerIds && it.date in action.startDate..action.endDate
            }
            val periodLabel = "${MoneyUtil.formatDateDDMMYYYY(action.startDate)} – ${MoneyUtil.formatDateDDMMYYYY(action.endDate)}" +
                if (action.villageFilter.isNotBlank()) " (${action.villageFilter})" else ""
            val file = ExportService.generateSummaryReportPdf(
                context = context,
                profile = ledgerVm.currentProfile,
                title = action.title,
                periodLabel = periodLabel,
                workers = workersFiltered,
                transactions = txFiltered
            )
            ExportService.shareFile(context, file, "application/pdf", "Share ${action.title}")
            val sum = "Generated ${action.title} PDF (${workersFiltered.size} workers) and opened share sheet."
            ledgerVm.notify(ToastType.SUCCESS, sum)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = sum)
        } catch (e: Exception) {
            val err = e.localizedMessage ?: "Failed to generate report PDF."
            ledgerVm.notify(ToastType.ERROR, err)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = err)
        }
    }

    private fun executeShareStatement(context: Context, messageId: String, action: AiPendingAction.ShareStatement) {
        if (action.generateAllWorkersReport) {
            try {
                val txFiltered = ledgerVm.currentTransactions.filter {
                    !it.isReversed && it.date in action.startDate..action.endDate
                }
                val periodLabel = "${MoneyUtil.formatDateDDMMYYYY(action.startDate)} – ${MoneyUtil.formatDateDDMMYYYY(action.endDate)}"
                val file = ExportService.generateSummaryReportPdf(
                    context = context,
                    profile = ledgerVm.currentProfile,
                    title = action.reportTitle,
                    periodLabel = periodLabel,
                    workers = ledgerVm.currentWorkers,
                    transactions = txFiltered
                )
                ExportService.shareFile(context, file, "application/pdf", "Share ${action.reportTitle}")
                val sum = "Generated ${action.reportTitle} PDF and opened Android share sheet."
                ledgerVm.notify(ToastType.SUCCESS, sum)
                markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = sum)
            } catch (e: Exception) {
                val err = e.localizedMessage ?: "Failed to share report."
                ledgerVm.notify(ToastType.ERROR, err)
                markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = err)
            }
            return
        }

        val w = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId }
        if (w == null) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Worker not found.")
            return
        }
        val msg = action.previewMessage.ifBlank {
            ExportService.buildStatementShareText(
                profile = ledgerVm.currentProfile,
                worker = w,
                allTransactions = ledgerVm.currentTransactions,
                startDate = action.startDate,
                endDate = action.endDate
            )
        }
        val target = action.whatsappNumber.ifBlank { w.mobile }
        val opened = ExportService.openWhatsApp(context, target, msg)
        val sum = if (opened) {
            "Opened WhatsApp for ${w.fullName} — tap Send in WhatsApp to deliver."
        } else {
            "Invalid WhatsApp number ($target) or WhatsApp is unavailable."
        }
        ledgerVm.notify(if (opened) ToastType.INFO else ToastType.ERROR, sum)
        markStatus(
            messageId,
            action.actionId,
            status = if (opened) AiActionStatus.SAVED else AiActionStatus.FAILED,
            summary = if (opened) sum else null,
            error = if (opened) null else sum
        )
    }

    private suspend fun executeCreateWorker(messageId: String, action: AiPendingAction.CreateWorker) {
        val draft = WorkerDraft(
            fullName = action.fullName,
            mobile = action.mobile,
            village = action.village,
            fatherOrHusbandName = action.fatherOrHusbandName,
            address = action.address,
            district = action.district,
            state = action.state,
            pinCode = action.pinCode,
            workType = action.workType,
            notes = action.notes,
            openingBalance = MoneyUtil.paiseToEditableRupees(kotlin.math.abs(action.openingBalancePaise)),
            openingDirection = action.openingDirection
        )
        val res = ledgerVm.addWorkerDirect(draft, action.openingBalancePaise)
        res.onSuccess { w ->
            val msg = "Created worker ${w.fullName} (${w.workerCode}, ${w.village}). Opening: ${MoneyUtil.formatINR(w.openingBalancePaise)}."
            ledgerVm.notify(ToastType.SUCCESS, msg)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Failed to create worker."
            ledgerVm.notify(ToastType.ERROR, msg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
        }
    }

    private suspend fun executeUpdateWorker(messageId: String, action: AiPendingAction.UpdateWorker) {
        val existing = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId }
        if (existing == null) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Worker no longer exists.")
            return
        }
        val res = ledgerVm.updateWorkerDirect(existing, action.draft, action.newOpeningBalancePaise)
        res.onSuccess {
            val msg = "Updated ${action.workerName} (${action.workerCode}): ${action.fieldChangesSummary.joinToString("; ")}."
            ledgerVm.notify(ToastType.SUCCESS, msg)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Failed to update worker."
            ledgerVm.notify(ToastType.ERROR, msg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
        }
    }

    private suspend fun executeToggleWorkerStatus(messageId: String, action: AiPendingAction.ToggleWorkerStatus) {
        val existing = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId }
        if (existing == null) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Worker no longer exists.")
            return
        }
        val res = ledgerVm.toggleWorkerStatusDirect(existing, action.targetStatus)
        res.onSuccess {
            val msg = "${action.workerName} (${action.workerCode}) marked ${action.targetStatus}."
            ledgerVm.notify(ToastType.SUCCESS, msg)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Failed to update status."
            ledgerVm.notify(ToastType.ERROR, msg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
        }
    }

    private suspend fun executeDeleteWorker(messageId: String, action: AiPendingAction.DeleteWorker) {
        val existing = ledgerVm.currentWorkers.firstOrNull { it.id == action.workerId }
        if (existing == null) {
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = "Worker no longer exists.")
            return
        }
        if (action.fallbackToDeactivate) {
            val res = ledgerVm.toggleWorkerStatusDirect(existing, "inactive")
            res.onSuccess {
                val msg = "Deactivated ${action.workerName} (${action.workerCode}) to preserve ${action.transactionCount} transaction(s)."
                ledgerVm.notify(ToastType.SUCCESS, msg)
                markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Failed to deactivate worker."
                ledgerVm.notify(ToastType.ERROR, msg)
                markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
            }
        } else {
            val res = ledgerVm.deleteWorkerIfEmptyDirect(existing)
            res.onSuccess {
                val msg = "Deleted ${action.workerName} (${action.workerCode}, 0 transactions)."
                ledgerVm.notify(ToastType.SUCCESS, msg)
                markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Cannot delete worker."
                ledgerVm.notify(ToastType.ERROR, msg)
                markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
            }
        }
    }

    private suspend fun executeCreateBackup(
        context: Context,
        messageId: String,
        action: AiPendingAction.CreateBackup
    ) {
        val profile = ledgerVm.currentProfile
        val workers = ledgerVm.currentWorkers
        val txs = ledgerVm.currentTransactions
        val logs = ledgerVm.auditLogs.value

        val savedPass = KeystoreSecretStore.loadBackupPassphrase(appContext)
        if (action.encrypt && savedPass.isNullOrBlank()) {
            val err = "No backup passphrase saved in Keystore yet. Open Drive Backup to set a passphrase first."
            ledgerVm.notify(ToastType.ERROR, err)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = err)
            return
        }

        val (plainJson, plainChecksum) = withContext(Dispatchers.Default) {
            ExportService.buildBackupJsonV2(profile.ownerId, profile, workers, txs, logs)
        }
        val finalJson = withContext(Dispatchers.Default) {
            if (action.encrypt) {
                ExportService.encryptAesGcmV2(
                    plainText = plainJson,
                    ownerId = profile.ownerId,
                    workerCount = workers.size,
                    txCount = txs.size,
                    auditCount = logs.size,
                    passphrase = savedPass!!
                )
            } else {
                plainJson
            }
        }
        val targetFileName = profile.lastBackupFileName
            .takeIf { it.isNotBlank() && it.endsWith(".json") }
            ?: CANONICAL_BACKUP_FILE_NAME
        ExportService.saveSafetySnapshot(appContext, finalJson)

        var driveFileId = ""
        var driveFolderId = ""
        var statusNote = "Saved local v2 snapshot ($targetFileName; ${workers.size} workers, ${txs.size} transactions)."

        if (action.uploadToDrive) {
            val preferredFileId = KeystoreSecretStore.loadDriveBackupFileId(appContext)
                .ifBlank { profile.driveBackupFileId }
            val preferredFolderId = KeystoreSecretStore.loadDriveFolderId(appContext)
                .ifBlank { profile.driveFolderId }
            when (val authState = GoogleDriveBackupService.checkOrRequestAuthorization(context)) {
                is DriveAuthState.Authorized -> {
                    val uploaded = withContext(Dispatchers.IO) {
                        runCatching {
                            GoogleDriveBackupService.upsertSingleBackupFile(
                                accessToken = authState.accessToken,
                                preferredFileId = preferredFileId,
                                preferredFolderId = preferredFolderId,
                                fileName = targetFileName,
                                jsonContent = finalJson
                            )
                        }
                    }
                    uploaded.onSuccess { res ->
                        driveFileId = res.fileId
                        driveFolderId = res.folderId
                        KeystoreSecretStore.saveDriveBackupFileId(appContext, res.fileId)
                        if (res.folderId.isNotBlank()) {
                            KeystoreSecretStore.saveDriveFolderId(appContext, res.folderId)
                        }
                        statusNote = if (res.updatedExisting) {
                            "Updated existing Google Drive backup file (${res.fileName})."
                        } else {
                            "Created canonical Google Drive backup file (${res.fileName}). Future backups will update this same file."
                        }
                    }.onFailure { err ->
                        statusNote = "Saved locally, but Drive update failed: ${err.localizedMessage ?: "error"}."
                    }
                }
                is DriveAuthState.NeedsConsent -> {
                    statusNote = "Saved local snapshot. Google Drive OAuth permission is required — open Drive Backup to connect and update."
                }
                is DriveAuthState.Error -> {
                    statusNote = "Saved local snapshot. Drive unavailable: ${authState.message}"
                }
            }
        }

        ledgerVm.recordBackup(
            fileName = targetFileName,
            encrypted = action.encrypt,
            checksum = plainChecksum,
            status = "success",
            driveFileId = driveFileId,
            driveFolderId = driveFolderId
        )
        ledgerVm.notify(ToastType.SUCCESS, statusNote)
        markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = statusNote)
    }

    private suspend fun executeRestoreBackup(messageId: String, action: AiPendingAction.RestoreBackup) {
        val pass = KeystoreSecretStore.loadBackupPassphrase(appContext)
        val res = ledgerVm.restoreFromJsonAsync(action.backupJson, pass)
        res.onSuccess { msg ->
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = msg)
        }.onFailure { err ->
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = err.localizedMessage ?: "Restore failed.")
        }
    }

    private suspend fun executeUpdateSettings(messageId: String, action: AiPendingAction.UpdateSettings) {
        val summary = "Updated settings: ${action.changesSummary.joinToString(", ")}"
        val res = ledgerVm.updateProfileDirect(action.profileUpdates, summary)
        res.onSuccess {
            action.newLanguageCode?.let { onChangeLang(AppLanguage.fromCode(it)) }
            action.newThemeValue?.let { onChangeTheme(AppTheme.fromValue(it)) }
            action.newBackupFrequency?.let {
                DriveAutoBackupWorker.schedule(appContext, BackupFrequency.fromValue(it))
            }
            ledgerVm.notify(ToastType.SUCCESS, summary)
            markStatus(messageId, action.actionId, AiActionStatus.SAVED, summary = summary)
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Failed to update settings."
            ledgerVm.notify(ToastType.ERROR, msg)
            markStatus(messageId, action.actionId, AiActionStatus.FAILED, error = msg)
        }
    }
}
