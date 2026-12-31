package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.ApmcBackupCodec
import com.example.data.export.ApmcBackupSnapshot
import com.example.data.export.ExportService
import com.example.data.firebase.TrustedLedgerBackend
import com.example.data.firebase.friendlyFirestoreMessage
import com.example.data.i18n.ApmcStrings
import com.example.data.i18n.stringsEn
import com.example.data.i18n.stringsGu
import com.example.data.i18n.stringsHi
import com.example.data.i18n.tr
import com.example.data.model.AccountingEntry
import com.example.data.model.AiActionStatus
import com.example.data.model.AiMessage
import com.example.data.model.AiPendingAction
import com.example.data.model.AiPendingAddItem
import com.example.data.model.AiStatementTarget
import com.example.data.model.ApmcSale
import com.example.data.model.AppLanguage
import com.example.data.model.Arrival
import com.example.data.model.ArrivalWeight
import com.example.data.model.BusinessProfile
import com.example.data.model.Buyer
import com.example.data.model.BuyerPayment
import com.example.data.model.BuyerPaymentAllocationItem
import com.example.data.model.CashBankAccount
import com.example.data.model.CommissionRecord
import com.example.data.model.CommissionRuleEntry
import com.example.data.model.Commodity
import com.example.data.model.ExpenseRecord
import com.example.data.model.Farmer
import com.example.data.model.FarmerPayment
import com.example.data.model.FarmerSettlement
import com.example.data.model.JournalLine
import com.example.data.model.LedgerTransaction
import com.example.data.model.OperatorModule
import com.example.data.model.PaymentMethod
import com.example.data.model.PendingOpStatus
import com.example.data.model.PendingWorkflow
import com.example.data.model.PendingWorkflowDependency
import com.example.data.model.SaleAllocation
import com.example.data.model.ToastType
import com.example.data.model.TransactionType
import com.example.data.model.UniversalPendingOp
import com.example.data.model.WeightUnit
import com.example.data.model.Worker
import com.example.data.model.WorkerDraft
import com.example.data.model.WorkflowDependencyKind
import com.example.data.offline.ApmcOfflineOpType
import com.example.data.offline.ApmcOfflineSyncRepository
import com.example.data.offline.ApmcQueuedOperationEntity
import com.example.data.offline.OfflineQueueDatabase
import com.example.data.repository.AiToolExecutionState
import com.example.data.repository.AiToolExecutor
import com.example.data.repository.ApmcAiToolExecutor
import com.example.data.repository.ApmcLiveSnapshot
import com.example.data.repository.ApmcRepository
import com.example.data.repository.PendingActionCodec
import com.example.data.repository.PendingWorkflowCodec
import com.example.data.util.ApmcMath
import com.example.ui.components.ConfirmCardFormatter
import com.example.ui.components.buildMarkdownAnnotatedString
import com.example.viewmodel.AiAutoContinuePolicy
import com.example.viewmodel.LedgerViewModel
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Comprehensive verification tests for Phases 1-6 gap closures:
 * - Phase 1: Schema v3 AES-256-GCM backup/restore covering all 14 APMC collections
 * - Phase 2: APMC Room offline queue schema, idempotency, FIFO ordering, conflict detection
 * - Phase 3: Multi-buyer AI record_sale tool (single op, explicit rates, stock guard, missing buyer workflow)
 * - Phase 4: Universal missing-record workflow codec + Worker MISSING_DEPENDENCY
 * - Phase 5: Persistent confirmation cards codec for all 13 AiPendingAction subtypes + guards
 * - Phase 6: 100% EN/GU/HI key parity & placeholder parity in ApmcStrings and StringsEn/Gu/Hi
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseGapClosureTest {

    private val ownerId = "owner_uid_v3"
    private val profile = BusinessProfile(ownerId = ownerId, businessName = "BHARAT TRADERS", ownerName = "Lisan")

    private fun sampleApmcSnapshot(): ApmcBackupSnapshot = ApmcBackupSnapshot(
        farmers = listOf(Farmer(id = "f1", ownerId = ownerId, farmerCode = "FRM-0001", fullName = "Kishore Patel", village = "Morbi")),
        buyers = listOf(
            Buyer(id = "b1", ownerId = ownerId, buyerCode = "BUY-0001", businessName = "Patel Agro", village = "Rajkot"),
            Buyer(id = "b2", ownerId = ownerId, buyerCode = "BUY-0002", businessName = "Mehta Mills", village = "Gondal")
        ),
        commodities = listOf(
            Commodity(
                id = "c1", ownerId = ownerId, code = "CMD-01", name = "Cotton", defaultUnit = "kg",
                commissionType = "percent", commissionRateBps = 200L, effectiveFrom = "2026-01-01",
                commissionHistory = listOf(CommissionRuleEntry("2026-01-01", "percent", 200L, 0L, "Default"))
            )
        ),
        cashBankAccounts = listOf(CashBankAccount(id = "acc1", ownerId = ownerId, accountCode = "ACC-01", name = "Cash Drawer", accountType = "cash", openingBalancePaise = 100_000L, currentBalancePaise = 100_000L)),
        arrivals = listOf(Arrival(id = "ar1", ownerId = ownerId, arrivalCode = "ARV-0001", farmerId = "f1", farmerName = "Kishore Patel", commodityId = "c1", commodityName = "Cotton", date = "2026-12-20", unit = "kg", bagCount = 10, grossWeightGrams = 100_000L, deductionGrams = 0L, netWeightGrams = 100_000L, remainingWeightGrams = 100_000L, status = "open")),
        arrivalWeights = listOf(ArrivalWeight(id = "aw1", ownerId = ownerId, arrivalId = "ar1", date = "2026-12-20", bagCount = 10, grossWeightGrams = 100_000L, netWeightGrams = 100_000L)),
        sales = listOf(ApmcSale(id = "s1", ownerId = ownerId, saleCode = "SAL-0001", arrivalId = "ar1", arrivalCode = "ARV-0001", farmerId = "f1", farmerName = "Kishore Patel", commodityId = "c1", commodityName = "Cotton", date = "2026-12-21", unit = "kg", totalWeightGrams = 50_000L, grossSalePaise = 500_000L, commissionPaise = 10_000L, netFarmerPayablePaise = 490_000L, allocationCount = 2L)),
        saleAllocations = listOf(SaleAllocation(id = "al1", ownerId = ownerId, saleId = "s1", saleCode = "SAL-0001", arrivalId = "ar1", farmerId = "f1", buyerId = "b1", buyerBusinessName = "Patel Agro", commodityId = "c1", date = "2026-12-21", dueDate = "2026-12-28", unit = "kg", quantityGrams = 30_000L, ratePaisePerUnit = 10_000L, grossAmountPaise = 300_000L, outstandingPaise = 300_000L)),
        farmerSettlements = listOf(FarmerSettlement(id = "fs1", ownerId = ownerId, settlementCode = "FS-0001", saleId = "s1", saleCode = "SAL-0001", arrivalId = "ar1", farmerId = "f1", grossSalePaise = 500_000L, commissionPaise = 10_000L, netPayablePaise = 490_000L)),
        farmerPayments = listOf(FarmerPayment(id = "fp1", ownerId = ownerId, paymentCode = "FP-0001", farmerId = "f1", accountId = "acc1", date = "2026-12-22", amountPaise = 100_000L)),
        buyerPayments = listOf(BuyerPayment(id = "bp1", ownerId = ownerId, paymentCode = "BP-0001", buyerId = "b1", accountId = "acc1", date = "2026-12-22", amountPaise = 150_000L, allocatedPaise = 150_000L, allocations = listOf(BuyerPaymentAllocationItem("al1", "s1", "SAL-0001", 150_000L)))),
        commissionRecords = listOf(CommissionRecord(id = "cr1", ownerId = ownerId, saleId = "s1", saleCode = "SAL-0001", arrivalId = "ar1", farmerId = "f1", commodityId = "c1", date = "2026-12-21", grossSalePaise = 500_000L, commissionPaise = 10_000L)),
        expenses = listOf(ExpenseRecord(id = "ex1", ownerId = ownerId, expenseCode = "EX-0001", kind = "expense", category = "Hamali", accountId = "acc1", date = "2026-12-22", amountPaise = 5_000L)),
        accountingEntries = listOf(
            AccountingEntry(
                id = "je1", ownerId = ownerId, entryCode = "JE-0001", date = "2026-12-21", refType = "sale", refId = "s1",
                totalDebitPaise = 500_000L, totalCreditPaise = 500_000L,
                lines = listOf(
                    JournalLine("BUYER_RECEIVABLE", "b1", "Patel Agro", debitPaise = 500_000L, creditPaise = 0L),
                    JournalLine("FARMER_PAYABLE", "f1", "Kishore Patel", debitPaise = 0L, creditPaise = 490_000L),
                    JournalLine("COMMISSION_INCOME", "", "Commission", debitPaise = 0L, creditPaise = 10_000L)
                )
            )
        )
    )

    // ─── PHASE 1: Complete v3 AES-256-GCM APMC backup & restore ───────────────

    @Test
    fun phase1_backupV3_all14ApmcCollections_roundTripAndPreview() {
        val snap = sampleApmcSnapshot()
        assertEquals(14, ApmcBackupCodec.ALL_COLLECTIONS.size)
        val workers = listOf(Worker(id = "w1", workerCode = "BT-0001", fullName = "Ramesh", village = "Morbi"))
        val txs = listOf(LedgerTransaction(id = "t1", txCode = "TX-1", workerId = "w1", type = "credit", amountPaise = 25_000L, date = "2026-12-20"))

        val (plainJson, _) = ExportService.buildBackupJsonV3(ownerId, profile, workers, txs, emptyList(), snap)
        val enc = ExportService.encryptAesGcmV3(
            plainText = plainJson,
            ownerId = ownerId,
            workerCount = workers.size,
            txCount = txs.size,
            auditCount = 0,
            apmcCounts = snap.collectionCounts(),
            passphrase = "VaultPassword#99"
        )

        val outer = JSONObject(enc)
        assertEquals(3, outer.getInt("schemaVersion"))
        assertEquals(ownerId, outer.getString("ownerId"))

        // Reject wrong owner / wrong pass / tampered ciphertext
        assertTrue(ExportService.decodeAndVerifyBackup(enc, "other_owner", "VaultPassword#99") is ExportService.BackupDecodeResult.Failure)
        assertTrue(ExportService.decodeAndVerifyBackup(enc, ownerId, "WrongPass") is ExportService.BackupDecodeResult.Failure)
        val tampered = JSONObject(enc).apply { put("ciphertext", getString("ciphertext").dropLast(8)) }.toString()
        assertTrue(ExportService.decodeAndVerifyBackup(tampered, ownerId, "VaultPassword#99") is ExportService.BackupDecodeResult.Failure)

        // Happy path decode
        val decoded = ExportService.decodeAndVerifyBackup(enc, ownerId, "VaultPassword#99") as ExportService.BackupDecodeResult.Success
        assertEquals(3, decoded.schemaVersion)
        val restored = ApmcBackupCodec.decodeSnapshot(decoded.payload.optJSONObject("apmc"))
        assertEquals(snap.totalRecords, restored.totalRecords)
        assertEquals("Kishore Patel", restored.farmers.first().fullName)
        assertEquals(150_000L, restored.buyerPayments.first().allocations.first().appliedPaise)
        assertEquals(500_000L, restored.accountingEntries.first().totalDebitPaise)
        assertEquals(500_000L, restored.accountingEntries.first().totalCreditPaise)

        // Pre-restore preview counts new vs skipped accurately
        val preview = ApmcBackupCodec.computeRestorePreview(
            decoded = decoded,
            existingWorkerIds = setOf("w1"),
            existingTxIds = emptySet(),
            existingApmcIds = mapOf("farmers" to setOf("f1"))
        )
        assertTrue(preview.canProceed)
        assertEquals(0, preview.newWorkers)
        assertEquals(1, preview.skippedWorkers)
        assertEquals(1, preview.newTransactions)
        assertEquals(0, preview.newApmcByCollection["farmers"] ?: 0)
        assertEquals(1, preview.skippedApmcByCollection["farmers"])
        assertEquals(2, preview.newApmcByCollection["buyers"])
    }

    @Test
    fun phase1_restorePreview_blocksUnbalancedJournalAndInvalidTransactionAmount() {
        val badSnap = sampleApmcSnapshot().copy(
            accountingEntries = listOf(
                AccountingEntry(
                    id = "je_bad", ownerId = ownerId, entryCode = "JE-BAD", date = "2026-12-21",
                    totalDebitPaise = 500_000L, totalCreditPaise = 400_000L,
                    lines = listOf(
                        JournalLine("BUYER_RECEIVABLE", "b1", debitPaise = 500_000L, creditPaise = 0L),
                        JournalLine("FARMER_PAYABLE", "f1", debitPaise = 0L, creditPaise = 400_000L)
                    )
                )
            )
        )
        val badTx = listOf(LedgerTransaction(id = "t_bad", txCode = "TX-BAD", workerId = "w1", amountPaise = -100L))
        val (plainJson, _) = ExportService.buildBackupJsonV3(ownerId, profile, emptyList(), badTx, emptyList(), badSnap)
        val decoded = ExportService.decodeAndVerifyBackup(plainJson, ownerId, null) as ExportService.BackupDecodeResult.Success

        val preview = ApmcBackupCodec.computeRestorePreview(decoded, emptySet(), emptySet(), emptyMap())
        assertTrue("Expected validation errors", preview.validationErrors.isNotEmpty())
        assertTrue(!preview.canProceed)
    }

    // ─── PHASE 2: APMC Room offline queue, idempotency, FIFO & conflicts ──────

    @Test
    fun phase2_apmcOfflineQueue_idempotencyFifoAndConflictDetection() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, OfflineQueueDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.apmcQueueDao()
            val op1 = ApmcQueuedOperationEntity(
                operationId = "op_1", ownerId = ownerId, idempotencyKey = "idem_same",
                collection = "sales", opType = ApmcOfflineOpType.RECORD_SALE,
                summaryLabel = "Sale 1", payloadJson = "{}", createdAtMs = 100L
            )
            val opDup = op1.copy(operationId = "op_dup", summaryLabel = "Sale 1 dup", createdAtMs = 150L)
            val op2 = ApmcQueuedOperationEntity(
                operationId = "op_2", ownerId = ownerId, idempotencyKey = "idem_2",
                collection = "farmer_payments", opType = ApmcOfflineOpType.RECORD_FARMER_PAYMENT,
                summaryLabel = "Pay 2", payloadJson = "{}", createdAtMs = 200L
            )

            dao.insertIfAbsent(op2)
            dao.insertIfAbsent(op1)
            dao.insertIfAbsent(opDup) // duplicate idempotency key must be ignored

            val fifo = dao.getPendingFifo(ownerId)
            assertEquals(listOf("op_1", "op_2"), fifo.map { it.operationId })

            // Conflict detection checks
            if (com.google.firebase.FirebaseApp.getApps(ctx).isEmpty()) {
                com.google.firebase.FirebaseApp.initializeApp(
                    ctx,
                    com.google.firebase.FirebaseOptions.Builder()
                        .setApplicationId("1:1234567890:android:testappid")
                        .setApiKey("test-api-key")
                        .setProjectId("test-project-id")
                        .build()
                )
            }
            val syncRepo = ApmcOfflineSyncRepository(dao, TrustedLedgerBackend(), ApmcRepository(ctx))
            val revOp = op1.copy(targetDocId = "s1", expectedUpdatedAtMs = 5_000L)
            assertNotNull(syncRepo.detectReversalConflict(revOp, exists = false, isAlreadyReversed = false, serverUpdatedAtMs = 0L, code = "SAL-1"))
            assertNotNull(syncRepo.detectReversalConflict(revOp, exists = true, isAlreadyReversed = true, serverUpdatedAtMs = 4_000L, code = "SAL-1"))
            assertNotNull(syncRepo.detectReversalConflict(revOp, exists = true, isAlreadyReversed = false, serverUpdatedAtMs = 9_000L, code = "SAL-1"))
            assertNull(syncRepo.detectReversalConflict(revOp, exists = true, isAlreadyReversed = false, serverUpdatedAtMs = 5_000L, code = "SAL-1"))
        } finally {
            db.close()
        }
    }

    // ─── PHASE 3: Multi-buyer AI record_sale tool ─────────────────────────────

    @Test
    fun phase3_multiBuyerAiRecordSale_stagesSingleOp_blocksOversellAndMissingRate() {
        val snap = ApmcLiveSnapshot(
            farmers = listOf(Farmer(id = "f1", farmerCode = "FRM-0001", fullName = "Kishore")),
            buyers = listOf(
                Buyer(id = "b1", buyerCode = "BUY-0001", businessName = "Patel Agro"),
                Buyer(id = "b2", buyerCode = "BUY-0002", businessName = "Mehta Mills")
            ),
            commodities = listOf(Commodity(id = "c1", name = "Cotton", defaultUnit = "kg", commissionType = "percent", commissionRateBps = 200L)),
            arrivals = listOf(Arrival(id = "ar1", arrivalCode = "ARV-0001", farmerId = "f1", farmerName = "Kishore", commodityId = "c1", commodityName = "Cotton", unit = "kg", netWeightGrams = 100_000L, remainingWeightGrams = 100_000L, status = "open"))
        )

        // 1) Valid multi-buyer sale: 40 kg @ ₹100 + 30 kg @ ₹110 = ₹4,000 + ₹3,300 = ₹7,300
        val ctxOk = ApmcAiToolExecutor.MutableContext("Sell lot ARV-0001 to Patel Agro and Mehta Mills", snap)
        val resOk = ApmcAiToolExecutor.executeTool(
            "record_sale",
            mapOf(
                "arrivalCodeOrId" to "ARV-0001",
                "unit" to "kg",
                "allocations" to JSONArray()
                    .put(JSONObject().put("buyerNameOrId", "Patel Agro").put("quantity", "40").put("rateRupeesPerUnit", "100"))
                    .put(JSONObject().put("buyerNameOrId", "Mehta Mills").put("quantity", "30").put("rateRupeesPerUnit", "110"))
            ),
            ctxOk
        )
        assertEquals("STAGED_FOR_CONFIRMATION", resOk.getString("status"))
        assertEquals(1, ctxOk.universalOps.size)
        val op = ctxOk.universalOps.first()
        assertEquals("record_sale", op.opType)
        assertTrue(op.title.contains("2 buyers"))
        assertTrue(op.proposedValues.keys.any { it.contains("Patel Agro") })
        assertTrue(op.proposedValues.keys.any { it.contains("Mehta Mills") })
        assertEquals("₹7,300.00", op.proposedValues["Gross Sale"])
        assertEquals("₹146.00", op.proposedValues["Commission"])
        assertEquals("₹7,154.00", op.proposedValues["Net Farmer Payable"])
        assertEquals(2, JSONObject(op.payloadJson).getJSONArray("allocations").length())

        // 2) Missing explicit rate must be rejected (never invent rates)
        val ctxNoRate = ApmcAiToolExecutor.MutableContext("Sell without rate", snap)
        val resNoRate = ApmcAiToolExecutor.executeTool(
            "record_sale",
            mapOf(
                "arrivalCodeOrId" to "ARV-0001",
                "unit" to "kg",
                "allocations" to JSONArray()
                    .put(JSONObject().put("buyerNameOrId", "Patel Agro").put("quantity", "40").put("rateRupeesPerUnit", ""))
            ),
            ctxNoRate
        )
        assertTrue(resNoRate.has("error"))
        assertTrue(ctxNoRate.universalOps.isEmpty())

        // 3) Overselling remaining stock must be blocked
        val ctxOver = ApmcAiToolExecutor.MutableContext("Sell 150kg from 100kg lot", snap)
        val resOver = ApmcAiToolExecutor.executeTool(
            "record_sale",
            mapOf(
                "arrivalCodeOrId" to "ARV-0001",
                "unit" to "kg",
                "allocations" to JSONArray()
                    .put(JSONObject().put("buyerNameOrId", "Patel Agro").put("quantity", "90").put("rateRupeesPerUnit", "100"))
                    .put(JSONObject().put("buyerNameOrId", "Mehta Mills").put("quantity", "60").put("rateRupeesPerUnit", "110"))
            ),
            ctxOver
        )
        assertTrue(resOver.has("error"))
        assertTrue(ctxOver.universalOps.isEmpty())

        // 4) Missing 2nd buyer triggers MISSING_DEPENDENCY preserving full allocations array
        val ctxMissing = ApmcAiToolExecutor.MutableContext("Sell to Patel Agro and Unknown Traders", snap)
        val resMissing = ApmcAiToolExecutor.executeTool(
            "record_sale",
            mapOf(
                "arrivalCodeOrId" to "ARV-0001",
                "unit" to "kg",
                "allocations" to JSONArray()
                    .put(JSONObject().put("buyerNameOrId", "Patel Agro").put("quantity", "40").put("rateRupeesPerUnit", "100"))
                    .put(JSONObject().put("buyerNameOrId", "Unknown Traders").put("quantity", "30").put("rateRupeesPerUnit", "110"))
            ),
            ctxMissing
        )
        assertEquals("MISSING_DEPENDENCY", resMissing.getString("status"))
        val wf = ctxMissing.missingWorkflowProposal
        assertNotNull(wf)
        assertEquals("allocations[1].buyerNameOrId", wf!!.missingDependencies.first().argSlot)
        assertEquals(2, JSONObject(wf.originalArgsJson).getJSONArray("allocations").length())
    }

    // ─── PHASE 4: Missing-record workflow codec & Worker dependency ───────────

    @Test
    fun phase4_pendingWorkflowCodec_roundTripAndNestedArrayPatching() {
        val origArgs = JSONObject()
            .put("arrivalCodeOrId", "ARV-0001")
            .put(
                "allocations", JSONArray()
                    .put(JSONObject().put("buyerNameOrId", "b1").put("quantity", "40").put("rateRupeesPerUnit", "100"))
                    .put(JSONObject().put("buyerNameOrId", "Unknown Traders").put("quantity", "30").put("rateRupeesPerUnit", "110"))
            )
            .toString()

        val wf = PendingWorkflow(
            workflowId = "wf_1",
            originalMessage = "Sell lot to both",
            originalToolName = "record_sale",
            originalArgsJson = origArgs,
            missingDependencies = listOf(
                PendingWorkflowDependency(
                    kind = WorkflowDependencyKind.BUYER,
                    requestedName = "Unknown Traders",
                    whyNeeded = "Buyer required for allocation #2",
                    requiredFields = listOf("businessName", "village"),
                    argSlot = "allocations[1].buyerNameOrId"
                )
            )
        )
        val restored = PendingWorkflowCodec.fromJson(PendingWorkflowCodec.toJson(wf))
        assertNotNull(restored)
        assertEquals("wf_1", restored!!.workflowId)
        assertEquals(WorkflowDependencyKind.BUYER, restored.missingDependencies.first().kind)

        val patched = PendingWorkflowCodec.patchOriginalArgs(
            restored.originalArgsJson,
            mapOf("allocations[1].buyerNameOrId" to "b_new_99")
        )
        assertEquals("b1", patched.getJSONArray("allocations").getJSONObject(0).getString("buyerNameOrId"))
        assertEquals("b_new_99", patched.getJSONArray("allocations").getJSONObject(1).getString("buyerNameOrId"))

        // Also verify Worker array slot patching
        val workerArgs = JSONObject().put("items", JSONArray().put(JSONObject().put("workerId", "Ghost Worker").put("amountRupees", "500"))).toString()
        val patchedWorker = PendingWorkflowCodec.patchOriginalArgs(workerArgs, mapOf("items[0].workerId" to "w_real_1"))
        assertEquals("w_real_1", patchedWorker.getJSONArray("items").getJSONObject(0).getString("workerId"))
    }

    @Test
    fun phase4_workerToolExecutor_missingWorkerEmitsWorkflowProposal() {
        val state = AiToolExecutionState(
            profile = profile,
            workers = listOf(Worker(id = "w1", workerCode = "BT-0001", fullName = "Suresh", village = "Morbi")),
            transactions = emptyList(),
            backupHistory = emptyList()
        )
        val items = JsonArray(
            listOf(
                JsonObject(
                    mapOf(
                        "workerId" to JsonPrimitive("Mahesh New"),
                        "type" to JsonPrimitive("credit"),
                        "amountRupees" to JsonPrimitive("1200")
                    )
                )
            )
        )
        val res = AiToolExecutor.execute("add_transaction", mapOf("items" to items), state)
        assertEquals("MISSING_DEPENDENCY", res["status"]?.jsonPrimitive?.contentOrNull)
        val wf = state.missingWorkflowProposal
        assertNotNull(wf)
        assertEquals(WorkflowDependencyKind.WORKER, wf!!.missingDependencies.first().kind)
        assertEquals("items[0].workerId", wf.missingDependencies.first().argSlot)
    }

    // ─── PHASE 5: Persistent confirmation cards for all 13 subtypes ──────────

    @Test
    fun phase5_pendingActionCodec_roundTripsAll13Subtypes_andEnforcesGuards() {
        val all13: List<AiPendingAction> = listOf(
            AiPendingAction.AddTransactions(
                "a1",
                listOf(AiPendingAddItem("c1", "w1", "BT-1", "Suresh", "Morbi", TransactionType.CREDIT, 50_000L, "2026-12-20", "10:00", "Work", "", PaymentMethod.CASH, "", "", 0L, 50_000L))
            ),
            AiPendingAction.EditTransaction(
                "a2", "tx1", "TX-1", "w1", "BT-1", "Suresh", "Morbi",
                TransactionType.CREDIT, 50_000L, "2026-12-20", "Old", PaymentMethod.CASH,
                TransactionType.CREDIT, 60_000L, "2026-12-20", "10:00", "New", "", PaymentMethod.UPI, "REF1", "", 50_000L, 60_000L, 1234L
            ),
            AiPendingAction.ReverseTransaction(
                "a3", "tx1", "TX-1", "w1", "BT-1", "Suresh", "Morbi",
                TransactionType.CREDIT, 50_000L, "2026-12-20", "Old", PaymentMethod.CASH, "Duplicate", 50_000L, 0L, 1234L
            ),
            AiPendingAction.GenerateStatements(
                "a4",
                listOf(AiStatementTarget("w1", "BT-1", "Suresh", "Morbi", "9876543210", "2026-12-01", "2026-12-31"))
            ),
            AiPendingAction.ShareStatement(
                "a5", "w1", "BT-1", "Suresh", "Morbi", "919876543210", "2026-12-01", "2026-12-31", "Statement", "Preview", false
            ),
            AiPendingAction.CreateWorker(
                "a6", "Rahul", "9999999999", "Morbi", "", "", "Morbi", "Gujarat", "", "Mason", "", 0L, "receivable", ""
            ),
            AiPendingAction.UpdateWorker(
                "a7", "w1", "BT-1", "Suresh", listOf("Village -> Rajkot"),
                WorkerDraft(id = "w1", fullName = "Suresh", village = "Rajkot"), 0L, 1234L
            ),
            AiPendingAction.ToggleWorkerStatus("a8", "w1", "BT-1", "Suresh", "active", "inactive", 50_000L),
            AiPendingAction.DeleteWorker("a9", "w1", "BT-1", "Suresh", "Morbi", 0L, 0L, true),
            AiPendingAction.GenerateBusinessReportPdf("a10", "outstanding", "Outstanding", "2026-12-01", "2026-12-31", ""),
            AiPendingAction.CreateBackup("a11", true, true, 10, 50),
            AiPendingAction.RestoreBackup("a12", "drive.json", "{\"schemaVersion\":3}", 10, 50, 3, listOf("warn")),
            AiPendingAction.UpdateSettings("a13", listOf("Lang -> GU"), mapOf("businessName" to "BHARAT TRADERS"), "gu", "dark", "daily")
        )
        assertEquals(13, all13.size)
        val now = 1_000_000L
        val json = PendingActionCodec.serialize(all13, ownerId = ownerId, createdAtMs = now, ttlMs = 600_000L)
        val envelopes = PendingActionCodec.parseEnvelopes(json)
        assertEquals(13, envelopes.size)
        assertEquals(all13.map { it::class }, envelopes.map { it.action::class })
        assertTrue(envelopes.all { it.ownerId == ownerId && it.expiresAtMs == now + 600_000L })

        // Guards: single-use, owner mismatch, expiry, replay block
        assertNull(PendingActionCodec.validateBeforeExecute(AiActionStatus.PENDING, now + 600_000L, ownerId, ownerId, "k1", { false }, now))
        assertNotNull(PendingActionCodec.validateBeforeExecute(AiActionStatus.SAVED, now + 600_000L, ownerId, ownerId, "k1", { false }, now))
        assertNotNull(PendingActionCodec.validateBeforeExecute(AiActionStatus.PENDING, now + 600_000L, ownerId, "wrong_owner", "k1", { false }, now))
        assertNotNull(PendingActionCodec.validateBeforeExecute(AiActionStatus.PENDING, now - 1L, ownerId, ownerId, "k1", { false }, now))
        assertNotNull(PendingActionCodec.validateBeforeExecute(AiActionStatus.PENDING, now + 600_000L, ownerId, ownerId, "k1", { it == "k1" }, now))
    }

    // ─── PHASE 6: Exact EN/GU/HI key & placeholder parity ─────────────────────

    @Test
    fun phase6_apmcAndCoreStrings_haveExactEnGuHiParity() {
        val enKeys = ApmcStrings.keysFor(AppLanguage.EN)
        val guKeys = ApmcStrings.keysFor(AppLanguage.GU)
        val hiKeys = ApmcStrings.keysFor(AppLanguage.HI)
        assertEquals("Missing GU APMC keys: ${enKeys - guKeys}", emptySet<String>(), enKeys - guKeys)
        assertEquals("Extra GU APMC keys: ${guKeys - enKeys}", emptySet<String>(), guKeys - enKeys)
        assertEquals("Missing HI APMC keys: ${enKeys - hiKeys}", emptySet<String>(), enKeys - hiKeys)
        assertEquals("Extra HI APMC keys: ${hiKeys - enKeys}", emptySet<String>(), hiKeys - enKeys)

        val tokenRegex = Regex("\\{[a-z]+}")
        enKeys.forEach { k ->
            val enVal = ApmcStrings.tr(AppLanguage.EN, k)
            val guVal = ApmcStrings.tr(AppLanguage.GU, k)
            val hiVal = ApmcStrings.tr(AppLanguage.HI, k)
            assertTrue("Blank EN value for $k", enVal.isNotBlank())
            assertTrue("Blank GU value for $k", guVal.isNotBlank())
            assertTrue("Blank HI value for $k", hiVal.isNotBlank())
            val enTokens = tokenRegex.findAll(enVal).map { it.value }.toSet()
            assertEquals("GU placeholder mismatch for $k", enTokens, tokenRegex.findAll(guVal).map { it.value }.toSet())
            assertEquals("HI placeholder mismatch for $k", enTokens, tokenRegex.findAll(hiVal).map { it.value }.toSet())
        }

        // Core StringsEn / StringsGu / StringsHi parity preserved
        assertEquals(stringsEn.keys, stringsGu.keys)
        assertEquals(stringsEn.keys, stringsHi.keys)
    }

    // ─── PHASE 7: JsonElement unwrapping, Arrival weight parsing, Auto-continue & Markdown ─

    @Test
    fun phase7_apmcAiToolExecutor_unwrapsJsonPrimitives_validatesWeights_andFormatsCleanly() {
        val snap = ApmcLiveSnapshot(
            farmers = listOf(Farmer(id = "f1", farmerCode = "FRM-0001", fullName = "TEST Farmer Mahesh", village = "TEST Village")),
            buyers = listOf(
                Buyer(id = "b1", buyerCode = "BUY-0001", businessName = "TEST Buyer Alpha", village = "TEST Village"),
                Buyer(id = "b2", buyerCode = "BUY-0002", businessName = "TEST Buyer Beta", village = "TEST Village")
            ),
            commodities = listOf(Commodity(id = "c1", code = "CMD-01", name = "TEST Groundnut", defaultUnit = "kg", commissionType = "percent", commissionRateBps = 200L)),
            arrivals = listOf(Arrival(id = "ar1", arrivalCode = "ARR-0001", farmerId = "f1", farmerName = "TEST Farmer Mahesh", commodityId = "c1", commodityName = "TEST Groundnut", unit = "kg", netWeightGrams = 1_000_000L, remainingWeightGrams = 1_000_000L, status = "open"))
        )

        // 1) create_farmer with Firebase AI JsonPrimitive strings must NOT leak wrapping quotes
        val ctxFarmer = ApmcAiToolExecutor.MutableContext("Create TEST Farmer Mahesh", snap)
        val resFarmer = ApmcAiToolExecutor.executeTool(
            "create_farmer",
            mapOf(
                "fullName" to JsonPrimitive("TEST Farmer Mahesh"),
                "village" to JsonPrimitive("TEST Village"),
                "mobile" to JsonPrimitive("9000000002")
            ),
            ctxFarmer
        )
        assertEquals("STAGED_FOR_CONFIRMATION", resFarmer.getString("status"))
        val farmerOp = ctxFarmer.universalOps.first()
        assertEquals("Create Farmer: TEST Farmer Mahesh", farmerOp.title)
        assertEquals("TEST Farmer Mahesh", farmerOp.proposedValues["Name"])
        assertFalse(farmerOp.proposedValues["Name"]!!.contains("\""))

        // 2) record_arrival with numeric JsonPrimitive(1000.0) and string JsonPrimitive("1000") parses cleanly without quotes
        val ctxArr = ApmcAiToolExecutor.MutableContext("Record 1000 kg Groundnut arrival", snap)
        val resArr = ApmcAiToolExecutor.executeTool(
            "record_arrival",
            mapOf(
                "farmerNameOrId" to JsonPrimitive("TEST Farmer Mahesh"),
                "commodityNameOrId" to JsonPrimitive("TEST Groundnut"),
                "grossWeight" to JsonPrimitive(1000.0),
                "deductionWeight" to JsonPrimitive("0"),
                "unit" to JsonPrimitive("kg"),
                "bagCount" to JsonPrimitive(20)
            ),
            ctxArr
        )
        assertEquals("STAGED_FOR_CONFIRMATION", resArr.getString("status"))
        val arrOp = ctxArr.universalOps.first()
        assertEquals("1,000 kg", arrOp.proposedValues["Gross"])
        assertEquals("0 kg", arrOp.proposedValues["Deduction"])
        assertEquals("20", arrOp.proposedValues["Bags"])
        val arrPayload = JSONObject(arrOp.payloadJson)
        assertTrue(arrPayload.get("grossWeight") is Number)
        assertEquals(1000L, arrPayload.getLong("grossWeight"))
        assertTrue(arrPayload.get("deductionWeight") is Number)
        assertEquals(0L, arrPayload.getLong("deductionWeight"))
        assertTrue(arrPayload.get("bagCount") is Number)
        assertEquals(20L, arrPayload.getLong("bagCount"))

        // 3) Invalid gross weight must return tool error before staging broken card
        val ctxBadArr = ApmcAiToolExecutor.MutableContext("Bad weight", snap)
        val resBadArr = ApmcAiToolExecutor.executeTool(
            "record_arrival",
            mapOf(
                "farmerNameOrId" to JsonPrimitive("TEST Farmer Mahesh"),
                "commodityNameOrId" to JsonPrimitive("TEST Groundnut"),
                "grossWeight" to JsonPrimitive("abc"),
                "unit" to JsonPrimitive("kg")
            ),
            ctxBadArr
        )
        assertTrue(resBadArr.has("error"))
        assertTrue(ctxBadArr.universalOps.isEmpty())

        // 4) record_sale with kotlinx.serialization JsonArray + JsonObject (exact Firebase AI runtime shape)
        val ctxSale = ApmcAiToolExecutor.MutableContext("Multi buyer sale", snap)
        val resSale = ApmcAiToolExecutor.executeTool(
            "record_sale",
            mapOf(
                "arrivalCodeOrId" to JsonPrimitive("ARR-0001"),
                "allocations" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "buyerNameOrId" to JsonPrimitive("TEST Buyer Alpha"),
                                "quantity" to JsonPrimitive(400.0),
                                "rateRupeesPerUnit" to JsonPrimitive(100.0)
                            )
                        ),
                        JsonObject(
                            mapOf(
                                "buyerNameOrId" to JsonPrimitive("TEST Buyer Beta"),
                                "quantity" to JsonPrimitive("300"),
                                "rateRupeesPerUnit" to JsonPrimitive("110")
                            )
                        )
                    )
                )
            ),
            ctxSale
        )
        assertEquals("STAGED_FOR_CONFIRMATION", resSale.getString("status"))
        assertEquals(1, ctxSale.universalOps.size)
        assertEquals("₹73,000.00", ctxSale.universalOps.first().proposedValues["Gross Sale"])

        // 5) Missing arrival with JsonPrimitive must store clean requestedName without double quotes
        val ctxMiss = ApmcAiToolExecutor.MutableContext("Sell TEST-ARRIVAL-001", snap)
        val resMiss = ApmcAiToolExecutor.executeTool(
            "record_sale",
            mapOf(
                "arrivalCodeOrId" to JsonPrimitive("TEST-ARRIVAL-001"),
                "allocations" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "buyerNameOrId" to JsonPrimitive("TEST Buyer Alpha"),
                                "quantity" to JsonPrimitive(100),
                                "rateRupeesPerUnit" to JsonPrimitive(90)
                            )
                        )
                    )
                )
            ),
            ctxMiss
        )
        assertEquals("MISSING_DEPENDENCY", resMiss.getString("status"))
        assertEquals("TEST-ARRIVAL-001", ctxMiss.missingWorkflowProposal!!.missingDependencies.first().requestedName)
    }

    @Test
    fun phase7_autoContinuePolicy_andMarkdownFormatting() {
        val multiPrompt = """
            Create these APMC test records:
            Farmer: TEST Farmer Mahesh
            Buyers:
            1. TEST Buyer Alpha
            2. TEST Buyer Beta
            Commodity: TEST Groundnut
        """.trimIndent()
        assertTrue(AiAutoContinuePolicy.isMultiItemRequestText(multiPrompt))
        assertFalse(AiAutoContinuePolicy.isMultiItemRequestText("Add farmer Ramesh from Morbi"))

        val now = System.currentTimeMillis()
        val executedOp = UniversalPendingOp(
            operationId = "op_1",
            idempotencyKey = "k_1",
            module = OperatorModule.FARMERS,
            opType = "create_farmer",
            title = "Create Farmer",
            summary = "Summary",
            expiresAtMs = now + 60_000L,
            payloadJson = "{}",
            status = PendingOpStatus.EXECUTED
        )
        val pendingOp = executedOp.copy(operationId = "op_2", status = PendingOpStatus.PENDING)

        val msgDone = AiMessage(
            id = "m_a1",
            isUser = false,
            content = "Confirm farmer first.",
            timestamp = "12:00",
            createdAtMs = now,
            universalOps = listOf(executedOp)
        )
        assertTrue(
            AiAutoContinuePolicy.shouldAutoContinue(
                messages = listOf(msgDone),
                confirmedMessageId = "m_a1",
                hasActiveWorkflow = false,
                activeMultiStepRootPrompt = multiPrompt,
                consecutiveAutoCount = 0,
                nowMs = now
            )
        )

        // Must NOT auto-continue while another card in the message is still PENDING
        val msgStillPending = msgDone.copy(universalOps = listOf(executedOp, pendingOp))
        assertFalse(
            AiAutoContinuePolicy.shouldAutoContinue(
                messages = listOf(msgStillPending),
                confirmedMessageId = "m_a1",
                hasActiveWorkflow = false,
                activeMultiStepRootPrompt = multiPrompt,
                consecutiveAutoCount = 0,
                nowMs = now
            )
        )

        // Single-record request without multi-step cues must NOT auto-continue
        assertFalse(
            AiAutoContinuePolicy.shouldAutoContinue(
                messages = listOf(msgDone),
                confirmedMessageId = "m_a1",
                hasActiveWorkflow = false,
                activeMultiStepRootPrompt = null,
                consecutiveAutoCount = 0,
                nowMs = now
            )
        )

        // Markdown formatting renders bold/code/bullets cleanly without raw ** markers
        val rendered = buildMarkdownAnnotatedString("Checked **TEST Farmer Mahesh** for ₹1,000\n- Lot `ARR-001` ready")
        assertEquals("Checked TEST Farmer Mahesh for ₹1,000\n• Lot ARR-001 ready", rendered.text)
        assertTrue(rendered.spanStyles.isNotEmpty())
    }

    @Test
    fun phase8_chatUiPolish_confirmLabel_quoteCleaning_humanWarnings_andMarkdown() {
        // 1) Strictly "Confirm" button labels
        assertEquals("Confirm", ApmcStrings.tr(AppLanguage.EN, "confirmAndSave"))
        assertEquals("Confirm", tr(AppLanguage.EN, "confirmAndSave"))
        assertEquals("Confirm", tr(AppLanguage.EN, "aiConfirmSaveBtn"))

        // 2) Strip JSON quotes & format weights on confirmation cards (including legacy cached values)
        assertEquals("Test Lisan", ConfirmCardFormatter.cleanDisplayText("\"Test Lisan\""))
        assertEquals("1,000 kg", ConfirmCardFormatter.cleanDisplayText("\"1000\" kg"))
        assertEquals("0 kg", ConfirmCardFormatter.cleanDisplayText("\"0\" kg"))
        assertEquals(
            "TEST Farmer Mahesh brings 1,000 kg TEST Groundnut.",
            ConfirmCardFormatter.cleanDisplayText("\"TEST Farmer Mahesh\" brings \"1000\" kg \"TEST Groundnut\".")
        )

        // 3) Clean human-readable warning banner without "" or snake_case DB field names
        val wf = PendingWorkflow(
            workflowId = "wf_test",
            originalMessage = "Sell TEST-ARRIVAL-001",
            originalToolName = "record_sale",
            originalArgsJson = "{}",
            missingDependencies = listOf(
                PendingWorkflowDependency(
                    kind = WorkflowDependencyKind.ARRIVAL,
                    requestedName = "\"TEST-ARRIVAL-001\"",
                    whyNeeded = "Required arrival lot",
                    requiredFields = WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.ARRIVAL),
                    missingFields = listOf("farmer_id", "commodity_id", "gross_weight")
                )
            )
        )
        val (warnTitle, warnBody) = WorkflowDependencyKind.formatWorkflowWarning(wf)
        assertEquals("Step 1 of 2 — Missing Record", warnTitle)
        assertFalse("Must not contain double quotes: $warnBody", warnBody.contains("\""))
        assertFalse("Must not expose snake_case fields: $warnBody", warnBody.contains("_"))
        assertTrue(warnBody.contains("TEST-ARRIVAL-001"))
        assertTrue(warnBody.contains("farmer, commodity, gross weight"))

        // 4) Markdown bold in AI assistant prompt
        val md = buildMarkdownAnnotatedString("Here are the details for **Test Lisan** — tap **Confirm** when ready.")
        assertEquals("Here are the details for Test Lisan — tap Confirm when ready.", md.text)
        assertEquals(2, md.spanStyles.size)
    }

    @Test
    fun phase9_commaQuantityParsing_andFriendlyPermissionMessage() {
        // 1) Comma-grouped quantity display must NEVER truncate "1,000 kg" into "1,0 kg"
        assertEquals("1,000 kg", ConfirmCardFormatter.cleanDisplayText("1,000 kg"))
        assertEquals("1,000 kg", ConfirmCardFormatter.cleanDisplayText("\"1,000\" kg"))
        assertEquals(
            "TEST Farmer Mahesh brings 1,000 kg TEST Groundnut.",
            ConfirmCardFormatter.cleanDisplayText("TEST Farmer Mahesh brings 1,000 kg TEST Groundnut.")
        )

        // 2) Unit-bearing comma string parses cleanly in ApmcMath
        assertEquals(1_000_000L, ApmcMath.parseWeightToGrams("1,000 KG", WeightUnit.KG))

        // 3) record_arrival tool with "1,000 KG" stages grouped display & numeric JSON payload
        val snap = ApmcLiveSnapshot(
            farmers = listOf(Farmer(id = "f1", farmerCode = "FRM-0001", fullName = "TEST Farmer Mahesh", village = "TEST Village")),
            commodities = listOf(Commodity(id = "c1", code = "CMD-01", name = "TEST Groundnut", defaultUnit = "kg", commissionType = "percent", commissionRateBps = 200L))
        )
        val ctx = ApmcAiToolExecutor.MutableContext("Record 1,000 KG Groundnut", snap)
        val res = ApmcAiToolExecutor.executeTool(
            "record_arrival",
            mapOf(
                "farmerNameOrId" to JsonPrimitive("TEST Farmer Mahesh"),
                "commodityNameOrId" to JsonPrimitive("TEST Groundnut"),
                "grossWeight" to JsonPrimitive("1,000 KG"),
                "deductionWeight" to JsonPrimitive("0"),
                "unit" to JsonPrimitive("kg"),
                "bagCount" to JsonPrimitive("20")
            ),
            ctx
        )
        assertEquals("STAGED_FOR_CONFIRMATION", res.getString("status"))
        val op = ctx.universalOps.first()
        assertEquals("1,000 kg", op.proposedValues["Gross"])
        assertEquals("TEST Farmer Mahesh brings 1,000 kg TEST Groundnut.", ConfirmCardFormatter.cleanDisplayText(op.summary))
        val payload = JSONObject(op.payloadJson)
        assertTrue(payload.get("grossWeight") is Number)
        assertEquals(1000L, payload.getLong("grossWeight"))

        // 4) friendlyFirestoreMessage hides raw PERMISSION_DENIED strings
        val permEx = FirebaseFirestoreException(
            "PERMISSION_DENIED: Missing or insufficient permissions.",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        val friendly = friendlyFirestoreMessage(permEx)
        assertFalse("Must not expose raw PERMISSION_DENIED: $friendly", friendly.contains("PERMISSION_DENIED"))
        assertFalse("Must not expose raw technical string: $friendly", friendly.contains("Missing or insufficient permissions"))
        assertTrue("Must give actionable sign-in guidance: $friendly", friendly.contains("sign in", ignoreCase = true))
    }

    @Test
    fun phase10_concurrentCollectionsShareAccount_withoutStaleFailure_andErrorToastDuration10s() {
        val cashBefore = CashBankAccount(id = "acc_cash", accountCode = "ACC-01", name = "Bharat Traders", accountType = "cash", currentBalancePaise = 0L)
        val buyerAlpha = Buyer(id = "b_alpha", buyerCode = "BUY-01", businessName = "TEST Buyer Alpha", village = "Morbi", outstandingReceivablePaise = 2_000_000L)
        val buyerBeta = Buyer(id = "b_beta", buyerCode = "BUY-02", businessName = "TEST Buyer Beta", village = "Morbi", outstandingReceivablePaise = 1_820_000L)
        val farmer = Farmer(id = "f_1", farmerCode = "FRM-01", fullName = "TEST Farmer Mahesh", village = "Morbi", outstandingPayablePaise = 500_000L)

        val snapBefore = ApmcLiveSnapshot(
            farmers = listOf(farmer),
            buyers = listOf(buyerAlpha, buyerBeta),
            cashBankAccounts = listOf(cashBefore)
        )

        // Stage Card 1 (Alpha ₹10,000), Card 2 (Beta ₹5,000), Farmer Payment (₹2,000), and Expense (₹500) on the same Cash account
        val ctx = ApmcAiToolExecutor.MutableContext("Collect from Alpha and Beta", snapBefore)
        ApmcAiToolExecutor.executeTool(
            "record_buyer_collection",
            mapOf("buyerNameOrId" to JsonPrimitive("TEST Buyer Alpha"), "accountNameOrId" to JsonPrimitive("Bharat Traders"), "amountRupees" to JsonPrimitive("10000"), "paymentMethod" to JsonPrimitive("cash")),
            ctx
        )
        ApmcAiToolExecutor.executeTool(
            "record_buyer_collection",
            mapOf("buyerNameOrId" to JsonPrimitive("TEST Buyer Beta"), "accountNameOrId" to JsonPrimitive("Bharat Traders"), "amountRupees" to JsonPrimitive("5000"), "paymentMethod" to JsonPrimitive("cash")),
            ctx
        )
        ApmcAiToolExecutor.executeTool(
            "record_farmer_payment",
            mapOf("farmerNameOrId" to JsonPrimitive("TEST Farmer Mahesh"), "accountNameOrId" to JsonPrimitive("Bharat Traders"), "amountRupees" to JsonPrimitive("2000"), "paymentMethod" to JsonPrimitive("cash")),
            ctx
        )
        ApmcAiToolExecutor.executeTool(
            "record_apmc_expense",
            mapOf("kind" to JsonPrimitive("expense"), "category" to JsonPrimitive("Fuel"), "accountNameOrId" to JsonPrimitive("Bharat Traders"), "amountRupees" to JsonPrimitive("500"), "paymentMethod" to JsonPrimitive("cash"), "description" to JsonPrimitive("Diesel")),
            ctx
        )
        val card1 = ctx.universalOps[0]
        val card2 = ctx.universalOps[1]
        val farmerCard = ctx.universalOps[2]
        val expenseCard = ctx.universalOps[3]

        // Simulate Card 1 confirming: Alpha receivable drops to ₹10,000 and shared Cash rises to ₹10,000
        val cashAfter = cashBefore.copy(currentBalancePaise = 1_000_000L)
        val snapAfterCard1 = ApmcLiveSnapshot(
            farmers = listOf(farmer),
            buyers = listOf(buyerAlpha.copy(outstandingReceivablePaise = 1_000_000L), buyerBeta),
            cashBankAccounts = listOf(cashAfter)
        )

        // 1) Card 2 (Beta) & Farmer card must STILL be valid even though shared Cash balance changed!
        assertNull("Beta card must not go stale when shared Cash changes", ApmcAiToolExecutor.checkStaleness(card2, snapAfterCard1))
        assertNull("Farmer payment card must not go stale when shared Cash changes", ApmcAiToolExecutor.checkStaleness(farmerCard, snapAfterCard1))

        // 2) Same-entity conflict check MUST still catch Beta's own receivable changing
        val snapBetaChanged = snapAfterCard1.copy(
            buyers = listOf(buyerAlpha.copy(outstandingReceivablePaise = 1_000_000L), buyerBeta.copy(outstandingReceivablePaise = 1_320_000L))
        )
        assertNotNull("Beta card must be stale if Beta's own receivable changed", ApmcAiToolExecutor.checkStaleness(card2, snapBetaChanged))

        // 3) Same-entity conflict check MUST still catch Farmer's own payable changing
        val snapFarmerChanged = snapAfterCard1.copy(farmers = listOf(farmer.copy(outstandingPayablePaise = 300_000L)))
        assertNotNull("Farmer card must be stale if Farmer's own payable changed", ApmcAiToolExecutor.checkStaleness(farmerCard, snapFarmerChanged))

        // 4) Expense card refreshes its expected shared account balance & financialImpact after Card 1 confirms
        val refreshed = ApmcAiToolExecutor.refreshPendingOpsAfterAccountChange(
            ops = listOf(card1.copy(status = PendingOpStatus.EXECUTED), card2, expenseCard),
            live = snapAfterCard1,
            previousAccountBalances = mapOf("acc_cash" to 0L),
            updatedAccountBalances = mapOf("acc_cash" to 1_000_000L),
            completedOpId = card1.operationId
        )
        val refreshedExpense = refreshed[2]
        assertNull("Refreshed expense card should pass staleness check", ApmcAiToolExecutor.checkStaleness(refreshedExpense, snapAfterCard1))
        assertTrue("Expense financialImpact should reflect updated ₹10,000.00 balance", refreshedExpense.financialImpact.contains("₹10,000.00"))

        // 5) Error toasts stay visible for at least 10 seconds
        assertTrue(LedgerViewModel.toastDurationMs(ToastType.ERROR) >= 10_000L)
        assertEquals(10_000L, LedgerViewModel.toastDurationMs(ToastType.ERROR))
        assertEquals(4_200L, LedgerViewModel.toastDurationMs(ToastType.SUCCESS))
    }
}
