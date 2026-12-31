package com.example.data.repository

import com.example.data.export.ExportService
import com.example.data.model.AiPendingAction
import com.example.data.model.AiPendingAddItem
import com.example.data.model.AiStatementTarget
import com.example.data.model.AiWorkerChoice
import com.example.data.model.BackupRecord
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionType
import com.example.data.model.Worker
import com.example.data.model.WorkerDraft
import com.example.data.util.MoneyUtil
import com.example.data.util.Validators
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File

data class AiToolExecutionState(
    val profile: BusinessProfile,
    val workers: List<Worker>,
    val transactions: List<LedgerTransaction>,
    val backupHistory: List<BackupRecord>,
    val latestSafetySnapshot: File? = null,
    val workerById: Map<String, Worker> = workers.associateBy { it.id },
    val txById: Map<String, LedgerTransaction> = transactions.associateBy { it.id },
    val pendingActions: MutableList<AiPendingAction> = mutableListOf(),
    val pendingAddItems: MutableList<AiPendingAddItem> = mutableListOf(),
    val statementTargets: MutableList<AiStatementTarget> = mutableListOf(),
    val workerChoices: LinkedHashMap<String, AiWorkerChoice> = linkedMapOf(),
    var choicePrompt: String? = null,
    var periodLabel: String = "All time",
    var missingWorkflowProposal: com.example.data.model.PendingWorkflow? = null
)

/**
 * Pure, testable executor for all 29 Bharat AI Accountant tools.
 * Every read tool queries live records using exact integer-paise MoneyUtil math.
 * Every write/share/restore tool ONLY appends a validated confirmation card to [AiToolExecutionState].
 */
object AiToolExecutor {

    fun execute(
        name: String,
        args: Map<String, JsonElement>,
        state: AiToolExecutionState
    ): JsonObject = when (name) {
        "search_workers" -> handleSearchWorkers(args, state)
        "get_worker_details" -> handleGetWorkerDetails(args, state)
        "create_worker" -> handleCreateWorker(args, state)
        "update_worker" -> handleUpdateWorker(args, state)
        "deactivate_worker" -> handleToggleWorker(args, state, targetStatus = "inactive")
        "reactivate_worker" -> handleToggleWorker(args, state, targetStatus = "active")
        "delete_worker_safely" -> handleDeleteWorkerSafely(args, state)

        "get_worker_ledger" -> handleGetWorkerLedger(args, state)
        "search_transactions" -> handleSearchTransactions(args, state)
        "get_transaction_details" -> handleGetTransactionDetails(args, state)
        "add_transaction" -> handleAddTransaction(args, state)
        "update_transaction" -> handleUpdateTransaction(args, state)
        "reverse_transaction" -> handleReverseTransaction(args, state)

        "get_business_summary" -> handleGetBusinessSummary(args, state)
        "get_outstanding_report" -> handleGetOutstandingReport(args, state)
        "get_village_report" -> handleGetVillageReport(args, state)
        "get_date_range_report" -> handleGetDateRangeReport(args, state)
        "generate_worker_statement_pdf" -> handleGenerateWorkerStatementPdf(args, state)
        "generate_business_report_pdf" -> handleGenerateBusinessReportPdf(args, state)

        "prepare_whatsapp_share" -> handlePrepareWhatsAppShare(args, state)
        "share_generated_file" -> handleShareGeneratedFile(args, state)

        "create_backup" -> handleCreateBackup(args, state)
        "list_backups" -> handleListBackups(args, state)
        "validate_backup" -> handleValidateBackup(args, state)
        "restore_backup" -> handleRestoreBackup(args, state)

        "get_business_profile" -> handleGetBusinessProfile(state)
        "update_business_profile" -> handleUpdateBusinessProfile(args, state)
        "get_app_settings" -> handleGetAppSettings(state)
        "update_app_settings" -> handleUpdateAppSettings(args, state)

        else -> jsonError("Unknown tool: $name")
    }

    // --- Worker Matching (Latin / Gujarati / Hindi / Hinglish fuzzy) ---
    fun findMatchingWorkers(rawQuery: String, workers: List<Worker>): List<Worker> {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) return workers
        val qDigits = q.replace(Regex("\\D"), "")
        val exact = workers.filter {
            it.fullName.lowercase() == q || it.workerCode.lowercase() == q ||
                (qDigits.length >= 7 && it.mobile.replace(Regex("\\D"), "") == qDigits)
        }
        if (exact.isNotEmpty()) return exact

