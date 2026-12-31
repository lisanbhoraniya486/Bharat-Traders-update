package com.example.data.repository

import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.Schema

/**
 * Gemini Function Declarations for all APMC modules (Farmers, Buyers, Commodities,
 * Cash/Bank Accounts, Arrivals, Sales, Payments, Expenses, Reports & Reconciliation).
 * Read tools execute against live data; write tools ONLY stage UniversalPendingOp confirmation cards.
 */
object ApmcAiToolSchemas {

    fun allDeclarations(): List<FunctionDeclaration> = listOf(
        // --- Read-Only APMC Tools ---
        FunctionDeclaration(
            name = "get_apmc_summary",
            description = "Get live APMC mandi summary: farmer count, buyer count, farmer payable, buyer receivable, commission income, unsold stock, and overdue invoice count.",
            parameters = emptyMap()
        ),
        FunctionDeclaration(
            name = "search_farmer",
            description = "Search APMC farmers by name, village, mobile, or code. Separate from Workers.",
            parameters = mapOf("query" to Schema.string("Name, village, mobile, or farmer code.")),
            optionalParameters = listOf("query")
        ),
        FunctionDeclaration(
            name = "search_buyer",
            description = "Search APMC buyers by business name, owner name, village/city, mobile, or code.",
            parameters = mapOf("query" to Schema.string("Business name, owner, village, or code.")),
            optionalParameters = listOf("query")
        ),
        FunctionDeclaration(
            name = "search_commodity",
            description = "List/search APMC commodities with default unit and commission rule.",
            parameters = mapOf("query" to Schema.string("Optional commodity name or code.")),
            optionalParameters = listOf("query")
        ),
        FunctionDeclaration(
            name = "list_cash_bank_accounts",
            description = "List APMC Cash, Bank, and UPI accounts with current balances.",
            parameters = emptyMap()
        ),
        FunctionDeclaration(
            name = "get_unsold_stock",
            description = "List APMC arrival lots that still have remaining unsold weight.",
            parameters = mapOf("commodityQuery" to Schema.string("Optional commodity filter.")),
            optionalParameters = listOf("commodityQuery")
        ),
        FunctionDeclaration(
            name = "get_overdue_invoices",
            description = "List overdue unpaid buyer sale allocations.",
            parameters = emptyMap()
        ),
        FunctionDeclaration(
            name = "get_apmc_pnl",
            description = "Get APMC Profit & Loss (commission income, other income, expenses, net profit) and trial balance status.",
            parameters = mapOf(
                "startDate" to Schema.string("Optional YYYY-MM-DD start date."),
                "endDate" to Schema.string("Optional YYYY-MM-DD end date.")
            ),
            optionalParameters = listOf("startDate", "endDate")
        ),
        FunctionDeclaration(
            name = "run_apmc_reconciliation",
            description = "Run automated cross-module APMC reconciliation checking journals, farmer payables, buyer receivables, arrival stock, and cash/bank balances.",
            parameters = emptyMap()
        ),

        // --- Staged Write APMC Tools (Require UniversalConfirmCard approval) ---
        FunctionDeclaration(
            name = "create_farmer",
            description = "Stage a confirmation card to add a NEW APMC Farmer (separate from Workers).",
            parameters = mapOf(
                "fullName" to Schema.string("Farmer full name."),
                "village" to Schema.string("Farmer village."),
                "mobile" to Schema.string("Optional mobile number."),
                "fatherName" to Schema.string("Optional father name."),
                "notes" to Schema.string("Optional notes.")
            ),
            optionalParameters = listOf("mobile", "fatherName", "notes")
        ),
        FunctionDeclaration(
            name = "create_buyer",
            description = "Stage a confirmation card to add a NEW APMC Buyer.",
            parameters = mapOf(
                "businessName" to Schema.string("Buyer business/firm name."),
                "village" to Schema.string("Buyer village or city."),
                "ownerName" to Schema.string("Optional owner contact name."),
                "mobile" to Schema.string("Optional mobile number."),
                "gstin" to Schema.string("Optional GSTIN.")
            ),
            optionalParameters = listOf("ownerName", "mobile", "gstin")
        ),
        FunctionDeclaration(
            name = "create_commodity",
            description = "Stage a confirmation card to add a NEW APMC Commodity with default unit and commission rule.",
            parameters = mapOf(
                "name" to Schema.string("Commodity name (e.g., Cotton, Groundnut, Cumin)."),
                "defaultUnit" to Schema.enumeration(listOf("kg", "quintal", "tonne"), "Default weight unit."),
                "commissionType" to Schema.enumeration(listOf("percent", "fixed_per_unit", "fixed_per_sale"), "Commission calculation type."),
                "commissionPercent" to Schema.double("Commission percentage (e.g., 2.5) if type=percent."),
                "commissionFixedRupees" to Schema.double("Fixed commission in INR if fixed type.")
            ),
            optionalParameters = listOf("commissionPercent", "commissionFixedRupees")
        ),
        FunctionDeclaration(
            name = "create_cash_bank_account",
            description = "Stage a confirmation card to add a Cash, Bank, or UPI account.",
            parameters = mapOf(
                "name" to Schema.string("Account name (e.g., Main Cash, HDFC Current)."),
                "accountType" to Schema.enumeration(listOf("cash", "bank", "upi"), "Account type."),
                "openingBalanceRupees" to Schema.double("Opening balance in INR (default 0).")
            ),
            optionalParameters = listOf("openingBalanceRupees")
        ),
        FunctionDeclaration(
            name = "record_arrival",
            description = "Stage a confirmation card to record a farmer commodity arrival. If the farmer or commodity does not exist yet, returns MISSING_DEPENDENCY to start the safe creation workflow.",
            parameters = mapOf(
                "farmerNameOrId" to Schema.string("Farmer ID or exact/partial name."),
                "commodityNameOrId" to Schema.string("Commodity ID or name."),
                "grossWeight" to Schema.double("Gross weight numeric value."),
                "deductionWeight" to Schema.double("Deduction weight numeric value (default 0)."),
                "unit" to Schema.enumeration(listOf("kg", "quintal", "tonne"), "Weight unit."),
                "bagCount" to Schema.integer("Optional integer bag count.")
            ),
            optionalParameters = listOf("deductionWeight", "bagCount")
        ),
        FunctionDeclaration(
            name = "record_sale",
            description = "Stage ONE confirmation card to record a single-buyer or multi-buyer APMC sale from an open arrival lot. Prefer the allocations array (even for 1 buyer). Every buyer MUST have an explicit quantity and rateRupeesPerUnit — never invent rates. If any buyer or arrival is missing, returns MISSING_DEPENDENCY.",
            parameters = mapOf(
                "arrivalCodeOrId" to Schema.string("Arrival lot code/ID or commodity name with stock."),
                "allocations" to Schema.array(
                    Schema.obj(
                        properties = mapOf(
                            "buyerNameOrId" to Schema.string("Buyer ID or name."),
                            "quantity" to Schema.double("Quantity to sell to this buyer in arrival unit."),
                            "rateRupeesPerUnit" to Schema.double("Explicit sale rate in INR per unit."),
                            "dueDate" to Schema.string("Optional YYYY-MM-DD payment due date.")
                        ),
                        optionalProperties = listOf("dueDate")
                    ),
                    description = "One or more buyer allocations from the same arrival lot."
                ),
                "buyerNameOrId" to Schema.string("Optional single-buyer fallback if allocations array is omitted."),
                "quantity" to Schema.double("Optional single-buyer quantity fallback."),
                "rateRupeesPerUnit" to Schema.double("Optional single-buyer explicit rate fallback."),
                "otherDeductionsRupees" to Schema.double("Optional authorized deductions in INR."),
                "date" to Schema.string("Optional YYYY-MM-DD sale date.")
            ),
            optionalParameters = listOf("allocations", "buyerNameOrId", "quantity", "rateRupeesPerUnit", "otherDeductionsRupees", "date")
        ),
        FunctionDeclaration(
            name = "record_farmer_payment",
            description = "Stage a confirmation card to pay a farmer from a Cash/Bank/UPI account. If farmer or account is missing, returns MISSING_DEPENDENCY.",
            parameters = mapOf(
                "farmerNameOrId" to Schema.string("Farmer ID or name."),
                "accountNameOrId" to Schema.string("Cash/Bank/UPI account ID or name."),
                "amountRupees" to Schema.double("Payment amount in INR."),
                "paymentMethod" to Schema.enumeration(listOf("Cash", "UPI", "Bank Transfer", "Cheque", "Other"), "Payment method."),
                "isAdvance" to Schema.boolean("Whether this is an advance payout.")
            ),
            optionalParameters = listOf("isAdvance")
        ),
        FunctionDeclaration(
            name = "record_buyer_collection",
            description = "Stage a confirmation card to collect payment from a buyer into a Cash/Bank/UPI account. Auto-allocates FIFO to open invoices.",
            parameters = mapOf(
                "buyerNameOrId" to Schema.string("Buyer ID or name."),
                "accountNameOrId" to Schema.string("Cash/Bank/UPI account ID or name."),
                "amountRupees" to Schema.double("Collection amount in INR."),
                "paymentMethod" to Schema.enumeration(listOf("Cash", "UPI", "Bank Transfer", "Cheque", "Other"), "Payment method.")
            )
        ),
        FunctionDeclaration(
            name = "record_apmc_expense",
            description = "Stage a confirmation card to record an APMC business expense or other income.",
            parameters = mapOf(
                "kind" to Schema.enumeration(listOf("expense", "other_income"), "Expense or other_income."),
                "category" to Schema.string("Category (e.g. Hamali, Rent, Weighment)."),
                "accountNameOrId" to Schema.string("Cash/Bank/UPI account ID or name."),
                "amountRupees" to Schema.double("Amount in INR."),
                "description" to Schema.string("Short description."),
                "paymentMethod" to Schema.enumeration(listOf("Cash", "UPI", "Bank Transfer", "Cheque", "Other"), "Payment method.")
            )
        )
    )

    val toolNames: Set<String> = setOf(
        "get_apmc_summary",
        "search_farmer",
        "search_buyer",
        "search_commodity",
        "list_cash_bank_accounts",
        "get_unsold_stock",
        "get_overdue_invoices",
        "get_apmc_pnl",
        "run_apmc_reconciliation",
        "create_farmer",
        "create_buyer",
        "create_commodity",
        "create_cash_bank_account",
        "record_arrival",
        "record_sale",
        "record_farmer_payment",
        "record_buyer_collection",
        "record_apmc_expense"
    )
}
