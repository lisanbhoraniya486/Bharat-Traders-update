package com.example.data.export

import com.example.data.model.AccountingEntry
import com.example.data.model.ApmcSale
import com.example.data.model.Arrival
import com.example.data.model.ArrivalWeight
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
import com.example.data.model.SaleAllocation
import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

/**
 * Snapshot holding all 14 APMC collections for schema v3 AES-256-GCM backup and restore.
 * Strictly separate from Worker Ledger collections.
 */
data class ApmcBackupSnapshot(
    val farmers: List<Farmer> = emptyList(),
    val buyers: List<Buyer> = emptyList(),
    val commodities: List<Commodity> = emptyList(),
    val cashBankAccounts: List<CashBankAccount> = emptyList(),
    val arrivals: List<Arrival> = emptyList(),
    val arrivalWeights: List<ArrivalWeight> = emptyList(),
    val sales: List<ApmcSale> = emptyList(),
    val saleAllocations: List<SaleAllocation> = emptyList(),
    val farmerSettlements: List<FarmerSettlement> = emptyList(),
    val farmerPayments: List<FarmerPayment> = emptyList(),
    val buyerPayments: List<BuyerPayment> = emptyList(),
    val commissionRecords: List<CommissionRecord> = emptyList(),
    val expenses: List<ExpenseRecord> = emptyList(),
    val accountingEntries: List<AccountingEntry> = emptyList()
) {
    val totalRecords: Int
        get() = farmers.size + buyers.size + commodities.size + cashBankAccounts.size +
            arrivals.size + arrivalWeights.size + sales.size + saleAllocations.size +
            farmerSettlements.size + farmerPayments.size + buyerPayments.size +
            commissionRecords.size + expenses.size + accountingEntries.size

    fun collectionCounts(): Map<String, Int> = linkedMapOf(
        "farmers" to farmers.size,
        "buyers" to buyers.size,
        "commodities" to commodities.size,
        "cash_bank_accounts" to cashBankAccounts.size,
        "arrivals" to arrivals.size,
        "arrival_weights" to arrivalWeights.size,
        "sales" to sales.size,
        "sale_allocations" to saleAllocations.size,
        "farmer_settlements" to farmerSettlements.size,
        "farmer_payments" to farmerPayments.size,
        "buyer_payments" to buyerPayments.size,
        "commission_records" to commissionRecords.size,
        "expenses" to expenses.size,
        "accounting_entries" to accountingEntries.size
    )
}

data class BackupRestorePreview(
    val schemaVersion: Int,
    val ownerId: String,
    val exportedAt: String,
    val newWorkers: Int,
    val skippedWorkers: Int,
    val newTransactions: Int,
    val skippedTransactions: Int,
    val newApmcByCollection: Map<String, Int>,
    val skippedApmcByCollection: Map<String, Int>,
    val warnings: List<String>,
    val validationErrors: List<String>
) {
    val totalNewApmc: Int get() = newApmcByCollection.values.sum()
    val totalSkippedApmc: Int get() = skippedApmcByCollection.values.sum()
    val canProceed: Boolean get() = validationErrors.isEmpty()
}

data class ApmcRestoreResult(
    val importedByCollection: Map<String, Int>,
    val skippedByCollection: Map<String, Int>,
    val totalImported: Int,
    val totalSkipped: Int
)

/**
 * Pure JSON codec for all 14 APMC Firestore collections.
 * Preserves exact document IDs, ownerId, timestamps (epoch millis), integer paise/grams,
 * and nested arrays without using floating point math.
 */
object ApmcBackupCodec {

    val ALL_COLLECTIONS: List<String> = listOf(
        "farmers",
        "buyers",
        "commodities",
        "cash_bank_accounts",
        "arrivals",
        "arrival_weights",
        "sales",
        "sale_allocations",
        "farmer_settlements",
        "farmer_payments",
        "buyer_payments",
        "commission_records",
        "expenses",
        "accounting_entries"
    )

    private fun tsToMs(ts: Timestamp?): Long = ts?.toDate()?.time ?: 0L
    private fun msToTs(ms: Long): Timestamp? = if (ms > 0L) Timestamp(Date(ms)) else null

