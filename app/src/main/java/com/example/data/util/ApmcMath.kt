package com.example.data.util

import com.example.data.model.AccountingEntry
import com.example.data.model.ApmcReconciliationIssue
import com.example.data.model.ApmcReconciliationReport
import com.example.data.model.ApmcSale
import com.example.data.model.Arrival
import com.example.data.model.Buyer
import com.example.data.model.BuyerPayment
import com.example.data.model.CashBankAccount
import com.example.data.model.CashBankAccountType
import com.example.data.model.ChartAccountCode
import com.example.data.model.CommissionType
import com.example.data.model.Commodity
import com.example.data.model.ExpenseKind
import com.example.data.model.ExpenseRecord
import com.example.data.model.Farmer
import com.example.data.model.FarmerPayment
import com.example.data.model.JournalLine
import com.example.data.model.ProfitAndLossSummary
import com.example.data.model.SaleAllocation
import com.example.data.model.TrialBalanceRow
import com.example.data.model.WeightUnit
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * Exact integer-gram & integer-paise APMC accounting math ported from
 * SOURCE src/lib/apmcMath.ts. Zero floating-point drift on any money or weight value.
 */
object ApmcMath {

    fun unitToGramsFactor(unit: WeightUnit): Long = unit.gramsFactor

    private val WEIGHT_UNIT_SUFFIX_REGEX = Regex("(kgs?|kilograms?|quintals?|qtls?|mt|tonnes?|tons?)$", RegexOption.IGNORE_CASE)

    fun parseWeightToGrams(input: String, unit: WeightUnit): Long? {
        val cleaned = input.replace(",", "").replace(" ", "").trim()
            .replace(WEIGHT_UNIT_SUFFIX_REGEX, "")
        if (cleaned.isEmpty()) return null
        if (!Regex("^\\d+(\\.\\d{1,3})?$").matches(cleaned)) return null
        val parts = cleaned.split(".")
        val whole = parts[0].toLongOrNull() ?: return null
        val milli = parts.getOrElse(1) { "" }.padEnd(3, '0').toLongOrNull() ?: return null
        val factor = unit.gramsFactor
        return try {
            Math.addExact(
                Math.multiplyExact(whole, factor),
                Math.multiplyExact(milli, factor / 1000L)
            )
        } catch (_: ArithmeticException) {
            null
        }
    }

    fun gramsToUnitString(grams: Long, unit: WeightUnit, maxDecimals: Int = 2): String {
        val factor = unit.gramsFactor
        val isNeg = grams < 0L
        val absG = abs(grams)
        val whole = absG / factor
        val rem = absG % factor
        val scalePow = when (maxDecimals.coerceIn(0, 3)) {
            0 -> 1L
            1 -> 10L
            2 -> 100L
            else -> 1000L
        }
        val roundedScaled = (BigInteger.valueOf(rem)
            .multiply(BigInteger.valueOf(scalePow))
            .add(BigInteger.valueOf(factor / 2L)))
            .divide(BigInteger.valueOf(factor))
            .toLong()
        val carryWhole = whole + roundedScaled / scalePow
        val fracPart = roundedScaled % scalePow
        val rawFrac = if (maxDecimals <= 0) "" else fracPart.toString().padStart(maxDecimals, '0').trimEnd('0')
        val sign = if (isNeg && (carryWhole > 0 || rawFrac.isNotEmpty())) "-" else ""
        return if (rawFrac.isEmpty()) "$sign$carryWhole" else "$sign$carryWhole.$rawFrac"
    }

    fun formatWeight(grams: Long, unit: WeightUnit = WeightUnit.KG): String {
        val decimals = if (unit == WeightUnit.KG) 2 else 3
        return "${gramsToUnitString(grams, unit, decimals)} ${unit.shortLabel}"
    }

