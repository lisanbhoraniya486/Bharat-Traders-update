package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.model.AccountingEntry
import com.example.data.model.AllocationStatus
import com.example.data.model.ApmcPaymentMethod
import com.example.data.model.ApmcSale
import com.example.data.model.Arrival
import com.example.data.model.ArrivalDraft
import com.example.data.model.ArrivalStatus
import com.example.data.model.ArrivalWeight
import com.example.data.model.Buyer
import com.example.data.model.BuyerDraft
import com.example.data.model.BuyerPayment
import com.example.data.model.BuyerPaymentAllocationItem
import com.example.data.model.CashBankAccount
import com.example.data.model.CashBankAccountDraft
import com.example.data.model.CommissionRecord
import com.example.data.model.CommissionRuleEntry
import com.example.data.model.CommissionType
import com.example.data.model.Commodity
import com.example.data.model.CommodityDraft
import com.example.data.model.ExpenseKind
import com.example.data.model.ExpenseRecord
import com.example.data.model.Farmer
import com.example.data.model.FarmerDraft
import com.example.data.model.FarmerPayment
import com.example.data.model.FarmerSettlement
import com.example.data.model.JournalLine
import com.example.data.model.SaleAllocation
import com.example.data.model.SaleDraft
import com.example.data.model.WeightUnit
import com.example.data.util.ApmcMath
import com.example.data.util.MoneyUtil
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Full APMC Firestore Repository with 100% schema parity with the Bharat Traders web app
 * (shared named database ai-studio-c14fa11b-4575-431e-9757-be0110eab099).
 *
 * CRITICAL INVARIANTS:
 * - Every list/snapshot query filters by `.whereEqualTo("ownerId", uid)`.
 * - Every read uses `doc.id` fallback when embedded `id` is blank (zero `@DocumentId`).
 * - Farmers, Buyers, and Workers are strictly separate collections.
 * - Financial writes are atomic (Firestore transaction/batch), integer-paise/gram only,
 *   post balanced double-entry accounting_entries, and write immutable auditLogs.
 * - Reversals mark status="reversed" and append reversing journal entries; never delete history.
 */
class ApmcRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth get() = Firebase.auth
    private fun userRoot(uid: String) = db.collection("users").document(uid)
    private fun col(uid: String, name: String) = userRoot(uid).collection(name)

    private fun actorEmail(): String = auth.currentUser?.email ?: ""
    private fun actorUid(): String = auth.currentUser?.uid ?: ""

    private fun requireSignedInUid(expectedUid: String): String {
        val current = auth.currentUser?.uid
        if (current.isNullOrBlank()) {
            throw IllegalStateException("Please sign in with Google before saving changes.")
        }
        if (current != expectedUid) {
            throw IllegalStateException("Signed-in Google account does not match this ledger. Please sign in again.")
        }
        return current
    }

    private suspend inline fun <T> guardWrite(uid: String, path: String, block: () -> T): T {
        requireSignedInUid(uid)
        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val fsErr = generateSequence<Throwable>(e) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr != null) {
                handleFirestoreError(fsErr, OperationType.WRITE, path)
            }
            throw e
        }
    }

    private fun safeCode(prefix: String): String =
        "$prefix-${UUID.randomUUID().toString().replace("-", "").take(6).uppercase()}"

    private fun safeId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(14)}"

    private fun <T> Flow<T>.handleListenError(uid: String, path: String): Flow<T> = catch { error ->
        val fsError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (fsError == null && error is CancellationException) throw error
        val toLog = fsError ?: (error as? Exception)
        if (toLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(toLog, OperationType.LIST, path)
        }
        throw error
    }

    private fun <T> observeList(
        uid: String,
        sub: String,
        clazz: Class<T>,
        assignId: (T, String) -> T,
        sort: (List<T>) -> List<T>
    ): Flow<List<T>> = flow {
        require(uid.isNotBlank())
        emitAll(
            col(uid, sub)
                .whereEqualTo("ownerId", uid)
                .snapshots()
                .map { snap ->
                    sort(
                        snap.documents.mapNotNull { doc ->
                            doc.toObject(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                                ?.let { assignId(it, doc.id) }
                        }
                    )
                }
                .handleListenError(uid, "users/$uid/$sub")
        )
    }

    // --- Real-time Observers (all ownerId-filtered + Kotlin-sorted, no composite index needed) ---

    fun observeFarmers(uid: String): Flow<List<Farmer>> =
        observeList(uid, "farmers", Farmer::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedBy { f -> f.fullName.lowercase() }
        }

    fun observeBuyers(uid: String): Flow<List<Buyer>> =
        observeList(uid, "buyers", Buyer::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedBy { b -> b.businessName.lowercase() }
        }

    fun observeCommodities(uid: String): Flow<List<Commodity>> =
        observeList(uid, "commodities", Commodity::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedBy { c -> c.name.lowercase() }
        }

    fun observeCashBankAccounts(uid: String): Flow<List<CashBankAccount>> =
        observeList(uid, "cash_bank_accounts", CashBankAccount::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedBy { a -> a.name.lowercase() }
        }

    fun observeArrivals(uid: String): Flow<List<Arrival>> =
        observeList(uid, "arrivals", Arrival::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedWith(compareByDescending<Arrival> { a -> a.date }.thenByDescending { a -> a.arrivalCode })
        }

    fun observeArrivalWeights(uid: String): Flow<List<ArrivalWeight>> =
        observeList(uid, "arrival_weights", ArrivalWeight::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedByDescending { w -> w.date }
        }

    fun observeSales(uid: String): Flow<List<ApmcSale>> =
        observeList(uid, "sales", ApmcSale::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedWith(compareByDescending<ApmcSale> { s -> s.date }.thenByDescending { s -> s.saleCode })
        }

    fun observeAllocations(uid: String): Flow<List<SaleAllocation>> =
        observeList(uid, "sale_allocations", SaleAllocation::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedWith(compareByDescending<SaleAllocation> { a -> a.date }.thenByDescending { a -> a.saleCode })
        }

    fun observeFarmerSettlements(uid: String): Flow<List<FarmerSettlement>> =
        observeList(uid, "farmer_settlements", FarmerSettlement::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedByDescending { s -> s.date }
        }

    fun observeFarmerPayments(uid: String): Flow<List<FarmerPayment>> =
        observeList(uid, "farmer_payments", FarmerPayment::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedWith(compareByDescending<FarmerPayment> { p -> p.date }.thenByDescending { p -> p.paymentCode })
        }

    fun observeBuyerPayments(uid: String): Flow<List<BuyerPayment>> =
        observeList(uid, "buyer_payments", BuyerPayment::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedWith(compareByDescending<BuyerPayment> { p -> p.date }.thenByDescending { p -> p.paymentCode })
        }

    fun observeCommissionRecords(uid: String): Flow<List<CommissionRecord>> =
        observeList(uid, "commission_records", CommissionRecord::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedByDescending { c -> c.date }
        }

    fun observeExpenses(uid: String): Flow<List<ExpenseRecord>> =
        observeList(uid, "expenses", ExpenseRecord::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedWith(compareByDescending<ExpenseRecord> { e -> e.date }.thenByDescending { e -> e.expenseCode })
        }

    fun observeAccountingEntries(uid: String): Flow<List<AccountingEntry>> =
        observeList(uid, "accounting_entries", AccountingEntry::class.java, { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }) {
            it.sortedWith(compareByDescending<AccountingEntry> { e -> e.date }.thenByDescending { e -> e.entryCode })
        }

    // --- Audit helper ---

    private fun auditMap(uid: String, action: String, entityType: String, entityId: String, summary: String): Map<String, Any> =
        mapOf(
            "id" to safeId("aud"),
            "ownerId" to uid,
            "action" to action.take(80),
            "entityType" to entityType.take(40),
            "entityId" to entityId.take(128),
            "summary" to summary.take(400),
            "actorUid" to actorUid().ifBlank { uid },
            "actorEmail" to actorEmail(),
            "createdAt" to FieldValue.serverTimestamp()
        )

    private fun journalDocMap(
        uid: String,
        entryId: String,
        entryCode: String,
        date: String,
        refType: String,
        refId: String,
        description: String,
        lines: List<JournalLine>,
        isReversal: Boolean = false,
        reversesEntryId: String = ""
    ): Map<String, Any> {
        val totals = ApmcMath.sumJournalLines(lines)
        check(totals.balanced) { "Accounting journal entry is unbalanced (${totals.totalDebitPaise} != ${totals.totalCreditPaise})." }
        return mapOf(
            "id" to entryId,
            "ownerId" to uid,
            "entryCode" to entryCode,
            "date" to date,
            "refType" to refType,
            "refId" to refId,
            "description" to description.take(300),
            "totalDebitPaise" to totals.totalDebitPaise,
            "totalCreditPaise" to totals.totalCreditPaise,
            "lines" to lines.map {
                mapOf(
                    "accountCode" to it.accountCode,
                    "accountRefId" to it.accountRefId,
                    "partyName" to it.partyName,
                    "debitPaise" to it.debitPaise,
                    "creditPaise" to it.creditPaise,
                    "memo" to it.memo
                )
            },
            "isReversal" to isReversal,
            "reversesEntryId" to reversesEntryId,
            "status" to "posted",
            "createdBy" to actorEmail(),
            "createdAt" to FieldValue.serverTimestamp()
        )
    }

    private fun validateMobile(mobile: String) {
        val clean = mobile.trim()
        if (clean.isNotEmpty() && clean.length !in 7..20) {
            throw IllegalArgumentException("Mobile number must be 7–20 characters or empty.")
        }
    }

    // --- Farmers ---

    suspend fun saveFarmer(uid: String, draft: FarmerDraft): Farmer {
        val name = draft.fullName.trim()
        val village = draft.village.trim()
        require(name.isNotEmpty()) { "Farmer full name is required." }
        require(village.isNotEmpty()) { "Farmer village is required." }
        validateMobile(draft.mobile)

        val isUpdate = !draft.id.isNullOrBlank()
        val id = if (isUpdate) draft.id!! else safeId("frm")
        val ref = col(uid, "farmers").document(id)

        return guardWrite(uid, "users/$uid/farmers/$id") {
            if (isUpdate) {
            val updates = mapOf(
                "fullName" to name.take(120),
                "fatherName" to draft.fatherName.trim().take(120),
                "village" to village.take(100),
                "mobile" to draft.mobile.trim().take(20),
                "address" to draft.address.trim().take(240),
                "bankName" to draft.bankName.trim().take(100),
                "bankAccountNumber" to draft.bankAccountNumber.trim().take(40),
                "bankIfsc" to draft.bankIfsc.trim().take(20),
                "notes" to draft.notes.trim().take(600),
                "status" to draft.status.ifBlank { "active" },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.update(ref, updates)
            val aud = auditMap(uid, "farmer_updated", "farmer", id, "Updated farmer $name ($village)")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
            val snap = ref.get().await()
            return snap.toObject(Farmer::class.java)?.let { if (it.id.isBlank()) it.copy(id = snap.id) else it }
                ?: throw IllegalStateException("Farmer verification read failed after update.")
        } else {
            val code = safeCode("FRM")
            val data = mapOf(
                "id" to id,
                "ownerId" to uid,
                "farmerCode" to code,
                "fullName" to name.take(120),
                "fatherName" to draft.fatherName.trim().take(120),
                "village" to village.take(100),
                "mobile" to draft.mobile.trim().take(20),
                "address" to draft.address.trim().take(240),
                "bankName" to draft.bankName.trim().take(100),
                "bankAccountNumber" to draft.bankAccountNumber.trim().take(40),
                "bankIfsc" to draft.bankIfsc.trim().take(20),
                "notes" to draft.notes.trim().take(600),
                "totalArrivedGrams" to 0L,
                "totalSoldGrams" to 0L,
                "totalGrossSalePaise" to 0L,
                "totalCommissionPaise" to 0L,
                "totalDeductionsPaise" to 0L,
                "totalPayablePaise" to 0L,
                "totalPaidPaise" to 0L,
                "outstandingPayablePaise" to 0L,
                "arrivalCount" to 0L,
                "saleCount" to 0L,
                "paymentCount" to 0L,
                "status" to "active",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.set(ref, data)
            val aud = auditMap(uid, "farmer_created", "farmer", id, "Created farmer $name ($code, $village)")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
            val snap = ref.get().await()
            check(snap.exists()) { "Farmer creation could not be verified in Firestore." }
            snap.toObject(Farmer::class.java)?.let { if (it.id.isBlank()) it.copy(id = snap.id) else it }
                ?: Farmer(id = id, ownerId = uid, farmerCode = code, fullName = name, village = village, mobile = draft.mobile.trim())
            }
        }
    }

    suspend fun toggleFarmerStatus(uid: String, farmer: Farmer, targetStatus: String) {
        val status = if (targetStatus == "inactive") "inactive" else "active"
        guardWrite(uid, "users/$uid/farmers/${farmer.id}") {
            val batch = db.batch()
            batch.update(col(uid, "farmers").document(farmer.id), mapOf("status" to status, "updatedAt" to FieldValue.serverTimestamp()))
            val aud = auditMap(uid, "farmer_status_changed", "farmer", farmer.id, "Marked farmer ${farmer.fullName} as $status")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
        }
    }

    // --- Buyers ---

    suspend fun saveBuyer(uid: String, draft: BuyerDraft): Buyer {
        val bName = draft.businessName.trim()
        val village = draft.village.trim()
        require(bName.isNotEmpty()) { "Buyer business name is required." }
        require(village.isNotEmpty()) { "Buyer village/city is required." }
        validateMobile(draft.mobile)
        val ownerName = draft.ownerName.trim().ifBlank { bName }

        val isUpdate = !draft.id.isNullOrBlank()
        val id = if (isUpdate) draft.id!! else safeId("buy")
        val ref = col(uid, "buyers").document(id)

        return guardWrite(uid, "users/$uid/buyers/$id") {
            if (isUpdate) {
            val updates = mapOf(
                "businessName" to bName.take(140),
                "ownerName" to ownerName.take(120),
                "mobile" to draft.mobile.trim().take(20),
                "address" to draft.address.trim().take(240),
                "village" to village.take(100),
                "gstin" to draft.gstin.trim().uppercase().take(20),
                "notes" to draft.notes.trim().take(600),
                "status" to draft.status.ifBlank { "active" },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.update(ref, updates)
            val aud = auditMap(uid, "buyer_updated", "buyer", id, "Updated buyer $bName ($village)")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
            val snap = ref.get().await()
            return snap.toObject(Buyer::class.java)?.let { if (it.id.isBlank()) it.copy(id = snap.id) else it }
                ?: throw IllegalStateException("Buyer verification read failed after update.")
        } else {
            val code = safeCode("BUY")
            val data = mapOf(
                "id" to id,
                "ownerId" to uid,
                "buyerCode" to code,
                "businessName" to bName.take(140),
                "ownerName" to ownerName.take(120),
                "mobile" to draft.mobile.trim().take(20),
                "address" to draft.address.trim().take(240),
                "village" to village.take(100),
                "gstin" to draft.gstin.trim().uppercase().take(20),
                "notes" to draft.notes.trim().take(600),
                "totalPurchasedGrams" to 0L,
                "totalPurchasePaise" to 0L,
                "totalReceivedPaise" to 0L,
                "outstandingReceivablePaise" to 0L,
                "purchaseCount" to 0L,
                "paymentCount" to 0L,
                "status" to "active",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.set(ref, data)
            val aud = auditMap(uid, "buyer_created", "buyer", id, "Created buyer $bName ($code, $village)")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
            val snap = ref.get().await()
            check(snap.exists()) { "Buyer creation could not be verified in Firestore." }
            snap.toObject(Buyer::class.java)?.let { if (it.id.isBlank()) it.copy(id = snap.id) else it }
                ?: Buyer(id = id, ownerId = uid, buyerCode = code, businessName = bName, ownerName = ownerName, village = village)
            }
        }
    }

    suspend fun toggleBuyerStatus(uid: String, buyer: Buyer, targetStatus: String) {
        val status = if (targetStatus == "inactive") "inactive" else "active"
        guardWrite(uid, "users/$uid/buyers/${buyer.id}") {
            val batch = db.batch()
            batch.update(col(uid, "buyers").document(buyer.id), mapOf("status" to status, "updatedAt" to FieldValue.serverTimestamp()))
            val aud = auditMap(uid, "buyer_status_changed", "buyer", buyer.id, "Marked buyer ${buyer.businessName} as $status")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
        }
    }

    // --- Commodities (with effective-dated commission history) ---

    suspend fun saveCommodity(uid: String, draft: CommodityDraft, existing: Commodity? = null): Commodity {
        val name = draft.name.trim()
        require(name.isNotEmpty()) { "Commodity name is required." }
        val effDate = draft.effectiveFrom.ifBlank { MoneyUtil.todayISO() }
        val rateBps = if (draft.commissionType == CommissionType.PERCENT) {
            ApmcMath.parsePercentToBps(draft.commissionPercent)
                ?: throw IllegalArgumentException("Commission percentage must be between 0% and 50% (max 2 decimals).")
        } else 0L
        val fixedPaise = if (draft.commissionType != CommissionType.PERCENT) {
            MoneyUtil.parseRupeesToPaise(draft.commissionFixed.ifBlank { "0" })?.coerceAtLeast(0L)
                ?: throw IllegalArgumentException("Enter a valid fixed commission amount in INR.")
        } else 0L

        val id = existing?.id?.takeIf { it.isNotBlank() } ?: draft.id?.takeIf { it.isNotBlank() } ?: safeId("cmd")
        val codeRaw = draft.code.trim().uppercase().replace(Regex("[^A-Z0-9-]"), "")
        val code = if (codeRaw.length in 2..24) codeRaw else safeCode("CMD")
        val newEntry = mapOf(
            "effectiveFrom" to effDate,
            "commissionType" to draft.commissionType.value,
            "rateBps" to rateBps,
            "fixedPaise" to fixedPaise,
            "note" to draft.note.trim().take(180)
        )
        val mergedHistory = (existing?.commissionHistory ?: emptyList())
            .filterNot { it.effectiveFrom == effDate }
            .map {
                mapOf(
                    "effectiveFrom" to it.effectiveFrom,
                    "commissionType" to it.commissionType,
                    "rateBps" to it.rateBps,
                    "fixedPaise" to it.fixedPaise,
                    "note" to it.note
                )
            } + newEntry
        val trimmedHistory = mergedHistory.sortedByDescending { it["effectiveFrom"] as String }.take(30)

        val ref = col(uid, "commodities").document(id)
        return guardWrite(uid, "users/$uid/commodities/$id") {
            val batch = db.batch()
            if (existing != null) {
                batch.update(
                    ref, mapOf(
                        "name" to name.take(100),
                        "defaultUnit" to draft.defaultUnit.value,
                        "commissionType" to draft.commissionType.value,
                        "commissionRateBps" to rateBps,
                        "commissionFixedPaise" to fixedPaise,
                        "effectiveFrom" to effDate,
                        "commissionHistory" to trimmedHistory,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    ref, mapOf(
                        "id" to id,
                        "ownerId" to uid,
                        "code" to code,
                        "name" to name.take(100),
                        "defaultUnit" to draft.defaultUnit.value,
                        "commissionType" to draft.commissionType.value,
                        "commissionRateBps" to rateBps,
                        "commissionFixedPaise" to fixedPaise,
                        "effectiveFrom" to effDate,
                        "commissionHistory" to trimmedHistory,
                        "status" to "active",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            val aud = auditMap(
                uid,
                if (existing != null) "commodity_updated" else "commodity_created",
                "commodity", id,
                "${if (existing != null) "Updated" else "Created"} commodity $name (${draft.commissionType.value})"
            )
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
            val snap = ref.get().await()
            check(snap.exists()) { "Commodity creation could not be verified." }
            snap.toObject(Commodity::class.java)?.let { if (it.id.isBlank()) it.copy(id = snap.id) else it }
                ?: Commodity(id = id, ownerId = uid, code = code, name = name, defaultUnit = draft.defaultUnit.value)
        }
    }

    // --- Cash / Bank / UPI Accounts ---

    suspend fun saveCashBankAccount(uid: String, draft: CashBankAccountDraft): CashBankAccount {
        val name = draft.name.trim()
        require(name.isNotEmpty()) { "Account name is required." }
        val openingPaise = MoneyUtil.parseRupeesToPaise(draft.openingBalance.ifBlank { "0" })
            ?: throw IllegalArgumentException("Enter a valid opening balance.")
        val isUpdate = !draft.id.isNullOrBlank()
        val id = if (isUpdate) draft.id!! else safeId("acc")
        val codeRaw = draft.accountCode.trim().uppercase().replace(Regex("[^A-Z0-9-]"), "")
        val code = if (codeRaw.length in 2..24) codeRaw else safeCode("ACC")
        val ref = col(uid, "cash_bank_accounts").document(id)

        return guardWrite(uid, "users/$uid/cash_bank_accounts/$id") {
            val batch = db.batch()
            if (isUpdate) {
                batch.update(
                    ref, mapOf(
                        "name" to name.take(100),
                        "accountType" to draft.accountType.value,
                        "accountNumber" to draft.accountNumber.trim().take(40),
                        "ifsc" to draft.ifsc.trim().uppercase().take(20),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    ref, mapOf(
                        "id" to id,
                        "ownerId" to uid,
                        "accountCode" to code,
                        "name" to name.take(100),
                        "accountType" to draft.accountType.value,
                        "accountNumber" to draft.accountNumber.trim().take(40),
                        "ifsc" to draft.ifsc.trim().uppercase().take(20),
                        "openingBalancePaise" to openingPaise,
                        "currentBalancePaise" to openingPaise,
                        "status" to "active",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            val aud = auditMap(uid, if (isUpdate) "account_updated" else "account_created", "cash_bank_account", id, "${if (isUpdate) "Updated" else "Created"} account $name (${draft.accountType.value})")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
            val snap = ref.get().await()
            check(snap.exists()) { "Account verification failed in Firestore." }
            snap.toObject(CashBankAccount::class.java)?.let { if (it.id.isBlank()) it.copy(id = snap.id) else it }
                ?: CashBankAccount(id = id, ownerId = uid, accountCode = code, name = name, accountType = draft.accountType.value, openingBalancePaise = openingPaise, currentBalancePaise = openingPaise)
        }
    }

    suspend fun toggleAccountStatus(uid: String, account: CashBankAccount, targetStatus: String) {
        val status = if (targetStatus == "inactive") "inactive" else "active"
        guardWrite(uid, "users/$uid/cash_bank_accounts/${account.id}") {
            val batch = db.batch()
            batch.update(col(uid, "cash_bank_accounts").document(account.id), mapOf("status" to status, "updatedAt" to FieldValue.serverTimestamp()))
            val aud = auditMap(uid, "account_status_changed", "cash_bank_account", account.id, "Marked account ${account.name} as $status")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
        }
    }

    // --- Arrivals & Weighments ---

    suspend fun recordArrival(uid: String, draft: ArrivalDraft): Arrival {
        require(draft.farmerId.isNotBlank()) { "Select a farmer." }
        require(draft.commodityId.isNotBlank()) { "Select a commodity." }
        val gross = ApmcMath.parseWeightToGrams(draft.grossWeight, draft.unit)
            ?: throw IllegalArgumentException("Enter a valid gross weight.")
        require(gross > 0L) { "Gross weight must be greater than zero." }
        val ded = ApmcMath.parseWeightToGrams(draft.deductionWeight.ifBlank { "0" }, draft.unit)
            ?: throw IllegalArgumentException("Enter a valid deduction weight.")
        require(ded in 0L until gross) { "Deduction weight must be less than gross weight." }
        val bags = draft.bagCount.trim().toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        val net = gross - ded
        val date = draft.date.ifBlank { MoneyUtil.todayISO() }

        val arrivalId = safeId("arr")
        val arrivalCode = safeCode("ARR")
        val weightId = safeId("wgt")
        val farmerRef = col(uid, "farmers").document(draft.farmerId)
        val commRef = col(uid, "commodities").document(draft.commodityId)
        val arrRef = col(uid, "arrivals").document(arrivalId)
        val wgtRef = col(uid, "arrival_weights").document(weightId)

        var createdFarmerName = ""
        var createdCommName = ""
        guardWrite(uid, "users/$uid/arrivals/$arrivalId") {
            db.runTransaction { tx ->
                val fSnap = tx.get(farmerRef)
                val cSnap = tx.get(commRef)
                check(fSnap.exists()) { "Selected farmer no longer exists." }
                check(cSnap.exists()) { "Selected commodity no longer exists." }
                val farmer = fSnap.toObject(Farmer::class.java)!!.let { if (it.id.isBlank()) it.copy(id = fSnap.id) else it }
                val comm = cSnap.toObject(Commodity::class.java)!!.let { if (it.id.isBlank()) it.copy(id = cSnap.id) else it }
                check(farmer.farmerCode.length >= 2) { "Selected farmer profile is missing a farmer code." }
                createdFarmerName = farmer.fullName
                createdCommName = comm.name

            tx.set(
                arrRef, mapOf(
                    "id" to arrivalId,
                    "ownerId" to uid,
                    "arrivalCode" to arrivalCode,
                    "farmerId" to draft.farmerId,
                    "farmerCode" to farmer.farmerCode,
                    "farmerName" to farmer.fullName,
                    "farmerVillage" to farmer.village,
                    "commodityId" to draft.commodityId,
                    "commodityName" to comm.name,
                    "variety" to draft.variety.trim().take(80),
                    "date" to date,
                    "unit" to draft.unit.value,
                    "bagCount" to bags,
                    "grossWeightGrams" to gross,
                    "deductionGrams" to ded,
                    "netWeightGrams" to net,
                    "soldWeightGrams" to 0L,
                    "reservedWeightGrams" to 0L,
                    "remainingWeightGrams" to net,
                    "qualityGrade" to draft.qualityGrade.trim().take(60),
                    "vehicleNumber" to draft.vehicleNumber.trim().take(40),
                    "weighmentNote" to draft.weighmentNote.trim().take(240),
                    "notes" to draft.notes.trim().take(600),
                    "status" to ArrivalStatus.OPEN.value,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            tx.set(
                wgtRef, mapOf(
                    "id" to weightId,
                    "ownerId" to uid,
                    "arrivalId" to arrivalId,
                    "date" to date,
                    "bagCount" to bags,
                    "grossWeightGrams" to gross,
                    "deductionGrams" to ded,
                    "netWeightGrams" to net,
                    "slipNumber" to "SLIP-1",
                    "notes" to draft.weighmentNote.trim().take(300),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            tx.update(
                farmerRef, mapOf(
                    "totalArrivedGrams" to (farmer.totalArrivedGrams + net),
                    "arrivalCount" to (farmer.arrivalCount + 1L),
                    "lastActivityDate" to maxOf(farmer.lastActivityDate, date),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val aud = auditMap(uid, "arrival_created", "arrival", arrivalId, "Arrival $arrivalCode: ${ApmcMath.formatWeight(net, draft.unit)} ${comm.name} from ${farmer.fullName}")
            tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            }.await()
        }

        return Arrival(
            id = arrivalId,
            ownerId = uid,
            arrivalCode = arrivalCode,
            farmerId = draft.farmerId,
            farmerName = createdFarmerName,
            commodityId = draft.commodityId,
            commodityName = createdCommName,
            date = date,
            unit = draft.unit.value,
            bagCount = bags,
            grossWeightGrams = gross,
            deductionGrams = ded,
            netWeightGrams = net,
            remainingWeightGrams = net,
            status = ArrivalStatus.OPEN.value
        )
    }

    suspend fun addArrivalWeighment(
        uid: String,
        arrival: Arrival,
        grossStr: String,
        dedStr: String,
        bagCount: Long,
        slipNumber: String,
        notes: String
    ) {
        val unit = arrival.unitEnum
        val addGross = ApmcMath.parseWeightToGrams(grossStr, unit)
            ?: throw IllegalArgumentException("Invalid weighment gross weight.")
        val addDed = ApmcMath.parseWeightToGrams(dedStr.ifBlank { "0" }, unit)
            ?: throw IllegalArgumentException("Invalid deduction weight.")
        require(addGross > 0L && addDed in 0L until addGross) { "Deduction must be less than gross weight." }
        val addNet = addGross - addDed
        val date = MoneyUtil.todayISO()
        val weightId = safeId("wgt")

        guardWrite(uid, "users/$uid/arrivals/${arrival.id}") {
            db.runTransaction { tx ->
                val arrRef = col(uid, "arrivals").document(arrival.id)
                val fRef = col(uid, "farmers").document(arrival.farmerId)
                val aSnap = tx.get(arrRef)
                val fSnap = tx.get(fRef)
                check(aSnap.exists() && fSnap.exists()) { "Arrival or farmer not found." }
                val liveArr = aSnap.toObject(Arrival::class.java)!!
                val liveFarmer = fSnap.toObject(Farmer::class.java)!!
                check(liveArr.status != ArrivalStatus.CLOSED.value) { "Cannot add weighment to a closed arrival." }

                val newGross = liveArr.grossWeightGrams + addGross
                val newDed = liveArr.deductionGrams + addDed
                val newNet = newGross - newDed
                val newRem = newNet - liveArr.soldWeightGrams - liveArr.reservedWeightGrams
                val newStatus = if (liveArr.soldWeightGrams > 0L) ArrivalStatus.PARTIAL.value else ArrivalStatus.OPEN.value

                tx.set(
                    col(uid, "arrival_weights").document(weightId), mapOf(
                        "id" to weightId,
                        "ownerId" to uid,
                        "arrivalId" to arrival.id,
                        "date" to date,
                        "bagCount" to bagCount.coerceAtLeast(0L),
                        "grossWeightGrams" to addGross,
                        "deductionGrams" to addDed,
                        "netWeightGrams" to addNet,
                        "slipNumber" to slipNumber.trim().take(40),
                        "notes" to notes.trim().take(300),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.update(
                    arrRef, mapOf(
                        "bagCount" to (liveArr.bagCount + bagCount.coerceAtLeast(0L)),
                        "grossWeightGrams" to newGross,
                        "deductionGrams" to newDed,
                        "netWeightGrams" to newNet,
                        "remainingWeightGrams" to newRem,
                        "status" to newStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.update(
                    fRef, mapOf(
                        "totalArrivedGrams" to (liveFarmer.totalArrivedGrams + addNet),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                val aud = auditMap(uid, "arrival_weighment_added", "arrival", arrival.id, "Added ${ApmcMath.formatWeight(addNet, unit)} weighment to ${liveArr.arrivalCode}")
                tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            }.await()
        }
    }

    suspend fun closeArrivalManually(uid: String, arrival: Arrival) {
        guardWrite(uid, "users/$uid/arrivals/${arrival.id}") {
            val batch = db.batch()
            batch.update(col(uid, "arrivals").document(arrival.id), mapOf("status" to ArrivalStatus.CLOSED.value, "updatedAt" to FieldValue.serverTimestamp()))
            val aud = auditMap(uid, "arrival_closed", "arrival", arrival.id, "Closed arrival ${arrival.arrivalCode}")
            batch.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            batch.commit().await()
        }
    }

    // --- Atomic Sale + Multi-Buyer Allocations + Settlement + Commission + Balanced Journal ---

    suspend fun recordSale(uid: String, draft: SaleDraft): ApmcSale {
        require(draft.arrivalId.isNotBlank()) { "Select an arrival lot." }
        require(draft.allocations.isNotEmpty()) { "Add at least one buyer allocation." }
        val date = draft.date.ifBlank { MoneyUtil.todayISO() }
        val idempKey = draft.idempotencyKey.ifBlank { safeId("idemp") }
        requireSignedInUid(uid)

        // Idempotency check
        val dupSnap = col(uid, "sales")
            .whereEqualTo("ownerId", uid)
            .whereEqualTo("idempotencyKey", idempKey)
            .get().await()
        if (!dupSnap.isEmpty) {
            val d = dupSnap.documents.first()
            return d.toObject(ApmcSale::class.java)?.let { if (it.id.isBlank()) it.copy(id = d.id) else it }
                ?: throw IllegalStateException("Sale already recorded.")
        }

        val otherDedPaise = MoneyUtil.parseRupeesToPaise(draft.otherDeductions.ifBlank { "0" })?.coerceAtLeast(0L)
            ?: throw IllegalArgumentException("Invalid other deductions amount.")

        data class PreparedAlloc(
            val buyerId: String,
            val qtyGrams: Long,
            val ratePaise: Long,
            val grossPaise: Long,
            val dueDate: String
        )

        val prepared = draft.allocations.map { a ->
            require(a.buyerId.isNotBlank()) { "Every allocation must select a buyer." }
            val q = ApmcMath.parseWeightToGrams(a.quantity, draft.unit)
                ?: throw IllegalArgumentException("Enter valid quantity for buyer allocation.")
            val r = MoneyUtil.parseRupeesToPaise(a.rate)
                ?: throw IllegalArgumentException("Enter valid rate per ${draft.unit.shortLabel}.")
            require(q > 0L && r > 0L) { "Allocation quantity and rate must be greater than zero." }
            val gross = ApmcMath.computeLineGrossPaise(q, r, draft.unit)
            require(gross > 0L) { "Computed line amount must be greater than zero." }
            PreparedAlloc(a.buyerId, q, r, gross, a.dueDate.ifBlank { ApmcMath.addDaysToISO(date, 7) })
        }

        val totalQtyGrams = prepared.sumOf { it.qtyGrams }
        val grossSalePaise = prepared.sumOf { it.grossPaise }

        val saleId = safeId("sal")
        val saleCode = safeCode("SAL")
        val settlementId = safeId("stl")
        val commRecordId = safeId("com")
        val entryId = safeId("jrn")
        val entryCode = safeCode("JRN")

        lateinit var resultSale: ApmcSale

        guardWrite(uid, "users/$uid/sales/$saleId") {
            db.runTransaction { tx ->
            val arrRef = col(uid, "arrivals").document(draft.arrivalId)
            val arrSnap = tx.get(arrRef)
            check(arrSnap.exists()) { "Selected arrival no longer exists." }
            val arr = arrSnap.toObject(Arrival::class.java)!!
            check(arr.status != ArrivalStatus.CLOSED.value) { "Cannot sell from a closed arrival." }
            check(totalQtyGrams <= arr.remainingWeightGrams) {
                "Sale weight (${ApmcMath.formatWeight(totalQtyGrams, draft.unit)}) exceeds remaining stock (${ApmcMath.formatWeight(arr.remainingWeightGrams, draft.unit)})."
            }

            val farmerRef = col(uid, "farmers").document(arr.farmerId)
            val commRef = col(uid, "commodities").document(arr.commodityId)
            val farmerSnap = tx.get(farmerRef)
            val commSnap = tx.get(commRef)
            check(farmerSnap.exists() && commSnap.exists()) { "Farmer or commodity not found." }
            val farmer = farmerSnap.toObject(Farmer::class.java)!!
            val comm = commSnap.toObject(Commodity::class.java)!!

            val uniqueBuyerIds = prepared.map { it.buyerId }.distinct()
            val buyerSnaps = uniqueBuyerIds.associateWith { bId ->
                val snap = tx.get(col(uid, "buyers").document(bId))
                check(snap.exists()) { "Selected buyer no longer exists." }
                snap.toObject(Buyer::class.java)!!.let { if (it.id.isBlank()) it.copy(id = snap.id) else it }
            }

            val resolvedRule = ApmcMath.resolveCommissionRuleForDate(comm, date)
            val computedComm = ApmcMath.computeCommissionPaise(
                grossSalePaise = grossSalePaise,
                totalWeightGrams = totalQtyGrams,
                unit = draft.unit,
                commissionType = resolvedRule.commissionType,
                rateBps = resolvedRule.rateBps,
                fixedPaise = resolvedRule.fixedPaise
            )
            val finalComm = if (draft.overrideCommission) {
                require(draft.overrideReason.trim().isNotEmpty()) { "Override reason is required when overriding commission." }
                val ov = MoneyUtil.parseRupeesToPaise(draft.overrideCommissionAmount)
                    ?: throw IllegalArgumentException("Invalid override commission amount.")
                ov.coerceIn(0L, grossSalePaise)
            } else computedComm

            check(finalComm + otherDedPaise <= grossSalePaise) {
                "Commission + deductions exceed gross sale amount."
            }
            val netFarmerPayable = grossSalePaise - finalComm - otherDedPaise

            // Write sale
            tx.set(
                col(uid, "sales").document(saleId), mapOf(
                    "id" to saleId,
                    "ownerId" to uid,
                    "saleCode" to saleCode,
                    "arrivalId" to draft.arrivalId,
                    "arrivalCode" to arr.arrivalCode,
                    "farmerId" to arr.farmerId,
                    "farmerCode" to farmer.farmerCode,
                    "farmerName" to farmer.fullName,
                    "commodityId" to arr.commodityId,
                    "commodityName" to comm.name,
                    "date" to date,
                    "unit" to draft.unit.value,
                    "totalWeightGrams" to totalQtyGrams,
                    "grossSalePaise" to grossSalePaise,
                    "commissionType" to resolvedRule.commissionType.value,
                    "commissionRateBps" to resolvedRule.rateBps,
                    "commissionFixedPaise" to resolvedRule.fixedPaise,
                    "commissionPaise" to finalComm,
                    "commissionOverridden" to draft.overrideCommission,
                    "overrideReason" to draft.overrideReason.trim().take(240),
                    "otherDeductionsPaise" to otherDedPaise,
                    "otherDeductionsNote" to draft.otherDeductionsNote.trim().take(240),
                    "netFarmerPayablePaise" to netFarmerPayable,
                    "allocationCount" to prepared.size.toLong(),
                    "notes" to draft.notes.trim().take(500),
                    "status" to "active",
                    "idempotencyKey" to idempKey,
                    "createdBy" to actorEmail(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // Write buyer allocations + accumulate buyer updates
            val buyerDeltaGrams = mutableMapOf<String, Long>()
            val buyerDeltaPaise = mutableMapOf<String, Long>()
            val journalAllocs = mutableListOf<ApmcMath.SaleJournalAlloc>()

            for (pa in prepared) {
                val b = buyerSnaps.getValue(pa.buyerId)
                val allocId = safeId("alc")
                tx.set(
                    col(uid, "sale_allocations").document(allocId), mapOf(
                        "id" to allocId,
                        "ownerId" to uid,
                        "saleId" to saleId,
                        "saleCode" to saleCode,
                        "arrivalId" to draft.arrivalId,
                        "farmerId" to arr.farmerId,
                        "farmerName" to farmer.fullName,
                        "buyerId" to b.id,
                        "buyerCode" to b.buyerCode,
                        "buyerBusinessName" to b.businessName,
                        "commodityId" to arr.commodityId,
                        "commodityName" to comm.name,
                        "date" to date,
                        "dueDate" to pa.dueDate,
                        "unit" to draft.unit.value,
                        "quantityGrams" to pa.qtyGrams,
                        "ratePaisePerUnit" to pa.ratePaise,
                        "grossAmountPaise" to pa.grossPaise,
                        "collectedPaise" to 0L,
                        "outstandingPaise" to pa.grossPaise,
                        "status" to AllocationStatus.OPEN.value,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                buyerDeltaGrams[b.id] = (buyerDeltaGrams[b.id] ?: 0L) + pa.qtyGrams
                buyerDeltaPaise[b.id] = (buyerDeltaPaise[b.id] ?: 0L) + pa.grossPaise
                journalAllocs.add(ApmcMath.SaleJournalAlloc(b.id, b.businessName, pa.grossPaise))
            }

            // Update buyers
            for (bId in uniqueBuyerIds) {
                val b = buyerSnaps.getValue(bId)
                val newPurchasePaise = b.totalPurchasePaise + (buyerDeltaPaise[bId] ?: 0L)
                tx.update(
                    col(uid, "buyers").document(bId), mapOf(
                        "totalPurchasedGrams" to (b.totalPurchasedGrams + (buyerDeltaGrams[bId] ?: 0L)),
                        "totalPurchasePaise" to newPurchasePaise,
                        "outstandingReceivablePaise" to (newPurchasePaise - b.totalReceivedPaise),
                        "purchaseCount" to (b.purchaseCount + 1L),
                        "lastActivityDate" to maxOf(b.lastActivityDate, date),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            // Update arrival stock
            val newSold = arr.soldWeightGrams + totalQtyGrams
            val newRem = arr.netWeightGrams - newSold - arr.reservedWeightGrams
            val newArrStatus = if (newRem == 0L) ArrivalStatus.SOLD.value else ArrivalStatus.PARTIAL.value
            tx.update(
                arrRef, mapOf(
                    "soldWeightGrams" to newSold,
                    "remainingWeightGrams" to newRem,
                    "status" to newArrStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // Update farmer aggregates
            val newPayableTotal = farmer.totalPayablePaise + netFarmerPayable
            tx.update(
                farmerRef, mapOf(
                    "totalSoldGrams" to (farmer.totalSoldGrams + totalQtyGrams),
                    "totalGrossSalePaise" to (farmer.totalGrossSalePaise + grossSalePaise),
                    "totalCommissionPaise" to (farmer.totalCommissionPaise + finalComm),
                    "totalDeductionsPaise" to (farmer.totalDeductionsPaise + otherDedPaise),
                    "totalPayablePaise" to newPayableTotal,
                    "outstandingPayablePaise" to (newPayableTotal - farmer.totalPaidPaise),
                    "saleCount" to (farmer.saleCount + 1L),
                    "lastActivityDate" to maxOf(farmer.lastActivityDate, date),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // Farmer settlement
            tx.set(
                col(uid, "farmer_settlements").document(settlementId), mapOf(
                    "id" to settlementId,
                    "ownerId" to uid,
                    "settlementCode" to safeCode("STL"),
                    "saleId" to saleId,
                    "saleCode" to saleCode,
                    "arrivalId" to draft.arrivalId,
                    "farmerId" to arr.farmerId,
                    "farmerCode" to farmer.farmerCode,
                    "farmerName" to farmer.fullName,
                    "commodityName" to comm.name,
                    "date" to date,
                    "grossSalePaise" to grossSalePaise,
                    "commissionPaise" to finalComm,
                    "otherDeductionsPaise" to otherDedPaise,
                    "netPayablePaise" to netFarmerPayable,
                    "status" to "active",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // Commission record
            tx.set(
                col(uid, "commission_records").document(commRecordId), mapOf(
                    "id" to commRecordId,
                    "ownerId" to uid,
                    "saleId" to saleId,
                    "saleCode" to saleCode,
                    "arrivalId" to draft.arrivalId,
                    "farmerId" to arr.farmerId,
                    "farmerName" to farmer.fullName,
                    "commodityId" to arr.commodityId,
                    "commodityName" to comm.name,
                    "date" to date,
                    "grossSalePaise" to grossSalePaise,
                    "commissionType" to resolvedRule.commissionType.value,
                    "commissionRateBps" to resolvedRule.rateBps,
                    "commissionFixedPaise" to resolvedRule.fixedPaise,
                    "commissionPaise" to finalComm,
                    "overridden" to draft.overrideCommission,
                    "overrideReason" to draft.overrideReason.trim().take(240),
                    "status" to "active",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // Balanced Double-Entry Journal
            val lines = ApmcMath.buildSaleJournalLines(
                saleCode = saleCode,
                farmerId = farmer.id,
                farmerName = farmer.fullName,
                commissionPaise = finalComm,
                otherDeductionsPaise = otherDedPaise,
                otherDeductionsNote = draft.otherDeductionsNote,
                netFarmerPayablePaise = netFarmerPayable,
                allocations = journalAllocs
            )
            tx.set(
                col(uid, "accounting_entries").document(entryId),
                journalDocMap(uid, entryId, entryCode, date, "sale", saleId, "Sale $saleCode (${comm.name})", lines)
            )

            val aud = auditMap(uid, "sale_created", "sale", saleId, "Sale $saleCode: ${MoneyUtil.formatINR(grossSalePaise)} (${prepared.size} buyer(s)), Comm ${MoneyUtil.formatINR(finalComm)}")
            tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)

            resultSale = ApmcSale(
                id = saleId,
                ownerId = uid,
                saleCode = saleCode,
                arrivalId = draft.arrivalId,
                arrivalCode = arr.arrivalCode,
                farmerId = farmer.id,
                farmerCode = farmer.farmerCode,
                farmerName = farmer.fullName,
                commodityId = comm.id,
                commodityName = comm.name,
                date = date,
                unit = draft.unit.value,
                totalWeightGrams = totalQtyGrams,
                grossSalePaise = grossSalePaise,
                commissionPaise = finalComm,
                otherDeductionsPaise = otherDedPaise,
                netFarmerPayablePaise = netFarmerPayable,
                allocationCount = prepared.size.toLong(),
                status = "active"
            )
            }.await()
        }

        return resultSale
    }

    suspend fun reverseSale(uid: String, sale: ApmcSale, reason: String, restoreStock: Boolean = true) {
        val cleanReason = reason.trim().ifBlank { "Reversed by owner" }.take(240)
        // Fetch related docs outside transaction (queries aren't allowed inside client Firestore transactions)
        val allocDocs = col(uid, "sale_allocations").whereEqualTo("ownerId", uid).whereEqualTo("saleId", sale.id).get().await().documents
        val settleDocs = col(uid, "farmer_settlements").whereEqualTo("ownerId", uid).whereEqualTo("saleId", sale.id).get().await().documents
        val commDocs = col(uid, "commission_records").whereEqualTo("ownerId", uid).whereEqualTo("saleId", sale.id).get().await().documents
        val jrnDocs = col(uid, "accounting_entries").whereEqualTo("ownerId", uid).whereEqualTo("refId", sale.id).get().await().documents

        val allocObjs = allocDocs.mapNotNull { it.toObject(SaleAllocation::class.java)?.copy(id = it.id) }
        check(allocObjs.all { it.collectedPaise == 0L }) {
            "Cannot reverse sale ${sale.saleCode} while buyer payments are allocated to its invoices. Reverse buyer payments first."
        }

        val today = MoneyUtil.todayISO()
        guardWrite(uid, "users/$uid/sales/${sale.id}") {
            db.runTransaction { tx ->
            val saleRef = col(uid, "sales").document(sale.id)
            val arrRef = col(uid, "arrivals").document(sale.arrivalId)
            val farmerRef = col(uid, "farmers").document(sale.farmerId)
            val saleSnap = tx.get(saleRef)
            val arrSnap = tx.get(arrRef)
            val farmerSnap = tx.get(farmerRef)
            check(saleSnap.exists() && arrSnap.exists() && farmerSnap.exists()) { "Linked sale/arrival/farmer not found." }
            val liveSale = saleSnap.toObject(ApmcSale::class.java)!!
            check(!liveSale.isReversed) { "Sale ${sale.saleCode} is already reversed." }
            val liveArr = arrSnap.toObject(Arrival::class.java)!!
            val liveFarmer = farmerSnap.toObject(Farmer::class.java)!!

            val buyerIds = allocObjs.map { it.buyerId }.distinct()
            val buyerSnaps = buyerIds.associateWith { bId -> tx.get(col(uid, "buyers").document(bId)).toObject(Buyer::class.java)!! }

            tx.update(saleRef, mapOf("status" to "reversed", "reversalReason" to cleanReason, "stockRestoredOnReversal" to restoreStock, "updatedAt" to FieldValue.serverTimestamp()))
            for (d in allocDocs) {
                tx.update(d.reference, mapOf("status" to "reversed", "outstandingPaise" to 0L, "updatedAt" to FieldValue.serverTimestamp()))
            }
            for (d in settleDocs) {
                tx.update(d.reference, mapOf("status" to "reversed", "updatedAt" to FieldValue.serverTimestamp()))
            }
            for (d in commDocs) {
                tx.update(d.reference, mapOf("status" to "reversed", "updatedAt" to FieldValue.serverTimestamp()))
            }

            if (restoreStock) {
                val newSold = (liveArr.soldWeightGrams - liveSale.totalWeightGrams).coerceAtLeast(0L)
                val newRem = liveArr.netWeightGrams - newSold - liveArr.reservedWeightGrams
                val newStatus = when {
                    liveArr.status == ArrivalStatus.CLOSED.value -> ArrivalStatus.CLOSED.value
                    newSold == 0L -> ArrivalStatus.OPEN.value
                    newRem == 0L -> ArrivalStatus.SOLD.value
                    else -> ArrivalStatus.PARTIAL.value
                }
                tx.update(arrRef, mapOf("soldWeightGrams" to newSold, "remainingWeightGrams" to newRem, "status" to newStatus, "updatedAt" to FieldValue.serverTimestamp()))
            }

            val newPayable = (liveFarmer.totalPayablePaise - liveSale.netFarmerPayablePaise).coerceAtLeast(0L)
            tx.update(
                farmerRef, mapOf(
                    "totalSoldGrams" to (liveFarmer.totalSoldGrams - liveSale.totalWeightGrams).coerceAtLeast(0L),
                    "totalGrossSalePaise" to (liveFarmer.totalGrossSalePaise - liveSale.grossSalePaise).coerceAtLeast(0L),
                    "totalCommissionPaise" to (liveFarmer.totalCommissionPaise - liveSale.commissionPaise).coerceAtLeast(0L),
                    "totalDeductionsPaise" to (liveFarmer.totalDeductionsPaise - liveSale.otherDeductionsPaise).coerceAtLeast(0L),
                    "totalPayablePaise" to newPayable,
                    "outstandingPayablePaise" to (newPayable - liveFarmer.totalPaidPaise),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            for (bId in buyerIds) {
                val b = buyerSnaps.getValue(bId)
                val deltaG = allocObjs.filter { it.buyerId == bId }.sumOf { it.quantityGrams }
                val deltaP = allocObjs.filter { it.buyerId == bId }.sumOf { it.grossAmountPaise }
                val nextPurchase = (b.totalPurchasePaise - deltaP).coerceAtLeast(0L)
                tx.update(
                    col(uid, "buyers").document(bId), mapOf(
                        "totalPurchasedGrams" to (b.totalPurchasedGrams - deltaG).coerceAtLeast(0L),
                        "totalPurchasePaise" to nextPurchase,
                        "outstandingReceivablePaise" to (nextPurchase - b.totalReceivedPaise),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            val origJrn = jrnDocs.firstOrNull { it.getString("refType") == "sale" }?.toObject(AccountingEntry::class.java)
            if (origJrn != null) {
                val revId = safeId("jrn")
                val revLines = ApmcMath.buildReversingJournalLines(origJrn.lines, "Sale ${sale.saleCode}")
                tx.set(
                    col(uid, "accounting_entries").document(revId),
                    journalDocMap(uid, revId, safeCode("JRN"), today, "reversal", sale.id, "Reversal of Sale ${sale.saleCode}: $cleanReason", revLines, isReversal = true, reversesEntryId = origJrn.id)
                )
            }

            val aud = auditMap(uid, "sale_reversed", "sale", sale.id, "Reversed sale ${sale.saleCode}: $cleanReason (stockRestored=$restoreStock)")
            tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            }.await()
        }
    }

    // --- Farmer Payments ---

    suspend fun recordFarmerPayment(
        uid: String,
        farmerId: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        referenceNumber: String = "",
        isAdvance: Boolean = false,
        notes: String = "",
        idempotencyKey: String = ""
    ): FarmerPayment {
        require(amountPaise > 0L) { "Payment amount must be greater than zero." }
        requireSignedInUid(uid)
        val key = idempotencyKey.ifBlank { safeId("idemp") }
        val dup = col(uid, "farmer_payments").whereEqualTo("ownerId", uid).whereEqualTo("idempotencyKey", key).get().await()
        if (!dup.isEmpty) {
            val d = dup.documents.first()
            return d.toObject(FarmerPayment::class.java)?.let { if (it.id.isBlank()) it.copy(id = d.id) else it }
                ?: throw IllegalStateException("Farmer payment already recorded.")
        }

        val payId = safeId("fpay")
        val payCode = safeCode("FPY")
        val effDate = date.ifBlank { MoneyUtil.todayISO() }
        lateinit var out: FarmerPayment

        guardWrite(uid, "users/$uid/farmer_payments/$payId") {
            db.runTransaction { tx ->
            val fRef = col(uid, "farmers").document(farmerId)
            val aRef = col(uid, "cash_bank_accounts").document(accountId)
            val fSnap = tx.get(fRef)
            val aSnap = tx.get(aRef)
            check(fSnap.exists() && aSnap.exists()) { "Farmer or cash/bank account not found." }
            val farmer = fSnap.toObject(Farmer::class.java)!!.let { if (it.id.isBlank()) it.copy(id = fSnap.id) else it }
            val account = aSnap.toObject(CashBankAccount::class.java)!!.let { if (it.id.isBlank()) it.copy(id = aSnap.id) else it }

            tx.set(
                col(uid, "farmer_payments").document(payId), mapOf(
                    "id" to payId,
                    "ownerId" to uid,
                    "paymentCode" to payCode,
                    "farmerId" to farmer.id,
                    "farmerCode" to farmer.farmerCode,
                    "farmerName" to farmer.fullName,
                    "accountId" to account.id,
                    "accountName" to account.name,
                    "date" to effDate,
                    "amountPaise" to amountPaise,
                    "paymentMethod" to method.value,
                    "referenceNumber" to referenceNumber.trim().take(80),
                    "isAdvance" to isAdvance,
                    "notes" to notes.trim().take(500),
                    "status" to "active",
                    "idempotencyKey" to key,
                    "createdBy" to actorEmail(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val newPaid = farmer.totalPaidPaise + amountPaise
            tx.update(
                fRef, mapOf(
                    "totalPaidPaise" to newPaid,
                    "outstandingPayablePaise" to (farmer.totalPayablePaise - newPaid),
                    "paymentCount" to (farmer.paymentCount + 1L),
                    "lastActivityDate" to maxOf(farmer.lastActivityDate, effDate),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            tx.update(
                aRef, mapOf(
                    "currentBalancePaise" to (account.currentBalancePaise - amountPaise),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val jId = safeId("jrn")
            val lines = ApmcMath.buildFarmerPaymentJournalLines(payCode, farmer.id, farmer.fullName, account, amountPaise)
            tx.set(col(uid, "accounting_entries").document(jId), journalDocMap(uid, jId, safeCode("JRN"), effDate, "farmer_payment", payId, "Paid ${MoneyUtil.formatINR(amountPaise)} to ${farmer.fullName}", lines))
            val aud = auditMap(uid, "farmer_payment_created", "farmer_payment", payId, "Paid ${MoneyUtil.formatINR(amountPaise)} to ${farmer.fullName} via ${account.name}")
            tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)

            out = FarmerPayment(id = payId, ownerId = uid, paymentCode = payCode, farmerId = farmer.id, farmerCode = farmer.farmerCode, farmerName = farmer.fullName, accountId = account.id, accountName = account.name, date = effDate, amountPaise = amountPaise, paymentMethod = method.value, isAdvance = isAdvance, status = "active")
            }.await()
        }
        return out
    }

    suspend fun reverseFarmerPayment(uid: String, payment: FarmerPayment, reason: String) {
        requireSignedInUid(uid)
        val cleanReason = reason.trim().ifBlank { "Reversed by owner" }.take(240)
        val jrnDocs = col(uid, "accounting_entries").whereEqualTo("ownerId", uid).whereEqualTo("refId", payment.id).get().await().documents
        val today = MoneyUtil.todayISO()
        guardWrite(uid, "users/$uid/farmer_payments/${payment.id}") {
            db.runTransaction { tx ->
            val pRef = col(uid, "farmer_payments").document(payment.id)
            val fRef = col(uid, "farmers").document(payment.farmerId)
            val aRef = col(uid, "cash_bank_accounts").document(payment.accountId)
            val pSnap = tx.get(pRef)
            val fSnap = tx.get(fRef)
            val aSnap = tx.get(aRef)
            check(pSnap.exists() && fSnap.exists() && aSnap.exists()) { "Linked payment/farmer/account not found." }
            val liveP = pSnap.toObject(FarmerPayment::class.java)!!
            check(!liveP.isReversed) { "Farmer payment already reversed." }
            val farmer = fSnap.toObject(Farmer::class.java)!!
            val acc = aSnap.toObject(CashBankAccount::class.java)!!

            tx.update(pRef, mapOf("status" to "reversed", "reversalReason" to cleanReason, "updatedAt" to FieldValue.serverTimestamp()))
            val nextPaid = (farmer.totalPaidPaise - liveP.amountPaise).coerceAtLeast(0L)
            tx.update(fRef, mapOf("totalPaidPaise" to nextPaid, "outstandingPayablePaise" to (farmer.totalPayablePaise - nextPaid), "updatedAt" to FieldValue.serverTimestamp()))
            tx.update(aRef, mapOf("currentBalancePaise" to (acc.currentBalancePaise + liveP.amountPaise), "updatedAt" to FieldValue.serverTimestamp()))
            val orig = jrnDocs.firstOrNull { it.getString("refType") == "farmer_payment" }?.toObject(AccountingEntry::class.java)
            if (orig != null) {
                val rId = safeId("jrn")
                tx.set(col(uid, "accounting_entries").document(rId), journalDocMap(uid, rId, safeCode("JRN"), today, "reversal", payment.id, "Reversal of ${payment.paymentCode}: $cleanReason", ApmcMath.buildReversingJournalLines(orig.lines, payment.paymentCode), true, orig.id))
            }
            val aud = auditMap(uid, "farmer_payment_reversed", "farmer_payment", payment.id, "Reversed farmer payment ${payment.paymentCode}: $cleanReason")
            tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            }.await()
        }
    }

    // --- Buyer Collections (with FIFO or explicit invoice allocation) ---

    suspend fun recordBuyerCollection(
        uid: String,
        buyerId: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        referenceNumber: String = "",
        notes: String = "",
        openAllocations: List<SaleAllocation> = emptyList(),
        idempotencyKey: String = ""
    ): BuyerPayment {
        require(amountPaise > 0L) { "Collection amount must be greater than zero." }
        requireSignedInUid(uid)
        val key = idempotencyKey.ifBlank { safeId("idemp") }
        val dup = col(uid, "buyer_payments").whereEqualTo("ownerId", uid).whereEqualTo("idempotencyKey", key).get().await()
        if (!dup.isEmpty) {
            val d = dup.documents.first()
            return d.toObject(BuyerPayment::class.java)?.let { if (it.id.isBlank()) it.copy(id = d.id) else it }
                ?: throw IllegalStateException("Buyer payment already recorded.")
        }

        val payId = safeId("bpay")
        val payCode = safeCode("BPY")
        val effDate = date.ifBlank { MoneyUtil.todayISO() }
        val candidateIds = openAllocations
            .filter { it.buyerId == buyerId && it.status != "paid" && it.status != "reversed" && it.outstandingPaise > 0L }
            .sortedWith(compareBy<SaleAllocation> { it.dueDate }.thenBy { it.date })
            .take(25)
            .map { it.id }

        lateinit var out: BuyerPayment
        guardWrite(uid, "users/$uid/buyer_payments/$payId") {
            db.runTransaction { tx ->
            val bRef = col(uid, "buyers").document(buyerId)
            val aRef = col(uid, "cash_bank_accounts").document(accountId)
            val bSnap = tx.get(bRef)
            val aSnap = tx.get(aRef)
            check(bSnap.exists() && aSnap.exists()) { "Buyer or account not found." }
            val buyer = bSnap.toObject(Buyer::class.java)!!.let { if (it.id.isBlank()) it.copy(id = bSnap.id) else it }
            val account = aSnap.toObject(CashBankAccount::class.java)!!.let { if (it.id.isBlank()) it.copy(id = aSnap.id) else it }

            var remaining = amountPaise
            val appliedItems = mutableListOf<Map<String, Any>>()
            for (allocId in candidateIds) {
                if (remaining <= 0L) break
                val alRef = col(uid, "sale_allocations").document(allocId)
                val alSnap = tx.get(alRef)
                if (!alSnap.exists()) continue
                val al = alSnap.toObject(SaleAllocation::class.java)!!.let { if (it.id.isBlank()) it.copy(id = alSnap.id) else it }
                if (al.outstandingPaise <= 0L || al.status == "reversed") continue
                val apply = minOf(remaining, al.outstandingPaise)
                val newCollected = al.collectedPaise + apply
                val newOut = al.grossAmountPaise - newCollected
                val newSt = if (newOut == 0L) AllocationStatus.PAID.value else AllocationStatus.PARTIAL.value
                tx.update(alRef, mapOf("collectedPaise" to newCollected, "outstandingPaise" to newOut, "status" to newSt, "updatedAt" to FieldValue.serverTimestamp()))
                appliedItems.add(mapOf("allocationId" to al.id, "saleId" to al.saleId, "saleCode" to al.saleCode, "appliedPaise" to apply))
                remaining -= apply
            }
            val allocated = amountPaise - remaining
            tx.set(
                col(uid, "buyer_payments").document(payId), mapOf(
                    "id" to payId,
                    "ownerId" to uid,
                    "paymentCode" to payCode,
                    "buyerId" to buyer.id,
                    "buyerCode" to buyer.buyerCode,
                    "buyerBusinessName" to buyer.businessName,
                    "accountId" to account.id,
                    "accountName" to account.name,
                    "date" to effDate,
                    "amountPaise" to amountPaise,
                    "allocatedPaise" to allocated,
                    "unallocatedPaise" to remaining,
                    "paymentMethod" to method.value,
                    "referenceNumber" to referenceNumber.trim().take(80),
                    "allocations" to appliedItems,
                    "notes" to notes.trim().take(500),
                    "status" to "active",
                    "idempotencyKey" to key,
                    "createdBy" to actorEmail(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val newReceived = buyer.totalReceivedPaise + amountPaise
            tx.update(
                bRef, mapOf(
                    "totalReceivedPaise" to newReceived,
                    "outstandingReceivablePaise" to (buyer.totalPurchasePaise - newReceived),
                    "paymentCount" to (buyer.paymentCount + 1L),
                    "lastActivityDate" to maxOf(buyer.lastActivityDate, effDate),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            tx.update(aRef, mapOf("currentBalancePaise" to (account.currentBalancePaise + amountPaise), "updatedAt" to FieldValue.serverTimestamp()))
            val jId = safeId("jrn")
            tx.set(col(uid, "accounting_entries").document(jId), journalDocMap(uid, jId, safeCode("JRN"), effDate, "buyer_payment", payId, "Collected ${MoneyUtil.formatINR(amountPaise)} from ${buyer.businessName}", ApmcMath.buildBuyerCollectionJournalLines(payCode, buyer.id, buyer.businessName, account, amountPaise)))
            val aud = auditMap(uid, "buyer_payment_created", "buyer_payment", payId, "Collected ${MoneyUtil.formatINR(amountPaise)} from ${buyer.businessName} into ${account.name}")
            tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)

            out = BuyerPayment(id = payId, ownerId = uid, paymentCode = payCode, buyerId = buyer.id, buyerCode = buyer.buyerCode, buyerBusinessName = buyer.businessName, accountId = account.id, accountName = account.name, date = effDate, amountPaise = amountPaise, allocatedPaise = allocated, unallocatedPaise = remaining, paymentMethod = method.value, status = "active")
            }.await()
        }
        return out
    }

    suspend fun reverseBuyerPayment(uid: String, payment: BuyerPayment, reason: String) {
        requireSignedInUid(uid)
        val cleanReason = reason.trim().ifBlank { "Reversed by owner" }.take(240)
        val jrnDocs = col(uid, "accounting_entries").whereEqualTo("ownerId", uid).whereEqualTo("refId", payment.id).get().await().documents
        val today = MoneyUtil.todayISO()
        guardWrite(uid, "users/$uid/buyer_payments/${payment.id}") {
            db.runTransaction { tx ->
            val pRef = col(uid, "buyer_payments").document(payment.id)
            val bRef = col(uid, "buyers").document(payment.buyerId)
            val aRef = col(uid, "cash_bank_accounts").document(payment.accountId)
            val pSnap = tx.get(pRef)
            val bSnap = tx.get(bRef)
            val aSnap = tx.get(aRef)
            check(pSnap.exists() && bSnap.exists() && aSnap.exists()) { "Linked buyer payment/buyer/account not found." }
            val liveP = pSnap.toObject(BuyerPayment::class.java)!!
            check(!liveP.isReversed) { "Buyer payment already reversed." }
            val buyer = bSnap.toObject(Buyer::class.java)!!
            val acc = aSnap.toObject(CashBankAccount::class.java)!!

            for (item in liveP.allocations) {
                val alRef = col(uid, "sale_allocations").document(item.allocationId)
                val alSnap = tx.get(alRef)
                if (!alSnap.exists()) continue
                val al = alSnap.toObject(SaleAllocation::class.java)!!
                val nextCol = (al.collectedPaise - item.appliedPaise).coerceAtLeast(0L)
                val nextOut = al.grossAmountPaise - nextCol
                val nextSt = if (nextCol == 0L) AllocationStatus.OPEN.value else AllocationStatus.PARTIAL.value
                tx.update(alRef, mapOf("collectedPaise" to nextCol, "outstandingPaise" to nextOut, "status" to nextSt, "updatedAt" to FieldValue.serverTimestamp()))
            }
            tx.update(pRef, mapOf("status" to "reversed", "reversalReason" to cleanReason, "updatedAt" to FieldValue.serverTimestamp()))
            val nextRec = (buyer.totalReceivedPaise - liveP.amountPaise).coerceAtLeast(0L)
            tx.update(bRef, mapOf("totalReceivedPaise" to nextRec, "outstandingReceivablePaise" to (buyer.totalPurchasePaise - nextRec), "updatedAt" to FieldValue.serverTimestamp()))
            tx.update(aRef, mapOf("currentBalancePaise" to (acc.currentBalancePaise - liveP.amountPaise), "updatedAt" to FieldValue.serverTimestamp()))
            val orig = jrnDocs.firstOrNull { it.getString("refType") == "buyer_payment" }?.toObject(AccountingEntry::class.java)
            if (orig != null) {
                val rId = safeId("jrn")
                tx.set(col(uid, "accounting_entries").document(rId), journalDocMap(uid, rId, safeCode("JRN"), today, "reversal", payment.id, "Reversal of ${payment.paymentCode}: $cleanReason", ApmcMath.buildReversingJournalLines(orig.lines, payment.paymentCode), true, orig.id))
            }
            val aud = auditMap(uid, "buyer_payment_reversed", "buyer_payment", payment.id, "Reversed buyer payment ${payment.paymentCode}: $cleanReason")
            tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            }.await()
        }
    }

    // --- Expenses & Other Income ---

    suspend fun recordExpenseOrIncome(
        uid: String,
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
    ): ExpenseRecord {
        require(category.trim().isNotEmpty()) { "Category is required." }
        require(description.trim().isNotEmpty()) { "Description is required." }
        require(amountPaise > 0L) { "Amount must be greater than zero." }
        val key = idempotencyKey.ifBlank { safeId("idemp") }
        val expId = safeId("exp")
        val expCode = safeCode(if (kind == ExpenseKind.EXPENSE) "EXP" else "INC")
        val effDate = date.ifBlank { MoneyUtil.todayISO() }
        lateinit var out: ExpenseRecord

        guardWrite(uid, "users/$uid/expenses/$expId") {
            db.runTransaction { tx ->
            val aRef = col(uid, "cash_bank_accounts").document(accountId)
            val aSnap = tx.get(aRef)
            check(aSnap.exists()) { "Selected cash/bank account not found." }
            val acc = aSnap.toObject(CashBankAccount::class.java)!!.let { if (it.id.isBlank()) it.copy(id = aSnap.id) else it }

            tx.set(
                col(uid, "expenses").document(expId), mapOf(
                    "id" to expId,
                    "ownerId" to uid,
                    "expenseCode" to expCode,
                    "kind" to kind.value,
                    "category" to category.trim().take(80),
                    "accountId" to acc.id,
                    "accountName" to acc.name,
                    "date" to effDate,
                    "amountPaise" to amountPaise,
                    "paymentMethod" to method.value,
                    "referenceNumber" to referenceNumber.trim().take(80),
                    "description" to description.trim().take(240),
                    "notes" to notes.trim().take(500),
                    "status" to "active",
                    "idempotencyKey" to key,
                    "createdBy" to actorEmail(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val delta = if (kind == ExpenseKind.EXPENSE) -amountPaise else amountPaise
            tx.update(aRef, mapOf("currentBalancePaise" to (acc.currentBalancePaise + delta), "updatedAt" to FieldValue.serverTimestamp()))
            val jId = safeId("jrn")
            tx.set(col(uid, "accounting_entries").document(jId), journalDocMap(uid, jId, safeCode("JRN"), effDate, kind.value, expId, "${kind.value}: $description", ApmcMath.buildExpenseJournalLines(expCode, kind, category.trim(), acc, amountPaise)))
            val aud = auditMap(uid, "${kind.value}_created", "expense", expId, "${kind.value.uppercase()} $expCode: ${MoneyUtil.formatINR(amountPaise)} ($category)")
            tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)

            out = ExpenseRecord(id = expId, ownerId = uid, expenseCode = expCode, kind = kind.value, category = category.trim(), accountId = acc.id, accountName = acc.name, date = effDate, amountPaise = amountPaise, paymentMethod = method.value, description = description.trim(), status = "active")
            }.await()
        }
        return out
    }

    suspend fun reverseExpense(uid: String, record: ExpenseRecord, reason: String) {
        requireSignedInUid(uid)
        val cleanReason = reason.trim().ifBlank { "Reversed by owner" }.take(240)
        val jrnDocs = col(uid, "accounting_entries").whereEqualTo("ownerId", uid).whereEqualTo("refId", record.id).get().await().documents
        val today = MoneyUtil.todayISO()
        guardWrite(uid, "users/$uid/expenses/${record.id}") {
            db.runTransaction { tx ->
                val eRef = col(uid, "expenses").document(record.id)
                val aRef = col(uid, "cash_bank_accounts").document(record.accountId)
                val eSnap = tx.get(eRef)
                val aSnap = tx.get(aRef)
                check(eSnap.exists() && aSnap.exists()) { "Expense or account not found." }
                val liveE = eSnap.toObject(ExpenseRecord::class.java)!!
                check(!liveE.isReversed) { "Record already reversed." }
                val acc = aSnap.toObject(CashBankAccount::class.java)!!
                val delta = if (liveE.kindEnum == ExpenseKind.EXPENSE) liveE.amountPaise else -liveE.amountPaise

                tx.update(eRef, mapOf("status" to "reversed", "reversalReason" to cleanReason, "updatedAt" to FieldValue.serverTimestamp()))
                tx.update(aRef, mapOf("currentBalancePaise" to (acc.currentBalancePaise + delta), "updatedAt" to FieldValue.serverTimestamp()))
                val orig = jrnDocs.firstOrNull { it.getString("refType") == liveE.kind }?.toObject(AccountingEntry::class.java)
                if (orig != null) {
                    val rId = safeId("jrn")
                    tx.set(col(uid, "accounting_entries").document(rId), journalDocMap(uid, rId, safeCode("JRN"), today, "reversal", record.id, "Reversal of ${record.expenseCode}: $cleanReason", ApmcMath.buildReversingJournalLines(orig.lines, record.expenseCode), true, orig.id))
                }
                val aud = auditMap(uid, "expense_reversed", "expense", record.id, "Reversed ${record.expenseCode}: $cleanReason")
                tx.set(col(uid, "auditLogs").document(aud["id"] as String), aud)
            }.await()
        }
    }

    // --- Backup & Safe Restore (all 14 APMC collections) ---

    suspend fun fetchBackupSnapshot(uid: String): com.example.data.export.ApmcBackupSnapshot {
        suspend fun <T> fetchAll(sub: String, clazz: Class<T>, assignId: (T, String) -> T): List<T> =
            col(uid, sub).whereEqualTo("ownerId", uid).get().await().documents.mapNotNull { doc ->
                doc.toObject(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?.let { assignId(it, doc.id) }
            }

        return com.example.data.export.ApmcBackupSnapshot(
            farmers = fetchAll("farmers", Farmer::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            buyers = fetchAll("buyers", Buyer::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            commodities = fetchAll("commodities", Commodity::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            cashBankAccounts = fetchAll("cash_bank_accounts", CashBankAccount::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            arrivals = fetchAll("arrivals", Arrival::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            arrivalWeights = fetchAll("arrival_weights", ArrivalWeight::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            sales = fetchAll("sales", ApmcSale::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            saleAllocations = fetchAll("sale_allocations", SaleAllocation::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            farmerSettlements = fetchAll("farmer_settlements", FarmerSettlement::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            farmerPayments = fetchAll("farmer_payments", FarmerPayment::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            buyerPayments = fetchAll("buyer_payments", BuyerPayment::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            commissionRecords = fetchAll("commission_records", CommissionRecord::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            expenses = fetchAll("expenses", ExpenseRecord::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o },
            accountingEntries = fetchAll("accounting_entries", AccountingEntry::class.java) { o, id -> if (o.id.isBlank()) o.copy(id = id) else o }
        )
    }

    /**
     * Safely restores APMC collections without overwriting existing documents.
     * Writes are grouped in chunked Firestore batches (<= 400 ops each) with append-only
     * audit logging. Existing IDs are always skipped.
     */
    suspend fun restoreApmcFromPayload(
        uid: String,
        apmcObj: org.json.JSONObject,
        existingIdsByCol: Map<String, Set<String>>
    ): com.example.data.export.ApmcRestoreResult {
        val importedByCol = linkedMapOf<String, Int>()
        val skippedByCol = linkedMapOf<String, Int>()
        val pendingWrites = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any>>>()

        // Always restore master collections before dependent records
        for (colName in com.example.data.export.ApmcBackupCodec.ALL_COLLECTIONS) {
            val arr = apmcObj.optJSONArray(colName) ?: continue
            val existing = existingIdsByCol[colName].orEmpty()
            var imported = 0
            var skipped = 0
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val converted = com.example.data.export.ApmcBackupCodec.toFirestoreDocMap(
                    rawObj = obj,
                    ownerId = uid,
                    serverTimestampSentinel = FieldValue.serverTimestamp()
                ) ?: continue
                val (docId, docMap) = converted
                if (docId in existing) {
                    skipped++
                    continue
                }
                pendingWrites.add(col(uid, colName).document(docId) to docMap)
                imported++
            }
            if (imported > 0) importedByCol[colName] = imported
            if (skipped > 0) skippedByCol[colName] = skipped
        }

        // Commit in chunks of 400 writes (well under Firestore 500-op batch limit)
        guardWrite(uid, "users/$uid/backupRestore") {
            pendingWrites.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (ref, data) -> batch.set(ref, data) }
                batch.commit().await()
            }

            val totalImported = importedByCol.values.sum()
            val totalSkipped = skippedByCol.values.sum()
            val summary = "APMC restore imported $totalImported record(s), skipped $totalSkipped existing (${importedByCol.entries.joinToString(", ") { "${it.key}:${it.value}" }.ifBlank { "none" }})"
            val aud = auditMap(uid, "apmc_restore_backup", "backup", "apmc_restore", summary)
            col(uid, "auditLogs").document(aud["id"] as String).set(aud).await()

            return com.example.data.export.ApmcRestoreResult(
                importedByCollection = importedByCol,
                skippedByCollection = skippedByCol,
                totalImported = totalImported,
                totalSkipped = totalSkipped
            )
        }
    }

    /**
     * Read-back verification after executing a confirmed AI sale so the assistant never
     * reports success until the sale document and all buyer allocations exist in Firestore.
     */
    suspend fun verifySalePersisted(uid: String, saleId: String, expectedAllocationCount: Int): Boolean {
        val saleSnap = col(uid, "sales").document(saleId).get().await()
        if (!saleSnap.exists()) return false
        val allocSnap = col(uid, "sale_allocations")
            .whereEqualTo("ownerId", uid)
            .whereEqualTo("saleId", saleId)
            .get().await()
        return allocSnap.size() >= expectedAllocationCount
    }
}
