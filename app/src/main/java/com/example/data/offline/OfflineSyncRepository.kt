package com.example.data.offline

import com.example.data.firebase.BackendWriteResult
import com.example.data.firebase.TrustedLedgerBackend
import com.example.data.model.LedgerTransaction
import com.example.data.model.PaymentMethod
import com.example.data.model.QueueOperationType
import com.example.data.model.SyncStatus
import com.example.data.model.TransactionType
import com.example.data.model.TxDraft
import com.example.data.model.Worker
import com.example.data.repository.LedgerRepository
import com.example.data.util.MoneyUtil
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

data class SyncFlushReport(
    val syncedCount: Int,
    val conflictCount: Int,
    val failedCount: Int
)

/**
 * Coordinates the durable Room offline transaction outbox with the trusted backend
 * (and prevents duplicate submissions or silent overwrites).
 */
class OfflineSyncRepository(
    private val dao: OfflineQueueDao,
    private val backend: TrustedLedgerBackend,
    private val ledgerRepo: LedgerRepository
) {
    fun observeQueue(ownerId: String): Flow<List<QueuedOperationEntity>> =
        dao.observeAllForOwner(ownerId)

    fun observeUnsyncedCount(ownerId: String): Flow<Int> =
        dao.observeUnsyncedCount(ownerId)

    suspend fun enqueueCreate(
        ownerId: String,
        worker: Worker,
        draft: TxDraft,
        amountPaise: Long
    ): QueuedOperationEntity {
        val requestId = draft.clientRequestId.ifBlank { MoneyUtil.generateSafeId("req") }
        dao.findByClientRequestId(requestId)?.let { return it }

        val entity = QueuedOperationEntity(
            operationId = MoneyUtil.generateSafeId("qop"),
            ownerId = ownerId,
            clientRequestId = requestId,
            operationType = QueueOperationType.CREATE_TX.value,
            workerId = worker.id,
            workerCode = worker.workerCode,
            workerName = worker.fullName,
            workerVillage = worker.village,
            txType = draft.type.value,
            amountPaise = amountPaise,
            date = draft.date.ifBlank { MoneyUtil.todayISO() },
            time = draft.time.ifBlank { MoneyUtil.nowTimeHHMM() },
            description = draft.description.trim(),
            workDetails = draft.workDetails.trim(),
            paymentMethod = draft.paymentMethod.value,
            referenceNumber = draft.referenceNumber.trim(),
            notes = draft.notes.trim(),
            status = SyncStatus.PENDING_SYNC.value
        )
        dao.insertIfAbsent(entity)
        return dao.findByClientRequestId(requestId) ?: entity
    }

    suspend fun enqueueEdit(
        ownerId: String,
        existingTx: LedgerTransaction,
        worker: Worker,
        draft: TxDraft,
        amountPaise: Long
    ): QueuedOperationEntity {
        val requestId = draft.clientRequestId.ifBlank { MoneyUtil.generateSafeId("req_edit") }
        dao.findByClientRequestId(requestId)?.let { return it }

        val entity = QueuedOperationEntity(
            operationId = MoneyUtil.generateSafeId("qop"),
            ownerId = ownerId,
            clientRequestId = requestId,
            operationType = QueueOperationType.EDIT_TX.value,
            targetTxId = existingTx.id,
            workerId = worker.id,
            workerCode = worker.workerCode,
            workerName = worker.fullName,
            workerVillage = worker.village,
            txType = draft.type.value,
            amountPaise = amountPaise,
            date = draft.date,
            time = draft.time.ifBlank { existingTx.time },
            description = draft.description.trim(),
            workDetails = draft.workDetails.trim(),
            paymentMethod = draft.paymentMethod.value,
            referenceNumber = draft.referenceNumber.trim(),
            notes = draft.notes.trim(),
            expectedTxUpdatedAtMs = existingTx.updatedAt?.toDate()?.time ?: 0L,
            status = SyncStatus.PENDING_SYNC.value
        )
        dao.insertIfAbsent(entity)
        return dao.findByClientRequestId(requestId) ?: entity
    }

    suspend fun enqueueReverse(
        ownerId: String,
        existingTx: LedgerTransaction,
        worker: Worker,
        reason: String
    ): QueuedOperationEntity {
        val requestId = MoneyUtil.generateSafeId("req_rev_${existingTx.id.take(8)}")
        val entity = QueuedOperationEntity(
            operationId = MoneyUtil.generateSafeId("qop"),
            ownerId = ownerId,
            clientRequestId = requestId,
            operationType = QueueOperationType.REVERSE_TX.value,
            targetTxId = existingTx.id,
            workerId = worker.id,
            workerCode = worker.workerCode,
            workerName = worker.fullName,
            workerVillage = worker.village,
            txType = existingTx.type,
            amountPaise = existingTx.amountPaise,
            date = existingTx.date,
            time = existingTx.time,
            description = existingTx.description,
            reversalReason = reason.trim(),
            expectedTxUpdatedAtMs = existingTx.updatedAt?.toDate()?.time ?: 0L,
            status = SyncStatus.PENDING_SYNC.value
        )
        dao.insertIfAbsent(entity)
        return entity
    }

    suspend fun flushPendingFifo(
        ownerId: String,
        actorEmail: String,
        workersSnapshot: List<Worker>,
        transactionsSnapshot: List<LedgerTransaction>
    ): SyncFlushReport {
        val pending = dao.getPendingFifo(ownerId)
        var synced = 0
        var conflicts = 0
        var failed = 0

        for (op in pending) {
            dao.updateStatus(op.operationId, status = SyncStatus.SYNCING.value, incAttempt = 1)
            val worker = workersSnapshot.firstOrNull { it.id == op.workerId }
            if (worker == null) {
                dao.updateStatus(
                    op.operationId,
                    status = SyncStatus.CONFLICT.value,
                    conflictMessage = "Worker (${op.workerName}) no longer exists on server."
                )
                conflicts++
                continue
            }

            when (QueueOperationType.fromValue(op.operationType)) {
                QueueOperationType.CREATE_TX -> {
                    val draft = op.toTxDraft()
                    when (val res = backend.createTransaction(worker, draft, op.amountPaise, op.clientRequestId)) {
                        is BackendWriteResult.Synced -> {
                            dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverTxCode = res.txCode)
                            synced++
                        }
                        is BackendWriteResult.Conflict -> {
                            dao.updateStatus(
                                op.operationId,
                                SyncStatus.CONFLICT.value,
                                conflictMessage = res.message,
                                serverSnapshotJson = res.serverSnapshotJson
                            )
                            conflicts++
                        }
                        is BackendWriteResult.Failed -> {
                            dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = res.message)
                            failed++
                        }
                        BackendWriteResult.NotDeployed -> {
                            val fb = ledgerRepo.addTransaction(actorEmail, worker, draft, op.amountPaise, transactionsSnapshot)
                            fb.onSuccess { created ->
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverTxCode = created.txCode)
                                synced++
                            }.onFailure { err ->
                                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = err.localizedMessage.orEmpty())
                                failed++
                            }
                        }
                    }
                }

                QueueOperationType.EDIT_TX -> {
                    val serverTx = transactionsSnapshot.firstOrNull { it.id == op.targetTxId }
                    val conflict = detectEditOrReverseConflict(op, serverTx)
                    if (conflict != null) {
                        dao.updateStatus(
                            op.operationId,
                            SyncStatus.CONFLICT.value,
                            conflictMessage = conflict,
                            serverSnapshotJson = serverTx?.toSnapshotJson().orEmpty()
                        )
                        conflicts++
                        continue
                    }
                    val draft = op.toTxDraft()
                    when (val res = backend.editTransaction(op.targetTxId, draft, op.amountPaise, op.expectedTxUpdatedAtMs, op.clientRequestId)) {
                        is BackendWriteResult.Synced -> {
                            dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverTxCode = res.txCode)
                            synced++
                        }
                        is BackendWriteResult.Conflict -> {
                            dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = res.message, serverSnapshotJson = res.serverSnapshotJson)
                            conflicts++
                        }
                        is BackendWriteResult.Failed -> {
                            dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = res.message)
                            failed++
                        }
                        BackendWriteResult.NotDeployed -> {
                            val fb = ledgerRepo.editTransaction(actorEmail, serverTx!!, worker, draft, op.amountPaise, transactionsSnapshot)
                            fb.onSuccess {
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverTxCode = serverTx.txCode)
                                synced++
                            }.onFailure { err ->
                                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = err.localizedMessage.orEmpty())
                                failed++
                            }
                        }
                    }
                }

                QueueOperationType.REVERSE_TX -> {
                    val serverTx = transactionsSnapshot.firstOrNull { it.id == op.targetTxId }
                    val conflict = detectEditOrReverseConflict(op, serverTx)
                    if (conflict != null) {
                        dao.updateStatus(
                            op.operationId,
                            SyncStatus.CONFLICT.value,
                            conflictMessage = conflict,
                            serverSnapshotJson = serverTx?.toSnapshotJson().orEmpty()
                        )
                        conflicts++
                        continue
                    }
                    when (val res = backend.reverseTransaction(op.targetTxId, op.reversalReason, op.expectedTxUpdatedAtMs, op.clientRequestId)) {
                        is BackendWriteResult.Synced -> {
                            dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverTxCode = res.txCode)
                            synced++
                        }
                        is BackendWriteResult.Conflict -> {
                            dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = res.message, serverSnapshotJson = res.serverSnapshotJson)
                            conflicts++
                        }
                        is BackendWriteResult.Failed -> {
                            dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = res.message)
                            failed++
                        }
                        BackendWriteResult.NotDeployed -> {
                            val fb = ledgerRepo.reverseTransaction(actorEmail, serverTx!!, worker, op.reversalReason, transactionsSnapshot)
                            fb.onSuccess {
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverTxCode = serverTx.txCode)
                                synced++
                            }.onFailure { err ->
                                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = err.localizedMessage.orEmpty())
                                failed++
                            }
                        }
                    }
                }
            }
        }
        return SyncFlushReport(synced, conflicts, failed)
    }

    suspend fun discardQueuedOperation(opId: String) = dao.deleteById(opId)

    suspend fun retryQueuedOperation(opId: String) =
        dao.updateStatus(opId, status = SyncStatus.PENDING_SYNC.value, lastError = "", conflictMessage = "")

    suspend fun clearSynced(ownerId: String) = dao.clearSynced(ownerId)

    /**
     * Pure conflict-detection check so both sync engine and JVM unit tests verify
     * that offline mutations never silently overwrite newer or reversed server records.
     */
    fun detectEditOrReverseConflict(op: QueuedOperationEntity, serverTx: LedgerTransaction?): String? {
        if (serverTx == null) return "Transaction no longer exists on server."
        if (serverTx.isReversed) return "Transaction ${serverTx.txCode} was already reversed on the server."
        val serverUpdatedMs = serverTx.updatedAt?.toDate()?.time ?: 0L
        if (op.expectedTxUpdatedAtMs > 0L && serverUpdatedMs > op.expectedTxUpdatedAtMs) {
            return "Transaction ${serverTx.txCode} was modified on another device (e.g., Web) while you were offline. Review before applying."
        }
        return null
    }

    private fun QueuedOperationEntity.toTxDraft(): TxDraft = TxDraft(
        workerId = workerId,
        date = date,
        time = time,
        type = TransactionType.fromValue(txType),
        amount = MoneyUtil.paiseToEditableRupees(amountPaise),
        description = description,
        workDetails = workDetails,
        paymentMethod = PaymentMethod.fromValue(paymentMethod),
        referenceNumber = referenceNumber,
        notes = notes,
        clientRequestId = clientRequestId
    )

    private fun LedgerTransaction.toSnapshotJson(): String = JSONObject().apply {
        put("txCode", txCode)
        put("type", type)
        put("amountPaise", amountPaise)
        put("date", date)
        put("status", status)
        put("description", description)
        put("reversalReason", reversalReason)
    }.toString()
}
