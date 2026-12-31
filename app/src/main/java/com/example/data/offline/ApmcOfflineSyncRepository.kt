package com.example.data.offline

import com.example.data.firebase.BackendWriteResult
import com.example.data.firebase.TrustedLedgerBackend
import com.example.data.model.ApmcPaymentMethod
import com.example.data.model.ApmcSale
import com.example.data.model.ArrivalDraft
import com.example.data.model.BuyerDraft
import com.example.data.model.BuyerPayment
import com.example.data.model.CashBankAccountDraft
import com.example.data.model.CashBankAccountType
import com.example.data.model.CommissionType
import com.example.data.model.CommodityDraft
import com.example.data.model.ExpenseKind
import com.example.data.model.ExpenseRecord
import com.example.data.model.FarmerDraft
import com.example.data.model.FarmerPayment
import com.example.data.model.SaleAllocation
import com.example.data.model.SaleAllocationDraft
import com.example.data.model.SaleDraft
import com.example.data.model.SyncStatus
import com.example.data.model.WeightUnit
import com.example.data.repository.ApmcRepository
import com.example.data.util.MoneyUtil
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

object ApmcOfflineOpType {
    const val RECORD_SALE = "RECORD_SALE"
    const val REVERSE_SALE = "REVERSE_SALE"
    const val RECORD_FARMER_PAYMENT = "RECORD_FARMER_PAYMENT"
    const val REVERSE_FARMER_PAYMENT = "REVERSE_FARMER_PAYMENT"
    const val RECORD_BUYER_PAYMENT = "RECORD_BUYER_PAYMENT"
    const val REVERSE_BUYER_PAYMENT = "REVERSE_BUYER_PAYMENT"
    const val RECORD_EXPENSE = "RECORD_EXPENSE"
    const val REVERSE_EXPENSE = "REVERSE_EXPENSE"
    const val RECORD_ARRIVAL = "RECORD_ARRIVAL"
    const val SAVE_FARMER = "SAVE_FARMER"
    const val SAVE_BUYER = "SAVE_BUYER"
    const val SAVE_COMMODITY = "SAVE_COMMODITY"
    const val SAVE_ACCOUNT = "SAVE_ACCOUNT"
}

/**
 * Coordinates the durable Room APMC offline queue with idempotency keys,
 * FIFO ordering, optimistic conflict detection, and trusted Cloud Functions fallback.
 */
