package com.example.viewmodel

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.drive.DriveAutoBackupWorker
import com.example.data.drive.KeystoreSecretStore
import com.example.data.export.ExportService
import com.example.data.firebase.BackendWriteResult
import com.example.data.firebase.TrustedLedgerBackend
import com.example.data.firebase.friendlyFirestoreMessage
import com.example.data.model.AppLanguage
import com.example.data.model.AppTheme
import com.example.data.model.AuditLog
import com.example.data.model.BackupRecord
import com.example.data.model.BusinessProfile
import com.example.data.model.DataUiState
import com.example.data.model.IntegrityReport
import com.example.data.model.LedgerTransaction
import com.example.data.model.ToastItem
import com.example.data.model.ToastType
import com.example.data.model.TxDraft
import com.example.data.model.Worker
import com.example.data.model.WorkerDraft
import com.example.data.offline.OfflineQueueDatabase
import com.example.data.offline.OfflineSyncRepository
import com.example.data.offline.OfflineSyncWorker
import com.example.data.offline.QueuedOperationEntity
import com.example.data.repository.LedgerRepository
import com.example.R
import com.example.data.util.MoneyUtil
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TxWriteOutcome(
    val txCode: String,
    val pendingOffline: Boolean,
    val message: String
)

class LedgerViewModel(
    private val uid: String,
    private val userEmail: String,
    private val userDisplayName: String,
    private val repository: LedgerRepository,
    appContext: Context,
    private val initialLang: AppLanguage,
    private val initialTheme: AppTheme,
    private val trustedBackend: TrustedLedgerBackend = TrustedLedgerBackend(),
    private val offlineSync: OfflineSyncRepository = OfflineSyncRepository(
        dao = OfflineQueueDatabase.getInstance(appContext).queueDao(),
        backend = trustedBackend,
        ledgerRepo = repository
    )
) : ViewModel() {

    private val appCtx = appContext.applicationContext

    val isOnline: StateFlow<Boolean> = callbackFlow {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun checkNow(): Boolean {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        trySend(checkNow())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(true) }
            override fun onLost(network: Network) { trySend(checkNow()) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }
        }
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        cm.registerNetworkCallback(req, callback)
        awaitClose {
            try { cm.unregisterNetworkCallback(callback) } catch (_: Exception) {}
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    private val refreshTrigger = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val profileState: StateFlow<DataUiState<BusinessProfile?>> =
        refreshTrigger.flatMapLatest {
            repository.observeProfile(uid)
                .map<BusinessProfile?, DataUiState<BusinessProfile?>> { DataUiState.Success(it) }
                .catch { error -> unwrapFirestoreError(error, "profile/main", "Unable to load business profile.") }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataUiState.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val workersState: StateFlow<DataUiState<List<Worker>>> =
        refreshTrigger.flatMapLatest {
            repository.observeWorkers(uid)
                .map<List<Worker>, DataUiState<List<Worker>>> { DataUiState.Success(it) }
                .catch { error -> unwrapFirestoreError(error, "workers", "Failed to sync workers.") }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataUiState.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val transactionsState: StateFlow<DataUiState<List<LedgerTransaction>>> =
        refreshTrigger.flatMapLatest {
            repository.observeTransactions(uid)
                .map<List<LedgerTransaction>, DataUiState<List<LedgerTransaction>>> { DataUiState.Success(it) }
                .catch { error -> unwrapFirestoreError(error, "transactions", "Failed to sync transactions.") }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataUiState.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val auditLogs: StateFlow<List<AuditLog>> =
        refreshTrigger.flatMapLatest {
            repository.observeAuditLogs(uid)
                .catch { error ->
                    val fs = extractFsError(error)
                    if (fs == null && error is CancellationException) throw error
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val backupHistory: StateFlow<List<BackupRecord>> =
        refreshTrigger.flatMapLatest {
            repository.observeBackupHistory(uid)
                .catch { error ->
                    val fs = extractFsError(error)
                    if (fs == null && error is CancellationException) throw error
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val queuedOperations: StateFlow<List<QueuedOperationEntity>> =
        offlineSync.observeQueue(uid)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val unsyncedCount: StateFlow<Int> =
        offlineSync.observeUnsyncedCount(uid)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    private val _isFlushingQueue = MutableStateFlow(false)
    val isFlushingQueue: StateFlow<Boolean> = _isFlushingQueue.asStateFlow()

    private val _toasts = MutableStateFlow<List<ToastItem>>(emptyList())
    val toasts: StateFlow<List<ToastItem>> = _toasts.asStateFlow()

    private val _lastIntegrityReport = MutableStateFlow<IntegrityReport?>(null)
    val lastIntegrityReport: StateFlow<IntegrityReport?> = _lastIntegrityReport.asStateFlow()

    val currentWorkers: List<Worker>
        get() = (workersState.value as? DataUiState.Success)?.data ?: emptyList()

    val currentTransactions: List<LedgerTransaction>
        get() = (transactionsState.value as? DataUiState.Success)?.data ?: emptyList()

    val currentProfile: BusinessProfile
        get() = (profileState.value as? DataUiState.Success)?.data ?: BusinessProfile(
            ownerId = uid,
            ownerEmail = userEmail,
            ownerName = userDisplayName.ifBlank { "Owner" },
            businessName = "BHARAT TRADERS"
        )

    init {
        viewModelScope.launch {
            repository.ensureBusinessProfile(userEmail, userDisplayName, initialLang, initialTheme)
                .onSuccess { prof ->
                    if (prof.driveBackupFileId.isNotBlank() && KeystoreSecretStore.loadDriveBackupFileId(appCtx).isBlank()) {
                        KeystoreSecretStore.saveDriveBackupFileId(appCtx, prof.driveBackupFileId)
                    }
                    if (prof.driveFolderId.isNotBlank() && KeystoreSecretStore.loadDriveFolderId(appCtx).isBlank()) {
                        KeystoreSecretStore.saveDriveFolderId(appCtx, prof.driveFolderId)
                    }
                }
                .onFailure { notify(ToastType.ERROR, it.localizedMessage ?: "Failed to load profile.") }
        }
        // Automatically flush pending offline operations when connectivity returns.
        viewModelScope.launch {
            isOnline
                .filter { it }
                .collect {
                    if (unsyncedCount.value > 0) {
                        flushOfflineQueueNow(quietIfEmpty = true)
                    } else {
                        OfflineSyncWorker.enqueueWhenOnline(appCtx)
                    }
                }
        }
    }

    fun retrySync() {
        viewModelScope.launch {
            runCatching { Firebase.auth.currentUser?.getIdToken(true) }
            repository.ensureBusinessProfile(userEmail, userDisplayName, initialLang, initialTheme)
                .onFailure { notify(ToastType.ERROR, it.localizedMessage ?: "Failed to load profile.") }
            refreshTrigger.value += 1
        }
    }

    private fun extractFsError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private suspend fun <T> kotlinx.coroutines.flow.FlowCollector<DataUiState<T>>.unwrapFirestoreError(
        error: Throwable,
        collectionLabel: String,
        fallback: String
    ) {
        val fsError = extractFsError(error)
        if (fsError == null && error is CancellationException) throw error
        val root = fsError ?: error
        val rawMsg = root.message ?: fallback
        val message = if (fsError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            val dbId = runCatching { appCtx.getString(R.string.firestore_database_id) }.getOrDefault("unknown")
            val verified = runCatching { Firebase.auth.currentUser?.isEmailVerified }.getOrNull()
            val acct = userEmail.ifBlank { uid.take(8) }
            "PERMISSION_DENIED on '$collectionLabel' (db: ${dbId.take(24)}…, user: $acct, verified=$verified). Check Firestore rules & App Check."
        } else {
            rawMsg
        }
        emit(DataUiState.Error(message))
    }

    companion object {
        const val DEFAULT_TOAST_DURATION_MS = 4200L
        const val ERROR_TOAST_DURATION_MS = 10_000L

        fun toastDurationMs(type: ToastType): Long =
            if (type == ToastType.ERROR) ERROR_TOAST_DURATION_MS else DEFAULT_TOAST_DURATION_MS
    }

    fun notify(type: ToastType, message: String) {
        val id = MoneyUtil.generateSafeId("toast")
        _toasts.value = _toasts.value + ToastItem(id, type, message)
        viewModelScope.launch {
            kotlinx.coroutines.delay(toastDurationMs(type))
            dismissToast(id)
        }
    }

    fun dismissToast(id: String) {
        _toasts.value = _toasts.value.filterNot { it.id == id }
    }

    fun saveWorker(
        draft: WorkerDraft,
        openingBalancePaise: Long,
        existing: Worker?,
        onDone: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val res = if (existing != null) {
                repository.updateWorker(userEmail, existing, draft, openingBalancePaise)
                    .map { existing }
            } else {
                repository.addWorker(userEmail, draft, openingBalancePaise, currentProfile.nextWorkerNumber)
            }
            res.onSuccess { w ->
                val verb = if (existing != null) "Updated" else "Added"
                notify(ToastType.SUCCESS, "$verb ${w.fullName} (${w.workerCode})")
                scheduleAutoBackupOnChange()
                onDone(true)
            }.onFailure { err ->
                notify(ToastType.ERROR, friendlyFirestoreMessage(err, "Failed to save worker."))
                onDone(false)
            }
        }
    }

    fun toggleWorkerStatus(worker: Worker) {
        val next = if (worker.isActive) "inactive" else "active"
        viewModelScope.launch {
            repository.toggleWorkerStatus(userEmail, worker, next)
                .onSuccess {
                    notify(ToastType.SUCCESS, "${worker.fullName} marked $next")
                    scheduleAutoBackupOnChange()
                }
                .onFailure { notify(ToastType.ERROR, friendlyFirestoreMessage(it, "Failed to update status.")) }
        }
    }

    fun deleteWorkerIfEmpty(worker: Worker, onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteWorkerIfEmpty(userEmail, worker)
                .onSuccess {
                    notify(ToastType.SUCCESS, "Deleted ${worker.fullName}")
                    scheduleAutoBackupOnChange()
                    onDeleted()
                }
                .onFailure { notify(ToastType.ERROR, friendlyFirestoreMessage(it, "Cannot delete worker.")) }
        }
    }

    suspend fun addWorkerDirect(draft: WorkerDraft, openingBalancePaise: Long): Result<Worker> =
        repository.addWorker(userEmail, draft, openingBalancePaise, currentProfile.nextWorkerNumber)
            .onSuccess { scheduleAutoBackupOnChange() }

    suspend fun updateWorkerDirect(existing: Worker, draft: WorkerDraft, openingBalancePaise: Long): Result<Unit> =
        repository.updateWorker(userEmail, existing, draft, openingBalancePaise)
            .onSuccess { scheduleAutoBackupOnChange() }

    suspend fun toggleWorkerStatusDirect(worker: Worker, targetStatus: String): Result<Unit> =
        repository.toggleWorkerStatus(userEmail, worker, targetStatus)
            .onSuccess { scheduleAutoBackupOnChange() }

    suspend fun deleteWorkerIfEmptyDirect(worker: Worker): Result<Unit> =
        repository.deleteWorkerIfEmpty(userEmail, worker)
            .onSuccess { scheduleAutoBackupOnChange() }

    fun saveTransaction(
        draft: TxDraft,
        amountPaise: Long,
        existing: LedgerTransaction?,
        onDone: (Boolean) -> Unit
    ) {
        val worker = currentWorkers.firstOrNull { it.id == draft.workerId }
        if (worker == null) {
            notify(ToastType.ERROR, "Selected worker not found.")
            onDone(false)
            return
        }
        viewModelScope.launch {
            val res = if (existing != null) {
                editTransactionDirect(existing, worker, draft, amountPaise)
            } else {
                addTransactionDirect(worker, draft, amountPaise)
            }
            res.onSuccess { outcome ->
                notify(if (outcome.pendingOffline) ToastType.INFO else ToastType.SUCCESS, outcome.message)
                if (!outcome.pendingOffline) scheduleAutoBackupOnChange()
                onDone(true)
            }.onFailure { err ->
                notify(ToastType.ERROR, friendlyFirestoreMessage(err, "Failed to save transaction."))
                onDone(false)
            }
        }
    }

    suspend fun addTransactionDirect(
        worker: Worker,
        draft: TxDraft,
        amountPaise: Long
    ): Result<TxWriteOutcome> {
        val requestId = draft.clientRequestId.ifBlank { MoneyUtil.generateSafeId("req") }
        val normalizedDraft = draft.copy(clientRequestId = requestId)

        if (!isOnline.value) {
            val q = offlineSync.enqueueCreate(uid, worker, normalizedDraft, amountPaise)
            OfflineSyncWorker.enqueueWhenOnline(appCtx)
            return Result.success(
                TxWriteOutcome(
                    txCode = "PENDING-${q.operationId.takeLast(5).uppercase()}",
                    pendingOffline = true,
                    message = "Saved offline — Pending Sync (not yet server-confirmed)."
                )
            )
        }

        return when (val res = trustedBackend.createTransaction(worker, normalizedDraft, amountPaise, requestId)) {
            is BackendWriteResult.Synced -> Result.success(
                TxWriteOutcome(res.txCode.ifBlank { "SYNCED" }, pendingOffline = false, message = "Posted ${res.txCode} (${normalizedDraft.type.value})")
            )
            is BackendWriteResult.Conflict -> Result.failure(IllegalStateException(res.message))
            BackendWriteResult.NotDeployed -> {
                repository.addTransaction(userEmail, worker, normalizedDraft, amountPaise, currentTransactions)
                    .map { created ->
                        TxWriteOutcome(created.txCode, pendingOffline = false, message = "Posted ${created.txCode} (${created.type})")
                    }
            }
            is BackendWriteResult.Failed -> {
                if (isLikelyNetworkFailure(res.message)) {
                    val q = offlineSync.enqueueCreate(uid, worker, normalizedDraft, amountPaise)
                    OfflineSyncWorker.enqueueWhenOnline(appCtx)
                    Result.success(
                        TxWriteOutcome(
                            txCode = "PENDING-${q.operationId.takeLast(5).uppercase()}",
                            pendingOffline = true,
                            message = "Saved offline — Pending Sync (${res.message})."
                        )
                    )
                } else {
                    Result.failure(IllegalStateException(res.message))
                }
            }
        }
    }

    suspend fun editTransactionDirect(
        existing: LedgerTransaction,
        worker: Worker,
        draft: TxDraft,
        amountPaise: Long
    ): Result<TxWriteOutcome> {
        val requestId = draft.clientRequestId.ifBlank { MoneyUtil.generateSafeId("req_edit") }
        val normalizedDraft = draft.copy(clientRequestId = requestId)
        val expectedMs = existing.updatedAt?.toDate()?.time ?: 0L

        if (!isOnline.value) {
            offlineSync.enqueueEdit(uid, existing, worker, normalizedDraft, amountPaise)
            OfflineSyncWorker.enqueueWhenOnline(appCtx)
            return Result.success(
                TxWriteOutcome(
                    txCode = existing.txCode,
                    pendingOffline = true,
                    message = "Edit queued offline for ${existing.txCode} — Pending Sync."
                )
            )
        }

        return when (val res = trustedBackend.editTransaction(existing.id, normalizedDraft, amountPaise, expectedMs, requestId)) {
            is BackendWriteResult.Synced -> Result.success(
                TxWriteOutcome(existing.txCode, pendingOffline = false, message = "Updated ${existing.txCode} and recalculated balance.")
            )
            is BackendWriteResult.Conflict -> Result.failure(IllegalStateException(res.message))
            BackendWriteResult.NotDeployed -> {
                repository.editTransaction(userEmail, existing, worker, normalizedDraft, amountPaise, currentTransactions)
                    .map {
                        TxWriteOutcome(existing.txCode, pendingOffline = false, message = "Updated ${existing.txCode} and recalculated balance.")
                    }
            }
            is BackendWriteResult.Failed -> {
                if (isLikelyNetworkFailure(res.message)) {
                    offlineSync.enqueueEdit(uid, existing, worker, normalizedDraft, amountPaise)
                    OfflineSyncWorker.enqueueWhenOnline(appCtx)
                    Result.success(
                        TxWriteOutcome(
                            txCode = existing.txCode,
                            pendingOffline = true,
                            message = "Edit queued offline for ${existing.txCode} — Pending Sync."
                        )
                    )
                } else {
                    Result.failure(IllegalStateException(res.message))
                }
            }
        }
    }

    suspend fun reverseTransactionDirect(
        existing: LedgerTransaction,
        worker: Worker,
        reason: String
    ): Result<TxWriteOutcome> {
        val requestId = MoneyUtil.generateSafeId("req_rev_${existing.id.take(8)}")
        val expectedMs = existing.updatedAt?.toDate()?.time ?: 0L

        if (!isOnline.value) {
            offlineSync.enqueueReverse(uid, existing, worker, reason)
            OfflineSyncWorker.enqueueWhenOnline(appCtx)
            return Result.success(
                TxWriteOutcome(
                    txCode = existing.txCode,
                    pendingOffline = true,
                    message = "Reversal queued offline for ${existing.txCode} — Pending Sync."
                )
            )
        }

        return when (val res = trustedBackend.reverseTransaction(existing.id, reason, expectedMs, requestId)) {
            is BackendWriteResult.Synced -> Result.success(
                TxWriteOutcome(existing.txCode, pendingOffline = false, message = "Reversed ${existing.txCode} and locked entry.")
            )
            is BackendWriteResult.Conflict -> Result.failure(IllegalStateException(res.message))
            BackendWriteResult.NotDeployed -> {
                repository.reverseTransaction(userEmail, existing, worker, reason, currentTransactions)
                    .map {
                        TxWriteOutcome(existing.txCode, pendingOffline = false, message = "Reversed ${existing.txCode} and locked entry.")
                    }
            }
            is BackendWriteResult.Failed -> {
                if (isLikelyNetworkFailure(res.message)) {
                    offlineSync.enqueueReverse(uid, existing, worker, reason)
                    OfflineSyncWorker.enqueueWhenOnline(appCtx)
                    Result.success(
                        TxWriteOutcome(
                            txCode = existing.txCode,
                            pendingOffline = true,
                            message = "Reversal queued offline for ${existing.txCode} — Pending Sync."
                        )
                    )
                } else {
                    Result.failure(IllegalStateException(res.message))
                }
            }
        }
    }

    fun reverseTransaction(tx: LedgerTransaction, reason: String) {
        val worker = currentWorkers.firstOrNull { it.id == tx.workerId }
        if (worker == null) {
            notify(ToastType.ERROR, "Worker not found for transaction.")
            return
        }
        viewModelScope.launch {
            reverseTransactionDirect(tx, worker, reason)
                .onSuccess { outcome ->
                    notify(if (outcome.pendingOffline) ToastType.INFO else ToastType.SUCCESS, outcome.message)
                }
                .onFailure { notify(ToastType.ERROR, friendlyFirestoreMessage(it, "Failed to reverse entry.")) }
        }
    }

    fun flushOfflineQueueNow(quietIfEmpty: Boolean = false) {
        if (_isFlushingQueue.value) return
        if (!isOnline.value) {
            if (!quietIfEmpty) notify(ToastType.INFO, "Still offline — queued entries remain Pending Sync.")
            return
        }
        viewModelScope.launch {
            _isFlushingQueue.value = true
            try {
                val report = offlineSync.flushPendingFifo(
                    ownerId = uid,
                    actorEmail = userEmail,
                    workersSnapshot = currentWorkers,
                    transactionsSnapshot = currentTransactions
                )
                val total = report.syncedCount + report.conflictCount + report.failedCount
                if (total > 0 || !quietIfEmpty) {
                    val parts = buildList {
                        if (report.syncedCount > 0) add("${report.syncedCount} synced")
                        if (report.conflictCount > 0) add("${report.conflictCount} conflict(s)")
                        if (report.failedCount > 0) add("${report.failedCount} failed")
                    }
                    val type = when {
                        report.conflictCount > 0 -> ToastType.ERROR
                        report.failedCount > 0 -> ToastType.INFO
                        else -> ToastType.SUCCESS
                    }
                    notify(type, if (parts.isEmpty()) "Offline queue is up to date." else "Sync: ${parts.joinToString(", ")}.")
                    if (report.syncedCount > 0) scheduleAutoBackupOnChange()
                }
            } finally {
                _isFlushingQueue.value = false
            }
        }
    }

    fun retryQueuedOp(opId: String) {
        viewModelScope.launch {
            offlineSync.retryQueuedOperation(opId)
            if (isOnline.value) flushOfflineQueueNow() else OfflineSyncWorker.enqueueWhenOnline(appCtx)
        }
    }

    fun discardQueuedOp(opId: String) {
        viewModelScope.launch {
            offlineSync.discardQueuedOperation(opId)
            notify(ToastType.INFO, "Removed queued offline entry.")
        }
    }

    fun clearSyncedOps() {
        viewModelScope.launch {
            offlineSync.clearSynced(uid)
        }
    }

    private fun isLikelyNetworkFailure(message: String): Boolean {
        val m = message.lowercase()
        return m.contains("network") || m.contains("offline") || m.contains("unavailable") ||
            m.contains("timeout") || m.contains("unable to resolve") || m.contains("connection")
    }

    private fun scheduleAutoBackupOnChange() {
        runCatching { DriveAutoBackupWorker.enqueueDebouncedUpdate(appCtx) }
    }

    fun updateProfile(updates: Map<String, Any>, summary: String = "Updated business settings", quiet: Boolean = false) {
        viewModelScope.launch {
            repository.updateBusinessProfile(updates, userEmail, summary)
                .onSuccess {
                    if (!quiet) notify(ToastType.SUCCESS, summary)
                    if (updates.keys.any { it !in setOf("lastBackupAt", "lastBackupFileName", "driveBackupFileId", "driveFolderId") }) {
                        scheduleAutoBackupOnChange()
                    }
                }
                .onFailure { if (!quiet) notify(ToastType.ERROR, friendlyFirestoreMessage(it, "Failed to save settings.")) }
        }
    }

    suspend fun updateProfileDirect(updates: Map<String, Any>, summary: String = "Updated business settings"): Result<Unit> =
        repository.updateBusinessProfile(updates, userEmail, summary)
            .onSuccess {
                if (updates.keys.any { it !in setOf("lastBackupAt", "lastBackupFileName", "driveBackupFileId", "driveFolderId") }) {
                    scheduleAutoBackupOnChange()
                }
            }

    fun verifyAndRecalculateBalances() {
        viewModelScope.launch {
            repository.recalculateAndVerifyAllBalances(userEmail, currentWorkers, currentTransactions)
                .onSuccess { report ->
                    _lastIntegrityReport.value = report
                    val msg = if (report.mismatchCount == 0) {
                        "All ${report.checkedWorkers} worker balances verified."
                    } else {
                        "Recalculated ${report.fixedCount} of ${report.checkedWorkers} worker balances."
                    }
                    notify(ToastType.SUCCESS, msg)
                }
                .onFailure { notify(ToastType.ERROR, friendlyFirestoreMessage(it, "Integrity check failed.")) }
        }
    }

    fun recordBackup(
        fileName: String,
        encrypted: Boolean,
        checksum: String,
        status: String,
        errorMessage: String = "",
        driveFileId: String = "",
        driveFolderId: String = ""
    ) {
        viewModelScope.launch {
            repository.recordBackupAttempt(
                actorEmail = userEmail,
                fileName = fileName,
                encrypted = encrypted,
                workerCount = currentWorkers.size,
                transactionCount = currentTransactions.size,
                checksum = checksum,
                status = status,
                errorMessage = errorMessage,
                driveFileId = driveFileId,
                driveFolderId = driveFolderId
            )
        }
    }

    fun restoreFromJson(
        rawJson: String,
        passphrase: String?,
        apmcSnapshot: com.example.data.export.ApmcBackupSnapshot = com.example.data.export.ApmcBackupSnapshot(),
        existingApmcIds: Map<String, Set<String>> = emptyMap(),
        onRestoreApmc: (suspend (org.json.JSONObject) -> Result<com.example.data.export.ApmcRestoreResult>)? = null,
        onDone: (String) -> Unit
    ) {
        viewModelScope.launch {
            val res = restoreFromJsonAsync(rawJson, passphrase, apmcSnapshot, existingApmcIds, onRestoreApmc)
            res.onSuccess { onDone(it) }.onFailure { onDone(it.localizedMessage ?: "Restore failed.") }
        }
    }

    suspend fun restoreFromJsonAsync(
        rawJson: String,
        passphrase: String?,
        apmcSnapshot: com.example.data.export.ApmcBackupSnapshot = com.example.data.export.ApmcBackupSnapshot(),
        existingApmcIds: Map<String, Set<String>> = emptyMap(),
        onRestoreApmc: (suspend (org.json.JSONObject) -> Result<com.example.data.export.ApmcRestoreResult>)? = null
    ): Result<String> {
        val decoded = ExportService.decodeAndVerifyBackup(
            rawJson = rawJson,
            expectedOwnerId = uid,
            passphrase = passphrase
        )
        return when (decoded) {
            is ExportService.BackupDecodeResult.Failure -> {
                notify(ToastType.ERROR, decoded.reason)
                Result.failure(IllegalStateException(decoded.reason))
            }
            is ExportService.BackupDecodeResult.Success -> {
                val preview = com.example.data.export.ApmcBackupCodec.computeRestorePreview(
                    decoded = decoded,
                    existingWorkerIds = currentWorkers.map { it.id }.toSet(),
                    existingTxIds = currentTransactions.map { it.id }.toSet(),
                    existingApmcIds = existingApmcIds
                )
                if (!preview.canProceed) {
                    val err = "Restore blocked by validation: ${preview.validationErrors.first()}"
                    notify(ToastType.ERROR, err)
                    return Result.failure(IllegalStateException(err))
                }
                // Save a full v3 local pre-restore safety snapshot before touching any records
                runCatching {
                    val (snapJson, _) = ExportService.buildBackupJsonV3(
                        ownerId = uid,
                        profile = currentProfile,
                        workers = currentWorkers,
                        transactions = currentTransactions,
                        auditLogs = auditLogs.value,
                        apmc = apmcSnapshot
                    )
                    ExportService.saveSafetySnapshot(appCtx, snapJson)
                }
                if (preview.warnings.isNotEmpty()) {
                    notify(ToastType.INFO, preview.warnings.first())
                }

                // Step 1: Restore Worker Ledger records (via trusted backend if deployed, else client merge)
                val workerResultMsg: String = when (val atomic = trustedBackend.restoreBackupAtomic(decoded.payload)) {
                    is BackendWriteResult.Synced -> atomic.txCode
                    is BackendWriteResult.Conflict -> {
                        notify(ToastType.ERROR, atomic.message)
                        return Result.failure(IllegalStateException(atomic.message))
                    }
                    is BackendWriteResult.Failed -> {
                        notify(ToastType.ERROR, atomic.message)
                        return Result.failure(IllegalStateException(atomic.message))
                    }
                    BackendWriteResult.NotDeployed -> {
                        val res = repository.restoreFromJsonPayload(
                            actorEmail = userEmail,
                            payloadJson = decoded.payload,
                            existingWorkerIds = currentWorkers.map { it.id }.toSet(),
                            existingTxIds = currentTransactions.map { it.id }.toSet()
                        )
                        val (wCount, tCount) = res.getOrElse { err ->
                            val msg = "${err.localizedMessage ?: "Restore failed."} Pre-restore safety snapshot preserved."
                            notify(ToastType.ERROR, msg)
                            return Result.failure(IllegalStateException(msg))
                        }
                        "$wCount worker(s), $tCount tx"
                    }
                }

                // Step 2: Restore all 14 APMC collections if present in backup (safe, skip duplicates)
                val apmcObj = decoded.payload.optJSONObject("apmc")
                val apmcMsg = if (apmcObj != null && onRestoreApmc != null) {
                    val apmcRes = onRestoreApmc(apmcObj)
                    apmcRes.fold(
                        onSuccess = { r -> ", ${r.totalImported} APMC record(s) (${r.totalSkipped} skipped)" },
                        onFailure = { err ->
                            val msg = "Worker ledger restored ($workerResultMsg), but APMC restore failed: ${err.localizedMessage}. Pre-restore snapshot preserved."
                            notify(ToastType.ERROR, msg)
                            return Result.failure(IllegalStateException(msg))
                        }
                    )
                } else ""

                val finalMsg = "Restored v${decoded.schemaVersion} backup: $workerResultMsg$apmcMsg. Pre-restore snapshot saved."
                notify(ToastType.SUCCESS, finalMsg)
                scheduleAutoBackupOnChange()
                Result.success(finalMsg)
            }
        }
    }
}
