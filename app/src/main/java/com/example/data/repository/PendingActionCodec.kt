package com.example.data.repository

import com.example.data.model.AiActionStatus
import com.example.data.model.AiPendingAction
import com.example.data.model.AiPendingAddItem
import com.example.data.model.AiStatementTarget
import com.example.data.model.PaymentMethod
import com.example.data.model.TransactionType
import com.example.data.model.WorkerDraft
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure JSON codec for ALL 13 [AiPendingAction] confirmation card types, stamping
 * `ownerId`, `createdAtMs`, and `expiresAtMs` (10-min safety TTL) so every
 * consequential Worker/Ledger/Report/Backup/Settings card persists safely across
 * restarts and enforces single-use, replay, expiry, and owner revalidation guards.
 */
object PendingActionCodec {

    const val DEFAULT_TTL_MS = 10 * 60 * 1000L

    data class PersistedActionEnvelope(
        val action: AiPendingAction,
        val ownerId: String,
        val createdAtMs: Long,
        val expiresAtMs: Long
    ) {
        fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
            action.status == AiActionStatus.PENDING && expiresAtMs > 0L && nowMs > expiresAtMs
    }

    fun validateBeforeExecute(
        actionStatus: AiActionStatus,
        expiresAtMs: Long,
        cardOwnerId: String,
        currentOwnerId: String,
        idempotencyKey: String,
        isAlreadyExecuted: (String) -> Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): String? {
        if (actionStatus != AiActionStatus.PENDING) {
            return "Confirmation card already ${actionStatus.name.lowercase()} (single-use guard)."
        }
        if (cardOwnerId.isNotBlank() && currentOwnerId.isNotBlank() && cardOwnerId != currentOwnerId) {
            return "Security check failed: confirmation card belongs to a different account."
        }
        if (expiresAtMs > 0L && nowMs > expiresAtMs) {
            return "Confirmation card expired (10-minute safety limit). Please ask again."
        }
        if (idempotencyKey.isNotBlank() && isAlreadyExecuted(idempotencyKey)) {
            return "Duplicate execution blocked (this confirmation card was already executed)."
        }
        return null
    }

