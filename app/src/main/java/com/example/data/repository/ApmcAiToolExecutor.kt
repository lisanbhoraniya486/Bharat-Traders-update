package com.example.data.repository

import com.example.data.model.AccountingEntry
import com.example.data.model.ApmcPaymentMethod
import com.example.data.model.ApmcSale
import com.example.data.model.Arrival
import com.example.data.model.ArrivalDraft
import com.example.data.model.Buyer
import com.example.data.model.BuyerDraft
import com.example.data.model.BuyerPayment
import com.example.data.model.CashBankAccount
import com.example.data.model.CashBankAccountDraft
import com.example.data.model.CashBankAccountType
import com.example.data.model.CommissionType
import com.example.data.model.Commodity
import com.example.data.model.CommodityDraft
import com.example.data.model.ExpenseKind
import com.example.data.model.ExpenseRecord
import com.example.data.model.Farmer
import com.example.data.model.FarmerDraft
import com.example.data.model.FarmerPayment
import com.example.data.model.OperatorModule
import com.example.data.model.OperatorRecordChoice
import com.example.data.model.PendingOpStatus
import com.example.data.model.PendingWorkflow
import com.example.data.model.PendingWorkflowDependency
import com.example.data.model.SaleAllocation
import com.example.data.model.SaleAllocationDraft
import com.example.data.model.SaleDraft
import com.example.data.model.UniversalPendingOp
import com.example.data.model.WeightUnit
import com.example.data.model.WorkflowDependencyKind
import com.example.data.util.ApmcMath
import com.example.data.util.GujaratiAccountingParser
import com.example.data.util.MoneyUtil
import com.example.viewmodel.ApmcViewModel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.util.UUID

data class ApmcLiveSnapshot(
    val farmers: List<Farmer> = emptyList(),
    val buyers: List<Buyer> = emptyList(),
    val commodities: List<Commodity> = emptyList(),
    val cashBankAccounts: List<CashBankAccount> = emptyList(),
    val arrivals: List<Arrival> = emptyList(),
    val sales: List<ApmcSale> = emptyList(),
    val allocations: List<SaleAllocation> = emptyList(),
    val farmerPayments: List<FarmerPayment> = emptyList(),
    val buyerPayments: List<BuyerPayment> = emptyList(),
    val expenses: List<ExpenseRecord> = emptyList(),
    val entries: List<AccountingEntry> = emptyList()
)

data class ApmcOpExecutionResult(
    val ok: Boolean,
    val summary: String,
    val createdRecordId: String? = null,
    val createdRecordLabel: String? = null,
    val expired: Boolean = false,
    val stale: Boolean = false
)

/**
 * Executes APMC Gemini read tools directly, stages UniversalPendingOp cards for all writes,
 * detects missing dependencies to start the Universal Missing-Record Workflow, and safely
 * executes confirmed cards with expiry, single-use, idempotency, and live version hash checks.
 */
object ApmcAiToolExecutor {

    private const val OP_TTL_MS = 10 * 60 * 1000L // 10 minutes

    class MutableContext(
        val userMessage: String,
        val snapshot: ApmcLiveSnapshot
    ) {
        val universalOps = mutableListOf<UniversalPendingOp>()
        val recordChoices = mutableListOf<OperatorRecordChoice>()
        var missingWorkflowProposal: PendingWorkflow? = null
    }

    private fun fnvHash(parts: List<String>): String {
        val raw = parts.joinToString("|")
        var h = 2166136261L
        for (c in raw) {
            h = h xor c.code.toLong()
            h = (h * 16777619L) and 0xffffffffL
        }
        return "vh_${h.toString(16)}"
    }

    private fun matchFarmer(list: List<Farmer>, query: String): Farmer? {
        val q = query.trim().lowercase()
        val skel = GujaratiAccountingParser.consonantSkeleton(q)
        return list.firstOrNull { it.id == query || it.farmerCode.equals(query, true) || it.fullName.equals(q, true) }
            ?: list.firstOrNull { it.fullName.lowercase().contains(q) }
            ?: if (skel.length >= 3) list.firstOrNull { GujaratiAccountingParser.consonantSkeleton(it.fullName) == skel } else null
    }

    private fun matchBuyer(list: List<Buyer>, query: String): Buyer? {
        val q = query.trim().lowercase()
        return list.firstOrNull { it.id == query || it.buyerCode.equals(query, true) || it.businessName.equals(q, true) }
            ?: list.firstOrNull { it.businessName.lowercase().contains(q) || it.ownerName.lowercase().contains(q) }
    }

    private fun matchCommodity(list: List<Commodity>, query: String): Commodity? {
        val q = query.trim().lowercase()
        return list.firstOrNull { it.id == query || it.code.equals(query, true) || it.name.equals(q, true) }
            ?: list.firstOrNull { it.name.lowercase().contains(q) }
    }

    private fun matchAccount(list: List<CashBankAccount>, query: String): CashBankAccount? {
        val q = query.trim().lowercase()
        return list.firstOrNull { it.id == query || it.accountCode.equals(query, true) || it.name.equals(q, true) }
            ?: list.firstOrNull { it.name.lowercase().contains(q) || it.accountType.equals(q, true) }
    }

    private fun matchArrival(list: List<Arrival>, query: String): Arrival? {
        val q = query.trim().lowercase()
        return list.firstOrNull { it.id == query || it.arrivalCode.equals(query, true) }
            ?: list.firstOrNull { it.status != "closed" && it.remainingWeightGrams > 0L && it.commodityName.lowercase().contains(q) }
    }

    private fun stripWrappingQuotes(raw: String): String {
        var cur = raw.trim()
        while (
            cur.length >= 2 &&
            ((cur.startsWith("\"") && cur.endsWith("\"")) || (cur.startsWith("'") && cur.endsWith("'")))
        ) {
            cur = cur.substring(1, cur.length - 1).trim()
        }
        return cur
    }

    private fun unwrapScalar(v: Any?): String = when (v) {
        null, is JsonNull -> ""
        JSONObject.NULL -> ""
        is JsonPrimitive -> {
            if (!v.isString && v.content == "null") ""
            else stripWrappingQuotes(v.contentOrNull ?: v.content)
        }
        is JsonArray, is JsonObject -> v.toString()
        is Boolean, is Number -> v.toString()
        else -> {
            val raw = v.toString().trim()
            if (raw == "null") "" else stripWrappingQuotes(raw)
        }
    }

    private val TRAILING_UNIT_REGEX = Regex("\\s*(?:kgs?|kilograms?|quintals?|qtls?|mt|tonnes?|tons?|bags?|pcs?)\\s*$", RegexOption.IGNORE_CASE)

