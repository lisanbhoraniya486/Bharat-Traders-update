package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.firebase.TrustedLedgerBackend
import com.example.data.model.LedgerTransaction
import com.example.data.model.PaymentMethod
import com.example.data.model.SyncStatus
import com.example.data.model.TransactionType
import com.example.data.model.TxDraft
import com.example.data.model.Worker
import com.example.data.offline.OfflineQueueDatabase
import com.example.data.offline.OfflineSyncRepository
import com.example.data.offline.QueuedOperationEntity
import com.example.data.util.MoneyUtil
import com.google.firebase.Timestamp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineQueueAndSyncTest {

    private lateinit var db: OfflineQueueDatabase
    private lateinit var syncRepo: OfflineSyncRepository

    private val testWorker = Worker(
        id = "wrk_001",
        workerCode = "BT-0001",
        fullName = "Ramesh Patel",
        village = "Morbi",
        mobile = "9876543210",
        openingBalancePaise = 100_000L
    )

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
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
        db = Room.inMemoryDatabaseBuilder(ctx, OfflineQueueDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dummyBackend = TrustedLedgerBackend()
        val dummyFsRepo = com.example.data.repository.LedgerRepository(ctx)
        syncRepo = OfflineSyncRepository(db.queueDao(), dummyBackend, dummyFsRepo)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun offlineTransaction_persistsAsPendingSync_notSynced() = runTest {
        val draft = TxDraft(
            workerId = testWorker.id,
            date = "2026-12-27",
            time = "10:15",
            type = TransactionType.CREDIT,
            amount = "500",
            description = "Offline cash advance",
            paymentMethod = PaymentMethod.CASH,
            clientRequestId = "req_offline_1"
        )
        val saved = syncRepo.enqueueCreate("owner_1", testWorker, draft, 50_000L)
        assertEquals(SyncStatus.PENDING_SYNC.value, saved.status)
        assertEquals("req_offline_1", saved.clientRequestId)

        val rows = db.queueDao().observeAllForOwner("owner_1").first()
        assertEquals(1, rows.size)
        assertEquals(SyncStatus.PENDING_SYNC.value, rows.first().status)
        assertEquals(1, db.queueDao().observeUnsyncedCount("owner_1").first())
    }

    @Test
    fun duplicateSubmission_withSameClientRequestId_isPrevented() = runTest {
        val draft = TxDraft(
            workerId = testWorker.id,
            date = "2026-12-27",
            time = "11:00",
            type = TransactionType.PAYMENT,
            amount = "750",
            description = "Duplicate tap test",
            paymentMethod = PaymentMethod.UPI,
            clientRequestId = "req_dup_guard_99"
        )
        val first = syncRepo.enqueueCreate("owner_1", testWorker, draft, 75_000L)
        val second = syncRepo.enqueueCreate("owner_1", testWorker, draft, 75_000L)

        assertEquals(first.operationId, second.operationId)
        val rows = db.queueDao().observeAllForOwner("owner_1").first()
        assertEquals(1, rows.size)
    }

    @Test
    fun queueFifoOrder_andDiscard_workDeterministically() = runTest {
        val d1 = TxDraft(workerId = testWorker.id, date = "2026-12-27", time = "09:00", type = TransactionType.CREDIT, amount = "100", description = "First", clientRequestId = "req_fifo_1")
        val d2 = TxDraft(workerId = testWorker.id, date = "2026-12-27", time = "09:01", type = TransactionType.DEBIT, amount = "50", description = "Second", clientRequestId = "req_fifo_2")

        val op1 = syncRepo.enqueueCreate("owner_1", testWorker, d1, 10_000L)
        Thread.sleep(5)
        val op2 = syncRepo.enqueueCreate("owner_1", testWorker, d2, 5_000L)

        val fifo = db.queueDao().getPendingFifo("owner_1")
        assertEquals(2, fifo.size)
        assertEquals(op1.operationId, fifo[0].operationId)
        assertEquals(op2.operationId, fifo[1].operationId)

        syncRepo.discardQueuedOperation(op1.operationId)
        val after = db.queueDao().getPendingFifo("owner_1")
        assertEquals(1, after.size)
        assertEquals(op2.operationId, after[0].operationId)
    }

    @Test
    fun conflictDetection_catchesDeletedReversedAndStaleServerEdits() {
        val op = QueuedOperationEntity(
            operationId = "qop_1",
            ownerId = "owner_1",
            clientRequestId = "req_c1",
            operationType = "edit_tx",
            targetTxId = "tx_100",
            workerId = testWorker.id,
            workerCode = testWorker.workerCode,
            workerName = testWorker.fullName,
            workerVillage = testWorker.village,
            txType = "credit",
            amountPaise = 20_000L,
            date = "2026-12-27",
            time = "10:00",
            description = "Offline edit",
            expectedTxUpdatedAtMs = 1_000_000L
        )

        // Deleted on server
        assertNotNull(syncRepo.detectEditOrReverseConflict(op, null))

        // Already reversed on server
        val reversedTx = LedgerTransaction(
            id = "tx_100",
            txCode = "TX-0100",
            status = "reversed",
            updatedAt = Timestamp(Date(1_000_000L))
        )
        assertTrue(syncRepo.detectEditOrReverseConflict(op, reversedTx)!!.contains("reversed"))

        // Modified concurrently on Web after device went offline
        val modifiedTx = LedgerTransaction(
            id = "tx_100",
            txCode = "TX-0100",
            status = "active",
            updatedAt = Timestamp(Date(2_000_000L))
        )
        assertTrue(syncRepo.detectEditOrReverseConflict(op, modifiedTx)!!.contains("modified"))

        // Unchanged active record -> safe to apply
        val freshTx = LedgerTransaction(
            id = "tx_100",
            txCode = "TX-0100",
            status = "active",
            updatedAt = Timestamp(Date(1_000_000L))
        )
        assertNull(syncRepo.detectEditOrReverseConflict(op, freshTx))
    }

    @Test
    fun concurrentTransactions_preserveExactPaiseBalanceInvariant() = runTest {
        val opening = 100_000L // ₹1,000.00
        val creditTasks = (1..20).map { idx ->
            async {
                LedgerTransaction(id = "c_$idx", txCode = "TX-C$idx", type = "credit", amountPaise = 5_025L, status = "active")
            }
        }
        val debitTasks = (1..10).map { idx ->
            async {
                LedgerTransaction(id = "d_$idx", txCode = "TX-D$idx", type = "debit", amountPaise = 2_010L, status = "active")
            }
        }
        val paymentTasks = (1..5).map { idx ->
            async {
                LedgerTransaction(id = "p_$idx", txCode = "TX-P$idx", type = "payment", amountPaise = 10_000L, status = "active")
            }
        }
        val reversedTx = LedgerTransaction(id = "r_1", txCode = "TX-R1", type = "credit", amountPaise = 999_999L, status = "reversed")

        val allTxs = creditTasks.awaitAll() + debitTasks.awaitAll() + paymentTasks.awaitAll() + reversedTx
        val totals = MoneyUtil.computeWorkerTotals(opening, allTxs)

        val expectedCredit = 20L * 5_025L   // 100,500
        val expectedDebit = 10L * 2_010L    // 20,100
        val expectedPay = 5L * 10_000L      // 50,000
        val expectedBal = opening + expectedCredit - expectedDebit - expectedPay // 130,400

        assertEquals(expectedCredit, totals.totalCreditPaise)
        assertEquals(expectedDebit, totals.totalDebitPaise)
        assertEquals(expectedPay, totals.totalPaymentsPaise)
        assertEquals(expectedBal, totals.outstandingBalancePaise)
        assertEquals(35L, totals.activeCount)
    }
}
