package com.example.data.util

import com.example.data.model.TxDraft
import com.example.data.model.Worker
import com.example.data.model.WorkerDraft

data class WorkerValidationResult(
    val valid: Boolean,
    val errors: List<String>,
    val openingBalancePaise: Long
)

data class TxValidationResult(
    val valid: Boolean,
    val errors: List<String>,
    val amountPaise: Long
)

object Validators {
    const val MAX_BUSINESS_NAME = 120
    const val MAX_OWNER_NAME = 120
    const val MAX_MOBILE = 20
    const val MAX_ADDRESS = 240
    const val MAX_VILLAGE = 100
    const val MAX_DISTRICT = 80
    const val MAX_STATE = 80
    const val MAX_PIN = 12
    const val MAX_FULL_NAME = 120
    const val MAX_FATHER_NAME = 120
    const val MAX_WORK_TYPE = 80
    const val MAX_WORKER_NOTES = 600
    const val MAX_DESCRIPTION = 240
    const val MAX_WORK_DETAILS = 300
    const val MAX_REF_NUMBER = 80
    const val MAX_TX_NOTES = 500
    const val MAX_REVERSAL_REASON = 240
    const val MAX_WHATSAPP_TEMPLATE = 600
    const val MAX_PDF_FOOTER = 240

    fun isValidMobile(raw: String): Boolean {
        val digits = raw.replace(Regex("\\D"), "")
        return digits.length in 7..15
    }

    fun validateWorkerDraft(draft: WorkerDraft): WorkerValidationResult {
        val errors = mutableListOf<String>()
        val name = draft.fullName.trim()
        val mobile = draft.mobile.trim()
        val village = draft.village.trim()

        if (name.isEmpty()) errors.add("Worker full name is required.")
        if (name.length > MAX_FULL_NAME) errors.add("Full name must be under $MAX_FULL_NAME characters.")
        if (mobile.isNotEmpty() && !isValidMobile(mobile)) errors.add("Enter a valid mobile number (7–15 digits).")
        if (village.isEmpty()) errors.add("Village is required.")
        if (village.length > MAX_VILLAGE) errors.add("Village must be under $MAX_VILLAGE characters.")
        if (draft.pinCode.trim().isNotEmpty() && !Regex("^\\d{4,10}$").matches(draft.pinCode.trim())) {
            errors.add("PIN code should contain digits only.")
        }

        var openingBalancePaise = 0L
        if (draft.openingBalance.trim().isNotEmpty()) {
            val parsed = MoneyUtil.parseRupeesToPaise(draft.openingBalance)
            if (parsed == null || parsed < 0L) {
                errors.add("Opening balance must be a valid non-negative rupee amount (max 2 decimals).")
            } else {
                openingBalancePaise = if (draft.openingDirection == "payable") -parsed else parsed
            }
        }
        return WorkerValidationResult(errors.isEmpty(), errors, openingBalancePaise)
    }

    fun findDuplicateWorkers(
        draft: WorkerDraft,
        existingWorkers: List<Worker>,
        excludeId: String? = null
    ): List<Worker> {
        val normMobile = draft.mobile.replace(Regex("\\D"), "")
        val normName = draft.fullName.trim().lowercase()
        val normVillage = draft.village.trim().lowercase()
        return existingWorkers.filter { w ->
            if (excludeId != null && w.id == excludeId) return@filter false
            val wMobile = w.mobile.replace(Regex("\\D"), "")
            val sameMobile = normMobile.length >= 7 && wMobile == normMobile
            val sameIdentity = normName.isNotEmpty() && normVillage.isNotEmpty() &&
                w.fullName.trim().lowercase() == normName &&
                w.village.trim().lowercase() == normVillage
            sameMobile || sameIdentity
        }
    }

    fun validateTxDraft(draft: TxDraft): TxValidationResult {
        val errors = mutableListOf<String>()
        if (draft.workerId.trim().isEmpty()) errors.add("Please select a worker.")
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(draft.date)) errors.add("Enter a valid transaction date.")
        val parsed = MoneyUtil.parseRupeesToPaise(draft.amount)
        if (parsed == null || parsed <= 0L) {
            errors.add("Amount must be greater than ₹0.00 (up to 2 decimal places).")
        } else if (parsed > 99_999_999_999L) {
            errors.add("Amount exceeds the maximum supported single transaction limit.")
        }
        val desc = draft.description.trim()
        if (desc.isEmpty()) errors.add("Description is required.")
        if (desc.length > MAX_DESCRIPTION) errors.add("Description must be under $MAX_DESCRIPTION characters.")
        if (draft.workDetails.length > MAX_WORK_DETAILS) errors.add("Work details must be under $MAX_WORK_DETAILS characters.")
        if (draft.referenceNumber.length > MAX_REF_NUMBER) errors.add("Reference number must be under $MAX_REF_NUMBER characters.")
        if (draft.notes.length > MAX_TX_NOTES) errors.add("Notes must be under $MAX_TX_NOTES characters.")
        return TxValidationResult(errors.isEmpty(), errors, parsed ?: 0L)
    }

    fun clip(value: String?, max: Int): String = (value ?: "").trim().take(max)

    fun renderWhatsAppMessage(
        template: String,
        workerName: String,
        startDate: String,
        endDate: String,
        openingPaise: Long,
        creditPaise: Long,
        debitPaise: Long,
        paymentsPaise: Long,
        closingPaise: Long,
        businessName: String
    ): String {
        val safeTemplate = template.ifBlank {
            "Namaste [Worker Name],\n\nPlease find attached your $businessName account statement for [Start Date] to [End Date].\n\nOpening Balance: [Opening Balance]\nTotal Credit: [Total Credit]\nTotal Debit: [Total Debit]\nPayments Received: [Payments Received]\nFinal Outstanding Balance: [Outstanding Balance]\n\nThank you,\n$businessName"
        }
        return safeTemplate
            .replace("[Business Name]", businessName)
            .replace("{business}", businessName)
            .replace("[Worker Name]", workerName)
            .replace("{name}", workerName)
            .replace("[Start Date]", MoneyUtil.formatDateDDMMYYYY(startDate))
            .replace("[End Date]", MoneyUtil.formatDateDDMMYYYY(endDate))
            .replace("{period}", "${MoneyUtil.formatDateDDMMYYYY(startDate)} to ${MoneyUtil.formatDateDDMMYYYY(endDate)}")
            .replace("[Opening Balance]", MoneyUtil.formatINR(openingPaise))
            .replace("[Total Credit]", MoneyUtil.formatINR(creditPaise))
            .replace("[Total Debit]", MoneyUtil.formatINR(debitPaise))
            .replace("[Payments Received]", MoneyUtil.formatINR(paymentsPaise))
            .replace("[Outstanding Balance]", MoneyUtil.formatINR(closingPaise))
            .replace("{balance}", MoneyUtil.formatINR(closingPaise))
    }
}
