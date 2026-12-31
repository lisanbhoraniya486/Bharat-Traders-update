package com.example.data.model

import com.google.firebase.Timestamp

enum class OperatorModule(val value: String) {
    FARMERS("farmers"),
    BUYERS("buyers"),
    WORKERS("workers"),
    COMMODITIES("commodities"),
    ARRIVALS("arrivals"),
    SALES("sales"),
    FARMER_PAYMENTS("farmer_payments"),
    BUYER_COLLECTIONS("buyer_collections"),
    CASH_BANK("cash_bank"),
    EXPENSES("expenses"),
    ACCOUNTING("accounting"),
    REPORTS("reports"),
    PDF("pdf"),
    WHATSAPP("whatsapp"),
    SETTINGS("settings"),
    BACKUP("backup");

    companion object {
        fun fromValue(v: String?): OperatorModule =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: ACCOUNTING
    }
}

enum class PendingOpStatus(val value: String) {
    PENDING("pending"),
    EXECUTING("executing"),
    EXECUTED("executed"),
    CANCELLED("cancelled"),
    EXPIRED("expired"),
    STALE("stale"),
    FAILED("failed");

    companion object {
        fun fromValue(v: String?): PendingOpStatus =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: PENDING
    }
}

enum class WorkflowDependencyKind(val value: String) {
    FARMER("farmer"),
    BUYER("buyer"),
    WORKER("worker"),
    COMMODITY("commodity"),
    CASH_BANK_ACCOUNT("cash_bank_account"),
    ARRIVAL("arrival");

    companion object {
        fun fromValue(v: String?): WorkflowDependencyKind =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: FARMER

        fun requiredFieldsFor(kind: WorkflowDependencyKind): List<String> = when (kind) {
            FARMER -> listOf("full_name", "village")
            BUYER -> listOf("business_name", "village")
            WORKER -> listOf("full_name", "village")
            COMMODITY -> listOf("name", "default_unit", "commission_type", "commission_rate")
            CASH_BANK_ACCOUNT -> listOf("name", "account_type", "opening_balance")
            ARRIVAL -> listOf("farmer_id", "commodity_id", "gross_weight")
        }

        private val FIELD_LABELS = mapOf(
            "full_name" to "full name",
            "business_name" to "business name",
            "village" to "village",
            "default_unit" to "weight unit",
            "commission_type" to "commission type",
            "commission_rate" to "commission rate",
            "account_type" to "account type",
            "opening_balance" to "opening balance",
            "farmer_id" to "farmer",
            "commodity_id" to "commodity",
            "gross_weight" to "gross weight"
        )

        fun humanizeField(field: String): String =
            FIELD_LABELS[field.trim().lowercase()]
                ?: field.trim().replace('_', ' ').lowercase()

        fun humanKindLabel(kind: WorkflowDependencyKind): String = when (kind) {
            FARMER -> "farmer"
            BUYER -> "buyer"
            WORKER -> "worker"
            COMMODITY -> "commodity"
            CASH_BANK_ACCOUNT -> "cash or bank account"
            ARRIVAL -> "arrival lot"
        }

        fun formatWorkflowWarning(wf: PendingWorkflow): Pair<String, String> {
            val stepNum = wf.activeDependencyIndex + 1
            val totalSteps = wf.missingDependencies.size + 1
            val title = "Step $stepNum of $totalSteps — Missing Record"
            val activeDep = wf.missingDependencies.getOrNull(wf.activeDependencyIndex)
                ?: return title to "Add the missing record first — your request will resume automatically."
            val cleanName = activeDep.requestedName
                .trim()
                .replace("\"", "")
                .replace("'", "")
                .trim()
            val namePart = if (cleanName.isNotBlank()) " $cleanName" else ""
            val fields = activeDep.missingFields
                .map { humanizeField(it) }
                .filter { it.isNotBlank() }
                .distinct()
            val fieldsPart = if (fields.isNotEmpty()) " (${fields.joinToString(", ")})" else ""
            val body = "Add ${humanKindLabel(activeDep.kind)}$namePart$fieldsPart first — your request will resume automatically."
            return title to body
        }
    }
}

enum class AiMessageSyncStatus(val value: String) {
    SYNCED("synced"),
    PENDING("pending"),
    FAILED("failed");

    companion object {
        fun fromValue(v: String?): AiMessageSyncStatus =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: SYNCED
    }
}

data class UniversalPendingOp(
    val operationId: String,
    val idempotencyKey: String,
    val module: OperatorModule,
    val opType: String,
    val title: String,
    val summary: String,
    val affectedRecords: List<String> = emptyList(),
    val beforeValues: Map<String, String> = emptyMap(),
    val proposedValues: Map<String, String> = emptyMap(),
    val financialImpact: String = "",
    val warnings: List<String> = emptyList(),
    val validationErrors: List<String> = emptyList(),
    val expectedVersionHash: String = "",
    val expiresAtMs: Long,
    val payloadJson: String,
    val status: PendingOpStatus = PendingOpStatus.PENDING,
    val workflowId: String? = null,
    val workflowDependencyIndex: Int? = null,
    val workflowStepLabel: String? = null,
    val resultSummary: String? = null,
    val resultRef: String? = null,
    val error: String? = null
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        status == PendingOpStatus.PENDING && expiresAtMs > 0L && nowMs > expiresAtMs
}

data class PendingWorkflowDependency(
    val kind: WorkflowDependencyKind,
    val requestedName: String,
    val whyNeeded: String,
    val requiredFields: List<String>,
    val status: String = "pending", // pending | awaiting_fields | awaiting_confirm | created | skipped
    val collectedData: Map<String, String> = emptyMap(),
    val missingFields: List<String> = emptyList(),
    val argSlot: String? = null,
    val createdRecordId: String? = null,
    val createdRecordLabel: String? = null
)

data class PendingWorkflow(
    val workflowId: String,
    val originalMessage: String,
    val originalToolName: String,
    val originalArgsJson: String,
    val missingDependencies: List<PendingWorkflowDependency>,
    val activeDependencyIndex: Int = 0,
    val status: String = "awaiting_permission", // awaiting_permission | collecting_fields | awaiting_create_confirm | resuming | cancelled | completed
    val resolvedIds: Map<String, String> = emptyMap(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class OperatorRecordChoice(
    val id: String,
    val module: OperatorModule,
    val code: String,
    val title: String,
    val subtitle: String = "",
    val balanceLabel: String = "",
    val status: String = "active"
)

data class AiConversationRecord(
    val id: String,
    val ownerId: String,
    val title: String,
    val lastMessagePreview: String = "",
    val messageCount: Int = 0,
    val lastActiveAtMs: Long = 0L,
    val pendingWorkflowJson: String? = null,
    val status: String = "active",
    val hasPendingWrites: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)
