package com.example.viewmodel

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.TrustedLedgerBackend
import com.example.data.firebase.friendlyFirestoreMessage
import com.example.data.model.AccountingEntry
import com.example.data.model.ApmcPaymentMethod
import com.example.data.model.ApmcReconciliationReport
import com.example.data.model.ApmcSale
import com.example.data.model.Arrival
import com.example.data.model.ArrivalDraft
import com.example.data.model.ArrivalWeight
import com.example.data.model.Buyer
import com.example.data.model.BuyerDraft
import com.example.data.model.BuyerPayment
import com.example.data.model.CashBankAccount
import com.example.data.model.CashBankAccountDraft
import com.example.data.model.CommissionRecord
import com.example.data.model.Commodity
import com.example.data.model.CommodityDraft
import com.example.data.model.ExpenseKind
import com.example.data.model.ExpenseRecord
import com.example.data.model.Farmer
import com.example.data.model.FarmerDraft
import com.example.data.model.FarmerPayment
import com.example.data.model.FarmerSettlement
import com.example.data.model.SaleAllocation
import com.example.data.model.SaleDraft
import com.example.data.offline.ApmcOfflineOpType
import com.example.data.offline.ApmcOfflineSyncRepository
import com.example.data.offline.ApmcQueuedOperationEntity
import com.example.data.offline.OfflineQueueDatabase
import com.example.data.offline.OfflineSyncWorker
import com.example.data.repository.ApmcRepository
import com.example.data.util.ApmcMath
import com.example.data.util.MoneyUtil
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException

private const val TAG = "ApmcViewModel"

