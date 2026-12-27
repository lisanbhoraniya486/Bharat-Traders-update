package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.ExportService
import com.example.data.model.AiPendingAction
import com.example.data.model.BackupRecord
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionType
import com.example.data.model.Worker
import com.example.data.repository.AiAccountantRepository
import com.example.data.repository.AiToolExecutionState
import com.example.data.repository.AiToolExecutor
import com.example.data.repository.AiToolSchemas
import com.google.firebase.Timestamp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiFullControlTest {

    private val aiRepo = AiAccountantRepository()

    private val profile = BusinessProfile(
        ownerId = "owner_test_1",
        ownerEmail = "owner@bharattraders.in",
        ownerName = "Lisan",
        businessName = "BHARAT TRADERS",
        mobile = "9825012345",
        village = "Morbi",
        district = "Morbi",
        state = "Gujarat",
        language = "en",
        theme = "light",
        autoBackupFrequency = "daily"
    )

    private val baseTs = Timestamp(Date(1_735_286_400_000L))
    private val newerTs = Timestamp(Date(1_735_290_000_000L))

    private val workers = listOf(
        Worker(
            id = "w1",
            ownerId = "owner_test_1",
            workerCode = "BT-0001",
            fullName = "Ramesh Patel",
            village = "Morbi",
            mobile = "9876543210",
            address = "Station Road",
            status = "active",
            openingBalancePaise = 100_000L,
            totalCreditPaise = 50_000L,
            totalPaymentsPaise = 20_000L,
            outstandingBalancePaise = 130_000L,
            transactionCount = 2L,
            updatedAt = baseTs
        ),
        Worker(
            id = "w2",
            ownerId = "owner_test_1",
            workerCode = "BT-0002",
            fullName = "Ramesh Patel",
            village = "Morbi",
            mobile = "9876543210",
            status = "active",
            outstandingBalancePaise = 0L,
            transactionCount = 0L,
            updatedAt = baseTs
        ),
        Worker(
            id = "w3",
            ownerId = "owner_test_1",
            workerCode = "BT-0003",
            fullName = "Suresh Parmar",
            village = "Wankaner",
            mobile = "",
            status = "inactive",
            outstandingBalancePaise = -25_000L,
            transactionCount = 0L,
            updatedAt = baseTs
        ),
        Worker(
            id = "w4",
            ownerId = "owner_test_1",
            workerCode = "BT-0004",
            fullName = "રમેશભાઈ સોલંકી",
            village = "મોરબી",
            mobile = "9825099999",
            address = "Main Bazaar",
            status = "active",
            outstandingBalancePaise = 500_000L,
            transactionCount = 1L,
            updatedAt = baseTs
        )
    )

    private val transactions = listOf(
        LedgerTransaction(
            id = "t1",
            txCode = "BT-T0001",
            workerId = "w1",
            workerName = "Ramesh Patel",
            type = "CREDIT",
            amountPaise = 50_000L,
            date = "2026-12-10",
            time = "10:00",
            description = "Cement bags advance",
            paymentMethod = "Cash",
            status = "active",
            updatedAt = baseTs
        ),
        LedgerTransaction(
            id = "t2",
            txCode = "BT-T0002",
            workerId = "w1",
            workerName = "Ramesh Patel",
            type = "PAYMENT",
            amountPaise = 20_000L,
            date = "2026-12-15",
            time = "14:00",
            description = "UPI settlement",
            paymentMethod = "UPI",
            status = "active",
            updatedAt = baseTs
        ),
        LedgerTransaction(
            id = "t3",
            txCode = "BT-T0003",
            workerId = "w4",
            workerName = "રમેશભાઈ સોલંકી",
            type = "CREDIT",
            amountPaise = 3_000_000L, // ₹30,000 -> flagged unusual
            date = "2026-11-20",
            time = "09:30",
            description = "",
            paymentMethod = "Bank Transfer",
            status = "active",
            updatedAt = baseTs
        ),
        LedgerTransaction(
            id = "t4",
            txCode = "BT-T0004",
            workerId = "w1",
            workerName = "Ramesh Patel",
            type = "DEBIT",
            amountPaise = 10_000L,
            date = "2026-12-18",
            time = "11:00",
            description = "Cancelled entry",
            status = "reversed",
            reversalReason = "Duplicate entry",
            updatedAt = baseTs
        )
    )

    private fun newState(safetyFile: File? = null, history: List<BackupRecord> = emptyList()) =
        AiToolExecutionState(
            profile = profile,
            workers = workers,
            transactions = transactions,
            backupHistory = history,
            latestSafetySnapshot = safetyFile
        )

    @Test
    fun all29Tools_areDeclaredAndHandledByExecutor() {
        val decls = AiToolSchemas.allDeclarations()
        assertEquals(29, decls.size)
        val expectedNames = listOf(
            "search_workers", "get_worker_details", "create_worker", "update_worker",
            "deactivate_worker", "reactivate_worker", "delete_worker_safely",
            "get_worker_ledger", "search_transactions", "get_transaction_details",
            "add_transaction", "update_transaction", "reverse_transaction",
            "get_business_summary", "get_outstanding_report", "get_village_report",
            "get_date_range_report", "generate_worker_statement_pdf", "generate_business_report_pdf",
            "prepare_whatsapp_share", "share_generated_file",
            "create_backup", "list_backups", "validate_backup", "restore_backup",
            "get_business_profile", "update_business_profile", "get_app_settings", "update_app_settings"
        )
        assertEquals(29, expectedNames.toSet().size)
        expectedNames.forEach { toolName ->
            val res = AiToolExecutor.execute(toolName, emptyMap(), newState())
            val err = res["error"]?.jsonPrimitive?.content.orEmpty()
            assertFalse("Tool $toolName must be registered in AiToolExecutor", err.startsWith("Unknown tool:"))
        }
    }

    @Test
    fun searchWorkers_supportsFiltersDuplicatesMissingDetailsAndSorting() {
        val s1 = newState()
        val byVillage = AiToolExecutor.execute("search_workers", mapOf("village" to JsonPrimitive("Wankaner")), s1)
        assertEquals(1, byVillage["count"]?.jsonPrimitive?.intOrNull)

        val zeroBal = AiToolExecutor.execute("search_workers", mapOf("onlyZeroBalance" to JsonPrimitive(true)), newState())
        assertEquals(1, zeroBal["count"]?.jsonPrimitive?.intOrNull)

        val missing = AiToolExecutor.execute("search_workers", mapOf("onlyMissingDetails" to JsonPrimitive(true)), newState())
        assertTrue((missing["count"]?.jsonPrimitive?.intOrNull ?: 0) >= 2)

        val dups = AiToolExecutor.execute("search_workers", mapOf("findDuplicates" to JsonPrimitive(true)), newState())
        assertEquals(2, dups["count"]?.jsonPrimitive?.intOrNull)

        val sorted = AiToolExecutor.execute("search_workers", mapOf("sortBy" to JsonPrimitive("balance_desc")), newState())
        val firstWorker = sorted["workers"]?.jsonArray?.first()?.jsonObject
        assertEquals("BT-0004", firstWorker?.get("workerCode")?.jsonPrimitive?.content)

        // Ambiguous query populates workerChoices for disambiguation
        val sAmbig = newState()
        AiToolExecutor.execute("search_workers", mapOf("query" to JsonPrimitive("ramesh")), sAmbig)
        assertTrue(sAmbig.workerChoices.size >= 2)
    }

    @Test
    fun workerCrudTools_validateFieldsWarnDuplicatesAndProtectHistoryOnDelete() {
        // Missing village rejected
        val badCreate = AiToolExecutor.execute("create_worker", mapOf("fullName" to JsonPrimitive("Rahul")), newState())
        assertNotNull(badCreate["error"])

        // Duplicate warning surfaced on CreateWorker
        val sCreate = newState()
        AiToolExecutor.execute(
            "create_worker",
            mapOf(
                "fullName" to JsonPrimitive("Ramesh Patel"),
                "village" to JsonPrimitive("Morbi"),
                "mobile" to JsonPrimitive("9876543210"),
                "openingBalanceRupees" to JsonPrimitive("500")
            ),
            sCreate
        )
        val cw = sCreate.pendingActions.single() as AiPendingAction.CreateWorker
        assertTrue(cw.duplicateWarning.contains("duplicate", ignoreCase = true))
        assertEquals(50_000L, cw.openingBalancePaise)

        // Update worker prepares diff card
        val sUpdate = newState()
        AiToolExecutor.execute(
            "update_worker",
            mapOf("workerId" to JsonPrimitive("w1"), "mobile" to JsonPrimitive("9999988888")),
            sUpdate
        )
        val uw = sUpdate.pendingActions.single() as AiPendingAction.UpdateWorker
        assertTrue(uw.fieldChangesSummary.any { it.contains("Mobile") })

        // Deactivate & reactivate
        val sDeact = newState()
        AiToolExecutor.execute("deactivate_worker", mapOf("workerId" to JsonPrimitive("w1")), sDeact)
        assertEquals("inactive", (sDeact.pendingActions.single() as AiPendingAction.ToggleWorkerStatus).targetStatus)

        val sReact = newState()
        AiToolExecutor.execute("reactivate_worker", mapOf("workerId" to JsonPrimitive("w3")), sReact)
        assertEquals("active", (sReact.pendingActions.single() as AiPendingAction.ToggleWorkerStatus).targetStatus)

        // Safe delete: w1 has transactions -> fallbackToDeactivate = true
        val sDel1 = newState()
        AiToolExecutor.execute("delete_worker_safely", mapOf("workerId" to JsonPrimitive("w1")), sDel1)
        assertTrue((sDel1.pendingActions.single() as AiPendingAction.DeleteWorker).fallbackToDeactivate)

        // Safe delete: w2 has 0 transactions -> direct delete allowed
        val sDel2 = newState()
        AiToolExecutor.execute("delete_worker_safely", mapOf("workerId" to JsonPrimitive("w2")), sDel2)
        assertFalse((sDel2.pendingActions.single() as AiPendingAction.DeleteWorker).fallbackToDeactivate)
    }

    @Test
    fun ledgerTools_computeExactBalancesRejectInvalidAmountsAndLockReversedTx() {
        val sAdd = newState()
        val addRes = AiToolExecutor.execute(
            "add_transaction",
            mapOf(
                "items" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "workerId" to JsonPrimitive("w1"),
                                "type" to JsonPrimitive("CREDIT"),
                                "amountRupees" to JsonPrimitive("500.25"),
                                "date" to JsonPrimitive("2026-12-27"),
                                "description" to JsonPrimitive("Steel rods"),
                                "paymentMethod" to JsonPrimitive("Cash")
                            )
                        ),
                        JsonObject(
                            mapOf(
                                "workerId" to JsonPrimitive("w1"),
                                "type" to JsonPrimitive("PAYMENT"),
                                "amountRupees" to JsonPrimitive("-100") // invalid
                            )
                        ),
                        JsonObject(
                            mapOf(
                                "workerId" to JsonPrimitive("missing_w"),
                                "type" to JsonPrimitive("DEBIT"),
                                "amountRupees" to JsonPrimitive("100")
                            )
                        )
                    )
                )
            ),
            sAdd
        )
        assertEquals(1, addRes["preparedCount"]?.jsonPrimitive?.intOrNull)
        assertEquals(2, addRes["rejected"]?.jsonArray?.size)
        val item = sAdd.pendingAddItems.single()
        assertEquals(130_000L, item.currentBalancePaise)
        assertEquals(180_025L, item.projectedBalancePaise)
        assertEquals(PaymentMethod.CASH, item.paymentMethod)

        // Search transactions: unusual + keyword
        val unusual = AiToolExecutor.execute("search_transactions", mapOf("onlyUnusual" to JsonPrimitive(true)), newState())
        assertEquals(1, unusual["count"]?.jsonPrimitive?.intOrNull)

        val kw = AiToolExecutor.execute("search_transactions", mapOf("keyword" to JsonPrimitive("cement")), newState())
        assertEquals(1, kw["count"]?.jsonPrimitive?.intOrNull)

        // Locked reversed tx cannot be edited or reversed again
        assertNotNull(AiToolExecutor.execute("update_transaction", mapOf("txId" to JsonPrimitive("t4"), "amountRupees" to JsonPrimitive("200")), newState())["error"])
        assertNotNull(AiToolExecutor.execute("reverse_transaction", mapOf("txId" to JsonPrimitive("t4"), "reason" to JsonPrimitive("again")), newState())["error"])

        // Valid edit & reverse prepare cards with exact projected balance
        val sEdit = newState()
        AiToolExecutor.execute("update_transaction", mapOf("txId" to JsonPrimitive("t1"), "amountRupees" to JsonPrimitive("800")), sEdit)
        val editAct = sEdit.pendingActions.single() as AiPendingAction.EditTransaction
        assertEquals(160_000L, editAct.projectedBalancePaise)

        val sRev = newState()
        AiToolExecutor.execute("reverse_transaction", mapOf("txId" to JsonPrimitive("t2"), "reason" to JsonPrimitive("Wrong UPI")), sRev)
        val revAct = sRev.pendingActions.single() as AiPendingAction.ReverseTransaction
        assertEquals(150_000L, revAct.projectedBalancePaise)
    }

    @Test
    fun reportsPdfSharingBackupAndSettingsTools_prepareExactPayloads() {
        val summary = AiToolExecutor.execute("get_business_summary", emptyMap(), newState())
        assertEquals(4, summary["totalWorkers"]?.jsonPrimitive?.intOrNull)
        assertEquals(3, summary["activeWorkers"]?.jsonPrimitive?.intOrNull)

        val village = AiToolExecutor.execute("get_village_report", emptyMap(), newState())
        assertTrue((village["villages"]?.jsonArray?.size ?: 0) >= 2)

        val compare = AiToolExecutor.execute(
            "get_date_range_report",
            mapOf(
                "startDate" to JsonPrimitive("2026-12-01"),
                "endDate" to JsonPrimitive("2026-12-31"),
                "compareStartDate" to JsonPrimitive("2026-11-01"),
                "compareEndDate" to JsonPrimitive("2026-11-30")
            ),
            newState()
        )
        assertNotNull(compare["primary"])
        assertNotNull(compare["comparison"])

        val sPdf = newState()
        AiToolExecutor.execute(
            "generate_worker_statement_pdf",
            mapOf("workerIds" to JsonArray(listOf(JsonPrimitive("w1"))), "startDate" to JsonPrimitive("2026-12-01"), "endDate" to JsonPrimitive("2026-12-31")),
            sPdf
        )
        assertEquals(1, sPdf.statementTargets.size)

        val sRptPdf = newState()
        AiToolExecutor.execute(
            "generate_business_report_pdf",
            mapOf("reportType" to JsonPrimitive("outstanding"), "title" to JsonPrimitive("Pending Report"), "startDate" to JsonPrimitive("2026-12-01"), "endDate" to JsonPrimitive("2026-12-31")),
            sRptPdf
        )
        assertTrue(sRptPdf.pendingActions.single() is AiPendingAction.GenerateBusinessReportPdf)

        val sWa = newState()
        AiToolExecutor.execute("prepare_whatsapp_share", mapOf("workerId" to JsonPrimitive("w1"), "startDate" to JsonPrimitive("2026-12-01"), "endDate" to JsonPrimitive("2026-12-31")), sWa)
        val waAct = sWa.pendingActions.single() as AiPendingAction.ShareStatement
        assertTrue(waAct.previewMessage.contains("Ramesh Patel"))

        val sShareAll = newState()
        AiToolExecutor.execute("share_generated_file", mapOf("reportTitle" to JsonPrimitive("All Workers Report"), "startDate" to JsonPrimitive("2026-12-01"), "endDate" to JsonPrimitive("2026-12-31")), sShareAll)
        assertTrue((sShareAll.pendingActions.single() as AiPendingAction.ShareStatement).generateAllWorkersReport)

        // Backup + List + Validate + Restore using real v2 snapshot
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val (plainJson, _) = ExportService.buildBackupJsonV2("owner_test_1", profile, workers, transactions, emptyList())
        val snapFile = ExportService.saveSafetySnapshot(ctx, plainJson)

        val sBak = newState(snapFile, listOf(BackupRecord(fileName = "b1.enc.json", encrypted = true, status = "success", workerCount = 4, transactionCount = 4, driveFileId = "drv_1")))
        AiToolExecutor.execute("create_backup", mapOf("encrypt" to JsonPrimitive(true), "uploadToDrive" to JsonPrimitive(true)), sBak)
        assertTrue(sBak.pendingActions.single() is AiPendingAction.CreateBackup)

        val listed = AiToolExecutor.execute("list_backups", emptyMap(), sBak)
        assertEquals(1, listed["historyCount"]?.jsonPrimitive?.intOrNull)
        assertEquals(true, listed["hasLocalSafetySnapshot"]?.jsonPrimitive?.booleanOrNull)

        val validated = AiToolExecutor.execute("validate_backup", emptyMap(), sBak)
        assertEquals(true, validated["valid"]?.jsonPrimitive?.booleanOrNull)
        assertEquals(4, validated["workerCount"]?.jsonPrimitive?.intOrNull)

        val sRestore = newState(snapFile)
        AiToolExecutor.execute("restore_backup", emptyMap(), sRestore)
        assertTrue(sRestore.pendingActions.single() is AiPendingAction.RestoreBackup)

        // Profile + App Settings
        val profJson = AiToolExecutor.execute("get_business_profile", emptyMap(), newState())
        assertEquals("BHARAT TRADERS", profJson["businessName"]?.jsonPrimitive?.content)

        val sProf = newState()
        AiToolExecutor.execute("update_business_profile", mapOf("businessName" to JsonPrimitive("BHARAT AGRO")), sProf)
        assertEquals("BHARAT AGRO", (sProf.pendingActions.single() as AiPendingAction.UpdateSettings).profileUpdates["businessName"])

        val sSet = newState()
        AiToolExecutor.execute("update_app_settings", mapOf("language" to JsonPrimitive("gu"), "theme" to JsonPrimitive("dark"), "backupFrequency" to JsonPrimitive("weekly")), sSet)
        val setAct = sSet.pendingActions.single() as AiPendingAction.UpdateSettings
        assertEquals("gu", setAct.newLanguageCode)
        assertEquals("dark", setAct.newThemeValue)
        assertEquals("weekly", setAct.newBackupFrequency)
    }

    @Test
    fun staleConfirmationCheck_blocksModifiedOrReversedTargets() {
        val editAct = AiPendingAction.EditTransaction(
            actionId = "a1",
            txId = "t1",
            txCode = "BT-T0001",
            workerId = "w1",
            workerCode = "BT-0001",
            workerName = "Ramesh Patel",
            workerVillage = "Morbi",
            beforeType = TransactionType.CREDIT,
            beforeAmountPaise = 50_000L,
            beforeDate = "2026-12-10",
            beforeDescription = "old",
            beforePaymentMethod = PaymentMethod.CASH,
            afterType = TransactionType.CREDIT,
            afterAmountPaise = 60_000L,
            afterDate = "2026-12-10",
            afterTime = "10:00",
            afterDescription = "new",
            afterWorkDetails = "",
            afterPaymentMethod = PaymentMethod.CASH,
            afterReferenceNumber = "",
            afterNotes = "",
            currentBalancePaise = 130_000L,
            projectedBalancePaise = 140_000L,
            baseUpdatedAtMs = baseTs.toDate().time
        )

        // Fresh target passes
        assertNull(aiRepo.checkConfirmationStaleness(editAct, workers, transactions))

        // Modified timestamp expires confirmation
        val modifiedTxs = transactions.map { if (it.id == "t1") it.copy(updatedAt = newerTs) else it }
        assertNotNull(aiRepo.checkConfirmationStaleness(editAct, workers, modifiedTxs))

        // Reversed transaction expires confirmation
        val reversedTxs = transactions.map { if (it.id == "t1") it.copy(status = "reversed") else it }
        assertNotNull(aiRepo.checkConfirmationStaleness(editAct, workers, reversedTxs))

        // Modified worker expires UpdateWorker confirmation
        val uwAct = AiPendingAction.UpdateWorker(
            actionId = "a2",
            workerId = "w1",
            workerCode = "BT-0001",
            workerName = "Ramesh Patel",
            fieldChangesSummary = listOf("Mobile updated"),
            draft = com.example.data.model.WorkerDraft(id = "w1", fullName = "Ramesh Patel", village = "Morbi"),
            newOpeningBalancePaise = 100_000L,
            baseUpdatedAtMs = baseTs.toDate().time
        )
        assertNull(aiRepo.checkConfirmationStaleness(uwAct, workers, transactions))
        val modifiedWorkers = workers.map { if (it.id == "w1") it.copy(updatedAt = newerTs) else it }
        assertNotNull(aiRepo.checkConfirmationStaleness(uwAct, modifiedWorkers, transactions))
    }

    @Test
    fun multilingualSearch_matchesGujaratiAndEnglishNames() {
        val guMatches = aiRepo.findMatchingWorkers("રમેશભાઈ", workers)
        assertEquals(1, guMatches.size)
        assertEquals("BT-0004", guMatches.first().workerCode)
    }
}