    private fun formatNumericArg(raw: String, allowDecimal: Boolean = true): String {
        val cleaned = stripWrappingQuotes(raw)
            .replace(",", "")
            .replace("₹", "")
            .replace(TRAILING_UNIT_REGEX, "")
            .trim()
        if (cleaned.isEmpty()) return ""
        val parsed = cleaned.toDoubleOrNull() ?: return ""
        if (!parsed.isFinite()) return ""
        return try {
            val bd = BigDecimal(cleaned)
            val normalized = if (bd.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else bd.stripTrailingZeros()
            if (!allowDecimal) normalized.toLong().toString() else normalized.toPlainString()
        } catch (_: Exception) {
            ""
        }
    }

    private fun toJsonNumber(cleanNumeric: String): Any {
        if (cleanNumeric.isBlank()) return 0L
        return if ('.' !in cleanNumeric) {
            cleanNumeric.toLongOrNull() ?: cleanNumeric.toDoubleOrNull() ?: cleanNumeric
        } else {
            val d = cleanNumeric.toDoubleOrNull() ?: return cleanNumeric
            if (d % 1.0 == 0.0 && d >= Long.MIN_VALUE && d <= Long.MAX_VALUE) d.toLong() else d
        }
    }

    private fun extractBoolean(v: Any?): Boolean = when (v) {
        is Boolean -> v
        is JsonPrimitive -> v.booleanOrNull ?: stripWrappingQuotes(v.content).equals("true", true)
        else -> stripWrappingQuotes(v?.toString().orEmpty()).equals("true", true)
    }

    private fun toJsonSafeValue(v: Any?): Any = when (v) {
        null, is JsonNull -> JSONObject.NULL
        is JsonPrimitive -> when {
            v.isString -> stripWrappingQuotes(v.content)
            v.booleanOrNull != null -> v.booleanOrNull!!
            v.longOrNull != null -> v.longOrNull!!
            v.doubleOrNull != null -> v.doubleOrNull!!
            else -> stripWrappingQuotes(v.content)
        }
        is JsonObject -> JSONObject().apply {
            v.forEach { (k, mv) -> put(k, toJsonSafeValue(mv)) }
        }
        is JsonArray -> JSONArray().apply {
            v.forEach { put(toJsonSafeValue(it)) }
        }
        is JSONObject, is JSONArray, is Number, is Boolean -> v
        is String -> stripWrappingQuotes(v)
        is Map<*, *> -> JSONObject().apply {
            v.forEach { (k, mv) -> if (k != null) put(k.toString(), toJsonSafeValue(mv)) }
        }
        is Iterable<*> -> JSONArray().apply {
            v.forEach { put(toJsonSafeValue(it)) }
        }
        else -> stripWrappingQuotes(v.toString())
    }

    private fun stageMissing(
        ctx: MutableContext,
        toolName: String,
        args: Map<String, Any?>,
        deps: List<PendingWorkflowDependency>
    ): JSONObject {
        val origArgs = JSONObject().apply {
            args.forEach { (k, v) -> put(k, toJsonSafeValue(v)) }
        }
        val wf = PendingWorkflow(
            workflowId = "wf_${UUID.randomUUID().toString().take(10)}",
            originalMessage = ctx.userMessage,
            originalToolName = toolName,
            originalArgsJson = origArgs.toString(),
            missingDependencies = deps,
            activeDependencyIndex = 0,
            status = "awaiting_permission"
        )
        ctx.missingWorkflowProposal = wf
        return JSONObject()
            .put("status", "MISSING_DEPENDENCY")
            .put("saved", false)
            .put("missing", JSONArray(deps.map { "${it.kind.value}: ${it.requestedName} (${it.whyNeeded})" }))
            .put("instruction", "Tell the owner which records are missing, ask if they want to create them first, and keep the original task saved to resume automatically.")
    }

    private fun stageOp(
        module: OperatorModule,
        opType: String,
        title: String,
        summary: String,
        proposed: Map<String, String>,
        financialImpact: String,
        payload: JSONObject,
        versionHash: String = "",
        warnings: List<String> = emptyList(),
        affected: List<String> = emptyList(),
        workflowId: String? = null,
        workflowStepLabel: String? = null
    ): UniversalPendingOp = UniversalPendingOp(
        operationId = "op_${UUID.randomUUID().toString().take(12)}",
        idempotencyKey = "idem_${UUID.randomUUID().toString().replace("-", "").take(16)}",
        module = module,
        opType = opType,
        title = title,
        summary = summary,
        affectedRecords = affected,
        proposedValues = proposed,
        financialImpact = financialImpact,
        warnings = warnings,
        expectedVersionHash = versionHash,
        expiresAtMs = System.currentTimeMillis() + OP_TTL_MS,
        payloadJson = payload.toString(),
        status = PendingOpStatus.PENDING,
        workflowId = workflowId,
        workflowStepLabel = workflowStepLabel
    )

    fun executeTool(name: String, args: Map<String, Any?>, ctx: MutableContext): JSONObject {
        val snap = ctx.snapshot
        fun s(k: String) = unwrapScalar(args[k])
        fun n(k: String, defaultValue: String = "", allowDecimal: Boolean = true): String {
            val raw = s(k)
            if (raw.isBlank()) return defaultValue
            return formatNumericArg(raw, allowDecimal)
        }

        return when (name) {
            "get_apmc_summary" -> {
                val comm = snap.sales.filter { !it.isReversed }.sumOf { it.commissionPaise }
                val stockG = snap.arrivals.filter { it.status != "closed" }.sumOf { it.remainingWeightGrams }
                val overdue = snap.allocations.count { ApmcMath.isOverdueAllocation(it) }
                JSONObject()
                    .put("farmerCount", snap.farmers.size)
                    .put("buyerCount", snap.buyers.size)
                    .put("commodityCount", snap.commodities.size)
                    .put("totalFarmerPayable", MoneyUtil.formatINR(snap.farmers.sumOf { it.outstandingPayablePaise }))
                    .put("totalBuyerReceivable", MoneyUtil.formatINR(snap.buyers.sumOf { it.outstandingReceivablePaise }))
                    .put("commissionIncome", MoneyUtil.formatINR(comm))
                    .put("unsoldStock", ApmcMath.formatWeight(stockG, WeightUnit.KG))
                    .put("overdueInvoices", overdue)
            }
            "search_farmer" -> {
                val q = s("query").lowercase()
                val matches = if (q.isEmpty()) snap.farmers else snap.farmers.filter {
                    it.fullName.lowercase().contains(q) || it.village.lowercase().contains(q) || it.mobile.contains(q) || it.farmerCode.lowercase().contains(q)
                }
                val arr = JSONArray()
                matches.take(20).forEach {
                    arr.put(JSONObject().put("id", it.id).put("code", it.farmerCode).put("name", it.fullName).put("village", it.village).put("payable", MoneyUtil.formatINR(it.outstandingPayablePaise)).put("status", it.status))
                }
                JSONObject().put("count", matches.size).put("farmers", arr)
            }
            "search_buyer" -> {
                val q = s("query").lowercase()
                val matches = if (q.isEmpty()) snap.buyers else snap.buyers.filter {
                    it.businessName.lowercase().contains(q) || it.ownerName.lowercase().contains(q) || it.village.lowercase().contains(q) || it.buyerCode.lowercase().contains(q)
                }
                val arr = JSONArray()
                matches.take(20).forEach {
                    arr.put(JSONObject().put("id", it.id).put("code", it.buyerCode).put("businessName", it.businessName).put("village", it.village).put("receivable", MoneyUtil.formatINR(it.outstandingReceivablePaise)).put("status", it.status))
                }
                JSONObject().put("count", matches.size).put("buyers", arr)
            }
            "search_commodity" -> {
                val q = s("query").lowercase()
                val matches = if (q.isEmpty()) snap.commodities else snap.commodities.filter { it.name.lowercase().contains(q) || it.code.lowercase().contains(q) }
                val arr = JSONArray()
                matches.forEach {
                    arr.put(JSONObject().put("id", it.id).put("name", it.name).put("unit", it.defaultUnit).put("commissionType", it.commissionType).put("rateBps", it.commissionRateBps))
                }
                JSONObject().put("commodities", arr)
            }
            "list_cash_bank_accounts" -> {
                val arr = JSONArray()
                snap.cashBankAccounts.forEach {
                    arr.put(JSONObject().put("id", it.id).put("name", it.name).put("type", it.accountType).put("balance", MoneyUtil.formatINR(it.currentBalancePaise)))
                }
                JSONObject().put("accounts", arr)
            }
            "get_unsold_stock" -> {
                val q = s("commodityQuery").lowercase()
                val lots = snap.arrivals.filter { it.status != "closed" && it.remainingWeightGrams > 0L && (q.isEmpty() || it.commodityName.lowercase().contains(q)) }
                val arr = JSONArray()
                lots.take(25).forEach {
                    arr.put(JSONObject().put("code", it.arrivalCode).put("farmer", it.farmerName).put("commodity", it.commodityName).put("remaining", ApmcMath.formatWeight(it.remainingWeightGrams, it.unitEnum)))
                }
                JSONObject().put("count", lots.size).put("lots", arr)
            }
            "get_overdue_invoices" -> {
                val ov = snap.allocations.filter { ApmcMath.isOverdueAllocation(it) }
                val arr = JSONArray()
                ov.take(25).forEach {
                    arr.put(JSONObject().put("saleCode", it.saleCode).put("buyer", it.buyerBusinessName).put("dueDate", it.dueDate).put("outstanding", MoneyUtil.formatINR(it.outstandingPaise)))
                }
                JSONObject().put("count", ov.size).put("overdue", arr)
            }
            "get_apmc_pnl" -> {
                val pnl = ApmcMath.computeProfitAndLoss(snap.entries, s("startDate").ifBlank { null }, s("endDate").ifBlank { null })
                JSONObject()
                    .put("commissionIncome", MoneyUtil.formatINR(pnl.commissionIncomePaise))
                    .put("otherIncome", MoneyUtil.formatINR(pnl.otherIncomePaise))
                    .put("expenses", MoneyUtil.formatINR(pnl.expensesPaise))
                    .put("netProfit", MoneyUtil.formatINR(pnl.netProfitPaise))
            }
            "run_apmc_reconciliation" -> {
                val rep = ApmcMath.runApmcReconciliation(snap.farmers, snap.buyers, snap.arrivals, snap.sales, snap.allocations, snap.farmerPayments, snap.buyerPayments, snap.expenses, snap.cashBankAccounts, snap.entries)
                JSONObject()
                    .put("balancedJournals", rep.balancedJournals)
                    .put("journalCount", rep.journalCount)
                    .put("issueCount", rep.issues.size)
                    .put("issues", JSONArray(rep.issues.take(5).map { "${it.entity} ${it.refId}: ${it.message}" }))
            }
            "create_farmer" -> {
                val fname = s("fullName")
                val village = s("village")
                if (fname.isEmpty() || village.isEmpty()) return JSONObject().put("error", "fullName and village are required.")
                val dup = snap.farmers.firstOrNull { it.fullName.equals(fname, true) && it.village.equals(village, true) }
                val warns = if (dup != null) listOf("Possible duplicate: ${dup.fullName} (${dup.farmerCode}) already exists in $village.") else emptyList()
                val op = stageOp(
                    module = OperatorModule.FARMERS,
                    opType = "create_farmer",
                    title = "Create Farmer: $fname",
                    summary = "Add new farmer $fname from $village (separate from Workers).",
                    proposed = mapOf("Name" to fname, "Village" to village, "Mobile" to s("mobile").ifBlank { "—" }),
                    financialImpact = "Initial payable balance: ₹0.00",
                    payload = JSONObject().put("fullName", fname).put("village", village).put("mobile", s("mobile")).put("fatherName", s("fatherName")).put("notes", s("notes")),
                    warnings = warns
                )
                ctx.universalOps.add(op)
                JSONObject().put("status", "STAGED_FOR_CONFIRMATION").put("saved", false).put("operationId", op.operationId)
            }
            "create_buyer" -> {
                val bname = s("businessName")
                val village = s("village")
                if (bname.isEmpty() || village.isEmpty()) return JSONObject().put("error", "businessName and village are required.")
                val dup = snap.buyers.firstOrNull { it.businessName.equals(bname, true) }
                val warns = if (dup != null) listOf("Possible duplicate: ${dup.businessName} (${dup.buyerCode}) already exists.") else emptyList()
                val op = stageOp(
                    module = OperatorModule.BUYERS,
                    opType = "create_buyer",
                    title = "Create Buyer: $bname",
                    summary = "Add new buyer $bname ($village).",
                    proposed = mapOf("Business" to bname, "Village" to village, "Mobile" to s("mobile").ifBlank { "—" }),
                    financialImpact = "Initial receivable balance: ₹0.00",
                    payload = JSONObject().put("businessName", bname).put("ownerName", s("ownerName").ifBlank { bname }).put("village", village).put("mobile", s("mobile")).put("gstin", s("gstin")),
                    warnings = warns
                )
                ctx.universalOps.add(op)
                JSONObject().put("status", "STAGED_FOR_CONFIRMATION").put("saved", false).put("operationId", op.operationId)
            }
            "create_commodity" -> {
                val cname = s("name")
                val unit = s("defaultUnit").ifBlank { "kg" }
                val cType = s("commissionType").ifBlank { "percent" }
                val pct = n("commissionPercent", defaultValue = "2").ifBlank { "2" }
                val fixed = n("commissionFixedRupees", defaultValue = "0").ifBlank { "0" }
                if (cname.isEmpty()) return JSONObject().put("error", "Commodity name is required.")
                val op = stageOp(
                    module = OperatorModule.COMMODITIES,
                    opType = "create_commodity",
                    title = "Create Commodity: $cname",
                    summary = "Add $cname (unit: $unit, commission: $cType).",
                    proposed = mapOf("Name" to cname, "Unit" to unit, "Commission" to if (cType == "percent") "$pct%" else "₹$fixed ($cType)"),
                    financialImpact = "Applies to future APMC sales.",
                    payload = JSONObject().put("name", cname).put("defaultUnit", unit).put("commissionType", cType).put("commissionPercent", pct).put("commissionFixed", fixed)
                )
                ctx.universalOps.add(op)
                JSONObject().put("status", "STAGED_FOR_CONFIRMATION").put("saved", false).put("operationId", op.operationId)
            }
            "create_cash_bank_account" -> {
                val aname = s("name")
                val atype = s("accountType").ifBlank { "cash" }
                val open = n("openingBalanceRupees", defaultValue = "0").ifBlank { "0" }
                if (aname.isEmpty()) return JSONObject().put("error", "Account name is required.")
                val displayOpen = com.example.ui.components.ConfirmCardFormatter.formatGroupedNumber(open)
                val op = stageOp(
                    module = OperatorModule.CASH_BANK,
                    opType = "create_cash_bank_account",
                    title = "Create Account: $aname",
                    summary = "Add $atype account $aname with opening ₹$displayOpen.",
                    proposed = mapOf("Name" to aname, "Type" to atype.uppercase(), "Opening" to "₹$displayOpen"),
                    financialImpact = "Opening cash/bank equity: ₹$displayOpen",
                    payload = JSONObject().put("name", aname).put("accountType", atype).put("openingBalance", open)
                )
                ctx.universalOps.add(op)
                JSONObject().put("status", "STAGED_FOR_CONFIRMATION").put("saved", false).put("operationId", op.operationId)
            }
            "record_arrival" -> {
                val farmerQ = s("farmerNameOrId")
                val commQ = s("commodityNameOrId")
                val farmer = matchFarmer(snap.farmers, farmerQ)
                val comm = matchCommodity(snap.commodities, commQ)
                val missing = mutableListOf<PendingWorkflowDependency>()
                if (farmer == null) {
                    missing.add(PendingWorkflowDependency(WorkflowDependencyKind.FARMER, farmerQ, "Required to record arrival", WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.FARMER), collectedData = mapOf("full_name" to farmerQ), missingFields = listOf("village"), argSlot = "farmerNameOrId"))
                }
                if (comm == null) {
                    missing.add(PendingWorkflowDependency(WorkflowDependencyKind.COMMODITY, commQ, "Required to record arrival & commission rules", WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.COMMODITY), collectedData = mapOf("name" to commQ), missingFields = listOf("default_unit", "commission_type", "commission_rate"), argSlot = "commodityNameOrId"))
                }
                if (missing.isNotEmpty()) return stageMissing(ctx, name, args, missing)

                val unit = WeightUnit.fromValue(s("unit").ifBlank { comm!!.defaultUnit })
                val gross = n("grossWeight")
                val ded = n("deductionWeight", defaultValue = "0")
                val grossG = ApmcMath.parseWeightToGrams(gross, unit)
                    ?: return JSONObject().put("error", "Enter a valid gross weight in ${unit.shortLabel}.")
                if (grossG <= 0L) {
                    return JSONObject().put("error", "Gross weight must be greater than zero.")
                }
                val dedG = ApmcMath.parseWeightToGrams(ded, unit)
                    ?: return JSONObject().put("error", "Enter a valid deduction weight in ${unit.shortLabel}.")
                if (dedG < 0L || dedG >= grossG) {
                    return JSONObject().put("error", "Deduction weight must be less than gross weight.")
                }
                val bags = n("bagCount", defaultValue = "0", allowDecimal = false).ifBlank { "0" }
                val displayGross = "${com.example.ui.components.ConfirmCardFormatter.formatGroupedNumber(gross)} ${unit.shortLabel}"
                val displayDed = "${com.example.ui.components.ConfirmCardFormatter.formatGroupedNumber(ded)} ${unit.shortLabel}"
                val op = stageOp(
                    module = OperatorModule.ARRIVALS,
                    opType = "record_arrival",
                    title = "Record Arrival: ${comm!!.name}",
                    summary = "${farmer!!.fullName} brings $displayGross ${comm.name}.",
                    proposed = buildMap {
                        put("Farmer", farmer.fullName)
                        put("Commodity", comm.name)
                        put("Gross", displayGross)
                        put("Deduction", displayDed)
                        if (bags != "0") put("Bags", com.example.ui.components.ConfirmCardFormatter.formatGroupedNumber(bags))
                    },
                    financialImpact = "Adds inventory lot (payable updated only upon sale).",
                    payload = JSONObject()
                        .put("farmerId", farmer.id)
                        .put("commodityId", comm.id)
                        .put("unit", unit.value)
                        .put("grossWeight", toJsonNumber(gross))
                        .put("deductionWeight", toJsonNumber(ded))
                        .put("bagCount", toJsonNumber(bags)),
                    affected = listOf(farmer.farmerCode, comm.code)
                )
                ctx.universalOps.add(op)
                JSONObject().put("status", "STAGED_FOR_CONFIRMATION").put("saved", false).put("operationId", op.operationId)
            }
            "record_sale" -> {
                val arrQ = s("arrivalCodeOrId")
                val arr = matchArrival(snap.arrivals, arrQ)

                // Parse allocations array (supports List<Map>, JSONArray, or serialized JSON string) with single-buyer fallback
                data class RawAlloc(val buyerQ: String, val qty: String, val rate: String, val dueDate: String)
                val parsedAllocs = mutableListOf<RawAlloc>()
                val rawAllocsArg = args["allocations"]
                val allocList: List<Map<String, Any?>> = when (rawAllocsArg) {
                    is JSONArray -> (0 until rawAllocsArg.length()).mapNotNull { i ->
                        val o = rawAllocsArg.optJSONObject(i) ?: return@mapNotNull null
                        buildMap { o.keys().forEach { k -> put(k, o.opt(k)) } }
                    }
                    is List<*> -> rawAllocsArg.mapNotNull { item ->
                        when (item) {
                            is Map<*, *> -> item.entries.associate { (k, v) -> k.toString() to v }
                            is JSONObject -> buildMap<String, Any?> {
                                val iter = item.keys()
                                while (iter.hasNext()) { val k = iter.next(); put(k, item.opt(k)) }
                            }
                            else -> null
                        }
                    }
                    is String -> runCatching {
                        val ja = JSONArray(rawAllocsArg)
                        (0 until ja.length()).mapNotNull { i ->
                            val o = ja.optJSONObject(i) ?: return@mapNotNull null
                            buildMap<String, Any?> {
                                val iter = o.keys()
                                while (iter.hasNext()) { val k = iter.next(); put(k, o.opt(k)) }
                            }
                        }
                    }.getOrDefault(emptyList())
                    else -> emptyList()
                }
                if (allocList.isNotEmpty()) {
                    allocList.forEach { m ->
                        val qRaw = unwrapScalar(m["quantity"])
                        val rRaw = unwrapScalar(m["rateRupeesPerUnit"])
                        parsedAllocs.add(
                            RawAlloc(
                                buyerQ = unwrapScalar(m["buyerNameOrId"]),
                                qty = if (qRaw.isBlank()) "" else formatNumericArg(qRaw),
                                rate = if (rRaw.isBlank()) "" else formatNumericArg(rRaw),
                                dueDate = unwrapScalar(m["dueDate"])
                            )
                        )
                    }
                } else if (s("buyerNameOrId").isNotBlank() || s("quantity").isNotBlank()) {
                    parsedAllocs.add(
                        RawAlloc(
                            buyerQ = s("buyerNameOrId"),
                            qty = n("quantity"),
                            rate = n("rateRupeesPerUnit"),
                            dueDate = s("dueDate")
                        )
                    )
                }
                if (parsedAllocs.isEmpty()) {
                    return JSONObject().put("error", "At least one buyer allocation with buyerNameOrId, quantity, and explicit rateRupeesPerUnit is required.")
                }

                // Resolve arrival & EVERY buyer before staging — never invent missing buyers or rates
                val missing = mutableListOf<PendingWorkflowDependency>()
                if (arr == null) {
                    missing.add(
                        PendingWorkflowDependency(
                            WorkflowDependencyKind.ARRIVAL, arrQ,
                            "Required arrival lot with available stock",
                            WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.ARRIVAL),
                            missingFields = listOf("farmer_id", "commodity_id", "gross_weight"),
                            argSlot = "arrivalCodeOrId"
                        )
                    )
                }
                val resolvedBuyers = mutableListOf<Buyer?>()
                val seenMissingBuyers = mutableSetOf<String>()
                parsedAllocs.forEachIndexed { idx, ra ->
                    val b = if (ra.buyerQ.isNotBlank()) matchBuyer(snap.buyers, ra.buyerQ) else null
                    resolvedBuyers.add(b)
                    if (b == null && ra.buyerQ.isNotBlank() && ra.buyerQ.lowercase() !in seenMissingBuyers) {
                        seenMissingBuyers.add(ra.buyerQ.lowercase())
                        val slot = if (allocList.isNotEmpty()) "allocations[$idx].buyerNameOrId" else "buyerNameOrId"
                        missing.add(
                            PendingWorkflowDependency(
                                WorkflowDependencyKind.BUYER, ra.buyerQ,
                                "Required to allocate sale invoice #${idx + 1}",
                                WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.BUYER),
                                collectedData = mapOf("business_name" to ra.buyerQ),
                                missingFields = listOf("village"),
                                argSlot = slot
                            )
                        )
                    }
                }
                if (missing.isNotEmpty()) {
                    val normalizedArgs = args.toMutableMap()
                    if (allocList.isEmpty()) {
                        normalizedArgs["allocations"] = parsedAllocs.map {
                            mapOf("buyerNameOrId" to it.buyerQ, "quantity" to it.qty, "rateRupeesPerUnit" to it.rate, "dueDate" to it.dueDate)
                        }
                    }
                    return stageMissing(ctx, name, normalizedArgs, missing)
                }