class ApmcOfflineSyncRepository(
    private val dao: ApmcOfflineQueueDao,
    private val backend: TrustedLedgerBackend,
    private val apmcRepo: ApmcRepository
) {
    fun observeQueue(ownerId: String): Flow<List<ApmcQueuedOperationEntity>> =
        dao.observeAllForOwner(ownerId)

    fun observeUnsyncedCount(ownerId: String): Flow<Int> =
        dao.observeUnsyncedCount(ownerId)

    suspend fun enqueue(
        ownerId: String,
        collection: String,
        opType: String,
        summaryLabel: String,
        payload: JSONObject,
        targetDocId: String = "",
        expectedUpdatedAtMs: Long = 0L,
        idempotencyKey: String = ""
    ): ApmcQueuedOperationEntity {
        val key = idempotencyKey.ifBlank { MoneyUtil.generateSafeId("apmc_req") }
        dao.findByIdempotencyKey(key)?.let { return it }

        val payloadStr = payload.toString()
        val hash = com.example.data.export.ExportService.sha256Hex(payloadStr).take(16)
        val entity = ApmcQueuedOperationEntity(
            operationId = MoneyUtil.generateSafeId("aop"),
            ownerId = ownerId,
            idempotencyKey = key,
            collection = collection,
            opType = opType,
            targetDocId = targetDocId,
            summaryLabel = summaryLabel.take(180),
            payloadJson = payloadStr,
            expectedUpdatedAtMs = expectedUpdatedAtMs,
            expectedVersionHash = hash,
            status = SyncStatus.PENDING_SYNC.value
        )
        dao.insertIfAbsent(entity)
        return dao.findByIdempotencyKey(key) ?: entity
    }

    suspend fun enqueueSale(ownerId: String, draft: SaleDraft): ApmcQueuedOperationEntity {
        val key = draft.idempotencyKey.ifBlank { MoneyUtil.generateSafeId("apmc_sale") }
        val obj = JSONObject().apply {
            put("arrivalId", draft.arrivalId)
            put("date", draft.date.ifBlank { MoneyUtil.todayISO() })
            put("unit", draft.unit.value)
            put("otherDeductions", draft.otherDeductions)
            put("otherDeductionsNote", draft.otherDeductionsNote)
            put("overrideCommission", draft.overrideCommission)
            put("overrideCommissionAmount", draft.overrideCommissionAmount)
            put("overrideReason", draft.overrideReason)
            put("notes", draft.notes)
            put("idempotencyKey", key)
            put("allocations", JSONArray().apply {
                draft.allocations.forEach { a ->
                    put(JSONObject().apply {
                        put("buyerId", a.buyerId)
                        put("quantity", a.quantity)
                        put("rate", a.rate)
                        put("dueDate", a.dueDate)
                    })
                }
            })
        }
        return enqueue(
            ownerId = ownerId,
            collection = "sales",
            opType = ApmcOfflineOpType.RECORD_SALE,
            summaryLabel = "Sale (${draft.allocations.size} buyer(s), ${draft.unit.shortLabel})",
            payload = obj,
            idempotencyKey = key
        )
    }

    suspend fun enqueueFarmerPayment(
        ownerId: String,
        farmerId: String,
        farmerName: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        referenceNumber: String,
        isAdvance: Boolean,
        notes: String,
        idempotencyKey: String = ""
    ): ApmcQueuedOperationEntity {
        val key = idempotencyKey.ifBlank { MoneyUtil.generateSafeId("apmc_fpay") }
        val obj = JSONObject().apply {
            put("farmerId", farmerId)
            put("accountId", accountId)
            put("amountPaise", amountPaise)
            put("date", date.ifBlank { MoneyUtil.todayISO() })
            put("paymentMethod", method.value)
            put("referenceNumber", referenceNumber)
            put("isAdvance", isAdvance)
            put("notes", notes)
            put("idempotencyKey", key)
        }
        return enqueue(
            ownerId = ownerId,
            collection = "farmer_payments",
            opType = ApmcOfflineOpType.RECORD_FARMER_PAYMENT,
            summaryLabel = "Farmer payment ${MoneyUtil.formatINR(amountPaise)} to $farmerName",
            payload = obj,
            idempotencyKey = key
        )
    }

    suspend fun enqueueBuyerPayment(
        ownerId: String,
        buyerId: String,
        buyerName: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        referenceNumber: String,
        notes: String,
        idempotencyKey: String = ""
    ): ApmcQueuedOperationEntity {
        val key = idempotencyKey.ifBlank { MoneyUtil.generateSafeId("apmc_bpay") }
        val obj = JSONObject().apply {
            put("buyerId", buyerId)
            put("accountId", accountId)
            put("amountPaise", amountPaise)
            put("date", date.ifBlank { MoneyUtil.todayISO() })
            put("paymentMethod", method.value)
            put("referenceNumber", referenceNumber)
            put("notes", notes)
            put("idempotencyKey", key)
        }
        return enqueue(
            ownerId = ownerId,
            collection = "buyer_payments",
            opType = ApmcOfflineOpType.RECORD_BUYER_PAYMENT,
            summaryLabel = "Buyer collection ${MoneyUtil.formatINR(amountPaise)} from $buyerName",
            payload = obj,
            idempotencyKey = key
        )
    }

    suspend fun enqueueExpense(
        ownerId: String,
        kind: ExpenseKind,
        category: String,
        accountId: String,
        amountPaise: Long,
        date: String,
        method: ApmcPaymentMethod,
        description: String,
        referenceNumber: String,
        notes: String,
        idempotencyKey: String = ""
    ): ApmcQueuedOperationEntity {
        val key = idempotencyKey.ifBlank { MoneyUtil.generateSafeId("apmc_exp") }
        val obj = JSONObject().apply {
            put("kind", kind.value)
            put("category", category)
            put("accountId", accountId)
            put("amountPaise", amountPaise)
            put("date", date.ifBlank { MoneyUtil.todayISO() })
            put("paymentMethod", method.value)
            put("description", description)
            put("referenceNumber", referenceNumber)
            put("notes", notes)
            put("idempotencyKey", key)
        }
        return enqueue(
            ownerId = ownerId,
            collection = "expenses",
            opType = ApmcOfflineOpType.RECORD_EXPENSE,
            summaryLabel = "${kind.value.uppercase()} ${MoneyUtil.formatINR(amountPaise)} ($category)",
            payload = obj,
            idempotencyKey = key
        )
    }

    suspend fun flushPendingFifo(
        ownerId: String,
        salesSnapshot: List<ApmcSale> = emptyList(),
        allocationsSnapshot: List<SaleAllocation> = emptyList(),
        farmerPaymentsSnapshot: List<FarmerPayment> = emptyList(),
        buyerPaymentsSnapshot: List<BuyerPayment> = emptyList(),
        expensesSnapshot: List<ExpenseRecord> = emptyList()
    ): SyncFlushReport {
        val pending = dao.getPendingFifo(ownerId)
        var synced = 0
        var conflicts = 0
        var failed = 0

        for (op in pending) {
            dao.updateStatus(op.operationId, status = SyncStatus.SYNCING.value, incAttempt = 1)
            try {
                val p = JSONObject(op.payloadJson)
                when (op.opType) {
                    ApmcOfflineOpType.RECORD_SALE -> {
                        val allocs = mutableListOf<SaleAllocationDraft>()
                        val arr = p.optJSONArray("allocations")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val o = arr.optJSONObject(i) ?: continue
                                allocs.add(
                                    SaleAllocationDraft(
                                        buyerId = o.optString("buyerId"),
                                        quantity = o.optString("quantity"),
                                        rate = o.optString("rate"),
                                        dueDate = o.optString("dueDate")
                                    )
                                )
                            }
                        }
                        val draft = SaleDraft(
                            arrivalId = p.optString("arrivalId"),
                            date = p.optString("date"),
                            unit = WeightUnit.fromValue(p.optString("unit")),
                            allocations = allocs,
                            otherDeductions = p.optString("otherDeductions", "0"),
                            otherDeductionsNote = p.optString("otherDeductionsNote"),
                            overrideCommission = p.optBoolean("overrideCommission", false),
                            overrideCommissionAmount = p.optString("overrideCommissionAmount"),
                            overrideReason = p.optString("overrideReason"),
                            notes = p.optString("notes"),
                            idempotencyKey = op.idempotencyKey
                        )
                        when (val be = backend.recordApmcSale(p, op.idempotencyKey)) {
                            is BackendWriteResult.Synced -> {
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = be.txCode)
                                synced++
                            }
                            is BackendWriteResult.Conflict -> {
                                dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = be.message, serverSnapshotJson = be.serverSnapshotJson)
                                conflicts++
                            }
                            is BackendWriteResult.Failed -> {
                                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = be.message)
                                failed++
                            }
                            BackendWriteResult.NotDeployed -> {
                                val created = apmcRepo.recordSale(ownerId, draft)
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = created.saleCode)
                                synced++
                            }
                        }
                    }

                    ApmcOfflineOpType.REVERSE_SALE -> {
                        val server = salesSnapshot.firstOrNull { it.id == op.targetDocId }
                        val conflict = detectReversalConflict(
                            op = op,
                            exists = server != null,
                            isAlreadyReversed = server?.isReversed == true,
                            serverUpdatedAtMs = server?.updatedAt?.toDate()?.time ?: 0L,
                            code = server?.saleCode.orEmpty()
                        )
                        if (conflict != null) {
                            dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = conflict)
                            conflicts++
                            continue
                        }
                        val reason = p.optString("reason")
                        val restoreStock = p.optBoolean("restoreStock", true)
                        when (val be = backend.reverseApmcSale(op.targetDocId, reason, restoreStock, op.expectedUpdatedAtMs, op.idempotencyKey)) {
                            is BackendWriteResult.Synced -> {
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = be.txCode)
                                synced++
                            }
                            is BackendWriteResult.Conflict -> {
                                dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = be.message, serverSnapshotJson = be.serverSnapshotJson)
                                conflicts++
                            }
                            is BackendWriteResult.Failed -> {
                                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = be.message)
                                failed++
                            }
                            BackendWriteResult.NotDeployed -> {
                                apmcRepo.reverseSale(ownerId, server!!, reason, restoreStock)
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = server.saleCode)
                                synced++
                            }
                        }
                    }

                    ApmcOfflineOpType.RECORD_FARMER_PAYMENT -> {
                        when (val be = backend.recordApmcFarmerPayment(p, op.idempotencyKey)) {
                            is BackendWriteResult.Synced -> {
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = be.txCode)
                                synced++
                            }
                            is BackendWriteResult.Conflict -> {
                                dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = be.message)
                                conflicts++
                            }
                            is BackendWriteResult.Failed -> {
                                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = be.message)
                                failed++
                            }
                            BackendWriteResult.NotDeployed -> {
                                val created = apmcRepo.recordFarmerPayment(
                                    uid = ownerId,
                                    farmerId = p.optString("farmerId"),
                                    accountId = p.optString("accountId"),
                                    amountPaise = p.optLong("amountPaise"),
                                    date = p.optString("date"),
                                    method = ApmcPaymentMethod.fromValue(p.optString("paymentMethod")),
                                    referenceNumber = p.optString("referenceNumber"),
                                    isAdvance = p.optBoolean("isAdvance", false),
                                    notes = p.optString("notes"),
                                    idempotencyKey = op.idempotencyKey
                                )
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = created.paymentCode)
                                synced++
                            }
                        }
                    }

                    ApmcOfflineOpType.REVERSE_FARMER_PAYMENT -> {
                        val server = farmerPaymentsSnapshot.firstOrNull { it.id == op.targetDocId }
                        val conflict = detectReversalConflict(
                            op, server != null, server?.isReversed == true,
                            server?.updatedAt?.toDate()?.time ?: 0L, server?.paymentCode.orEmpty()
                        )
                        if (conflict != null) {
                            dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = conflict)
                            conflicts++
                            continue
                        }
                        apmcRepo.reverseFarmerPayment(ownerId, server!!, p.optString("reason"))
                        dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = server.paymentCode)
                        synced++
                    }

                    ApmcOfflineOpType.RECORD_BUYER_PAYMENT -> {
                        when (val be = backend.recordApmcBuyerPayment(p, op.idempotencyKey)) {
                            is BackendWriteResult.Synced -> {
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = be.txCode)
                                synced++
                            }
                            is BackendWriteResult.Conflict -> {
                                dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = be.message)
                                conflicts++
                            }
                            is BackendWriteResult.Failed -> {
                                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = be.message)
                                failed++
                            }
                            BackendWriteResult.NotDeployed -> {
                                val created = apmcRepo.recordBuyerCollection(
                                    uid = ownerId,
                                    buyerId = p.optString("buyerId"),
                                    accountId = p.optString("accountId"),
                                    amountPaise = p.optLong("amountPaise"),
                                    date = p.optString("date"),
                                    method = ApmcPaymentMethod.fromValue(p.optString("paymentMethod")),
                                    referenceNumber = p.optString("referenceNumber"),
                                    notes = p.optString("notes"),
                                    openAllocations = allocationsSnapshot,
                                    idempotencyKey = op.idempotencyKey
                                )
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = created.paymentCode)
                                synced++
                            }
                        }
                    }

                    ApmcOfflineOpType.REVERSE_BUYER_PAYMENT -> {
                        val server = buyerPaymentsSnapshot.firstOrNull { it.id == op.targetDocId }
                        val conflict = detectReversalConflict(
                            op, server != null, server?.isReversed == true,
                            server?.updatedAt?.toDate()?.time ?: 0L, server?.paymentCode.orEmpty()
                        )
                        if (conflict != null) {
                            dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = conflict)
                            conflicts++
                            continue
                        }
                        apmcRepo.reverseBuyerPayment(ownerId, server!!, p.optString("reason"))
                        dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = server.paymentCode)
                        synced++
                    }

                    ApmcOfflineOpType.RECORD_EXPENSE -> {
                        when (val be = backend.recordApmcExpense(p, op.idempotencyKey)) {
                            is BackendWriteResult.Synced -> {
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = be.txCode)
                                synced++
                            }
                            is BackendWriteResult.Conflict -> {
                                dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = be.message)
                                conflicts++
                            }
                            is BackendWriteResult.Failed -> {
                                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = be.message)
                                failed++
                            }
                            BackendWriteResult.NotDeployed -> {
                                val created = apmcRepo.recordExpenseOrIncome(
                                    uid = ownerId,
                                    kind = ExpenseKind.fromValue(p.optString("kind")),
                                    category = p.optString("category"),
                                    accountId = p.optString("accountId"),
                                    amountPaise = p.optLong("amountPaise"),
                                    date = p.optString("date"),
                                    method = ApmcPaymentMethod.fromValue(p.optString("paymentMethod")),
                                    description = p.optString("description"),
                                    referenceNumber = p.optString("referenceNumber"),
                                    notes = p.optString("notes"),
                                    idempotencyKey = op.idempotencyKey
                                )
                                dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = created.expenseCode)
                                synced++
                            }
                        }
                    }

                    ApmcOfflineOpType.REVERSE_EXPENSE -> {
                        val server = expensesSnapshot.firstOrNull { it.id == op.targetDocId }
                        val conflict = detectReversalConflict(
                            op, server != null, server?.isReversed == true,
                            server?.updatedAt?.toDate()?.time ?: 0L, server?.expenseCode.orEmpty()
                        )
                        if (conflict != null) {
                            dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = conflict)
                            conflicts++
                            continue
                        }
                        apmcRepo.reverseExpense(ownerId, server!!, p.optString("reason"))
                        dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = server.expenseCode)
                        synced++
                    }

                    ApmcOfflineOpType.RECORD_ARRIVAL -> {
                        val created = apmcRepo.recordArrival(
                            ownerId,
                            ArrivalDraft(
                                farmerId = p.optString("farmerId"),
                                commodityId = p.optString("commodityId"),
                                variety = p.optString("variety"),
                                date = p.optString("date"),
                                unit = WeightUnit.fromValue(p.optString("unit")),
                                bagCount = p.optString("bagCount", "0"),
                                grossWeight = p.optString("grossWeight"),
                                deductionWeight = p.optString("deductionWeight", "0"),
                                qualityGrade = p.optString("qualityGrade"),
                                vehicleNumber = p.optString("vehicleNumber"),
                                weighmentNote = p.optString("weighmentNote"),
                                notes = p.optString("notes")
                            )
                        )
                        dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = created.arrivalCode)
                        synced++
                    }

                    ApmcOfflineOpType.SAVE_FARMER -> {
                        val saved = apmcRepo.saveFarmer(
                            ownerId,
                            FarmerDraft(
                                id = p.optString("id").ifBlank { null },
                                fullName = p.optString("fullName"),
                                fatherName = p.optString("fatherName"),
                                village = p.optString("village"),
                                mobile = p.optString("mobile"),
                                address = p.optString("address"),
                                bankName = p.optString("bankName"),
                                bankAccountNumber = p.optString("bankAccountNumber"),
                                bankIfsc = p.optString("bankIfsc"),
                                notes = p.optString("notes"),
                                status = p.optString("status", "active")
                            )
                        )
                        dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = saved.farmerCode)
                        synced++
                    }

                    ApmcOfflineOpType.SAVE_BUYER -> {
                        val saved = apmcRepo.saveBuyer(
                            ownerId,
                            BuyerDraft(
                                id = p.optString("id").ifBlank { null },
                                businessName = p.optString("businessName"),
                                ownerName = p.optString("ownerName"),
                                mobile = p.optString("mobile"),
                                address = p.optString("address"),
                                village = p.optString("village"),
                                gstin = p.optString("gstin"),
                                notes = p.optString("notes"),
                                status = p.optString("status", "active")
                            )
                        )
                        dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = saved.buyerCode)
                        synced++
                    }

                    ApmcOfflineOpType.SAVE_COMMODITY -> {
                        val saved = apmcRepo.saveCommodity(
                            ownerId,
                            CommodityDraft(
                                id = p.optString("id").ifBlank { null },
                                name = p.optString("name"),
                                code = p.optString("code"),
                                defaultUnit = WeightUnit.fromValue(p.optString("defaultUnit")),
                                commissionType = CommissionType.fromValue(p.optString("commissionType")),
                                commissionPercent = p.optString("commissionPercent", "2"),
                                commissionFixed = p.optString("commissionFixed"),
                                effectiveFrom = p.optString("effectiveFrom"),
                                note = p.optString("note")
                            )
                        )
                        dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = saved.code)
                        synced++
                    }

                    ApmcOfflineOpType.SAVE_ACCOUNT -> {
                        val saved = apmcRepo.saveCashBankAccount(
                            ownerId,
                            CashBankAccountDraft(
                                id = p.optString("id").ifBlank { null },
                                name = p.optString("name"),
                                accountCode = p.optString("accountCode"),
                                accountType = CashBankAccountType.fromValue(p.optString("accountType")),
                                accountNumber = p.optString("accountNumber"),
                                ifsc = p.optString("ifsc"),
                                openingBalance = p.optString("openingBalance", "0")
                            )
                        )
                        dao.updateStatus(op.operationId, SyncStatus.SYNCED.value, serverDocCode = saved.accountCode)
                        synced++
                    }

                    else -> {
                        dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = "Unsupported offline APMC opType: ${op.opType}")
                        failed++
                    }
                }
            } catch (e: IllegalStateException) {
                // Precondition / stock / already-reversed mismatch -> surface as Conflict for review
                dao.updateStatus(op.operationId, SyncStatus.CONFLICT.value, conflictMessage = e.localizedMessage ?: "Server conflict.")
                conflicts++
            } catch (e: Exception) {
                dao.updateStatus(op.operationId, SyncStatus.FAILED.value, lastError = e.localizedMessage ?: "Sync error.")
                failed++
            }
        }
        return SyncFlushReport(synced, conflicts, failed)
    }

    /**
     * Pure conflict-detection check so queued reversals never silently overwrite
     * newer or already-reversed APMC records on the server.
     */
    fun detectReversalConflict(
        op: ApmcQueuedOperationEntity,
        exists: Boolean,
        isAlreadyReversed: Boolean,
        serverUpdatedAtMs: Long,
        code: String
    ): String? {
        if (!exists) return "APMC record (${op.targetDocId}) no longer exists on server."
        if (isAlreadyReversed) return "APMC record $code was already reversed on the server."
        if (op.expectedUpdatedAtMs > 0L && serverUpdatedAtMs > op.expectedUpdatedAtMs) {
            return "APMC record $code was modified on another device while offline. Review before retrying."
        }
        return null
    }

    suspend fun retry(opId: String) =
        dao.updateStatus(opId, status = SyncStatus.PENDING_SYNC.value, lastError = "", conflictMessage = "")

    suspend fun discard(opId: String) = dao.deleteById(opId)

    suspend fun clearSynced(ownerId: String) = dao.clearSynced(ownerId)
}