@OptIn(ExperimentalCoroutinesApi::class)
class ApmcViewModel(
    val uid: String,
    val repo: ApmcRepository,
    private val appContext: Context,
    private val trustedBackend: TrustedLedgerBackend = TrustedLedgerBackend(),
    private val offlineSync: ApmcOfflineSyncRepository = ApmcOfflineSyncRepository(
        dao = OfflineQueueDatabase.getInstance(appContext).apmcQueueDao(),
        backend = trustedBackend,
        apmcRepo = repo
    )
) : ViewModel() {

    private val refreshTick = MutableStateFlow(0)

    val isOnline: StateFlow<Boolean> = callbackFlow {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(true)
            awaitClose {}
            return@callbackFlow
        }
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
        val registered = runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, callback)
        }.isSuccess
        awaitClose {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError.asStateFlow()

    private val _statusMessage = MutableStateFlow<Pair<Boolean, String>?>(null)
    val statusMessage: StateFlow<Pair<Boolean, String>?> = _statusMessage.asStateFlow()

    private val _lastReconciliation = MutableStateFlow<ApmcReconciliationReport?>(null)
    val lastReconciliation: StateFlow<ApmcReconciliationReport?> = _lastReconciliation.asStateFlow()

    val queuedOperations: StateFlow<List<ApmcQueuedOperationEntity>> =
        offlineSync.observeQueue(uid)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val unsyncedCount: StateFlow<Int> =
        offlineSync.observeUnsyncedCount(uid)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    private val _isFlushingQueue = MutableStateFlow(false)
    val isFlushingQueue: StateFlow<Boolean> = _isFlushingQueue.asStateFlow()

    private fun <T> observe(label: String, flowFactory: () -> kotlinx.coroutines.flow.Flow<List<T>>): StateFlow<List<T>> =
        refreshTick
            .flatMapLatest {
                flowFactory().catch { err ->
                    Log.e(TAG, "APMC listener error on $label", err)
                    _syncError.value = "APMC $label sync issue: ${friendlyFirestoreMessage(err, "Unable to sync right now.")}"
                    emit(emptyList())
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val farmers: StateFlow<List<Farmer>> = observe("farmers") { repo.observeFarmers(uid) }
    val buyers: StateFlow<List<Buyer>> = observe("buyers") { repo.observeBuyers(uid) }
    val commodities: StateFlow<List<Commodity>> = observe("commodities") { repo.observeCommodities(uid) }
    val cashBankAccounts: StateFlow<List<CashBankAccount>> = observe("cash_bank_accounts") { repo.observeCashBankAccounts(uid) }
    val arrivals: StateFlow<List<Arrival>> = observe("arrivals") { repo.observeArrivals(uid) }
    val arrivalWeights: StateFlow<List<ArrivalWeight>> = observe("arrival_weights") { repo.observeArrivalWeights(uid) }
    val sales: StateFlow<List<ApmcSale>> = observe("sales") { repo.observeSales(uid) }
    val allocations: StateFlow<List<SaleAllocation>> = observe("sale_allocations") { repo.observeAllocations(uid) }
    val farmerSettlements: StateFlow<List<FarmerSettlement>> = observe("farmer_settlements") { repo.observeFarmerSettlements(uid) }
    val farmerPayments: StateFlow<List<FarmerPayment>> = observe("farmer_payments") { repo.observeFarmerPayments(uid) }
    val buyerPayments: StateFlow<List<BuyerPayment>> = observe("buyer_payments") { repo.observeBuyerPayments(uid) }
    val commissionRecords: StateFlow<List<CommissionRecord>> = observe("commission_records") { repo.observeCommissionRecords(uid) }
    val expenses: StateFlow<List<ExpenseRecord>> = observe("expenses") { repo.observeExpenses(uid) }
    val accountingEntries: StateFlow<List<AccountingEntry>> = observe("accounting_entries") { repo.observeAccountingEntries(uid) }

    init {
        viewModelScope.launch {
            isOnline
                .filter { it }
                .collect {
                    if (unsyncedCount.value > 0) {
                        flushOfflineQueueNow(quietIfEmpty = true)
                    }
                }
        }
    }

    private fun isTransientNetworkError(t: Throwable): Boolean {
        if (!isOnline.value) return true
        val fs = generateSequence(t) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
        if (fs != null && (fs.code == FirebaseFirestoreException.Code.UNAVAILABLE || fs.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED)) {
            return true
        }
        return generateSequence(t) { it.cause }.any { it is IOException }
    }

    fun flushOfflineQueueNow(quietIfEmpty: Boolean = false) {
        if (_isFlushingQueue.value) return
        _isFlushingQueue.value = true
        viewModelScope.launch {
            try {
                val rep = offlineSync.flushPendingFifo(
                    ownerId = uid,
                    salesSnapshot = sales.value,
                    allocationsSnapshot = allocations.value,
                    farmerPaymentsSnapshot = farmerPayments.value,
                    buyerPaymentsSnapshot = buyerPayments.value,
                    expensesSnapshot = expenses.value
                )
                if (rep.syncedCount > 0) scheduleAutoBackup()
                val total = rep.syncedCount + rep.conflictCount + rep.failedCount
                if (total > 0 || !quietIfEmpty) {
                    val parts = mutableListOf<String>()
                    if (rep.syncedCount > 0) parts.add("${rep.syncedCount} synced")
                    if (rep.conflictCount > 0) parts.add("${rep.conflictCount} conflict(s)")
                    if (rep.failedCount > 0) parts.add("${rep.failedCount} failed")
                    val ok = rep.conflictCount == 0 && rep.failedCount == 0
                    report(ok, if (parts.isEmpty()) "APMC queue is up to date." else "APMC sync: ${parts.joinToString(", ")}.")
                }
            } finally {
                _isFlushingQueue.value = false
            }
        }
    }

    fun retryQueuedOp(opId: String) = viewModelScope.launch {
        offlineSync.retry(opId)
        if (isOnline.value) flushOfflineQueueNow(quietIfEmpty = true)
        else runCatching { OfflineSyncWorker.enqueueWhenOnline(appContext) }
    }

    fun discardQueuedOp(opId: String) = viewModelScope.launch {
        offlineSync.discard(opId)
        report(true, "Removed queued APMC operation.")
    }

    fun clearSyncedOps() = viewModelScope.launch {
        offlineSync.clearSynced(uid)
    }

    fun retrySync() {
        _syncError.value = null
        refreshTick.value += 1
        if (unsyncedCount.value > 0) flushOfflineQueueNow(quietIfEmpty = true)
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private fun report(ok: Boolean, msg: String) {
        _statusMessage.value = ok to msg
    }

    private fun scheduleAutoBackup() {
        runCatching { com.example.data.drive.DriveAutoBackupWorker.enqueueDebouncedUpdate(appContext) }
    }

    fun currentBackupSnapshot(): com.example.data.export.ApmcBackupSnapshot =
        com.example.data.export.ApmcBackupSnapshot(
            farmers = farmers.value,
            buyers = buyers.value,
            commodities = commodities.value,
            cashBankAccounts = cashBankAccounts.value,
            arrivals = arrivals.value,
            arrivalWeights = arrivalWeights.value,
            sales = sales.value,
            saleAllocations = allocations.value,
            farmerSettlements = farmerSettlements.value,
            farmerPayments = farmerPayments.value,
            buyerPayments = buyerPayments.value,
            commissionRecords = commissionRecords.value,
            expenses = expenses.value,
            accountingEntries = accountingEntries.value
        )

    fun existingIdsByCollection(): Map<String, Set<String>> = mapOf(
        "farmers" to farmers.value.map { it.id }.toSet(),
        "buyers" to buyers.value.map { it.id }.toSet(),
        "commodities" to commodities.value.map { it.id }.toSet(),
        "cash_bank_accounts" to cashBankAccounts.value.map { it.id }.toSet(),
        "arrivals" to arrivals.value.map { it.id }.toSet(),
        "arrival_weights" to arrivalWeights.value.map { it.id }.toSet(),
        "sales" to sales.value.map { it.id }.toSet(),
        "sale_allocations" to allocations.value.map { it.id }.toSet(),
        "farmer_settlements" to farmerSettlements.value.map { it.id }.toSet(),
        "farmer_payments" to farmerPayments.value.map { it.id }.toSet(),
        "buyer_payments" to buyerPayments.value.map { it.id }.toSet(),
        "commission_records" to commissionRecords.value.map { it.id }.toSet(),
        "expenses" to expenses.value.map { it.id }.toSet(),
        "accounting_entries" to accountingEntries.value.map { it.id }.toSet()
    )

    suspend fun restoreApmcFromPayload(
        apmcObj: org.json.JSONObject
    ): Result<com.example.data.export.ApmcRestoreResult> = runCatching {
        repo.restoreApmcFromPayload(uid, apmcObj, existingIdsByCollection())
    }.onSuccess { scheduleAutoBackup() }

    // --- Direct suspend APIs for AI Operator Executor ---

    suspend fun saveFarmerDirect(draft: FarmerDraft): Result<Farmer> = runCatching {
        repo.saveFarmer(uid, draft)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun toggleFarmerStatusDirect(farmer: Farmer, targetStatus: String): Result<Unit> = runCatching {
        repo.toggleFarmerStatus(uid, farmer, targetStatus)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun saveBuyerDirect(draft: BuyerDraft): Result<Buyer> = runCatching {
        repo.saveBuyer(uid, draft)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun toggleBuyerStatusDirect(buyer: Buyer, targetStatus: String): Result<Unit> = runCatching {
        repo.toggleBuyerStatus(uid, buyer, targetStatus)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun saveCommodityDirect(draft: CommodityDraft, existing: Commodity? = null): Result<Commodity> = runCatching {
        repo.saveCommodity(uid, draft, existing)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun saveAccountDirect(draft: CashBankAccountDraft): Result<CashBankAccount> = runCatching {
        repo.saveCashBankAccount(uid, draft)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun toggleAccountStatusDirect(acc: CashBankAccount, targetStatus: String): Result<Unit> = runCatching {
        repo.toggleAccountStatus(uid, acc, targetStatus)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun recordArrivalDirect(draft: ArrivalDraft): Result<Arrival> = runCatching {
        repo.recordArrival(uid, draft)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun addWeighmentDirect(
        arrival: Arrival,
        grossStr: String,
        dedStr: String,
        bags: Long,
        slip: String,
        notes: String
    ): Result<Unit> = runCatching {
        repo.addArrivalWeighment(uid, arrival, grossStr, dedStr, bags, slip, notes)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun recordSaleDirect(draft: SaleDraft): Result<ApmcSale> = runCatching {
        repo.recordSale(uid, draft)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun reverseSaleDirect(sale: ApmcSale, reason: String, restoreStock: Boolean = true): Result<Unit> = runCatching {
        repo.reverseSale(uid, sale, reason, restoreStock)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun recordFarmerPaymentDirect(
        farmerId: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        referenceNumber: String = "",
        isAdvance: Boolean = false,
        notes: String = "",
        idempotencyKey: String = ""
    ): Result<FarmerPayment> = runCatching {
        repo.recordFarmerPayment(uid, farmerId, accountId, amountPaise, date, method, referenceNumber, isAdvance, notes, idempotencyKey)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun reverseFarmerPaymentDirect(payment: FarmerPayment, reason: String): Result<Unit> = runCatching {
        repo.reverseFarmerPayment(uid, payment, reason)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun recordBuyerCollectionDirect(
        buyerId: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        referenceNumber: String = "",
        notes: String = "",
        idempotencyKey: String = ""
    ): Result<BuyerPayment> = runCatching {
        repo.recordBuyerCollection(uid, buyerId, accountId, amountPaise, date, method, referenceNumber, notes, allocations.value, idempotencyKey)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun reverseBuyerPaymentDirect(payment: BuyerPayment, reason: String): Result<Unit> = runCatching {
        repo.reverseBuyerPayment(uid, payment, reason)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun recordExpenseDirect(
        kind: ExpenseKind,
        category: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        description: String,
        referenceNumber: String = "",
        notes: String = "",
        idempotencyKey: String = ""
    ): Result<ExpenseRecord> = runCatching {
        repo.recordExpenseOrIncome(uid, kind, category, accountId, amountPaise, date, method, description, referenceNumber, notes, idempotencyKey)
    }.onSuccess { scheduleAutoBackup() }

    suspend fun reverseExpenseDirect(record: ExpenseRecord, reason: String): Result<Unit> = runCatching {
        repo.reverseExpense(uid, record, reason)
    }.onSuccess { scheduleAutoBackup() }

    // --- UI Actions ---

    private fun enqueueOfflineAndSchedule(block: suspend () -> ApmcQueuedOperationEntity, onDone: (Boolean, String?) -> Unit) = viewModelScope.launch {
        runCatching { block() }
            .onSuccess {
                runCatching { OfflineSyncWorker.enqueueWhenOnline(appContext) }
                report(true, "Saved offline (${it.summaryLabel}) — Pending Sync.")
                onDone(true, null)
            }
            .onFailure {
                val msg = it.localizedMessage ?: "Failed to queue offline."
                report(false, msg)
                onDone(false, msg)
            }
    }

    private fun farmerPayload(draft: FarmerDraft) = JSONObject().apply {
        draft.id?.let { put("id", it) }
        put("fullName", draft.fullName)
        put("fatherName", draft.fatherName)
        put("village", draft.village)
        put("mobile", draft.mobile)
        put("address", draft.address)
        put("bankName", draft.bankName)
        put("bankAccountNumber", draft.bankAccountNumber)
        put("bankIfsc", draft.bankIfsc)
        put("notes", draft.notes)
        put("status", draft.status)
    }

    private fun buyerPayload(draft: BuyerDraft) = JSONObject().apply {
        draft.id?.let { put("id", it) }
        put("businessName", draft.businessName)
        put("ownerName", draft.ownerName)
        put("mobile", draft.mobile)
        put("address", draft.address)
        put("village", draft.village)
        put("gstin", draft.gstin)
        put("notes", draft.notes)
        put("status", draft.status)
    }

    private fun commodityPayload(draft: CommodityDraft) = JSONObject().apply {
        draft.id?.let { put("id", it) }
        put("name", draft.name)
        put("code", draft.code)
        put("defaultUnit", draft.defaultUnit.value)
        put("commissionType", draft.commissionType.value)
        put("commissionPercent", draft.commissionPercent)
        put("commissionFixed", draft.commissionFixed)
        put("effectiveFrom", draft.effectiveFrom)
        put("note", draft.note)
    }

    private fun accountPayload(draft: CashBankAccountDraft) = JSONObject().apply {
        draft.id?.let { put("id", it) }
        put("name", draft.name)
        put("accountCode", draft.accountCode)
        put("accountType", draft.accountType.value)
        put("accountNumber", draft.accountNumber)
        put("ifsc", draft.ifsc)
        put("openingBalance", draft.openingBalance)
    }

    private fun arrivalPayload(draft: ArrivalDraft) = JSONObject().apply {
        put("farmerId", draft.farmerId)
        put("commodityId", draft.commodityId)
        put("variety", draft.variety)
        put("date", draft.date)
        put("unit", draft.unit.value)
        put("bagCount", draft.bagCount)
        put("grossWeight", draft.grossWeight)
        put("deductionWeight", draft.deductionWeight)
        put("qualityGrade", draft.qualityGrade)
        put("vehicleNumber", draft.vehicleNumber)
        put("weighmentNote", draft.weighmentNote)
        put("notes", draft.notes)
    }

    fun saveFarmer(draft: FarmerDraft, onDone: (Boolean, String?) -> Unit = { _, _ -> }) = viewModelScope.launch {
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "farmers", ApmcOfflineOpType.SAVE_FARMER, "Farmer: ${draft.fullName}", farmerPayload(draft)) }, onDone)
            return@launch
        }
        saveFarmerDirect(draft)
            .onSuccess {
                report(true, "Saved farmer ${it.fullName} (${it.farmerCode})")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "farmers", ApmcOfflineOpType.SAVE_FARMER, "Farmer: ${draft.fullName}", farmerPayload(draft)) }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Failed to save farmer.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun toggleFarmerStatus(farmer: Farmer) = viewModelScope.launch {
        val next = if (farmer.isActive) "inactive" else "active"
        toggleFarmerStatusDirect(farmer, next)
            .onSuccess { report(true, "${farmer.fullName} marked $next") }
            .onFailure { report(false, friendlyFirestoreMessage(it, "Update failed.")) }
    }

    fun saveBuyer(draft: BuyerDraft, onDone: (Boolean, String?) -> Unit = { _, _ -> }) = viewModelScope.launch {
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "buyers", ApmcOfflineOpType.SAVE_BUYER, "Buyer: ${draft.businessName}", buyerPayload(draft)) }, onDone)
            return@launch
        }
        saveBuyerDirect(draft)
            .onSuccess {
                report(true, "Saved buyer ${it.businessName} (${it.buyerCode})")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "buyers", ApmcOfflineOpType.SAVE_BUYER, "Buyer: ${draft.businessName}", buyerPayload(draft)) }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Failed to save buyer.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun toggleBuyerStatus(buyer: Buyer) = viewModelScope.launch {
        val next = if (buyer.isActive) "inactive" else "active"
        toggleBuyerStatusDirect(buyer, next)
            .onSuccess { report(true, "${buyer.businessName} marked $next") }
            .onFailure { report(false, friendlyFirestoreMessage(it, "Update failed.")) }
    }

    fun saveCommodity(draft: CommodityDraft, existing: Commodity? = null, onDone: (Boolean, String?) -> Unit = { _, _ -> }) = viewModelScope.launch {
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "commodities", ApmcOfflineOpType.SAVE_COMMODITY, "Commodity: ${draft.name}", commodityPayload(draft)) }, onDone)
            return@launch
        }
        saveCommodityDirect(draft, existing)
            .onSuccess {
                report(true, "Saved commodity ${it.name}")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "commodities", ApmcOfflineOpType.SAVE_COMMODITY, "Commodity: ${draft.name}", commodityPayload(draft)) }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Failed to save commodity.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun saveAccount(draft: CashBankAccountDraft, onDone: (Boolean, String?) -> Unit = { _, _ -> }) = viewModelScope.launch {
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "cash_bank_accounts", ApmcOfflineOpType.SAVE_ACCOUNT, "Account: ${draft.name}", accountPayload(draft)) }, onDone)
            return@launch
        }
        saveAccountDirect(draft)
            .onSuccess {
                report(true, "Saved account ${it.name}")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "cash_bank_accounts", ApmcOfflineOpType.SAVE_ACCOUNT, "Account: ${draft.name}", accountPayload(draft)) }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Failed to save account.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun recordArrival(draft: ArrivalDraft, onDone: (Boolean, String?) -> Unit = { _, _ -> }) = viewModelScope.launch {
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "arrivals", ApmcOfflineOpType.RECORD_ARRIVAL, "Arrival ${draft.grossWeight} ${draft.unit.shortLabel}", arrivalPayload(draft)) }, onDone)
            return@launch
        }
        recordArrivalDirect(draft)
            .onSuccess {
                report(true, "Recorded arrival ${it.arrivalCode}")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "arrivals", ApmcOfflineOpType.RECORD_ARRIVAL, "Arrival ${draft.grossWeight} ${draft.unit.shortLabel}", arrivalPayload(draft)) }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Failed to record arrival.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun closeArrival(arrival: Arrival) = viewModelScope.launch {
        runCatching { repo.closeArrivalManually(uid, arrival) }
            .onSuccess { report(true, "Closed arrival ${arrival.arrivalCode}") }
            .onFailure { report(false, friendlyFirestoreMessage(it, "Failed to close arrival.")) }
    }

    fun recordSale(draft: SaleDraft, onDone: (Boolean, String?) -> Unit = { _, _ -> }) = viewModelScope.launch {
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueueSale(uid, draft) }, onDone)
            return@launch
        }
        recordSaleDirect(draft)
            .onSuccess {
                report(true, "Saved sale ${it.saleCode} (${MoneyUtil.formatINR(it.grossSalePaise)})")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueueSale(uid, draft) }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Failed to record sale.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun reverseSale(sale: ApmcSale, reason: String) = viewModelScope.launch {
        val payload = JSONObject().put("reason", reason).put("restoreStock", true)
        val expectedMs = sale.updatedAt?.toDate()?.time ?: 0L
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "sales", ApmcOfflineOpType.REVERSE_SALE, "Reverse ${sale.saleCode}", payload, sale.id, expectedMs) }) { _, _ -> }
            return@launch
        }
        reverseSaleDirect(sale, reason, restoreStock = true)
            .onSuccess { report(true, "Reversed sale ${sale.saleCode}") }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "sales", ApmcOfflineOpType.REVERSE_SALE, "Reverse ${sale.saleCode}", payload, sale.id, expectedMs) }) { _, _ -> }
                } else {
                    report(false, friendlyFirestoreMessage(it, "Failed to reverse sale."))
                }
            }
    }

    fun recordFarmerPayment(
        farmerId: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        isAdvance: Boolean,
        notes: String,
        onDone: (Boolean, String?) -> Unit = { _, _ -> }
    ) = viewModelScope.launch {
        val fName = farmers.value.firstOrNull { it.id == farmerId }?.fullName ?: "Farmer"
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueueFarmerPayment(uid, farmerId, fName, accountId, amountPaise, date, method, "", isAdvance, notes) }, onDone)
            return@launch
        }
        recordFarmerPaymentDirect(farmerId, accountId, amountPaise, date, method, isAdvance = isAdvance, notes = notes)
            .onSuccess {
                report(true, "Paid ${MoneyUtil.formatINR(it.amountPaise)} to ${it.farmerName}")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueueFarmerPayment(uid, farmerId, fName, accountId, amountPaise, date, method, "", isAdvance, notes) }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Payment failed.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun reverseFarmerPayment(p: FarmerPayment, reason: String) = viewModelScope.launch {
        val payload = JSONObject().put("reason", reason)
        val expectedMs = p.updatedAt?.toDate()?.time ?: 0L
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "farmer_payments", ApmcOfflineOpType.REVERSE_FARMER_PAYMENT, "Reverse ${p.paymentCode}", payload, p.id, expectedMs) }) { _, _ -> }
            return@launch
        }
        reverseFarmerPaymentDirect(p, reason)
            .onSuccess { report(true, "Reversed ${p.paymentCode}") }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "farmer_payments", ApmcOfflineOpType.REVERSE_FARMER_PAYMENT, "Reverse ${p.paymentCode}", payload, p.id, expectedMs) }) { _, _ -> }
                } else {
                    report(false, friendlyFirestoreMessage(it, "Reversal failed."))
                }
            }
    }

    fun recordBuyerCollection(
        buyerId: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        notes: String,
        onDone: (Boolean, String?) -> Unit = { _, _ -> }
    ) = viewModelScope.launch {
        val bName = buyers.value.firstOrNull { it.id == buyerId }?.businessName ?: "Buyer"
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueueBuyerPayment(uid, buyerId, bName, accountId, amountPaise, date, method, "", notes) }, onDone)
            return@launch
        }
        recordBuyerCollectionDirect(buyerId, accountId, amountPaise, date, method, notes = notes)
            .onSuccess {
                report(true, "Collected ${MoneyUtil.formatINR(it.amountPaise)} from ${it.buyerBusinessName}")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueueBuyerPayment(uid, buyerId, bName, accountId, amountPaise, date, method, "", notes) }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Collection failed.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun reverseBuyerPayment(p: BuyerPayment, reason: String) = viewModelScope.launch {
        val payload = JSONObject().put("reason", reason)
        val expectedMs = p.updatedAt?.toDate()?.time ?: 0L
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "buyer_payments", ApmcOfflineOpType.REVERSE_BUYER_PAYMENT, "Reverse ${p.paymentCode}", payload, p.id, expectedMs) }) { _, _ -> }
            return@launch
        }
        reverseBuyerPaymentDirect(p, reason)
            .onSuccess { report(true, "Reversed ${p.paymentCode}") }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "buyer_payments", ApmcOfflineOpType.REVERSE_BUYER_PAYMENT, "Reverse ${p.paymentCode}", payload, p.id, expectedMs) }) { _, _ -> }
                } else {
                    report(false, friendlyFirestoreMessage(it, "Reversal failed."))
                }
            }
    }

    fun recordExpense(
        kind: ExpenseKind,
        category: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        description: String,
        onDone: (Boolean, String?) -> Unit = { _, _ -> }
    ) = viewModelScope.launch {
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueueExpense(uid, kind, category, accountId, amountPaise, date, method, description, "", "") }, onDone)
            return@launch
        }
        recordExpenseDirect(kind, category, accountId, amountPaise, date, method, description)
            .onSuccess {
                report(true, "Saved ${it.expenseCode} (${MoneyUtil.formatINR(it.amountPaise)})")
                onDone(true, null)
            }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueueExpense(uid, kind, category, accountId, amountPaise, date, method, description, "", "") }, onDone)
                } else {
                    val msg = friendlyFirestoreMessage(it, "Save failed.")
                    report(false, msg)
                    onDone(false, msg)
                }
            }
    }

    fun reverseExpense(e: ExpenseRecord, reason: String) = viewModelScope.launch {
        val payload = JSONObject().put("reason", reason)
        val expectedMs = e.updatedAt?.toDate()?.time ?: 0L
        if (!isOnline.value) {
            enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "expenses", ApmcOfflineOpType.REVERSE_EXPENSE, "Reverse ${e.expenseCode}", payload, e.id, expectedMs) }) { _, _ -> }
            return@launch
        }
        reverseExpenseDirect(e, reason)
            .onSuccess { report(true, "Reversed ${e.expenseCode}") }
            .onFailure {
                if (isTransientNetworkError(it)) {
                    enqueueOfflineAndSchedule({ offlineSync.enqueue(uid, "expenses", ApmcOfflineOpType.REVERSE_EXPENSE, "Reverse ${e.expenseCode}", payload, e.id, expectedMs) }) { _, _ -> }
                } else {
                    report(false, friendlyFirestoreMessage(it, "Reversal failed."))
                }
            }
    }

    fun runReconciliation(): ApmcReconciliationReport {
        val rep = ApmcMath.runApmcReconciliation(
            farmers = farmers.value,
            buyers = buyers.value,
            arrivals = arrivals.value,
            sales = sales.value,
            allocations = allocations.value,
            farmerPayments = farmerPayments.value,
            buyerPayments = buyerPayments.value,
            expenses = expenses.value,
            cashBankAccounts = cashBankAccounts.value,
            entries = accountingEntries.value
        )
        _lastReconciliation.value = rep
        return rep
    }
}