                val lot = arr!!
                val unit = lot.unitEnum
                val saleDate = s("date").ifBlank { MoneyUtil.todayISO() }
                val defaultDue = ApmcMath.addDaysToISO(saleDate, 7)

                var totalQtyGrams = 0L
                var grossTotalPaise = 0L
                val payloadAllocs = JSONArray()
                val proposed = linkedMapOf<String, String>("Lot" to "${lot.arrivalCode} (${lot.commodityName})", "Date" to saleDate)
                val affected = mutableListOf(lot.arrivalCode, lot.farmerCode)
                val hashParts = mutableListOf(lot.id, lot.remainingWeightGrams.toString())
                val warnings = mutableListOf<String>()

                parsedAllocs.forEachIndexed { idx, ra ->
                    val b = resolvedBuyers[idx] ?: return JSONObject().put("error", "Buyer #${idx + 1} missing.")
                    val qtyG = ApmcMath.parseWeightToGrams(ra.qty, unit)
                    if (qtyG == null || qtyG <= 0L) {
                        return JSONObject().put("error", "Buyer #${idx + 1} (${b.businessName}): explicit positive quantity in ${unit.shortLabel} is required.")
                    }
                    val rateP = MoneyUtil.parseRupeesToPaise(ra.rate)
                    if (rateP == null || rateP <= 0L) {
                        return JSONObject().put("error", "Buyer #${idx + 1} (${b.businessName}): explicit positive rate per ${unit.shortLabel} is required (never guessed).")
                    }
                    val lineGross = ApmcMath.computeLineGrossPaise(qtyG, rateP, unit)
                    totalQtyGrams += qtyG
                    grossTotalPaise += lineGross
                    val due = ra.dueDate.ifBlank { defaultDue }
                    payloadAllocs.put(
                        JSONObject()
                            .put("buyerId", b.id)
                            .put("buyerName", b.businessName)
                            .put("quantity", ra.qty)
                            .put("rate", ra.rate)
                            .put("dueDate", due)
                            .put("lineGrossPaise", lineGross)
                    )
                    val qtyLabel = com.example.ui.components.ConfirmCardFormatter.cleanDisplayText(ApmcMath.formatWeight(qtyG, unit))
                    proposed["Buyer ${idx + 1}: ${b.businessName}"] = "$qtyLabel @ ${MoneyUtil.formatINR(rateP)} = ${MoneyUtil.formatINR(lineGross)}"
                    if (b.buyerCode !in affected) affected.add(b.buyerCode)
                    hashParts.add(b.id)
                    hashParts.add(b.outstandingReceivablePaise.toString())
                }

