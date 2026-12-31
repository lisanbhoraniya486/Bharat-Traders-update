package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.model.AppLanguage
import com.example.data.model.AppTheme
import com.example.data.model.AuditLog
import com.example.data.model.BackupRecord
import com.example.data.model.BusinessProfile
import com.example.data.model.IntegrityReport
import com.example.data.model.LedgerTransaction
import com.example.data.model.TransactionType
import com.example.data.model.TxDraft
import com.example.data.model.Worker
import com.example.data.model.WorkerDraft
import com.example.data.util.MoneyUtil
import com.example.data.util.Validators
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

class LedgerRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth get() = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google before accessing the ledger.")

    private fun userRoot(uid: String) = db.collection("users").document(uid)
    private fun profileRef(uid: String) = userRoot(uid).collection("profile").document("main")
    private fun workersCol(uid: String) = userRoot(uid).collection("workers")
    private fun transactionsCol(uid: String) = userRoot(uid).collection("transactions")
    private fun auditCol(uid: String) = userRoot(uid).collection("auditLogs")
    private fun backupsCol(uid: String) = userRoot(uid).collection("backupHistory")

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

    fun observeProfile(uid: String): Flow<BusinessProfile?> = flow {
        require(uid.isNotBlank())
        emitAll(
            profileRef(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(BusinessProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .handleListenError(uid, "users/$uid/profile/main")
        )
    }

    fun observeWorkers(uid: String): Flow<List<Worker>> = flow {
        require(uid.isNotBlank())
        emitAll(
            workersCol(uid)
                .whereEqualTo("ownerId", uid)
                .snapshots()
                .map { snap ->
                    snap.documents.mapNotNull { doc ->
                        doc.toObject(Worker::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                    }.sortedBy { it.workerCode }
                }
                .handleListenError(uid, "users/$uid/workers")
        )
    }

    fun observeTransactions(uid: String): Flow<List<LedgerTransaction>> = flow {
        require(uid.isNotBlank())
        emitAll(
            transactionsCol(uid)
                .whereEqualTo("ownerId", uid)
                .snapshots()
                .map { snap ->
                    snap.documents.mapNotNull { doc ->
                        doc.toObject(LedgerTransaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                    }.sortedWith(compareByDescending<LedgerTransaction> { it.date }.thenByDescending { it.time }.thenByDescending { it.txCode })
                }
                .handleListenError(uid, "users/$uid/transactions")
        )
    }

    fun observeAuditLogs(uid: String): Flow<List<AuditLog>> = flow {
        require(uid.isNotBlank())
        emitAll(
            auditCol(uid)
                .whereEqualTo("ownerId", uid)
                .snapshots()
                .map { snap ->
                    snap.documents.mapNotNull { doc ->
                        doc.toObject(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                    }
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                        .take(200)
                }
                .handleListenError(uid, "users/$uid/auditLogs")
        )
    }

    fun observeBackupHistory(uid: String): Flow<List<BackupRecord>> = flow {
        require(uid.isNotBlank())
        emitAll(
            backupsCol(uid)
                .whereEqualTo("ownerId", uid)
                .snapshots()
                .map { snap ->
                    snap.documents.mapNotNull { doc ->
                        doc.toObject(BackupRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                    }
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                        .take(50)
                }
                .handleListenError(uid, "users/$uid/backupHistory")
        )
    }

    suspend fun ensureBusinessProfile(
        email: String,
        displayName: String,
        defaultLang: AppLanguage,
        defaultTheme: AppTheme
    ): Result<BusinessProfile> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/profile/main"
        return try {
            val snap = profileRef(uid).get().await()
            if (snap.exists()) {
                val existing = snap.toObject(BusinessProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                if (existing != null) return Result.success(existing)
            }
            val payload = mapOf(
                "ownerId" to uid,
                "ownerEmail" to Validators.clip(email, 180),
                "ownerName" to Validators.clip(displayName.ifBlank { "Owner" }, Validators.MAX_OWNER_NAME),
                "businessName" to "BHARAT TRADERS",
                "mobile" to "",
                "address" to "",
                "village" to "",
                "district" to "",
                "state" to "Gujarat",
                "pinCode" to "",
                "currency" to "INR",
                "dateFormat" to "DD-MM-YYYY",
                "language" to defaultLang.code,
                "theme" to defaultTheme.value,
                "pdfFooterNote" to "This is a computer-generated ledger statement from Bharat Traders.",
                "whatsappTemplate" to "Namaste [Worker Name],\n\nPlease find attached your [Business Name] account statement for [Start Date] to [End Date].\n\nOpening Balance: [Opening Balance]\nTotal Credit: [Total Credit]\nTotal Debit: [Total Debit]\nPayments Received: [Payments Received]\nFinal Outstanding Balance: [Outstanding Balance]\n\nThank you,\n[Business Name]",
                "nextWorkerNumber" to 1L,
                "nextTxNumber" to 1L,
                "autoBackupFrequency" to "off",
                "backupDays" to "0",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            profileRef(uid).set(payload).await()
            val created = profileRef(uid).get().await()
                .toObject(BusinessProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: BusinessProfile(ownerId = uid, ownerEmail = email, ownerName = displayName)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateBusinessProfile(updates: Map<String, Any>, actorEmail: String, summary: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/profile/main"
        return try {
            val allowed = updates.filterKeys {
                it in setOf(
                    "ownerEmail", "ownerName", "businessName", "mobile", "address",
                    "village", "district", "state", "pinCode", "language", "theme",
                    "pdfFooterNote", "whatsappTemplate", "autoBackupFrequency",
                    "backupDays", "driveBackupFileId", "driveFolderId", "lastBackupAt", "lastBackupFileName"
                )
            }.toMutableMap()
            allowed["updatedAt"] = FieldValue.serverTimestamp()

            val batch = db.batch()
            batch.update(profileRef(uid), allowed)
            val logId = MoneyUtil.generateSafeId("log")
            val logRef = auditCol(uid).document(logId)
            batch.set(
                logRef,
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = "UPDATE_SETTINGS",
                    entityType = "settings",
                    entityId = "main",
                    summary = summary
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addWorker(
        actorEmail: String,
        draft: WorkerDraft,
        openingBalancePaise: Long,
        currentNextNumber: Long
    ): Result<Worker> {
        var path = "users/unknown/workers"
        return try {
            val uid = requireUserId()
            val workerId = MoneyUtil.generateSafeId("wrk")
            val workerRef = workersCol(uid).document(workerId)
            path = workerRef.path
            val profileSnap = profileRef(uid).get().await()
            val nextNum = (profileSnap.getLong("nextWorkerNumber") ?: currentNextNumber).coerceAtLeast(1L)
            val workerCode = "BT-W${nextNum.toString().padStart(3, '0')}"

            val payload = mapOf(
                "id" to workerId,
                "ownerId" to uid,
                "workerCode" to workerCode,
                "fullName" to Validators.clip(draft.fullName, Validators.MAX_FULL_NAME),
                "mobile" to Validators.clip(draft.mobile, Validators.MAX_MOBILE),
                "village" to Validators.clip(draft.village, Validators.MAX_VILLAGE),
                "fatherOrHusbandName" to Validators.clip(draft.fatherOrHusbandName, Validators.MAX_FATHER_NAME),
                "address" to Validators.clip(draft.address, Validators.MAX_ADDRESS),
                "district" to Validators.clip(draft.district, Validators.MAX_DISTRICT),
                "state" to Validators.clip(draft.state, Validators.MAX_STATE),
                "pinCode" to Validators.clip(draft.pinCode, Validators.MAX_PIN),
                "joiningDate" to Validators.clip(draft.joiningDate.ifBlank { MoneyUtil.todayISO() }, 20),
                "workType" to Validators.clip(draft.workType, Validators.MAX_WORK_TYPE),
                "notes" to Validators.clip(draft.notes, Validators.MAX_WORKER_NOTES),
                "openingBalancePaise" to openingBalancePaise,
                "totalCreditPaise" to 0L,
                "totalDebitPaise" to 0L,
                "totalPaymentsPaise" to 0L,
                "outstandingBalancePaise" to openingBalancePaise,
                "transactionCount" to 0L,
                "lastTransactionDate" to "",
                "status" to "active",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val batch = db.batch()
            batch.set(workerRef, payload)
            batch.update(
                profileRef(uid),
                mapOf(
                    "nextWorkerNumber" to (nextNum + 1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val logId = MoneyUtil.generateSafeId("log")
            batch.set(
                auditCol(uid).document(logId),
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = "CREATE_WORKER",
                    entityType = "worker",
                    entityId = workerId,
                    summary = "Added worker ${draft.fullName.trim()} ($workerCode) - ${draft.village.trim()}"
                )
            )
            batch.commit().await()

            Result.success(
                Worker(
                    id = workerId,
                    ownerId = uid,
                    workerCode = workerCode,
                    fullName = draft.fullName.trim(),
                    mobile = draft.mobile.trim(),
                    village = draft.village.trim(),
                    openingBalancePaise = openingBalancePaise,
                    outstandingBalancePaise = openingBalancePaise,
                    status = "active"
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateWorker(
        actorEmail: String,
        existing: Worker,
        draft: WorkerDraft,
        openingBalancePaise: Long
    ): Result<Unit> {
        var path = "users/unknown/workers/${existing.id}"
        return try {
            val uid = requireUserId()
            val workerRef = workersCol(uid).document(existing.id)
            path = workerRef.path
            val newOutstanding = MoneyUtil.computeOutstandingPaise(
                openingBalancePaise,
                existing.totalCreditPaise,
                existing.totalDebitPaise,
                existing.totalPaymentsPaise
            )
            val updates = mapOf(
                "fullName" to Validators.clip(draft.fullName, Validators.MAX_FULL_NAME),
                "mobile" to Validators.clip(draft.mobile, Validators.MAX_MOBILE),
                "village" to Validators.clip(draft.village, Validators.MAX_VILLAGE),
                "fatherOrHusbandName" to Validators.clip(draft.fatherOrHusbandName, Validators.MAX_FATHER_NAME),
                "address" to Validators.clip(draft.address, Validators.MAX_ADDRESS),
                "district" to Validators.clip(draft.district, Validators.MAX_DISTRICT),
                "state" to Validators.clip(draft.state, Validators.MAX_STATE),
                "pinCode" to Validators.clip(draft.pinCode, Validators.MAX_PIN),
                "joiningDate" to Validators.clip(draft.joiningDate, 20),
                "workType" to Validators.clip(draft.workType, Validators.MAX_WORK_TYPE),
                "notes" to Validators.clip(draft.notes, Validators.MAX_WORKER_NOTES),
                "openingBalancePaise" to openingBalancePaise,
                "outstandingBalancePaise" to newOutstanding,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.update(workerRef, updates)
            val logId = MoneyUtil.generateSafeId("log")
            batch.set(
                auditCol(uid).document(logId),
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = "UPDATE_WORKER",
                    entityType = "worker",
                    entityId = existing.id,
                    summary = "Updated worker ${draft.fullName.trim()} (${existing.workerCode})"
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleWorkerStatus(actorEmail: String, worker: Worker, newStatus: String): Result<Unit> {
        var path = "users/unknown/workers/${worker.id}"
        return try {
            val uid = requireUserId()
            val workerRef = workersCol(uid).document(worker.id)
            path = workerRef.path
            val batch = db.batch()
            batch.update(
                workerRef,
                mapOf("status" to newStatus, "updatedAt" to FieldValue.serverTimestamp())
            )
            val logId = MoneyUtil.generateSafeId("log")
            batch.set(
                auditCol(uid).document(logId),
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = if (newStatus == "active") "ACTIVATE_WORKER" else "DEACTIVATE_WORKER",
                    entityType = "worker",
                    entityId = worker.id,
                    summary = "Marked ${worker.fullName} (${worker.workerCode}) as $newStatus"
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteWorkerIfEmpty(actorEmail: String, worker: Worker): Result<Unit> {
        var path = "users/unknown/workers/${worker.id}"
        return try {
            val uid = requireUserId()
            require(worker.transactionCount == 0L) { "Cannot delete a worker with existing transactions." }
            val workerRef = workersCol(uid).document(worker.id)
            path = workerRef.path
            val batch = db.batch()
            batch.delete(workerRef)
            val logId = MoneyUtil.generateSafeId("log")
            batch.set(
                auditCol(uid).document(logId),
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = "DELETE_WORKER",
                    entityType = "worker",
                    entityId = worker.id,
                    summary = "Deleted worker ${worker.fullName} (${worker.workerCode})"
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addTransaction(
        actorEmail: String,
        worker: Worker,
        draft: TxDraft,
        amountPaise: Long,
        existingTransactions: List<LedgerTransaction>
    ): Result<LedgerTransaction> {
        var path = "users/unknown/transactions"
        return try {
            val uid = requireUserId()
            require(amountPaise > 0L) { "Amount must be positive." }

            // Idempotency guard via clientRequestId
            if (draft.clientRequestId.isNotBlank()) {
                val dup = existingTransactions.firstOrNull { it.clientRequestId == draft.clientRequestId }
                if (dup != null) return Result.success(dup)
            }

            val profileSnap = profileRef(uid).get().await()
            val nextNum = (profileSnap.getLong("nextTxNumber") ?: 1L).coerceAtLeast(1L)
            val txCode = "BT-T${nextNum.toString().padStart(4, '0')}"
            val txId = MoneyUtil.generateSafeId("tx")
            val txRef = transactionsCol(uid).document(txId)
            path = txRef.path

            val safeTime = draft.time.ifBlank { MoneyUtil.nowTimeHHMM() }
            val txPayload = mapOf(
                "id" to txId,
                "ownerId" to uid,
                "txCode" to txCode,
                "workerId" to worker.id,
                "workerName" to Validators.clip(worker.fullName, Validators.MAX_FULL_NAME),
                "workerCode" to worker.workerCode,
                "workerVillage" to Validators.clip(worker.village, Validators.MAX_VILLAGE),
                "type" to draft.type.value,
                "amountPaise" to amountPaise,
                "date" to draft.date,
                "time" to Validators.clip(safeTime, 8),
                "description" to Validators.clip(draft.description, Validators.MAX_DESCRIPTION),
                "workDetails" to Validators.clip(draft.workDetails, Validators.MAX_WORK_DETAILS),
                "paymentMethod" to draft.paymentMethod.value,
                "referenceNumber" to Validators.clip(draft.referenceNumber, Validators.MAX_REF_NUMBER),
                "notes" to Validators.clip(draft.notes, Validators.MAX_TX_NOTES),
                "status" to "active",
                "reversalReason" to "",
                "clientRequestId" to Validators.clip(draft.clientRequestId, 100),
                "createdBy" to Validators.clip(actorEmail, 180),
                "updatedBy" to Validators.clip(actorEmail, 180),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val newTx = LedgerTransaction(
                id = txId,
                ownerId = uid,
                txCode = txCode,
                workerId = worker.id,
                workerName = worker.fullName,
                workerCode = worker.workerCode,
                workerVillage = worker.village,
                type = draft.type.value,
                amountPaise = amountPaise,
                date = draft.date,
                time = safeTime,
                description = draft.description.trim(),
                workDetails = draft.workDetails.trim(),
                paymentMethod = draft.paymentMethod.value,
                referenceNumber = draft.referenceNumber.trim(),
                notes = draft.notes.trim(),
                status = "active",
                clientRequestId = draft.clientRequestId
            )

            val workerTxs = existingTransactions.filter { it.workerId == worker.id } + newTx
            val totals = MoneyUtil.computeWorkerTotals(worker.openingBalancePaise, workerTxs)
            val totalWorkerDocs = workerTxs.size.toLong()

            val batch = db.batch()
            batch.set(txRef, txPayload)
            batch.update(
                workersCol(uid).document(worker.id),
                mapOf(
                    "totalCreditPaise" to totals.totalCreditPaise,
                    "totalDebitPaise" to totals.totalDebitPaise,
                    "totalPaymentsPaise" to totals.totalPaymentsPaise,
                    "outstandingBalancePaise" to totals.outstandingBalancePaise,
                    "transactionCount" to totalWorkerDocs,
                    "lastTransactionDate" to totals.lastDate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                profileRef(uid),
                mapOf(
                    "nextTxNumber" to (nextNum + 1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val logId = MoneyUtil.generateSafeId("log")
            batch.set(
                auditCol(uid).document(logId),
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = "CREATE_TX_${draft.type.value}",
                    entityType = "transaction",
                    entityId = txId,
                    summary = "Posted $txCode (${draft.type.value}) ${MoneyUtil.formatINR(amountPaise)} for ${worker.fullName}"
                )
            )
            batch.commit().await()
            Result.success(newTx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun editTransaction(
        actorEmail: String,
        existing: LedgerTransaction,
        worker: Worker,
        draft: TxDraft,
        amountPaise: Long,
        allTransactions: List<LedgerTransaction>
    ): Result<Unit> {
        var path = "users/unknown/transactions/${existing.id}"
        return try {
            val uid = requireUserId()
            require(!existing.isReversed) { "Reversed transactions are locked and cannot be edited." }
            require(amountPaise > 0L) { "Amount must be positive." }
            val txRef = transactionsCol(uid).document(existing.id)
            path = txRef.path

            val safeTime = draft.time.ifBlank { existing.time.ifBlank { MoneyUtil.nowTimeHHMM() } }
            val updates = mapOf(
                "type" to draft.type.value,
                "amountPaise" to amountPaise,
                "date" to draft.date,
                "time" to Validators.clip(safeTime, 8),
                "description" to Validators.clip(draft.description, Validators.MAX_DESCRIPTION),
                "workDetails" to Validators.clip(draft.workDetails, Validators.MAX_WORK_DETAILS),
                "paymentMethod" to draft.paymentMethod.value,
                "referenceNumber" to Validators.clip(draft.referenceNumber, Validators.MAX_REF_NUMBER),
                "notes" to Validators.clip(draft.notes, Validators.MAX_TX_NOTES),
                "workerName" to Validators.clip(worker.fullName, Validators.MAX_FULL_NAME),
                "workerVillage" to Validators.clip(worker.village, Validators.MAX_VILLAGE),
                "updatedBy" to Validators.clip(actorEmail, 180),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val updatedList = allTransactions.filter { it.workerId == worker.id }.map { tx ->
                if (tx.id == existing.id) {
                    tx.copy(
                        type = draft.type.value,
                        amountPaise = amountPaise,
                        date = draft.date,
                        time = safeTime,
                        description = draft.description.trim(),
                        paymentMethod = draft.paymentMethod.value
                    )
                } else tx
            }
            val totals = MoneyUtil.computeWorkerTotals(worker.openingBalancePaise, updatedList)

            val batch = db.batch()
            batch.update(txRef, updates)
            batch.update(
                workersCol(uid).document(worker.id),
                mapOf(
                    "totalCreditPaise" to totals.totalCreditPaise,
                    "totalDebitPaise" to totals.totalDebitPaise,
                    "totalPaymentsPaise" to totals.totalPaymentsPaise,
                    "outstandingBalancePaise" to totals.outstandingBalancePaise,
                    "transactionCount" to updatedList.size.toLong(),
                    "lastTransactionDate" to totals.lastDate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val logId = MoneyUtil.generateSafeId("log")
            batch.set(
                auditCol(uid).document(logId),
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = "EDIT_TRANSACTION",
                    entityType = "transaction",
                    entityId = existing.id,
                    summary = "Edited ${existing.txCode}: ${MoneyUtil.formatINR(existing.amountPaise)} -> ${MoneyUtil.formatINR(amountPaise)}"
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun reverseTransaction(
        actorEmail: String,
        existing: LedgerTransaction,
        worker: Worker,
        reason: String,
        allTransactions: List<LedgerTransaction>
    ): Result<Unit> {
        var path = "users/unknown/transactions/${existing.id}"
        return try {
            val uid = requireUserId()
            require(!existing.isReversed) { "Transaction is already reversed." }
            val cleanReason = Validators.clip(reason, Validators.MAX_REVERSAL_REASON)
            require(cleanReason.isNotEmpty()) { "Reversal reason is required." }

            val txRef = transactionsCol(uid).document(existing.id)
            path = txRef.path

            val updatedList = allTransactions.filter { it.workerId == worker.id }.map { tx ->
                if (tx.id == existing.id) tx.copy(status = "reversed", reversalReason = cleanReason) else tx
            }
            val totals = MoneyUtil.computeWorkerTotals(worker.openingBalancePaise, updatedList)

            val batch = db.batch()
            batch.update(
                txRef,
                mapOf(
                    "status" to "reversed",
                    "reversalReason" to cleanReason,
                    "updatedBy" to Validators.clip(actorEmail, 180),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                workersCol(uid).document(worker.id),
                mapOf(
                    "totalCreditPaise" to totals.totalCreditPaise,
                    "totalDebitPaise" to totals.totalDebitPaise,
                    "totalPaymentsPaise" to totals.totalPaymentsPaise,
                    "outstandingBalancePaise" to totals.outstandingBalancePaise,
                    "transactionCount" to updatedList.size.toLong(),
                    "lastTransactionDate" to totals.lastDate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val logId = MoneyUtil.generateSafeId("log")
            batch.set(
                auditCol(uid).document(logId),
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = "REVERSE_TRANSACTION",
                    entityType = "transaction",
                    entityId = existing.id,
                    summary = "Reversed ${existing.txCode} (${MoneyUtil.formatINR(existing.amountPaise)}) — $cleanReason"
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recalculateAndVerifyAllBalances(
        actorEmail: String,
        workers: List<Worker>,
        transactions: List<LedgerTransaction>
    ): Result<IntegrityReport> {
        return try {
            val uid = requireUserId()
            val byWorker = transactions.groupBy { it.workerId }
            var mismatches = 0
            val batch = db.batch()
            for (w in workers) {
                val txs = byWorker[w.id].orEmpty()
                val totals = MoneyUtil.computeWorkerTotals(w.openingBalancePaise, txs)
                val count = txs.size.toLong()
                val differs = w.totalCreditPaise != totals.totalCreditPaise ||
                    w.totalDebitPaise != totals.totalDebitPaise ||
                    w.totalPaymentsPaise != totals.totalPaymentsPaise ||
                    w.outstandingBalancePaise != totals.outstandingBalancePaise ||
                    w.transactionCount != count ||
                    w.lastTransactionDate != totals.lastDate
                if (differs) {
                    mismatches++
                    batch.update(
                        workersCol(uid).document(w.id),
                        mapOf(
                            "totalCreditPaise" to totals.totalCreditPaise,
                            "totalDebitPaise" to totals.totalDebitPaise,
                            "totalPaymentsPaise" to totals.totalPaymentsPaise,
                            "outstandingBalancePaise" to totals.outstandingBalancePaise,
                            "transactionCount" to count,
                            "lastTransactionDate" to totals.lastDate,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            if (mismatches > 0) {
                val logId = MoneyUtil.generateSafeId("log")
                batch.set(
                    auditCol(uid).document(logId),
                    auditPayload(
                        logId = logId,
                        uid = uid,
                        actorEmail = actorEmail,
                        action = "VERIFY_RECALCULATE",
                        entityType = "settings",
                        entityId = "integrity",
                        summary = "Recalculated balances for $mismatches worker(s) out of ${workers.size}"
                    )
                )
                batch.commit().await()
            }
            Result.success(IntegrityReport(workers.size, mismatches, mismatches))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/integrity")
            Result.failure(e)
        }
    }

    suspend fun recordBackupAttempt(
        actorEmail: String,
        fileName: String,
        encrypted: Boolean,
        workerCount: Int,
        transactionCount: Int,
        checksum: String,
        status: String,
        errorMessage: String = "",
        driveFileId: String = "",
        driveFolderId: String = ""
    ): Result<Unit> {
        var path = "users/unknown/backupHistory"
        return try {
            val uid = requireUserId()
            val backupId = MoneyUtil.generateSafeId("bak")
            val ref = backupsCol(uid).document(backupId)
            path = ref.path
            val batch = db.batch()
            val backupMap = mutableMapOf<String, Any>(
                "id" to backupId,
                "ownerId" to uid,
                "fileName" to Validators.clip(fileName, 180),
                "format" to "json",
                "encrypted" to encrypted,
                "workerCount" to workerCount.toLong(),
                "transactionCount" to transactionCount.toLong(),
                "checksum" to Validators.clip(checksum, 128),
                "status" to status,
                "errorMessage" to Validators.clip(errorMessage, 400),
                "createdAt" to FieldValue.serverTimestamp()
            )
            if (driveFileId.isNotBlank()) backupMap["driveFileId"] = Validators.clip(driveFileId, 180)
            if (driveFolderId.isNotBlank()) backupMap["driveFolderId"] = Validators.clip(driveFolderId, 180)
            batch.set(ref, backupMap)
            if (status == "success") {
                val profUpdates = mutableMapOf<String, Any>(
                    "lastBackupAt" to MoneyUtil.todayISO() + " " + MoneyUtil.nowTimeHHMM(),
                    "lastBackupFileName" to Validators.clip(fileName, 180),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (driveFileId.isNotBlank()) profUpdates["driveBackupFileId"] = Validators.clip(driveFileId, 128)
                if (driveFolderId.isNotBlank()) profUpdates["driveFolderId"] = Validators.clip(driveFolderId, 128)
                batch.update(profileRef(uid), profUpdates)
            }
            val logId = MoneyUtil.generateSafeId("log")
            batch.set(
                auditCol(uid).document(logId),
                auditPayload(
                    logId = logId,
                    uid = uid,
                    actorEmail = actorEmail,
                    action = if (status == "success") "BACKUP_SUCCESS" else "BACKUP_FAILED",
                    entityType = "backup",
                    entityId = backupId,
                    summary = "Backup $fileName ($status) — $workerCount workers, $transactionCount tx"
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun restoreFromJsonPayload(
        actorEmail: String,
        payloadJson: JSONObject,
        existingWorkerIds: Set<String>,
        existingTxIds: Set<String>
    ): Result<Pair<Int, Int>> {
        return try {
            val uid = requireUserId()
            val workersArr = payloadJson.optJSONArray("workers") ?: JSONArray()
            val txsArr = payloadJson.optJSONArray("transactions") ?: JSONArray()
            var importedWorkers = 0
            var importedTxs = 0

            val batch = db.batch()
            val validWorkerIds = existingWorkerIds.toMutableSet()

            for (i in 0 until workersArr.length()) {
                val obj = workersArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { MoneyUtil.generateSafeId("wrk") }
                if (id in existingWorkerIds) continue
                validWorkerIds.add(id)
                val map = mapOf(
                    "id" to id,
                    "ownerId" to uid,
                    "workerCode" to Validators.clip(obj.optString("workerCode", "BT-W${(i + 1).toString().padStart(3, '0')}"), 24),
                    "fullName" to Validators.clip(obj.optString("fullName"), Validators.MAX_FULL_NAME),
                    "mobile" to Validators.clip(obj.optString("mobile"), Validators.MAX_MOBILE),
                    "village" to Validators.clip(obj.optString("village", "-"), Validators.MAX_VILLAGE),
                    "fatherOrHusbandName" to Validators.clip(obj.optString("fatherOrHusbandName"), Validators.MAX_FATHER_NAME),
                    "address" to Validators.clip(obj.optString("address"), Validators.MAX_ADDRESS),
                    "district" to Validators.clip(obj.optString("district"), Validators.MAX_DISTRICT),
                    "state" to Validators.clip(obj.optString("state"), Validators.MAX_STATE),
                    "pinCode" to Validators.clip(obj.optString("pinCode"), Validators.MAX_PIN),
                    "joiningDate" to Validators.clip(obj.optString("joiningDate"), 20),
                    "workType" to Validators.clip(obj.optString("workType"), Validators.MAX_WORK_TYPE),
                    "notes" to Validators.clip(obj.optString("notes"), Validators.MAX_WORKER_NOTES),
                    "openingBalancePaise" to obj.optLong("openingBalancePaise", 0L),
                    "totalCreditPaise" to obj.optLong("totalCreditPaise", 0L).coerceAtLeast(0L),
                    "totalDebitPaise" to obj.optLong("totalDebitPaise", 0L).coerceAtLeast(0L),
                    "totalPaymentsPaise" to obj.optLong("totalPaymentsPaise", 0L).coerceAtLeast(0L),
                    "outstandingBalancePaise" to obj.optLong("outstandingBalancePaise", 0L),
                    "transactionCount" to obj.optLong("transactionCount", 0L).coerceAtLeast(0L),
                    "lastTransactionDate" to Validators.clip(obj.optString("lastTransactionDate"), 20),
                    "status" to if (obj.optString("status") == "inactive") "inactive" else "active",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                batch.set(workersCol(uid).document(id), map)
                importedWorkers++
            }
            if (importedWorkers > 0) batch.commit().await()

            val txBatch = db.batch()
            for (i in 0 until txsArr.length()) {
                val obj = txsArr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { MoneyUtil.generateSafeId("tx") }
                val workerId = obj.optString("workerId")
                val amt = obj.optLong("amountPaise", 0L)
                if (id in existingTxIds || workerId !in validWorkerIds || amt <= 0L) continue
                val rawType = obj.optString("type", "CREDIT").uppercase()
                val safeType = if (rawType in listOf("CREDIT", "DEBIT", "PAYMENT")) rawType else "CREDIT"
                val rawMethod = obj.optString("paymentMethod", "")
                val safeMethod = if (rawMethod in listOf("", "Cash", "UPI", "Bank Transfer", "Other")) rawMethod else ""
                val map = mapOf(
                    "id" to id,
                    "ownerId" to uid,
                    "txCode" to Validators.clip(obj.optString("txCode", "BT-T${(i + 1).toString().padStart(4, '0')}"), 32),
                    "workerId" to workerId,
                    "workerName" to Validators.clip(obj.optString("workerName", "Worker"), Validators.MAX_FULL_NAME),
                    "workerCode" to Validators.clip(obj.optString("workerCode", "BT-W001"), 24),
                    "workerVillage" to Validators.clip(obj.optString("workerVillage"), Validators.MAX_VILLAGE),
                    "type" to safeType,
                    "amountPaise" to amt,
                    "date" to obj.optString("date").ifBlank { MoneyUtil.todayISO() },
                    "time" to Validators.clip(obj.optString("time"), 8),
                    "description" to Validators.clip(obj.optString("description", "Restored entry"), Validators.MAX_DESCRIPTION),
                    "workDetails" to Validators.clip(obj.optString("workDetails"), Validators.MAX_WORK_DETAILS),
                    "paymentMethod" to safeMethod,
                    "referenceNumber" to Validators.clip(obj.optString("referenceNumber"), Validators.MAX_REF_NUMBER),
                    "notes" to Validators.clip(obj.optString("notes"), Validators.MAX_TX_NOTES),
                    "status" to "active",
                    "reversalReason" to "",
                    "clientRequestId" to Validators.clip(obj.optString("clientRequestId"), 100),
                    "createdBy" to Validators.clip(actorEmail, 180),
                    "updatedBy" to Validators.clip(actorEmail, 180),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                txBatch.set(transactionsCol(uid).document(id), map)
                importedTxs++
            }
            if (importedTxs > 0) {
                val logId = MoneyUtil.generateSafeId("log")
                txBatch.set(
                    auditCol(uid).document(logId),
                    auditPayload(
                        logId = logId,
                        uid = uid,
                        actorEmail = actorEmail,
                        action = "RESTORE_BACKUP",
                        entityType = "backup",
                        entityId = "restore",
                        summary = "Restored $importedWorkers worker(s) and $importedTxs transaction(s)"
                    )
                )
                txBatch.commit().await()
            }
            Result.success(importedWorkers to importedTxs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/restore")
            Result.failure(e)
        }
    }

    private fun auditPayload(
        logId: String,
        uid: String,
        actorEmail: String,
        action: String,
        entityType: String,
        entityId: String,
        summary: String
    ): Map<String, Any> = mapOf(
        "id" to logId,
        "ownerId" to uid,
        "action" to Validators.clip(action, 64),
        "entityType" to entityType,
        "entityId" to Validators.clip(entityId, 128),
        "summary" to Validators.clip(summary, 320),
        "actorUid" to uid,
        "actorEmail" to Validators.clip(actorEmail, 180),
        "createdAt" to FieldValue.serverTimestamp()
    )
}
