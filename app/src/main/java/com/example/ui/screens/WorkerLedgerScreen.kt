package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.LedgerTransaction
import com.example.data.model.TransactionType
import com.example.data.model.Worker
import com.example.data.util.MoneyUtil
import com.example.ui.components.BalanceText
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.TxTypeBadge
import com.example.ui.components.WorkerBalanceBadge
import com.example.ui.theme.Forest800
import com.example.ui.theme.Forest900
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette

@Composable
fun WorkerLedgerScreen(
    worker: Worker,
    allTransactions: List<LedgerTransaction>,
    lang: AppLanguage,
    onBack: () -> Unit,
    onEditWorker: (Worker) -> Unit,
    onToggleStatus: (Worker) -> Unit,
    onDeleteWorker: (Worker) -> Unit,
    onAddTx: (String, TransactionType) -> Unit,
    onEditTx: (LedgerTransaction) -> Unit,
    onReverseTx: (LedgerTransaction, String) -> Unit,
    onOpenPdf: (Worker) -> Unit
) {
    BackHandler { onBack() }
    val palette = LocalBrandPalette.current
    var typeFilter by remember { mutableStateOf<TransactionType?>(null) }
    var reversingTx by remember { mutableStateOf<LedgerTransaction?>(null) }
    var reverseReason by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    val workerTxs = remember(allTransactions, worker.id) {
        allTransactions.filter { it.workerId == worker.id }
    }
    val linesWithBalance = remember(worker.openingBalancePaise, workerTxs) {
        MoneyUtil.computeRunningBalances(worker.openingBalancePaise, workerTxs).reversed()
    }
    val filteredLines = remember(linesWithBalance, typeFilter) {
        if (typeFilter == null) linesWithBalance else linesWithBalance.filter { it.tx.txType == typeFilter }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("ledger_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = tr(lang, "backToWorkers"), tint = palette.ink)
                    }
                    Text(tr(lang, "backToWorkers"), style = MaterialTheme.typography.titleSmall, color = palette.muted)
                }
                Row {
                    IconButton(onClick = { onEditWorker(worker) }, modifier = Modifier.testTag("ledger_edit_worker")) {
                        Icon(Icons.Rounded.Edit, contentDescription = tr(lang, "edit"), tint = palette.forestPrimary)
                    }
                    IconButton(onClick = { onToggleStatus(worker) }, modifier = Modifier.testTag("ledger_toggle_status")) {
                        Icon(
                            Icons.Rounded.PowerSettingsNew,
                            contentDescription = if (worker.isActive) tr(lang, "deactivate") else tr(lang, "activate"),
                            tint = if (worker.isActive) palette.debit else palette.credit
                        )
                    }
                    if (worker.transactionCount == 0L) {
                        IconButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag("ledger_delete_worker")) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = tr(lang, "delete"), tint = palette.danger)
                        }
                    }
                }
            }
        }

        // Worker Header Balance Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Forest900,
                border = BorderStroke(1.dp, Gold400.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(worker.fullName, style = MaterialTheme.typography.headlineSmall, color = LightCanvas)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${worker.workerCode} • ${worker.village}${if (worker.mobile.isNotBlank()) " • ${worker.mobile}" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCBD8D1)
                            )
                        }
                        WorkerBalanceBadge(balancePaise = worker.outstandingBalancePaise, lang = lang)
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(tr(lang, "currentOutstandingBalance"), style = MaterialTheme.typography.labelSmall, color = Gold300)
                    Text(
                        text = MoneyUtil.formatINR(worker.outstandingBalancePaise),
                        fontFamily = IbmPlexMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        color = LightCanvas
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        LedgerMiniStat(tr(lang, "openingBalance"), MoneyUtil.formatINR(worker.openingBalancePaise, hideZeroDecimals = true), Modifier.weight(1f))
                        LedgerMiniStat(tr(lang, "creditLabel"), MoneyUtil.formatINR(worker.totalCreditPaise, hideZeroDecimals = true), Modifier.weight(1f))
                        LedgerMiniStat(tr(lang, "debitLabel"), MoneyUtil.formatINR(worker.totalDebitPaise, hideZeroDecimals = true), Modifier.weight(1f))
                        LedgerMiniStat(tr(lang, "payments"), MoneyUtil.formatINR(worker.totalPaymentsPaise, hideZeroDecimals = true), Modifier.weight(1f))
                    }
                }
            }
        }

        // Action Buttons Row
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Button(
                        onClick = { onAddTx(worker.id, TransactionType.CREDIT) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.credit, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("ledger_add_credit")
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(tr(lang, "addCredit"))
                    }
                }
                item {
                    Button(
                        onClick = { onAddTx(worker.id, TransactionType.DEBIT) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.debit, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("ledger_add_debit")
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(tr(lang, "addDebit"))
                    }
                }
                item {
                    Button(
                        onClick = { onAddTx(worker.id, TransactionType.PAYMENT) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.payment, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("ledger_add_payment")
                    ) {
                        Icon(Icons.Rounded.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(tr(lang, "receivePayment"))
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { onOpenPdf(worker) },
                        border = BorderStroke(1.dp, palette.forestPrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("ledger_open_pdf")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(tr(lang, "pdfStatement"), color = palette.forestPrimary)
                    }
                }
            }
        }

        // Filter Chips
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = typeFilter == null, onClick = { typeFilter = null }, label = { Text(tr(lang, "all")) })
                FilterChip(selected = typeFilter == TransactionType.CREDIT, onClick = { typeFilter = TransactionType.CREDIT }, label = { Text(tr(lang, "creditLabel")) })
                FilterChip(selected = typeFilter == TransactionType.DEBIT, onClick = { typeFilter = TransactionType.DEBIT }, label = { Text(tr(lang, "debitLabel")) })
                FilterChip(selected = typeFilter == TransactionType.PAYMENT, onClick = { typeFilter = TransactionType.PAYMENT }, label = { Text(tr(lang, "paymentLabel")) })
            }
        }

        if (filteredLines.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.ReceiptLong,
                    title = tr(lang, "noTransactionsYet"),
                    subtitle = worker.fullName,
                    actionLabel = tr(lang, "addCredit"),
                    onAction = { onAddTx(worker.id, TransactionType.CREDIT) }
                )
            }
        } else {
            items(filteredLines, key = { it.tx.id }) { line ->
                val tx = line.tx
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TxTypeBadge(type = tx.txType, lang = lang, reversed = tx.isReversed)
                                Text(
                                    text = "${MoneyUtil.formatDateDDMMYYYY(tx.date)} • ${tx.txCode}",
                                    fontFamily = IbmPlexMonoFamily,
                                    fontSize = 11.sp,
                                    color = palette.subtle
                                )
                            }
                            Text(
                                text = MoneyUtil.formatINR(tx.amountPaise),
                                fontFamily = IbmPlexMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                textDecoration = if (tx.isReversed) TextDecoration.LineThrough else TextDecoration.None,
                                color = if (tx.isReversed) palette.reversed else if (tx.txType == TransactionType.CREDIT) palette.credit else if (tx.txType == TransactionType.DEBIT) palette.debit else palette.payment
                            )
                        }
                        Text(
                            text = tx.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (tx.isReversed) palette.muted else palette.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tx.paymentMethod.isNotBlank() || tx.referenceNumber.isNotBlank()) {
                            Text(
                                text = listOf(tx.paymentMethod, tx.referenceNumber).filter { it.isNotBlank() }.joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.subtle
                            )
                        }
                        if (tx.isReversed && tx.reversalReason.isNotBlank()) {
                            Text(
                                text = "${tr(lang, "locked")}: ${tx.reversalReason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.danger
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(tr(lang, "balance") + ":", style = MaterialTheme.typography.labelSmall, color = palette.subtle)
                                BalanceText(amountPaise = line.runningBalancePaise, fontSize = 12.5.sp)
                            }
                            if (tx.isReversed) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = palette.reversed, modifier = Modifier.size(14.dp))
                                    Text(tr(lang, "locked"), style = MaterialTheme.typography.labelSmall, color = palette.reversed)
                                }
                            } else {
                                Row {
                                    IconButton(onClick = { onEditTx(tx) }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = tr(lang, "edit"), tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { reversingTx = tx; reverseReason = "" }) {
                                        Icon(Icons.Rounded.Undo, contentDescription = tr(lang, "reverse"), tint = palette.danger, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = tr(lang, "deleteWorkerBtn"),
            message = tr(lang, "deleteWorkerDesc"),
            confirmLabel = tr(lang, "delete"),
            cancelLabel = tr(lang, "cancel"),
            isDestructive = true,
            onConfirm = { confirmDelete = false; onDeleteWorker(worker) },
            onDismiss = { confirmDelete = false }
        )
    }

    reversingTx?.let { tx ->
        AlertDialog(
            onDismissRequest = { reversingTx = null },
            containerColor = palette.surface,
            title = { Text(tr(lang, "reverseEntryTitle"), style = MaterialTheme.typography.titleLarge, color = palette.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr(lang, "reverseEntryDesc"), style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    OutlinedTextField(
                        value = reverseReason,
                        onValueChange = { reverseReason = it },
                        placeholder = { Text(tr(lang, "reverseReasonPlaceholder")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("reverse_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (reverseReason.isNotBlank()) {
                            onReverseTx(tx, reverseReason.trim())
                            reversingTx = null
                        }
                    },
                    enabled = reverseReason.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White),
                    modifier = Modifier.testTag("confirm_reverse_btn")
                ) { Text(tr(lang, "reverse")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { reversingTx = null }) { Text(tr(lang, "cancel")) }
            }
        )
    }
}

@Composable
private fun LedgerMiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = Color.White.copy(alpha = 0.08f), shape = RoundedCornerShape(10.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFFCBD8D1), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, fontFamily = IbmPlexMonoFamily, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = LightCanvas, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