                if (totalQtyGrams > lot.remainingWeightGrams) {
                    return JSONObject().put(
                        "error",
                        "Total requested quantity (${ApmcMath.formatWeight(totalQtyGrams, unit)}) exceeds remaining stock (${ApmcMath.formatWeight(lot.remainingWeightGrams, unit)})."
                    )
                }

                val commObj = snap.commodities.firstOrNull { it.id == lot.commodityId }
                val commP = if (commObj != null) {
                    val r = ApmcMath.resolveCommissionRuleForDate(commObj, saleDate)
                    ApmcMath.computeCommissionPaise(grossTotalPaise, totalQtyGrams, unit, r.commissionType, r.rateBps, r.fixedPaise)
                } else 0L
                val dedRaw = n("otherDeductionsRupees", defaultValue = "0")
                val dedP = MoneyUtil.parseRupeesToPaise(dedRaw) ?: 0L
                if (dedP + commP > grossTotalPaise) {
                    return JSONObject().put("error", "Commission + deductions exceed gross sale value.")
                }
                val netFarmer = grossTotalPaise - commP - dedP
                proposed["Total Weight"] = com.example.ui.components.ConfirmCardFormatter.cleanDisplayText(ApmcMath.formatWeight(totalQtyGrams, unit))
                proposed["Gross Sale"] = MoneyUtil.formatINR(grossTotalPaise)
                proposed["Commission"] = MoneyUtil.formatINR(commP)
                if (dedP > 0L) proposed["Other Deductions"] = MoneyUtil.formatINR(dedP)
                proposed["Net Farmer Payable"] = MoneyUtil.formatINR(netFarmer)
                if (totalQtyGrams == lot.remainingWeightGrams) {
                    warnings.add("This sale sells out the entire remaining weight of ${lot.arrivalCode}.")
                }

