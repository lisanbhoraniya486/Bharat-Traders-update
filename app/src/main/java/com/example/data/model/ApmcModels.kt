package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class WeightUnit(val value: String, val shortLabel: String, val gramsFactor: Long) {
    KG("kg", "kg", 1_000L),
    QUINTAL("quintal", "qtl", 100_000L),
    TONNE("tonne", "MT", 1_000_000L);

    companion object {
        fun fromValue(v: String?): WeightUnit =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) || it.shortLabel.equals(v, ignoreCase = true) } ?: KG
    }
}

enum class CommissionType(val value: String) {
    PERCENT("percent"),
    FIXED_PER_UNIT("fixed_per_unit"),
    FIXED_PER_SALE("fixed_per_sale");

    companion object {
        fun fromValue(v: String?): CommissionType =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: PERCENT
    }
}

enum class CashBankAccountType(val value: String) {
    CASH("cash"),
    BANK("bank"),
    UPI("upi");

    companion object {
        fun fromValue(v: String?): CashBankAccountType =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: CASH
    }
}

enum class ArrivalStatus(val value: String) {
    OPEN("open"),
    PARTIAL("partial"),
    SOLD("sold"),
    CLOSED("closed");

    companion object {
        fun fromValue(v: String?): ArrivalStatus =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: OPEN
    }
}

enum class AllocationStatus(val value: String) {
    OPEN("open"),
    PARTIAL("partial"),
    PAID("paid"),
    REVERSED("reversed");

    companion object {
        fun fromValue(v: String?): AllocationStatus =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: OPEN
    }
}

enum class ApmcPaymentMethod(val value: String) {
    CASH("Cash"),
    UPI("UPI"),
    BANK_TRANSFER("Bank Transfer"),
    CHEQUE("Cheque"),
    OTHER("Other");

    companion object {
        fun fromValue(v: String?): ApmcPaymentMethod =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: CASH
    }
}

enum class ExpenseKind(val value: String) {
    EXPENSE("expense"),
    OTHER_INCOME("other_income");

    companion object {
        fun fromValue(v: String?): ExpenseKind =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: EXPENSE
    }
}

enum class ChartAccountCode(val code: String, val label: String) {
    CASH("CASH", "Cash Accounts"),
    BANK("BANK", "Bank & UPI Accounts"),
    BUYER_RECEIVABLE("BUYER_RECEIVABLE", "Buyer Receivables"),
    FARMER_PAYABLE("FARMER_PAYABLE", "Farmer Payables"),
    COMMISSION_INCOME("COMMISSION_INCOME", "Commission Income"),
    OTHER_DEDUCTIONS("OTHER_DEDUCTIONS", "Authorized Deductions"),
    OTHER_INCOME("OTHER_INCOME", "Other Income"),
    EXPENSE("EXPENSE", "Business Expenses"),
    OPENING_EQUITY("OPENING_EQUITY", "Opening Balance Equity");

    companion object {
        fun fromCode(v: String?): ChartAccountCode =
            entries.firstOrNull { it.code.equals(v, ignoreCase = true) } ?: EXPENSE
    }
}

/**
 * All APMC models deliberately omit @DocumentId so Firestore documents written by
 * the web app (which embed an "id" field inside the map) deserialize cleanly without crashing.
 */

@Keep
@IgnoreExtraProperties
data class Farmer(
    val id: String = "",
    val ownerId: String = "",
    val farmerCode: String = "",
    val fullName: String = "",
    val fatherName: String = "",
    val village: String = "",
    val mobile: String = "",
    val address: String = "",
    val bankName: String = "",
    val bankAccountNumber: String = "",
    val bankIfsc: String = "",
    val notes: String = "",
    val totalArrivedGrams: Long = 0L,
    val totalSoldGrams: Long = 0L,
    val totalGrossSalePaise: Long = 0L,
    val totalCommissionPaise: Long = 0L,
    val totalDeductionsPaise: Long = 0L,
    val totalPayablePaise: Long = 0L,
    val totalPaidPaise: Long = 0L,
    val outstandingPayablePaise: Long = 0L,
    val arrivalCount: Long = 0L,
    val saleCount: Long = 0L,
    val paymentCount: Long = 0L,
    val lastActivityDate: String = "",
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isActive: Boolean get() = status.equals("active", ignoreCase = true)
}

