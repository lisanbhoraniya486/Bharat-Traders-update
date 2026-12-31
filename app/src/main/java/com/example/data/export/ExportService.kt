package com.example.data.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.model.AppLanguage
import com.example.data.model.AuditLog
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.TransactionType
import com.example.data.model.Worker
import com.example.data.util.MoneyUtil
import com.example.data.util.Validators
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object ExportService {

    private const val A4_WIDTH = 595
    private const val A4_HEIGHT = 842
    private const val MARGIN = 34f

    private fun exportsDir(context: Context): File =
        File(context.cacheDir, "exports").apply { mkdirs() }

    private fun fontForLang(context: Context, lang: AppLanguage, bold: Boolean = false): Typeface {
        val base = when (lang) {
            AppLanguage.GU -> ResourcesCompat.getFont(context, R.font.noto_sans_gujarati)
            AppLanguage.HI -> ResourcesCompat.getFont(context, R.font.noto_sans_devanagari)
            AppLanguage.EN -> ResourcesCompat.getFont(context, R.font.manrope)
        } ?: Typeface.SANS_SERIF
        return if (bold) Typeface.create(base, Typeface.BOLD) else base
    }

    fun generateWorkerStatementPdf(
        context: Context,
        profile: BusinessProfile,
        worker: Worker,
        allTransactions: List<LedgerTransaction>,
        startDate: String,
        endDate: String,
        lang: AppLanguage
    ): File {
        val doc = PdfDocument()
        val bodyFont = fontForLang(context, lang, false)
        val boldFont = fontForLang(context, lang, true)
        val displayFont = ResourcesCompat.getFont(context, R.font.playfair_display) ?: Typeface.SERIF

        val workerTxs = allTransactions.filter { it.workerId == worker.id && !it.isReversed }
            .sortedWith(compareBy<LedgerTransaction> { it.date }.thenBy { it.time }.thenBy { it.txCode })

        val beforePeriod = workerTxs.filter { it.date < startDate }
        val openingForPeriod = worker.openingBalancePaise + beforePeriod.sumOf {
            if (it.txType == TransactionType.CREDIT) it.amountPaise else -it.amountPaise
        }
        val periodTxs = workerTxs.filter { it.date in startDate..endDate }
        val totalCredit = periodTxs.filter { it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise }
        val totalDebit = periodTxs.filter { it.txType == TransactionType.DEBIT }.sumOf { it.amountPaise }
        val totalPayments = periodTxs.filter { it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise }
        val closingPaise = MoneyUtil.computeOutstandingPaise(openingForPeriod, totalCredit, totalDebit, totalPayments)

        val forestPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F3D2E") }
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D4AF37") }
        val canvasBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F7F6F2") }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDE3DF")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val textDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1C211E")
            textSize = 9.5f
            typeface = bodyFont
        }
        val textMuted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#526058")
            textSize = 8.2f
            typeface = bodyFont
        }
        val textBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F3D2E")
            textSize = 9.5f
            typeface = boldFont
        }
        val whiteBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = displayFont
        }
        val whiteSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E6C868")
            textSize = 8.5f
            typeface = boldFont
        }

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create())
        var c = page.canvas

        fun drawHeader() {
            c.drawRect(0f, 0f, A4_WIDTH.toFloat(), 96f, forestPaint)
            c.drawRect(0f, 92f, A4_WIDTH.toFloat(), 96f, goldPaint)
            c.drawText(profile.businessName.ifBlank { "BHARAT TRADERS" }, MARGIN, 40f, whiteBold)
            c.drawText("WORKER ACCOUNT STATEMENT", MARGIN, 58f, whiteSub)
            val addr = listOf(profile.village, profile.district, profile.state, profile.mobile)
                .filter { it.isNotBlank() }.joinToString("  •  ")
            if (addr.isNotBlank()) {
                val addrPaint = Paint(whiteSub).apply { color = Color.parseColor("#D3DFD8"); typeface = bodyFont; textSize = 8f }
                c.drawText(addr, MARGIN, 76f, addrPaint)
            }
            val rightPaint = Paint(whiteSub).apply { textAlign = Paint.Align.RIGHT; color = Color.WHITE; textSize = 8.2f; typeface = bodyFont }
            c.drawText("Period: ${MoneyUtil.formatDateDDMMYYYY(startDate)} to ${MoneyUtil.formatDateDDMMYYYY(endDate)}", A4_WIDTH - MARGIN, 42f, rightPaint)
            c.drawText("Generated: ${MoneyUtil.formatDateDDMMYYYY(MoneyUtil.todayISO())}", A4_WIDTH - MARGIN, 58f, rightPaint)
            c.drawText("Page $pageNumber", A4_WIDTH - MARGIN, 76f, rightPaint)
        }

        fun drawTableHeader(yPos: Float): Float {
            c.drawRect(MARGIN, yPos, A4_WIDTH - MARGIN, yPos + 22f, forestPaint)
            val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 8f
                typeface = boldFont
            }
            c.drawText("Date", MARGIN + 6f, yPos + 14f, hp)
            c.drawText("Code", MARGIN + 68f, yPos + 14f, hp)
            c.drawText("Description", MARGIN + 124f, yPos + 14f, hp)
            hp.textAlign = Paint.Align.RIGHT
            c.drawText("Credit", A4_WIDTH - MARGIN - 150f, yPos + 14f, hp)
            c.drawText("Debit/Pay", A4_WIDTH - MARGIN - 80f, yPos + 14f, hp)
            c.drawText("Balance", A4_WIDTH - MARGIN - 6f, yPos + 14f, hp)
            return yPos + 22f
        }

        drawHeader()
        var y = 116f

        // Worker details box
        val infoRect = RectF(MARGIN, y, A4_WIDTH - MARGIN, y + 60f)
        c.drawRoundRect(infoRect, 8f, 8f, canvasBg)
        c.drawRoundRect(infoRect, 8f, 8f, borderPaint)
        c.drawText("${worker.fullName} (${worker.workerCode})", MARGIN + 12f, y + 20f, Paint(textBold).apply { textSize = 11.5f })
        c.drawText("Village: ${worker.village.ifBlank { "-" }}   •   Mobile: ${worker.mobile.ifBlank { "-" }}", MARGIN + 12f, y + 36f, textMuted)
        c.drawText("Status: ${worker.status.uppercase()}   •   Opening: ${MoneyUtil.formatINRForPdf(openingForPeriod)}", MARGIN + 12f, y + 50f, textMuted)

        val closeStatus = when {
            closingPaise > 0L -> "Payable by Worker"
            closingPaise < 0L -> "Advance / Payable to Worker"
            else -> "Settled"
        }
        val balRight = Paint(textBold).apply { textAlign = Paint.Align.RIGHT; textSize = 13f }
        c.drawText(MoneyUtil.formatINRForPdf(closingPaise), A4_WIDTH - MARGIN - 12f, y + 26f, balRight)
        c.drawText(closeStatus, A4_WIDTH - MARGIN - 12f, y + 42f, Paint(textMuted).apply { textAlign = Paint.Align.RIGHT })

        y += 74f

        // Summary KPI strip
        val boxW = (A4_WIDTH - MARGIN * 2 - 24f) / 4f
        val kpis = listOf(
            "Opening" to MoneyUtil.formatINRForPdf(openingForPeriod),
            "Total Credit" to MoneyUtil.formatINRForPdf(totalCredit),
            "Total Debit" to MoneyUtil.formatINRForPdf(totalDebit),
            "Payments" to MoneyUtil.formatINRForPdf(totalPayments)
        )
        kpis.forEachIndexed { idx, (label, value) ->
            val left = MARGIN + idx * (boxW + 8f)
            val rect = RectF(left, y, left + boxW, y + 40f)
            c.drawRoundRect(rect, 6f, 6f, borderPaint)
            c.drawText(label, left + 8f, y + 15f, textMuted)
            c.drawText(value, left + 8f, y + 31f, Paint(textBold).apply { textSize = 9.2f })
        }

        y += 56f
        y = drawTableHeader(y)

        var running = openingForPeriod
        val rowH = 22f
        if (periodTxs.isEmpty()) {
            c.drawText("No active transactions found in this period.", MARGIN + 10f, y + 18f, textMuted)
            y += 28f
        } else {
            periodTxs.forEachIndexed { idx, tx ->
                if (y + rowH > A4_HEIGHT - 64f) {
                    doc.finishPage(page)
                    pageNumber++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, pageNumber).create())
                    c = page.canvas
                    drawHeader()
                    y = 116f
                    y = drawTableHeader(y)
                }
                running = when (tx.txType) {
                    TransactionType.CREDIT -> running + tx.amountPaise
                    TransactionType.DEBIT, TransactionType.PAYMENT -> running - tx.amountPaise
                }
                if (idx % 2 == 1) {
                    c.drawRect(MARGIN, y, A4_WIDTH - MARGIN, y + rowH, canvasBg)
                }
                c.drawLine(MARGIN, y + rowH, A4_WIDTH - MARGIN, y + rowH, borderPaint)
                val ty = y + 14f
                c.drawText(MoneyUtil.formatDateDDMMYYYY(tx.date), MARGIN + 6f, ty, textDark)
                c.drawText(tx.txCode, MARGIN + 68f, ty, Paint(textMuted).apply { textSize = 7.6f })
                c.drawText(tx.description.take(26), MARGIN + 124f, ty, textDark)

                val rp = Paint(textDark).apply { textAlign = Paint.Align.RIGHT }
                if (tx.txType == TransactionType.CREDIT) {
                    rp.color = Color.parseColor("#0F6B4E")
                    c.drawText(MoneyUtil.formatINRForPdf(tx.amountPaise), A4_WIDTH - MARGIN - 150f, ty, rp)
                } else {
                    rp.color = if (tx.txType == TransactionType.DEBIT) Color.parseColor("#B45309") else Color.parseColor("#0E7490")
                    c.drawText(MoneyUtil.formatINRForPdf(tx.amountPaise), A4_WIDTH - MARGIN - 80f, ty, rp)
                }
                rp.color = Color.parseColor("#1C211E")
                rp.typeface = boldFont
                c.drawText(MoneyUtil.formatINRForPdf(running), A4_WIDTH - MARGIN - 6f, ty, rp)
                y += rowH
            }
        }

        // Closing footer note
        val footY = (A4_HEIGHT - 34f).coerceAtLeast(y + 24f)
        c.drawLine(MARGIN, footY - 14f, A4_WIDTH - MARGIN, footY - 14f, goldPaint)
        c.drawText(profile.pdfFooterNote.ifBlank { "This is a computer-generated ledger statement." }.take(95), MARGIN, footY, textMuted)
        doc.finishPage(page)

        val safeName = worker.workerCode.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(exportsDir(context), "Statement_${safeName}_${startDate}_${endDate}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun generateSummaryReportPdf(
        context: Context,
        profile: BusinessProfile,
        title: String,
        periodLabel: String,
        workers: List<Worker>,
        transactions: List<LedgerTransaction>
    ): File {
        val doc = PdfDocument()
        val bodyFont = fontForLang(context, AppLanguage.EN, false)
        val boldFont = fontForLang(context, AppLanguage.EN, true)
        val displayFont = ResourcesCompat.getFont(context, R.font.playfair_display) ?: Typeface.SERIF

        val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH, A4_HEIGHT, 1).create())
        val c = page.canvas
        c.drawRect(0f, 0f, A4_WIDTH.toFloat(), 88f, Paint().apply { color = Color.parseColor("#0F3D2E") })
        c.drawRect(0f, 84f, A4_WIDTH.toFloat(), 88f, Paint().apply { color = Color.parseColor("#D4AF37") })
        c.drawText(profile.businessName.ifBlank { "BHARAT TRADERS" }, MARGIN, 38f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 18f; typeface = displayFont })
        c.drawText("$title — $periodLabel", MARGIN, 60f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E6C868"); textSize = 10f; typeface = boldFont })

        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1C211E"); textSize = 9.2f; typeface = bodyFont }
        val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F3D2E"); textSize = 9.5f; typeface = boldFont }

        val active = transactions.filter { !it.isReversed }
        val credit = active.filter { it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise }
        val debit = active.filter { it.txType == TransactionType.DEBIT }.sumOf { it.amountPaise }
        val pay = active.filter { it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise }
        val net = workers.sumOf { it.outstandingBalancePaise }

        var y = 114f
        c.drawText("Total Credit: ${MoneyUtil.formatINRForPdf(credit)}   |   Total Debit: ${MoneyUtil.formatINRForPdf(debit)}", MARGIN, y, bold)
        y += 18f
        c.drawText("Payments Received: ${MoneyUtil.formatINRForPdf(pay)}   |   Net Outstanding: ${MoneyUtil.formatINRForPdf(net)}", MARGIN, y, bold)
        y += 28f

        workers.sortedByDescending { it.outstandingBalancePaise }.take(28).forEach { w ->
            c.drawText("${w.workerCode}  ${w.fullName.take(26)} (${w.village.take(16)})", MARGIN, y, dark)
            val rp = Paint(bold).apply { textAlign = Paint.Align.RIGHT }
            c.drawText(MoneyUtil.formatINRForPdf(w.outstandingBalancePaise), A4_WIDTH - MARGIN, y, rp)
            y += 20f
        }
        doc.finishPage(page)

        val file = File(exportsDir(context), "BharatTraders_Report_${MoneyUtil.todayISO()}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun renderFirstPdfPage(file: File, widthPx: Int = 900): Bitmap? {
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount == 0) return null
                    renderer.openPage(0).use { page ->
                        val heightPx = (widthPx.toFloat() * page.height / page.width).toInt()
                        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun buildTransactionsCsv(transactions: List<LedgerTransaction>): String {
        val sb = StringBuilder()
        sb.appendLine("Tx Code,Date,Time,Worker Code,Worker Name,Village,Type,Amount (INR),Payment Method,Status,Description,Reference,Notes")
        transactions.forEach { tx ->
            sb.appendLine(
                listOf(
                    tx.txCode,
                    MoneyUtil.formatDateDDMMYYYY(tx.date),
                    tx.time,
                    tx.workerCode,
                    tx.workerName,
                    tx.workerVillage,
                    tx.type,
                    MoneyUtil.paiseToEditableRupees(tx.amountPaise),
                    tx.paymentMethod,
                    tx.status,
                    tx.description,
                    tx.referenceNumber,
                    tx.notes
                ).joinToString(",") { MoneyUtil.sanitizeCsvCell(it) }
            )
        }
        return sb.toString()
    }

    fun buildWorkersCsv(workers: List<Worker>): String {
        val sb = StringBuilder()
        sb.appendLine("Worker Code,Full Name,Mobile,Village,Status,Opening (INR),Credit (INR),Debit (INR),Payments (INR),Outstanding (INR)")
        workers.forEach { w ->
            sb.appendLine(
                listOf(
                    w.workerCode, w.fullName, w.mobile, w.village, w.status,
                    MoneyUtil.paiseToEditableRupees(w.openingBalancePaise),
                    MoneyUtil.paiseToEditableRupees(w.totalCreditPaise),
                    MoneyUtil.paiseToEditableRupees(w.totalDebitPaise),
                    MoneyUtil.paiseToEditableRupees(w.totalPaymentsPaise),
                    MoneyUtil.paiseToEditableRupees(w.outstandingBalancePaise)
                ).joinToString(",") { MoneyUtil.sanitizeCsvCell(it) }
            )
        }
        return sb.toString()
    }

    fun writeTempFile(context: Context, name: String, content: String): File {
        val file = File(exportsDir(context), name)
        file.writeText(content, Charsets.UTF_8)
        return file
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    fun openWhatsApp(context: Context, rawMobile: String, message: String): Boolean {
        val digits = MoneyUtil.normalizeWhatsAppDigits(rawMobile)
        if (digits.length < 10) return false
        val url = "https://wa.me/$digits?text=${Uri.encode(message)}"
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    // --- Backup Security Envelope v3 (schemaVersion 3: Workers + Profile + AuditLogs + all 14 APMC collections) ---
    const val CURRENT_BACKUP_SCHEMA_VERSION = 3
    private const val KDF_ITERATIONS_V2 = 210_000

    sealed interface BackupDecodeResult {
        data class Success(
            val plainJson: String,
            val payload: JSONObject,
            val schemaVersion: Int,
            val ownerId: String,
            val warnings: List<String>
        ) : BackupDecodeResult

        data class Failure(val reason: String) : BackupDecodeResult
    }

    fun sha256Hex(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun buildBackupJsonV3(
        ownerId: String,
        profile: BusinessProfile,
        workers: List<Worker>,
        transactions: List<LedgerTransaction>,
        auditLogs: List<AuditLog>,
        apmc: ApmcBackupSnapshot = ApmcBackupSnapshot()
    ): Pair<String, String> {
        val bodyObj = JSONObject().apply {
            put("app", "Bharat Traders Hisab")
            put("schemaVersion", CURRENT_BACKUP_SCHEMA_VERSION)
            put("ownerId", ownerId)
            put("exportedAt", MoneyUtil.nowIsoOffsetIST())
            put("timezone", "Asia/Kolkata")
            put("businessProfile", JSONObject().apply {
                put("businessName", profile.businessName)
                put("ownerName", profile.ownerName)
                put("mobile", profile.mobile)
                put("address", profile.address)
                put("village", profile.village)
                put("district", profile.district)
                put("state", profile.state)
                put("pinCode", profile.pinCode)
                put("language", profile.language)
                put("theme", profile.theme)
                put("whatsappTemplate", profile.whatsappTemplate)
                put("pdfFooterNote", profile.pdfFooterNote)
            })
            put("workers", JSONArray().apply {
                workers.forEach { w ->
                    put(JSONObject().apply {
                        put("id", w.id)
                        put("ownerId", ownerId)
                        put("workerCode", w.workerCode)
                        put("fullName", w.fullName)
                        put("mobile", w.mobile)
                        put("village", w.village)
                        put("fatherOrHusbandName", w.fatherOrHusbandName)
                        put("address", w.address)
                        put("district", w.district)
                        put("state", w.state)
                        put("pinCode", w.pinCode)
                        put("joiningDate", w.joiningDate)
                        put("workType", w.workType)
                        put("notes", w.notes)
                        put("openingBalancePaise", w.openingBalancePaise)
                        put("totalCreditPaise", w.totalCreditPaise)
                        put("totalDebitPaise", w.totalDebitPaise)
                        put("totalPaymentsPaise", w.totalPaymentsPaise)
                        put("outstandingBalancePaise", w.outstandingBalancePaise)
                        put("transactionCount", w.transactionCount)
                        put("lastTransactionDate", w.lastTransactionDate)
                        put("status", w.status)
                    })
                }
            })
            put("transactions", JSONArray().apply {
                transactions.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("ownerId", ownerId)
                        put("txCode", t.txCode)
                        put("workerId", t.workerId)
                        put("workerName", t.workerName)
                        put("workerCode", t.workerCode)
                        put("workerVillage", t.workerVillage)
                        put("type", t.type)
                        put("amountPaise", t.amountPaise)
                        put("date", t.date)
                        put("time", t.time)
                        put("description", t.description)
                        put("workDetails", t.workDetails)
                        put("paymentMethod", t.paymentMethod)
                        put("referenceNumber", t.referenceNumber)
                        put("notes", t.notes)
                        put("status", t.status)
                        put("reversalReason", t.reversalReason)
                        put("clientRequestId", t.clientRequestId)
                    })
                }
            })
            put("auditLogCount", auditLogs.size)
            put("auditLogs", JSONArray().apply {
                auditLogs.take(500).forEach { log ->
                    put(JSONObject().apply {
                        put("id", log.id)
                        put("action", log.action)
                        put("entityType", log.entityType)
                        put("entityId", log.entityId)
                        put("summary", log.summary)
                        put("actorEmail", log.actorEmail)
                        put("createdAtMs", log.createdAt?.toDate()?.time ?: 0L)
                    })
                }
            })
            put("apmc", ApmcBackupCodec.encodeSnapshot(apmc))
        }
        val checksum = sha256Hex(bodyObj.toString())
        bodyObj.put("checksum", checksum)
        return bodyObj.toString(2) to checksum
    }

    /** Backwards-compatible v2 wrapper kept for existing callers and tests. */
    fun buildBackupJsonV2(
        ownerId: String,
        profile: BusinessProfile,
        workers: List<Worker>,
        transactions: List<LedgerTransaction>,
        auditLogs: List<AuditLog>
    ): Pair<String, String> = buildBackupJsonV3(ownerId, profile, workers, transactions, auditLogs, ApmcBackupSnapshot())

    /** Backwards-compatible wrapper used by existing callers. */
    fun buildBackupJson(
        profile: BusinessProfile,
        workers: List<Worker>,
        transactions: List<LedgerTransaction>,
        auditLogs: List<AuditLog>
    ): Pair<String, String> = buildBackupJsonV3(profile.ownerId, profile, workers, transactions, auditLogs)

    fun encryptAesGcmV3(
        plainText: String,
        ownerId: String,
        workerCount: Int,
        txCount: Int,
        auditCount: Int,
        apmcCounts: Map<String, Int>,
        passphrase: String
    ): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, KDF_ITERATIONS_V2, 256)
        val key = SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val ctB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        val plainChecksum = sha256Hex(plainText)
        val cipherChecksum = sha256Hex(ctB64)
        return JSONObject().apply {
            put("app", "Bharat Traders Hisab")
            put("schemaVersion", CURRENT_BACKUP_SCHEMA_VERSION)
            put("ownerId", ownerId)
            put("createdAt", MoneyUtil.nowIsoOffsetIST())
            put("encrypted", true)
            put("algorithm", "AES-256-GCM")
            put("kdf", JSONObject().apply {
                put("name", "PBKDF2WithHmacSHA256")
                put("iterations", KDF_ITERATIONS_V2)
                put("keyLengthBits", 256)
                put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            })
            put("nonce", Base64.encodeToString(nonce, Base64.NO_WRAP))
            put("integrity", JSONObject().apply {
                put("algorithm", "SHA-256")
                put("plaintextChecksum", plainChecksum)
                put("ciphertextChecksum", cipherChecksum)
            })
            put("counts", JSONObject().apply {
                put("workers", workerCount)
                put("transactions", txCount)
                put("auditLogs", auditCount)
                put("apmcTotal", apmcCounts.values.sum())
                put("apmc", JSONObject().apply {
                    apmcCounts.forEach { (k, v) -> put(k, v) }
                })
            })
            put("ciphertext", ctB64)
        }.toString(2)
    }

    fun encryptAesGcmV2(
        plainText: String,
        ownerId: String,
        workerCount: Int,
        txCount: Int,
        auditCount: Int,
        passphrase: String
    ): String = encryptAesGcmV3(plainText, ownerId, workerCount, txCount, auditCount, emptyMap(), passphrase)

    fun encryptAesGcm(plainText: String, passphrase: String): String =
        encryptAesGcmV3(plainText, ownerId = "", workerCount = 0, txCount = 0, auditCount = 0, apmcCounts = emptyMap(), passphrase = passphrase)

    fun decryptAesGcm(wrapperJson: String, passphrase: String): String {
        val obj = JSONObject(wrapperJson)
        val kdfObj = obj.optJSONObject("kdf")
        val saltB64 = kdfObj?.optString("salt")?.takeIf { it.isNotBlank() } ?: obj.getString("salt")
        val nonceB64 = obj.optString("nonce").takeIf { it.isNotBlank() } ?: obj.getString("iv")
        val iterations = kdfObj?.optInt("iterations", KDF_ITERATIONS_V2) ?: obj.optInt("iterations", 65536)
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val iv = Base64.decode(nonceB64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(obj.getString("ciphertext"), Base64.NO_WRAP)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        val key = SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    /**
     * Strictly verifies backup envelope compatibility (v1, v2, v3), ownerId, dual SHA-256 checksums,
     * and decrypts AES-256-GCM backups safely without swallowing failures.
     */
    fun decodeAndVerifyBackup(
        rawJson: String,
        expectedOwnerId: String,
        passphrase: String?
    ): BackupDecodeResult {
        val warnings = mutableListOf<String>()
        return try {
            val outer = JSONObject(rawJson)
            val schemaVersion = outer.optInt("schemaVersion", 1)
            if (schemaVersion > CURRENT_BACKUP_SCHEMA_VERSION) {
                return BackupDecodeResult.Failure("Incompatible backup version ($schemaVersion). Update Bharat Hisab before restoring.")
            }

            val outerOwner = outer.optString("ownerId")
            if (outerOwner.isNotBlank() && expectedOwnerId.isNotBlank() && outerOwner != expectedOwnerId) {
                return BackupDecodeResult.Failure("Backup ownerId does not match the signed-in Google account.")
            }

            val plain = if (outer.optBoolean("encrypted", false)) {
                if (passphrase.isNullOrBlank()) {
                    return BackupDecodeResult.Failure("Enter the backup passphrase to decrypt this file.")
                }
                val integrityObj = outer.optJSONObject("integrity")
                val expectedCtHash = integrityObj?.optString("ciphertextChecksum").orEmpty()
                if (expectedCtHash.isNotBlank()) {
                    val actualCtHash = sha256Hex(outer.optString("ciphertext"))
                    if (actualCtHash != expectedCtHash) {
                        return BackupDecodeResult.Failure("Backup ciphertext integrity check failed — file may be corrupted or truncated.")
                    }
                }
                val decrypted = decryptAesGcm(rawJson, passphrase)
                val expectedPlainHash = integrityObj?.optString("plaintextChecksum").orEmpty()
                if (expectedPlainHash.isNotBlank() && sha256Hex(decrypted) != expectedPlainHash) {
                    return BackupDecodeResult.Failure("Backup plaintext checksum mismatch after decryption.")
                }
                decrypted
            } else {
                warnings.add("Unencrypted backup file.")
                rawJson
            }

            val payload = JSONObject(plain)
            val payloadSchema = payload.optInt("schemaVersion", schemaVersion)
            if (payloadSchema > CURRENT_BACKUP_SCHEMA_VERSION) {
                return BackupDecodeResult.Failure("Incompatible inner backup schema version ($payloadSchema).")
            }
            val payloadOwner = payload.optString("ownerId", outerOwner)
            if (payloadOwner.isNotBlank() && expectedOwnerId.isNotBlank() && payloadOwner != expectedOwnerId) {
                return BackupDecodeResult.Failure("Backup ownerId does not match the signed-in Google account.")
            }
            if (!payload.has("workers") && !payload.has("transactions") && !payload.has("apmc")) {
                return BackupDecodeResult.Failure("Backup file is missing workers, transactions, and APMC data.")
            }
            val apmcObj = payload.optJSONObject("apmc")
            if (payloadSchema >= 3 && apmcObj == null) {
                warnings.add("Schema v3 backup is missing the apmc section.")
            }
            if (apmcObj != null) {
                val unknownOrBad = ApmcBackupCodec.ALL_COLLECTIONS.filter { k ->
                    apmcObj.has(k) && apmcObj.optJSONArray(k) == null
                }
                if (unknownOrBad.isNotEmpty()) {
                    return BackupDecodeResult.Failure("Corrupted APMC section(s): ${unknownOrBad.joinToString(", ")}.")
                }
            }
            val savedChecksum = payload.optString("checksum")
            if (savedChecksum.isNotBlank()) {
                val copyObj = JSONObject(plain).apply { remove("checksum") }
                if (sha256Hex(copyObj.toString()) != savedChecksum) {
                    warnings.add("Inner payload checksum differs from original snapshot.")
                }
            }
            BackupDecodeResult.Success(plain, payload, payloadSchema, payloadOwner, warnings)
        } catch (e: javax.crypto.AEADBadTagException) {
            BackupDecodeResult.Failure("Incorrect passphrase or tampered encrypted backup file.")
        } catch (e: Exception) {
            BackupDecodeResult.Failure(e.localizedMessage ?: "Unable to verify or parse backup file.")
        }
    }

    fun saveSafetySnapshot(context: Context, jsonContent: String): File {
        val dir = File(context.filesDir, "backups").apply { mkdirs() }
        val file = File(dir, "pre_restore_safety_${MoneyUtil.todayISO().replace("-", "")}.enc.json")
        file.writeText(jsonContent, Charsets.UTF_8)
        return file
    }

    fun latestSafetySnapshot(context: Context): File? {
        val dir = File(context.filesDir, "backups")
        return dir.listFiles()?.filter { it.name.startsWith("pre_restore_safety_") }
            ?.maxByOrNull { it.lastModified() }
    }

    fun buildStatementShareText(
        profile: BusinessProfile,
        worker: Worker,
        allTransactions: List<LedgerTransaction>,
        startDate: String,
        endDate: String
    ): String {
        val workerTxs = allTransactions.filter { it.workerId == worker.id && !it.isReversed }
        val opening = worker.openingBalancePaise + workerTxs.filter { it.date < startDate }.sumOf {
            if (it.txType == TransactionType.CREDIT) it.amountPaise else -it.amountPaise
        }
        val period = workerTxs.filter { it.date in startDate..endDate }
        val credit = period.filter { it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise }
        val debit = period.filter { it.txType == TransactionType.DEBIT }.sumOf { it.amountPaise }
        val payments = period.filter { it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise }
        val closing = MoneyUtil.computeOutstandingPaise(opening, credit, debit, payments)
        return Validators.renderWhatsAppMessage(
            template = profile.whatsappTemplate,
            workerName = worker.fullName,
            startDate = startDate,
            endDate = endDate,
            openingPaise = opening,
            creditPaise = credit,
            debitPaise = debit,
            paymentsPaise = payments,
            closingPaise = closing,
            businessName = profile.businessName.ifBlank { "BHARAT TRADERS" }
        )
    }
}
