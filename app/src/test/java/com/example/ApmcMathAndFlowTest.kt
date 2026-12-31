package com.example

import com.example.data.model.AccountingEntry
import com.example.data.model.ApmcSale
import com.example.data.model.Arrival
import com.example.data.model.Buyer
import com.example.data.model.BuyerPayment
import com.example.data.model.CashBankAccount
import com.example.data.model.ChartAccountCode
import com.example.data.model.CommissionRuleEntry
import com.example.data.model.CommissionType
import com.example.data.model.Commodity
import com.example.data.model.ExpenseKind
import com.example.data.model.ExpenseRecord
import com.example.data.model.Farmer
import com.example.data.model.FarmerPayment
import com.example.data.model.JournalLine
import com.example.data.model.SaleAllocation
import com.example.data.model.WeightUnit
import com.example.data.model.Worker
import com.example.data.util.ApmcMath
import com.example.data.util.MoneyUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApmcMathAndFlowTest {

    @Test
    fun parseWeightToGrams_andFormat_areExactWithoutFloatDrift() {
        assertEquals(2500L, ApmcMath.parseWeightToGrams("2.5", WeightUnit.KG))
        assertEquals(250_000L, ApmcMath.parseWeightToGrams("2.5", WeightUnit.QUINTAL))
        assertEquals(1_250_000L, ApmcMath.parseWeightToGrams("1.25", WeightUnit.TONNE))
        assertNull(ApmcMath.parseWeightToGrams("abc", WeightUnit.KG))
        assertNull(ApmcMath.parseWeightToGrams("-5", WeightUnit.KG))
        assertNull(ApmcMath.parseWeightToGrams("1.2345", WeightUnit.KG))
        assertEquals("2.5 kg", ApmcMath.formatWeight(2500L, WeightUnit.KG))
        assertEquals("2.5 qtl", ApmcMath.formatWeight(250_000L, WeightUnit.QUINTAL))
    }

    @Test
    fun computeLineGrossPaise_usesBigIntegerRounding() {
        // 3.333 quintals @ ₹7,500.00/quintal = 333300g * 750000p / 100000g = 2499750p (₹24,997.50)
        assertEquals(2_499_750L, ApmcMath.computeLineGrossPaise(333_300L, 750_000L, WeightUnit.QUINTAL))
        // Large lot that would overflow 32-bit/double precision: 5000 qtl @ ₹12,345.67/qtl
        val hugeGross = ApmcMath.computeLineGrossPaise(500_000_000L, 1_234_567L, WeightUnit.QUINTAL)
        assertEquals(6_172_835_000L, hugeGross)
        assertEquals(0L, ApmcMath.computeLineGrossPaise(0L, 500_000L, WeightUnit.KG))
    }

    @Test
    fun commissionRules_effectiveDated_andBpsCalculation() {
        assertEquals(250L, ApmcMath.parsePercentToBps("2.5"))
        assertEquals("2.5", ApmcMath.bpsToPercentString(250L))
        assertNull(ApmcMath.parsePercentToBps("60"))

        val cotton = Commodity(
            id = "cmd1", name = "Cotton", defaultUnit = "quintal",
            commissionType = "percent", commissionRateBps = 300L,
            effectiveFrom = "2026-12-15",
            commissionHistory = listOf(
                CommissionRuleEntry(effectiveFrom = "2026-12-15", commissionType = "percent", rateBps = 300L),
                CommissionRuleEntry(effectiveFrom = "2026-01-01", commissionType = "percent", rateBps = 200L)
            )
        )
        val dec10Rule = ApmcMath.resolveCommissionRuleForDate(cotton, "2026-12-10")
        assertEquals(200L, dec10Rule.rateBps)
        val dec20Rule = ApmcMath.resolveCommissionRuleForDate(cotton, "2026-12-20")
        assertEquals(300L, dec20Rule.rateBps)

        assertEquals(20_000L, ApmcMath.computeCommissionPaise(1_000_000L, 200_000L, WeightUnit.QUINTAL, CommissionType.PERCENT, 200L, 0L))
        assertEquals(10_000L, ApmcMath.computeCommissionPaise(1_000_000L, 200_000L, WeightUnit.QUINTAL, CommissionType.FIXED_PER_UNIT, 0L, 5_000L))
        assertEquals(15_000L, ApmcMath.computeCommissionPaise(1_000_000L, 200_000L, WeightUnit.QUINTAL, CommissionType.FIXED_PER_SALE, 0L, 15_000L))
        // Never exceeds gross
        assertEquals(1_000L, ApmcMath.computeCommissionPaise(1_000L, 100_000L, WeightUnit.KG, CommissionType.FIXED_PER_SALE, 0L, 9_999L))
    }

    @Test
    fun endToEndDoubleEntry_trialBalance_pnl_andReconciliationPass() {
        val acc = CashBankAccount(id = "acc1", accountCode = "CASH-1", name = "Main Cash", accountType = "cash", openingBalancePaise = 1_000_000L, currentBalancePaise = 1_000_000L)
        val farmer = Farmer(
            id = "f1", farmerCode = "FRM-1", fullName = "Kishore", village = "Morbi",
            totalArrivedGrams = 100_000L, totalSoldGrams = 100_000L,
            totalGrossSalePaise = 500_000L, totalCommissionPaise = 12_500L,
            totalPayablePaise = 487_500L, totalPaidPaise = 200_000L, outstandingPayablePaise = 287_500L
        )
        val buyer = Buyer(
            id = "b1", buyerCode = "BUY-1", businessName = "Patel Agro",
            totalPurchasedGrams = 100_000L, totalPurchasePaise = 500_000L,
            totalReceivedPaise = 300_000L, outstandingReceivablePaise = 200_000L
        )
        val arr = Arrival(
            id = "arr1", arrivalCode = "ARR-1", farmerId = "f1", commodityId = "c1",
            grossWeightGrams = 102_000L, deductionGrams = 2_000L, netWeightGrams = 100_000L,
            soldWeightGrams = 100_000L, reservedWeightGrams = 0L, remainingWeightGrams = 0L, status = "sold"
        )
        val sale = ApmcSale(
            id = "sal1", saleCode = "SAL-1", arrivalId = "arr1", farmerId = "f1",
            date = "2026-12-20", unit = "quintal", totalWeightGrams = 100_000L,
            grossSalePaise = 500_000L, commissionPaise = 12_500L, netFarmerPayablePaise = 487_500L
        )
        val alloc = SaleAllocation(
            id = "alc1", saleId = "sal1", buyerId = "b1", date = "2026-12-20", dueDate = "2026-12-27",
            grossAmountPaise = 500_000L, collectedPaise = 300_000L, outstandingPaise = 200_000L, status = "partial"
        )
        val fPay = FarmerPayment(id = "fp1", farmerId = "f1", accountId = "acc1", date = "2026-12-21", amountPaise = 200_000L)
        val bPay = BuyerPayment(id = "bp1", buyerId = "b1", accountId = "acc1", date = "2026-12-21", amountPaise = 300_000L, allocatedPaise = 300_000L)
        val exp = ExpenseRecord(id = "ex1", kind = "expense", category = "Hamali", accountId = "acc1", date = "2026-12-22", amountPaise = 2_500L)
        val updatedAcc = acc.copy(currentBalancePaise = 1_000_000L + 300_000L - 200_000L - 2_500L)

        val saleLines = ApmcMath.buildSaleJournalLines("SAL-1", "f1", "Kishore", 12_500L, 0L, "", 487_500L, listOf(ApmcMath.SaleJournalAlloc("b1", "Patel Agro", 500_000L)))
        val fpLines = ApmcMath.buildFarmerPaymentJournalLines("FPY-1", "f1", "Kishore", acc, 200_000L)
        val bpLines = ApmcMath.buildBuyerCollectionJournalLines("BPY-1", "b1", "Patel Agro", acc, 300_000L)
        val expLines = ApmcMath.buildExpenseJournalLines("EXP-1", ExpenseKind.EXPENSE, "Hamali", acc, 2_500L)

        val entries = listOf(
            AccountingEntry(id = "j1", date = "2026-12-20", totalDebitPaise = 500_000L, totalCreditPaise = 500_000L, lines = saleLines),
            AccountingEntry(id = "j2", date = "2026-12-21", totalDebitPaise = 200_000L, totalCreditPaise = 200_000L, lines = fpLines),
            AccountingEntry(id = "j3", date = "2026-12-21", totalDebitPaise = 300_000L, totalCreditPaise = 300_000L, lines = bpLines),
            AccountingEntry(id = "j4", date = "2026-12-22", totalDebitPaise = 2_500L, totalCreditPaise = 2_500L, lines = expLines)
        )

        val tb = ApmcMath.computeTrialBalance(entries, listOf(updatedAcc))
        assertEquals(tb.sumOf { it.debitPaise }, tb.sumOf { it.creditPaise })

        val pnl = ApmcMath.computeProfitAndLoss(entries)
        assertEquals(12_500L, pnl.commissionIncomePaise)
        assertEquals(2_500L, pnl.expensesPaise)
        assertEquals(10_000L, pnl.netProfitPaise)

        val report = ApmcMath.runApmcReconciliation(
            listOf(farmer), listOf(buyer), listOf(arr), listOf(sale), listOf(alloc),
            listOf(fPay), listOf(bPay), listOf(exp), listOf(updatedAcc), entries
        )
        assertTrue(report.balancedJournals)
        assertTrue("Expected zero issues, got: ${report.issues}", report.issues.isEmpty())

        // Reversing lines mirror debits and credits
        val rev = ApmcMath.buildReversingJournalLines(saleLines, "SAL-1")
        assertTrue(ApmcMath.sumJournalLines(rev).balanced)
        assertEquals(500_000L, rev.sumOf { it.creditPaise })

        // Overdue detection
        assertTrue(ApmcMath.isOverdueAllocation(alloc, refDate = "2026-12-30"))
        assertFalse(ApmcMath.isOverdueAllocation(alloc, refDate = "2026-12-25"))
        assertEquals("2027-01-03", ApmcMath.addDaysToISO("2026-12-27", 7))

        // Intentional mismatch detected
        val badReport = ApmcMath.runApmcReconciliation(
            listOf(farmer.copy(outstandingPayablePaise = 999_999L)),
            listOf(buyer), listOf(arr), listOf(sale), listOf(alloc),
            listOf(fPay), listOf(bPay), listOf(exp), listOf(updatedAcc),
            entries + AccountingEntry(
                id = "j_bad", date = "2026-12-22", totalDebitPaise = 100L, totalCreditPaise = 50L,
                lines = listOf(JournalLine(ChartAccountCode.CASH.code, debitPaise = 100L), JournalLine(ChartAccountCode.EXPENSE.code, creditPaise = 50L))
            )
        )
        assertFalse(badReport.balancedJournals)
        assertTrue(badReport.issues.any { it.entity == "farmers" })
        assertTrue(badReport.issues.any { it.entity == "accounting_entries" })
    }

    @Test
    fun workerLedger_remainsStrictlyIndependentFromApmc() {
        val worker = Worker(id = "w1", fullName = "Rahul", openingBalancePaise = 50_000L, totalCreditPaise = 10_000L, totalDebitPaise = 5_000L, totalPaymentsPaise = 20_000L, outstandingBalancePaise = 35_000L)
        val recomputed = MoneyUtil.computeOutstandingPaise(worker.openingBalancePaise, worker.totalCreditPaise, worker.totalDebitPaise, worker.totalPaymentsPaise)
        assertEquals(35_000L, recomputed)
    }
}