@Keep
@IgnoreExtraProperties
data class Buyer(
    val id: String = "",
    val ownerId: String = "",
    val buyerCode: String = "",
    val businessName: String = "",
    val ownerName: String = "",
    val mobile: String = "",
    val address: String = "",
    val village: String = "",
    val gstin: String = "",
    val notes: String = "",
    val totalPurchasedGrams: Long = 0L,
    val totalPurchasePaise: Long = 0L,
    val totalReceivedPaise: Long = 0L,
    val outstandingReceivablePaise: Long = 0L,
    val purchaseCount: Long = 0L,
    val paymentCount: Long = 0L,
    val lastActivityDate: String = "",
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isActive: Boolean get() = status.equals("active", ignoreCase = true)
}

@Keep
@IgnoreExtraProperties
data class CommissionRuleEntry(
    val effectiveFrom: String = "",
    val commissionType: String = "percent",
    val rateBps: Long = 0L,
    val fixedPaise: Long = 0L,
    val note: String = ""
)

@Keep
@IgnoreExtraProperties
data class Commodity(
    val id: String = "",
    val ownerId: String = "",
    val code: String = "",
    val name: String = "",
    val defaultUnit: String = "kg",
    val commissionType: String = "percent",
    val commissionRateBps: Long = 0L,
    val commissionFixedPaise: Long = 0L,
    val effectiveFrom: String = "",
    val commissionHistory: List<CommissionRuleEntry> = emptyList(),
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isActive: Boolean get() = status.equals("active", ignoreCase = true)
    val unitEnum: WeightUnit get() = WeightUnit.fromValue(defaultUnit)
    val commissionTypeEnum: CommissionType get() = CommissionType.fromValue(commissionType)
}

@Keep
@IgnoreExtraProperties
data class CashBankAccount(
    val id: String = "",
    val ownerId: String = "",
    val accountCode: String = "",
    val name: String = "",
    val accountType: String = "cash",
    val accountNumber: String = "",
    val ifsc: String = "",
    val openingBalancePaise: Long = 0L,
    val currentBalancePaise: Long = 0L,
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isActive: Boolean get() = status.equals("active", ignoreCase = true)
    val typeEnum: CashBankAccountType get() = CashBankAccountType.fromValue(accountType)
}

@Keep
@IgnoreExtraProperties
data class Arrival(
    val id: String = "",
    val ownerId: String = "",
    val arrivalCode: String = "",
    val farmerId: String = "",
    val farmerCode: String = "",
    val farmerName: String = "",
    val farmerVillage: String = "",
    val commodityId: String = "",
    val commodityName: String = "",
    val variety: String = "",
    val date: String = "",
    val unit: String = "kg",
    val bagCount: Long = 0L,
    val grossWeightGrams: Long = 0L,
    val deductionGrams: Long = 0L,
    val netWeightGrams: Long = 0L,
    val soldWeightGrams: Long = 0L,
    val reservedWeightGrams: Long = 0L,
    val remainingWeightGrams: Long = 0L,
    val qualityGrade: String = "",
    val vehicleNumber: String = "",
    val weighmentNote: String = "",
    val notes: String = "",
    val status: String = "open",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val unitEnum: WeightUnit get() = WeightUnit.fromValue(unit)
    val statusEnum: ArrivalStatus get() = ArrivalStatus.fromValue(status)
}

