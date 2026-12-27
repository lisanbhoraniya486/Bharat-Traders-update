package com.example.data.util

import com.example.data.model.LedgerLineWithBalance
import com.example.data.model.LedgerTotals
import com.example.data.model.LedgerTransaction
import com.example.data.model.TransactionType
import com.google.firebase.Timestamp
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.abs

object MoneyUtil {

    val IST_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val indianSymbols = DecimalFormatSymbols(Locale("en", "IN"))
    private val indianWholeFormat = DecimalFormat("#,##,##0", indianSymbols)

    /**
     * Strictly parses a rupee string (e.g. "1250", "1,250.5", "1250.50") into integer paise
     * using exact decimal arithmetic (zero binary floating-point rounding drift).
     * Returns null if invalid or more than 2 decimal places.
     */
    fun parseRupeesToPaise(raw: String): Long? {
        val cleaned = raw.trim().replace(",", "").replace("₹", "").replace(" ", "")
        if (cleaned.isEmpty()) return null
        val isNeg = cleaned.startsWith("-")
        val unsigned = cleaned.removePrefix("-").removePrefix("+")
        val regex = Regex("^\\d+(\\.\\d{1,2})?$")
        if (!regex.matches(unsigned)) return null
        return try {
            val bd = BigDecimal(unsigned).setScale(2, RoundingMode.UNNECESSARY)
            val total = bd.movePointRight(2).longValueExact()
            if (isNeg) -total else total
        } catch (_: ArithmeticException) {
            null
        }
    }

    fun paiseToEditableRupees(paise: Long): String {
        val absPaise = abs(paise)
        val rupees = absPaise / 100L
        val rem = absPaise % 100L
        return if (rem == 0L) rupees.toString()
        else "$rupees.${rem.toString().padStart(2, '0')}"
    }

    fun formatINR(paise: Long, showSign: Boolean = false, hideZeroDecimals: Boolean = false): String {
        val isNegative = paise < 0L
        val absPaise = abs(paise)
        val rupees = absPaise / 100L
        val rem = absPaise % 100L
        val formattedRupees = indianWholeFormat.format(rupees)
        val dec = if (hideZeroDecimals && rem == 0L) "" else ".${rem.toString().padStart(2, '0')}"
        val prefix = when {
            isNegative -> "-₹"
            showSign && paise > 0L -> "+₹"
            else -> "₹"
        }
        return "$prefix$formattedRupees$dec"
    }

    fun formatINRForPdf(paise: Long): String {
        val isNegative = paise < 0L
        val absPaise = abs(paise)
        val rupees = absPaise / 100L
        val rem = absPaise % 100L
        val formattedRupees = indianWholeFormat.format(rupees)
        val prefix = if (isNegative) "-Rs. " else "Rs. "
        return "$prefix$formattedRupees.${rem.toString().padStart(2, '0')}"
    }

    /**
     * Core accounting invariant:
     * Outstanding Balance = Opening + Total Credit - Total Debit - Total Payments Received
     * > 0 : Worker owes Bharat Traders (Payable by Worker)
     * < 0 : Bharat Traders owes Worker (Payable to Worker / Advance)
     * = 0 : Settled
     */
    fun computeOutstandingPaise(
        openingBalancePaise: Long,
        totalCreditPaise: Long,
        totalDebitPaise: Long,
        totalPaymentsPaise: Long
    ): Long = openingBalancePaise + totalCreditPaise - totalDebitPaise - totalPaymentsPaise

    fun computeWorkerTotals(
        openingBalancePaise: Long,
        transactions: List<LedgerTransaction>
    ): LedgerTotals {
        var credit = 0L
        var debit = 0L
        var payments = 0L
        var activeCount = 0L
        var lastDate = ""
        for (tx in transactions) {
            if (tx.isReversed) continue
            activeCount++
            when (tx.txType) {
                TransactionType.CREDIT -> credit += tx.amountPaise
                TransactionType.DEBIT -> debit += tx.amountPaise
                TransactionType.PAYMENT -> payments += tx.amountPaise
            }
            if (tx.date > lastDate) lastDate = tx.date
        }
        return LedgerTotals(
            totalCreditPaise = credit,
            totalDebitPaise = debit,
            totalPaymentsPaise = payments,
            outstandingBalancePaise = computeOutstandingPaise(openingBalancePaise, credit, debit, payments),
            activeCount = activeCount,
            lastDate = lastDate
        )
    }

