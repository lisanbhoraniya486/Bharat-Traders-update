package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.i18n.ApmcStrings
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.NavTab
import com.example.data.model.TransactionType
import com.example.data.model.Worker
import com.example.data.util.MoneyUtil
import com.example.ui.components.BalanceText
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricCard
import com.example.ui.components.TxTypeBadge
import com.example.ui.theme.Forest700
import com.example.ui.theme.Forest800
import com.example.ui.theme.Forest900
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import com.example.ui.theme.PlayfairDisplayFamily

@Composable
fun DashboardScreen(
    profile: BusinessProfile,
    workers: List<Worker>,
    transactions: List<LedgerTransaction>,
    lang: AppLanguage,
    onNavigate: (NavTab) -> Unit,
    onOpenAddWorker: () -> Unit,
    onOpenAddTx: (TransactionType) -> Unit,
    onSelectWorker: (String) -> Unit
) {
    val palette = LocalBrandPalette.current
    val today = remember { MoneyUtil.todayISO() }
    val (monthStart, monthEnd, monthLabel) = remember { MoneyUtil.getMonthRange(0) }

    val activeTxs = remember(transactions) { transactions.filter { !it.isReversed } }
    val netOutstanding = remember(workers) { workers.sumOf { it.outstandingBalancePaise } }
    val pendingWorkers = remember(workers) { workers.filter { it.outstandingBalancePaise > 0L }.sortedByDescending { it.outstandingBalancePaise } }
    val settledWorkers = remember(workers) { workers.filter { it.outstandingBalancePaise == 0L } }

    val todayCredit = remember(activeTxs, today) { activeTxs.filter { it.date == today && it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise } }
    val todayDebit = remember(activeTxs, today) { activeTxs.filter { it.date == today && it.txType == TransactionType.DEBIT }.sumOf { it.amountPaise } }
    val todayPayments = remember(activeTxs, today) { activeTxs.filter { it.date == today && it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise } }

    val monthCredit = remember(activeTxs, monthStart, monthEnd) { activeTxs.filter { it.date in monthStart..monthEnd && it.txType == TransactionType.CREDIT }.sumOf { it.amountPaise } }
    val monthDebit = remember(activeTxs, monthStart, monthEnd) { activeTxs.filter { it.date in monthStart..monthEnd && it.txType == TransactionType.DEBIT }.sumOf { it.amountPaise } }
    val monthPayments = remember(activeTxs, monthStart, monthEnd) { activeTxs.filter { it.date in monthStart..monthEnd && it.txType == TransactionType.PAYMENT }.sumOf { it.amountPaise } }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. Heritage Forest-Green Net Outstanding Hero Card
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Forest900,
                border = BorderStroke(1.dp, Gold400.copy(alpha = 0.35f)),
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(Forest900, Forest800, Forest700.copy(alpha = 0.92f))
                            )
                        )
                        .padding(20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Text(
                                text = "${tr(lang, "today")} • ${MoneyUtil.formatDateDDMMYYYY(today)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Gold300
                            )
                            Text(
                                text = profile.businessName.ifBlank { tr(lang, "brand") },
                                fontFamily = PlayfairDisplayFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp,
                                color = LightCanvas
                            )
                        }
                        Surface(
                            color = Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.Group, contentDescription = null, tint = Gold300, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "${workers.size}",
                                    fontFamily = IbmPlexMonoFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = LightCanvas
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = tr(lang, "totalOutstanding").ifBlank { "Total Outstanding Balance" },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFCBD8D1)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = MoneyUtil.formatINR(netOutstanding),
                        fontFamily = IbmPlexMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 30.sp,
                        color = if (netOutstanding > 0L) Gold300 else LightCanvas
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        HeroMiniPill(
                            label = tr(lang, "pendingWorkers"),
                            value = "${pendingWorkers.size}",
                            accent = Color(0xFFF5B75B),
                            modifier = Modifier.weight(1f)
                        )
                        HeroMiniPill(
                            label = tr(lang, "settledWorkers"),
                            value = "${settledWorkers.size}",
                            accent = Color(0xFF6FE3B2),
                            modifier = Modifier.weight(1f)
                        )
                        HeroMiniPill(
                            label = tr(lang, "transactions"),
                            value = "${activeTxs.size}",
                            accent = Gold300,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 2. Quick Actions Row
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = tr(lang, "quickActions"),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.ink
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        QuickActionChip(
                            label = tr(lang, "addCredit"),
                            icon = Icons.Rounded.ArrowUpward,
                            tint = palette.credit,
                            bg = palette.creditBg,
                            tag = "qa_add_credit",
                            onClick = { onOpenAddTx(TransactionType.CREDIT) }
                        )
                    }
                    item {
                        QuickActionChip(
                            label = tr(lang, "addDebit"),
                            icon = Icons.Rounded.ArrowDownward,
                            tint = palette.debit,
                            bg = palette.debitBg,
                            tag = "qa_add_debit",
                            onClick = { onOpenAddTx(TransactionType.DEBIT) }
                        )
                    }
                    item {
                        QuickActionChip(
                            label = tr(lang, "receivePayment"),
                            icon = Icons.Rounded.Payments,
                            tint = palette.payment,
                            bg = palette.paymentBg,
                            tag = "qa_receive_payment",
                            onClick = { onOpenAddTx(TransactionType.PAYMENT) }
                        )
                    }
                    item {
                        QuickActionChip(
                            label = tr(lang, "addWorker"),
                            icon = Icons.Rounded.PersonAdd,
                            tint = palette.forestPrimary,
                            bg = palette.forestSoft,
                            tag = "qa_add_worker",
                            onClick = onOpenAddWorker
                        )
                    }
                    item {
                        QuickActionChip(
                            label = tr(lang, "aiAssistant"),
                            icon = Icons.Rounded.AutoAwesome,
                            tint = palette.goldText,
                            bg = palette.goldSoft,
                            tag = "qa_open_ai",
                            onClick = { onNavigate(NavTab.AI) }
                        )
                    }
                }
            }
        }

        // 3. Today's KPI Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricCard(
                        label = tr(lang, "todaysCredit"),
                        value = MoneyUtil.formatINR(todayCredit, hideZeroDecimals = true),
                        icon = Icons.Rounded.ArrowUpward,
                        tint = palette.credit,
                        tintBg = palette.creditBg,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        label = tr(lang, "todaysDebit").ifBlank { "Today's Debit" },
                        value = MoneyUtil.formatINR(todayDebit, hideZeroDecimals = true),
                        icon = Icons.Rounded.ArrowDownward,
                        tint = palette.debit,
                        tintBg = palette.debitBg,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricCard(
                        label = tr(lang, "paymentsReceived"),
                        value = MoneyUtil.formatINR(todayPayments, hideZeroDecimals = true),
                        icon = Icons.Rounded.Payments,
                        tint = palette.payment,
                        tintBg = palette.paymentBg,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        label = tr(lang, "monthlySummary"),
                        value = MoneyUtil.formatINR(monthCredit - monthDebit - monthPayments, hideZeroDecimals = true),
                        icon = Icons.Rounded.BarChart,
                        tint = palette.forestPrimary,
                        tintBg = palette.forestSoft,
                        subtext = monthLabel,
                        onClick = { onNavigate(NavTab.REPORTS) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 4. Backup Status Strip
        item {
            Surface(
                onClick = { onNavigate(NavTab.BACKUP) },
                shape = RoundedCornerShape(14.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth().testTag("dashboard_backup_strip")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.forestSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tr(lang, "lastBackup"), style = MaterialTheme.typography.titleSmall, color = palette.ink)
                        Text(
                            text = if (profile.lastBackupAt.isNotBlank()) profile.lastBackupAt else tr(lang, "noDriveBackupYet"),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = tr(lang, "backupNow"),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.forestPrimary
                    )
                }
            }
        }

        // 4b. APMC Mandi Hub Entry Card (strictly separate from Workers)
        item {
            Surface(
                onClick = { onNavigate(NavTab.APMC) },
                shape = RoundedCornerShape(14.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, Gold400.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth().testTag("dashboard_apmc_strip")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.goldSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Storefront, contentDescription = null, tint = palette.goldText, modifier = Modifier.size(19.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(ApmcStrings.tr(lang, "apmcTitle"), style = MaterialTheme.typography.titleSmall, color = palette.ink)
                        Text(
                            text = ApmcStrings.tr(lang, "apmcSubtitle"),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // 5. Pending Workers Section
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(tr(lang, "pendingWorkers"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
                Text(
                    text = tr(lang, "workers"),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.forestPrimary,
                    modifier = Modifier.clickable { onNavigate(NavTab.WORKERS) }.padding(8.dp)
                )
            }
        }

        if (pendingWorkers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.AccountBalanceWallet,
                    title = tr(lang, "noPendingBalances"),
                    subtitle = tr(lang, "allSettledDesc"),
                    actionLabel = if (workers.isEmpty()) tr(lang, "addWorker") else null,
                    onAction = if (workers.isEmpty()) onOpenAddWorker else null
                )
            }
        } else {
            items(pendingWorkers.take(5), key = { "p_${it.id}" }) { worker ->
                WorkerMiniRow(worker = worker, lang = lang, onClick = { onSelectWorker(worker.id) })
            }
        }

        // 6. Recent Transactions
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            ) {
                Text(tr(lang, "recentTransactions"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onNavigate(NavTab.TRANSACTIONS) }.padding(8.dp)
                ) {
                    Text(tr(lang, "transactions"), style = MaterialTheme.typography.labelMedium, color = palette.forestPrimary)
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }

        if (transactions.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.ReceiptLong,
                    title = tr(lang, "noTransactionsYet"),
                    subtitle = tr(lang, "noWorkersDesc"),
                    actionLabel = tr(lang, "newEntry"),
                    onAction = { onOpenAddTx(TransactionType.CREDIT) }
                )
            }
        } else {
            items(transactions.take(6), key = { "tx_${it.id}" }) { tx ->
                Surface(
                    onClick = { onSelectWorker(tx.workerId) },
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(tx.workerName, style = MaterialTheme.typography.titleSmall, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TxTypeBadge(type = tx.txType, lang = lang, reversed = tx.isReversed)
                            }
                            Text(
                                text = "${MoneyUtil.formatDateDDMMYYYY(tx.date)} • ${tx.description}",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        BalanceText(
                            amountPaise = if (tx.txType == TransactionType.CREDIT) tx.amountPaise else -tx.amountPaise,
                            showSign = !tx.isReversed,
                            color = if (tx.isReversed) palette.reversed else if (tx.txType == TransactionType.CREDIT) palette.credit else if (tx.txType == TransactionType.DEBIT) palette.debit else palette.payment,
                            fontSize = 14.5.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMiniPill(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        color = Color.White.copy(alpha = 0.08f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(value, fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = accent)
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFFCBD8D1), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: ImageVector,
    tint: Color,
    bg: Color,
    tag: String,
    onClick: () -> Unit
) {
    val palette = LocalBrandPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)
        ) {
            Box(
                modifier = Modifier.size(26.dp).clip(CircleShape).background(bg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.ink, maxLines = 1)
        }
    }
}

@Composable
private fun WorkerMiniRow(worker: Worker, lang: AppLanguage, onClick: () -> Unit) {
    val palette = LocalBrandPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(palette.forestSoft),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = MoneyUtil.initials(worker.fullName),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.forestPrimary
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(worker.fullName, style = MaterialTheme.typography.titleSmall, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${worker.workerCode} • ${worker.village}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                BalanceText(amountPaise = worker.outstandingBalancePaise, fontSize = 14.5.sp)
                Text(tr(lang, "payableByWorker"), style = MaterialTheme.typography.labelSmall, color = palette.subtle)
            }
        }
    }
}