    /**
     * Exact integer-paise line gross amount using BigInteger:
     * round(quantityGrams * ratePaisePerUnit / unit.gramsFactor)
     */
    fun computeLineGrossPaise(quantityGrams: Long, ratePaisePerUnit: Long, unit: WeightUnit): Long {
        if (quantityGrams <= 0L || ratePaisePerUnit <= 0L) return 0L
        val num = BigInteger.valueOf(quantityGrams).multiply(BigInteger.valueOf(ratePaisePerUnit))
        val denom = BigInteger.valueOf(unit.gramsFactor)
        val rounded = num.add(denom.divide(BigInteger.valueOf(2L))).divide(denom)
        return rounded.longValueExact()
    }

    /**
     * Parse percentage string (e.g. "2.5") into integer basis points (250).
     * 1% = 100 bps, max 50% (5000 bps).
     */
    fun parsePercentToBps(input: String): Long? {
        val cleaned = input.replace("%", "").replace(",", "").replace(" ", "").trim()
        if (cleaned.isEmpty()) return 0L
        if (!Regex("^\\d+(\\.\\d{1,2})?$").matches(cleaned)) return null
        val parts = cleaned.split(".")
        val intPart = parts[0].toLongOrNull() ?: return null
        val fracPart = parts.getOrElse(1) { "" }.padEnd(2, '0').toLongOrNull() ?: return null
        val bps = intPart * 100L + fracPart
        return if (bps in 0L..5000L) bps else null
    }

    fun bpsToPercentString(bps: Long): String {
        val whole = bps / 100L
        val rem = abs(bps % 100L)
        return if (rem == 0L) whole.toString()
        else "$whole.${rem.toString().padStart(2, '0').trimEnd('0')}"
    }

    data class ResolvedCommissionRule(
        val commissionType: CommissionType,
        val rateBps: Long,
        val fixedPaise: Long,
        val effectiveFrom: String
    )

    fun resolveCommissionRuleForDate(commodity: Commodity, saleDate: String): ResolvedCommissionRule {
        val applicable = commodity.commissionHistory
            .filter { it.effectiveFrom.isNotBlank() && it.effectiveFrom <= saleDate }
            .sortedByDescending { it.effectiveFrom }
        val top = applicable.firstOrNull()
        return if (top != null) {
            ResolvedCommissionRule(
                commissionType = CommissionType.fromValue(top.commissionType),
                rateBps = top.rateBps,
                fixedPaise = top.fixedPaise,
                effectiveFrom = top.effectiveFrom
            )
        } else {
            ResolvedCommissionRule(
                commissionType = commodity.commissionTypeEnum,
                rateBps = commodity.commissionRateBps,
                fixedPaise = commodity.commissionFixedPaise,
                effectiveFrom = commodity.effectiveFrom
            )
        }
    }

    fun computeCommissionPaise(
        grossSalePaise: Long,
        totalWeightGrams: Long,
        unit: WeightUnit,
        commissionType: CommissionType,
        rateBps: Long,
        fixedPaise: Long
    ): Long {
        val gross = grossSalePaise.coerceAtLeast(0L)
        val raw = when (commissionType) {
            CommissionType.PERCENT -> {
                val bps = rateBps.coerceAtLeast(0L)
                BigInteger.valueOf(gross)
                    .multiply(BigInteger.valueOf(bps))
                    .add(BigInteger.valueOf(5000L))
                    .divide(BigInteger.valueOf(10_000L))
                    .longValueExact()
            }
            CommissionType.FIXED_PER_UNIT -> computeLineGrossPaise(totalWeightGrams, fixedPaise.coerceAtLeast(0L), unit)
            CommissionType.FIXED_PER_SALE -> fixedPaise.coerceAtLeast(0L)
        }
        return raw.coerceIn(0L, gross)
    }

    data class JournalTotals(val totalDebitPaise: Long, val totalCreditPaise: Long, val balanced: Boolean)

