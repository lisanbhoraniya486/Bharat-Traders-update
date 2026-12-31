package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AppLanguage(val code: String, val displayName: String, val shortLabel: String, val speechLocale: String) {
    EN("en", "English", "EN", "en-IN"),
    GU("gu", "ગુજરાતી", "ગુજ", "gu-IN"),
    HI("hi", "हिन्दी", "हि", "hi-IN");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EN
    }
}

enum class AppTheme(val value: String) {
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromValue(value: String?): AppTheme =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: LIGHT
    }
}

enum class TransactionType(val value: String) {
    CREDIT("CREDIT"),
    DEBIT("DEBIT"),
    PAYMENT("PAYMENT");

    companion object {
        fun fromValue(value: String?): TransactionType =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: CREDIT
    }
}

enum class PaymentMethod(val value: String) {
    NONE(""),
    CASH("Cash"),
    UPI("UPI"),
    BANK_TRANSFER("Bank Transfer"),
    OTHER("Other");

    companion object {
        fun fromValue(value: String?): PaymentMethod =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: NONE
    }
}

enum class WorkerStatus(val value: String) {
    ACTIVE("active"),
    INACTIVE("inactive");

    companion object {
        fun fromValue(value: String?): WorkerStatus =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: ACTIVE
    }
}

enum class TransactionStatus(val value: String) {
    ACTIVE("active"),
    REVERSED("reversed");

    companion object {
        fun fromValue(value: String?): TransactionStatus =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: ACTIVE
    }
}

enum class BackupFrequency(val value: String) {
    OFF("off"),
    ONCE("once"),
    DAILY("daily"),
    WEEKLY("weekly"),
    WEEKEND("weekend");

    companion object {
        fun fromValue(value: String?): BackupFrequency =
            entries.firstOrNull { it.value.equals(value, ignoreCase = true) } ?: OFF
    }
}

enum class NavTab {
    DASHBOARD,
    WORKERS,
    WORKER_LEDGER,
    TRANSACTIONS,
    APMC,
    REPORTS,
    BACKUP,
    AI,
    SETTINGS
}