    fun computeRunningBalances(
        openingBalancePaise: Long,
        transactions: List<LedgerTransaction>
    ): List<LedgerLineWithBalance> {
        val chronological = transactions.sortedWith(
            compareBy<LedgerTransaction> { it.date }.thenBy { it.time }.thenBy { it.txCode }
        )
        var running = openingBalancePaise
        val result = ArrayList<LedgerLineWithBalance>(chronological.size)
        for (tx in chronological) {
            if (!tx.isReversed) {
                running = when (tx.txType) {
                    TransactionType.CREDIT -> running + tx.amountPaise
                    TransactionType.DEBIT -> running - tx.amountPaise
                    TransactionType.PAYMENT -> running - tx.amountPaise
                }
            }
            result.add(LedgerLineWithBalance(tx = tx, runningBalancePaise = running))
        }
        return result
    }

    fun todayISO(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_TIME_ZONE }
        return sdf.format(Date(nowMs))
    }

    fun yesterdayISO(nowMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance(IST_TIME_ZONE).apply { timeInMillis = nowMs; add(Calendar.DAY_OF_YEAR, -1) }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_TIME_ZONE }.format(cal.time)
    }

    fun nowTimeHHMM(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = IST_TIME_ZONE }
        return sdf.format(Date(nowMs))
    }

    fun nowIsoOffsetIST(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'+05:30'", Locale.US).apply { timeZone = IST_TIME_ZONE }
        return sdf.format(Date(nowMs))
    }

    fun formatDateDDMMYYYY(isoDate: String?): String {
        if (isoDate.isNullOrBlank()) return "-"
        val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(isoDate.trim()) ?: return isoDate
        return "${match.groupValues[3]}-${match.groupValues[2]}-${match.groupValues[1]}"
    }

    fun getMonthRange(offsetMonths: Int = 0, nowMs: Long = System.currentTimeMillis()): Triple<String, String, String> {
        val cal = Calendar.getInstance(IST_TIME_ZONE).apply { timeInMillis = nowMs }
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.add(Calendar.MONTH, offsetMonths)
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_TIME_ZONE }
        val start = iso.format(cal.time)
        val label = SimpleDateFormat("MMMM yyyy", Locale("en", "IN")).apply { timeZone = IST_TIME_ZONE }.format(cal.time)
        cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
        val end = iso.format(cal.time)
        return Triple(start, end, label)
    }

    fun daysAgoISO(days: Int, nowMs: Long = System.currentTimeMillis()): String {
        val cal = Calendar.getInstance(IST_TIME_ZONE).apply { timeInMillis = nowMs; add(Calendar.DAY_OF_YEAR, -days) }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_TIME_ZONE }.format(cal.time)
    }

    fun formatTimestamp(ts: Timestamp?): String {
        if (ts == null) return "—"
        val sdf = SimpleDateFormat("dd-MM-yyyy, hh:mm a", Locale("en", "IN")).apply { timeZone = IST_TIME_ZONE }
        return sdf.format(ts.toDate())
    }

    fun sanitizeCsvCell(value: Any?): String {
        val str = (value ?: "").toString().replace(Regex("\\r?\\n"), " ")
        val neutralized = if (Regex("^[=+\\-@\\t\\r]").containsMatchIn(str)) "'$str" else str
        return "\"${neutralized.replace("\"", "\"\"")}\""
    }

    fun generateSafeId(prefix: String): String {
        val rnd = UUID.randomUUID().toString().replace("-", "").take(16)
        return "${prefix}_$rnd"
    }

    fun normalizeWhatsAppDigits(raw: String): String {
        val digits = raw.replace(Regex("\\D"), "")
        return if (digits.length == 10) "91$digits" else digits
    }

    fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "BT"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first()}${parts.last().first()}".uppercase()
        }
    }
}