    fun sumJournalLines(lines: List<JournalLine>): JournalTotals {
        var dr = 0L
        var cr = 0L
        for (l in lines) {
            dr += l.debitPaise
            cr += l.creditPaise
        }
        return JournalTotals(dr, cr, dr > 0L && dr == cr)
    }

    fun cashBankChartCode(accountType: CashBankAccountType): ChartAccountCode =
        if (accountType == CashBankAccountType.CASH) ChartAccountCode.CASH else ChartAccountCode.BANK

    data class SaleJournalAlloc(val buyerId: String, val buyerBusinessName: String, val grossAmountPaise: Long)

    fun buildSaleJournalLines(
        saleCode: String,
        farmerId: String,
        farmerName: String,
        commissionPaise: Long,
        otherDeductionsPaise: Long,
        otherDeductionsNote: String,
        netFarmerPayablePaise: Long,
        allocations: List<SaleJournalAlloc>
    ): List<JournalLine> {
        val lines = mutableListOf<JournalLine>()
        for (alloc in allocations) {
            lines.add(
                JournalLine(
                    accountCode = ChartAccountCode.BUYER_RECEIVABLE.code,
                    accountRefId = alloc.buyerId,
                    partyName = alloc.buyerBusinessName,
                    debitPaise = alloc.grossAmountPaise,
                    creditPaise = 0L,
                    memo = "Sale $saleCode receivable"
                )
            )
        }
        if (netFarmerPayablePaise > 0L) {
            lines.add(
                JournalLine(
                    accountCode = ChartAccountCode.FARMER_PAYABLE.code,
                    accountRefId = farmerId,
                    partyName = farmerName,
                    debitPaise = 0L,
                    creditPaise = netFarmerPayablePaise,
                    memo = "Sale $saleCode net farmer payable"
                )
            )
        }
        if (commissionPaise > 0L) {
            lines.add(
                JournalLine(
                    accountCode = ChartAccountCode.COMMISSION_INCOME.code,
                    accountRefId = "",
                    partyName = "Brokerage Commission",
                    debitPaise = 0L,
                    creditPaise = commissionPaise,
                    memo = "Sale $saleCode commission"
                )
            )
        }
        if (otherDeductionsPaise > 0L) {
            lines.add(
                JournalLine(
                    accountCode = ChartAccountCode.OTHER_DEDUCTIONS.code,
                    accountRefId = "",
                    partyName = otherDeductionsNote.ifBlank { "Authorized Deductions" },
                    debitPaise = 0L,
                    creditPaise = otherDeductionsPaise,
                    memo = "Sale $saleCode deductions"
                )
            )
        }
        val check = sumJournalLines(lines)
        check(check.balanced) {
            "Unbalanced sale journal (${check.totalDebitPaise} Dr != ${check.totalCreditPaise} Cr)."
        }
        return lines
    }

    fun buildFarmerPaymentJournalLines(
        paymentCode: String,
        farmerId: String,
        farmerName: String,
        account: CashBankAccount,
        amountPaise: Long
    ): List<JournalLine> = listOf(
        JournalLine(
            accountCode = ChartAccountCode.FARMER_PAYABLE.code,
            accountRefId = farmerId,
            partyName = farmerName,
            debitPaise = amountPaise,
            creditPaise = 0L,
            memo = "Farmer payment $paymentCode"
        ),
        JournalLine(
            accountCode = cashBankChartCode(account.typeEnum).code,
            accountRefId = account.id,
            partyName = account.name,
            debitPaise = 0L,
            creditPaise = amountPaise,
            memo = "Paid via ${account.name}"
        )
    )

