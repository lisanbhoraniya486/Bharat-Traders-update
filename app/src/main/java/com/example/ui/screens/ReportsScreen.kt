package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.export.ExportService
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.TransactionType
import com.example.data.model.Worker
import com.example.data.util.MoneyUtil
import com.example.ui.components.BalanceText
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricCard
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette

private enum class DatePreset { TODAY, LAST_7, THIS_MONTH, LAST_MONTH, ALL_TIME }
private enum class ReportTab { CREDIT, DEBIT, PAYMENTS, OUTSTANDING }

@Composable
fun ReportsScreen(
    profile: BusinessProfile,
    workers: List<Worker>,
    transactions: List<LedgerTransaction>,
    lang: AppLanguage,
    onSelectWorker: (String) -> Unit
) {
    val palette = LocalBrandPalette.current
    val context = LocalContext.current
    var preset by remember { mutableStateOf(DatePreset.THIS_MONTH) }
    var tab by remember { mutableStateOf(ReportTab.OUTSTANDING) }

    val (startDate, endDate, periodLabel) = remember(preset) {
        val today = MoneyUtil.todayISO()
        when (preset) {
            DatePreset.TODAY -> Triple(today, today, tr(lang, "today"))
            DatePreset.LAST_7 -> Triple(MoneyUtil.daysAgoISO(6), today, tr(lang, "last7Days"))
            DatePreset.THIS_MONTH -> MoneyUtil.getMonthRange(0)
            DatePreset.LAST_MONTH -> MoneyUtil.getMonthRange(-1)
            DatePreset.ALL_TIME -> Triple("2000-01-01", "2099-12-31", tr(lang, "allTime"))
        }
    }

    val activePeriodTxs = remember(transactions, startDate, endDate) {
        transactions.filter { !it.isReversed && it.date in startDate..endDate }
    }
    val creditTotal = remember(activePeriodTxs) { activePeriodTxs.filter { it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise } }
    val debitTotal = remember(activePeriodTxs) { activePeriodTxs.filter { it.txType == TransactionType.DEBIT }.sumOf { it.amountPaise } }
    val paymentsTotal = remember(activePeriodTxs) { activePeriodTxs.filter { it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise } }
    val netOutstanding = remember(workers) { workers.sumOf { it.outstandingBalancePaise } }

    val topPending = remember(workers) {
        workers.filter { it.outstandingBalancePaise > 0L }.sortedByDescending { it.outstandingBalancePaise }.take(6)
    }

    val monthlySeries = remember(transactions) {
        val allActive = transactions.filter { !it.isReversed }
        (-5..0).map { offset ->
            val (s, e, lbl) = MoneyUtil.getMonthRange(offset)
            val mTxs = allActive.filter { it.date in s..e }
            Triple(
                lbl.take(3),
                mTxs.filter { it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise },
                mTxs.filter { it.txType == TransactionType.DEBIT || it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise }
            )
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(tr(lang, "reports"), style = MaterialTheme.typography.headlineMedium, color = palette.ink)
                    Text(periodLabel, style = MaterialTheme.typography.bodySmall, color = palette.muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val csv = if (tab == ReportTab.OUTSTANDING) ExportService.buildWorkersCsv(workers)
                            else ExportService.buildTransactionsCsv(activePeriodTxs)
                            val f = ExportService.writeTempFile(context, "BharatTraders_${tab.name}_${MoneyUtil.todayISO()}.csv", csv)
                            ExportService.shareFile(context, f, "text/csv", tr(lang, "exportCsv"))
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("reports_export_csv")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("CSV")
                    }
                    Button(
                        onClick = {
                            val pdf = ExportService.generateSummaryReportPdf(
                                context = context,
                                profile = profile,
                                title = tr(lang, "reports"),
                                periodLabel = periodLabel,
                                workers = workers,
                                transactions = activePeriodTxs
                            )
                            ExportService.shareFile(context, pdf, "application/pdf", tr(lang, "exportPdf"))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("reports_export_pdf")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("PDF")
                    }
                }
            }
        }

        // Date Range Presets
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val itemsList = listOf(
                    DatePreset.TODAY to tr(lang, "today"),
                    DatePreset.LAST_7 to tr(lang, "last7Days"),
                    DatePreset.THIS_MONTH to "This Month",
                    DatePreset.LAST_MONTH to tr(lang, "lastMonth"),
                    DatePreset.ALL_TIME to tr(lang, "allTime")
                )
                items(itemsList) { (p, lbl) ->
                    FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(lbl) })
                }
            }
        }

        // KPI Summary Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricCard(tr(lang, "creditLabel"), MoneyUtil.formatINR(creditTotal, hideZeroDecimals = true), Icons.Rounded.ArrowUpward, palette.credit, palette.creditBg, modifier = Modifier.weight(1f))
                    MetricCard(tr(lang, "debitLabel"), MoneyUtil.formatINR(debitTotal, hideZeroDecimals = true), Icons.Rounded.ArrowDownward, palette.debit, palette.debitBg, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricCard(tr(lang, "paymentsReceived"), MoneyUtil.formatINR(paymentsTotal, hideZeroDecimals = true), Icons.Rounded.Payments, palette.payment, palette.paymentBg, modifier = Modifier.weight(1f))
                    MetricCard(tr(lang, "outstandingINR"), MoneyUtil.formatINR(netOutstanding, hideZeroDecimals = true), Icons.Rounded.BarChart, palette.forestPrimary, palette.forestSoft, modifier = Modifier.weight(1f))
                }
            }
        }

        // Chart 1: Highest Outstanding Workers (Native Compose Canvas Horizontal Bars)
        if (topPending.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(tr(lang, "highestOutstandingChart"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
                        val maxVal = topPending.maxOf { it.outstandingBalancePaise }.coerceAtLeast(1L)
                        topPending.forEach { w ->
                            val frac = (w.outstandingBalancePaise.toFloat() / maxVal.toFloat()).coerceIn(0.04f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text("${w.fullName} (${w.village})", style = MaterialTheme.typography.bodySmall, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(MoneyUtil.formatINR(w.outstandingBalancePaise, hideZeroDecimals = true), fontFamily = IbmPlexMonoFamily, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = palette.debit)
                                }
                                val barColor = palette.forestPrimary
                                val trackColor = palette.border
                                Canvas(modifier = Modifier.fillMaxWidth().height(9.dp)) {
                                    drawRoundRect(trackColor, cornerRadius = CornerRadius(6f, 6f), size = size)
                                    drawRoundRect(barColor, cornerRadius = CornerRadius(6f, 6f), size = Size(size.width * frac, size.height))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Chart 2: Monthly Credit vs Debit/Payments (Grouped Bars)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(tr(lang, "monthlyCreditDebit"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LegendDot(palette.credit, tr(lang, "creditLabel"))
                            LegendDot(palette.debit, tr(lang, "debitLabel"))
                        }
                    }
                    val maxMonthly = monthlySeries.maxOf { maxOf(it.second, it.third) }.coerceAtLeast(1L)
                    val creditCol = palette.credit
                    val debitCol = palette.debit
                    Canvas(modifier = Modifier.fillMaxWidth().height(130.dp)) {
                        val slot = size.width / monthlySeries.size.coerceAtLeast(1)
                        val barW = (slot * 0.28f).coerceAtMost(28f)
                        monthlySeries.forEachIndexed { idx, (_, c, d) ->
                            val cx = slot * idx + slot / 2f
                            val ch = (c.toFloat() / maxMonthly.toFloat()) * (size.height - 12f)
                            val dh = (d.toFloat() / maxMonthly.toFloat()) * (size.height - 12f)
                            drawRoundRect(creditCol, Offset(cx - barW - 2f, size.height - ch), Size(barW, ch.coerceAtLeast(4f)), CornerRadius(6f, 6f))
                            drawRoundRect(debitCol, Offset(cx + 2f, size.height - dh), Size(barW, dh.coerceAtLeast(4f)), CornerRadius(6f, 6f))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.SpaceAround, modifier = Modifier.fillMaxWidth()) {
                        monthlySeries.forEach { (lbl, _, _) ->
                            Text(lbl, fontFamily = IbmPlexMonoFamily, fontSize = 11.sp, color = palette.subtle)
                        }
                    }
                }
            }
        }

        // Chart 3: Payments Trend Line
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr(lang, "paymentsTrend"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
                    val payCol = palette.payment
                    val maxPay = monthlySeries.maxOf { it.third }.coerceAtLeast(1L)
                    Canvas(modifier = Modifier.fillMaxWidth().height(90.dp)) {
                        if (monthlySeries.size > 1) {
                            val path = Path()
                            val step = size.width / (monthlySeries.size - 1)
                            monthlySeries.forEachIndexed { idx, (_, _, d) ->
                                val x = step * idx
                                val y = size.height - ((d.toFloat() / maxPay.toFloat()) * (size.height - 16f)) - 8f
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                drawCircle(payCol, radius = 5f, center = Offset(x, y))
                            }
                            drawPath(path, payCol, style = Stroke(width = 4f))
                        }
                    }
                }
            }
        }

        // Report Breakdown Tabs
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = tab == ReportTab.OUTSTANDING, onClick = { tab = ReportTab.OUTSTANDING }, label = { Text(tr(lang, "outstandingINR")) }) }
                item { FilterChip(selected = tab == ReportTab.CREDIT, onClick = { tab = ReportTab.CREDIT }, label = { Text(tr(lang, "creditReportTitle")) }) }
                item { FilterChip(selected = tab == ReportTab.DEBIT, onClick = { tab = ReportTab.DEBIT }, label = { Text(tr(lang, "debitReportTitle")) }) }
                item { FilterChip(selected = tab == ReportTab.PAYMENTS, onClick = { tab = ReportTab.PAYMENTS }, label = { Text(tr(lang, "paymentsReportTitle")) }) }
            }
        }

        if (tab == ReportTab.OUTSTANDING) {
            if (workers.isEmpty()) {
                item { EmptyStateCard(Icons.Rounded.BarChart, tr(lang, "noReportRecords"), periodLabel) }
            } else {
                items(workers.sortedByDescending { it.outstandingBalancePaise }, key = { "rep_w_${it.id}" }) { w ->
                    Surface(onClick = { onSelectWorker(w.id) }, shape = RoundedCornerShape(12.dp), color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(w.fullName, style = MaterialTheme.typography.titleSmall, color = palette.ink)
                                Text("${w.workerCode} • ${w.village}", style = MaterialTheme.typography.bodySmall, color = palette.muted)
                            }
                            BalanceText(w.outstandingBalancePaise, fontSize = 14.5.sp)
                        }
                    }
                }
            }
        } else {
            val targetType = when (tab) {
                ReportTab.CREDIT -> TransactionType.CREDIT
                ReportTab.DEBIT -> TransactionType.DEBIT
                else -> TransactionType.PAYMENT
            }
            val list = activePeriodTxs.filter { it.txType == targetType }
            if (list.isEmpty()) {
                item { EmptyStateCard(Icons.Rounded.BarChart, tr(lang, "noReportRecords"), periodLabel) }
            } else {
                items(list, key = { "rep_t_${it.id}" }) { tx ->
                    Surface(onClick = { onSelectWorker(tx.workerId) }, shape = RoundedCornerShape(12.dp), color = palette.surface, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tx.workerName, style = MaterialTheme.typography.titleSmall, color = palette.ink)
                                Text("${MoneyUtil.formatDateDDMMYYYY(tx.date)} • ${tx.description}", style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(MoneyUtil.formatINR(tx.amountPaise), fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    val palette = LocalBrandPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(modifier = Modifier.size(8.dp)) { drawCircle(color) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.muted)
    }
}