        val tokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }
        return workers.filter { w ->
            val hay = "${w.fullName} ${w.village} ${w.workerCode} ${w.mobile}".lowercase()
            tokens.all { hay.contains(it) } || levenshteinSimilarity(w.fullName.lowercase(), q) >= 0.62
        }
    }

    private fun levenshteinSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1.0
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            curr.copyInto(prev)
        }
        return 1.0 - prev[b.length].toDouble() / maxLen.toDouble()
    }

    // --- A. Worker Handlers ---
    private fun handleSearchWorkers(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val query = args.str("query")
        val village = args.str("village")
        val status = args.str("status").lowercase().ifBlank { "all" }
        val minPaise = args.str("minBalanceRupees").takeIf { it.isNotBlank() }?.let { MoneyUtil.parseRupeesToPaise(it) }
        val maxPaise = args.str("maxBalanceRupees").takeIf { it.isNotBlank() }?.let { MoneyUtil.parseRupeesToPaise(it) }
        val onlyZero = args.bool("onlyZeroBalance")
        val onlyMissing = args.bool("onlyMissingDetails")
        val findDuplicates = args.bool("findDuplicates")
        val sortBy = args.str("sortBy").lowercase().ifBlank { "name" }

        var list = if (query.isNotBlank()) findMatchingWorkers(query, state.workers) else state.workers
        if (village.isNotBlank()) list = list.filter { it.village.equals(village, ignoreCase = true) || it.village.contains(village, ignoreCase = true) }
        if (status == "active") list = list.filter { it.isActive }
        if (status == "inactive") list = list.filter { !it.isActive }
        if (minPaise != null) list = list.filter { it.outstandingBalancePaise >= minPaise }
        if (maxPaise != null) list = list.filter { it.outstandingBalancePaise <= maxPaise }
        if (onlyZero) list = list.filter { it.outstandingBalancePaise == 0L }
        if (onlyMissing) list = list.filter { it.mobile.isBlank() || it.village.isBlank() || it.address.isBlank() }
        if (findDuplicates) {
            list = state.workers.filter { w ->
                Validators.findDuplicateWorkers(
                    WorkerDraft(fullName = w.fullName, mobile = w.mobile, village = w.village),
                    state.workers,
                    excludeId = w.id
                ).isNotEmpty()
            }
        }
        list = when (sortBy) {
            "village" -> list.sortedBy { it.village.lowercase() }
            "balance_desc" -> list.sortedByDescending { it.outstandingBalancePaise }
            "balance_asc" -> list.sortedBy { it.outstandingBalancePaise }
            "code" -> list.sortedBy { it.workerCode }
            else -> list.sortedBy { it.fullName.lowercase() }
        }

        if (query.isNotBlank() && list.size > 1) {
            list.take(6).forEach { w ->
                state.workerChoices[w.id] = AiWorkerChoice(
                    workerId = w.id,
                    workerCode = w.workerCode,
                    fullName = w.fullName,
                    village = w.village,
                    mobile = w.mobile,
                    status = w.workerStatus,
                    currentBalancePaise = w.outstandingBalancePaise
                )
            }
            state.choicePrompt = "Multiple workers matched \"$query\" — select the exact account:"
        }

        return JsonObject(
            mapOf(
                "count" to JsonPrimitive(list.size),
                "workers" to JsonArray(list.take(50).map { workerSummaryJson(it) })
            )
        )
    }

    private fun handleGetWorkerDetails(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val w = state.workerById[args.str("workerId")] ?: return jsonError("Worker ID not found.")
        return workerSummaryJson(w, includeExtras = true)
    }

    private fun handleCreateWorker(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val fullName = args.str("fullName").trim()
        val village = args.str("village").trim()
        val mobile = args.str("mobile").trim()
        if (fullName.isEmpty() || village.isEmpty()) {
            return jsonError("fullName and village are required to create a worker.")
        }
        val openingRaw = args.str("openingBalanceRupees").trim()
        val direction = args.str("openingDirection").lowercase().ifBlank { "receivable" }
        val draft = WorkerDraft(
            fullName = fullName,
            village = village,
            mobile = mobile,
            fatherOrHusbandName = args.str("fatherOrHusbandName"),
            address = args.str("address"),
            district = args.str("district"),
            state = args.str("state").ifBlank { "Gujarat" },
            pinCode = args.str("pinCode"),
            workType = args.str("workType"),
            notes = args.str("notes"),
            openingBalance = openingRaw,
            openingDirection = direction
        )
        val validation = Validators.validateWorkerDraft(draft)
        if (!validation.valid) return jsonError(validation.errors.joinToString(" "))
        val dups = Validators.findDuplicateWorkers(draft, state.workers)
        val dupWarning = if (dups.isNotEmpty()) {
            "Possible duplicate: " + dups.joinToString(", ") { "${it.fullName} (${it.workerCode}, ${it.village})" }
        } else ""

        state.pendingActions.add(
            AiPendingAction.CreateWorker(
                actionId = MoneyUtil.generateSafeId("act_cw"),
                fullName = fullName,
                mobile = mobile,
                village = village,
                fatherOrHusbandName = draft.fatherOrHusbandName,
                address = draft.address,
                district = draft.district,
                state = draft.state,
                pinCode = draft.pinCode,
                workType = draft.workType,
                notes = draft.notes,
                openingBalancePaise = validation.openingBalancePaise,
                openingDirection = direction,
                duplicateWarning = dupWarning
            )
        )
        return jsonOk("Prepared new worker confirmation card for $fullName ($village). Awaiting owner confirmation.")
    }

    private fun handleUpdateWorker(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val w = state.workerById[args.str("workerId")] ?: return jsonError("Worker ID not found.")
        val changes = mutableListOf<String>()
        val newName = args.str("fullName").ifBlank { w.fullName }.also { if (it != w.fullName) changes.add("Name: ${w.fullName} → $it") }
        val newMobile = args.str("mobile").ifBlank { w.mobile }.also { if (it != w.mobile) changes.add("Mobile: ${w.mobile.ifBlank { "-" }} → $it") }
        val newVillage = args.str("village").ifBlank { w.village }.also { if (it != w.village) changes.add("Village: ${w.village} → $it") }
        val newFather = args.str("fatherOrHusbandName").ifBlank { w.fatherOrHusbandName }.also { if (it != w.fatherOrHusbandName) changes.add("Father/Husband updated") }
        val newAddress = args.str("address").ifBlank { w.address }.also { if (it != w.address) changes.add("Address updated") }
        val newDistrict = args.str("district").ifBlank { w.district }.also { if (it != w.district) changes.add("District: $it") }
        val newState = args.str("state").ifBlank { w.state }.also { if (it != w.state) changes.add("State: $it") }
        val newPin = args.str("pinCode").ifBlank { w.pinCode }.also { if (it != w.pinCode) changes.add("PIN: $it") }
        val newWorkType = args.str("workType").ifBlank { w.workType }.also { if (it != w.workType) changes.add("Work type: $it") }
        val newNotes = args.str("notes").ifBlank { w.notes }.also { if (it != w.notes) changes.add("Notes updated") }

        val openingRaw = args.str("openingBalanceRupees")
        val direction = args.str("openingDirection").lowercase().ifBlank { if (w.openingBalancePaise < 0L) "payable" else "receivable" }
        val newOpeningStr = openingRaw.ifBlank { MoneyUtil.paiseToEditableRupees(kotlin.math.abs(w.openingBalancePaise)) }

        val draft = WorkerDraft(
            id = w.id,
            fullName = newName,
            mobile = newMobile,
            village = newVillage,
            fatherOrHusbandName = newFather,
            address = newAddress,
            district = newDistrict,
            state = newState,
            pinCode = newPin,
            joiningDate = w.joiningDate,
            workType = newWorkType,
            notes = newNotes,
            openingBalance = newOpeningStr,
            openingDirection = direction
        )
        val validation = Validators.validateWorkerDraft(draft)
        if (!validation.valid) return jsonError(validation.errors.joinToString(" "))
        if (validation.openingBalancePaise != w.openingBalancePaise) {
            changes.add("Opening Balance: ${MoneyUtil.formatINR(w.openingBalancePaise)} → ${MoneyUtil.formatINR(validation.openingBalancePaise)}")
        }
        if (changes.isEmpty()) return jsonError("No changes specified for ${w.fullName}.")

        state.pendingActions.add(
            AiPendingAction.UpdateWorker(
                actionId = MoneyUtil.generateSafeId("act_uw"),
                workerId = w.id,
                workerCode = w.workerCode,
                workerName = w.fullName,
                fieldChangesSummary = changes,
                draft = draft,
                newOpeningBalancePaise = validation.openingBalancePaise,
                baseUpdatedAtMs = w.updatedAt?.toDate()?.time ?: 0L
            )
        )
        return jsonOk("Prepared worker edit card for ${w.fullName} (${w.workerCode}) with ${changes.size} change(s).")
    }

    private fun handleToggleWorker(args: Map<String, JsonElement>, state: AiToolExecutionState, targetStatus: String): JsonObject {
        val w = state.workerById[args.str("workerId")] ?: return jsonError("Worker ID not found.")
        if (w.status == targetStatus) return jsonError("${w.fullName} is already $targetStatus.")
        state.pendingActions.add(
            AiPendingAction.ToggleWorkerStatus(
                actionId = MoneyUtil.generateSafeId("act_tw"),
                workerId = w.id,
                workerCode = w.workerCode,
                workerName = w.fullName,
                currentStatus = w.status,
                targetStatus = targetStatus,
                currentBalancePaise = w.outstandingBalancePaise
            )
        )
        return jsonOk("Prepared confirmation card to mark ${w.fullName} as $targetStatus.")
    }

    private fun handleDeleteWorkerSafely(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val w = state.workerById[args.str("workerId")] ?: return jsonError("Worker ID not found.")
        val txCount = state.transactions.count { it.workerId == w.id }.toLong()
        val mustDeactivate = txCount > 0L
        state.pendingActions.add(
            AiPendingAction.DeleteWorker(
                actionId = MoneyUtil.generateSafeId("act_dw"),
                workerId = w.id,
                workerCode = w.workerCode,
                workerName = w.fullName,
                village = w.village,
                transactionCount = txCount,
                currentBalancePaise = w.outstandingBalancePaise,
                fallbackToDeactivate = mustDeactivate
            )
        )
        val note = if (mustDeactivate) {
            "${w.fullName} has $txCount transaction(s); permanent delete is blocked to protect financial history. Prepared deactivation confirmation instead."
        } else {
            "Prepared safe delete confirmation card for ${w.fullName} (0 transactions)."
        }
        return jsonOk(note)
    }

    // --- B. Ledger Handlers ---
    private fun handleGetWorkerLedger(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val w = state.workerById[args.str("workerId")] ?: return jsonError("Worker ID not found.")
        val start = args.str("startDate").ifBlank { null }
        val end = args.str("endDate").ifBlank { null }
        val limit = (args.int("limit") ?: 40).coerceIn(1, 100)
        if (start != null && end != null) state.periodLabel = "$start to $end"

        val wTxs = state.transactions.filter { it.workerId == w.id && (start == null || it.date >= start) && (end == null || it.date <= end) }
        val totals = MoneyUtil.computeWorkerTotals(w.openingBalancePaise, state.transactions.filter { it.workerId == w.id })
        return JsonObject(
            mapOf(
                "worker" to workerSummaryJson(w),
                "openingBalance" to JsonPrimitive(MoneyUtil.formatINR(w.openingBalancePaise)),
                "totalCredit" to JsonPrimitive(MoneyUtil.formatINR(totals.totalCreditPaise)),
                "totalDebit" to JsonPrimitive(MoneyUtil.formatINR(totals.totalDebitPaise)),
                "totalPayments" to JsonPrimitive(MoneyUtil.formatINR(totals.totalPaymentsPaise)),
                "currentBalance" to JsonPrimitive(MoneyUtil.formatINR(totals.outstandingBalancePaise)),
                "transactionCount" to JsonPrimitive(wTxs.size),
                "transactions" to JsonArray(wTxs.take(limit).map { txSummaryJson(it) })
            )
        )
    }

    private fun handleSearchTransactions(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val wId = args.str("workerId")
        val typeFilter = args.str("type").uppercase()
        val start = args.str("startDate")
        val end = args.str("endDate")
        val minP = args.str("minAmountRupees").takeIf { it.isNotBlank() }?.let { MoneyUtil.parseRupeesToPaise(it) }
        val maxP = args.str("maxAmountRupees").takeIf { it.isNotBlank() }?.let { MoneyUtil.parseRupeesToPaise(it) }
        val kw = args.str("keyword").lowercase()
        val includeReversed = args.bool("includeReversed")
        val onlyUnusual = args.bool("onlyUnusual")
        val limit = (args.int("limit") ?: 30).coerceIn(1, 100)

        if (start.isNotBlank() && end.isNotBlank()) state.periodLabel = "$start to $end"

        var list = state.transactions.filter { includeReversed || !it.isReversed }
        if (wId.isNotBlank()) list = list.filter { it.workerId == wId }
        if (typeFilter in listOf("CREDIT", "DEBIT", "PAYMENT")) list = list.filter { it.type == typeFilter }
        if (start.isNotBlank()) list = list.filter { it.date >= start }
        if (end.isNotBlank()) list = list.filter { it.date <= end }
        if (minP != null) list = list.filter { it.amountPaise >= minP }
        if (maxP != null) list = list.filter { it.amountPaise <= maxP }
        if (kw.isNotBlank()) {
            list = list.filter {
                it.description.lowercase().contains(kw) || it.notes.lowercase().contains(kw) ||
                    it.referenceNumber.lowercase().contains(kw) || it.txCode.lowercase().contains(kw) ||
                    it.workerName.lowercase().contains(kw)
            }
        }
        if (onlyUnusual) {
            list = list.filter { it.amountPaise >= 2_500_000L || it.description.isBlank() }
        }
        val activeSum = list.filter { !it.isReversed }.sumOf { it.amountPaise }
        return JsonObject(
            mapOf(
                "count" to JsonPrimitive(list.size),
                "totalAmount" to JsonPrimitive(MoneyUtil.formatINR(activeSum)),
                "transactions" to JsonArray(list.take(limit).map { txSummaryJson(it) })
            )
        )
    }

    private fun handleGetTransactionDetails(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val id = args.str("txIdentifier").trim()
        val tx = state.txById[id]
            ?: state.transactions.firstOrNull { it.txCode.equals(id, ignoreCase = true) }
            ?: return jsonError("Transaction $id not found.")
        return txSummaryJson(tx)
    }

    private fun handleAddTransaction(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val rawItems = args["items"] as? JsonArray ?: return jsonError("Missing items array.")
        val prepared = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        val missingDeps = mutableListOf<com.example.data.model.PendingWorkflowDependency>()
        val seenMissingWorkers = mutableSetOf<String>()

        for ((idx, elem) in rawItems.withIndex()) {
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
            val rawWorkerRef = obj.str("workerId").trim()
            val w = state.workerById[rawWorkerRef]
                ?: findMatchingWorkers(rawWorkerRef, state.workers).singleOrNull()
            val amtPaise = MoneyUtil.parseRupeesToPaise(obj.str("amountRupees"))
            if (w == null) {
                if (rawWorkerRef.isNotBlank() && rawWorkerRef.lowercase() !in seenMissingWorkers) {
                    seenMissingWorkers.add(rawWorkerRef.lowercase())
                    missingDeps.add(
                        com.example.data.model.PendingWorkflowDependency(
                            kind = com.example.data.model.WorkflowDependencyKind.WORKER,
                            requestedName = rawWorkerRef,
                            whyNeeded = "Required Worker account for ledger entry (strictly separate from Farmers/Buyers)",
                            requiredFields = com.example.data.model.WorkflowDependencyKind.requiredFieldsFor(
                                com.example.data.model.WorkflowDependencyKind.WORKER
                            ),
                            collectedData = mapOf("full_name" to rawWorkerRef),
                            missingFields = listOf("village"),
                            argSlot = "items[$idx].workerId"
                        )
                    )
                }
                rejected.add("Unknown worker '$rawWorkerRef'")
                continue
            }
            if (amtPaise == null || amtPaise <= 0L) { rejected.add("Invalid amount ${obj.str("amountRupees")}"); continue }
            val type = TransactionType.fromValue(obj.str("type"))
            val date = obj.str("date").ifBlank { MoneyUtil.todayISO() }
            val delta = if (type == TransactionType.CREDIT) amtPaise else -amtPaise
            val priorProjected = state.pendingAddItems.filter { it.workerId == w.id }
                .sumOf { if (it.type == TransactionType.CREDIT) it.amountPaise else -it.amountPaise }
            val currentBal = w.outstandingBalancePaise + priorProjected
            val projectedBal = currentBal + delta
            state.pendingAddItems.add(
                AiPendingAddItem(
                    clientRequestId = MoneyUtil.generateSafeId("ai_req"),
                    workerId = w.id,
                    workerCode = w.workerCode,
                    workerName = w.fullName,
                    workerVillage = w.village,
                    type = type,
                    amountPaise = amtPaise,
                    date = date,
                    time = MoneyUtil.nowTimeHHMM(),
                    description = obj.str("description").ifBlank { "${type.value} entry" },
                    workDetails = "",
                    paymentMethod = PaymentMethod.fromValue(obj.str("paymentMethod")),
                    referenceNumber = obj.str("referenceNumber"),
                    notes = obj.str("notes"),
                    currentBalancePaise = currentBal,
                    projectedBalancePaise = projectedBal
                )
            )
            prepared.add("${w.fullName}: ${type.value} ${MoneyUtil.formatINR(amtPaise)} ($date)")
        }
        if (missingDeps.isNotEmpty() && prepared.isEmpty()) {
            val origObj = org.json.JSONObject().apply {
                put("items", org.json.JSONArray(rawItems.toString()))
            }
            val wf = com.example.data.model.PendingWorkflow(
                workflowId = MoneyUtil.generateSafeId("wf"),
                originalMessage = "Add worker ledger transaction",
                originalToolName = "add_transaction",
                originalArgsJson = origObj.toString(),
                missingDependencies = missingDeps,
                activeDependencyIndex = 0,
                status = "awaiting_permission"
            )
            state.missingWorkflowProposal = wf
            return JsonObject(
                mapOf(
                    "status" to JsonPrimitive("MISSING_DEPENDENCY"),
                    "saved" to JsonPrimitive(false),
                    "missing" to JsonArray(missingDeps.map { JsonPrimitive("worker: ${it.requestedName} (${it.whyNeeded})") }),
                    "instruction" to JsonPrimitive("Tell the owner this Worker does not exist yet (do NOT confuse with Farmers or Buyers). Ask if they want to create the Worker first; once confirmed, the original transaction will resume as a separate confirmation card.")
                )
            )
        }
        return JsonObject(
            mapOf(
                "preparedCount" to JsonPrimitive(prepared.size),
                "prepared" to JsonArray(prepared.map { JsonPrimitive(it) }),
                "rejected" to JsonArray(rejected.map { JsonPrimitive(it) }),
                "status" to JsonPrimitive("awaiting_owner_confirmation")
            )
        )
    }

    private fun handleUpdateTransaction(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val tx = state.txById[args.str("txId")] ?: return jsonError("Transaction not found.")
        if (tx.isReversed) return jsonError("Reversed transaction ${tx.txCode} is locked and cannot be edited.")
        val w = state.workerById[tx.workerId] ?: return jsonError("Worker not found.")
        val afterType = TransactionType.fromValue(args.str("type").ifBlank { tx.type })
        val afterAmount = args.str("amountRupees").takeIf { it.isNotBlank() }?.let { MoneyUtil.parseRupeesToPaise(it) } ?: tx.amountPaise
        if (afterAmount <= 0L) return jsonError("Invalid positive amount.")
        val oldEffect = if (tx.txType == TransactionType.CREDIT) tx.amountPaise else -tx.amountPaise
        val newEffect = if (afterType == TransactionType.CREDIT) afterAmount else -afterAmount
        val projected = w.outstandingBalancePaise - oldEffect + newEffect

        state.pendingActions.add(
            AiPendingAction.EditTransaction(
                actionId = MoneyUtil.generateSafeId("act_edit"),
                txId = tx.id,
                txCode = tx.txCode,
                workerId = w.id,
                workerCode = w.workerCode,
                workerName = w.fullName,
                workerVillage = w.village,
                beforeType = tx.txType,
                beforeAmountPaise = tx.amountPaise,
                beforeDate = tx.date,
                beforeDescription = tx.description,
                beforePaymentMethod = tx.method,
                afterType = afterType,
                afterAmountPaise = afterAmount,
                afterDate = args.str("date").ifBlank { tx.date },
                afterTime = tx.time.ifBlank { MoneyUtil.nowTimeHHMM() },
                afterDescription = args.str("description").ifBlank { tx.description },
                afterWorkDetails = tx.workDetails,
                afterPaymentMethod = PaymentMethod.fromValue(args.str("paymentMethod").ifBlank { tx.paymentMethod }),
                afterReferenceNumber = tx.referenceNumber,
                afterNotes = args.str("notes").ifBlank { tx.notes },
                currentBalancePaise = w.outstandingBalancePaise,
                projectedBalancePaise = projected,
                baseUpdatedAtMs = tx.updatedAt?.toDate()?.time ?: 0L
            )
        )
        return jsonOk("Prepared edit confirmation card for ${tx.txCode}.")
    }

    private fun handleReverseTransaction(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val tx = state.txById[args.str("txId")] ?: return jsonError("Transaction not found.")
        if (tx.isReversed) return jsonError("Transaction ${tx.txCode} is already reversed.")
        val reason = args.str("reason").ifBlank { "Reversed by owner via Bharat AI" }
        val w = state.workerById[tx.workerId] ?: return jsonError("Worker not found.")
        val effect = if (tx.txType == TransactionType.CREDIT) tx.amountPaise else -tx.amountPaise
        state.pendingActions.add(
            AiPendingAction.ReverseTransaction(
                actionId = MoneyUtil.generateSafeId("act_rev"),
                txId = tx.id,
                txCode = tx.txCode,
                workerId = w.id,
                workerCode = w.workerCode,
                workerName = w.fullName,
                workerVillage = w.village,
                txType = tx.txType,
                txAmountPaise = tx.amountPaise,
                txDate = tx.date,
                txDescription = tx.description,
                txPaymentMethod = tx.method,
                reason = reason,
                currentBalancePaise = w.outstandingBalancePaise,
                projectedBalancePaise = w.outstandingBalancePaise - effect,
                baseUpdatedAtMs = tx.updatedAt?.toDate()?.time ?: 0L
            )
        )
        return jsonOk("Prepared reversal confirmation card for ${tx.txCode}.")
    }

    // --- C. Reports & PDF Handlers ---
    private fun handleGetBusinessSummary(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val start = args.str("startDate").ifBlank { null }
        val end = args.str("endDate").ifBlank { null }
        val label = if (start != null && end != null) "$start to $end" else "All time"
        state.periodLabel = label
        val active = state.transactions.filter { !it.isReversed && (start == null || it.date >= start) && (end == null || it.date <= end) }
        val credit = active.filter { it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise }
        val debit = active.filter { it.txType == TransactionType.DEBIT }.sumOf { it.amountPaise }
        val pay = active.filter { it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise }
        val owesBusiness = state.workers.filter { it.outstandingBalancePaise > 0L }.sumOf { it.outstandingBalancePaise }
        val businessOwes = state.workers.filter { it.outstandingBalancePaise < 0L }.sumOf { -it.outstandingBalancePaise }
        val net = state.workers.sumOf { it.outstandingBalancePaise }
        val activeWorkers = state.workers.count { it.isActive }
        val top5 = state.workers.sortedByDescending { it.outstandingBalancePaise }.take(5).map { workerSummaryJson(it) }

        return JsonObject(
            mapOf(
                "period" to JsonPrimitive(label),
                "totalWorkers" to JsonPrimitive(state.workers.size),
                "activeWorkers" to JsonPrimitive(activeWorkers),
                "inactiveWorkers" to JsonPrimitive(state.workers.size - activeWorkers),
                "transactionCount" to JsonPrimitive(active.size),
                "totalCredit" to JsonPrimitive(MoneyUtil.formatINR(credit)),
                "totalDebit" to JsonPrimitive(MoneyUtil.formatINR(debit)),
                "totalPayments" to JsonPrimitive(MoneyUtil.formatINR(pay)),
                "workersOweBusiness" to JsonPrimitive(MoneyUtil.formatINR(owesBusiness)),
                "businessOwesWorkers" to JsonPrimitive(MoneyUtil.formatINR(businessOwes)),
                "netOutstanding" to JsonPrimitive(MoneyUtil.formatINR(net)),
                "topPendingWorkers" to JsonArray(top5)
            )
        )
    }

    private fun handleGetOutstandingReport(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val filter = args.str("filter").lowercase().ifBlank { "all" }
        val limit = (args.int("limit") ?: 40).coerceIn(1, 100)
        val (monthStart, monthEnd, _) = MoneyUtil.getMonthRange(0)
        val paidThisMonthIds = state.transactions
            .filter { !it.isReversed && it.txType == TransactionType.PAYMENT && it.date in monthStart..monthEnd }
            .map { it.workerId }.toSet()

        val filtered = when (filter) {
            "pending" -> state.workers.filter { it.outstandingBalancePaise > 0L }.sortedByDescending { it.outstandingBalancePaise }
            "advance" -> state.workers.filter { it.outstandingBalancePaise < 0L }.sortedBy { it.outstandingBalancePaise }
            "zero" -> state.workers.filter { it.outstandingBalancePaise == 0L }.sortedBy { it.fullName }
            "no_payment_this_month" -> state.workers.filter { it.outstandingBalancePaise > 0L && it.id !in paidThisMonthIds }.sortedByDescending { it.outstandingBalancePaise }
            else -> state.workers.sortedByDescending { it.outstandingBalancePaise }
        }
        return JsonObject(
            mapOf(
                "filter" to JsonPrimitive(filter),
                "count" to JsonPrimitive(filtered.size),
                "totalOutstanding" to JsonPrimitive(MoneyUtil.formatINR(filtered.sumOf { it.outstandingBalancePaise })),
                "workers" to JsonArray(filtered.take(limit).map { workerSummaryJson(it) })
            )
        )
    }

    private fun handleGetVillageReport(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val vFilter = args.str("village").trim()
        val grouped = state.workers
            .filter { vFilter.isEmpty() || it.village.equals(vFilter, ignoreCase = true) }
            .groupBy { it.village.ifBlank { "Unspecified" } }
            .map { (village, list) ->
                JsonObject(
                    mapOf(
                        "village" to JsonPrimitive(village),
                        "workerCount" to JsonPrimitive(list.size),
                        "totalCredit" to JsonPrimitive(MoneyUtil.formatINR(list.sumOf { it.totalCreditPaise })),
                        "totalDebit" to JsonPrimitive(MoneyUtil.formatINR(list.sumOf { it.totalDebitPaise })),
                        "totalPayments" to JsonPrimitive(MoneyUtil.formatINR(list.sumOf { it.totalPaymentsPaise })),
                        "netOutstanding" to JsonPrimitive(MoneyUtil.formatINR(list.sumOf { it.outstandingBalancePaise }))
                    )
                )
            }
        return JsonObject(mapOf("villages" to JsonArray(grouped)))
    }

    private fun handleGetDateRangeReport(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val s1 = args.str("startDate").ifBlank { MoneyUtil.getMonthRange(0).first }
        val e1 = args.str("endDate").ifBlank { MoneyUtil.todayISO() }
        val s2 = args.str("compareStartDate")
        val e2 = args.str("compareEndDate")
        state.periodLabel = if (s2.isNotBlank() && e2.isNotBlank()) "$s1..$e1 vs $s2..$e2" else "$s1 to $e1"

        fun rangeObj(s: String, e: String): JsonObject {
            val txs = state.transactions.filter { !it.isReversed && it.date in s..e }
            return JsonObject(
                mapOf(
                    "range" to JsonPrimitive("$s to $e"),
                    "txCount" to JsonPrimitive(txs.size),
                    "credit" to JsonPrimitive(MoneyUtil.formatINR(txs.filter { it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise })),
                    "debit" to JsonPrimitive(MoneyUtil.formatINR(txs.filter { it.txType == TransactionType.DEBIT }.sumOf { it.amountPaise })),
                    "payments" to JsonPrimitive(MoneyUtil.formatINR(txs.filter { it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise }))
                )
            )
        }
        val map = mutableMapOf<String, JsonElement>("primary" to rangeObj(s1, e1))
        if (s2.isNotBlank() && e2.isNotBlank()) map["comparison"] = rangeObj(s2, e2)
        return JsonObject(map)
    }

    private fun handleGenerateWorkerStatementPdf(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val ids = (args["workerIds"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        val (defS, defE, _) = MoneyUtil.getMonthRange(0)
        val s = args.str("startDate").ifBlank { defS }
        val e = args.str("endDate").ifBlank { defE }
        var added = 0
        for (id in ids) {
            val w = state.workerById[id] ?: continue
            state.statementTargets.add(AiStatementTarget(w.id, w.workerCode, w.fullName, w.village, w.mobile, s, e))
            added++
        }
        return jsonOk("Prepared PDF statement card for $added worker(s) ($s to $e).")
    }

    private fun handleGenerateBusinessReportPdf(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val (defS, defE, _) = MoneyUtil.getMonthRange(0)
        val type = args.str("reportType").ifBlank { "summary" }
        val title = args.str("title").ifBlank { "Bharat Traders ${type.replaceFirstChar { it.uppercase() }} Report" }
        val s = args.str("startDate").ifBlank { defS }
        val e = args.str("endDate").ifBlank { defE }
        val village = args.str("villageFilter")
        state.pendingActions.add(
            AiPendingAction.GenerateBusinessReportPdf(
                actionId = MoneyUtil.generateSafeId("act_rptpdf"),
                reportType = type,
                title = title,
                startDate = s,
                endDate = e,
                villageFilter = village
            )
        )
        return jsonOk("Prepared PDF report confirmation card: $title ($s to $e).")
    }

    // --- D. Sharing Handlers ---
    private fun handlePrepareWhatsAppShare(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val w = state.workerById[args.str("workerId")] ?: return jsonError("Worker ID not found.")
        val mobile = args.str("whatsappNumber").ifBlank { w.mobile }
        val (defS, defE, _) = MoneyUtil.getMonthRange(0)
        val s = args.str("startDate").ifBlank { defS }
        val e = args.str("endDate").ifBlank { defE }
        val preview = ExportService.buildStatementShareText(state.profile, w, state.transactions, s, e)
        state.pendingActions.add(
            AiPendingAction.ShareStatement(
                actionId = MoneyUtil.generateSafeId("act_wa"),
                workerId = w.id,
                workerCode = w.workerCode,
                workerName = w.fullName,
                workerVillage = w.village,
                whatsappNumber = mobile,
                startDate = s,
                endDate = e,
                reportTitle = "${w.fullName} Statement PDF",
                previewMessage = preview
            )
        )
        return jsonOk("Prepared WhatsApp share confirmation card for ${w.fullName} (${mobile.ifBlank { "no mobile saved" }}).")
    }

    private fun handleShareGeneratedFile(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val (defS, defE, _) = MoneyUtil.getMonthRange(0)
        val title = args.str("reportTitle").ifBlank { "Outstanding Balance Report" }
        val s = args.str("startDate").ifBlank { defS }
        val e = args.str("endDate").ifBlank { defE }
        val num = args.str("whatsappNumber")
        state.pendingActions.add(
            AiPendingAction.ShareStatement(
                actionId = MoneyUtil.generateSafeId("act_shr"),
                workerId = "",
                workerCode = "ALL",
                workerName = "All Workers",
                workerVillage = "",
                whatsappNumber = num,
                startDate = s,
                endDate = e,
                reportTitle = title,
                previewMessage = "Bharat Traders — $title ($s to $e)",
                generateAllWorkersReport = true
            )
        )
        return jsonOk("Prepared share confirmation card for $title.")
    }

    // --- E. Backup & Restore Handlers ---
    private fun handleCreateBackup(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val encrypt = if (args.containsKey("encrypt")) args.bool("encrypt") else true
        val uploadToDrive = args.bool("uploadToDrive")
        state.pendingActions.add(
            AiPendingAction.CreateBackup(
                actionId = MoneyUtil.generateSafeId("act_bak"),
                encrypt = encrypt,
                uploadToDrive = uploadToDrive,
                workerCount = state.workers.size,
                txCount = state.transactions.size
            )
        )
        return jsonOk("Prepared backup confirmation card (${state.workers.size} workers, ${state.transactions.size} transactions, encrypted=$encrypt, drive=$uploadToDrive).")
    }

    private fun handleListBackups(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val limit = (args.int("limit") ?: 10).coerceIn(1, 50)
        val arr = state.backupHistory.take(limit).map { rec ->
            JsonObject(
                mapOf(
                    "fileName" to JsonPrimitive(rec.fileName),
                    "status" to JsonPrimitive(rec.status),
                    "encrypted" to JsonPrimitive(rec.encrypted),
                    "workerCount" to JsonPrimitive(rec.workerCount),
                    "transactionCount" to JsonPrimitive(rec.transactionCount),
                    "location" to JsonPrimitive(if (rec.driveFileId.isNotBlank()) "Google Drive" else "Local/SAF")
                )
            )
        }
        return JsonObject(
            mapOf(
                "historyCount" to JsonPrimitive(state.backupHistory.size),
                "hasLocalSafetySnapshot" to JsonPrimitive(state.latestSafetySnapshot?.exists() == true),
                "latestSafetyFile" to JsonPrimitive(state.latestSafetySnapshot?.name.orEmpty()),
                "backups" to JsonArray(arr)
            )
        )
    }

    private fun handleValidateBackup(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val snap = state.latestSafetySnapshot
            ?: return jsonError("No local backup snapshot found on device. Open Drive Backup to pick a backup file first.")
        val raw = runCatching { snap.readText(Charsets.UTF_8) }.getOrNull() ?: return jsonError("Could not read snapshot file.")
        val pass = args.str("passphrase").ifBlank { null }
        return when (val decoded = ExportService.decodeAndVerifyBackup(raw, state.profile.ownerId, pass)) {
            is ExportService.BackupDecodeResult.Failure -> jsonError("Validation failed: ${decoded.reason}")
            is ExportService.BackupDecodeResult.Success -> JsonObject(
                mapOf(
                    "valid" to JsonPrimitive(true),
                    "fileName" to JsonPrimitive(snap.name),
                    "schemaVersion" to JsonPrimitive(decoded.schemaVersion),
                    "workerCount" to JsonPrimitive(decoded.payload.optJSONArray("workers")?.length() ?: 0),
                    "txCount" to JsonPrimitive(decoded.payload.optJSONArray("transactions")?.length() ?: 0),
                    "warnings" to JsonArray(decoded.warnings.map { JsonPrimitive(it) })
                )
            )
        }
    }

    private fun handleRestoreBackup(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val snap = state.latestSafetySnapshot
            ?: return jsonError("No local safety snapshot found. Use Drive Backup screen to choose an external JSON file.")
        val raw = runCatching { snap.readText(Charsets.UTF_8) }.getOrNull() ?: return jsonError("Unable to read snapshot file.")
        val pass = args.str("passphrase").ifBlank { null }
        return when (val decoded = ExportService.decodeAndVerifyBackup(raw, state.profile.ownerId, pass)) {
            is ExportService.BackupDecodeResult.Failure -> jsonError("Cannot restore invalid backup: ${decoded.reason}")
            is ExportService.BackupDecodeResult.Success -> {
                val wCount = decoded.payload.optJSONArray("workers")?.length() ?: 0
                val tCount = decoded.payload.optJSONArray("transactions")?.length() ?: 0
                state.pendingActions.add(
                    AiPendingAction.RestoreBackup(
                        actionId = MoneyUtil.generateSafeId("act_rst"),
                        sourceLabel = snap.name,
                        backupJson = raw,
                        workerCount = wCount,
                        txCount = tCount,
                        schemaVersion = decoded.schemaVersion,
                        warnings = decoded.warnings
                    )
                )
                jsonOk("Validated ${snap.name} (v${decoded.schemaVersion}: $wCount workers, $tCount transactions). Prepared restore confirmation card.")
            }
        }
    }

    // --- F. Settings & Profile Handlers ---
    private fun handleGetBusinessProfile(state: AiToolExecutionState): JsonObject {
        val p = state.profile
        return JsonObject(
            mapOf(
                "businessName" to JsonPrimitive(p.businessName),
                "ownerName" to JsonPrimitive(p.ownerName),
                "mobile" to JsonPrimitive(p.mobile),
                "address" to JsonPrimitive(p.address),
                "village" to JsonPrimitive(p.village),
                "district" to JsonPrimitive(p.district),
                "state" to JsonPrimitive(p.state),
                "pinCode" to JsonPrimitive(p.pinCode),
                "currency" to JsonPrimitive(p.currency),
                "pdfFooterNote" to JsonPrimitive(p.pdfFooterNote),
                "whatsappTemplate" to JsonPrimitive(p.whatsappTemplate)
            )
        )
    }

    private fun handleUpdateBusinessProfile(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val updates = mutableMapOf<String, Any>()
        val summary = mutableListOf<String>()
        listOf(
            "businessName" to "Business Name",
            "ownerName" to "Owner Name",
            "mobile" to "Mobile",
            "address" to "Address",
            "village" to "Village",
            "district" to "District",
            "state" to "State",
            "pinCode" to "PIN Code",
            "pdfFooterNote" to "PDF Footer",
            "whatsappTemplate" to "WhatsApp Template"
        ).forEach { (key, label) ->
            val v = args.str(key)
            if (v.isNotBlank()) {
                updates[key] = v
                summary.add("$label → $v")
            }
        }
        if (updates.isEmpty()) return jsonError("No profile fields specified to update.")
        state.pendingActions.add(
            AiPendingAction.UpdateSettings(
                actionId = MoneyUtil.generateSafeId("act_prof"),
                changesSummary = summary,
                profileUpdates = updates
            )
        )
        return jsonOk("Prepared business profile update confirmation card (${summary.size} field(s)).")
    }

    private fun handleGetAppSettings(state: AiToolExecutionState): JsonObject = JsonObject(
        mapOf(
            "language" to JsonPrimitive(state.profile.language),
            "theme" to JsonPrimitive(state.profile.theme),
            "backupFrequency" to JsonPrimitive(state.profile.autoBackupFrequency),
            "note" to JsonPrimitive("Supported live settings: language (en/gu/hi), theme (light/dark), backupFrequency (off/daily/weekly). Logo upload is not currently stored in cloud profile.")
        )
    )

    private fun handleUpdateAppSettings(args: Map<String, JsonElement>, state: AiToolExecutionState): JsonObject {
        val updates = mutableMapOf<String, Any>()
        val summary = mutableListOf<String>()
        val lang = args.str("language").lowercase().takeIf { it in listOf("en", "gu", "hi") }
        val theme = args.str("theme").lowercase().takeIf { it in listOf("light", "dark") }
        val freq = args.str("backupFrequency").lowercase().takeIf { it in listOf("off", "daily", "weekly") }
        if (lang != null) {
            updates["language"] = lang
            summary.add("Language → ${lang.uppercase()}")
        }
        if (theme != null) {
            updates["theme"] = theme
            summary.add("Theme → ${theme.replaceFirstChar { it.uppercase() }}")
        }
        if (freq != null) {
            updates["autoBackupFrequency"] = freq
            summary.add("Auto-Backup Schedule → ${freq.replaceFirstChar { it.uppercase() }}")
        }
        if (summary.isEmpty()) return jsonError("Specify a valid language (en/gu/hi), theme (light/dark), or backupFrequency (off/daily/weekly).")
        state.pendingActions.add(
            AiPendingAction.UpdateSettings(
                actionId = MoneyUtil.generateSafeId("act_set"),
                changesSummary = summary,
                profileUpdates = updates,
                newLanguageCode = lang,
                newThemeValue = theme,
                newBackupFrequency = freq
            )
        )
        return jsonOk("Prepared app settings confirmation card (${summary.joinToString(", ")}).")
    }

    // --- JSON helpers ---
    private fun workerSummaryJson(w: Worker, includeExtras: Boolean = false): JsonObject {
        val map = mutableMapOf<String, JsonElement>(
            "workerId" to JsonPrimitive(w.id),
            "workerCode" to JsonPrimitive(w.workerCode),
            "fullName" to JsonPrimitive(w.fullName),
            "village" to JsonPrimitive(w.village),
            "mobile" to JsonPrimitive(w.mobile),
            "status" to JsonPrimitive(w.status),
            "openingBalance" to JsonPrimitive(MoneyUtil.formatINR(w.openingBalancePaise)),
            "totalCredit" to JsonPrimitive(MoneyUtil.formatINR(w.totalCreditPaise)),
            "totalDebit" to JsonPrimitive(MoneyUtil.formatINR(w.totalDebitPaise)),
            "totalPayments" to JsonPrimitive(MoneyUtil.formatINR(w.totalPaymentsPaise)),
            "currentBalance" to JsonPrimitive(MoneyUtil.formatINR(w.outstandingBalancePaise)),
            "balancePaise" to JsonPrimitive(w.outstandingBalancePaise)
        )
        if (includeExtras) {
            map["address"] = JsonPrimitive(w.address)
            map["district"] = JsonPrimitive(w.district)
            map["state"] = JsonPrimitive(w.state)
            map["workType"] = JsonPrimitive(w.workType)
            map["notes"] = JsonPrimitive(w.notes)
            map["transactionCount"] = JsonPrimitive(w.transactionCount)
        }
        return JsonObject(map)
    }

    private fun txSummaryJson(t: LedgerTransaction): JsonObject = JsonObject(
        mapOf(
            "txId" to JsonPrimitive(t.id),
            "txCode" to JsonPrimitive(t.txCode),
            "workerId" to JsonPrimitive(t.workerId),
            "workerName" to JsonPrimitive(t.workerName),
            "date" to JsonPrimitive(t.date),
            "time" to JsonPrimitive(t.time),
            "type" to JsonPrimitive(t.type),
            "amount" to JsonPrimitive(MoneyUtil.formatINR(t.amountPaise)),
            "amountPaise" to JsonPrimitive(t.amountPaise),
            "description" to JsonPrimitive(t.description),
            "paymentMethod" to JsonPrimitive(t.paymentMethod),
            "status" to JsonPrimitive(t.status),
            "reversalReason" to JsonPrimitive(t.reversalReason)
        )
    )

    private fun jsonOk(message: String): JsonObject = JsonObject(mapOf("status" to JsonPrimitive("ok"), "message" to JsonPrimitive(message)))
    private fun jsonError(message: String): JsonObject = JsonObject(mapOf("error" to JsonPrimitive(message)))

    private fun Map<String, JsonElement>.str(key: String): String {
        val el = this[key] ?: return ""
        if (el is JsonNull) return ""
        return (el as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" } ?: ""
    }

    private fun Map<String, JsonElement>.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull == true

    private fun Map<String, JsonElement>.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull
}
