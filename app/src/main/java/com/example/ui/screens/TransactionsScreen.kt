package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.export.ExportService
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.LedgerTransaction
import com.example.data.model.SyncStatus
import com.example.data.model.TransactionType
import com.example.data.offline.QueuedOperationEntity
import com.example.data.util.MoneyUtil
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.TxTypeBadge
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette

@Composable
fun TransactionsScreen(
    transactions: List<LedgerTransaction>,
    lang: AppLanguage,
    onAddTx: (TransactionType) -> Unit,
    onEditTx: (LedgerTransaction) -> Unit,
    onReverseTx: (LedgerTransaction, String) -> Unit,
    onSelectWorker: (String) -> Unit,
    queuedOperations: List<QueuedOperationEntity> = emptyList(),
    isFlushingQueue: Boolean = false,
    onFlushQueue: () -> Unit = {},
    onRetryQueued: (String) -> Unit = {},
    onDiscardQueued: (String) -> Unit = {},
    onClearSyncedQueued: () -> Unit = {}
) {
    val palette = LocalBrandPalette.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf<TransactionType?>(null) }
    var villageFilter by remember { mutableStateOf("") }
    var reversingTx by remember { mutableStateOf<LedgerTransaction?>(null) }
    var reverseReason by remember { mutableStateOf("") }

    val villages = remember(transactions) {
        transactions.map { it.workerVillage.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filtered = remember(transactions, query, typeFilter, villageFilter) {
        val q = query.trim().lowercase()
        transactions.filter { tx ->
            val matchQ = q.isEmpty() ||
                tx.workerName.lowercase().contains(q) ||
                tx.txCode.lowercase().contains(q) ||
                tx.description.lowercase().contains(q) ||
                tx.referenceNumber.lowercase().contains(q)
            val matchType = typeFilter == null || tx.txType == typeFilter
            val matchVillage = villageFilter.isEmpty() || tx.workerVillage.equals(villageFilter, ignoreCase = true)
            matchQ && matchType && matchVillage
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(tr(lang, "transactions"), style = MaterialTheme.typography.headlineMedium, color = palette.ink)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val csv = ExportService.buildTransactionsCsv(filtered)
                            val file = ExportService.writeTempFile(context, "BharatTraders_Transactions_${MoneyUtil.todayISO()}.csv", csv)
                            ExportService.shareFile(context, file, "text/csv", tr(lang, "exportCsv"))
                        },
                        enabled = filtered.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("tx_export_csv")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("CSV")
                    }
                    Button(
                        onClick = { onAddTx(TransactionType.CREDIT) },
                        colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("tx_new_entry")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(tr(lang, "newEntry"))
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(tr(lang, "searchTxPlaceholder"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = palette.muted) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.forestPrimary,
                    unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.surface,
                    unfocusedContainerColor = palette.surface
                ),
                modifier = Modifier.fillMaxWidth().testTag("tx_search_input")
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = typeFilter == null, onClick = { typeFilter = null }, label = { Text(tr(lang, "all")) }) }
                item { FilterChip(selected = typeFilter == TransactionType.CREDIT, onClick = { typeFilter = TransactionType.CREDIT }, label = { Text(tr(lang, "creditLabel")) }) }
                item { FilterChip(selected = typeFilter == TransactionType.DEBIT, onClick = { typeFilter = TransactionType.DEBIT }, label = { Text(tr(lang, "debitLabel")) }) }
                item { FilterChip(selected = typeFilter == TransactionType.PAYMENT, onClick = { typeFilter = TransactionType.PAYMENT }, label = { Text(tr(lang, "payments")) }) }
                items(villages) { v ->
                    FilterChip(
                        selected = villageFilter == v,
                        onClick = { villageFilter = if (villageFilter == v) "" else v },
                        label = { Text(v) }
                    )
                }
            }
        }

        if (queuedOperations.isNotEmpty()) {
            item(key = "offline_queue_card") {
                val unsynced = queuedOperations.count { it.status != SyncStatus.SYNCED.value }
                val hasSynced = queuedOperations.any { it.status == SyncStatus.SYNCED.value }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.goldSoft.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, palette.goldText.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth().testTag("offline_queue_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = if (unsynced > 0) Icons.Rounded.CloudOff else Icons.Rounded.CloudDone,
                                    contentDescription = null,
                                    tint = if (unsynced > 0) palette.goldText else palette.credit,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (unsynced > 0) "Offline Sync Queue ($unsynced pending)" else "Offline Queue Synced",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = palette.ink
                                )
                            }
                            if (unsynced > 0) {
                                TextButton(onClick = onFlushQueue, enabled = !isFlushingQueue, modifier = Modifier.testTag("queue_sync_now")) {
                                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isFlushingQueue) "Syncing..." else "Sync Now")
                                }
                            } else if (hasSynced) {
                                TextButton(onClick = onClearSyncedQueued) {
                                    Text("Clear")
                                }
                            }
                        }

                        if (unsynced > 0) {
                            Text(
                                text = "Entries below are saved locally on this device and are NOT yet server-confirmed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted
                            )
                        }

                        queuedOperations.take(8).forEach { op ->
                            val statusEnum = SyncStatus.fromValue(op.status)
                            val badgeColor = when (statusEnum) {
                                SyncStatus.SYNCED -> palette.credit
                                SyncStatus.CONFLICT, SyncStatus.FAILED -> palette.danger
                                SyncStatus.SYNCING -> palette.forestPrimary
                                SyncStatus.PENDING_SYNC -> palette.goldText
                            }
                            val badgeBg = when (statusEnum) {
                                SyncStatus.SYNCED -> palette.creditBg
                                SyncStatus.CONFLICT, SyncStatus.FAILED -> palette.dangerBg
                                SyncStatus.SYNCING -> palette.forestSoft
                                SyncStatus.PENDING_SYNC -> palette.goldSoft
                            }
                            val badgeLabel = when (statusEnum) {
                                SyncStatus.PENDING_SYNC -> "PENDING SYNC"
                                SyncStatus.SYNCING -> "SYNCING"
                                SyncStatus.SYNCED -> "SYNCED"
                                SyncStatus.CONFLICT -> "CONFLICT"
                                SyncStatus.FAILED -> "FAILED"
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surface,
                                border = BorderStroke(1.dp, palette.border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "${op.workerName} • ${MoneyUtil.formatINR(op.amountPaise)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = palette.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(color = badgeBg, shape = RoundedCornerShape(6.dp)) {
                                            Text(
                                                text = badgeLabel,
                                                fontFamily = IbmPlexMonoFamily,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = badgeColor,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${op.operationType.uppercase()} · ${op.date} · ${op.description.ifBlank { op.reversalReason }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val detail = op.conflictMessage.ifBlank { op.lastError }
                                    if (detail.isNotBlank()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = palette.danger, modifier = Modifier.size(14.dp))
                                            Text(detail, style = MaterialTheme.typography.bodySmall, color = palette.danger)
                                        }
                                    }
                                    if (statusEnum != SyncStatus.SYNCED) {
                                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                            if (statusEnum == SyncStatus.FAILED || statusEnum == SyncStatus.CONFLICT) {
                                                TextButton(onClick = { onRetryQueued(op.operationId) }) {
                                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Retry")
                                                }
                                            }
                                            TextButton(onClick = { onDiscardQueued(op.operationId) }) {
                                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = palette.danger, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Discard", color = palette.danger)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.ReceiptLong,
                    title = if (transactions.isEmpty()) tr(lang, "noTransactionsYet") else tr(lang, "noMatchingTx"),
                    subtitle = tr(lang, "tryAdjustFilters"),
                    actionLabel = tr(lang, "newEntry"),
                    onAction = { onAddTx(TransactionType.CREDIT) }
                )
            }
        } else {
            items(filtered, key = { it.id }) { tx ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f).clickable { onSelectWorker(tx.workerId) }
                            ) {
                                Text(tx.workerName, style = MaterialTheme.typography.titleSmall, color = palette.forestPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TxTypeBadge(type = tx.txType, lang = lang, reversed = tx.isReversed)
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
                        Text(tx.description, style = MaterialTheme.typography.bodyMedium, color = if (tx.isReversed) palette.muted else palette.ink, maxLines = 2)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${MoneyUtil.formatDateDDMMYYYY(tx.date)} • ${tx.txCode}${if (tx.paymentMethod.isNotBlank()) " • ${tx.paymentMethod}" else ""}",
                                fontFamily = IbmPlexMonoFamily,
                                fontSize = 11.sp,
                                color = palette.subtle
                            )
                            if (tx.isReversed) {
                                Icon(Icons.Rounded.Lock, contentDescription = tr(lang, "locked"), tint = palette.reversed, modifier = Modifier.size(16.dp))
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

    reversingTx?.let { tx ->
        AlertDialog(
            onDismissRequest = { reversingTx = null },
            containerColor = palette.surface,
            title = { Text(tr(lang, "reverseEntryTitle"), style = MaterialTheme.typography.titleLarge, color = palette.ink) },
            text = {
                OutlinedTextField(
                    value = reverseReason,
                    onValueChange = { reverseReason = it },
                    placeholder = { Text(tr(lang, "reverseReasonPlaceholder")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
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
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White)
                ) { Text(tr(lang, "reverse")) }
            },
            dismissButton = {
                OutlinedButton(onClick = { reversingTx = null }) { Text(tr(lang, "cancel")) }
            }
        )
    }
}