    fun buildBuyerCollectionJournalLines(
        paymentCode: String,
        buyerId: String,
        buyerBusinessName: String,
        account: CashBankAccount,
        amountPaise: Long
    ): List<JournalLine> = listOf(
        JournalLine(
            accountCode = cashBankChartCode(account.typeEnum).code,
            accountRefId = account.id,
            partyName = account.name,
            debitPaise = amountPaise,
            creditPaise = 0L,
            memo = "Received into ${account.name}"
        ),
        JournalLine(
            accountCode = ChartAccountCode.BUYER_RECEIVABLE.code,
            accountRefId = buyerId,
            partyName = buyerBusinessName,
            debitPaise = 0L,
            creditPaise = amountPaise,
            memo = "Buyer collection $paymentCode"
        )
    )

    fun buildExpenseJournalLines(
        expenseCode: String,
        kind: ExpenseKind,
        category: String,
        account: CashBankAccount,
        amountPaise: Long
    ): List<JournalLine> = if (kind == ExpenseKind.EXPENSE) {
        listOf(
            JournalLine(
                accountCode = ChartAccountCode.EXPENSE.code,
                accountRefId = "",
                partyName = category,
                debitPaise = amountPaise,
                creditPaise = 0L,
                memo = "Expense $expenseCode: $category"
            ),
            JournalLine(
                accountCode = cashBankChartCode(account.typeEnum).code,
                accountRefId = account.id,
                partyName = account.name,
                debitPaise = 0L,
                creditPaise = amountPaise,
                memo = "Paid via ${account.name}"
            )
        )
    } else {
        listOf(
            JournalLine(
                accountCode = cashBankChartCode(account.typeEnum).code,
                accountRefId = account.id,
                partyName = account.name,
                debitPaise = amountPaise,
                creditPaise = 0L,
                memo = "Received into ${account.name}"
            ),
            JournalLine(
                accountCode = ChartAccountCode.OTHER_INCOME.code,
                accountRefId = "",
                partyName = category,
                debitPaise = 0L,
                creditPaise = amountPaise,
                memo = "Other income $expenseCode: $category"
            )
        )
    }

    fun buildReversingJournalLines(originalLines: List<JournalLine>, refNote: String): List<JournalLine> =
        originalLines.map { line ->
            JournalLine(
                accountCode = line.accountCode,
                accountRefId = line.accountRefId,
                partyName = line.partyName,
                debitPaise = line.creditPaise,
                creditPaise = line.debitPaise,
                memo = "REVERSAL: $refNote"
            )
        }

