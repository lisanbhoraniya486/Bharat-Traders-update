package com.example.data.export

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.ApmcSale
import com.example.data.model.AppLanguage
import com.example.data.model.BusinessProfile
import com.example.data.model.Buyer
import com.example.data.model.BuyerPayment
import com.example.data.model.Farmer
import com.example.data.model.FarmerPayment
import com.example.data.model.SaleAllocation
import com.example.data.model.WeightUnit
import com.example.data.util.ApmcMath
import com.example.data.util.MoneyUtil
import java.io.File
import java.io.FileOutputStream

/**
 * Native A4 PDF generator for APMC Farmer Statements, Buyer Statements, and Sale Summaries
 * using bundled Noto Sans Gujarati / Devanagari / Manrope / Playfair fonts.
 */
object ApmcPdfGenerator {

    private const val A4_WIDTH = 595
    private const val A4_HEIGHT = 842
    private const val MARGIN = 32f

    private fun exportsDir(context: Context): File =
        File(context.cacheDir, "exports").apply { mkdirs() }

    private fun font(context: Context, lang: AppLanguage, bold: Boolean = false): Typeface {
        val base = when (lang) {
            AppLanguage.GU -> ResourcesCompat.getFont(context, R.font.noto_sans_gujarati)
            AppLanguage.HI -> ResourcesCompat.getFont(context, R.font.noto_sans_devanagari)
            AppLanguage.EN -> ResourcesCompat.getFont(context, R.font.manrope)
        } ?: Typeface.SANS_SERIF
        return if (bold) Typeface.create(base, Typeface.BOLD) else base
    }

    internal data class StatementContent(
        val fileName: String,
        val title: String,
        val partyLine: String,
        val summaryPairs: List<Pair<String, String>>,
        val rows: List<Triple<String, String, String>>
    )

    internal fun buildFarmerStatementContent(
        farmer: Farmer,
        sales: List<ApmcSale>,
        payments: List<FarmerPayment>
    ): StatementContent {
        val rows = mutableListOf<Triple<String, String, String>>()
        sales.filter { it.farmerId == farmer.id && !it.isReversed }.sortedBy { it.date }.forEach { s ->
            rows.add(
                Triple(
                    MoneyUtil.formatDateDDMMYYYY(s.date),
                    "${s.saleCode} · ${s.commodityName} (${ApmcMath.formatWeight(s.totalWeightGrams, s.unitEnum)})",
                    "+${MoneyUtil.formatINRForPdf(s.netFarmerPayablePaise)} (Comm ${MoneyUtil.formatINRForPdf(s.commissionPaise)})"
                )
            )
        }
        payments.filter { it.farmerId == farmer.id && !it.isReversed }.sortedBy { it.date }.forEach { p ->
            rows.add(
                Triple(
                    MoneyUtil.formatDateDDMMYYYY(p.date),
                    "${p.paymentCode} · Paid via ${p.accountName} (${p.paymentMethod})",
                    "-${MoneyUtil.formatINRForPdf(p.amountPaise)}"
                )
            )
        }
        return StatementContent(
            fileName = "farmer_${farmer.farmerCode}_${MoneyUtil.todayISO()}.pdf",
            title = "FARMER STATEMENT (ખેડૂત ખાતાવહી)",
            partyLine = "${farmer.fullName} (${farmer.farmerCode}) · ${farmer.village}" +
                if (farmer.mobile.isNotBlank()) " · ${farmer.mobile}" else "",
            summaryPairs = listOf(
                "Total Sold" to ApmcMath.formatWeight(farmer.totalSoldGrams, WeightUnit.KG),
                "Gross Sales" to MoneyUtil.formatINRForPdf(farmer.totalGrossSalePaise),
                "Net Payable" to MoneyUtil.formatINRForPdf(farmer.totalPayablePaise),
                "Paid" to MoneyUtil.formatINRForPdf(farmer.totalPaidPaise),
                "Balance Due" to MoneyUtil.formatINRForPdf(farmer.outstandingPayablePaise)
            ),
            rows = rows
        )
    }

