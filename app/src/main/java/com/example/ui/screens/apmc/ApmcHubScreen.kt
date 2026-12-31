package com.example.ui.screens.apmc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MonetizationOn
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.i18n.ApmcStrings
import com.example.data.model.AppLanguage
import com.example.data.model.BusinessProfile
import com.example.data.model.SyncStatus
import com.example.data.model.WeightUnit
import com.example.data.util.ApmcMath
import com.example.data.util.MoneyUtil
import com.example.ui.theme.Forest700
import com.example.ui.theme.Forest800
import com.example.ui.theme.Forest900
import com.example.ui.theme.Gold300
import com.example.ui.theme.Gold400
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LightCanvas
import com.example.ui.theme.LocalBrandPalette
import com.example.viewmodel.ApmcViewModel

private enum class ApmcSection {
    HUB, FARMERS, BUYERS, COMMODITIES, ARRIVALS, SALES, FARMER_PAYMENTS, BUYER_COLLECTIONS, EXPENSES, ACCOUNTS_REPORTS
}

private data class ApmcTileDef(val section: ApmcSection, val labelKey: String, val icon: ImageVector, val countText: String, val tag: String)

@Composable
fun ApmcHubScreen(
    apmcVm: ApmcViewModel,
    profile: BusinessProfile,
    lang: AppLanguage
) {
    val palette = LocalBrandPalette.current
    var section by remember { mutableStateOf(ApmcSection.HUB) }
    var showQueueDialog by remember { mutableStateOf(false) }

    val farmers by apmcVm.farmers.collectAsStateWithLifecycle()
    val buyers by apmcVm.buyers.collectAsStateWithLifecycle()
    val commodities by apmcVm.commodities.collectAsStateWithLifecycle()
    val accounts by apmcVm.cashBankAccounts.collectAsStateWithLifecycle()
    val arrivals by apmcVm.arrivals.collectAsStateWithLifecycle()
    val sales by apmcVm.sales.collectAsStateWithLifecycle()
    val allocations by apmcVm.allocations.collectAsStateWithLifecycle()
    val farmerPayments by apmcVm.farmerPayments.collectAsStateWithLifecycle()
    val buyerPayments by apmcVm.buyerPayments.collectAsStateWithLifecycle()
    val expenses by apmcVm.expenses.collectAsStateWithLifecycle()
    val entries by apmcVm.accountingEntries.collectAsStateWithLifecycle()
    val lastRecon by apmcVm.lastReconciliation.collectAsStateWithLifecycle()
    val syncError by apmcVm.syncError.collectAsStateWithLifecycle()
    val statusMsg by apmcVm.statusMessage.collectAsStateWithLifecycle()
    val queuedOps by apmcVm.queuedOperations.collectAsStateWithLifecycle()
    val unsyncedCount by apmcVm.unsyncedCount.collectAsStateWithLifecycle()
    val isFlushingQueue by apmcVm.isFlushingQueue.collectAsStateWithLifecycle()
    val isOnline by apmcVm.isOnline.collectAsStateWithLifecycle()

    val conflictCount = remember(queuedOps) {
        queuedOps.count { it.status == SyncStatus.CONFLICT.value }
    }

    BackHandler(enabled = section != ApmcSection.HUB) { section = ApmcSection.HUB }

    Column(modifier = Modifier.fillMaxSize().background(palette.canvas)) {
        if (!isOnline || unsyncedCount > 0 || conflictCount > 0) {
            val isDanger = conflictCount > 0
            Surface(
                onClick = { showQueueDialog = true },
                color = if (isDanger) palette.dangerBg else palette.goldSoft,
                border = BorderStroke(1.dp, if (isDanger) palette.danger.copy(alpha = 0.45f) else Gold400.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth().testTag("apmc_offline_queue_banner")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = if (isDanger) Icons.Rounded.Warning else Icons.Rounded.CloudOff,
                        contentDescription = null,
                        tint = if (isDanger) palette.danger else palette.goldText,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = when {
                            conflictCount > 0 -> ApmcStrings.tr(lang, "apmcQueueConflicts").replace("{n}", conflictCount.toString())
                            !isOnline && unsyncedCount > 0 -> ApmcStrings.tr(lang, "apmcOfflinePending").replace("{n}", unsyncedCount.toString())
                            !isOnline -> ApmcStrings.tr(lang, "apmcOfflineMode")
                            else -> ApmcStrings.tr(lang, "apmcPendingSync").replace("{n}", unsyncedCount.toString())
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isDanger) palette.danger else palette.goldText,
                        modifier = Modifier.weight(1f)
                    )
                    if (unsyncedCount > 0 && isOnline) {
                        TextButton(
                            onClick = { apmcVm.flushOfflineQueueNow() },
                            enabled = !isFlushingQueue,
                            modifier = Modifier.testTag("apmc_queue_sync_now_btn")
                        ) {
                            Text(
                                text = if (isFlushingQueue) ApmcStrings.tr(lang, "syncing") else ApmcStrings.tr(lang, "syncNow"),
                                color = if (isDanger) palette.danger else palette.forestPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else if (queuedOps.isNotEmpty()) {
                        Text(
                            text = ApmcStrings.tr(lang, "viewQueue"),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isDanger) palette.danger else palette.forestPrimary
                        )
                    }
                }
            }
        }
        if (syncError != null) {
            Surface(color = palette.dangerBg, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(syncError!!, style = MaterialTheme.typography.bodySmall, color = palette.danger, modifier = Modifier.weight(1f))
                    TextButton(onClick = { apmcVm.retrySync() }) { Text(ApmcStrings.tr(lang, "retry"), color = palette.danger, fontWeight = FontWeight.Bold) }
                }
            }
        }
        statusMsg?.let { (ok, msg) ->
            Surface(
                onClick = { apmcVm.clearStatusMessage() },
                color = if (ok) palette.creditBg else palette.dangerBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(msg, style = MaterialTheme.typography.bodySmall, color = if (ok) palette.credit else palette.danger, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }

        when (section) {
            ApmcSection.FARMERS -> FarmersSection(farmers, sales, farmerPayments, profile, lang, { section = ApmcSection.HUB }, apmcVm::saveFarmer, apmcVm::toggleFarmerStatus)
            ApmcSection.BUYERS -> BuyersSection(buyers, allocations, buyerPayments, profile, lang, { section = ApmcSection.HUB }, apmcVm::saveBuyer, apmcVm::toggleBuyerStatus)
            ApmcSection.COMMODITIES -> CommoditiesSection(commodities, lang, { section = ApmcSection.HUB }, apmcVm::saveCommodity)
            ApmcSection.ARRIVALS -> ArrivalsSection(arrivals, farmers, commodities, lang, { section = ApmcSection.HUB }, apmcVm::recordArrival, apmcVm::closeArrival)
            ApmcSection.SALES -> SalesSection(sales, arrivals, buyers, commodities, lang, { section = ApmcSection.HUB }, apmcVm::recordSale, apmcVm::reverseSale)
            ApmcSection.FARMER_PAYMENTS -> FarmerPaymentsSection(farmerPayments, farmers, accounts, lang, { section = ApmcSection.HUB }, apmcVm::recordFarmerPayment, apmcVm::reverseFarmerPayment)
            ApmcSection.BUYER_COLLECTIONS -> BuyerCollectionsSection(buyerPayments, buyers, accounts, lang, { section = ApmcSection.HUB }, apmcVm::recordBuyerCollection, apmcVm::reverseBuyerPayment)
            ApmcSection.EXPENSES -> ExpensesAccountsSection(accounts, expenses, lang, { section = ApmcSection.HUB }, apmcVm::saveAccount, apmcVm::recordExpense, apmcVm::reverseExpense)
            ApmcSection.ACCOUNTS_REPORTS -> AccountingReportsSection(entries, accounts, lastRecon, lang, { section = ApmcSection.HUB }) { apmcVm.runReconciliation() }
            ApmcSection.HUB -> {
                val totalFarmerPayable = farmers.sumOf { it.outstandingPayablePaise }
                val totalBuyerReceivable = buyers.sumOf { it.outstandingReceivablePaise }
                val totalCommission = sales.filter { !it.isReversed }.sumOf { it.commissionPaise }
                val unsoldGrams = arrivals.filter { it.status != "closed" }.sumOf { it.remainingWeightGrams }
                val overdueCount = allocations.count { ApmcMath.isOverdueAllocation(it) }

                val tiles = listOf(
                    ApmcTileDef(ApmcSection.FARMERS, "farmers", Icons.Rounded.Agriculture, "${farmers.size}", "apmc_tile_farmers"),
                    ApmcTileDef(ApmcSection.BUYERS, "buyers", Icons.Rounded.Storefront, "${buyers.size}", "apmc_tile_buyers"),
                    ApmcTileDef(ApmcSection.COMMODITIES, "commodities", Icons.Rounded.Grain, "${commodities.size}", "apmc_tile_commodities"),
                    ApmcTileDef(ApmcSection.ARRIVALS, "arrivals", Icons.Rounded.Inventory2, "${arrivals.size} ${ApmcStrings.tr(lang, "lotsShort")}", "apmc_tile_arrivals"),
                    ApmcTileDef(ApmcSection.SALES, "sales", Icons.Rounded.PointOfSale, "${sales.count { !it.isReversed }}", "apmc_tile_sales"),
                    ApmcTileDef(ApmcSection.FARMER_PAYMENTS, "farmerPayments", Icons.Rounded.Payments, "${farmerPayments.count { !it.isReversed }}", "apmc_tile_fpay"),
                    ApmcTileDef(ApmcSection.BUYER_COLLECTIONS, "buyerCollections", Icons.Rounded.Receipt, "${buyerPayments.count { !it.isReversed }}", "apmc_tile_bpay"),
                    ApmcTileDef(ApmcSection.EXPENSES, "expensesAccounts", Icons.Rounded.AccountBalance, "${accounts.size} ${ApmcStrings.tr(lang, "acctShort")}", "apmc_tile_expenses"),
                    ApmcTileDef(ApmcSection.ACCOUNTS_REPORTS, "accountingReports", Icons.Rounded.Assessment, "${entries.size} ${ApmcStrings.tr(lang, "jrnShort")}", "apmc_tile_accounts")
                )

                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Brush.linearGradient(listOf(Forest900, Forest700)), RoundedCornerShape(18.dp))
                                .padding(18.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = ApmcStrings.tr(lang, "apmcTitle"),
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = LightCanvas
                                )
                                Text(
                                    text = ApmcStrings.tr(lang, "apmcSubtitle"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Gold300
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Column {
                                        Text(ApmcStrings.tr(lang, "commissionIncome"), style = MaterialTheme.typography.labelSmall, color = LightCanvas.copy(alpha = 0.78f))
                                        Text(MoneyUtil.formatINR(totalCommission), style = MaterialTheme.typography.titleMedium.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold), color = Gold400)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(ApmcStrings.tr(lang, "unsoldStock"), style = MaterialTheme.typography.labelSmall, color = LightCanvas.copy(alpha = 0.78f))
                                        Text(ApmcMath.formatWeight(unsoldGrams, WeightUnit.KG), style = MaterialTheme.typography.titleMedium.copy(fontFamily = IbmPlexMonoFamily, fontWeight = FontWeight.Bold), color = LightCanvas)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            ApmcKpiCard(
                                label = ApmcStrings.tr(lang, "farmerPayable"),
                                value = MoneyUtil.formatINR(totalFarmerPayable, hideZeroDecimals = true),
                                icon = Icons.Rounded.Agriculture,
                                tint = palette.danger,
                                bgTint = palette.dangerBg,
                                modifier = Modifier.weight(1f),
                                onClick = { section = ApmcSection.FARMERS }
                            )
                            ApmcKpiCard(
                                label = ApmcStrings.tr(lang, "buyerReceivable"),
                                value = MoneyUtil.formatINR(totalBuyerReceivable, hideZeroDecimals = true),
                                icon = Icons.Rounded.MonetizationOn,
                                tint = palette.credit,
                                bgTint = palette.creditBg,
                                modifier = Modifier.weight(1f),
                                onClick = { section = ApmcSection.BUYERS }
                            )
                        }
                    }
                    if (overdueCount > 0) {
                        item {
                            Surface(
                                onClick = { section = ApmcSection.BUYER_COLLECTIONS },
                                shape = RoundedCornerShape(12.dp),
                                color = palette.goldSoft,
                                border = BorderStroke(1.dp, Gold400),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                                    Icon(Icons.Rounded.Warning, contentDescription = null, tint = palette.goldText, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        ApmcStrings.tr(lang, "overdueBanner").replace("{n}", overdueCount.toString()),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.goldText
                                    )
                                }
                            }
                        }
                    }
                    if (queuedOps.isNotEmpty()) {
                        item {
                            val syncedOnly = unsyncedCount == 0
                            Surface(
                                onClick = { showQueueDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                color = palette.surface,
                                border = BorderStroke(1.dp, if (conflictCount > 0) palette.danger else palette.border),
                                modifier = Modifier.fillMaxWidth().testTag("apmc_queue_summary_card")
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                                    Icon(
                                        imageVector = if (syncedOnly) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                                        contentDescription = null,
                                        tint = if (syncedOnly) palette.credit else if (conflictCount > 0) palette.danger else palette.goldText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ApmcStrings.tr(lang, "apmcOfflineQueueTitle"),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = palette.ink
                                        )
                                        Text(
                                            text = if (syncedOnly) ApmcStrings.tr(lang, "apmcQueueAllSynced").replace("{n}", queuedOps.size.toString())
                                            else ApmcStrings.tr(lang, "apmcQueueUnsyncedHint").replace("{n}", unsyncedCount.toString()),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.muted
                                        )
                                    }
                                    TextButton(onClick = { showQueueDialog = true }) {
                                        Text(ApmcStrings.tr(lang, "viewQueue"), color = palette.forestPrimary)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            tiles.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    pair.forEach { t ->
                                        Surface(
                                            onClick = { section = t.section },
                                            shape = RoundedCornerShape(14.dp),
                                            color = palette.surface,
                                            border = BorderStroke(1.dp, palette.border),
                                            modifier = Modifier.weight(1f).testTag(t.tag)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(14.dp)
                                            ) {
                                                Icon(t.icon, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(22.dp))
                                                Spacer(Modifier.width(10.dp))
                                                Column {
                                                    Text(ApmcStrings.tr(lang, t.labelKey), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = palette.ink)
                                                    Text(t.countText, style = MaterialTheme.typography.bodySmall, color = palette.muted)
                                                }
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQueueDialog) {
        AlertDialog(
            onDismissRequest = { showQueueDialog = false },
            title = { Text(ApmcStrings.tr(lang, "apmcOfflineQueueTitle")) },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("apmc_queue_list")
                ) {
                    if (queuedOps.isEmpty()) {
                        item { Text(ApmcStrings.tr(lang, "apmcQueueEmpty"), style = MaterialTheme.typography.bodySmall, color = palette.muted) }
                    }
                    queuedOps.forEach { op ->
                        item(key = op.operationId) {
                            val st = SyncStatus.fromValue(op.status)
                            val warn = st == SyncStatus.PENDING_SYNC || st == SyncStatus.SYNCING
                            val positive = st == SyncStatus.SYNCED
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = op.summaryLabel.ifBlank { op.opType },
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.ink,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        ApmcStatusPill(label = st.value, positive = positive, warn = warn)
                                    }
                                    if (op.serverDocCode.isNotBlank()) {
                                        Text("${ApmcStrings.tr(lang, "serverRef")}: ${op.serverDocCode}", style = MaterialTheme.typography.labelSmall, color = palette.credit)
                                    }
                                    if (op.conflictMessage.isNotBlank()) {
                                        Text(op.conflictMessage, style = MaterialTheme.typography.bodySmall, color = palette.danger)
                                    } else if (op.lastError.isNotBlank()) {
                                        Text(op.lastError, style = MaterialTheme.typography.bodySmall, color = palette.danger)
                                    }
                                    if (st != SyncStatus.SYNCED && st != SyncStatus.SYNCING) {
                                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                            IconButton(onClick = { apmcVm.retryQueuedOp(op.operationId) }) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = ApmcStrings.tr(lang, "retry"), tint = palette.forestPrimary)
                                            }
                                            IconButton(onClick = { apmcVm.discardQueuedOp(op.operationId) }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = ApmcStrings.tr(lang, "discard"), tint = palette.danger)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (unsyncedCount > 0) {
                    Button(
                        onClick = { apmcVm.flushOfflineQueueNow() },
                        enabled = !isFlushingQueue && isOnline,
                        colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                        modifier = Modifier.testTag("apmc_queue_dialog_sync_btn")
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isFlushingQueue) ApmcStrings.tr(lang, "syncing") else ApmcStrings.tr(lang, "syncNow"))
                    }
                } else if (queuedOps.isNotEmpty()) {
                    TextButton(onClick = { apmcVm.clearSyncedOps() }) {
                        Text(ApmcStrings.tr(lang, "clearSynced"))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showQueueDialog = false }) { Text(ApmcStrings.tr(lang, "close")) }
            }
        )
    }
}