    fun addDaysToISO(isoDate: String, days: Int): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = MoneyUtil.IST_TIME_ZONE }
        val parsed = runCatching { sdf.parse(isoDate) }.getOrNull() ?: return isoDate
        val cal = Calendar.getInstance(MoneyUtil.IST_TIME_ZONE).apply {
            time = parsed
            add(Calendar.DAY_OF_YEAR, days)
        }
        return sdf.format(cal.time)
    }

    fun isOverdueAllocation(alloc: SaleAllocation, refDate: String = MoneyUtil.todayISO()): Boolean =
        alloc.status != "paid" && alloc.status != "reversed" && alloc.outstandingPaise > 0L && alloc.dueDate < refDate

    fun computeTrialBalance(
        entries: List<AccountingEntry>,
        cashBankAccounts: List<CashBankAccount>,
        startDate: String? = null,
        endDate: String? = null
    ): List<TrialBalanceRow> {
        val totals = ChartAccountCode.entries.associateWith { longArrayOf(0L, 0L) }
        for (acc in cashBankAccounts) {
            if (acc.openingBalancePaise != 0L) {
                val t = totals.getValue(cashBankChartCode(acc.typeEnum))
                val eq = totals.getValue(ChartAccountCode.OPENING_EQUITY)
                if (acc.openingBalancePaise > 0L) {
                    t[0] += acc.openingBalancePaise
                    eq[1] += acc.openingBalancePaise
                } else {
                    t[1] += abs(acc.openingBalancePaise)
                    eq[0] += abs(acc.openingBalancePaise)
                }
            }
        }
        for (e in entries) {
            if (!startDate.isNullOrBlank() && e.date < startDate) continue
            if (!endDate.isNullOrBlank() && e.date > endDate) continue
            for (line in e.lines) {
                val bucket = totals.getValue(ChartAccountCode.fromCode(line.accountCode))
                bucket[0] += line.debitPaise
                bucket[1] += line.creditPaise
            }
        }
        return ChartAccountCode.entries.map { code ->
            val bucket = totals.getValue(code)
            TrialBalanceRow(
                accountCode = code,
                label = code.label,
                debitPaise = bucket[0],
                creditPaise = bucket[1],
                netBalancePaise = bucket[0] - bucket[1]
            )
        }
    }

    fun computeProfitAndLoss(
        entries: List<AccountingEntry>,
        startDate: String? = null,
        endDate: String? = null
    ): ProfitAndLossSummary {
        var comm = 0L
        var otherInc = 0L
        var otherDed = 0L
        var exp = 0L
        for (e in entries) {
            if (!startDate.isNullOrBlank() && e.date < startDate) continue
            if (!endDate.isNullOrBlank() && e.date > endDate) continue
            for (line in e.lines) {
                when (ChartAccountCode.fromCode(line.accountCode)) {
                    ChartAccountCode.COMMISSION_INCOME -> comm += line.creditPaise - line.debitPaise
                    ChartAccountCode.OTHER_INCOME -> otherInc += line.creditPaise - line.debitPaise
                    ChartAccountCode.OTHER_DEDUCTIONS -> otherDed += line.creditPaise - line.debitPaise
                    ChartAccountCode.EXPENSE -> exp += line.debitPaise - line.creditPaise
                    else -> Unit
                }
            }
        }
        val totalInc = comm + otherInc
        return ProfitAndLossSummary(
            commissionIncomePaise = comm,
            otherIncomePaise = otherInc,
            otherDeductionsCreditPaise = otherDed,
            totalIncomePaise = totalInc,
            expensesPaise = exp,
            netProfitPaise = totalInc - exp
        )
    }

    fun runApmcReconciliation(
        farmers: List<Farmer>,
        buyers: List<Buyer>,
        arrivals: List<Arrival>,
        sales: List<ApmcSale>,
        allocations: List<SaleAllocation>,
        farmerPayments: List<FarmerPayment>,
        buyerPayments: List<BuyerPayment>,
        expenses: List<ExpenseRecord>,
        cashBankAccounts: List<CashBankAccount>,
        entries: List<AccountingEntry>
    ): ApmcReconciliationReport {
        val issues = mutableListOf<ApmcReconciliationIssue>()
        var totalDr = 0L
        var totalCr = 0L

        for (entry in entries) {
            val check = sumJournalLines(entry.lines)
            totalDr += check.totalDebitPaise
            totalCr += check.totalCreditPaise
            if (!check.balanced || check.totalDebitPaise != entry.totalDebitPaise || check.totalCreditPaise != entry.totalCreditPaise) {
                issues.add(
                    ApmcReconciliationIssue(
                        severity = "error",
                        entity = "accounting_entries",
                        refId = entry.entryCode.ifBlank { entry.id },
                        message = "Journal entry debit and credit totals do not match.",
                        expectedPaiseOrGrams = check.totalDebitPaise,
                        actualPaiseOrGrams = check.totalCreditPaise
                    )
                )
            }
        }

        for (farmer in farmers) {
            val salesPayable = sales.filter { it.farmerId == farmer.id && !it.isReversed }.sumOf { it.netFarmerPayablePaise }
            val paid = farmerPayments.filter { it.farmerId == farmer.id && !it.isReversed }.sumOf { it.amountPaise }
            val expected = salesPayable - paid
            if (farmer.outstandingPayablePaise != expected) {
                issues.add(
                    ApmcReconciliationIssue(
                        severity = "error",
                        entity = "farmers",
                        refId = farmer.farmerCode,
                        message = "${farmer.fullName}: payable aggregate mismatches active sales minus payments.",
                        expectedPaiseOrGrams = expected,
                        actualPaiseOrGrams = farmer.outstandingPayablePaise
                    )
                )
            }
        }

        for (buyer in buyers) {
            val allocTotal = allocations.filter { it.buyerId == buyer.id && it.status != "reversed" }.sumOf { it.grossAmountPaise }
            val received = buyerPayments.filter { it.buyerId == buyer.id && !it.isReversed }.sumOf { it.amountPaise }
            val expected = allocTotal - received
            if (buyer.outstandingReceivablePaise != expected) {
                issues.add(
                    ApmcReconciliationIssue(
                        severity = "error",
                        entity = "buyers",
                        refId = buyer.buyerCode,
                        message = "${buyer.businessName}: receivable aggregate mismatches active invoices minus collections.",
                        expectedPaiseOrGrams = expected,
                        actualPaiseOrGrams = buyer.outstandingReceivablePaise
                    )
                )
            }
        }

        for (arr in arrivals) {
            val expectedNet = arr.grossWeightGrams - arr.deductionGrams
            val expectedRem = arr.netWeightGrams - arr.soldWeightGrams - arr.reservedWeightGrams
            if (arr.netWeightGrams != expectedNet || arr.remainingWeightGrams != expectedRem || arr.remainingWeightGrams < 0L) {
                issues.add(
                    ApmcReconciliationIssue(
                        severity = "error",
                        entity = "arrivals",
                        refId = arr.arrivalCode,
                        message = "Stock math mismatch on arrival ${arr.arrivalCode}.",
                        expectedPaiseOrGrams = expectedRem,
                        actualPaiseOrGrams = arr.remainingWeightGrams
                    )
                )
            }
            val soldFromSales = sales.filter { it.arrivalId == arr.id && !it.isReversed }.sumOf { it.totalWeightGrams }
            if (arr.soldWeightGrams != soldFromSales) {
                issues.add(
                    ApmcReconciliationIssue(
                        severity = "warning",
                        entity = "arrivals",
                        refId = arr.arrivalCode,
                        message = "Sold weight (${arr.soldWeightGrams}g) differs from active sales sum (${soldFromSales}g).",
                        expectedPaiseOrGrams = soldFromSales,
                        actualPaiseOrGrams = arr.soldWeightGrams
                    )
                )
            }
        }

        for (acc in cashBankAccounts) {
            val buyerIn = buyerPayments.filter { it.accountId == acc.id && !it.isReversed }.sumOf { it.amountPaise }
            val otherIn = expenses.filter { it.accountId == acc.id && it.kindEnum == ExpenseKind.OTHER_INCOME && !it.isReversed }.sumOf { it.amountPaise }
            val farmerOut = farmerPayments.filter { it.accountId == acc.id && !it.isReversed }.sumOf { it.amountPaise }
            val expOut = expenses.filter { it.accountId == acc.id && it.kindEnum == ExpenseKind.EXPENSE && !it.isReversed }.sumOf { it.amountPaise }
            val expectedBal = acc.openingBalancePaise + buyerIn + otherIn - farmerOut - expOut
            if (acc.currentBalancePaise != expectedBal) {
                issues.add(
                    ApmcReconciliationIssue(
                        severity = "error",
                        entity = "cash_bank_accounts",
                        refId = acc.accountCode,
                        message = "${acc.name}: balance mismatches opening + inflows - outflows.",
                        expectedPaiseOrGrams = expectedBal,
                        actualPaiseOrGrams = acc.currentBalancePaise
                    )
                )
            }
        }

        return ApmcReconciliationReport(
            checkedAt = MoneyUtil.nowIsoOffsetIST(),
            balancedJournals = totalDr == totalCr,
            journalCount = entries.size,
            totalDebitsPaise = totalDr,
            totalCreditsPaise = totalCr,
            issues = issues
        )
    }
}
