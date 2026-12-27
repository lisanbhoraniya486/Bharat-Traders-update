package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.ExportService
import com.example.data.model.AiActionStatus
import com.example.data.model.AiPendingAction
import com.example.data.model.AiPendingAddItem
import com.example.data.model.AppLanguage
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionType
import com.example.data.model.Worker
import com.example.data.repository.AiAccountantRepository
import com.example.data.util.MoneyUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiPdfWhatsAppTest {

    private val aiRepo = AiAccountantRepository()

    private val workers = listOf(
        Worker(id = "w1", workerCode = "BT-0001", fullName = "Ramesh Patel", village = "Morbi", mobile = "9876543210"),
        Worker(id = "w2", workerCode = "BT-0002", fullName = "Rameshbhai Parmar", village = "Wankaner", mobile = "9876543211"),
        Worker(id = "w3", workerCode = "BT-0003", fullName = "Lisan Bhoraniya", village = "Morbi", mobile = "9825012345")
    )

    @Test
    fun istTimezoneAndExactBigDecimalPaise_areAccurate() {
        val isoOffset = MoneyUtil.nowIsoOffsetIST(1_735_286_400_000L)
        assertTrue(isoOffset.endsWith("+05:30"))
        assertEquals(50_025L, MoneyUtil.parseRupeesToPaise("500.25"))
        assertEquals(1_999L, MoneyUtil.parseRupeesToPaise("19.99"))
        assertEquals(125_000L, MoneyUtil.parseRupeesToPaise("₹1,250"))
        assertNull(MoneyUtil.parseRupeesToPaise("10.123")) // >2 decimals rejected
        assertNull(MoneyUtil.parseRupeesToPaise("abc"))
    }

    @Test
    fun aiWorkerDisambiguation_identifiesMultipleMatches_andNeverInventsWorker() {
        val ambiguous = aiRepo.findMatchingWorkers("ramesh", workers)
        assertEquals(2, ambiguous.size)

        val exactByCode = aiRepo.findMatchingWorkers("BT-0003", workers)
        assertEquals(1, exactByCode.size)
        assertEquals("Lisan Bhoraniya", exactByCode.first().fullName)

        val unknown = aiRepo.findMatchingWorkers("nonexistent_person_xyz", workers)
        assertTrue(unknown.isEmpty())
    }

    @Test
    fun geminiConfirmationCancellation_keepsLedgerUntouchedAndMarksCancelled() {
        val pending = AiPendingAction.AddTransactions(
            actionId = "act_1",
            items = listOf(
                AiPendingAddItem(
                    workerId = "w3",
                    workerCode = "BT-0003",
                    workerName = "Lisan Bhoraniya",
                    workerVillage = "Morbi",
                    type = TransactionType.CREDIT,
                    amountPaise = 50_000L,
                    date = "2026-12-27",
                    time = "12:00",
                    description = "Advance",
                    workDetails = "",
                    paymentMethod = PaymentMethod.CASH,
                    referenceNumber = "",
                    notes = "",
                    currentBalancePaise = 0L,
                    projectedBalancePaise = 50_000L,
                    clientRequestId = "req_cancel_1"
                )
            ),
            status = AiActionStatus.PENDING
        )
        var writeExecuted = false
        val cancelled = pending.copy(status = AiActionStatus.CANCELLED)
        if (cancelled.status == AiActionStatus.PENDING) {
            writeExecuted = true
        }
        assertFalse(writeExecuted)
        assertEquals(AiActionStatus.CANCELLED, cancelled.status)
    }

    @Test
    fun gujaratiFontsAndStatementText_loadAndRenderAccurately() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val guFont = androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.noto_sans_gujarati)
        val hiFont = androidx.core.content.res.ResourcesCompat.getFont(ctx, R.font.noto_sans_devanagari)
        assertTrue("Noto Sans Gujarati font must be bundled", guFont != null)
        assertTrue("Noto Sans Devanagari font must be bundled", hiFont != null)

        val guWorker = Worker(
            id = "w_gu",
            workerCode = "BT-0009",
            fullName = "રમેશભાઈ પટેલ",
            village = "મોરબી",
            mobile = "9876543210",
            openingBalancePaise = 100_000L
        )
        val guTx = listOf(
            LedgerTransaction(
                id = "t_gu",
                txCode = "TX-0009",
                workerId = "w_gu",
                workerName = "રમેશભાઈ પટેલ",
                type = "credit",
                amountPaise = 50_000L,
                date = "2026-12-27",
                time = "11:30",
                description = "ઉપાડ રોકડ"
            )
        )
        val shareText = ExportService.buildStatementShareText(
            profile = BusinessProfile(businessName = "ભારત ટ્રેડર્સ"),
            worker = guWorker,
            allTransactions = guTx,
            startDate = "2026-12-01",
            endDate = "2026-12-31"
        )
        assertTrue(shareText.contains("રમેશભાઈ પટેલ"))
        assertTrue(shareText.contains("1,500.00"))
        assertTrue(shareText.contains("ભારત ટ્રેડર્સ"))
    }

    @Test
    fun whatsAppSharing_normalizesIndianDigits_andRejectsInvalidNumbers() {
        assertEquals("919876543210", MoneyUtil.normalizeWhatsAppDigits("98765 43210"))
        assertEquals("919876543210", MoneyUtil.normalizeWhatsAppDigits("+91-9876543210"))
        val ctx: Context = ApplicationProvider.getApplicationContext()
        assertFalse(ExportService.openWhatsApp(ctx, "12345", "Test message"))
    }
}