    fun encodeSnapshot(snap: ApmcBackupSnapshot): JSONObject = JSONObject().apply {
        put("farmers", JSONArray().apply {
            snap.farmers.forEach { f ->
                put(JSONObject().apply {
                    put("id", f.id)
                    put("ownerId", f.ownerId)
                    put("farmerCode", f.farmerCode)
                    put("fullName", f.fullName)
                    put("fatherName", f.fatherName)
                    put("village", f.village)
                    put("mobile", f.mobile)
                    put("address", f.address)
                    put("bankName", f.bankName)
                    put("bankAccountNumber", f.bankAccountNumber)
                    put("bankIfsc", f.bankIfsc)
                    put("notes", f.notes)
                    put("totalArrivedGrams", f.totalArrivedGrams)
                    put("totalSoldGrams", f.totalSoldGrams)
                    put("totalGrossSalePaise", f.totalGrossSalePaise)
                    put("totalCommissionPaise", f.totalCommissionPaise)
                    put("totalDeductionsPaise", f.totalDeductionsPaise)
                    put("totalPayablePaise", f.totalPayablePaise)
                    put("totalPaidPaise", f.totalPaidPaise)
                    put("outstandingPayablePaise", f.outstandingPayablePaise)
                    put("arrivalCount", f.arrivalCount)
                    put("saleCount", f.saleCount)
                    put("paymentCount", f.paymentCount)
                    put("lastActivityDate", f.lastActivityDate)
                    put("status", f.status)
                    put("createdAtMs", tsToMs(f.createdAt))
                    put("updatedAtMs", tsToMs(f.updatedAt))
                })
            }
        })
        put("buyers", JSONArray().apply {
            snap.buyers.forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id)
                    put("ownerId", b.ownerId)
                    put("buyerCode", b.buyerCode)
                    put("businessName", b.businessName)
                    put("ownerName", b.ownerName)
                    put("mobile", b.mobile)
                    put("address", b.address)
                    put("village", b.village)
                    put("gstin", b.gstin)
                    put("notes", b.notes)
                    put("totalPurchasedGrams", b.totalPurchasedGrams)
                    put("totalPurchasePaise", b.totalPurchasePaise)
                    put("totalReceivedPaise", b.totalReceivedPaise)
                    put("outstandingReceivablePaise", b.outstandingReceivablePaise)
                    put("purchaseCount", b.purchaseCount)
                    put("paymentCount", b.paymentCount)
                    put("lastActivityDate", b.lastActivityDate)
                    put("status", b.status)
                    put("createdAtMs", tsToMs(b.createdAt))
                    put("updatedAtMs", tsToMs(b.updatedAt))
                })
            }
        })
        put("commodities", JSONArray().apply {
            snap.commodities.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id)
                    put("ownerId", c.ownerId)
                    put("code", c.code)
                    put("name", c.name)
                    put("defaultUnit", c.defaultUnit)
                    put("commissionType", c.commissionType)
                    put("commissionRateBps", c.commissionRateBps)
                    put("commissionFixedPaise", c.commissionFixedPaise)
                    put("effectiveFrom", c.effectiveFrom)
                    put("commissionHistory", JSONArray().apply {
                        c.commissionHistory.forEach { h ->
                            put(JSONObject().apply {
                                put("effectiveFrom", h.effectiveFrom)
                                put("commissionType", h.commissionType)
                                put("rateBps", h.rateBps)
                                put("fixedPaise", h.fixedPaise)
                                put("note", h.note)
                            })
                        }
                    })
                    put("status", c.status)
                    put("createdAtMs", tsToMs(c.createdAt))
                    put("updatedAtMs", tsToMs(c.updatedAt))
                })
            }
        })
        put("cash_bank_accounts", JSONArray().apply {
            snap.cashBankAccounts.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id)
                    put("ownerId", a.ownerId)
                    put("accountCode", a.accountCode)
                    put("name", a.name)
                    put("accountType", a.accountType)
                    put("accountNumber", a.accountNumber)
                    put("ifsc", a.ifsc)
                    put("openingBalancePaise", a.openingBalancePaise)
                    put("currentBalancePaise", a.currentBalancePaise)
                    put("status", a.status)
                    put("createdAtMs", tsToMs(a.createdAt))
                    put("updatedAtMs", tsToMs(a.updatedAt))
                })
            }
        })
        put("arrivals", JSONArray().apply {
            snap.arrivals.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id)
                    put("ownerId", a.ownerId)
                    put("arrivalCode", a.arrivalCode)
                    put("farmerId", a.farmerId)
                    put("farmerCode", a.farmerCode)
                    put("farmerName", a.farmerName)
                    put("farmerVillage", a.farmerVillage)
                    put("commodityId", a.commodityId)
                    put("commodityName", a.commodityName)
                    put("variety", a.variety)
                    put("date", a.date)
                    put("unit", a.unit)
                    put("bagCount", a.bagCount)
                    put("grossWeightGrams", a.grossWeightGrams)
                    put("deductionGrams", a.deductionGrams)
                    put("netWeightGrams", a.netWeightGrams)
                    put("soldWeightGrams", a.soldWeightGrams)
                    put("reservedWeightGrams", a.reservedWeightGrams)
                    put("remainingWeightGrams", a.remainingWeightGrams)
                    put("qualityGrade", a.qualityGrade)
                    put("vehicleNumber", a.vehicleNumber)
                    put("weighmentNote", a.weighmentNote)
                    put("notes", a.notes)
                    put("status", a.status)
                    put("createdAtMs", tsToMs(a.createdAt))
                    put("updatedAtMs", tsToMs(a.updatedAt))
                })
            }
        })
        put("arrival_weights", JSONArray().apply {
            snap.arrivalWeights.forEach { w ->
                put(JSONObject().apply {
                    put("id", w.id)
                    put("ownerId", w.ownerId)
                    put("arrivalId", w.arrivalId)
                    put("date", w.date)
                    put("bagCount", w.bagCount)
                    put("grossWeightGrams", w.grossWeightGrams)
                    put("deductionGrams", w.deductionGrams)
                    put("netWeightGrams", w.netWeightGrams)
                    put("slipNumber", w.slipNumber)
                    put("notes", w.notes)
                    put("createdAtMs", tsToMs(w.createdAt))
                })
            }
        })
        put("sales", JSONArray().apply {
            snap.sales.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("ownerId", s.ownerId)
                    put("saleCode", s.saleCode)
                    put("arrivalId", s.arrivalId)
                    put("arrivalCode", s.arrivalCode)
                    put("farmerId", s.farmerId)
                    put("farmerCode", s.farmerCode)
                    put("farmerName", s.farmerName)
                    put("commodityId", s.commodityId)
                    put("commodityName", s.commodityName)
                    put("date", s.date)
                    put("unit", s.unit)
                    put("totalWeightGrams", s.totalWeightGrams)
                    put("grossSalePaise", s.grossSalePaise)
                    put("commissionType", s.commissionType)
                    put("commissionRateBps", s.commissionRateBps)
                    put("commissionFixedPaise", s.commissionFixedPaise)
                    put("commissionPaise", s.commissionPaise)
                    put("commissionOverridden", s.commissionOverridden)
                    put("overrideReason", s.overrideReason)
                    put("otherDeductionsPaise", s.otherDeductionsPaise)
                    put("otherDeductionsNote", s.otherDeductionsNote)
                    put("netFarmerPayablePaise", s.netFarmerPayablePaise)
                    put("allocationCount", s.allocationCount)
                    put("notes", s.notes)
                    put("status", s.status)
                    put("reversalReason", s.reversalReason)
                    put("stockRestoredOnReversal", s.stockRestoredOnReversal)
                    put("idempotencyKey", s.idempotencyKey)
                    put("createdBy", s.createdBy)
                    put("createdAtMs", tsToMs(s.createdAt))
                    put("updatedAtMs", tsToMs(s.updatedAt))
                })
            }
        })
        put("sale_allocations", JSONArray().apply {
            snap.saleAllocations.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id)
                    put("ownerId", a.ownerId)
                    put("saleId", a.saleId)
                    put("saleCode", a.saleCode)
                    put("arrivalId", a.arrivalId)
                    put("farmerId", a.farmerId)
                    put("farmerName", a.farmerName)
                    put("buyerId", a.buyerId)
                    put("buyerCode", a.buyerCode)
                    put("buyerBusinessName", a.buyerBusinessName)
                    put("commodityId", a.commodityId)
                    put("commodityName", a.commodityName)
                    put("date", a.date)
                    put("dueDate", a.dueDate)
                    put("unit", a.unit)
                    put("quantityGrams", a.quantityGrams)
                    put("ratePaisePerUnit", a.ratePaisePerUnit)
                    put("grossAmountPaise", a.grossAmountPaise)
                    put("collectedPaise", a.collectedPaise)
                    put("outstandingPaise", a.outstandingPaise)
                    put("status", a.status)
                    put("createdAtMs", tsToMs(a.createdAt))
                    put("updatedAtMs", tsToMs(a.updatedAt))
                })
            }
        })
        put("farmer_settlements", JSONArray().apply {
            snap.farmerSettlements.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("ownerId", s.ownerId)
                    put("settlementCode", s.settlementCode)
                    put("saleId", s.saleId)
                    put("saleCode", s.saleCode)
                    put("arrivalId", s.arrivalId)
                    put("farmerId", s.farmerId)
                    put("farmerCode", s.farmerCode)
                    put("farmerName", s.farmerName)
                    put("commodityName", s.commodityName)
                    put("date", s.date)
                    put("grossSalePaise", s.grossSalePaise)
                    put("commissionPaise", s.commissionPaise)
                    put("otherDeductionsPaise", s.otherDeductionsPaise)
                    put("netPayablePaise", s.netPayablePaise)
                    put("status", s.status)
                    put("createdAtMs", tsToMs(s.createdAt))
                    put("updatedAtMs", tsToMs(s.updatedAt))
                })
            }
        })
        put("farmer_payments", JSONArray().apply {
            snap.farmerPayments.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("ownerId", p.ownerId)
                    put("paymentCode", p.paymentCode)
                    put("farmerId", p.farmerId)
                    put("farmerCode", p.farmerCode)
                    put("farmerName", p.farmerName)
                    put("accountId", p.accountId)
                    put("accountName", p.accountName)
                    put("date", p.date)
                    put("amountPaise", p.amountPaise)
                    put("paymentMethod", p.paymentMethod)
                    put("referenceNumber", p.referenceNumber)
                    put("isAdvance", p.isAdvance)
                    put("notes", p.notes)
                    put("status", p.status)
                    put("reversalReason", p.reversalReason)
                    put("idempotencyKey", p.idempotencyKey)
                    put("createdBy", p.createdBy)
                    put("createdAtMs", tsToMs(p.createdAt))
                    put("updatedAtMs", tsToMs(p.updatedAt))
                })
            }
        })
        put("buyer_payments", JSONArray().apply {
            snap.buyerPayments.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("ownerId", p.ownerId)
                    put("paymentCode", p.paymentCode)
                    put("buyerId", p.buyerId)
                    put("buyerCode", p.buyerCode)
                    put("buyerBusinessName", p.buyerBusinessName)
                    put("accountId", p.accountId)
                    put("accountName", p.accountName)
                    put("date", p.date)
                    put("amountPaise", p.amountPaise)
                    put("allocatedPaise", p.allocatedPaise)
                    put("unallocatedPaise", p.unallocatedPaise)
                    put("paymentMethod", p.paymentMethod)
                    put("referenceNumber", p.referenceNumber)
                    put("allocations", JSONArray().apply {
                        p.allocations.forEach { al ->
                            put(JSONObject().apply {
                                put("allocationId", al.allocationId)
                                put("saleId", al.saleId)
                                put("saleCode", al.saleCode)
                                put("appliedPaise", al.appliedPaise)
                            })
                        }
                    })
                    put("notes", p.notes)
                    put("status", p.status)
                    put("reversalReason", p.reversalReason)
                    put("idempotencyKey", p.idempotencyKey)
                    put("createdBy", p.createdBy)
                    put("createdAtMs", tsToMs(p.createdAt))
                    put("updatedAtMs", tsToMs(p.updatedAt))
                })
            }
        })
        put("commission_records", JSONArray().apply {
            snap.commissionRecords.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id)
                    put("ownerId", r.ownerId)
                    put("saleId", r.saleId)
                    put("saleCode", r.saleCode)
                    put("arrivalId", r.arrivalId)
                    put("farmerId", r.farmerId)
                    put("farmerName", r.farmerName)
                    put("commodityId", r.commodityId)
                    put("commodityName", r.commodityName)
                    put("date", r.date)
                    put("grossSalePaise", r.grossSalePaise)
                    put("commissionType", r.commissionType)
                    put("commissionRateBps", r.commissionRateBps)
                    put("commissionFixedPaise", r.commissionFixedPaise)
                    put("commissionPaise", r.commissionPaise)
                    put("overridden", r.overridden)
                    put("overrideReason", r.overrideReason)
                    put("status", r.status)
                    put("createdAtMs", tsToMs(r.createdAt))
                    put("updatedAtMs", tsToMs(r.updatedAt))
                })
            }
        })
        put("expenses", JSONArray().apply {
            snap.expenses.forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id)
                    put("ownerId", e.ownerId)
                    put("expenseCode", e.expenseCode)
                    put("kind", e.kind)
                    put("category", e.category)
                    put("accountId", e.accountId)
                    put("accountName", e.accountName)
                    put("date", e.date)
                    put("amountPaise", e.amountPaise)
                    put("paymentMethod", e.paymentMethod)
                    put("referenceNumber", e.referenceNumber)
                    put("description", e.description)
                    put("notes", e.notes)
                    put("status", e.status)
                    put("reversalReason", e.reversalReason)
                    put("idempotencyKey", e.idempotencyKey)
                    put("createdBy", e.createdBy)
                    put("createdAtMs", tsToMs(e.createdAt))
                    put("updatedAtMs", tsToMs(e.updatedAt))
                })
            }
        })
        put("accounting_entries", JSONArray().apply {
            snap.accountingEntries.forEach { j ->
                put(JSONObject().apply {
                    put("id", j.id)
                    put("ownerId", j.ownerId)
                    put("entryCode", j.entryCode)
                    put("date", j.date)
                    put("refType", j.refType)
                    put("refId", j.refId)
                    put("description", j.description)
                    put("totalDebitPaise", j.totalDebitPaise)
                    put("totalCreditPaise", j.totalCreditPaise)
                    put("lines", JSONArray().apply {
                        j.lines.forEach { l ->
                            put(JSONObject().apply {
                                put("accountCode", l.accountCode)
                                put("accountRefId", l.accountRefId)
                                put("partyName", l.partyName)
                                put("debitPaise", l.debitPaise)
                                put("creditPaise", l.creditPaise)
                                put("memo", l.memo)
                            })
                        }
                    })
                    put("isReversal", j.isReversal)
                    put("reversesEntryId", j.reversesEntryId)
                    put("status", j.status)
                    put("createdBy", j.createdBy)
                    put("createdAtMs", tsToMs(j.createdAt))
                })
            }
        })
    }

    fun decodeSnapshot(apmcObj: JSONObject?): ApmcBackupSnapshot {
        if (apmcObj == null) return ApmcBackupSnapshot()

        fun JSONArray?.objects(): List<JSONObject> {
            if (this == null) return emptyList()
            return (0 until length()).mapNotNull { optJSONObject(it) }
        }

        val farmers = apmcObj.optJSONArray("farmers").objects().map { o ->
            Farmer(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                farmerCode = o.optString("farmerCode"),
                fullName = o.optString("fullName"),
                fatherName = o.optString("fatherName"),
                village = o.optString("village"),
                mobile = o.optString("mobile"),
                address = o.optString("address"),
                bankName = o.optString("bankName"),
                bankAccountNumber = o.optString("bankAccountNumber"),
                bankIfsc = o.optString("bankIfsc"),
                notes = o.optString("notes"),
                totalArrivedGrams = o.optLong("totalArrivedGrams", 0L),
                totalSoldGrams = o.optLong("totalSoldGrams", 0L),
                totalGrossSalePaise = o.optLong("totalGrossSalePaise", 0L),
                totalCommissionPaise = o.optLong("totalCommissionPaise", 0L),
                totalDeductionsPaise = o.optLong("totalDeductionsPaise", 0L),
                totalPayablePaise = o.optLong("totalPayablePaise", 0L),
                totalPaidPaise = o.optLong("totalPaidPaise", 0L),
                outstandingPayablePaise = o.optLong("outstandingPayablePaise", 0L),
                arrivalCount = o.optLong("arrivalCount", 0L),
                saleCount = o.optLong("saleCount", 0L),
                paymentCount = o.optLong("paymentCount", 0L),
                lastActivityDate = o.optString("lastActivityDate"),
                status = o.optString("status", "active"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val buyers = apmcObj.optJSONArray("buyers").objects().map { o ->
            Buyer(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                buyerCode = o.optString("buyerCode"),
                businessName = o.optString("businessName"),
                ownerName = o.optString("ownerName"),
                mobile = o.optString("mobile"),
                address = o.optString("address"),
                village = o.optString("village"),
                gstin = o.optString("gstin"),
                notes = o.optString("notes"),
                totalPurchasedGrams = o.optLong("totalPurchasedGrams", 0L),
                totalPurchasePaise = o.optLong("totalPurchasePaise", 0L),
                totalReceivedPaise = o.optLong("totalReceivedPaise", 0L),
                outstandingReceivablePaise = o.optLong("outstandingReceivablePaise", 0L),
                purchaseCount = o.optLong("purchaseCount", 0L),
                paymentCount = o.optLong("paymentCount", 0L),
                lastActivityDate = o.optString("lastActivityDate"),
                status = o.optString("status", "active"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val commodities = apmcObj.optJSONArray("commodities").objects().map { o ->
            val hist = o.optJSONArray("commissionHistory").objects().map { h ->
                CommissionRuleEntry(
                    effectiveFrom = h.optString("effectiveFrom"),
                    commissionType = h.optString("commissionType", "percent"),
                    rateBps = h.optLong("rateBps", 0L),
                    fixedPaise = h.optLong("fixedPaise", 0L),
                    note = h.optString("note")
                )
            }
            Commodity(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                code = o.optString("code"),
                name = o.optString("name"),
                defaultUnit = o.optString("defaultUnit", "kg"),
                commissionType = o.optString("commissionType", "percent"),
                commissionRateBps = o.optLong("commissionRateBps", 0L),
                commissionFixedPaise = o.optLong("commissionFixedPaise", 0L),
                effectiveFrom = o.optString("effectiveFrom"),
                commissionHistory = hist,
                status = o.optString("status", "active"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val accounts = apmcObj.optJSONArray("cash_bank_accounts").objects().map { o ->
            CashBankAccount(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                accountCode = o.optString("accountCode"),
                name = o.optString("name"),
                accountType = o.optString("accountType", "cash"),
                accountNumber = o.optString("accountNumber"),
                ifsc = o.optString("ifsc"),
                openingBalancePaise = o.optLong("openingBalancePaise", 0L),
                currentBalancePaise = o.optLong("currentBalancePaise", 0L),
                status = o.optString("status", "active"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val arrivals = apmcObj.optJSONArray("arrivals").objects().map { o ->
            Arrival(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                arrivalCode = o.optString("arrivalCode"),
                farmerId = o.optString("farmerId"),
                farmerCode = o.optString("farmerCode"),
                farmerName = o.optString("farmerName"),
                farmerVillage = o.optString("farmerVillage"),
                commodityId = o.optString("commodityId"),
                commodityName = o.optString("commodityName"),
                variety = o.optString("variety"),
                date = o.optString("date"),
                unit = o.optString("unit", "kg"),
                bagCount = o.optLong("bagCount", 0L),
                grossWeightGrams = o.optLong("grossWeightGrams", 0L),
                deductionGrams = o.optLong("deductionGrams", 0L),
                netWeightGrams = o.optLong("netWeightGrams", 0L),
                soldWeightGrams = o.optLong("soldWeightGrams", 0L),
                reservedWeightGrams = o.optLong("reservedWeightGrams", 0L),
                remainingWeightGrams = o.optLong("remainingWeightGrams", 0L),
                qualityGrade = o.optString("qualityGrade"),
                vehicleNumber = o.optString("vehicleNumber"),
                weighmentNote = o.optString("weighmentNote"),
                notes = o.optString("notes"),
                status = o.optString("status", "open"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val weights = apmcObj.optJSONArray("arrival_weights").objects().map { o ->
            ArrivalWeight(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                arrivalId = o.optString("arrivalId"),
                date = o.optString("date"),
                bagCount = o.optLong("bagCount", 0L),
                grossWeightGrams = o.optLong("grossWeightGrams", 0L),
                deductionGrams = o.optLong("deductionGrams", 0L),
                netWeightGrams = o.optLong("netWeightGrams", 0L),
                slipNumber = o.optString("slipNumber"),
                notes = o.optString("notes"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L))
            )
        }
        val sales = apmcObj.optJSONArray("sales").objects().map { o ->
            ApmcSale(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                saleCode = o.optString("saleCode"),
                arrivalId = o.optString("arrivalId"),
                arrivalCode = o.optString("arrivalCode"),
                farmerId = o.optString("farmerId"),
                farmerCode = o.optString("farmerCode"),
                farmerName = o.optString("farmerName"),
                commodityId = o.optString("commodityId"),
                commodityName = o.optString("commodityName"),
                date = o.optString("date"),
                unit = o.optString("unit", "kg"),
                totalWeightGrams = o.optLong("totalWeightGrams", 0L),
                grossSalePaise = o.optLong("grossSalePaise", 0L),
                commissionType = o.optString("commissionType", "percent"),
                commissionRateBps = o.optLong("commissionRateBps", 0L),
                commissionFixedPaise = o.optLong("commissionFixedPaise", 0L),
                commissionPaise = o.optLong("commissionPaise", 0L),
                commissionOverridden = o.optBoolean("commissionOverridden", false),
                overrideReason = o.optString("overrideReason"),
                otherDeductionsPaise = o.optLong("otherDeductionsPaise", 0L),
                otherDeductionsNote = o.optString("otherDeductionsNote"),
                netFarmerPayablePaise = o.optLong("netFarmerPayablePaise", 0L),
                allocationCount = o.optLong("allocationCount", 1L),
                notes = o.optString("notes"),
                status = o.optString("status", "active"),
                reversalReason = o.optString("reversalReason"),
                stockRestoredOnReversal = o.optBoolean("stockRestoredOnReversal", false),
                idempotencyKey = o.optString("idempotencyKey"),
                createdBy = o.optString("createdBy"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val allocations = apmcObj.optJSONArray("sale_allocations").objects().map { o ->
            SaleAllocation(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                saleId = o.optString("saleId"),
                saleCode = o.optString("saleCode"),
                arrivalId = o.optString("arrivalId"),
                farmerId = o.optString("farmerId"),
                farmerName = o.optString("farmerName"),
                buyerId = o.optString("buyerId"),
                buyerCode = o.optString("buyerCode"),
                buyerBusinessName = o.optString("buyerBusinessName"),
                commodityId = o.optString("commodityId"),
                commodityName = o.optString("commodityName"),
                date = o.optString("date"),
                dueDate = o.optString("dueDate"),
                unit = o.optString("unit", "kg"),
                quantityGrams = o.optLong("quantityGrams", 0L),
                ratePaisePerUnit = o.optLong("ratePaisePerUnit", 0L),
                grossAmountPaise = o.optLong("grossAmountPaise", 0L),
                collectedPaise = o.optLong("collectedPaise", 0L),
                outstandingPaise = o.optLong("outstandingPaise", 0L),
                status = o.optString("status", "open"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val settlements = apmcObj.optJSONArray("farmer_settlements").objects().map { o ->
            FarmerSettlement(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                settlementCode = o.optString("settlementCode"),
                saleId = o.optString("saleId"),
                saleCode = o.optString("saleCode"),
                arrivalId = o.optString("arrivalId"),
                farmerId = o.optString("farmerId"),
                farmerCode = o.optString("farmerCode"),
                farmerName = o.optString("farmerName"),
                commodityName = o.optString("commodityName"),
                date = o.optString("date"),
                grossSalePaise = o.optLong("grossSalePaise", 0L),
                commissionPaise = o.optLong("commissionPaise", 0L),
                otherDeductionsPaise = o.optLong("otherDeductionsPaise", 0L),
                netPayablePaise = o.optLong("netPayablePaise", 0L),
                status = o.optString("status", "active"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val farmerPayments = apmcObj.optJSONArray("farmer_payments").objects().map { o ->
            FarmerPayment(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                paymentCode = o.optString("paymentCode"),
                farmerId = o.optString("farmerId"),
                farmerCode = o.optString("farmerCode"),
                farmerName = o.optString("farmerName"),
                accountId = o.optString("accountId"),
                accountName = o.optString("accountName"),
                date = o.optString("date"),
                amountPaise = o.optLong("amountPaise", 0L),
                paymentMethod = o.optString("paymentMethod", "Cash"),
                referenceNumber = o.optString("referenceNumber"),
                isAdvance = o.optBoolean("isAdvance", false),
                notes = o.optString("notes"),
                status = o.optString("status", "active"),
                reversalReason = o.optString("reversalReason"),
                idempotencyKey = o.optString("idempotencyKey"),
                createdBy = o.optString("createdBy"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val buyerPayments = apmcObj.optJSONArray("buyer_payments").objects().map { o ->
            val allocs = o.optJSONArray("allocations").objects().map { al ->
                BuyerPaymentAllocationItem(
                    allocationId = al.optString("allocationId"),
                    saleId = al.optString("saleId"),
                    saleCode = al.optString("saleCode"),
                    appliedPaise = al.optLong("appliedPaise", 0L)
                )
            }
            BuyerPayment(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                paymentCode = o.optString("paymentCode"),
                buyerId = o.optString("buyerId"),
                buyerCode = o.optString("buyerCode"),
                buyerBusinessName = o.optString("buyerBusinessName"),
                accountId = o.optString("accountId"),
                accountName = o.optString("accountName"),
                date = o.optString("date"),
                amountPaise = o.optLong("amountPaise", 0L),
                allocatedPaise = o.optLong("allocatedPaise", 0L),
                unallocatedPaise = o.optLong("unallocatedPaise", 0L),
                paymentMethod = o.optString("paymentMethod", "Cash"),
                referenceNumber = o.optString("referenceNumber"),
                allocations = allocs,
                notes = o.optString("notes"),
                status = o.optString("status", "active"),
                reversalReason = o.optString("reversalReason"),
                idempotencyKey = o.optString("idempotencyKey"),
                createdBy = o.optString("createdBy"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val commissions = apmcObj.optJSONArray("commission_records").objects().map { o ->
            CommissionRecord(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                saleId = o.optString("saleId"),
                saleCode = o.optString("saleCode"),
                arrivalId = o.optString("arrivalId"),
                farmerId = o.optString("farmerId"),
                farmerName = o.optString("farmerName"),
                commodityId = o.optString("commodityId"),
                commodityName = o.optString("commodityName"),
                date = o.optString("date"),
                grossSalePaise = o.optLong("grossSalePaise", 0L),
                commissionType = o.optString("commissionType", "percent"),
                commissionRateBps = o.optLong("commissionRateBps", 0L),
                commissionFixedPaise = o.optLong("commissionFixedPaise", 0L),
                commissionPaise = o.optLong("commissionPaise", 0L),
                overridden = o.optBoolean("overridden", false),
                overrideReason = o.optString("overrideReason"),
                status = o.optString("status", "active"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val expenses = apmcObj.optJSONArray("expenses").objects().map { o ->
            ExpenseRecord(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                expenseCode = o.optString("expenseCode"),
                kind = o.optString("kind", "expense"),
                category = o.optString("category"),
                accountId = o.optString("accountId"),
                accountName = o.optString("accountName"),
                date = o.optString("date"),
                amountPaise = o.optLong("amountPaise", 0L),
                paymentMethod = o.optString("paymentMethod", "Cash"),
                referenceNumber = o.optString("referenceNumber"),
                description = o.optString("description"),
                notes = o.optString("notes"),
                status = o.optString("status", "active"),
                reversalReason = o.optString("reversalReason"),
                idempotencyKey = o.optString("idempotencyKey"),
                createdBy = o.optString("createdBy"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L)),
                updatedAt = msToTs(o.optLong("updatedAtMs", 0L))
            )
        }
        val entries = apmcObj.optJSONArray("accounting_entries").objects().map { o ->
            val lines = o.optJSONArray("lines").objects().map { l ->
                JournalLine(
                    accountCode = l.optString("accountCode"),
                    accountRefId = l.optString("accountRefId"),
                    partyName = l.optString("partyName"),
                    debitPaise = l.optLong("debitPaise", 0L),
                    creditPaise = l.optLong("creditPaise", 0L),
                    memo = l.optString("memo")
                )
            }
            AccountingEntry(
                id = o.optString("id"),
                ownerId = o.optString("ownerId"),
                entryCode = o.optString("entryCode"),
                date = o.optString("date"),
                refType = o.optString("refType", "sale"),
                refId = o.optString("refId"),
                description = o.optString("description"),
                totalDebitPaise = o.optLong("totalDebitPaise", 0L),
                totalCreditPaise = o.optLong("totalCreditPaise", 0L),
                lines = lines,
                isReversal = o.optBoolean("isReversal", false),
                reversesEntryId = o.optString("reversesEntryId"),
                status = o.optString("status", "posted"),
                createdBy = o.optString("createdBy"),
                createdAt = msToTs(o.optLong("createdAtMs", 0L))
            )
        }

        return ApmcBackupSnapshot(
            farmers = farmers,
            buyers = buyers,
            commodities = commodities,
            cashBankAccounts = accounts,
            arrivals = arrivals,
            arrivalWeights = weights,
            sales = sales,
            saleAllocations = allocations,
            farmerSettlements = settlements,
            farmerPayments = farmerPayments,
            buyerPayments = buyerPayments,
            commissionRecords = commissions,
            expenses = expenses,
            accountingEntries = entries
        )
    }

    /**
     * Builds a pre-restore diff & integrity preview without touching any live Firestore data.
     */
    fun computeRestorePreview(
        decoded: ExportService.BackupDecodeResult.Success,
        existingWorkerIds: Set<String>,
        existingTxIds: Set<String>,
        existingApmcIds: Map<String, Set<String>>
    ): BackupRestorePreview {
        val payload = decoded.payload
        val warnings = decoded.warnings.toMutableList()
        val errors = mutableListOf<String>()

        var newW = 0
        var skipW = 0
        val wArr = payload.optJSONArray("workers")
        if (wArr != null) {
            for (i in 0 until wArr.length()) {
                val id = wArr.optJSONObject(i)?.optString("id").orEmpty()
                if (id.isBlank()) continue
                if (id in existingWorkerIds) skipW++ else newW++
            }
        }
        var newT = 0
        var skipT = 0
        val tArr = payload.optJSONArray("transactions")
        if (tArr != null) {
            for (i in 0 until tArr.length()) {
                val obj = tArr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val amt = obj.optLong("amountPaise", 0L)
                if (id.isBlank()) continue
                if (amt <= 0L) {
                    errors.add("Transaction $id has invalid non-positive amountPaise ($amt).")
                    continue
                }
                if (id in existingTxIds) skipT++ else newT++
            }
        }

        val newApmc = linkedMapOf<String, Int>()
        val skipApmc = linkedMapOf<String, Int>()
        val apmcObj = payload.optJSONObject("apmc")
        if (apmcObj == null) {
            if (decoded.schemaVersion < 3) {
                warnings.add("Legacy v${decoded.schemaVersion} backup: contains Worker Ledger only (no APMC data).")
            }
        } else {
            val snap = decodeSnapshot(apmcObj)
            // Validate double-entry journal balance invariants before allowing restore
            snap.accountingEntries.forEach { entry ->
                val sumDr = entry.lines.sumOf { it.debitPaise }
                val sumCr = entry.lines.sumOf { it.creditPaise }
                if (sumDr != sumCr || entry.totalDebitPaise != entry.totalCreditPaise || sumDr != entry.totalDebitPaise) {
                    errors.add("APMC journal ${entry.entryCode.ifBlank { entry.id }} is unbalanced (Dr=$sumDr, Cr=$sumCr).")
                }
            }
            // Validate integer non-negative weights and positive payment amounts
            snap.arrivals.forEach { a ->
                if (a.grossWeightGrams < 0L || a.netWeightGrams < 0L) {
                    errors.add("APMC arrival ${a.arrivalCode.ifBlank { a.id }} has negative weight.")
                }
            }
            snap.farmerPayments.forEach { p ->
                if (p.amountPaise <= 0L) errors.add("Farmer payment ${p.paymentCode.ifBlank { p.id }} has invalid amount.")
            }
            snap.buyerPayments.forEach { p ->
                if (p.amountPaise <= 0L) errors.add("Buyer payment ${p.paymentCode.ifBlank { p.id }} has invalid amount.")
            }
            // Validate no duplicate IDs across collections against existing data
            ALL_COLLECTIONS.forEach { colName ->
                val existing = existingApmcIds[colName] ?: emptySet()
                val arr = apmcObj.optJSONArray(colName)
                var n = 0
                var s = 0
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isBlank()) continue
                        if (id in existing) s++ else n++
                    }
                }
                if (n > 0) newApmc[colName] = n
                if (s > 0) skipApmc[colName] = s
            }
        }

        return BackupRestorePreview(
            schemaVersion = decoded.schemaVersion,
            ownerId = decoded.ownerId,
            exportedAt = payload.optString("exportedAt"),
            newWorkers = newW,
            skippedWorkers = skipW,
            newTransactions = newT,
            skippedTransactions = skipT,
            newApmcByCollection = newApmc,
            skippedApmcByCollection = skipApmc,
            warnings = warnings,
            validationErrors = errors
        )
    }

    /**
     * Converts a decoded APMC JSONObject back into ownerId-scoped Firestore write maps.
     * Existing document IDs are always preserved; timestamps use epoch millis restored as Timestamp
     * (or serverTimestamp if missing).
     */
    fun toFirestoreDocMap(
        rawObj: JSONObject,
        ownerId: String,
        serverTimestampSentinel: Any
    ): Pair<String, Map<String, Any>>? {
        val id = rawObj.optString("id").trim()
        if (id.isBlank()) return null
        val map = linkedMapOf<String, Any>()
        rawObj.keys().forEach { key ->
            when (key) {
                "createdAtMs" -> {
                    val ms = rawObj.optLong(key, 0L)
                    map["createdAt"] = if (ms > 0L) Timestamp(Date(ms)) else serverTimestampSentinel
                }
                "updatedAtMs" -> {
                    val ms = rawObj.optLong(key, 0L)
                    map["updatedAt"] = if (ms > 0L) Timestamp(Date(ms)) else serverTimestampSentinel
                }
                else -> {
                    val v = rawObj.opt(key)
                    if (v != null && v != JSONObject.NULL) {
                        map[key] = convertJsonValue(v)
                    }
                }
            }
        }
        map["id"] = id
        map["ownerId"] = ownerId
        if (!map.containsKey("createdAt")) map["createdAt"] = serverTimestampSentinel
        if (!map.containsKey("updatedAt")) map["updatedAt"] = serverTimestampSentinel
        return id to map
    }

    private fun convertJsonValue(v: Any): Any = when (v) {
        is JSONArray -> (0 until v.length()).mapNotNull { idx ->
            val elem = v.opt(idx)
            if (elem == null || elem == JSONObject.NULL) null else convertJsonValue(elem)
        }
        is JSONObject -> {
            val m = linkedMapOf<String, Any>()
            v.keys().forEach { k ->
                val child = v.opt(k)
                if (child != null && child != JSONObject.NULL) m[k] = convertJsonValue(child)
            }
            m
        }
        is Int -> v.toLong()
        else -> v
    }
}