    internal fun buildBuyerStatementContent(
        buyer: Buyer,
        allocations: List<SaleAllocation>,
        payments: List<BuyerPayment>
    ): StatementContent {
        val rows = mutableListOf<Triple<String, String, String>>()
        allocations.filter { it.buyerId == buyer.id && it.status != "reversed" }.sortedBy { it.date }.forEach { a ->
            rows.add(
                Triple(
                    MoneyUtil.formatDateDDMMYYYY(a.date),
                    "${a.saleCode} · ${a.commodityName} (${ApmcMath.formatWeight(a.quantityGrams, a.unitEnum)})",
                    "+${MoneyUtil.formatINRForPdf(a.grossAmountPaise)} (Due ${MoneyUtil.formatDateDDMMYYYY(a.dueDate)})"
                )
            )
        }
        payments.filter { it.buyerId == buyer.id && !it.isReversed }.sortedBy { it.date }.forEach { p ->
            rows.add(
                Triple(
                    MoneyUtil.formatDateDDMMYYYY(p.date),
                    "${p.paymentCode} · Received (${p.accountName})",
                    "-${MoneyUtil.formatINRForPdf(p.amountPaise)}"
                )
            )
        }
        return StatementContent(
            fileName = "buyer_${buyer.buyerCode}_${MoneyUtil.todayISO()}.pdf",
            title = "BUYER STATEMENT (ખરીદનાર ખાતાવહી)",
            partyLine = "${buyer.businessName} (${buyer.buyerCode}) · ${buyer.village}" +
                if (buyer.mobile.isNotBlank()) " · ${buyer.mobile}" else "",
            summaryPairs = listOf(
                "Purchased" to ApmcMath.formatWeight(buyer.totalPurchasedGrams, WeightUnit.KG),
                "Total Billed" to MoneyUtil.formatINRForPdf(buyer.totalPurchasePaise),
                "Received" to MoneyUtil.formatINRForPdf(buyer.totalReceivedPaise),
                "Receivable" to MoneyUtil.formatINRForPdf(buyer.outstandingReceivablePaise)
            ),
            rows = rows
        )
    }

    fun generateFarmerStatementPdf(
        context: Context,
        profile: BusinessProfile,
        farmer: Farmer,
        sales: List<ApmcSale>,
        payments: List<FarmerPayment>,
        lang: AppLanguage
    ): File {
        val content = buildFarmerStatementContent(farmer, sales, payments)
        return writeSimpleStatementPdf(
            context = context,
            fileName = content.fileName,
            profile = profile,
            title = content.title,
            partyLine = content.partyLine,
            summaryPairs = content.summaryPairs,
            rows = content.rows,
            lang = lang
        )
    }

    fun generateBuyerStatementPdf(
        context: Context,
        profile: BusinessProfile,
        buyer: Buyer,
        allocations: List<SaleAllocation>,
        payments: List<BuyerPayment>,
        lang: AppLanguage
    ): File {
        val content = buildBuyerStatementContent(buyer, allocations, payments)
        return writeSimpleStatementPdf(
            context = context,
            fileName = content.fileName,
            profile = profile,
            title = content.title,
            partyLine = content.partyLine,
            summaryPairs = content.summaryPairs,
            rows = content.rows,
            lang = lang
        )
    }