                val buyerCount = parsedAllocs.size
                val buyerLabel = if (buyerCount == 1) resolvedBuyers.first()!!.businessName else "$buyerCount buyers"
                val op = stageOp(
                    module = OperatorModule.SALES,
                    opType = "record_sale",
                    title = if (buyerCount > 1) "Post Multi-Buyer Sale: ${lot.commodityName} ($buyerCount buyers)" else "Post Sale: ${lot.commodityName}",
                    summary = "${com.example.ui.components.ConfirmCardFormatter.cleanDisplayText(ApmcMath.formatWeight(totalQtyGrams, unit))} from ${lot.arrivalCode} to $buyerLabel · Gross ${MoneyUtil.formatINR(grossTotalPaise)}.",
                    proposed = proposed,
                    financialImpact = "Dr Buyers ${MoneyUtil.formatINR(grossTotalPaise)} | Cr Farmer ${MoneyUtil.formatINR(netFarmer)} | Cr Comm ${MoneyUtil.formatINR(commP)}",
                    payload = JSONObject()
                        .put("arrivalId", lot.id)
                        .put("date", saleDate)
                        .put("unit", unit.value)
                        .put("allocations", payloadAllocs)
                        .put("otherDeductions", dedRaw),
                    versionHash = fnvHash(hashParts),
                    warnings = warnings,
                    affected = affected
                )
                ctx.universalOps.add(op)
                JSONObject()
                    .put("status", "STAGED_FOR_CONFIRMATION")
                    .put("saved", false)
                    .put("buyerCount", buyerCount)
                    .put("grossTotal", MoneyUtil.formatINR(grossTotalPaise))
                    .put("commission", MoneyUtil.formatINR(commP))
                    .put("netFarmerPayable", MoneyUtil.formatINR(netFarmer))
                    .put("operationId", op.operationId)
            }
            "record_farmer_payment" -> {
                val fQ = s("farmerNameOrId")
                val aQ = s("accountNameOrId")
                val farmer = matchFarmer(snap.farmers, fQ)
                val acc = matchAccount(snap.cashBankAccounts, aQ)
                val missing = mutableListOf<PendingWorkflowDependency>()
                if (farmer == null) {
                    missing.add(PendingWorkflowDependency(WorkflowDependencyKind.FARMER, fQ, "Required to record farmer payment", WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.FARMER), collectedData = mapOf("full_name" to fQ), missingFields = listOf("village"), argSlot = "farmerNameOrId"))
                }
                if (acc == null) {
                    missing.add(PendingWorkflowDependency(WorkflowDependencyKind.CASH_BANK_ACCOUNT, aQ, "Required payment account", WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.CASH_BANK_ACCOUNT), collectedData = mapOf("name" to aQ), missingFields = listOf("account_type", "opening_balance"), argSlot = "accountNameOrId"))
                }
                if (missing.isNotEmpty()) return stageMissing(ctx, name, args, missing)

                val paise = MoneyUtil.parseRupeesToPaise(n("amountRupees")) ?: return JSONObject().put("error", "Invalid amount.")
                val method = ApmcPaymentMethod.fromValue(s("paymentMethod"))
                val isAdv = extractBoolean(args["isAdvance"])
                val op = stageOp(
                    module = OperatorModule.FARMER_PAYMENTS,
                    opType = "record_farmer_payment",
                    title = "Pay Farmer: ${farmer!!.fullName}",
                    summary = "Pay ${MoneyUtil.formatINR(paise)} to ${farmer.fullName} via ${acc!!.name} (${method.value}).",
                    proposed = mapOf("Farmer" to farmer.fullName, "Amount" to MoneyUtil.formatINR(paise), "Account" to acc.name, "Method" to method.value),
                    financialImpact = "Payable: ${MoneyUtil.formatINR(farmer.outstandingPayablePaise)} -> ${MoneyUtil.formatINR(farmer.outstandingPayablePaise - paise)}",
                    payload = JSONObject()
                        .put("farmerId", farmer.id)
                        .put("accountId", acc.id)
                        .put("amountPaise", paise)
                        .put("paymentMethod", method.value)
                        .put("isAdvance", isAdv)
                        .put("expectedFarmerPayablePaise", farmer.outstandingPayablePaise),
                    versionHash = farmerPaymentVersionHash(farmer.id, farmer.outstandingPayablePaise, acc.id),
                    affected = listOf(farmer.farmerCode, acc.accountCode)
                )
                ctx.universalOps.add(op)
                JSONObject().put("status", "STAGED_FOR_CONFIRMATION").put("saved", false).put("operationId", op.operationId)
            }
            "record_buyer_collection" -> {
                val bQ = s("buyerNameOrId")
                val aQ = s("accountNameOrId")
                val buyer = matchBuyer(snap.buyers, bQ)
                val acc = matchAccount(snap.cashBankAccounts, aQ)
                val missing = mutableListOf<PendingWorkflowDependency>()
                if (buyer == null) {
                    missing.add(PendingWorkflowDependency(WorkflowDependencyKind.BUYER, bQ, "Required to record collection", WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.BUYER), collectedData = mapOf("business_name" to bQ), missingFields = listOf("village"), argSlot = "buyerNameOrId"))
                }
                if (acc == null) {
                    missing.add(PendingWorkflowDependency(WorkflowDependencyKind.CASH_BANK_ACCOUNT, aQ, "Required deposit account", WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.CASH_BANK_ACCOUNT), collectedData = mapOf("name" to aQ), missingFields = listOf("account_type", "opening_balance"), argSlot = "accountNameOrId"))
                }
                if (missing.isNotEmpty()) return stageMissing(ctx, name, args, missing)

                val paise = MoneyUtil.parseRupeesToPaise(n("amountRupees")) ?: return JSONObject().put("error", "Invalid amount.")
                val method = ApmcPaymentMethod.fromValue(s("paymentMethod"))
                val op = stageOp(
                    module = OperatorModule.BUYER_COLLECTIONS,
                    opType = "record_buyer_collection",
                    title = "Collect from Buyer: ${buyer!!.businessName}",
                    summary = "Receive ${MoneyUtil.formatINR(paise)} from ${buyer.businessName} into ${acc!!.name} (${method.value}).",
                    proposed = mapOf("Buyer" to buyer.businessName, "Amount" to MoneyUtil.formatINR(paise), "Account" to acc.name, "Method" to method.value),
                    financialImpact = "Receivable: ${MoneyUtil.formatINR(buyer.outstandingReceivablePaise)} -> ${MoneyUtil.formatINR(buyer.outstandingReceivablePaise - paise)}",
                    payload = JSONObject()
                        .put("buyerId", buyer.id)
                        .put("accountId", acc.id)
                        .put("amountPaise", paise)
                        .put("paymentMethod", method.value)
                        .put("expectedBuyerReceivablePaise", buyer.outstandingReceivablePaise),
                    versionHash = buyerCollectionVersionHash(buyer.id, buyer.outstandingReceivablePaise, acc.id),
                    affected = listOf(buyer.buyerCode, acc.accountCode)
                )
                ctx.universalOps.add(op)
                JSONObject().put("status", "STAGED_FOR_CONFIRMATION").put("saved", false).put("operationId", op.operationId)
            }
            "record_apmc_expense" -> {
                val aQ = s("accountNameOrId")
                val acc = matchAccount(snap.cashBankAccounts, aQ)
                if (acc == null) {
                    return stageMissing(ctx, name, args, listOf(PendingWorkflowDependency(WorkflowDependencyKind.CASH_BANK_ACCOUNT, aQ, "Required account for expense/income", WorkflowDependencyKind.requiredFieldsFor(WorkflowDependencyKind.CASH_BANK_ACCOUNT), collectedData = mapOf("name" to aQ), missingFields = listOf("account_type", "opening_balance"), argSlot = "accountNameOrId")))
                }
                val paise = MoneyUtil.parseRupeesToPaise(n("amountRupees")) ?: return JSONObject().put("error", "Invalid amount.")
                val kind = ExpenseKind.fromValue(s("kind"))
                val method = ApmcPaymentMethod.fromValue(s("paymentMethod"))
                val op = stageOp(
                    module = OperatorModule.EXPENSES,
                    opType = "record_apmc_expense",
                    title = "${if (kind == ExpenseKind.EXPENSE) "Record Expense" else "Record Other Income"}: ${s("category")}",
                    summary = "${MoneyUtil.formatINR(paise)} via ${acc.name} — ${s("description")}",
                    proposed = mapOf("Kind" to kind.value, "Category" to s("category"), "Amount" to MoneyUtil.formatINR(paise), "Account" to acc.name),
                    financialImpact = "${acc.name}: ${MoneyUtil.formatINR(acc.currentBalancePaise)} -> ${MoneyUtil.formatINR(acc.currentBalancePaise + if (kind == ExpenseKind.EXPENSE) -paise else paise)}",
                    payload = JSONObject().put("kind", kind.value).put("category", s("category")).put("accountId", acc.id).put("amountPaise", paise).put("description", s("description")).put("paymentMethod", method.value),
                    versionHash = fnvHash(listOf(acc.id, acc.currentBalancePaise.toString()))
                )
                ctx.universalOps.add(op)
                JSONObject().put("status", "STAGED_FOR_CONFIRMATION").put("saved", false).put("operationId", op.operationId)
            }
            else -> JSONObject().put("error", "Unknown APMC tool: $name")
        }
    }

    suspend fun executeConfirmedOp(
        op: UniversalPendingOp,
        apmcVm: ApmcViewModel,
        isAlreadyExecuted: (String) -> Boolean,
        markExecuted: (String) -> Unit
    ): ApmcOpExecutionResult {
        if (op.status != PendingOpStatus.PENDING) {
            return ApmcOpExecutionResult(false, "Operation already ${op.status.value} (single-use guard).")
        }
        if (op.isExpired()) {
            return ApmcOpExecutionResult(false, "Confirmation card expired (10-minute limit). Please re-request.", expired = true)
        }
        if (isAlreadyExecuted(op.idempotencyKey)) {
            return ApmcOpExecutionResult(false, "Duplicate execution blocked (already processed).")
        }

        val p = JSONObject(op.payloadJson)
        val live = ApmcLiveSnapshot(
            farmers = apmcVm.farmers.value,
            buyers = apmcVm.buyers.value,
            commodities = apmcVm.commodities.value,
            cashBankAccounts = apmcVm.cashBankAccounts.value,
            arrivals = apmcVm.arrivals.value
        )

        // Live staleness guard for financial mutations
        val staleError = checkStaleness(op, live)
        if (staleError != null) {
            return ApmcOpExecutionResult(false, staleError, stale = true)
        }

        val outcome = when (op.opType) {
            "create_farmer" -> apmcVm.saveFarmerDirect(
                FarmerDraft(
                    fullName = stripWrappingQuotes(p.optString("fullName")),
                    village = stripWrappingQuotes(p.optString("village")),
                    mobile = stripWrappingQuotes(p.optString("mobile")),
                    fatherName = stripWrappingQuotes(p.optString("fatherName")),
                    notes = stripWrappingQuotes(p.optString("notes"))
                )
            ).map { ApmcOpExecutionResult(true, "Verified & saved farmer ${it.fullName} (${it.farmerCode}).", it.id, it.fullName) }

            "create_buyer" -> apmcVm.saveBuyerDirect(
                BuyerDraft(
                    businessName = stripWrappingQuotes(p.optString("businessName")),
                    ownerName = stripWrappingQuotes(p.optString("ownerName")),
                    village = stripWrappingQuotes(p.optString("village")),
                    mobile = stripWrappingQuotes(p.optString("mobile")),
                    gstin = stripWrappingQuotes(p.optString("gstin"))
                )
            ).map { ApmcOpExecutionResult(true, "Verified & saved buyer ${it.businessName} (${it.buyerCode}).", it.id, it.businessName) }

            "create_commodity" -> apmcVm.saveCommodityDirect(
                CommodityDraft(
                    name = unwrapScalar(p.opt("name")),
                    defaultUnit = WeightUnit.fromValue(unwrapScalar(p.opt("defaultUnit"))),
                    commissionType = CommissionType.fromValue(unwrapScalar(p.opt("commissionType"))),
                    commissionPercent = formatNumericArg(unwrapScalar(p.opt("commissionPercent"))).ifBlank { "2" },
                    commissionFixed = formatNumericArg(unwrapScalar(p.opt("commissionFixed"))).ifBlank { "0" },
                    effectiveFrom = MoneyUtil.todayISO()
                )
            ).map { ApmcOpExecutionResult(true, "Verified & saved commodity ${it.name} (${it.code}).", it.id, it.name) }

            "create_cash_bank_account" -> apmcVm.saveAccountDirect(
                CashBankAccountDraft(
                    name = unwrapScalar(p.opt("name")),
                    accountType = CashBankAccountType.fromValue(unwrapScalar(p.opt("accountType"))),
                    openingBalance = formatNumericArg(unwrapScalar(p.opt("openingBalance"))).ifBlank { "0" }
                )
            ).map { ApmcOpExecutionResult(true, "Verified & saved account ${it.name} (${it.accountCode}).", it.id, it.name) }

            "record_arrival" -> apmcVm.recordArrivalDirect(
                ArrivalDraft(
                    farmerId = unwrapScalar(p.opt("farmerId")),
                    commodityId = unwrapScalar(p.opt("commodityId")),
                    date = MoneyUtil.todayISO(),
                    unit = WeightUnit.fromValue(unwrapScalar(p.opt("unit"))),
                    bagCount = formatNumericArg(unwrapScalar(p.opt("bagCount")), allowDecimal = false).ifBlank { "0" },
                    grossWeight = formatNumericArg(unwrapScalar(p.opt("grossWeight"))).ifBlank { unwrapScalar(p.opt("grossWeight")) },
                    deductionWeight = formatNumericArg(unwrapScalar(p.opt("deductionWeight"))).ifBlank { "0" }
                )
            ).map { ApmcOpExecutionResult(true, "Recorded arrival ${it.arrivalCode} (${ApmcMath.formatWeight(it.netWeightGrams, it.unitEnum)}).", it.id, it.arrivalCode) }

            "record_sale" -> {
                val allocs = mutableListOf<SaleAllocationDraft>()
                val allocArr = p.optJSONArray("allocations")
                if (allocArr != null && allocArr.length() > 0) {
                    for (i in 0 until allocArr.length()) {
                        val bo = allocArr.optJSONObject(i) ?: continue
                        allocs.add(
                            SaleAllocationDraft(
                                buyerId = unwrapScalar(bo.opt("buyerId")),
                                quantity = formatNumericArg(unwrapScalar(bo.opt("quantity"))).ifBlank { unwrapScalar(bo.opt("quantity")) },
                                rate = formatNumericArg(unwrapScalar(bo.opt("rate"))).ifBlank { unwrapScalar(bo.opt("rate")) },
                                dueDate = unwrapScalar(bo.opt("dueDate"))
                            )
                        )
                    }
                } else {
                    allocs.add(
                        SaleAllocationDraft(
                            buyerId = unwrapScalar(p.opt("buyerId")),
                            quantity = formatNumericArg(unwrapScalar(p.opt("quantity"))).ifBlank { unwrapScalar(p.opt("quantity")) },
                            rate = formatNumericArg(unwrapScalar(p.opt("rate"))).ifBlank { unwrapScalar(p.opt("rate")) }
                        )
                    )
                }
                apmcVm.recordSaleDirect(
                    SaleDraft(
                        arrivalId = unwrapScalar(p.opt("arrivalId")),
                        date = unwrapScalar(p.opt("date")).ifBlank { MoneyUtil.todayISO() },
                        unit = WeightUnit.fromValue(unwrapScalar(p.opt("unit"))),
                        allocations = allocs,
                        otherDeductions = formatNumericArg(unwrapScalar(p.opt("otherDeductions"))).ifBlank { "0" },
                        idempotencyKey = op.idempotencyKey
                    )
                ).map { savedSale ->
                    val verified = runCatching { apmcVm.repo.verifySalePersisted(apmcVm.uid, savedSale.id, allocs.size) }.getOrDefault(false)
                    val verifyNote = if (verified) "Verified in Firestore" else "Saved (awaiting sync confirmation)"
                    ApmcOpExecutionResult(
                        true,
                        "$verifyNote: sale ${savedSale.saleCode} (${allocs.size} buyer(s), Gross ${MoneyUtil.formatINR(savedSale.grossSalePaise)}, Comm ${MoneyUtil.formatINR(savedSale.commissionPaise)}).",
                        savedSale.id,
                        savedSale.saleCode
                    )
                }
            }

            "record_farmer_payment" -> apmcVm.recordFarmerPaymentDirect(
                farmerId = p.optString("farmerId"),
                accountId = p.optString("accountId"),
                amountPaise = p.optLong("amountPaise"),
                date = MoneyUtil.todayISO(),
                method = ApmcPaymentMethod.fromValue(p.optString("paymentMethod")),
                isAdvance = p.optBoolean("isAdvance", false),
                idempotencyKey = op.idempotencyKey
            ).map { ApmcOpExecutionResult(true, "Recorded farmer payment ${it.paymentCode} (${MoneyUtil.formatINR(it.amountPaise)}).", it.id, it.paymentCode) }

            "record_buyer_collection" -> apmcVm.recordBuyerCollectionDirect(
                buyerId = p.optString("buyerId"),
                accountId = p.optString("accountId"),
                amountPaise = p.optLong("amountPaise"),
                date = MoneyUtil.todayISO(),
                method = ApmcPaymentMethod.fromValue(p.optString("paymentMethod")),
                idempotencyKey = op.idempotencyKey
            ).map { ApmcOpExecutionResult(true, "Collected ${MoneyUtil.formatINR(it.amountPaise)} (${it.paymentCode}).", it.id, it.paymentCode) }

            "record_apmc_expense" -> apmcVm.recordExpenseDirect(
                kind = ExpenseKind.fromValue(p.optString("kind")),
                category = p.optString("category"),
                accountId = p.optString("accountId"),
                amountPaise = p.optLong("amountPaise"),
                date = MoneyUtil.todayISO(),
                method = ApmcPaymentMethod.fromValue(p.optString("paymentMethod")),
                description = p.optString("description"),
                idempotencyKey = op.idempotencyKey
            ).map { ApmcOpExecutionResult(true, "Recorded ${it.expenseCode} (${MoneyUtil.formatINR(it.amountPaise)}).", it.id, it.expenseCode) }

            else -> Result.failure(IllegalArgumentException("Unsupported operation: ${op.opType}"))
        }

        return outcome.fold(
            onSuccess = {
                markExecuted(op.idempotencyKey)
                it
            },
            onFailure = {
                ApmcOpExecutionResult(
                    false,
                    com.example.data.firebase.friendlyFirestoreMessage(it, "Unable to complete this operation.")
                )
            }
        )
    }

    fun farmerPaymentVersionHash(farmerId: String, outstandingPayablePaise: Long, accountId: String): String =
        fnvHash(listOf(farmerId, outstandingPayablePaise.toString(), accountId))

    fun buyerCollectionVersionHash(buyerId: String, outstandingReceivablePaise: Long, accountId: String): String =
        fnvHash(listOf(buyerId, outstandingReceivablePaise.toString(), accountId))

    fun expenseVersionHash(accountId: String, currentBalancePaise: Long): String =
        fnvHash(listOf(accountId, currentBalancePaise.toString()))

    fun checkStaleness(op: UniversalPendingOp, live: ApmcLiveSnapshot): String? {
        if (op.expectedVersionHash.isBlank()) return null
        val p = runCatching { JSONObject(op.payloadJson) }.getOrElse { return null }
        val currentHash = when (op.opType) {
            "record_sale" -> {
                val a = live.arrivals.firstOrNull { it.id == p.optString("arrivalId") }
                if (a == null) null
                else {
                    val allocArr = p.optJSONArray("allocations")
                    if (allocArr != null && allocArr.length() > 0) {
                        val parts = mutableListOf(a.id, a.remainingWeightGrams.toString())
                        var missingBuyer = false
                        for (i in 0 until allocArr.length()) {
                            val bo = allocArr.optJSONObject(i) ?: continue
                            val b = live.buyers.firstOrNull { it.id == bo.optString("buyerId") }
                            if (b == null) { missingBuyer = true; break }
                            parts.add(b.id)
                            parts.add(b.outstandingReceivablePaise.toString())
                        }
                        if (missingBuyer) null else fnvHash(parts)
                    } else {
                        val b = live.buyers.firstOrNull { it.id == p.optString("buyerId") }
                        if (b != null) fnvHash(listOf(a.id, a.remainingWeightGrams.toString(), b.id, b.outstandingReceivablePaise.toString())) else null
                    }
                }
            }
            "record_farmer_payment" -> {
                val f = live.farmers.firstOrNull { it.id == p.optString("farmerId") }
                val a = live.cashBankAccounts.firstOrNull { it.id == p.optString("accountId") }
                if (f != null && a != null) farmerPaymentVersionHash(f.id, f.outstandingPayablePaise, a.id) else null
            }
            "record_buyer_collection" -> {
                val b = live.buyers.firstOrNull { it.id == p.optString("buyerId") }
                val a = live.cashBankAccounts.firstOrNull { it.id == p.optString("accountId") }
                if (b != null && a != null) buyerCollectionVersionHash(b.id, b.outstandingReceivablePaise, a.id) else null
            }
            "record_apmc_expense" -> {
                val a = live.cashBankAccounts.firstOrNull { it.id == p.optString("accountId") }
                if (a != null) expenseVersionHash(a.id, a.currentBalancePaise) else null
            }
            else -> op.expectedVersionHash
        }
        return if (currentHash != op.expectedVersionHash) {
            "Live balances changed since this card was prepared. Please ask again for an updated card."
        } else {
            null
        }
    }

    /** Returns (accountId, deltaPaise) for ops that mutate a Cash/Bank account balance. */
    fun computeAccountDelta(op: UniversalPendingOp): Pair<String, Long>? {
        val p = runCatching { JSONObject(op.payloadJson) }.getOrNull() ?: return null
        val accountId = p.optString("accountId")
        val amountPaise = p.optLong("amountPaise", 0L)
        if (accountId.isBlank() || amountPaise == 0L) return null
        return when (op.opType) {
            "record_buyer_collection" -> accountId to amountPaise
            "record_farmer_payment" -> accountId to -amountPaise
            "record_apmc_expense" -> {
                val kind = ExpenseKind.fromValue(p.optString("kind"))
                accountId to if (kind == ExpenseKind.EXPENSE) -amountPaise else amountPaise
            }
            else -> null
        }
    }

    /**
     * Refreshes expected shared Cash/Bank account balance snapshots on other still-PENDING cards
     * after a confirmed card updates that account's balance. Target entity balances (buyer receivable,
     * farmer payable) are NEVER overwritten, so same-entity conflicts are still caught.
     */
    fun refreshPendingOpsAfterAccountChange(
        ops: List<UniversalPendingOp>,
        live: ApmcLiveSnapshot,
        previousAccountBalances: Map<String, Long>,
        updatedAccountBalances: Map<String, Long>,
        completedOpId: String
    ): List<UniversalPendingOp> = ops.map { op ->
        if (op.status != PendingOpStatus.PENDING || op.operationId == completedOpId || op.expectedVersionHash.isBlank()) {
            return@map op
        }
        val p = runCatching { JSONObject(op.payloadJson) }.getOrNull() ?: return@map op
        val accId = p.optString("accountId")
        if (accId.isBlank()) return@map op
        val acc = live.cashBankAccounts.firstOrNull { it.id == accId } ?: return@map op
        val oldBal = previousAccountBalances[accId] ?: acc.currentBalancePaise
        val newBal = updatedAccountBalances[accId] ?: acc.currentBalancePaise

        when (op.opType) {
            "record_buyer_collection" -> {
                val buyer = live.buyers.firstOrNull { it.id == p.optString("buyerId") } ?: return@map op
                val legacyHash = fnvHash(listOf(buyer.id, buyer.outstandingReceivablePaise.toString(), acc.id, oldBal.toString()))
                val newHash = buyerCollectionVersionHash(buyer.id, buyer.outstandingReceivablePaise, acc.id)
                if (op.expectedVersionHash == legacyHash) op.copy(expectedVersionHash = newHash) else op
            }
            "record_farmer_payment" -> {
                val farmer = live.farmers.firstOrNull { it.id == p.optString("farmerId") } ?: return@map op
                val legacyHash = fnvHash(listOf(farmer.id, farmer.outstandingPayablePaise.toString(), acc.id, oldBal.toString()))
                val newHash = farmerPaymentVersionHash(farmer.id, farmer.outstandingPayablePaise, acc.id)
                if (op.expectedVersionHash == legacyHash) op.copy(expectedVersionHash = newHash) else op
            }
            "record_apmc_expense" -> {
                val oldHash = expenseVersionHash(acc.id, oldBal)
                val newHash = expenseVersionHash(acc.id, newBal)
                if (op.expectedVersionHash == oldHash && oldBal != newBal) {
                    val amountPaise = p.optLong("amountPaise", 0L)
                    val kind = ExpenseKind.fromValue(p.optString("kind"))
                    val delta = if (kind == ExpenseKind.EXPENSE) -amountPaise else amountPaise
                    op.copy(
                        expectedVersionHash = newHash,
                        financialImpact = "${acc.name}: ${MoneyUtil.formatINR(newBal)} -> ${MoneyUtil.formatINR(newBal + delta)}"
                    )
                } else {
                    op
                }
            }
            else -> op
        }
    }
}