@Keep
@IgnoreExtraProperties
data class ArrivalWeight(
    val id: String = "",
    val ownerId: String = "",
    val arrivalId: String = "",
    val date: String = "",
    val bagCount: Long = 0L,
    val grossWeightGrams: Long = 0L,
    val deductionGrams: Long = 0L,
    val netWeightGrams: Long = 0L,
    val slipNumber: String = "",
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ApmcSale(
    val id: String = "",
    val ownerId: String = "",
    val saleCode: String = "",
    val arrivalId: String = "",
    val arrivalCode: String = "",
    val farmerId: String = "",
    val farmerCode: String = "",
    val farmerName: String = "",
    val commodityId: String = "",
    val commodityName: String = "",
    val date: String = "",
    val unit: String = "kg",
    val totalWeightGrams: Long = 0L,
    val grossSalePaise: Long = 0L,
    val commissionType: String = "percent",
    val commissionRateBps: Long = 0L,
    val commissionFixedPaise: Long = 0L,
    val commissionPaise: Long = 0L,
    val commissionOverridden: Boolean = false,
    val overrideReason: String = "",
    val otherDeductionsPaise: Long = 0L,
    val otherDeductionsNote: String = "",
    val netFarmerPayablePaise: Long = 0L,
    val allocationCount: Long = 1L,
    val notes: String = "",
    val status: String = "active",
    val reversalReason: String = "",
    val stockRestoredOnReversal: Boolean = false,
    val idempotencyKey: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isReversed: Boolean get() = status.equals("reversed", ignoreCase = true)
    val unitEnum: WeightUnit get() = WeightUnit.fromValue(unit)
    val commissionTypeEnum: CommissionType get() = CommissionType.fromValue(commissionType)
}

@Keep
@IgnoreExtraProperties
data class SaleAllocation(
    val id: String = "",
    val ownerId: String = "",
    val saleId: String = "",
    val saleCode: String = "",
    val arrivalId: String = "",
    val farmerId: String = "",
    val farmerName: String = "",
    val buyerId: String = "",
    val buyerCode: String = "",
    val buyerBusinessName: String = "",
    val commodityId: String = "",
    val commodityName: String = "",
    val date: String = "",
    val dueDate: String = "",
    val unit: String = "kg",
    val quantityGrams: Long = 0L,
    val ratePaisePerUnit: Long = 0L,
    val grossAmountPaise: Long = 0L,
    val collectedPaise: Long = 0L,
    val outstandingPaise: Long = 0L,
    val status: String = "open",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: AllocationStatus get() = AllocationStatus.fromValue(status)
    val unitEnum: WeightUnit get() = WeightUnit.fromValue(unit)
}

@Keep
@IgnoreExtraProperties
data class FarmerSettlement(
    val id: String = "",
    val ownerId: String = "",
    val settlementCode: String = "",
    val saleId: String = "",
    val saleCode: String = "",
    val arrivalId: String = "",
    val farmerId: String = "",
    val farmerCode: String = "",
    val farmerName: String = "",
    val commodityName: String = "",
    val date: String = "",
    val grossSalePaise: Long = 0L,
    val commissionPaise: Long = 0L,
    val otherDeductionsPaise: Long = 0L,
    val netPayablePaise: Long = 0L,
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FarmerPayment(
    val id: String = "",
    val ownerId: String = "",
    val paymentCode: String = "",
    val farmerId: String = "",
    val farmerCode: String = "",
    val farmerName: String = "",
    val accountId: String = "",
    val accountName: String = "",
    val date: String = "",
    val amountPaise: Long = 0L,
    val paymentMethod: String = "Cash",
    val referenceNumber: String = "",
    val isAdvance: Boolean = false,
    val notes: String = "",
    val status: String = "active",
    val reversalReason: String = "",
    val idempotencyKey: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isReversed: Boolean get() = status.equals("reversed", ignoreCase = true)
}

@Keep
@IgnoreExtraProperties
data class BuyerPaymentAllocationItem(
    val allocationId: String = "",
    val saleId: String = "",
    val saleCode: String = "",
    val appliedPaise: Long = 0L
)

@Keep
@IgnoreExtraProperties
data class BuyerPayment(
    val id: String = "",
    val ownerId: String = "",
    val paymentCode: String = "",
    val buyerId: String = "",
    val buyerCode: String = "",
    val buyerBusinessName: String = "",
    val accountId: String = "",
    val accountName: String = "",
    val date: String = "",
    val amountPaise: Long = 0L,
    val allocatedPaise: Long = 0L,
    val unallocatedPaise: Long = 0L,
    val paymentMethod: String = "Cash",
    val referenceNumber: String = "",
    val allocations: List<BuyerPaymentAllocationItem> = emptyList(),
    val notes: String = "",
    val status: String = "active",
    val reversalReason: String = "",
    val idempotencyKey: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isReversed: Boolean get() = status.equals("reversed", ignoreCase = true)
}

@Keep
@IgnoreExtraProperties
data class CommissionRecord(
    val id: String = "",
    val ownerId: String = "",
    val saleId: String = "",
    val saleCode: String = "",
    val arrivalId: String = "",
    val farmerId: String = "",
    val farmerName: String = "",
    val commodityId: String = "",
    val commodityName: String = "",
    val date: String = "",
    val grossSalePaise: Long = 0L,
    val commissionType: String = "percent",
    val commissionRateBps: Long = 0L,
    val commissionFixedPaise: Long = 0L,
    val commissionPaise: Long = 0L,
    val overridden: Boolean = false,
    val overrideReason: String = "",
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ExpenseRecord(
    val id: String = "",
    val ownerId: String = "",
    val expenseCode: String = "",
    val kind: String = "expense",
    val category: String = "",
    val accountId: String = "",
    val accountName: String = "",
    val date: String = "",
    val amountPaise: Long = 0L,
    val paymentMethod: String = "Cash",
    val referenceNumber: String = "",
    val description: String = "",
    val notes: String = "",
    val status: String = "active",
    val reversalReason: String = "",
    val idempotencyKey: String = "",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isReversed: Boolean get() = status.equals("reversed", ignoreCase = true)
    val kindEnum: ExpenseKind get() = ExpenseKind.fromValue(kind)
}

@Keep
@IgnoreExtraProperties
data class JournalLine(
    val accountCode: String = "",
    val accountRefId: String = "",
    val partyName: String = "",
    val debitPaise: Long = 0L,
    val creditPaise: Long = 0L,
    val memo: String = ""
)

@Keep
@IgnoreExtraProperties
data class AccountingEntry(
    val id: String = "",
    val ownerId: String = "",
    val entryCode: String = "",
    val date: String = "",
    val refType: String = "sale",
    val refId: String = "",
    val description: String = "",
    val totalDebitPaise: Long = 0L,
    val totalCreditPaise: Long = 0L,
    val lines: List<JournalLine> = emptyList(),
    val isReversal: Boolean = false,
    val reversesEntryId: String = "",
    val status: String = "posted",
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

// --- UI Drafts ---

data class FarmerDraft(
    val id: String? = null,
    val fullName: String = "",
    val fatherName: String = "",
    val village: String = "",
    val mobile: String = "",
    val address: String = "",
    val bankName: String = "",
    val bankAccountNumber: String = "",
    val bankIfsc: String = "",
    val notes: String = "",
    val status: String = "active"
)

data class BuyerDraft(
    val id: String? = null,
    val businessName: String = "",
    val ownerName: String = "",
    val mobile: String = "",
    val address: String = "",
    val village: String = "",
    val gstin: String = "",
    val notes: String = "",
    val status: String = "active"
)

data class CommodityDraft(
    val id: String? = null,
    val name: String = "",
    val code: String = "",
    val defaultUnit: WeightUnit = WeightUnit.KG,
    val commissionType: CommissionType = CommissionType.PERCENT,
    val commissionPercent: String = "2",
    val commissionFixed: String = "",
    val effectiveFrom: String = "",
    val note: String = ""
)

data class CashBankAccountDraft(
    val id: String? = null,
    val name: String = "",
    val accountCode: String = "",
    val accountType: CashBankAccountType = CashBankAccountType.CASH,
    val accountNumber: String = "",
    val ifsc: String = "",
    val openingBalance: String = "0"
)

data class ArrivalDraft(
    val farmerId: String = "",
    val commodityId: String = "",
    val variety: String = "",
    val date: String = "",
    val unit: WeightUnit = WeightUnit.KG,
    val bagCount: String = "0",
    val grossWeight: String = "",
    val deductionWeight: String = "0",
    val qualityGrade: String = "",
    val vehicleNumber: String = "",
    val weighmentNote: String = "",
    val notes: String = ""
)

data class SaleAllocationDraft(
    val buyerId: String = "",
    val quantity: String = "",
    val rate: String = "",
    val dueDate: String = ""
)

data class SaleDraft(
    val arrivalId: String = "",
    val date: String = "",
    val unit: WeightUnit = WeightUnit.KG,
    val allocations: List<SaleAllocationDraft> = emptyList(),
    val otherDeductions: String = "0",
    val otherDeductionsNote: String = "",
    val overrideCommission: Boolean = false,
    val overrideCommissionAmount: String = "",
    val overrideReason: String = "",
    val notes: String = "",
    val idempotencyKey: String = ""
)

// --- Reports & Reconciliation ---

data class TrialBalanceRow(
    val accountCode: ChartAccountCode,
    val label: String,
    val debitPaise: Long,
    val creditPaise: Long,
    val netBalancePaise: Long
)

data class ProfitAndLossSummary(
    val commissionIncomePaise: Long,
    val otherIncomePaise: Long,
    val otherDeductionsCreditPaise: Long,
    val totalIncomePaise: Long,
    val expensesPaise: Long,
    val netProfitPaise: Long
)

data class ApmcReconciliationIssue(
    val severity: String, // "error" | "warning"
    val entity: String,
    val refId: String,
    val message: String,
    val expectedPaiseOrGrams: Long? = null,
    val actualPaiseOrGrams: Long? = null
)

data class ApmcReconciliationReport(
    val checkedAt: String,
    val balancedJournals: Boolean,
    val journalCount: Int,
    val totalDebitsPaise: Long,
    val totalCreditsPaise: Long,
    val issues: List<ApmcReconciliationIssue>
)