    private fun writeSimpleStatementPdf(
        context: Context,
        fileName: String,
        profile: BusinessProfile,
        title: String,
        partyLine: String,
        summaryPairs: List<Pair<String, String>>,
        rows: List<Triple<String, String, String>>,
        lang: AppLanguage
    ): File {
        val doc = PdfDocument()
        val bodyFont = font(context, lang, false)
        val boldFont = font(context, lang, true)
        val displayFont = ResourcesCompat.getFont(context, R.font.playfair_display) ?: Typeface.SERIF

        val forest = Color.parseColor("#0F3D2E")
        val brass = Color.parseColor("#D4AF37")
        val ink = Color.parseColor("#1C211E")
        val muted = Color.parseColor("#526058")
        val cream = Color.parseColor("#F7F6F2")

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNum).create())
        var canvas = page.canvas

        fun drawHeader() {
            val bg = Paint().apply { color = forest }
            canvas.drawRect(0f, 0f, A4_WIDTH.toFloat(), 88f, bg)
            val accent = Paint().apply { color = brass }
            canvas.drawRect(0f, 88f, A4_WIDTH.toFloat(), 92f, accent)

            val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 20f
                typeface = displayFont
            }
            canvas.drawText(profile.businessName.ifBlank { "BHARAT TRADERS" }, MARGIN, 40f, brandPaint)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = brass
                textSize = 11f
                typeface = boldFont
            }
            canvas.drawText(title, MARGIN, 62f, titlePaint)

            val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 9f
                typeface = bodyFont
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("Generated: ${MoneyUtil.formatDateDDMMYYYY(MoneyUtil.todayISO())}", A4_WIDTH - MARGIN, 40f, datePaint)
            canvas.drawText("Page $pageNum", A4_WIDTH - MARGIN, 62f, datePaint)
        }

        drawHeader()
        var y = 116f

        val partyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 11.5f; typeface = boldFont }
        canvas.drawText(partyLine, MARGIN, y, partyPaint)
        y += 20f

        // Summary box
        val boxHeight = 46f
        val boxRect = RectF(MARGIN, y, A4_WIDTH - MARGIN, y + boxHeight)
        canvas.drawRoundRect(boxRect, 6f, 6f, Paint().apply { color = cream })
        canvas.drawRoundRect(boxRect, 6f, 6f, Paint().apply { color = Color.parseColor("#E2E6E2"); style = Paint.Style.STROKE; strokeWidth = 1f })
        val colWidth = (A4_WIDTH - 2 * MARGIN) / summaryPairs.size.coerceAtLeast(1)
        val lblP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 8f; typeface = bodyFont }
        val valP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = forest; textSize = 9.5f; typeface = boldFont }
        summaryPairs.forEachIndexed { idx, (k, v) ->
            val x = MARGIN + idx * colWidth + 8f
            canvas.drawText(k, x, y + 18f, lblP)
            canvas.drawText(v, x, y + 34f, valP)
        }
        y += boxHeight + 22f

        // Table header
        canvas.drawRect(MARGIN, y - 14f, A4_WIDTH - MARGIN, y + 8f, Paint().apply { color = Color.parseColor("#E4EFEA") })
        val thP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = forest; textSize = 9f; typeface = boldFont }
        canvas.drawText("Date", MARGIN + 6f, y, thP)
        canvas.drawText("Particulars", MARGIN + 82f, y, thP)
        canvas.drawText("Amount", A4_WIDTH - MARGIN - 6f, y, thP.apply { textAlign = Paint.Align.RIGHT })
        y += 20f

        val tdDate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 8.5f; typeface = bodyFont }
        val tdDesc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 8.5f; typeface = bodyFont }
        val tdAmt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = forest; textSize = 8.5f; typeface = boldFont; textAlign = Paint.Align.RIGHT }
        val sep = Paint().apply { color = Color.parseColor("#E6EAE6"); strokeWidth = 0.8f }

        if (rows.isEmpty()) {
            canvas.drawText("No active transactions found.", MARGIN + 8f, y, tdDate)
        } else {
            for ((d, desc, amt) in rows) {
                if (y > A4_HEIGHT - 64f) {
                    doc.finishPage(page)
                    pageNum++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNum).create())
                    canvas = page.canvas
                    drawHeader()
                    y = 116f
                }
                canvas.drawText(d, MARGIN + 6f, y, tdDate)
                canvas.drawText(desc.take(54), MARGIN + 82f, y, tdDesc)
                canvas.drawText(amt.take(36), A4_WIDTH - MARGIN - 6f, y, tdAmt)
                canvas.drawLine(MARGIN, y + 6f, A4_WIDTH - MARGIN, y + 6f, sep)
                y += 20f
            }
        }

        val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 7.5f; typeface = bodyFont }
        canvas.drawText(profile.pdfFooterNote.ifBlank { "Computer-generated APMC statement." }, MARGIN, A4_HEIGHT - 24f, footPaint)

        doc.finishPage(page)
        val outFile = File(exportsDir(context), fileName)
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }
}
