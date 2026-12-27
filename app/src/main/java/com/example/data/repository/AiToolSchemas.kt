package com.example.data.repository

import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.Schema

/**
 * Complete suite of 29 real Gemini function declarations giving Bharat AI Accountant
 * controlled access to every feature of Bharat Traders Hisab.
 *
 * Read-only tools execute immediately against live app data.
 * Mutating / external-sharing tools ONLY prepare confirmation cards — never execute writes directly.
 */
object AiToolSchemas {

    fun allDeclarations(): List<FunctionDeclaration> = listOf(
        // --- A. Worker Management (7 tools) ---
        FunctionDeclaration(
            name = "search_workers",
            description = "Search/filter/sort workers by name, partial name, village, mobile, worker ID, status (active/inactive), balance range, missing details, or duplicates.",
            parameters = mapOf(
                "query" to Schema.string("Optional name, village, mobile, or worker code query."),
                "village" to Schema.string("Optional exact village filter."),
                "status" to Schema.enumeration(listOf("active", "inactive", "all"), "Filter by worker status."),
                "minBalanceRupees" to Schema.string("Optional minimum outstanding balance filter in INR."),
                "maxBalanceRupees" to Schema.string("Optional maximum outstanding balance filter in INR."),
                "onlyZeroBalance" to Schema.boolean("If true, return only settled workers (₹0 balance)."),
                "onlyMissingDetails" to Schema.boolean("If true, find workers missing mobile or village or address."),
                "findDuplicates" to Schema.boolean("If true, identify possible duplicate workers."),
                "sortBy" to Schema.enumeration(listOf("name", "village", "balance_desc", "balance_asc", "code"), "Sort order.")
            ),
            optionalParameters = listOf("query", "village", "status", "minBalanceRupees", "maxBalanceRupees", "onlyZeroBalance", "onlyMissingDetails", "findDuplicates", "sortBy")
        ),
        FunctionDeclaration(
            name = "get_worker_details",
            description = "Get complete details and exact calculated balance for one worker by workerId.",
            parameters = mapOf("workerId" to Schema.string("Exact Firestore worker ID from search_workers."))
        ),
        FunctionDeclaration(
            name = "create_worker",
            description = "Prepare a confirmation card to add a NEW worker account. Never saves until owner taps Confirm.",
            parameters = mapOf(
                "fullName" to Schema.string("Full name of the worker."),
                "village" to Schema.string("Village name (required)."),
                "mobile" to Schema.string("Optional mobile number."),
                "fatherOrHusbandName" to Schema.string("Optional father/husband name."),
                "address" to Schema.string("Optional street address."),
                "district" to Schema.string("Optional district."),
                "state" to Schema.string("Optional state (default Gujarat)."),
                "pinCode" to Schema.string("Optional PIN code."),
                "workType" to Schema.string("Optional work type."),
                "notes" to Schema.string("Optional notes."),
                "openingBalanceRupees" to Schema.string("Optional non-negative opening balance in rupees."),
                "openingDirection" to Schema.enumeration(listOf("receivable", "payable"), "receivable = worker owes business (+), payable = business owes worker (-).")
            ),
            optionalParameters = listOf("mobile", "fatherOrHusbandName", "address", "district", "state", "pinCode", "workType", "notes", "openingBalanceRupees", "openingDirection")
        ),
        FunctionDeclaration(
            name = "update_worker",
            description = "Prepare a confirmation card to edit an existing worker's profile or opening balance.",
            parameters = mapOf(
                "workerId" to Schema.string("Exact worker ID."),
                "fullName" to Schema.string("Updated full name."),
                "mobile" to Schema.string("Updated mobile number."),
                "village" to Schema.string("Updated village."),
                "fatherOrHusbandName" to Schema.string("Updated father/husband name."),
                "address" to Schema.string("Updated address."),
                "district" to Schema.string("Updated district."),
                "state" to Schema.string("Updated state."),
                "pinCode" to Schema.string("Updated PIN code."),
                "workType" to Schema.string("Updated work type."),
                "notes" to Schema.string("Updated notes."),
                "openingBalanceRupees" to Schema.string("Updated non-negative opening balance in INR."),
                "openingDirection" to Schema.enumeration(listOf("receivable", "payable"), "Direction of opening balance.")
            ),
            optionalParameters = listOf("fullName", "mobile", "village", "fatherOrHusbandName", "address", "district", "state", "pinCode", "workType", "notes", "openingBalanceRupees", "openingDirection")
        ),
        FunctionDeclaration(
            name = "deactivate_worker",
            description = "Prepare a confirmation card to deactivate a worker account without deleting financial history.",
            parameters = mapOf("workerId" to Schema.string("Exact worker ID."))
        ),
        FunctionDeclaration(
            name = "reactivate_worker",
            description = "Prepare a confirmation card to reactivate an inactive worker account.",
            parameters = mapOf("workerId" to Schema.string("Exact worker ID."))
        ),
        FunctionDeclaration(
            name = "delete_worker_safely",
            description = "Prepare a safe deletion confirmation card. If the worker has transactions, preserves financial history by switching to deactivation.",
            parameters = mapOf("workerId" to Schema.string("Exact worker ID."))
        ),

        // --- B. Ledger Management (6 tools) ---
        FunctionDeclaration(
            name = "get_worker_ledger",
            description = "Read exact calculated balance, totals, and chronological ledger transactions for one worker.",
            parameters = mapOf(
                "workerId" to Schema.string("Exact worker ID."),
                "startDate" to Schema.string("Optional YYYY-MM-DD start date."),
                "endDate" to Schema.string("Optional YYYY-MM-DD end date."),
                "limit" to Schema.integer("Optional max recent transactions to return.")
            ),
            optionalParameters = listOf("startDate", "endDate", "limit")
        ),
        FunctionDeclaration(
            name = "search_transactions",
            description = "Search/filter transactions across the entire database by worker, type, date range, amount range, remarks, or status.",
            parameters = mapOf(
                "workerId" to Schema.string("Optional worker ID filter."),
                "type" to Schema.enumeration(listOf("CREDIT", "DEBIT", "PAYMENT", "ALL"), "Optional transaction type."),
                "startDate" to Schema.string("Optional YYYY-MM-DD start date."),
                "endDate" to Schema.string("Optional YYYY-MM-DD end date."),
                "minAmountRupees" to Schema.string("Optional minimum amount in INR."),
                "maxAmountRupees" to Schema.string("Optional maximum amount in INR."),
                "keyword" to Schema.string("Optional search keyword in description/notes/reference/code."),
                "includeReversed" to Schema.boolean("Include reversed entries."),
                "onlyUnusual" to Schema.boolean("Flag high-value or missing-description entries."),
                "limit" to Schema.integer("Max results (default 30).")
            ),
            optionalParameters = listOf("workerId", "type", "startDate", "endDate", "minAmountRupees", "maxAmountRupees", "keyword", "includeReversed", "onlyUnusual", "limit")
        ),
        FunctionDeclaration(
            name = "get_transaction_details",
            description = "Retrieve full details of a single transaction by txId or txCode.",
            parameters = mapOf("txIdentifier" to Schema.string("Transaction ID or txCode (e.g., BT-T0012)."))
        ),
        FunctionDeclaration(
            name = "add_transaction",
            description = "Prepare one or more CREDIT, DEBIT, or PAYMENT transaction confirmation cards. Never writes immediately.",
            parameters = mapOf(
                "items" to Schema.array(
                    Schema.obj(
                        properties = mapOf(
                            "workerId" to Schema.string("Exact worker ID."),
                            "type" to Schema.enumeration(listOf("CREDIT", "DEBIT", "PAYMENT"), "Transaction type."),
                            "amountRupees" to Schema.string("Exact positive decimal rupee string (e.g. '500', '1250.50')."),
                            "date" to Schema.string("YYYY-MM-DD in Asia/Kolkata IST."),
                            "description" to Schema.string("Clear description."),
                            "paymentMethod" to Schema.enumeration(listOf("Cash", "UPI", "Bank Transfer", "Other"), "Optional payment method."),
                            "referenceNumber" to Schema.string("Optional bill/UPI reference."),
                            "notes" to Schema.string("Optional notes.")
                        ),
                        optionalProperties = listOf("paymentMethod", "referenceNumber", "notes")
                    )
                )
            )
        ),
        FunctionDeclaration(
            name = "update_transaction",
            description = "Prepare a confirmation card to edit an existing ACTIVE transaction.",
            parameters = mapOf(
                "txId" to Schema.string("Exact transaction ID."),
                "type" to Schema.enumeration(listOf("CREDIT", "DEBIT", "PAYMENT"), "Updated type."),
                "amountRupees" to Schema.string("Updated positive decimal rupee string."),
                "date" to Schema.string("Updated YYYY-MM-DD."),
                "description" to Schema.string("Updated description."),
                "paymentMethod" to Schema.enumeration(listOf("Cash", "UPI", "Bank Transfer", "Other"), "Optional updated payment method."),
                "notes" to Schema.string("Optional updated notes.")
            ),
            optionalParameters = listOf("type", "amountRupees", "date", "description", "paymentMethod", "notes")
        ),
        FunctionDeclaration(
            name = "reverse_transaction",
            description = "Prepare a confirmation card to reverse/lock an existing ACTIVE transaction with an audit reason.",
            parameters = mapOf(
                "txId" to Schema.string("Exact transaction ID."),
                "reason" to Schema.string("Mandatory reversal reason.")
            )
        ),

        // --- C. Dashboard & Financial Reports (6 tools) ---
        FunctionDeclaration(
            name = "get_business_summary",
            description = "Get live dashboard totals (workers, active/inactive, total credit, debit, payments, net outstanding, who owes business vs advance).",
            parameters = mapOf(
                "startDate" to Schema.string("Optional YYYY-MM-DD start date."),
                "endDate" to Schema.string("Optional YYYY-MM-DD end date.")
            ),
            optionalParameters = listOf("startDate", "endDate")
        ),
        FunctionDeclaration(
            name = "get_outstanding_report",
            description = "Return worker-wise outstanding list split into payable by workers, payable to workers (advance), and settled (zero balance), plus workers with no payment this month.",
            parameters = mapOf(
                "filter" to Schema.enumeration(listOf("all", "pending", "advance", "zero", "no_payment_this_month"), "Report filter."),
                "limit" to Schema.integer("Max workers to return.")
            ),
            optionalParameters = listOf("filter", "limit")
        ),
        FunctionDeclaration(
            name = "get_village_report",
            description = "Aggregate worker counts, credit, debit, payments, and net outstanding grouped by village.",
            parameters = mapOf("village" to Schema.string("Optional single village filter.")),
            optionalParameters = listOf("village")
        ),
        FunctionDeclaration(
            name = "get_date_range_report",
            description = "Compute totals for a date range and optionally compare it against a second date range (e.g., November vs December).",
            parameters = mapOf(
                "startDate" to Schema.string("Primary start date YYYY-MM-DD."),
                "endDate" to Schema.string("Primary end date YYYY-MM-DD."),
                "compareStartDate" to Schema.string("Optional comparison start date YYYY-MM-DD."),
                "compareEndDate" to Schema.string("Optional comparison end date YYYY-MM-DD.")
            ),
            optionalParameters = listOf("compareStartDate", "compareEndDate")
        ),
        FunctionDeclaration(
            name = "generate_worker_statement_pdf",
            description = "Prepare a confirmation card to generate a branded A4 PDF statement for one or more workers.",
            parameters = mapOf(
                "workerIds" to Schema.array(Schema.string("Worker IDs.")),
                "startDate" to Schema.string("YYYY-MM-DD start date."),
                "endDate" to Schema.string("YYYY-MM-DD end date.")
            )
        ),
        FunctionDeclaration(
            name = "generate_business_report_pdf",
            description = "Prepare a confirmation card to generate a branded A4 summary/outstanding/village/daily/monthly PDF report.",
            parameters = mapOf(
                "reportType" to Schema.enumeration(listOf("summary", "outstanding", "village", "daily", "monthly", "custom"), "Type of report."),
                "title" to Schema.string("Report title."),
                "startDate" to Schema.string("YYYY-MM-DD start date."),
                "endDate" to Schema.string("YYYY-MM-DD end date."),
                "villageFilter" to Schema.string("Optional village filter.")
            ),
            optionalParameters = listOf("villageFilter")
        ),

        // --- D. Sharing Tools (2 tools) ---
        FunctionDeclaration(
            name = "prepare_whatsapp_share",
            description = "Prepare a confirmation card with recipient number, preview message, and date range before opening WhatsApp.",
            parameters = mapOf(
                "workerId" to Schema.string("Exact worker ID."),
                "whatsappNumber" to Schema.string("Optional override mobile number; uses saved worker mobile if omitted."),
                "startDate" to Schema.string("YYYY-MM-DD start date."),
                "endDate" to Schema.string("YYYY-MM-DD end date.")
            ),
            optionalParameters = listOf("whatsappNumber")
        ),
        FunctionDeclaration(
            name = "share_generated_file",
            description = "Prepare a confirmation card to share an all-workers outstanding or summary report via Android Sharesheet/WhatsApp.",
            parameters = mapOf(
                "reportTitle" to Schema.string("Title of the report to share."),
                "whatsappNumber" to Schema.string("Optional destination mobile number."),
                "startDate" to Schema.string("YYYY-MM-DD start date."),
                "endDate" to Schema.string("YYYY-MM-DD end date.")
            ),
            optionalParameters = listOf("whatsappNumber")
        ),

        // --- E. Backup & Restore Tools (4 tools) ---
        FunctionDeclaration(
            name = "create_backup",
            description = "Prepare a confirmation card to create an encrypted v2 backup snapshot (optionally uploading to Google Drive if connected).",
            parameters = mapOf(
                "encrypt" to Schema.boolean("Encrypt using AES-256-GCM (recommended true)."),
                "uploadToDrive" to Schema.boolean("Attempt Google Drive upload if authorized.")
            ),
            optionalParameters = listOf("encrypt", "uploadToDrive")
        ),
        FunctionDeclaration(
            name = "list_backups",
            description = "List recorded backups from backup history plus latest local pre-restore safety snapshot status.",
            parameters = mapOf("limit" to Schema.integer("Max records (default 10).")),
            optionalParameters = listOf("limit")
        ),
        FunctionDeclaration(
            name = "validate_backup",
            description = "Validate the latest local safety snapshot or confirm backup metadata before restoration.",
            parameters = mapOf("passphrase" to Schema.string("Optional passphrase if encrypted.")),
            optionalParameters = listOf("passphrase")
        ),
        FunctionDeclaration(
            name = "restore_backup",
            description = "Prepare a confirmation card to merge/restore from the latest validated local safety snapshot.",
            parameters = mapOf("passphrase" to Schema.string("Optional passphrase if encrypted.")),
            optionalParameters = listOf("passphrase")
        ),

        // --- F. Settings & Profile Tools (4 tools) ---
        FunctionDeclaration(
            name = "get_business_profile",
            description = "Read the saved Bharat Traders business profile (name, owner, mobile, address, village, district, state, PIN, PDF footer, WhatsApp template).",
            parameters = emptyMap()
        ),
        FunctionDeclaration(
            name = "update_business_profile",
            description = "Prepare a confirmation card to update saved business profile fields.",
            parameters = mapOf(
                "businessName" to Schema.string("Updated business name."),
                "ownerName" to Schema.string("Updated owner name."),
                "mobile" to Schema.string("Updated mobile number."),
                "address" to Schema.string("Updated address."),
                "village" to Schema.string("Updated village/city."),
                "district" to Schema.string("Updated district."),
                "state" to Schema.string("Updated state."),
                "pinCode" to Schema.string("Updated PIN code."),
                "pdfFooterNote" to Schema.string("Updated PDF footer note."),
                "whatsappTemplate" to Schema.string("Updated WhatsApp statement template.")
            ),
            optionalParameters = listOf("businessName", "ownerName", "mobile", "address", "village", "district", "state", "pinCode", "pdfFooterNote", "whatsappTemplate")
        ),
        FunctionDeclaration(
            name = "get_app_settings",
            description = "Read current app preferences (language, theme, backup schedule).",
            parameters = emptyMap()
        ),
        FunctionDeclaration(
            name = "update_app_settings",
            description = "Prepare a confirmation card to change supported app preferences (language EN/GU/HI, theme light/dark, backup schedule off/daily/weekly).",
            parameters = mapOf(
                "language" to Schema.enumeration(listOf("en", "gu", "hi"), "App language code."),
                "theme" to Schema.enumeration(listOf("light", "dark"), "App theme."),
                "backupFrequency" to Schema.enumeration(listOf("off", "daily", "weekly"), "Automatic Drive backup schedule.")
            ),
            optionalParameters = listOf("language", "theme", "backupFrequency")
        )
    )
}