    fun serialize(
        actions: List<AiPendingAction>,
        ownerId: String = "",
        createdAtMs: Long = System.currentTimeMillis(),
        ttlMs: Long = DEFAULT_TTL_MS
    ): String {
        if (actions.isEmpty()) return "[]"
        val arr = JSONArray()
        actions.forEach { act ->
            val obj = JSONObject()
                .put("actionId", act.actionId)
                .put("status", act.status.name)
                .put("error", act.error ?: "")
                .put("savedSummary", act.savedSummary ?: "")
                .put("ownerId", ownerId)
                .put("createdAtMs", createdAtMs)
                .put("expiresAtMs", createdAtMs + ttlMs)

            when (act) {
                is AiPendingAction.AddTransactions -> {
                    obj.put("opType", "AddTransactions")
                    obj.put("savedTxCodes", JSONArray(act.savedTxCodes))
                    val itemsArr = JSONArray()
                    act.items.forEach { it ->
                        itemsArr.put(
                            JSONObject()
                                .put("clientRequestId", it.clientRequestId)
                                .put("workerId", it.workerId)
                                .put("workerCode", it.workerCode)
                                .put("workerName", it.workerName)
                                .put("workerVillage", it.workerVillage)
                                .put("type", it.type.value)
                                .put("amountPaise", it.amountPaise)
                                .put("date", it.date)
                                .put("time", it.time)
                                .put("description", it.description)
                                .put("workDetails", it.workDetails)
                                .put("paymentMethod", it.paymentMethod.value)
                                .put("referenceNumber", it.referenceNumber)
                                .put("notes", it.notes)
                                .put("currentBalancePaise", it.currentBalancePaise)
                                .put("projectedBalancePaise", it.projectedBalancePaise)
                        )
                    }
                    obj.put("items", itemsArr)
                }
                is AiPendingAction.EditTransaction -> {
                    obj.put("opType", "EditTransaction")
                        .put("txId", act.txId).put("txCode", act.txCode)
                        .put("workerId", act.workerId).put("workerCode", act.workerCode)
                        .put("workerName", act.workerName).put("workerVillage", act.workerVillage)
                        .put("beforeType", act.beforeType.value).put("beforeAmountPaise", act.beforeAmountPaise)
                        .put("beforeDate", act.beforeDate).put("beforeDescription", act.beforeDescription)
                        .put("beforePaymentMethod", act.beforePaymentMethod.value)
                        .put("afterType", act.afterType.value).put("afterAmountPaise", act.afterAmountPaise)
                        .put("afterDate", act.afterDate).put("afterTime", act.afterTime)
                        .put("afterDescription", act.afterDescription).put("afterWorkDetails", act.afterWorkDetails)
                        .put("afterPaymentMethod", act.afterPaymentMethod.value)
                        .put("afterReferenceNumber", act.afterReferenceNumber).put("afterNotes", act.afterNotes)
                        .put("currentBalancePaise", act.currentBalancePaise)
                        .put("projectedBalancePaise", act.projectedBalancePaise)
                        .put("baseUpdatedAtMs", act.baseUpdatedAtMs)
                }
                is AiPendingAction.ReverseTransaction -> {
                    obj.put("opType", "ReverseTransaction")
                        .put("txId", act.txId).put("txCode", act.txCode)
                        .put("workerId", act.workerId).put("workerCode", act.workerCode)
                        .put("workerName", act.workerName).put("workerVillage", act.workerVillage)
                        .put("txType", act.txType.value).put("txAmountPaise", act.txAmountPaise)
                        .put("txDate", act.txDate).put("txDescription", act.txDescription)
                        .put("txPaymentMethod", act.txPaymentMethod.value)
                        .put("reason", act.reason)
                        .put("currentBalancePaise", act.currentBalancePaise)
                        .put("projectedBalancePaise", act.projectedBalancePaise)
                        .put("baseUpdatedAtMs", act.baseUpdatedAtMs)
                }
                is AiPendingAction.GenerateStatements -> {
                    obj.put("opType", "GenerateStatements")
                    val tArr = JSONArray()
                    act.targets.forEach { t ->
                        tArr.put(
                            JSONObject()
                                .put("workerId", t.workerId).put("workerCode", t.workerCode)
                                .put("workerName", t.workerName).put("workerVillage", t.workerVillage)
                                .put("workerMobile", t.workerMobile).put("startDate", t.startDate)
                                .put("endDate", t.endDate)
                        )
                    }
                    obj.put("targets", tArr)
                }
                is AiPendingAction.ShareStatement -> {
                    obj.put("opType", "ShareStatement")
                        .put("workerId", act.workerId).put("workerCode", act.workerCode)
                        .put("workerName", act.workerName).put("workerVillage", act.workerVillage)
                        .put("whatsappNumber", act.whatsappNumber).put("startDate", act.startDate)
                        .put("endDate", act.endDate).put("reportTitle", act.reportTitle)
                        .put("previewMessage", act.previewMessage)
                        .put("generateAllWorkersReport", act.generateAllWorkersReport)
                }
                is AiPendingAction.CreateWorker -> {
                    obj.put("opType", "CreateWorker")
                        .put("fullName", act.fullName).put("mobile", act.mobile).put("village", act.village)
                        .put("fatherOrHusbandName", act.fatherOrHusbandName).put("address", act.address)
                        .put("district", act.district).put("state", act.state).put("pinCode", act.pinCode)
                        .put("workType", act.workType).put("notes", act.notes)
                        .put("openingBalancePaise", act.openingBalancePaise)
                        .put("openingDirection", act.openingDirection)
                        .put("duplicateWarning", act.duplicateWarning)
                }
                is AiPendingAction.UpdateWorker -> {
                    val d = act.draft
                    obj.put("opType", "UpdateWorker")
                        .put("workerId", act.workerId).put("workerCode", act.workerCode)
                        .put("workerName", act.workerName)
                        .put("fieldChangesSummary", JSONArray(act.fieldChangesSummary))
                        .put("newOpeningBalancePaise", act.newOpeningBalancePaise)
                        .put("baseUpdatedAtMs", act.baseUpdatedAtMs)
                        .put(
                            "draft", JSONObject()
                                .put("id", d.id ?: "").put("fullName", d.fullName)
                                .put("mobile", d.mobile).put("village", d.village)
                                .put("fatherOrHusbandName", d.fatherOrHusbandName).put("address", d.address)
                                .put("district", d.district).put("state", d.state).put("pinCode", d.pinCode)
                                .put("workType", d.workType).put("notes", d.notes)
                                .put("openingBalance", d.openingBalance).put("openingDirection", d.openingDirection)
                        )
                }
                is AiPendingAction.ToggleWorkerStatus -> {
                    obj.put("opType", "ToggleWorkerStatus")
                        .put("workerId", act.workerId).put("workerCode", act.workerCode)
                        .put("workerName", act.workerName).put("currentStatus", act.currentStatus)
                        .put("targetStatus", act.targetStatus).put("currentBalancePaise", act.currentBalancePaise)
                }
                is AiPendingAction.DeleteWorker -> {
                    obj.put("opType", "DeleteWorker")
                        .put("workerId", act.workerId).put("workerCode", act.workerCode)
                        .put("workerName", act.workerName).put("village", act.village)
                        .put("transactionCount", act.transactionCount)
                        .put("currentBalancePaise", act.currentBalancePaise)
                        .put("fallbackToDeactivate", act.fallbackToDeactivate)
                }
                is AiPendingAction.GenerateBusinessReportPdf -> {
                    obj.put("opType", "GenerateBusinessReportPdf")
                        .put("reportType", act.reportType).put("title", act.title)
                        .put("startDate", act.startDate).put("endDate", act.endDate)
                        .put("villageFilter", act.villageFilter)
                }
                is AiPendingAction.CreateBackup -> {
                    obj.put("opType", "CreateBackup")
                        .put("encrypt", act.encrypt).put("uploadToDrive", act.uploadToDrive)
                        .put("workerCount", act.workerCount).put("txCount", act.txCount)
                }
                is AiPendingAction.RestoreBackup -> {
                    obj.put("opType", "RestoreBackup")
                        .put("sourceLabel", act.sourceLabel).put("backupJson", act.backupJson)
                        .put("workerCount", act.workerCount).put("txCount", act.txCount)
                        .put("schemaVersion", act.schemaVersion).put("warnings", JSONArray(act.warnings))
                }
                is AiPendingAction.UpdateSettings -> {
                    val pObj = JSONObject()
                    act.profileUpdates.forEach { (k, v) -> pObj.put(k, v) }
                    obj.put("opType", "UpdateSettings")
                        .put("changesSummary", JSONArray(act.changesSummary))
                        .put("profileUpdates", pObj)
                        .put("newLanguageCode", act.newLanguageCode ?: "")
                        .put("newThemeValue", act.newThemeValue ?: "")
                        .put("newBackupFrequency", act.newBackupFrequency ?: "")
                }
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun parse(raw: String?): List<AiPendingAction> = parseEnvelopes(raw).map { it.action }

    fun parseEnvelopes(raw: String?): List<PersistedActionEnvelope> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val actionId = o.optString("actionId").ifBlank { return@mapNotNull null }
                val status = runCatching { AiActionStatus.valueOf(o.optString("status", "PENDING")) }.getOrDefault(AiActionStatus.PENDING)
                val err = o.optString("error").takeIf { it.isNotBlank() }
                val sum = o.optString("savedSummary").takeIf { it.isNotBlank() }
                val ownerId = o.optString("ownerId")
                val createdAtMs = o.optLong("createdAtMs", 0L)
                val expiresAtMs = o.optLong("expiresAtMs", 0L)

                val action: AiPendingAction = when (o.optString("opType")) {
                    "AddTransactions" -> {
                        val itemsArr = o.optJSONArray("items") ?: JSONArray()
                        val items = (0 until itemsArr.length()).mapNotNull { j ->
                            val io = itemsArr.optJSONObject(j) ?: return@mapNotNull null
                            AiPendingAddItem(
                                clientRequestId = io.optString("clientRequestId"),
                                workerId = io.optString("workerId"),
                                workerCode = io.optString("workerCode"),
                                workerName = io.optString("workerName"),
                                workerVillage = io.optString("workerVillage"),
                                type = TransactionType.fromValue(io.optString("type")),
                                amountPaise = io.optLong("amountPaise"),
                                date = io.optString("date"),
                                time = io.optString("time"),
                                description = io.optString("description"),
                                workDetails = io.optString("workDetails"),
                                paymentMethod = PaymentMethod.fromValue(io.optString("paymentMethod")),
                                referenceNumber = io.optString("referenceNumber"),
                                notes = io.optString("notes"),
                                currentBalancePaise = io.optLong("currentBalancePaise"),
                                projectedBalancePaise = io.optLong("projectedBalancePaise")
                            )
                        }
                        AiPendingAction.AddTransactions(actionId, items, status, err, o.optJSONArray("savedTxCodes").toStrList(), sum)
                    }
                    "EditTransaction" -> AiPendingAction.EditTransaction(
                        actionId, o.optString("txId"), o.optString("txCode"),
                        o.optString("workerId"), o.optString("workerCode"), o.optString("workerName"), o.optString("workerVillage"),
                        TransactionType.fromValue(o.optString("beforeType")), o.optLong("beforeAmountPaise"),
                        o.optString("beforeDate"), o.optString("beforeDescription"), PaymentMethod.fromValue(o.optString("beforePaymentMethod")),
                        TransactionType.fromValue(o.optString("afterType")), o.optLong("afterAmountPaise"),
                        o.optString("afterDate"), o.optString("afterTime"), o.optString("afterDescription"), o.optString("afterWorkDetails"),
                        PaymentMethod.fromValue(o.optString("afterPaymentMethod")), o.optString("afterReferenceNumber"), o.optString("afterNotes"),
                        o.optLong("currentBalancePaise"), o.optLong("projectedBalancePaise"), o.optLong("baseUpdatedAtMs"),
                        status, err, sum
                    )
                    "ReverseTransaction" -> AiPendingAction.ReverseTransaction(
                        actionId, o.optString("txId"), o.optString("txCode"),
                        o.optString("workerId"), o.optString("workerCode"), o.optString("workerName"), o.optString("workerVillage"),
                        TransactionType.fromValue(o.optString("txType")), o.optLong("txAmountPaise"),
                        o.optString("txDate"), o.optString("txDescription"), PaymentMethod.fromValue(o.optString("txPaymentMethod")),
                        o.optString("reason"), o.optLong("currentBalancePaise"), o.optLong("projectedBalancePaise"), o.optLong("baseUpdatedAtMs"),
                        status, err, sum
                    )
                    "GenerateStatements" -> {
                        val tArr = o.optJSONArray("targets") ?: JSONArray()
                        val targets = (0 until tArr.length()).mapNotNull { j ->
                            val t = tArr.optJSONObject(j) ?: return@mapNotNull null
                            AiStatementTarget(
                                t.optString("workerId"), t.optString("workerCode"), t.optString("workerName"),
                                t.optString("workerVillage"), t.optString("workerMobile"), t.optString("startDate"), t.optString("endDate")
                            )
                        }
                        AiPendingAction.GenerateStatements(actionId, targets, status, err, sum)
                    }
                    "ShareStatement" -> AiPendingAction.ShareStatement(
                        actionId, o.optString("workerId"), o.optString("workerCode"), o.optString("workerName"),
                        o.optString("workerVillage"), o.optString("whatsappNumber"), o.optString("startDate"), o.optString("endDate"),
                        o.optString("reportTitle", "Worker Account Statement"), o.optString("previewMessage"),
                        o.optBoolean("generateAllWorkersReport", false), status, err, sum
                    )
                    "CreateWorker" -> AiPendingAction.CreateWorker(
                        actionId, o.optString("fullName"), o.optString("mobile"), o.optString("village"),
                        o.optString("fatherOrHusbandName"), o.optString("address"), o.optString("district"),
                        o.optString("state", "Gujarat"), o.optString("pinCode"), o.optString("workType"), o.optString("notes"),
                        o.optLong("openingBalancePaise"), o.optString("openingDirection", "receivable"),
                        o.optString("duplicateWarning"), status, err, sum
                    )
                    "UpdateWorker" -> {
                        val d = o.optJSONObject("draft") ?: JSONObject()
                        val draft = WorkerDraft(
                            id = d.optString("id").takeIf { it.isNotBlank() },
                            fullName = d.optString("fullName"), mobile = d.optString("mobile"), village = d.optString("village"),
                            fatherOrHusbandName = d.optString("fatherOrHusbandName"), address = d.optString("address"),
                            district = d.optString("district"), state = d.optString("state", "Gujarat"), pinCode = d.optString("pinCode"),
                            workType = d.optString("workType"), notes = d.optString("notes"),
                            openingBalance = d.optString("openingBalance"), openingDirection = d.optString("openingDirection", "receivable")
                        )
                        AiPendingAction.UpdateWorker(
                            actionId, o.optString("workerId"), o.optString("workerCode"), o.optString("workerName"),
                            o.optJSONArray("fieldChangesSummary").toStrList(), draft,
                            o.optLong("newOpeningBalancePaise"), o.optLong("baseUpdatedAtMs"), status, err, sum
                        )
                    }
                    "ToggleWorkerStatus" -> AiPendingAction.ToggleWorkerStatus(
                        actionId, o.optString("workerId"), o.optString("workerCode"), o.optString("workerName"),
                        o.optString("currentStatus"), o.optString("targetStatus"), o.optLong("currentBalancePaise"),
                        status, err, sum
                    )
                    "DeleteWorker" -> AiPendingAction.DeleteWorker(
                        actionId, o.optString("workerId"), o.optString("workerCode"), o.optString("workerName"),
                        o.optString("village"), o.optLong("transactionCount"), o.optLong("currentBalancePaise"),
                        o.optBoolean("fallbackToDeactivate", true), status, err, sum
                    )
                    "GenerateBusinessReportPdf" -> AiPendingAction.GenerateBusinessReportPdf(
                        actionId, o.optString("reportType"), o.optString("title"),
                        o.optString("startDate"), o.optString("endDate"), o.optString("villageFilter"),
                        status, err, sum
                    )
                    "CreateBackup" -> AiPendingAction.CreateBackup(
                        actionId, o.optBoolean("encrypt", true), o.optBoolean("uploadToDrive", false),
                        o.optInt("workerCount"), o.optInt("txCount"), status, err, sum
                    )
                    "RestoreBackup" -> AiPendingAction.RestoreBackup(
                        actionId, o.optString("sourceLabel"), o.optString("backupJson"),
                        o.optInt("workerCount"), o.optInt("txCount"), o.optInt("schemaVersion", 3),
                        o.optJSONArray("warnings").toStrList(), status, err, sum
                    )
                    "UpdateSettings" -> {
                        val pu = o.optJSONObject("profileUpdates") ?: JSONObject()
                        val updates = linkedMapOf<String, Any>()
                        pu.keys().forEach { k -> updates[k] = pu.get(k) }
                        AiPendingAction.UpdateSettings(
                            actionId, o.optJSONArray("changesSummary").toStrList(), updates,
                            o.optString("newLanguageCode").takeIf { it.isNotBlank() },
                            o.optString("newThemeValue").takeIf { it.isNotBlank() },
                            o.optString("newBackupFrequency").takeIf { it.isNotBlank() },
                            status, err, sum
                        )
                    }
                    else -> return@mapNotNull null
                }
                PersistedActionEnvelope(action, ownerId, createdAtMs, expiresAtMs)
            }
        }.getOrDefault(emptyList())
    }

    private fun JSONArray?.toStrList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
    }
}