@Keep
@IgnoreExtraProperties
data class BusinessProfile(
    val ownerId: String = "",
    val ownerEmail: String = "",
    val ownerName: String = "",
    val businessName: String = "BHARAT TRADERS",
    val mobile: String = "",
    val address: String = "",
    val village: String = "",
    val district: String = "",
    val state: String = "Gujarat",
    val pinCode: String = "",
    val currency: String = "INR",
    val dateFormat: String = "DD-MM-YYYY",
    val language: String = "en",
    val theme: String = "light",
    val pdfFooterNote: String = "This is a computer-generated ledger statement from Bharat Traders.",
    val whatsappTemplate: String = "Namaste [Worker Name],\n\nPlease find attached your [Business Name] account statement for [Start Date] to [End Date].\n\nOpening Balance: [Opening Balance]\nTotal Credit: [Total Credit]\nTotal Debit: [Total Debit]\nPayments Received: [Payments Received]\nFinal Outstanding Balance: [Outstanding Balance]\n\nThank you,\n[Business Name]",
    val nextWorkerNumber: Long = 1L,
    val nextTxNumber: Long = 1L,
    val autoBackupFrequency: String = "off",
    val backupDays: String = "0",
    val driveBackupFileId: String = "",
    val driveFolderId: String = "",
    val lastBackupAt: String = "",
    val lastBackupFileName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Worker(
    val id: String = "",
    val ownerId: String = "",
    val workerCode: String = "",
    val fullName: String = "",
    val mobile: String = "",
    val village: String = "",
    val fatherOrHusbandName: String = "",
    val address: String = "",
    val district: String = "",
    val state: String = "",
    val pinCode: String = "",
    val joiningDate: String = "",
    val workType: String = "",
    val notes: String = "",
    val openingBalancePaise: Long = 0L,
    val totalCreditPaise: Long = 0L,
    val totalDebitPaise: Long = 0L,
    val totalPaymentsPaise: Long = 0L,
    val outstandingBalancePaise: Long = 0L,
    val transactionCount: Long = 0L,
    val lastTransactionDate: String = "",
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val workerStatus: WorkerStatus get() = WorkerStatus.fromValue(status)
    val isActive: Boolean get() = workerStatus == WorkerStatus.ACTIVE
}

@Keep
@IgnoreExtraProperties
data class LedgerTransaction(
    val id: String = "",
    val ownerId: String = "",
    val txCode: String = "",
    val workerId: String = "",
    val workerName: String = "",
    val workerCode: String = "",
    val workerVillage: String = "",
    val type: String = "CREDIT",
    val amountPaise: Long = 0L,
    val date: String = "",
    val time: String = "",
    val description: String = "",
    val workDetails: String = "",
    val paymentMethod: String = "",
    val referenceNumber: String = "",
    val notes: String = "",
    val status: String = "active",
    val reversalReason: String = "",
    val clientRequestId: String = "",
    val createdBy: String = "",
    val updatedBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val txType: TransactionType get() = TransactionType.fromValue(type)
    val txStatus: TransactionStatus get() = TransactionStatus.fromValue(status)
    val method: PaymentMethod get() = PaymentMethod.fromValue(paymentMethod)
    val isReversed: Boolean get() = txStatus == TransactionStatus.REVERSED
}

@Keep
@IgnoreExtraProperties
data class AuditLog(
    val id: String = "",
    val ownerId: String = "",
    val action: String = "",
    val entityType: String = "transaction",
    val entityId: String = "",
    val summary: String = "",
    val previousSnapshot: String = "",
    val newSnapshot: String = "",
    val actorUid: String = "",
    val actorEmail: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BackupRecord(
    val id: String = "",
    val ownerId: String = "",
    val fileName: String = "",
    val driveFileId: String = "",
    val driveFolderId: String = "",
    val format: String = "json",
    val encrypted: Boolean = false,
    val workerCount: Long = 0L,
    val transactionCount: Long = 0L,
    val checksum: String = "",
    val status: String = "success",
    val errorMessage: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class SyncStatus(val value: String) {
    PENDING_SYNC("PENDING_SYNC"),
    SYNCING("SYNCING"),
    SYNCED("SYNCED"),
    CONFLICT("CONFLICT"),
    FAILED("FAILED");

    companion object {
        fun fromValue(v: String?): SyncStatus =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: PENDING_SYNC
    }
}

enum class QueueOperationType(val value: String) {
    CREATE_TX("CREATE_TX"),
    EDIT_TX("EDIT_TX"),
    REVERSE_TX("REVERSE_TX");

    companion object {
        fun fromValue(v: String?): QueueOperationType =
            entries.firstOrNull { it.value.equals(v, ignoreCase = true) } ?: CREATE_TX
    }
}

data class WorkerDraft(
    val id: String? = null,
    val fullName: String = "",
    val mobile: String = "",
    val village: String = "",
    val fatherOrHusbandName: String = "",
    val address: String = "",
    val district: String = "",
    val state: String = "Gujarat",
    val pinCode: String = "",
    val joiningDate: String = "",
    val workType: String = "",
    val notes: String = "",
    val openingBalance: String = "",
    val openingDirection: String = "receivable" // "receivable" (+), "payable" (-)
)

data class TxDraft(
    val workerId: String = "",
    val date: String = "",
    val time: String = "",
    val type: TransactionType = TransactionType.CREDIT,
    val amount: String = "",
    val description: String = "",
    val workDetails: String = "",
    val paymentMethod: PaymentMethod = PaymentMethod.CASH,
    val referenceNumber: String = "",
    val notes: String = "",
    val clientRequestId: String = ""
)

data class ToastItem(
    val id: String,
    val type: ToastType,
    val message: String
)

enum class ToastType { SUCCESS, WARNING, ERROR, INFO }

sealed interface DataUiState<out T> {
    data object Loading : DataUiState<Nothing>
    data class Success<T>(val data: T) : DataUiState<T>
    data class Error(val message: String) : DataUiState<Nothing>
}

// --- AI Accountant Action Models ---
enum class AiActionStatus { PENDING, SAVED, CANCELLED, FAILED }

data class AiWorkerChoice(
    val workerId: String,
    val workerCode: String,
    val fullName: String,
    val village: String,
    val mobile: String,
    val status: WorkerStatus,
    val currentBalancePaise: Long
)

data class AiPendingAddItem(
    val clientRequestId: String,
    val workerId: String,
    val workerCode: String,
    val workerName: String,
    val workerVillage: String,
    val type: TransactionType,
    val amountPaise: Long,
    val date: String,
    val time: String,
    val description: String,
    val workDetails: String,
    val paymentMethod: PaymentMethod,
    val referenceNumber: String,
    val notes: String,
    val currentBalancePaise: Long,
    val projectedBalancePaise: Long
)

sealed interface AiPendingAction {
    val actionId: String
    val status: AiActionStatus
    val error: String?
    val savedSummary: String?

    data class AddTransactions(
        override val actionId: String,
        val items: List<AiPendingAddItem>,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        val savedTxCodes: List<String> = emptyList(),
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class EditTransaction(
        override val actionId: String,
        val txId: String,
        val txCode: String,
        val workerId: String,
        val workerCode: String,
        val workerName: String,
        val workerVillage: String,
        val beforeType: TransactionType,
        val beforeAmountPaise: Long,
        val beforeDate: String,
        val beforeDescription: String,
        val beforePaymentMethod: PaymentMethod,
        val afterType: TransactionType,
        val afterAmountPaise: Long,
        val afterDate: String,
        val afterTime: String,
        val afterDescription: String,
        val afterWorkDetails: String,
        val afterPaymentMethod: PaymentMethod,
        val afterReferenceNumber: String,
        val afterNotes: String,
        val currentBalancePaise: Long,
        val projectedBalancePaise: Long,
        val baseUpdatedAtMs: Long = 0L,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class ReverseTransaction(
        override val actionId: String,
        val txId: String,
        val txCode: String,
        val workerId: String,
        val workerCode: String,
        val workerName: String,
        val workerVillage: String,
        val txType: TransactionType,
        val txAmountPaise: Long,
        val txDate: String,
        val txDescription: String,
        val txPaymentMethod: PaymentMethod,
        val reason: String,
        val currentBalancePaise: Long,
        val projectedBalancePaise: Long,
        val baseUpdatedAtMs: Long = 0L,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class GenerateStatements(
        override val actionId: String,
        val targets: List<AiStatementTarget>,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class ShareStatement(
        override val actionId: String,
        val workerId: String,
        val workerCode: String,
        val workerName: String,
        val workerVillage: String,
        val whatsappNumber: String,
        val startDate: String,
        val endDate: String,
        val reportTitle: String = "Worker Account Statement",
        val previewMessage: String = "",
        val generateAllWorkersReport: Boolean = false,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class CreateWorker(
        override val actionId: String,
        val fullName: String,
        val mobile: String,
        val village: String,
        val fatherOrHusbandName: String = "",
        val address: String = "",
        val district: String = "",
        val state: String = "Gujarat",
        val pinCode: String = "",
        val workType: String = "",
        val notes: String = "",
        val openingBalancePaise: Long = 0L,
        val openingDirection: String = "receivable",
        val duplicateWarning: String = "",
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class UpdateWorker(
        override val actionId: String,
        val workerId: String,
        val workerCode: String,
        val workerName: String,
        val fieldChangesSummary: List<String>,
        val draft: WorkerDraft,
        val newOpeningBalancePaise: Long,
        val baseUpdatedAtMs: Long = 0L,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class ToggleWorkerStatus(
        override val actionId: String,
        val workerId: String,
        val workerCode: String,
        val workerName: String,
        val currentStatus: String,
        val targetStatus: String,
        val currentBalancePaise: Long,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class DeleteWorker(
        override val actionId: String,
        val workerId: String,
        val workerCode: String,
        val workerName: String,
        val village: String,
        val transactionCount: Long,
        val currentBalancePaise: Long,
        val fallbackToDeactivate: Boolean,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class GenerateBusinessReportPdf(
        override val actionId: String,
        val reportType: String,
        val title: String,
        val startDate: String,
        val endDate: String,
        val villageFilter: String = "",
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class CreateBackup(
        override val actionId: String,
        val encrypt: Boolean,
        val uploadToDrive: Boolean,
        val workerCount: Int,
        val txCount: Int,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class RestoreBackup(
        override val actionId: String,
        val sourceLabel: String,
        val backupJson: String,
        val workerCount: Int,
        val txCount: Int,
        val schemaVersion: Int,
        val warnings: List<String> = emptyList(),
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction

    data class UpdateSettings(
        override val actionId: String,
        val changesSummary: List<String>,
        val profileUpdates: Map<String, Any>,
        val newLanguageCode: String? = null,
        val newThemeValue: String? = null,
        val newBackupFrequency: String? = null,
        override val status: AiActionStatus = AiActionStatus.PENDING,
        override val error: String? = null,
        override val savedSummary: String? = null
    ) : AiPendingAction
}

data class AiStatementTarget(
    val workerId: String,
    val workerCode: String,
    val workerName: String,
    val workerVillage: String,
    val workerMobile: String,
    val startDate: String,
    val endDate: String
)

data class AiMessage(
    val id: String,
    val isUser: Boolean,
    val content: String,
    val dataPeriod: String? = null,
    val timestamp: String,
    val isError: Boolean = false,
    val toolTrace: List<String> = emptyList(),
    val workerChoices: List<AiWorkerChoice> = emptyList(),
    val pendingActions: List<AiPendingAction> = emptyList(),
    val choicePrompt: String? = null,
    val conversationId: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val syncStatus: AiMessageSyncStatus = AiMessageSyncStatus.SYNCED,
    val recordChoices: List<OperatorRecordChoice> = emptyList(),
    val universalOps: List<UniversalPendingOp> = emptyList()
)

data class LedgerTotals(
    val totalCreditPaise: Long,
    val totalDebitPaise: Long,
    val totalPaymentsPaise: Long,
    val outstandingBalancePaise: Long,
    val activeCount: Long,
    val lastDate: String
)

data class LedgerLineWithBalance(
    val tx: LedgerTransaction,
    val runningBalancePaise: Long
)

data class PdfPreviewRequest(
    val worker: Worker,
    val startDate: String,
    val endDate: String,
    val label: String
)

data class IntegrityReport(
    val checkedWorkers: Int,
    val mismatchCount: Int,
    val fixedCount: Int
)

data class AiTurnResult(
    val reply: String,
    val dataPeriod: String,
    val toolTrace: List<String>,
    val workerChoices: List<AiWorkerChoice>,
    val choicePrompt: String?,
    val pendingActions: List<AiPendingAction>,
    val recordChoices: List<OperatorRecordChoice> = emptyList(),
    val universalOps: List<UniversalPendingOp> = emptyList(),
    val missingWorkflowProposal: PendingWorkflow? = null
)

