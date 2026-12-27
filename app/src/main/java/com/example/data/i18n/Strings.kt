package com.example.data.i18n

import com.example.data.model.AppLanguage

const val DEFAULT_WHATSAPP_TEMPLATE = "Namaste [Worker Name],\n\nPlease find attached your Bharat Traders account statement for [Start Date] to [End Date].\n\nOpening Balance: [Opening Balance]\nTotal Credit: [Total Credit]\nTotal Debit: [Total Debit]\nPayments Received: [Payments Received]\nFinal Outstanding Balance: [Outstanding Balance]\n\nThank you,\nBHARAT TRADERS"

const val DEFAULT_WHATSAPP_TEMPLATE_GU = "નમસ્તે [Worker Name],\n\n[Start Date] થી [End Date] સુધીનું તમારું ભારત ટ્રેડર્સ ખાતાનું સ્ટેટમેન્ટ આ સાથે સામેલ છે.\n\nશરૂઆતની બાકી: [Opening Balance]\nકુલ જમા (Credit): [Total Credit]\nકુલ ઉધાર (Debit): [Total Debit]\nમળેલ ચુકવણી: [Payments Received]\nઅંતિમ બાકી રકમ: [Outstanding Balance]\n\nઆભાર,\nBHARAT TRADERS"

fun tr(lang: AppLanguage, key: String): String {
    val map = when (lang) {
        AppLanguage.EN -> stringsEn
        AppLanguage.GU -> stringsGu
        AppLanguage.HI -> stringsHi
    }
    return map[key] ?: stringsEn[key] ?: key
}
